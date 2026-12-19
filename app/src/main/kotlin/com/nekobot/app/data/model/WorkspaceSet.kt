package com.nekobot.app.data.model

/**
 * 工作集：多个 Agent 会话共用同一个工作区目录。
 *
 * 会话加入工作集时，它自己的工作区文件会合并进工作集的工作区；
 * 之后该会话看到的就是工作集里的全部文件。工作集仅在本地模式可用。
 */
data class WorkspaceSet(
    val id: String,
    val name: String,
    /** 用户可选的说明；非空时注入工作集内会话的提示词栈。 */
    val description: String? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    /** 当前已加入工作集的会话数量（列表/选择器展示用）。 */
    val sessionCount: Int = 0,
    val memberIds: Set<String> = emptySet()
) {
    /** 选择器里的一行文案：名称 + 会话数。 */
    val displayName: String get() = name.trim().ifBlank { id }
}
