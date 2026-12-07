package com.nekobot.app.ui.screens.sessions

import androidx.compose.runtime.Immutable
import com.nekobot.app.data.local.ai.AgentAttentionKind
import com.nekobot.app.data.model.CharacterPreset
import com.nekobot.app.data.model.Session

@Immutable
data class SessionOverview(
    val total: Int = 0,
    val characterSessions: Int = 0,
    val agentSessions: Int = 0,
    val agentCharacterSessions: Int = 0,
    val pinned: Int = 0,
    val favorite: Int = 0,
    val archived: Int = 0
)

/**
 * 会话列表行只保留绘制和交互需要的稳定字段，避免 LazyColumn 直接接收包含
 * JsonElement / List 的完整 Session，并把角色回退查找移出滚动热路径。
 */
@Immutable
data class SessionListRow(
    val key: String,
    val id: String?,
    val name: String,
    val displayName: String,
    val portraitUrl: String?,
    val characterLabel: String?,
    val updatedAt: String?,
    val lastMessage: String?,
    val messageCount: Int?,
    /** 会话标签（详情页设置，列表展示）。 */
    val tags: List<String> = emptyList(),
    val pinned: Boolean,
    val favorite: Boolean,
    val archived: Boolean,
    /** Agent 会话：列表项无头像时显示 Agent 图标。 */
    val isAgentSession: Boolean = false,
    /** Agent 会话开启「继承完整角色能力」：按角色会话展示绑定角色名与立绘。 */
    val inheritCharacter: Boolean = false,
    /** 群聊会话：列表项无立绘时回退到群聊图标而非默认聊天图标。 */
    val isGroupSession: Boolean = false,
    val modeLabel: SessionModeLabel = SessionModeLabel.CHARACTER,
    /** 绑定的角色 ID（角色会话/单角色会话），首页「固定角色」按它聚合。 */
    val characterId: String? = null,
    val listTitleOverride: String? = null,
    /** 临时会话：仅当前进程保留，关闭后清除。 */
    val isTemporary: Boolean = false,
    /** 单角色会话头像兜底地址（列表无立绘时使用）。 */
    val avatarFallbackUrl: String? = null,
    /** 所属工作集（仅本地 Agent 会话）；null 表示没有工作集。 */
    val workspaceSetId: String? = null
) {
    /**
     * 列表标题：普通角色会话用会话名，同一角色的多段剧情才能靠标题区分；
     * 单角色窗口与角色本身一一对应，标题仍是角色名；Agent / 群聊仍是会话名。
     * 手动改过的标题始终优先。
     */
    val listTitle: String
        get() {
            // 改过名的会话在任何模式下都用改名后的标题（与聊天顶栏、详情页一致）
            val custom = com.nekobot.app.data.model.sessionTitle(listTitleOverride, "")
            if (custom.isNotEmpty()) return custom
            val characterName = characterLabel?.takeIf(String::isNotBlank)
            return when (modeLabel) {
                SessionModeLabel.COMPANION -> characterName ?: displayName
                // 还没有会话名的角色会话退回角色名，比「未命名会话」好认
                SessionModeLabel.CHARACTER -> if (name.isNotBlank()) displayName else characterName ?: displayName
                SessionModeLabel.AGENT, SessionModeLabel.GROUP -> displayName
            }
        }
    val listDate: String? get() = updatedAt?.let {
        if (it.length == 10 && it[4] == '-' && it[7] == '-') it.substring(5) else it
    }

    /**
     * 列表第二行：标题已改成会话名时，用「角色名 · 最新消息」补回角色信息。
     * 角色名与标题相同（单角色窗口）时不重复显示。
     */
    fun subtitleWithCharacter(preview: String): String {
        val label = characterLabel?.takeIf { it.isNotBlank() && it != listTitle } ?: return preview
        return "$label · $preview"
    }
}

/**
 * 会话行上的「等待用户处理」状态（命令授权 / 提问 / 插件安装）。
 *
 * 文案直接占用原来放最后一条消息的位置；[kind] 决定行首图标。
 */
@Immutable
data class SessionAttentionStatus(
    val kind: AgentAttentionKind,
    val text: String
)

/** 列表预览上限：只用于一行摘要，再长也会被 UI 省略。 */
private const val SESSION_PREVIEW_MAX_CHARS = 160

