package com.nekobot.app.data.remote

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.nekobot.app.ServiceContainer
import com.nekobot.app.data.SessionActivityBus
import com.nekobot.app.data.sessionActivityFromProgressCard
import com.nekobot.app.data.sessionActivityToolFromProgressCard
import com.nekobot.app.data.local.PrefsManager
import com.nekobot.app.data.model.Message
import io.socket.client.IO
import io.socket.client.Socket
import io.socket.engineio.client.transports.WebSocket
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/**
 * 解析 Socket.IO 中携带的消息。
 *
 * `new_message` 直接发送消息对象，而 `ai_response` 使用
 * `{"session_id": "...", "message": {...}}` 包装；两种格式都需要兼容。
 */
internal data class RealtimeMessagePayload(
    val sessionId: String?,
    val message: Message
)

internal fun parseRealtimeMessageEnvelope(
    gson: Gson,
    raw: Any?,
    fallbackSessionId: String? = null
): RealtimeMessagePayload? {
    if (raw == null) return null
    val rawText = raw.toString()
    return try {
        val root = JsonParser.parseString(rawText)
        val rootObject = root.takeIf { it.isJsonObject }?.asJsonObject
        val messageElement = if (rootObject != null) {
            rootObject.get("message")
                ?.takeUnless { it.isJsonNull }
                ?: root
        } else {
            root
        }
        val message = when {
            messageElement.isJsonObject -> gson.fromJson(messageElement, Message::class.java)
            messageElement.isJsonPrimitive -> Message(content = messageElement.asString)
            else -> Message(content = messageElement.toString())
        }
        val sessionId = rootObject.stringOrNull("session_id")
            ?: rootObject.stringOrNull("conversation_id")
            ?: rootObject.stringOrNull("sessionId")
            ?: message.sessionId
            ?: fallbackSessionId
        RealtimeMessagePayload(sessionId, message.copy(sessionId = sessionId))
    } catch (_: Exception) {
        RealtimeMessagePayload(fallbackSessionId, Message(content = rawText, sessionId = fallbackSessionId))
    }
}

internal fun parseRealtimeMessagePayload(gson: Gson, raw: Any?): Message? =
    parseRealtimeMessageEnvelope(gson, raw)?.message

private fun JsonObject?.stringOrNull(name: String): String? = this
    ?.get(name)
    ?.takeUnless { it.isJsonNull }
    ?.let { runCatching { it.asString }.getOrNull() }
    ?.takeIf { it.isNotBlank() }

/** AI 请求执行非白名单命令时的授权信息。 */
data class ExecConfirmationRequest(
    val requestId: String,
    val command: String,
    val mainCommand: String,
    val message: String,
    val sessionId: String,
    /**
     * 是否允许「始终允许」记忆。
     *
     * 为 false 时 UI 不提供该按钮：这类操作（解释器命令、读取界面、截图）一次授权
     * 就等于无限期放行，必须每次确认。
     */
    val memorizable: Boolean = true
)

/**
 * Hook 触发通知：服务端在 hook 执行成功后通过 `hook_notification` 事件推送，
 * 用于在聊天界面显示成就式弹窗（参考后端 manager._notify_frontend）。
 */
data class HookNotification(
    val hookId: String? = null,
    val hookName: String = "",
    val eventType: String = "",
    val conversationId: String? = null,
    val status: String = "success",
    /** 优先取 log action.message，其次 message action.content，最后回退 hookName */
    val displayMessage: String = ""
)

/** 命令授权级别。始终授权仅对当前服务端会话和主命令名生效。 */
enum class ExecAuthorization(val wireValue: String, val approved: Boolean) {
    Reject("reject", false),
    Once("once", true),
    Always("always", true)
}

internal fun buildExecConfirmationPayload(
    requestId: String,
    authorization: ExecAuthorization,
    sessionId: String
): Map<String, Any> = mapOf(
    "request_id" to requestId,
    "approved" to authorization.approved,
    "permission" to authorization.wireValue,
    "session_id" to sessionId
)

/** 构建与 Web 前端一致的 send_message 载荷，附件由服务端 WebCallbacks 解析。 */
internal fun buildChatMessagePayload(
    sessionId: String,
    content: String,
    attachments: List<Map<String, Any>> = emptyList(),
    reasoningEffort: String = "none"
): Map<String, Any> = linkedMapOf(
    "session_id" to sessionId,
    "message" to content,
    "content" to content,
    "sender" to "web_user",
    "attachments" to attachments,
    "reasoning_effort" to reasoningEffort
)

