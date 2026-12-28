package com.nekobot.app.data.local

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.reflect.TypeToken
import com.nekobot.app.data.local.security.SecurePreferenceStore
import com.nekobot.app.data.local.ai.AgentToolLimits
import com.nekobot.app.data.local.ai.BrowserUserAgentMode
import com.nekobot.app.data.local.ai.CustomToolSetModeRecord
import com.nekobot.app.data.local.ai.LocalBrowserConfig
import com.nekobot.app.data.local.ai.ThinkingSourceConfig
import com.nekobot.app.data.local.ai.parseThinkingSourceFields
import com.nekobot.app.data.local.ai.ToolSetModeCatalog
import com.nekobot.app.data.local.ai.decodeToolSet
import com.nekobot.app.data.local.ai.encodeToolSet
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 运行模式：本地模式直连 AI API + Room 存储；服务器模式走后端。
 */
enum class AppMode {
    SERVER,
    LOCAL;

    val isLocal: Boolean get() = this == LOCAL
}

enum class ChatInputLayoutMode {
    MERGED,
    SEPARATE;

    companion object {
        fun fromStorage(value: String?): ChatInputLayoutMode =
            entries.firstOrNull { it.name == value } ?: MERGED
    }
}

enum class LivePipelineMode {
    CLASSIC,
    REALTIME;

    companion object {
        fun fromStorage(value: String?): LivePipelineMode =
            entries.firstOrNull { it.name == value } ?: CLASSIC
    }
}

/**
 * 首页形态：三张模式卡片（新版）或经典会话列表。
 *
 * 默认模式卡片；老用户升级后同样默认新模式，但会通过一次首页引导让用户自己选。
 */
enum class HomeStyle {
    MODE_CARDS,
    SESSIONS;

    companion object {
        fun fromStorage(value: String?): HomeStyle =
            entries.firstOrNull { it.name == value } ?: MODE_CARDS
    }
}

/**
 * 单条登录记录：服务器地址 + 用户名 + token（密码不保存，快速登录靠 token 复用）。
 * 若 token 已失效，后端会返回 401，届时用户需重新输入密码登录。
 */
data class LoginRecord(
    val serverUrl: String,
    val username: String,
    val token: String,
    val savedAt: Long = System.currentTimeMillis()
)

/**
 * 本地持久化：服务器地址、登录 token、主题偏好等。
 */
