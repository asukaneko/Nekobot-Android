package com.nekobot.app.data.local.ai

/**
 * AI 管线数据模型与回调接口，对应原仓库 nbot/core/ai_pipeline.py 的数据类部分。
 *
 * 包含：PipelineContext / PipelineResult / ProgressReporter / PipelineCallbacks。
 * 所有频道（web/qq/local）通过实现 PipelineCallbacks 接入统一管线。
 */

// ============================================================================
// 管线上下文
// ============================================================================

/**
 * 贯穿 AI 管道的上下文，承载输入 → 中间状态 → 输出。
 *
 * 对应原仓库 PipelineContext。
 */
class PipelineContext(
    /** 聊天请求 */
    val chatRequest: ChatRequest,
    /** 频道适配器（可选，用于构建 assistant_message 等） */
    val adapter: Any? = null
) {
    // === 会话 / 消息准备 ===
    /** 准备好的消息列表（含 system prompt） */
    var messages: List<Map<String, Any>> = emptyList()
    /** 工具调用历史（用于"继续"功能） */
    var toolCallHistory: List<Map<String, Any>>? = null

    // === 知识库 ===
    /** RAG 检索到的知识文本 */
    var knowledgeText: String = ""
    var knowledgeRetrieved: Boolean = false

    // === 附件处理 ===
    /** 图片 URL 列表（可能是 http URL 或 base64 data URI） */
    val imageUrls: MutableList<String> = mutableListOf()
    /** 图片附件名列表（与 imageUrls 一一对应，用于描述标注） */
    val imageNames: MutableList<String?> = mutableListOf()
    /** 视觉模型识别后的图片描述列表 */
    val imageDescriptions: MutableList<String> = mutableListOf()
    /** 文件文本内容列表 */
    val fileContents: MutableList<String> = mutableListOf()

    // === 工具上下文 ===
    /** 工具执行上下文（工作区路径等） */
    var toolContext: Map<String, Any> = emptyMap()

    // === 停止控制 ===
    /** 停止标志（true 表示用户请求停止） */
    @Volatile
    var stopped: Boolean = false
    /** 外部会话级停止信号；用于同步模型/工具循环主动轮询。 */
    var stopRequested: () -> Boolean = { false }

    fun shouldStop(): Boolean = stopped || stopRequested()

    // === 流式状态 ===
    /** 流式消息对象（流式期间累积） */
    var streamedMessage: Map<String, Any>? = null

    // === 角色运行时 ===
    /** 角色运行时本轮上下文 */
    var characterTurn: CharacterTurnContext? = null
    var sceneTurn: SceneTurn? = null
    var cardMacros: com.nekobot.app.data.model.CardMacros? = null
    var characterLife: com.nekobot.app.data.model.CharacterLife? = null

    // === PromptStack ===
    /** 本轮提示词栈 */
    val promptStack: PromptStack = PromptStack()

    // === 结果 ===
    /** 最终回复文本 */
    var finalContent: String = ""
    /** 本轮模型返回的完整思考/推理文本。 */
    var finalReasoning: String = ""
    /** 是否被用户提前停止 */
    var stoppedPrematurely: Boolean = false
    /** 工具调用追踪 */
    var toolTrace: List<Map<String, Any>> = emptyList()
    /** 本轮 Agent 工具实际发送到聊天中的工作区文件引用。 */
    val sentFileReferences: MutableList<String> = mutableListOf()
    /** 本轮 Agent 通过 send_sticker 发送的表情名称（最终以 `[名称]` 写入回复正文）。 */
    val sentStickerNames: MutableList<String> = mutableListOf()
    /** 连续错误计数 */
    var consecutiveErrors: Int = 0
    /** token 用量 */
    var usage: Map<String, Any> = emptyMap()
    /** 错误信息 */
    var error: String? = null
    /** 扩展元数据 */
    val metadata: MutableMap<String, Any> = mutableMapOf()
}

// ============================================================================
// 管线结果
// ============================================================================

/**
 * 管道处理结果。
 * 对应原仓库 PipelineResult。
 */
