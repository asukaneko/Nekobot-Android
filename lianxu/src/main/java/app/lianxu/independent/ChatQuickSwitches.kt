package app.lianxu.independent

import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray

/** 快捷开关的作用范围：只对当前角色生效，或所有角色共用。 */
internal enum class ChatQuickScope { ROLE, SHARED }

/**
 * 一个可放进「工具」面板的开关。
 * [setup] 是缺少配置时沿用的原设置入口，[hint] 是面板里能直接看懂的一句说明。
 */
internal data class ChatQuickSwitch(
    val id: String,
    val title: String,
    val scope: ChatQuickScope,
    val icon: String,
    val hint: String,
    val setup: String = "",
)

/**
 * 快捷布局只决定面板里常驻哪几项，与工具是否启用、工具包拖拽顺序都分开保存。
 * 换角色、重进聊天、冷启动都要读到同一份布局；移出只是不常驻，功能仍在（仍可在「更多开关」里直接使用）。
 */
internal object ChatQuickSwitches {
    const val PREF = "chat-quick-layout-v1"
    const val VOICE = "voice"
    const val CONTACT = "contact"
    const val SEARCH = "search"
    const val READ = "read"
    const val BROWSER = "browser"
    const val THEATER = "theater"
    const val VISION = "vision"
    const val RECALL = "recall"
    const val RECORD = "record"

    val all = listOf(
        ChatQuickSwitch(VOICE, "发语音", ChatQuickScope.ROLE, "waveform", "用她的音色把回复念出来", "role-voice"),
        ChatQuickSwitch(CONTACT, "主动联系", ChatQuickScope.ROLE, "bell", "她想你时会自己找你", "toolbox-contact"),
        ChatQuickSwitch(SEARCH, "网页搜索", ChatQuickScope.SHARED, "globe", "需要查的事先搜公开网页", "toolbox-network"),
        ChatQuickSwitch(READ, "读正文", ChatQuickScope.SHARED, "document", "你给的链接直接读正文", "toolbox-network"),
        ChatQuickSwitch(BROWSER, "浏览器", ChatQuickScope.SHARED, "browser", "需要渲染的网页用它打开", "toolbox-network"),
        ChatQuickSwitch(THEATER, "小剧场", ChatQuickScope.SHARED, "film", "换个场景一起演一段", "toolbox-theater"),
        ChatQuickSwitch(VISION, "辅助看图", ChatQuickScope.SHARED, "eye", "先用看图模型理解画面，再交给聊天模型", "toolbox-image"),
        ChatQuickSwitch(RECALL, "回查记忆", ChatQuickScope.SHARED, "memory", "聊天时主动翻看相关记忆与原话", "toolbox-memory"),
        ChatQuickSwitch(RECORD, "当场记录", ChatQuickScope.SHARED, "edit", "聊到重点当场记下，不必等总结", "toolbox-memory"),
    )

    /** 初始布局：两项当前角色，加前五项共用工具。 */
    val defaultLayout = listOf(VOICE, CONTACT, SEARCH, READ, BROWSER, THEATER, VISION)

    fun switch(id: String) = all.firstOrNull { it.id == id }

    /** 统一成固定顺序：先当前角色，再所有角色，同类内按 [all] 的顺序。 */
    fun normalize(ids: List<String>): List<String> {
        val known = ids.toSet()
        return all.map { it.id }.filter { it in known }
    }

