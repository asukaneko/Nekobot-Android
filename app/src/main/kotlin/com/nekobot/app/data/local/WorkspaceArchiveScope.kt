package com.nekobot.app.data.local

import android.net.Uri
import com.nekobot.app.data.local.db.NekobotDatabase
import java.io.File

/** 只归档当前档案的工作集文件与来源索引，成员标记由数据库重建。 */
internal data class WorkspaceArchiveScope(
    val sessionIds: Set<String>,
    val setIds: Set<String>
) {
    fun includes(root: String, relative: String): Boolean = when (root) {
        "workspace" -> relative.substringBefore('/') in sessionIds ||
            relative.substringBefore('/') == LocalWorkspaceStorage.SHARED_DIR_NAME
        SETS_ROOT -> '/' in relative && !relative.startsWith('.') && relative.substringBefore('/') in setIds
        PROVENANCE_ROOT -> when {
            relative.startsWith('.') -> false
            '/' in relative -> relative.substringBefore('/') in setIds &&
                ProjectFileHistory.isVersionName(relative.substringAfter('/'))
            else -> relative.endsWith(".json") && relative.removeSuffix(".json") in setIds
        }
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

/** 单个项目沿用可移植归档格式。所有关联查询都以同一个工作集为边界。 */
internal class ProjectArchiveScope(val id: String) {
    private val sessions = "SELECT id FROM local_sessions WHERE workspace_set_id = ?"
    private val media = hashSetOf<String>()

    fun predicate(table: String): String = when (table) {
        "local_workspace_sets" -> "id = ?"
        "local_sessions" -> "workspace_set_id = ?"
        "character_life" -> "sessionId IN ($sessions)"
        "local_characters" -> "id IN (SELECT character_id FROM local_sessions WHERE workspace_set_id = ?)"
        "local_subagent_messages", "local_subagent_tool_calls" ->
            "task_id IN (SELECT task_id FROM local_subagent_tasks WHERE session_id IN ($sessions))"
        "local_experience_sources" ->
            "archive_id IN (SELECT id FROM local_experience_archives WHERE session_id IN ($sessions))"
        "local_agent_budget_records" ->
            "root_run_id IN (SELECT root_run_id FROM local_agent_root_runs WHERE session_id IN ($sessions))"
        "local_agent_root_runs", "local_agent_events", "local_agent_evidence", "local_agent_operation_receipts",
        "local_messages", "local_message_variants", "local_agent_runs", "local_agent_tool_messages",
        "local_subagent_tasks", "local_agent_notices", "local_message_favorites", "local_message_images",
        "local_experience_archives", "local_experience_archive_jobs" -> "session_id IN ($sessions)"
        else -> error("不支持的项目归档数据表")
    }

    fun collectMedia(reference: String?) {
        if (reference.isNullOrBlank()) return
        val uri = Uri.parse(reference)
        if (uri.scheme != null && uri.scheme != "file") return
        uri.path?.takeIf { it.startsWith('/') }?.let { media.add(File(it).absolutePath) }
    }

    fun includesMedia(file: File) = file.absolutePath in media

    companion object {
        val categories = setOf(PortableDataCategory.CONVERSATIONS, PortableDataCategory.CHARACTERS,
            PortableDataCategory.MEDIA, PortableDataCategory.WORKSPACE)
    }
}
