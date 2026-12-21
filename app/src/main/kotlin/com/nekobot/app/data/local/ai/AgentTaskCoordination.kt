package com.nekobot.app.data.local.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.selects.select
import java.util.concurrent.atomic.AtomicBoolean

/**
 * M6：子任务依赖与资源冲突控制。
 *
 * 这里只放可离线验证的策略：依赖图、只读并行、写资源串行、资源版本重检和
 * 子任务验收元数据解析。真正的模型调用与工具执行仍由现有工具循环负责。
 */
internal object AgentTaskIssueKinds {
    const val DEPENDENCY = "dependency"
    const val RESOURCE_CHANGED = "resource_changed"
}

/** 用稳定文本保存任务未满足项，避免把文件正文或工具输出写进任务卡片。 */
internal fun encodeSubagentIssue(kind: String, detail: String, status: String = "fail"): String =
    listOf(kind, detail.take(240), status.take(32)).joinToString("|")

data class SubagentDelegationMetadata(
    val dependsOn: List<String> = emptyList(),
    val writeTargets: List<String> = emptyList(),
    val expectedArtifacts: List<String> = emptyList(),
    val readOnly: Boolean = false,
    val contract: TaskContract? = null
)

internal sealed interface SubagentDelegationParseResult {
    data class Valid(val metadata: SubagentDelegationMetadata) : SubagentDelegationParseResult
    data class Invalid(val error: String) : SubagentDelegationParseResult
}

/**
 * 把模型给出的委派元数据转成稳定的任务约束。
 *
 * 验收条件仅接受确定性文件检查；无法识别或缺少参数的条目直接拒绝，
 * 不把模糊描述当成“已经验证”。
 */
internal object SubagentDelegationParser {
    private const val MAX_CONDITIONS = 20

    fun parse(args: Map<String, Any>, now: Long = System.currentTimeMillis()): SubagentDelegationParseResult {
        val dependsOn = stringList(args["depends_on"])
            ?: return invalid("depends_on 必须是任务 id 数组")
        if (dependsOn.size > 20) return invalid("depends_on 数量过多")
        if (dependsOn.any { it.isBlank() }) return invalid("depends_on 不能包含空任务 id")

        val rawTargets = stringList(args["write_targets"])
            ?: return invalid("write_targets 必须是资源目标数组")
        val writeTargets = rawTargets.mapNotNull { raw ->
            AgentTaskCoordination.normalizeDeclaredTarget(raw)
        }.distinct()
        if (writeTargets.size != rawTargets.size) {
            return invalid("write_targets 包含无法识别的目标")
        }

        val expectedArtifacts = stringList(args["expected_artifacts"])
            ?: return invalid("expected_artifacts 必须是工作区相对路径数组")
        val normalizedArtifacts = expectedArtifacts.map(::sanitizeTaskPath)
        if (normalizedArtifacts.any { it.isBlank() }) {
            return invalid("expected_artifacts 不能包含空路径或越界路径")
        }

        val readOnly = when (val raw = args["read_only"]) {
            null -> false
            is Boolean -> raw
            is String -> raw.trim().equals("true", ignoreCase = true)
            else -> return invalid("read_only 必须是布尔值")
        }
        if (readOnly && writeTargets.isNotEmpty()) {
            return invalid("只读任务不能声明 write_targets")
        }
        val contract = buildContract(
            expectedArtifacts = normalizedArtifacts,
            acceptance = args["acceptance"],
            now = now
        ) ?: return invalid("acceptance 条件无效")
        return SubagentDelegationParseResult.Valid(
            SubagentDelegationMetadata(
                dependsOn = dependsOn.distinct(),
                writeTargets = writeTargets,
                expectedArtifacts = normalizedArtifacts.distinct(),
                readOnly = readOnly,
                contract = contract.takeIf { it.conditions.isNotEmpty() }
            )
        )
    }

    private fun invalid(message: String): SubagentDelegationParseResult.Invalid =
        SubagentDelegationParseResult.Invalid(message)

    private fun stringList(raw: Any?): List<String>? = when (raw) {
        null -> emptyList()
        is String -> listOf(raw.trim())
        is List<*> -> raw.map { it?.toString()?.trim().orEmpty() }
        else -> null
    }

