package com.nekobot.app.ui.screens.tokens

import com.nekobot.app.data.model.TokenRankings
import com.nekobot.app.data.model.TokenStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TokenUsageSnapshotCacheTest {

    private fun snapshot(revision: Long, cachedAtMs: Long, total: Long = 100L) = TokenUsageSnapshot(
        stats = TokenStats(today = total),
        rankings = TokenRankings(),
        records = emptyList(),
        tokenUsageRevision = revision,
        cachedAtMs = cachedAtMs
    )

    @Test
    fun `local mode cache stays fresh only when revision unchanged and within ttl`() {
        val cache = TokenUsageSnapshotCache(maxEntries = 4, maxAgeMs = 10_000L)
        cache.put("q1", snapshot(revision = 5L, cachedAtMs = 1_000L))

        val stored = cache.get("q1")!!
        assertTrue(cache.isFresh(stored, currentTokenUsageRevision = 5L, isLocal = true, nowMs = 5_000L))
        // 新增用量记录（代次变化）后不再视为最新，需要后台刷新
        assertFalse(cache.isFresh(stored, currentTokenUsageRevision = 6L, isLocal = true, nowMs = 5_000L))
        // 超过保留时长（如跨零点）也需刷新
        assertFalse(cache.isFresh(stored, currentTokenUsageRevision = 5L, isLocal = true, nowMs = 11_000L))
    }

    @Test
    fun `remote mode ignores local token revision and uses ttl`() {
        val cache = TokenUsageSnapshotCache(maxEntries = 4, maxAgeMs = 10_000L)
        val item = snapshot(revision = 1L, cachedAtMs = 0L)
        assertTrue(cache.isFresh(item, currentTokenUsageRevision = 99L, isLocal = false, nowMs = 9_999L))
        assertFalse(cache.isFresh(item, currentTokenUsageRevision = 99L, isLocal = false, nowMs = 10_000L))
    }

    @Test
    fun `lru eviction keeps most recently accessed snapshots`() {
        val cache = TokenUsageSnapshotCache(maxEntries = 2, maxAgeMs = 60_000L)
        cache.put("q1", snapshot(1, 1))
        cache.put("q2", snapshot(1, 2))
        cache.get("q1")
        cache.put("q3", snapshot(1, 3))

        assertNull(cache.get("q2"))
        assertEquals(100L, cache.get("q1")?.stats?.today)
        cache.put("q1", snapshot(2, 4, total = 200L))
        assertEquals(200L, cache.get("q1")?.stats?.today)
    }
}
