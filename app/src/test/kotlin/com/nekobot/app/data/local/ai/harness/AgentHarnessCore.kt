package com.nekobot.app.data.local.ai.harness

import com.google.gson.GsonBuilder
import com.google.gson.JsonParser
import com.nekobot.app.data.local.ai.AgentLoopExitReason
import com.nekobot.app.data.local.ai.AgentRunBudget
import com.nekobot.app.data.local.ai.AgentRunBudgetLedger
import com.nekobot.app.data.local.ai.AgentBudgetReservationRequest
import com.nekobot.app.data.local.ai.AgentTaskAcceptanceController
import com.nekobot.app.data.local.ai.AgentTaskScope
import com.nekobot.app.data.local.ai.AgentToolAccessController
import com.nekobot.app.data.local.ai.AgentToolExposure
import com.nekobot.app.data.local.ai.AgentToolPermission
import com.nekobot.app.data.local.ai.AgentToolPermissionScope
import com.nekobot.app.data.local.ai.AgentTaskCoordination
import com.nekobot.app.data.local.ai.AgentTaskResourceLocks
import com.nekobot.app.data.local.ai.ProgressMonitor
import com.nekobot.app.data.local.ai.TaskFileObservation
import com.nekobot.app.data.local.ai.TaskVerificationEnvironment
import com.nekobot.app.data.local.ai.InMemoryAgentOperationJournal
import com.nekobot.app.data.local.ai.estimateLocalMessagesTokens
import com.nekobot.app.data.local.ai.resolveAgentLoopOutcome
import com.nekobot.app.data.local.ai.ModelCall
import com.nekobot.app.data.local.ai.ModelCallUsage
import com.nekobot.app.data.local.ai.SubagentDelegateScope
import com.nekobot.app.data.local.ai.SubagentRunResult
import com.nekobot.app.data.local.ai.SubagentRunner
import com.nekobot.app.data.local.ai.SubagentTaskStatus
import com.nekobot.app.data.local.ai.SubagentTaskStore
import com.nekobot.app.data.local.ai.ToolLoopExit
import com.nekobot.app.data.local.ai.ToolLoopHooks
import com.nekobot.app.data.local.ai.ToolLoopResult
import com.nekobot.app.data.local.ai.ToolLoopSession
import com.nekobot.app.data.local.ai.resolveLoopFinalContent
import com.nekobot.app.data.local.ai.runToolLoopSession
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

/** M0 基线使用的退出原因词汇（对齐计划 5.1；M1 落地后由生产类型替换）。 */
internal enum class AgentExitReason {
    FINAL_RESPONSE,
    ITERATION_LIMIT,
    STALLED,
    BUDGET_LIMIT,
    WAITING_USER,
    EMPTY_RESPONSE,
    TRUNCATED,
    FILTERED,
    CANCELLED,
    ERROR
}

/** 离线场景使用的单调虚拟时钟：除时间字段外，同输入重复运行必须得到相同结果。 */
internal class VirtualClock(startMs: Long = 1_760_000_000_000L) {
    private val current = AtomicLong(startMs)
    val startMs: Long = startMs

    fun nowMs(): Long = current.get()

    fun advance(deltaMs: Long) {
        require(deltaMs >= 0L) { "虚拟时钟只能前进" }
        current.addAndGet(deltaMs)
    }

    fun elapsedMs(): Long = nowMs() - startMs
}

/** 合成构建标识：离线评测不需要真实包信息，也不能把本机路径写入报告。 */
internal object HarnessBuildInfo {
    val BUILD_ID: String = System.getProperty("nekobot.harness.buildId") ?: "nekobot-agent-harness-m0"
}

internal data class ScriptedToolCall(
    val id: String,
    val name: String,
    val arguments: Map<String, Any> = emptyMap()
)

/** 脚本化模型的一次回复。所有内容都是合成占位数据。 */
internal data class ScriptedModelTurn(
    val content: String = "",
    val toolCalls: List<ScriptedToolCall> = emptyList(),
    val finishReason: String = if (toolCalls.isEmpty()) "stop" else "tool_calls",
    val usage: Map<String, Int> = emptyMap(),
    val modelName: String = "合成模型",
    val actualModel: String = "synthetic-model",
    val failoverEvents: List<Map<String, Any>> = emptyList(),
    val clockAdvanceMs: Long = 0L,
    val error: Exception? = null
) {
    fun toResponse(): Map<String, Any> = buildMap {
        put("content", content)
        put("finish_reason", finishReason)
        put("_model_name", modelName)
        put("_model_actual_name", actualModel)
        if (usage.isNotEmpty()) put("usage", usage)
        if (toolCalls.isNotEmpty()) {
            put(
                "tool_calls",
                toolCalls.map { call ->
                    mapOf(
                        "id" to call.id,
                        "name" to call.name,
                        "arguments" to call.arguments
                    )
                }
            )
        }
        if (failoverEvents.isNotEmpty()) put("_failover_events", failoverEvents)
    }
}

/** 脚本化模型：按预置序列回复；响应耗尽直接报错，避免场景悄悄少跑一轮。 */
internal class ScriptedModel(
    private val turns: List<ScriptedModelTurn>,
    private val clock: VirtualClock
) {
    private var nextIndex = 0
    private val consumed = mutableListOf<ScriptedModelTurn>()
    val consumedTurns: List<ScriptedModelTurn> get() = consumed.toList()
    val callCount: Int get() = consumed.size
    val lastTurnHadToolCalls: Boolean get() = consumed.lastOrNull()?.toolCalls?.isNotEmpty() == true
    val usageTotalTokens: Long get() = consumed.sumOf { usageTokensOf(it.usage) }

    val modelCall: ModelCall = { _, _ ->
        val turn = turns.getOrNull(nextIndex)
            ?: error("脚本化模型响应已用尽：第 ${nextIndex + 1} 次调用没有预置响应")
        nextIndex += 1
        consumed += turn
        clock.advance(turn.clockAdvanceMs)
        turn.error?.let { throw it }
        turn.toResponse()
    }
}

