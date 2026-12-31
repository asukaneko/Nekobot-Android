package com.nekobot.app.data.local.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Query
import androidx.room.Upsert
import com.nekobot.app.data.model.LifeClock
import kotlinx.coroutines.flow.Flow

/** 与角色状态快照分开保存，重抽回复或还原场景不能恢复旧的自动推进权限。 */
@Entity(
    tableName = "character_life",
    primaryKeys = ["sessionId", "characterId"],
    foreignKeys = [ForeignKey(
        entity = LocalSessionEntity::class, parentColumns = ["id"], childColumns = ["sessionId"],
        onDelete = ForeignKey.CASCADE
    )]
)
data class CharacterLifeEntity(
    val sessionId: String,
    val characterId: String,
    val enabled: Boolean = false,
    val clock: String = LifeClock.REAL.key,
    val fields: String = "{}",
    val lastAttempt: Long = 0,
    val lastSuccess: Long = 0,
    val lastUserId: String? = null,
    val idleRuns: Int = 0,
    val storyTime: String = "",
    val storyTurn: Int = 0,
    val manualHours: Long = 0,
    val revision: Long = 0
)

data class LifeJournalRow(
    val enabled: Boolean?, val clock: String?, val fields: String?,
    val id: String?, val recordedAt: String?, val summary: String?, val content: String?
)

@Dao
interface CharacterLifeDao {
    // 即使模拟已关闭或只有旧版记录，也能回看本会话的经历。
    @Query("""
        SELECT l.enabled, l.clock, l.fields, m.id, m.created_at AS recordedAt, m.summary, m.content
        FROM local_sessions s
        LEFT JOIN character_life l ON l.sessionId = s.id AND l.characterId = s.character_id
        LEFT JOIN local_character_memories m ON m.conversation_id = s.id
            AND m.character_id = s.character_id AND m.category = 'life_sim'
        WHERE s.id = :sessionId AND s.character_id = :characterId
        ORDER BY m.created_at DESC, m.rowid DESC LIMIT 10
    """)
    fun observeJournal(sessionId: String, characterId: String): Flow<List<LifeJournalRow>>

    @Query("SELECT * FROM character_life WHERE sessionId = :sessionId AND characterId = :characterId")
    suspend fun get(sessionId: String, characterId: String): CharacterLifeEntity?

    @Query("SELECT id FROM local_messages WHERE session_id = :id AND role = 'user' AND deleted = 0 ORDER BY created_at DESC, rowid DESC LIMIT 1")
    suspend fun latestUserId(id: String): String?

    @Upsert
    suspend fun save(row: CharacterLifeEntity)
}

internal const val CREATE_CHARACTER_LIFE = """
    CREATE TABLE IF NOT EXISTS character_life (
        sessionId TEXT NOT NULL, characterId TEXT NOT NULL, enabled INTEGER NOT NULL,
        clock TEXT NOT NULL, fields TEXT NOT NULL, lastAttempt INTEGER NOT NULL,
        lastSuccess INTEGER NOT NULL, lastUserId TEXT, idleRuns INTEGER NOT NULL,
        storyTime TEXT NOT NULL, storyTurn INTEGER NOT NULL, manualHours INTEGER NOT NULL,
        revision INTEGER NOT NULL, PRIMARY KEY(sessionId, characterId),
        FOREIGN KEY(sessionId) REFERENCES local_sessions(id) ON DELETE CASCADE
    )
"""

// 仅继承旧版原本就会运行静默心跳的会话，新会话必须单独开启。
internal const val MIGRATE_CHARACTER_LIFE = """
    INSERT OR IGNORE INTO character_life
    SELECT id, character_id, 1, 'real', '{}', 0, 0, NULL, 0, '', 0, 0, 0
    FROM local_sessions WHERE plot_mode = 1 AND plot_realtime_sync = 1 AND companion_mode = 0
    AND (session_mode = 'character' OR (session_mode = 'agent' AND inherit_character = 1))
    AND character_id IS NOT NULL AND character_id != '' AND id NOT GLOB 'temp_*'
"""
