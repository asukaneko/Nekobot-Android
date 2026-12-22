package com.nekobot.app.data.local.ai

import com.google.gson.Gson
import com.google.gson.JsonParser
import java.io.File
import java.security.MessageDigest

/**
 * M4：任务验收契约。
 *
 * 只保存目标修订号、条件来源、验证方式、证据引用和结果，不保存消息正文或工具参数。
 * 条件范围只取用户明确要求及必要前提；没有解析出条件时按普通问答处理，不增加模型调用。
 */
object TaskConditionSources {
    const val USER_EXPLICIT = "user_explicit"
    const val REQUIRED_PREREQUISITE = "required_prerequisite"
    const val APPROVED_SPEC = "approved_spec"
    const val DELEGATED_TASK = "delegated_task"
}

object TaskConditionStatuses {
    const val PENDING = "pending"
    const val PASS = "pass"
    const val FAIL = "fail"
    const val UNKNOWN = "unknown"
}

object TaskVerificationKinds {
    const val FILE_READABLE = "file_readable"
    const val FILE_ABSENT = "file_absent"
    const val FILE_JSON = "file_json"
    const val JSON_RECORDS = "json_records"
    const val FILE_CONTENT_DIGEST = "file_content_digest"
    const val FILE_CONTAINS = "file_contains"
    const val FILE_SIZE = "file_size"
    const val STATE_EQUALS = "state_equals"
}

object TaskVerdictStatuses {
    const val NOT_EVALUATED = "not_evaluated"
    const val PASSED = "passed"
    const val FAILED = "failed"
    const val UNKNOWN = "unknown"
    const val BLOCKED = "blocked"
}

/**
 * 单条验收条件。
 *
 * [verification] 与 [parameters] 描述验证方式与预期，不包含真实文件内容。
 * 文件类条件只保存工作区相对路径；摘要只保存 SHA-256，不保存原始正文。
 */
data class TaskCondition(
    val id: String,
    val goalRevision: Int,
    val source: String,
    val required: Boolean = true,
    val verification: String,
    val summary: String,
    val parameters: Map<String, String> = emptyMap(),
    val status: String = TaskConditionStatuses.PENDING,
    val evidenceRefs: List<String> = emptyList(),
    val observed: String? = null,
    val updatedAt: Long = 0L
)

/** 一个根任务当前目标修订号下的验收契约。 */
data class TaskContract(
    val goalRevision: Int = 0,
    val conditions: List<TaskCondition> = emptyList(),
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
) {
    fun requiredConditions(): List<TaskCondition> = conditions.filter { it.required }

    fun toJson(): String = gson.toJson(this)

    companion object {
        private val gson = Gson()

        fun fromJson(raw: String?): TaskContract? {
            if (raw.isNullOrBlank()) return null
            return runCatching { gson.fromJson(raw, TaskContract::class.java) }.getOrNull()
        }
    }
}

/**
 * 验收结论。必需项全部通过且没有相关未决写操作时 [completed] 才为 true。
 */
data class TaskVerdict(
    val status: String,
    val contract: TaskContract,
    val unresolvedOperationIds: List<String> = emptyList(),
    val failedConditionIds: List<String> = emptyList(),
    val unknownConditionIds: List<String> = emptyList(),
    val passedConditionIds: List<String> = emptyList(),
    val completed: Boolean = false
)

/** 供进度监测读取的一次观察；只包含计数、条件编号摘要和外部等待信号。 */
data class TaskProgressSnapshot(
    val iteration: Int,
    val newPassedConditions: Int = 0,
    val newEvidenceRefs: Int = 0,
    val resolvedErrors: Int = 0,
    val remainingErrorSignature: String? = null,
    val waitingForUser: Boolean = false,
    val awaitingBackgroundTask: Boolean = false,
    val longRunningOperation: Boolean = false,
    val paginationProgress: Boolean = false
) {
    val hasProgress: Boolean
        get() = newPassedConditions > 0 || newEvidenceRefs > 0 || resolvedErrors > 0
}

/** 文件/状态只读观测入口；生产走工作区，离线测试走内存实现。 */
data class TaskFileObservation(
    val exists: Boolean,
    val readable: Boolean,
    val text: String? = null,
    val sizeBytes: Long = 0L,
    val failure: String? = null,
    val sha256: String? = null
)

interface TaskVerificationEnvironment {
    fun read(path: String): TaskFileObservation

    fun state(key: String): String? = null
}