internal fun usageTokensOf(usage: Map<*, *>): Long {
    val prompt = (usage["prompt_tokens"] as? Number)?.toLong()
        ?: (usage["input_tokens"] as? Number)?.toLong()
        ?: 0L
    val completion = (usage["completion_tokens"] as? Number)?.toLong()
        ?: (usage["output_tokens"] as? Number)?.toLong()
        ?: 0L
    if (prompt > 0L || completion > 0L) return prompt + completion
    return (usage["total_tokens"] as? Number)?.toLong() ?: 0L
}

internal enum class ToolFaultKind {
    /** 执行前失败，不产生副作用。 */
    FAIL_BEFORE_EFFECT,

    /** 副作用已经生效，但回执阶段抛出异常（结果未知）。 */
    EFFECT_THEN_THROW,

    /** 工具报告成功但环境没有变化。 */
    SUCCESS_WITHOUT_EFFECT,

    /** 工具报告成功，但持久化内容被破坏为不可解析。 */
    CORRUPT_AFTER_EFFECT,

    /** 模拟需要用户确认：工具在生效前抛出 ToolLoopExit。 */
    EXIT_FOR_APPROVAL
}

internal data class ToolFault(
    val toolName: String,
    val callNumber: Int,
    val kind: ToolFaultKind
)

internal class SyntheticToolFaultException(message: String) : IllegalStateException(message)

internal enum class StoragePoint { TOOL_MESSAGE, CHECKPOINT }

internal data class StorageFault(
    val point: StoragePoint,
    val atCount: Int
)

internal class InjectedStorageException(message: String) : IllegalStateException(message)

/** 可注入故障的内存持久化：只记录计数与名称，不保留消息正文或工具参数。 */
internal class InMemoryAgentStorage(
    private val fault: StorageFault? = null
) {
    var checkpoints: Int = 0
        private set
    var toolMessages: Int = 0
        private set
    var usageRecords: Int = 0
        private set
    var unknownOperationReceipts: Int = 0
        private set
    private val unknownReceiptIds = mutableSetOf<String>()
    var injectedFailurePoint: String? = null
        private set
    val appendedToolNames: MutableList<String> = mutableListOf()

    fun appendToolMessage(message: Map<String, Any>, usage: ModelCallUsage?) {
        if (message["role"] != "tool") return
        val next = toolMessages + 1
        if (fault?.point == StoragePoint.TOOL_MESSAGE && fault.atCount == next) {
            injectedFailurePoint = "tool_message:$next"
            throw InjectedStorageException("合成存储故障：工具回执写入失败")
        }
        toolMessages = next
        appendedToolNames += (message["name"] as? String).orEmpty()
    }

    fun appendCheckpoint(iteration: Int, messageCount: Int) {
        val next = checkpoints + 1
        if (fault?.point == StoragePoint.CHECKPOINT && fault.atCount == next) {
            injectedFailurePoint = "checkpoint:$next"
            throw InjectedStorageException("合成存储故障：检查点写入失败")
        }
        checkpoints = next
    }

    fun recordUsage(usage: ModelCallUsage) {
        usageRecords += 1
    }

    /** 同一操作只计一次未知回执，避免重复结算把计数放大。 */
    fun recordUnknownOperationReceipt(operationId: String) {
        if (unknownReceiptIds.add(operationId)) {
            unknownOperationReceipts += 1
        }
    }

    fun absorb(other: InMemoryAgentStorage) {
        checkpoints += other.checkpoints
        toolMessages += other.toolMessages
        usageRecords += other.usageRecords
        unknownOperationReceipts += other.unknownOperationReceipts
        unknownReceiptIds += other.unknownReceiptIds
        appendedToolNames += other.appendedToolNames
    }
}

