package app.lianxu.independent

import org.json.JSONObject

/** 保留服务商的十进制原值。带单位的手填容量按二进制计算，只缩写能无损还原的数。 */
internal object ContextSize {
    private val syntax = Regex("""([0-9]{1,7})\s*([KkMm]?)""")
    fun parse(raw: String): Int? {
        val match = syntax.matchEntire(raw.trim()) ?: return null
        val factor = when (match.groupValues[2].uppercase()) {
            "K" -> 1024L
            "M" -> 1048576L
            else -> 1L
        }
        return (match.groupValues[1].toLong() * factor).takeIf { it in 4096L..2000000L }?.toInt()
    }
    fun label(raw: String): String {
        val n = parse(raw) ?: return raw
        return when {
            n % 1048576 == 0 -> "${n / 1048576}M"
            n % 1024 == 0 -> "${n / 1024}K"
            else -> n.toString()
        }
    }
}

internal data class ThinkingPair(val name: String = "", val value: String = "") {
    /** 支持顶层单键（如 reasoning_effort）或单层点号嵌套（如 thinking.type）配单个标量值；其余复杂 JSON 保留原始 JSON 编辑模式。 */
    companion object {
        private val number = Regex("""-?(?:0|[1-9][0-9]*)(?:\.[0-9]+)?(?:[eE][+-]?[0-9]+)?""")
        private fun validSegment(segment: String): Boolean =
            segment.isNotEmpty() && segment == segment.trim() && '.' !in segment &&
                segment.none { it.isWhitespace() || it.isISOControl() }

        internal fun parsePath(raw: String): List<String>? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            val parts = trimmed.split('.')
            if (parts.size !in 1..2 || parts.any { !validSegment(it) }) return null
            return parts
        }

        private fun isScalar(value: Any?): Boolean = value is String || value is Number || value is Boolean

        fun from(raw: String): ThinkingPair? {
            if (raw.isBlank()) return ThinkingPair()
            val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return null
            val key = obj.keys().asSequence().singleOrNull() ?: return null
            if (!validSegment(key)) return null
            val v = obj.opt(key)
            if (isScalar(v)) {
                val pair = ThinkingPair(key, v.toString())
                val encoded = pair.encode() ?: return null
                if (encoded.isBlank() || JSONObject(encoded).opt(key) != v) return null
                return pair
            }
            if (v is JSONObject) {
                val childKey = v.keys().asSequence().singleOrNull() ?: return null
                if (!validSegment(childKey)) return null
                val childValue = v.opt(childKey)
                if (!isScalar(childValue)) return null
                val pair = ThinkingPair("$key.$childKey", childValue.toString())
                val encoded = pair.encode() ?: return null
                val reparsed = JSONObject(encoded).optJSONObject(key)?.opt(childKey)
                if (encoded.isBlank() || reparsed != childValue) return null
                return pair
            }
            return null
        }
    }

    /** 编辑器保留还没填完的内容。缺名或值时留空位，补齐后才是可保存的 JSON。 */
    fun editorJson(): String {
        val key = name.trim()
        val v = value.trim()
        if (key.isEmpty() && v.isEmpty()) return ""
        val encoded = when {
            v.isEmpty() || v.startsWith("{") || v.startsWith("[") -> v
            v == "true" || v == "false" || number.matches(v) -> v
            else -> JSONObject.quote(v)
        }
        val parts = parsePath(key)
        if (parts != null && parts.size == 2) {
            return "{${JSONObject.quote(parts[0])}:{${JSONObject.quote(parts[1])}:$encoded}}"
        }
        val field = if (key.isEmpty()) "" else JSONObject.quote(key)
        return "{$field:$encoded}"
    }

    fun encode(): String? {
        val v = value.trim()
        if (name.isBlank() && v.isEmpty()) return ""
        parsePath(name) ?: return null
        if (v.isEmpty() || v.startsWith("{") || v.startsWith("[")) return null
        if (number.matches(v) && v.toDoubleOrNull()?.isFinite() != true) return null
        return editorJson().takeIf { it.length <= 4000 }
    }
}