/** 生产工作区只读观测：路径解析和工具执行共用 [AgentWorkspacePaths]，不允许越出工作区。 */
class WorkspaceTaskVerificationEnvironment(
    workspaceRoot: File?,
    sharedWorkspaceRoot: File? = null
) : TaskVerificationEnvironment {
    internal val paths = AgentWorkspacePaths(workspaceRoot, sharedWorkspaceRoot)

    override fun read(path: String): TaskFileObservation {
        val target = paths.resolve(path)
            ?: return TaskFileObservation(false, false, failure = "工作区路径无效")
        if (!target.exists()) return TaskFileObservation(false, false, failure = "文件不存在")
        if (!target.isFile) return TaskFileObservation(true, false, failure = "目标不是文件")
        val size = runCatching { target.length() }.getOrDefault(0L)
        if (size > MAX_VERIFY_BYTES) {
            // 大文件只流式计算版本，不把整个文件读入内存。
            val digest = runCatching {
                val hash = MessageDigest.getInstance("SHA-256")
                target.inputStream().buffered().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        hash.update(buffer, 0, count)
                    }
                }
                hash.digest().joinToString("") { "%02x".format(it) }
            }.getOrNull()
            return TaskFileObservation(true, false, sizeBytes = size, failure = "文件过大，无法自动核验", sha256 = digest)
        }
        return runCatching {
            val bytes = target.readBytes()
            TaskFileObservation(
                exists = true,
                readable = true,
                text = bytes.toString(Charsets.UTF_8),
                sizeBytes = bytes.size.toLong(),
                sha256 = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            )
        }.getOrElse {
            TaskFileObservation(true, false, sizeBytes = size, failure = "文件无法读取")
        }
    }

    private companion object {
        const val MAX_VERIFY_BYTES = 2 * 1024 * 1024L
    }
}

