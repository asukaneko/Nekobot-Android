package com.nekobot.app.data.local.ai

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import java.net.URI
import java.security.MessageDigest

/**
 * 操作回执状态（M3）。
 *
 * 与模型生成的调用编号不同，逻辑操作编号由运行时分配并在恢复后保持稳定。
 * 状态推进只允许按计划书 7.1 的方向进行，终态不能被迟到回调覆盖。
 */
internal object AgentOperationStates {
    const val PREPARED = "prepared"
    const val RUNNING = "running"
    const val SUCCEEDED = "succeeded"
    const val FAILED = "failed"
    const val UNKNOWN = "unknown"
    const val WAITING_USER = "waiting_user"
    const val NEEDS_REVIEW = "needs_review"
    const val CANCELLED = "cancelled"

    val TERMINAL = setOf(SUCCEEDED, FAILED, CANCELLED)

    /** 未决：恢复后不能按普通缓存清理，同一意图不得自动重放。 */
    val UNRESOLVED = setOf(PREPARED, RUNNING, UNKNOWN, WAITING_USER, NEEDS_REVIEW)
}

internal enum class AgentOperationRisk(val wireValue: String) {
    READ_ONLY("read_only"),
    REVERSIBLE_WRITE("reversible_write"),
    HIGH_RISK("high_risk");

    companion object {
        fun fromWire(raw: String?): AgentOperationRisk =
            entries.firstOrNull { it.wireValue == raw } ?: HIGH_RISK
    }
}

/** 运行期稳定的操作作用域：主任务用根运行 id 作为 taskId，子任务使用子任务 id 与执行代次。 */
internal data class AgentOperationScope(
    val sessionId: String,
    val rootRunId: String,
    val taskId: String,
    val generation: Int
)

internal data class AgentOperationRecord(
    val operationId: String,
    val sessionId: String,
    val rootRunId: String,
    val taskId: String,
    val generation: Int,
    val toolName: String,
    val toolCallId: String?,
    val stepIndex: Int,
    val target: String,
    val riskLevel: String,
    val state: String,
    val intentDigest: String,
    val resultRef: String? = null,
    val userDecision: String? = null,
    val createdAt: Long,
    val updatedAt: Long
)

internal sealed interface AgentOperationPreparation {
    /** 只读工具，不需要回执。 */
    data object ReadOnly : AgentOperationPreparation

    /** 已写入 PREPARED，可按正常授权与调用流程继续。 */
    data class Execute(val record: AgentOperationRecord) : AgentOperationPreparation

    /** 同一意图存在未决操作：分派层直接拒绝，不能自动重放。 */
    data class Blocked(val existing: AgentOperationRecord, val message: String) : AgentOperationPreparation
}

/** 操作回执存储。生产实现是 Room，离线 harness 使用内存实现。 */
internal interface AgentOperationJournal {
    fun find(operationId: String): AgentOperationRecord?
    fun all(rootRunId: String): List<AgentOperationRecord>
    fun unresolved(rootRunId: String): List<AgentOperationRecord>
    fun findByToolCall(rootRunId: String, toolCallId: String): AgentOperationRecord?
    fun insert(record: AgentOperationRecord): Boolean
    fun update(
        operationId: String,
        state: String,
        resultRef: String?,
        userDecision: String?,
        updatedAt: Long,
        eventType: String,
        summary: String
    ): Boolean
}

/**
 * 操作分类与意图归一。
 *
 * 只读工具沿用并行白名单并补充明确只读的设备查询；未识别的工具（MCP、插件、
 * 用户自定义命令）一律按高风险写入处理，宁可多记回执也不静默重放。
 */
internal object AgentToolOperationPolicy {
    private val readOnlyTools: Set<String> = parallelSafeToolIds + setOf(
        "tool_search",
        "android_help",
        "android_wait_for_idle",
        "android_ui_tree",
        "android_screenshot",
        "android_notifications",
        "list_stickers",
        "view_sticker",
        "understand_image",
        "todo_read",
        "subagent_list",
        "subagent_get",
        "ask_user_question",
        "request_environment_variables"
    )

