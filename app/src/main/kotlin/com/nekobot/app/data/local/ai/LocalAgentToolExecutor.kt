package com.nekobot.app.data.local.ai

import com.nekobot.app.data.local.ProjectFileHistory

import com.google.gson.Gson
import com.nekobot.app.ServiceContainer
import com.nekobot.app.data.local.LocalImageResult
import com.nekobot.app.data.local.WorkspaceGitDiff
import com.nekobot.app.data.local.saveLimitedDownload
import com.nekobot.app.data.local.db.BuiltinTools
import com.nekobot.app.data.repository.Resource
import com.nekobot.app.data.model.GitDiffSummary
import com.nekobot.app.data.remote.ExecAuthorization
import com.nekobot.app.data.remote.ExecConfirmationRequest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

internal val localExecutableToolIds = setOf(
    "get_weather",
    "search_web",
    "browser_use",
    "plugin_use",
    "get_date_time",
    "tool_search",
    "agent_evidence_read",
    "todo_write",
    "todo_read",
    "ask_user_question",
    "request_environment_variables",
    "http_get",
    "web_fetch",
    "grep",
    "glob",
    "exec_command",
    "shell_job",
    "file_read",
    "file_write",
    "file_edit",
    "read_image",
    "download_file",
    "send_message",
    "list_stickers",
    "send_sticker",
    "view_sticker",
    "get_session_thinking_history",
    "understand_image",
    "generate_image",
    "workspace_create_file",
    "workspace_read_file",
    "workspace_edit_file",
    "workspace_delete_file",
    "workspace_list_files",
    "workspace_send_file",
    "workspace_parse_file",
    "workspace_extract_epub",
    "workspace_file_info",
    "agent_memory_read",
    "agent_memory_update",
    "agent_recall_search",
    "agent_history_search",
    "agent_history_read",
    "android_device_info",
    "android_battery_status",
    "android_clipboard_read",
    "android_clipboard_write",
    "android_open_url",
    "android_list_apps",
    "android_open_app",
    "android_open_settings",
    "android_create_calendar_event",
    "android_set_alarm",
    "android_volume",
    "android_accessibility_status",
    "android_help",
    "android_ui_tree",
    "android_ui_click",
    "android_ui_set_text",
    "android_ui_scroll",
    "android_ui_tap",
    "android_ui_swipe",
    "android_ui_ime_action",
    "android_ui_paste",
    "android_wait_for_idle",
    "android_global_action",
    "android_screenshot",
    "android_step",
    "android_notifications",
    "android_notification_action",
    "android_media_control"
)

internal val localSkillToolIds = setOf(
    "skill_list",
    "skill_view",
    "skill_read",
    "skill_get_info"
)

/** 将本地真正可执行的内置工具转换为 OpenAI function-calling 定义。 */
internal fun buildLocalAgentToolDefinitions(recallEnabled: Boolean = false): List<Map<String, Any>> {
    val gson = Gson()
    // 描述里的字符数不再写死：统一由「设置 → Agent 设置 → 工具输出截断字符数」决定，
    // 这里把当前生效值注入定义，避免模型按已经过时的数字行动。
    val outputLimit = AgentToolLimits.toolOutputChars()
    // 回查工具的定义只随 recallEnabled 注入（见下方 append），这里必须排除 BuiltinTools 里的同名定义，
    // 否则未开启长期记忆的会话也会看到并调用它们。
    val builtins = BuiltinTools.all
        .filter { it.enabled && it.id in localExecutableToolIds && it.id !in agentRecallToolIds }
        .map { spec ->
            @Suppress("UNCHECKED_CAST")
            val parsed = runCatching {
                gson.fromJson(spec.parametersJson, Map::class.java) as Map<String, Any>
            }.getOrDefault(mapOf("type" to "object", "properties" to emptyMap<String, Any>()))
            val capped = spec.id in maxCharsToolIds
            val parameters = if (capped) patchMaxCharsDescription(parsed, outputLimit) else parsed
            val description = if (capped) {
                spec.description + "（当前工具输出上限：$outputLimit 字符，可在设置 → Agent 设置中调整）"
            } else {
                spec.description
            }
            mapOf(
                "type" to "function",
                "function" to mapOf(
                    "name" to spec.id,
                    "description" to description,
                    "parameters" to parameters
                )
            )
        }
    return if (recallEnabled) builtins + buildAgentRecallToolDefinitions() else builtins
}

/** 接受 `max_chars` 参数的工具：这些工具的长度上限统一由设置决定。 */
private val maxCharsToolIds = setOf(
    "file_read",
    "workspace_read_file",
    "workspace_parse_file",
    "web_fetch",
    "browser_use",
    "plugin_use",
)

/** 把 `max_chars` 的描述改写为当前生效上限，保证模型看到的数字与实现一致。 */
private fun patchMaxCharsDescription(parameters: Map<String, Any>, limit: Int): Map<String, Any> {
    @Suppress("UNCHECKED_CAST")
    val properties = parameters["properties"] as? Map<String, Any> ?: return parameters
    @Suppress("UNCHECKED_CAST")
    val maxChars = properties["max_chars"] as? Map<String, Any> ?: return parameters
    val patched = maxChars + ("description" to
        "返回的最大字符数；只能小于等于当前上限 $limit —— 缺省或传 0 都按 $limit 处理，传更大的值无效")
    return parameters + ("properties" to (properties + ("max_chars" to patched)))
}

/** 与原仓库 skills_tools.py 对齐的只读 Skill 工具。 */
internal fun buildLocalSkillToolDefinitions(): List<Map<String, Any>> {
    fun definition(name: String, description: String, parameters: Map<String, Any>): Map<String, Any> =
        mapOf(
            "type" to "function",
            "function" to mapOf(
                "name" to name,
                "description" to description,
                "parameters" to parameters
            )
        )

    val emptyParameters = mapOf(
        "type" to "object",
        "properties" to emptyMap<String, Any>()
    )
    val skillNameParameters = mapOf(
        "type" to "object",
        "properties" to mapOf(
            "skill_name" to mapOf("type" to "string", "description" to "Skill 名称或别名")
        ),
        "required" to listOf("skill_name")
    )
    return listOf(
        definition("skill_list", "列出当前已启用的 Skills 及其文件数量。", emptyParameters),
        definition("skill_view", "查看指定 Skill 的文件结构和来源。", skillNameParameters),
        definition(
            "skill_read",
            "读取指定 Skill 中的文本文件。执行技能前应先读取 SKILL.md。",
            mapOf(
                "type" to "object",
                "properties" to mapOf(
                    "skill_name" to mapOf("type" to "string", "description" to "Skill 名称或别名"),
                    "file_path" to mapOf("type" to "string", "description" to "相对路径，如 SKILL.md、reference.md、scripts/main.py"),
                    "start_line" to mapOf("type" to "integer", "description" to "起始行，从 1 开始"),
                    "end_line" to mapOf("type" to "integer", "description" to "结束行，包含该行")
                ),
                "required" to listOf("skill_name", "file_path")
            )
        ),
        definition("skill_get_info", "获取本地 Skills 存储规范和统计信息。", emptyParameters)
    )
}

/** 任务列表上限：避免 AI 生成超长列表刷屏 */
internal const val AGENT_MAX_TODO_ITEMS = 50

/** 单条任务内容长度上限 */
internal const val AGENT_MAX_TODO_CONTENT_LENGTH = 200

/** todo_write 参数解析结果。 */
internal sealed interface AgentTodoWriteResult {
    /** 解析成功（空列表也算成功，语义为清空清单）。 */
    data class Ok(val todos: List<com.nekobot.app.data.model.AgentTodo>) : AgentTodoWriteResult

    /** 参数非法，[error] 为给模型的提示。 */
    data class Invalid(val error: String) : AgentTodoWriteResult
}

/**
 * 解析 todo_write 的 todos 参数（全量替换语义）。
 *
 * 参考 Claude Code / opencode 的 todowrite：AI 每次传入完整列表，
 * 无效项被丢弃，非法 status/priority 归一化为默认值。主会话与子代理共用。
 */
internal fun parseAgentTodoWrites(rawTodos: Any?): AgentTodoWriteResult {
    val rawList = rawTodos as? List<*>
        ?: return AgentTodoWriteResult.Invalid("todos 必须是任务数组")
    if (rawList.isEmpty()) return AgentTodoWriteResult.Ok(emptyList())
    if (rawList.size > AGENT_MAX_TODO_ITEMS) {
        return AgentTodoWriteResult.Invalid("任务数量过多（最多 $AGENT_MAX_TODO_ITEMS 项），请拆分或精简")
    }
    val todos = rawList.mapIndexedNotNull { index, item ->
        val map = (item as? Map<*, *>) ?: return@mapIndexedNotNull null
        val content = map["content"]?.toString()?.trim().orEmpty()
        if (content.isEmpty()) return@mapIndexedNotNull null
        com.nekobot.app.data.model.AgentTodo(
            id = map["id"]?.toString()?.takeIf(String::isNotBlank)
                ?: "todo_${index + 1}",
            content = content.take(AGENT_MAX_TODO_CONTENT_LENGTH),
            status = com.nekobot.app.data.model.AgentTodo.normalizeStatus(
                map["status"]?.toString()
            ),
            priority = com.nekobot.app.data.model.AgentTodo.normalizePriority(
                map["priority"]?.toString()
            )
        )
    }
    if (todos.isEmpty()) return AgentTodoWriteResult.Invalid("任务列表为空：每项必须包含非空 content")
    return AgentTodoWriteResult.Ok(todos)
}

/**
 * 组装 todo_read 的返回：清单正文（[ ]/[~]/[x]/[-] 前缀）+ 结构化 items。
 *
 * [scopeLabel] 标明清单归属（主会话传"当前会话"，子代理传"当前子代理"），
 * 让两个链路的空态与标题文案保持一致。
 */
internal fun formatAgentTodoRead(
    todos: List<com.nekobot.app.data.model.AgentTodo>,
    scopeLabel: String = "当前会话"
): Map<String, Any> {
    if (todos.isEmpty()) {
        return mapOf(
            "success" to true,
            "content" to "${scopeLabel}没有任何任务条目。需要多步骤工作流时先用 todo_write 建立任务列表。",
            "count" to 0,
            "items" to emptyList<Map<String, Any>>()
        )
    }
    val items = todos.map { todo ->
        mapOf(
            "content" to todo.content,
            "status" to todo.status,
            "priority" to todo.priority
        )
    }
    val mark = mapOf(
        com.nekobot.app.data.model.AgentTodo.STATUS_PENDING to "[ ]",
        com.nekobot.app.data.model.AgentTodo.STATUS_IN_PROGRESS to "[~]",
        com.nekobot.app.data.model.AgentTodo.STATUS_COMPLETED to "[x]",
        com.nekobot.app.data.model.AgentTodo.STATUS_CANCELLED to "[-]"
    )
    val activeCount = todos.count {
        it.status != com.nekobot.app.data.model.AgentTodo.STATUS_COMPLETED &&
            it.status != com.nekobot.app.data.model.AgentTodo.STATUS_CANCELLED
    }
    val content = buildString {
        appendLine("${scopeLabel}的任务清单（共 ${todos.size} 条，未完成 $activeCount 条）：")
        todos.forEach { todo ->
            appendLine("${mark[todo.status] ?: "[ ]"} ${todo.content}")
        }
        if (activeCount > 0) {
            append("继续推进未完成的任务；每完成一项用 todo_write 更新对应条目的状态。")
        } else {
            append("所有条目均已完成或取消。除非用户提出新需求，不要重复这些工作。")
        }
    }
    return mapOf("success" to true, "content" to content, "count" to todos.size, "items" to items)
}