/** 解析服务端 `exec_confirm_request` 事件。缺少 request_id 时拒绝创建请求。 */
internal fun parseExecConfirmationPayload(raw: Any?): ExecConfirmationRequest? {
    if (raw == null) return null
    return try {
        val root = JsonParser.parseString(raw.toString())
        if (!root.isJsonObject) return null
        val obj = root.asJsonObject
        val requestId = obj.get("request_id")
            ?.takeUnless { it.isJsonNull }
            ?.asString
            .orEmpty()
        if (requestId.isBlank()) return null
        ExecConfirmationRequest(
            requestId = requestId,
            command = obj.get("command")?.takeUnless { it.isJsonNull }?.asString.orEmpty(),
            mainCommand = obj.get("main_command")
                ?.takeUnless { it.isJsonNull }
                ?.asString
                .orEmpty(),
            message = obj.get("message")?.takeUnless { it.isJsonNull }?.asString.orEmpty(),
            sessionId = obj.get("session_id")?.takeUnless { it.isJsonNull }?.asString.orEmpty()
        )
    } catch (_: Exception) {
        null
    }
}

/** 解析服务端 `session_renamed` 事件，兼容 name/new_name 两种标题字段。 */
internal fun parseSessionRenamedPayload(raw: Any?): RealtimeEvent.SessionRenamed? {
    if (raw == null) return null
    return try {
        val root = JsonParser.parseString(raw.toString())
        if (!root.isJsonObject) return null
        val obj = root.asJsonObject
        val sessionId = obj.stringOrNull("session_id")
            ?: obj.stringOrNull("conversation_id")
            ?: return null
        val newName = obj.stringOrNull("name")
            ?: obj.stringOrNull("new_name")
            ?: return null
        RealtimeEvent.SessionRenamed(sessionId, newName)
    } catch (_: Exception) {
        null
    }
}

/** Socket.IO 连接状态 */
enum class SocketState { Disconnected, Connecting, Connected, Error }

/**
 * 实时消息事件：AI 回复推送或流式分片。
 */
