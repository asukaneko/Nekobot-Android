package com.nekobot.app

import android.app.Application
import java.io.File
import android.app.Activity
import android.content.Context
import android.os.Build
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.nekobot.app.data.local.AppMode
import com.nekobot.app.data.local.LocaleHelper
import com.nekobot.app.data.local.LocalPlotStoryStore
import com.nekobot.app.data.local.PrefsManager
import com.nekobot.app.data.local.recoverPendingLocalWebDavRestore
import com.nekobot.app.data.local.ai.LocalAiClient
import com.nekobot.app.data.local.ai.GlobalAgentMemoryStore
import com.nekobot.app.data.local.ai.ModelPricingCatalog
import com.nekobot.app.data.local.ai.ThinkingSourceSettings
import com.nekobot.app.data.local.db.NekobotDatabase
import com.nekobot.app.data.local.LocalRepository
import com.nekobot.app.data.local.ImageGenerationHistoryStore
import com.nekobot.app.data.local.plugin.PluginGrants
import com.nekobot.app.data.local.plugin.PluginManager
import com.nekobot.app.data.local.plugin.PluginMetaStore
import com.nekobot.app.data.remote.NetworkClient
import com.nekobot.app.data.remote.SocketManager
import com.nekobot.app.data.repository.NekobotRepository
import com.nekobot.app.data.repository.UnifiedRepository
import com.nekobot.app.data.local.security.RealtimeCredentialStore
import com.nekobot.app.integration.IncomingShare
import com.nekobot.app.integration.NekobotShortcutManager
import com.nekobot.app.widget.NekobotWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.nekobot.app.R

/**
 * 全局依赖容器：单例持有 Prefs / Network / Repository / Gson。
 */
object ServiceContainer {
    lateinit var prefs: PrefsManager
        private set
    /** 应用上下文（用于发送通知等需要 Context 的操作） */
    var appContext: android.content.Context? = null
        private set
    /**
     * 应用是否处于前台（有 Activity 已 start）。
     *
     * 由 [NekobotApp] 的 Activity 生命周期回调维护，用于判断 AI 等待用户授权/回答时
     * 是否需要发系统通知提醒（前台直接弹窗，后台才通知）。
     */
    @Volatile
    var isAppForeground: Boolean = false
        internal set

    /** 应用前后台状态流：与 [isAppForeground] 同步，供悬浮窗等后台组件观察。 */
    private val _appForegroundFlow = MutableStateFlow(false)
    val appForegroundFlow: StateFlow<Boolean> = _appForegroundFlow.asStateFlow()

    /** 由 Activity 生命周期回调更新前后台状态。 */
    internal fun updateAppForeground(foreground: Boolean) {
        isAppForeground = foreground
        _appForegroundFlow.value = foreground
    }

    /**
     * 回到前台后继续被系统打断的关系评估。
     *
     * 关系评估没有前台服务保活，切到后台后进程可能被冻结/回收而中断；
     * 这里在回到前台时补跑一次恢复，不必等下一轮聊天。仅本地模式有单会话角色的关系评估。
     */
    fun resumeCompanionRelationshipAfterForeground() {
        if (!this::prefs.isInitialized || !prefs.isLocalMode) return
        if (!this::localRepository.isInitialized) return
        runCatching { localRepository.resumeCompanionRelationshipAfterForeground() }
    }

    /** 当前可见的聊天会话 id（聊天界面在前台且处于 resumed 状态）；null 表示不在任何会话内。 */
    @Volatile
    var activeChatSessionId: String? = null
        private set

