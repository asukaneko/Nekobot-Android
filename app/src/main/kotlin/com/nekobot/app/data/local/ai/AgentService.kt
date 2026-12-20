package com.nekobot.app.data.local.ai

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import com.nekobot.app.R

/**
 * 同一批次内允许并行执行的只读工具上限。
 *
 * 模型经常一次请求多个互不依赖的读取（多个文件、多个数据库列表）；串行执行会把
 * 一次模型调用的耗时放大成数倍。上限避免一次打满执行器与网络。
 */
private const val MAX_PARALLEL_TOOL_CALLS = 4

/**
 * 可并行的“无副作用”工具白名单（严格只读）。
 *
 * 保守起见只列确定不产生副作用的读取类工具：任何写文件、改状态、发消息、执行命令、
 * 操作界面或调用外部系统的工具都不在内（包括 MCP 工具，其副作用未知）。
 */
internal val parallelSafeToolIds = setOf(
    "file_read",
    "workspace_read_file",
    "workspace_file_info",
    "workspace_list_files",
    "workspace_parse_file",
    "grep",
    "glob",
    "http_get",
    "web_fetch",
    "search_web",
    "get_weather",
    "get_date_time",
    "read_image",
    "skill_list",
    "skill_view",
    "skill_read",
    "skill_get_info",
    "get_session_thinking_history",
    "agent_memory_read",
    "agent_recall_search",
    "agent_history_search",
    "agent_history_read",
    "android_device_info",
    "android_battery_status",
    "android_clipboard_read",
    "android_accessibility_status",
    "android_list_apps"
)

/** 判断某个工具是否可以在同一批次内与其他只读工具并行执行。 */
internal fun isParallelSafeTool(toolName: String): Boolean {
    if (toolName.isBlank()) return false
    if (toolName in parallelSafeToolIds) return true
    // 数据库只读前缀（db_list_* / db_get_* / db_token_*）由命名约定保证只读。
    return toolName.startsWith("db_list_") ||
        toolName.startsWith("db_get_") ||
        toolName.startsWith("db_token_")
}

/**
 * 从 [from] 开始取出一个可并行执行的批次：
 * 连续多个只读工具（最多 [MAX_PARALLEL_TOOL_CALLS] 个）构成一批，其余情况只返回单个调用。
 */
internal fun nextParallelToolBatch(
    toolCalls: List<Map<String, Any>>,
    from: Int
): List<Map<String, Any>> {
    if (from !in toolCalls.indices) return emptyList()
    if (!isParallelSafeTool((toolCalls[from]["name"] as? String).orEmpty())) {
        return listOf(toolCalls[from])
    }
    val batch = mutableListOf<Map<String, Any>>()
    var index = from
    while (index < toolCalls.size && batch.size < MAX_PARALLEL_TOOL_CALLS) {
        val call = toolCalls[index]
        if (!isParallelSafeTool((call["name"] as? String).orEmpty())) break
        batch.add(call)
        index++
    }
    return batch
}

/** 并行批次内单次工具执行的结果；[exitContent] 非空表示工具要求提前结束本轮（ToolLoopExit）。 */
private data class ToolCallOutcome(
    val toolCall: Map<String, Any>,
    val result: Map<String, Any>,
    val exitContent: String?,
    /** 写操作回执编号；只读工具或预检拦截为空。 */
    val operationId: String? = null,
    /** 结果未知/被回执拦截：本轮应暂停并补齐剩余调用的结构化响应。 */
    val operationPaused: Boolean = false
)

/**
 * Agent 服务：工具循环 + 上下文准备，对应原仓库 nbot/core/agent_service.py。
 *
 * 提供工具调用循环（model ↔ tool 多轮交互）和消息上下文预处理。
 */

private val agentGson = Gson()
private val toolCallHistoryType =
    object : TypeToken<List<Map<String, Any>>>() {}.type

private val requiredToolArguments = mapOf(
    "browser_use" to setOf("action"),
    "plugin_use" to setOf("action"),
    "android_step" to setOf("action"),
    "grep" to setOf("pattern"),
    "glob" to setOf("pattern"),
    "web_fetch" to setOf("url"),
    "shell_job" to setOf("action"),
    "subagent_get" to setOf("task_id"),
    "subagent_pause" to setOf("task_id"),
    "subagent_kill" to setOf("task_id"),
    "exec_command" to setOf("command"),
    "file_read" to setOf("path"),
    "file_write" to setOf("path", "content"),
    "file_edit" to setOf("path", "old_string", "new_string"),
    "read_image" to setOf("path"),
    "workspace_create_file" to setOf("path", "content"),
    "workspace_read_file" to setOf("path"),
    "workspace_edit_file" to setOf("path", "old_string", "new_string"),
    "workspace_delete_file" to setOf("path"),
    "workspace_send_file" to setOf("path")
)

/**
 * 兼容部分模型把 arguments 返回成 JSON 字符串，或漏掉末尾右花括号的情况。
 * 无法修复时保留空参数，由执行前校验生成可读错误，而不是让整个工具循环崩溃。
 */
internal fun normalizeAgentToolCall(toolCall: Map<String, Any>): Map<String, Any> {
    val normalized = toolCall.toMutableMap()
    normalized["name"] = toolCall["name"]?.toString()?.trim().orEmpty()
    val rawArguments = toolCall["arguments"]
    val arguments: Map<String, Any> = when (rawArguments) {
        is Map<*, *> -> rawArguments.entries
            .filter { it.key != null }
            .associate { it.key.toString() to (it.value ?: "") }
        is String -> parseToolArguments(rawArguments)
        else -> emptyMap()
    }
    normalized["arguments"] = arguments
    return normalized
}

/** 工具仍使用原始参数执行；历史消息和进度只保留脱敏后的模型配置字段。 */
internal fun sanitizeSensitiveAgentToolCall(toolCall: Map<String, Any>): Map<String, Any> {
    val name = toolCall["name"]?.toString().orEmpty()
    if (name !in setOf("db_create_ai_model", "db_update_ai_model")) return toolCall
    val arguments = toolCall["arguments"] as? Map<*, *> ?: return toolCall
    val sanitized = arguments.entries.associate { (rawKey, rawValue) ->
        val key = rawKey?.toString().orEmpty()
        val value = rawValue?.toString().orEmpty()
        key to when (key) {
            "api_key" -> if (value.isBlank()) "" else "[已隐藏]"
            "base_url" -> if (value.isBlank()) "" else sanitizeModelEndpointForHistory(value, includePath = true)
            "proxy_url" -> if (value.isBlank()) "" else sanitizeModelEndpointForHistory(value, includePath = false)
            else -> rawValue ?: ""
        }
    }
    return toolCall.toMutableMap().apply { put("arguments", sanitized) }
}

private fun sanitizeModelEndpointForHistory(raw: String, includePath: Boolean): String = runCatching {
    val uri = java.net.URI(raw.trim())
    val scheme = uri.scheme ?: return@runCatching "[已隐藏]"
    val host = uri.host ?: return@runCatching "[已隐藏]"
    val port = if (uri.port >= 0) ":${uri.port}" else ""
    val path = if (includePath) uri.rawPath.orEmpty() else ""
    "$scheme://$host$port$path"
}.getOrDefault("[已隐藏]")

/** 读取旧轨迹时也脱敏，避免升级前保存的凭据再次进入模型上下文。 */
internal fun sanitizeAgentToolHistoryMessage(message: Map<String, Any>): Map<String, Any> {
    val sanitized = message.toMutableMap()
    when (message["role"]?.toString()) {
        "assistant" -> {
            val calls = (message["tool_calls"] as? List<*>)?.map { rawCall ->
                val call = rawCall as? Map<*, *> ?: return@map rawCall
                val function = call["function"] as? Map<*, *> ?: return@map rawCall
                val name = function["name"]?.toString().orEmpty()
                if (name !in setOf("db_create_ai_model", "db_update_ai_model")) return@map rawCall
                val rawArguments = function["arguments"]
                val arguments = when (rawArguments) {
                    is Map<*, *> -> rawArguments.entries.associate { it.key.toString() to (it.value ?: "") }
                    is String -> parseToolArguments(rawArguments)
                    else -> emptyMap()
                }
                val safeArguments = if (arguments.isNotEmpty() || rawArguments == "{}") {
                    sanitizeSensitiveAgentToolCall(mapOf("name" to name, "arguments" to arguments))["arguments"]
                } else {
                    mapOf("api_key" to "[已隐藏]", "base_url" to "[已隐藏]", "proxy_url" to "[已隐藏]")
                }
                call.toMutableMap().apply {
                    put("function", function.toMutableMap().apply {
                        put("arguments", agentGson.toJson(safeArguments))
                    })
                }
            }
            if (calls != null) sanitized["tool_calls"] = calls
        }
        "tool" -> {
            val content = message["content"] as? String
            if (!content.isNullOrBlank()) sanitized["content"] = sanitizeCredentialJsonText(content)
        }
    }
    return sanitized
}

private fun sanitizeCredentialJsonText(raw: String): String = runCatching {
    val parsed = com.google.gson.JsonParser.parseString(raw)
    val sanitized = redactCredentialJson(parsed)
    // Gson accepts bare text as a primitive. Preserve ordinary tool output and
    // original JSON formatting unless a credential was actually redacted.
    if (sanitized == parsed) raw else agentGson.toJson(sanitized)
}.getOrDefault(raw)

private fun redactCredentialJson(element: com.google.gson.JsonElement): com.google.gson.JsonElement = when {
    element.isJsonObject -> com.google.gson.JsonObject().apply {
        element.asJsonObject.entrySet().forEach { (key, value) ->
            val replacement = when (key.lowercase()) {
                "api_key" -> if (value.asStringOrEmpty().isBlank()) value else
                    com.google.gson.JsonPrimitive("[已隐藏]")
                "base_url" -> redactJsonEndpoint(value, includePath = true)
                "proxy_url" -> redactJsonEndpoint(value, includePath = false)
                else -> redactCredentialJson(value)
            }
            add(key, replacement)
        }
    }
    element.isJsonArray -> com.google.gson.JsonArray().apply {
        element.asJsonArray.forEach { add(redactCredentialJson(it)) }
    }
    else -> element
}

private fun redactJsonEndpoint(
    element: com.google.gson.JsonElement,
    includePath: Boolean
): com.google.gson.JsonElement {
    if (!element.isJsonPrimitive || !element.asJsonPrimitive.isString) {
        return com.google.gson.JsonPrimitive("[已隐藏]")
    }
    val raw = element.asString
    return if (raw.isBlank()) element else
        com.google.gson.JsonPrimitive(sanitizeModelEndpointForHistory(raw, includePath))
}

private fun com.google.gson.JsonElement.asStringOrEmpty(): String =
    if (isJsonPrimitive && asJsonPrimitive.isString) asString else ""

@Suppress("UNCHECKED_CAST")
private fun parseToolArguments(raw: String): Map<String, Any> {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return emptyMap()
    val candidates = buildList {
        add(trimmed)
        if (trimmed.startsWith("{")) {
            val missingClosers = (trimmed.count { it == '{' } - trimmed.count { it == '}' })
                .coerceIn(0, 8)
            if (missingClosers > 0) add(trimmed + "}".repeat(missingClosers))
        }
    }
    return candidates.firstNotNullOfOrNull { candidate ->
        runCatching {
            agentGson.fromJson(candidate, Map::class.java) as? Map<String, Any>
        }.getOrNull()
    }.orEmpty()
}

internal fun validateAgentToolCall(toolCall: Map<String, Any>): String? {
    val name = toolCall["name"]?.toString()?.trim().orEmpty()
    if (name.isBlank()) return "工具调用缺少 name"
    @Suppress("UNCHECKED_CAST")
    val arguments = toolCall["arguments"] as? Map<String, Any> ?: emptyMap()
    val missing = requiredToolArguments[name].orEmpty().filter { key ->
        val value = if (key == "path") {
            arguments["path"] ?: arguments["filename"] ?: arguments["file_path"]
        } else {
            arguments[key]
        }
        value == null || (value is String && value.isBlank())
    }
    return if (missing.isEmpty()) null else "$name 缺少必填参数: ${missing.joinToString()}"
}

