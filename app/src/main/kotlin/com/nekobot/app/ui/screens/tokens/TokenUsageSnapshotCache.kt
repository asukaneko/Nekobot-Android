package com.nekobot.app.ui.screens.tokens

import com.nekobot.app.data.model.TokenRankings
import com.nekobot.app.data.model.TokenStats

/** Token 用量页一次查询的完整 UI 快照。 */
internal data class TokenUsageSnapshot(
    val stats: TokenStats,
    val rankings: TokenRankings?,
    val records: List<TokenRecordUi>,
    /** 读取发起时的全局用量代次，避免把读取期间新写入的数据误判为已同步。 */
    val tokenUsageRevision: Long,
    val cachedAtMs: Long
)

/**
 * Token 用量页跨 ViewModel 共享的内存快照缓存。
 *
 * 每次从「能力」页进入用量页都会新建 ViewModel；有了进程级缓存，重进时先立即展示上次结果，
 * 再在后台按需静默刷新，不再整页 loading。LRU 限制条数，避免切换多种自定义日期范围撑大内存。
 */
internal class TokenUsageSnapshotCache(
    private val maxEntries: Int = 12,
    private val maxAgeMs: Long = 60_000L
) {
    private val lock = Any()
    private val entries = object : LinkedHashMap<String, TokenUsageSnapshot>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TokenUsageSnapshot>?): Boolean =
            size > maxEntries
    }

    fun get(key: String): TokenUsageSnapshot? = synchronized(lock) { entries[key] }

    fun put(key: String, snapshot: TokenUsageSnapshot) {
        synchronized(lock) { entries[key] = snapshot }
    }

    /**
     * 缓存是否可直接使用、无需后台重拉：
     * - 本地模式：要求用量代次一致且未超过最大保留时长（防止跨零点等时间漂移）；
     * - 服务器模式：服务端写入不会递增本地用量代次，只按保留时长判断。
     */
    fun isFresh(
        snapshot: TokenUsageSnapshot,
        currentTokenUsageRevision: Long,
        isLocal: Boolean,
        nowMs: Long
    ): Boolean {
        if (nowMs - snapshot.cachedAtMs >= maxAgeMs) return false
        return !isLocal || snapshot.tokenUsageRevision == currentTokenUsageRevision
    }

    fun clear() {
        synchronized(lock) { entries.clear() }
    }
}
