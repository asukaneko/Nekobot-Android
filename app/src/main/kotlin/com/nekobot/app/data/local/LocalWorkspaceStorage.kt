package com.nekobot.app.data.local

import com.nekobot.app.data.local.db.NekobotDatabase
import java.io.File

/**
 * 本地会话工作区的唯一目录入口。
 *
 * UI 上传、下载和 Agent 工具必须共用 filesDir/workspace/<sessionId>。
 * 旧版 Agent 曾使用 agent_workspaces/<sessionId>，首次访问时将其中缺失的文件复制到新目录。
 *
 * 加入工作集的会话，工作区直接指向工作集共享目录 filesDir/worksets/<工作集 id>/：
 * 成员关系用 members 目录下的标记文件记录，因此这里可以同步解析，不必查询数据库。
 */
internal object LocalWorkspaceStorage {
    private val migrationLock = Any()

    /** 工作集共享目录的根目录名（与 workspace 同级）。 */
    internal const val WORKSPACE_SET_DIR_NAME = "worksets"

    /** 会话 → 工作集 的成员标记目录名（位于工作集根目录下，不会被当成工作集本身）。 */
    private const val MEMBERS_DIR_NAME = ".members"

    fun resolve(filesDir: File, sessionId: String): File? = synchronized(migrationLock) {
        val safeSessionId = sessionId.trim()
        if (safeSessionId.isEmpty()) return@synchronized null

        // 工作集成员：工作区就是共享目录，所有成员看到同一份文件
        workspaceSetRootForSession(filesDir, safeSessionId)?.let { return@synchronized it }

        runCatching {
            val workspaceBase = File(filesDir, "workspace").canonicalFile
            val workspace = File(workspaceBase, safeSessionId).canonicalFile
            if (!workspace.isSameOrChildOf(workspaceBase)) return@runCatching null
            workspace.mkdirs()

            migrateLegacyWorkspace(filesDir, safeSessionId, workspace)
            workspace
        }.getOrNull()
    }

    private fun migrateLegacyWorkspace(filesDir: File, sessionId: String, workspace: File) {
        val legacyBase = File(filesDir, "agent_workspaces").canonicalFile
        val legacy = File(legacyBase, sessionId).canonicalFile
        if (!legacy.isSameOrChildOf(legacyBase) || !legacy.isDirectory) return

        legacy.walkTopDown().forEach { source ->
            if (source == legacy) return@forEach
            val relativePath = source.relativeTo(legacy).path
            val target = File(workspace, relativePath).canonicalFile
            if (!target.isSameOrChildOf(workspace)) return@forEach

            if (source.isDirectory) {
                target.mkdirs()
            } else if (!target.exists()) {
                target.parentFile?.mkdirs()
                runCatching { source.copyTo(target, overwrite = false) }
            }
        }
    }

    private fun File.isSameOrChildOf(parent: File): Boolean =
        path == parent.path || path.startsWith(parent.path + File.separator)

    /** 目录名（会话 id / 工作集 id）是否安全：不允许路径分隔符与相对跳转。 */
    private fun isSafeName(name: String): Boolean =
        name.isNotBlank() && name == name.trim() && name != "." && name != ".." &&
            '/' !in name && '\\' !in name

    // ==================== 工作集（多会话共享工作区） ====================

    /** 返回工作集共享目录 filesDir/worksets/<id>/，不存在则创建。 */
    fun resolveWorkspaceSet(filesDir: File, workspaceSetId: String): File? =
        synchronized(migrationLock) {
            val safeId = workspaceSetId.trim()
            if (!isSafeName(safeId) || safeId.startsWith('.')) return@synchronized null
            runCatching {
                val base = File(filesDir, WORKSPACE_SET_DIR_NAME).canonicalFile
                val dir = File(base, safeId).canonicalFile
                if (dir.parentFile != base || dir.name != safeId) return@runCatching null
                check(dir.isDirectory || dir.mkdirs())
                dir
            }.getOrNull()
        }

    /** 会话当前所属的工作集 id；没有加入工作集时返回 null。 */
    fun workspaceSetIdOfSession(filesDir: File, sessionId: String): String? =
        synchronized(migrationLock) {
            val safeSessionId = sessionId.trim()
            if (!isSafeName(safeSessionId)) return@synchronized null
            runCatching {
                val marker = memberMarker(filesDir, safeSessionId) ?: return@runCatching null
                if (!marker.isFile) return@runCatching null
                marker.readText(Charsets.UTF_8).trim().takeIf(::isSafeName)
            }.getOrNull()
        }

