package com.nekobot.app.data.local.ai

import com.nekobot.app.data.local.db.LocalAgentEventEntity
import com.nekobot.app.data.local.db.LocalAgentOperationReceiptEntity
import com.nekobot.app.data.local.db.NekobotDatabase

/**
 * Room 实现的操作回执日志（M3）。
 *
 * 回执状态与操作事件在同一个数据库文件内写入；工具结果的回执更新由
 * LocalPipelineCallbacks 放进工具消息落库的同一事务，保证"有结果必有回执"。
 */
internal class RoomAgentOperationJournal(
    private val db: NekobotDatabase
) : AgentOperationJournal {
    private val dao get() = db.agentRunHistoryDao()

    override fun find(operationId: String): AgentOperationRecord? =
        dao.operationReceipt(operationId)?.toDomain()

    override fun all(rootRunId: String): List<AgentOperationRecord> =
        dao.operationReceipts(rootRunId).map { it.toDomain() }

    override fun unresolved(rootRunId: String): List<AgentOperationRecord> =
        dao.unresolvedOperationReceipts(rootRunId).map { it.toDomain() }

    override fun findByToolCall(rootRunId: String, toolCallId: String): AgentOperationRecord? =
        dao.operationReceiptByToolCall(rootRunId, toolCallId)?.toDomain()

    override fun insert(record: AgentOperationRecord): Boolean {
        if (dao.operationReceipt(record.operationId) != null) return false
        dao.upsertOperationReceipt(record.toEntity())
        appendEvent(record, AgentEventTypes.OPERATION_PREPARED, "操作已准备：${record.toolName}")
        return true
    }

    override fun update(
        operationId: String,
        state: String,
        resultRef: String?,
        userDecision: String?,
        updatedAt: Long,
        eventType: String,
        summary: String
    ): Boolean {
        val current = dao.operationReceipt(operationId)?.toDomain() ?: return false
        if (current.state in AgentOperationStates.TERMINAL) return false
        val next = current.copy(
            state = state,
            resultRef = resultRef ?: current.resultRef,
            userDecision = userDecision ?: current.userDecision,
            updatedAt = updatedAt
        )
        dao.upsertOperationReceipt(next.toEntity())
        appendEvent(next, eventType, summary)
        return true
    }

    private fun appendEvent(record: AgentOperationRecord, type: String, summary: String) {
        // 事件按根任务当前代次追加：子任务的操作代次独立递增，不能直接当作根事件代次。
        val root = dao.root(record.rootRunId)
        dao.appendEvent(
            LocalAgentEventEntity(
                rootRunId = record.rootRunId,
                sequence = 0,
                sessionId = record.sessionId,
                taskId = record.taskId,
                generation = root?.generation ?: record.generation,
                type = type,
                operationId = record.operationId,
                summary = AgentEventPayloadSanitizer.summary(summary),
                createdAt = record.updatedAt
            )
        )
    }
}

internal fun LocalAgentOperationReceiptEntity.toDomain() = AgentOperationRecord(
    operationId = operationId,
    sessionId = sessionId,
    rootRunId = rootRunId,
    taskId = taskId.orEmpty(),
    generation = generation,
    toolName = toolName,
    toolCallId = toolCallId,
    stepIndex = stepIndex,
    target = target,
    riskLevel = riskLevel,
    state = state,
    intentDigest = intentDigest,
    resultRef = resultRef,
    userDecision = userDecision,
    createdAt = createdAt,
    updatedAt = updatedAt
)

internal fun AgentOperationRecord.toEntity() = LocalAgentOperationReceiptEntity(
    operationId = operationId,
    rootRunId = rootRunId,
    sessionId = sessionId,
    taskId = taskId.ifBlank { null },
    generation = generation,
    target = target,
    riskLevel = riskLevel,
    state = state,
    resultRef = resultRef,
    toolName = toolName,
    toolCallId = toolCallId,
    stepIndex = stepIndex,
    intentDigest = intentDigest,
    userDecision = userDecision,
    createdAt = createdAt,
    updatedAt = updatedAt
)

/** 实时展示保留尚无结果的工具调用，只有恢复请求时才补齐协议消息。 */
internal suspend fun NekobotDatabase.liveToolHistory(
    sessionId: String, runId: String, generation: Int
): List<Map<String, Any>> = agentToolMessageDao().listByRun(sessionId, runId)
    .filter { it.recoveryGeneration <= generation }
    .mapNotNull { decodeAgentToolMessageRow(it.payload) }

/** 恢复按运行隔离。每代分别补齐中断的末尾，再连接下一代，避免工具协议出现断对。 */
internal suspend fun NekobotDatabase.recoveredToolHistory(
    sessionId: String,
    runId: String,
    generation: Int
): List<Map<String, Any>> {
    val history = agentRunHistoryDao()
    val hasReceipts = history.root(runId) != null
    return agentToolMessageDao().listByRun(sessionId, runId)
        .filter { it.recoveryGeneration <= generation }
        .groupBy { it.recoveryGeneration }
        .flatMap { (epoch, rows) ->
            val messages = rows.mapNotNull { decodeAgentToolMessageRow(it.payload) }
            if (!hasReceipts) dropIncompleteAgentTail(messages)
            else repairIncompleteAgentToolTail(messages) { callId ->
                history.operationReceiptByToolCallGeneration(runId, callId, epoch)?.let {
                    AgentToolRecoveryState(it.state, it.userDecision)
                }
            }
        }
}