    /**
     * 聊天界面可见性变化：用于判断 Agent 等待提醒（授权/提问）是否要发系统通知。
     *
     * 不在该会话（含应用在后台）时需要提醒；回到该会话时撤销通知并允许离开后再次提醒。
     */
    fun setActiveChatSession(sessionId: String?) {
        val normalized = sessionId?.takeIf { it.isNotBlank() }
        if (activeChatSessionId == normalized) return
        activeChatSessionId = normalized
        normalized?.let { com.nekobot.app.data.local.ai.AgentAttentionCenter.onSessionVisible(it) }
        com.nekobot.app.data.local.ai.AgentAttentionCenter.recheck()
    }
    /** 带选定语言配置的上下文，供 ViewModel 等非 Composable 代码获取本地化字符串。 */
    var localizedContext: Context? = null
        private set
    lateinit var network: NetworkClient
        private set
    lateinit var repository: NekobotRepository
        private set
    lateinit var unified: UnifiedRepository
        private set
    lateinit var localRepository: LocalRepository
        private set
    /** 本地 ZIP 插件管理器；插件命令会在本地斜杠命令解析阶段动态注册。 */
    lateinit var pluginManager: PluginManager
        private set
    /** 插件权限授权集合（清单声明 ∧ 用户授权）。 */
    lateinit var pluginGrants: PluginGrants
        private set
    /** 插件兼容级别记录（移植来源与差异说明）。 */
    lateinit var pluginMetaStore: PluginMetaStore
        private set
    /** 图片生成实验室的历史记录（全局共享，不随数据库 Profile 切换）。 */
    lateinit var imageHistoryStore: ImageGenerationHistoryStore
        private set
    internal lateinit var realtimeCredentialStore: RealtimeCredentialStore
        private set
    /** 跨会话共享、按当前本地数据库 Profile 隔离的 Agent 长期记忆。 */
    var globalAgentMemory: GlobalAgentMemoryStore = GlobalAgentMemoryStore.emptyPlaceholder()
        private set
    lateinit var socket: SocketManager
        private set
    val gson: Gson = GsonBuilder().setLenient().disableHtmlEscaping().create()

    /**
     * 应用级协程作用域：生命周期独立于 Activity/Fragment/ViewModel。
     *
     * 用途：后台异步任务（如记忆抽取、状态快照写入等不应因 UI 退出而中断的操作）。
     * 使用 SupervisorJob：单个子协程失败不会影响其他子协程。
     * 使用 IO dispatcher：这些任务主要是 I/O 密集型（DB + 网络）。
     */
    val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var localAutomationSyncJob: Job? = null

    /** 后台资料同步属于本次仓库绑定，不能跨越关闭或切库继续使用旧连接。 */
    private fun syncLocalAutomationSchedules() {
        localAutomationSyncJob?.cancel()
        val boundRepository = localRepository
        localAutomationSyncJob = applicationScope.launch {
            try {
                boundRepository.syncAutomationSchedules()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                // Room 查询已发出时仍可能与关闭连接竞态；后台失败不应终止整个应用。
                com.nekobot.app.data.local.LocalLogger.w("LocalSchedules", "后台计划同步已停止：${error.message}", error)
            }
        }
    }

    /** 全局运行模式流：模式切换时所有观察页面自动刷新 */
    private val _appModeFlow = MutableStateFlow(AppMode.LOCAL)
    val appModeFlow: StateFlow<AppMode> = _appModeFlow.asStateFlow()

    /** 数据源代次：本地数据库 Profile 切换时递增，驱动现有页面重新加载。 */
    private val _dataSourceRevision = MutableStateFlow(0L)
    val dataSourceRevision: StateFlow<Long> = _dataSourceRevision.asStateFlow()

    /**
     * Token 用量代次：每写入一条用量明细（例如 Agent 每完成一轮工具调用）就递增。
     *
     * 只驱动「Token 用量」页刷新，不复用 [dataSourceRevision]——后者会让其它页面一起重载，
     * 而用量记录在长任务里会频繁追加。
     */
    private val _tokenUsageRevision = MutableStateFlow(0L)
    val tokenUsageRevision: StateFlow<Long> = _tokenUsageRevision.asStateFlow()

    /** 通知已打开的用量页：又追加了一条用量记录。 */
    fun bumpTokenUsageRevision() {
        _tokenUsageRevision.value += 1L
    }

    /** 全局登录态流：登录/登出/token 失效时自动刷新路由 */
    private val _loginStateFlow = MutableStateFlow(false)
    val loginStateFlow: StateFlow<Boolean> = _loginStateFlow.asStateFlow()