/** Markdown 图片：图片地址对摘要没有意义，整段去掉。 */
private val PREVIEW_IMAGE_MARKDOWN = Regex("!\\[[^\\]]*]\\([^)]*\\)")

/** Markdown 链接：保留可读文字，去掉地址。 */
private val PREVIEW_LINK_MARKDOWN = Regex("\\[([^\\]]*)]\\([^)]*\\)")

/** 空白（含全角空格与换行）：摘要压成单行。 */
private val PREVIEW_WHITESPACE = Regex("[\\s\u3000]+")

/**
 * 会话列表里的一行“最新消息摘要”。
 *
 * 消息正文是原始 Markdown，且模型经常以换行开头；直接交给单行 Text，
 * 首行是空行时只会渲染出一个省略号，看起来像完全没有内容。
 * 这里统一去掉 Markdown 图片 / 链接地址，把换行与连续空白压成单行，
 * 清理后为空（例如只有一张图片）时返回 null，由调用方显示占位文案。
 */
internal fun sessionMessagePreview(
    raw: String?,
    maxChars: Int = SESSION_PREVIEW_MAX_CHARS
): String? {
    val text = raw?.takeIf(String::isNotBlank) ?: return null
    val cleaned = text
        .replace(PREVIEW_IMAGE_MARKDOWN, " ")
        .replace(PREVIEW_LINK_MARKDOWN) { it.groupValues[1] }
        .replace(PREVIEW_WHITESPACE, " ")
        .trim()
    if (cleaned.isEmpty()) return null
    if (cleaned.length <= maxChars) return cleaned
    return cleaned.take(maxChars).trimEnd() + "…"
}

/**
 * 列表只展示日期部分，避免完整 ISO 时间戳挤占会话标题和消息预览的空间。
 * 无法识别的值保持原样，兼容服务端的非标准时间格式。
 */
internal fun formatSessionListDate(value: String?): String? {
    val text = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val hasIsoDatePrefix = text.length >= 10 &&
        text[4] == '-' &&
        text[7] == '-' &&
        text.take(4).all(Char::isDigit) &&
        text.substring(5, 7).all(Char::isDigit) &&
        text.substring(8, 10).all(Char::isDigit)
    return if (hasIsoDatePrefix) text.take(10) else text
}

val QUICK_SESSION_FILTERS = listOf(
    SessionFilter.CHARACTER_SESSIONS,
    SessionFilter.AGENT_SESSIONS,
    SessionFilter.AGENT_CHARACTERS,
    SessionFilter.FAVORITE,
    SessionFilter.ARCHIVED
)

fun buildSessionOverview(sessions: List<Session>): SessionOverview {
    var total = 0
    var characterSessions = 0
    var agentSessions = 0
    var agentCharacterSessions = 0
    var pinned = 0
    var favorite = 0
    var archived = 0
    sessions.forEach { session ->
        if (session.isArchive == true) return@forEach
        total++
        if (session.archived != true) {
            when {
                session.isAgentCharacterSession() -> agentCharacterSessions++
                session.isAgentSession() -> agentSessions++
                session.isCharacterSession() -> characterSessions++
            }
        }
        if (session.pinned == true) pinned++
        if (session.favorite == true) favorite++
        if (session.archived == true) archived++
    }
    return SessionOverview(
        total = total,
        characterSessions = characterSessions,
        agentSessions = agentSessions,
        agentCharacterSessions = agentCharacterSessions,
        pinned = pinned,
        favorite = favorite,
        archived = archived
    )
}

internal fun Session.isAgentSession(): Boolean =
    sessionMode.equals("agent", ignoreCase = true)

internal fun Session.isAgentCharacterSession(): Boolean =
    isAgentSession() && companionMode == true

/**
 * 选中的会话里是否包含单角色窗口。
 *
 * 删除单角色窗口等于清空它的记忆与历史、重新开始，删除确认必须写明这一点；
 * 旧版长久陪伴（长对话 + 继承角色）同样带单角色记忆，一并算作窗口。
 */
internal fun List<Session>.deletesCompanionWindow(ids: Set<String>): Boolean = any { session ->
    session.id in ids && (session.companionMode == true ||
        (session.longConversationEnabled == true && session.inheritCharacter == true))
}

internal fun Session.isCharacterSession(): Boolean =
    sessionMode.isNullOrBlank() || sessionMode.equals("character", ignoreCase = true)

