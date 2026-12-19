package com.nekobot.app.data.local

import com.nekobot.app.data.model.ProjectFileVersion
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID

/**
 * 独立于工作区的不可变快照。每个版本一个文件，备份时沿用工作集元数据目录。
 * 仅保留最近 100 条、合计 32 MiB，单文件上限 4 MiB。大文件只记变更。
 */
internal object ProjectFileHistory {
    private const val MAX_BYTES = ProjectFileVersion.MAX_BYTES
    private const val TOTAL_BYTES = 32L * 1024 * 1024
    private const val MAX_VERSIONS = 100
    private const val MAGIC = 0x4E505631
    private val versionName = Regex("[a-f0-9-]{36}\\.rev")

    fun isVersionName(name: String) = versionName.matches(name)

    private fun directory(root: File): File {
        val base = requireNotNull(root.parentFile)
        require(base.name == LocalWorkspaceStorage.WORKSPACE_SET_DIR_NAME && !root.name.startsWith('.'))
        val filesDir = requireNotNull(base.parentFile).canonicalFile
        val directory = File(WorkspaceSetProvenance.indexDirectory(filesDir), root.name)
        require(directory.canonicalFile == directory.absoluteFile)
        return directory
    }

    private fun target(root: File, path: String): File {
        require(WorkspaceSetMerge.normalizeRelative(path) == path && ".git" !in path.split('/'))
        require(!LocalWorkspaceHistoryExporter.isSharedHistoryPath(path))
        // 允许系统存储根目录本身有别名，拒绝工作集及其内部的路径重定向。
        val base = requireNotNull(root.parentFile).canonicalFile
        val file = File(root, path)
        val expected = File(File(base, root.name), path)
        require(file.canonicalFile == expected && !Files.isSymbolicLink(file.toPath()))
        return file
    }

    private fun readHeader(file: File, input: DataInputStream): ProjectFileVersion {
        require(input.readInt() == MAGIC)
        val path = input.readUTF()
        val time = input.readLong()
        val size = input.readLong()
        require(size >= -1 && path.length <= 4096)
        return ProjectFileVersion(file.name, path, time, size.coerceAtLeast(0), size == -1L)
    }