    /**
     * 正在生成 AI 回复的会话 ID 集合：会话列表据此在条目左侧渲染"运行中"竖条。
     *
     * 本地模式由 [com.nekobot.app.data.local.LocalRepository] 的生成登记驱动
     * （覆盖聊天/群聊/后台唤醒/自动化触发的全部本地生成）；
     * 服务器模式由 ChatSessionManager 把会话的 sending 状态同步进来。
     */
    private val _generatingSessions = MutableStateFlow<Set<String>>(emptySet())
    val generatingSessions: StateFlow<Set<String>> = _generatingSessions.asStateFlow()

    /** 会话开始/结束一轮 AI 生成时更新全局"生成中"集合（幂等）。 */
    fun notifySessionGenerating(sessionId: String?, generating: Boolean) {
        val id = sessionId?.takeIf { it.isNotBlank() } ?: return
        _generatingSessions.update { current ->
            if (generating) current + id else current - id
        }
        // 运行阶段与"生成中"标记同一生命周期：结束即清除，首页卡片不会残留"思考中"
        if (!generating) com.nekobot.app.data.SessionActivityBus.clear(id)
    }

    /** 清空"生成中"集合：模式/数据库档案切换时调用，避免上一通道的标记残留。 */
    private fun clearGeneratingSessions() {
        _generatingSessions.value = emptySet()
        com.nekobot.app.data.SessionActivityBus.clearAll()
    }

    /** 通知点击待跳转的会话 ID（NavGraph 观察并消费） */
    private val _pendingSessionId = MutableStateFlow<String?>(null)
    val pendingSessionId: StateFlow<String?> = _pendingSessionId.asStateFlow()

    /** 插件命令触发的待打开插件页面（NavGraph 观察并消费）。 */
    private val _pendingPluginPage = MutableStateFlow<PendingPluginPage?>(null)
    val pendingPluginPage: StateFlow<PendingPluginPage?> = _pendingPluginPage.asStateFlow()

    /** 插件命令请求打开页面；由聊天命令执行链路调用，UI 层负责导航。 */
    fun requestPluginPage(
        pluginId: String,
        pageId: String,
        sessionId: String?,
        args: String,
        progressParentMessageId: String? = null
    ) {
        if (pluginId.isBlank() || pageId.isBlank()) return
        _pendingPluginPage.value = PendingPluginPage(
            pluginId = pluginId,
            pageId = pageId,
            sessionId = sessionId,
            args = args,
            progressParentMessageId = progressParentMessageId
        )
    }

    fun consumePendingPluginPage() {
        _pendingPluginPage.value = null
    }

    /** 插件命令触发的页面打开请求。 */
    data class PendingPluginPage(
        val pluginId: String,
        val pageId: String,
        val sessionId: String?,
        val args: String,
        /** 触发命令的用户消息 id；页面可用它更新该消息上的进度卡片。 */
        val progressParentMessageId: String? = null
    )

    /** Android 系统分享进入应用后等待选择目标会话的内容。 */
    private val _pendingShare = MutableStateFlow<IncomingShare?>(null)
    val pendingShare: StateFlow<IncomingShare?> = _pendingShare.asStateFlow()

    /**
     * 角色卡数据变化事件流：角色卡立绘/头像等关键字段更新后广播其 ID，
     * 会话列表/聊天页等持有角色快照的 ViewModel 订阅后重新加载，保持立绘同步。
     * 使用 SharedFlow + replay=0，只关心最新变化，订阅前的旧事件不重放。
     */
    private val _characterChanged = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val characterChanged: SharedFlow<String> = _characterChanged

    /** 待用户决定的「旧版全局记忆迁移」询问；null 表示没有需要询问的事项。 */
    private val _pendingMemoryMigration = MutableStateFlow<PendingMemoryMigration?>(null)
    val pendingMemoryMigration: StateFlow<PendingMemoryMigration?> = _pendingMemoryMigration.asStateFlow()

    /** Agent 记忆内容变化事件流：迁移写入后通知已打开的页面重新读取。 */
    private val _memoryChanged = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val memoryChanged: SharedFlow<Unit> = _memoryChanged
    fun notifyMemoryChanged() { _memoryChanged.tryEmit(Unit) }

