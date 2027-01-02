package com.nekobot.app.ui.navigation

import android.content.Context
import android.widget.Toast
import androidx.lifecycle.compose.collectAsStateWithLifecycle

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.nekobot.app.ServiceContainer
import com.nekobot.app.data.local.AppMode
import com.nekobot.app.data.repository.Resource
import com.nekobot.app.ui.adaptive.WindowWidthClass
import com.nekobot.app.ui.adaptive.rememberShouldUseNavDrawer
import com.nekobot.app.ui.adaptive.rememberWindowWidthClass
import com.nekobot.app.ui.screens.aiconfig.AiConfigCenterScreen
import com.nekobot.app.ui.screens.aiconfig.RoleplayBenchmarkScreen
import com.nekobot.app.ui.screens.aiconfig.AiBalanceScreen
import com.nekobot.app.ui.screens.aiconfig.AiConfigScreen
import com.nekobot.app.ui.screens.aiconfig.AiModelsScreen
import com.nekobot.app.ui.screens.aiconfig.FailoverQueueScreen
import com.nekobot.app.ui.screens.aiconfig.LocalAiModelsScreen
import com.nekobot.app.ui.screens.aiconfig.ModelProxyScreen
import com.nekobot.app.ui.screens.aiconfig.OAuthAccountsScreen
import com.nekobot.app.ui.screens.characters.CharacterDetailScreen
import com.nekobot.app.ui.screens.characters.CharacterViewScreen
import com.nekobot.app.ui.screens.characters.CharactersScreen
import com.nekobot.app.ui.screens.chat.ModernChatScreen
import com.nekobot.app.ui.screens.chat.ContextAnalysisScreen
import com.nekobot.app.ui.screens.chat.WorkspaceScreen
import com.nekobot.app.ui.screens.login.LoginScreen
import com.nekobot.app.ui.screens.onboarding.QuickSetupScreen
import com.nekobot.app.ui.screens.memory.MemoryScreen
import com.nekobot.app.ui.screens.memory.ExperienceArchiveScreen
import com.nekobot.app.ui.screens.memory.ExperienceSourceScreen
import com.nekobot.app.ui.screens.memory.ChatLocationScreen
import com.nekobot.app.ui.screens.profile.ProfileScreen
import com.nekobot.app.ui.screens.capabilities.CapabilitiesScreen
import com.nekobot.app.ui.screens.library.LibraryScreen
import com.nekobot.app.ui.screens.search.GlobalSearchScreen
import com.nekobot.app.ui.screens.sessions.SessionsScreen
import com.nekobot.app.ui.screens.sessions.SessionDetailScreen
import com.nekobot.app.ui.screens.sessions.SessionFilter
import com.nekobot.app.ui.screens.home.HomeMode
import com.nekobot.app.ui.screens.home.ModeHomeScreen
import com.nekobot.app.ui.screens.plot.StoryGraphScreen
import com.nekobot.app.ui.screens.settings.ConfigTransferScreen
import com.nekobot.app.ui.screens.settings.DataMaintenanceScreen
import com.nekobot.app.ui.screens.settings.WorkspaceManagerScreen
import com.nekobot.app.ui.screens.settings.DataPortabilityScreen
import com.nekobot.app.ui.screens.settings.DbProfileScreen
import com.nekobot.app.ui.screens.settings.DiagnosticCenterScreen
import com.nekobot.app.ui.screens.settings.AdvancedOptionsScreen
import com.nekobot.app.ui.screens.settings.FeatureSwitchesScreen
import com.nekobot.app.ui.screens.settings.LogViewerScreen
import com.nekobot.app.ui.screens.stickers.StickerStoreScreen
import com.nekobot.app.ui.screens.settings.AbTestSettingsScreen
import com.nekobot.app.ui.screens.settings.AgentSettingsScreen
import com.nekobot.app.ui.screens.settings.SandboxEnvironmentScreen
import com.nekobot.app.ui.screens.settings.BrowserSettingsScreen
import com.nekobot.app.ui.screens.settings.RagSettingsScreen
import com.nekobot.app.ui.screens.settings.SandboxManagementScreen
import com.nekobot.app.ui.screens.settings.SettingsScreen
import com.nekobot.app.ui.screens.settings.StyleSettingsScreen
import com.nekobot.app.ui.screens.settings.SystemSettingsScreen
import com.nekobot.app.ui.screens.settings.SystemOperationsScreen
import com.nekobot.app.ui.screens.settings.GlobalAgentMemoryScreen
import com.nekobot.app.ui.screens.settings.WebDavBackupScreen
import com.nekobot.app.ui.screens.settings.AboutScreen
import com.nekobot.app.ui.screens.settings.DownloadUiState
import com.nekobot.app.ui.screens.settings.DeveloperOptionsScreen
import com.nekobot.app.ui.screens.settings.PerformanceMonitorScreen
import com.nekobot.app.ui.screens.settings.LicenseScreen
import com.nekobot.app.ui.screens.settings.PrivacyScreen
import com.nekobot.app.ui.screens.settings.Wenku8LoginScreen
import com.nekobot.app.ui.screens.settings.UpdateDetailDialog
import com.nekobot.app.ui.screens.statehistory.StateHistoryScreen
import com.nekobot.app.ui.screens.tokens.TokensScreen
import com.nekobot.app.ui.screens.tokens.RoutingHistoryScreen
import com.nekobot.app.ui.screens.worldbook.WorldBookDetailScreen
import com.nekobot.app.ui.screens.worldbook.WorldBookMatchDebugScreen
import com.nekobot.app.ui.screens.worldbook.WorldBooksScreen
import com.nekobot.app.ui.screens.extensions.ExtensionsScreen
import com.nekobot.app.ui.screens.extensions.HooksScreen
import com.nekobot.app.ui.screens.extensions.TaskCenterScreen
import com.nekobot.app.ui.screens.extensions.WorkflowsScreen
import com.nekobot.app.ui.screens.extensions.KnowledgeScreen
import com.nekobot.app.ui.screens.extensions.SkillsScreen
import com.nekobot.app.ui.screens.extensions.SkillStorageScreen
import com.nekobot.app.ui.screens.extensions.ToolsScreen
import com.nekobot.app.ui.screens.extensions.McpServersScreen
import com.nekobot.app.ui.screens.extensions.ChannelsScreen
import com.nekobot.app.ui.screens.extensions.MessageFilterScreen
import com.nekobot.app.ui.screens.extensions.TtsPlaygroundScreen
import com.nekobot.app.ui.screens.extensions.ImageGenerationPlaygroundScreen
import com.nekobot.app.ui.screens.extensions.LoginTokensScreen
import com.nekobot.app.ui.screens.extensions.ApiKeysScreen
import com.nekobot.app.ui.screens.extensions.AchievementsScreen
import com.nekobot.app.ui.screens.extensions.PluginPageScreen
import com.nekobot.app.ui.screens.extensions.PluginsScreen
import com.nekobot.app.ui.components.AchievementUnlockHost
import com.nekobot.app.update.UpdateChecker
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.absoluteValue

