package com.nekobot.app.data.local.ai

import android.util.Log
import androidx.room.withTransaction
import com.google.gson.Gson
import com.nekobot.app.ServiceContainer
import com.nekobot.app.data.local.LocalImageResult
import com.nekobot.app.data.local.VISION_FAILURE_MARKER
import com.nekobot.app.data.local.WorkspaceGitDiff
import com.nekobot.app.data.local.agentContextWindow
import com.nekobot.app.data.local.listAgentRowsWithBoundary
import com.nekobot.app.data.local.cardMacros
import com.nekobot.app.data.local.isAgentContextSummary
import com.nekobot.app.data.local.isLocalCommandMessage
import com.nekobot.app.data.local.shouldInjectWorldBooks
import com.nekobot.app.data.local.db.LocalAiModelEntity
import com.nekobot.app.data.local.db.LocalCharacterEntity
import com.nekobot.app.data.local.db.LocalMessageEntity
import com.nekobot.app.data.local.db.LocalMessageVariantEntity
import com.nekobot.app.data.local.db.LocalSessionEntity
import com.nekobot.app.data.local.db.LocalWorldBookEntryEntity
import com.nekobot.app.data.local.db.NekobotDatabase
import com.nekobot.app.data.model.ThinkingCard
import com.nekobot.app.data.model.encodeMessageModelUsage
import com.nekobot.app.data.model.ReasoningEffort
import com.nekobot.app.data.remote.RealtimeEvent
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import com.nekobot.app.R

/** 本轮实际交给模型的工具名；执行时再次与会话当前权限取交集。 */
internal const val SESSION_ALLOWED_TOOL_NAMES_CONTEXT_KEY = "_session_allowed_tool_names"
private const val SUBAGENT_RETRY_SOURCE_TASK_CONTEXT_KEY = "_subagent_retry_source_task_id"

/**
 * 本地模式 PipelineCallbacks 实现。
 *
 * 将 AIPipeline 与现有本地基础设施（LocalAiClient / Room / RealtimeEvent Flow）桥接。
 * 流式输出通过 [events] SharedFlow 推送，与旧 LocalRepository.chat() 行为一致。
 *
 * @param db 数据库
 * @param aiClient 本地 AI 客户端
 * @param activeModel 当前激活的 AI 模型
 * @param session 会话实体
 * @param character 角色卡实体（可空）
 * @param worldBookEntries 世界书条目（已加载）
 * @param characterRuntime 角色运行时（可空，启用角色模式时传入）
 * @param characterIdentity 角色身份标识（可空）
 * @param coordinator 故障转移协调器（可空，传入则使用持久化队列；否则回退到内存版 chatOnceWithFailover）
 * @param failoverQueue 故障转移队列：除 activeModel 外可用的备选模型（同 purpose，按 priority 升序）
 * @param hookExecutor Hook 执行引擎（可空，传入则在 before_turn/after_turn/model.after_call 事件触发 hook）
 */
