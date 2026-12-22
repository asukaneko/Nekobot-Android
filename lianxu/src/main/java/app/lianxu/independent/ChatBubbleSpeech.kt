package app.lianxu.independent

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal fun splitSpeechChunks(text:String, maxCodePoints:Int=BreezeBlueSpeechProvider.MAX_TEXT): List<String> {
    require(maxCodePoints > 0)
    if (text.isBlank()) return emptyList()
    return buildList {
        var start = 0
        while (start < text.length) {
            var end = start
            var sentence = start
            var comma = start
            var count = 0
            while (end < text.length && count++ < maxCodePoints) {
                val point = text.codePointAt(end)
                end += Character.charCount(point)
                if (point < 65536) when (point.toChar()) {
                    in "。\n！？!?；;." -> sentence = end
                    in "，,、" -> comma = end
                }
            }
            if (end < text.length) end = when {
                sentence > start -> sentence
                comma > start -> comma
                else -> end
            }
            add(text.substring(start,end))
            start = end
        }
    }
}

private val speechCacheLock = Mutex()
internal class ChatBubbleSpeech(
    private val context:Context, private val role:String, private val scope:CoroutineScope,
    private val account:BreezeVoiceAccount, private val player:ChatVoicePlayback
) {
    var key by mutableStateOf<String?>(null)
        private set
    private var playing by mutableStateOf<File?>(null)
    val seconds get() = playing?.let { player.remainingSecondsFor(it) }
    private var job:Job? = null

    fun stop() {
        job?.cancel()
        job = null
        if (key != null) player.release()
        key = null
        playing = null
    }

    fun start(id:String,text:String,target:VoiceTarget,onError:(String)->Unit) {
        stop()
        player.cancelChain()
        key = id
        job = scope.launch {
            try {
                for (chunk in splitSpeechChunks(text)) {
                    if (chunk.isBlank()) continue
                    playing = null
                    val (file,duration) = withContext(Dispatchers.IO) { audio(chunk,target) }
                    check(account.manualSpeechStatus(role) == ManualSpeechStatus.Ready(target))
                    val done = CompletableDeferred<Unit>()
                    playing = file
                    player.play(file,duration,{done.complete(Unit)},{done.completeExceptionally(IllegalStateException())})
                    done.await()
                }
            } catch (e:CancellationException) {
                throw e
            } catch (e:Exception) {
                onError(when ((e as? BreezeBlueSpeechException)?.code) {
                    401,403 -> "语音密钥已失效，请重新连接语音服务。"
                    404 -> "这个音色已不可用，请给角色重新选择音色。"
                    429 -> "语音服务正忙，请稍后再试。"
                    else -> "朗读未完成，请检查语音设置或稍后再试。"
                })
            } finally {
                if (isActive) { playing = null; key = null }
            }
        }
    }

    private suspend fun audio(chunk:String,target:VoiceTarget) = speechCacheLock.withLock {
        check(account.manualSpeechStatus(role) == ManualSpeechStatus.Ready(target))
        val hash = stableDigest(listOf("manual-speak-v1",target.account,target.voice,chunk).joinToString("\u0000"))
        val file = ChatVoiceDelivery.file(context, hash)
        val dir = requireNotNull(file.parentFile).apply { mkdirs() }
        if (file.isFile) {
            val duration = runCatching { VoiceAudio.decode(file).durationMs }.getOrNull()
            if (duration != null && duration > 0) return@withLock file to duration
        }
        val bytes = account.synthesizeManual(role,chunk,target)
        val temp = File.createTempFile("speech-", ".tmp", dir)
        try {
            temp.writeBytes(bytes)
            val duration = VoiceAudio.decode(temp).durationMs
            check(duration > 0)
            currentCoroutineContext().ensureActive()
            Files.move(temp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            file to duration
        } finally { temp.delete() }
    }
}

@Composable
internal fun rememberBubbleSpeech(role:String,account:BreezeVoiceAccount,player:ChatVoicePlayback):ChatBubbleSpeech {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val speech = remember(role,account,player) { ChatBubbleSpeech(context,role,scope,account,player) }
    DisposableEffect(speech,lifecycle) {
        player.onVoiceTap = speech::stop
        val observer = LifecycleEventObserver { _,event -> if(event==Lifecycle.Event.ON_STOP) speech.stop() }
        lifecycle.addObserver(observer)
        onDispose { player.onVoiceTap=null; speech.stop(); lifecycle.removeObserver(observer) }
    }
    return speech
}

@Composable
internal fun BubbleSpeechPill(speech:ChatBubbleSpeech,id:String) {
    if (speech.key != id) return
    val seconds = speech.seconds
    Row(Modifier.clip(CircleShape).background(Paper).clickable { speech.stop() }.heightIn(min=40.dp)
        .testTag("chat-speak-pill").padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        if(seconds==null) CircularProgressIndicator(Modifier.size(14.dp),strokeWidth=2.dp) else VoiceSpeaker(true)
        Text(if(seconds==null)"正在生成声音…" else "正在朗读 ${seconds}″",style=MaterialTheme.typography.bodySmall,color=Ink)
        Text(if(seconds==null)"取消" else "停止",style=MaterialTheme.typography.labelSmall,color=GreenText)
    }
}
