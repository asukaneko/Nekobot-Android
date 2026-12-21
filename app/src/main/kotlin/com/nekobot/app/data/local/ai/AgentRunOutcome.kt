package com.nekobot.app.data.local.ai

/**
 * 工具循环退出原因（M1）。
 *
 * 对齐 docs/agent-harness-plan.md 5.1：区分"循环停止"和"目标达成"。
 * 所有返回与异常边界都应显式给出原因，UI、通知、子代理状态和恢复入口只通过
 * [resolveAgentLoopOutcome] 映射，不能各自猜测 `stopped` / 是否有正文。
 */
enum class AgentLoopExitReason {
    /** 正常得到完整回复（含已有消息工具兜底），可以进入验收/交付。 */
    FINAL_RESPONSE,

    /** 达到轮次上限，最后一轮仍在调用工具。 */
    ITERATION_LIMIT,

    /** 连续相同调用或持续无进展。 */
    STALLED,

    /** Token、费用或时限耗尽。 */
    BUDGET_LIMIT,

    /** 等待授权或用户输入。 */
    WAITING_USER,

    /** 模型没有返回内容。 */
    EMPTY_RESPONSE,

    /** 输出被异常截断。 */
    TRUNCATED,

    /** 内容被安全过滤。 */
    FILTERED,

    /** 用户主动停止 / 子任务被终止。 */
    CANCELLED,

    /** 模型失败、存储故障或不可恢复的协议异常。 */
    ERROR
}

/**
 * 统一的退出语义。字段刻意只描述"对外行为"，不绑定具体页面：
 * 主任务收尾、前后台子代理、轮询、通知和进度卡片都从同一份结果派生。
 */
data class AgentLoopOutcome(
    val reason: AgentLoopExitReason,
    /** 是否形成可交付的完成结论。 */
    val completed: Boolean,
    /** 首次请求失败后降级为无工具对话：保留标记，不能当作已验证完成。 */
    val degraded: Boolean,
    /** 是否允许用户/编排层继续执行。 */
    val canContinue: Boolean,
    /** 是否保存了可恢复进度（暂停、等待、轮次/预算收尾）。 */
    val resumable: Boolean,
    /** 是否在等待用户授权/输入；等待期间不得按成功通知处理。 */
    val waitingForUser: Boolean,
    /** 是否主动取消。 */
    val cancelled: Boolean,
    /** 是否失败。 */
    val failed: Boolean,
    /** 映射后的子代理任务状态；主任务用 completed/failed/canContinue。 */
    val subagentStatus: SubagentTaskStatus,
    /** 是否向父级/用户发送成功完成通知。 */
    val notifySuccess: Boolean
) {
    /** 非成功但未失败、未取消：处于可继续的暂停态。 */
    val paused: Boolean get() = !completed && !failed && !cancelled
}

/**
 * 唯一退出原因映射函数。
 *
 * @param cancelledResumable 主动停止是否保留可恢复状态（前台父会话暂停=true，
 *        后台显式终止=false）。只有 CANCELLED 使用。
 * @param degraded 是否来自首次请求 400 的无工具降级回退。降级结果不能声称已验证完成。
 */