    fun setPendingSessionId(id: String?) { _pendingSessionId.value = id }

    fun setPendingShare(share: IncomingShare?) {
        _pendingShare.value?.takeIf { it.id != share?.id }?.let(::deleteIncomingShareFiles)
        _pendingShare.value = share
    }

    fun consumePendingShare(id: String) {
        val current = _pendingShare.value ?: return
        if (current.id == id) {
            deleteIncomingShareFiles(current)
            _pendingShare.value = null
        }
    }

    private fun deleteIncomingShareFiles(share: IncomingShare) {
        val cacheDir = appContext?.cacheDir ?: return
        val incomingDir = File(cacheDir, "incoming_share").canonicalFile
        val allowedPrefix = incomingDir.path + File.separator
        share.attachments.forEach { attachment ->
            runCatching {
                val file = File(attachment.localPath).canonicalFile
                if (file.path.startsWith(allowedPrefix) && file.isFile) file.delete()
            }
        }
    }

    private val _sessionChanged = MutableSharedFlow<String>(extraBufferCapacity = 8)
    /** 会话资料（名称等）保存后广播会话 ID，会话列表与聊天页据此立即刷新。 */
    val sessionChanged: SharedFlow<String> = _sessionChanged

    fun notifySessionChanged(sessionId: String) {
        _sessionChanged.tryEmit(sessionId)
    }

    /** 广播角色卡数据变化（id 为变化的角色卡 ID，null/blank 时广播通配符 ""）。 */
    fun notifyCharacterChanged(characterId: String?) {
        _characterChanged.tryEmit(characterId?.takeIf { it.isNotBlank() } ?: "")
    }

    fun init(app: Application) {
        appContext = app.applicationContext
        prefs = PrefsManager(app)
        // 「思考内容来源」配置由设置页写入 PrefsManager，协议解析层通过这里读取。
        ThinkingSourceSettings.install { prefs.thinkingSourceConfig() }
        com.nekobot.app.data.local.recoverPendingPortableImport(app)
        realtimeCredentialStore = RealtimeCredentialStore(app)
        bindGlobalAgentMemory(app, prefs.activeDbName)
        prefs.migrateSensitivePreferences()
        freezeLegacyPlotStoryProfiles(app)
        network = NetworkClient(prefs)
        repository = NekobotRepository(network, prefs)
        val db = NekobotDatabase.get(app, prefs.activeDbName)
        migrateLegacyPlotStoryProfile(app, prefs.activeDbName, db)
        localRepository = LocalRepository(db, LocalAiClient(), app)
        localRepository.attachAgentNoticeWakeUp()
        unified = UnifiedRepository(prefs, repository, localRepository, app)
        pluginGrants = PluginGrants(app)
        pluginMetaStore = PluginMetaStore(app)
        imageHistoryStore = ImageGenerationHistoryStore(app)
        pluginManager = PluginManager(app, pluginGrants, pluginMetaStore)
        unified.migrateLocalSecurePreferences()
        socket = SocketManager(prefs)
        ModelPricingCatalog.loadCached(app)
        // 初始化本地日志记录器
        com.nekobot.app.data.local.LocalLogger.init(app)
        localRepository.scheduleTemporarySessionCleanup()
        applicationScope.launch {
            runCatching { localRepository.settleStaleHomeQuickChatDraft() }
        }
        // 初始化成就系统；本地模式按数据库 Profile 隔离解锁记录。
        com.nekobot.app.data.local.AchievementManager.init(app, achievementScopeId())
        // 初始化带语言配置的上下文（ViewModel 通过此上下文获取本地化字符串）
        localizedContext = LocaleHelper.wrap(appContext!!)
        // 初始化全局状态
        _appModeFlow.value = prefs.appMode
        _loginStateFlow.value = prefs.isLoggedIn
        applicationScope.launch {
            runCatching { localRepository.migrateStoredSecrets() }
                .onFailure {
                    com.nekobot.app.data.local.LocalLogger.e("LocalSecrets", R.string.log_app_secrets_migrate_failed, it.message, throwable = it)
                }
        }
        if (prefs.isLocalMode) {
            syncLocalAutomationSchedules()
        }
        applicationScope.launch {
            NekobotShortcutManager.refresh(app)
            NekobotWidgetProvider.refreshAll(app)
        }
        // 插件页面网格小组件跟随插件启停/安装/卸载刷新（StateFlow 立即发射当前值）。
        applicationScope.launch {
            pluginManager.installed.collect {
                runCatching { com.nekobot.app.widget.PluginPagesWidgetProvider.refreshAll(app) }
            }
        }
    }

