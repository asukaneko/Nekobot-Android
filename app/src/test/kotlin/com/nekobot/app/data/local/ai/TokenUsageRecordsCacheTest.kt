package com.nekobot.app.data.local.ai

import com.google.gson.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Test

class TokenUsageRecordsCacheTest {

    private fun obj(id: String) = JsonObject().apply { addProperty("id", id) }

    @Test
    fun `unchanged raw json reuses parsed list without re-parsing`() {
        var parseCount = 0
        val cache = TokenUsageRecordsCache(maxEntries = 2) { raw ->
            parseCount++
            listOf(obj(raw))
        }
        val raw = """[{"id":"demo-1"}]"""
        val first = cache.getOrParse(raw)
        val second = cache.getOrParse(raw)
        assertEquals(1, parseCount)
        assertSame(first, second)
    }

    @Test
    fun `different raw content invalidates and lru evicts eldest entry`() {
        var parseCount = 0
        val cache = TokenUsageRecordsCache(maxEntries = 2) { raw ->
            parseCount++
            listOf(obj(raw))
        }
        cache.getOrParse("raw-a")
        cache.getOrParse("raw-b")
        // 触碰 raw-a 使其成为最近使用，随后写入 raw-c 应淘汰 raw-b
        cache.getOrParse("raw-a")
        cache.getOrParse("raw-c")
        assertEquals(3, parseCount)

        cache.getOrParse("raw-a")
        assertEquals(3, parseCount)

        cache.getOrParse("raw-b")
        assertEquals(4, parseCount)
    }

    @Test
    fun `parser failure is not cached and later call retries`() {
        var attempts = 0
        val cache = TokenUsageRecordsCache(maxEntries = 2) {
            attempts++
            if (attempts == 1) throw IllegalArgumentException("broken json")
            listOf(obj("ok"))
        }
        try {
            cache.getOrParse("demo-raw")
            fail("expected parser exception")
        } catch (_: IllegalArgumentException) {
            // expected
        }
        val recovered = cache.getOrParse("demo-raw")
        assertEquals(1, recovered.size)
        assertEquals(2, attempts)
    }
}