    private val highRiskTools: Set<String> = setOf(
        "exec_command",
        "shell_job",
        "plugin_use",
        "browser_use",
        "download_file",
        "send_message",
        "send_sticker",
        "workspace_send_file",
        "subagent",
        "subagent_resume",
        "subagent_kill",
        "subagent_pause",
        "subagent_retry",
        "android_clipboard_write",
        "android_ui_click",
        "android_ui_set_text",
        "android_ui_scroll",
        "android_ui_tap",
        "android_ui_swipe",
        "android_ui_ime_action",
        "android_ui_paste",
        "android_global_action",
        "android_open_url",
        "android_open_app",
        "android_open_settings",
        "android_create_calendar_event",
        "android_set_alarm",
        "android_volume",
        "android_media_control",
        "android_notification_action",
        "workspace_delete_file"
    )

    fun riskOf(toolName: String): AgentOperationRisk {
        val name = toolName.trim()
        if (name.isEmpty()) return AgentOperationRisk.HIGH_RISK
        if (isReadOnly(name)) return AgentOperationRisk.READ_ONLY
        if (name in highRiskTools) return AgentOperationRisk.HIGH_RISK
        if (name.startsWith("mcp__")) return AgentOperationRisk.HIGH_RISK
        if (name.startsWith("plugin_")) return AgentOperationRisk.HIGH_RISK
        if (name.startsWith("android_")) return AgentOperationRisk.HIGH_RISK
        if (name.startsWith("skill_") && name !in readOnlyTools) return AgentOperationRisk.HIGH_RISK
        if (name.contains("delete", ignoreCase = true) ||
            name.contains("remove", ignoreCase = true) ||
            name.contains("uninstall", ignoreCase = true)
        ) {
            return AgentOperationRisk.HIGH_RISK
        }
        if (name.startsWith("db_")) {
            return if (isReadOnly(name)) AgentOperationRisk.READ_ONLY else AgentOperationRisk.REVERSIBLE_WRITE
        }
        return if (isReadOnly(name)) AgentOperationRisk.READ_ONLY else AgentOperationRisk.REVERSIBLE_WRITE
    }

    fun isReadOnly(toolName: String): Boolean {
        val name = toolName.trim()
        if (name in readOnlyTools) return true
        if (name.startsWith("db_list_") || name.startsWith("db_get_") || name.startsWith("db_token_")) return true
        if (name == "db_session_token_usage") return true
        return false
    }

    /** 规范化的操作意图摘要：键排序、嵌套结构递归展开，不保存原始参数。 */
    fun intentDigest(toolName: String, args: Map<String, Any?>): String {
        val canonical = JsonObject().apply {
            addProperty("tool", toolName)
            add("args", canonicalJson(args))
        }
        return sha256(canonical.toString())
    }

    private fun canonicalJson(value: Any?): JsonElement = when (value) {
        null -> com.google.gson.JsonNull.INSTANCE
        is Map<*, *> -> JsonObject().apply {
            value.entries
                .mapNotNull { (key, item) -> key?.toString()?.let { it to item } }
                .sortedBy { it.first }
                .forEach { (key, item) -> add(key, canonicalJson(item)) }
        }
        is Iterable<*> -> JsonArray().apply { value.forEach { add(canonicalJson(it)) } }
        is Array<*> -> JsonArray().apply { value.forEach { add(canonicalJson(it)) } }
        is Number -> JsonPrimitive(value)
        is Boolean -> JsonPrimitive(value)
        else -> JsonPrimitive(value.toString())
    }