private val mainRoutes = setOf(
    Routes.SESSIONS, Routes.LIBRARY, Routes.CAPABILITIES,
    Routes.PROFILE, Routes.MORE
)

// 底栏 Tab 的显示顺序，用于判断横向滑动方向。
private val tabOrder = bottomRoutes

/** 模式首页 → 会话列表的预筛选：各模式只看自己的那类会话。 */
private fun homeModeSessionFilter(mode: HomeMode): SessionFilter = when (mode) {
    HomeMode.CHARACTER -> SessionFilter.CHARACTER_SESSIONS
    HomeMode.AGENT -> SessionFilter.AGENT_SESSIONS
    HomeMode.COMPANION -> SessionFilter.AGENT_CHARACTERS
}

// 入场淡入刻意比滑动更长，滑动到位后透明度还留有一段"余韵"，
// 这段缓慢收尾正是阻尼感的来源。离场淡出更短，让旧页面快速让位。
private const val TAB_FADE_IN_MS = 260
private const val TAB_FADE_DELAY_MS = 20
private const val DETAIL_ANIM_MS = 200
private const val DETAIL_FADE_IN_MS = 300
private const val DETAIL_FADE_OUT_MS = 160
private const val DETAIL_FADE_DELAY_MS = 50

// 点击底栏切换 Tab：先拉起一层与背景同色的"纱幕"盖住旧页，
// 在纱幕完全遮住的瞬间无动画瞬切页面，再让纱幕带阻尼长尾褪去。
// 纱幕是纯色层（graphicsLayer 延迟读取 alpha），动画开销几乎为零；
// 瞬切引发的多页组合/布局开销被藏在纱幕之后——既不卡顿也不闪屏。
// 手势左右滑动切换不经过纱幕，仍走 Pager 的横向滚动。
private const val TAB_CLICK_VEIL_ON_MS = 110
private const val TAB_CLICK_VEIL_OFF_MS = 260

// 左侧抽屉展开 / 收起时，内容避让宽度的动画时长（与抽屉自身宽度动画一致）。
private const val NAV_DRAWER_CLEARANCE_MS = 220

// 阻尼缓动曲线（easeOutQuint 风格）：起步迅猛、末端长尾缓慢趋停，
// 页面像被阻尼滑轨"吸入"到位，而非匀速生硬地切换。
private val DampedEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/**
 * 返回主 Tab 间切换的滑动方向：
 * +1 表示目标在右侧（内容向左推入），-1 表示目标在左侧，0 表示不是主 Tab 间切换（走详情页转场）。
 */
private fun tabDirection(from: String?, to: String?): Int {
    val fromIndex = tabOrder.indexOf(from)
    val toIndex = tabOrder.indexOf(to)
    if (fromIndex == -1 || toIndex == -1 || fromIndex == toIndex) return 0
    return if (toIndex > fromIndex) 1 else -1
}

