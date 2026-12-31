package com.nekobot.app.data.local

import com.nekobot.app.data.local.db.LocalSessionEntity
import com.nekobot.app.data.model.CardMacros

internal fun LocalSessionEntity.cardMacros(name: String? = characterName): CardMacros? {
    if (companionMode || characterId.isNullOrBlank() ||
        !(sessionMode == "character" || (sessionMode == "agent" && inheritCharacter))) return null
    return CardMacros.forSession(name, CardMacros.decode(personaMacros), userPersona)
}

/** 即便只有开场白里写了 {{user}}，后续对话与自动记忆也能使用设定的称呼。 */
internal fun LocalSessionEntity.promptPersona(): String? {
    if (companionMode) return null
    val macros = cardMacros()
    val name = macros?.values?.get("user")
    val body = macros?.persona ?: userPersona
    return listOfNotNull(name?.let { "玩家称呼：$it" }, body?.takeIf { it.isNotBlank() })
        .joinToString("\n").ifBlank { null }
}