    private fun buildContract(
        expectedArtifacts: List<String>,
        acceptance: Any?,
        now: Long
    ): TaskContract? {
        val conditions = LinkedHashMap<String, TaskCondition>()
        var count = 0

        fun add(condition: TaskCondition): Boolean {
            if (count >= MAX_CONDITIONS) return false
            val key = listOf(
                condition.verification,
                condition.parameters["path"].orEmpty(),
                condition.parameters["expectedText"].orEmpty(),
                condition.parameters["expectedCount"].orEmpty(),
                condition.parameters["requireNonBlankId"].orEmpty(),
                condition.parameters["expectedBytes"].orEmpty(),
                condition.parameters["expectedSha256"].orEmpty()
            ).joinToString("|")
            if (conditions.containsKey(key)) return true
            conditions[key] = condition
            count += 1
            return true
        }

        fun condition(
            verification: String,
            path: String,
            parameters: Map<String, String> = emptyMap()
        ): TaskCondition {
            val full = mapOf("path" to path) + parameters
            val key = listOf(
                verification,
                path,
                full["expectedText"].orEmpty(),
                full["expectedCount"].orEmpty(),
                full["requireNonBlankId"].orEmpty(),
                full["expectedBytes"].orEmpty(),
                full["expectedSha256"].orEmpty()
            ).joinToString("|")
            return TaskCondition(
                id = "sub-" + sha256Hex(key).take(12),
                goalRevision = 1,
                source = TaskConditionSources.DELEGATED_TASK,
                verification = verification,
                summary = path,
                parameters = full,
                updatedAt = now
            )
        }

        expectedArtifacts.forEach { path ->
            if (!add(condition(TaskVerificationKinds.FILE_READABLE, path))) return null
            if (path.substringAfterLast('.', "").equals("json", ignoreCase = true)) {
                if (!add(condition(TaskVerificationKinds.FILE_JSON, path))) return null
            }
        }

        when (acceptance) {
            null -> Unit
            is List<*> -> acceptance.forEach { raw ->
                val spec = raw as? Map<*, *> ?: return null
                val kind = spec["kind"]?.toString()?.trim()?.lowercase().orEmpty()
                val path = sanitizeTaskPath(spec["path"]?.toString().orEmpty())
                if (path.isBlank()) return null
                val value = spec["value"]?.toString()?.trim().orEmpty()
                val requireNonBlankId = spec["requireId"]?.toString()?.equals("true", true) == true
                val added = when (kind) {
                    "exists", "file_exists", "file_readable" ->
                        add(condition(TaskVerificationKinds.FILE_READABLE, path))
                    "absent", "file_absent" ->
                        add(condition(TaskVerificationKinds.FILE_ABSENT, path))
                    "json", "file_json" ->
                        add(condition(TaskVerificationKinds.FILE_JSON, path))
                    "contains", "file_contains" -> {
                        if (value.isBlank()) return null
                        add(condition(
                            TaskVerificationKinds.FILE_CONTAINS,
                            path,
                            mapOf("expectedText" to value)
                        ))
                    }
                    "size", "file_size" -> {
                        val bytes = value.toLongOrNull()?.takeIf { it >= 0 } ?: return null
                        add(condition(TaskVerificationKinds.FILE_SIZE, path, mapOf("expectedBytes" to bytes.toString())))
                    }
                    "digest", "file_digest", "file_content_digest" -> {
                        if (!value.matches(Regex("[0-9a-fA-F]{64}"))) return null
                        add(condition(
                            TaskVerificationKinds.FILE_CONTENT_DIGEST,
                            path,
                            mapOf("expectedSha256" to value.lowercase())
                        ))
                    }
                    "records", "json_records" -> {
                        val parameters = buildMap {
                            if (spec.containsKey("value")) {
                                val count = value.toIntOrNull()?.takeIf { it >= 0 } ?: return null
                                put("expectedCount", count.toString())
                            }
                            if (requireNonBlankId) put("requireNonBlankId", "true")
                        }
                        add(condition(TaskVerificationKinds.JSON_RECORDS, path, parameters))
                    }
                    else -> false
                }
                if (!added) return null
            }
            else -> return null
        }

        return TaskContract(
            goalRevision = 1,
            conditions = conditions.values.toList(),
            createdAt = now,
            updatedAt = now
        )
    }
}