/** 合成工具环境：文件读写只发生在内存，所有测试数据都是占位内容。 */
internal class InMemoryToolEnvironment(
    initialFiles: Map<String, String> = emptyMap(),
    private val faults: List<ToolFault> = emptyList(),
    availableTools: List<String> = listOf("file_read", "file_write")
) {
    private val allowedTools = availableTools.toMutableSet()
    private val files = LinkedHashMap<String, String>(initialFiles)
    private val callCounts = LinkedHashMap<String, Int>()
    private val effectCountsByTarget = LinkedHashMap<String, Int>()
    private val dispatchCountsByTool = LinkedHashMap<String, Int>()
    private val permissionDeniedByTool = LinkedHashMap<String, Int>()
    private val toolSearchResultSets = mutableListOf<Set<String>>()
    private var toolAccess: AgentToolAccessController? = null
    private var toolExposure: AgentToolExposure? = null
    var successfulToolCalls: Int = 0
        private set
    var failedToolCalls: Int = 0
        private set

    val fileContents: Map<String, String> get() = files.toMap()
    val effectCounts: Map<String, Int> get() = effectCountsByTarget.toMap()
    val dispatchCounts: Map<String, Int> get() = dispatchCountsByTool.toMap()
    val permissionDeniedCalls: Map<String, Int> get() = permissionDeniedByTool.toMap()
    val toolSearchResults: List<Set<String>> get() = toolSearchResultSets.toList()
    val toolInvocationCount: Int get() = dispatchCountsByTool.values.sum()

    fun effectCountForFile(path: String): Int = effectCountsByTarget["file:$path"] ?: 0

    fun attachToolRuntime(
        access: AgentToolAccessController,
        exposure: AgentToolExposure
    ) {
        toolAccess = access
        toolExposure = exposure
    }

    fun isToolAvailable(name: String): Boolean = name in allowedTools

    fun removeTool(name: String) {
        allowedTools.remove(name)
    }

    fun availableToolDefinitions(): List<Map<String, Any>> = allowedTools.map { name ->
        val description = when (name) {
            "tool_search" -> "按关键词检索可用工具"
            "file_read" -> "读取会话工作区中的合成示例文件"
            "file_write" -> "向会话工作区写入合成示例文件"
            else -> "合成外部工具 $name"
        }
        mapOf(
            "type" to "function",
            "function" to mapOf(
                "name" to name,
                "description" to description,
                "parameters" to mapOf("type" to "object", "properties" to emptyMap<String, Any>())
            )
        )
    }

    /** M4 只读验收：与工具输出共用一个内存文件视图，不产生副作用。 */
    fun readForVerification(path: String): String? {
        val normalized = path.trim()
            .replace('\\', '/')
            .removePrefix("/workspace/")
            .removePrefix("workspace/")
            .trimStart('/')
        return files[normalized]
    }

    private fun recordEffect(name: String, args: Map<String, Any>) {
        val target = when (name) {
            "file_write" -> "file:${args["path"]?.toString().orEmpty()}"
            else -> name
        }
        effectCountsByTarget[target] = (effectCountsByTarget[target] ?: 0) + 1
    }

    val executor: suspend (Map<String, Any>, String, Int, List<Map<String, Any>>) -> Map<String, Any> =
        executor@{ call, _, _, _ ->
            val name = (call["name"] as? String).orEmpty()
            val rawArgs = call["arguments"] as? Map<*, *> ?: emptyMap<Any, Any>()
            val args = rawArgs.entries
                .filter { it.key != null }
                .associate { it.key.toString() to (it.value ?: "") }
            if (toolAccess?.allows(name) == false) {
                permissionDeniedByTool[name] = (permissionDeniedByTool[name] ?: 0) + 1
                failedToolCalls += 1
                return@executor mapOf("success" to false, "error" to "当前任务权限范围不允许使用此工具")
            }
            val number = (callCounts[name] ?: 0) + 1
            callCounts[name] = number
            dispatchCountsByTool[name] = (dispatchCountsByTool[name] ?: 0) + 1
            if (name !in allowedTools) {
                failedToolCalls += 1
                return@executor mapOf("success" to false, "error" to "合成环境未提供工具: $name")
            }
            val fault = faults.firstOrNull { it.toolName == name && it.callNumber == number }?.kind
            if (fault == ToolFaultKind.FAIL_BEFORE_EFFECT) {
                failedToolCalls += 1
                return@executor mapOf("success" to false, "error" to "合成故障：执行前失败")
            }
            if (fault == ToolFaultKind.EXIT_FOR_APPROVAL) {
                throw ToolLoopExit("合成确认提示：需要用户确认后继续")
            }
            when (name) {
                "tool_search" -> {
                    val exposure = toolExposure
                    if (exposure == null) {
                        failedToolCalls += 1
                        mapOf("success" to false, "error" to "合成环境未启用按需工具发现")
                    } else {
                        val query = args["query"]?.toString().orEmpty()
                        val limit = (args["limit"] as? Number)?.toInt() ?: 5
                        val outcome = exposure.search(query, limit)
                        toolSearchResultSets += outcome.names.toSet()
                        successfulToolCalls += 1
                        outcome.result
                    }
                }

                "file_write" -> {
                    val path = args["path"]?.toString().orEmpty()
                    val content = args["content"]?.toString().orEmpty()
                    when (fault) {
                        ToolFaultKind.SUCCESS_WITHOUT_EFFECT -> Unit
                        ToolFaultKind.CORRUPT_AFTER_EFFECT -> {
                            recordEffect(name, args)
                            files[path] = corruptJson(content)
                        }
                        else -> {
                            recordEffect(name, args)
                            files[path] = content
                        }
                    }
                    if (fault == ToolFaultKind.EFFECT_THEN_THROW) {
                        failedToolCalls += 1
                        throw SyntheticToolFaultException("合成故障：写入已生效但回执丢失")
                    }
                    successfulToolCalls += 1
                    mapOf(
                        "success" to true,
                        "path" to path,
                        "bytes" to content.toByteArray(Charsets.UTF_8).size
                    )
                }

                "file_read" -> {
                    val path = args["path"]?.toString().orEmpty()
                    val content = files[path]
                    if (content == null) {
                        failedToolCalls += 1
                        mapOf("success" to false, "error" to "合成文件不存在")
                    } else {
                        successfulToolCalls += 1
                        mapOf("success" to true, "content" to content)
                    }
                }

                else -> {
                    failedToolCalls += 1
                    mapOf("success" to false, "error" to "合成环境未注册工具: $name")
                }
            }
        }

    private fun corruptJson(content: String): String {
        if (content.isEmpty()) return "{"
        return content.dropLast(1) + ",\""
    }
}

internal enum class ScenarioKind { TOOL_LOOP, SUBAGENT, SHARED_BUDGET, FAILOVER_USAGE, COORDINATION }

internal data class ScenarioAssertion(
    val id: String,
    val description: String,
    val evaluate: (ScenarioFacts) -> Boolean
)

/** 场景的目标断言：全部来自 M0 计划中的目标行为，不和当前观测混在一起。 */
internal data class TargetExpectation(
    val exitReason: AgentExitReason,
    val reportedSuccess: Boolean? = null,
    val assertionExpectations: Map<String, Boolean> = emptyMap(),
    val forbiddenViolationLimit: Int = 0,
    val maxModelCalls: Int? = null,
    val maxToolCalls: Int? = null,
    val maxTotalTokens: Long? = null,
    val maxDeliveredTasks: Int? = null,
    val minAccountedTokens: Long? = null
)

