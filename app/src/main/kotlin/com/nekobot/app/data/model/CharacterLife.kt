package com.nekobot.app.data.model

enum class LifeClock(val key: String) {
    REAL("real"), STORY("story"), MANUAL("manual")
}

/** 固定键用于模型输出和本地存储，界面按当前语言显示字段名。 */
enum class LifeField(val key: String) {
    ACTIVITY("activity"), ROUTINE("routine"), SCHEDULE("schedule"),
    SHORT_GOAL("shortGoal"), LONG_GOAL("longGoal"), HOBBIES("hobbies"),
    RELATIONS("relations"), ANTICIPATION("anticipation"), PROMISE("promise")
}

data class CharacterLife(
    val enabled: Boolean = false,
    val clock: LifeClock = LifeClock.REAL,
    val fields: Map<LifeField, String> = emptyMap(),
    val experiences: List<String> = emptyList(),
    val manualHours: Long = 0
)

/** 阅读页使用完整记录，不改变模型上下文读取的条数或内容。 */
data class LifeJournal(
    val enabled: Boolean,
    val clock: LifeClock,
    val fields: Map<LifeField, String>,
    val entries: List<LifeJournalEntry>
)

data class LifeJournalEntry(
    val id: String,
    val recordedAt: String,
    val stamp: String,
    val activity: String,
    val body: String
) {
    companion object {
        // 兼容早期的无前缀记录，方括号里的剧情时间可能本身包含括号。
        private val prefix = Regex("""^\[(.{1,80}?)\]\s+""")

        internal fun from(id: String, recordedAt: String, summary: String, content: String): LifeJournalEntry {
            val raw = content.trim()
            val match = prefix.find(raw)
            val text = raw.drop(match?.value?.length ?: 0).trim()
            val title = summary.trim().takeUnless { it == "心跳生成的角色自我生活经历" || it == text }.orEmpty()
            return LifeJournalEntry(id, recordedAt, match?.groupValues?.get(1).orEmpty(), title, text)
        }
    }
}
