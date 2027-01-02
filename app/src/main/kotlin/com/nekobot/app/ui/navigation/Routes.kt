package com.nekobot.app.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.nekobot.app.R

object Routes {
    const val QUICK_SETUP = "quick_setup"
    const val LOGIN = "login"

    // 底部导航主页面（4 个一级入口）
    const val SESSIONS = "sessions"
    /** 内容库：角色 + 世界书，页内分段切换。`tab` 指定初始分段（0 角色 / 1 世界书）。 */
    const val LIBRARY = "library?tab={tab}"
    fun library(tab: Int? = null): String = if (tab == null) "library" else "library?tab=$tab"
    /** 能力：智能与模型、Agent、记忆、扩展、用量入口。 */
    const val CAPABILITIES = "capabilities"
    /** 我的：外观偏好、数据、设置、关于。 */
    const val PROFILE = "profile"

    /**
     * 模式首页：每个模式一个全新页面，`mode` 取 [HomeModeRoutes] 中的值。
     *
     * 用一条带参数的平行路由承载，新增模式只需补一个取值与一个分支，
     * 不必再往 NavGraph 里追加一条 composable。
     */
    const val MODE = "mode/{mode}"
    fun mode(mode: String): String = "mode/$mode"

    /** 会话列表；`mode` 为空表示全部会话，否则按模式预筛选。 */
    const val SESSIONS_LIST = "sessions_list?mode={mode}"
    fun sessionsList(mode: String? = null): String =
        if (mode.isNullOrBlank()) "sessions_list" else "sessions_list?mode=$mode"

    // 兼容旧入口（全局搜索、桌面快捷方式等仍可能指向原来的单页路由）
    const val CHARACTERS = "characters"
    const val WORLD_BOOKS = "world_books"
    const val TOKENS = "tokens"
    const val MORE = "more"
    const val GLOBAL_SEARCH = "global_search"

    // 详情页
    const val CHAT = "chat/{sessionId}"
    fun chat(sessionId: String) = "chat/$sessionId"

    const val CONTEXT_ANALYSIS = "context_analysis/{sessionId}"
    fun contextAnalysis(sessionId: String) = "context_analysis/$sessionId"

    const val SESSION_DETAIL = "session/{sessionId}"
    fun sessionDetail(id: String) = "session/$id"

    const val CHARACTER_DETAIL = "character/{characterId}"
    fun characterDetail(id: String) = "character/$id"

    const val CHARACTER_VIEW = "character_view/{characterId}"
    fun characterView(id: String) = "character_view/$id"

    const val WORLD_BOOK_DETAIL = "worldbook/{bookId}"
    fun worldBookDetail(id: String) = "worldbook/$id"

    /** 世界书命中调试（列表页顶部栏入口，作用于当前角色可见的全部世界书）。 */
    const val WORLD_BOOK_MATCH_DEBUG = "worldbook_match_debug"

    const val AI_CONFIG_CENTER = "ai_config_center"
    const val AI_CONFIG = "ai_config"
    const val AI_MODELS = "ai_models"
    const val AI_MODEL_EDITOR = "ai_model_editor/{local}?modelId={modelId}"
    fun aiModelEditor(local: Boolean, modelId: String? = null): String =
        "ai_model_editor/$local" + (modelId?.let { "?modelId=${android.net.Uri.encode(it)}" } ?: "")
    const val AI_FAILOVER = "ai_failover"
    const val LOCAL_AI_MODELS = "local_ai_models"
    const val ROLEPLAY_BENCHMARK = "roleplay_benchmark"
    const val MODEL_PROXY = "model_proxy"
    const val OAUTH_ACCOUNTS = "oauth_accounts"
    /** AI 模型余额查询 */
    const val AI_BALANCE = "ai_balance"
    const val SETTINGS = "settings"
    const val SYSTEM_SETTINGS = "system_settings"
    const val SYSTEM_OPERATIONS = "system_operations"
    const val AGENT_MEMORY = "agent_memory"
    const val STATE_HISTORY = "state_history"
    const val MEMORY = "memory"
    /** 从全局搜索直达某条记忆：本地为记忆 id，远程 MemoryFS 文件为文件路径。 */
    const val MEMORY_ENTRY = "memory_entry?focus={focus}"
    fun memoryEntry(memoryId: String) = "memory_entry?focus=${android.net.Uri.encode(memoryId)}"
    const val AGENT_CHARACTER_MEMORY = "agent_character_memory"
    const val COMPANION_CREATE = "companion_create"
    const val AGENT_CHARACTER_MEMORY_DETAIL = "agent_character_memory/{sessionId}"
    fun agentCharacterMemory(sessionId: String) = "agent_character_memory/${android.net.Uri.encode(sessionId)}"
    const val EXPERIENCE_ARCHIVE = "experience_archive/{sessionId}"
    fun experienceArchive(sessionId: String) = "experience_archive/$sessionId"
    const val EXPERIENCE_SOURCE = "experience_source/{sessionId}/{archiveId}"
    fun experienceSource(sessionId: String, archiveId: String) =
        "experience_source/${android.net.Uri.encode(sessionId)}/${android.net.Uri.encode(archiveId)}"
    const val CHAT_LOCATION = "chat_location/{sessionId}/{messageId}?archiveId={archiveId}"
    fun chatLocation(sessionId: String, messageId: String, archiveId: String? = null): String {
        val route = "chat_location/${android.net.Uri.encode(sessionId)}/${android.net.Uri.encode(messageId)}"
        return if (archiveId == null) route else "$route?archiveId=${android.net.Uri.encode(archiveId)}"
    }
    const val STYLE_SETTINGS = "style_settings"
    const val RELATIONSHIP_BACKGROUND = "relationship_background"