data class PipelineResult(
    val finalContent: String = "",
    val assistantMessage: Map<String, Any>? = null,
    val toolTrace: List<Map<String, Any>> = emptyList(),
    val canContinue: Boolean = false,
    val stoppedPrematurely: Boolean = false,
    val usage: Map<String, Any> = emptyMap(),
    val error: String? = null,
    val metadata: Map<String, Any> = emptyMap()
) {
    /** 转换为 ChatResponse */
    fun toChatResponse(): ChatResponse = ChatResponse(
        finalContent = finalContent,
        assistantMessage = assistantMessage,
        toolTrace = toolTrace,
        canContinue = canContinue,
        usage = usage,
        error = error,
        metadata = metadata
    )
}

// ============================================================================
// 进度报告接口
// ============================================================================

/**
 * 抽象的进度报告接口。
 * Web 频道通过实现此接口推送实时进度，其他频道使用默认空实现。
 *
 * 对应原仓库 ProgressReporter。
 */
open class ProgressReporter {
    open fun onPreparingStart(ctx: PipelineContext) {}
    open fun onAttachmentStart(ctx: PipelineContext, count: Int) {}
    open fun onAttachmentItem(ctx: PipelineContext, name: String, itemType: String) {}
    open fun onAttachmentItemDone(ctx: PipelineContext, name: String, success: Boolean, resultPreview: String = "") {}
    open fun onAttachmentsDone(ctx: PipelineContext) {}
    open fun onKnowledgeStart(ctx: PipelineContext) {}
    open fun onKnowledgeDone(ctx: PipelineContext, retrieved: Boolean) {}
    open fun onThinkingStart(ctx: PipelineContext) {}
    open fun onThinkingContent(ctx: PipelineContext, content: String) {}
    /**
     * Agent 循环中「本轮不是最终答复」的中间回复正文。
     *
     * 该正文所在的气泡会被下一轮模型输出替换，由进度卡片完整留档展示。
     */
    open fun onIntermediateContent(ctx: PipelineContext, content: String) {}
    open fun onToolStart(ctx: PipelineContext, toolName: String, arguments: Map<String, Any>, thinking: String) {}
    open fun onToolDone(ctx: PipelineContext, toolName: String, result: Map<String, Any>, thinking: String) {}
    open fun onToolIteration(ctx: PipelineContext, iteration: Int) {}
    open fun onSendMessage(ctx: PipelineContext, content: String) {}
    open fun onSendFile(ctx: PipelineContext, filePath: String, filename: String) {}
    open fun onDone(ctx: PipelineContext) {}
    open fun onWaitingConfirmation(ctx: PipelineContext, command: String, requestId: String) {}
}

// ============================================================================
// 模型调用函数类型
// ============================================================================

/**
 * 模型调用函数签名。
 *
 * @param messages 消息列表
 * @param stopped 是否已停止
 * @return 模型响应字典（含 content / tool_calls / usage / finish_reason 等）
 */
typealias ModelCall = (messages: List<Map<String, Any>>, stopped: Boolean) -> Map<String, Any>

/**
 * 流式模型调用函数签名，返回 chunk 序列。
 */
typealias StreamModelCall = (messages: List<Map<String, Any>>, stopped: Boolean) -> List<Map<String, Any>>

// ============================================================================
// 管线回调接口
// ============================================================================

/**
 * 频道需实现的回调接口。
 *
 * 所有方法都有默认实现，简单频道只需覆写约 2-4 个方法。
 * 对应原仓库 PipelineCallbacks。
 */
open class PipelineCallbacks {
    /**
     * 根任务预算账本。本地 Agent 频道由仓库在启动一轮时安装；
     * 其余频道/测试为空时由 AIPipeline 在工具循环入口创建本轮独立账本。
     */
    internal var runBudgetLedger: AgentRunBudgetLedger? = null

    /**
     * 写操作回执控制器。本地 Agent 频道在启动一轮时安装；为空时工具循环
     * 不记操作回执（兼容旧恢复路径与其它频道）。
     */
    internal var runOperationController: AgentOperationController? = null

    /**
     * M4：任务验收控制器。本地 Agent 频道在启动一轮时安装；
     * 为空时工具循环不增加验收检查，保持普通问答与旧路径行为。
     */
    internal var runTaskAcceptance: AgentTaskAcceptanceController? = null

    /** M4：无进展监测；只处理有验收契约的任务。 */
    internal var runProgressMonitor: ProgressMonitor? = null

