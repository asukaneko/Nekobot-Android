package com.nekobot.app.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert

/** 根任务、事件、证据索引、预算流水和操作回执的统一入口。 */
@Dao
interface AgentRunHistoryDao {
    // ---- 根任务 ----

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertRootIfAbsent(root: LocalAgentRootRunEntity): Long

    @Upsert
    fun upsertRoot(root: LocalAgentRootRunEntity)

    @Query("SELECT * FROM local_agent_root_runs WHERE root_run_id = :rootRunId LIMIT 1")
    fun root(rootRunId: String): LocalAgentRootRunEntity?

    @Query("SELECT * FROM local_agent_root_runs WHERE session_id = :sessionId ORDER BY created_at DESC")
    fun rootsForSession(sessionId: String): List<LocalAgentRootRunEntity>

    @Query("UPDATE local_agent_root_runs SET generation = :generation, updated_at = :updatedAt WHERE root_run_id = :rootRunId AND generation < :generation")
    fun advanceGeneration(rootRunId: String, generation: Int, updatedAt: Long): Int

    @Query("UPDATE local_agent_root_runs SET exit_reason = :exitReason, verdict_status = :verdictStatus, updated_at = :updatedAt WHERE root_run_id = :rootRunId AND generation = :generation")
    fun finishRun(rootRunId: String, generation: Int, exitReason: String, verdictStatus: String, updatedAt: Long): Int

    @Query("UPDATE local_agent_root_runs SET goal_revision = :goalRevision, updated_at = :updatedAt WHERE root_run_id = :rootRunId AND generation = :generation")
    fun updateGoalRevision(rootRunId: String, generation: Int, goalRevision: Int, updatedAt: Long): Int

    @Query("UPDATE local_agent_root_runs SET contract_json = :contractJson, goal_revision = :goalRevision, updated_at = :updatedAt WHERE root_run_id = :rootRunId AND generation = :generation")
    fun updateTaskContract(
        rootRunId: String,
        generation: Int,
        contractJson: String,
        goalRevision: Int,
        updatedAt: Long
    ): Int

    @Query("UPDATE local_agent_root_runs SET repair_attempts = repair_attempts + 1, updated_at = :updatedAt WHERE root_run_id = :rootRunId AND generation = :generation AND repair_attempts < :maxRepairs")
    fun incrementRepairAttempt(
        rootRunId: String,
        generation: Int,
        maxRepairs: Int,
        updatedAt: Long
    ): Int

    @Query("DELETE FROM local_agent_root_runs WHERE root_run_id = :rootRunId")
    fun deleteRoot(rootRunId: String): Int

    // ---- 事件 ----

    /**
     * 在根任务内原子分配下一个序号并追加事件。
     *
     * 代次不匹配（旧代次迟到回调）或根任务已被删除时返回 false，不写入任何行。
     */
    @Transaction
    fun appendEvent(event: LocalAgentEventEntity): Boolean {
        val current = root(event.rootRunId) ?: return false
        if (current.sessionId != event.sessionId) return false
        if (current.generation != event.generation) return false
        val next = current.lastSequence + 1
        val updated = updateLastSequence(event.rootRunId, event.generation, next, event.createdAt)
        if (updated != 1) return false
        insertEvent(event.copy(sequence = next))
        return true
    }

    @Query("UPDATE local_agent_root_runs SET last_sequence = :sequence, updated_at = :updatedAt WHERE root_run_id = :rootRunId AND generation = :generation AND last_sequence = :sequence - 1")
    fun updateLastSequence(rootRunId: String, generation: Int, sequence: Long, updatedAt: Long): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    fun insertEvent(event: LocalAgentEventEntity)

    @Query("SELECT * FROM local_agent_events WHERE root_run_id = :rootRunId ORDER BY sequence ASC")
    fun events(rootRunId: String): List<LocalAgentEventEntity>

    @Query("SELECT * FROM local_agent_events WHERE root_run_id = :rootRunId AND sequence > :afterSequence ORDER BY sequence ASC LIMIT :limit")
    fun eventsAfter(rootRunId: String, afterSequence: Long, limit: Int): List<LocalAgentEventEntity>

