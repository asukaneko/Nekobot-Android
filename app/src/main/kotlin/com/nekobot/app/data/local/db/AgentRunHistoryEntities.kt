package com.nekobot.app.data.local.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Agent 根任务记录（M2）。
 *
 * 与临时的 [LocalAgentRunEntity] 不同，这条记录跨暂停、后台子任务和进程重启保留，
 * 直到所属会话被删除。它只保存任务级元数据，不保存消息正文、工具参数或模型推理。
 */
@Entity(
    tableName = "local_agent_root_runs",
    indices = [Index("session_id")],
    foreignKeys = [
        ForeignKey(
            entity = LocalSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["session_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class LocalAgentRootRunEntity(
    @PrimaryKey @ColumnInfo(name = "root_run_id") val rootRunId: String,
    @ColumnInfo(name = "session_id") val sessionId: String,
    /** 主任务恢复代次；每次恢复递增，旧代次回调不得更新新代次。 */
    val generation: Int = 1,
    /** 目标修订号；用户途中修改目标时递增（验收契约在 M4 接入）。 */
    @ColumnInfo(name = "goal_revision") val goalRevision: Int = 0,
    /** M4 验收契约 JSON；只包含条件、验证方式、证据引用与结果，不包含消息正文。 */
    @ColumnInfo(name = "contract_json") val contractJson: String? = null,
    /** M4 已消耗的自动修复轮次；暂停恢复后不清零。 */
    @ColumnInfo(name = "repair_attempts", defaultValue = "0") val repairAttempts: Int = 0,
    /** 该根任务已分配的最大事件序号。 */
    @ColumnInfo(name = "last_sequence") val lastSequence: Long = 0,
    /** 统一退出原因；旧任务或运行中为空，读取时视为未知。 */
    @ColumnInfo(name = "exit_reason") val exitReason: String? = null,
    /** 验收状态占位；M4 接入真实 TaskVerdict 前固定为 not_evaluated。 */
    @ColumnInfo(name = "verdict_status") val verdictStatus: String = "not_evaluated",
    /** 存储格式标记；1 表示具备根任务/事件/证据索引的新格式。 */
    @ColumnInfo(name = "storage_format", defaultValue = "1") val storageFormat: Int = 1,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)

/**
 * 任务事件。只追加、按根任务内递增序号唯一；摘要已脱敏并受 UTF-8 字节上限约束。
 */
@Entity(
    tableName = "local_agent_events",
    primaryKeys = ["root_run_id", "sequence"],
    indices = [
        Index("session_id"),
        Index(value = ["root_run_id", "task_id", "created_at"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = LocalAgentRootRunEntity::class,
            parentColumns = ["root_run_id"],
            childColumns = ["root_run_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class LocalAgentEventEntity(
    @ColumnInfo(name = "root_run_id") val rootRunId: String,
    val sequence: Long,
    @ColumnInfo(name = "session_id") val sessionId: String,
    @ColumnInfo(name = "task_id") val taskId: String?,
    val generation: Int,
    val type: String,
    @ColumnInfo(name = "operation_id") val operationId: String? = null,
    val summary: String,
    @ColumnInfo(name = "evidence_refs_json") val evidenceRefsJson: String = "[]",
    @ColumnInfo(name = "created_at") val createdAt: Long
)

/**
 * 证据索引。正文不在数据库中，按 [storageKey] 存放在应用私有目录；缺失或过期可明确识别。
 */
@Entity(
    tableName = "local_agent_evidence",
    indices = [
        Index("session_id"),
        Index(value = ["root_run_id", "task_id"]),
        Index(value = ["root_run_id", "operation_id"]),
        Index("expires_at")
    ],
    foreignKeys = [
        ForeignKey(
            entity = LocalAgentRootRunEntity::class,
            parentColumns = ["root_run_id"],
            childColumns = ["root_run_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class LocalAgentEvidenceEntity(
    @PrimaryKey @ColumnInfo(name = "evidence_id") val evidenceId: String,
    @ColumnInfo(name = "profile_id") val profileId: String,
    @ColumnInfo(name = "root_run_id") val rootRunId: String,
    @ColumnInfo(name = "session_id") val sessionId: String,
    @ColumnInfo(name = "task_id") val taskId: String,
    @ColumnInfo(name = "operation_id") val operationId: String?,
    @ColumnInfo(name = "source_version") val sourceVersion: String,
    @ColumnInfo(name = "mime_type") val mimeType: String,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long,
    @ColumnInfo(name = "expires_at") val expiresAt: Long? = null,
    @ColumnInfo(name = "available") val available: Boolean = true,
    @ColumnInfo(name = "storage_key") val storageKey: String,
    @ColumnInfo(name = "summary") val summary: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)

/**
 * 根任务预算流水。请求编号在根任务内唯一，实际模型与用量可用于迟到记录替换。
 */
@Entity(
    tableName = "local_agent_budget_records",
    primaryKeys = ["root_run_id", "request_id"],
    indices = [Index("root_run_id")],
    foreignKeys = [
        ForeignKey(
            entity = LocalAgentRootRunEntity::class,
            parentColumns = ["root_run_id"],
            childColumns = ["root_run_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class LocalAgentBudgetRecordEntity(
    @ColumnInfo(name = "root_run_id") val rootRunId: String,
    @ColumnInfo(name = "request_id") val requestId: String,
    @ColumnInfo(name = "model_name") val modelName: String?,
    @ColumnInfo(name = "estimated_tokens") val estimatedTokens: Long,
    @ColumnInfo(name = "estimated_cost_usd") val estimatedCostUsd: Double? = null,
    @ColumnInfo(name = "actual_tokens") val actualTokens: Long? = null,
    @ColumnInfo(name = "actual_cost_usd") val actualCostUsd: Double? = null,
    @ColumnInfo(name = "actual_model") val actualModel: String? = null,
    val dispatched: Boolean = false,
    val settled: Boolean = false,
    val cancelled: Boolean = false,
    @ColumnInfo(name = "actual_known") val actualKnown: Boolean = false,
    @ColumnInfo(name = "applied_tokens") val appliedTokens: Long = 0,
    @ColumnInfo(name = "applied_cost_usd") val appliedCostUsd: Double = 0.0,
    @ColumnInfo(name = "elapsed_ms") val elapsedMs: Long = 0,
    @ColumnInfo(name = "pricing_status") val pricingStatus: String = "complete",
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)

/**
 * 写操作回执（M2 落表，M3 接入执行与恢复）。
 *
 * 未决操作不能按普通缓存淘汰；逻辑操作编号由运行时分配，[intentDigest] 只保存
 * 规范化参数的 SHA-256，不保存原始参数、路径或凭据。
 */
@Entity(
    tableName = "local_agent_operation_receipts",
    indices = [
        Index("session_id"),
        Index(value = ["root_run_id", "task_id", "state"]),
        Index(value = ["root_run_id", "generation"]),
        Index(value = ["root_run_id", "intent_digest", "state"]),
        Index(value = ["root_run_id", "tool_call_id"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = LocalAgentRootRunEntity::class,
            parentColumns = ["root_run_id"],
            childColumns = ["root_run_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class LocalAgentOperationReceiptEntity(
    @PrimaryKey @ColumnInfo(name = "operation_id") val operationId: String,
    @ColumnInfo(name = "root_run_id") val rootRunId: String,
    @ColumnInfo(name = "session_id") val sessionId: String,
    @ColumnInfo(name = "task_id") val taskId: String?,
    val generation: Int,
    /** 目标摘要（仅描述性信息，不保存私有路径或凭据）。 */
    val target: String,
    @ColumnInfo(name = "risk_level") val riskLevel: String,
    /** pending / succeeded / failed / unknown / needs_review / cancelled。 */
    val state: String,
    @ColumnInfo(name = "result_ref") val resultRef: String? = null,
    @ColumnInfo(name = "tool_name", defaultValue = "") val toolName: String = "",
    @ColumnInfo(name = "tool_call_id") val toolCallId: String? = null,
    @ColumnInfo(name = "step_index", defaultValue = "0") val stepIndex: Int = 0,
    @ColumnInfo(name = "intent_digest", defaultValue = "") val intentDigest: String = "",
    @ColumnInfo(name = "user_decision") val userDecision: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)