    /** M5：本轮模型实际可见工具与按需发现状态；为空时保持完整工具列表。 */
    internal var runToolExposure: AgentToolExposure? = null

    /** M5：本轮任务权限范围；为空时沿用旧的会话工具集约束。 */
    internal var runToolPermissions: AgentToolAccessController? = null

    open suspend fun prepareCharacterPromptSettings(ctx: PipelineContext) = Unit

    open fun getCompanionSpeakingPrompt(ctx: PipelineContext): String? = null

    /** 由频道读取偏好；角色思考风格与显示开关无关。 */
    open fun getCharacterThinkingSettings(ctx: PipelineContext) = CharacterThinkingSettings()

    /** 本轮实际请求强度；本地频道覆盖为调用模型时使用的同一值。 */
    open fun getReasoningEffort(ctx: PipelineContext) = com.nekobot.app.data.model.ReasoningEffort.fromValue(
        (ctx.metadata["reasoning_effort"] ?: ctx.chatRequest.metadata["reasoning_effort"]) as? String
    )

    /**
     * 按当前模型单价估算本轮已消耗 token 的费用（美元）。
     *
     * 供 Agent 运行预算（[AgentRunBudget.maxCostUsd]）使用；返回 0 表示这条链路没有价格
     * 信息，费用上限因此不会被触发。本地频道用当前激活模型的价格表覆盖。
     */
    open fun estimateRunCostUsd(inputTokens: Long, outputTokens: Long): Double = 0.0

    /** 按实际模型估算费用；返回 null 表示缺少价格（需明确标记估算不完整）。 */
    open fun estimateRunCostUsd(modelName: String?, inputTokens: Long, outputTokens: Long): Double? = null

    /** 模型调用前的预算预留：输入估算 + 当前模型最大输出；与上下文容量分开。 */
    open fun agentBudgetReservation(
        messages: List<Map<String, Any>>,
        inputOverheadTokens: Int
    ): AgentBudgetReservationRequest = AgentBudgetReservationRequest(
        estimatedInputTokens = estimateLocalMessagesTokens(messages).toLong() + inputOverheadTokens.coerceAtLeast(0),
        maxOutputTokens = 0L
    )

    open suspend fun finalizeContext(ctx: PipelineContext, messages: List<Map<String, Any>>,
        tools: List<Map<String, Any>>, dynamic: String): List<Map<String, Any>> = messages

    // ---- 会话 / 消息 I/O ----

    /**
     * 返回会话的完整消息列表（包含 system prompt）。
     * 默认：用 getSystemPrompt + 当前用户消息构建。
     */
    open fun loadMessages(ctx: PipelineContext): List<Map<String, Any>> {
        val system = getSystemPrompt(ctx)
        val messages = mutableListOf<Map<String, Any>>()
        if (system.isNotEmpty()) {
            messages.add(mapOf("role" to "system", "content" to system))
        }
        messages.add(mapOf("role" to "user", "content" to ctx.chatRequest.content))
        return messages
    }

    /** 返回此会话的系统提示词 */
    open fun getSystemPrompt(ctx: PipelineContext): String = ""

    /** 持久化助手消息到会话存储 */
    open fun saveAssistantMessage(ctx: PipelineContext, message: Map<String, Any>) {}

    /** 同步保存返回后、向界面发出完成事件前通知；不能依赖可能被取消的后处理。 */
    open fun onAssistantMessageSaved(ctx: PipelineContext, message: Map<String, Any>) {}

    /**
     * 持久化 Agent 工具循环的协议安全检查点。
     *
     * [toolCallHistory] 只会在同一轮 assistant 的全部 tool_calls 都获得 tool 结果后回调，
     * 因而恢复时不会构造缺少工具响应的非法消息序列。
     */
    open fun saveAgentCheckpoint(
        ctx: PipelineContext,
        toolCallHistory: List<Map<String, Any>>,
        stage: String,
        lastToolName: String? = null
    ) {}

    /** 记录当前正在执行的工具；此时仍保留上一个安全检查点。 */
    open fun markAgentToolRunning(ctx: PipelineContext, toolName: String) {}