sealed class RealtimeEvent {
    /** 新消息推送（完整 AI 回复或用户消息回显） */
    data class NewMessage(
        val message: Message,
        val sessionId: String? = message.sessionId,
        val completesForeground: Boolean = true
    ) : RealtimeEvent()
    /** AI 流式开始 */
    data class StreamStart(val sessionId: String?) : RealtimeEvent()
    /** AI 流式分片 */
    data class StreamChunk(val chunk: String, val sessionId: String? = null) : RealtimeEvent()
    /** AI 思考/推理内容流式分片 */
    data class ReasoningChunk(val chunk: String, val sessionId: String? = null) : RealtimeEvent()
    /** AI 流式结束（通常已生成完整消息，可刷新列表） */
    data class StreamEnd(
        val sessionId: String?,
        val completesForeground: Boolean = true
    ) : RealtimeEvent()
    /** 非流式完整 AI 响应 */
    data class AiResponse(
        val message: Message?,
        val sessionId: String? = message?.sessionId,
        val completesForeground: Boolean = true
    ) : RealtimeEvent()
    /** 消息被过滤 */
    data class Filtered(
        val message: String?,
        val sessionId: String? = null,
        val completesForeground: Boolean = true
    ) : RealtimeEvent()
    /** 剧情选项推送（AI 回复完成后服务端推送新选项） */
    data class PlotChoices(
        val choices: com.google.gson.JsonElement,
        val sessionId: String? = null
    ) : RealtimeEvent()
    /** 剧情选项后处理失败：主回复已完成，仅结束选项加载态并提示用户，不触发整轮回复错误流程。 */
    data class PlotChoicesFailed(
        val message: String,
        val sessionId: String? = null
    ) : RealtimeEvent()
    /** 错误 */
    data class Error(
        val message: String,
        val sessionId: String? = null,
        val completesForeground: Boolean = true
    ) : RealtimeEvent()
    /**
     * 本地模式 AI 流式结束时的 token 用量（input/output/total）
     * @param cachedInputTokens 命中缓存的输入 token（缓存命中率分子）
     * @param cacheWriteTokens 写入缓存的输入 token（Anthropic cache_creation）
     * @param model 实际请求的模型标识（LocalAiModelEntity.model，如 gpt-4o）
     * @param modelDisplayName 用户配置的模型名称（LocalAiModelEntity.name），用于 Token 记录展示
     */
    data class Usage(
        val inputTokens: Int,
        val outputTokens: Int,
        val model: String? = null,
        val modelDisplayName: String? = null,
        val cachedInputTokens: Int = 0,
        val cacheWriteTokens: Int = 0,
        val cacheReported: Boolean = false,
        val modelId: String? = null
    ) : RealtimeEvent()
    /** AI 请求执行非白名单命令，等待用户授权。 */
    data class ExecConfirmationRequired(val request: ExecConfirmationRequest) : RealtimeEvent()
    /** 命令授权结果已由服务端接收。 */
    data class ExecConfirmationResolved(val sessionId: String?, val approved: Boolean) : RealtimeEvent()
    /**
     * 进度卡片更新（agent 模式专用）。
     * - 远程模式：服务端通过 new_message 事件推送 type=thinking_card 的 Message，转换后发出
     * - 本地模式：LocalPipelineCallbacks 的 ProgressReporter 回调直接构造发出
     */
    data class ThinkingCardUpdate(
        val card: com.nekobot.app.data.model.ThinkingCard,
        val sessionId: String? = null
    ) : RealtimeEvent()
    /**
     * Agent 会话上下文压缩状态，仅本地管线发出。
     *
     * [anchorContent] 是触发压缩的消息正文（前缀）：界面把"正在压缩"提示锚定到
     * 那条消息下方，而不是固定贴在列表末尾。
     */
    data class ContextCompressionStatus(
        val sessionId: String,
        val inProgress: Boolean,
        val compressed: Boolean = false,
        val anchorContent: String = "",
        val memorySummarizing: Boolean = false
    ) : RealtimeEvent()
    /**
     * Hook 触发通知（成就式弹窗）。
     * - 远程模式：服务端通过 `hook_notification` Socket.IO 事件推送
     * - 本地模式：HookExecutor 在 hook 执行成功后构造发出
     */
    data class HookNotificationEvent(val notification: HookNotification) : RealtimeEvent()
    /**
     * 会话已自动重命名（本地 SessionNameGenerator 或远程 session_renamed 触发）。
     * UI 收到后刷新当前会话显示的标题。
     */
    data class SessionRenamed(val sessionId: String, val newName: String) : RealtimeEvent()
    /** 一轮可见回复已经全部完成；自动命名等后台收尾不再占用聊天发送状态。 */
    data class ForegroundComplete(val sessionId: String) : RealtimeEvent()
    /** 本地标题总结后处理已结束；TTS 必须等到此事件后才能启动，避免争用模型请求。 */
    data class ReplyPostProcessed(val sessionId: String, val contents: List<String>) : RealtimeEvent()
    /**
     * Agent 任务列表更新（todo_write 工具触发，仅本地管线发出）。
     * UI 在输入框上方渲染可折叠任务面板，并随事件实时刷新进度。
     */
    data class AgentTodosUpdated(
        val sessionId: String,
        val todos: List<com.nekobot.app.data.model.AgentTodo>
    ) : RealtimeEvent()
    /**
     * Agent 会话目标更新（/goal 命令触发，仅本地管线发出）。
     * UI 在输入框上方渲染目标横幅；goal 为 null 表示目标已清除。
     */
    data class AgentGoalUpdated(
        val sessionId: String,
        val goal: String?
    ) : RealtimeEvent()
    /**
     * Agent 规格任务更新（/spec 命令触发，仅本地管线发出）。
     * UI 在输入框上方渲染规格状态横幅；spec 为 null 表示任务已结束。
     */
    data class AgentSpecUpdated(
        val sessionId: String,
        val spec: com.nekobot.app.data.model.AgentSessionSpec?
    ) : RealtimeEvent()
    /**
     * ask_user_question 提问请求（仅本地管线发出）。
     * AI 调用提问工具后管线挂起等待，UI 弹窗收集用户回答后经
     * LocalRepository.respondToAskUserQuestion 回填工具结果。
     */
    data class AskUserQuestionRequired(
        val request: com.nekobot.app.data.local.ai.AskUserQuestionRequest
    ) : RealtimeEvent()
    /**
     * 第三方插件安装确认请求（仅本地 Agent 管线发出）。
     * Agent 通过 plugin_use install_zip 安装工作区插件时挂起等待，UI 弹出现有的
     * 第三方插件同意弹窗（协议 + 权限勾选），用户确认后经
     * LocalRepository.respondToPluginInstallConfirmation 回填结果；YOLO 不能跳过。
     */
    data class PluginInstallConfirmationRequired(
        val request: com.nekobot.app.data.local.ai.PluginInstallConfirmationRequest
    ) : RealtimeEvent()
    /**
     * 自动技能沉淀状态（仅本地 Agent 管线发出）。
     * UI 渲染与"上下文压缩"同形态的内联提示并锚定到触发它的回复下方：
     * RUNNING 显示"正在总结技能"，DONE 显示刚落库的技能名并持久保留。
     */
    data class AutoSkillDistillStatus(
        val notice: com.nekobot.app.data.local.ai.AgentSkillNotice
    ) : RealtimeEvent()
    /**
     * 自动长期记忆状态（仅本地 Agent 管线发出）。
     * 与自动技能沉淀提示同形态：RUNNING 显示"正在整理长期记忆"，
     * DONE 显示本轮的改动条数并持久保留。
     */
    data class AutoMemoryStatus(
        val notice: com.nekobot.app.data.local.ai.AgentMemoryNotice
    ) : RealtimeEvent()
    /**
     * 模型请求的自动恢复提示（仅本地模式发出）。
     *
     * - [RecoveryKind.FAILOVER]：当前模型请求失败，已按故障转移队列换到下一个模型；
     * - [RecoveryKind.RETRY]：服务商拒绝请求（如 400），已改用兼容参数重发一次。
     *
     * 聊天界面收到后弹 toast，让用户知道本轮回复并非首选模型一次成功给出。
     */
    data class ModelRecovery(
        val kind: RecoveryKind,
        val retriedModel: String? = null,
        val activeModel: String? = null
    ) : RealtimeEvent() {
        enum class RecoveryKind { FAILOVER, RETRY }
    }
}