    fun parse(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return defaultLayout
        val stored = runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).map { array.optString(it, "") }
        }.getOrNull().orEmpty()
        return normalize(stored.filter { it.isNotBlank() })
    }

    fun encode(ids: List<String>) = JSONArray(normalize(ids)).toString()

    fun add(ids: List<String>, id: String) = normalize(normalize(ids) + id)

    fun remove(ids: List<String>, id: String) = normalize(normalize(ids) - id)

    /** 面板按作用范围分两段展示；某一段被全部移空时就不再出现这一段。 */
    fun sections(ids: List<String>): List<Pair<ChatQuickScope, List<ChatQuickSwitch>>> {
        val layout = normalize(ids).mapNotNull(::switch)
        return listOf(ChatQuickScope.ROLE, ChatQuickScope.SHARED).map { scope -> scope to layout.filter { it.scope == scope } }
            .filter { it.second.isNotEmpty() }
    }

    /** 「可添加」：按固定顺序列出当前没有常驻的开关。 */
    fun available(ids: List<String>): List<ChatQuickSwitch> {
        val layout = normalize(ids).toSet()
        return all.filterNot { it.id in layout }
    }

    // 入口按点击顺序进队，重开面板也等前一次保存完成。Store 自己负责切换到 IO。
    private val layoutGate = Mutex()

    suspend fun load(store: Store) = layoutGate.withLock { parse(store.preference(PREF, "")) }

    suspend fun save(store: Store, ids: List<String>): Boolean = layoutGate.withLock {
        store.savePreference(PREF, encode(ids)) != -1L
    }

    /**
     * 关闭这些开关会让哪些查询目标失效。
     * 网页搜索的目标版本把「读正文」算在内，所以关掉读正文（或网页搜索）都会撤掉搜索目标。
     */
    fun revokedBackends(off: Set<String>, readEnabled: Boolean, searchEnabled: Boolean): Set<String> = buildSet {
        if (SEARCH in off && searchEnabled) add(SEARCH)
        if (READ in off) {
            add(READ)
            if (searchEnabled) add(SEARCH)
        }
        if (BROWSER in off) add(BROWSER)
    }

    /** 真实在途查询数量：queued/working/ready 且还没投递到聊天。 */
    fun impactRows(db: SQLiteDatabase, backends: Set<String>): List<Pair<String, Int>> {
        if (backends.isEmpty()) return emptyList()
        val marks = backends.joinToString(",") { "?" }
        return db.rawQuery(
            "SELECT backend,COUNT(*) FROM research_tasks WHERE backend IN ($marks) AND state IN ('queued','working','ready') AND message_id IS NULL GROUP BY backend",
            backends.sorted().toTypedArray(),
        ).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0) to cursor.getInt(1)) }
        }
    }

    /** 受影响的不同角色数，只用于说明范围，不读取任何角色内容。 */
    fun affectedRoles(db: SQLiteDatabase, backends: Set<String>): Int {
        if (backends.isEmpty()) return 0
        val marks = backends.joinToString(",") { "?" }
        return db.rawQuery(
            "SELECT COUNT(DISTINCT friend_id) FROM research_tasks WHERE backend IN ($marks) AND state IN ('queued','working','ready') AND message_id IS NULL",
            backends.sorted().toTypedArray(),
        ).use { if (it.moveToFirst()) it.getInt(0) else 0 }
    }
}

/** 关闭开关前的确认：只陈述真实影响的数量与范围，不展示其他角色的内容。 */
internal data class ChatQuickImpact(val switchId: String, val title: String, val tasks: Int, val roles: Int) {
    val crossRole get() = roles > 1

    fun body(): String {
        val scope = if (crossRole) "这个开关对所有角色生效，也会取消正在进行的 ${tasks} 项查询（涉及 ${roles} 个角色）。"
        else "这个开关对所有角色生效，也会取消正在进行的 ${tasks} 项查询。"
        return scope
    }
}

/** 输入区右下角按钮的三种状态；空闲且没有内容时整个按钮不出现。 */
internal enum class ChatComposerAction { HIDDEN, SEND, STOP }

internal object ChatComposerRules {
    const val MAX_CHARS = 2000
    const val MAX_LINES = 4

    fun action(draft: String, attachment: Boolean, importing: Boolean, replyStarted: Boolean): ChatComposerAction {
        val ready = draft.isNotBlank() || attachment
        return when {
            ready -> ChatComposerAction.SEND
            importing -> ChatComposerAction.SEND
            // 有回复在跑的时候总能停，哪怕上方的整理记忆提示正压着发送。
            replyStarted -> ChatComposerAction.STOP
            else -> ChatComposerAction.HIDDEN
        }
    }

    fun enabled(action: ChatComposerAction, draft: String, attachment: Boolean, importing: Boolean, sendBlocked: Boolean, inputAvailable: Boolean) = when (action) {
        ChatComposerAction.STOP -> true
        ChatComposerAction.SEND -> !sendBlocked && !importing && inputAvailable && (draft.isNotBlank() || attachment)
        ChatComposerAction.HIDDEN -> false
    }
}