/**
 * Qwen Realtime Agent 一轮通话所需的本地工具运行时。
 *
 * Realtime WebSocket 负责模型侧的 function_call 循环；实际工具仍由本地 Agent
 * 执行器运行，因而保留工作区隔离、授权确认和 MCP/Skill/数据库工具能力。
 */
internal data class RealtimeAgentToolRuntime(
    val tools: List<Map<String, Any>>,
    val execute: suspend (toolName: String, arguments: Map<String, Any>) -> Map<String, Any>,
    /** 实时语音链路会在回复消息落库后调用，用于关联本轮工具生成的图片。 */
    val persistGeneratedImages: suspend (assistantMessageId: String) -> Unit = {}
)

/**
 * Android 本地 Agent 工具执行器。
 *
 * 文件工具严格限制在当前会话工作区；命令在应用沙箱内执行，并经过高风险阻断与会话授权。
 *
 * 工具输出的字符上限统一由 [AgentToolLimits.toolOutputChars] 决定（设置 → Agent 设置），
 * 各工具不再自带硬编码截断值。
 */
internal class LocalAgentToolExecutor(
    private val sessionId: String,
    workspaceRoot: File?,
    private val authorizationManager: LocalExecAuthorizationManager,
    private val onConfirmationRequired: (ExecConfirmationRequest) -> Unit,
    private val thinkingHistoryProvider: (Int) -> List<Map<String, Any>>,
    /** 视觉识别函数：传入 imageUrl（http URL 或 data URI）和问题，返回描述文本（非 suspend） */
    private val visionDescriber: ((String, String) -> String)? = null,
    /**
     * 当前对话模型是否支持视觉（supportsVision）。为 true 时，
     * android_screenshot / android_step 会把截图以 data URI 附加到工具结果
     * （_image_urls），让多模态模型直接看截图，无需再调用 understand_image。
     */
    private val supportsVision: Boolean = false,
    /** 图片生成函数：复用当前模式下已配置的 image_generation 模型队列。 */
    private val imageGenerator: suspend (String, String, Int) -> Resource<List<LocalImageResult>> =
        { prompt, size, count -> ServiceContainer.unified.generateImages(prompt, size, count) },
    /** 将图片持久化并关联到当前会话消息，避免依赖模型回写本地 URI。 */
    private val generatedImagesSink: suspend (String, List<LocalImageResult>) -> Unit = { _, _ -> },
    private val generationController: LocalGenerationController = LocalGenerationController(),
    /** 共享工作区根目录（跨会话），为 null 时不支持 shared:// 路径 */
    sharedWorkspaceRoot: File? = null,
    private val globalAgentMemoryStore: GlobalAgentMemoryStore? =
        runCatching { ServiceContainer.globalAgentMemory }.getOrNull(),
    /** Database-backed retrieval for the current long-conversation Agent session. */
    private val recallReader: AgentRecallReader? = null,
    /**
     * 任务列表更新回调（todo_write 工具）：把解析后的任务列表交给管线
     * 持久化到会话实体并推送 AgentTodosUpdated 事件刷新 UI。
     */
    private val onTodosUpdated: (List<com.nekobot.app.data.model.AgentTodo>) -> Unit = {},
    /**
     * 读取当前会话任务列表（todo_read 工具）。
     *
     * 任务列表每轮都会注入系统提示词，但模型在长任务中途可能需要确认"还剩哪些没做"、
     * 或校正自己记错的条目，此时直接读取比反复 todo_write 覆盖更安全。
     */
    private val todosProvider: () -> List<com.nekobot.app.data.model.AgentTodo> = { emptyList() },
    /**
     * ask_user_question 等待管理器：AI 调用提问工具时在此挂起，
     * 用户在会话界面回答后通过 [LocalAskUserQuestionManager.resolve] 回填结果。
     * 为 null 时（如实时语音链路）工具返回不可用。
     */
    private val askUserQuestionManager: LocalAskUserQuestionManager? = null,
    /** 提问请求回调：把 AskUserQuestionRequest 转发到会话界面弹窗。 */
    private val onAskUserQuestionRequired: (AskUserQuestionRequest) -> Unit = {},
    /**
     * 第三方插件安装确认管理器：plugin_use install_zip 在此挂起，
     * 等待用户在第三方插件同意弹窗中勾选协议与权限（不受 YOLO 影响）。
     */
    private val pluginInstallConfirmationManager: LocalPluginInstallConfirmationManager? = null,
    /** 安装确认请求回调：把 PluginInstallConfirmationRequest 转发到会话界面弹窗。 */
    private val onPluginInstallConfirmationRequired: (PluginInstallConfirmationRequest) -> Unit = {},
    private val isolateCompanionMemory: Boolean = false,
    /** M5：当前任务权限范围；缺少应用数据权限时不挂载宿主 /app 与 /proc。 */
    private val permissionScopeProvider: (() -> AgentToolPermissionScope?)? = null,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
) {
    private val gson = Gson()
    private val imageGenerationSizes = setOf("1024x1024", "1792x1024", "1024x1792")
    /** list_stickers 单次返回的最大名称数量：避免表情过多时灌满上下文。 */
    private val MAX_STICKER_LIST_ITEMS = 2000
    private val workspace = workspaceRoot?.canonicalFile
    private val sharedWorkspace = sharedWorkspaceRoot?.canonicalFile
    private val workspacePaths = AgentWorkspacePaths(workspaceRoot, sharedWorkspaceRoot)
    /**
     * 本次会话中已成功变更（创建/编辑/删除）的工作区文件相对路径集合（去重、保持顺序）。
     * 用于 Agent 工具执行成功后，在进度卡片上展示 git 变更摘要与逐文件 diff。
     */
    private val changedPaths = LinkedHashSet<String>()
    private val androidToolExecutor by lazy {
        LocalAndroidToolExecutor(
            context = ServiceContainer.appContext,
            sessionId = sessionId,
            workspaceRoot = workspace,
            authorizationManager = authorizationManager,
            onConfirmationRequired = onConfirmationRequired
        )
    }
    private val pluginTool by lazy {
        LocalPluginTool(
            sessionId = sessionId,
            authorizationManager = authorizationManager,
            onConfirmationRequired = onConfirmationRequired,
            installConfirmationManager = pluginInstallConfirmationManager,
            onInstallConfirmationRequired = onPluginInstallConfirmationRequired
        )
    }
    private val recallTool by lazy {
        recallReader?.let { AgentRecallToolHandler(sessionId, it, currentOnly = isolateCompanionMemory) }
    }

    suspend fun execute(toolName: String, args: Map<String, Any>): Map<String, Any> {
        if (generationController.isStopped) return stoppedFailure()
        return try {
            if (!authorizeWorkspaceMutation(toolName, args)) {
                return failure("用户未授权该操作，已取消。请不要重复尝试同一操作，先向用户说明为什么需要它。")
            }
            if (generationController.isStopped) return stoppedFailure()
            when (toolName) {
                "get_weather" -> getWeather(args)
                "search_web" -> searchWeb(args)
                "plugin_use" -> pluginTool.execute(args)
                "get_date_time" -> getDateTime(args)
                "todo_write" -> writeTodos(args)
                "todo_read" -> readTodos()
                "ask_user_question" -> askUserQuestion(args)
                "request_environment_variables" -> requestEnvironmentVariables(args)
                "http_get" -> httpGet(args)
                "web_fetch" -> webFetch(args)
                "grep" -> grepWorkspaceTool(args)
                "glob" -> globWorkspaceTool(args)
                "exec_command" -> execCommand(args)
                "shell_job" -> shellJobTool(args)
                "file_read" -> readWorkspaceFile(args)
                "file_write" -> writeLinuxWorkspaceFile(args)
                "file_edit" -> editLinuxWorkspaceFile(args)
                "read_image" -> readImage(args)
                "download_file" -> downloadFile(args)
                "send_message" -> sendMessage(args)
                "list_stickers" -> listStickers(args)
                "send_sticker" -> sendSticker(args)
                "view_sticker" -> viewSticker(args)
                "get_session_thinking_history" -> thinkingHistory(args)
                "understand_image" -> understandImage(args)
                "generate_image" -> generateImage(args)
                "workspace_create_file" -> writeWorkspaceFile(args)
                "workspace_edit_file" -> editWorkspaceFile(args)
                "workspace_read_file", "workspace_parse_file" -> readWorkspaceFile(args)
                "workspace_delete_file" -> deleteWorkspaceFile(args)
                "workspace_list_files" -> listWorkspaceFiles(args)
                "workspace_send_file" -> sendWorkspaceFile(args)
                "workspace_extract_epub" -> extractWorkspaceEpub(args)
                "workspace_file_info" -> workspaceFileInfo(args)
                "agent_memory_read" -> readGlobalAgentMemory()
                "agent_memory_update" -> updateGlobalAgentMemory(args)
                "agent_recall_search", "agent_history_search", "agent_history_read" ->
                    recallTool?.execute(toolName, args)
                        ?: failure("当前会话未开启长期记忆回查")
                "android_step" -> androidStep(args)
                "android_screenshot" -> attachScreenshotToResult(androidToolExecutor.execute(toolName, args))
                "android_device_info",
                "android_battery_status",
                "android_clipboard_read",
                "android_clipboard_write",
                "android_open_url",
                "android_list_apps",
                "android_open_app",
                "android_open_settings",
                "android_create_calendar_event",
                "android_set_alarm",
                "android_volume",
                "android_accessibility_status",
                "android_help",
                "android_ui_tree",
                "android_ui_click",
                "android_ui_set_text",
                "android_ui_scroll",
                "android_ui_tap",
                "android_ui_swipe",
                "android_ui_ime_action",
                "android_ui_paste",
                "android_wait_for_idle",
                "android_global_action",
                "android_notifications",
                "android_notification_action",
                "android_media_control" -> androidToolExecutor.execute(toolName, args)
                else -> failure("本地模式不支持工具: $toolName")
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (generationController.isStopped) stoppedFailure()
            else failure(e.message ?: "工具执行失败")
        }
    }

    /**
     * android_screenshot 结果增强：当对话模型支持视觉时，把截图文件转为 data URI
     * 附加到 _image_urls，让模型直接看到截图，无需再调用 understand_image。
     */
    private fun attachScreenshotToResult(result: Map<String, Any>): Map<String, Any> {
        if (!supportsVision) return result
        if ((result["success"] as? Boolean) != true) return result
        val path = (result["absolute_path"] as? String) ?: (result["path"] as? String)
            ?: return result
        val dataUri = fileToDataUri(File(path)) ?: return result
        return result + ("_image_urls" to listOf(dataUri))
    }

    /**
     * android_step：执行一个 Android 界面动作后自动等待稳定并截图。
     *
     * 把「动作 → 观察」合并为一步，减少模型必须显式串联
     * 支持视觉时直接把截图注入当前模型上下文；否则调用视觉模型生成描述。
     * 视觉描述失败时降级返回，不影响动作结果本身。
     */
    private suspend fun androidStep(args: Map<String, Any>): Map<String, Any> {
        val action = args.string("action")
        if (action.isBlank()) return failure("android_step 需要 action 参数")
        val supported = setOf(
            "android_ui_click", "android_ui_tap", "android_ui_swipe", "android_ui_set_text",
            "android_ui_scroll", "android_ui_ime_action", "android_ui_paste", "android_global_action"
        )
        if (action !in supported) {
            return failure("android_step 不支持的 action: $action（支持：${supported.joinToString("、")}）")
        }
        // 透传动作参数（去掉 action 本身）
        val actionArgs = args.filterKeys { it != "action" }.toMap()
        val actionResult = androidToolExecutor.execute(action, actionArgs)
        // 等待界面稳定（加载/动画结束）
        val wait = androidToolExecutor.execute("android_wait_for_idle", mapOf("timeout_ms" to 1500))
        // 自动截图；支持视觉时直接注入当前上下文，否则调用视觉模型生成描述。
        var screenshotPath: String? = null
        var observation: String? = null
        try {
            val shot = androidToolExecutor.execute("android_screenshot", emptyMap())
            if ((shot["success"] as? Boolean) == true) {
                screenshotPath = (shot["path"] as? String) ?: (shot["absolute_path"] as? String)
                if (screenshotPath != null) {
                    if (supportsVision) {
                        observation = "截图已附加到当前上下文，请直接查看截图。"
                    } else {
                        val described = understandImage(
                            mapOf(
                                "image_url" to screenshotPath,
                                "question" to "描述当前屏幕的主要内容：可见的标题、按钮、输入框、列表项、价格和任何弹窗。"
                            )
                        )
                        observation = if ((described["success"] as? Boolean) == true) {
                            described["description"] as? String
                        } else {
                            "（视觉描述失败：${described["error"]}）"
                        }
                    }
                }
            }
        } catch (e: Exception) {
            observation = "（截图/视觉描述异常：${e.message?.take(120)}）"
        }
        val imageUrls = if (supportsVision && screenshotPath != null) {
            fileToDataUri(File(screenshotPath))?.let(::listOf).orEmpty()
        } else {
            emptyList()
        }
        return success(
            "action" to action,
            "action_result" to actionResult,
            "wait" to wait,
            "screenshot_path" to (screenshotPath ?: ""),
            "observation" to (observation ?: ""),
            "_image_urls" to imageUrls
        )
    }

    private fun readGlobalAgentMemory(): Map<String, Any> {
        val store = globalAgentMemoryStore ?: return failure("Agent 记忆存储不可用")
        return memorySnapshotResult(store.read())
    }

    private suspend fun updateGlobalAgentMemory(args: Map<String, Any>): Map<String, Any> {
        val store = globalAgentMemoryStore ?: return failure("Agent 记忆存储不可用")
        val mode = args.string("mode").trim().lowercase(Locale.ROOT).ifBlank { "replace_text" }
        if (mode !in setOf("replace", "append", "replace_text", "clear")) {
            return failure("mode 只支持 replace、append、replace_text 或 clear")
        }
        when (mode) {
            "replace" -> if ("content" !in args) return failure("replace 模式必须提供 content；清空请显式使用 clear")
            "append" -> if (args.string("content").isBlank()) return failure("append 模式必须提供非空 content")
            "replace_text" -> if (args.string("old_text").isEmpty()) return failure("replace_text 模式必须提供 old_text")
        }
        val size = when (mode) {
            "replace", "append" -> args.string("content").length
            "replace_text" -> args.string("new_text").length
            else -> 0
        }
        val authorization = authorizationManager.requestAuthorization(
            sessionId = sessionId,
            command = "agent_memory_update: mode=$mode, chars=$size",
            mainCommand = "agent_memory_update",
            onRequest = onConfirmationRequired
        )
        if (authorization == ExecAuthorization.Reject) {
            return failure("用户拒绝修改 Agent 记忆")
        }
        val snapshot = when (mode) {
            "replace" -> store.replace(args.string("content"), source = "tool", sourceSessionId = sessionId)
            "append" -> store.append(args.string("content"), sourceSessionId = sessionId)
            "replace_text" -> store.replaceText(
                oldText = args.string("old_text"),
                newText = args.string("new_text"), sourceSessionId = sessionId
            )
            else -> store.replace("", source = "tool", sourceSessionId = sessionId)
        }
        return memorySnapshotResult(snapshot) + ("mode" to mode)
    }

    private fun memorySnapshotResult(snapshot: GlobalAgentMemoryStore.Snapshot): Map<String, Any> = buildMap {
        put("success", true)
        put("content", snapshot.content)
        put("char_count", snapshot.charCount)
        snapshot.updatedAt?.let { put("updated_at", it) }
    }

    private fun getDateTime(args: Map<String, Any>): Map<String, Any> {
        val requestedZone = args.string("timezone")
        val now = runCatching {
            if (requestedZone.isBlank()) ZonedDateTime.now()
            else ZonedDateTime.now(java.time.ZoneId.of(requestedZone))
        }.getOrElse { return failure("无效时区: $requestedZone") }
        val weekdays = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
        return success(
            "date" to now.format(DateTimeFormatter.ISO_LOCAL_DATE),
            "time" to now.format(DateTimeFormatter.ofPattern("HH:mm:ss")),
            "weekday" to weekdays[now.dayOfWeek.value - 1],
            "timezone" to now.zone.id,
            "timestamp" to now.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        )
    }

    /**
     * todo_read：读取当前会话的任务列表原样状态。
     *
     * 与 todo_write 的区别：不会改动任何条目，只回答"现在列表是什么样"，
     * 适合在长任务中途确认进度，或校正模型自己记错的条目。
     */
    private fun readTodos(): Map<String, Any> {
        return formatAgentTodoRead(runCatching { todosProvider() }.getOrDefault(emptyList()))
    }

    /** todo_write：解析后全量替换当前会话的任务列表（解析规则见 [parseAgentTodoWrites]）。 */
    private fun writeTodos(args: Map<String, Any>): Map<String, Any> {
        return when (val parsed = parseAgentTodoWrites(args["todos"])) {
            is AgentTodoWriteResult.Invalid -> failure(parsed.error)
            is AgentTodoWriteResult.Ok -> {
                onTodosUpdated(parsed.todos)
                success(
                    "total" to parsed.todos.size,
                    "completed" to parsed.todos.count {
                        it.status == com.nekobot.app.data.model.AgentTodo.STATUS_COMPLETED
                    },
                    "todos" to parsed.todos
                )
            }
        }
    }

    /**
     * ask_user_question：向用户发起结构化提问并挂起等待回答。
     *
     * 流程：解析并校验问题 → 通过回调把请求推到会话界面弹窗 →
     * [LocalAskUserQuestionManager.requestAnswer] 挂起 → 用户回答/跳过/超时后返回结果。
     * 停止生成时由 stopGeneration 触发 cancelSession 立即解除等待。
     */
    private suspend fun askUserQuestion(args: Map<String, Any>): Map<String, Any> {
        val manager = askUserQuestionManager ?: return failure("提问运行时不可用（当前链路不支持向用户提问）")
        if (generationController.isStopped) return stoppedFailure()
        val questions = AskUserQuestionCodec.parse(args).getOrElse { error ->
            return failure(error.message ?: "ask_user_question 参数无效")
        }
        return manager.requestAnswer(
            sessionId = sessionId,
            questions = questions,
            onRequest = onAskUserQuestionRequired
        )
    }

    private suspend fun requestEnvironmentVariables(args: Map<String, Any>): Map<String, Any> {
        val manager = askUserQuestionManager ?: return failure("提问运行时不可用")
        val context = ServiceContainer.appContext ?: return failure("沙箱运行时不可用")
        if (generationController.isStopped) return stoppedFailure()
        val fields = EnvironmentVariableRequestCodec.parse(args).getOrElse {
            return failure(it.message ?: "环境变量参数无效")
        }
        val scope = args.string("scope").ifBlank { "session" }
        if (scope !in setOf("session", "global")) return failure("scope 必须为 session 或 global")
        val store = SandboxEnvironmentStore.get(context)
        val dbName = ServiceContainer.prefs.activeDbName
        return manager.requestAnswer(
            sessionId = sessionId,
            questions = fields.map { AskUserQuestionItem(it.name, it.description.ifBlank { it.name }, it.name, emptyList(), false) },
            onRequest = onAskUserQuestionRequired,
            environmentVariables = fields,
            environmentScope = scope,
            saveEnvironment = { answers ->
                store.update(
                    values = answers.associate { it.id to it.text },
                    sessionId = sessionId.takeIf { answers.first().environmentScope == "session" },
                    dbName = dbName,
                )
            }
        )
    }

    /**
     * get_weather：实况 + 逐日预报。
     *
     * `days` 真正生效（改造前被忽略，days>1 也只返回当天快照）：
     * 主用 Open-Meteo（Geocoding → 逐日预报，最多 [LocalWeather.MAX_FORECAST_DAYS] 天），
     * 城市解析或主接口失败时退回 wttr.in，并在结果 `note` 里说明天数上限。
     */
    private fun getWeather(args: Map<String, Any>): Map<String, Any> {
        val city = args.string("city").ifBlank { "北京" }
        val requestedDays = args.int("days", 1).coerceAtLeast(1)
        val primary = runCatching {
            // 名称带「市/县/区/镇」时先按原名查，查不到再去掉后缀重试
            val point = LocalWeather.geocodingQueries(city).firstNotNullOfOrNull { query ->
                runCatching {
                    LocalWeather.parseGeocoding(fetchText(LocalWeather.geocodingUrl(query)), query)
                }.getOrNull()
            } ?: error("未找到城市「$city」")
            LocalWeather.parseForecast(
                raw = fetchText(LocalWeather.forecastUrl(point, requestedDays)),
                city = city,
                requestedDays = requestedDays,
                resolvedCity = point.resolvedName,
            ) ?: error("天气响应格式错误")
        }
        primary.getOrNull()?.let { return it }
        val fallback = runCatching {
            LocalWeather.parseLegacy(fetchText(LocalWeather.legacyUrl(city)), city, requestedDays)
                ?: error("备用天气源响应格式错误")
        }
        return fallback.getOrNull() ?: failure(
            "天气获取失败：${primary.exceptionOrNull()?.message ?: fallback.exceptionOrNull()?.message ?: "未知错误"}"
        )
    }

    private fun searchWeb(args: Map<String, Any>): Map<String, Any> {
        val query = args.string("query")
        if (query.isBlank()) return failure("搜索词不能为空")
        // 优先使用 Exa MCP（匿名搜索，无需 API Key）；失败时回退到搜狗搜索
        val exaResult = runCatching { searchWebViaExa(query) }
        val result = exaResult.getOrNull()
        if (result != null && (result["success"] as? Boolean) == true) return result
        // Exa 失败时回退到搜狗，并在 content 中附加失败提示
        val fallback = searchWebViaSogou(query)
        val hint = exaResult.exceptionOrNull()?.message?.take(200) ?: (result?.get("error") as? String)
        if (hint != null) {
            val merged = fallback.toMutableMap()
            merged["content"] = "（Exa 搜索失败，已回退到搜狗：$hint）\n\n" + fallback["content"]
            return merged
        }
        return fallback
    }

    /** 通过 Exa MCP Streamable HTTP 端点调用 web_search_exa 工具（匿名搜索，无需 API Key）。 */
    private fun searchWebViaExa(query: String): Map<String, Any> {
        val baseUrl = "https://mcp.exa.ai/mcp"
        val jsonMediaType = "application/json".toMediaType()
        val exaApiKey = ServiceContainer.prefs.exaApiKey.trim()

        // 1. Initialize 请求，建立 MCP 会话
        val initPayload = """
            {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-11-25","capabilities":{},"clientInfo":{"name":"nekobot-android","version":"1.0"}}}
        """.trimIndent().toRequestBody(jsonMediaType)
        val initRequest = Request.Builder()
            .url(baseUrl)
            .post(initPayload)
            .header("Accept", "application/json, text/event-stream")
            .header("Content-Type", "application/json")
            .header("MCP-Protocol-Version", "2025-11-25")
            .apply { exaApiKey.takeIf(String::isNotBlank)?.let { header("Authorization", "Bearer $it") } }
            .build()
        var sessionId: String? = null
        val initResult = withHttpResponse(initRequest) { response ->
            // 从响应头获取 Mcp-Session-Id（若存在）
            sessionId = response.header("Mcp-Session-Id")
            parseMcpResponse(response.body?.string().orEmpty())
        }
        val initError = initResult?.get("error")
        if (initError != null) {
            return failure("Exa MCP 初始化失败: $initError")
        }

        // 2. 发送 initialized 通知（按规范需要，但即使省略通常仍可工作）
        runCatching {
            val notifPayload = """
                {"jsonrpc":"2.0","method":"notifications/initialized"}
            """.trimIndent().toRequestBody(jsonMediaType)
            val notifRequest = Request.Builder()
                .url(baseUrl)
                .post(notifPayload)
                .header("Accept", "application/json, text/event-stream")
                .header("Content-Type", "application/json")
                .header("MCP-Protocol-Version", "2025-11-25")
                .apply { exaApiKey.takeIf(String::isNotBlank)?.let { header("Authorization", "Bearer $it") } }
                .apply { sessionId?.let { header("Mcp-Session-Id", it) } }
                .build()
            withHttpResponse(notifRequest) { /* 忽略响应 */ }
        }

        // 3. 调用 web_search_exa 工具
        val callPayload = gson.toJson(mapOf(
            "jsonrpc" to "2.0",
            "id" to 2,
            "method" to "tools/call",
            "params" to mapOf(
                "name" to "web_search_exa",
                "arguments" to mapOf(
                    "query" to query,
                    "numResults" to 5
                )
            )
        ))
        val callRequest = Request.Builder()
            .url(baseUrl)
            .post(callPayload.toRequestBody(jsonMediaType))
            .header("Accept", "application/json, text/event-stream")
            .header("Content-Type", "application/json")
            .header("MCP-Protocol-Version", "2025-11-25")
            .apply { exaApiKey.takeIf(String::isNotBlank)?.let { header("Authorization", "Bearer $it") } }
            .apply { sessionId?.let { header("Mcp-Session-Id", it) } }
            .build()
        val callResult = withHttpResponse(callRequest) { response ->
            parseMcpResponse(response.body?.string().orEmpty())
        } ?: return failure("Exa MCP 响应解析失败")

        val callError = callResult.get("error")
        if (callError != null) {
            return failure("Exa MCP 工具调用失败: $callError")
        }

        @Suppress("UNCHECKED_CAST")
        val resultObj = callResult["result"] as? Map<String, Any>
            ?: return failure("Exa MCP 返回结果格式异常")
        @Suppress("UNCHECKED_CAST")
        val contentList = resultObj["content"] as? List<Map<String, Any>>
            ?: return failure("Exa MCP 返回内容为空")

        // 提取文本内容
        val text = contentList.joinToString("\n\n") { item ->
            (item["text"] as? String).orEmpty()
        }.take(AgentToolLimits.toolOutputChars())

        return success(
            "query" to query,
            "source" to "exa",
            "content" to text,
            "result_count" to contentList.size
        )
    }

    /** 解析 MCP 响应（支持纯 JSON 和 SSE event stream 两种格式）。 */
    private fun parseMcpResponse(raw: String): Map<String, Any>? {
        if (raw.isBlank()) return null
        // 尝试直接解析为 JSON
        runCatching {
            val parsed = gson.fromJson(raw, Map::class.java) as? Map<String, Any>
            if (parsed != null) return parsed
        }
        // 尝试解析 SSE 格式：每行 "data: {...}"
        val dataLines = raw.split("\n")
            .mapNotNull { line ->
                val trimmed = line.trim()
                if (trimmed.startsWith("data:")) trimmed.substring(5).trim().takeIf { it.isNotEmpty() }
                else null
            }
        for (line in dataLines) {
            runCatching {
                val parsed = gson.fromJson(line, Map::class.java) as? Map<String, Any>
                if (parsed != null) return parsed
            }
        }
        return null
    }

    private fun searchWebViaSogou(query: String): Map<String, Any> {
        val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
        val url = "https://www.sogou.com/web?query=$encoded"
        val text = stripMarkup(fetchText(url)).take(AgentToolLimits.toolOutputChars())
        return success("query" to query, "source_url" to url, "source" to "sogou", "content" to text)
    }

    private fun httpGet(args: Map<String, Any>): Map<String, Any> {
        val url = args.string("url")
        if (url.isBlank()) return failure("URL 不能为空")
        val requestBuilder = Request.Builder().url(url).get()
        @Suppress("UNCHECKED_CAST")
        (args["headers"] as? Map<String, Any>)?.forEach { (name, value) ->
            requestBuilder.header(name, value.toString())
        }
        return withHttpResponse(requestBuilder.build()) { response ->
            val content = response.body?.string().orEmpty().take(AgentToolLimits.toolOutputChars())
            mapOf(
                "success" to response.isSuccessful,
                "status" to response.code,
                "url" to response.request.url.toString(),
                "content" to content
            )
        }
    }

    /**
     * web_fetch：抓取网页并抽取可读正文。
     *
     * 与 http_get 的区别：http_get 返回原始响应体（适合 API/JSON），
     * web_fetch 面向"阅读网页"，去掉脚本样式标签后返回纯文本。
     * 两者的长度上限都取 [AgentToolLimits.toolOutputChars]，不再各写一份常量。
     */
    private fun webFetch(args: Map<String, Any>): Map<String, Any> {
        val url = args.string("url")
        if (url.isBlank()) return failure("URL 不能为空")
        val limit = AgentToolLimits.toolOutputChars()
        val maxChars = AgentToolLimits.resolveRequestedMaxChars(args.int("max_chars", 0), limit)
        val startIndex = args.int("start_index", 0).coerceAtLeast(0)
        val requestBuilder = Request.Builder().url(url).get()
        @Suppress("UNCHECKED_CAST")
        (args["headers"] as? Map<String, Any>)?.forEach { (name, value) ->
            requestBuilder.header(name, value.toString())
        }
        return withHttpResponse(requestBuilder.build()) { response ->
            val raw = response.body?.string().orEmpty()
            val contentType = response.header("Content-Type")
            val isHtml = LocalWebFetch.looksLikeHtml(contentType, raw)
            val text = if (isHtml) {
                LocalWebFetch.extractReadableText(raw, maxChars)
            } else {
                raw.take(maxChars)
            }
            val sliced = if (startIndex > 0 && startIndex < text.length) text.substring(startIndex) else text
            success(
                "status" to response.code,
                "url" to response.request.url.toString(),
                "content_type" to (contentType ?: ""),
                "extracted" to isHtml,
                "content" to sliced,
                "total_chars" to text.length
            )
        }
    }

    /**
     * grep：在指定根目录（默认会话工作区，也可用 shared:// 共享工作区）下按正则检索，
     * 先定位再精确读取，避免整份读文件浪费上下文。
     */
    private fun grepWorkspaceTool(args: Map<String, Any>): Map<String, Any> {
        val pattern = args.string("pattern")
        if (pattern.isBlank()) return failure("pattern 不能为空")
        val root = resolveSearchRoot(args.string("root"), workspace, sharedWorkspace)
        root.error?.let { return failure(it) }
        val prefix = combineSearchPrefix(root.pathPrefix, args.string("path"))
        resolveSearchTarget(root, prefix)
            ?: return failure("检索路径不存在或超出沙箱范围：${searchPathLabel(root, prefix)}")
        val fileGlob = args.string("glob").trim()
        val limit = args.int("max_results", DEFAULT_SEARCH_LIMIT)
            .coerceIn(1, MAX_SEARCH_LIMIT)
        val caseSensitive = args["case_sensitive"] as? Boolean ?: false
        val outcome = grepWorkspace(
            root = root.base,
            pattern = pattern,
            pathPrefix = prefix,
            fileGlob = fileGlob,
            limit = limit,
            caseSensitive = caseSensitive
        )
        if (outcome.error != null) {
            return failure("正则表达式无效: ${outcome.error}")
        }
        // 命中路径统一按沙箱根计算（共享工作区加 shared://），模型可直接拿去 file_read
        val prefixed = outcome.copy(
            matches = outcome.matches.map { it.copy(relativePath = searchResultPath(root, it.relativePath)) }
        )
        return success(
            "content" to formatGrepOutcome(pattern, prefixed, limit),
            "root" to searchPathLabel(root, prefix),
            "match_count" to prefixed.matches.size,
            "scanned_files" to outcome.scannedFiles,
            "truncated" to outcome.truncated,
            "matches" to prefixed.matches.map { match ->
                mapOf(
                    "path" to match.relativePath,
                    "line" to match.lineNumber,
                    "text" to match.line
                )
            }
        )
    }

    /** 把「根目录 + path」解析成实际检索目标；不存在或越界（软链接指向沙箱外）时返回 null。 */
    private fun resolveSearchTarget(root: SearchRoot, prefix: String): File? {
        val target = if (prefix.isEmpty()) root.base else File(root.base, prefix).canonicalFile
        if (!target.exists()) return null
        val basePath = root.base.canonicalPath
        val targetPath = target.canonicalPath
        return target.takeIf {
            targetPath == basePath || targetPath.startsWith(basePath + File.separator)
        }
    }

    /** 检索范围的展示名（错误信息与工具结果都用它，便于模型确认自己搜的是哪里）。 */
    private fun searchPathLabel(root: SearchRoot, prefix: String): String = when {
        prefix.isNotEmpty() && root.shared -> "shared://$prefix"
        prefix.isNotEmpty() -> prefix
        root.shared -> "shared://"
        else -> "会话工作区"
    }

    /** glob：按通配模式列出工作区文件（`**` 跨目录）。 */
    private fun globWorkspaceTool(args: Map<String, Any>): Map<String, Any> {
        val pattern = args.string("pattern").trim()
        if (pattern.isBlank()) return failure("pattern 不能为空（例如 **/*.kt）")
        val root = workspace ?: return failure("本地工作区不可用")
        val pathPrefix = args.string("path").trim()
        val limit = args.int("max_results", DEFAULT_SEARCH_LIMIT)
            .coerceIn(1, MAX_SEARCH_LIMIT)
        val outcome = globWorkspace(root, pattern, pathPrefix, limit)
        return success(
            "content" to formatGlobOutcome(pattern, outcome, limit),
            "file_count" to outcome.files.size,
            "truncated" to outcome.truncated,
            "files" to outcome.files.map { (path, size) -> mapOf("path" to path, "size" to size) }
        )
    }

    private suspend fun execCommand(args: Map<String, Any>): Map<String, Any> {
        val command = args.string("command")
        val timeoutSeconds = args.int("timeout", 30).coerceIn(1, 600)
        val policy = evaluateLocalCommand(command)
        policy.blockedReason?.let {
            return failure(it, "main_command" to policy.mainCommand)
        }
        // 后台执行：授权仍在前台完成（不给后台留"偷偷拿到新权限"的路径），随后命令独立跑。
        val background = args["background"] as? Boolean ?: false
        val outcome = authorizeCommand(command, policy)
        outcome.rejection?.let { return it }
        if (generationController.isStopped) return stoppedFailure()
        if (background) {
            return startBackgroundCommand(command, timeoutSeconds, policy, outcome.label)
        }
        return runCommandOnce(command, policy.mainCommand, timeoutSeconds, outcome.label)
    }

    /** 命令授权结果：[label] 回填 authorization 字段；[rejection] 非空表示应直接返回该结果。 */
    private class CommandAuthorizationOutcome(
        val label: String,
        val rejection: Map<String, Any>?
    )

    /** 策略判定之后的授权流程（白名单直接放行，其余走确认弹窗）。 */
    private suspend fun authorizeCommand(
        command: String,
        policy: LocalCommandPolicy
    ): CommandAuthorizationOutcome {
        if (!policy.requiresAuthorization) return CommandAuthorizationOutcome("whitelist", null)
        if (generationController.isStopped) return CommandAuthorizationOutcome("none", stoppedFailure())
        return when (
            authorizationManager.requestAuthorization(
                sessionId = sessionId,
                command = command,
                mainCommand = policy.mainCommand,
                onRequest = onConfirmationRequired
            )
        ) {
            ExecAuthorization.Reject -> CommandAuthorizationOutcome(
                "rejected",
                if (generationController.isStopped) stoppedFailure()
                else failure(
                    "用户拒绝执行命令",
                    "main_command" to policy.mainCommand
                )
            )
            ExecAuthorization.Once -> CommandAuthorizationOutcome(
                if (authorizationManager.isYoloEnabled(sessionId)) "yolo" else "once",
                null
            )
            ExecAuthorization.Always -> CommandAuthorizationOutcome("always", null)
        }
    }

    /** 启动后台命令并立即返回任务 id。 */
    private fun startBackgroundCommand(
        command: String,
        timeoutSeconds: Int,
        policy: LocalCommandPolicy,
        authorizationLabel: String
    ): Map<String, Any> {
        if (LocalShellJobs.runningCount(sessionId) >= LocalShellJobs.MAX_JOBS_PER_SESSION) {
            return failure(
                "后台命令并发已达上限（${LocalShellJobs.MAX_JOBS_PER_SESSION}）。" +
                    "请先用 shell_job(action=list) 查看并终止不再需要的任务。"
            )
        }
        val job = LocalShellJobs.start(sessionId = sessionId, command = command) { job ->
            runCommandOnce(command, policy.mainCommand, timeoutSeconds, authorizationLabel, detachedJob = job)
        }
        return success(
            "job_id" to job.id,
            "status" to "running",
            "instruction" to "命令已在后台运行。用 shell_job(action=get, job_id=${job.id}) 查询输出，" +
                "shell_job(action=kill, job_id=${job.id}) 终止；完成后父会话会收到系统通知，无需反复轮询。"
        )
    }

    /** shell_job：查询/终止后台命令。 */
    private fun shellJobTool(args: Map<String, Any>): Map<String, Any> {
        val action = args.string("action").ifBlank { "list" }.lowercase()
        val jobId = args.string("job_id").trim()
        return when (action) {
            "list" -> {
                val jobs = LocalShellJobs.list(sessionId)
                if (jobs.isEmpty()) {
                    return success(
                        "content" to "当前会话没有后台命令。长时间命令可用 exec_command 的 background=true 启动。",
                        "count" to 0,
                        "jobs" to emptyList<Map<String, Any>>()
                    )
                }
                val lines = jobs.joinToString("\n") { job ->
                    "- ${job.id} [${job.status}] ${job.command.take(80)}" +
                        (job.exitCode?.let { "（exit=$it）" } ?: "")
                }
                success(
                    "content" to "当前会话有 ${jobs.size} 个后台命令：\n$lines",
                    "count" to jobs.size,
                    "jobs" to jobs.map { job ->
                        mapOf(
                            "job_id" to job.id,
                            "command" to job.command,
                            "status" to job.status,
                            "exit_code" to (job.exitCode ?: -1)
                        )
                    }
                )
            }
            "get" -> {
                if (jobId.isBlank()) return failure("get 需要 job_id")
                val job = LocalShellJobs.get(sessionId, jobId)
                    ?: return failure("未找到后台命令: $jobId")
                success(
                    "job_id" to job.id,
                    "command" to job.command,
                    "status" to job.status,
                    "exit_code" to (job.exitCode ?: -1),
                    "duration_ms" to ((job.finishedAt ?: System.currentTimeMillis()) - job.startedAt),
                    "output" to job.output,
                    "error" to (job.error ?: "")
                )
            }
            "kill" -> {
                if (jobId.isBlank()) return failure("kill 需要 job_id")
                val job = LocalShellJobs.get(sessionId, jobId)
                    ?: return failure("未找到后台命令: $jobId")
                val killed = LocalShellJobs.kill(sessionId, jobId)
                success(
                    "job_id" to job.id,
                    "status" to job.status,
                    "killed" to killed,
                    "note" to if (killed) "已终止该后台命令。" else "该命令当前不在运行（可能已结束）。"
                )
            }
            else -> failure("不支持的 action: $action（支持 list / get / kill）")
        }
    }

    /**
     * 真正执行一次命令（策略与授权已在前置步骤完成）。
     *
     * [detachedJob] 非空表示这是后台任务：命令跑在独立的 PRoot 进程里而不是会话 shell，
     * 因此多个后台任务之间（以及后台任务与前台命令之间）是真并行。
     */
    private suspend fun runCommandOnce(
        command: String,
        mainCommand: String,
        timeoutSeconds: Int,
        authorization: String,
        detachedJob: LocalShellJobs.ShellJob? = null
    ): Map<String, Any> {
        val activeWorkspace = workspace ?: return failure("本地工作区不可用")
        activeWorkspace.mkdirs()

        val context = ServiceContainer.appContext
            ?: return failure("应用上下文不可用，无法启动 Linux 沙盒")
        // exec 可能通过 shell 直接创建/修改/删除工作区文件（echo > file、cp、git 等），
        // 执行前后对工作区做快照对比，把这些变更纳入 git 摘要追踪。
        val snapshotBefore = snapshotWorkspaceFiles()
        val projectBefore = ProjectFileHistory.beforeCommand(activeWorkspace)
        val timeoutMs = TimeUnit.SECONDS.toMillis(timeoutSeconds.toLong())
        val hostProcAccess = sandboxHostProcAccess(isolateCompanionMemory, permissionScopeProvider?.invoke())
        val result = runCatching {
            if (detachedJob == null) {
                LocalLinuxSandboxCoordinator.execute(
                    context = context,
                    sessionId = sessionId,
                    workspace = activeWorkspace,
                    command = command,
                    timeoutMs = timeoutMs,
                    shouldStop = { generationController.isStopped },
                    hostProcAccess = hostProcAccess,
                )
            } else {
                LocalLinuxSandboxCoordinator.executeDetached(
                    context = context,
                    sessionId = sessionId,
                    workspace = activeWorkspace,
                    command = command,
                    timeoutMs = timeoutMs,
                    onProcessStarted = { process -> detachedJob.process = process },
                    hostProcAccess = hostProcAccess,
                )
            }
        }.also {
            ProjectFileHistory.afterCommand(activeWorkspace, projectBefore)
            recordWorkspaceChanges(snapshotBefore)
        }.getOrElse { error ->
            return failure(
                error.message ?: "Linux 沙盒命令执行失败",
                "main_command" to mainCommand,
                "environment" to "alpine-linux",
                "working_directory" to "/workspace",
            )
        }
        // 前台命令随本次生成停止而中止；后台命令按用户/模型意图继续跑完，不受停止影响。
        if (detachedJob == null && (result.stopped || generationController.isStopped)) {
            return stoppedFailure(
                "main_command" to mainCommand,
                "output" to result.output,
                "environment" to "alpine-linux",
                "working_directory" to "/workspace",
            )
        }
        return mapOf(
            "success" to (!result.timedOut && result.exitCode == 0),
            "main_command" to mainCommand,
            "authorization" to authorization,
            "environment" to "Alpine Linux 3.21.3 (PRoot, arm64-v8a)",
            "working_directory" to "/workspace",
            "workspace_path" to activeWorkspace.absolutePath,
            "exit_code" to result.exitCode,
            "timed_out" to result.timedOut,
            "duration_ms" to result.durationMs,
            "output" to result.output,
        )
    }

    private fun downloadFile(args: Map<String, Any>): Map<String, Any> {
        val url = args.string("url")
        if (url.isBlank()) return failure("URL 不能为空")
        val target = workspacePaths.downloadTarget(args)
            ?: return failure("保存路径超出会话工作区")
        withHttpResponse(Request.Builder().url(url).get().build()) { response ->
            if (!response.isSuccessful) return failure("下载失败: HTTP ${response.code}")
            val body = response.body ?: return failure("下载响应为空")
            val contentLength = body.contentLength()
            if (contentLength > 50L * 1024 * 1024) return failure("文件超过 50MB 限制")
            val created = !target.exists()
            ProjectFileHistory.capture(workspace, target)
            body.byteStream().use { it.saveLimitedDownload(target, 50L * 1024 * 1024) }
            recordChangedPath(relativeWorkspacePath(target), created = created)
        }
        return success(
            "path" to relativeWorkspacePath(target),
            "absolute_path" to target.canonicalPath,
            "size" to target.length(),
            "_file_path" to target.canonicalPath,
            "_file_name" to target.name
        )
    }

    private fun sendMessage(args: Map<String, Any>): Map<String, Any> {
        val content = args.string("content")
        if (content.isBlank()) return failure("消息内容不能为空")
        return success("_send_message" to content)
    }

    /** 列出已导入表情：查询为空时返回全部（有上限），并按关键词过滤。 */
    private suspend fun listStickers(args: Map<String, Any>): Map<String, Any> {
        val query = args.string("query").trim()
        val all = runCatching { ServiceContainer.unified.listStickers() }.getOrDefault(emptyList())
        if (all.isEmpty()) {
            return success(
                "count" to 0,
                "names" to emptyList<String>(),
                "instruction" to "当前没有已导入的表情包；如需发送表情，请先让用户在「更多 → 表情包」中导入。"
            )
        }
        val names = all
            .asSequence()
            .map { it.name }
            .filter { query.isBlank() || it.contains(query, ignoreCase = true) }
            .distinct()
            .take(MAX_STICKER_LIST_ITEMS)
            .toList()
        return if (names.isEmpty()) {
            success("count" to 0, "names" to emptyList<String>(), "query" to query)
        } else {
            success(
                "count" to names.size,
                "names" to names,
                "instruction" to "调用 send_sticker 时必须使用上面列出的名称原文。"
            )
        }
    }

    /**
     * 发送表情：只做名称校验并回传 `_sticker_name`，由管线把它写入最终回复正文的
     * `[名称]` 标记，聊天界面据此渲染表情原图。
     */
    private suspend fun sendSticker(args: Map<String, Any>): Map<String, Any> {
        val name = args.string("name").trim()
        if (name.isBlank()) return failure("表情名称不能为空，可先用 list_stickers 查询")
        val sticker = runCatching { ServiceContainer.unified.findStickerByName(name) }.getOrNull()
            ?: return failure("未找到表情「$name」，请先用 list_stickers 查询可用的名称")
        return success(
            "_sticker_name" to sticker.name,
            "sent" to true,
            "instruction" to "表情已发送，无需在回复里再用文字描述该表情。"
        )
    }

    /**
     * view_sticker：查看一张已导入表情的图片内容。
     *
     * 对话模型支持视觉时，把表情原图以 data URI 注入工具结果（_image_urls），
     * 由本轮模型自己观察；不支持视觉时退回 [understandImage] 的视觉模型识别。
     */
    private suspend fun viewSticker(args: Map<String, Any>): Map<String, Any> {
        val name = args.string("name").trim()
        if (name.isBlank()) return failure("表情名称不能为空，可先用 list_stickers 查询")
        val question = args.string("question").ifBlank { "请描述这张表情图片的画面与含义。" }
        val sticker = runCatching { ServiceContainer.unified.findStickerByName(name) }.getOrNull()
            ?: return failure("未找到表情「$name」，请先用 list_stickers 查询可用的名称")
        val file = findStickerFileByName(sticker.name)
            ?: return failure("表情「${sticker.name}」的图片文件不存在，可能已被清理")
        val dataUri = stickerFileToDataUri(file)
            ?: return failure("表情「${sticker.name}」的图片过大或无法读取")
        if (!supportsVision) {
            return understandImage(mapOf("image_url" to dataUri, "question" to question))
        }
        android.util.Log.i("LocalAgentTool", "view_sticker: 表情原图已注入上下文 | name=${sticker.name}")
        return success(
            "name" to sticker.name,
            "question" to question,
            "note" to "表情图片已注入当前对话上下文，请直接观察图片回答 question，不要声称无法查看图片。",
            "_image_urls" to listOf(dataUri)
        )
    }

    private fun thinkingHistory(args: Map<String, Any>): Map<String, Any> {
        val limit = args.int("limit", 10).coerceIn(1, 50)
        return success("history" to thinkingHistoryProvider(limit))
    }

    /** 调用已配置的图片生成模型，并由会话调用方将结果关联到最终 AI 回复。 */
    private suspend fun generateImage(args: Map<String, Any>): Map<String, Any> {
        val prompt = args.string("prompt").trim()
        if (prompt.isBlank()) return failure("prompt 不能为空")
        val size = args.string("size").trim().ifBlank { "1024x1024" }
        if (size !in imageGenerationSizes) {
            return failure("size 仅支持：${imageGenerationSizes.joinToString("、")}")
        }
        val count = args.int("n", 1).coerceIn(1, 4)

        return when (val result = imageGenerator(prompt, size, count)) {
            is Resource.Success -> {
                if (result.data.isEmpty()) return failure("图片生成未返回任何结果")
                try {
                    generatedImagesSink(prompt, result.data)
                } catch (error: Exception) {
                    return failure("图片生成成功，但保存到会话失败: ${error.message}")
                }
                val images = result.data.mapIndexed { index, image ->
                    mapOf(
                        "index" to index + 1,
                        "mime_type" to image.mimeType,
                        "model_id" to image.usedModelId,
                        "model_name" to image.usedModelName
                    )
                }
                success(
                    "prompt" to prompt,
                    "size" to size,
                    "images" to images,
                    "displayed_in_chat" to true,
                    "instruction" to "图片会附加在本轮 AI 回复下方，请用自然语言告知用户生成完成，不要输出本地 URI 或 Markdown 图片链接。"
                )
            }

            is Resource.Error -> failure(result.message ?: "图片生成失败")
            is Resource.Loading -> failure("图片生成仍在处理中")
        }
    }

    /**
     * read_image：读取工作区图片（也支持 http(s) URL 和 data URI）。
     *
     * 对话模型支持视觉时，直接把图片以 data URI 附加到工具结果（_image_urls），
     * 注入当前会话上下文由本轮模型自己观察，不再调用视觉模型多跑一轮；
     * 对话模型不支持视觉时，退回 [understandImage] 的视觉模型识别。
     */
    private fun readImage(args: Map<String, Any>): Map<String, Any> {
        val input = args.workspacePath()
        if (input.isBlank()) return failure("path 不能为空")
        val question = args.string("question").ifBlank { "请描述这张图片的内容。" }
        if (!supportsVision) {
            return understandImage(mapOf("image_url" to input, "question" to question))
        }
        val resolvedUrl = resolveImageUrlForVision(input) ?: run {
            android.util.Log.w("LocalAgentTool", "read_image: 无法解析图片路径: $input")
            val available = listWorkspaceImages()
            val hint = if (available.isEmpty()) {
                "工作区中没有可用图片"
            } else {
                "工作区可用图片: ${available.joinToString(", ")}"
            }
            return failure("无法解析图片路径: $input（仅支持工作区内文件或 http URL）。$hint")
        }
        android.util.Log.i(
            "LocalAgentTool",
            "read_image: 图片直接注入上下文 | input=${input.take(100)} | " +
                "resolved=${if (resolvedUrl.startsWith("data:")) "data:${resolvedUrl.length}字符" else resolvedUrl.take(100)}"
        )
        return success(
            "path" to input,
            "question" to question,
            "note" to "图片已注入当前对话上下文，请直接观察图片回答 question，不要声称无法查看图片。",
            "_image_urls" to listOf(resolvedUrl)
        )
    }

    /**
     * 图片理解工具：调用 vision 模型识别图片内容。
     *
     * image_url 支持以下形式：
     * - http/https URL：直接传给 vision API
     * - data URI：直接传给 vision API
     * - 工作区相对路径（如 "photo.png"）：解析为绝对路径后转 base64 data URI
     * - 工作区绝对路径：转 base64 data URI（仅允许工作区内文件）
     */
    private fun understandImage(args: Map<String, Any>): Map<String, Any> {
        val imageUrl = args.string("image_url")
        if (imageUrl.isBlank()) return failure("image_url 不能为空")
        val question = args.string("question").ifBlank { "请描述这张图片的内容。" }
        val describer = visionDescriber ?: run {
            android.util.Log.w("LocalAgentTool", "understand_image: visionDescriber 为 null（未注入视觉识别回调）")
            return failure("视觉识别运行时不可用（未注入视觉识别回调）")
        }

        // 先尝试解析图片路径
        val resolvedUrl = resolveImageUrlForVision(imageUrl)
        if (resolvedUrl == null) {
            android.util.Log.w("LocalAgentTool", "understand_image: 无法解析图片路径: $imageUrl")
            // 列出工作区中可用的图片文件，帮助 AI 修正参数
            val available = listWorkspaceImages()
            val hint = if (available.isEmpty()) {
                "工作区中没有可用图片"
            } else {
                "工作区可用图片: ${available.joinToString(", ")}"
            }
            return failure("无法解析图片路径: $imageUrl（仅支持工作区内文件或 http URL）。$hint")
        }

        android.util.Log.i("LocalAgentTool", "understand_image: 开始识别 | input=${imageUrl.take(100)} | resolved=${if (resolvedUrl.startsWith("data:")) "data:${resolvedUrl.length}字符" else resolvedUrl.take(100)} | question=${question.take(60)}")

        return try {
            val desc = describer.invoke(resolvedUrl, question).trim()
            android.util.Log.i("LocalAgentTool", "understand_image: 识别完成 | 结果长度=${desc.length} | 含失败标记=${desc.contains(com.nekobot.app.data.local.VISION_FAILURE_MARKER)}")
            // 检查是否为失败标记文本，若是则返回失败
            if (desc.isBlank()) {
                failure("视觉模型返回了空描述")
            } else if (desc.contains(com.nekobot.app.data.local.VISION_FAILURE_MARKER)) {
                failure("视觉模型返回失败: $desc")
            } else {
                success(
                    "description" to desc,
                    "image_url" to imageUrl,
                    "resolved_url_kind" to when {
                        resolvedUrl.startsWith("data:") -> "data_uri"
                        resolvedUrl.startsWith("http") -> "http_url"
                        else -> "file"
                    }
                )
            }
        } catch (e: Exception) {
            android.util.Log.e("LocalAgentTool", "understand_image: 异常: ${e.message}", e)
            failure("视觉识别失败: ${e.message}")
        }
    }

    /** 列出工作区中可用的图片文件名（用于错误提示）。 */
    private fun listWorkspaceImages(): List<String> {
        val root = workspace ?: return emptyList()
        if (!root.isDirectory) return emptyList()
        val imageExt = setOf("jpg", "jpeg", "png", "gif", "bmp", "webp", "svg")
        return root.listFiles()
            ?.filter { it.isFile && it.extension.lowercase(Locale.ROOT) in imageExt }
            ?.map { it.name }
            ?.sorted()
            ?: emptyList()
    }

    /** 将图片输入解析为 vision API 可接受的 URL（http URL 或 data URI）。 */
    private fun resolveImageUrlForVision(input: String): String? {
        // http/https URL 或 data URI 直接返回
        if (input.startsWith("http://") || input.startsWith("https://") || input.startsWith("data:")) {
            return input
        }
        // 尝试作为工作区路径解析（支持相对路径、绝对路径、仅文件名）
        val target = resolveWorkspacePath(input, allowRoot = false)
            ?: resolveWorkspacePath(input.substringAfterLast('/'), allowRoot = false)
            ?: resolveWorkspacePath(input.substringAfterLast('\\'), allowRoot = false)
            ?: return null
        if (!target.isFile) return null
        return fileToDataUri(target)
    }

    /** 读取图片文件并转为 base64 data URI。 */
    private fun fileToDataUri(file: File): String? {
        return try {
            if (file.length() > 20L * 1024 * 1024) return null  // 20MB 限制
            val mime = when (file.extension.lowercase(Locale.ROOT)) {
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                "gif" -> "image/gif"
                "bmp" -> "image/bmp"
                "webp" -> "image/webp"
                "svg" -> "image/svg+xml"
                else -> "image/jpeg"
            }
            val base64 = android.util.Base64.encodeToString(file.readBytes(), android.util.Base64.NO_WRAP)
            "data:$mime;base64,$base64"
        } catch (e: Exception) { null }
    }

    private fun writeWorkspaceFile(args: Map<String, Any>): Map<String, Any> {
        val target = resolveWorkspacePath(args.workspacePath())
            ?: return failure("路径为空或超出会话工作区")
        val created = !target.exists()
        ProjectFileHistory.capture(workspace, target)
        target.parentFile?.mkdirs()
        target.writeText(args.string("content"), Charsets.UTF_8)
        recordChangedPath(relativeWorkspacePath(target), created = created)
        return success(
            "path" to relativeWorkspacePath(target),
            "absolute_path" to target.canonicalPath,
            "size" to target.length()
        )
    }

    /**
     * workspace_edit_file：对工作区内已存在文件做精准局部编辑（替换 old_string 为 new_string）。
     * 与 file_edit 行为对齐：默认要求原文本只出现一次；replace_all=true 时替换全部匹配。
     * 避免整文件重写，减少上下文 token 占用与误覆盖风险。
     */
    private fun editWorkspaceFile(args: Map<String, Any>): Map<String, Any> {
        val target = resolveWorkspacePath(args.workspacePath())
            ?: return failure("路径为空或超出会话工作区")
        if (!target.isFile) return failure("文件不存在")
        if (!args.containsKey("old_string")) return failure("workspace_edit_file 缺少 old_string")
        if (!args.containsKey("new_string")) return failure("workspace_edit_file 缺少 new_string")
        val oldString = args.string("old_string")
        if (oldString.isEmpty()) return failure("old_string 不能为空")
        val newString = args.string("new_string")
        val original = target.readText(Charsets.UTF_8)
        val occurrences = Regex(Regex.escape(oldString)).findAll(original).count()
        if (occurrences == 0) return failure("未找到要替换的原文本")
        val replaceAll = args.boolean("replace_all")
        if (!replaceAll && occurrences > 1) {
            return failure("原文本出现 $occurrences 次；请提供更精确的 old_string 或设置 replace_all=true")
        }
        val updated = if (replaceAll) {
            original.replace(oldString, newString)
        } else {
            original.replaceFirst(oldString, newString)
        }
        ProjectFileHistory.capture(workspace, target)
        target.writeText(updated, Charsets.UTF_8)
        recordChangedPath(relativeWorkspacePath(target))
        return success(
            "path" to relativeWorkspacePath(target),
            "absolute_path" to target.canonicalPath,
            "replacements" to if (replaceAll) occurrences else 1,
            "size" to target.length()
        )
    }

    private fun writeLinuxWorkspaceFile(args: Map<String, Any>): Map<String, Any> {
        val target = resolveWorkspacePath(args.workspacePath())
            ?: return failure("路径为空或超出 /workspace")
        if (!args.containsKey("content")) return failure("file_write 缺少 content")
        val created = !target.exists()
        ProjectFileHistory.capture(workspace, target)
        target.parentFile?.mkdirs()
        val content = args.string("content")
        if (args.boolean("append")) {
            target.appendText(content, Charsets.UTF_8)
        } else {
            target.writeText(content, Charsets.UTF_8)
        }
        recordChangedPath(relativeWorkspacePath(target), created = created)
        return success(
            "path" to "/workspace/${relativeWorkspacePath(target)}",
            "absolute_path" to target.canonicalPath,
            "size" to target.length(),
            "appended" to args.boolean("append")
        )
    }

    private fun editLinuxWorkspaceFile(args: Map<String, Any>): Map<String, Any> {
        val target = resolveWorkspacePath(args.workspacePath())
            ?: return failure("路径为空或超出 /workspace")
        if (!target.isFile) return failure("文件不存在")
        if (!args.containsKey("old_string")) return failure("file_edit 缺少 old_string")
        if (!args.containsKey("new_string")) return failure("file_edit 缺少 new_string")
        val oldString = args.string("old_string")
        if (oldString.isEmpty()) return failure("old_string 不能为空")
        val newString = args.string("new_string")
        val original = target.readText(Charsets.UTF_8)
        val occurrences = Regex(Regex.escape(oldString)).findAll(original).count()
        if (occurrences == 0) return failure("未找到要替换的原文本")
        val replaceAll = args.boolean("replace_all")
        if (!replaceAll && occurrences > 1) {
            return failure("原文本出现 $occurrences 次；请提供更精确的 old_string 或设置 replace_all=true")
        }
        val updated = if (replaceAll) {
            original.replace(oldString, newString)
        } else {
            original.replaceFirst(oldString, newString)
        }
        ProjectFileHistory.capture(workspace, target)
        target.writeText(updated, Charsets.UTF_8)
        recordChangedPath(relativeWorkspacePath(target))
        return success(
            "path" to "/workspace/${relativeWorkspacePath(target)}",
            "absolute_path" to target.canonicalPath,
            "replacements" to if (replaceAll) occurrences else 1,
            "size" to target.length()
        )
    }

    private fun readWorkspaceFile(args: Map<String, Any>): Map<String, Any> {
        val target = resolveWorkspacePath(args.workspacePath())
            ?: return failure("路径为空或超出会话工作区")
        if (!target.isFile) return failure("文件不存在")

        // 参数：max_chars 缺省（或 0）时取统一的工具输出上限（设置 → Agent 设置）。
        // 收敛上限的原因：单次读取十几万字会瞬间吃掉小窗口模型的整轮预算，
        // 也会让后续每次工具轮次都重复携带这段内容。长文件应配合 start_line/end_line 分段读取。
        val limit = AgentToolLimits.toolOutputChars()
        val maxChars = AgentToolLimits.resolveRequestedMaxChars(args.int("max_chars", 0), limit)
        // 行号参数：1-based，含两端；未指定时覆盖整个文件
        val startLine = args.int("start_line", 1).coerceAtLeast(1)
        val endLine = args.int("end_line", 0) // 0 或负数 → 读到末尾

        // 一次性读全文（UTF-8），按需切片
        val fullText = target.readText(Charsets.UTF_8)
        val totalChars = fullText.length
        val totalLines: Int

        // 统一按行切片：用 \r?\n 切分，每行保留行尾换行符（末行除外）
        val rawLines: List<String> = fullText.split(Regex("\\r?\\n"))
        // 若原文以换行结尾，split 会产生末尾空串，丢弃以保持"行数=换行数+1"的语义
        val allLines: List<String> = when {
            fullText.isEmpty() -> emptyList()
            rawLines.isNotEmpty() && rawLines.last().isEmpty() ->
                rawLines.subList(0, rawLines.size - 1).map { it + "\n" }
            else -> rawLines.mapIndexed { i, line ->
                if (i < rawLines.lastIndex) line + "\n" else line
            }
        }
        totalLines = allLines.size

        // 选取行范围（1-based，含两端；未指定则覆盖整个文件）
        val from = (startLine - 1).coerceIn(0, allLines.size)
        val to = when {
            endLine <= 0 -> allLines.size
            else -> endLine.coerceIn(startLine, allLines.size)
        }
        val sliced: String = if (from >= to) "" else allLines.subList(from, to).joinToString("")

        // 应用字符上限截断
        val truncated: Boolean = sliced.length > maxChars
        val content: String = if (truncated) sliced.take(maxChars) else sliced

        val basePairs: List<Pair<String, Any>> = listOf(
            "path" to relativeWorkspacePath(target),
            "absolute_path" to target.canonicalPath,
            "content" to content,
            "truncated" to truncated,
            "total_chars" to totalChars,
            "total_lines" to totalLines,
            "start_line" to startLine,
            "end_line" to if (endLine <= 0) totalLines else endLine.coerceAtMost(totalLines)
        )
        // 截断时附加明确提示：长文件建议按行区间继续读取，而不是把整个文件塞进上下文。
        val allPairs = if (truncated) {
            basePairs + ("hint" to "内容已截断（仅返回 ${content.length}/$totalChars 字符）。" +
                "建议优先用 grep/start_line 定位需要的部分；确需完整内容时请提高" +
                "「设置 → Agent 设置 → 工具输出截断字符数」（当前上限 $limit 字符）后重新调用，" +
                "不要反复分片读取同一文件。")
        } else {
            basePairs
        }
        return success(*allPairs.toTypedArray())
    }

    private fun deleteWorkspaceFile(args: Map<String, Any>): Map<String, Any> {
        val target = resolveWorkspacePath(args.workspacePath())
            ?: return failure("路径为空或超出会话工作区")
        if (!target.exists()) return failure("文件不存在")
        if (target.isDirectory && target.listFiles()?.isNotEmpty() == true) {
            return failure("不允许删除非空目录")
        }
        val relativePath = relativeWorkspacePath(target)
        val absolutePath = target.canonicalPath
        ProjectFileHistory.capture(workspace, target)
        return if (target.delete()) {
            recordChangedPath(relativePath)
            com.nekobot.app.data.local.WorkspaceSetProvenance.forgetForRoot(workspace, relativePath)
            success("path" to relativePath, "absolute_path" to absolutePath)
        }
        else failure("删除失败")
    }

    private fun listWorkspaceFiles(args: Map<String, Any>): Map<String, Any> {
        val target = resolveWorkspacePath(args.workspacePath(), allowRoot = true)
            ?: return failure("路径超出会话工作区")
        if (!target.exists()) target.mkdirs()
        if (!target.isDirectory) return failure("目标不是目录")
        val files = target.listFiles()
            ?.sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase(Locale.ROOT) }))
            ?.take(200)
            ?.map {
                mapOf(
                    "name" to it.name,
                    "path" to relativeWorkspacePath(it),
                    "absolute_path" to it.canonicalPath,
                    "directory" to it.isDirectory,
                    "size" to if (it.isFile) it.length() else 0L
                )
            }
            .orEmpty()
        return success(
            "path" to relativeWorkspacePath(target),
            "absolute_path" to target.canonicalPath,
            "files" to files
        )
    }

    private fun sendWorkspaceFile(args: Map<String, Any>): Map<String, Any> {
        val target = resolveWorkspacePath(args.workspacePath())
            ?: return failure("路径为空或超出会话工作区")
        if (!target.isFile) return failure("文件不存在")
        return success(
            "path" to relativeWorkspacePath(target),
            "absolute_path" to target.canonicalPath,
            "_file_path" to target.canonicalPath,
            "_file_name" to target.name
        )
    }

    private fun extractWorkspaceEpub(args: Map<String, Any>): Map<String, Any> {
        val source = resolveWorkspacePath(args.workspacePath())
            ?: return failure("路径为空或超出会话工作区")
        if (!source.isFile) return failure("EPUB 文件不存在")
        if (!source.extension.equals("epub", ignoreCase = true)) {
            return failure("输入文件必须是 EPUB 格式")
        }

        val output = workspacePaths.epubOutput(args)
            ?: return failure("输出路径为空或超出会话工作区")
        if (!output.extension.equals("txt", ignoreCase = true)) {
            return failure("输出文件必须使用 .txt 扩展名")
        }

        val created = !output.exists()
        ProjectFileHistory.capture(workspace, output)
        val result = EpubTextExtractor.extract(source, output)
        recordChangedPath(relativeWorkspacePath(output), created = created)
        return success(
            "source_path" to relativeWorkspacePath(source),
            "source_absolute_path" to source.canonicalPath,
            "path" to relativeWorkspacePath(output),
            "absolute_path" to output.canonicalPath,
            "size" to output.length(),
            "chapter_count" to result.chapterCount,
            "character_count" to result.characterCount
        )
    }

    private fun workspaceFileInfo(args: Map<String, Any>): Map<String, Any> {
        val target = resolveWorkspacePath(args.workspacePath())
            ?: return failure("路径为空或超出会话工作区")
        if (!target.exists()) return failure("文件不存在")
        return success(
            "path" to relativeWorkspacePath(target),
            "absolute_path" to target.canonicalPath,
            "name" to target.name,
            "directory" to target.isDirectory,
            "size" to if (target.isFile) target.length() else 0L,
            "last_modified" to target.lastModified()
        )
    }

    /** 放在实际执行入口，文字 Agent、子代理和实时语音都必须经过此检查。 */
    private suspend fun authorizeWorkspaceMutation(toolName: String, args: Map<String, Any>): Boolean {
        val path = workspacePaths.sharedMutationPath(toolName, args) ?: return true
        val deleting = toolName == "workspace_delete_file"
        return authorizationManager.requestToolAuthorization(
            sessionId = sessionId,
            toolName = toolName,
            fingerprintArgument = if (deleting) path else path.substringBeforeLast('/', path),
            message = if (deleting) "本地 Agent 请求删除共享工作区文件：$path" else "本地 Agent 请求写入共享工作区：$path",
            onRequest = onConfirmationRequired
        )
    }

    private fun resolveWorkspacePath(path: String, allowRoot: Boolean = false): File? =
        workspacePaths.resolve(path, allowRoot)

    private fun relativeWorkspacePath(file: File): String = workspacePaths.relative(file)

    /** 记录一次成功变更的相对路径（去重保序）。 */
    private fun recordChangedPath(relativePath: String, created: Boolean = false, captureVersion: Boolean = true) {
        if (relativePath.isNotBlank() && relativePath != ".") {
            val normalized = relativePath.removePrefix("/workspace/")
            changedPaths.add(normalized)
            if (captureVersion && workspace != null && !normalized.startsWith("shared://")) {
                val file = File(workspace, normalized)
                ProjectFileHistory.capture(workspace, file, deleted = !file.exists())
            }
            if (!created) return
            // 只登记新文件。修改共享文件不转移归属。
            com.nekobot.app.data.local.WorkspaceSetProvenance.recordForRoot(
                workspace,
                sessionId,
                normalized
            )
        }
    }

    /**
     * 工作区文件快照：相对路径 → (size, lastModified)。
     * 覆盖会话工作区（exec 沙盒挂载点）与共享工作区两个根；共享工作区文件以
     * shared:// 前缀记录，与 workspace_* 工具的相对路径语义一致。
     * 跳过 .git 内部，避免把仓库元数据当变更。
     * 大数据量时截断扫描，保证 exec 高频调用不卡顿。
     */
    internal fun snapshotWorkspaceFiles(): Map<String, Pair<Long, Long>> {
        val result = LinkedHashMap<String, Pair<Long, Long>>()
        val MAX_SNAPSHOT_FILES = 20_000
        val MAX_SNAPSHOT_DEPTH = 24
        fun walk(dir: File, prefix: String, depth: Int, shared: Boolean) {
            if (result.size >= MAX_SNAPSHOT_FILES || depth > MAX_SNAPSHOT_DEPTH) return
            val children = dir.listFiles() ?: return
            for (child in children) {
                if (result.size >= MAX_SNAPSHOT_FILES) return
                val name = child.name
                if (name == ".git" || java.nio.file.Files.isSymbolicLink(child.toPath())) continue
                val rel = if (prefix.isEmpty()) name else "$prefix/$name"
                val key = if (shared) "shared://$rel" else rel
                if (child.isDirectory) {
                    walk(child, rel, depth + 1, shared)
                } else if (child.isFile) {
                    result[key] = child.length() to child.lastModified()
                }
            }
        }
        workspace?.takeIf { it.isDirectory }?.let { walk(it, "", 0, false) }
        sharedWorkspace?.takeIf { it.isDirectory }?.let { walk(it, "", 0, true) }
        return result
    }

    /** 对比 exec 前后快照，把新增/修改/删除的文件纳入 [changedPaths]。 */
    internal fun recordWorkspaceChanges(before: Map<String, Pair<Long, Long>>) {
        val after = snapshotWorkspaceFiles()
        val keys = LinkedHashSet<String>()
        keys.addAll(before.keys)
        keys.addAll(after.keys)
        for (rel in keys) {
            val prev = before[rel]
            val next = after[rel]
            if (prev == next) continue // 均不存在或完全一致
            // 命令的版本由 beforeCommand / afterCommand 有界采集，避免批量生成文件时逐个读写历史。
            recordChangedPath(rel, captureVersion = false)
            if (next == null && !rel.startsWith("shared://")) {
                com.nekobot.app.data.local.WorkspaceSetProvenance.forgetForRoot(workspace, rel)
            }
        }
    }

    /** 当前会话已成功变更的工作区相对路径快照（诊断与测试共用）。 */
    fun currentChangedPaths(): Set<String> = changedPaths.toSet()

    /**
     * 已记录变更路径对应的真实文件绝对路径。
     *
     * 实时 git 监控用它来定位工作区之外的仓库（共享工作区 / 共享存储里的项目），
     * 仅作为仓库发现线索——卡片展示的仍是仓库相对 HEAD 的全部更改。
     */
    fun changedAbsolutePaths(): List<String> =
        changedPaths.mapNotNull { path -> runCatching { resolveChangedFile(path)?.path }.getOrNull() }

    /**
     * 计算已变更文件（会话工作区 / 共享工作区 / 绝对路径）的 git 变更摘要。
     * - 仅本地 Agent 模式、且变更文件位于 git 追踪目录时才返回非空。
     * - 无变更路径、无可追踪 git 仓库或 HEAD 缺失时返回 null（UI 不渲染）。
     * 内部自行容错，绝不会抛异常。
     */
    fun currentGitDiffSummary(): GitDiffSummary? {
        val root = workspace ?: return null
        if (changedPaths.isEmpty()) return null
        return try {
            // changedPaths 可能是 workspace 相对路径、shared:// 前缀路径或绝对路径，
            // 统一解析为实际文件后交给差异引擎，保证共享工作区等沙箱外变更也能出卡片
            val files = changedPaths.mapNotNull { resolveChangedFile(it) }
            if (files.isEmpty()) return null
            WorkspaceGitDiff.summarize(root, files.map { it.canonicalPath })
        } catch (e: Exception) {
            null
        }
    }

    /** 把已记录的变更路径（相对路径 / shared:// 前缀 / 绝对路径）解析为实际文件。 */
    private fun resolveChangedFile(path: String): File? {
        val trimmed = path.trim()
        if (trimmed.isEmpty() || trimmed == ".") return null
        return when {
            trimmed.startsWith("shared://", ignoreCase = true) -> {
                val shared = sharedWorkspace ?: return null
                val rel = trimmed.removePrefix("shared://")
                    .replace('\\', '/')
                    .removePrefix("/")
                if (rel.isBlank()) return null
                File(shared, rel).canonicalFile
            }
            trimmed.startsWith("/") -> File(trimmed).canonicalFile
            else -> {
                val root = workspace ?: return null
                File(root, trimmed.removePrefix("/workspace/")).canonicalFile
            }
        }
    }

    private fun fetchText(url: String): String {
        return withHttpResponse(
            Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 NekoBot-Android")
                .get()
                .build()
        ) { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            response.body?.string().orEmpty()
        }
    }

    private inline fun <T> withHttpResponse(
        request: Request,
        block: (okhttp3.Response) -> T
    ): T {
        val call = generationController.track(httpClient.newCall(request))
        return try {
            call.execute().use(block)
        } finally {
            generationController.release(call)
        }
    }

    private fun stripMarkup(raw: String): String = raw
        .replace(Regex("""(?is)<(script|style).*?>.*?</\1>"""), " ")
        .replace(Regex("""(?s)<[^>]+>"""), " ")
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace(Regex("""\s+"""), " ")
        .trim()

    private fun Map<String, Any>.string(key: String): String = this[key]?.toString().orEmpty()

    /** 兼容原仓库与不同模型常用的 filename/file_path 参数名。 */
    private fun Map<String, Any>.workspacePath(): String = agentWorkspacePath()

    private fun Map<String, Any>.int(key: String, default: Int): Int =
        (this[key] as? Number)?.toInt() ?: this[key]?.toString()?.toIntOrNull() ?: default

    private fun Map<String, Any>.boolean(key: String, default: Boolean = false): Boolean =
        when (val value = this[key]) {
            is Boolean -> value
            is Number -> value.toInt() != 0
            is String -> value.equals("true", ignoreCase = true) || value == "1"
            else -> default
        }

    private fun success(vararg values: Pair<String, Any>): Map<String, Any> =
        buildMap {
            put("success", true)
            values.forEach { (key, value) -> put(key, value) }
        }

    private fun failure(message: String, vararg values: Pair<String, Any>): Map<String, Any> =
        buildMap {
            put("success", false)
            put("error", message)
            values.forEach { (key, value) -> put(key, value) }
        }

    private fun stoppedFailure(vararg values: Pair<String, Any>): Map<String, Any> =
        failure("生成已停止", "stopped" to true, *values)
}