private class AgentToolLoopGuard(
    private val maxIdenticalCalls: Int = 5
) {
    private var previousSignature = ""
    private var identicalCount = 0

    fun inspect(toolCall: Map<String, Any>): String? {
        val signature = agentGson.toJson(
            mapOf(
                "name" to toolCall["name"],
                "arguments" to toolCall["arguments"]
            )
        )
        identicalCount = if (signature == previousSignature) identicalCount + 1 else 1
        previousSignature = signature
        return if (identicalCount >= maxIdenticalCalls) {
            "检测到连续 $identicalCount 次完全相同的工具调用，已停止以避免无进展循环。"
        } else null
    }
}

/**
 * 分派层工具超时的结果。
 *
 * 与工具自身的失败结果同构（`success=false` + `error`），额外带结构化字段：
 * - [AgentToolLimits.TIMEOUT_ERROR_CODE]：让模型和日志能区分"超时"与"业务失败"；
 * - `timeout_ms`：便于用户与诊断页判断是哪个上限被触发；
 * - `retryable=true`：超时通常是暂时性的，允许模型换个方式重试。
 */
internal fun toolTimeoutResult(toolName: String, limitMs: Long): Map<String, Any> {
    val seconds = (limitMs / 1000).coerceAtLeast(1)
    return mapOf(
        "success" to false,
        "error" to "工具 $toolName 超过 $seconds 秒仍未返回，已中断本次调用。可以换一种更小的操作重试，或向用户说明当前进度。",
        "error_code" to AgentToolLimits.TIMEOUT_ERROR_CODE,
        "timeout_ms" to limitMs,
        "retryable" to true,
        "tool" to toolName
    )
}

/**
 * 进度监测的外部等待信号：等待用户授权、后台任务或长命令时不把“暂时没有验收变化”算成停滞。
 * 这些字段只用于运行时判断，不写入用户可见正文。
 */
private fun Map<String, Any>.signalsWaitForUser(): Boolean {
    if (this["require_confirmation"] == true || this["waiting"] == true || this["needs_user"] == true) return true
    return this["status"]?.toString()?.lowercase() in setOf("waiting_user", "waiting", "authorization")
}

private fun Map<String, Any>.signalsBackgroundTask(): Boolean {
    if (this["background"] == true || this["job_id"] != null || this["task_id"] != null) return true
    return this["status"]?.toString()?.lowercase() in setOf("background", "running_async", "pending")
}

private fun Map<String, Any>.signalsLongRunning(): Boolean {
    if (this["running"] == true || this["in_progress"] == true) return true
    val status = this["status"]?.toString()?.lowercase()
    return status in setOf("running", "in_progress", "progress", "streaming")
}

private fun Map<String, Any>.signalsPagination(): Boolean {
    if (this["has_more"] == true || this["next_page"] != null || this["next_cursor"] != null) return true
    return this["done"] == false
}

// ============================================================================
// 异常类型
// ============================================================================

/** 工具循环主动退出（如需要用户确认） */
class ToolLoopExit(val finalContent: String) : Exception(finalContent)

/** 工具循环中模型调用错误，携带迭代索引 */
class ToolLoopModelError(val original: Throwable, val iteration: Int) : Exception(original.message ?: "")

// ============================================================================
// 数据类
// ============================================================================

/** 工具循环钩子 */
data class ToolLoopHooks(
    val onIterationStart: ((Int, List<Map<String, Any>>) -> Unit)? = null,
    val onToolStart: ((Map<String, Any>, String, Int, List<Map<String, Any>>) -> Unit)? = null,
    val onToolResult: ((Map<String, Any>, Map<String, Any>, String, Int, List<Map<String, Any>>) -> Map<String, Any>?)? = null,
    /** 一整批 tool_calls 都写入对应 tool 结果后的安全检查点。 */
    val onCheckpoint: ((Int, List<Map<String, Any>>) -> Unit)? = null,
    /** 裁剪后的有效上下文；持久化轨迹必须同步，否则 UI 和续跑会恢复裁剪前的正文。 */
    val onContextTrimmed: (suspend (List<Map<String, Any>>) -> Unit)? = null,
    /**
     * 本轮模型输出不是最终答复（循环将继续）时回调该轮正文。
     *
     * 模型常先输出一段回复再调用工具，这段正文会被下一轮输出覆盖，
     * 进度报告器借此把它完整留档到进度卡片。
     */
    val onIntermediateContent: ((String) -> Unit)? = null,
    /**
     * 工具循环每向本轮消息列表追加一条 assistant/tool 消息时立即回调。
     *
     * 落库动作必须发生在消息产生的当下，而不是等整轮结束：
     * 一轮任务可能有上百次工具调用，中断或进程回收时只有即时落库的内容能恢复。
     *
     * 第二个参数是生成该条 assistant 消息的那次模型调用的 Token 用量与模型（tool 行、注入的
     * 用户消息与旧路径为 null），实现方应与消息同一行落库，中断后仍可看到已产生的用量。
     */
    val onToolMessageAppended: ((Map<String, Any>, ModelCallUsage?) -> Unit)? = null,
    /**
     * 每一次模型调用完成（即每完成一轮工具决策）后立即回调该轮的 Token 用量与模型。
     *
     * 与 [onToolMessageAppended] 的区别：这里只关心记账，不关心消息正文；
     * 实现在此逐轮写入用量明细，Token 用量界面因此能在任务进行中就出现记录，
     * 不必等整轮 Agent 会话结束再合并成一条。
     */
    val onModelUsageRecorded: ((ModelCallUsage) -> Unit)? = null,
    /**
     * Agent Hook：每轮模型决策前触发（agent.iteration.start）。
     * 与 [onIterationStart] 分开，是因为 Hook 需要 suspend 才能读写数据库。
     */
    val onAgentIterationStart: (suspend (iteration: Int, messages: List<Map<String, Any>>) -> Unit)? = null,
    /**
     * Agent Hook：工具执行前触发（agent.tool.before_call）。
     *
     * @return 非空字符串表示拦截本次工具调用（该字符串作为失败原因返回给模型）。
     */
    val onAgentToolBeforeCall: (suspend (toolCall: Map<String, Any>, iteration: Int) -> String?)? = null,
    /** Agent Hook：工具执行后触发（agent.tool.after_call）。 */
    val onAgentToolAfterCall: (suspend (toolCall: Map<String, Any>, result: Map<String, Any>, iteration: Int) -> Unit)? = null
)

/** 工具循环结果 */
data class ToolLoopResult(
    val finalContent: String = "",
    val finalReasoning: String = "",
    val toolMessages: List<Map<String, Any>> = emptyList(),
    /** 唯一退出原因；所有返回与异常边界都必须显式给出，不再靠 stopped/正文猜测。 */
    val exitReason: AgentLoopExitReason,
    val stopped: Boolean = false,
    val iterations: Int = 0,
    val consecutiveErrors: Int = 0,
    val usage: Map<String, Any> = emptyMap(),
    val modelId: String = "",
    val modelName: String = "",
    /** 实际模型标识（如 gpt-4o），用于排行榜按模型聚合 */
    val modelActualName: String = "",
    val failoverEvents: List<Map<String, Any>> = emptyList(),
    /**
     * 本轮每一次模型调用的 Token 用量与实际模型（按调用顺序）。
     *
     * 上层用它把用量按模型聚合后随助手消息落库，供「消息详情」展示用了哪些模型；
     * 单轮没有工具调用时为空列表。
     */
    val usageRecords: List<ModelCallUsage> = emptyList(),
    /**
     * 本轮所有模型调用的总耗时（毫秒），不含工具执行时间。
     *
     * 与 [usage] 中累计的输出 token 配对：两者都覆盖循环内的每一次模型调用，
     * 因此「输出 token ÷ 该耗时」即为本轮真实的模型生成速度（tok/s）。
     */
    val modelCallDurationMs: Double? = null,
    /**
     * 本轮因预算收尾的原因（TOKENS / DURATION）；为空表示未触发预算。
     *
     * 上层据此决定文案与"可继续"提示——不能把它当成失败。
     */
    val budgetBreach: String? = null,
    /** M4：本轮最终验收结论；没有契约或未执行到验收时为 null。 */
    val taskVerdict: TaskVerdict? = null
)

/** 工具执行结果（含循环结果和准备好的消息） */
data class ToolExecutionResult(
    val loopResult: ToolLoopResult,
    val preparedMessages: List<Map<String, Any>> = emptyList()
)

/** 工具循环会话配置 */
data class ToolLoopSession(
    val initialMessages: List<Map<String, Any>>,
    val modelCall: ModelCall,
    val toolExecutor: suspend (Map<String, Any>, String, Int, List<Map<String, Any>>) -> Map<String, Any>,
    val toolCallHistory: List<Map<String, Any>>? = null,
    val maxIterations: Int = 150,
    val maxConsecutiveErrors: Int = 3,
    val hooks: ToolLoopHooks? = null,
    val shouldStop: () -> Boolean = { false },
    /**
     * 每轮模型调用前取出的待注入用户消息（Agent 排队“立即发送”场景）。
     * 返回的内容会按顺序以 user 消息插入下一轮模型上下文。
     */
    val pendingUserMessages: () -> List<String> = { emptyList() },
    /** 子代理将待注入通知同时写入其可恢复协议历史；主会话排队消息已单独持久化。 */
    val persistPendingUserMessages: Boolean = false,
    /**
     * 每轮模型调用前检查的输入 token 预算；0 表示不做循环内上下文管理。
     * 与"轮次之间"的自动压缩互补：长任务往往在一轮内就堆满上下文。
     */
    val contextBudgetTokens: () -> Int = { 0 },
    val preserveConversation: Boolean = false,
    val inputOverheadTokens: Int = 0,
    /** M5：工具定义随按需发现变化时，按当前消息重新估算输入开销。 */
    val inputOverheadTokensProvider: ((List<Map<String, Any>>) -> Int)? = null,
    /** 分派层工具超时（毫秒），按工具 id 取值；返回 0 表示不设超时。 */
    val toolTimeoutMs: (String) -> Long = { AgentToolLimits.toolTimeoutMs(it) },
    /** 本轮运行预算（token / 墙钟）。 */
    val budget: AgentRunBudget = AgentRunBudget.UNLIMITED,
    /** 根任务共享预算账本；为空时由本轮按 [budget] 创建独立账本。 */
    val budgetLedger: AgentRunBudgetLedger? = null,
    /** 每次模型调用前的预算预留估算；默认按当前消息估算输入、输出预留为 0。 */
    val budgetReservation: (List<Map<String, Any>>) -> AgentBudgetReservationRequest = { messages ->
        AgentBudgetReservationRequest(
            estimatedInputTokens = estimateLocalMessagesTokens(messages).toLong()
        )
    },
    /** 预算计时使用的时钟；离线场景注入虚拟时钟，生产默认读取系统时间。 */
    val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
    /** 工具结果被上下文裁剪时，按工具调用编号查回已保存的证据引用。 */
    val evidenceReference: ((Map<String, Any>) -> String?)? = null,
    /** 写操作回执控制器（M3）；只读工具不会产生回执。 */
    val operationController: AgentOperationController? = null,
    /** M4：任务验收契约；为空时保持原有完成判断。 */
    val taskAcceptance: AgentTaskAcceptanceController? = null,
    /** M4：无进展监测；仅在有契约条件时由上层安装。 */
    val progressMonitor: ProgressMonitor? = null
)

/** 准备好的聊天上下文 */
data class PreparedChatContext(
    val messages: List<Map<String, Any>> = emptyList(),
    val toolCallHistory: List<Map<String, Any>>? = null
)

// ============================================================================
// 上下文准备
// ============================================================================

/** "继续"触发词 */
private val CONTINUE_TOKENS = listOf("继续", "继续执行", "continue")

