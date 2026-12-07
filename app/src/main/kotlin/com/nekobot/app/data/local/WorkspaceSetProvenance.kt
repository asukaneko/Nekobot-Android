package com.nekobot.app.data.local

import com.google.gson.Gson
import java.io.File

/**
 * 工作集内文件的来源索引：哪个会话把哪个文件带进了工作集。
 *
 * 目的：会话离开 / 换到别的工作集时，**只带走属于它自己的文件**，
 * 不会把其他会话共享的文件一起搬走。
 *
 * 索引位置：`filesDir/worksets/.meta/<工作集 id>.json`（不在共享目录里，用户看不到），
 * 结构 `{"version":1,"owners":{"会话 id":["相对路径", ...]}}`。
 *
 * 归属规则：
 * - 会话把自己的工作区合并进工作集时，记录它带来的每个文件；
 * - 会话在工作集里新建 / 上传文件时追加记录（写入入口调用 [recordForRoot]）；
 * - 删除 / 改名 / 移动时同步维护（[forgetForRoot] / [renameForRoot]）；
 * - 归属不明（例如沙箱命令行写入）的文件视为工作集共有，永不随会话搬走。
 */
internal object WorkspaceSetProvenance {

    private const val META_DIR_NAME = ".meta"
    private const val INDEX_VERSION = 1

    private val gson = Gson()
    private val lock = Any()

    /** 索引文件内容。 */
    private data class Index(
        val version: Int = INDEX_VERSION,
        val owners: Map<String, List<String>> = emptyMap()
    )

    /**
     * 会话退出工作集：取出并清除它名下的全部路径。
     *
     * @return 归属该会话的文件相对路径（可能包含已被删除的旧条目，调用方需自行忽略不存在的）
     */
    fun takeOwned(filesDir: File, workspaceSetId: String, sessionId: String): List<String> =
        synchronized(lock) {
            val index = read(filesDir, workspaceSetId)
            val owned = index.owners[sessionId].orEmpty().toList()
            if (owned.isEmpty()) return@synchronized emptyList()
            val remaining = index.owners.filterKeys { it != sessionId }
            write(filesDir, workspaceSetId, Index(owners = remaining))
            owned.mapNotNull(WorkspaceSetMerge::normalizeRelative).distinct()
        }

    /** 记录若干文件属于该会话。 */
    fun record(
        filesDir: File,
        workspaceSetId: String,
        sessionId: String,
        paths: Collection<String>
    ) {
        val normalized = paths.mapNotNull(WorkspaceSetMerge::normalizeRelative).distinct()
        if (normalized.isEmpty()) return
        synchronized(lock) {
            val index = read(filesDir, workspaceSetId)
            val current = index.owners[sessionId].orEmpty().toMutableSet()
            if (!current.addAll(normalized)) return@synchronized
            write(
                filesDir,
                workspaceSetId,
                Index(owners = index.owners + (sessionId to current.toList()))
            )
        }
    }

    /** 删除一条归属（文件被删除时）。 */
    fun forget(filesDir: File, workspaceSetId: String, sessionId: String, path: String) {
        val normalized = WorkspaceSetMerge.normalizeRelative(path) ?: return
        synchronized(lock) {
            val index = read(filesDir, workspaceSetId)
            val current = index.owners[sessionId]?.toMutableSet() ?: return@synchronized
            if (!current.remove(normalized)) return@synchronized
            write(
                filesDir,
                workspaceSetId,
                Index(owners = index.owners + (sessionId to current.toList()))
            )
        }
    }

    /** 文件/文件夹被改名或移动：把归属从旧路径改到新路径（含其子路径）。 */
    fun rename(
        filesDir: File,
        workspaceSetId: String,
        sessionId: String,
        fromPath: String,
        toPath: String
    ) {
        val from = WorkspaceSetMerge.normalizeRelative(fromPath) ?: return
        val to = WorkspaceSetMerge.normalizeRelative(toPath) ?: return
        synchronized(lock) {
            val index = read(filesDir, workspaceSetId)
            val current = index.owners[sessionId]?.toMutableSet() ?: return@synchronized
            val affected = current.filter { it == from || it.startsWith("$from/") }
            if (affected.isEmpty()) return@synchronized
            current.removeAll(affected.toSet())
            affected.forEach { path ->
                val suffix = path.removePrefix(from)
                current += to + suffix
            }
            write(
                filesDir,
                workspaceSetId,
                Index(owners = index.owners + (sessionId to current.toList()))
            )
        }
    }