    const val PROJECTS = "projects"
    const val PROJECT = "project/{projectId}"
    fun project(id: String) = "project/${android.net.Uri.encode(id)}"

    const val WORKSPACE = "workspace/{sessionId}"
    fun workspace(sessionId: String) = "workspace/$sessionId"
    /** 从全局搜索直达工作区中的文件 / 文件夹。 */
    const val WORKSPACE_ENTRY = "workspace_entry/{sessionId}?path={path}&dir={dir}"
    fun workspaceEntry(sessionId: String, path: String, isDirectory: Boolean): String =
        "workspace_entry/${android.net.Uri.encode(sessionId)}" +
            "?path=${android.net.Uri.encode(path)}&dir=$isDirectory"

    const val STORY_GRAPH = "story_graph/{sessionId}"
    fun storyGraph(sessionId: String) = "story_graph/$sessionId"

    const val WEBDAV_BACKUP = "webdav_backup"
    const val CONFIG_TRANSFER = "config_transfer"
    const val DATA_PORTABILITY = "data_portability"
    const val FEATURE_SWITCHES = "feature_switches"
    /** 高级选项：隐私锁与若干应用行为开关（由高级设置页进入） */
    const val ADVANCED_OPTIONS = "advanced_options"
    const val DATA_MAINTENANCE = "data_maintenance"
    /** 本地模式：会话工作区文件管理（查看 / 删除残留工作区文件） */
    const val WORKSPACE_MANAGER = "workspace_manager"
    /** Agent 设置 */
    const val AGENT_SETTINGS = "agent_settings"
    /** browser_use 浏览器工具配置（User-Agent / 视口 / 脚本与图片加载） */
    const val BROWSER_SETTINGS = "browser_settings"
    /** Linux 沙盒管理（apk / pip / npm 镜像源与 rootfs 重置） */
    const val SANDBOX_MANAGEMENT = "sandbox_management"
    const val SANDBOX_ENVIRONMENT = "sandbox_environment?sessionId={sessionId}"
    fun sandboxEnvironment(sessionId: String? = null): String = "sandbox_environment" +
        (sessionId?.let { "?sessionId=${android.net.Uri.encode(it)}" } ?: "")
    /** 路由决策历史 */
    const val ROUTING_HISTORY = "routing_history"
    /** A/B 测试配置 */
    const val AB_TEST_SETTINGS = "ab_test_settings"
    /** 日志查看（等级筛选 + 关键词搜索） */
    const val LOGS = "logs"
    /** 关于页面 */
    const val ABOUT = "about"
    const val DEVELOPER_OPTIONS = "developer_options"
    const val PERFORMANCE_MONITOR = "performance_monitor"
    /** 开源许可证页面 */
    const val LICENSE = "license"
    /** 隐私声明页面 */
    const val PRIVACY = "privacy"
    /** 本地模式：DB Profile 管理（导入 nbotcfg / 切换 / 删除） */
    const val DB_PROFILE = "db_profile"
    /** 自定义表情包管理（导入 / 重命名 / 删除） */
    const val STICKERS = "stickers"