internal class LocalPipelineCallbacks(
    private val db: NekobotDatabase,
    private val aiClient: LocalAiClient,
    private val activeModel: LocalAiModelEntity,
    private val session: LocalSessionEntity,
    private val character: LocalCharacterEntity?,
    private val worldBookEntries: List<LocalWorldBookEntryEntity> = emptyList(),
    private val characterRuntime: CharacterRuntime? = null,
    private val characterIdentity: CharacterIdentity? = null,
    /** 父用户消息 id；agent 模式进度卡片关联用，UI 在用户气泡下方渲染 */
    private val parentMessageId: String? = null,
    /**
     * swipes：本轮回复写到这条已存在的助手消息上（新候选），而不是新建消息。
     * 同时作为历史截断点——上下文只取该消息之前的内容，不删除任何落库数据。
     */
    private val variantTargetMessageId: String? = null,
    /** Production writes variants through the repository so summaries and history copies are invalidated. */
    private val appendVariantThroughRepository: (suspend (String, String, String?, String?, Int?, Int?, Double?) -> Int)? = null,
    /** 助手消息来源标记；后台主动聊天用 proactive_chat，普通聊天为空。 */
    private val assistantSource: String? = null,
    /** 本地知识库检索入口。 */
    private val knowledgeSearcher: ((query: String) -> String)? = null,
    private val onTokenRecorded: ((sessionId: String, messageId: String, model: String, actualModel: String, inputTokens: Int, outputTokens: Int, timestamp: String, purpose: String, estimated: Boolean, durationMs: Double?, ttftMs: Double?, provider: String?, inputPricePerMillion: Double?, outputPricePerMillion: Double?, cachedInputTokens: Int, cacheWriteTokens: Int, cacheReadPricePerMillion: Double?, cacheWritePricePerMillion: Double?) -> Unit)? = null,
    /** 路由决策完成回调：把实际费用、延迟和失败结果回写到解释性日志。 */
    private val onRoutingCompleted: (suspend (model: LocalAiModelEntity, usage: Map<String, Int>, durationMs: Double?, ttftMs: Double?, success: Boolean, failureReason: String?) -> Unit)? = null,
    /** 进度卡片更新回调；本地模式用于持久化到父用户消息 */
    private val onThinkingCardUpdate: ((card: ThinkingCard) -> Unit)? = null,
    /** 当前会话的本地 Agent 工作区。 */
    private val workspaceRoot: java.io.File? = null,
    /** 共享工作区根目录（跨会话），为 null 时工具不支持 shared:// 路径。 */
    private val sharedWorkspaceRoot: java.io.File? = null,
    /** 本地命令授权状态，由 LocalRepository 在同一会话内共享。 */
    private val execAuthorizationManager: LocalExecAuthorizationManager = LocalExecAuthorizationManager(),
    /** 已连接 MCP 服务的工具执行入口。 */
    private val mcpToolExecutor: ((toolName: String, args: Map<String, Any>) -> Map<String, Any>)? = null,
    /** 只读 Skills 存储工具执行入口。 */
    private val skillToolExecutor: ((toolName: String, args: Map<String, Any>) -> Map<String, Any>)? = null,
    /**
     * Skills 目录存储：供 db_create_skill / db_update_skill 把 SKILL.md 与附加文件真正写到磁盘。
     * 为空时数据库工具仍可改元数据，但拒绝写入文件内容。
     */
    private val skillStorage: com.nekobot.app.data.local.LocalSkillStorage? = null,
    /** 会话级原生浏览器工具执行入口。 */
    private val browserToolExecutor: ((args: Map<String, Any>) -> Map<String, Any>)? = null,
    /** 本地数据库操作工具执行入口（角色卡/世界书/Hook/工作流/Skill/AI 模型等 CRUD）。 */
    private val dbToolExecutor: ((toolName: String, args: Map<String, Any>) -> Map<String, Any>)? = null,
    /** 故障转移队列：activeModel 优先 + 同 purpose 其他启用模型，按 priority 升序 */
    private val failoverQueue: List<LocalAiModelEntity> = emptyList(),
    private val strictCharacterQueue: Boolean = false,
    /** 持久化故障转移协调器；非空时 [buildModelCall] 走 coordinator，否则回退到 chatOnceWithFailover */
    private val coordinator: FailoverCoordinator? = null,
    /** Hook 执行引擎；非空时在管线关键节点触发 hook 事件 */
    private val hookExecutor: HookExecutor? = null,
    /** 视觉识别 suspend 函数：传入 imageUrl（http URL 或 data URI）和问题，返回描述文本 */
    private val visionDescriber: (suspend (imageUrl: String, question: String) -> String)? = null,
    /** 当前生成的会话级取消控制器。 */
    private val generationController: LocalGenerationController = LocalGenerationController(),
    /** 当前 Agent 运行记录 id；用于拒绝已被新一轮替换的旧 Job 回写检查点。 */
    private val agentRunId: String? = null,
    /** 当前会话选择的思考强度。 */
    private val reasoningEffort: ReasoningEffort = ReasoningEffort.NONE,
    /**
     * 高风险工具授权请求的桥接 emitter：把 LocalDbToolExecutor.requestAuthorization
     * 内部的 ExecConfirmationRequest 路由到 LocalRepository 的 execConfirmationEvents
     * SharedFlow（由 ChatViewModel 收集弹窗）。为空时降级到 eventChannel。
     */
    private val execConfirmationEmitter: ((com.nekobot.app.data.remote.ExecConfirmationRequest) -> Unit)? = null,
    /**
     * 排队消息“立即发送”提供者：工具循环每轮模型调用前调用，
     * 返回待注入的排队用户消息文本（取出即消费）。非空时由 [LocalRepository] 负责持久化。
     */
    private val pendingUserMessageProvider: (() -> List<String>)? = null,
    /**
     * ask_user_question 等待管理器：非空时 AI 可调用提问工具挂起等待用户回答。
     * 由 LocalRepository 传入以跨轮共享 pending 状态。
     */
    private val askUserQuestionManager: LocalAskUserQuestionManager? = null,
    /**
     * 提问请求桥接 emitter：把 ask_user_question 的请求路由到 LocalRepository 的
     * askUserQuestionEvents SharedFlow（由 ChatViewModel 收集弹窗）。
     * 为空时降级到 eventChannel。
     */
    private val askUserQuestionEmitter: ((AskUserQuestionRequest) -> Unit)? = null,
    /**
     * 第三方插件安装确认管理器：非空时 Agent 的 plugin_use install_zip 会挂起，
     * 等待用户在第三方插件同意弹窗中勾选协议与权限（YOLO 不可跳过）。
     */
    private val pluginInstallConfirmationManager: LocalPluginInstallConfirmationManager? = null,
    /**
     * 安装确认请求桥接 emitter：把请求路由到 LocalRepository 的
     * pluginInstallConfirmationEvents SharedFlow（由 ChatViewModel 收集弹窗）。
     * 为空时降级到 eventChannel。
     */
    private val pluginInstallConfirmationEmitter: ((PluginInstallConfirmationRequest) -> Unit)? = null,
    /**
     * 子代理复用的 MCP 工具定义清单（与主会话一致）。为空时子代理只获得本地/Skill/数据库工具。
     */
    private val mcpToolDefinitions: List<Map<String, Any>> = emptyList(),
    /**
     * M5：按当前会话工具集与已连接 MCP 现场重算工具清单，供按需发现刷新候选。
     * 为空时退回到本轮开始时的静态清单。
     */
    private val liveToolDefinitionsProvider: (() -> List<Map<String, Any>>)? = null,
    /**
     * M5：执行前再次确认工具当前仍可用（例如 MCP 已断开或被移除）。
     * 会话工具集开关由 [isSessionToolEnabled] 单独检查。
     */
    private val toolAvailability: ((String) -> Boolean)? = null,
    /** Optional database-backed retrieval, only available in an opted-in inherited Agent session. */
    private val recallReader: AgentRecallReader? = null,
    /** Execution gate must agree with the visible per-session tool set, including queued calls. */
    private val isSessionToolEnabled: ((String) -> Boolean)? = null,
    /**
     * 会话工具集过滤器：子代理工具清单必须与父会话一样受“Agent 工具集”勾选约束，
     * 否则用户在父会话里关掉的工具会经由子代理重新变得可用。为空时不额外过滤。
     */
    private val sessionToolFilter: ((List<Map<String, Any>>) -> List<Map<String, Any>>)? = null,
    /**
     * 后台事件转发器：父运行的 eventChannel 关闭（主 Agent 已给出最终回复或被停止）后，
     * 后台子代理的进度卡片经此继续送达 UI（LocalRepository → agentWakeEvents → ChatViewModel）。
     * 为空时父运行结束后卡片更新静默丢弃（进度仍记录在 SubagentTaskStore）。
     */
    private val backgroundEventForwarder: ((RealtimeEvent) -> Unit)? = null,
    /**
     * 子代理进度卡片持久化回调：按卡片 id 合并写进委派轮的用户消息，
     * 退出会话重进后卡片仍在。为空时卡片只做实时展示，不落库。
     */
    private val onSubagentThinkingCard: ((card: com.nekobot.app.data.model.ThinkingCard) -> Unit)? = null,
    private val summarizeCompanionMemory: (suspend (String, Int) -> Boolean)? = null,
    private val companionStatePrompt: (suspend () -> Pair<String, String>)? = null,
    private val onCompanionTurnCompleted: (() -> Unit)? = null,
    /** 当前主任务恢复代次；旧代次回调不得更新或删除新代次数据。 */
    private val agentRunGeneration: Int = 1,
    private val backgroundTaskScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) : PipelineCallbacks() {

    companion object {
        private const val TAG = "LocalPipelineCB"

        /** 单个文本附件最多读取的字符数，其余截断。 */
        private const val MAX_TEXT_ATTACHMENT_CHARS = 100_000
    }

    private val gson = Gson()
    private val subagentVerificationEnvironment by lazy {
        WorkspaceTaskVerificationEnvironment(workspaceRoot, sharedWorkspaceRoot)
    }
    private val sessionDao = db.sessionDao()
    private val messageDao = db.messageDao()
    private val messageVariantDao = db.messageVariantDao()
    private val agentRunDao = db.agentRunDao()
    private val agentToolMessageDao = db.agentToolMessageDao()
    private val agentHistoryDao = db.agentRunHistoryDao()
    private val agentEvidenceStore: AgentEvidenceStore? by lazy {
        val context = com.nekobot.app.ServiceContainer.appContext ?: return@lazy null
        AgentEvidenceStore(
            rootDir = java.io.File(context.filesDir, "agent-evidence"),
            profileId = db.dbName,
            index = RoomAgentEvidenceIndex(db)
        )
    }
    private val agentEventLog by lazy {
        AgentEventLog(append = { event -> agentHistoryDao.appendEvent(event) })
    }

    private fun callbacksRunBudgetLedger(): AgentRunBudgetLedger? = runBudgetLedger

    /** 主任务结束不等于根任务结束：仍有活动后台子任务时继续保留证据。 */
    private fun expireEvidenceWhenRootIdle(runId: String) {
        val root = agentHistoryDao.root(runId) ?: return
        val reason = agentLoopExitReasonFromStored(root.exitReason) ?: return
        val outcome = resolveAgentLoopOutcome(reason, cancelledResumable = true)
        if (outcome.resumable || outcome.waitingForUser) return
        val hasActiveChild = SubagentTaskStore.listForSession(session.id)
            .any { it.parentRunId == runId && it.isActive }
        if (!hasActiveChild) agentEvidenceStore?.expireRoot(runId)
    }

    private fun resolveAgentRunExitReason(ctx: PipelineContext): AgentLoopExitReason {
        agentLoopExitReasonFromStored(ctx.metadata[AGENT_METADATA_EXIT_REASON] as? String)?.let { return it }
        return when {
            ctx.metadata["agent_waiting_confirmation"] == true -> AgentLoopExitReason.WAITING_USER
            ctx.error != null -> AgentLoopExitReason.ERROR
            ctx.stoppedPrematurely -> AgentLoopExitReason.CANCELLED
            else -> AgentLoopExitReason.FINAL_RESPONSE
        }
    }

    /** 事件以持久根任务为准：主回复结束后后台子任务仍可继续写同一根任务的事件。 */
    private fun isCurrentRootGeneration(): Boolean {
        val runId = agentRunId ?: return false
        val root = agentHistoryDao.root(runId) ?: return false
        return root.sessionId == session.id && root.generation == agentRunGeneration
    }

    /** 当前回调是否仍属于该运行的最新代次；旧代次不能更新进度、事件或结果。 */
    private fun isCurrentAgentRunGeneration(): Boolean {
        val runId = agentRunId ?: return false
        val currentRun = kotlinx.coroutines.runBlocking { agentRunDao.getBySession(session.id) }
        if (currentRun?.runId != runId) return false
        val root = agentHistoryDao.root(runId) ?: return true // 旧任务没有根记录，沿用兼容路径
        return root.generation == agentRunGeneration
    }

    private fun toolCallName(call: Map<*, *>): String? {
        val function = call["function"] as? Map<*, *>
        return ((function?.get("name") ?: call["name"]) as? String)?.takeIf(String::isNotBlank)
    }

    private fun appendAgentEvent(
        type: String,
        taskId: String? = null,
        operationId: String? = null,
        summary: String,
        evidenceRefs: List<String> = emptyList()
    ): Boolean {
        val runId = agentRunId ?: return false
        if (!isCurrentRootGeneration()) return false
        return agentEventLog.append(
            rootRunId = runId,
            sessionId = session.id,
            taskId = taskId,
            generation = agentRunGeneration,
            type = type,
            operationId = operationId,
            summary = summary,
            evidenceRefs = evidenceRefs
        )
    }

    /**
     * 子代理操作回执控制器：根任务仍是当前运行的根任务，执行代次取子任务自身的代次。
     * 根任务不存在（旧恢复路径）时不记回执，保留原有恢复语义。
     */
    private fun subagentOperationController(taskId: String, generation: Int): AgentOperationController? {
        // 子代理恢复沿用创建时的根任务：旧代次的未决写操作仍在同一个根下，才能被分派层拦截。
        val storedParentRunId = SubagentTaskStore.get(taskId)?.parentRunId?.takeIf(String::isNotBlank)
        val runId = storedParentRunId?.takeIf { agentHistoryDao.root(it) != null }
            ?: agentRunId?.takeIf { agentHistoryDao.root(it) != null }
            ?: return null
        return AgentOperationController(
            scope = AgentOperationScope(
                sessionId = session.id,
                rootRunId = runId,
                taskId = taskId,
                generation = generation
            ),
            journal = RoomAgentOperationJournal(db)
        )
    }

    private fun subagentOperationController(taskId: String): AgentOperationController? {
        val task = SubagentTaskStore.get(taskId) ?: return null
        return subagentOperationController(taskId, task.executionGeneration)
    }

    /** 工具结果的大正文写入证据文件；截图/原始网页和含图片的结果默认不长期留存。 */
    private fun storeAgentToolEvidence(message: Map<String, Any>): String? {
        val runId = agentRunId ?: return null
        val content = message["content"] as? String ?: return null
        val toolName = (message["name"] as? String).orEmpty()
        // 截图、图片识别和原始网页默认不长期留存为证据正文。
        if (toolName == "agent_evidence_read" || toolName == "android_screenshot" || toolName == "read_image" || toolName.startsWith("browser_")) {
            return null
        }
        if (content.toByteArray(Charsets.UTF_8).size < AGENT_EVIDENCE_MIN_STORE_BYTES) return null
        if (content.contains("data:image/") || content.contains("\"_image_urls\"")) return null
        val store = agentEvidenceStore ?: return null
        runCatching { store.cleanupExpired() }
        val operationId = (message["tool_call_id"] as? String)?.takeIf(String::isNotBlank) ?: return null
        val result = store.write(
            rootRunId = runId,
            sessionId = session.id,
            taskId = runId,
            operationId = operationId,
            rawContent = content,
            sourceVersion = "tool-result:$toolName"
        )
        return (result as? AgentEvidenceWriteResult.Stored)?.record?.evidenceId
    }
    private val pendingGeneratedImages = mutableListOf<Pair<String, List<LocalImageResult>>>()
    /** 各 git 仓库本轮开始时的 HEAD（"" 表示尚无提交）；进度卡变更区域固定以此为基线。 */
    private val gitBaselines = java.util.concurrent.ConcurrentHashMap<String, String>()
    private var companionScopeId: String? = null
    private var companionRevision: Long? = null
    private var fusedMemoryRefs = FusedMemoryReferences()
    private var legacyCompanionQuestion: String? = null
    private var fusedHistory: List<LocalMessageEntity> = emptyList()
    private val recallGuards = java.util.concurrent.ConcurrentHashMap<String, CompanionRecallBudget>()
    private val diagnosticAttempt = java.util.UUID.randomUUID().toString()
    private val diagnosticTrace by lazy {
        com.nekobot.app.data.local.diagnostics.ProblemDiagnostics.trace(
            "$diagnosticAttempt:${parentMessageId.orEmpty()}", db.dbName, session.id, parentMessageId.orEmpty())
    }
    private fun tracePreparation(ctx: PipelineContext, messages: List<Map<String, Any>>, extra: Map<String, Any?>) {
        diagnosticTrace.record("pipeline_prepared", mapOf(
            "session_mode" to session.sessionMode, "companion_mode" to session.companionMode,
            "character_thinking_enabled" to ctx.usesCharacterThinking(), "reasoning_effort" to reasoningEffort.name,
            "character_thinking_settings" to getCharacterThinkingSettings(ctx),
            "show_reasoning" to com.nekobot.app.ServiceContainer.prefs.companionShowReasoning(db.dbName, session.id),
            // 2026-10-22 起「显示内心独白」开关已取消：这一项固定为 true，仅作诊断留痕，不代表还有开关。
            "show_inner_monologue" to true,
            "prompt_stack" to ctx.promptStack.getItems(), "messages" to messages, "parameters" to extra,
            "body_only_thinking" to session.companionMode
        ), modelQueueFor(ctx).map { it.apiKey })
    }
    private fun diagnostic(kind: String, values: Map<String, Any?>, turn: String? = parentMessageId) {
        com.nekobot.app.data.local.diagnostics.ProblemDiagnostics.record("$diagnosticAttempt:${turn.orEmpty()}", db.dbName,
            session.id, turn.orEmpty(), "reply", kind, values)
    }

    private fun recallGuard(ownerTaskId: String? = null): CompanionRecallBudget? {
        if (!session.usesFusedCompanionMemory()) return null
        // 恢复旧子任务时继续归入原始玩家消息，不能借当前新消息刷新旧任务额度。
        val turn = ownerTaskId?.let { SubagentTaskStore.get(it)?.parentMessageId } ?: parentMessageId
        require(!turn.isNullOrBlank()) { "回查缺少本轮玩家消息，请重新打开会话" }
        return recallGuards.getOrPut(turn) {
            val prefs = com.nekobot.app.ServiceContainer.prefs
            CompanionRecallBudget(
                settings = { prefs.companionRecallSettings(db.dbName, session.id) },
                load = { prefs.companionRecallUsage(db.dbName, session.id, turn) },
                save = { prefs.saveCompanionRecallUsage(db.dbName, session.id, turn, it) },
                diagnostic = { kind, values -> diagnostic(kind, values, turn) })
        }
    }


    override suspend fun finalizeContext(ctx: PipelineContext, messages: List<Map<String, Any>>,
        tools: List<Map<String, Any>>, dynamic: String): List<Map<String, Any>> {
        if (!session.usesFusedCompanionMemory()) return messages
        val relationshipContext = companionStatePrompt?.invoke() ?: ("" to "relationship-v2:off")
        fusedMemoryRefs = FusedMemoryReferences(listOf(requireNotNull(messageDao.getById(requireNotNull(parentMessageId)))))
        val builder = FusedCompanionContext(db)
        val result = builder.build(session, requireNotNull(parentMessageId), fusedHistory,
            messages.filter { it["role"] == "system" }.joinToString("\n\n") { it["content"].toString() } + "\n" + FusedReplyMemoryMapping.RULE,
            tools, messages.last { it["role"] == "user" }, listOf(dynamic, relationshipContext.first).filter(String::isNotBlank).joinToString("\n"),
            activeModel.maxContextLength ?: 32_000, activeModel.maxTokens ?: 4_000, stateKey = relationshipContext.second,
            thinkingPrompt = ctx.promptStack.get(CHARACTER_THINKING_STYLE_KEY)?.takeIf { it.enabled }?.content,
            refs = fusedMemoryRefs, summarize = { limit ->
                if (generationController.isStopped) throw kotlinx.coroutines.CancellationException("用户停止总结记忆")
                FusedCompanionSummary.waiting(notice = { running ->
                    emitEvent(RealtimeEvent.ContextCompressionStatus(session.id, running,
                        anchorContent = ctx.chatRequest.content, memorySummarizing = true))
                }) { summarizeCompanionMemory?.invoke(requireNotNull(parentMessageId), limit) ?: false }
            })
        CompanionMemoryStore(db).ensureScope(session).let { companionScopeId = it.id; companionRevision = it.revision }
        if (generationController.isStopped) throw kotlinx.coroutines.CancellationException("用户停止本轮回复")
        runCatching { db.companionMemoryDao().diagnosticContext(db.dbName, session.id, requireNotNull(parentMessageId))?.let { material ->
            diagnostic("recall_context", mapOf("context_ref" to com.nekobot.app.data.local.diagnostics.diagnosticRef(material.content),
                "question_ref" to db.messageDao().getById(requireNotNull(parentMessageId))?.content?.let {
                    com.nekobot.app.data.local.diagnostics.diagnosticRef(it) }))
        } }
        ctx.metadata["companion_retrieval"] = builder.lastRetrieval
        return attachDurableAgentToolHistory(result, loadDurableAgentToolHistory(true))
    }

    private fun requireCurrentCompanionMaterial() {
        if (!session.usesCompanionMemory()) return
        kotlinx.coroutines.runBlocking {
            require(db.isOpen) { "资料库已关闭，不能发送旧上下文" }
            val current = sessionDao.getById(session.id)
            require(current?.usesCompanionMemory() == true && current.characterId == session.characterId)
            require(companionScopeId != null && db.companionMemoryDao().scope(companionScopeId!!)?.revision == companionRevision) {
                "历史来源或独立记忆已变化，请重新发送以读取最新内容"
            }
        }
    }

    private fun currentCompanionMessages(messages: List<Map<String, Any>>): List<Map<String, Any>> {
        if (!session.usesFusedCompanionMemory()) return messages
        val validIds = kotlinx.coroutines.runBlocking {
            val store = CompanionMemoryStore(db)
            val scope = store.ensureScope(session)
            store.validatedMemories(scope, CompanionReferences.current(db.companionMemoryDao().memories(scope.id)))
                .map { it.id }.toSet()
        }
        requireCurrentCompanionMaterial()
        return CompanionReferences.filterToolResults(FusedReplyMemoryMapping.retireAuxiliary(messages, validIds, fusedMemoryRefs), validIds)
    }

    // ---- Subagent 支持 ----
    // 子代理复用本会话的故障转移模型队列与本地工具执行器。
    // 嵌套深度按任务树（SubagentTaskStore.parentTaskId/depth）计算，不再用实例计数器：
    // 后台子代理在独立协程中运行，实例计数器对后台链不可见，深度上限会被绕过。
    private val localToolExecutorDelegate = lazy {
        LocalAgentToolExecutor(
            sessionId = session.id,
            workspaceRoot = workspaceRoot,
            authorizationManager = execAuthorizationManager,
            // 对话模型支持视觉时，android_screenshot/android_step 截图直接以
            // data URI 注入工具结果（_image_urls），模型可直接看截图。
            supportsVision = activeModel.purpose.equals("chat", ignoreCase = true) && activeModel.supportsVision,
            onConfirmationRequired = { request ->
                // 子代理复用工具时的授权请求没有 SharedFlow emitter，仍需登记等待中心，
                // 否则应用在后台/用户不在会话内时不会有通知提醒。
                AgentAttentionCenter.registerExecAuthorization(request)
                emitEvent(RealtimeEvent.ExecConfirmationRequired(request))
            },
            thinkingHistoryProvider = { limit ->
                kotlinx.coroutines.runBlocking {
                    messageDao.listBySession(session.id)
                        .asReversed()
                        .mapNotNull { message ->
                            val cardsJson = message.thinkingCards?.takeIf { it.isNotBlank() }
                                ?: return@mapNotNull null
                            @Suppress("UNCHECKED_CAST")
                            val cards = runCatching {
                                gson.fromJson(cardsJson, List::class.java) as List<Map<String, Any>>
                            }.getOrDefault(emptyList())
                            mapOf(
                                "message_id" to message.id,
                                "timestamp" to message.timestamp,
                                "cards" to cards
                            )
                        }
                        .take(limit)
                }
            },
            visionDescriber = { url, question ->
                kotlinx.coroutines.runBlocking {
                    visionDescriber?.invoke(url, question)
                        ?: VISION_FAILURE_MARKER + "视觉识别运行时不可用"
                }
            },
            generatedImagesSink = { prompt, images ->
                synchronized(pendingGeneratedImages) {
                    pendingGeneratedImages += prompt to images
                }
            },
            generationController = generationController,
            sharedWorkspaceRoot = sharedWorkspaceRoot,
            globalAgentMemoryStore = if (session.usesCompanionMemory() || com.nekobot.app.data.local.TemporarySession.isTemporary(session.id)) null else runCatching { ServiceContainer.globalAgentMemory }.getOrNull(),
            isolateCompanionMemory = session.companionMode,
            permissionScopeProvider = { runToolPermissions?.currentScope() },
            recallReader = recallReader,
            askUserQuestionManager = askUserQuestionManager,
            onAskUserQuestionRequired = { request ->
                // 与命令授权一致：优先走 LocalRepository SharedFlow（ChatViewModel 始终收集），
                // 避免依赖 eventChannel 的收集时序导致挂起无人解除。
                askUserQuestionEmitter?.invoke(request)
                    ?: run {
                        AgentAttentionCenter.registerQuestion(request)
                        emitEvent(RealtimeEvent.AskUserQuestionRequired(request))
                    }
            },
            pluginInstallConfirmationManager = pluginInstallConfirmationManager,
            onPluginInstallConfirmationRequired = { request ->
                // 第三方插件安装确认：优先走 SharedFlow，确保用户始终能看到同意弹窗，
                // 且此路径不经过 YOLO 判断——安装第三方代码必须逐次显式确认。
                pluginInstallConfirmationEmitter?.invoke(request)
                    ?: run {
                        AgentAttentionCenter.registerPluginInstall(request)
                        emitEvent(RealtimeEvent.PluginInstallConfirmationRequired(request))
                    }
            },
            onTodosUpdated = { todos ->
                // 任务列表持久化到会话实体，并推送事件刷新输入框上方可视化面板
                kotlinx.coroutines.runBlocking {
                    runCatching {
                        sessionDao.updateAgentTodos(
                            session.id,
                            com.nekobot.app.data.model.AgentTodo.encodeList(todos)
                        )
                    }.onFailure { error ->
                        com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_pcb_task_list_persist_failed, error.message)
                    }
                }
                emitEvent(
                    RealtimeEvent.AgentTodosUpdated(session.id, todos)
                )
            },
            todosProvider = {
                // 每次都从数据库读最新值：工具循环内 todo_write 会即时落库，
                // 用构造时的 session 实体快照会读到过期任务列表。
                kotlinx.coroutines.runBlocking {
                    runCatching {
                        sessionDao.getById(session.id)?.agentTodos
                            ?.let { com.nekobot.app.data.model.AgentTodo.fromJsonList(it) }
                            .orEmpty()
                    }.getOrDefault(emptyList())
                }
            }
        )
    }

    private val localToolExecutor by localToolExecutorDelegate

    /** 本地数据库 CRUD 工具执行器（角色卡/世界书/Hook/工作流/Skill/AI 模型等）。 */
    private val localDbToolExecutor by lazy {
        LocalDbToolExecutor(
            db = db,
            sessionId = session.id,
            authorizationManager = execAuthorizationManager,
            onConfirmationRequired = { request ->
                // 修复"删除角色卡卡住"：原实现 emit 到 LocalPipelineCallbacks.eventChannel
                // 但 eventChannel 没人 collect，requestAuthorization 的 runBlocking 永远等待。
                // 改为路由到 LocalRepository 的 execConfirmationEvents SharedFlow，
                // 由 ChatViewModel.connectLocalHookEvents 统一收集弹窗。
                execConfirmationEmitter?.invoke(request)
                    ?: run {
                        AgentAttentionCenter.registerExecAuthorization(request)
                        emitEvent(RealtimeEvent.ExecConfirmationRequired(request))
                    }
            },
            generationController = generationController,
            skillStorage = skillStorage
        )
    }

    /**
     * 流式事件通道（UI 层收集）。正文/思考分片已在生产端合并，使用有限缓冲避免 UI
     * 短暂变慢时无限堆积事件与字符串对象。
     */
    val eventChannel: Channel<RealtimeEvent> = Channel(Channel.BUFFERED)

    /** 优先无阻塞发送；极少数缓冲已满的情况等待消费者，保证正文与结束事件不丢失。 */
    private fun emitEvent(event: RealtimeEvent) {
        if (eventChannel.trySend(event).isSuccess) return
        runCatching {
            kotlinx.coroutines.runBlocking { eventChannel.send(event) }
        }
    }

    /**
     * 子代理进度卡片事件出口：父运行仍在收集时走 eventChannel（原链路）；
     * 父运行已结束（通道关闭）后经 [backgroundEventForwarder] 继续送达 UI——
     * 后台子代理不随主 Agent 的回复/停止而停止，卡片必须持续更新直到任务终态。
     */
    private fun emitSubagentCardEvent(event: RealtimeEvent) {
        if (!eventChannel.isClosedForSend && eventChannel.trySend(event).isSuccess) return
        backgroundEventForwarder?.invoke(event)
    }

    // HookExecutor 事件由 ChatViewModel 直接收集（connectLocalHookEvents），
    // 不再通过 eventChannel 转发——避免 coroutineScope 等待无限 collect 导致死锁。

    /** 流式消息 ID */
    private var streamMessageId: String = ""

    /**
     * swipes：把本轮回复写成 [messageId] 的新候选，并把消息本体切换为该候选。
     *
     * 与 LocalRepository.appendMessageVariant 同语义；这里直接用 db 的 DAO，
     * 避免让回调层反向依赖 LocalRepository（那会形成构造期循环依赖）。
     *
     * @return 候选总数
     */
    private suspend fun appendAssistantVariant(
        messageId: String,
        content: String,
        reasoningContent: String?,
        model: String?,
        inputTokens: Int?,
        outputTokens: Int?,
        durationMs: Double?
    ): Int {
        val entity = messageDao.getById(messageId) ?: return 0
        if (content.isBlank()) return 0
        val existing = messageVariantDao.countByMessage(messageId)
        if (existing == 0 && entity.content.isNotBlank()) {
            // 候选基线：把即将被覆盖的旧回复保存为候选 0
            messageVariantDao.upsert(
                LocalMessageVariantEntity(
                    id = java.util.UUID.randomUUID().toString(),
                    messageId = messageId,
                    sessionId = entity.sessionId,
                    variantIndex = 0,
                    content = entity.content,
                    reasoningContent = entity.reasoningContent,
                    model = entity.model,
                    inputTokens = entity.inputTokens,
                    outputTokens = entity.outputTokens,
                    durationMs = entity.durationMs,
                    createdAt = entity.createdAt
                )
            )
        }
        val nextIndex = messageVariantDao.maxIndex(messageId) + 1
        val now = com.nekobot.app.data.local.LocalRepository.nowIsoStatic()
        messageVariantDao.upsert(
            LocalMessageVariantEntity(
                id = java.util.UUID.randomUUID().toString(),
                messageId = messageId,
                sessionId = entity.sessionId,
                variantIndex = nextIndex,
                content = content,
                reasoningContent = reasoningContent?.takeIf(String::isNotBlank),
                model = model,
                inputTokens = inputTokens,
                outputTokens = outputTokens,
                durationMs = durationMs,
                createdAt = now
            )
        )
        val total = nextIndex + 1
        messageDao.updateVariantSelection(
            id = messageId,
            content = content,
            reasoningContent = reasoningContent?.takeIf(String::isNotBlank),
            model = model ?: entity.model,
            inputTokens = inputTokens,
            outputTokens = outputTokens,
            durationMs = durationMs,
            variantIndex = nextIndex,
            variantCount = total
        )
        // 候选切换后先占住当前场景，等自动场景评估完成后由 scenes.record 覆盖为
        // 新回复对应的结果；否则评估完成前顶部场景栏会短暂显示空白。
        val inheritedFrames = com.nekobot.app.data.local.SceneCodec.inheritFrame(
            entity.sceneFrames,
            entity.variantIndex,
            nextIndex
        )
        if (inheritedFrames != null && inheritedFrames != entity.sceneFrames) {
            sessionDao.setSceneFrames(messageId, inheritedFrames)
        }
        return total
    }
    private var activeAgentProgressReporter: LocalAgentProgressReporter? = null
    private val customReasoning by lazy {
        com.nekobot.app.ServiceContainer.prefs.customReasoningFor(db.dbName, session.id, session.companionMode, session.sessionMode)
    }

    private fun createStreamEventCoalescer(ctx: PipelineContext): LocalStreamEventCoalescer {
        var requestStarted = false
        return LocalStreamEventCoalescer(
            onEvent = { event ->
                when (event) {
                    is RealtimeEvent.ReasoningChunk -> {
                        if (reasoningEffort != ReasoningEffort.NONE) {
                            if (session.sessionMode.equals("agent", ignoreCase = true)) {
                                ctx.metadata["agent_reasoning_streamed"] = true
                            }
                            onReasoningChunk(ctx, event.chunk, streamMessageId)
                        }
                    }
                    is RealtimeEvent.StreamStart -> {
                        if (CompanionStreamTurnGate.shouldEmitStart(session.companionMode, ctx.metadata, retry = requestStarted)) {
                            emitEvent(event)
                        }
                        requestStarted = true
                    }
                    else -> emitEvent(event)
                }
            }
        )
    }

    // ---- 会话 / 消息 I/O ----

    override fun getSystemPrompt(ctx: PipelineContext): String {
        // 不再使用旧 LocalPromptBuilder，由 PromptStack 合成
        return ""
    }

    override fun searchKnowledge(ctx: PipelineContext, query: String): String {
        // 关闭「知识库自动检索」后本轮完全跳过 RAG，避免无关对话被知识库内容污染；
        // 手动检索（知识库页面）与随后的 searchPrompt 调用不受此开关影响。
        if (!com.nekobot.app.ServiceContainer.prefs.ragAutoSearchEnabled) return ""
        return knowledgeSearcher?.invoke(query).orEmpty()
    }

    /** Load the safe history window, quote persisted summaries, and append the current request once. */
    override fun loadMessages(ctx: PipelineContext): List<Map<String, Any>> {
        val macros = session.cardMacros(character?.name ?: session.characterName)
        ctx.cardMacros = macros
        macros?.values?.get("user")?.let { ctx.metadata["user_name"] = it }
        val isAgentSession = session.sessionMode.equals("agent", ignoreCase = true)
        val independent = session.usesCompanionMemory()
        if (independent) ctx.metadata[META_COMPANION_MEMORY] = true
        if (session.companionMode) ctx.metadata[META_FUSED_COMPANION] = true
        val history = kotlinx.coroutines.runBlocking {
            if (independent) {
                val current = sessionDao.getById(session.id)
                require(current?.usesCompanionMemory() == true && current.characterId == session.characterId) {
                    "会话模式或角色已变化，请重新发送"
                }
                val store = CompanionMemoryStore(db)
                store.ensureScope(current, parentMessageId)
                if (companionScopeId == null) store.forgetRequested(current, ctx.chatRequest.content)
                val scope = store.ensureScope(current)
                if (companionScopeId == null) {
                    companionScopeId = scope.id
                    companionRevision = scope.revision
                } else requireCurrentCompanionMaterial()
                // Summaries remain in the database, but are not this mode's context or boundary.
                store.permittedHistory(current, (if (session.companionMode) messageDao.listBySession(session.id)
                    else messageDao.listRecentRows(session.id, 1024).asReversed().map { it.message })
                    .filter { it.role in setOf("user", "assistant") })
            } else if (isAgentSession) messageDao.listAgentRowsWithBoundary(
                session.id,
                strictBoundary = session.longConversationEnabled
            )
            else messageDao.listBySession(session.id)
        }.let { messages ->
            // swipes：重新生成只截到目标消息之前，被替换的旧回复与其后的历史都保留在库里。
            variantTargetMessageId?.let { targetId ->
                val targetIndex = messages.indexOfFirst { it.id == targetId }
                if (targetIndex >= 0) messages.take(targetIndex)
                else error("重新生成目标不在当前安全上下文窗口中")
            } ?: messages
        }.let { messages ->
            if (isAgentSession && !independent) messages.agentContextWindow() else messages
        }.filter { message ->
            !message.role.equals("system", ignoreCase = true) ||
                (isAgentSession && message.isAgentContextSummary())
        }
            .filterNot { it.isLocalCommandMessage() }
            // 当前用户消息由下面统一追加。按 id 排除而不是 dropLast(1)，否则群聊第二名
            // 角色执行时，最后一条已经是前一名角色回复，会被错误删掉并重复注入用户消息。
            .filterNot { it.id == parentMessageId }

        val budget = if (independent) ((activeModel.maxContextLength ?: 32_000) / 4).coerceIn(800, 8_000) else 0
        val selectedHistory = if (session.usesFusedCompanionMemory()) {
            fusedHistory = history
            ctx.promptStack.add("companion.rules", CompanionPromptLanguage.recallRules,
                priority = PromptStack.Priority.BEHAVIOR, scope = "session")
            val stickerNames = kotlinx.coroutines.runBlocking { db.stickerDao().listAll().map { it.name } }
            ctx.promptStack.add("companion.stickers", CompanionPromptLanguage.stickers(stickerNames),
                priority = PromptStack.Priority.BEHAVIOR, scope = "session")
            val consolidation = consolidationSettingsFor(db.dbName, session.id)
            val modelRoom = ((activeModel.maxContextLength ?: 32_000) - (activeModel.maxTokens ?: 4_000)).coerceAtLeast(512)
            FusedCompanionPolicy.recent(history, FusedCompanionPolicy.chatRecentBudget(modelRoom, consolidation))
                .map { it.copy(toolCallHistory = null, reasoningContent = null) }
        } else if (independent) {
            val units = CompanionMemoryPolicy.batches(history, 1)
            var tokens = 0
            val selected = mutableListOf<LocalMessageEntity>()
            for (unit in units.asReversed()) {
                val size = unit.sumOf { estimateLocalTextTokens(it.content) + 16 }
                if (tokens + size > budget) break
                selected.addAll(0, unit.map { it.copy(toolCallHistory = null, reasoningContent = null) })
                tokens += size
            }
            kotlinx.coroutines.runBlocking {
                val recall = CompanionMemoryStore(db).recall(session, ctx.chatRequest.content, selected,
                    minOf(CompanionMemoryPolicy.RECALL_CHARS, budget), setOfNotNull(parentMessageId))
                ctx.promptStack.add("companion.recall", recall, priority = PromptStack.Priority.CHARACTER_MEMORIES, scope = "turn")
                ctx.promptStack.add("companion.reconciliation", CompanionMemoryStore.RECONCILIATION_RULES,
                    priority = PromptStack.Priority.BEHAVIOR, scope = "turn")
                legacyCompanionQuestion = CompanionMemoryStore(db).legacyQuestionForReply(session)
            }
            selected
        } else history
        val restoredHistory = if (isAgentSession && !independent) {
            addLegacyAgentContextFallback(history)
        } else {
            selectedHistory
        }
        // A retained, already completed dialogue turn supplies its visible answer, not the
        // potentially hundreds of intermediate tool messages folded into that answer row.
        // The original database row remains untouched for the chat UI and history lookup.
        val retainedEnd = if (isAgentSession && session.longConversationEnabled) {
            restoredHistory.indexOfFirst { it.id == session.longConversationTailUntilId }
        } else -1
        val contextHistory = if (retainedEnd >= 0) {
            restoredHistory.mapIndexed { index, row ->
                if (index <= retainedEnd && !row.isAgentContextSummary()) {
                    row.copy(toolCallHistory = null, reasoningContent = null)
                } else row
            }
        } else restoredHistory

        // 进行中/已中断的一轮：工具消息逐条落库在独立表里，恢复时按行重建完整轨迹。
        // 这些行只在"本轮未正常结束"时存在（正常结束会清空），因此这里读到即代表需要续跑。
        val durableToolHistory = loadDurableAgentToolHistory(isAgentSession)

        // 无角色会话沿用旧提示词组装；Agent 只保留会话提示词，不得继承公共世界书。
        if (character == null) {
            requireCurrentCompanionMaterial()
            return attachDurableAgentToolHistory(
                LocalPromptBuilder.build(
                    session = session,
                    character = null,
                    history = contextHistory,
                    userInput = ctx.chatRequest.content,
                    worldBookEntries = worldBookEntries.takeIf {
                        shouldInjectWorldBooks(session.sessionMode, session.inheritCharacter)
                    }.orEmpty()
                ),
                durableToolHistory
            )
        }

        val messages = mutableListOf<Map<String, Any>>()

        // 历史消息
        for (msg in contextHistory) {
            val historyContent = when {
                isAgentSession && msg.isAgentContextSummary() -> formatAgentContextSummary(msg.content, session.id)
                isAgentSession -> formatAgentHistoryMessageContent(msg)
                session.sessionMode.equals("group", ignoreCase = true) ->
                    LocalGroupChat.annotateHistoryContent(msg.role, msg.content, msg.sender)
                else -> msg.content
            }
            messages.add(buildMap {
                put("role", msg.role)
                put("content", if (msg.role == "assistant" && macros != null) macros.render(historyContent) else historyContent)
                if (msg.role.equals("assistant", ignoreCase = true)) {
                    decodeToolCallHistory(msg.toolCallHistory)
                        .takeIf { it.isNotEmpty() }
                        ?.let { toolHistory ->
                            put("tool_call_history", toolHistory)
                            put("can_continue", true)
                        }
                }
            })
        }

        requireCurrentCompanionMaterial()
        // 当前用户消息
        messages.add(mapOf("role" to "user", "content" to ctx.chatRequest.content))

        return attachDurableAgentToolHistory(messages, durableToolHistory)
    }

    /** 读取本轮逐条落库的工具轨迹；非 Agent 会话或没有未完成轮次时返回空。 */
    private fun loadDurableAgentToolHistory(isAgentSession: Boolean): List<Map<String, Any>> {
        if (!isAgentSession) return emptyList()
        return kotlinx.coroutines.runBlocking {
            val current = agentRunDao.getBySession(session.id)
            val runId = agentRunId ?: current?.runId
                ?: agentToolMessageDao.latestLegacyRunId(session.id) ?: return@runBlocking emptyList()
            val generation = if (agentRunId == null) current?.recoveryGeneration ?: 1 else agentRunGeneration
            db.recoveredToolHistory(session.id, runId, generation)
        }
    }

    /**
     * 把逐条落库的工具轨迹挂到最近一条助手消息上。
     *
     * 落库轨迹比消息里折叠的 tool_call_history 更完整（后者有体积上限），且是中断恢复的唯一
     * 完整来源；是否真正用于"继续"仍由 [restoreContinueMessages] 按用户输入判断，
     * 其他输入则按时间顺序展开为普通历史。
     */
    private fun attachDurableAgentToolHistory(
        messages: List<Map<String, Any>>,
        durableToolHistory: List<Map<String, Any>>
    ): List<Map<String, Any>> {
        if (durableToolHistory.isEmpty()) return messages
        val anchorIndex = messages.indexOfLast { (it["role"] as? String) == "assistant" }
        if (anchorIndex < 0) return messages
        return messages.mapIndexed { index, message ->
            if (index != anchorIndex) {
                message
            } else {
                message.toMutableMap().apply {
                    put("tool_call_history", durableToolHistory)
                    put("can_continue", true)
                }
            }
        }
    }

    /**
     * 旧版本只把 Agent 工具结果保存在用户消息的 thinking_cards 中。
     * 新版本优先恢复助手消息上的完整 tool_call_history；仅对没有完整历史的旧轮次
     * 使用进度卡片摘要兜底，避免同一工具结果被重复注入。
     */
    private fun addLegacyAgentContextFallback(
        history: List<LocalMessageEntity>
    ): List<LocalMessageEntity> {
        return history.mapIndexed { index, message ->
            if (!message.role.equals("user", ignoreCase = true)) return@mapIndexed message
            val hasStoredToolHistory = history
                .drop(index + 1)
                .takeWhile { !it.role.equals("user", ignoreCase = true) }
                .any {
                    it.role.equals("assistant", ignoreCase = true) &&
                        decodeToolCallHistory(it.toolCallHistory).isNotEmpty()
                }
            if (hasStoredToolHistory) return@mapIndexed message

            val cardsBlock = renderThinkingCardsForContext(message.thinkingCards)
            if (cardsBlock.isBlank()) message else message.copy(content = message.content + cardsBlock)
        }
    }

    /**
     * 将一条用户消息的 thinking_cards JSON 渲染为可读文本块，用于"继续"场景下
     * 把上一轮 agent 的进度步骤注入到 AI 上下文中，避免 AI 失忆。
     *
     * 格式示例：
     * ```
     *
     * [上一轮 Agent 进度]
     * - 思考: AI 正在思考...（detail）
     * - 工具调用: db_list_characters（参数预览）→ 结果: <result preview>
     * - 工具调用: db_update_character（参数预览）→ 结果: <result preview>
     * - 处理完成
     * ```
     *
     * @return 文本块（含前置换行）；无 thinking_cards 或解析失败时返回空串。
     */
    private fun renderThinkingCardsForContext(
        thinkingCardsJson: String?,
        maxChars: Int = AgentToolLimits.PROGRESS_CONTEXT_BUDGET_CHARS
    ): String {
        if (thinkingCardsJson.isNullOrBlank()) return ""
        return try {
            @Suppress("UNCHECKED_CAST")
            val cards = gson.fromJson(thinkingCardsJson, List::class.java) as? List<Map<String, Any>>
                ?: return ""
            if (cards.isEmpty()) return ""
            val sb = StringBuilder()
            fun appendBounded(text: String) {
                val remaining = maxChars - sb.length
                if (remaining > 0) sb.append(text.take(remaining))
            }

            appendBounded("\n\n[历史 Agent 执行记录（旧格式兜底）]")
            for (card in cards) {
                if (sb.length >= maxChars) break
                @Suppress("UNCHECKED_CAST")
                val steps = (card["steps"] as? List<Map<String, Any>>).orEmpty()
                for (step in steps) {
                    if (sb.length >= maxChars) break
                    val type = (step["type"] as? String).orEmpty()
                    val name = (step["name"] as? String).orEmpty()
                    val status = (step["status"] as? String).orEmpty()
                    val detail = (step["detail"] as? String).orEmpty()
                    val label = when (type) {
                        "thinking", "ai_thinking" -> "思考"
                        "tool", "tool_done" -> "工具调用"
                        "agent_text" -> "中间回复"
                        "send_message" -> "发送消息"
                        "file" -> "文件"
                        "upload" -> "附件"
                        "knowledge" -> "知识库"
                        "done" -> "完成"
                        else -> type.ifBlank { "步骤" }
                    }
                    val statusMark = when (status) {
                        "done" -> "✓"
                        "running", "active" -> "…"
                        "error" -> "✗"
                        else -> ""
                    }
                    appendBounded("\n- $label: $name")
                    if (statusMark.isNotEmpty()) appendBounded(" [$statusMark]")
                    @Suppress("UNCHECKED_CAST")
                    val arguments = step["arguments"] as? Map<String, Any>
                    if (!arguments.isNullOrEmpty()) {
                        appendBounded(
                            "\n  参数: " + gson.toJson(arguments)
                                .take(AgentToolLimits.PROGRESS_CONTEXT_ARGUMENT_CHARS)
                        )
                    }
                    @Suppress("UNCHECKED_CAST")
                    val fullResult = step["full_result"] as? Map<String, Any>
                    if (!fullResult.isNullOrEmpty()) {
                        val path = (fullResult["path"] as? String)
                            ?: (fullResult["absolute_path"] as? String)
                        if (!path.isNullOrBlank()) appendBounded("\n  文件: $path")
                        val fileContent = fullResult["content"] as? String
                        if (!fileContent.isNullOrBlank()) {
                            appendBounded("\n  读取内容:\n")
                            appendBounded(fileContent)
                            if (fullResult["truncated"] == true) {
                                appendBounded(
                                    "\n  [读取结果已截断；需要完整内容请让用户提高" +
                                        "「设置 → Agent 设置 → 工具输出截断字符数」，" +
                                        "或改用 start_line/end_line 分段读取，避免反复整份读取]"
                                )
                            }
                        } else {
                            appendBounded(
                                "\n  结果: " + gson.toJson(fullResult)
                                    .take(AgentToolLimits.PROGRESS_CONTEXT_RESULT_CHARS)
                            )
                        }
                    }
                    val text = (step["text"] as? String).orEmpty()
                    if (text.isNotBlank()) {
                        appendBounded(
                            "\n  正文: " + text.take(AgentToolLimits.PROGRESS_CONTEXT_RESULT_CHARS)
                        )
                    }
                    if (detail.isNotBlank()) {
                        appendBounded(
                            "\n  摘要: " + detail.take(AgentToolLimits.PROGRESS_CONTEXT_SUMMARY_CHARS)
                        )
                    }
                }
            }
            if (sb.length >= maxChars) {
                sb.append("\n[历史执行记录达到上下文预算；需要细节时请重新读取对应文件]")
            }
            sb.toString()
        } catch (e: Exception) {
            ""
        }
    }

    override fun saveAssistantMessage(ctx: PipelineContext, message: Map<String, Any>) {
        requireCurrentCompanionMaterial()
        var content = (message["content"] as? String) ?: ""
        if (session.companionMode) CompanionReplyGuard.validate(content)
        if (!session.usesFusedCompanionMemory() && content.isNotBlank() && ctx.error == null && !ctx.stoppedPrematurely && variantTargetMessageId == null) {
            legacyCompanionQuestion?.let { question ->
                if (!content.contains(question)) {
                    content += "\n\n$question"
                    ctx.metadata["legacy_companion_question_appended"] = true
                }
                ctx.finalContent = content
            }
        }
        if (content.isBlank() && !(ctx.usesCharacterThinking() && hasCharacterThinking(message))) {
            try {
                kotlinx.coroutines.runBlocking {
                    onRoutingCompleted?.invoke(
                        activeModel,
                        emptyMap(),
                        (ctx.metadata["duration_ms"] as? Number)?.toDouble(),
                        (ctx.metadata["ttft_ms"] as? Number)?.toDouble(),
                        false,
                        ctx.error ?: "模型未返回有效内容"
                    )
                }
            } catch (e: Exception) {
                com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_pcb_routed_result_writeback_failed, e.message)
            }
            return
        }
        @Suppress("UNCHECKED_CAST")
        val toolCallHistoryJson = boundAgentToolHistoryJson(
            message["tool_call_history"] as? List<Map<String, Any>>
        )

        val resolvedUsage = if (ctx.error == null) {
            resolveLocalTokenUsage(ctx.usage, ctx.messages, content)
        } else {
            null
        }
        if (session.companionMode && ctx.error == null) kotlinx.coroutines.runBlocking {
            companionScopeId?.let { scopeId ->
                db.companionMemoryDao().contextMaterials(scopeId).firstOrNull { it.messageId == parentMessageId }?.let { row ->
                    val reported = ctx.usage.containsKey(LocalModelUsage.KEY_CACHED_PROMPT)
                    val description = if (reported) "命中 ${resolvedUsage?.cachedInputTokens ?: 0} Token / 输入 ${resolvedUsage?.inputTokens ?: 0} Token"
                        else "服务商未提供"
                    db.companionMemoryDao().saveContextMaterial(row.copy(retrieval = row.retrieval.substringBefore("\n缓存：") + "\n缓存：$description"))
                }
            }
        }
        val inputTokens = resolvedUsage?.inputTokens
        val outputTokens = resolvedUsage?.outputTokens
        val cachedInputTokens = resolvedUsage?.cachedInputTokens ?: 0
        val cacheWriteTokens = resolvedUsage?.cacheWriteTokens ?: 0
        if (resolvedUsage != null) {
            ctx.usage = mapOf(
                "prompt" to resolvedUsage.inputTokens,
                "completion" to resolvedUsage.outputTokens,
                "total" to (resolvedUsage.inputTokens + resolvedUsage.outputTokens),
                "estimated" to resolvedUsage.estimated,
                LocalModelUsage.KEY_CACHED_PROMPT to resolvedUsage.cachedInputTokens,
                LocalModelUsage.KEY_CACHE_WRITE to resolvedUsage.cacheWriteTokens
            )
        }
        val modelName = (ctx.metadata["model_name"] as? String) ?: activeModel.name
        val actualModelName = (ctx.metadata["model_actual_name"] as? String) ?: activeModel.model
        val senderName = if (session.sessionMode.equals("group", ignoreCase = true)) {
            (ctx.metadata["group_speaker_name"] as? String)
                ?.takeIf { it.isNotBlank() }
                ?: character?.name
        } else {
            null
        }

        val messageId = variantTargetMessageId
            ?: ((message["id"] as? String) ?: java.util.UUID.randomUUID().toString())
        val reasoningContent = if (reasoningEffort == ReasoningEffort.NONE) {
            ""
        } else {
            (message["reasoning_content"] as? String)
                ?: (message["thinking_content"] as? String)
                ?: ctx.finalReasoning
        }

        // 从 Pipeline metadata 提取首字延迟与生成耗时，消息持久化、路由日志和 Token 统计共用。
        // 流式路径由那次模型调用写入，Agent 工具循环由其内部累计的全部模型调用写入（都不含工具执行时间）。
        val durationMs = (ctx.metadata["duration_ms"] as? Number)?.toDouble()
        val ttftMs = (ctx.metadata["ttft_ms"] as? Number)?.toDouble()

        // 保存到 Room（同步执行，因为已在 IO 线程）
        kotlinx.coroutines.runBlocking {
            val modelUsageJson = resolveAgentModelUsageJson(ctx)
            if (variantTargetMessageId != null) {
                // swipes：本轮回复作为同一条助手消息的新候选落库，消息本体同步切换过去。
                // 旧回复被备份为候选 0，永不丢失（改造前这里是删除整段历史后新建消息）。
                val variantTotal = appendVariantThroughRepository?.invoke(
                    variantTargetMessageId, content, reasoningContent, modelName,
                    inputTokens, outputTokens, durationMs
                ) ?: appendAssistantVariant(
                    messageId = variantTargetMessageId,
                    content = content,
                    reasoningContent = reasoningContent,
                    model = modelName,
                    inputTokens = inputTokens,
                    outputTokens = outputTokens,
                    durationMs = durationMs
                )
                // 候选切换后本条消息的模型用量同步成新候选的记录。
                messageDao.updateModelUsage(variantTargetMessageId, modelUsageJson)
                com.nekobot.app.data.local.LocalLogger.i(TAG, R.string.log_pcb_swipes_persisted, variantTargetMessageId, variantTotal)
            } else {
                messageDao.upsert(LocalMessageEntity(
                    id = messageId,
                    sessionId = session.id,
                    role = "assistant",
                    content = content,
                    sender = senderName,
                    timestamp = System.currentTimeMillis().toString(),
                    inputTokens = inputTokens,
                    outputTokens = outputTokens,
                    model = modelName,
                    createdAt = com.nekobot.app.data.local.LocalRepository.nowIsoStatic(),
                    toolCallHistory = toolCallHistoryJson,
                    source = if (session.companionMode && (ctx.error != null || ctx.stoppedPrematurely)) "companion_incomplete" else assistantSource,
                    reasoningContent = reasoningContent.takeIf(String::isNotBlank),
                    // 生成耗时（毫秒）：气泡下方 tok/s 与 token 用量记录共用同一来源。
                    durationMs = durationMs,
                    // 本轮用过的模型与 Token 用量：消息详情据此展示用过哪些模型。
                    modelUsage = modelUsageJson,
                    // 后台评估完成前先继承上一轮场景，手动编辑会落在本轮，避免修改上一条回复。
                    sceneFrames = ctx.sceneTurn?.takeIf { ctx.error == null && !ctx.stoppedPrematurely }?.let {
                        com.nekobot.app.data.local.SceneCodec.put(null, 0, it.initial)
                    }
                ))
                if (session.usesCompanionMemory() && !session.usesFusedCompanionMemory() && ctx.error == null && !ctx.stoppedPrematurely) {
                    CompanionMemoryStore(db).recordLegacyClarificationQuestion(session, messageId)
                    companionRevision = companionScopeId?.let { db.companionMemoryDao().scope(it)?.revision }
                }
            }

            ctx.sceneTurn?.let { turn ->
                messageDao.getById(messageId)?.let { saved ->
                    turn.messageId = messageId
                    turn.variant = saved.variantIndex
                    turn.originalFrames = saved.sceneFrames
                }
            }
            persistPendingGeneratedImages(messageId)

            val diagnosticReply = runCatching { messageDao.getById(variantTargetMessageId ?: messageId) }.getOrNull()
            diagnosticReply?.let { reply -> diagnostic("reply_saved", mapOf(
                "reply_ref" to com.nekobot.app.data.local.diagnostics.diagnosticRef(reply.id),
                "body_ref" to com.nekobot.app.data.local.diagnostics.diagnosticRef(reply.content),
                "history_ref" to com.nekobot.app.data.local.diagnostics.diagnosticRef(toolCallHistoryJson.orEmpty()),
                "variant" to reply.variantIndex,
                "status" to if (ctx.error != null) "error" else if (ctx.stoppedPrematurely) "cancelled" else "completed")) }
            diagnosticReply?.let { reply -> diagnosticTrace.record("saved_reply", mapOf(
                "reply_ref" to com.nekobot.app.data.local.diagnostics.diagnosticRef(reply.id),
                "variant" to reply.variantIndex, "content" to reply.content,
                "reasoning_content" to reply.reasoningContent, "tool_history" to toolCallHistoryJson,
                "status" to if (ctx.error != null) "error" else if (ctx.stoppedPrematurely) "cancelled" else "completed",
                "error" to ctx.error
            ), modelQueue.map { it.apiKey }) }

            // 更新会话元信息
            val now = com.nekobot.app.data.local.LocalRepository.nowIsoStatic()
            val msgCount = messageDao.countBySession(session.id)
            sessionDao.touch(session.id, content.take(200), msgCount, now)

            agentRunId?.let { runId ->
                if (!isCurrentAgentRunGeneration()) return@let
                // 检查点只写进度摘要；工具正文已在 persistAgentToolMessage 中逐条落库。
                val checkpoint = encodeAgentCheckpointSummary(ctx.toolTrace)
                val completedTools = completedAgentToolCallCount(ctx.toolTrace)
                val persistedStage = agentRunDao.getBySession(session.id)
                    ?.takeIf { it.runId == runId }
                    ?.stage
                when {
                    ctx.stoppedPrematurely || ctx.metadata["agent_waiting_confirmation"] == true -> {
                        agentRunDao.markStatusForGeneration(
                            sessionId = session.id,
                            runId = runId,
                            generation = agentRunGeneration,
                            status = AgentRunStatus.PAUSED,
                            stage = persistedStage ?: AgentRunStage.PAUSED,
                            checkpointHistory = checkpoint,
                            completedToolCalls = completedTools,
                            lastError = null,
                            assistantMessageId = messageId,
                            updatedAt = now
                        )
                    }
                    ctx.error != null -> {
                        agentRunDao.markStatusForGeneration(
                            sessionId = session.id,
                            runId = runId,
                            generation = agentRunGeneration,
                            status = AgentRunStatus.FAILED,
                            stage = persistedStage ?: AgentRunStage.FAILED,
                            checkpointHistory = checkpoint,
                            completedToolCalls = completedTools,
                            lastError = ctx.error,
                            assistantMessageId = messageId,
                            updatedAt = now
                        )
                    }
                    else -> {
                        // 本轮正常结束：检查点与逐条落库的工具轨迹都不再需要，
                        // 后续轮次改用这条助手消息上的 tool_call_history。
                        db.withTransaction {
                            if (agentRunDao.deleteRunForGeneration(session.id, runId, agentRunGeneration) == 1) {
                                agentToolMessageDao.deleteByRun(session.id, runId)
                            }
                        }
                    }
                }
                val exitReason = resolveAgentRunExitReason(ctx)
                val root = agentHistoryDao.root(runId)
                if (root != null) {
                    callbacksRunBudgetLedger()?.flush()
                    val finished = RoomAgentRunHistoryWriter(db).finishRoot(
                        rootRunId = runId,
                        sessionId = session.id,
                        generation = agentRunGeneration,
                        exitReason = exitReason,
                        verdictStatus = (ctx.metadata[AGENT_METADATA_VERDICT_STATUS] as? String)
                            ?: TaskVerdictStatuses.NOT_EVALUATED,
                        now = System.currentTimeMillis()
                    )
                    if (finished == 1) expireEvidenceWhenRootIdle(runId)
                }
            }
        }

        val priceModel = modelQueue.firstOrNull { it.id == ctx.metadata["model_id"] } ?: modelQueue.firstOrNull { model ->
            model.model == actualModelName || model.name == modelName
        } ?: activeModel

        // 记录 Token 用量到 TokenStatsManager（内存统计）。
        // Agent 工具循环已经在每轮调用完成时逐条记账，这里不再写合并记录，避免重复计数。
        if (agentRoundUsageRecords == 0 && (inputTokens != null || outputTokens != null)) {
            try {
                getGlobalTokenStatsManager().recordUsage(
                    promptTokens = inputTokens ?: 0,
                    completionTokens = outputTokens ?: 0,
                    model = modelName,
                    actualModel = actualModelName,
                    sessionId = session.id,
                    userId = "local-user",
                    purpose = TokenStatsManager.PURPOSE_CHAT,
                    durationMs = durationMs,
                    ttftMs = ttftMs,
                    provider = priceModel.provider,
                    inputPricePerMillion = priceModel.inputPrice,
                    outputPricePerMillion = priceModel.outputPrice,
                    cacheReadPricePerMillion = priceModel.cacheReadPrice,
                    cacheWritePricePerMillion = priceModel.cacheWritePrice,
                    cachedPromptTokens = cachedInputTokens,
                    cacheWriteTokens = cacheWriteTokens
                )
            } catch (e: Exception) {
                com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_pcb_token_stats_failed, e.message)
            }
            // 同时持久化到 SharedPreferences（供 tokenStats()/tokenRankings() 聚合读取）
            try {
                onTokenRecorded?.invoke(
                    session.id,
                    messageId,
                    modelName,
                    actualModelName,
                    inputTokens ?: 0,
                    outputTokens ?: 0,
                    com.nekobot.app.data.local.LocalRepository.nowIsoStatic(),
                    TokenStatsManager.PURPOSE_CHAT,
                    resolvedUsage?.estimated == true,
                    durationMs,
                    ttftMs,
                    priceModel.provider,
                    priceModel.inputPrice,
                    priceModel.outputPrice,
                    cachedInputTokens,
                    cacheWriteTokens,
                    priceModel.cacheReadPrice,
                    priceModel.cacheWritePrice
                )
            } catch (e: Exception) {
                com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_pcb_token_record_persist_failed, e.message)
            }
        }

        try {
            kotlinx.coroutines.runBlocking {
                onRoutingCompleted?.invoke(
                    priceModel,
                    buildMap {
                        inputTokens?.let { put("prompt_tokens", it) }
                        outputTokens?.let { put("completion_tokens", it) }
                        if (cachedInputTokens > 0) put(LocalModelUsage.KEY_CACHED_PROMPT, cachedInputTokens)
                        if (cacheWriteTokens > 0) put(LocalModelUsage.KEY_CACHE_WRITE, cacheWriteTokens)
                    },
                    durationMs,
                    ttftMs,
                    ctx.error == null && content.isNotBlank(),
                    ctx.error
                )
            }
        } catch (e: Exception) {
            com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_pcb_routed_result_writeback_failed2, e.message)
        }
    }

    /** 图片工具早于最终回复执行，待回复消息拥有稳定 ID 后再写入关联记录。 */
    private suspend fun persistPendingGeneratedImages(assistantMessageId: String) {
        val imageBatches = synchronized(pendingGeneratedImages) {
            pendingGeneratedImages.toList().also { pendingGeneratedImages.clear() }
        }
        imageBatches.forEach { (prompt, images) ->
            try {
                ServiceContainer.localRepository.attachGeneratedImages(
                    sessionId = session.id,
                    messageId = assistantMessageId,
                    prompt = prompt,
                    images = images
                )
            } catch (error: Exception) {
                com.nekobot.app.data.local.LocalLogger.e(TAG, R.string.log_pcb_agent_image_failed, error.message)
            }
        }
    }

    // ---- AI 模型交互 ----

    /** 故障转移队列：activeModel 优先，附加 [failoverQueue] */
    private val modelQueue: List<LocalAiModelEntity> = listOf(activeModel) + failoverQueue.filter { it.id != activeModel.id }

    /**
     * 新建助手消息的 id：在生成开始前就确定。
     *
     * 工具循环逐轮记账时消息还没落库，先把 id 定下来写入每条用量明细，
     * 结束落库时复用同一个 id，Token 用量与消息、消息详情才能保持一致。
     */
    private val newAssistantMessageId: String by lazy { java.util.UUID.randomUUID().toString() }

    /** 本轮已经逐轮写过多少条 Token 用量记录；大于 0 时不再写合并记录，避免重复计数。 */
    private var agentRoundUsageRecords = 0

    private fun modelQueueFor(ctx: PipelineContext): List<LocalAiModelEntity> =
        if (ctx.metadata["direct_image_input"] == true) {
            modelQueue.filter(LocalAiModelEntity::supportsVision).ifEmpty { modelQueue }
        } else {
            modelQueue
        }

    /** 本轮是否已提示过模型回退/重试：同一轮只提示一次，避免工具循环里反复弹 toast。 */
    private val modelRecoveryNotified = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun notifyModelRecovery(event: RealtimeEvent.ModelRecovery) {
        if (!modelRecoveryNotified.compareAndSet(false, true)) return
        emitEvent(event)
    }

    /** 模型调用成功但实际用过备用模型：提示聊天界面已发生故障转移。 */
    private fun notifyModelFailover(failures: List<FailoverFailure>, usedModelName: String?) {
        val failed = failures.lastOrNull() ?: return
        val failedName = modelQueue.firstOrNull { it.id == failed.modelId }?.name ?: failed.modelId
        notifyModelRecovery(
            RealtimeEvent.ModelRecovery(
                kind = RealtimeEvent.ModelRecovery.RecoveryKind.FAILOVER,
                retriedModel = failedName,
                activeModel = usedModelName
            )
        )
    }

    /** 服务商拒绝请求后已自动用兼容参数重试：提示聊天界面。 */
    private fun notifyModelRetry(retried: LocalAiModelEntity) {
        notifyModelRecovery(
            RealtimeEvent.ModelRecovery(
                kind = RealtimeEvent.ModelRecovery.RecoveryKind.RETRY,
                retriedModel = retried.name,
                activeModel = retried.name
            )
        )
    }

    /** M5：当前模型还能用于输入（消息与工具定义）的预算，至少保留 1 token 触发保护。 */
    private fun availableInputBudgetTokens(
        ctx: PipelineContext,
        messages: List<Map<String, Any>>
    ): Int {
        val maxContext = (ctx.metadata["max_context_tokens"] as? Int)?.takeIf { it > 0 }
            ?: activeModel.maxContextLength
            ?: 32_000
        val outputReserve = activeModel.maxTokens ?: 4_000
        return (maxContext - outputReserve - estimateLocalMessagesTokens(messages)).coerceAtLeast(1)
    }

    private fun availableInputBudgetTokens(messages: List<Map<String, Any>>): Int {
        val maxContext = activeModel.maxContextLength ?: 32_000
        val outputReserve = activeModel.maxTokens ?: 4_000
        return (maxContext - outputReserve - estimateLocalMessagesTokens(messages)).coerceAtLeast(1)
    }

    /** 首轮按需发现使用当前用户请求作为检索词；历史正文不参与。 */
    private fun initialToolSearchQuery(ctx: PipelineContext): String {
        val userMessage = ctx.messages.lastOrNull { message ->
            message["role"]?.toString().equals("user", ignoreCase = true)
        }?.get("content")?.toString().orEmpty()
        return userMessage.ifBlank { ctx.chatRequest.content }
    }

    /** M5：读取当前语言的工具短描述，供本地检索使用；资源缺失时回退到内置声明。 */
    private fun localizedToolText(toolId: String): String? {
        val context = ServiceContainer.appContext ?: return null
        val resources = context.resources
        val packageName = context.packageName
        val nameId = resources.getIdentifier("tool_name_$toolId", "string", packageName)
        val descriptionId = resources.getIdentifier("tool_desc_$toolId", "string", packageName)
        val name = nameId.takeIf { it != 0 }?.let { resources.getString(it) }.orEmpty()
        val description = descriptionId.takeIf { it != 0 }?.let { resources.getString(it) }.orEmpty()
        return listOf(name, description).filter(String::isNotBlank).joinToString(" ").takeIf(String::isNotBlank)
    }

    private fun localizedCategoryText(categoryId: String): String? {
        val context = ServiceContainer.appContext ?: return null
        val resources = context.resources
        val id = resources.getIdentifier("toolset_cat_$categoryId", "string", context.packageName)
        return id.takeIf { it != 0 }?.let { resources.getString(it) }
    }

    /** M5：权限收窄后立即清理可能保留旧挂载与外部连接的 shell 和后台命令。 */
    private fun handleToolPermissionsRevoked(revoked: Set<AgentToolPermission>) {
        val affectsExecution = revoked.any { permission ->
            permission in setOf(
                AgentToolPermission.SESSION_WORKSPACE,
                AgentToolPermission.DEVICE_EXTERNAL,
                AgentToolPermission.APP_DATA
            )
        }
        if (!affectsExecution) return
        runCatching {
            LocalShellJobs.list(session.id).forEach { job -> LocalShellJobs.kill(session.id, job.id) }
            LocalLinuxSandboxCoordinator.stopSession(session.id)
        }
    }

    override fun buildModelCall(ctx: PipelineContext, tools: List<Map<String, Any>>): ModelCall {
        // 在模型调用前触发 character.before_turn.finished（此时 ctx.characterTurn 已就绪）
        triggerBeforeTurnHook(ctx)
        val toolAccess = AgentToolAccessController(
            initialScope = AgentToolPermissionScope.fromToolDefinitions(tools),
            availability = { toolName ->
                isSessionToolEnabled?.invoke(toolName) != false &&
                    toolAvailability?.invoke(toolName) != false
            },
            onScopeChanged = ::handleToolPermissionsRevoked
        )
        runToolPermissions = toolAccess
        runToolExposure = if (tools.isNotEmpty()) {
            AgentToolExposure(
                initialDefinitions = tools,
                candidateProvider = {
                    liveToolDefinitionsProvider?.invoke() ?: tools
                },
                permissionScopeProvider = { toolAccess.currentScope() },
                availability = { toolName ->
                    isSessionToolEnabled?.invoke(toolName) != false &&
                        toolAvailability?.invoke(toolName) != false
                },
                inputBudgetTokensProvider = { messages ->
                    availableInputBudgetTokens(ctx, messages)
                },
                searchTextProvider = { toolName -> localizedToolText(toolName) },
                categoryTextProvider = { categoryId -> localizedCategoryText(categoryId) },
                forceOnDemand = false,
                initialQuery = initialToolSearchQuery(ctx)
            )
        } else {
            null
        }
        val toolExposure = runToolExposure
        return { messages, stopped ->
            requireCurrentCompanionMaterial()
            val characterThinking = ctx.usesCharacterThinking()
            // 发送副本只在末尾 system 合并当前时间与一份思考规则。
            val thinkingPrompt = ctx.promptStack.get(CHARACTER_THINKING_STYLE_KEY)?.takeIf { it.enabled }?.content
            val thinkingMessages = withCharacterThinkingRule(currentCompanionMessages(messages), thinkingPrompt, characterThinking)
            val callTools = toolExposure?.visibleTools(messages) ?: tools
            val recallRequest = recallGuard()?.let { guard -> kotlinx.coroutines.runBlocking {
                guard.prepare("main", thinkingMessages, callTools, activeModel.maxContextLength ?: 32000, activeModel.maxTokens ?: 4000)
            } }
            val accountingMessages = (recallRequest?.messages ?: thinkingMessages).let {
                if (recallRequest?.mustAnswer == true) CompanionRecallFinal.finalMessages(it) else it
            }
            val finalizedMessages = withCharacterThinkingRule(
                characterThinkingMessages(accountingMessages, characterThinking),
                prompt = thinkingPrompt,
                enabled = characterThinking
            )
            val requestMessages = finalizedMessages.map { if (session.companionMode) CompanionPromptLanguage.message(FusedReplyMemoryMapping.outbound(it, fusedMemoryRefs)) else CompanionRequestUsage.clean(it) }
            val requestStartedAt = System.currentTimeMillis()
            val requestTools = recallRequest?.tools ?: callTools
            diagnostic("model_start", mapOf("status" to "started", "max_context" to (activeModel.maxContextLength ?: 32000),
                "output_reserve" to (activeModel.maxTokens ?: 4000), "tools" to requestTools.size,
                "model_ref" to com.nekobot.app.data.local.diagnostics.diagnosticRef(activeModel.id)))
            val extra = buildMap<String, Any?> {
                activeModel.temperature?.let { put("temperature", it) }
                activeModel.maxTokens?.let { put("max_tokens", it) }
                activeModel.topP?.let { put("top_p", it) }
                if (requestTools.isNotEmpty()) put("tools", requestTools)
                putReasoningParams(this, reasoningEffort, characterThinking) { customReasoning }
            }
            tracePreparation(ctx, requestMessages, extra)
            val streamRelay = if (shouldRelayModelCall(session.sessionMode, characterThinking)) {
                createStreamEventCoalescer(ctx)
            } else null
            val thinkingStream = streamRelay?.let { relay ->
                CharacterThinkingStream(characterThinking, LocalAiStreamCallbacks(
                    onStart = { relay.onStart() },
                    onContentChunk = relay::onContentChunk,
                    onThinkingChunk = { chunk ->
                        if (reasoningEffort != ReasoningEffort.NONE) {
                            ctx.metadata["agent_reasoning_streamed"] = true
                            relay.onReasoningChunk(chunk)
                        }
                    }
                ), bodyOnly = session.companionMode)
            }
            val replyGuard = if (session.companionMode) CompanionReplyGuard(thinkingStream?.callbacks,
                hold = recallRequest?.mustAnswer == true) else null
            val streamCallbacks = thinkingStream?.callbacks?.let { replyGuard?.callbacks ?: it }
            // 预检已通过，即将真正发出模型请求：标记该请求的预算预留已发送。
            markAgentBudgetRequestDispatched()

            // 优先走 coordinator（持久化健康状态 + token 限额 + 超时）；为空时回退到内存版
            val rawResult = try {
                if (coordinator != null) {
                    kotlinx.coroutines.runBlocking(diagnosticTrace.context("model")) {
                        try {
                            val exec = coordinator.execute(
                                models = modelQueueFor(ctx),
                                // Agent 的单次模型调用可能长时间输出 reasoning；使用独立的
                                // 默认超时，避免普通聊天的 120 秒故障转移时钟中断工具循环。
                                purpose = if (session.sessionMode.equals("agent", ignoreCase = true)) {
                                    "agent"
                                } else {
                                    activeModel.purpose.ifBlank { "chat" }
                                },
                                requiredContextTokens = estimateLocalMessagesTokens(requestMessages) + estimateToolDefinitionsTokens(requestTools)
                            ) { model ->
                                chatOnceForGeneration(model, requestMessages, extra, streamCallbacks)
                            }
                            // 保留工具调用等结构化响应，并补充实际使用的模型与被回退的模型。
                            exec.value.copy(
                                usedModelId = exec.model.id,
                                usedModelName = exec.model.name,
                                usedModelActualName = exec.model.model,
                                failoverFailures = exec.failures
                            )
                        } catch (e: FailoverAllFailedException) {
                            LocalAiResult("", error = e.message ?: "所有模型均失败", failoverFailures = e.failures)
                        }
                    }
                } else {
                    kotlinx.coroutines.runBlocking(diagnosticTrace.context("model")) {
                        aiClient.chatOnceWithFailover(
                            modelQueueFor(ctx),
                            requestMessages,
                            extra,
                            requestTag = session.id,
                            shouldStop = { generationController.isStopped },
                            streamCallbacks = streamCallbacks,
                            requiredContextTokens = estimateLocalMessagesTokens(requestMessages) + estimateToolDefinitionsTokens(requestTools),
                            onCompatibilityRetry = { retried -> notifyModelRetry(retried) }
                        )
                    }
                }
            } catch (failure: Exception) {
                thinkingStream?.finish()
                diagnostic("model_result", mapOf("status" to if (failure is kotlinx.coroutines.CancellationException) "cancelled" else "error",
                    "reason" to "exception", "duration_ms" to (System.currentTimeMillis() - requestStartedAt)))
                throw failure
            } finally {
                streamRelay?.flush()
            }

            if (rawResult.error != null) {
                thinkingStream?.finish()
                diagnostic("model_result", mapOf("status" to "error", "reason" to "exception",
                    "duration_ms" to (System.currentTimeMillis() - requestStartedAt),
                    "http_status" to Regex("(?i)(?:http(?:\\s+status)?|status[_ ]?code|状态码)\\s*[:=]?\\s*(4[0-9]{2}|5[0-9]{2})\\b")
                        .find(rawResult.error)?.groupValues?.get(1)?.toIntOrNull()))
                throw RuntimeException(rawResult.error)
            }
            notifyModelFailover(rawResult.failoverFailures, rawResult.usedModelName)
            val diagnosticModel = modelQueueFor(ctx).firstOrNull { it.id == rawResult.usedModelId } ?: activeModel
            diagnostic("model_result", mapOf("status" to "completed", "finish_reason" to rawResult.finishReason,
                "duration_ms" to (System.currentTimeMillis() - requestStartedAt),
                "max_context" to (diagnosticModel.maxContextLength ?: 32000), "output_reserve" to (diagnosticModel.maxTokens ?: 4000),
                "model_ref" to com.nekobot.app.data.local.diagnostics.diagnosticRef(rawResult.usedModelId ?: activeModel.id)))
            val resolvedResult = kotlinx.coroutines.runBlocking(diagnosticTrace.context("tool_free_final")) {
                CompanionRecallFinal.resolve(rawResult, recallRequest?.mustAnswer == true) {
                    callWithoutTools(modelQueueFor(ctx), CompanionRecallFinal.finalMessages(requestMessages), extra) { generationController.isStopped }
                }
            }
            replyGuard?.finish(resolvedResult)
            thinkingStream?.finish()
            streamRelay?.flush()
            val result = if (resolvedResult === rawResult && thinkingStream != null) thinkingStream.resolve(resolvedResult)
                else characterThinkingResult(resolvedResult, characterThinking, bodyOnly = session.companionMode)
            diagnosticTrace.record("parsed_reply", mapOf("raw" to resolvedResult,
                "content" to result.content, "thinking_content" to result.thinkingContent,
                "character_thinking_enabled" to characterThinking, "body_only" to session.companionMode),
                modelQueueFor(ctx).map { it.apiKey })

            if (session.companionMode && db.isOpen) {
                val used = modelQueue.firstOrNull { it.id == result.usedModelId } ?: activeModel
                com.nekobot.app.ServiceContainer.prefs.saveCompanionRequestSnapshot(db.dbName, session.id,
                    CompanionRequestUsage.snapshot(finalizedMessages, requestTools, used.maxContextLength ?: 32000,
                        result.usage, requestStartedAt))
            }
            // 模型调用完成 → 触发 model.after_call hook
            triggerModelAfterCallHook(ctx, result.usedModelName ?: activeModel.name)

            buildMap<String, Any> {
                // 回查结束时已由 CompanionRecallFinal 改为无工具回答，这里不再写死台词。
                val forcedFinal = false
                put("content", result.content)
                put("usage", result.usage)
                put("finish_reason", if (forcedFinal) "stop" else result.finishReason.ifBlank {
                    if (result.toolCalls.isNotEmpty()) "tool_calls" else "stop"
                })
                put("_model_id", result.usedModelId ?: activeModel.id)
                put("_model_name", result.usedModelName ?: activeModel.name)
                put("_model_actual_name", result.usedModelActualName ?: activeModel.model)
                // 本轮实际发生过的模型回退：工具循环按轮落库，消息详情据此展示回退记录。
                failoverEventsOf(result.failoverFailures).takeIf { it.isNotEmpty() }?.let {
                    put("_failover_events", it)
                }
                if (!forcedFinal && result.toolCalls.isNotEmpty()) put("tool_calls", result.toolCalls)
                if (characterThinking) {
                    // 显示文本可能来自正文标签；工具续接只能回传服务商原生思考及其原签名。
                    put(NATIVE_CHARACTER_THINKING_CONTENT, resolvedResult.thinkingContent)
                    put(NATIVE_CHARACTER_THINKING_SIGNATURE, resolvedResult.thinkingSignature)
                }
                if (reasoningEffort != ReasoningEffort.NONE && result.thinkingContent.isNotBlank()) {
                    put("thinking_content", result.thinkingContent)
                    // Anthropic 扩展思考要求把思考块签名一起带回下一轮请求。
                    result.thinkingSignature.takeIf(String::isNotBlank)?.let {
                        put("thinking_signature", it)
                    }
                }
            }
        }
    }

    /** 失败记录 → 响应里的回退事件（模型名按当前队列解析；状态码用于详情展示）。 */
    private fun failoverEventsOf(failures: List<FailoverFailure>): List<Map<String, Any>> =
        failures.map { failure ->
            val failed = modelQueue.firstOrNull { it.id == failure.modelId }
            mapOf(
                "model" to (failed?.name ?: failure.modelId),
                "actual_model" to (failed?.model ?: ""),
                "status_code" to failure.statusCode
            )
        }

    override fun buildModelCallStreaming(ctx: PipelineContext, tools: List<Map<String, Any>>): StreamModelCall? {
        if (tools.isNotEmpty()) return null  // 工具调用不支持流式

        // 在模型调用前触发 character.before_turn.finished
        triggerBeforeTurnHook(ctx)

        return { messages, stopped ->
            requireCurrentCompanionMaterial()
            val characterThinking = ctx.usesCharacterThinking()
            // 发送副本只在末尾 system 合并当前时间与一份思考规则。
            val thinkingPrompt = ctx.promptStack.get(CHARACTER_THINKING_STYLE_KEY)?.takeIf { it.enabled }?.content
            val thinkingMessages = withCharacterThinkingRule(currentCompanionMessages(messages), thinkingPrompt, characterThinking)
            val finalizedMessages = withCharacterThinkingRule(
                characterThinkingMessages(thinkingMessages, characterThinking),
                prompt = thinkingPrompt,
                enabled = characterThinking
            )
            val requestMessages = finalizedMessages.map { if (session.companionMode) CompanionPromptLanguage.message(FusedReplyMemoryMapping.outbound(it, fusedMemoryRefs)) else CompanionRequestUsage.clean(it) }
            val requestStartedAt = System.currentTimeMillis()
            val extra = buildMap<String, Any?> {
                activeModel.temperature?.let { put("temperature", it) }
                activeModel.maxTokens?.let { put("max_tokens", it) }
                activeModel.topP?.let { put("top_p", it) }
                putReasoningParams(this, reasoningEffort, characterThinking) { customReasoning }
            }
            tracePreparation(ctx, requestMessages, extra)

            val fullContent = StringBuilder()
            val fullReasoning = StringBuilder()
            var streamError: String? = null
            var usedModelName = activeModel.name
            var usedModelId: String? = null
            var usedActualModel = activeModel.model
            var usage: Map<String, Any> = emptyMap()
            val streamRelay = createStreamEventCoalescer(ctx)
            val thinkingStream = CharacterThinkingStream(characterThinking, LocalAiStreamCallbacks(
                onStart = { streamRelay.onStart() },
                onContentChunk = { fullContent.append(it); streamRelay.onContentChunk(it) },
                onThinkingChunk = {
                    if (reasoningEffort != ReasoningEffort.NONE) {
                        fullReasoning.append(it)
                        streamRelay.onReasoningChunk(it)
                    }
                }
            ), bodyOnly = session.companionMode)
            val replyGuard = if (session.companionMode) CompanionReplyGuard(thinkingStream.callbacks) else null
            val streamCallbacks = replyGuard?.callbacks ?: thinkingStream.callbacks

            // UI 事件在网络读取时合并转发；Pipeline 只接收最终正文/思考各一个聚合块，
            // 避免长回复产生“每 token 一个 Map”的内存放大。
            try {
                kotlinx.coroutines.runBlocking(diagnosticTrace.context("direct_stream")) {
                    aiClient.chatStreamWithFailover(
                        models = modelQueueFor(ctx),
                        roleQueueCoordinator = coordinator.takeIf { strictCharacterQueue },
                        messages = requestMessages,
                        extra = extra,
                        requiredContextTokens = estimateLocalMessagesTokens(requestMessages) + estimateToolDefinitionsTokens(tools),
                        requestTag = session.id
                    ).collect { event ->
                        if (generationController.isStopped) {
                            throw kotlinx.coroutines.CancellationException("生成已停止")
                        }
                        when (event) {
                            is RealtimeEvent.StreamStart -> {
                                if (strictCharacterQueue || characterThinking || session.companionMode) {
                                    fullContent.setLength(0)
                                    fullReasoning.setLength(0)
                                }
                                streamCallbacks.onStart()
                            }
                            is RealtimeEvent.ReasoningChunk -> {
                                streamCallbacks.onThinkingChunk(event.chunk)
                            }
                            is RealtimeEvent.StreamChunk -> {
                                streamCallbacks.onContentChunk(event.chunk)
                            }
                            is RealtimeEvent.Usage -> {
                                usedModelId = event.modelId
                                usedModelName = event.modelDisplayName ?: usedModelName
                                usedActualModel = event.model ?: usedActualModel
                                usage = buildMap {
                                    putAll(mapOf(
                                    "prompt" to event.inputTokens,
                                    "completion" to event.outputTokens,
                                    "total" to event.inputTokens + event.outputTokens))
                                    if (event.cacheReported || event.cachedInputTokens > 0) put(LocalModelUsage.KEY_CACHED_PROMPT, event.cachedInputTokens)
                                    if (event.cacheWriteTokens > 0) put(LocalModelUsage.KEY_CACHE_WRITE, event.cacheWriteTokens)
                                }
                            }
                            is RealtimeEvent.Error -> streamError = event.message
                            // 故障转移 / 兼容重试提示：直接送到聊天界面，不参与正文聚合。
                            is RealtimeEvent.ModelRecovery -> emitEvent(event)
                            else -> Unit
                        }
                    }
                }
            } catch (failure: Exception) {
                thinkingStream.finish()
                throw failure
            } finally {
                streamRelay.flush()
            }
            streamError?.let { throw RuntimeException(it) }
            replyGuard?.finish(LocalAiResult(fullContent.toString()))
            thinkingStream.finish()
            streamRelay.flush()
            diagnosticTrace.record("parsed_reply", mapOf("content" to fullContent.toString(),
                "thinking_content" to fullReasoning.toString(), "body_only" to session.companionMode,
                "character_thinking_enabled" to characterThinking), modelQueueFor(ctx).map { it.apiKey })
            if (session.companionMode && db.isOpen) {
                val used = modelQueue.firstOrNull { it.id == usedModelId } ?: modelQueue.firstOrNull { it.model == usedActualModel } ?: activeModel
                com.nekobot.app.ServiceContainer.prefs.saveCompanionRequestSnapshot(db.dbName, session.id,
                    CompanionRequestUsage.snapshot(finalizedMessages, emptyList(), used.maxContextLength ?: 32000, usage, requestStartedAt))
            }
            val chunks = buildList<Map<String, Any>> {
                if (fullReasoning.isNotEmpty()) {
                    add(mapOf("thinking_content" to fullReasoning.toString(), "_relayed" to true))
                }
                if (fullContent.isNotEmpty()) {
                    add(mapOf("content" to fullContent.toString(), "_relayed" to true))
                }
                add(buildMap {
                    if (usage.isNotEmpty()) put("usage", usage)
                    put("_model_id", usedModelId ?: activeModel.id)
                    put("_model_name", usedModelName)
                    put("_model_actual_name", usedActualModel)
                    put("_relayed", true)
                })
            }
            triggerModelAfterCallHook(ctx, usedModelName)
            chunks
        }
    }

    /** 回查结束后不带任何工具再请求一次，让角色根据已有内容自己回答。 */
    private suspend fun callWithoutTools(
        queue: List<LocalAiModelEntity>, messages: List<Map<String, Any>>, extra: Map<String, Any?>, stopped: () -> Boolean
    ): LocalAiResult {
        val plain = extra - "tools"
        val required = estimateLocalMessagesTokens(messages)
        return coordinator?.let { c ->
            try {
                val exec = c.execute(models = queue, purpose = "agent", requiredContextTokens = required) { model ->
                    chatOnceForGeneration(model, messages, plain, null)
                }
                exec.value.copy(usedModelId = exec.model.id, usedModelName = exec.model.name, usedModelActualName = exec.model.model)
            } catch (e: FailoverAllFailedException) {
                LocalAiResult("", error = e.message ?: "所有模型均失败")
            }
        } ?: aiClient.chatOnceWithFailover(queue, messages, plain, requestTag = session.id, shouldStop = stopped,
            streamCallbacks = null, requiredContextTokens = required,
            onCompatibilityRetry = { retried -> notifyModelRetry(retried) })
    }

    private suspend fun chatOnceForGeneration(
        model: LocalAiModelEntity,
        messages: List<Map<String, Any>>,
        extra: Map<String, Any?>,
        streamCallbacks: LocalAiStreamCallbacks? = null
    ): LocalAiResult {
        if (generationController.isStopped) {
            throw kotlinx.coroutines.CancellationException("生成已停止")
        }
        return try {
            aiClient.chatOnce(
                model,
                messages,
                if (strictCharacterQueue) CharacterChatQueue.extraFor(model, extra) else extra,
                requestTag = session.id,
                streamCallbacks = streamCallbacks.takeIf { !strictCharacterQueue || model.supportsStream },
                onCompatibilityRetry = { retried -> notifyModelRetry(retried) }
            ).also { if (strictCharacterQueue) it.error?.let { message -> throw FailoverHttpException(it.statusCode, message) } }
        } catch (error: Exception) {
            if (generationController.isStopped) {
                throw kotlinx.coroutines.CancellationException("生成已停止").apply {
                    initCause(error)
                }
            }
            throw error
        }
    }

    // ---- 输出 / 回复 ----

    override fun sendResponse(ctx: PipelineContext, message: Map<String, Any>) {
        // 本轮已产出最终回复：停止 git 仓库实时监控（幂等；正常收尾时 onDone 已停过）
        activeAgentProgressReporter?.stopMonitoring()
        if (session.companionMode) CompanionReplyGuard.validate(message["content"] as? String ?: "")
        // 非流式（如 agent 工具循环结束）：构造完整消息推送 AiResponse，
        // 触发 UI 移除流式占位 + 追加新消息，避免"AI 回复不显示，需重进会话"问题。
        // 用量与耗时必须一并带上：这条消息会直接进 UI 列表，缺字段时气泡下方的
        //「N tok / tok/s」要等重新进入会话从 Room 载入后才出现（同样是"要重进会话"）。
        // 出错时不带用量：saveAssistantMessage 对 error 分支不落 token（重进会话会变成空），
        // 这里跟着一起留空，避免「刚回复有 N tok、刷新后消失」的不一致。
        val usage = if (ctx.error == null) ctx.usage else emptyMap()
        val inputTokens = (usage["prompt"] as? Number)?.toInt()
        val outputTokens = (usage["completion"] as? Number)?.toInt()
        val totalTokens = listOfNotNull(inputTokens, outputTokens)
            .takeIf { it.size == 2 }
            ?.sum()
        val msg = com.nekobot.app.data.model.Message(
            id = (message["id"] as? String),
            role = "assistant",
            content = if (ctx.metadata["legacy_companion_question_appended"] == true) ctx.finalContent else (message["content"] as? String) ?: "",
            reasoningContent = if (reasoningEffort == ReasoningEffort.NONE) null else {
                (message["reasoning_content"] as? String)
                    ?: (message["thinking_content"] as? String)
                    ?: ctx.finalReasoning.takeIf(String::isNotBlank)
            },
            sender = if (session.sessionMode.equals("group", ignoreCase = true)) {
                (ctx.metadata["group_speaker_name"] as? String) ?: character?.name
            } else {
                null
            },
            name = if (session.sessionMode.equals("group", ignoreCase = true)) {
                (ctx.metadata["group_speaker_name"] as? String) ?: character?.name
            } else {
                null
            },
            avatar = if (session.sessionMode.equals("group", ignoreCase = true)) {
                character?.portrait ?: character?.avatar
            } else {
                null
            },
            timestamp = (message["timestamp"] as? String) ?: System.currentTimeMillis().toString(),
            inputTokens = inputTokens,
            outputTokens = outputTokens,
            tokens = totalTokens,
            durationMs = (ctx.metadata["duration_ms"] as? Number)?.toDouble(),
            model = (ctx.metadata["model_name"] as? String) ?: activeModel.model,
            // 与落库同一份聚合结果：刚收到的回复也能在「消息详情」里看到用过哪些模型。
            modelUsage = aggregateModelUsage(
                (ctx.metadata["model_usage"] as? List<*>)?.filterIsInstance<ModelCallUsage>().orEmpty()
            )
        )
        emitEvent(RealtimeEvent.AiResponse(msg))
    }

    override fun onStreamStart(ctx: PipelineContext, message: Map<String, Any>) {
        streamMessageId = (message["id"] as? String) ?: java.util.UUID.randomUUID().toString()
        if (CompanionStreamTurnGate.shouldEmitStart(session.companionMode, ctx.metadata)) {
            emitEvent(RealtimeEvent.StreamStart(null))
        }
    }

    override fun onStreamChunk(ctx: PipelineContext, chunk: String, messageId: String) {
        emitEvent(RealtimeEvent.StreamChunk(chunk))
    }

    override fun onReasoningChunk(ctx: PipelineContext, chunk: String, messageId: String) {
        if (reasoningEffort == ReasoningEffort.NONE) return
        if (session.sessionMode.equals("agent", ignoreCase = true)) {
            activeAgentProgressReporter?.onThinkingContent(ctx, chunk)
        }
        // Companion chat uses the optional per-reply disclosure instead of the Agent progress card.
        if (session.companionMode || !session.sessionMode.equals("agent", ignoreCase = true)) {
            emitEvent(RealtimeEvent.ReasoningChunk(chunk))
        }
    }

    override fun onStreamEnd(ctx: PipelineContext, messageId: String) {
        emitEvent(RealtimeEvent.StreamEnd(session.id))
    }

    override fun resolveAssistantMessageId(ctx: PipelineContext): String? =
        variantTargetMessageId ?: newAssistantMessageId

    /**
     * 工具循环每完成一轮工具调用就记录该轮的 Token 用量。
     *
     * 与整轮结束时的合并记录不同，这里一条记录对应一次模型调用：模型、输入/输出 Token、
     * 耗时与缓存明细都来自这一轮，Token 用量界面在任务进行中即可看到新记录。
     * 服务商未上报用量（估算）时不单独记录，避免出现 0 Token 的噪声行。
     */
    override fun recordAgentModelUsage(ctx: PipelineContext, usage: ModelCallUsage) {
        if (usage.estimated) return
        if (usage.inputTokens <= 0 && usage.outputTokens <= 0) return
        val priceModel = modelQueue.firstOrNull { it.id == usage.modelId }
            ?: modelQueue.firstOrNull { it.model == usage.actualModel || it.name == usage.modelName }
            ?: activeModel
        val messageId = variantTargetMessageId ?: newAssistantMessageId
        agentRoundUsageRecords += 1
        try {
            getGlobalTokenStatsManager().recordUsage(
                promptTokens = usage.inputTokens,
                completionTokens = usage.outputTokens,
                model = usage.modelName,
                actualModel = usage.actualModel,
                sessionId = session.id,
                userId = "local-user",
                purpose = TokenStatsManager.PURPOSE_CHAT,
                durationMs = usage.durationMs,
                ttftMs = null,
                provider = priceModel.provider,
                inputPricePerMillion = priceModel.inputPrice,
                outputPricePerMillion = priceModel.outputPrice,
                cacheReadPricePerMillion = priceModel.cacheReadPrice,
                cacheWritePricePerMillion = priceModel.cacheWritePrice,
                cachedPromptTokens = usage.cachedInputTokens,
                cacheWriteTokens = usage.cacheWriteTokens
            )
        } catch (e: Exception) {
            com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_pcb_token_stats_failed, e.message)
        }
        try {
            onTokenRecorded?.invoke(
                session.id,
                messageId,
                usage.modelName,
                usage.actualModel,
                usage.inputTokens,
                usage.outputTokens,
                com.nekobot.app.data.local.LocalRepository.nowIsoStatic(),
                TokenStatsManager.PURPOSE_CHAT,
                false,
                usage.durationMs,
                null,
                priceModel.provider,
                priceModel.inputPrice,
                priceModel.outputPrice,
                usage.cachedInputTokens,
                usage.cacheWriteTokens,
                priceModel.cacheReadPrice,
                priceModel.cacheWritePrice
            )
            // 让已经打开的「Token 用量」页立刻刷新出这条记录。
            com.nekobot.app.ServiceContainer.bumpTokenUsageRevision()
        } catch (e: Exception) {
            com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_pcb_token_record_persist_failed, e.message)
        }
    }

    // ---- 进度报告 ----
    // agent 模式启用进度卡片：上报 thinking/tool/iteration/done 等步骤到 UI
    // 非 agent 模式返回空实现，避免无意义的事件吞吐
    override fun getProgressReporter(ctx: PipelineContext): ProgressReporter {
        if (!session.sessionMode.equals("agent", ignoreCase = true)) return ProgressReporter()
        // 伴侣会话不显示 Agent 进度卡片，避免进度事件反复改动消息列表导致闪烁
        if (session.companionMode) {
            activeAgentProgressReporter = null
            return ProgressReporter()
        }
        return LocalAgentProgressReporter(
            parentMessageId = parentMessageId,
            onUpdate = { card -> emitEvent(RealtimeEvent.ThinkingCardUpdate(card)) },
            onCheckpoint = { card -> onThinkingCardUpdate?.invoke(card) },
            sessionId = session.id,
            // 进度卡片上的文件变更来自 git 仓库实时监控（扫描整个工作区），
            // 不再依赖“AI 调用了哪些写文件工具”的记录。
            gitScanProvider = { scanWorkspaceGitSummary() }
        ).also { activeAgentProgressReporter = it }
    }

    override fun saveAgentCheckpoint(
        ctx: PipelineContext,
        toolCallHistory: List<Map<String, Any>>,
        stage: String,
        lastToolName: String?
    ) {
        val runId = agentRunId ?: return
        if (!isCurrentAgentRunGeneration()) return
        // 检查点只保存进度摘要：整轮工具正文已由 persistAgentToolMessage 逐条落库，
        // 单行 JSON 保持在极小体积，避免历史很长时读不出 local_agent_runs。
        val summary = encodeAgentCheckpointSummary(toolCallHistory)
        val completedTools = completedAgentToolCallCount(toolCallHistory)
        kotlinx.coroutines.runBlocking {
            agentRunDao.updateCheckpointForGeneration(
                sessionId = session.id,
                runId = runId,
                generation = agentRunGeneration,
                stage = stage,
                checkpointHistory = summary,
                completedToolCalls = completedTools,
                lastToolName = lastToolName,
                updatedAt = com.nekobot.app.data.local.LocalRepository.nowIsoStatic()
            )
        }
    }

    /**
     * 逐条落库 Agent 工具消息。
     *
     * 每条消息独立成行，因此一轮任务里的上百次工具调用不会等到结束才写入；
     * 用户中断或进程被回收后，恢复时可按行重建完整工具轨迹。
     */
    override fun persistAgentToolMessage(
        ctx: PipelineContext,
        message: Map<String, Any>,
        usage: ModelCallUsage?
    ) {
        val runId = agentRunId ?: return
        val role = (message["role"] as? String).orEmpty()
        if (role != "assistant" && role != "tool") return
        if (!isCurrentAgentRunGeneration()) return
        val payload = encodeAgentToolMessageRow(message)
        // 用量与消息同一行写入：每完成一轮工具调用，Token 用量与实际模型就已落库。
        val usageJson = usage?.takeIf { role == "assistant" }?.let(::encodeModelCallUsage)
        val evidenceId = if (role == "tool") storeAgentToolEvidence(message) else null
        val toolCallId = (message["tool_call_id"] as? String)?.takeIf(String::isNotBlank)
        val toolName = (message["name"] as? String).orEmpty()
        val eventType = if (role == "tool") AgentEventTypes.TOOL_RESULT else AgentEventTypes.TOOL_CALL
        val eventSummary = if (role == "tool") {
            buildString {
                append("工具结果：")
                append(toolName.ifBlank { "unknown" })
                if (evidenceId != null) append("；证据编号：").append(evidenceId)
                else append("；未保留大正文")
            }
        } else {
            val names = (message["tool_calls"] as? List<*>).orEmpty()
                .mapNotNull { (it as? Map<*, *>)?.let { call -> toolCallName(call) } }
                .distinct()
                .joinToString("、")
            "调用工具：${names.ifBlank { "unknown" }}"
        }
        kotlinx.coroutines.runBlocking {
            db.withTransaction {
                // 已被新一轮或新代次取代的回调不能写入轨迹。
                if (agentRunDao.getBySession(session.id)?.runId != runId) return@withTransaction
                val root = agentHistoryDao.root(runId)
                if (root != null && root.generation != agentRunGeneration) return@withTransaction
                agentToolMessageDao.insert(
                    com.nekobot.app.data.local.db.LocalAgentToolMessageEntity(
                        sessionId = session.id,
                        runId = runId,
                        role = role,
                        payload = payload,
                        usageJson = usageJson,
                        createdAt = com.nekobot.app.data.local.LocalRepository.nowIsoStatic(),
                        recoveryGeneration = agentRunGeneration,
                        storageFormat = AgentHarnessStorageFormat.CURRENT
                    )
                )
                // M3：写操作结果与工具轨迹在同一事务提交；任一步失败都不会留下"成功回执"。
                if (role == "tool" && toolCallId != null) {
                    val receipt = agentHistoryDao.operationReceiptByToolCallGeneration(
                        runId,
                        toolCallId,
                        agentRunGeneration
                    )
                    if (receipt != null && receipt.state == AgentOperationStates.RUNNING) {
                        val parsed = AgentOperationController.parseToolResultContent(message["content"])
                        val state = if (parsed == null) {
                            AgentOperationStates.UNKNOWN
                        } else {
                            AgentOperationController.operationStateOfResult(parsed)
                        }
                        val settledAt = System.currentTimeMillis()
                        agentHistoryDao.upsertOperationReceipt(
                            receipt.copy(
                                state = state,
                                resultRef = evidenceId ?: receipt.resultRef,
                                updatedAt = settledAt
                            )
                        )
                        agentEventLog.append(
                            rootRunId = runId,
                            sessionId = session.id,
                            taskId = receipt.taskId,
                            generation = agentRunGeneration,
                            type = if (state == AgentOperationStates.UNKNOWN) {
                                AgentEventTypes.OPERATION_UNKNOWN
                            } else {
                                AgentEventTypes.OPERATION_SETTLED
                            },
                            operationId = receipt.operationId,
                            summary = "操作${if (state == AgentOperationStates.SUCCEEDED) "成功" else "结果"}：${receipt.toolName}",
                            evidenceRefs = listOfNotNull(evidenceId)
                        )
                    }
                }
                agentEventLog.append(
                    rootRunId = runId,
                    sessionId = session.id,
                    taskId = runId,
                    generation = agentRunGeneration,
                    type = eventType,
                    operationId = toolCallId,
                    summary = eventSummary,
                    evidenceRefs = listOfNotNull(evidenceId)
                )
            }
        }
    }

    /**
     * 本轮用过的模型与 Token 用量（按模型聚合后的 JSON）。
     *
     * 优先使用工具循环回传的逐轮记录；错误/中断路径没有回传时，退回读取本轮已经落库的
     * 轨迹行，保证已产生的用量不会因为这一轮没有正常结束而丢失。
     */
    private suspend fun resolveAgentModelUsageJson(ctx: PipelineContext): String? {
        val fromLoop = (ctx.metadata["model_usage"] as? List<*>)
            ?.filterIsInstance<ModelCallUsage>()
            .orEmpty()
        val records = fromLoop.ifEmpty {
            val runId = agentRunId ?: return null
            agentToolMessageDao.listBySessionGeneration(session.id, runId, agentRunGeneration)
                .mapNotNull { decodeModelCallUsage(it.usageJson) }
        }
        return encodeMessageModelUsage(aggregateModelUsage(records))
    }

    override fun synchronizeAgentToolContext(ctx: PipelineContext, messages: List<Map<String, Any>>) {
        val runId = agentRunId ?: return
        kotlinx.coroutines.runBlocking {
            // 更新与删除必须原子提交；恢复不能看到缺失一半响应的工具块。
            db.withTransaction {
                // 已被新一轮或新代次取代的回调不能删除新运行刚写入的轨迹。
                if (agentRunDao.getBySession(session.id)?.runId != runId) return@withTransaction
                val root = agentHistoryDao.root(runId)
                if (root != null && root.generation != agentRunGeneration) return@withTransaction
                val rows = agentToolMessageDao.listBySessionGeneration(session.id, runId, agentRunGeneration)
                val payloads = synchronizeAgentToolMessagePayloads(rows.map { it.payload }, messages)
                rows.zip(payloads).forEach { (row, payload) ->
                    if (payload == null) {
                        agentToolMessageDao.deleteById(session.id, row.id)
                    } else if (payload != row.payload) {
                        agentToolMessageDao.updatePayload(session.id, row.id, payload)
                    }
                }
            }
        }
    }

    override fun agentToolEvidenceReference(ctx: PipelineContext, message: Map<String, Any>): String? {
        val runId = agentRunId ?: return null
        if (isSessionToolEnabled?.invoke("agent_evidence_read") != true) return null
        val operationId = (message["tool_call_id"] as? String)?.takeIf(String::isNotBlank) ?: return null
        if (!isCurrentAgentRunGeneration()) return null
        val record = agentHistoryDao.evidenceForOperation(runId, operationId) ?: return null
        return record.evidenceId.takeIf { record.sessionId == session.id && record.rootRunId == runId }
    }

    override fun markAgentToolRunning(ctx: PipelineContext, toolName: String) {
        val runId = agentRunId ?: return
        if (!isCurrentAgentRunGeneration()) return
        kotlinx.coroutines.runBlocking {
            agentRunDao.updateStageForGeneration(
                sessionId = session.id,
                runId = runId,
                generation = agentRunGeneration,
                stage = AgentRunStage.TOOL,
                lastToolName = toolName.takeIf(String::isNotBlank),
                updatedAt = com.nekobot.app.data.local.LocalRepository.nowIsoStatic()
            )
        }
    }

    // ---- 排队消息注入 ----

    override fun drainPendingUserMessages(ctx: PipelineContext): List<String> {
        val fromUser = pendingUserMessageProvider?.let { provider ->
            runCatching { provider() }.getOrElse { error ->
                com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_pcb_dequeue_failed, error.message)
                emptyList()
            }
        }.orEmpty().filter(String::isNotBlank)
        // 运行期通知（后台子代理完成等）与排队消息共用同一条注入通道，
        // 保证模型在下一轮模型调用前就能看到，而不是靠轮询 subagent_get。
        val notices = AgentNoticeBus.drain(session.id)
        return if (notices.isEmpty()) fromUser else fromUser + notices
    }

    // ---- 工具确认 ----

    override fun onConfirmationRequired(ctx: PipelineContext, requestId: String, command: String) {
        ctx.metadata["agent_waiting_confirmation"] = true
        emitEvent(RealtimeEvent.Error("需要确认: $command [ID: $requestId]"))
    }

    override fun checkConfirmation(ctx: PipelineContext, userInput: String): String? {
        return detectConfirmation(userInput)
    }

    // ---- 工作区 ----

    override fun ensureWorkspace(ctx: PipelineContext): String {
        workspaceRoot?.mkdirs()
        return workspaceRoot?.absolutePath.orEmpty()
    }

    override fun getWorkspaceContext(ctx: PipelineContext): Map<String, Any> = buildMap {
        put("session_id", session.id)
        ensureWorkspace(ctx).takeIf { it.isNotBlank() }?.let { put("workspace_path", it) }
    }

    override fun getMemoryContext(ctx: PipelineContext): Map<String, Any> = getWorkspaceContext(ctx)

    // ---- 附件解析 ----

    override fun supportsDirectImageInput(ctx: PipelineContext): Boolean =
        activeModel.purpose.equals("chat", ignoreCase = true) && activeModel.supportsVision

    override fun resolveAttachmentData(ctx: PipelineContext, attachment: Map<String, Any>): Map<String, Any>? {
        val attType = (attachment["type"] as? String ?: "").lowercase()
        val isImage = attType.startsWith("image/") || looksLikeImageName(attachment)
        if (!isImage) {
            // 文本类附件：本地工作区文件直接读出内容，交给管道注入上下文
            val text = readLocalTextAttachment(attachment)
            return if (text == null) attachment else attachment + mapOf("text_content" to text)
        }

        // 图片附件：优先将本地文件路径转为 base64 data URI，供 vision API 直接使用
        val filePath = (attachment["path"] as? String) ?: (attachment["file_path"] as? String)
        if (!filePath.isNullOrBlank()) {
            val file = java.io.File(filePath)
            if (file.isFile) {
                val dataUri = fileToDataUri(file) ?: return attachment
                return buildMap<String, Any> {
                    put("type", attachment["type"] ?: "image")
                    val attName = attachment["name"] ?: attachment["filename"]
                    if (attName != null) put("name", attName)
                    put("data", dataUri)
                }
            }
        }
        // 工作区相对路径：尝试在会话工作区内解析
        val relPath = (attachment["name"] as? String) ?: (attachment["filename"] as? String)
        if (!relPath.isNullOrBlank() && workspaceRoot != null) {
            val wsFile = java.io.File(workspaceRoot, relPath).canonicalFile
            if (wsFile.isFile && wsFile.path.startsWith(workspaceRoot.canonicalFile.path + java.io.File.separator)) {
                val dataUri = fileToDataUri(wsFile) ?: return attachment
                return buildMap<String, Any> {
                    put("type", attachment["type"] ?: "image")
                    put("name", relPath)
                    put("data", dataUri)
                }
            }
        }
        // 已是 data URI 或 http URL：原样返回
        return attachment
    }

    private fun looksLikeImageName(att: Map<String, Any>): Boolean {
        val name = ((att["name"] as? String) ?: (att["filename"] as? String) ?: "").lowercase()
        val imageExt = setOf(".jpg", ".jpeg", ".png", ".gif", ".bmp", ".webp", ".svg")
        val ext = if ("." in name) "." + name.substringAfterLast(".") else ""
        return ext in imageExt
    }

    /** 可按纯文本读取的扩展名（MIME 缺失时的兜底判断）。 */
    private val TEXT_ATTACHMENT_EXTS = setOf(
        "txt", "md", "markdown", "csv", "json", "xml", "html", "htm", "css", "js", "ts",
        "kt", "java", "py", "go", "rs", "sh", "bat", "ps1", "sql", "yaml", "yml",
        "toml", "ini", "cfg", "conf", "properties", "log"
    )

    /**
     * 读取文本类附件内容（仅本地工作区文件）。
     *
     * 返回 null 表示不是可读的文本附件，附件按原样交给管道处理。
     */
    private fun readLocalTextAttachment(att: Map<String, Any>): String? {
        val mime = ((att["type"] as? String) ?: "").substringBefore(';').trim().lowercase()
        val name = ((att["name"] as? String) ?: (att["filename"] as? String) ?: "")
        val ext = name.substringAfterLast('.', "").lowercase()
        val isText = mime.startsWith("text/") ||
            mime in setOf("application/json", "application/xml", "application/javascript") ||
            ext in TEXT_ATTACHMENT_EXTS
        if (!isText) return null

        val path = (att["path"] as? String) ?: (att["file_path"] as? String) ?: return null
        if (path.startsWith("http://", ignoreCase = true) || path.startsWith("https://", ignoreCase = true)) {
            return null
        }
        val file = runCatching { java.io.File(path) }.getOrNull()?.takeIf { it.isFile } ?: return null
        return runCatching {
            file.bufferedReader().use { reader ->
                val buffer = CharArray(MAX_TEXT_ATTACHMENT_CHARS)
                var read = 0
                while (read < buffer.size) {
                    val count = reader.read(buffer, read, buffer.size - read)
                    if (count <= 0) break
                    read += count
                }
                String(buffer, 0, read)
            }
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    /** 将图片文件转为 base64 data URI，供 vision API 使用。 */
    private fun fileToDataUri(file: java.io.File): String? {
        return try {
            // 限制 20MB，避免 base64 编码后过大导致 API 拒绝
            if (file.length() > 20L * 1024 * 1024) return null
            val mime = guessImageMime(file.name)
            val bytes = file.readBytes()
            val base64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
            "data:$mime;base64,$base64"
        } catch (e: Exception) {
            com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_pcb_file_to_datauri_failed, e.message)
            null
        }
    }

    private fun guessImageMime(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "bmp" -> "image/bmp"
            "webp" -> "image/webp"
            "svg" -> "image/svg+xml"
            else -> "image/jpeg"
        }
    }

    /** 视觉识别：对每张图片调用 vision 模型获取描述。 */
    override suspend fun resolveImages(ctx: PipelineContext, imageUrls: List<String>): List<String> {
        val describer = visionDescriber ?: run {
            com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_pcb_vision_describer_missing)
            return emptyList()
        }
        com.nekobot.app.data.local.LocalLogger.i(TAG, R.string.log_pcb_vision_start, imageUrls.size)
        return imageUrls.mapIndexed { idx, url ->
            val name = ctx.imageNames.getOrNull(idx)
            val question = "请详细描述这张图片的内容，包括主要对象、场景、颜色、文字等关键信息。"
            val desc = try {
                describer.invoke(url, question)
            } catch (e: Exception) {
                com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_pcb_vision_item_failed, (name ?: url.take(80)), e.message)
                VISION_FAILURE_MARKER + "视觉识别异常：${e.message}"
            }
            com.nekobot.app.data.local.LocalLogger.i(TAG, R.string.log_pcb_vision_item_done, idx + 1, name, desc.length, desc.contains(VISION_FAILURE_MARKER))
            buildString {
                if (!name.isNullOrBlank()) append("【附件: $name】\n")
                append(desc)
            }
        }
    }

    // ---- 后处理 ----

    override fun onAssistantMessageSaved(ctx: PipelineContext, message: Map<String, Any>) {
        onCompanionTurnCompleted?.let { notify ->
            CompanionRelationshipPolicy.onTurnSaved(ctx, message, session.companionMode,
                variantTargetMessageId != null, assistantSource, notify)
        }
    }

    override fun onResponseComplete(ctx: PipelineContext, result: PipelineResult) {
        com.nekobot.app.data.local.LocalLogger.d(TAG, R.string.log_pcb_response_complete, result.finalContent.length, result.error)
        // 兜底：任何收尾路径都不留下仍在轮询的 git 监控线程
        activeAgentProgressReporter?.stopMonitoring()
        // message.after_receive：所有模式（含陪伴模式）都会在最终回复产生后触发
        triggerMessageAfterReceiveHook(ctx, result)
        if (session.companionMode) return
        // 触发 character.after_turn.finished hook（此时 afterTurn 已完成，状态/关系已是最新）
        triggerAfterTurnHook(ctx)
    }

    /** Hook 属于当前仓库，关闭档案时取消，单个失败不影响其他后台任务。 */
    private fun launchHook(block: suspend () -> Unit) {
        backgroundTaskScope.launch {
            try {
                block()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_hook_load_hooks_failed, error.message)
            }
        }
    }

    /** 触发 message.after_receive 事件（助手最终回复产生后）。 */
    private fun triggerMessageAfterReceiveHook(ctx: PipelineContext, result: PipelineResult) {
        val executor = hookExecutor ?: return
        val turn = ctx.characterTurn
        launchHook {
            executor.triggerEvent(
                eventType = "message.after_receive",
                conversationId = session.id,
                characterId = characterIdentity?.characterId,
                ctx = HookContext(
                    state = turn?.state,
                    relationship = turn?.relationship,
                    targetId = characterIdentity?.targetId ?: "local-user",
                    conditionLogic = "and",
                    userMessage = ctx.chatRequest.content,
                    assistantContent = result.finalContent,
                    modelName = (ctx.metadata["model_name"] as? String) ?: activeModel.name
                )
            )
        }
    }

    // ============== Hook 触发辅助 ==============

    /** 触发 character.before_turn.finished 事件 */
    private fun triggerBeforeTurnHook(ctx: PipelineContext) {
        if (session.companionMode) return
        val executor = hookExecutor ?: return
        val turn = ctx.characterTurn ?: return
        launchHook {
            executor.triggerEvent(
                eventType = "character.before_turn.finished",
                conversationId = session.id,
                characterId = characterIdentity?.characterId,
                ctx = HookContext(
                    state = turn.state,
                    relationship = turn.relationship,
                    promptStack = ctx.promptStack,
                    targetId = characterIdentity?.targetId ?: "local-user",
                    conditionLogic = "and"
                )
            )
        }
    }

    /** 触发 model.after_call 事件 */
    private fun triggerModelAfterCallHook(ctx: PipelineContext, modelName: String) {
        val executor = hookExecutor ?: return
        val turn = ctx.characterTurn
        launchHook {
            executor.triggerEvent(
                eventType = "model.after_call",
                conversationId = session.id,
                characterId = characterIdentity?.characterId,
                ctx = HookContext(
                    state = turn?.state,
                    relationship = turn?.relationship,
                    targetId = characterIdentity?.targetId ?: "local-user",
                    conditionLogic = "and"
                )
            )
        }
    }

    /** 触发 character.after_turn.finished 事件 */
    private fun triggerAfterTurnHook(ctx: PipelineContext) {
        val executor = hookExecutor ?: return
        val turn = ctx.characterTurn ?: return
        launchHook {
            executor.triggerEvent(
                eventType = "character.after_turn.finished",
                conversationId = session.id,
                characterId = characterIdentity?.characterId,
                ctx = HookContext(
                    state = turn.state,
                    relationship = turn.relationship,
                    targetId = characterIdentity?.targetId ?: "local-user",
                    conditionLogic = "and"
                )
            )
        }
    }

    /**
     * 触发 agent.* 事件（Agent 模式专属 Hook）。
     *
     * 与角色事件不同，这里的调用方需要拿到执行副作用（blockReason），
     * 因此直接在调用协程内执行，不做 GlobalScope 异步派发。
     */
    override suspend fun triggerAgentHook(
        ctx: PipelineContext,
        eventType: String,
        payload: AgentHookPayload
    ): String? {
        val executor = hookExecutor ?: return null
        val turn = ctx.characterTurn
        val result = executor.triggerEvent(
            eventType = eventType,
            conversationId = session.id,
            characterId = characterIdentity?.characterId,
            ctx = HookContext(
                state = turn?.state,
                relationship = turn?.relationship,
                targetId = characterIdentity?.targetId ?: "local-user",
                conditionLogic = "and",
                userMessage = ctx.chatRequest.content,
                assistantContent = payload.content ?: payload.error.orEmpty(),
                modelName = payload.modelName,
                toolName = payload.toolName,
                toolArgs = payload.toolArgs,
                toolResult = payload.toolResult,
                iteration = payload.iteration,
                subagent = payload.subagent
            )
        )
        return result.blockReason
    }

    // ---- 角色运行时 ----

    override fun getCharacterContext(ctx: PipelineContext): CharacterIdentity? = characterIdentity

    override fun getCharacterRuntime(ctx: PipelineContext): CharacterRuntime? = characterRuntime

    private var preparedCompanionPrompts: CompanionPromptSettings? = null

    override suspend fun prepareCharacterPromptSettings(ctx: PipelineContext) {
        preparedCompanionPrompts = if (session.usesFusedCompanionMemory()) {
            com.nekobot.app.data.local.CompanionPromptStore(db) {
                com.nekobot.app.ServiceContainer.prefs.getCharacterThinkingSettings()
            }.get(session.id)
        } else null
    }

    override fun getCompanionSpeakingPrompt(ctx: PipelineContext) = preparedCompanionPrompts?.speakingPrompt

    override fun getCharacterThinkingSettings(ctx: PipelineContext) =
        preparedCompanionPrompts?.thinking ?: com.nekobot.app.ServiceContainer.prefs.getCharacterThinkingSettings()

    override fun getReasoningEffort(ctx: PipelineContext) = reasoningEffort

    /**
     * 按当前激活模型的单价估算本轮费用，供运行预算的"费用上限"使用。
     *
     * 没有配置价格（用户从未填过单价、目录里也没有同名模型）时返回 0：
     * 此时费用预算不会触发，但 token / 时长预算照常生效。
     */
    override fun estimateRunCostUsd(inputTokens: Long, outputTokens: Long): Double = runCatching {
        val prices = ModelPricingCatalog.resolveModelPrices(
            modelName = activeModel.model.ifBlank { activeModel.name },
            provider = activeModel.provider,
            inputPrice = activeModel.inputPrice,
            outputPrice = activeModel.outputPrice,
            cacheReadPrice = activeModel.cacheReadPrice,
            cacheWritePrice = activeModel.cacheWritePrice
        )
        if (prices.inputPerMillion == null && prices.outputPerMillion == null) return 0.0
        ModelPricingCatalog.estimateCostUsd(
            inputTokens = inputTokens,
            outputTokens = outputTokens,
            prices = prices
        )
    }.getOrDefault(0.0)

    /** 按实际模型（含故障转移后的备用模型）解析单价；缺少价格返回 null。 */
    override fun estimateRunCostUsd(modelName: String?, inputTokens: Long, outputTokens: Long): Double? =
        runCatching {
            val name = modelName?.takeIf(String::isNotBlank)
            val configured = name?.let { target ->
                modelQueue.firstOrNull { it.model.equals(target, ignoreCase = true) || it.name == target }
            } ?: activeModel.takeIf { name == null }
            val prices = ModelPricingCatalog.resolveModelPrices(
                modelName = name ?: activeModel.model.ifBlank { activeModel.name },
                provider = configured?.provider,
                inputPrice = configured?.inputPrice,
                outputPrice = configured?.outputPrice,
                cacheReadPrice = configured?.cacheReadPrice,
                cacheWritePrice = configured?.cacheWritePrice
            )
            if (prices.inputPerMillion == null && prices.outputPerMillion == null) return@runCatching null
            ModelPricingCatalog.estimateCostUsd(
                inputTokens = inputTokens,
                outputTokens = outputTokens,
                prices = prices
            )
        }.getOrNull()

    /** 推理上下文容量之外的运行预算预留：输入估算 + 当前模型最大输出。 */
    override fun agentBudgetReservation(
        messages: List<Map<String, Any>>,
        inputOverheadTokens: Int
    ): AgentBudgetReservationRequest = AgentBudgetReservationRequest(
        estimatedInputTokens = estimateLocalMessagesTokens(messages).toLong() + inputOverheadTokens.coerceAtLeast(0),
        maxOutputTokens = (activeModel.maxTokens ?: 4000).toLong().coerceAtLeast(0L),
        modelName = activeModel.model.ifBlank { activeModel.name }
    )

    // ---- 工具执行 ----

    override suspend fun executeTool(
        toolName: String,
        args: Map<String, Any>,
        toolContext: Map<String, Any>
    ): Map<String, Any> {
        if (session.companionMode && toolName !in FusedCompanionTools.allowedNames) {
            return mapOf("success" to false, "error" to "此工具不属于单会话角色的陪伴能力")
        }
        val owner = toolContext[SUBAGENT_TASK_CONTEXT_KEY] as? String
        val guard = recallGuard(owner)
        if (guard != null && toolName in CompanionRecallBudget.readNames) {
            // 仍先走原有工具授权与作用域校验；守卫不额外开放任何工具。
            val allowed = toolContext[SESSION_ALLOWED_TOOL_NAMES_CONTEXT_KEY] as? Collection<*>
            if (allowed?.contains(toolName) != true || isSessionToolEnabled?.invoke(toolName) != true) {
                return mapOf("success" to false, "error" to "当前会话未启用或未提供此工具")
            }
            // 主回复查找记忆时让界面显示“回忆一下”。
            return if (owner == null) CompanionRecallActivity.track(session.id) {
                guard.read("main") { executeToolWithPolicies(toolName, args, toolContext) }
            } else guard.read(owner) { executeToolWithPolicies(toolName, args, toolContext) }
        }
        // 子任务在启动时取得声明范围的锁。主任务按实际写操作取锁，避免与后台任务并发覆盖。
        if (owner == null && agentRunId != null) {
            val keys = AgentTaskCoordination.inferredWriteTargets(toolName, args, subagentVerificationEnvironment.paths)
            if (keys.isNotEmpty()) {
                val permit = AgentTaskResourceLockRegistry.acquire(
                    session.id, agentRunId, keys, subagentVerificationEnvironment.paths, controller = generationController
                ) ?: return mapOf("success" to false, "_operation_state" to AgentOperationStates.CANCELLED)
                try {
                    if (generationController.isStopped || !isCurrentAgentRunGeneration()) {
                        return mapOf("success" to false, "_operation_state" to AgentOperationStates.CANCELLED)
                    }
                    return executeToolWithPolicies(toolName, args, toolContext)
                } finally {
                    permit.release()
                }
            }
        }
        return executeToolWithPolicies(toolName, args, toolContext)
    }

    private suspend fun executeToolWithPolicies(toolName: String, args: Map<String, Any>, toolContext: Map<String, Any>): Map<String, Any> {
        requireCurrentCompanionMaterial()
        if (session.usesCompanionMemory() && !session.companionMode && toolName in setOf("agent_memory_read", "agent_memory_update")) {
            return mapOf("success" to false, "error" to "长久陪伴使用独立记忆；共享记忆工具在此模式不可用")
        }
        val providedToolNames = (toolContext[SESSION_ALLOWED_TOOL_NAMES_CONTEXT_KEY] as? Collection<*>)
            ?.filterIsInstance<String>()
            ?.toSet()
            .orEmpty()
        if (toolName !in providedToolNames || isSessionToolEnabled?.invoke(toolName) != true) {
            return mapOf("success" to false, "error" to "当前会话未启用或未提供此工具")
        }
        val toolAccess = toolContext[AGENT_TOOL_PERMISSION_CONTEXT_KEY] as? AgentToolAccessController
        if (toolAccess != null && !toolAccess.allows(toolName)) {
            return mapOf("success" to false, "error" to "当前任务权限范围不允许使用此工具")
        }
        if (session.companionMode && toolName in FusedCompanionTools.readNames + FusedCompanionTools.writeNames) {
            return try {
                CompanionMemoryStore(db).fusedTool(session, toolName, args, fusedMemoryRefs).also {
                    companionRevision = db.companionMemoryDao().scope(requireNotNull(companionScopeId))?.revision
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled
            } catch (error: Exception) { mapOf("success" to false, "error" to (error.message ?: "记忆操作失败")) }
        }
        // 策略闸门：网络总开关与配置修改确认；共享文件授权由实际工具执行入口统一检查。
        enforceToolPolicy(toolName, args)?.let { return it }
        // 子代理的任务清单独立存放：不读写主会话的任务列表，也不推送输入框上方的任务面板。
        val ownerSubagentTaskId = (toolContext[SUBAGENT_TASK_CONTEXT_KEY] as? String)
            ?.takeIf { it.isNotBlank() }
        if (ownerSubagentTaskId != null && (toolName == "todo_write" || toolName == "todo_read")) {
            return executeSubagentTodoTool(toolName, args, ownerSubagentTaskId)
        }
        if (toolName in subagentToolIds) {
            return executeSubagentTool(toolName, args, toolContext)
        }
        if (toolName == "agent_evidence_read") {
            val run = agentRunId
            if (run == null || ownerSubagentTaskId != null || !isCurrentAgentRunGeneration()) {
                return mapOf("success" to false, "error" to "当前任务无可用证据")
            }
            val id = args["evidence_id"]?.toString().orEmpty()
            val origin = agentHistoryDao.evidence(id)?.sourceVersion?.substringAfter("tool-result:", "")
            val authorized = !origin.isNullOrBlank() && isSessionToolEnabled.invoke(origin) &&
                toolAccess?.currentScope()?.allows(origin) != false
            val access = AgentEvidenceAccess(db.dbName, session.id, run, run, authorized)
            return agentEvidenceStore?.readPage(id, access, (args["offset"] as? Number)?.toInt() ?: 0)
                ?: mapOf("success" to false, "error" to "证据不可用")
        }
        if (toolName == TOOL_SEARCH) {
            val exposure = toolContext[AGENT_TOOL_EXPOSURE_CONTEXT_KEY] as? AgentToolExposure
                ?: return mapOf("success" to false, "error" to "当前任务未启用按需工具发现")
            val query = args["query"]?.toString().orEmpty()
            val limit = (args["limit"] as? Number)?.toInt() ?: 5
            return exposure.search(query, limit).result
        }
        if (parseMcpToolName(toolName) != null) {
            return mcpToolExecutor?.invoke(toolName, args)
                ?: mapOf("success" to false, "error" to "MCP 工具运行时不可用")
        }
        if (toolName in localSkillToolIds) {
            return skillToolExecutor?.invoke(toolName, args)
                ?: mapOf("success" to false, "error" to "Skills 存储运行时不可用")
        }
        if (toolName == "browser_use") {
            return executeBrowserTool(args)
        }
        if (toolName in localDbToolIds) {
            return dbToolExecutor?.invoke(toolName, args) ?: localDbToolExecutor.execute(toolName, args)
        }
        val result = localToolExecutor.execute(toolName, args)
        return result
    }

    /**
     * 联网类工具：受 Agent 设置里的「网络访问」总开关约束。
     *
     * exec_command 也在内：PRoot 沙盒没有网络隔离，wget/curl/ssh 等可以直接外发数据，
     * 仅靠命令名黑名单无法穷尽（busybox、/dev/tcp、解释器内发请求都能绕过），
     * 因此关闭网络访问时连沙盒终端一并停用。
     */
    private val networkToolIds = setOf(
        "http_get",
        "web_fetch",
        "search_web",
        "browser_use",
        "download_file",
        "exec_command"
    )

    /** 需要用户确认的破坏性工具操作。 */
    private data class ToolConfirmation(
        val fingerprintArgument: String,
        val message: String,
        val memorizable: Boolean = true,
        val yoloExempt: Boolean = false
    )

    /**
     * 判断某个工具调用是否需要用户确认。
     *
     * - 插件 create/update/uninstall：始终确认。
     * - AI 模型连接配置：每次确认。
     * - 文件操作由 LocalAgentToolExecutor 在执行入口检查。
     */
    private fun confirmationFor(toolName: String, args: Map<String, Any>): ToolConfirmation? {
        return when {
            toolName == "plugin_use" -> {
                val action = args["action"]?.toString()?.trim()?.lowercase().orEmpty()
                if (action !in setOf("create", "update", "uninstall", "delete")) {
                    null
                } else {
                    ToolConfirmation(action, "本地 Agent 请求执行插件操作：$action")
                }
            }
            toolName in setOf("db_create_ai_model", "db_update_ai_model") &&
                (toolName == "db_create_ai_model" ||
                    listOf("base_url", "proxy_url", "api_key").any(args::containsKey)) -> {
                val modelId = args["model_id"]?.toString()?.takeIf(String::isNotBlank)
                    ?: "新模型配置"
                val destinations = buildList {
                    args["base_url"]?.toString()?.takeIf(String::isNotBlank)
                        ?.let { add("API 地址=${redactModelEndpoint(it)}") }
                    if (args.containsKey("proxy_url")) {
                        val proxy = args["proxy_url"]?.toString().orEmpty()
                        add("代理=${if (proxy.isBlank()) "直连" else redactModelEndpoint(proxy)}")
                    }
                    if (args.containsKey("api_key")) {
                        add(if (args["api_key"]?.toString().isNullOrBlank()) "API Key=清空" else "API Key=更新")
                    }
                }
                ToolConfirmation(
                    fingerprintArgument = "per-call",
                    message = "本地 Agent 请求修改 AI 模型配置：$modelId；${destinations.joinToString("，")}",
                    memorizable = false,
                    yoloExempt = true
                )
            }
            else -> null
        }
    }

    /** 确认弹窗展示目标主机和路径，但不暴露 URL 用户信息或查询参数。 */
    private fun redactModelEndpoint(raw: String): String = runCatching {
        val uri = java.net.URI(raw.trim())
        val scheme = uri.scheme ?: return@runCatching "无效地址"
        val host = uri.host ?: return@runCatching "无效地址"
        val port = if (uri.port >= 0) ":${uri.port}" else ""
        "$scheme://$host$port${uri.rawPath.orEmpty()}"
    }.getOrDefault("无效地址")

    /**
     * 策略闸门：返回非 null 表示已拦截（直接作为工具结果返回），null 表示放行。
     */
    private suspend fun enforceToolPolicy(
        toolName: String,
        args: Map<String, Any>
    ): Map<String, Any>? {
        val isNetworkTool = toolName in networkToolIds || parseMcpToolName(toolName) != null
        if (isNetworkTool && !com.nekobot.app.ServiceContainer.prefs.agentNetworkAccessEnabled) {
            val hint = if (toolName == "exec_command") {
                "沙盒终端没有网络隔离，关闭网络访问时一并停用；需要执行本地命令请让用户开启该开关。"
            } else {
                "请先说明需要联网的原因，或让用户开启该开关。"
            }
            return mapOf(
                "success" to false,
                "error" to "Agent 网络访问已在设置中关闭（设置 → Agent 设置 → 网络访问），" +
                    "无法调用 $toolName。$hint"
            )
        }

        val confirmation = confirmationFor(toolName, args) ?: return null
        if (execAuthorizationManager.isYoloEnabled(session.id) && !confirmation.yoloExempt) return null
        val allowed = execAuthorizationManager.requestToolAuthorization(
            sessionId = session.id,
            toolName = toolName,
            fingerprintArgument = confirmation.fingerprintArgument,
            message = confirmation.message,
            memorizable = confirmation.memorizable,
            yoloExempt = confirmation.yoloExempt,
            onRequest = { request ->
                execConfirmationEmitter?.invoke(request)
                    ?: emitEvent(RealtimeEvent.ExecConfirmationRequired(request))
            }
        )
        return if (allowed) {
            null
        } else {
            mapOf(
                "success" to false,
                "error" to "用户未授权该操作，已取消。请不要重复尝试同一操作，先向用户说明为什么需要它。"
            )
        }
    }

    /**
     * 进度卡「文件变更」区域的扫描入口（由 [LocalAgentProgressReporter] 的实时监控线程调用）。
     *
     * 与旧实现的关键区别：这里不再关心 AI 改了哪个文件，而是直接扫描工作区相关的 git 仓库，
     * 返回仓库**当前相对 HEAD 的全部更改**。因此：
     * - 会话工作区（本会话独占）里的用户手动修改 / 沙盒命令改动同样会出现在卡片上；
     * - AI 用 `git add` / `git commit` 把这些改动收掉后，卡片会自动变空。
     *
     * 共享工作区是跨会话共用的容器：只展示本会话本次运行真正改动过的文件
     * （见 [WorkspaceGitDiff.sessionOwnedPathFilter]），否则别的会话在共享工作区里的改动
     * 会出现在每个会话的进度卡片上。
     *
     * 仓库来源：会话工作区、共享工作区（含其内部的嵌套仓库）；
     * 已记录的工作区写入路径用于定位仓库，同时也作为共享工作区文件的归属依据。
     */
    private fun scanWorkspaceGitSummary(): WorkspaceGitDiff.GitScanResult {
        val roots = buildList {
            workspaceRoot?.let { add(it) }
            sharedWorkspaceRoot?.let { add(it) }
        }
        if (roots.isEmpty()) return WorkspaceGitDiff.GitScanResult.Clean
        // 只有本轮真的跑过本地工具（工作区写入记录存在）时才需要提示路径，
        // 否则不为了“可能在别处改过文件”去提前构造工具执行器。
        val changedPaths = if (localToolExecutorDelegate.isInitialized()) {
            runCatching { localToolExecutor.changedAbsolutePaths() }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        // 仓库根就是工作区本身时，目录名（如 files）对用户没有意义，统一显示为「工作区」
        val workspacePaths = roots.mapNotNull { root ->
            runCatching { root.canonicalPath }.getOrNull()
        }.toSet()
        return WorkspaceGitDiff.watchRepositories(
            roots = roots,
            hintPaths = changedPaths,
            nameForRepo = { gitRoot ->
                val path = runCatching { gitRoot.canonicalPath }.getOrNull()
                if (path != null && path in workspacePaths) workspaceGitRepoName() else gitRoot.name
            },
            baselineForRepo = { gitRoot -> gitBaselineFor(gitRoot) },
            pathFilterForRepo = { gitRoot ->
                WorkspaceGitDiff.sessionOwnedPathFilter(
                    gitRoot = gitRoot,
                    sharedRoot = sharedWorkspaceRoot,
                    ownChangedAbsolutePaths = changedPaths
                )
            }
        )
    }

    /**
     * 每个仓库在本轮开始时的 HEAD 提交：固定变化卡片的比较基线。
     *
     * 有了固定基线，AI 中途把改动 `git commit` 掉时工作区虽然干净了，
     * 但相对基线仍有差异，卡片不会突然变空。
     */
    private fun gitBaselineFor(gitRoot: java.io.File): WorkspaceGitDiff.GitBaseline {
        val key = runCatching { gitRoot.canonicalPath }.getOrNull() ?: gitRoot.absolutePath
        // "" 表示本轮开始时该仓库还没有提交（空树基线）
        val sha = gitBaselines.getOrPut(key) {
            runCatching { WorkspaceGitDiff.headShaOf(gitRoot) }.getOrNull().orEmpty()
        }
        return WorkspaceGitDiff.GitBaseline.At(sha.ifBlank { null })
    }

    /** 工作区本身就是仓库时卡片上显示的仓库名（多语言）。 */
    private fun workspaceGitRepoName(): String =
        ServiceContainer.localizedContext?.getString(R.string.agent_git_workspace_repo) ?: "工作区"

    /**
     * 浏览器截图可在同一次工具调用内交给 vision 模型。
     *
     * 普通 screenshot 仍只保存截图；understand_screenshot 或 analyze=true 会将工作区图片
     * 交给 understand_image，避免模型拿到路径后忘记继续调用图片理解工具。
     */
    private suspend fun executeBrowserTool(args: Map<String, Any>): Map<String, Any> {
        val browser = browserToolExecutor
            ?: return mapOf("success" to false, "error" to "浏览器运行时不可用")
        val browserResult = browser(args)
        if (!browserScreenshotNeedsVision(args) || browserResult["success"] != true) {
            return browserResult
        }

        val screenshotPath = browserResult["image_url"]?.toString()
            ?: browserResult["screenshot_path"]?.toString()
            ?: browserResult["screenshot_absolute_path"]?.toString()
            ?: return browserResult.toMutableMap().apply {
                put("success", false)
                put("error", "浏览器截图成功，但没有返回可供图片理解的文件路径")
            }
        val question = browserScreenshotVisionQuestion(args)
        val visionResult = localToolExecutor.execute(
            "understand_image",
            mapOf(
                "image_url" to screenshotPath,
                "question" to question
            )
        )

        return browserResult.toMutableMap().apply {
            put("action", "understand_screenshot")
            put("vision_success", visionResult["success"] == true)
            if (visionResult["success"] == true) {
                val description = visionResult["description"]?.toString().orEmpty()
                put("vision_description", description)
                put(
                    "content",
                    "${browserResult["content"]?.toString().orEmpty()}\n\n图片理解结果：$description"
                )
            } else {
                val error = visionResult["error"]?.toString().orEmpty()
                    .ifBlank { "视觉模型没有返回可用结果" }
                put("success", false)
                put("vision_error", error)
                put("error", "浏览器截图成功，但图片理解失败：$error")
            }
        }
    }

    // ---- Subagent 工具执行 ----

    /** 当前会话使用的子代理最大深度与子代理单轮工具上限。 */
    private fun subagentPolicy(): Pair<Int, Int> {
        val prefs = com.nekobot.app.ServiceContainer.prefs
        return if (!prefs.subagentEnabled) {
            0 to prefs.subagentMaxToolCalls
        } else {
            prefs.subagentMaxDepth to prefs.subagentMaxToolCalls
        }
    }

    /**
     * 子代理的 todo_write / todo_read：读写子代理自己的独立任务清单。
     *
     * 清单按子代理任务 id 隔离存放在进程内的 [SubagentTodoStore]，不写入会话实体、
     * 不推送 AgentTodosUpdated 事件，因此主会话的任务列表与输入框上方的任务面板均不受影响；
     * 主会话的 todo 工具也读不到子代理的清单。
     */
    private fun executeSubagentTodoTool(
        toolName: String,
        args: Map<String, Any>,
        ownerTaskId: String
    ): Map<String, Any> {
        return when (toolName) {
            "todo_write" -> when (val parsed = parseAgentTodoWrites(args["todos"])) {
                is AgentTodoWriteResult.Invalid -> mapOf("success" to false, "error" to parsed.error)
                is AgentTodoWriteResult.Ok -> {
                    SubagentTodoStore.set(ownerTaskId, parsed.todos)
                    mapOf(
                        "success" to true,
                        "total" to parsed.todos.size,
                        "completed" to parsed.todos.count {
                            it.status == com.nekobot.app.data.model.AgentTodo.STATUS_COMPLETED
                        },
                        "todos" to parsed.todos,
                        "instruction" to "任务清单已更新。这是当前子代理的独立清单，与主会话的任务列表互不相通；" +
                            "可用 todo_read 查看当前进度。"
                    )
                }
            }
            else -> formatAgentTodoRead(
                SubagentTodoStore.get(ownerTaskId),
                scopeLabel = "当前子代理"
            )
        }
    }

    private suspend fun executeSubagentTool(
        toolName: String,
        args: Map<String, Any>,
        toolContext: Map<String, Any> = emptyMap()
    ): Map<String, Any> {
        val (maxDepth, maxToolIterations) = subagentPolicy()
        val ownerTaskId = (toolContext[SUBAGENT_TASK_CONTEXT_KEY] as? String)
            ?.takeIf { it.isNotBlank() }
        // 深度按任务树计算：后台子代理运行在独立协程里，用实例级计数器会被绕过
        // （后台链每次看到的都是同一层深度，从而无限嵌套）。
        val parentDepth = ownerTaskId?.let { SubagentTaskStore.get(it)?.depth } ?: 1

        when (toolName) {
            TOOL_SUBAGENT_LIST -> return listSubagentTasks()
            TOOL_SUBAGENT_GET -> return getSubagentTask(args)
            TOOL_SUBAGENT_RESUME -> {
                val caller = ownerTaskId?.let(SubagentTaskStore::get)
                val target = args["task_id"]?.toString()?.trim()?.let(SubagentTaskStore::get)
                if (caller != null && target != null &&
                    (target.parentTaskId != caller.id || (caller.readOnly && !target.readOnly))
                ) return mapOf("success" to false, "error" to "只能恢复授权范围内的直接子任务")
                return resumeSubagentTask(args, maxToolIterations)
            }
            TOOL_SUBAGENT_PAUSE -> return pauseSubagentTask(args)
            TOOL_SUBAGENT_KILL -> return killSubagentTask(args)
            TOOL_SUBAGENT_RETRY -> {
                val id = args["task_id"]?.toString()?.trim().orEmpty()
                if (id.isBlank()) return mapOf("success" to false, "error" to "task_id 不能为空")
                val source = SubagentTaskStore.get(id)
                if (source == null || source.sessionId != session.id) {
                    return mapOf("success" to false, "error" to "子代理任务不存在或不属于当前会话: $id")
                }
                if (source.status != SubagentTaskStatus.FAILED && source.status != SubagentTaskStatus.KILLED) {
                    return mapOf(
                        "success" to false,
                        "task_id" to id,
                        "status" to source.status.name.lowercase(),
                        "error" to "只有失败或已终止任务可以重试；中断任务请使用 subagent_resume。"
                    )
                }
                return executeSubagentTool(
                    TOOL_SUBAGENT,
                    mapOf(
                        "description" to source.description,
                        "prompt" to source.prompt,
                        "run_in_background" to source.runInBackground
                    ),
                    toolContext + (SUBAGENT_RETRY_SOURCE_TASK_CONTEXT_KEY to id)
                )
            }
            TOOL_SUBAGENT -> {
                // Subagent 功能关闭时直接拒绝，避免无谓的模型往返。
                val guard = SubagentRunner.guardDepth(parentDepth + 1, maxDepth)
                if (guard != null) {
                    return mapOf("success" to false, "error" to guard)
                }
                val description = args["description"]?.toString()?.trim().orEmpty()
                val prompt = args["prompt"]?.toString()?.trim().orEmpty()
                if (prompt.isBlank()) return mapOf("success" to false, "error" to "prompt 不能为空")
                val runInBackground = args["run_in_background"] as? Boolean
                    ?: com.nekobot.app.ServiceContainer.prefs.subagentDefaultBackground
                val sourceTaskId = (toolContext[SUBAGENT_RETRY_SOURCE_TASK_CONTEXT_KEY] as? String)
                    ?.takeIf(String::isNotBlank)
                val parsedDelegation = when (val parsed = SubagentDelegationParser.parse(args)) {
                    is SubagentDelegationParseResult.Invalid ->
                        return mapOf("success" to false, "error" to parsed.error)
                    is SubagentDelegationParseResult.Valid -> parsed.metadata
                }
                // 手动重试沿用原任务的权限边界、验收条件与资源范围；版本快照重新读取，
                // 因而不会把旧任务声明的写范围或只读约束静默丢掉。
                val retrySource = sourceTaskId
                    ?.let(SubagentTaskStore::get)
                    ?.takeIf { it.sessionId == session.id }
                val requestedDelegation = if (retrySource != null) {
                    SubagentDelegationMetadata(
                        dependsOn = retrySource.dependsOn,
                        writeTargets = retrySource.writeTargets,
                        expectedArtifacts = retrySource.expectedArtifacts,
                        readOnly = retrySource.readOnly,
                        contract = TaskContract.fromJson(retrySource.contractJson)
                    )
                } else {
                    parsedDelegation
                }
                val delegation = when (val constrained = AgentTaskCoordination.constrainChildDelegation(
                    ownerTaskId?.takeIf(String::isNotBlank)?.let(SubagentTaskStore::get),
                    requestedDelegation
                )) {
                    is SubagentDelegationParseResult.Invalid ->
                        return mapOf("success" to false, "error" to constrained.error)
                    is SubagentDelegationParseResult.Valid -> constrained.metadata
                }
                val sessionTasks = SubagentTaskStore.listForSession(session.id)
                if (!runInBackground && ownerTaskId != null && ownerTaskId in delegation.dependsOn) {
                    return mapOf("success" to false, "error" to "前台子任务不能等待委派方完成")
                }
                val missingDependencies = AgentTaskDependencyPolicy.missingOrForeign(
                    delegation.dependsOn,
                    sessionTasks
                )
                if (missingDependencies.isNotEmpty()) {
                    return mapOf(
                        "success" to false,
                        "error" to "前置子任务不存在或不属于当前会话: ${missingDependencies.joinToString(",")}"
                    )
                }
                val dependencyCycle = AgentTaskDependencyPolicy.cyclePath(
                    candidateTaskId = ownerTaskId.takeUnless { runInBackground },
                    dependencies = delegation.dependsOn,
                    tasks = sessionTasks
                )
                if (dependencyCycle != null) {
                    return mapOf(
                        "success" to false,
                        "error" to "子任务依赖存在循环: ${dependencyCycle.joinToString(" -> ")}"
                    )
                }

                val parentToolCallId = (toolContext[AGENT_TOOL_CALL_ID_CONTEXT_KEY] as? String)
                    ?.takeIf(String::isNotBlank)
                val requestKey = subagentRequestKey(
                    parentTaskId = ownerTaskId,
                    parentToolCallId = parentToolCallId,
                    description = description,
                    prompt = prompt
                )
                SubagentTaskStore.findByRequestKey(session.id, requestKey)?.let { existing ->
                    return when (existing.status) {
                        SubagentTaskStatus.INTERRUPTED -> resumeSubagentTask(
                            mapOf("task_id" to existing.id), maxToolIterations
                        )
                        SubagentTaskStatus.RUNNING, SubagentTaskStatus.OUTPUTTING -> mapOf(
                            "success" to true,
                            "task_id" to existing.id,
                            "status" to existing.status.name.lowercase(),
                            "background" to true,
                            "instruction" to "该委派调用已登记，任务仍在运行；不要重复创建，稍后用 subagent_get 查询。"
                        )
                        SubagentTaskStatus.SUCCEEDED -> mapOf(
                            "success" to true,
                            "task_id" to existing.id,
                            "status" to "succeeded",
                            "result" to existing.result.take(AgentToolLimits.toolOutputChars()),
                            "instruction" to "这是同一委派调用已保存的结果，请直接继续处理。"
                        )
                        SubagentTaskStatus.FAILED, SubagentTaskStatus.KILLED -> mapOf(
                            "success" to false,
                            "task_id" to existing.id,
                            "status" to existing.status.name.lowercase(),
                            "error" to (existing.error ?: "同一委派任务已结束")
                        )
                    }
                }

                if (runInBackground && !SubagentConcurrency.tryAcquire()) {
                    return mapOf(
                        "success" to false,
                        "error" to "后台子代理并发已达上限（${SubagentConcurrency.maxBackgroundRuns}）" +
                            "。请等待已有后台任务完成（可用 subagent_list 查看），或改为前台执行（run_in_background=false）。"
                    )
                }

                // 登记任务（标题/在途追踪）。
                val task = SubagentTaskStore.register(
                    sessionId = session.id,
                    parentRunId = agentRunId ?: "",
                    description = description.ifBlank { "子代理任务" },
                    prompt = prompt,
                    depth = parentDepth + 1,
                    parentTaskId = ownerTaskId,
                    runInBackground = runInBackground,
                    parentMessageId = parentMessageId,
                    parentToolCallId = parentToolCallId,
                    requestKey = requestKey,
                    sourceTaskId = sourceTaskId,
                    metadata = delegation,
                    resourceVersions = AgentTaskCoordination.captureVersions(
                        delegation.writeTargets,
                        subagentVerificationEnvironment
                    )
                )

                if (runInBackground) {
                    launchSubagentInBackground(task.id, task, prompt, maxToolIterations)
                    return mapOf(
                        "success" to true,
                        "background" to true,
                        "task_id" to task.id,
                        "status" to task.effectiveStatus,
                        "instruction" to "子代理已在后台运行。可用 subagent_list 查看状态、subagent_get 查询结果（任务 id=${task.id}）；" +
                            "任务结束时父会话会收到系统通知，无需反复轮询，也不要用 sleep 等方式长时间空等；" +
                            "若查询到 status=outputting，表示工具调用已结束、正在输出最终结果，稍等片刻再查一次即可。"
                    )
                }

                return runSubagentForeground(task.id, task, prompt, maxToolIterations)
            }
            else -> return mapOf("success" to false, "error" to "未知 subagent 工具: $toolName")
        }
    }

    private fun listSubagentTasks(): Map<String, Any> {
        val tasks = SubagentTaskStore.listForSession(session.id)
        return mapOf(
            "success" to true,
            "count" to tasks.size,
            // 只返回任务元信息，不携带 result / prompt / steps：列表用于掌握全局进度，
            // 单个任务的输出内容统一由 subagent_get 按 task_id 取回，避免长输出刷爆上下文。
            "tasks" to tasks.take(50).map { t ->
                buildMap<String, Any> {
                    put("task_id", t.id)
                    put("description", t.description)
                    putAll(subagentStructuredMap(t))
                    put("depth", t.depth)
                    t.parentTaskId?.let { put("parent_task_id", it) }
                    t.sourceTaskId?.let { put("source_task_id", it) }
                    put("tool_calls", t.toolCalls)
                    val outcome = t.resolveAgentOutcome()
                    if (t.isActive) {
                        put("activity", subagentActivityText(t))
                    } else {
                        put("exit_reason", t.agentExitReasonText())
                        if (outcome.failed) {
                            put("error", (t.error ?: "子代理执行失败").take(200))
                        }
                        if (outcome.cancelled) {
                            put("error", (t.error ?: "子代理已终止").take(200))
                        }
                        if (outcome.resumable || t.status == SubagentTaskStatus.INTERRUPTED) {
                            put(
                                "recovery",
                                if (t.needsReview) {
                                    "任务存在待核查项，先查看子任务结构化结果与未决操作；核查实际状态前不会自动重放写操作。"
                                } else if (outcome.waitingForUser) {
                                    "子代理正在等待用户确认/输入；完成确认后可调用 subagent_resume(task_id) 继续。"
                                } else {
                                    "原任务指令和已保存的模型上下文可恢复。若仍符合用户目标，请调用 subagent_resume(task_id)；结果未知的工具会先要求核查，不会自动重放。"
                                }
                            )
                        }
                    }
                }
            },
            "instruction" to "列表只包含任务元信息，不含最终输出内容；需要查看某个任务的结果时，用 subagent_get 传入对应 task_id 查询。"
        )
    }

    private fun getSubagentTask(args: Map<String, Any>): Map<String, Any> {
        val id = args["task_id"]?.toString()?.trim().orEmpty()
        if (id.isBlank()) return mapOf("success" to false, "error" to "task_id 不能为空")
        val t = SubagentTaskStore.get(id)
        if (t == null || t.sessionId != session.id) {
            return mapOf("success" to false, "error" to "子代理任务不存在或不属于当前会话: $id")
        }
        val toolCalls = SubagentTaskStore.toolCallSnapshots(id)
        val hasUnknownToolCalls = toolCalls.any { it["status"] == "unknown" }
        if (t.isActive) {
            val outputting = t.status == SubagentTaskStatus.OUTPUTTING
            val waiting = t.waitingOn.isNotEmpty()
            val waitingForDependencies = t.dependsOn.any { it in t.waitingOn }
            return mapOf(
                "success" to true,
                "task_id" to id,
                "status" to t.effectiveStatus,
                "activity" to subagentActivityText(t),
                "elapsed_seconds" to ((System.currentTimeMillis() - (t.startedAt ?: t.createdAt)) / 1000)
                    .coerceAtLeast(0),
                "tools_used" to t.steps.count { it.type == "tool" || it.type == "tool_done" },
                "tool_calls" to toolCalls,
                "depends_on" to t.dependsOn,
                "waiting_on" to t.waitingOn,
                "read_only" to t.readOnly,
                "instruction" to if (waiting) {
                    if (waitingForDependencies) {
                        "子代理正在等待前置任务完成；前置结果未通过验收前不会开始。稍后可再次用 subagent_get 查询。"
                    } else {
                        "子代理正在等待同资源任务释放写入范围；获得资源锁后会重新检查版本再开始。"
                    }
                } else if (outputting) {
                    "子代理工具调用已结束，正在输出最终结果，通常数十秒内完成。" +
                        "请不要执行 sleep 等长时间等待，也不要连续轮询；" +
                        "稍等片刻后再调用一次 subagent_get 即可拿到 result，或直接结束本轮等待系统通知。"
                } else {
                    "子代理仍在执行工具任务，剩余时间不确定。" +
                        "请不要用 sleep 数分钟的方式空等；可继续处理其它不依赖该结果的工作，" +
                        "任务结束时父会话会自动收到系统通知。"
                }
            )
        }
        if (t.status == SubagentTaskStatus.INTERRUPTED) {
            val needsReview = t.needsReview || hasUnknownToolCalls
            return mapOf(
                "success" to false,
                "task_id" to id,
                "status" to "interrupted",
                "verdict_status" to t.verdictStatus,
                "needs_review" to needsReview,
                "partial" to t.partial,
                "depends_on" to t.dependsOn,
                "unmet_conditions" to subagentUnmetConditionMaps(t),
                "evidence_refs" to t.evidenceRefs,
                "changed_resources" to t.changedResources,
                "remaining_issues" to t.remainingIssues,
                "exit_reason" to t.agentExitReasonText(),
                "model" to t.modelUsed,
                "tool_calls" to t.toolCalls,
                "tool_call_records" to toolCalls,
                "review_required" to needsReview,
                "todos" to t.todos.map { mapOf("content" to it.content, "status" to it.status) },
                "recovery_reason" to if (needsReview) {
                    "任务已中断，存在执行结果未知的工具。先查看 tool_call_records 中 status=unknown 的调用，并用只读工具核查外部状态；确认已完成或未执行后再决定恢复，不要直接重放。"
                } else {
                    "任务已中断，已保存的工具结果可复用。可调用 subagent_resume 从检查点继续。"
                },
                "error" to (t.error ?: "任务已中断")
            )
        }
        val completed = t.status == SubagentTaskStatus.SUCCEEDED &&
            !t.needsReview &&
            t.verdictStatus in setOf(
                TaskVerdictStatuses.NOT_EVALUATED,
                TaskVerdictStatuses.PASSED
            )
        return mapOf(
            "success" to completed,
            "task_id" to id,
            "status" to t.effectiveStatus,
            "exit_reason" to t.agentExitReasonText(),
            "model" to t.modelUsed,
            "tool_calls" to t.toolCalls,
            "tool_call_records" to toolCalls,
            "verdict_status" to t.verdictStatus,
            "needs_review" to t.needsReview,
            "partial" to t.partial,
            "depends_on" to t.dependsOn,
            "unmet_conditions" to subagentUnmetConditionMaps(t),
            "evidence_refs" to t.evidenceRefs,
            "changed_resources" to t.changedResources,
            "remaining_issues" to t.remainingIssues,
            if (completed) {
                "result" to t.result.take(AgentToolLimits.toolOutputChars())
            } else "error" to (t.error ?: "子代理执行失败")
        )
    }

    /** 用最近一条进度步骤描述子代理当前在做什么（供 subagent_get 返回给父模型）。 */
    private fun subagentActivityText(task: SubagentTask): String {
        if (task.status == SubagentTaskStatus.OUTPUTTING) return "正在输出最终结果"
        val last = task.steps.lastOrNull() ?: return "正在思考"
        if (last.status != "running" && last.status != "active") return "正在思考"
        return when (last.type) {
            "tool" -> "正在执行工具: ${last.name ?: "tool"}"
            "ai_thinking", "thinking" -> "正在思考 / 生成中"
            else -> "正在执行: ${last.name ?: "步骤"}"
        }
    }

    /** 同一父工具调用在主 Agent 恢复时复用原子任务，避免重新创建重复子代理。 */
    private fun subagentRequestKey(
        parentTaskId: String?,
        parentToolCallId: String?,
        description: String,
        prompt: String
    ): String {
        val parentRun = agentRunId.orEmpty().ifBlank { session.id }
        val callIdentity = parentToolCallId?.takeIf(String::isNotBlank)
            ?: "$description\u0000$prompt"
        val source = listOf(session.id, parentRun, parentTaskId.orEmpty(), parentMessageId.orEmpty(), callIdentity)
            .joinToString("\u0000")
        return java.util.UUID.nameUUIDFromBytes(source.toByteArray(Charsets.UTF_8)).toString()
    }

    /** 恢复已中断的子代理：原任务上下文从 Room 检查点重建，未完成工具不会直接重放。 */
    private suspend fun resumeSubagentTask(
        args: Map<String, Any>,
        maxToolIterations: Int
    ): Map<String, Any> {
        val id = args["task_id"]?.toString()?.trim().orEmpty()
        if (id.isBlank()) return mapOf("success" to false, "error" to "task_id 不能为空")
        val task = SubagentTaskStore.get(id)
        if (task == null || task.sessionId != session.id) {
            return mapOf("success" to false, "error" to "子代理任务不存在或不属于当前会话: $id")
        }
        if (task.status != SubagentTaskStatus.INTERRUPTED) {
            return mapOf(
                "success" to false,
                "task_id" to id,
                "status" to task.status.name.lowercase(),
                "error" to "只有已中断的任务可以恢复。"
            )
        }
        val (maxDepth, _) = subagentPolicy()
        if (maxDepth <= 0 || task.depth > maxDepth) {
            return mapOf("success" to false, "task_id" to id, "error" to "当前子代理策略不允许恢复该深度的任务。")
        }
        if (task.toolCalls >= maxToolIterations) {
            return mapOf(
                "success" to false,
                "task_id" to id,
                "error" to "任务已达到当前子代理工具轮次上限；请提高上限后再恢复。"
            )
        }

        if (task.runInBackground && !SubagentConcurrency.tryAcquire()) {
            return mapOf(
                "success" to false,
                "task_id" to id,
                "error" to "后台子代理并发已达上限，请稍后再恢复。"
            )
        }
        val resumed = SubagentTaskStore.beginResume(id)
        if (resumed == null) {
            if (task.runInBackground) SubagentConcurrency.release()
            return mapOf("success" to false, "task_id" to id, "error" to "任务状态已变化，请刷新任务列表。")
        }
        // 旧执行代次遗留的 RUNNING 回执先转为未知，恢复后的模型不能直接重放同一写操作。
        subagentOperationController(id, resumed.executionGeneration)?.recoverStale()
        val restoredMessages = buildSubagentResumeMessages(resumed)
        val remainingIterations = maxToolIterations - resumed.toolCalls
        if (resumed.runInBackground) {
            launchSubagentInBackground(
                taskId = id,
                task = resumed,
                prompt = resumed.prompt,
                maxToolIterations = remainingIterations,
                restoredMessages = restoredMessages
            )
            return mapOf(
                "success" to true,
                "task_id" to id,
                "status" to "running",
                "background" to true,
                "instruction" to "已从已保存的上下文恢复后台子代理。未知结果的工具会先核查，不会直接重放；任务完成后仍会通知父会话。"
            )
        }
        return runSubagentForeground(
            taskId = id,
            task = resumed,
            prompt = resumed.prompt,
            maxToolIterations = remainingIterations,
            restoredMessages = restoredMessages
        )
    }

    /** 旧版本只保存了进度卡与待办时，将这些可见进度作为一次恢复补充消息。 */
    private fun buildSubagentResumeMessages(task: SubagentTask): List<Map<String, Any>> {
        val saved = SubagentTaskStore.prepareConversationForResume(task.id)
        if (saved.isNotEmpty()) return saved
        val summary = buildString {
            appendLine("这是从已中断的子代理任务恢复的补充上下文。继续前先核对当前状态，勿假设旧工具仍在运行。")
            if (task.todos.isNotEmpty()) {
                appendLine("已保存待办：")
                task.todos.forEach { appendLine("- [${it.status}] ${it.content}") }
            }
            val toolSteps = task.steps.filter { it.type == "tool" || it.type == "tool_done" }.takeLast(20)
            if (toolSteps.isNotEmpty()) {
                appendLine("已保存工具进度摘要：")
                toolSteps.forEach { step ->
                    append("- ").append(step.name ?: "tool")
                    step.detail?.takeIf(String::isNotBlank)?.let { append(": ").append(it.take(600)) }
                    step.fullResult?.toString()?.takeIf(String::isNotBlank)?.let { append("；结果摘要: ").append(it.take(800)) }
                    appendLine()
                }
            }
        }.trim()
        return if (task.todos.isEmpty() && task.steps.none { it.type == "tool" || it.type == "tool_done" }) {
            emptyList()
        } else {
            listOf(mapOf("role" to "user", "content" to summary))
        }
    }

    /** subagent_kill：终止本会话中正在运行的后台子代理任务。 */
    private fun killSubagentTask(args: Map<String, Any>): Map<String, Any> {
        val id = args["task_id"]?.toString()?.trim().orEmpty()
        if (id.isBlank()) return mapOf("success" to false, "error" to "task_id 不能为空")
        val task = SubagentTaskStore.get(id)
        if (task == null || task.sessionId != session.id) {
            return mapOf("success" to false, "error" to "子代理任务不存在或不属于当前会话: $id")
        }
        if (!SubagentRunRegistry.cancel(id)) {
            // 前台任务由父循环同步等待，无法从工具内部取消；已结束的任务也走到这里。
            return mapOf(
                "success" to false,
                "task_id" to id,
                "status" to task.status.name.lowercase(),
                "error" to "该任务当前不在后台运行（可能已结束，或正在前台执行），未做任何操作。"
            )
        }
        SubagentTaskStore.update(
            id = id,
            status = SubagentTaskStatus.KILLED,
            error = "已被父会话通过 subagent_kill 终止"
        )
        // 被终止的任务进入终态：它未消费的子任务完成通知向上转发，不留在死队列里。
        runCatching {
            forwardUndeliveredSubagentTaskNotices(SubagentTaskStore.get(id) ?: task)
        }
        return mapOf(
            "success" to true,
            "task_id" to id,
            "status" to "killed",
            "instruction" to "任务已终止。它的部分进展仍可用 subagent_get 查看；如需继续该工作，请重新委派并给出更明确的范围。"
        )
    }

    /** subagent_pause：保存上下文并暂停本会话中正在运行的后台子代理。 */
    private suspend fun pauseSubagentTask(args: Map<String, Any>): Map<String, Any> {
        val id = args["task_id"]?.toString()?.trim().orEmpty()
        if (id.isBlank()) return mapOf("success" to false, "error" to "task_id 不能为空")
        val task = SubagentTaskStore.get(id)
        if (task == null || task.sessionId != session.id) {
            return mapOf("success" to false, "error" to "子代理任务不存在或不属于当前会话: $id")
        }
        if (!SubagentRunRegistry.isRunning(id)) {
            return mapOf(
                "success" to false,
                "task_id" to id,
                "status" to (SubagentTaskStore.get(id)?.status ?: task.status).name.lowercase(),
                "error" to "该任务当前不在后台运行（可能已结束，或正在前台执行），未做任何操作。"
            )
        }
        val interrupted = SubagentTaskStore.interruptIfActive(id, "已被主代理暂停；恢复时先核查正在执行的工具结果。")
            ?: return mapOf(
                "success" to false,
                "task_id" to id,
                "status" to (SubagentTaskStore.get(id)?.status ?: task.status).name.lowercase(),
                "error" to "任务已在暂停前结束，状态未更改。"
            )

        // 等待 finally 释放并发额度及前台服务保活槽位后，再确认卡片为暂停态。
        SubagentRunRegistry.cancelAndJoin(id)
        val card = com.nekobot.app.data.model.ThinkingCard(
            id = id,
            content = "⏸ 子代理已暂停: ${interrupted.description}",
            steps = interrupted.steps,
            isComplete = true,
            isAgent = true,
            timestamp = com.nekobot.app.data.local.LocalRepository.nowIsoStatic(),
            parentMessageId = interrupted.parentMessageId ?: parentMessageId,
            subagentStatus = "interrupted",
            subagentBackground = interrupted.runInBackground,
            subagentPrompt = interrupted.prompt,
            subagentResult = interrupted.result.takeIf { it.isNotBlank() }
        ).withSubagentTask(interrupted)
        emitSubagentCardEvent(RealtimeEvent.ThinkingCardUpdate(card, session.id))
        runCatching { onSubagentThinkingCard?.invoke(card) }
        return mapOf(
            "success" to true,
            "task_id" to id,
            "status" to "interrupted",
            "instruction" to "子代理已暂停，完整对话和进度已保存。若仍需完成该任务，之后调用 subagent_resume(task_id) 继续。"
        )
    }

    /** 后台运行：登记后的任务在独立协程执行，不阻塞父 Agent 的工具循环。 */
    private fun launchSubagentInBackground(
        taskId: String,
        task: SubagentTask,
        prompt: String,
        maxToolIterations: Int,
        restoredMessages: List<Map<String, Any>> = emptyList()
    ) {
        appendAgentEvent(AgentEventTypes.SUBAGENT_STARTED, taskId = taskId, summary = "子代理任务开始")
        // 后台任务可能在父会话生成结束后才完成：用独立槽位保活前台服务，
        // 避免进程在任务运行期间被回收（父会话自己的槽位由 chatWithPipeline 管理，互不干扰）。
        com.nekobot.app.ServiceContainer.appContext?.let { context ->
            runCatching { com.nekobot.app.service.AgentForegroundService.acquireBackgroundTask(context, session.id) }
        }
        var cancelledByController = false
        var suppressCompletion = false
        val job = backgroundTaskScope.launch {
            var permit: AgentTaskResourceLocks.Permit? = null
            try {
                // 背景执行不沿用父线程的生成控制器停止信号；使用独立的停止守卫。
                val controller = LocalGenerationController()
                val gate = awaitSubagentExecutionGate(taskId, task.executionGeneration, controller)
                if (gate is AgentTaskExecutionGate.Blocked) {
                    SubagentTaskStore.recordCoordinationFailure(
                        id = taskId,
                        expectedGeneration = task.executionGeneration,
                        status = SubagentTaskStatus.FAILED,
                        error = gate.error,
                        issues = gate.issues,
                        needsReview = gate.needsReview,
                        exitReason = AgentLoopExitReason.ERROR
                    )
                    appendAgentEvent(
                        AgentEventTypes.SUBAGENT_FINISHED,
                        taskId = taskId,
                        summary = "子代理任务未启动：${gate.error}"
                    )
                    return@launch
                }
                if (gate !is AgentTaskExecutionGate.Ready) {
                    suppressCompletion = true
                    return@launch
                }
                permit = gate.permit
                var currentTask = SubagentTaskStore.get(taskId) ?: task
                var runGeneration = currentTask.executionGeneration
                var attemptRestored = restoredMessages
                while (true) {
                    currentTask = SubagentTaskStore.get(taskId) ?: currentTask
                    runGeneration = currentTask.executionGeneration
                    val result = SubagentRunner.runForeground(
                        delegate = buildSubagentDelegate(
                            maxToolIterations = maxToolIterations,
                            subagentShouldStop = controller::isStopped,
                            ownerTaskId = taskId,
                            prompt = prompt,
                            respectParentStop = false
                        ),
                        taskId = taskId,
                        description = currentTask.description,
                        prompt = prompt,
                        language = subagentLanguage(),
                        maxToolIterations = maxToolIterations,
                        shouldStop = controller::isStopped,
                        onProgress = buildSubagentProgressEmitter(taskId, currentTask.description),
                        contextBudgetTokens = activeModel.maxContextLength ?: 0,
                        restoredMessages = attemptRestored,
                        initialSteps = currentTask.steps
                    )
                    val stored = SubagentTaskStore.recordRunResult(
                        id = taskId,
                        expectedGeneration = runGeneration,
                        result = result,
                        toolCallsTotal = currentTask.toolCalls + result.toolCalls
                    )
                    val unresolved = subagentOperationController(taskId, runGeneration)
                        ?.unresolvedForTask()
                        ?.map { it.operationId }
                        .orEmpty()
                    if (stored != null &&
                        AgentTaskCoordination.canAutoRetry(stored, result, unresolved)
                    ) {
                        val retried = SubagentTaskStore.beginAutoRetry(taskId, runGeneration)
                        if (retried != null) {
                            currentTask = retried
                            attemptRestored = emptyList()
                            continue
                        }
                    }
                    appendAgentEvent(
                        AgentEventTypes.SUBAGENT_FINISHED,
                        taskId = taskId,
                        summary = "子代理任务结束：${result.exitReason.name.lowercase()}"
                    )
                    agentRunId?.let(::expireEvidenceWhenRootIdle)
                    val outcome = resolveAgentLoopOutcome(
                        result.exitReason,
                        cancelledResumable = result.status == SubagentTaskStatus.INTERRUPTED
                    )
                    if (outcome.completed) {
                        SubagentTaskNoticeBus.acknowledgeConsumed(taskId)
                    }
                    break
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                cancelledByController = true
                val latestGeneration = SubagentTaskStore.get(taskId)?.executionGeneration
                SubagentTaskStore.update(
                    id = taskId,
                    status = SubagentTaskStatus.KILLED,
                    error = "已取消",
                    exitReason = AgentLoopExitReason.CANCELLED,
                    expectedGeneration = latestGeneration
                )
                appendAgentEvent(AgentEventTypes.SUBAGENT_FINISHED, taskId = taskId, summary = "子代理任务结束：cancelled")
                agentRunId?.let(::expireEvidenceWhenRootIdle)
            } catch (e: Exception) {
                val latestGeneration = SubagentTaskStore.get(taskId)?.executionGeneration
                SubagentTaskStore.update(
                    id = taskId,
                    status = SubagentTaskStatus.FAILED,
                    error = e.message,
                    exitReason = AgentLoopExitReason.ERROR,
                    expectedGeneration = latestGeneration
                )
                appendAgentEvent(AgentEventTypes.SUBAGENT_FINISHED, taskId = taskId, summary = "子代理任务结束：error")
                agentRunId?.let(::expireEvidenceWhenRootIdle)
            } finally {
                permit?.release()
                // 释放并发额度，并把完成情况通知给父级（父任务仍在运行→父任务队列；
                // 否则→会话级通知，空闲会话会被唤醒）。
                SubagentConcurrency.release()
                com.nekobot.app.ServiceContainer.appContext?.let { context ->
                    runCatching {
                        com.nekobot.app.service.AgentForegroundService.releaseBackgroundTask(context, session.id)
                    }
                }
                runCatching {
                    val latest = SubagentTaskStore.get(task.id) ?: task
                    if (!suppressCompletion) {
                        emitSubagentStatusCard(latest)
                        // 显式暂停保持静默；轮次/预算收尾等 INTERRUPTED 仍需通知父级可恢复。
                        if (!(cancelledByController && latest.status == SubagentTaskStatus.INTERRUPTED)) {
                            forwardUndeliveredSubagentTaskNotices(latest)
                            routeSubagentCompletionNotice(session.id, latest)
                        }
                    }
                }
            }
        }
        // 登记运行句柄，供 subagent_kill 精确终止该任务（协程结束时自动注销）。
        SubagentRunRegistry.register(taskId, job)
        job.invokeOnCompletion { SubagentRunRegistry.unregister(taskId) }
    }

    /**
     * 后台子代理结束后给父级发系统通知（按嵌套层级路由，见 [routeSubagentCompletionNotice]）。
     *
     * 通知只带摘要，完整结果仍在 [SubagentTaskStore]；父级可以在下一轮直接基于摘要回答，
     * 不必再花一次工具轮次轮询，也不会因为"不知道任务已完成"而重复委派。
     */
    private fun notifyParentOfBackgroundSubagent(task: SubagentTask) {
        val latest = SubagentTaskStore.get(task.id) ?: task
        routeSubagentCompletionNotice(session.id, latest)
    }

    /**
     * 等待前置任务成功并按资源范围取得锁；只读任务不取锁。
     *
     * 版本快照在创建任务时记录，拿到写锁后再次检查；若其他任务已修改目标，
     * 当前任务不进入模型调用，直接转为待核查，避免覆盖新内容。
     */
    private suspend fun awaitSubagentExecutionGate(
        taskId: String,
        generation: Int,
        controller: LocalGenerationController = generationController
    ): AgentTaskExecutionGate {
        while (true) {
            if (controller.isStopped) return AgentTaskExecutionGate.Cancelled
            val current = SubagentTaskStore.get(taskId)
                ?: return AgentTaskExecutionGate.Cancelled
            if (current.executionGeneration != generation) return AgentTaskExecutionGate.Cancelled
            if (current.status != SubagentTaskStatus.RUNNING) return AgentTaskExecutionGate.Cancelled
            val dependencies = AgentTaskDependencyPolicy.inspect(
                current,
                SubagentTaskStore.listForSession(current.sessionId)
            )
            val blocked = dependencies.failed + dependencies.missing
            if (blocked.isNotEmpty()) {
                // 保留在卡片与结构化结果里，父任务不能把单个成功的兄弟任务当成整体完成。
                return AgentTaskExecutionGate.Blocked(
                    error = "dependency_not_satisfied:${blocked.joinToString(",")}",
                    issues = blocked.map {
                        encodeSubagentIssue(AgentTaskIssueKinds.DEPENDENCY, it)
                    },
                    needsReview = false
                )
            }
            if (dependencies.waiting.isNotEmpty()) {
                SubagentTaskStore.setWaitingOn(taskId, dependencies.waiting, generation)
                delay(120)
                continue
            }
            val lockKeys = AgentTaskCoordination.lockKeysFor(current)
            val ancestorOwners = AgentTaskCoordination.synchronousAncestors(current, SubagentTaskStore::get)
            if (lockKeys.isNotEmpty()) {
                SubagentTaskStore.setWaitingOn(
                    taskId,
                    lockKeys.map { "resource:$it" },
                    generation
                )
            }
            val permit = AgentTaskResourceLockRegistry.acquire(
                session.id, taskId, lockKeys, subagentVerificationEnvironment.paths, ancestorOwners, controller
            ) ?: return AgentTaskExecutionGate.Cancelled
            val latest = SubagentTaskStore.get(taskId)
            if (latest == null ||
                latest.executionGeneration != generation ||
                latest.status != SubagentTaskStatus.RUNNING
            ) {
                permit.release()
                return AgentTaskExecutionGate.Cancelled
            }
            SubagentTaskStore.setWaitingOn(taskId, emptyList(), generation)
            val conflicts = AgentTaskCoordination.versionConflicts(
                current.resourceVersions,
                subagentVerificationEnvironment
            )
            if (conflicts.isNotEmpty()) {
                permit.release()
                return AgentTaskExecutionGate.Blocked(
                    error = "resource_changed:${conflicts.joinToString(",")}",
                    issues = conflicts.map {
                        encodeSubagentIssue(AgentTaskIssueKinds.RESOURCE_CHANGED, it)
                    },
                    needsReview = true
                )
            }
            return AgentTaskExecutionGate.Ready(permit)
        }
    }

    private fun subagentStructuredMap(task: SubagentTask): Map<String, Any> = buildMap {
        put("task_id", task.id)
        put("status", task.effectiveStatus)
        task.dependsOn.takeIf { it.isNotEmpty() }?.let { put("depends_on", it) }
        task.waitingOn.takeIf { it.isNotEmpty() }?.let { put("waiting_on", it) }
        task.writeTargets.takeIf { it.isNotEmpty() }?.let { put("write_targets", it) }
        put("read_only", task.readOnly)
        put("verdict_status", task.verdictStatus)
        put("needs_review", task.needsReview)
        put("partial", task.partial)
        put("unmet_conditions", subagentUnmetConditionMaps(task))
        put("evidence_refs", task.evidenceRefs)
        put("changed_resources", task.changedResources)
        put("remaining_issues", task.remainingIssues)
    }

    private fun subagentUnmetConditionMaps(task: SubagentTask): List<Map<String, String>> =
        task.unmetConditions.mapNotNull { raw ->
            parseSubagentIssue(raw)?.let { issue ->
                mapOf(
                    "kind" to issue.kind,
                    "detail" to issue.detail,
                    "status" to issue.status
                )
            }
        }

    private fun coordinationFailureMap(task: SubagentTask?): Map<String, Any> = buildMap {
        put("success", false)
        task?.let { putAll(subagentStructuredMap(it)) }
        put("error", task?.error ?: "任务前置条件未满足")
        put("instruction", "任务未开始模型调用；请先核查前置任务或资源变化，再决定是否重新委派。")
    }

    private fun ThinkingCard.withSubagentTask(task: SubagentTask?): ThinkingCard {
        if (task == null) return this
        return copy(
            subagentStatus = task.effectiveStatus,
            subagentBackground = task.runInBackground,
            subagentPrompt = task.prompt,
            subagentResult = task.result.takeIf { it.isNotBlank() },
            subagentDescription = task.description,
            subagentWaitingOn = task.waitingOn,
            subagentVerdict = task.verdictStatus.takeIf { it != TaskVerdictStatuses.NOT_EVALUATED },
            subagentUnmetConditions = task.unmetConditions,
            subagentEvidenceRefs = task.evidenceRefs,
            subagentChangedResources = task.changedResources,
            subagentNeedsReview = task.needsReview,
            subagentPartial = task.partial
        )
    }

    /** 前台运行：同步执行并返回结果，供父模型在本次工具调用内拿到结论。 */
    private suspend fun runSubagentForeground(
        taskId: String,
        task: SubagentTask,
        prompt: String,
        maxToolIterations: Int,
        restoredMessages: List<Map<String, Any>> = emptyList()
    ): Map<String, Any> {
        appendAgentEvent(AgentEventTypes.SUBAGENT_STARTED, taskId = taskId, summary = "子代理任务开始")
        val gate = awaitSubagentExecutionGate(taskId, task.executionGeneration)
        if (gate is AgentTaskExecutionGate.Blocked) {
            val failed = SubagentTaskStore.recordCoordinationFailure(
                id = taskId,
                expectedGeneration = task.executionGeneration,
                status = SubagentTaskStatus.FAILED,
                error = gate.error,
                issues = gate.issues,
                needsReview = gate.needsReview,
                exitReason = AgentLoopExitReason.ERROR
            )
            emitSubagentStatusCard(failed ?: task)
            return coordinationFailureMap(failed)
        }
        if (gate !is AgentTaskExecutionGate.Ready) {
            if (generationController.isStopped) {
                SubagentTaskStore.interruptIfActive(taskId, "任务已停止", task.executionGeneration)
            }
            return mapOf("success" to false, "task_id" to taskId, "status" to "cancelled")
        }
        val permit = gate.permit
        try {
            var currentTask = SubagentTaskStore.get(taskId) ?: task
            var runGeneration = currentTask.executionGeneration
            var attemptRestored = restoredMessages
            var finalResult: SubagentRunResult? = null
            while (true) {
                currentTask = SubagentTaskStore.get(taskId) ?: currentTask
                runGeneration = currentTask.executionGeneration
                val result = SubagentRunner.runForeground(
                    delegate = buildSubagentDelegate(
                        maxToolIterations = maxToolIterations,
                        subagentShouldStop = { generationController.isStopped },
                        ownerTaskId = taskId,
                        prompt = prompt
                    ),
                    taskId = taskId,
                    description = currentTask.description,
                    prompt = prompt,
                    language = subagentLanguage(),
                    maxToolIterations = maxToolIterations,
                    shouldStop = { generationController.isStopped },
                    onProgress = buildSubagentProgressEmitter(taskId, currentTask.description),
                    contextBudgetTokens = activeModel.maxContextLength ?: 0,
                    restoredMessages = attemptRestored,
                    initialSteps = currentTask.steps,
                    stoppedStatus = SubagentTaskStatus.INTERRUPTED
                )
                val stored = SubagentTaskStore.recordRunResult(
                    id = taskId,
                    expectedGeneration = runGeneration,
                    result = result,
                    toolCallsTotal = currentTask.toolCalls + result.toolCalls
                )
                val unresolved = subagentOperationController(taskId, runGeneration)
                    ?.unresolvedForTask()
                    ?.map { it.operationId }
                    .orEmpty()
                if (stored != null &&
                    AgentTaskCoordination.canAutoRetry(stored, result, unresolved)
                ) {
                    val retried = SubagentTaskStore.beginAutoRetry(taskId, runGeneration)
                    if (retried != null) {
                        currentTask = retried
                        attemptRestored = emptyList()
                        continue
                    }
                }
                finalResult = result
                break
            }
            val result = finalResult ?: return mapOf(
                "success" to false,
                "task_id" to taskId,
                "error" to "子代理未产生结果"
            )
            appendAgentEvent(
                AgentEventTypes.SUBAGENT_FINISHED,
                taskId = taskId,
                summary = "子代理任务结束：${result.exitReason.name.lowercase()}"
            )
            agentRunId?.let(::expireEvidenceWhenRootIdle)
            val latest = SubagentTaskStore.get(taskId) ?: currentTask
            emitSubagentStatusCard(latest)
            val outcome = latest.resolveAgentOutcome()
            val completed = latest.status == SubagentTaskStatus.SUCCEEDED &&
                !latest.needsReview &&
                latest.verdictStatus in setOf(
                    TaskVerdictStatuses.NOT_EVALUATED,
                    TaskVerdictStatuses.PASSED
                )
            if (completed) {
                SubagentTaskNoticeBus.acknowledgeConsumed(taskId)
            }
            // 前台子代理同样可能委派过后台子任务：进入终态后把未消费的子任务通知向上转发。
            runCatching {
                forwardUndeliveredSubagentTaskNotices(latest)
            }
            return buildMap {
                put("success", completed)
                putAll(subagentStructuredMap(latest))
                put("exit_reason", latest.agentExitReasonText())
                put("model", latest.modelUsed)
                put("tool_calls", latest.toolCalls)
                if (completed) {
                    put("result", latest.result.take(AgentToolLimits.toolOutputChars()))
                } else {
                    put("error", latest.error ?: "子代理未成功完成")
                    if (latest.result.isNotBlank()) {
                        put("partial_result", latest.result.take(AgentToolLimits.toolOutputChars()))
                    }
                }
                put(
                    "instruction",
                    when {
                        completed -> "子代理执行完成并通过验收。请基于 result 向用户汇报结论。"
                        latest.needsReview ->
                            "结果仍需核查；先查看未满足条件与未决操作，不要直接重复写入或宣告完成。"
                        outcome.resumable ->
                            "子代理已暂停（${latest.agentExitReasonText()}），原上下文与进度已保存；如果当前目标仍需要完成，请调用 subagent_resume(task_id=$taskId) 继续。"
                        else -> "子代理未成功完成（${latest.agentExitReasonText()}）。请结合已保存的进度判断下一步。"
                    }
                )
            }
        } finally {
            permit.release()
        }
    }

    /**
     * 构建子代理进度上报回调：把子代理内部步骤推成一张独立的进度卡片（card id = 任务 id），
     * 复用父会话的 ThinkingCardUpdate 链路：LocalRepository → ChatViewModel → 聊天界面的 ProgressCard，
     * 从而支持"抽屉式展开/收起实时查看子代理进度"。
     */
    private fun buildSubagentProgressEmitter(
        taskId: String,
        description: String
    ): (header: String, isComplete: Boolean, steps: List<com.nekobot.app.data.model.ThinkingStep>) -> Unit {
        return { header, isComplete, steps ->
            // 同步到任务存储，供 subagent_get 查询。
            SubagentTaskStore.update(id = taskId, steps = steps)
            val task = SubagentTaskStore.get(taskId)
            val card = com.nekobot.app.data.model.ThinkingCard(
                id = taskId,
                content = header,
                steps = if (isComplete) steps else steps + runningMarker(description),
                isComplete = isComplete,
                isAgent = true,
                timestamp = com.nekobot.app.data.local.LocalRepository.nowIsoStatic(),
                parentMessageId = task?.parentMessageId ?: parentMessageId,
                subagentStatus = task?.status?.name?.lowercase() ?: "running",
                subagentBackground = task?.runInBackground == true,
                subagentPrompt = task?.prompt,
                subagentResult = task?.result?.takeIf { it.isNotBlank() }
            ).withSubagentTask(task)
            emitSubagentCardEvent(RealtimeEvent.ThinkingCardUpdate(card, session.id))
            runCatching { onSubagentThinkingCard?.invoke(card) }
        }
    }

    /** 子代理运行中但暂无工具步骤时，显示一个进行中占位步骤。 */
    private fun runningMarker(description: String): com.nekobot.app.data.model.ThinkingStep =
        com.nekobot.app.data.model.ThinkingStep(
            type = "thinking",
            name = "子代理执行中: $description",
            status = "active",
            detail = "已委派独立任务，正在通过故障转移模型队列执行…"
        )

    /**
     * 子代理进入「正在输出最终结果」阶段：任务状态切到 outputting，并同步刷新进度卡片头部。
     *
     * 触发点是子代理模型调用到达的流式正文（非思考）内容——说明工具调用已经结束，
     * 只差最终结论文本。父 Agent 轮询时据此可判断"马上就好"，避免长时间空等。
     * 同一阶段只推一次卡片（由 [SubagentTaskStore.markOutputting] 的返回值去重）。
     */
    private fun markSubagentOutputting(taskId: String) {
        if (!SubagentTaskStore.markOutputting(taskId)) return
        val task = SubagentTaskStore.get(taskId) ?: return
        val card = com.nekobot.app.data.model.ThinkingCard(
            id = taskId,
            content = "子代理输出结果中: ${task.description}",
            steps = task.steps + outputtingMarker(),
            isComplete = false,
            isAgent = true,
            timestamp = com.nekobot.app.data.local.LocalRepository.nowIsoStatic(),
            parentMessageId = task.parentMessageId ?: parentMessageId,
            subagentStatus = task.status.name.lowercase(),
            subagentBackground = task.runInBackground,
            subagentPrompt = task.prompt,
            subagentResult = task.result.takeIf { it.isNotBlank() }
        ).withSubagentTask(task)
        emitSubagentCardEvent(RealtimeEvent.ThinkingCardUpdate(card, session.id))
        runCatching { onSubagentThinkingCard?.invoke(card) }
    }

    /** 子代理终态更新后刷新原任务卡，避免恢复后的错误步骤继续主导图标。 */
    private fun emitSubagentStatusCard(task: SubagentTask) {
        val status = task.status
        val outcome = task.resolveAgentOutcome()
        val label = when {
            status == SubagentTaskStatus.RUNNING -> "子代理执行中"
            status == SubagentTaskStatus.OUTPUTTING -> "子代理输出结果中"
            else -> agentOutcomeCardLabel(outcome)
        }
        val card = com.nekobot.app.data.model.ThinkingCard(
            id = task.id,
            content = "$label: ${task.description}",
            steps = task.steps,
            isComplete = !task.isActive,
            isAgent = true,
            timestamp = com.nekobot.app.data.local.LocalRepository.nowIsoStatic(),
            parentMessageId = task.parentMessageId ?: parentMessageId,
            subagentStatus = status.name.lowercase(),
            subagentBackground = task.runInBackground,
            subagentPrompt = task.prompt,
            subagentResult = task.result.takeIf { it.isNotBlank() }
        ).withSubagentTask(task)
        emitSubagentCardEvent(RealtimeEvent.ThinkingCardUpdate(card, session.id))
        runCatching { onSubagentThinkingCard?.invoke(card) }
    }

    /** 子代理"正在输出最终结论文本"的进行中占位步骤。 */
    private fun outputtingMarker(): com.nekobot.app.data.model.ThinkingStep =
        com.nekobot.app.data.model.ThinkingStep(
            type = "ai_thinking",
            name = "AI 正在输出结果",
            status = "active",
            detail = "工具调用已结束，正在生成最终结论文本…"
        )

    /** 当前会话的子代理提示词语言。 */
    private fun subagentLanguage(): String {
        val ctx = com.nekobot.app.ServiceContainer.appContext ?: return "zh"
        return com.nekobot.app.data.local.LocaleHelper.getEffectiveLocale(
            ctx, com.nekobot.app.ServiceContainer.prefs.language
        ).language
    }

    /**
     * 构建子代理运行委托：子代理用与父会话一致的故障转移模型队列推理，
     * 工具调用分派回父会话的本地执行器（读写文件 / 执行命令 / Android 等）。
     */
    private fun buildSubagentDelegate(
        maxToolIterations: Int,
        subagentShouldStop: () -> Boolean,
        ownerTaskId: String? = null,
        prompt: String = "",
        /** 后台子代理不跟随父会话的停止信号（与"后台任务独立运行"的语义一致）。 */
        respectParentStop: Boolean = true
    ): SubagentDelegateScope {
        // 子代理工具清单与父会话一致（当前会话已启用的本地工具 + MCP + Skill + 数据库工具），
        // 并且必须经过会话工具集过滤：否则用户在父会话关掉的工具会经由子代理重新可用。
        val rawToolDefinitions = mergeSubagentToolDefinitions(
            buildLocalAgentToolDefinitions(recallEnabled = session.longConversationEnabled && session.inheritCharacter) +
                buildLocalSkillToolDefinitions() +
                buildLocalDbToolDefinitions() +
                mcpToolDefinitions
        )
        val scopedDefinitions = if (session.usesFusedCompanionMemory()) FusedCompanionTools.definitions(rawToolDefinitions) else rawToolDefinitions
        val toolDefinitions = (sessionToolFilter?.invoke(scopedDefinitions) ?: scopedDefinitions)
            .filterNot { toolNameOf(it) == "agent_evidence_read" }
        val parentToolAccess = runToolPermissions
        val ownerTask = ownerTaskId?.takeIf(String::isNotBlank)?.let(SubagentTaskStore::get)
        val ancestorGenerations = ownerTask?.let(SubagentTaskStore::synchronousOwnerGenerations).orEmpty()
        val readOnlyTask = ownerTask?.readOnly == true
        val initialScope = parentToolAccess?.currentScope()
            ?: AgentToolPermissionScope.fromToolDefinitions(toolDefinitions)
        val delegatedPermissionScope: () -> AgentToolPermissionScope = {
            val scope = parentToolAccess?.currentScope() ?: initialScope
            if (readOnlyTask) scope.without(setOf(AgentToolPermission.WRITE)) else scope
        }
        val candidateProvider: () -> List<Map<String, Any>> = {
            val live = liveToolDefinitionsProvider?.invoke() ?: scopedDefinitions
            val scoped = if (session.usesFusedCompanionMemory()) FusedCompanionTools.definitions(live) else live
            sessionToolFilter?.invoke(scoped) ?: scoped
        }
        val toolExposure = AgentToolExposure(
            initialDefinitions = toolDefinitions,
            candidateProvider = candidateProvider,
            permissionScopeProvider = delegatedPermissionScope,
            availability = { toolName ->
                isSessionToolEnabled?.invoke(toolName) != false &&
                    toolAvailability?.invoke(toolName) != false &&
                    toolName != "agent_evidence_read" &&
                    (!readOnlyTask || AgentTaskCoordination.allowedInReadOnlyTask(toolName)) &&
                    parentToolAccess?.allows(toolName) != false
            },
            inputBudgetTokensProvider = { messages -> availableInputBudgetTokens(messages) },
            searchTextProvider = { toolName -> localizedToolText(toolName) },
            categoryTextProvider = { categoryId -> localizedCategoryText(categoryId) },
            forceOnDemand = true,
            initialQuery = prompt
        )
        val childToolAccess = AgentToolAccessController(
            initialScope = delegatedPermissionScope(),
            availability = { toolName -> toolExposure.isCurrentlyAvailable(toolName) },
            parent = parentToolAccess
        )
        // 子代理的写操作回执与验收都绑定自身执行代次；旧代次回调不会覆盖新代次。
        val operationController = ownerTaskId
            ?.takeIf(String::isNotBlank)
            ?.let(::subagentOperationController)
        val taskAcceptance = if (ownerTask != null) {
            AgentTaskAcceptanceController(
                scope = AgentTaskScope(
                    sessionId = session.id,
                    rootRunId = ownerTask.parentRunId,
                    taskId = ownerTask.id,
                    generation = ownerTask.executionGeneration
                ),
                environment = subagentVerificationEnvironment,
                store = SubagentTaskAcceptanceStore(ownerTask.id),
                operationController = operationController,
                maxRepairAttempts = 2
            )
        } else {
            null
        }
        // 子代理开始输出最终结论文本（流式正文到达）时，把任务状态从 running 切到 outputting：
        // 让父 Agent 轮询时知道"工具调用已结束、只差最终文本"，不要再用长 sleep 空等。
        val outputtingCallbacks = ownerTaskId
            ?.takeIf { it.isNotBlank() }
            ?.let { taskId ->
                LocalAiStreamCallbacks(onContentChunk = { markSubagentOutputting(taskId) })
            }
        val modelCall: ModelCall = { messages, stopped ->
            requireCurrentCompanionMaterial()
            val currentMessages = currentCompanionMessages(messages)
            val callTools = toolExposure.visibleTools(messages)
            val recallRequest = recallGuard(ownerTaskId)?.let { guard -> kotlinx.coroutines.runBlocking {
                guard.prepare(ownerTaskId ?: "main", currentMessages, callTools,
                    activeModel.maxContextLength ?: 32000, activeModel.maxTokens ?: 4000)
            } }
            val requestMessages = (recallRequest?.messages ?: currentMessages).let {
                if (recallRequest?.mustAnswer == true) CompanionRecallFinal.finalMessages(it) else it
            }.map { if (session.companionMode) CompanionPromptLanguage.message(FusedReplyMemoryMapping.outbound(it, fusedMemoryRefs)) else CompanionRequestUsage.clean(it) }
            val requestTools = recallRequest?.tools ?: callTools
            val replyGuard = if (session.companionMode) CompanionReplyGuard(outputtingCallbacks,
                hold = recallRequest?.mustAnswer == true) else null
            val subagentStream = outputtingCallbacks?.let { replyGuard?.callbacks ?: it }
            if (stopped || subagentShouldStop() || (respectParentStop && generationController.isStopped)) {
                throw kotlinx.coroutines.CancellationException("子代理已停止")
            }
            val extra = buildMap<String, Any?> {
                activeModel.temperature?.let { put("temperature", it) }
                activeModel.maxTokens?.let { put("max_tokens", it) }
                activeModel.topP?.let { put("top_p", it) }
                if (requestTools.isNotEmpty()) put("tools", requestTools)
                putReasoningParams(this, reasoningEffort) { customReasoning }
            }
            val startedAt = System.currentTimeMillis()
            markAgentBudgetRequestDispatched()
            val rawResult = try {
                kotlinx.coroutines.runBlocking {
                    coordinator?.let { c ->
                        try {
                            val exec = c.execute(
                                models = modelQueue,
                                purpose = "agent",
                                requiredContextTokens = estimateLocalMessagesTokens(requestMessages)
                            ) { model -> chatOnceForGeneration(model, requestMessages, extra, subagentStream) }
                            exec.value.copy(
                                usedModelId = exec.model.id,
                                usedModelName = exec.model.name,
                                usedModelActualName = exec.model.model
                            )
                        } catch (e: FailoverAllFailedException) {
                            LocalAiResult("", error = e.message ?: "所有模型均失败")
                        }
                    } ?: aiClient.chatOnceWithFailover(
                        modelQueue,
                        requestMessages,
                        extra,
                        requestTag = session.id,
                        shouldStop = { generationController.isStopped || subagentShouldStop() },
                        streamCallbacks = subagentStream,
                        requiredContextTokens = estimateLocalMessagesTokens(requestMessages)
                    )
                }
            } finally {
                // 子代理模型输入不流式到 UI；无需 coalescer。
            }
            if (rawResult.error != null) {
                throw RuntimeException(rawResult.error)
            }
            val result = kotlinx.coroutines.runBlocking {
                CompanionRecallFinal.resolve(rawResult, recallRequest?.mustAnswer == true) {
                    callWithoutTools(modelQueue, CompanionRecallFinal.finalMessages(requestMessages), extra) {
                        generationController.isStopped || subagentShouldStop()
                    }
                }
            }
            replyGuard?.finish(result)
            recordSubagentModelUsage(requestMessages, result, (System.currentTimeMillis() - startedAt).toDouble())
            buildMap<String, Any> {
                val forcedFinal = false
                put("content", result.content)
                put("usage", result.usage)
                put("finish_reason", if (forcedFinal) "stop" else result.finishReason.ifBlank {
                    if (result.toolCalls.isNotEmpty()) "tool_calls" else "stop"
                })
                put("_model_id", result.usedModelId ?: activeModel.id)
                put("_model_name", result.usedModelName ?: activeModel.name)
                put("_model_actual_name", result.usedModelActualName ?: activeModel.model)
                // 本轮实际发生过的模型回退：工具循环按轮落库，消息详情据此展示回退记录。
                failoverEventsOf(result.failoverFailures).takeIf { it.isNotEmpty() }?.let {
                    put("_failover_events", it)
                }
                if (!forcedFinal && result.toolCalls.isNotEmpty()) put("tool_calls", result.toolCalls)
            }
        }
        val toolExecutor: suspend (Map<String, Any>, String, Int, List<Map<String, Any>>) -> Map<String, Any> =
            toolExecutor@{ toolCall, thinking, iteration, messages ->
                val name = (toolCall["name"] as? String) ?: ""
                @Suppress("UNCHECKED_CAST")
                var callArgs = (toolCall["arguments"] as? Map<String, Any>) ?: emptyMap()
                if (callArgs.isEmpty() && toolCall["arguments"] is String) {
                    callArgs = parseSubagentJsonArgs(toolCall["arguments"] as String)
                }
                val denied = AgentTaskCoordination.writeDeniedReason(
                    ownerTaskId?.let(SubagentTaskStore::get),
                    name,
                    callArgs,
                    subagentVerificationEnvironment.paths
                )
                if (denied != null) {
                    return@toolExecutor mapOf(
                        "success" to false,
                        "error" to denied,
                        "_operation_state" to AgentOperationStates.CANCELLED
                    )
                }
                // 把自己的任务 id 通过工具上下文传下去：
                // 子代理内部若再委派 subagent，深度按任务树累加（不再依赖实例计数器）。
                val context = buildMap<String, Any> {
                    put(
                        SESSION_ALLOWED_TOOL_NAMES_CONTEXT_KEY,
                        toolExposure.lastVisibleToolNames()
                    )
                    ownerTaskId?.takeIf { it.isNotBlank() }?.let {
                        put(SUBAGENT_TASK_CONTEXT_KEY, it)
                    }
                    (toolCall["id"] as? String)?.takeIf(String::isNotBlank)?.let {
                        put(AGENT_TOOL_CALL_ID_CONTEXT_KEY, it)
                    }
                    put(AGENT_TOOL_EXPOSURE_CONTEXT_KEY, toolExposure)
                    put(AGENT_TOOL_PERMISSION_CONTEXT_KEY, childToolAccess)
                }
                executeTool(name, callArgs, context).also { result ->
                    if (result["success"] == true && ownerTask != null && ownerTask.resourceVersions.isNotEmpty()) {
                        val targets = AgentTaskCoordination.inferredWriteTargets(
                            name, callArgs, subagentVerificationEnvironment.paths
                        ).filter { it in ownerTask.resourceVersions }
                        if (targets.isNotEmpty()) {
                            SubagentTaskStore.checkpointWrites(
                                ownerTask.id, ownerTask.executionGeneration,
                                AgentTaskCoordination.captureVersions(targets, subagentVerificationEnvironment),
                                ancestorGenerations
                            )
                        }
                    }
                }
            }
        // 子代理工具调用同样走 agent.tool.* Hook（payload.subagent = true 便于条件区分）
        val executor = hookExecutor
            ?: return SubagentDelegateScope(
                buildModelCall = { modelCall },
                toolExecutor = toolExecutor,
                budgetLedger = runBudgetLedger,
                budgetReservation = { messages ->
                    agentBudgetReservation(messages, toolExposure.visibleDefinitionTokens(messages))
                },
                contextInputOverheadTokens = estimateToolDefinitionsTokens(toolDefinitions),
                contextInputOverheadTokensProvider = { messages ->
                    toolExposure.visibleDefinitionTokens(messages)
                },
                operationController = operationController,
                taskAcceptance = taskAcceptance,
                progressMonitor = if (taskAcceptance != null) ProgressMonitor() else null
            )
        val agentToolBeforeHook: suspend (Map<String, Any>, Int) -> String? = { toolCall, iteration ->
            executor.triggerEvent(
                eventType = "agent.tool.before_call",
                conversationId = session.id,
                characterId = characterIdentity?.characterId,
                ctx = HookContext(
                    targetId = characterIdentity?.targetId ?: "local-user",
                    toolName = (toolCall["name"] as? String).orEmpty(),
                    toolArgs = normalizeAgentToolArguments(toolCall["arguments"]),
                    iteration = iteration,
                    subagent = true
                )
            ).blockReason
        }
        val agentToolAfterHook: suspend (Map<String, Any>, Map<String, Any>, Int) -> Unit = { toolCall, result, iteration ->
            executor.triggerEvent(
                eventType = "agent.tool.after_call",
                conversationId = session.id,
                characterId = characterIdentity?.characterId,
                ctx = HookContext(
                    targetId = characterIdentity?.targetId ?: "local-user",
                    toolName = (toolCall["name"] as? String).orEmpty(),
                    toolArgs = normalizeAgentToolArguments(toolCall["arguments"]),
                    toolResult = result,
                    iteration = iteration,
                    subagent = true
                )
            )
            Unit
        }
        return SubagentDelegateScope(
            buildModelCall = { modelCall },
            toolExecutor = toolExecutor,
            budgetLedger = runBudgetLedger,
            budgetReservation = { messages ->
                agentBudgetReservation(messages, toolExposure.visibleDefinitionTokens(messages))
            },
            contextInputOverheadTokens = estimateToolDefinitionsTokens(toolDefinitions),
            contextInputOverheadTokensProvider = { messages ->
                toolExposure.visibleDefinitionTokens(messages)
            },
            agentToolBeforeCall = agentToolBeforeHook,
            agentToolAfterCall = agentToolAfterHook,
            operationController = operationController,
            taskAcceptance = taskAcceptance,
            progressMonitor = if (taskAcceptance != null) ProgressMonitor() else null
        )
    }

    /**
     * 记录子代理单次模型调用的 Token 用量（内存统计 + SharedPreferences 明细）。
     *
     * 子代理的模型调用不经过主管线的回复落库路径（没有 assistant 消息可挂用量），
     * 此前这部分消耗完全不会被记录；这里对齐主对话的记账口径，用途标记为 subagent，
     * 归属当前会话，明细不关联消息 id。
     */
    private fun recordSubagentModelUsage(
        messages: List<Map<String, Any>>,
        result: LocalAiResult,
        durationMs: Double
    ) {
        val usage = runCatching {
            resolveLocalTokenUsage(result.usage, messages, result.content)
        }.getOrNull() ?: return
        if (usage.inputTokens <= 0 && usage.outputTokens <= 0) return
        val modelName = result.usedModelName ?: activeModel.name
        val actualModelName = result.usedModelActualName ?: activeModel.model
        val priceModel = modelQueue.firstOrNull { model ->
            model.model == actualModelName || model.name == modelName
        } ?: activeModel
        try {
            getGlobalTokenStatsManager().recordUsage(
                promptTokens = usage.inputTokens,
                completionTokens = usage.outputTokens,
                model = modelName,
                actualModel = actualModelName,
                sessionId = session.id,
                userId = "local-user",
                source = "chat",
                purpose = TokenStatsManager.PURPOSE_SUBAGENT,
                durationMs = durationMs,
                provider = priceModel.provider,
                inputPricePerMillion = priceModel.inputPrice,
                outputPricePerMillion = priceModel.outputPrice,
                cacheReadPricePerMillion = priceModel.cacheReadPrice,
                cacheWritePricePerMillion = priceModel.cacheWritePrice,
                cachedPromptTokens = usage.cachedInputTokens,
                cacheWriteTokens = usage.cacheWriteTokens
            )
        } catch (e: Exception) {
            com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_pcb_subagent_token_stats_failed, e.message)
        }
        try {
            onTokenRecorded?.invoke(
                session.id,
                "",
                modelName,
                actualModelName,
                usage.inputTokens,
                usage.outputTokens,
                com.nekobot.app.data.local.LocalRepository.nowIsoStatic(),
                TokenStatsManager.PURPOSE_SUBAGENT,
                usage.estimated,
                durationMs,
                null,
                priceModel.provider,
                priceModel.inputPrice,
                priceModel.outputPrice,
                usage.cachedInputTokens,
                usage.cacheWriteTokens,
                priceModel.cacheReadPrice,
                priceModel.cacheWritePrice
            )
        } catch (e: Exception) {
            com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_pcb_subagent_token_persist_failed, e.message)
        }
    }

    private fun parseSubagentJsonArgs(argsStr: String): Map<String, Any> {
        return try {
            @Suppress("UNCHECKED_CAST")
            com.google.gson.Gson().fromJson(argsStr, Map::class.java) as? Map<String, Any> ?: emptyMap()
        } catch (e: Exception) {
            emptyMap()
        }
    }
}

internal fun browserScreenshotNeedsVision(args: Map<String, Any>): Boolean {
    val action = args["action"]?.toString()?.trim()?.lowercase().orEmpty()
    val analyze = args["analyze"] as? Boolean
        ?: args["analyze"]?.toString()?.equals("true", ignoreCase = true)
        ?: false
    return action == "understand_screenshot" || (action == "screenshot" && analyze)
}

internal fun browserScreenshotVisionQuestion(args: Map<String, Any>): String =
    args["question"]?.toString()?.trim().orEmpty().ifBlank {
        "请分析当前浏览器截图，说明页面的主要视觉内容、图片、图表、布局，以及仅靠页面文本无法判断的信息。"
    }