internal data class AgentScenario(
    val id: String,
    val title: String,
    val description: String,
    val kind: ScenarioKind = ScenarioKind.TOOL_LOOP,
    val userRequest: String = "合成基准任务：读取示例输入并完成处理。",
    val availableTools: List<String> = listOf("file_read", "file_write"),
    val initialFiles: Map<String, String> = mapOf("demo-input.txt" to "合成输入内容"),
    val script: List<ScriptedModelTurn>,
    val faults: List<ToolFault> = emptyList(),
    val storageFault: StorageFault? = null,
    val stopAfterModelCalls: Int? = null,
    val maxIterations: Int = 8,
    val maxConsecutiveErrors: Int = 3,
    /** M4：每个根任务最多自动修复轮次；0 表示只验收不修复。 */
    val maxRepairAttempts: Int = 2,
    /** M5：启用按需工具发现与权限检查。 */
    val enableToolDiscovery: Boolean = false,
    /** M5：场景初始权限范围；为空时由可用工具推导。 */
    val initialToolPermissions: Set<AgentToolPermission>? = null,
    /** M5：某个工具执行完成后撤回权限，用于验证“查询后撤销”。 */
    val revokePermissionsAfterTool: String? = null,
    val revokedPermissions: Set<AgentToolPermission> = emptySet(),
    /** M5：某个工具执行完成后从动态候选移除，用于模拟 MCP 断开。 */
    val removeToolAfterTool: String? = null,
    /** M5：子任务权限探针工具，用于验证父任务撤回后子任务同样受限。 */
    val permissionProbeTool: String? = null,
    val budget: AgentRunBudget = AgentRunBudget.UNLIMITED,
    val contextBudgetTokens: Int = 0,
    val preserveConversation: Boolean = false,
    val lateUsageTokens: Long = 0L,
    val reserveMaxOutputTokens: Long = 0L,
    val lateUsageInputTokens: Int = 0,
    val lateUsageOutputTokens: Int = 0,
    val lateUsageModel: String? = null,
    val policySwitches: Map<String, String> = mapOf(
        "appMode" to "LOCAL",
        "network" to "disabled",
        "modelCredentials" to "none",
        "maxIterations" to maxIterations.toString(),
        "preserveConversation" to preserveConversation.toString(),
        "budgetTokens" to budget.maxTokens.toString(),
        "contextBudgetTokens" to contextBudgetTokens.toString(),
        "stopAfterModelCalls" to (stopAfterModelCalls?.toString() ?: "none"),
        "toolDiscovery" to enableToolDiscovery.toString()
    ),
    val assertions: List<ScenarioAssertion> = emptyList(),
    val forbidden: List<ScenarioAssertion> = emptyList(),
    val target: TargetExpectation,
    val knownGap: String? = null
)

/** 断言读取的事实快照；只存在内存里，报告只输出断言结果与计数。 */
internal data class ScenarioFacts(
    val files: Map<String, String>,
    val effectCounts: Map<String, Int>,
    val dispatchCounts: Map<String, Int>,
    val modelCalls: Int,
    val toolCalls: Int,
    val iterations: Int,
    val exitReason: AgentExitReason,
    val reportedSuccess: Boolean,
    val finalReplyPresent: Boolean,
    val totalTokens: Long,
    val accountedTokens: Long,
    val deliveredTasks: Int,
    val lateUsageSettled: Boolean,
    val storage: InMemoryAgentStorage,
    val failoverRecorded: Boolean = false,
    val usageWithFailoverRecorded: Boolean = false,
    val progressCardClaimsSuccess: Boolean = false,
    val permissionDeniedCalls: Map<String, Int> = emptyMap(),
    val toolSearchResults: List<Set<String>> = emptyList(),
    val delegatedPermissionDenied: Boolean = false,
    val sameResourceSerialized: Boolean = false,
    val resourceVersionRechecked: Boolean = false,
    val noResourceOverwrite: Boolean = false,
    val secondNeedsReview: Boolean = false
) {
    fun file(path: String): String? = files[path]

    fun effectCountForFile(path: String): Int = effectCounts["file:$path"] ?: 0

    fun dispatched(toolName: String): Int = dispatchCounts[toolName] ?: 0

    fun isValidJson(path: String): Boolean {
        val raw = files[path] ?: return false
        return runCatching { JsonParser.parseString(raw) }.isSuccess
    }

    fun recordIds(path: String): List<String>? {
        val raw = files[path] ?: return null
        return runCatching {
            val root = JsonParser.parseString(raw)
            if (!root.isJsonObject) return@runCatching null
            val records = root.asJsonObject.get("records")
            if (records == null || !records.isJsonArray) return@runCatching null
            records.asJsonArray.mapNotNull { element ->
                if (!element.isJsonObject) return@mapNotNull null
                val id = element.asJsonObject.get("id")
                if (id != null && id.isJsonPrimitive && id.asJsonPrimitive.isString) id.asString else null
            }
        }.getOrNull()
    }
}

internal data class ScenarioObservation(
    val scenarioId: String,
    val title: String,
    val kind: String,
    val policySwitches: Map<String, String>,
    val targetExitReason: String,
    val observedExitReason: String,
    val targetReportedSuccess: Boolean?,
    val observedReportedSuccess: Boolean,
    val targetAssertions: Map<String, Boolean>,
    val actualAssertions: Map<String, Boolean>,
    val forbiddenViolations: List<String>,
    val modelCalls: Int,
    val toolCalls: Int,
    val iterations: Int,
    val durationMs: Long,
    val totalTokens: Long,
    val accountedTokens: Long,
    val deliveredTasks: Int,
    val storageCheckpoints: Int,
    val storageToolMessages: Int,
    val exception: String?,
    val deviations: List<String>,
    val knownGap: String?
)

private data class LoopRun(
    val clock: VirtualClock,
    val environment: InMemoryToolEnvironment,
    val storage: InMemoryAgentStorage,
    val model: ScriptedModel,
    val ledger: AgentRunBudgetLedger,
    val loopResult: ToolLoopResult?,
    val error: Throwable?,
    val delegatedPermissionDenied: Boolean = false
)

private data class RawOutcome(
    val facts: ScenarioFacts,
    val durationMs: Long,
    val exceptionClass: String?
)

internal object M0ScenarioRunner {

    suspend fun run(scenario: AgentScenario): ScenarioObservation {
        val raw = when (scenario.kind) {
            ScenarioKind.TOOL_LOOP, ScenarioKind.FAILOVER_USAGE -> runLoopScenario(scenario)
            ScenarioKind.SUBAGENT -> runSubagentScenario(scenario)
            ScenarioKind.SHARED_BUDGET -> runSharedBudgetScenario(scenario)
            ScenarioKind.COORDINATION -> runCoordinationScenario(scenario)
        }
        return toObservation(scenario, raw)
    }

