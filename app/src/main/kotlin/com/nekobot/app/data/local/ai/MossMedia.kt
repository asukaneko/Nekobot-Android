package com.nekobot.app.data.local.ai

import com.nekobot.app.data.model.TtsVoice
import kotlin.math.sqrt

/** MOSS 开放平台的统一地址、模型与媒体参数适配。 */
internal object MossMedia {
    const val BASE_URL = "https://api.moss.cn/v1"
    const val TTS_MODEL = "moss-tts-2.0-flash-preview"
    const val ASR_MODEL = "moss-transcribe-diarize-pro"
    const val IMAGE_MODEL = "moss-image-base-1.0"
    const val LIVE_MODEL = "moss-live-1.1"

    const val DEFAULT_VOICE = "6c3152b1-1d4f-4e49-ade3-09f447712fec"
    const val DEFAULT_LIVE_VOICE = DEFAULT_VOICE

    val VOICES = listOf(
        TtsVoice(id = DEFAULT_VOICE, name = "暖暖", provider = "moss"),
        TtsVoice(id = "6cc93520-3207-4f7a-bca9-2d560b9c306b", name = "沐沐", provider = "moss")
    )

    const val LIVE_INPUT_SAMPLE_RATE = 16_000
    const val LIVE_OUTPUT_SAMPLE_RATE = 24_000
    const val LIVE_AUDIO_CHUNK_BYTES = 3_200
    const val LIVE_TRAILING_SILENCE_MS = 1_500
    const val LIVE_UPLOAD_CHUNK_DELAY_MS = 20L

    private val REPLY_LANGUAGES = setOf(
        "zh", "en", "ja", "ko", "de", "fr", "es", "ru", "it", "pt", "tr", "el", "id", "ms"
    )

    private val TTS_LANGUAGES = mapOf(
        "zh" to "Chinese",
        "en" to "English",
        "ja" to "Japanese",
        "ko" to "Korean",
        "de" to "German",
        "fr" to "French",
        "es" to "Spanish (Spain)",
        "ru" to "Russian",
        "it" to "Italian",
        "pt" to "Portuguese (Portugal)",
        "tr" to "Turkish",
        "el" to "Greek",
        "id" to "Indonesian",
        "ms" to "Malay"
    )

    fun ttsVoice(value: String?): String =
        value?.trim()?.takeIf { it.isNotBlank() && !it.equals("default", true) } ?: DEFAULT_VOICE

    /** 兼容只填写平台域名、完整 /v1 地址和完整接口地址三种写法。 */
    fun endpoint(baseUrl: String, suffix: String, appendPath: Boolean = true): String {
        val base = baseUrl.trim().trimEnd('/').ifBlank { BASE_URL }
        val cleanSuffix = "/${suffix.trimStart('/')}"
        if (!appendPath) return base
        if (base.endsWith(cleanSuffix)) return base
        val normalized = when {
            base.endsWith("/v1") -> base
            base.contains("/v1/") -> base
            else -> "$base/v1"
        }
        return "$normalized$cleanSuffix"
    }

    fun ttsLanguage(code: String?, model: String): String? {
        if (model.trim().startsWith("moss-tts-1.0-pro", ignoreCase = true)) return null
        val normalized = code?.trim()?.lowercase().orEmpty()
        if (normalized.isBlank() || normalized == "auto") return null
        return TTS_LANGUAGES[normalized]
    }

    fun replyLanguage(code: String?): String? =
        code?.trim()?.lowercase()?.takeIf { it in REPLY_LANGUAGES }

    /**
     * MOSS 文生图要求每边 256–2048 且为 16 的倍数，总像素不超过 2097152。
     * 将应用内的常见尺寸对齐到最近的合法值。
     */
    fun imageSize(size: String): String {
        val parts = size.trim().lowercase().replace('×', 'x').split('x', '*')
        var width = parts.getOrNull(0)?.toIntOrNull() ?: 1024
        var height = parts.getOrNull(1)?.toIntOrNull() ?: 1024
        width = align(width)
        height = align(height)
        val maxPixels = 2_097_152L
        if (width.toLong() * height > maxPixels) {
            val scale = sqrt(maxPixels.toDouble() / (width.toDouble() * height))
            width = align((width * scale).toInt())
            height = align((height * scale).toInt())
        }
        while (width.toLong() * height > maxPixels) {
            if (width <= 256 && height <= 256) break
            if (width > 256) width -= 16
            if (height > 256) height -= 16
        }
        return "${width}x${height}"
    }

    private fun align(value: Int): Int =
        (((value.coerceIn(256, 2048)) / 16) * 16).coerceIn(256, 2048)
}
