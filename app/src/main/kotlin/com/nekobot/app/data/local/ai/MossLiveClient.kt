package com.nekobot.app.data.local.ai

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString

/**
 * MOSS-Live WebSocket 语音链路。
 *
 * 建立会话、配置指令和媒体后分帧上传 16 kHz PCM16，输入流正常结束后
 * 再发送一段静音触发服务端 VAD，最后按服务端事件收集字幕与 24 kHz 音频。
 */
internal class MossLiveClient(private val client: OkHttpClient) {
    fun streamTurn(
        config: RealtimeModelConfig,
        instructions: String,
        context: List<RealtimeContextMessage>,
        pcm16: Flow<ByteArray>
    ): Flow<RealtimeVoiceEvent> = callbackFlow {
        require(config.apiKey.isNotBlank() && config.apiKey != "********") { "MOSS Live 缺少 API Key" }
        val gson = Gson()
        val terminal = AtomicBoolean(false)
        val completed = AtomicBoolean(false)
        val connected = AtomicBoolean(false)
        val metadataSent = AtomicBoolean(false)
        val uploadStarted = AtomicBoolean(false)
        val responseStarted = AtomicBoolean(false)
        val userTranscript = AtomicReference("")
        val assistantTranscript = AtomicReference("")
        var uploadJob: Job? = null
        var completionJob: Job? = null
        var watchdogJob: Job? = null
        var closeTimeoutJob: Job? = null
        var activeSocket: WebSocket? = null

        fun closeNow() {
            if (terminal.compareAndSet(false, true)) {
                uploadJob?.cancel()
                completionJob?.cancel()
                watchdogJob?.cancel()
                closeTimeoutJob?.cancel()
                close()
            }
        }

        fun fail(message: String) {
            if (terminal.compareAndSet(false, true)) {
                trySend(RealtimeVoiceEvent.Failure(message))
                uploadJob?.cancel()
                completionJob?.cancel()
                watchdogJob?.cancel()
                closeTimeoutJob?.cancel()
                activeSocket?.cancel()
                close()
            }
        }

        fun send(socket: WebSocket, payload: Any): Boolean =
            socket.send(gson.toJson(payload))

        fun sendSessionUpdate(socket: WebSocket) {
            if (!send(socket, buildMossSessionUpdate(config, instructions, context))) {
                fail("MOSS Live 会话配置发送失败")
            }
        }

        fun finishCompleted(socket: WebSocket) {
            if (!completed.compareAndSet(false, true) || terminal.get()) return
            trySend(
                RealtimeVoiceEvent.Completed(
                    userTranscript = userTranscript.get().trim(),
                    assistantTranscript = assistantTranscript.get().trim()
                )
            )
            uploadJob?.cancel()
            watchdogJob?.cancel()
            if (!send(socket, mapOf("action" to "session.close"))) {
                closeNow()
                return
            }
            closeTimeoutJob = launch {
                delay(5_000)
                closeNow()
            }
        }

        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                activeSocket = webSocket
                if (!send(webSocket, mapOf("action" to "attach_session"))) {
                    fail("MOSS Live 会话创建发送失败")
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (terminal.get()) return
                val event = runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull() ?: return
                val action = event.get("action")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                val data = event.get("data")?.takeIf { it.isJsonObject }?.asJsonObject ?: JsonObject()
                when (action) {
                    "session_attached" -> {
                        if (config.voice.isBlank()) {
                            sendSessionUpdate(webSocket)
                        } else if (!send(
                                webSocket,
                                mapOf("action" to "change_voice", "voice_name" to config.voice)
                            )
                        ) {
                            fail("MOSS Live 音色设置发送失败")
                        }
                    }

                    "voice_changed" -> sendSessionUpdate(webSocket)

                    "session.updated" -> {
                        val error = data.string("error")
                        if (!error.isNullOrBlank()) {
                            fail("MOSS Live 会话配置失败: $error")
                            return
                        }
                        if (connected.compareAndSet(false, true)) {
                            trySend(RealtimeVoiceEvent.Connected)
                        }
                        if (metadataSent.compareAndSet(false, true)) {
                            if (!send(webSocket, buildMossMediaConfigure())) {
                                fail("MOSS Live 媒体配置发送失败")
                            }
                        }
                    }

                    "media.configured" -> {
                        val error = data.string("error")
                        if (!error.isNullOrBlank()) {
                            fail("MOSS Live 媒体配置失败: $error")
                            return
                        }
                        if (uploadStarted.compareAndSet(false, true)) {
                            if (!send(webSocket, mapOf("action" to "mic_state", "enabled" to true))) {
                                fail("MOSS Live 麦克风开启失败")
                                return
                            }
                            uploadJob = launch {
                                try {
                                    var sentAudio = false
                                    pcm16.collect { frame ->
                                        var offset = 0
                                        while (offset < frame.size && !terminal.get()) {
                                            val end = minOf(offset + MossMedia.LIVE_AUDIO_CHUNK_BYTES, frame.size)
                                            check(webSocket.send(frame.toByteString(offset, end - offset))) {
                                                "MOSS Live 音频发送失败"
                                            }
                                            sentAudio = true
                                            offset = end
                                            delay(MossMedia.LIVE_UPLOAD_CHUNK_DELAY_MS)
                                        }
                                    }
                                    check(sentAudio) { "没有可发送的语音数据" }
                                    val silence = ByteArray(MossMedia.LIVE_AUDIO_CHUNK_BYTES)
                                    val silenceFrames =
                                        MossMedia.LIVE_TRAILING_SILENCE_MS * MossMedia.LIVE_INPUT_SAMPLE_RATE * 2 /
                                            1000 / MossMedia.LIVE_AUDIO_CHUNK_BYTES
                                    repeat(silenceFrames) {
                                        if (terminal.get() || completed.get()) return@launch
                                        if (!webSocket.send(silence.toByteString())) {
                                            fail("MOSS Live 静音帧发送失败")
                                            return@launch
                                        }
                                        delay(MossMedia.LIVE_UPLOAD_CHUNK_DELAY_MS)
                                    }
                                    watchdogJob = launch {
                                        delay(15_000)
                                        if (!responseStarted.get()) {
                                            fail("MOSS Live 未返回回复")
                                        }
                                    }
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (error: Exception) {
                                    fail(error.message ?: "MOSS Live 音频发送失败")
                                }
                            }
                        }
                    }

                    "input.transcript.updated" -> {
                        val value = data.string("text").orEmpty()
                        if (value.isNotBlank()) {
                            userTranscript.set(value)
                            trySend(RealtimeVoiceEvent.UserTranscript(value, false))
                        }
                    }

                    "input.transcript.done" -> {
                        val value = data.string("text").orEmpty()
                        if (value.isNotBlank()) {
                            userTranscript.set(value)
                            trySend(RealtimeVoiceEvent.UserTranscript(value, true))
                        }
                    }

                    "input.completed" -> {
                        if (data.string("outcome") == "no_response") {
                            if (userTranscript.get().isBlank()) {
                                fail("没有识别到语音")
                            } else if (!send(
                                    webSocket,
                                    mapOf(
                                        "action" to "response.create",
                                        "event_id" to "moss-${UUID.randomUUID()}",
                                        "response" to mapOf(
                                            "instructions" to "请回应用户刚才说的话。",
                                            "interrupt" to false
                                        )
                                    )
                                )
                            ) {
                                fail("MOSS Live 回复请求发送失败")
                            }
                        }
                    }

                    "response.created" -> {
                        responseStarted.set(true)
                        watchdogJob?.cancel()
                    }

                    "output.transcript.updated" -> {
                        val value = data.string("text").orEmpty()
                        if (value.isNotBlank()) {
                            assistantTranscript.set(value)
                            trySend(RealtimeVoiceEvent.AssistantTranscript(value, false))
                        }
                    }

                    "output.transcript.done" -> {
                        val value = data.string("text").orEmpty()
                        if (value.isNotBlank()) {
                            assistantTranscript.set(value)
                            trySend(RealtimeVoiceEvent.AssistantTranscript(value, true))
                        }
                    }

                    "response.ended" -> {
                        when (data.string("status")) {
                            "failed" -> fail("MOSS Live 回复失败")
                            "aborted" -> fail("MOSS Live 回复已取消")
                            else -> {
                                completionJob?.cancel()
                                completionJob = launch {
                                    delay(120)
                                    finishCompleted(webSocket)
                                }
                            }
                        }
                    }

                    "response.interrupted" -> {
                        val text = data.string("text").orEmpty().trim()
                        if (text.isNotBlank()) assistantTranscript.set(text)
                        fail("MOSS Live 回复被中断")
                    }

                    "session.closed" -> {
                        if (completed.get()) {
                            closeNow()
                        } else {
                            fail("MOSS Live 会话已关闭")
                        }
                    }

                    "error" -> fail(mossErrorMessage(event) ?: "MOSS Live 服务错误")
                }
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                if (!terminal.get() && !completed.get() && bytes.size > 0) {
                    trySend(RealtimeVoiceEvent.AudioDelta(bytes.toByteArray()))
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                fail(t.message ?: "MOSS Live 连接失败")
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(code, reason)
                if (completed.get()) closeNow() else fail(reason.ifBlank { "MOSS Live 连接已关闭" })
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (completed.get()) closeNow() else fail(reason.ifBlank { "MOSS Live 连接已关闭" })
            }
        }

        val request = Request.Builder()
            .url(buildMossLiveWebSocketUrl(config))
            .header("Authorization", "Bearer ${config.apiKey}")
            .build()
        val socket = client.withModelProxy(config.proxyUrl).newWebSocket(request, listener)
        activeSocket = socket

        awaitClose {
            uploadJob?.cancel()
            completionJob?.cancel()
            watchdogJob?.cancel()
            closeTimeoutJob?.cancel()
            terminal.set(true)
            socket.cancel()
        }
    }

    suspend fun testConnection(config: RealtimeModelConfig): Result<Unit> = runCatching {
        require(config.apiKey.isNotBlank() && config.apiKey != "********") { "MOSS Live 缺少 API Key" }
        withTimeout(15_000) {
            suspendCancellableCoroutine { continuation ->
                val gson = Gson()
                val finished = AtomicBoolean(false)
                var socket: WebSocket? = null

                fun finishSuccess() {
                    if (!continuation.isActive) return
                    if (!finished.compareAndSet(false, true)) return
                    socket?.close(1000, "probe complete")
                    continuation.resume(Unit)
                }

                fun finishFailure(message: String) {
                    if (!continuation.isActive) return
                    if (!finished.compareAndSet(false, true)) return
                    socket?.cancel()
                    continuation.resumeWithException(IllegalStateException(message))
                }

                val request = Request.Builder()
                    .url(buildMossLiveWebSocketUrl(config))
                    .header("Authorization", "Bearer ${config.apiKey}")
                    .build()
                socket = client.withModelProxy(config.proxyUrl).newWebSocket(
                    request,
                    object : WebSocketListener() {
                        override fun onOpen(webSocket: WebSocket, response: Response) {
                            webSocket.send(gson.toJson(mapOf("action" to "attach_session")))
                        }

                        override fun onMessage(webSocket: WebSocket, text: String) {
                            val event = runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull()
                                ?: return
                            val action = event.get("action")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                            val data = event.get("data")?.takeIf { it.isJsonObject }?.asJsonObject ?: JsonObject()
                            when (action) {
                                "session_attached" -> {
                                    if (config.voice.isBlank()) {
                                        webSocket.send(
                                            gson.toJson(buildMossSessionUpdate(config, "简洁地进行语音对话。", emptyList()))
                                        )
                                    } else {
                                        webSocket.send(
                                            gson.toJson(
                                                mapOf(
                                                    "action" to "change_voice",
                                                    "voice_name" to config.voice
                                                )
                                            )
                                        )
                                    }
                                }

                                "voice_changed" -> {
                                    webSocket.send(
                                        gson.toJson(buildMossSessionUpdate(config, "简洁地进行语音对话。", emptyList()))
                                    )
                                }

                                "session.updated" -> {
                                    val error = data.string("error")
                                    if (!error.isNullOrBlank()) {
                                        finishFailure("MOSS Live 会话配置失败: $error")
                                    } else {
                                        finishSuccess()
                                    }
                                }

                                "error" -> finishFailure(mossErrorMessage(event) ?: "MOSS Live 服务错误")
                            }
                        }

                        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                            finishFailure(t.message ?: "MOSS Live 连接失败")
                        }

                        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                            finishFailure(reason.ifBlank { "MOSS Live 连接已关闭" })
                        }
                    }
                )
                continuation.invokeOnCancellation { socket?.cancel() }
            }
        }
    }
}

