package com.nekobot.app.data.local.ai

import com.google.gson.JsonObject

/**
 * 本地 Token 用量原始 JSON 的解析缓存。
 *
 * SharedPreferences 里的 records 字符串可能有几 MB，旧实现每次读取都整份 Gson 解析一遍。
 * 以原文内容作为 key：未变化时直接复用已解析列表（调用方只读，不修改元素），
 * 任何写入（含外部备份恢复）都会改变原文而自动失效。
 */
internal class TokenUsageRecordsCache(
    private val maxEntries: Int = 2,
    private val parser: (String) -> List<JsonObject>
) {
    private val lock = Any()
    private val entries = object : LinkedHashMap<String, List<JsonObject>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<JsonObject>>?): Boolean =
            size > maxEntries
    }

    /** 解析结果仅在解析成功后才入缓存；解析异常原样抛出且不污染缓存。 */
    fun getOrParse(raw: String): List<JsonObject> {
        synchronized(lock) {
            entries[raw]?.let { return it }
        }
        val parsed = parser(raw)
        synchronized(lock) {
            entries[raw] = parsed
        }
        return parsed
    }
}
