package com.nekobot.app.ui.screens.chat

import android.Manifest
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.nekobot.app.R
import com.nekobot.app.ServiceContainer
import com.nekobot.app.data.repository.Resource
import com.nekobot.app.ui.components.resolveAvatarUrl
import kotlinx.coroutines.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal class NovelSpeech(private val context: Context, private val scope: CoroutineScope) {
    var recording by mutableStateOf(false)
        private set
    var transcribing by mutableStateOf(false)
        private set
    var playing by mutableStateOf(false)
        private set
    val listening get() = recording || transcribing
    lateinit var requestMic: () -> Unit
    lateinit var onText: (String) -> Unit

    private fun error(message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    private val controller = LiveAudioController(
        context, scope, onSpectrum = {}, onAutoStop = { finish() },
        onPlaybackComplete = { playing = false }, onError = { playing = false; error(it) },
        visualizePlayback = false
    )

    fun start() {
        stopPlayback()
        if (!listening) recording = controller.startRecording()
    }

    fun cancel() {
        recording = false
        controller.cancelRecording()
    }

    fun finish() {
        if (!recording) return
        recording = false
        val file = controller.finishRecording() ?: return error(context.getString(R.string.chat_voice_no_text))
        transcribing = true
        scope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) { file.readBytes() }
                val language = context.resources.configuration.locales[0].language
                when (val result = ServiceContainer.unified.transcribeAudio(bytes, file.name, language)) {
                    is Resource.Success -> {
                        val text = result.data.text
                        if (!text.isNullOrBlank()) onText(text.trim())
                        else error(context.getString(R.string.chat_voice_no_text))
                    }
                    is Resource.Error -> error(context.getString(R.string.chat_voice_recognize_failed, result.message))
                    Resource.Loading -> Unit
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error(context.getString(R.string.chat_voice_recognize_failed, e.message.orEmpty()))
            } finally {
                transcribing = false
                file.delete()
            }
        }
    }

    private var voice: NovelVoicePlayer? = null
    fun progress() = voice?.progress()
    var narrating = false
    fun mouthOpening() = if (narrating) 0f else voice?.mouthOpening() ?: -1f

    fun play(audio: String, onEnded: () -> Unit) {
        if (listening) return
        val url = resolveAvatarUrl(audio) ?: return
        val target = url.toHttpUrlOrNull()
        val token = if (target != null) {
            val server = ServiceContainer.prefs.serverUrl.toHttpUrlOrNull()
            ServiceContainer.prefs.token.takeIf {
                server != null && target.scheme == server.scheme && target.host == server.host && target.port == server.port
            }
        } else null
        stopPlayback()
        try {
            val next = NovelVoicePlayer(context, token) { success ->
                stopPlayback()
                if (success) onEnded() else error(context.getString(R.string.live_playback_failed))
            }
            voice = next
            playing = true
            next.start(url)
        } catch (_: Exception) {
            stopPlayback()
            error(context.getString(R.string.live_playback_failed))
        }
    }

    fun stopPlayback() {
        voice?.release()
        voice = null
        playing = false
    }
}

@Composable
internal fun rememberNovelSpeech(active: Boolean, onText: (String) -> Unit): NovelSpeech {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val speech = remember(context, scope) { NovelSpeech(context, scope) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) speech.start() else Toast.makeText(context, R.string.chat_voice_permission_required, Toast.LENGTH_SHORT).show()
    }
    SideEffect {
        speech.requestMic = { permission.launch(Manifest.permission.RECORD_AUDIO) }
        speech.onText = onText
    }
    DisposableEffect(speech, active) {
        onDispose {
            if (active) {
                speech.cancel()
                speech.stopPlayback()
            }
        }
    }
    return speech
}
