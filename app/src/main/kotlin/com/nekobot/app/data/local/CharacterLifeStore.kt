package com.nekobot.app.data.local

import androidx.room.withTransaction
import com.nekobot.app.R
import com.nekobot.app.ServiceContainer
import com.nekobot.app.data.local.ai.LifeSimulator
import com.nekobot.app.data.local.db.CharacterLifeEntity
import com.nekobot.app.data.local.db.LocalCharacterMemoryEntity
import com.nekobot.app.data.local.db.LocalSessionEntity
import com.nekobot.app.data.local.db.NekobotDatabase
import com.nekobot.app.data.model.CharacterLife
import com.nekobot.app.data.model.LifeClock
import com.nekobot.app.data.model.LifeField
import com.nekobot.app.data.model.LifeJournal
import com.nekobot.app.data.model.LifeJournalEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDateTime
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

internal fun LocalSessionEntity.supportsLife() =
    !companionMode && !TemporarySession.isTemporary(id) && !characterId.isNullOrBlank() &&
        (sessionMode == "character" || (sessionMode == "agent" && inheritCharacter))

internal class CharacterLifeStore(
    private val db: NekobotDatabase,
    private val scenes: RoleplaySceneStore,
    private val generate: suspend (String, List<Map<String, String>>) -> String
) {
    private val dao get() = db.characterLifeDao()
    private val locks = ConcurrentHashMap<String, Mutex>()

    private suspend fun row(session: LocalSessionEntity): CharacterLifeEntity? {
        if (!session.supportsLife()) return null
        return dao.get(session.id, requireNotNull(session.characterId))
    }

    suspend fun configure(id: String, enabled: Boolean, clock: LifeClock) = db.withTransaction {
        val session = requireNotNull(db.sessionDao().getById(id))
        require(session.supportsLife() && !session.archived)
        val current = row(session) ?: CharacterLifeEntity(id, requireNotNull(session.characterId))
        if (current.enabled != enabled || current.clock != clock.key) {
            // 切换时间基准时不补算关闭期间的时间，延续已有生活档案。
            dao.save(current.copy(enabled = enabled, clock = clock.key, revision = current.revision + 1,
                lastAttempt = 0, lastSuccess = 0, lastUserId = null, idleRuns = 0,
                storyTurn = db.messageDao().countUserMessagesBySession(id),
                storyTime = scenes.beforeTurn(id, null)?.values?.get("time").orEmpty()))
        }
    }

    fun observeJournal(id: String, characterId: String) = dao.observeJournal(id, characterId)
        .distinctUntilChanged().map { rows ->
            val current = rows.firstOrNull() ?: return@map null
            LifeJournal(
                enabled = current.enabled == true,
                clock = LifeClock.entries.find { it.key == current.clock } ?: LifeClock.REAL,
                fields = LifeSimulator.fields(current.fields.orEmpty()),
                entries = rows.mapNotNull { item ->
                    val entryId = item.id ?: return@mapNotNull null
                    LifeJournalEntry.from(entryId, item.recordedAt.orEmpty(), item.summary.orEmpty(), item.content.orEmpty())
                }
            )
        }.flowOn(Dispatchers.Default)

    suspend fun read(session: LocalSessionEntity): CharacterLife {
        val saved = row(session) ?: return CharacterLife()
        val clock = LifeClock.entries.find { it.key == saved.clock } ?: return CharacterLife()
        if (!saved.enabled || session.archived) return CharacterLife(clock = clock)
        return snapshot(saved, clock)
    }

    private suspend fun snapshot(row: CharacterLifeEntity, clock: LifeClock): CharacterLife {
        val recent = db.memoryDao().listByCharacterCategoryAndConversation(
            row.characterId, "life_sim", row.sessionId, 5
        )
        return CharacterLife(true, clock, LifeSimulator.fields(row.fields),
            recent.map { it.content.take(400) }, row.manualHours)
    }

    suspend fun dueAt(session: LocalSessionEntity): Instant? {
        if (session.archived) return null
        val row = row(session)?.takeIf { it.enabled && it.clock == LifeClock.REAL.key } ?: return null
        return LifeSimulator.dueAt(row, dao.latestUserId(session.id))?.let(Instant::ofEpochMilli)
    }

    /** 先读再校验。模型调用在事务外，开关、归档和角色变动都能让在途结果失效。 */
    suspend fun advance(id: String, background: Boolean = false, hours: Int? = null): String? {
        val session = db.sessionDao().getById(id) ?: return null
        if (session.archived || !session.supportsLife()) return null
        val initial = row(session)?.takeIf { it.enabled } ?: return null
        if ((hours != null) != (initial.clock == LifeClock.MANUAL.key)) return null
        return locks.getOrPut(id) { Mutex() }.withLock {
            if (row(session) != initial) return@withLock null
            val real = initial.clock == LifeClock.REAL.key
            val scene = scenes.beforeTurn(id, null)
            val step = LifeSimulator.plan(
                initial, System.currentTimeMillis(),
                if (real) dao.latestUserId(id) else null,
                scene?.values?.get("time").orEmpty(),
                if (initial.clock == LifeClock.STORY.key) db.messageDao().countUserMessagesBySession(id) else 0,
                background, hours
            ) ?: return@withLock null
            // 现实时间请求先登记尝试，离线或模型异常时避免零延时循环调度。
            val reserved = if (real) step.next.copy(lastSuccess = initial.lastSuccess) else initial
            if (real && !db.withTransaction {
                if (!active(initial)) return@withTransaction false
                dao.save(reserved)
                true
            }) return@withLock null
            val character = db.characterDao().getById(initial.characterId) ?: return@withLock null
            val life = snapshot(initial, LifeClock.entries.first { it.key == initial.clock })
            val dialogue = db.messageDao().listRecentRows(id, 20).map { it.message }
                .filter { (it.role == "assistant" || it.role == "user") && !it.isLocalCommandMessage() }
                .take(12).asReversed().map { "${it.role}: ${it.content.takeLast(300)}" }
            val messages = LifeSimulator.messages(character, life, step, dialogue, scene?.values.orEmpty(),
                session.cardMacros(character.name))
            val update = try {
                LifeSimulator.decode(generate(id, messages), life.fields)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LocalLogger.w("CharacterLife", R.string.log_life_generate_error, e.javaClass.simpleName)
                null
            } ?: return@withLock null
            db.withTransaction {
                if (!active(reserved)) return@withTransaction null
                if (life.clock == LifeClock.STORY && scenes.beforeTurn(id, null) != scene) return@withTransaction null
                val path = "characters/${initial.characterId}/life_sim/$id.md"
                val memory = db.memoryDao()
                val now = LocalDateTime.now().toString()
                val version = (memory.listByPath(path).maxOfOrNull { it.version } ?: 0) + 1
                val activity = update.fields.getValue(LifeField.ACTIVITY)
                memory.upsert(LocalCharacterMemoryEntity(
                    id = UUID.randomUUID().toString(), characterId = initial.characterId,
                    targetId = "local-user", type = "long", category = "life_sim",
                    title = ServiceContainer.getString(R.string.life_title), summary = activity,
                    content = "[${step.label}] ${update.experience}".take(399), importance = 5,
                    memoryPath = path, version = version, createdAt = now, updatedAt = now, conversationId = id
                ))
                memory.trimByPath(path, keep = 10)
                dao.save(step.next.copy(fields = LifeSimulator.encode(update.fields).toString(),
                    revision = initial.revision + 1))
                activity
            }
        }
    }

    private suspend fun active(expected: CharacterLifeEntity): Boolean {
        val current = db.sessionDao().getById(expected.sessionId) ?: return false
        return !current.archived && row(current) == expected
    }
}