/** 判断用户输入是否为"继续"请求 */
fun isContinueRequest(userContent: String, continueTokens: List<String> = CONTINUE_TOKENS): Boolean {
    return userContent.trim().lowercase() in continueTokens.map { it.lowercase() }.toSet()
}

/**
 * 恢复"继续"场景下的消息和工具调用历史。
 *
 * 若用户输入为"继续"且最后一条助手消息含 tool_call_history，则移除该标记消息并恢复工具历史。
 *
 * @return Pair(working_messages, tool_call_history_or_null)
 */
fun restoreContinueMessages(
    messages: List<Map<String, Any>>,
    userContent: String,
    continueTokens: List<String> = CONTINUE_TOKENS
): Pair<List<Map<String, Any>>, List<Map<String, Any>>?> {
    val working = messages.map { it.toMutableMap() }.toMutableList()
    if (working.isEmpty() || !isContinueRequest(userContent, continueTokens)) {
        return working to null
    }

    var markerMessage: Map<String, Any>? = null

    // 场景1：最后是 user "继续"，倒数第二是 can_continue 的 assistant
    val conversationalIndices = working.indices.filter { index ->
        !working[index].containsKey(CompanionRequestUsage.META) && !working[index].containsKey(CHARACTER_TURN_CONTEXT)
    }
    if (conversationalIndices.size >= 2) {
        val lastIndex = conversationalIndices.last()
        val previousIndex = conversationalIndices[conversationalIndices.lastIndex - 1]
        val last = working[lastIndex]
        val secondLast = working[previousIndex]
        if (last["role"] == "user" &&
            (last["content"] as? String ?: "").trim() == userContent.trim() &&
            secondLast["can_continue"] == true &&
            secondLast["tool_call_history"] != null
        ) {
            markerMessage = secondLast
            working.removeAt(lastIndex)
            working.removeAt(previousIndex)
        }
    }

    // 场景2：最后一条直接是 can_continue 的 assistant
    if (markerMessage == null) {
        val last = working.last()
        if (last["can_continue"] == true && last["tool_call_history"] != null) {
            markerMessage = last
            working.removeAt(working.size - 1)
        }
    }

    if (markerMessage == null) {
        return messages.map { it.toMutableMap() } to null
    }

    @Suppress("UNCHECKED_CAST")
    val history = markerMessage!!["tool_call_history"] as? List<Map<String, Any>>
    return working to history?.map { it.toMap() }
}

/**
 * 单条消息占用体积：content（字符串或多模态分块）+ 推理内容 + tool_calls 参数。
 *
 * 只统计 content 字符串会显著低估体积——工具调用参数与多模态分块都不在 content 里，
 * 会让裁剪阈值失真。
 */
internal fun messageSizeChars(message: Map<String, Any>): Int {
    var size = when (val content = message["content"]) {
        is String -> content.length
        is List<*> -> content.sumOf { part ->
            when (part) {
                is String -> part.length
                is Map<*, *> -> (part["text"] as? String)?.length
                    ?: (estimateLocalContentTokens(part) * 4)
                else -> 0
            }
        }
        else -> 0
    }
    (message["reasoning_content"] as? String)?.let { size += it.length }
    (message["tool_calls"] as? List<*>)?.let { size += agentGson.toJson(it).length }
    return size
}

/**
 * 把历史消息切成可整体丢弃的块。
 *
 * 带 tool_calls 的 assistant 消息与其后续的 tool 结果必须同生共死：只保留 tool 结果会让
 * OpenAI/Anthropic 直接拒绝请求（缺少对应的 tool_call），只保留 tool_calls 则缺少工具响应。
 * 因此裁剪必须以块为单位，而不能按单条消息删除。
 */
internal fun groupMessageBlocks(messages: List<Map<String, Any>>): List<List<Map<String, Any>>> {
    val blocks = mutableListOf<List<Map<String, Any>>>()
    var index = 0
    while (index < messages.size) {
        val message = messages[index]
        val role = message["role"] as? String ?: ""
        val hasToolCalls = (message["tool_calls"] as? List<*>)?.isNotEmpty() == true
        when {
            role == "assistant" && hasToolCalls -> {
                val block = mutableListOf(message)
                var cursor = index + 1
                while (cursor < messages.size && (messages[cursor]["role"] as? String) == "tool") {
                    block.add(messages[cursor])
                    cursor++
                }
                blocks.add(block)
                index = cursor
            }
            // 没有前置 assistant 的孤儿 tool 消息：并入上一块一起丢弃，避免裁剪后以 tool 开头。
            role == "tool" -> {
                if (blocks.isEmpty()) {
                    blocks.add(listOf(message))
                } else {
                    blocks[blocks.lastIndex] = blocks.last() + message
                }
                index++
            }
            else -> {
                blocks.add(listOf(message))
                index++
            }
        }
    }
    return blocks
}

/**
 * 裁剪消息列表以控制总体积（字符数近似）。
 *
 * 规则：
 * - system 消息始终保留；
 * - 从最早的块开始整体丢弃，块内保持工具调用/结果配对完整；
 * - 至少保留最后一块（当前用户消息），避免把用户问题整段裁掉；
 * - 裁剪后不会以 tool 消息开头，保证发出去的消息序列对协议合法。
 */
fun trimMessages(messages: List<Map<String, Any>>, maxTotalChars: Int = 30000): List<Map<String, Any>> {
    if (messages.isEmpty()) return messages
    // system 拆成"稳定核 + 动态尾"后会有连续多条 system 消息，全部都要保留：
    // 只保留第一条会把当前时间、待办、检索到的记忆整段裁掉。
    val leadingSystem = messages.takeWhile { (it["role"] as? String) == "system" }
    val body = messages.drop(leadingSystem.size)
    if (body.isEmpty()) return messages

    var currentTotal = messages.sumOf(::messageSizeChars)
    if (currentTotal <= maxTotalChars) return messages

    val blocks = groupMessageBlocks(body)
    var firstKept = 0
    while (firstKept < blocks.size - 1 && currentTotal > maxTotalChars) {
        currentTotal -= blocks[firstKept].sumOf(::messageSizeChars)
        firstKept++
    }

    val kept = blocks.drop(firstKept)
        .flatten()
        .dropWhile { (it["role"] as? String) == "tool" }
    return leadingSystem + kept
}

/** 循环内裁剪后工具结果正文的最小保留长度（字符）；短于此长度的结果不值得裁剪。 */
private const val IN_LOOP_TOOL_RESULT_MIN_KEEP = 400

/** 循环内裁剪保留的最近消息条数（当前工作进度通常在这几条里）。 */
private const val IN_LOOP_RECENT_MESSAGES_KEPT = 6

/**
 * 循环内上下文管理：按 token 预算裁剪历史工具结果。
 *
 * 与轮次之间的自动压缩互补——一次长任务往往在"一轮"内就堆满上下文：
 * 每个工具结果都可能上万字符，几十次调用后必然超出模型窗口，而轮次之间的压缩根本来不及触发。
 *
 * 优先裁剪 `role == "tool"` 的文本或多模态正文，保留工具调用结构。
 * 最近 [IN_LOOP_RECENT_MESSAGES_KEPT] 条消息通常保留；仍超预算时裁剪其正文，
 * 再按完整工具块移除旧消息，避免产生孤儿工具响应。
 *
 * @return 本次裁剪的说明文本；未发生裁剪时返回 null。
 */
internal fun manageInLoopContextBudget(
    toolMessages: MutableList<MutableMap<String, Any>>,
    budgetTokens: Int,
    outputReserveRatio: Double = 0.2,
    preserveConversation: Boolean = false,
    inputOverheadTokens: Int = 0,
    evidenceRef: ((Map<String, Any>) -> String?)? = null
): String? {
    if (budgetTokens <= 0) return null
    val usable = ((budgetTokens * (1.0 - outputReserveRatio.coerceIn(0.0, 0.6))).toInt() -
        inputOverheadTokens.coerceAtLeast(0)).coerceAtLeast(1)
    val before = estimateLocalMessagesTokens(toolMessages)
    if (before <= usable) return null
    require(!preserveConversation) {
        "本轮工具结果与完整原话超过模型容量；已保留原文及工具记录。请增大上下文或减少本次工具任务后重试"
    }

    var elided = 0
    val elisionLimit = (toolMessages.size - IN_LOOP_RECENT_MESSAGES_KEPT).coerceAtLeast(0)
    for (index in 0 until elisionLimit) {
        if (estimateLocalMessagesTokens(toolMessages) <= usable) break
        val message = toolMessages[index]
        if (!(message["role"] as? String).equals("tool", ignoreCase = true)) continue
        val content = message["content"] ?: continue
        if (content is String && content.length <= IN_LOOP_TOOL_RESULT_MIN_KEEP) continue
        val reference = evidenceRef?.invoke(message)?.takeIf(String::isNotBlank)
        message["content"] = if (reference != null) {
            "[历史工具结果已因上下文预算裁剪，原始估算 ${estimateLocalContentTokens(content)} token；" +
                "证据编号：$reference。可按编号按范围取证，不要为找回历史输出而重跑写操作。]"
        } else {
            "[历史工具结果已因上下文预算裁剪，原始估算 ${estimateLocalContentTokens(content)} token。" +
                "证据正文已移出上下文，未保留可引用证据。]"
        }
        elided++
    }

    // 最近的结果通常保留原文；它们本身超预算时也必须能释放图片和过长正文。
    if (estimateLocalMessagesTokens(toolMessages) > usable) {
        for (index in elisionLimit until toolMessages.size) {
            if (estimateLocalMessagesTokens(toolMessages) <= usable) break
            val message = toolMessages[index]
            if (message["role"] != "tool") continue
            val content = message["content"] ?: continue
            if (content is String && content.length <= IN_LOOP_TOOL_RESULT_MIN_KEEP) continue
            val text = when (content) {
                is String -> content
                is List<*> -> content.mapNotNull { (it as? Map<*, *>)?.get("text") as? String }.joinToString("\n")
                else -> ""
            }
            val reference = evidenceRef?.invoke(message)?.takeIf(String::isNotBlank)
            message["content"] = text.take(IN_LOOP_TOOL_RESULT_MIN_KEEP) +
                if (reference != null) {
                    "\n[工具结果超出上下文预算，图片和剩余正文已移出；证据编号：$reference，可按编号按范围取证，不要重跑写操作。]"
                } else {
                    "\n[工具结果超出上下文预算，图片和剩余正文已移出；未保留可引用证据。]"
                }
            elided++
        }
    }

    var removed = 0
    // 即便已经裁过部分结果也要再次检查；工具参数、推理正文等仍可能占满窗口。
    if (estimateLocalMessagesTokens(toolMessages) > usable) {
        val hardTrimmed = trimMessagesToTokenBudget(toolMessages, usable)
        removed = toolMessages.size - hardTrimmed.size
        toolMessages.clear()
        toolMessages.addAll(hardTrimmed.map { it.toMutableMap() })
    }

    if (elided == 0 && removed == 0) return null
    val after = estimateLocalMessagesTokens(toolMessages)
    return "裁剪 $elided 条工具结果，移除 $removed 条旧消息（$before → $after token，预算 $usable）"
}

/** 以真实估算单位裁剪完整工具块，保留系统提示、最新用户问题与最后一个工具块。 */
internal fun trimMessagesToTokenBudget(messages: List<Map<String, Any>>, budgetTokens: Int): List<Map<String, Any>> {
    val system = messages.filter { it["role"] == "system" || it["role"] == "developer" }
    val blocks = groupMessageBlocks(messages.filterNot { it in system })
    val lastUser = blocks.indexOfLast { block -> block.any { it["role"] == "user" } }
    val kept = blocks.indices.toMutableSet()
    fun snapshot() = system + blocks.filterIndexed { index, _ -> index in kept }.flatten()
    for (index in blocks.indices) {
        if (estimateLocalMessagesTokens(snapshot()) <= budgetTokens) break
        if (index != lastUser && index != blocks.lastIndex) kept.remove(index)
    }
    return snapshot()
}

