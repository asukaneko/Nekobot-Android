package com.nekobot.app.data.local.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.nekobot.app.data.local.ai.TaskVerdictStatuses

/**
 * 本地会话。对应远程 [com.nekobot.app.data.model.Session]，仅保留本地模式所需字段。
 *
 * id 由 App 端用 UUID 生成；character_id 关联本地角色卡（可为空，表示无角色）。
 */
@Entity(tableName = "local_sessions")
data class LocalSessionEntity(
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(name = "character_id") val characterId: String? = null,
    @ColumnInfo(name = "system_prompt") val systemPrompt: String? = null,
    @ColumnInfo(name = "first_message") val firstMessage: String? = null,
    val scenario: String? = null,
    @ColumnInfo(name = "sender_name") val senderName: String? = null,
    @ColumnInfo(name = "sender_avatar") val senderAvatar: String? = null,
    @ColumnInfo(name = "character_name") val characterName: String? = null,
    @ColumnInfo(name = "character_avatar") val characterAvatar: String? = null,
    val portrait: String? = null,
    val tags: String? = null,                  // 逗号分隔
    val favorite: Boolean = false,
    val pinned: Boolean = false,
    val archived: Boolean = false,
    @ColumnInfo(name = "created_at") val createdAt: String,
    @ColumnInfo(name = "updated_at") val updatedAt: String,
    @ColumnInfo(name = "last_message") val lastMessage: String? = null,
    @ColumnInfo(name = "message_count") val messageCount: Int = 0,
    @ColumnInfo(name = "plot_mode") val plotMode: Boolean = false,
    @ColumnInfo(name = "plot_realtime_sync") val plotRealTimeSync: Boolean = false,
    /** 剧情选项风格（回复风格）文本 */
    @ColumnInfo(name = "plot_choice_style") val plotChoiceStyle: String? = null,
    /** 剧情大纲文本（用户导入/粘贴，AI 生成选项时围绕此走向推进） */
    @ColumnInfo(name = "plot_outline") val plotOutline: String? = null,
    /** 本会话用户人设/背景提示词（注入到 PromptStack 的 user.persona 项） */
    @ColumnInfo(name = "user_persona") val userPersona: String? = null,
    /** 本会话的角色卡占位符，独立于人设正文。 */
    @ColumnInfo(name = "persona_macros") val personaMacros: String? = null,
    @ColumnInfo(name = "auto_state_interval") val autoStateInterval: Int = 2,
    /** 自动会话命名间隔（累计多少条新消息重新命名一次）；0 表示关闭自动命名。 */
    @ColumnInfo(name = "auto_name_interval", defaultValue = "10") val autoNameInterval: Int = 10,
    /** 禁用的提示词注入项 key 列表，逗号分隔 */
    @ColumnInfo(name = "disabled_prompt_keys") val disabledPromptKeys: String? = null,
    /** 自定义提示词列表，JSON 数组字符串，每项含 order/title/content */
    @ColumnInfo(name = "custom_prompts") val customPrompts: String? = null,
    /** 运行时提示词注入栈调试信息（JSON 字符串），每次对话后更新 */
    @ColumnInfo(name = "prompt_stack_debug") val promptStackDebug: String? = null,
    /** 运行时合成后的完整系统提示词（每次对话后更新，只读展示） */
    @ColumnInfo(name = "composed_system_prompt") val composedSystemPrompt: String? = null,
    /** 是否公开分享 */
    @ColumnInfo(name = "is_public") val isPublic: Boolean = false,
    /** 主动聊天配置 JSON 字符串 {"enabled":bool,"interval_minutes":int} */
    @ColumnInfo(name = "proactive_chat") val proactiveChat: String? = null,
    /** TTS 配置 JSON 字符串 {"enabled":bool,"model_id":str,"voice":str} */
    @ColumnInfo(name = "tts_config") val ttsConfig: String? = null,
    /** 公开分享配置 JSON 字符串 {expires_days,password,include_character,include_user_messages,message_start,message_end} */
    @ColumnInfo(name = "share_config") val shareConfig: String? = null,
    /** 压缩上下文时产生的归档会话 ID（用于"提取归档 N 轮"功能） */
    @ColumnInfo(name = "archive_session_id") val archiveSessionId: String? = null,
    /** 会话模式：character（默认）/ agent / group；用于 agent 模式进度卡片显示等场景 */
    @ColumnInfo(name = "session_mode", defaultValue = "character") val sessionMode: String = "character",
    /** 群聊会话 ID；本地模式与原仓库一样单独保留 gc_* 标识。 */
    @ColumnInfo(name = "group_id") val groupId: String? = null,
    /** 群聊成员角色 ID，JSON 数组。 */
    @ColumnInfo(name = "character_ids") val characterIds: String? = null,
    /** 群聊配置，JSON 对象（speaker_strategy / round_robin_mode 等）。 */
    @ColumnInfo(name = "group_config") val groupConfig: String? = null,
    /** 上一个发言角色 ID，供轮询策略跨轮次续接。 */
    @ColumnInfo(name = "group_active_speaker") val groupActiveSpeaker: String? = null,
    /** 已完成的群聊用户轮次数。 */
    @ColumnInfo(name = "group_turn_count", defaultValue = "0") val groupTurnCount: Int = 0,
    /** Agent 任务列表 JSON（todo_write 工具全量写入；输入框上方可视化面板展示）。 */
    @ColumnInfo(name = "agent_todos") val agentTodos: String? = null,
    /** Agent 会话目标文本（/goal 命令设置；每轮注入提示词，输入框上方展示）。 */
    @ColumnInfo(name = "agent_goal") val agentGoal: String? = null,
    /** Agent 规格任务 JSON（/spec 命令设置；规格驱动开发状态机，输入框上方展示）。 */
    @ColumnInfo(name = "agent_spec") val agentSpec: String? = null,
    /**
     * Agent 会话是否继承绑定角色的完整能力（角色卡/记忆/世界书/关系状态/现实时间连续性/
     * 主动聊天与独处生活模拟/角色头像）。默认关闭，保持既有 Agent 会话行为不变。
     */
    @ColumnInfo(name = "inherit_character", defaultValue = "0") val inheritCharacter: Boolean = false,
    /** 继承角色能力时是否使用角色卡开场白作为首条消息（仅 [inheritCharacter] 开启时生效）。 */
    @ColumnInfo(name = "inherit_character_greeting", defaultValue = "0") val inheritCharacterGreeting: Boolean = false,
    /** Agent 会话长期记忆增强开关，旧会话默认关闭。 */
    @ColumnInfo(name = "long_conversation_enabled", defaultValue = "0") val longConversationEnabled: Boolean = false,
    /** 单窗口融合记忆模式；旧长久陪伴记录不自动升级。创建后不可直接切换。 */
    @ColumnInfo(name = "companion_mode", defaultValue = "0") val companionMode: Boolean = false,
    @ColumnInfo(name = "companion_speaking_prompt") val companionSpeakingPrompt: String? = null,
    @ColumnInfo(name = "companion_thinking_prompt") val companionThinkingPrompt: String? = null,
    @ColumnInfo(name = "companion_thinking_enabled") val companionThinkingEnabled: Boolean? = null,
    /** 压缩后近期原话的截止消息 ID；供上下文构建跳过已完成回合的工具轨迹。 */
    @ColumnInfo(name = "long_conversation_tail_until_id") val longConversationTailUntilId: String? = null,
    /** 发送后等待一段时间再触发回复；仅本地普通角色和继承角色能力的 Agent 会话使用。 */
    @ColumnInfo(name = "delay_reply_enabled", defaultValue = "0") val delayReplyEnabled: Boolean = false,
    /** 延迟回复等待秒数。 */
    @ColumnInfo(name = "delay_reply_delay_seconds", defaultValue = "2") val delayReplyDelaySeconds: Int = 2,
    /** 用户明确重命名后的本会话展示标题；不改变绑定角色的身份。 */
    @ColumnInfo(name = "list_title_override", defaultValue = "NULL") val listTitleOverride: String? = null,
    /** 所属工作集 ID；为空表示没有工作集（使用自己的独立工作区）。 */
    @ColumnInfo(name = "workspace_set_id") val workspaceSetId: String? = null,
    /** 开局场景与本会话的锁定、隐藏、自定义字段。 */
    @ColumnInfo(name = "scene_settings") val sceneSettings: String? = null
)