internal fun buildMossLiveWebSocketUrl(config: RealtimeModelConfig): String {
    val raw = config.baseUrl.trim().ifBlank { MossMedia.BASE_URL }
        .replaceFirst(Regex("^wss://", RegexOption.IGNORE_CASE), "https://")
        .replaceFirst(Regex("^ws://", RegexOption.IGNORE_CASE), "http://")
    val base = raw.toHttpUrl()
    val builder = base.newBuilder()
    if (config.appendBaseUrlPath && !base.encodedPath.trimEnd('/').endsWith("/realtime")) {
        val path = base.encodedPath.trimEnd('/')
        val prefix = if (path.isBlank()) "/v1" else path
        builder.encodedPath("$prefix/realtime")
    }
    builder.setQueryParameter("model", config.model.ifBlank { MossMedia.LIVE_MODEL })
    val built = builder.build().toString()
    return if (built.startsWith("https://")) {
        "wss://" + built.removePrefix("https://")
    } else {
        "ws://" + built.removePrefix("http://")
    }
}

internal fun buildMossSessionUpdate(
    config: RealtimeModelConfig,
    instructions: String,
    context: List<RealtimeContextMessage>
): Map<String, Any> {
    val session = linkedMapOf<String, Any>(
        "instructions" to buildMossLiveInstructions(instructions, context)
    )
    MossMedia.replyLanguage(config.language)?.let { session["reply_language"] = it }
    return mapOf("action" to "session.update", "session" to session)
}

