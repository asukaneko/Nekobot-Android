package com.nekobot.app.data.local

import com.nekobot.app.data.local.db.NekobotDatabase

/** 只归档当前档案的工作集文件与来源索引，成员标记由数据库重建。 */
internal data class WorkspaceArchiveScope(
    val sessionIds: Set<String>,
    val setIds: Set<String>
) {
    fun includes(root: String, relative: String): Boolean = when (root) {
        "workspace" -> relative.substringBefore('/') in sessionIds ||
            relative.substringBefore('/') == LocalWorkspaceStorage.SHARED_DIR_NAME
        SETS_ROOT -> '/' in relative && !relative.startsWith('.') && relative.substringBefore('/') in setIds
        PROVENANCE_ROOT -> '/' !in relative && !relative.startsWith('.') && relative.endsWith(".json") &&
            relative.removeSuffix(".json") in setIds
        else -> false
    }

    companion object {
        const val SETS_ROOT = "worksets"
        const val PROVENANCE_ROOT = "workset_provenance"

        suspend fun from(db: NekobotDatabase) = WorkspaceArchiveScope(
            db.sessionDao().listIds().toSet(),
            db.workspaceSetDao().listAll().mapTo(hashSetOf()) { it.id }
        )
    }
}