    private fun sha256(text: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /**
     * 回执只保存可展示的目标摘要。
     *
     * 路径只保留最后一段，URL 去掉用户信息与查询参数，其余字段经过统一脱敏与截断。
     */
    fun describeTarget(toolName: String, args: Map<String, Any?>): String {
        val raw = firstTargetValue(args)
        if (raw.isNullOrBlank()) return toolName
        val cleaned = when {
            looksLikeUrl(raw) -> stripUrl(raw)
            looksLikePath(raw) -> raw.trim().trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')
            else -> raw
        }
        val sanitized = AgentEventPayloadSanitizer.sanitizeText(cleaned)
        return sanitized.take(120).ifBlank { toolName }
    }

    private fun firstTargetValue(args: Map<String, Any?>): String? {
        listOf("path", "file_path", "target", "url", "uri", "command", "action", "operation", "name", "query")
            .forEach { key ->
                val value = args[key]?.toString()
                if (!value.isNullOrBlank()) return value
            }
        return null
    }

    private fun looksLikeUrl(value: String): Boolean = value.startsWith("http://") || value.startsWith("https://")

    private fun looksLikePath(value: String): Boolean =
        value.contains('/') || value.contains('\\') || value.contains(':')

    private fun stripUrl(raw: String): String = runCatching {
        val uri = URI(raw.trim())
        val scheme = uri.scheme ?: return@runCatching raw
        val host = uri.host ?: return@runCatching raw
        val port = if (uri.port >= 0) ":${uri.port}" else ""
        "$scheme://$host$port${uri.rawPath.orEmpty()}"
    }.getOrDefault(raw)
}

/**
 * 操作回执控制器：把执行前准入、未知拦截和结果结算集中在一处。
 *
 * 只做状态机与持久化调用，不直接执行工具。工具循环在所有外部调用前调用
 * [prepare]/[markRunning]，在工具结果落库时调用 [settlePersisted]。
 */
class AgentOperationController internal constructor(
    internal val scope: AgentOperationScope,
    private val journal: AgentOperationJournal,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val idGenerator: () -> String = { java.util.UUID.randomUUID().toString() }
) {
    /**
     * 恢复旧代次遗留的回执：PREPARED 从未分派，转为 CANCELLED；RUNNING 已分派但
     * 没有提交结果，转为 UNKNOWN。旧代次记录保留，供分派层拦截重复意图。
     */
    internal fun recoverStale(): Int {
        var changed = 0
        journal.unresolved(scope.rootRunId)
            .filter {
                it.taskId == scope.taskId && it.generation < scope.generation &&
                    (it.state == AgentOperationStates.PREPARED || it.state == AgentOperationStates.RUNNING)
            }
            .forEach { record ->
                val next = if (record.state == AgentOperationStates.PREPARED) {
                    AgentOperationStates.CANCELLED
                } else {
                    AgentOperationStates.UNKNOWN
                }
                if (transition(record, next, summary = "恢复：旧代次未决操作转为 $next")) changed += 1
            }
        return changed
    }

    internal fun prepare(toolCall: Map<String, Any>, iteration: Int): AgentOperationPreparation {
        val toolName = (toolCall["name"] as? String).orEmpty()
        val risk = AgentToolOperationPolicy.riskOf(toolName)
        if (risk == AgentOperationRisk.READ_ONLY) return AgentOperationPreparation.ReadOnly
        @Suppress("UNCHECKED_CAST")
        val args = (toolCall["arguments"] as? Map<String, Any?>).orEmpty()
        val digest = AgentToolOperationPolicy.intentDigest(toolName, args)
        val unresolved = journal.unresolved(scope.rootRunId).firstOrNull {
            it.intentDigest == digest && it.toolName == toolName && it.state != AgentOperationStates.PREPARED
        }
        if (unresolved != null) {
            return AgentOperationPreparation.Blocked(
                unresolved,
                "检测到相同意图的未决写操作（状态：${unresolved.state}，编号：${unresolved.operationId}）。" +
                    "为避免重复执行已暂停；请先核查实际状态，或由用户决定是否重试。"
            )
        }
        val now = nowMs()
        var operationId = idGenerator()
        var attempts = 0
        while (journal.find(operationId) != null && attempts < 4) {
            operationId = idGenerator()
            attempts += 1
        }
        if (journal.find(operationId) != null) {
            return AgentOperationPreparation.Blocked(
                AgentOperationRecord(
                    operationId = operationId,
                    sessionId = scope.sessionId,
                    rootRunId = scope.rootRunId,
                    taskId = scope.taskId,
                    generation = scope.generation,
                    toolName = toolName,
                    toolCallId = (toolCall["id"] as? String),
                    stepIndex = iteration,
                    target = toolName,
                    riskLevel = risk.wireValue,
                    state = AgentOperationStates.UNKNOWN,
                    intentDigest = digest,
                    createdAt = now,
                    updatedAt = now
                ),
                "无法分配唯一的操作编号，已暂停以避免重复执行。"
            )
        }
        val record = AgentOperationRecord(
            operationId = operationId,
            sessionId = scope.sessionId,
            rootRunId = scope.rootRunId,
            taskId = scope.taskId,
            generation = scope.generation,
            toolName = toolName,
            toolCallId = (toolCall["id"] as? String)?.takeIf(String::isNotBlank),
            stepIndex = iteration,
            target = AgentToolOperationPolicy.describeTarget(toolName, args),
            riskLevel = risk.wireValue,
            state = AgentOperationStates.PREPARED,
            intentDigest = digest,
            createdAt = now,
            updatedAt = now
        )
        return if (journal.insert(record)) {
            AgentOperationPreparation.Execute(record)
        } else {
            AgentOperationPreparation.Blocked(record.copy(state = AgentOperationStates.UNKNOWN), "操作意图无法落库，已暂停以避免盲目执行。")
        }
    }

    /** 授权与预算检查通过后、调用外部工具前持久化 RUNNING。失败时禁止继续执行。 */
    internal fun markRunning(operationId: String): Boolean {
        val current = journal.find(operationId) ?: return false
        if (current.state != AgentOperationStates.PREPARED) return false
        return transition(current, AgentOperationStates.RUNNING, summary = "操作已分派：${current.toolName}")
    }

    internal fun settle(operationId: String, state: String, resultRef: String? = null, summary: String? = null): Boolean {
        val current = journal.find(operationId) ?: return false
        if (current.state in AgentOperationStates.TERMINAL) return false
        return transition(current.copy(resultRef = resultRef), state, summary = summary ?: "操作结果：$state")
    }

    internal fun settleResult(operationId: String, result: Map<String, Any>): Boolean =
        settle(operationId, operationStateOfResult(result))

    internal fun settleMessage(operationId: String, message: Map<String, Any>): Boolean {
        val parsed = parseToolResultContent(message["content"]) ?: return settle(
            operationId,
            AgentOperationStates.UNKNOWN,
            summary = "工具结果格式无法识别，按未知处理"
        )
        return settleResult(operationId, parsed)
    }

    internal fun markUnknown(operationId: String, reason: String? = null): Boolean =
        settle(operationId, AgentOperationStates.UNKNOWN, summary = reason ?: "工具执行异常或回执未提交，结果未知")

    internal fun markFailed(operationId: String, reason: String? = null): Boolean =
        settle(operationId, AgentOperationStates.FAILED, summary = reason ?: "工具明确失败或未生效")

    internal fun markNotExecuted(operationId: String): Boolean =
        settle(operationId, AgentOperationStates.CANCELLED, summary = "授权/预算或预检未通过，未分派")

    /** 用户对无法核查的操作做出决定；只记录决定，不自动重放。 */
    internal fun recordUserDecision(operationId: String, decision: String): Boolean {
        val current = journal.find(operationId) ?: return false
        if (current.state in AgentOperationStates.TERMINAL) return false
        val nextState = when (decision) {
            "retry" -> AgentOperationStates.FAILED
            "discard", "skip" -> AgentOperationStates.CANCELLED
            else -> AgentOperationStates.WAITING_USER
        }
        return journal.update(
            operationId = operationId,
            state = nextState,
            resultRef = current.resultRef,
            userDecision = decision.take(32),
            updatedAt = nowMs(),
            eventType = AgentEventTypes.OPERATION_DECISION,
            summary = "用户决定：$decision（${current.toolName}）"
        )
    }

    internal fun unresolved(): List<AgentOperationRecord> = journal.unresolved(scope.rootRunId)

    /** 同一任务旧代次未决写操作仍须核查，供子任务自动重派判断，避免被其它任务阻塞。 */
    internal fun unresolvedForTask(): List<AgentOperationRecord> =
        journal.all(scope.rootRunId).filter {
            it.taskId == scope.taskId &&
                it.generation <= scope.generation &&
                it.state in AgentOperationStates.UNRESOLVED
        }

    private fun transition(record: AgentOperationRecord, nextState: String, summary: String): Boolean {
        val now = nowMs()
        return journal.update(
            operationId = record.operationId,
            state = nextState,
            resultRef = record.resultRef,
            userDecision = record.userDecision,
            updatedAt = now,
            eventType = eventTypeFor(nextState),
            summary = summary
        )
    }

    private fun eventTypeFor(state: String): String = when (state) {
        AgentOperationStates.PREPARED -> AgentEventTypes.OPERATION_PREPARED
        AgentOperationStates.RUNNING -> AgentEventTypes.OPERATION_DISPATCHED
        AgentOperationStates.UNKNOWN, AgentOperationStates.NEEDS_REVIEW,
        AgentOperationStates.WAITING_USER -> AgentEventTypes.OPERATION_UNKNOWN
        else -> AgentEventTypes.OPERATION_SETTLED
    }

    companion object {
        /** 从工具结果推断操作状态；未知标记优先于 success=true，不能把未知结果当成功。 */
        fun operationStateOfResult(result: Map<String, Any>): String {
            val explicit = result["_operation_state"]?.toString()?.lowercase()
                ?: result["operation_state"]?.toString()?.lowercase()
            if (explicit != null && explicit in AgentOperationStates.UNRESOLVED + AgentOperationStates.TERMINAL) {
                return explicit
            }
            if (result["recovery"]?.toString() == "result_unknown") return AgentOperationStates.UNKNOWN
            if (result["recovery"]?.toString() == "not_started") return AgentOperationStates.FAILED
            if (result["success"] == true) {
                return if (result["_operation_unknown"] == true) AgentOperationStates.UNKNOWN else AgentOperationStates.SUCCEEDED
            }
            return AgentOperationStates.FAILED
        }

        /** 从落库的工具消息正文还原结果；兼容纯文本 JSON 与多模态 content 数组。 */
        fun parseToolResultContent(content: Any?): Map<String, Any>? {
            val text = when (content) {
                is String -> content
                is List<*> -> content.firstNotNullOfOrNull { part ->
                    val map = part as? Map<*, *> ?: return@firstNotNullOfOrNull null
                    (map["text"] as? String)?.takeIf(String::isNotBlank)
                }
                else -> null
            } ?: return null
            return runCatching {
                val parsed = JsonParser.parseString(text)
                if (!parsed.isJsonObject) return@runCatching null
                @Suppress("UNCHECKED_CAST")
                Gson().fromJson(parsed, Map::class.java) as? Map<String, Any>
            }.getOrNull()
        }
    }
}

/** 离线/测试使用：保持插入顺序、可观察状态迁移，不接触 Room 或真实文件系统。 */
internal class InMemoryAgentOperationJournal(
    private val onUnknown: ((AgentOperationRecord) -> Unit)? = null
) : AgentOperationJournal {
    private val records = LinkedHashMap<String, AgentOperationRecord>()

    override fun find(operationId: String): AgentOperationRecord? = records[operationId]

    override fun all(rootRunId: String): List<AgentOperationRecord> =
        records.values.filter { it.rootRunId == rootRunId }

    override fun unresolved(rootRunId: String): List<AgentOperationRecord> =
        all(rootRunId).filter { it.state in AgentOperationStates.UNRESOLVED }

    override fun findByToolCall(rootRunId: String, toolCallId: String): AgentOperationRecord? =
        all(rootRunId).lastOrNull { it.toolCallId == toolCallId }

    override fun insert(record: AgentOperationRecord): Boolean {
        if (records.containsKey(record.operationId)) return false
        records[record.operationId] = record
        return true
    }

    override fun update(
        operationId: String,
        state: String,
        resultRef: String?,
        userDecision: String?,
        updatedAt: Long,
        eventType: String,
        summary: String
    ): Boolean {
        val current = records[operationId] ?: return false
        if (current.state in AgentOperationStates.TERMINAL) return false
        val next = current.copy(
            state = state,
            resultRef = resultRef ?: current.resultRef,
            userDecision = userDecision ?: current.userDecision,
            updatedAt = updatedAt
        )
        records[operationId] = next
        if (state == AgentOperationStates.UNKNOWN || state == AgentOperationStates.NEEDS_REVIEW) {
            onUnknown?.invoke(next)
        }
        return true
    }
}
