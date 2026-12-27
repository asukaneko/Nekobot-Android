package com.nekobot.app.ui.screens.chat

/** 「更多」的固定操作；窄屏折叠的工具条操作由 Popup 另行放在这些操作之前。 */
internal enum class MessageMenuMoreAction { DIRECTED_REROLL, CONTINUE_WRITING, MULTI_SELECT, DETAILS }

internal fun messageMenuMoreActionTypes(
    hasDetails: Boolean,
    canDirectedReroll: Boolean = false,
    canContinueWriting: Boolean = false
): List<MessageMenuMoreAction> = buildList {
    if (canDirectedReroll) add(MessageMenuMoreAction.DIRECTED_REROLL)
    if (canContinueWriting) add(MessageMenuMoreAction.CONTINUE_WRITING)
    add(MessageMenuMoreAction.MULTI_SELECT)
    if (hasDetails) add(MessageMenuMoreAction.DETAILS)
}

/** 酒馆 RP 会话（普通角色会话，排除长久陪伴、lianxu 专用会话、Agent 与群聊）。 */
internal fun isTavernRoleplaySession(
    sessionMode: String?,
    companionMode: Boolean?,
    characterId: String?
): Boolean =
    companionMode != true && (
        sessionMode.equals("character", ignoreCase = true) ||
            (sessionMode.isNullOrBlank() && !characterId.isNullOrBlank())
        )

/** 长按菜单「更多」里是否展示定向重抽 / 续写入口（目标须为已落库的 AI 正文气泡）。 */
internal fun shouldShowTavernBubbleActions(
    sessionMode: String?,
    companionMode: Boolean?,
    sessionCharacterId: String?,
    isUser: Boolean,
    isLocalCommand: Boolean,
    isThinkingCard: Boolean,
    hasStableId: Boolean
): Boolean =
    hasStableId && !isUser && !isLocalCommand && !isThinkingCard &&
        isTavernRoleplaySession(sessionMode, companionMode, sessionCharacterId)
