package com.nekobot.app.ui.screens.memory

import com.nekobot.app.data.model.LegacyMemory
import java.util.Locale

/** 标签筛选项：标签名 + 当前角色范围内的记忆条数。 */
internal data class MemoryTagCount(val tag: String, val count: Int)

internal data class MemoryCharacterFilterItem(val key: String, val label: String, val count: Int)

/**
 * 角色记忆页顶部的角色 / 标签 / 关键词过滤纯逻辑，便于脱离 Android 环境做单元测试。
 * 标签多选采用「同时包含全部已选标签（AND）」语义，方便逐步缩小范围。
 */
internal object MemoryFilterSupport {

    fun localCharacterKey(memory: LegacyMemory, unknownLabel: String): String =
        memory.characterName.ifBlank { unknownLabel }

    fun localCharacterCounts(memories: List<LegacyMemory>, unknownLabel: String): List<Pair<String, Int>> =
        memories.groupingBy { localCharacterKey(it, unknownLabel) }
            .eachCount()
            .toList()
            .sortedBy { it.first.lowercase(Locale.ROOT) }

    fun localCharacterItems(memories: List<LegacyMemory>, unknownLabel: String): List<MemoryCharacterFilterItem> =
        localCharacterCounts(memories, unknownLabel).map { (name, count) ->
            MemoryCharacterFilterItem(key = name, label = name, count = count)
        }

    private fun matchesCharacter(
        memory: LegacyMemory,
        selectedCharacterKey: String?,
        selectedCharacterLabel: String,
        unknownLabel: String,
        isLocalMode: Boolean
    ): Boolean {
        if (selectedCharacterKey == null) return true
        if (isLocalMode) return localCharacterKey(memory, unknownLabel) == selectedCharacterKey
        return memory.characterName == selectedCharacterKey ||
            (selectedCharacterLabel.isNotBlank() && memory.characterName == selectedCharacterLabel)
    }

    fun filterLegacyMemories(
        memories: List<LegacyMemory>,
        query: String,
        selectedCharacterKey: String?,
        selectedTags: Set<String>,
        unknownLabel: String,
        isLocalMode: Boolean,
        selectedCharacterLabel: String = selectedCharacterKey.orEmpty()
    ): List<LegacyMemory> {
        val q = query.trim()
        return memories.filter { memory ->
            if (!matchesCharacter(memory, selectedCharacterKey, selectedCharacterLabel, unknownLabel, isLocalMode)) {
                return@filter false
            }
            if (selectedTags.isNotEmpty()) {
                val tags = memory.tags.orEmpty()
                if (!selectedTags.all { sel -> tags.any { it.equals(sel, ignoreCase = true) } }) {
                    return@filter false
                }
            }
            if (q.isBlank()) return@filter true
            memory.title.contains(q, ignoreCase = true) ||
                memory.content.contains(q, ignoreCase = true) ||
                (memory.summary?.contains(q, ignoreCase = true) == true) ||
                memory.characterName.contains(q, ignoreCase = true) ||
                memory.tags.orEmpty().any { it.contains(q, ignoreCase = true) }
        }
    }

    /** 标签统计跟随当前角色筛选（不随搜索词变化，避免输入关键词时标签按钮跳动消失）。 */
    fun tagCounts(
        memories: List<LegacyMemory>,
        selectedCharacterKey: String?,
        unknownLabel: String,
        isLocalMode: Boolean,
        selectedCharacterLabel: String = selectedCharacterKey.orEmpty()
    ): List<MemoryTagCount> {
        val counts = linkedMapOf<String, Pair<String, Int>>()
        memories.asSequence()
            .filter { matchesCharacter(it, selectedCharacterKey, selectedCharacterLabel, unknownLabel, isLocalMode) }
            .forEach { memory ->
                memory.tags.orEmpty()
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .distinctBy { it.lowercase(Locale.ROOT) }
                    .forEach { tag ->
                        val key = tag.lowercase(Locale.ROOT)
                        val prev = counts[key]
                        counts[key] = (prev?.first ?: tag) to ((prev?.second ?: 0) + 1)
                    }
            }
        return counts.values
            .map { MemoryTagCount(it.first, it.second) }
            .sortedWith(compareByDescending<MemoryTagCount> { it.count }.thenBy { it.tag.lowercase(Locale.ROOT) })
    }

    /** 角色或标签集合变化后，剔除当前角色下已不存在的标签，避免不可见的残留过滤条件。 */
    fun pruneSelectedTags(selectedTags: Set<String>, availableTags: List<MemoryTagCount>): Set<String> {
        if (selectedTags.isEmpty()) return emptySet()
        val byLower = availableTags.associateBy { it.tag.lowercase(Locale.ROOT) }
        val kept = selectedTags.mapNotNull { byLower[it.lowercase(Locale.ROOT)]?.tag }
        return LinkedHashSet(kept)
    }

}