    /**
     * 触发 agent.* Hook 事件（Agent 模式专属）。
     *
     * Agent 工具循环的每个关键节点都会调用它：会话开始/结束、每轮决策、工具调用前后、
     * 上下文裁剪与出错。默认实现什么都不做，只有本地频道（带 HookExecutor）会真正执行。
     *
     * @param eventType 事件 id，如 `agent.tool.before_call`
     * @param payload 事件载荷（工具名/参数/结果、迭代轮次、模型名、正文等）
     * @return 需要在执行前拦截本次工具调用时返回原因；null 表示放行
     */
    open suspend fun triggerAgentHook(
        ctx: PipelineContext,
        eventType: String,
        payload: AgentHookPayload = AgentHookPayload()
    ): String? = null

    /**
     * 逐条持久化 Agent 工具循环产生的 assistant/tool 消息。
     *
     * 与 [saveAgentCheckpoint] 的区别：检查点只记录进度（不含正文），
     * 本方法在消息产生的当下就把正文落库，进程被回收/用户中断时不会丢工具结果。
     *
     * @param usage 生成该条 assistant 消息的那次模型调用的 Token 用量与模型；tool 行为 null。
     *   实现方应与消息写在同一条记录里，这样每完成一轮工具调用就已经把用量落库。
     */
    open fun persistAgentToolMessage(
        ctx: PipelineContext,
        message: Map<String, Any>,
        usage: ModelCallUsage? = null
    ) {}

    /**
     * 逐轮记录 Agent 工具循环内单次模型调用的 Token 用量。
     *
     * 工具循环里每完成一轮工具调用就会回调一次：实现方应立刻写入用量明细，
     * 而不是等整轮会话结束后再合并成一条记录。
     */
    open fun recordAgentModelUsage(ctx: PipelineContext, usage: ModelCallUsage) {}

    /** 循环裁剪后同步有效工具轨迹，防止上下文统计和中断恢复重新载入已移出的内容。 */
    open fun synchronizeAgentToolContext(ctx: PipelineContext, messages: List<Map<String, Any>>) {}

    /**
     * 按工具调用编号查询已保存的证据引用，供上下文裁剪后按编号取证。
     * 只读索引，不会重跑原工具（尤其是写操作）。
     */
    open fun agentToolEvidenceReference(ctx: PipelineContext, message: Map<String, Any>): String? = null

    /**
     * 取出（并清空）当前待注入的用户消息，在工具循环每轮模型调用前调用。
     *
     * 用于 Agent 会话“排队消息立即发送”：返回的消息文本会以 user 角色
     * 插入下一轮模型上下文，先于后续工具调用被模型看到。
     * 返回空列表表示当前没有待注入消息。
     */
    open fun drainPendingUserMessages(ctx: PipelineContext): List<String> = emptyList()

    // ---- AI 模型交互 ----

    /**
     * 返回 model_call 函数。
     * 子类必须覆写此方法以提供实际的 AI 调用能力。
     *
     * @param ctx 管线上下文
     * @param tools 可用工具定义列表（空列表表示不启用工具）
     * @return model_call 函数
     */
    open fun buildModelCall(ctx: PipelineContext, tools: List<Map<String, Any>>): ModelCall {
        throw NotImplementedError("buildModelCall must be implemented by the channel")
    }

    /** 返回流式 model_call 或 null（不支持流式） */
    open fun buildModelCallStreaming(ctx: PipelineContext, tools: List<Map<String, Any>>): StreamModelCall? = null

    // ---- 输出 / 回复 ----

    /** 发送最终助手消息给用户。必须覆写。 */
    open fun sendResponse(ctx: PipelineContext, message: Map<String, Any>) {
        throw NotImplementedError("sendResponse must be implemented by the channel")
    }

    open fun onStreamStart(ctx: PipelineContext, message: Map<String, Any>) {}
    open fun onReasoningChunk(ctx: PipelineContext, chunk: String, messageId: String) {}
    open fun onStreamChunk(ctx: PipelineContext, chunk: String, messageId: String) {}
    open fun onStreamEnd(ctx: PipelineContext, messageId: String) {}

    /**
     * 本轮助手消息应使用的 id；返回 null 表示由管线新建一条消息。
     *
     * swipes 重新生成时，回复要写回**原来那条**助手消息（作为新候选），
     * 因此推给 UI 的消息 id 必须与持久化 id 一致，否则界面会多出一条重复气泡。
     */
    open fun resolveAssistantMessageId(ctx: PipelineContext): String? = null

