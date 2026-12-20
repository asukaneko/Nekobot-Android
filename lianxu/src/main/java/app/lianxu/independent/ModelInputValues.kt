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
    /** 只有单个标量才展开为普通输入框。嵌套对象或多字段沿用原始 JSON。 */
    companion object {
        private val number = Regex("""-?(?:0|[1-9][0-9]*)(?:\.[0-9]+)?(?:[eE][+-]?[0-9]+)?""")
        fun from(raw: String): ThinkingPair? {
            if (raw.isBlank()) return ThinkingPair()
            val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return null
            val key = obj.keys().asSequence().singleOrNull() ?: return null
            val v = obj.opt(key)
            if (v !is String && v !is Number && v !is Boolean) return null
            val pair = ThinkingPair(key, v.toString())
            // 数字形字符串、带空格的原值等留在 JSON 编辑器，切换时不改变类型。
            val encoded = pair.encode() ?: return null
            if (encoded.isBlank() || JSONObject(encoded).opt(key) != v || key != key.trim()) return null
            return pair
        }
    }

    /** 编辑器保留还没填完的内容。缺名或值时留空位，补齐后才是可保存的 JSON。 */
    fun editorJson(): String {
        val key = name.trim()
        val v = value.trim()
        if (key.isEmpty() && v.isEmpty()) return ""
        val field = if (key.isEmpty()) "" else JSONObject.quote(key)
        val encoded = when {
            v.isEmpty() || v.startsWith("{") || v.startsWith("[") -> v
            v == "true" || v == "false" || number.matches(v) -> v
            else -> JSONObject.quote(v)
        }
        return "{${field}:$encoded}"
    }

    fun encode(): String? {
        val v = value.trim()
        if (name.isBlank() && v.isEmpty()) return ""
        if (name.isBlank() || v.isEmpty() || v.startsWith("{") || v.startsWith("[")) return null
        if (number.matches(v) && v.toDoubleOrNull()?.isFinite() != true) return null
        return editorJson().takeIf { it.length <= 4000 }
    }
}