@Composable
fun NekobotNavGraph() {
    val navController = rememberNavController()
    var isQuickSetupCompleted by remember {
        mutableStateOf(ServiceContainer.prefs.quickSetupCompleted)
    }
    val mainPagerState = rememberPagerState(
        initialPage = 0,
        pageCount = { bottomRoutes.size }
    )
    val mainPagerScope = rememberCoroutineScope()
    // 点击底栏切换 Tab 的纱幕透明度（0 = 无纱幕）；手势左右滑动切换不经过它。
    val tabSwitchVeil = remember { Animatable(0f) }
    var tabClickJob by remember { mutableStateOf<Job?>(null) }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val selectedMainRoute = bottomRoutes.getOrElse(mainPagerState.currentPage) {
        Routes.SESSIONS
    }
    // 底部导航栏与侧边导航栏共用：点击导航项切换到对应主 Tab。
    val onNavItemSelected: (BottomItem) -> Unit = { item ->
        val targetPage = bottomRoutes.indexOf(item.route)
        if (targetPage != -1) {
            if (currentRoute == Routes.SESSIONS) {
                if (targetPage != mainPagerState.currentPage) {
                    // 点击切换：拉起纱幕盖住旧页 → 纱幕全遮时无动画瞬切 →
                    // 纱幕带阻尼长尾褪去显出新页。瞬切引发的多页组合开销
                    // 藏在纱幕之后，不卡顿、不闪屏；
                    // 手势左右滑动仍走横向滚动，两种切换方式互不干扰。
                    tabClickJob?.cancel()
                    tabClickJob = mainPagerScope.launch {
                        tabSwitchVeil.animateTo(
                            1f,
                            tween(TAB_CLICK_VEIL_ON_MS, easing = DampedEasing)
                        )
                        mainPagerState.scrollToPage(targetPage)
                        tabSwitchVeil.animateTo(
                            0f,
                            tween(TAB_CLICK_VEIL_OFF_MS, easing = DampedEasing)
                        )
                    }
                }
            } else {
                // 从详情页等内容回到主 Tab：先滚到目标页再回到会话宿主页。
                mainPagerScope.launch {
                    mainPagerState.scrollToPage(targetPage)
                }
                navController.navigate(Routes.SESSIONS) {
                    popUpTo(Routes.SESSIONS) { inclusive = true }
                    launchSingleTop = true
                }
            }
        }
    }
    // 平板形态（够宽 + 够高）：底部导航栏改为左侧抽屉导航，
    // 主界面 Tab 整体向右避让；手机（含手机横屏）仍用底部导航栏。
    val useNavDrawer = rememberShouldUseNavDrawer()
    // 抽屉默认展开（大屏）/ 收起为窄轨（中等宽度，给内容留出宽度）；
    // 用户的展开状态按窗口宽度类别记忆，旋转屏幕后仍保持。
    val widthClass = rememberWindowWidthClass()
    var navDrawerExpanded by rememberSaveable(widthClass) {
        mutableStateOf(widthClass == WindowWidthClass.Expanded)
    }
    // 避让宽度跟随抽屉宽度一起做动画，展开 / 收起时内容不会被"跳"一下。
    val drawerClearance by animateDpAsState(
        targetValue = if (useNavDrawer) {
            navDrawerLayout().widthFor(navDrawerExpanded)
        } else {
            0.dp
        },
        animationSpec = tween(NAV_DRAWER_CLEARANCE_MS, easing = FastOutSlowInEasing),
        label = "navDrawerClearance"
    )
    // 平板双栏：聊天全屏（会话列表收起）时隐藏底部导航栏，把整屏让给聊天。
    // 仅当确实停留在会话页时才生效，避免滑动到其他 Tab 后底栏仍然消失。
    // 抽屉形态不受此影响：抽屉贴在屏幕左侧、不占用聊天高度，始终可见以便随时切换 Tab。
    var twoPaneChatMaximized by remember { mutableStateOf(false) }
    // 会话列表多选：列表页自己的批量操作栏会占用底部导航栏的位置，期间隐藏导航栏。
    var sessionSelectionMode by remember { mutableStateOf(false) }
    val showNavDrawer = useNavDrawer && currentRoute in mainRoutes
    val showBottomBar = !useNavDrawer && currentRoute in mainRoutes && !(
        (twoPaneChatMaximized || sessionSelectionMode) &&
            currentRoute == Routes.SESSIONS &&
            selectedMainRoute == Routes.SESSIONS
        )

    // 液态玻璃导航已移除：新的导航栏是扁平的纯色 + 细线，不再采样下层页面。
    // 底栏占据的总高度随窗口宽度变化（平板更高），列表底部留白按它推算。
    val bottomBarClearance = rememberBottomBarClearance()

    // 观察全局登录态：登出时自动跳登录页，登录时跳会话页
    val isLoggedIn by ServiceContainer.loginStateFlow.collectAsStateWithLifecycle()
    LaunchedEffect(isLoggedIn, isQuickSetupCompleted) {
        if (!isQuickSetupCompleted) return@LaunchedEffect
        if (!isLoggedIn && currentRoute != Routes.LOGIN) {
            navController.navigate(Routes.LOGIN) {
                popUpTo(0) { inclusive = true }
            }
        } else if (isLoggedIn && currentRoute == Routes.LOGIN) {
            mainPagerState.scrollToPage(0)
            navController.navigate(Routes.SESSIONS) {
                popUpTo(Routes.LOGIN) { inclusive = true }
            }
        }
    }

    // 观察通知点击的待跳转会话 ID
    val pendingSessionId by ServiceContainer.pendingSessionId.collectAsStateWithLifecycle()
    LaunchedEffect(pendingSessionId) {
        val sid = pendingSessionId ?: return@LaunchedEffect
        ServiceContainer.setPendingSessionId(null) // 消费掉
        if (isQuickSetupCompleted && isLoggedIn) {
            navController.navigate(Routes.chat(sid))
        }
    }

    // 插件命令（open_page）触发的页面打开请求
    val pendingPluginPage by ServiceContainer.pendingPluginPage.collectAsStateWithLifecycle()
    LaunchedEffect(pendingPluginPage) {
        val request = pendingPluginPage ?: return@LaunchedEffect
        ServiceContainer.consumePendingPluginPage()
        if (isQuickSetupCompleted && isLoggedIn) {
            navController.navigate(
                Routes.pluginPage(
                    pluginId = request.pluginId,
                    pageId = request.pageId,
                    sessionId = request.sessionId,
                    args = request.args,
                    progressParentId = request.progressParentMessageId
                )
            )
        }
    }

    // 系统分享先回到会话页，内容在用户进入目标聊天后才会被消费。
    val pendingShare by ServiceContainer.pendingShare.collectAsStateWithLifecycle()
    LaunchedEffect(pendingShare?.id, isLoggedIn) {
        if (pendingShare == null || !isQuickSetupCompleted || !isLoggedIn) return@LaunchedEffect
        mainPagerState.scrollToPage(0)
        if (currentRoute != Routes.SESSIONS) {
            navController.navigate(Routes.SESSIONS) {
                launchSingleTop = true
            }
        }
    }

    var shouldOpenLatestSession by remember {
        mutableStateOf(ServiceContainer.prefs.openLatestSessionOnLaunch)
    }
    LaunchedEffect(isQuickSetupCompleted, isLoggedIn, pendingSessionId, pendingShare?.id) {
        if (!shouldOpenLatestSession || !isQuickSetupCompleted || !isLoggedIn) return@LaunchedEffect
        if (pendingSessionId != null || pendingShare != null) {
            shouldOpenLatestSession = false
            return@LaunchedEffect
        }
        shouldOpenLatestSession = false
        val sessionId = runCatching {
            when (val result = ServiceContainer.unified.listSessions()) {
                is Resource.Success -> result.data
                    .maxByOrNull { it.updatedAt ?: it.createdAt.orEmpty() }
                    ?.id
                else -> null
            }
        }.getOrNull()
        sessionId?.let { id ->
            navController.navigate(Routes.chat(id)) {
                launchSingleTop = true
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        NavHost(
            navController = navController,
            startDestination = when {
                !isQuickSetupCompleted -> Routes.QUICK_SETUP
                isLoggedIn -> Routes.SESSIONS
                else -> Routes.LOGIN
            },
            modifier = Modifier
                .fillMaxSize()
                .background(androidx.compose.material3.MaterialTheme.colorScheme.background),
            // 主 Tab 之间（点击底栏触发）：纯阻尼淡入淡出，不再左右位移；
            // 左右滑动切换保留在 Pager 手势上。进入详情页：从右侧滑入形成层级纵深感。
            // 所有淡入淡出统一走阻尼曲线：离场页面快速褪去，
            // 入场页面带长尾缓缓"显影"落实，交叉之间产生柔和的阻尼手感。
            enterTransition = {
                val from = initialState.destination.route
                val to = targetState.destination.route
                val dir = tabDirection(from, to)
                when {
                    // Tab 间切换：纯阻尼淡入，无横向位移
                    dir != 0 -> fadeIn(
                        tween(TAB_FADE_IN_MS, delayMillis = TAB_FADE_DELAY_MS, easing = DampedEasing)
                    )
                    // 回到顶层 Tab（从详情页点底栏、登录完成等）：同样纯淡入
                    to in mainRoutes -> fadeIn(
                        tween(DETAIL_FADE_IN_MS, delayMillis = DETAIL_FADE_DELAY_MS, easing = DampedEasing)
                    )
                    // 进入详情页：从右侧滑入 + 淡入，保留层级纵深感
                    else -> slideInHorizontally(tween(DETAIL_ANIM_MS, easing = DampedEasing)) { w -> w } +
                        fadeIn(
                            tween(
                                DETAIL_FADE_IN_MS,
                                delayMillis = DETAIL_FADE_DELAY_MS,
                                easing = DampedEasing
                            )
                        )
                }
            },
            exitTransition = {
                // 离场统一纯淡出：Tab 切换与详情页被覆盖时均不做横向位移
                fadeOut(tween(DETAIL_FADE_OUT_MS, easing = DampedEasing))
            },
            popEnterTransition = {
                slideInHorizontally(tween(DETAIL_ANIM_MS, easing = DampedEasing)) { w -> -w / 4 } +
                    fadeIn(tween(DETAIL_FADE_IN_MS, easing = DampedEasing))
            },
            popExitTransition = {
                slideOutHorizontally(tween(DETAIL_ANIM_MS, easing = DampedEasing)) { w -> w } +
                    fadeOut(tween(DETAIL_FADE_OUT_MS, easing = DampedEasing))
            }
        ) {
            composable(Routes.QUICK_SETUP) {
                QuickSetupScreen { mode ->
                    ServiceContainer.switchAppMode(mode)
                    ServiceContainer.prefs.quickSetupCompleted = true
                    isQuickSetupCompleted = true
                    val destination = if (mode == AppMode.LOCAL) {
                        Routes.SESSIONS
                    } else {
                        Routes.LOGIN
                    }
                    navController.navigate(destination) {
                        popUpTo(Routes.QUICK_SETUP) { inclusive = true }
                    }
                }
            }
            composable(Routes.LOGIN) {
                LoginScreen(onLoggedIn = {
                    // 广播登录成功，LaunchedEffect 会自动导航到 SESSIONS
                    ServiceContainer.notifyLoginState(true)
                })
            }
            composable(Routes.SESSIONS) {
                // 纱幕颜色与全局背景一致，盖住页面时视觉上等同于"淡入背景色"
                val veilColor = androidx.compose.material3.MaterialTheme.colorScheme.background
                Box(modifier = Modifier.fillMaxSize()) {
                HorizontalPager(
                    state = mainPagerState,
                    // 侧栏形态下 5 个 Tab 整体向右避让，避免被悬浮侧栏压住。
                    modifier = Modifier.fillMaxSize().mainTabInset(drawerClearance),
                    key = { page -> bottomRoutes[page] },
                    beyondViewportPageCount = 1
                ) { page ->
                    // 手势左右滑动时：页面随偏离中心的程度做淡入淡出。
                    // 淡化幅度刻意收敛（图片密集页面过强的透明叠加会引发闪烁感），
                    // 滑出侧轻微褪去、滑入侧缓缓显影，形成柔和的阻尼层次感。
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val pageOffset = (
                                    (mainPagerState.currentPage - page) +
                                        mainPagerState.currentPageOffsetFraction
                                    ).absoluteValue
                                val progress = pageOffset.coerceIn(0f, 1f)
                                alpha = 1f - 0.28f * progress
                            }
                    ) {
                            when (bottomRoutes[page]) {
                                Routes.SESSIONS -> SessionsScreen(
                                    onOpenChat = { id ->
                                        navController.navigate(Routes.chat(id))
                                    },
                                    onOpenDetail = { id ->
                                        navController.navigate(Routes.sessionDetail(id))
                                    },
                                    onOpenStoryGraph = { id ->
                                        navController.navigate(Routes.storyGraph(id))
                                    },
                                    onNavigate = { route ->
                                        navController.navigate(route)
                                    },
                                    onTwoPaneChatMaximizedChange = { maximized ->
                                        twoPaneChatMaximized = maximized
                                    },
                                    onSelectionModeChange = { selecting ->
                                        sessionSelectionMode = selecting
                                    }
                                )

                                Routes.LIBRARY -> LibraryScreen(
                                    onOpenCharacter = { id ->
                                        if (id == "new") navController.navigate(Routes.characterDetail(id))
                                        else navController.navigate(Routes.characterView(id))
                                    },
                                    onOpenEdit = { id ->
                                        navController.navigate(Routes.characterDetail(id))
                                    },
                                    onOpenBook = { id ->
                                        navController.navigate(Routes.worldBookDetail(id))
                                    },
                                    onOpenMatchDebug = {
                                        navController.navigate(Routes.WORLD_BOOK_MATCH_DEBUG)
                                    }
                                )

                                Routes.CAPABILITIES -> CapabilitiesScreen(
                                    onNavigate = { route -> navController.navigate(route) }
                                )

                                Routes.PROFILE -> ProfileScreen(
                                    onNavigate = { route -> navController.navigate(route) },
                                    onLogout = {
                                        ServiceContainer.socket.disconnect()
                                        ServiceContainer.repository.logoutLocal()
                                        ServiceContainer.notifyLoginState(false)
                                    }
                                )

                                Routes.CHARACTERS -> CharactersScreen(
                                    onOpenCharacter = { id ->
                                        if (id == "new") navController.navigate(Routes.characterDetail(id))
                                        else navController.navigate(Routes.characterView(id))
                                    },
                                    onOpenEdit = { id ->
                                        navController.navigate(Routes.characterDetail(id))
                                    }
                                )

                                Routes.WORLD_BOOKS -> WorldBooksScreen(
                                    onOpenBook = { id ->
                                        navController.navigate(Routes.worldBookDetail(id))
                                    },
                                    onOpenMatchDebug = {
                                        navController.navigate(Routes.WORLD_BOOK_MATCH_DEBUG)
                                    }
                                )

                                Routes.TOKENS -> TokensScreen(
                                    onNavigate = { route -> navController.navigate(route) }
                                )

                                Routes.MORE -> ProfileScreen(
                                    onNavigate = { route -> navController.navigate(route) },
                                    onLogout = {
                                        ServiceContainer.socket.disconnect()
                                        ServiceContainer.repository.logoutLocal()
                                        ServiceContainer.notifyLoginState(false)
                                    }
                                )
                            }
                    }
                }

                    // 纱幕：点击底栏切换时拉起盖住页面（见 onItemSelected），
                    // 纯色层 + graphicsLayer 延迟读取 alpha，动画开销几乎为零；
                    // 不带 clickable/pointerInput，不拦截任何触摸事件。
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                alpha = tabSwitchVeil.value
                            }
                            .background(veilColor)
                    )
                }
            }
            /**
             * 模式首页：`mode` 取 HomeModeRoutes 里的值。
             *
             * 一条带参数的平行路由承载所有模式页，新增模式只需补一个分支，
             * 不必再往这里追加 composable。
             */
            composable(
                route = Routes.MODE,
                arguments = listOf(navArgument("mode") { type = NavType.StringType })
            ) { entry ->
                ModeHomeScreen(
                    onOpenStickers = { navController.navigate(Routes.STICKERS) },
                    onProjects = { id -> navController.navigate(id?.let(Routes::project) ?: Routes.PROJECTS) },
                    modeValue = entry.arguments?.getString("mode").orEmpty(),
                    onBack = { navController.popBackStack() },
                    onHome = {
                        navController.navigate(Routes.SESSIONS) {
                            popUpTo(Routes.SESSIONS) { inclusive = false }
                            launchSingleTop = true
                        }
                    },
                    onOpenChat = { id -> navController.navigate(Routes.chat(id)) },
                    onOpenNewChat = { id ->
                        navController.navigate(Routes.chat(id)) {
                            // 欢迎页完成使命：退掉它，聊天返回时直接回首页
                            popUpTo(Routes.MODE) { inclusive = true }
                        }
                    },
                    onOpenSessions = { mode ->
                        navController.navigate(Routes.sessionsList(mode.routeValue))
                    },
                    onSwitchMode = { mode ->
                        navController.navigate(Routes.mode(mode.routeValue)) {
                            // 模式之间是平行页面：切模式替换当前页，不叠返回栈
                            popUpTo(navController.currentDestination?.route ?: Routes.MODE) {
                                inclusive = true
                            }
                            launchSingleTop = true
                        }
                    }
                )
            }
            // 完整会话列表：首页「会话」入口与各模式卡「全部」都落在这里
            composable(
                route = Routes.SESSIONS_LIST,
                arguments = listOf(
                    navArgument("mode") { type = NavType.StringType; defaultValue = "" }
                )
            ) { entry ->
                val modeValue = entry.arguments?.getString("mode").orEmpty()
                SessionsScreen(
                    asHome = false,
                    onBack = { navController.popBackStack() },
                    initialFilter = HomeMode.fromRoute(modeValue)?.let(::homeModeSessionFilter),
                    onOpenChat = { id -> navController.navigate(Routes.chat(id)) },
                    onOpenDetail = { id -> navController.navigate(Routes.sessionDetail(id)) },
                    onOpenStoryGraph = { id -> navController.navigate(Routes.storyGraph(id)) },
                    onNavigate = { route -> navController.navigate(route) }
                )
            }
            composable(
                route = Routes.SESSION_DETAIL,
                arguments = listOf(navArgument("sessionId") { type = NavType.StringType })
            ) { entry ->
                SessionDetailScreen(
                    sessionId = entry.arguments?.getString("sessionId").orEmpty(),
                    onBack = { navController.popBackStack() },
                    onDeleted = {
                        navController.navigate(Routes.SESSIONS) {
                            popUpTo(Routes.SESSIONS) { inclusive = false }
                            launchSingleTop = true
                        }
                    },
                    onOpenExperienceArchive = { id -> navController.navigate(Routes.experienceArchive(id)) }
                )
            }
            composable(
                route = Routes.CHAT,
                arguments = listOf(navArgument("sessionId") { type = NavType.StringType })
            ) { entry ->
                val sessionId = entry.arguments?.getString("sessionId").orEmpty()
                ModernChatScreen(
                    sessionId = sessionId,
                    onBack = { navController.popBackStack() },
                    onOpenChat = { id -> navController.navigate(Routes.chat(id)) },
                    onOpenContextAnalysis = { id -> navController.navigate(Routes.contextAnalysis(id)) },
                    onOpenCompanionMemory = { id -> navController.navigate(Routes.agentCharacterMemory(id)) },
                    onOpenSessionDetail = { id -> navController.navigate(Routes.sessionDetail(id)) },
                    onOpenWorkspace = { id -> navController.navigate(Routes.workspace(id)) },
                    onOpenStoryGraph = { id -> navController.navigate(Routes.storyGraph(id)) },
                    onOpenEnvironmentVariables = { id -> navController.navigate(Routes.sandboxEnvironment(id)) },
                    onOpenWenku8Login = { navController.navigate(Routes.WENKU_LOGIN) },
                    onOpenStickers = { navController.navigate(Routes.STICKERS) },
                    onOpenBrowserSettings = { navController.navigate(Routes.BROWSER_SETTINGS) }
                )
            }
            composable(
                route = Routes.CONTEXT_ANALYSIS,
                arguments = listOf(navArgument("sessionId") { type = NavType.StringType })
            ) { entry ->
                ContextAnalysisScreen(
                    sessionId = entry.arguments?.getString("sessionId").orEmpty(),
                    onBack = { navController.popBackStack() }
                )
            }
            composable(Routes.CHARACTERS) {
                // 已并入「内容库」标签：这里是独立入口（如全局搜索直达），全屏显示、不再避让侧栏
                Box(modifier = Modifier.fillMaxSize()) {
                    CharactersScreen(
                        onOpenCharacter = { id ->
                            // 列表点击 → 只读详情视图；新建仍走编辑页
                            if (id == "new") navController.navigate(Routes.characterDetail(id))
                            else navController.navigate(Routes.characterView(id))
                        },
                        onOpenEdit = { id ->
                            navController.navigate(Routes.characterDetail(id))
                        }
                    )
                }
            }
            composable(
                route = Routes.CHARACTER_VIEW,
                arguments = listOf(navArgument("characterId") { type = NavType.StringType })
            ) { entry ->
                CharacterViewScreen(
                    characterId = entry.arguments?.getString("characterId").orEmpty(),
                    onBack = { navController.popBackStack() },
                    onEdit = { id -> navController.navigate(Routes.characterDetail(id)) },
                    onOpenChat = { id -> navController.navigate(Routes.chat(id)) }
                )
            }
            composable(
                route = Routes.CHARACTER_DETAIL,
                arguments = listOf(navArgument("characterId") { type = NavType.StringType })
            ) { entry ->
                CharacterDetailScreen(
                    characterId = entry.arguments?.getString("characterId").orEmpty(),
                    onBack = { navController.popBackStack() }
                )
            }
            composable(Routes.WORLD_BOOKS) {
                // 同上：世界书详情入口已并入「内容库」，独立进入时全屏显示
                Box(modifier = Modifier.fillMaxSize()) {
                    WorldBooksScreen(
                        onOpenBook = { id ->
                            navController.navigate(Routes.worldBookDetail(id))
                        },
                        onOpenMatchDebug = {
                            navController.navigate(Routes.WORLD_BOOK_MATCH_DEBUG)
                        }
                    )
                }
            }
            composable(Routes.WORLD_BOOK_MATCH_DEBUG) {
                WorldBookMatchDebugScreen(onBack = { navController.popBackStack() })
            }
            composable(
                route = Routes.WORLD_BOOK_DETAIL,
                arguments = listOf(navArgument("bookId") { type = NavType.StringType })
            ) { entry ->
                WorldBookDetailScreen(
                    bookId = entry.arguments?.getString("bookId").orEmpty(),
                    onBack = { navController.popBackStack() }
                )
            }
            // 用量页：从「能力」页进入的详情页，因此顶部带返回、也不避让侧栏
            composable(Routes.TOKENS) {
                Box(modifier = Modifier.fillMaxSize()) {
                    TokensScreen(
                        onNavigate = { route -> navController.navigate(route) },
                        onBack = { navController.popBackStack() }
                    )
                }
            }
            composable(
                route = Routes.LIBRARY,
                arguments = listOf(
                    navArgument("tab") { type = NavType.IntType; defaultValue = 0 }
                )
            ) { entry ->
                Box(modifier = Modifier.fillMaxSize().mainTabInset(drawerClearance)) {
                    LibraryScreen(
                        onOpenCharacter = { id ->
                            if (id == "new") navController.navigate(Routes.characterDetail(id))
                            else navController.navigate(Routes.characterView(id))
                        },
                        onOpenEdit = { id -> navController.navigate(Routes.characterDetail(id)) },
                        onOpenBook = { id -> navController.navigate(Routes.worldBookDetail(id)) },
                        onOpenMatchDebug = { navController.navigate(Routes.WORLD_BOOK_MATCH_DEBUG) },
                        initialTab = entry.arguments?.getInt("tab") ?: 0
                    )
                }
            }
            composable(Routes.CAPABILITIES) {
                Box(modifier = Modifier.fillMaxSize().mainTabInset(drawerClearance)) {
                    CapabilitiesScreen(onNavigate = { route -> navController.navigate(route) })
                }
            }
            composable(Routes.MORE) {
                Box(modifier = Modifier.fillMaxSize().mainTabInset(drawerClearance)) {
                    ProfileScreen(
                        onNavigate = { route -> navController.navigate(route) },
                        onLogout = {
                            ServiceContainer.socket.disconnect()
                            ServiceContainer.repository.logoutLocal()
                            ServiceContainer.notifyLoginState(false)
                        }
                    )
                }
            }
            composable(Routes.GLOBAL_SEARCH) {
                GlobalSearchScreen(
                    onBack = { navController.popBackStack() },
                    onNavigate = { route -> navController.navigate(route) }
                )
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    onLogout = {
                        ServiceContainer.socket.disconnect()
                        ServiceContainer.repository.logoutLocal()
                        ServiceContainer.notifyLoginState(false)
                    },
                    onNavigate = { route -> navController.navigate(route) },
                    onBack = { navController.popBackStack() }
                )
            }
            composable(Routes.STATE_HISTORY) {
                StateHistoryScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.SYSTEM_SETTINGS) {
                SystemSettingsScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.SYSTEM_OPERATIONS) {
                SystemOperationsScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.AGENT_MEMORY) {
                GlobalAgentMemoryScreen(
                    onBack = { navController.popBackStack() },
                    isCurrentDestination = currentRoute == Routes.AGENT_MEMORY,
                    onLocate = { sessionId, messageId ->
                        navController.navigate(if (messageId == null) Routes.chat(sessionId) else Routes.chatLocation(sessionId, messageId))
                    }
                )
            }
            composable(Routes.AI_CONFIG_CENTER) {
                AiConfigCenterScreen(
                    onBack = { navController.popBackStack() },
                    onNavigate = { route -> navController.navigate(route) }
                )
            }
            composable(Routes.AI_CONFIG) {
                AiConfigScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.AI_MODELS) {
                AiModelsScreen(onBack = { navController.popBackStack() },
                    onEditModel = { navController.navigate(Routes.aiModelEditor(false, it)) })
            }
            composable(Routes.AI_FAILOVER) {
                FailoverQueueScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.ROLEPLAY_BENCHMARK) {
                RoleplayBenchmarkScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.LOCAL_AI_MODELS) {
                LocalAiModelsScreen(onBack = { navController.popBackStack() },
                    onEditModel = { navController.navigate(Routes.aiModelEditor(true, it)) })
            }
            composable(
                Routes.AI_MODEL_EDITOR,
                arguments = listOf(
                    navArgument("local") { type = NavType.BoolType },
                    navArgument("modelId") { type = NavType.StringType; nullable = true; defaultValue = null }
                )
            ) { entry ->
                val local = entry.arguments?.getBoolean("local") == true
                val parent = remember(entry) {
                    navController.getBackStackEntry(if (local) Routes.LOCAL_AI_MODELS else Routes.AI_MODELS)
                }
                val modelId = entry.arguments?.getString("modelId")
                if (local) {
                    com.nekobot.app.ui.screens.aiconfig.LocalAiModelEditorRoute(modelId,
                        vm = androidx.lifecycle.viewmodel.compose.viewModel(parent), onBack = { navController.popBackStack() })
                } else {
                    com.nekobot.app.ui.screens.aiconfig.ServerAiModelEditorRoute(modelId,
                        vm = androidx.lifecycle.viewmodel.compose.viewModel(parent), onBack = { navController.popBackStack() })
                }
            }
            composable(Routes.MODEL_PROXY) {
                ModelProxyScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.OAUTH_ACCOUNTS) {
                OAuthAccountsScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.AI_BALANCE) {
                AiBalanceScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.MEMORY) {
                MemoryScreen(onBack = { navController.popBackStack() })
            }
            composable(
                route = Routes.MEMORY_ENTRY,
                arguments = listOf(
                    navArgument("focus") { type = NavType.StringType; nullable = true; defaultValue = null }
                )
            ) { entry ->
                MemoryScreen(
                    onBack = { navController.popBackStack() },
                    focusId = entry.arguments?.getString("focus")
                )
            }
            composable(Routes.AGENT_CHARACTER_MEMORY) {
                com.nekobot.app.ui.screens.memory.AgentCharacterMemoryDirectoryScreen(
                    onBack = { navController.popBackStack() },
                    onOpen = { sessionId -> navController.navigate(Routes.agentCharacterMemory(sessionId)) }
                )
            }
            composable(Routes.COMPANION_CREATE) {
                com.nekobot.app.ui.screens.sessions.CompanionCreateScreen(
                    onBack = { navController.popBackStack() },
                    onOpen = { sessionId -> navController.navigate(Routes.chat(sessionId)) {
                        popUpTo(Routes.COMPANION_CREATE) { inclusive = true }
                    } },
                    onNewCharacter = { navController.navigate(Routes.characterDetail("new")) },
                    onModelSettings = { navController.navigate(Routes.LOCAL_AI_MODELS) }
                )
            }
            composable(
                route = Routes.AGENT_CHARACTER_MEMORY_DETAIL,
                arguments = listOf(navArgument("sessionId") { type = NavType.StringType })
            ) { entry ->
                val sessionId = entry.arguments?.getString("sessionId").orEmpty()
                com.nekobot.app.ui.screens.memory.FusedCompanionMemoryScreen(
                    sessionId, { navController.popBackStack() },
                    { messageId -> navController.navigate(Routes.chatLocation(sessionId, messageId)) { launchSingleTop = true } }
                )
            }
            composable(
                route = Routes.EXPERIENCE_ARCHIVE,
                arguments = listOf(navArgument("sessionId") { type = NavType.StringType })
            ) { entry ->
                ExperienceArchiveScreen(
                    sessionId = entry.arguments?.getString("sessionId").orEmpty(),
                    onBack = { navController.popBackStack() },
                    onLocateMemory = { messageId -> navController.navigate(Routes.chatLocation(entry.arguments?.getString("sessionId").orEmpty(), messageId, null)) { launchSingleTop = true } },
                    onOpenSource = { archiveId ->
                        navController.navigate(Routes.experienceSource(entry.arguments?.getString("sessionId").orEmpty(), archiveId)) { launchSingleTop = true }
                    }
                )
            }
            composable(
                route = Routes.EXPERIENCE_SOURCE,
                arguments = listOf(navArgument("sessionId") { type = NavType.StringType }, navArgument("archiveId") { type = NavType.StringType })
            ) { entry ->
                val sessionId = entry.arguments?.getString("sessionId").orEmpty()
                val archiveId = entry.arguments?.getString("archiveId").orEmpty()
                ExperienceSourceScreen(
                    sessionId = sessionId,
                    archiveId = archiveId,
                    onBack = { navController.popBackStack() },
                    onLocate = { messageId -> navController.navigate(Routes.chatLocation(sessionId, messageId, archiveId)) { launchSingleTop = true } }
                )
            }
            composable(
                route = Routes.CHAT_LOCATION,
                arguments = listOf(
                    navArgument("sessionId") { type = NavType.StringType },
                    navArgument("messageId") { type = NavType.StringType },
                    navArgument("archiveId") { type = NavType.StringType; nullable = true; defaultValue = null }
                )
            ) { entry ->
                val sessionId = entry.arguments?.getString("sessionId").orEmpty()
                ChatLocationScreen(
                    sessionId = sessionId,
                    messageId = entry.arguments?.getString("messageId").orEmpty(),
                    archiveId = entry.arguments?.getString("archiveId"),
                    onBack = { navController.popBackStack() },
                    onLatest = {
                        if (!navController.popBackStack(Routes.chat(sessionId), false)) {
                            navController.navigate(Routes.chat(sessionId)) {
                                popUpTo(Routes.CHAT_LOCATION) { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    }
                )
            }
            composable(Routes.STYLE_SETTINGS) {
                StyleSettingsScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.RELATIONSHIP_BACKGROUND) {
                com.nekobot.app.ui.screens.settings.RelationshipBackgroundScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.PROJECTS) {
                com.nekobot.app.ui.screens.projects.ProjectCenterScreen(
                    onBack = { navController.popBackStack() },
                    onNavigate = { navController.navigate(it) }
                )
            }
            composable(Routes.PROJECT, arguments = listOf(navArgument("projectId") { type = NavType.StringType })) { entry ->
                com.nekobot.app.ui.screens.projects.ProjectScreen(
                    id = entry.arguments?.getString("projectId").orEmpty(),
                    onBack = { navController.popBackStack() },
                    onNavigate = { navController.navigate(it) }
                )
            }
            composable(
                route = Routes.WORKSPACE,
                arguments = listOf(navArgument("sessionId") { type = NavType.StringType })
            ) { entry ->
                WorkspaceScreen(
                    onOpenProject = { navController.navigate(Routes.project(it)) },
                    sessionId = entry.arguments?.getString("sessionId").orEmpty(),
                    onBack = { navController.popBackStack() }
                )
            }
            composable(
                route = Routes.WORKSPACE_ENTRY,
                arguments = listOf(
                    navArgument("sessionId") { type = NavType.StringType },
                    navArgument("path") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("dir") { type = NavType.BoolType; defaultValue = false }
                )
            ) { entry ->
                WorkspaceScreen(
                    onOpenProject = { navController.navigate(Routes.project(it)) },
                    sessionId = entry.arguments?.getString("sessionId").orEmpty(),
                    focusPath = entry.arguments?.getString("path"),
                    focusIsDirectory = entry.arguments?.getBoolean("dir") == true,
                    onBack = { navController.popBackStack() }
                )
            }
            composable(
                route = Routes.STORY_GRAPH,
                arguments = listOf(navArgument("sessionId") { type = NavType.StringType })
            ) { entry ->
                StoryGraphScreen(
                    sessionId = entry.arguments?.getString("sessionId").orEmpty(),
                    onBack = { navController.popBackStack() }
                )
            }
            composable(Routes.FEATURE_SWITCHES) {
                FeatureSwitchesScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.ADVANCED_OPTIONS) {
                AdvancedOptionsScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.AGENT_SETTINGS) {
                AgentSettingsScreen(
                    onBack = { navController.popBackStack() },
                    onNavigate = { route -> navController.navigate(route) }
                )
            }
            composable(Routes.BROWSER_SETTINGS) {
                BrowserSettingsScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.SANDBOX_MANAGEMENT) {
                SandboxManagementScreen(onBack = { navController.popBackStack() })
            }
            composable(
                Routes.SANDBOX_ENVIRONMENT,
                arguments = listOf(navArgument("sessionId") { type = NavType.StringType; nullable = true; defaultValue = null }),
            ) { entry ->
                SandboxEnvironmentScreen(
                    sessionId = entry.arguments?.getString("sessionId"),
                    onBack = { navController.popBackStack() },
                )
            }
            composable(Routes.DATA_MAINTENANCE) {
                DataMaintenanceScreen(
                    onBack = { navController.popBackStack() },
                    onNavigate = { route -> navController.navigate(route) }
                )
            }
            composable(Routes.WORKSPACE_MANAGER) {
                WorkspaceManagerScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.DATA_PORTABILITY) {
                DataPortabilityScreen(onBack = { navController.popBackStack() }, onNavigate = { navController.navigate(it) })
            }
            composable(Routes.STICKERS) {
                StickerStoreScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.CONFIG_TRANSFER) {
                ConfigTransferScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.WEBDAV_BACKUP) {
                WebDavBackupScreen(onBack = { navController.popBackStack() })
            }
            // ==================== 关于 / 许可证 / 隐私 ====================
            composable(Routes.ABOUT) {
                AboutScreen(
                    onBack = { navController.popBackStack() },
                    onNavigate = { route -> navController.navigate(route) },
                    onOpenLicense = { navController.navigate(Routes.LICENSE) },
                    onOpenPrivacy = { navController.navigate(Routes.PRIVACY) }
                )
            }
            composable(Routes.DEVELOPER_OPTIONS) {
                DeveloperOptionsScreen(
                    onBack = { navController.popBackStack() },
                    onOpenPerformanceMonitor = {
                        navController.navigate(Routes.PERFORMANCE_MONITOR)
                    }
                )
            }
            composable(Routes.PERFORMANCE_MONITOR) {
                PerformanceMonitorScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.WENKU_LOGIN) {
                Wenku8LoginScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.LICENSE) {
                LicenseScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.PRIVACY) {
                PrivacyScreen(onBack = { navController.popBackStack() })
            }
            // ==================== 扩展功能（仅远程模式）====================
            composable(Routes.EXTENSIONS) {
                ExtensionsScreen(
                    onBack = { navController.popBackStack() },
                    onNavigate = { route -> navController.navigate(route) }
                )
            }
            composable(Routes.ACHIEVEMENTS) {
                AchievementsScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.HOOKS) {
                HooksScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.TASK_CENTER) {
                TaskCenterScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.WORKFLOWS) {
                WorkflowsScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.KNOWLEDGE) {
                KnowledgeScreen(
                    onBack = { navController.popBackStack() },
                    onNavigate = { route -> navController.navigate(route) }
                )
            }
            composable(Routes.RAG_SETTINGS) {
                RagSettingsScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.SKILLS) {
                SkillsScreen(
                    onBack = { navController.popBackStack() },
                    onOpenStorage = { skill ->
                        skill.name.takeIf { it.isNotBlank() }?.let { name ->
                            navController.navigate(Routes.skillDetail(name))
                        }
                    }
                )
            }
            composable(
                route = Routes.SKILL_DETAIL,
                arguments = listOf(navArgument("skillId") { type = NavType.StringType })
            ) { entry ->
                val skillId = entry.arguments?.getString("skillId").orEmpty()
                SkillStorageScreen(
                    skillName = java.net.URLDecoder.decode(skillId, "UTF-8"),
                    onBack = { navController.popBackStack() }
                )
            }
            composable(Routes.TOOLS) {
                ToolsScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.MCP_SERVERS) {
                McpServersScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.CHANNELS) {
                ChannelsScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.MESSAGE_FILTER) {
                MessageFilterScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.TTS_PLAYGROUND) {
                TtsPlaygroundScreen(onBack = { navController.popBackStack() }, onConfigureModels = { navController.navigate(Routes.AI_CONFIG_CENTER) })
            }
            composable(Routes.IMAGE_GENERATION_PLAYGROUND) {
                ImageGenerationPlaygroundScreen(onBack = { navController.popBackStack() }, onConfigureModels = { navController.navigate(Routes.AI_CONFIG_CENTER) })
            }
            composable(Routes.LOGIN_TOKENS) {
                LoginTokensScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.API_KEYS) {
                ApiKeysScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.PLUGINS) {
                PluginsScreen(
                    onBack = { navController.popBackStack() },
                    onNavigate = { route -> navController.navigate(route) }
                )
            }
            composable(
                route = Routes.PLUGIN_PAGE,
                arguments = listOf(
                    navArgument("pluginId") { type = NavType.StringType },
                    navArgument("pageId") { type = NavType.StringType },
                    navArgument("sessionId") {
                        type = NavType.StringType
                        defaultValue = ""
                    },
                    navArgument("args") {
                        type = NavType.StringType
                        defaultValue = ""
                    },
                    navArgument("progressParent") {
                        type = NavType.StringType
                        defaultValue = ""
                    }
                )
            ) { entry ->
                val pluginId = java.net.URLDecoder.decode(
                    entry.arguments?.getString("pluginId").orEmpty(),
                    "UTF-8"
                )
                val pageId = java.net.URLDecoder.decode(
                    entry.arguments?.getString("pageId").orEmpty(),
                    "UTF-8"
                )
                val sessionId = entry.arguments?.getString("sessionId")
                    .orEmpty()
                    .takeIf { it.isNotBlank() }
                val launchArgs = entry.arguments?.getString("args")
                    .orEmpty()
                    .takeIf { it.isNotBlank() }
                val progressParentId = entry.arguments?.getString("progressParent")
                    .orEmpty()
                    .takeIf { it.isNotBlank() }
                PluginPageScreen(
                    pluginId = pluginId,
                    pageId = pageId,
                    sessionId = sessionId,
                    launchArgs = launchArgs,
                    progressParentId = progressParentId,
                    onBack = { navController.popBackStack() }
                )
            }
            composable(Routes.DB_PROFILE) {
                DbProfileScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.DIAGNOSTIC_CENTER) {
                DiagnosticCenterScreen(onBack = { navController.popBackStack() },
                    onExportProblem = { navController.navigate(Routes.PROBLEM_DIAGNOSTIC) })
            }
            composable(Routes.PROBLEM_DIAGNOSTIC) {
                com.nekobot.app.ui.screens.settings.ProblemDiagnosticScreen(onBack = { navController.popBackStack() })
            }
            // 日志查看（等级筛选 + 关键词搜索）
            composable(Routes.LOGS) {
                LogViewerScreen(onBack = { navController.popBackStack() })
            }
            // 路由决策历史
            composable(Routes.ROUTING_HISTORY) {
                RoutingHistoryScreen(onBack = { navController.popBackStack() })
            }
            // A/B 测试配置
            composable(Routes.AB_TEST_SETTINGS) {
                AbTestSettingsScreen(onBack = { navController.popBackStack() })
            }
        }

        // 底部导航栏：贴在屏幕底部的一条实心栏（纯底色 + 1dp 顶线）。
        // 不再是悬浮胶囊，也不再采样模糊；页面内容的底部留白由 rememberBottomBarClearance 推算。
        if (showBottomBar) {
            NekoBottomNav(
                items = bottomItems(),
                selectedRoute = if (currentRoute == Routes.SESSIONS) {
                    selectedMainRoute
                } else {
                    currentRoute
                },
                modifier = Modifier.align(Alignment.BottomCenter),
                onItemSelected = onNavItemSelected,
            )
        }

        // 平板形态：同样的导航项改为左侧抽屉（贴左边缘、贯穿整屏），
        // 顶部标题行右侧的按钮可在「展开」与「收起成窄轨」之间切换。
        // 抽屉与底栏互斥（由 useNavDrawer 决定），两者共用同一套切换逻辑。
        if (showNavDrawer) {
            NekoNavDrawer(
                items = bottomItems(),
                selectedRoute = if (currentRoute == Routes.SESSIONS) {
                    selectedMainRoute
                } else {
                    currentRoute
                },
                expanded = navDrawerExpanded,
                onToggleExpanded = { navDrawerExpanded = !navDrawerExpanded },
                modifier = Modifier.align(Alignment.CenterStart),
                onItemSelected = onNavItemSelected,
            )
        }
        AchievementUnlockHost()
        StartupUpdateHost()
    }
}