internal data class SubagentIssueView(
    val kind: String,
    val detail: String,
    val status: String
)

internal fun parseSubagentIssue(raw: String): SubagentIssueView? {
    val parts = raw.split("|", limit = 3)
    if (parts.size < 2) return null
    return SubagentIssueView(parts[0], parts[1], parts.getOrElse(2) { "fail" })
}

/**
 * 依赖图检查与就绪判断。
 *
 * 缺少依赖任务、依赖失败/中断都会被明确区分；仅当依赖任务成功且没有待核查问题时，
 * 当前任务才允许开始执行。
 */
internal object AgentTaskDependencyPolicy {
    fun cyclePath(
        candidateTaskId: String?,
        dependencies: List<String>,
        tasks: List<SubagentTask>
    ): List<String>? {
        val byId = tasks.associateBy { it.id }
        // 前台委派也是等待边，父任务要等同步子任务完成才能继续。
        val synchronousChildren = tasks.filter { it.isActive && !it.runInBackground && it.parentTaskId != null }
            .groupBy({ it.parentTaskId }, { it.id })
        val visiting = LinkedHashSet<String>()
        val visited = HashSet<String>()

        fun walk(node: String, path: List<String>): List<String>? {
            if (node == candidateTaskId) return path + node
            if (node in visited) return null
            if (!visiting.add(node)) {
                if (node in path) return path.dropWhile { it != node } + node
                return null
            }
            val current = byId[node]
            val children = current?.dependsOn.orEmpty() + synchronousChildren[node].orEmpty()
            for (child in children) {
                if (child == candidateTaskId) return path + node + child
                val found = walk(child, path + node)
                if (found != null) return found
            }
            visiting.remove(node)
            visited.add(node)
            return null
        }

        dependencies.forEach { dependency ->
            val found = walk(dependency, listOf(candidateTaskId.orEmpty()).filter(String::isNotBlank))
            if (found != null) return found
        }
        return null
    }

    fun missingOrForeign(
        dependencies: List<String>,
        tasks: List<SubagentTask>
    ): List<String> {
        val byId = tasks.associateBy { it.id }
        return dependencies.filter { byId[it] == null }
    }

    data class DependencyState(
        val waiting: List<String> = emptyList(),
        val failed: List<String> = emptyList(),
        val missing: List<String> = emptyList()
    ) {
        val ready: Boolean get() = waiting.isEmpty() && failed.isEmpty() && missing.isEmpty()
    }

    fun inspect(
        task: SubagentTask,
        tasks: List<SubagentTask> = listOf(task)
    ): DependencyState {
        if (task.dependsOn.isEmpty()) return DependencyState()
        val byId = tasks.associateBy { it.id }
        val waiting = mutableListOf<String>()
        val failed = mutableListOf<String>()
        val missing = mutableListOf<String>()
        task.dependsOn.forEach { dependencyId ->
            val dependency = byId[dependencyId]
            if (dependency == null) {
                missing += dependencyId
            } else if (dependency.isSatisfiedDependency()) {
                Unit
            } else if (dependency.isActive) {
                waiting += dependencyId
            } else {
                failed += dependencyId
            }
        }
        return DependencyState(waiting, failed, missing)
    }

    private fun SubagentTask.isSatisfiedDependency(): Boolean =
        status == SubagentTaskStatus.SUCCEEDED &&
            !needsReview &&
            verdictStatus in setOf(
                TaskVerdictStatuses.NOT_EVALUATED,
                TaskVerdictStatuses.PASSED
            )
}

/**
 * 资源锁。
 *
 * 无锁任务（只读）可并行；不同写资源也可并行；同一资源、全局未知写操作或显式
 * `*` 互斥。等待者按入队顺序得到检查，兼容的等待者会被一起放行。
 */
internal class AgentTaskResourceLocks {
    class Permit internal constructor(
        internal val owner: String,
        internal val keys: Set<String>,
        private val releaseAction: () -> Unit
    ) {
        private val released = AtomicBoolean(false)

        fun release() {
            if (released.compareAndSet(false, true)) releaseAction()
        }
    }

