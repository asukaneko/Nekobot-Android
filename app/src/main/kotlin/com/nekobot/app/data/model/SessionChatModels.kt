package com.nekobot.app.data.model

data class SessionChatModel(
    val id: String,
    val name: String,
    val model: String,
    val priority: Int
)

data class SessionChatModels(
    val models: List<SessionChatModel> = emptyList(),
    val customized: Boolean = false,
    /** 角色已配置独立主备队列时，仍由角色设置维护，不提供会话覆盖。 */
    val characterQueueConfigured: Boolean = false
)

/** 切换首选模型，其他候选保留原有的故障转移顺序。 */
internal fun SessionChatModels.withPrimary(id: String?): SessionChatModels {
    val selected = models.firstOrNull { it.id == id } ?: return this
    return copy(models = listOf(selected) + models.filterNot { it.id == id }, customized = true)
}