/** 将知识库文本注入到 system 消息中 */
fun injectKnowledgeContext(messages: List<Map<String, Any>>, knowledgeText: String): List<Map<String, Any>> {
    if (knowledgeText.isBlank()) return messages
    val updated = messages.map { it.toMutableMap() }.toMutableList()
    if (updated.isNotEmpty() && updated[0]["role"] == "system") {
        updated[0]["content"] = (updated[0]["content"] as? String ?: "") + "\n\n$knowledgeText"
    } else {
        updated.add(0, mutableMapOf("role" to "system", "content" to knowledgeText))
    }
    return updated
}

/**
 * 展开隐藏在消息中的 tool_call_history。
 * 消息中的 tool_call_history 字段会被展开为独立的 assistant/tool 消息。
 */
fun expandHiddenToolHistory(messages: List<Map<String, Any>>): List<Map<String, Any>> {
    val expanded = mutableListOf<Map<String, Any>>()
    for (message in messages.map { it.toMutableMap() }) {
        val hidden = message.remove("tool_call_history")
        val restored = mutableListOf<Map<String, Any>>()
        @Suppress("UNCHECKED_CAST")
        if (hidden is List<*>) {
            for (hiddenMsg in hidden) {
                if (hiddenMsg !is Map<*, *>) continue
                val role = hiddenMsg["role"] as? String ?: ""
                if (role !in listOf("assistant", "tool")) continue
                @Suppress("UNCHECKED_CAST")
                restored.add((hiddenMsg as Map<String, Any>).toMap())
            }
        }
        // tool_call_history 记录的是生成这条公开助手回复之前的模型/工具交互，
        // 必须按真实时间顺序放在公开回复前，避免出现“最终回复之后又调用工具”的错序上下文。
        expanded.addAll(restored)
        expanded.add(message.toMap())
    }
    return expanded
}

/**
 * 准备聊天上下文：恢复"继续"消息、展开工具历史、裁剪、注入知识库。
 */
fun prepareChatContext(
    messages: List<Map<String, Any>>,
    userContent: String,
    knowledgeText: String = "",
    maxTotalChars: Int = 30000,
    continueTokens: List<String> = CONTINUE_TOKENS
): PreparedChatContext {
    val (restored, toolCallHistory) = restoreContinueMessages(messages, userContent, continueTokens)
    val expanded = expandHiddenToolHistory(restored)
    val prepared = injectKnowledgeContext(trimMessages(expanded, maxTotalChars), knowledgeText)
    return PreparedChatContext(messages = prepared, toolCallHistory = toolCallHistory)
}

/** 将工具调用历史追加到消息列表末尾 */
fun applyToolCallHistory(messages: List<Map<String, Any>>, toolCallHistory: List<Map<String, Any>>?): List<Map<String, Any>> {
    if (toolCallHistory.isNullOrEmpty()) return messages
    return messages + toolCallHistory.map(::sanitizeAgentToolHistoryMessage)
}

/** 将持久化的工具调用历史 JSON 恢复为模型可直接使用的 assistant/tool 消息。 */
fun decodeToolCallHistory(json: String?): List<Map<String, Any>> {
    if (json.isNullOrBlank()) return emptyList()
    return runCatching {
        agentGson.fromJson<List<Map<String, Any>>>(json, toolCallHistoryType)
            .orEmpty()
            .filter { it["role"] in listOf("assistant", "tool") }
            .map(::sanitizeAgentToolHistoryMessage)
    }.getOrDefault(emptyList())
}

/** 旧消息里的工具历史也是结构化多模态消息，不能对整份 JSON（含 Base64）做文本估算。 */
internal fun estimateToolCallHistoryTokens(json: String?): Int {
    if (json.isNullOrBlank()) return 0
    val history = decodeToolCallHistory(json)
    return if (history.isNotEmpty()) estimateLocalMessagesTokens(history) else estimateLocalTextTokens(json)
}

/** 调用 ID 在内容被裁剪后保持稳定，供历史边界与落库同步使用。 */
internal fun agentContextMessageKey(message: Map<String, Any>): String {
    if (message["role"] == "tool") {
        (message["tool_call_id"] as? String)?.takeIf(String::isNotBlank)?.let { return "tool:$it" }
    }
    if (message["role"] == "assistant") {
        val ids = (message["tool_calls"] as? List<*>)
            ?.mapNotNull { (it as? Map<*, *>)?.get("id") as? String }
            .orEmpty()
        if (ids.isNotEmpty()) return "assistant:" + agentGson.toJson(ids)
    }
    return agentGson.toJson(message)
}

/** 返回原落库行对应的新正文；null 表示整个工具块已不在有效上下文中。 */
internal fun synchronizeAgentToolMessagePayloads(
    payloads: List<String>,
    activeMessages: List<Map<String, Any>>
): List<String?> {
    val active = activeMessages.filter { it["role"] in listOf("assistant", "tool") }
        .associateBy(::agentContextMessageKey)
    return payloads.map { payload ->
        val stored = decodeAgentToolMessageRow(payload) ?: return@map null
        active[agentContextMessageKey(stored)]?.let(::encodeAgentToolMessageRow)
    }
}

/** 将本轮工具调用历史序列化，供后续轮次自动恢复。 */
fun encodeToolCallHistory(history: List<Map<String, Any>>?): String? {
    val normalized = history.orEmpty()
        .filter { it["role"] in listOf("assistant", "tool") }
        .map(::sanitizeAgentToolHistoryMessage)
    return normalized.takeIf { it.isNotEmpty() }?.let(agentGson::toJson)
}

/** 提取工具调用历史（role 为 assistant 或 tool 的消息） */
fun extractToolCallHistory(messages: List<Map<String, Any>>): List<Map<String, Any>> {
    return messages.filter { it["role"] in listOf("assistant", "tool") }
        .map(::sanitizeAgentToolHistoryMessage)
}

// ============================================================================
// 工具轨迹落库 / 检查点
// ============================================================================

/** 中断恢复锚点消息的 source 标记；聊天页据此识别「上次执行被中断」。 */
internal const val AGENT_RECOVERY_SOURCE = "agent_recovery"

/**
 * 单条工具消息落库上限（UTF-8 字节）。
 *
 * 工具自身的输出上限通常在 20 万字符以内，但截图类工具会把 data URI 塞进结果正文。
 * 这里再兜一层，保证任何单行都不会逼近 Android SQLite 的 CursorWindow 单行上限
 * （约 2MB，超限时整表读取会抛异常）。按字节而非字符计：中文等内容 1 字符占 3 字节。
 */
internal const val MAX_AGENT_TOOL_MESSAGE_ROW_BYTES = 600_000

/** 单条 assistant 消息携带的 tool_call_history 上限（UTF-8 字节），避免 local_messages 出现超大行。 */
internal const val MAX_AGENT_MESSAGE_TOOL_HISTORY_BYTES = 900_000

private const val AGENT_CHECKPOINT_SUMMARY_VERSION = 2

/** Agent 检查点摘要：只记录进度，不再把整轮工具正文塞进单行 JSON。 */
internal data class AgentCheckpointSummary(val toolCalls: Int, val tokens: Int)

/** UTF-8 编码字节数；体积防护统一按字节计，与 SQLite CursorWindow 的实际约束对齐。 */
internal fun String.utf8Size(): Int = toByteArray(Charsets.UTF_8).size

/** 单条工具消息 json 化：超出上限时保留正文头部并标注原始长度。 */
internal fun encodeAgentToolMessageRow(message: Map<String, Any>): String {
    val json = agentGson.toJson(message)
    if (json.utf8Size() <= MAX_AGENT_TOOL_MESSAGE_ROW_BYTES) return json
    val trimmed = message.toMutableMap()
    val role = (message["role"] as? String).orEmpty()
    if (role == "tool") {
        trimmed["content"] = "[单条工具结果过大，仅保留落库记录占位；原始长度 ${json.utf8Size()} 字节，" +
            "需要细节时请重新调用该工具]"
    } else {
        // 4 字节/字符的最坏情况下，chars/4 也不会超过字节预算。
        trimmed["content"] = ((message["content"] as? String) ?: "")
            .take(MAX_AGENT_TOOL_MESSAGE_ROW_BYTES / 4)
        trimmed["tool_calls"] = "[工具调用参数过大，已省略；原始长度 ${json.utf8Size()} 字节]"
    }
    return agentGson.toJson(trimmed)
}

/** 反序列化一条工具轨迹行；损坏或非 assistant/tool 角色时返回 null。 */
internal fun decodeAgentToolMessageRow(payload: String?): Map<String, Any>? {
    if (payload.isNullOrBlank()) return null
    return runCatching {
        val type = object : TypeToken<Map<String, Any>>() {}.type
        agentGson.fromJson<Map<String, Any>>(payload, type)?.toMap()
    }.getOrNull()
        ?.takeIf { it["role"] in listOf("assistant", "tool") }
        ?.let(::sanitizeAgentToolHistoryMessage)
}

/** 检查点摘要 JSON：`{"v":2,"count":N,"tokens":T}`。 */
internal fun encodeAgentCheckpointSummary(history: List<Map<String, Any>>?): String? {
    val normalized = history.orEmpty().filter { it["role"] in listOf("assistant", "tool") }
    if (normalized.isEmpty()) return null
    return agentGson.toJson(
        mapOf(
            "v" to AGENT_CHECKPOINT_SUMMARY_VERSION,
            "count" to completedAgentToolCallCount(normalized),
            "tokens" to estimateLocalMessagesTokens(normalized)
        )
    )
}

/** 解析检查点摘要；旧版本（整轮 JSON）返回 null，由调用方回退到历史解码。 */
internal fun decodeAgentCheckpointSummary(json: String?): AgentCheckpointSummary? {
    if (json.isNullOrBlank()) return null
    return runCatching {
        val type = object : TypeToken<Map<String, Any>>() {}.type
        val parsed = agentGson.fromJson<Map<String, Any>>(json, type) ?: return null
        if ((parsed["v"] as? Number)?.toInt() != AGENT_CHECKPOINT_SUMMARY_VERSION) return null
        AgentCheckpointSummary(
            toolCalls = (parsed["count"] as? Number)?.toInt() ?: 0,
            tokens = (parsed["tokens"] as? Number)?.toInt() ?: 0
        )
    }.getOrNull()
}

/**
 * 限制写进消息行的 tool_call_history 体积：保留最近的几轮，丢弃更早的并在最前面标注。
 *
 * 整轮工具正文超过 [maxBytes] 时不能再原样写库——单个 TEXT 行超过 CursorWindow
 * 上限会让该会话的所有消息都读不出来。完整轨迹由 local_agent_tool_messages 承担。
 * 按 UTF-8 字节计（中文 1 字符 3 字节），字符数挡不住窗口溢出。
 */
internal fun boundAgentToolHistoryJson(
    history: List<Map<String, Any>>?,
    maxBytes: Int = MAX_AGENT_MESSAGE_TOOL_HISTORY_BYTES
): String? {
    val normalized = history.orEmpty()
        .filter { it["role"] in listOf("assistant", "tool") }
        .map { it.toMap() }
    if (normalized.isEmpty()) return null
    val encoded = agentGson.toJson(normalized)
    if (encoded.utf8Size() <= maxBytes || maxBytes <= 0) return encoded

    // 从最新往回累积可整体保留的消息块（assistant tool_calls 与其 tool 结果同生共死）。
    val blocks = groupMessageBlocks(normalized)
    val kept = ArrayDeque<List<Map<String, Any>>>()
    var used = 0
    for (block in blocks.asReversed()) {
        val size = agentGson.toJson(block).utf8Size()
        if (kept.isNotEmpty() && used + size > maxBytes) break
        kept.addFirst(block)
        used += size
    }
    val dropped = blocks.size - kept.size
    if (dropped > 0) {
        val notice = mapOf<String, Any>(
            "role" to "assistant",
            "content" to "[更早的 $dropped 轮工具调用记录因消息体积上限未随本条消息保存；" +
                "如需这些信息请重新调用对应工具获取]"
        )
        val bounded = agentGson.toJson(listOf(notice) + kept.flatten())
        if (bounded.utf8Size() <= maxBytes) return bounded
    }
    // 单块本身就超限（例如一批并行工具返回了多个超大结果）：宁可只留说明，
    // 也不能写入超限的 TEXT 行——那会让整个会话的消息都读不出来。
    return agentGson.toJson(
        listOf(
            mapOf<String, Any>(
                "role" to "assistant",
                "content" to "[本轮工具调用记录整体超出单条消息体积上限，未随本条消息保存；" +
                    "如需这些信息请重新调用对应工具获取]"
            )
        )
    )
}