    private data class Waiter(
        val owner: String,
        val keys: Set<String>,
        val ancestors: Set<String>,
        val ready: CompletableDeferred<Unit> = CompletableDeferred(),
        var granted: Boolean = false
    )

    private val lock = Any()
    private val active = LinkedHashMap<String, Set<String>>()
    private val waiters = mutableListOf<Waiter>()

    suspend fun acquire(
        owner: String,
        keys: Set<String>,
        ancestors: Set<String> = emptySet(),
        stopSignal: Deferred<Unit>? = null
    ): Permit {
        val normalized = keys.filter(String::isNotBlank).toSet()
        if (normalized.isEmpty()) return Permit(owner, emptySet()) {}
        val waiter = Waiter(owner, normalized, ancestors)
        synchronized(lock) {
            waiters += waiter
            promoteLocked()
        }
        try {
            if (stopSignal == null) waiter.ready.await()
            else select<Unit> {
                stopSignal.onAwait { throw CancellationException("任务已停止") }
                waiter.ready.onAwait { }
            }
        } catch (e: CancellationException) {
            synchronized(lock) {
                if (waiter.granted) {
                    active.remove(owner)
                    promoteLocked()
                } else {
                    waiters.remove(waiter)
                }
            }
            throw e
        }
        return Permit(owner, normalized) { release(owner, normalized) }
    }

    private fun promoteLocked() {
        val granted = mutableListOf<Waiter>()
        val iterator = waiters.iterator()
        while (iterator.hasNext()) {
            val waiter = iterator.next()
            if (!compatibleLocked(waiter.owner, waiter.keys, waiter.ancestors)) continue
            active[waiter.owner] = waiter.keys
            waiter.granted = true
            iterator.remove()
            granted += waiter
        }
        // 恢复的协程可能立即释放锁并重新入队，先完成本轮迭代。
        granted.forEach { it.ready.complete(Unit) }
    }

    private fun compatibleLocked(owner: String, keys: Set<String>, ancestors: Set<String>): Boolean {
        if (active.containsKey(owner)) return false
        return active.none { (activeOwner, activeKeys) ->
            activeOwner !in ancestors && (
                keys.contains(AgentTaskCoordination.GLOBAL_RESOURCE) ||
                    activeKeys.contains(AgentTaskCoordination.GLOBAL_RESOURCE) ||
                    activeKeys.any(keys::contains)
                )
        }
    }

    private fun release(owner: String, keys: Set<String>) {
        synchronized(lock) {
            active.remove(owner)
            promoteLocked()
        }
    }

    fun activeKeys(): Set<String> = synchronized(lock) {
        active.values.flatten().toSet()
    }
}

internal object AgentTaskResourceLockRegistry {
    private val locks = AgentTaskResourceLocks()

    /** 同一共享目录或项目目录中的文件按真实路径互斥，私有目录的同名文件可并行。 */
    suspend fun acquire(
        sessionId: String,
        owner: String,
        keys: Set<String>,
        paths: AgentWorkspacePaths,
        ancestors: Set<String> = emptySet(),
        controller: LocalGenerationController? = null
    ): AgentTaskResourceLocks.Permit? {
        fun scoped(id: String) = "${sessionId.length}:$sessionId:$id"
        val identities = keys.mapTo(linkedSetOf()) { key ->
            when {
                key == AgentTaskCoordination.GLOBAL_RESOURCE -> key
                key.startsWith("file:") -> paths.resolve(key.removePrefix("file:"))
                    ?.let { "file:${it.path}" } ?: AgentTaskCoordination.GLOBAL_RESOURCE
                else -> scoped(key)
            }
        }
        return try {
            locks.acquire(scoped(owner), identities, ancestors.mapTo(mutableSetOf(), ::scoped), controller?.stopSignal)
        } catch (cancelled: CancellationException) {
            if (controller?.isStopped == true) return null
            throw cancelled
        }
    }
}