    /** 在任何新 profile 可能创建前冻结 legacy 迁移资格，不在冷启动时打开所有数据库。 */
    private fun freezeLegacyPlotStoryProfiles(app: Application) {
        val existingProfiles = (prefs.listDbProfiles().map { it.name } + prefs.activeDbName)
            .distinct()
            .filter { profileName ->
                val dbName = if (profileName.endsWith(".db")) profileName else "$profileName.db"
                app.getDatabasePath(dbName).isFile
            }
        LocalPlotStoryStore.freezeLegacyProfiles(app, existingProfiles)
    }

    /** 仅在某个旧 profile 实际打开时查询 id 并迁移，避免全库冷启动与重试覆盖。 */
    private fun migrateLegacyPlotStoryProfile(
        context: Context,
        profileName: String,
        db: NekobotDatabase
    ) {
        if (!LocalPlotStoryStore.isLegacyProfilePending(context, profileName)) return
        try {
            val sessionIds = runBlocking(Dispatchers.IO) {
                db.openHelper.readableDatabase.query("SELECT id FROM local_sessions").use { cursor ->
                    val idColumn = cursor.getColumnIndexOrThrow("id")
                    buildSet {
                        while (cursor.moveToNext()) add(cursor.getString(idColumn))
                    }
                }
            }
            LocalPlotStoryStore.migrateLegacyProfile(context, profileName, sessionIds)
        } catch (error: Exception) {
            // 数据库暂时不可读时继续使用 legacy 存储，避免启动循环或提前丢数据。
            com.nekobot.app.data.local.LocalLogger.e("PlotStory", R.string.log_app_plot_story_migrate_failed, profileName, error.message, throwable = error)
        }
    }

    /** 刷新本地化上下文（语言切换后调用）。 */
    fun refreshLocale() {
        appContext?.let { localizedContext = LocaleHelper.wrap(it) }
    }

    /** 获取本地化字符串（ViewModel 等非 Composable 场景使用）。 */
    fun getString(resId: Int): String = localizedContext?.getString(resId) ?: ""

    fun rebuildNetwork() {
        network.rebuild()
    }

    /** 切换本地 db profile：重建 LocalRepository/UnifiedRepository，广播全局刷新。 */
    fun switchLocalDb(profileName: String, portableImportOwner: Boolean = false) {
        com.nekobot.app.data.local.PortableImportGate.requireSwitchAllowed(profileName, portableImportOwner)
        appContext?.let { ctx ->
            prefs.activeDbName = profileName
            localAutomationSyncJob?.cancel()
            localRepository.close()
            NekobotDatabase.switchProfile(ctx, profileName)
            val db = NekobotDatabase.get(ctx, profileName)
            migrateLegacyPlotStoryProfile(ctx, profileName, db)
            bindGlobalAgentMemory(ctx, profileName)
            localRepository = LocalRepository(db, LocalAiClient(), ctx)
            localRepository.attachAgentNoticeWakeUp()
            unified = UnifiedRepository(prefs, repository, localRepository, ctx)
            localRepository.scheduleTemporarySessionCleanup()
            applicationScope.launch {
                runCatching { localRepository.settleStaleHomeQuickChatDraft() }
            }
            com.nekobot.app.data.local.AchievementManager.switchScope(achievementScopeId())
            _dataSourceRevision.value += 1L
            clearGeneratingSessions()
            applicationScope.launch {
                runCatching { localRepository.migrateStoredSecrets() }
                    .onFailure {
                        com.nekobot.app.data.local.LocalLogger.e("LocalSecrets", R.string.log_app_secrets_migrate_failed, it.message, throwable = it)
                    }
            }
            syncLocalAutomationSchedules()
        }
    }

