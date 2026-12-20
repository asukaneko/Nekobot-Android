package com.nekobot.app.data.local.ai

import com.nekobot.app.data.local.LocaleHelper
import com.google.gson.Gson
import com.nekobot.app.data.local.LocalLogger
import com.nekobot.app.data.model.ThinkingStep
import com.nekobot.app.R

/**
 * 子代理一次运行的规格与执行结果。
 */
data class SubagentRunSpec(
    /** 子代理任务标识（由 [SubagentTaskStore] 分配）。 */
    val taskId: String,
    /** 委派给子代理的独立任务文本。 */
    val prompt: String,
    /** 当前嵌套深度（顶层父会话为 1，其子代理为 2，以此类推）。 */
    val depth: Int,
    /** 父级子代理任务 id（顶层调用为 null，用于限制最大深度与追踪）。 */
    val parentTaskId: String?,
    /** 是否后台运行：后台时本处登记任务后立即返回，执行在独立协程。 */
    val runInBackground: Boolean
)

/** 子代理执行结果。 */
data class SubagentRunResult(
    val content: String,
    val error: String? = null,
    val status: SubagentTaskStatus = SubagentTaskStatus.SUCCEEDED,
    val modelName: String = "",
    val toolCalls: Int = 0,
    /** 统一退出原因；M1 只保存在内存，M2 持久化。 */
    val exitReason: AgentLoopExitReason = AgentLoopExitReason.ERROR,
    /** M6：验收结论、证据引用、资源变更和剩余问题。 */
    val verdict: TaskVerdict? = null,
    val evidenceRefs: List<String> = emptyList(),
    val changedResources: List<String> = emptyList(),
    val remainingIssues: List<String> = emptyList(),
    /** 仅基础设施类失败允许一次只读自动重派；验收失败走有限纠错。 */
    val retryable: Boolean = false
)

/**
 * 子代理执行回调：由 LocalPipelineCallbacks 注入，用于让子代理复用当前会话的
 * 故障转移模型队列、本地工具执行器与停止信号。
 *
 * 对齐 DSH 的 subagent 设计：子代理是一个全新的、独立的 Agent 上下文，只携带
 * 委派任务文本 + 轻量系统提示词，不继承父会话的角色、世界书或历史消息；但它
 * 使用与父模型相同的故障转移队列完成推理，并可调用与主会话一致的本地工具，从而
 * 真正执行任务。
 */
fun interface SubagentRunDelegate {
    /** 以给定规格运行子代理，返回执行结果。 */
    suspend fun run(spec: SubagentRunSpec): SubagentRunResult
}

/**
 * 子代理执行器。
 *
 * 负责把委派任务包装成"系统提示词 + 单条用户任务"的独立上下文中，运行有限的
 * 工具循环（复用 [runToolLoopSession]），最终把子代理的结论文本返回给父模型。
 *
 * 深度限制：新建子代理前调用 [assertSubagentDepth]，超过 [SubagentTaskStore] 当前
 * 深度上限时直接拒绝，防止无限递归（对齐 DSH 的 maxDepth）。
 */
internal object SubagentRunner {

    private const val TAG = "SubagentRunner"

    /**
     * 检查是否允许再创建一层子代理。
     *
     * @param requestedDepth 将要创建的子代理深度（顶层父会话 depth=1 → 子代理 depth=2）。
     * @param maxDepth 配置的最大层级（0 表示禁止委派）。
     * @return null 表示允许；否则返回拒绝原因文本。
     */
    fun guardDepth(requestedDepth: Int, maxDepth: Int): String? = when {
        maxDepth <= 0 -> "Subagent 功能已禁用（最大深度为 0）"
        requestedDepth > maxDepth ->
            "已达到子代理最大嵌套深度（$maxDepth），无法再创建子代理。请在父会话内直接完成该任务。"
        else -> null
    }