/** 主界面 Tab 页在抽屉形态下整体向右避让；详情页不避让，保持全屏。 */
private fun Modifier.mainTabInset(clearance: Dp): Modifier =
    if (clearance > 0.dp) this.padding(start = clearance) else this

/** 应用启动后静默检查更新，仅在发现未忽略的新版本时显示提示。 */
@Composable
private fun StartupUpdateHost() {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val currentVersion = remember(context) { getCurrentAppVersion(context) }
    var updateInfo by remember { mutableStateOf<UpdateChecker.ReleaseInfo?>(null) }
    val downloadStateFlow = remember { MutableStateFlow<DownloadUiState>(DownloadUiState.Idle) }
    val downloadState by downloadStateFlow.collectAsStateWithLifecycle()

    LaunchedEffect(currentVersion) {
        UpdateChecker.consumeStartupUpdatePreview(context)?.let { preview ->
            updateInfo = preview
            return@LaunchedEffect
        }
        when (val result = UpdateChecker.checkForUpdate(context, currentVersion)) {
            is UpdateChecker.CheckResult.Available -> {
                if (!UpdateChecker.isVersionIgnored(context, result.info.tagName)) {
                    updateInfo = result.info
                }
            }
            else -> Unit
        }
    }

    val info = updateInfo ?: return
    UpdateDetailDialog(
        info = info,
        currentVersion = currentVersion,
        downloadState = downloadState,
        onDismiss = {
            updateInfo = null
            downloadStateFlow.value = DownloadUiState.Idle
        },
        onDownload = { asset ->
            if (downloadState is DownloadUiState.Downloading) return@UpdateDetailDialog
            downloadStateFlow.value = DownloadUiState.Downloading(0)
            coroutineScope.launch {
                when (
                    val result = UpdateChecker.downloadApk(context, asset) { progress ->
                        downloadStateFlow.value = when (progress) {
                            is UpdateChecker.DownloadResult.Progress -> {
                                DownloadUiState.Downloading(progress.percent)
                            }
                            is UpdateChecker.DownloadResult.Done -> DownloadUiState.Done(progress.file)
                            is UpdateChecker.DownloadResult.Error -> DownloadUiState.Idle
                        }
                    }
                ) {
                    is UpdateChecker.DownloadResult.Done -> {
                        runCatching {
                            context.startActivity(UpdateChecker.buildInstallIntent(context, result.file))
                        }.onFailure {
                            Toast.makeText(
                                context,
                                context.getString(com.nekobot.app.R.string.update_install_failed),
                                Toast.LENGTH_LONG
                            ).show()
                            runCatching { context.startActivity(UpdateChecker.buildReleasesPageIntent()) }
                        }
                    }
                    is UpdateChecker.DownloadResult.Error -> {
                        downloadStateFlow.value = DownloadUiState.Idle
                        Toast.makeText(
                            context,
                            context.getString(com.nekobot.app.R.string.update_download_failed, result.message),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                    else -> Unit
                }
            }
        },
        onOpenInBrowser = {
            runCatching { context.startActivity(UpdateChecker.buildReleasesPageIntent()) }
        },
        showIgnoreOption = true,
        onIgnoreVersion = { tagName ->
            if (UpdateChecker.isStartupUpdatePreview(tagName)) {
                UpdateChecker.ignoreStartupUpdatePreview(context)
            } else {
                UpdateChecker.ignoreVersion(context, tagName)
            }
        }
    )
}

private fun getCurrentAppVersion(context: Context): String = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "unknown"
}.getOrDefault("unknown")