    /** 切换运行模式并广播 */
    fun switchAppMode(mode: AppMode) {
        prefs.appMode = mode
        com.nekobot.app.data.local.AchievementManager.switchScope(achievementScopeId())
        _appModeFlow.value = mode
        _dataSourceRevision.value += 1L
        _loginStateFlow.value = prefs.isLoggedIn
        clearGeneratingSessions()
        if (mode == AppMode.LOCAL) {
            syncLocalAutomationSchedules()
        }
    }

    private fun achievementScopeId(): String =
        if (prefs.isLocalMode) {
            "local:${prefs.activeDbName}"
        } else {
            "server"
        }

    /**
     * 把 Agent 长期记忆绑定到指定数据库 Profile。
     *
     * 记忆不再跨数据库共享：每个 Profile 读写自己的 `agent/<profile>/global-memory.md`。
     * 若该 Profile 尚无记忆文件、而旧版全局记忆有内容，则挂起一个待确认的迁移询问
     * （见 [pendingMemoryMigration]），由 UI 弹窗让用户选择「迁移」或「留空」。
     * 用户做出选择后不再询问，避免把用户刻意清空的 Profile 反复塞回旧内容。
     */
    private fun bindGlobalAgentMemory(context: android.content.Context, profileName: String) {
        globalAgentMemory = GlobalAgentMemoryStore(context, profileName)
        _pendingMemoryMigration.value = resolvePendingMemoryMigration(context, profileName)
    }

    /**
     * 判断是否需要就旧版全局记忆的迁移询问用户。
     *
     * 只有同时满足以下条件才询问：
     * 1. 还没问过（[PrefsManager.agentMemoryMigrationAsked] 为 false）；
     * 2. 当前 Profile 没有记忆文件（从未有过，或用户已删库重建）；
     * 3. 旧版全局记忆确实有内容可迁移。
     *
     * 注意判据是「文件不存在」而不是「内容为空」：用户主动清空后文件仍在，
     * 不应该再被当成「需要迁移」。
     */
    private fun resolvePendingMemoryMigration(
        context: android.content.Context,
        profileName: String
    ): PendingMemoryMigration? = runCatching {
        if (prefs.agentMemoryMigrationAsked) return@runCatching null
        val store = GlobalAgentMemoryStore(context, profileName)
        if (store.exists()) return@runCatching null
        val legacyContent = GlobalAgentMemoryStore.legacyStore(context).read().content
        if (legacyContent.isBlank()) return@runCatching null
        PendingMemoryMigration(
            profileName = profileName,
            legacyCharCount = legacyContent.length
        )
    }.onFailure {
        com.nekobot.app.data.local.LocalLogger.e("GlobalAgentMemory", R.string.log_app_memory_migration_prompt_failed, it.message, throwable = it)
    }.getOrNull()

    /**
     * 应用用户对记忆迁移的选择，并记录「已询问」，此后不再询问。
     *
     * @param migrate true = 把旧版全局记忆内容拷贝到当前 Profile；false = 保持为空。
     */
    fun resolveMemoryMigration(migrate: Boolean) {
        val pending = _pendingMemoryMigration.value ?: return
        appContext?.let { ctx ->
            runCatching {
                if (migrate) {
                    // 迁移期间用户可能切了 Profile，这里始终写回询问时那个 Profile 的文件，
                    // 而不是当前绑定，避免把旧记忆写进用户刚切过去的库。
                    val target = GlobalAgentMemoryStore(ctx, pending.profileName)
                    if (!target.exists()) {
                        val legacyContent = GlobalAgentMemoryStore.legacyStore(ctx).read().content
                        if (legacyContent.isNotBlank()) target.replace(legacyContent)
                    }
                }
            }.onFailure {
                com.nekobot.app.data.local.LocalLogger.e("GlobalAgentMemory", R.string.log_app_global_memory_migrate_failed, it.message, throwable = it)
            }
        }
        prefs.agentMemoryMigrationAsked = true
        _pendingMemoryMigration.value = null
        // 迁移写入了文件，通知已打开的页面对齐到最新内容。
        _dataSourceRevision.value += 1L
        _memoryChanged.tryEmit(Unit)
    }

