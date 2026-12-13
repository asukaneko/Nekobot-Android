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
            write(filesDir, workspaceSetId, Index(owners = index.owners.filterKeys { it != sessionId }))
            owned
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
            val alreadyOwned = index.owners.values.flatten().toHashSet()
            if (!current.addAll(normalized.filterNot(alreadyOwned::contains))) return@synchronized
            write(
                filesDir,
                workspaceSetId,
                Index(owners = index.owners + (sessionId to current.toList()))
            )
        }
    }

    /** 删除或移动路径时，按文件原有的归属更新索引。 */
    fun forget(filesDir: File, workspaceSetId: String, path: String) =
        updatePaths(filesDir, workspaceSetId, path, null)

    fun rename(filesDir: File, workspaceSetId: String, fromPath: String, toPath: String) {
        val destination = WorkspaceSetMerge.normalizeRelative(toPath) ?: return
        updatePaths(filesDir, workspaceSetId, fromPath, destination)
    }

    private fun updatePaths(filesDir: File, workspaceSetId: String, fromPath: String, destination: String?) {
        val from = WorkspaceSetMerge.normalizeRelative(fromPath) ?: return
        synchronized(lock) {
            val index = read(filesDir, workspaceSetId)
            val owners = index.owners.mapValues { (_, paths) ->
                paths.mapNotNull { path ->
                    if (path == from || path.startsWith("$from/")) {
                        destination?.plus(path.removePrefix(from))
                    } else {
                        path
                    }
                }
            }
            if (owners != index.owners) write(filesDir, workspaceSetId, Index(owners = owners))
        }
    }

    fun ownedPaths(filesDir: File, workspaceSetId: String, sessionId: String): List<String> =
        synchronized(lock) {
            val owners = read(filesDir, workspaceSetId).owners
            owners[sessionId].orEmpty()
        }

    fun clearOwner(filesDir: File, workspaceSetId: String, sessionId: String) {
        takeOwned(filesDir, workspaceSetId, sessionId)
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
    fun forgetForRoot(workspaceRoot: File?, relativePath: String?) {
        val target = resolveRoot(workspaceRoot) ?: return
        val path = WorkspaceSetMerge.normalizeRelative(relativePath) ?: return
        forget(target.filesDir, target.workspaceSetId, path)
    }

    /** 从根目录推断归属并改名。 */
    fun renameForRoot(
        workspaceRoot: File?,
        fromPath: String?,
        toPath: String?
    ) {
        val target = resolveRoot(workspaceRoot) ?: return
        val from = WorkspaceSetMerge.normalizeRelative(fromPath) ?: return
        val to = WorkspaceSetMerge.normalizeRelative(toPath) ?: return
        rename(target.filesDir, target.workspaceSetId, from, to)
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

    fun indexDirectory(filesDir: File) = File(LocalWorkspaceStorage.workspaceSetBase(filesDir), META_DIR_NAME)

    private fun metaDirectory(filesDir: File): File? = runCatching {
        indexDirectory(filesDir)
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
            val parsed = gson.fromJson(file.readText(Charsets.UTF_8), Index::class.java) ?: Index()
            val pathsByOwner = parsed.owners.mapValues { (_, paths) ->
                paths.mapNotNull(WorkspaceSetMerge::normalizeRelative).distinct()
            }
            val ambiguous = pathsByOwner.values.flatten().groupingBy { it }.eachCount().filterValues { it > 1 }.keys
            Index(owners = pathsByOwner.mapValues { (_, paths) -> paths - ambiguous })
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