/** 返回事件所属会话；远程聊天使用它做严格隔离，避免全局 SharedFlow 串到其他页面。 */
fun RealtimeEvent.targetSessionId(): String? = when (this) {
    is RealtimeEvent.NewMessage -> sessionId
    is RealtimeEvent.StreamStart -> sessionId
    is RealtimeEvent.StreamChunk -> sessionId
    is RealtimeEvent.ReasoningChunk -> sessionId
    is RealtimeEvent.StreamEnd -> sessionId
    is RealtimeEvent.AiResponse -> sessionId
    is RealtimeEvent.Filtered -> sessionId
    is RealtimeEvent.PlotChoices -> sessionId
    is RealtimeEvent.PlotChoicesFailed -> sessionId
    is RealtimeEvent.Error -> sessionId
    is RealtimeEvent.ExecConfirmationRequired -> request.sessionId
    is RealtimeEvent.ExecConfirmationResolved -> sessionId
    is RealtimeEvent.ThinkingCardUpdate -> sessionId
    is RealtimeEvent.ContextCompressionStatus -> sessionId
    is RealtimeEvent.HookNotificationEvent -> notification.conversationId
    is RealtimeEvent.SessionRenamed -> sessionId
    is RealtimeEvent.ForegroundComplete -> sessionId
    is RealtimeEvent.ReplyPostProcessed -> sessionId
    is RealtimeEvent.AgentTodosUpdated -> sessionId
    is RealtimeEvent.AgentGoalUpdated -> sessionId
    is RealtimeEvent.AgentSpecUpdated -> sessionId
    is RealtimeEvent.AskUserQuestionRequired -> request.sessionId
    is RealtimeEvent.PluginInstallConfirmationRequired -> request.sessionId
    is RealtimeEvent.AutoSkillDistillStatus -> notice.sessionId
    is RealtimeEvent.AutoMemoryStatus -> notice.sessionId
    is RealtimeEvent.ModelRecovery -> null
    is RealtimeEvent.Usage -> null
}

