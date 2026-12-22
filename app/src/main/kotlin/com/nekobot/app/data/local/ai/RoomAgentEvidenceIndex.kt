package com.nekobot.app.data.local.ai

import androidx.room.withTransaction
import com.nekobot.app.data.local.db.LocalAgentEvidenceEntity
import com.nekobot.app.data.local.db.NekobotDatabase

/** 把证据索引领域模型映射到 Room 的专用证据表。 */
internal class RoomAgentEvidenceIndex(
    private val db: NekobotDatabase
) : AgentEvidenceIndex {
    private val dao get() = db.agentRunHistoryDao()

    override fun get(evidenceId: String): AgentEvidenceRecord? = dao.evidence(evidenceId)?.toDomain()

    override fun forOperation(rootRunId: String, operationId: String): AgentEvidenceRecord? =
        dao.evidenceForOperation(rootRunId, operationId)?.toDomain()

    override fun all(): List<AgentEvidenceRecord> = dao.allEvidence().map { it.toDomain() }

    override fun upsert(record: AgentEvidenceRecord) {
        dao.upsertEvidence(record.toEntity())
    }

    override fun markUnavailable(evidenceId: String, updatedAt: Long) {
        dao.markEvidenceUnavailable(evidenceId, updatedAt)
    }

    override fun expireRoot(rootRunId: String, expiresAt: Long, updatedAt: Long) {
        dao.expireEvidenceForRoot(rootRunId, expiresAt, updatedAt)
    }

    override fun delete(evidenceId: String): Boolean = dao.deleteEvidence(evidenceId) > 0
}

/** 把根任务记录和增量事件写入放在同一事务，保证代次与序号一致。 */
internal class RoomAgentRunHistoryWriter(
    private val db: NekobotDatabase
) {
    private val dao get() = db.agentRunHistoryDao()

    fun startRoot(
        rootRunId: String,
        sessionId: String,
        generation: Int,
        now: Long,
        resumed: Boolean
    ): Boolean {
        val existing = dao.root(rootRunId)
        if (existing == null) {
            dao.insertRootIfAbsent(
                com.nekobot.app.data.local.db.LocalAgentRootRunEntity(
                    rootRunId = rootRunId,
                    sessionId = sessionId,
                    generation = generation.coerceAtLeast(1),
                    createdAt = now,
                    updatedAt = now
                )
            )
        } else if (generation > existing.generation) {
            dao.advanceGeneration(rootRunId, generation, now)
        }
        val current = dao.root(rootRunId) ?: return false
        if (current.sessionId != sessionId || current.generation != generation) return false
        return dao.appendEvent(
            com.nekobot.app.data.local.db.LocalAgentEventEntity(
                rootRunId = rootRunId,
                sequence = 0,
                sessionId = sessionId,
                taskId = null,
                generation = generation,
                type = if (resumed) AgentEventTypes.RUN_RESUMED else AgentEventTypes.RUN_STARTED,
                summary = if (resumed) "任务恢复：保留既有证据与预算" else "任务开始",
                createdAt = now
            )
        )
    }

    fun finishRoot(
        rootRunId: String,
        sessionId: String,
        generation: Int,
        exitReason: AgentLoopExitReason,
        verdictStatus: String = TaskVerdictStatuses.NOT_EVALUATED,
        now: Long
    ): Int {
        val updated = dao.finishRun(
            rootRunId = rootRunId,
            generation = generation,
            exitReason = exitReason.name,
            verdictStatus = verdictStatus,
            updatedAt = now
        )
        if (updated == 1) {
            dao.appendEvent(
                com.nekobot.app.data.local.db.LocalAgentEventEntity(
                    rootRunId = rootRunId,
                    sequence = 0,
                    sessionId = sessionId,
                    taskId = null,
                    generation = generation,
                    type = AgentEventTypes.RUN_FINISHED,
                    summary = "任务结束：${exitReason.name.lowercase()}",
                    createdAt = now
                )
            )
        }
        return updated
    }

    internal fun withTransaction(block: suspend () -> Unit) {
        kotlinx.coroutines.runBlocking { db.withTransaction { block() } }
    }
}

internal fun LocalAgentEvidenceEntity.toDomain() = AgentEvidenceRecord(
    evidenceId = evidenceId,
    profileId = profileId,
    rootRunId = rootRunId,
    sessionId = sessionId,
    taskId = taskId,
    operationId = operationId,
    sourceVersion = sourceVersion,
    mimeType = mimeType,
    sizeBytes = sizeBytes,
    expiresAt = expiresAt,
    available = available,
    storageKey = storageKey,
    summary = summary,
    createdAt = createdAt,
    updatedAt = updatedAt
)

internal fun AgentEvidenceRecord.toEntity() = LocalAgentEvidenceEntity(
    evidenceId = evidenceId,
    profileId = profileId,
    rootRunId = rootRunId,
    sessionId = sessionId,
    taskId = taskId,
    operationId = operationId,
    sourceVersion = sourceVersion,
    mimeType = mimeType,
    sizeBytes = sizeBytes,
    expiresAt = expiresAt,
    available = available,
    storageKey = storageKey,
    summary = summary,
    createdAt = createdAt,
    updatedAt = updatedAt
)

/** 将预算流水写入根任务下的唯一 (rootRunId, requestId) 行。 */
internal class RoomAgentBudgetJournal(
    private val db: NekobotDatabase
) : AgentBudgetJournal {
    override fun upsert(rootRunId: String, record: AgentBudgetPersistedRecord) {
        val dao = db.agentRunHistoryDao()
        val existing = dao.budgetRecords(rootRunId).firstOrNull { it.requestId == record.requestId }
        val now = System.currentTimeMillis()
        dao.upsertBudgetRecord(
            com.nekobot.app.data.local.db.LocalAgentBudgetRecordEntity(
                rootRunId = rootRunId,
                requestId = record.requestId,
                modelName = record.modelName,
                estimatedTokens = record.estimatedTokens,
                estimatedCostUsd = record.estimatedCostUsd,
                actualTokens = record.actualTokens,
                actualCostUsd = record.actualCostUsd,
                actualModel = record.actualModel,
                dispatched = record.dispatched,
                settled = record.settled,
                cancelled = record.cancelled,
                actualKnown = record.actualKnown,
                appliedTokens = record.appliedTokens,
                appliedCostUsd = record.appliedCostUsd,
                elapsedMs = record.elapsedMs,
                pricingStatus = if (record.pricingIncomplete) "incomplete" else "complete",
                createdAt = existing?.createdAt ?: now,
                updatedAt = now
            )
        )
    }
}

internal fun com.nekobot.app.data.local.db.LocalAgentBudgetRecordEntity.toPersistedRecord() =
    AgentBudgetPersistedRecord(
        requestId = requestId,
        modelName = modelName,
        estimatedTokens = estimatedTokens,
        estimatedCostUsd = estimatedCostUsd,
        actualTokens = actualTokens,
        actualCostUsd = actualCostUsd,
        actualModel = actualModel,
        dispatched = dispatched,
        settled = settled,
        cancelled = cancelled,
        actualKnown = actualKnown,
        appliedTokens = appliedTokens,
        appliedCostUsd = appliedCostUsd,
        elapsedMs = elapsedMs,
        pricingIncomplete = pricingStatus == "incomplete"
    )
