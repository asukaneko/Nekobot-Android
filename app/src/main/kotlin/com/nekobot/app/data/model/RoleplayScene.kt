package com.nekobot.app.data.model

/** 场景只保留剧情事实。隐藏只影响显示，锁定同时约束自动评估和角色提示。 */
data class RoleplayScene(
    val values: Map<String, String> = emptyMap(),
    val locked: Set<String> = emptySet(),
    val hidden: Set<String> = emptySet(),
    val custom: List<String> = emptyList(),
    val enabled: Boolean = true
) {
    val fields get() = standard + custom

    fun normalized(): RoleplayScene {
        val extra = custom.map { clean(it).take(18) }
            .filter { it.isNotEmpty() && it !in standard && it.none { c -> c in "{}[]\"\\:" } }
            .distinct().take(MAX_CUSTOM)
        val keys = standard + extra
        return copy(
            values = keys.associateWith { clean(values[it].orEmpty()) }.filterValues { it.isNotEmpty() },
            locked = locked.intersect(keys.toSet()),
            hidden = hidden.intersect(keys.toSet()),
            custom = extra
        )
    }

    /** 模型只交增量。缺失、空文本和非字符串值不应清空旧场景。 */
    fun advance(changes: Map<*, *>?, mood: String): RoleplayScene {
        val next = values.toMutableMap()
        for (key in fields) {
            if (key in locked) continue
            val value = if (key == "mood") mood else changes?.get(key) as? String ?: continue
            if (value == "-") next.remove(key)
            else if (value.isNotBlank()) next[key] = value
        }
        return copy(values = next).normalized()
    }

    companion object {
        const val MAX_CUSTOM = 4
        const val MAX_VALUE = 64
        val standard = listOf("location", "time", "weather", "mood", "current_activity", "outfit", "people", "distance")
        private val spaces = Regex("\\s+")
        private fun clean(value: String) = value.trim().replace(spaces, " ").take(MAX_VALUE)
    }
}

/** 编辑时用消息及候选下标校验目标，避免切换后误写另一条回复。 */
data class SceneView(
    val sessionId: String,
    val messageId: String?,
    val variant: Int,
    val scene: RoleplayScene,
    val interval: Int
)