internal fun resolveAgentLoopOutcome(
    reason: AgentLoopExitReason,
    cancelledResumable: Boolean = false,
    degraded: Boolean = false
): AgentLoopOutcome = when (reason) {
    AgentLoopExitReason.FINAL_RESPONSE -> AgentLoopOutcome(
        reason = reason,
        completed = !degraded,
        degraded = degraded,
        canContinue = degraded,
        resumable = degraded,
        waitingForUser = false,
        cancelled = false,
        failed = false,
        subagentStatus = if (degraded) SubagentTaskStatus.INTERRUPTED else SubagentTaskStatus.SUCCEEDED,
        notifySuccess = !degraded
    )

    AgentLoopExitReason.ITERATION_LIMIT -> haltedOutcome(reason, resumable = true)
    AgentLoopExitReason.STALLED -> haltedOutcome(reason, resumable = true)
    AgentLoopExitReason.BUDGET_LIMIT -> haltedOutcome(reason, resumable = true)
    AgentLoopExitReason.WAITING_USER -> AgentLoopOutcome(
        reason = reason,
        completed = false,
        degraded = false,
        canContinue = true,
        resumable = true,
        waitingForUser = true,
        cancelled = false,
        failed = false,
        subagentStatus = SubagentTaskStatus.INTERRUPTED,
        notifySuccess = false
    )

    AgentLoopExitReason.EMPTY_RESPONSE,
    AgentLoopExitReason.TRUNCATED,
    AgentLoopExitReason.FILTERED -> AgentLoopOutcome(
        reason = reason,
        completed = false,
        degraded = false,
        canContinue = true,
        resumable = false,
        waitingForUser = false,
        cancelled = false,
        failed = true,
        subagentStatus = SubagentTaskStatus.FAILED,
        notifySuccess = false
    )

    AgentLoopExitReason.CANCELLED -> AgentLoopOutcome(
        reason = reason,
        completed = false,
        degraded = false,
        canContinue = cancelledResumable,
        resumable = cancelledResumable,
        waitingForUser = false,
        cancelled = true,
        failed = false,
        subagentStatus = if (cancelledResumable) SubagentTaskStatus.INTERRUPTED else SubagentTaskStatus.KILLED,
        notifySuccess = false
    )

    AgentLoopExitReason.ERROR -> AgentLoopOutcome(
        reason = reason,
        completed = false,
        degraded = false,
        canContinue = false,
        resumable = false,
        waitingForUser = false,
        cancelled = false,
        failed = true,
        subagentStatus = SubagentTaskStatus.FAILED,
        notifySuccess = false
    )
}

private fun haltedOutcome(reason: AgentLoopExitReason, resumable: Boolean) = AgentLoopOutcome(
    reason = reason,
    completed = false,
    degraded = false,
    canContinue = resumable,
    resumable = resumable,
    waitingForUser = false,
    cancelled = false,
    failed = false,
    subagentStatus = if (resumable) SubagentTaskStatus.INTERRUPTED else SubagentTaskStatus.FAILED,
    notifySuccess = false
)

/** 从持久化字段还原退出原因；无法识别时返回 null（调用方应视为未知，而不是成功）。 */
internal fun agentLoopExitReasonFromStored(raw: String?): AgentLoopExitReason? =
    raw?.trim()?.takeIf(String::isNotBlank)?.let { value ->
        AgentLoopExitReason.entries.firstOrNull { it.name.equals(value, ignoreCase = true) }
    }

/** 降级回退（首次请求 400 后改为无工具单次调用）唯一标记函数。 */
internal const val AGENT_METADATA_EXIT_REASON = "agent_exit_reason"
internal const val AGENT_METADATA_DEGRADED = "agent_degraded"
internal const val AGENT_METADATA_DEGRADED_REASON = "agent_degraded_reason"
internal const val AGENT_METADATA_COMPLETION_VERIFIED = "agent_completion_verified"
internal const val AGENT_METADATA_VERDICT_STATUS = "agent_verdict_status"

internal fun markAgentDegradedFallback(
    metadata: MutableMap<String, Any>,
    reason: String = "first_call_400_simple_fallback"
) {
    metadata[AGENT_METADATA_DEGRADED] = true
    metadata[AGENT_METADATA_DEGRADED_REASON] = reason
    metadata[AGENT_METADATA_EXIT_REASON] = AgentLoopExitReason.FINAL_RESPONSE.name
    metadata[AGENT_METADATA_COMPLETION_VERIFIED] = false
}

/** 要求环境变更的任务不能凭降级回退的文本通过验收（M1 只保留判断，M4 接入契约）。 */
internal fun canAcceptDegradedFallback(requiresEnvironmentChange: Boolean): Boolean =
    !requiresEnvironmentChange