/**
 * Socket.IO 客户端：负责实时通信。
 * NekoBot 后端通过 Socket.IO 推送 AI 流式分片与完整消息，
 * 客户端必须 join_session 加入会话 room 才能收到对应会话的消息事件。
 */
class SocketManager(private val prefs: PrefsManager) {

    private val gson = Gson()
    private var socket: Socket? = null

    private val _state = MutableStateFlow(SocketState.Disconnected)
    val state: StateFlow<SocketState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<RealtimeEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<RealtimeEvent> = _events.asSharedFlow()

    /**
     * 发布一条实时事件，顺带登记该会话的运行阶段。
     *
     * 服务器模式的生成由服务端驱动，客户端只接收事件；首页模式卡在没打开聊天页时
     * 也要显示「思考中 / 调用工具」，因此在这里统一埋点（对齐本地模式的
     * [com.nekobot.app.data.local.ai.ActivityTrackingReporter]）。
     */
    private fun emitEvent(event: RealtimeEvent) {
        trackSessionActivity(event)
        _events.tryEmit(event)
    }

    private fun trackSessionActivity(event: RealtimeEvent) {
        when (event) {
            is RealtimeEvent.ThinkingCardUpdate -> {
                val card = event.card
                // 完成态的卡片是收尾快照，不再代表任何进行中的阶段
                if (!card.isAgent || card.isComplete) return
                SessionActivityBus.publish(
                    sessionId = event.sessionId,
                    phase = sessionActivityFromProgressCard(card),
                    toolName = sessionActivityToolFromProgressCard(card)
                )
            }
            is RealtimeEvent.StreamStart -> SessionActivityBus.onThinking(event.sessionId)
            is RealtimeEvent.StreamChunk -> SessionActivityBus.onThinking(event.sessionId)
            is RealtimeEvent.ReasoningChunk -> SessionActivityBus.onThinking(event.sessionId)
            is RealtimeEvent.ExecConfirmationRequired ->
                SessionActivityBus.onWaiting(event.request.sessionId)
            // 授权结果回来后，会话继续跑下一轮：回到思考阶段
            is RealtimeEvent.ExecConfirmationResolved ->
                SessionActivityBus.onThinking(event.sessionId)
            else -> Unit
        }
    }

    /** 当前已 join 的会话 id */
    @Volatile
    private var joinedSessionId: String? = null

    private val baseUrl: String get() = prefs.serverUrl

    /** 建立连接（若已连接则忽略）。 */
    fun connect() {
        if (socket?.connected() == true) return
        val token = prefs.token ?: run {
            _state.value = SocketState.Error
            return
        }
        _state.value = SocketState.Connecting
        try {
            // 与 Web 端 nbot-shared.js 保持一致：
            //   path: '/socket.io', transports: ['websocket','polling'], auth: { token }
            val uri = baseUrl.trimEnd('/')
            require(uri.startsWith("https://", ignoreCase = true)) {
                "Only HTTPS server URLs are supported"
            }
            val options = IO.Options.builder()
                .setPath("/socket.io")
                .setTransports(arrayOf(WebSocket.NAME, "polling"))
                .setAuth(mapOf("token" to token))
                .setTimeout(45000)
                .setForceNew(true)
                .setReconnection(true)
                .setReconnectionDelay(1000)
                .setReconnectionDelayMax(10000)
                .setReconnectionAttempts(Int.MAX_VALUE)
                .build()
            val s = IO.socket(uri, options)
            registerListeners(s)
            socket = s
            s.connect()
        } catch (e: Exception) {
            _state.value = SocketState.Error
        }
    }

