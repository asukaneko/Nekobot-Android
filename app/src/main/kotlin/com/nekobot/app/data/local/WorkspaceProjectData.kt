package com.nekobot.app.data.local

import com.google.gson.Gson
import com.nekobot.app.data.local.ai.ToolSetMode
import com.nekobot.app.data.local.db.LocalWorkspaceSetEntity
import com.nekobot.app.data.model.ProjectTaskStatus
import com.nekobot.app.data.model.WorkspaceProject
import java.util.concurrent.ConcurrentHashMap

internal object WorkspaceProjectData {
    private val gson = Gson()

    fun encode(project: WorkspaceProject): String {
        validate(project)
        return gson.toJson(project)
    }

    fun decode(raw: String?): WorkspaceProject {
        if (raw.isNullOrBlank()) return WorkspaceProject()
        return requireNotNull(gson.fromJson(raw, WorkspaceProject::class.java)).also(::validate)
    }

    private fun validate(project: WorkspaceProject) {
        require(project.memory.length <= WorkspaceProject.MEMORY_LIMIT)
        require(project.tasks.size <= WorkspaceProject.TASK_LIMIT)
        require(project.tasks.map { it.id }.distinct().size == project.tasks.size)
        project.tasks.forEach {
            require(it.id.isNotBlank() && it.title.isNotBlank() && it.title.length <= WorkspaceProject.TITLE_LIMIT)
            requireNotNull(it.status)
        }
        project.tools?.let { mode ->
            require(mode.id.isNotBlank() && mode.toolIds.all { it.isNotBlank() })
            require(mode.builtin || mode.name.isNotBlank())
        }
    }

    fun prompt(description: String?, project: WorkspaceProject): String = buildList {
        description?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
        if (project.memory.isNotBlank()) add("项目公共记忆\n" + project.memory.trim())
        // 已完成任务留在项目页，避免长期占用每轮上下文。
        val active = project.tasks.filter { it.status != ProjectTaskStatus.DONE }
            .sortedByDescending { it.status == ProjectTaskStatus.DOING }.take(20)
        if (active.isNotEmpty()) {
            add(active.joinToString("\n", prefix = "项目任务（跨会话共享）\n") {
                val phase = if (it.status == ProjectTaskStatus.DOING) "进行中" else "待办"
                "- [$phase] ${it.title}"
            })
        }
    }.joinToString("\n\n")
}

/** 同步工具过滤器读取内存投影。每个本地仓库独立，进入会话、发起请求及修改成员关系时同步。 */
internal class ProjectToolDefaults {
    private val tools = ConcurrentHashMap<String, ToolSetMode>()

    fun get(sessionId: String): ToolSetMode? = tools[sessionId]

    fun update(sessionId: String, mode: ToolSetMode?) {
        if (mode == null) tools.remove(sessionId) else tools[sessionId] = mode
    }
}

internal fun LocalWorkspaceSetEntity.projectData() = WorkspaceProjectData.decode(projectJson)