/**
 * 本地消息。一条消息 = 一行；会话和创建时间的复合索引支持稳定游标分页。
 */
@Entity(
    tableName = "local_messages",
    indices = [Index("session_id"), Index(value = ["session_id", "created_at"])],
    foreignKeys = [
        ForeignKey(
            entity = LocalSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["session_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class LocalMessageEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "session_id") val sessionId: String,
    val role: String,                          // user / assistant / system
    val content: String,
    @ColumnInfo(name = "reasoning_content") val reasoningContent: String? = null,
    val sender: String? = null,
    val timestamp: String,
    val model: String? = null,
    @ColumnInfo(name = "input_tokens") val inputTokens: Int? = null,
    @ColumnInfo(name = "output_tokens") val outputTokens: Int? = null,
    @ColumnInfo(name = "audio_url") val audioUrl: String? = null,
    /** 聊天 TTS 音频最后一次生成/更新的时间，用于跨设备增量同步冲突处理。 */
    @ColumnInfo(name = "audio_updated_at") val audioUpdatedAt: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: String,
    /** 该用户消息关联的进度卡片 JSON（ThinkingCard 列表序列化），agent 模式持久化 */
    @ColumnInfo(name = "thinking_cards") val thinkingCards: String? = null,
    /** 该助手消息当前轮产生的完整 assistant/tool 调用历史 JSON，供后续轮次恢复 */
    @ColumnInfo(name = "tool_call_history") val toolCallHistory: String? = null,
    /** 消息来源：普通聊天为空；后台任务/主动聊天分别使用 task_center / proactive_chat。 */
    val source: String? = null,
    /** RAG 引用来源 JSON（KnowledgeSearchResult 列表序列化） */
    @ColumnInfo(name = "knowledge_citations") val knowledgeCitations: String? = null,
    /** 路由决策日志 ID，关联 routing_decision_logs 表 */
    @ColumnInfo(name = "routing_decision_id") val routingDecisionId: String? = null,
    /**
     * 本条回复的生成耗时（毫秒）：生成这条回复所耗的模型调用时间之和，不含工具执行时间。
     *
     * 本地生成路径写入，供 UI 在气泡下方按「输出 token ÷ 耗时」计算 tok/s；
     * 服务端消息与导入的历史消息为 null，此时不展示速度。
     */
    @ColumnInfo(name = "duration_ms") val durationMs: Double? = null,
    /**
     * 本条回复用过的模型与 Token 用量（按模型聚合的 JSON）。
     *
     * Agent 工具循环一轮会调用多次模型，发生故障转移时还会切换到备用模型；
     * 汇总后随消息一起保存，供「消息详情」展示用了哪些模型。普通消息为 null。
     */
    @ColumnInfo(name = "model_usage") val modelUsage: String? = null,
    /**
     * 软删除标记：用户删除单条消息时只置位不清行。
     *
     * 直接物理删除会让上下文出现「用户没说话 AI 就回答了」的断点，也会让
     * 世界书/记忆/剧情等依赖消息序列的模块丢失锚点。置位后：
     * - UI 不再展示该消息；
     * - 提示词组装（LocalRepositories / LocalPipelineCallbacks / AIPromptBuilder）跳过该消息；
     * - 数据导出与备份仍可保留原始内容。
     */
    @ColumnInfo(name = "deleted", defaultValue = "0") val deleted: Boolean = false,
    /**
     * swipes 多候选回复：当前展示的候选下标（从 0 开始）。
     *
     * 只有 [variantCount] > 1 时才可切换；content / reasoning_content 始终保存当前候选的正文，
     * 全部候选另存于 local_message_variants，重新生成不再销毁旧回复。
     */
    @ColumnInfo(name = "variant_index", defaultValue = "0") val variantIndex: Int = 0,
    /** swipes 候选总数；0 或 1 表示该消息只有一份内容，界面不展示切换器。 */
    @ColumnInfo(name = "variant_count", defaultValue = "0") val variantCount: Int = 0,
    /** 按候选下标保存的场景快照，随消息分叉、删除和恢复。 */
    @ColumnInfo(name = "scene_frames") val sceneFrames: String? = null
)

/**
 * 带 rowid 的消息行，仅用于聊天历史分页查询。
 *
 * 分页游标用 `(created_at, rowid)` 定位：`created_at` 是秒级字符串，同一秒内的多条消息
 * （批量导入的历史几乎必然出现）只靠时间戳比较会丢条或重复，rowid（插入顺序）提供稳定兜底。
 */
data class LocalMessageRow(
    @Embedded val message: LocalMessageEntity,
    @ColumnInfo(name = "row_id") val rowId: Long
)

/**
 * 消息分页游标：`(created_at, rowid)`。
 */
data class LocalMessageCursor(
    @ColumnInfo(name = "created_at") val createdAt: String,
    @ColumnInfo(name = "row_id") val rowId: Long
)

/**
 * 消息行各大 TEXT 字段的 UTF-8 字节数（体积自愈检测用，只回传数字、不搬运大字段）。
 */
data class MessageFieldSizes(
    @ColumnInfo(name = "content") val content: Long,
    @ColumnInfo(name = "reasoning_content") val reasoningContent: Long,
    @ColumnInfo(name = "thinking_cards") val thinkingCards: Long,
    @ColumnInfo(name = "tool_call_history") val toolCallHistory: Long,
    @ColumnInfo(name = "knowledge_citations") val knowledgeCitations: Long
)

/**
 * 助手消息的一条候选回复（swipes）。
 *
 * 一瓶一候选：消息本身保存当前选中的正文，本表保存该消息的全部版本，
 * 供气泡上的「< 1/3 >」切换器回放而不重新生成。父消息被删除时级联清理。
 */
@Entity(
    tableName = "local_message_variants",
    indices = [Index("message_id"), Index("session_id")],
    foreignKeys = [
        ForeignKey(
            entity = LocalMessageEntity::class,
            parentColumns = ["id"],
            childColumns = ["message_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class LocalMessageVariantEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "message_id") val messageId: String,
    @ColumnInfo(name = "session_id") val sessionId: String,
    /** 候选下标，从 0 开始，按生成顺序递增。 */
    @ColumnInfo(name = "variant_index") val variantIndex: Int,
    val content: String,
    @ColumnInfo(name = "reasoning_content") val reasoningContent: String? = null,
    val model: String? = null,
    @ColumnInfo(name = "input_tokens") val inputTokens: Int? = null,
    @ColumnInfo(name = "output_tokens") val outputTokens: Int? = null,
    @ColumnInfo(name = "duration_ms") val durationMs: Double? = null,
    @ColumnInfo(name = "created_at") val createdAt: String,
    /** 该候选对应的角色状态/关系/剧情/记忆快照 JSON（VariantStateBundle），旧数据为空。 */
    @ColumnInfo(name = "state_bundle_json") val stateBundleJson: String? = null
)

/**
 * 由某条聊天消息触发的 AI 生图任务。
 *
 * 图片文件存放在应用私有的 portraits 目录中，以便沿用角色立绘既有的数据导出、
 * 数据库档案迁移和 WebDAV 备份能力。该表不建立消息外键：远程模式的消息并不在
 * 本地 local_messages 表内，但同样需要在当前设备保存并展示生成结果。
 */
@Entity(
    tableName = "local_message_images",
    indices = [Index("session_id"), Index("message_id")]
)
data class LocalMessageImageEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "session_id") val sessionId: String,
    @ColumnInfo(name = "message_id") val messageId: String,
    val prompt: String,
    @ColumnInfo(name = "reference_image_path") val referenceImagePath: String? = null,
    @ColumnInfo(name = "reference_image_mime_type") val referenceImageMimeType: String? = null,
    /** queued / running / completed / failed */
    val status: String,
    @ColumnInfo(name = "file_name") val fileName: String? = null,
    @ColumnInfo(name = "file_path") val filePath: String? = null,
    @ColumnInfo(name = "mime_type") val mimeType: String? = null,
    @ColumnInfo(name = "model_id") val modelId: String? = null,
    @ColumnInfo(name = "model_name") val modelName: String? = null,
    @ColumnInfo(name = "error_message") val errorMessage: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: String,
    @ColumnInfo(name = "updated_at") val updatedAt: String
)

/**
 * 本地 Agent 单会话运行检查点。
 *
 * 只保留尚未正常完成的一轮任务；完整工具批次结束后更新 checkpointHistory，
 * Android 进程被回收时可从最后一个协议安全边界继续，而不会重放已经确认完成的工具批次。
 */
@Entity(
    tableName = "local_agent_runs",
    indices = [Index("user_message_id")],
    foreignKeys = [
        ForeignKey(
            entity = LocalSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["session_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class LocalAgentRunEntity(
    @PrimaryKey
    @ColumnInfo(name = "session_id") val sessionId: String,
    @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "user_message_id") val userMessageId: String,
    val prompt: String,
    @ColumnInfo(name = "attachments_json") val attachmentsJson: String?,
    val status: String,
    val stage: String,
    @ColumnInfo(name = "checkpoint_history") val checkpointHistory: String?,
    @ColumnInfo(name = "completed_tool_calls") val completedToolCalls: Int,
    @ColumnInfo(name = "last_tool_name") val lastToolName: String?,
    @ColumnInfo(name = "last_error") val lastError: String?,
    @ColumnInfo(name = "assistant_message_id") val assistantMessageId: String?,
    @ColumnInfo(name = "created_at") val createdAt: String,
    @ColumnInfo(name = "updated_at") val updatedAt: String,
    /** 主任务恢复代次；每次恢复递增，旧代次回调不得更新新代次。 */
    @ColumnInfo(name = "recovery_generation", defaultValue = "1") val recoveryGeneration: Int = 1,
    /** 存储格式标记：旧任务为 0，M2 创建的新任务为 1。 */
    @ColumnInfo(name = "storage_format", defaultValue = "0") val storageFormat: Int = 0
)

/**
 * Agent 工具循环中逐条落库的 assistant/tool 消息（一轮任务的完整工具轨迹）。
 *
 * Agent 一次长任务可能产生上百次工具调用，这些消息过去只存在于内存里，直到本轮结束
 * 才被折进单条 assistant 消息的 tool_call_history（或 local_agent_runs.checkpoint_history）。
 * 结果是一旦进程被回收/用户中断，除最后一份快照外的工具结果就彻底丢失。
 *
 * 这里按“追加一行”的方式即时落库：
 * - 每条消息独立成行（id 自增即写入顺序），单行体积受工具自身输出上限约束，
 *   不会出现单行数 MB 的 TEXT（Android SQLite 的 CursorWindow 单行上限约 2MB，
 *   超限读取会直接抛异常，导致整个会话读不出来）。
 * - 只有“进行中/已中断”的一轮才保留这些行；本轮正常结束、被丢弃或会话被删除时清理。
 * - 恢复时按 id 升序重建本轮工具历史，不再依赖单行大 JSON。
 */
@Entity(
    tableName = "local_agent_tool_messages",
    indices = [Index("session_id"), Index("run_id")],
    foreignKeys = [
        ForeignKey(
            entity = LocalSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["session_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class LocalAgentToolMessageEntity(
    /** 自增主键：自增顺序即追加顺序，恢复时按它排序即得到原始时间线。 */
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id") val id: Long = 0,
    @ColumnInfo(name = "session_id") val sessionId: String,
    @ColumnInfo(name = "run_id") val runId: String,
    /** assistant / tool（与模型协议消息角色一致）。 */
    val role: String,
    /** 该条消息的 JSON 序列化结果，恢复时可直接反序列化为模型消息。 */
    val payload: String,
    /**
     * 生成这条 assistant 消息的那次模型调用的 Token 用量与模型（JSON）。
     *
     * 工具循环每完成一轮就随该行一起落库，中断后仍能看到已经产生的用量；
     * tool 行与旧版本写入的行该字段为 null。
     */
    @ColumnInfo(name = "usage_json") val usageJson: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: String,
    /** 产生该行的主任务恢复代次。 */
    @ColumnInfo(name = "recovery_generation", defaultValue = "1") val recoveryGeneration: Int = 1,
    /** 存储格式标记：旧行为 0，M2 新写入为 1。 */
    @ColumnInfo(name = "storage_format", defaultValue = "0") val storageFormat: Int = 0
)

/**
 * 本地子代理任务持久状态。消息轨迹和工具调用边界由后续恢复层按独立行追加；
 * 这里保存任务元数据、最终结果、当前进度和可离线恢复的待办。
 */
@Entity(
    tableName = "local_subagent_tasks",
    indices = [
        Index("session_id"),
        Index("parent_task_id"),
        Index(value = ["request_key"], unique = true)
    ],
    foreignKeys = [
        ForeignKey(
            entity = LocalSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["session_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class LocalSubagentTaskEntity(
    @PrimaryKey @ColumnInfo(name = "task_id") val taskId: String,
    @ColumnInfo(name = "session_id") val sessionId: String,
    @ColumnInfo(name = "root_run_id") val rootRunId: String,
    @ColumnInfo(name = "parent_task_id") val parentTaskId: String?,
    @ColumnInfo(name = "parent_message_id") val parentMessageId: String?,
    @ColumnInfo(name = "parent_tool_call_id") val parentToolCallId: String?,
    @ColumnInfo(name = "request_key") val requestKey: String?,
    val description: String,
    val prompt: String,
    @ColumnInfo(name = "run_in_background") val runInBackground: Boolean,
    val depth: Int,
    val status: String,
    val stage: String,
    @ColumnInfo(name = "execution_generation") val executionGeneration: Int,
    @ColumnInfo(name = "completed_tool_calls") val completedToolCalls: Int,
    @ColumnInfo(name = "checkpoint_sequence") val checkpointSequence: Long,
    @ColumnInfo(name = "todos_json") val todosJson: String,
    @ColumnInfo(name = "tool_call_states_json", defaultValue = "'{}'") val toolCallStatesJson: String = "{}",
    @ColumnInfo(name = "result_text") val result: String,
    @ColumnInfo(name = "error_text") val error: String?,
    @ColumnInfo(name = "model_used") val modelUsed: String,
    @ColumnInfo(name = "tool_calls") val toolCalls: Int,
    @ColumnInfo(name = "steps_json") val stepsJson: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "started_at") val startedAt: Long?,
    @ColumnInfo(name = "finished_at") val finishedAt: Long?,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "source_device_id") val sourceDeviceId: String?,
    @ColumnInfo(name = "source_task_id") val sourceTaskId: String? = null,
    /** 统一退出原因；M2 起随任务持久化，旧记录为空表示未知。 */
    @ColumnInfo(name = "exit_reason") val exitReason: String? = null,
    /** 存储格式标记：旧任务为 0，M2 创建的新任务为 1。 */
    @ColumnInfo(name = "storage_format", defaultValue = "0") val storageFormat: Int = 0,
    /** M6：任务依赖、写入范围、验收契约与结构化结果。旧记录使用保守默认值。 */
    @ColumnInfo(name = "depends_on_json", defaultValue = "'[]'") val dependsOnJson: String = "[]",
    @ColumnInfo(name = "write_targets_json", defaultValue = "'[]'") val writeTargetsJson: String = "[]",
    @ColumnInfo(name = "expected_artifacts_json", defaultValue = "'[]'") val expectedArtifactsJson: String = "[]",
    @ColumnInfo(name = "read_only") val readOnly: Boolean = false,
    @ColumnInfo(name = "resource_versions_json", defaultValue = "'{}'") val resourceVersionsJson: String = "{}",
    @ColumnInfo(name = "contract_json") val contractJson: String? = null,
    @ColumnInfo(name = "repair_attempts", defaultValue = "0") val repairAttempts: Int = 0,
    @ColumnInfo(name = "auto_retry_count", defaultValue = "0") val autoRetryCount: Int = 0,
    @ColumnInfo(name = "waiting_on_json", defaultValue = "'[]'") val waitingOnJson: String = "[]",
    @ColumnInfo(name = "verdict_status") val verdictStatus: String = TaskVerdictStatuses.NOT_EVALUATED,
    @ColumnInfo(name = "unmet_conditions_json", defaultValue = "'[]'") val unmetConditionsJson: String = "[]",
    @ColumnInfo(name = "evidence_refs_json", defaultValue = "'[]'") val evidenceRefsJson: String = "[]",
    @ColumnInfo(name = "changed_resources_json", defaultValue = "'[]'") val changedResourcesJson: String = "[]",
    @ColumnInfo(name = "remaining_issues_json", defaultValue = "'[]'") val remainingIssuesJson: String = "[]",
    @ColumnInfo(name = "needs_review") val needsReview: Boolean = false,
    @ColumnInfo(name = "partial") val partial: Boolean = false
)

/** 子代理按序保存的协议消息；每条消息独立成行，避免长任务撑大任务状态行。 */
@Entity(
    tableName = "local_subagent_messages",
    primaryKeys = ["task_id", "sequence"],
    indices = [Index("task_id")],
    foreignKeys = [
        ForeignKey(
            entity = LocalSubagentTaskEntity::class,
            parentColumns = ["task_id"],
            childColumns = ["task_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class LocalSubagentMessageEntity(
    @ColumnInfo(name = "task_id") val taskId: String,
    val sequence: Long,
    @ColumnInfo(name = "payload_json") val payloadJson: String,
    @ColumnInfo(name = "created_at") val createdAt: Long
)

/** 子代理工具调用的独立检查点，保留每次执行代次的开始、结果与恢复决策。 */
@Entity(
    tableName = "local_subagent_tool_calls",
    primaryKeys = ["task_id", "execution_generation", "call_id"],
    indices = [Index("task_id"), Index(value = ["task_id", "execution_generation", "status"])],
    foreignKeys = [
        ForeignKey(
            entity = LocalSubagentTaskEntity::class,
            parentColumns = ["task_id"],
            childColumns = ["task_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class LocalSubagentToolCallEntity(
    @ColumnInfo(name = "task_id") val taskId: String,
    @ColumnInfo(name = "execution_generation") val executionGeneration: Int,
    @ColumnInfo(name = "call_id") val callId: String,
    @ColumnInfo(name = "assistant_sequence") val assistantSequence: Long,
    @ColumnInfo(name = "result_sequence") val resultSequence: Long?,
    @ColumnInfo(name = "tool_name") val toolName: String,
    @ColumnInfo(name = "arguments_summary") val argumentsSummary: String,
    val status: String,
    @ColumnInfo(name = "started_at") val startedAt: Long?,
    @ColumnInfo(name = "finished_at") val finishedAt: Long?,
    @ColumnInfo(name = "recovery_decision") val recoveryDecision: String?
)

/** 持久化子代理完成通知；重启后可按 event id 幂等补投。 */
@Entity(
    tableName = "local_agent_notices",
    indices = [
        Index("task_id"),
        Index(value = ["session_id", "delivery_state", "created_at"]),
        Index(value = ["parent_task_id", "delivery_state"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = LocalSubagentTaskEntity::class,
            parentColumns = ["task_id"],
            childColumns = ["task_id"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = LocalSubagentTaskEntity::class,
            parentColumns = ["task_id"],
            childColumns = ["parent_task_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class LocalAgentNoticeEntity(
    @PrimaryKey @ColumnInfo(name = "notice_id") val noticeId: String,
    @ColumnInfo(name = "task_id") val taskId: String,
    @ColumnInfo(name = "session_id") val sessionId: String,
    @ColumnInfo(name = "parent_task_id") val parentTaskId: String?,
    @ColumnInfo(name = "execution_generation") val executionGeneration: Int,
    val payload: String,
    @ColumnInfo(name = "delivery_state", defaultValue = "'pending'") val deliveryState: String = "pending",
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "delivered_at") val deliveredAt: Long? = null,
    @ColumnInfo(name = "consumed_by_run_id") val consumedByRunId: String? = null
)

/**
 * 本地角色卡。字段对齐后端 CharacterPreset 完整字段。
 *
 * tags / alternateGreetings / rules / state 以 JSON 字符串存储，由 Dao 层转换。
 */
@Entity(tableName = "local_characters")
data class LocalCharacterEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String? = null,
    val avatar: String? = null,
    val portrait: String? = null,
    val tags: String? = null,                  // JSON 数组字符串
    @ColumnInfo(name = "basic_info") val basicInfo: String? = null,
    val personality: String? = null,
    val scenario: String? = null,
    @ColumnInfo(name = "first_message") val firstMessage: String? = null,
    @ColumnInfo(name = "alternate_greetings") val alternateGreetings: String? = null, // JSON 数组
    @ColumnInfo(name = "example_dialogues") val exampleDialogues: String? = null,
    @ColumnInfo(name = "response_format") val responseFormat: String? = null,
    val rules: String? = null,                 // JSON 数组
    val state: String? = null,                 // JSON 对象
    @ColumnInfo(name = "system_prompt") val systemPrompt: String? = null,
    val greeting: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: String,
    @ColumnInfo(name = "updated_at") val updatedAt: String,
    @ColumnInfo(name = "chat_model_queue", defaultValue = "NULL") val chatModelQueue: String? = null
)

/**
 * 本地世界书。
 */
@Entity(tableName = "local_world_books")
data class LocalWorldBookEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String? = null,
    @ColumnInfo(name = "cover_url") val coverUrl: String? = null,
    @ColumnInfo(name = "character_id") val characterId: String? = null,
    val enabled: Boolean = true,
    @ColumnInfo(name = "created_at") val createdAt: String,
    @ColumnInfo(name = "updated_at") val updatedAt: String
)

/**
 * 本地世界书条目。book_id 建索引，跟随世界书级联删除。
 */
@Entity(
    tableName = "local_world_book_entries",
    indices = [Index("book_id")],
    foreignKeys = [
        ForeignKey(
            entity = LocalWorldBookEntity::class,
            parentColumns = ["id"],
            childColumns = ["book_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class LocalWorldBookEntryEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "book_id") val bookId: String,
    val keys: String? = null,                  // JSON 数组
    val content: String? = null,
    val comment: String? = null,
    val enabled: Boolean = true,
    val constant: Boolean = false,
    val selective: Boolean = false,
    @ColumnInfo(name = "insertion_order") val insertionOrder: Int = 0,
    val priority: Int = 0,
    val position: String? = null,
    @ColumnInfo(name = "case_sensitive") val caseSensitive: Boolean = false,
    @ColumnInfo(name = "display_index") val displayIndex: Int = 0,
    /** 允许的召回来源 JSON 数组；空值表示使用全部来源。 */
    @ColumnInfo(name = "trigger_sources_json") val triggerSourcesJson: String? = null,
    /** 动态状态条件 JSON 对象，例如 {"affection":[">=60"],"location":["白塔"]}。 */
    @ColumnInfo(name = "state_triggers_json") val stateTriggersJson: String? = null,
    /** any：任一条件命中；all：全部条件命中。 */
    @ColumnInfo(name = "match_mode") val matchMode: String = "any",
    /** lore/location/relationship/event/rule 等，用于同分时排序。 */
    @ColumnInfo(name = "entry_type") val entryType: String = "lore",
    /**
     * 按消息深度插入时，从对话末尾往前数的消息条数（0 = 最后一条消息之后）。
     * 仅在 position = "at_depth" 时生效。
     */
    @ColumnInfo(name = "depth", defaultValue = "4") val depth: Int = 4
)

/**
 * 本地 AI 模型配置。
 *
 * protocol 取值："openai_chat" / "openai_responses" / "anthropic_messages" / "gemini_native"。
 * active 表示当前是否为激活模型（本地模式仅使用 active=true 的一个）。
 */
@Entity(
    tableName = "local_ai_models",
    indices = [Index(value = ["oauth_account_id"])]
)
data class LocalAiModelEntity(
    @PrimaryKey val id: String,
    val name: String,
    val protocol: String,                      // openai_chat / openai_responses / anthropic_messages / gemini_native
    val provider: String? = null,
    @ColumnInfo(name = "api_key") val apiKey: String,
    @ColumnInfo(name = "proxy_url") val proxyUrl: String = "",
    @ColumnInfo(name = "base_url") val baseUrl: String,
    val model: String,
    val enabled: Boolean = true,
    val purpose: String = "chat",
    val priority: Int = 0,
    val active: Boolean = false,
    val temperature: Float? = null,
    @ColumnInfo(name = "max_tokens") val maxTokens: Int? = null,
    @ColumnInfo(name = "max_context_length") val maxContextLength: Int? = null,
    @ColumnInfo(name = "top_p") val topP: Float? = null,
    @ColumnInfo(name = "append_base_url_path") val appendBaseUrlPath: Boolean = true,
    @ColumnInfo(name = "supports_tools") val supportsTools: Boolean = true,
    @ColumnInfo(name = "supports_reasoning") val supportsReasoning: Boolean = true,
    @ColumnInfo(name = "supports_stream") val supportsStream: Boolean = true,
    @ColumnInfo(name = "supports_vision") val supportsVision: Boolean = false,
    @ColumnInfo(name = "tts_provider") val ttsProvider: String = "openai",
    @ColumnInfo(name = "tts_url") val ttsUrl: String = "",
    @ColumnInfo(name = "tts_model") val ttsModel: String = "",
    @ColumnInfo(name = "tts_voice") val ttsVoice: String = "default",
    @ColumnInfo(name = "tts_speed") val ttsSpeed: Float = 1.0f,
    @ColumnInfo(name = "tts_pitch") val ttsPitch: Float = 1.0f,
    @ColumnInfo(name = "tts_volume") val ttsVolume: Float = 1.0f,
    @ColumnInfo(name = "tts_format") val ttsFormat: String = "mp3",
    @ColumnInfo(name = "tts_upload_url") val ttsUploadUrl: String = "",
    @ColumnInfo(name = "tts_headers") val ttsHeaders: String = "",
    @ColumnInfo(name = "tts_body_template") val ttsBodyTemplate: String = "",
    @ColumnInfo(name = "tts_resource_id") val ttsResourceId: String = "",
    @ColumnInfo(name = "tts_ref_audio") val ttsRefAudio: String = "",
    @ColumnInfo(name = "tts_user") val ttsUser: String = "",
    val language: String = "zh",
    @ColumnInfo(name = "stt_provider") val sttProvider: String = "",
    @ColumnInfo(name = "stt_url") val sttUrl: String = "",
    @ColumnInfo(name = "stt_model") val sttModel: String = "",
    @ColumnInfo(name = "stt_headers") val sttHeaders: String = "",
    val dimensions: Int = 1536,
    val size: String = "1024x1024",
    @ColumnInfo(name = "prompt_template") val promptTemplate: String = "",
    @ColumnInfo(name = "created_at") val createdAt: String,
    @ColumnInfo(name = "token_limit_daily") val tokenLimitDaily: Long = 0,
    @ColumnInfo(name = "token_limit_weekly") val tokenLimitWeekly: Long = 0,
    @ColumnInfo(name = "failover_timeout") val failoverTimeout: Int = 0,
    @ColumnInfo(name = "input_price") val inputPrice: Double? = null,
    @ColumnInfo(name = "output_price") val outputPrice: Double? = null,
    /** 缓存命中价（每百万 token）；为空时按价格目录或兜底比例换算。 */
    @ColumnInfo(name = "cache_read_price") val cacheReadPrice: Double? = null,
    /** 缓存写入价（每百万 token，Anthropic 等显式缓存写入）；为空时按兜底比例换算。 */
    @ColumnInfo(name = "cache_write_price") val cacheWritePrice: Double? = null,
    /** OAuth 模型只保存账号引用；真实 access/refresh token 由 Keystore 加密账号仓库管理。 */
    @ColumnInfo(name = "oauth_account_id") val oauthAccountId: String? = null,
    /**
     * 停止字符串（JSON 数组字符串，如 `["<|endoftext|>","\n用户:"]`）。
     *
     * 生成到这些字符串即截断，是角色扮演的基础控制手段：防止模型续写用户发言、
     * 输出旁白或角色卡标记。空值表示不发送 stop 字段。
     */
    @ColumnInfo(name = "stop_sequences") val stopSequences: String? = null
)

/**
 * 本地 OAuth 提供商账号。
 *
 * encryptedCredentials 只包含 Android Keystore AES-GCM 密文，不保存明文 token。
 * metadataJson 仅保存非敏感展示信息（邮箱、区域、模型缓存等）。
 */
@Entity(
    tableName = "local_oauth_accounts",
    indices = [Index(value = ["provider"])]
)
data class LocalOAuthAccountEntity(
    @PrimaryKey val id: String,
    val provider: String,
    val label: String,
    @ColumnInfo(name = "encrypted_credentials") val encryptedCredentials: String,
    @ColumnInfo(name = "metadata_json") val metadataJson: String = "{}",
    val status: String = "connected",
    @ColumnInfo(name = "expires_at") val expiresAt: Long? = null,
    @ColumnInfo(name = "created_at") val createdAt: String,
    @ColumnInfo(name = "updated_at") val updatedAt: String
)

/**
 * 本地故障转移健康状态：追踪每个模型的连续失败次数、冷却期等。
 * 由 [com.nekobot.app.data.local.ai.FailoverCoordinator] 读写。
 */
@Entity(tableName = "local_failover_health")
data class LocalFailoverHealthEntity(
    @PrimaryKey @ColumnInfo(name = "model_id") val modelId: String,
    @ColumnInfo(name = "consecutive_failures") val consecutiveFailures: Int = 0,
    @ColumnInfo(name = "last_failure_code") val lastFailureCode: Int = 0,
    @ColumnInfo(name = "last_failure_at_ms") val lastFailureAtMs: Long = 0,
    @ColumnInfo(name = "cooldown_until_ms") val cooldownUntilMs: Long = 0,
    @ColumnInfo(name = "daily_failures") val dailyFailures: Int = 0,
    @ColumnInfo(name = "daily_failures_date") val dailyFailuresDate: String = ""
)

// ==================== 角色运行时存储 (Stage 4) ====================

/**
 * 角色运行时状态。每个 (character_id, scope_id) 独立。
 * data_json 存储 [com.nekobot.app.data.local.ai.CharacterState] 的完整 JSON。
 */
@Entity(
    tableName = "local_character_states",
    indices = [Index(value = ["character_id", "scope_id"], unique = true)]
)
data class LocalCharacterStateEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "character_id") val characterId: String,
    @ColumnInfo(name = "scope_id") val scopeId: String,
    @ColumnInfo(name = "data_json") val dataJson: String,
    @ColumnInfo(name = "updated_at") val updatedAt: String
)

/**
 * 关系状态。每个 (character_id, target_id) 独立。
 * data_json 存储 [com.nekobot.app.data.local.ai.RelationshipState] 的完整 JSON。
 */
@Entity(
    tableName = "local_relationship_states",
    indices = [Index(value = ["character_id", "target_id"], unique = true)]
)
data class LocalRelationshipStateEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "character_id") val characterId: String,
    @ColumnInfo(name = "target_id") val targetId: String,
    @ColumnInfo(name = "data_json") val dataJson: String,
    @ColumnInfo(name = "updated_at") val updatedAt: String
)

/**
 * 角色记忆条目。
 * type: long / short / flash
 * category: user_persona / character_persona / important_event / recent_digest
 */
@Entity(
    tableName = "local_character_memories",
    indices = [
        Index("character_id"),
        Index("target_id"),
        Index(value = ["character_id", "target_id"]),
        Index(value = ["character_id", "category"]),
        Index(value = ["character_id", "target_id", "category"]),
        Index("memory_path")
    ]
)
data class LocalCharacterMemoryEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "character_id") val characterId: String,
    @ColumnInfo(name = "target_id") val targetId: String,
    val type: String,
    val category: String = "",
    val title: String,
    val summary: String,
    val content: String,
    val importance: Int,
    @ColumnInfo(name = "emotion_impact") val emotionImpact: String? = null,   // JSON
    @ColumnInfo(name = "source_turn_id") val sourceTurnId: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: String,
    @ColumnInfo(name = "expires_at") val expiresAt: String? = null,
    /**
     * 逻辑路径（对齐原仓库 memoryfs 概念）：
     * - user_persona:     characters/{charId}/users/{targetId}/user_persona.md
     * - character_persona:characters/{charId}/users/{targetId}/character_persona.md
     * - important_event:  characters/{charId}/events/{conversationId}.md
     * - timeline:         characters/{charId}/timeline.md
     * - life_sim:         characters/{charId}/life_sim/{conversationId}.md
     * - recent_digest:    characters/{charId}/users/{targetId}/recent_digest.md
     *
     * 同 path 的多条记忆在 append/replace 时按 path 聚合。
     * 旧数据（无 path）保留兼容，按 category + targetId + conversationId 推断。
     */
    @ColumnInfo(name = "memory_path") val memoryPath: String? = null,
    /** 同 path 的写入版本号，每次 append/replace 自增 */
    @ColumnInfo(name = "version") val version: Int = 1,
    /** 最近一次写入时间（ISO），用于排序最新 N 条 */
    @ColumnInfo(name = "updated_at") val updatedAt: String? = null,
    /** 该记忆所属会话（important_event/life_sim 按 conversationId 隔离） */
    @ColumnInfo(name = "conversation_id") val conversationId: String? = null,
    /** 可选主题标签 JSON 数组；旧记忆无标签也可按正文查询。 */
    @ColumnInfo(name = "tags_json") val tagsJson: String? = null,
    /** 用户手动修改过标签时，自动抽取不能静默覆盖。 */
    @ColumnInfo(name = "tags_edited", defaultValue = "0") val tagsEdited: Boolean = false,
    /** 来源指针允许为空，以兼容既有记忆和非聊天来源。 */
    @ColumnInfo(name = "source_session_id") val sourceSessionId: String? = null,
    @ColumnInfo(name = "source_start_message_id") val sourceStartMessageId: String? = null,
    @ColumnInfo(name = "source_end_message_id") val sourceEndMessageId: String? = null
)

/** 当前会话的一份经历摘要；原文仍以 local_messages 为准。 */
@Entity(
    tableName = "local_experience_archives",
    indices = [
        Index("session_id"),
        Index(value = ["session_id", "start_message_id", "end_message_id"], unique = true),
        Index(value = ["session_id", "status", "source_started_at"])
    ],
    foreignKeys = [
        ForeignKey(
            entity = LocalSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["session_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class LocalExperienceArchiveEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "session_id") val sessionId: String,
    @ColumnInfo(name = "character_id") val characterId: String? = null,
    @ColumnInfo(name = "start_message_id") val startMessageId: String,
    @ColumnInfo(name = "end_message_id") val endMessageId: String,
    @ColumnInfo(name = "source_started_at") val sourceStartedAt: String,
    @ColumnInfo(name = "source_ended_at") val sourceEndedAt: String,
    val summary: String,
    @ColumnInfo(name = "tags_json", defaultValue = "'[]'") val tagsJson: String = "[]",
    /** 对源消息 ID、正文和删除状态计算的摘要，用于幂等更新。 */
    @ColumnInfo(name = "source_fingerprint") val sourceFingerprint: String,
    /** ready / stale / processing / failed；stale 不参加正常召回。 */
    @ColumnInfo(name = "status", defaultValue = "'ready'") val status: String = "ready",
    @ColumnInfo(name = "summary_edited", defaultValue = "0") val summaryEdited: Boolean = false,
    @ColumnInfo(name = "tags_edited", defaultValue = "0") val tagsEdited: Boolean = false,
    @ColumnInfo(name = "created_at") val createdAt: String,
    @ColumnInfo(name = "updated_at") val updatedAt: String
)

/** 精确记录摘要覆盖的每条原消息，供编辑或删除后自动标记过期。 */
@Entity(
    tableName = "local_experience_sources",
    primaryKeys = ["archive_id", "message_id"],
    indices = [Index("message_id")],
    foreignKeys = [
        ForeignKey(
            entity = LocalExperienceArchiveEntity::class,
            parentColumns = ["id"],
            childColumns = ["archive_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class LocalExperienceSourceEntity(
    @ColumnInfo(name = "archive_id") val archiveId: String,
    @ColumnInfo(name = "message_id") val messageId: String
)

/** 用户主动补建旧会话档案的可恢复进度；不会自行启动任务。 */
@Entity(
    tableName = "local_experience_archive_jobs",
    foreignKeys = [
        ForeignKey(
            entity = LocalSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["session_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class LocalExperienceArchiveJobEntity(
    @PrimaryKey @ColumnInfo(name = "session_id") val sessionId: String,
    /** 最后成功归档的源消息 ID；恢复时重新解析其当前分页游标。 */
    @ColumnInfo(name = "checkpoint_message_id") val checkpointMessageId: String? = null,
    /** idle / running / paused / failed / done。 */
    @ColumnInfo(name = "status", defaultValue = "'idle'") val status: String = "idle",
    @ColumnInfo(name = "processed_count", defaultValue = "0") val processedCount: Int = 0,
    @ColumnInfo(name = "total_count") val totalCount: Int? = null,
    @ColumnInfo(name = "generated_count", defaultValue = "0") val generatedCount: Int = 0,
    val error: String? = null,
    @ColumnInfo(name = "updated_at") val updatedAt: String
)

/**
 * 角色状态历史快照。每轮 after_turn 写入一条，记录情绪/精力/关系六维随时间的演变。
 *
 * 与 [LocalCharacterStateEntity]（单行覆盖当前状态）不同，本表按时间追加，
 * 供「状态历程」界面呈现真实演变曲线。
 *
 * triggerType: state_machine（规则状态机）/ auto_state（LLM 评估）
 * qualityScoresJson: 可空，AutoState 产出的质量评分（character_fidelity/immersion/world_consistency/risk）JSON。
 * userMessage/assistantMessage: 可空，本轮对话原文，供「状态历程」底部对话回放展示。
 */
@Entity(
    tableName = "local_state_snapshots",
    indices = [
        Index("session_id"),
        Index(value = ["character_id", "target_id"])
    ]
)
data class LocalStateSnapshotEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "session_id") val sessionId: String,
    @ColumnInfo(name = "character_id") val characterId: String,
    @ColumnInfo(name = "target_id") val targetId: String,
    @ColumnInfo(name = "timestamp") val timestamp: String,
    val mood: String,
    @ColumnInfo(name = "mood_intensity") val moodIntensity: Float,
    val energy: Int,
    val affection: Int,
    val trust: Int,
    val familiarity: Int,
    val dependency: Int,
    val security: Int,
    val jealousy: Int,
    @ColumnInfo(name = "quality_scores_json") val qualityScoresJson: String? = null,
    @ColumnInfo(name = "trigger_type") val triggerType: String,
    /** 本轮用户消息原文，供对话回放展示（v17 新增）。 */
    @ColumnInfo(name = "user_message") val userMessage: String? = null,
    /** 本轮 AI 回复原文，供对话回放展示（v17 新增）。 */
    @ColumnInfo(name = "assistant_message") val assistantMessage: String? = null
)

// ==================== 扩展功能表（v10，本地模式补齐远程同款能力）====================

/** 本地 Hook 配置。actions/conditions/permissions 以 JSON 字符串存储。 */
@Entity(tableName = "local_hooks")
data class LocalHookEntity(
    @PrimaryKey val id: String,
    val name: String,
    val event: String,
    val description: String? = null,
    val enabled: Boolean = true,
    val scope: String = "global",
    val priority: Int = 100,
    @ColumnInfo(name = "actions_json") val actionsJson: String = "[]",
    @ColumnInfo(name = "conditions_json") val conditionsJson: String? = null,
    @ColumnInfo(name = "permissions_json") val permissionsJson: String? = null,
    @ColumnInfo(name = "timeout_ms") val timeoutMs: Int = 3000,
    @ColumnInfo(name = "max_retries") val maxRetries: Int = 0,
    @ColumnInfo(name = "trigger_mode") val triggerMode: String = "always",
    @ColumnInfo(name = "condition_logic") val conditionLogic: String = "and",
    @ColumnInfo(name = "character_id") val characterId: String? = null,
    @ColumnInfo(name = "conversation_id") val conversationId: String? = null,
    @ColumnInfo(name = "user_id") val userId: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: String,
    @ColumnInfo(name = "updated_at") val updatedAt: String
)

/**
 * 本地 Hook 执行日志。每次 hook 触发（无论成功/失败/部分成功）追加一条。
 *
 * 字段对齐 [com.nekobot.app.data.model.HookExecutionLog]，供 HooksScreen 的"查看日志"功能展示。
 * 通过 hook_id 索引加速按 hook 查询；通过 created_at 索引加速时间排序。
 */
@Entity(
    tableName = "local_hook_logs",
    indices = [Index("hook_id"), Index("created_at")]
)
data class LocalHookLogEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "hook_id") val hookId: String,
    @ColumnInfo(name = "event_id") val eventId: String? = null,
    val status: String,                      // success / partial / failed
    @ColumnInfo(name = "actions_executed") val actionsExecuted: Int = 0,
    val error: String? = null,
    @ColumnInfo(name = "duration_ms") val durationMs: Int = 0,
    @ColumnInfo(name = "conversation_id") val conversationId: String? = null,
    @ColumnInfo(name = "event_type") val eventType: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: String
)

/** 本地任务中心条目。config 为 JSON 字符串。 */
@Entity(tableName = "local_tasks")
data class LocalTaskEntity(
    @PrimaryKey val id: String,
    val kind: String = "custom",
    val name: String,
    val description: String? = null,
    val enabled: Boolean = true,
    val trigger: String = "manual",
    @ColumnInfo(name = "config_json") val configJson: String? = null,
    @ColumnInfo(name = "target_session_id") val targetSessionId: String? = null,
    val prompt: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: String,
    @ColumnInfo(name = "last_run") val lastRun: String? = null,
    @ColumnInfo(name = "next_run") val nextRun: String? = null,
    val status: String = "idle",
    @ColumnInfo(name = "last_error") val lastError: String? = null
)

/** 本地工作流。config 为 JSON 字符串（节点+连线）。 */
@Entity(tableName = "local_workflows")
data class LocalWorkflowEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String? = null,
    val enabled: Boolean = true,
    val trigger: String = "manual",
    @ColumnInfo(name = "config_json") val configJson: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: String,
    @ColumnInfo(name = "session_id") val sessionId: String? = null,
    @ColumnInfo(name = "last_run") val lastRun: String? = null,
    @ColumnInfo(name = "next_run") val nextRun: String? = null,
    val status: String = "idle",
    @ColumnInfo(name = "last_error") val lastError: String? = null
)

/** 本地 Skill 元数据。aliases/parameters 以 JSON 字符串存储。 */
@Entity(tableName = "local_skills")
data class LocalSkillEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String? = null,
    @ColumnInfo(name = "aliases_json") val aliasesJson: String = "[]",
    val enabled: Boolean = true,
    @ColumnInfo(name = "parameters_json") val parametersJson: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: String
)

/** 本地 Tool 配置。parameters/implementation 以 JSON 字符串存储。 */
@Entity(tableName = "local_tools")
data class LocalToolEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String? = null,
    val enabled: Boolean = true,
    @ColumnInfo(name = "parameters_json") val parametersJson: String? = null,
    @ColumnInfo(name = "implementation_json") val implementationJson: String? = null,
    val builtin: Boolean = false,
    @ColumnInfo(name = "created_at") val createdAt: String
)

/** 本地 MCP 服务。headers/args/env 以 JSON 字符串存储。 */
@Entity(tableName = "local_mcp_servers")
data class LocalMcpServerEntity(
    @PrimaryKey val id: String,
    val name: String,
    val transport: String = "streamable-http",
    val description: String? = null,
    val enabled: Boolean = true,
    @ColumnInfo(name = "auto_connect") val autoConnect: Boolean = false,
    val connected: Boolean = false,
    @ColumnInfo(name = "tool_count") val toolCount: Int = 0,
    val url: String? = null,
    @ColumnInfo(name = "headers_json") val headersJson: String? = null,
    val command: String? = null,
    @ColumnInfo(name = "args_json") val argsJson: String? = null,
    @ColumnInfo(name = "env_json") val envJson: String? = null,
    val builtin: Boolean = false,
    @ColumnInfo(name = "created_at") val createdAt: String,
    @ColumnInfo(name = "last_connected_at") val lastConnectedAt: String? = null
)

/** 本地 API Key。key 仅在详情时返回。 */
@Entity(tableName = "local_api_keys")
data class LocalApiKeyEntity(
    @PrimaryKey val id: String,
    val name: String,
    val key: String,
    @ColumnInfo(name = "created_at") val createdAt: String,
    @ColumnInfo(name = "updated_at") val updatedAt: String
)

/**
 * 本地消息收藏夹。每条记录对应一个收藏集合（collection）。
 * message_ids_json 为该收藏夹包含的消息 ID 列表（JSON 数组字符串）。
 */
@Entity(
    tableName = "local_message_favorites",
    indices = [Index("session_id")]
)
data class LocalMessageFavoriteEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "session_id") val sessionId: String,
    val title: String,
    @ColumnInfo(name = "message_ids_json") val messageIdsJson: String = "[]",
    @ColumnInfo(name = "created_at") val createdAt: String
)

/** 本地知识库文档。正文保留原文，索引状态由 chunk 表重建。 */
@Entity(tableName = "local_knowledge_documents")
data class LocalKnowledgeDocumentEntity(
    @PrimaryKey val id: String,
    val title: String,
    val content: String,
    val source: String? = null,
    @ColumnInfo(name = "tags_json") val tagsJson: String = "[]",
    @ColumnInfo(name = "metadata_json") val metadataJson: String? = null,
    val indexed: Boolean = false,
    @ColumnInfo(name = "created_at") val createdAt: String,
    @ColumnInfo(name = "updated_at") val updatedAt: String
)

/** 本地知识库切片。embedding_json 为空时仍可使用本地词法检索。 */
@Entity(
    tableName = "local_knowledge_chunks",
    foreignKeys = [
        ForeignKey(
            entity = LocalKnowledgeDocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["document_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("document_id"), Index(value = ["document_id", "chunk_index"], unique = true)]
)
data class LocalKnowledgeChunkEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "document_id") val documentId: String,
    @ColumnInfo(name = "chunk_index") val chunkIndex: Int,
    val content: String,
    @ColumnInfo(name = "embedding_json") val embeddingJson: String? = null,
    /** 切片在原文中的字符起始偏移量 */
    @ColumnInfo(name = "char_offset") val charOffset: Int = 0,
    /** 切片在原文中的字符结束偏移量 */
    @ColumnInfo(name = "char_end") val charEnd: Int = 0
)

/**
 * 本地表情包（用户导入的自定义表情）。
 *
 * 名称即聊天中 `[名称]` 的引用键：消息正文里出现 `[名称]` 且能匹配到本表记录时，
 * UI 直接渲染原图；匹配不到则保持原文，不做任何替换。
 *
 * 图片文件存放在应用私有的 stickers 目录，纳入可携带归档与 WebDAV 备份。
 */
@Entity(
    tableName = "local_stickers",
    indices = [Index("name"), Index("updated_at")]
)
data class LocalStickerEntity(
    @PrimaryKey val id: String,
    /** 表情名称（导入时的文件名或用户自定义），不含方括号。 */
    val name: String,
    @ColumnInfo(name = "file_name") val fileName: String,
    /** file:// URI；跨设备恢复时由 file_name 重新解析。 */
    @ColumnInfo(name = "file_path") val filePath: String,
    @ColumnInfo(name = "mime_type") val mimeType: String? = null,
    @ColumnInfo(name = "size_bytes", defaultValue = "0") val sizeBytes: Long = 0,
    /** 来源标记：import / zip / portable / sync 等，便于排查。 */
    val source: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: String,
    @ColumnInfo(name = "updated_at") val updatedAt: String
)

/** 路由决策日志，记录每次模型路由的分项得分、选择原因、费用和延迟。 */
@Entity(tableName = "routing_decision_logs", indices = [Index("session_id"), Index("created_at"), Index("selected_model_id")])
data class RoutingDecisionLogEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "session_id") val sessionId: String,
    @ColumnInfo(name = "created_at") val createdAt: String,
    /** 决策 JSON（RoutingDecision 序列化） */
    @ColumnInfo(name = "decision_json") val decisionJson: String,
    @ColumnInfo(name = "selected_model_id") val selectedModelId: String,
    @ColumnInfo(name = "selected_model_name") val selectedModelName: String,
    @ColumnInfo(name = "estimated_cost_usd") val estimatedCostUsd: Double,
    @ColumnInfo(name = "actual_cost_usd") val actualCostUsd: Double? = null,
    @ColumnInfo(name = "actual_duration_ms") val actualDurationMs: Long? = null,
    @ColumnInfo(name = "actual_ttft_ms") val actualTtftMs: Long? = null,
    val success: Boolean = false,
    @ColumnInfo(name = "failure_reason") val failureReason: String? = null,
    /** 用户质量评分（-1=差, 0=未评, 1=好） */
    @ColumnInfo(name = "quality_score") val qualityScore: Int = 0,
    @ColumnInfo(name = "is_ab_test") val isAbTest: Boolean = false,
    @ColumnInfo(name = "ab_test_group") val abTestGroup: String? = null
)

/**
 * 工作集：多个 Agent 会话共用同一个工作区目录。
 *
 * 成员关系记在 [LocalSessionEntity.workspaceSetId]；共享目录在磁盘上是
 * `filesDir/worksets/<id>/`，成员标记在 `filesDir/worksets/.members/<会话 id>`，
 * 因此 [com.nekobot.app.data.local.LocalWorkspaceStorage] 能同步解析出正确目录。
 */
@Entity(tableName = "local_workspace_sets")
data class LocalWorkspaceSetEntity(
    @PrimaryKey val id: String,
    val name: String,
    /** 用户可选的工作集说明；非空时注入工作集内会话的提示词栈。 */
    val description: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: String,
    @ColumnInfo(name = "updated_at") val updatedAt: String,
    @ColumnInfo(name = "project_json") val projectJson: String? = null
)