    private fun registerListeners(s: Socket) {
        s.on(Socket.EVENT_CONNECT) {
            android.util.Log.i("NekoSocket", "Connected to $baseUrl")
            _state.value = SocketState.Connected
            // 重连后自动重新加入会话 room
            joinedSessionId?.let { joinSession(it) }
        }
        s.on(Socket.EVENT_DISCONNECT) {
            android.util.Log.w("NekoSocket", "Disconnected")
            _state.value = SocketState.Disconnected
        }
        s.on(Socket.EVENT_CONNECT_ERROR) { args ->
            val msg = args.firstOrNull()?.toString() ?: "unknown"
            android.util.Log.e("NekoSocket", "Connect error: $msg")
            _state.value = SocketState.Error
        }

        // 新消息推送
        s.on("new_message") { args -> handleNewMessage(args) }
        // 非流式完整 AI 响应
        s.on("ai_response") { args -> handleAiResponse(args) }
        // 流式
        s.on("ai_stream_start") { args -> handleStreamStart(args) }
        s.on("ai_stream_chunk") { args -> handleStreamChunk(args) }
        s.on("ai_thinking_chunk") { args -> handleReasoningChunk(args) }
        s.on("ai_reasoning_chunk") { args -> handleReasoningChunk(args) }
        s.on("thinking_chunk") { args -> handleReasoningChunk(args) }
        s.on("ai_stream_end") { args -> handleStreamEnd(args) }
        // 消息被过滤
        s.on("message_filtered") { args -> handleFiltered(args) }
        // 剧情选项推送
        s.on("plot_choices") { args -> handlePlotChoices(args) }
        // Agent 非白名单命令授权
        s.on("exec_confirm_request") { args -> handleExecConfirmationRequest(args) }
        s.on("exec_confirm_result") { args -> handleExecConfirmationResult(args) }
        // Hook 触发通知（聊天界面成就式弹窗）
        s.on("hook_notification") { args -> handleHookNotification(args) }
        // 会话标题自动总结完成
        s.on("session_renamed") { args -> handleSessionRenamed(args) }
        // 通用错误
        s.on("error") { args ->
            val raw = args.firstOrNull()
            val msg = extractMessageText(raw) ?: "Socket 错误"
            val sessionId = extractSessionId(raw) ?: joinedSessionId
            emitEvent(RealtimeEvent.Error(msg, sessionId))
        }
    }

    /** 加入会话 room，接收该会话的实时消息推送。 */
    fun joinSession(sessionId: String) {
        val s = socket
        val previousSessionId = joinedSessionId
        joinedSessionId = sessionId
        if (s == null || !s.connected()) {
            // 未连接则先连接，connect 成功后会自动 join
            android.util.Log.w("NekoSocket", "joinSession called but socket not connected, will connect first")
            connect()
            return
        }
        if (!previousSessionId.isNullOrBlank() && previousSessionId != sessionId) {
            android.util.Log.i("NekoSocket", "Leaving previous room: $previousSessionId")
            // 后端 leave_session 无参数，并根据当前 Socket SID 找到已登记的 room。
            s.emit("leave_session")
        }
        android.util.Log.i("NekoSocket", "Joining room: $sessionId")
        s.emit("join_session", JSONObject(mapOf("session_id" to sessionId)))
    }

    /** 离开会话 room。 */
    fun leaveSession(sessionId: String) {
        if (joinedSessionId != sessionId) return
        joinedSessionId = null
        // 服务端根据当前 Socket SID 查找 room，leave_session 处理器不接收参数。
        socket?.emit("leave_session")
    }

    /**
     * 通过 Socket.IO 发送消息（主聊天入口），触发 AI 生成。
     * 这是 Web 端的聊天方式，服务端会推送 ai_stream_* / new_message。
     */
    fun sendMessage(
        sessionId: String,
        content: String,
        attachments: List<Map<String, Any>> = emptyList(),
        reasoningEffort: com.nekobot.app.data.model.ReasoningEffort = com.nekobot.app.data.model.ReasoningEffort.NONE
    ) {
        val payload = JSONObject(
            gson.toJson(buildChatMessagePayload(sessionId, content, attachments, reasoningEffort.wireValue))
        )
        socket?.emit("send_message", payload)
    }

    /**
     * 回传命令授权结果。
     *
     * @return Socket 已连接且事件已提交时返回 true。
     */
    fun respondToExecConfirmation(
        requestId: String,
        authorization: ExecAuthorization,
        sessionId: String
    ): Boolean {
        val s = socket?.takeIf { it.connected() } ?: return false
        val payload = JSONObject(
            buildExecConfirmationPayload(requestId, authorization, sessionId)
        )
        s.emit("confirm_exec", payload)
        com.nekobot.app.data.local.ai.AgentAttentionCenter.resolveExecAuthorization(sessionId)
        return true
    }

    /** 断开连接。 */
    fun disconnect() {
        joinedSessionId = null
        socket?.disconnect()
        socket = null
        _state.value = SocketState.Disconnected
    }

