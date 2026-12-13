package com.nekobot.app.data.local

import java.io.File
import java.nio.file.Files

/** 工作集文件合并。同名文件保留两份，复制完成后才允许清理原件。 */
internal object WorkspaceSetMerge {
    internal class CopyBatch {
        private data class Copy(val source: File, val target: File, val size: Long, val modifiedAt: Long)

        private val copies = mutableListOf<Copy>()
        private val createdDirectories = mutableListOf<File>()

        fun copyInto(source: File, target: File, exclude: (String) -> Boolean = { false }): List<String> {
            val (from, to) = checkedRoots(source, target)
            val start = copies.size
            fun visit(directory: File) {
                val entries = checkNotNull(directory.listFiles()) { "无法读取工作区目录：${directory.name}" }
                for (item in entries) {
                    val relative = item.relativeTo(from).invariantSeparatorsPath
                    if (exclude(relative)) continue
                    check(!Files.isSymbolicLink(item.toPath())) { "无法迁移工作区链接：${item.name}" }
                    if (item.isDirectory) {
                        ensureDirectory(to, relative)
                        visit(item)
                    } else {
                        copyFile(item, to, relative)
                    }
                }
            }
            visit(from)
            return relativeTargets(start, to)
        }

        fun copyPaths(source: File, target: File, paths: Collection<String>): List<String> {
            val (from, to) = checkedRoots(source, target)
            val start = copies.size
            for (path in paths) {
                val relative = normalizeRelative(path) ?: continue
                val item = File(from, relative)
                if (!item.exists()) continue
                check(item.canonicalFile == item && !Files.isSymbolicLink(item.toPath())) { "无法迁移工作区链接：${item.name}" }
                if (item.isFile) copyFile(item, to, relative)
            }
            return relativeTargets(start, to)
        }

        private fun checkedRoots(source: File, target: File): Pair<File, File> {
            val from = source.canonicalFile
            val to = target.canonicalFile
            check(from.isDirectory && to.isDirectory && from != to) { "工作区目录不可用" }
            check(!to.path.startsWith(from.path + File.separator) && !from.path.startsWith(to.path + File.separator)) {
                "工作区目录重叠"
            }
            return from to to
        }

        private fun ensureDirectory(root: File, relative: String): File {
            var directory = root
            for (name in relative.split('/').filter(String::isNotEmpty)) {
                directory = File(directory, name)
                check(!Files.isSymbolicLink(directory.toPath())) { "目标目录是链接：$name" }
                if (directory.mkdir()) createdDirectories += directory
                check(directory.isDirectory) { "目标位置不是目录：$name" }
            }
            return directory
        }

        private fun copyFile(source: File, target: File, relative: String) {
            check(source.isFile) { "工作区文件不可用：${source.name}" }
            val directory = ensureDirectory(target, relative.substringBeforeLast('/', ""))
            val candidate = File(directory, source.name)
            val destination = if (candidate.exists() || Files.isSymbolicLink(candidate.toPath())) {
                uniqueFile(directory, source.name)
            } else candidate
            val size = source.length()
            val modifiedAt = source.lastModified()
            // 先写临时文件，避免半写入的目标被误认为已复制成功。
            val temporary = File.createTempFile(".workset-", ".tmp", directory)
            try {
                Files.copy(source.toPath(), temporary.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                check(source.length() == size && source.lastModified() == modifiedAt && temporary.length() == size) {
                    "复制期间工作区文件发生变化：${source.name}"
                }
                Files.move(temporary.toPath(), destination.toPath())
                copies += Copy(source, destination, size, modifiedAt)
            } finally {
                temporary.delete()
            }
        }

        private fun relativeTargets(start: Int, root: File) =
            copies.drop(start).map { it.target.relativeTo(root).invariantSeparatorsPath }

        fun rollback() {
            copies.asReversed().forEach { it.target.delete() }
            createdDirectories.asReversed().forEach { it.delete() }
        }

        fun verifyCopies() {
            check(copies.all { it.stillMatches() }) { "复制期间工作区文件发生变化，请重试" }
        }

        private fun Copy.stillMatches(): Boolean =
            source.isFile && source.length() == size && source.lastModified() == modifiedAt &&
                target.isFile && target.length() == size

        /** 源文件仍是已复制的版本时才清理。失败时保留源文件。 */
        fun removeSources() {
            copies.groupBy { it.source }.forEach { (source, replacements) ->
                if (replacements.all { it.stillMatches() }) source.delete()
            }
        }
    }

    fun moveInto(source: File, target: File): List<String> = withBatch { batch ->
        batch.copyInto(source, target).also { batch.removeSources() }
    }

    fun copyInto(source: File, target: File): List<String> = withBatch { it.copyInto(source, target) }

    fun movePaths(source: File, target: File, paths: Collection<String>): List<String> = withBatch { batch ->
        batch.copyPaths(source, target, paths).also { batch.removeSources() }
    }

    private inline fun <T> withBatch(action: (CopyBatch) -> T): T {
        val batch = CopyBatch()
        try {
            return action(batch)
        } catch (failure: Exception) {
            batch.rollback()
            throw failure
        }
    }

    internal fun uniqueFile(dir: File, name: String): File {
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val extension = if (dot > 0) name.substring(dot) else ""
        for (index in 2..999) {
            val candidate = File(dir, "$base ($index)$extension")
            if (!candidate.exists() && !Files.isSymbolicLink(candidate.toPath())) return candidate
        }
        return File(dir, "$base (${java.util.UUID.randomUUID()})$extension")
    }

    internal fun normalizeRelative(raw: String?): String? {
        val path = raw.orEmpty().trim().replace('\\', '/').trim('/')
        if (path.isEmpty() || path.split('/').any { it.isEmpty() || it == "." || it == ".." }) return null
        return path
    }
}
