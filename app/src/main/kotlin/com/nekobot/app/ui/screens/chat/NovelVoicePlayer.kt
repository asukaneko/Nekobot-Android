package com.nekobot.app.ui.screens.chat

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/** 解码通常早于扬声器播放。每 30 毫秒记录一次均方根音量，用播放器时钟取值。 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class NovelMouthLevels : TeeAudioProcessor.AudioBufferSink {
    private var window = 1
    private var samples = 0
    private var energy = 0.0
    private val levels = FloatArray(1024)
    private var written = 0

    @Synchronized
    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        window = (sampleRateHz * 30 / 1000 * channelCount).coerceAtLeast(1)
        // 每条语音独立创建播放器。流结束时也会 flush，仍需保留尚未播放的音量。
        if (samples > 0) finishWindow()
    }

    @Synchronized
    override fun handleBuffer(buffer: ByteBuffer) {
        buffer.order(ByteOrder.nativeOrder())
        while (buffer.remaining() >= 2) {
            val value = buffer.short / 32768.0
            energy += value * value
            if (++samples == window) finishWindow()
        }
    }

    private fun finishWindow() {
        val rms = sqrt(energy / samples)
        levels[written++ % levels.size] = ((rms - .006) * 7).coerceIn(0.0, 1.0).toFloat()
        samples = 0
        energy = 0.0
    }

    @Synchronized
    fun opening(ms: Long): Float {
        val index = (ms / 30).toInt()
        if (index !in maxOf(0, written - levels.size) until written) return 0f
        val previous = levels[maxOf(0, index - 1) % levels.size]
        return .7f * levels[index % levels.size] + .3f * previous
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
internal class NovelVoicePlayer(
    context: Context, token: String?, private val finished: (Boolean) -> Unit
) : Player.Listener {
    private val levels = NovelMouthLevels()
    private val renderers = object : DefaultRenderersFactory(context) {
        override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean) =
            DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(TeeAudioProcessor(levels))).build()
    }
    private val http = DefaultHttpDataSource.Factory().apply {
        if (!token.isNullOrBlank()) setDefaultRequestProperties(mapOf("Authorization" to "Bearer $token"))
    }
    private val player = ExoPlayer.Builder(context, renderers)
        .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http)))
        .build()

    fun start(url: String) {
        player.addListener(this)
        player.setMediaItem(MediaItem.fromUri(url))
        player.prepare()
        player.play()
    }

    fun progress(): Double? {
        val duration = player.duration
        return if (duration > 0) (player.currentPosition.toDouble() / duration).coerceIn(0.0, 1.0) else null
    }

    fun mouthOpening(): Float = if (player.isPlaying) levels.opening(player.currentPosition) else 0f

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_ENDED) finished(true)
    }

    override fun onPlayerError(error: PlaybackException) = finished(false)

    fun release() {
        player.removeListener(this)
        player.release()
    }
}