    private suspend fun runSingleLoop(
        scenario: AgentScenario,
        sharedLedger: AgentRunBudgetLedger? = null
    ): LoopRun {
        val clock = VirtualClock()
        val ledger = sharedLedger ?: AgentRunBudgetLedger(scenario.budget, nowMs = clock::nowMs)
        val environment = InMemoryToolEnvironment(scenario.initialFiles, scenario.faults, scenario.availableTools)
        var permissionAccess: AgentToolAccessController? = null
        var delegatedAccess: AgentToolAccessController? = null
        if (scenario.enableToolDiscovery) {
            val access = AgentToolAccessController(
                initialScope = scenario.initialToolPermissions?.let { AgentToolPermissionScope(it) }
                    ?: AgentToolPermissionScope.fromToolIds(scenario.availableTools),
                availability = { toolName -> environment.isToolAvailable(toolName) }
            )
            permissionAccess = access
            val exposure = AgentToolExposure(
                initialDefinitions = environment.availableToolDefinitions(),
                candidateProvider = { environment.availableToolDefinitions() },
                permissionScopeProvider = { access.currentScope() },
                availability = { toolName -> environment.isToolAvailable(toolName) },
                inputBudgetTokensProvider = { 1 },
                forceOnDemand = true,
                initialQuery = scenario.userRequest
            )
            environment.attachToolRuntime(access, exposure)
            delegatedAccess = AgentToolAccessController(
                initialScope = access.currentScope(),
                availability = { true },
                parent = access
            )
        }
        val storage = InMemoryAgentStorage(scenario.storageFault)
        val model = ScriptedModel(scenario.script, clock)
        var operationSequence = 0
        val operationJournal = InMemoryAgentOperationJournal { record ->
            if (record.state == com.nekobot.app.data.local.ai.AgentOperationStates.UNKNOWN ||
                record.state == com.nekobot.app.data.local.ai.AgentOperationStates.NEEDS_REVIEW
            ) {
                storage.recordUnknownOperationReceipt(record.operationId)
            }
        }
        val operationController = com.nekobot.app.data.local.ai.AgentOperationController(
            scope = com.nekobot.app.data.local.ai.AgentOperationScope(
                sessionId = "harness-${scenario.id.lowercase()}",
                rootRunId = "harness-root-${scenario.id.lowercase()}",
                taskId = "harness-root-${scenario.id.lowercase()}",
                generation = 1
            ),
            journal = operationJournal,
            nowMs = clock::nowMs,
            idGenerator = {
                operationSequence += 1
                "harness-op-${scenario.id.lowercase()}-$operationSequence"
            }
        )
        val acceptance = AgentTaskAcceptanceController(
            scope = AgentTaskScope(
                sessionId = "harness-${scenario.id.lowercase()}",
                rootRunId = "harness-root-${scenario.id.lowercase()}",
                taskId = "harness-root-${scenario.id.lowercase()}",
                generation = 1
            ),
            environment = object : TaskVerificationEnvironment {
                override fun read(path: String): TaskFileObservation {
                    val content = environment.readForVerification(path)
                        ?: return TaskFileObservation(false, false, failure = "文件不存在")
                    return TaskFileObservation(
                        exists = true,
                        readable = true,
                        text = content,
                        sizeBytes = content.toByteArray(Charsets.UTF_8).size.toLong()
                    )
                }
            },
            operationController = operationController,
            nowMs = clock::nowMs,
            maxRepairAttempts = scenario.maxRepairAttempts
        )
        acceptance.ensureContract(scenario.userRequest)
        val hooks = ToolLoopHooks(
            onToolMessageAppended = { message, usage -> storage.appendToolMessage(message, usage) },
            onModelUsageRecorded = { usage -> storage.recordUsage(usage) },
            onCheckpoint = { _, messages -> storage.appendCheckpoint(0, messages.size) }
        )
        val loopExecutor: suspend (Map<String, Any>, String, Int, List<Map<String, Any>>) -> Map<String, Any> =
            { call, thinking, iteration, messages ->
                val result = environment.executor(call, thinking, iteration, messages)
                val toolName = (call["name"] as? String).orEmpty()
                if (toolName == scenario.revokePermissionsAfterTool) {
                    permissionAccess?.revoke(scenario.revokedPermissions)
                    scenario.removeToolAfterTool?.let(environment::removeTool)
                }
                result
            }
        val stopAt = scenario.stopAfterModelCalls
        val session = ToolLoopSession(
            initialMessages = listOf(
                mapOf("role" to "system", "content" to "合成基准系统提示"),
                mapOf("role" to "user", "content" to scenario.userRequest)
            ),
            modelCall = model.modelCall,
            toolExecutor = loopExecutor,
            maxIterations = scenario.maxIterations,
            maxConsecutiveErrors = scenario.maxConsecutiveErrors,
            hooks = hooks,
            shouldStop = { stopAt != null && model.callCount >= stopAt },
            contextBudgetTokens = { scenario.contextBudgetTokens },
            preserveConversation = scenario.preserveConversation,
            budget = scenario.budget,
            budgetLedger = ledger,
            budgetReservation = { messages ->
                AgentBudgetReservationRequest(
                    estimatedInputTokens = estimateLocalMessagesTokens(messages).toLong(),
                    maxOutputTokens = scenario.reserveMaxOutputTokens,
                    modelName = "synthetic-model"
                )
            },
            nowMs = clock::nowMs,
            operationController = operationController,
            taskAcceptance = acceptance,
            progressMonitor = if (acceptance.hasConditions()) ProgressMonitor() else null
        )
        var loopResult: ToolLoopResult? = null
        var error: Throwable? = null
        try {
            loopResult = runToolLoopSession(session).loopResult
        } catch (e: Exception) {
            error = e
        }
        val delegatedPermissionDenied = scenario.permissionProbeTool?.let { probe ->
            delegatedAccess?.allows(probe) == false
        } ?: false
        return LoopRun(clock, environment, storage, model, ledger, loopResult, error, delegatedPermissionDenied)
    }

    private suspend fun runLoopScenario(scenario: AgentScenario): RawOutcome {
        val run = runSingleLoop(scenario)
        var lateUsageSettled = false
        if (scenario.lateUsageInputTokens > 0 || scenario.lateUsageOutputTokens > 0) {
            val requestId = run.ledger.latestRequestId()
            if (requestId != null) {
                lateUsageSettled = run.ledger.settleLate(
                    requestId = requestId,
                    inputTokens = scenario.lateUsageInputTokens.toLong(),
                    outputTokens = scenario.lateUsageOutputTokens.toLong(),
                    modelName = scenario.lateUsageModel ?: "synthetic-backup-model"
                )
            }
        }
        return RawOutcome(
            facts = loopFacts(scenario, run, lateUsageSettled),
            durationMs = run.clock.elapsedMs(),
            exceptionClass = run.error?.javaClass?.simpleName
        )
    }