/**
 * 丢弃末尾"未完成"的工具块。
 *
 * 中断可能停在一批工具执行中间：最后一条 assistant tool_calls 只有部分（甚至没有）
 * tool 结果。OpenAI/Anthropic 会直接拒绝"tool_calls 缺少对应 tool 响应"的消息序列，
 * 因此恢复重建时必须把这种尾块整体丢掉，回到最后一个协议安全的检查点。
 */
internal fun dropIncompleteAgentTail(history: List<Map<String, Any>>): List<Map<String, Any>> {
    val working = history.map { it.toMap() }.toMutableList()
    while (working.isNotEmpty()) {
        val last = working.last()
        val role = (last["role"] as? String).orEmpty()
        if (role == "assistant") {
            // 末尾是带 tool_calls 的 assistant：没有任何 tool 结果，整块丢弃。
            if ((last["tool_calls"] as? List<*>)?.isNotEmpty() == true) {
                working.removeAt(working.lastIndex)
                continue
            }
            return working
        }
        if (role != "tool") return working

        var index = working.lastIndex
        val toolCallIds = mutableSetOf<String>()
        while (index >= 0 && (working[index]["role"] as? String) == "tool") {
            (working[index]["tool_call_id"] as? String)?.takeIf(String::isNotBlank)?.let(toolCallIds::add)
            index--
        }
        val owner = working.getOrNull(index)
        val expectedIds = (owner?.get("tool_calls") as? List<*>)
            ?.mapNotNull { call -> ((call as? Map<*, *>)?.get("id") as? String)?.takeIf(String::isNotBlank) }
            .orEmpty()
        if (owner != null && (owner["role"] as? String) == "assistant" &&
            expectedIds.isNotEmpty() && expectedIds.all { it in toolCallIds }
        ) {
            return working
        }
        // 未完成的尾块：连同它的 tool 结果一起丢弃，再继续检查新的末尾。
        while (working.lastIndex > index) working.removeAt(working.lastIndex)
        if (index >= 0) working.removeAt(working.lastIndex)
    }
    return working
}

/** 恢复协议时按回执判断缺失工具响应的语义。 */
internal data class AgentToolRecoveryState(
    val state: String?,
    val userDecision: String? = null
)

/**
 * 为末尾未完成的工具调用补齐结构化响应（M3）。
 *
 * 与 [dropIncompleteAgentTail] 的区别：已完成项保留，缺失项按操作回执区分为
 * 尚未执行、结果未知或用户已拒绝；不伪造成功，也不删除已有结果。
 */
internal fun repairIncompleteAgentToolTail(
    history: List<Map<String, Any>>,
    recoveryFor: (toolCallId: String) -> AgentToolRecoveryState?
): List<Map<String, Any>> {
    if (history.isEmpty()) return history
    val working = history.map { it.toMap() }.toMutableList()
    val assistantIndex = working.indexOfLast { message ->
        message["role"] == "assistant" &&
            (message["tool_calls"] as? List<*>)?.isNotEmpty() == true
    }
    if (assistantIndex < 0) return working
    val toolCalls = (working[assistantIndex]["tool_calls"] as? List<*>).orEmpty()
    val callIds = toolCalls.mapNotNull { raw ->
        val call = raw as? Map<*, *> ?: return@mapNotNull null
        (call["id"] as? String)?.takeIf(String::isNotBlank)
    }
    if (callIds.isEmpty()) return working
    val present = working.drop(assistantIndex + 1)
        .filter { it["role"] == "tool" }
        .mapNotNull { (it["tool_call_id"] as? String)?.takeIf(String::isNotBlank) }
        .toSet()
    val missing = callIds.filter { it !in present }
    if (missing.isEmpty()) return working

    missing.forEach { callId ->
        val rawCall = toolCalls.firstOrNull { raw ->
            (raw as? Map<*, *>)?.get("id")?.toString() == callId
        } as? Map<*, *>
        val toolName = (rawCall?.get("name") as? String)
            ?: ((rawCall?.get("function") as? Map<*, *>)?.get("name") as? String)
            ?: ""
        val recovery = recoveryFor(callId)
        val result = when {
            recovery?.userDecision in setOf("discard", "skip", "reject", "deny") -> mapOf(
                "success" to false,
                "recovery" to "rejected",
                "message" to "该操作已被用户拒绝，未执行。"
            )
            recovery?.state == AgentOperationStates.SUCCEEDED -> mapOf(
                "success" to true,
                "recovery" to "completed",
                "message" to "该操作已确认成功，但本轮未保存结果正文；不要重复执行，请按需读取实际状态。"
            )
            recovery?.state in setOf(
                AgentOperationStates.RUNNING,
                AgentOperationStates.UNKNOWN,
                AgentOperationStates.WAITING_USER,
                AgentOperationStates.NEEDS_REVIEW
            ) -> mapOf(
                "success" to false,
                "recovery" to "result_unknown",
                "message" to "该操作可能已生效，但结果未确认；请先只读核查实际状态，不要直接重放。"
            )
            else -> mapOf(
                "success" to false,
                "recovery" to "not_started",
                "message" to "该调用尚未执行，没有产生副作用；请根据当前目标决定是否需要重新调用。"
            )
        }
        working.add(
            mapOf(
                "role" to "tool",
                "tool_call_id" to callId,
                "name" to toolName,
                "content" to buildToolMessageContent(result)
            )
        )
    }
    return working
}

/**
 * 只提取本轮新产生的工具调用历史。
 *
 * [initialMessageCount] 之前的消息属于既有上下文，不能再次保存到当前回复中，
 * 否则每轮都会重复嵌套全部历史并导致上下文指数膨胀。
 */
fun extractCurrentTurnToolCallHistory(
    messages: List<Map<String, Any>>,
    initialMessageCount: Int
): List<Map<String, Any>> {
    return messages
        .drop(initialMessageCount.coerceIn(0, messages.size))
        .filter { it["role"] in listOf("assistant", "tool") }
        .map { it.toMap() }
}

/** 硬裁剪会移除既有消息，固定下标不再可靠；通过稳定消息键识别尚存的既有前缀。 */
internal fun extractCurrentTurnToolCallHistory(
    messages: List<Map<String, Any>>,
    preparedMessages: List<Map<String, Any>>
): List<Map<String, Any>> {
    val preparedKeys = preparedMessages.map(::agentContextMessageKey).toSet()
    return messages.dropWhile { agentContextMessageKey(it) in preparedKeys }
        .filter { it["role"] in listOf("assistant", "tool") }
        .map { it.toMap() }
}

// ============================================================================
// 响应内容处理
// ============================================================================

/**
 * 构建工具消息 content。
 *
 * 工具结果默认序列化为 JSON 文本。若结果含 _image_urls（data URI 列表，
 * 由 android_screenshot / android_step 在支持视觉的模型下注入），则返回
 * 多模态 content 数组：[文本 JSON, image_url parts]，让视觉模型直接看到截图，
 * 无需再调用 understand_image。协议层（Gemini/Anthropic/OpenAI Chat）已支持
 * 解析该数组；OpenAI Responses 将图片翻译为 input_image。
 */
internal fun buildToolMessageContent(toolResult: Map<String, Any>): Any {
    val images = (toolResult["_image_urls"] as? List<*>)
        ?.mapNotNull { it?.toString() }
        ?.filter { it.isNotBlank() }
        .orEmpty()
    val textJson = agentGson.toJson(toolResult.filterKeys { it != "_image_urls" })
    if (images.isEmpty()) return textJson
    return buildList {
        add(mapOf("type" to "text", "text" to textJson))
        images.forEach { url ->
            add(mapOf("type" to "image_url", "image_url" to mapOf("url" to url)))
        }
    }
}

/** 清理响应内容：去除 markdown 代码块包裹 */
fun cleanResponseContent(content: String): String {
    var cleaned = content.trim()
    if (cleaned.startsWith("```json")) {
        cleaned = cleaned.removePrefix("```json")
        if (cleaned.endsWith("```")) cleaned = cleaned.removeSuffix("```")
    } else if (cleaned.startsWith("```")) {
        cleaned = cleaned.removePrefix("```")
        if (cleaned.endsWith("```")) cleaned = cleaned.removeSuffix("```")
    }
    return cleaned.trim()
}

/** 从响应内容中提取显示文本（解析 {msg: "..."} 格式） */
fun extractDisplayText(content: String): String {
    val cleaned = cleanResponseContent(content)
    if (cleaned.startsWith("{")) {
        return try {
            val fixed = cleaned
                .replace("\u201C", "\"")
                .replace("\u201D", "\"")
                .replace("\uFF1A", ":")
            @Suppress("UNCHECKED_CAST")
            val parsed = agentGson.fromJson(fixed, Map::class.java) as? Map<String, Any>
            if (parsed?.containsKey("msg") == true) parsed["msg"].toString() else cleaned
        } catch (e: Exception) {
            cleaned
        }
    }
    return cleaned
}

// ============================================================================
// 工具循环控制
// ============================================================================

/** 判断工具循环是否应停止 */
fun shouldStopToolLoop(
    finalContent: String,
    finishReason: String,
    iteration: Int,
    maxIterations: Int,
    consecutiveErrors: Int,
    maxConsecutiveErrors: Int = 3
): Boolean {
    if (finishReason == "content_filter") return true
    return finishReason == "stop" ||
        (finishReason.isEmpty() && finalContent.isNotEmpty()) ||
        finalContent.trimEnd().endsWith("break") ||
        iteration >= maxIterations - 1 ||
        consecutiveErrors >= maxConsecutiveErrors
}

/** 只有这些 finish_reason 才表示输出被异常截断。 */
private val TRUNCATED_FINISH_REASONS = setOf(
    "length",
    "max_tokens",
    "max_output_tokens",
    "content_truncated"
)

/**
 * 兼容旧版 `break` 结束标记：只剥离独立的标记行/单独标记，
 * 普通正文自然以相同字符结尾时保持原文不动。
 */
internal fun stripLegacyBreakMarker(content: String): String {
    val trimmed = content.trimEnd()
    if (trimmed.equals("break", ignoreCase = true)) return ""
    if (trimmed.endsWith("\nbreak", ignoreCase = true)) {
        return trimmed.dropLast("break".length).trimEnd()
    }
    return content
}

/** 合并 usage 字典 */
private fun mergeUsage(target: MutableMap<String, Any>, usage: Any?) {
    if (usage !is Map<*, *>) return
    for ((key, value) in usage) {
        try {
            val amount = (value as? Number)?.toInt() ?: continue
            if (amount > 0) {
                target[key as String] = (target[key as String] as? Int ?: 0) + amount
            }
        } catch (e: Exception) {
            continue
        }
    }
}

// ============================================================================
// 工具循环主逻辑
// ============================================================================

/**
 * 运行工具调用循环。
 *
 * 每轮：调用模型 → 若有 tool_calls 则执行工具并继续 → 否则返回最终内容。
 *
 * @param initialMessages 初始消息列表
 * @param modelCall 模型调用函数
 * @param toolExecutor 工具执行器 (tool_call, thinking, iteration, messages) -> result
 * @param maxIterations 最大迭代次数
 * @param maxConsecutiveErrors 最大连续错误数
 * @param hooks 钩子回调
 * @return ToolLoopResult
 */