internal object AgentTaskCoordination {
    const val GLOBAL_RESOURCE = "*"
    private val targetPrefixes = setOf("file", "db", "device", "external")
    private val taskLocalTools = subagentToolIds + setOf(
        "tool_search",
        "todo_read",
        "todo_write",
        "ask_user_question"
    )

    /** 子任务委托继承父任务的只读/写入范围；只读父任务不能委派写入子任务。 */
    fun constrainChildDelegation(
        parent: SubagentTask?,
        requested: SubagentDelegationMetadata
    ): SubagentDelegationParseResult {
        if (parent == null) return SubagentDelegationParseResult.Valid(requested)
        if (parent.readOnly) {
            if (!requested.readOnly) {
                return SubagentDelegationParseResult.Invalid("只读任务不能委派可写入的子任务")
            }
            return SubagentDelegationParseResult.Valid(requested.copy(writeTargets = emptyList()))
        }
        val parentTargets = parent.writeTargets
        if (parentTargets.isEmpty() || GLOBAL_RESOURCE in parentTargets || requested.readOnly) {
            return SubagentDelegationParseResult.Valid(requested)
        }
        val inherited = if (requested.writeTargets.isEmpty()) {
            parentTargets.toSet()
        } else {
            requested.writeTargets.toSet()
        }
        if (GLOBAL_RESOURCE in inherited || inherited.any { it !in parentTargets }) {
            return SubagentDelegationParseResult.Invalid("子任务写入范围不能超出父任务")
        }
        return SubagentDelegationParseResult.Valid(requested.copy(writeTargets = inherited.toList()))
    }

    fun normalizeDeclaredTarget(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null
        if (trimmed == GLOBAL_RESOURCE) return GLOBAL_RESOURCE
        if (trimmed.startsWith("shared://", true)) {
            return sanitizeTaskPath(trimmed).takeIf(String::isNotBlank)?.let { "file:$it" }
        }
        val colon = trimmed.indexOf(':')
        if (colon > 0) {
            val prefix = trimmed.substring(0, colon).lowercase()
            if (prefix !in targetPrefixes) return null
            val value = trimmed.substring(colon + 1).trim()
            if (value.isBlank()) return null
            if (prefix == "file") {
                val path = sanitizeTaskPath(value)
                return path.takeIf(String::isNotBlank)?.let { "file:$it" }
            }
            return "$prefix:${value.lowercase()}"
        }
        val path = sanitizeTaskPath(trimmed)
        return path.takeIf(String::isNotBlank)?.let { "file:$it" }
    }

    fun lockKeysFor(task: SubagentTask): Set<String> {
        if (task.readOnly) return emptySet()
        val targets = task.writeTargets.map { normalizeDeclaredTarget(it) ?: GLOBAL_RESOURCE }
        if (targets.isEmpty() || GLOBAL_RESOURCE in targets) return setOf(GLOBAL_RESOURCE)
        return targets.toSet()
    }

    /** 从实际工具调用推断写资源；无法判断的命令按全局资源处理。 */
    fun inferredWriteTargets(
        toolName: String, args: Map<String, Any>, paths: AgentWorkspacePaths? = null
    ): Set<String> {
        if (toolName.isBlank()) return setOf(GLOBAL_RESOURCE)
        if (toolName in taskLocalTools) return emptySet()
        if (AgentToolOperationPolicy.riskOf(toolName) == AgentOperationRisk.READ_ONLY) return emptySet()
        if (toolName == "exec_command" || toolName == "shell_job" || toolName.startsWith("plugin_") ||
            toolName.startsWith("skill_")
        ) {
            return setOf(GLOBAL_RESOURCE)
        }
        if (toolName.startsWith("mcp__")) return setOf("external:${toolName.lowercase()}")
        if (toolName.startsWith("android_")) return setOf("device:foreground")
        if (toolName.startsWith("db_")) {
            val value = args["table"]?.toString()?.trim()?.takeIf(String::isNotBlank)
                ?: args["name"]?.toString()?.trim()?.takeIf(String::isNotBlank)
                ?: toolName
            return setOf("db:${value.lowercase()}")
        }
        if (toolName == "browser_use") return setOf("external:web")

        // 生产分派与执行器共用输出路径解析，包括别名、默认输出和符号链接。
        val path = if (paths != null) {
            paths.mutationTarget(toolName, args)?.let(paths::relative).orEmpty()
        } else when (toolName) {
            "workspace_extract_epub" -> args["output_path"]?.toString().orEmpty().ifBlank {
                args.agentWorkspacePath().substringBeforeLast('.') + ".txt"
            }
            "download_file" -> args["save_path"]?.toString().orEmpty()
            "file_write", "file_edit", "file_delete", "workspace_create_file",
            "workspace_edit_file", "workspace_delete_file" -> args.agentWorkspacePath()
            else -> ""
        }
        val normalized = sanitizeTaskPath(path)
        return if (normalized.isNotBlank()) setOf("file:$normalized") else setOf(GLOBAL_RESOURCE)
    }

