package com.nekobot.app.data.local.ai

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import com.nekobot.app.data.local.db.LocalAgentEventEntity
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/** 新存储格式标记；旧任务为 0，缺失信息按未知处理。 */
internal object AgentHarnessStorageFormat {
    const val LEGACY = 0
    const val CURRENT = 1
}

/** 事件类型常量，避免 UI、恢复和评测各自写字符串。 */
internal object AgentEventTypes {
    const val RUN_STARTED = "run_started"
    const val RUN_RESUMED = "run_resumed"
    const val RUN_FINISHED = "run_finished"
    const val TOOL_CALL = "tool_call"
    const val TOOL_RESULT = "tool_result"
    const val CONTEXT_TRIMMED = "context_trimmed"
    const val EVIDENCE_EXPIRED = "evidence_expired"
    const val SUBAGENT_STARTED = "subagent_started"
    const val SUBAGENT_FINISHED = "subagent_finished"
    const val OPERATION_PREPARED = "operation_prepared"
    const val OPERATION_DISPATCHED = "operation_dispatched"
    const val OPERATION_SETTLED = "operation_settled"
    const val OPERATION_UNKNOWN = "operation_unknown"
    const val OPERATION_DECISION = "operation_decision"
}

/** 单条事件摘要的 UTF-8 字节上限（计划书建议 8 KiB）。 */
internal const val MAX_AGENT_EVENT_SUMMARY_BYTES = 8 * 1024
internal const val MAX_AGENT_EVENT_PREVIEW_CHARS = 512

/** 单任务与单档案的证据上限，以及已结束任务的普通证据保留时长。 */
internal const val MAX_AGENT_TASK_EVIDENCE_BYTES = 10L * 1024L * 1024L
internal const val MAX_AGENT_PROFILE_EVIDENCE_BYTES = 100L * 1024L * 1024L
internal const val AGENT_EVIDENCE_RETENTION_MS = 7L * 24L * 60L * 60L * 1000L
internal const val AGENT_EVIDENCE_PAGE_BYTES = 4 * 1024
internal const val AGENT_EVIDENCE_MIN_STORE_BYTES = 8 * 1024

/**
 * 事件/证据脱敏与体积约束。
 *
 * - 凭据字段与常见展示形式一律替换为占位；
 * - 常见私有绝对路径只保留占位，不进入事件摘要、证据索引或证据正文；
 * - 摘要先截取预览再按 UTF-8 字节截断，避免截断半个多字节字符。
 */
internal object AgentEventPayloadSanitizer {
    private val gson = Gson()
    private val sensitiveKey = Regex(
        "(?i)^(api[_-]?key|access[_-]?token|refresh[_-]?token|auth[_-]?token|secret|password|passwd|authorization|token)$"
    )
    private val credentialAssignment = Regex(
        "(?i)(api[_-]?key|access[_-]?token|refresh[_-]?token|auth[_-]?token|secret|password|passwd|authorization|token)\\s*[:=]\\s*([^\\s,;]+)"
    )
    private val bearer = Regex("(?i)(bearer\\s+)[A-Za-z0-9._~+/=-]+")
    private val privateAbsolutePath = Regex(
        "(?i)(?:/Users/|/home/|/storage/emulated/0/)[^\\s\"'<>]+|[A-Za-z]:\\\\Users\\\\[^\\s\"'<>]+"
    )

    fun sanitizeText(raw: String): String {
        if (raw.isEmpty()) return raw
        val fromJson = runCatching {
            val parsed = JsonParser.parseString(raw)
            val redacted = redactJson(parsed)
            if (redacted == parsed) raw else gson.toJson(redacted)
        }.getOrNull()
        val base = fromJson ?: raw
        return base
            .replace(bearer, "$1[已隐藏]")
            .replace(credentialAssignment, "$1=[已隐藏]")
            .replace(privateAbsolutePath, "[私有路径已隐藏]")
    }

    private fun redactJson(element: JsonElement): JsonElement = when {
        element.isJsonObject -> JsonObject().apply {
            element.asJsonObject.entrySet().forEach { (key, value) ->
                add(key, if (sensitiveKey.matches(key)) JsonPrimitive("[已隐藏]") else redactJson(value))
            }
        }
        element.isJsonArray -> JsonArray().apply {
            element.asJsonArray.forEach { add(redactJson(it)) }
        }
        else -> element
    }

    fun summary(raw: String): String {
        val sanitized = sanitizeText(raw)
        val preview = sanitized.take(MAX_AGENT_EVENT_PREVIEW_CHARS)
        return truncateUtf8(preview, MAX_AGENT_EVENT_SUMMARY_BYTES)
    }