    // ---- 进度报告 ----

    /** 返回 ProgressReporter 实例。默认返回空实现。 */
    open fun getProgressReporter(ctx: PipelineContext): ProgressReporter = ProgressReporter()

    // ---- 工具确认 ----

    /** 工具需要用户确认时调用 */
    open fun onConfirmationRequired(ctx: PipelineContext, requestId: String, command: String) {}

    /**
     * 检查用户输入是否为确认/拒绝。
     * @return "confirm" / "reject" / null
     */
    open fun checkConfirmation(ctx: PipelineContext, userInput: String): String? = null

    // ---- 知识库 ----

    /** 搜索知识库并返回格式化文本。默认不检索。 */
    open fun searchKnowledge(ctx: PipelineContext, query: String): String = ""

    // ---- 工作区 ----

    /** 确保会话工作区存在。返回工作区路径。 */
    open fun ensureWorkspace(ctx: PipelineContext): String = ""

    /** 返回工作区上下文字典（供工具使用） */
    open fun getWorkspaceContext(ctx: PipelineContext): Map<String, Any> = emptyMap()

    /** 返回自动记忆需要的频道上下文 */
    open fun getMemoryContext(ctx: PipelineContext): Map<String, Any> = getWorkspaceContext(ctx)

    // ---- 附件解析 ----

    /**
     * 解析单个附件，返回 {type, name, data, path, text_content, error} 或 null。
     */
    open fun resolveAttachmentData(ctx: PipelineContext, attachment: Map<String, Any>): Map<String, Any>? = null

    /** 当前对话模型是否可直接接收图片内容块。 */
    open fun supportsDirectImageInput(ctx: PipelineContext): Boolean = false

    /**
     * 调用视觉模型识别图片内容，返回每张图片的文本描述。
     *
     * - 输入 [imageUrls] 为待识别的图片 URL 或 base64 data URI 列表
     * - 返回与输入等长的描述列表；识别失败的图片返回失败标记文本（非空）
     * - 默认实现返回空列表，表示该频道不支持视觉识别
     *
     * 此方法为 suspend，子类可通过协程调用异步视觉 API。
     */
    open suspend fun resolveImages(ctx: PipelineContext, imageUrls: List<String>): List<String> = emptyList()

    // ---- 后处理 ----

    /** AI 响应完成后的回调 */
    open fun onResponseComplete(ctx: PipelineContext, result: PipelineResult) {}

    // ---- 角色运行时 ----

    /** 返回角色身份标识 (CharacterIdentity)，默认 null 表示不启用角色运行时 */
    open fun getCharacterContext(ctx: PipelineContext): CharacterIdentity? = null

    /** 返回 CharacterRuntime 实例，默认 null */
    open fun getCharacterRuntime(ctx: PipelineContext): CharacterRuntime? = null

    // ---- 工具执行 ----

    /**
     * 执行工具调用。
     * @param toolName 工具名
     * @param args 工具参数
     * @param toolContext 工具上下文
     * @return 工具执行结果字典
     */
    open suspend fun executeTool(
        toolName: String,
        args: Map<String, Any>,
        toolContext: Map<String, Any>
    ): Map<String, Any> = emptyMap()
}

/**
 * Agent Hook 事件载荷（agent.* 事件专用）。
 *
 * 只携带事件本身需要的数据，具体上下文（会话/角色/状态）由频道从 [PipelineContext] 补齐。
 */
data class AgentHookPayload(
    /** 工具名（agent.tool.* / agent.error 使用） */
    val toolName: String? = null,
    /** 工具参数（已脱敏） */
    val toolArgs: Map<String, Any> = emptyMap(),
    /** 工具结果 */
    val toolResult: Map<String, Any>? = null,
    /** 工具循环轮次，从 0 开始 */
    val iteration: Int = 0,
    /** 实际使用的模型名 */
    val modelName: String? = null,
    /** 会话级正文（agent.session.end 为最终回复，agent.error 为错误摘要） */
    val content: String? = null,
    /** 错误信息（agent.error 使用） */
    val error: String? = null,
    /** 是否来自子代理的工具循环 */
    val subagent: Boolean = false
)
