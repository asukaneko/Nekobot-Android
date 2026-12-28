package com.nekobot.app.data.local.ai

import com.google.gson.JsonParser
import com.nekobot.app.data.local.db.LocalAiModelEntity
import java.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.ByteString
import org.junit.Assert.*
import org.junit.Test

class NativeLiveProtocolsTest {
    @Test fun microphoneUploadsBeforeEndOfSpeechAndCommitsOnce() = runBlocking {
        for (provider in listOf("grok", "google")) {
            val server = MockWebServer()
            val first = CompletableDeferred<Unit>()
            val frames = mutableListOf<Byte>()
            var commits = 0
            server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onMessage(socket: WebSocket, text: String) {
                    val event = JsonParser.parseString(text).asJsonObject
                    val type = event.get("type")?.asString
                    val input = event.getAsJsonObject("realtimeInput")
                    when {
                        event.has("setup") -> socket.send("""{"setupComplete":{}}""")
                        type == "session.update" -> socket.send("""{"type":"session.updated"}""")
                        type == "input_audio_buffer.append" || input?.has("audio") == true -> {
                            val encoded = event.get("audio") ?: input.getAsJsonObject("audio").get("data")
                            frames.addAll(Base64.getDecoder().decode(encoded.asString).toList())
                            first.complete(Unit)
                        }
                        type == "input_audio_buffer.commit" -> {
                            commits++
                            socket.send("""{"type":"input_audio_buffer.committed"}""")
                        }
                        type == "response.create" -> {
                            socket.send("""{"type":"conversation.item.input_audio_transcription.completed","transcript":"test"}""")
                            socket.send("""{"type":"response.audio_transcript.done","transcript":"reply"}""")
                            socket.send("""{"type":"response.done","response":{"status":"completed"}}""")
                        }
                        input?.has("activityEnd") == true -> {
                            commits++
                            socket.send("""{"serverContent":{"outputTranscription":{"text":"reply"},"turnComplete":true}}""")
                        }
                    }
                }
                override fun onClosing(socket: WebSocket, code: Int, reason: String) { socket.close(code, reason) }
            }))
            server.start()
            try {
                val model = config(provider).copy(baseUrl = server.url("/live").toString(), appendBaseUrlPath = false)
                val mic = flow {
                    emit(byteArrayOf(1, 2))
                    first.await()
                    assertEquals(0, commits)
                    emit(byteArrayOf(3, 4))
                }
                val events = withTimeout(8000) { RealtimeVoiceClient().streamTurn(model, "role", emptyList(), mic).toList() }
                assertEquals("reply", events.filterIsInstance<RealtimeVoiceEvent.Completed>().single().assistantTranscript)
                assertEquals(1, commits)
                assertArrayEquals(byteArrayOf(1, 2, 3, 4), frames.toByteArray())
            } finally { server.shutdown() }
        }
    }

    @Test fun grokTurnDisablesVadAndUsesCompatibleEvents() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                val event = JsonParser.parseString(text).asJsonObject
                when (event.get("type").asString) {
                    "session.update" -> {
                        assertTrue(event.getAsJsonObject("session").get("turn_detection").isJsonNull)
                        webSocket.send("""{"type":"session.updated"}""")
                    }
                    "input_audio_buffer.append" -> assertArrayEquals(byteArrayOf(1, 2, 3, 4), Base64.getDecoder().decode(event.get("audio").asString))
                    "input_audio_buffer.commit" -> webSocket.send("""{"type":"input_audio_buffer.committed"}""")
                    "response.create" -> {
                        webSocket.send("""{"type":"conversation.item.input_audio_transcription.completed","transcript":"hello"}""")
                        webSocket.send("""{"type":"response.audio_transcript.done","transcript":"welcome"}""")
                        webSocket.send("""{"type":"response.audio.delta","delta":"AQI="}""")
                        webSocket.send("""{"type":"response.done","response":{"status":"completed"}}""")
                    }
                }
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(code, reason) }
        }))
        server.start()
        try {
            val config = config("grok").copy(baseUrl = server.url("/v1").toString())
            val events = withTimeout(8_000) { RealtimeVoiceClient().streamTurn(config, "role", emptyList(), byteArrayOf(1, 2, 3, 4)).toList() }
            assertEquals("welcome", events.filterIsInstance<RealtimeVoiceEvent.Completed>().single().assistantTranscript)
            assertEquals("hello", events.filterIsInstance<RealtimeVoiceEvent.Completed>().single().userTranscript)
            assertEquals("grok-voice-latest", server.takeRequest().requestUrl!!.queryParameter("model"))
        } finally { server.shutdown() }
    }

    @Test fun stepfunRealtimeCompletesTurnUsingOriginalOpenAiEvents() = runBlocking {
        val server = MockWebServer()
        val received = mutableListOf<String>()
        server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
            override fun onMessage(socket: WebSocket, text: String) {
                received += text
                val event = JsonParser.parseString(text).asJsonObject
                when (event.get("type").asString) {
                    "session.update" -> {
                        val session = event.getAsJsonObject("session")
                        assertEquals("realtime", session.get("type").asString)
                        assertEquals("audio", session.getAsJsonArray("output_modalities").single().asString)
                        assertFalse(session.has("modalities"))
                        val audio = session.getAsJsonObject("audio")
                        assertEquals(24000, audio.getAsJsonObject("input").getAsJsonObject("format").get("rate").asInt)
                        assertTrue(audio.getAsJsonObject("input").get("turn_detection").isJsonNull)
                        assertEquals(24000, audio.getAsJsonObject("output").getAsJsonObject("format").get("rate").asInt)
                        socket.send("""{"type":"session.updated"}""")
                    }
                    "input_audio_buffer.commit" ->
                        socket.send("""{"type":"input_audio_buffer.committed"}""")
                    "response.create" -> {
                        assertEquals("audio", event.getAsJsonObject("response").getAsJsonArray("output_modalities").single().asString)
                        socket.send("""{"type":"conversation.item.input_audio_transcription.completed","transcript":"你好"}""")
                        socket.send("""{"type":"response.text.delta","delta":"你好"}""")
                        socket.send("""{"type":"response.audio_transcript.delta","delta":"你好"}""")
                        socket.send("""{"type":"response.audio_transcript.done","transcript":"你好"}""")
                        socket.send("""{"type":"response.audio.delta","delta":"AQI="}""")
                        socket.send("""{"type":"response.done","response":{"status":"completed"}}""")
                    }
                }
            }
            override fun onClosing(socket: WebSocket, code: Int, reason: String) { socket.close(code, reason) }
        }))
        server.start()
        try {
            val config = config("stepfun").copy(baseUrl = server.url("/v1").toString())
            val events = withTimeout(8_000) {
                RealtimeVoiceClient().streamTurn(
                    config,
                    "角色设定",
                    listOf(RealtimeContextMessage("user", "之前的对话"), RealtimeContextMessage("assistant", "历史回复")),
                    byteArrayOf(1, 2, 3, 4)
                ).toList()
            }
            val request = server.takeRequest()
            assertEquals("/v1/realtime", request.requestUrl?.encodedPath)
            assertEquals(REALTIME_STEPFUN_DEFAULT_MODEL, request.requestUrl?.queryParameter("model"))
            assertEquals("Bearer test", request.getHeader("Authorization"))
            val outgoing = received.map { JsonParser.parseString(it).asJsonObject }
            assertEquals(listOf("session.update", "conversation.item.create", "conversation.item.create",
                "input_audio_buffer.append", "input_audio_buffer.commit", "response.create"),
                outgoing.map { it.get("type").asString })
            assertEquals(outgoing.size, outgoing.map { it.get("event_id").asString }.distinct().size)
            val history = outgoing.filter { it.get("type").asString == "conversation.item.create" }
            assertEquals(buildRealtimeContextEvents(listOf(
                RealtimeContextMessage("user", "之前的对话"), RealtimeContextMessage("assistant", "历史回复")
            ), assistantContentType = "text"), history.map { it.deepCopy().apply { remove("event_id") } })
            assertEquals("text", history.last().getAsJsonObject("item")
                .getAsJsonArray("content")[0].asJsonObject.get("type").asString)
            assertArrayEquals(resampleRealtimeInput(byteArrayOf(1, 2, 3, 4)),
                Base64.getDecoder().decode(outgoing.first { it.has("audio") }.get("audio").asString))
            assertEquals("你好", events.filterIsInstance<RealtimeVoiceEvent.Completed>().single().userTranscript)
            assertEquals("你好", events.filterIsInstance<RealtimeVoiceEvent.Completed>().single().assistantTranscript)
            assertArrayEquals(byteArrayOf(1, 2), events.filterIsInstance<RealtimeVoiceEvent.AudioDelta>().single().pcm16)
        } finally { server.shutdown() }
    }

    @Test fun geminiLiveCompletesNativeWebSocketRoundTrip() = runBlocking {
        val server = MockWebServer()
        val received = mutableListOf<String>()
        server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
            override fun onMessage(socket: WebSocket, text: String) {
                received += text
                val event = JsonParser.parseString(text).asJsonObject
                if (event.has("setup")) socket.send("""{"setupComplete":{}}""")
                if (event.getAsJsonObject("realtimeInput")?.has("activityEnd") == true) {
                    socket.send("""{"serverContent":{"inputTranscription":{"text":"你好"}}}""")
                    socket.send("""{"serverContent":{"outputTranscription":{"text":"欢迎"},"modelTurn":{"parts":[{"inlineData":{"mimeType":"audio/pcm;rate=24000","data":"AQI="}}]}}}""")
                    socket.send("""{"serverContent":{"turnComplete":true}}""")
                }
            }
            override fun onClosing(socket: WebSocket, code: Int, reason: String) { socket.close(code, reason) }
        }))
        server.start()
        try {
            val config = config("google").copy(baseUrl = server.url("/live").toString(), appendBaseUrlPath = false)
            val events = withTimeout(8_000) {
                RealtimeVoiceClient().streamTurn(config, "角色设定", listOf(RealtimeContextMessage("user", "历史")), byteArrayOf(1, 2, 3, 4)).toList()
            }
            val setup = JsonParser.parseString(received.first()).asJsonObject.getAsJsonObject("setup")
            assertTrue(setup.getAsJsonObject("systemInstruction").toString().contains("历史"))
            assertTrue(setup.getAsJsonObject("realtimeInputConfig").getAsJsonObject("automaticActivityDetection").get("disabled").asBoolean)
            val audio = received.map { JsonParser.parseString(it).asJsonObject.getAsJsonObject("realtimeInput") }.filterNotNull()
                .first { it.has("audio") }.getAsJsonObject("audio")
            assertEquals("audio/pcm;rate=16000", audio.get("mimeType").asString)
            assertArrayEquals(byteArrayOf(1, 2, 3, 4), Base64.getDecoder().decode(audio.get("data").asString))
            assertEquals("你好", events.filterIsInstance<RealtimeVoiceEvent.Completed>().single().userTranscript)
            assertEquals("欢迎", events.filterIsInstance<RealtimeVoiceEvent.Completed>().single().assistantTranscript)
            assertArrayEquals(byteArrayOf(1, 2), events.filterIsInstance<RealtimeVoiceEvent.AudioDelta>().single().pcm16)
        } finally { server.shutdown() }
    }

    @Test fun geminiProbeWaitsForSetupAndReportsErrors() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
            override fun onMessage(socket: WebSocket, text: String) {
                socket.send("""{"error":{"message":"model unavailable"}}""")
            }
        }))
        server.start()
        try {
            val result = RealtimeVoiceClient().testConnection(config("gemini").copy(baseUrl = server.url("/live").toString(), appendBaseUrlPath = false))
            assertTrue(result.isFailure)
            assertEquals("model unavailable", result.exceptionOrNull()?.message)
        } finally { server.shutdown() }
    }

    @Test fun grokSessionUsesItsVoiceAndSeparateInputOutputRates() {
        val config = config("grok")
        val session = buildRealtimeSessionUpdate(config, "角色").getAsJsonObject("session")
        assertEquals("eve", session.get("voice").asString)
        assertTrue(session.get("turn_detection").isJsonNull)
        assertFalse(session.has("type"))
        assertEquals(16000, session.getAsJsonObject("audio").getAsJsonObject("input").getAsJsonObject("format").get("rate").asInt)
        assertEquals(24000, session.getAsJsonObject("audio").getAsJsonObject("output").getAsJsonObject("format").get("rate").asInt)
        assertFalse(buildRealtimeResponseCreate(config).has("response"))
    }

    @Test fun liveUrlPreservesProxyPrefixAndReplacesKey() {
        val url = buildGeminiLiveWebSocketUrl(config("google").copy(baseUrl = "https://proxy.test/prefix/v1beta?region=cn&key=old"))
        assertEquals("wss://proxy.test/prefix/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?region=cn&key=test", url)
    }

    @Test fun resamplingKeepsDurationAndSignedSamples() {
        val output = resampleRealtimeInput(byteArrayOf(0, 0, -24, 3))
        assertArrayEquals(byteArrayOf(0, 0, -102, 2, -24, 3), output)
        assertEquals(48_000, resampleRealtimeInput(ByteArray(32_000)).size)
        assertEquals(0, resampleRealtimeInput(byteArrayOf()).size)
        assertEquals(0, resampleRealtimeInput(byteArrayOf(1, 2)).size % 2)
    }

    @Test fun stepfunLiveEntityDefaultsToStepAudioRealtime() {
        val config = config("stepfun")
        assertEquals(REALTIME_STEPFUN_DEFAULT_MODEL, config.model)
        assertEquals(REALTIME_STEPFUN_DEFAULT_BASE_URL, config.baseUrl)
        assertEquals(REALTIME_STEPFUN_DEFAULT_VOICE, config.voice)
        assertTrue(config.isStepfunRealtime)
    }

    @Test fun mossLiveEntityDefaultsToMossLiveModel() {
        val config = config("moss")
        assertEquals(MossMedia.LIVE_MODEL, config.model)
        assertEquals(MossMedia.BASE_URL, config.baseUrl)
        assertEquals(MossMedia.DEFAULT_LIVE_VOICE, config.voice)
        assertTrue(config.isMossLive)
    }

    @Test fun mossLiveCompletesNativeWebSocketRoundTrip() = runBlocking<Unit> {
        val server = MockWebServer()
        val received = mutableListOf<String>()
        var receivedAudio = ByteArray(0)
        server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
            override fun onMessage(socket: WebSocket, text: String) {
                received += text
                val event = JsonParser.parseString(text).asJsonObject
                when (event.get("action").asString) {
                    "attach_session" -> socket.send(
                        """{"action":"session_attached","data":{"session_id":"demo-session","memory_scope":"session","delegation":"none"}}"""
                    )
                    "change_voice" -> {
                        assertEquals(MossMedia.DEFAULT_LIVE_VOICE, event.get("voice_name").asString)
                        socket.send("""{"action":"voice_changed","data":{"name":"${MossMedia.DEFAULT_LIVE_VOICE}"}}""")
                    }
                    "session.update" -> {
                        val session = event.getAsJsonObject("session")
                        assertTrue(session.get("instructions").asString.contains("角色设定"))
                        assertTrue(session.get("instructions").asString.contains("历史"))
                        assertEquals("zh", session.get("reply_language").asString)
                        socket.send(
                            """{"action":"session.updated","data":{"error":"","reply_language":"zh","tools":[]}}"""
                        )
                    }
                    "media.configure" -> {
                        val output = event.getAsJsonObject("output_audio")
                        assertEquals("pcm16", output.get("format").asString)
                        assertEquals(MossMedia.LIVE_OUTPUT_SAMPLE_RATE, output.get("sample_rate").asInt)
                        assertEquals("pcm16", event.getAsJsonObject("input_audio").get("format").asString)
                        assertEquals("server", event.get("playback").asString)
                        socket.send(
                            """{"action":"media.configured","data":{"error":"","profile":"standard","output_audio":{"format":"pcm16","sample_rate":24000,"channels":1,"framing":"s16le"},"input_audio":{"format":"pcm16","sample_rate":16000,"channels":1,"framing":"s16le"},"playback":"server"}}"""
                        )
                    }
                    "mic_state" -> assertTrue(event.get("enabled").asBoolean)
                    "response.create" -> assertTrue(event.getAsJsonObject("response").has("instructions"))
                    "session.close" -> {
                        socket.send(
                            """{"action":"session.closed","data":{"session_id":"demo-session","usage":{"total_duration_ms":1200}}}"""
                        )
                        socket.close(1000, "closed")
                    }
                }
            }

            override fun onMessage(socket: WebSocket, bytes: ByteString) {
                if (receivedAudio.isNotEmpty()) return
                receivedAudio = bytes.toByteArray()
                socket.send("""{"action":"input.transcript.updated","data":{"text":"你好","turn":"1"}}""")
                socket.send("""{"action":"input.transcript.done","data":{"text":"你好","turn":"1"}}""")
                socket.send("""{"action":"input.completed","data":{"turn":"1","outcome":"response","run_id":"run-1"}}""")
                socket.send("""{"action":"response.created","data":{"run_id":"run-1","turn_id":"turn-1","kind":"speech"}}""")
                socket.send("""{"action":"output.transcript.updated","data":{"text":"欢迎","run_id":"run-1","turn_id":"turn-1"}}""")
                socket.send("""{"action":"output.transcript.done","data":{"text":"欢迎","run_id":"run-1","turn_id":"turn-1"}}""")
                socket.send("""{"action":"response.audio.context","data":{"run_id":"run-1","turn_id":"turn-1","chunk_id":"chunk-1"}}""")
                socket.send(ByteString.of(1, 2, 3))
                socket.send("""{"action":"response.audio.done","data":{"run_id":"run-1","turn_id":"turn-1"}}""")
                socket.send("""{"action":"response.ended","data":{"status":"completed","run_id":"run-1","turn_id":"turn-1"}}""")
            }

            override fun onClosing(socket: WebSocket, code: Int, reason: String) {
                socket.close(code, reason)
            }
        }))
        server.start()
        try {
            val events = withTimeout(8_000) {
                RealtimeVoiceClient().streamTurn(
                    config = config("moss").copy(baseUrl = server.url("/v1").toString()),
                    instructions = "角色设定",
                    context = listOf(RealtimeContextMessage("user", "历史")),
                    pcm16 = byteArrayOf(1, 2, 3, 4)
                ).toList()
            }
            events.filterIsInstance<RealtimeVoiceEvent.Failure>().firstOrNull()?.let { failure ->
                fail("MOSS Live returned Failure: ${failure.message}, events=$events")
            }
            val completed = events.filterIsInstance<RealtimeVoiceEvent.Completed>().single()
            assertEquals("你好", completed.userTranscript)
            assertEquals("欢迎", completed.assistantTranscript)
            assertArrayEquals(byteArrayOf(1, 2, 3), events.filterIsInstance<RealtimeVoiceEvent.AudioDelta>().single().pcm16)
            assertArrayEquals(byteArrayOf(1, 2, 3, 4), receivedAudio)
            val request = server.takeRequest()
            assertEquals("/v1/realtime", request.requestUrl?.encodedPath)
            assertEquals(MossMedia.LIVE_MODEL, request.requestUrl?.queryParameter("model"))
            assertEquals("Bearer test", request.getHeader("Authorization"))
            val actions = received.map { JsonParser.parseString(it).asJsonObject.get("action").asString }
            assertEquals(
                listOf("attach_session", "change_voice", "session.update", "media.configure", "mic_state", "session.close"),
                actions
            )
        } finally {
            server.shutdown()
        }
    }

    @Test fun mossLiveProbeWaitsForSessionUpdate() = runBlocking<Unit> {
        val server = MockWebServer()
        val received = mutableListOf<String>()
        server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
            override fun onMessage(socket: WebSocket, text: String) {
                received += text
                val event = JsonParser.parseString(text).asJsonObject
                when (event.get("action").asString) {
                    "attach_session" -> socket.send(
                        """{"action":"session_attached","data":{"session_id":"probe-session","memory_scope":"session","delegation":"none"}}"""
                    )
                    "change_voice" -> socket.send("""{"action":"voice_changed","data":{"name":"probe"}}""")
                    "session.update" -> socket.send("""{"action":"session.updated","data":{"error":""}}""")
                }
            }

            override fun onClosing(socket: WebSocket, code: Int, reason: String) {
                socket.close(code, reason)
            }
        }))
        server.start()
        try {
            val result = RealtimeVoiceClient().testConnection(
                config("moss").copy(baseUrl = server.url("/v1").toString())
            )
            assertTrue(result.exceptionOrNull()?.message, result.isSuccess)
            assertTrue(received.any { JsonParser.parseString(it).asJsonObject.get("action").asString == "session.update" })
        } finally {
            server.shutdown()
        }
    }

    private fun config(provider: String) = LocalAiModelEntity(
        id = "live", name = "Live", protocol = "openai_chat", provider = provider,
        apiKey = "test", baseUrl = "", model = "", purpose = "live", createdAt = "2026-10-14"
    ).toRealtimeModelConfig()
}