    fun truncateUtf8(text: String, maxBytes: Int): String {
        if (maxBytes <= 0) return ""
        val bytes = text.toByteArray(Charsets.UTF_8)
        if (bytes.size <= maxBytes) return text
        var end = maxBytes
        while (end > 0 && (bytes[end].toInt() and 0xC0) == 0x80) end -= 1
        return String(bytes, 0, end, Charsets.UTF_8)
    }
}

/** 事件写入前的统一加工；[append] 负责分配序号并按根任务代次校验。 */
internal class AgentEventLog(
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val append: (LocalAgentEventEntity) -> Boolean
) {
    fun append(
        rootRunId: String,
        sessionId: String,
        taskId: String?,
        generation: Int,
        type: String,
        operationId: String? = null,
        summary: String,
        evidenceRefs: List<String> = emptyList()
    ): Boolean = append(
        LocalAgentEventEntity(
            rootRunId = rootRunId,
            sequence = 0,
            sessionId = sessionId,
            taskId = taskId,
            generation = generation,
            type = type,
            operationId = operationId,
            summary = AgentEventPayloadSanitizer.summary(summary),
            evidenceRefsJson = gson.toJson(evidenceRefs),
            createdAt = nowMs()
        )
    )

    private companion object {
        val gson = Gson()
    }
}

/** 证据索引（不含正文）。生产实现写入 Room，离线测试使用内存实现。 */
internal interface AgentEvidenceIndex {
    fun get(evidenceId: String): AgentEvidenceRecord?
    fun forOperation(rootRunId: String, operationId: String): AgentEvidenceRecord?
    fun all(): List<AgentEvidenceRecord>
    fun upsert(record: AgentEvidenceRecord)
    fun markUnavailable(evidenceId: String, updatedAt: Long)
    fun expireRoot(rootRunId: String, expiresAt: Long, updatedAt: Long)
    fun delete(evidenceId: String): Boolean
}

internal data class AgentEvidenceRecord(
    val evidenceId: String,
    val profileId: String,
    val rootRunId: String,
    val sessionId: String,
    val taskId: String,
    val operationId: String?,
    val sourceVersion: String,
    val mimeType: String,
    val sizeBytes: Long,
    val expiresAt: Long?,
    val available: Boolean,
    val storageKey: String,
    val summary: String,
    val createdAt: Long,
    val updatedAt: Long
)

internal class InMemoryAgentEvidenceIndex : AgentEvidenceIndex {
    private val records = LinkedHashMap<String, AgentEvidenceRecord>()

    override fun get(evidenceId: String): AgentEvidenceRecord? = records[evidenceId]

    override fun forOperation(rootRunId: String, operationId: String): AgentEvidenceRecord? =
        records.values.lastOrNull { it.rootRunId == rootRunId && it.operationId == operationId }

    override fun all(): List<AgentEvidenceRecord> = records.values.toList()

    override fun upsert(record: AgentEvidenceRecord) {
        records[record.evidenceId] = record
    }

    override fun markUnavailable(evidenceId: String, updatedAt: Long) {
        records[evidenceId]?.let { records[evidenceId] = it.copy(available = false, updatedAt = updatedAt) }
    }

    override fun expireRoot(rootRunId: String, expiresAt: Long, updatedAt: Long) {
        records.replaceAll { _, record ->
            if (record.rootRunId == rootRunId && record.expiresAt == null) {
                record.copy(expiresAt = expiresAt, updatedAt = updatedAt)
            } else record
        }
    }

    override fun delete(evidenceId: String): Boolean = records.remove(evidenceId) != null
}

internal data class AgentEvidenceAccess(
    val profileId: String,
    val sessionId: String,
    val rootRunId: String,
    val taskId: String? = null,
    /** 当前用户是否仍授权读取该任务的证据。 */
    val authorized: Boolean = true
)

internal sealed interface AgentEvidenceReadResult {
    data class Available(
        val record: AgentEvidenceRecord,
        val text: String,
        val offset: Int,
        val nextOffset: Int?,
        val totalBytes: Int
    ) : AgentEvidenceReadResult

    data class Expired(val evidenceId: String) : AgentEvidenceReadResult
    data class NotFound(val evidenceId: String) : AgentEvidenceReadResult
    data class Denied(val evidenceId: String) : AgentEvidenceReadResult
}

internal sealed interface AgentEvidenceWriteResult {
    data class Stored(val record: AgentEvidenceRecord) : AgentEvidenceWriteResult
    data object TaskQuotaExceeded : AgentEvidenceWriteResult
    data object ProfileQuotaExceeded : AgentEvidenceWriteResult
    data class Failed(val reason: String) : AgentEvidenceWriteResult
}