/**
 * 只有持久状态字段能还原时的兼容映射（重启后没有退出原因字段）。
 *
 * M1 不持久化原因：INTERRUPTED / PAUSED 等旧状态一律按"已中断"处理，
 * 不推断为成功。SUCCEEDED 才映射为完成（旧版本只有成功终态才会写入）。
 */
internal fun resolveAgentLoopOutcomeFromStoredStatus(
    status: SubagentTaskStatus?,
    persistedExitReason: AgentLoopExitReason? = null
): AgentLoopOutcome {
    persistedExitReason?.let { return resolveAgentLoopOutcome(it) }
    return when (status) {
        SubagentTaskStatus.SUCCEEDED -> resolveAgentLoopOutcome(AgentLoopExitReason.FINAL_RESPONSE)
        SubagentTaskStatus.FAILED -> resolveAgentLoopOutcome(AgentLoopExitReason.ERROR)
        SubagentTaskStatus.KILLED -> resolveAgentLoopOutcome(AgentLoopExitReason.CANCELLED, cancelledResumable = false)
        SubagentTaskStatus.INTERRUPTED -> resolveAgentLoopOutcome(AgentLoopExitReason.CANCELLED, cancelledResumable = true)
        SubagentTaskStatus.RUNNING,
        SubagentTaskStatus.OUTPUTTING,
        null -> resolveAgentLoopOutcome(AgentLoopExitReason.ERROR)
    }
}

internal fun SubagentTaskStatus.toAgentLoopOutcome(
    persistedExitReason: AgentLoopExitReason? = null
): AgentLoopOutcome = resolveAgentLoopOutcomeFromStoredStatus(this, persistedExitReason)

/** 子代理任务当前对外口径：优先使用内存中的退出原因，重启后按旧状态字段兼容映射。 */
internal fun SubagentTask.resolveAgentOutcome(): AgentLoopOutcome =
    if (exitReason != null) {
        resolveAgentLoopOutcome(exitReason, cancelledResumable = status == SubagentTaskStatus.INTERRUPTED)
    } else {
        resolveAgentLoopOutcomeFromStoredStatus(status)
    }

internal fun SubagentTask.agentExitReasonText(): String =
    exitReason?.name?.lowercase()
        ?: when (status) {
            SubagentTaskStatus.SUCCEEDED -> AgentLoopExitReason.FINAL_RESPONSE.name.lowercase()
            SubagentTaskStatus.INTERRUPTED,
            SubagentTaskStatus.RUNNING,
            SubagentTaskStatus.OUTPUTTING -> "unknown_interrupted"
            else -> "unknown"
        }

/** 卡片/进度统一状态文案（去重后由主/子/通知共用）。 */
internal fun agentOutcomeStatusText(outcome: AgentLoopOutcome): String = when {
    outcome.completed -> "子代理完成"
    outcome.failed -> "子代理失败"
    outcome.cancelled && !outcome.resumable -> "子代理已终止"
    outcome.waitingForUser -> "子代理等待确认"
    outcome.paused || outcome.resumable || outcome.cancelled -> "子代理已中断"
    else -> "子代理失败"
}

internal fun agentOutcomeCardLabel(outcome: AgentLoopOutcome): String = when {
    outcome.completed -> "✅ ${agentOutcomeStatusText(outcome)}"
    outcome.failed -> "❌ ${agentOutcomeStatusText(outcome)}"
    outcome.cancelled && !outcome.resumable -> "⛔ ${agentOutcomeStatusText(outcome)}"
    outcome.waitingForUser || outcome.paused || outcome.resumable || outcome.cancelled ->
        "⏸ ${agentOutcomeStatusText(outcome)}"
    else -> "❌ ${agentOutcomeStatusText(outcome)}"
}

internal fun classifyPlainResponse(content: String, finishReason: String?): AgentLoopExitReason = when {
    finishReason == "content_filter" -> AgentLoopExitReason.FILTERED
    finishReason in TRUNCATED_FINISH_REASONS -> AgentLoopExitReason.TRUNCATED
    content.isBlank() -> AgentLoopExitReason.EMPTY_RESPONSE
    else -> AgentLoopExitReason.FINAL_RESPONSE
}