    /**
     * 记录或清除会话的工作集成员标记。
     *
     * 只写标记文件，不移动文件；真正的目录合并由
     * [com.nekobot.app.data.local.WorkspaceSetMerge] 在仓库层完成。
     */
    fun bindSession(filesDir: File, sessionId: String, workspaceSetId: String?): Boolean =
        synchronized(migrationLock) {
            val safeSessionId = sessionId.trim()
            if (!isSafeName(safeSessionId)) return@synchronized false
            val marker = memberMarker(filesDir, safeSessionId) ?: return@synchronized false
            val target = workspaceSetId?.trim()
            runCatching {
                if (target.isNullOrEmpty()) {
                    !marker.exists() || marker.delete()
                } else {
                    if (!isSafeName(target)) return@synchronized false
                    marker.parentFile?.mkdirs()
                    // 先写临时文件再改名：避免进程被杀时留下半截标记
                    val temp = File(marker.parentFile, "$safeSessionId.tmp")
                    temp.writeText(target, Charsets.UTF_8)
                    if (!temp.renameTo(marker)) {
                        marker.writeText(target, Charsets.UTF_8)
                        temp.delete()
                    }
                    true
                }
            }.getOrDefault(false)
        }

    /** 数据库恢复后重建本地路由标记，标记不进入归档。 */
    suspend fun refreshBindings(filesDir: File, db: NekobotDatabase, removedCandidates: Collection<String> = emptyList()) {
        val sets = db.workspaceSetDao().listAll().mapTo(hashSetOf()) { it.id }
        val members = db.workspaceSetDao().listMembers().associate { it.id to it.workspaceSetId }
        val activeIds = db.sessionDao().listIds()
        (activeIds + removedCandidates).distinct().forEach { sessionId ->
            val expected = members[sessionId]?.takeIf { it in sets }
            if (workspaceSetIdOfSession(filesDir, sessionId) != expected) {
                bindSession(filesDir, sessionId, expected)
            }
        }
    }

    /** 工作集根目录 filesDir/worksets/。 */
    fun workspaceSetBase(filesDir: File): File = File(filesDir, WORKSPACE_SET_DIR_NAME)

    /**
     * 会话自己的工作区目录 `filesDir/workspace/<会话 id>`，**忽略工作集成员关系**。
     *
     * 只给"解散工作集时把共享文件回填到成员自己的目录"这类特殊场合使用；
     * 正常读写工作区必须走 [resolve]。
     */
    internal fun ownWorkspace(filesDir: File, sessionId: String): File? = synchronized(migrationLock) {
        val safeSessionId = sessionId.trim()
        if (!isSafeName(safeSessionId)) return@synchronized null
        runCatching {
            val base = File(filesDir, "workspace").canonicalFile
            val dir = File(base, safeSessionId).canonicalFile
            if (!dir.isSameOrChildOf(base)) return@runCatching null
            dir.mkdirs()
            dir
        }.getOrNull()
    }

    /** 删除工作集共享目录（连同成员标记由调用方清理）。 */
    internal fun deleteWorkspaceSetDir(filesDir: File, workspaceSetId: String): Boolean =
        synchronized(migrationLock) {
            val dir = resolveWorkspaceSet(filesDir, workspaceSetId) ?: return@synchronized false
            runCatching { deleteTreeWithoutFollowingLinks(dir) }.isSuccess
        }

    private fun workspaceSetRootForSession(filesDir: File, sessionId: String): File? {
        val workspaceSetId = workspaceSetIdOfSession(filesDir, sessionId) ?: return null
        return resolveWorkspaceSet(filesDir, workspaceSetId)
    }

    private fun memberMarker(filesDir: File, sessionId: String): File? = runCatching {
        val base = workspaceSetBase(filesDir).canonicalFile
        val members = File(base, MEMBERS_DIR_NAME).canonicalFile
        if (!members.isSameOrChildOf(base)) return@runCatching null
        File(members, sessionId).canonicalFile.takeIf { it.isSameOrChildOf(members) }
    }.getOrNull()

    // ==================== 共享工作区（跨会话） ====================

    /** 共享工作区的固定目录名 */
    internal const val SHARED_DIR_NAME = "shared"

    /** 返回共享工作区根目录（filesDir/workspace/shared/），不存在则创建。 */
    fun resolveShared(filesDir: File): File? = synchronized(migrationLock) {
        runCatching {
            val workspaceBase = File(filesDir, "workspace").canonicalFile
            val shared = File(workspaceBase, SHARED_DIR_NAME).canonicalFile
            if (!shared.isSameOrChildOf(workspaceBase)) return@runCatching null
            shared.mkdirs()
            shared
        }.getOrNull()
    }

    /** 在共享工作区内解析子路径，返回安全的 File（防止目录穿越）。 */
    fun resolveSharedPath(filesDir: File, relativePath: String): File? = synchronized(migrationLock) {
        val shared = resolveShared(filesDir) ?: return@synchronized null
        if (relativePath.isBlank()) return@synchronized shared
        runCatching {
            val target = File(shared, relativePath).canonicalFile
            if (!target.isSameOrChildOf(shared)) null else target
        }.getOrNull()
    }
}