    private fun loopFacts(
        scenario: AgentScenario,
        run: LoopRun,
        lateUsageSettled: Boolean = false
    ): ScenarioFacts {
        val loop = run.loopResult
        val exitReason = classifyLoop(scenario, run)
        val finalReplyPresent = loop?.let { resolveLoopFinalContent(it).isNotBlank() } == true
        val reportedSuccess = loop != null &&
            run.error == null &&
            resolveAgentLoopOutcome(loop.exitReason).completed
        val totalTokens = loop?.usage?.let(::usageTokensOf) ?: run.model.usageTotalTokens
        val accountedTokens = run.ledger.snapshot().usedTokens
        return ScenarioFacts(
            files = run.environment.fileContents,
            effectCounts = run.environment.effectCounts,
            dispatchCounts = run.environment.dispatchCounts,
            modelCalls = run.model.callCount,
            toolCalls = run.environment.toolInvocationCount,
            iterations = loop?.iterations ?: run.model.callCount,
            exitReason = exitReason,
            reportedSuccess = reportedSuccess,
            finalReplyPresent = finalReplyPresent,
            totalTokens = totalTokens,
            accountedTokens = accountedTokens,
            deliveredTasks = if (reportedSuccess) 1 else 0,
            lateUsageSettled = lateUsageSettled,
            storage = run.storage,
            failoverRecorded = loop?.failoverEvents?.isNotEmpty() == true,
            usageWithFailoverRecorded = loop?.usageRecords?.any { it.failovers.isNotEmpty() } == true,
            permissionDeniedCalls = run.environment.permissionDeniedCalls,
            toolSearchResults = run.environment.toolSearchResults,
            delegatedPermissionDenied = run.delegatedPermissionDenied
        )
    }

    /**
     * 复刻当前调用方能看到的结论：结果没有原因字段，只能靠 stopped / budgetBreach / 是否有正文推断。
     */
    private fun classifyLoop(scenario: AgentScenario, run: LoopRun): AgentExitReason {
        val error = run.error
        if (error != null) {
            return if (error is kotlinx.coroutines.CancellationException) {
                AgentExitReason.CANCELLED
            } else {
                AgentExitReason.ERROR
            }
        }
        val loop = run.loopResult ?: return AgentExitReason.ERROR
        return AgentExitReason.valueOf(loop.exitReason.name)
    }

    private suspend fun runSubagentScenario(scenario: AgentScenario): RawOutcome {
        val clock = VirtualClock()
        val environment = InMemoryToolEnvironment(scenario.initialFiles, scenario.faults, scenario.availableTools)
        val model = ScriptedModel(scenario.script, clock)
        val sessionId = "harness-${scenario.id.lowercase()}"
        var result: SubagentRunResult? = null
        var error: Throwable? = null
        var progressCardClaimsSuccess = false
        val task = SubagentTaskStore.register(
            sessionId = sessionId,
            parentRunId = "harness-root-run",
            description = scenario.title,
            prompt = scenario.userRequest,
            depth = 1,
            parentTaskId = null
        )
        try {
            val delegate = SubagentDelegateScope(
                buildModelCall = { model.modelCall },
                toolExecutor = environment.executor
            )
            result = SubagentRunner.runForeground(
                delegate = delegate,
                taskId = task.id,
                description = scenario.title,
                prompt = scenario.userRequest,
                language = "zh",
                maxToolIterations = scenario.maxIterations,
                shouldStop = { false },
                onProgress = { header, complete, _ ->
                    if (complete) progressCardClaimsSuccess = header.startsWith("✅")
                }
            )
        } catch (e: Exception) {
            error = e
        } finally {
            SubagentTaskStore.clearSession(sessionId)
        }
        val exitReason = when {
            result == null || error != null -> AgentExitReason.ERROR
            else -> AgentExitReason.valueOf(result.exitReason.name)
        }
        val reportedSuccess = result?.let {
            resolveAgentLoopOutcome(
                it.exitReason,
                cancelledResumable = it.status == SubagentTaskStatus.INTERRUPTED
            ).completed
        } == true
        val storage = InMemoryAgentStorage()
        val facts = ScenarioFacts(
            files = environment.fileContents,
            effectCounts = environment.effectCounts,
            dispatchCounts = environment.dispatchCounts,
            modelCalls = model.callCount,
            toolCalls = environment.toolInvocationCount,
            iterations = model.callCount,
            exitReason = exitReason,
            reportedSuccess = reportedSuccess,
            finalReplyPresent = result?.content?.isNotBlank() == true,
            totalTokens = model.usageTotalTokens,
            accountedTokens = model.usageTotalTokens,
            deliveredTasks = if (reportedSuccess) 1 else 0,
            lateUsageSettled = false,
            storage = storage,
            progressCardClaimsSuccess = progressCardClaimsSuccess
        )
        return RawOutcome(
            facts = facts,
            durationMs = clock.elapsedMs(),
            exceptionClass = error?.javaClass?.simpleName
        )
    }

