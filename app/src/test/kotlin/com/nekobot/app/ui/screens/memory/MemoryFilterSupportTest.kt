package com.nekobot.app.ui.screens.memory

import com.nekobot.app.data.model.LegacyMemory
import org.junit.Assert.assertEquals
import org.junit.Test

class MemoryFilterSupportTest {
    private val unknown = "未知角色"
    private val sample = listOf(
        LegacyMemory(id = "1", title = "雨夜约定", content = "在车站碰面", characterName = "角色甲", tags = listOf("约定", "雨夜")),
        LegacyMemory(id = "2", title = "喜欢的茶", content = "蜂蜜茶", characterName = "角色甲", tags = listOf("喜好", "茶")),
        LegacyMemory(id = "3", title = "旧事", content = "约定与旧友", characterName = "角色乙", tags = listOf("约定")),
        LegacyMemory(id = "4", title = "无归属记忆", content = "散步", characterName = "", tags = listOf("日常"))
    )

    @Test
    fun multiTagFilterUsesAndSemanticsCaseInsensitively() {
        val result = MemoryFilterSupport.filterLegacyMemories(
            memories = sample,
            query = "",
            selectedCharacterKey = null,
            selectedTags = setOf("约定", "雨夜"),
            unknownLabel = unknown,
            isLocalMode = true
        )
        assertEquals(listOf("1"), result.map { it.id })
    }

    @Test
    fun characterFilterPrunesUnknownGroupAndLocalTags() {
        val unknownResult = MemoryFilterSupport.filterLegacyMemories(
            sample, query = "", selectedCharacterKey = unknown, selectedTags = emptySet(),
            unknownLabel = unknown, isLocalMode = true
        )
        assertEquals(listOf("4"), unknownResult.map { it.id })

        val tagCounts = MemoryFilterSupport.tagCounts(sample, "角色甲", unknown, isLocalMode = true)
        assertEquals(setOf("约定", "茶", "喜好", "雨夜"), tagCounts.map { it.tag }.toSet())
        assertEquals(1, tagCounts.first { it.tag == "约定" }.count)
        val allCounts = MemoryFilterSupport.tagCounts(sample, null, unknown, isLocalMode = true)
        assertEquals(2, allCounts.first { it.tag == "约定" }.count)
        assertEquals("约定", allCounts.first().tag)

        val pruned = MemoryFilterSupport.pruneSelectedTags(setOf("约定", "喜好"), tagCounts)
        assertEquals(setOf("约定", "喜好"), pruned)
        val withoutTaste = tagCounts.filter { it.tag != "喜好" }
        assertEquals(setOf("约定"), MemoryFilterSupport.pruneSelectedTags(setOf("约定", "喜好"), withoutTaste))
    }

    @Test
    fun searchMatchesTagAndCharacterAndRemoteLabel() {
        val byTag = MemoryFilterSupport.filterLegacyMemories(
            sample, query = "茶", selectedCharacterKey = null, selectedTags = emptySet(),
            unknownLabel = unknown, isLocalMode = true
        )
        assertEquals(listOf("2"), byTag.map { it.id })

        val remoteMatched = MemoryFilterSupport.filterLegacyMemories(
            listOf(LegacyMemory(id = "9", title = "记忆", content = "内容", characterName = "演示角色名")),
            query = "内容", selectedCharacterKey = "char-123", selectedTags = emptySet(),
            unknownLabel = unknown, isLocalMode = false, selectedCharacterLabel = "演示角色名"
        )
        assertEquals(listOf("9"), remoteMatched.map { it.id })
    }
}
