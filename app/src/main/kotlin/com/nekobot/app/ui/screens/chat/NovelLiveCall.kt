package com.nekobot.app.ui.screens.chat

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nekobot.app.R
import java.nio.ByteBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

internal fun interface NovelLiveTurn {
    fun start(audio: Flow<ByteArray>, callbacks: LiveRealtimeTurnCallbacks): Job
}

/** 通话只在视觉小说前台存活。每轮独立持有输入流、播放时钟和字幕。 */
internal class NovelLiveCall(private val context: Context, private val scope: CoroutineScope) {
    var phase by mutableStateOf(LiveConversationPhase.Connecting)
        private set
    var subtitle by mutableStateOf("")
        private set
    var fromUser by mutableStateOf(false)
        private set
    var beat by mutableStateOf(LiveBeat())
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var recordingVoice by mutableStateOf(false)
        private set
    val speaking get() = phase == LiveConversationPhase.Speaking

    private var turn: NovelLiveTurn? = null
    private var gate = NovelVoiceGate()
    private var input: Channel<ByteArray>? = null
    private var request: Job? = null
    private var timer: Job? = null
    private var clock: Job? = null
    private var levels = NovelMouthLevels()
    private var narrating = false
    private var reply = ""
    private var receivedBytes = 0L
    private var complete = false
    private val audio = LiveAudioController(
        context, scope, onSpectrum = {}, onAutoStop = {},
        onPlaybackComplete = ::playbackEnded, onError = ::fail, visualizePlayback = false
    )

    suspend fun connect(prepare: suspend () -> NovelLiveTurn) {
        try {
            turn = prepare()
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            listen()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(e.message ?: context.getString(R.string.novel_live_config))
        }
    }

    fun listen() {
        release()
        error = null
        gate = NovelVoiceGate()
        recordingVoice = false
        beat = LiveBeat()
        phase = LiveConversationPhase.Listening
        audio.startRealtimeRecording(::acceptFrame)
    }

    internal fun acceptFrame(frame: ByteArray) {
        if (phase != LiveConversationPhase.Listening) return
        gate.accept(frame) { chunk ->
            if (input == null && phase == LiveConversationPhase.Listening) beginTurn()
            input?.trySend(chunk)
        }
        if (gate.finished) finishSpeaking()
    }

    private fun beginTurn() {
        val frames = Channel<ByteArray>(Channel.UNLIMITED)
        input = frames
        recordingVoice = true
        subtitle = ""
        fromUser = true
        reply = ""
        narrating = false
        receivedBytes = 0
        complete = false
        try {
            request = checkNotNull(turn).start(frames.receiveAsFlow(), LiveRealtimeTurnCallbacks(
                onConnected = {},
                onUserTranscript = { text, _ ->
                    if (fromUser && text.isNotBlank()) subtitle = text
                },
                onAssistantTranscript = { text, _ ->
                    if (text.isNotBlank()) reply = text
                },
                onAudioDelta = ::play,
                onCompleted = {
                    complete = true
                    timer?.cancel()
                    if (speaking) audio.finishRealtimePlayback() else playbackEnded()
                },
                onError = ::fail
            ))
        } catch (e: Exception) {
            fail(e.message ?: context.getString(R.string.live_realtime_failed))
        }
    }

    fun finishSpeaking() {
        val frames = input ?: return
        if (!recordingVoice) return
        audio.cancelRecording()
        recordingVoice = false
        phase = LiveConversationPhase.Thinking
        // 手动结束一个短词时补齐部分服务要求的最短 500 ms 输入。
        if (gate.sentBytes < 16_000) frames.trySend(ByteArray(16_000 - gate.sentBytes))
        frames.close()
        timer = scope.launch {
            delay(120_000)
            fail(context.getString(R.string.live_realtime_failed))
        }
    }

    private fun play(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        if (!speaking) {
            if (recordingVoice) finishSpeaking()
            val meter = NovelMouthLevels().apply { flush(24_000, 1, 2) }
            levels = meter
            if (!audio.startRealtimePlayback { meter.handleBuffer(ByteBuffer.wrap(it)) }) return
            phase = LiveConversationPhase.Speaking
            fromUser = false
            subtitle = ""
            clock = scope.launch { followPlayback() }
        }
        receivedBytes += bytes.size
        audio.writeRealtimeAudio(bytes)
    }

    fun mouthOpening() = if (speaking && !narrating) levels.opening(audio.realtimePositionMs()) else 0f

    private suspend fun followPlayback() {
        var text = ""
        var timing = NovelTiming("", true)
        var shown = 0
        while (speaking) {
            if (text != reply) {
                text = reply
                timing = NovelTiming(text, true)
                shown = shown.coerceAtMost(text.commonPrefixWith(subtitle).length)
            }
            // 字幕可能早于音频到达，按扬声器时钟推进，已展示的文字不因后续音频分块回退。
            val receivedMs = (receivedBytes / 48).coerceAtLeast(1)
            val duration = if (complete) receivedMs else maxOf(receivedMs, timing.duration.toLong())
            val elapsed = audio.realtimePositionMs() * timing.duration / duration
            val tick = timing.ticks.lastOrNull { it.startMs <= elapsed }
            if (tick != null && tick.offset > shown) {
                narrating = tick.narrating
                shown = tick.offset
                subtitle = text.take(shown)
                timing.ticks.lastOrNull { it.offset <= shown && it.beat != null }?.beat?.let { beat = it }
            }
            delay(32)
        }
    }

    private fun playbackEnded() {
        clock?.cancel()
        subtitle = reply
        fromUser = false
        phase = LiveConversationPhase.Connecting
        timer = scope.launch {
            delay(180)
            listen()
        }
    }

    private fun fail(message: String) {
        release()
        phase = LiveConversationPhase.Error
        error = message
    }

    fun release() {
        timer?.cancel()
        clock?.cancel()
        request?.cancel()
        request = null
        input?.cancel()
        input = null
        audio.release()
    }
}