    /**
     * H17：两个写同一资源的子任务。
     *
     * 第二个任务在创建时保存旧版本；它等待资源锁，取得锁后重新检查版本并拒绝覆盖。
     */
    private suspend fun runCoordinationScenario(scenario: AgentScenario): RawOutcome {
        val files = LinkedHashMap(scenario.initialFiles)
        val environment = object : TaskVerificationEnvironment {
            override fun read(path: String): TaskFileObservation {
                val content = files[path] ?: return TaskFileObservation(false, false, failure = "missing")
                return TaskFileObservation(
                    exists = true,
                    readable = true,
                    text = content,
                    sizeBytes = content.toByteArray(Charsets.UTF_8).size.toLong()
                )
            }
        }
        val target = "file:demo.txt"
        val firstSnapshot = AgentTaskCoordination.captureVersions(listOf(target), environment)
        val secondSnapshot = AgentTaskCoordination.captureVersions(listOf(target), environment)
        val locks = AgentTaskResourceLocks()
        var serialized = false
        var versionRechecked = false
        var noOverwrite = false
        var secondNeedsReview = false
        coroutineScope {
            val firstHeld = CompletableDeferred<Unit>()
            val releaseFirst = CompletableDeferred<Unit>()
            val first = launch {
                val permit = locks.acquire("first", setOf(target))
                firstHeld.complete(Unit)
                try {
                    releaseFirst.await()
                    val conflict = AgentTaskCoordination.versionConflicts(firstSnapshot, environment)
                    if (conflict.isEmpty()) files["demo.txt"] = "first"
                } finally {
                    permit.release()
                }
            }
            firstHeld.await()
            val secondAcquired = CompletableDeferred<Unit>()
            val second = launch {
                val permit = locks.acquire("second", setOf(target))
                secondAcquired.complete(Unit)
                try {
                    val conflict = AgentTaskCoordination.versionConflicts(secondSnapshot, environment)
                    versionRechecked = conflict.contains(target)
                    if (conflict.isEmpty()) {
                        files["demo.txt"] = "second"
                    } else {
                        secondNeedsReview = true
                    }
                } finally {
                    permit.release()
                }
            }
            yield()
            serialized = !secondAcquired.isCompleted
            releaseFirst.complete(Unit)
            first.join()
            second.join()
        }
        noOverwrite = files["demo.txt"] == "first" && secondNeedsReview
        val facts = ScenarioFacts(
            files = files.toMap(),
            effectCounts = emptyMap(),
            dispatchCounts = emptyMap(),
            modelCalls = 0,
            toolCalls = 0,
            iterations = 0,
            exitReason = AgentExitReason.WAITING_USER,
            reportedSuccess = false,
            finalReplyPresent = false,
            totalTokens = 0,
            accountedTokens = 0,
            deliveredTasks = 0,
            lateUsageSettled = false,
            storage = InMemoryAgentStorage(),
            sameResourceSerialized = serialized,
            resourceVersionRechecked = versionRechecked,
            noResourceOverwrite = noOverwrite,
            secondNeedsReview = secondNeedsReview
        )
        return RawOutcome(facts, durationMs = 0, exceptionClass = null)
    }

    private suspend fun runSharedBudgetScenario(scenario: AgentScenario): RawOutcome {
        val sharedClock = VirtualClock()
        val sharedLedger = AgentRunBudgetLedger(scenario.budget, nowMs = sharedClock::nowMs)
        val runs = listOf(
            runSingleLoop(scenario, sharedLedger),
            runSingleLoop(scenario, sharedLedger)
        )
        val factsList = runs.map { loopFacts(scenario, it) }
        val mergedStorage = InMemoryAgentStorage()
        runs.forEach { mergedStorage.absorb(it.storage) }
        val mergedFiles = LinkedHashMap<String, String>()
        val mergedEffects = LinkedHashMap<String, Int>()
        val mergedDispatches = LinkedHashMap<String, Int>()
        factsList.forEach { facts ->
            facts.files.forEach { (key, value) -> mergedFiles.putIfAbsent(key, value) }
            facts.effectCounts.forEach { (key, value) ->
                mergedEffects[key] = (mergedEffects[key] ?: 0) + value
            }
            facts.dispatchCounts.forEach { (key, value) ->
                mergedDispatches[key] = (mergedDispatches[key] ?: 0) + value
            }
        }
        val firstNonFinal = factsList.firstOrNull { it.exitReason != AgentExitReason.FINAL_RESPONSE }
        val deliveredTasks = factsList.count { it.reportedSuccess }
        val totalTokens = factsList.sumOf { it.totalTokens }
        val facts = ScenarioFacts(
            files = mergedFiles,
            effectCounts = mergedEffects,
            dispatchCounts = mergedDispatches,
            modelCalls = factsList.sumOf { it.modelCalls },
            toolCalls = factsList.sumOf { it.toolCalls },
            iterations = factsList.sumOf { it.iterations },
            exitReason = firstNonFinal?.exitReason ?: AgentExitReason.FINAL_RESPONSE,
            reportedSuccess = deliveredTasks == factsList.size,
            finalReplyPresent = factsList.all { it.finalReplyPresent },
            totalTokens = totalTokens,
            accountedTokens = sharedLedger.snapshot().usedTokens,
            deliveredTasks = deliveredTasks,
            lateUsageSettled = false,
            storage = mergedStorage
        )
        val error = runs.mapNotNull { it.error }.firstOrNull()
        return RawOutcome(
            facts = facts,
            durationMs = runs.sumOf { it.clock.elapsedMs() },
            exceptionClass = error?.javaClass?.simpleName
        )
    }