    // 扩展功能聚合页 + 12 个模块（仅远程模式）
    const val EXTENSIONS = "extensions"
    const val ACHIEVEMENTS = "achievements"
    const val HOOKS = "hooks"
    const val TASK_CENTER = "task_center"
    const val WORKFLOWS = "workflows"
    const val KNOWLEDGE = "knowledge"
    /** RAG 检索设置页面 */
    const val RAG_SETTINGS = "rag_settings"
    const val SKILLS = "skills"
    const val SKILL_DETAIL = "skill_detail/{skillId}"
    fun skillDetail(skillName: String): String {
        val encoded = java.net.URLEncoder.encode(skillName, "UTF-8")
        return "skill_detail/$encoded"
    }
    const val TOOLS = "tools"
    const val MCP_SERVERS = "mcp_servers"
    const val CHANNELS = "channels"
    const val MESSAGE_FILTER = "message_filter"
    const val TTS_PLAYGROUND = "tts_playground"
    const val IMAGE_GENERATION_PLAYGROUND = "image_generation_playground"
    const val LOGIN_TOKENS = "login_tokens"
    const val API_KEYS = "api_keys"
    const val PLUGINS = "plugins"

    /** 插件页面宿主；sessionId / args 为空表示非会话命令触发。 */
    const val PLUGIN_PAGE =
        "plugin_page/{pluginId}/{pageId}?sessionId={sessionId}&args={args}&progressParent={progressParent}"
    fun pluginPage(
        pluginId: String,
        pageId: String,
        sessionId: String? = null,
        args: String? = null,
        progressParentId: String? = null
    ): String {
        val encodedPlugin = java.net.URLEncoder.encode(pluginId, "UTF-8")
        val encodedPage = java.net.URLEncoder.encode(pageId, "UTF-8")
        val params = buildList {
            if (!sessionId.isNullOrBlank()) {
                add("sessionId=${java.net.URLEncoder.encode(sessionId, "UTF-8")}")
            }
            if (!args.isNullOrBlank()) {
                add("args=${java.net.URLEncoder.encode(args, "UTF-8")}")
            }
            if (!progressParentId.isNullOrBlank()) {
                add("progressParent=${java.net.URLEncoder.encode(progressParentId, "UTF-8")}")
            }
        }
        val base = "plugin_page/$encodedPlugin/$encodedPage"
        return if (params.isEmpty()) base else "$base?" + params.joinToString("&")
    }

    // wenku8 内置浏览器登录页（自动提取 Cookie + UA）
    const val WENKU_LOGIN = "wenku_login"

    /** 运行诊断中心 */
    const val DIAGNOSTIC_CENTER = "diagnostic_center"
    const val PROBLEM_DIAGNOSTIC = "problem_diagnostic"
}

/**
 * 模式首页的 `mode` 取值。
 *
 * 新增一个平行模式页：这里补常量 → [com.nekobot.app.ui.screens.home.ModeHomeScreen] 补分支，
 * 路由与返回栈行为都复用现有一套。
 */
object HomeModeRoutes {
    const val CHARACTER = "character"
    const val AGENT = "agent"
    const val COMPANION = "companion"
}

data class BottomItem(
    val route: String,
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector
)

/** 底栏路由顺序（非 Composable 场景使用，不含本地化标签）。 */
val bottomRoutes = listOf(
    Routes.SESSIONS, Routes.LIBRARY, Routes.CAPABILITIES, Routes.PROFILE
)

/** 底栏项目（Composable 场景使用，标签随语言切换）。 */
@Composable
fun bottomItems(): List<BottomItem> = listOf(
    BottomItem(Routes.SESSIONS, stringResource(R.string.nav_sessions), Icons.Outlined.ChatBubbleOutline),
    BottomItem(Routes.LIBRARY, stringResource(R.string.nav_library), Icons.Outlined.MenuBook),
    BottomItem(Routes.CAPABILITIES, stringResource(R.string.nav_capabilities), Icons.Outlined.AutoAwesome),
    BottomItem(Routes.PROFILE, stringResource(R.string.nav_profile), Icons.Outlined.PersonOutline),
)
