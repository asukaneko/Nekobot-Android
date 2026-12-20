package app.lianxu.independent

/**
 * 查资料回复落进聊天流时的显示节奏：本页会话里新到的那一条，第一条气泡马上出现，
 * 后面几条按 [ReplyPacing] 的间隔一条条冒出来，全部冒完才露出底部的来源卡片和时间。
 * 页面打开时库里已有的历史回复、减动效和多选状态都直接完整显示。
 * 主聊天同轮回复属于所属 ChatTurn，已由流式预览（ChatReplyDraft）或非流式直接呈现负责，
 * 不再由这里二次逐条重播；只对没有所属 ChatTurn 的旧版独立查资料消息启用。
 */
internal object ResearchPacing {
    /** 落库到这一页画出首帧之间允许的时间差。 */
    const val ARRIVAL_SLACK_MS = 2_000L

    fun paced(
        row: ResearchTask?,
        openedAt: Long,
        reduced: Boolean,
        selecting: Boolean,
        ownedByChatTurn: Boolean = false,
    ): Boolean =
        row != null && !ownedByChatTurn && !reduced && !selecting &&
            row.state in setOf("done", "tool_offline") &&
            row.updated >= openedAt - ARRIVAL_SLACK_MS

    fun total(text: String): Int = ChatBubbleSegments.forMessage(text, false).size

    /** 第一条马上出；空文本没有气泡。 */
    fun initial(total: Int): Int = if (total > 0) 1 else 0

    fun advance(shown: Int, total: Int): Int = (shown + 1).coerceAtMost(total)
}