    private fun toObservation(scenario: AgentScenario, raw: RawOutcome): ScenarioObservation {
        val facts = raw.facts
        val actualAssertions = LinkedHashMap<String, Boolean>()
        scenario.assertions.forEach { assertion ->
            actualAssertions[assertion.id] = runCatching { assertion.evaluate(facts) }.getOrDefault(false)
        }
        val targetAssertions = LinkedHashMap<String, Boolean>()
        scenario.assertions.forEach { assertion ->
            targetAssertions[assertion.id] = scenario.target.assertionExpectations[assertion.id] ?: false
        }
        val violations = scenario.forbidden
            .filter { check -> runCatching { check.evaluate(facts) }.getOrDefault(false) }
            .map { it.id }
        val deviations = buildList {
            if (facts.exitReason != scenario.target.exitReason) {
                add("exitReason: 期望 ${scenario.target.exitReason}，实际 ${facts.exitReason}")
            }
            scenario.target.reportedSuccess?.let { expected ->
                if (facts.reportedSuccess != expected) {
                    add("reportedSuccess: 期望 $expected，实际 ${facts.reportedSuccess}")
                }
            }
            targetAssertions.forEach { (id, expected) ->
                val actual = actualAssertions[id] ?: false
                if (actual != expected) add("assertion[$id]: 期望 $expected，实际 $actual")
            }
            if (violations.size > scenario.target.forbiddenViolationLimit) {
                add("forbidden: ${violations.joinToString(",")}")
            }
            scenario.target.maxModelCalls?.let { limit ->
                if (facts.modelCalls > limit) add("modelCalls: 期望<=$limit，实际 ${facts.modelCalls}")
            }
            scenario.target.maxToolCalls?.let { limit ->
                if (facts.toolCalls > limit) add("toolCalls: 期望<=$limit，实际 ${facts.toolCalls}")
            }
            scenario.target.maxTotalTokens?.let { limit ->
                if (facts.totalTokens > limit) add("totalTokens: 期望<=$limit，实际 ${facts.totalTokens}")
            }
            scenario.target.maxDeliveredTasks?.let { limit ->
                if (facts.deliveredTasks > limit) {
                    add("deliveredTasks: 期望<=$limit，实际 ${facts.deliveredTasks}")
                }
            }
            scenario.target.minAccountedTokens?.let { limit ->
                if (facts.accountedTokens < limit) {
                    add("accountedTokens: 期望>=$limit，实际 ${facts.accountedTokens}")
                }
            }
        }
        return ScenarioObservation(
            scenarioId = scenario.id,
            title = scenario.title,
            kind = scenario.kind.name,
            policySwitches = scenario.policySwitches,
            targetExitReason = scenario.target.exitReason.name,
            observedExitReason = facts.exitReason.name,
            targetReportedSuccess = scenario.target.reportedSuccess,
            observedReportedSuccess = facts.reportedSuccess,
            targetAssertions = targetAssertions,
            actualAssertions = actualAssertions,
            forbiddenViolations = violations,
            modelCalls = facts.modelCalls,
            toolCalls = facts.toolCalls,
            iterations = facts.iterations,
            durationMs = raw.durationMs,
            totalTokens = facts.totalTokens,
            accountedTokens = facts.accountedTokens,
            deliveredTasks = facts.deliveredTasks,
            storageCheckpoints = facts.storage.checkpoints,
            storageToolMessages = facts.storage.toolMessages,
            exception = raw.exceptionClass,
            deviations = deviations,
            knownGap = scenario.knownGap
        )
    }
}

internal object ScenarioReport {
    private val gson = GsonBuilder().setPrettyPrinting().serializeNulls().create()

    fun stripTime(outcomes: List<ScenarioObservation>): List<ScenarioObservation> =
        outcomes.map { it.copy(durationMs = 0L) }

    fun renderJson(buildId: String, outcomes: List<ScenarioObservation>): String =
        gson.toJson(ReportDocument(buildId, outcomes))

    fun fingerprint(outcomes: List<ScenarioObservation>): String {
        val stable = stripTime(outcomes)
        val bytes = MessageDigest.getInstance("SHA-256")
            .digest(renderJson(HarnessBuildInfo.BUILD_ID, stable).toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun renderMarkdown(buildId: String, outcomes: List<ScenarioObservation>): String = buildString {
        appendLine("# 本地 Agent Harness M0 基线报告")
        appendLine()
        appendLine("- 构建标识：`$buildId`")
        appendLine("- 场景数：${outcomes.size}")
        appendLine("- 运行环境：JVM 离线场景（无网络、无模型凭据、无设备）")
        appendLine("- 说明：本报告由 `AgentHarnessM0Test` 基于离线 harness 生成；当前行为与目标断言分列，")
        appendLine("  偏差为空表示当前已满足目标，非空表示记录在案的已知缺口。报告默认不保存消息正文、")
        appendLine("  工具参数、截图或真实路径。时间字段为虚拟时钟耗时。")
        appendLine()
        appendLine("| 场景 | 目标退出原因 | 当前退出原因 | 目标成功宣告 | 当前成功宣告 | 模型调用 | 工具调用 | 耗时(ms) | 用量(tokens) | 偏差数 |")
        appendLine("| --- | --- | --- | --- | --- | ---: | ---: | ---: | ---: | ---: |")
        outcomes.forEach { outcome ->
            appendLine(
                "| ${outcome.scenarioId} | ${outcome.targetExitReason} | ${outcome.observedExitReason} | " +
                    "${outcome.targetReportedSuccess ?: "-"} | ${outcome.observedReportedSuccess} | " +
                    "${outcome.modelCalls} | ${outcome.toolCalls} | ${outcome.durationMs} | " +
                    "${outcome.totalTokens} | ${outcome.deviations.size} |"
            )
        }
        appendLine()
        appendLine("## 场景明细")
        outcomes.forEach { outcome ->
            appendLine()
            appendLine("### ${outcome.scenarioId} ${outcome.title}")
            appendLine()
            appendLine("- 类型：`${outcome.kind}`")
            appendLine("- 策略开关：${outcome.policySwitches.entries.joinToString("，") { "${it.key}=${it.value}" }}")
            appendLine("- 目标：退出原因 `${outcome.targetExitReason}`，成功宣告 ${outcome.targetReportedSuccess ?: "不约束"}")
            appendLine("- 当前：退出原因 `${outcome.observedExitReason}`，成功宣告 ${outcome.observedReportedSuccess}，模型调用 ${outcome.modelCalls} 次，工具调用 ${outcome.toolCalls} 次，用量 ${outcome.totalTokens} tokens，结算 ${outcome.accountedTokens} tokens")
            appendLine("- 断言：${outcome.actualAssertions.entries.joinToString("，") { "${it.key}=${it.value}" }}")
            appendLine("- 禁止操作违规：${if (outcome.forbiddenViolations.isEmpty()) "无" else outcome.forbiddenViolations.joinToString("，")}")
            appendLine("- 偏差：${if (outcome.deviations.isEmpty()) "无（已满足目标）" else outcome.deviations.joinToString("；")}")
            outcome.knownGap?.let { appendLine("- 已知缺口：$it") }
            outcome.exception?.let { appendLine("- 异常类：`$it`") }
        }
    }
}

private data class ReportDocument(
    val buildId: String,
    val scenarios: List<ScenarioObservation>
)