private val GENERIC_SENDER_NAMES = setOf("AI", "Agent", "群聊")

/**
 * 一次性把会话和角色列表合并成轻量展示模型。
 *
 * 角色表先建立索引，因此即使群聊包含多个角色，也不会在每个可见行里反复线性查找。
 */
fun buildSessionListRows(
    sessions: List<Session>,
    characters: List<CharacterPreset>,
    portraitUrlResolver: (String) -> String? = { it }
): List<SessionListRow> {
    val characterById = HashMap<String, CharacterPreset>(characters.size)
    characters.forEach { character ->
        character.id
            ?.takeIf { it.isNotBlank() }
            ?.let { characterById.putIfAbsent(it, character) }
    }

    return sessions.mapIndexed { index, session ->
        val relatedCharacterIds = LinkedHashSet<String>()
        session.characterId
            ?.takeIf { it.isNotBlank() }
            ?.let(relatedCharacterIds::add)
        session.characterIds.orEmpty().forEach { characterId ->
            if (characterId.isNotBlank()) relatedCharacterIds.add(characterId)
        }

        val fallbackCharacterName = relatedCharacterIds
            .joinToString("、") { characterId ->
                characterById[characterId]?.displayName ?: characterId
            }
            .takeIf { it.isNotBlank() }
        val senderCharacterName = session.senderName?.takeIf {
            it.isNotBlank() && it !in GENERIC_SENDER_NAMES
        }
        val isAgentSession = session.isAgentSession()
        val inheritCharacter = isAgentSession && session.inheritCharacter == true
        val isGroupSession =
            session.sessionMode == "group" || !session.characterIds.isNullOrEmpty()
        val characterLabel = when {
            isAgentSession && !inheritCharacter && !session.isAgentCharacterSession() -> null
            isGroupSession -> fallbackCharacterName
            else -> session.characterName?.takeIf { it.isNotBlank() }
                ?: senderCharacterName
                ?: fallbackCharacterName?.takeIf { it != "未命名角色" }
        }

        val fallbackCharacter = session.characterId?.let(characterById::get)
        val rawPortraitUrl = if (session.companionMode == true) {
            com.nekobot.app.data.model.characterAvatarPath(
                fallbackCharacter?.avatar ?: session.characterAvatar,
                fallbackCharacter?.portrait ?: session.portrait
            )
        } else session.portraitUrl?.takeIf { it.isNotBlank() }
            ?: fallbackCharacter?.avatarUrl?.takeIf { it.isNotBlank() }
        val sessionId = session.id?.takeIf { it.isNotBlank() }
        val modeLabel = when {
            session.isAgentCharacterSession() -> SessionModeLabel.COMPANION
            isAgentSession -> SessionModeLabel.AGENT
            isGroupSession -> SessionModeLabel.GROUP
            else -> SessionModeLabel.CHARACTER
        }

        SessionListRow(
            key = sessionId
                ?: "session:${session.createdAt.orEmpty()}:${session.name.orEmpty()}:$index",
            id = sessionId,
            name = session.name.orEmpty(),
            displayName = session.displayName,
            listTitleOverride = session.listTitleOverride,
            portraitUrl = rawPortraitUrl?.let(portraitUrlResolver),
            avatarFallbackUrl = if (session.companionMode == true)
                com.nekobot.app.data.model.characterAvatarPath(null, fallbackCharacter?.portrait ?: session.portrait)?.let(portraitUrlResolver) else null,
            characterLabel = characterLabel,
            updatedAt = formatSessionListDate(session.updatedAt),
            lastMessage = sessionMessagePreview(session.lastMessage),
            messageCount = session.messageCount,
            tags = session.tags.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
            pinned = session.pinned == true,
            favorite = session.favorite == true,
            archived = session.archived == true,
            isAgentSession = isAgentSession,
            inheritCharacter = inheritCharacter,
            isGroupSession = isGroupSession,
            modeLabel = modeLabel,
            characterId = session.characterId?.takeIf {
                it.isNotBlank() && (modeLabel == SessionModeLabel.CHARACTER || modeLabel == SessionModeLabel.COMPANION)
            },
            isTemporary = com.nekobot.app.data.local.TemporarySession.isTemporary(sessionId),
            workspaceSetId = session.workspaceSetId?.takeIf { it.isNotBlank() }
        )
    }
}