    // ============== 事件解析 ==============

    private fun handleNewMessage(args: Array<Any>) {
        val payload = parseRealtimeMessageEnvelope(
            gson,
            args.firstOrNull(),
            fallbackSessionId = joinedSessionId
        ) ?: return
        val msg = payload.message
        // 服务端推送的 thinking_card 消息单独路由到 ThinkingCardUpdate 事件，
        // 避免被当作普通 NewMessage 渲染到聊天列表
        if (msg.isThinkingCard) {
            val card = com.nekobot.app.data.model.ThinkingCard(
                id = msg.id ?: java.util.UUID.randomUUID().toString(),
                content = msg.content.orEmpty(),
                steps = msg.steps ?: emptyList(),
                isComplete = msg.isComplete == true,
                isAgent = msg.isAgent == true,
                timestamp = com.nekobot.app.data.local.LocalRepository.nowIsoStatic(),
                parentMessageId = msg.parentMessageId
            )
            emitEvent(RealtimeEvent.ThinkingCardUpdate(card, payload.sessionId))
            return
        }
        emitEvent(RealtimeEvent.NewMessage(msg, payload.sessionId))
    }

    private fun handleAiResponse(args: Array<Any>) {
        val payload = parseRealtimeMessageEnvelope(
            gson,
            args.firstOrNull(),
            fallbackSessionId = joinedSessionId
        )
        emitEvent(RealtimeEvent.AiResponse(payload?.message, payload?.sessionId ?: joinedSessionId))
    }

    private fun handleStreamStart(args: Array<Any>) {
        val raw = args.firstOrNull()
        val sid = extractSessionId(raw) ?: joinedSessionId
        emitEvent(RealtimeEvent.StreamStart(sid))
        extractReasoningText(raw)?.takeIf(String::isNotBlank)?.let {
            emitEvent(RealtimeEvent.ReasoningChunk(it, sid))
        }
    }

    private fun handleStreamChunk(args: Array<Any>) {
        val raw = args.firstOrNull()
        val chunk = extractChunk(raw) ?: return
        val sid = extractSessionId(raw) ?: joinedSessionId
        emitEvent(RealtimeEvent.StreamChunk(chunk, sid))
    }

    private fun handleReasoningChunk(args: Array<Any>) {
        val raw = args.firstOrNull()
        val sid = extractSessionId(raw) ?: joinedSessionId
        val chunk = extractReasoningText(raw) ?: return
        emitEvent(RealtimeEvent.ReasoningChunk(chunk, sid))
    }

    private fun handleStreamEnd(args: Array<Any>) {
        val sid = extractSessionId(args.firstOrNull()) ?: joinedSessionId
        emitEvent(RealtimeEvent.StreamEnd(sid))
    }

    private fun handleSessionRenamed(args: Array<Any>) {
        parseSessionRenamedPayload(args.firstOrNull())?.let(::emitEvent)
    }

    private fun handleFiltered(args: Array<Any>) {
        val raw = args.firstOrNull()
        val msg = extractMessageText(raw)
        val sid = extractSessionId(raw) ?: joinedSessionId
        emitEvent(RealtimeEvent.Filtered(msg, sid))
    }

    private fun handlePlotChoices(args: Array<Any>) {
        val raw = args.firstOrNull() ?: return
        val el = try { JsonParser.parseString(raw.toString()) } catch (_: Exception) { return }
        val sid = extractSessionId(raw) ?: joinedSessionId
        emitEvent(RealtimeEvent.PlotChoices(el, sid))
    }

    private fun handleExecConfirmationRequest(args: Array<Any>) {
        val request = parseExecConfirmationPayload(args.firstOrNull()) ?: return
        emitEvent(RealtimeEvent.ExecConfirmationRequired(request))
        // 用户不在该会话（含应用在后台）时由等待中心发系统通知
        com.nekobot.app.data.local.ai.AgentAttentionCenter.registerExecAuthorization(request)
    }

