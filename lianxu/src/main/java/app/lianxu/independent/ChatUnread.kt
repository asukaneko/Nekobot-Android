package app.lianxu.independent

internal object ChatUnread {
    const val KEY_PREFIX = "chat-read-watermark:"

    fun markRestored(db: android.database.sqlite.SQLiteDatabase, role: String) {
        val key = KEY_PREFIX + role
        db.execSQL("""
            INSERT OR REPLACE INTO preferences(key, value)
            SELECT ?, CAST(MAX(
                COALESCE((SELECT CAST(value AS INTEGER) FROM preferences WHERE key = ?), 0),
                COALESCE(MAX(id), 0)
            ) AS TEXT) FROM messages WHERE friend_id = ?
        """.trimIndent(), arrayOf(key, key, role))
    }

    fun settled(messages: List<Message>, pending: Set<Long>) =
        messages.filter { !it.mine && it.text != "【已撤回】" && it.id !in pending }

    fun initial(messages: List<Message>, unreadReceipts: Set<Long>): Long {
        val earliest = messages.filter { it.id in unreadReceipts }.minOfOrNull { it.id }
        return earliest?.let { (it - 1).coerceAtLeast(0) } ?: latest(messages)
    }

    fun latest(messages: List<Message>) = messages.maxOfOrNull { it.id } ?: 0L
    fun count(messages: List<Message>, watermark: Long) = messages.count { it.id > watermark }
}
