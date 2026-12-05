package app.lianxu.independent

internal data class ChatSummaryGuard(
    val state: State = State.Hidden,
    val sendBlocked: Boolean = false,
    val title: String = "",
    val label: String? = null,
    val description: String = "",
    val primary: String = "",
) {
    enum class State { Hidden, Running, Warning, Blocked }

    companion object {
        fun evaluate(rules: MemoryRules, unsummarizedRounds: Int, failure: MemoryBatchRepository.Failure?,
                     summarizing: Boolean, hasUnacknowledgedReview: Boolean, showRunning: Boolean): ChatSummaryGuard {
            val cap = rules.recentRounds.toLong() + rules.summaryRounds
            val blocked = !rules.adaptiveContext && unsummarizedRounds > cap
            val reason = buildString {
                if (hasUnacknowledgedReview) append("有条目被改动，需要核对。")
                if (failure != null && (blocked || !hasUnacknowledgedReview)) append(MemoryRepairFeedback.reason(failure.code)).append("。")
            }
            val primary = when {
                hasUnacknowledgedReview -> "去核对"
                failure != null -> "重试总结"
                else -> "立即总结"
            }
            val rounds = failure?.takeIf { it.firstRound > 0 }?.let { "第 ${it.firstRound}—${it.lastRound} 轮" }
            if (summarizing) {
                if (!showRunning && !blocked && reason.isEmpty()) return ChatSummaryGuard()
                val remaining = ((unsummarizedRounds.toLong() - rules.recentRounds).coerceAtLeast(1) +
                    rules.summaryRounds - 1) / rules.summaryRounds
                return ChatSummaryGuard(State.Running, blocked, "正在补跑记忆总结…",
                    if (rules.adaptiveContext) "整理中" else "还剩 ${remaining} 批",
                    "正在整理聊天记录，每完成一批就会保存进度。")
            }
            if (blocked) {
                val action = if (hasUnacknowledgedReview) "核对" else "整理"
                return ChatSummaryGuard(State.Blocked, true, "积压 ${unsummarizedRounds} 轮未总结，先${action}再聊",
                    rounds?.let { "卡在$it" } ?: "上限 ${cap} 轮",
                    "已超过你设的上限（${rules.recentRounds} + ${rules.summaryRounds} = ${cap} 轮）。${reason}先跑通总结就能接着发。", primary)
            }
            if (reason.isEmpty()) return ChatSummaryGuard()
            val limit = if (rules.adaptiveContext) "。" else "（上限 ${cap} 轮）。"
            val action = if (hasUnacknowledgedReview) "核对后可继续总结" else "点一下重试"
            return ChatSummaryGuard(State.Warning, false, if (hasUnacknowledgedReview) "记忆总结待核对" else "记忆总结卡住了",
                rounds, "${reason}当前已攒 ${unsummarizedRounds} 轮${limit}${action}，不会丢聊天记录。", primary)
        }
    }
}
