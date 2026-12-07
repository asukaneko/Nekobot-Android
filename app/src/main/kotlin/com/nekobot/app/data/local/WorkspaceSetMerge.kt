package com.nekobot.app.data.local

import java.io.File
import java.nio.file.Files

/**
 * 会话工作区 ↔ 工作集工作区 的文件合并与搬运。
 *
 * 规则：
 * - 目录结构按相对路径保留，两侧都有同名文件夹时合并内容；
 * - 目标位置已存在同名文件时**保留两者**：新来的文件改名为「原名 (2).后缀」，
 *   再冲突就继续往后编号，绝不会覆盖已存在的文件；
 * - 合并成功后源文件被移动（不保留重复副本），源目录里被搬空的子目录顺手清掉；
 * - 从工作集搬走时只搬指定路径（该会话自己带进来的文件），别人的文件原地不动。
 */
internal object WorkspaceSetMerge {

    /** 同名文件编号上限，避免异常目录里死循环。 */
    private const val MAX_SAME_NAME_SUFFIX = 999

    /**
     * 把 [source] 目录里的全部内容移动到 [target]。
     *
     * @return 实际落到 [target] 内的相对路径（冲突改名后的真实名字）；
     *         目录不安全或两者相同时返回空列表。
     */
    fun moveInto(source: File, target: File): List<String> =
        merge(source, target, keepSource = false)

    /**
     * 把 [source] 目录里的全部内容复制到 [target]（源文件保留）。
     *
     * @return 实际落到 [target] 内的相对路径
     */
    fun copyInto(source: File, target: File): List<String> =
        merge(source, target, keepSource = true)

    /**
     * 只移动 [paths] 中列出的文件（工作集内相对路径）到 [target]。
     *
     * 用于会话离开工作集：只带走属于它自己的文件，其他会话的文件留在原处；
     * 不存在的路径直接跳过（文件可能已被删除或改名）。
     *
     * @return 实际移动的路径（相对 [target]）
     */
    fun movePaths(source: File, target: File, paths: Collection<String>): List<String> {
        val sourceDir = runCatching { source.canonicalFile }.getOrNull() ?: return emptyList()
        val targetDir = runCatching { target.canonicalFile }.getOrNull() ?: return emptyList()
        if (!sourceDir.isDirectory || !targetDir.isDirectory) return emptyList()
        if (sourceDir.path == targetDir.path) return emptyList()

        val moved = mutableListOf<String>()
        val touchedDirs = linkedSetOf<File>()
        paths.forEach { raw ->
            val relative = normalizeRelative(raw) ?: return@forEach
            val item = runCatching { File(sourceDir, relative).canonicalFile }.getOrNull() ?: return@forEach
            if (!item.isInside(sourceDir) || !item.isFile) return@forEach
            val destinationDir = File(targetDir, relative).parentFile ?: targetDir
            destinationDir.mkdirs()
            var destination = File(destinationDir, item.name)
            if (destination.exists()) destination = uniqueFile(destinationDir, item.name)
            if (transfer(item, destination, keepSource = false)) {
                moved += destination.relativeTo(targetDir).invariantSeparatorsPath
                item.parentFile?.let { touchedDirs += it }
            }
        }
        pruneEmptyDirectories(sourceDir, touchedDirs)
        return moved
    }

    private fun merge(source: File, target: File, keepSource: Boolean): List<String> {
        val sourceDir = runCatching { source.canonicalFile }.getOrNull() ?: return emptyList()
        val targetDir = runCatching { target.canonicalFile }.getOrNull() ?: return emptyList()
        if (!sourceDir.isDirectory || !targetDir.isDirectory) return emptyList()
        if (sourceDir.path == targetDir.path) return emptyList()
        // 目标落在源内部时合并会自我复制，直接拒绝
        if (targetDir.path.startsWith(sourceDir.path + File.separator)) return emptyList()

        val moved = mutableListOf<String>()
        val directories = mutableListOf<File>()
        sourceDir.walkTopDown().onEnter { dir ->
            if (dir != sourceDir && Files.isSymbolicLink(dir.toPath())) return@onEnter false
            true
        }.forEach { item ->
            if (item == sourceDir) return@forEach
            if (Files.isSymbolicLink(item.toPath())) return@forEach
            val relative = item.relativeTo(sourceDir).invariantSeparatorsPath
            if (item.isDirectory) {
                File(targetDir, relative).mkdirs()
                directories += item
                return@forEach
            }
            val destinationDir = File(targetDir, relative).parentFile ?: targetDir
            destinationDir.mkdirs()
            var destination = File(destinationDir, item.name)
            if (destination.exists()) destination = uniqueFile(destinationDir, item.name)
            if (transfer(item, destination, keepSource)) {
                moved += destination.relativeTo(targetDir).invariantSeparatorsPath
            }
        }
        // 源目录已被搬空：清掉空子目录，保留工作区根目录本身
        directories.asReversed().forEach { dir ->
            runCatching { if (dir.listFiles().isNullOrEmpty()) dir.delete() }
        }
        return moved
    }

    /** 在 [dir] 里为 [name] 找一个未被占用的文件名：`原名 (2).后缀`。 */
    internal fun uniqueFile(dir: File, name: String): File {
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val extension = if (dot > 0) name.substring(dot) else ""
        var index = 2
        while (index <= MAX_SAME_NAME_SUFFIX) {
            val candidate = File(dir, "$base ($index)$extension")
            if (!candidate.exists()) return candidate
            index++
        }
        // 极端情况下退回时间戳，仍然不覆盖已有文件
        return File(dir, "$base (${System.currentTimeMillis()})$extension")
    }

    /** 规范化相对路径：拒绝绝对路径与 .. 跳出，统一成 `/` 分隔。 */
    internal fun normalizeRelative(raw: String?): String? {
        val path = raw.orEmpty().trim().replace('\\', '/').trim('/')
        if (path.isEmpty()) return null
        if (path.split('/').any { it.isEmpty() || it == "." || it == ".." }) return null
        return path
    }

    /** 从被搬空的目录往上清理，直到 [root]（root 本身保留）。 */
    private fun pruneEmptyDirectories(root: File, directories: Collection<File>) {
        var pending = directories.toList()
        while (pending.isNotEmpty()) {
            val next = mutableListOf<File>()
            pending.forEach { dir ->
                val parent = dir.parentFile ?: return@forEach
                if (dir.path == root.path) return@forEach
                if (!dir.isInside(root)) return@forEach
                runCatching {
                    if (dir.listFiles().isNullOrEmpty() && dir.delete() && parent.path != root.path) {
                        next += parent
                    }
                }
            }
            pending = next
        }
    }

    private fun File.isInside(root: File): Boolean =
        path == root.path || path.startsWith(root.path + File.separator)

    private fun transfer(source: File, destination: File, keepSource: Boolean): Boolean {
        if (keepSource) {
            return runCatching { source.copyTo(destination, overwrite = false); true }.getOrDefault(false)
        }
        if (runCatching { source.renameTo(destination) }.getOrDefault(false)) return true
        // 跨文件系统等 rename 失败的情况：复制成功后删除源文件
        return runCatching {
            source.copyTo(destination, overwrite = false)
            source.delete()
        }.getOrDefault(false)
    }
}
