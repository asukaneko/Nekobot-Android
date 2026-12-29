package com.nekobot.app.data.local

import app.lianxu.independent.RoleLink
import app.lianxu.independent.LianxuModule
import com.nekobot.app.syncCompanionRoles
import com.nekobot.app.data.repository.Resource

import android.os.StatFs
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import com.nekobot.app.data.local.ai.AiOutputLanguage
import com.nekobot.app.data.local.ai.AiBalanceProviders
import com.nekobot.app.data.local.ai.AiBalanceQuery
import com.nekobot.app.data.local.ai.AiBalanceRecord
import com.nekobot.app.data.local.ai.AiBalanceSource
import com.nekobot.app.data.local.ai.AgentNoticeBus
import com.nekobot.app.data.local.ai.AgentWelcomeSuggestions
import com.nekobot.app.data.local.ai.buildAgentWakeUpMessage
import com.nekobot.app.data.local.ai.buildImagePromptRewriteMessages
import com.nekobot.app.data.local.ai.cleanRewrittenImagePrompt
import com.nekobot.app.data.local.ai.CustomToolSetModeRecord
import com.nekobot.app.data.local.ai.ToolSetMode
import com.nekobot.app.data.local.ai.ToolSetModeCatalog
import com.nekobot.app.data.local.ai.FailoverAllFailedException
import com.nekobot.app.data.local.ai.CharacterChatQueue
import com.nekobot.app.data.local.ai.CharacterQueueModel
import com.nekobot.app.data.local.ai.CharacterQueueSettings
import com.nekobot.app.data.local.ai.AgentRunStage
import com.nekobot.app.data.local.ai.AgentHarnessStorageFormat
import com.nekobot.app.data.local.ai.RoomAgentRunHistoryWriter
import com.nekobot.app.data.local.ai.AgentTaskAcceptanceController
import com.nekobot.app.data.local.ai.AgentTaskScope
import com.nekobot.app.data.local.ai.ProgressMonitor
import com.nekobot.app.data.local.ai.RoomAgentTaskContractStore
import com.nekobot.app.data.local.ai.WorkspaceTaskVerificationEnvironment
import com.nekobot.app.data.local.ai.liveToolHistory
import com.nekobot.app.data.local.ai.recoveredToolHistory
import com.nekobot.app.data.local.ai.toPersistedRecord
import com.nekobot.app.data.local.ai.AgentRunStatus
import com.nekobot.app.data.local.ai.FailoverCoordinator
import com.nekobot.app.data.local.ai.toolNameOf
import com.nekobot.app.data.local.ai.FailoverExecution
import com.nekobot.app.data.local.ai.FailoverHealthStore
import com.nekobot.app.data.local.ai.FailoverHttpException
import com.nekobot.app.data.local.ai.FailoverUsage
import com.nekobot.app.data.local.ai.FailoverUsageReader
import com.nekobot.app.data.local.ai.LocalAiClient
import com.nekobot.app.data.local.ai.LocalAiResult
import com.nekobot.app.data.local.ai.LocalAgentToolExecutor
import com.nekobot.app.data.local.ai.LocalBrowserTool
import com.nekobot.app.data.local.ai.LocalChatFailoverExecutor
import com.nekobot.app.data.local.ai.LocalContextTokenMessage
import com.nekobot.app.data.local.ai.LocalDbToolExecutor
import com.nekobot.app.data.local.ai.LocalGenerationController
import com.nekobot.app.data.local.ai.LocalSandboxCommandResult
import com.nekobot.app.data.local.ai.LocalSandboxStatus
import com.nekobot.app.data.local.ai.LocalLinuxSandboxCoordinator
import com.nekobot.app.data.local.ai.LocalMcpRuntime
import com.nekobot.app.data.local.ai.LocalPersistedTokenMessage
import com.nekobot.app.data.local.ai.LocalPromptBuilder
import com.nekobot.app.data.local.ai.terminal.LocalTerminalSession
import com.nekobot.app.data.local.ai.LocalProfileRepository
import com.nekobot.app.data.local.ai.LocalRelationshipRepository
import com.nekobot.app.data.local.ai.RealtimeAgentToolRuntime
import com.nekobot.app.data.local.ai.ModelPricingCatalog
import com.nekobot.app.data.local.ai.RelationshipState
import com.nekobot.app.data.local.ai.SmartModelMetric
import com.nekobot.app.data.local.ai.SmartModelRouter
import com.nekobot.app.data.local.ai.SmartRoutingBudgetNotifier
import com.nekobot.app.data.local.ai.SmartRoutingRequest
import com.nekobot.app.data.local.ai.AbTestSplitter
import com.nekobot.app.data.local.ai.RoutingDecisionLogger
import com.nekobot.app.data.local.ai.TokenStatsManager
import com.nekobot.app.data.local.ai.currentLocalContextTokens
import com.nekobot.app.data.local.ai.addLocalAgentBasePrompt
import com.nekobot.app.data.local.ai.addCharacterInheritanceBridgePrompt
import com.nekobot.app.data.local.ai.addAgentEnvPrompt
import com.nekobot.app.data.local.ai.addAgentImageCapabilityPrompt
import com.nekobot.app.data.local.ai.addAgentTodosPrompt
import com.nekobot.app.data.local.ai.addWorkspaceSetPrompt
import com.nekobot.app.data.local.ai.addAgentGoalPrompt
import com.nekobot.app.data.local.ai.addAgentSpecPrompt
import com.nekobot.app.data.local.ai.addGlobalAgentMemory
import com.nekobot.app.data.local.ai.buildLocalAgentToolDefinitions
import com.nekobot.app.data.local.ai.agentRecallToolIds
import com.nekobot.app.data.local.ai.buildLocalDbToolDefinitions
import com.nekobot.app.data.local.ai.buildLocalSkillToolDefinitions
import com.nekobot.app.data.local.ai.buildSubagentToolDefinitions
import com.nekobot.app.data.local.ai.buildContextUsageBreakdown
import com.nekobot.app.data.local.ai.completedAgentToolCallCount
import com.nekobot.app.data.local.ai.ContextUsageBreakdown
import com.nekobot.app.data.local.ai.ContextUsageMessageRow
import com.nekobot.app.data.local.ai.estimateToolDefinitionsTokens
import com.nekobot.app.data.local.ai.IncrementalExperienceArchiver
import com.nekobot.app.data.local.ai.LocalAiStreamCallbacks
import com.nekobot.app.data.local.ai.IncompleteMemoryStream
import com.nekobot.app.data.local.ai.CompanionMemoryStore
import com.nekobot.app.data.local.ai.CompanionMemoryPolicy
import com.nekobot.app.data.local.ai.usesCompanionMemory
import com.nekobot.app.data.local.ai.usesFusedCompanionMemory
import com.nekobot.app.data.local.ai.CONTEXT_USAGE_AGENT_OVERHEAD_TOKENS
import com.nekobot.app.data.local.ai.decodeThinkingCardsForUi
import com.nekobot.app.data.local.ai.mergeProgressCards
import com.nekobot.app.data.local.ai.boundAgentToolHistoryJson
import com.nekobot.app.data.local.ai.decodeToolCallHistory
import com.nekobot.app.data.local.ai.toolCallRecordsFromHistory
import com.nekobot.app.data.local.ai.LocalToolCallRecord
import com.nekobot.app.data.local.ai.estimateLocalTextTokens
import com.nekobot.app.data.local.ai.estimateLocalMessagesTokens
import com.nekobot.app.data.local.ai.estimateToolCallHistoryTokens
import com.nekobot.app.data.local.ai.localDbToolIds
import com.nekobot.app.data.local.ai.localSkillToolIds
import com.nekobot.app.data.local.ai.parseMcpToolName
import com.nekobot.app.data.local.ai.toPersistedProgressCard
import com.nekobot.app.data.local.ai.toRealtimeModelConfig
import com.nekobot.app.data.local.ai.reconcileLocalTokenUsageRecords
import com.nekobot.app.data.local.ai.relationshipStateFromInitial
import com.nekobot.app.data.local.ai.resolveLocalTokenUsage
import com.nekobot.app.data.local.ai.sessionRelationshipTargetId
import com.nekobot.app.data.local.automation.AutomationExecutionResult
import com.nekobot.app.data.local.automation.LocalAutomationScheduler
import com.nekobot.app.data.local.automation.LocalScheduleCalculator
import com.nekobot.app.data.local.knowledge.LocalKnowledgeManager
import com.nekobot.app.data.local.db.LocalAiModelEntity
import com.nekobot.app.data.local.db.LocalAgentRunEntity
import com.nekobot.app.data.local.oauth.LocalOAuthManager
import com.nekobot.app.data.repository.SessionImportResult
import com.nekobot.app.data.local.db.LocalApiKeyEntity
import com.nekobot.app.data.local.db.LocalFailoverHealthEntity
import com.nekobot.app.data.local.db.LocalCharacterEntity
import com.nekobot.app.data.local.db.LocalHookEntity
import com.nekobot.app.data.local.db.LocalMcpServerEntity
import com.nekobot.app.data.local.db.LocalMessageEntity
import com.nekobot.app.data.local.db.LocalMessageImageEntity
import com.nekobot.app.data.local.ai.ImageGenerationReference
import com.nekobot.app.data.local.db.LocalMessageFavoriteEntity
import com.nekobot.app.data.local.db.LocalMessageVariantEntity
import com.nekobot.app.data.local.db.LocalSessionEntity
import com.nekobot.app.data.local.db.LocalSkillEntity
import com.nekobot.app.data.local.db.LocalStickerEntity
import com.nekobot.app.data.local.db.LocalTaskEntity
import com.nekobot.app.data.local.db.LocalToolEntity
import com.nekobot.app.data.local.db.LocalWorkflowEntity
import com.nekobot.app.data.local.db.LocalWorldBookEntity
import com.nekobot.app.data.local.db.LocalWorldBookEntryEntity
import com.nekobot.app.data.local.db.LocalWorkspaceSetEntity
import com.nekobot.app.data.local.db.NekobotDatabase
import com.nekobot.app.data.model.ApiKey
import com.nekobot.app.data.model.ApiKeyRequest
import com.nekobot.app.data.model.ApiResult
import com.nekobot.app.data.model.AiModel
import com.nekobot.app.data.model.BindCharacterRequest
import com.nekobot.app.data.model.CharacterPreset
import com.nekobot.app.data.model.GreetingOption
import com.nekobot.app.data.model.GreetingProfileCodec
import com.nekobot.app.data.model.RoleplayScene
import com.nekobot.app.data.local.db.LocalStateSnapshotEntity
import com.nekobot.app.data.local.ai.CharacterState
import com.nekobot.app.data.local.ai.LocalCharacterStateRepository
import com.nekobot.app.data.model.RandomCharacterIdea
import com.nekobot.app.data.model.CreateSessionRequest
import com.nekobot.app.data.model.Hook
import com.nekobot.app.data.model.HookExecutionLog
import com.nekobot.app.data.model.HookRequest
import com.nekobot.app.data.model.McpServer
import com.nekobot.app.data.model.McpServerRequest
import com.nekobot.app.data.model.Message
import com.nekobot.app.data.model.MessagePage
import com.nekobot.app.data.model.parseMessageModelUsage
import com.nekobot.app.data.model.KnowledgeDocument
import com.nekobot.app.data.model.KnowledgeDocumentRequest
import com.nekobot.app.data.model.KnowledgeSearchRequest
import com.nekobot.app.data.model.KnowledgeSearchResult
import com.nekobot.app.data.model.KnowledgeStats
import com.nekobot.app.service.AgentForegroundService
import com.nekobot.app.data.model.MessageFavoriteRequest
import com.nekobot.app.data.model.RELATIONSHIP_STATE_SOURCE_INHERIT
import com.nekobot.app.data.model.RELATIONSHIP_STATE_SOURCE_INITIAL
import com.nekobot.app.data.model.Session
import com.nekobot.app.data.model.SessionCacheStats
import com.nekobot.app.data.model.Skill
import com.nekobot.app.data.model.SkillInstallRequest
import com.nekobot.app.data.model.SkillRequest
import com.nekobot.app.data.model.SkillZipExport
import com.nekobot.app.data.model.TaskItem
import com.nekobot.app.data.model.TaskRequest
import com.nekobot.app.data.model.ThinkingCard
import com.nekobot.app.data.model.ThinkingStep
import com.nekobot.app.data.model.WorkspaceSet
import com.nekobot.app.data.model.WorkspaceProject
import com.nekobot.app.data.model.ProjectOverview
import com.nekobot.app.data.model.SessionChatModel
import com.nekobot.app.data.model.SessionChatModels
import com.nekobot.app.data.model.withPrimary
import com.nekobot.app.data.model.TokenRankings
import com.nekobot.app.data.model.TokenStats
import com.nekobot.app.data.model.Tool
import com.nekobot.app.data.model.ToolRequest
import com.nekobot.app.data.model.TtsVoice
import com.nekobot.app.data.model.Workflow
import com.nekobot.app.data.model.WorkflowRequest
import com.nekobot.app.data.model.WorldBook
import com.nekobot.app.data.model.WorldBookEntry
import com.nekobot.app.data.remote.RealtimeEvent
import com.nekobot.app.ServiceContainer
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipInputStream
import com.nekobot.app.R

/** Agent 会话压缩摘要的持久化标记。 */
internal const val AGENT_CONTEXT_SUMMARY_SOURCE = "agent_context_summary"
internal const val AGENT_CONTEXT_SUMMARY_PREFIX = "【已压缩的 Agent 对话】"
private const val AGENT_CONTEXT_SUMMARY_SOURCE_SEPARATOR = ":"
private const val LEGACY_CONTEXT_SUMMARY_PREFIX = "【历史对话摘要】"
private const val AGENT_SUMMARY_MAX_CHARS = 2_000
private const val AGENT_SUMMARY_INPUT_OVERHEAD_TOKENS = 1_024
private const val AGENT_CONTEXT_MESSAGE_OVERHEAD_TOKENS = 8
private const val DEFAULT_AGENT_CONTEXT_TOKENS = 100_000
private const val UNINDEXED_HISTORY_NOTICE =
    "更早的历史尚未整理为摘要，或因原话被修改需要重新核对；原始消息仍在本会话，可使用记忆回查工具按需搜索。这里不代表旧事从未发生。"

/**
 * Agent 自动压缩的预算比例：达到模型窗口的 80% 即压缩，剩余 20% 留给模型输出。
 * 原实现在 100% 才触发，压缩请求自身就可能超窗口，工具循环也没有任何余量。
 */
private const val AGENT_CONTEXT_OUTPUT_RESERVE_RATIO = 0.8

/** 手动压缩的兜底阈值：消息数不足时，上下文占用超过该比例也允许压缩。 */
internal const val MANUAL_COMPRESSION_CONTEXT_RATIO = 0.10f

/**
 * 一轮请求里已经依次经过发送前钩子并持久化的用户消息。
 * 延迟回复会把多条气泡合并成一次 AI 请求，但这里仍保留每条用户消息及其 ID。
 */
internal data class PreparedUserMessageBatch(
    val outgoingMessages: List<String>,
    val savedMessages: List<Message>
) {
    val latestOutgoingMessage: String? get() = outgoingMessages.lastOrNull()
    val latestSavedMessage: Message? get() = savedMessages.lastOrNull()
    val protectedMessageIds: Set<String>
        get() = savedMessages.mapNotNullTo(linkedSetOf()) { it.id?.takeIf(String::isNotBlank) }
}

/** 每条用户消息恰好执行一次发送前钩子，再按原顺序逐条保存。 */
internal suspend fun prepareUserMessageBatch(
    messages: List<String>,
    beforeSend: suspend (String) -> String,
    persist: suspend (String) -> Message
): PreparedUserMessageBatch {
    val outgoing = messages.filter(String::isNotBlank).map { beforeSend(it) }
    return PreparedUserMessageBatch(
        outgoingMessages = outgoing,
        savedMessages = outgoing.map { persist(it) }
    )
}

/**
 * Agent 压缩摘要提示词：
 * 固定小节结构、要点式输出、保留确切路径/命令/报错，并附带滚动合并规则。
 */
private val AGENT_CONTEXT_SUMMARY_PROMPT = """
    你负责维护 Agent 的长期工作上下文。请把输入资料整理成结构化摘要，供另一个 Agent 继续工作。

    只输出摘要正文，不要输出 <template> 标签，不要提及“压缩/总结”过程。严格按下列 Markdown 结构与小节顺序输出，即使小节为空也要保留；用简短要点而不是段落；已知时应保留确切的文件路径、符号、命令、报错文本、URL 和标识符；总长度尽量控制在 2000 字以内。

    ## 目标
    - [用一两句话描述用户想完成什么]

    ## 重要细节
    - [约束与偏好、决定及原因、关键事实与假设、继续工作所需的确切上下文；没有写“（无）”]

    ## 工作状态
    ### 已完成
    - [已完成的工作、已验证的结论或改动；没有写“（无）”]

    ### 进行中
    - [当前正在做的工作、部分改动或排查状态；没有写“（无）”]

    ### 受阻
    - [阻塞项、失败的命令或未知点；没有写“（无）”]

    ## 下一步
    1. [立刻要做的具体动作；没有写“（无）”]
    2. [已知的后续动作；没有写“（无）”]

    ## 相关文件
    - [文件或目录路径: 为什么重要；没有写“（无）”]

    合并已有摘要与新历史时：
    - 目标、约束、用户指令、决定和并行任务即使在新历史中未出现也必须保留，只丢弃已完成且不再需要的内容；
    - 新历史比旧摘要更新，冲突时以新历史为准，并删除旧说法；
    - 已完成的“进行中”项移入“已完成”；受阻解除后如实更新，但保留继续工作仍需的细节；
    - 根据当前状态更新“目标”与“下一步”。
""".trimIndent()

/** Long-running character conversations need continuity rather than a task-only handoff. */
private val LONG_CONVERSATION_SUMMARY_PROMPT = """
    请持续维护同一条长期对话的上下文摘要。只依据提供的旧摘要和新历史，不推测遗漏细节。
    用简短要点分别记录：共同经历与可核对的时间线、双方稳定偏好和关系变化、
    当前话题及说话风格、仍待回应的事；如果曾执行工具任务，也保留必要的结论。
    新历史与旧摘要冲突时以新历史为准。不要复述将继续保留的近期原话。
    总长度控制在 2000 字以内；不确定的事标注不确定。
""".trimIndent()

/** 「新会话默认工具集」编辑时的占位会话 id：全局默认配置与会话无关。 */
private const val DEFAULT_TOOL_SET_ID = "__default__"

/** 兼容旧版 Agent 会话中未写入 source 的历史摘要。 */
internal fun LocalMessageEntity.isAgentContextSummary(): Boolean =
    role.equals("system", ignoreCase = true) && (
        source == AGENT_CONTEXT_SUMMARY_SOURCE ||
            source?.startsWith("$AGENT_CONTEXT_SUMMARY_SOURCE$AGENT_CONTEXT_SUMMARY_SOURCE_SEPARATOR") == true ||
            content.startsWith(AGENT_CONTEXT_SUMMARY_PREFIX) ||
            content.startsWith(LEGACY_CONTEXT_SUMMARY_PREFIX)
        )

internal fun LocalMessageEntity.agentContextSummaryBoundaryId(): String? =
    source
        ?.takeIf { it.startsWith("$AGENT_CONTEXT_SUMMARY_SOURCE$AGENT_CONTEXT_SUMMARY_SOURCE_SEPARATOR") }
        ?.removePrefix("$AGENT_CONTEXT_SUMMARY_SOURCE$AGENT_CONTEXT_SUMMARY_SOURCE_SEPARATOR")
        ?.takeIf(String::isNotBlank)

/** 返回实际发送给 Agent 的历史：摘要和压缩边界后的原始消息。 */
internal fun List<LocalMessageEntity>.agentContextWindow(): List<LocalMessageEntity> {
    val summary = asReversed().firstOrNull { it.isAgentContextSummary() }
        ?: return this
    val boundaryId = summary.agentContextSummaryBoundaryId() ?: return this
    val boundaryIndex = indexOfFirst { it.id == boundaryId }
    if (boundaryIndex < 0) return this
    return buildList(size - boundaryIndex) {
        add(summary)
        addAll(this@agentContextWindow.drop(boundaryIndex + 1).filterNot { it.isAgentContextSummary() })
    }
}

/**
 * 计算手动压缩应保留的最近消息数。
 *
 * 消息数充足（超过 [keepRecent] + [margin]）时按 [keepRecent] 保留；消息数不足时，
 * 只有上下文占用比例超过 [MANUAL_COMPRESSION_CONTEXT_RATIO]（少量超长消息把上下文顶高）
 * 才缩小保留窗口继续压缩，避免"对话过短"的提示掩盖高上下文占用。
 *
 * @param messageCount 参与压缩判定的消息数（普通会话为上下文消息总数，Agent 会话为窗口内非 system 消息数）
 * @param keepRecent 默认保留的最近消息数
 * @param contextUsageRatio 当前上下文占用比例（0-1），无法估算时传 0
 * @param margin 消息数充足判定在 [keepRecent] 之外要求的额外余量
 * @return 实际保留的最近消息数；-1 表示无需压缩
 */
internal fun resolveManualCompressionKeepCount(
    messageCount: Int,
    keepRecent: Int,
    contextUsageRatio: Float,
    margin: Int
): Int {
    if (messageCount > keepRecent + margin) return keepRecent
    if (contextUsageRatio <= MANUAL_COMPRESSION_CONTEXT_RATIO || messageCount < 2) return -1
    // 保留最近一半（至少 2 条），并确保至少有 1 条消息可被压缩。
    return minOf(keepRecent, maxOf(2, messageCount / 2)).coerceIn(1, messageCount - 1)
}

/** UI 只识别新版摘要，旧摘要会在下一次 Agent 压缩时自动迁移。 */
internal fun Message.isAgentContextSummary(): Boolean =
    role.equals("system", ignoreCase = true) &&
        (
            source?.startsWith("$AGENT_CONTEXT_SUMMARY_SOURCE$AGENT_CONTEXT_SUMMARY_SOURCE_SEPARATOR") == true ||
                displayContent.startsWith(AGENT_CONTEXT_SUMMARY_PREFIX) ||
                displayContent.startsWith(LEGACY_CONTEXT_SUMMARY_PREFIX)
        )

internal fun Message.agentContextSummaryBoundaryId(): String? =
    source
        ?.takeIf { it.startsWith("$AGENT_CONTEXT_SUMMARY_SOURCE$AGENT_CONTEXT_SUMMARY_SOURCE_SEPARATOR") }
        ?.removePrefix("$AGENT_CONTEXT_SUMMARY_SOURCE$AGENT_CONTEXT_SUMMARY_SOURCE_SEPARATOR")
        ?.takeIf(String::isNotBlank)

/**
 * 本地模式仓库：直接操作 Room + 调用 AI 接口。
 *
 * 对外提供与 [com.nekobot.app.data.repository.NekobotRepository] 接口一致的方法签名
 * （使用 [com.nekobot.app.data.repository.Resource] 包装），
 * 由 [com.nekobot.app.data.repository.UnifiedRepository] 按 mode 分发调用。
 *
 * 聊天流程：
 * 1. 保存用户消息 → 2. 加载角色卡+世界书 → 3. 构造 prompt → 4. 调用 AI 流式 →
 * 5. 边收 chunk 边推 Flow → 6. 流结束后保存 assistant 消息 → 7. 更新 session 元信息
 */
class LocalRepository(
    private val db: NekobotDatabase,
    private val aiClient: LocalAiClient = LocalAiClient(),
    private val appContext: android.content.Context? = null
) {
    /** 子代理后台任务属于当前档案仓库生命周期，切档/关闭时统一停止。 */
    private val subagentScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO
    )
    private val gson = Gson()
    internal fun problemDiagnosticCollector() = com.nekobot.app.data.local.diagnostics.ProblemDiagnosticCollector(
        db, requireNotNull(appContext) { "诊断导出需要本机应用环境" })
    private val workspaceRepository = LocalWorkspaceRepository(appContext)
    /** 每个仓库实例唯一；同名 profile 覆盖重建后，旧协程也无法通过 active 检查。 */
    private val plotStoryOwner = Any()
    private val sessionDao = db.sessionDao()
    internal val scenes = RoleplaySceneStore(db)
    internal val companionPrompts by lazy {
        CompanionPromptStore(db) { ServiceContainer.prefs.getCharacterThinkingSettings() }
    }
    private val sessionListStore = SessionListStore(sessionDao)
    private val messageDao = db.messageDao()
    private val historyCopyMutationLock = Mutex()
    private val workspaceSetMutationLock = Mutex()
    private val projectTools = ProjectToolDefaults()
    private val historyCopyExporter by lazy {
        appContext?.let { LocalWorkspaceHistoryExporter(it.filesDir, sessionDao, messageDao) }
    }
    private suspend fun invalidateHistoryCopy(sessionId: String) {
        historyCopyExporter?.invalidate(sessionId)
    }

    /** Manually refresh the bounded, read-only workspace copy; Room remains authoritative. */
    internal suspend fun rebuildWorkspaceHistoryCopy(
        sessionId: String,
        onProgress: ((Long) -> Unit)? = null
    ): HistoryExportResult = historyCopyMutationLock.withLock {
        (historyCopyExporter ?: error("本地工作区不可用")).rebuild(sessionId, onProgress)
    }
    private val recallReader by lazy { LocalAgentRecallReader(db) }
    private val messageVariantDao = db.messageVariantDao()
    private val messageImageDao = db.messageImageDao()
    private val stickerDao = db.stickerDao()
    private val agentRunDao = db.agentRunDao()
    private val agentToolMessageDao = db.agentToolMessageDao()
    private val characterDao = db.characterDao()
    private val worldBookDao = db.worldBookDao()
    private val aiModelDao = db.aiModelDao()
    private val achievementScopeId = "local:${db.dbName.removeSuffix(".db")}"
    val oauthManager = LocalOAuthManager(
        db.oauthAccountDao(),
        aiModelDao,
        filesDir = appContext?.filesDir
    )
    private val failoverHealthDao = db.failoverHealthDao()
    private val localExecAuthorizationManager =
        com.nekobot.app.data.local.ai.LocalExecAuthorizationManager(
            loadPersistedRules = { sessionId ->
                ServiceContainer.prefs.getSessionExecAllowRules(sessionId)
            },
            savePersistedRules = { sessionId, rules ->
                ServiceContainer.prefs.setSessionExecAllowRules(sessionId, rules)
            },
            loadPersistedYoloEnabled = { sessionId ->
                ServiceContainer.prefs.isSessionYoloEnabled(sessionId)
            },
            savePersistedYoloEnabled = { sessionId, enabled ->
                ServiceContainer.prefs.setSessionYoloEnabled(sessionId, enabled)
            }
        )
    /** 会话 Agent 工具集选择：大类 + 单工具可管理，按会话持久化。 */
    private val sessionToolRegistry =
        com.nekobot.app.data.local.ai.SessionToolRegistry(
            loadEnabled = { sessionId -> ServiceContainer.prefs.getSessionToolSet(sessionId) },
            saveEnabled = { sessionId, enabled -> ServiceContainer.prefs.setSessionToolSet(sessionId, enabled) },
            clearEnabled = { sessionId -> ServiceContainer.prefs.clearSessionToolSet(sessionId) },
            loadTouchedCategories = { sessionId ->
                ServiceContainer.prefs.getSessionTouchedToolCategories(sessionId)
            },
            saveTouchedCategories = { sessionId, touched ->
                ServiceContainer.prefs.setSessionTouchedToolCategories(sessionId, touched)
            },
            // 会话未单独自定义时回退到「新会话默认工具集」（Agent 设置里配置）。
            loadDefaultEnabled = { ServiceContainer.prefs.getDefaultSessionToolSet() },
            loadDefaultTouchedCategories = {
                ServiceContainer.prefs.getDefaultSessionTouchedToolCategories()
            },
            loadProjectMode = projectTools::get
        )
    /**
     * 「新会话默认工具集」编辑用注册表：复用会话级的大类/单工具语义，
     * 只是把读写指向全局默认配置（会话 id 无意义，用 [DEFAULT_TOOL_SET_ID] 占位）。
     */
    private val defaultToolSetRegistry =
        com.nekobot.app.data.local.ai.SessionToolRegistry(
            loadEnabled = { ServiceContainer.prefs.getDefaultSessionToolSet() },
            saveEnabled = { _, enabled -> ServiceContainer.prefs.setDefaultSessionToolSet(enabled) },
            clearEnabled = { ServiceContainer.prefs.clearDefaultSessionToolSet() },
            loadTouchedCategories = {
                ServiceContainer.prefs.getDefaultSessionTouchedToolCategories()
            },
            saveTouchedCategories = { _, touched ->
                ServiceContainer.prefs.setDefaultSessionTouchedToolCategories(touched)
            }
        )
    /** ask_user_question 提问等待管理器：AI 提问后挂起，UI 回答后 resolve。 */
    private val askUserQuestionManager =
        com.nekobot.app.data.local.ai.LocalAskUserQuestionManager()
    /**
     * 第三方插件安装确认等待管理器：Agent 通过 plugin_use install_zip 安装工作区
     * ZIP 插件时在此挂起，用户在第三方插件同意弹窗中勾选权限并确认后才继续。
     * 与命令授权不同：不可记忆、不受 YOLO 影响。
     */
    private val pluginInstallConfirmationManager =
        com.nekobot.app.data.local.ai.LocalPluginInstallConfirmationManager()
    /** stdio MCP 在本地 Alpine 沙盒内运行，因此需要 app 上下文。 */
    private val localMcpRuntime = LocalMcpRuntime(appContext)
    private val mcpAutoConnectRunning = AtomicBoolean(false)
    @Volatile
    private var cachedMcpAgentTools: List<Map<String, Any>> = emptyList()
    private val localBrowserTools = ConcurrentHashMap<String, LocalBrowserTool>()
    private val localSkillStorage = appContext?.filesDir
        ?.let { LocalSkillStorage(File(it, "skills")) }
    private val skillPackageDownloader = SkillPackageDownloader()
    private val localJmRankingClient by lazy { LocalJmRankingClient() }
    private val localNovelClient by lazy { LocalNovelClient() }
    private val automationScheduler = appContext?.let {
        LocalAutomationScheduler(it, db.dbName.removeSuffix(".db"))
    }
    private val knowledgeManager by lazy { LocalKnowledgeManager(db, aiClient) }
    private val messageSearchIndex by lazy { LocalMessageSearchIndex(db) }
    private val agentMemoryStore = ServiceContainer.globalAgentMemory
    private val capabilityStore by lazy {
        appContext?.let { com.nekobot.app.data.local.ai.ModelCapabilityReportStore(
            java.io.File(it.filesDir, "model-capabilities"), db.openHelper.databaseName.orEmpty()) }
    }

    fun modelCapabilityReport(modelId: String) = capabilityStore?.read(modelId)
    fun cancelModelCapabilityProbe(requestTag: String) = aiClient.cancelRequests(requestTag)
    suspend fun probeModelCapabilities(model: LocalAiModelEntity, requestTag: String,
        onProgress: (com.nekobot.app.data.local.ai.ModelCapabilityResult) -> Unit) = withContext(Dispatchers.IO) {
        val report = com.nekobot.app.data.local.ai.ModelCapabilityProber(aiClient).run(model, requestTag, onProgress) { result ->
            recordSecondaryTokenUsage("model_test", model.name, model.model,
                result.usage["prompt"] ?: 0, result.usage["completion"] ?: 0)
        }
        val current = aiModelDao.getById(model.id)
        if (current != null && com.nekobot.app.data.local.ai.capabilityFingerprint(current) == report.fingerprint)
            capabilityStore?.write(report)
        report
    }

    internal fun observeCompanionExamples(sessionId: String) = db.companionExamplesDao().observe(sessionId).map {
        if (it?.state == "selecting") com.nekobot.app.data.local.ai.CompanionExamplesStore(db).recoverInterrupted(sessionId)
        it
    }
    internal suspend fun companionExamples(sessionId: String): com.nekobot.app.data.local.db.CompanionExamplesEntity? {
        com.nekobot.app.data.local.ai.CompanionExamplesStore(db).recoverInterrupted(sessionId)
        return db.companionExamplesDao().get(sessionId)
    }
    internal suspend fun saveCompanionExamples(sessionId: String, pairs: List<com.nekobot.app.data.local.ai.CompanionExample>) =
        com.nekobot.app.data.local.ai.CompanionExamplesStore(db).save(sessionId, pairs)
    internal suspend fun declineCompanionExamples(sessionId: String) =
        com.nekobot.app.data.local.ai.CompanionExamplesStore(db).decline(sessionId)
    internal suspend fun selectCompanionExamples(sessionId: String) = withContext(Dispatchers.IO) {
        com.nekobot.app.data.local.ai.CompanionExamplesStore(db).select(sessionId) { system, input ->
            // 复用该角色聊天队列的当前首选模型；不另选模型，不做补正/故障转移二次调用。
            val model = requireNotNull(routedChatQueue(sessionId, input).firstOrNull()) { "请先为角色配置聊天模型。" }
            val messages = listOf(mapOf<String, Any>("role" to "system", "content" to system), mapOf("role" to "user", "content" to input))
            require(estimateLocalMessagesTokens(messages) + (model.maxTokens ?: 4000) <= (model.maxContextLength ?: 32000)) { "候选对话超过聊天模型容量，请手动添加示例。" }
            val result = aiClient.chatOnce(model, messages, requestTag = "companion-examples:$sessionId")
            require(result.error == null) { "挑选示例未完成，可在角色卡手动添加。" }
            // 挑选在应用级协程中执行；用户切换聊天后仍归属原会话。
            appendTokenUsageRecord(sessionId = sessionId, model = model.name, actualModel = model.model,
                inputTokens = result.usage["prompt"] ?: 0, outputTokens = result.usage["completion"] ?: 0,
                timestamp = nowIsoTimestamp(), source = "dialogue_examples", purpose = TokenStatsManager.PURPOSE_UTILITY)
            requireCompanionConversionContent(result)
        }
    }

    fun readGlobalAgentMemory() = agentMemoryStore.read()
    fun globalAgentMemoryVersions() = agentMemoryStore.versions()
    fun saveGlobalAgentMemory(content: String, expected: String) = agentMemoryStore.replace(content, expected)
    fun restoreGlobalAgentMemoryVersion(id: String, expected: String) = agentMemoryStore.restoreVersion(id, expected)
    fun undoGlobalAgentMemory(expected: String) = agentMemoryStore.undo(expected)
    /** 路由决策日志记录器 */
    val routingDecisionLogger by lazy { RoutingDecisionLogger(db) }
    /** A/B 测试分流器 */
    private val abTestSplitter by lazy {
        AbTestSplitter { ServiceContainer.prefs.getAbTestConfig() }
    }
    private val runningTaskIds = ConcurrentHashMap.newKeySet<String>()
    private val runningWorkflowIds = ConcurrentHashMap.newKeySet<String>()
    /**
     * 判定“已存执行时间点是否过期”的宽限期（分钟）。
     * 过期不超过该值的触发点仍按原时间补跑，超过则重新计算下一次时间。
     */
    private val OVERDUE_GRACE_MINUTES = 10L
    /**
     * 轻小说搜索的会话级状态：`/findbook`、`/fa` 写入；`/select`、`/info` 读取。
     *
     * 与原仓库 `temp_selections[user_id]` + `api_book[user_id]` 等价，但按 sessionId 隔离。
     */
    private val localNovelSearchStates = ConcurrentHashMap<String, LocalNovelSearchState>()

    // ==================== 故障转移协调器（持久化健康状态 + token 限额）====================

    /** Room DAO 适配器：将 [FailoverHealthDao] 暴露为 [FailoverHealthStore] */
    private val failoverHealthStore: FailoverHealthStore by lazy { RoomFailoverHealthStore(failoverHealthDao) }

    /** 聚合每个模型的日/周 token 用量供 [FailoverCoordinator] 限额检查。 */
    private val failoverUsageReader: FailoverUsageReader by lazy {
        ReconciledFailoverUsageReader(::readTokenUsageRecordsReconciled) { id ->
            // records 中存储的是 model 名（如 "gpt-4o"），需要把 modelId (UUID) 解析为对应的 model 名
            aiModelDao.getById(id)?.model
        }
    }

    /** 通用故障转移协调器：按 priority 顺序尝试模型，自动跳过冷却中/超限额的模型 */
    val failoverCoordinator: FailoverCoordinator by lazy {
        FailoverCoordinator(failoverHealthStore, failoverUsageReader)
    }

    /**
     * 取指定 purpose 的故障转移队列：所有启用模型按 (priority, createdAt) 升序排序。
     * P0 在前，作为首选模型；其余作为故障转移备选。
     */
    private suspend fun queueFor(purpose: String): List<LocalAiModelEntity> =
        aiModelDao.listByPurpose(purpose)
            .sortedWith(compareBy(LocalAiModelEntity::priority, LocalAiModelEntity::createdAt))

    /** 仅绑定配置ID；不复制密钥、不写全局active/priority，也不扩展明确选择的候选范围。 */
    private suspend fun characterChatQueue(characterId: String?): List<LocalAiModelEntity>? {
        if (characterId == null) return null
        val character = characterDao.getById(characterId) ?: return null
        return CharacterChatQueue.resolve(character.chatModelQueue, aiModelDao.listAll())
    }

    internal suspend fun characterQueueSettings(id: String): CharacterQueueSettings = withContext(Dispatchers.IO) {
        val character = requireNotNull(characterDao.getById(id)) { ServiceContainer.getString(R.string.single_role_error_character_gone) }
        val ids = runCatching { CharacterChatQueue.ids(character.chatModelQueue) }
        CharacterQueueSettings(character.name, ids.getOrElse { emptyList() },
            aiModelDao.listAll().map { CharacterQueueModel(it.id, it.name, CharacterChatQueue.providerLabel(it), it.model, it.enabled, it.purpose == "chat") },
            queueFor("chat").map { it.id }, ids.exceptionOrNull()?.message)
    }

    internal suspend fun saveCharacterQueue(id: String, ids: List<String>?) = withContext(Dispatchers.IO) {
        db.withTransaction {
            val character = requireNotNull(characterDao.getById(id)) { ServiceContainer.getString(R.string.single_role_error_character_gone) }
            val oldIds = runCatching { CharacterChatQueue.ids(character.chatModelQueue) }.getOrNull().orEmpty()
            val available = aiModelDao.listAll().filter { it.enabled && it.purpose == "chat" }.map { it.id }.toSet()
            require(ids == null || ids.all { it in available || it in oldIds }) { ServiceContainer.getString(R.string.single_role_error_models_changed) }
            check(characterDao.updateChatModelQueue(id, CharacterChatQueue.encode(ids)) == 1) { ServiceContainer.getString(R.string.single_role_error_queue_not_saved) }
        }
    }

    private data class RoutedChatPlan(
        val models: List<LocalAiModelEntity>,
        val routingDecisionId: String? = null
    )

    private suspend fun routedChatQueue(
        sessionId: String,
        prompt: String,
        attachments: List<Map<String, Any>> = emptyList(),
        sessionModeOverride: String? = null
    ): List<LocalAiModelEntity> = routedChatPlan(
        sessionId = sessionId,
        prompt = prompt,
        attachments = attachments,
        sessionModeOverride = sessionModeOverride
    ).models

    private suspend fun routedChatPlan(
        sessionId: String,
        prompt: String,
        attachments: List<Map<String, Any>> = emptyList(),
        sessionModeOverride: String? = null
    ): RoutedChatPlan {
        val session = sessionId.takeIf(String::isNotBlank)?.let { sessionDao.getById(it) }
        // 辅助任务有自己的配置语义，不能借共享 currentSessionId 误用另一个角色的聊天队列。
        if (sessionModeOverride != "utility" && !session?.sessionMode.equals("group", ignoreCase = true)) {
            characterChatQueue(session?.characterId)?.let { return RoutedChatPlan(it) }
        }
        val models = queueFor("chat")
        val routingPrefs = ServiceContainer.prefs
        val sessionOrder = preferredChatOrder(session, models, routingPrefs.getSessionChatModelOrder(sessionId, db.dbName))
        if (sessionModeOverride != "utility" && models.any { it.id in sessionOrder }) {
            return RoutedChatPlan(
                com.nekobot.app.data.local.ai.applySessionModelOrder(models, sessionOrder)
            )
        }
        if (!routingPrefs.smartRoutingEnabled || models.size <= 1) return RoutedChatPlan(models)

        val contextTokens = sessionId.takeIf(String::isNotBlank)
            ?.let { id ->
                if (session?.longConversationEnabled == true) ensureLongConversationBoundary(id)
                val messages = if (session?.usesCompanionMemory() == true) {
                    listAiContextMessages(id)
                } else if (session?.sessionMode.equals("agent", ignoreCase = true)) {
                    messageDao.listAgentRowsWithBoundary(
                        id,
                        strictBoundary = session?.longConversationEnabled == true
                    )
                } else {
                    messageDao.listBySession(id)
                }
                estimateLocalAiContextTokens(
                    if (session?.sessionMode.equals("agent", ignoreCase = true)) {
                        messages.agentContextWindow()
                    } else {
                        messages
                    }
                )
            }
            ?: 0
        val records = readTokenUsageRecordsReconciled().takeLast(1_000)
        val healthByModel = failoverHealthDao.listAll().associateBy { it.modelId }
        val nowMs = System.currentTimeMillis()
        val today = LocalDate.now().toString()
        val metrics = models.associate { model ->
            val samples = records.filter { record ->
                val actual = record.get("actual_model")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                val display = record.get("model")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                actual == model.model || display == model.name
            }.takeLast(30)
            val health = healthByModel[model.id]
            model.id to SmartModelMetric(
                averageTtftMs = samples.mapNotNull { record ->
                    record.get("ttft_ms")?.takeIf { !it.isJsonNull }?.asDouble
                }.takeIf { it.isNotEmpty() }?.average(),
                averageDurationMs = samples.mapNotNull { record ->
                    record.get("duration_ms")?.takeIf { !it.isJsonNull }?.asDouble
                }.takeIf { it.isNotEmpty() }?.average(),
                recentRequests = samples.size,
                consecutiveFailures = health?.consecutiveFailures ?: 0,
                dailyFailures = health?.dailyFailures
                    ?.takeIf { health.dailyFailuresDate == today }
                    ?: 0,
                coolingDown = (health?.cooldownUntilMs ?: 0L) > nowMs
            )
        }
        val modelsByActual = models.associateBy { it.model }
        val modelsByDisplay = models.associateBy { it.name }
        val spentToday = records.asSequence()
            .filter { record ->
                record.get("date")?.takeIf { !it.isJsonNull }?.asString == today
            }
            .sumOf { record ->
                val actual = record.get("actual_model")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                val display = record.get("model")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                val model = modelsByActual[actual] ?: modelsByDisplay[display]
                if (model == null) {
                    0.0
                } else {
                    val input = record.get("input_tokens")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
                    val output = record.get("output_tokens")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
                    val cached = record.get("cached_input_tokens")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
                    val cacheWrite = record.get("cache_write_tokens")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
                    val prices = ModelPricingCatalog.resolveModelPrices(
                        modelName = model.model,
                        provider = model.provider,
                        inputPrice = model.inputPrice,
                        outputPrice = model.outputPrice,
                        cacheReadPrice = model.cacheReadPrice,
                        cacheWritePrice = model.cacheWritePrice
                    )
                    // 命中缓存的输入按缓存价计费，预算统计与实际账单口径一致
                    ModelPricingCatalog.estimateCostUsd(
                        inputTokens = input,
                        outputTokens = output,
                        cachedInputTokens = cached,
                        cacheWriteTokens = cacheWrite,
                        prices = prices
                    )
                }
            }
        val budget = routingPrefs.smartRoutingDailyBudgetUsd
        appContext?.let { context ->
            SmartRoutingBudgetNotifier.notifyIfNeeded(context, routingPrefs, spentToday, budget)
        }
        val routingRequest = SmartRoutingRequest(
            promptChars = prompt.length,
            estimatedContextTokens = contextTokens + (prompt.length + 2) / 3,
            sessionMode = sessionModeOverride ?: session?.sessionMode ?: "character",
            hasAttachments = attachments.isNotEmpty(),
            dailyBudgetUsd = budget,
            dailySpentUsd = spentToday
        )
        val scores = SmartModelRouter.scoreDetailed(models, routingRequest, metrics)
        val routed = scores.map { it.model }

        // A/B 测试分流：强制使用指定模型作为首选
        val abConfig = routingPrefs.getAbTestConfig()
        val abForcedModelId = abTestSplitter.resolveModelId(sessionId)
        val finalQueue = if (abForcedModelId != null) {
            val forced = models.find { it.id == abForcedModelId }
            if (forced != null) listOf(forced) + routed.filter { it.id != abForcedModelId } else routed
        } else {
            routed
        }

        // 记录路由决策
        val selectedId = finalQueue.firstOrNull()?.id ?: routed.firstOrNull()?.id ?: ""
        val estimatedCost = runCatching {
            val selectedModel = finalQueue.firstOrNull() ?: routed.firstOrNull()
            if (selectedModel != null) {
                val prices = ModelPricingCatalog.resolvePrices(
                    modelName = selectedModel.model,
                    provider = selectedModel.provider,
                    inputPrice = selectedModel.inputPrice,
                    outputPrice = selectedModel.outputPrice
                )
                val estInput = routingRequest.estimatedContextTokens.toLong()
                val estOutput = 1500L
                estInput / 1_000_000.0 * (prices.first ?: 0.0) +
                    estOutput / 1_000_000.0 * (prices.second ?: 0.0)
            } else 0.0
        }.getOrDefault(0.0)

        val routingDecisionId = runCatching {
            routingDecisionLogger.log(
                request = routingRequest,
                candidates = scores,
                selectedId = selectedId,
                sessionId = sessionId.ifBlank { "unknown" },
                estimatedCostUsd = estimatedCost,
                abTestConfig = if (abForcedModelId != null) abConfig else null
            )
        }.getOrNull()

        return RoutedChatPlan(finalQueue, routingDecisionId)
    }

    /**
     * 所有本地非流式文本生成任务的统一入口。
     *
     * 使用 purpose=chat 的完整故障转移队列，而不是单独读取 active 模型。这样角色卡、
     * 世界书、工作流、自动记忆等辅助任务也会遵守冷却、token 限额和超时策略。
     *
     * @param failoverPurpose 故障转移超时口径。压缩长历史等慢请求传 `compression`，
     *   避免沿用普通聊天 120 秒上限导致总结被中途判失败。
     */
    private suspend fun executeChatOnceViaQueue(
        messages: List<Map<String, Any>>,
        extra: Map<String, Any?> = emptyMap(),
        requestTag: String? = null,
        failoverPurpose: String = "chat",
        streamCallbacks: LocalAiStreamCallbacks? = null,
        shouldStop: (() -> Boolean)? = null
    ): FailoverExecution<LocalAiResult> {
        val routingPrompt = messages.joinToString("\n") { it["content"]?.toString().orEmpty() }
        val routePlan = routedChatPlan(
            sessionId = requestTag ?: currentSessionId,
            prompt = routingPrompt,
            sessionModeOverride = "utility"
        )
        val queue = routePlan.models
        if (queue.isEmpty()) {
            throw IllegalStateException("未配置可用的聊天模型，请在故障转移队列中启用 purpose=chat 的模型")
        }
        val execution = try {
            failoverCoordinator.execute(
                models = queue,
                purpose = failoverPurpose,
                requiredContextTokens = estimateLocalMessagesTokens(messages)
            ) { model ->
                if (shouldStop?.invoke() == true) throw CancellationException("用户停止总结记忆")
                val result = aiClient.chatOnce(model, messages, extra, requestTag, streamCallbacks = streamCallbacks)
                if (shouldStop?.invoke() == true) throw CancellationException("用户停止总结记忆")
                result.error?.let { error ->
                    throw FailoverHttpException(result.statusCode, error)
                }
                result
            }
        } catch (error: FailoverAllFailedException) {
            updateRoutingDecision(
                logId = routePlan.routingDecisionId,
                actualCostUsd = 0.0,
                actualDurationMs = 0L,
                actualTtftMs = 0L,
                success = false,
                failureReason = error.failures.joinToString("；") { failure ->
                    "${failure.modelId}: ${failure.message}"
                }.ifBlank { error.message }
            )
            throw error
        }
        updateRoutingDecision(
            logId = routePlan.routingDecisionId,
            actualCostUsd = actualCostUsd(execution.model, execution.value.usage),
            actualDurationMs = execution.actualDurationMs ?: 0L,
            actualTtftMs = execution.actualDurationMs ?: 0L,
            success = true,
            failureReason = execution.failures
                .takeIf { it.isNotEmpty() }
                ?.joinToString("；") { failure -> "故障转移 ${failure.modelId}: ${failure.message}" }
        )
        return execution.copy(
            routingDecisionId = routePlan.routingDecisionId,
            value = execution.value.copy(
                usedModelId = execution.model.id,
                usedModelName = execution.model.name,
                usedModelActualName = execution.model.model
            )
        )
    }

    private suspend fun updateRoutingDecision(
        logId: String?,
        actualCostUsd: Double,
        actualDurationMs: Long,
        actualTtftMs: Long,
        success: Boolean,
        failureReason: String?
    ) {
        logId ?: return
        runCatching {
            routingDecisionLogger.updateActualResult(
                logId = logId,
                actualCostUsd = actualCostUsd,
                actualDurationMs = actualDurationMs,
                actualTtftMs = actualTtftMs,
                success = success,
                failureReason = failureReason
            )
        }
    }

    private fun actualCostUsd(
        model: LocalAiModelEntity,
        usage: Map<String, Int>
    ): Double {
        val input = usage["prompt_tokens"] ?: usage["input_tokens"] ?: usage["prompt"] ?: 0
        val output = usage["completion_tokens"] ?: usage["output_tokens"] ?: usage["completion"] ?: 0
        val cached = usage[com.nekobot.app.data.local.ai.LocalModelUsage.KEY_CACHED_PROMPT] ?: 0
        val cacheWrite = usage[com.nekobot.app.data.local.ai.LocalModelUsage.KEY_CACHE_WRITE] ?: 0
        val prices = ModelPricingCatalog.resolveModelPrices(
            modelName = model.model,
            provider = model.provider,
            inputPrice = model.inputPrice,
            outputPrice = model.outputPrice,
            cacheReadPrice = model.cacheReadPrice,
            cacheWritePrice = model.cacheWritePrice
        )
        // 命中缓存的输入按缓存价计费，不再按输入价全额计
        return ModelPricingCatalog.estimateCostUsd(
            inputTokens = input.toLong(),
            outputTokens = output.toLong(),
            cachedInputTokens = cached.toLong(),
            cacheWriteTokens = cacheWrite.toLong(),
            prices = prices
        )
    }

    /** 提供给自动状态、记忆、剧情选项等后台辅助任务的同一故障转移执行器。 */
    private val chatFailoverExecutor: LocalChatFailoverExecutor by lazy {
        LocalChatFailoverExecutor { messages -> executeChatOnceViaQueue(messages) }
    }

    /**
     * 插件 AI 调用：走「聊天功能模型」的完整故障转移队列做单次非流式生成。
     *
     * 与自动记忆、剧情选项等辅助任务共用 [executeChatOnceViaQueue]：同样遵守队列顺序、
     * 模型冷却、token 限额与超时策略；插件不能自选模型，队列本身就是白名单。
     */
    suspend fun pluginAiComplete(
        messages: List<Map<String, Any>>,
        maxTokens: Int,
        temperature: Double?,
        pluginId: String,
        sessionId: String? = null
    ): PluginAiCompletion {
        val extra = buildMap<String, Any?> {
            put("max_tokens", maxTokens)
            temperature?.let { put("temperature", it) }
        }
        val execution = executeChatOnceViaQueue(
            messages = messages,
            extra = extra,
            requestTag = sessionId?.takeIf { it.isNotBlank() } ?: "plugin:$pluginId"
        )
        val usage = execution.value.usage
        val input = usage["prompt_tokens"] ?: usage["input_tokens"] ?: usage["prompt"] ?: 0
        val output = usage["completion_tokens"] ?: usage["output_tokens"] ?: usage["completion"] ?: 0
        recordFailoverTokenUsage(execution, source = "plugin:$pluginId", purpose = "plugin")
        return PluginAiCompletion(
            content = execution.value.content,
            modelName = execution.value.usedModelName ?: execution.model.name,
            inputTokens = input,
            outputTokens = output
        )
    }

    /**
     * 记录通过故障转移实际成功模型产生的 token 用量。
     *
     * @param sessionId 归属会话；辅助任务（问候、翻译等）不属于任何会话时应传空串，
     * 否则会污染上一个聊天会话的用量与会话缓存统计。
     */
    private fun recordFailoverTokenUsage(
        execution: FailoverExecution<LocalAiResult>,
        source: String,
        purpose: String,
        sessionId: String = currentSessionId
    ) {
        val usage = execution.value.usage
        if (usage.isEmpty()) return
        val input = usage["prompt_tokens"] ?: usage["input_tokens"] ?: usage["prompt"] ?: 0
        val output = usage["completion_tokens"] ?: usage["output_tokens"] ?: usage["completion"] ?: 0
        if (input <= 0 && output <= 0) return
        appendTokenUsageRecord(
            sessionId = sessionId,
            model = execution.model.name,
            actualModel = execution.model.model,
            inputTokens = input,
            outputTokens = output,
            timestamp = nowIsoTimestamp(),
            source = source,
            purpose = purpose
        )
    }

    init {
        com.nekobot.app.data.local.ai.SubagentTaskStore.bind(db.localSubagentTaskDao())
        // 启动阶段恢复中断态子代理卡片：任何异常都只记日志，不允许阻断 LocalRepository 初始化
        // （初始化在 Application.onCreate 主线程执行，异常会让应用直接无法启动）。
        runCatching {
            com.nekobot.app.data.local.ai.SubagentTaskStore.all()
                .filter { it.status == com.nekobot.app.data.local.ai.SubagentTaskStatus.INTERRUPTED }
                .forEach { task ->
                    persistAgentProgressCard(
                        sessionId = task.sessionId,
                        card = ThinkingCard(
                            id = task.id,
                            content = "⏸ 子代理已中断: ${task.description}",
                            steps = task.steps,
                            isComplete = true,
                            isAgent = true,
                            timestamp = nowIsoStatic(),
                            parentMessageId = task.parentMessageId,
                            subagentStatus = "interrupted",
                            subagentBackground = task.runInBackground,
                            subagentPrompt = task.prompt,
                            subagentResult = task.result.takeIf { it.isNotBlank() }
                        )
                    )
                }
        }.onFailure { error ->
            LocalLogger.w(TAG, "恢复中断态子代理卡片失败，已跳过：${error.message}", error)
        }
        aiClient.setOAuthCredentialResolver(oauthManager::resolveCredential)
        appContext?.let { context ->
            LocalPlotStoryStore.activateProfile(db.dbName, plotStoryOwner) {
                val manager = com.nekobot.app.data.local.ai.getGlobalPlotGraphManager()
                manager.clear()
                val savedGraph = LocalPlotStoryStore.loadGraph(context, db.dbName)
                if (!savedGraph.isNullOrBlank()) manager.fromJson(savedGraph)
            }
        }
    }

    /**
     * 构造完成后接入“后台任务通知 → 会话唤醒”钩子。
     *
     * 不能在构造期间注册：注册后立刻补发积压通知（[SubagentTaskStore.wakePendingNotices]）
     * 会在本实例字段初始化完成前就触发回调，读到空字段并抛 NPE（切档时旧通知仍会补发）。
     * 因此由 [ServiceContainer] 在实例可用后再调用一次。
     */
    fun attachAgentNoticeWakeUp() {
        // 仓库实例重建（切库）时新实例覆盖旧钩子。
        AgentNoticeBus.onNoticePublished = { sessionId -> onAgentNoticePublished(sessionId) }
        com.nekobot.app.data.local.ai.SubagentTaskStore.wakePendingNotices()
    }

    /** 将本地故事图整体持久化，保证重启应用后节点、边和当前分支仍可恢复。 */
    fun persistPlotGraph() {
        appContext?.let { context ->
            // 切库前创建的后台任务即使迟到，也不能把新 profile 的全局图谱写回旧 scope。
            LocalPlotStoryStore.runIfActiveProfile(db.dbName, plotStoryOwner) {
                check(LocalPlotStoryStore.persistGraph(context, db.dbName, synchronous = true)) {
                    "无法保存故事地图"
                }
            }
        }
    }

    /** 与 profile 激活/重载互斥地修改全局故事图，防止切库时迟到任务污染新 scope。 */
    private fun mutateActivePlotGraph(
        action: (com.nekobot.app.data.local.ai.PlotGraphManager) -> Unit
    ): Boolean = LocalPlotStoryStore.runIfActiveProfile(db.dbName, plotStoryOwner) {
        action(com.nekobot.app.data.local.ai.getGlobalPlotGraphManager())
    }

    /** 原子选择剧情选项并持久化；inactive owner 返回 false 且不接触全局图谱。 */
    fun selectPlotChoice(choiceId: String): Boolean {
        var selected = false
        mutateActivePlotGraph { manager ->
            selected = manager.selectChoice(choiceId)
            if (selected) persistPlotGraph()
        }
        return selected
    }

    /** 聊天页一次提交缓存选择与图谱选择，避免切库夹在两次独立写入之间。 */
    fun commitPlotChoiceSelection(
        sessionId: String,
        choiceId: String,
        choicesJson: String
    ): Boolean {
        val context = appContext ?: return false
        var committed = false
        mutateActivePlotGraph { manager ->
            if (manager.selectChoice(choiceId)) {
                committed = LocalPlotStoryStore.persistGraphAndPlotChoices(
                    context = context,
                    databaseName = db.dbName,
                    sessionId = sessionId,
                    choicesJson = choicesJson
                )
            }
        }
        return committed
    }

    /** 原子回滚故事图并持久化。 */
    fun rollbackPlotNode(nodeId: String): Boolean {
        var rolledBack = false
        mutateActivePlotGraph { manager ->
            rolledBack = manager.rollback(nodeId)
            if (rolledBack) persistPlotGraph()
        }
        return rolledBack
    }

    /** 原子切换活动剧情节点并持久化。 */
    fun switchPlotNode(conversationId: String, nodeId: String): Boolean {
        var switched = false
        mutateActivePlotGraph { manager ->
            val node = manager.getNode(nodeId)
            if (node?.conversationId == conversationId) {
                manager.setActiveNode(conversationId, nodeId)
                persistPlotGraph()
                switched = true
            }
        }
        return switched
    }

    /** 当前正在进行的聊天 Job，用于 stopGeneration */
    @Volatile
    private var currentChatJob: Job? = null
    private val activeGenerations = ConcurrentHashMap<String, LocalGenerationController>()
    private val experienceBackfillLocks = ConcurrentHashMap<String, Mutex>()
    private val activeExperienceBackfills = ConcurrentHashMap<String, Job>()
    private val tokenUsageLock = Any()
    @Volatile
    private var tokenUsageReconciled = false

    /** prefs 读不出来（多半是历史超大文件解析失败）后不再尝试读写，避免反复触发同样的 OOM。 */
    @Volatile
    private var tokenUsageStorageBroken = false

    /**
     * 待落盘的 token 用量记录。
     *
     * 一轮 Agent 任务会产生上百次模型调用，若每次都"读整份 JSON → 追加一条 → 全量
     * commit"，写放大与磁盘同步会把 Worker 线程占满（旧实现正是如此）。这里改成
     * 内存排队 + 防抖合并写入：正常情况下每次 flush 只有一次 parse/commit。
     */
    private val tokenUsagePending = mutableListOf<com.google.gson.JsonObject>()
    private val tokenUsageFlushScheduled = java.util.concurrent.atomic.AtomicBoolean(false)
    private val tokenUsageFlushExecutor: java.util.concurrent.ScheduledExecutorService =
        java.util.concurrent.Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "token-usage-flush").apply { isDaemon = true }
        }

    /**
     * 当前进行中会话 ID。二级 LLM 调用（AutoState/记忆抽取）在跨会话单例内触发，
     * 缺少 per-turn sessionId，故在此暂存，供 token 记账归属到正确会话。
     */
    @Volatile
    private var currentSessionId: String = ""

    /** 二级 LLM 调用（state/memory/skill）token 记账回调 */
    private fun recordSecondaryTokenUsage(source: String, model: String, actualModel: String, input: Int, output: Int) {
        if (input == 0 && output == 0) return
        // source 映射到 purpose：state → utility，memory/skill → memory（都属后台沉淀类调用）
        val purpose = when (source) {
            "state" -> com.nekobot.app.data.local.ai.TokenStatsManager.PURPOSE_UTILITY
            "memory", "skill" -> com.nekobot.app.data.local.ai.TokenStatsManager.PURPOSE_MEMORY
            else -> com.nekobot.app.data.local.ai.TokenStatsManager.PURPOSE_CHAT
        }
        appendTokenUsageRecord(
            sessionId = currentSessionId,
            model = model,
            actualModel = actualModel,
            inputTokens = input,
            outputTokens = output,
            timestamp = nowIsoTimestamp(),
            source = source,
            purpose = purpose
        )
    }

    /** 剧情选项生成 token 记账回调 */
    private fun recordPlotTokenUsage(model: String, actualModel: String, input: Int, output: Int) {
        if (input == 0 && output == 0) return
        appendTokenUsageRecord(
            sessionId = currentSessionId,
            model = model,
            actualModel = actualModel,
            inputTokens = input,
            outputTokens = output,
            timestamp = nowIsoTimestamp(),
            source = "plot",
            purpose = com.nekobot.app.data.local.ai.TokenStatsManager.PURPOSE_PLOT
        )
    }

    // ==================== 角色运行时单例（跨会话保持 turnCounters 状态）====================

    /** AutoState 必须跨轮次保持 turnCounters，否则永远达不到触发阈值 */
    private val autoState by lazy {
        com.nekobot.app.data.local.ai.AutoState(
            aiClient = aiClient,
            aiModelProvider = { aiModelDao.getActive() },
            failoverExecutor = chatFailoverExecutor,
            onTokenUsage = ::recordSecondaryTokenUsage
        )
    }
    /** LocalMemoryService 同理，turnCounters 需跨轮次保持 */
    private val memoryService by lazy {
        com.nekobot.app.data.local.ai.LocalMemoryService(
            memoryDao = db.memoryDao(),
            aiClient = aiClient,
            aiModelProvider = { aiModelDao.getActive() },
            failoverExecutor = chatFailoverExecutor,
            onTokenUsage = ::recordSecondaryTokenUsage
        )
    }
    /** CharacterRuntime 依赖上述单例 */
    private val characterRuntime by lazy {
        val profileRepo = com.nekobot.app.data.local.ai.LocalProfileRepository(characterDao)
        val stateRepo = com.nekobot.app.data.local.ai.LocalCharacterStateRepository(db.characterStateDao())
        val relRepo = com.nekobot.app.data.local.ai.LocalRelationshipRepository(db.relationshipDao())
        val worldBookStore = com.nekobot.app.data.local.ai.LocalWorldBookStore(characterDao, worldBookDao)
        val memFS = com.nekobot.app.data.local.ai.MemoryFS(db.memoryDao())
        val snapshotRepo = com.nekobot.app.data.local.ai.LocalStateSnapshotRepository(db.stateSnapshotDao())
        com.nekobot.app.data.local.ai.CharacterRuntime(
            profileRepo,
            stateRepo,
            relRepo,
            memoryService,
            worldBookStore,
            autoState,
            memFS,
            snapshotRepo,
            ::reportAchievementProgress
        )
    }

    private fun reportAchievementProgress(
        metric: AchievementManager.Target.Metric,
        currentValue: Long
    ) {
        AchievementManager.reportProgress(metric, currentValue, achievementScopeId)
    }

    /** 本地模式 Hook 执行引擎（跨会话保持 once_per_conversation 状态） */
    val hookExecutor by lazy {
        com.nekobot.app.data.local.ai.HookExecutor(db)
    }

    /**
     * 跨 pipeline 共享的 Agent 命令授权请求流。
     *
     * 修复"角色卡/世界书/Hook 等高风险工具删除卡住"：
     * LocalDbToolExecutor.requestAuthorization 内部用 runBlocking 等待用户授权，
     * 它通过 LocalPipelineCallbacks.onConfirmationRequired 推送 ExecConfirmationRequest。
     * 旧实现把事件 emit 到 LocalPipelineCallbacks.eventChannel（一个没人 collect 的 Channel），
     * 导致用户永远收不到弹窗、决策永远不会被 resolve，工具卡 10 分钟才超时。
     * 现在统一 emit 到这个 SharedFlow，由 ChatViewModel.connectLocalHookEvents 收集。
     */
    private val _execConfirmationEvents = kotlinx.coroutines.flow.MutableSharedFlow<com.nekobot.app.data.remote.ExecConfirmationRequest>(
        extraBufferCapacity = 16
    )
    val execConfirmationEvents: kotlinx.coroutines.flow.SharedFlow<com.nekobot.app.data.remote.ExecConfirmationRequest> =
        _execConfirmationEvents

    /**
     * ask_user_question 提问请求流：AI 调用提问工具后发出，由 ChatViewModel
     * 收集并在会话界面弹窗展示；用户回答/跳过后经 respondToAskUserQuestion /
     * cancelAskUserQuestion 解除 LocalAskUserQuestionManager 中的挂起等待。
     */
    private val _askUserQuestionEvents =
        kotlinx.coroutines.flow.MutableSharedFlow<com.nekobot.app.data.local.ai.AskUserQuestionRequest>(
            extraBufferCapacity = 16
        )
    val askUserQuestionEvents: kotlinx.coroutines.flow.SharedFlow<com.nekobot.app.data.local.ai.AskUserQuestionRequest> =
        _askUserQuestionEvents

    /**
     * 第三方插件安装确认请求流：Agent 的 plugin_use install_zip 挂起等待，
     * 由 ChatViewModel 收集并在会话界面弹出第三方插件同意弹窗（协议 + 权限勾选）；
     * 用户确认/拒绝后经 [respondToPluginInstallConfirmation] 解除挂起。
     */
    private val _pluginInstallConfirmationEvents =
        kotlinx.coroutines.flow.MutableSharedFlow<com.nekobot.app.data.local.ai.PluginInstallConfirmationRequest>(
            extraBufferCapacity = 16
        )
    val pluginInstallConfirmationEvents: kotlinx.coroutines.flow.SharedFlow<com.nekobot.app.data.local.ai.PluginInstallConfirmationRequest> =
        _pluginInstallConfirmationEvents

    /**
     * 发出命令授权请求：转发给 UI 弹窗，并登记到 [com.nekobot.app.data.local.ai.AgentAttentionCenter]。
     *
     * 用户不在该会话（含应用在后台）时由等待中心发系统通知，并在会话列表显示提示；
     * 后台 Agent（含自动化任务）挂起等待授权时也能把用户拉回会话处理。
     */
    private fun emitExecConfirmation(
        request: com.nekobot.app.data.remote.ExecConfirmationRequest
    ) {
        _execConfirmationEvents.tryEmit(request)
        com.nekobot.app.data.local.ai.AgentAttentionCenter.registerExecAuthorization(request)
    }

    /** 发出提问请求：转发给 UI 弹窗，并登记到等待中心（不在该会话时通知提醒）。 */
    private fun emitAskUserQuestion(
        request: com.nekobot.app.data.local.ai.AskUserQuestionRequest
    ) {
        _askUserQuestionEvents.tryEmit(request)
        com.nekobot.app.data.local.ai.AgentAttentionCenter.registerQuestion(request)
    }

    /** 发出插件安装确认请求：转发给 UI 弹窗，并登记到等待中心（不在该会话时通知提醒）。 */
    private fun emitPluginInstallConfirmation(
        request: com.nekobot.app.data.local.ai.PluginInstallConfirmationRequest
    ) {
        _pluginInstallConfirmationEvents.tryEmit(request)
        com.nekobot.app.data.local.ai.AgentAttentionCenter.registerPluginInstall(request)
    }

    /**
     * 自动技能沉淀通知流：Agent 回合结束后的后台审查新建/更新了 Skill 时发出，
     * 由 ChatViewModel 收集并在会话界面提示用户（技能目录本身可在「扩展功能 → Skills」查看）。
     */
    private val _autoSkillEvents =
        kotlinx.coroutines.flow.MutableSharedFlow<com.nekobot.app.data.local.ai.AgentSkillNotice>(
            extraBufferCapacity = 8
        )
    val autoSkillEvents: kotlinx.coroutines.flow.SharedFlow<com.nekobot.app.data.local.ai.AgentSkillNotice> =
        _autoSkillEvents

    /**
     * 自动长期记忆抽取通知流：Agent 回合结束后的后台抽取开始/结束时发出，
     * 由 ChatViewModel 收集并在会话界面提示用户（记忆内容可在「更多 → Agent 记忆」查看）。
     */
    private val _autoMemoryEvents =
        kotlinx.coroutines.flow.MutableSharedFlow<com.nekobot.app.data.local.ai.AgentMemoryNotice>(
            extraBufferCapacity = 8
        )
    val autoMemoryEvents: kotlinx.coroutines.flow.SharedFlow<com.nekobot.app.data.local.ai.AgentMemoryNotice> =
        _autoMemoryEvents

    /** 本地模式会话自动命名器（跨会话保持 autoNamed/lastRenameCount 状态） */
    private val sessionNameGenerator by lazy {
        com.nekobot.app.data.local.ai.SessionNameGenerator(
            aiClient = aiClient,
            aiModelProvider = { aiModelDao.getActive() },
            failoverExecutor = chatFailoverExecutor,
            onTokenUsage = ::recordSecondaryTokenUsage,
            stateLoader = { sessionId ->
                ServiceContainer.prefs.getSessionAutoNamingState(sessionId)?.let { (autoNamed, count) ->
                    com.nekobot.app.data.local.ai.SessionNamingState(autoNamed, count)
                }
            },
            stateSaver = { sessionId, state ->
                ServiceContainer.prefs.setSessionAutoNamingState(
                    sessionId = sessionId,
                    autoNamed = state.autoNamed,
                    messageCount = state.lastRenameCount
                )
            }
        )
    }

    /**
     * Agent 会话长期记忆写入器：回合结束后异步抽取值得跨会话保留的内容，
     * 合并写入全局 Agent 记忆（角色会话走 CharacterRuntime 的记忆抽取，两者互不影响）。
     */
    private val agentMemoryWriter by lazy {
        com.nekobot.app.data.local.ai.AgentMemoryWriter(
            aiClient = aiClient,
            readMemory = { runCatching { agentMemoryStore.read().content }.getOrDefault("") },
            writeMemory = { merged ->
                // 记忆总量有上限（GlobalAgentMemoryStore.MAX_CONTENT_CHARS），
                // 超出时保留最新的末尾内容，避免写入直接抛错。
                runCatching {
                    ServiceContainer.globalAgentMemory.replace(
                        merged.take(com.nekobot.app.data.local.ai.GlobalAgentMemoryStore.MAX_CONTENT_CHARS)
                    )
                }.onFailure { LocalLogger.w(TAG, R.string.log_repo_agent_memory_save_failed, it.message) }
            },
            aiModelProvider = { aiModelDao.getActive() },
            failoverExecutor = chatFailoverExecutor,
            onTokenUsage = ::recordSecondaryTokenUsage,
            writeMemoryWithSource = { base, merged, sessionId, userMessage ->
                agentMemoryStore.replace(
                    merged.take(com.nekobot.app.data.local.ai.GlobalAgentMemoryStore.MAX_CONTENT_CHARS),
                    expectedContent = base, source = "agent", sourceSessionId = sessionId,
                    sourceMessageId = messageDao.findUserMessageId(sessionId, userMessage)
                )
                ServiceContainer.notifyMemoryChanged()
            }
        )
    }

    /**
     * 触发一次 Agent 长期记忆抽取（后台执行，失败不影响主流程）。
     */
    private fun scheduleAgentMemoryExtraction(
        sessionId: String,
        userMessage: String,
        assistantMessage: String
    ) {
        // 临时会话不产生长期记忆。
        if (TemporarySession.isTemporary(sessionId)) return
        val current = kotlinx.coroutines.runBlocking { sessionDao.getById(sessionId) }
        if (current?.usesFusedCompanionMemory() == true) return
        if (current?.usesCompanionMemory() == true) {
            scheduleCompanionMemoryExtraction(current, assistantMessage, userMessage)
            return
        }
        if (!ServiceContainer.prefs.agentAutoMemoryEnabled) return
        if (!com.nekobot.app.data.local.ai.AgentMemoryExtractor.shouldExtract(userMessage, assistantMessage)) {
            return
        }
        // 触发频率：本会话首轮一定抽取，之后每隔 N 轮抽一次（N 由 Agent 设置里的「记忆间隔」决定）。
        // 计数放在内容门槛之后累加，避免过短的寒暄把间隔位次吃掉。
        val extractor = com.nekobot.app.data.local.ai.AgentMemoryExtractor
        val interval = ServiceContainer.prefs.agentMemoryInterval
        val turnIndex = ServiceContainer.prefs.incrementAgentMemoryTurnCount(sessionId)
        if (!extractor.shouldExtractOnTurn(turnIndex, interval)) {
            LocalLogger.i(TAG, R.string.log_repo_memory_extract_skipped, turnIndex, interval)
            return
        }
        // 先通知界面"正在整理记忆"（与自动技能沉淀提示同一形态），再后台跑抽取。
        // 带 anchorContent：界面据此把提示锚定到触发它的那条回复，而不是一直贴在列表末尾。
        _autoMemoryEvents.tryEmit(
            com.nekobot.app.data.local.ai.AgentMemoryNotice(
                sessionId = sessionId,
                changedItems = 0,
                phase = com.nekobot.app.data.local.ai.AgentMemoryPhase.RUNNING,
                anchorContent = assistantMessage
            )
        )
        ServiceContainer.applicationScope.launch(Dispatchers.IO) {
            val changed = runCatching {
                agentMemoryWriter.extractAndAppend(sessionId, userMessage, assistantMessage)
            }.onFailure {
                LocalLogger.w(TAG, R.string.log_repo_agent_memory_extract_failed, it.message)
            }.getOrDefault(0)
            // 抽取结果写进设置：聊天界面的提示需要持久显示（不自动消失、重启后仍在）。
            // 同时记下触发它的回复，让提示重新进入会话时仍锚定在同一条消息下。
            if (changed > 0) {
                runCatching {
                    ServiceContainer.prefs.setAgentMemoryNotice(sessionId, changed)
                    ServiceContainer.prefs.setAgentMemoryNoticeAnchor(sessionId, assistantMessage)
                }
            }
            // 抽取结束必须回一个 DONE：没有写入任何内容时也要让界面收起"正在整理"提示。
            _autoMemoryEvents.tryEmit(
                com.nekobot.app.data.local.ai.AgentMemoryNotice(
                    sessionId = sessionId,
                    changedItems = changed,
                    phase = com.nekobot.app.data.local.ai.AgentMemoryPhase.DONE,
                    anchorContent = assistantMessage
                )
            )
        }
    }

    /**
     * Agent 会话「自动总结 Skill」写入器：回合结束后异步做一次技能沉淀审查，
     * 把可复用的流程写进本地 Skills（优先更新已有同类 Skill，其次新建）。
     *
     * 触发策略参考 Hermes 的后台 Skill Review：按工具调用计数（累计阈值 + 单轮复杂度）
     * 触发，用户明确要求时立即触发；本审查自身不产生工具调用，因此不会有递归沉淀。
     */
    private val agentSkillWriter by lazy {
        com.nekobot.app.data.local.ai.AgentSkillWriter(
            aiClient = aiClient,
            listSkills = { loadAgentSkillBriefs() },
            applyDraft = { draft -> applyAgentSkillDraft(draft) },
            aiModelProvider = { aiModelDao.getActive() },
            failoverExecutor = chatFailoverExecutor,
            onTokenUsage = ::recordSecondaryTokenUsage
        )
    }

    /**
     * 触发一次技能沉淀审查（后台执行，失败不影响主流程）。
     *
     * @param toolTrace 本轮的 Agent 工具调用轨迹（用于让审查模型看到"怎么做的"）
     */
    private fun scheduleAgentSkillReview(
        sessionId: String,
        userMessage: String,
        assistantMessage: String,
        toolTrace: List<Map<String, Any>>
    ) {
        // 临时会话不沉淀技能。
        if (TemporarySession.isTemporary(sessionId)) return
        if (!ServiceContainer.prefs.agentAutoSkillEnabled) return
        val extractor = com.nekobot.app.data.local.ai.AgentSkillExtractor
        val turnToolCalls = completedAgentToolCallCount(toolTrace)
        val explicit = extractor.isExplicitLearnRequest(userMessage)
        val accumulated = ServiceContainer.prefs.getAgentSkillReviewProgress(sessionId) + turnToolCalls
        if (!extractor.shouldReview(explicit, turnToolCalls, accumulated, userMessage, assistantMessage)) {
            // 未达阈值：保留累计进度，跨轮累积到下一次审查。
            ServiceContainer.prefs.setAgentSkillReviewProgress(sessionId, accumulated)
            return
        }
        // 达到阈值（或用户明确要求）：重置计数，避免短时间内连续审查。
        ServiceContainer.prefs.setAgentSkillReviewProgress(sessionId, 0)
        // 先通知界面"正在总结技能"（与上下文压缩提示同一形态），再后台跑审查。
        // 带 anchorContent：界面据此把提示锚定到触发它的那条回复，而不是一直贴在列表末尾。
        _autoSkillEvents.tryEmit(
            com.nekobot.app.data.local.ai.AgentSkillNotice(
                sessionId = sessionId,
                skillName = "",
                created = false,
                phase = com.nekobot.app.data.local.ai.AgentSkillPhase.RUNNING,
                anchorContent = assistantMessage
            )
        )
        ServiceContainer.applicationScope.launch(Dispatchers.IO) {
            runCatching {
                val notice = agentSkillWriter.review(
                    sessionId = sessionId,
                    userMessage = userMessage,
                    assistantMessage = assistantMessage,
                    toolTrace = toolTrace,
                    explicit = explicit
                )
                // 沉淀结果写进设置：聊天界面的提示需要持久显示（不自动消失、重启后仍在）。
                // 同时记下触发它的回复，让提示重新进入会话时仍锚定在同一条消息下。
                notice?.let {
                    ServiceContainer.prefs.setAgentSkillNotice(
                        sessionId = sessionId,
                        skillName = it.skillName,
                        created = it.created,
                        anchorContent = assistantMessage
                    )
                }
                // 审查结束必须回一个 DONE：没有沉淀任何技能时也要让界面收起"正在总结"提示。
                _autoSkillEvents.tryEmit(
                    notice?.copy(anchorContent = assistantMessage)
                        ?: com.nekobot.app.data.local.ai.AgentSkillNotice(
                            sessionId = sessionId,
                            skillName = "",
                            created = false,
                            phase = com.nekobot.app.data.local.ai.AgentSkillPhase.DONE,
                            anchorContent = assistantMessage
                        )
                )
            }.onFailure {
                LocalLogger.w(TAG, R.string.log_repo_skill_extract_failed, it.message)
                _autoSkillEvents.tryEmit(
                    com.nekobot.app.data.local.ai.AgentSkillNotice(
                        sessionId = sessionId,
                        skillName = "",
                        created = false,
                        phase = com.nekobot.app.data.local.ai.AgentSkillPhase.DONE,
                        anchorContent = assistantMessage
                    )
                )
            }
        }
    }

    // ==================== 会话 ====================
    suspend fun listSessions(): List<Session> = withContext(Dispatchers.IO) {
        sessionDao.listAll().filterNot { TemporarySession.isStale(it.id) }.map { it.toSession() }
    }

    fun observeSessions(): Flow<List<LocalSessionEntity>> = sessionDao.observeAll()
        .map { sessions -> sessions.filterNot { TemporarySession.isStale(it.id) } }

    suspend fun getSession(id: String): Session? = withContext(Dispatchers.IO) {
        if (TemporarySession.isStale(id)) return@withContext null
        val session = sessionDao.getById(id) ?: return@withContext null
        syncProjectDefaults(session)
        session.toSession()
    }

    /**
     * 从聊天页命令行直接操作当前 Agent 会话的 Linux 沙盒。
     *
     * 这是用户主动输入，不经过 AI 命令授权弹窗；仍然只运行在应用私有 PRoot rootfs，
     * 并与 Agent 的 exec_command 复用同一个会话 shell 和 /workspace。
     */
    suspend fun executeSandboxCommand(
        sessionId: String,
        command: String,
        timeoutSeconds: Int = 600,
    ): LocalSandboxCommandResult = withContext(Dispatchers.IO) {
        val normalizedCommand = command.trim()
        if (normalizedCommand.isEmpty()) {
            return@withContext LocalSandboxCommandResult(
                command = command,
                output = "",
                exitCode = -1,
                durationMs = 0L,
                timedOut = false,
                error = "命令不能为空",
            )
        }
        val session = sessionDao.getById(sessionId)
            ?: return@withContext LocalSandboxCommandResult(
                command = normalizedCommand,
                output = "",
                exitCode = -1,
                durationMs = 0L,
                timedOut = false,
                error = "会话不存在",
            )
        if (!session.sessionMode.equals("agent", ignoreCase = true)) {
            return@withContext LocalSandboxCommandResult(
                command = normalizedCommand,
                output = "",
                exitCode = -1,
                durationMs = 0L,
                timedOut = false,
                error = "只有 Agent 会话可以打开沙箱终端",
            )
        }
        val context = appContext
            ?: return@withContext LocalSandboxCommandResult(
                command = normalizedCommand,
                output = "",
                exitCode = -1,
                durationMs = 0L,
                timedOut = false,
                error = "应用上下文不可用",
            )
        val workspace = LocalWorkspaceStorage.resolve(context.filesDir, sessionId)
            ?: return@withContext LocalSandboxCommandResult(
                command = normalizedCommand,
                output = "",
                exitCode = -1,
                durationMs = 0L,
                timedOut = false,
                error = "会话工作区不可用",
            )

        val projectBefore = ProjectFileHistory.beforeCommand(workspace)
        runCatching {
            LocalLinuxSandboxCoordinator.execute(
                context = context,
                sessionId = sessionId,
                workspace = workspace,
                command = normalizedCommand,
                timeoutMs = java.util.concurrent.TimeUnit.SECONDS.toMillis(
                    timeoutSeconds.coerceIn(1, 600).toLong()
                ),
                shouldStop = { false },
            )
        }.also { ProjectFileHistory.afterCommand(workspace, projectBefore) }.fold(
            onSuccess = { result ->
                LocalSandboxCommandResult(
                    command = normalizedCommand,
                    output = result.output,
                    exitCode = result.exitCode,
                    durationMs = result.durationMs,
                    timedOut = result.timedOut,
                )
            },
            onFailure = { error ->
                LocalSandboxCommandResult(
                    command = normalizedCommand,
                    output = "",
                    exitCode = -1,
                    durationMs = 0L,
                    timedOut = false,
                    error = error.message ?: "沙箱命令执行失败",
                )
            },
        )
    }

    // ==================== 工作集（多会话共享工作区） ====================

    private suspend fun syncProjectDefaults(session: LocalSessionEntity) {
        val mode = session.workspaceSetId?.let { db.workspaceSetDao().getById(it)?.projectData()?.tools }
        projectTools.update(session.id, mode)
    }

    private suspend fun preferredChatOrder(
        session: LocalSessionEntity?,
        models: List<LocalAiModelEntity>,
        order: List<String>
    ): List<String> {
        if (models.any { it.id in order }) return order
        val id = session?.workspaceSetId ?: return emptyList()
        return listOfNotNull(db.workspaceSetDao().getById(id)?.projectData()?.modelId)
    }

    internal suspend fun projectOverview(id: String): ProjectOverview = withContext(Dispatchers.IO) {
        workspaceSetMutationLock.withLock {
            val dao = db.workspaceSetDao()
            val set = requireNotNull(dao.getById(id))
            val (members, candidates) = dao.projectSessions(id).partition { it.projectId == id }
            val models = queueFor("chat").filter { it.enabled }.map { SessionChatModel(it.id, it.name, it.model, it.priority) }
            ProjectOverview(set.toWorkspaceSet(members.size), set.projectData(), members, candidates, models)
        }
    }

    internal suspend fun saveProject(id: String, before: WorkspaceProject, project: WorkspaceProject) =
        withContext(Dispatchers.IO) {
            workspaceSetMutationLock.withLock {
                val dao = db.workspaceSetDao()
                val members = dao.listMembers().filter { it.workspaceSetId == id }
                db.withTransaction {
                    check(dao.getById(id)?.projectData() == before) { ServiceContainer.getString(R.string.project_changed) }
                    check(dao.updateProject(id, WorkspaceProjectData.encode(project), nowIso()) == 1)
                }
                members.forEach { projectTools.update(it.id, project.tools) }
            }
        }

    internal suspend fun projectVersions(id: String, restoreId: String? = null) = withContext(Dispatchers.IO) {
        workspaceSetMutationLock.withLock {
            val dao = db.workspaceSetDao()
            requireNotNull(dao.getById(id))
            val root = requireNotNull(LocalWorkspaceStorage.resolveWorkspaceSet(requireNotNull(appContext).filesDir, id))
            if (restoreId != null) {
                requireWorkspaceSetIdle(dao.listMembers().filter { it.workspaceSetId == id }.map { it.id })
                ProjectFileHistory.restore(root, restoreId)
            }
            ProjectFileHistory.list(root)
        }
    }

    internal suspend fun exportProject(id: String, output: java.io.OutputStream, password: String) =
        withContext(Dispatchers.IO) {
            workspaceSetMutationLock.withLock {
                val context = requireNotNull(appContext)
                val members = db.workspaceSetDao().listMembers().filter { it.workspaceSetId == id }
                requireWorkspaceSetIdle(members.map { it.id })
                PortableDataArchiveManager(context).export(
                    selected = ProjectArchiveScope.categories,
                    password = password,
                    output = output,
                    appVersion = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty(),
                    projectId = id
                )
            }
        }

    /** 列出全部工作集，附带成员会话数量。 */
    suspend fun listWorkspaceSets(): List<WorkspaceSet> = withContext(Dispatchers.IO) {
        workspaceSetMutationLock.withLock {
            val dao = db.workspaceSetDao()
            val members = dao.listMembers()
            appContext?.filesDir?.let { LocalWorkspaceStorage.refreshBindings(it, db) }
            val memberIds = members.groupBy({ it.workspaceSetId }, { it.id })
            val sets = dao.listAll()
            val modes = sets.associate { it.id to it.projectData().tools }
            members.forEach { projectTools.update(it.id, modes[it.workspaceSetId]) }
            sets.map { set ->
                val ids = memberIds[set.id].orEmpty().toSet()
                set.toWorkspaceSet(ids.size).copy(memberIds = ids)
            }
        }
    }

    /**
     * 新建工作集（先命名再创建）。名称重复或为空时抛出 [IllegalArgumentException]，由上层提示。
     *
     * @param rawDescription 可选说明：非空时注入工作集内会话的提示词栈
     */
    suspend fun createWorkspaceSet(rawName: String, rawDescription: String? = null): WorkspaceSet =
        withContext(Dispatchers.IO) {
            val dao = db.workspaceSetDao()
            val name = normalizeWorkspaceSetName(rawName)
            require(dao.listAll().none { it.name.equals(name, ignoreCase = true) }) {
                "已存在同名工作集"
            }
            val now = nowIso()
            val entity = LocalWorkspaceSetEntity(
                id = UUID.randomUUID().toString(),
                name = name,
                description = normalizeWorkspaceSetDescription(rawDescription),
                createdAt = now,
                updatedAt = now
            )
            dao.upsert(entity)
            // 共享目录随索引一起建好，后面的会话创建工作区时可以立刻落进去
            appContext?.filesDir?.let { LocalWorkspaceStorage.resolveWorkspaceSet(it, entity.id) }
            entity.toWorkspaceSet(0)
        }

    /** 更新工作集名称与说明；返回是否写入成功。 */
    suspend fun updateWorkspaceSet(id: String, rawName: String, rawDescription: String?): Boolean =
        withContext(Dispatchers.IO) {
            val dao = db.workspaceSetDao()
            dao.getById(id) ?: return@withContext false
            val name = normalizeWorkspaceSetName(rawName)
            require(dao.listAll().none { it.id != id && it.name.equals(name, ignoreCase = true) }) {
                "已存在同名工作集"
            }
            dao.update(id, name, normalizeWorkspaceSetDescription(rawDescription), nowIso()) > 0
        }

    /**
     * 删除工作集：解散成员关系，并把共享文件各复制一份到成员会话自己的工作区，
     * 因此删除工作集不会让成员会话的已有文件凭空消失。返回是否删除成功。
     */
    suspend fun deleteWorkspaceSet(id: String): Boolean = withContext(Dispatchers.IO) {
        workspaceSetMutationLock.withLock {
            historyCopyMutationLock.withLock disband@{
                val filesDir = checkNotNull(appContext?.filesDir) { "应用上下文不可用" }
                val dao = db.workspaceSetDao()
                dao.getById(id) ?: return@disband false
                val members = dao.listMembers().filter { it.workspaceSetId == id }.map { it.id }
                val shared = checkNotNull(LocalWorkspaceStorage.resolveWorkspaceSet(filesDir, id)) { "工作集目录不可用" }
                requireWorkspaceSetIdle(members)
                val batch = WorkspaceSetMerge.CopyBatch()
                val unbound = mutableListOf<String>()
                try {
                    members.forEach { sessionId ->
                        currentCoroutineContext().ensureActive()
                        val own = checkNotNull(LocalWorkspaceStorage.ownWorkspace(filesDir, sessionId)) { "会话工作区不可用" }
                        batch.copyInto(shared, own, LocalWorkspaceHistoryExporter::isSharedHistoryPath)
                    }
                    batch.verifyCopies()
                    withContext(NonCancellable) {
                        db.withTransaction {
                            members.forEach { sessionId ->
                                check(LocalWorkspaceStorage.bindSession(filesDir, sessionId, null)) { "无法清除工作集成员标记" }
                                unbound += sessionId
                            }
                            dao.clearSessionWorkspaceSet(id)
                            dao.deleteById(id)
                        }
                    }
                } catch (failure: Exception) {
                    unbound.forEach { LocalWorkspaceStorage.bindSession(filesDir, it, id) }
                    batch.rollback()
                    throw failure
                }
                // 已提交后也只删除确认复制的文件。操作期间出现的新文件保留在原目录。
                val removed = if (members.isEmpty()) {
                    LocalWorkspaceStorage.deleteWorkspaceSetDir(filesDir, id)
                } else {
                    batch.removeSources()
                    runCatching {
                        deleteTreeWithoutFollowingLinks(shared.resolve(LocalWorkspaceHistoryExporter.SHARED_HISTORY_DIR))
                    }
                    shared.walkBottomUp().onEnter { !java.nio.file.Files.isSymbolicLink(it.toPath()) }
                        .filter { it.isDirectory && !java.nio.file.Files.isSymbolicLink(it.toPath()) }
                        .forEach { it.delete() }
                    !shared.exists()
                }
                members.forEach { projectTools.update(it, null) }
                if (removed) {
                    WorkspaceSetProvenance.deleteIndex(filesDir, id)
                    ProjectFileHistory.clear(shared)
                }
                members.forEach(LocalLinuxSandboxCoordinator::stopTerminal)
                true
            }
        }
    }

    private fun requireWorkspaceSetIdle(sessionIds: Collection<String>) {
        check(ServiceContainer.generatingSessions.value.none { it in sessionIds }) {
            ServiceContainer.getString(R.string.project_busy)
        }
    }

    /**
     * 把会话放到指定的工作集（`null` = 无工作集）。
     *
     * 文件的来源由 [WorkspaceSetProvenance] 记录，换绑时只搬该会话自己带来的文件：
     * - 无工作集 → 工作集：会话自己的工作区文件合并进工作集（同名保留两者），并记下归属；
     * - 工作集 → 无工作集：只把属于它的文件搬回自己的目录并解除共享；
     * - 工作集 A → 工作集 B：只把属于它的文件搬回自己的目录，再合并进 B。
     *
     * 其他会话共享进同一工作集的文件原地不动，归属不明的文件（如沙箱命令行写入）视为工作集共有。
     */
    suspend fun setSessionWorkspaceSet(sessionId: String, workspaceSetId: String?) =
        withContext(Dispatchers.IO) {
            workspaceSetMutationLock.withLock {
                historyCopyMutationLock.withLock change@{
                    val filesDir = checkNotNull(appContext?.filesDir) { "应用上下文不可用" }
                    val session = checkNotNull(sessionDao.getById(sessionId)) { "会话不存在" }
                    require(session.sessionMode.equals("agent", ignoreCase = true) && session.companionMode != true) {
                        "只有 Agent 会话可以加入工作集"
                    }
                    val dao = db.workspaceSetDao()
                    val targetId = workspaceSetId?.trim()?.takeIf(String::isNotEmpty)
                    val currentId = session.workspaceSetId?.takeIf(String::isNotBlank)
                    if (currentId == targetId) return@change
                    val members = dao.listMembers().filter { it.workspaceSetId == currentId || it.workspaceSetId == targetId }
                    requireWorkspaceSetIdle(members.map { it.id } + sessionId)
                    val targetTools = targetId?.let { id ->
                        checkNotNull(dao.getById(id)) { "工作集不存在" }.projectData().tools
                    }
                    val target = targetId?.let { id ->
                        checkNotNull(LocalWorkspaceStorage.resolveWorkspaceSet(filesDir, id)) { "工作集目录不可用" }
                    }
                    if (currentId == null) LocalWorkspaceStorage.resolve(filesDir, sessionId)
                    val own = checkNotNull(LocalWorkspaceStorage.ownWorkspace(filesDir, sessionId)) { "会话工作区不可用" }
                    val batch = WorkspaceSetMerge.CopyBatch()
                    val moved = mutableListOf<String>()
                    try {
                        if (currentId != null) {
                            val shared = checkNotNull(LocalWorkspaceStorage.resolveWorkspaceSet(filesDir, currentId))
                            val owned = WorkspaceSetProvenance.ownedPaths(filesDir, currentId, sessionId)
                                .filterNot(LocalWorkspaceHistoryExporter::isSharedHistoryPath)
                            moved += batch.copyPaths(shared, target ?: own, owned)
                        }
                        if (target != null) {
                            val hasHistoryCopy = LocalWorkspaceHistoryExporter.hasPrivateCopy(own)
                            moved += batch.copyInto(own, target) {
                                hasHistoryCopy && it.substringBefore('/') == "history"
                            }
                        }
                        batch.verifyCopies()
                        withContext(NonCancellable) {
                            db.withTransaction {
                                check(LocalWorkspaceStorage.bindSession(filesDir, sessionId, targetId)) { "无法保存工作集成员标记" }
                                dao.setSessionWorkspaceSet(sessionId, targetId)
                                targetId?.let { dao.touch(it, nowIso()) }
                            }
                        }
                    } catch (failure: Exception) {
                        LocalWorkspaceStorage.bindSession(filesDir, sessionId, currentId)
                        batch.rollback()
                        throw failure
                    }
                    projectTools.update(sessionId, targetTools)
                    targetId?.let { WorkspaceSetProvenance.record(filesDir, it, sessionId, moved) }
                    currentId?.let {
                        WorkspaceSetProvenance.clearOwner(filesDir, it, sessionId)
                    }
                    batch.removeSources()
                    if (currentId != null) runCatching { historyCopyExporter?.invalidateShared(sessionId, currentId) }
                    LocalLinuxSandboxCoordinator.stopTerminal(sessionId)
                }
            }
        }

    /** 工作集名称校验：去掉首尾空白后不能为空，长度上限 40。 */
    private fun normalizeWorkspaceSetName(rawName: String): String {
        val name = rawName.trim().replace(Regex("\\s+"), " ")
        require(name.isNotEmpty()) { "工作集名称不能为空" }
        require(name.length <= 40) { "工作集名称不能超过 40 个字符" }
        return name
    }

    /** 工作集说明校验：可选，最长 500 字；空白视为没有说明。 */
    private fun normalizeWorkspaceSetDescription(rawDescription: String?): String? {
        val description = rawDescription?.trim().orEmpty()
        if (description.isEmpty()) return null
        require(description.length <= 500) { "工作集说明不能超过 500 个字符" }
        return description
    }

    private fun LocalWorkspaceSetEntity.toWorkspaceSet(sessionCount: Int) = WorkspaceSet(
        id = id,
        name = name,
        description = description?.takeIf { it.isNotBlank() },
        createdAt = createdAt,
        updatedAt = updatedAt,
        sessionCount = sessionCount
    )

    /**
     * 工作集说明、公共记忆与未完成任务共用工作集提示词项。
     */
    internal suspend fun workspaceSetPromptNote(session: LocalSessionEntity): Pair<String, String>? {
        val id = session.workspaceSetId?.takeIf { it.isNotBlank() } ?: return null
        val set = db.workspaceSetDao().getById(id) ?: return null
        val note = WorkspaceProjectData.prompt(set.description, set.projectData())
        if (note.isEmpty()) return null
        return set.name to note
    }

    /** 读取指定范围的沙箱环境变量；null 表示全局。 */
    suspend fun sandboxEnvironment(sessionId: String?): Resource<Map<String, String>> = withContext(Dispatchers.IO) {
        val context = appContext ?: return@withContext Resource.Error("沙箱运行时不可用")
        Resource.Success(com.nekobot.app.data.local.ai.SandboxEnvironmentStore.get(context).read(sessionId, db.dbName))
    }

    suspend fun saveSandboxEnvironment(sessionId: String?, values: Map<String, String>): Resource<Map<String, String>> = withContext(Dispatchers.IO) {
        val context = appContext ?: return@withContext Resource.Error("沙箱运行时不可用")
        runCatching<Resource<Map<String, String>>> {
            com.nekobot.app.data.local.ai.SandboxEnvironmentStore.get(context).replace(values, sessionId, db.dbName)
            Resource.Success(values)
        }.getOrElse { Resource.Error(it.message ?: "保存环境变量失败") }
    }

    /**
     * 取得当前 Agent 会话的交互式沙箱终端（PRoot + 真 PTY）。
     *
     * 校验与 [executeSandboxCommand] 一致：仅本地 Agent 会话可用。
     * 同一个会话复用同一个终端实例，关闭界面再打开不会丢掉 shell 状态。
     */
    internal suspend fun sandboxTerminal(sessionId: String): LocalTerminalSession? =
        withContext(Dispatchers.IO) {
            val session = sessionDao.getById(sessionId) ?: return@withContext null
            if (!session.sessionMode.equals("agent", ignoreCase = true)) return@withContext null
            val context = appContext ?: return@withContext null
            val workspace = LocalWorkspaceStorage.resolve(context.filesDir, sessionId)
                ?: return@withContext null
            runCatching {
                LocalLinuxSandboxCoordinator.terminal(context, sessionId, workspace)
            }.getOrNull()
        }

    /** 结束并丢弃会话的交互终端（删除会话或用户重启终端时调用）。 */
    fun stopSandboxTerminal(sessionId: String) {
        LocalLinuxSandboxCoordinator.stopTerminal(sessionId)
    }

    /** 中断 Agent 当前正在运行的沙箱命令。 */
    fun stopSandboxCommand(sessionId: String) {
        LocalLinuxSandboxCoordinator.stopSession(sessionId)
    }

    /** 读取 Linux 沙箱状态（设置 → Agent 设置 → 沙箱管理）。 */
    suspend fun sandboxStatus(): LocalSandboxStatus? = withContext(Dispatchers.IO) {
        val context = appContext ?: return@withContext null
        runCatching { LocalLinuxSandboxCoordinator.status(context) }.getOrNull()
    }

    /** 把设置里的 apk / pip / npm 镜像源写入沙箱 rootfs。 */
    suspend fun applySandboxMirrors(): LocalSandboxStatus? = withContext(Dispatchers.IO) {
        val context = appContext ?: return@withContext null
        runCatching { LocalLinuxSandboxCoordinator.applyMirrors(context) }.getOrNull()
    }

    /**
     * 重置沙箱 rootfs：删除整个 Alpine 系统并重新解包随 APK 附带的镜像。
     *
     * 沙箱内通过 apk/pip/npm 安装的软件与 /root 数据会一并丢失，仅还原镜像源与 DNS。
     */
    suspend fun resetSandboxRootfs(): LocalSandboxStatus? = withContext(Dispatchers.IO) {
        val context = appContext ?: return@withContext null
        runCatching { LocalLinuxSandboxCoordinator.resetRootfs(context) }.getOrNull()
    }

    suspend fun companionCreationEligibility(characterId: String?): CompanionEligibility = withContext(Dispatchers.IO) {
        db.withTransaction { CompanionCreation(db).eligibility(characterId) }
    }

    /**
     * 资料页使用真实归属。
     *
     * 归属行指向的窗口已被删除时会先释放悬空归属，再按未绑定返回：
     * 角色卡必须始终能打开，删除窗口只代表「不再有固定窗口」，不是资料损坏。
     */
    suspend fun companionSessionForCharacter(characterId: String): String? = withContext(Dispatchers.IO) {
        db.withTransaction {
            CompanionCreation(db).boundSession(characterId)?.let { return@withTransaction it.id }
            val actual = sessionDao.listForCompanionEligibility(characterId).filter { it.companionMode }
            require(actual.size <= 1) { "发现多个单会话主窗口，请先核对资料归属。" }
            actual.singleOrNull()?.also { require(it.characterId == characterId) }?.id
        }
    }

    private val companionTransfer by lazy {
        CompanionTransferService(requireNotNull(appContext), db, guard = { sessions ->
            check(this === ServiceContainer.localRepository && ServiceContainer.prefs.isLocalMode && db.isOpen) {
                "资料库已切换，请重新打开迁入页面"
            }
            check(sessions.none { id -> activeGenerations.containsKey(id) || companionExtractionJobs.any { (key, job) ->
                key.startsWith("${db.dbName}:$id:") && job.isActive
            } }) { "原会话正在回复或整理记忆，请结束后重新预览" }
        })
    }
    internal suspend fun previewCompanionTransfer(sourceId: String) = companionTransfer.preview(sourceId, forConversion = true)
    internal suspend fun companionTransferPreview(jobId: String) = companionTransfer.savedPreview(jobId)
    internal suspend fun executeCompanionTransfer(jobId: String, name: String, progress: (CompanionTransferProgress) -> Unit) =
        companionTransfer.execute(jobId, name, progress = progress)
    internal suspend fun companionTransferRecords() = companionTransfer.records()
    internal suspend fun companionTransferRecordInfo(jobs: List<com.nekobot.app.data.local.db.CompanionTransferJobEntity>) = companionTransfer.recordInfo(jobs)
    internal suspend fun companionTransferReceipt(jobId: String) = companionTransfer.receipt(jobId)
    internal suspend fun deleteCompanionTransferBackup(jobId: String) = companionTransfer.deleteBackup(jobId)
    internal suspend fun deleteCompanionTransferRecord(jobId: String) = companionTransfer.deleteRecord(jobId)

    internal val companionRelationship by lazy {
        com.nekobot.app.data.local.ai.CompanionRelationshipService(db, aiClient) { id, model, result ->
            val input = result.usage["prompt"] ?: result.usage["prompt_tokens"] ?: 0
            val output = result.usage["completion"] ?: result.usage["completion_tokens"] ?: 0
            appendTokenUsageRecord(sessionId = id, model = model.name, actualModel = model.model,
                inputTokens = input, outputTokens = output, timestamp = nowIsoTimestamp(), source = "companion_state",
                estimated = result.usage["estimated"] == 1,
                purpose = com.nekobot.app.data.local.ai.TokenStatsManager.PURPOSE_UTILITY, provider = model.provider,
                inputPricePerMillion = model.inputPrice, outputPricePerMillion = model.outputPrice)
        }
    }

    /** 回到前台后继续被系统打断的关系评估（切后台可能冻结/回收进程）。 */
    internal fun resumeCompanionRelationshipAfterForeground() {
        companionRelationship.resumeAfterForeground()
    }

    /** 按资料库、会话与失败版本持久去重，离开页面或重启也不重复弹同一条提示。 */
    @Synchronized
    internal fun claimCompanionRelationshipNotice(state: com.nekobot.app.data.local.db.CompanionRelationshipEntity, busy: Boolean): String? {
        val prefs = ServiceContainer.prefs
        val notice = com.nekobot.app.data.local.ai.CompanionRelationshipRecovery.noticeToShow(state, busy,
            prefs.companionRelationshipNoticeToken(db.dbName, state.sessionId)) ?: return null
        prefs.setCompanionRelationshipNoticeToken(db.dbName, state.sessionId, notice.first)
        return com.nekobot.app.data.local.ai.relationshipNoticeText(requireNotNull(state.notice), ServiceContainer::getString)
    }

    internal fun companionCustomReasoning(sessionId: String) = ServiceContainer.prefs.companionCustomReasoning(db.dbName, sessionId)
    internal fun setCompanionCustomReasoning(sessionId: String, value: com.nekobot.app.data.model.CustomReasoningParam) =
        ServiceContainer.prefs.setCompanionCustomReasoning(db.dbName, sessionId, value)
    internal fun companionReasoningEffort(sessionId: String) = ServiceContainer.prefs.companionReasoningEffort(db.dbName, sessionId)
    internal fun setCompanionReasoningEffort(sessionId: String, value: com.nekobot.app.data.model.ReasoningEffort) =
        ServiceContainer.prefs.setCompanionReasoningEffort(db.dbName, sessionId, value)

    internal fun reasoningEffortFor(sessionId: String, companionMode: Boolean, sessionMode: String?) =
        ServiceContainer.prefs.reasoningEffortFor(db.dbName, sessionId, companionMode, sessionMode)
    internal fun setReasoningEffortFor(sessionId: String, companionMode: Boolean, sessionMode: String?, value: com.nekobot.app.data.model.ReasoningEffort) =
        ServiceContainer.prefs.setReasoningEffortFor(db.dbName, sessionId, companionMode, sessionMode, value)
    internal fun customReasoningFor(sessionId: String, companionMode: Boolean, sessionMode: String?) =
        ServiceContainer.prefs.customReasoningFor(db.dbName, sessionId, companionMode, sessionMode)
    internal fun setCustomReasoningFor(sessionId: String, companionMode: Boolean, sessionMode: String?, value: com.nekobot.app.data.model.CustomReasoningParam) =
        ServiceContainer.prefs.setCustomReasoningFor(db.dbName, sessionId, companionMode, sessionMode, value)

    /** 2026-10-22 起恒定显示；不再提供关闭入口，旧配置值不影响显示。 */
    internal fun companionShowInnerMonologue(sessionId: String) =
        ServiceContainer.prefs.companionShowInnerMonologue(db.dbName, sessionId)

    internal fun companionShowReasoning(sessionId: String) = ServiceContainer.prefs.companionShowReasoning(db.dbName, sessionId)
    internal fun setCompanionShowReasoning(sessionId: String, show: Boolean) =
        ServiceContainer.prefs.setCompanionShowReasoning(db.dbName, sessionId, show)

    /** “对话示例已停用”提示：显示一次后可由用户永久关闭（仅界面偏好）。 */
    internal fun companionExamplesNoticeDismissed(sessionId: String) =
        ServiceContainer.prefs.companionExamplesNoticeDismissed(db.dbName, sessionId)
    internal fun setCompanionExamplesNoticeDismissed(sessionId: String, dismissed: Boolean) =
        ServiceContainer.prefs.setCompanionExamplesNoticeDismissed(db.dbName, sessionId, dismissed)

    internal suspend fun companionConversionModels(): List<CompanionConversionModel> = aiModelDao.listAll()
        .filter { it.enabled && it.purpose in setOf("chat", "compression") }.map { model ->
            CompanionConversionModel(model.id, model.name, model.provider?.takeIf { it.isNotBlank() }
                ?: runCatching { java.net.URI(model.baseUrl).host }.getOrNull().orEmpty(), model.model,
                model.failoverTimeout.takeIf { it > 0 } ?: com.nekobot.app.data.local.ai.defaultFailoverTimeout("companion_conversion").inWholeSeconds.toInt())
        }
    internal fun selectedCompanionConversionModel() = ServiceContainer.prefs.companionConversionModel(db.dbName)
    internal fun companionConsolidationSettings(sessionId: String) = ServiceContainer.prefs.companionConsolidationSettings(db.dbName, sessionId)
    internal fun companionRecallSettings(sessionId: String) = ServiceContainer.prefs.companionRecallSettings(db.dbName, sessionId)
    internal suspend fun companionEmbeddingSettings(sessionId: String): CompanionEmbeddingSettings = withContext(Dispatchers.IO) {
        require(sessionDao.getById(sessionId)?.companionMode == true)
        val models = aiModelDao.listAll().filter { it.enabled && it.purpose == "embedding" }
        val options = models.map {
            CompanionEmbeddingOption(it.id, it.name, it.provider.orEmpty(), it.model)
        }
        val shared = ServiceContainer.prefs.companionRetrievalSettings(db.dbName)
        CompanionEmbeddingSettings(shared.enabled, shared.modelId, options)
    }

    internal suspend fun saveCompanionMemorySettings(sessionId: String, rounds: Int, tokens: Int, perCall: Int,
        vectorEnabled: Boolean, embeddingId: String?,
        consolidation: com.nekobot.app.data.local.ai.CompanionConsolidationSettings? = null) = withContext(Dispatchers.IO) {
        require(sessionDao.getById(sessionId)?.companionMode == true)
        consolidation?.let { require(it.valid()) { "记忆整理数值不在有效范围内" } }
        val settings = com.nekobot.app.data.local.ai.CompanionRecallSettings(rounds, tokens, perCall)
        require(settings.valid()) { "回查轮数、资料上限或单次上限不在有效范围内" }
        val before = ServiceContainer.prefs.companionRetrievalSettings(db.dbName)
        if (vectorEnabled) {
            require(!embeddingId.isNullOrBlank() && aiModelDao.getById(embeddingId)?.let { it.enabled && it.purpose == "embedding" } == true) {
                "请先选择可用的向量模型；也可以关闭向量，仅用关键词"
            }
        }
        val saved = ServiceContainer.prefs.saveCompanionMemorySettings(db.dbName, sessionId, settings, vectorEnabled, embeddingId)
        consolidation?.let { ServiceContainer.prefs.saveCompanionConsolidationSettings(db.dbName, sessionId, it) }
        if (saved != before && saved.enabled) {
            // 共享服务商，正文仍按角色逐一索引；不提取旧聊天，不触发聊天模型。
            ServiceContainer.applicationScope.launch(Dispatchers.IO) {
                try {
                    val store = CompanionMemoryStore(db)
                    for (session in sessionDao.listAll().filter { it.companionMode }) {
                        if (!db.isOpen || ServiceContainer.prefs.companionRetrievalSettings(db.dbName) != saved) break
                        store.indexFused(session)
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { /* 新索引未就绪时，关键词检索继续可用。 */ }
            }
        }
    }

    internal suspend fun saveCompanionRecallSettings(sessionId: String, rounds: Int, tokens: Int,
        perCall: Int = com.nekobot.app.data.local.ai.CompanionRecallBudget.PER_CALL_TOKENS.coerceAtMost(tokens)) = withContext(Dispatchers.IO) {
        require(sessionDao.getById(sessionId)?.companionMode == true) { "请在单会话角色中设置回查额度" }
        ServiceContainer.prefs.saveCompanionRecallSettings(db.dbName, sessionId,
            com.nekobot.app.data.local.ai.CompanionRecallSettings(rounds, tokens, perCall))
    }
    internal fun selectCompanionConversionModel(id: String) = ServiceContainer.prefs.setCompanionConversionModel(db.dbName, id)
    internal suspend fun companionConversionErrorReports(jobId: String) = companionTransfer.errorReports(jobId)

    internal suspend fun convertCompanionTransfer(jobId: String, name: String, modelId: String,
        progress: (CompanionTransferProgress) -> Unit): String {
        val model = aiModelDao.getById(modelId)?.takeIf { it.enabled && it.purpose in setOf("chat", "compression") }
            ?: error("请选择可用的聊天模型，或在配置中添加服务商。")
        val diagnostics = CompanionConversionDiagnostics(jobId, model, appContext)
        try {
            val runtime = model.copy(maxTokens = model.maxTokens ?: 4096, stopSequences = null)
            val inputTokens = ((model.maxContextLength ?: 32768) - (runtime.maxTokens ?: 4096) - 512).coerceAtMost(64000)
            require(inputTokens >= 6000) { "所选模型可用上下文太小，请调整模型容量或选择更大上下文的模型。" }
            val sourceId = requireNotNull(db.companionTransferDao().get(jobId)).sourceSessionId
            suspend fun generateConversion(system: String, material: String, callbacks: LocalAiStreamCallbacks?): String {
                val messages = listOf(mapOf<String, Any>("role" to "system", "content" to system), mapOf<String, Any>("role" to "user", "content" to material))
                diagnostics.request(system, material)
                // 只调用用户选定的一项，不让聊天路由或其他服务商接管转换资料。
                val execution = failoverCoordinator.execute(models = listOf(runtime), purpose = "companion_conversion",
                    requiredContextTokens = estimateLocalMessagesTokens(messages)) { chosen ->
                    aiClient.chatOnce(chosen, messages, requestTag = "conversion:$jobId", streamCallbacks = callbacks).also { result ->
                        result.error?.let { throw FailoverHttpException(result.statusCode, it) }
                    }
                }
                diagnostics.response(execution.value.finishReason)
                if (callbacks != null && execution.value.finishReason in setOf("length", "max_tokens", "MAX_TOKENS")) throw IncompleteMemoryStream("truncated")
                val usage = execution.value.usage
                appendTokenUsageRecord(sessionId = sourceId, model = model.name, actualModel = model.model,
                    inputTokens = usage["prompt_tokens"] ?: usage["input_tokens"] ?: 0,
                    outputTokens = usage["completion_tokens"] ?: usage["output_tokens"] ?: 0,
                    timestamp = nowIsoTimestamp(), source = "companion_conversion", purpose = TokenStatsManager.PURPOSE_UTILITY)
                return requireCompanionConversionContent(execution.value)
            }
            return companionTransfer.execute(jobId, name, CompanionConversionRequest(model.id, "${model.name} (${model.model})", inputTokens,
                generate = { system, material -> generateConversion(system, material, null) },
                generateStream = { system, material, callbacks -> generateConversion(system, material, callbacks) }),
                progress = { value -> diagnostics.progress(value); progress(value) })
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (error: Exception) {
            val failure = diagnostics.describe(error)
            var report = diagnostics.report(error, failure)
            // 写报告失败不能覆盖真正的转换错误；当前页面仍可复制完整诊断。
            if (!runCatching { companionTransfer.saveErrorReport(jobId, report) }.getOrDefault(false)) {
                report += "\n本机保存报告失败，请在离开本页前复制。"
            }
            val exposed = if (error is CompanionConversionBlockedException) error
                else CompanionConversionCallException(report, failure.message)
            exposed.diagnosticReport = report
            throw exposed
        }
    }

    /**
     * 新建本地会话。
     *
     * @param temporary 临时会话：ID 带 [TemporarySession.ID_PREFIX] 前缀，
     *   关闭自动命名，不写入成就统计；消息与设置仅在本次进程内保留。
     */
    suspend fun createSession(
        req: CreateSessionRequest,
        temporary: Boolean = false,
        /** 首页轻聊草稿等可能被回收的会话：不参与成就统计，避免先加后删的计数噪声。 */
        reportAchievement: Boolean = true
    ): Session = withContext(Dispatchers.IO) {
        val now = nowIso()
        // 先校验选择，模型失效时保留欢迎页草稿，避免创建空会话。
        val initialOrder = req.initialChatModelId?.let { modelId ->
            val queue = getDraftChatModels(req.workspaceSetId).withPrimary(modelId)
            require(queue.customized) { ServiceContainer.getString(com.nekobot.app.R.string.chat_model_update_failed) }
            queue.models.map { it.id }
        }
        val id = if (temporary) TemporarySession.newId() else UUID.randomUUID().toString()
        val character = req.characterId?.let { characterDao.getById(it) }
        if (req.companionMode && (character == null || !req.sessionMode.equals("agent", true))) {
            throw CompanionCreationException(CompanionEligibility.MissingCharacter)
        }
        val isGroup = req.sessionMode.equals("group", ignoreCase = true)
        val groupCharacterIds = req.characterIds.orEmpty().filter { it.isNotBlank() }.distinct()
        val draft = LocalSessionEntity(
            id = id,
            name = req.name ?: character?.name ?: "新会话",
            characterId = req.characterId,
            systemPrompt = req.systemPrompt,
            firstMessage = req.firstMessage ?: character?.firstMessage,
            scenario = req.scenario ?: character?.scenario,
            senderName = req.senderName,
            senderAvatar = req.senderAvatar,
            characterName = character?.name,
            characterAvatar = character?.avatar,
            portrait = character?.portrait ?: req.senderPortrait,
            tags = req.tags?.joinToString(","),
            createdAt = now,
            updatedAt = now,
            sessionMode = req.sessionMode,
            companionMode = req.companionMode,
            companionSpeakingPrompt = if (req.companionMode) "" else null,
            companionThinkingPrompt = if (req.companionMode) "" else null,
            companionThinkingEnabled = if (req.companionMode) ServiceContainer.prefs.characterThinkingEnabled else null,
            inheritCharacter = req.companionMode,
            longConversationEnabled = req.companionMode,
            // 临时会话不做自动命名：标题固定由入口给出。
            autoNameInterval = if (temporary) 0 else 10,
            groupId = if (isGroup) "gc_${UUID.randomUUID().toString().replace("-", "").take(12)}" else null,
            characterIds = groupCharacterIds.takeIf { isGroup }
                ?.let { gson.toJson(it) },
            groupConfig = req.groupConfig?.takeIf { isGroup }?.toString()
        )
        val entity = workspaceSetMutationLock.withLock {
            // 工作集只对本地 Agent 会话生效；临时会话不落成员标记（进程结束就没了）。
            val workspaceSet = req.workspaceSetId
                ?.trim()
                ?.takeIf { it.isNotEmpty() && !temporary && !req.companionMode && req.sessionMode.equals("agent", true) }
                ?.let { db.workspaceSetDao().getById(it) }
            val workspaceSetId = workspaceSet?.id
            val projectMode = workspaceSet?.projectData()?.tools
            val entity = if (workspaceSetId == null) draft else draft.copy(workspaceSetId = workspaceSetId)
            db.withTransaction {
                com.nekobot.app.data.local.db.FusedCompanionSchema.installTriggers(db.openHelper.writableDatabase)
                if (req.companionMode) {
                    CompanionCreation(db).requireNew(req.characterId)
                } else {
                    // 普通角色与群聊入口同样不能绕过 Agent 角色的独占归属；
                    // 归属已悬空（窗口被删除）时 boundSession 会先释放，不再挡住新建。
                    (groupCharacterIds + listOfNotNull(req.characterId)).distinct().forEach { characterId ->
                        CompanionCreation(db).boundSession(characterId)?.let { bound ->
                            throw CompanionCreationException(CompanionEligibility.Existing(bound.id))
                        }
                    }
                }
                sessionDao.upsert(entity)
                if (entity.companionMode) {
                    CompanionMemoryStore(db).ensureScope(entity)
                    db.companionExamplesDao().save(com.nekobot.app.data.local.db.CompanionExamplesEntity(entity.id, "waiting"))
                }
            }
            if (initialOrder != null) ServiceContainer.prefs.setSessionChatModelOrder(id, initialOrder, db.dbName)
            projectTools.update(id, projectMode)
            // 成员标记写盘：新会话的工作区直接指向工作集共享目录
            if (workspaceSetId != null) {
                appContext?.filesDir?.let { filesDir ->
                    LocalWorkspaceStorage.resolveWorkspaceSet(filesDir, workspaceSetId)
                    LocalWorkspaceStorage.bindSession(filesDir, id, workspaceSetId)
                }
            }
            entity
        }

        // 新建本地 Agent 会话可沿用 Agent 设置中的默认 YOLO 状态；临时会话默认不授权。
        if (!temporary &&
            req.sessionMode.equals("agent", ignoreCase = true) &&
            ServiceContainer.prefs.agentDefaultYoloEnabled
        ) {
            localExecAuthorizationManager.enableYolo(id)
        }

        // 成就触发：会话数量（临时会话不计入）
        if (!temporary && reportAchievement) kotlin.runCatching {
            reportAchievementProgress(
                AchievementManager.Target.Metric.SESSIONS,
                sessionDao.count().toLong()
            )
        }

        if (character != null && (req.companionMode || req.sessionMode.equals("character", ignoreCase = true))) {
            initializeSessionRelationship(
                characterId = character.id,
                sessionId = id,
                source = if (req.companionMode) RELATIONSHIP_STATE_SOURCE_INITIAL else req.relationshipStateSource
            )
            if (!req.initialRelationshipOverride.isNullOrEmpty()) {
                applyRelationshipOverrides(character.id, id, req.initialRelationshipOverride)
            }
        }

        // 角色会话：若角色有 firstMessage，自动插入一条 assistant 消息到数据库
        // （agent 模式不插入，agent 会话由用户主动发起）。
        // 多开场白：把主开场白与备用开场白一并写成候选，进入会话即可左右滑动切换。
        val firstMsg = req.firstMessage ?: character?.firstMessage ?: character?.greeting
        if (!firstMsg.isNullOrBlank() && (req.companionMode || !req.sessionMode.equals("agent", ignoreCase = true))) {
            val msgId = UUID.randomUUID().toString()
            val charStateObj = character?.state?.let {
                runCatching { JsonParser.parseString(it).asJsonObject }.getOrNull()
            }
            val greetingOptions = character?.let {
                GreetingProfileCodec.options(it.firstMessage ?: it.greeting, LocalPromptBuilder.parseStringList(it.alternateGreetings), charStateObj)
            }.orEmpty().filter { it.text.isNotBlank() }.distinctBy { it.text }
            val optionByText = greetingOptions.associateBy { it.text }
            val orderedTexts = buildList {
                if (greetingOptions.isNotEmpty()) {
                    if (firstMsg !in optionByText) add(firstMsg)
                    greetingOptions.forEach { if (it.text !in this) add(it.text) }
                } else {
                    add(firstMsg)
                }
            }
            val selectedIndex = orderedTexts.indexOf(firstMsg).coerceAtLeast(0)
            val multiGreeting = orderedTexts.size > 1
            val baseScene = SceneCodec.settings(entity.sceneSettings)
            val selectedOptionScene = sceneValuesForGreeting(
                baseScene,
                optionByText[firstMsg]?.profile?.scene.orEmpty() + req.initialSceneOverride.orEmpty()
            )
            var framesJson: String? = null
            orderedTexts.forEachIndexed { index, text ->
                val profileScene = optionByText[text]?.profile?.scene.orEmpty()
                val extra = profileScene + (if (index == selectedIndex) req.initialSceneOverride.orEmpty() else emptyMap())
                if (baseScene.enabled || extra.isNotEmpty()) {
                    val values = sceneValuesForGreeting(baseScene, extra)
                    if (values.isNotEmpty()) framesJson = SceneCodec.put(framesJson, index, baseScene.copy(values = values))
                }
            }
            val newSceneSettings = if (selectedOptionScene.isNotEmpty() && (baseScene.enabled || req.initialSceneOverride != null)) {
                SceneCodec.encode(baseScene.copy(values = selectedOptionScene), entity.sceneSettings, initial = true)
            } else null
            if (newSceneSettings != null) sessionDao.setSceneSettings(id, newSceneSettings)

            messageDao.upsert(
                LocalMessageEntity(
                    id = msgId,
                    sessionId = id,
                    role = "assistant",
                    content = firstMsg,
                    sender = character?.name,
                    timestamp = System.currentTimeMillis().toString(),
                    createdAt = now,
                    variantIndex = selectedIndex,
                    variantCount = if (multiGreeting) orderedTexts.size else 0,
                    sceneFrames = framesJson
                )
            )
            if (multiGreeting) {
                messageVariantDao.upsertAll(
                    orderedTexts.mapIndexed { index, text ->
                        LocalMessageVariantEntity(
                            id = UUID.randomUUID().toString(),
                            messageId = msgId,
                            sessionId = id,
                            variantIndex = index,
                            content = text,
                            model = null,
                            createdAt = now
                        )
                    }
                )
            }
            sessionDao.touch(id, firstMsg.take(200), 1, now)
        }

        entity.toSession()
    }

    /**
     * 导入会话：兼容三种导出格式并写入本地 Room。
     *
     * 支持的 JSON 格式：
     * 1. 本地导出：{session:{...}, messages:[...], exported_at, exported_by}
     * 2. nekobot 远程导出：{version, type:"nbot_session_export", sessions:[{...含内嵌 messages...}]}
     * 3. 单个 session 对象：{id, name, messages:[...], ...}
     *
     * 每个会话生成新 UUID 避免与现有会话冲突；跳过 system 角色消息（本地模式 system_prompt 存于 session 表）。
     */
    suspend fun importSessions(payload: JsonElement): SessionImportResult = withContext(Dispatchers.IO) {
        val parsed = normalizeImportPayload(payload)
        if (parsed.isEmpty()) return@withContext SessionImportResult(0, 0, emptyList())

        val now = nowIso()
        var imported = 0
        val errors = mutableListOf<String>()

        parsed.forEachIndexed { idx, (sessionObj, messagesArr) ->
            try {
                val newId = UUID.randomUUID().toString()
                val entity = mapJsonToSessionEntity(sessionObj, messagesArr, newId, now)
                sessionDao.upsert(entity)

                // 映射并写入消息（跳过 system 消息）
                val msgEntities = mapJsonToMessageEntities(messagesArr, newId, now)
                if (msgEntities.isNotEmpty()) {
                    messageDao.upsertAll(msgEntities)
                    val lastContent = msgEntities.last().content
                    // 保留导出时的最后更新时间：历史会话导入后仍按原时间排序，
                    // 而不是把数百条旧会话都挤成「刚刚」。
                    sessionDao.touch(newId, lastContent.take(200), msgEntities.size, entity.updatedAt)
                }
                imported++
            } catch (e: Exception) {
                errors.add("Session #${idx + 1}: ${e.message ?: "unknown"}")
            }
        }
        SessionImportResult(imported, parsed.size - imported, errors)
    }

    /** 将多种导出格式统一归一化为 (sessionObj, messagesArr) 列表。 */
    private fun normalizeImportPayload(payload: JsonElement): List<Pair<JsonObject, JsonArray>> {
        if (!payload.isJsonObject) {
            // 顶层是数组：视为多会话列表
            if (payload.isJsonArray) {
                return payload.asJsonArray.mapNotNull { el ->
                    if (el.isJsonObject) extractSessionWithMessages(el.asJsonObject) else null
                }
            }
            return emptyList()
        }
        val obj = payload.asJsonObject

        // 格式 2：nekobot 远程导出
        if (obj.str("type") == "nbot_session_export") {
            val arr = obj.getAsJsonArray("sessions") ?: return emptyList()
            return arr.mapNotNull { el ->
                if (el.isJsonObject) extractSessionWithMessages(el.asJsonObject) else null
            }
        }

        // 格式 1：本地导出 {session, messages}
        val sessionEl = obj.get("session")
        if (sessionEl?.isJsonObject == true) {
            val msgs = obj.getAsJsonArray("messages") ?: JsonArray()
            return listOf(sessionEl.asJsonObject to msgs)
        }

        // 格式 3：{sessions: [...]}
        val sessionsArr = obj.getAsJsonArray("sessions")
        if (sessionsArr != null) {
            return sessionsArr.mapNotNull { el ->
                if (el.isJsonObject) extractSessionWithMessages(el.asJsonObject) else null
            }
        }

        // 格式 4：单个 session 对象（含 messages 或 name/id 字段）
        if (obj.has("messages") || obj.has("name") || obj.has("id") || obj.has("role")) {
            return listOf(extractSessionWithMessages(obj))
        }
        return emptyList()
    }

    /** 从 session 对象提取 (session, messages)，messages 内嵌或不存在。 */
    private fun extractSessionWithMessages(sessionObj: JsonObject): Pair<JsonObject, JsonArray> {
        val msgs = sessionObj.getAsJsonArray("messages") ?: JsonArray()
        return sessionObj to msgs
    }

    /** 把 JSON session 对象映射为 [LocalSessionEntity]，生成新 ID。 */
    private fun mapJsonToSessionEntity(
        sessionObj: JsonObject,
        messagesArr: JsonArray,
        newId: String,
        now: String
    ): LocalSessionEntity {
        require(sessionObj.boolVal("companion_mode", "companionMode") != true) {
            "长久陪伴须通过数据导入与导出恢复完整备份（包括记忆、来源和整理进度），不能作为普通聊天 JSON 导入"
        }
        // system_prompt：优先 session 字段，否则从 messages 里找 role==system 的消息
        var systemPrompt = sessionObj.str("system_prompt", "systemPrompt")
        if (systemPrompt.isNullOrBlank()) {
            systemPrompt = messagesArr.firstOrNull { el ->
                el.isJsonObject && (el.asJsonObject.str("role")?.equals("system", ignoreCase = true) == true)
            }?.asJsonObject?.str("content")
        }

        val tagsArr = sessionObj.getAsJsonArray("tags")
        val charIdsArr = sessionObj.getAsJsonArray("character_ids")
            ?: sessionObj.getAsJsonArray("characterIds")
        val disabledKeysArr = sessionObj.getAsJsonArray("disabled_prompt_keys")
            ?: sessionObj.getAsJsonArray("disabledPromptKeys")

        val sessionMode = sessionObj.str("session_mode", "sessionMode") ?: "character"
        val isGroup = sessionMode.equals("group", ignoreCase = true)
        val groupCharacterIds = charIdsArr?.mapNotNull { el ->
            el.takeIf { !it.isJsonNull }?.asString
        }?.filter { it.isNotBlank() }?.distinct() ?: emptyList()

        return LocalSessionEntity(
            id = newId,
            name = sessionObj.str("name") ?: "Imported ${newId.take(8)}",
            characterId = sessionObj.str("character_id", "characterId"),
            systemPrompt = systemPrompt,
            firstMessage = sessionObj.str("first_message", "firstMessage"),
            scenario = sessionObj.str("scenario"),
            senderName = sessionObj.str("sender_name", "senderName"),
            senderAvatar = sessionObj.str("sender_avatar", "senderAvatar"),
            characterName = sessionObj.str("character_name", "characterName"),
            characterAvatar = sessionObj.str("character_avatar", "characterAvatar"),
            portrait = sessionObj.str("portrait", "portrait_url", "character_portrait", "character_portrait_url"),
            tags = tagsArr?.mapNotNull { el -> el.takeIf { !it.isJsonNull }?.asString }
                ?.joinToString(","),
            favorite = sessionObj.boolVal("favorite") ?: false,
            pinned = sessionObj.boolVal("pinned") ?: false,
            archived = sessionObj.boolVal("archived") ?: false,
            createdAt = sessionObj.str("created_at", "createdAt") ?: now,
            updatedAt = sessionObj.str("updated_at", "updatedAt") ?: now,
            plotMode = sessionObj.boolVal("plot_mode", "plotMode") ?: false,
            plotRealTimeSync = sessionObj.boolVal("plot_realtime_sync", "plot_real_time_sync") ?: false,
            plotChoiceStyle = sessionObj.str("plot_choice_style", "plotChoiceStyle"),
            plotOutline = sessionObj.str("plot_outline", "plotOutline"),
            userPersona = sessionObj.str("user_persona", "userPersona"),
            autoStateInterval = sessionObj.intVal("auto_state_interval", "autoStateInterval") ?: 2,
            autoNameInterval = sessionObj.intVal("auto_name_interval", "autoNameInterval") ?: 10,
            disabledPromptKeys = disabledKeysArr?.mapNotNull { el ->
                el.takeIf { !it.isJsonNull }?.asString
            }?.joinToString(","),
            customPrompts = sessionObj.jsonStr("custom_prompts", "customPrompts"),
            ttsConfig = sessionObj.jsonStr("tts_config", "ttsConfig"),
            shareConfig = sessionObj.jsonStr("share_config", "shareConfig"),
            proactiveChat = sessionObj.jsonStr("proactive_chat", "proactiveChat"),
            groupConfig = sessionObj.jsonStr("group_config", "groupConfig")?.takeIf { isGroup },
            sessionMode = sessionMode,
            inheritCharacter = sessionObj.boolVal("inherit_character", "inheritCharacter") ?: false,
            inheritCharacterGreeting = sessionObj.boolVal("inherit_character_greeting", "inheritCharacterGreeting") ?: false,
            delayReplyEnabled = sessionObj.boolVal("delay_reply_enabled", "delayReplyEnabled") ?: false,
            delayReplyDelaySeconds = sessionObj.intVal("delay_reply_delay_seconds", "delayReplyDelaySeconds") ?: 2,
            groupId = if (isGroup) "gc_${UUID.randomUUID().toString().replace("-", "").take(12)}" else null,
            characterIds = if (isGroup && groupCharacterIds.isNotEmpty()) gson.toJson(groupCharacterIds) else null
        )
    }

    /** 把 JSON messages 数组映射为 [LocalMessageEntity] 列表，跳过 system 消息。 */
    private fun mapJsonToMessageEntities(
        messagesArr: JsonArray,
        sessionId: String,
        now: String
    ): List<LocalMessageEntity> {
        val result = mutableListOf<LocalMessageEntity>()
        messagesArr.forEach { el ->
            if (!el.isJsonObject) return@forEach
            val m = el.asJsonObject
            val role = m.str("role") ?: return@forEach
            // 跳过 system 消息：本地模式 system_prompt 存于 session 表，避免上下文重复
            if (role.equals("system", ignoreCase = true)) return@forEach
            // 跳过进度卡片类型消息（thinking_card），不作为常规消息导入
            val type = m.str("type")
            if (type?.equals("thinking_card", ignoreCase = true) == true) return@forEach

            val content = m.str("content") ?: ""
            val ts = m.str("timestamp") ?: m.str("created_at", "createdAt")
                ?: System.currentTimeMillis().toString()
            val createdAt = m.str("created_at", "createdAt") ?: now
            val thinkingCardsEl = m.get("thinking_cards") ?: m.get("thinkingCards")
            val toolCallHistoryEl = m.get("tool_call_history") ?: m.get("toolCallHistory")

            result.add(
                LocalMessageEntity(
                    id = UUID.randomUUID().toString(),
                    sessionId = sessionId,
                    role = role,
                    content = content,
                    reasoningContent = m.str("reasoning_content", "thinking_content", "reasoningContent"),
                    sender = m.str("sender", "sender_name", "character_name"),
                    timestamp = ts,
                    model = m.str("model"),
                    inputTokens = m.intVal("input_tokens", "inputTokens"),
                    outputTokens = m.intVal("output_tokens", "outputTokens"),
                    audioUrl = m.str("audio_url", "audioUrl"),
                    createdAt = createdAt,
                    thinkingCards = thinkingCardsEl?.takeIf { !it.isJsonNull }?.toString(),
                    toolCallHistory = toolCallHistoryEl?.takeIf { !it.isJsonNull }?.toString()
                )
            )
        }
        return result
    }

    // ---- JsonObject 取值辅助（兼容 snake_case / camelCase 多键名）----
    private fun JsonObject.str(vararg keys: String): String? {
        for (k in keys) {
            val el = get(k) ?: continue
            if (el.isJsonPrimitive) {
                val v = el.asString
                if (v.isNotEmpty()) return v
            }
        }
        return null
    }

    private fun JsonObject.boolVal(vararg keys: String): Boolean? {
        for (k in keys) {
            val el = get(k) ?: continue
            if (el.isJsonPrimitive) {
                return runCatching { el.asBoolean }.getOrNull()
            }
        }
        return null
    }

    private fun JsonObject.intVal(vararg keys: String): Int? {
        for (k in keys) {
            val el = get(k) ?: continue
            if (el.isJsonPrimitive) {
                return runCatching { el.asInt }.getOrNull()
            }
        }
        return null
    }

    private fun JsonObject.jsonStr(vararg keys: String): String? {
        for (k in keys) {
            val el = get(k) ?: continue
            if (el.isJsonNull) continue
            return el.toString()
        }
        return null
    }

    /**
     * 为新角色会话保存独立的六维状态。
     * 继承时优先采用最近一轮真实对话快照；旧数据没有快照时再读取最近保存的关系行。
     */
    private suspend fun initializeSessionRelationship(
        characterId: String,
        sessionId: String,
        source: String
    ) {
        val targetId = sessionRelationshipTargetId(sessionId)
        val now = nowIso()
        val inherited = if (source != RELATIONSHIP_STATE_SOURCE_INITIAL) {
            db.stateSnapshotDao().getLatestForCharacter(characterId)?.let { snapshot ->
                RelationshipState(
                    characterId = characterId,
                    targetId = targetId,
                    affection = snapshot.affection,
                    trust = snapshot.trust,
                    familiarity = snapshot.familiarity,
                    dependency = snapshot.dependency,
                    security = snapshot.security,
                    jealousy = snapshot.jealousy,
                    updatedAt = now
                )
            } ?: db.relationshipDao().getLatestForCharacter(characterId, targetId)?.let { entity ->
                RelationshipState.fromJson(entity.dataJson).copy(
                    characterId = characterId,
                    targetId = targetId,
                    updatedAt = now
                )
            }
        } else {
            null
        }

        val relationship = inherited ?: relationshipStateFromInitial(
            characterId = characterId,
            targetId = targetId,
            initialState = LocalProfileRepository(characterDao).getById(characterId)?.initialState.orEmpty(),
            updatedAt = now
        )
        LocalRelationshipRepository(db.relationshipDao()).save(relationship)
    }

    suspend fun updateSession(
        id: String,
        name: String? = null,
        systemPrompt: String? = null,
        favorite: Boolean? = null,
        pinned: Boolean? = null,
        tags: List<String>? = null,
        plotMode: Boolean? = null,
        plotRealTimeSync: Boolean? = null,
        plotChoiceStyle: String? = null,
        plotOutline: String? = null,
        userPersona: String? = null,
        characterIds: List<String>? = null,
        autoStateInterval: Int? = null,
        autoNameInterval: Int? = null,
        disabledPromptKeys: List<String>? = null,
        isPublic: Boolean? = null,
        proactiveChat: String? = null,
        ttsConfig: String? = null,
        shareConfig: String? = null,
        archived: Boolean? = null,
        inheritCharacter: Boolean? = null,
        inheritCharacterGreeting: Boolean? = null,
        longConversationEnabled: Boolean? = null,
        delayReplyEnabled: Boolean? = null,
        delayReplyDelaySeconds: Int? = null,
        updateListTitle: Boolean = false
    ) = withContext(Dispatchers.IO) {
        val entity = sessionDao.getById(id) ?: run {
            LocalLogger.d(TAG, "updateSession: entity not found for id=$id")
            return@withContext
        }
        LocalLogger.d(TAG, "updateSession: isPublic=$isPublic, entity.isPublic=${entity.isPublic}, ttsConfig=$ttsConfig, shareConfig=$shareConfig")
        val explicitTitle = if (updateListTitle) {
            requireNotNull(name?.trim()?.takeIf(String::isNotEmpty)) { "会话名称不能为空" }
        } else null
        val updated = entity.copy(
            name = explicitTitle ?: name ?: entity.name,
            listTitleOverride = explicitTitle ?: entity.listTitleOverride,
            systemPrompt = systemPrompt ?: entity.systemPrompt,
            favorite = favorite ?: entity.favorite,
            pinned = pinned ?: entity.pinned,
            tags = tags?.let { it.joinToString(",") } ?: entity.tags,
            plotMode = plotMode ?: entity.plotMode,
            plotRealTimeSync = plotRealTimeSync ?: entity.plotRealTimeSync,
            plotChoiceStyle = plotChoiceStyle ?: entity.plotChoiceStyle,
            plotOutline = plotOutline ?: entity.plotOutline,
            userPersona = userPersona ?: entity.userPersona,
            characterIds = characterIds?.filter { it.isNotBlank() }?.distinct()
                ?.let { gson.toJson(it) } ?: entity.characterIds,
            autoStateInterval = autoStateInterval ?: entity.autoStateInterval,
            autoNameInterval = autoNameInterval ?: entity.autoNameInterval,
            disabledPromptKeys = disabledPromptKeys?.let { it.joinToString(",") } ?: entity.disabledPromptKeys,
            isPublic = isPublic ?: entity.isPublic,
            proactiveChat = proactiveChat ?: entity.proactiveChat,
            ttsConfig = ttsConfig ?: entity.ttsConfig,
            shareConfig = shareConfig ?: entity.shareConfig,
            archived = archived ?: entity.archived,
            inheritCharacter = inheritCharacter ?: entity.inheritCharacter,
            inheritCharacterGreeting = inheritCharacterGreeting ?: entity.inheritCharacterGreeting,
            longConversationEnabled = longConversationEnabled ?: entity.longConversationEnabled,
            delayReplyEnabled = delayReplyEnabled ?: entity.delayReplyEnabled,
            delayReplyDelaySeconds = delayReplyDelaySeconds ?: entity.delayReplyDelaySeconds,
            updatedAt = nowIso()
        )
        // Existing imported history must not trigger hundreds of paid summary calls on the
        // first reply. Keep a small original tail and make older original messages searchable;
        // only an explicit backfill action may generate their episodic summaries.
        val initialSummary = if (!updated.usesCompanionMemory() && longConversationEnabled == true && !entity.longConversationEnabled &&
            updated.sessionMode.equals("agent", true) && updated.inheritCharacter &&
            !hasValidAgentSummaryBoundary(id)
        ) prepareUnindexedHistoryBoundary(id) else null
        // 使用 @Update 而非 upsert(@Insert REPLACE)，避免触发外键级联删除消息。
        // 模式开关与初始边界同时提交，进程中断不会只留下模式却没有边界。
        db.withTransaction {
            sessionDao.update(updated)
            initialSummary?.let { (summary, retainedEndId) ->
                messageDao.upsert(summary)
                sessionDao.updateLongConversationTailUntilId(id, retainedEndId)
            }
        }
        if (updated.usesCompanionMemory() && !entity.usesCompanionMemory()) {
            CompanionMemoryStore(db).ensureScope(updated)
        }
        // 额外用直接 SQL 确保 is_public / share_config / tts_config / proactive_chat 落库
        // （@Update 理论上会更新所有字段，但实测 is_public 等新增列偶发不生效，此处兜底）
        if (isPublic != null || shareConfig != null || ttsConfig != null || proactiveChat != null) {
            sessionDao.updatePublicShareConfig(
                id = id,
                isPublic = updated.isPublic,
                shareConfig = updated.shareConfig,
                ttsConfig = updated.ttsConfig,
                proactiveChat = updated.proactiveChat,
                updatedAt = nowIso()
            )
        }
        if (favorite != null) {
            reportAchievementProgress(
                AchievementManager.Target.Metric.FAVORITE_SESSIONS,
                sessionDao.countFavorites().toLong()
            )
        }
        if (proactiveChat != null) {
            scheduleProactiveSession(updated)
        }
        // 剧情模式 / 同步现实时间 / 归档状态 / 继承角色能力变化时，
        // 同步「角色自我生活」后台静默心跳（继承开关决定 Agent 会话是否有资格运行）
        if (
            plotMode != null ||
            plotRealTimeSync != null ||
            archived != null ||
            inheritCharacter != null
        ) {
            scheduleLifeSimSession(updated)
        }
        // 开启「继承完整角色能力」时补齐角色开场白与关系状态初始化。
        if (inheritCharacter == true) {
            ensureInheritedCharacterSetup(updated)
        }
        LocalLogger.d(TAG, "updateSession: updated.isPublic=${updated.isPublic}, updated.ttsConfig=${updated.ttsConfig}, updated.shareConfig=${updated.shareConfig}")
    }

    /** Zero-model-call on-ramp for an already large imported conversation. */
    private suspend fun prepareUnindexedHistoryBoundary(sessionId: String): Pair<LocalMessageEntity, String?>? {
        // A short conversation should keep all original turns. The no-cost placeholder is
        // only for genuinely large imported/forked history or an unusually long natural chat.
        if (messageDao.countVisibleFinalBySession(sessionId) <= 1_500) return null
        val scanned = messageDao.listRecentRows(sessionId, 96).asReversed().map { it.message }
        val recent = scanned.filter { it.role == "user" || it.role == "assistant" }
        // The current user message may already be persisted when this on-ramp runs. It is
        // not a complete turn and must stay AFTER the boundary, not cause the whole recent
        // window to be hidden behind an unindexed placeholder.
        val completed = recent.dropLastWhile { it.role == "user" }
        val split = splitLongConversationHistory(completed, maxRecentTokens = 4_000)
        // The scan may contain only short complete turns; the oldest scanned row still has to
        // anchor the placeholder so a huge older history is not left without a boundary.
        val anchorId = resolveUnindexedAnchorId(split, scanned) ?: return null
        val boundary = scanned.firstOrNull { it.id == anchorId } ?: return null
        val now = nowIso()
        return boundary.copy(
            id = UUID.randomUUID().toString(),
            role = "system",
            content = "$AGENT_CONTEXT_SUMMARY_PREFIX\n$UNINDEXED_HISTORY_NOTICE",
            reasoningContent = null,
            sender = "system",
            timestamp = now,
            model = null,
            inputTokens = null,
            outputTokens = null,
            audioUrl = null,
            audioUpdatedAt = null,
            createdAt = now,
            thinkingCards = null,
            toolCallHistory = null,
            source = "$AGENT_CONTEXT_SUMMARY_SOURCE$AGENT_CONTEXT_SUMMARY_SOURCE_SEPARATOR${boundary.id}",
            knowledgeCitations = null,
            routingDecisionId = null
        ) to split.recentEndId
    }

    private suspend fun hasValidAgentSummaryBoundary(sessionId: String): Boolean {
        val boundaryId = messageDao.latestAgentSummaryBySession(sessionId)
            ?.agentContextSummaryBoundaryId() ?: return false
        return messageDao.getById(boundaryId)?.let { it.sessionId == sessionId && !it.deleted } == true
    }

    /** Short naturally-grown sessions need no boundary until they approach an unsafe row count. */
    private suspend fun ensureLongConversationBoundary(sessionId: String) {
        val session = sessionDao.getById(sessionId) ?: return
        if (session.usesCompanionMemory()) return
        if (!session.longConversationEnabled || !session.sessionMode.equals("agent", true)) return
        if (hasValidAgentSummaryBoundary(sessionId)) return
        if (messageDao.countVisibleFinalBySession(sessionId) <= 1_500) {
            // A small restored/edited session can safely use all its original rows. Remove
            // dangling old summaries first so a stale fact is not injected alongside them.
            if (messageDao.latestAgentSummaryBySession(sessionId) != null) db.withTransaction {
                messageDao.listBySession(sessionId)
                    .filter(LocalMessageEntity::isAgentContextSummary)
                    .forEach { messageDao.deleteById(it.id) }
                sessionDao.updateLongConversationTailUntilId(sessionId, null)
            }
            return
        }
        val pending = prepareUnindexedHistoryBoundary(sessionId) ?: return
        db.withTransaction {
            if (!hasValidAgentSummaryBoundary(sessionId)) {
                messageDao.upsert(pending.first)
                sessionDao.updateLongConversationTailUntilId(sessionId, pending.second)
            }
        }
    }

    /**
     * Agent 会话开启「继承完整角色能力」后的补齐动作：
     * 1. 按需插入角色卡开场白（仅在开关开启、会话还没有任何消息时插入一次）；
     * 2. 从其他会话继承六维关系状态（角色运行时本身也会懒创建，这里保持与角色会话一致）。
     */
    private suspend fun ensureInheritedCharacterSetup(session: LocalSessionEntity) {
        if (!session.inheritCharacter) return
        if (!session.sessionMode.equals("agent", ignoreCase = true)) return
        val characterId = session.characterId?.takeIf { it.isNotBlank() } ?: return
        val character = characterDao.getById(characterId) ?: return

        if (session.inheritCharacterGreeting) {
            insertCharacterGreetingIfEmpty(session, character)
        }

        // 关系状态：仅在该会话还没有自己的关系状态时，才从其他会话继承已有进度
        // （角色运行时本来也会懒创建；这里与角色会话创建时的行为保持一致）。
        // 已有进度时绝不覆盖，避免开启开关就把当前会话的关系数值重置掉。
        val targetId = sessionRelationshipTargetId(session.id)
        val existing = runCatching { db.relationshipDao().get(characterId, targetId) }.getOrNull()
        if (existing == null) {
            runCatching {
                initializeSessionRelationship(
                    characterId = characterId,
                    sessionId = session.id,
                    source = RELATIONSHIP_STATE_SOURCE_INHERIT
                )
            }.onFailure {
                LocalLogger.w(TAG, R.string.log_repo_inherit_rel_init_failed, it.message)
            }
        }
    }

    /**
     * 角色开场白补插：只对「Agent + 继承角色能力 + 使用角色开场白」且**尚无任何消息**的会话
     * 生效，避免在已有对话中途插入一条突兀的开场白。
     */
    private suspend fun insertCharacterGreetingIfEmpty(
        session: LocalSessionEntity,
        character: LocalCharacterEntity
    ) {
        val greeting = session.firstMessage?.takeIf { it.isNotBlank() }
            ?: character.firstMessage?.takeIf { it.isNotBlank() }
            ?: character.greeting?.takeIf { it.isNotBlank() }
            ?: return
        if (messageDao.listBySession(session.id).isNotEmpty()) return
        val now = nowIso()
        messageDao.upsert(
            LocalMessageEntity(
                id = UUID.randomUUID().toString(),
                sessionId = session.id,
                role = "assistant",
                content = greeting,
                sender = character.name,
                timestamp = System.currentTimeMillis().toString(),
                createdAt = now
            )
        )
        sessionDao.touch(session.id, greeting.take(200), 1, now)
        LocalLogger.i(TAG, R.string.log_repo_inherit_greeting, session.id, character.id)
    }

    suspend fun deleteSession(id: String) = withContext(Dispatchers.IO) {
        activeExperienceBackfills[id]?.cancel()
        com.nekobot.app.data.local.ai.SubagentTaskStore.clearSession(id)
        // 先清理该会话的剧情选项缓存（不影响 token 用量）
        appContext?.let { context ->
            LocalPlotStoryStore.runIfActiveProfile(db.dbName, plotStoryOwner) {
                LocalPlotStoryStore.removePlotChoices(context, db.dbName, id)
            }
        }
        localBrowserTools.remove(id)?.close()
        projectTools.update(id, null)
        // 会话退出工作集：只删成员标记与来源记录，共享目录里的文件属于整个工作集，不随会话删除
        appContext?.filesDir?.let { filesDir ->
            runCatching { LocalWorkspaceStorage.bindSession(filesDir, id, null) }
            runCatching { WorkspaceSetProvenance.forgetSession(filesDir, id) }
        }
        LocalLinuxSandboxCoordinator.stopSession(id)
        LocalLinuxSandboxCoordinator.stopTerminal(id)
        automationScheduler?.cancelProactive(id)
        appContext?.let { com.nekobot.app.data.local.ai.SandboxEnvironmentStore.get(it).replace(emptyMap(), id, db.dbName) }
        automationScheduler?.cancelLifeSim(id)
        messageImageDao.listBySession(id).forEach { image ->
            image.filePath?.let(::deleteMessageImageFile)
        }
        messageImageDao.deleteBySession(id)
        experienceBackfillLocks.getOrPut(id) { Mutex() }.withLock {
            historyCopyMutationLock.withLock {
                invalidateHistoryCopy(id)
                db.withTransaction {
                    sessionDao.deleteById(id)
                    // 归属行只对仍然存在的窗口有意义：窗口删除后必须释放，
                    // 否则角色卡会读到悬空归属而打不开，该角色也无法再建窗口。
                    db.companionMemoryDao().eraseOwnerBySession(id)
                }
            }
        }
        // 会话级设置（自动技能沉淀提示 / 审查计数）随会话一起清理，避免残留无用键。
        ServiceContainer.prefs.clearAgentSkillNotice(id)
        // 自动长期记忆的会话级提示同理（记忆内容本身是跨会话共享的，不在这里删除）。
        ServiceContainer.prefs.clearAgentMemoryNotice(id)
        ServiceContainer.prefs.clearCompanionRecallSession(db.dbName, id)
        ServiceContainer.prefs.setSessionChatModelOrder(id, emptyList(), db.dbName)
        // 会话级联已删除根任务/证据索引；清理私有证据目录中的孤立正文。
        appContext?.let { context ->
            runCatching {
                com.nekobot.app.data.local.ai.AgentEvidenceStore(
                    rootDir = java.io.File(context.filesDir, "agent-evidence"),
                    profileId = db.dbName,
                    index = com.nekobot.app.data.local.ai.RoomAgentEvidenceIndex(db)
                ).cleanupOrphans()
            }.onFailure { error ->
                LocalLogger.w(TAG, "会话删除后清理 Agent 证据失败：${error.message}", error)
            }
        }
        if (TemporarySession.isTemporary(id)) {
            // 临时会话不保留旁路记录：路由日志与消息收藏没有会话外键，不会随会话级联删除。
            runCatching { db.routingDecisionLogDao().deleteBySession(id) }
                .onFailure {
                    LocalLogger.w(TAG, R.string.log_repo_temp_session_purge_failed, "$id: ${it.message}")
                }
            runCatching { db.messageFavoriteDao().deleteBySession(id) }
        }
    }

    /**
     * 清理所有临时会话（连同消息、图片与会话级设置）。
     *
     * 应用启动与切换档案时调用：临时会话只服务当前进程，
     * 上一次运行遗留的数据不能变成历史记录。
     */
    suspend fun purgeTemporarySessions() = withContext(Dispatchers.IO) {
        sessionDao.listTemporaryIds()
            .filter(TemporarySession::isStale)
            .forEach { id ->
                try {
                    deleteSession(id)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    LocalLogger.w(TAG, R.string.log_repo_temp_session_purge_failed, error.message)
                }
            }
    }

    suspend fun listSessionSummaries(): List<Session> = sessionListStore.summaries()

    suspend fun listSessionPage(query: com.nekobot.app.data.model.SessionListQuery): com.nekobot.app.data.model.SessionListPage =
        sessionListStore.page(query)

    /** 与仓库一起取消，切换档案后不会继续读取旧数据库。 */
    fun scheduleTemporarySessionCleanup() {
        subagentScope.launch {
            try {
                purgeTemporarySessions()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LocalLogger.w(TAG, R.string.log_repo_temp_session_purge_failed, error.message)
            }
        }
    }

    /**
     * 重新扫描当前本地 Profile 的自动化配置。
     * 应用启动、切换本地数据库或从远程模式返回本地模式时调用。
     */
    suspend fun syncAutomationSchedules() = withContext(Dispatchers.IO) {
        db.taskDao().listAll().forEach { scheduleTask(it, preserveExisting = true) }
        db.workflowDao().listAll().forEach { scheduleWorkflow(it, preserveExisting = true) }
        val sessions = sessionDao.listAll().filterNot { TemporarySession.isStale(it.id) }
        sessions.forEach { scheduleProactiveSession(it, replaceExisting = false) }
        sessions.forEach { scheduleLifeSimSession(it, replaceExisting = false) }
    }

    /**
     * 主动聊天使用固定间隔，基线取最近一次真实用户活动与最近一次主动回复中的较新者。
     * 用户重新发言会立即重置下一次触发时间；主动聊天不使用指数退避。
     */
    private suspend fun scheduleProactiveSession(
        session: LocalSessionEntity,
        replaceExisting: Boolean = true,
        appendAfterCurrent: Boolean = false
    ) {
        val config = session.proactiveChat
            ?.let { runCatching { JsonParser.parseString(it).asJsonObject }.getOrNull() }
        val enabled = config?.get("enabled")?.let { runCatching { it.asBoolean }.getOrNull() } == true
        if (
            !enabled ||
            session.archived ||
            session.sessionMode.equals("group", ignoreCase = true)
        ) {
            automationScheduler?.cancelProactive(session.id)
            return
        }
        val latestUser = messageDao.latestUserBySession(session.id)
        if (latestUser == null) {
            automationScheduler?.cancelProactive(session.id)
            return
        }
        val latestProactive = messageDao.latestBySource(session.id, "proactive_chat")
        val userAt = parseStoredInstant(latestUser.createdAt)
            ?: parseStoredInstant(latestUser.timestamp)
            ?: Instant.now()
        val proactiveAt = latestProactive?.let {
            parseStoredInstant(it.createdAt) ?: parseStoredInstant(it.timestamp)
        }
        val intervalMinutes = config.get("interval_minutes")
            ?.let { runCatching { it.asInt }.getOrNull() }
            ?.coerceAtLeast(1)
            ?: 60
        val baseline = if (proactiveAt != null && proactiveAt.isAfter(userAt)) proactiveAt else userAt
        automationScheduler?.scheduleProactive(
            sessionId = session.id,
            dueAt = baseline.plusSeconds(intervalMinutes * 60L),
            replaceExisting = replaceExisting,
            appendAfterCurrent = appendAfterCurrent
        )
    }

    suspend fun executeProactiveChat(sessionId: String): AutomationExecutionResult =
        withContext(Dispatchers.IO) {
            val session = sessionDao.getById(sessionId)
                ?: return@withContext AutomationExecutionResult("主动聊天", notify = false)
            val config = session.proactiveChat
                ?.let { runCatching { JsonParser.parseString(it).asJsonObject }.getOrNull() }
            val enabled = config?.get("enabled")?.let { runCatching { it.asBoolean }.getOrNull() } == true
            if (
                !enabled ||
                session.archived ||
                session.sessionMode.equals("group", ignoreCase = true)
            ) {
                return@withContext AutomationExecutionResult(session.name, notify = false)
            }
            val latestUser = messageDao.latestUserBySession(sessionId)
                ?: return@withContext AutomationExecutionResult(session.name, notify = false)
            val latestProactive = messageDao.latestBySource(sessionId, "proactive_chat")
            val userAt = parseStoredInstant(latestUser.createdAt)
                ?: parseStoredInstant(latestUser.timestamp)
                ?: Instant.EPOCH
            val proactiveAt = latestProactive?.let {
                parseStoredInstant(it.createdAt) ?: parseStoredInstant(it.timestamp)
            }
            val intervalMinutes = config.get("interval_minutes")
                ?.let { runCatching { it.asInt }.getOrNull() }
                ?.coerceAtLeast(1)
                ?: 60
            val baseline = if (proactiveAt != null && proactiveAt.isAfter(userAt)) proactiveAt else userAt
            val dueAt = baseline.plusSeconds(intervalMinutes * 60L)
            if (Instant.now().isBefore(dueAt)) {
                return@withContext AutomationExecutionResult(session.name, notify = false)
            }

            val configuredPrompt = config.get("prompt")
                ?.takeIf { it.isJsonPrimitive }
                ?.asString
                ?.trim()
            val hiddenTrigger = configuredPrompt?.takeIf(String::isNotBlank)
                ?: """
                    这是一次静默主动聊天触发。结合既有对话、角色状态和当前情境，自然地主动找用户聊天。
                    不要提及定时器、后台任务、系统提示或“主动聊天”机制；只输出角色真正会发给用户的消息。
                """.trimIndent()
            val content = executeAutomationPrompt(
                sessionId = sessionId,
                prompt = hiddenTrigger,
                assistantSource = "proactive_chat",
                allowTools = false,
                persistUserMessage = false,
                metadata = mapOf(
                    "is_heartbeat" to true,
                    "silent_trigger" to true,
                    "is_proactive_chat" to true,
                    "skip_auto_memory" to true,
                    "skip_character_after_turn" to true,
                    "source" to "proactive_chat",
                    "proactive_chat_triggered_at" to OffsetDateTime.now().toString()
                )
            )
            AutomationExecutionResult(
                title = session.characterName?.takeIf(String::isNotBlank) ?: session.name,
                content = content,
                sessionId = sessionId
            )
        }

    /**
     * Worker 重试耗尽后的收尾：把错误写回任务/工作流状态，供任务中心界面展示。
     *
     * 与 [onAutomationWorkerFinished] 分开：后者只负责续排下一次，本方法只负责记录失败原因。
     * “跳过”（未到点、已禁用）不是失败，不会走到这里。
     */
    suspend fun onAutomationFailed(type: String, targetId: String, message: String?) =
        withContext(Dispatchers.IO) {
            val error = message?.takeIf(String::isNotBlank) ?: "后台执行失败"
            when (type) {
                LocalAutomationScheduler.TYPE_TASK ->
                    db.taskDao().updateExecutionState(targetId, "failed", error, nowIso())
                LocalAutomationScheduler.TYPE_WORKFLOW ->
                    db.workflowDao().updateExecutionState(targetId, "failed", error, nowIso())
                else -> Unit
            }
        }

    suspend fun onAutomationWorkerFinished(type: String, targetId: String) =
        withContext(Dispatchers.IO) {
            when (type) {
                LocalAutomationScheduler.TYPE_TASK ->
                    db.taskDao().getById(targetId)?.let {
                        if (it.enabled) {
                            scheduleTask(it, appendAfterCurrent = true)
                        } else {
                            db.taskDao().updateNextRun(it.id, null)
                        }
                    }
                LocalAutomationScheduler.TYPE_WORKFLOW ->
                    db.workflowDao().getById(targetId)?.let {
                        if (it.enabled && it.trigger.equals("cron", true)) {
                            scheduleWorkflow(it, appendAfterCurrent = true)
                        } else {
                            db.workflowDao().updateNextRun(it.id, null)
                        }
                    }
                LocalAutomationScheduler.TYPE_PROACTIVE ->
                    sessionDao.getById(targetId)?.let {
                        val config = it.proactiveChat
                            ?.let { raw -> runCatching { JsonParser.parseString(raw).asJsonObject }.getOrNull() }
                        val enabled = config?.get("enabled")
                            ?.let { value -> runCatching { value.asBoolean }.getOrNull() } == true
                        if (
                            enabled &&
                            !it.archived &&
                            !it.sessionMode.equals("group", ignoreCase = true)
                        ) {
                            scheduleProactiveSession(it, appendAfterCurrent = true)
                        }
                    }
                LocalAutomationScheduler.TYPE_LIFE_SIM ->
                    sessionDao.getById(targetId)?.let {
                        if (lifeSimEligible(it)) {
                            scheduleLifeSimSession(it, appendAfterCurrent = true)
                        } else {
                            automationScheduler?.cancelLifeSim(it.id)
                        }
                    }
            }
        }

    // ==================== 同步现实时间：角色自我生活（life_sim）====================

    /**
     * 会话是否应该运行「角色自我生活」静默心跳：
     * 剧情模式 + 同步现实时间开启、非 Agent 会话（或 Agent 会话开启了继承完整角色能力）、
     * 已绑定角色且未归档。
     */
    private fun lifeSimEligible(session: LocalSessionEntity): Boolean =
        !session.companionMode && session.plotMode &&
            session.plotRealTimeSync &&
            !session.archived &&
            (!session.sessionMode.equals("agent", ignoreCase = true) || session.inheritCharacter) &&
            !session.characterId.isNullOrBlank()

    /**
     * 「同步现实时间」后台静默心跳调度。
     *
     * 对齐原仓库 `_toggle_life_sim_heartbeat` + `SessionHeartbeatManager`：
     * 开启同步现实时间的会话注册一条静默定时任务，按 [LifeSimulator.effectiveIntervalMinutes]
     * 在后台生成角色独处时的生活片段（不向会话发送任何消息，也就不打扰用户）。
     *
     * 间隔随会话闲置时长按二进制指数增长（对齐原仓库退避策略），用户重新发言后回到基线，
     * 避免长时间无人时持续消耗 token。
     *
     * 基线与主动聊天不同：只看上次生成时间，用户是否在场不影响节奏
     * （用户活跃时聊天链路的懒触发会命中同一个时间戳，两边不会重复生成）。
     */
    private suspend fun scheduleLifeSimSession(
        session: LocalSessionEntity,
        replaceExisting: Boolean = true,
        appendAfterCurrent: Boolean = false,
        now: Instant = Instant.now()
    ) {
        if (!lifeSimEligible(session)) {
            automationScheduler?.cancelLifeSim(session.id)
            return
        }
        val characterId = session.characterId ?: return
        val scene = try {
            com.nekobot.app.data.local.ai.LocalCharacterStateRepository(db.characterStateDao())
                .get(characterId, session.id)?.scene
        } catch (e: Exception) {
            LocalLogger.w(TAG, R.string.log_repo_scene_read_failed, e.message)
            null
        }
        val lastRun = scene?.get(com.nekobot.app.data.local.ai.LifeSimulator.SCENE_KEY_LAST_RUN) as? String
        val baseline = parseStoredInstant(lastRun)
        val intervalMinutes = com.nekobot.app.data.local.ai.LifeSimulator
            .effectiveIntervalMinutes(com.nekobot.app.data.local.ai.LifeSimulator.sceneBackoff(scene))
        val dueAt = baseline?.plusSeconds(intervalMinutes * 60L)
            ?: now
        automationScheduler?.scheduleLifeSim(
            sessionId = session.id,
            dueAt = dueAt,
            replaceExisting = replaceExisting,
            appendAfterCurrent = appendAfterCurrent,
            now = now
        )
    }

    /**
     * 后台静默心跳执行入口：生成一次角色生活片段。
     * 静默（notify=false）——原仓库 life_sim 心跳同样不向会话发消息。
     */
    suspend fun executeLifeSim(sessionId: String): AutomationExecutionResult =
        withContext(Dispatchers.IO) {
            val session = sessionDao.getById(sessionId)
                ?: return@withContext AutomationExecutionResult("角色生活", notify = false)
            if (!lifeSimEligible(session)) {
                return@withContext AutomationExecutionResult(session.name, notify = false)
            }
            val character = session.characterId?.let { characterDao.getById(it) }
                ?: return@withContext AutomationExecutionResult(session.name, notify = false)
            val model = aiModelDao.getActiveByPurpose("chat") ?: aiModelDao.getActive()
            if (model == null) {
                com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_repo_life_sim_no_model)
                return@withContext AutomationExecutionResult(session.name, notify = false)
            }
            val activity = runLifeSimIfDue(session, character, model)
            AutomationExecutionResult(
                title = session.characterName?.takeIf(String::isNotBlank) ?: session.name,
                content = activity,
                sessionId = sessionId,
                notify = false
            )
        }

    /**
     * 生成一次角色生活片段（life_sim）并写入 MemoryFS，更新
     * `life_sim_last_run` / `current_activity` / 退避计数。
     *
     * 两条触发路径共用：
     * 1. 聊天前懒触发——用户发消息时若已超过间隔则补生成；
     * 2. 后台静默心跳——WorkManager 定时触发（见 [scheduleLifeSimSession]）。
     *
     * 间隔按二进制指数退避增长（对齐原仓库 SessionHeartbeatManager）：
     * 用户在上次生成之后重新发言则退避归零，否则每次递增，最长 8 小时。
     *
     * @return 生成的活动标签；未到间隔、无角色或生成失败时为空字符串
     */
    private suspend fun runLifeSimIfDue(
        session: LocalSessionEntity,
        character: LocalCharacterEntity,
        activeModel: LocalAiModelEntity
    ): String {
        val sessionId = session.id
        if (character.id.isBlank() || sessionId.isBlank()) return ""

        val stateRepo = com.nekobot.app.data.local.ai.LocalCharacterStateRepository(db.characterStateDao())
        val state = stateRepo.get(character.id, sessionId)
        val scene = state?.scene ?: emptyMap()
        val lastRun = scene[com.nekobot.app.data.local.ai.LifeSimulator.SCENE_KEY_LAST_RUN] as? String
        val backoff = com.nekobot.app.data.local.ai.LifeSimulator.sceneBackoff(scene)
        if (!com.nekobot.app.data.local.ai.LifeSimulator.shouldTrigger(lastRun, backoff)) return ""

        // 用户活跃判定：与上次生成时记录的用户活动时间比较（对齐原仓库 backoff 重置逻辑）
        val latestUserAt = messageDao.latestUserBySession(sessionId)?.let {
            parseStoredInstant(it.createdAt) ?: parseStoredInstant(it.timestamp)
        }
        val previousUserAt = parseStoredInstant(
            scene[com.nekobot.app.data.local.ai.LifeSimulator.SCENE_KEY_LAST_USER_ACTIVITY] as? String
        )
        val userActiveSinceLastRun =
            latestUserAt != null && (previousUserAt == null || latestUserAt.isAfter(previousUserAt))

        // 构建角色卡文本（单字段截断，避免角色卡越长每次心跳 prompt 越大）
        val profileText = buildString {
            append("【角色名】${character.name}")
            character.description?.takeIf { it.isNotBlank() }
                ?.let { append("\n【描述】${it.take(LIFE_SIM_PROFILE_FIELD_CHARS)}") }
            character.personality?.takeIf { it.isNotBlank() }
                ?.let { append("\n【性格】${it.take(LIFE_SIM_PROFILE_FIELD_CHARS)}") }
            character.scenario?.takeIf { it.isNotBlank() }
                ?.let { append("\n【场景】${it.take(LIFE_SIM_PROFILE_FIELD_CHARS)}") }
            character.systemPrompt?.takeIf { it.isNotBlank() }
                ?.let { append("\n【系统提示词】${it.take(LIFE_SIM_PROFILE_FIELD_CHARS)}") }
        }

        // 收集最近用户消息（仅用于了解用户身份）
        val recentMessages = listAiContextMessages(sessionId)
            .filter { it.role == "user" }
            .takeLast(5)
            .map { it.content }

        // 昼夜状态
        val circadianState = com.nekobot.app.data.local.ai.TimeContext.buildCircadianState()

        // 生成并持久化
        val activity = com.nekobot.app.data.local.ai.LifeSimulator.generateAndPersist(
            aiClient = aiClient,
            activeModel = activeModel,
            failoverExecutor = chatFailoverExecutor,
            memoryDao = db.memoryDao(),
            characterId = character.id,
            conversationId = sessionId,
            targetId = "local-user",
            profileText = profileText,
            circadianState = circadianState,
            recentMessages = recentMessages
        ) { input, output, model, actualModel, estimated ->
            appendTokenUsageRecord(
                sessionId = sessionId,
                model = model,
                actualModel = actualModel,
                inputTokens = input,
                outputTokens = output,
                timestamp = nowIsoTimestamp(),
                source = "life_sim",
                purpose = com.nekobot.app.data.local.ai.TokenStatsManager.PURPOSE_HEARTBEAT,
                estimated = estimated
            )
        }

        // 更新 CharacterState.scene（life_sim_last_run + current_activity + 退避计数）
        val currentState = state ?: com.nekobot.app.data.local.ai.CharacterState(
            characterId = character.id,
            scopeId = sessionId
        )
        val newScene = currentState.scene.toMutableMap().apply {
            put("life_sim_last_run", java.time.LocalDateTime.now()
                .format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME))
            put(
                com.nekobot.app.data.local.ai.LifeSimulator.SCENE_KEY_BACKOFF,
                com.nekobot.app.data.local.ai.LifeSimulator.nextBackoff(backoff, userActiveSinceLastRun)
            )
            latestUserAt?.let {
                put(
                    com.nekobot.app.data.local.ai.LifeSimulator.SCENE_KEY_LAST_USER_ACTIVITY,
                    it.toString()
                )
            }
            if (activity.isNotBlank()) {
                put("current_activity", activity)
                put("activity_source", "heartbeat_ai")
            }
        }
        currentState.scene = newScene
        stateRepo.save(currentState)

        com.nekobot.app.data.local.LocalLogger.i(TAG, R.string.log_repo_life_sim_done, activity)
        return activity
    }

    private fun parseStoredInstant(raw: String?): Instant? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null
        runCatching { Instant.parse(value) }.getOrNull()?.let { return it }
        runCatching { OffsetDateTime.parse(value).toInstant() }.getOrNull()?.let { return it }
        runCatching { ZonedDateTime.parse(value).toInstant() }.getOrNull()?.let { return it }
        val localFormatters = listOf(
            DateTimeFormatter.ISO_LOCAL_DATE_TIME,
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        )
        localFormatters.forEach { formatter ->
            runCatching {
                LocalDateTime.parse(value, formatter)
                    .atZone(ZoneId.systemDefault())
                    .toInstant()
            }.getOrNull()?.let { return it }
        }
        return value.toLongOrNull()?.let { epoch ->
            if (epoch > 10_000_000_000L) Instant.ofEpochMilli(epoch) else Instant.ofEpochSecond(epoch)
        }
    }

    // ==================== 剧情选项持久化 ====================

    /** 保存剧情选项到 SharedPreferences（与 session 生命周期解耦） */
    fun savePlotChoices(sessionId: String, choicesJson: String): Boolean {
        val context = appContext ?: return false
        return LocalPlotStoryStore.runIfActiveProfile(db.dbName, plotStoryOwner) {
            LocalPlotStoryStore.savePlotChoices(context, db.dbName, sessionId, choicesJson)
        }
    }

    /** 读取已保存的剧情选项 */
    fun getPlotChoices(sessionId: String): String? {
        return appContext?.let { LocalPlotStoryStore.getPlotChoices(it, db.dbName, sessionId) }
    }

    /** 将故事图当前节点的未选择选项同步到聊天页缓存。 */
    fun syncPlotChoicesFromGraph(sessionId: String) {
        val choices = com.nekobot.app.data.local.ai.getGlobalPlotGraphManager()
            .getLatestChoices(sessionId)
            .map { it.toDict() }
        val payload = JsonObject().apply { add("choices", gson.toJsonTree(choices)) }
        savePlotChoices(sessionId, payload.toString())
    }

    // ==================== 状态历程缓存 ====================

    private val stateHistoryCacheFile get() = appContext?.cacheDir?.resolve("state_history_cache.json")

    /** 保存状态历程数据到缓存文件 */
    fun saveStateHistoryCache(json: String) {
        try {
            stateHistoryCacheFile?.writeText(json)
        } catch (e: Exception) {
            LocalLogger.w(TAG, R.string.log_repo_state_cache_write_failed, e.message)
        }
    }

    /** 读取缓存的状态历程数据 */
    fun loadStateHistoryCache(): String? {
        return try {
            stateHistoryCacheFile?.takeIf { it.exists() }?.readText()
        } catch (_: Exception) { null }
    }

    // ==================== 消息 ====================

    /**
     * 消息读取的体积自愈兜底：单行 TEXT 字段合计超过 CursorWindow（约 2MB）时，
     * 任何整行读取都会抛 SQLiteBlobTooBigException，导致会话打不开。
     * 捕获后转存截断超限字段（[MessageOversizeRepair]）再重试一次。
     */
    private suspend fun <T> withMessageRowRepair(sessionId: String?, block: suspend () -> T): T = try {
        block()
    } catch (e: android.database.sqlite.SQLiteBlobTooBigException) {
        LocalLogger.w(TAG, R.string.log_repo_oversize_row_repair_retry, e.message)
        MessageOversizeRepair.repairOversizedRows(messageDao, appContext, sessionId)
        block()
    }

    suspend fun listMessages(sessionId: String): List<Message> = withContext(Dispatchers.IO) {
        withMessageRowRepair(sessionId) { messageDao.listBySession(sessionId).map { it.toMessage() } }
    }

    /**
     * 聊天界面分页：取会话最近的一页消息（升序返回），[MessagePage.hasMore] 表示还有更早历史。
     *
     * 与 [listMessages] 的分工：UI 首屏只加载最近一页，避免超大会话（数万条）打开时
     * 一次性查询并渲染全部消息；AI 上下文、导出、统计等路径仍使用 [listMessages] 全量查询。
     */
    suspend fun listRecentMessages(sessionId: String, limit: Int): MessagePage = withContext(Dispatchers.IO) {
        // 打开会话时的主动检查：存量超大行会让下面所有整行查询崩溃，先转存截断。
        MessageOversizeRepair.ensureSessionReadable(messageDao, appContext, sessionId)
        withMessageRowRepair(sessionId) {
            val pageSize = limit.coerceAtLeast(1)
            // 多取一条用于判断是否还有更早历史，避免额外的 COUNT 查询
            val rows = messageDao.listRecentRows(sessionId, pageSize + 1)
            MessagePage(
                messages = rows.take(pageSize).asReversed().map { it.message.toMessage() },
                hasMore = rows.size > pageSize
            )
        }
    }

    /**
     * 聊天界面分页：取 [beforeMessageId] 之前（更早）的一页消息（升序返回）。
     *
     * 游标由该消息的 `(created_at, rowid)` 解析，保证同一秒内的消息也不会丢条或重复。
     * 游标消息已被删除（软删除仍保留行）或不存在时返回空页，界面停止继续加载。
     */
    suspend fun listMessagesBefore(
        sessionId: String,
        beforeMessageId: String,
        limit: Int
    ): MessagePage = withContext(Dispatchers.IO) {
        withMessageRowRepair(sessionId) {
            val cursor = messageDao.cursorOf(beforeMessageId)
            val pageSize = limit.coerceAtLeast(1)
            if (cursor == null) {
                MessagePage()
            } else {
                val rows = messageDao.listRowsBefore(sessionId, cursor.createdAt, cursor.rowId, pageSize + 1)
                MessagePage(
                    messages = rows.take(pageSize).asReversed().map { it.message.toMessage() },
                    hasMore = rows.size > pageSize
                )
            }
        }
    }

    /** 全局搜索使用的本地消息全文匹配；限制结果数，避免把完整历史载入 UI。 */
    suspend fun searchMessages(query: String, limit: Int = 60): List<Message> = withContext(Dispatchers.IO) {
        val normalized = query.trim()
        if (normalized.isBlank()) emptyList()
        else {
            val ids = try { messageSearchIndex.searchIds(normalized, limit.coerceIn(1, 200)) }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { null }
            (if (ids == null) messageDao.searchContent(normalized, limit.coerceIn(1, 200))
            else if (ids.isEmpty()) emptyList() else messageDao.searchRowsByIds(ids)).map { it.toMessage() }
        }
    }

    /** 仅供 AI 调用链读取；命令输入和命令结果继续保留在聊天记录中。 */
    private suspend fun listAiContextMessages(sessionId: String): List<LocalMessageEntity> =
        withMessageRowRepair(sessionId) {
            val session = sessionDao.getById(sessionId)
            if (session?.usesCompanionMemory() == true) {
                CompanionMemoryStore(db).permittedHistory(session,
                    messageDao.listRecentRows(sessionId, 1024).asReversed().map { it.message }
                        .filter { it.role in setOf("user", "assistant") && !it.isLocalCommandMessage() })
            } else {
                if (session?.longConversationEnabled == true) ensureLongConversationBoundary(sessionId)
                (if (session?.sessionMode.equals("agent", true)) {
                    messageDao.listAgentRowsWithBoundary(
                        sessionId,
                        strictBoundary = session?.longConversationEnabled == true
                    )
                } else {
                    messageDao.listBySession(sessionId)
                }).filterNot { it.isLocalCommandMessage() }
            }
        }

    fun observeMessages(sessionId: String): Flow<List<LocalMessageEntity>> =
        messageDao.observeBySession(sessionId)

    /** 观察会话中所有由消息触发的 AI 生图任务（本地与远程会话共用）。 */
    fun observeMessageImages(sessionId: String): Flow<List<LocalMessageImageEntity>> =
        messageImageDao.observeBySession(sessionId)

    /** 创建一条持久化的生图任务，实际执行由 WorkManager 在后台完成。 */
    suspend fun enqueueMessageImage(
        sessionId: String,
        messageId: String,
        prompt: String,
        referenceImagePath: String? = null,
        referenceImageMimeType: String? = null
    ): LocalMessageImageEntity = withContext(Dispatchers.IO) {
        val now = nowIso()
        val task = LocalMessageImageEntity(
            id = UUID.randomUUID().toString(),
            sessionId = sessionId,
            messageId = messageId,
            prompt = prompt,
            referenceImagePath = referenceImagePath,
            referenceImageMimeType = referenceImageMimeType,
            status = MESSAGE_IMAGE_STATUS_QUEUED,
            createdAt = now,
            updatedAt = now
        )
        messageImageDao.upsert(task)
        task
    }

    suspend fun getMessageImage(id: String): LocalMessageImageEntity? =
        withContext(Dispatchers.IO) { messageImageDao.getById(id) }

    suspend fun markMessageImageRunning(id: String) = withContext(Dispatchers.IO) {
        messageImageDao.getById(id)?.let { task ->
            if (task.status != MESSAGE_IMAGE_STATUS_COMPLETED) {
                messageImageDao.upsert(
                    task.copy(
                        status = MESSAGE_IMAGE_STATUS_RUNNING,
                        errorMessage = null,
                        updatedAt = nowIso()
                    )
                )
            }
        }
    }

    /** 将缓存中的图片复制到持久立绘目录，并更新任务为完成状态。 */
    suspend fun completeMessageImage(id: String, image: LocalImageResult) =
        withContext(Dispatchers.IO) {
            val task = messageImageDao.getById(id) ?: return@withContext
            val context = appContext ?: throw IllegalStateException("应用上下文未初始化，无法保存生成图片")
            val extension = image.mimeType.substringAfter('/', "png")
                .lowercase(Locale.ROOT)
                .takeIf { it.matches(Regex("[a-z0-9]{1,10}")) }
                ?: "png"
            val fileName = "message_image_${task.id.replace("-", "").take(16)}.$extension"
            val target = File(context.filesDir, "portraits/$fileName")
            target.parentFile?.mkdirs()

            val sourceUri = android.net.Uri.parse(image.cacheUri)
            val sourceFile = sourceUri.path?.let(::File)
            if (sourceFile?.isFile == true) {
                sourceFile.copyTo(target, overwrite = true)
            } else {
                context.contentResolver.openInputStream(sourceUri)?.use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                } ?: throw IllegalStateException("无法读取生成的图片")
            }

            messageImageDao.upsert(
                task.copy(
                    status = MESSAGE_IMAGE_STATUS_COMPLETED,
                    fileName = fileName,
                    filePath = android.net.Uri.fromFile(target).toString(),
                    mimeType = image.mimeType,
                    modelId = image.usedModelId,
                    modelName = image.usedModelName,
                    errorMessage = null,
                    updatedAt = nowIso()
                )
            )
        }

    /** 将工具返回的图片安全地持久化并关联到指定聊天消息。 */
    suspend fun attachGeneratedImages(
        sessionId: String,
        messageId: String,
        prompt: String,
        images: List<LocalImageResult>
    ) = withContext(Dispatchers.IO) {
        images.forEach { image ->
            val task = try {
                enqueueMessageImage(
                    sessionId = sessionId,
                    messageId = messageId,
                    prompt = prompt
                )
            } catch (error: Exception) {
                LocalLogger.e(TAG, R.string.log_repo_msg_image_task_failed, error.message)
                return@forEach
            }
            try {
                completeMessageImage(task.id, image)
            } catch (error: Exception) {
                failMessageImage(task.id, error.message ?: "图片保存失败")
                LocalLogger.e(TAG, R.string.log_repo_msg_image_save_failed, error.message)
            }
        }
    }

    suspend fun failMessageImage(id: String, error: String) = withContext(Dispatchers.IO) {
        messageImageDao.getById(id)?.let { task ->
            messageImageDao.upsert(
                task.copy(
                    status = MESSAGE_IMAGE_STATUS_FAILED,
                    errorMessage = error.take(500),
                    updatedAt = nowIso()
                )
            )
        }
    }

    /** 删除单个任务及其已持久化的本地图片。 */
    suspend fun deleteMessageImage(id: String) = withContext(Dispatchers.IO) {
        val task = messageImageDao.getById(id) ?: return@withContext
        task.filePath?.let(::deleteMessageImageFile)
        messageImageDao.deleteById(id)
    }

    private fun deleteMessageImageFile(reference: String) {
        val context = appContext ?: return
        val file = android.net.Uri.parse(reference).path?.let(::File) ?: return
        val root = File(context.filesDir, "portraits").canonicalFile
        val target = runCatching { file.canonicalFile }.getOrNull() ?: return
        if (target.path.startsWith(root.path + File.separator)) {
            runCatching { target.delete() }
        }
    }

    // ==================== 本地自定义表情包 ====================

    /** 观察全部表情包（按最近更新排序）；file_path 每次按当前设备目录解析，避免陈旧路径。 */
    fun observeStickers(): Flow<List<LocalStickerEntity>> = stickerDao.observeAll().map { stickers ->
        stickers.map { sticker ->
            val file = appContext?.let { LocalStickerStorage.resolve(it.filesDir, sticker.fileName) }
            if (file?.isFile == true) sticker.copy(filePath = LocalStickerStorage.toUri(file)) else sticker
        }
    }.flowOn(Dispatchers.IO)

    suspend fun listStickers(): List<LocalStickerEntity> = withContext(Dispatchers.IO) {
        stickerDao.listAll()
    }

    /** 按名称精确查找表情；未命中时回退大小写不敏感匹配。 */
    suspend fun findStickerByName(name: String): LocalStickerEntity? = withContext(Dispatchers.IO) {
        val normalized = StickerMarkers.sanitizeName(name)
        if (normalized.isBlank()) return@withContext null
        stickerDao.listByName(normalized).firstOrNull()
            ?: stickerDao.listAll().firstOrNull { it.name.equals(normalized, ignoreCase = true) }
    }

    /**
     * 批量导入表情图片：同名表情视为更新（旧图片文件同步删除）。
     *
     * @return 实际导入数量（名称为空或字节为空的条目会被跳过）。
     */
    suspend fun importStickers(items: List<StickerImport>): Int = withContext(Dispatchers.IO) {
        val context = appContext ?: throw IllegalStateException("应用上下文未初始化，无法导入表情包")
        var imported = 0
        val now = nowIso()
        items.forEach { item ->
            val name = StickerMarkers.sanitizeName(item.name)
            if (name.isBlank() || item.bytes.isEmpty()) return@forEach
            val extension = LocalStickerStorage.extensionFor(item.mimeType, item.sourceName)
            val file = LocalStickerStorage.write(context.filesDir, extension, item.bytes)
                ?: return@forEach
            stickerDao.listByName(name).forEach { existing ->
                LocalStickerStorage.delete(context.filesDir, existing.fileName)
                stickerDao.deleteById(existing.id)
            }
            stickerDao.upsert(
                LocalStickerEntity(
                    id = UUID.randomUUID().toString(),
                    name = name,
                    fileName = file.name,
                    filePath = LocalStickerStorage.toUri(file),
                    mimeType = item.mimeType ?: mimeForStickerExtension(extension),
                    sizeBytes = file.length(),
                    source = item.source,
                    createdAt = now,
                    updatedAt = now
                )
            )
            imported++
        }
        imported
    }

    /** 重命名表情；名称冲突时保留当前图片。 */
    suspend fun renameSticker(id: String, newName: String): Boolean = withContext(Dispatchers.IO) {
        val sticker = stickerDao.getById(id) ?: return@withContext false
        val sanitized = StickerMarkers.sanitizeName(newName)
        if (sanitized.isBlank()) return@withContext false
        if (sticker.name == sanitized) return@withContext true
        val context = appContext
        stickerDao.listByName(sanitized)
            .filter { it.id != id }
            .forEach { duplicate ->
                if (context != null) {
                    LocalStickerStorage.delete(context.filesDir, duplicate.fileName)
                }
                stickerDao.deleteById(duplicate.id)
            }
        stickerDao.upsert(sticker.copy(name = sanitized, updatedAt = nowIso()))
        true
    }

    /** 删除表情及其图片文件。 */
    suspend fun deleteSticker(id: String) = withContext(Dispatchers.IO) {
        val sticker = stickerDao.getById(id) ?: return@withContext
        appContext?.let { LocalStickerStorage.delete(it.filesDir, sticker.fileName) }
        stickerDao.deleteById(id)
    }

    private fun mimeForStickerExtension(extension: String): String = when (extension) {
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "bmp" -> "image/bmp"
        else -> "image/png"
    }

    /** 未完成的本地 Agent 运行；聊天页结合内存 Job 判断是否需要显示恢复入口。 */
    fun observeAgentRun(sessionId: String): Flow<LocalAgentRunEntity?> =
        agentRunDao.observeBySession(sessionId)

    /** 用故事图根到目标节点的消息路径替换当前会话，供本地分支切换与回溯使用。 */
    suspend fun replaceMessagesWithPlotPath(sessionId: String, nodeId: String) = withContext(Dispatchers.IO) {
        val path = com.nekobot.app.data.local.ai.getGlobalPlotGraphManager().materializePath(nodeId)
        clearMessages(sessionId)
        val base = Instant.now()
        val entities = path.mapIndexedNotNull { index, message ->
            val content = message["content"].orEmpty()
            if (content.isBlank()) return@mapIndexedNotNull null
            val role = message["role"] ?: "assistant"
            val timestamp = base.plusMillis(index.toLong()).toString()
            LocalMessageEntity(
                id = UUID.randomUUID().toString(),
                sessionId = sessionId,
                role = role,
                content = content,
                sender = if (role == "assistant") "assistant" else null,
                timestamp = timestamp,
                createdAt = timestamp
            )
        }
        if (entities.isNotEmpty()) messageDao.upsertAll(entities)
        sessionDao.getById(sessionId)?.let {
            sessionDao.touch(
                sessionId,
                lastMessage = entities.lastOrNull()?.content?.take(200).orEmpty(),
                count = entities.size,
                updatedAt = base.toString()
            )
        }
    }

    /** 把根到指定剧情节点的消息复制为一个本地归档会话。 */
    suspend fun archivePlotBranch(sessionId: String, nodeId: String): Int = withContext(Dispatchers.IO) {
        val source = sessionDao.getById(sessionId) ?: return@withContext 0
        val path = com.nekobot.app.data.local.ai.getGlobalPlotGraphManager().materializePath(nodeId)
        if (path.isEmpty()) return@withContext 0
        val archiveId = UUID.randomUUID().toString()
        val now = Instant.now()
        val nodeTitle = com.nekobot.app.data.local.ai.getGlobalPlotGraphManager()
            .getNode(nodeId)?.title?.takeIf { it.isNotBlank() } ?: nodeId.take(8)
        sessionDao.upsert(
            source.copy(
                id = archiveId,
                name = "${source.name} · 分支归档 · $nodeTitle",
                archived = true,
                favorite = false,
                lastMessage = path.last()["content"].orEmpty().take(200),
                messageCount = path.size,
                createdAt = now.toString(),
                updatedAt = now.toString()
            )
        )
        messageDao.upsertAll(path.mapIndexed { index, message ->
            val role = message["role"] ?: "assistant"
            val timestamp = now.plusMillis(index.toLong()).toString()
            LocalMessageEntity(
                id = UUID.randomUUID().toString(),
                sessionId = archiveId,
                role = role,
                content = message["content"].orEmpty(),
                sender = if (role == "assistant") "assistant" else null,
                timestamp = timestamp,
                createdAt = timestamp
            )
        })
        path.size
    }

    suspend fun addMessage(
        sessionId: String,
        role: String,
        content: String,
        sender: String? = null,
        source: String? = null
    ) =
        withContext(Dispatchers.IO) {
            val now = nowIso()
            sessionDao.getById(sessionId)?.takeIf { it.usesCompanionMemory() }?.let {
                CompanionMemoryStore(db).ensureScope(it)
            }
            val msg = LocalMessageEntity(
                id = UUID.randomUUID().toString(),
                sessionId = sessionId,
                role = role,
                content = content,
                sender = sender,
                source = source,
                timestamp = now,
                createdAt = now
            )
            historyCopyMutationLock.withLock {
                invalidateHistoryCopy(sessionId)
                messageDao.upsert(msg)
            }
            // 更新会话元信息
            val session = sessionDao.getById(sessionId)
            if (session != null) {
                sessionDao.touch(
                    sessionId,
                    lastMessage = content.take(200),
                    count = messageDao.countBySession(sessionId),
                    updatedAt = now
                )
            }
            // 成就触发：用户消息数
            if (role.equals("user", ignoreCase = true)) {
                kotlin.runCatching {
                    reportAchievementProgress(
                        AchievementManager.Target.Metric.MESSAGES,
                        messageDao.countUserMessages().toLong()
                    )
                }
                sessionDao.getById(sessionId)?.let { scheduleProactiveSession(it) }
            }
            msg.toMessage()
        }

    /**
     * 插件写入会话消息（chat.write）。
     *
     * 与正常消息同一条落库路径：更新会话预览、消息数与更新时间；来源标记 `plugin:<id>`，
     * 便于后续识别消息由插件写入。角色只接受 user / assistant。
     */
    suspend fun pluginAppendChatMessage(
        sessionId: String,
        role: String,
        content: String,
        pluginId: String
    ): Message = withContext(Dispatchers.IO) {
        val session = sessionDao.getById(sessionId)
            ?: throw IllegalArgumentException("会话不存在：$sessionId")
        addMessage(
            sessionId = session.id,
            role = role,
            content = content,
            sender = if (role.equals("assistant", ignoreCase = true)) "assistant" else null,
            source = "plugin:$pluginId"
        )
    }

    /**
     * 插件发送消息（chat.send）：写入用户消息并在后台跑完整回复流程。
     *
     * 插件 API 有超时限制，因此不等待生成完成：返回 `{messageId, sessionId, replyPending}`，
     * 回复（含 Agent 工具过程）异步落库，用户回到会话即可看到。
     */
    suspend fun pluginSendChatMessage(
        sessionId: String,
        content: String,
        pluginId: String
    ): Map<String, Any?> = withContext(Dispatchers.IO) {
        val session = sessionDao.getById(sessionId)
            ?: throw IllegalArgumentException("会话不存在：$sessionId")
        val model = getRoutedModel(session.id, content)
            ?: throw IllegalStateException("没有可用的聊天模型，请先在 AI 配置中添加模型")
        val userMessage = addMessage(session.id, "user", content, source = "plugin:$pluginId")
        val stream = chatWithPipeline(
            sessionId = session.id,
            userMessage = content,
            activeModel = model,
            persistUserMessage = false,
            existingParentMessageId = userMessage.id
        )
        ServiceContainer.applicationScope.launch(Dispatchers.IO) {
            runCatching { stream.collect { /* 事件无需回传插件：结果已落库 */ } }
        }
        mapOf(
            "messageId" to userMessage.id,
            "sessionId" to session.id,
            "replyPending" to true
        )
    }

    /** 保存 assistant 消息并记录 token 用量与模型名。 */
    suspend fun addAssistantMessage(
        sessionId: String,
        content: String,
        inputTokens: Int? = null,
        outputTokens: Int? = null,
        model: String? = null,
        actualModel: String? = null,
        usageEstimated: Boolean = false,
        durationMs: Double? = null,
        ttftMs: Double? = null,
        reasoningContent: String? = null
    ) = withContext(Dispatchers.IO) {
        val now = nowIso()
        val msg = LocalMessageEntity(
            id = UUID.randomUUID().toString(),
            sessionId = sessionId,
            role = "assistant",
            content = content,
            reasoningContent = reasoningContent?.takeIf(String::isNotBlank),
            sender = "assistant",
            timestamp = now,
            createdAt = now,
            model = model,
            inputTokens = inputTokens,
            outputTokens = outputTokens,
            // 生成耗时（毫秒）：气泡下方 tok/s 与 token 用量记录共用同一来源。
            durationMs = durationMs
        )
        historyCopyMutationLock.withLock {
            invalidateHistoryCopy(sessionId)
            messageDao.upsert(msg)
        }
        val session = sessionDao.getById(sessionId)
        if (session != null) {
            sessionDao.touch(
                sessionId,
                lastMessage = content.take(200),
                count = messageDao.countBySession(sessionId),
                updatedAt = now
            )
        }
        // 同时追加到独立 token 用量存储（不受会话删除影响）
        if ((inputTokens ?: 0) > 0 || (outputTokens ?: 0) > 0) {
            appendTokenUsageRecord(
                sessionId = sessionId,
                messageId = msg.id,
                model = model ?: "",
                actualModel = actualModel ?: "",
                inputTokens = inputTokens ?: 0,
                outputTokens = outputTokens ?: 0,
                timestamp = now,
                estimated = usageEstimated,
                durationMs = durationMs,
                ttftMs = ttftMs
            )
        }
        msg.toMessage()
    }

    /** /goal、/spec 命令的处理结果。 */
    private sealed class AgentSessionCommandOutcome {
        /** 已完成处理：向聊天返回本地说明，本轮结束。 */
        data class Reply(val content: String) : AgentSessionCommandOutcome()

        /**
         * 状态已更新且需要立即驱动 Agent：instruction 将接管本轮用户消息
         * （命令原文已被 isLocalCommandMessage 过滤，不进入模型上下文）。
         */
        data class Kickoff(val instruction: String) : AgentSessionCommandOutcome()
    }

    /**
     * 处理 Agent 会话目标命令（/goal、/spec）。
     *
     * 设计参考主流 harness：
     * - /goal：DSH / Claude Code 的持久目标语义 —— 目标持久化到会话并注入每轮提示词，
     *   AI 跨轮围绕目标推进；/goal done、/goal clear 结束目标。
     * - /spec：GitHub Spec Kit /specify 与 Kiro Specs 的规格驱动开发 —— 先让 AI 起草
     *   规格文档（specs/&lt;功能&gt;/spec.md），用户 /spec approve 批准后按规格任务清单实现。
     *
     * 仅 Agent 会话可用；其他会话模式一律返回说明文本。
     */
    private suspend fun handleAgentSessionCommand(
        session: LocalSessionEntity,
        command: LocalParsedCommand,
        onStateEvent: suspend (RealtimeEvent) -> Unit
    ): AgentSessionCommandOutcome {
        if (session.companionMode) return AgentSessionCommandOutcome.Reply("单会话角色不提供 Agent 目标和规格任务。")
        if (!session.sessionMode.equals("agent", ignoreCase = true)) {
            return AgentSessionCommandOutcome.Reply(
                "`${command.name}` 仅支持在 Agent 会话中使用；请先把会话切换为 Agent 模式。"
            )
        }
        val args = command.args.trim()
        return if (command.action == LocalCommandAction.GOAL) {
            handleAgentGoalCommand(session, args, onStateEvent)
        } else {
            handleAgentSpecCommand(session, args, onStateEvent)
        }
    }

    /** /goal 子命令：无参数查看、done/complete 完成、clear/cancel 取消、其余为目标文本。 */
    private suspend fun handleAgentGoalCommand(
        session: LocalSessionEntity,
        args: String,
        onStateEvent: suspend (RealtimeEvent) -> Unit
    ): AgentSessionCommandOutcome {
        val sub = args.lowercase()
        val hasGoal = !session.agentGoal.isNullOrBlank()
        return when {
            args.isEmpty() -> {
                val current = session.agentGoal?.trim().orEmpty()
                AgentSessionCommandOutcome.Reply(
                    if (current.isBlank()) {
                        "当前会话没有设置目标。\n\n用法：`/goal <目标描述>` 设置目标；设置后 AI 每轮都会围绕目标推进。" +
                            "`/goal done` 标记完成，`/goal clear` 取消。"
                    } else {
                        buildString {
                            appendLine("🎯 **当前会话目标**")
                            appendLine()
                            appendLine(current)
                            appendLine()
                            append("`/goal <新目标>` 替换；`/goal done` 标记完成；`/goal clear` 取消。")
                        }
                    }
                )
            }
            sub == "done" || sub == "complete" || sub == "完成" -> {
                sessionDao.updateAgentGoal(session.id, null)
                onStateEvent(RealtimeEvent.AgentGoalUpdated(session.id, null))
                AgentSessionCommandOutcome.Reply(
                    if (hasGoal) "✅ 会话目标已完成并移除。聊天记录与工作区不受影响。"
                    else "当前会话没有进行中的目标。用 `/goal <目标描述>` 设置一个。"
                )
            }
            sub == "clear" || sub == "cancel" || sub == "清除" || sub == "取消" || sub == "off" -> {
                sessionDao.updateAgentGoal(session.id, null)
                onStateEvent(RealtimeEvent.AgentGoalUpdated(session.id, null))
                AgentSessionCommandOutcome.Reply(
                    if (hasGoal) "🧹 已取消当前会话目标，AI 不再围绕它推进。"
                    else "当前会话没有进行中的目标。"
                )
            }
            else -> {
                sessionDao.updateAgentGoal(session.id, args)
                onStateEvent(RealtimeEvent.AgentGoalUpdated(session.id, args))
                AgentSessionCommandOutcome.Reply(
                    buildString {
                        appendLine("🎯 **会话目标已设置**")
                        appendLine()
                        appendLine(args)
                        appendLine()
                        append(
                            "该目标已持久化并注入 AI 的每轮上下文，跨多轮持续有效，直到完成或取消。" +
                                "直接发送消息即可让 AI 围绕目标推进；`/goal` 查看，`/goal done` 标记完成，`/goal clear` 取消。"
                        )
                    }
                )
            }
        }
    }

    /** /spec 子命令：无参数查看、approve 批准、done 完成、clear 取消、其余为新规格任务。 */
    private suspend fun handleAgentSpecCommand(
        session: LocalSessionEntity,
        args: String,
        onStateEvent: suspend (RealtimeEvent) -> Unit
    ): AgentSessionCommandOutcome {
        val current = com.nekobot.app.data.model.AgentSessionSpec.fromJson(session.agentSpec)
        val sub = args.lowercase()
        return when {
            args.isEmpty() -> AgentSessionCommandOutcome.Reply(agentSpecStatusText(current))
            sub == "approve" || sub == "approved" || sub == "批准" || sub == "同意" -> {
                if (current == null) {
                    AgentSessionCommandOutcome.Reply(
                        "当前没有规格任务。用 `/spec <功能描述>` 发起一个：AI 会先起草规格文档，确认后再实现。"
                    )
                } else {
                    val approved = current.copy(
                        status = com.nekobot.app.data.model.AgentSessionSpec.STATUS_APPROVED
                    )
                    sessionDao.updateAgentSpec(
                        session.id,
                        com.nekobot.app.data.model.AgentSessionSpec.encode(approved)
                    )
                    onStateEvent(RealtimeEvent.AgentSpecUpdated(session.id, approved))
                    AgentSessionCommandOutcome.Kickoff(agentSpecApprovedInstruction(approved))
                }
            }
            sub == "done" || sub == "complete" || sub == "完成" -> {
                if (current == null) {
                    AgentSessionCommandOutcome.Reply("当前没有规格任务。")
                } else {
                    sessionDao.updateAgentSpec(session.id, null)
                    onStateEvent(RealtimeEvent.AgentSpecUpdated(session.id, null))
                    AgentSessionCommandOutcome.Reply(
                        "✅ 规格任务「${current.feature}」已完成并移除；规格文档保留在 `${current.path}`，可随时查阅。"
                    )
                }
            }
            sub == "clear" || sub == "cancel" || sub == "清除" || sub == "取消" || sub == "off" -> {
                if (current == null) {
                    AgentSessionCommandOutcome.Reply("当前没有规格任务。")
                } else {
                    sessionDao.updateAgentSpec(session.id, null)
                    onStateEvent(RealtimeEvent.AgentSpecUpdated(session.id, null))
                    AgentSessionCommandOutcome.Reply(
                        "🧹 已取消规格任务「${current.feature}」；规格文档保留在 `${current.path}`。"
                    )
                }
            }
            else -> {
                val spec = com.nekobot.app.data.model.AgentSessionSpec(
                    feature = args,
                    path = "specs/${com.nekobot.app.data.model.AgentSessionSpec.slugify(args)}/spec.md",
                    status = com.nekobot.app.data.model.AgentSessionSpec.STATUS_DRAFT,
                    createdAt = nowIso()
                )
                sessionDao.updateAgentSpec(
                    session.id,
                    com.nekobot.app.data.model.AgentSessionSpec.encode(spec)
                )
                onStateEvent(RealtimeEvent.AgentSpecUpdated(session.id, spec))
                AgentSessionCommandOutcome.Kickoff(agentSpecDraftInstruction(spec))
            }
        }
    }

    /** /spec 无参数时返回的规格任务状态说明。 */
    private fun agentSpecStatusText(
        spec: com.nekobot.app.data.model.AgentSessionSpec?
    ): String {
        if (spec == null) {
            return "当前会话没有规格任务。\n\n用法：`/spec <功能描述>` 发起规格任务，AI 先起草规格文档；" +
                "`/spec approve` 批准后按规格实现；`/spec done` 标记完成；`/spec clear` 取消。"
        }
        val statusText = when (spec.status) {
            com.nekobot.app.data.model.AgentSessionSpec.STATUS_APPROVED -> "已批准，实现中"
            else -> "起草中，待确认"
        }
        return buildString {
            appendLine("📋 **规格任务**")
            appendLine()
            appendLine("• 功能：${spec.feature}")
            appendLine("• 状态：$statusText")
            appendLine("• 规格：`${spec.path}`")
            appendLine("• 创建：${spec.createdAt}")
            appendLine()
            append(
                when (spec.status) {
                    com.nekobot.app.data.model.AgentSessionSpec.STATUS_APPROVED ->
                        "AI 会按规格任务清单实现；`/spec done` 标记完成，`/spec clear` 取消。"
                    else ->
                        "阅读规格文档后输入 `/spec approve` 批准实现，或直接发送修改意见；`/spec clear` 取消。"
                }
            )
        }
    }

    /** /spec 设置后立即驱动 Agent 起草规格文档的合成用户指令。 */
    private fun agentSpecDraftInstruction(
        spec: com.nekobot.app.data.model.AgentSessionSpec
    ): String =
        "【规格任务】用户刚通过 /spec 发起规格任务：「${spec.feature}」。" +
            "请立即按系统提示中的规格工作流起草规格文档 ${spec.path}，" +
            "完成后在回复中给出规格摘要，并提示用户输入 /spec approve 批准，或直接提出修改意见。"

    /** /spec approve 后立即驱动 Agent 按规格实现的合成用户指令。 */
    private fun agentSpecApprovedInstruction(
        spec: com.nekobot.app.data.model.AgentSessionSpec
    ): String =
        "【规格任务】用户已通过 /spec approve 批准规格「${spec.feature}」，规格文档位于 ${spec.path}。" +
            "请立即读取规格文档，按系统提示中的规格工作流开始实现：用 todo_write 同步任务清单，逐项实现并验证。"

    /**
     * 执行本地斜杠命令并保存一条普通 assistant 回复。
     *
     * 这里只放 Android 能稳定完成的能力。依赖 Python native wheel、QQ Bot API 或
     * 服务器进程的命令由命令目录统一返回说明，不能继续落入 AI Pipeline 猜测执行。
     */
    private suspend fun executeLocalSlashCommand(
        session: LocalSessionEntity,
        activeModel: LocalAiModelEntity,
        command: LocalParsedCommand,
        parentMessageId: String,
        onProgress: suspend (ThinkingCard) -> Unit = {}
    ): Message {
        val progressReporter = when (command.action) {
            LocalCommandAction.JM_RANK,
            LocalCommandAction.JM_DOWNLOAD,
            LocalCommandAction.JM_SEARCH,
            LocalCommandAction.NOVEL_SEARCH,
            LocalCommandAction.NOVEL_SEARCH_AUTHOR,
            LocalCommandAction.NOVEL_HOT,
            LocalCommandAction.NOVEL_RANDOM,
            LocalCommandAction.NOVEL_INFO,
            LocalCommandAction.NOVEL_SELECT,
            LocalCommandAction.NOVEL_RES -> LocalCommandProgressReporter(
                parentMessageId = parentMessageId,
                onUpdate = { card ->
                    updateMessageThinkingCards(parentMessageId, listOf(card))
                    onProgress(card)
                }
            )
            // 插件命令由脚本自行决定是否上报进度；报告器本身廉价，
            // 统一建好再交给运行时，插件不调用 chat.progress 就不会产生任何卡片。
            LocalCommandAction.PLUGIN -> LocalCommandProgressReporter(
                parentMessageId = parentMessageId,
                onUpdate = { card ->
                    updateMessageThinkingCards(parentMessageId, listOf(card))
                    onProgress(card)
                }
            )
            else -> null
        }
        val content = when (command.action) {
            LocalCommandAction.HELP -> LocalSlashCommands.helpText(appContext)
            LocalCommandAction.LOCAL_STATUS -> localStatusText(session, activeModel)
            LocalCommandAction.EXPORT_CHAT -> localExportChatText(session)
            LocalCommandAction.NOTE_ADD -> localNoteAddText(session.id, command.args)
            LocalCommandAction.NOTES_SHOW -> localNotesShowText(session.id)
            LocalCommandAction.TTS -> executeLocalTtsCommand(session, command.args)
            LocalCommandAction.WORKSPACE_LIST -> localWorkspaceListText(session.id)
            LocalCommandAction.WORKSPACE_SEND -> localWorkspaceSendText(session.id, command.args)
            LocalCommandAction.ROLL -> localCommandResult {
                LocalCommandUtilities.rollDiceText(command.args)
            }
            LocalCommandAction.RANDOM_RPS -> {
                val choice = listOf("石头 ✊", "剪刀 ✌️", "布 ✋").random()
                "我出：**$choice**"
            }
            LocalCommandAction.COIN ->
                if (kotlin.random.Random.nextBoolean()) "🪙 **正面**" else "🪙 **反面**"
            LocalCommandAction.PICK -> localCommandResult {
                LocalCommandUtilities.pickText(command.args)
            }
            LocalCommandAction.CALCULATE -> localCommandResult {
                val result = LocalCommandUtilities.calculate(command.args)
                "🧮 **计算结果：$result**"
            }
            LocalCommandAction.PASSWORD -> localCommandResult {
                val password = LocalCommandUtilities.generatePassword(command.args)
                "🔐 已在本机生成随机密码：\n\n`$password`\n\n密码不会发送给 AI 或服务器。"
            }
            LocalCommandAction.HASH -> localCommandResult {
                val digest = LocalCommandUtilities.sha256(command.args)
                "SHA-256：\n\n`$digest`"
            }
            LocalCommandAction.FORTUNE -> localFortuneText(session.id)
            LocalCommandAction.JM_RANK ->
                localJmRankingText(session.id, command.args, progressReporter)
            LocalCommandAction.JM_DOWNLOAD ->
                localJmDownloadPdfText(session.id, command.args, progressReporter)
            LocalCommandAction.JM_SEARCH ->
                localJmSearchText(session.id, command.args, progressReporter)
            LocalCommandAction.NOVEL_SEARCH ->
                localNovelSearchText(session.id, command.args, progressReporter, byAuthor = false)
            LocalCommandAction.NOVEL_SEARCH_AUTHOR ->
                localNovelSearchText(session.id, command.args, progressReporter, byAuthor = true)
            LocalCommandAction.NOVEL_HOT ->
                localNovelHotText(session.id, command.args, progressReporter)
            LocalCommandAction.NOVEL_RANDOM ->
                localNovelRandomText(session.id, progressReporter)
            LocalCommandAction.NOVEL_INFO ->
                localNovelInfoText(session.id, command.args, progressReporter)
            LocalCommandAction.NOVEL_SELECT ->
                localNovelSelectText(session.id, command.args, progressReporter)
            LocalCommandAction.NOVEL_RES ->
                localNovelResText(session.id, command.args, progressReporter)
            LocalCommandAction.WENKU8_LOGIN ->
                "请在聊天框输入 `/wenku8_login` 打开 wenku8 登录界面。"
            LocalCommandAction.NOVEL_SET_COOKIE ->
                localNovelSetCookieText(command.args)
            // /goal、/spec 在 chatWithPipeline 的命令拦截阶段处理，
            // 这里只是穷尽 when 的防御分支，正常不会到达。
            LocalCommandAction.GOAL, LocalCommandAction.SPEC ->
                "`${command.name}` 仅支持在 Agent 会话中使用。"
            LocalCommandAction.PLUGIN ->
                command.pluginCommand?.let { binding ->
                    if (binding.openPage.isNotBlank()) {
                        // 声明了 open_page 的命令直接打开插件页面，不进入 JS 运行时。
                        openPluginPageFromCommand(binding, session.id, command.args, parentMessageId)
                    } else {
                        ServiceContainer.pluginManager.execute(
                            binding = binding,
                            sessionId = session.id,
                            args = command.args,
                            repository = this@LocalRepository,
                            progressReporter = progressReporter
                        )
                    }
                } ?: "插件命令绑定已失效，请重新打开会话后重试。"
            LocalCommandAction.UNKNOWN -> LocalSlashCommands.unknownMessage(command.name, appContext)
        }
        return addAssistantMessage(
            sessionId = session.id,
            content = content,
            model = LOCAL_COMMAND_MODEL
        )
    }

    /**
     * 打开插件页面的命令：不执行插件 JS，请求 UI 导航到页面并返回一条简短回复。
     *
     * 会话上下文与命令参数会一并传给页面（页面可通过 `__NEKO_LAUNCH__` 读取），
     * 因此从聊天命令打开的页面可以使用 `host.chat.current()` 与 `host.progress.update`。
     */
    private fun openPluginPageFromCommand(
        binding: com.nekobot.app.data.local.plugin.PluginCommandBinding,
        sessionId: String,
        args: String,
        progressParentMessageId: String
    ): String {
        val plugin = ServiceContainer.pluginManager.installed.value
            .firstOrNull { it.id == binding.pluginId && it.enabled }
        val page = plugin?.pages?.firstOrNull { it.id == binding.openPage }
        if (plugin == null || page == null) {
            return "插件页面不可用：${binding.pluginId}/${binding.openPage}（插件可能已停用或页面已移除）"
        }
        ServiceContainer.requestPluginPage(
            pluginId = plugin.id,
            pageId = page.id,
            sessionId = sessionId,
            args = args,
            progressParentMessageId = progressParentMessageId
        )
        return "已打开插件页面「${page.title}」。"
    }

    private suspend fun localStatusText(
        session: LocalSessionEntity,
        activeModel: LocalAiModelEntity
    ): String {
        val messages = messageDao.listBySession(session.id).dropLast(1)
        val userCount = messages.count { it.role.equals("user", ignoreCase = true) }
        val assistantCount = messages.count { it.role.equals("assistant", ignoreCase = true) }
        val inputTokens = messages.sumOf { it.inputTokens ?: 0 }
        val outputTokens = messages.sumOf { it.outputTokens ?: 0 }
        val workspaceRoot = localWorkspaceRoot(session.id)
        val workspaceFiles = workspaceRoot
            ?.walkTopDown()
            ?.filter { it.isFile }
            ?.toList()
            .orEmpty()
        val workspaceBytes = workspaceFiles.sumOf(File::length)
        val ttsEnabled = session.ttsConfig
            ?.let { raw ->
                runCatching {
                    JsonParser.parseString(raw).asJsonObject
                        .get("enabled")
                        ?.takeUnless { it.isJsonNull }
                        ?.asBoolean
                }.getOrNull()
            }
            ?: false
        val mode = when (session.sessionMode.lowercase()) {
            "agent" -> "Agent"
            "group" -> "群聊"
            else -> "角色对话"
        }
        return buildString {
            appendLine("📱 **本地会话状态**")
            appendLine()
            appendLine("• 会话：${session.name}")
            appendLine("• 模式：$mode")
            session.characterName?.takeIf { it.isNotBlank() }?.let {
                appendLine("• 角色：$it")
            }
            appendLine("• 模型：${activeModel.name.ifBlank { activeModel.model }}")
            appendLine("• 消息：${messages.size} 条（用户 $userCount / AI $assistantCount）")
            appendLine("• 已记录 Token：${inputTokens + outputTokens}（输入 $inputTokens / 输出 $outputTokens）")
            appendLine("• 工作区：${workspaceFiles.size} 个文件，${formatLocalFileSize(workspaceBytes)}")
            append("• TTS：${if (ttsEnabled) "已开启" else "已关闭"}")
        }
    }

    private suspend fun localExportChatText(session: LocalSessionEntity): String {
        val root = localWorkspaceRoot(session.id)
            ?: return "无法打开当前会话工作区。"
        val messages = messageDao.listBySession(session.id).dropLast(1)
        if (messages.isEmpty()) return "当前会话还没有可导出的消息。"

        val exportedAt = java.time.LocalDateTime.now()
        val fileStamp = exportedAt.format(
            java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
        )
        val relativePath = "exports/chat-$fileStamp.md"
        val target = File(root, relativePath)
        target.parentFile?.mkdirs()
        val markdown = buildString {
            appendLine("# ${session.name}")
            appendLine()
            appendLine("- 导出时间：${exportedAt.format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME)}")
            appendLine("- 会话模式：${session.sessionMode}")
            session.characterName?.takeIf { it.isNotBlank() }?.let {
                appendLine("- 角色：$it")
            }
            appendLine()
            messages.forEach { message ->
                val role = when (message.role.lowercase()) {
                    "user", "human" -> "用户"
                    "assistant" -> message.sender?.takeIf { it.isNotBlank() } ?: "AI"
                    else -> message.role
                }
                appendLine("## $role · ${message.timestamp}")
                appendLine()
                appendLine(message.content.ifBlank { "（空消息）" })
                appendLine()
            }
        }
        return runCatching {
            target.writeText(markdown, Charsets.UTF_8)
            "已将 ${messages.size} 条消息导出到本地工作区。\n\n[File: $relativePath]"
        }.getOrElse { error ->
            "导出失败：${error.message ?: "无法写入文件"}"
        }
    }

    private fun localNoteAddText(sessionId: String, rawNote: String): String {
        val note = rawNote.trim()
        if (note.isEmpty()) return "格式：`/note <内容>`"
        if (note.length > 10_000) return "单条速记不能超过 10000 个字符。"
        val root = localWorkspaceRoot(sessionId)
            ?: return "无法打开当前会话工作区。"
        val relativePath = "notes/local-notes.md"
        val target = File(root, relativePath)
        target.parentFile?.mkdirs()
        val timestamp = java.time.LocalDateTime.now()
            .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
        val indented = note
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace("\n", "\n  ")
        return runCatching {
            if (!target.exists()) {
                target.writeText("# 本地速记\n\n", Charsets.UTF_8)
            }
            target.appendText("- **$timestamp**\n  $indented\n\n", Charsets.UTF_8)
            "已保存本地速记。\n\n[File: $relativePath]"
        }.getOrElse { error ->
            "保存速记失败：${error.message ?: "无法写入文件"}"
        }
    }

    private fun localNotesShowText(sessionId: String): String {
        val root = localWorkspaceRoot(sessionId)
            ?: return "无法打开当前会话工作区。"
        val relativePath = "notes/local-notes.md"
        val target = File(root, relativePath)
        return if (target.isFile) {
            "[File: $relativePath]"
        } else {
            "当前会话还没有本地速记，使用 `/note <内容>` 添加。"
        }
    }

    private suspend fun executeLocalTtsCommand(
        session: LocalSessionEntity,
        args: String
    ): String {
        val config = session.ttsConfig
            ?.let { raw ->
                runCatching { JsonParser.parseString(raw).asJsonObject }.getOrNull()
            }
            ?: JsonObject()
        val currentlyEnabled = config.get("enabled")
            ?.takeUnless { it.isJsonNull }
            ?.asBoolean
            ?: false

        val enabled = when (args.trim().lowercase()) {
            "" -> !currentlyEnabled
            "on", "开启", "开" -> true
            "off", "关闭", "关" -> false
            else -> return "格式：`/tts [on|off]`"
        }
        config.addProperty("enabled", enabled)
        // 留空时由所选 TTS 模型使用自己的默认音色，避免小米/豆包误用 OpenAI 的 alloy。
        if (!config.has("voice")) config.addProperty("voice", "")
        updateSession(session.id, ttsConfig = config.toString())

        if (!enabled) return "已关闭当前会话的 TTS。"

        val hasTtsModel = aiModelDao.listByPurpose("tts").isNotEmpty()
        return if (hasTtsModel) {
            "已开启当前会话的 TTS。"
        } else {
            "已开启当前会话的 TTS，但还没有可用的 TTS 模型；请先在 AI 配置中心添加并启用 `purpose=tts` 的模型。"
        }
    }

    private fun localWorkspaceListText(sessionId: String): String {
        val root = localWorkspaceRoot(sessionId)
            ?: return "无法打开当前会话工作区。"
        val files = root.walkTopDown()
            .filter { it.isFile }
            .take(100)
            .toList()

        if (files.isEmpty()) return "当前会话工作区为空。"

        val lines = files.map { file ->
            val relative = file.relativeTo(root).invariantSeparatorsPath
            "• `$relative`（${formatLocalFileSize(file.length())}）"
        }
        return buildString {
            appendLine("当前会话工作区")
            appendLine()
            append(lines.joinToString("\n"))
            if (files.size >= 100) append("\n\n仅显示前 100 个文件。")
            append("\n\n使用 `/ws_send <文件名>` 发送文件。")
        }
    }

    private fun localWorkspaceSendText(sessionId: String, rawPath: String): String {
        if (rawPath.isBlank()) return "格式：`/ws_send <文件名>`"
        val root = localWorkspaceRoot(sessionId)
            ?: return "无法打开当前会话工作区。"
        val relativeInput = rawPath
            .trim()
            .removeSurrounding("\"")
            .removeSurrounding("'")
            .replace('\\', '/')
        val target = runCatching { File(root, relativeInput).canonicalFile }.getOrNull()
            ?: return "文件路径无效：`$relativeInput`"
        val isInside = target.path == root.path ||
            target.path.startsWith(root.path + File.separator)
        if (!isInside || !target.isFile) {
            return "工作区中找不到文件：`$relativeInput`"
        }
        val relative = target.relativeTo(root).invariantSeparatorsPath
        return "[File: $relative]"
    }

    private fun localWorkspaceRoot(sessionId: String): File? =
        appContext?.filesDir
            ?.let { filesDir -> LocalWorkspaceStorage.resolve(filesDir, sessionId) }
            ?.canonicalFile

    private fun executeLocalBrowserTool(
        sessionId: String,
        args: Map<String, Any>
    ): Map<String, Any> {
        val context = appContext
            ?: return mapOf("success" to false, "error" to "应用上下文未初始化，无法使用浏览器")
        val workspaceRoot = localWorkspaceRoot(sessionId)
            ?: return mapOf("success" to false, "error" to "无法打开当前会话工作区")
        val browser = localBrowserTools.computeIfAbsent(sessionId) {
            LocalBrowserTool(
                context = context,
                sessionId = sessionId,
                workspaceRoot = workspaceRoot
            )
        }
        return browser.execute(args)
    }

    private inline fun localCommandResult(block: () -> String): String =
        runCatching(block).getOrElse { error ->
            error.message ?: "命令执行失败。"
        }

    private suspend fun localJmRankingText(
        sessionId: String,
        rawPeriod: String,
        progressReporter: LocalCommandProgressReporter?
    ): String {
        val rankingRequest = try {
            parseLocalJmRankingRequest(rawPeriod)
        } catch (error: Exception) {
            val message = error.message ?: "格式：`/jmrank [周排行|月排行] [数量]`"
            progressReporter?.update(
                content = "JM 排行参数错误",
                progress = 0,
                steps = listOf(
                    ThinkingStep(type = "done", name = "参数校验失败", status = "error", detail = message)
                ),
                isComplete = true,
                force = true
            )
            return message
        }
        val period = rankingRequest.period
        val currentProgress = AtomicInteger(0)

        suspend fun report(
            content: String,
            progress: Int,
            steps: List<ThinkingStep>,
            isComplete: Boolean = false,
            force: Boolean = false
        ) {
            currentProgress.set(progress.coerceIn(0, 100))
            progressReporter?.update(content, progress, steps, isComplete, force)
        }

        report(
            content = "获取 JM ${period.displayName}",
            progress = 0,
            steps = listOf(
                ThinkingStep(
                    type = "knowledge",
                    name = "获取排行榜数据",
                    status = "running",
                    detail = period.displayName
                )
            ),
            force = true
        )

        return try {
            val entries = withContext(Dispatchers.IO) {
                localJmRankingClient.fetchRanking(period, limit = rankingRequest.limit)
            }
            report(
                content = "处理 JM ${period.displayName}",
                progress = 12,
                steps = listOf(
                    ThinkingStep(
                        type = "knowledge",
                        name = "获取排行榜数据",
                        status = "done",
                        detail = "${entries.size} 条"
                    ),
                    ThinkingStep(
                        type = "image",
                        name = "下载高清封面",
                        status = "running",
                        detail = "0/${entries.size}"
                    )
                ),
                force = true
            )
            val semaphore = Semaphore(6)
            val completedCovers = AtomicInteger(0)
            val successfulCovers = AtomicInteger(0)
            val covers = coroutineScope {
                entries.map { entry ->
                    async(Dispatchers.IO) {
                        val cover = semaphore.withPermit {
                            localJmRankingClient.fetchCoverDataUrl(entry.id)
                        }
                        if (!cover.isNullOrBlank()) successfulCovers.incrementAndGet()
                        val completed = completedCovers.incrementAndGet()
                        val progress = progressBetween(12, 90, completed, entries.size)
                        report(
                            content = "下载 JM 排行封面",
                            progress = progress,
                            steps = listOf(
                                ThinkingStep(
                                    type = "knowledge",
                                    name = "获取排行榜数据",
                                    status = "done",
                                    detail = "${entries.size} 条"
                                ),
                                ThinkingStep(
                                    type = "image",
                                    name = "下载高清封面",
                                    status = if (completed == entries.size) "done" else "running",
                                    detail = "$completed/${entries.size}，成功 ${successfulCovers.get()} 张"
                                )
                            )
                        )
                        entry.id to cover
                    }
                }.awaitAll().toMap()
            }
            report(
                content = "生成 JM 排行文件",
                progress = 94,
                steps = listOf(
                    ThinkingStep(
                        type = "knowledge",
                        name = "获取排行榜数据",
                        status = "done",
                        detail = "${entries.size} 条"
                    ),
                    ThinkingStep(
                        type = "image",
                        name = "下载高清封面",
                        status = "done",
                        detail = "成功 ${successfulCovers.get()}/${entries.size} 张"
                    ),
                    ThinkingStep(
                        type = "file",
                        name = "生成排行榜 HTML",
                        status = "running"
                    )
                ),
                force = true
            )
            val html = buildLocalJmRankingHtml(period, entries, covers)
            val root = localWorkspaceRoot(sessionId)
                ?: error("无法打开当前会话工作区。")
            val rankDir = File(root, "rank")
            if (!rankDir.exists() && !rankDir.mkdirs()) {
                error("无法创建排行榜目录。")
            }
            val periodName = period.name.lowercase(Locale.ROOT)
            val fileName = "jm-$periodName-${System.currentTimeMillis()}.html"
            withContext(Dispatchers.IO) {
                File(rankDir, fileName).writeText(html, Charsets.UTF_8)
            }
            val coverCount = covers.values.count { !it.isNullOrBlank() }
            report(
                content = "JM ${period.displayName}已生成",
                progress = 100,
                steps = listOf(
                    ThinkingStep(
                        type = "knowledge",
                        name = "获取排行榜数据",
                        status = "done",
                        detail = "${entries.size} 条"
                    ),
                    ThinkingStep(
                        type = "image",
                        name = "下载高清封面",
                        status = "done",
                        detail = "成功 $coverCount/${entries.size} 张"
                    ),
                    ThinkingStep(
                        type = "file",
                        name = "生成排行榜 HTML",
                        status = "done",
                        detail = "rank/$fileName"
                    )
                ),
                isComplete = true,
                force = true
            )
            "已生成 JM ${period.displayName}：${entries.size} 条，成功获取 $coverCount 张封面。" +
                "\n\n[File: rank/$fileName]"
        } catch (error: CancellationException) {
            withContext(NonCancellable) {
                progressReporter?.update(
                    content = "JM ${period.displayName}已取消",
                    progress = currentProgress.get(),
                    steps = listOf(
                        ThinkingStep(type = "done", name = "任务已取消", status = "error")
                    ),
                    isComplete = true,
                    force = true
                )
            }
            throw error
        } catch (error: Exception) {
            val message = error.message ?: "获取 JM ${period.displayName}失败，请稍后重试。"
            progressReporter?.update(
                content = "JM ${period.displayName}获取失败",
                progress = currentProgress.get(),
                steps = listOf(
                    ThinkingStep(type = "done", name = "任务失败", status = "error", detail = message)
                ),
                isComplete = true,
                force = true
            )
            message
        }
    }

    private suspend fun localJmSearchText(
        sessionId: String,
        rawQuery: String,
        progressReporter: LocalCommandProgressReporter?
    ): String {
        val searchRequest = try {
            parseLocalJmSearchRequest(rawQuery)
        } catch (error: Exception) {
            val message = error.message ?: "格式：`/jm_search <关键词或漫画ID> [数量]`"
            progressReporter?.update(
                content = "JM 搜索参数错误",
                progress = 0,
                steps = listOf(
                    ThinkingStep(type = "done", name = "参数校验失败", status = "error", detail = message)
                ),
                isComplete = true,
                force = true
            )
            return message
        }
        val query = searchRequest.query
        val directAlbumId = query.takeIf { it.matches(Regex("\\d+")) }
        val currentProgress = AtomicInteger(0)

        suspend fun report(
            content: String,
            progress: Int,
            steps: List<ThinkingStep>,
            isComplete: Boolean = false,
            force: Boolean = false
        ) {
            currentProgress.set(progress.coerceIn(0, 100))
            progressReporter?.update(content, progress, steps, isComplete, force)
        }

        report(
            content = if (directAlbumId == null) "搜索 JM 漫画" else "获取 JM$directAlbumId",
            progress = 0,
            steps = listOf(
                ThinkingStep(
                    type = "knowledge",
                    name = if (directAlbumId == null) "搜索漫画" else "获取漫画信息",
                    status = "running",
                    detail = query
                )
            ),
            force = true
        )

        return try {
            val entries = withContext(Dispatchers.IO) {
                if (directAlbumId == null) {
                    localJmRankingClient.searchSite(query, limit = searchRequest.limit)
                } else {
                    localJmRankingClient.fetchAlbum(directAlbumId).let { album ->
                        listOf(LocalJmSearchEntry(album.id, album.title))
                    }
                }
            }
            if (entries.isEmpty()) {
                val message = "没有找到与“$query”相关的 JM 漫画。"
                report(
                    content = "JM 搜索无结果",
                    progress = 100,
                    steps = listOf(
                        ThinkingStep(type = "knowledge", name = "搜索漫画", status = "done", detail = "0 条")
                    ),
                    isComplete = true,
                    force = true
                )
                return message
            }

            report(
                content = "处理 JM 搜索结果",
                progress = 12,
                steps = listOf(
                    ThinkingStep(
                        type = "knowledge",
                        name = if (directAlbumId == null) "搜索漫画" else "获取漫画信息",
                        status = "done",
                        detail = "${entries.size} 条"
                    ),
                    ThinkingStep(
                        type = "image",
                        name = "下载高清封面",
                        status = "running",
                        detail = "0/${entries.size}"
                    )
                ),
                force = true
            )
            val semaphore = Semaphore(6)
            val completedCovers = AtomicInteger(0)
            val successfulCovers = AtomicInteger(0)
            val covers = coroutineScope {
                entries.map { entry ->
                    async(Dispatchers.IO) {
                        val cover = semaphore.withPermit {
                            localJmRankingClient.fetchCoverDataUrl(entry.id)
                        }
                        if (!cover.isNullOrBlank()) successfulCovers.incrementAndGet()
                        val completed = completedCovers.incrementAndGet()
                        report(
                            content = "下载 JM 搜索封面",
                            progress = progressBetween(12, 90, completed, entries.size),
                            steps = listOf(
                                ThinkingStep(
                                    type = "knowledge",
                                    name = if (directAlbumId == null) "搜索漫画" else "获取漫画信息",
                                    status = "done",
                                    detail = "${entries.size} 条"
                                ),
                                ThinkingStep(
                                    type = "image",
                                    name = "下载高清封面",
                                    status = if (completed == entries.size) "done" else "running",
                                    detail = "$completed/${entries.size}，成功 ${successfulCovers.get()} 张"
                                )
                            )
                        )
                        entry.id to cover
                    }
                }.awaitAll().toMap()
            }

            report(
                content = "生成 JM 搜索文件",
                progress = 94,
                steps = listOf(
                    ThinkingStep(
                        type = "knowledge",
                        name = if (directAlbumId == null) "搜索漫画" else "获取漫画信息",
                        status = "done",
                        detail = "${entries.size} 条"
                    ),
                    ThinkingStep(
                        type = "image",
                        name = "下载高清封面",
                        status = "done",
                        detail = "成功 ${successfulCovers.get()}/${entries.size} 张"
                    ),
                    ThinkingStep(type = "file", name = "生成搜索 HTML", status = "running")
                ),
                force = true
            )
            val root = localWorkspaceRoot(sessionId)
                ?: error("无法打开当前会话工作区。")
            val searchDir = File(root, "search")
            if (!searchDir.exists() && !searchDir.mkdirs()) {
                error("无法创建搜索结果目录。")
            }
            val fileName = "jm-search-${System.currentTimeMillis()}.html"
            withContext(Dispatchers.IO) {
                File(searchDir, fileName).writeText(
                    buildLocalJmSearchHtml(query, entries, covers),
                    Charsets.UTF_8
                )
            }
            val coverCount = covers.values.count { !it.isNullOrBlank() }
            report(
                content = "JM 搜索已完成",
                progress = 100,
                steps = listOf(
                    ThinkingStep(
                        type = "knowledge",
                        name = if (directAlbumId == null) "搜索漫画" else "获取漫画信息",
                        status = "done",
                        detail = "${entries.size} 条"
                    ),
                    ThinkingStep(
                        type = "image",
                        name = "下载高清封面",
                        status = "done",
                        detail = "成功 $coverCount/${entries.size} 张"
                    ),
                    ThinkingStep(
                        type = "file",
                        name = "搜索 HTML 已保存",
                        status = "done",
                        detail = "search/$fileName"
                    )
                ),
                isComplete = true,
                force = true
            )
            "JM 搜索完成：${entries.size} 条，成功获取 $coverCount 张封面。\n\n[File: search/$fileName]"
        } catch (error: CancellationException) {
            withContext(NonCancellable) {
                progressReporter?.update(
                    content = "JM 搜索已取消",
                    progress = currentProgress.get(),
                    steps = listOf(
                        ThinkingStep(type = "done", name = "任务已取消", status = "error")
                    ),
                    isComplete = true,
                    force = true
                )
            }
            throw error
        } catch (error: Exception) {
            val message = error.message ?: "搜索 JM 漫画失败，请稍后重试。"
            progressReporter?.update(
                content = "JM 搜索失败",
                progress = currentProgress.get(),
                steps = listOf(
                    ThinkingStep(type = "done", name = "任务失败", status = "error", detail = message)
                ),
                isComplete = true,
                force = true
            )
            message
        }
    }

    private suspend fun localJmDownloadPdfText(
        sessionId: String,
        rawArgs: String,
        progressReporter: LocalCommandProgressReporter?
    ): String {
        val request = try {
            parseLocalJmDownloadRequest(rawArgs)
        } catch (error: Exception) {
            val message = error.message ?: "格式：`/jm <漫画ID> [--force]`"
            progressReporter?.update(
                content = "JM 下载参数错误",
                progress = 0,
                steps = listOf(
                    ThinkingStep(type = "done", name = "参数校验失败", status = "error", detail = message)
                ),
                isComplete = true,
                force = true
            )
            return message
        }
        val currentProgress = AtomicInteger(0)

        suspend fun report(
            content: String,
            progress: Int,
            steps: List<ThinkingStep>,
            isComplete: Boolean = false,
            force: Boolean = false
        ) {
            currentProgress.set(progress.coerceIn(0, 100))
            progressReporter?.update(content, progress, steps, isComplete, force)
        }

        report(
            content = "准备下载 JM${request.albumId}",
            progress = 0,
            steps = listOf(
                ThinkingStep(type = "knowledge", name = "获取漫画信息", status = "running")
            ),
            force = true
        )

        var partialFile: File? = null
        return try {
            val root = localWorkspaceRoot(sessionId)
                ?: error("无法打开当前会话工作区。")
            val downloadDir = File(root, "downloads")
            if (!downloadDir.exists() && !downloadDir.mkdirs()) {
                error("无法创建当前会话的下载目录。")
            }
            val album = withContext(Dispatchers.IO) {
                localJmRankingClient.fetchAlbum(request.albumId)
            }
            report(
                content = "读取《${album.title}》章节",
                progress = 6,
                steps = listOf(
                    ThinkingStep(
                        type = "knowledge",
                        name = "获取漫画信息",
                        status = "done",
                        detail = "${album.chapters.size} 章"
                    ),
                    ThinkingStep(
                        type = "knowledge",
                        name = "读取章节页数",
                        status = "running",
                        detail = "0/${album.chapters.size}"
                    )
                ),
                force = true
            )
            val semaphore = Semaphore(JM_CHAPTER_FETCH_CONCURRENCY)
            val completedChapters = AtomicInteger(0)
            val photos = coroutineScope {
                album.chapters.map { chapter ->
                    async(Dispatchers.IO) {
                        val photo = semaphore.withPermit {
                            localJmRankingClient.fetchPhoto(album, chapter)
                        }
                        val completed = completedChapters.incrementAndGet()
                        val progress = progressBetween(6, 15, completed, album.chapters.size)
                        report(
                            content = "读取《${album.title}》章节",
                            progress = progress,
                            steps = listOf(
                                ThinkingStep(
                                    type = "knowledge",
                                    name = "获取漫画信息",
                                    status = "done",
                                    detail = "${album.chapters.size} 章"
                                ),
                                ThinkingStep(
                                    type = "knowledge",
                                    name = "读取章节页数",
                                    status = if (completed == album.chapters.size) "done" else "running",
                                    detail = "$completed/${album.chapters.size}"
                                )
                            )
                        )
                        photo
                    }
                }.awaitAll()
            }
            val totalPages = photos.sumOf { it.imageFiles.size }
            if (totalPages <= 0) {
                error("JM${album.id} 没有可下载的图片。")
            }
            if (totalPages > JM_DEFAULT_MAX_PAGES && !request.force) {
                error(
                    "JM${album.id} 共 $totalPages 页，超过本地单次下载保护上限 " +
                        "$JM_DEFAULT_MAX_PAGES 页。确认存储空间充足后使用 " +
                        "`/jm ${album.id} --force`。"
                )
            }

            val estimatedBytes =
                totalPages.toLong() * JM_ESTIMATED_BYTES_PER_PAGE + JM_REQUIRED_FREE_RESERVE
            val availableBytes = StatFs(downloadDir.absolutePath).availableBytes
            if (availableBytes < estimatedBytes) {
                error(
                    "存储空间可能不足：预计至少需要 ${formatLocalFileSize(estimatedBytes)}，" +
                    "当前可用 ${formatLocalFileSize(availableBytes)}。"
                )
            }
            report(
                content = "准备下载《${album.title}》",
                progress = 16,
                steps = listOf(
                    ThinkingStep(
                        type = "knowledge",
                        name = "漫画与章节信息",
                        status = "done",
                        detail = "${photos.size} 章、$totalPages 页"
                    ),
                    ThinkingStep(
                        type = "image",
                        name = "准备图片解码",
                        status = "running"
                    )
                ),
                force = true
            )

            val timestamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
            val fileName = "JM${album.id}-$timestamp.pdf"
            val finalFile = File(downloadDir, fileName)
            val tempFile = File(downloadDir, "$fileName.part")
            partialFile = tempFile
            val scrambleId = withContext(Dispatchers.IO) {
                localJmRankingClient.fetchScrambleId(album, photos.first().id)
            }
            report(
                content = "下载《${album.title}》",
                progress = 18,
                steps = listOf(
                    ThinkingStep(
                        type = "knowledge",
                        name = "漫画与章节信息",
                        status = "done",
                        detail = "${photos.size} 章、$totalPages 页"
                    ),
                    ThinkingStep(
                        type = "image",
                        name = "下载并解码图片",
                        status = "running",
                        detail = "0/$totalPages 页"
                    ),
                    ThinkingStep(
                        type = "file",
                        name = "写入 PDF",
                        status = "running",
                        detail = "0/$totalPages 页"
                    )
                ),
                force = true
            )

            withContext(Dispatchers.IO) {
                var completedPages = 0
                LocalImagePdfWriter(tempFile).use { writer ->
                    photos.forEach { photo ->
                        photo.imageFiles.forEach { imageFile ->
                            currentCoroutineContext().ensureActive()
                            if (
                                writer.pageCount > 0 &&
                                writer.pageCount % JM_FREE_SPACE_CHECK_INTERVAL == 0
                            ) {
                                val remaining = StatFs(downloadDir.absolutePath).availableBytes
                                if (remaining < JM_MINIMUM_REMAINING_BYTES) {
                                    error(
                                        "下载已停止：设备剩余空间低于 " +
                                            formatLocalFileSize(JM_MINIMUM_REMAINING_BYTES)
                                    )
                                }
                            }
                            val image = localJmRankingClient.fetchPageJpeg(
                                album = album,
                                photoId = photo.id,
                                imageFile = imageFile,
                                scrambleId = scrambleId
                            )
                            writer.addJpegPage(
                                jpegBytes = image.jpegBytes,
                                pixelWidth = image.width,
                                pixelHeight = image.height
                            )
                            completedPages += 1
                            val progress = progressBetween(18, 96, completedPages, totalPages)
                            report(
                                content = "下载《${album.title}》",
                                progress = progress,
                                steps = listOf(
                                    ThinkingStep(
                                        type = "knowledge",
                                        name = "漫画与章节信息",
                                        status = "done",
                                        detail = "${photos.size} 章、$totalPages 页"
                                    ),
                                    ThinkingStep(
                                        type = "image",
                                        name = "下载并解码图片",
                                        status = if (completedPages == totalPages) "done" else "running",
                                        detail = "$completedPages/$totalPages 页 · ${photo.title}"
                                    ),
                                    ThinkingStep(
                                        type = "file",
                                        name = "写入 PDF",
                                        status = if (completedPages == totalPages) "done" else "running",
                                        detail = "$completedPages/$totalPages 页"
                                    )
                                )
                            )
                        }
                    }
                    writer.finish()
                }
            }
            report(
                content = "保存《${album.title}》PDF",
                progress = 98,
                steps = listOf(
                    ThinkingStep(
                        type = "image",
                        name = "下载并解码图片",
                        status = "done",
                        detail = "$totalPages/$totalPages 页"
                    ),
                    ThinkingStep(
                        type = "file",
                        name = "保存 PDF 文件",
                        status = "running"
                    )
                ),
                force = true
            )
            if (!tempFile.renameTo(finalFile)) {
                error("PDF 已生成，但无法从临时文件保存为最终文件。")
            }
            partialFile = null
            report(
                content = "《${album.title}》下载完成",
                progress = 100,
                steps = listOf(
                    ThinkingStep(
                        type = "knowledge",
                        name = "漫画与章节信息",
                        status = "done",
                        detail = "${photos.size} 章、$totalPages 页"
                    ),
                    ThinkingStep(
                        type = "image",
                        name = "下载并解码图片",
                        status = "done",
                        detail = "$totalPages 页"
                    ),
                    ThinkingStep(
                        type = "file",
                        name = "PDF 已保存",
                        status = "done",
                        detail = "downloads/$fileName · ${formatLocalFileSize(finalFile.length())}"
                    )
                ),
                isComplete = true,
                force = true
            )
            "已下载《${album.title}》：${photos.size} 章、$totalPages 页，" +
                "PDF ${formatLocalFileSize(finalFile.length())}。" +
                "\n\n[File: downloads/$fileName]"
        } catch (error: CancellationException) {
            withContext(NonCancellable) {
                withContext(Dispatchers.IO) {
                    partialFile?.takeIf { it.exists() }?.delete()
                }
                progressReporter?.update(
                    content = "JM${request.albumId} 下载已取消",
                    progress = currentProgress.get(),
                    steps = listOf(
                        ThinkingStep(type = "done", name = "任务已取消", status = "error")
                    ),
                    isComplete = true,
                    force = true
                )
            }
            throw error
        } catch (error: Exception) {
            partialFile?.takeIf { it.exists() }?.delete()
            val message = error.message ?: "下载 JM${request.albumId} 失败，请稍后重试。"
            progressReporter?.update(
                content = "JM${request.albumId} 下载失败",
                progress = currentProgress.get(),
                steps = listOf(
                    ThinkingStep(type = "done", name = "任务失败", status = "error", detail = message)
                ),
                isComplete = true,
                force = true
            )
            message
        }
    }

    // ==================== 轻小说命令（/findbook /fa /hotnovel /random_novel /info /select /novel_res /set_wenku_cookie）====================

    /**
     * 读取 wenku8 Cookie。
     *
     * 与 [PrefsManager.wenku8Cookie] 共用 SharedPreferences 文件与 key，
     * 因此 `/set_wenku_cookie` 写入的值在 LocalRepository 中也能立即读到。
     */
    private fun readWenku8Cookie(): String =
        ServiceContainer.prefs.wenku8Cookie

    /** 写入 wenku8 Cookie，供 `/set_wenku_cookie` 命令使用。 */
    private fun writeWenku8Cookie(cookie: String) {
        ServiceContainer.prefs.wenku8Cookie = cookie
    }

    /**
     * 读取 wenku8 自定义 User-Agent。
     *
     * CloudFlare 的 cf_clearance 绑定获取时的 IP + UA，
     * 允许用户通过 `/set_wenku_cookie <Cookie> || <UA>` 一并设置。
     */
    private fun readWenku8UserAgent(): String =
        ServiceContainer.prefs.wenku8UserAgent

    /** 写入 wenku8 自定义 User-Agent。 */
    private fun writeWenku8UserAgent(ua: String) {
        ServiceContainer.prefs.wenku8UserAgent = ua
    }

    /**
     * `/findbook <书名>` / `/fa <作者>`：搜索 wenku8 + 番茄 API，生成卡片网格 HTML。
     *
     * 对齐原仓库 `handle_find_book` / `handle_find_author`：
     * 1. wenku8 网页搜索（按书名或作者）
     * 2. 番茄 API 搜索（仅按书名时调用）
     * 3. 合并去重后写入会话工作区 `novel/search-*.html`
     * 4. 把结果存入 [localNovelSearchStates] 供 `/select`、`/info` 引用
     */
    private suspend fun localNovelSearchText(
        sessionId: String,
        rawArgs: String,
        progressReporter: LocalCommandProgressReporter?,
        byAuthor: Boolean
    ): String {
        val searchTerm = rawArgs.trim()
        if (searchTerm.isBlank()) {
            val hint = if (byAuthor) "请输入要搜索的作者喵~" else "请输入要搜索的书名喵~"
            progressReporter?.update(
                content = "轻小说搜索参数为空",
                progress = 0,
                steps = listOf(ThinkingStep(type = "done", name = "参数错误", status = "error", detail = hint)),
                isComplete = true,
                force = true
            )
            return hint
        }
        val cookie = readWenku8Cookie()
        val userAgent = readWenku8UserAgent()
        val currentProgress = AtomicInteger(0)

        suspend fun report(
            content: String,
            progress: Int,
            steps: List<ThinkingStep>,
            isComplete: Boolean = false,
            force: Boolean = false
        ) {
            currentProgress.set(progress.coerceIn(0, 100))
            progressReporter?.update(content, progress, steps, isComplete, force)
        }

        val searchType = if (byAuthor) "作者" else "书名"
        report(
            content = "搜索轻小说（$searchType：$searchTerm）",
            progress = 5,
            steps = listOf(ThinkingStep(type = "knowledge", name = "搜索 wenku8", status = "running", detail = searchTerm)),
            force = true
        )

        return try {
            // 1. wenku8 网页搜索
            val webMatches = withContext(Dispatchers.IO) {
                localNovelClient.searchBooks(
                    searchTerm = searchTerm,
                    searchType = if (byAuthor) "author" else "articlename",
                    cookie = cookie,
                    userAgent = userAgent
                )
            }
            report(
                content = "wenku8 搜索完成",
                progress = 50,
                steps = listOf(ThinkingStep(type = "knowledge", name = "搜索 wenku8", status = "done", detail = "${webMatches.size} 条")),
                force = true
            )

            // 2. 番茄 API 搜索（仅按书名时调用，按作者时 API 无对应能力）
            val apiMatches = if (!byAuthor) {
                report(
                    content = "搜索番茄小说 API",
                    progress = 65,
                    steps = listOf(
                        ThinkingStep(type = "knowledge", name = "搜索 wenku8", status = "done", detail = "${webMatches.size} 条"),
                        ThinkingStep(type = "knowledge", name = "搜索番茄 API", status = "running")
                    ),
                    force = true
                )
                withContext(Dispatchers.IO) { localNovelClient.findFromApi(searchTerm) }
            } else {
                emptyList()
            }
            report(
                content = "生成搜索结果",
                progress = 85,
                steps = listOf(
                    ThinkingStep(type = "knowledge", name = "搜索 wenku8", status = "done", detail = "${webMatches.size} 条"),
                    ThinkingStep(type = "knowledge", name = "搜索番茄 API", status = "done", detail = "${apiMatches.size} 条"),
                    ThinkingStep(type = "file", name = "生成 HTML", status = "running")
                ),
                force = true
            )

            if (webMatches.isEmpty() && apiMatches.isEmpty()) {
                val msg = "没有找到包含 '$searchTerm' 的轻小说喵~"
                report(
                    content = "搜索无结果",
                    progress = 100,
                    steps = listOf(ThinkingStep(type = "done", name = "无结果", status = "error", detail = msg)),
                    isComplete = true,
                    force = true
                )
                return msg
            }

            // 3. 去重（以标题为唯一键）
            val seenTitles = mutableSetOf<String>()
            val dedupWeb = webMatches.filter { seenTitles.add(it.title) }
            val dedupApi = apiMatches.filter { seenTitles.add(it.title) }

            // 4. 保存会话级搜索状态
            localNovelSearchStates[sessionId] = LocalNovelSearchState(dedupWeb, dedupApi)

            // 5. 生成 HTML 网格并写入工作区
            val title = if (byAuthor) {
                "$searchTerm · 作者搜索"
            } else {
                "$searchTerm · 轻小说搜索"
            }
            val html = buildLocalNovelGridHtml(title, dedupWeb)
            val root = localWorkspaceRoot(sessionId) ?: error("无法打开当前会话工作区。")
            val novelDir = File(root, "novel")
            if (!novelDir.exists() && !novelDir.mkdirs()) {
                error("无法创建轻小说目录。")
            }
            val timestamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
            val safeName = searchTerm.replace(Regex("[^\\w\\u4e00-\\u9fa5-]"), "_").take(20)
            val fileName = "search-${safeName}-$timestamp.html"
            withContext(Dispatchers.IO) {
                File(novelDir, fileName).writeText(html, Charsets.UTF_8)
            }

            val totalCount = dedupWeb.size + dedupApi.size
            report(
                content = "搜索完成",
                progress = 100,
                steps = listOf(
                    ThinkingStep(type = "knowledge", name = "搜索 wenku8", status = "done", detail = "${dedupWeb.size} 条"),
                    ThinkingStep(type = "knowledge", name = "搜索番茄 API", status = "done", detail = "${dedupApi.size} 条"),
                    ThinkingStep(type = "file", name = "HTML 已生成", status = "done", detail = "novel/$fileName")
                ),
                isComplete = true,
                force = true
            )
            "找到 $totalCount 本轻小说喵~ 点击卡片查看详情或使用 `/info 编号` 获取信息喵~" +
                "\n\n[File: novel/$fileName]"
        } catch (error: CancellationException) {
            withContext(NonCancellable) {
                progressReporter?.update(
                    content = "轻小说搜索已取消",
                    progress = currentProgress.get(),
                    steps = listOf(ThinkingStep(type = "done", name = "任务已取消", status = "error")),
                    isComplete = true,
                    force = true
                )
            }
            throw error
        } catch (error: Exception) {
            val message = error.message ?: "搜索轻小说失败，请稍后重试。"
            progressReporter?.update(
                content = "轻小说搜索失败",
                progress = currentProgress.get(),
                steps = listOf(ThinkingStep(type = "done", name = "任务失败", status = "error", detail = message)),
                isComplete = true,
                force = true
            )
            message
        }
    }

    /**
     * `/hotnovel <day|month> [数量]`：获取今日/本月热门榜单。
     *
     * 对齐原仓库 `handle_hotnovel`。
     */
    private suspend fun localNovelHotText(
        sessionId: String,
        rawArgs: String,
        progressReporter: LocalCommandProgressReporter?
    ): String {
        val period = try {
            val parts = rawArgs.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            parseLocalNovelRankingPeriod(parts.firstOrNull() ?: "")
        } catch (error: Exception) {
            val message = error.message ?: "格式：`/hotnovel <day|month> [数量]`"
            progressReporter?.update(
                content = "热门榜单参数错误",
                progress = 0,
                steps = listOf(ThinkingStep(type = "done", name = "参数校验失败", status = "error", detail = message)),
                isComplete = true,
                force = true
            )
            return message
        }
        val limit = parseLocalNovelHotLimit(rawArgs)
        val cookie = readWenku8Cookie()
        val userAgent = readWenku8UserAgent()
        val currentProgress = AtomicInteger(0)

        suspend fun report(
            content: String,
            progress: Int,
            steps: List<ThinkingStep>,
            isComplete: Boolean = false,
            force: Boolean = false
        ) {
            currentProgress.set(progress.coerceIn(0, 100))
            progressReporter?.update(content, progress, steps, isComplete, force)
        }

        report(
            content = "获取 ${period.displayName}",
            progress = 5,
            steps = listOf(ThinkingStep(type = "knowledge", name = "获取榜单数据", status = "running", detail = period.displayName)),
            force = true
        )

        return try {
            val entries = withContext(Dispatchers.IO) {
                localNovelClient.fetchHotNovels(period, cookie, userAgent, limit)
            }
            report(
                content = "处理 ${period.displayName}",
                progress = 70,
                steps = listOf(ThinkingStep(type = "knowledge", name = "获取榜单数据", status = "done", detail = "${entries.size} 条")),
                force = true
            )
            if (entries.isEmpty()) {
                val msg = "没找到热门榜单喵，可能网页结构变了喵~"
                report(
                    content = "榜单为空",
                    progress = 100,
                    steps = listOf(ThinkingStep(type = "done", name = "无数据", status = "error", detail = msg)),
                    isComplete = true,
                    force = true
                )
                return msg
            }

            // 保存到会话级搜索状态（清空 API 部分，避免干扰 /select）
            localNovelSearchStates[sessionId] = LocalNovelSearchState(entries, emptyList())

            report(
                content = "生成榜单 HTML",
                progress = 90,
                steps = listOf(
                    ThinkingStep(type = "knowledge", name = "获取榜单数据", status = "done", detail = "${entries.size} 条"),
                    ThinkingStep(type = "file", name = "生成 HTML", status = "running")
                ),
                force = true
            )
            val html = buildLocalNovelGridHtml("${period.displayName} · 轻小说排行", entries)
            val root = localWorkspaceRoot(sessionId) ?: error("无法打开当前会话工作区。")
            val novelDir = File(root, "novel")
            if (!novelDir.exists() && !novelDir.mkdirs()) {
                error("无法创建轻小说目录。")
            }
            val periodName = period.name.lowercase(Locale.ROOT)
            val timestamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
            val fileName = "hot-$periodName-$timestamp.html"
            withContext(Dispatchers.IO) {
                File(novelDir, fileName).writeText(html, Charsets.UTF_8)
            }
            report(
                content = "${period.displayName}已生成",
                progress = 100,
                steps = listOf(
                    ThinkingStep(type = "knowledge", name = "获取榜单数据", status = "done", detail = "${entries.size} 条"),
                    ThinkingStep(type = "file", name = "HTML 已生成", status = "done", detail = "novel/$fileName")
                ),
                isComplete = true,
                force = true
            )
            "✨ ${period.displayName}前 ${entries.size} 名喵~ 点击卡片查看详情或使用 `/info 编号` 获取信息喵~" +
                "\n\n[File: novel/$fileName]"
        } catch (error: CancellationException) {
            withContext(NonCancellable) {
                progressReporter?.update(
                    content = "${period.displayName}获取已取消",
                    progress = currentProgress.get(),
                    steps = listOf(ThinkingStep(type = "done", name = "任务已取消", status = "error")),
                    isComplete = true,
                    force = true
                )
            }
            throw error
        } catch (error: Exception) {
            val message = error.message ?: "获取 ${period.displayName}失败，请稍后重试。"
            progressReporter?.update(
                content = "${period.displayName}获取失败",
                progress = currentProgress.get(),
                steps = listOf(ThinkingStep(type = "done", name = "任务失败", status = "error", detail = message)),
                isComplete = true,
                force = true
            )
            message
        }
    }

    /**
     * `/random_novel`：从今日热门榜单随机取一本，生成详情 HTML。
     *
     * 对齐原仓库 `handle_random_novel`。
     */
    private suspend fun localNovelRandomText(
        sessionId: String,
        progressReporter: LocalCommandProgressReporter?
    ): String {
        val cookie = readWenku8Cookie()
        val userAgent = readWenku8UserAgent()
        val currentProgress = AtomicInteger(0)

        suspend fun report(
            content: String,
            progress: Int,
            steps: List<ThinkingStep>,
            isComplete: Boolean = false,
            force: Boolean = false
        ) {
            currentProgress.set(progress.coerceIn(0, 100))
            progressReporter?.update(content, progress, steps, isComplete, force)
        }

        report(
            content = "随机推荐轻小说",
            progress = 5,
            steps = listOf(ThinkingStep(type = "knowledge", name = "获取热门榜单", status = "running")),
            force = true
        )

        return try {
            val book = withContext(Dispatchers.IO) {
                localNovelClient.fetchRandomFromHot(cookie, userAgent)
            }
            if (book == null) {
                val msg = "获取随机小说失败喵~请稍后再试~"
                report(
                    content = "随机推荐失败",
                    progress = 100,
                    steps = listOf(ThinkingStep(type = "done", name = "无数据", status = "error", detail = msg)),
                    isComplete = true,
                    force = true
                )
                return msg
            }
            report(
                content = "获取《${book.title}》详情",
                progress = 60,
                steps = listOf(
                    ThinkingStep(type = "knowledge", name = "获取热门榜单", status = "done", detail = book.title),
                    ThinkingStep(type = "knowledge", name = "获取书籍详情", status = "running")
                ),
                force = true
            )
            // 尝试获取更详细的页面信息
            val detail = withContext(Dispatchers.IO) {
                localNovelClient.fetchBookDetail(book.id, cookie, userAgent) ?: book
            }
            report(
                content = "生成《${detail.title}》详情",
                progress = 90,
                steps = listOf(
                    ThinkingStep(type = "knowledge", name = "获取热门榜单", status = "done", detail = book.title),
                    ThinkingStep(type = "knowledge", name = "获取书籍详情", status = "done"),
                    ThinkingStep(type = "file", name = "生成 HTML", status = "running")
                ),
                force = true
            )
            val html = buildLocalNovelDetailHtml(detail)
            val root = localWorkspaceRoot(sessionId) ?: error("无法打开当前会话工作区。")
            val novelDir = File(root, "novel")
            if (!novelDir.exists() && !novelDir.mkdirs()) {
                error("无法创建轻小说目录。")
            }
            val timestamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
            val safeName = detail.title.replace(Regex("[^\\w\\u4e00-\\u9fa5-]"), "_").take(20)
            val fileName = "random-$safeName-$timestamp.html"
            withContext(Dispatchers.IO) {
                File(novelDir, fileName).writeText(html, Charsets.UTF_8)
            }
            report(
                content = "随机推荐完成",
                progress = 100,
                steps = listOf(
                    ThinkingStep(type = "knowledge", name = "获取热门榜单", status = "done", detail = book.title),
                    ThinkingStep(type = "knowledge", name = "获取书籍详情", status = "done"),
                    ThinkingStep(type = "file", name = "HTML 已生成", status = "done", detail = "novel/$fileName")
                ),
                isComplete = true,
                force = true
            )
            "抽选到了《${detail.title}》喵~\n作者：${detail.author}\n字数：${detail.wordCount}\n状态：${detail.isSerialize}\n简介：${detail.introduction}" +
                "\n\n[File: novel/$fileName]"
        } catch (error: CancellationException) {
            withContext(NonCancellable) {
                progressReporter?.update(
                    content = "随机推荐已取消",
                    progress = currentProgress.get(),
                    steps = listOf(ThinkingStep(type = "done", name = "任务已取消", status = "error")),
                    isComplete = true,
                    force = true
                )
            }
            throw error
        } catch (error: Exception) {
            val message = error.message ?: "获取随机小说失败，请稍后重试。"
            progressReporter?.update(
                content = "随机推荐失败",
                progress = currentProgress.get(),
                steps = listOf(ThinkingStep(type = "done", name = "任务失败", status = "error", detail = message)),
                isComplete = true,
                force = true
            )
            message
        }
    }

    /**
     * `/info <编号>`：获取上次搜索结果中指定编号的书籍详情。
     *
     * 对齐原仓库 `handle_info`：
     * - wenku8 结果：抓取详情页 HTML
     * - API 结果：调用番茄 API 获取详情
     */
    private suspend fun localNovelInfoText(
        sessionId: String,
        rawArgs: String,
        progressReporter: LocalCommandProgressReporter?
    ): String {
        val state = localNovelSearchStates[sessionId]
        if (state == null || state.totalSize == 0) {
            val msg = "没有找到主人的搜索记录喵~请先使用 `/findbook` 搜索喵~"
            progressReporter?.update(
                content = "无搜索记录",
                progress = 100,
                steps = listOf(ThinkingStep(type = "done", name = "无搜索记录", status = "error", detail = msg)),
                isComplete = true,
                force = true
            )
            return msg
        }
        val selection = parseLocalNovelSelection(rawArgs)
        if (selection == null) {
            val msg = "请输入有效的编号喵~"
            progressReporter?.update(
                content = "编号无效",
                progress = 100,
                steps = listOf(ThinkingStep(type = "done", name = "编号无效", status = "error", detail = msg)),
                isComplete = true,
                force = true
            )
            return msg
        }
        val index = selection - 1
        if (index < 0 || index >= state.totalSize) {
            val msg = "编号无效喵~请选择列表中的编号喵~"
            progressReporter?.update(
                content = "编号越界",
                progress = 100,
                steps = listOf(ThinkingStep(type = "done", name = "编号越界", status = "error", detail = msg)),
                isComplete = true,
                force = true
            )
            return msg
        }

        val currentProgress = AtomicInteger(0)
        suspend fun report(
            content: String,
            progress: Int,
            steps: List<ThinkingStep>,
            isComplete: Boolean = false,
            force: Boolean = false
        ) {
            currentProgress.set(progress.coerceIn(0, 100))
            progressReporter?.update(content, progress, steps, isComplete, force)
        }

        report(
            content = "获取书籍详情",
            progress = 10,
            steps = listOf(ThinkingStep(type = "knowledge", name = "获取详情", status = "running", detail = "编号 $selection")),
            force = true
        )

        return try {
            val cookie = readWenku8Cookie()
            val userAgent = readWenku8UserAgent()
            val isWebMatch = index < state.webMatches.size
            val book: LocalNovelBook = if (isWebMatch) {
                val webBook = state.webMatches[index]
                // 尝试从详情页获取更完整的信息，失败则回退到搜索结果
                withContext(Dispatchers.IO) {
                    localNovelClient.fetchBookDetail(webBook.id, cookie, userAgent) ?: webBook
                }
            } else {
                val apiIndex = index - state.webMatches.size
                val apiBook = state.apiMatches[apiIndex]
                withContext(Dispatchers.IO) {
                    localNovelClient.fetchApiBookInfo(apiBook.bookId) ?: LocalNovelBook(
                        id = apiBook.bookId,
                        title = apiBook.title,
                        author = "未知",
                        pageUrl = "https://fanqienovel.com/page/${apiBook.bookId}",
                        apiBookId = apiBook.bookId
                    )
                }
            }
            report(
                content = "生成《${book.title}》详情",
                progress = 85,
                steps = listOf(
                    ThinkingStep(type = "knowledge", name = "获取详情", status = "done", detail = book.title),
                    ThinkingStep(type = "file", name = "生成 HTML", status = "running")
                ),
                force = true
            )
            val html = buildLocalNovelDetailHtml(book)
            val root = localWorkspaceRoot(sessionId) ?: error("无法打开当前会话工作区。")
            val novelDir = File(root, "novel")
            if (!novelDir.exists() && !novelDir.mkdirs()) {
                error("无法创建轻小说目录。")
            }
            val timestamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
            val safeName = book.title.replace(Regex("[^\\w\\u4e00-\\u9fa5-]"), "_").take(20)
            val fileName = "info-$safeName-$timestamp.html"
            withContext(Dispatchers.IO) {
                File(novelDir, fileName).writeText(html, Charsets.UTF_8)
            }
            report(
                content = "《${book.title}》详情已生成",
                progress = 100,
                steps = listOf(
                    ThinkingStep(type = "knowledge", name = "获取详情", status = "done", detail = book.title),
                    ThinkingStep(type = "file", name = "HTML 已生成", status = "done", detail = "novel/$fileName")
                ),
                isComplete = true,
                force = true
            )
            "《${book.title}》的信息如下喵~\n作者：${book.author}\n分类：${book.category}\n字数：${book.wordCount}\n状态：${book.isSerialize}\n更新日期：${book.lastDate}\n简介：${book.introduction}" +
                "\n\n[File: novel/$fileName]"
        } catch (error: CancellationException) {
            withContext(NonCancellable) {
                progressReporter?.update(
                    content = "获取详情已取消",
                    progress = currentProgress.get(),
                    steps = listOf(ThinkingStep(type = "done", name = "任务已取消", status = "error")),
                    isComplete = true,
                    force = true
                )
            }
            throw error
        } catch (error: Exception) {
            val message = error.message ?: "获取书籍详情失败，请稍后重试。"
            progressReporter?.update(
                content = "获取详情失败",
                progress = currentProgress.get(),
                steps = listOf(ThinkingStep(type = "done", name = "任务失败", status = "error", detail = message)),
                isComplete = true,
                force = true
            )
            message
        }
    }

    /**
     * `/select <编号>`：选择上次搜索结果中的书籍。
     *
     * 对齐原仓库 `handle_select`：
     * - wenku8 结果：下载 TXT 并保存到工作区
     * - API 结果：下载 TXT 并保存到工作区
     */
    private suspend fun localNovelSelectText(
        sessionId: String,
        rawArgs: String,
        progressReporter: LocalCommandProgressReporter?
    ): String {
        val state = localNovelSearchStates[sessionId]
        if (state == null || state.totalSize == 0) {
            val msg = "没有找到主人的搜索记录喵~请先使用 `/findbook` 搜索喵~"
            progressReporter?.update(
                content = "无搜索记录",
                progress = 100,
                steps = listOf(ThinkingStep(type = "done", name = "无搜索记录", status = "error", detail = msg)),
                isComplete = true,
                force = true
            )
            return msg
        }
        val selection = parseLocalNovelSelection(rawArgs)
        if (selection == null) {
            val msg = "请输入有效的编号喵~"
            progressReporter?.update(
                content = "编号无效",
                progress = 100,
                steps = listOf(ThinkingStep(type = "done", name = "编号无效", status = "error", detail = msg)),
                isComplete = true,
                force = true
            )
            return msg
        }
        val index = selection - 1
        if (index < 0 || index >= state.totalSize) {
            val msg = "编号无效喵~请选择列表中的编号喵~"
            progressReporter?.update(
                content = "编号越界",
                progress = 100,
                steps = listOf(ThinkingStep(type = "done", name = "编号越界", status = "error", detail = msg)),
                isComplete = true,
                force = true
            )
            return msg
        }

        val isWebMatch = index < state.webMatches.size
        val currentProgress = AtomicInteger(0)
        suspend fun report(
            content: String,
            progress: Int,
            steps: List<ThinkingStep>,
            isComplete: Boolean = false,
            force: Boolean = false
        ) {
            currentProgress.set(progress.coerceIn(0, 100))
            progressReporter?.update(content, progress, steps, isComplete, force)
        }

        return try {
            if (isWebMatch) {
                // wenku8 结果：下载 GBK TXT，转换为 UTF-8 后保存到工作区
                val book = state.webMatches[index]
                report(
                    content = "下载《${book.title}》",
                    progress = 20,
                    steps = listOf(ThinkingStep(type = "file", name = "下载 TXT", status = "running", detail = book.title)),
                    force = true
                )
                val bytes = withContext(Dispatchers.IO) {
                    localNovelClient.downloadWenku8Txt(book.id, readWenku8Cookie(), readWenku8UserAgent())
                }
                val root = localWorkspaceRoot(sessionId) ?: error("无法打开当前会话工作区。")
                val novelDir = File(root, "novel")
                if (!novelDir.exists() && !novelDir.mkdirs()) {
                    error("无法创建轻小说目录。")
                }
                val safeName = book.title
                    .replace(Regex("[^\\w\\u4e00-\\u9fa5-]"), "_")
                    .trim('_')
                    .take(40)
                    .ifBlank { "wenku8-${book.id}" }
                val fileName = "$safeName.txt"
                withContext(Dispatchers.IO) {
                    val content = String(bytes, charset("GBK"))
                    File(novelDir, fileName).writeText(content, Charsets.UTF_8)
                }
                report(
                    content = "《${book.title}》下载完成",
                    progress = 100,
                    steps = listOf(
                        ThinkingStep(
                            type = "file",
                            name = "TXT 已保存",
                            status = "done",
                            detail = "novel/$fileName"
                        )
                    ),
                    isComplete = true,
                    force = true
                )
                "已下载《${book.title}》-- ${book.author}喵~\n\n[File: novel/$fileName]"
            } else {
                // API 结果：下载 TXT
                val apiIndex = index - state.webMatches.size
                val apiBook = state.apiMatches[apiIndex]
                report(
                    content = "下载《${apiBook.title}》",
                    progress = 20,
                    steps = listOf(ThinkingStep(type = "file", name = "下载 TXT", status = "running", detail = apiBook.title)),
                    force = true
                )
                val content = withContext(Dispatchers.IO) {
                    localNovelClient.downloadApiBook(apiBook.bookId)
                }
                if (content.isNullOrBlank()) {
                    val msg = "下载《${apiBook.title}》失败喵~请稍后再试~"
                    report(
                        content = "下载失败",
                        progress = 100,
                        steps = listOf(ThinkingStep(type = "done", name = "下载失败", status = "error", detail = msg)),
                        isComplete = true,
                        force = true
                    )
                    return msg
                }
                val root = localWorkspaceRoot(sessionId) ?: error("无法打开当前会话工作区。")
                val novelDir = File(root, "novel")
                if (!novelDir.exists() && !novelDir.mkdirs()) {
                    error("无法创建轻小说目录。")
                }
                val safeName = apiBook.title.replace(Regex("[^\\w\\u4e00-\\u9fa5-]"), "_").take(40)
                val fileName = "$safeName.txt"
                withContext(Dispatchers.IO) {
                    File(novelDir, fileName).writeText(content, Charsets.UTF_8)
                }
                report(
                    content = "《${apiBook.title}》下载完成",
                    progress = 100,
                    steps = listOf(ThinkingStep(type = "file", name = "TXT 已保存", status = "done", detail = "novel/$fileName")),
                    isComplete = true,
                    force = true
                )
                "已下载《${apiBook.title}》喵~\n\n[File: novel/$fileName]"
            }
        } catch (error: CancellationException) {
            withContext(NonCancellable) {
                progressReporter?.update(
                    content = "选择已取消",
                    progress = currentProgress.get(),
                    steps = listOf(ThinkingStep(type = "done", name = "任务已取消", status = "error")),
                    isComplete = true,
                    force = true
                )
            }
            throw error
        } catch (error: Exception) {
            val message = error.message ?: "选择轻小说失败，请稍后重试。"
            progressReporter?.update(
                content = "选择失败",
                progress = currentProgress.get(),
                steps = listOf(ThinkingStep(type = "done", name = "任务失败", status = "error", detail = message)),
                isComplete = true,
                force = true
            )
            message
        }
    }

    /**
     * `/novel_res <res值>`：根据 wenku8 书 ID 下载 TXT。
     *
     * 对齐原仓库 `handle_novel_by_res`：直接走 wenku8 下载接口。
     */
    private suspend fun localNovelResText(
        sessionId: String,
        rawArgs: String,
        progressReporter: LocalCommandProgressReporter?
    ): String {
        val resValue = parseLocalNovelRes(rawArgs)
        if (resValue.isNullOrBlank()) {
            val msg = "请输入要下载的 res 编号喵~例如：`/novel_res 1121`"
            progressReporter?.update(
                content = "参数为空",
                progress = 100,
                steps = listOf(ThinkingStep(type = "done", name = "参数错误", status = "error", detail = msg)),
                isComplete = true,
                force = true
            )
            return msg
        }
        val cookie = readWenku8Cookie()
        val userAgent = readWenku8UserAgent()
        val currentProgress = AtomicInteger(0)
        suspend fun report(
            content: String,
            progress: Int,
            steps: List<ThinkingStep>,
            isComplete: Boolean = false,
            force: Boolean = false
        ) {
            currentProgress.set(progress.coerceIn(0, 100))
            progressReporter?.update(content, progress, steps, isComplete, force)
        }

        report(
            content = "下载 res=$resValue",
            progress = 10,
            steps = listOf(ThinkingStep(type = "file", name = "下载 TXT", status = "running", detail = "bookId=$resValue")),
            force = true
        )

        return try {
            val bytes = withContext(Dispatchers.IO) {
                localNovelClient.downloadWenku8Txt(resValue, cookie, userAgent)
            }
            report(
                content = "保存 TXT 文件",
                progress = 85,
                steps = listOf(
                    ThinkingStep(type = "file", name = "下载 TXT", status = "done", detail = "${formatLocalFileSize(bytes.size.toLong())}"),
                    ThinkingStep(type = "file", name = "保存文件", status = "running")
                ),
                force = true
            )
            val root = localWorkspaceRoot(sessionId) ?: error("无法打开当前会话工作区。")
            val novelDir = File(root, "novel")
            if (!novelDir.exists() && !novelDir.mkdirs()) {
                error("无法创建轻小说目录。")
            }
            val timestamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
            val fileName = "wenku8-$resValue-$timestamp.txt"
            withContext(Dispatchers.IO) {
                File(novelDir, fileName).writeBytes(bytes)
            }
            report(
                content = "下载完成",
                progress = 100,
                steps = listOf(
                    ThinkingStep(type = "file", name = "下载 TXT", status = "done", detail = "${formatLocalFileSize(bytes.size.toLong())}"),
                    ThinkingStep(type = "file", name = "TXT 已保存", status = "done", detail = "novel/$fileName")
                ),
                isComplete = true,
                force = true
            )
            "已下载 res=$resValue 的轻小说喵~\n大小：${formatLocalFileSize(bytes.size.toLong())}" +
                "\n\n[File: novel/$fileName]"
        } catch (error: CancellationException) {
            withContext(NonCancellable) {
                progressReporter?.update(
                    content = "下载已取消",
                    progress = currentProgress.get(),
                    steps = listOf(ThinkingStep(type = "done", name = "任务已取消", status = "error")),
                    isComplete = true,
                    force = true
                )
            }
            throw error
        } catch (error: Exception) {
            val message = error.message ?: "下载 res=$resValue 失败，请稍后重试。"
            progressReporter?.update(
                content = "下载失败",
                progress = currentProgress.get(),
                steps = listOf(ThinkingStep(type = "done", name = "任务失败", status = "error", detail = message)),
                isComplete = true,
                force = true
            )
            message
        }
    }

    /**
     * `/set_wenku_cookie <Cookie>` 或 `/set_wenku_cookie <Cookie> || <User-Agent>`：更新 wenku8 Cookie。
     *
     * 对齐原仓库 `handle_set_wenku_cookie`，但不做管理员校验（本地模式无多用户概念）。
     *
     * 支持用 `||` 分隔 Cookie 和 User-Agent：
     * - `/set_wenku_cookie PHPSESSID=xxx; cf_clearance=yyy`
     * - `/set_wenku_cookie PHPSESSID=xxx; cf_clearance=yyy || Mozilla/5.0 ... Chrome/125.0.0.0`
     *
     * CloudFlare 的 cf_clearance 绑定获取时的 IP + UA，建议通过 `/wenku8_login`
     * 打开内置浏览器登录，自动保证 IP + UA + Cookie 三者一致，避免 403。
     */
    private fun localNovelSetCookieText(rawArgs: String): String {
        val trimmed = rawArgs.trim()
        if (trimmed.isEmpty()) {
            return "📖 wenku8 Cookie 设置喵~\n\n" +
                "推荐方式：在聊天框输入 /wenku8_login\n" +
                "（内置浏览器登录，自动保存 Cookie + UA，避免 403）\n\n" +
                "手动方式（高级）：\n" +
                "/set_wenku_cookie <Cookie>\n" +
                "/set_wenku_cookie <Cookie> || <User-Agent>\n\n" +
                "提示：CloudFlare 的 cf_clearance 绑定 IP + UA，\n" +
                "手动设置时请确保与获取 Cookie 时的环境一致"
        }
        // 按 `||` 分隔 Cookie 和 User-Agent
        val parts = trimmed.split("||", limit = 2)
        val cookie = parts[0].trim()
        val userAgent = parts.getOrNull(1)?.trim().orEmpty()
        if (cookie.isEmpty()) return "请输入有效的 Cookie 喵~"
        writeWenku8Cookie(cookie)
        writeWenku8UserAgent(userAgent)
        return if (userAgent.isNotEmpty()) {
            "✅ Cookie + User-Agent 更新成功喵！\nUA: ${userAgent.take(80)}...\n现在可以尝试使用 `/hotnovel` 喵~"
        } else {
            "✅ Cookie 更新成功喵！现在可以尝试使用 `/hotnovel` 喵~\n" +
                "提示：如遇 403，建议输入 /wenku8_login 打开内置登录\n" +
                "（内置浏览器自动保存 Cookie + UA，避免 IP/UA 不匹配）"
        }
    }

    private fun localFortuneText(sessionId: String): String {
        val today = java.time.LocalDate.now()
        val seed = sessionId.hashCode().toLong() * 31L + today.toEpochDay()
        val score = java.util.Random(seed).nextInt(101)
        val label = when (score) {
            in 90..100 -> "大吉"
            in 75..89 -> "吉"
            in 55..74 -> "小吉"
            in 35..54 -> "平"
            in 15..34 -> "小凶"
            else -> "凶"
        }
        return "🔮 **${today} 今日运势：$label**\n\n幸运指数：**$score / 100**"
    }

    private fun formatLocalFileSize(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 ->
            String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0)
        bytes < 1024L * 1024L * 1024L ->
            String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
        else ->
            String.format(Locale.ROOT, "%.1f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    }

    // ==================== 独立 Token 用量存储（与会话生命周期解耦）====================

    /**
     * Token 用量存储：SharedPreferences 文件名带 db 名后缀，
     * 切换 db 后自动隔离到对应 profile 的用量记录。
     */
    private val tokenUsagePrefs by lazy {
        val context = appContext ?: return@lazy null
        val prefsName = "token_usage_${db.dbName}"
        // 必须在第一次 getSharedPreferences 之前判断体积：历史版本允许在这里塞约 6MB 的
        // JSON，系统解析 XML 时会再申请一份等长缓冲，低内存机型直接死在 loadFromDisk；
        // 一旦开始解析就再没有机会清理。删掉后记录会从 Room 消息重新回补。
        val discarded = com.nekobot.app.data.local.ai.discardOversizedTokenUsagePrefs(
            sharedPrefsDir = java.io.File(context.applicationInfo.dataDir, "shared_prefs"),
            prefsName = prefsName
        )
        if (discarded) {
            LocalLogger.w(TAG, R.string.log_repo_token_usage_discarded, prefsName)
        }
        context.getSharedPreferences(prefsName, android.content.Context.MODE_PRIVATE)
    }

    /**
     * 读取原始记录串。
     *
     * SharedPreferences 首次访问会把整份 XML 解析进内存，解析阶段的 OOM 会被系统
     * 包装成 `IllegalStateException` 抛出，且后续每次访问都会重复抛出。
     * 这里兜底成 null，让统计降级为空，而不是把整个进程带走。
     */
    private fun readTokenUsageRaw(): String? = runCatching {
        tokenUsagePrefs?.getString("records", "[]") ?: "[]"
    }.getOrElse { error ->
        tokenUsageStorageBroken = true
        LocalLogger.w(TAG, R.string.log_repo_token_usage_discarded, error.message.orEmpty())
        null
    }

    /**
     * 追加一条 token 用量记录到 SharedPreferences JSON 数组。
     * @param model 用户配置的模型名称（LocalAiModelEntity.name），用于 Token 记录展示
     * @param actualModel 实际请求的模型标识（LocalAiModelEntity.model，如 gpt-4o），
     *                    用于排行榜按模型聚合（相同模型名、不同提供商可合并）。为空时回退到 [model]。
     * @param source 用量来源：chat（主对话）/ state（状态评估）/ memory（记忆抽取）/ plot（剧情）
     * @param purpose 用途标签（与 TokenStatsManager 常量对齐）：chat/utility/memory/plot 等
     * @param durationMs 完成耗时（毫秒），主对话路径从 AIPipeline 透传
     * @param ttftMs 首字延迟（毫秒），主对话路径从 AIPipeline 透传
     */
    internal fun recordCompanionEmbeddingUsage(owner: NekobotDatabase, sessionId: String,
        model: LocalAiModelEntity, inputTokens: Int, durationMs: Double, estimated: Boolean) {
        if (owner !== db) return // A late result must never enter another profile's statistics.
        appendTokenUsageRecord(sessionId, model.name, model.model, inputTokens, 0, nowIsoStatic(),
            source = "companion_embedding", purpose = com.nekobot.app.data.local.ai.TokenStatsManager.PURPOSE_EMBEDDING,
            durationMs = durationMs, estimated = estimated, provider = model.provider, inputPricePerMillion = model.inputPrice,
            outputPricePerMillion = 0.0)
    }

    private fun appendTokenUsageRecord(
        sessionId: String, model: String, actualModel: String = "",
        inputTokens: Int, outputTokens: Int, timestamp: String,
        source: String = "chat",
        purpose: String = com.nekobot.app.data.local.ai.TokenStatsManager.PURPOSE_CHAT,
        estimated: Boolean = false,
        messageId: String? = null,
        durationMs: Double? = null,
        ttftMs: Double? = null,
        provider: String? = null,
        inputPricePerMillion: Double? = null,
        outputPricePerMillion: Double? = null,
        cachedInputTokens: Int = 0,
        cacheWriteTokens: Int = 0,
        cacheReadPricePerMillion: Double? = null,
        cacheWritePricePerMillion: Double? = null
    ) {
        if (tokenUsagePrefs == null) return
        if (tokenUsageStorageBroken) return
        // 临时会话不产生用量记录，避免在统计与排行榜里留下痕迹。
        if (TemporarySession.isTemporary(sessionId)) return
        val cachedInput = cachedInputTokens.coerceIn(0, inputTokens.coerceAtLeast(0))
        val cacheWrite = cacheWriteTokens.coerceIn(0, inputTokens.coerceAtLeast(0) - cachedInput)
        val record = JsonObject().apply {
            addProperty("id", UUID.randomUUID().toString())
            // 子代理等非消息链路的记录没有关联消息，空值不写入，
            // 避免留下空 message_id 干扰按消息回补的匹配逻辑。
            messageId?.takeIf { it.isNotBlank() }?.let { addProperty("message_id", it) }
            addProperty("session_id", sessionId)
            addProperty("model", model)
            // 实际模型标识，用于排行榜按模型聚合（相同模型名、不同提供商可合并）
            if (actualModel.isNotBlank()) addProperty("actual_model", actualModel)
            addProperty("input_tokens", inputTokens)
            addProperty("output_tokens", outputTokens)
            addProperty("total_tokens", inputTokens + outputTokens)
            // 缓存命中/写入 token：命中率与缓存价计费的原始依据
            if (cachedInput > 0) addProperty("cached_input_tokens", cachedInput)
            if (cacheWrite > 0) addProperty("cache_write_tokens", cacheWrite)
            addProperty("timestamp", timestamp)
            addProperty("source", source)
            addProperty("purpose", purpose)
            addProperty("estimated", estimated)
            val prices = ModelPricingCatalog.resolveModelPrices(
                modelName = actualModel.ifBlank { model },
                provider = provider,
                inputPrice = inputPricePerMillion,
                outputPrice = outputPricePerMillion,
                cacheReadPrice = cacheReadPricePerMillion,
                cacheWritePrice = cacheWritePricePerMillion
            )
            if (
                prices.inputPerMillion != null || prices.outputPerMillion != null ||
                prices.cacheReadPerMillion != null || prices.cacheWritePerMillion != null
            ) {
                addProperty(
                    "estimated_cost_usd",
                    ModelPricingCatalog.estimateCostUsd(
                        inputTokens = inputTokens.toLong(),
                        outputTokens = outputTokens.toLong(),
                        cachedInputTokens = cachedInput.toLong(),
                        cacheWriteTokens = cacheWrite.toLong(),
                        prices = prices
                    )
                )
            }
            provider?.takeIf { it.isNotBlank() }?.let { addProperty("provider", it) }
            // 完成耗时（毫秒），主对话路径来自 AIPipeline
            durationMs?.let { addProperty("duration_ms", it) }
            // 首字延迟（毫秒），主对话路径来自 AIPipeline
            ttftMs?.let { addProperty("ttft_ms", it) }
            // 提取日期部分（yyyy-MM-dd）用于按日聚合
            addProperty("date", timestamp.substringBefore("T").substringBefore(" ").ifBlank { timestamp })
        }
        enqueueTokenUsageRecord(record)
    }

    /**
     * 把一条用量记录放进待写队列。
     *
     * 达到批量阈值立即落盘，否则防抖 250ms 合并写入——一轮 Agent 任务的上百次模型调用
     * 因此只会触发少数几次"读整份数组 + 全量 commit"。
     */
    private fun enqueueTokenUsageRecord(record: JsonObject) {
        val flushNow = synchronized(tokenUsageLock) {
            tokenUsagePending.add(record)
            tokenUsagePending.size >= com.nekobot.app.data.local.ai.TOKEN_USAGE_PENDING_FLUSH_THRESHOLD
        }
        if (flushNow) {
            runCatching { tokenUsageFlushExecutor.execute(::flushTokenUsageRecords) }
        } else {
            scheduleTokenUsageFlush()
        }
    }

    private fun scheduleTokenUsageFlush() {
        if (!tokenUsageFlushScheduled.compareAndSet(false, true)) return
        val scheduled = runCatching {
            tokenUsageFlushExecutor.schedule(
                {
                    tokenUsageFlushScheduled.set(false)
                    flushTokenUsageRecords()
                },
                com.nekobot.app.data.local.ai.TOKEN_USAGE_FLUSH_DELAY_MS,
                java.util.concurrent.TimeUnit.MILLISECONDS
            )
        }.isSuccess
        if (!scheduled) tokenUsageFlushScheduled.set(false)
    }

    /**
     * 立即把待写记录合并进 SharedPreferences。
     *
     * 写入失败（磁盘满、commit 失败）时把记录放回队列，下一轮再试，绝不静默丢弃。
     */
    internal fun flushTokenUsageRecords() {
        val pending = synchronized(tokenUsageLock) {
            if (tokenUsagePending.isEmpty()) return
            tokenUsagePending.toList().also { tokenUsagePending.clear() }
        }
        val prefs = tokenUsagePrefs ?: return
        synchronized(tokenUsageLock) {
            val existing = readTokenUsageRaw()
            if (existing == null) {
                // prefs 已经读不出来了：保留待写记录但不落盘，等下次进程重建文件后再试。
                synchronized(tokenUsageLock) { tokenUsagePending.addAll(0, pending) }
                return
            }
            try {
                val parsed = runCatching { JsonParser.parseString(existing).asJsonArray }
                val arr = parsed.getOrElse {
                    tokenUsageReconciled = false
                    LocalLogger.w(TAG, R.string.log_repo_token_usage_corrupt, it.message)
                    JsonArray()
                }
                pending.forEach(arr::add)
                com.nekobot.app.data.local.ai.trimTokenUsageArray(arr)
                val editor = prefs.edit().putString("records", arr.toString())
                // 损坏原文只留一小段：备份本身也写在同一个 prefs 里，
                // 整份复制等于把体积翻倍，下一轮启动照样 OOM。
                if (parsed.isFailure && existing.length <= com.nekobot.app.data.local.ai.TOKEN_USAGE_CORRUPT_BACKUP_CHARS) {
                    editor.putString("records_corrupt_backup", existing)
                }
                if (!editor.commit()) {
                    tokenUsageReconciled = false
                    LocalLogger.w(TAG, R.string.log_repo_token_usage_write_deferred)
                    synchronized(tokenUsageLock) { tokenUsagePending.addAll(0, pending) }
                    return
                }
                // 成就触发：累计 token 消耗
                runCatching {
                    reportAchievementProgress(
                        AchievementManager.Target.Metric.TOKENS,
                        com.nekobot.app.data.local.ai.tokenUsageTotalTokens(arr)
                    )
                }
            } catch (e: Exception) {
                tokenUsageReconciled = false
                synchronized(tokenUsageLock) { tokenUsagePending.addAll(0, pending) }
                LocalLogger.w(TAG, R.string.log_repo_token_usage_write_failed, e.message)
            }
        }
    }

    /** 读取所有 token 用量记录（含尚未落盘的待写记录） */
    private fun readTokenUsageRecords(): List<JsonObject> {
        if (tokenUsagePrefs == null) return emptyList()
        return synchronized(tokenUsageLock) {
            val raw = readTokenUsageRaw() ?: "[]"
            val stored = runCatching { parseTokenUsageRecords(raw) }.getOrDefault(emptyList())
            // 刚产生的记录还在待写队列里：统计与排行榜必须立刻看到它们，
            // 否则"刚花了钱却查不到"会让人以为记账失败。
            stored + tokenUsagePending.toList()
        }
    }

    /** 首次读取时以 Room 消息为事实来源，补回消息已保存但明细写入失败的记录。 */
    private suspend fun readTokenUsageRecordsReconciled(): List<JsonObject> {
        if (tokenUsageReconciled) return readTokenUsageRecords()

        val sessionCreatedAtById = sessionDao.listAll().associate { it.id to it.createdAt }
        // 只取记账需要的列：旧实现 SELECT * 会把每条回复的正文、思考卡片和工具调用
        // 记录一起拉进内存，长会话下光这一处就能吃满堆。
        val messages = messageDao.listTokenUsageMessages().asReversed().mapNotNull { message ->
            val input = message.inputTokens ?: return@mapNotNull null
            val output = message.outputTokens ?: return@mapNotNull null
            if (input <= 0 && output <= 0) return@mapNotNull null
            LocalPersistedTokenMessage(
                id = message.id,
                sessionId = message.sessionId,
                model = message.model.orEmpty(),
                inputTokens = input,
                outputTokens = output,
                timestamp = message.timestamp.ifBlank { message.createdAt },
                createdAt = message.createdAt,
                sessionCreatedAt = sessionCreatedAtById[message.sessionId].orEmpty(),
                content = message.content
            )
        }
        val prefs = tokenUsagePrefs
        if (prefs == null) {
            val array = JsonArray().apply {
                reconcileLocalTokenUsageRecords(emptyList(), messages).records.forEach(::add)
            }
            com.nekobot.app.data.local.ai.trimTokenUsageArray(array)
            return array.mapNotNull { it.takeIf(JsonElement::isJsonObject)?.asJsonObject }
        }

        return synchronized(tokenUsageLock) {
            val raw = readTokenUsageRaw() ?: "[]"
            if (tokenUsageReconciled) {
                return@synchronized runCatching { parseTokenUsageRecords(raw) }.getOrDefault(emptyList()) +
                    tokenUsagePending.toList()
            }

            val parsed = runCatching { parseTokenUsageRecords(raw) }
            val existingRecords = parsed.getOrDefault(emptyList())
            // 历史 life_sim 心跳记录来源误标为 web（界面显示「联网搜索」），读取时一次性纠正
            val legacySourceFixed =
                com.nekobot.app.data.local.ai.normalizeLegacyHeartbeatSource(existingRecords)
            val reconciliation = reconcileLocalTokenUsageRecords(
                records = existingRecords,
                messages = messages
            )
            // 写回前同样要走字符预算：旧实现按"最多 5000 条"硬切并整份落盘，
            // 长会话下能把这份 JSON 撑到好几 MB，下一轮启动在解析阶段就 OOM。
            val writeBack = JsonArray().apply { reconciliation.records.forEach(::add) }
            val trimmed = com.nekobot.app.data.local.ai.trimTokenUsageArray(writeBack)
            val normalized = writeBack.mapNotNull { it.takeIf(JsonElement::isJsonObject)?.asJsonObject }
            val needsWrite = parsed.isFailure || reconciliation.changed || legacySourceFixed || trimmed

            if (needsWrite) {
                val editor = prefs.edit().putString("records", writeBack.toString())
                if (parsed.isFailure && raw.length <= com.nekobot.app.data.local.ai.TOKEN_USAGE_CORRUPT_BACKUP_CHARS) {
                    editor.putString("records_corrupt_backup", raw)
                }
                if (!editor.commit()) {
                    tokenUsageReconciled = false
                    LocalLogger.w(TAG, R.string.log_repo_token_usage_repair_failed)
                    return@synchronized normalized + tokenUsagePending.toList()
                }
                if (reconciliation.recoveredCount > 0) {
                    LocalLogger.i(TAG, R.string.log_repo_token_usage_recovered, reconciliation.recoveredCount)
                }
            }
            tokenUsageReconciled = true
            normalized + tokenUsagePending.toList()
        }
    }

    private fun parseTokenUsageRecords(raw: String): List<JsonObject> =
        JsonParser.parseString(raw).asJsonArray
            .mapNotNull { it.takeIf(JsonElement::isJsonObject)?.asJsonObject }

    private fun JsonObject.isInheritedTokenUsage(): Boolean = runCatching {
        get("inherited")?.takeIf { it.isJsonPrimitive }?.asBoolean == true
    }.getOrDefault(false)

    /**
     * 软删除单条消息。
     *
     * 物理删除会让上下文出现「用户没说话 AI 就回答了」的断点，也会让世界书 / 记忆 /
     * 剧情等依赖消息序列的模块丢失锚点；因此这里只置 `deleted` 标记，
     * 读取侧（DAO 查询）统一过滤，不级联影响相邻消息。
     */
    suspend fun deleteMessage(sessionId: String, messageId: String, keepMemories: Boolean? = null,
        expectation: com.nekobot.app.data.local.ai.CompanionSourceExpectation? = null) = withContext(Dispatchers.IO) {
        if (messageDao.getById(messageId)?.sessionId != sessionId) return@withContext
        historyCopyMutationLock.withLock {
            invalidateHistoryCopy(sessionId)
            val session = sessionDao.getById(sessionId)
            if (session?.usesFusedCompanionMemory() == true) {
                com.nekobot.app.data.local.ai.CompanionMemoryInteractions(db).mutate(session,
                    listOf(requireNotNull(messageDao.getById(messageId))), keepMemories, expectation = expectation) { messageDao.updateDeleted(messageId, true) }
            } else messageDao.updateDeleted(messageId, true)
            invalidateCompactedSummaryAfterSourceChange(sessionId, messageId, sourceDeleted = true)
        }
        sessionDao.touch(
            sessionId,
            lastMessage = messageDao.listRecentRows(sessionId, 4)
                .map { it.message }.firstOrNull { !it.isAgentContextSummary() }
                ?.content?.take(200).orEmpty(),
            count = messageDao.countBySession(sessionId),
            updatedAt = nowIso()
        )
    }

    private fun sceneValuesForGreeting(base: RoleplayScene, extra: Map<String, String>): Map<String, String> {
        val merged = LinkedHashMap(base.values)
        extra.forEach { (k, v) -> if (k.isNotBlank() && v.isNotBlank() && k !in base.locked) merged[k] = v }
        return merged
    }

    private suspend fun applyRelationshipOverrides(
        characterId: String,
        sessionId: String,
        overrides: Map<String, Int>
    ) {
        val targetId = sessionRelationshipTargetId(sessionId)
        val now = java.time.Instant.now().toString()
        val baseRel = db.relationshipDao().get(characterId, targetId)
            ?.let { runCatching { RelationshipState.fromJson(it.dataJson) }.getOrNull() }
            ?: relationshipStateFromInitial(
                characterId,
                targetId,
                LocalProfileRepository(characterDao).getById(characterId)?.initialState.orEmpty(),
                now
            )
        LocalRelationshipRepository(db.relationshipDao()).save(
            baseRel.copy(
                characterId = characterId,
                targetId = targetId,
                affection = overrides["affection"]?.coerceIn(0, 100) ?: baseRel.affection,
                trust = overrides["trust"]?.coerceIn(0, 100) ?: baseRel.trust,
                familiarity = overrides["familiarity"]?.coerceIn(0, 100) ?: baseRel.familiarity,
                dependency = overrides["dependency"]?.coerceIn(0, 100) ?: baseRel.dependency,
                security = overrides["security"]?.coerceIn(0, 100) ?: baseRel.security,
                jealousy = overrides["jealousy"]?.coerceIn(0, 100) ?: baseRel.jealousy,
                updatedAt = now
            )
        )
    }

    /** 更新单条消息正文（编辑消息不重新生成）。 */
    suspend fun updateMessageContent(sessionId: String, messageId: String, content: String, keepMemories: Boolean? = null,
        expectation: com.nekobot.app.data.local.ai.CompanionSourceExpectation? = null) =
        withContext(Dispatchers.IO) {
            if (messageDao.getById(messageId)?.sessionId != sessionId) return@withContext
            historyCopyMutationLock.withLock {
                invalidateHistoryCopy(sessionId)
                val session = sessionDao.getById(sessionId)
                if (session?.usesFusedCompanionMemory() == true) {
                    com.nekobot.app.data.local.ai.CompanionMemoryInteractions(db).mutate(session,
                        listOf(requireNotNull(messageDao.getById(messageId))), keepMemories, editedId = messageId, expectation = expectation) {
                        // updateContent 同步清空 audio_url / audio_updated_at
                        messageDao.updateContent(messageId, content)
                    }
                } else {
                    messageDao.updateContent(messageId, content)
                }
                // 无论普通模式还是融合记忆模式，都同步当前选中候选行，避免切走再切回被旧正文覆盖。
                val entity = messageDao.getById(messageId)
                if (entity?.role == "assistant" && messageVariantDao.countByMessage(messageId) > 0) {
                    messageVariantDao.getByIndex(messageId, entity.variantIndex)?.let { variant ->
                        if (variant.content != content) {
                            messageVariantDao.upsert(variant.copy(content = content))
                        }
                    }
                }
                invalidateCompactedSummaryAfterSourceChange(sessionId, messageId, sourceDeleted = false)
            }
            sessionDao.touch(
                sessionId,
                lastMessage = messageDao.listRecentRows(sessionId, 4)
                    .map { it.message }.firstOrNull { !it.isAgentContextSummary() }
                    ?.content?.take(200).orEmpty(),
                count = messageDao.countBySession(sessionId),
                updatedAt = nowIso()
            )
        }

    /** Old summary facts are unsafe after their source text changes; keep raw lookup available. */
    private suspend fun invalidateCompactedSummaryAfterSourceChange(
        sessionId: String,
        messageId: String,
        sourceDeleted: Boolean
    ) {
        if (sessionDao.getById(sessionId)?.usesCompanionMemory() == true) return
        val summary = messageDao.latestAgentSummaryBySession(sessionId) ?: return
        val boundaryId = summary.agentContextSummaryBoundaryId() ?: return
        val changed = messageDao.cursorOf(messageId) ?: return
        val boundary = messageDao.cursorOf(boundaryId) ?: return
        if (changed.createdAt > boundary.createdAt ||
            (changed.createdAt == boundary.createdAt && changed.rowId > boundary.rowId)
        ) return
        val nextBoundaryId = if (sourceDeleted && messageId == boundaryId) {
            messageDao.listRowsBefore(sessionId, boundary.createdAt, boundary.rowId, 1)
                .firstOrNull()?.message?.id
        } else boundaryId
        if (nextBoundaryId == null) {
            messageDao.deleteById(summary.id)
            sessionDao.updateLongConversationTailUntilId(sessionId, null)
            return
        }
        messageDao.updateSummaryBoundary(
            summary.id,
            "$AGENT_CONTEXT_SUMMARY_PREFIX\n$UNINDEXED_HISTORY_NOTICE",
            "$AGENT_CONTEXT_SUMMARY_SOURCE$AGENT_CONTEXT_SUMMARY_SOURCE_SEPARATOR$nextBoundaryId"
        )
    }

    suspend fun clearMessages(sessionId: String) = withContext(Dispatchers.IO) {
        require(sessionDao.getById(sessionId)?.companionMode != true) { "单会话角色不提供清空聊天功能" }
        activeExperienceBackfills[sessionId]?.cancel()
        val lock = experienceBackfillLocks.getOrPut(sessionId) { Mutex() }
        lock.withLock {
            agentRunDao.deleteBySession(sessionId)
            messageImageDao.listBySession(sessionId).forEach { image ->
                image.filePath?.let(::deleteMessageImageFile)
            }
            historyCopyMutationLock.withLock {
                invalidateHistoryCopy(sessionId)
                db.withTransaction {
                    messageImageDao.deleteBySession(sessionId)
                    db.experienceArchiveDao().deleteBySession(sessionId)
                    db.experienceArchiveJobDao().deleteBySession(sessionId)
                    messageDao.deleteBySession(sessionId)
                    sessionDao.updateLongConversationTailUntilId(sessionId, null)
                    sessionDao.touch(sessionId, "", 0, nowIso())
                }
            }
        }
    }

    // ==================== swipes：多候选回复 ====================

    /**
     * 确保这条助手消息已有「候选基线」。
     *
     * 首次重新生成前，把消息当前正文落成候选 0；否则旧回复会随着正文被覆盖而永久丢失
     * （这正是改造前 `regenerate` 删除历史所带来的问题）。
     *
     * @return 已存在的候选数量
     */
    private suspend fun ensureVariantBaseline(entity: LocalMessageEntity): Int {
        val existing = messageVariantDao.countByMessage(entity.id)
        if (existing > 0) return existing
        // 软删除的空消息与本地命令消息不参与候选
        if (entity.content.isBlank()) return 0
        messageVariantDao.upsert(
            LocalMessageVariantEntity(
                id = UUID.randomUUID().toString(),
                messageId = entity.id,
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
        messageDao.updateVariantIndex(entity.id, 0, 1)
        return 1
    }

    /**
     * 追加一条候选并把它设为当前选中（swipes 的写入侧）。
     *
     * 消息本体（content / reasoning / token / 耗时）同步更新为这条候选，
     * 因此后续上下文组装、导出与统计都不需要感知候选表。
     *
     * @return 新的候选总数；消息不存在时返回 0
     */
    suspend fun appendMessageVariant(
        messageId: String,
        content: String,
        reasoningContent: String? = null,
        model: String? = null,
        inputTokens: Int? = null,
        outputTokens: Int? = null,
        durationMs: Double? = null
    ): Int = withContext(Dispatchers.IO) {
        val entity = messageDao.getById(messageId) ?: return@withContext 0
        if (content.isBlank()) return@withContext 0
        val baseline = ensureVariantBaseline(entity)
        val nextIndex = messageVariantDao.maxIndex(messageId) + 1
        val now = nowIso()
        messageVariantDao.upsert(
            LocalMessageVariantEntity(
                id = UUID.randomUUID().toString(),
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
        val count = maxOf(baseline, nextIndex) + 1
        historyCopyMutationLock.withLock {
            invalidateHistoryCopy(entity.sessionId)
            messageDao.updateVariantSelection(
                id = messageId,
                content = content,
                reasoningContent = reasoningContent?.takeIf(String::isNotBlank),
                model = model ?: entity.model,
                inputTokens = inputTokens,
                outputTokens = outputTokens,
                durationMs = durationMs,
                variantIndex = nextIndex,
                variantCount = count
            )
            // 无场景评估的候选（如定向重抽、开场白重抽）继承当前候选的可见场景，
            // 避免选中新候选后顶部「当前场景」因缺少该下标的帧而显示空白。
            val inheritedFrames = SceneCodec.inheritFrame(entity.sceneFrames, entity.variantIndex, nextIndex)
            if (inheritedFrames != null && inheritedFrames != entity.sceneFrames) {
                sessionDao.setSceneFrames(messageId, inheritedFrames)
            }
            invalidateCompactedSummaryAfterSourceChange(entity.sessionId, messageId, sourceDeleted = false)
        }
        sessionDao.getById(entity.sessionId)?.let { session ->
            sessionDao.touch(
                session.id,
                lastMessage = messageDao.listRecentRows(session.id, 4)
                    .map { it.message }.firstOrNull { !it.isAgentContextSummary() }
                    ?.content?.take(200).orEmpty(),
                count = messageDao.countBySession(session.id),
                updatedAt = now
            )
        }
        count
    }

    /**
     * 切换一条助手消息当前展示的候选（swipes 的读取侧）。
     *
     * @return 切换后选中候选的正文；候选不存在时返回 null
     */
    suspend fun selectMessageVariant(messageId: String, index: Int): Message? = withContext(Dispatchers.IO) {
        val variant = messageVariantDao.getByIndex(messageId, index) ?: return@withContext null
        val total = messageVariantDao.countByMessage(messageId)
        val bundle = VariantStateBundle.fromJsonOrNull(variant.stateBundleJson)
        historyCopyMutationLock.withLock {
            invalidateHistoryCopy(variant.sessionId)
            db.withTransaction {
                messageDao.updateVariantSelection(
                    id = messageId,
                    content = variant.content,
                    reasoningContent = variant.reasoningContent,
                    model = variant.model,
                    inputTokens = variant.inputTokens,
                    outputTokens = variant.outputTokens,
                    durationMs = variant.durationMs,
                    variantIndex = variant.variantIndex,
                    variantCount = total
                )
                if (bundle != null) applyVariantStateBundle(variant.sessionId, messageId, variant.variantIndex, bundle)
                val characterId = sessionDao.getById(variant.sessionId)?.characterId
                val greetingApplied = applyGreetingInitialRelationshipOverrideIfEligible(
                    variant.sessionId, messageId, variant.content, characterId
                )
                val hasBundleState = bundle?.let {
                    it.postCharacterStateJson != null || it.postRelationshipStateJson != null
                } == true
                if (hasBundleState || greetingApplied) {
                    insertVariantStateSnapshot(variant.sessionId, characterId, messageId)
                }
                invalidateCompactedSummaryAfterSourceChange(variant.sessionId, messageId, sourceDeleted = false)
            }
        }
        // 剧情模式：活动故事节点与剧情选项切回该候选生成的版本。
        if (bundle?.plotNodeId != null) {
            restoreVariantPlotSelection(variant.sessionId, bundle.plotNodeId)
        }
        // 会话列表预览跟随当前选中候选，否则侧边栏可能显示另一版的开口。
        messageDao.getById(messageId)?.let { entity ->
            val preview = messageDao.listRecentRows(entity.sessionId, 4)
                .map { it.message }.firstOrNull { !it.isAgentContextSummary() }
                ?.content?.take(200).orEmpty()
            sessionDao.touch(
                entity.sessionId,
                preview,
                messageDao.countBySession(entity.sessionId),
                nowIso()
            )
        }
        messageDao.getById(messageId)?.toMessage()
    }

    private fun parseCharacterStateOrNull(json: String?): CharacterState? {
        if (json.isNullOrBlank()) return null
        return runCatching {
            JsonParser.parseString(json).asJsonObject
            CharacterState.fromJson(json)
        }.getOrNull()
    }

    private fun parseRelationshipOrNull(json: String?): RelationshipState? {
        if (json.isNullOrBlank()) return null
        return runCatching {
            JsonParser.parseString(json).asJsonObject
            RelationshipState.fromJson(json)
        }.getOrNull()
    }

    /** 在 Room 事务内回放候选的关系、情绪/精力状态、记忆变更与模型用量（调用方须在事务中调用）。 */
    private suspend fun applyVariantStateBundle(sessionId: String, messageId: String, selectedIndex: Int, bundle: VariantStateBundle) {
        val session = sessionDao.getById(sessionId) ?: return
        val characterId = session.characterId
        val now = java.time.Instant.now().toString()

        val postState = parseCharacterStateOrNull(bundle.postCharacterStateJson)
        if (postState != null) {
            LocalCharacterStateRepository(db.characterStateDao()).save(
                postState.copy(scopeId = sessionId, updatedAt = now)
            )
        }
        val postRel = parseRelationshipOrNull(bundle.postRelationshipStateJson)
        if (postRel != null && characterId != null) {
            LocalRelationshipRepository(db.relationshipDao()).save(
                postRel.copy(
                    characterId = characterId,
                    targetId = sessionRelationshipTargetId(sessionId),
                    updatedAt = now
                )
            )
        }
        bundle.modelUsageJson?.let { messageDao.updateModelUsage(messageId, it) }

        // 记忆变更回放：只处理该消息各候选触碰过的记忆行，不动无关记忆。
        val siblingBundles = messageVariantDao.listByMessage(messageId)
            .mapNotNull { v -> VariantStateBundle.fromJsonOrNull(v.stateBundleJson)?.let { b -> v.variantIndex to b } }
        val changes = siblingBundles.mapNotNull { (idx, b) ->
            b.memoryChanges.takeIf { list -> list.isNotEmpty() }?.let { list -> idx to list }
        }
        if (changes.isNotEmpty()) {
            val (upserts, deletes) = VariantStateBundle.resolveMemorySwitch(changes, selectedIndex)
            if (upserts.isNotEmpty()) db.memoryDao().upsertAll(upserts)
            deletes.forEach { db.memoryDao().deleteById(it) }
        }

    }

    /** 在 Room 事务内调用：未开始正式对话的首条开场白切换时应用其绑定的初始关系覆盖。 */
    private suspend fun applyGreetingInitialRelationshipOverrideIfEligible(
        sessionId: String,
        messageId: String,
        content: String,
        characterId: String?
    ): Boolean {
        characterId ?: return false
        if (messageDao.countUserMessagesBySession(sessionId) != 0) return false
        val firstAssistantId = messageDao.listBySession(sessionId).firstOrNull { it.role == "assistant" }?.id
        if (firstAssistantId != messageId) return false
        val charEntity = characterDao.getById(characterId) ?: return false
        val options = GreetingProfileCodec.options(
            charEntity.firstMessage ?: charEntity.greeting,
            LocalPromptBuilder.parseStringList(charEntity.alternateGreetings),
            charEntity.state?.let { raw -> runCatching { JsonParser.parseString(raw).asJsonObject }.getOrNull() }
        )
        val matched = GreetingProfileCodec.findOptionByText(options, content)
        val overrides = matched?.profile?.relationship.orEmpty()
        if (overrides.isEmpty()) return false
        applyRelationshipOverrides(characterId, sessionId, overrides)
        return true
    }

    /** 追加一条当前生效状态的快照记录，使详情面板/首页关系快照/状态历程末点都跟随所选候选。 */
    private suspend fun insertVariantStateSnapshot(sessionId: String, characterId: String?, messageId: String) {
        val charState = characterId?.let { db.characterStateDao().get(it, sessionId) }
            ?.let { row -> runCatching { CharacterState.fromJson(row.dataJson) }.getOrNull() }
        val relState = characterId?.let { db.relationshipDao().get(it, sessionRelationshipTargetId(sessionId)) }
            ?.let { row -> runCatching { RelationshipState.fromJson(row.dataJson) }.getOrNull() }
        if (characterId != null && (charState != null || relState != null)) {
            val now = java.time.Instant.now().toString()
            val userText = messageDao.listBySession(sessionId)
                .takeWhile { it.id != messageId }
                .lastOrNull { it.role == "user" }?.content
            db.stateSnapshotDao().insert(
                LocalStateSnapshotEntity(
                    id = UUID.randomUUID().toString(),
                    sessionId = sessionId,
                    characterId = characterId,
                    targetId = sessionRelationshipTargetId(sessionId),
                    timestamp = now,
                    mood = charState?.mood ?: "平静",
                    moodIntensity = charState?.moodIntensity ?: 0.5f,
                    energy = charState?.energy ?: 70,
                    affection = relState?.affection ?: 50,
                    trust = relState?.trust ?: 50,
                    familiarity = relState?.familiarity ?: 30,
                    dependency = relState?.dependency ?: 30,
                    security = relState?.security ?: 50,
                    jealousy = relState?.jealousy ?: 0,
                    triggerType = "variant_switch",
                    userMessage = userText,
                    assistantMessage = messageDao.getById(messageId)?.content
                )
            )
        }
    }

    private fun restoreVariantPlotSelection(sessionId: String, plotNodeId: String) {
        val context = appContext ?: return
        mutateActivePlotGraph { manager ->
            val node = manager.getNode(plotNodeId)
            if (node != null && node.conversationId == sessionId) {
                manager.setActiveNode(sessionId, plotNodeId)
                val choices = manager.getLatestChoices(sessionId).map { it.toDict() }
                val payload = JsonObject().apply { add("choices", gson.toJsonTree(choices)) }
                LocalPlotStoryStore.persistGraphAndPlotChoices(
                    context = context,
                    databaseName = db.dbName,
                    sessionId = sessionId,
                    choicesJson = payload.toString()
                )
            }
        }
    }

    /** 某条消息的候选总数（0/1 表示无候选可切换）。 */
    suspend fun messageVariantCount(messageId: String): Int = withContext(Dispatchers.IO) {
        messageVariantDao.countByMessage(messageId)
    }

    // ==================== 聊天 ====================

    /**
     * 流式聊天：保存用户消息 → 调用 AI → 边推 Flow 边累积 → 保存 assistant。
     * 自动启用故障转移：传入的 [activeModel] 作为首选，失败时按 purpose=chat 队列重试。
     */
    fun chat(
        sessionId: String,
        userMessage: String,
        activeModel: LocalAiModelEntity,
        reasoningEffort: com.nekobot.app.data.model.ReasoningEffort = com.nekobot.app.data.model.ReasoningEffort.NONE
    ): Flow<RealtimeEvent> = flow {
        // 1. 保存用户消息
        addMessage(sessionId, "user", userMessage)

        // 2. 加载会话 + 角色 + 世界书 + 历史
        val session = sessionDao.getById(sessionId)
            ?: run {
                emit(RealtimeEvent.Error("会话不存在"))
                emit(RealtimeEvent.StreamEnd(sessionId))
                return@flow
            }
        val configuredQueue = characterChatQueue(session.characterId)
        val activeModel = configuredQueue?.first() ?: activeModel
        val character = session.characterId?.let { characterDao.getById(it) }
        val history = listAiContextMessages(sessionId)
            .filter { it.role != "system" }
            .dropLast(1)  // 最后一条是刚保存的用户消息，会在 prompt 中单独处理
        val worldBookEntries = if (shouldInjectWorldBooks(session.sessionMode, session.inheritCharacter)) {
            loadWorldBookEntries(session.characterId)
        } else {
            emptyList()
        }

        // 3. 构造 prompt
        val messages = LocalPromptBuilder.build(
            session, character, history, userMessage, worldBookEntries
        )

        // 4. 构造 extra 参数
        val extra = buildMap<String, Any?> {
            activeModel.temperature?.let { put("temperature", it) }
            activeModel.maxTokens?.let { put("max_tokens", it) }
            activeModel.topP?.let { put("top_p", it) }
            com.nekobot.app.data.local.ai.putReasoningParams(this, reasoningEffort) {
                ServiceContainer.prefs.customReasoningFor(db.dbName, session.id, session.companionMode, session.sessionMode)
            }
        }

        // 5. 构造故障转移队列：activeModel 优先，附加同 purpose 其他启用模型
        val routePlan = configuredQueue?.let { RoutedChatPlan(it) } ?: routedChatPlan(sessionId, userMessage)
        val queue = routePlan.models.let { routed ->
            if (routed.any { it.id == activeModel.id }) {
                listOf(activeModel) + routed.filter { it.id != activeModel.id }
            } else {
                listOf(activeModel) + routed
            }
        }

        // 6. 流式调用（带故障转移）
        val fullContent = StringBuilder()
        val fullReasoning = StringBuilder()
        var inputTokens: Int? = null
        var outputTokens: Int? = null
        var cachedInputTokens: Int? = null
        var cacheWriteTokens: Int? = null
        var usedModelId: String? = null
        var modelName: String? = null
        var modelDisplayName: String? = null
        var streamFailureReason: String? = null
        val streamStartNano = System.nanoTime()
        var firstChunkNano: Long? = null
        aiClient.chatStreamWithFailover(
            models = queue,
            messages = messages,
            extra = extra,
            requiredContextTokens = estimateLocalMessagesTokens(messages),
            requestTag = sessionId,
            roleQueueCoordinator = failoverCoordinator.takeIf { configuredQueue != null }
        ).collect { event ->
            when (event) {
                is RealtimeEvent.StreamStart -> {
                    if (configuredQueue != null) {
                        fullContent.clear()
                        fullReasoning.clear()
                        firstChunkNano = null
                    }
                    emit(event)
                }
                is RealtimeEvent.StreamChunk -> {
                    if (fullContent.isEmpty()) firstChunkNano = System.nanoTime()
                    fullContent.append(event.chunk)
                }
                is RealtimeEvent.ReasoningChunk -> {
                    if (reasoningEffort != com.nekobot.app.data.model.ReasoningEffort.NONE) {
                        fullReasoning.append(event.chunk)
                        emit(event)
                    }
                }
                is RealtimeEvent.Usage -> {
                    inputTokens = event.inputTokens
                    outputTokens = event.outputTokens
                    cachedInputTokens = event.cachedInputTokens
                    cacheWriteTokens = event.cacheWriteTokens
                    usedModelId = event.modelId
                    modelName = event.model
                    modelDisplayName = event.modelDisplayName
                    emit(event)
                }
                is RealtimeEvent.Error -> {
                    if (configuredQueue != null) {
                        fullContent.clear()
                        fullReasoning.clear()
                    }
                    streamFailureReason = event.message
                    emit(event)
                }
                is RealtimeEvent.StreamEnd -> {
                    // 保存 assistant 消息（含 token 用量）
                    val content = fullContent.toString().trim()
                    if (content.isNotEmpty()) {
                        val usage = resolveLocalTokenUsage(
                            usage = buildMap {
                                inputTokens?.let { put("prompt", it) }
                                outputTokens?.let { put("completion", it) }
                                cachedInputTokens?.let { put("cached_prompt", it) }
                                cacheWriteTokens?.let { put("cache_write", it) }
                            },
                            messages = messages,
                            outputText = content
                        )
                        val durationMs = (System.nanoTime() - streamStartNano) / 1_000_000.0
                        val ttftMs = firstChunkNano?.let { (it - streamStartNano) / 1_000_000.0 }
                        addAssistantMessage(
                            sessionId,
                            content,
                            usage.inputTokens,
                            usage.outputTokens,
                            // 显示名优先用配置名；为空时回退到 activeModel.name
                            modelDisplayName ?: activeModel.name,
                            // 实际模型标识（用于排行榜聚合），回退到 activeModel.model
                            actualModel = modelName ?: activeModel.model,
                            usageEstimated = usage.estimated,
                            durationMs = durationMs,
                            ttftMs = ttftMs ?: durationMs,
                            reasoningContent = fullReasoning.toString()
                        )
                    }
                    val costModel = queue.firstOrNull { it.id == usedModelId } ?: queue.firstOrNull {
                        it.model == modelName || it.name == modelDisplayName
                    } ?: activeModel
                    updateRoutingDecision(
                        logId = routePlan.routingDecisionId,
                        actualCostUsd = actualCostUsd(
                            costModel,
                            buildMap {
                                inputTokens?.let { put("prompt_tokens", it) }
                                outputTokens?.let { put("completion_tokens", it) }
                                cachedInputTokens?.let { put("cached_prompt", it) }
                                cacheWriteTokens?.let { put("cache_write", it) }
                            }
                        ),
                        actualDurationMs = ((System.nanoTime() - streamStartNano) / 1_000_000L),
                        actualTtftMs = firstChunkNano?.let {
                            (it - streamStartNano) / 1_000_000L
                        } ?: ((System.nanoTime() - streamStartNano) / 1_000_000L),
                        success = content.isNotEmpty(),
                        failureReason = streamFailureReason
                    )
                    emit(RealtimeEvent.StreamEnd(sessionId))
                }
                else -> emit(event)
            }
        }

        // 无角色普通会话走旧聊天链路，也必须执行与 Pipeline 相同的标题后处理。
        // 此前该路径只保存回复并发出 StreamEnd，开启 TTS 后又改为等待 ReplyPostProcessed，
        // 结果既不会自动命名，也永远不会启动本轮 TTS。
        if (fullContent.isNotBlank()) {
            try {
                val latestSession = sessionDao.getById(sessionId)
                val latestMessages = listAiContextMessages(sessionId)
                if (latestSession != null && latestMessages.isNotEmpty()) {
                    val newName = sessionNameGenerator.tryAutoName(
                        session = latestSession,
                        messages = latestMessages
                    )
                    if (newName != null) {
                        sessionDao.updateName(sessionId, newName, nowIso())
                        emit(RealtimeEvent.SessionRenamed(sessionId, newName))
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                LocalLogger.w(TAG, R.string.log_repo_session_autoname_failed, e.message, throwable = e)
            }
        }
        emit(
            RealtimeEvent.ReplyPostProcessed(
                sessionId,
                listOf(fullContent.toString()).filter(String::isNotBlank)
            )
        )
    }.flowOn(Dispatchers.IO)

    /**
     * 重新生成：删除从 [messageId] 开始的所有消息，然后用上一条 user 消息重新请求。
     * 若 [messageId] 为空，默认删除最后一条 assistant 消息。
     */
    fun regenerate(
        sessionId: String,
        messageId: String?,
        activeModel: LocalAiModelEntity,
        reasoningEffort: com.nekobot.app.data.model.ReasoningEffort = com.nekobot.app.data.model.ReasoningEffort.NONE
    ): Flow<RealtimeEvent> = flow {
        val session = sessionDao.getById(sessionId)
        if (session?.longConversationEnabled == true) ensureLongConversationBoundary(sessionId)
        val messages = if (session?.usesCompanionMemory() == true) {
            listAiContextMessages(sessionId)
        } else if (session?.sessionMode.equals("agent", true)) {
            messageDao.listAgentRowsWithBoundary(
                sessionId,
                strictBoundary = session?.longConversationEnabled == true
            ).agentContextWindow()
        } else messageDao.listBySession(sessionId)
        val targetId = messageId ?: messages.lastOrNull { it.role == "assistant" }?.id
        if (targetId == null) {
            emit(RealtimeEvent.Error("没有可重新生成的消息"))
            emit(RealtimeEvent.StreamEnd(sessionId))
            return@flow
        }
        val targetIdx = messages.indexOfFirst { it.id == targetId }
        if (targetIdx < 0) {
            emit(RealtimeEvent.Error("消息不在当前 Agent 上下文窗口中；压缩前的旧回复不能直接重新生成"))
            emit(RealtimeEvent.StreamEnd(sessionId))
            return@flow
        }
        // 找到目标之前最后一条 user 消息作为重新生成的输入
        val lastUserBefore = messages.subList(0, targetIdx).lastOrNull { it.role == "user" }
        val userInput = lastUserBefore?.content ?: run {
            emit(RealtimeEvent.Error("找不到要重新生成的用户消息"))
            emit(RealtimeEvent.StreamEnd(sessionId))
            return@flow
        }

        // 重新生成是一次新的回答：这句话的回查额度回到满额。
        if (session?.companionMode == true) lastUserBefore?.id?.let {
            ServiceContainer.prefs.clearCompanionRecallUsage(db.dbName, sessionId, it)
        }
        // swipes：不再删除任何消息。旧回复由 appendMessageVariant 备份为候选 0，
        // 历史只在管线内截到目标消息之前（variantTargetMessageId），落库后仍然完整。
        chatWithPipeline(
            sessionId = sessionId,
            userMessage = userInput,
            activeModel = activeModel,
            persistUserMessage = false,
            existingParentMessageId = lastUserBefore?.id,
            reasoningEffort = reasoningEffort,
            variantTargetMessageId = targetId
        ).collect { emit(it) }
    }.flowOn(Dispatchers.IO)

    /**
     * 重新生成开场白：**不再删除旧开场白**，而是为同一条首条 assistant 消息追加新候选。
     * 用角色卡信息构造 prompt 调用 AI 生成新的开场白，流式返回。
     */
    fun regenerateGreeting(
        sessionId: String,
        activeModel: LocalAiModelEntity,
        reasoningEffort: com.nekobot.app.data.model.ReasoningEffort = com.nekobot.app.data.model.ReasoningEffort.NONE
    ): Flow<RealtimeEvent> = flow {
        val session = sessionDao.getById(sessionId)
            ?: run {
                emit(RealtimeEvent.Error("会话不存在"))
                emit(RealtimeEvent.StreamEnd(sessionId))
                return@flow
            }
        val configuredQueue = characterChatQueue(session.characterId)
        val activeModel = configuredQueue?.first() ?: activeModel
        val character = session.characterId?.let { characterDao.getById(it) }

        // 找到首条 assistant 消息作为候选宿主；旧开场白保留为候选 0。
        val messages = messageDao.listBySession(sessionId)
        val firstAssistant = messages.firstOrNull { it.role == "assistant" }
        if (firstAssistant == null) {
            emit(RealtimeEvent.Error("没有可重新生成的开场白"))
            emit(RealtimeEvent.StreamEnd(sessionId))
            return@flow
        }

        // 构造开场白生成 prompt：复用 LocalPromptBuilder 的 system 构造，
        // 但用特殊的 user 指令替代正常用户输入
        val greetingInstruction = buildString {
            append("请作为角色生成一个新的开场白。")
            character?.name?.takeIf { it.isNotBlank() }?.let {
                append("你是「$it」，请以角色的身份、语气和场景设定，自然地开启一段对话。")
            }
            append("直接输出开场白内容，不要加任何解释、标记或 OOC 说明。")
            append("开场白应该简短自然，展现角色性格特点。")
        }
        // 用 LocalPromptBuilder 构造完整消息列表（不含历史，模拟新会话场景）
        val promptMessages = LocalPromptBuilder.build(
            session, character, emptyList(), greetingInstruction, emptyList()
        )

        // 构造 extra 参数
        val extra = buildMap<String, Any?> {
            activeModel.temperature?.let { put("temperature", it) }
            activeModel.maxTokens?.let { put("max_tokens", it) }
            activeModel.topP?.let { put("top_p", it) }
            com.nekobot.app.data.local.ai.putReasoningParams(this, reasoningEffort) {
                ServiceContainer.prefs.customReasoningFor(db.dbName, session.id, session.companionMode, session.sessionMode)
            }
        }

        // 构造故障转移队列
        val routePlan = configuredQueue?.let { RoutedChatPlan(it) } ?: routedChatPlan(sessionId, greetingInstruction)
        val queue = routePlan.models.let { routed ->
            if (routed.any { it.id == activeModel.id }) {
                listOf(activeModel) + routed.filter { it.id != activeModel.id }
            } else {
                listOf(activeModel) + routed
            }
        }

        val fullContent = StringBuilder()
        val fullReasoning = StringBuilder()
        var inputTokens: Int? = null
        var outputTokens: Int? = null
        var cachedInputTokens: Int? = null
        var cacheWriteTokens: Int? = null
        var usedModelId: String? = null
        var modelName: String? = null
        var modelDisplayName: String? = null
        val streamStartNano = System.nanoTime()
        var firstChunkNano: Long? = null

        aiClient.chatStreamWithFailover(
            models = queue,
            messages = promptMessages,
            extra = extra,
            requiredContextTokens = estimateLocalMessagesTokens(promptMessages),
            requestTag = sessionId,
            roleQueueCoordinator = failoverCoordinator.takeIf { configuredQueue != null }
        ).collect { event ->
            when (event) {
                is RealtimeEvent.StreamStart -> {
                    if (configuredQueue != null) {
                        fullContent.clear()
                        fullReasoning.clear()
                        firstChunkNano = null
                    }
                    emit(event)
                }
                is RealtimeEvent.StreamChunk -> {
                    if (fullContent.isEmpty()) firstChunkNano = System.nanoTime()
                    fullContent.append(event.chunk)
                    emit(event)
                }
                is RealtimeEvent.ReasoningChunk -> {
                    if (reasoningEffort != com.nekobot.app.data.model.ReasoningEffort.NONE) {
                        fullReasoning.append(event.chunk)
                        emit(event)
                    }
                }
                is RealtimeEvent.Usage -> {
                    inputTokens = event.inputTokens
                    outputTokens = event.outputTokens
                    cachedInputTokens = event.cachedInputTokens
                    cacheWriteTokens = event.cacheWriteTokens
                    usedModelId = event.modelId
                    modelName = event.model
                    modelDisplayName = event.modelDisplayName
                    emit(event)
                }
                is RealtimeEvent.Error -> {
                    if (configuredQueue != null) {
                        fullContent.clear()
                        fullReasoning.clear()
                    }
                    emit(event)
                }
                is RealtimeEvent.StreamEnd -> {
                    val usedModel = queue.firstOrNull { it.id == usedModelId } ?: activeModel
                    val content = fullContent.toString().trim()
                    if (content.isNotEmpty()) {
                        val usage = resolveLocalTokenUsage(
                            usage = buildMap {
                                inputTokens?.let { put("prompt", it) }
                                outputTokens?.let { put("completion", it) }
                                cachedInputTokens?.let { put("cached_prompt", it) }
                                cacheWriteTokens?.let { put("cache_write", it) }
                            },
                            messages = promptMessages,
                            outputText = content
                        )
                        val durationMs = (System.nanoTime() - streamStartNano) / 1_000_000.0
                        val ttftMs = firstChunkNano?.let { (it - streamStartNano) / 1_000_000.0 }
                        // swipes：新开场白作为同一条消息的新候选追加，旧开场白保留在候选 0。
                        val now = nowIso()
                        val msgId = firstAssistant.id
                        appendMessageVariant(
                            messageId = msgId,
                            content = content,
                            reasoningContent = fullReasoning.toString(),
                            model = modelDisplayName ?: activeModel.name,
                            inputTokens = usage.inputTokens,
                            outputTokens = usage.outputTokens,
                            durationMs = durationMs
                        )
                        // 记录 token 用量
                        if ((usage.inputTokens ?: 0) > 0 || (usage.outputTokens ?: 0) > 0) {
                            appendTokenUsageRecord(
                                sessionId = sessionId,
                                messageId = msgId,
                                model = modelDisplayName ?: activeModel.name,
                                actualModel = modelName ?: activeModel.model,
                                inputTokens = usage.inputTokens ?: 0,
                                outputTokens = usage.outputTokens ?: 0,
                                timestamp = now,
                                estimated = usage.estimated,
                                durationMs = durationMs,
                                ttftMs = ttftMs ?: durationMs,
                                provider = usedModel.provider,
                                inputPricePerMillion = usedModel.inputPrice,
                                outputPricePerMillion = usedModel.outputPrice,
                                cachedInputTokens = usage.cachedInputTokens,
                                cacheWriteTokens = usage.cacheWriteTokens,
                                cacheReadPricePerMillion = usedModel.cacheReadPrice,
                                cacheWritePricePerMillion = usedModel.cacheWritePrice
                            )
                        }
                    }
                    emit(RealtimeEvent.StreamEnd(sessionId))
                }
                else -> emit(event)
            }
        }
    }.flowOn(Dispatchers.IO)

    // ==================== 酒馆：定向重抽 / 续写 / 角色卡试聊（不落新会话消息） ====================

    /** 取消指定 requestTag 的无落库流式请求（角色卡试聊停止按钮使用）。 */
    fun cancelStatelessRequests(requestTag: String) {
        aiClient.cancelRequests(requestTag)
    }

    /**
     * 定向重抽：按用户给出的额外要求重写指定 AI 回复。
     * 上下文截到目标消息之前，旧回复作为新候选（swipes）保留，结果写为最新候选并选中。
     */
    fun directedReroll(
        sessionId: String,
        messageId: String,
        instruction: String,
        preferredModel: LocalAiModelEntity,
        reasoningEffort: com.nekobot.app.data.model.ReasoningEffort =
            com.nekobot.app.data.model.ReasoningEffort.NONE
    ): Flow<RealtimeEvent> = flow {
        val requirement = instruction.trim()
        if (requirement.isEmpty()) {
            emit(RealtimeEvent.Error("重抽要求不能为空"))
            emit(RealtimeEvent.StreamEnd(sessionId))
            return@flow
        }
        val session = sessionDao.getById(sessionId)
        if (session == null) {
            emit(RealtimeEvent.Error("会话不存在"))
            emit(RealtimeEvent.StreamEnd(sessionId))
            return@flow
        }
        val dialogue = messageDao.listRecentRows(sessionId, 2000)
            .asReversed()
            .map { it.message }
            .filter { (it.role == "user" || it.role == "assistant") && !it.isLocalCommandMessage() }
        val target = dialogue.firstOrNull { it.id == messageId && it.role == "assistant" }
        if (target == null) {
            emit(RealtimeEvent.Error("找不到要重抽的回复"))
            emit(RealtimeEvent.StreamEnd(sessionId))
            return@flow
        }
        val targetIndex = dialogue.indexOfFirst { it.id == target.id }
        val beforeTarget = dialogue.take(targetIndex)
        val lastUserBefore = beforeTarget.lastOrNull { it.role == "user" }
        val userName = statelessUserName()
        val charName = characterDisplayName(session, session.characterId?.let { characterDao.getById(it) })
        val historyPairs = beforeTarget.map {
            it.role to com.nekobot.app.data.local.ai.RoleplayGenerationPrompts
                .applyMacros(it.content.orEmpty(), userName, charName)
        }
        val tail = com.nekobot.app.data.local.ai.RoleplayGenerationPrompts.buildDirectedRerollTail(
            historyBefore = historyPairs,
            previousReply = com.nekobot.app.data.local.ai.RoleplayGenerationPrompts
                .applyMacros(target.content.orEmpty(), userName, charName),
            instruction = requirement
        )
        val queryText = lastUserBefore?.content ?: requirement
        val (systemText, depthInjections) = buildStatelessCharacterSystemPrompt(
            session = session,
            queryText = queryText,
            recentHistory = beforeTarget.takeLast(20).map {
                mapOf("role" to it.role, "content" to it.content.orEmpty())
            },
            beforeMessageId = messageId,
            userName = userName,
            charName = charName
        )
        val promptMessages = buildStatelessPromptMessages(systemText, tail, depthInjections)
        val configuredQueue = characterChatQueue(session.characterId)
        val activeModel = configuredQueue?.firstOrNull() ?: preferredModel
        val routed = configuredQueue ?: routedChatPlan(sessionId, queryText).models
        val queue = (listOf(activeModel) + routed.filter { it.id != activeModel.id }).distinctBy { it.id }
        val extra = buildStatelessExtra(activeModel, session, reasoningEffort)

        runStatelessRoleplayStream(
            eventSessionId = sessionId,
            models = queue,
            promptMessages = promptMessages,
            extra = extra,
            requestTag = sessionId,
            roleQueueCoordinator = failoverCoordinator.takeIf { configuredQueue != null },
            reasoningEffort = reasoningEffort,
            usageSessionId = sessionId,
            usageMessageId = messageId,
            onPersist = { content, reasoning, inputTokens, outputTokens, modelDisplay, durationMs ->
                appendMessageVariant(
                    messageId = messageId,
                    content = content.trim(),
                    reasoningContent = reasoning.takeIf { it.isNotBlank() },
                    model = modelDisplay,
                    inputTokens = inputTokens,
                    outputTokens = outputTokens,
                    durationMs = durationMs
                )
            }
        ).collect { emit(it) }
    }.flowOn(Dispatchers.IO)

    /**
     * 续写：紧接目标 AI 回复末尾继续生成，只让模型输出新增部分；
     * 落库时拼到消息本体末尾，用 Markdown 分割线分隔，与原文保存在同一气泡中。
     */
    fun continueWriting(
        sessionId: String,
        messageId: String,
        preferredModel: LocalAiModelEntity,
        reasoningEffort: com.nekobot.app.data.model.ReasoningEffort =
            com.nekobot.app.data.model.ReasoningEffort.NONE
    ): Flow<RealtimeEvent> = flow {
        val session = sessionDao.getById(sessionId)
        if (session == null) {
            emit(RealtimeEvent.Error("会话不存在"))
            emit(RealtimeEvent.StreamEnd(sessionId))
            return@flow
        }
        val dialogue = messageDao.listRecentRows(sessionId, 2000)
            .asReversed()
            .map { it.message }
            .filter { (it.role == "user" || it.role == "assistant") && !it.isLocalCommandMessage() }
        val target = dialogue.firstOrNull { it.id == messageId && it.role == "assistant" }
        if (target == null) {
            emit(RealtimeEvent.Error("找不到要续写的回复"))
            emit(RealtimeEvent.StreamEnd(sessionId))
            return@flow
        }
        val targetIndex = dialogue.indexOfFirst { it.id == target.id }
        val beforeTarget = dialogue.take(targetIndex)
        val lastUserBefore = beforeTarget.lastOrNull { it.role == "user" }
        val userName = statelessUserName()
        val charName = characterDisplayName(session, session.characterId?.let { characterDao.getById(it) })
        val historyPairs = beforeTarget.map {
            it.role to com.nekobot.app.data.local.ai.RoleplayGenerationPrompts
                .applyMacros(it.content.orEmpty(), userName, charName)
        }
        val tail = com.nekobot.app.data.local.ai.RoleplayGenerationPrompts.buildContinueTail(
            historyBefore = historyPairs,
            currentReply = com.nekobot.app.data.local.ai.RoleplayGenerationPrompts
                .applyMacros(target.content.orEmpty(), userName, charName)
        )
        val queryText = lastUserBefore?.content ?: target.content.orEmpty()
        val (systemText, depthInjections) = buildStatelessCharacterSystemPrompt(
            session = session,
            queryText = queryText,
            recentHistory = (beforeTarget.takeLast(19) + target).map {
                mapOf("role" to it.role, "content" to it.content.orEmpty())
            },
            beforeMessageId = messageId,
            userName = userName,
            charName = charName
        )
        val promptMessages = buildStatelessPromptMessages(systemText, tail, depthInjections)
        val configuredQueue = characterChatQueue(session.characterId)
        val activeModel = configuredQueue?.firstOrNull() ?: preferredModel
        val routed = configuredQueue ?: routedChatPlan(sessionId, queryText).models
        val queue = (listOf(activeModel) + routed.filter { it.id != activeModel.id }).distinctBy { it.id }
        val extra = buildStatelessExtra(activeModel, session, reasoningEffort)

        runStatelessRoleplayStream(
            eventSessionId = sessionId,
            models = queue,
            promptMessages = promptMessages,
            extra = extra,
            requestTag = sessionId,
            roleQueueCoordinator = failoverCoordinator.takeIf { configuredQueue != null },
            reasoningEffort = reasoningEffort,
            usageSessionId = sessionId,
            usageMessageId = messageId,
            onPersist = { content, reasoning, inputTokens, outputTokens, modelDisplay, durationMs ->
                appendContinuationToMessage(
                    sessionId = sessionId,
                    messageId = messageId,
                    continuation = content,
                    reasoning = reasoning,
                    modelDisplay = modelDisplay,
                    inputTokens = inputTokens,
                    outputTokens = outputTokens,
                    durationMs = durationMs
                )
            }
        ).collect { emit(it) }
    }.flowOn(Dispatchers.IO)

    /**
     * 角色卡试聊：直接拿编辑页当前草稿构造提示词并用内存历史请求模型，
     * 不创建会话、不写 local_sessions / local_messages，也不改角色运行时状态与记忆。
     */
    fun streamCharacterTrial(
        draft: CharacterPreset,
        historyTurns: List<Pair<String, String>>,
        userInput: String,
        reasoningEffort: com.nekobot.app.data.model.ReasoningEffort =
            com.nekobot.app.data.model.ReasoningEffort.NONE,
        requestTag: String? = null
    ): Flow<RealtimeEvent> = flow {
        val input = userInput.trim()
        if (input.isEmpty()) {
            emit(RealtimeEvent.StreamEnd(null))
            return@flow
        }
        val queueKey = draft.id?.takeIf { it.isNotBlank() }
        val configuredQueue = characterChatQueue(queueKey)
        val activeModel = configuredQueue?.firstOrNull()
            ?: getActiveModel("chat")
            ?: queueFor("chat").firstOrNull()
        if (activeModel == null) {
            emit(RealtimeEvent.Error(ServiceContainer.getString(R.string.rp_no_chat_model)))
            emit(RealtimeEvent.StreamEnd(null))
            return@flow
        }
        val routed = configuredQueue ?: queueFor("chat")
        val queue = (listOf(activeModel) + routed.filter { it.id != activeModel.id }).distinctBy { it.id }

        val charId = queueKey ?: "trial_preview"
        val stateObj = draft.state
        val initialStateMap: Map<String, Any> = if (stateObj != null) {
            runCatching {
                val type = object : com.google.gson.reflect.TypeToken<Map<String, Any>>() {}.type
                gson.fromJson<Map<String, Any>>(stateObj, type).orEmpty()
            }.getOrDefault(emptyMap())
        } else emptyMap()
        val profile = com.nekobot.app.data.local.ai.CharacterProfile(
            id = charId,
            name = draft.name.orEmpty(),
            description = draft.description.orEmpty(),
            avatar = draft.avatar.orEmpty(),
            portrait = draft.portrait.orEmpty(),
            tags = draft.tags.orEmpty(),
            basicInfo = draft.basicInfo.orEmpty(),
            personality = draft.personality.orEmpty(),
            scenario = draft.scenario.orEmpty(),
            firstMessage = draft.firstMessage.orEmpty(),
            exampleDialogues = draft.exampleDialogues.orEmpty(),
            responseFormat = draft.responseFormat.orEmpty(),
            rules = draft.rules.orEmpty(),
            initialState = initialStateMap,
            metadata = mapOf("greeting" to draft.greeting.orEmpty()),
            systemPrompt = draft.systemPrompt.orEmpty()
        )
        val profileRepo = object : com.nekobot.app.data.local.ai.ProfileRepository {
            override suspend fun getById(id: String): com.nekobot.app.data.local.ai.CharacterProfile = profile
        }
        // stateRepo / relationshipRepo / memoryService / autoState / memoryFS 全部置空：
        // beforeTurn 只基于角色卡初值与全局/绑定世界书在内存组装提示词，绝不落库。
        val trialRuntime = com.nekobot.app.data.local.ai.CharacterRuntime(
            profileRepo = profileRepo,
            stateRepo = null,
            relationshipRepo = null,
            memoryService = null,
            worldBookStore = com.nekobot.app.data.local.ai.LocalWorldBookStore(characterDao, worldBookDao),
            autoState = null,
            memoryFS = null,
            snapshotRepo = null
        )
        val scopeId = "trial_" + UUID.randomUUID().toString().take(12)
        val chatRequest = com.nekobot.app.data.local.ai.ChatRequest.forLocal(
            sessionId = scopeId,
            content = input,
            userId = "local-user",
            metadata = mapOf("session_mode" to "character")
        )
        val identity = com.nekobot.app.data.local.ai.CharacterIdentity(
            characterId = charId,
            targetId = "local-user",
            scopeId = scopeId,
            relationshipTargetId = "trial_rel_" + scopeId,
            channel = "local"
        )
        val userName = statelessUserName()
        val charName = profile.name.ifBlank { "角色" }
        val baseHistory = com.nekobot.app.data.local.ai.RoleplayGenerationPrompts.normalizeTurns(
            historyTurns.map { (r, c) ->
                val mapped = if (r.equals("human", true)) "user" else if (r.equals("ai", true)) "assistant" else r
                mapped to c
            }
        )
        val recentForMatch = baseHistory.takeLast(20).map { (r, c) -> mapOf("role" to r, "content" to c) }
        val turn = runCatching {
            trialRuntime.beforeTurn(
                chatRequest = chatRequest,
                identity = identity,
                recentMessages = recentForMatch,
                allowSharedMemory = false,
                fusedCompanion = false
            )
        }.getOrNull()
        val baseSystem = turn?.promptText?.takeIf { it.isNotBlank() }
            ?: com.nekobot.app.data.local.ai.LocalPromptBuilder.build(
                session = LocalSessionEntity(
                    id = scopeId, name = charName, characterId = charId,
                    systemPrompt = draft.systemPrompt, firstMessage = draft.firstMessage,
                    scenario = draft.scenario, senderName = charName, sessionMode = "character",
                    createdAt = nowIso(), updatedAt = nowIso()
                ),
                character = null,
                history = emptyList(),
                userInput = input,
                worldBookEntries = emptyList()
            ).firstOrNull { it["role"] == "system" }?.get("content") as? String
            ?: ""
        val systemWithName = listOf("【角色名称】\n$charName", baseSystem)
            .filter { it.isNotBlank() }
            .joinToString("\n\n")
        val systemText = com.nekobot.app.data.local.ai.RoleplayGenerationPrompts
            .applyMacros(systemWithName, userName, charName)
        val tail = (baseHistory + listOf("user" to input)).map { (r, c) ->
            mapOf(
                "role" to r,
                "content" to com.nekobot.app.data.local.ai.RoleplayGenerationPrompts
                    .applyMacros(c, userName, charName)
            )
        }
        val depthPairs = turn?.worldBookDepthInjections.orEmpty()
            .map { it.content to it.depth }
        val promptMessages = buildStatelessPromptMessages(systemText, tail, depthPairs)
        val sessionStub = LocalSessionEntity(
            id = scopeId, name = charName, sessionMode = "character",
            createdAt = nowIso(), updatedAt = nowIso()
        )
        val extra = buildStatelessExtra(activeModel, sessionStub, reasoningEffort)
        val effectiveRequestTag = requestTag ?: ("trial_" + UUID.randomUUID().toString().replace("-", ""))
        runStatelessRoleplayStream(
            eventSessionId = effectiveRequestTag,
            models = queue,
            promptMessages = promptMessages,
            extra = extra,
            requestTag = effectiveRequestTag,
            roleQueueCoordinator = failoverCoordinator.takeIf { configuredQueue != null },
            reasoningEffort = reasoningEffort,
            usageSessionId = null,
            usageMessageId = null,
            onPersist = { _, _, _, _, _, _ -> }
        ).collect { emit(it) }
    }.flowOn(Dispatchers.IO)

    private fun statelessUserName(): String =
        ServiceContainer.prefs.username.trim().takeIf { it.isNotBlank() } ?: "用户"

    private fun characterDisplayName(
        session: LocalSessionEntity,
        character: LocalCharacterEntity?
    ): String =
        character?.name?.takeIf { it.isNotBlank() }
            ?: session.senderName?.takeIf { it.isNotBlank() }
            ?: session.characterName?.takeIf { it.isNotBlank() }
            ?: "角色"

    private suspend fun buildStatelessExtra(
        activeModel: LocalAiModelEntity,
        session: LocalSessionEntity,
        reasoningEffort: com.nekobot.app.data.model.ReasoningEffort
    ): Map<String, Any?> = buildMap {
        activeModel.temperature?.let { put("temperature", it) }
        activeModel.maxTokens?.let { put("max_tokens", it) }
        activeModel.topP?.let { put("top_p", it) }
        com.nekobot.app.data.local.ai.putReasoningParams(this, reasoningEffort) {
            ServiceContainer.prefs.customReasoningFor(
                db.dbName, session.id, session.companionMode, session.sessionMode
            )
        }
    }

    private fun buildStatelessPromptMessages(
        systemText: String,
        tail: List<Map<String, String>>,
        depthInjections: List<Pair<String, Int>>
    ): List<Map<String, Any>> {
        val turns: List<Map<String, Any>> = tail.map { mapOf("role" to it["role"].orEmpty(), "content" to it["content"].orEmpty()) }
        val withDepth = com.nekobot.app.data.local.ai.RoleplayGenerationPrompts
            .applyDepthInjections(turns, depthInjections)
        return if (systemText.isBlank()) withDepth
        else listOf(mapOf("role" to "system", "content" to systemText)) + withDepth
    }

    private suspend fun buildStatelessCharacterSystemPrompt(
        session: LocalSessionEntity,
        queryText: String,
        recentHistory: List<Map<String, String>>,
        beforeMessageId: String?,
        userName: String,
        charName: String
    ): Pair<String, List<Pair<String, Int>>> {
        val character = session.characterId?.let { characterDao.getById(it) }
        val disabledKeys = session.disabledPromptKeys
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            ?: emptyList()
        val metadata = buildMap<String, Any> {
            put("session_mode", session.sessionMode)
            if (session.plotMode) put("plot_mode", true)
            if (session.inheritCharacter) put(META_INHERIT_CHARACTER, true)
            put("auto_state_interval", session.autoStateInterval)
            if (disabledKeys.isNotEmpty()) put("disabled_prompt_keys", disabledKeys)
            session.senderName?.takeIf { it.isNotBlank() }?.let { put("sender_name", it) }
            if (!session.companionMode) session.userPersona?.takeIf { it.isNotBlank() }?.let { put("user_persona", it) }
        }
        val chatRequest = com.nekobot.app.data.local.ai.ChatRequest.forLocal(
            sessionId = session.id,
            content = queryText,
            userId = "local-user",
            metadata = metadata
        )
        var depthPairs: List<Pair<String, Int>> = emptyList()
        val runtimePrompt: String? = if (character != null) {
            val identity = com.nekobot.app.data.local.ai.CharacterIdentity(
                characterId = character.id,
                targetId = "local-user",
                scopeId = session.id,
                relationshipTargetId = sessionRelationshipTargetId(session.id),
                channel = "local"
            )
            val sceneTurn = if (session.sessionMode == "character" && !session.companionMode &&
                !TemporarySession.isTemporary(session.id)
            ) {
                runCatching { scenes.beforeTurn(session.id, beforeMessageId) }.getOrNull()
                    ?.let { com.nekobot.app.data.local.ai.SceneTurn(it) }
            } else null
            val turn = runCatching {
                characterRuntime.beforeTurn(
                    chatRequest = chatRequest,
                    identity = identity,
                    recentMessages = recentHistory,
                    allowSharedMemory = !session.usesCompanionMemory(),
                    fusedCompanion = session.companionMode,
                    sceneTurn = sceneTurn
                )
            }.getOrNull()
            if (turn != null) {
                depthPairs = turn.worldBookDepthInjections.map { it.content to it.depth }
            }
            turn?.promptText
        } else null

        val worldBooks = if (shouldInjectWorldBooks(session.sessionMode, session.inheritCharacter)) {
            runCatching { loadWorldBookEntries(session.characterId) }.getOrDefault(emptyList())
        } else emptyList()
        val fallbackPrompt = if (runtimePrompt.isNullOrBlank()) {
            LocalPromptBuilder.build(
                session = session,
                character = character,
                history = emptyList(),
                userInput = queryText,
                worldBookEntries = worldBooks
            ).filter { it["role"] == "system" }
                .joinToString("\n\n") { it["content"].toString() }
                .takeIf { it.isNotBlank() }
        } else null

        val sessionOverride = session.systemPrompt?.takeIf {
            it.isNotBlank() && it != character?.systemPrompt
        }
        val customPromptsText = LocalPromptBuilder.parseCustomPrompts(session.customPrompts)
            .map { (title, content) -> if (title.isNotBlank()) "[$title]\n$content" else content }
            .filter { it.isNotBlank() }
            .joinToString("\n\n")
            .takeIf { it.isNotBlank() }
        val personaText = if (!session.companionMode && !session.userPersona.isNullOrBlank()) {
            "玩家人设／背景（据此理解玩家的身份、姓名、偏好与处境；称呼或提及玩家时，使用这份描述中给出的名字，不要使用“用户”等泛称）：\n${session.userPersona}"
        } else null
        val combined = listOfNotNull(sessionOverride, runtimePrompt ?: fallbackPrompt, customPromptsText, personaText)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString("\n\n")
        return com.nekobot.app.data.local.ai.RoleplayGenerationPrompts
            .applyMacros(combined, userName, charName) to depthPairs
    }

    /**
     * 通用无落库流式执行器：透传流式分片，在 `StreamEnd` 前先执行 [onPersist] 再向下游发 `StreamEnd`，
     * 保证 UI 收到结束事件刷新数据库时新内容已提交。
     */
    private fun runStatelessRoleplayStream(
        eventSessionId: String,
        models: List<LocalAiModelEntity>,
        promptMessages: List<Map<String, Any>>,
        extra: Map<String, Any?>,
        requestTag: String,
        roleQueueCoordinator: FailoverCoordinator?,
        reasoningEffort: com.nekobot.app.data.model.ReasoningEffort,
        usageSessionId: String?,
        usageMessageId: String?,
        onPersist: suspend (
            content: String,
            reasoning: String,
            inputTokens: Int?,
            outputTokens: Int?,
            modelDisplay: String,
            durationMs: Double
        ) -> Unit
    ): Flow<RealtimeEvent> = flow {
        if (models.isEmpty()) {
            emit(RealtimeEvent.Error(ServiceContainer.getString(R.string.rp_no_chat_model)))
            emit(RealtimeEvent.StreamEnd(eventSessionId))
            return@flow
        }
        val fullContent = StringBuilder()
        val fullReasoning = StringBuilder()
        var inputTokens: Int? = null
        var outputTokens: Int? = null
        var cachedInputTokens: Int? = null
        var cacheWriteTokens: Int? = null
        var usedModelId: String? = null
        var modelDisplayName: String? = null
        val streamStartNano = System.nanoTime()
        var firstChunkNano: Long? = null
        var finished = false

        suspend fun finishOnce() {
            if (finished) return
            finished = true
            val content = fullContent.toString().trim()
            if (content.isNotEmpty()) {
                val usedModel = models.firstOrNull { it.id == usedModelId } ?: models.first()
                val usage = resolveLocalTokenUsage(
                    usage = buildMap {
                        inputTokens?.let { put("prompt", it) }
                        outputTokens?.let { put("completion", it) }
                        cachedInputTokens?.let { put("cached_prompt", it) }
                        cacheWriteTokens?.let { put("cache_write", it) }
                    },
                    messages = promptMessages,
                    outputText = content
                )
                val durationMs = (System.nanoTime() - streamStartNano) / 1_000_000.0
                onPersist(
                    content,
                    fullReasoning.toString(),
                    usage.inputTokens,
                    usage.outputTokens,
                    modelDisplayName ?: usedModel.name,
                    durationMs
                )
                if (usageSessionId != null &&
                    ((usage.inputTokens ?: 0) > 0 || (usage.outputTokens ?: 0) > 0)
                ) {
                    appendTokenUsageRecord(
                        sessionId = usageSessionId,
                        model = modelDisplayName ?: usedModel.name,
                        actualModel = usedModel.model,
                        inputTokens = usage.inputTokens ?: 0,
                        outputTokens = usage.outputTokens ?: 0,
                        timestamp = nowIso(),
                        estimated = usage.estimated,
                        messageId = usageMessageId,
                        durationMs = durationMs,
                        ttftMs = firstChunkNano?.let { (it - streamStartNano) / 1_000_000.0 } ?: durationMs,
                        provider = usedModel.provider,
                        inputPricePerMillion = usedModel.inputPrice,
                        outputPricePerMillion = usedModel.outputPrice,
                        cachedInputTokens = usage.cachedInputTokens,
                        cacheWriteTokens = usage.cacheWriteTokens,
                        cacheReadPricePerMillion = usedModel.cacheReadPrice,
                        cacheWritePricePerMillion = usedModel.cacheWritePrice
                    )
                }
            }
        }

        aiClient.chatStreamWithFailover(
            models = models,
            messages = promptMessages,
            extra = extra,
            requiredContextTokens = estimateLocalMessagesTokens(promptMessages),
            requestTag = requestTag,
            roleQueueCoordinator = roleQueueCoordinator
        ).collect { event ->
            when (event) {
                is RealtimeEvent.StreamStart -> {
                    if (roleQueueCoordinator != null) {
                        fullContent.setLength(0)
                        fullReasoning.setLength(0)
                        firstChunkNano = null
                    }
                    emit(event)
                }
                is RealtimeEvent.StreamChunk -> {
                    if (fullContent.isEmpty()) firstChunkNano = System.nanoTime()
                    fullContent.append(event.chunk)
                    emit(event)
                }
                is RealtimeEvent.ReasoningChunk -> {
                    if (reasoningEffort != com.nekobot.app.data.model.ReasoningEffort.NONE) {
                        fullReasoning.append(event.chunk)
                    }
                    emit(event)
                }
                is RealtimeEvent.Usage -> {
                    inputTokens = event.inputTokens
                    outputTokens = event.outputTokens
                    cachedInputTokens = event.cachedInputTokens
                    cacheWriteTokens = event.cacheWriteTokens
                    usedModelId = event.modelId
                    modelDisplayName = event.modelDisplayName
                    emit(event)
                }
                is RealtimeEvent.StreamEnd -> {
                    if (!finished) {
                        finishOnce()
                        emit(RealtimeEvent.StreamEnd(eventSessionId))
                    }
                }
                else -> emit(event)
            }
        }
        if (!finished) {
            finishOnce()
            emit(RealtimeEvent.StreamEnd(eventSessionId))
        }
    }.flowOn(Dispatchers.IO)

    /** 把续写正文合并进消息当前正文及当前候选行，避免切换 swipes 后丢失续写部分。 */
    private suspend fun appendContinuationToMessage(
        sessionId: String,
        messageId: String,
        continuation: String,
        reasoning: String,
        modelDisplay: String,
        inputTokens: Int?,
        outputTokens: Int?,
        durationMs: Double
    ) = withContext(Dispatchers.IO) {
        val entity = messageDao.getById(messageId) ?: return@withContext
        if (entity.sessionId != sessionId || entity.role != "assistant") return@withContext
        val cleanContinuation = continuation.replace("<||>", "\n\n").trim()
        if (cleanContinuation.isEmpty()) return@withContext
        val combined = com.nekobot.app.data.local.ai.RoleplayGenerationPrompts
            .joinContinuation(entity.content.orEmpty(), cleanContinuation)
        val combinedReasoning = listOfNotNull(
            entity.reasoningContent?.takeIf { it.isNotBlank() },
            reasoning.takeIf { it.isNotBlank() }
        ).joinToString("\n\n").takeIf { it.isNotBlank() }
        val now = nowIso()
        historyCopyMutationLock.withLock {
            invalidateHistoryCopy(sessionId)
            messageDao.updateAfterContinuation(
                id = messageId,
                content = combined,
                reasoningContent = combinedReasoning,
                model = modelDisplay.ifBlank { entity.model },
                inputTokens = inputTokens ?: entity.inputTokens,
                outputTokens = outputTokens ?: entity.outputTokens,
                durationMs = durationMs.takeIf { it > 0 } ?: entity.durationMs
            )
            val currentIndex = entity.variantIndex
            if (messageVariantDao.countByMessage(messageId) > 0) {
                messageVariantDao.getByIndex(messageId, currentIndex)?.let { variant ->
                    messageVariantDao.upsert(
                        variant.copy(
                            content = combined,
                            reasoningContent = combinedReasoning,
                            model = modelDisplay.ifBlank { variant.model },
                            inputTokens = inputTokens ?: variant.inputTokens,
                            outputTokens = outputTokens ?: variant.outputTokens,
                            durationMs = durationMs.takeIf { it > 0 } ?: variant.durationMs
                        )
                    )
                }
            }
            invalidateCompactedSummaryAfterSourceChange(sessionId, messageId, sourceDeleted = false)
        }
        sessionDao.getById(sessionId)?.let { session ->
            sessionDao.touch(
                session.id,
                lastMessage = messageDao.listRecentRows(session.id, 4)
                    .map { it.message }.firstOrNull { !it.isAgentContextSummary() }
                    ?.content?.take(200).orEmpty(),
                count = messageDao.countBySession(session.id),
                updatedAt = now
            )
        }
    }

    /**
     * 从最后一个 Agent 安全检查点继续；若尚无已完成工具批次，则复用原用户消息重新执行。
     *
     * checkpoint 不为空时通过现有“继续”协议恢复，不重放已经落入 checkpoint 的工具结果。
     */
    suspend fun resumeAgentRun(
        sessionId: String,
        reasoningEffort: com.nekobot.app.data.model.ReasoningEffort =
            com.nekobot.app.data.model.ReasoningEffort.NONE,
        pendingUserMessages: (() -> List<String>)? = null
    ): Flow<RealtimeEvent>? = withContext(Dispatchers.IO) {
        val run = agentRunDao.getBySession(sessionId) ?: return@withContext null
        val session = sessionDao.getById(sessionId) ?: return@withContext null
        if (!session.sessionMode.equals("agent", ignoreCase = true)) {
            agentRunDao.deleteBySession(sessionId)
            return@withContext null
        }
        val originalUser = messageDao.listBySession(sessionId)
            .firstOrNull { it.id == run.userMessageId && it.role.equals("user", ignoreCase = true) }
            ?: throw IllegalStateException("原任务消息已不存在，无法恢复")
        val attachments = decodeAgentRunAttachments(run.attachmentsJson)
        val model = getRoutedModel(sessionId, run.prompt, attachments) ?: return@withContext null

        // 中断期间的工具消息是逐条落库的（local_agent_tool_messages），优先用它重建；
        // 旧版本检查点（整轮 JSON）仍作兼容回退。
        val durableHistory = db.recoveredToolHistory(sessionId, run.runId, run.recoveryGeneration)
        val legacyHistory = if (durableHistory.isEmpty()) {
            decodeToolCallHistory(run.checkpointHistory)
        } else {
            emptyList()
        }

        if (durableHistory.isNotEmpty() || legacyHistory.isNotEmpty()) {
            // 恢复需要一条"助手锚点"消息：'继续' 协议会把锚点与用户消息一起换成完整工具轨迹。
            val existingMarker = run.assistantMessageId?.let { markerId ->
                messageDao.listBySession(sessionId).firstOrNull { it.id == markerId }
            }
            // 锚点消息同时保存一份"体积受限"的工具历史：续跑请求用的是逐条落库的完整轨迹，
            // 但本轮结束后这些落库行会被清理，跨轮次上下文仍需从锚点消息恢复（旧行为）。
            val markerToolHistory = boundAgentToolHistoryJson(
                durableHistory.ifEmpty { legacyHistory }
            )
            val needsMarker = existingMarker == null ||
                (existingMarker.toolCallHistory.isNullOrBlank() && markerToolHistory != null)
            if (needsMarker) {
                existingMarker?.let { messageDao.deleteById(it.id) }
                val now = nowIso()
                val marker = LocalMessageEntity(
                    id = UUID.randomUUID().toString(),
                    sessionId = sessionId,
                    role = "assistant",
                    content = "【上次 Agent 执行被中断，已保存安全检查点】",
                    sender = "assistant",
                    timestamp = now,
                    createdAt = now,
                    toolCallHistory = markerToolHistory,
                    source = com.nekobot.app.data.local.ai.AGENT_RECOVERY_SOURCE
                )
                messageDao.upsert(marker)
                agentRunDao.updateAssistantMessageIdForGeneration(
                    sessionId = sessionId,
                    runId = run.runId,
                    generation = run.recoveryGeneration,
                    messageId = marker.id,
                    updatedAt = now
                )
                sessionDao.touch(
                    sessionId,
                    marker.content,
                    messageDao.countBySession(sessionId),
                    now
                )
            }
            return@withContext chatWithPipeline(
                sessionId = sessionId,
                userMessage = "继续",
                activeModel = model,
                reasoningEffort = reasoningEffort,
                pendingUserMessages = pendingUserMessages,
                // 续跑沿用同一个 runId：逐条落库的工具轨迹按 run_id 归属，不能被当成上一轮清理掉。
                agentRunIdOverride = run.runId
            )
        }

        // 尚未到达首个工具安全边界：删除本轮失败/停止占位回复，复用原用户消息，避免重复插入。
        run.assistantMessageId?.let { messageDao.deleteById(it) }
        chatWithPipeline(
            sessionId = sessionId,
            userMessage = run.prompt.ifBlank { originalUser.content },
            activeModel = model,
            attachments = attachments,
            persistUserMessage = false,
            existingParentMessageId = originalUser.id,
            agentRunIdOverride = run.runId,
            reasoningEffort = reasoningEffort,
            pendingUserMessages = pendingUserMessages
        )
    }

    suspend fun discardAgentRun(sessionId: String) = withContext(Dispatchers.IO) {
        val run = agentRunDao.getBySession(sessionId)
        val runId = run?.runId
        if (run != null && runId != null && db.agentRunHistoryDao().root(runId) != null) {
            // 用户放弃恢复属于明确决定：未决写操作记录"放弃"，之后不再按未知操作拦截新任务。
            val controller = com.nekobot.app.data.local.ai.AgentOperationController(
                scope = com.nekobot.app.data.local.ai.AgentOperationScope(
                    sessionId = sessionId,
                    rootRunId = runId,
                    taskId = runId,
                    generation = run.recoveryGeneration
                ),
                journal = com.nekobot.app.data.local.ai.RoomAgentOperationJournal(db)
            )
            controller.unresolved().forEach { controller.recordUserDecision(it.operationId, "discard") }
        }
        agentRunDao.deleteBySession(sessionId)
        if (runId != null) {
            agentToolMessageDao.deleteByRun(sessionId, runId)
        } else {
            agentToolMessageDao.deleteBySession(sessionId)
        }
    }

    private fun decodeAgentRunAttachments(raw: String?): List<Map<String, Any>> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val type = object : TypeToken<List<Map<String, Any>>>() {}.type
            gson.fromJson<List<Map<String, Any>>>(raw, type).orEmpty()
        }.getOrDefault(emptyList())
    }

    /** 停止生成：同时中断模型请求、工具调用、命令进程和授权等待。 */
    suspend fun pauseForForegroundTimeout(reason: String) {
        try { agentRunDao.pauseAllRunningWithReason(nowIso(), reason) }
        finally {
            cancelActiveGenerations()
            aiClient.cancelAllRequests()
            subagentScope.coroutineContext[kotlinx.coroutines.Job]?.children?.forEach {
                it.cancel(CancellationException(reason))
            }
        }
    }

    fun stopGeneration(sessionId: String? = null) {
        val now = nowIso()
        try { kotlinx.coroutines.runBlocking(Dispatchers.IO) {
            if (sessionId == null) agentRunDao.pauseAllRunning(now)
            else agentRunDao.pauseRunning(sessionId, now)
        } } finally { cancelActiveGenerations(sessionId) }
    }

    private fun cancelActiveGenerations(sessionId: String? = null) {
        val sessionIds = sessionId
            ?.let(::listOf)
            ?: activeGenerations.keys.toList()
        sessionIds.forEach { id ->
            activeGenerations[id]?.requestStop()
            LocalLinuxSandboxCoordinator.stopSession(id)
            localExecAuthorizationManager.cancelSession(id)
            askUserQuestionManager.cancelSession(id)
            pluginInstallConfirmationManager.cancelSession(id)
            aiClient.cancelRequests(id)
            localMcpRuntime.cancelActiveToolCall(id)
            // 等待已被取消，撤掉提醒通知与会话列表标记
            com.nekobot.app.data.local.ai.AgentAttentionCenter.clearSession(id)
        }
        if (sessionId == null) {
            localMcpRuntime.cancelActiveToolCall()
            currentChatJob?.cancel()
            currentChatJob = null
        }
    }

    // ==================== 后台任务唤醒 ====================

    /**
     * 后台任务（后台子代理 / 后台 shell 命令）完成通知到达时的会话唤醒。
     *
     * 对齐 DeepSeek harness 的语义：主 Agent 给出最终回复后，后台任务完成不再静默
     * 等待用户下次发消息——空闲的会话会被自动「唤醒」，开一轮新的 Agent 运行处理
     * 通知并向用户汇报结果。会话仍在运行时保持现状：通知走循环内注入通道插队送达
     * （LocalPipelineCallbacks.drainPendingUserMessages）。
     *
     * 唤醒运行的实时事件同时转发到 [agentWakeEvents]，聊天界面打开时可直接接管渲染；
     * 没有收集者时事件被丢弃，回复已照常落库。
     */
    private val _agentWakeEvents = MutableSharedFlow<RealtimeEvent>(
        extraBufferCapacity = 256,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    /** 唤醒运行的事件流（仅本地模式；ChatViewModel 按当前会话收集）。 */
    val agentWakeEvents: SharedFlow<RealtimeEvent> = _agentWakeEvents.asSharedFlow()

    /** 每会话唤醒锁：防止同一会话并发启动多个唤醒运行。 */
    private val wakeUpLocks = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** AgentNoticeBus 回调入口：尝试唤醒空闲会话（在应用协程内执行）。 */
    private fun onAgentNoticePublished(sessionId: String) {
        if (!ServiceContainer.prefs.isLocalMode) return
        if (!ServiceContainer.prefs.agentWakeOnNotice) return
        if (sessionId.isBlank()) return
        ServiceContainer.applicationScope.launch(Dispatchers.IO) {
            tryWakeSessionForNotices(sessionId)
        }
    }

    private suspend fun tryWakeSessionForNotices(sessionId: String) {
        if (activeGenerations.containsKey(sessionId)) return
        if (!wakeUpLocks.add(sessionId)) return
        var retryPendingAfterWake = true
        try {
            // 拿到锁后复查：另一个唤醒运行可能刚启动，或用户消息抢先开跑了。
            if (activeGenerations.containsKey(sessionId)) return
            if (!AgentNoticeBus.hasPending(sessionId)) return
            val session = sessionDao.getById(sessionId) ?: return
            if (session.archived || !session.sessionMode.equals("agent", ignoreCase = true)) return
            retryPendingAfterWake = runAgentWakeUpTurn(session)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            retryPendingAfterWake = false
            LocalLogger.w(TAG, R.string.log_repo_wake_failed, sessionId, e.message)
        } finally {
            wakeUpLocks.remove(sessionId)
        }
        // 锁已释放：若本轮运行期间又有通知到达（未被本轮消费），再唤醒一次继续处理。
        if (retryPendingAfterWake && AgentNoticeBus.hasPending(sessionId)) {
            onAgentNoticePublished(sessionId)
        }
    }

    /**
     * 执行一轮唤醒运行：把通知组装成唤醒指令，走完整 Agent 管线（含工具循环），
     * 模型基于通知内容向用户汇报结果。
     *
     * 唤醒指令只进入本轮模型上下文，**不落库为用户消息**（与循环内插队注入的通知同语义）：
     * - 不在聊天界面显示任何额外气泡；
     * - 不触发按对话数计数的自动化（is_heartbeat 跳过自动命名/长期记忆/技能沉淀/AutoState，
     *   也不经过 addMessage 的成就计数与主动聊天排程）。
     *
     * 失败或被停止时把通知放回队列（不再次自动唤醒，避免空转），等用户下次发消息时
     * 由循环内注入通道送达。
     */
    private suspend fun runAgentWakeUpTurn(session: LocalSessionEntity): Boolean {
        val sessionId = session.id
        val notices = AgentNoticeBus.drainForWake(sessionId)
        if (notices.isEmpty()) return true
        val wakeMessage = buildAgentWakeUpMessage(notices.map { it.content })
        if (wakeMessage.isBlank()) {
            AgentNoticeBus.requeue(notices)
            return false
        }
        try {
            val model = getRoutedModel(sessionId, wakeMessage)
            if (model == null) {
                // 没有可用模型：放回通知但不重试唤醒。
                AgentNoticeBus.requeue(notices)
                return false
            }
            var failure: String? = null
            chatWithPipeline(
                sessionId = sessionId,
                userMessage = wakeMessage,
                activeModel = model,
                persistUserMessage = false,
                internalMetadata = mapOf(
                    // 与主动聊天同语义：心跳轮不计入任何按对话/轮次触发的自动化计数。
                    "is_heartbeat" to true,
                    "skip_auto_memory" to true,
                    "is_wake_up" to true
                ),
                allowTools = true
            ).collect { event ->
                _agentWakeEvents.tryEmit(reattachWakeUpSession(sessionId, event))
                if (event is RealtimeEvent.Error && failure == null) failure = event.message
            }
            if (failure != null) {
                LocalLogger.w(TAG, R.string.log_repo_wake_run_failed, sessionId, failure)
                AgentNoticeBus.requeue(notices)
                return false
            }
            AgentNoticeBus.acknowledge(notices)
            return true
        } catch (e: CancellationException) {
            AgentNoticeBus.requeue(notices)
            throw e
        } catch (e: Exception) {
            LocalLogger.w(TAG, R.string.log_repo_wake_run_error, sessionId, e.message)
            AgentNoticeBus.requeue(notices)
            return false
        }
    }

    /**
     * 唤醒事件统一携带会话 id，供聊天界面按会话过滤。
     * StreamChunk / ReasoningChunk 等事件默认 sessionId 为 null，这里补齐。
     */
    private fun reattachWakeUpSession(sessionId: String, event: RealtimeEvent): RealtimeEvent = when (event) {
        is RealtimeEvent.StreamStart -> RealtimeEvent.StreamStart(sessionId)
        is RealtimeEvent.StreamChunk -> event.copy(sessionId = sessionId)
        is RealtimeEvent.ReasoningChunk -> event.copy(sessionId = sessionId)
        is RealtimeEvent.StreamEnd -> event.copy(sessionId = sessionId)
        is RealtimeEvent.Error -> event.copy(sessionId = sessionId)
        else -> event
    }

    /** 释放本地仓库持有的长连接与 stdio 子进程。 */
    fun close() {
        // 先失活再发取消信号，确保尚未退出的同名/旧 profile 任务无法修改全局故事图。
        LocalPlotStoryStore.deactivateProfile(plotStoryOwner)
        // 数据库管理/WebDAV 备份可能已经先关闭了 Room 实例；此时旧仓库里的
        // agentRunDao 仍指向旧连接，不能再执行 pauseAllRunning，否则会因连接池已关闭
        // 直接让清理协程崩溃。关闭阶段以释放运行时资源为主，旧连接已关闭时跳过暂停写入。
        runCatching { stopGeneration() }
            .onFailure { error ->
                LocalLogger.w(TAG, R.string.log_repo_close_pause_skip, error.message, throwable = error)
            }
        runCatching { com.nekobot.app.data.local.ai.SubagentTaskStore.closeRepository() }
            .onFailure { error -> LocalLogger.w(TAG, R.string.log_repo_close_pause_skip, error.message, throwable = error) }
        subagentScope.cancel()
        localMcpRuntime.close()
        localBrowserTools.values.forEach(LocalBrowserTool::close)
        localBrowserTools.clear()
        LocalLinuxSandboxCoordinator.closeAll()
    }

    // ==================== Pipeline 驱动的聊天（角色运行时） ====================

    /**
     * 为原生 Live 会话准备首轮 PromptStack。
     *
     * 语音尚未转写时不能走完整聊天管线，否则会写入一条空用户消息并触发模型生成。
     * 此处只运行 AIPipeline 的上下文准备阶段，复用普通聊天的角色、世界书、记忆和
     * 会话级提示词装配逻辑，再将合成结果缓存到会话。
     */
    suspend fun prepareRealtimeLivePrompt(sessionId: String): String? = withContext(Dispatchers.IO) {
        val session = sessionDao.getById(sessionId) ?: return@withContext null
        if (session.longConversationEnabled) ensureLongConversationBoundary(sessionId)
        val activeModel = aiModelDao.getActiveByPurpose("live")
            ?: aiModelDao.listByPurpose("live").firstOrNull()
            ?: aiModelDao.getActive()
            ?: return@withContext null
        val character = session.characterId?.let { characterDao.getById(it) }
        val worldBookEntries = if (shouldInjectWorldBooks(session.sessionMode, session.inheritCharacter)) {
            loadWorldBookEntries(session.characterId)
        } else {
            emptyList()
        }
        val identity = character?.let {
            com.nekobot.app.data.local.ai.CharacterIdentity(
                characterId = it.id,
                targetId = "local-user",
                scopeId = sessionId,
                relationshipTargetId = sessionRelationshipTargetId(sessionId),
                channel = "local"
            )
        }
        val callbacks = com.nekobot.app.data.local.ai.LocalPipelineCallbacks(
            summarizeCompanionMemory = { messageId, limit -> summarizeCompanionMemoryNow(sessionId, messageId, limit) },
            companionStatePrompt = { companionRelationship.context(sessionId) },
            onCompanionTurnCompleted = {
                ServiceContainer.applicationScope.launch(Dispatchers.IO) { com.nekobot.app.data.local.ai.CompanionExamplesStore(db).afterChat(sessionId) }
                companionRelationship.afterChat(sessionId)
            },
            db = db,
            aiClient = aiClient,
            activeModel = activeModel,
            session = session,
            character = character,
            worldBookEntries = worldBookEntries,
            characterRuntime = character?.let { characterRuntime },
            characterIdentity = identity,
            skillStorage = localSkillStorage,
            sessionToolFilter = { definitions -> filterDefinitionsForSession(sessionId, definitions) },
            recallReader = recallReader,
            isSessionToolEnabled = { toolName -> sessionToolRegistry.isToolEnabled(sessionId, toolName) },
            backgroundTaskScope = subagentScope
        )
        val disabledKeys = session.disabledPromptKeys
            ?.split(",")
            ?.filter { it.isNotBlank() }
            ?: emptyList()
        val chatRequest = com.nekobot.app.data.local.ai.ChatRequest.forLocal(
            sessionId = sessionId,
            content = "",
            userId = "local-user",
            metadata = buildMap {
                put("session_mode", session.sessionMode)
                if (!session.companionMode && !session.companionMode && session.plotMode) put("plot_mode", true)
                if (session.plotRealTimeSync) put("plot_realtime_sync", true)
                if (session.inheritCharacter) put(META_INHERIT_CHARACTER, true)
                put("auto_state_interval", session.autoStateInterval)
                if (disabledKeys.isNotEmpty()) put("disabled_prompt_keys", disabledKeys)
                session.senderName?.takeIf { it.isNotBlank() }?.let { put("sender_name", it) }
                if (!session.companionMode) session.userPersona?.takeIf { it.isNotBlank() }?.let { put("user_persona", it) }
            }
        )
        val ctx = com.nekobot.app.data.local.ai.PipelineContext(chatRequest)
        ctx.metadata["session_mode"] = session.sessionMode
        if (session.inheritCharacter) ctx.metadata[META_INHERIT_CHARACTER] = true
        if (!session.companionMode && !session.companionMode && session.plotMode) ctx.metadata["plot_mode"] = true
        if (session.plotRealTimeSync) ctx.metadata["plot_realtime_sync"] = true
        ctx.metadata["auto_state_interval"] = session.autoStateInterval
        if (disabledKeys.isNotEmpty()) ctx.metadata["disabled_prompt_keys"] = disabledKeys
        session.senderName?.takeIf { it.isNotBlank() }?.let { ctx.metadata["sender_name"] = it }
        if (!session.companionMode) session.userPersona?.takeIf { it.isNotBlank() }?.let { ctx.metadata["user_persona"] = it }

        if (!session.companionMode && session.sessionMode.equals("agent", ignoreCase = true)) {
            val promptLanguage = appContext?.let {
                LocaleHelper.getEffectiveLocale(it, ServiceContainer.prefs.language).language
            } ?: Locale.getDefault().language
            ctx.promptStack.addLocalAgentBasePrompt(promptLanguage)
            ctx.promptStack.addAgentImageCapabilityPrompt(
                supportsVision = activeModel.purpose.equals("chat", ignoreCase = true) && activeModel.supportsVision,
                language = promptLanguage
            )
            if (inheritsCharacter(session.sessionMode, session.inheritCharacter)) {
                ctx.promptStack.addCharacterInheritanceBridgePrompt(promptLanguage)
            }
            // 环境信息（时间/时区/设备/工作区布局）：Agent 模式没有角色模式的实时时间注入，
            // 不注入的话模型无法判断日期与相对时间。
            ctx.promptStack.addAgentEnvPrompt(
                deviceSummary = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}，" +
                    "Android ${android.os.Build.VERSION.RELEASE}（API ${android.os.Build.VERSION.SDK_INT}）",
                language = promptLanguage,
                includeClock = !session.companionMode
            )
            ctx.promptStack.addAgentTodosPrompt(
                com.nekobot.app.data.model.AgentTodo.fromJsonList(session.agentTodos)
            )
            ctx.promptStack.addAgentGoalPrompt(session.agentGoal)
            ctx.promptStack.addAgentSpecPrompt(
                com.nekobot.app.data.model.AgentSessionSpec.fromJson(session.agentSpec)
            )
            // 工作集说明：同一工作集的会话共用一个工作区，说明作为共同背景注入
            workspaceSetPromptNote(session)?.let { (setName, note) ->
                ctx.promptStack.addWorkspaceSetPrompt(setName, note)
            }
            // 临时会话不使用全局 Agent 记忆：既不读取，也不注入。
            val temporarySession = TemporarySession.isTemporary(session)
            val globalAgentMemory = if (temporarySession || session.usesCompanionMemory()) "" else runCatching { ServiceContainer.globalAgentMemory.read().content }
                .onFailure {
                    LocalLogger.w(TAG, R.string.log_repo_read_global_memory_failed, it.message)
                }
                .getOrDefault("")
            // 按当前用户消息检索相关小节，而不是每轮注入整份长期记忆。
            // 该入口没有用户消息（后台/主动触发），退化为按原文顺序注入。
            if (!temporarySession) {
                ctx.promptStack.addGlobalAgentMemory(globalAgentMemory, query = session.agentGoal.orEmpty())
            }
            buildEnabledSkillsPrompt().takeIf { it.isNotBlank() }?.let { skillsPrompt ->
                ctx.promptStack.add(
                    key = "skills.available",
                    content = skillsPrompt,
                    priority = com.nekobot.app.data.local.ai.PromptStack.Priority.TOOL_INSTRUCTIONS,
                    scope = "global"
                )
            }
            // 工作区根目录 AGENTS.md：每轮对话开始前检查，存在则注入提示词，指导 Agent 行为。
            // 对齐 DSH / Claude Code 约定：会话工作区根目录的 AGENTS.md（不区分大小写）作为
            // 项目级行为指导自动生效。它属于用户维护的补充指引，优先级置于核心规则与动态工具
            // 说明之间，不能覆盖 agent.core / 安全策略 / 当前用户请求，冲突时以更高优先级信息为准。
            val agentsGuideline = runCatching {
                localWorkspaceRoot(sessionId)
                    ?.listFiles()
                    ?.firstOrNull { it.isFile && it.name.equals("AGENTS.md", ignoreCase = true) }
                    ?.let { file -> file.readText() }
                    ?.takeIf { it.isNotBlank() }
            }.getOrNull()
            if (agentsGuideline != null) {
                ctx.promptStack.add(
                    key = "agent.workspace_instructions",
                    content = agentsGuideline,
                    priority = com.nekobot.app.data.local.ai.PromptStack.Priority.AGENT_MEMORY,
                    scope = "turn"
                )
            }
        }

        if (!session.companionMode && character != null && !session.customPrompts.isNullOrBlank()) {
            try {
                val type = object : com.google.gson.reflect.TypeToken<List<Map<String, Any>>>() {}.type
                val customPrompts = gson.fromJson<List<Map<String, Any>>>(session.customPrompts, type)
                    ?: emptyList()
                ctx.metadata["custom_prompts"] = customPrompts
            } catch (e: Exception) {
                LocalLogger.w(TAG, R.string.log_repo_parse_custom_prompt_failed, e.message)
            }
        }

        com.nekobot.app.data.local.ai.aiPipeline.prepareContext(ctx, callbacks)
        val composedPrompt = ctx.metadata["composed_system_prompt"] as? String
        if (!composedPrompt.isNullOrBlank()) {
            sessionDao.updateComposedSystemPrompt(sessionId, composedPrompt)
        }
        ctx.metadata["prompt_stack_debug"]?.let { stackDebug ->
            sessionDao.updatePromptStackDebug(sessionId, gson.toJson(stackDebug))
        }
        composedPrompt
    }

    /**
     * 为 Qwen Realtime 的 Agent Function Calling 创建本地工具运行时。
     *
     * 语音模型只负责选择工具；工具仍通过与常规 Agent 相同的本地执行器运行，
     * 因此工作区隔离、MCP/Skill/数据库工具和危险操作授权都不会绕过。
     */
    internal suspend fun createRealtimeAgentToolRuntime(
        sessionId: String
    ): RealtimeAgentToolRuntime? = withContext(Dispatchers.IO) {
        val session = sessionDao.getById(sessionId)
            ?.takeIf { it.sessionMode.equals("agent", ignoreCase = true) }
            ?: return@withContext null
        syncProjectDefaults(session)
        val generationController = LocalGenerationController()
        val workspaceRoot = appContext?.filesDir
            ?.let { LocalWorkspaceStorage.resolve(it, sessionId) }
        val sharedWorkspaceRoot = appContext?.filesDir
            ?.let { LocalWorkspaceStorage.resolveShared(it) }
        val pendingGeneratedImages = mutableListOf<Pair<String, List<LocalImageResult>>>()
        val localTools = LocalAgentToolExecutor(
            sessionId = sessionId,
            workspaceRoot = workspaceRoot,
            authorizationManager = localExecAuthorizationManager,
            onConfirmationRequired = { request ->
                emitExecConfirmation(request)
            },
            askUserQuestionManager = askUserQuestionManager,
            onAskUserQuestionRequired = { request ->
                emitAskUserQuestion(request)
            },
            pluginInstallConfirmationManager = pluginInstallConfirmationManager,
            onPluginInstallConfirmationRequired = { request ->
                emitPluginInstallConfirmation(request)
            },
            thinkingHistoryProvider = { limit ->
                kotlinx.coroutines.runBlocking(Dispatchers.IO) {
                    messageDao.listBySession(sessionId)
                    .asReversed()
                    .mapNotNull { message ->
                        val cardsJson = message.thinkingCards ?: return@mapNotNull null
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
            visionDescriber = { imageUrl, question ->
                kotlinx.coroutines.runBlocking {
                    describeImageViaQueue(
                        imageUrl = imageUrl,
                        question = question,
                        requestTag = sessionId,
                        shouldStop = generationController::isStopped
                    )
                }
            },
            generatedImagesSink = { prompt, images ->
                synchronized(pendingGeneratedImages) {
                    pendingGeneratedImages += prompt to images
                }
            },
            generationController = generationController,
            sharedWorkspaceRoot = sharedWorkspaceRoot,
            recallReader = recallReader
        )
        val dbTools = LocalDbToolExecutor(
            db = db,
            sessionId = sessionId,
            authorizationManager = localExecAuthorizationManager,
            onConfirmationRequired = { request ->
                emitExecConfirmation(request)
            },
            generationController = generationController,
            skillStorage = localSkillStorage
        )
        val mcpTools = localMcpRuntime.getOpenAiToolDefinitions()
            .ifEmpty { cachedMcpAgentTools }
        registerMcpToolsForToolset(mcpTools)
        val tools = filterDefinitionsForSession(
            sessionId = sessionId,
            definitions = (
                buildLocalAgentToolDefinitions(recallEnabled = session.longConversationEnabled && session.inheritCharacter) +
                    buildLocalSkillToolDefinitions() +
                    buildLocalDbToolDefinitions() +
                    mcpTools
                ).distinctBy { definition ->
                @Suppress("UNCHECKED_CAST")
                (definition["function"] as? Map<String, Any>)?.get("name")?.toString()
                    ?: definition["name"]?.toString()
                    ?: definition.toString()
            }
        ).filterNot { definition ->
            toolNameOf(definition) in setOf(com.nekobot.app.data.local.ai.TOOL_SEARCH, "agent_evidence_read")
        }

        RealtimeAgentToolRuntime(
            tools = tools,
            execute = { toolName, arguments ->
                when {
                    toolName in agentRecallToolIds && !sessionToolRegistry.isToolEnabled(sessionId, toolName) ->
                        mapOf("success" to false, "error" to "当前会话未启用此记忆回查工具")
                    parseMcpToolName(toolName) != null ->
                        localMcpRuntime.executeByFullName(toolName, arguments, sessionId)
                    toolName in localSkillToolIds -> executeLocalSkillTool(toolName, arguments)
                    toolName in localDbToolIds -> dbTools.execute(toolName, arguments)
                    toolName == "browser_use" -> executeLocalBrowserTool(sessionId, arguments)
                    else -> localTools.execute(toolName, arguments)
                }
            },
            persistGeneratedImages = { assistantMessageId ->
                val imageBatches = synchronized(pendingGeneratedImages) {
                    pendingGeneratedImages.toList().also { pendingGeneratedImages.clear() }
                }
                imageBatches.forEach { (prompt, images) ->
                    attachGeneratedImages(
                        sessionId = sessionId,
                        messageId = assistantMessageId,
                        prompt = prompt,
                        images = images
                    )
                }
            }
        )
    }

    /**
     * 使用 AIPipeline + 角色运行时的流式聊天。
     *
     * 与 [chat] 相比，此方法：
     * - 经过 7 阶段 Pipeline（附件→知识库→上下文→AI响应→结果组装）
     * - 启用角色运行时（SignalAnalyzer → ReactionPlanner → StateMachine）
     * - 注入 PromptStack 动态提示词（状态/关系/记忆/世界书）
     * - 自动记忆抽取（每 6 轮）
     *
     * 无角色的普通会话会回退到 [chat]；Agent 会话即使没有角色也进入 Pipeline，
     * 以产生并持久化进度卡片。
     *
     * @param sessionId 会话 ID
     * @param userMessage 用户消息
     * @param activeModel 激活的 AI 模型
     * @return RealtimeEvent 流
     */
    fun chatWithPipeline(
        sessionId: String,
        userMessage: String,
        activeModel: LocalAiModelEntity,
        attachments: List<Map<String, Any>> = emptyList(),
        batchedUserMessages: List<String> = emptyList(),
        persistUserMessage: Boolean = true,
        existingParentMessageId: String? = null,
        internalMetadata: Map<String, Any> = emptyMap(),
        assistantSource: String? = null,
        allowTools: Boolean = true,
        reasoningEffort: com.nekobot.app.data.model.ReasoningEffort = com.nekobot.app.data.model.ReasoningEffort.NONE,
        /**
         * 排队消息“立即发送”提供者：工具循环每轮模型调用前取出待注入的用户消息。
         * 取出的消息在此处持久化为 Room 用户消息，再以 user 角色注入模型上下文。
         */
        pendingUserMessages: (() -> List<String>)? = null,
        /**
         * 续跑（从中断检查点恢复）时沿用原 runId。
         *
         * 工具消息按 run_id 逐条落库，复用同一个 runId 才能让中断前后的轨迹属于同一轮，
         * 新开 runId 会把它们当成上一轮的残留清理掉。
         */
        agentRunIdOverride: String? = null,
        /**
         * swipes：把本轮回复写成**这条已存在的助手消息**的新候选，而不是新建一条消息。
         *
         * 同时作为历史截断点——上下文只取该消息之前的内容（不删除任何落库数据），
         * 因此「重新生成」不再销毁旧回复与后续历史。
         */
        variantTargetMessageId: String? = null
    ): Flow<RealtimeEvent> = flow {
        val generationController = LocalGenerationController()
        var agentForegroundStarted = false
        activeGenerations.put(sessionId, generationController)?.requestStop()
        // Cancel background extraction before building a fresh foreground request. Its
        // transaction has either committed already or leaves receipts unchanged for retry.
        val pendingExtraction = synchronized(companionExtractionJobs) {
            companionExtractionJobs.filterKeys { it.startsWith("${db.dbName}:$sessionId:") }.values.toList()
        }
        pendingExtraction.forEach { it.cancelAndJoin() }
        // 登记全局"生成中"状态：会话列表据此显示运行中竖条
        ServiceContainer.notifySessionGenerating(sessionId, true)
        try {
        // 标记当前会话，供二级 LLM 调用（AutoState/记忆）token 记账归属
        currentSessionId = sessionId
        val queueSession = sessionDao.getById(sessionId)
        val configuredQueue = if (queueSession?.sessionMode.equals("group", ignoreCase = true)) null
            else characterChatQueue(queueSession?.characterId)
        val activeModel = configuredQueue?.first() ?: activeModel

        // 0. 延迟回复批次中的消息逐条执行发送前钩子并保存；最后一条驱动本轮生成。
        val preparedUserBatch = if (persistUserMessage) {
            prepareUserMessageBatch(
                messages = batchedUserMessages + userMessage,
                beforeSend = { content ->
                    val hooked = runCatching {
                        ServiceContainer.pluginManager.runMessageBeforeSendHooks(sessionId, content)
                    }.getOrDefault(content)
                    // 本地 Hook：message.before_send（用户消息写入会话前触发）
                    if (content.isNotBlank()) {
                        runCatching {
                            hookExecutor.triggerEvent(
                                eventType = "message.before_send",
                                conversationId = sessionId,
                                characterId = queueSession?.characterId,
                                ctx = com.nekobot.app.data.local.ai.HookContext(userMessage = content)
                            )
                        }
                    }
                    hooked
                },
                persist = { content -> addMessage(sessionId, "user", content) }
            )
        } else {
            PreparedUserMessageBatch(listOf(userMessage), emptyList())
        }
        val outgoingMessage = preparedUserBatch.latestOutgoingMessage ?: userMessage

        // 1. 按用户发送顺序逐条保存，保留多气泡语义；最后一条作为回复锚点。
        val savedUserMessages = preparedUserBatch.savedMessages
        val savedUserMessage = preparedUserBatch.latestSavedMessage
        val parentMessageId = savedUserMessage?.id ?: existingParentMessageId

        val session = sessionDao.getById(sessionId) ?: run {
            emit(RealtimeEvent.Error("会话不存在"))
            emit(RealtimeEvent.StreamEnd(sessionId))
            return@flow
        }
        syncProjectDefaults(session)
        if (session.longConversationEnabled) ensureLongConversationBoundary(sessionId)

        if (
            session.sessionMode.equals("agent", ignoreCase = true) &&
            userMessage.trim().equals("/yolo", ignoreCase = true)
        ) {
            if (session.companionMode) {
                val reply = addAssistantMessage(sessionId = sessionId,
                    content = "单会话角色不提供 YOLO 命令执行模式。", model = LOCAL_COMMAND_MODEL)
                localCommandCompletionEvents(sessionId, reply).forEach { emit(it) }
                return@flow
            }
            enableYoloAndResolvePending(sessionId)
            val reply = addAssistantMessage(
                sessionId = sessionId,
                content = "已开启 YOLO 模式：本会话内命令无需授权即可执行，高风险黑名单命令仍会被阻止。",
                model = LOCAL_COMMAND_MODEL
            )
            localCommandCompletionEvents(sessionId, reply).forEach { emit(it) }
            return@flow
        }

        // /goal、/spec 命令可能以合成用户指令接管本轮消息（命令原文不进入模型上下文）。
        // 钩子改写后的文本才进入模型上下文；命令解析仍用用户原文。
        var effectiveUserMessage = outgoingMessage

        if (persistUserMessage) LocalSlashCommands.parse(userMessage)?.let { command ->
            val commandParentId = parentMessageId ?: java.util.UUID.randomUUID().toString()

            // /goal、/spec 是 Agent 会话目标命令：先更新会话持久状态。
            // Reply → 返回本地说明并结束本轮；Kickoff → 用合成指令接管本轮用户消息，
            // fall through 进入 AI 管线立即驱动 Agent（命令原文已被 isLocalCommandMessage 过滤）。
            val kickoffInstruction = if (
                command.action == LocalCommandAction.GOAL ||
                command.action == LocalCommandAction.SPEC
            ) {
                when (
                    val outcome = handleAgentSessionCommand(
                        session = session,
                        command = command,
                        onStateEvent = { emit(it) }
                    )
                ) {
                    is AgentSessionCommandOutcome.Reply -> {
                        val reply = addAssistantMessage(
                            sessionId = sessionId,
                            content = outcome.content,
                            model = LOCAL_COMMAND_MODEL
                        )
                        localCommandCompletionEvents(sessionId, reply).forEach { emit(it) }
                        return@flow
                    }
                    is AgentSessionCommandOutcome.Kickoff -> outcome.instruction
                }
            } else {
                null
            }
            if (kickoffInstruction != null) {
                effectiveUserMessage = kickoffInstruction
            } else {
                if (
                    command.action == LocalCommandAction.JM_RANK ||
                    command.action == LocalCommandAction.JM_DOWNLOAD ||
                    command.action == LocalCommandAction.JM_SEARCH ||
                    // 插件脚本可通过 chat.progress 自行上报步骤，同样需要实时推送。
                    command.action == LocalCommandAction.PLUGIN
                ) {
                    // Room 持久化不会在命令执行期间自动刷新 ChatViewModel。
                    // 用 channelFlow 把并发封面/章节任务与插件脚本上报的卡片安全地实时推给聊天界面。
                    channelFlow {
                        val reply = executeLocalSlashCommand(
                            session = session,
                            activeModel = activeModel,
                            command = command,
                            parentMessageId = commandParentId,
                            onProgress = { card ->
                                send(RealtimeEvent.ThinkingCardUpdate(card))
                            }
                        )
                        localCommandCompletionEvents(sessionId, reply).forEach { send(it) }
                    }.collect { event -> emit(event) }
                } else {
                    val reply = executeLocalSlashCommand(
                        session = session,
                        activeModel = activeModel,
                        command = command,
                        parentMessageId = commandParentId
                    )
                    localCommandCompletionEvents(sessionId, reply).forEach { emit(it) }
                }
                return@flow
            }
        }

        // 群聊会话没有单一 character_id：按 group_config 调度一个或多个角色，
        // 每个角色使用自己的 CharacterRuntime/角色卡执行同一条共享消息历史。
        val maxContextTokens = activeModel.maxContextLength
            ?.takeIf { it > 0 }
            ?: DEFAULT_AGENT_CONTEXT_TOKENS
        // 压缩会重写摘要边界：只在普通的新一轮请求前执行。
        // 续跑要沿用中断检查点、重新生成有自己的历史截断点、持久化关闭的内部轮次不涉及用户历史。
        if (
            session.sessionMode.equals("agent", ignoreCase = true) && !session.usesFusedCompanionMemory() &&
            agentRunIdOverride == null &&
            variantTargetMessageId == null &&
            persistUserMessage &&
            needsAgentContextCompression(sessionId, maxContextTokens)
        ) {
            emit(
                RealtimeEvent.ContextCompressionStatus(
                    sessionId = sessionId,
                    inProgress = true,
                    // 锚点：自动压缩由刚发送的用户消息触发，提示跟随该气泡。
                    anchorContent = savedUserMessage?.content ?: effectiveUserMessage
                )
            )
            val compression = compressAgentContext(
                sessionId = sessionId,
                keepRecent = 10,
                maxContextTokens = maxContextTokens,
                automatic = true,
                // 本轮用户消息刚落库，属于边界之后的新消息，不参与摘要。
                protectedMessageIds = preparedUserBatch.protectedMessageIds
            )
            emit(
                RealtimeEvent.ContextCompressionStatus(
                    sessionId = sessionId,
                    inProgress = false,
                    compressed = compression.compressed
                )
            )
            compression.errorMessage?.let { message ->
                emit(
                    RealtimeEvent.Error(
                        message = "Agent 上下文压缩失败：$message",
                        sessionId = sessionId,
                        completesForeground = false
                    )
                )
            }
        }

        if (session.sessionMode.equals("group", ignoreCase = true)) {
            chatGroupWithPipeline(
                session = session,
                userMessage = effectiveUserMessage,
                activeModel = activeModel,
                attachments = attachments,
                parentMessageId = parentMessageId ?: java.util.UUID.randomUUID().toString(),
                generationController = generationController,
                reasoningEffort = reasoningEffort
            ).collect { emit(it) }
            return@flow
        }

        val character = session.characterId?.let { characterDao.getById(it) }

        // 普通无角色会话沿用旧流程；Agent 无角色会话需要进入 Pipeline 产生进度卡片。
        // 图片附件必须经过 Pipeline 的附件解析与视觉描述阶段；普通无角色会话也不能回退旧聊天链路。
        if (
            persistUserMessage &&
            !shouldUseLocalPipeline(session.sessionMode, character != null, attachments.isNotEmpty())
        ) {
            // 回退时需删除刚保存的用户消息（chat 会重新保存）
            messageDao.listBySession(sessionId).lastOrNull { it.role == "user" }?.let {
                messageDao.deleteById(it.id)
            }
            chat(sessionId, effectiveUserMessage, activeModel, reasoningEffort).collect { emit(it) }
            return@flow
        }

        if (allowTools && session.sessionMode.equals("agent", ignoreCase = true)) {
            appContext?.let { context ->
                agentForegroundStarted = AgentForegroundService.acquire(context, sessionId)
                if (!agentForegroundStarted) throw CancellationException(
                    context.getString(R.string.agent_foreground_timed_out)
                )
            }
        }

        var agentRunGeneration = 1
        val agentRunId = if (
            allowTools &&
            assistantSource == null &&
            session.sessionMode.equals("agent", ignoreCase = true) &&
            !parentMessageId.isNullOrBlank()
        ) {
            val runId = agentRunIdOverride ?: UUID.randomUUID().toString()
            val now = nowIso()
            val resuming = agentRunIdOverride != null
            val historyDao = db.agentRunHistoryDao()
            val previousRun = if (resuming) agentRunDao.getBySession(sessionId)?.takeIf { it.runId == runId } else null
            val previousRoot = if (resuming) historyDao.root(runId) else null
            // 旧任务没有根任务记录：继续旧恢复路径，不凭空升级为新存储格式。
            val legacyResume = resuming && previousRun != null && previousRun.storageFormat == 0 && previousRoot == null
            agentRunGeneration = if (resuming) {
                maxOf(previousRun?.recoveryGeneration ?: 0, previousRoot?.generation ?: 0) + 1
            } else {
                1
            }
            val resumedToolCalls = if (resuming) agentToolMessageDao.countByRun(sessionId, runId) else 0
            db.withTransaction {
                agentRunDao.upsert(
                    LocalAgentRunEntity(
                        sessionId = sessionId,
                        runId = runId,
                        userMessageId = parentMessageId,
                        prompt = effectiveUserMessage,
                        attachmentsJson = attachments.takeIf { it.isNotEmpty() }
                            ?.let(gson::toJson),
                        status = AgentRunStatus.RUNNING,
                        stage = AgentRunStage.PREPARING,
                        checkpointHistory = null,
                        completedToolCalls = resumedToolCalls,
                        lastToolName = null,
                        lastError = null,
                        assistantMessageId = null,
                        createdAt = now,
                        updatedAt = now,
                        recoveryGeneration = agentRunGeneration,
                        storageFormat = if (legacyResume) {
                            AgentHarnessStorageFormat.LEGACY
                        } else {
                            AgentHarnessStorageFormat.CURRENT
                        }
                    )
                )
                if (!legacyResume) {
                    RoomAgentRunHistoryWriter(db).startRoot(
                        rootRunId = runId,
                        sessionId = sessionId,
                        generation = agentRunGeneration,
                        now = System.currentTimeMillis(),
                        resumed = resuming
                    )
                }
            }
            runId
        } else {
            null
        }

        // 2. Agent 是通用工具会话，不注入角色世界书；无角色时也不能加载全部公共世界书。
        //    开启「继承完整角色能力」的 Agent 会话例外——此时按角色会话处理。
        val worldBookEntries = if (shouldInjectWorldBooks(session.sessionMode, session.inheritCharacter)) {
            loadWorldBookEntries(session.characterId)
        } else {
            emptyList()
        }

        // 3. 使用成员变量（跨轮次保持 turnCounters 状态）
        val runtime = character?.let { characterRuntime }

        val identity = character?.let {
            com.nekobot.app.data.local.ai.CharacterIdentity(
                characterId = it.id,
                targetId = "local-user",
                scopeId = sessionId,
                relationshipTargetId = sessionRelationshipTargetId(sessionId),
                channel = "local"
            )
        }

        // 4. 构建回调（传入故障转移备选队列：同 purpose 其他启用模型 + 持久化协调器）
        val routePlan = configuredQueue?.let { RoutedChatPlan(it) } ?: routedChatPlan(
            sessionId = sessionId,
            prompt = effectiveUserMessage,
            attachments = attachments,
            sessionModeOverride = session.sessionMode
        )
        val failoverQueue = routePlan.models.filter { it.id != activeModel.id }
        // 排队消息注入：取出即持久化为用户消息，保证“继续”恢复时上下文完整
        val pendingUserMessageProvider: (() -> List<String>)? = pendingUserMessages?.let { provider ->
            {
                val drained = provider().filter(String::isNotBlank)
                if (drained.isEmpty()) {
                    emptyList()
                } else {
                    runCatching {
                        kotlinx.coroutines.runBlocking(Dispatchers.IO) {
                            drained.forEach { content -> addMessage(sessionId, "user", content) }
                        }
                    }.onFailure { error ->
                        com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_repo_persist_queued_msg_failed, error.message)
                    }
                    drained
                }
            }
        }
        val callbacks = com.nekobot.app.data.local.ai.LocalPipelineCallbacks(
            db, aiClient, activeModel, session, character, worldBookEntries, runtime, identity,
            summarizeCompanionMemory = { messageId, limit -> summarizeCompanionMemoryNow(sessionId, messageId, limit) },
            companionStatePrompt = { companionRelationship.context(sessionId) },
            onCompanionTurnCompleted = {
                ServiceContainer.applicationScope.launch(Dispatchers.IO) { com.nekobot.app.data.local.ai.CompanionExamplesStore(db).afterChat(sessionId) }
                companionRelationship.afterChat(sessionId)
            },
            parentMessageId = parentMessageId,
            variantTargetMessageId = variantTargetMessageId,
            appendVariantThroughRepository = { id, content, reasoning, model, input, output, duration ->
                appendMessageVariant(id, content, reasoning, model, input, output, duration)
            },
            assistantSource = assistantSource,
            knowledgeSearcher = { query ->
                kotlinx.coroutines.runBlocking {
                    knowledgeManager.searchPrompt(
                        query = query,
                        sessionId = sessionId,
                        characterId = character?.id
                    )
                }
            },
            onTokenRecorded = { sid, messageId, model, actualModel, input, output, ts, purpose, estimated, durationMs, ttftMs, provider, inputPrice, outputPrice, cachedInput, cacheWrite, cacheReadPrice, cacheWritePrice ->
                appendTokenUsageRecord(
                    sid, model, actualModel, input, output, ts,
                    purpose = purpose,
                    estimated = estimated,
                    messageId = messageId,
                    durationMs = durationMs,
                    ttftMs = ttftMs,
                    provider = provider,
                    inputPricePerMillion = inputPrice,
                    outputPricePerMillion = outputPrice,
                    cachedInputTokens = cachedInput,
                    cacheWriteTokens = cacheWrite,
                    cacheReadPricePerMillion = cacheReadPrice,
                    cacheWritePricePerMillion = cacheWritePrice
                )
            },
            onRoutingCompleted = { model, usage, durationMs, ttftMs, success, failureReason ->
                updateRoutingDecision(
                    logId = routePlan.routingDecisionId,
                    actualCostUsd = actualCostUsd(model, usage),
                    actualDurationMs = durationMs?.toLong() ?: 0L,
                    actualTtftMs = ttftMs?.toLong() ?: durationMs?.toLong() ?: 0L,
                    success = success,
                    failureReason = failureReason
                )
            },
            onThinkingCardUpdate = { card ->
                // 持久化进度卡片到父用户消息：按卡片 id 合并写，主 Agent 卡与各子代理卡共存。
                kotlinx.coroutines.runBlocking {
                    persistAgentProgressCard(sessionId, card)
                }
            },
            onSubagentThinkingCard = { card ->
                // 子代理进度卡片同样持久化：退出会话重进后仍能看到（挂在委派轮的用户消息下）。
                kotlinx.coroutines.runBlocking {
                    persistAgentProgressCard(sessionId, card)
                }
            },
            workspaceRoot = appContext?.filesDir
                ?.let { LocalWorkspaceStorage.resolve(it, sessionId) },
            sharedWorkspaceRoot = appContext?.filesDir
                ?.let { LocalWorkspaceStorage.resolveShared(it) },
            execAuthorizationManager = localExecAuthorizationManager,
            mcpToolExecutor = { toolName, args ->
                localMcpRuntime.executeByFullName(toolName, args, session.id)
            },
                skillToolExecutor = ::executeLocalSkillTool,
                skillStorage = localSkillStorage,
                browserToolExecutor = { args -> executeLocalBrowserTool(session.id, args) },
                failoverQueue = failoverQueue,
                strictCharacterQueue = configuredQueue != null,
                coordinator = failoverCoordinator,
                hookExecutor = hookExecutor,
            visionDescriber = { imageUrl, question ->
                describeImageViaQueue(
                    imageUrl = imageUrl,
                    question = question,
                    requestTag = sessionId,
                    shouldStop = { generationController.isStopped }
                )
            },
            generationController = generationController,
            agentRunId = agentRunId,
            agentRunGeneration = agentRunGeneration,
            reasoningEffort = reasoningEffort,
            pendingUserMessageProvider = pendingUserMessageProvider,
            execConfirmationEmitter = { request -> emitExecConfirmation(request) },
            askUserQuestionManager = askUserQuestionManager,
            askUserQuestionEmitter = { request -> emitAskUserQuestion(request) },
            pluginInstallConfirmationManager = pluginInstallConfirmationManager,
            pluginInstallConfirmationEmitter = { request -> emitPluginInstallConfirmation(request) },
            mcpToolDefinitions = if (session.companionMode) emptyList() else prepareMcpAgentTools(),
            liveToolDefinitionsProvider = {
                buildSessionAgentToolDefinitions(
                    sessionId = sessionId,
                    mcpTools = if (session.companionMode) emptyList() else localMcpRuntime.getOpenAiToolDefinitions(),
                    recallEnabled = session.longConversationEnabled && session.inheritCharacter
                )
            },
            toolAvailability = { toolName ->
                if (parseMcpToolName(toolName) != null) {
                    localMcpRuntime.getOpenAiToolDefinitions().any { definition ->
                        toolNameOf(definition) == toolName
                    }
                } else {
                    true
                }
            },
            sessionToolFilter = { definitions -> filterDefinitionsForSession(sessionId, definitions) },
            // 父运行结束后，后台子代理的进度卡片经唤醒事件流继续送达聊天界面。
            backgroundEventForwarder = { event ->
                _agentWakeEvents.tryEmit(reattachWakeUpSession(sessionId, event))
            },
            recallReader = recallReader,
            isSessionToolEnabled = { toolName -> sessionToolRegistry.isToolEnabled(sessionId, toolName) },
            backgroundTaskScope = subagentScope
        )
        // Agent 工具会话共享根任务预算账本：子/孙任务、重试与后台任务都从同一账本扣减。
        // 同进程续跑复用原账本；重启后找不到旧账本时由账本标记"预算未知"，暂停而不发放新额度。
        if (allowTools && session.sessionMode.equals("agent", ignoreCase = true)) {
            val runBudget = com.nekobot.app.data.local.ai.resolveAgentRunBudget()
            val budgetJournal = com.nekobot.app.data.local.ai.RoomAgentBudgetJournal(db)
            val hasRootRun = agentRunId?.let { db.agentRunHistoryDao().root(it) != null } == true
            val journalForRun = budgetJournal.takeIf { hasRootRun }
            callbacks.runBudgetLedger = if (agentRunIdOverride != null) {
                val restored = kotlinx.coroutines.runBlocking {
                    db.agentRunHistoryDao().budgetRecords(agentRunIdOverride)
                        .map { it.toPersistedRecord() }
                }
                com.nekobot.app.data.local.ai.AgentRunBudgetRegistry.resume(
                    runId = agentRunIdOverride,
                    budget = runBudget,
                    restored = restored,
                    journal = journalForRun
                )
            } else {
                com.nekobot.app.data.local.ai.AgentRunBudgetRegistry.start(
                    runId = agentRunId.orEmpty(),
                    budget = runBudget,
                    journal = journalForRun
                )
            }
            // M3：写操作回执。恢复时先把旧代次的 PREPARED 作废、RUNNING 标为未知，
            // 让分派层拦截相同意图的自动重放。
            if (hasRootRun && agentRunId != null) {
                val operationController = com.nekobot.app.data.local.ai.AgentOperationController(
                    scope = com.nekobot.app.data.local.ai.AgentOperationScope(
                        sessionId = sessionId,
                        rootRunId = agentRunId,
                        taskId = agentRunId,
                        generation = agentRunGeneration
                    ),
                    journal = com.nekobot.app.data.local.ai.RoomAgentOperationJournal(db)
                )
                operationController.recoverStale()
                callbacks.runOperationController = operationController

                // M4：验收契约按根任务持久化；环境只读工作区，验证不触发工具或模型调用。
                val acceptance = AgentTaskAcceptanceController(
                    scope = AgentTaskScope(
                        sessionId = sessionId,
                        rootRunId = agentRunId,
                        taskId = agentRunId,
                        generation = agentRunGeneration
                    ),
                    environment = WorkspaceTaskVerificationEnvironment(
                        workspaceRoot = appContext?.filesDir
                            ?.let { LocalWorkspaceStorage.resolve(it, sessionId) },
                        sharedWorkspaceRoot = appContext?.filesDir
                            ?.let { LocalWorkspaceStorage.resolveShared(it) }
                    ),
                    store = RoomAgentTaskContractStore(db),
                    operationController = operationController
                )
                acceptance.ensureContract(effectiveUserMessage)
                callbacks.runTaskAcceptance = acceptance
                callbacks.runProgressMonitor = ProgressMonitor()
            }
        }

        // 5. 构建上下文（含会话级配置：剧情模式、禁用注入项、自动状态间隔等）
        val disabledKeys = session.disabledPromptKeys
            ?.split(",")
            ?.filter { it.isNotBlank() }
            ?: emptyList()
        val chatRequest = com.nekobot.app.data.local.ai.ChatRequest.forLocal(
            sessionId = sessionId,
            content = effectiveUserMessage,
            userId = "local-user",
            attachments = attachments,
            metadata = buildMap {
                put("session_mode", session.sessionMode)
                if (!session.companionMode && !session.companionMode && session.plotMode) put("plot_mode", true)
                if (session.plotRealTimeSync) put("plot_realtime_sync", true)
                if (session.inheritCharacter) put(META_INHERIT_CHARACTER, true)
                put("auto_state_interval", session.autoStateInterval)
                put("reasoning_effort", reasoningEffort.wireValue)
                if (disabledKeys.isNotEmpty()) put("disabled_prompt_keys", disabledKeys)
                // senderName 是 AI 扮演的角色名；userPersona 是本会话玩家身份描述（含姓名/背景）。
                // 单会话通过用户画像记忆认识对方；普通会话继续使用玩家资料。
                session.senderName?.takeIf { it.isNotBlank() }?.let { put("sender_name", it) }
                if (!session.companionMode) session.userPersona?.takeIf { it.isNotBlank() }?.let { put("user_persona", it) }
                putAll(internalMetadata)
            }
        )
        val ctx = com.nekobot.app.data.local.ai.PipelineContext(chatRequest)
        ctx.stopRequested = { generationController.isStopped }
        ctx.metadata["session_mode"] = session.sessionMode
        if (session.inheritCharacter) ctx.metadata[META_INHERIT_CHARACTER] = true
        ctx.metadata.putAll(internalMetadata)
        if (character != null && session.sessionMode == "character" && !session.companionMode &&
            !TemporarySession.isTemporary(sessionId) && internalMetadata["is_heartbeat"] != true) {
            ctx.sceneTurn = scenes.beforeTurn(sessionId, variantTargetMessageId)?.let {
                com.nekobot.app.data.local.ai.SceneTurn(it)
            }
        }
        if (!session.companionMode && session.sessionMode.equals("agent", ignoreCase = true)) {
            val promptLanguage = appContext?.let {
                LocaleHelper.getEffectiveLocale(it, ServiceContainer.prefs.language).language
            } ?: Locale.getDefault().language
            // /goal、/spec 命令可能在命令拦截阶段刚写入会话状态（如 /spec 立即起草），
            // 重新读取会话实体，确保注入的是最新持久化的目标与规格任务。
            val promptSession = sessionDao.getById(sessionId) ?: session
            ctx.promptStack.addLocalAgentBasePrompt(promptLanguage)
            ctx.promptStack.addAgentImageCapabilityPrompt(
                supportsVision = activeModel.purpose.equals("chat", ignoreCase = true) && activeModel.supportsVision,
                language = promptLanguage
            )
            // 继承角色能力时补一段「角色身份 + Agent 能力」的衔接说明，
            // 避免角色卡（"你就是 X"）与 Agent 核心规则（"你是通用智能体"）互相打架。
            if (inheritsCharacter(session.sessionMode, session.inheritCharacter)) {
                ctx.promptStack.addCharacterInheritanceBridgePrompt(promptLanguage)
            }
            // 环境信息（时间/时区/设备/工作区布局）：Agent 模式没有角色模式的实时时间注入。
            ctx.promptStack.addAgentEnvPrompt(
                deviceSummary = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}，" +
                    "Android ${android.os.Build.VERSION.RELEASE}（API ${android.os.Build.VERSION.SDK_INT}）",
                language = promptLanguage,
                includeClock = !session.companionMode
            )
            ctx.promptStack.addAgentTodosPrompt(
                com.nekobot.app.data.model.AgentTodo.fromJsonList(promptSession.agentTodos)
            )
            ctx.promptStack.addAgentGoalPrompt(promptSession.agentGoal)
            ctx.promptStack.addAgentSpecPrompt(
                com.nekobot.app.data.model.AgentSessionSpec.fromJson(promptSession.agentSpec)
            )
            // 工作集说明：同一工作集的会话共用一个工作区，说明作为共同背景注入
            workspaceSetPromptNote(promptSession)?.let { (setName, note) ->
                ctx.promptStack.addWorkspaceSetPrompt(setName, note)
            }
            // 临时会话不使用全局 Agent 记忆：既不读取，也不注入。
            val temporarySession = TemporarySession.isTemporary(session)
            val globalAgentMemory = if (temporarySession || session.usesCompanionMemory()) "" else runCatching { ServiceContainer.globalAgentMemory.read().content }
                .onFailure {
                    com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_repo_read_global_memory_failed, it.message)
                }
                .getOrDefault("")
            // 按当前用户消息检索相关小节，而不是每轮注入整份长期记忆。
            if (!temporarySession) {
                ctx.promptStack.addGlobalAgentMemory(globalAgentMemory, query = effectiveUserMessage)
            }
            val skillsPrompt = buildEnabledSkillsPrompt()
            if (skillsPrompt.isNotBlank()) {
                ctx.promptStack.add(
                    key = "skills.available",
                    content = skillsPrompt,
                    priority = com.nekobot.app.data.local.ai.PromptStack.Priority.TOOL_INSTRUCTIONS,
                    scope = "global"
                )
            }
            // 工作区根目录 AGENTS.md：每轮对话开始前检查，存在则注入提示词，指导 Agent 行为。
            // 对齐 DSH / Claude Code 约定：会话工作区根目录的 AGENTS.md（不区分大小写）作为
            // 项目级行为指导自动生效。它属于用户维护的补充指引，优先级置于核心规则与动态工具
            // 说明之间，不能覆盖 agent.core / 安全策略 / 当前用户请求，冲突时以更高优先级信息为准。
            val agentsGuideline = runCatching {
                localWorkspaceRoot(sessionId)
                    ?.listFiles()
                    ?.firstOrNull { it.isFile && it.name.equals("AGENTS.md", ignoreCase = true) }
                    ?.let { file -> file.readText() }
                    ?.takeIf { it.isNotBlank() }
            }.getOrNull()
            if (agentsGuideline != null) {
                ctx.promptStack.add(
                    key = "agent.workspace_instructions",
                    content = agentsGuideline,
                    priority = com.nekobot.app.data.local.ai.PromptStack.Priority.AGENT_MEMORY,
                    scope = "turn"
                )
            }
        }
        var currentPlotNode: com.nekobot.app.data.local.ai.PlotNode? = null

        // 多候选状态追踪：记录本轮开始前的角色状态/关系/记忆基线；重抽候选时先恢复到基线再生成，
        // 避免 StateMachine / AutoState / review 增量叠加上一版候选的结果。
        val variantTrackEnabled = character != null && !session.companionMode && !session.usesFusedCompanionMemory()
        val preTurnRelTargetId = sessionRelationshipTargetId(sessionId)
        var preTurnCharStateJson: String? = null
        var preTurnRelStateJson: String? = null
        var preTurnMemories: Map<String, com.nekobot.app.data.local.db.LocalCharacterMemoryEntity> = emptyMap()
        val isVariantRegenerateTurn = variantTargetMessageId != null
        var regeneratePlotParentNodeId: String? = null
        if (variantTrackEnabled && character != null) {
            val currentTargetEntity = variantTargetMessageId?.let { messageDao.getById(it) }
            val currentSelectedBundle = if (currentTargetEntity != null) {
                messageVariantDao.getByIndex(currentTargetEntity.id, currentTargetEntity.variantIndex)
                    ?.let { v -> VariantStateBundle.fromJsonOrNull(v.stateBundleJson) }
            } else null
            val siblingBundles = if (variantTargetMessageId != null) {
                messageVariantDao.listByMessage(variantTargetMessageId).mapNotNull { v ->
                    VariantStateBundle.fromJsonOrNull(v.stateBundleJson)
                }
            } else emptyList()
            val baselineBundle = currentSelectedBundle?.takeIf {
                it.preCharacterStateJson != null || it.preRelationshipStateJson != null
            } ?: siblingBundles.firstOrNull { it.preCharacterStateJson != null || it.preRelationshipStateJson != null }

            if (isVariantRegenerateTurn && baselineBundle != null &&
                (baselineBundle.preCharacterStateJson != null || baselineBundle.preRelationshipStateJson != null)
            ) {
                baselineBundle.preCharacterStateJson?.let { preJson ->
                    parseCharacterStateOrNull(preJson)?.let { st ->
                        LocalCharacterStateRepository(db.characterStateDao()).save(st.copy(scopeId = sessionId, updatedAt = java.time.Instant.now().toString()))
                    }
                }
                baselineBundle.preRelationshipStateJson?.let { preRel ->
                    parseRelationshipOrNull(preRel)?.let { rel ->
                        LocalRelationshipRepository(db.relationshipDao()).save(rel.copy(characterId = character.id, targetId = preTurnRelTargetId, updatedAt = java.time.Instant.now().toString()))
                    }
                }
            }
            preTurnCharStateJson = baselineBundle?.preCharacterStateJson
                ?: db.characterStateDao().get(character.id, sessionId)?.dataJson
            preTurnRelStateJson = baselineBundle?.preRelationshipStateJson
                ?: db.relationshipDao().get(character.id, preTurnRelTargetId)?.dataJson
            preTurnMemories = db.memoryDao().listByCharacter(character.id).associateBy { it.id }

            if (isVariantRegenerateTurn && session.plotMode) {
                mutateActivePlotGraph { manager ->
                    val targetNode = currentSelectedBundle?.plotNodeId?.let(manager::getNode)
                        ?.takeIf { it.conversationId == sessionId }
                        ?: currentTargetEntity?.content?.let { content ->
                            manager.findNodeByAssistantMessage(sessionId, content)
                        }
                    regeneratePlotParentNodeId = targetNode?.parentNodeId
                }
            }
        }

        // 标记剧情模式（管线层使用）
        if (!session.companionMode && !session.companionMode && session.plotMode) {
            ctx.metadata["plot_mode"] = true
        }
        // 禁用列表也同步到 ctx.metadata（供 phasePrepareContext 的管线栈使用）
        if (disabledKeys.isNotEmpty()) {
            ctx.metadata["disabled_prompt_keys"] = disabledKeys
        }
        // auto_state_interval 同步到 ctx.metadata（供 AutoState 读取）
        ctx.metadata["auto_state_interval"] = session.autoStateInterval
        // senderName（角色名）/ userPersona（玩家身份描述）同步到 ctx.metadata。
        // AIPipeline 读 user_persona 注入 PromptStack；AutoMemory 读 user_persona 识别玩家姓名。
        session.senderName?.takeIf { it.isNotBlank() }?.let { ctx.metadata["sender_name"] = it }
        if (!session.companionMode) session.userPersona?.takeIf { it.isNotBlank() }?.let { ctx.metadata["user_persona"] = it }

        // 单会话角色从实际相处形成习惯，不再注入旧会话自定义提示词；旧值保留。
        val customPromptsRaw = session.customPrompts
        if (!session.companionMode && character != null && !customPromptsRaw.isNullOrBlank()) {
            try {
                val type = object : com.google.gson.reflect.TypeToken<List<Map<String, Any>>>() {}.type
                @Suppress("UNCHECKED_CAST")
                val customPrompts = gson.fromJson<List<Map<String, Any>>>(customPromptsRaw, type) ?: emptyList()
                ctx.metadata["custom_prompts"] = customPrompts
            } catch (e: Exception) {
                com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_repo_parse_custom_prompt_failed, e.message)
            }
        }

        // === life_sim 懒触发（对齐原仓库静默心跳）===
        // plot_mode + plot_realtime_sync 开启且非 agent 模式时，
        // 检查距离上次 life_sim 生成的时间，超过阈值则补生成一次写入 MemoryFS。
        // CharacterRuntime.beforeTurn 会从 MemoryFS 读取 life_sim 注入到 prompt。
        // 后台定时触发（WorkManager 静默心跳）走同一个 [runLifeSimIfDue]。
        if (lifeSimEligible(session) && character != null) {
            try {
                runLifeSimIfDue(session, character, activeModel)
            } catch (e: Exception) {
                com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_repo_life_sim_lazy_error, e.message, throwable = e)
            }
        }

        // 6. 执行 Pipeline + 转发流式事件
        try {
            // 在单独协程中执行 Pipeline，同时从 Channel 转发事件到 Flow
            kotlinx.coroutines.coroutineScope {
                // HookExecutor 事件由 ChatViewModel 直接收集（独立于 localChatJob），
                // 避免阻塞 coroutineScope 导致下一次聊天被取消时报 "StandaloneCoroutine was cancelled"
                val pipelineJob = launch {
                    try {
                        val progressReporter = if (
                            session.sessionMode.equals("agent", ignoreCase = true)
                        ) {
                            callbacks.getProgressReporter(ctx).also { it.onPreparingStart(ctx) }
                        } else {
                            null
                        }
                        val tools = if (allowTools && session.sessionMode.equals("agent", ignoreCase = true)) {
                            buildSessionAgentToolDefinitions(
                                sessionId = sessionId,
                                mcpTools = if (session.companionMode) emptyList() else prepareMcpAgentTools(),
                                recallEnabled = session.longConversationEnabled && session.inheritCharacter
                            )
                        } else {
                            emptyList()
                        }
                        com.nekobot.app.data.local.ai.aiPipeline.process(
                            ctx = ctx,
                            callbacks = callbacks,
                            tools = tools,
                            // Agent 单轮工具调用次数上限，可在 设置 → Agent 设置 中调整
                            maxToolIterations = com.nekobot.app.ServiceContainer.prefs.agentMaxToolCalls,
                            // Pipeline 的字符窗口只作最后的防护；Agent 自动压缩的触发
                            // 已使用模型配置的 token 上限，避免过早压缩历史。
                            maxContextChars = maxContextTokens,
                            progressReporter = progressReporter
                        )
                    } finally {
                        callbacks.eventChannel.close()
                    }
                }
                // 从 Channel 转发事件（在当前协程上下文中 emit，不跨协程）
                for (event in callbacks.eventChannel) {
                    emit(event)
                }
                pipelineJob.join()
            }

            ctx.sceneTurn?.let { turn ->
                if (!generationController.isStopped && ctx.error == null && !ctx.stoppedPrematurely &&
                    ctx.finalContent.isNotBlank() && ctx.characterTurn != null) {
                    try {
                        scenes.record(sessionId, turn)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        LocalLogger.w(TAG, R.string.scene_save_failed)
                    }
                }
            }

            // 会话自动命名：单会话角色保持姓名，不额外请求模型。
            if (
                !session.companionMode && !generationController.isStopped &&
                ctx.finalContent.isNotBlank() &&
                !ctx.metadata.containsKey("is_heartbeat")
            ) {
                try {
                    val latestSession = sessionDao.getById(sessionId)
                    val latestMessages = listAiContextMessages(sessionId)
                    if (latestSession != null && latestMessages.isNotEmpty()) {
                        val charName = character?.name ?: latestSession.characterName ?: ""
                        val charDesc = character?.description ?: ""
                        val newName = sessionNameGenerator.tryAutoName(
                            session = latestSession,
                            messages = latestMessages,
                            characterName = charName,
                            characterDescription = charDesc,
                            characterTags = character?.tags.orEmpty(),
                            characterScenario = character?.scenario.orEmpty()
                        )
                        if (newName != null) {
                            // 持久化新名称到 DB
                            sessionDao.updateName(sessionId, newName, com.nekobot.app.data.local.LocalRepository.nowIsoStatic())
                            // 通知 UI 刷新
                            emit(RealtimeEvent.SessionRenamed(sessionId, newName))
                            com.nekobot.app.data.local.LocalLogger.i(TAG, R.string.log_repo_session_autonamed, sessionId, newName)
                        }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_repo_session_autoname_failed2, e.message, throwable = e)
                }
            }
            // Agent 会话的长期记忆：角色会话由 CharacterRuntime 抽取，Agent 会话此前完全没有，
            // 这里在回合结束后异步补一次（开关见 设置 → Agent 设置 → 自动长期记忆）。
            if (
                session.sessionMode.equals("agent", ignoreCase = true) && !session.usesFusedCompanionMemory() &&
                !generationController.isStopped &&
                ctx.finalContent.isNotBlank() &&
                (session.usesCompanionMemory() || !ctx.metadata.containsKey("is_heartbeat"))
            ) {
                scheduleAgentMemoryExtraction(
                    sessionId = sessionId,
                    userMessage = effectiveUserMessage,
                    assistantMessage = ctx.finalContent
                )
            }

            // Agent 技能的自动沉淀：与长期记忆同一时机，但只沉淀"怎么做事"的可复用流程，
            // 按工具调用计数（或用户明确要求）触发后台审查（开关见 设置 → Agent 设置 → 自动总结 Skill）。
            if (
                session.sessionMode.equals("agent", ignoreCase = true) &&
                !generationController.isStopped &&
                ctx.error == null &&
                !ctx.stoppedPrematurely &&
                ctx.finalContent.isNotBlank() &&
                !ctx.metadata.containsKey("is_heartbeat")
            ) {
                scheduleAgentSkillReview(
                    sessionId = sessionId,
                    userMessage = effectiveUserMessage,
                    assistantMessage = ctx.finalContent,
                    toolTrace = ctx.toolTrace
                )
            }

            // TTS 必须等标题总结尝试结束后再启动，避免两个模型请求并发争用导致标题丢失。
            emit(
                RealtimeEvent.ReplyPostProcessed(
                    sessionId,
                    listOf(ctx.finalContent).filter(String::isNotBlank)
                )
            )

            // 剧情模式的每轮回复必须真正落入故事图；此前这里只生成了悬空选项，
            // 导致故事地图始终为空或无法形成边。
            if (
                !generationController.isStopped &&
                !session.companionMode && session.plotMode &&
                character != null &&
                ctx.finalContent.isNotBlank()
            ) {
                mutateActivePlotGraph { manager ->
                    // 重抽同一消息时以原节点父节点为父，使各候选形成并列分支而非层层嵌套。
                    val parent = if (isVariantRegenerateTurn) {
                        regeneratePlotParentNodeId?.let(manager::getNode)
                    } else {
                        manager.getLatestNode(sessionId)
                    }
                    val selectedChoice = parent?.selectedChoiceId?.let(manager::getChoice)
                    val turn = ctx.characterTurn
                    val node = com.nekobot.app.data.local.ai.PlotNode(
                        conversationId = sessionId,
                        characterId = character.id,
                        title = selectedChoice?.text?.take(80)
                            ?: if (persistUserMessage) {
                                userMessage.replace('\n', ' ').take(80).ifBlank { "剧情节点" }
                            } else {
                                "主动聊天"
                            },
                        summary = ctx.finalContent.take(500),
                        level = selectedChoice?.level ?: "normal",
                        scene = turn?.state?.scene.orEmpty() + ctx.sceneTurn?.result?.values.orEmpty(),
                        stateSnapshot = turn?.state?.toDict() ?: emptyMap(),
                        relationshipSnapshot = turn?.relationship?.toDict() ?: emptyMap(),
                        parentNodeId = parent?.id,
                        userMessage = if (persistUserMessage) userMessage else "",
                        assistantMessage = ctx.finalContent,
                        activityType = if (persistUserMessage) {
                            turn?.state?.scene?.get("current_activity") as? String ?: "chat"
                        } else {
                            "proactive_chat"
                        },
                        location = ctx.sceneTurn?.result?.values?.get("location") ?: turn?.state?.scene?.get("location") as? String ?: "",
                        mood = turn?.state?.mood ?: ""
                    )
                    if (selectedChoice != null) manager.branchFrom(selectedChoice.id, node)
                    else {
                        manager.addNode(node)
                        if (parent != null) {
                            manager.addEdge(
                                com.nekobot.app.data.local.ai.PlotEdge(
                                    fromNodeId = parent.id,
                                    toNodeId = node.id
                                )
                            )
                        }
                        manager.setActiveNode(sessionId, node.id)
                    }
                    currentPlotNode = node
                    persistPlotGraph()
                }
            }

            // Phase 5.5: 保存 prompt_stack_debug 和 composed_system_prompt 到会话（供会话详情页展示）
            val stackDebug = ctx.metadata["prompt_stack_debug"]
            if (stackDebug != null) {
                try {
                    sessionDao.updatePromptStackDebug(sessionId, gson.toJson(stackDebug))
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_repo_prompt_stack_debug_failed, e.message)
                }
            }
            val composedPrompt = ctx.metadata["composed_system_prompt"] as? String
            if (!composedPrompt.isNullOrBlank()) {
                try {
                    sessionDao.updateComposedSystemPrompt(sessionId, composedPrompt)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_repo_composed_prompt_failed, e.message)
                }
            }

            // Phase 6: 剧情模式 → 生成选项
            if (!generationController.isStopped && !session.companionMode && session.plotMode) {
                try {
                    val plotGen = com.nekobot.app.data.local.ai.PlotChoiceGenerator(
                        aiClient = aiClient,
                        aiModelProvider = { aiModelDao.getActive() },
                        failoverExecutor = chatFailoverExecutor,
                        onTokenUsage = ::recordPlotTokenUsage
                    )
                    val recentHistory = listAiContextMessages(sessionId)
                        .takeLast(6)
                        .filter { it.role != "system" }
                        .map { mapOf("role" to it.role, "content" to it.content) }
                    val choices = plotGen.generate(
                        responseText = ctx.finalContent,
                        recentHistory = recentHistory,
                        style = session.plotChoiceStyle ?: "default",
                        outline = session.plotOutline ?: ""
                    )
                    if (choices.isNotEmpty()) {
                        // 为每个选项添加 id（parsePlotChoices 要求 id 非空）
                        val choicesWithId = choices.mapIndexed { idx, c ->
                            c.toMutableMap().apply { put("id", "plot_${System.currentTimeMillis()}_$idx") }
                        }
                        val payload = com.google.gson.JsonObject().apply {
                            add("choices", gson.toJsonTree(choicesWithId))
                        }
                        val savedForActiveProfile = currentPlotNode?.let { node ->
                            var saved = false
                            val active = mutateActivePlotGraph { manager ->
                                // 选项生成期间用户可能已回滚并删除该节点，不能写入悬空 choice。
                                if (manager.getNode(node.id)?.conversationId != sessionId) {
                                    return@mutateActivePlotGraph
                                }
                                choicesWithId.forEach { choice ->
                                    manager.addChoice(
                                        com.nekobot.app.data.local.ai.PlotChoice(
                                            id = choice["id"].orEmpty(),
                                            nodeId = node.id,
                                            text = choice["text"].orEmpty(),
                                            level = choice["level"] ?: "normal",
                                            intent = choice["intent"].orEmpty()
                                        )
                                    )
                                }
                                val context = requireNotNull(appContext)
                                saved = LocalPlotStoryStore.persistGraphAndPlotChoices(
                                    context = context,
                                    databaseName = db.dbName,
                                    sessionId = sessionId,
                                    choicesJson = payload.toString()
                                )
                                check(saved) { "无法保存剧情选项" }
                            }
                            active && saved
                        } ?: run {
                            // 兼容没有图节点的旧会话，但仍受 owner lease 保护。
                            savePlotChoices(sessionId, payload.toString())
                        }
                        if (savedForActiveProfile) emit(RealtimeEvent.PlotChoices(payload))
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_repo_plot_choice_failed, e.message, throwable = e)
                }
            }

            // 多候选状态一致性：在 afterTurn、review 增量、场景与剧情选项均落库后记录该候选的后态快照。
            if (variantTrackEnabled && character != null &&
                !generationController.isStopped && ctx.error == null && !ctx.stoppedPrematurely &&
                ctx.finalContent.isNotBlank()
            ) {
                try {
                    val targetId = variantTargetMessageId
                    val savedMessage = if (targetId != null) messageDao.getById(targetId)
                        else messageDao.listBySession(sessionId).lastOrNull { it.role == "assistant" }
                    if (savedMessage != null) {
                        // 首轮普通回复原本不写候选行；补一行 variant 0 仅用于挂载快照（variantCount=1 不显示切换器）。
                        if (messageVariantDao.getByIndex(savedMessage.id, savedMessage.variantIndex) == null) {
                            ensureVariantBaseline(savedMessage)
                        }
                        val afterMsg = messageDao.getById(savedMessage.id) ?: savedMessage
                        val postStateJson = db.characterStateDao().get(character.id, sessionId)?.dataJson
                        val postRelJson = db.relationshipDao().get(character.id, preTurnRelTargetId)?.dataJson
                        val postMemories = db.memoryDao().listByCharacter(character.id).associateBy { it.id }
                        val plotNodeId = currentPlotNode?.id ?: if (session.plotMode) run {
                            var activeId: String? = null
                            mutateActivePlotGraph { m -> activeId = m.getActiveNodeId(sessionId) }
                            activeId
                        } else null
                        val bundle = VariantStateBundle(
                            preCharacterStateJson = preTurnCharStateJson,
                            preRelationshipStateJson = preTurnRelStateJson,
                            postCharacterStateJson = postStateJson,
                            postRelationshipStateJson = postRelJson,
                            plotNodeId = plotNodeId,
                            modelUsageJson = afterMsg.modelUsage,
                            memoryChanges = VariantStateBundle.diffMemories(preTurnMemories, postMemories)
                        )
                        messageVariantDao.updateStateBundle(savedMessage.id, afterMsg.variantIndex, bundle.toJson())
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    LocalLogger.w(TAG, "候选状态快照保存失败：${e.message}")
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            emit(RealtimeEvent.Error(e.message ?: "Pipeline 执行失败"))
            emit(RealtimeEvent.StreamEnd(sessionId))
        }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            emit(RealtimeEvent.Error(e.message ?: "本地聊天失败"))
            emit(RealtimeEvent.StreamEnd(sessionId))
        } finally {
            if (agentForegroundStarted) {
                appContext?.let { AgentForegroundService.release(it, sessionId) }
            }
            // 仅在确实移除了本轮控制器时才撤销"生成中"标记，避免误清新一轮的登记
            if (activeGenerations.remove(sessionId, generationController)) {
                ServiceContainer.notifySessionGenerating(sessionId, false)
            }
        }
    }.flowOn(Dispatchers.IO)

    /**
     * 本地群聊一轮处理。
     *
     * 对齐原仓库 Web 群聊路径：持久化 GroupConfig/成员，按策略选择发言者；round_robin
     * 一轮内让所有角色各回复一次，并顺序执行，使后发言角色能看到前面角色刚落库的消息。
     */
    private fun chatGroupWithPipeline(
        session: LocalSessionEntity,
        userMessage: String,
        activeModel: LocalAiModelEntity,
        attachments: List<Map<String, Any>>,
        parentMessageId: String,
        generationController: LocalGenerationController,
        reasoningEffort: com.nekobot.app.data.model.ReasoningEffort
    ): Flow<RealtimeEvent> = flow {
        val characterIds = session.characterIds?.let { json ->
            runCatching {
                val type = object : TypeToken<List<String>>() {}.type
                gson.fromJson<List<String>>(json, type)
            }.getOrNull()
        }.orEmpty().filter { it.isNotBlank() }.distinct()

        val charactersById = characterIds.mapNotNull { id ->
            characterDao.getById(id)?.let { id to it }
        }.toMap(LinkedHashMap())

        if (charactersById.isEmpty()) {
            emit(RealtimeEvent.Error("群聊没有可用角色，请重新创建群聊并至少选择一个角色"))
            emit(RealtimeEvent.StreamEnd(session.id))
            return@flow
        }

        val participants = charactersById.values.map { character ->
            val relationship = db.relationshipDao().get(character.id, "local-user")
                ?.let { entity ->
                    runCatching {
                        com.nekobot.app.data.local.ai.RelationshipState.fromJson(entity.dataJson)
                    }.getOrNull()
                }
            com.nekobot.app.data.local.ai.LocalGroupParticipant(
                id = character.id,
                name = character.name,
                description = character.description.orEmpty(),
                personality = character.personality.orEmpty(),
                relationWeight = relationship?.let {
                    it.affection + it.trust * 0.8 + it.familiarity * 0.5
                }
            )
        }
        val groupConfig = com.nekobot.app.data.local.ai.LocalGroupConfig.fromJson(session.groupConfig)
        val speakers = com.nekobot.app.data.local.ai.LocalGroupChat.selectSpeakers(
            config = groupConfig,
            message = userMessage,
            participants = participants,
            lastSpeakerId = session.groupActiveSpeaker
        )
        if (speakers.isEmpty()) {
            emit(RealtimeEvent.Error("未能选择群聊发言角色"))
            emit(RealtimeEvent.StreamEnd(session.id))
            return@flow
        }

        val disabledKeys = session.disabledPromptKeys
            ?.split(",")
            ?.filter { it.isNotBlank() }
            ?: emptyList()
        val customPrompts = session.customPrompts?.let { raw ->
            runCatching {
                val type = object : TypeToken<List<Map<String, Any>>>() {}.type
                gson.fromJson<List<Map<String, Any>>>(raw, type)
            }.getOrNull()
        }.orEmpty()
        val defaultQueue = routedChatQueue(
            sessionId = session.id,
            prompt = userMessage,
            attachments = attachments,
            sessionModeOverride = session.sessionMode
        )


        var lastCompletedSpeaker: com.nekobot.app.data.local.ai.LocalGroupParticipant? = null
        var lastContext: com.nekobot.app.data.local.ai.PipelineContext? = null
        val completedResponseContents = mutableListOf<String>()
        val roundResponses = mutableListOf<com.nekobot.app.data.local.ai.LocalGroupRoundResponse>()
        val scheduledSpeakers = speakers.toMutableList()
        val initialSpeakerCount = speakers.size

        var index = 0
        while (index < scheduledSpeakers.size) {
            val speaker = scheduledSpeakers[index]
            if (generationController.isStopped) break
            val character = charactersById[speaker.id]
            if (character == null) {
                index++
                continue
            }
            val configuredQueue = try { characterChatQueue(character.id) } catch (e: IllegalStateException) {
                emit(RealtimeEvent.Error("${character.name}：${e.message}")); index++; continue
            } catch (e: IllegalArgumentException) {
                emit(RealtimeEvent.Error("${character.name}：${e.message}")); index++; continue
            }
            val activeModel = configuredQueue?.first() ?: activeModel
            val failoverQueue = (configuredQueue ?: defaultQueue).filter { it.id != activeModel.id }
            val isCrossTalk = index >= initialSpeakerCount
            val callbacks = com.nekobot.app.data.local.ai.LocalPipelineCallbacks(
                db = db,
                aiClient = aiClient,
                activeModel = activeModel,
                session = session,
                character = character,
                worldBookEntries = loadWorldBookEntries(character.id),
                characterRuntime = characterRuntime,
                characterIdentity = com.nekobot.app.data.local.ai.CharacterIdentity(
                    characterId = character.id,
                    targetId = "local-user",
                    scopeId = session.id,
                    channel = "local"
                ),
                parentMessageId = parentMessageId,
                knowledgeSearcher = { query ->
                    kotlinx.coroutines.runBlocking {
                        knowledgeManager.searchPrompt(
                            query = query,
                            sessionId = session.id,
                            characterId = character.id
                        )
                    }
                },
                onTokenRecorded = { sid, messageId, model, actualModel, input, output, ts, purpose, estimated, durationMs, ttftMs, provider, inputPrice, outputPrice, cachedInput, cacheWrite, cacheReadPrice, cacheWritePrice ->
                    appendTokenUsageRecord(
                        sid, model, actualModel, input, output, ts,
                        purpose = purpose,
                        estimated = estimated,
                        messageId = messageId,
                        durationMs = durationMs,
                        ttftMs = ttftMs,
                        provider = provider,
                        inputPricePerMillion = inputPrice,
                        outputPricePerMillion = outputPrice,
                        cachedInputTokens = cachedInput,
                        cacheWriteTokens = cacheWrite,
                        cacheReadPricePerMillion = cacheReadPrice,
                        cacheWritePricePerMillion = cacheWritePrice
                    )
                },
                workspaceRoot = appContext?.filesDir
                    ?.let { LocalWorkspaceStorage.resolve(it, session.id) },
                sharedWorkspaceRoot = appContext?.filesDir
                    ?.let { LocalWorkspaceStorage.resolveShared(it) },
                execAuthorizationManager = localExecAuthorizationManager,
                mcpToolExecutor = { toolName, args ->
                    localMcpRuntime.executeByFullName(toolName, args, session.id)
                },
                skillToolExecutor = ::executeLocalSkillTool,
                skillStorage = localSkillStorage,
                failoverQueue = failoverQueue,
                strictCharacterQueue = configuredQueue != null,
                coordinator = failoverCoordinator,
                hookExecutor = hookExecutor,
                visionDescriber = { imageUrl, question ->
                    describeImageViaQueue(
                        imageUrl = imageUrl,
                        question = question,
                        requestTag = session.id,
                        shouldStop = { generationController.isStopped }
                    )
                },
                generationController = generationController,
                reasoningEffort = reasoningEffort,
                execConfirmationEmitter = { request -> emitExecConfirmation(request) },
                askUserQuestionManager = askUserQuestionManager,
                askUserQuestionEmitter = { request -> emitAskUserQuestion(request) },
                pluginInstallConfirmationManager = pluginInstallConfirmationManager,
                pluginInstallConfirmationEmitter = { request -> emitPluginInstallConfirmation(request) },
                sessionToolFilter = { definitions -> filterDefinitionsForSession(session.id, definitions) },
                recallReader = recallReader,
                isSessionToolEnabled = { toolName -> sessionToolRegistry.isToolEnabled(session.id, toolName) },
                backgroundTaskScope = subagentScope
            )

            val metadata = buildMap<String, Any> {
                put("session_mode", "group")
                put("group_id", session.groupId ?: session.id)
                put("group_speaker", speaker.id)
                put("group_speaker_name", speaker.name)
                put(
                    "group_round_complete",
                    if (isCrossTalk) index == scheduledSpeakers.lastIndex else index == initialSpeakerCount - 1
                )
                if (isCrossTalk) put("cross_talk_triggered", true)
                put("auto_state_interval", session.autoStateInterval)
                put("reasoning_effort", reasoningEffort.wireValue)
                if (disabledKeys.isNotEmpty()) put("disabled_prompt_keys", disabledKeys)
                if (customPrompts.isNotEmpty()) put("custom_prompts", customPrompts)
                if (!session.companionMode) session.userPersona?.takeIf { it.isNotBlank() }?.let { put("user_persona", it) }
            }
            val request = com.nekobot.app.data.local.ai.ChatRequest.forLocal(
                sessionId = session.id,
                content = userMessage,
                userId = "local-user",
                attachments = attachments,
                metadata = metadata
            )
            val ctx = com.nekobot.app.data.local.ai.PipelineContext(request).apply {
                stopRequested = { generationController.isStopped }
                this.metadata.putAll(metadata)
                promptStack.add(
                    key = "group.scene",
                    content = com.nekobot.app.data.local.ai.LocalGroupChat.buildSystemPrompt(
                        groupName = session.name,
                        participants = participants,
                        speaker = speaker
                    ),
                    priority = 85,
                    scope = "turn"
                )
            }

            coroutineScope {
                val pipelineJob = launch {
                    try {
                        com.nekobot.app.data.local.ai.aiPipeline.process(
                            ctx = ctx,
                            callbacks = callbacks,
                            tools = emptyList()
                        )
                    } finally {
                        callbacks.eventChannel.close()
                    }
                }
                for (event in callbacks.eventChannel) {
                    // 群聊一轮可能有多名角色；单个角色结束只负责落下该气泡，
                    // 不能提前释放整轮发送状态。全部角色结束后再单独发 ForegroundComplete。
                    val groupEvent = when (event) {
                        is RealtimeEvent.NewMessage -> event.copy(completesForeground = false)
                        is RealtimeEvent.StreamEnd -> event.copy(completesForeground = false)
                        is RealtimeEvent.AiResponse -> event.copy(completesForeground = false)
                        is RealtimeEvent.Filtered -> event.copy(completesForeground = false)
                        is RealtimeEvent.Error -> event.copy(completesForeground = false)
                        else -> event
                    }
                    emit(groupEvent)
                }
                pipelineJob.join()
            }

            if (!isCrossTalk && ctx.finalContent.isNotBlank()) {
                roundResponses += com.nekobot.app.data.local.ai.LocalGroupRoundResponse(
                    speakerId = speaker.id,
                    speakerName = speaker.name,
                    content = ctx.finalContent
                )
            }
            if (
                index == initialSpeakerCount - 1 &&
                groupConfig.allowCharacterCrossTalk &&
                !generationController.isStopped
            ) {
                scheduledSpeakers += com.nekobot.app.data.local.ai.LocalGroupChat.collectCrossTalkSpeakers(
                    responses = roundResponses,
                    participants = participants,
                    maxMentions = groupConfig.crossTalkMaxMentions
                )
            }
            lastCompletedSpeaker = speaker
            lastContext = ctx
            ctx.finalContent.takeIf(String::isNotBlank)?.let(completedResponseContents::add)
            index++
        }

        // 所有可见回复均已完成。后续轮次推进、调试信息保存、自动命名和 TTS 交接
        // 都属于后台收尾，不再让输入框显示“AI 正在回复”。
        emit(RealtimeEvent.ForegroundComplete(session.id))

        if (lastCompletedSpeaker != null && !generationController.isStopped) {
            sessionDao.advanceGroupTurn(session.id, lastCompletedSpeaker.id, nowIso())
        }

        // 与单角色会话一致：保存最后一名发言角色实际使用的完整提示词栈，供详情页查看。
        lastContext?.let { ctx ->
            ctx.metadata["prompt_stack_debug"]?.let { stackDebug ->
                try {
                    sessionDao.updatePromptStackDebug(session.id, gson.toJson(stackDebug))
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    LocalLogger.w(TAG, R.string.log_repo_group_prompt_stack_debug_failed, e.message)
                }
            }
            (ctx.metadata["composed_system_prompt"] as? String)?.takeIf { it.isNotBlank() }?.let { prompt ->
                try {
                    sessionDao.updateComposedSystemPrompt(session.id, prompt)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    LocalLogger.w(TAG, R.string.log_repo_group_composed_prompt_failed, e.message)
                }
            }
        }

        // 群聊同样只在一轮全部结束后尝试自动命名一次。
        if (!generationController.isStopped && lastContext?.finalContent?.isNotBlank() == true) {
            try {
                val latestSession = sessionDao.getById(session.id)
                if (latestSession != null) {
                    val latestMessages = listAiContextMessages(session.id)
                    val newName = sessionNameGenerator.tryAutoName(
                        session = latestSession,
                        messages = latestMessages,
                        characterName = participants.joinToString("、") { it.name },
                        characterDescription = participants.joinToString("；") { it.description }.take(500),
                        // 题材判定用完整的角色卡标签（群聊取全部成员的并集）
                        characterTags = charactersById.values.joinToString(",") { it.tags.orEmpty() }
                    )
                    if (newName != null) {
                        sessionDao.updateName(session.id, newName, nowIso())
                        emit(RealtimeEvent.SessionRenamed(session.id, newName))
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                LocalLogger.w(TAG, R.string.log_repo_group_autoname_failed, e.message, throwable = e)
            }
        }
        emit(
            RealtimeEvent.ReplyPostProcessed(
                session.id,
                completedResponseContents
            )
        )
    }

    /** 提交本地 Agent 命令授权结果。 */
    fun isYoloEnabled(sessionId: String): Boolean =
        localExecAuthorizationManager.isYoloEnabled(sessionId)

    fun setYoloEnabled(sessionId: String, enabled: Boolean) {
        if (enabled) enableYoloAndResolvePending(sessionId)
        else localExecAuthorizationManager.disableYolo(sessionId)
    }

    private fun enableYoloAndResolvePending(sessionId: String) {
        localExecAuthorizationManager.enableYolo(sessionId).forEach { requestId ->
            com.nekobot.app.data.local.ai.AgentAttentionCenter
                .resolveExecAuthorization(sessionId, requestId)
        }
    }

    /** 从进度卡片直接暂停后台子代理，并保存中断状态与卡片。 */
    suspend fun pauseSubagentTask(sessionId: String, taskId: String): Boolean {
        val task = com.nekobot.app.data.local.ai.SubagentTaskStore.get(taskId) ?: return false
        if (task.sessionId != sessionId || !task.runInBackground) return false
        val interrupted = com.nekobot.app.data.local.ai.SubagentTaskStore.interruptIfActive(
            taskId,
            "已由用户从任务卡暂停；恢复时先核查正在执行的工具结果。"
        ) ?: return false
        // 即使运行句柄刚好在状态更新前自然退出，中断状态也已原子写入；join 只负责等待清理。
        com.nekobot.app.data.local.ai.SubagentRunRegistry.cancelAndJoin(taskId)
        val latest = com.nekobot.app.data.local.ai.SubagentTaskStore.get(taskId) ?: interrupted
        emitSubagentControlCard(latest)
        return latest.status == com.nekobot.app.data.local.ai.SubagentTaskStatus.INTERRUPTED
    }

    /** 从进度卡片直接终止后台子代理。 */
    suspend fun killSubagentTask(sessionId: String, taskId: String): Boolean {
        val task = com.nekobot.app.data.local.ai.SubagentTaskStore.get(taskId) ?: return false
        if (task.sessionId != sessionId || !task.runInBackground || !task.isActive) return false
        if (!com.nekobot.app.data.local.ai.SubagentRunRegistry.cancelAndJoin(taskId)) return false
        var latest = com.nekobot.app.data.local.ai.SubagentTaskStore.get(taskId) ?: return false
        if (latest.isActive) {
            com.nekobot.app.data.local.ai.SubagentTaskStore.update(
                id = taskId,
                status = com.nekobot.app.data.local.ai.SubagentTaskStatus.KILLED,
                error = "已由用户从任务卡终止"
            )
            latest = com.nekobot.app.data.local.ai.SubagentTaskStore.get(taskId) ?: latest
        }
        if (latest.status != com.nekobot.app.data.local.ai.SubagentTaskStatus.KILLED) return false
        runCatching {
            com.nekobot.app.data.local.ai.forwardUndeliveredSubagentTaskNotices(latest)
        }
        emitSubagentControlCard(latest)
        return true
    }

    private fun emitSubagentControlCard(task: com.nekobot.app.data.local.ai.SubagentTask) {
        val label = when (task.status) {
            com.nekobot.app.data.local.ai.SubagentTaskStatus.INTERRUPTED -> "⏸ 子代理已暂停"
            com.nekobot.app.data.local.ai.SubagentTaskStatus.KILLED -> "⏹ 子代理已终止"
            else -> "子代理状态已更新"
        }
        val card = ThinkingCard(
            id = task.id,
            content = "$label: ${task.description}",
            steps = task.steps,
            isComplete = !task.isActive,
            isAgent = true,
            timestamp = nowIsoStatic(),
            parentMessageId = task.parentMessageId,
            subagentStatus = task.status.name.lowercase(),
            subagentBackground = task.runInBackground,
            subagentPrompt = task.prompt,
            subagentResult = task.result.takeIf { it.isNotBlank() }
        )
        persistAgentProgressCard(task.sessionId, card)
        _agentWakeEvents.tryEmit(RealtimeEvent.ThinkingCardUpdate(card, task.sessionId))
    }

    // ==================== 会话 Agent 工具集选择 ====================

    /** 工具大类目录（id → 包含的工具 id 列表）。 */
    fun toolCategories(): List<Pair<String, List<String>>> =
        com.nekobot.app.data.local.ai.SessionToolCatalog.categories
            .map { it.id to it.toolIds }

    /** 某会话当前启用的工具 id 集合（null 表示未自定义且未设置默认，全部启用）。 */
    fun enabledSessionToolIds(sessionId: String): Set<String>? =
        sessionToolRegistry.enabledToolIds(sessionId)

    /** 某会话是否单独自定义过工具集（未自定义时会跟随「新会话默认工具集」）。 */
    fun isSessionToolSetCustomized(sessionId: String): Boolean =
        sessionToolRegistry.isCustomized(sessionId)

    /** 某会话某大类是否整体启用。 */
    fun isSessionCategoryEnabled(sessionId: String, categoryId: String): Boolean =
        sessionToolRegistry.isCategoryEnabled(sessionId, categoryId)

    /** 某会话某单个工具是否启用。 */
    fun isSessionToolEnabled(sessionId: String, toolId: String): Boolean =
        sessionToolRegistry.isToolEnabled(sessionId, toolId)

    /** 切换某会话某大类的整体启用状态。 */
    fun setSessionCategoryEnabled(sessionId: String, categoryId: String, enabled: Boolean) {
        sessionToolRegistry.setCategoryEnabled(sessionId, categoryId, enabled)
    }

    /** 切换某会话某单个工具的启用状态。 */
    fun setSessionToolEnabled(sessionId: String, toolId: String, enabled: Boolean) {
        sessionToolRegistry.setToolEnabled(sessionId, toolId, enabled)
    }

    /** 恢复某会话工具集：有默认工具集时恢复为默认，否则恢复为全部启用。 */
    fun resetSessionToolSet(sessionId: String) {
        sessionToolRegistry.resetToAll(sessionId)
    }

    // ==================== 新会话默认工具集（全局） ====================

    /** 「新会话默认工具集」当前启用集合；null 表示未设置默认（全部启用）。 */
    fun defaultSessionToolIds(): Set<String>? =
        defaultToolSetRegistry.enabledToolIds(DEFAULT_TOOL_SET_ID)

    /** 切换「新会话默认工具集」中某大类的整体启用状态。 */
    fun setDefaultSessionCategoryEnabled(categoryId: String, enabled: Boolean) {
        defaultToolSetRegistry.setCategoryEnabled(DEFAULT_TOOL_SET_ID, categoryId, enabled)
    }

    /** 切换「新会话默认工具集」中某单个工具的启用状态。 */
    fun setDefaultSessionToolEnabled(toolId: String, enabled: Boolean) {
        defaultToolSetRegistry.setToolEnabled(DEFAULT_TOOL_SET_ID, toolId, enabled)
    }

    /** 清除「新会话默认工具集」自定义（新会话恢复为全部工具启用）。 */
    fun resetDefaultSessionToolSet() {
        defaultToolSetRegistry.resetToAll(DEFAULT_TOOL_SET_ID)
    }

    /** 默认工具集实际生效的启用集合（含动态大类默认放行的 MCP 工具）。 */
    fun effectiveDefaultSessionToolIds(): Set<String> =
        defaultToolSetRegistry.effectiveEnabledToolIds(DEFAULT_TOOL_SET_ID)

    /** 默认工具集的动态大类（MCP）是否处于默认放行状态。 */
    fun defaultToolSetDynamicOn(): Boolean =
        defaultToolSetRegistry.dynamicCategoriesDefaultOn(DEFAULT_TOOL_SET_ID)

    // ==================== 工具集模式 ====================

    /**
     * 全部工具集模式：自定义模式在前、内置模式在后。
     *
     * 自定义优先是为了“内容相同的模式优先显示用户自己起的名字”，
     * 例如用户把一套全量工具存成“我的全能”时，不应被内置「全能」盖住。
     */
    fun toolSetModes(): List<ToolSetMode> =
        customToolSetModes() + ToolSetModeCatalog.builtinModes()

    /** 用户自定义的工具集模式。 */
    fun customToolSetModes(): List<ToolSetMode> =
        ServiceContainer.prefs.getCustomToolSetModes().map(ToolSetModeCatalog::customMode)

    /**
     * 新建或更新一个自定义模式。
     *
     * 只保存静态工具 id：动态大类（MCP）由 [includeDynamic] 表达，
     * 否则模式会把“当时恰好连上的那几个 MCP 工具”固化进去。
     *
     * @param id 为空表示新建
     * @return 保存后的模式 id；名称非法（空白）时返回 null 且不写入
     */
    fun saveCustomToolSetMode(
        id: String?,
        name: String,
        toolIds: Set<String>,
        includeDynamic: Boolean
    ): String? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val records = ServiceContainer.prefs.getCustomToolSetModes().toMutableList()
        val targetId = id?.takeIf { it.isNotBlank() } ?: ToolSetModeCatalog.newCustomModeId()
        val staticIds = toolIds - com.nekobot.app.data.local.ai.SessionToolCatalog.dynamicToolIds()
        val record = CustomToolSetModeRecord(
            id = targetId,
            name = trimmed,
            toolIds = staticIds.sorted(),
            includeDynamic = includeDynamic
        )
        val index = records.indexOfFirst { it.id == targetId }
        if (index >= 0) records[index] = record else records.add(record)
        ServiceContainer.prefs.setCustomToolSetModes(records)
        return targetId
    }

    /** 重命名自定义模式；名称为空白时忽略。 */
    fun renameCustomToolSetMode(id: String, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val records = ServiceContainer.prefs.getCustomToolSetModes().toMutableList()
        val index = records.indexOfFirst { it.id == id }
        if (index < 0) return
        records[index] = records[index].copy(name = trimmed)
        ServiceContainer.prefs.setCustomToolSetModes(records)
    }

    /** 删除自定义模式（已套用该模式的会话/默认工具集内容不受影响）。 */
    fun deleteCustomToolSetMode(id: String) {
        val records = ServiceContainer.prefs.getCustomToolSetModes()
        val remaining = records.filterNot { it.id == id }
        if (remaining.size != records.size) {
            ServiceContainer.prefs.setCustomToolSetModes(remaining)
        }
    }

    /** 当前默认工具集匹配到的模式 id；null 表示自定义（不对应任何模式）。 */
    fun defaultToolSetModeId(): String? = ToolSetModeCatalog.matchModeId(
        modes = toolSetModes(),
        enabledStatic = defaultSessionToolIds() ?: com.nekobot.app.data.local.ai.SessionToolCatalog.staticToolIds,
        dynamicOn = defaultToolSetDynamicOn()
    )

    /** 把某个模式套用为「新会话默认工具集」。 */
    fun applyDefaultToolSetMode(modeId: String) {
        val mode = toolSetModes().firstOrNull { it.id == modeId } ?: return
        // 全能模式直接清空记录：保持“以后新增的工具也默认启用”的语义。
        if (mode.id == ToolSetModeCatalog.ALL_MODE_ID) {
            ServiceContainer.prefs.clearDefaultSessionToolSet()
            return
        }
        defaultToolSetRegistry.applyToolSet(DEFAULT_TOOL_SET_ID, mode.toolIds, mode.includeDynamic)
    }

    fun projectToolMode(sessionId: String): ToolSetMode? = projectTools.get(sessionId)

    /** 某会话实际生效的启用集合（含动态大类默认放行的 MCP 工具）。 */
    fun effectiveSessionToolIds(sessionId: String): Set<String> =
        sessionToolRegistry.effectiveEnabledToolIds(sessionId)

    /**
     * 某会话工具集匹配到的模式 id。
     * 会话未单独自定义时返回 null（表示跟随默认工具集，不对应具体模式）。
     */
    fun sessionToolSetModeId(sessionId: String): String? {
        if (!sessionToolRegistry.isCustomized(sessionId)) return null
        return ToolSetModeCatalog.matchModeId(
            modes = toolSetModes(),
            enabledStatic = sessionToolRegistry.enabledToolIds(sessionId)
                ?: com.nekobot.app.data.local.ai.SessionToolCatalog.staticToolIds,
            dynamicOn = sessionToolRegistry.dynamicCategoriesDefaultOn(sessionId)
        )
    }

    /** 把某个模式一键套用到指定会话。 */
    fun applySessionToolSetMode(sessionId: String, modeId: String) {
        val mode = toolSetModes().firstOrNull { it.id == modeId } ?: return
        sessionToolRegistry.applyToolSet(sessionId, mode.toolIds, mode.includeDynamic)
    }

    /** 按会话工具集过滤工具定义列表；未自定义时原样返回。 */
    private fun filterDefinitionsForSession(
        sessionId: String,
        definitions: List<Map<String, Any>>
    ): List<Map<String, Any>> {
        val session = kotlinx.coroutines.runBlocking { sessionDao.getById(sessionId) }
        // 临时会话与独立的陪伴记忆一样，不提供全局记忆读写工具。
        val independent = session?.usesCompanionMemory() == true || TemporarySession.isTemporary(sessionId)
        val allowed = if (session?.companionMode == true) com.nekobot.app.data.local.ai.FusedCompanionTools.definitions(definitions)
        else if (independent) definitions.filterNot {
            @Suppress("UNCHECKED_CAST")
            val name = (it["function"] as? Map<String, Any>)?.get("name") ?: it["name"]
            name in setOf("agent_memory_read", "agent_memory_update")
        } else definitions
        return sessionToolRegistry.filterDefinitions(sessionId, allowed)
    }

    fun respondToExecConfirmation(
        requestId: String,
        sessionId: String,
        authorization: com.nekobot.app.data.remote.ExecAuthorization
    ): Boolean {
        val resolved = localExecAuthorizationManager.resolve(
            requestId = requestId,
            sessionId = sessionId,
            authorization = authorization
        )
        if (resolved) {
            com.nekobot.app.data.local.ai.AgentAttentionCenter
                .resolveExecAuthorization(sessionId, requestId)
        }
        return resolved
    }

    /**
     * 提交第三方插件安装确认；grantedPermissions 为 null 表示用户拒绝。
     * requestId 失效或会话不匹配时返回 false。
     */
    fun respondToPluginInstallConfirmation(
        requestId: String,
        sessionId: String,
        grantedPermissions: Set<String>?
    ): Boolean {
        val resolved = pluginInstallConfirmationManager.resolve(
            requestId = requestId,
            sessionId = sessionId,
            decision = com.nekobot.app.data.local.ai.PluginInstallDecision(
                approved = grantedPermissions != null,
                grantedPermissions = grantedPermissions.orEmpty()
            )
        )
        if (resolved) {
            com.nekobot.app.data.local.ai.AgentAttentionCenter.resolvePluginInstall(sessionId)
        }
        return resolved
    }

    /** 提交 ask_user_question 的用户回答；requestId 失效或会话不匹配时返回 false。 */
    fun respondToAskUserQuestion(
        requestId: String,
        sessionId: String,
        answers: List<com.nekobot.app.data.local.ai.AskUserQuestionAnswer>
    ): Boolean {
        val resolved = askUserQuestionManager.resolve(
            requestId = requestId,
            sessionId = sessionId,
            answers = answers
        )
        if (resolved) {
            com.nekobot.app.data.local.ai.AgentAttentionCenter.resolveQuestion(sessionId)
        }
        return resolved
    }

    /** 用户跳过 ask_user_question 提问；AI 收到 cancelled 结果后继续任务。 */
    fun cancelAskUserQuestion(
        requestId: String,
        sessionId: String
    ): Boolean {
        val cancelled = askUserQuestionManager.cancel(
            requestId = requestId,
            sessionId = sessionId
        )
        if (cancelled) {
            com.nekobot.app.data.local.ai.AgentAttentionCenter.resolveQuestion(sessionId)
        }
        return cancelled
    }

    /**
     * 本地模式：单独重新生成剧情选项（不重新跑完整 Pipeline）。
     * 复用最近一轮的 assistant 回复 + 最近历史调用 PlotChoiceGenerator。
     */
    fun regeneratePlotChoicesLocal(sessionId: String): Flow<RealtimeEvent> = flow {
        try {
            val session = sessionDao.getById(sessionId)
                ?: run {
                    emit(RealtimeEvent.Error("会话不存在"))
                    return@flow
                }
            if (session.companionMode || !session.plotMode) {
                emit(RealtimeEvent.Error("未开启剧情模式"))
                return@flow
            }
            // 取最近 assistant 回复 + 历史
            val recentMsgs = listAiContextMessages(sessionId)
                .filter { it.role != "system" }
                .takeLast(6)
            val lastAssistant = recentMsgs.lastOrNull { it.role == "assistant" }
                ?: run {
                    emit(RealtimeEvent.Error("没有可用的助手回复"))
                    return@flow
                }
            val recentHistory = recentMsgs.map { mapOf("role" to it.role, "content" to it.content) }

            val plotGen = com.nekobot.app.data.local.ai.PlotChoiceGenerator(
                aiClient = aiClient,
                aiModelProvider = { aiModelDao.getActive() },
                failoverExecutor = chatFailoverExecutor,
                onTokenUsage = ::recordPlotTokenUsage
            )
            val choices = plotGen.generate(
                responseText = lastAssistant.content,
                recentHistory = recentHistory,
                style = session.plotChoiceStyle ?: "default",
                outline = session.plotOutline ?: ""
            )
            if (choices.isNotEmpty()) {
                val choicesWithId = choices.mapIndexed { idx, c ->
                    c.toMutableMap().apply { put("id", "plot_${System.currentTimeMillis()}_$idx") }
                }
                val payload = com.google.gson.JsonObject().apply {
                    add("choices", gson.toJsonTree(choicesWithId))
                }
                var saved = false
                val active = mutateActivePlotGraph { manager ->
                    val node = manager.getLatestNode(sessionId)
                    if (node != null) {
                        manager.deleteChoicesForNode(node.id)
                        choicesWithId.forEach { choice ->
                            manager.addChoice(
                                com.nekobot.app.data.local.ai.PlotChoice(
                                    id = choice["id"].orEmpty(),
                                    nodeId = node.id,
                                    text = choice["text"].orEmpty(),
                                    level = choice["level"] ?: "normal",
                                    intent = choice["intent"].orEmpty()
                                )
                            )
                        }
                        saved = LocalPlotStoryStore.persistGraphAndPlotChoices(
                            context = requireNotNull(appContext),
                            databaseName = db.dbName,
                            sessionId = sessionId,
                            choicesJson = payload.toString()
                        )
                    } else {
                        appContext?.let { context ->
                            LocalPlotStoryStore.savePlotChoices(
                                context,
                                db.dbName,
                                sessionId,
                                payload.toString()
                            )
                            saved = true
                        }
                    }
                }
                when {
                    !active -> return@flow
                    saved -> emit(RealtimeEvent.PlotChoices(payload))
                    else -> emit(RealtimeEvent.Error("无法保存剧情选项"))
                }
            } else {
                emit(RealtimeEvent.Error("未能生成剧情选项"))
            }
        } catch (e: Exception) {
            emit(RealtimeEvent.Error(e.message ?: "重新生成剧情选项失败"))
        }
    }.flowOn(Dispatchers.IO)

    // ==================== 会话 Fork ====================

    /**
     * 从 [messageId] 处分叉新会话：复制目标消息及之前所有消息到新会话。
     */
    suspend fun forkSession(sessionId: String, messageId: String): String? =
        withContext(Dispatchers.IO) {
            val source = sessionDao.getById(sessionId) ?: return@withContext null
            val messages = messageDao.listBySession(sessionId)
            val targetIdx = messages.indexOfFirst { it.id == messageId }
            if (targetIdx < 0) return@withContext null
            // A source Agent summary points to source-session message IDs. Copy only original
            // rows, then create a fresh safe boundary in the fork without model calls.
            val forkMessages = messages.subList(0, targetIdx + 1).let { rows ->
                if (source.longConversationEnabled) rows.filterNot { it.isAgentContextSummary() }
                else rows
            }

            val now = nowIso()
            val instantNow = java.time.Instant.now().toString()
            val newId = UUID.randomUUID().toString()
            val newSession = source.copy(
                id = newId,
                name = "${source.name} (分叉)",
                createdAt = now,
                updatedAt = now,
                messageCount = forkMessages.size,
                lastMessage = forkMessages.lastOrNull { it.role == "user" || it.role == "assistant" }
                    ?.content?.take(200),
                longConversationTailUntilId = null
            )

            // 新消息 ID 映射：候选表、状态快照、记忆来源指针与剧情克隆共用同一张映射表。
            val idMap = forkMessages.associate { it.id to UUID.randomUUID().toString() }
            val sourceVariants = messageVariantDao.listBySession(sessionId).filter { it.messageId in idMap }
            val variantCountByMsg = sourceVariants.groupBy { it.messageId }.mapValues { (_, list) -> list.size }
            val copied = forkMessages.map { m ->
                val realVariants = variantCountByMsg[m.id] ?: 0
                val effectiveCount = if (realVariants > 0) maxOf(m.variantCount, realVariants) else m.variantCount
                m.copy(
                    id = idMap.getValue(m.id),
                    sessionId = newId,
                    variantCount = effectiveCount,
                    variantIndex = if (effectiveCount > 0) m.variantIndex.coerceIn(0, effectiveCount - 1) else m.variantIndex
                )
            }

            // 分叉锚点：最后一条已复制的 assistant 消息；关系/情绪状态取该点选中候选的快照（或最近匹配历史快照）。
            val anchorAssistant = forkMessages.lastOrNull { it.role == "assistant" }
            val characterId = source.characterId
            val sourceTargetId = sessionRelationshipTargetId(sessionId)
            val newTargetId = sessionRelationshipTargetId(newId)

            val sourceStateDao = db.characterStateDao()
            val sourceRelDao = db.relationshipDao()
            val anchorVariantBundle = anchorAssistant?.let { anchor ->
                messageVariantDao.getByIndex(anchor.id, anchor.variantIndex)
                    ?.let { v -> VariantStateBundle.fromJsonOrNull(v.stateBundleJson) }
            }
            var anchorState: CharacterState? = anchorVariantBundle?.postCharacterStateJson
                ?.let { json -> parseCharacterStateOrNull(json) }
            if (anchorState == null && characterId != null) {
                anchorState = sourceStateDao.get(characterId, sessionId)?.dataJson?.let { parseCharacterStateOrNull(it) }
            }
            var anchorRel: RelationshipState? = anchorVariantBundle?.postRelationshipStateJson
                ?.let { json -> parseRelationshipOrNull(json) }
            if (anchorRel == null && characterId != null) {
                anchorRel = sourceRelDao.get(characterId, sourceTargetId)?.dataJson?.let { parseRelationshipOrNull(it) }
            }

            // 若锚点缺少候选快照且分叉点在历史中（非最新回复），优先用匹配该回复文本的历史状态快照。
            val sourceSnapshots = db.stateSnapshotDao().listBySession(sessionId)
            val anchorSnapshot = anchorAssistant?.let { anchor ->
                sourceSnapshots.lastOrNull { it.assistantMessage == anchor.content }
            }
            if (anchorSnapshot != null) {
                val isAnchorLatestAssistant = anchorAssistant != null &&
                    messages.filter { it.role == "assistant" }.lastOrNull()?.id == anchorAssistant.id
                if (!isAnchorLatestAssistant) {
                    val nowState = anchorState
                    anchorState = (nowState ?: CharacterState(characterId = characterId.orEmpty(), scopeId = sessionId)).copy(
                        mood = anchorSnapshot.mood,
                        moodIntensity = anchorSnapshot.moodIntensity,
                        energy = anchorSnapshot.energy
                    )
                    anchorRel = (anchorRel ?: RelationshipState(characterId = characterId.orEmpty(), targetId = sourceTargetId)).copy(
                        affection = anchorSnapshot.affection,
                        trust = anchorSnapshot.trust,
                        familiarity = anchorSnapshot.familiarity,
                        dependency = anchorSnapshot.dependency,
                        security = anchorSnapshot.security,
                        jealousy = anchorSnapshot.jealousy
                    )
                }
            }

            // 会话级角色记忆（重要事件/生活模拟/时间线）：复制到新会话并重写会话与消息指针。
            val sessionMemories = characterId?.let { cid ->
                db.memoryDao().listByCharacter(cid).filter { row ->
                    row.conversationId == sessionId || row.sourceSessionId == sessionId
                }
            }.orEmpty()
            val memoryIdMap = sessionMemories.associate { it.id to UUID.randomUUID().toString() }
            val copiedMemories = sessionMemories.map { row ->
                row.copy(
                    id = memoryIdMap.getValue(row.id),
                    conversationId = newId,
                    sourceSessionId = newId,
                    memoryPath = row.memoryPath?.replace(sessionId, newId),
                    content = if (row.category == "timeline") row.content.replace("[conv:$sessionId]", "[conv:$newId]") else row.content,
                    sourceStartMessageId = row.sourceStartMessageId?.let { old -> idMap[old] },
                    sourceEndMessageId = row.sourceEndMessageId?.let { old -> idMap[old] }
                )
            }

            // 在事务外先计算剧情分支克隆方案（纯函数，不改全局图谱），拿到旧→新节点 ID 映射。
            var sourceAnchorPlotNodeId: String? = anchorVariantBundle?.plotNodeId
            if (sourceAnchorPlotNodeId == null && anchorAssistant != null) {
                mutateActivePlotGraph { manager ->
                    sourceAnchorPlotNodeId = manager.findNodeByAssistantMessage(sessionId, anchorAssistant.content)?.id
                }
            }
            var clonedBranch: com.nekobot.app.data.local.ai.PlotGraphManager.ClonedPlotBranch? = null
            if (source.plotMode || sourceAnchorPlotNodeId != null) {
                mutateActivePlotGraph { manager ->
                    clonedBranch = manager.cloneBranchForConversation(sessionId, newId, sourceAnchorPlotNodeId)
                }
            }

            val newNodeMap = clonedBranch?.nodeIdMap.orEmpty()
            val copiedVariantEntities = sourceVariants.map { v ->
                val newMsgId = idMap.getValue(v.messageId)
                val rawBundle = VariantStateBundle.fromJsonOrNull(v.stateBundleJson)
                val remappedBundle = rawBundle?.let { b ->
                    VariantStateBundle.remapMemoryIds(b, memoryIdMap) { e ->
                        e.copy(
                            conversationId = newId,
                            sourceSessionId = newId,
                            memoryPath = e.memoryPath?.replace(sessionId, newId)
                        )
                    }.let { withMem ->
                        withMem.copy(
                            plotNodeId = withMem.plotNodeId?.let { pid -> newNodeMap[pid] }
                        )
                    }
                }
                v.copy(
                    id = UUID.randomUUID().toString(),
                    messageId = newMsgId,
                    sessionId = newId,
                    stateBundleJson = remappedBundle?.toJson() ?: v.stateBundleJson
                )
            }

            db.withTransaction {
                sessionDao.upsert(newSession)
                messageDao.upsertAll(copied)
                if (copiedVariantEntities.isNotEmpty()) {
                    messageVariantDao.upsertAll(copiedVariantEntities)
                }
                if (source.longConversationEnabled) {
                    prepareUnindexedHistoryBoundary(newId)?.let { (summary, retainedEndId) ->
                        messageDao.upsert(summary)
                        sessionDao.updateLongConversationTailUntilId(newId, retainedEndId)
                    }
                }
                if (copiedMemories.isNotEmpty()) db.memoryDao().upsertAll(copiedMemories)

                // 角色关系与情绪状态：继承分叉节点状态，键改为新会话，绝不回退引用全局或其他会话的 target_id。
                if (characterId != null) {
                    anchorState?.let { st ->
                        LocalCharacterStateRepository(sourceStateDao).save(
                            st.copy(characterId = characterId, scopeId = newId, updatedAt = instantNow)
                        )
                    }
                    anchorRel?.let { rel ->
                        LocalRelationshipRepository(sourceRelDao).save(
                            rel.copy(characterId = characterId, targetId = newTargetId, updatedAt = instantNow)
                        )
                    }
                    if (anchorState != null || anchorRel != null) {
                        db.stateSnapshotDao().insert(
                            LocalStateSnapshotEntity(
                                id = UUID.randomUUID().toString(),
                                sessionId = newId,
                                characterId = characterId,
                                targetId = newTargetId,
                                timestamp = instantNow,
                                mood = anchorState?.mood ?: "平静",
                                moodIntensity = anchorState?.moodIntensity ?: 0.5f,
                                energy = anchorState?.energy ?: 70,
                                affection = anchorRel?.affection ?: 50,
                                trust = anchorRel?.trust ?: 50,
                                familiarity = anchorRel?.familiarity ?: 30,
                                dependency = anchorRel?.dependency ?: 30,
                                security = anchorRel?.security ?: 50,
                                jealousy = anchorRel?.jealousy ?: 0,
                                triggerType = "fork",
                                assistantMessage = anchorAssistant?.content
                            )
                        )
                    }
                }
            }

            // 剧情图谱与当前选项克隆到分叉会话（sidecar 写入失败不影响已提交的消息与候选复制）。
            clonedBranch?.let { branch ->
                runCatching {
                    val context = appContext
                    mutateActivePlotGraph { manager ->
                        manager.replaceConversationsFromJson(
                            conversationIdsToReplace = setOf(newId),
                            graphJson = branch.graphJson,
                            allowedConversationIds = setOf(newId)
                        )
                        persistPlotGraph()
                        if (context != null) {
                            val choices = manager.getLatestChoices(newId).map { it.toDict() }
                            val payload = JsonObject().apply { add("choices", gson.toJsonTree(choices)) }
                            LocalPlotStoryStore.savePlotChoices(context, db.dbName, newId, payload.toString())
                        }
                    }
                }.onFailure {
                    LocalLogger.w(TAG, "分叉剧情图谱复制失败：${it.message}")
                }
            }
            // fork 历史消息需要计入新会话统计，但不能重复算作新的模型调用。
            // 下次读取统计时由消息指纹识别并写入 inherited 记录。
            tokenUsageReconciled = false
            newId
        }

    // ==================== 上下文压缩 ====================

    /**
     * 压缩上下文：取前 [keepRecent] 条消息保留，更早的消息让 AI 摘要后替换为单条 system 摘要。
     */
    suspend fun compressContext(
        sessionId: String,
        keepRecent: Int = 10
    ): ContextCompressionResult = withContext(Dispatchers.IO) {
        val session = sessionDao.getById(sessionId)
        if (session?.companionMode == true) return@withContext ContextCompressionResult(false,
            errorMessage = "长久陪伴自动整理记忆，不支持手动压缩原话")
        if (session?.sessionMode.equals("agent", ignoreCase = true)) {
            val maxContextTokens = aiModelDao.getActive()?.maxContextLength
                ?.takeIf { it > 0 }
                ?: DEFAULT_AGENT_CONTEXT_TOKENS
            return@withContext compressAgentContext(
                sessionId = sessionId,
                keepRecent = keepRecent,
                maxContextTokens = maxContextTokens,
                automatic = false
            )
        }

        val messages = listAiContextMessages(sessionId)
        // 占用比例与聊天页上下文圆环同一口径：sessionContextTokenUsage / 激活模型上下文窗口。
        val maxContextTokens = aiModelDao.getActive()?.maxContextLength?.takeIf { it > 0 }
        val usageRatio = maxContextTokens
            ?.let { sessionContextTokenUsage(sessionId).toFloat() / it.toFloat() }
            ?: 0f
        val keepCount = resolveManualCompressionKeepCount(
            messageCount = messages.size,
            keepRecent = keepRecent,
            contextUsageRatio = usageRatio,
            margin = 2
        )
        if (keepCount < 0) {
            return@withContext ContextCompressionResult(compressed = false)
        }

        val toCompress = messages.dropLast(keepCount)
        val toKeep = messages.takeLast(keepCount)

        // 构造摘要请求
        val dialogText = toCompress.joinToString("\n") { m ->
            val speaker = when (m.role) {
                "user" -> "用户"
                "assistant" -> "AI"
                else -> m.role
            }
            "[$speaker] ${m.content}"
        }
        val reqMessages = listOf(
            mapOf(
                "role" to "system",
                "content" to "你是一个对话摘要助手，请把以下对话压缩成一段不超过 500 字的摘要，保留关键信息、人物关系和重要事件。"
            ),
            mapOf("role" to "user", "content" to dialogText)
        )

        val execution = executeChatOnceViaQueue(
            messages = reqMessages,
            failoverPurpose = "compression"
        )
        val result = execution.value
        recordFailoverTokenUsage(
            execution = execution,
            source = "compression",
            purpose = TokenStatsManager.PURPOSE_UTILITY
        )
        if (result.error != null || result.content.isBlank()) {
            return@withContext ContextCompressionResult(
                compressed = false,
                errorMessage = result.error ?: "压缩失败"
            )
        }

        // 把被压缩的原始消息归档为一个独立会话（archive session），供"提取归档 N 轮"使用
        val source = sessionDao.getById(sessionId)
        val archiveId = UUID.randomUUID().toString()
        var savedArchiveSessionId: String? = null
        val now = nowIso()
        if (source != null) {
            val archiveEntity = source.copy(
                id = archiveId,
                name = "${source.name}（归档 ${now.take(10)})",
                archived = true,
                createdAt = now,
                updatedAt = now,
                archiveSessionId = null
            )
            sessionDao.upsert(archiveEntity)
            // 复制被压缩的消息到归档会话
            val archiveMsgs = toCompress.map { m ->
                m.copy(id = UUID.randomUUID().toString(), sessionId = archiveId, createdAt = m.createdAt)
            }
            if (archiveMsgs.isNotEmpty()) messageDao.upsertAll(archiveMsgs)
            // 把归档会话 id 回写到源会话
            val updated = source.copy(archiveSessionId = archiveId, updatedAt = now)
            sessionDao.update(updated)
            savedArchiveSessionId = archiveId
        }

        // 删除被压缩的消息
        toCompress.forEach { messageDao.deleteById(it.id) }
        // 在最前面插入摘要 system 消息（用 system role，prompt 构建时会被跳过）
        val summaryMsg = LocalMessageEntity(
            id = UUID.randomUUID().toString(),
            sessionId = sessionId,
            role = "system",
            content = "【历史对话摘要】\n${result.content}",
            sender = "system",
            timestamp = now,
            createdAt = now
        )
        messageDao.upsert(summaryMsg)

        // 更新会话元信息
        sessionDao.touch(
            sessionId,
            lastMessage = toKeep.lastOrNull()?.content?.take(200) ?: "",
            count = messageDao.countBySession(sessionId),
            updatedAt = now
        )
        ContextCompressionResult(compressed = true, archiveSessionId = savedArchiveSessionId)
    }

    /** Agent 自动压缩只在持久化的会话上下文达到模型上限时触发。 */
    private suspend fun needsAgentContextCompression(
        sessionId: String,
        maxContextTokens: Int
    ): Boolean {
        if (maxContextTokens <= 0) return false
        val independent = sessionDao.getById(sessionId)?.takeIf { it.usesCompanionMemory() }
        if (independent?.usesFusedCompanionMemory() == true) return false // 由发送前窗口计划统一处理
        if (independent != null) {
            val scope = CompanionMemoryStore(db).ensureScope(independent)
            val forgotten = db.companionMemoryDao().forgotten(scope.id).toSet()
            val pending = db.companionMemoryDao().unarchived(scope.id, Int.MAX_VALUE)
                .filterNot { it.id in forgotten || it.isLocalCommandMessage() }
            return pending.size >= 512 || pending.sumOf { estimateLocalTextTokens(it.content) + 16 } >=
                agentCompactionBudgetTokens(maxContextTokens) / 2
        }
        val historyTokens = listAiContextMessages(sessionId)
            .agentContextWindow()
            .asSequence()
            // 普通 system 消息会由 Agent 的提示词构建器单独处理，不属于历史上下文；
            // 唯一需要随历史再次发送的是 Agent 压缩摘要。
            .filter { !it.role.equals("system", ignoreCase = true) || it.isAgentContextSummary() }
            .sumOf { it.agentContextTokenCount() }
        val session = sessionDao.getById(sessionId)
        val reserved = if (session?.longConversationEnabled == true) {
            sessionSystemPromptTokens(session) +
                estimateToolDefinitionsTokens(sessionAgentToolDefinitions(sessionId))
        } else 0
        return historyTokens + reserved >= agentCompactionBudgetTokens(maxContextTokens)
    }

    /**
     * Agent 上下文压缩预算：预留 [AGENT_CONTEXT_OUTPUT_RESERVE_RATIO] 给模型输出。
     *
     * 原实现在占用达到 100% 模型窗口时才压缩，此时新建的压缩请求本身就可能超窗口，
     * 而且工具循环已经无法再容纳任何工具结果。提前到 80% 让压缩真正有腾挪空间。
     */
    private fun agentCompactionBudgetTokens(maxContextTokens: Int): Int =
        (maxContextTokens * AGENT_CONTEXT_OUTPUT_RESERVE_RATIO)
            .toInt()
            .coerceAtLeast(1)

    /**
     * Agent 会话全量压缩：把窗口内的历史交给模型总结成一条 system 摘要。
     *
     * 与旧实现的区别是不再保留最近窗口——窗口内所有非 system 消息都并入摘要，
     * 边界随之前移到最后一轮历史。历史消息仍完整保存在会话与界面中，但后续请求
     * 只发送「系统提示词 + 工具定义 + 摘要 + 边界后的新消息」。
     *
     * @param protectedMessageIds 本轮正在处理、不参与摘要的消息（如刚保存的用户消息）
     */
    private suspend fun compressAgentContext(
        sessionId: String,
        keepRecent: Int,
        maxContextTokens: Int,
        automatic: Boolean,
        protectedMessageIds: Set<String> = emptySet()
    ): ContextCompressionResult {
        val companionSession = sessionDao.getById(sessionId)
        if (companionSession?.companionMode == true && !automatic) return ContextCompressionResult(false,
            errorMessage = "长久陪伴自动整理，不支持手动压缩")
        if (companionSession?.usesCompanionMemory() == true) {
            return archiveCompanionContext(companionSession, maxContextTokens, protectedMessageIds)
        }
        val messages = listAiContextMessages(sessionId)
        val currentSummary = messages.asReversed().firstOrNull(LocalMessageEntity::isAgentContextSummary)
        val contextWindow = messages.agentContextWindow()
        val activeNonSystemMessages = contextWindow
            .filterNot { it.role.equals("system", ignoreCase = true) }
            .filterNot { it.id in protectedMessageIds }
        if (activeNonSystemMessages.isEmpty()) return ContextCompressionResult(compressed = false)

        if (automatic && !needsAgentContextCompression(sessionId, maxContextTokens)) {
            return ContextCompressionResult(compressed = false)
        }

        if (!automatic) {
            // 手动压缩：对话太短且上下文占用不高时不执行，避免把简短对话也换成摘要。
            // 占用比例与 Agent 自动压缩、聊天页上下文圆环同一口径。
            val usageRatio = contextWindow
                .filter { !it.role.equals("system", ignoreCase = true) || it.isAgentContextSummary() }
                .sumOf { it.agentContextTokenCount() }
                .toFloat() / maxContextTokens.toFloat()
            val keepCount = resolveManualCompressionKeepCount(
                messageCount = activeNonSystemMessages.size,
                keepRecent = keepRecent.coerceAtLeast(1),
                contextUsageRatio = usageRatio,
                margin = 0
            )
            if (keepCount < 0) return ContextCompressionResult(compressed = false)
        }

        val longConversation = sessionDao.getById(sessionId)?.longConversationEnabled == true
        val recentBudget = if (longConversation) {
            minOf(
                8_000,
                maxContextTokens / 10,
                (agentCompactionBudgetTokens(maxContextTokens) -
                    sessionSystemPromptTokens(sessionDao.getById(sessionId)) -
                    estimateToolDefinitionsTokens(sessionAgentToolDefinitions(sessionId)) -
                    estimateLocalTextTokens(currentSummary?.content.orEmpty()) -
                    AGENT_SUMMARY_INPUT_OVERHEAD_TOKENS).coerceAtLeast(0)
            )
        } else 0
        val split = if (longConversation) {
            splitLongConversationHistory(activeNonSystemMessages, maxRecentTokens = recentBudget)
        } else {
            LongConversationSplit(activeNonSystemMessages, emptyList())
        }
        // Long mode promises to keep at least one complete recent exchange as original text.
        // A tiny model window or an oversized existing summary cannot silently turn that
        // promise into the old full-history compaction behavior.
        if (longConversation && (split.recent.isEmpty() || split.toSummarize.isEmpty())) {
            return ContextCompressionResult(
                compressed = false,
                errorMessage = "当前模型窗口不足以同时保留近期原话并整理旧消息；请缩短固定提示词或换更大上下文模型"
            )
        }
        val toCompress = if (longConversation) split.toSummarize else activeNonSystemMessages
        val retainedEndId = split.recentEndId.takeIf { split.toSummarize.isNotEmpty() }
        val previousSummary = currentSummary?.content
            ?.removeAgentContextSummaryPrefix()
            ?.trim()
            .orEmpty()
        val archived = if (longConversation) {
            try {
                IncrementalExperienceArchiver(
                    archiveDao = db.experienceArchiveDao(),
                    generate = { systemPrompt, userPrompt ->
                        generateExperienceArchive(sessionId, systemPrompt, userPrompt)
                    }
                )
                    .archiveNewOldMessages(sessionId, toCompress, previousSummary)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LocalLogger.w(TAG, R.string.log_repo_experience_archive_failed, error.message)
                return ContextCompressionResult(compressed = false, errorMessage = "经历归档失败：${error.message}")
            }
        } else null
        val effectiveBoundary = if (archived != null) {
            toCompress.firstOrNull { it.id == archived.processedThroughMessageId }
                ?: return ContextCompressionResult(compressed = false, errorMessage = "经历归档没有可提交的完整回合")
        } else toCompress.last()
        val summary = if (archived != null) {
            val fresh = archived.archives.filter { it.status == "ready" }
            val combined = buildString {
                if (previousSummary.isNotBlank()) append(previousSummary)
                fresh.forEach { archive ->
                    if (isNotEmpty()) append("\n")
                    append("[${archive.sourceStartedAt}—${archive.sourceEndedAt}] ${archive.summary}")
                }
            }
            if (combined.length <= agentSummaryTokenBudget(maxContextTokens)) {
                combined.takeIf(String::isNotBlank)
            } else {
                val example = toCompress.first()
                summarizeAgentHistory(
                    previousSummary = previousSummary,
                    messages = fresh.map { archive ->
                        example.copy(
                            id = archive.id,
                            role = "assistant",
                            content = "[${archive.sourceStartedAt}—${archive.sourceEndedAt}] ${archive.summary}",
                            reasoningContent = null,
                            toolCallHistory = null
                        )
                    },
                    maxContextTokens = maxContextTokens,
                    summaryPrompt = LONG_CONVERSATION_SUMMARY_PROMPT
                )
            }
        } else {
            summarizeAgentHistory(
                previousSummary = previousSummary,
                messages = toCompress,
                maxContextTokens = maxContextTokens
            )
        } ?: return ContextCompressionResult(compressed = false, errorMessage = "压缩失败")

        val now = nowIso()
        val boundary = effectiveBoundary
        val summaryMessage = (currentSummary ?: boundary).copy(
            id = currentSummary?.id ?: UUID.randomUUID().toString(),
            sessionId = sessionId,
            role = "system",
            content = "$AGENT_CONTEXT_SUMMARY_PREFIX\n$summary",
            reasoningContent = null,
            sender = "system",
            timestamp = now,
            model = null,
            inputTokens = null,
            outputTokens = null,
            audioUrl = null,
            audioUpdatedAt = null,
            createdAt = now,
            thinkingCards = null,
            toolCallHistory = null,
            source = "$AGENT_CONTEXT_SUMMARY_SOURCE$AGENT_CONTEXT_SUMMARY_SOURCE_SEPARATOR${boundary.id}",
            knowledgeCitations = null,
            routingDecisionId = null
        )

        // 只更新摘要边界：完整历史继续保存在当前会话并照常显示，只是不再发送给模型。
        db.withTransaction {
            messages
                .filter(LocalMessageEntity::isAgentContextSummary)
                .filterNot { it.id == summaryMessage.id }
                .forEach { messageDao.deleteById(it.id) }
            messageDao.upsert(summaryMessage)
            if (longConversation) {
                sessionDao.updateLongConversationTailUntilId(sessionId, retainedEndId)
            }
        }

        // 会话列表预览：摘要本身不适合作为预览文本，取最后一条真实消息。
        val latestVisible = messageDao.listRecentRows(sessionId, 4)
            .map { it.message }
            .firstOrNull { it.id != summaryMessage.id }
        sessionDao.touch(
            id = sessionId,
            lastMessage = latestVisible?.content?.take(200).orEmpty(),
            count = messageDao.countBySession(sessionId),
            updatedAt = now
        )
        return ContextCompressionResult(compressed = true)
    }

    private val companionExtractionJobs = ConcurrentHashMap<String, Job>()
    private val companionReschedule = ConcurrentHashMap.newKeySet<String>()

    /** Independent scheduling: debounce accumulated new content, prioritize explicit maintenance. */
    private fun scheduleCompanionMemoryExtraction(session: LocalSessionEntity, anchor: String = "", userHint: String = ""): Unit = synchronized(companionExtractionJobs) {
        if (session.usesFusedCompanionMemory()) return@synchronized
        val key = "${db.dbName}:${session.id}:${session.characterId}"
        if (companionExtractionJobs[key]?.isActive == true) {
            companionReschedule.add(key)
            return@synchronized
        }
        var succeeded = false
        val job = ServiceContainer.applicationScope.launch(Dispatchers.IO, start = kotlinx.coroutines.CoroutineStart.LAZY) {
            if (!CompanionMemoryPolicy.explicitChange.containsMatchIn(userHint)) kotlinx.coroutines.delay(1_500)
            while (activeGenerations.containsKey(session.id)) kotlinx.coroutines.delay(250)
            _autoMemoryEvents.tryEmit(com.nekobot.app.data.local.ai.AgentMemoryNotice(
                session.id, 0, com.nekobot.app.data.local.ai.AgentMemoryPhase.RUNNING, anchorContent = anchor))
            var changed = 0
            var companionAttempt = false
            var failureKey = ""
            try {
                val current = sessionDao.getById(session.id)
                if (current?.usesCompanionMemory() == true && current.characterId == session.characterId) {
                    companionAttempt = current.companionMode
                    val model = aiModelDao.getActiveByPurpose("compression") ?: aiModelDao.getActiveByPurpose("chat") ?: aiModelDao.getActive()
                    val inputBudget = ((model?.maxContextLength ?: DEFAULT_AGENT_CONTEXT_TOKENS) -
                        if (current.companionMode) (model?.maxTokens ?: 4_000) + 1_000 else 2_000).coerceAtLeast(512)
                    changed = CompanionMemoryStore(db).process(current,
                        generate = { system, material -> generateExperienceArchive(current.id, system, material) },
                        generateStream = { system, material, callbacks -> generateExperienceArchive(current.id, system, material, callbacks) },
                        inputBudgetChars = inputBudget,
                        recentTokenBudget = if (current.companionMode) fusedRecentTokenBudget(current) else null)
                    succeeded = true
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LocalLogger.w(TAG, R.string.log_repo_agent_memory_extract_failed, error.message)
                failureKey = error.message?.take(300)?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
            } finally {
                _autoMemoryEvents.tryEmit(com.nekobot.app.data.local.ai.AgentMemoryNotice(
                    session.id, changed, com.nekobot.app.data.local.ai.AgentMemoryPhase.DONE, anchorContent = anchor,
                    failed = companionAttempt && !succeeded, failureKey = failureKey))
            }
        }
        companionExtractionJobs[key] = job
        job.invokeOnCompletion {
            val again = synchronized(companionExtractionJobs) {
                companionExtractionJobs.remove(key, job)
                companionReschedule.remove(key) && succeeded && db.isOpen
            }
            if (again) scheduleCompanionMemoryExtraction(session, anchor, userHint)
        }
        job.start()
        Unit
    }

    /** 与当前回复同一协程；取消同时停止总结记忆与聊天。 */
    private suspend fun summarizeCompanionMemoryNow(sessionId: String, messageId: String, recentLimit: Int): Boolean {
        return try {
            val session = sessionDao.getById(sessionId)?.takeIf { it.usesFusedCompanionMemory() }
                ?: throw com.nekobot.app.data.local.ai.FusedSummaryFailure(
                    com.nekobot.app.data.local.ai.FusedSummaryFailure.Reason.SOURCE_CHANGED)
            val model = aiModelDao.getActiveByPurpose("compression") ?: aiModelDao.getActiveByPurpose("chat") ?: aiModelDao.getActive()
            CompanionMemoryStore(db).process(session,
                generate = { system, material -> generateExperienceArchive(sessionId, system, material) },
                generateStream = { system, material, callbacks -> generateExperienceArchive(sessionId, system, material, callbacks) },
                inputBudgetChars = (model?.maxContextLength ?: DEFAULT_AGENT_CONTEXT_TOKENS) - (model?.maxTokens ?: 4000) - 1000,
                recentTokenBudget = recentLimit, currentMessageId = messageId)
            true // The context builder independently requires durable progress before rebuilding.
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (failure: Exception) {
            val safe = com.nekobot.app.data.local.ai.FusedSummaryFailure.from(failure)
            com.nekobot.app.data.local.ai.fusedMemoryLog("warn", "summary_failed cause=${safe.reason.name}")
            throw safe
        }
    }

    private suspend fun validateCompanionArchiveSources(session: LocalSessionEntity,
        scope: com.nekobot.app.data.local.db.CompanionScopeEntity, rows: List<LocalMessageEntity>) {
        require(db.isOpen && db.companionMemoryDao().scope(scope.id)?.revision == scope.revision)
        val current = sessionDao.getById(session.id)
        require(current?.usesCompanionMemory() == true && current.characterId == scope.characterId)
        val forgotten = db.companionMemoryDao().forgotten(scope.id).toSet()
        for (row in rows) require(row.id !in forgotten && messageDao.getById(row.id)?.let {
            it.sessionId == session.id && !it.deleted && CompanionMemoryPolicy.fingerprint(it) == CompanionMemoryPolicy.fingerprint(row)
        } == true) { "归档期间来源已变化，未推进边界" }
    }

    /** Archive independent segments; there is no lifetime summary record or summary model call. */
    private suspend fun fusedRecentTokenBudget(session: LocalSessionEntity): Int {
        val chat = aiModelDao.getActiveByPurpose("chat") ?: aiModelDao.getActive()
        val available = (chat?.maxContextLength ?: DEFAULT_AGENT_CONTEXT_TOKENS) - (chat?.maxTokens ?: 4000) -
            sessionSystemPromptTokens(session) - estimateToolDefinitionsTokens(sessionAgentToolDefinitions(session.id)) - 1024
        return com.nekobot.app.data.local.ai.FusedCompanionPolicy.budgets(available,
            ServiceContainer.prefs.companionConsolidationSettings(db.dbName, session.id)).recent
    }

    private suspend fun archiveCompanionContext(
        session: LocalSessionEntity, maxContextTokens: Int, protectedMessageIds: Set<String>
    ): ContextCompressionResult {
        // 单会话角色只由发送前windowPlan触发；旧压缩入口不发起额外请求。
        if (session.usesFusedCompanionMemory()) return ContextCompressionResult(compressed = false)
        val store = CompanionMemoryStore(db)
        val scope = store.ensureScope(session)
        val dao = db.companionMemoryDao()
        val forgotten = dao.forgotten(scope.id).toSet()
        val pending = dao.unarchived(scope.id, Int.MAX_VALUE).filterNot { it.id in protectedMessageIds || it.id in forgotten || it.isLocalCommandMessage() }
        val split = splitLongConversationHistory(pending,
            maxRecentTokens = minOf(8_000, maxContextTokens / 4).coerceAtLeast(128))
        if (split.toSummarize.isEmpty()) return ContextCompressionResult(compressed = false)
        return try {
            val result = IncrementalExperienceArchiver(
                archiveDao = db.experienceArchiveDao(),
                generate = { system, material -> generateExperienceArchive(session.id, system, material) },
                characterId = session.characterId,
                validateSources = { rows -> validateCompanionArchiveSources(session, scope, rows) },
                commitGenerated = { candidate, ids, rows -> db.withTransaction {
                    validateCompanionArchiveSources(session, scope, rows)
                    db.experienceArchiveDao().saveGenerated(candidate, ids)
                }
                }
            ).archiveNewOldMessages(session.id, split.toSummarize, "", independentSegments = true)
            val end = result.processedThroughMessageId ?: return ContextCompressionResult(compressed = false)
            db.withTransaction {
                val latest = dao.scope(scope.id) ?: error("记忆范围已失效")
                require(latest.revision == scope.revision)
                val rowId = messageDao.cursorOf(end)?.rowId ?: error("原消息已删除")
                dao.saveScope(latest.copy(archiveRowId = rowId, archiveMessageId = end, error = null, updatedAt = nowIso()))
            }
            ContextCompressionResult(compressed = true)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            ContextCompressionResult(compressed = false, errorMessage = "独立经历归档未完成：${error.message}")
        }
    }

    /** Only called for newly archived old turns, never automatically for imported backlog. */
    private suspend fun generateExperienceArchive(
        sessionId: String,
        systemPrompt: String,
        userPrompt: String,
        streamCallbacks: LocalAiStreamCallbacks? = null
    ): String {
        val execution = executeChatOnceViaQueue(
            messages = listOf(
                mapOf("role" to "system", "content" to systemPrompt),
                mapOf("role" to "user", "content" to userPrompt)
            ),
            requestTag = sessionId,
            failoverPurpose = "compression",
            streamCallbacks = streamCallbacks,
            shouldStop = { streamCallbacks != null && activeGenerations[sessionId]?.isStopped == true }
        )
        recordFailoverTokenUsage(
            execution = execution,
            source = "agent_experience_archive",
            purpose = TokenStatsManager.PURPOSE_UTILITY
        )
        val result = execution.value
        if (result.error != null || result.content.isBlank()) {
            throw IllegalStateException(result.error ?: "模型未返回经历摘要")
        }
        if (streamCallbacks != null) LocalLogger.i("CompanionMemory", "summary_model session=$sessionId model=${execution.model.model.replace(Regex("[\\r\\n]"), " ").take(80)}")
        if (streamCallbacks != null && result.finishReason in setOf("length", "max_tokens", "MAX_TOKENS")) throw IncompleteMemoryStream("truncated")
        return result.content
    }

    /** 逐段压缩，确保当原始历史已很长时，摘要请求本身也不会越过模型上下文窗口。 */
    private suspend fun summarizeAgentHistory(
        previousSummary: String,
        messages: List<LocalMessageEntity>,
        maxContextTokens: Int,
        summaryPrompt: String = AGENT_CONTEXT_SUMMARY_PROMPT
    ): String? {
        val dialogText = messages.joinToString("\n") { message ->
            buildString {
                append('[')
                append(
                    when (message.role.lowercase()) {
                        "user" -> "用户"
                        "assistant" -> "Agent"
                        else -> message.role
                    }
                )
                append("] ")
                append(message.content)
                message.toolCallHistory?.takeIf(String::isNotBlank)?.let { toolHistory ->
                    append("\n[工具调用记录] ")
                    append(toolHistory)
                }
            }
        }
        val summaryLimit = minOf(
            AGENT_SUMMARY_MAX_CHARS,
            agentSummaryTokenBudget(maxContextTokens)
        )
        var rollingSummary = previousSummary.take(summaryLimit)
        var offset = 0
        while (offset < dialogText.length) {
            val chunkTokenBudget = (
                maxContextTokens - AGENT_SUMMARY_INPUT_OVERHEAD_TOKENS -
                    estimateLocalTextTokens(rollingSummary)
                ).coerceAtLeast(128)
            val nextOffset = nextAgentSummaryChunkEnd(dialogText, offset, chunkTokenBudget)
            val chunk = dialogText.substring(offset, nextOffset)
            val material = buildString {
                if (rollingSummary.isNotBlank()) {
                    append("此前压缩摘要：\n")
                    append(rollingSummary)
                    append("\n\n")
                }
                append("需要纳入的新历史：\n")
                append(chunk)
            }
            val execution = try {
                executeChatOnceViaQueue(
                    messages = listOf(
                        mapOf(
                            "role" to "system",
                            "content" to summaryPrompt
                        ),
                        mapOf("role" to "user", "content" to material)
                    ),
                    // 长历史的分段摘要单次请求可能很大，使用压缩专用的长超时。
                    failoverPurpose = "compression"
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 压缩失败不应中断本轮对话：返回 null，由调用方按"未压缩"继续。
                LocalLogger.w(TAG, R.string.log_repo_context_compress_failed, e.message)
                return null
            }
            recordFailoverTokenUsage(
                execution = execution,
                source = "agent_context_compression",
                purpose = TokenStatsManager.PURPOSE_UTILITY
            )
            val result = execution.value
            if (result.error != null || result.content.isBlank()) return null
            rollingSummary = result.content.trim().take(summaryLimit)
            offset = nextOffset
        }
        return rollingSummary.takeIf(String::isNotBlank)
    }

    /** 使用与本地用量统计相同的估算器，模型的 max_context_length 单位为 token。 */
    private fun LocalMessageEntity.agentContextTokenCount(): Int =
        AGENT_CONTEXT_MESSAGE_OVERHEAD_TOKENS +
            estimateLocalTextTokens(content) +
            estimateToolCallHistoryTokens(toolCallHistory)

    /** 摘要最多 2000 字；在小上下文模型上进一步缩小，确保总结请求自身能够发送。 */
    private fun agentSummaryTokenBudget(maxContextTokens: Int): Int = minOf(
        AGENT_SUMMARY_MAX_CHARS,
        (maxContextTokens - AGENT_SUMMARY_INPUT_OVERHEAD_TOKENS - 512).coerceAtLeast(256)
    )

    private fun nextAgentSummaryChunkEnd(text: String, start: Int, tokenBudget: Int): Int {
        var low = start + 1
        var high = text.length
        var result = start
        while (low <= high) {
            val middle = low + (high - low) / 2
            if (estimateLocalTextTokens(text.substring(start, middle)) <= tokenBudget) {
                result = middle
                low = middle + 1
            } else {
                high = middle - 1
            }
        }
        return result.coerceAtLeast(start + 1).coerceAtMost(text.length)
    }

    private fun String.removeAgentContextSummaryPrefix(): String =
        removePrefix(AGENT_CONTEXT_SUMMARY_PREFIX)
            .removePrefix(LEGACY_CONTEXT_SUMMARY_PREFIX)

    /**
     * 从归档会话末尾提取 N 轮对话回到当前会话。
     *
     * 本地模式：从 [LocalSessionEntity.archiveSessionId] 找到归档会话，
     * 取末尾 N 轮（user+assistant 配对），追加到当前会话消息列表末尾。
     */
    suspend fun restoreFromArchive(sessionId: String, turns: Int): Boolean = withContext(Dispatchers.IO) {
        val source = sessionDao.getById(sessionId) ?: return@withContext false
        val archiveId = source.archiveSessionId ?: return@withContext false
        val archiveMsgs = messageDao.listBySession(archiveId)
        if (archiveMsgs.isEmpty()) return@withContext false

        // 一轮 = 一条 user + 一条 assistant；从末尾取 N 轮
        val pairs = mutableListOf<List<LocalMessageEntity>>()
        var i = archiveMsgs.lastIndex
        while (i >= 0 && pairs.size < turns) {
            // 找到一对 user+assistant
            if (archiveMsgs[i].role == "assistant" && i > 0 && archiveMsgs[i - 1].role == "user") {
                pairs.add(0, listOf(archiveMsgs[i - 1], archiveMsgs[i]))
                i -= 2
            } else {
                i -= 1
            }
        }
        if (pairs.isEmpty()) return@withContext false

        val base = Instant.now()
        val toAppend = pairs.flatten().mapIndexed { idx, m ->
            val ts = base.plusMillis(idx.toLong()).toString()
            m.copy(id = UUID.randomUUID().toString(), sessionId = sessionId, timestamp = ts, createdAt = ts)
        }
        historyCopyMutationLock.withLock {
            invalidateHistoryCopy(sessionId)
            messageDao.upsertAll(toAppend)
        }
        sessionDao.touch(
            sessionId,
            lastMessage = toAppend.lastOrNull()?.content?.take(200) ?: "",
            count = messageDao.countBySession(sessionId),
            updatedAt = base.toString()
        )
        true
    }

    /** 获取归档会话及其消息（用于"查看归档"对话框）。 */
    suspend fun viewArchive(sessionId: String): Pair<Session?, List<Message>> = withContext(Dispatchers.IO) {
        val source = sessionDao.getById(sessionId) ?: return@withContext null to emptyList()
        val archiveId = source.archiveSessionId ?: return@withContext null to emptyList()
        val archiveSession = sessionDao.getById(archiveId)?.toSession()
        val archiveMsgs = messageDao.listBySession(archiveId).map { it.toMessage() }
        archiveSession to archiveMsgs
    }

    // ==================== 角色卡 ====================

    suspend fun saveCompanionAvatar(sessionId: String, characterId: String, png: ByteArray): String {
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        return withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
            val path = CompanionAvatarStore(db, requireNotNull(appContext).filesDir).save(sessionId, characterId, png)
            ServiceContainer.notifyCharacterChanged(characterId)
            path
        }
    }

    suspend fun listCharacters(): List<CharacterPreset> = withContext(Dispatchers.IO) {
        characterDao.listAll().map { it.toCharacterPreset() }
    }

    /** 普通角色和群聊只提供未被单会话窗口独占的角色。 */
    suspend fun listCharactersForSessionCreation(): List<CharacterPreset> = withContext(Dispatchers.IO) {
        // 旧版本删除窗口后可能留下悬空归属；这里先释放，角色才不会从新建入口里永久消失。
        db.withTransaction {
            CompanionCreation(db).releaseDanglingOwnership()
            characterDao.listForSessionCreation().map { it.toCharacterPreset() }
        }
    }

    suspend fun countHighAffectionCharacters(threshold: Int = 90): Int =
        withContext(Dispatchers.IO) {
            LocalRelationshipRepository(db.relationshipDao())
                .countCharactersAtOrAboveAffection(threshold)
        }

    fun observeCharacters(): Flow<List<LocalCharacterEntity>> = characterDao.observeAll()

    suspend fun getCharacter(id: String): CharacterPreset? = withContext(Dispatchers.IO) {
        characterDao.getById(id)?.toCharacterPreset()
    }

    suspend fun upsertCharacter(preset: CharacterPreset): CharacterPreset =
        withContext(Dispatchers.IO) {
            val now = nowIso()
            val entity = db.withTransaction {
                val incoming = preset.toEntity(now)
                incoming.copy(chatModelQueue = characterDao.getById(incoming.id)?.chatModelQueue).also { characterDao.upsert(it) }
            }
            // 同步刷新以该角色为主角的会话立绘快照，使会话列表/聊天头像跟随角色卡立绘变更
            val cid = preset.id?.takeIf { it.isNotBlank() }
            if (cid != null) {
                sessionDao.updatePortraitsByCharacterId(
                    characterId = cid,
                    portrait = entity.portrait,
                    characterAvatar = entity.avatar
                )
            }
            reportAchievementProgress(
                AchievementManager.Target.Metric.CHARACTERS,
                characterDao.count().toLong()
            )
            syncCompanionRoles { LianxuModule.roles.sync(entity.id, db.openHelper.databaseName) }
            entity.toCharacterPreset()
        }

    suspend fun deleteCharacter(id: String, link:RoleLink?=null, profile:String?=db.openHelper.databaseName) = withContext(Dispatchers.IO) {
        check(profile==db.openHelper.databaseName){"资料库已切换，请重新确认"}
        LianxuModule.roles.deleteHost(requireNotNull(db.openHelper.databaseName),id,link) { characterDao.deleteById(id) }
    }

    // ==================== 世界书 ====================

    suspend fun listWorldBooks(): List<WorldBook> = withContext(Dispatchers.IO) {
        worldBookDao.listAll().map { entity ->
            entity.toWorldBook().copy(entryCount = worldBookDao.countEntries(entity.id))
        }
    }

    suspend fun getWorldBook(id: String): WorldBook? = withContext(Dispatchers.IO) {
        worldBookDao.getById(id)?.toWorldBook()
    }

    suspend fun upsertWorldBook(book: WorldBook): WorldBook = withContext(Dispatchers.IO) {
        val now = nowIso()
        val entity = book.toEntity(now)
        // 保留现有条目：REPLACE 冲突策略会先 DELETE 旧行再 INSERT，触发外键 CASCADE 删除所有条目；
        // 这里先读出条目，upsert 后再插回，避免切换角色等场景下条目内容丢失
        val existingEntries = worldBookDao.listEntries(entity.id)
        worldBookDao.upsert(entity)
        if (existingEntries.isNotEmpty()) {
            worldBookDao.upsertEntries(existingEntries)
        }
        reportAchievementProgress(
            AchievementManager.Target.Metric.WORLD_BOOKS,
            worldBookDao.count().toLong()
        )
        entity.toWorldBook()
    }

    suspend fun deleteWorldBook(id: String) = withContext(Dispatchers.IO) {
        worldBookDao.deleteById(id)
    }

    suspend fun listEntries(bookId: String): List<WorldBookEntry> = withContext(Dispatchers.IO) {
        worldBookDao.listEntries(bookId).map { it.toEntry() }
    }

    suspend fun upsertEntry(bookId: String, entry: WorldBookEntry): WorldBookEntry =
        withContext(Dispatchers.IO) {
            val entity = entry.toEntity(bookId)
            worldBookDao.upsertEntry(entity)
            entity.toEntry()
        }

    suspend fun deleteEntry(id: String) = withContext(Dispatchers.IO) {
        worldBookDao.deleteEntryById(id)
    }

    /**
     * 世界书命中调试（本地模式）：按给定消息跑一次多源召回，不写库。
     *
     * 返回**全部**条目的评估结果（含未命中原因），回答「为什么这条没触发」。
     * 与真实注入一致地按角色过滤世界书；测试消息之外的召回源（助手回复 / 场景状态）
     * 在调试入口没有上下文，未命中原因里会明确说明。
     */
    suspend fun testWorldBookMatch(
        message: String,
        characterId: String?
    ): List<com.nekobot.app.data.model.WorldBookMatchDiagnostic> = withContext(Dispatchers.IO) {
        val trimmed = message.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()

        val books = if (characterId.isNullOrBlank()) {
            worldBookDao.listAll()
        } else {
            worldBookDao.listByCharacter(characterId)
        }
        if (books.isEmpty()) return@withContext emptyList()

        val entriesByBook = books.associate { book -> book.id to worldBookDao.listEntries(book.id) }
        val evaluations = com.nekobot.app.data.local.ai.WorldBookMatcher.diagnoseEntriesV2(
            context = com.nekobot.app.data.local.ai.WorldBookRecallContext(
                latestUserMessage = trimmed,
                characterId = characterId.orEmpty()
            ),
            worldBooks = books,
            entriesByBook = entriesByBook,
            characterId = characterId.orEmpty()
        )
        evaluations.map { evaluation ->
            val result = evaluation.result
            val entry = evaluation.entry
            val label = entry.comment?.takeIf { it.isNotBlank() }
                ?: LocalPromptBuilder.parseStringList(entry.keys).takeIf { it.isNotEmpty() }
                    ?.joinToString("/")
                ?: "(未命名条目)"
            com.nekobot.app.data.model.WorldBookMatchDiagnostic(
                entryId = entry.id,
                entryName = label,
                worldBookName = evaluation.bookName,
                worldBookId = evaluation.bookId,
                matchedKeywords = result?.matchedKeywords,
                triggerSources = result?.triggerSources,
                score = result?.score,
                contentPreview = entry.content?.take(200),
                skipReason = evaluation.skipReason
            )
        }
    }

    /** 加载某角色关联的所有世界书条目（含全局世界书）。 */
    suspend fun loadWorldBookEntries(characterId: String?): List<LocalWorldBookEntryEntity> =
        withContext(Dispatchers.IO) {
            if (characterId != null) {
                worldBookDao.listActiveEntriesForCharacter(characterId)
            } else {
                worldBookDao.listAllActiveEntries()
            }
        }

    // ==================== AI 生成（本地模式）====================

    /**
     * AI 生成角色卡：使用 chat 故障转移队列，按后端相同的 system prompt 生成。
     * @return 生成的 CharacterPreset（未持久化，由调用方决定 createCharacter 保存）
     */
    suspend fun hasLocalChatModelsForUtility(): Boolean = withContext(Dispatchers.IO) {
        queueFor("chat").isNotEmpty()
    }

    suspend fun aiGenerateCharacter(
        description: String,
        language: String = AiOutputLanguage.languageTag(),
        enableWebSearch: Boolean = true,
        onProgress: (com.nekobot.app.data.local.ai.CharacterCardReactProgress) -> Unit = {}
    ): CharacterPreset = withContext(Dispatchers.IO) {
        val systemPrompt = buildCharacterSystemPromptForLanguage(language)
        val runner = com.nekobot.app.data.local.ai.CharacterCardReactRunner(gson)

        suspend fun generateOnceWithoutTools(): JsonObject {
            val messages = listOf(
                mapOf("role" to "system", "content" to systemPrompt),
                mapOf(
                    "role" to "user",
                    "content" to "请根据以下描述创建角色卡。输出语言为${characterLanguageName(language)}：\n\n${description.trim()}"
                )
            )
            val execution = executeChatOnceViaQueue(messages, requestTag = "character_card_generate")
            recordFailoverTokenUsage(
                execution, "utility", TokenStatsManager.PURPOSE_UTILITY, sessionId = ""
            )
            return runner.extractCharacterJson(execution.value.content)
                ?: JsonParser.parseString(stripMarkdownCodeFence(execution.value.content)).asJsonObject
        }

        val obj: JsonObject = if (enableWebSearch) {
            try {
                val toolExecutor = LocalAgentToolExecutor(
                    sessionId = "character_card_react",
                    workspaceRoot = null,
                    authorizationManager = localExecAuthorizationManager,
                    onConfirmationRequired = {},
                    thinkingHistoryProvider = { emptyList() }
                )
                val networkAllowed = ServiceContainer.prefs.agentNetworkAccessEnabled
                runner.run(
                    description = description,
                    languageName = characterLanguageName(language),
                    baseSystemPrompt = systemPrompt,
                    executeTool = { toolName, args ->
                        if (!networkAllowed) {
                            mapOf("success" to false, "error" to "网络访问已在 Agent 设置中关闭，请基于已有知识直接创作角色卡。")
                        } else {
                            toolExecutor.execute(toolName, args)
                        }
                    },
                    generate = { msgs, tools ->
                        val extra = if (!tools.isNullOrEmpty()) mapOf<String, Any?>("tools" to tools) else emptyMap()
                        val execution = executeChatOnceViaQueue(
                            messages = msgs,
                            extra = extra,
                            requestTag = "character_card_react"
                        )
                        recordFailoverTokenUsage(
                            execution, "utility", TokenStatsManager.PURPOSE_REACT, sessionId = ""
                        )
                        val result = execution.value
                        com.nekobot.app.data.local.ai.CharacterCardReactReply(
                            content = result.content,
                            toolCalls = result.toolCalls,
                            reasoningContent = result.thinkingContent,
                            reasoningSignature = result.thinkingSignature
                        )
                    },
                    onProgress = onProgress
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // 个别模型/网关不支持 function-calling 或输出格式异常时，回退为单次无工具生成，保证可用性
                onProgress(
                    com.nekobot.app.data.local.ai.CharacterCardReactProgress(
                        com.nekobot.app.data.local.ai.CharacterCardReactProgress.Stage.WRITING
                    )
                )
                generateOnceWithoutTools()
            }
        } else {
            generateOnceWithoutTools()
        }
        // 填充默认值，与后端保持一致
        val defaultState = JsonObject().apply {
            addProperty("affection", 50)
            addProperty("trust", 50)
            addProperty("familiarity", 30)
            addProperty("dependency", 30)
            addProperty("security", 50)
            addProperty("mood", "开心")
        }
        val stateEl = obj.get("state")
        val mergedState = if (stateEl != null && stateEl.isJsonObject) {
            val s = stateEl.asJsonObject
            defaultState.keySet().forEach { k ->
                if (!s.has(k) || s.get(k).isJsonNull) s.add(k, defaultState.get(k))
            }
            s
        } else defaultState
        obj.add("state", mergedState)
        if (!obj.has("portrait") || obj.get("portrait").isJsonNull) obj.addProperty("portrait", "")
        gson.fromJson(obj, CharacterPreset::class.java)
    }

    /** 使用本地 AI 翻译角色卡字段，不持久化，由详情页回填后交给用户确认保存。 */
    suspend fun aiTranslateCharacter(character: CharacterPreset, targetLanguage: String): CharacterPreset = withContext(Dispatchers.IO) {
        val languageName = characterLanguageName(targetLanguage)
        val translatableFields = listOf(
            "name", "description", "basicInfo", "personality", "scenario", "firstMessage",
            "exampleDialogues", "responseFormat", "rules", "tags", "systemPrompt"
        )
        val source = gson.toJsonTree(character).asJsonObject
        source.remove("id")
        source.remove("avatar")
        source.remove("portrait")
        source.remove("state")
        val systemPrompt = """
            你是专业的角色卡翻译器。请将输入 JSON 中的角色卡内容翻译为 $languageName。
            只翻译字段值，不改变 JSON 字段名、数据类型或字段结构。只返回一个 JSON 对象，不要 Markdown 或解释。
            必须翻译的字段：${translatableFields.joinToString(", ")}。
            保留 {{user}}、{{char}}、<user>、<assistant>、Markdown 标记、变量、占位符和换行结构；不要翻译头像图标、图片路径、ID、数值状态。
            空字段保持为空，数组字段仍然返回数组。请让名字、首条消息、示例对话和行为规则自然符合目标语言。
        """.trimIndent()
        val messages = listOf(
            mapOf("role" to "system", "content" to systemPrompt),
            mapOf("role" to "user", "content" to "请翻译以下角色卡 JSON，只返回翻译后的字段 JSON：\n\n${source}")
        )
        val execution = executeChatOnceViaQueue(messages)
        val result = execution.value
        recordFailoverTokenUsage(
            execution, "web", TokenStatsManager.PURPOSE_UTILITY, sessionId = ""
        )
        val translated = JsonParser.parseString(stripMarkdownCodeFence(result.content)).asJsonObject
        val merged = gson.toJsonTree(character).asJsonObject
        translatableFields.forEach { field ->
            if (translated.has(field) && !translated.get(field).isJsonNull) {
                merged.add(field, translated.get(field))
            }
        }
        gson.fromJson(merged, CharacterPreset::class.java)
    }

    /**
     * 轻量一次性文本生成：走与工具任务相同的模型队列，不写会话、不建消息。
     *
     * 目前用于会话页的 AI 问候语。调用方需自行处理异常，并在失败时回退本地文案。
     */
    suspend fun generateUtilityLine(
        systemPrompt: String,
        userPrompt: String,
        tag: String = "utility",
        /** Token 记录里的来源标识：不要用 "web"，否则会被显示成「联网搜索」。 */
        source: String = "utility"
    ): String = withContext(Dispatchers.IO) {
        val execution = executeChatOnceViaQueue(
            messages = listOf(
                mapOf("role" to "system", "content" to systemPrompt),
                mapOf("role" to "user", "content" to userPrompt)
            ),
            requestTag = tag,
            failoverPurpose = "utility"
        )
        // 一次性文本不属于任何会话：显式传空，避免污染上一个聊天会话的统计
        recordFailoverTokenUsage(
            execution, source, TokenStatsManager.PURPOSE_UTILITY, sessionId = ""
        )
        execution.value.content.trim()
    }

    /**
     * 根据全局 Agent 长期记忆生成新会话欢迎页的四条起步候选。
     *
     * 走一次性文本生成通道（purpose=utility），不写会话、不建消息；模型不可用或
     * 返回不合法时抛出异常，由调用方回退到本地默认候选。
     */
    suspend fun generateAgentWelcomeSuggestions(memory: String): List<String> =
        withContext(Dispatchers.IO) {
            val execution = executeChatOnceViaQueue(
                messages = listOf(
                    mapOf("role" to "system", "content" to AgentWelcomeSuggestions.buildSystemPrompt()),
                    mapOf("role" to "user", "content" to AgentWelcomeSuggestions.buildUserPrompt(memory))
                ),
                requestTag = "agent_welcome",
                failoverPurpose = "utility"
            )
            recordFailoverTokenUsage(
                execution, "agent_welcome", TokenStatsManager.PURPOSE_UTILITY, sessionId = ""
            )
            AgentWelcomeSuggestions.parse(execution.value.content)
        }

    /**
     * AI 随机生成角色灵感条目（标题 + 描述 + 标签）。
     * 使用 chat 故障转移队列，生成 3 个互不重复、风格差异明显的角色灵感。
     * @return 生成的角色灵感列表
     */
    suspend fun aiGenerateRandomCharacterIdeas(): List<RandomCharacterIdea> = withContext(Dispatchers.IO) {
        val systemPrompt = buildRandomCharacterIdeasSystemPrompt()
        val messages = listOf(
            mapOf("role" to "system", "content" to systemPrompt),
            mapOf("role" to "user", "content" to "请随机生成 3 个角色灵感，要求风格差异明显、有创意，每个灵感都要包含标题、简短描述和 2-4 个标签。只返回 JSON，不要任何额外说明。")
        )
        val execution = executeChatOnceViaQueue(messages)
        val result = execution.value
        recordFailoverTokenUsage(
            execution, "web", TokenStatsManager.PURPOSE_UTILITY, sessionId = ""
        )
        val content = stripMarkdownCodeFence(result.content)
        val parsed = JsonParser.parseString(content).asJsonObject
        val arr = parsed.get("ideas")?.takeIf { it.isJsonArray }?.asJsonArray
            ?: throw IllegalStateException("AI 未生成有效角色灵感")
        val ideas = mutableListOf<RandomCharacterIdea>()
        for (el in arr) {
            if (!el.isJsonObject) continue
            val o = el.asJsonObject
            val title = o.get("title")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            val description = o.get("description")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            if (title.isBlank() || description.isBlank()) continue
            val tags = o.get("tags")?.takeIf { it.isJsonArray }?.asJsonArray
                ?.mapNotNull { it.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString?.trim() }
                ?.filter { it.isNotBlank() }
                ?: emptyList()
            ideas.add(RandomCharacterIdea(title, description, tags))
        }
        if (ideas.isEmpty()) throw IllegalStateException("AI 返回的角色灵感为空")
        ideas
    }

    /**
     * AI 批量生成世界书条目：使用 chat 故障转移队列生成 5-10 个条目并立即持久化。
     * @return 生成的条目列表（已写入数据库）
     */
    suspend fun aiGenerateWorldBookEntries(bookId: String, topic: String?): List<WorldBookEntry> =
        withContext(Dispatchers.IO) {
            val book = worldBookDao.getById(bookId)
                ?: throw IllegalStateException("世界书不存在")
            // 收集绑定角色的信息
            val charInfos = mutableListOf<String>()
            book.characterId?.takeIf { it.isNotBlank() }?.let { cid ->
                val c = characterDao.getById(cid)
                if (c != null) {
                    charInfos.add(
                        buildString {
                            append("【${c.name ?: "未命名角色"}】\n")
                            c.description?.takeIf { it.isNotBlank() }?.let { append("描述: $it\n") }
                            c.basicInfo?.takeIf { it.isNotBlank() }?.let { append("基本信息: $it\n") }
                            c.personality?.takeIf { it.isNotBlank() }?.let { append("性格: $it\n") }
                            c.scenario?.takeIf { it.isNotBlank() }?.let { append("背景设定: $it\n") }
                            c.rules?.takeIf { it.isNotBlank() }?.let {
                                val rulesText = try {
                                    JsonParser.parseString(it).asJsonArray.joinToString(", ") { r -> r.asString }
                                } catch (_: Exception) { it }
                                append("行为规则: $rulesText")
                            }
                        }
                    )
                }
            }
            val systemPrompt = buildWorldBookSystemPrompt(charInfos, topic)
            val userMsg = buildString {
                append("请为世界书「${book.name ?: "未命名"}」生成世界观条目。")
                book.description?.takeIf { it.isNotBlank() }?.let { append("\n世界书描述：$it") }
                topic?.takeIf { it.isNotBlank() }?.let { append("\n主题方向：$it") }
                if (charInfos.isEmpty() && topic.isNullOrBlank()) {
                    append("\n（未绑定角色也未指定主题，请根据世界书名称自由发挥）")
                }
            }
            val messages = listOf(
                mapOf("role" to "system", "content" to systemPrompt),
                mapOf("role" to "user", "content" to userMsg)
            )
            val execution = executeChatOnceViaQueue(messages)
            val result = execution.value
            recordFailoverTokenUsage(
            execution, "web", TokenStatsManager.PURPOSE_UTILITY, sessionId = ""
        )
            val content = stripMarkdownCodeFence(result.content)
            val parsed = JsonParser.parseString(content).asJsonObject
            val arr = parsed.get("entries")?.takeIf { it.isJsonArray }?.asJsonArray
                ?: throw IllegalStateException("AI 未生成有效条目")
            val created = mutableListOf<WorldBookEntry>()
            for (el in arr) {
                if (!el.isJsonObject) continue
                val o = el.asJsonObject
                val keysEl = o.get("keywords") ?: o.get("keys")
                val keys = keysEl?.takeIf { it.isJsonArray }?.asJsonArray
                    ?.map { it.asString } ?: emptyList()
                val contentStr = o.get("content")?.takeIf { !it.isJsonNull }?.asString ?: ""
                if (contentStr.isBlank()) continue
                val priority = o.get("priority")?.takeIf { !it.isJsonNull }?.asInt ?: 10
                val position = o.get("position")?.takeIf { !it.isJsonNull }?.asString ?: "before_char"
                val triggerSources = o.get("trigger_sources")
                    ?.takeIf { it.isJsonArray }
                    ?.asJsonArray
                    ?.mapNotNull { it.takeIf { value -> value.isJsonPrimitive }?.asString }
                val stateTriggers = o.get("state_triggers")
                    ?.takeIf { it.isJsonObject }
                    ?.let { value ->
                        val type = object : TypeToken<Map<String, List<String>>>() {}.type
                        runCatching {
                            gson.fromJson<Map<String, List<String>>>(value, type)
                        }.getOrNull()
                    }
                val entry = WorldBookEntry(
                    id = UUID.randomUUID().toString(),
                    keys = keys.takeIf { it.isNotEmpty() },
                    content = contentStr,
                    comment = o.get("comment")?.takeIf { !it.isJsonNull }?.asString,
                    enabled = true,
                    constant = o.get("always_on")?.takeIf { !it.isJsonNull }?.asBoolean ?: false,
                    selective = true,
                    priority = priority,
                    position = position,
                    caseSensitive = false,
                    triggerSources = triggerSources,
                    stateTriggers = stateTriggers,
                    matchMode = o.get("match_mode")?.takeIf { !it.isJsonNull }?.asString ?: "any",
                    entryType = o.get("entry_type")?.takeIf { !it.isJsonNull }?.asString ?: "lore"
                )
                val saved = upsertEntry(bookId, entry)
                created.add(saved)
            }
            created
        }

    /** 剥离可能的 markdown 代码块围栏，返回纯 JSON 字符串 */
    private fun stripMarkdownCodeFence(raw: String): String {
        val trimmed = raw.trim()
        val regex = Regex("```(?:json)?\\s*([\\s\\S]*?)\\s*```")
        return regex.find(trimmed)?.groupValues?.get(1)?.trim() ?: trimmed
    }

    /** 角色卡 AI 生成的 system prompt（与后端 personality.py 一致） */
    private fun buildCharacterSystemPrompt(): String = """你是一个角色卡生成专家。用户会描述一个角色，你需要根据描述生成一个完整的角色卡JSON。

你必须严格按照以下JSON格式返回（不要包含任何额外的文字说明，只返回JSON）：

{
    "name": "角色名称",
    "description": "简短角色描述（用于卡片显示，20字以内）",
    "avatar": "fas fa-star（FontAwesome图标类名，从以下选择最合适的：fas fa-cat, fas fa-dragon, fas fa-hat-wizard, fas fa-skull, fas fa-robot, fas fa-user-secret, fas fa-user-ninja, fas fa-user-astronaut, fas fa-user-graduate, fas fa-user-tie, fas fa-user, fas fa-crown, fas fa-heart, fas fa-star, fas fa-moon, fas fa-sun, fas fa-fire, fas fa-ghost, fas fa-magic, fas fa-shield-haltered, fas fa-wand-sparkles）",
    "tags": ["标签1", "标签2", "标签3"],
    "basicInfo": "角色的基本资料（身高、年龄、职业、外貌、喜好等），每行一项",
    "personality": "性格特点的详细描述",
    "scenario": "角色的背景故事和世界观设定",
    "firstMessage": "新会话中AI自动发送的第一条消息（要符合角色风格）",
    "exampleDialogues": "<user>用户消息示例\n<assistant>角色回复示例（要符合角色风格和语气）",
    "responseFormat": "期望的回复格式描述，如：（动作描写）对话内容【心情/附加信息】",
    "rules": ["行为规则1", "行为规则2", "行为规则3"],
    "state": {
        "affection": 50,
        "trust": 50,
        "familiarity": 30,
        "dependency": 30,
        "security": 50,
        "mood": "开心"
    }
}

要求：
1. name 必须有创意且贴合描述
2. tags 至少3个，最多5个
3. basicInfo 要具体详细，包含形象特征
4. personality 要生动、有层次
5. scenario 要有沉浸感
6. firstMessage 要符合角色性格，自然不做作
7. exampleDialogues 至少包含2轮对话示例
8. rules 要覆盖角色行为约束和特色
9. state 中的关系初始值必须根据角色设定合理设置：
   - affection（好感）：根据角色对用户的初始态度设置（0-100）
   - trust（信任）：根据角色对用户的初始信任程度设置（0-100）
   - familiarity（熟悉）：根据角色与用户的初始熟悉度设置（0-100）
   - dependency（依赖）：根据角色对用户的初始依赖程度设置（0-100）
   - security（安全感）：根据角色在关系中的初始安全感设置（0-100）
   - mood（心情）：根据角色当前心情设置
10. 所有字段都用中文填写"""

    /** 随机角色灵感 AI 生成的 system prompt */
    /** 在基础角色卡规则后追加语言约束，避免只改变用户描述而导致输出仍固定为中文。 */
    private fun buildCharacterSystemPromptForLanguage(language: String): String {
        val languageName = characterLanguageName(language)
        return buildCharacterSystemPrompt() + "\n\n重要语言要求：JSON 字段名保持英文，但所有字段值（角色名、描述、设定、示例对话、规则和 mood）必须使用$languageName。不要混用其他语言。"
    }

    private fun characterLanguageName(language: String): String = when (language.lowercase(Locale.ROOT)) {
        "en" -> "English"
        "ja" -> "日本語"
        "ko" -> "한국어"
        "zh-tw", "zh-hant", "zh-hk", "zh-mo" -> "繁體中文"
        else -> "中文"
    }

    private fun buildRandomCharacterIdeasSystemPrompt(): String = """你是一个角色创作灵感助手。请随机生成 3 个风格迥异、有创意的角色灵感条目。

你必须严格按照以下 JSON 格式返回，不要包含任何额外文字说明：

{
    "ideas": [
        {
            "title": "角色灵感标题（4-10 字，有吸引力）",
            "description": "角色核心特点的简短描述（20-40 字，突出个性与场景感）",
            "tags": ["标签1", "标签2", "标签3"]
        }
    ]
}

要求：
1. 3 个灵感风格差异明显（如治愈系、傲娇系、神秘系、冒险系、腹黑系、元气系等）
2. title 简洁有辨识度
3. description 要有画面感，让用户一眼想聊
4. tags 2-4 个，准确概括角色标签
5. 所有内容用${AiOutputLanguage.languageName()}填写

${AiOutputLanguage.directive()}"""

    /** 世界书 AI 生成的 system prompt（与后端 world_book.py 一致） */
    private fun buildWorldBookSystemPrompt(charInfos: List<String>, topic: String?): String {
        val charSection = if (charInfos.isNotEmpty()) {
            "\n\n以下是已绑定的角色信息，请根据这些角色的世界观和设定来生成内容：\n\n" + charInfos.joinToString("\n\n")
        } else ""
        val topicSection = if (!topic.isNullOrBlank()) "\n\n用户指定的主题/方向：$topic" else ""
        return """你是一个世界观设定专家。请为一个世界书生成条目。

每个条目包含以下字段：
- name: 条目名称（简短有辨识度）
- keywords: 关键词列表（3-5个，用于在用户消息中匹配触发此条目）
- content: 注入内容（当关键词命中时，这段内容会被注入到 AI 的提示词中，帮助 AI 理解世界观）
- match_mode: "any"（任一关键词命中即触发）或 "all"（全部命中才触发）
- priority: 优先级数字（0-100，越高越优先注入）
- entry_type: 条目类型，可选值：
  - "lore" 世界观设定
  - "location" 地点
  - "npc" NPC角色
  - "faction" 阵营/组织
  - "relationship" 角色与用户关系
  - "rule" 世界规则
  - "style" 叙事风格
  - "event" 剧情事件
  - "secret" 隐藏真相（不会被助手回复自动触发）
- trigger_sources: 触发源列表，可选值：
  - "user" 用户消息触发（默认）
  - "assistant_recent" 助手最近回复触发（用于维持场景连续性）
  - "history" 历史上下文触发
  - "scene_state" 场景状态触发
  一般条目用 ["user"]，地点/NPC/事件类建议加上 "assistant_recent" 和 "scene_state"
- state_triggers: 可选动态条件对象，例如 {"affection":[">=60"],"location":["白塔"],"time_of_day":["night"]}；
  可用字段包括 mood、energy、affection、trust、location、hour、time_of_day、weekday、plot_node、plot_level
- weight: 额外权重（0-50，用于微调优先级）
- always_on: 是否常驻注入（true/false，只有核心规则才设为true）
- cooldown_turns: 冷却轮数（命中后需间隔多少轮才能再次触发，0=无冷却）

请生成 5-10 个条目，覆盖该世界观的核心设定。
$charSection$topicSection

你必须严格按照以下JSON格式返回（不要包含任何额外的文字说明，只返回JSON）：

{
    "entries": [
        {
            "name": "条目名称",
            "keywords": ["关键词1", "关键词2", "关键词3"],
            "content": "当用户消息命中关键词时注入的内容...",
            "match_mode": "any",
            "priority": 50,
            "entry_type": "lore",
            "trigger_sources": ["user"],
            "state_triggers": {},
            "weight": 0,
            "always_on": false,
            "cooldown_turns": 0
        }
    ]
}

要求：
1. keywords 应该是用户聊天中可能出现的词语，不要太生僻
2. content 要具体、有信息量，帮助 AI 角色扮演时理解世界观
3. 优先级根据条目重要程度分配（核心设定 > 细节设定）
4. 如果有绑定角色，生成的设定要与角色背景契合
5. entry_type 和 trigger_sources 要根据条目内容合理选择
6. 地点、NPC、事件类条目的 trigger_sources 建议包含 "assistant_recent"
7. secret 类型不要设置 "assistant_recent" 触发源，防止提前暴露
8. 所有生成内容（条目名称、关键词、注入内容）使用${AiOutputLanguage.languageName()}书写

${AiOutputLanguage.directive()}
"""
    }

    // ==================== AI 模型 ====================

    fun observeAiModels(): Flow<List<LocalAiModelEntity>> = aiModelDao.observeAll()

    fun observeActiveModel(): Flow<LocalAiModelEntity?> = aiModelDao.observeActive()

    /** 首次升级后把 Room 中遗留的明文模型、MCP 和 API Key 凭据原位改写为 Keystore 密文。 */
    suspend fun migrateStoredSecrets() {
        aiModelDao.migrateStoredSecrets()
        db.mcpServerDao().migrateStoredSecrets()
        db.apiKeyDao().migrateStoredSecrets()
    }

    suspend fun listAiModels(): List<LocalAiModelEntity> = withContext(Dispatchers.IO) {
        aiModelDao.listAll()
    }

    /** 新建 Agent 时预览实际队列，无需用占位会话读取偏好。 */
    suspend fun getDraftChatModels(workspaceSetId: String?): SessionChatModels = withContext(Dispatchers.IO) {
        val projectModel = workspaceSetId?.let { db.workspaceSetDao().getById(it)?.projectData()?.modelId }
        val models = com.nekobot.app.data.local.ai.applySessionModelOrder(queueFor("chat"), listOfNotNull(projectModel))
        SessionChatModels(models.map { SessionChatModel(it.id, it.name, it.model, it.priority) })
    }

    suspend fun getSessionChatModels(sessionId: String): com.nekobot.app.data.model.SessionChatModels =
        withContext(Dispatchers.IO) {
            val session = sessionDao.getById(sessionId)
            val characterQueue = if (session?.sessionMode.equals("group", ignoreCase = true)) null
                else characterChatQueue(session?.characterId)
            val models = characterQueue ?: queueFor("chat")
            val order = ServiceContainer.prefs.getSessionChatModelOrder(sessionId, db.dbName)
            val effectiveOrder = preferredChatOrder(session, models, order)
            com.nekobot.app.data.model.SessionChatModels(
                models = (characterQueue ?: com.nekobot.app.data.local.ai.applySessionModelOrder(models, effectiveOrder)).map {
                    com.nekobot.app.data.model.SessionChatModel(it.id, it.name, it.model, it.priority)
                },
                customized = characterQueue != null || models.any { it.id in order },
                characterQueueConfigured = characterQueue != null
            )
        }

    suspend fun setSessionChatModel(sessionId: String, modelId: String?): com.nekobot.app.data.model.SessionChatModels =
        withContext(Dispatchers.IO) {
            require(sessionDao.getById(sessionId) != null)
            val queue = getSessionChatModels(sessionId)
            require(!queue.characterQueueConfigured) { "这个角色已设置独立模型队列，请在角色的聊天模型设置中修改。" }
            val models = queue.models
            require(modelId == null || models.any { it.id == modelId })
            val order = if (modelId == null) emptyList() else queue.withPrimary(modelId).models.map { it.id }
            ServiceContainer.prefs.setSessionChatModelOrder(sessionId, order, db.dbName)
            getSessionChatModels(sessionId)
        }

    suspend fun getActiveModel(): LocalAiModelEntity? = withContext(Dispatchers.IO) {
        aiModelDao.getActive()
    }

    suspend fun getRoutedModel(
        sessionId: String,
        prompt: String,
        attachments: List<Map<String, Any>> = emptyList()
    ): LocalAiModelEntity? = withContext(Dispatchers.IO) {
        routedChatQueue(sessionId, prompt, attachments).firstOrNull()
            ?: aiModelDao.getActive()
    }

    /** 获取指定 purpose 的激活模型。未指定 purpose 时回退到默认 chat。 */
    suspend fun getActiveModel(purpose: String): LocalAiModelEntity? = withContext(Dispatchers.IO) {
        val p = purpose.ifBlank { "chat" }
        aiModelDao.getActiveByPurpose(p) ?: aiModelDao.getActive()
    }

    /** 获取指定 purpose 下所有启用的模型（按 priority 升序，用于故障转移队列）。 */
    suspend fun listModelsByPurpose(purpose: String): List<LocalAiModelEntity> = withContext(Dispatchers.IO) {
        aiModelDao.listByPurpose(purpose.ifBlank { "chat" })
    }

    suspend fun upsertAiModel(model: LocalAiModelEntity) = withContext(Dispatchers.IO) {
        aiModelDao.upsert(model)
    }

    suspend fun setActiveModel(id: String) = withContext(Dispatchers.IO) {
        aiModelDao.setActive(id)
    }

    /** 启用/停用模型：停用后该模型不再进入故障转移队列（listByPurpose 带 enabled = 1 过滤）。 */
    suspend fun setModelEnabled(id: String, enabled: Boolean) = withContext(Dispatchers.IO) {
        aiModelDao.setEnabled(id, enabled)
    }

    /** 设置指定 purpose 的激活模型，同 purpose 下其他模型自动取消激活。 */
    suspend fun setActiveModelForPurpose(id: String, purpose: String) = withContext(Dispatchers.IO) {
        val p = purpose.ifBlank { "chat" }
        // 若目标模型 purpose 与传入 purpose 不一致，则先校正
        val target = aiModelDao.getById(id)
        if (target != null && target.purpose != p) {
            aiModelDao.upsert(target.copy(purpose = p))
        }
        aiModelDao.setActiveForPurpose(id, p)
    }

    suspend fun deleteAiModel(id: String) = withContext(Dispatchers.IO) {
        aiModelDao.deleteById(id)
    }

    suspend fun testModel(model: LocalAiModelEntity): LocalAiResult {
        if (model.purpose == "live") {
            val result = com.nekobot.app.data.local.ai.RealtimeVoiceClient()
                .testConnection(model.toRealtimeModelConfig())
            return result.fold(
                onSuccess = {
                    LocalAiResult(
                        content = "Realtime WebSocket 连接成功",
                        usedModelId = model.id,
                        usedModelName = model.name,
                        usedModelActualName = model.model
                    )
                },
                onFailure = {
                    LocalAiResult(
                        content = "",
                        error = it.message ?: "Realtime 连接失败",
                        usedModelId = model.id,
                        usedModelName = model.name,
                        usedModelActualName = model.model
                    )
                }
            )
        }
        return aiClient.testModel(model)
    }

    suspend fun fetchAvailableModels(
        baseUrl: String,
        apiKey: String,
        protocol: String,
        appendBaseUrlPath: Boolean,
        proxyUrl: String = ""
    ): List<String> =
        withContext(Dispatchers.IO) {
            aiClient.fetchAvailableModels(baseUrl, apiKey, protocol, appendBaseUrlPath, proxyUrl)
        }

    /**
     * 本地 STT 语音识别：通过故障转移队列调用 purpose=stt 模型，将音频字节数组转为文字。
     *
     * 队列执行：按 (priority, createdAt) 升序逐个尝试，自动跳过冷却中/超限额的模型。
     *
     * @param audioBytes 音频字节（mp3/wav/m4a 等）
     * @param filename 文件名（用于 multipart 上传字段）
     * @param language 语言提示（如 "zh"），可为空
     * @return 识别结果文本，失败抛异常
     */
    suspend fun transcribeSpeech(
        audioBytes: ByteArray,
        filename: String = "audio.m4a",
        language: String? = "zh"
    ): String = withContext(Dispatchers.IO) {
        val queue = queueFor("stt")
        if (queue.isEmpty()) {
            throw IllegalStateException("未配置 STT 模型，请在 AI 配置中心启用 purpose=stt 的模型")
        }
        val exec = try {
            failoverCoordinator.execute(queue, "stt") { model ->
                aiClient.transcribeSpeech(model, audioBytes, filename, language)
            }
        } catch (e: FailoverAllFailedException) {
            throw IllegalStateException(e.message ?: "STT 全部模型失败")
        }
        // STT 通常无 token 用量；若返回结果携带 usage，则按 purpose=chat 记账
        exec.value.usage.takeIf { it.isNotEmpty() }?.let { u ->
            val input = u["prompt_tokens"] ?: u["input_tokens"] ?: 0
            val output = u["completion_tokens"] ?: u["output_tokens"] ?: 0
            if (input > 0 || output > 0) {
                appendTokenUsageRecord(
                    sessionId = currentSessionId,
                    model = exec.model.name,
                    actualModel = exec.model.model,
                    inputTokens = input,
                    outputTokens = output,
                    timestamp = nowIso(),
                    source = "stt",
                    purpose = TokenStatsManager.PURPOSE_CHAT
                )
            }
        }
        exec.value.content
    }

    // ==================== 故障转移队列驱动的多媒体生成 ===================

    /**
     * 本地 TTS 语音合成：通过故障转移队列调用 purpose=tts 模型。
     * 返回缓存到 cacheDir/tts/ 的音频文件 URI。
     *
     * @param text 待合成文本
     * @param voice OpenAI 兼容音色（如 "alloy"/"nova"/"echo"），默认 "alloy"
     * @param speed 语速倍率，默认 1.0
     * @return [LocalAudioResult] 包含缓存 URI 与所用模型信息
     */
    suspend fun synthesizeAudio(
        text: String,
        voice: String? = null,
        speed: Float? = null,
        pitch: Float? = null,
        volume: Float? = null,
        modelId: String? = null
    ): LocalAudioResult = withContext(Dispatchers.IO) {
        val defaultQueue = queueFor("tts")
        val requested = modelId
            ?.takeIf { it.isNotBlank() }
            ?.let { aiModelDao.getById(it) }
            ?.takeIf { it.enabled && it.purpose == "tts" }
        val queue = if (requested == null) {
            defaultQueue
        } else {
            listOf(requested) + defaultQueue.filterNot { it.id == requested.id }
        }
        if (queue.isEmpty()) {
            throw IllegalStateException("未配置 TTS 模型，请在 AI 配置中心启用 purpose=tts 的模型")
        }
        val exec = try {
            failoverCoordinator.execute(queue, "tts") { model ->
                aiClient.synthesizeSpeech(model, text, voice, speed, pitch, volume)
            }
        } catch (e: FailoverAllFailedException) {
            throw IllegalStateException(e.message ?: "TTS 全部模型失败")
        }
        val filesDir = appContext?.filesDir
            ?: throw IllegalStateException("应用上下文未初始化，无法保存 TTS 音频")
        val format = com.nekobot.app.data.local.ai.generatedAudioFormat(exec.value, exec.model.ttsFormat)
        val cacheFile = File(filesDir, "tts/${UUID.randomUUID()}.${format.extension}").apply {
            parentFile?.mkdirs()
            writeBytes(exec.value)
        }
        LocalAudioResult(
            cacheUri = android.net.Uri.fromFile(cacheFile).toString(),
            mimeType = format.mimeType,
            usedModelId = exec.model.id,
            usedModelName = exec.model.name
        )
    }

    suspend fun updateMessageAudioUrl(messageId: String, audioUrl: String?) =
        withContext(Dispatchers.IO) {
            messageDao.updateAudioUrl(messageId, audioUrl, nowIso())
        }

    /** 按实际选择的 TTS 模型加载目录及已上传的自定义音色。 */
    suspend fun listLocalTtsVoices(modelId: String? = null): List<TtsVoice> = withContext(Dispatchers.IO) {
        val model = modelId?.takeIf { it.isNotBlank() }?.let { aiModelDao.getById(it) }
            ?: queueFor("tts").firstOrNull() ?: return@withContext emptyList()
        val provider = com.nekobot.app.data.local.ai.MultimodalProviderSupport.ttsProvider(model)
        (com.nekobot.app.data.local.ai.TtsVoiceCatalog.voices(provider, model.ttsVoice) +
            ServiceContainer.prefs.getCustomTtsVoices(model.id)).distinctBy { it.id }
    }

    suspend fun uploadLocalTtsVoice(
        file: okhttp3.MultipartBody.Part,
        customName: okhttp3.RequestBody,
        text: okhttp3.RequestBody,
        modelId: String?,
        displayName: String
    ): TtsVoice = withContext(Dispatchers.IO) {
        val model = modelId?.takeIf { it.isNotBlank() }?.let { aiModelDao.getById(it) }
            ?: queueFor("tts").firstOrNull()
            ?: throw IllegalStateException("未配置 TTS 模型")
        val id = aiClient.uploadTtsVoice(model, file, customName, text)
        TtsVoice(id = id, name = displayName, custom = true,
            provider = com.nekobot.app.data.local.ai.MultimodalProviderSupport.ttsProvider(model)).also {
            ServiceContainer.prefs.addCustomTtsVoice(model.id, it)
        }
    }

    /**
     * 消息生图前的可选预处理：用 purpose=chat 的故障转移队列把拼接好的生图提示词
     * 改写为纯画面描述，避免角色卡字段、系统设定等说明性文字被文生图模型画进图片。
     *
     * 未配置聊天模型、队列全部失败或输出为空时返回 null，由调用方回退到原始提示词。
     *
     * @param rawPrompt 已拼接的生图提示词（含角色卡上下文与消息内容）
     * @param sessionId 任务所属会话，用于 token 记账与路由记录归属
     */
    suspend fun rewriteImageGenerationPrompt(
        rawPrompt: String,
        sessionId: String? = null
    ): String? = withContext(Dispatchers.IO) {
        val messages = buildImagePromptRewriteMessages(rawPrompt)
        val execution = try {
            executeChatOnceViaQueue(
                messages = messages,
                requestTag = sessionId?.takeIf { it.isNotBlank() } ?: "image_prompt",
                failoverPurpose = "utility"
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            LocalLogger.w(TAG, R.string.log_repo_img_prompt_rewrite_failed, e.message)
            return@withContext null
        }
        recordRewrittenImagePromptUsage(execution, sessionId)
        cleanRewrittenImagePrompt(execution.value.content)
    }

    /** 生图提示词改写属于辅助调用：token 记到对应会话的 utility 用途下。 */
    private fun recordRewrittenImagePromptUsage(
        execution: FailoverExecution<LocalAiResult>,
        sessionId: String?
    ) {
        val usage = execution.value.usage
        val input = usage["prompt_tokens"] ?: usage["input_tokens"] ?: usage["prompt"] ?: 0
        val output = usage["completion_tokens"] ?: usage["output_tokens"] ?: usage["completion"] ?: 0
        if (input <= 0 && output <= 0) return
        appendTokenUsageRecord(
            sessionId = sessionId?.takeIf { it.isNotBlank() } ?: currentSessionId,
            model = execution.model.name,
            actualModel = execution.model.model,
            inputTokens = input,
            outputTokens = output,
            timestamp = nowIsoTimestamp(),
            source = "image_prompt",
            purpose = TokenStatsManager.PURPOSE_UTILITY
        )
    }

    /**
     * 本地图片生成：通过故障转移队列调用 purpose=image_generation 模型。
     * 返回缓存到 cacheDir/image_gen/ 的图片文件 URI 列表。
     *
     * @param prompt 图片描述
     * @param size 图片尺寸（如 "1024x1024"/"1792x1024"），默认 "1024x1024"
     * @param n 生成数量，默认 1
     * @return [LocalImageResult] 列表（每张图一个）
     */
    suspend fun generateImages(
        prompt: String,
        size: String = "1024x1024",
        n: Int = 1,
        referenceImage: ImageGenerationReference? = null,
        modelId: String? = null
    ): List<LocalImageResult> = withContext(Dispatchers.IO) {
        val defaults = queueFor("image_generation")
        val queue = if (modelId.isNullOrBlank()) defaults else defaults.filter { it.id == modelId }
        if (queue.isEmpty()) {
            throw IllegalStateException("未配置图片生成模型，请在 AI 配置中心启用 purpose=image_generation 的模型")
        }
        val exec = try {
            failoverCoordinator.execute(queue, "image_generation") { model ->
                aiClient.generateImage(model, prompt, size, n, referenceImage)
            }
        } catch (e: FailoverAllFailedException) {
            throw IllegalStateException(e.message ?: "图片生成全部模型失败")
        }
        val cacheDir = appContext?.cacheDir
            ?: throw IllegalStateException("应用上下文未初始化，无法缓存生成图片")
        exec.value.map { img ->
            val bytes = img.bytes ?: aiClient.downloadGeneratedImage(
                img.url ?: throw IllegalStateException("服务未返回图片"), exec.model.proxyUrl)
            val format = com.nekobot.app.data.local.ai.generatedImageFormat(bytes)
            val cacheFile = File(cacheDir, "image_gen/${UUID.randomUUID()}.${format.extension}").apply {
                parentFile?.mkdirs()
                writeBytes(bytes)
            }
            LocalImageResult(
                cacheUri = android.net.Uri.fromFile(cacheFile).toString(),
                mimeType = format.mimeType,
                usedModelId = exec.model.id,
                usedModelName = exec.model.name
            )
        }
    }

    /**
     * 远程模式图片生成：直接调用远程 AI 模型列表中 purpose=image_generation 的模型供应商 API。
     * 绕过后端（后端目前无通用图片生成端点），复用 [aiClient] 的 OpenAI 兼容 /images/generations 调用逻辑。
     *
     * 简单故障转移：按 priority 升序遍历模型，第一个成功即返回；全部失败则抛出聚合错误。
     *
     * @param models 远程模型列表（调用方需预先筛选 purpose=image_generation 且 enabled=true）
     * @param prompt 图片描述
     * @param size 图片尺寸
     * @param n 生成数量
     * @return [LocalImageResult] 列表（图片已缓存到 cacheDir/image_gen/）
     */
    suspend fun generateImagesFromRemoteModels(
        models: List<AiModel>,
        prompt: String,
        size: String = "1024x1024",
        n: Int = 1,
        referenceImage: ImageGenerationReference? = null
    ): List<LocalImageResult> = withContext(Dispatchers.IO) {
        if (models.isEmpty()) {
            throw IllegalStateException("未配置图片生成模型，请在 AI 配置中心启用 purpose=image_generation 的模型")
        }
        val cacheDir = appContext?.cacheDir
            ?: throw IllegalStateException("应用上下文未初始化，无法缓存生成图片")

        val errors = mutableListOf<String>()
        for (model in models) {
            val baseUrl = model.baseUrl ?: continue
            val modelName = model.model ?: continue
            try {
                val images = aiClient.generateImage(
                    baseUrl = baseUrl,
                    apiKey = model.apiKey.orEmpty(),
                    modelName = modelName,
                    prompt = prompt,
                    additionalPrompt = model.promptTemplate.orEmpty(),
                    size = size,
                    n = n,
                    referenceImage = referenceImage,
                    appendBaseUrlPath = model.appendBaseUrlPath ?: true,
                    provider = model.provider.orEmpty().ifBlank { model.protocol.orEmpty() }
                )
                if (images.isNotEmpty()) {
                    return@withContext images.map { img ->
                        val bytes = img.bytes ?: aiClient.downloadGeneratedImage(
                            img.url ?: throw IllegalStateException("服务未返回图片"))
                        val format = com.nekobot.app.data.local.ai.generatedImageFormat(bytes)
                        val cacheFile = File(cacheDir, "image_gen/${UUID.randomUUID()}.${format.extension}").apply {
                            parentFile?.mkdirs()
                            writeBytes(bytes)
                        }
                        LocalImageResult(
                            cacheUri = android.net.Uri.fromFile(cacheFile).toString(),
                            mimeType = format.mimeType,
                            usedModelId = model.id ?: "",
                            usedModelName = model.displayName
                        )
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                errors.add("${model.displayName}: ${e.message}")
            }
        }
        throw IllegalStateException("图片生成全部模型失败：\n${errors.joinToString("\n")}")
    }

    /**
     * 通过故障转移队列调用 purpose=vision 模型理解单张图片。
     * 用于聊天流程中解析用户上传的图片附件，生成文本描述注入到 prompt。
     *
     * 成功：返回模型给出的描述文本。
     * 失败：返回非阻塞失败标记文本，包含 [VISION_FAILURE_MARKER]，提示后续 LLM 不得猜测图片内容。
     */
    suspend fun describeImageViaQueue(
        imageUrl: String,
        question: String = "请详细描述这张图片的内容。",
        requestTag: String? = null,
        shouldStop: () -> Boolean = { false }
    ): String = withContext(Dispatchers.IO) {
        if (shouldStop()) throw kotlinx.coroutines.CancellationException("生成已停止")
        var queue = queueFor("vision")
        // 回退：若未配置 vision 模型，尝试使用 chat 模型（GPT-4o 等多模态聊天模型支持图片）
        if (queue.isEmpty()) {
            com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_repo_vision_queue_empty)
            queue = queueFor("chat")
        }
        if (queue.isEmpty()) {
            com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_repo_vision_chat_queues_empty)
            return@withContext VISION_FAILURE_MARKER + "未配置视觉模型或聊天模型，不得猜测图片内容。"
        }
        com.nekobot.app.data.local.LocalLogger.i(TAG, R.string.log_repo_describe_start, queue.size, queue.first().name, if (imageUrl.startsWith("data:")) "data:" + imageUrl.length + "ch" else imageUrl.take(100))
        try {
            val exec = failoverCoordinator.execute(queue, "vision") { model ->
                if (shouldStop()) throw kotlinx.coroutines.CancellationException("生成已停止")
                try {
                    aiClient.describeImage(model, imageUrl, question, requestTag)
                } catch (error: Exception) {
                    if (shouldStop()) {
                        throw kotlinx.coroutines.CancellationException("生成已停止").apply {
                            initCause(error)
                        }
                    }
                    throw error
                }
            }
            exec.value.usage.takeIf { it.isNotEmpty() }?.let { u ->
                val input = u["prompt_tokens"] ?: u["input_tokens"] ?: 0
                val output = u["completion_tokens"] ?: u["output_tokens"] ?: 0
                if (input > 0 || output > 0) {
                    appendTokenUsageRecord(
                        sessionId = currentSessionId,
                        model = exec.model.name,
                        actualModel = exec.model.model,
                        inputTokens = input,
                        outputTokens = output,
                        timestamp = nowIso(),
                        source = "vision",
                        purpose = TokenStatsManager.PURPOSE_VISION
                    )
                }
            }
            com.nekobot.app.data.local.LocalLogger.i(TAG, R.string.log_repo_describe_success, exec.model.name, exec.value.content.length)
            exec.value.content
        } catch (e: FailoverAllFailedException) {
            com.nekobot.app.data.local.LocalLogger.w(TAG, R.string.log_repo_describe_all_failed, e.attempts.size, e.failures.map { it.message })
            VISION_FAILURE_MARKER + "视觉识别失败：" + (e.message ?: "所有模型均不可用") + "。不得猜测图片内容。"
        }
    }

    /**
     * 批量解析图片附件：对每个 (url, name) 调用 [describeImageViaQueue]。
     * 失败的图片使用非阻塞标记文本占位，不阻断主聊天流程。
     *
     * @param images 待解析的图片列表（imageUrl + 可选附件名）
     * @return 每个图片对应的描述或失败标记文本，与输入顺序一致
     */
    suspend fun resolveImagesViaQueue(
        images: List<Pair<String, String?>>
    ): List<String> = withContext(Dispatchers.IO) {
        if (images.isEmpty()) return@withContext emptyList()
        images.map { (url, name) ->
            val desc = runCatching { describeImageViaQueue(url) }.getOrDefault(
                VISION_FAILURE_MARKER + "视觉识别异常，不得猜测图片内容。"
            )
            buildString {
                if (!name.isNullOrBlank()) append("【附件: $name】\n")
                append(desc)
            }
        }
    }

    // ==================== Token 用量统计（从独立存储聚合，不受会话删除影响）====================

    /**
     * 本地 token 用量统计（基于独立 SharedPreferences 存储，非 messageDao）。
     *
     * [dateRange] 控制聚合范围，与远程 API 字段语义对齐：
     * - "today"：仅今日记录
     * - "month"：仅本月记录
     * - "total" 或 null：全部记录
     * - "custom"：按 [startDate]/[endDate]（yyyy-MM-dd）闭区间过滤
     *
     * 返回的 TokenStats 中所有字段均表示「当前所选范围内」的统计；
     * UI 端无需根据范围挑选不同字段展示。
     */
    suspend fun tokenStats(
        dateRange: String? = null,
        startDate: String? = null,
        endDate: String? = null
    ): TokenStats = withContext(Dispatchers.IO) {
        val allRecords = readTokenUsageRecordsReconciled()
        // fork 继承记录只用于新会话归属，不代表发生了新的模型调用。
        val usageRecords = allRecords.filterNot { it.isInheritedTokenUsage() }
        val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
        val monthStr = SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(Date())

        // 按所选范围过滤记录
        val filtered = when (dateRange) {
            "today" -> usageRecords.filter { (it.get("date")?.asString ?: "") == todayStr }
            "month" -> usageRecords.filter { (it.get("date")?.asString ?: "").startsWith(monthStr) }
            "custom" -> {
                val start = startDate?.trim() ?: ""
                val end = endDate?.trim() ?: ""
                usageRecords.filter { rec ->
                    val date = rec.get("date")?.asString ?: ""
                    (start.isEmpty() || date >= start) && (end.isEmpty() || date <= end)
                }
            }
            else -> usageRecords // "total" 或 null：全部实际调用
        }

        var rangeInput = 0L
        var rangeOutput = 0L
        var rangeTotal = 0L
        var rangeCached = 0L
        var rangeCacheWrite = 0L
        var hasCacheInfo = false
        var msgCount = 0L
        var rangeCost = 0.0
        val activeSessionIds = linkedSetOf<String>()

        for (rec in filtered) {
            val input = rec.get("input_tokens")?.asLong ?: 0
            val output = rec.get("output_tokens")?.asLong ?: 0
            val total = rec.get("total_tokens")?.asLong ?: (input + output)
            rangeInput += input
            rangeOutput += output
            rangeTotal += total
            msgCount++
            // 缓存命中量：旧记录没有该字段，按未命中处理（不计入命中率分母之外的部分）
            val cached = rec.get("cached_input_tokens")?.asLong ?: 0L
            val cacheWrite = rec.get("cache_write_tokens")?.asLong ?: 0L
            if (cached > 0 || cacheWrite > 0) hasCacheInfo = true
            rangeCached += cached.coerceIn(0L, input.coerceAtLeast(0L))
            rangeCacheWrite += cacheWrite.coerceIn(0L, input.coerceAtLeast(0L))
            rec.get("session_id")?.asString?.trim()?.takeIf { it.isNotBlank() }?.let(activeSessionIds::add)
            rangeCost += rec.get("cost")?.asDouble
                ?: rec.get("estimated_cost_usd")?.asDouble
                ?: 0.0
        }

        // records 返回范围内完整明细；recentRecords 仅保留最近 50 条用于兼容旧调用方。
        val details = filtered.asReversed().mapIndexed { index, rec ->
            rec.deepCopy().apply {
                val input = get("input_tokens")?.asLong ?: 0L
                val output = get("output_tokens")?.asLong ?: 0L
                if (!has("id")) {
                    addProperty(
                        "id",
                        "legacy:${get("session_id")?.asString.orEmpty()}:" +
                            "${get("timestamp")?.asString.orEmpty()}:$index"
                    )
                }
                if (!has("total_tokens")) addProperty("total_tokens", input + output)
                if (!has("source")) addProperty("source", "chat")
                if (!has("purpose")) {
                    val purpose = when (get("source")?.asString) {
                        "state" -> com.nekobot.app.data.local.ai.TokenStatsManager.PURPOSE_UTILITY
                        "memory" -> com.nekobot.app.data.local.ai.TokenStatsManager.PURPOSE_MEMORY
                        "plot" -> com.nekobot.app.data.local.ai.TokenStatsManager.PURPOSE_PLOT
                        else -> com.nekobot.app.data.local.ai.TokenStatsManager.PURPOSE_CHAT
                    }
                    addProperty("purpose", purpose)
                }
            }
        }

        // 所有字段统一表示「当前所选范围内」的统计；UI 不再需要按范围挑字段。
        TokenStats(
            today = rangeTotal,
            month = rangeTotal,
            totalTokens = rangeTotal,
            todayInput = rangeInput,
            todayOutput = rangeOutput,
            messageCount = msgCount,
            avgTokensPerMsg = if (msgCount > 0) rangeTotal.toDouble() / msgCount else 0.0,
            estimatedCost = "—",
            activeSessions = activeSessionIds.size,
            avgPrice = if (msgCount > 0 && rangeCost > 0.0) {
                String.format(Locale.US, "%.8f", rangeCost / msgCount)
            } else "—",
            cachedInputTokens = rangeCached,
            cacheWriteTokens = rangeCacheWrite,
            cacheHitRate = if (hasCacheInfo) {
                com.nekobot.app.data.local.ai.ModelPricingCatalog.cacheHitRate(rangeInput, rangeCached)
            } else {
                null
            },
            recentRecords = details.take(50),
            records = details
        )
    }

    /**
     * 指定会话的缓存命中统计。
     *
     * 命中率 = 命中缓存的输入 token / 完整输入 token；服务商未上报缓存信息或没有输入时返回 null
     * （界面显示「—」，而不是误导性的 0%）。
     */
    suspend fun sessionCacheStats(sessionId: String): SessionCacheStats = withContext(Dispatchers.IO) {
        // fork 继承记录不代表发生了新的模型调用，命中率只统计真实调用
        val records = readTokenUsageRecordsReconciled().filterNot { it.isInheritedTokenUsage() }
        var input = 0L
        var cached = 0L
        var cacheWrite = 0L
        var hasCacheInfo = false
        var requestCount = 0
        for (rec in records) {
            val sid = rec.get("session_id")?.asString ?: continue
            if (sid != sessionId) continue
            val recordInput = rec.get("input_tokens")?.asLong ?: 0L
            val recordCached = rec.get("cached_input_tokens")?.asLong ?: 0L
            val recordWrite = rec.get("cache_write_tokens")?.asLong ?: 0L
            input += recordInput
            cached += recordCached.coerceIn(0L, recordInput.coerceAtLeast(0L))
            cacheWrite += recordWrite.coerceIn(0L, recordInput.coerceAtLeast(0L))
            if (recordCached > 0 || recordWrite > 0) hasCacheInfo = true
            requestCount++
        }
        SessionCacheStats(
            inputTokens = input,
            cachedInputTokens = cached,
            cacheWriteTokens = cacheWrite,
            requestCount = requestCount,
            hitRate = if (hasCacheInfo) {
                com.nekobot.app.data.local.ai.ModelPricingCatalog.cacheHitRate(input, cached)
            } else {
                null
            }
        )
    }

    /**
     * 获取指定会话历史总 Token 数：从本地 token 用量记录按 session_id 聚合 input+output。
     */
    suspend fun sessionTokenUsage(sessionId: String): Long = withContext(Dispatchers.IO) {
        val records = readTokenUsageRecordsReconciled()
        var sum = 0L
        for (rec in records) {
            val sid = rec.get("session_id")?.asString ?: continue
            if (sid != sessionId) continue
            val input = rec.get("input_tokens")?.asLong ?: 0L
            val output = rec.get("output_tokens")?.asLong ?: 0L
            sum += input + output
        }
        sum
    }

    /**
     * 获取当前仍处于模型上下文中的 Token 数。
     * 最近一条助手消息的 input+output 已覆盖此前完整 prompt，不能再把各轮 input 重复求和。
     */
    suspend fun sessionContextTokenUsage(sessionId: String): Long = withContext(Dispatchers.IO) {
        val messages = listAiContextMessages(sessionId)
        val isAgentSession = sessionDao.getById(sessionId)
            ?.sessionMode
            .equals("agent", ignoreCase = true)
        if (isAgentSession) {
            // 压缩后的旧消息仍保留在 UI 中，但不能再作为当前上下文计入用量。
            // 不复用旧 assistant 消息保存的 input_tokens：它们对应压缩前的完整提示词。
            return@withContext messages
                .agentContextWindow()
                .filter { !it.role.equals("system", ignoreCase = true) || it.isAgentContextSummary() }
                .sumOf { it.agentContextTokenCount().toLong() }
        }

        val contextMessages = messages
            .filter { it.role != "system" }
            .map {
                LocalContextTokenMessage(
                    content = it.content,
                    inputTokens = it.inputTokens,
                    outputTokens = it.outputTokens
                )
            }
        currentLocalContextTokens(contextMessages)
    }

    /**
     * 会话上下文的实时构成与用量（聊天页圆环、+ 面板占比、分析页共用同一份口径）。
     *
     * 统计对齐"下一次请求实际发送的内容"：
     * - 系统提示词与工具定义（Agent 每次请求都带 100+ 个工具定义，体量很大）；
     * - 压缩窗口内仍会发送的历史消息，以及它们折叠保存的 tool_call_history；
     * - 进行中一轮逐条落库的工具轨迹（[agentToolMessageDao]）：它比检查点更新，
     *   也是中断续跑时真正注入的内容，存在时覆盖最后一条助手消息上的受限历史。
     *
     * 运行状态（stage / 工具名 / 已完成工具数）仍来自 agent_run，未运行时为非活跃。
     */
    internal suspend fun companionPromptSectionCounts(sessionId: String): Map<com.nekobot.app.data.local.ai.PromptSection, Int>? =
        withContext(Dispatchers.IO) {
            ServiceContainer.prefs.companionRequestSnapshot(db.dbName, sessionId)?.promptSections
        }

    suspend fun agentLiveContextUsage(sessionId: String): AgentLiveContextUsage = withContext(Dispatchers.IO) {
        val session = sessionDao.getById(sessionId)
        val isAgentSession = session?.sessionMode.equals("agent", ignoreCase = true)
        val run = agentRunDao.getBySession(sessionId)

        if (session?.companionMode == true) {
            val snapshot = ServiceContainer.prefs.companionRequestSnapshot(db.dbName, sessionId)
            return@withContext AgentLiveContextUsage(snapshot?.breakdown ?: ContextUsageBreakdown(emptyList()),
                run?.stage, run?.lastToolName, run?.completedToolCalls ?: 0,
                run?.status == AgentRunStatus.RUNNING, companionSnapshotMode = true,
                sentAt = snapshot?.sentAt, reportedInput = snapshot?.reportedInput, maxContext = snapshot?.maxContext)
        }
        val durableToolHistory = if (isAgentSession) loadDurableToolHistory(sessionId) else emptyList()
        val toolDefinitions = if (isAgentSession) sessionAgentToolDefinitions(sessionId) else emptyList()
        val breakdown = buildContextUsageBreakdown(
            isAgentSession = isAgentSession,
            systemPromptTokens = sessionSystemPromptTokens(session),
            messages = contextUsageMessageRows(sessionId, isAgentSession),
            toolDefinitionTokens = estimateToolDefinitionsTokens(toolDefinitions),
            toolDefinitionCount = toolDefinitions.size,
            toolTrajectoryTokens = if (durableToolHistory.isEmpty()) {
                0
            } else {
                estimateLocalMessagesTokens(durableToolHistory)
            },
            toolTrajectoryCount = completedAgentToolCallCount(durableToolHistory)
        )

        AgentLiveContextUsage(
            breakdown = breakdown,
            stage = run?.stage,
            lastToolName = run?.lastToolName,
            completedToolCalls = run?.completedToolCalls ?: 0,
            hasActiveRun = run != null && run.status == AgentRunStatus.RUNNING
        )
    }

    /** 读取本轮逐条落库的工具轨迹；没有未完成轮次时返回空。 */
    private suspend fun loadDurableToolHistory(sessionId: String): List<Map<String, Any>> {
        val run = agentRunDao.getBySession(sessionId) ?: return emptyList()
        return db.liveToolHistory(sessionId, run.runId, run.recoveryGeneration)
    }

    /**
     * 会话工具调用记录：已完成轮次（助手消息折叠保存的 tool_call_history）与
     * 进行中/中断轮次（逐条落库轨迹）合并后的时序列表。
     *
     * 与上下文占比同一口径：存在逐条落库轨迹时，它覆盖最后一条助手消息上的
     * 折叠历史，避免同一批调用出现两份记录。
     */
    suspend fun sessionToolCallRecords(sessionId: String): List<LocalToolCallRecord> =
        withContext(Dispatchers.IO) {
            val durable = loadDurableToolHistory(sessionId)
            val messages = messageDao.listBySession(sessionId).filterNot { it.isLocalCommandMessage() }
            val supersededAnchorId = if (durable.isEmpty()) {
                null
            } else {
                messages.lastOrNull { it.role.equals("assistant", ignoreCase = true) }?.id
            }
            val records = mutableListOf<LocalToolCallRecord>()
            messages.forEach { message ->
                if (message.id == supersededAnchorId) return@forEach
                val history = decodeToolCallHistory(message.toolCallHistory)
                if (history.isEmpty()) return@forEach
                records += toolCallRecordsFromHistory(
                    history = history,
                    messageId = message.id,
                    createdAt = message.createdAt,
                    source = LocalToolCallRecord.SOURCE_HISTORY
                )
            }
            if (durable.isNotEmpty()) {
                records += toolCallRecordsFromHistory(
                    history = durable,
                    messageId = null,
                    createdAt = null,
                    source = LocalToolCallRecord.SOURCE_TRAJECTORY
                )
            }
            records
        }

    /** 组装占比分析用的消息行：窗口内消息 + 各自折叠的工具历史。 */
    private suspend fun contextUsageMessageRows(
        sessionId: String,
        isAgentSession: Boolean
    ): List<ContextUsageMessageRow> {
        val messages = listAiContextMessages(sessionId)
        val windowed = if (isAgentSession) {
            messages.agentContextWindow()
                .filter { !it.role.equals("system", ignoreCase = true) || it.isAgentContextSummary() }
        } else {
            messages.filterNot { it.role.equals("system", ignoreCase = true) }
        }
        return windowed.map { message ->
            val history = message.toolCallHistory
            ContextUsageMessageRow(
                role = message.role,
                content = message.content,
                toolHistoryTokens = estimateToolCallHistoryTokens(history),
                toolHistoryCount = history?.let { rows -> completedAgentToolCallCount(decodeToolCallHistory(rows)) } ?: 0,
                isSummary = message.isAgentContextSummary()
            )
        }
    }

    /** 实际系统提示词估算；未组装过时回退到历史里的 system 消息（非 Agent 会话）。 */
    private suspend fun sessionSystemPromptTokens(session: LocalSessionEntity?): Int {
        session?.composedSystemPrompt?.takeIf { it.isNotBlank() }?.let {
            return estimateLocalTextTokens(it)
        }
        session?.systemPrompt?.takeIf { it.isNotBlank() }?.let {
            return estimateLocalTextTokens(it)
        }
        return listAiContextMessages(session?.id.orEmpty())
            .filter { it.role.equals("system", ignoreCase = true) && !it.isAgentContextSummary() }
            .sumOf { estimateLocalTextTokens(it.content) + CONTEXT_USAGE_AGENT_OVERHEAD_TOKENS }
    }

    /**
     * 组装某个 Agent 会话真正会发送的工具定义。
     *
     * **会话工具集自定义在这里统一生效**（[filterDefinitionsForSession] → SessionToolRegistry）：
     * 用户没有自定义时默认全部启用，自定义后只保留勾选的工具。请求组装与上下文占比分析
     * 都走这一个函数，因此分析统计的正是当前会话实际启用的那份清单，用户关掉的工具
     * 不会再被计入占比。[mcpTools] 由调用方决定：发送请求时用 prepareMcpAgentTools()，
     * 占比刷新时用缓存，避免刷新触发 MCP 连接副作用。
     */
    private fun buildSessionAgentToolDefinitions(
        sessionId: String,
        mcpTools: List<Map<String, Any>>,
        recallEnabled: Boolean = false
    ): List<Map<String, Any>> {
        // subagent 工具纳入工具集管理：全局开关开启时才并入定义列表。
        val base = buildLocalAgentToolDefinitions(recallEnabled = recallEnabled) +
            buildLocalSkillToolDefinitions() +
            buildLocalDbToolDefinitions() +
            mcpTools
        val withSubagent = if (ServiceContainer.prefs.subagentEnabled) {
            base + buildSubagentToolDefinitions()
        } else {
            base
        }
        return filterDefinitionsForSession(sessionId = sessionId, definitions = withSubagent)
    }

    /**
     * 当前会话真正会发送的工具定义（与 chatWithPipeline 组装请求时同源）。
     *
     * MCP 工具取运行时缓存而不是重新 prepare，避免占比刷新触发连接与注册副作用。
     */
    private suspend fun sessionAgentToolDefinitions(sessionId: String): List<Map<String, Any>> =
        runCatching {
            val session = sessionDao.getById(sessionId)
            session?.let { syncProjectDefaults(it) }
            buildSessionAgentToolDefinitions(
                sessionId = sessionId,
                mcpTools = cachedMcpAgentTools,
                recallEnabled = session?.longConversationEnabled == true && session.inheritCharacter
            )
        }.getOrDefault(emptyList())

    /** 本地 token 用量排行榜（按 model / session 聚合，从独立存储读取）。 */
    suspend fun tokenRankings(): TokenRankings = withContext(Dispatchers.IO) {
        val records = readTokenUsageRecordsReconciled()
        val usageRecords = records.filterNot { it.isInheritedTokenUsage() }

        // 模型与用途排行只统计实际调用，避免 fork 历史重复增加全局消耗。
        // 模型排行按 actual_model 分组（相同模型名、不同提供商可合并），
        // 旧记录无 actual_model 时回退到 model 字段。
        val modelsRank = usageRecords.groupBy { rec ->
            rec.get("actual_model")?.takeIf { it.isJsonPrimitive && !it.asString.isNullOrBlank() }?.asString
                ?: rec.get("model")?.asString
                ?: "未知"
        }
            .map { (model, recs) ->
                val input = recs.sumOf { it.get("input_tokens")?.asLong ?: 0 }
                val output = recs.sumOf { it.get("output_tokens")?.asLong ?: 0 }
                JsonObject().apply {
                    addProperty("name", model)
                    addProperty("input_tokens", input)
                    addProperty("output_tokens", output)
                    addProperty("total_tokens", input + output)
                    addProperty("count", recs.size)
                }
            }
            .sortedByDescending { it.get("total_tokens").asLong }

        // 按会话聚合（已删除的会话不纳入排行榜）
        val sessionsRank = records.groupBy { it.get("session_id")?.asString ?: "" }
            .mapNotNull { (sid, recs) ->
                // 会话已删除（无法匹配会话名）则跳过
                val sessionName = if (sid.isNotEmpty()) {
                    sessionDao.getById(sid)?.name ?: return@mapNotNull null
                } else {
                    "未知会话"
                }
                val input = recs.sumOf { it.get("input_tokens")?.asLong ?: 0 }
                val output = recs.sumOf { it.get("output_tokens")?.asLong ?: 0 }
                JsonObject().apply {
                    addProperty("name", sessionName)
                    addProperty("session_id", sid)
                    addProperty("input_tokens", input)
                    addProperty("output_tokens", output)
                    addProperty("total_tokens", input + output)
                    addProperty("count", recs.size)
                }
            }
            .sortedByDescending { it.get("total_tokens").asLong }

        // 按用途聚合（兼容旧记录：无 purpose 字段时按 source 推断）
        val purposeLabels = com.nekobot.app.data.local.ai.TokenStatsManager.PURPOSE_LABELS
        val purposesRank = usageRecords.groupBy { rec ->
            rec.get("purpose")?.asString
                ?: when (rec.get("source")?.asString) {
                    "state" -> com.nekobot.app.data.local.ai.TokenStatsManager.PURPOSE_UTILITY
                    "memory" -> com.nekobot.app.data.local.ai.TokenStatsManager.PURPOSE_MEMORY
                    "plot" -> com.nekobot.app.data.local.ai.TokenStatsManager.PURPOSE_PLOT
                    else -> com.nekobot.app.data.local.ai.TokenStatsManager.PURPOSE_CHAT
                }
        }.map { (purpose, recs) ->
            val input = recs.sumOf { it.get("input_tokens")?.asLong ?: 0 }
            val output = recs.sumOf { it.get("output_tokens")?.asLong ?: 0 }
            JsonObject().apply {
                addProperty("name", purposeLabels[purpose] ?: purpose)
                addProperty("purpose", purpose)
                addProperty("input_tokens", input)
                addProperty("output_tokens", output)
                addProperty("total_tokens", input + output)
                addProperty("count", recs.size)
            }
        }.sortedByDescending { it.get("total_tokens").asLong }

        TokenRankings(
            sessions = sessionsRank,
            models = modelsRank,
            users = emptyList(),
            purposes = purposesRank
        )
    }

    // ==================== 自定义提示词 ====================

    /** 获取会话的自定义提示词列表（JSON 数组字符串） */
    suspend fun getCustomPromptsRaw(id: String): String? = withContext(Dispatchers.IO) {
        sessionDao.getById(id)?.customPrompts
    }

    /** 全量更新会话的自定义提示词列表 */
    suspend fun updateCustomPrompts(id: String, customPromptsJson: String?) = withContext(Dispatchers.IO) {
        sessionDao.updateCustomPrompts(id, customPromptsJson, nowIso())
    }

    // ==================== 角色卡导入 ====================

    /**
     * 导入角色卡：支持 nekobot 协议（.json / .zip）与 SillyTavern 酒馆格式（v2/v3 .json、PNG 嵌入式 .png）。
     * - .zip：nekobot 协议，含 character.json + portrait 图片
     * - .json：nekobot 协议 或 SillyTavern v2（flat snake_case）/ v3（data 包裹层，spec=chara_card_v3）
     * - .png：SillyTavern PNG 嵌入式角色卡，从 tEXt chunk（chara/ccv3）提取 base64 JSON；PNG 自身作为立绘
     * @param bytes 文件内容
     * @param fileName 文件名（用于判断类型）
     * @return 导入后的 CharacterPreset（已保存到本地数据库）
     */
    suspend fun importCharacter(bytes: ByteArray, fileName: String): CharacterPreset =
        withContext(Dispatchers.IO) {
            val lower = fileName.lowercase()
            val jsonStr: String
            var portraitPath: String? = null
            var pngBytesForPortrait: ByteArray? = null

            when {
                lower.endsWith(".png") -> {
                    // SillyTavern PNG 嵌入式角色卡：从 tEXt chunk 提取 chara/ccv3
                    pngBytesForPortrait = bytes
                    jsonStr = extractCharacterJsonFromPng(bytes)
                        ?: throw IllegalArgumentException("PNG 文件中未找到角色卡数据（chara/ccv3 tEXt chunk）")
                }
                lower.endsWith(".zip") -> {
                    ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                        var foundJson: String? = null
                        var portraitBytes: ByteArray? = null
                        var portraitExt: String? = null
                        var entry = zis.nextEntry
                        while (entry != null) {
                            val name = entry.name.lowercase()
                            if (name == "character.json" || name.endsWith("/character.json")) {
                                val out = ByteArrayOutputStream()
                                val buf = ByteArray(4096)
                                var n = zis.read(buf)
                                while (n > 0) { out.write(buf, 0, n); n = zis.read(buf) }
                                foundJson = out.toString("UTF-8")
                            } else if (name.startsWith("portrait.")) {
                                val out = ByteArrayOutputStream()
                                val buf = ByteArray(4096)
                                var n = zis.read(buf)
                                while (n > 0) { out.write(buf, 0, n); n = zis.read(buf) }
                                portraitBytes = out.toByteArray()
                                portraitExt = name.substringAfterLast(".")
                            }
                            zis.closeEntry()
                            entry = zis.nextEntry
                        }
                        jsonStr = foundJson ?: throw IllegalArgumentException("ZIP 文件中未找到 character.json")
                        // 立绘图片暂存到应用内部存储（本地模式不依赖服务器）
                        if (portraitBytes != null && portraitExt != null) {
                            portraitPath = savePortraitLocal(portraitBytes!!, portraitExt!!)
                        }
                    }
                }
                lower.endsWith(".json") -> {
                    jsonStr = String(bytes, Charsets.UTF_8)
                }
                else -> throw IllegalArgumentException("不支持的文件格式：$fileName")
            }

            // SillyTavern v3 解包：若 spec=chara_card_v3 且含 data 对象，提取 data 内容合并为顶层
            val normalizedJson = unwrapSillyTavernV3(jsonStr)

            // 解析 JSON 为 CharacterPreset（@SerializedName alternate 处理 v2 snake_case）
            val preset = try {
                gson.fromJson(normalizedJson, CharacterPreset::class.java)
            } catch (e: Exception) {
                throw IllegalArgumentException("角色卡 JSON 解析失败：${e.message}")
            } ?: throw IllegalArgumentException("角色卡 JSON 为空")

            if (preset.name.isNullOrBlank()) {
                throw IllegalArgumentException("角色卡缺少 name 字段")
            }

            // 若卡片由本 App 导出，补齐 extensions.nekobot 中的特有字段，保证酒馆格式往返不丢设定
            val mergedPreset = com.nekobot.app.data.local.card.TavernCardMapper
                .mergeNekobotExtensions(preset, normalizedJson)
            // 立绘优先级：ZIP 内立绘 > PNG 自身（SillyTavern 嵌入式角色卡的 PNG 即角色图像）> 原有 portrait 字段
            val finalPreset = when {
                portraitPath != null -> mergedPreset.copy(portrait = portraitPath)
                pngBytesForPortrait != null -> {
                    val pngPortraitPath = savePortraitLocal(pngBytesForPortrait, "png")
                    mergedPreset.copy(portrait = pngPortraitPath)
                }
                else -> mergedPreset
            }
            // 保存到数据库（新建 id）
            upsertCharacter(finalPreset.copy(id = null))
        }

    /**
     * 从 SillyTavern PNG 角色卡中提取嵌入的 JSON。
     * 解析 PNG tEXt chunk，查找 keyword 为 `ccv3`（v3，优先）或 `chara`（v2）的文本，
     * 内容为 base64 编码的 JSON 字符串。
     * @return 解码后的 JSON 字符串；非 PNG 或未找到 chunk 时返回 null
     */
    internal fun extractCharacterJsonFromPng(bytes: ByteArray): String? {
        return com.nekobot.app.data.local.card.TavernPngCodec.extractCharacterJson(bytes)
    }

    /**
     * SillyTavern v3 角色卡的 data 包裹层解包。
     * v3 规范：顶层含 `spec: "chara_card_v3"` 和 `data: { ... }`，真正的角色字段在 data 对象内。
     * 本函数检测到 v3 结构后，将 data 内容提升到顶层（data 优先，顶层非 spec/data 字段补充覆盖）。
     * @return 解包后的 JSON 字符串；非 v3 格式则原样返回
     */
    private fun unwrapSillyTavernV3(jsonStr: String): String {
        return try {
            val obj = JsonParser.parseString(jsonStr).asJsonObject
            val spec = obj.get("spec")?.takeIf { !it.isJsonNull }?.asString
            val dataEl = obj.get("data")?.takeIf { it.isJsonObject }
            if (spec != null && spec.startsWith("chara_card_v") && dataEl != null) {
                // 合并：先放 data 内容，再用顶层非 spec/data 字段补充（creator / character_version 等）
                val merged = JsonObject()
                dataEl.asJsonObject.entrySet().forEach { (k, v) -> merged.add(k, v) }
                obj.entrySet().forEach { (k, v) ->
                    if (k != "spec" && k != "data" && !v.isJsonNull) {
                        merged.add(k, v)
                    }
                }
                merged.toString()
            } else {
                jsonStr
            }
        } catch (e: Exception) {
            jsonStr  // 解析失败，原样返回，交给后续 Gson 解析抛错
        }
    }

    /** 把立绘图片保存到应用私有目录，返回 file:// 路径供 Coil 加载。 */
    private fun savePortraitLocal(imageBytes: ByteArray, ext: String): String {
        val ctx = appContext ?: throw IllegalStateException("App context not initialized")
        val dir = java.io.File(ctx.filesDir, "portraits")
        if (!dir.exists()) dir.mkdirs()
        val file = java.io.File(dir, "portrait_${UUID.randomUUID().toString().take(16)}.$ext")
        file.writeBytes(imageBytes)
        return file.toURI().toString()
    }

    // ==================== 工具 ====================

    fun nowIso(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())

    companion object {
        private const val TAG = "LocalRepository"
        const val MESSAGE_IMAGE_STATUS_QUEUED = "queued"
        const val MESSAGE_IMAGE_STATUS_RUNNING = "running"
        const val MESSAGE_IMAGE_STATUS_COMPLETED = "completed"
        const val MESSAGE_IMAGE_STATUS_FAILED = "failed"
        private const val JM_CHAPTER_FETCH_CONCURRENCY = 6
        private const val JM_DEFAULT_MAX_PAGES = 1_200
        private const val JM_FREE_SPACE_CHECK_INTERVAL = 20
        private const val JM_ESTIMATED_BYTES_PER_PAGE = 650L * 1024L
        private const val JM_REQUIRED_FREE_RESERVE = 128L * 1024L * 1024L
        private const val JM_MINIMUM_REMAINING_BYTES = 96L * 1024L * 1024L

        /** life_sim 心跳 prompt 中角色卡单字段截断长度（对齐原仓库 200 字符） */
        private const val LIFE_SIM_PROFILE_FIELD_CHARS = 200

        /** 首页问候引用角色记忆的条数上限（融合记忆 / 普通记忆） */
        private const val HOME_GREETING_COMPANION_LIMIT = 6

        /** 首页问候优先引用的普通角色记忆类别（顺序即优先级） */
        private val HOME_GREETING_MEMORY_CATEGORIES = listOf(
            "user_persona", "recent_digest", "important_event", "character_persona", "timeline", "life_sim"
        )

        /** 场景开场白引用的最近对话轮数 */
        private const val HOME_SCENE_TURNS = 4
        /** 场景开场白里每条对话的截断长度 */
        private const val HOME_SCENE_TURN_CHARS = 80
        /** 场景开场白只引用真实对话，不引用系统/摘要消息 */
        private val HOME_SCENE_ROLES = setOf("user", "assistant")

        /** 静态时间戳工具（供 LocalPipelineCallbacks 等外部类使用） */
        fun nowIsoStatic(): String =
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
    }

    fun nowIsoTimestamp(): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS", Locale.getDefault()).format(Date())

    // ==================== Entity ↔ Model 转换 ====================

    private fun LocalMessageEntity.toMessage(): Message = Message(
        id = id,
        role = role,
        content = content,
        reasoningContent = reasoningContent,
        sender = sender,
        timestamp = timestamp,
        model = model,
        audioUrl = audioUrl,
        inputTokens = inputTokens,
        outputTokens = outputTokens,
        durationMs = durationMs,
        // 本条回复用过的模型与用量（Agent 工具循环才会写入），供「消息详情」展示。
        modelUsage = parseMessageModelUsage(modelUsage),
        // 合并 input+output 作为总 token 数，供 UI 统计使用
        tokens = listOfNotNull(inputTokens, outputTokens).takeIf { it.size == 2 }?.sum(),
        source = source,
        createdAt = createdAt,
        // UI 历史只加载有界进度卡。完整工具历史仅供 AI 上下文路径读取，绝不能塞进聊天状态。
        thinkingCards = decodeThinkingCardsForUi(id, thinkingCards, gson),
        toolCallHistory = null,
        sessionId = sessionId,
        variantIndex = variantIndex,
        variantCount = variantCount
    )

    /** 持久化指定用户消息关联的进度卡片列表（agent 模式）。 */
    suspend fun updateMessageThinkingCards(messageId: String, cards: List<ThinkingCard>?) =
        withContext(Dispatchers.IO) {
            val json = cards?.takeIf { it.isNotEmpty() }?.let {
                runCatching { gson.toJson(it.map(ThinkingCard::toPersistedProgressCard)) }.getOrNull()
            }
            messageDao.updateThinkingCards(messageId, json)
        }

    /**
     * 进度卡片合并写互斥：主 Agent 卡与多个子代理卡并发更新同一条消息的卡片列表，
     * 读-合并-写必须串行，否则并发写会互相覆盖（丢了刚写入的兄弟卡片）。
     */
    private val progressCardPersistMutex = Mutex()

    /**
     * 把一张进度卡片合并持久化到消息（按卡片 id 替换/追加，见 [mergeProgressCards]）。
     *
     * 锚点优先用 card.parentMessageId（委派轮的用户消息）；为空时（如唤醒运行的孤儿卡片）
     * 回退到会话最后一条用户消息——与聊天界面 attachThinkingCardToMessages 的孤儿兜底
     * 规则一致，保证退出会话重进后卡片显示在同一位置。
     */
    private fun persistAgentProgressCard(sessionId: String, card: ThinkingCard) {
        kotlinx.coroutines.runBlocking(Dispatchers.IO) {
            runCatching {
                val targetId = card.parentMessageId
                    ?.takeIf { id -> messageDao.getById(id) != null }
                    ?: messageDao.listBySession(sessionId)
                        .lastOrNull { it.role.equals("user", ignoreCase = true) }?.id
                    ?: return@runBlocking
                progressCardPersistMutex.withLock {
                    val existing = decodeThinkingCardsForUi(
                        targetId,
                        messageDao.getById(targetId)?.thinkingCards
                    ).orEmpty()
                    updateMessageThinkingCards(targetId, mergeProgressCards(existing, card))
                }
            }.onFailure { error ->
                LocalLogger.w(TAG, R.string.log_repo_progress_card_persist_failed, error.message)
            }
        }
    }

    private fun LocalCharacterEntity.toCharacterPreset(): CharacterPreset = CharacterPreset(
        id = id,
        name = name,
        description = description,
        avatar = avatar,
        portrait = portrait,
        tags = LocalPromptBuilder.parseStringList(tags),
        basicInfo = basicInfo,
        personality = personality,
        scenario = scenario,
        firstMessage = firstMessage,
        alternateGreetings = LocalPromptBuilder.parseStringList(alternateGreetings),
        exampleDialogues = exampleDialogues,
        responseFormat = responseFormat,
        rules = LocalPromptBuilder.parseStringList(rules),
        state = state?.let { runCatching { JsonParser.parseString(it).asJsonObject }.getOrNull() },
        systemPrompt = systemPrompt,
        greeting = greeting,
        createdAt = createdAt,
        updatedAt = updatedAt
    )

    private fun CharacterPreset.toEntity(now: String): LocalCharacterEntity = LocalCharacterEntity(
        id = id ?: UUID.randomUUID().toString(),
        name = name ?: "未命名角色",
        description = description,
        avatar = avatar,
        portrait = portrait,
        tags = LocalPromptBuilder.stringifyList(tags),
        basicInfo = basicInfo,
        personality = personality,
        scenario = scenario,
        firstMessage = firstMessage,
        alternateGreetings = LocalPromptBuilder.stringifyList(alternateGreetings),
        exampleDialogues = exampleDialogues,
        responseFormat = responseFormat,
        rules = LocalPromptBuilder.stringifyList(rules),
        state = state?.toString(),
        systemPrompt = systemPrompt,
        greeting = greeting,
        createdAt = createdAt ?: now,
        updatedAt = now
    )

    private fun LocalWorldBookEntity.toWorldBook(): WorldBook = WorldBook(
        id = id,
        name = name,
        description = description,
        coverUrl = coverUrl,
        // 兼容多角色绑定：character_id 列以英文逗号分隔存储多个角色 ID
        characterIds = characterId
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            ?: emptyList(),
        enabled = enabled,
        createdAt = createdAt,
        updatedAt = updatedAt
    )

    private fun WorldBook.toEntity(now: String): LocalWorldBookEntity = LocalWorldBookEntity(
        id = id ?: UUID.randomUUID().toString(),
        name = name ?: "未命名世界书",
        description = description,
        coverUrl = coverUrl,
        // 多角色 ID 以英文逗号拼接存入单列，便于本地 SQLite 查询
        characterId = characterIds
            ?.takeIf { it.isNotEmpty() }
            ?.joinToString(",") { it.trim() },
        enabled = enabled ?: true,
        createdAt = createdAt ?: now,
        updatedAt = now
    )

    private fun LocalWorldBookEntryEntity.toEntry(): WorldBookEntry = WorldBookEntry(
        id = id,
        keys = LocalPromptBuilder.parseStringList(keys),
        content = content,
        comment = comment,
        enabled = enabled,
        constant = constant,
        selective = selective,
        insertionOrder = insertionOrder,
        priority = priority,
        position = position,
        caseSensitive = caseSensitive,
        displayIndex = displayIndex,
        triggerSources = triggerSourcesJson?.let {
            LocalPromptBuilder.parseStringList(it)
        },
        stateTriggers = stateTriggersJson?.let { json ->
            runCatching {
                val type = object : TypeToken<Map<String, List<String>>>() {}.type
                gson.fromJson<Map<String, List<String>>>(json, type)
            }.getOrNull()
        },
        matchMode = matchMode,
        entryType = entryType,
        depth = depth
    )

    private fun WorldBookEntry.toEntity(bookId: String): LocalWorldBookEntryEntity =
        LocalWorldBookEntryEntity(
            id = id ?: UUID.randomUUID().toString(),
            bookId = bookId,
            keys = LocalPromptBuilder.stringifyList(keys),
            content = content,
            comment = comment,
            enabled = enabled ?: true,
            constant = constant ?: false,
            selective = selective ?: false,
            insertionOrder = insertionOrder ?: 0,
            priority = priority ?: 0,
            position = position,
            caseSensitive = caseSensitive ?: false,
            displayIndex = displayIndex ?: 0,
            triggerSourcesJson = triggerSources?.let { gson.toJson(it) },
            stateTriggersJson = stateTriggers?.let { gson.toJson(it) },
            matchMode = matchMode?.lowercase()?.takeIf { it in setOf("any", "all") } ?: "any",
            entryType = entryType?.trim()?.lowercase()?.ifBlank { "lore" } ?: "lore",
            depth = (depth ?: 4).coerceAtLeast(0)
        )

    /** 用于 chat API 返回的统一结果。 */
    fun apiResultOk(): ApiResult = ApiResult(success = true)

    // ==================== 角色记忆（UI 用） ====================

    /** 列出本地角色记忆，映射为 LegacyMemory 格式供 UI 使用。 */
    suspend fun listMemories(characterId: String? = null): List<com.nekobot.app.data.model.LegacyMemory> =
        withContext(Dispatchers.IO) {
            val entities = if (characterId != null) {
                db.memoryDao().listByCharacter(characterId)
            } else {
                db.memoryDao().listAll()
            }
            if (entities.isEmpty()) return@withContext emptyList()
            // 批量查询角色名，避免每条记忆一次 DB 查询
            val charIds = entities.map { it.characterId }.distinct()
            val charNameMap = mutableMapOf<String, String>()
            for (cid in charIds) {
                if (cid.isBlank()) continue
                val char = try { db.characterDao().getById(cid) } catch (_: Exception) { null }
                if (char != null) {
                    charNameMap[cid] = char.name.ifBlank { cid }
                }
            }
            entities.map { it.toLegacyMemory(charNameMap[it.characterId] ?: "") }
        }

    /** 删除本地角色记忆。 */
    suspend fun deleteMemory(id: String) = withContext(Dispatchers.IO) {
        db.memoryDao().deleteById(id)
    }

    /** 新增/更新本地角色记忆（id 存在则更新，否则新增）。 */
    suspend fun saveMemory(
        id: String?, title: String, content: String, summary: String,
        type: String, priority: String, characterId: String?
    ) = withContext(Dispatchers.IO) {
        val now = nowIso()
        val importance = when (priority) {
            "high" -> 8
            "normal" -> 4
            else -> 1
        }
        val memId = id ?: UUID.randomUUID().toString()
        val existing = id?.let { db.memoryDao().getById(it) }
        val entity = if (existing != null) {
            existing.copy(
                title = title,
                content = content,
                summary = summary,
                type = if (type == "short") "short" else "long",
                importance = importance,
                updatedAt = now
            )
        } else {
            // characterId 兼容传入角色 ID 或角色名：统一解析为真实角色 ID，避免按角色筛选时丢失归属
            val resolvedCharacterId = characterId?.takeIf { it.isNotBlank() }?.let { key ->
                if (characterDao.getById(key) != null) {
                    key
                } else {
                    characterDao.listAll().firstOrNull { it.name == key }?.id ?: key
                }
            } ?: ""
            com.nekobot.app.data.local.db.LocalCharacterMemoryEntity(
                id = memId,
                characterId = resolvedCharacterId,
                targetId = "local-user",
                title = title,
                content = content,
                summary = summary,
                type = if (type == "short") "short" else "long",
                importance = importance,
                category = "legacy",
                createdAt = now
            )
        }
        db.memoryDao().upsert(entity)
        memId
    }

    /** 修改单条角色记忆标签，不改正文、分类或用户手工修订的其他字段。 */
    suspend fun updateMemoryTags(id: String, tags: List<String>) = withContext(Dispatchers.IO) {
        if (db.memoryDao().getById(id) == null) return@withContext false
        db.memoryDao().updateTags(id, com.nekobot.app.data.local.ai.MemoryTags.toJson(tags), nowIso())
        true
    }

    /** Bind a read-only browser to this repository's database, including its change observer. */
    fun experienceSourceReader(): ExperienceSourceReader = ExperienceSourceReader(db)

    suspend fun listCompanionMemories(sessionId: String): List<com.nekobot.app.data.local.db.CompanionMemoryEntity> =
        withContext(Dispatchers.IO) {
            val session = sessionDao.getById(sessionId)?.takeIf { it.usesCompanionMemory() }
                ?: return@withContext emptyList()
            val store = CompanionMemoryStore(db)
            store.validatedMemories(store.ensureScope(session))
        }

    /**
     * 首页问候用的角色记忆摘要。
     *
     * 问候要贴合角色和你们相处的经历，因此同时读两类记忆：
     * - 单角色会话（Agent 角色 / companion）：该角色最近一个会话的 `companion_memories` 融合记忆
     *   （核心 + 事实 / 待办 / 生日），只取仍有效且未作废的条目；
     * - 普通角色会话：`local_character_memories`（用户画像、角色画像、重要事件、近期摘要、时间线）。
     *
     * 结果按「核心 > 其他」和类别优先级排序，逐行截断到 [maxChars]，供提示词引用；
     * 没有记忆或读取失败时返回空串，不影响问候生成。
     */
    suspend fun homeGreetingMemoryBrief(characterId: String, maxChars: Int = 420): String =
        withContext(Dispatchers.IO) {
            if (characterId.isBlank()) return@withContext ""
            val items = mutableListOf<String>()
            // 1) 单角色会话的融合记忆（取该角色最近一个仍有记忆作用域的会话）
            runCatching {
                val session = sessionDao.listForCompanionEligibility(characterId)
                    .firstOrNull { !it.archived && it.characterId == characterId && it.usesCompanionMemory() }
                    ?: return@runCatching
                val store = CompanionMemoryStore(db)
                store.validatedMemories(store.ensureScope(session))
                    .filter { it.current && it.valid && it.status in setOf("active", "completed") }
                    .sortedWith(
                        compareByDescending<com.nekobot.app.data.local.db.CompanionMemoryEntity> {
                            it.alwaysProvide || it.kind == "core"
                        }.thenByDescending { it.updatedAt }
                    )
                    .take(HOME_GREETING_COMPANION_LIMIT)
                    .forEach { memory ->
                        val subject = memory.subject.trim()
                        val content = memory.content.trim().replace('\n', ' ')
                        if (content.isNotBlank()) {
                            items += (if (subject.isNotBlank()) "$subject：" else "") + content.take(120)
                        }
                    }
            }
            // 2) 普通角色会话的记忆（按类别优先级取，避免问候里全是琐碎细节）
            runCatching {
                val now = nowIso()
                val rows = db.memoryDao().listByCharacter(characterId)
                    .filter { it.type != "flash" }
                    .filter { it.expiresAt.isNullOrBlank() || it.expiresAt > now }
                val picked = HOME_GREETING_MEMORY_CATEGORIES.flatMap { category ->
                    rows.filter { it.category == category }.sortedByDescending { it.importance }.take(2)
                } + rows.filter { it.category !in HOME_GREETING_MEMORY_CATEGORIES }
                    .sortedByDescending { it.importance }
                    .take(2)
                picked.distinctBy { it.content }.forEach { row ->
                    val text = row.content.ifBlank { row.summary }.trim().replace('\n', ' ')
                    if (text.isNotBlank()) items += text.take(120)
                }
            }
            if (items.isEmpty()) return@withContext ""
            val builder = StringBuilder()
            for (item in items) {
                if (builder.length + item.length + 2 > maxChars) break
                if (builder.isNotEmpty()) builder.append('\n')
                builder.append("- ").append(item)
            }
            builder.toString()
        }

    // ==================== 首页场景卡 / 轻聊 ====================

    /**
     * 场景开场白的对话素材：最近一段对话 + 当前关系六维与心情。
     *
     * 与 [homeGreetingMemoryBrief] 互补：前者给长期记忆，这里给"刚才发生了什么"。
     * 只读，不写任何状态；读取失败返回空串，问候退回记忆依据。
     */
    suspend fun homeSceneBrief(characterId: String, maxChars: Int = 600): String =
        withContext(Dispatchers.IO) {
            if (characterId.isBlank()) return@withContext ""
            val builder = StringBuilder()
            runCatching {
                val session = sessionDao.listForCompanionEligibility(characterId)
                    .firstOrNull { !it.archived && !TemporarySession.isTemporary(it.id) }
                    ?: return@runCatching
                val rows = messageDao.listBySession(session.id)
                    .filter { !it.deleted && it.role in HOME_SCENE_ROLES }
                    .takeLast(HOME_SCENE_TURNS)
                if (rows.isNotEmpty()) {
                    builder.append("最近对话：\n")
                    rows.forEach { row ->
                        val speaker = if (row.role == "user") "我" else "角色"
                        val text = row.content.replace('\n', ' ').trim().take(HOME_SCENE_TURN_CHARS)
                        if (text.isNotBlank()) builder.append(speaker).append('：').append(text).append('\n')
                    }
                }
                val snapshot = db.stateSnapshotDao().listBySession(session.id).lastOrNull()
                if (snapshot != null) {
                    builder.append("当前状态：心情").append(snapshot.mood)
                        .append("，精力").append(snapshot.energy)
                        .append("；关系 好感").append(snapshot.affection)
                        .append(" 信任").append(snapshot.trust)
                        .append(" 熟悉").append(snapshot.familiarity)
                }
            }
            builder.toString().take(maxChars)
        }

    /**
     * 为首页轻聊确定要绑定的会话。
     *
     * 顺序与 [HomeQuickChatPolicy] 一致：单角色会话独占优先 → 用户选择接着上次 → 新建场景会话。
     * 新建时把当前场景开场白写成第一条 assistant 消息（不触发状态评估，草稿删除无副作用）。
     */
    suspend fun resolveHomeQuickChatSession(
        characterId: String,
        preferExisting: Boolean,
        openingLine: String
    ): HomeQuickChatBinding = withContext(Dispatchers.IO) {
        require(characterId.isNotBlank()) { "缺少角色" }
        val rows = sessionDao.listForCompanionEligibility(characterId)
            .filterNot { TemporarySession.isStale(it.id) }
        val companion = rows.firstOrNull { it.companionMode && !it.archived }
        val existing = rows.firstOrNull {
            !it.archived && !it.companionMode &&
                !it.sessionMode.equals("agent", ignoreCase = true) &&
                !it.sessionMode.equals("group", ignoreCase = true)
        }
        // 默认行为：24 小时内聊过就接着上次，超过则开新场景（用户仍可在面板里手动换）。
        val fresh = existing != null && HomeQuickChatPolicy.preferExistingByDefault(
            lastActiveAtMillis = parseHomeQuickChatTimestamp(existing.updatedAt),
            nowMillis = System.currentTimeMillis()
        )
        when (HomeQuickChatPolicy.binding(
            preferExisting = preferExisting && fresh,
            hasCompanionSession = companion != null,
            hasExistingSession = existing != null
        )) {
            HomeQuickChatPolicy.Binding.COMPANION ->
                HomeQuickChatBinding(companion!!.toSession(), created = false, companion = true)

            HomeQuickChatPolicy.Binding.EXISTING ->
                HomeQuickChatBinding(existing!!.toSession(), created = false, companion = false)

            HomeQuickChatPolicy.Binding.NEW -> {
                val character = characterDao.getById(characterId)
                val session = createSession(
                    req = CreateSessionRequest(
                        name = character?.name,
                        sessionMode = "character",
                        characterId = characterId,
                        firstMessage = openingLine.takeIf { it.isNotBlank() },
                        userId = ServiceContainer.prefs.username.takeIf { it.isNotBlank() }
                    ),
                    reportAchievement = false
                )
                HomeQuickChatBinding(session, created = true, companion = false)
            }
        }
    }

    /** 会话 `updated_at` 的解析：解析失败按 null 处理（默认开新场景）。 */
    private fun parseHomeQuickChatTimestamp(raw: String?): Long? = runCatching {
        java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault())
            .parse(raw.orEmpty())?.time
    }.getOrNull()

    /** 轻聊会话里的用户消息条数：0 表示只是打开了面板，没真的聊。 */
    suspend fun countSessionUserMessages(sessionId: String): Int = withContext(Dispatchers.IO) {
        messageDao.countUserMessagesBySession(sessionId)
    }

    /** 该会话最近一轮的关系六维与心情；没有快照时返回 null。 */
    suspend fun sessionRelationSnapshot(sessionId: String): HomeRelationSnapshot? =
        withContext(Dispatchers.IO) {
            db.stateSnapshotDao().listBySession(sessionId).lastOrNull()?.let { snapshot ->
                HomeRelationSnapshot(
                    affection = snapshot.affection,
                    trust = snapshot.trust,
                    familiarity = snapshot.familiarity,
                    dependency = snapshot.dependency,
                    security = snapshot.security,
                    jealousy = snapshot.jealousy,
                    mood = snapshot.mood,
                    energy = snapshot.energy
                )
            }
        }

    /**
     * 结算首页轻聊草稿。
     *
     * - [keep] = true：保留会话（用户发过言或主动展开），只清掉草稿标记；
     * - [keep] = false 且一条用户消息都没有：删除会话，并清理只在 sessionId 上挂着的
     *   关系行、状态快照与剧情选项，避免残留。
     */
    suspend fun settleHomeQuickChatDraft(
        characterId: String,
        sessionId: String,
        keep: Boolean
    ) = withContext(Dispatchers.IO) {
        val prefs = ServiceContainer.prefs
        val draft = prefs.homeQuickChatDraft
        if (!HomeQuickChatDraftCodec.matches(draft, sessionId)) return@withContext
        prefs.homeQuickChatDraft = ""
        if (keep) return@withContext
        if (!HomeQuickChatPolicy.shouldDiscardDraft(messageDao.countUserMessagesBySession(sessionId))) {
            return@withContext
        }
        runCatching {
            db.stateSnapshotDao().deleteBySession(sessionId)
            db.relationshipDao().delete(characterId, sessionRelationshipTargetId(sessionId))
            deleteSession(sessionId)
        }.onFailure {
            LocalLogger.w(TAG, "首页轻聊草稿回收失败：${it.message}")
        }
    }

    /** 冷启动 / 切换档案后清理上次进程遗留的草稿。 */
    suspend fun settleStaleHomeQuickChatDraft() = withContext(Dispatchers.IO) {
        val prefs = ServiceContainer.prefs
        val draft = prefs.homeQuickChatDraft
        if (draft.isBlank()) return@withContext
        val characterId = HomeQuickChatDraftCodec.characterId(draft)
        val sessionId = HomeQuickChatDraftCodec.sessionId(draft)
        if (sessionId.isBlank() || sessionDao.getById(sessionId) == null) {
            prefs.homeQuickChatDraft = ""
            return@withContext
        }
        settleHomeQuickChatDraft(characterId, sessionId, keep = false)
    }

    /**
     * 同步草稿会话的场景开场白。
     *
     * 问候语是异步生成的：面板可能先用本地候选打开，AI 重写完成后才拿到最终文案。
     * 用户还没发过言时，把草稿的唯一一条角色消息改成当前问候；发过言后不再改写历史。
     */
    suspend fun updateHomeQuickChatOpeningLine(sessionId: String, line: String) =
        withContext(Dispatchers.IO) {
            if (line.isBlank() || sessionId.isBlank()) return@withContext
            val prefs = ServiceContainer.prefs
            if (!HomeQuickChatDraftCodec.matches(prefs.homeQuickChatDraft, sessionId)) return@withContext
            if (messageDao.countUserMessagesBySession(sessionId) > 0) return@withContext
            val rows = messageDao.listBySession(sessionId)
                .filter { !it.deleted && it.role in HOME_SCENE_ROLES }
            val first = rows.firstOrNull() ?: return@withContext
            if (first.role != "assistant" || first.content == line) return@withContext
            runCatching {
                messageDao.updateContent(first.id, line)
                sessionDao.touch(sessionId, line.take(200), messageDao.countBySession(sessionId), nowIso())
            }.onFailure {
                LocalLogger.w(TAG, "首页轻聊开场白同步失败：${it.message}")
            }
        }

    suspend fun companionMemoriesWithSources(sessionId: String): Set<String> = withContext(Dispatchers.IO) {
        val session = sessionDao.getById(sessionId)?.takeIf { it.usesCompanionMemory() }
            ?: return@withContext emptySet()
        val scope = CompanionMemoryStore(db).ensureScope(session)
        db.companionMemoryDao().memoriesWithSources(scope.id).toSet()
    }

    suspend fun companionMemoryError(sessionId: String): String? = withContext(Dispatchers.IO) {
        val session = sessionDao.getById(sessionId)?.takeIf { it.usesCompanionMemory() } ?: return@withContext null
        val scope = CompanionMemoryStore(db).ensureScope(session)
        db.companionMemoryDao().scope(scope.id)?.error
    }

    suspend fun companionMemoryOverview(sessionId: String): CompanionMemoryOverview = withContext(Dispatchers.IO) {
        val session = requireNotNull(sessionDao.getById(sessionId)?.takeIf { it.companionMode }) {
            "此入口仅管理当前 Agent 角色的独立记忆"
        }
        val scope = CompanionMemoryStore(db).ensureScope(session)
        val pending = db.companionMemoryDao().pending(scope.id, Int.MAX_VALUE).size
        val materials = db.companionMemoryDao().contextMaterials(scope.id)
        val processed = db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM companion_receipts WHERE scopeId = ?", arrayOf(scope.id))
            .use { it.moveToFirst(); it.getInt(0) }
        CompanionMemoryOverview(processed, pending, materials.lastOrNull()?.retrieval, scope.error)
    }

    suspend fun saveFusedMemory(sessionId: String, key: String?, content: String, category: String,
        tags: List<String>, pinned: Boolean, onlyMe: Boolean) = withContext(Dispatchers.IO) {
        val session = requireNotNull(sessionDao.getById(sessionId)).also { require(it.companionMode) }
        CompanionMemoryStore(db).editFused(session, key, content, category, tags, pinned, onlyMe)
    }

    suspend fun setFusedMemoryCore(sessionId: String, key: String, enabled: Boolean) = withContext(Dispatchers.IO) {
        val session = requireNotNull(sessionDao.getById(sessionId)).also { require(it.companionMode) }
        CompanionMemoryStore(db).setCore(session, key, enabled)
    }

    suspend fun deleteFusedMemory(sessionId: String, key: String) = withContext(Dispatchers.IO) {
        val session = requireNotNull(sessionDao.getById(sessionId)).also { require(it.companionMode) }
        CompanionMemoryStore(db).deleteFused(session, key)
    }

    suspend fun fusedMemoryVersions(sessionId: String, key: String): List<com.nekobot.app.data.local.db.CompanionMemoryEntity> = withContext(Dispatchers.IO) {
        val session = requireNotNull(sessionDao.getById(sessionId)).also { require(it.companionMode) }
        db.companionMemoryDao().versions(CompanionMemoryStore(db).ensureScope(session).id, key)
    }

    internal suspend fun fusedMemoryHistory(sessionId: String) = withContext(Dispatchers.IO) {
        val session = requireNotNull(sessionDao.getById(sessionId)).also { require(it.companionMode) }
        db.companionMemoryDao().revisionHistory(CompanionMemoryStore(db).ensureScope(session).id)
    }

    internal suspend fun memoriesAttachedTo(sessionId: String, messageIds: List<String>) = withContext(Dispatchers.IO) {
        com.nekobot.app.data.local.ai.CompanionMemoryInteractions(db).attached(requireNotNull(sessionDao.getById(sessionId)), messageIds)
    }
    internal suspend fun cancelFusedMessageMutation(sessionId: String, messageIds: List<String>) = withContext(Dispatchers.IO) {
        com.nekobot.app.data.local.ai.CompanionMemoryInteractions(db).cancelMutation(requireNotNull(sessionDao.getById(sessionId)), messageIds)
    }
    internal suspend fun memoryMutationMessageIds(sessionId: String, messageId: String, regenerate: Boolean) = withContext(Dispatchers.IO) {
        com.nekobot.app.data.local.ai.CompanionMemoryInteractionPolicy.affected(messageDao.listBySession(sessionId), messageId, regenerate).map { it.id }
    }
    internal suspend fun fusedSelectedMessageIds(sessionId: String, ids: List<String>) = withContext(Dispatchers.IO) {
        ids.distinct().map { id -> requireNotNull(messageDao.getById(id)?.takeIf { it.sessionId == sessionId && !it.deleted }).id }
    }
    internal suspend fun deleteFusedMessages(sessionId: String, ids: List<String>, keepMemories: Boolean?,
        expectation: com.nekobot.app.data.local.ai.CompanionSourceExpectation? = null) = withContext(Dispatchers.IO) {
        val session = requireNotNull(sessionDao.getById(sessionId)).also { require(it.companionMode) }
        historyCopyMutationLock.withLock {
            val rows = ids.distinct().map { id -> requireNotNull(messageDao.getById(id)?.takeIf { it.sessionId == sessionId && !it.deleted }) }
            com.nekobot.app.data.local.ai.CompanionMemoryInteractions(db).mutate(session, rows, keepMemories, expectation = expectation) {
                rows.forEach { messageDao.updateDeleted(it.id, true) }
            }
            invalidateHistoryCopy(sessionId)
        }
        sessionDao.touch(sessionId, messageDao.listRecentRows(sessionId, 1).firstOrNull()?.message?.content?.take(200).orEmpty(),
            messageDao.countBySession(sessionId), nowIso())
    }
    internal suspend fun editFusedMessageAndTruncate(sessionId: String, messageId: String, content: String, keepMemories: Boolean?,
        expectation: com.nekobot.app.data.local.ai.CompanionSourceExpectation? = null) = withContext(Dispatchers.IO) {
        require(content.isNotBlank())
        val session = requireNotNull(sessionDao.getById(sessionId))
        historyCopyMutationLock.withLock {
            val rows = com.nekobot.app.data.local.ai.CompanionMemoryInteractionPolicy.affected(messageDao.listBySession(sessionId), messageId, true)
            com.nekobot.app.data.local.ai.CompanionMemoryInteractions(db).mutate(session, rows, keepMemories, messageId, expectation) {
                messageDao.updateContent(messageId, content)
                rows.drop(1).forEach { messageDao.updateDeleted(it.id, true) }
            }
            invalidateHistoryCopy(sessionId)
        }
        sessionDao.touch(sessionId, content.take(200), messageDao.countBySession(sessionId), nowIso())
        // 后续重新生成复用原用户messageId，避免保留记忆后又用新消息ID重复总结。
        messageId
    }
    internal suspend fun pendingLockedReviews(sessionId: String) = withContext(Dispatchers.IO) {
        com.nekobot.app.data.local.ai.CompanionMemoryInteractions(db).pendingReviews(requireNotNull(sessionDao.getById(sessionId)))
    }
    internal suspend fun savedCompanionReviewReply(sessionId: String) = withContext(Dispatchers.IO) {
        require(sessionDao.getById(sessionId)?.companionMode == true)
        val latest = messageDao.latestCompanionDialogue(sessionId)
        val variant = messageVariantDao.latestCompanionVariant(sessionId)
        com.nekobot.app.data.local.ai.CompanionReviewReply.latest(latest,
            variant?.let { messageDao.getById(it.messageId) }, variant)
    }
    internal suspend fun resolveLockedReview(sessionId: String, id: String, resolution: String, editedContent: String? = null) = withContext(Dispatchers.IO) {
        com.nekobot.app.data.local.ai.CompanionMemoryInteractions(db).resolveReview(requireNotNull(sessionDao.getById(sessionId)), id, resolution, editedContent)
    }
    internal suspend fun fusedMemorySourceViews(sessionId: String, memoryId: String) = withContext(Dispatchers.IO) {
        com.nekobot.app.data.local.ai.CompanionMemoryInteractions(db).sources(requireNotNull(sessionDao.getById(sessionId)), memoryId)
    }
    internal suspend fun restoreFusedMemory(sessionId: String, memoryId: String) = withContext(Dispatchers.IO) {
        CompanionMemoryStore(db).restoreFused(requireNotNull(sessionDao.getById(sessionId)), memoryId)
    }

    suspend fun fusedMemorySources(sessionId: String, memoryId: String): List<com.nekobot.app.data.local.db.CompanionSourceEntity> = withContext(Dispatchers.IO) {
        val session = requireNotNull(sessionDao.getById(sessionId)).also { require(it.companionMode) }
        val scope = CompanionMemoryStore(db).ensureScope(session)
        require(db.companionMemoryDao().memories(scope.id).any { it.id == memoryId })
        db.companionMemoryDao().sources(memoryId)
    }

    suspend fun lockCompanionMemory(sessionId: String, key: String, locked: Boolean): Boolean = withContext(Dispatchers.IO) {
        val session = sessionDao.getById(sessionId)?.takeIf { it.usesCompanionMemory() } ?: return@withContext false
        CompanionMemoryStore(db).lock(session, key, locked)
        true
    }

    /** Read source membership with bounded pages; no generation or chat-state changes. */
    suspend fun readExperienceSourcePage(sessionId: String, archiveId: String, afterMessageId: String? = null): ExperienceSourcePage? =
        withContext(Dispatchers.IO) { ExperienceSourceReader(db).sourcePage(sessionId, archiveId, afterMessageId) }

    suspend fun readChatHistoryWindow(sessionId: String, messageId: String, archiveId: String? = null): ChatHistoryWindow? =
        withContext(Dispatchers.IO) { ExperienceSourceReader(db).historyWindow(sessionId, messageId, archiveId) }

    suspend fun readChatHistoryPage(sessionId: String, cursorId: String, older: Boolean, archiveId: String? = null): ChatHistoryPage? =
        withContext(Dispatchers.IO) { ExperienceSourceReader(db).historyPage(sessionId, cursorId, older, archiveId) }

    /** 查看当前会话的分段经历；按页读取，不能把六万条原话带入页面。 */
    suspend fun listExperienceArchives(
        sessionId: String,
        limit: Int = 200,
        offset: Int = 0
    ): List<com.nekobot.app.data.local.db.LocalExperienceArchiveEntity> = withContext(Dispatchers.IO) {
        db.experienceArchiveDao().listBySession(sessionId, limit.coerceIn(1, 200), offset.coerceAtLeast(0))
    }

    /** Refresh only already loaded rows, preserving the user's pagination and scroll anchor. */
    suspend fun refreshExperienceArchives(sessionId: String, ids: List<String>): List<com.nekobot.app.data.local.db.LocalExperienceArchiveEntity> =
        withContext(Dispatchers.IO) { ids.mapNotNull { db.experienceArchiveDao().getById(it)?.takeIf { row -> row.sessionId == sessionId } } }

    /** 用户编辑经历档案只覆盖摘要和标签，源消息与位置保持不变。 */
    suspend fun updateExperienceArchive(id: String, summary: String, tags: List<String>): Boolean =
        withContext(Dispatchers.IO) {
            val archive = db.experienceArchiveDao().getById(id) ?: return@withContext false
            db.withTransaction {
                db.experienceArchiveDao().updateUserEdits(
                    id,
                    summary.trim(),
                    com.nekobot.app.data.local.ai.MemoryTags.toJson(tags),
                    nowIso()
                )
                // The rolling summary may already contain the pre-edit archive text. It cannot
                // be surgically patched without another paid model call, so invalidate that
                // wording and let the next reply use the corrected archive via recall tools.
                val companion = sessionDao.getById(archive.sessionId)?.takeIf { it.usesCompanionMemory() }
                if (companion != null) {
                    val scope = CompanionMemoryStore(db).ensureScope(companion)
                    db.companionMemoryDao().saveScope(scope.copy(revision = scope.revision + 1))
                }
                val rolling = if (companion == null) messageDao.latestAgentSummaryBySession(archive.sessionId) else null
                val boundaryId = rolling?.agentContextSummaryBoundaryId()
                if (rolling != null && boundaryId != null) {
                    val end = messageDao.cursorOf(archive.endMessageId)
                    val boundary = messageDao.cursorOf(boundaryId)
                    val isOlder = end == null || boundary == null ||
                        end.createdAt < boundary.createdAt ||
                        (end.createdAt == boundary.createdAt && end.rowId <= boundary.rowId)
                    if (isOlder) messageDao.updateSummaryBoundary(
                        rolling.id,
                        "$AGENT_CONTEXT_SUMMARY_PREFIX\n$UNINDEXED_HISTORY_NOTICE",
                        "$AGENT_CONTEXT_SUMMARY_SOURCE$AGENT_CONTEXT_SUMMARY_SOURCE_SEPARATOR$boundaryId"
                    )
                }
            }
            true
        }

    /** 仅展示当前规模与已配置的参考单价；智能路由/故障转移可能改用不同模型。 */
    suspend fun experienceBackfillInfo(sessionId: String): ExperienceBackfillInfo = withContext(Dispatchers.IO) {
        val model = aiModelDao.getActiveByPurpose("chat") ?: aiModelDao.getActive()
        val prices = model?.let {
            ModelPricingCatalog.resolvePrices(it.model, it.provider, it.inputPrice, it.outputPrice)
        }
        val jobs = db.experienceArchiveJobDao()
        var job = jobs.getBySession(sessionId)
        if (job?.status == "running" && activeExperienceBackfills[sessionId]?.isActive != true) {
            job = job.copy(status = "paused", updatedAt = nowIso())
            jobs.upsert(job)
        }
        ExperienceBackfillInfo(
            messageCount = messageDao.countVisibleFinalBySession(sessionId),
            modelName = model?.model,
            inputPricePerMillionUsd = prices?.first,
            outputPricePerMillionUsd = prices?.second,
            job = job
        )
    }

    /**
     * Explicit user-initiated backfill. The caller must show count, model and possible cost
     * before calling this method; enabling long mode or sending a chat never invokes it.
     * Cancellation leaves a durable checkpoint. No source message is changed.
     */
    suspend fun runExperienceBackfill(
        sessionId: String,
        onProgress: (com.nekobot.app.data.local.db.LocalExperienceArchiveJobEntity) -> Unit = {}
    ): Boolean = withContext(Dispatchers.IO) {
        val session = sessionDao.getById(sessionId)
        if (session?.usesCompanionMemory() != true) return@withContext false
        val companionStore = CompanionMemoryStore(db)
        val companionScope = companionStore.ensureScope(session)
        if ((aiModelDao.getActiveByPurpose("chat") ?: aiModelDao.getActive()) == null) {
            throw IllegalStateException("请先配置聊天模型")
        }
        val lock = experienceBackfillLocks.getOrPut(sessionId) { Mutex() }
        if (lock.isLocked) return@withContext false
        lock.withLock {
            val runJob = currentCoroutineContext()[Job]
            if (runJob != null) activeExperienceBackfills[sessionId] = runJob
            val jobs = db.experienceArchiveJobDao()
            var state = jobs.getBySession(sessionId)
                ?: com.nekobot.app.data.local.db.LocalExperienceArchiveJobEntity(
                    sessionId = sessionId,
                    updatedAt = nowIso()
                )
            state = state.copy(
                status = "running",
                totalCount = messageDao.countVisibleFinalBySession(sessionId),
                error = null,
                updatedAt = nowIso()
            )
            jobs.upsert(state)
            onProgress(state)
            try {
                while (true) {
                    currentCoroutineContext().ensureActive()
                    validateCompanionArchiveSources(session, companionScope, emptyList())
                    // A live reply takes priority over maintenance model requests.
                    while (activeGenerations.containsKey(sessionId)) {
                        delay(500)
                        currentCoroutineContext().ensureActive()
                    }
                    val cursor = state.checkpointMessageId?.let { checkpointId ->
                        messageDao.getById(checkpointId)
                            ?.takeIf { it.sessionId == sessionId && !it.deleted }
                            ?.let { messageDao.cursorOf(it.id) }
                    }
                    if (state.checkpointMessageId != null && cursor == null) {
                        // Imported/edited history invalidated the old cursor. Re-scan from the
                        // start: range+fingerprint idempotence prevents duplicate archives.
                        state = state.copy(checkpointMessageId = null, processedCount = 0, updatedAt = nowIso())
                        jobs.upsert(state)
                    }
                    val page = if (cursor == null) {
                        val first = messageDao.firstVisibleRow(sessionId)
                        if (first == null) emptyList() else listOf(first) +
                            messageDao.listVisibleRowsAfter(sessionId, first.message.createdAt, first.rowId, 159)
                    } else {
                        messageDao.listVisibleRowsAfter(sessionId, cursor.createdAt, cursor.rowId, 160)
                    }
                    if (page.isEmpty()) {
                        state = state.copy(status = "done", error = null, updatedAt = nowIso())
                        jobs.upsert(state)
                        onProgress(state)
                        break
                    }
                    val permittedPage = companionStore.permittedHistory(session, page.map { it.message })
                    if (permittedPage.isEmpty()) {
                        state = state.copy(checkpointMessageId = page.last().message.id,
                            processedCount = state.processedCount + page.size, updatedAt = nowIso())
                        jobs.upsert(state)
                        onProgress(state)
                        continue
                    }
                    val result = IncrementalExperienceArchiver(
                        archiveDao = db.experienceArchiveDao(),
                        characterId = session.characterId,
                        validateSources = { rows -> validateCompanionArchiveSources(session, companionScope, rows) },
                        commitGenerated = { candidate, ids, rows -> db.withTransaction {
                            validateCompanionArchiveSources(session, companionScope, rows)
                            db.experienceArchiveDao().saveGenerated(candidate, ids)
                        } },
                        generate = { systemPrompt, userPrompt ->
                            generateExperienceArchive(sessionId, systemPrompt, userPrompt)
                        }
                    ).archiveNewOldMessages(sessionId, permittedPage, "", independentSegments = true)
                    val processedIndex = page.indexOfLast {
                        it.message.id == result.processedThroughMessageId
                    }
                    if (processedIndex < 0) {
                        state = state.copy(
                            status = if (page.size < 160) "done" else "failed",
                            error = if (page.size < 160) "最后一条用户消息尚无回复，原话仍可查询" else "这一页没有可归档的完整回合",
                            updatedAt = nowIso()
                        )
                        jobs.upsert(state)
                        onProgress(state)
                        break
                    }
                    state = state.copy(
                        checkpointMessageId = page[processedIndex].message.id,
                        processedCount = state.processedCount + processedIndex + 1,
                        generatedCount = state.generatedCount + result.generatedCount,
                        updatedAt = nowIso()
                    )
                    jobs.upsert(state)
                    onProgress(state)
                    // Yield between small batches; if the user starts chatting, the next loop
                    // pauses before making another paid utility request.
                    delay(150)
                }
                true
            } catch (cancelled: CancellationException) {
                withContext(NonCancellable) {
                    state = state.copy(status = "paused", updatedAt = nowIso())
                    jobs.upsert(state)
                    onProgress(state)
                }
                throw cancelled
            } catch (error: Exception) {
                state = state.copy(status = "failed", error = error.message?.take(300), updatedAt = nowIso())
                jobs.upsert(state)
                onProgress(state)
                false
            } finally {
                if (runJob != null) activeExperienceBackfills.remove(sessionId, runJob)
            }
        }
    }

    private fun com.nekobot.app.data.local.db.LocalCharacterMemoryEntity.toLegacyMemory(characterName: String = ""): com.nekobot.app.data.model.LegacyMemory {
        val typeLabel = when (type) {
            "flash" -> "short"
            "short" -> "short"
            else -> "long"
        }
        val priorityLabel = when {
            importance >= 8 -> "high"
            importance >= 4 -> "normal"
            else -> "low"
        }
        return com.nekobot.app.data.model.LegacyMemory(
            id = id,
            title = title,
            content = content,
            summary = summary,
            type = typeLabel,
            priority = priorityLabel,
            targetId = targetId,
            characterName = characterName,
            createdAt = createdAt,
            updatedAt = updatedAt ?: createdAt,
            category = category,  // 真实 memoryfs category
            tags = com.nekobot.app.data.local.ai.MemoryTags.fromJson(tagsJson)
        )
    }

    // ==================== AI 立绘生成（本地模式） ====================

    /**
     * 本地模式 AI 立绘生成：调用 purpose=image_generation 模型生成竖版立绘，
     * 保存到 filesDir/portraits/，返回与远程一致的成功响应（直接 completed，无需轮询）。
     *
     * 失败时返回 success=false 的 JsonObject：
     * - 未配置图片生成模型 → need_config=true
     * - 其他错误 → error 字段
     */
    suspend fun generatePortraitLocal(
        characterName: String,
        description: String,
        basicInfo: String,
        personality: String
    ): com.google.gson.JsonElement = withContext(Dispatchers.IO) {
        try {
            val prompt = buildPortraitPrompt(characterName, description, basicInfo, personality)
            // 竖版立绘：portrait 尺寸（1024x1792），便于呈现全身角色
            val images = generateImages(prompt = prompt, size = "1024x1792", n = 1)
            if (images.isEmpty()) {
                throw IllegalStateException("图片生成未返回结果")
            }
            // 从缓存复制到 portraits 目录
            val ctx = appContext ?: throw IllegalStateException("应用上下文未初始化")
            val dir = java.io.File(ctx.filesDir, "portraits")
            if (!dir.exists()) dir.mkdirs()
            val sourceUri = android.net.Uri.parse(images.first().cacheUri)
            val sourceFile = sourceUri.path?.let { java.io.File(it) }
            val targetFile = java.io.File(dir, "portrait_${UUID.randomUUID().toString().take(16)}.png")
            if (sourceFile != null && sourceFile.exists()) {
                sourceFile.copyTo(targetFile, overwrite = true)
            } else {
                // 回退：通过 ContentResolver 读取
                ctx.contentResolver.openInputStream(sourceUri)?.use { input ->
                    targetFile.outputStream().use { output -> input.copyTo(output) }
                } ?: throw IllegalStateException("无法读取生成的图片")
            }
            val portraitUrl = android.net.Uri.fromFile(targetFile).toString()
            com.google.gson.JsonObject().apply {
                addProperty("success", true)
                addProperty("status", "completed")
                addProperty("portrait_url", portraitUrl)
            }
        } catch (e: IllegalStateException) {
            // 未配置图片生成模型等配置类错误
            com.google.gson.JsonObject().apply {
                addProperty("success", false)
                val msg = e.message ?: "AI 立绘生成失败"
                addProperty("need_config", msg.contains("未配置") || msg.contains("image_generation"))
                addProperty("error", msg)
            }
        } catch (e: Exception) {
            com.google.gson.JsonObject().apply {
                addProperty("success", false)
                addProperty("error", e.message ?: "AI 立绘生成失败")
            }
        }
    }

    /** 构建立绘生成 prompt：综合角色名/描述/基础信息/人格，引导生成竖版动漫立绘。 */
    private fun buildPortraitPrompt(
        characterName: String,
        description: String,
        basicInfo: String,
        personality: String
    ): String {
        val sb = StringBuilder()
        sb.append("anime style full-body character portrait, vertical composition, high quality, detailed, ")
        sb.append("character name: $characterName")
        if (description.isNotBlank()) sb.append(", description: $description")
        if (basicInfo.isNotBlank()) sb.append(", basic info: $basicInfo")
        if (personality.isNotBlank()) sb.append(", personality: $personality")
        sb.append(", solo, clean background, masterpiece, best quality")
        return sb.toString()
    }

    // ==================== 状态历程（UI 用） ====================

    /**
     * 获取会话最新的角色运行时状态快照（用于会话详情页"角色进行时状态"展示）。
     * 从 local_state_snapshots 读取最后一条记录，构造与远程 character_runtime_snapshot 一致的 JsonObject。
     * 没有快照时返回 null。
     */
    suspend fun getLatestStateSnapshot(sessionId: String): com.google.gson.JsonObject? = withContext(Dispatchers.IO) {
        val latest = db.stateSnapshotDao().getLatestForSession(sessionId) ?: return@withContext null
        com.google.gson.JsonObject().apply {
            addProperty("mood", latest.mood)
            addProperty("mood_intensity", latest.moodIntensity)
            addProperty("energy", latest.energy)
            addProperty("affection", latest.affection)
            addProperty("trust", latest.trust)
            addProperty("familiarity", latest.familiarity)
            addProperty("dependency", latest.dependency)
            addProperty("security", latest.security)
            addProperty("jealousy", latest.jealousy)
        }
    }

    /**
     * 构建本地模式的状态历程时间线。
     *
     * 从 local_state_snapshots 读取每轮 after_turn 写入的真实状态快照，
     * 呈现情绪/精力/关系六维（含 jealousy）随时间的演变，以及本轮质量评分。
     * 快照按时间正序存储，正序返回（旧→新）供 UI 展示，UI 初始定位到末尾（最新）。
     */
    suspend fun listStateHistory(sessionId: String): List<Map<String, Any>> = withContext(Dispatchers.IO) {
        val snapshots = db.stateSnapshotDao().listBySession(sessionId)
        snapshots.mapIndexed { idx, snap ->
            val entry = mutableMapOf<String, Any>(
                "timestamp" to snap.timestamp,
                "type" to "state_snapshot",
                "source" to "local_runtime",
                "trigger_type" to snap.triggerType,
                "mood" to snap.mood,
                "mood_intensity" to snap.moodIntensity,
                "energy" to snap.energy,
                // 关系六维（含 jealousy）
                "affection" to snap.affection,
                "trust" to snap.trust,
                "familiarity" to snap.familiarity,
                "dependency" to snap.dependency,
                "security" to snap.security,
                "jealousy" to snap.jealousy,
                // 对话回放：本轮对话原文 + 1-based 序号（按时间顺序）
                "message_index" to (idx + 1)
            )
            snap.userMessage?.takeIf { it.isNotBlank() }?.let { entry["user_message"] = it }
            snap.assistantMessage?.takeIf { it.isNotBlank() }?.let { entry["assistant_message"] = it }
            // 质量评分（AutoState 产出，可空）
            snap.qualityScoresJson?.let { json ->
                try {
                    val obj = JsonParser.parseString(json).asJsonObject
                    for ((k, v) in obj.entrySet()) {
                        if (v.isJsonPrimitive) entry["quality_$k"] = v.asFloat
                    }
                } catch (e: Exception) {
                    LocalLogger.w(TAG, R.string.log_repo_quality_parse_failed, e.message)
                }
            }
            entry
        }
    }

    // ==================== 扩展功能：Hook ====================

    suspend fun listHooks(): List<Hook> = withContext(Dispatchers.IO) {
        db.hookDao().listAll().map { it.toHook() }
    }

    suspend fun createHook(req: HookRequest): Hook = withContext(Dispatchers.IO) {
        val now = nowIso()
        val entity = LocalHookEntity(
            id = UUID.randomUUID().toString(),
            name = req.name,
            event = req.event,
            description = req.description,
            enabled = req.enabled,
            scope = req.scope,
            priority = req.priority,
            actionsJson = gson.toJson(req.actions),
            conditionsJson = req.conditions?.let { gson.toJson(it) },
            permissionsJson = req.permissions?.let { gson.toJson(it) },
            timeoutMs = req.timeoutMs,
            maxRetries = req.maxRetries,
            triggerMode = req.triggerMode,
            conditionLogic = req.conditionLogic,
            characterId = req.characterId,
            conversationId = req.conversationId,
            userId = req.userId,
            createdAt = now,
            updatedAt = now
        )
        db.hookDao().upsert(entity)
        entity.toHook()
    }

    suspend fun updateHook(id: String, req: HookRequest): Hook = withContext(Dispatchers.IO) {
        val existing = db.hookDao().getById(id) ?: throw IllegalStateException("Hook 不存在")
        val updated = existing.copy(
            name = req.name,
            event = req.event,
            description = req.description,
            enabled = req.enabled,
            scope = req.scope,
            priority = req.priority,
            actionsJson = gson.toJson(req.actions),
            conditionsJson = req.conditions?.let { gson.toJson(it) },
            permissionsJson = req.permissions?.let { gson.toJson(it) },
            timeoutMs = req.timeoutMs,
            maxRetries = req.maxRetries,
            triggerMode = req.triggerMode,
            conditionLogic = req.conditionLogic,
            characterId = req.characterId,
            conversationId = req.conversationId,
            userId = req.userId,
            updatedAt = nowIso()
        )
        db.hookDao().upsert(updated)
        updated.toHook()
    }

    suspend fun deleteHook(id: String) = withContext(Dispatchers.IO) {
        db.hookDao().deleteById(id)
    }

    suspend fun toggleHook(id: String): Hook = withContext(Dispatchers.IO) {
        val existing = db.hookDao().getById(id) ?: throw IllegalStateException("Hook 不存在")
        val newEnabled = !existing.enabled
        db.hookDao().setEnabled(id, newEnabled)
        existing.copy(enabled = newEnabled).toHook()
    }

    /**
     * 本地模式 Hook 测试：构造一个临时 Hook 直接执行 actions，返回执行结果。
     *
     * 入参格式与后端 `/api/hooks/test` 一致：可传入完整 Hook 对象或仅 actions 数组。
     * 测试执行不持久化，仅触发 actions 并通过 HookExecutor.events 推送通知。
     */
    suspend fun testHook(body: JsonElement): JsonElement = withContext(Dispatchers.IO) {
        try {
            val obj = body.takeIf { it.isJsonObject }?.asJsonObject
            val actions = obj?.get("actions")?.takeIf { it.isJsonArray }
                ?.let { it.asJsonArray.map { el -> el } }
                ?: (if (body.isJsonArray) body.asJsonArray.map { it } else emptyList())
            val tempHook = com.nekobot.app.data.model.Hook(
                id = "test_${System.currentTimeMillis()}",
                name = obj?.get("name")?.takeUnless { it.isJsonNull }?.asString ?: "测试 Hook",
                event = obj?.get("event")?.takeUnless { it.isJsonNull }?.asString ?: "test",
                actions = actions,
                enabled = true,
                triggerMode = "always",
                conditionLogic = "and"
            )
            hookExecutor.triggerHookDirectly(
                hook = tempHook,
                conversationId = obj?.get("conversation_id")?.takeUnless { it.isJsonNull }?.asString ?: "test_session",
                characterId = obj?.get("character_id")?.takeUnless { it.isJsonNull }?.asString
            )
            JsonObject().apply {
                addProperty("success", true)
                addProperty("message", "Hook 已执行（请查看日志和聊天界面通知）")
                addProperty("actions_executed", actions.size)
                add("input", body)
            }
        } catch (e: Exception) {
            JsonObject().apply {
                addProperty("success", false)
                addProperty("message", "Hook 执行失败: ${e.message}")
                add("input", body)
            }
        }
    }

    suspend fun listHookLogs(hookId: String?, limit: Int): List<HookExecutionLog> = withContext(Dispatchers.IO) {
        val effectiveLimit = limit.coerceIn(1, 500)
        val logs = if (hookId.isNullOrBlank()) {
            db.hookLogDao().listAll(effectiveLimit)
        } else {
            db.hookLogDao().listByHook(hookId, effectiveLimit)
        }
        logs.map { it.toHookExecutionLog() }
    }

    suspend fun hookStats(): JsonElement = withContext(Dispatchers.IO) {
        val total = db.hookDao().listAll().size
        val enabled = db.hookDao().listEnabled().size
        JsonObject().apply {
            addProperty("total", total)
            addProperty("enabled", enabled)
            addProperty("disabled", total - enabled)
        }
    }

    private fun LocalHookEntity.toHook(): Hook = Hook(
        id = id,
        name = name,
        event = event,
        actions = runCatching { JsonParser.parseString(actionsJson).asJsonArray.map { it } }.getOrDefault(emptyList()),
        description = description,
        enabled = enabled,
        scope = scope,
        priority = priority,
        conditions = conditionsJson?.let { runCatching { JsonParser.parseString(it) }.getOrNull() },
        permissions = permissionsJson?.let { runCatching { JsonParser.parseString(it) }.getOrNull() },
        timeoutMs = timeoutMs,
        maxRetries = maxRetries,
        triggerMode = triggerMode,
        conditionLogic = conditionLogic,
        characterId = characterId,
        conversationId = conversationId,
        userId = userId,
        createdAt = createdAt,
        updatedAt = updatedAt
    )

    /** Hook 执行日志实体转 API 模型，供 HooksScreen 展示。 */
    private fun com.nekobot.app.data.local.db.LocalHookLogEntity.toHookExecutionLog(): HookExecutionLog =
        HookExecutionLog(
            id = id,
            hookId = hookId,
            eventId = eventId,
            status = status,
            actionsExecuted = actionsExecuted,
            error = error,
            durationMs = durationMs,
            conversationId = conversationId,
            eventType = eventType,
            createdAt = createdAt
        )

    // ==================== 扩展功能：本地知识库 ====================

    suspend fun listKnowledge(): List<KnowledgeDocument> = withContext(Dispatchers.IO) {
        knowledgeManager.list()
    }

    suspend fun createKnowledge(req: KnowledgeDocumentRequest): KnowledgeDocument =
        withContext(Dispatchers.IO) { knowledgeManager.create(req) }

    suspend fun updateKnowledge(id: String, req: KnowledgeDocumentRequest): KnowledgeDocument =
        withContext(Dispatchers.IO) { knowledgeManager.update(id, req) }

    suspend fun deleteKnowledge(id: String) = withContext(Dispatchers.IO) {
        knowledgeManager.delete(id)
    }

    suspend fun importKnowledge(
        fileName: String,
        mimeType: String?,
        bytes: ByteArray
    ): KnowledgeDocument = withContext(Dispatchers.IO) {
        knowledgeManager.import(fileName, mimeType, bytes)
    }

    suspend fun indexKnowledge(id: String): JsonElement = withContext(Dispatchers.IO) {
        knowledgeManager.index(id)
        JsonObject().apply {
            addProperty("success", true)
            addProperty("document_id", id)
        }
    }

    suspend fun knowledgeStats(): KnowledgeStats = withContext(Dispatchers.IO) {
        knowledgeManager.stats()
    }

    suspend fun searchKnowledge(req: KnowledgeSearchRequest): List<KnowledgeSearchResult> =
        withContext(Dispatchers.IO) {
            knowledgeManager.search(req.query, req.topK)
        }

    suspend fun rebuildKnowledge(): JsonElement = withContext(Dispatchers.IO) {
        knowledgeManager.rebuild()
        JsonObject().apply { addProperty("success", true) }
    }

    // ==================== 扩展功能：任务中心 ====================

    suspend fun listTasks(): List<TaskItem> = withContext(Dispatchers.IO) {
        db.taskDao().listAll().map { it.toTaskItem() }
    }

    suspend fun createTask(req: TaskRequest): TaskItem = withContext(Dispatchers.IO) {
        validateTaskRequest(req)
        val now = nowIso()
        val entity = LocalTaskEntity(
            id = UUID.randomUUID().toString(),
            name = req.name,
            description = req.description,
            enabled = req.enabled,
            trigger = req.trigger,
            configJson = req.config?.let { gson.toJson(it) },
            targetSessionId = req.targetSessionId,
            prompt = req.prompt,
            createdAt = now
        )
        db.taskDao().upsert(entity)
        scheduleTask(entity).toTaskItem()
    }

    suspend fun updateTask(id: String, req: TaskRequest): TaskItem = withContext(Dispatchers.IO) {
        validateTaskRequest(req)
        val existing = db.taskDao().getById(id) ?: throw IllegalStateException("任务不存在")
        val updated = existing.copy(
            name = req.name,
            description = req.description,
            enabled = req.enabled,
            trigger = req.trigger,
            configJson = req.config?.let { gson.toJson(it) },
            targetSessionId = req.targetSessionId,
            prompt = req.prompt
        )
        db.taskDao().upsert(updated)
        scheduleTask(updated).toTaskItem()
    }

    suspend fun deleteTask(id: String) = withContext(Dispatchers.IO) {
        automationScheduler?.cancelTask(id)
        db.taskDao().deleteById(id)
    }

    suspend fun toggleTask(id: String): TaskItem = withContext(Dispatchers.IO) {
        val existing = db.taskDao().getById(id) ?: throw IllegalStateException("任务不存在")
        val newEnabled = !existing.enabled
        db.taskDao().setEnabled(id, newEnabled)
        scheduleTask(existing.copy(enabled = newEnabled)).toTaskItem()
    }

    /** 立即执行任务；定时任务也复用这一条真实聊天 Pipeline。 */
    suspend fun runTask(id: String): JsonElement {
        val result = executeTask(id, requireEnabled = false)
        return JsonObject().apply {
            addProperty("success", true)
            addProperty("message", result.content)
            addProperty("task_id", id)
            result.sessionId?.let { addProperty("session_id", it) }
        }
    }

    suspend fun executeScheduledTask(id: String): AutomationExecutionResult =
        executeTask(id, requireEnabled = true)

    private suspend fun executeTask(
        id: String,
        requireEnabled: Boolean
    ): AutomationExecutionResult = withContext(Dispatchers.IO) {
        var task = db.taskDao().getById(id) ?: throw IllegalStateException("任务不存在")
        if (requireEnabled && !task.enabled) {
            return@withContext AutomationExecutionResult(
                title = task.name,
                content = "",
                notify = false
            )
        }
        val prompt = task.prompt?.trim().orEmpty()
        require(prompt.isNotBlank()) { "任务未配置执行提示词" }
        check(runningTaskIds.add(id)) { "任务正在执行中" }

        try {
            var session = task.targetSessionId?.let { sessionDao.getById(it) }
            if (!task.targetSessionId.isNullOrBlank() && session == null) {
                throw IllegalStateException("目标会话不存在：${task.targetSessionId}")
            }
            if (session == null) {
                val created = createSession(
                    CreateSessionRequest(
                        name = "任务 · ${task.name}",
                        sessionMode = "agent",
                        systemPrompt = task.description
                    )
                )
                session = sessionDao.getById(created.id ?: error("创建任务会话失败"))
                    ?: error("创建任务会话失败")
                task = task.copy(targetSessionId = session.id)
                db.taskDao().upsert(task)
            }
            val targetSession = session ?: error("创建任务会话失败")

            val startedAt = nowIso()
            db.taskDao().updateExecutionState(id, "running", null, startedAt)
            val content = executeAutomationPrompt(
                sessionId = targetSession.id,
                prompt = prompt,
                assistantSource = "task_center",
                allowTools = targetSession.sessionMode.equals("agent", ignoreCase = true)
            )
            // 一次性任务在成功后才关闭；失败时保持启用，让重试/下次启动仍能补跑，
            // 避免此前“先禁用再执行”导致失败即永久丢任务。
            val isOneShot = task.trigger.equals("run_at", true) || task.trigger.equals("date", true)
            if (isOneShot) {
                db.taskDao().setEnabled(id, false)
                db.taskDao().updateNextRun(id, null)
            }
            db.taskDao().updateExecutionState(id, "success", null, nowIso())
            AutomationExecutionResult(
                title = "任务完成 · ${task.name}",
                content = content,
                sessionId = targetSession.id
            )
        } catch (error: Exception) {
            db.taskDao().updateExecutionState(id, "failed", error.message, nowIso())
            throw error
        } finally {
            runningTaskIds.remove(id)
        }
    }

    private suspend fun scheduleTask(
        task: LocalTaskEntity,
        preserveExisting: Boolean = false,
        appendAfterCurrent: Boolean = false
    ): LocalTaskEntity {
        val calculated = if (task.enabled) {
            val preserved = task.nextRun
                ?.takeIf { preserveExisting }
                ?.let(::parseStoredInstant)
                // 进程被杀/设备关机期间错过的执行点：不能让过期时间一直沿用，
                // 否则任务会永远停在过去的时间点上再也不触发。逾期的排到下一个有效时间。
                ?.takeIf { !isOverdue(it) }
            val next = preserved ?: LocalScheduleCalculator.nextRun(task.trigger, task.configJson)
            val overdueExisted = task.nextRun != null && preserved == null
            if (overdueExisted) {
                com.nekobot.app.data.local.LocalLogger.i(TAG, R.string.log_repo_task_expired, task.name, next)
            }
            next
        } else {
            null
        }
        val next = automationScheduler?.scheduleTask(
            task = task,
            preferredDueAt = calculated,
            replaceExisting = !preserveExisting,
            appendAfterCurrent = appendAfterCurrent
        ) ?: calculated
        val nextText = next?.atZone(ZoneId.systemDefault())?.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        db.taskDao().updateNextRun(task.id, nextText)
        return task.copy(nextRun = nextText)
    }

    /**
     * 判断某个已存的执行时间是否已经过期到不该再沿用。
     *
     * 留 [OVERDUE_GRACE_MINUTES] 的宽限期：刚过去一两分钟的触发点仍然照原时间补跑
     * （WorkManager 会立即执行），只有明显陈旧的时间点才重新计算。
     */
    private fun isOverdue(dueAt: Instant): Boolean =
        dueAt.isBefore(Instant.now().minusSeconds(OVERDUE_GRACE_MINUTES * 60L))

    private fun validateTaskRequest(req: TaskRequest) {
        require(req.name.isNotBlank()) { "任务名称不能为空" }
        require(!req.prompt.isNullOrBlank()) { "任务提示词不能为空" }
        require(req.trigger in setOf("interval", "cron", "run_at", "date", "manual")) {
            "不支持的任务触发方式：${req.trigger}"
        }
        if (req.trigger != "manual") {
            require(LocalScheduleCalculator.nextRun(req.trigger, req.config?.toString()) != null) {
                when (req.trigger) {
                    "cron" -> "Cron 表达式无效"
                    "run_at", "date" -> "指定运行时间无效"
                    else -> "任务调度配置无效"
                }
            }
        }
    }

    private suspend fun executeAutomationPrompt(
        sessionId: String,
        prompt: String,
        assistantSource: String,
        allowTools: Boolean,
        persistUserMessage: Boolean = true,
        metadata: Map<String, Any> = emptyMap()
    ): String {
        val model = getRoutedModel(sessionId, prompt)
            ?: throw IllegalStateException("请先配置并启用聊天模型")
        var failure: String? = null
        chatWithPipeline(
            sessionId = sessionId,
            userMessage = prompt,
            activeModel = model,
            persistUserMessage = persistUserMessage,
            internalMetadata = metadata,
            assistantSource = assistantSource,
            allowTools = allowTools
        ).collect { event ->
            if (event is RealtimeEvent.Error) failure = event.message
        }
        failure?.let { throw IllegalStateException(it) }
        return messageDao.latestBySource(sessionId, assistantSource)?.content
            ?: messageDao.listBySession(sessionId)
                .lastOrNull { it.role == "assistant" }
                ?.content
            ?: throw IllegalStateException("AI 未生成可保存的结果")
    }

    private fun LocalTaskEntity.toTaskItem(): TaskItem = TaskItem(
        id = id,
        kind = kind,
        name = name,
        description = description,
        enabled = enabled,
        trigger = trigger,
        config = configJson?.let { runCatching { JsonParser.parseString(it) }.getOrNull() },
        targetSessionId = targetSessionId,
        prompt = prompt,
        createdAt = createdAt,
        lastRun = lastRun,
        nextRun = nextRun,
        status = status,
        lastError = lastError
    )

    // ==================== 扩展功能：工作流 ====================

    suspend fun listWorkflows(): List<Workflow> = withContext(Dispatchers.IO) {
        db.workflowDao().listAll().map { it.toWorkflow() }
    }

    suspend fun createWorkflow(req: WorkflowRequest): Workflow = withContext(Dispatchers.IO) {
        validateWorkflowRequest(req)
        val entity = LocalWorkflowEntity(
            id = UUID.randomUUID().toString(),
            name = req.name,
            description = req.description,
            enabled = req.enabled,
            trigger = req.trigger,
            configJson = req.config?.let { gson.toJson(it) },
            createdAt = nowIso()
        )
        db.workflowDao().upsert(entity)
        scheduleWorkflow(entity).toWorkflow()
    }

    suspend fun updateWorkflow(id: String, req: WorkflowRequest): Workflow = withContext(Dispatchers.IO) {
        validateWorkflowRequest(req)
        val existing = db.workflowDao().getById(id) ?: throw IllegalStateException("工作流不存在")
        val updated = existing.copy(
            name = req.name,
            description = req.description,
            enabled = req.enabled,
            trigger = req.trigger,
            configJson = req.config?.let { gson.toJson(it) }
        )
        db.workflowDao().upsert(updated)
        scheduleWorkflow(updated).toWorkflow()
    }

    suspend fun deleteWorkflow(id: String) = withContext(Dispatchers.IO) {
        automationScheduler?.cancelWorkflow(id)
        db.workflowDao().deleteById(id)
    }

    suspend fun toggleWorkflow(id: String): Workflow = withContext(Dispatchers.IO) {
        val existing = db.workflowDao().getById(id) ?: throw IllegalStateException("工作流不存在")
        val newEnabled = !existing.enabled
        db.workflowDao().setEnabled(id, newEnabled)
        scheduleWorkflow(existing.copy(enabled = newEnabled)).toWorkflow()
    }

    suspend fun executeWorkflow(id: String): JsonElement {
        val result = executeWorkflowInternal(
            id = id,
            requireEnabled = false,
            triggerSource = "manual"
        )
        return JsonObject().apply {
            addProperty("success", true)
            addProperty("message", result.content)
            addProperty("workflow_id", id)
            result.sessionId?.let { addProperty("session_id", it) }
        }
    }

    suspend fun executeScheduledWorkflow(id: String): AutomationExecutionResult =
        executeWorkflowInternal(
            id = id,
            requireEnabled = true,
            triggerSource = "scheduler"
        )

    private suspend fun executeWorkflowInternal(
        id: String,
        requireEnabled: Boolean,
        triggerSource: String
    ): AutomationExecutionResult = withContext(Dispatchers.IO) {
        var workflow = db.workflowDao().getById(id) ?: throw IllegalStateException("工作流不存在")
        if (requireEnabled && !workflow.enabled) {
            return@withContext AutomationExecutionResult(
                title = workflow.name,
                content = "",
                notify = false
            )
        }
        check(runningWorkflowIds.add(id)) { "工作流正在执行中" }
        try {
            var session = workflow.sessionId?.let { sessionDao.getById(it) }
            if (session == null) {
                val created = createSession(
                    CreateSessionRequest(
                        name = "工作流 · ${workflow.name}",
                        sessionMode = "agent",
                        systemPrompt = workflow.description
                    )
                )
                session = sessionDao.getById(created.id ?: error("创建工作流会话失败"))
                    ?: error("创建工作流会话失败")
                db.workflowDao().updateSessionId(id, session.id)
                workflow = workflow.copy(sessionId = session.id)
            }
            val targetSession = session ?: error("创建工作流会话失败")
            val configPrompt = workflow.configJson
                ?.let { runCatching { JsonParser.parseString(it).asJsonObject }.getOrNull() }
                ?.get("prompt")
                ?.takeIf { it.isJsonPrimitive }
                ?.asString
                ?.trim()
            val workflowDescription = configPrompt
                ?: workflow.description?.trim()?.takeIf(String::isNotBlank)
                ?: "执行工作流「${workflow.name}」，分析当前会话并完成可执行的步骤。"
            val prompt = """
                [工作流触发 - $triggerSource] 请根据以下工作流描述执行任务。触发时间：${OffsetDateTime.now()}

                $workflowDescription
            """.trimIndent()

            db.workflowDao().updateExecutionState(id, "running", null, nowIso())
            val content = executeAutomationPrompt(
                sessionId = targetSession.id,
                prompt = prompt,
                assistantSource = "workflow",
                allowTools = true
            )
            db.workflowDao().updateExecutionState(id, "success", null, nowIso())
            AutomationExecutionResult(
                title = "工作流完成 · ${workflow.name}",
                content = content,
                sessionId = targetSession.id
            )
        } catch (error: Exception) {
            db.workflowDao().updateExecutionState(id, "failed", error.message, nowIso())
            throw error
        } finally {
            runningWorkflowIds.remove(id)
        }
    }

    private suspend fun scheduleWorkflow(
        workflow: LocalWorkflowEntity,
        preserveExisting: Boolean = false,
        appendAfterCurrent: Boolean = false
    ): LocalWorkflowEntity {
        val calculated = if (workflow.enabled && workflow.trigger.equals("cron", true)) {
            val preserved = workflow.nextRun
                ?.takeIf { preserveExisting }
                ?.let(::parseStoredInstant)
                // 同 scheduleTask：过期时间点必须重新计算，否则后台定时工作流会永久停摆。
                ?.takeIf { !isOverdue(it) }
            if (workflow.nextRun != null && preserved == null) {
                com.nekobot.app.data.local.LocalLogger.i(TAG, R.string.log_repo_workflow_expired, workflow.name)
            }
            preserved ?: LocalScheduleCalculator.nextRun(workflow.trigger, workflow.configJson)
        } else {
            null
        }
        val next = automationScheduler?.scheduleWorkflow(
            workflow = workflow,
            preferredDueAt = calculated,
            replaceExisting = !preserveExisting,
            appendAfterCurrent = appendAfterCurrent
        ) ?: calculated
        val nextText = next?.atZone(ZoneId.systemDefault())?.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        db.workflowDao().updateNextRun(workflow.id, nextText)
        return workflow.copy(nextRun = nextText)
    }

    private fun validateWorkflowRequest(req: WorkflowRequest) {
        require(req.name.isNotBlank()) { "工作流名称不能为空" }
        require(!req.description.isNullOrBlank()) { "工作流描述不能为空" }
        require(req.trigger in setOf("manual", "cron")) {
            "不支持的工作流触发方式：${req.trigger}"
        }
        if (req.trigger == "cron") {
            require(LocalScheduleCalculator.nextRun(req.trigger, req.config?.toString()) != null) {
                "Cron 表达式无效"
            }
        }
    }

    /**
     * AI 生成工作流：使用 chat 故障转移队列，根据用户描述生成 [WorkflowRequest]。
     * 返回的请求由调用方决定是否调用 [createWorkflow] 持久化。
     */
    suspend fun aiGenerateWorkflow(description: String): WorkflowRequest = withContext(Dispatchers.IO) {
        val systemPrompt = buildWorkflowSystemPrompt()
        val messages = listOf(
            mapOf("role" to "system", "content" to systemPrompt),
            mapOf("role" to "user", "content" to "请根据以下描述生成工作流配置：\n\n${description.trim()}")
        )
        val execution = executeChatOnceViaQueue(messages)
        val result = execution.value
        recordFailoverTokenUsage(
            execution, "web", TokenStatsManager.PURPOSE_UTILITY, sessionId = ""
        )
        val content = stripMarkdownCodeFence(result.content)
        val obj = JsonParser.parseString(content).asJsonObject
        val name = obj.get("name")?.takeIf { !it.isJsonNull }?.asString
            ?: throw IllegalStateException("AI 未返回工作流名称")
        val workflowDesc = obj.get("description")?.takeIf { !it.isJsonNull }?.asString
        val trigger = obj.get("trigger")?.takeIf { !it.isJsonNull }?.asString?.lowercase()
            ?: "manual"
        val enabled = obj.get("enabled")?.takeIf { !it.isJsonNull }?.asBoolean ?: true
        val config: JsonElement? = when (trigger) {
            "cron" -> {
                val cronExpr = obj.get("cron")?.takeIf { !it.isJsonNull }?.asString
                    ?: obj.get("config")?.takeIf { it.isJsonObject }
                        ?.asJsonObject?.get("cron")?.takeIf { !it.isJsonNull }?.asString
                if (cronExpr.isNullOrBlank()) null
                else JsonObject().apply { addProperty("cron", cronExpr) }
            }
            else -> null
        }
        WorkflowRequest(
            name = name,
            description = workflowDesc,
            enabled = enabled,
            trigger = if (trigger in listOf("manual", "cron")) trigger else "manual",
            config = config
        )
    }

    /** 工作流 AI 生成的 system prompt，约束 AI 仅返回严格 JSON */
    private fun buildWorkflowSystemPrompt(): String = """你是一个工作流生成助手。用户会描述想要的工作流，你需要生成一个工作流配置 JSON。

你必须严格按照以下JSON格式返回（不要包含任何额外的文字说明，只返回JSON）：

{
    "name": "工作流名称（简短，10字以内）",
    "description": "工作流的详细描述（30字以内）",
    "trigger": "触发方式，仅限 manual 或 cron",
    "enabled": true,
    "cron": "仅当 trigger 为 cron 时填写 cron 表达式，例如 0 8 * * *"
}

规则：
1. 仅返回 JSON，不要添加 markdown 代码块或说明文字。
2. trigger 必须是 manual 或 cron 之一。
3. 如果用户描述中提到定时（每天、每小时等），使用 cron；否则使用 manual。
4. cron 表达式使用 5 字段标准格式（分 时 日 月 周）。
5. name 必须简短且能体现工作流用途。
6. description 应说明工作流的目的和预期效果。
7. name 与 description 使用${AiOutputLanguage.languageName()}书写。

${AiOutputLanguage.directive()}
""".trimIndent()

    private fun LocalWorkflowEntity.toWorkflow(): Workflow = Workflow(
        id = id,
        name = name,
        description = description,
        enabled = enabled,
        trigger = trigger,
        config = configJson?.let { runCatching { JsonParser.parseString(it) }.getOrNull() },
        createdAt = createdAt,
        sessionId = sessionId,
        lastRun = lastRun,
        nextRun = nextRun,
        status = status,
        lastError = lastError
    )

    // ==================== 扩展功能：Skills ====================

    suspend fun listSkills(): List<Skill> = withContext(Dispatchers.IO) {
        db.skillDao().listAll().map { entity ->
            if (localSkillStorage != null && !localSkillStorage.exists(entity.name)) {
                localSkillStorage.save(entity.name, skillMd = null, referenceMd = null)
            }
            entity.toSkill()
        }
    }

    suspend fun readSkillFile(skillName: String, relativePath: String): String = withContext(Dispatchers.IO) {
        localSkillStorage?.readText(skillName, relativePath)
            ?: throw IllegalStateException("本地 Skill 存储不可用")
    }

    /**
     * 把 Skill 目录整体打包成 ZIP，供界面保存到下载目录。
     *
     * 打包内容为该 Skill 目录下除 `config.json` 外的全部文件，
     * 生成的包结构与 GitHub 下载的 Skill 包一致，可直接再次安装。
     */
    suspend fun exportSkillZip(skillName: String): SkillZipExport = withContext(Dispatchers.IO) {
        val storage = localSkillStorage ?: throw IllegalStateException("本地 Skill 存储不可用")
        require(storage.exists(skillName)) { "Skill「$skillName」没有可导出的存储目录" }
        SkillZipExport(
            fileName = SkillZipExporter.zipFileName(skillName),
            bytes = SkillZipExporter.build(skillName, storage.readAllFiles(skillName))
        )
    }

    suspend fun createSkill(req: SkillRequest): Skill = withContext(Dispatchers.IO) {
        validateSkillNameValue(req.name)
        ensureUniqueSkillName(req.name)
        require(localSkillStorage?.exists(req.name) != true) { "Skill「${req.name.trim()}」的存储目录已存在" }
        val entity = LocalSkillEntity(
            id = UUID.randomUUID().toString(),
            name = req.name.trim(),
            description = req.description,
            aliasesJson = gson.toJson(req.aliases),
            enabled = req.enabled,
            parametersJson = req.parameters?.let { gson.toJson(it) },
            createdAt = nowIso()
        )
        localSkillStorage?.save(
            name = entity.name,
            skillMd = req.skillMd,
            referenceMd = req.referenceMd
        )
        runCatching { db.skillDao().upsert(entity) }.getOrElse {
            localSkillStorage?.delete(entity.name)
            throw it
        }
        entity.toSkill()
    }

    suspend fun updateSkill(id: String, req: SkillRequest): Skill = withContext(Dispatchers.IO) {
        val existing = db.skillDao().getById(id) ?: throw IllegalStateException("Skill 不存在")
        validateSkillNameValue(req.name)
        ensureUniqueSkillName(req.name, excludingId = id)
        val newName = req.name.trim()
        val oldSkillMd = localSkillStorage?.skillMd(existing.name)
        val oldReference = localSkillStorage?.referenceMd(existing.name)
        val sourceUrl = localSkillStorage?.sourceUrl(existing.name)
        if (existing.name != newName) {
            localSkillStorage?.rename(existing.name, newName)
        }
        localSkillStorage?.save(
            name = newName,
            skillMd = req.skillMd ?: oldSkillMd,
            referenceMd = req.referenceMd ?: oldReference,
            sourceUrl = sourceUrl
        )
        val updated = existing.copy(
            name = newName,
            description = req.description,
            aliasesJson = gson.toJson(req.aliases),
            enabled = req.enabled,
            parametersJson = req.parameters?.let { gson.toJson(it) }
        )
        db.skillDao().upsert(updated)
        updated.toSkill()
    }

    suspend fun deleteSkill(id: String) = withContext(Dispatchers.IO) {
        val existing = db.skillDao().getById(id)
        db.skillDao().deleteById(id)
        existing?.let { localSkillStorage?.delete(it.name) }
    }

    suspend fun toggleSkill(id: String): Skill = withContext(Dispatchers.IO) {
        val existing = db.skillDao().getById(id) ?: throw IllegalStateException("Skill 不存在")
        val newEnabled = !existing.enabled
        db.skillDao().setEnabled(id, newEnabled)
        existing.copy(enabled = newEnabled).toSkill()
    }

    suspend fun installSkillFromUrl(req: SkillInstallRequest): List<Skill> = withContext(Dispatchers.IO) {
        installSkillPackages(
            packages = skillPackageDownloader.download(req.url),
            enabled = req.enabled,
            overwrite = req.overwrite
        )
    }

    /**
     * 从本地选取的 ZIP 文件安装 Skill。
     *
     * 与 URL 安装共用同一套校验、重名检查、覆盖与落库逻辑，只是包来源从网络换成
     * 界面读到的 ZIP 字节；解压限制（25 MB / 500 文件 / 路径穿越）保持一致。
     */
    suspend fun installSkillFromZip(
        zipBytes: ByteArray,
        fileName: String,
        enabled: Boolean,
        overwrite: Boolean
    ): List<Skill> = withContext(Dispatchers.IO) {
        installSkillPackages(
            packages = skillPackageDownloader.parseLocalZip(zipBytes, fileName),
            enabled = enabled,
            overwrite = overwrite
        )
    }

    /** 写入已解析的 Skill 包：重名检查 → 覆盖处理 → 解压落盘 → 落库。 */
    private suspend fun installSkillPackages(
        packages: List<DownloadedSkillPackage>,
        enabled: Boolean,
        overwrite: Boolean
    ): List<Skill> {
        require(packages.isNotEmpty()) { "没有发现可安装的 Skill" }
        val duplicatePackageNames = packages
            .groupBy { skillDirectoryName(it.name).lowercase(Locale.ROOT) }
            .filterValues { it.size > 1 }
            .keys
        require(duplicatePackageNames.isEmpty()) {
            "仓库中包含重名 Skill: ${duplicatePackageNames.joinToString()}"
        }
        packages.forEach { validateSkillNameValue(it.name) }

        val existing = db.skillDao().listAll()
        if (!overwrite) {
            val conflicts = packages.filter { pkg ->
                existing.any { it.name.equals(pkg.name, true) } ||
                    localSkillStorage?.exists(pkg.name) == true
            }
            require(conflicts.isEmpty()) {
                "以下 Skill 已存在：${conflicts.joinToString { it.name }}。如需替换，请开启覆盖同名。"
            }
        }

        return packages.map { pkg ->
            val old = existing.firstOrNull { it.name.equals(pkg.name, true) }
            val entity = LocalSkillEntity(
                id = old?.id ?: UUID.randomUUID().toString(),
                name = pkg.name.trim(),
                description = pkg.description,
                aliasesJson = gson.toJson(pkg.aliases),
                enabled = enabled,
                parametersJson = old?.parametersJson,
                createdAt = old?.createdAt ?: nowIso()
            )
            if (overwrite && old != null && old.name != pkg.name) {
                localSkillStorage?.delete(old.name)
            }
            localSkillStorage
                ?.install(pkg, overwrite = overwrite)
                ?: throw IllegalStateException("本地 Skill 存储不可用")
            db.skillDao().upsert(entity)
            entity.toSkill()
        }
    }

    /**
     * 读取已有 Skill 摘要，供「自动总结 Skill」的审查提示词判断"是更新还是新建"。
     */
    private suspend fun loadAgentSkillBriefs(): List<com.nekobot.app.data.local.ai.AgentSkillBrief> =
        withContext(Dispatchers.IO) {
            db.skillDao().listAll().map { entity ->
                com.nekobot.app.data.local.ai.AgentSkillBrief(
                    name = entity.name,
                    description = entity.description.orEmpty(),
                    enabled = entity.enabled
                )
            }
        }

    /**
     * 落盘一次技能沉淀结果：同名 Skill 走更新（保留启用状态与原有别名/参考文件），
     * 否则新建并默认启用，随后该 Skill 会出现在「扩展功能 → Skills」并注入后续回合。
     *
     * @return true 表示新建，false 表示更新既有 Skill。
     */
    private suspend fun applyAgentSkillDraft(
        draft: com.nekobot.app.data.local.ai.AgentSkillDraft
    ): Boolean = withContext(Dispatchers.IO) {
        val storage = localSkillStorage ?: throw IllegalStateException("本地 Skill 存储不可用")
        validateSkillNameValue(draft.name)
        val existing = db.skillDao().listAll()
            .firstOrNull { it.name.equals(draft.name, ignoreCase = true) }
        if (existing == null) {
            val entity = LocalSkillEntity(
                id = UUID.randomUUID().toString(),
                name = draft.name,
                description = draft.description,
                aliasesJson = gson.toJson(draft.aliases),
                enabled = true,
                parametersJson = null,
                createdAt = nowIso()
            )
            storage.save(entity.name, skillMd = draft.skillMd, referenceMd = draft.referenceMd)
            db.skillDao().upsert(entity)
            true
        } else {
            val existingAliases = runCatching {
                JsonParser.parseString(existing.aliasesJson).asJsonArray.map { it.asString }
            }.getOrDefault(emptyList())
            storage.save(
                name = existing.name,
                skillMd = draft.skillMd,
                // 模型没给参考资料时保留原有 reference.md，避免更新技能时丢资料。
                referenceMd = draft.referenceMd ?: storage.referenceMd(existing.name),
                sourceUrl = storage.sourceUrl(existing.name)
            )
            db.skillDao().upsert(
                existing.copy(
                    description = draft.description ?: existing.description,
                    aliasesJson = gson.toJson((existingAliases + draft.aliases).distinct())
                )
            )
            false
        }
    }

    private fun LocalSkillEntity.toSkill(): Skill = Skill(
        id = id,
        name = name,
        description = description,
        aliases = runCatching { JsonParser.parseString(aliasesJson).asJsonArray.map { it.asString } }.getOrDefault(emptyList()),
        enabled = enabled,
        parameters = parametersJson?.let { runCatching { JsonParser.parseString(it) }.getOrNull() },
        skillMd = localSkillStorage?.skillMd(name),
        referenceMd = localSkillStorage?.referenceMd(name),
        sourceUrl = localSkillStorage?.sourceUrl(name),
        hasStorage = localSkillStorage?.exists(name) == true,
        files = localSkillStorage?.listFiles(name).orEmpty(),
        createdAt = createdAt
    )

    private suspend fun ensureUniqueSkillName(name: String, excludingId: String? = null) {
        val conflict = db.skillDao().listAll().firstOrNull {
            it.id != excludingId && it.name.equals(name.trim(), ignoreCase = true)
        }
        require(conflict == null) { "Skill「${name.trim()}」已存在" }
    }

    private suspend fun buildEnabledSkillsPrompt(): String {
        val skills = db.skillDao().listAll().filter { it.enabled }
        if (skills.isEmpty()) return ""
        return buildString {
            appendLine("## 可用技能 (Skills)")
            appendLine()
            appendLine("当用户任务与某个技能匹配时，先调用 skill_read 读取该技能的 SKILL.md，再严格按其中说明执行。")
            appendLine("用户输入 `/skill <名称> <请求>` 时，视为明确指定该 Skill；先读取对应 SKILL.md，再用其流程处理后续请求。")
            appendLine("可使用 skill_list、skill_view、skill_read 查看技能目录和参考资源。不要直接执行下载 Skill 中的脚本，除非用户明确要求且命令执行已通过授权。")
            appendLine("需要新建或修改技能时，用 db_create_skill / db_update_skill 直接写入 SKILL.md、reference.md 及 files 附加文件。")
            skills.forEach { skill ->
                appendLine()
                appendLine("### ${skill.name}")
                appendLine("- 描述: ${skill.description.orEmpty().ifBlank { "未填写" }}")
                val aliases = runCatching {
                    JsonParser.parseString(skill.aliasesJson).asJsonArray.joinToString { it.asString }
                }.getOrDefault("")
                if (aliases.isNotBlank()) appendLine("- 别名: $aliases")
            }
        }.trim()
    }

    private fun executeLocalSkillTool(toolName: String, args: Map<String, Any>): Map<String, Any> =
        kotlinx.coroutines.runBlocking(Dispatchers.IO) {
            val storage = localSkillStorage
                ?: return@runBlocking mapOf("success" to false, "error" to "本地 Skill 存储不可用")
            val enabled = db.skillDao().listAll().filter { it.enabled }
            fun findSkill(): LocalSkillEntity? {
                val requested = args["skill_name"]?.toString().orEmpty()
                return enabled.firstOrNull {
                    it.name.equals(requested, true) ||
                        runCatching {
                            JsonParser.parseString(it.aliasesJson).asJsonArray.any { alias ->
                                alias.asString.equals(requested, true)
                            }
                        }.getOrDefault(false)
                }
            }

            try {
                when (toolName) {
                    "skill_get_info" -> mapOf(
                        "success" to true,
                        "skills_root" to "应用私有目录/skills",
                        "skills_count" to enabled.size,
                        // 存储不再局限于固定目录：安装/编辑会保留 SKILL.md 同级的全部文件与文件夹。
                        "structure" to listOf("SKILL.md", "reference.md", "LICENSE.txt", "scripts/", "resources/", "任意同级文件与目录"),
                        "note" to "Skill 脚本不会被自动执行；SKILL.md 同级的所有文件与原目录都会被保存和读取"
                    )
                    "skill_list" -> mapOf(
                        "success" to true,
                        "skills" to enabled.map { skill ->
                            mapOf(
                                "name" to skill.name,
                                "description" to skill.description.orEmpty(),
                                "aliases" to runCatching {
                                    JsonParser.parseString(skill.aliasesJson).asJsonArray.map { it.asString }
                                }.getOrDefault(emptyList()),
                                "files_count" to storage.listFiles(skill.name).size
                            )
                        }
                    )
                    "skill_view" -> {
                        val skill = findSkill()
                            ?: return@runBlocking mapOf("success" to false, "error" to "Skill 不存在或未启用")
                        mapOf(
                            "success" to true,
                            "skill_name" to skill.name,
                            "files" to storage.listFiles(skill.name),
                            "source_url" to storage.sourceUrl(skill.name).orEmpty()
                        )
                    }
                    "skill_read" -> {
                        val skill = findSkill()
                            ?: return@runBlocking mapOf("success" to false, "error" to "Skill 不存在或未启用")
                        val path = args["file_path"]?.toString().orEmpty().ifBlank { "SKILL.md" }
                        val content = storage.readText(skill.name, path)
                        val startLine = (args["start_line"] as? Number)?.toInt()
                        val endLine = (args["end_line"] as? Number)?.toInt()
                        val selected = if (startLine != null || endLine != null) {
                            val lines = content.lines()
                            val from = ((startLine ?: 1) - 1).coerceIn(0, lines.size)
                            val to = (endLine ?: lines.size).coerceIn(from, lines.size)
                            lines.subList(from, to).joinToString("\n")
                        } else {
                            content.take(12_000)
                        }
                        mapOf(
                            "success" to true,
                            "skill_name" to skill.name,
                            "file_path" to path,
                            "content" to selected,
                            "total_length" to content.length,
                            "truncated" to (selected.length < content.length)
                        )
                    }
                    else -> mapOf("success" to false, "error" to "未知 Skill 工具: $toolName")
                }
            } catch (e: Exception) {
                mapOf("success" to false, "error" to (e.message ?: "Skill 工具执行失败"))
            }
        }

    // ==================== 扩展功能：Tools ====================

    /**
     * 同步内置工具到数据库（幂等）：补齐缺失的内置工具，并清理已经没有定义的历史残留行。
     *
     * 清理的必要性：`BuiltinTools` 中曾经存在 `save_to_memory` / `read_memory` /
     * `workspace_skill_copy` 这类“有 schema、无执行实现”的死条目，它们会被写进数据库并在
     * Tools 页面显示，但模型看不到、用户也关不掉。旧版 Tools 页面还允许用户自建工具，
     * 同样会留下永远不会被执行的行。这些行现在统一在这里删除，保证界面展示的都是真实生效的工具。
     *
     * 界面只读之后已无任何入口创建自定义工具，因此 `builtin = false` 的行同样是不可执行的
     * 历史残留，一并清理；`BuiltinTools.all` 定义的工具会在下一步重新写入。
     */
    suspend fun ensureBuiltinTools() = withContext(Dispatchers.IO) {
        val known = com.nekobot.app.data.local.db.BuiltinTools.all.associateBy { it.id }
        val existing = db.toolDao().listAll()

        // 1) 清理死条目：已废弃的内置定义，以及界面只读后不再可达的用户自建工具
        existing.filter { it.id !in known.keys }.forEach { db.toolDao().deleteById(it.id) }

        // 2) 补齐缺失的内置工具
        val existingIds = existing.map { it.id }.toSet()
        for (spec in known.values.filter { it.id !in existingIds }) {
            db.toolDao().upsert(
                com.nekobot.app.data.local.db.LocalToolEntity(
                    id = spec.id,
                    name = spec.name,
                    description = spec.description,
                    enabled = spec.enabled,
                    parametersJson = spec.parametersJson,
                    implementationJson = spec.implementationJson,
                    builtin = true,
                    createdAt = nowIso()
                )
            )
        }
    }

    suspend fun listTools(): List<Tool> = withContext(Dispatchers.IO) {
        ensureBuiltinTools()
        // 内置工具按预设顺序置顶，用户自定义工具按创建时间倒序
        val builtinOrder = com.nekobot.app.data.local.db.BuiltinTools.all.mapIndexed { i, s -> s.id to i }.toMap()
        val dbTools = db.toolDao().listAll()
            .sortedWith(compareBy({ builtinOrder[it.id] ?: Int.MAX_VALUE }, { it.createdAt }))
            .map { it.toTool() }
        // 代码定义但不落库的会话工具（Skill / 数据库 / 子代理 / MCP）补成虚拟条目：
        // 与 SessionToolCatalog 目录保持同一口径，新增工具进入定义构建函数后自动在本页出现。
        dbTools + virtualSessionToolRows(dbTools.mapNotNull { it.id }.toSet())
    }

    /** 把 function-calling 定义转换为 Tools 页展示用的虚拟 Tool 条目。 */
    private fun definitionToVirtualTool(
        definition: Map<String, Any>,
        existingIds: Set<String>,
        enabled: Boolean,
        builtin: Boolean,
        displayName: String? = null
    ): Tool? {
        val function = definition["function"] as? Map<String, Any> ?: return null
        val id = function["name"]?.toString() ?: return null
        if (id in existingIds) return null
        return Tool(
            id = id,
            // MCP 工具 id 带 mcp__<server>__<name> 前缀，留空让 UI 用去前缀的兜底名展示
            name = displayName ?: id,
            description = function["description"]?.toString(),
            enabled = enabled,
            parameters = function["parameters"]?.let { gson.toJsonTree(it) },
            builtin = builtin
        )
    }

    private fun virtualSessionToolRows(existingIds: Set<String>): List<Tool> {
        val subagentEnabled = ServiceContainer.prefs.subagentEnabled
        return buildSubagentToolDefinitions()
            .mapNotNull { definitionToVirtualTool(it, existingIds, subagentEnabled, builtin = true) } +
            buildLocalSkillToolDefinitions()
                .mapNotNull { definitionToVirtualTool(it, existingIds, enabled = true, builtin = true) } +
            buildLocalDbToolDefinitions()
                .mapNotNull { definitionToVirtualTool(it, existingIds, enabled = true, builtin = true) } +
            // MCP 工具取运行时缓存（不触发连接），未连接时为空列表
            cachedMcpAgentTools.mapNotNull {
                definitionToVirtualTool(it, existingIds, enabled = true, builtin = false, displayName = "")
            }
    }

    suspend fun createTool(req: ToolRequest): Tool = withContext(Dispatchers.IO) {
        val entity = LocalToolEntity(
            id = UUID.randomUUID().toString(),
            name = req.name,
            description = req.description,
            enabled = req.enabled,
            parametersJson = req.parameters?.let { gson.toJson(it) },
            implementationJson = req.implementation?.let { gson.toJson(it) },
            builtin = false,
            createdAt = nowIso()
        )
        db.toolDao().upsert(entity)
        entity.toTool()
    }

    suspend fun updateTool(id: String, req: ToolRequest): Tool = withContext(Dispatchers.IO) {
        val existing = db.toolDao().getById(id) ?: throw IllegalStateException("Tool 不存在")
        val updated = existing.copy(
            name = req.name,
            description = req.description,
            enabled = req.enabled,
            parametersJson = req.parameters?.let { gson.toJson(it) },
            implementationJson = req.implementation?.let { gson.toJson(it) }
        )
        db.toolDao().upsert(updated)
        updated.toTool()
    }

    suspend fun deleteTool(id: String) = withContext(Dispatchers.IO) {
        val existing = db.toolDao().getById(id)
        // 内置工具不允许删除
        if (existing?.builtin == true) {
            throw IllegalStateException("内置工具不可删除")
        }
        db.toolDao().deleteById(id)
    }

    suspend fun toggleTool(id: String): Tool = withContext(Dispatchers.IO) {
        val existing = db.toolDao().getById(id) ?: throw IllegalStateException("Tool 不存在")
        if (existing.builtin) throw IllegalStateException("内置工具不可切换")
        val newEnabled = !existing.enabled
        db.toolDao().setEnabled(id, newEnabled)
        existing.copy(enabled = newEnabled).toTool()
    }

    private fun LocalToolEntity.toTool(): Tool = Tool(
        id = id,
        name = name,
        description = description,
        enabled = enabled,
        parameters = parametersJson?.let { runCatching { JsonParser.parseString(it) }.getOrNull() },
        implementation = implementationJson?.let { runCatching { JsonParser.parseString(it) }.getOrNull() },
        builtin = builtin,
        createdAt = createdAt
    )

    // ==================== 扩展功能：MCP 服务 ====================

    suspend fun listMcpServers(): List<McpServer> = withContext(Dispatchers.IO) {
        autoConnectMcpServers()
        db.mcpServerDao().listAll().map { server ->
            val connected = localMcpRuntime.isConnected(server.id)
            server.toMcpServer(
                connectedOverride = connected,
                toolCountOverride = if (connected) localMcpRuntime.toolCount(server.id) else 0
            )
        }
    }

    suspend fun createMcpServer(req: McpServerRequest): McpServer = withContext(Dispatchers.IO) {
        validateMcpRequest(req)
        val entity = LocalMcpServerEntity(
            id = UUID.randomUUID().toString(),
            name = req.name.trim(),
            transport = req.transport,
            description = req.description,
            enabled = req.enabled,
            autoConnect = req.autoConnect,
            url = normalizeMcpUrl(req.url),
            headersJson = req.headers?.let { gson.toJson(it) },
            command = req.command?.trim(),
            argsJson = gson.toJson(req.args),
            envJson = req.env?.let { gson.toJson(it) },
            builtin = false,
            createdAt = nowIso()
        )
        db.mcpServerDao().upsert(entity)
        entity.toMcpServer()
    }

    suspend fun updateMcpServer(id: String, req: McpServerRequest): McpServer = withContext(Dispatchers.IO) {
        val existing = db.mcpServerDao().getById(id) ?: throw IllegalStateException("MCP 服务不存在")
        validateMcpRequest(req)
        localMcpRuntime.disconnect(id)
        val updated = existing.copy(
            name = req.name.trim(),
            transport = req.transport,
            description = req.description,
            enabled = req.enabled,
            autoConnect = req.autoConnect,
            connected = false,
            toolCount = 0,
            url = normalizeMcpUrl(req.url),
            headersJson = req.headers?.let { gson.toJson(it) },
            command = req.command?.trim(),
            argsJson = gson.toJson(req.args),
            envJson = req.env?.let { gson.toJson(it) },
            lastConnectedAt = null
        )
        db.mcpServerDao().upsert(updated)
        updated.toMcpServer()
    }

    suspend fun deleteMcpServer(id: String) = withContext(Dispatchers.IO) {
        val existing = db.mcpServerDao().getById(id)
            ?: throw IllegalStateException("MCP 服务不存在")
        if (existing.builtin) throw IllegalStateException("内置 MCP 服务不可删除")
        localMcpRuntime.disconnect(id)
        db.mcpServerDao().deleteById(id)
    }

    suspend fun connectMcpServer(id: String): JsonElement = withContext(Dispatchers.IO) {
        val server = db.mcpServerDao().getById(id)
            ?: throw IllegalStateException("MCP 服务不存在")
        val tools = try {
            localMcpRuntime.connect(server)
        } catch (error: Throwable) {
            db.mcpServerDao().setRuntimeState(id, false, 0, null)
            throw IllegalStateException("${server.name}: ${error.message ?: "MCP 连接失败"}", error)
        }
        db.mcpServerDao().setRuntimeState(id, true, tools.size, nowIso())
        JsonObject().apply {
            addProperty("success", true)
            addProperty("connected", true)
            addProperty("tool_count", tools.size)
        }
    }

    suspend fun disconnectMcpServer(id: String): JsonElement = withContext(Dispatchers.IO) {
        db.mcpServerDao().getById(id) ?: throw IllegalStateException("MCP 服务不存在")
        localMcpRuntime.disconnect(id)
        db.mcpServerDao().setRuntimeState(id, false, 0, null)
        JsonObject().apply {
            addProperty("success", true)
            addProperty("connected", false)
        }
    }

    suspend fun mcpServerTools(id: String): JsonElement = withContext(Dispatchers.IO) {
        db.mcpServerDao().getById(id) ?: throw IllegalStateException("MCP 服务不存在")
        val tools = localMcpRuntime.getServerTools(id)
        JsonObject().apply {
            add("tools", JsonArray().also { array ->
                tools.forEach { array.add(it.toJson()) }
            })
            addProperty("count", tools.size)
        }
    }

    suspend fun testMcpServer(id: String): JsonElement = withContext(Dispatchers.IO) {
        val server = db.mcpServerDao().getById(id)
            ?: throw IllegalStateException("MCP 服务不存在")
        val tools = try {
            localMcpRuntime.test(server)
        } catch (error: Throwable) {
            throw IllegalStateException("${server.name}: ${error.message ?: "MCP 测试失败"}", error)
        }
        JsonObject().apply {
            addProperty("success", true)
            addProperty("tool_count", tools.size)
            add("tools", JsonArray().also { array ->
                tools.forEach { array.add(it.name) }
            })
        }
    }

    /**
     * 自动连接与原仓库启动行为一致；Android 在首次读取 MCP 或首次 Agent 对话时延迟执行，
     * 避免仓库构造阶段阻塞应用启动。
     */
    private suspend fun autoConnectMcpServers() {
        db.mcpServerDao().listAll()
            .filter { it.enabled && it.autoConnect && !localMcpRuntime.isConnected(it.id) }
            .forEach { server ->
                runCatching {
                    val tools = localMcpRuntime.connect(server)
                    db.mcpServerDao().setRuntimeState(server.id, true, tools.size, nowIso())
                }.onFailure { error ->
                    db.mcpServerDao().setRuntimeState(server.id, false, 0, null)
                    LocalLogger.w(TAG, R.string.log_repo_mcp_autoconnect_failed, server.name, throwable = error)
                }
            }
    }

    /**
     * 本地 Agent 的内置工具之外，注入已经连接的 MCP 工具。
     *
     * 自动连接可能包含最长 90 秒的阻塞式 HTTP 初始化，不能放在聊天首条进度事件之前同步等待；
     * 否则界面只剩三个点。未连接的服务在后台连接，成功后从下一轮开始加入工具列表。
     */
    /**
     * 把 MCP 工具注册进会话工具集目录。
     *
     * MCP 工具是运行期才枚举出来的，注册后用户才能在“Agent 工具集”面板里按大类或单个关闭；
     * 未注册时它们仍受 MCP 大类管辖（见 SessionToolCatalog.categoryIdOf 的前缀兜底）。
     */
    private fun registerMcpToolsForToolset(definitions: List<Map<String, Any>>) {
        val ids = definitions.mapNotNull { com.nekobot.app.data.local.ai.toolNameOf(it) }
        com.nekobot.app.data.local.ai.SessionToolCatalog.registerDynamicTools(
            com.nekobot.app.data.local.ai.SessionToolCatalog.MCP_CATEGORY_ID,
            ids
        )
    }

    private suspend fun prepareMcpAgentTools(): List<Map<String, Any>> {
        if (mcpAutoConnectRunning.get()) return cachedMcpAgentTools

        val servers = db.mcpServerDao().listAll()
        val connectedIds = servers
            .asSequence()
            .filter { localMcpRuntime.isConnected(it.id) }
            .map { it.id }
            .toSet()
        val currentTools = localMcpRuntime.getOpenAiToolDefinitions(connectedIds)
        cachedMcpAgentTools = currentTools
        registerMcpToolsForToolset(currentTools)

        val needsAutoConnect = servers.any {
            it.enabled && it.autoConnect && it.id !in connectedIds
        }
        if (needsAutoConnect && mcpAutoConnectRunning.compareAndSet(false, true)) {
            ServiceContainer.applicationScope.launch(Dispatchers.IO) {
                try {
                    runCatching {
                        autoConnectMcpServers()
                        val latestConnectedIds = db.mcpServerDao().listAll()
                            .asSequence()
                            .filter { localMcpRuntime.isConnected(it.id) }
                            .map { it.id }
                            .toSet()
                        cachedMcpAgentTools =
                            localMcpRuntime.getOpenAiToolDefinitions(latestConnectedIds)
                        registerMcpToolsForToolset(cachedMcpAgentTools)
                    }.onFailure { error ->
                        LocalLogger.w(TAG, R.string.log_repo_mcp_bg_connect_failed, throwable = error)
                    }
                } finally {
                    mcpAutoConnectRunning.set(false)
                }
            }
        }
        return currentTools
    }

    private fun validateMcpRequest(req: McpServerRequest) {
        require(req.name.isNotBlank()) { "MCP 服务名称不能为空" }
        when (req.transport.lowercase()) {
            "stdio" -> require(!req.command.isNullOrBlank()) { "stdio 模式需要 command 参数" }
            "streamable-http", "http" -> {
                normalizeMcpUrl(req.url) // 校验 scheme 并去尾部斜杠
                req.headers?.let { headers ->
                    require(headers.isJsonObject) { "HTTP 请求头必须是键值对象" }
                    headers.asJsonObject.entrySet().forEach { (name, value) ->
                        require(name.isNotBlank()) { "HTTP 请求头名称不能为空" }
                        require(value.isJsonPrimitive) { "HTTP 请求头 $name 的值必须是文本" }
                    }
                }
            }
            else -> throw IllegalArgumentException("不支持的 MCP transport: ${req.transport}")
        }
    }

    /**
     * 规范化 MCP HTTP 端点 URL：去除首尾空白、校验 scheme、去除尾部斜杠（保留查询串）。
     * 部分 Streamable HTTP 服务端按路径精确匹配（如 mcp.exa.ai 的 mcp-handler 只认 /mcp 与 /），
     * 尾部多一个斜杠会返回 404 Not Found。
     */
    private fun normalizeMcpUrl(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        val lower = trimmed.lowercase()
        require(lower.startsWith("https://") || lower.startsWith("http://")) {
            "HTTP 模式 url 必须以 http:// 或 https:// 开头"
        }
        val qIndex = trimmed.indexOf('?')
        val base = if (qIndex >= 0) trimmed.substring(0, qIndex) else trimmed
        val normalizedBase = base.trimEnd('/')
        return if (qIndex >= 0) normalizedBase + trimmed.substring(qIndex) else normalizedBase
    }

    private fun LocalMcpServerEntity.toMcpServer(
        connectedOverride: Boolean? = null,
        toolCountOverride: Int? = null
    ): McpServer = McpServer(
        id = id,
        name = name,
        transport = transport,
        description = description,
        enabled = enabled,
        autoConnect = autoConnect,
        connected = connectedOverride ?: connected,
        toolCount = toolCountOverride ?: toolCount,
        url = url,
        headers = headersJson?.let { runCatching { JsonParser.parseString(it) }.getOrNull() },
        command = command,
        args = runCatching { JsonParser.parseString(argsJson ?: "[]").asJsonArray.map { it.asString } }.getOrDefault(emptyList()),
        env = envJson?.let { runCatching { JsonParser.parseString(it) }.getOrNull() },
        createdAt = createdAt,
        lastConnectedAt = lastConnectedAt,
        builtin = builtin
    )

    // ==================== 扩展功能：API Keys ====================

    suspend fun listApiKeys(): List<ApiKey> = withContext(Dispatchers.IO) {
        db.apiKeyDao().listAll().map { it.toApiKey(maskKey = true) }
    }

    suspend fun getApiKey(id: String): ApiKey? = withContext(Dispatchers.IO) {
        db.apiKeyDao().getById(id)?.toApiKey(maskKey = false)
    }

    suspend fun createApiKey(req: ApiKeyRequest): ApiKey = withContext(Dispatchers.IO) {
        val now = nowIso()
        val entity = LocalApiKeyEntity(
            id = UUID.randomUUID().toString(),
            name = req.name,
            key = req.key,
            createdAt = now,
            updatedAt = now
        )
        db.apiKeyDao().upsert(entity)
        entity.toApiKey(maskKey = false)
    }

    suspend fun updateApiKey(id: String, req: ApiKeyRequest): ApiKey = withContext(Dispatchers.IO) {
        val existing = db.apiKeyDao().getById(id) ?: throw IllegalStateException("API Key 不存在")
        val updated = existing.copy(name = req.name, key = req.key, updatedAt = nowIso())
        db.apiKeyDao().upsert(updated)
        updated.toApiKey(maskKey = false)
    }

    suspend fun deleteApiKey(id: String) = withContext(Dispatchers.IO) {
        db.apiKeyDao().deleteById(id)
    }

    private fun LocalApiKeyEntity.toApiKey(maskKey: Boolean): ApiKey = ApiKey(
        id = id,
        name = name,
        key = if (maskKey) maskKeyValue(key) else key,
        createdAt = createdAt,
        updatedAt = updatedAt
    )

    private fun maskKeyValue(key: String): String =
        if (key.length <= 8) "****" else key.take(4) + "****" + key.takeLast(4)

    // ==================== AI 模型余额查询 ====================

    private val aiBalanceQuery = AiBalanceQuery()
    private val aiBalanceStore by lazy { AiBalanceStore.create(appContext, db.dbName) }

    /**
     * 查询模型账户余额并持久化。
     *
     * 成功与失败都会写一条记录，便于回看历史与排错；网络异常不向上抛出。
     * 明文密钥只用于本次请求，落盘的只有脱敏后的 keyHint。
     */
    suspend fun queryAiBalance(
        apiKey: String,
        baseUrl: String = "",
        providerHint: String = AiBalanceProviders.AUTO,
        proxyUrl: String = "",
        source: String = AiBalanceSource.MANUAL,
        label: String = ""
    ): AiBalanceRecord = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        val provider = AiBalanceProviders.resolve(key, baseUrl, providerHint)
        val keyHint = maskKeyValue(key)
        val createdAt = nowIso()
        val record = try {
            if (key.isEmpty()) throw IllegalArgumentException("请输入 API Key")
            val snapshot = aiBalanceQuery.query(key, baseUrl, providerHint, proxyUrl)
            AiBalanceRecord(
                id = UUID.randomUUID().toString(),
                provider = snapshot.provider,
                source = source,
                label = label.trim().ifBlank { keyHint },
                baseUrl = baseUrl.trim(),
                keyHint = keyHint,
                currency = snapshot.currency,
                total = snapshot.total,
                remaining = snapshot.remaining,
                used = snapshot.used,
                granted = snapshot.granted,
                available = snapshot.available,
                endpoint = snapshot.endpoint,
                status = "success",
                rawJson = snapshot.raw.take(6000),
                createdAt = createdAt
            )
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val message = (error.message ?: "查询失败").let {
                if (key.isNotBlank()) it.replace(key, "•••") else it
            }
            AiBalanceRecord(
                id = UUID.randomUUID().toString(),
                provider = provider,
                source = source,
                label = label.trim().ifBlank { keyHint },
                baseUrl = baseUrl.trim(),
                keyHint = keyHint,
                currency = "",
                available = false,
                status = "error",
                error = message.take(300),
                createdAt = createdAt
            )
        }
        aiBalanceStore.append(record)
        record
    }

    suspend fun listAiBalanceRecords(limit: Int = 100): List<AiBalanceRecord> =
        withContext(Dispatchers.IO) {
            aiBalanceStore.list().take(limit)
        }

    suspend fun deleteAiBalanceRecord(id: String) = withContext(Dispatchers.IO) {
        aiBalanceStore.delete(id)
        Unit
    }

    suspend fun clearAiBalanceRecords() = withContext(Dispatchers.IO) {
        aiBalanceStore.clear()
    }

    // ==================== 扩展功能：AI 配置中心（基于激活模型生成 AiConfig）====================

    /**
     * 本地模式无独立 AiConfig 表，配置由激活的 LocalAiModelEntity 推导：
     * - model / temperature / max_tokens / top_p 来自激活模型
     * - system_prompt 留空（由角色卡 + 自定义提示词运行时合成）
     * - purpose 固定为 "chat"
     */
    suspend fun getAiConfig(): JsonElement = withContext(Dispatchers.IO) {
        val active = aiModelDao.getActive()
        JsonObject().apply {
            addProperty("model", active?.model ?: "")
            addProperty("temperature", active?.temperature ?: 0.7)
            addProperty("max_tokens", active?.maxTokens ?: 2048)
            addProperty("max_context_length", active?.maxContextLength ?: 100000)
            addProperty("top_p", active?.topP ?: 1.0)
            addProperty("stop_sequences", active?.stopSequences ?: "")
            addProperty("frequency_penalty", 0.0)
            addProperty("presence_penalty", 0.0)
            addProperty("system_prompt", "")
            addProperty("purpose", "chat")
        }
    }

    /** 本地模式更新 AiConfig 等价于更新激活模型的生成参数。 */
    suspend fun updateAiConfig(config: JsonElement): JsonElement = withContext(Dispatchers.IO) {
        val active = aiModelDao.getActive()
            ?: throw IllegalStateException("未配置激活的 AI 模型")
        val obj = config.takeIf { it.isJsonObject }?.asJsonObject
        val updated = active.copy(
            model = obj?.get("model")?.takeIf { it.isJsonPrimitive }?.asString ?: active.model,
            temperature = obj?.get("temperature")?.takeIf { it.isJsonPrimitive }?.asFloat ?: active.temperature,
            maxTokens = obj?.get("max_tokens")?.takeIf { it.isJsonPrimitive }?.asInt ?: active.maxTokens,
            maxContextLength = obj?.get("max_context_length")?.takeIf { it.isJsonPrimitive }?.asInt
                ?: active.maxContextLength,
            topP = obj?.get("top_p")?.takeIf { it.isJsonPrimitive }?.asFloat ?: active.topP,
            stopSequences = obj?.get("stop_sequences")?.takeIf { it.isJsonPrimitive }?.asString
                ?.takeIf { it.isNotBlank() }
                ?: active.stopSequences
        )
        aiModelDao.upsert(updated)
        JsonObject().apply {
            addProperty("success", true)
            addProperty("message", "已同步到当前激活的本地 AI 模型")
        }
    }

    /** 测试 AI 配置：用激活模型发送一条 "你好"。 */
    suspend fun testAiConfig(): JsonElement = withContext(Dispatchers.IO) {
        val active = aiModelDao.getActive()
            ?: return@withContext JsonObject().apply {
                addProperty("success", false)
                addProperty("message", "未配置激活的 AI 模型")
            }
        val result = aiClient.testModel(active)
        JsonObject().apply {
            addProperty("success", result.error == null)
            addProperty("message", result.error ?: result.content)
        }
    }

    /** 用途列表（与远程保持一致）。 */
    fun allPurposes(): JsonElement = JsonParser.parseString(
        """["chat","live","vision","video","tts","stt","embedding","image_generation"]"""
    )

    // ==================== 扩展功能：故障转移队列 ====================

    /**
     * 取该 purpose 下所有启用模型按 (priority, createdAt) 升序组成队列，
     * 并附带从 [failoverHealthStore] 读取的真实健康状态（连续失败次数、冷却剩余时间等）。
     */
    suspend fun getFailoverQueue(purpose: String): JsonElement = withContext(Dispatchers.IO) {
        val models = queueFor(purpose)
        val now = System.currentTimeMillis()
        val arr = JsonArray()
        models.forEach { m ->
            val h = failoverHealthStore.get(m.id)
            val cooldownRemaining = if (h != null && h.cooldownUntilMs > now) {
                (h.cooldownUntilMs - now) / 1000.0
            } else 0.0
            val available = cooldownRemaining <= 0.0
            val usage = runCatching { failoverUsageReader.getUsage(m.id) }
                .getOrDefault(com.nekobot.app.data.local.ai.FailoverUsage())
            JsonObject().also { o ->
                o.addProperty("model_id", m.id)
                o.addProperty("id", m.id)
                o.addProperty("name", m.name)
                o.addProperty("model", m.model)
                o.addProperty("provider", m.provider ?: m.protocol)
                o.addProperty("priority", m.priority)
                o.addProperty("active", m.active)
                o.addProperty("purpose", m.purpose)
                o.addProperty("enabled", m.enabled)
                o.addProperty("token_limit_daily", m.tokenLimitDaily)
                o.addProperty("token_limit_weekly", m.tokenLimitWeekly)
                o.addProperty("failover_timeout", m.failoverTimeout)
                o.addProperty("input_price", m.inputPrice)
                o.addProperty("output_price", m.outputPrice)
                o.add("health", JsonObject().also { ho ->
                    ho.addProperty("available", available)
                    ho.addProperty("daily_failures", h?.dailyFailures?.takeIf { h.dailyFailuresDate == todayDateString() } ?: 0)
                    ho.addProperty("consecutive_failures", h?.consecutiveFailures ?: 0)
                    ho.addProperty("last_failure_code", h?.lastFailureCode ?: 0)
                    ho.addProperty("cooldown_remaining", cooldownRemaining)
                    ho.addProperty("cooldown_until_ms", h?.cooldownUntilMs ?: 0)
                    ho.addProperty("last_failure_at_ms", h?.lastFailureAtMs ?: 0)
                })
                o.add("usage", JsonObject().also { uo ->
                    uo.addProperty("daily_tokens", usage.dailyTokens)
                    uo.addProperty("weekly_tokens", usage.weeklyTokens)
                    uo.addProperty("daily_limit", m.tokenLimitDaily)
                    uo.addProperty("weekly_limit", m.tokenLimitWeekly)
                })
            }.also { arr.add(it) }
        }
        JsonObject().apply {
            addProperty("purpose", purpose)
            add("queue", arr)
        }
    }

    /** 当日字符串（yyyy-MM-dd），用于判断 daily_failures 是否属于今天 */
    private fun todayDateString(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    /**
     * 重置模型健康状态：清除冷却记录与失败计数。
     * @param modelId 待重置的模型 ID；为 null 时清空所有模型的健康状态
     */
    suspend fun resetFailover(modelId: String?): JsonElement = withContext(Dispatchers.IO) {
        if (modelId.isNullOrBlank()) {
            failoverHealthStore.clear()
        } else {
            failoverHealthStore.delete(modelId)
        }
        JsonObject().apply {
            addProperty("success", true)
            addProperty("message", if (modelId.isNullOrBlank()) "已重置所有模型健康状态" else "已重置模型健康状态")
            modelId?.let { addProperty("model_id", it) }
        }
    }

    /**
     * 取单个模型的故障转移详情：基础信息 + 健康状态（来自 [failoverHealthStore]）+
     * token 用量（来自 [failoverUsageReader]）+ 策略与价格（来自 [LocalAiModelEntity]）。
     *
     * 供 [com.nekobot.app.data.repository.UnifiedRepository] 在本地模式下返回类型化详情。
     */
    suspend fun getFailoverDetail(modelId: String): com.nekobot.app.data.model.FailoverModelDetail? =
        withContext(Dispatchers.IO) {
            val model = aiModelDao.getById(modelId) ?: return@withContext null
            val now = System.currentTimeMillis()
            val health = failoverHealthStore.get(modelId)
            val cooldownRemaining = if (health != null && health.cooldownUntilMs > now) {
                (health.cooldownUntilMs - now) / 1000.0
            } else 0.0
            val usage = runCatching { failoverUsageReader.getUsage(modelId) }
                .getOrDefault(com.nekobot.app.data.local.ai.FailoverUsage())
            val today = todayDateString()
            com.nekobot.app.data.model.FailoverModelDetail(
                modelId = model.id,
                name = model.name,
                model = model.model,
                provider = model.provider ?: model.protocol,
                priority = model.priority,
                active = model.active,
                purpose = model.purpose,
                enabled = model.enabled,
                health = com.nekobot.app.data.model.FailoverHealth(
                    available = cooldownRemaining <= 0.0,
                    dailyFailures = health?.dailyFailures?.takeIf { health.dailyFailuresDate == today } ?: 0,
                    consecutiveFailures = health?.consecutiveFailures ?: 0,
                    lastFailureCode = health?.lastFailureCode ?: 0,
                    cooldownRemaining = cooldownRemaining,
                    cooldownUntilMs = health?.cooldownUntilMs ?: 0,
                    lastFailureAtMs = health?.lastFailureAtMs ?: 0
                ),
                usage = com.nekobot.app.data.model.FailoverTokenUsage(
                    dailyTokens = usage.dailyTokens,
                    weeklyTokens = usage.weeklyTokens,
                    dailyLimit = model.tokenLimitDaily,
                    weeklyLimit = model.tokenLimitWeekly
                ),
                tokenLimitDaily = model.tokenLimitDaily,
                tokenLimitWeekly = model.tokenLimitWeekly,
                failoverTimeout = model.failoverTimeout,
                inputPrice = model.inputPrice,
                outputPrice = model.outputPrice,
                maxTokens = model.maxTokens,
                temperature = model.temperature?.toDouble(),
                topP = model.topP?.toDouble()
            )
        }

    /**
     * 更新模型故障转移策略：token 限额 + 超时秒数。
     * 三个数值字段必须非负（由调用方 [com.nekobot.app.data.repository.UnifiedRepository] 校验）。
     */
    suspend fun updateFailoverPolicy(
        modelId: String,
        tokenLimitDaily: Long,
        tokenLimitWeekly: Long,
        failoverTimeout: Int
    ): JsonElement = withContext(Dispatchers.IO) {
        val model = aiModelDao.getById(modelId) ?: return@withContext JsonObject().apply {
            addProperty("success", false)
            addProperty("message", "模型不存在: $modelId")
        }
        aiModelDao.upsert(
            model.copy(
                tokenLimitDaily = tokenLimitDaily,
                tokenLimitWeekly = tokenLimitWeekly,
                failoverTimeout = failoverTimeout
            )
        )
        JsonObject().apply {
            addProperty("success", true)
            addProperty("model_id", modelId)
            addProperty("token_limit_daily", tokenLimitDaily)
            addProperty("token_limit_weekly", tokenLimitWeekly)
            addProperty("failover_timeout", failoverTimeout)
        }
    }

    /**
     * 重排故障转移队列：按传入的 id 顺序重写 priority。
     * - 使用 [db.withTransaction] 保证原子性
     * - 校验每个 id 都属于 [purpose]，否则拒绝整次重排
     * - 重排后将 priority=0（P0）的模型设为该 purpose 的当前激活模型
     *
     * @param body JSON: {"purpose":"chat","model_ids":["id1","id2",...]}
     */
    suspend fun reorderFailover(body: JsonElement): JsonElement = withContext(Dispatchers.IO) {
        val obj = body.takeIf { it.isJsonObject }?.asJsonObject
        val purpose = obj?.get("purpose")?.asString ?: "chat"
        val ids: List<String> = obj?.get("model_ids")?.takeIf { it.isJsonArray }?.asJsonArray?.map { it.asString } ?: emptyList()

        if (ids.isEmpty()) {
            return@withContext JsonObject().apply {
                addProperty("success", false)
                addProperty("message", "model_ids 不能为空")
            }
        }

        // 校验：所有 id 必须属于该 purpose 的当前启用模型
        val validIds = queueFor(purpose).map { it.id }.toSet()
        val invalid = ids.filter { it !in validIds }
        if (invalid.isNotEmpty()) {
            return@withContext JsonObject().apply {
                addProperty("success", false)
                addProperty("message", "以下模型不属于 purpose=$purpose 的启用队列: ${invalid.joinToString(",")}")
                add("invalid_ids", gson.toJsonTree(invalid))
            }
        }

        // 事务内重写 priority
        db.withTransaction {
            for ((index, id) in ids.withIndex()) {
                val m = aiModelDao.getById(id) ?: continue
                aiModelDao.upsert(m.copy(priority = index))
            }
            // P0 自动设为当前激活模型
            ids.firstOrNull()?.let { p0Id ->
                aiModelDao.setActiveForPurpose(p0Id, purpose)
            }
        }

        JsonObject().apply {
            addProperty("success", true)
            addProperty("purpose", purpose)
            addProperty("reordered_count", ids.size)
            addProperty("active_model_id", ids.firstOrNull() ?: "")
        }
    }

    // ==================== 扩展功能：绑定角色变更 ====================

    /** 本地模式绑定角色：更新 local_sessions.character_id 及关联角色信息。 */
    suspend fun bindCharacter(sessionId: String, req: BindCharacterRequest): JsonElement = withContext(Dispatchers.IO) {
        val session = sessionDao.getById(sessionId)
            ?: return@withContext JsonObject().apply {
                addProperty("success", false)
                addProperty("message", "会话不存在")
            }
        val character = req.characterId?.let { characterDao.getById(it) }
        val updated = session.copy(
            characterId = req.characterId,
            characterName = character?.name ?: req.characterId,
            characterAvatar = character?.avatar ?: session.characterAvatar,
            portrait = character?.portrait ?: session.portrait,
            senderName = req.senderName.ifBlank { session.senderName ?: "我" },
            senderAvatar = req.senderAvatar ?: session.senderAvatar,
            scenario = req.scenario ?: character?.scenario ?: session.scenario,
            systemPrompt = req.systemPrompt ?: character?.systemPrompt ?: session.systemPrompt,
            firstMessage = character?.firstMessage ?: session.firstMessage,
            updatedAt = nowIso()
        )
        sessionDao.update(updated)
        JsonObject().apply {
            addProperty("success", true)
            addProperty("session_id", sessionId)
            addProperty("character_id", req.characterId ?: "")
        }
    }

    // ==================== 扩展功能：消息收藏 ====================

    suspend fun listMessageFavorites(sessionId: String): JsonElement = withContext(Dispatchers.IO) {
        val favs = db.messageFavoriteDao().listBySession(sessionId)
        val arr = JsonArray()
        favs.forEach { f ->
            val msgIds = runCatching { JsonParser.parseString(f.messageIdsJson).asJsonArray.map { it.asString } }
                .getOrDefault(emptyList())
            val msgs = msgIds.mapNotNull { id -> messageDao.listBySession(sessionId).find { it.id == id } }
            JsonObject().also { o ->
                o.addProperty("id", f.id)
                o.addProperty("title", f.title)
                o.addProperty("collection_id", f.id)
                o.addProperty("created_at", f.createdAt)
                o.add("message_ids", gson.toJsonTree(msgIds))
                val msgsArr = JsonArray()
                msgs.forEach { m ->
                    JsonObject().also { mo ->
                        mo.addProperty("id", m.id)
                        mo.addProperty("role", m.role)
                        mo.addProperty("content", m.content)
                        mo.addProperty("timestamp", m.timestamp)
                    }.also { msgsArr.add(it) }
                }
                o.add("messages", msgsArr)
            }.also { arr.add(it) }
        }
        JsonObject().apply { add("collections", arr) }
    }

    /**
     * 删除指定收藏夹。与 updateMessageFavorites 的"空 messageIds 删除"语义解耦，
     * 避免远程后端 PUT 端点不支持空 message_ids 的问题。
     */
    suspend fun deleteMessageFavorite(collectionId: String): JsonElement = withContext(Dispatchers.IO) {
        db.messageFavoriteDao().deleteById(collectionId)
        JsonObject().apply {
            addProperty("success", true)
            addProperty("deleted", true)
            addProperty("collection_id", collectionId)
        }
    }

    /**
     * 更新消息收藏：根据 req.collectionId 决定更新已有收藏夹还是新建。
     * 若 messageIds 为空则删除该收藏夹。
     */
    suspend fun updateMessageFavorites(sessionId: String, req: MessageFavoriteRequest): JsonElement = withContext(Dispatchers.IO) {
        val now = nowIso()
        val collectionId = req.collectionId ?: UUID.randomUUID().toString()
        if (req.messageIds.isEmpty()) {
            db.messageFavoriteDao().deleteById(collectionId)
            return@withContext JsonObject().apply {
                addProperty("success", true)
                addProperty("deleted", true)
                addProperty("collection_id", collectionId)
            }
        }
        val entity = LocalMessageFavoriteEntity(
            id = collectionId,
            sessionId = sessionId,
            title = req.title?.ifBlank { "未命名收藏" } ?: "未命名收藏",
            messageIdsJson = gson.toJson(req.messageIds),
            createdAt = now
        )
        db.messageFavoriteDao().upsert(entity)
        JsonObject().apply {
            addProperty("success", true)
            addProperty("collection_id", collectionId)
            addProperty("title", entity.title)
            addProperty("message_count", req.messageIds.size)
        }
    }

    // ==================== 工作区文件（委托给独立文件边界） ====================

    suspend fun listWorkspaceFiles(sessionId: String, path: String?): JsonElement =
        workspaceRepository.listSessionFiles(sessionId, path)

    suspend fun listWorkspaceSearchEntries(sessionIds: List<String>) = workspaceRepository.searchEntries(sessionIds)

    suspend fun uploadWorkspaceFile(sessionId: String, bytes: ByteArray, fileName: String): JsonElement =
        workspaceRepository.uploadSessionFile(sessionId, bytes, fileName)

    suspend fun deleteWorkspaceFile(sessionId: String, filename: String): JsonElement =
        workspaceRepository.deleteSessionFile(sessionId, filename)

    suspend fun downloadWorkspaceFile(sessionId: String, filename: String): java.io.File? =
        workspaceRepository.downloadSessionFile(sessionId, filename)

    suspend fun listSharedFiles(path: String?): JsonElement = workspaceRepository.listSharedFiles(path)

    suspend fun uploadSharedFile(bytes: ByteArray, fileName: String): JsonElement =
        workspaceRepository.uploadSharedFile(bytes, fileName)

    suspend fun deleteSharedFile(filename: String): JsonElement = workspaceRepository.deleteSharedFile(filename)

    suspend fun downloadSharedFile(filename: String): java.io.File? = workspaceRepository.downloadSharedFile(filename)

    suspend fun moveToShared(sessionId: String, filename: String): JsonElement =
        workspaceRepository.moveToShared(sessionId, filename)

    suspend fun moveWorkspaceFile(sessionId: String, filename: String, targetPath: String): JsonElement =
        workspaceRepository.moveSessionFile(sessionId, filename, targetPath)

    suspend fun moveSharedFile(filename: String, targetPath: String): JsonElement =
        workspaceRepository.moveSharedFile(filename, targetPath)

    suspend fun moveSharedToPrivate(filename: String, sessionId: String): JsonElement =
        workspaceRepository.moveSharedToSession(filename, sessionId)

    suspend fun createSharedFolder(folderPath: String): JsonElement =
        workspaceRepository.createSharedFolder(folderPath)

    suspend fun createWorkspaceFolder(sessionId: String, folderPath: String): JsonElement =
        workspaceRepository.createSessionFolder(sessionId, folderPath)

    // ---- 插件专属文件夹：会话工作区（有会话）或共享工作区（无会话） ----

    suspend fun savePluginWorkspaceFile(
        sessionId: String?,
        pluginId: String,
        relativePath: String,
        content: String
    ): JsonElement = workspaceRepository.savePluginFile(sessionId, pluginId, relativePath, content)

    suspend fun listPluginWorkspaceFiles(sessionId: String?, pluginId: String, path: String?): JsonElement =
        workspaceRepository.listPluginFiles(sessionId, pluginId, path)

    suspend fun readPluginWorkspaceFile(
        sessionId: String?,
        pluginId: String,
        relativePath: String,
        maxBytes: Long
    ): JsonElement = workspaceRepository.readPluginFile(sessionId, pluginId, relativePath, maxBytes)

    suspend fun deletePluginWorkspaceFile(
        sessionId: String?,
        pluginId: String,
        relativePath: String
    ): JsonElement = workspaceRepository.deletePluginFile(sessionId, pluginId, relativePath)
}

// ============================================================================
// 顶层类型：故障转移队列的多媒体结果 + 视觉失败标记 + 适配器实现
// ============================================================================

/** 视觉识别失败的非阻塞标记前缀。出现此前缀的描述表示图片解析失败，后续 LLM 不得猜测图片内容。 */
const val VISION_FAILURE_MARKER: String = "[视觉识别失败] "

/** 本地 TTS 合成结果：缓存 URI + MIME + 实际使用的模型信息。 */
/** 插件 AI 调用的结果（走聊天故障转移队列的单次生成）。 */
data class PluginAiCompletion(
    val content: String,
    val modelName: String,
    val inputTokens: Int,
    val outputTokens: Int
)

data class LocalAudioResult(
    val cacheUri: String,
    val mimeType: String,
    val usedModelId: String,
    val usedModelName: String
)

/** 本地图片生成结果：缓存 URI + MIME + 实际使用的模型信息。 */
data class LocalImageResult(
    val cacheUri: String,
    val mimeType: String,
    val usedModelId: String,
    val usedModelName: String
)

/** 本地上下文压缩的执行结果。 */
data class ContextCompressionResult(
    val compressed: Boolean,
    val archiveSessionId: String? = null,
    val errorMessage: String? = null
)

/**
 * 会话上下文的实时快照。
 *
 * [breakdown] 是圆环、+ 面板占比与分析页共用的唯一口径；[totalTokens] 即各构成之和。
 * [hasActiveRun] 表示 Agent 工具循环正在运行（仅影响状态文案），
 * 已中断但仍有落库工具轨迹的轮次同样会被 [breakdown] 计入。
 */
data class AgentLiveContextUsage(
    val breakdown: ContextUsageBreakdown,
    val stage: String?,
    val lastToolName: String?,
    val completedToolCalls: Int,
    val hasActiveRun: Boolean,
    val companionSnapshotMode: Boolean = false,
    val sentAt: Long? = null,
    val reportedInput: Int? = null,
    val maxContext: Int? = null
) {
    /** 计入系统提示词、工具定义与工具轨迹后的总用量。 */
    val totalTokens: Long get() = breakdown.totalTokens.toLong()
}

/**
 * Room DAO 适配器：将 [com.nekobot.app.data.local.db.FailoverHealthDao] 暴露为
 * [com.nekobot.app.data.local.ai.FailoverHealthStore] 供 [FailoverCoordinator] 使用。
 */
private class RoomFailoverHealthStore(
    private val dao: com.nekobot.app.data.local.db.FailoverHealthDao
) : FailoverHealthStore {
    override suspend fun get(modelId: String): LocalFailoverHealthEntity? = dao.get(modelId)
    override suspend fun upsert(entity: LocalFailoverHealthEntity) = dao.upsert(entity)
    override suspend fun listAll(): List<LocalFailoverHealthEntity> = dao.listAll()
    override suspend fun delete(modelId: String) = dao.delete(modelId)
    override suspend fun clear() = dao.clear()
}

/**
 * 从修复后的 token 明细中聚合每个模型的日/周 token 用量，
 * 供 [FailoverCoordinator] 在执行前检查 [LocalAiModelEntity.tokenLimitDaily] /
 * [LocalAiModelEntity.tokenLimitWeekly] 限额。
 *
 * 记录字段约定见 [LocalRepository.appendTokenUsageRecord]：每条记录含 model + total_tokens + date。
 * 由于 records 中存储的是 model 名（如 "gpt-4o"），而协调器传入的是 model.id (UUID)，
 * 需通过 [resolveModelName] 回调把 id 解析为对应的 model 名后再做匹配。
 */
private class ReconciledFailoverUsageReader(
    private val readRecords: suspend () -> List<JsonObject>,
    private val resolveModelName: suspend (String) -> String?
) : FailoverUsageReader {
    override suspend fun getUsage(modelId: String): FailoverUsage {
        // 先把 modelId (UUID) 解析为对应的 model 名，再按名匹配历史 records
        val modelName = resolveModelName(modelId) ?: return FailoverUsage()
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val weekStart = weekStartDateString()
        var daily = 0L
        var weekly = 0L
        for (record in readRecords()) {
            val inherited = runCatching {
                record.get("inherited")?.takeIf { it.isJsonPrimitive }?.asBoolean == true
            }.getOrDefault(false)
            if (inherited) continue
            val model = record.get("model")?.asString ?: continue
            if (model != modelName) continue
            val total = record.get("total_tokens")?.asLong ?: continue
            val date = record.get("date")?.asString ?: continue
            if (date == today) daily += total
            if (date >= weekStart) weekly += total
        }
        return FailoverUsage(dailyTokens = daily, weeklyTokens = weekly)
    }

    /** 返回本周一日期字符串（yyyy-MM-dd），用于聚合周用量 */
    private fun weekStartDateString(): String {
        val cal = java.util.Calendar.getInstance(Locale.US)
        cal.firstDayOfWeek = java.util.Calendar.MONDAY
        cal.set(java.util.Calendar.DAY_OF_WEEK, java.util.Calendar.MONDAY)
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
    }
}