    private fun handleExecConfirmationResult(args: Array<Any>) {
        val raw = args.firstOrNull() ?: return
        try {
            val root = JsonParser.parseString(raw.toString())
            if (!root.isJsonObject) return
            val obj = root.asJsonObject
            val sessionId = obj.get("session_id")
                ?.takeUnless { it.isJsonNull }
                ?.asString
            val approved = obj.get("approved")
                ?.takeUnless { it.isJsonNull }
                ?.asBoolean == true
            emitEvent(RealtimeEvent.ExecConfirmationResolved(sessionId, approved))
            sessionId?.takeIf { it.isNotBlank() }?.let {
                com.nekobot.app.data.local.ai.AgentAttentionCenter.resolveExecAuthorization(it)
            }
        } catch (_: Exception) {
            // 无效结果事件不应影响聊天状态
        }
    }

    /** 解析服务端 `hook_notification` 事件，转换为 HookNotification 推送到 UI。 */
    private fun handleHookNotification(args: Array<Any>) {
        val raw = args.firstOrNull() ?: return
        try {
            val root = JsonParser.parseString(raw.toString())
            if (!root.isJsonObject) return
            val obj = root.asJsonObject
            val notif = HookNotification(
                hookId = obj.get("hook_id")?.takeUnless { it.isJsonNull }?.asString,
                hookName = obj.get("hook_name")?.takeUnless { it.isJsonNull }?.asString.orEmpty(),
                eventType = obj.get("event_type")?.takeUnless { it.isJsonNull }?.asString.orEmpty(),
                conversationId = obj.get("conversation_id")?.takeUnless { it.isJsonNull }?.asString,
                status = obj.get("status")?.takeUnless { it.isJsonNull }?.asString ?: "success",
                displayMessage = obj.get("display_message")?.takeUnless { it.isJsonNull }?.asString
                    ?: obj.get("message")?.takeUnless { it.isJsonNull }?.asString
                    ?: obj.get("hook_name")?.takeUnless { it.isJsonNull }?.asString.orEmpty()
            )
            emitEvent(RealtimeEvent.HookNotificationEvent(notif))
        } catch (_: Exception) {
            // hook 通知解析失败不应影响聊天流程
        }
    }

    private fun extractSessionId(raw: Any?): String? {
        if (raw == null) return null
        return try {
            val root = JsonParser.parseString(raw.toString())
            if (!root.isJsonObject) return null
            val obj = root.asJsonObject
            obj.stringOrNull("session_id")
                ?: obj.stringOrNull("conversation_id")
                ?: obj.stringOrNull("sessionId")
                ?: obj.get("message")
                    ?.takeIf { it.isJsonObject }
                    ?.asJsonObject
                    .let { message ->
                        message.stringOrNull("session_id")
                            ?: message.stringOrNull("conversation_id")
                            ?: message.stringOrNull("sessionId")
                    }
        } catch (_: Exception) {
            null
        }
    }

    private fun extractMessageText(raw: Any?): String? {
        if (raw == null) return null
        return try {
            val root = JsonParser.parseString(raw.toString())
            if (root.isJsonObject) {
                root.asJsonObject.stringOrNull("message")
                    ?: root.asJsonObject.stringOrNull("error")
                    ?: raw.toString()
            } else if (root.isJsonPrimitive) {
                root.asString
            } else {
                raw.toString()
            }
        } catch (_: Exception) {
            raw.toString()
        }
    }

    private fun extractChunk(raw: Any?): String? {
        if (raw == null) return null
        return try {
            val s = raw.toString()
            val el = JsonParser.parseString(s)
            when {
                el.isJsonObject -> {
                    val obj = el.asJsonObject
                    obj.get("chunk")?.asString
                        ?: obj.get("content")?.asString
                        ?: obj.get("text")?.asString
                        ?: obj.get("delta")?.asString
                        ?: s
                }
                el.isJsonPrimitive -> el.asString
                else -> s
            }
        } catch (e: Exception) {
            raw.toString()
        }
    }

    private fun extractReasoningText(raw: Any?): String? {
        if (raw == null) return null
        return try {
            val element = JsonParser.parseString(raw.toString())
            if (element.isJsonPrimitive) return element.asString
            if (!element.isJsonObject) return null
            val obj = element.asJsonObject
            listOf("reasoning_content", "thinking_content", "reasoning", "thinking", "chunk", "delta")
                .firstNotNullOfOrNull { key ->
                    obj.get(key)?.takeIf { it.isJsonPrimitive && !it.isJsonNull }?.asString
                }
        } catch (_: Exception) {
            null
        }
    }
}
