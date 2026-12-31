package com.nekobot.app.data.local.ai

import com.nekobot.app.data.local.db.LocalAiModelEntity

/** 会话覆盖只调整请求队列，不改写全局模型配置。新增模型接在原队列之后。 */
internal fun applySessionModelOrder(
    models: List<LocalAiModelEntity>,
    order: List<String>
): List<LocalAiModelEntity> {
    val byId = models.associateBy { it.id }
    val preferred = order.distinct().mapNotNull(byId::get)
    if (preferred.isEmpty()) return models
    val preferredIds = preferred.mapTo(hashSetOf()) { it.id }
    return (preferred + models.filter { it.id !in preferredIds })
        .mapIndexed { index, model -> model.copy(priority = index) }
}

/**
 * 会话 P0 同步到后台辅助任务的适用范围：仅普通角色会话。
 * 排除 Agent（含长久陪伴/单会话融合窗口 companionMode）与群聊；lianxu 独立模块不走这里。
 */
internal fun isCharacterChatSessionForP0(
    sessionMode: String?,
    companionMode: Boolean,
    characterId: String? = null
): Boolean =
    !companionMode && (
        sessionMode.equals("character", ignoreCase = true) ||
            (sessionMode.isNullOrBlank() && !characterId.isNullOrBlank())
        )

/**
 * 角色会话设置了 P0 时，后台辅助任务（剧情选项/标题/自动状态/记忆总结等）复用同一有序队列。
 * 未设置或顺序已失效时返回 null，沿用原有全局辅助路由。
 */
internal fun sessionUtilityModelQueue(
    models: List<LocalAiModelEntity>,
    order: List<String>,
    sessionP0Enabled: Boolean
): List<LocalAiModelEntity>? {
    if (!sessionP0Enabled || order.isEmpty() || models.none { it.id in order }) return null
    return applySessionModelOrder(models, order)
}
