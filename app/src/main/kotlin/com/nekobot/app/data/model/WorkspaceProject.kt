package com.nekobot.app.data.model

import com.nekobot.app.data.local.ai.ToolSetMode

data class ProjectSession(val id: String, val title: String, val projectId: String?)

enum class ProjectTaskStatus { TODO, DOING, DONE }

data class ProjectTask(val id: String, val title: String, val status: ProjectTaskStatus)

data class WorkspaceProject(
    val memory: String = "",
    val tasks: List<ProjectTask> = emptyList(),
    val modelId: String? = null,
    // 保存所选模式的工具快照，删除自定义模式或跨设备导入后仍可按原范围执行。
    val tools: ToolSetMode? = null
) {
    companion object {
        const val MEMORY_LIMIT = 8000
        const val TASK_LIMIT = 200
        const val TITLE_LIMIT = 160
    }
}

data class ProjectOverview(
    val set: WorkspaceSet,
    val project: WorkspaceProject,
    val members: List<ProjectSession>,
    val candidates: List<ProjectSession>,
    val models: List<SessionChatModel>
)

data class ProjectFileVersion(
    val id: String,
    val path: String,
    val time: Long,
    val size: Long,
    val deleted: Boolean
) {
    val restorable: Boolean get() = !deleted && size <= MAX_BYTES

    companion object {
        const val MAX_BYTES = 4L * 1024 * 1024
    }
}
