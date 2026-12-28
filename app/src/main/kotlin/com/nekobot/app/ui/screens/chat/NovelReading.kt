package com.nekobot.app.ui.screens.chat

import com.nekobot.app.data.local.ai.RoleplayGenerationPrompts
import com.nekobot.app.data.local.isLocalCommandMessage
import com.nekobot.app.data.model.CharacterPreset
import com.nekobot.app.data.model.Message
import com.nekobot.app.data.model.RoleplayScene
import com.nekobot.app.data.model.Session

internal fun Session.canReadAsNovel() = companionMode != true &&
    (isTavernRoleplaySession(sessionMode, companionMode, characterId) || sessionMode.equals("group", true))

internal data class NovelLine(
    val key: String,
    val speaker: String,
    val portrait: String?,
    val message: Message,
    val portraitKey: String = "",
    val characterId: String? = null
)

internal fun novelLines(
    session: Session, messages: List<Message>, cast: List<CharacterPreset>, me: String, fallback: String
): List<NovelLine> {
    val group = session.sessionMode.equals("group", true)
    var portrait = session.portraitUrl
    var portraitKey = ""
    var characterId = session.characterId.takeUnless { group }
    return messages.mapNotNull { message ->
        if (message.isThinkingCard || message.isLocalCommandMessage() ||
            message.id == ChatViewModel.STREAMING_ID || message.role.equals("tool", true) ||
            message.displayContent.isBlank()) return@mapNotNull null
        val speaker = if (message.isUser) me else if (group) {
            val identity = resolveGroupMessageIdentity(message, cast)
            portrait = identity.portraitUrl ?: cast.firstOrNull { it.name == identity.name }?.avatarUrl
            characterId = identity.characterId
            portraitKey = characterId ?: identity.name.orEmpty()
            identity.name ?: fallback
        } else {
            portrait = session.portraitUrl ?: message.avatar ?: session.senderAvatar
            listOf(session.characterName, session.senderName, message.name, message.sender)
                .firstOrNull { !it.isNullOrBlank() } ?: fallback
        }
        // 老版本服务器消息与乐观气泡可能没有持久 ID。向前分页时不能用列表下标做阅读锚点。
        val key = message.id?.takeIf(String::isNotBlank)
            ?: "${message.role}:${message.timestamp}:${message.displayContent.hashCode()}"
        NovelLine(key, speaker, portrait, message, portraitKey, characterId)
    }
}

internal fun novelSceneTitle(scene: RoleplayScene?): String = if (scene?.enabled != true) "" else
    listOf("location", "time", "weather").filterNot { it in scene.hidden }
        .mapNotNull(scene.values::get).joinToString("  ·  ")

private val imageLink = Regex("""!\[([^\]]*)]\([^)]+\)""")
private val emphasis = Regex("""(?<!\*)\*{1,2}([^*\n]+)\*{1,2}(?!\*)""")

/** 只转换阅读副本。气泡和续写分隔符都作为强制翻页点。 */
internal fun novelParagraphs(text: String, imageLabel: String): List<String> =
    text.replace("\r\n", "\n").split("<||>", RoleplayGenerationPrompts.CONTINUATION_SEPARATOR).mapNotNull { raw ->
        val body = raw.trim().replace(imageLink) { it.groupValues[1].ifBlank { "〔$imageLabel〕" } }
            .replace(emphasis) { it.groupValues[1] }
        body.takeIf(String::isNotBlank)
    }

/** 由实际字体排版决定分页。单次测量有上限，避免超长导入消息撑爆 TextLayout。 */
internal fun novelPages(paragraphs: List<String>, fit: (String) -> Int): List<String> = buildList {
    for (paragraph in paragraphs) {
        var start = 0
        while (start < paragraph.length) {
            var end = minOf(start + 1024, paragraph.length)
            if (paragraph[end - 1].isHighSurrogate()) end--
            val chunk = paragraph.substring(start, end.coerceAtLeast(start + 1))
            var count = fit(chunk).coerceIn(1, chunk.length)
            if (count < chunk.length && chunk[count - 1].isHighSurrogate() && chunk[count].isLowSurrogate()) {
                count = if (count == 1) 2 else count - 1
            }
            chunk.take(count).trimEnd().takeIf(String::isNotBlank)?.let { add(it) }
            start += count
            while (start < paragraph.length && paragraph[start] == '\n') start++
        }
    }
}

internal fun novelReadDelay(text: String): Long =
    (1100L + text.codePointCount(0, text.length) * 64L).coerceIn(1900L, 12000L)