    /**
     * 执行一个前台子代理：构建独立上下文并运行工具循环。
     *
     * @param delegate 提供 modelCall 与工具执行能力的委托（见 [SubagentDelegateScope]）。
     * @param taskId 任务登记 id
     * @param prompt 委派任务
     * @param language 当前的系统提示词语言（zh/en/ja/ko）
     * @param maxToolIterations 子代理内部允许的最大工具调用迭代数
     * @param shouldStop 全局停止信号（父会话被停止时一并停止子代理）
     * @param onProgress 可选：子代理每一步进度变化回调，参数依次为（卡片头部文本、是否完成、当前步骤列表）。
     */
    internal suspend fun runForeground(
        delegate: SubagentDelegateScope,
        taskId: String,
        description: String,
        prompt: String,
        language: String,
        maxToolIterations: Int,
        shouldStop: () -> Boolean,
        onProgress: ((header: String, isComplete: Boolean, steps: List<ThinkingStep>) -> Unit)? = null,
        /** 子代理自己的输入 token 预算（0 表示不做循环内上下文管理）。 */
        contextBudgetTokens: Int = 0,
        /** 中断恢复时追加到系统提示和原始任务之后的协议消息。 */
        restoredMessages: List<Map<String, Any>> = emptyList(),
        /** 恢复卡片中的既有步骤，避免重启后进度从空白开始。 */
        initialSteps: List<ThinkingStep> = emptyList(),
        /** 前台父会话暂停时保留为可恢复状态；后台显式终止仍保持 KILLED。 */
        stoppedStatus: SubagentTaskStatus = SubagentTaskStatus.KILLED
    ): SubagentRunResult {
        if (shouldStop()) {
            return SubagentRunResult(
                "",
                error = "生成已停止",
                status = stoppedStatus,
                exitReason = AgentLoopExitReason.CANCELLED
            )
        }
        // 独立上下文：轻量子代理系统提示 + 委派任务。
        val systemPrompt = buildSubagentSystemPrompt(language)
        val messages = listOf<Map<String, Any>>(
            mapOf("role" to "system", "content" to systemPrompt),
            mapOf("role" to "user", "content" to prompt)
        ) + restoredMessages

        val stepSink = SubagentProgressCollector(description, initialSteps)
        val iterationBase = SubagentTaskStore.get(taskId)?.toolCalls ?: 0
        val changedResources = linkedSetOf<String>()
        SubagentTaskStore.get(taskId)?.changedResources?.let(changedResources::addAll)

        fun buildResult(
            content: String,
            error: String?,
            status: SubagentTaskStatus,
            exitReason: AgentLoopExitReason,
            modelName: String = "",
            toolCalls: Int = 0,
            verdict: TaskVerdict? = null
        ): SubagentRunResult {
            val evidence = (
                verdict?.contract?.conditions
                    ?.filter { it.status == TaskConditionStatuses.PASS }
                    ?.flatMap { it.evidenceRefs }
                    .orEmpty() +
                    delegate.taskAcceptance?.observedEvidenceRefs().orEmpty()
                ).distinct().takeLast(8)
            val issues = buildList {
                verdict?.contract?.conditions
                    ?.filter {
                        it.status == TaskConditionStatuses.FAIL ||
                            it.status == TaskConditionStatuses.UNKNOWN
                    }
                    ?.take(10)
                    ?.forEach { condition ->
                        add(
                            encodeSubagentIssue(
                                condition.verification,
                                condition.parameters["path"] ?: condition.summary,
                                condition.status
                            )
                        )
                    }
                verdict?.unresolvedOperationIds?.forEach { add("operation_unresolved:$it") }
                if (exitReason != AgentLoopExitReason.FINAL_RESPONSE) {
                    add("exit:${exitReason.name.lowercase()}")
                }
            }
            return SubagentRunResult(
                content = content,
                error = error,
                status = status,
                modelName = modelName,
                toolCalls = toolCalls,
                exitReason = exitReason,
                verdict = verdict,
                evidenceRefs = evidence,
                changedResources = changedResources.toList(),
                remainingIssues = issues,
                retryable = status == SubagentTaskStatus.FAILED &&
                    exitReason in setOf(
                        AgentLoopExitReason.ERROR,
                        AgentLoopExitReason.EMPTY_RESPONSE,
                        AgentLoopExitReason.TRUNCATED
                    )
            )
        }
        val hooks = ToolLoopHooks(
            onIterationStart = { iteration, _ ->
                // 新一轮模型调用开始：若上一轮停在"输出中"，状态回到"执行中"。
                SubagentTaskStore.markRunning(taskId)
                stepSink.markIteration(iteration)
                SubagentTaskStore.update(id = taskId, toolCalls = maxOf(
                    SubagentTaskStore.get(taskId)?.toolCalls ?: 0,
                    iterationBase + iteration + 1
                ))
                onProgress?.invoke(stepSink.header(), stepSink.complete, stepSink.steps())
            },
            onToolStart = { toolCall, thinking, iteration, _ ->
                // 模型又开始调用工具：确认为"执行中"（本轮正文流若已标记为输出中，需要撤回）。
                SubagentTaskStore.markRunning(taskId)
                (toolCall["id"] as? String)?.let { callId ->
                    SubagentTaskStore.markToolCallRunning(taskId, callId)
                }
                stepSink.onToolStart(toolCall, thinking)
                onProgress?.invoke(stepSink.header(), stepSink.complete, stepSink.steps())
            },
            onToolResult = { toolCall, result, thinking, iteration, _ ->
                stepSink.onToolResult(toolCall, result)
                if (result["success"] != false) {
                    val toolName = (toolCall["name"] as? String).orEmpty()
                    val args = normalizeAgentToolArguments(toolCall["arguments"])
                    changedResources += AgentTaskCoordination.inferredWriteTargets(toolName, args)
                    SubagentTaskStore.setChangedResources(taskId, changedResources.toList())
                }
                onProgress?.invoke(stepSink.header(), stepSink.complete, stepSink.steps())
                null
            },
            onToolMessageAppended = { message, _ ->
                SubagentTaskStore.appendConversationMessage(taskId, message)
            },
            // Agent Hook：子代理内部复用主会话的 agent.tool.* 事件，
            // 这样"拦截高危工具"之类的守卫对子代理同样生效。
            onAgentToolBeforeCall = delegate.agentToolBeforeCall,
            onAgentToolAfterCall = delegate.agentToolAfterCall
        )

        // 子代理模型调用仍走与主会话相同的故障转移队列。
        // pendingUserMessages：嵌套场景下，它委派的后台子任务完成通知在下一轮模型
        // 调用前注入（SubagentTaskNoticeBus 按任务 id 隔离），父任务无需轮询即可拿到结果。
        val session = ToolLoopSession(
            initialMessages = messages,
            modelCall = delegate.buildModelCall(),
            toolExecutor = delegate.toolExecutor,
            maxIterations = maxToolIterations,
            maxConsecutiveErrors = 3,
            shouldStop = shouldStop,
            pendingUserMessages = { SubagentTaskNoticeBus.drain(taskId).filter(String::isNotBlank) },
            persistPendingUserMessages = true,
            hooks = hooks,
            contextBudgetTokens = { contextBudgetTokens },
            budgetLedger = delegate.budgetLedger,
            budgetReservation = delegate.budgetReservation,
            inputOverheadTokens = delegate.contextInputOverheadTokens,
            inputOverheadTokensProvider = delegate.contextInputOverheadTokensProvider,
            operationController = delegate.operationController,
            taskAcceptance = delegate.taskAcceptance,
            progressMonitor = delegate.progressMonitor
        )
        return try {
            val execution = runToolLoopSession(session)
            val loop = execution.loopResult
            val outcome = resolveAgentLoopOutcome(
                loop.exitReason,
                cancelledResumable = stoppedStatus == SubagentTaskStatus.INTERRUPTED
            )
            val status = if (loop.exitReason == AgentLoopExitReason.CANCELLED) {
                stoppedStatus
            } else {
                outcome.subagentStatus
            }
            if (outcome.completed) {
                val content = resolveLoopFinalContent(loop)
                stepSink.finish(status, loop.exitReason)
                onProgress?.invoke(stepSink.header(), true, stepSink.steps())
                buildResult(
                    content = content,
                    error = null,
                    status = status,
                    modelName = loop.modelName,
                    toolCalls = loop.iterations.coerceAtMost(maxToolIterations),
                    exitReason = loop.exitReason,
                    verdict = loop.taskVerdict
                )
            } else {
                stepSink.finish(status, loop.exitReason)
                onProgress?.invoke(stepSink.header(), true, stepSink.steps())
                buildResult(
                    content = "",
                    error = subagentExitError(loop.exitReason, loop.finalContent),
                    status = status,
                    modelName = loop.modelName,
                    toolCalls = loop.iterations.coerceAtMost(maxToolIterations),
                    exitReason = loop.exitReason,
                    verdict = loop.taskVerdict
                )
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // 任务被终止（subagent_kill / 协程取消）：补发终态卡片并返回 KILLED，
            // 不向上抛出——后台清理（通知路由/额度释放）仍要完整执行。
            LocalLogger.i(TAG, R.string.log_sub_terminated, e.message)
            val terminalStatus = if (shouldStop()) stoppedStatus else SubagentTaskStatus.KILLED
            stepSink.finish(terminalStatus, AgentLoopExitReason.CANCELLED)
            onProgress?.invoke(stepSink.header(), true, stepSink.steps())
            buildResult(
                content = "",
                error = "子代理执行已终止",
                status = terminalStatus,
                exitReason = AgentLoopExitReason.CANCELLED
            )
        } catch (e: ToolLoopModelError) {
            LocalLogger.w(TAG, R.string.log_sub_model_loop_failed, e.iteration, e.message)
            stepSink.finish(SubagentTaskStatus.FAILED, AgentLoopExitReason.ERROR)
            onProgress?.invoke(stepSink.header(), true, stepSink.steps())
            buildResult(
                content = "",
                error = e.message ?: "子代理模型调用失败",
                status = SubagentTaskStatus.FAILED,
                exitReason = AgentLoopExitReason.ERROR
            )
        } catch (e: Exception) {
            if (shouldStop()) {
                stepSink.finish(stoppedStatus, AgentLoopExitReason.CANCELLED)
                onProgress?.invoke(stepSink.header(), true, stepSink.steps())
                buildResult(
                    content = "",
                    error = "生成已停止",
                    status = stoppedStatus,
                    exitReason = AgentLoopExitReason.CANCELLED
                )
            } else {
                LocalLogger.w(TAG, R.string.log_sub_execution_error, e.message)
                stepSink.finish(SubagentTaskStatus.FAILED, AgentLoopExitReason.ERROR)
                onProgress?.invoke(stepSink.header(), true, stepSink.steps())
                buildResult(
                    content = "",
                    error = e.message ?: "子代理执行失败",
                    status = SubagentTaskStatus.FAILED,
                    exitReason = AgentLoopExitReason.ERROR
                )
            }
        }
    }

    private fun subagentExitError(reason: AgentLoopExitReason, loopContent: String): String = when (reason) {
        AgentLoopExitReason.ITERATION_LIMIT -> "达到子代理工具轮次上限，已保存进度；可恢复后继续。"
        AgentLoopExitReason.STALLED -> loopContent.ifBlank { "检测到连续相同调用，已停止并保留最近有效结果。" }
        AgentLoopExitReason.BUDGET_LIMIT -> loopContent.ifBlank { "达到根任务预算，已暂停并保留进度。" }
        AgentLoopExitReason.WAITING_USER -> loopContent.ifBlank { "子代理等待用户确认后继续。" }
        AgentLoopExitReason.EMPTY_RESPONSE -> "模型未返回内容。"
        AgentLoopExitReason.TRUNCATED -> "模型输出被截断。"
        AgentLoopExitReason.FILTERED -> loopContent.ifBlank { "内容被安全过滤。" }
        AgentLoopExitReason.CANCELLED -> "子代理执行被取消（父会话停止）"
        AgentLoopExitReason.ERROR -> "子代理执行失败"
        AgentLoopExitReason.FINAL_RESPONSE -> ""
    }

    /**
     * 子代理的轻量系统提示词：只包含核心行为契约 + 子代理专属约束，
     * 不注入角色、世界书、会话历史等父会话上下文。
     */
    internal fun buildSubagentSystemPrompt(language: String = "zh"): String {
        val base = buildLocalAgentBasePrompt(language)
        val lower = language.lowercase().replace('_', '-')
        val normalized = lower.substringBefore('-')
        // 繁体中文（zh-TW / zh-HK / zh-Hant）使用繁体提示词
        val key = if (normalized == "zh" && LocaleHelper.isTraditionalChinese(lower)) "zh-Hant" else normalized
        val guard = when (key) {
            "zh-Hant" -> """
                ## 你是子代理（Subagent）
                - 你是被父 Agent 委派執行一個獨立任務的子代理。你的職責是專注於完成下面給出的這個明確任務，並輸出清晰的結論。
                - 你只擁有本任務提供的上下文，看不到父會話的完整歷史、角色或世界書；因此請在需要時通過工具自行讀取/檢索所需資訊。
                - 完成任務後，僅返回任務結論給父 Agent，不要輸出工具呼叫記錄以外的中間過程。
            """.trimIndent()

            "zh" -> """
                ## 你是子代理（Subagent）
                - 你是被父 Agent 委派执行一个独立任务的子代理。你的职责是专注于完成下面给出的这个明确任务，并输出清晰的结论。
                - 你只拥有本任务提供的上下文，看不到父会话的完整历史、角色或世界书；因此请在需要时通过工具自行读取/检索所需信息。
                - 完成任务后，仅返回任务结论给父 Agent，不要输出工具调用记录以外的中间过程。
            """.trimIndent()
            "ja" -> """
                ## あなたはサブエージェントです
                - あなたは親 Agent から委託された独立したタスクを実行するサブエージェントです。以下の明確なタスクを完了し、明確な結論を出力してください。
                - あなたはこのタスクで提供された情報だけを持ち、親セッションの完全な履歴・キャラクター・ワールドブックは見えません。必要な情報はツールで読むか取得してください。
                - タスク完了後は、ツール呼び出し記録以外の中間過程を出さず、結論だけを親 Agent に返してください。
            """.trimIndent()
            "ko" -> """
                ## 당신은 서브 에이전트입니다
                - 당신은 부모 Agent가 위임한 독립된 작업을 실행하는 서브 에이전트입니다. 아래의 명확한 작업을 완료하고 명확한 결론을 출력하세요.
                - 당신은 이 작업에서 제공된 정보만 가지며, 부모 세션의 전체 기록·캐릭터·월드북을 볼 수 없습니다. 필요한 정보는 도구로 읽거나 가져오세요.
                - 작업 완료 후에는 도구 호출 기록 외의 중간 과정 없이 결론만 부모 Agent에게 반환하세요.
            """.trimIndent()
            else -> """
                ## You are a Subagent
                - You are a subagent delegated one independent task by a parent Agent. Complete the specific task below and produce a clear conclusion.
                - You only have the context provided in this task; you cannot see the parent session's full history, characters, or world book. Read or retrieve needed information with tools.
                - After completing the task, return only the conclusion to the parent Agent, not the intermediate tool-work beyond the tool-call log.
            """.trimIndent()
        }
        return "$base\n\n$guard"
    }
}

/**
 * 子代理运行时委托作用域：提供模型调用与工具执行，由 LocalPipelineCallbacks 装配。
 *
 * [agentToolBeforeCall] / [agentToolAfterCall] 是可选的 Agent Hook 桥接：
 * 子代理执行工具时同样触发主会话的 agent.tool.* 事件。
 */
internal class SubagentDelegateScope(
    internal val buildModelCall: () -> ModelCall,
    internal val toolExecutor: suspend (Map<String, Any>, String, Int, List<Map<String, Any>>) -> Map<String, Any>,
    /** 与父/根任务共享的预算账本；为空时子代理使用独立默认预算。 */
    internal val budgetLedger: AgentRunBudgetLedger? = null,
    /** 子代理模型调用前的预算预留估算。 */
    internal val budgetReservation: (List<Map<String, Any>>) -> AgentBudgetReservationRequest = { messages ->
        AgentBudgetReservationRequest(
            estimatedInputTokens = estimateLocalMessagesTokens(messages).toLong()
        )
    },
    /** 与主任务一致，上下文预算需预留子代理工具定义的 token。 */
    internal val contextInputOverheadTokens: Int = 0,
    /** M5：按当前可见工具定义动态计算输入开销。 */
    internal val contextInputOverheadTokensProvider: ((List<Map<String, Any>>) -> Int)? = null,
    /** 返回非空字符串表示拦截本次子代理工具调用。 */
    internal val agentToolBeforeCall: (suspend (Map<String, Any>, Int) -> String?)? = null,
    internal val agentToolAfterCall: (suspend (Map<String, Any>, Map<String, Any>, Int) -> Unit)? = null,
    /** 子代理执行代次绑定的写操作回执控制器；为空时不记回执。 */
    internal val operationController: AgentOperationController? = null,
    /** 子代理自己的验收契约；与主任务共享预算，但条件独立保存。 */
    internal val taskAcceptance: AgentTaskAcceptanceController? = null,
    internal val progressMonitor: ProgressMonitor? = null
)

/**
 * 收集子代理内部进度步骤，产出进度卡片的头部文本与步骤列表。
 *
 * 供 SubagentRunner 在工具循环期间把子代理调用过的工具、迭代次数转成
 * [ThinkingStep]，通过 [SubagentRunner.runForeground] 的 onProgress 回调推到 UI。
 */
internal class SubagentProgressCollector(
    private val description: String,
    initialSteps: List<ThinkingStep> = emptyList()
) {
    private val _steps = initialSteps.toMutableList()
    private var iteration = 0
    private var pendingToolName: String? = null
    private var pendingToolDetail: String? = null
    private var finalStatus: SubagentTaskStatus? = null
    private var finalOutcome: AgentLoopOutcome? = null
    var complete: Boolean = false
        private set

    /** 当前头部文本：运行中或已完成 / 失败。 */
    fun header(): String = when {
        finalOutcome != null -> "${agentOutcomeCardLabel(finalOutcome!!)}: $description"
        pendingToolName != null -> "子代理: $description · $pendingToolName"
        else -> "子代理: $description"
    }

    fun steps(): List<ThinkingStep> = _steps.toList()

    fun markIteration(iteration: Int) {
        this.iteration = iteration
    }

    fun onToolStart(toolCall: Map<String, Any>, thinking: String) {
        val name = (toolCall["name"] as? String) ?: "tool"
        pendingToolName = name
        pendingToolDetail = previewArgs(toolCall["arguments"])
        _steps.add(
            ThinkingStep(
                type = "tool",
                name = name,
                status = "running",
                detail = pendingToolDetail,
                // 与主 Agent 一致：参数按「参数名 → 参数值」结构化留档，详情弹窗可直接阅读
                arguments = boundedAgentArguments(normalizeAgentToolArguments(toolCall["arguments"]))
                    .takeIf { it.isNotEmpty() }
            )
        )
    }

    fun onToolResult(toolCall: Map<String, Any>, result: Map<String, Any>) {
        val name = (toolCall["name"] as? String) ?: "tool"
        // 与主 Agent 一致：图片 data URI 不进入预览。
        val displayResult = sanitizeAgentToolResultForDisplay(result)
        val preview = previewResult(displayResult)
        // 与主 Agent 共用同一套预览上限：子代理卡片不能因为绕开常量而显示全量结果。
        val boundedResult = boundedAgentValuePreview(displayResult, AgentToolLimits.progressPreviewChars())
        val index = _steps.indexOfLast { it.type == "tool" && it.name == name && it.status != "done" }
        if (index >= 0) {
            _steps[index] = _steps[index].copy(status = "done", detail = preview, fullResult = boundedResult)
        } else {
            _steps.add(
                ThinkingStep(
                    type = "tool_done",
                    name = name,
                    status = "done",
                    detail = preview,
                    fullResult = boundedResult
                )
            )
        }
        pendingToolName = null
    }

    fun finish(status: SubagentTaskStatus, exitReason: AgentLoopExitReason? = null) {
        complete = true
        finalStatus = status
        finalOutcome = if (exitReason != null) {
            resolveAgentLoopOutcome(exitReason, cancelledResumable = status == SubagentTaskStatus.INTERRUPTED)
        } else {
            status.toAgentLoopOutcome()
        }
        for (i in _steps.indices) {
            if (_steps[i].status == "running" || _steps[i].status == "active") {
                _steps[i] = _steps[i].copy(status = "done")
            }
        }
        _steps.add(
            ThinkingStep(
                type = "done",
                name = agentOutcomeStatusText(finalOutcome!!),
                status = "done"
            )
        )
    }

    private fun previewArgs(arguments: Any?): String? {
        if (arguments == null) return null
        return when (arguments) {
            is String -> arguments.take(AgentToolLimits.PROGRESS_STEP_DETAIL_CHARS)
                .let { if (it.length < arguments.length) "$it…" else it }
            is Map<*, *> -> (arguments["preview"] as? String)
                ?: arguments.entries.joinToString(",") { "${it.key}: ${previewScalar(it.value)}" }
                    .take(AgentToolLimits.PROGRESS_STEP_DETAIL_CHARS)
            else -> arguments.toString().take(AgentToolLimits.PROGRESS_STEP_DETAIL_CHARS)
        }
    }

    private fun previewScalar(v: Any?): String = when (v) {
        null -> ""
        is String -> if (v.length > AgentToolLimits.PROGRESS_SCALAR_PREVIEW_CHARS) {
            v.take(AgentToolLimits.PROGRESS_SCALAR_PREVIEW_CHARS) + "…"
        } else {
            v
        }
        else -> v.toString()
    }

    private fun previewResult(result: Map<String, Any>): String? {
        if ((result["success"] as? Boolean) == false) {
            return (result["error"] as? String)?.take(AgentToolLimits.PROGRESS_STEP_DETAIL_CHARS) ?: "执行失败"
        }
        return (result["preview"] as? String)
            ?: if (result.isEmpty()) "" else result.toString().take(AgentToolLimits.PROGRESS_STEP_DETAIL_CHARS)
    }
}