    fun allowedInReadOnlyTask(toolName: String): Boolean =
        toolName in taskLocalTools || AgentToolOperationPolicy.isReadOnly(toolName)

    /** 仅同步委派会阻塞父任务。遇到后台边界就停止向上继承锁。 */
    fun synchronousAncestors(task: SubagentTask, lookup: (String) -> SubagentTask?): Set<String> {
        val owners = linkedSetOf<String>()
        var child = task
        while (!child.runInBackground) {
            val parent = child.parentTaskId?.let(lookup) ?: break
            if (!owners.add(parent.id)) break
            child = parent
        }
        return owners
    }

    /** 返回非空表示该次写操作超出任务声明范围，必须在分派前拒绝。 */
    fun writeDeniedReason(
        task: SubagentTask?, toolName: String, args: Map<String, Any>, paths: AgentWorkspacePaths? = null
    ): String? {
        if (task == null) return null
        if (toolName in taskLocalTools) return null
        if (task.readOnly) {
            return if (allowedInReadOnlyTask(toolName)) {
                null
            } else {
                "只读任务不允许写操作: $toolName"
            }
        }
        if (task.writeTargets.isEmpty() || GLOBAL_RESOURCE in task.writeTargets) return null
        val inferred = inferredWriteTargets(toolName, args, paths)
        if (inferred.isEmpty()) return null
        val denied = inferred.filterNot { it in task.writeTargets }
        if (denied.isEmpty()) return null
        return "写操作超出任务允许范围: ${denied.sorted().joinToString(",")}"
    }

    fun captureVersions(
        targets: List<String>,
        environment: TaskVerificationEnvironment
    ): Map<String, String> {
        return targets.mapNotNull { target ->
            if (!target.startsWith("file:")) return@mapNotNull null
            val path = target.substringAfter("file:")
            target to versionOf(path, environment)
        }.toMap()
    }

    fun versionConflicts(
        expected: Map<String, String>,
        environment: TaskVerificationEnvironment
    ): List<String> {
        if (expected.isEmpty()) return emptyList()
        return expected.mapNotNull { (target, version) ->
            val path = target.removePrefix("file:")
            if (version != "invalid" && versionOf(path, environment) == version) null else target
        }.sorted()
    }

    fun canAutoRetry(
        task: SubagentTask,
        result: SubagentRunResult,
        unresolvedOperationIds: List<String>
    ): Boolean =
        task.readOnly &&
            task.autoRetryCount < MAX_AUTO_RETRY &&
            result.status == SubagentTaskStatus.FAILED &&
            result.retryable &&
            unresolvedOperationIds.isEmpty()

    fun versionOf(path: String, environment: TaskVerificationEnvironment): String {
        if (path.isBlank()) return "invalid"
        val observation = environment.read(path)
        return when {
            !observation.exists -> "absent"
            observation.sha256 != null -> "sha256:" + observation.sha256
            !observation.readable -> "invalid"
            else -> "sha256:" + sha256Hex(observation.text.orEmpty())
        }
    }

    private const val MAX_AUTO_RETRY = 1
}

internal sealed interface AgentTaskExecutionGate {
    data class Ready(val permit: AgentTaskResourceLocks.Permit) : AgentTaskExecutionGate
    data class Blocked(
        val error: String,
        val issues: List<String>,
        val needsReview: Boolean
    ) : AgentTaskExecutionGate
    data object Cancelled : AgentTaskExecutionGate
}
