package com.nekobot.app.ui.screens.chat

import kotlin.math.sqrt

/** 16 kHz PCM16。连续两帧有人声才接通，保留开口前的短缓冲，避免切掉首字。 */
internal class NovelVoiceGate {
    companion object {
        const val FRAME_BYTES = 1280 // 40 ms
        private const val BYTES_PER_MS = 32
    }

    private val prefix = ArrayDeque<ByteArray>()
    private var consecutive = 0
    private var quietBytes = 0
    private var noise = .002
    var sentBytes = 0
        private set
    val finished get() = quietBytes >= 600 * BYTES_PER_MS || sentBytes >= 60_000 * BYTES_PER_MS

    fun accept(frame: ByteArray, send: (ByteArray) -> Unit) {
        if (frame.size < 2 || finished) return
        var energy = 0.0
        for (i in 0 until frame.lastIndex step 2) {
            val sample = ((frame[i].toInt() and 255) or (frame[i + 1].toInt() shl 8)) / 32768.0
            energy += sample * sample
        }
        val rms = sqrt(energy / (frame.size / 2))
        val voiced = rms >= maxOf(.009, noise * 2.5)
        if (sentBytes == 0) {
            if (!voiced) noise = noise * .94 + rms * .06
            prefix.addLast(frame)
            if (prefix.size > 7) prefix.removeFirst()
            consecutive = if (voiced) consecutive + 1 else 0
            if (consecutive < 2) return
            while (prefix.isNotEmpty()) {
                val chunk = prefix.removeFirst()
                sentBytes += chunk.size
                send(chunk)
            }
        } else {
            quietBytes = if (voiced) 0 else quietBytes + frame.size
            sentBytes += frame.size
            send(frame)
        }
    }
}