    /** 旧版全局记忆等待用户决定是否迁移到当前 Profile。 */
    data class PendingMemoryMigration(
        val profileName: String,
        val legacyCharCount: Int
    )

    /** 广播登录状态变化（登录成功 / 登出 / token 失效）。
     *  本地模式恒为已登录，不接受 false（避免本地模式被强制跳转登录页）。 */
    fun notifyLoginState(loggedIn: Boolean) {
        _loginStateFlow.value = if (prefs.isLocalMode) true else loggedIn
    }
}

class NekobotApp : Application(), coil.ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        if (app.lianxu.independent.LianxuModule.isIsolatedWebProcess(this)) return
        // 最先安装：启动阶段（含 localRepository 初始化）的崩溃同样能被记录下来
        CrashRecorder.install(this)
        app.lianxu.independent.LianxuModule.initialize(this, NekobotModelBridge(this), NekobotRoleBridge(this), ::NekobotPrivacyGate) { context ->
            context.startActivity(android.content.Intent(context, MainActivity::class.java))
        }
        recoverPendingLocalWebDavRestore(this)
        PDFBoxResourceLoader.init(this)
        ServiceContainer.init(this)
        registerForegroundTracking()
        // 事件钩子：app.lifecycle（app.start），异步执行，不阻塞启动
        ServiceContainer.applicationScope.launch {
            runCatching { ServiceContainer.pluginManager.runLifecycleHook("app.start") }
        }
    }

    /** 通过 Activity 生命周期维护全局前后台状态（App 在后台时才发等待提醒通知）。 */
    private fun registerForegroundTracking() {
        registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                private var startedActivities = 0

                override fun onActivityStarted(activity: Activity) {
                    startedActivities += 1
                    if (startedActivities == 1) {
                        ServiceContainer.updateAppForeground(true)
                        com.nekobot.app.data.local.ai.AgentAttentionCenter.recheck()
                        // 回到前台继续被系统打断的关系评估（切后台可能被冻结/回收）。
                        ServiceContainer.resumeCompanionRelationshipAfterForeground()
                    }
                }

                override fun onActivityStopped(activity: Activity) {
                    startedActivities = (startedActivities - 1).coerceAtLeast(0)
                    if (startedActivities == 0) {
                        ServiceContainer.updateAppForeground(false)
                        com.nekobot.app.data.local.ai.AgentAttentionCenter.recheck()
                    }
                }

                override fun onActivityCreated(activity: Activity, savedInstanceState: android.os.Bundle?) = Unit
                override fun onActivityResumed(activity: Activity) = Unit
                override fun onActivityPaused(activity: Activity) = Unit
                override fun onActivitySaveInstanceState(activity: Activity, outState: android.os.Bundle) = Unit
                override fun onActivityDestroyed(activity: Activity) = Unit
            }
        )
    }

    override fun newImageLoader(): coil.ImageLoader {
        return coil.ImageLoader.Builder(this)
            .crossfade(true)
            // 工作区图片接口需要与 Retrofit 相同的 Bearer Token 鉴权。
            .okHttpClient(ServiceContainer.network.client)
            .components {
                // SVG 解码器：用于 AI 提供商 Logo 等矢量图标（assets/providers/）
                add(coil.decode.SvgDecoder.Factory())
                // GIF 动图解码器：API 28+ 用系统 ImageDecoder（性能更优），低版本用纯 Kotlin 解码器
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(coil.decode.ImageDecoderDecoder.Factory())
                } else {
                    add(coil.decode.GifDecoder.Factory())
                }
            }
            .memoryCache {
                coil.memory.MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                coil.disk.DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(256L * 1024 * 1024)
                    .build()
            }
            .build()
    }
}