    @Query("DELETE FROM local_agent_events WHERE root_run_id = :rootRunId AND created_at < :before AND sequence <= :upToSequence")
    fun deleteEventsBefore(rootRunId: String, before: Long, upToSequence: Long): Int

    // ---- 证据索引 ----

    @Upsert
    fun upsertEvidence(evidence: LocalAgentEvidenceEntity)

    @Query("SELECT * FROM local_agent_evidence WHERE evidence_id = :evidenceId LIMIT 1")
    fun evidence(evidenceId: String): LocalAgentEvidenceEntity?

    @Query("SELECT * FROM local_agent_evidence WHERE root_run_id = :rootRunId AND operation_id = :operationId ORDER BY created_at DESC LIMIT 1")
    fun evidenceForOperation(rootRunId: String, operationId: String): LocalAgentEvidenceEntity?

    @Query("SELECT * FROM local_agent_evidence ORDER BY created_at ASC")
    fun allEvidence(): List<LocalAgentEvidenceEntity>

    @Query("SELECT * FROM local_agent_evidence WHERE root_run_id = :rootRunId ORDER BY created_at ASC")
    fun evidenceForRoot(rootRunId: String): List<LocalAgentEvidenceEntity>

    @Query("UPDATE local_agent_evidence SET available = 0, updated_at = :updatedAt WHERE evidence_id = :evidenceId")
    fun markEvidenceUnavailable(evidenceId: String, updatedAt: Long): Int

    @Query("UPDATE local_agent_evidence SET expires_at = :expiresAt, updated_at = :updatedAt WHERE root_run_id = :rootRunId AND expires_at IS NULL")
    fun expireEvidenceForRoot(rootRunId: String, expiresAt: Long, updatedAt: Long): Int

    @Query("DELETE FROM local_agent_evidence WHERE evidence_id = :evidenceId")
    fun deleteEvidence(evidenceId: String): Int

    // ---- 预算流水 ----

    @Upsert
    fun upsertBudgetRecord(record: LocalAgentBudgetRecordEntity)

    @Query("SELECT * FROM local_agent_budget_records WHERE root_run_id = :rootRunId ORDER BY created_at ASC, request_id ASC")
    fun budgetRecords(rootRunId: String): List<LocalAgentBudgetRecordEntity>

    // ---- 操作回执 ----

    @Upsert
    fun upsertOperationReceipt(receipt: LocalAgentOperationReceiptEntity)

    @Query("SELECT * FROM local_agent_operation_receipts WHERE operation_id = :operationId LIMIT 1")
    fun operationReceipt(operationId: String): LocalAgentOperationReceiptEntity?

    @Query("SELECT * FROM local_agent_operation_receipts WHERE root_run_id = :rootRunId ORDER BY created_at ASC")
    fun operationReceipts(rootRunId: String): List<LocalAgentOperationReceiptEntity>

    @Query("SELECT * FROM local_agent_operation_receipts WHERE root_run_id = :rootRunId AND state IN ('prepared', 'running', 'pending', 'unknown', 'waiting_user', 'needs_review') ORDER BY created_at ASC")
    fun unresolvedOperationReceipts(rootRunId: String): List<LocalAgentOperationReceiptEntity>

    @Query("SELECT * FROM local_agent_operation_receipts WHERE root_run_id = :rootRunId AND tool_call_id = :toolCallId ORDER BY created_at DESC LIMIT 1")
    fun operationReceiptByToolCall(rootRunId: String, toolCallId: String): LocalAgentOperationReceiptEntity?

    @Query("SELECT * FROM local_agent_operation_receipts WHERE root_run_id = :rootRunId AND task_id = :rootRunId AND tool_call_id = :toolCallId AND generation = :generation ORDER BY created_at DESC LIMIT 1")
    fun operationReceiptByToolCallGeneration(rootRunId: String, toolCallId: String, generation: Int): LocalAgentOperationReceiptEntity?

    @Query("SELECT * FROM local_agent_operation_receipts WHERE root_run_id = :rootRunId AND intent_digest = :intentDigest AND state IN ('prepared', 'running', 'pending', 'unknown', 'waiting_user', 'needs_review') ORDER BY created_at ASC")
    fun unresolvedOperationReceiptsByIntent(rootRunId: String, intentDigest: String): List<LocalAgentOperationReceiptEntity>
}