internal fun buildMossMediaConfigure(): Map<String, Any> = mapOf(
    "action" to "media.configure",
    "profile" to "standard",
    "input_audio" to mapOf("format" to "pcm16"),
    "output_audio" to mapOf(
        "format" to "pcm16",
        "sample_rate" to MossMedia.LIVE_OUTPUT_SAMPLE_RATE
    ),
    "playback" to "server"
)

private fun buildMossLiveInstructions(
    instructions: String,
    context: List<RealtimeContextMessage>
): String {
    val base = instructions.trim().take(12_000).ifBlank {
        "自然地进行简洁的语音对话，并使用用户当前使用的语言回答。"
    }
    val history = trimRealtimeContext(context, 3_500)
    if (history.isEmpty()) return base
    val conversation = history.joinToString("\n") { message ->
        val role = if (message.role.equals("user", true) || message.role.equals("human", true)) "用户" else "AI"
        "$role: ${message.content.trim()}"
    }
    val combined = "$base\n\n以下是之前的对话记录，请在此基础上延续对话：\n$conversation"
    return combined.take(16_000)
}

internal fun mossErrorMessage(event: JsonObject): String? {
    val data = event.get("data")?.takeIf { it.isJsonObject }?.asJsonObject
    val error = data?.get("error") ?: event.get("error") ?: return null
    if (error.isJsonNull) return null
    if (error.isJsonPrimitive) return error.asString.takeIf { it.isNotBlank() }
    if (error.isJsonObject) {
        val obj = error.asJsonObject
        val message = obj.string("message").orEmpty()
        val code = obj.string("code").orEmpty()
        return listOf(code, message).filter { it.isNotBlank() }.joinToString(": ").ifBlank { obj.toString() }
    }
    return error.toString()
}

private fun JsonObject.string(key: String): String? =
    get(key)?.takeIf { it.isJsonPrimitive }?.asString