    private fun readBytes(root: File, version: ProjectFileVersion): ByteArray {
        require(isVersionName(version.id) && !version.deleted && version.size <= MAX_BYTES)
        val file = File(directory(root), version.id)
        require(!Files.isSymbolicLink(file.toPath()))
        return DataInputStream(file.inputStream().buffered()).use { input ->
            require(readHeader(file, input) == version)
            val expected = ByteArray(32).also(input::readFully)
            val bytes = ByteArray(version.size.toInt()).also(input::readFully)
            require(input.read() == -1 && expected.contentEquals(digest(bytes)))
            bytes
        }
    }

    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)

    @Synchronized
    fun list(root: File): List<ProjectFileVersion> = directory(root).listFiles().orEmpty()
        .asSequence().filter { isVersionName(it.name) && !Files.isSymbolicLink(it.toPath()) && it.isFile }
        .mapNotNull { file ->
            runCatching {
                val version = DataInputStream(file.inputStream()).use { readHeader(file, it) }
                target(root, version.path)
                version
            }.getOrNull()
        }.sortedByDescending { it.time }.toList()

    /** 自动记录失败不阻断文件操作，恢复前的备份则必须写入成功。 */
    fun capture(root: File?, file: File, deleted: Boolean = false) {
        if (root?.parentFile?.name != LocalWorkspaceStorage.WORKSPACE_SET_DIR_NAME) return
        runCatching {
            if (deleted || file.isFile) save(root, file.relativeTo(root).invariantSeparatorsPath, deleted)
        }
    }

    /** 目录删除或移动时只遍历受影响的子树，跳过链接、历史副本与 Git 元数据。 */
    fun files(root: File?, from: File): List<File> {
        if (root?.parentFile?.name != LocalWorkspaceStorage.WORKSPACE_SET_DIR_NAME) return emptyList()
        if (from.isFile && !Files.isSymbolicLink(from.toPath())) return listOf(from)
        return from.walkTopDown().maxDepth(32).onEnter {
            !Files.isSymbolicLink(it.toPath()) && it.name != ".git" && it.name != LocalWorkspaceHistoryExporter.SHARED_HISTORY_DIR
        }.filter { !Files.isSymbolicLink(it.toPath()) && it.isFile }.take(MAX_VERSIONS).toList()
    }

    data class BeforeFile(val size: Long, val modified: Long, val content: ByteArray?)

    /** 命令写入路径事先未知，用有界缓冲留住被改写前的内容，只将实际变化的文件落盘。 */
    fun beforeCommand(root: File): Map<File, BeforeFile> {
        var remaining = 8L * 1024 * 1024
        return files(root, root).associateWith { file ->
            val size = file.length()
            val bytes = if (size <= minOf(remaining, MAX_BYTES)) {
                runCatching { readBounded(file, size) }.getOrNull()
            } else null
            remaining -= bytes?.size ?: 0
            BeforeFile(size, file.lastModified(), bytes)
        }
    }

    fun afterCommand(root: File, before: Map<File, BeforeFile>) {
        before.forEach { (file, old) ->
            runCatching {
                val path = file.relativeTo(root).invariantSeparatorsPath
                val current = target(root, path)
                if (current.isFile && current.length() == old.size) {
                    if (old.content == null && current.lastModified() == old.modified) return@forEach
                    if (old.content != null && readBounded(current, old.size).contentEquals(old.content)) return@forEach
                }
                if (old.content != null) save(root, path, deleted = false, prior = old.content)
                capture(root, file, deleted = !file.exists())
            }
        }
        files(root, root).filterNot(before::containsKey).forEach { capture(root, it) }
    }

    private fun readBounded(file: File, size: Long): ByteArray {
        require(size in 0..MAX_BYTES && !Files.isSymbolicLink(file.toPath()))
        return DataInputStream(file.inputStream()).use { input ->
            val data = ByteArray(size.toInt())
            input.readFully(data)
            check(input.read() == -1)
            data
        }
    }

    @Synchronized
    private fun save(root: File, path: String, deleted: Boolean, prior: ByteArray? = null) {
        val file = target(root, path)
        val size = prior?.size?.toLong() ?: if (deleted) -1L else file.length()
        if (!deleted && prior == null) require(file.isFile)
        val bytes = prior ?: if (size in 0..MAX_BYTES) readBounded(file, size) else null
        val history = list(root)
        val latest = history.firstOrNull { it.path == path }
        if (latest != null && latest.deleted == deleted && latest.size == size.coerceAtLeast(0)) {
            if (deleted || (bytes != null && runCatching { readBytes(root, latest).contentEquals(bytes) }.getOrDefault(false))) return
        }
        val directory = directory(root)
        check(directory.isDirectory || directory.mkdirs())
        val time = maxOf(System.currentTimeMillis(), (history.firstOrNull()?.time ?: 0L) + 1)
        val temp = File.createTempFile("version-", ".tmp", directory)
        try {
            DataOutputStream(temp.outputStream().buffered()).use { output ->
                output.writeInt(MAGIC)
                output.writeUTF(path)
                output.writeLong(time)
                output.writeLong(size)
                if (bytes != null) {
                    output.write(digest(bytes))
                    output.write(bytes)
                }
            }
            check(temp.renameTo(File(directory, "${UUID.randomUUID()}.rev")))
        } finally {
            temp.delete()
        }
        var total = bytes?.size?.toLong() ?: 0L
        history.forEachIndexed { index, item ->
            val old = File(directory, item.id)
            total += old.length()
            if (index >= MAX_VERSIONS - 1 || total > TOTAL_BYTES) old.delete()
        }
    }

    @Synchronized
    fun restore(root: File, versionId: String) {
        val version = requireNotNull(list(root).firstOrNull { it.id == versionId })
        val bytes = readBytes(root, version)
        val file = target(root, version.path)
        if (file.exists()) {
            require(file.isFile && file.length() <= MAX_BYTES)
            save(root, version.path, deleted = false)
        }
        val parent = requireNotNull(file.parentFile)
        check(parent.isDirectory || parent.mkdirs())
        val temp = File.createTempFile(".restore-", ".tmp", parent)
        try {
            temp.writeBytes(bytes)
            target(root, version.path)
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
        capture(root, file)
    }

    @Synchronized
    fun clear(root: File) {
        runCatching { deleteTreeWithoutFollowingLinks(directory(root)) }
    }
}