suspend fun runToolCallLoop(
    initialMessages: List<Map<String, Any>>,
    modelCall: ModelCall,
    toolExecutor: suspend (Map<String, Any>, String, Int, List<Map<String, Any>>) -> Map<String, Any>,
    maxIterations: Int = 150,
    maxConsecutiveErrors: Int = 3,
    hooks: ToolLoopHooks? = null,
    shouldStop: () -> Boolean = { false },
    pendingUserMessages: () -> List<String> = { emptyList() },
    persistPendingUserMessages: Boolean = false,
    /** 本轮允许的输入 token 预算（0 表示不做循环内上下文管理）。 */
    contextBudgetTokens: () -> Int = { 0 },
    /** 输出预留比例：预算中留给模型回复的部分（默认 20%）。 */
    contextOutputReserveRatio: Double = 0.2,
    preserveConversation: Boolean = false,
    inputOverheadTokens: Int = 0,
    /** M5：工具定义随按需发现变化时，按当前消息重新估算输入开销。 */
    inputOverheadTokensProvider: ((List<Map<String, Any>>) -> Int)? = null,
    /**
     * 分派层工具超时（毫秒），按工具 id 取值；返回 0 或负数表示不设超时。
     *
     * 默认走 [AgentToolLimits.toolTimeoutMs]；单测通过注入短超时验证超时路径。
     */
    toolTimeoutMs: (String) -> Long = { AgentToolLimits.toolTimeoutMs(it) },
    /** 本轮运行预算（token / 墙钟）；超限时带进度收尾而不是硬中断。 */
    budget: AgentRunBudget = AgentRunBudget.UNLIMITED,
    /** 根任务共享预算账本；为空时按 [budget] 创建本轮独立账本。 */
    budgetLedger: AgentRunBudgetLedger? = null,
    /** 调用前预留估算（输入 + 最大输出）；与推理上下文容量分开传参。 */
    budgetReservation: (List<Map<String, Any>>) -> AgentBudgetReservationRequest = { messages ->
        AgentBudgetReservationRequest(
            estimatedInputTokens = estimateLocalMessagesTokens(messages).toLong()
        )
    },
    /** 时钟注入：单测用固定时钟验证超时判定。 */
    nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
    /** 裁剪旧工具结果时返回证据编号；只读引用，不重跑写操作。 */
    evidenceReference: ((Map<String, Any>) -> String?)? = null,
    /** 写操作回执控制器（M3）：执行前落库、未知拦截与批内补齐。 */
    operationController: AgentOperationController? = null,
    /** M4：任务验收契约。 */
    taskAcceptance: AgentTaskAcceptanceController? = null,
    /** M4：无进展监测。 */
    progressMonitor: ProgressMonitor? = null
): ToolLoopResult {
    val ledger = budgetLedger ?: AgentRunBudgetLedger(budget, nowMs = nowMs)
    val toolMessages = initialMessages.map { it.toMutableMap() }.toMutableList()
    var finalContent = ""
    var finalReasoning = ""
    var consecutiveErrors = 0
    val usageTotal = mutableMapOf<String, Any>()
    var currentModelId = ""
    var currentModelName = ""
    var currentModelActualName = ""
    val allFailoverEvents = mutableListOf<Map<String, Any>>()
    // 逐轮用量：每完成一轮工具调用就落库一份，整轮结束时再按模型聚合
    val usageRecords = mutableListOf<ModelCallUsage>()
    val loopGuard = AgentToolLoopGuard()
    // 本轮模型调用次数与累计耗时（毫秒）：与 usage 累计的输出 token 配对，用于 tok/s 统计
    var modelCallCount = 0
    var modelCallDurationMs = 0.0
    var budgetBreach: AgentBudgetBreach? = null
    var lastTaskVerdict: TaskVerdict? = null
    var acceptanceStorageUnavailable = false

    fun result(
        exitReason: AgentLoopExitReason,
        finalContentArg: String? = null,
        toolMessagesArg: List<Map<String, Any>>? = null,
        iterations: Int = 0,
        consecutiveErrorsArg: Int? = null
    ): ToolLoopResult = ToolLoopResult(
        finalContent = finalContentArg ?: finalContent,
        finalReasoning = finalReasoning,
        toolMessages = toolMessagesArg ?: toolMessages.map { it.toMap() },
        exitReason = exitReason,
        stopped = exitReason == AgentLoopExitReason.CANCELLED,
        iterations = iterations,
        consecutiveErrors = consecutiveErrorsArg ?: consecutiveErrors,
        usage = usageTotal.toMap(),
        modelId = currentModelId,
        modelName = currentModelName,
        modelActualName = currentModelActualName,
        failoverEvents = allFailoverEvents.toList(),
        usageRecords = usageRecords.toList(),
        modelCallDurationMs = modelCallDurationMs.takeIf { modelCallCount > 0 },
        budgetBreach = budgetBreach?.name,
        taskVerdict = lastTaskVerdict
    )

    /**
     * 检查运行预算；超限时返回"带进度收尾"的结果。
     *
     * 收尾而不是抛异常：已经完成的工具结果、进度卡、检查点都要保留，
     * 用户回复「继续」能接着跑，因此这里直接构造最终内容返回。
     */
    fun budgetStopOrNull(iteration: Int): ToolLoopResult? {
        val breach = ledger.checkBreach() ?: return null
        budgetBreach = breach
        val snapshot = ledger.snapshot()
        return result(
            exitReason = AgentLoopExitReason.BUDGET_LIMIT,
            finalContentArg = agentBudgetStopContent(
                breach = breach,
                inputTokens = snapshot.usedTokens,
                outputTokens = 0L,
                elapsedMs = snapshot.elapsedMs,
                iteration = iteration,
                costUsd = snapshot.usedCostUsd
            ),
            iterations = iteration
        )
    }


    /**
     * 追加本轮消息，并立即通知持久化钩子。
     *
     * [persist] 为 false 的消息（如排队注入的用户消息）已由上层单独落库，不重复写入工具轨迹。
     */
    fun appendMessage(
        message: MutableMap<String, Any>,
        persist: Boolean = true,
        usage: ModelCallUsage? = null
    ) {
        toolMessages.add(message)
        if (persist) {
            hooks?.onToolMessageAppended?.invoke(message, usage)
        }
    }

    /**
     * 带分派层超时地执行一次工具调用。
     *
     * 各工具自带的超时（HTTP 读超时、命令杀进程、MCP 90s）只覆盖它自己负责的那段；
     * 插件、数据库、无障碍、后续新接入的工具都没有兜底。这里统一加一层，
     * 保证"某个工具挂住"不会让整轮循环永远等下去。
     *
     * 注意：超时依赖协程取消，只能在工具的挂起点生效。同步阻塞且不响应取消的实现
     * （例如被锁住的本地 IO）仍会占用后台线程直到返回——这是进程内的固有边界，
     * 但循环本身已经能拿到超时结果继续推进。
     */
    suspend fun executeToolWithDispatchTimeout(
        toolCall: Map<String, Any>,
        thinking: String,
        iteration: Int,
        snapshot: List<Map<String, Any>>
    ): Map<String, Any> {
        val toolName = (toolCall["name"] as? String).orEmpty()
        val limit = toolTimeoutMs(toolName)
        if (limit <= 0L) return toolExecutor(toolCall, thinking, iteration, snapshot)
        return withTimeoutOrNull(limit) { toolExecutor(toolCall, thinking, iteration, snapshot) }
            ?: toolTimeoutResult(toolName, limit)
    }

    /**
     * 执行单个工具调用，并在写操作前后维护回执。
     *
     * - 预检/守卫拦截：不落回执、不记为已执行；
     * - 写操作：先写 PREPARED，授权与预算通过后转 RUNNING，再调用外部工具；
     * - 工具抛错或超时：回执转 UNKNOWN，本轮暂停，避免下轮模型自动重放。
     */
    suspend fun executeToolCallOutcome(
        toolCall: Map<String, Any>,
        loopGuardMessage: String?,
        validationMessage: String?,
        iteration: Int,
        thinking: String,
        snapshot: List<Map<String, Any>>
    ): ToolCallOutcome {
        if (loopGuardMessage != null || validationMessage != null) {
            return ToolCallOutcome(
                toolCall,
                mapOf(
                    "success" to false,
                    "error" to (loopGuardMessage ?: validationMessage.orEmpty())
                ),
                exitContent = null
            )
        }
        var operationId: String? = null
        when (val admission = operationController?.prepare(toolCall, iteration)) {
            null, AgentOperationPreparation.ReadOnly -> Unit
            is AgentOperationPreparation.Execute -> {
                operationId = admission.record.operationId
                if (operationController?.markRunning(operationId) != true) {
                    operationController?.markNotExecuted(operationId)
                    return ToolCallOutcome(
                        toolCall,
                        mapOf(
                            "success" to false,
                            "recovery" to "not_started",
                            "message" to "操作未能进入执行状态，尚未分派。"
                        ),
                        exitContent = null,
                        operationId = operationId,
                        operationPaused = true
                    )
                }
            }
            is AgentOperationPreparation.Blocked -> {
                return ToolCallOutcome(
                    toolCall,
                    mapOf(
                        "success" to false,
                        "recovery" to "result_unknown",
                        "message" to admission.message
                    ),
                    exitContent = null,
                    operationPaused = true
                )
            }
        }

        var exitContent: String? = null
        val value = try {
            executeToolWithDispatchTimeout(toolCall, thinking, iteration, snapshot)
        } catch (e: ToolLoopExit) {
            exitContent = e.finalContent
            emptyMap()
        } catch (e: kotlinx.coroutines.CancellationException) {
            if (operationId != null) {
                operationController?.markUnknown(operationId, "运行被停止，已分派操作的结果未确认")
            }
            throw e
        } catch (e: Exception) {
            if (operationId == null) throw e
            operationController?.markUnknown(operationId, "工具执行异常：${e.message.orEmpty().take(160)}")
            return ToolCallOutcome(
                toolCall,
                mapOf(
                    "success" to false,
                    "recovery" to "result_unknown",
                    "message" to "操作可能已生效，但结果尚未确认；任务已暂停，需先核查实际状态。"
                ),
                exitContent = null,
                operationId = operationId,
                operationPaused = true
            )
        }
        return ToolCallOutcome(toolCall, value, exitContent, operationId)
    }

    return ledger.withWorkLease {
    for (iteration in 0 until maxIterations) {
        if (shouldStop()) {
            return result(AgentLoopExitReason.CANCELLED, iterations = iteration)
        }

        // 运行预算：每轮模型调用前先看成本边界，超限就带进度收尾。
        budgetStopOrNull(iteration)?.let { return it }

        // 注入排队用户消息：在下一轮模型调用（即下一次工具决策）前插入上下文，
        // 使用户的加急消息先于后续工具调用被模型看到。
        val injectedUserMessages = pendingUserMessages()
            .filter(String::isNotBlank)
        if (injectedUserMessages.isNotEmpty()) {
            for (content in injectedUserMessages) {
                // 主会话排队消息已单独持久化；子代理完成通知则需写进该任务的恢复上下文。
                appendMessage(
                    mutableMapOf("role" to "user", "content" to content),
                    persist = persistPendingUserMessages
                )
            }
        }

        hooks?.onIterationStart?.invoke(iteration, toolMessages.map { it.toMap() })
        hooks?.onAgentIterationStart?.invoke(iteration, toolMessages.map { it.toMap() })

        // 循环内上下文管理：一次长任务可能产生几十个工具结果，全部堆在上下文里既会超预算
        // 也会稀释注意力。这里在每次模型调用前检查预算，超限时按"从最旧到最新"就地裁剪
        // 工具结果正文（保留角色/结构），并在必要时做一次整体硬裁剪兜底。
        val contextTrimNotice = manageInLoopContextBudget(
            toolMessages = toolMessages,
            budgetTokens = contextBudgetTokens(),
            outputReserveRatio = contextOutputReserveRatio,
            preserveConversation = preserveConversation,
            inputOverheadTokens = inputOverheadTokensProvider
                ?.invoke(toolMessages.map { it.toMap() })
                ?: inputOverheadTokens,
            evidenceRef = evidenceReference
        )
        if (contextTrimNotice != null) {
            hooks?.onContextTrimmed?.invoke(toolMessages.map { it.toMap() })
            com.nekobot.app.data.local.LocalLogger.i("AgentService", R.string.log_svc_context_trim, iteration, toolMessages.size, contextTrimNotice)
        }

        // 调用前原子预留"估算输入 + 最大输出"：并发子任务不能同时消费同一笔余额。
        val reservation = when (val decision = ledger.tryReserve(budgetReservation(toolMessages.map { it.toMap() }))) {
            is AgentBudgetDecision.Allowed -> decision.reservation
            is AgentBudgetDecision.Denied -> {
                val breach = decision.outcome.breach
                budgetBreach = breach
                val snapshot = ledger.snapshot()
                return result(
                    exitReason = AgentLoopExitReason.BUDGET_LIMIT,
                    finalContentArg = agentBudgetStopContent(
                        breach = breach,
                        inputTokens = snapshot.usedTokens,
                        outputTokens = 0L,
                        elapsedMs = snapshot.elapsedMs,
                        iteration = iteration,
                        costUsd = snapshot.usedCostUsd
                    ),
                    iterations = iteration
                )
            }
        }

        val callStartNanos = System.nanoTime()
        var iterationDurationMs = 0.0
        val response = try {
            AgentRunBudgetLedger.withActiveDispatch(ledger, reservation.requestId) {
                modelCall(toolMessages.map { it.toMap() }, shouldStop())
            }
        } catch (e: ToolLoopExit) {
            if (ledger.reservation(reservation.requestId)?.dispatched == true) ledger.settleUnknown(reservation.requestId)
            else ledger.cancelUnsent(reservation.requestId)
            return result(
                AgentLoopExitReason.WAITING_USER,
                finalContentArg = e.finalContent,
                iterations = iteration + 1
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            // 取消异常必须继续传播；已发出的请求保留估算，未发出的释放预留。
            if (ledger.reservation(reservation.requestId)?.dispatched == true) ledger.settleUnknown(reservation.requestId)
            else ledger.cancelUnsent(reservation.requestId)
            throw e
        } catch (e: Exception) {
            if (ledger.reservation(reservation.requestId)?.dispatched == true) ledger.settleUnknown(reservation.requestId)
            else ledger.cancelUnsent(reservation.requestId)
            if (shouldStop()) {
                return result(AgentLoopExitReason.CANCELLED, iterations = iteration + 1)
            }
            throw ToolLoopModelError(e, iteration)
        } finally {
            // 每次迭代都累计：循环结束后得到本轮全部模型调用的生成耗时，不含工具执行时间
            iterationDurationMs = (System.nanoTime() - callStartNanos) / 1_000_000.0
            modelCallDurationMs += iterationDurationMs
            modelCallCount += 1
        }
        if (shouldStop()) {
            return result(AgentLoopExitReason.CANCELLED, iterations = iteration + 1)
        }

        // 提取模型追踪信息
        (response["_model_id"] as? String)?.let { currentModelId = it }
        (response["_model_name"] as? String)?.let { currentModelName = it }
        (response["_model_actual_name"] as? String)?.let { currentModelActualName = it }
        @Suppress("UNCHECKED_CAST")
        (response["_failover_events"] as? List<Map<String, Any>>)?.let { allFailoverEvents.addAll(it) }

        mergeUsage(usageTotal, response["usage"])

        // 完成后按实际模型与用量结算；无用量时保留预估计入已用，等待迟到记录按编号替换。
        val rawUsage = response["usage"] as? Map<*, *>
        val usageKnown = rawUsage != null && rawUsage.keys.any { key ->
            key in setOf("prompt_tokens", "input_tokens", "completion_tokens", "output_tokens", "total_tokens") &&
                rawUsage[key] is Number
        }
        if (usageKnown) {
            val reported = rawUsage.orEmpty()
            val inputTokens = (reported["prompt_tokens"] as? Number)?.toLong()
                ?: (reported["input_tokens"] as? Number)?.toLong()
                ?: (reported["total_tokens"] as? Number)?.toLong()
                ?: 0L
            val outputTokens = (reported["completion_tokens"] as? Number)?.toLong()
                ?: (reported["output_tokens"] as? Number)?.toLong()
                ?: 0L
            val settledModel = (response["_model_actual_name"] as? String)?.takeIf(String::isNotBlank)
                ?: (response["_model_name"] as? String)
            ledger.settle(reservation.requestId, inputTokens, outputTokens, settledModel)
        } else {
            ledger.settleUnknown(reservation.requestId)
        }

        // 本轮（这一次模型调用）的用量与模型：随下面的 assistant 消息一起落库，
        // 之后按模型聚合写回助手消息，供消息详情展示用过哪些模型。
        val callUsage = modelCallUsageOf(
            iteration = iteration,
            modelId = currentModelId,
            modelName = currentModelName,
            actualModel = currentModelActualName,
            usage = (response["usage"] as? Map<String, Any>).orEmpty(),
            durationMs = iterationDurationMs,
            failovers = parseModelCallFailovers(response["_failover_events"])
        )
        usageRecords += callUsage
        hooks?.onModelUsageRecorded?.invoke(callUsage)

        @Suppress("UNCHECKED_CAST")
        val toolCalls = (response["tool_calls"] as? List<Map<String, Any>>)
            .orEmpty()
            .map(::normalizeAgentToolCall)
        val responseReasoning = (response["reasoning_content"] as? String)
            ?: (response["thinking_content"] as? String)
            ?: ""
        if (responseReasoning.isNotBlank()) finalReasoning = responseReasoning
        val thinkingContent = responseReasoning.ifBlank { (response["content"] as? String).orEmpty() }

        if (toolCalls.isNotEmpty()) {
            // 模型已经给出下一批工具调用，但预算可能刚好在这一轮用尽：
            // 先收尾，避免"已经超预算还继续开新工具"。
            budgetStopOrNull(iteration)?.let { return it }
            val protocolReasoning = (response[NATIVE_CHARACTER_THINKING_CONTENT] as? String) ?: responseReasoning
            val protocolSignature = (response[NATIVE_CHARACTER_THINKING_SIGNATURE] as? String)
                ?: (response["thinking_signature"] as? String)
            // 构造 assistant 消息（含 tool_calls）
            val toolCallEntries = toolCalls.map { tc ->
                val historyCall = sanitizeSensitiveAgentToolCall(tc)
                buildMap {
                    put("id", tc["id"] ?: "")
                    put("type", "function")
                    val funcMap = mutableMapOf<String, Any>(
                        "name" to (historyCall["name"] ?: ""),
                        "arguments" to agentGson.toJson(historyCall["arguments"] ?: emptyMap<String, Any>())
                    )
                    tc["_thought_signature"]?.let { funcMap["_thought_signature"] = it }
                    put("function", funcMap)
                }
            }
            appendMessage(buildMap<String, Any> {
                put("role", "assistant")
                put("content", response["content"] ?: "")
                put("tool_calls", toolCallEntries)
                if (protocolReasoning.isNotBlank()) {
                    // DeepSeek 等提供商要求后续工具轮次原样带回 reasoning_content。
                    put("reasoning_content", protocolReasoning)
                    // Anthropic 扩展思考还要求带回思考块签名（signature），
                    // 缺失会让下一轮带工具结果的请求被服务端判为非法。
                    protocolSignature
                        ?.takeIf { it.isNotBlank() }
                        ?.let { put("reasoning_signature", it) }
                }
            }.toMutableMap(), usage = callUsage)
            // 带工具调用的正文属于中间回复：气泡会被下一轮替换，回调给进度卡片留档
            hooks?.onIntermediateContent?.invoke((response["content"] as? String).orEmpty())
            // 执行每个工具调用：连续的只读工具并行执行（结果顺序与副作用顺序保持不变）
            var loopAbortMessage: String? = null
            var callIndex = 0
            val iterationToolResults = mutableListOf<Map<String, Any>>()
            while (callIndex < toolCalls.size) {
                if (shouldStop()) {
                    return result(AgentLoopExitReason.CANCELLED, iterations = iteration + 1)
                }
                val batch = nextParallelToolBatch(toolCalls, callIndex)
                if (batch.isEmpty()) break

                // 1) 预检串行执行：守卫与参数校验的顺序必须稳定，越界调用直接返回错误结果。
                val prepared = mutableListOf<Triple<Map<String, Any>, String?, String?>>()
                for (toolCall in batch) {
                    hooks?.onToolStart?.invoke(
                        sanitizeSensitiveAgentToolCall(toolCall),
                        thinkingContent,
                        iteration,
                        toolMessages.map { it.toMap() }
                    )
                    val loopGuardMessage = loopAbortMessage ?: loopGuard.inspect(toolCall)
                    if (loopAbortMessage == null && loopGuardMessage != null) {
                        loopAbortMessage = loopGuardMessage
                    }
                    // Agent Hook：工具执行前拦截（agent.tool.before_call + tool_block 动作）
                    val hookBlockMessage = if (loopGuardMessage == null) {
                        hooks?.onAgentToolBeforeCall
                            ?.invoke(sanitizeSensitiveAgentToolCall(toolCall), iteration)
                            ?.takeIf(String::isNotBlank)
                            ?.let { "工具调用已被 Hook 拦截：$it" }
                    } else {
                        null
                    }
                    val validationMessage = validateAgentToolCall(toolCall) ?: hookBlockMessage
                    prepared.add(Triple(toolCall, loopGuardMessage, validationMessage))
                }

                // 2) 执行：只读工具并行，其余（含单个调用）串行。
                val snapshot = toolMessages.map { it.toMap() }
                val outcomes: List<ToolCallOutcome> = if (batch.size > 1) {
                    coroutineScope {
                        prepared.map { (toolCall, loopGuardMessage, validationMessage) ->
                            async(Dispatchers.IO) {
                                executeToolCallOutcome(
                                    toolCall,
                                    loopGuardMessage,
                                    validationMessage,
                                    iteration,
                                    thinkingContent,
                                    snapshot
                                )
                            }
                        }.map { it.await() }
                    }
                } else {
                    prepared.map { (toolCall, loopGuardMessage, validationMessage) ->
                        executeToolCallOutcome(
                            toolCall,
                            loopGuardMessage,
                            validationMessage,
                            iteration,
                            thinkingContent,
                            snapshot
                        )
                    }
                }

                // 3) 结果处理串行执行：保证 tool 消息顺序与模型给出的 tool_calls 顺序一致。
                for ((outcomeIndex, outcome) in outcomes.withIndex()) {
                    if (outcome.exitContent != null) {
                        // 等待确认时操作尚未真正分派，不记为已执行，也不能变成未知写操作。
                        outcome.operationId?.let { operationController?.markNotExecuted(it) }
                        return result(
                            AgentLoopExitReason.WAITING_USER,
                            finalContentArg = outcome.exitContent,
                            iterations = iteration + 1
                        )
                    }
                    if (shouldStop()) {
                        outcome.operationId?.let {
                            operationController?.markUnknown(it, "运行停止前已分派，结果未提交")
                        }
                        return result(AgentLoopExitReason.CANCELLED, iterations = iteration + 1)
                    }
                    val toolCall = outcome.toolCall
                    val toolResult = outcome.result
                    iterationToolResults += toolResult
                    try {
                        taskAcceptance?.observeToolResult(toolCall, toolResult)
                    } catch (_: Exception) {
                        // 验收条件无法保存时不能把任务宣告为完成；在最终收尾处按未通过处理。
                        acceptanceStorageUnavailable = true
                    }

                    // Agent Hook：工具执行后（agent.tool.after_call）
                    hooks?.onAgentToolAfterCall?.invoke(
                        sanitizeSensitiveAgentToolCall(toolCall),
                        toolResult,
                        iteration
                    )

                    var toolHistoryMessage: Map<String, Any>? = null
                    if (hooks?.onToolResult != null) {
                        toolHistoryMessage = hooks.onToolResult.invoke(
                            sanitizeSensitiveAgentToolCall(toolCall),
                            toolResult,
                            thinkingContent,
                            iteration,
                            toolMessages.map { it.toMap() }
                        )
                    }

                    if (toolHistoryMessage == null) {
                        toolHistoryMessage = mapOf(
                            "role" to "tool",
                            "tool_call_id" to (toolCall["id"] as? String ?: ""),
                            "name" to (toolCall["name"] as? String ?: ""),
                            "content" to buildToolMessageContent(toolResult)
                        )
                    }

                    try {
                        appendMessage(toolHistoryMessage.toMutableMap())
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (outcome.operationId == null) throw e
                        // 外部已生效但结果/回执没有提交：转为未知并停止本轮，剩余调用不得继续派发。
                        operationController?.markUnknown(outcome.operationId, "工具结果回执写入失败")
                        return result(
                            AgentLoopExitReason.WAITING_USER,
                            finalContentArg = "有操作的结果回执未能保存，已暂停执行。请先核查实际状态后再继续。",
                            iterations = iteration + 1
                        )
                    }
                    if (outcome.operationId != null && !outcome.operationPaused) {
                        // 生产环境已在 persistAgentToolMessage 的同一事务中结算；这里是幂等补结算。
                        operationController?.settleMessage(outcome.operationId, toolHistoryMessage)
                    }
                    if (outcome.operationPaused) {
                        // 给同批尚未执行的调用补齐结构化协议响应，区分"尚未执行"与"结果未知"。
                        for (restIndex in (callIndex + outcomeIndex + 1) until toolCalls.size) {
                            val rest = toolCalls[restIndex]
                            val restMessage = mapOf(
                                "role" to "tool",
                                "tool_call_id" to (rest["id"] as? String ?: ""),
                                "name" to (rest["name"] as? String ?: ""),
                                "content" to buildToolMessageContent(
                                    mapOf(
                                        "success" to false,
                                        "recovery" to "not_started",
                                        "message" to "前一个操作结果未知或未确认；此调用尚未执行。"
                                    )
                                )
                            )
                            try {
                                appendMessage(restMessage.toMutableMap())
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                // 存储仍不可用时不强求补齐；恢复时会按回执重新生成结构化响应。
                                break
                            }
                        }
                        return result(
                            AgentLoopExitReason.WAITING_USER,
                            finalContentArg = "有操作的结果未知或尚未执行，任务已暂停。请先核查实际状态，再决定是否继续。",
                            iterations = iteration + 1
                        )
                    }
                }

                callIndex += batch.size
            }
            hooks?.onCheckpoint?.invoke(iteration, toolMessages.map { it.toMap() })
            if (!acceptanceStorageUnavailable &&
                progressMonitor != null &&
                taskAcceptance != null &&
                taskAcceptance.hasConditions()
            ) {
                val snapshot = taskAcceptance.progressSnapshot(iteration)
                val action = progressMonitor.observe(
                    snapshot.copy(
                        waitingForUser = iterationToolResults.any { it.signalsWaitForUser() },
                        awaitingBackgroundTask = iterationToolResults.any { it.signalsBackgroundTask() },
                        longRunningOperation = iterationToolResults.any { it.signalsLongRunning() },
                        paginationProgress = iterationToolResults.any { it.signalsPagination() }
                    )
                )
                if (action == ProgressAction.PAUSE) {
                    return result(
                        AgentLoopExitReason.STALLED,
                        finalContentArg = taskAcceptance.progressFeedback(action),
                        iterations = iteration + 1
                    )
                }
                if (action != ProgressAction.NONE) {
                    appendMessage(
                        mutableMapOf("role" to "system", "content" to taskAcceptance.progressFeedback(action)),
                        persist = false
                    )
                }
            }
            loopAbortMessage?.let { message ->
                return result(AgentLoopExitReason.STALLED, finalContentArg = message, iterations = iteration + 1)
            }
            continue
        }

        // 终态答复前先结算后的预算检查：本轮用量可能已越过上限。
        budgetStopOrNull(iteration)?.let { return it }

        // 无工具调用，提取最终内容
        finalContent = (response["content"] as? String) ?: ""
        val finishReason = (response["finish_reason"] as? String) ?: ""
        consecutiveErrors = if (finalContent.isNotEmpty()) 0 else consecutiveErrors + 1

        // 处理 content_filter
        if (finishReason == "content_filter") {
            if (finalContent.isEmpty()) {
                finalContent = "抱歉，我的回答触发了内容安全过滤，请换个话题试试。"
            }
            return result(AgentLoopExitReason.FILTERED, iterations = iteration + 1)
        }

        // 输出截断：保留已有部分作为进度，但不得当作完整完成。
        if (finishReason in TRUNCATED_FINISH_REASONS) {
            return result(AgentLoopExitReason.TRUNCATED, iterations = iteration + 1)
        }

        if (shouldStopToolLoop(finalContent, finishReason, iteration, maxIterations, consecutiveErrors, maxConsecutiveErrors)) {
            if (finalContent.trimEnd().endsWith("break")) {
                finalContent = stripLegacyBreakMarker(finalContent)
            }
            val reason = if (finalContent.isBlank()) {
                AgentLoopExitReason.EMPTY_RESPONSE
            } else {
                AgentLoopExitReason.FINAL_RESPONSE
            }
            if (reason == AgentLoopExitReason.FINAL_RESPONSE && taskAcceptance != null) {
                if (acceptanceStorageUnavailable) {
                    return result(
                        AgentLoopExitReason.STALLED,
                        finalContentArg = "验收状态未能保存，已暂停，不能确认任务完成。",
                        iterations = iteration + 1
                    )
                }
                val verdict = runCatching { taskAcceptance.evaluate() }.getOrElse {
                    return result(
                        AgentLoopExitReason.STALLED,
                        finalContentArg = "验收检查失败，已暂停，不能确认任务完成。",
                        iterations = iteration + 1
                    )
                }
                lastTaskVerdict = verdict
                if (!verdict.completed) {
                    if (verdict.status == TaskVerdictStatuses.BLOCKED) {
                        return result(
                            AgentLoopExitReason.WAITING_USER,
                            finalContentArg = taskAcceptance.blockedMessage(verdict),
                            iterations = iteration + 1
                        )
                    }
                    if (!taskAcceptance.tryConsumeRepairRound()) {
                        return result(
                            AgentLoopExitReason.STALLED,
                            finalContentArg = taskAcceptance.repairExhaustedMessage(verdict),
                            iterations = iteration + 1
                        )
                    }
                    // 反馈只进入模型上下文，不写入聊天记录；候选答复不提前交付给用户。
                    appendMessage(
                        mutableMapOf(
                            "role" to "system",
                            "content" to taskAcceptance.repairFeedback(verdict)
                        ),
                        persist = false
                    )
                    continue
                }
            }
            return result(reason, iterations = iteration + 1)
        }

        // 未停止，继续循环
        appendMessage(mutableMapOf("role" to "assistant", "content" to finalContent), usage = callUsage)
        // 无工具调用但循环继续：该正文同样会被下一轮覆盖，回调给进度卡片留档
        hooks?.onIntermediateContent?.invoke(finalContent)
    }

    // 达到最大迭代次数仍未停止
    if (finalContent.isEmpty()) {
        for (message in toolMessages.reversed()) {
            if (message["role"] == "assistant") {
                finalContent = (message["content"] as? String) ?: ""
                break
            }
        }
    }

    return result(AgentLoopExitReason.ITERATION_LIMIT, iterations = maxIterations)
    }
}

/**
 * 运行工具循环会话（含工具调用历史恢复）。
 */
suspend fun runToolLoopSession(session: ToolLoopSession): ToolExecutionResult {
    val preparedMessages = applyToolCallHistory(session.initialMessages, session.toolCallHistory)
    val loopResult = runToolCallLoop(
        preparedMessages,
        session.modelCall,
        session.toolExecutor,
        maxIterations = session.maxIterations,
        maxConsecutiveErrors = session.maxConsecutiveErrors,
        hooks = session.hooks,
        shouldStop = session.shouldStop,
        pendingUserMessages = session.pendingUserMessages,
        persistPendingUserMessages = session.persistPendingUserMessages,
        contextBudgetTokens = session.contextBudgetTokens,
        preserveConversation = session.preserveConversation,
        inputOverheadTokens = session.inputOverheadTokens,
        toolTimeoutMs = session.toolTimeoutMs,
        budget = session.budget,
        budgetLedger = session.budgetLedger,
        budgetReservation = session.budgetReservation,
        nowMs = session.nowMs,
        evidenceReference = session.evidenceReference,
        operationController = session.operationController,
        taskAcceptance = session.taskAcceptance,
        progressMonitor = session.progressMonitor
    )
    return ToolExecutionResult(loopResult = loopResult, preparedMessages = preparedMessages)
}

/**
 * 从循环结果中解析最终内容。
 *
 * 本地 send_message 工具本身不会额外创建聊天气泡；部分模型会把最终答复只放进该工具，
 * 随后的空 assistant 结束包会让 loopResult.finalContent 为空。此时必须把最后一次成功发送
 * 的内容提升为公开回复，否则 UI、Room 与自动命名都会收到空字符串。
 */
fun resolveLoopFinalContent(loopResult: ToolLoopResult, defaultContent: String = ""): String {
    if (loopResult.finalContent.isNotEmpty()) return loopResult.finalContent
    loopResult.toolMessages.asReversed().firstNotNullOfOrNull { message ->
        if (message["role"] != "tool" || message["name"] != "send_message") {
            return@firstNotNullOfOrNull null
        }
        val rawContent = message["content"] as? String ?: return@firstNotNullOfOrNull null
        runCatching {
            @Suppress("UNCHECKED_CAST")
            val result = agentGson.fromJson(rawContent, Map::class.java) as? Map<String, Any>
            (result?.get("_send_message") as? String)?.takeIf(String::isNotBlank)
        }.getOrNull()
    }?.let { return it }
    if (loopResult.toolMessages.isNotEmpty()) {
        val lastMsg = loopResult.toolMessages.last()
        if (lastMsg["role"] == "assistant") {
            return (lastMsg["content"] as? String) ?: defaultContent
        }
    }
    return defaultContent
}

/** 构建"继续"响应 */
fun buildContinueChatResponse(
    finalContent: String = "【生成已停止 - 工具调用记录已保存，回复「继续」可继续执行】",
    toolMessages: List<Map<String, Any>>? = null,
    toolTrace: List<Map<String, Any>>? = null
): ChatResponse {
    val trace = toolTrace ?: extractToolCallHistory(toolMessages ?: emptyList())
    return ChatResponse(finalContent = finalContent, canContinue = true, toolTrace = trace)
}

// ============================================================================
// 工具确认处理
// ============================================================================

private val CONFIRM_KEYWORDS = setOf("确认", "同意", "确认执行", "是", "yes", "y", "ok", "执行")
private val REJECT_KEYWORDS = setOf("取消", "拒绝", "否", "不执行", "no", "n", "cancel")
private val CONFIRM_EXACT = setOf("是", "y", "ok", "执行")
private val REJECT_EXACT = setOf("否", "n", "cancel")

/**
 * 检测用户输入是否为确认/拒绝关键词。
 * @return "confirm" / "reject" / null
 */
fun detectConfirmation(content: String): String? {
    val stripped = content.trim().lowercase()
    if (stripped.isEmpty()) return null
    val strippedClean = stripped.trimEnd('。', '.', '!', '！', '?', '？', '~')

    val multiConfirm = CONFIRM_KEYWORDS - CONFIRM_EXACT
    val multiReject = REJECT_KEYWORDS - REJECT_EXACT

    var isConfirm = stripped in CONFIRM_KEYWORDS ||
        strippedClean in CONFIRM_KEYWORDS ||
        multiConfirm.any { strippedClean == it }
    if (!isConfirm) isConfirm = strippedClean in CONFIRM_EXACT

    var isReject = stripped in REJECT_KEYWORDS ||
        strippedClean in REJECT_KEYWORDS ||
        multiReject.any { strippedClean == it }
    if (!isReject) isReject = strippedClean in REJECT_EXACT

    if (isConfirm && isReject) return null  // 歧义
    return when {
        isConfirm -> "confirm"
        isReject -> "reject"
        else -> null
    }
}