/** 条件验证器：只读检查，不执行写操作，不增加模型调用。 */
class TaskConditionVerifier(
    private val environment: TaskVerificationEnvironment,
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {
    fun verify(condition: TaskCondition): TaskCondition {
        val result = when (condition.verification) {
            TaskVerificationKinds.FILE_READABLE -> verifyFileReadable(condition)
            TaskVerificationKinds.FILE_ABSENT -> verifyFileAbsent(condition)
            TaskVerificationKinds.FILE_JSON -> verifyJson(condition)
            TaskVerificationKinds.JSON_RECORDS -> verifyRecords(condition)
            TaskVerificationKinds.FILE_CONTENT_DIGEST -> verifyContentDigest(condition)
            TaskVerificationKinds.FILE_CONTAINS -> verifyContentContains(condition)
            TaskVerificationKinds.FILE_SIZE -> verifyFileSize(condition)
            TaskVerificationKinds.STATE_EQUALS -> verifyStateEquals(condition)
            else -> VerificationResult(
                TaskConditionStatuses.UNKNOWN,
                observed = "没有可用的验证器",
                evidenceRefs = emptyList()
            )
        }
        return condition.copy(
            status = result.status,
            evidenceRefs = result.evidenceRefs,
            observed = result.observed,
            updatedAt = nowMs()
        )
    }

    private fun verifyFileReadable(condition: TaskCondition): VerificationResult {
        val path = condition.path()
        if (path.isBlank()) return failed("目标文件路径为空")
        val observation = environment.read(path)
        return when {
            !observation.exists -> failed("文件不存在")
            !observation.readable -> failed(observation.failure ?: "文件无法读取")
            else -> passed("文件存在且可读", listOf(fileEvidence(path, observation)))
        }
    }

    private fun verifyFileAbsent(condition: TaskCondition): VerificationResult {
        val path = condition.path()
        if (path.isBlank()) return failed("目标文件路径为空")
        val observation = environment.read(path)
        return if (observation.exists) {
            failed("文件仍然存在")
        } else {
            passed("文件已删除", listOf("file:$path#absent"))
        }
    }

    private fun verifyJson(condition: TaskCondition): VerificationResult {
        val path = condition.path()
        if (path.isBlank()) return failed("目标文件路径为空")
        val observation = environment.read(path)
        if (!observation.exists) return failed("文件不存在")
        if (!observation.readable) return failed(observation.failure ?: "文件无法读取")
        val text = observation.text.orEmpty()
        val parsed = runCatching { JsonParser.parseString(text) }
        return if (parsed.isSuccess) {
            passed("JSON 可解析", listOf(fileEvidence(path, observation)))
        } else {
            failed("JSON 解析失败")
        }
    }

    private fun verifyRecords(condition: TaskCondition): VerificationResult {
        val path = condition.path()
        if (path.isBlank()) return failed("目标文件路径为空")
        val observation = environment.read(path)
        if (!observation.exists) return failed("文件不存在")
        if (!observation.readable) return failed(observation.failure ?: "文件无法读取")
        val root = runCatching { JsonParser.parseString(observation.text.orEmpty()) }.getOrNull()
            ?: return failed("JSON 解析失败")
        val records = when {
            root.isJsonArray -> root.asJsonArray
            root.isJsonObject -> root.asJsonObject.get("records")?.takeIf { it.isJsonArray }?.asJsonArray
            else -> null
        } ?: return failed("缺少 records 数组")

        val expectedCount = condition.parameters["expectedCount"]?.toIntOrNull()
        if (expectedCount != null && records.size() != expectedCount) {
            return failed("记录数 ${records.size()}，期望 $expectedCount")
        }
        val requireNonBlankId = condition.parameters["requireNonBlankId"] == "true"
        if (requireNonBlankId) {
            val idField = condition.parameters["idField"]?.takeIf(String::isNotBlank) ?: "id"
            val blankIds = records.count { element ->
                val value = if (element.isJsonObject) element.asJsonObject.get(idField) else null
                value == null || !value.isJsonPrimitive || value.asString.isBlank()
            }
            if (blankIds > 0) return failed("有 $blankIds 条记录缺少非空编号")
        }
        val summary = buildString {
            append("记录数 ${records.size()}")
            if (expectedCount != null) append("，期望 $expectedCount")
            if (requireNonBlankId) append("，编号均非空")
        }
        return passed(summary, listOf("file:$path#records:${records.size()}"))
    }

    private fun verifyContentDigest(condition: TaskCondition): VerificationResult {
        val path = condition.path()
        if (path.isBlank()) return failed("目标文件路径为空")
        val expected = condition.parameters["expectedSha256"].orEmpty()
        if (expected.isBlank()) return VerificationResult(
            TaskConditionStatuses.UNKNOWN,
            observed = "缺少预期内容摘要",
            evidenceRefs = emptyList()
        )
        val observation = environment.read(path)
        if (!observation.exists) return failed("文件不存在")
        if (!observation.readable && observation.sha256 == null) return failed(observation.failure ?: "文件无法读取")
        val actual = observation.sha256 ?: sha256(observation.text.orEmpty())
        if (!actual.equals(expected, ignoreCase = true)) {
            return failed("文件内容与本次写入不一致")
        }
        return passed("文件内容与本次写入一致", listOf("file:$path#sha256:${actual.take(16)}"))
    }

    private fun verifyContentContains(condition: TaskCondition): VerificationResult {
        val path = condition.path()
        if (path.isBlank()) return failed("目标文件路径为空")
        val expected = condition.parameters["expectedText"].orEmpty()
        if (expected.isEmpty()) {
            return VerificationResult(
                TaskConditionStatuses.UNKNOWN,
                observed = "缺少预期内容",
                evidenceRefs = emptyList()
            )
        }
        val observation = environment.read(path)
        if (!observation.exists) return failed("文件不存在")
        if (!observation.readable) return failed(observation.failure ?: "文件无法读取")
        val text = observation.text.orEmpty()
        return if (text.contains(expected)) {
            passed("文件包含预期内容", listOf("file:$path#sha256:${sha256(text).take(16)}"))
        } else {
            failed("文件未包含预期内容")
        }
    }

    private fun verifyFileSize(condition: TaskCondition): VerificationResult {
        val path = condition.path()
        if (path.isBlank()) return failed("目标文件路径为空")
        val expected = condition.parameters["expectedBytes"]?.toLongOrNull()
            ?: return VerificationResult(
                TaskConditionStatuses.UNKNOWN,
                observed = "缺少预期文件大小",
                evidenceRefs = emptyList()
            )
        val observation = environment.read(path)
        if (!observation.exists) return failed("文件不存在")
        if (!observation.readable) return failed(observation.failure ?: "文件无法读取")
        if (observation.sizeBytes != expected) {
            return failed("文件大小 ${observation.sizeBytes}，期望 $expected")
        }
        return passed("文件大小符合预期", listOf("file:$path#size:${observation.sizeBytes}"))
    }

    private fun verifyStateEquals(condition: TaskCondition): VerificationResult {
        val key = condition.parameters["key"].orEmpty()
        if (key.isBlank()) return failed("状态键为空")
        val expected = condition.parameters["expectedValue"].orEmpty()
        val actual = environment.state(key)
            ?: return VerificationResult(
                TaskConditionStatuses.UNKNOWN,
                observed = "状态无法读取",
                evidenceRefs = emptyList()
            )
        return if (actual == expected) {
            passed("状态符合预期", listOf("state:$key"))
        } else {
            failed("状态与预期不一致")
        }
    }

    private fun TaskCondition.path(): String =
        sanitizeTaskPath(parameters["path"].orEmpty())

    private fun fileEvidence(path: String, observation: TaskFileObservation): String {
        if (!observation.readable) return "file:$path#unreadable"
        val digest = sha256(observation.text.orEmpty())
        return "file:$path#sha256:${digest.take(16)}"
    }

    private fun passed(summary: String, evidenceRefs: List<String>) = VerificationResult(
        status = TaskConditionStatuses.PASS,
        observed = summary,
        evidenceRefs = evidenceRefs
    )

    private fun failed(reason: String) = VerificationResult(
        status = TaskConditionStatuses.FAIL,
        observed = reason,
        evidenceRefs = emptyList()
    )

    private data class VerificationResult(
        val status: String,
        val observed: String,
        val evidenceRefs: List<String>
    )

    private companion object {
        fun sha256(text: String): String = MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}

/**
 * 从用户显式要求生成验收条件。
 *
 * 只识别带有生成/写入等动作词的句子中的文件目标；读取、解释类请求不建契约。
 * 同时识别“N 条记录”“编号非空”等明确约束，未出现时不会擅自增加要求。
 */
object TaskContractBuilder {
    private val actionPattern = Regex(
        """生成|创建|写入|保存|输出|导出|修改|更新|编辑|补全|修复|\b(?:generate|create|write|save|output|export|update|edit|fix)\b""",
        RegexOption.IGNORE_CASE
    )
    private val nonAction = Regex(
        """不要|禁止|别|勿|如何|怎么|解释|说明一下|演示如何|\b(?:do\s+not|don't|never|without|explain|how\s+(?:do|to|can|would))\b""",
        RegexOption.IGNORE_CASE
    )
    private val inputMarker = Regex(
        """读取|参考|根据|来自|使用|从|\b(?:read|from|using|based\s+on|input\s+file)\b""", RegexOption.IGNORE_CASE
    )
    private val cancelGoal = Regex(
        """取消(?:之前的|原来的|文件|生成|写入|任务|要求)|放弃(?:之前|原有|文件|任务)|不再(?:需要|生成|创建)|\b(?:cancel|drop|forget)\s+(?:the\s+)?(?:previous|original|file|task|request)\b""",
        RegexOption.IGNORE_CASE
    )
    private val replaceGoal = Regex("""改为|改成|取代|\b(?:instead|replace)\b""", RegexOption.IGNORE_CASE)

    private val clauseBoundary = Regex("[，,。；;！？!?\\n]")
    private val trailingAction = Regex("""^[\x60"'”’\s]*(?:的内容)?\s*(?:更新|修改|编辑|补全|修复|写入|改成|改为)""")

    // 无标点时，另起的请求也要单独判断否定词，避免“不要继续”否定后面的取消指令。
    private val goalCommandBoundary = Regex(
        """(?<!申)请(?!求)|\bplease\b|(?<!为)了(?=\s*(?:${cancelGoal.pattern}|${replaceGoal.pattern}))""",
        RegexOption.IGNORE_CASE
    )

    fun replacesGoal(request: String): Boolean = clauseBoundary.split(request).any { clause ->
        goalCommandBoundary.split(clause).any { command ->
            val change = cancelGoal.find(command) ?: replaceGoal.find(command)
            change != null && !nonAction.containsMatchIn(command.take(change.range.first))
        }
    }

    private fun isOutput(sentence: String, file: MatchResult): Boolean {
        val before = sentence.take(file.range.first)
        val clause = clauseBoundary.split(before).last()
        val after = sentence.substring(file.range.last + 1)
        // “把文件更新为…”的文件在动词前。读取来源和否定、解释请求仍不建立交付条件。
        if (trailingAction.containsMatchIn(after) && !nonAction.containsMatchIn(clause) &&
            !cancelGoal.containsMatchIn(clause) && !inputMarker.containsMatchIn(clause.substringAfterLast('把').substringAfterLast('将'))
        ) return true
        val action = actionPattern.findAll(before).lastOrNull() ?: return false
        val prefix = clauseBoundary.split(before.take(action.range.first)).last()
        return !nonAction.containsMatchIn(prefix) && !cancelGoal.containsMatchIn(prefix) &&
            !inputMarker.containsMatchIn(before.substring(action.range.last + 1))
    }

    private val filePattern = Regex(
        "(?<![A-Za-z0-9_./-])((?:/workspace/|shared://)?[A-Za-z0-9_.-]+(?:/[A-Za-z0-9_.-]+)*\\.(?:" +
            "json|jsonl|md|txt|csv|tsv|xml|yaml|yml|kt|kts|java|py|js|ts|tsx|jsx|html|htm|" +
            "css|scss|sql|sh|gradle|properties|toml|ini|log|pdf|docx|xlsx|pptx|zip" +
            "))(?![A-Za-z0-9_./-])",
        RegexOption.IGNORE_CASE
    )
    private val countPattern = Regex(
        "([0-9]+|[一二两三四五六七八九十]+)\\s*(?:条|项|个)?\\s*(?:记录|数据项|条目|records?|items?|entries?)",
        RegexOption.IGNORE_CASE
    )
    private val nonBlankIdPattern = Regex(
        "(非空.{0,6}编号|编号.{0,6}非空|每条.{0,12}编号|每一条.{0,12}编号|" +
            "non[- ]?empty.{0,8}id|id.{0,8}non[- ]?empty|each.{0,12}\\bid\\b)",
        RegexOption.IGNORE_CASE
    )

    fun build(userRequest: String, goalRevision: Int, now: Long): TaskContract {
        val conditions = LinkedHashMap<String, TaskCondition>()
        userRequest
            .split(Regex("[。；;\\n]"))
            .map(String::trim)
            .filter(String::isNotBlank)
            .forEach { sentence ->
                val paths = filePattern.findAll(sentence)
                    .filter { isOutput(sentence, it) }
                    .map { it.groupValues[1] }
                    .map(::sanitizeTaskPath)
                    .filter { path ->
                        path.isNotBlank()
                    }
                    .distinct()
                    .toList()
                if (paths.isEmpty()) return@forEach
                val count = countPattern.find(sentence)?.groupValues?.getOrNull(1)
                    ?.let(::parseCount)
                val requireNonBlankId = nonBlankIdPattern.containsMatchIn(sentence)
                paths.forEach { path ->
                    addCondition(
                        conditions,
                        condition = taskCondition(
                            goalRevision = goalRevision,
                            source = TaskConditionSources.USER_EXPLICIT,
                            verification = TaskVerificationKinds.FILE_READABLE,
                            summary = "目标文件存在且可读：$path",
                            parameters = mapOf("path" to path),
                            now = now
                        )
                    )
                    if (path.substringAfterLast('.', "").equals("json", ignoreCase = true)) {
                        addCondition(
                            conditions,
                            condition = taskCondition(
                                goalRevision = goalRevision,
                                source = TaskConditionSources.USER_EXPLICIT,
                                verification = TaskVerificationKinds.FILE_JSON,
                                summary = "目标文件可解析为 JSON：$path",
                                parameters = mapOf("path" to path),
                                now = now
                            )
                        )
                        if (count != null || requireNonBlankId) {
                            val parameters = buildMap {
                                put("path", path)
                                put("idField", "id")
                                count?.let { put("expectedCount", it.toString()) }
                                if (requireNonBlankId) put("requireNonBlankId", "true")
                            }
                            addCondition(
                                conditions,
                                condition = taskCondition(
                                    goalRevision = goalRevision,
                                    source = TaskConditionSources.USER_EXPLICIT,
                                    verification = TaskVerificationKinds.JSON_RECORDS,
                                    summary = buildString {
                                        append("目标文件记录")
                                        if (count != null) append("数量为 $count")
                                        if (requireNonBlankId) append("，编号均非空")
                                        append("：$path")
                                    },
                                    parameters = parameters,
                                    now = now
                                )
                            )
                        }
                    }
                }
            }
        return TaskContract(
            goalRevision = goalRevision,
            conditions = conditions.values.toList(),
            createdAt = now,
            updatedAt = now
        )
    }

    private fun addCondition(
        target: LinkedHashMap<String, TaskCondition>,
        condition: TaskCondition
    ) {
        val key = listOf(
            condition.verification,
            condition.parameters["path"].orEmpty(),
            condition.parameters["expectedCount"].orEmpty(),
            condition.parameters["requireNonBlankId"].orEmpty()
        ).joinToString("|")
        if (target.keys.none { it == key }) {
            target[key] = condition.copy(id = "cond-${target.size}-${condition.verification}")
        }
    }

    private fun taskCondition(
        goalRevision: Int,
        source: String,
        verification: String,
        summary: String,
        parameters: Map<String, String>,
        now: Long
    ) = TaskCondition(
        id = "",
        goalRevision = goalRevision,
        source = source,
        required = true,
        verification = verification,
        summary = summary,
        parameters = parameters,
        updatedAt = now
    )

    private fun parseCount(raw: String): Int? {
        raw.toIntOrNull()?.let { return it }
        val digits = mapOf(
            '零' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3, '四' to 4,
            '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9
        )
        if (raw == "十") return 10
        if (raw.length == 1) return digits[raw.first()]
        val tenIndex = raw.indexOf('十')
        if (tenIndex >= 0) {
            val tens = if (tenIndex == 0) 1 else digits[raw[tenIndex - 1]] ?: return null
            val ones = if (tenIndex == raw.lastIndex) 0 else digits[raw.last()] ?: return null
            return tens * 10 + ones
        }
        return null
    }
}

/** 仅保留工作区相对路径，避免把设备绝对路径写入契约。 */
internal fun sanitizeTaskPath(raw: String): String {
    val trimmed = raw.trim().replace('\\', '/')
    val shared = trimmed.startsWith("shared://", ignoreCase = true)
    val relative = if (shared) trimmed.substringAfter("://") else trimmed.removePrefix("/workspace/")
    if (relative.startsWith('/') || ':' in relative || '\u0000' in relative) return ""
    val segments = mutableListOf<String>()
    for (segment in relative.split('/')) {
        when (segment) {
            "", "." -> Unit
            ".." -> if (segments.isEmpty()) return "" else segments.removeAt(segments.lastIndex)
            else -> segments += segment
        }
    }
    if (segments.isEmpty()) return ""
    return (if (shared) "shared://" else "") + segments.joinToString("/")
}

/** 给工具结果增加当前写操作的必要前提条件，并替换同一路径旧的写条件。 */
internal fun TaskContract.withWriteObservation(
    toolName: String,
    arguments: Map<String, Any>,
    result: Map<String, Any>,
    now: Long
): TaskContract {
    if (toolName !in WRITE_TOOLS) return this
    if (result["success"] != true) return this
    val rawPath = result["path"]?.toString()
        ?: arguments.agentWorkspacePath()
    val path = sanitizeTaskPath(rawPath)
    if (path.isBlank()) return this
    val removing = toolName in setOf("workspace_delete_file", "file_delete")
    val replacements = mutableListOf<TaskCondition>()
    val prefix = "write:${path}:"
    if (removing) {
        replacements += TaskCondition(
            id = "${prefix}absent",
            goalRevision = goalRevision,
            source = TaskConditionSources.REQUIRED_PREREQUISITE,
            verification = TaskVerificationKinds.FILE_ABSENT,
            summary = "删除目标文件：$path",
            parameters = mapOf("path" to path),
            updatedAt = now
        )
    } else {
        replacements += TaskCondition(
            id = "${prefix}readable",
            goalRevision = goalRevision,
            source = TaskConditionSources.REQUIRED_PREREQUISITE,
            verification = TaskVerificationKinds.FILE_READABLE,
            summary = "写入目标文件存在且可读：$path",
            parameters = mapOf("path" to path),
            updatedAt = now
        )
        if (path.substringAfterLast('.', "").equals("json", ignoreCase = true)) {
            replacements += TaskCondition(
                id = "${prefix}json",
                goalRevision = goalRevision,
                source = TaskConditionSources.REQUIRED_PREREQUISITE,
                verification = TaskVerificationKinds.FILE_JSON,
                summary = "写入目标文件可解析为 JSON：$path",
                parameters = mapOf("path" to path),
                updatedAt = now
            )
        }
        (result["size"] as? Number)?.toLong()?.takeIf { it >= 0 }?.let { size ->
            replacements += TaskCondition(
                id = "${prefix}size",
                goalRevision = goalRevision,
                source = TaskConditionSources.REQUIRED_PREREQUISITE,
                verification = TaskVerificationKinds.FILE_SIZE,
                summary = "写入目标文件大小符合工具回执：$path",
                parameters = mapOf("path" to path, "expectedBytes" to size.toString()),
                updatedAt = now
            )
        }
        val content = arguments["content"]
        val append = arguments["append"] == true
        if (!append && content is String && toolName in setOf("file_write", "workspace_create_file")) {
            replacements += TaskCondition(
                id = "${prefix}digest",
                goalRevision = goalRevision,
                source = TaskConditionSources.REQUIRED_PREREQUISITE,
                verification = TaskVerificationKinds.FILE_CONTENT_DIGEST,
                summary = "写入目标文件内容与本次写入一致：$path",
                parameters = mapOf(
                    "path" to path,
                    "expectedSha256" to sha256Hex(content)
                ),
                updatedAt = now
            )
        }
    }
    val retained = conditions.filterNot { condition ->
        condition.source == TaskConditionSources.REQUIRED_PREREQUISITE &&
            condition.parameters["path"] == path
    }
    return copy(conditions = retained + replacements, updatedAt = now)
}

private val WRITE_TOOLS = setOf(
    "file_write",
    "file_edit",
    "file_delete",
    "workspace_create_file",
    "workspace_edit_file",
    "workspace_delete_file"
)

internal fun sha256Hex(text: String): String = MessageDigest.getInstance("SHA-256")
    .digest(text.toByteArray(Charsets.UTF_8))
    .joinToString("") { "%02x".format(it) }

/**
 * M4 验收控制器：持有当前根任务的契约、条件验证、修复次数和未决操作拦截。
 */
class AgentTaskAcceptanceController(
    private val scope: AgentTaskScope,
    private val environment: TaskVerificationEnvironment,
    private val store: AgentTaskContractStore? = null,
    private val operationController: AgentOperationController? = null,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val maxRepairAttempts: Int = 2
) {
    private val verifier = TaskConditionVerifier(environment, nowMs)
    private var contract: TaskContract? = null
    private var repairAttempts: Int = 0
    private var lastPassedIds: Set<String> = emptySet()
    private var lastFailedIds: Set<String> = emptySet()
    private var lastEvidenceRefs: Set<String> = emptySet()
    private val observedEvidenceRefs: MutableSet<String> = mutableSetOf()
    private var lastVerdict: TaskVerdict? = null

    init {
        store?.load(scope.rootRunId)?.let { stored ->
            contract = stored.contract
            repairAttempts = stored.repairAttempts
        }
    }

    @Synchronized
    fun ensureContract(userRequest: String, goalRevision: Int = currentGoalRevision()) {
        if (contract != null) return
        val built = TaskContractBuilder.build(userRequest, goalRevision, nowMs())
        persist(built)
        contract = built
    }

    @Synchronized
    fun reviseGoal(userRequest: String, goalRevision: Int = currentGoalRevision() + 1): TaskContract {
        val requested = TaskContractBuilder.build(userRequest, goalRevision, nowMs())
        val replace = TaskContractBuilder.replacesGoal(userRequest)
        if (!replace && requested.conditions.isEmpty()) return contract ?: requested
        val prior = if (replace) emptyList() else contract?.conditions.orEmpty()
        val revised = requested.copy(
            conditions = (requested.conditions + prior)
                .distinctBy { it.verification to it.parameters["path"] }
                .mapIndexed { index, item ->
                    item.copy(id = "cond-$index-${item.verification}", goalRevision = goalRevision,
                        status = TaskConditionStatuses.PENDING, observed = null, evidenceRefs = emptyList())
                }
        )
        persist(revised)
        contract = revised
        lastPassedIds = emptySet()
        lastFailedIds = emptySet()
        lastEvidenceRefs = emptySet()
        observedEvidenceRefs.clear()
        lastVerdict = null
        return revised
    }

    @Synchronized
    fun observeToolResult(toolCall: Map<String, Any>, result: Map<String, Any>) {
        val toolName = (toolCall["name"] as? String).orEmpty()
        val arguments = (toolCall["arguments"] as? Map<*, *>)
            ?.entries
            ?.filter { it.key != null }
            ?.associate { it.key.toString() to (it.value ?: "") }
            .orEmpty()
        val updated = (contract ?: TaskContract(goalRevision = 0, createdAt = nowMs(), updatedAt = nowMs()))
            .withWriteObservation(toolName, arguments, result, nowMs())
        if (result["success"] == true) {
            // 只记录结果摘要作为有效证据；相同结果重复出现不算新进展，也不保存正文。
            val fingerprint = sha256Hex(
                result.filterKeys { it != "_image_urls" }.toSortedMap().toString()
            )
            observedEvidenceRefs += "tool:${toolName.ifBlank { "unknown" }}#${fingerprint.take(16)}"
        }
        if (updated !== contract) {
            persist(updated)
            contract = updated
        }
    }

    @Synchronized
    fun evaluate(): TaskVerdict {
        val current = contract ?: TaskContract(
            goalRevision = 0,
            createdAt = nowMs(),
            updatedAt = nowMs()
        )
        val evaluated = current.copy(
            conditions = current.conditions.map(verifier::verify),
            updatedAt = nowMs()
        )
        val unresolved = operationController?.unresolvedForTask()?.map { it.operationId }.orEmpty()
        val required = evaluated.requiredConditions()
        val failed = required.filter { it.status == TaskConditionStatuses.FAIL }.map { it.id }
        val unknown = required.filter { it.status == TaskConditionStatuses.UNKNOWN }.map { it.id }
        val passed = required.filter { it.status == TaskConditionStatuses.PASS }.map { it.id }
        val status = when {
            required.isEmpty() && unresolved.isNotEmpty() -> TaskVerdictStatuses.BLOCKED
            required.isEmpty() -> TaskVerdictStatuses.NOT_EVALUATED
            failed.isNotEmpty() -> TaskVerdictStatuses.FAILED
            unknown.isNotEmpty() -> TaskVerdictStatuses.UNKNOWN
            unresolved.isNotEmpty() -> TaskVerdictStatuses.BLOCKED
            else -> TaskVerdictStatuses.PASSED
        }
        val verdict = TaskVerdict(
            status = status,
            contract = evaluated,
            unresolvedOperationIds = unresolved,
            failedConditionIds = failed,
            unknownConditionIds = unknown,
            passedConditionIds = passed,
            completed = status == TaskVerdictStatuses.NOT_EVALUATED ||
                status == TaskVerdictStatuses.PASSED
        )
        persist(evaluated)
        contract = evaluated
        lastVerdict = verdict
        return verdict
    }

    @Synchronized
    fun tryConsumeRepairRound(): Boolean {
        if (repairAttempts >= maxRepairAttempts) return false
        val consumed = store?.tryConsumeRepair(
            scope.rootRunId,
            scope.generation,
            maxRepairAttempts,
            nowMs()
        ) ?: true
        if (!consumed) return false
        repairAttempts += 1
        return true
    }

    @Synchronized
    fun progressSnapshot(iteration: Int): TaskProgressSnapshot {
        val verdict = evaluate()
        val passed = verdict.passedConditionIds.toSet()
        val failed = verdict.failedConditionIds.toSet()
        val refs = verdict.contract.conditions
            .filter { it.status == TaskConditionStatuses.PASS }
            .flatMap { it.evidenceRefs }
            .toSet() + observedEvidenceRefs
        val snapshot = TaskProgressSnapshot(
            iteration = iteration,
            newPassedConditions = (passed - lastPassedIds).size,
            newEvidenceRefs = (refs - lastEvidenceRefs).size,
            resolvedErrors = (lastFailedIds - failed).size,
            remainingErrorSignature = failed.takeIf { it.isNotEmpty() }?.sorted()?.joinToString("|")
        )
        lastPassedIds = passed
        lastFailedIds = failed
        lastEvidenceRefs = refs
        return snapshot
    }

    @Synchronized
    fun repairFeedback(verdict: TaskVerdict): String {
        val details = verdict.contract.requiredConditions()
            .filter {
                it.status == TaskConditionStatuses.FAIL ||
                    it.status == TaskConditionStatuses.UNKNOWN
            }
            .take(6)
            .joinToString("\n") { "- ${it.summary}：${it.observed ?: it.status}" }
        return buildString {
            appendLine("验收未通过，请修正未完成项后再次确认（自动修复第 $repairAttempts/$maxRepairAttempts 轮）。")
            appendLine(details)
            append("只修复未通过项，不要重复已经成功的写操作；不要编造缺失的输入。")
        }
    }

    fun repairExhaustedMessage(verdict: TaskVerdict): String {
        val unfinished = verdict.failedConditionIds + verdict.unknownConditionIds
        return "自动修复 $maxRepairAttempts 轮后仍未通过验收，已保留进度并暂停。" +
            if (unfinished.isEmpty()) "" else "未完成项：${unfinished.joinToString("、")}。"
    }

    fun blockedMessage(verdict: TaskVerdict): String =
        "仍有 ${verdict.unresolvedOperationIds.size} 个未决写操作，无法确认任务完成；请先核查实际状态。"

    fun progressFeedback(action: ProgressAction): String = when (action) {
        ProgressAction.SUGGEST_STRATEGY ->
            "检测到连续多轮没有新的验收进展。请换一种策略，不要重复相同的读写，优先处理未通过项。"
        ProgressAction.REBUILD_CONTEXT ->
            "已重建任务上下文：请围绕当前目标、已尝试策略和未通过的验收项继续；不要重复已确认成功的写操作。"
        ProgressAction.PAUSE ->
            "任务持续没有新的验收进展，已保留进度并暂停。请先核查目标或补充必要信息后再继续。"
        ProgressAction.NONE -> ""
    }

    fun hasConditions(): Boolean = contract?.conditions?.isNotEmpty() == true

    fun currentContract(): TaskContract? = contract

    fun lastVerdict(): TaskVerdict? = lastVerdict

    /** 只返回结果摘要指纹，不返回工具输出正文；供子任务结构化结果引用证据。 */
    @Synchronized
    fun observedEvidenceRefs(): List<String> = observedEvidenceRefs.toList().takeLast(8)

    private fun currentGoalRevision(): Int = contract?.goalRevision ?: 0

    private fun persist(updated: TaskContract) {
        check(store?.save(scope.rootRunId, scope.generation, updated) != false) { "验收条件未保存，任务可能已切换代次" }
    }
}

data class AgentTaskScope(
    val sessionId: String,
    val rootRunId: String,
    val taskId: String,
    val generation: Int
)

data class StoredTaskContract(
    val contract: TaskContract,
    val repairAttempts: Int = 0
)

interface AgentTaskContractStore {
    fun load(rootRunId: String): StoredTaskContract?

    fun save(rootRunId: String, generation: Int, contract: TaskContract): Boolean

    fun tryConsumeRepair(
        rootRunId: String,
        generation: Int,
        maxRepairs: Int,
        now: Long
    ): Boolean
}

/** 进度监测动作：先提示换策略，下一窗口重建一次上下文，再次停滞则暂停。 */
enum class ProgressAction {
    NONE,
    SUGGEST_STRATEGY,
    REBUILD_CONTEXT,
    PAUSE
}

/**
 * 最近窗口内的无进展监测。
 *
 * 只把验收通过项、有效证据和错误消除算作进展；工具次数、文件时间戳不算。
 * 分页、等待已登记后台任务、长命令推进和用户授权直接暂停计数，避免误杀正常长任务。
 */
class ProgressMonitor(
    private val windowSize: Int = 6
) {
    private var noProgressRounds = 0
    private var stalledWindows = 0

    @Synchronized
    fun observe(snapshot: TaskProgressSnapshot): ProgressAction {
        if (snapshot.waitingForUser ||
            snapshot.awaitingBackgroundTask ||
            snapshot.longRunningOperation ||
            snapshot.paginationProgress
        ) {
            noProgressRounds = 0
            return ProgressAction.NONE
        }
        if (snapshot.hasProgress) {
            noProgressRounds = 0
            stalledWindows = 0
            return ProgressAction.NONE
        }
        noProgressRounds += 1
        if (noProgressRounds < windowSize) return ProgressAction.NONE
        noProgressRounds = 0
        stalledWindows += 1
        return when (stalledWindows) {
            1 -> ProgressAction.SUGGEST_STRATEGY
            2 -> ProgressAction.REBUILD_CONTEXT
            else -> ProgressAction.PAUSE
        }
    }

    @Synchronized
    fun reset() {
        noProgressRounds = 0
        stalledWindows = 0
    }
}