class PrefsManager(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    private val securePrefs = SecurePreferenceStore(context)
    private val gson = Gson()
    internal val novel by lazy { NovelPreferences(context) }
    internal val novelLiveModels by lazy { NovelLiveModels(context.applicationContext) }
    internal fun characterLiveKey(characterId: String): String =
        novel.key("character-live", novel.sessionKey(this, characterId))
    private val characterThinking = CharacterThinkingPreferences(prefs)
    val characterThinkingSettings get() = characterThinking.settings
    private val reasoning = ReasoningPreferences(prefs)
    val reasoningSettingsRevision get() = reasoning.changes

    /** 角色视角思考默认开启；仅影响角色会话中新请求的提示词。 */
    var characterThinkingEnabled: Boolean
        get() = characterThinking.enabled
        set(value) { characterThinking.enabled = value }

    /** 自定义思考提示词默认空，空白时使用默认中文文案。 */
    var characterThinkingPrompt: String
        get() = characterThinking.customPrompt
        set(value) { characterThinking.customPrompt = value }

    fun getCharacterThinkingSettings() = characterThinking.read()

    private fun companionRecallKey(profile: String, session: String) =
        "companion_recall:" + com.nekobot.app.data.local.ai.CompanionMemoryPolicy.digest("$profile\n$session")

    private fun companionRetrievalKey(profile: String) =
        "companion_retrieval:" + com.nekobot.app.data.local.ai.CompanionMemoryPolicy.digest(profile)

    internal fun companionRetrievalSettings(profile: String): CompanionRetrievalSettings = synchronized(this) {
        val key = companionRetrievalKey(profile)
        CompanionRetrievalSettings(prefs.getBoolean("$key:enabled", false),
            prefs.getString("$key:model", null), prefs.getLong("$key:revision", 0))
    }

    /** 开关、共享模型和当前角色额度一次落盘；取消页面不会改变设置。 */
    internal fun saveCompanionMemorySettings(profile: String, session: String,
        recall: com.nekobot.app.data.local.ai.CompanionRecallSettings, enabled: Boolean, modelId: String?
    ): CompanionRetrievalSettings = synchronized(this) {
        require(recall.valid())
        require(!enabled || !modelId.isNullOrBlank()) { "请先选择向量模型" }
        val old = companionRetrievalSettings(profile)
        val selected = modelId?.takeIf(String::isNotBlank)
        val updated = CompanionRetrievalSettings(enabled, selected,
            old.revision + if (old.enabled != enabled || old.modelId != selected) 1 else 0)
        val key = companionRetrievalKey(profile)
        val localKey = companionRecallKey(profile, session)
        check(prefs.edit().putBoolean("$key:enabled", enabled).putString("$key:model", selected)
            .putLong("$key:revision", updated.revision).putInt("$localKey:rounds", recall.rounds)
            .putInt("$localKey:tokens", recall.tokens).putInt("$localKey:perCall", recall.perCall).commit()) { "记忆设置保存失败，请重试" }
        updated
    }

    internal fun companionRecallSettings(profile: String, session: String): com.nekobot.app.data.local.ai.CompanionRecallSettings {
        val key = companionRecallKey(profile, session)
        return com.nekobot.app.data.local.ai.CompanionRecallSettings(prefs.getInt("$key:rounds", 3), prefs.getInt("$key:tokens", 4000),
            prefs.getInt("$key:perCall", com.nekobot.app.data.local.ai.CompanionRecallBudget.PER_CALL_TOKENS))
            .let { it.copy(perCall = it.perCall.coerceAtMost(it.tokens)) }
    }

    internal fun companionConsolidationSettings(profile: String, session: String): com.nekobot.app.data.local.ai.CompanionConsolidationSettings {
        val key = companionRecallKey(profile, session)
        val d = com.nekobot.app.data.local.ai.CompanionConsolidationSettings()
        return com.nekobot.app.data.local.ai.CompanionConsolidationSettings(
            prefs.getBoolean("$key:consolidate_vector", d.vectorEnabled), prefs.getInt("$key:consolidate_recent", d.recent),
            prefs.getInt("$key:consolidate_trigger", d.trigger), prefs.getInt("$key:consolidate_existing", d.existing))
            .takeIf { it.valid() } ?: d
    }

    internal fun saveCompanionConsolidationSettings(profile: String, session: String, value: com.nekobot.app.data.local.ai.CompanionConsolidationSettings) {
        require(value.valid()) { "记忆整理数值不在有效范围内" }
        val key = companionRecallKey(profile, session)
        check(prefs.edit().putBoolean("$key:consolidate_vector", value.vectorEnabled).putInt("$key:consolidate_recent", value.recent)
            .putInt("$key:consolidate_trigger", value.trigger).putInt("$key:consolidate_existing", value.existing).commit()) { "记忆整理设置保存失败，请重试" }
    }

    internal fun saveCompanionRecallSettings(profile: String, session: String, value: com.nekobot.app.data.local.ai.CompanionRecallSettings) {
        require(value.valid()) { "回查轮数须为1至100，资料上限须为256至64000 Token，单次上限不能超过资料上限" }
        val key = companionRecallKey(profile, session)
        check(prefs.edit().putInt("$key:rounds", value.rounds).putInt("$key:tokens", value.tokens).putInt("$key:perCall", value.perCall).commit()) { "回查设置保存失败，请重试" }
    }

    internal fun companionRecallUsage(profile: String, session: String, turn: String): String? =
        prefs.getString(companionRecallKey(profile, session) + ":turn:" + com.nekobot.app.data.local.ai.CompanionMemoryPolicy.digest(turn), null)

    internal fun saveCompanionRecallUsage(profile: String, session: String, turn: String, value: String) {
        check(prefs.edit().putString(companionRecallKey(profile, session) + ":turn:" +
            com.nekobot.app.data.local.ai.CompanionMemoryPolicy.digest(turn), value).commit()) { "回查用量保存失败，已停止本次读取" }
    }

    /** 重新生成同一句回复时，这句话的回查额度回到满额。 */
    internal fun clearCompanionRecallUsage(profile: String, session: String, turn: String) {
        prefs.edit().remove(companionRecallKey(profile, session) + ":turn:" +
            com.nekobot.app.data.local.ai.CompanionMemoryPolicy.digest(turn)).commit()
    }

    internal fun clearCompanionRecallSession(profile: String, session: String) {
        val prefix = companionRecallKey(profile, session) + ":"
        prefs.edit().apply { prefs.all.keys.filter { it.startsWith(prefix) }.forEach(::remove) }.apply()
    }

    internal fun companionRequestSnapshot(profile: String, session: String): com.nekobot.app.data.local.ai.CompanionRequestSnapshot? =
        runCatching { gson.fromJson(prefs.getString(companionRecallKey(profile, session) + ":request", null),
            com.nekobot.app.data.local.ai.CompanionRequestSnapshot::class.java) }.getOrNull()

    internal fun saveCompanionRequestSnapshot(profile: String, session: String, value: com.nekobot.app.data.local.ai.CompanionRequestSnapshot) {
        prefs.edit().putString(companionRecallKey(profile, session) + ":request", gson.toJson(value)).apply()
    }

    fun companionConversionModel(profile: String): String? = prefs.getString("companion_conversion_model:$profile", null)
    fun setCompanionConversionModel(profile: String, id: String) {
        prefs.edit().putString("companion_conversion_model:$profile", id).apply()
    }

    var serverUrl: String
        get() = normalizeServerUrl(prefs.getString(KEY_SERVER_URL, DEFAULT_SERVER) ?: DEFAULT_SERVER)
        set(value) {
            // 规范化：去掉末尾斜杠 + 自动为 IPv6 主机加方括号
            prefs.edit().putString(KEY_SERVER_URL, normalizeServerUrl(value)).apply()
        }

    var token: String?
        get() = securePrefs.getString(KEY_TOKEN, prefs)
        set(value) {
            securePrefs.putString(KEY_TOKEN, value)
            prefs.edit().remove(KEY_TOKEN).apply()
        }

    var username: String
        get() = prefs.getString(KEY_USERNAME, "") ?: ""
        set(value) {
            prefs.edit().putString(KEY_USERNAME, value).apply()
        }

    // ==================== 登录记录（多账号） ====================

    /**
     * 读取所有已保存的登录记录（按保存时间倒序）。
     * 记录以 serverUrl + username 作为唯一键，重复登录会覆盖旧记录。
     */
    fun listLoginRecords(): List<LoginRecord> {
        val raw = securePrefs.getString(KEY_LOGIN_RECORDS, prefs) ?: return emptyList()
        return try {
            val type = object : TypeToken<List<JsonObject>>() {}.type
            val list: List<JsonObject> = gson.fromJson(raw, type)
            list.mapNotNull { obj ->
                try {
                    LoginRecord(
                        serverUrl = obj.get("serverUrl")?.asString ?: return@mapNotNull null,
                        username = obj.get("username")?.asString ?: return@mapNotNull null,
                        token = obj.get("token")?.asString ?: return@mapNotNull null,
                        savedAt = obj.get("savedAt")?.asLong ?: 0L
                    )
                } catch (_: Exception) { null }
            }.sortedByDescending { it.savedAt }
        } catch (_: Exception) { emptyList() }
    }

    /** 保存/更新一条登录记录（同 serverUrl+username 覆盖） */
    fun saveLoginRecord(server: String, user: String, tkn: String) {
        val normalized = normalizeServerUrl(server)
        val current = listLoginRecords().toMutableList()
        // 去重：同 server + user 视为同一条
        current.removeAll { it.serverUrl == normalized && it.username == user }
        current.add(LoginRecord(normalized, user, tkn))
        // 限制最多 10 条
        val toSave = current.sortedByDescending { it.savedAt }.take(10)
        securePrefs.putString(KEY_LOGIN_RECORDS, gson.toJson(toSave))
        prefs.edit().remove(KEY_LOGIN_RECORDS).apply()
    }

    /** 删除指定登录记录 */
    fun removeLoginRecord(server: String, user: String) {
        val normalized = normalizeServerUrl(server)
        val remaining = listLoginRecords().filterNot { it.serverUrl == normalized && it.username == user }
        securePrefs.putString(KEY_LOGIN_RECORDS, gson.toJson(remaining))
        prefs.edit().remove(KEY_LOGIN_RECORDS).apply()
    }

    /** 清空所有登录记录 */
    fun clearLoginRecords() {
        securePrefs.remove(KEY_LOGIN_RECORDS, prefs)
    }

    /** 运行模式：本地 / 服务器 */
    var appMode: AppMode
        get() {
            val raw = prefs.getString(KEY_APP_MODE, AppMode.LOCAL.name) ?: AppMode.LOCAL.name
            return runCatching { AppMode.valueOf(raw) }.getOrDefault(AppMode.LOCAL)
        }
        set(value) {
            prefs.edit().putString(KEY_APP_MODE, value.name).apply()
        }

    val isLocalMode: Boolean get() = appMode.isLocal

    /** 首次快速配置是否已经完成。已有模式或登录信息的用户不会再次看到引导。 */
    var quickSetupCompleted: Boolean
        get() = prefs.getBoolean(KEY_QUICK_SETUP_COMPLETED, hasExistingConfiguration())
        set(value) {
            prefs.edit().putBoolean(KEY_QUICK_SETUP_COMPLETED, value).apply()
        }

    private fun hasExistingConfiguration(): Boolean =
        prefs.contains(KEY_APP_MODE) ||
            prefs.contains(KEY_SERVER_URL) ||
            prefs.contains(KEY_USERNAME) ||
            !token.isNullOrBlank() ||
            listLoginRecords().isNotEmpty()

    /** Live 对话链路：传统 STT→LLM→TTS，或 Realtime 原生语音→语音。 */
    var livePipelineMode: LivePipelineMode
        get() = LivePipelineMode.fromStorage(prefs.getString(KEY_LIVE_PIPELINE_MODE, null))
        set(value) {
            prefs.edit().putString(KEY_LIVE_PIPELINE_MODE, value.name).apply()
        }

    /** 隐私锁：应用每次重新进入前必须通过系统生物识别。 */
    var appLockEnabled: Boolean
        get() = prefs.getBoolean(KEY_APP_LOCK_ENABLED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_APP_LOCK_ENABLED, value).apply()
        }

    /** 聊天底部输入栏的全局布局偏好。 */
    var chatInputLayoutMode: ChatInputLayoutMode
        get() = ChatInputLayoutMode.fromStorage(prefs.getString(KEY_CHAT_INPUT_LAYOUT, null))
        set(value) {
            prefs.edit().putString(KEY_CHAT_INPUT_LAYOUT, value.name).apply()
        }

    /** 首页“最近会话”是否包含手动归档的会话。 */
    private val _recentSessionsIncludeArchived = MutableStateFlow(
        prefs.getBoolean(KEY_RECENT_SESSIONS_INCLUDE_ARCHIVED, false)
    )
    val recentSessionsIncludeArchivedFlow: StateFlow<Boolean> =
        _recentSessionsIncludeArchived.asStateFlow()

    var recentSessionsIncludeArchived: Boolean
        get() = _recentSessionsIncludeArchived.value
        set(value) {
            _recentSessionsIncludeArchived.value = value
            prefs.edit().putBoolean(KEY_RECENT_SESSIONS_INCLUDE_ARCHIVED, value).apply()
        }

    private val _openLatestSessionOnLaunch = MutableStateFlow(
        prefs.getBoolean(KEY_OPEN_LATEST_SESSION_ON_LAUNCH, false)
    )
    val openLatestSessionOnLaunchFlow: StateFlow<Boolean> =
        _openLatestSessionOnLaunch.asStateFlow()

    var openLatestSessionOnLaunch: Boolean
        get() = _openLatestSessionOnLaunch.value
        set(value) {
            _openLatestSessionOnLaunch.value = value
            prefs.edit().putBoolean(KEY_OPEN_LATEST_SESSION_ON_LAUNCH, value).apply()
        }

    /**
     * 消息生图前是否先用聊天模型把提示词改写为纯画面描述（默认开启）。
     *
     * 开启后可显著减少角色卡字段等说明文字被文生图模型画进图片的情况；
     * 未配置聊天模型或改写失败时自动回退到原始拼接提示词。
     */
    var messageImagePromptOptimizeEnabled: Boolean
        get() = prefs.getBoolean(KEY_MESSAGE_IMAGE_PROMPT_OPTIMIZE, true)
        set(value) {
            prefs.edit().putBoolean(KEY_MESSAGE_IMAGE_PROMPT_OPTIMIZE, value).apply()
        }

    /** 根据费用、延迟、上下文和任务复杂度动态调整本地聊天模型顺序。 */
    var smartRoutingEnabled: Boolean
        get() = prefs.getBoolean(KEY_SMART_ROUTING_ENABLED, true)
        set(value) {
            prefs.edit().putBoolean(KEY_SMART_ROUTING_ENABLED, value).apply()
        }

    /** 每日模型费用预算（美元）；0 表示不限制。 */
    var smartRoutingDailyBudgetUsd: Double
        get() = prefs.getString(KEY_SMART_ROUTING_DAILY_BUDGET, "0")
            ?.toDoubleOrNull()
            ?.coerceAtLeast(0.0)
            ?: 0.0
        set(value) {
            prefs.edit()
                .putString(KEY_SMART_ROUTING_DAILY_BUDGET, value.coerceAtLeast(0.0).toString())
                .apply()
        }

    var smartRoutingBudgetAlertState: String
        get() = prefs.getString(KEY_SMART_ROUTING_BUDGET_ALERT, "").orEmpty()
        set(value) {
            prefs.edit().putString(KEY_SMART_ROUTING_BUDGET_ALERT, value).apply()
        }

    // ============ Agent 运行配置 ============

    /** Agent 会话单轮最大工具调用次数（默认 150，范围 1-1000） */
    var agentMaxToolCalls: Int
        get() = prefs.getInt(KEY_AGENT_MAX_TOOL_CALLS, 150)
        set(value) = prefs.edit().putInt(KEY_AGENT_MAX_TOOL_CALLS, value.coerceIn(1, 1000)).apply()

    /**
     * 单轮 Agent 任务的 token 预算；0 表示不限。
     *
     * 与 [agentMaxToolCalls] 互补：轮数限制不了"每轮都很贵"的任务，
     * 这里给成本一个明确边界。超限时任务带进度收尾，用户回复「继续」可接着跑。
     */
    var agentRunTokenBudget: Int
        get() = prefs.getInt(KEY_AGENT_RUN_TOKEN_BUDGET, 0)
        set(value) = prefs.edit().putInt(KEY_AGENT_RUN_TOKEN_BUDGET, value.coerceAtLeast(0)).apply()

    /** 单轮 Agent 任务的墙钟时限（分钟）；0 表示不限。默认 120 分钟。 */
    var agentRunTimeoutMinutes: Int
        get() = prefs.getInt(KEY_AGENT_RUN_TIMEOUT_MINUTES, 120)
        set(value) = prefs.edit().putInt(KEY_AGENT_RUN_TIMEOUT_MINUTES, value.coerceAtLeast(0)).apply()

    /** 单轮 Agent 任务的费用上限（美元）；0 表示不限。按当前模型单价估算。 */
    var agentRunCostBudgetUsd: Double
        get() = prefs.getString(KEY_AGENT_RUN_COST_BUDGET_USD, "0")?.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
        set(value) = prefs.edit().putString(KEY_AGENT_RUN_COST_BUDGET_USD, value.coerceAtLeast(0.0).toString()).apply()

    /** 新建本地 Agent 会话是否默认启用 YOLO；默认关闭。 */
    var agentDefaultYoloEnabled: Boolean
        get() = prefs.getBoolean(KEY_AGENT_DEFAULT_YOLO_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_AGENT_DEFAULT_YOLO_ENABLED, value).apply()

    /**
     * 所有「返回文本内容」的 Agent 工具的统一输出字符上限。默认 50000。
     *
     * 同时作为默认值与硬上限：工具调用参数里的 `max_chars` 只能在这个值以内生效，
     * 缺省或传 0 都按本值处理。这样用户不必逐个工具去猜上限，
     * 而模型也无法绕过设置把整个文件/网页塞进上下文。范围见 [AgentToolLimits]。
     */
    var agentToolOutputChars: Int
        get() = prefs.getInt(KEY_AGENT_TOOL_OUTPUT_CHARS, AgentToolLimits.DEFAULT_TOOL_OUTPUT_CHARS)
        set(value) = prefs.edit().putInt(
            KEY_AGENT_TOOL_OUTPUT_CHARS,
            value.coerceIn(AgentToolLimits.MIN_TOOL_OUTPUT_CHARS, AgentToolLimits.MAX_TOOL_OUTPUT_CHARS)
        ).apply()

    /**
     * 进度卡里工具参数预览与工具结果预览的统一字符上限。默认 3000。
     *
     * 主 Agent 与子代理共用同一个值，避免出现"子代理卡片参数明显更短/结果完全没截断"的错位。
     */
    var agentProgressPreviewChars: Int
        get() = prefs.getInt(
            KEY_AGENT_PROGRESS_PREVIEW_CHARS,
            AgentToolLimits.DEFAULT_PROGRESS_PREVIEW_CHARS
        )
        set(value) = prefs.edit().putInt(
            KEY_AGENT_PROGRESS_PREVIEW_CHARS,
            value.coerceIn(
                AgentToolLimits.MIN_PROGRESS_PREVIEW_CHARS,
                AgentToolLimits.MAX_PROGRESS_PREVIEW_CHARS
            )
        ).apply()

    // ============ Subagent 子代理配置 ============

    /** 是否对 Agent 会话暴露 subagent 工具（AI 可调用子代理执行任务）。默认开启。 */
    var subagentEnabled: Boolean
        get() = prefs.getBoolean(KEY_SUBAGENT_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_SUBAGENT_ENABLED, value).apply()

    /** 子代理最大嵌套深度（0 禁止委派，默认 3）。用于防止无限递归。 */
    var subagentMaxDepth: Int
        get() = prefs.getInt(KEY_SUBAGENT_MAX_DEPTH, 3)
        set(value) = prefs.edit().putInt(KEY_SUBAGENT_MAX_DEPTH, value.coerceIn(0, 10)).apply()

    /** 单个子代理内允许多少次工具调用迭代（默认 60，范围 1-500）。 */
    var subagentMaxToolCalls: Int
        get() = prefs.getInt(KEY_SUBAGENT_MAX_TOOL_CALLS, 60)
        set(value) = prefs.edit().putInt(KEY_SUBAGENT_MAX_TOOL_CALLS, value.coerceIn(1, 500)).apply()

    /** 同时运行的后台子代理上限（1-10，默认 3）。超限时新的后台任务会被拒绝。 */
    var subagentMaxBackgroundRuns: Int
        get() = prefs.getInt(KEY_SUBAGENT_MAX_BACKGROUND_RUNS, 3)
        set(value) = prefs.edit().putInt(KEY_SUBAGENT_MAX_BACKGROUND_RUNS, value.coerceIn(1, 10)).apply()

    /** 子代理默认是否后台运行（AI 未显式指定 run_in_background 时使用）。 */
    var subagentDefaultBackground: Boolean
        get() = prefs.getBoolean(KEY_SUBAGENT_DEFAULT_BACKGROUND, false)
        set(value) = prefs.edit().putBoolean(KEY_SUBAGENT_DEFAULT_BACKGROUND, value).apply()

    /**
     * 后台任务（后台子代理 / 后台命令）完成时是否自动唤醒空闲会话，默认开启。
     *
     * 唤醒 = 会话空闲时收到后台任务通知，自动开一轮新的 Agent 运行处理通知并汇报结果；
     * 关闭后回退为旧行为：通知仅在会话运行中插队注入，空闲时等用户下次发消息。
     */
    var agentWakeOnNotice: Boolean
        get() = prefs.getBoolean(KEY_AGENT_WAKE_ON_NOTICE, true)
        set(value) = prefs.edit().putBoolean(KEY_AGENT_WAKE_ON_NOTICE, value).apply()

    /**
     * Agent 网络访问总开关，默认开启。
     *
     * 本地 Linux 沙盒（PRoot）无法真正隔离网络，因此在策略层兜底：关闭后联网类工具
     * （http_get / search_web / browser_use / download_file 等）会被直接拒绝，而不是执行后再报错。
     */
    var agentNetworkAccessEnabled: Boolean
        get() = prefs.getBoolean(KEY_AGENT_NETWORK_ACCESS, true)
        set(value) = prefs.edit().putBoolean(KEY_AGENT_NETWORK_ACCESS, value).apply()

    /**
     * Agent 悬浮窗，默认开启。
     *
     * 开启后，Agent 使用 Android 工具时会在其他应用上方显示 AI 思考与工具名；
     * 悬浮窗带 FLAG_SECURE，不会被截图（含 Agent 自己的 android_screenshot）捕获。
     * 需要系统悬浮窗权限，未授权时设置页提供授权入口。
     */
    var agentOverlayEnabled: Boolean
        get() = prefs.getBoolean(KEY_AGENT_OVERLAY_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_AGENT_OVERLAY_ENABLED, value).apply()

    /** 悬浮窗位置与折叠状态，编码为 "x,y,collapsed(0/1)"；空串表示使用默认位置。 */
    var agentOverlayPlacement: String
        get() = prefs.getString(KEY_AGENT_OVERLAY_PLACEMENT, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_AGENT_OVERLAY_PLACEMENT, value).apply()

    /**
     * 无障碍排除的应用包名集合，默认空（不排除任何应用）。
     *
     * Agent 在这些应用处于前台时会被直接拒绝读取界面树、截图、点击与输入，
     * 用于把银行、支付、密码管理等应用挡在自动化之外——提示注入一旦成功，
     * 无障碍能力可以读取任意界面并模拟点击，仅靠逐次确认不足以约束。
     */
    var agentAccessibilityExcludedPackages: Set<String>
        get() = prefs.getString(KEY_AGENT_ACCESSIBILITY_EXCLUDED, "")
            .orEmpty()
            .split('\n')
            .map(String::trim)
            .filter(String::isNotEmpty)
            .toSet()
        set(value) {
            val normalized = value.map(String::trim)
                .filter(String::isNotEmpty)
                .distinct()
                .joinToString("\n")
            prefs.edit().putString(KEY_AGENT_ACCESSIBILITY_EXCLUDED, normalized).apply()
        }

    /** 指定包名是否在无障碍排除列表中。 */
    fun isAccessibilityPackageExcluded(packageName: String?): Boolean {
        val name = packageName?.trim().orEmpty()
        return name.isNotEmpty() && name in agentAccessibilityExcludedPackages
    }

    /**
     * 是否在 Agent 回合结束后自动把值得长期记住的内容写入全局 Agent 记忆。默认开启。
     *
     * 抽取在后台异步执行、按小节标题去重，失败不影响主流程。
     */
    var agentAutoMemoryEnabled: Boolean
        get() = prefs.getBoolean(KEY_AGENT_AUTO_MEMORY, true)
        set(value) = prefs.edit().putBoolean(KEY_AGENT_AUTO_MEMORY, value).apply()

    /**
     * 自动长期记忆的触发间隔（轮）：首轮必定抽取，此后每 N 轮抽取一次。
     *
     * 写入时收敛到 [AGENT_MEMORY_INTERVAL_OPTIONS]：选项之外的旧值或非法值一律回落到默认值，
     * 避免界面显示与实际行为不一致。
     */
    var agentMemoryInterval: Int
        get() = prefs.getInt(KEY_AGENT_MEMORY_INTERVAL, DEFAULT_AGENT_MEMORY_INTERVAL)
            .takeIf { it in AGENT_MEMORY_INTERVAL_OPTIONS }
            ?: DEFAULT_AGENT_MEMORY_INTERVAL
        set(value) {
            val normalized = value.takeIf { it in AGENT_MEMORY_INTERVAL_OPTIONS }
                ?: DEFAULT_AGENT_MEMORY_INTERVAL
            prefs.edit().putInt(KEY_AGENT_MEMORY_INTERVAL, normalized).apply()
        }

    /**
     * 读取某会话最近一次自动长期记忆的改动条数；没有记录时返回 -1。
     *
     * 与自动 Skill 提示同形态：仅供聊天界面把后台写入结果**持久显示**出来，
     * 让用户知道记忆被改了，而不是一个可配置项。
     */
    fun getAgentMemoryNotice(sessionId: String): Int =
        prefs.getInt("agent_auto_memory_notice_$sessionId", -1)

    /** 保存自动记忆改动条数，供聊天界面持久显示。 */
    fun setAgentMemoryNotice(sessionId: String, changedItems: Int) {
        if (sessionId.isBlank()) return
        prefs.edit().putInt("agent_auto_memory_notice_$sessionId", changedItems).apply()
    }

    /**
     * 保存触发本次记忆抽取的回复正文（锚点）。
     *
     * 提示要停在"发生记忆的那条消息"下面，因此除了条数还要记住是哪条回复触发的；
     * 重新进入会话、消息列表重新加载后，界面靠这段正文把提示放回原处。
     * 只存正文前缀：整条回复可能很长，而锚点只需要够区分即可。
     */
    fun setAgentMemoryNoticeAnchor(sessionId: String, assistantContent: String) {
        if (sessionId.isBlank()) return
        val anchor = assistantContent.trim().take(AGENT_NOTICE_ANCHOR_CHARS)
        prefs.edit().putString("agent_auto_memory_anchor_$sessionId", anchor).apply()
    }

    /** 读取触发本次记忆抽取的回复正文锚点；没有记录时返回空串。 */
    fun getAgentMemoryNoticeAnchor(sessionId: String): String =
        prefs.getString("agent_auto_memory_anchor_$sessionId", "").orEmpty()

    /** 清除某会话的自动记忆提示（删除会话时调用，避免残留无用键）。 */
    fun clearAgentMemoryNotice(sessionId: String) {
        prefs.edit()
            .remove("agent_auto_memory_notice_$sessionId")
            .remove("agent_auto_memory_anchor_$sessionId")
            .remove("agent_auto_memory_turn_$sessionId")
            .apply()
    }

    /**
     * 读取某会话已完成的对话轮数（用于「首轮 + 每 N 轮」触发记忆抽取）。
     *
     * 持久化而非只放内存：进程被杀后重进会话，间隔计数不会从头再来，
     * 否则每次冷启动都会把下一轮当成首轮而多抽一次。
     */
    fun getAgentMemoryTurnCount(sessionId: String): Int =
        prefs.getInt("agent_auto_memory_turn_$sessionId", 0).coerceAtLeast(0)

    /** 递增并保存某会话的对话轮数，返回递增后的值。 */
    fun incrementAgentMemoryTurnCount(sessionId: String): Int {
        if (sessionId.isBlank()) return 0
        val next = getAgentMemoryTurnCount(sessionId) + 1
        prefs.edit().putInt("agent_auto_memory_turn_$sessionId", next).apply()
        return next
    }

    /**
     * 是否已经就「旧版全局记忆要不要迁移到当前数据库」询问过用户。
     *
     * 用户做出选择（迁移或留空）后置为 true，此后不再询问——即使该 Profile
     * 的记忆仍是空的，也不会把旧内容塞回去。
     */
    var agentMemoryMigrationAsked: Boolean
        get() = prefs.getBoolean(KEY_AGENT_MEMORY_MIGRATION_ASKED, false)
        set(value) = prefs.edit().putBoolean(KEY_AGENT_MEMORY_MIGRATION_ASKED, value).apply()

    /**
     * 是否在 Agent 会话中自动把可复用的做法沉淀成 Skill。默认开启。
     *
     * 触发采用计数式（参考 Hermes 的 creation_nudge_interval）：单轮工具调用达到复杂度阈值，
     * 或累计工具调用达到间隔时后台审查一次；用户明确要求沉淀时立即审查。关闭后完全停用。
     */
    var agentAutoSkillEnabled: Boolean
        get() = prefs.getBoolean(KEY_AGENT_AUTO_SKILL, true)
        set(value) = prefs.edit().putBoolean(KEY_AGENT_AUTO_SKILL, value).apply()

    /**
     * 读取某会话自上次技能沉淀审查以来累计的工具调用数。
     *
     * 与 Hermes 的 `_iters_since_skill` 同义：跨轮累积，触发审查后清零。
     */
    fun getAgentSkillReviewProgress(sessionId: String): Int =
        prefs.getInt("agent_skill_review_progress_$sessionId", 0).coerceAtLeast(0)

    /** 保存技能沉淀审查进度（触发后写 0 表示已重置）。 */
    fun setAgentSkillReviewProgress(sessionId: String, toolCalls: Int) {
        prefs.edit()
            .putInt("agent_skill_review_progress_$sessionId", toolCalls.coerceAtLeast(0))
            .apply()
    }

    /**
     * 读取某会话最近一次自动沉淀结果（技能名 + 是否新建）；没有则返回 null。
     *
     * 聊天界面的沉淀提示按此持久化显示：不自动消失，退出页面或重启后重新进入会话仍然可见。
     * 名称用 `\u0000` 分隔（技能名不允许包含控制字符，因此不会与名称本身冲突）。
     */
    fun getAgentSkillNotice(sessionId: String): Pair<String, Boolean>? {
        val raw = prefs.getString("agent_skill_notice_$sessionId", null) ?: return null
        val separator = raw.indexOf('\u0000')
        if (separator <= 0) return null
        return raw.substring(0, separator) to raw.substring(separator + 1).toBoolean()
    }

    /**
     * 保存自动沉淀结果，供聊天界面持久显示。
     *
     * [anchorContent] 是触发本次沉淀的回复正文（前缀）：提示要停在"发生沉淀的那条消息"
     * 下面，重新进入会话、消息列表重新加载后靠它把提示放回原处。
     */
    fun setAgentSkillNotice(
        sessionId: String,
        skillName: String,
        created: Boolean,
        anchorContent: String = ""
    ) {
        if (skillName.isBlank()) return
        val anchor = anchorContent.trim().take(AGENT_NOTICE_ANCHOR_CHARS)
        prefs.edit()
            .putString("agent_skill_notice_$sessionId", "$skillName\u0000$created")
            .putString("agent_skill_anchor_$sessionId", anchor)
            .apply()
    }

    /** 读取触发本次技能沉淀的回复正文锚点；没有记录时返回空串。 */
    fun getAgentSkillNoticeAnchor(sessionId: String): String =
        prefs.getString("agent_skill_anchor_$sessionId", "").orEmpty()

    /** 清除某会话的自动沉淀提示（删除会话时调用，避免残留无用键）。 */
    fun clearAgentSkillNotice(sessionId: String) {
        prefs.edit()
            .remove("agent_skill_notice_$sessionId")
            .remove("agent_skill_anchor_$sessionId")
            .remove("agent_skill_review_progress_$sessionId")
            .apply()
    }

    // ============ browser_use 浏览器工具配置 ============

    /**
     * browser_use 工具的默认 User-Agent 预设：mobile / desktop / custom。
     *
     * 模型仍可在会话内用 `set_user_agent` 临时覆盖，这里只决定新标签页的默认身份。
     */
    var browserUserAgentMode: String
        get() = prefs.getString(
            KEY_BROWSER_USER_AGENT_MODE,
            BrowserUserAgentMode.MOBILE.name
        )?.takeIf { value -> BrowserUserAgentMode.entries.any { it.name == value } }
            ?: BrowserUserAgentMode.MOBILE.name
        set(value) {
            val normalized = value.takeIf { candidate ->
                BrowserUserAgentMode.entries.any { it.name == candidate }
            } ?: BrowserUserAgentMode.MOBILE.name
            prefs.edit().putString(KEY_BROWSER_USER_AGENT_MODE, normalized).apply()
        }

    /** 自定义 User-Agent（仅 [browserUserAgentMode] 为 custom 时生效）。 */
    var browserCustomUserAgent: String
        get() = prefs.getString(KEY_BROWSER_CUSTOM_USER_AGENT, "").orEmpty()
        set(value) = prefs.edit()
            .putString(
                KEY_BROWSER_CUSTOM_USER_AGENT,
                value.take(LocalBrowserConfig.MAX_CUSTOM_USER_AGENT_CHARS)
            )
            .apply()

    /** 浏览器默认视口宽度（CSS 像素）。 */
    var browserViewportWidth: Int
        get() = prefs.getInt(
            KEY_BROWSER_VIEWPORT_WIDTH,
            LocalBrowserConfig.DEFAULT_VIEWPORT_WIDTH_CSS
        )
        set(value) = prefs.edit().putInt(
            KEY_BROWSER_VIEWPORT_WIDTH,
            value.coerceIn(
                LocalBrowserConfig.MIN_VIEWPORT_WIDTH_CSS,
                LocalBrowserConfig.MAX_VIEWPORT_WIDTH_CSS
            )
        ).apply()

    /** 浏览器默认视口高度（CSS 像素）。 */
    var browserViewportHeight: Int
        get() = prefs.getInt(
            KEY_BROWSER_VIEWPORT_HEIGHT,
            LocalBrowserConfig.DEFAULT_VIEWPORT_HEIGHT_CSS
        )
        set(value) = prefs.edit().putInt(
            KEY_BROWSER_VIEWPORT_HEIGHT,
            value.coerceIn(
                LocalBrowserConfig.MIN_VIEWPORT_HEIGHT_CSS,
                LocalBrowserConfig.MAX_VIEWPORT_HEIGHT_CSS
            )
        ).apply()

    /** 是否允许页面脚本执行（关闭后大量站点不可用，仅供排障）。 */
    var browserJavascriptEnabled: Boolean
        get() = prefs.getBoolean(KEY_BROWSER_JAVASCRIPT_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_BROWSER_JAVASCRIPT_ENABLED, value).apply()

    /** 是否自动加载页面图片（关闭后截图与预览只有文字排版）。 */
    var browserImagesEnabled: Boolean
        get() = prefs.getBoolean(KEY_BROWSER_IMAGES_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_BROWSER_IMAGES_ENABLED, value).apply()

    /** 浏览器单会话最多同时打开的标签页数量。 */
    var browserMaxTabs: Int
        get() = prefs.getInt(KEY_BROWSER_MAX_TABS, LocalBrowserConfig.DEFAULT_MAX_TABS)
        set(value) = prefs.edit().putInt(
            KEY_BROWSER_MAX_TABS,
            value.coerceIn(LocalBrowserConfig.MIN_MAX_TABS, LocalBrowserConfig.MAX_MAX_TABS)
        ).apply()

    // ============ Linux 沙盒镜像源 ============

    /**
     * 沙盒 apk 镜像源基地址（例如 `https://mirrors.tuna.tsinghua.edu.cn/alpine`）。
     *
     * 留空表示保持沙箱内既有 /etc/apk/repositories 不变（即官方源或用户手工配置）。
     */
    var sandboxApkMirror: String
        get() = prefs.getString(KEY_SANDBOX_APK_MIRROR, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_SANDBOX_APK_MIRROR, value.trim()).apply()

    /** 沙盒 pip 索引地址（写入 rootfs 的 /etc/pip.conf）；留空表示移除该配置。 */
    var sandboxPipMirror: String
        get() = prefs.getString(KEY_SANDBOX_PIP_MIRROR, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_SANDBOX_PIP_MIRROR, value.trim()).apply()

    /** 沙盒 npm registry 地址（写入 rootfs 的 /root/.npmrc）；留空表示移除该配置。 */
    var sandboxNpmMirror: String
        get() = prefs.getString(KEY_SANDBOX_NPM_MIRROR, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_SANDBOX_NPM_MIRROR, value.trim()).apply()

    // ============ 会话级命令授权记忆 ============

    /**
     * 读取某会话已持久化的“始终允许”授权指纹。
     *
     * 指纹由 `LocalExecAuthorizationManager` 生成：普通命令是命令名，高危多用途命令
     * 会带上子命令（`git status` ≠ `git push`），删除文件/插件安装等工具操作则是
     * `工具名 参数摘要`。
     */
    fun getSessionExecAllowRules(sessionId: String): Set<String> =
        decodeToolSet(prefs.getString("session_exec_allow_$sessionId", null)).orEmpty()

    /** 保存某会话的“始终允许”授权指纹。 */
    fun setSessionExecAllowRules(sessionId: String, rules: Set<String>) {
        val key = "session_exec_allow_$sessionId"
        prefs.edit().apply {
            if (rules.isEmpty()) remove(key) else putString(key, encodeToolSet(rules))
        }.apply()
    }

    /** 清除某会话的授权记忆（`/yolo off` 之外的“忘记已允许命令”入口）。 */
    fun clearSessionExecAllowRules(sessionId: String) {
        prefs.edit().remove("session_exec_allow_$sessionId").apply()
    }

    /** 读取某会话的 YOLO 模式状态。 */
    fun isSessionYoloEnabled(sessionId: String): Boolean =
        prefs.getBoolean("session_yolo_enabled_$sessionId", false)

    /** 保存某会话的 YOLO 模式状态，进程重启或 APK 更新后仍然有效。 */
    fun setSessionYoloEnabled(sessionId: String, enabled: Boolean) {
        prefs.edit().putBoolean("session_yolo_enabled_$sessionId", enabled).apply()
    }

    // ============ RAG 检索配置 ============

    /** 语义检索权重（0.0~1.0） */
    var ragSemanticWeight: Float
        get() = prefs.getFloat(KEY_RAG_SEMANTIC_WEIGHT, 0.88f)
        set(value) = prefs.edit().putFloat(KEY_RAG_SEMANTIC_WEIGHT, value.coerceIn(0f, 1f)).apply()

    /** 最终返回结果数 */
    var ragTopK: Int
        get() = prefs.getInt(KEY_RAG_TOP_K, 5)
        set(value) = prefs.edit().putInt(KEY_RAG_TOP_K, value.coerceIn(1, 20)).apply()

    /** MMR 多样性系数 */
    var ragMmrLambda: Float
        get() = prefs.getFloat(KEY_RAG_MMR_LAMBDA, 0.7f)
        set(value) = prefs.edit().putFloat(KEY_RAG_MMR_LAMBDA, value.coerceIn(0f, 1f)).apply()

    /** 是否启用重排 */
    var ragRerankEnabled: Boolean
        get() = prefs.getBoolean(KEY_RAG_RERANK_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_RAG_RERANK_ENABLED, value).apply()

    /** 最低得分阈值 */
    var ragScoreThreshold: Float
        get() = prefs.getFloat(KEY_RAG_SCORE_THRESHOLD, 0.01f)
        set(value) = prefs.edit().putFloat(KEY_RAG_SCORE_THRESHOLD, value.coerceAtLeast(0f)).apply()

    /** 是否启用引用标注 */
    var ragCitationEnabled: Boolean
        get() = prefs.getBoolean(KEY_RAG_CITATION_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_RAG_CITATION_ENABLED, value).apply()

    /**
     * 对话时是否自动检索知识库（默认开启）。
     *
     * 关闭后 AIPipeline 不再对每轮用户输入做 RAG 检索，避免无关对话被知识库内容污染；
     * 知识库页面右上角搜索与手动检索入口不受影响。
     */
    var ragAutoSearchEnabled: Boolean
        get() = prefs.getBoolean(KEY_RAG_AUTO_SEARCH_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_RAG_AUTO_SEARCH_ENABLED, value).apply()

    /** 读取完整 RAG 配置 */
    fun getRagConfig() = com.nekobot.app.data.local.knowledge.RagConfig(
        semanticWeight = ragSemanticWeight,
        topK = ragTopK,
        mmrLambda = ragMmrLambda,
        rerankEnabled = ragRerankEnabled,
        scoreThreshold = ragScoreThreshold,
        citationEnabled = ragCitationEnabled,
        autoSearchEnabled = ragAutoSearchEnabled
    )

    // ==================== A/B 测试配置 ====================

    var abTestEnabled: Boolean
        get() = prefs.getBoolean(KEY_AB_TEST_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_AB_TEST_ENABLED, value).apply()

    var abTestSplitRatio: Float
        get() = prefs.getFloat(KEY_AB_TEST_SPLIT_RATIO, 0.5f)
        set(value) = prefs.edit().putFloat(KEY_AB_TEST_SPLIT_RATIO, value.coerceIn(0f, 1f)).apply()

    var abTestControlModelId: String?
        get() = prefs.getString(KEY_AB_TEST_CONTROL_MODEL, null)
        set(value) = prefs.edit().putString(KEY_AB_TEST_CONTROL_MODEL, value).apply()

    var abTestExperimentModelId: String?
        get() = prefs.getString(KEY_AB_TEST_EXPERIMENT_MODEL, null)
        set(value) = prefs.edit().putString(KEY_AB_TEST_EXPERIMENT_MODEL, value).apply()

    var abTestName: String
        get() = prefs.getString(KEY_AB_TEST_NAME, "default") ?: "default"
        set(value) = prefs.edit().putString(KEY_AB_TEST_NAME, value).apply()

    fun getAbTestConfig() = com.nekobot.app.data.local.ai.AbTestConfig(
        enabled = abTestEnabled,
        splitRatio = abTestSplitRatio,
        controlModelId = abTestControlModelId,
        experimentModelId = abTestExperimentModelId,
        testName = abTestName
    )

    // ==================== 无障碍配置 ====================

    /** 是否跟随系统字号设置 */
    var followSystemFontScale: Boolean
        get() = prefs.getBoolean(KEY_FOLLOW_SYSTEM_FONT, false)
        set(value) = prefs.edit().putBoolean(KEY_FOLLOW_SYSTEM_FONT, value).apply()

    /** 负一屏统计组件顺序；显示状态单独保存在 [statsDashboardHiddenWidgets]。 */
    var statsDashboardWidgetOrder: List<String>
        get() {
            val saved = prefs.getString(KEY_STATS_DASHBOARD_ORDER, null)
                ?.let { raw ->
                    runCatching {
                        val type = object : TypeToken<List<String>>() {}.type
                        gson.fromJson<List<String>>(raw, type)
                    }.getOrNull()
                }
                .orEmpty()
                .filter { it in DEFAULT_STATS_DASHBOARD_WIDGET_ORDER }
                .distinct()
            if (saved == LEGACY_DEFAULT_STATS_DASHBOARD_WIDGET_ORDER) {
                return DEFAULT_STATS_DASHBOARD_WIDGET_ORDER
            }
            return saved + DEFAULT_STATS_DASHBOARD_WIDGET_ORDER.filterNot(saved::contains)
        }
        set(value) {
            val normalized = value
                .filter { it in DEFAULT_STATS_DASHBOARD_WIDGET_ORDER }
                .distinct() + DEFAULT_STATS_DASHBOARD_WIDGET_ORDER.filterNot(value::contains)
            prefs.edit().putString(KEY_STATS_DASHBOARD_ORDER, gson.toJson(normalized)).apply()
        }

    var statsDashboardHiddenWidgets: Set<String>
        get() {
            val savedHidden = prefs.getStringSet(KEY_STATS_DASHBOARD_HIDDEN, null)
            val savedVersion = prefs.getInt(KEY_STATS_DASHBOARD_HIDDEN_VERSION, 0)
            val validWidgets = DEFAULT_STATS_DASHBOARD_WIDGET_ORDER.toSet()

            // 新用户：按默认隐藏列表初始化
            if (savedHidden == null) {
                val initialHidden = DEFAULT_HIDDEN_WIDGETS.filter { it in validWidgets }.toSet()
                prefs.edit()
                    .putStringSet(KEY_STATS_DASHBOARD_HIDDEN, initialHidden)
                    .putInt(KEY_STATS_DASHBOARD_HIDDEN_VERSION, STATS_DASHBOARD_WIDGET_VERSION)
                    .apply()
                return initialHidden
            }

            val hidden = savedHidden.filterTo(linkedSetOf()) { it in validWidgets }

            // 老用户升级：将新增的小组件自动加入隐藏列表
            if (savedVersion < STATS_DASHBOARD_WIDGET_VERSION) {
                val newWidgets = (savedVersion + 1..STATS_DASHBOARD_WIDGET_VERSION)
                    .flatMap { WIDGETS_ADDED_IN_VERSION[it].orEmpty() }
                    .filter { it in validWidgets }
                hidden.addAll(newWidgets)
                prefs.edit()
                    .putStringSet(KEY_STATS_DASHBOARD_HIDDEN, hidden)
                    .putInt(KEY_STATS_DASHBOARD_HIDDEN_VERSION, STATS_DASHBOARD_WIDGET_VERSION)
                    .apply()
            }

            return hidden
        }
        set(value) {
            val validWidgets = DEFAULT_STATS_DASHBOARD_WIDGET_ORDER.toSet()
            prefs.edit()
                .putStringSet(
                    KEY_STATS_DASHBOARD_HIDDEN,
                    value.filterTo(linkedSetOf()) { it in validWidgets }
                )
                .putInt(KEY_STATS_DASHBOARD_HIDDEN_VERSION, STATS_DASHBOARD_WIDGET_VERSION)
                .apply()
        }

    /** 高频角色组件排序：SESSIONS / TOKENS。 */
    var statsCharacterRankingMode: String
        get() = prefs.getString(KEY_STATS_CHARACTER_RANKING_MODE, "TOKENS") ?: "TOKENS"
        set(value) {
            prefs.edit().putString(
                KEY_STATS_CHARACTER_RANKING_MODE,
                if (value == "SESSIONS") "SESSIONS" else "TOKENS"
            ).apply()
        }

    /** 角色列表视图模式：LIST / GRID，持久化用户选择 */
    var characterViewMode: String
        get() = prefs.getString(KEY_CHARACTER_VIEW_MODE, "LIST") ?: "LIST"
        set(value) {
            prefs.edit().putString(KEY_CHARACTER_VIEW_MODE, value).apply()
        }

    // ============ 会话页欢迎区 ============

    /**
     * 首页欢迎形象：空串表示应用图标，否则为角色 ID（使用角色立绘）。
     *
     * 用 StateFlow 承载：首页在非聚合模式下也要在选完形象后立刻换图换问候，
     * 直接读 SharedPreferences 不会触发重组。
     */
    private val _homeWelcomeCharacterId = MutableStateFlow(
        prefs.getString(KEY_HOME_WELCOME_CHARACTER, "").orEmpty()
    )
    val homeWelcomeCharacterIdFlow: StateFlow<String> = _homeWelcomeCharacterId.asStateFlow()

    var homeWelcomeCharacterId: String
        get() = _homeWelcomeCharacterId.value
        set(value) {
            _homeWelcomeCharacterId.value = value
            prefs.edit().putString(KEY_HOME_WELCOME_CHARACTER, value).apply()
        }

    /**
     * 旧版首页欢迎立绘的方形取景：`角色ID|方形边长占图片宽度比例|centerX|centerY`。
     *
     * 新版本改成按角色保存的 [setPortraitFraming]，这里只作为迁移来源读取，
     * 不再写入；[portraitFramingValue] 会把旧值换算成新格式。
     */
    var homePortraitCrop: String
        get() = prefs.getString(KEY_HOME_PORTRAIT_CROP, "").orEmpty()
        set(value) {
            prefs.edit().putString(KEY_HOME_PORTRAIT_CROP, value).apply()
        }

    /**
     * 每个角色一套立绘取景（`角色ID -> "zoom|centerX|centerY"`）。
     *
     * 首页 banner 与角色聊天模式卡共用这一份，所以同一张立绘在两处的取景一致；
     * 用 StateFlow 承载：在任意一处调完取景，另一处立即同步。
     */
    private val _characterPortraitFramings = MutableStateFlow(
        readStringMap(KEY_CHARACTER_PORTRAIT_FRAMINGS)
    )
    val characterPortraitFramingsFlow: StateFlow<Map<String, String>> =
        _characterPortraitFramings.asStateFlow()

    /** 读取某角色的立绘取景原始串；没有设置过时返回空串。 */
    fun portraitFramingValue(characterId: String): String {
        if (characterId.isBlank()) return ""
        val saved = _characterPortraitFramings.value[characterId]
        if (!saved.isNullOrBlank()) return saved
        // 旧版只存了首页那一张的取景：若属于这个角色就继续沿用，避免升级后画面跳回默认
        val legacy = homePortraitCrop
        val parts = legacy.split('|')
        return if (parts.size == 4 && parts[0] == characterId) legacy else ""
    }

    /** 写入某角色的立绘取景；空串表示删除，恢复默认取景。 */
    fun setPortraitFraming(characterId: String, value: String) {
        if (characterId.isBlank()) return
        val next = _characterPortraitFramings.value.toMutableMap()
        if (value.isBlank()) next.remove(characterId) else next[characterId] = value
        _characterPortraitFramings.value = next
        prefs.edit().putString(KEY_CHARACTER_PORTRAIT_FRAMINGS, gson.toJson(next)).apply()
    }

    /** 读取 `Map<String, String>` 形式的偏好；格式错误时按空表处理。 */
    private fun readStringMap(key: String): Map<String, String> {
        val raw = prefs.getString(key, null)?.takeIf { it.isNotBlank() } ?: return emptyMap()
        val type = object : TypeToken<Map<String, String>>() {}.type
        return runCatching { gson.fromJson<Map<String, String>>(raw, type) }
            .getOrNull()
            ?.filterValues { it.isNotBlank() }
            .orEmpty()
    }

    /**
     * 最近展示过的问候语标识（"|" 分隔）。
     *
     * 只用来避免连续几次打开看到同一句，不做历史记录用途，最多保留最近 8 条。
     */
    var homeGreetingHistory: String
        get() = prefs.getString(KEY_HOME_GREETING_HISTORY, "").orEmpty()
        set(value) {
            prefs.edit().putString(KEY_HOME_GREETING_HISTORY, value).apply()
        }

    /** AI 生成的首页问候语（空串表示还没生成过，退回本地候选池）。 */
    var homeGreetingAiLine: String
        get() = prefs.getString(KEY_HOME_GREETING_AI_LINE, "").orEmpty()
        set(value) {
            prefs.edit().putString(KEY_HOME_GREETING_AI_LINE, value).apply()
        }

    /** 上一条 AI 问候语的缓存键：`角色|时段|生成时间戳`，用于判断是否还要重新生成。 */
    var homeGreetingAiKey: String
        get() = prefs.getString(KEY_HOME_GREETING_AI_KEY, "").orEmpty()
        set(value) {
            prefs.edit().putString(KEY_HOME_GREETING_AI_KEY, value).apply()
        }

    /** 新 Agent 会话欢迎页候选（一行一条，最多 4 条）。 */
    var agentWelcomeSuggestions: String
        get() = prefs.getString(KEY_AGENT_WELCOME_SUGGESTIONS, "").orEmpty()
        set(value) {
            prefs.edit().putString(KEY_AGENT_WELCOME_SUGGESTIONS, value).apply()
        }

    /** 欢迎候选的缓存键：`记忆哈希|语言`，记忆或语言变化后重新生成。 */
    var agentWelcomeKey: String
        get() = prefs.getString(KEY_AGENT_WELCOME_KEY, "").orEmpty()
        set(value) {
            prefs.edit().putString(KEY_AGENT_WELCOME_KEY, value).apply()
        }

    // ============ 会话页 banner ============

    /** banner 展示来源：LATEST（最新会话）/ PINNED（固定某个角色）。 */
    var homeBannerMode: String
        get() = prefs.getString(KEY_HOME_BANNER_MODE, HOME_BANNER_LATEST) ?: HOME_BANNER_LATEST
        set(value) {
            val normalized = if (value == HOME_BANNER_PINNED) HOME_BANNER_PINNED else HOME_BANNER_LATEST
            prefs.edit().putString(KEY_HOME_BANNER_MODE, normalized).apply()
        }

    /** 固定角色 ID（[homeBannerMode] 为 PINNED 时生效）。 */
    var homeBannerCharacterId: String
        get() = prefs.getString(KEY_HOME_BANNER_CHARACTER, "").orEmpty()
        set(value) {
            prefs.edit().putString(KEY_HOME_BANNER_CHARACTER, value).apply()
        }

    /** 固定角色在 banner 上展示的会话 ID（[homeBannerMode] 为 PINNED 时生效）。 */
    var homeBannerSessionId: String
        get() = prefs.getString(KEY_HOME_BANNER_SESSION, "").orEmpty()
        set(value) {
            prefs.edit().putString(KEY_HOME_BANNER_SESSION, value).apply()
        }

    /**
     * 首页是否把「继续上次」聚合进欢迎卡片（默认开启）。
     *
     * 关闭后恢复原来的独立会话 banner，欢迎区只保留问候与轻聊入口。
     */
    private val _homeBannerAggregated = MutableStateFlow(
        prefs.getBoolean(KEY_HOME_BANNER_AGGREGATED, true)
    )
    val homeBannerAggregatedFlow: StateFlow<Boolean> = _homeBannerAggregated.asStateFlow()

    var homeBannerAggregated: Boolean
        get() = _homeBannerAggregated.value
        set(value) {
            _homeBannerAggregated.value = value
            prefs.edit().putBoolean(KEY_HOME_BANNER_AGGREGATED, value).apply()
        }

    /** 首页形态：模式卡片 / 经典会话列表（高级选项里可切换）。 */
    private val _homeStyle = MutableStateFlow(
        HomeStyle.fromStorage(prefs.getString(KEY_HOME_STYLE, null))
    )
    val homeStyleFlow: StateFlow<HomeStyle> = _homeStyle.asStateFlow()

    var homeStyle: HomeStyle
        get() = _homeStyle.value
        set(value) {
            _homeStyle.value = value
            prefs.edit().putString(KEY_HOME_STYLE, value.name).apply()
        }

    /**
     * 首页引导是否已经走过一次。
     *
     * 新用户与升级后的老用户都是 false，首页会弹一次「模式卡片 / 会话列表」的选择引导。
     */
    private val _homeStyleChosen = MutableStateFlow(prefs.getBoolean(KEY_HOME_STYLE_CHOSEN, false))
    val homeStyleChosenFlow: StateFlow<Boolean> = _homeStyleChosen.asStateFlow()

    var homeStyleChosen: Boolean
        get() = _homeStyleChosen.value
        set(value) {
            _homeStyleChosen.value = value
            prefs.edit().putBoolean(KEY_HOME_STYLE_CHOSEN, value).apply()
        }

    /**
     * Agent 会话列表的展示方式：false = 按时间列表，true = 按工作集折叠分组。
     *
     * 会话页与「会话与模式」侧栏共用同一份偏好，切换后两处保持一致。
     */
    private val _agentSessionGroupByWorkspaceSet =
        MutableStateFlow(prefs.getBoolean(KEY_AGENT_GROUP_BY_WORKSPACE_SET, false))
    val agentSessionGroupByWorkspaceSetFlow: StateFlow<Boolean> =
        _agentSessionGroupByWorkspaceSet.asStateFlow()

    var agentSessionGroupByWorkspaceSet: Boolean
        get() = _agentSessionGroupByWorkspaceSet.value
        set(value) {
            _agentSessionGroupByWorkspaceSet.value = value
            prefs.edit().putBoolean(KEY_AGENT_GROUP_BY_WORKSPACE_SET, value).apply()
        }

    /**
     * 场景卡角色来源：
     * - AUTO：跟随最近一段会话的角色；
     * - CHARACTER：固定为 [homeWelcomeCharacterId] 指定的角色；
     * - NONE：不绑定角色，显示应用图标。
     *
     * 同样是可观察状态：换形象时来源会一起切换，卡片要跟着立即刷新。
     */
    private val _homeSceneSource = MutableStateFlow(
        prefs.getString(KEY_HOME_SCENE_SOURCE, null)?.let(::normalizeHomeSceneSource)
            // 旧版本只存了欢迎形象：有角色就按「指定角色」，否则跟随最近会话
            ?: if (_homeWelcomeCharacterId.value.isNotBlank()) {
                HOME_SCENE_SOURCE_CHARACTER
            } else {
                HOME_SCENE_SOURCE_AUTO
            }
    )
    val homeSceneSourceFlow: StateFlow<String> = _homeSceneSource.asStateFlow()

    var homeSceneSource: String
        get() = _homeSceneSource.value
        set(value) {
            val normalized = normalizeHomeSceneSource(value)
            _homeSceneSource.value = normalized
            prefs.edit().putString(KEY_HOME_SCENE_SOURCE, normalized).apply()
        }

    private fun normalizeHomeSceneSource(value: String): String = when (value) {
        HOME_SCENE_SOURCE_CHARACTER, HOME_SCENE_SOURCE_NONE -> value
        else -> HOME_SCENE_SOURCE_AUTO
    }

    /**
     * 首页轻聊草稿：`角色ID|会话ID|创建时间戳`，空串表示没有草稿。
     *
     * 草稿是「打开面板时新建、还没发过言」的场景会话；关闭面板时若仍没有用户消息，
     * 会连同会话一起回收，避免污染列表。
     */
    var homeQuickChatDraft: String
        get() = prefs.getString(KEY_HOME_QUICK_CHAT_DRAFT, "").orEmpty()
        set(value) {
            prefs.edit().putString(KEY_HOME_QUICK_CHAT_DRAFT, value).apply()
        }

    /** 轻聊面板底部的「聊天会记入会话与关系」说明是否已被用户关掉。 */
    var homeQuickChatHintDismissed: Boolean
        get() = prefs.getBoolean(KEY_HOME_QUICK_CHAT_HINT_DISMISSED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_HOME_QUICK_CHAT_HINT_DISMISSED, value).apply()
        }

    /** 世界书列表视图模式：LIST / GRID，持久化用户选择 */
    var worldBookViewMode: String
        get() = prefs.getString(KEY_WORLD_BOOK_VIEW_MODE, "LIST") ?: "LIST"
        set(value) {
            prefs.edit().putString(KEY_WORLD_BOOK_VIEW_MODE, if (value == "GRID") "GRID" else "LIST").apply()
        }

    /** 成就收藏视图模式：STANDARD / GRID_2X2，持久化用户选择。 */
    var achievementViewMode: String
        get() = prefs.getString(KEY_ACHIEVEMENT_VIEW_MODE, "STANDARD") ?: "STANDARD"
        set(value) {
            val normalized = if (value == "GRID_2X2") "GRID_2X2" else "STANDARD"
            prefs.edit().putString(KEY_ACHIEVEMENT_VIEW_MODE, normalized).apply()
        }

    /** 字体类型：system / serif / monospace / rounded / custom */
    var fontFamily: String
        get() = prefs.getString(KEY_FONT_FAMILY, FONT_FAMILY_SYSTEM) ?: FONT_FAMILY_SYSTEM
        set(value) {
            prefs.edit().putString(KEY_FONT_FAMILY, value).apply()
        }

    /** 自定义字体文件绝对路径（fontFamily == "custom" 时生效），null 表示未上传 */
    var customFontPath: String?
        get() = prefs.getString(KEY_CUSTOM_FONT_PATH, null)
        set(value) {
            prefs.edit().putString(KEY_CUSTOM_FONT_PATH, value).apply()
        }

    /** 自定义字体显示名（用于设置页展示），null 表示未上传 */
    var customFontName: String?
        get() = prefs.getString(KEY_CUSTOM_FONT_NAME, null)
        set(value) {
            prefs.edit().putString(KEY_CUSTOM_FONT_NAME, value).apply()
        }

    /** 字体缩放因子：以 16sp 正文字号为 1.0，可通过样式页按 1sp 精确调整。默认 17sp 正文。 */
    var fontScale: Float
        get() = prefs.getFloat(KEY_FONT_SCALE, DEFAULT_FONT_SCALE)
        set(value) {
            prefs.edit().putFloat(KEY_FONT_SCALE, value).apply()
        }

    /** 深浅色模式：system 跟随系统 / light 强制浅色 / dark 强制深色。 */
    var themeMode: String
        get() = prefs.getString(KEY_THEME_MODE, THEME_SYSTEM) ?: THEME_SYSTEM
        set(value) {
            val normalized = when (value) {
                THEME_LIGHT, THEME_DARK -> value
                else -> THEME_SYSTEM
            }
            prefs.edit().putString(KEY_THEME_MODE, normalized).apply()
        }

    /** 聊天背景来源：关闭 / 跟随当前会话立绘 / 自定义图片。 */
    var chatBackgroundMode: String
        get() = prefs.getString(KEY_CHAT_BACKGROUND_MODE, CHAT_BACKGROUND_NONE)
            ?.takeIf { it in CHAT_BACKGROUND_MODES }
            ?: CHAT_BACKGROUND_NONE
        set(value) {
            val normalized = value.takeIf { it in CHAT_BACKGROUND_MODES } ?: CHAT_BACKGROUND_NONE
            prefs.edit().putString(KEY_CHAT_BACKGROUND_MODE, normalized).apply()
        }

    /** 关系页插画独立保存，不随全局主题或聊天背景改变。 */
    var relationshipBackground: RelationshipBackground
        get() = RelationshipBackground.fromId(prefs.getString("relationship_background", null))
        set(value) { prefs.edit().putString("relationship_background", value.id).apply() }

    /** 已复制到应用私有目录的自定义聊天背景路径。 */
    var customChatBackgroundPath: String?
        get() = prefs.getString(KEY_CUSTOM_CHAT_BACKGROUND_PATH, null)
        set(value) {
            prefs.edit().putString(KEY_CUSTOM_CHAT_BACKGROUND_PATH, value).apply()
        }

    /** 自定义聊天背景原始文件名，仅用于设置页展示。 */
    var customChatBackgroundName: String?
        get() = prefs.getString(KEY_CUSTOM_CHAT_BACKGROUND_NAME, null)
        set(value) {
            prefs.edit().putString(KEY_CUSTOM_CHAT_BACKGROUND_NAME, value).apply()
        }

    /** 聊天背景显示强度，限制在 10%~60%，避免图片影响消息可读性。 */
    var chatBackgroundOpacity: Float
        get() = prefs.getFloat(KEY_CHAT_BACKGROUND_OPACITY, DEFAULT_CHAT_BACKGROUND_OPACITY)
            .coerceIn(MIN_CHAT_BACKGROUND_OPACITY, MAX_CHAT_BACKGROUND_OPACITY)
        set(value) {
            prefs.edit().putFloat(
                KEY_CHAT_BACKGROUND_OPACITY,
                value.coerceIn(MIN_CHAT_BACKGROUND_OPACITY, MAX_CHAT_BACKGROUND_OPACITY)
            ).apply()
        }

    /** 字体颜色覆盖：null 表示跟随主题，否则为颜色 hex 值如 "#FF6B6B" */
    var fontColorOverride: String?
        get() = prefs.getString(KEY_FONT_COLOR, null)
        set(value) {
            prefs.edit().putString(KEY_FONT_COLOR, value).apply()
        }

    /** 主题色覆盖：null 表示使用默认粉色，否则为颜色 hex 值如 "#8B6CFF" */
    var themeColorOverride: String?
        get() = prefs.getString(KEY_THEME_COLOR, null)
        set(value) {
            migrateMessageColor()
            prefs.edit().putString(KEY_THEME_COLOR, value).apply()
        }

    /** 首次升级保留旧用户气泡配色，之后主题色和气泡颜色互不联动。 */
    private fun migrateMessageColor() = synchronized(prefs) {
        if (!prefs.getBoolean(KEY_MESSAGE_COLOR_MIGRATED, false)) {
            prefs.edit().putString(KEY_MESSAGE_COLOR, prefs.getString(KEY_THEME_COLOR, null))
                .putBoolean(KEY_MESSAGE_COLOR_MIGRATED, true).apply()
        }
    }

    var messageColorOverride: String?
        get() { migrateMessageColor(); return prefs.getString(KEY_MESSAGE_COLOR, null) }
        set(value) { synchronized(prefs) {
            prefs.edit().putString(KEY_MESSAGE_COLOR, value).putBoolean(KEY_MESSAGE_COLOR_MIGRATED, true).apply()
        } }

    /** 普通会话 AI 回复独立配色；未设置时跟随官方深浅主题配色。 */
    var assistantMessageColorOverride: String?
        get() = prefs.getString(KEY_ASSISTANT_MESSAGE_COLOR, null)
        set(value) { prefs.edit().putString(KEY_ASSISTANT_MESSAGE_COLOR, value).apply() }

    /** Optional appearance effects; upgrades retain the original presentation. */
    var dynamicThinking: Boolean
        get() = prefs.getBoolean(KEY_DYNAMIC_THINKING, false)
        set(value) { prefs.edit().putBoolean(KEY_DYNAMIC_THINKING, value).apply() }

    var dynamicMessages: Boolean
        get() = prefs.getBoolean(KEY_DYNAMIC_MESSAGES, false)
        set(value) { prefs.edit().putBoolean(KEY_DYNAMIC_MESSAGES, value).apply() }

    val isLoggedIn: Boolean
        get() = when (appMode) {
            AppMode.LOCAL -> true  // 本地模式无需登录
            AppMode.SERVER -> !token.isNullOrEmpty() && serverUrl.isNotEmpty()
        }

    fun clearAuth() {
        securePrefs.remove(KEY_TOKEN, prefs)
    }

    /** 应用启动时主动迁移旧版本明文凭据，避免必须先打开对应页面才完成迁移。 */
    fun migrateSensitivePreferences() {
        token
        listLoginRecords()
        lastNbotcfgPassword
        wenku8Cookie
    }

    // ==================== nbotcfg 导入密码记忆 ====================

    /** 上次使用的 nbotcfg 导出/导入密码（用于自动填充，避免每次重新输入）。 */
    var lastNbotcfgPassword: String
        get() = securePrefs.getString(KEY_LAST_NBOTCFG_PWD, prefs).orEmpty()
        set(value) {
            securePrefs.putString(KEY_LAST_NBOTCFG_PWD, value.takeIf(String::isNotEmpty))
            prefs.edit().remove(KEY_LAST_NBOTCFG_PWD).apply()
        }

    // ==================== wenku8 轻小说 Cookie ====================

    /**
     * wenku8.net 登录 Cookie，用于 `/findbook`、`/hotnovel` 等轻小说命令。
     * 由 `/set_wenku_cookie` 命令写入；未设置时这些命令会提示先配置。
     */
    var wenku8Cookie: String
        get() = securePrefs.getString(KEY_WENKU8_COOKIE, prefs).orEmpty()
        set(value) {
            securePrefs.putString(KEY_WENKU8_COOKIE, value.takeIf(String::isNotEmpty))
            prefs.edit().remove(KEY_WENKU8_COOKIE).apply()
        }

    /** Exa MCP 网页搜索使用的可选 API Key，留空时按匿名方式请求。 */
    var exaApiKey: String
        get() = securePrefs.getString(KEY_EXA_API_KEY, prefs).orEmpty()
        set(value) {
            securePrefs.putString(KEY_EXA_API_KEY, value.takeIf(String::isNotEmpty))
            prefs.edit().remove(KEY_EXA_API_KEY).apply()
        }

    /**
     * wenku8 自定义 User-Agent。
     *
     * CloudFlare 的 cf_clearance 绑定获取时的 IP + UA，需保持一致。
     * 由 `/set_wenku_cookie <Cookie> || <UA>` 或内置 WebView 登录页写入。
     */
    var wenku8UserAgent: String
        get() = prefs.getString(KEY_WENKU8_USER_AGENT, "") ?: ""
        set(value) {
            prefs.edit().putString(KEY_WENKU8_USER_AGENT, value).apply()
        }

    // ==================== 本地 DB Profile 切换 ====================

    /**
     * 本地 db profile：用于支持多 db 切换。
     * - name: db 文件名（不含扩展，如 "nekobot_local"）
     * - displayName: 显示名
     * - source: 来源（local / imported）
     * - createdAt: 创建时间戳
     */
    data class DbProfile(
        val name: String,
        val displayName: String,
        val source: String,
        val createdAt: Long = System.currentTimeMillis()
    )

    /** 当前激活的 db profile 名（不含扩展名）。默认 "nekobot_local"。 */
    var activeDbName: String
        get() = prefs.getString(KEY_ACTIVE_DB_NAME, DEFAULT_DB_NAME) ?: DEFAULT_DB_NAME
        set(value) {
            prefs.edit().putString(KEY_ACTIVE_DB_NAME, value).apply()
        }

    /** 会话聊天队列按数据库隔离，避免导入相同会话 ID 时串用配置。 */
    fun getSessionChatModelOrder(sessionId: String, dbName: String = activeDbName): List<String> =
        runCatching {
            val raw = prefs.getString("session_chat_models_${dbName}_$sessionId", null)
                ?: return emptyList()
            Gson().fromJson(raw, Array<String>::class.java).toList().distinct()
        }.getOrDefault(emptyList())

    fun setSessionChatModelOrder(
        sessionId: String,
        order: List<String>,
        dbName: String = activeDbName
    ) {
        val key = "session_chat_models_${dbName}_$sessionId"
        prefs.edit().apply {
            if (order.isEmpty()) remove(key) else putString(key, Gson().toJson(order.distinct()))
        }.apply()
    }

    /** 列出所有已记录的 db profile。 */
    fun listDbProfiles(): List<DbProfile> {
        val raw = prefs.getString(KEY_DB_PROFILES, null) ?: return listOf(
            DbProfile(DEFAULT_DB_NAME, "默认本地数据库", "local", 0L)
        )
        return try {
            val type = object : TypeToken<List<JsonObject>>() {}.type
            val list: List<JsonObject> = gson.fromJson(raw, type)
            val profiles = list.mapNotNull { obj ->
                try {
                    DbProfile(
                        name = obj.get("name")?.asString ?: return@mapNotNull null,
                        displayName = obj.get("displayName")?.asString ?: obj.get("name")?.asString ?: "",
                        source = obj.get("source")?.asString ?: "local",
                        createdAt = obj.get("createdAt")?.asLong ?: 0L
                    )
                } catch (_: Exception) { null }
            }.toMutableList()
            // 始终确保默认 profile 存在
            if (profiles.none { it.name == DEFAULT_DB_NAME }) {
                profiles.add(0, DbProfile(DEFAULT_DB_NAME, "默认本地数据库", "local", 0L))
            }
            profiles
        } catch (_: Exception) {
            listOf(DbProfile(DEFAULT_DB_NAME, "默认本地数据库", "local", 0L))
        }
    }

    /** 保存/新增一个 db profile（按 name 去重）。 */
    fun saveDbProfile(profile: DbProfile) {
        val current = listDbProfiles().toMutableList()
        current.removeAll { it.name == profile.name }
        current.add(profile)
        prefs.edit().putString(KEY_DB_PROFILES, gson.toJson(current)).apply()
    }

    /** 删除指定 db profile（默认 profile 不可删除）。 */
    fun removeDbProfile(name: String) {
        if (name == DEFAULT_DB_NAME) return
        val remaining = listDbProfiles().filterNot { it.name == name }
        prefs.edit().putString(KEY_DB_PROFILES, gson.toJson(remaining)).apply()
        if (activeDbName == name) {
            activeDbName = DEFAULT_DB_NAME
        }
    }

    // ==================== 会话通知提醒 ====================

    /** 获取指定会话的通知提醒开关 */
    fun isSessionNotificationEnabled(sessionId: String): Boolean {
        return prefs.getBoolean("notif_$sessionId", false)
    }

    /** 设置指定会话的通知提醒开关 */
    fun setSessionNotificationEnabled(sessionId: String, enabled: Boolean) {
        prefs.edit().putBoolean("notif_$sessionId", enabled).apply()
    }

    /**
     * 是否已就系统通知权限向用户发起过请求。
     *
     * Android 13+ 的通知权限是运行时权限；Agent 等待提醒依赖它，启动时主动请求一次，
     * 避免用户从未打开会话通知开关时权限一直缺失、后台提醒静默失效。
     */
    var notificationPermissionAsked: Boolean
        get() = prefs.getBoolean("notif_permission_asked", false)
        set(value) {
            prefs.edit().putBoolean("notif_permission_asked", value).apply()
        }

    // ==================== 会话输入框草稿缓存 ====================

    /** 获取指定会话的输入框草稿（退出会话后保留） */
    fun getChatInputDraft(sessionId: String): String {
        return prefs.getString("chat_draft_$sessionId", "") ?: ""
    }

    /** 保存指定会话的输入框草稿 */
    fun setChatInputDraft(sessionId: String, text: String) {
        prefs.edit().putString("chat_draft_$sessionId", text).apply()
    }

    /** 清除指定会话的输入框草稿 */
    fun clearChatInputDraft(sessionId: String) {
        prefs.edit().remove("chat_draft_$sessionId").apply()
    }

    // ==================== 会话 Agent 工具集选择 ====================

    /**
     * 读取指定会话启用的工具 id 集合。
     * 返回 null 表示该会话未自定义（默认全部启用）。
     */
    fun getSessionToolSet(sessionId: String): Set<String>? {
        return decodeToolSet(prefs.getString("session_toolset_$sessionId", null))
    }

    /** 保存指定会话启用的工具 id 集合。 */
    fun setSessionToolSet(sessionId: String, enabled: Set<String>) {
        prefs.edit()
            .putString("session_toolset_$sessionId", encodeToolSet(enabled))
            .apply()
    }

    /**
     * 读取指定会话中被用户显式改动过的工具大类 id。
     *
     * 只用于动态大类（MCP）：未被改动过的动态大类默认启用，
     * 避免“用户先自定义工具集、之后才配置 MCP”导致新工具被静默禁用。
     */
    fun getSessionTouchedToolCategories(sessionId: String): Set<String>? {
        return decodeToolSet(prefs.getString("session_toolset_touched_$sessionId", null))
    }

    /** 保存指定会话被显式改动过的工具大类 id。 */
    fun setSessionTouchedToolCategories(sessionId: String, touched: Set<String>) {
        val key = "session_toolset_touched_$sessionId"
        prefs.edit().apply {
            if (touched.isEmpty()) remove(key) else putString(key, encodeToolSet(touched))
        }.apply()
    }

    /** 清除指定会话的工具集自定义记录（恢复全部启用）。 */
    fun clearSessionToolSet(sessionId: String) {
        prefs.edit()
            .remove("session_toolset_$sessionId")
            .remove("session_toolset_touched_$sessionId")
            .apply()
    }

    // ==================== 新会话默认工具集（全局） ====================

    /**
     * 读取「新会话默认工具集」。
     * 返回 null 表示未设置默认（新会话与未自定义的会话使用全部工具）。
     */
    fun getDefaultSessionToolSet(): Set<String>? {
        return decodeToolSet(prefs.getString(KEY_DEFAULT_SESSION_TOOLSET, null))
    }

    /** 保存「新会话默认工具集」。 */
    fun setDefaultSessionToolSet(enabled: Set<String>) {
        prefs.edit()
            .putString(KEY_DEFAULT_SESSION_TOOLSET, encodeToolSet(enabled))
            .apply()
    }

    /** 读取「新会话默认工具集」中被用户显式改动过的大类 id（语义同会话级）。 */
    fun getDefaultSessionTouchedToolCategories(): Set<String>? {
        return decodeToolSet(prefs.getString(KEY_DEFAULT_SESSION_TOOLSET_TOUCHED, null))
    }

    /** 保存「新会话默认工具集」中被显式改动过的大类 id。 */
    fun setDefaultSessionTouchedToolCategories(touched: Set<String>) {
        prefs.edit().apply {
            if (touched.isEmpty()) remove(KEY_DEFAULT_SESSION_TOOLSET_TOUCHED)
            else putString(KEY_DEFAULT_SESSION_TOOLSET_TOUCHED, encodeToolSet(touched))
        }.apply()
    }

    /** 清除「新会话默认工具集」（恢复为新会话默认全部启用）。 */
    fun clearDefaultSessionToolSet() {
        prefs.edit()
            .remove(KEY_DEFAULT_SESSION_TOOLSET)
            .remove(KEY_DEFAULT_SESSION_TOOLSET_TOUCHED)
            .apply()
    }

    // ==================== 自定义工具集模式 ====================

    /** 读取用户自定义的工具集模式列表（JSON 数组，损坏时返回空列表）。 */
    fun getCustomTtsVoices(modelId: String): List<com.nekobot.app.data.model.TtsVoice> =
        runCatching {
            Gson().fromJson<List<com.nekobot.app.data.model.TtsVoice>>(
                prefs.getString("custom_tts_voices_$modelId", "[]"),
                object : TypeToken<List<com.nekobot.app.data.model.TtsVoice>>() {}.type
            ).orEmpty()
        }.getOrDefault(emptyList())

    fun addCustomTtsVoice(modelId: String, voice: com.nekobot.app.data.model.TtsVoice) {
        val voices = getCustomTtsVoices(modelId).filterNot { it.id == voice.id } + voice
        prefs.edit().putString("custom_tts_voices_$modelId", Gson().toJson(voices)).apply()
    }

    fun getCustomToolSetModes(): List<CustomToolSetModeRecord> =
        ToolSetModeCatalog.decodeCustomModes(prefs.getString(KEY_CUSTOM_TOOLSET_MODES, null))

    /** 保存用户自定义的工具集模式列表；空列表时直接删除该键。 */
    fun setCustomToolSetModes(records: List<CustomToolSetModeRecord>) {
        prefs.edit().apply {
            if (records.isEmpty()) remove(KEY_CUSTOM_TOOLSET_MODES)
            else putString(KEY_CUSTOM_TOOLSET_MODES, ToolSetModeCatalog.encodeCustomModes(records))
        }.apply()
    }

    // ==================== 聊天快捷工具栏 ====================

    /**
     * 读取聊天快捷工具栏按钮顺序；null 表示从未自定义（使用默认按钮）。
     * 空数组是合法配置（用户清空了整排按钮），与 null 区分。
     */
    fun getChatQuickActions(): List<String>? {
        val raw = prefs.getString(KEY_CHAT_QUICK_ACTIONS, null) ?: return null
        return runCatching {
            val type = object : TypeToken<List<String>>() {}.type
            Gson().fromJson<List<String>>(raw, type)
        }.getOrNull()
    }

    /** 保存聊天快捷工具栏按钮顺序（空列表会写入空数组，与「未设置」区分）。 */
    fun setChatQuickActions(ids: List<String>) {
        prefs.edit().putString(KEY_CHAT_QUICK_ACTIONS, Gson().toJson(ids)).apply()
    }

    /** 聊天快捷工具栏是否处于折叠状态。 */
    var chatQuickActionsCollapsed: Boolean
        get() = prefs.getBoolean(KEY_CHAT_QUICK_ACTIONS_COLLAPSED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_CHAT_QUICK_ACTIONS_COLLAPSED, value).apply()
        }

    /** 获取对应会话类型的全局思考强度；Agent 与角色会话互不影响。 */
    fun companionReasoningEffort(profile: String, sessionId: String): com.nekobot.app.data.model.ReasoningEffort =
        reasoning.companionEffort(profile, sessionId)
    fun setCompanionReasoningEffort(profile: String, sessionId: String, value: com.nekobot.app.data.model.ReasoningEffort) {
        reasoning.setEffort(profile, sessionId, true, null, value)
    }

    /** 伴侣会话的自定义思考参数；未设置时沿用 Agent 全局的自定义参数。 */
    fun companionCustomReasoning(profile: String, sessionId: String): com.nekobot.app.data.model.CustomReasoningParam {
        return reasoning.companionCustom(profile, sessionId)
    }
    fun setCompanionCustomReasoning(profile: String, sessionId: String, value: com.nekobot.app.data.model.CustomReasoningParam) {
        reasoning.setCustom(profile, sessionId, true, null, value)
    }
    /** 全局自定义思考参数，Agent 与角色会话各一份，与思考强度同一作用域。 */
    fun getCustomReasoning(isAgentSession: Boolean): com.nekobot.app.data.model.CustomReasoningParam {
        return reasoning.globalCustom(isAgentSession)
    }
    fun setCustomReasoning(isAgentSession: Boolean, value: com.nekobot.app.data.model.CustomReasoningParam) {
        reasoning.setCustom("", "", false, if (isAgentSession) "agent" else "character", value)
    }
    /** 发送时按会话取自定义思考参数：伴侣会话按会话，其余按 Agent/角色全局。 */
    fun customReasoningFor(profile: String, sessionId: String, companionMode: Boolean, sessionMode: String?): com.nekobot.app.data.model.CustomReasoningParam =
        reasoning.custom(profile, sessionId, companionMode, sessionMode)

    fun reasoningEffortFor(profile: String, sessionId: String, companionMode: Boolean, sessionMode: String?) =
        reasoning.effort(profile, sessionId, companionMode, sessionMode)

    fun setReasoningEffortFor(profile: String, sessionId: String, companionMode: Boolean, sessionMode: String?,
        value: com.nekobot.app.data.model.ReasoningEffort) =
        reasoning.setEffort(profile, sessionId, companionMode, sessionMode, value)

    fun setCustomReasoningFor(profile: String, sessionId: String, companionMode: Boolean, sessionMode: String?,
        value: com.nekobot.app.data.model.CustomReasoningParam) =
        reasoning.setCustom(profile, sessionId, companionMode, sessionMode, value)

    /** Display only: never changes model settings or erases saved reasoning. */
    internal fun companionShowReasoning(profile: String, sessionId: String): Boolean =
        prefs.getBoolean(companionRecallKey(profile, sessionId) + ":show_reasoning", false)

    internal fun setCompanionShowReasoning(profile: String, sessionId: String, show: Boolean) {
        prefs.edit().putBoolean(companionRecallKey(profile, sessionId) + ":show_reasoning", show).apply()
    }

    /**
     * 2026-10-22 用户决定：取消“隐藏内心独白”，恒定显示。
     *
     * 返回值恒为 true。旧配置里 `:show_inner_monologue` 存的 true / false / 缺失、
     * 甚至被外部改坏成别的类型，都不再影响显示，也不迁移、不清理、不报错。
     * 读取只是为了兼容旧设置文件的读取路径（读不出来就当作没有旧值），不会改变结果。
     */
    internal fun companionShowInnerMonologue(profile: String, sessionId: String): Boolean =
        innerMonologueAlwaysVisible(
            runCatching {
                prefs.getBoolean(companionRecallKey(profile, sessionId) + ":show_inner_monologue", true)
            }.getOrNull()
        )

    /** “对话示例已停用”提示只显示一次；用户点“不再提示”后永久隐藏。 */
    internal fun companionExamplesNoticeDismissed(profile: String, sessionId: String): Boolean =
        prefs.getBoolean(companionRecallKey(profile, sessionId) + ":examples_notice_dismissed", false)

    internal fun setCompanionExamplesNoticeDismissed(profile: String, sessionId: String, dismissed: Boolean) {
        prefs.edit().putBoolean(companionRecallKey(profile, sessionId) + ":examples_notice_dismissed", dismissed).apply()
    }

    internal fun companionRelationshipNoticeToken(profile: String, sessionId: String): String? =
        prefs.getString(companionRecallKey(profile, sessionId) + ":relationship_notice", null)

    internal fun setCompanionRelationshipNoticeToken(profile: String, sessionId: String, token: String) {
        prefs.edit().putString(companionRecallKey(profile, sessionId) + ":relationship_notice", token).apply()
    }

    fun getReasoningEffort(isAgentSession: Boolean): com.nekobot.app.data.model.ReasoningEffort =
        reasoning.globalEffort(isAgentSession)

    /** 持久化对应会话类型的全局思考强度。 */
    fun setReasoningEffort(
        isAgentSession: Boolean,
        effort: com.nekobot.app.data.model.ReasoningEffort
    ) {
        reasoning.setEffort("", "", false, if (isAgentSession) "agent" else "character", effort)
    }

    /** 兼容旧调用方：未提供会话类型时按角色会话读取。 */
    @Deprecated("思考强度现在是全局设置")
    fun getReasoningEffort() = getReasoningEffort(isAgentSession = false)

    /** 兼容旧调用方：未提供会话类型时按角色会话保存。 */
    @Deprecated("思考强度现在是全局设置")
    fun setReasoningEffort(effort: com.nekobot.app.data.model.ReasoningEffort) =
        setReasoningEffort(isAgentSession = false, effort)

    /** 读取会话自动命名进度；没有旧记录时返回 null，由命名器从当前消息数恢复。 */
    fun getSessionAutoNamingState(sessionId: String): Pair<Boolean, Int>? {
        val countKey = "session_auto_name_count_$sessionId"
        if (!prefs.contains(countKey)) return null
        return prefs.getBoolean("session_auto_named_$sessionId", false) to
            prefs.getInt(countKey, 0).coerceAtLeast(0)
    }

    /** 持久化自动命名进度，避免进程或页面重建后只完成首次命名。 */
    fun setSessionAutoNamingState(sessionId: String, autoNamed: Boolean, messageCount: Int) {
        prefs.edit()
            .putBoolean("session_auto_named_$sessionId", autoNamed)
            .putInt("session_auto_name_count_$sessionId", messageCount.coerceAtLeast(0))
            .apply()
    }

    // ==================== 思考内容来源 ====================

    /**
     * 读取「思考内容来源」全局配置。
     *
     * 字段按英文逗号切分并 trim、去空、去重；全空回退默认候选。
     * 两个标记只做 trim，保留原文（不去引号），玩家填什么就按什么匹配。
     */
    fun thinkingSourceConfig(): ThinkingSourceConfig {
        val defaultFields = ThinkingSourceConfig.DEFAULT_FIELDS
        val rawFields = prefs.getString(
            KEY_THINKING_SOURCE_FIELDS,
            defaultFields.joinToString(",")
        ).orEmpty()
        return ThinkingSourceConfig(
            fields = parseThinkingSourceFields(rawFields),
            markerStart = prefs.getString(KEY_THINKING_SOURCE_MARKER_START, "").orEmpty().trim(),
            markerEnd = prefs.getString(KEY_THINKING_SOURCE_MARKER_END, "").orEmpty().trim()
        )
    }

    fun saveThinkingSourceConfig(config: ThinkingSourceConfig) {
        prefs.edit()
            .putString(KEY_THINKING_SOURCE_FIELDS, config.fields.joinToString(","))
            .putString(KEY_THINKING_SOURCE_MARKER_START, config.markerStart.trim())
            .putString(KEY_THINKING_SOURCE_MARKER_END, config.markerEnd.trim())
            .apply()
    }

    /** 恢复默认：删除三个键，读取时自动回落到默认候选与空标记。 */
    fun resetThinkingSourceConfig() {
        prefs.edit()
            .remove(KEY_THINKING_SOURCE_FIELDS)
            .remove(KEY_THINKING_SOURCE_MARKER_START)
            .remove(KEY_THINKING_SOURCE_MARKER_END)
            .apply()
    }

    companion object {
        private const val PREF_NAME = "nekobot_prefs"

        internal fun readLegacyCharacterThinking(context: Context) =
            CharacterThinkingPreferences(context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)).read()
        private const val KEY_THINKING_SOURCE_FIELDS = "thinking_source_fields"
        private const val KEY_THINKING_SOURCE_MARKER_START = "thinking_source_marker_start"
        private const val KEY_THINKING_SOURCE_MARKER_END = "thinking_source_marker_end"
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_TOKEN = "auth_token"
        private const val KEY_USERNAME = "username"
        private const val KEY_APP_MODE = "app_mode"
        private const val KEY_QUICK_SETUP_COMPLETED = "quick_setup_completed"
        private const val KEY_LOGIN_RECORDS = "login_records"
        private const val KEY_APP_LOCK_ENABLED = "app_lock_enabled"
        private const val KEY_CHAT_INPUT_LAYOUT = "chat_input_layout"
        private const val KEY_LIVE_PIPELINE_MODE = "live_pipeline_mode"
        private const val KEY_RECENT_SESSIONS_INCLUDE_ARCHIVED = "recent_sessions_include_archived"
        private const val KEY_OPEN_LATEST_SESSION_ON_LAUNCH = "open_latest_session_on_launch"
        private const val KEY_HOME_STYLE = "home_style"
        private const val KEY_HOME_STYLE_CHOSEN = "home_style_chosen"
        private const val KEY_AGENT_GROUP_BY_WORKSPACE_SET = "agent_group_by_workspace_set"
        private const val KEY_MESSAGE_IMAGE_PROMPT_OPTIMIZE = "message_image_prompt_optimize_enabled"
        private const val KEY_SMART_ROUTING_ENABLED = "smart_routing_enabled"
        private const val KEY_REASONING_EFFORT_LEGACY = "reasoning_effort"
        private const val KEY_AGENT_REASONING_EFFORT = "reasoning_effort_agent"
        private const val KEY_CHARACTER_REASONING_EFFORT = "reasoning_effort_character"
        private const val KEY_AGENT_MAX_TOOL_CALLS = "agent_max_tool_calls"
        /** 单轮 Agent 任务预算：token（0=不限）与墙钟分钟（0=不限）。 */
        private const val KEY_AGENT_RUN_TOKEN_BUDGET = "agent_run_token_budget"
        private const val KEY_AGENT_RUN_TIMEOUT_MINUTES = "agent_run_timeout_minutes"
        private const val KEY_AGENT_RUN_COST_BUDGET_USD = "agent_run_cost_budget_usd"
        private const val KEY_AGENT_DEFAULT_YOLO_ENABLED = "agent_default_yolo_enabled"
        /** 新会话默认工具集（全局）：未单独自定义过工具集的会话沿用它。 */
        private const val KEY_DEFAULT_SESSION_TOOLSET = "default_session_toolset"
        private const val KEY_DEFAULT_SESSION_TOOLSET_TOUCHED = "default_session_toolset_touched"
        /** 用户自定义的工具集模式（JSON 数组）。 */
        private const val KEY_CUSTOM_TOOLSET_MODES = "custom_toolset_modes"
        /** 聊天快捷工具栏按钮顺序（JSON 数组）与折叠状态。 */
        private const val KEY_CHAT_QUICK_ACTIONS = "chat_quick_actions"
        private const val KEY_CHAT_QUICK_ACTIONS_COLLAPSED = "chat_quick_actions_collapsed"
        private const val KEY_AGENT_TOOL_OUTPUT_CHARS = "agent_tool_output_chars"
        private const val KEY_AGENT_PROGRESS_PREVIEW_CHARS = "agent_progress_preview_chars"
        private const val KEY_SUBAGENT_ENABLED = "subagent_enabled"
        private const val KEY_SUBAGENT_MAX_DEPTH = "subagent_max_depth"
        private const val KEY_SUBAGENT_MAX_TOOL_CALLS = "subagent_max_tool_calls"
        private const val KEY_SUBAGENT_MAX_BACKGROUND_RUNS = "subagent_max_background_runs"
        private const val KEY_SUBAGENT_DEFAULT_BACKGROUND = "subagent_default_background"
        private const val KEY_AGENT_WAKE_ON_NOTICE = "agent_wake_on_notice"
        private const val KEY_AGENT_NETWORK_ACCESS = "agent_network_access_enabled"
        private const val KEY_AGENT_ACCESSIBILITY_EXCLUDED = "agent_accessibility_excluded_packages"
        private const val KEY_AGENT_AUTO_MEMORY = "agent_auto_memory_enabled"
        private const val KEY_AGENT_MEMORY_INTERVAL = "agent_auto_memory_interval"
        private const val KEY_AGENT_OVERLAY_ENABLED = "agent_overlay_enabled"
        private const val KEY_AGENT_OVERLAY_PLACEMENT = "agent_overlay_placement"

        /**
         * 自动长期记忆间隔的可选值（轮）。首轮始终抽取，这里的数值决定之后的间隔：
         * 1 = 每轮都抽，其余为每 N 轮一次。
         */
        val AGENT_MEMORY_INTERVAL_OPTIONS = listOf(1, 2, 3, 5, 10)

        /** 默认间隔（轮）：与 [AgentMemoryExtractor.MEMORY_TURN_INTERVAL] 的取值保持一致。 */
        const val DEFAULT_AGENT_MEMORY_INTERVAL = 3

        /** 内联提示锚点保存的消息正文长度上限（记忆 / 技能沉淀共用）。 */
        private const val AGENT_NOTICE_ANCHOR_CHARS = 200
        private const val KEY_AGENT_MEMORY_MIGRATION_ASKED = "agent_memory_migration_asked"
        private const val KEY_AGENT_AUTO_SKILL = "agent_auto_skill_enabled"
        private const val KEY_BROWSER_USER_AGENT_MODE = "browser_user_agent_mode"
        private const val KEY_BROWSER_CUSTOM_USER_AGENT = "browser_custom_user_agent"
        private const val KEY_BROWSER_VIEWPORT_WIDTH = "browser_viewport_width"
        private const val KEY_BROWSER_VIEWPORT_HEIGHT = "browser_viewport_height"
        private const val KEY_BROWSER_JAVASCRIPT_ENABLED = "browser_javascript_enabled"
        private const val KEY_BROWSER_IMAGES_ENABLED = "browser_images_enabled"
        private const val KEY_BROWSER_MAX_TABS = "browser_max_tabs"
        private const val KEY_SANDBOX_APK_MIRROR = "sandbox_apk_mirror"
        private const val KEY_SANDBOX_PIP_MIRROR = "sandbox_pip_mirror"
        private const val KEY_SANDBOX_NPM_MIRROR = "sandbox_npm_mirror"
        private const val KEY_SMART_ROUTING_DAILY_BUDGET = "smart_routing_daily_budget"
        private const val KEY_SMART_ROUTING_BUDGET_ALERT = "smart_routing_budget_alert"
        private const val KEY_RAG_SEMANTIC_WEIGHT = "rag_semantic_weight"
        private const val KEY_RAG_TOP_K = "rag_top_k"
        private const val KEY_RAG_MMR_LAMBDA = "rag_mmr_lambda"
        private const val KEY_RAG_RERANK_ENABLED = "rag_rerank_enabled"
        private const val KEY_RAG_SCORE_THRESHOLD = "rag_score_threshold"
        private const val KEY_RAG_CITATION_ENABLED = "rag_citation_enabled"
        private const val KEY_RAG_AUTO_SEARCH_ENABLED = "rag_auto_search_enabled"
        private const val KEY_AB_TEST_ENABLED = "ab_test_enabled"
        private const val KEY_AB_TEST_SPLIT_RATIO = "ab_test_split_ratio"
        private const val KEY_AB_TEST_CONTROL_MODEL = "ab_test_control_model"
        private const val KEY_AB_TEST_EXPERIMENT_MODEL = "ab_test_experiment_model"
        private const val KEY_AB_TEST_NAME = "ab_test_name"
        private const val KEY_FOLLOW_SYSTEM_FONT = "follow_system_font"
        private const val KEY_STATS_DASHBOARD_ORDER = "stats_dashboard_widget_order"
        private const val KEY_STATS_DASHBOARD_HIDDEN = "stats_dashboard_hidden_widgets"
        private const val KEY_STATS_DASHBOARD_HIDDEN_VERSION = "stats_dashboard_hidden_version"
        private const val KEY_STATS_CHARACTER_RANKING_MODE = "stats_character_ranking_mode"
        private const val KEY_CHARACTER_VIEW_MODE = "character_view_mode"
        private const val KEY_HOME_WELCOME_CHARACTER = "home_welcome_character"
        private const val KEY_HOME_PORTRAIT_CROP = "home_portrait_crop"
        private const val KEY_CHARACTER_PORTRAIT_FRAMINGS = "character_portrait_framings"
        private const val KEY_HOME_GREETING_HISTORY = "home_greeting_history"
        private const val KEY_HOME_GREETING_AI_LINE = "home_greeting_ai_line"
        private const val KEY_HOME_GREETING_AI_KEY = "home_greeting_ai_key"
        private const val KEY_AGENT_WELCOME_SUGGESTIONS = "agent_welcome_suggestions"
        private const val KEY_AGENT_WELCOME_KEY = "agent_welcome_key"
        private const val KEY_HOME_BANNER_MODE = "home_banner_mode"
        private const val KEY_HOME_BANNER_SESSION = "home_banner_session"
        private const val KEY_HOME_BANNER_CHARACTER = "home_banner_character"
        private const val KEY_HOME_BANNER_AGGREGATED = "home_banner_aggregated"
        private const val KEY_HOME_QUICK_CHAT_DRAFT = "home_quick_chat_draft"
        private const val KEY_HOME_QUICK_CHAT_HINT_DISMISSED = "home_quick_chat_hint_dismissed"
        private const val KEY_HOME_SCENE_SOURCE = "home_scene_source"
        private const val KEY_WORLD_BOOK_VIEW_MODE = "world_book_view_mode"
        private const val KEY_ACHIEVEMENT_VIEW_MODE = "achievement_view_mode"
        private const val DEFAULT_SERVER = "https://localhost:5000"

        // 样式相关 KEY
        const val KEY_THEME_MODE = "theme_mode"
        const val THEME_SYSTEM = "system"
        const val THEME_LIGHT = "light"
        const val THEME_DARK = "dark"
        const val KEY_FONT_FAMILY = "font_family"
        const val KEY_FONT_SCALE = "font_scale"
        const val KEY_FONT_COLOR = "font_color"
        const val KEY_THEME_COLOR = "theme_color"
        const val KEY_MESSAGE_COLOR = "message_color"
        const val KEY_ASSISTANT_MESSAGE_COLOR = "assistant_message_color"
        const val KEY_MESSAGE_COLOR_MIGRATED = "message_color_independent"
        const val KEY_DYNAMIC_THINKING = "dynamic_thinking"
        const val KEY_DYNAMIC_MESSAGES = "dynamic_messages"
        const val KEY_CUSTOM_FONT_PATH = "custom_font_path"
        const val KEY_CUSTOM_FONT_NAME = "custom_font_name"
        const val KEY_CHAT_BACKGROUND_MODE = "chat_background_mode"
        const val KEY_CUSTOM_CHAT_BACKGROUND_PATH = "custom_chat_background_path"
        const val KEY_CUSTOM_CHAT_BACKGROUND_NAME = "custom_chat_background_name"
        const val KEY_CHAT_BACKGROUND_OPACITY = "chat_background_opacity"

        // 字体类型可选值
        const val FONT_FAMILY_SYSTEM = "system"
        const val FONT_FAMILY_SERIF = "serif"
        const val FONT_FAMILY_MONOSPACE = "monospace"
        const val FONT_FAMILY_ROUNDED = "rounded"
        const val FONT_FAMILY_CUSTOM = "custom"

        // 精确字号范围；Typography 以 16sp 正文为基准按比例缩放其他文本样式。
        const val DEFAULT_BODY_FONT_SP = 16f
        const val MIN_BODY_FONT_SP = 12f
        const val MAX_BODY_FONT_SP = 24f

        /** 应用默认正文字号（sp）与对应的缩放倍率。 */
        const val DEFAULT_STYLE_BODY_FONT_SP = 17f
        const val DEFAULT_FONT_SCALE = DEFAULT_STYLE_BODY_FONT_SP / DEFAULT_BODY_FONT_SP

        // 聊天背景来源可选值
        const val CHAT_BACKGROUND_NONE = "none"
        const val CHAT_BACKGROUND_PORTRAIT = "portrait"
        const val CHAT_BACKGROUND_CUSTOM = "custom"
        val CHAT_BACKGROUND_MODES = setOf(
            CHAT_BACKGROUND_NONE,
            CHAT_BACKGROUND_PORTRAIT,
            CHAT_BACKGROUND_CUSTOM
        )
        const val DEFAULT_CHAT_BACKGROUND_OPACITY = 0.30f
        const val MIN_CHAT_BACKGROUND_OPACITY = 0.10f
        const val MAX_CHAT_BACKGROUND_OPACITY = 0.60f

        /** 将历史 fontScale 转成设置页展示的正文 sp。 */
        fun fontScaleToBodySp(scale: Float): Float =
            (scale * DEFAULT_BODY_FONT_SP).coerceIn(MIN_BODY_FONT_SP, MAX_BODY_FONT_SP)

        /** 将用户选择的正文 sp 转回全局 Typography 使用的缩放倍率。 */
        fun bodySpToFontScale(bodySp: Float): Float =
            bodySp.coerceIn(MIN_BODY_FONT_SP, MAX_BODY_FONT_SP) / DEFAULT_BODY_FONT_SP

        /** 根据背景模式选择原始图片路径；路径解析由 UI 层统一处理。 */
        fun selectChatBackgroundPath(
            mode: String,
            portraitPath: String?,
            customPath: String?
        ): String? = when (mode) {
            CHAT_BACKGROUND_PORTRAIT -> portraitPath?.takeIf { it.isNotBlank() }
            CHAT_BACKGROUND_CUSTOM -> customPath?.takeIf { it.isNotBlank() }
            else -> null
        }

        // DB Profile 相关 KEY
        const val KEY_ACTIVE_DB_NAME = "active_db_name"
        const val KEY_DB_PROFILES = "db_profiles"
        const val DEFAULT_DB_NAME = "nekobot_local"

        val DEFAULT_STATS_DASHBOARD_WIDGET_ORDER = listOf(
            "banner",
            "overview",
            "heatmap",
            "frequent_characters",
            "trend",
            "session_ranking",
            "model_ranking",
            "channels",
            "recent_sessions",
            "token_ratio",
            "week_comparison",
            "quick_actions",
            "plugin_pages",
            "character_discovery",
            "webdav_status",
            "local_log_preview",
            "achievements"
        )

        /**
         * 负一屏小组件版本号。
         * 每次新增小组件时递增，并在 [WIDGETS_ADDED_IN_VERSION] 中登记，
         * 使老用户升级后新组件默认隐藏，新用户按 [DEFAULT_HIDDEN_WIDGETS] 默认隐藏。
         */
        const val STATS_DASHBOARD_WIDGET_VERSION = 4

        /**
         * 每个版本新增的小组件 ID。用于 hidden 状态迁移。
         */
        val WIDGETS_ADDED_IN_VERSION = mapOf(
            1 to listOf("recent_sessions", "token_ratio", "week_comparison", "quick_actions"),
            2 to listOf("character_discovery"),
            3 to listOf("webdav_status", "local_log_preview", "achievements"),
            4 to listOf("plugin_pages")
        )

        /**
         * 默认隐藏的小组件。新用户首次读取时使用。
         */
        val DEFAULT_HIDDEN_WIDGETS = WIDGETS_ADDED_IN_VERSION.values.flatten().toSet()

        private val LEGACY_DEFAULT_STATS_DASHBOARD_WIDGET_ORDER = listOf(
            "banner",
            "overview",
            "frequent_characters",
            "heatmap",
            "trend",
            "session_ranking",
            "model_ranking",
            "channels"
        )

        // nbotcfg 导入密码记忆
        const val KEY_LAST_NBOTCFG_PWD = "last_nbotcfg_password"
        private const val KEY_EXA_API_KEY = "exa_api_key"

        // wenku8 轻小说 Cookie
        const val KEY_WENKU8_COOKIE = "wenku8_cookie"

        // wenku8 自定义 User-Agent
        const val KEY_WENKU8_USER_AGENT = "wenku8_user_agent"

        /**
         * 规范化服务器地址：
         * - 去掉首尾空白与末尾斜杠
         * - 自动补全缺失的 https:// scheme（防止 Retrofit baseUrl 解析崩溃并默认使用加密传输）
         * - 自动为未加方括号的 IPv6 主机添加方括号（RFC 3986 要求）
         *
         * 例如：
         *   ::1:5000               → https://[::1]:5000
         *   192.168.1.1:5000       → https://192.168.1.1:5000
         *   example.com            → https://example.com
         *   http://::1:5000         → https://[::1]:5000
         *   http://2001:db8::1:5000 → https://[2001:db8::1]:5000
         *   http://[::1]:5000       → https://[::1]:5000
         *   http://192.168.1.1:5000 → https://192.168.1.1:5000
         *   http://example.com      → https://example.com
         *
         * 启发式：authority 含 2 个及以上冒号视为 IPv6；
         * 最后一个冒号后为纯数字端口（2~5 位，1 位视为 IPv6 地址段如 ::1），
         * 且去掉端口后的 host 仍含冒号，视为 IPv6 + 端口；否则视为无端口 IPv6。
         */
        fun normalizeServerUrl(input: String): String {
            val trimmed = input.trim().trimEnd('/')
            if (trimmed.isEmpty()) return trimmed
            // 已包含方括号，无需处理 IPv6；但可能仍缺 scheme
            val withScheme = if (trimmed.startsWith("http://", ignoreCase = true)) {
                "https://${trimmed.substringAfter("://")}"
            } else if (trimmed.startsWith("https://", ignoreCase = true)) {
                trimmed
            } else {
                "https://$trimmed"
            }
            if (withScheme.contains("[")) return withScheme
            // 提取 scheme:// 后的部分
            val schemeMatch = Regex("^(https?)://(.+)$", RegexOption.IGNORE_CASE).find(withScheme)
                ?: return withScheme
            val scheme = schemeMatch.groupValues[1].lowercase()
            val rest = schemeMatch.groupValues[2]
            // 分离 authority（host[:port]）和 path
            val slashIdx = rest.indexOf('/')
            val authority = if (slashIdx >= 0) rest.substring(0, slashIdx) else rest
            val pathPart = if (slashIdx >= 0) rest.substring(slashIdx) else ""
            // authority 中冒号数量：普通 host:port 最多 1 个；IPv6 至少 2 个
            val colonCount = authority.count { it == ':' }
            if (colonCount <= 1) return withScheme
            // IPv6 地址（可能带端口）
            val lastColonIdx = authority.lastIndexOf(':')
            val afterLastColon = authority.substring(lastColonIdx + 1)
            // 端口要求 2~5 位数字；1 位数字（如 ::1 末段）视为 IPv6 地址段
            val isPort = afterLastColon.matches(Regex("^\\d{2,5}$"))
            return if (isPort) {
                val host = authority.substring(0, lastColonIdx)
                // host 仍含冒号 → IPv6 + 端口
                if (host.contains(':')) "$scheme://[$host]:$afterLastColon$pathPart" else withScheme
            } else {
                // 整个 authority 是 IPv6 地址，无端口
                "$scheme://[$authority]$pathPart"
            }
        }

        // 语言偏好：system（跟随系统）/ zh / zh-TW / en / ja / ko
        const val KEY_LANGUAGE = "language"
        const val LANGUAGE_SYSTEM = "system"
        const val LANGUAGE_ZH = "zh"
        const val LANGUAGE_ZH_TW = "zh-TW"
        const val LANGUAGE_EN = "en"
        const val LANGUAGE_JA = "ja"
        const val LANGUAGE_KO = "ko"

        // 会话页 banner 来源
        const val HOME_BANNER_LATEST = "LATEST"
        const val HOME_BANNER_PINNED = "PINNED"

        /** 场景卡角色来源（与 [homeSceneSource] 对应）。 */
        const val HOME_SCENE_SOURCE_AUTO = "AUTO"
        const val HOME_SCENE_SOURCE_CHARACTER = "CHARACTER"
        const val HOME_SCENE_SOURCE_NONE = "NONE"
    }

    /** 当前语言偏好：system / zh / zh-TW / en / ja / ko */
    var language: String
        get() = prefs.getString(KEY_LANGUAGE, LANGUAGE_SYSTEM) ?: LANGUAGE_SYSTEM
        set(value) {
            prefs.edit().putString(KEY_LANGUAGE, value).apply()
        }
}

/**
 * 正文内心独白的显示判定（2026-10-22 用户决定：取消开关，恒定显示）。
 *
 * 旧的「显示内心独白」偏好值（true / false / 缺失 / 读不出来）一律忽略，结果恒为 true；
 * 不做数据迁移、不清理旧键、不把旧值当错误。参数保留只为说明“旧值不影响结果”。
 */
@Suppress("UNUSED_PARAMETER")
internal fun innerMonologueAlwaysVisible(legacyStored: Boolean?): Boolean = true
