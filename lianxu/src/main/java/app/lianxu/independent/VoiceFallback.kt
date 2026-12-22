package app.lianxu.independent

import android.database.sqlite.SQLiteDatabase

/**
 * Shared atomic downgrade for a completed voice reply whose synthesis fell back to text.
 * Uses the plain repository transaction (not txData) so an in-flight later turn is not invalidated.
 */
internal object VoiceFallback {
    private fun messageAlive(db: SQLiteDatabase, id: Long): Boolean =
        db.rawQuery(
            "SELECT 1 FROM messages m LEFT JOIN message_state s ON s.message_id=m.id WHERE m.id=? AND COALESCE(s.deleted,0)=0",
            arrayOf(id.toString())
        ).use { it.moveToFirst() }

    private fun friendExists(db: SQLiteDatabase, role: String): Boolean =
        db.rawQuery("SELECT 1 FROM friends WHERE id=?", arrayOf(role)).use { it.moveToFirst() }

    private fun replaceUniqueVoice(parts: List<ReplyPart>, body: String, turn: ChatTurn, targetText: String, audioId: String): List<ReplyPart>? {
        val matches = parts.withIndex().filter { (index, part) ->
            part.voice && part.text == targetText && OrderedChatReply.audioKey(turn, body, index, part) == audioId
        }
        if (matches.size != 1) return null
        val index = matches.single().index
        val updated = parts.toMutableList().apply {
            this[index] = this[index].copy(voice = false, audioOrigin = null)
        }
        if (OrderedChatReply.body(updated) != body) return null
        return updated
    }

    suspend fun downgradeTurn(store: Store, turnId: String, attempt: Int, targetText: String, audioId: String): Boolean =
        ProcessingRepository(store).tx { db ->
            val row = db.rawQuery(
                """SELECT t.friend_id,t.user_message_id,t.assistant_message_id,t.state,t.attempt,COALESCE(p.value,'')
                   FROM chat_turns t LEFT JOIN preferences p ON p.key=?||t.id WHERE t.id=?""",
                arrayOf(OrderedChatReply.PREFIX, turnId)
            ).use { c ->
                if (c.moveToFirst()) TurnRow(c.getString(0), c.getLong(1), c.getLong(2).takeIf { !c.isNull(2) }, c.getString(3), c.getInt(4), c.getString(5)) else null
            } ?: return@tx false
            if (!friendExists(db, row.role) || row.state != "COMPLETED" || row.attempt != attempt) return@tx false
            val assistant = row.assistantId ?: return@tx false
            if (!messageAlive(db, row.sourceId) || !messageAlive(db, assistant)) return@tx false
            val body = db.rawQuery("SELECT body FROM messages WHERE id=? AND friend_id=? AND mine=0", arrayOf(assistant.toString(), row.role)).use {
                if (it.moveToFirst()) it.getString(0) else return@tx false
            }
            val parts = OrderedChatReply.decode(body, row.layout) ?: return@tx false
            val turn = ChatTurn(turnId, row.role, row.sourceId, assistant, TurnState.COMPLETED, attempt, "", null)
            val updated = replaceUniqueVoice(parts, body, turn, targetText, audioId) ?: return@tx false
            OrderedChatReply.save(db, turnId, OrderedChatReply.encode(updated))
            true
        }

    suspend fun downgradeResearch(store: Store, taskId: String, attempt: Int, targetText: String, audioId: String): Boolean =
        ProcessingRepository(store).tx { db ->
            val row = db.rawQuery(
                "SELECT friend_id,source_id,state,message_id,attempt FROM research_tasks WHERE id=?",
                arrayOf(taskId)
            ).use { c ->
                if (c.moveToFirst()) ResearchRow(c.getString(0), c.getLong(1), c.getString(2), c.getLong(3), c.getInt(4)) else null
            } ?: return@tx false
            if (!friendExists(db, row.role) || row.state != "done" || row.attempt != attempt || row.messageId <= 0L) return@tx false
            if (!messageAlive(db, row.sourceId) || !messageAlive(db, row.messageId)) return@tx false
            val meta = ResearchDelivery.metadata(db, taskId) ?: return@tx false
            val layout = meta.optString("layout").takeIf { it.isNotBlank() } ?: return@tx false
            // Legacy records without voice provenance stay untouched.
            if (meta.optString("voice").isBlank()) return@tx false
            val body = db.rawQuery("SELECT body FROM messages WHERE id=? AND friend_id=? AND mine=0", arrayOf(row.messageId.toString(), row.role)).use {
                if (it.moveToFirst()) it.getString(0) else return@tx false
            }
            val parts = OrderedChatReply.decode(body, layout) ?: return@tx false
            val turn = ChatTurn("research-$taskId", row.role, row.sourceId, row.messageId, TurnState.COMPLETED, attempt, "", null)
            val updated = replaceUniqueVoice(parts, body, turn, targetText, audioId) ?: return@tx false
            meta.put("layout", OrderedChatReply.encode(updated))
            ResearchDelivery.write(db, taskId, meta.toString())
            true
        }

    private data class TurnRow(val role: String, val sourceId: Long, val assistantId: Long?, val state: String, val attempt: Int, val layout: String)
    private data class ResearchRow(val role: String, val sourceId: Long, val state: String, val messageId: Long, val attempt: Int)
}