    /** 会话被删除：丢掉它名下的归属记录（文件本身留在工作集里，视为共有）。 */
    fun forgetSession(filesDir: File, sessionId: String) {
        val metaDir = metaDirectory(filesDir) ?: return
        val files = metaDir.listFiles() ?: return
        files.forEach { file ->
            if (file.isFile && file.extension == "json") {
                synchronized(lock) {
                    val index = readFile(file)
                    if (index.owners.containsKey(sessionId)) {
                        writeFile(file, Index(owners = index.owners.filterKeys { it != sessionId }))
                    }
                }
            }
        }
    }

    /** 删除整个工作集的索引（工作集被删除时）。 */
    fun deleteIndex(filesDir: File, workspaceSetId: String) {
        synchronized(lock) {
            runCatching { indexFile(filesDir, workspaceSetId)?.delete() }
        }
    }

    // ==================== 按工作区根目录（写入口直接调用） ====================

    /**
     * 从会话工作区根目录推断归属并记录：根目录不在工作集下时什么都不做。
     *
     * 这样上传、新建文件夹、Agent 写文件等入口不用关心工作集细节。
     */
    fun recordForRoot(workspaceRoot: File?, sessionId: String, relativePath: String?) {
        val target = resolveRoot(workspaceRoot) ?: return
        val path = WorkspaceSetMerge.normalizeRelative(relativePath) ?: return
        record(target.filesDir, target.workspaceSetId, sessionId, listOf(path))
    }

    /** 从根目录推断归属并删除记录。 */
    fun forgetForRoot(workspaceRoot: File?, sessionId: String, relativePath: String?) {
        val target = resolveRoot(workspaceRoot) ?: return
        val path = WorkspaceSetMerge.normalizeRelative(relativePath) ?: return
        forget(target.filesDir, target.workspaceSetId, sessionId, path)
    }

    /** 从根目录推断归属并改名。 */
    fun renameForRoot(
        workspaceRoot: File?,
        sessionId: String,
        fromPath: String?,
        toPath: String?
    ) {
        val target = resolveRoot(workspaceRoot) ?: return
        val from = WorkspaceSetMerge.normalizeRelative(fromPath) ?: return
        val to = WorkspaceSetMerge.normalizeRelative(toPath) ?: return
        rename(target.filesDir, target.workspaceSetId, sessionId, from, to)
    }

    private data class ResolvedRoot(val filesDir: File, val workspaceSetId: String)

    private fun resolveRoot(workspaceRoot: File?): ResolvedRoot? {
        val root = runCatching { workspaceRoot?.canonicalFile }.getOrNull() ?: return null
        val base = root.parentFile?.canonicalFile ?: return null
        if (base.name != LocalWorkspaceStorage.WORKSPACE_SET_DIR_NAME) return null
        val filesDir = base.parentFile?.canonicalFile ?: return null
        return ResolvedRoot(filesDir, root.name)
    }

    // ==================== 索引读写 ====================

    private fun metaDirectory(filesDir: File): File? = runCatching {
        File(LocalWorkspaceStorage.workspaceSetBase(filesDir).canonicalFile, META_DIR_NAME)
            .canonicalFile
            .also { it.mkdirs() }
    }.getOrNull()

    private fun indexFile(filesDir: File, workspaceSetId: String): File? {
        val id = WorkspaceSetMerge.normalizeRelative(workspaceSetId) ?: return null
        if (id.contains('/')) return null
        val dir = metaDirectory(filesDir) ?: return null
        return File(dir, "$id.json")
    }

    private fun read(filesDir: File, workspaceSetId: String): Index =
        indexFile(filesDir, workspaceSetId)?.let(::readFile) ?: Index()

    private fun readFile(file: File): Index {
        if (!file.isFile) return Index()
        return runCatching {
            gson.fromJson(file.readText(Charsets.UTF_8), Index::class.java) ?: Index()
        }.getOrDefault(Index())
    }

    private fun write(filesDir: File, workspaceSetId: String, index: Index) {
        val file = indexFile(filesDir, workspaceSetId) ?: return
        writeFile(file, index)
    }

    private fun writeFile(file: File, index: Index) {
        runCatching {
            val trimmed = Index(
                version = INDEX_VERSION,
                owners = index.owners
                    .filterValues { it.isNotEmpty() }
                    .mapValues { (_, paths) -> paths.distinct().sorted() }
            )
            val temp = File(file.parentFile, "${file.name}.tmp")
            temp.writeText(gson.toJson(trimmed), Charsets.UTF_8)
            if (!temp.renameTo(file)) {
                file.writeText(gson.toJson(trimmed), Charsets.UTF_8)
                temp.delete()
            }
        }
    }
}