/**
 * 应用私有目录中的证据存储。
 *
 * - 正文先写临时文件并 fsync，再原子替换到最终位置，最后提交索引；
 * - 索引只存相对 storageKey，不存绝对私有路径；
 * - 读取同时校验档案、会话、根任务、任务、可用性和当前授权；
 * - 文件缺失或过期明确返回 [AgentEvidenceReadResult.Expired]，不能据此判定任务通过。
 */
internal class AgentEvidenceStore(
    private val rootDir: File,
    private val profileId: String,
    private val index: AgentEvidenceIndex,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
    private val taskMaxBytes: Long = MAX_AGENT_TASK_EVIDENCE_BYTES,
    private val profileMaxBytes: Long = MAX_AGENT_PROFILE_EVIDENCE_BYTES
) {
    // 同一档案的不同会话共用配额和目录，提交索引前不得清理已发布的文件。
    private companion object {
        val profileLocks = java.util.concurrent.ConcurrentHashMap<String, Any>()
    }
    private val profileLock = profileLocks.computeIfAbsent(profileId) { Any() }

    fun write(
        rootRunId: String,
        sessionId: String,
        taskId: String,
        operationId: String?,
        rawContent: String,
        mimeType: String = "text/plain; charset=utf-8",
        sourceVersion: String = "1"
    ): AgentEvidenceWriteResult = synchronized(profileLock) {
        val content = AgentEventPayloadSanitizer.sanitizeText(rawContent)
        val bytes = content.toByteArray(Charsets.UTF_8)
        val limitError = quotaError(taskId, bytes.size.toLong())
        if (limitError != null) return limitError
        val now = nowMs()
        var evidenceId = idGenerator()
        var attempts = 0
        while (index.get(evidenceId) != null && attempts < 4) {
            attempts += 1
            evidenceId = idGenerator()
        }
        if (index.get(evidenceId) != null) return AgentEvidenceWriteResult.Failed("证据编号冲突")
        val storageKey = "$rootRunId/$evidenceId.bin"
        val target = resolveFile(storageKey) ?: return AgentEvidenceWriteResult.Failed("无效的存储位置")
        val temp = File(target.parentFile, ".$evidenceId.tmp")
        return try {
            target.parentFile?.mkdirs()
            FileOutputStream(temp).use { output ->
                output.write(bytes)
                output.flush()
                output.fd.sync()
            }
            atomicReplace(temp, target)
            val record = AgentEvidenceRecord(
                evidenceId = evidenceId,
                profileId = profileId,
                rootRunId = rootRunId,
                sessionId = sessionId,
                taskId = taskId,
                operationId = operationId,
                sourceVersion = sourceVersion,
                mimeType = mimeType,
                sizeBytes = bytes.size.toLong(),
                expiresAt = null,
                available = true,
                storageKey = storageKey,
                summary = AgentEventPayloadSanitizer.summary(content),
                createdAt = now,
                updatedAt = now
            )
            index.upsert(record)
            AgentEvidenceWriteResult.Stored(record)
        } catch (error: Exception) {
            runCatching { temp.delete() }
            runCatching { target.delete() }
            AgentEvidenceWriteResult.Failed(error.message ?: "证据写入失败")
        }
    }

    private fun quotaError(taskId: String, incomingBytes: Long): AgentEvidenceWriteResult? {
        val now = nowMs()
        val live = index.all().filter {
            it.profileId == profileId && it.available && (it.expiresAt == null || it.expiresAt > now)
        }
        val taskBytes = live.filter { it.taskId == taskId }.sumOf { it.sizeBytes }
        if (taskBytes + incomingBytes > taskMaxBytes) return AgentEvidenceWriteResult.TaskQuotaExceeded
        if (live.sumOf { it.sizeBytes } + incomingBytes > profileMaxBytes) {
            return AgentEvidenceWriteResult.ProfileQuotaExceeded
        }
        return null
    }

    fun readPage(id: String, access: AgentEvidenceAccess, offset: Int): Map<String, Any> {
        return when (val page = read(id, access, offset)) {
            is AgentEvidenceReadResult.Available -> buildMap {
                put("success", true)
                put("content", page.text)
                put("offset", page.offset)
                put("total_bytes", page.totalBytes)
                page.nextOffset?.let { put("next_offset", it) }
            }
            is AgentEvidenceReadResult.Expired -> mapOf("success" to false, "error" to "证据已过期")
            else -> mapOf("success" to false, "error" to "证据不可用")
        }
    }

    fun read(
        evidenceId: String,
        access: AgentEvidenceAccess,
        offset: Int = 0,
        maxBytes: Int = AGENT_EVIDENCE_PAGE_BYTES
    ): AgentEvidenceReadResult {
        val record = index.get(evidenceId) ?: return AgentEvidenceReadResult.NotFound(evidenceId)
        // 跨档案、跨会话、跨根任务或跨任务都按不存在处理，避免泄露其它任务的引用。
        if (record.profileId != access.profileId ||
            record.sessionId != access.sessionId ||
            record.rootRunId != access.rootRunId ||
            (access.taskId != null && record.taskId != access.taskId)
        ) {
            return AgentEvidenceReadResult.NotFound(evidenceId)
        }
        if (!access.authorized) return AgentEvidenceReadResult.Denied(evidenceId)
        val now = nowMs()
        if (!record.available || (record.expiresAt != null && record.expiresAt <= now)) {
            index.markUnavailable(evidenceId, now)
            return AgentEvidenceReadResult.Expired(evidenceId)
        }
        val file = resolveFile(record.storageKey)
        if (file == null || !file.isFile) {
            index.markUnavailable(evidenceId, now)
            return AgentEvidenceReadResult.Expired(evidenceId)
        }
        val bytes = runCatching { file.readBytes() }.getOrNull()
            ?: run { index.markUnavailable(evidenceId, now); return AgentEvidenceReadResult.Expired(evidenceId) }
        if (bytes.size.toLong() != record.sizeBytes) {
            index.markUnavailable(evidenceId, now)
            return AgentEvidenceReadResult.Expired(evidenceId)
        }
        val start = offset.coerceIn(0, bytes.size)
        var end = (start + maxBytes.coerceAtLeast(1)).coerceAtMost(bytes.size)
        // 结束位置若落在多字节字符中间，回退到该字符起点。
        while (end < bytes.size && end > start && (bytes[end].toInt() and 0xC0) == 0x80) end -= 1
        if (end == start && start < bytes.size && bytes.size - start >= 4) {
            // 极端情况下 maxBytes 小于一个字符；至少返回一个完整字符，避免死循环。
            end = (start + 4).coerceAtMost(bytes.size)
        }
        val text = String(bytes, start, end - start, Charsets.UTF_8)
        return AgentEvidenceReadResult.Available(
            record = record,
            text = text,
            offset = start,
            nextOffset = end.takeIf { it < bytes.size },
            totalBytes = bytes.size
        )
    }

    fun expireRoot(rootRunId: String, now: Long = nowMs()): Int {
        val expiresAt = now + AGENT_EVIDENCE_RETENTION_MS
        index.expireRoot(rootRunId, expiresAt, now)
        return index.all().count { it.rootRunId == rootRunId && it.expiresAt == expiresAt }
    }

    /** 清理过期证据的文件并标记索引不可用；索引保留以便明确返回“证据已过期”。 */
    fun cleanupExpired(now: Long = nowMs()): Int = synchronized(profileLock) {
        var cleaned = 0
        index.all().forEach { record ->
            if (record.available && record.expiresAt != null && record.expiresAt <= now) {
                resolveFile(record.storageKey)?.delete()
                index.markUnavailable(record.evidenceId, now)
                cleaned += 1
            }
        }
        return cleaned
    }

    /** 删除没有索引引用的孤立文件（包括已中断截断留下的临时文件）。 */
    fun cleanupOrphans(): Int = synchronized(profileLock) {
        val referenced = index.all().filter { it.profileId == profileId && it.available }
            .map { it.storageKey }.toSet()
        val profileDir = File(rootDir, safeSegment(profileId))
        if (!profileDir.isDirectory) return 0
        var removed = 0
        profileDir.walkBottomUp().forEach { file ->
            if (file == profileDir) return@forEach
            if (file.isDirectory) {
                if (file.list()?.isEmpty() == true) file.delete()
                return@forEach
            }
            val relative = file.relativeTo(profileDir).invariantSeparatorsPath
            if (relative.startsWith(".") || relative !in referenced) {
                if (file.delete()) removed += 1
            }
        }
        return removed
    }

    private fun resolveFile(storageKey: String): File? {
        if (storageKey.isBlank() || storageKey.contains("..") || storageKey.startsWith("/") || storageKey.contains('\\')) {
            return null
        }
        val base = File(rootDir, safeSegment(profileId)).canonicalFile
        val target = File(base, storageKey).canonicalFile
        return target.takeIf { it.path.startsWith(base.path + File.separator) }
    }

    private fun safeSegment(value: String): String =
        value.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "profile" }

    private fun atomicReplace(temp: File, target: File) {
        try {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
}
