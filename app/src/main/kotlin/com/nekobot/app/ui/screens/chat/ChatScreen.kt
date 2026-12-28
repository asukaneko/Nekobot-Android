package com.nekobot.app.ui.screens.chat
import androidx.compose.material.icons.filled.BugReport

import androidx.compose.ui.platform.LocalResources

import androidx.compose.material.icons.filled.Info
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.ui.platform.testTag
import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.key

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border as visibleBorder
import com.nekobot.app.ui.components.withoutBorder as border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardDoubleArrowDown
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.KeyboardHide
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import com.nekobot.app.ui.components.GlassDropdownMenu as DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import com.nekobot.app.ui.components.BorderlessOutlinedButton as OutlinedButton
import com.nekobot.app.ui.components.BorderlessOutlinedTextField as OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt
import java.io.File
import java.io.FileOutputStream
import android.provider.OpenableColumns
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent
import coil.request.ImageRequest
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import com.nekobot.app.R
import com.nekobot.app.data.model.Message
import com.nekobot.app.data.model.AgentTodo
import com.nekobot.app.data.model.CharacterPreset
import com.nekobot.app.data.model.ReasoningEffort
import com.nekobot.app.data.model.ThinkingCard
import com.nekobot.app.data.model.ThinkingStep
import com.nekobot.app.data.local.ChatInputLayoutMode
import com.nekobot.app.data.local.db.LocalMessageImageEntity
import com.nekobot.app.data.local.LivePipelineMode
import com.nekobot.app.data.local.PrefsManager
import com.nekobot.app.data.local.VISION_FAILURE_MARKER
import com.nekobot.app.data.local.agentContextSummaryBoundaryId
import com.nekobot.app.data.local.isAgentContextSummary
import com.nekobot.app.data.local.isLocalCommandMessage
import com.nekobot.app.data.local.ai.terminal.TerminalEmulator
import com.nekobot.app.data.local.ai.AgentRecoveryState
import com.nekobot.app.data.local.ai.AgentToolLimits
import com.nekobot.app.data.local.ai.toRecoveryState
import com.nekobot.app.data.model.MessageFavoriteRequest
import com.nekobot.app.data.model.Session
import com.nekobot.app.data.model.TtsPreviewRequest
import com.nekobot.app.data.model.UpdateSessionRequest
import com.nekobot.app.data.remote.ExecConfirmationRequest
import com.nekobot.app.data.remote.ExecAuthorization
import com.nekobot.app.data.remote.RealtimeEvent
import com.nekobot.app.data.remote.SocketState
import com.nekobot.app.data.remote.targetSessionId
import com.nekobot.app.data.repository.Resource
import com.nekobot.app.ServiceContainer
import com.nekobot.app.ui.BaseViewModel
import com.nekobot.app.ui.adaptive.liveRegion
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.nekobot.app.ui.components.ErrorToast
import com.nekobot.app.ui.components.aiBubbleBorderColor
import com.nekobot.app.ui.components.aiBubbleContainerColor
import com.nekobot.app.ui.components.chatBubbleAppearance
import com.nekobot.app.ui.components.chatBubbleShape
import com.nekobot.app.ui.components.GlassCard
import com.nekobot.app.ui.components.MarkdownText
import com.nekobot.app.ui.components.NekoDialog
import com.nekobot.app.ui.components.ThirdPartyPluginConsentContent
import com.nekobot.app.ui.components.WorkspaceSetPickerDialog
import com.nekobot.app.ui.components.builtinToolParameterEntries
import com.nekobot.app.ui.components.rememberWorkspaceSetController
import com.nekobot.app.ui.components.workspaceSetNameOf
import com.nekobot.app.ui.components.resolveAvatarUrl
import com.nekobot.app.ui.components.toolDescResId
import com.nekobot.app.ui.components.toolNameResId
import com.nekobot.app.ui.components.localToolDefinitionDescription
import com.nekobot.app.ui.components.ToolParameterList
import com.nekobot.app.ui.theme.BubbleUser
import com.nekobot.app.ui.theme.BubbleUserLight
import com.nekobot.app.ui.theme.accentLink
import com.nekobot.app.ui.theme.accentSuccess
import com.nekobot.app.ui.theme.linkColorOnBubble
import com.nekobot.app.ui.theme.parseHexColor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn

/**
 * 对话页：展示会话消息列表与输入栏，支持发送、重新生成、停止、清空、删除消息。
 * 进入页面自动加载 [sessionId] 的消息与会话信息。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ChatScreen(
    sessionId: String,
    onBack: () -> Unit,
    onOpenChat: (String) -> Unit = {},
    onOpenSessionDetail: (String) -> Unit = {},
    onOpenWorkspace: (String) -> Unit = {},
    onOpenStoryGraph: (String) -> Unit = {},
    onOpenEnvironmentVariables: (String) -> Unit = {},
    /** 内置浏览器「更多 → 浏览器设置」入口。 */
    onOpenBrowserSettings: () -> Unit = {},
    externalListState: androidx.compose.foundation.lazy.LazyListState? = null,
    customBottomBar: (@Composable () -> Unit)? = null,
    onOpenCompanionSettings: (() -> Unit)? = null,
    companionUtilityRequest: CompanionChatUtility? = null,
    onCompanionUtilityHandled: () -> Unit = {},
    // 平板双栏嵌入会话页时，底部悬浮导航栏盖住覆盖层输入区，需要整体抬升避让
    embeddedBottomBarClearance: Dp = 0.dp,
    interactionVisible: Boolean = true
) {
    val textResources = LocalResources.current
    val viewModel: ChatViewModel = viewModel()
    val memoryDecision by viewModel.memoryMessageDecision.collectAsStateWithLifecycle()
    val memoryDecisionBusy by viewModel.memoryMessageDecisionBusy.collectAsStateWithLifecycle()
    val memoryDecisionError by viewModel.memoryMessageDecisionError.collectAsStateWithLifecycle()
    val memoryForeground by viewModel.memoryChatForeground.collectAsStateWithLifecycle()
    val review by viewModel.lockedMemoryReview.collectAsStateWithLifecycle()
    val reviewBusy by viewModel.lockedMemoryReviewBusy.collectAsStateWithLifecycle()
    val reviewError by viewModel.lockedMemoryReviewError.collectAsStateWithLifecycle()
    val memoryDataRevision by ServiceContainer.dataSourceRevision.collectAsStateWithLifecycle()
    val memorySessionGenerating by viewModel.sessionGenerating.collectAsStateWithLifecycle()
    memoryDecision?.takeIf { it.change.sessionId == sessionId && memoryForeground && interactionVisible }?.let {
        com.nekobot.app.ui.screens.memory.CompanionMemoryTheme {
        com.nekobot.app.ui.screens.memory.CompanionMessageMemoryDialog(it, memoryDecisionBusy, memoryDecisionError,
            onChoice = viewModel::chooseMessageMemories)
        }
    }
    review?.takeIf { it.review.sessionId == sessionId && memoryForeground && interactionVisible && memoryDecision == null }?.let {
        com.nekobot.app.ui.screens.memory.CompanionMemoryTheme {
        com.nekobot.app.ui.screens.memory.CompanionLockedMemoryDialog(it, reviewBusy, reviewError,
            onDismiss = viewModel::dismissLockedMemoryReview, onResolve = viewModel::resolveLockedMemoryReview)
        }
    }
    val messageMotion = remember(sessionId) { MessageMotionRegistry(System.currentTimeMillis()) }
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val delayReplyBubbleStatus by viewModel.delayReplyBubbleStatus.collectAsStateWithLifecycle()
    // 历史分页：是否还有更早消息 / 是否正在加载更早的一页
    val hasOlderMessages by viewModel.hasOlderMessages.collectAsStateWithLifecycle()
    val loadingOlderMessages by viewModel.loadingOlderMessages.collectAsStateWithLifecycle()
    val messageImages by viewModel.messageImages.collectAsStateWithLifecycle()
    val ttsStates by viewModel.ttsStates.collectAsStateWithLifecycle()
    val liveStreamingSubtitle by viewModel.streamingContentPreview.collectAsStateWithLifecycle()
    val session by viewModel.session.collectAsStateWithLifecycle()
    // Agent 会话开启「继承完整角色能力」后按角色会话渲染：显示角色头像，气泡不再占满整宽。
    val inheritsCharacter = session?.sessionMode == "agent" && session?.inheritCharacter == true
    val companionExamples by viewModel.companionExamples.collectAsStateWithLifecycle()
    val companionExamplesNoticeDismissed by viewModel.companionExamplesNoticeDismissed.collectAsStateWithLifecycle()
    val companionChat = session?.companionMode == true
    var problemDiagnosticReply by remember(sessionId) { mutableStateOf<String?>(null) }
    val companionName = companionChatTitle(session)
    val companionPortrait = companionPhotoPath(session?.portrait, session?.characterAvatar)
    val showAiAvatar = companionChat || session?.sessionMode != "agent" || inheritsCharacter
    val fillAiWidth = !companionChat && session?.sessionMode == "agent" && !inheritsCharacter
    // 临时会话：不保存记录、不使用全局记忆，随时可以结束并清除。
    val temporarySession = com.nekobot.app.data.local.TemporarySession.isTemporary(sessionId)
    val groupCharacters by viewModel.groupCharacters.collectAsStateWithLifecycle()
    val sending by viewModel.sending.collectAsStateWithLifecycle()
    val inPlaceRoleplay by viewModel.inPlaceRoleplay.collectAsStateWithLifecycle()
    val sceneView = rememberChatScene(viewModel, sessionId, session)
    val loading by viewModel.loading.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val toast by viewModel.toast.collectAsStateWithLifecycle()
    val plotChoices by viewModel.plotChoices.collectAsStateWithLifecycle()
    val plotChoicesLoading by viewModel.plotChoicesLoading.collectAsStateWithLifecycle()
    val selectionMode by viewModel.selectionMode.collectAsStateWithLifecycle()
    val selectedIds by viewModel.selectedMessageIds.collectAsStateWithLifecycle()
    val execConfirmation by viewModel.execConfirmation.collectAsStateWithLifecycle()
    var subagentControlTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    val askUserQuestion by viewModel.askUserQuestion.collectAsStateWithLifecycle()
    val pluginInstallConfirmation by viewModel.pluginInstallConfirmation.collectAsStateWithLifecycle()
    val hookNotifications by viewModel.hookNotifications.collectAsStateWithLifecycle()
    val agentRecovery by viewModel.agentRecovery.collectAsStateWithLifecycle()
    val agentContextCompressionInProgress by viewModel.agentContextCompressionInProgress.collectAsStateWithLifecycle()
    LaunchedEffect(sessionId, session?.companionMode, sending, memorySessionGenerating, agentContextCompressionInProgress,
        messages.lastOrNull(), memoryForeground, memoryDecision, memoryDecisionBusy, memoryDataRevision) {
        viewModel.refreshLockedMemoryReview()
    }
    // 所有会话内联提示（压缩 / 技能沉淀 / 长期记忆）：统一锚定到触发它的消息下方渲染。
    val inlineNotices by viewModel.inlineNotices.collectAsStateWithLifecycle()
    val agentTodos by viewModel.agentTodos.collectAsStateWithLifecycle()
    // Agent 会话目标/规格任务（/goal、/spec 命令设置，输入框上方横幅展示）
    val agentGoal by viewModel.agentGoal.collectAsStateWithLifecycle()
    val agentSpec by viewModel.agentSpec.collectAsStateWithLifecycle()
    // 摘要可能先于会话元数据加载完成；直接以消息自身的压缩边界驱动分隔线。
    val agentCompressionBoundaryIds = messages.mapNotNull { it.agentContextSummaryBoundaryId() }.toSet()
    // 摘要本身仅供请求上下文使用，聊天列表仍展示完整原始历史。
    // 同一消息 id 可能在页面状态合并时短暂出现两份，渲染前统一去重（保证 Compose key 稳定唯一）。
    val visibleMessages = remember(ChatSnapshotKey(messages)) {
        deduplicateMessagesById(messages).filterNot { it.isAgentContextSummary() }
    }
    // 新 Agent 会话欢迎页：普通 Agent 会话（非角色继承、非陪伴聊天）还没有任何消息时展示。
    val agentWelcomeState by viewModel.agentWelcomeState.collectAsStateWithLifecycle()
    val initialDataReady by viewModel.initialDataReady.collectAsStateWithLifecycle()
    val activeSessionId by viewModel.activeSessionId.collectAsStateWithLifecycle()
    // 双栏复用同一 VM 时，init 切换会话前先保持加载态，避免闪出上一个会话的欢迎页/消息。
    val sessionStateReady = activeSessionId == sessionId
    val showAgentWelcome = sessionStateReady &&
        initialDataReady &&
        visibleMessages.isEmpty() &&
        (session?.messageCount ?: 0) == 0 &&
        session?.sessionMode.equals("agent", ignoreCase = true) &&
        !inheritsCharacter &&
        !companionChat &&
        // 临时会话有独立开始页（不生成起步推荐），不走 Agent 欢迎页。
        !temporarySession
    // 临时会话开始页：空会话时展示行为约定，让用户直接在输入框开口。
    val showTemporaryStart = sessionStateReady &&
        initialDataReady &&
        visibleMessages.isEmpty() &&
        (session?.messageCount ?: 0) == 0 &&
        temporarySession
    LaunchedEffect(showAgentWelcome) {
        if (showAgentWelcome) viewModel.ensureAgentWelcomeSuggestions()
    }
    // 消息总数：分页后 messages 只含已加载窗口，取会话计数（由写入路径维护）展示完整总数
    val totalMessageCount = maxOf(visibleMessages.size, session?.messageCount ?: 0)
    // 排队“立即发送”的乐观气泡渲染在宿主（前一条用户消息）item 内、进度卡片之前，
    // 而不是作为独立 item 追加在卡片之后：让插队消息位于旧消息下方、进度卡片上方。
    val (renderMessages, urgentBubblesAfter) = remember(ChatSnapshotKey(visibleMessages)) {
        val rendered = ArrayList<Message>(visibleMessages.size)
        val urgent = LinkedHashMap<Int, MutableList<Message>>()
        for (m in visibleMessages) {
            if (isUrgentBubbleId(m.id) && rendered.isNotEmpty()) {
                urgent.getOrPut(rendered.lastIndex) { mutableListOf() }.add(m)
            } else {
                rendered.add(m)
            }
        }
        rendered to urgent
    }
    // “对话示例已停用”提示：整段会话只显示一次，锚定在停用发生时的那条回复后面；
    // 用户点“不再提示”后永久隐藏。锚点消息被删或缺失时退回列表末尾，同样只出现一次。
    val examplesNoticeAfterIndex = remember(
        renderMessages,
        companionExamples?.noticeAfterId,
        companionExamples?.state,
        companionExamplesNoticeDismissed,
        companionChat
    ) {
        when {
            !companionChat -> null
            companionExamplesNoticeDismissed -> null
            companionExamples?.state != "disabled" -> null
            renderMessages.isEmpty() -> null
            else -> {
                val anchor = companionExamples?.noticeAfterId?.takeIf { it.isNotBlank() }
                val anchorIndex = anchor?.let { id -> renderMessages.indexOfFirst { it.id == id } } ?: -1
                if (anchorIndex >= 0) anchorIndex else renderMessages.lastIndex
            }
        }
    }
    val motionKeys = remember(ChatSnapshotKey(renderMessages)) { messageMotionKeys(renderMessages) }
    // 统一内联提示的锚点：下标 → 提示列表；锚点失效（消息被删/归档或没有锚点）的提示
    // 回退到列表末尾渲染，避免提示整个消失。
    val (inlineNoticesByAnchorIndex, fallbackInlineNotices) = remember(
        ChatSnapshotKey(inlineNotices), ChatSnapshotKey(renderMessages)
    ) {
        val anchored = LinkedHashMap<Int, MutableList<ChatInlineNotice>>()
        val fallback = ArrayList<ChatInlineNotice>()
        inlineNotices.forEach { notice ->
            val anchorIndex = resolveInlineNoticeAnchorIndex(notice, renderMessages)
            if (anchorIndex != null) {
                anchored.getOrPut(anchorIndex) { mutableListOf() }.add(notice)
            } else {
                fallback.add(notice)
            }
        }
        anchored to fallback
    }
    // 进度卡片挂在父用户消息上、本轮“思考中”占位气泡是紧随其后的独立 item，
    // 两者同时出现时观感上像两个并列的加载态。紧随占位气泡之前的消息若挂着**未完成**的
    // 进度卡片，卡片自身已经表达了“正在处理”，这里就不再渲染独立气泡，融合成一个卡片。
    val progressCardsVisible = shouldRenderProgressCards(
        isLocalMode = ServiceContainer.prefs.isLocalMode,
        sessionMode = session?.sessionMode,
        companionMode = companionChat
    )
    val streamingPlaceholderIndex = renderMessages.indexOfLast { it.id == ChatViewModel.STREAMING_ID }
    val progressCardHost = if (streamingPlaceholderIndex > 0) {
        renderMessages[streamingPlaceholderIndex - 1]
    } else {
        null
    }
    val fuseTypingIndicator = shouldFuseTypingIndicatorIntoProgressCard(
        progressCardsVisible = progressCardsVisible,
        progressCardHost = progressCardHost
    )
    // 不把完整 Message 列表作为 remember key：Agent 历史可能携带较大的嵌套进度数据，
    // Compose 对 key 做 equals 时会递归比较整棵工具结果。
    val latestBrowserProgressCardId = remember(ChatSnapshotKey(messages)) { messages.asReversed().firstNotNullOfOrNull { message ->
        message.thinkingCards
            ?.asReversed()
            ?.firstOrNull { card ->
                card.steps.any { step ->
                    step.name.equals("browser_use", ignoreCase = true) ||
                        step.name?.contains("browser", ignoreCase = true) == true
                }
            }
            ?.id
    } }
    val messageImagesByMessage = remember(messageImages) {
        messageImages.groupBy(LocalMessageImageEntity::messageId)
    }

    var input by rememberSaveable(sessionId) {
        mutableStateOf(ServiceContainer.prefs.getChatInputDraft(sessionId))
    }
    // 输入框草稿持久化：退出会话后保留
    LaunchedEffect(input, sessionId) {
        ServiceContainer.prefs.setChatInputDraft(sessionId, input)
    }
    var pendingPlotChoiceId by rememberSaveable(sessionId) { mutableStateOf<String?>(null) }
    // Agent 进度卡片步骤详情弹窗目标（点击 step 时填充）：只记录定位信息，
    // 步骤本体每次重组时从最新消息里取，思考正文流式追加时弹窗内容能实时增长。
    var stepDetailTarget by remember { mutableStateOf<StepDetailTarget?>(null) }
    var chatInputLayout by remember {
        mutableStateOf(ServiceContainer.prefs.chatInputLayoutMode)
    }
    var novelOpen by rememberSaveable(sessionId, memoryDataRevision) { mutableStateOf(false) }
    val novelSession = session?.takeIf { sessionStateReady && it.id == sessionId && it.canReadAsNovel() }
    var menuExpanded by rememberSaveable(sessionId) { mutableStateOf(false) }
    var deletingMessage by remember { mutableStateOf<Message?>(null) }
    var editingMessage by remember(sessionId) { mutableStateOf<Message?>(null) }
    var directedRerollTarget by remember(sessionId) { mutableStateOf<Message?>(null) }
    val focusManager = LocalFocusManager.current
    val messageMenu = remember(sessionId, focusManager) { MessageMenuState(focusManager) }
    var messageDetailsTarget by remember(sessionId) { mutableStateOf<Message?>(null) }
    var previewGeneratedImage by remember(sessionId) {
        mutableStateOf<LocalMessageImageEntity?>(null)
    }
    var showClearConfirm by rememberSaveable(sessionId) { mutableStateOf(false) }
    // 多选批量删除：误点一次会永久丢多条消息，先确认
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    var showEndTemporaryConfirm by rememberSaveable(sessionId) { mutableStateOf(false) }
    var showMyMessages by rememberSaveable(sessionId) { mutableStateOf(false) }
    var showRestoreArchiveDialog by rememberSaveable(sessionId) { mutableStateOf(false) }
    var showArchiveViewer by rememberSaveable(sessionId) { mutableStateOf(false) }
    var showSandboxTerminal by rememberSaveable(sessionId) { mutableStateOf(false) }
    // 内置浏览器：输入网址或直接打开当前会话工作区里的 HTML 文件
    var showBuiltinBrowser by rememberSaveable(sessionId) { mutableStateOf(false) }
    LaunchedEffect(sessionId, companionUtilityRequest) {
        if (companionChat && companionUtilityRequest != null) {
            when (companionUtilityRequest) {
                CompanionChatUtility.TERMINAL -> if (ServiceContainer.prefs.isLocalMode) showSandboxTerminal = true
                CompanionChatUtility.BROWSER -> showBuiltinBrowser = true
                CompanionChatUtility.RESTORE_ARCHIVE -> if (!session?.archiveSessionId.isNullOrBlank()) showRestoreArchiveDialog = true
                CompanionChatUtility.VIEW_ARCHIVE -> if (!session?.archiveSessionId.isNullOrBlank()) showArchiveViewer = true
            }
            onCompanionUtilityHandled()
        }
    }
    // 沙盒文件浏览器：覆盖在终端之上，复用同一会话沙盒 shell 的命令通道
    var showSandboxFiles by rememberSaveable(sessionId) { mutableStateOf(false) }
    // 展开状态必须高于 LazyColumn item：工具步骤更新或卡片离屏回收后仍保留用户选择。
    val progressCardExpansionOverrides = remember(sessionId) {
        mutableStateMapOf<String, Boolean>()
    }
    val listState = externalListState ?: rememberLazyListState()
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val context = LocalContext.current
    // 离开临时会话时立即归档：不再占用常规会话列表，可在「归档」筛选里继续查看。
    val hostActivity = remember(context) {
        var ctx: android.content.Context? = context
        while (ctx is android.content.ContextWrapper && ctx !is android.app.Activity) {
            ctx = ctx.baseContext
        }
        ctx as? android.app.Activity
    }
    DisposableEffect(sessionId) {
        onDispose {
            // 旋转屏幕等配置变更会触发重组，不代表用户离开会话。
            if (hostActivity?.isChangingConfigurations != true) {
                viewModel.archiveTemporarySessionOnLeave(sessionId)
            }
        }
    }
    LaunchedEffect(toast) {
        toast?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            viewModel.clearToast()
        }
    }
    var pendingDownloadImage by remember { mutableStateOf<LocalMessageImageEntity?>(null) }
    val downloadPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val image = pendingDownloadImage
        pendingDownloadImage = null
        if (granted && image != null) {
            scope.launch {
                val fileName = saveGeneratedImageToDownloads(context, image)
                Toast.makeText(
                    context,
                    if (fileName != null) {
                        context.getString(R.string.workspace_downloaded_to, fileName)
                    } else {
                        context.getString(R.string.workspace_download_failed)
                    },
                    Toast.LENGTH_SHORT
                ).show()
            }
        } else if (image != null) {
            Toast.makeText(
                context,
                context.getString(R.string.workspace_download_failed),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun downloadGeneratedImage(image: LocalMessageImageEntity) {
        if (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingDownloadImage = image
            downloadPermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        scope.launch {
            val fileName = saveGeneratedImageToDownloads(context, image)
            Toast.makeText(
                context,
                if (fileName != null) {
                    context.getString(R.string.workspace_downloaded_to, fileName)
                } else {
                    context.getString(R.string.workspace_download_failed)
                },
                Toast.LENGTH_SHORT
            ).show()
        }
    }
    val snackbarHostState = remember { androidx.compose.material3.SnackbarHostState() }
    // 工作集：欢迎页可以把还没开始聊的 Agent 会话放进任意工作集（也可以再改回无工作集）
    val worksetController = rememberWorkspaceSetController()
    var showWorksetPicker by remember { mutableStateOf(false) }
    val currentWorksetId = session?.workspaceSetId?.takeIf { it.isNotBlank() }
    val currentWorksetName = workspaceSetNameOf(worksetController.sets, currentWorksetId)
    if (showWorksetPicker) {
        WorkspaceSetPickerDialog(
            controller = worksetController,
            selectedId = currentWorksetId,
            allowNone = true,
            onPick = { picked ->
                showWorksetPicker = false
                if (picked != currentWorksetId) {
                    scope.launch {
                        when (val result = ServiceContainer.unified.setSessionWorkspaceSet(sessionId, picked)) {
                            is Resource.Success -> {
                                worksetController.load()
                                viewModel.refreshSession(reloadMessages = false)
                                snackbarHostState.showSnackbar(context.getString(R.string.workspace_set_moved))
                            }
                            is Resource.Error -> Toast.makeText(
                                context,
                                result.message ?: context.getString(R.string.common_unknown_error),
                                Toast.LENGTH_SHORT
                            ).show()
                            is Resource.Loading -> Unit
                        }
                    }
                }
            },
            onDismiss = { showWorksetPicker = false }
        )
    }
    // 文件选择模式：null=未选择, "send"=发送文件(上传+插入引用), "upload"=仅上传到工作区
    var filePickMode by rememberSaveable(sessionId) { mutableStateOf<String?>(null) }
    var fileBusy by remember { mutableStateOf(false) }
    // 待发送的图片附件：每项含 name/path/type，发送消息时一并传入聊天管线进行视觉识别
    var pendingImageAttachments by remember { mutableStateOf<List<Map<String, Any>>>(emptyList()) }

    // ===== 收藏夹 & 搜索 =====
    var showFavoritesDialog by rememberSaveable(sessionId) { mutableStateOf(false) }
    var showAddFavoritesDialog by rememberSaveable(sessionId) { mutableStateOf(false) }
    var favTitleInput by rememberSaveable(sessionId) { mutableStateOf("") }
    var showSearchDialog by rememberSaveable(sessionId) { mutableStateOf(false) }
    var favorites by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var favoritesLoading by remember { mutableStateOf(false) }
    var searchQuery by rememberSaveable(sessionId) { mutableStateOf("") }

    // ===== 语音输入（录音 + STT 识别）=====
    var isRecording by remember { mutableStateOf(false) }
    var recordingDuration by remember { mutableStateOf(0) }
    var voiceTranscribing by remember { mutableStateOf(false) }
    var showLiveMode by rememberSaveable(sessionId) { mutableStateOf(false) }
    var liveConfigChecking by remember { mutableStateOf(false) }
    var recorderRef by remember { mutableStateOf<android.media.MediaRecorder?>(null) }
    var audioFileRef by remember { mutableStateOf<java.io.File?>(null) }

    fun startVoiceRecording() {
        try {
            val file = java.io.File(context.cacheDir, "voice_${System.currentTimeMillis()}.m4a")
            val recorder = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                android.media.MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                android.media.MediaRecorder()
            }
            recorder.apply {
                setAudioSource(android.media.MediaRecorder.AudioSource.MIC)
                setOutputFormat(android.media.MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(android.media.MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(44100)
                setAudioEncodingBitRate(128000)
                setOutputFile(file.absolutePath)
                prepare()
                start()
            }
            recorderRef = recorder
            audioFileRef = file
            recordingDuration = 0
            isRecording = true
        } catch (e: Exception) {
            scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.chat_recording_start_failed, e.message ?: context.getString(R.string.common_unknown_error))) }
        }
    }

    fun stopAndTranscribe() {
        val recorder = recorderRef ?: return
        val file = audioFileRef
        try {
            recorder.stop()
            recorder.release()
        } catch (e: Exception) {
            scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.chat_recording_end_error, e.message ?: "")) }
        }
        recorderRef = null
        isRecording = false
        if (file == null || !file.exists()) return
        voiceTranscribing = true
        scope.launch {
            try {
                val bytes = withContext(kotlinx.coroutines.Dispatchers.IO) { file.readBytes() }
                when (val res = ServiceContainer.unified.transcribeAudio(bytes, file.name, "zh")) {
                    is com.nekobot.app.data.repository.Resource.Success -> {
                        val text = res.data?.text
                        if (!text.isNullOrBlank()) {
                            input = if (input.isBlank()) text else "$input $text"
                        } else {
                            snackbarHostState.showSnackbar(context.getString(R.string.chat_voice_no_text))
                        }
                    }
                    is com.nekobot.app.data.repository.Resource.Error ->
                        snackbarHostState.showSnackbar(context.getString(R.string.chat_voice_recognize_failed, res.message ?: ""))
                    is com.nekobot.app.data.repository.Resource.Loading -> {}
                }
            } catch (e: Exception) {
                snackbarHostState.showSnackbar(context.getString(R.string.chat_voice_recognize_failed, e.message ?: context.getString(R.string.common_unknown_error)))
            } finally {
                voiceTranscribing = false
                file.delete()
            }
        }
    }

    fun cancelRecording() {
        val recorder = recorderRef ?: return
        try {
            recorder.stop()
            recorder.release()
        } catch (_: Exception) {}
        recorderRef = null
        audioFileRef?.delete()
        audioFileRef = null
        isRecording = false
        recordingDuration = 0
    }

    val requestMicPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startVoiceRecording()
        } else {
            scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.chat_voice_permission_required)) }
        }
    }

    // 录音计时器
    LaunchedEffect(isRecording) {
        while (isRecording) {
            delay(1000)
            recordingDuration++
        }
    }

    fun startVoiceInput() {
        requestMicPermission.launch(android.Manifest.permission.RECORD_AUDIO)
    }

    val requestLiveMicPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showLiveMode = true
        } else {
            scope.launch {
                snackbarHostState.showSnackbar(context.getString(R.string.chat_voice_permission_required))
            }
        }
    }

    fun startLiveConversation() {
        if (liveConfigChecking) return
        liveConfigChecking = true
        scope.launch {
            try {
                when (
                    val result = ServiceContainer.unified.validateLiveConversationConfig(
                        requiresRealtimeModel =
                            ServiceContainer.prefs.livePipelineMode == LivePipelineMode.REALTIME
                    )
                ) {
                    is Resource.Success -> {
                        val granted = androidx.core.content.ContextCompat.checkSelfPermission(
                            context,
                            android.Manifest.permission.RECORD_AUDIO
                        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                        if (granted) {
                            showLiveMode = true
                        } else {
                            requestLiveMicPermission.launch(android.Manifest.permission.RECORD_AUDIO)
                        }
                    }
                    is Resource.Error -> snackbarHostState.showSnackbar(
                        result.message ?: "请先配置 STT、TTS 和 Live 模型"
                    )
                    is Resource.Loading -> Unit
                }
            } finally {
                liveConfigChecking = false
            }
        }
    }

    // 标记是否为首次加载，用于跳过滚动动画直接定位到最新消息
    var initialLoad by rememberSaveable(sessionId) { mutableStateOf(true) }
    var firstRenderedMessageId by rememberSaveable(sessionId) { mutableStateOf<String?>(null) }
    var renderedMessageCount by rememberSaveable(sessionId) { mutableIntStateOf(0) }

    // 进入页面加载
    LaunchedEffect(sessionId) {
        // 单会话设置的二级页面返回时沿用列表锚点；其他模式保持原有进入即定位末尾的行为。
        if (!companionChat) {
            initialLoad = true
            firstRenderedMessageId = null
            renderedMessageCount = 0
        }
        viewModel.init(sessionId)
    }
    // 新建会话页带过来的第一句话：等首屏数据就绪再发，避免被 init 的清空重置刷掉
    LaunchedEffect(sessionId, initialDataReady) {
        if (!initialDataReady) return@LaunchedEffect
        val pending = ChatPendingPrompt.take(sessionId) ?: return@LaunchedEffect
        // 欢迎页可以带附件进来：附件此时已上传到本会话工作区，直接随第一句话发送
        viewModel.sendMessage(
            pending.text,
            attachments = pending.attachments,
            reasoningEffort = ServiceContainer.prefs.getReasoningEffort(true),
            allowDelay = false
        )
    }
    // 角色卡立绘/头像变更后刷新当前会话，使顶栏头像和消息头像跟随更新
    LaunchedEffect(Unit) {
        ServiceContainer.characterChanged.collect {
            viewModel.refreshSession()
        }
    }
    // 当前会话改名等资料保存后只刷新顶栏标题和会话信息，不整页重载消息
    LaunchedEffect(sessionId) {
        ServiceContainer.sessionChanged.collect { changedId ->
            if (changedId == sessionId) viewModel.refreshSession(reloadMessages = false)
        }
    }
    // 生命周期绑定：聊天界面可见性追踪（用于通知提醒判断）
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, sessionId, interactionVisible) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                    viewModel.setChatVisible(interactionVisible)
                    viewModel.refreshSession()
                    viewModel.activateRealtimeSession()
                    // 事件钩子：app.lifecycle（chat.open）
                    com.nekobot.app.ServiceContainer.applicationScope.launch {
                        runCatching {
                            com.nekobot.app.ServiceContainer.pluginManager
                                .runLifecycleHook("chat.open", sessionId)
                        }
                    }
                }
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> {
                    viewModel.setChatVisible(false)
                    // 事件钩子：app.lifecycle（chat.close）
                    com.nekobot.app.ServiceContainer.applicationScope.launch {
                        runCatching {
                            com.nekobot.app.ServiceContainer.pluginManager
                                .runLifecycleHook("chat.close", sessionId)
                        }
                    }
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        viewModel.setChatVisible(interactionVisible && lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.setChatVisible(false)
        }
    }
    // 是否需要跟到最新：新增的是自己发的消息（发送后必须看到自己那条），或列表当前贴在底部。
    fun shouldFollowLatest(): Boolean {
        val lastIsUser = renderMessages.lastOrNull()?.isUser == true
        return lastIsUser || !listState.canScrollForward
    }
    // 新消息时滚动：首次加载用瞬时滚动（无动画），后续用真实滚动（逐帧推进到底部）。
    // 向上分页会在头部插入更早历史，此时首条消息与列表长度同时变化——
    // 这种"前插"必须保持用户当前位置（LazyColumn 依稳定 key 会自然锚定），不能滚到底部。
    //
    // 阅读位置归用户所有：只有「用户原本就贴在底部」或「这次新增的是自己发出的消息」才跟到最新。
    // 上滑读历史期间有新消息（排队消息、工具卡片、后台回复）不拉回，回复结束也不回底部，
    // 需要回到最新时用户自己滑或点右下角的滚动到底部按钮。
    LaunchedEffect(visibleMessages.size) {
        if (visibleMessages.isNotEmpty()) {
            val currentFirstId = renderMessages.firstOrNull()?.id
            val unchangedCompanionHistory = companionChat && !initialLoad &&
                currentFirstId == firstRenderedMessageId && visibleMessages.size == renderedMessageCount
            val prepended = firstRenderedMessageId != null &&
                currentFirstId != null &&
                currentFirstId != firstRenderedMessageId &&
                visibleMessages.size > renderedMessageCount
            firstRenderedMessageId = currentFirstId
            renderedMessageCount = visibleMessages.size
            if (prepended || unchangedCompanionHistory) return@LaunchedEffect
            if (initialLoad) {
                // 首次加载：直接落到真正的底部（最后一条比屏幕高时也要停在它的末尾，而不是开头）
                listState.jumpToBottom(renderMessages.lastIndex)
                initialLoad = false
            } else if (shouldFollowLatest()) {
                // 真实滚动：逐帧推进到底部，消息在屏幕上滚过去而不是瞬间跳到末尾
                listState.smoothScrollToBottom()
            }
        } else {
            firstRenderedMessageId = null
            renderedMessageCount = 0
        }
    }

    // 向上分页：滚动到顶部附近时加载更早的一页历史。
    // 首次加载完成（initialLoad=false）后才启用，避免进入会话时抢占初始滚动。
    // 需要同时观察 isScrollInProgress：用户停在最顶部（索引 0）后继续上滑时索引不再变化，
    // 只靠索引变化无法再次触发，会把"继续上滑"误判为没有更多历史。
    LaunchedEffect(listState, hasOlderMessages) {
        if (!hasOlderMessages) return@LaunchedEffect
        snapshotFlow {
            !initialLoad &&
                listState.firstVisibleItemIndex <= 2 &&
                listState.isScrollInProgress
        }
            .distinctUntilChanged()
            .collect { shouldLoad -> if (shouldLoad) viewModel.loadOlderMessages() }
    }

    // 文件选择器：选取本地文件
    val pickFile = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri ->
        val mode = filePickMode
        filePickMode = null
        if (uri == null || mode == null) return@rememberLauncherForActivityResult
        fileBusy = true
        scope.launch {
            try {
                // 读取文件名和字节
                val (name, bytes) = withContext(kotlinx.coroutines.Dispatchers.IO) {
                    readUriFile(context, uri) ?: throw IllegalStateException(context.getString(R.string.chat_read_file_failed))
                }
                val mediaType = guessMime(name).toMediaTypeOrNull()
                val body = bytes.toRequestBody(mediaType)
                val part = MultipartBody.Part.createFormData("file", name, body)
                when (val res = ServiceContainer.unified.uploadWorkspaceFile(sessionId, part)) {
                    is com.nekobot.app.data.repository.Resource.Success -> {
                        if (mode == "send") {
                            // 发送文件：判断是否为图片
                            val uploadedAttachment = buildWorkspaceChatAttachment(
                                uploadResult = res.data,
                                sessionId = sessionId,
                                originalName = name,
                                fallbackMime = guessMime(name)
                            )
                            val uploadedName = uploadedAttachment["name"]?.toString() ?: name
                            val mime = uploadedAttachment["type"]?.toString() ?: guessMime(uploadedName)
                            val isImage = mime.startsWith("image/")
                            // 解析工作区绝对路径，供视觉识别读取
                            val workspacePath = if (ServiceContainer.prefs.isLocalMode) {
                                val filesDir = context.filesDir
                                com.nekobot.app.data.local.LocalWorkspaceStorage.resolve(filesDir, sessionId)
                                    ?.let { java.io.File(it, uploadedName).absolutePath }
                            } else {
                                null
                            }
                            if (isImage) {
                                // 图片：加入待发送附件列表，输入框插入引用（可编辑）
                                pendingImageAttachments = pendingImageAttachments + buildWorkspaceChatAttachment(
                                    uploadResult = res.data,
                                    sessionId = sessionId,
                                    originalName = uploadedName,
                                    fallbackMime = mime,
                                    localPath = workspacePath
                                )
                                input = buildString {
                                    if (input.isNotBlank()) { append(input); append("\n") }
                                    append(context.getString(R.string.chat_file_uploaded_ref_inline, uploadedName))
                                }
                                snackbarHostState.showSnackbar(context.getString(R.string.chat_image_attached, uploadedName))
                            } else {
                                // 非图片：仅插入文本引用
                                input = buildString {
                                    if (input.isNotBlank()) { append(input); append("\n") }
                                    append(context.getString(R.string.chat_file_uploaded_ref_inline, uploadedName))
                                }
                                snackbarHostState.showSnackbar(context.getString(R.string.chat_file_uploaded_ref))
                            }
                        } else {
                            snackbarHostState.showSnackbar(context.getString(R.string.chat_uploaded_to_workspace, name))
                        }
                    }
                    is com.nekobot.app.data.repository.Resource.Error -> {
                        snackbarHostState.showSnackbar(context.getString(R.string.chat_upload_failed, res.message ?: ""))
                    }
                    is com.nekobot.app.data.repository.Resource.Loading -> {}
                }
            } catch (e: Exception) {
                snackbarHostState.showSnackbar(context.getString(R.string.chat_operation_failed, e.message ?: context.getString(R.string.common_unknown_error)))
            } finally {
                fileBusy = false
            }
        }
    }

    // 加载收藏夹（服务器模式）
    LaunchedEffect(showFavoritesDialog) {
        if (showFavoritesDialog && !com.nekobot.app.ServiceContainer.prefs.isLocalMode) {
            favoritesLoading = true
            when (val res = ServiceContainer.unified.listMessageFavorites(sessionId)) {
                is com.nekobot.app.data.repository.Resource.Success -> {
                    val obj = res.data?.asJsonObject
                    val arr = obj?.getAsJsonArray("collections") ?: obj?.getAsJsonArray("favorites")
                    favorites = arr?.mapNotNull { it.takeIf { it.isJsonObject }?.asJsonObject } ?: emptyList()
                }
                else -> {}
            }
            favoritesLoading = false
        }
    }

    val chatBackgroundModel = resolveAvatarUrl(
        PrefsManager.selectChatBackgroundPath(
            mode = ServiceContainer.prefs.chatBackgroundMode,
            portraitPath = session?.portraitUrl,
            customPath = ServiceContainer.prefs.customChatBackgroundPath
        )
    )
    val chatBackgroundOpacity = ServiceContainer.prefs.chatBackgroundOpacity

    val novelPrefs = ServiceContainer.prefs.novel
    val swipeReady = novelSession != null && interactionVisible && initialDataReady && !novelOpen &&
        !isRecording && !voiceTranscribing && !showLiveMode && !selectionMode
    var showNovelTip by rememberSaveable(sessionId) { mutableStateOf(false) }
    LaunchedEffect(swipeReady) {
        if (swipeReady && !novelPrefs.tutorialSeen) {
            showNovelTip = true
            novelPrefs.tutorialSeen = true
        }
    }

    Scaffold(
        modifier = messageMenu.dismissOnChatTouch(),
        containerColor = if (companionChat) companionChatPalette().background else MaterialTheme.colorScheme.background,
        topBar = {
            // 顶栏融入聊天背景，底部以发丝分割线区分内容区
            Column {
                if (selectionMode) {
                    TopAppBar(
                        title = {
                            Text(
                                text = stringResource(R.string.chat_selected_count, selectedIds.size),
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        navigationIcon = {
                            IconButton(onClick = { viewModel.exitSelectionMode() }) {
                                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.chat_exit_select), tint = MaterialTheme.colorScheme.onSurface)
                            }
                        },
                        actions = {
                            IconButton(onClick = { showBatchDeleteConfirm = true }) {
                                Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.common_delete), tint = MaterialTheme.colorScheme.onSurface)
                            }
                            IconButton(onClick = {
                                favTitleInput = ""
                                showAddFavoritesDialog = true
                            }) {
                                Icon(Icons.Filled.Star, contentDescription = stringResource(R.string.chat_add_to_favorites), tint = MaterialTheme.colorScheme.onSurface)
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = if (companionChat) companionChatPalette().background else MaterialTheme.colorScheme.background
                        )
                    )
                } else {
                    val conversationLabel = stringResource(R.string.chat_conversation)
                    val typingLabel = stringResource(if (companionChat) R.string.companion_chat_typing else R.string.chat_typing)
                    TopAppBar(
                        title = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ChatAvatar(
                                    portraitUrl = if (companionChat) companionPortrait else session?.portraitUrl,
                                    size = if (companionChat) 42.dp else 34.dp,
                                    ring = !companionChat,
                                    fallbackIcon = if (session?.sessionMode == "group") Icons.Outlined.Group else Icons.Outlined.SmartToy,
                                    fallbackPainter = if (session?.sessionMode.equals("agent", ignoreCase = true)) {
                                        painterResource(R.drawable.ic_agent_neko)
                                    } else {
                                        null
                                    }
                                )
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = if (companionChat) companionName else session?.displayName ?: conversationLabel,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    // 陪伴聊天只在实际回复中显示输入状态，不展示消息统计。
                                    Text(
                                        text = when {
                                            temporarySession -> stringResource(R.string.temporary_session_header)
                                            sending -> typingLabel
                                            companionChat -> stringResource(R.string.sessions_filter_agent_characters)
                                            else -> stringResource(R.string.chat_message_count, totalMessageCount)
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (companionChat) companionChatPalette().secondary
                                        else if (sending) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = onBack) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back), tint = MaterialTheme.colorScheme.onSurface)
                            }
                        },
                        actions = {
                            if (session != null && isLiveConversationSession(session?.sessionMode)) {
                                IconButton(
                                    onClick = { startLiveConversation() },
                                    enabled = !sending && !isRecording && !voiceTranscribing && !liveConfigChecking
                                ) {
                                    Icon(
                                        Icons.Filled.Phone,
                                        contentDescription = stringResource(R.string.live_start),
                                        tint = if (!sending && !isRecording && !voiceTranscribing && !liveConfigChecking) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                        }
                                    )
                                }
                            }
                            Box {
                                IconButton(onClick = {
                                    if (companionChat && onOpenCompanionSettings != null) onOpenCompanionSettings()
                                    else menuExpanded = true
                                }) {
                                    Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.chat_more), tint = MaterialTheme.colorScheme.onSurface)
                                }
                                DropdownMenu(
                                    expanded = menuExpanded,
                                    onDismissRequest = { menuExpanded = false }
                                ) {
                                    if (sceneView != null) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(if (sceneView.scene.enabled)
                                                R.string.scene_disable else R.string.scene_enable)) },
                                            enabled = !sending,
                                            onClick = {
                                                menuExpanded = false
                                                viewModel.editScene(sceneView, sceneView.scene.copy(enabled = !sceneView.scene.enabled))
                                            }
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.chat_session_detail)) },
                                        onClick = {
                                            menuExpanded = false
                                            session?.id?.let { onOpenSessionDetail(it) }
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(
                                            if (session?.sessionMode.equals("agent", ignoreCase = true)) R.string.env_title
                                            else R.string.chat_story_graph
                                        )) },
                                        onClick = {
                                            menuExpanded = false
                                            session?.id?.let {
                                                if (session?.sessionMode.equals("agent", ignoreCase = true)) onOpenEnvironmentVariables(it)
                                                else onOpenStoryGraph(it)
                                            }
                                        }
                                    )
                                    if (
                                        session?.sessionMode.equals("agent", ignoreCase = true) &&
                                        ServiceContainer.prefs.isLocalMode
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.chat_sandbox_terminal)) },
                                            onClick = {
                                                menuExpanded = false
                                                showSandboxTerminal = true
                                            }
                                        )
                                    }
                                    if (session?.sessionMode.equals("agent", ignoreCase = true)) {
                                        // 内置浏览器：输入网址，或打开会话工作区里的 HTML（本地模式）
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.chat_browser)) },
                                            onClick = {
                                                menuExpanded = false
                                                showBuiltinBrowser = true
                                            }
                                        )
                                    }
                                    // 仅当当前会话绑定了归档会话时显示
                                    if (!session?.archiveSessionId.isNullOrBlank()) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.chat_extract_archive)) },
                                            onClick = {
                                                menuExpanded = false
                                                showRestoreArchiveDialog = true
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.chat_view_archive)) },
                                            onClick = {
                                                menuExpanded = false
                                                showArchiveViewer = true
                                            }
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.chat_clear_messages), color = Color(0xFFFF6B6B)) },
                                        onClick = {
                                            menuExpanded = false
                                            showClearConfirm = true
                                        }
                                    )
                                    if (temporarySession) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.temporary_session_end), color = Color(0xFFFF6B6B)) },
                                            onClick = {
                                                menuExpanded = false
                                                showEndTemporaryConfirm = true
                                            }
                                        )
                                    }
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = if (companionChat) companionChatPalette().background else MaterialTheme.colorScheme.background
                        )
                    )
                }
                if (!selectionMode && sceneView?.scene?.enabled == true) {
                    androidx.compose.runtime.key(memoryDataRevision) {
                        ChatSceneBar(sceneView, sending, viewModel::loadSceneHistory, viewModel::editScene)
                    }
                }
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
                )
            }
        },
        bottomBar = {
            // 多选模式下隐藏输入栏
            if (!selectionMode) {
                if (customBottomBar != null) {
                    Column {
                        if (companionChat) CompanionExamplesOffer(viewModel)
                        customBottomBar()
                    }
                } else {
                    Column {
                        if (companionChat) CompanionExamplesOffer(viewModel)
                        if (agentRecovery != null && !sending) {
                            AgentRecoveryBar(
                                state = agentRecovery!!,
                                onResume = viewModel::resumeAgentRun,
                                onDiscard = viewModel::discardAgentRun
                            )
                        }
                        // Agent 会话目标/规格任务横幅（/goal、/spec 命令设置）
                        GoalSpecBanner(goal = agentGoal, spec = agentSpec)
                        // Agent 任务列表（todo_write 工具写入，输入框上方可折叠面板）
                        AgentTodosPanel(todos = agentTodos)
                        // 底部输入栏：左侧 + 按钮展开数据/操作面板，中间输入框，右侧发送
                        ChatInputBar(
                    input = input,
                    onInputChange = { input = it },
                    sending = sending,
                    messageCount = totalMessageCount,
                    plotChoices = plotChoices,
                    plotChoicesLoading = plotChoicesLoading,
                    pendingPlotChoiceId = pendingPlotChoiceId,
                    layoutMode = chatInputLayout,
                    onLayoutModeChange = { mode ->
                        chatInputLayout = mode
                        ServiceContainer.prefs.chatInputLayoutMode = mode
                    },
                    onSelectPlotChoice = { choice ->
                        // 点击仅作为待发送候选，真正发送时才提交最终选项。
                        input = choice.title
                        pendingPlotChoiceId = choice.id
                    },
                    onRegeneratePlotChoices = {
                        pendingPlotChoiceId = null
                        viewModel.regeneratePlotChoices()
                    },
                    onScrollToBottom = {
                        if (visibleMessages.isNotEmpty()) {
                            // 与右下角悬浮按钮同一套真实滚动：逐帧推进，不直接跳到末尾
                            scope.launch { listState.smoothScrollToBottom() }
                        }
                    },
                    onShowMyMessages = { showMyMessages = true },
                    onSend = {
                        val text = input
                        val plotChoiceId = pendingPlotChoiceId
                        val images = pendingImageAttachments
                        input = ""
                        pendingPlotChoiceId = null
                        pendingImageAttachments = emptyList()
                        keyboard?.hide()
                        viewModel.sendMessage(text, plotChoiceId, attachments = images)
                    },
                    onStop = { viewModel.stop() },
                    onClear = { showClearConfirm = true },
                    onCompress = { viewModel.compressContext() },
                    allowCompression = session?.companionMode != true,
                    compressing = agentContextCompressionInProgress,
                    onSendFile = {
                        filePickMode = "send"
                        pickFile.launch("*/*")
                    },
                    onUploadToWorkspace = {
                        filePickMode = "upload"
                        pickFile.launch("*/*")
                    },
                    onOpenWorkspace = { onOpenWorkspace(sessionId) },
                    onVoiceInput = { startVoiceInput() },
                    onShowFavorites = { showFavoritesDialog = true },
                    onShowSearch = { showSearchDialog = true },
                    fileBusy = fileBusy
                )
                    }
                }
            }
        },
        snackbarHost = { androidx.compose.material3.SnackbarHost(snackbarHostState) }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .novelSwipe(swipeReady, stringResource(R.string.novel_mode)) {
                    keyboard?.hide()
                    showNovelTip = false
                    novelOpen = true
                }
        ) {
            if (chatBackgroundModel != null) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(chatBackgroundModel)
                        .crossfade(true)
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alpha = chatBackgroundOpacity,
                    modifier = Modifier.fillMaxSize()
                )
            }
            // 陪伴聊天保持安静的纯色底，不覆盖用户自己设置的聊天背景。
            if (!companionChat) Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.05f),
                                Color.Transparent
                            ),
                            startY = 0f,
                            endY = 520f
                        )
                    )
            )
            val waitingForInitialData = !initialDataReady ||
                (loading && (session?.messageCount ?: 0) > 0)
            if (!sessionStateReady || (visibleMessages.isEmpty() && waitingForInitialData)) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            } else if (visibleMessages.isEmpty()) {
                if (showAgentWelcome) {
                    AgentWelcomePage(
                        state = agentWelcomeState,
                        onSelect = { suggestion ->
                            keyboard?.hide()
                            if (input.isBlank()) {
                                pendingPlotChoiceId = null
                                pendingImageAttachments = emptyList()
                                viewModel.sendMessage(suggestion)
                            } else {
                                // 已有草稿时不直接发送，避免把用户输入吞掉。
                                input = suggestion
                            }
                        },
                        onRefresh = { viewModel.refreshAgentWelcomeSuggestions() },
                        workspaceSetName = currentWorksetName,
                        showWorkspaceSet = ServiceContainer.prefs.isLocalMode,
                        onPickWorkspaceSet = { showWorksetPicker = true }
                    )
                } else if (showTemporaryStart) {
                    TemporarySessionStartPage()
                } else {
                    // 空会话引导：角色会话显示立绘，其他模式显示默认图标
                    Column(
                        modifier = Modifier.fillMaxSize().padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        if (
                            session?.sessionMode != "group" &&
                            (session?.sessionMode != "agent" || inheritsCharacter)
                        ) {
                            ChatAvatar(
                                portraitUrl = if (companionChat) companionPortrait else session?.portraitUrl,
                                size = 88.dp,
                                ring = true
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(88.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (session?.sessionMode.equals("agent", ignoreCase = true)) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_agent_neko),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(40.dp)
                                    )
                                } else {
                                    Icon(
                                        Icons.Outlined.Group,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(40.dp)
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                        Text(
                            stringResource(R.string.chat_start_new_conversation),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            stringResource(
                                R.string.chat_send_prompt,
                                // 优先显示角色名：characterName（本地模式）→ senderName（远程模式后端字段）→ displayName（会话名）→ AI
                                // 自定义标题优先，与顶栏、列表一致
                                companionChatTitle(session).takeIf { it.isNotBlank() }
                                    ?: stringResource(R.string.chat_ai_label)
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(dynamicChatFollowModifier(listState,
                            ServiceContainer.prefs.dynamicThinking || ServiceContainer.prefs.dynamicMessages))
                        .liveRegion(),
                    state = listState,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(if (companionChat) 16.dp else 10.dp)
                ) {
                    // 向上分页入口：还有更早历史时常驻在列表顶部，可直接点击加载；
                    // 加载中显示进度，避免"分页不可见"——滚动到顶部也能自动加载（见上方效果）。
                    if (hasOlderMessages || loadingOlderMessages) {
                        item(key = "load_older_messages", contentType = "load_older_messages") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(enabled = !loadingOlderMessages) {
                                        viewModel.loadOlderMessages()
                                    }
                                    .padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (loadingOlderMessages) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.chat_loading_older_messages),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Filled.KeyboardArrowUp,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = stringResource(R.string.chat_load_older_messages),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                    // Agent 模式不显示背景设定卡片（agent 会话不继承角色卡配置）；
                    // 开启「继承完整角色能力」的 Agent 会话按角色会话显示。
                    if (session?.sessionMode != "agent" || inheritsCharacter) {
                        item(key = "background_setting", contentType = "background_setting") {
                            BackgroundSettingCard(content = session?.scenario)
                        }
                    }
                    itemsIndexed(
                        renderMessages,
                        key = { index, message -> chatMessageItemKey(index, message) }
                    ) { index, msg ->
                        // 注意：LazyColumn 单个 item 内的多个平级节点会像 Box 一样叠放，
                        // 因此日期分隔条与气泡必须包在 Column 里纵向排布
                        Column {
                            if (
                                examplesNoticeAfterIndex != null &&
                                examplesNoticeAfterIndex < renderMessages.lastIndex &&
                                index == examplesNoticeAfterIndex + 1
                            ) {
                                CompanionExamplesDisabledNotice(
                                    companionName,
                                    onDismiss = viewModel::dismissCompanionExamplesNotice
                                )
                            }
                            // 跨天消息之间插入日期分隔条
                            val day = dayKey(msg.timestamp)
                            val prevDay = renderMessages.getOrNull(index - 1)?.let { dayKey(it.timestamp) }
                            val previousMessage = urgentBubblesAfter[index - 1]?.lastOrNull()
                                ?: renderMessages.getOrNull(index - 1)
                            val time = compactTime(msg.timestamp)
                            val startsTimeSection = companionStartsTimeSection(
                                first = index == 0,
                                streaming = msg.id == ChatViewModel.STREAMING_ID,
                                day = day, previousDay = prevDay, time = time,
                                previousTime = renderMessages.getOrNull(index - 1)?.let { compactTime(it.timestamp) }
                            )
                            if (companionChat) {
                                if (startsTimeSection) {
                                    val label = listOfNotNull(day?.takeIf { index == 0 || day != prevDay }?.let(::dayLabel), time).joinToString("  ")
                                    if (label.isNotBlank()) CompanionTimeLabel(label)
                                }
                            } else if (day != null && day != prevDay) {
                                DateSeparatorChip(label = dayLabel(day))
                                Spacer(Modifier.height(2.dp))
                            }
                            if (msg.id == ChatViewModel.STREAMING_ID) {
                                StreamingAssistantBubble(
                                    placeholder = msg,
                                    motionRegistry = messageMotion,
                                    motionKey = motionKeys[index],
                                    contentFlow = viewModel.streamingContentPreview,
                                    reasoningFlow = viewModel.streamingReasoningPreview,
                                    portraitUrl = if (companionChat) companionPortrait else session?.portraitUrl,
                                    showAiAvatar = if (companionChat) companionShowsAvatar(msg, previousMessage, startsTimeSection) else showAiAvatar,
                                    fillAiWidth = fillAiWidth,
                                    fallbackIcon = if (session?.sessionMode == "group") Icons.Outlined.Group else Icons.Outlined.SmartToy,
                                    sessionId = sessionId,
                                    fuseTypingIndicator = fuseTypingIndicator
                                )
                            } else {
                                val groupIdentityBase = if (session?.sessionMode.equals("group", ignoreCase = true)) {
                                    resolveGroupMessageIdentity(msg, groupCharacters)
                                } else {
                                    GroupMessageIdentity()
                                }
                                // 渲染单个消息气泡（宿主消息与排队“立即发送”气泡复用同一逻辑）
                                @Composable
                                fun renderMessageBubble(target: Message) {
                                    val groupIdentity = if (target.isUser) {
                                        groupIdentityBase
                                    } else if (session?.sessionMode.equals("group", ignoreCase = true)) {
                                        resolveGroupMessageIdentity(target, groupCharacters)
                                    } else {
                                        GroupMessageIdentity()
                                    }
                                    MessageBubble(
                                        message = target,
                                        motionRegistry = messageMotion,
                                        motionKey = if (target === msg) motionKeys[index]
                                            else "urgent:${target.timestamp}:${target.id}",
                                        delayReplyStatus = delayReplyBubbleStatus?.takeIf { it.bubbleId == target.id },
                                        onWithdrawDelay = viewModel::withdrawDelayedReplyBatch,
                                        generatedImages = messageImagesByMessage[target.id].orEmpty(),
                                        onGeneratedImageClick = { previewGeneratedImage = it },
                                        onFailedGeneratedImageLongClick = { viewModel.deleteMessageImage(it.id) },
                                        ttsState = target.id?.let { ttsStates[it] },
                                        portraitUrl = if (companionChat) companionPortrait else groupIdentity.portraitUrl ?: session?.portraitUrl,
                                        senderName = groupIdentity.name,
                                        showAiAvatar = if (companionChat) companionShowsAvatar(target, previousMessage, startsTimeSection) else showAiAvatar,
                                        fillAiWidth = fillAiWidth,
                                        inPlaceRoleplay = inPlaceRoleplay?.takeIf { it.messageId == target.id },
                                        menuState = messageMenu,
                                        onRegenerate = {
                                            // 首条 AI 消息（开场白）使用专用开场白重新生成
                                            if (index == 0 && !target.isUser) {
                                                viewModel.regenerateGreeting()
                                            } else {
                                                viewModel.regenerateMessage(target)
                                            }
                                        },
                                        onSwitchVariant = { delta ->
                                            viewModel.switchMessageVariant(target, delta)
                                        },
                                        onRegenerateTts = { viewModel.regenerateMessageTts(target) },
                                        onFork = { target.id?.let { mid -> viewModel.forkFromMessage(mid) { onOpenChat(it) } } },
                                        onCopy = { target.displayContent },
                                        onEdit = if (!sending) {
                                            { editingMessage = target }
                                        } else {
                                            null
                                        },
                                        onDelete = if (
                                            ServiceContainer.prefs.isLocalMode &&
                                            target.isLocalCommandMessage()
                                        ) {
                                            { deletingMessage = target }
                                        } else {
                                            null
                                        },
                                        sessionId = sessionId,
                                        selectionMode = selectionMode,
                                        isSelected = target.id != null && target.id in selectedIds,
                                        onToggleSelection = { target.id?.let { viewModel.toggleSelection(it) } }
                                    )
                                }
                                renderMessageBubble(msg)
                                // 排队“立即发送”的乐观气泡渲染在该用户消息气泡与进度卡片之间，
                                // 使插队消息位于旧消息下方、进度卡片上方。
                                urgentBubblesAfter[index]?.forEach { urgent ->
                                    Spacer(Modifier.height(6.dp))
                                    androidx.compose.runtime.key("urgent_${urgent.id}_$index") {
                                        renderMessageBubble(urgent)
                                    }
                                }
                            }
                            if (msg.id != null && msg.id in agentCompressionBoundaryIds) {
                                Spacer(Modifier.height(4.dp))
                                AgentContextCompressionDivider(inProgress = false)
                            }
                            // 统一内联提示：锚定到触发它的气泡下方；锚点失效时回退到列表末尾。
                            inlineNoticesByAnchorIndex[index]?.forEach { notice ->
                                Spacer(Modifier.height(4.dp))
                                ChatInlineNoticeDivider(notice, onDismissMemoryFailure = viewModel::dismissCompanionMemoryFailure)
                            }
                            if (index == renderMessages.lastIndex) {
                                fallbackInlineNotices.forEach { notice ->
                                    Spacer(Modifier.height(4.dp))
                                    ChatInlineNoticeDivider(notice, onDismissMemoryFailure = viewModel::dismissCompanionMemoryFailure)
                                }
                            }
                            if (
                                msg.isUser &&
                                progressCardsVisible &&
                                !msg.thinkingCards.isNullOrEmpty()
                            ) {
                                Spacer(Modifier.height(6.dp))
                                val thinkingCards = msg.thinkingCards.orEmpty()
                                thinkingCards.forEachIndexed { cardIndex, card ->
                                    androidx.compose.runtime.key(card.id) {
                                        ProgressCard(
                                            card = card,
                                            sessionId = sessionId,
                                            expanded = resolveProgressCardExpanded(
                                                cardId = card.id,
                                                isAgent = card.isAgent,
                                                expansionOverrides = progressCardExpansionOverrides
                                            ),
                                            showBrowserPreview = card.id == latestBrowserProgressCardId,
                                            // 继承完整角色能力的 Agent 会话：卡片头部带角色头像，
                                            // 与角色会话的视觉身份保持一致。
                                            showCharacterBadge = inheritsCharacter,
                                            portraitUrl = if (companionChat) companionPortrait else session?.portraitUrl,
                                            // 多张卡片相邻时在外观上合并成一张圆角矩形卡片
                                            shape = resolveProgressCardShape(cardIndex, thinkingCards.size),
                                            showBottomDivider = thinkingCards.size > 1 &&
                                                cardIndex != thinkingCards.lastIndex,
                                            onExpandedChange = { expanded ->
                                                progressCardExpansionOverrides[card.id] = expanded
                                            },
                                            onStepClick = { target ->
                                                stepDetailTarget = target
                                            },
                                            onResumeSubagent = viewModel::resumeSubagentFromCard,
                                            onPauseSubagent = { taskId ->
                                                subagentControlTarget = "pause" to taskId
                                            },
                                            onKillSubagent = { taskId ->
                                                subagentControlTarget = "kill" to taskId
                                            },
                                            onRetrySubagent = viewModel::retrySubagentFromCard
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (examplesNoticeAfterIndex != null && examplesNoticeAfterIndex >= renderMessages.lastIndex) {
                        item(key = "companion_examples_notice_tail", contentType = "companion_examples_notice_tail") {
                            CompanionExamplesDisabledNotice(
                                companionName,
                                onDismiss = viewModel::dismissCompanionExamplesNotice
                            )
                        }
                    }
                    // AI 处理进度卡片已移除：流式占位消息由 StreamStart 事件创建
                }
            }

            // 错误提示统一走系统 Toast（屏幕下方横条），不再在聊天页底部叠一层错误卡片
            ErrorToast(message = error, onShown = { viewModel.clearError() })

            // 右下角「滚动到底部」悬浮按钮：列表离开底部时才出现，点击后真实滚动（逐帧推进）到底部
            if (sessionStateReady && !waitingForInitialData && visibleMessages.isNotEmpty()) {
                ChatScrollToBottomButton(
                    listState = listState,
                    onClick = { scope.launch { listState.smoothScrollToBottom() } },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 16.dp, bottom = 12.dp)
                )
            }

            // Hook 触发通知：顶部居中叠加成就式弹窗（磨砂玻璃 + 琥珀描边）
            if (hookNotifications.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 12.dp, start = 12.dp, end = 12.dp)
                        .fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    hookNotifications.forEach { notif ->
                        HookNotificationCard(
                            notification = notif,
                            onDismiss = { viewModel.dismissHookNotification(notif) }
                        )
                    }
                }
            }
            if (swipeReady && showNovelTip) {
                NovelTutorial(Modifier.align(Alignment.TopCenter)) { showNovelTip = false }
            }
        }

        // Agent 进度卡片步骤详情弹窗（点击含详情的 step 时弹出）。
        // 每次重组都按定位信息从最新消息里取步骤，思考正文流式追加时弹窗内容实时增长。
        val stepDetailStep = stepDetailTarget?.let { resolveStepDetailTarget(renderMessages, it) }
        if (stepDetailStep != null) {
            StepDetailDialog(
                step = stepDetailStep,
                onDismiss = { stepDetailTarget = null }
            )
        }

        previewGeneratedImage?.let { image ->
            Dialog(
                onDismissRequest = { previewGeneratedImage = null },
                properties = DialogProperties(
                    usePlatformDefaultWidth = false,
                    dismissOnBackPress = true,
                    dismissOnClickOutside = true
                )
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                        .clickable { previewGeneratedImage = null }
                ) {
                    SubcomposeAsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(image.filePath)
                            .crossfade(true)
                            .build(),
                        contentDescription = stringResource(R.string.chat_message_image_preview),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(12.dp)
                    )
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .statusBarsPadding()
                            .padding(8.dp)
                            .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                    ) {
                        ImportedImageDescriptionButton(image.prompt)
                        IconButton(onClick = { downloadGeneratedImage(image) }) {
                            Icon(
                                imageVector = Icons.Filled.Download,
                                contentDescription = stringResource(R.string.chat_message_image_download),
                                tint = Color.White
                            )
                        }
                        IconButton(onClick = { previewGeneratedImage = null }) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.chat_message_image_close_preview),
                                tint = Color.White
                            )
                        }
                    }
                }
            }
        }
    }

    // 长按消息后的悬浮操作菜单（微信式，锚定在被按气泡上方/下方）
    messageMenu.current?.let { menu ->
        val target = menu.target
        val copy = menu.copy
        val selectAll = menu.selectAll
        val targetId = target.id?.takeIf {
            it.isNotBlank() && it != ChatViewModel.STREAMING_ID
        }
        val dismissMenu = messageMenu::close
        BackHandler(enabled = menu.hasSelection, onBack = dismissMenu)
        val actions = buildList {
            add(MessageMenuAction(stringResource(R.string.common_copy), Icons.Filled.ContentCopy,
                enabled = copy != null, testTag = "message-action-copy", showInCompactToolbar = true) {
                copy?.onClick?.invoke(messageMenu)
            })
            if (companionChat && !target.isUser && !target.isLocalCommandMessage()) {
                add(MessageMenuAction(stringResource(R.string.chat_menu_regenerate), Icons.Filled.Refresh,
                    enabled = targetId != null && !sending, testTag = "message-action-regenerate",
                    showInCompactToolbar = true) {
                    dismissMenu()
                    if (renderMessages.firstOrNull()?.id == target.id && !hasOlderMessages) viewModel.regenerateGreeting()
                    else viewModel.regenerateMessage(target)
                })
            }
            add(MessageMenuAction(stringResource(R.string.chat_menu_edit), Icons.Filled.Edit,
                enabled = targetId != null && !sending, testTag = "message-action-edit") {
                dismissMenu()
                editingMessage = target
            })
            add(MessageMenuAction(stringResource(R.string.chat_message_generate_image), Icons.Filled.AutoAwesome,
                enabled = targetId != null && target.displayContent.isNotBlank(),
                testTag = "message-action-generate-image") {
                dismissMenu()
                viewModel.generateImageForMessage(target)
            })
            add(MessageMenuAction(stringResource(R.string.common_delete), Icons.Filled.Delete,
                enabled = targetId != null, destructive = true, testTag = "message-action-delete") {
                dismissMenu()
                deletingMessage = target
            })
        }
        val showTavernBubbleActions = shouldShowTavernBubbleActions(
            sessionMode = session?.sessionMode,
            companionMode = session?.companionMode,
            sessionCharacterId = session?.characterId,
            isUser = target.isUser,
            isLocalCommand = target.isLocalCommandMessage(),
            isThinkingCard = target.isThinkingCard,
            hasStableId = targetId != null
        )
        val moreActions = messageMenuMoreActionTypes(
            hasDetails = true,
            canDirectedReroll = showTavernBubbleActions,
            canContinueWriting = showTavernBubbleActions
        ).map { actionType ->
            when (actionType) {
                MessageMenuMoreAction.DIRECTED_REROLL -> MessageMenuAction(
                    stringResource(R.string.rp_directed_reroll), Icons.Filled.Tune,
                    enabled = targetId != null && !sending, testTag = "message-action-directed-reroll"
                ) {
                    dismissMenu()
                    if (!ServiceContainer.prefs.isLocalMode) viewModel.notifyLocalOnlyFeature()
                    else directedRerollTarget = target
                }
                MessageMenuMoreAction.CONTINUE_WRITING -> MessageMenuAction(
                    stringResource(R.string.rp_continue_writing), Icons.Filled.PlayArrow,
                    enabled = targetId != null && !sending, testTag = "message-action-continue-writing"
                ) {
                    dismissMenu()
                    viewModel.continueWriting(target)
                }
                MessageMenuMoreAction.MULTI_SELECT -> MessageMenuAction(
                    stringResource(R.string.chat_multi_select), Icons.Filled.CheckCircle,
                    enabled = targetId != null, testTag = "message-action-multiselect"
                ) {
                    dismissMenu()
                    targetId?.let(viewModel::enterSelectionMode)
                }
                MessageMenuMoreAction.DETAILS -> MessageMenuAction(stringResource(R.string.chat_menu_details), Icons.Filled.Info,
                    testTag = "message-action-details") {
                    dismissMenu()
                    messageDetailsTarget = target
                }
            }
        }
        val diagnosticAction = if (!target.isUser && targetId != null && ServiceContainer.prefs.isLocalMode)
            listOf(MessageMenuAction(stringResource(R.string.problem_diag_export), Icons.Filled.BugReport,
                testTag = "message-action-diagnostic") { dismissMenu(); problemDiagnosticReply = targetId }) else emptyList()
        val selectionActions = if (selectAll != null) listOf(
            MessageMenuAction(stringResource(R.string.common_select_all), Icons.Filled.SelectAll,
                testTag = "message-action-select-all") { selectAll.onClick(messageMenu) }
        ) else emptyList()
        MessageActionPopup(
            anchor = menu.anchor,
            actions = actions,
            moreActions = selectionActions + moreActions + diagnosticAction,
            textSelection = menu.hasSelection,
            onDismiss = dismissMenu
        )
    }

    directedRerollTarget?.let { target ->
        var rerollInstruction by remember(target.id) { mutableStateOf("") }
        NekoDialog(
            onDismiss = { directedRerollTarget = null },
            title = stringResource(R.string.rp_directed_reroll),
            confirmText = stringResource(R.string.chat_regenerate),
            confirmEnabled = rerollInstruction.isNotBlank() && !sending,
            onConfirm = {
                val instruction = rerollInstruction.trim()
                if (instruction.isNotEmpty()) {
                    directedRerollTarget = null
                    viewModel.directedRerollMessage(target, instruction)
                }
            },
            cancelText = stringResource(R.string.common_cancel),
            onCancel = { directedRerollTarget = null }
        ) {
            OutlinedTextField(
                value = rerollInstruction,
                onValueChange = { rerollInstruction = it },
                placeholder = { Text(stringResource(R.string.rp_directed_reroll_hint)) },
                minLines = 2,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    if (novelOpen && novelSession != null && initialDataReady && interactionVisible) {
        key(sessionId, memoryDataRevision) {
            val me = stringResource(R.string.chat_me)
            val fallback = stringResource(R.string.chat_ai_label)
            val dialogue = remember(ChatSnapshotKey(visibleMessages), novelSession, groupCharacters, me, fallback) {
                novelLines(novelSession, visibleMessages, groupCharacters, me, fallback)
            }
            val waiting by viewModel.delayReplyPending.collectAsStateWithLifecycle()
            val saving by viewModel.savingChatSettings.collectAsStateWithLifecycle()
            val novelKey = remember { novelPrefs.sessionKey(ServiceContainer.prefs, sessionId) }
            var attempted by remember { mutableStateOf(false) }
            LaunchedEffect(saving, sending, waiting, novelSession.plotMode) {
                if (!saving && !sending && !waiting && novelSession.readOnly != true &&
                    novelSession.isArchive != true && !attempted && !novelPrefs.plotInitialized(novelKey)) {
                    attempted = true
                    if (novelSession.plotMode == true) novelPrefs.markPlotInitialized(novelKey)
                    else viewModel.saveChatSettings(sessionId, plotModeUpdate(true)) {
                        novelPrefs.markPlotInitialized(novelKey)
                    }
                }
            }
            VisualNovel(
                session = novelSession, sessionKey = novelKey, saving = saving,
                onSettings = { viewModel.saveChatSettings(sessionId, it) },
                onRegenerate = viewModel::regeneratePlotChoices,
                ttsStates = ttsStates, onSpeak = viewModel::regenerateMessageTts,
                lines = dialogue, title = novelSession.displayName,
                scene = novelSceneTitle(sceneView?.scene),
                background = chatBackgroundModel.takeIf { ServiceContainer.prefs.chatBackgroundMode == PrefsManager.CHAT_BACKGROUND_CUSTOM },
                choices = plotChoices, choicesLoading = plotChoicesLoading,
                canReply = novelSession.readOnly != true && novelSession.isArchive != true,
                busy = sending || waiting || memorySessionGenerating,
                waiting = waiting, hasOlder = hasOlderMessages, loadingOlder = loadingOlderMessages,
                loadOlder = viewModel::loadOlderMessages,
                onSend = viewModel::sendNovelReply,
                onContinue = if (ServiceContainer.prefs.isLocalMode && novelSession.sessionMode == "character" &&
                    novelSession.readOnly != true && novelSession.isArchive != true) viewModel::continueWriting else null,
                onStop = viewModel::stop,
                onPrepareLive = if (isLiveConversationSession(novelSession.sessionMode)) viewModel::prepareNovelLive else null,
                onExit = { novelOpen = false }
            )
        }
    }

    problemDiagnosticReply?.let { replyId ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { problemDiagnosticReply = null },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            com.nekobot.app.ui.screens.settings.ProblemDiagnosticScreen(sessionId, replyId, onBack = { problemDiagnosticReply = null })
        }
    }

    messageDetailsTarget?.let { target ->
        MessageDetailsSheet(
            details = formatMessageDetails(target, java.time.ZoneId.systemDefault(), textResources::getString),
            subtitle = if (target.isUser) textResources.getString(R.string.single_role_your_message) else (target.sender ?: target.name)?.takeIf { it.isNotBlank() }?.let { textResources.getString(R.string.single_role_1_s_s_reply, it) } ?: textResources.getString(R.string.single_role_character_s_reply),
            onDismiss = { messageDetailsTarget = null }
        )
    }

    editingMessage?.let { message ->
        val editingUserMessage = message.isUser
        var editedContent by remember(message.id, message.content) {
            mutableStateOf(message.displayContent)
        }
        var showEditValidationError by remember(message.id) { mutableStateOf(false) }
        fun submitEdit(regenerateAfter: Boolean) {
            if (editedContent.isBlank()) {
                showEditValidationError = true
                return
            }
            if (editingUserMessage) {
                viewModel.editMessage(message, editedContent, regenerateAfter)
            } else {
                viewModel.editAssistantMessage(message, editedContent)
            }
            editingMessage = null
        }
        NekoDialog(
            onDismiss = { editingMessage = null },
            title = stringResource(R.string.chat_edit_message_title),
            confirmText = stringResource(R.string.chat_edit_message_save),
            onConfirm = { submitEdit(false) },
            cancelText = stringResource(R.string.common_cancel),
            onCancel = { editingMessage = null },
            extraActionText = if (editingUserMessage) {
                stringResource(R.string.chat_edit_message_save_and_regenerate)
            } else {
                null
            },
            onExtraAction = if (editingUserMessage) {
                { submitEdit(true) }
            } else {
                null
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = editedContent,
                    onValueChange = {
                        editedContent = it
                        showEditValidationError = false
                    },
                    label = { Text(stringResource(R.string.chat_edit_message_input)) },
                    minLines = 3,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth()
                )
                if (showEditValidationError) {
                    Text(
                        text = stringResource(R.string.chat_edit_message_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Text(
                    text = if (editingUserMessage) {
                        stringResource(R.string.chat_edit_message_notice_user)
                    } else {
                        stringResource(R.string.chat_edit_message_notice_assistant)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    // Agent 非白名单命令授权
    execConfirmation?.let { request ->
        val mainCommandLabel = request.mainCommand.ifBlank {
            stringResource(R.string.chat_exec_confirm_this_command)
        }
        NekoDialog(
            onDismiss = { viewModel.respondToExecConfirmation(ExecAuthorization.Reject) },
            title = stringResource(R.string.chat_exec_confirm_title),
            message = stringResource(R.string.chat_exec_confirm_description),
            confirmText = stringResource(R.string.chat_exec_confirm_allow),
            onConfirm = { viewModel.respondToExecConfirmation(ExecAuthorization.Once) },
            cancelText = stringResource(R.string.chat_exec_confirm_reject),
            onCancel = { viewModel.respondToExecConfirmation(ExecAuthorization.Reject) }
        ) {
            androidx.compose.material3.Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp),
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                ) {
                    SelectionContainer {
                        Text(
                            text = request.command.ifBlank {
                                stringResource(R.string.chat_exec_confirm_unknown_command)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp)
                        )
                    }
                }
            }
            if (request.message.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f))
                        .padding(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Filled.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = request.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            // 解释器/安装类命令、读取界面、截图等操作不提供「始终允许」：一次授权等于无限期放行。
            if (request.memorizable) {
                OutlinedButton(
                    onClick = {
                        viewModel.respondToExecConfirmation(ExecAuthorization.Always)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        stringResource(
                            R.string.chat_exec_confirm_always_allow,
                            mainCommandLabel
                        )
                    )
                }
            } else {
                Text(
                    text = stringResource(
                        R.string.chat_exec_confirm_once_only,
                        mainCommandLabel
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(
                    R.string.chat_exec_confirm_request_id,
                    request.requestId.take(8)
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    subagentControlTarget?.let { (action, taskId) ->
        val pause = action == "pause"
        NekoDialog(
            onDismiss = { subagentControlTarget = null },
            title = stringResource(
                if (pause) R.string.chat_subagent_pause_confirm_title
                else R.string.chat_subagent_kill_confirm_title
            ),
            message = stringResource(
                if (pause) R.string.chat_subagent_pause_confirm_message
                else R.string.chat_subagent_kill_confirm_message
            ),
            confirmText = stringResource(
                if (pause) R.string.chat_subagent_pause_action
                else R.string.chat_subagent_kill_action
            ),
            onConfirm = {
                subagentControlTarget = null
                if (pause) viewModel.pauseSubagentFromCard(taskId)
                else viewModel.killSubagentFromCard(taskId)
            },
            cancelText = stringResource(R.string.common_cancel),
            onCancel = { subagentControlTarget = null }
        )
    }

    // ask_user_question：AI 向用户发起结构化提问，回答作为工具结果回传
    askUserQuestion?.let { questionRequest ->
        if (questionRequest.environmentVariables.isNotEmpty()) {
            EnvironmentVariableRequestDialog(
                request = questionRequest,
                onAnswer = viewModel::respondToAskUserQuestion,
                onSkip = viewModel::skipAskUserQuestion,
            )
        } else {
            AskUserQuestionDialog(
                request = questionRequest,
                onAnswer = { answers -> viewModel.respondToAskUserQuestion(answers) },
                onSkip = { viewModel.skipAskUserQuestion() }
            )
        }
    }

    // 第三方插件安装确认：Agent 安装会话工作区内的插件 ZIP 时必须由用户
    // 在同意弹窗中勾选协议与启用权限后才安装（不可记忆、YOLO 也不能跳过）
    pluginInstallConfirmation?.let { request ->
        var agreementChecked by remember(request.requestId) { mutableStateOf(false) }
        var checkedPermissions by remember(request.requestId) {
            mutableStateOf(request.defaultGrantedPermissions)
        }
        NekoDialog(
            onDismiss = { viewModel.respondToPluginInstallConfirmation(null) },
            title = stringResource(R.string.plugins_install_title),
            message = stringResource(R.string.plugins_install_file, request.sourceLabel),
            confirmText = stringResource(R.string.plugins_install),
            confirmEnabled = agreementChecked,
            onConfirm = { viewModel.respondToPluginInstallConfirmation(checkedPermissions) },
            cancelText = stringResource(R.string.common_cancel),
            onCancel = { viewModel.respondToPluginInstallConfirmation(null) },
            contentScrollable = true,
            dismissOnClickOutside = false
        ) {
            ThirdPartyPluginConsentContent(
                declaredPermissions = request.declaredPermissions,
                checkedPermissions = checkedPermissions,
                onPermissionsChange = { checkedPermissions = it },
                agreementChecked = agreementChecked,
                onAgreementCheckedChange = { agreementChecked = it },
                header = {
                    Text(
                        text = stringResource(R.string.chat_plugin_install_request),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = request.pluginName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(
                            R.string.plugins_version_author,
                            request.version,
                            request.author.ifBlank { "—" }
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (request.description.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = request.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                }
            )
        }
    }

    // 多选批量删除确认
    if (showBatchDeleteConfirm) {
        val selectedCount = selectedIds.size
        NekoDialog(
            onDismiss = { showBatchDeleteConfirm = false },
            title = stringResource(R.string.chat_delete_selected_title),
            message = stringResource(R.string.chat_delete_selected_confirm, selectedCount),
            confirmText = stringResource(R.string.common_delete),
            destructive = true,
            onConfirm = {
                showBatchDeleteConfirm = false
                viewModel.deleteSelectedMessages()
            }
        )
    }

    // 删除消息确认
    deletingMessage?.let { msg ->
        NekoDialog(
            onDismiss = { deletingMessage = null },
            title = stringResource(R.string.chat_delete_message_title),
            message = stringResource(R.string.chat_delete_message_confirm),
            confirmText = stringResource(R.string.common_delete),
            destructive = true,
            onConfirm = {
                viewModel.deleteMessage(sessionId, msg.id.orEmpty()) { deletingMessage = null }
            }
        )
    }

    // 清空消息确认
    if (showClearConfirm) {
        NekoDialog(
            onDismiss = { showClearConfirm = false },
            title = stringResource(R.string.chat_clear_messages_title),
            message = stringResource(R.string.chat_clear_messages_confirm),
            confirmText = stringResource(R.string.common_clear),
            destructive = true,
            onConfirm = {
                viewModel.clearMessages(sessionId) { showClearConfirm = false }
            }
        )
    }

    // 结束临时会话：清除本次对话内容并返回会话列表
    if (showEndTemporaryConfirm) {
        NekoDialog(
            onDismiss = { showEndTemporaryConfirm = false },
            title = stringResource(R.string.temporary_session_end_title),
            message = stringResource(R.string.temporary_session_end_confirm),
            confirmText = stringResource(R.string.temporary_session_end),
            onConfirm = {
                showEndTemporaryConfirm = false
                viewModel.endTemporarySession { onBack() }
            }
        )
    }

    // 提取归档对话框：输入要提取的对话轮数
    if (showRestoreArchiveDialog) {
        var turnsText by rememberSaveable(sessionId) { mutableStateOf("5") }
        NekoDialog(
            onDismiss = { showRestoreArchiveDialog = false },
            title = stringResource(R.string.chat_extract_archive_title),
            message = stringResource(R.string.chat_extract_archive_desc),
            confirmText = stringResource(R.string.chat_extract_button),
            onConfirm = {
                val turns = turnsText.trim().toIntOrNull()?.coerceIn(1, 100) ?: 5
                viewModel.restoreFromArchive(turns)
                showRestoreArchiveDialog = false
            }
        ) {
            OutlinedTextField(
                value = turnsText,
                onValueChange = { s -> turnsText = s.filter { it.isDigit() }.take(3) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                ),
                label = { Text(stringResource(R.string.chat_turns)) }
            )
        }
    }

    // 查看归档对话框：拉取归档会话消息并展示
    if (showArchiveViewer) {
        val archiveSession = remember { androidx.compose.runtime.mutableStateOf<Session?>(null) }
        val archiveMessages = remember { androidx.compose.runtime.mutableStateOf<List<Message>>(emptyList()) }
        androidx.compose.runtime.LaunchedEffect(showArchiveViewer) {
            if (showArchiveViewer) {
                viewModel.viewArchive { s, msgs ->
                    archiveSession.value = s
                    archiveMessages.value = msgs
                }
            }
        }
        NekoDialog(
            onDismiss = {
                showArchiveViewer = false
                archiveSession.value = null
                archiveMessages.value = emptyList()
            },
            title = stringResource(R.string.chat_archive_session, archiveSession.value?.displayName ?: stringResource(R.string.common_loading)),
            message = if (archiveMessages.value.isEmpty()) stringResource(R.string.chat_no_archive_messages) else null,
            confirmText = stringResource(R.string.common_close),
            onConfirm = null
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(archiveMessages.value, key = { it.id ?: it.content.hashCode().toString() }) { msg ->
                    androidx.compose.material3.Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
                        color = if (msg.isUser) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Text(
                                text = if (msg.isUser) stringResource(R.string.chat_me) else stringResource(R.string.chat_ai_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = msg.content.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }

    // 我的消息列表弹窗：点击可跳转到对应气泡
    if (showMyMessages) {
        val myMessages = messages.mapIndexedNotNull { idx, m -> if (m.isUser) idx to m else null }
        NekoDialog(
            onDismiss = { showMyMessages = false },
            title = stringResource(R.string.chat_my_messages_title, myMessages.size),
            message = if (myMessages.isEmpty()) stringResource(R.string.chat_no_user_messages) else null,
            confirmText = stringResource(R.string.common_close),
            onConfirm = null
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 400.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(myMessages, key = { it.first }) { (idx, msg) ->
                    val preview = msg.displayContent.take(60).replace("\n", " ")
                    val ts = compactTime(msg.timestamp)?.let { "  $it" } ?: ""
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable {
                                showMyMessages = false
                                scope.launch { listState.animateScrollToItem(idx) }
                            }
                            .padding(10.dp)
                    ) {
                        Text(
                            text = preview + ts,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }

    // 语音录制中弹窗
    if (showLiveMode) {
        LiveConversationDialog(
            sessionId = sessionId,
            sessionName = session?.displayName ?: stringResource(R.string.chat_conversation),
            portraitUrl = if (companionChat) companionPortrait else session?.portraitUrl,
            messages = messages,
            sending = sending,
            streamingSubtitle = liveStreamingSubtitle,
            ttsStates = ttsStates,
            onSendMessage = { viewModel.sendMessage(it) },
            onPrepareTts = viewModel::prepareMessageTtsForLive,
            onStartRealtimeTurn = viewModel::startRealtimeLiveTurn,
            onStopRealtimeTurn = viewModel::stopRealtimeLiveTurn,
            onStopGeneration = viewModel::stop,
            onValidatePipeline = { pipeline ->
                when (
                    val result = ServiceContainer.unified.validateLiveConversationConfig(
                        requiresRealtimeModel = pipeline == LivePipelineMode.REALTIME
                    )
                ) {
                    is Resource.Success -> null
                    is Resource.Error -> result.message
                        ?: context.getString(R.string.live_realtime_failed)
                    is Resource.Loading -> context.getString(R.string.live_connecting)
                }
            },
            onDismiss = { showLiveMode = false }
        )
    }

    if (isRecording) {
        VoiceRecordingDialog(
            duration = recordingDuration,
            onStop = { stopAndTranscribe() },
            onCancel = { cancelRecording() }
        )
    }
    // 语音识别中弹窗
    if (voiceTranscribing) {
        NekoDialog(
            onDismiss = {},
            title = stringResource(R.string.chat_voice_recognizing),
            message = stringResource(R.string.chat_voice_recognizing_msg),
            confirmText = stringResource(R.string.chat_please_wait),
            onConfirm = null,
            cancelText = null,
            onCancel = null
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        }
    }

    // 收藏夹弹窗
    if (showFavoritesDialog) {
        MessageFavoritesDialog(
            favorites = favorites,
            loading = favoritesLoading,
            importedSnapshots = { ImportedFavoriteSnapshotsEntry(sessionId) },
            onDismiss = { showFavoritesDialog = false }
        )
    }

    // 搜索对话弹窗
    if (showSearchDialog) {
        MessageSearchDialog(
            messages = messages,
            query = searchQuery,
            onQueryChange = { searchQuery = it },
            onDismiss = { showSearchDialog = false },
            onResultClick = { msgId ->
                showSearchDialog = false
                val idx = messages.indexOfFirst { it.id == msgId }
                if (idx >= 0) scope.launch { listState.animateScrollToItem(idx) }
            }
        )
    }

    // 添加到收藏夹弹窗（多选模式）
    if (showAddFavoritesDialog) {
        NekoDialog(
            onDismiss = { showAddFavoritesDialog = false },
            title = stringResource(R.string.chat_add_to_favorites_title),
            message = stringResource(R.string.chat_selected_messages_count, selectedIds.size),
            confirmText = stringResource(R.string.common_confirm),
            onConfirm = {
                val visibleMessageIds = messages.asSequence()
                    .mapNotNull { it.id }
                    .filter { it != ChatViewModel.STREAMING_ID }
                    .toSet()
                val ids = selectedIds.filter { it in visibleMessageIds }
                if (ids.isEmpty()) {
                    showAddFavoritesDialog = false
                    scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.chat_messages_not_synced)) }
                    return@NekoDialog
                }
                scope.launch {
                    val res = try {
                        ServiceContainer.unified.updateMessageFavorites(
                            sessionId,
                            MessageFavoriteRequest(messageIds = ids, title = favTitleInput.ifBlank { null })
                        )
                    } catch (e: Exception) {
                        com.nekobot.app.data.repository.Resource.Error(e.message ?: context.getString(R.string.chat_favorite_failed))
                    }
                    when (res) {
                        is com.nekobot.app.data.repository.Resource.Success -> {
                            val response = res.data?.takeIf { it.isJsonObject }?.asJsonObject
                            if (response?.get("success")?.takeIf { !it.isJsonNull }?.asBoolean == false) {
                                val message = response.get("error")?.asString ?: context.getString(R.string.chat_server_no_favorite)
                                snackbarHostState.showSnackbar(context.getString(R.string.chat_favorite_failed_msg, message))
                                return@launch
                            }
                            viewModel.exitSelectionMode()
                            showAddFavoritesDialog = false
                            snackbarHostState.showSnackbar(context.getString(R.string.chat_added_to_favorites))
                        }
                        is com.nekobot.app.data.repository.Resource.Error -> {
                            snackbarHostState.showSnackbar(context.getString(R.string.chat_favorite_failed_msg, res.message ?: ""))
                        }
                        is com.nekobot.app.data.repository.Resource.Loading -> {}
                    }
                }
            },
            cancelText = stringResource(R.string.common_cancel),
            onCancel = { showAddFavoritesDialog = false }
        ) {
            OutlinedTextField(
                value = favTitleInput,
                onValueChange = { favTitleInput = it },
                label = { Text(stringResource(R.string.chat_favorite_name_optional)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    // ===== 沙箱终端（真 PTY）=====

    val sandboxTerminalState by viewModel.sandboxTerminalState.collectAsState()
    // 终端仿真器按会话持有：关掉终端界面再打开时输出与回滚历史仍在
    val sandboxTerminalEmulator = remember(sessionId) { TerminalEmulator() }
    LaunchedEffect(sandboxTerminalEmulator) {
        viewModel.sandboxTerminalOutput.collect { bytes -> sandboxTerminalEmulator.feed(bytes) }
    }

    if (showSandboxTerminal) {
        // 每次打开都重新附着一次：复用进程内已有的 shell，并同步当前终端尺寸
        LaunchedEffect(sessionId) {
            viewModel.openSandboxTerminal(
                TerminalEmulator.DEFAULT_COLS,
                TerminalEmulator.DEFAULT_ROWS,
            )
        }
        SandboxTerminalOverlay(
            emulator = sandboxTerminalEmulator,
            state = sandboxTerminalState,
            onOpenFiles = { showSandboxFiles = true },
            onRestart = { viewModel.restartSandboxTerminal() },
            onSendBytes = { bytes -> viewModel.sendSandboxTerminalBytes(bytes) },
            onResize = { cols, rows -> viewModel.resizeSandboxTerminal(cols, rows) },
            onDismiss = { showSandboxTerminal = false },
            bottomClearance = embeddedBottomBarClearance,
        )
    }
    if (showSandboxFiles) {
        SandboxFileBrowserOverlay(
            onRunCommand = viewModel::executeSandboxCommand,
            onDismiss = { showSandboxFiles = false },
            bottomClearance = embeddedBottomBarClearance,
        )
    }
    if (showBuiltinBrowser) {
        // 内置浏览器：独立窗口（单行顶栏 + 标签弹层 + 工作区抽屉，并跟随 browser_use）
        BuiltinBrowserDialog(
            sessionId = sessionId,
            viewModel = viewModel(),
            onDismiss = { showBuiltinBrowser = false },
            onOpenBrowserSettings = onOpenBrowserSettings,
        )
    }
}

/** 语音录制中弹窗：显示录音时长 + 停止/取消按钮。 */
@Composable
private fun VoiceRecordingDialog(
    duration: Int,
    onStop: () -> Unit,
    onCancel: () -> Unit
) {
    val minutes = duration / 60
    val seconds = duration % 60
    val timeText = "%02d:%02d".format(minutes, seconds)
    // 脉冲动画
    val transition = rememberInfiniteTransition(label = "voice_pulse")
    val pulseAlpha by transition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(animation = tween(800), repeatMode = RepeatMode.Reverse),
        label = "pulse_alpha"
    )
    NekoDialog(
        onDismiss = onCancel,
        title = stringResource(R.string.chat_recording_title),
        message = null,
        confirmText = stringResource(R.string.chat_stop_and_recognize),
        onConfirm = onStop,
        cancelText = stringResource(R.string.common_cancel),
        onCancel = onCancel
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                Icons.Filled.Mic,
                contentDescription = stringResource(R.string.chat_recording_title),
                tint = Color(0xFFFF6B6B).copy(alpha = pulseAlpha),
                modifier = Modifier.size(56.dp)
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = timeText,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

/** 收藏夹弹窗：列出消息收藏集，每个含 title/created_at/messages。 */
@Composable
private fun MessageFavoritesDialog(
    favorites: List<JsonObject>,
    loading: Boolean,
    importedSnapshots: (@Composable () -> Unit)? = null,
    onDismiss: () -> Unit
) {
    var selectedCollection by remember(favorites) { mutableStateOf<JsonObject?>(null) }
    val selectedTitle = selectedCollection?.get("title")?.takeIf { !it.isJsonNull }?.asString

    NekoDialog(
        onDismiss = onDismiss,
        title = selectedTitle ?: stringResource(R.string.chat_favorites),
        confirmText = stringResource(R.string.common_close),
        onConfirm = onDismiss
    ) {
        if (loading) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        } else if (selectedCollection != null) {
            val collection = selectedCollection!!
            val messages = collection.getAsJsonArray("messages")
                ?.mapNotNull { it.takeIf { it.isJsonObject }?.asJsonObject }
                .orEmpty()
            TextButton(onClick = { selectedCollection = null }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.chat_back_to_favorites))
            }
            if (messages.isEmpty()) {
                Text(stringResource(R.string.chat_favorite_no_messages), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(messages, key = { it.get("message_id")?.asString ?: it.get("id")?.asString ?: it.hashCode().toString() }) { message ->
                        FavoriteMessageCard(message)
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.heightIn(max = 400.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item { importedSnapshots?.invoke() }
                if (favorites.isEmpty()) item {
                    Text(stringResource(R.string.chat_no_favorites), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                }
                itemsIndexed(
                    favorites,
                    key = { index, collection ->
                        collection.get("id")?.takeIf { !it.isJsonNull }?.asString?.takeIf(String::isNotBlank)
                            ?: collection.get("collection_id")?.takeIf { !it.isJsonNull }?.asString?.takeIf(String::isNotBlank)
                            ?: "favorite:$index:${collection.get("title")?.asString.orEmpty()}"
                    }
                ) { _, collection ->
                    val title = collection.get("title")?.asString ?: stringResource(R.string.chat_unnamed_favorite)
                    val createdAt = collection.get("created_at")?.asString?.take(10) ?: ""
                    val messages = collection.getAsJsonArray("messages")
                        ?.mapNotNull { it.takeIf { it.isJsonObject }?.asJsonObject } ?: emptyList()
                    GlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedCollection = collection },
                        cornerRadius = 12
                    ) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                                Text(createdAt, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(stringResource(R.string.chat_favorite_messages_count, messages.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            messages.take(2).forEach { msg ->
                                val role = msg.get("role")?.asString ?: ""
                                val content = msg.get("content")?.asString?.take(60) ?: ""
                                Text("[$role] $content", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FavoriteMessageCard(message: JsonObject) {
    val role = message.get("role")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
    val userLabel = stringResource(R.string.chat_role_user)
    val aiLabel = stringResource(R.string.chat_ai_label)
    val systemLabel = stringResource(R.string.chat_role_system)
    val msgLabel = stringResource(R.string.chat_role_message)
    val roleLabel = when (role.lowercase()) {
        "user", "human" -> userLabel
        "assistant", "ai" -> aiLabel
        "system" -> systemLabel
        else -> message.get("sender")?.takeIf { !it.isJsonNull }?.asString ?: role.ifBlank { msgLabel }
    }
    val content = message.get("content")?.takeIf { !it.isJsonNull }?.let {
        runCatching { it.asString }.getOrElse { it.toString() }
    }.orEmpty()
    val timestamp = message.get("timestamp")?.takeIf { !it.isJsonNull }?.asString
        ?.replace('T', ' ')?.take(19).orEmpty()

    GlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 12) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                roleLabel,
                style = MaterialTheme.typography.labelMedium,
                color = if (role.equals("user", true) || role.equals("human", true)) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.tertiary
                },
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.weight(1f))
            if (timestamp.isNotBlank()) {
                Text(timestamp, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(6.dp))
        SelectionContainer {
            Text(
                content.ifBlank { stringResource(R.string.chat_empty_message) },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

/** 搜索对话弹窗：纯前端过滤当前会话消息，点击结果滚动到对应消息。 */
@Composable
private fun MessageSearchDialog(
    messages: List<Message>,
    query: String,
    onQueryChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onResultClick: (String?) -> Unit
) {
    val results = remember(query, messages) {
        val q = query.trim().lowercase()
        if (q.isBlank()) emptyList()
        else messages.filter { it.role != "system" && it.content?.lowercase()?.contains(q) == true }.take(80)
    }
    NekoDialog(
        onDismiss = onDismiss,
        title = stringResource(R.string.chat_search_conversation),
        confirmText = stringResource(R.string.common_close),
        onConfirm = onDismiss
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            label = { Text(stringResource(R.string.chat_search_placeholder)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(12.dp))
        if (query.isNotBlank() && results.isEmpty()) {
            Text(stringResource(R.string.chat_no_match), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
        } else if (results.isNotEmpty()) {
            LazyColumn(
                modifier = Modifier.heightIn(max = 400.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                itemsIndexed(results, key = { index, message -> chatMessageItemKey(index, message) }) { _, msg ->
                    val role = msg.role ?: "unknown"
                    val content = msg.content ?: ""
                    val idx = content.lowercase().indexOf(query.lowercase())
                    val preview = if (idx >= 0) {
                        val start = maxOf(0, idx - 36)
                        val end = minOf(content.length, idx + query.length + 72)
                        (if (start > 0) "..." else "") + content.slice(start until end).replace("\n", " ").trim() + (if (end < content.length) "..." else "")
                    } else content.take(100)
                    GlassCard(
                        modifier = Modifier.fillMaxWidth().clickable { onResultClick(msg.id) },
                        cornerRadius = 12
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                if (role == "assistant") Icons.Outlined.SmartToy else Icons.Filled.AccountCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(if (role == "assistant") stringResource(R.string.chat_ai_label) else stringResource(R.string.chat_me), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(preview, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 单条消息气泡：用户靠右、AI 靠左。支持 <||> 分隔符拆分为多段气泡。 */
@Composable
private fun StreamingAssistantBubble(
    placeholder: Message,
    motionRegistry: MessageMotionRegistry,
    motionKey: String,
    contentFlow: StateFlow<String>,
    reasoningFlow: StateFlow<String>,
    portraitUrl: String?,
    showAiAvatar: Boolean,
    fillAiWidth: Boolean,
    fallbackIcon: ImageVector,
    sessionId: String,
    // 本轮已有未完成的进度卡片时，加载态由卡片承担，这里不再重复渲染“思考中”气泡
    fuseTypingIndicator: Boolean = false
) {
    val content by contentFlow.collectAsStateWithLifecycle()
    val reasoning by reasoningFlow.collectAsStateWithLifecycle()
    val companionChat = LocalCompanionChatName.current != null
    val visibleReasoning = reasoning.takeIf { !companionChat || LocalCompanionShowReasoning.current }.orEmpty()
    if (companionChat) {
        // 本轮一旦开始回忆，“回忆一下”持续显示，直到第一段正文出现时淡出。
        val recalling by com.nekobot.app.data.local.ai.CompanionRecallActivity.active.collectAsStateWithLifecycle()
        val recallActive = (recalling[sessionId] ?: 0) > 0
        var recallLatched by remember(sessionId, motionKey) { mutableStateOf(false) }
        if (recallActive && !recallLatched) recallLatched = true
        val showRecallPill = com.nekobot.app.data.local.ai.CompanionRecallActivity
            .pillVisible(recallLatched, recallActive, content.isBlank())
        val liveMessage = remember(placeholder, content, reasoning) {
            placeholder.copy(content = content, reasoningContent = reasoning.takeIf(String::isNotBlank))
        }
        Column {
            AnimatedVisibility(
                visible = showRecallPill,
                enter = EnterTransition.None,
                exit = fadeOut(tween(300))
            ) { CompanionRecallingPill() }
            // Companion waiting feedback lives only in the header, even when hidden reasoning is streaming.
            if (content.isNotBlank() || visibleReasoning.isNotBlank()) {
                MessageBubble(
                    message = liveMessage,
                    motionRegistry = motionRegistry,
                    motionKey = motionKey,
                    portraitUrl = portraitUrl,
                    showAiAvatar = showAiAvatar,
                    fillAiWidth = fillAiWidth,
                    sessionId = sessionId
                )
            }
        }
        return
    }
    if (content.isBlank() && visibleReasoning.isBlank()) {
        if (fuseTypingIndicator) return
        ThinkingIndicator(
            portraitUrl = portraitUrl,
            showAiAvatar = showAiAvatar,
            fillAiWidth = fillAiWidth,
            fallbackIcon = fallbackIcon
        )
        return
    }
    val liveMessage = remember(placeholder, content, reasoning) {
        placeholder.copy(
            content = content,
            reasoningContent = reasoning.takeIf(String::isNotBlank)
        )
    }
    MessageBubble(
        message = liveMessage,
        motionRegistry = motionRegistry,
        motionKey = motionKey,
        portraitUrl = portraitUrl,
        showAiAvatar = showAiAvatar,
        fillAiWidth = fillAiWidth,
        sessionId = sessionId
    )
}

@Composable
private fun SafePlainMessageText(
    text: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    val pageSize = 16_000
    var visibleChars by remember(text) {
        mutableStateOf(text.length.coerceAtMost(pageSize))
    }
    val visibleText = remember(text, visibleChars) {
        text.take(visibleChars)
    }
    Column(modifier = modifier) {
        Text(
            text = visibleText,
            color = color,
            style = MaterialTheme.typography.bodyMedium
        )
        if (visibleChars < text.length) {
            TextButton(
                onClick = { visibleChars = (visibleChars + pageSize).coerceAtMost(text.length) },
                modifier = Modifier.align(Alignment.End)
            ) {
                DisableSelection { Text(stringResource(R.string.chat_continue_remaining, text.length - visibleChars)) }
            }
        }
    }
}

/** 元信息行内各段（时间 / token 数 / tok/s）之间的横向间距 */
private val META_ITEM_GAP = 10.dp

/** 生成速度着色：快=绿（[accentSuccess]）、慢=红（主题 error），中等与其它元信息同一颜色。 */
@Composable
private fun tokenSpeedColor(level: TokenSpeedLevel?): Color = when (level) {
    TokenSpeedLevel.FAST -> accentSuccess()
    TokenSpeedLevel.SLOW -> MaterialTheme.colorScheme.error
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    message: Message,
    motionRegistry: MessageMotionRegistry? = null,
    motionKey: String? = null,
    delayReplyStatus: DelayReplyBubbleStatus? = null,
    onWithdrawDelay: (() -> Unit)? = null,
    generatedImages: List<LocalMessageImageEntity> = emptyList(),
    onGeneratedImageClick: (LocalMessageImageEntity) -> Unit = {},
    onFailedGeneratedImageLongClick: (LocalMessageImageEntity) -> Unit = {},
    ttsState: MessageTtsUiState? = null,
    portraitUrl: String? = null,
    senderName: String? = null,
    showAiAvatar: Boolean = true,
    fillAiWidth: Boolean = false,
    inPlaceRoleplay: RoleplayInPlaceProgress? = null,
    menuState: MessageMenuState? = null,
    onRegenerate: () -> Unit = {},
    onRegenerateTts: () -> Unit = {},
    onFork: () -> Unit = {},
    onCopy: () -> String = { "" },
    onEdit: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    /** swipes：切换这条回复的候选版本；-1 上一版，+1 下一版。 */
    onSwitchVariant: ((Int) -> Unit)? = null,
    sessionId: String = "",
    selectionMode: Boolean = false,
    isSelected: Boolean = false,
    onToggleSelection: () -> Unit = {}
) {
    val isUser = message.isUser
    val isLocalCommand = message.isLocalCommandMessage()
    // 命令胶囊：/goal、/spec 用户命令在气泡内显示为彩色胶囊 + 本地化标签，
    // 气泡底色同步切换为命令专属渐变（仅单段文本消息应用，避免与多段气泡样式冲突）
    val commandCapsule = remember(message.id, message.content, isUser) {
        if (isUser) matchCommandCapsule(message.content.orEmpty()) else null
    }
    val commandCapsuleBrush = commandCapsule?.let {
        Brush.linearGradient(listOf(it.kind.startColor, it.kind.endColor))
    }
    val companionChat = LocalCompanionChatName.current != null
    val companionPalette = companionChatPalette(ServiceContainer.prefs.messageColorOverride, ServiceContainer.prefs.assistantMessageColorOverride)
    val companionAssistantStyle = companionAssistantBubbleStyle(companionPalette)
    val bubbleAppearance = chatBubbleAppearance(ServiceContainer.prefs.messageColorOverride, ServiceContainer.prefs.assistantMessageColorOverride)
    val userBubble = bubbleAppearance.userColor
    val userBrush = bubbleAppearance.userBrush
    val aiBorder = if (companionChat) Color.Transparent else bubbleAppearance.assistantBorder
    val textColor = if (companionChat) {
        if (isUser) companionPalette.outgoingInk else companionAssistantStyle.content
    } else bubbleAppearance.textColor(isUser)
    // Markdown 和独立链接均按当前消息的气泡背景确定配色。
    val linkColor = if (companionChat) companionBubbleLinkColor(companionPalette, isUser)
        else if (isUser) linkColorOnBubble(userBubble) else bubbleAppearance.assistantLink
    val arrangement = if (isUser) Arrangement.End else Arrangement.Start
    val clipboard = LocalClipboardManager.current

    // 按 <||> 拆分内容为多段（保留非空段）
    val isStreamingPlaceholder = message.id == ChatViewModel.STREAMING_ID
    // 流式预览有长度上限，可安全使用 MarkdownText 并在每次刷新时重解析。
    val useSafePlainText = shouldUseSafePlainText(
        isUser = isUser,
        contentLength = message.displayContent.length,
        isStreaming = isStreamingPlaceholder
    )
    val emptyMessageParen = stringResource(R.string.chat_empty_message_paren)
    val segments = remember(message.content) {
        message.displayContent
            .split("<||>")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .let { if (it.isEmpty() && !isStreamingPlaceholder) listOf(emptyMessageParen) else it }
    }
    // 解析每段的多媒体内容段（表情包：命中已导入名称时渲染原图）
    val stickerLookup = LocalStickerLookup.current
    val parsedSegments = remember(segments, useSafePlainText, stickerLookup) {
        if (useSafePlainText) {
            segments.map { listOf(ContentSegment(type = SegmentType.TEXT, text = it)) }
        } else {
            segments.map { parseContentSegments(it, stickerLookup::get) }
        }
    }
    val standaloneSticker = remember(message.displayContent, useSafePlainText, stickerLookup) {
        !useSafePlainText && isStandaloneStickerMessage(message.displayContent, stickerLookup::get)
    }
    // 内心独白按作者原版留在正文原位置渲染：不再摘到气泡下方，也不再把独白分条并回上一条。
    val displayGroups = remember(segments) { segments.indices.map { ChatBubbleDisplayGroup(listOf(it)) } }
    val hasUserImage = isUser && parsedSegments.any { content ->
        content.any { it.isImageContent() }
    }
    // 是否包含非文本段（图片/视频/音频/链接/HTML/文件卡片），决定气泡最大宽度
    val hasMultimedia = parsedSegments.any { segs -> segs.any { it.type != SegmentType.TEXT } }
    val hasAudioUrl = !message.audioUrl.isNullOrBlank()
    // 代码块/表格按多媒体那一档宽度排版，否则代码行会被 280dp 正文宽度裁掉大半
    val hasWideMarkdown = remember(segments, useSafePlainText) {
        !useSafePlainText && segments.any { markdownUsesWideBlocks(it) }
    }
    val maxBubbleWidth = if (companionChat) {
        companionBubbleMaxWidthDp(androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp, isUser).dp
    } else if (hasMultimedia || hasAudioUrl || ttsState != null || hasWideMarkdown) 360.dp else 280.dp
    val fillAiContentWidth = shouldFillAvailableMessageBodyWidth(
        fillAiWidth = fillAiWidth,
        isUser = isUser,
        standaloneSticker = standaloneSticker
    )
    val textContentModifier = if (fillAiContentWidth) Modifier.fillMaxWidth()
        else Modifier.widthIn(max = maxBubbleWidth)
    val multimediaContentModifier = if (fillAiContentWidth) Modifier.fillMaxWidth()
        else Modifier.widthIn(max = 360.dp)
    val audioContentModifier = if (fillAiContentWidth) Modifier.fillMaxWidth()
        else Modifier.widthIn(max = 280.dp)

    // swipes：有多份候选时，左右滑动气泡即可快速切换（左滑下一版、右滑上一版）。
    // 拖动与手指 1:1 连续跟手，松手后旧气泡完整滑出、新气泡从对侧完整滑入。
    // 只消费水平方向的手势，纵向滚动仍交给消息列表。
    val canSwipeVariants = !isUser && message.hasVariants && onSwitchVariant != null &&
        !isStreamingPlaceholder
    var variantDragOffset by remember(message.id) { mutableFloatStateOf(0f) }
    var variantBubbleWidth by remember(message.id) { mutableFloatStateOf(0f) }
    var variantSwitching by remember(message.id) { mutableStateOf(false) }
    // 提交动画要读最新的下标/总数，闭包捕获的 message 在重抽后可能是旧值
    val latestVariantIndex by rememberUpdatedState(message.variantIndex ?: 0)
    val latestVariantCount by rememberUpdatedState(message.variantCount ?: 0)
    val canGoNextVariant = latestVariantIndex < latestVariantCount - 1
    val canGoPrevVariant = latestVariantIndex > 0

    val variantDragState = rememberDraggableState { delta ->
        val width = variantBubbleWidth
        if (width <= 0f) return@rememberDraggableState
        val next = variantDragOffset + delta
        variantDragOffset = when {
            next < 0f -> if (canGoNextVariant) next.coerceAtLeast(-width) else 0f
            next > 0f -> if (canGoPrevVariant) next.coerceAtMost(width) else 0f
            else -> 0f
        }
    }

    val variantSwipeModifier = if (canSwipeVariants) {
        Modifier
            // offset 只影响绘制位置，不参与布局，滑动时相邻气泡不会跳动
            .offset { IntOffset(variantDragOffset.roundToInt(), 0) }
            .draggable(
                state = variantDragState,
                orientation = Orientation.Horizontal,
                enabled = !variantSwitching,
                onDragStopped = { velocity ->
                    val width = variantBubbleWidth
                    if (width <= 0f) {
                        variantDragOffset = 0f
                        return@draggable
                    }
                    // 拖过 30% 宽度，或者甩动速度够快，都算一次切换
                    val threshold = width * 0.3f
                    val flickVelocity = 900f
                    val delta = when {
                        (variantDragOffset <= -threshold || velocity <= -flickVelocity) &&
                            canGoNextVariant -> 1
                        (variantDragOffset >= threshold || velocity >= flickVelocity) &&
                            canGoPrevVariant -> -1
                        else -> 0
                    }
                    if (delta == 0) {
                        animate(variantDragOffset, 0f, animationSpec = tween(180)) { value, _ ->
                            variantDragOffset = value
                        }
                        return@draggable
                    }
                    variantSwitching = true
                    val startIndex = latestVariantIndex
                    // 1) 旧气泡完整滑出可视区
                    animate(
                        variantDragOffset,
                        if (delta > 0) -width else width,
                        animationSpec = tween(140)
                    ) { value, _ -> variantDragOffset = value }
                    // 2) 请求切换（落库 + 状态更新是异步的，等下标真的变了再滑入，
                    //    否则会把旧正文从另一侧滑回来再跳成新正文）
                    onSwitchVariant?.invoke(delta)
                    withTimeoutOrNull(800L) {
                        snapshotFlow { latestVariantIndex }.first { it != startIndex }
                    }
                    // 3) 新气泡从对侧完整滑入
                    variantDragOffset = if (delta > 0) width else -width
                    animate(variantDragOffset, 0f, animationSpec = tween(200)) { value, _ ->
                        variantDragOffset = value
                    }
                    variantDragOffset = 0f
                    variantSwitching = false
                }
            )
    } else {
        Modifier
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = arrangement,
        verticalAlignment = Alignment.Top
    ) {
        // 多选模式：AI 气泡左侧显示勾选框
        if (selectionMode && !isUser) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onToggleSelection() },
                modifier = Modifier.size(40.dp)
            )
            Spacer(Modifier.width(4.dp))
        }
        // AI 头像（使用角色立绘，带回主题色光环，失败回退到图标）
        if (!isUser && showAiAvatar) {
            ChatAvatar(portraitUrl = portraitUrl, size = if (companionChat) 36.dp else 34.dp, ring = !companionChat)
            Spacer(Modifier.width(8.dp))
        } else if (!isUser && companionChat) {
            Spacer(Modifier.width(44.dp))
        }

        Column(
            modifier = when {
                standaloneSticker -> Modifier.widthIn(max = maxBubbleWidth)
                companionChat -> Modifier.weight(1f, fill = false).widthIn(max = maxBubbleWidth)
                !isUser && fillAiWidth -> Modifier.weight(1f)
                hasUserImage -> Modifier.widthIn(min = 300.dp, max = maxBubbleWidth)
                isUser -> Modifier.widthIn(max = maxBubbleWidth).width(IntrinsicSize.Max)
                else -> Modifier.widthIn(max = maxBubbleWidth)
            },
            // 用户气泡始终右对齐：即使下方工具栏（时间/操作按钮）比气泡更宽，
            // 气泡本身也紧贴右边缘，工具栏向左延伸
            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
        ) {
            if (!companionChat && !isUser && !senderName.isNullOrBlank()) {
                Text(
                    text = senderName,
                    modifier = Modifier.padding(start = 4.dp, bottom = 5.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            val showDynamicThinking = !companionChat && ServiceContainer.prefs.dynamicThinking && !isUser && !message.reasoningContent.isNullOrBlank()
            if (showDynamicThinking) {
                DynamicThinkingSection(
                    identity = "${message.id}:${message.timestamp}",
                    text = message.reasoningContent.orEmpty(),
                    thinking = isStreamingPlaceholder && message.content.isNullOrBlank(),
                    label = null
                )
            } else if (companionChat && !isUser) {
                CompanionReasoningSection(
                    messageId = message.id,
                    reasoning = message.reasoningContent,
                    enabled = LocalCompanionShowReasoning.current
                )
            } else if (!isUser && !fillAiWidth && !message.reasoningContent.isNullOrBlank()) {
                var reasoningExpanded by remember(message.id) {
                    mutableStateOf(isStreamingPlaceholder)
                }
                androidx.compose.material3.Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                    .padding(bottom = 6.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.58f),
                    border = null
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { reasoningExpanded = !reasoningExpanded }
                                .padding(horizontal = 11.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Psychology,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = if (isStreamingPlaceholder) stringResource(R.string.chat_thinking)
                                else stringResource(R.string.chat_reasoning_process),
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.Medium
                            )
                            Icon(
                                imageVector = if (reasoningExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = if (reasoningExpanded) stringResource(R.string.common_collapse)
                                else stringResource(R.string.common_expand),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        AnimatedVisibility(
                            visible = reasoningExpanded,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            SelectionContainer {
                                Text(
                                    text = message.reasoningContent.orEmpty(),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 11.dp, end = 11.dp, bottom = 10.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.88f)
                                )
                            }
                        }
                    }
                }
            }
            // 视觉识别失败警告：当消息内容包含 VISION_FAILURE_MARKER 时显示非阻塞提示
            if (message.displayContent.contains(VISION_FAILURE_MARKER)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.error.copy(alpha = 0.12f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Filled.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(R.string.chat_vision_failure),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Spacer(Modifier.height(6.dp))
            }
            // 多段气泡：每段一个气泡，段间小间距
            val commandStyle = commandCapsule?.takeIf { segments.size == 1 }
            // swipes 需要让整块气泡整体位移，抽成 lambda 才能复用同一套分段渲染
            val renderSegments: @Composable () -> Unit = {
                displayGroups.forEachIndexed { displayIndex, group ->
                    val idx = group.sourceIndex
                    val segment = segments[idx]
                    val isLast = displayIndex == displayGroups.lastIndex
                    // 解析多媒体内容段
                    val contentSegments = parsedSegments[idx]
                    val segHasMultimedia = contentSegments.any { it.type != SegmentType.TEXT }
                    val segHasUserImage = isUser && !standaloneSticker && contentSegments.any { it.isImageContent() }
                    // 助手表情包：从文字气泡里拆出来，单独一个无底色气泡（文字留在气泡里，表情不套绿底）。
                    val assistantStickerSegments = contentSegments.filter { it.type == SegmentType.STICKER }
                    val assistantStickerSplit = !isUser && !useSafePlainText && assistantStickerSegments.isNotEmpty()
                    val assistantNonStickerSegments = contentSegments.filter { it.type != SegmentType.STICKER }
                    // 气泡形状：主圆角 20dp，连续多段时中间段一侧收小形成连贯“气泡链”
                    val segShape = if (companionChat) RoundedCornerShape(16.dp) else chatBubbleShape(isUser, isLast)
                    val segmentKey = messageMenuAnchorKey(
                        message.id,
                        "${message.timestamp}:${message.isUser}:${message.content.hashCode()}",
                        idx
                    )
                    MessageBubbleSegment(
                        message = message,
                        segmentKey = segmentKey,
                        menuState = menuState,
                        selectionMode = selectionMode,
                        onToggleSelection = onToggleSelection,
                        padding = if (standaloneSticker || segHasUserImage || assistantStickerSplit) Modifier
                            else Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        modifier = Modifier
                            .then(messageEntranceModifier(motionRegistry, motionKey, idx, message.timestamp,
                                ServiceContainer.prefs.dynamicMessages, isUser))
                            .then(if (!standaloneSticker && !isUser && fillAiWidth) Modifier.fillMaxWidth() else Modifier)
                            // 用户气泡带轻微投影，浮于背景之上
                            .then(if (!standaloneSticker && !companionChat && isUser && !segHasUserImage) Modifier.shadow(2.dp, segShape, clip = false) else Modifier)
                            .then(variantSwipeModifier)
                            .then(
                                when {
                                    standaloneSticker -> Modifier
                                    assistantStickerSplit -> Modifier
                                    companionChat && !isUser -> Modifier.background(
                                        color = companionAssistantStyle.background,
                                        shape = segShape
                                    )
                                    companionChat && !segHasUserImage -> Modifier.background(companionPalette.outgoing, segShape)
                                    !companionChat && isUser && commandStyle != null && !segHasUserImage ->
                                        Modifier.background(brush = commandCapsuleBrush!!, shape = segShape)
                                    isUser && !segHasUserImage ->
                                        Modifier.background(brush = userBrush, shape = segShape)
                                    !isUser ->
                                        Modifier.background(color = bubbleAppearance.assistantColor, shape = segShape)
                                    else -> Modifier
                                }
                            )
                            .then(
                                when {
                                    isSelected -> Modifier.border(2.dp, MaterialTheme.colorScheme.primary, segShape)
                                    !standaloneSticker && !isUser && !assistantStickerSplit -> Modifier.border(1.dp, aiBorder, segShape)
                                    else -> Modifier
                                }
                            )
                    ) {
                        if (segHasUserImage) {
                            // 图片保持独立展示；同一条消息里的文字仍使用用户气泡，避免图文同发时文字裸露。
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                groupUserMessageContent(contentSegments).forEach { group ->
                                    if (group.firstOrNull()?.isImageContent() == true) {
                                        // 只含表情的组按内容宽度右对齐（贴在右侧）；含真实图片的组仍占满整宽。
                                        val groupHasPhoto = group.any { segment ->
                                            segment.type != SegmentType.STICKER && segment.isImageContent()
                                        }
                                        RenderContentSegments(
                                            segments = group,
                                            textColor = MaterialTheme.colorScheme.onSurface,
                                            modifier = if (groupHasPhoto) {
                                                Modifier.fillMaxWidth()
                                            } else {
                                                Modifier.widthIn(max = 200.dp)
                                            },
                                            sessionId = sessionId,
                                            chatMode = true,
                                            processParens = !isUser,
                                            isStreaming = isStreamingPlaceholder,
                                            linkColor = accentLink()
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .widthIn(max = maxBubbleWidth)
                                                .then(if (companionChat) Modifier.background(companionPalette.outgoing, segShape)
                                                    else Modifier.shadow(2.dp, segShape, clip = false).background(brush = userBrush, shape = segShape))
                                                .padding(horizontal = 14.dp, vertical = 9.dp)
                                        ) {
                                            RenderContentSegments(
                                                segments = group,
                                                textColor = textColor,
                                                modifier = Modifier.widthIn(max = maxBubbleWidth),
                                                sessionId = sessionId,
                                                chatMode = true,
                                                processParens = !isUser,
                                                isStreaming = isStreamingPlaceholder,
                                                linkColor = linkColor
                                            )
                                        }
                                    }
                                }
                            }
                        } else if (segHasMultimedia) {
                            if (assistantStickerSplit) {
                                // 文字留在气泡里，表情包单独一个无底色气泡。
                                Column(
                                    modifier = Modifier.widthIn(max = maxBubbleWidth),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (assistantNonStickerSegments.isNotEmpty()) {
                                        // 文字部分仍是助手气泡：表情包拆出去后底色/描边必须保持
                                        // 助手样式，否则 AI 回复会变成用户气泡的配色。
                                        Box(
                                            Modifier
                                                .then(
                                                    if (companionChat) Modifier.background(companionAssistantStyle.background, segShape)
                                                    else Modifier.background(color = bubbleAppearance.assistantColor, shape = segShape)
                                                )
                                                .then(if (companionChat) Modifier else Modifier.border(1.dp, aiBorder, segShape))
                                                .padding(horizontal = 14.dp, vertical = 9.dp)
                                        ) {
                                            AssistantSegmentContent(
                                                sourceIndex = idx,
                                                segments = assistantNonStickerSegments,
                                                textColor = textColor,
                                                maxBubbleWidth = maxBubbleWidth,
                                                sessionId = sessionId,
                                                isStreaming = isStreamingPlaceholder,
                                                linkColor = linkColor
                                            )
                                        }
                                    }
                                    RenderContentSegments(
                                        segments = assistantStickerSegments,
                                        textColor = textColor,
                                        modifier = Modifier.widthIn(max = 200.dp),
                                        sessionId = sessionId,
                                        chatMode = true,
                                        processParens = !isUser,
                                        isStreaming = isStreamingPlaceholder,
                                        linkColor = linkColor
                                    )
                                }
                            } else {
                                // 多媒体内容：用渲染器渲染，宽度可超出普通文本宽度
                                RenderContentSegments(
                                    segments = contentSegments,
                                    textColor = textColor,
                                    modifier = multimediaContentModifier,
                                    sessionId = sessionId,
                                    chatMode = true,
                                    processParens = !isUser,
                                    isStreaming = isStreamingPlaceholder,
                                    linkColor = linkColor
                                )
                            }
                        } else if (commandStyle != null && isUser) {
                            // 命令消息（/goal、/spec）：彩色胶囊 + 其余参数文本
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                DisableSelection { CommandCapsuleChip(kind = commandStyle.kind, translucent = true) }
                                val rest = segment.removePrefix(commandStyle.token).trim()
                                if (rest.isNotEmpty()) {
                                    Spacer(Modifier.width(8.dp))
                                    if (useSafePlainText) {
                                        SafePlainMessageText(
                                            text = rest,
                                            color = textColor,
                                            modifier = Modifier.weight(1f)
                                        )
                                    } else {
                                        MarkdownText(
                                            text = rest,
                                            modifier = Modifier.weight(1f),
                                            color = textColor,
                                            style = MaterialTheme.typography.bodyMedium,
                                            chatMode = true,
                                            processParens = false,
                                            isStreaming = isStreamingPlaceholder
                                        )
                                    }
                                }
                            }
                        } else {
                            // 文本内容：用 Markdown 渲染
                            // 角色与用户文字维持既有宽度；无角色 Agent 正文填满外层可用宽度。
                            if (useSafePlainText) {
                                SafePlainMessageText(
                                    text = segment,
                                    color = textColor,
                                    modifier = textContentModifier
                                )
                            } else {
                                MarkdownText(
                                    text = segment,
                                    color = textColor,
                                    style = MaterialTheme.typography.bodyMedium,
                                    chatMode = true,
                                    processParens = !isUser,
                                    isStreaming = isStreamingPlaceholder,
                                    modifier = textContentModifier
                                )
                            }
                        }
                    }
                    if (!isLast) {
                        // 文件卡片之间留出比普通气泡链更大的间隔，避免多文件挤成一团
                        val fileAdjacent = contentSegments.any { it.type == SegmentType.FILE } ||
                            parsedSegments.getOrNull(displayGroups[displayIndex + 1].sourceIndex).orEmpty()
                                .any { it.type == SegmentType.FILE }
                        Spacer(Modifier.height(if (fileAdjacent) 8.dp else 10.dp))
                    }
                }
            }
            // 外层不随气泡平移，才能把滑出可视区的部分裁掉（滑出/滑入才「完整」可见）；
            // 阴影只出现在用户气泡上，而用户气泡不参与候选滑动，因此裁剪不影响阴影。
            Box(
                modifier = Modifier.then(
                    if (canSwipeVariants) Modifier.clipToBounds() else Modifier
                )
            ) {
                Box(
                    modifier = variantSwipeModifier.onSizeChanged {
                        variantBubbleWidth = it.width.toFloat()
                    }
                ) {
                    Column(
                        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
                    ) {
                        androidx.compose.runtime.CompositionLocalProvider(
                            com.nekobot.app.ui.components.LocalMarkdownBubbleColors provides
                                if (companionChat && !isUser) companionAssistantStyle.markdown else null,
                            com.nekobot.app.ui.components.LocalMarkdownBubbleLinkColor provides
                                if (companionChat) linkColor else null
                        ) {
                            renderSegments()
                        }
                    }
                }
            }

            // 流式生成中：气泡下方追加打字圆点，提示仍在输出
            if (generatedImages.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                generatedImages.forEachIndexed { index, image ->
                    MessageGeneratedImageCard(
                        image = image,
                        onClick = onGeneratedImageClick,
                        onFailedLongClick = onFailedGeneratedImageLongClick
                    )
                    if (index < generatedImages.lastIndex) Spacer(Modifier.height(8.dp))
                }
            }

            inPlaceRoleplay?.let { progress ->
                Spacer(Modifier.height(6.dp))
                RoleplayInPlaceLoadingIndicator(
                    kind = progress.kind,
                    modifier = Modifier.padding(start = 6.dp)
                )
            }

            if (isStreamingPlaceholder && !showDynamicThinking) {
                Spacer(Modifier.height(6.dp))
                TypingDots(modifier = Modifier.padding(start = 6.dp))
            }

            if (!isUser && ttsState != null && ttsState.status != MessageTtsStatus.Ready) {
                Spacer(Modifier.height(6.dp))
                TtsGenerationBar(
                    state = ttsState,
                    onRetry = onRegenerateTts,
                    modifier = audioContentModifier
                )
            }

            // 如果有音频 URL，追加音频播放器
            if (hasAudioUrl) {
                val resolvedAudioUrl = resolveAvatarUrl(message.audioUrl) ?: message.audioUrl!!
                Spacer(Modifier.height(6.dp))
                AudioRenderer(
                    url = resolvedAudioUrl,
                    onRegenerate = onRegenerateTts,
                    modifier = audioContentModifier
                )
            }

            if (companionChat) {
                delayReplyStatus?.let { status ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (status.paused) stringResource(R.string.chat_delay_reply_paused_draft)
                            else stringResource(R.string.chat_delay_reply_countdown, status.remainingSeconds),
                            style = MaterialTheme.typography.labelSmall, color = companionPalette.secondary,
                            modifier = Modifier.weight(1f))
                        if (onWithdrawDelay != null) TextButton(onClick = onWithdrawDelay) {
                            Text(stringResource(R.string.chat_delay_reply_withdraw_batch))
                        }
                    }
                }
                if (!isUser && message.hasVariants && !isStreamingPlaceholder && !selectionMode) {
                    VariantSwitcher(label = message.variantLabel.orEmpty(), index = message.variantIndex ?: 0,
                        total = message.variantCount ?: 0, onSwitch = onSwitchVariant)
                }
            } else {
            // 元信息：时间（精简到分钟）/ token 数 / 生成速度 + 操作按钮，AI 气泡合并到同一行。
            // 左侧信息栏内容变长（时间 + token + tok/s + 候选切换器）时可能超出气泡宽度，
            // 这里给予剩余宽度并允许横向滑动，避免信息被裁掉或把右侧按钮挤出屏幕。
            val compactTs = compactTime(message.timestamp)
            val tokenSpeed = formatTokenSpeed(message.outputTokens, message.durationMs)
            val speedLevel = tokenSpeedLevel(message.outputTokens, message.durationMs)
            val metaScrollState = rememberScrollState()
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .padding(top = 4.dp)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .horizontalScroll(metaScrollState)
                ) {
                    if (compactTs != null) {
                        Text(compactTs, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    delayReplyStatus?.let { status ->
                        if (compactTs != null) Spacer(Modifier.width(META_ITEM_GAP))
                        Text(
                            text = if (status.paused) {
                                stringResource(R.string.chat_delay_reply_paused_draft)
                            } else {
                                stringResource(R.string.chat_delay_reply_countdown, status.remainingSeconds)
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                        )
                    }
                    message.tokens?.let { tokens ->
                        if (compactTs != null || delayReplyStatus != null) Spacer(Modifier.width(META_ITEM_GAP))
                        Text("${formatTokenCount(tokens)} tok", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    // 生成速度：本地生成的消息才有耗时数据；快=绿、慢=红，与 token 数之间留出间距避免挤在一起
                    tokenSpeed?.let { speed ->
                        if (compactTs != null || message.tokens != null) Spacer(Modifier.width(META_ITEM_GAP))
                        Text(
                            speed,
                            style = MaterialTheme.typography.labelSmall,
                            color = tokenSpeedColor(speedLevel)
                        )
                    }
                }
                // 用户气泡：复制按钮放最右边；AI 气泡：三个操作按钮放最右边
                if (!selectionMode) {
                    if (delayReplyStatus != null && onWithdrawDelay != null) {
                        val withdrawShape = RoundedCornerShape(16.dp)
                        Spacer(Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .clip(withdrawShape)
                                .visibleBorder(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), withdrawShape)
                                .clickable(onClick = onWithdrawDelay)
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Text(
                                stringResource(R.string.chat_delay_reply_withdraw_batch),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    } else if (isUser) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconActionButton(
                                icon = Icons.Filled.ContentCopy,
                                description = stringResource(R.string.common_copy),
                                onClick = {
                                    val text = onCopy()
                                    clipboard.setText(AnnotatedString(text))
                                }
                            )
                            onEdit?.let { edit ->
                                Spacer(Modifier.width(4.dp))
                                IconActionButton(
                                    icon = Icons.Filled.Edit,
                                    description = stringResource(R.string.common_edit),
                                    onClick = edit
                                )
                            }
                            onDelete?.let { delete ->
                                Spacer(Modifier.width(4.dp))
                                IconActionButton(
                                    icon = Icons.Filled.Delete,
                                    description = stringResource(R.string.common_delete),
                                    onClick = delete
                                )
                            }
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // swipes：多候选回复切换器「◀ 1/3 ▶」，就地回看旧版本不重新生成
                            if (message.hasVariants && !isStreamingPlaceholder) {
                                VariantSwitcher(
                                    label = message.variantLabel.orEmpty(),
                                    index = message.variantIndex ?: 0,
                                    total = message.variantCount ?: 0,
                                    onSwitch = onSwitchVariant
                                )
                                Spacer(Modifier.width(META_ITEM_GAP))
                            }
                            BubbleActions(
                                isUser = isUser,
                                showGenerationActions = !isLocalCommand,
                                onRegenerate = onRegenerate,
                                onFork = onFork,
                                onCopy = {
                                    val text = onCopy()
                                    clipboard.setText(AnnotatedString(text))
                                },
                                onEdit = onEdit,
                                onDelete = onDelete
                            )
                        }
                    }
                }
            }
            }

        }
        // 多选模式：用户气泡右侧显示勾选框
        if (selectionMode && isUser) {
            Spacer(Modifier.width(4.dp))
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onToggleSelection() },
                modifier = Modifier.size(40.dp)
            )
        }
    }
}

/** 消息下方的 AI 生图结果或任务状态。 */
private suspend fun saveGeneratedImageToDownloads(
    context: android.content.Context,
    image: LocalMessageImageEntity
): String? = withContext(Dispatchers.IO) {
    val reference = image.filePath?.takeIf { it.isNotBlank() } ?: return@withContext null
    val sourceUri = runCatching { Uri.parse(reference) }.getOrNull() ?: return@withContext null
    val mimeType = image.mimeType?.takeIf { it.isNotBlank() } ?: "image/png"
    val extension = mimeType.substringAfter('/', "png")
        .lowercase()
        .takeIf { it.matches(Regex("[a-z0-9]{1,8}")) }
        ?: "png"
    val fileName = "nekobot_image_${System.currentTimeMillis()}.$extension"
    val input = runCatching {
        when (sourceUri.scheme?.lowercase()) {
            "file" -> sourceUri.path?.let(::File)?.inputStream()
            else -> context.contentResolver.openInputStream(sourceUri)
        }
    }.getOrNull() ?: return@withContext null

    var destinationUri: Uri? = null
    try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val targetUri = context.contentResolver.insert(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                values
            ) ?: return@withContext null
            destinationUri = targetUri
            context.contentResolver.openOutputStream(targetUri)?.use { output ->
                input.use { it.copyTo(output) }
            } ?: return@withContext null
            context.contentResolver.update(
                targetUri,
                ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                null,
                null
            )
        } else {
            val downloadsDir = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS
            )
            if (!downloadsDir.exists()) downloadsDir.mkdirs()
            val target = File(downloadsDir, fileName)
            FileOutputStream(target).use { output -> input.use { it.copyTo(output) } }
        }
        fileName
    } catch (_: Exception) {
        destinationUri?.let { runCatching { context.contentResolver.delete(it, null, null) } }
        null
    } finally {
        runCatching { input.close() }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageGeneratedImageCard(
    image: LocalMessageImageEntity,
    onClick: (LocalMessageImageEntity) -> Unit = {},
    onFailedLongClick: (LocalMessageImageEntity) -> Unit = {}
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f))
            .then(
                if (image.status == "failed") {
                    Modifier.combinedClickable(
                        onClick = {},
                        onLongClick = { onFailedLongClick(image) }
                    )
                } else {
                    Modifier
                }
            )
            .padding(8.dp)
    ) {
        when (image.status) {
            "completed" -> {
                if (!image.modelName.isNullOrBlank()) {
                    Text(
                        text = stringResource(R.string.chat_message_image_model, image.modelName),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                    Spacer(Modifier.height(6.dp))
                }
                SubcomposeAsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(image.filePath)
                        .crossfade(true)
                        .build(),
                    contentDescription = stringResource(R.string.chat_message_image_content_description),
                    contentScale = ContentScale.FillWidth,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onClick(image) }
                )
            }

            "failed" -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Error,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(
                            R.string.chat_message_image_failed,
                            image.errorMessage ?: stringResource(R.string.common_unknown_error)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            else -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (image.status == "running") {
                            stringResource(R.string.chat_message_image_generating)
                        } else {
                            stringResource(R.string.chat_message_image_queued)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/**
 * swipes 候选切换器：「◀ 1/3 ▶」。
 *
 * 只切换本地已保存的候选，不重新生成、不改动历史；端点（第 1 版 / 最后一版）
 * 的箭头自动禁用，避免无效点击。
 */
@Composable
private fun VariantSwitcher(
    label: String,
    index: Int,
    total: Int,
    onSwitch: ((Int) -> Unit)?
) {
    val enabled = onSwitch != null && total > 1
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(RoundedCornerShape(6.dp))
                .then(
                    if (enabled && index > 0) Modifier.clickable { onSwitch?.invoke(-1) }
                    else Modifier
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = stringResource(R.string.chat_variant_prev),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                    alpha = if (enabled && index > 0) 0.7f else 0.25f
                ),
                modifier = Modifier.size(16.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(RoundedCornerShape(6.dp))
                .then(
                    if (enabled && index < total - 1) Modifier.clickable { onSwitch?.invoke(1) }
                    else Modifier
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = stringResource(R.string.chat_variant_next),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                    alpha = if (enabled && index < total - 1) 0.7f else 0.25f
                ),
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

/** 气泡下方的小操作按钮行：低对比度、小图标。 */
@Composable
private fun BubbleActions(
    isUser: Boolean,
    showGenerationActions: Boolean = true,
    onRegenerate: () -> Unit,
    onFork: () -> Unit,
    onCopy: () -> Unit,
    onEdit: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null
) {
    Row(
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!isUser && showGenerationActions) {
            // 重新生成
            IconActionButton(icon = Icons.Filled.Refresh, description = stringResource(R.string.chat_regenerate), onClick = onRegenerate)
            Spacer(Modifier.width(4.dp))
            // 分支
            IconActionButton(icon = Icons.Outlined.AccountTree, description = stringResource(R.string.chat_fork), onClick = onFork)
            Spacer(Modifier.width(4.dp))
        }
        // 复制
        IconActionButton(icon = Icons.Filled.ContentCopy, description = stringResource(R.string.common_copy), onClick = onCopy)
        onEdit?.let { edit ->
            Spacer(Modifier.width(4.dp))
            IconActionButton(
                icon = Icons.Filled.Edit,
                description = stringResource(R.string.common_edit),
                onClick = edit
            )
        }
        onDelete?.let { delete ->
            Spacer(Modifier.width(4.dp))
            IconActionButton(
                icon = Icons.Filled.Delete,
                description = stringResource(R.string.common_delete),
                onClick = delete
            )
        }
    }

}

/** 极小图标按钮：低对比度，不抢视觉。 */
@Composable
private fun IconActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(24.dp)
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = description,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier.size(14.dp)
        )
    }
}

/** 主界面仅显示简短状态；详细条件和证据放在卡片展开区。 */
private fun subagentStatusLabelRes(card: com.nekobot.app.data.model.ThinkingCard): Int? {
    val status = card.subagentStatus ?: return null
    if (card.subagentNeedsReview) return R.string.chat_subagent_status_needs_review
    if (card.subagentPartial) return R.string.chat_subagent_status_partial
    return when (status) {
        "waiting" -> R.string.chat_subagent_status_waiting
        "running" ->
            if (card.subagentWaitingOn.isNotEmpty()) R.string.chat_subagent_status_waiting
            else R.string.chat_subagent_status_running
        "outputting" -> R.string.chat_subagent_status_outputting
        "interrupted" -> R.string.chat_subagent_status_interrupted
        "succeeded" ->
            if (card.subagentVerdict == com.nekobot.app.data.local.ai.TaskVerdictStatuses.PASSED) {
                R.string.chat_subagent_status_verified
            } else {
                R.string.chat_subagent_status_completed
            }
        "failed" -> R.string.chat_subagent_status_failed
        "killed" -> R.string.chat_subagent_status_killed
        else -> null
    }
}

@Composable
private fun SubagentDetailSection(titleRes: Int, lines: List<String>) {
    if (lines.isEmpty()) return
    Spacer(Modifier.height(8.dp))
    HorizontalDivider(
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
        thickness = 0.5.dp
    )
    Spacer(Modifier.height(6.dp))
    Text(
        text = stringResource(titleRes),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.height(3.dp))
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        lines.forEach { line ->
            Text(
                text = "• $line",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun subagentConditionText(encoded: String): String {
    val parts = encoded.split("|", limit = 3)
    val kind = parts.getOrElse(0) { "" }
    val detail = parts.getOrElse(1) { encoded }
    val labelRes = when (kind) {
        "file_readable" -> R.string.chat_subagent_condition_file_readable
        "file_absent" -> R.string.chat_subagent_condition_file_absent
        "file_json" -> R.string.chat_subagent_condition_file_json
        "json_records" -> R.string.chat_subagent_condition_json_records
        "file_contains" -> R.string.chat_subagent_condition_file_contains
        "file_size" -> R.string.chat_subagent_condition_file_size
        "file_content_digest" -> R.string.chat_subagent_condition_file_content_digest
        "dependency" -> R.string.chat_subagent_condition_dependency
        "resource_changed" -> R.string.chat_subagent_condition_resource_changed
        else -> R.string.chat_subagent_condition_check
    }
    return "${stringResource(labelRes)}: $detail"
}

/**
 * Agent 模式进度卡片：磨砂玻璃风格，展示 AI 处理过程的步骤与状态。
 *
 * 视觉参考原仓库 Web 端 thinking-card：
 * - 半透明渐变背景模拟玻璃质感
 * - 头部：旋转图标（未完成）/ 勾选图标（完成）+ 头部文本
 * - 步骤列表：每项显示图标 + 名称 + 状态色 + 详情摘要（折叠/展开）
 *
 * @param card 进度卡片数据（含头部文本、步骤列表、完成状态）
 * @param shape 卡片外形；多张卡片相邻组成一组时，仅整组首尾保留圆角
 * @param showBottomDivider 组内非末张卡片在底部画分隔线，区分相邻卡片
 */
@Composable
private fun ProgressCard(
    card: com.nekobot.app.data.model.ThinkingCard,
    sessionId: String,
    expanded: Boolean,
    showBrowserPreview: Boolean = false,
    // 继承完整角色能力的 Agent 会话：头部用角色头像替代通用旋转图标
    showCharacterBadge: Boolean = false,
    portraitUrl: String? = null,
    shape: Shape = RoundedCornerShape(14.dp),
    showBottomDivider: Boolean = false,
    onExpandedChange: (Boolean) -> Unit,
    onStepClick: (StepDetailTarget) -> Unit = {},
    onResumeSubagent: ((String) -> Unit)? = null,
    onPauseSubagent: ((String) -> Unit)? = null,
    onKillSubagent: ((String) -> Unit)? = null,
    onRetrySubagent: ((String) -> Unit)? = null
) {
    val progress = card.progress?.coerceIn(0, 100)
    val hasError = when (card.subagentStatus) {
        "running", "outputting", "waiting", "succeeded" -> false
        "interrupted" -> card.subagentNeedsReview
        "failed", "killed" -> true
        else -> card.steps.any { it.status.equals("error", ignoreCase = true) }
    }
    val statusColor = if (hasError) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }
    val canExpand = card.steps.isNotEmpty() ||
        !card.subagentPrompt.isNullOrBlank() ||
        !card.subagentResult.isNullOrBlank() ||
        card.subagentUnmetConditions.isNotEmpty() ||
        card.subagentEvidenceRefs.isNotEmpty() ||
        card.subagentChangedResources.isNotEmpty() ||
        card.subagentStatus != null
    val statusLabelRes = subagentStatusLabelRes(card)
    val headerText = if (statusLabelRes != null) {
        val status = stringResource(statusLabelRes)
        val description = card.subagentDescription?.trim().orEmpty().ifBlank {
            // 兼容升级前保存的旧卡片：保留原描述的可见性。
            card.content.substringAfter(": ", "").substringAfter("：").trim()
        }
        if (description.isBlank()) status else "$status · $description"
    } else {
        card.content.stripEmoji().ifBlank { stringResource(R.string.chat_ai_processing) }
    }

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 14,
        shape = shape,
        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        borderWidth = 0,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 10.dp)
    ) {
        // 头部：图标 + 内容文本 + 展开开关（禁用水波纹遮罩）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember {
                        androidx.compose.foundation.interaction.MutableInteractionSource()
                    },
                    indication = null
                ) { onExpandedChange(!expanded) },
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 头部状态标识：错误 / 完成 / 角色头像（进行中，仅继承角色的会话）/ 通用旋转图标。
            // 带角色头像时三种状态统一占 24dp，避免完成瞬间头部横向跳动。
            Box(
                modifier = Modifier.size(if (showCharacterBadge) 24.dp else 18.dp),
                contentAlignment = Alignment.Center
            ) {
                when {
                    hasError -> Icon(
                        imageVector = Icons.Filled.Error,
                        contentDescription = null,
                        tint = statusColor,
                        modifier = Modifier.size(18.dp)
                    )
                    card.isComplete -> Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = statusColor,
                        modifier = Modifier.size(18.dp)
                    )
                    // 角色头像 + 旋转进度环：一个标识同时表达“是谁”和“正在处理”
                    showCharacterBadge -> ProgressAvatarBadge(portraitUrl = portraitUrl)
                    // CircularProgressIndicator 自带旋转动画
                    else -> CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = headerText,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (progress != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "$progress%",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = statusColor
                )
            }
            if (canExpand) {
                Icon(
                    imageVector = if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (progress != null) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = statusColor,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        }

        if (showBrowserPreview) {
            Spacer(Modifier.height(10.dp))
            LocalBrowserPreview(sessionId = sessionId)
        }

        // 文件变更 git 摘要区域：始终渲染（不随卡片折叠），仓库可整体折叠、逐文件 diff 可展开
        val gitSummary = card.steps.firstNotNullOfOrNull { it.gitDiff }
        if (gitSummary != null && gitSummary.hasChanges) {
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                thickness = 0.5.dp
            )
            Spacer(Modifier.height(6.dp))
            GitDiffSummarySection(summary = gitSummary)
        }

        val subagentActions = buildList<Pair<Int, (String) -> Unit>> {
            when {
                card.subagentStatus == "interrupted" && !card.subagentNeedsReview ->
                    onResumeSubagent?.let { add(R.string.chat_subagent_resume_action to it) }
                (card.subagentStatus == "running" ||
                    card.subagentStatus == "outputting" ||
                    card.subagentStatus == "waiting") &&
                    card.subagentBackground -> {
                    onPauseSubagent?.let { add(R.string.chat_subagent_pause_action to it) }
                    onKillSubagent?.let { add(R.string.chat_subagent_kill_action to it) }
                }
                card.subagentStatus == "failed" || card.subagentStatus == "killed" ->
                    onRetrySubagent?.let { add(R.string.chat_subagent_retry_action to it) }
            }
        }

        if (expanded) {
            if (card.subagentUnmetConditions.isNotEmpty()) {
                SubagentDetailSection(
                    titleRes = R.string.chat_subagent_unmet_label,
                    lines = card.subagentUnmetConditions.take(8).map { encoded ->
                        subagentConditionText(encoded)
                    }
                )
            }
            if (card.subagentEvidenceRefs.isNotEmpty()) {
                SubagentDetailSection(
                    titleRes = R.string.chat_subagent_evidence_label,
                    lines = card.subagentEvidenceRefs.takeLast(5)
                )
            }
            if (card.subagentChangedResources.isNotEmpty()) {
                SubagentDetailSection(
                    titleRes = R.string.chat_subagent_changed_label,
                    lines = card.subagentChangedResources.take(8)
                )
            }
            card.subagentPrompt?.takeIf { it.isNotBlank() }?.let { prompt ->
                SubagentTextDisclosure(
                    cardId = card.id,
                    title = stringResource(R.string.chat_subagent_prompt_label),
                    text = prompt
                )
            }

            // 步骤列表
            if (card.steps.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                    thickness = 0.5.dp
                )
                Spacer(Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    card.steps.forEachIndexed { index, step ->
                        when {
                            // git_diff 步骤的内容已在卡片头部的摘要区展示，避免重复
                            step.type.equals("git_diff", ignoreCase = true) -> Unit
                            // 中间回复：按真实执行顺序穿插在步骤之间，完整正文内联展示；
                            // 无头部、不截断、不点开详情弹窗
                            step.type.equals("agent_text", ignoreCase = true) -> {
                                MarkdownText(
                                    text = step.text.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    chatMode = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        // 与步骤行正文对齐（20dp 图标 + 8dp 间距），上下留出呼吸空间
                                        .padding(start = 28.dp, top = 6.dp, bottom = 6.dp)
                                )
                            }
                            else -> ProgressStepRow(
                                step = step,
                                onOpenDetail = {
                                    onStepClick(
                                        StepDetailTarget(
                                            cardId = card.id,
                                            stepIndex = index,
                                            stepType = step.type,
                                            stepName = step.name
                                        )
                                    )
                                }
                            )
                        }
                    }
                }
            }

            card.subagentResult?.takeIf { it.isNotBlank() }?.let { result ->
                SubagentTextDisclosure(
                    cardId = card.id,
                    title = stringResource(R.string.chat_subagent_result_label),
                    text = result
                )
            }

            if (subagentActions.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    subagentActions.forEach { (labelRes, action) ->
                        androidx.compose.material3.TextButton(
                            onClick = { action(card.id) },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                horizontal = 8.dp,
                                vertical = 2.dp
                            )
                        ) {
                            Text(stringResource(labelRes))
                        }
                    }
                }
            }
        }

        // 合并卡片组内：非末张卡片底部画分隔线，明确相邻卡片的边界
        if (showBottomDivider) {
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                thickness = 0.5.dp
            )
        }
    }
}

/**
 * 相邻进度卡片合并成一张圆角矩形：只有整组首尾保留圆角，中间卡片用直角，
 * 避免上下两张各自圆角的卡片直接拼接出现“掐腰”。
 */
internal fun resolveProgressCardShape(index: Int, total: Int): RoundedCornerShape {
    val radius = 14.dp
    return when {
        total <= 1 -> RoundedCornerShape(radius)
        index == 0 -> RoundedCornerShape(topStart = radius, topEnd = radius)
        index == total - 1 -> RoundedCornerShape(bottomStart = radius, bottomEnd = radius)
        else -> RoundedCornerShape(0.dp)
    }
}

/**
 * 进度卡片头部的角色标识：角色头像外套一圈旋转进度环。
 *
 * 用于「继承完整角色能力」的 Agent 会话——把角色会话的加载气泡融进进度卡片，
 * 卡片头部既显示绑定角色的头像，又保留“正在处理”的动效。
 */
@Composable
private fun ProgressAvatarBadge(portraitUrl: String?) {
    Box(
        modifier = Modifier.size(24.dp),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
            modifier = Modifier.fillMaxSize()
        )
        ChatAvatar(
            portraitUrl = portraitUrl,
            size = 18.dp,
            ring = false,
            fallbackIcon = Icons.Outlined.SmartToy
        )
    }
}

/**
 * Agent 卡片默认折叠、本地命令卡片默认展开；一旦用户操作过，则始终以页面级覆盖值为准。
 */
internal fun resolveProgressCardExpanded(
    cardId: String,
    isAgent: Boolean,
    expansionOverrides: Map<String, Boolean>
): Boolean = expansionOverrides[cardId] ?: !isAgent

/** 进度卡片只属于本地执行链路或远程 Agent 工具链路，远程角色/群聊不展示。 */
internal fun shouldRenderProgressCards(
    isLocalMode: Boolean,
    sessionMode: String?,
    companionMode: Boolean = false
): Boolean = !companionMode && (isLocalMode || sessionMode.equals("agent", ignoreCase = true))

/**
 * 本轮的“思考中”占位气泡是否应融进进度卡片。
 *
 * 进度卡片挂在父用户消息上，占位气泡是紧随其后的独立 item，两者同时出现时观感上像
 * 两个并列的加载态。仅当紧随占位气泡之前的消息就是挂卡的用户消息、且最后一张卡片
 * 仍在进行中时，才由进度卡片单独承担加载反馈；卡片完成后恢复独立气泡（角色打字）。
 *
 * @param progressCardsVisible 当前会话是否会渲染进度卡片
 * @param progressCardHost 占位气泡之前的那条消息（不存在时为 null）
 */
internal fun shouldFuseTypingIndicatorIntoProgressCard(
    progressCardsVisible: Boolean,
    progressCardHost: Message?
): Boolean = progressCardsVisible &&
    progressCardHost != null &&
    progressCardHost.isUser &&
    progressCardHost.thinkingCards?.lastOrNull()?.isComplete == false

/** 是否为思考步骤（本地 Agent 上报 thinking，服务端历史里也可能是 ai_thinking）。 */
internal fun isThinkingStep(step: com.nekobot.app.data.model.ThinkingStep): Boolean =
    step.type.equals("thinking", ignoreCase = true) ||
        step.type.equals("ai_thinking", ignoreCase = true)

/** 是否为工具调用步骤（本地/远程的 tool 与 tool_done），决定详情弹窗是否渲染参数定义区块。 */
internal fun isLocalToolStep(step: com.nekobot.app.data.model.ThinkingStep): Boolean =
    step.type.equals("tool", ignoreCase = true) ||
        step.type.equals("tool_done", ignoreCase = true)

/** 思考步骤是否仍在流式追加正文（决定行内预览与详情弹窗的跟随行为）。 */
internal fun isStreamingThinkingStep(step: com.nekobot.app.data.model.ThinkingStep): Boolean =
    isThinkingStep(step) &&
        (step.status.equals("running", ignoreCase = true) ||
            step.status.equals("active", ignoreCase = true))

/**
 * 步骤能否点开详情。
 *
 * 工具步骤一律可点开：正在运行、还没产生参数与结果的步骤（子代理轮询 subagent_list 这类
 * 无参数工具尤其常见）同样要能打开，详情弹窗里至少有工具名称与说明。
 * 非工具步骤则要求确有内容（参数 / 结果 / 思考正文 / 多语言说明）。
 */
internal fun progressStepHasDetail(step: com.nekobot.app.data.model.ThinkingStep): Boolean =
    isLocalToolStep(step) || step.arguments != null || step.fullResult != null ||
        !step.thinkingContent.isNullOrBlank() || step.name?.let { toolDescResId(it) != 0 } == true

/**
 * 行内思考预览：压成单行并只保留末尾片段。
 *
 * 流式追加时最新内容始终停在可见位置；只处理末尾窗口，避免长思考每次重组都跑全量正则。
 * 完整正文由详情弹窗展示。
 */
internal fun buildThinkingLinePreview(
    content: String,
    maxChars: Int = AgentToolLimits.PROGRESS_REASONING_LINE_CHARS
): String {
    val window = if (content.length > maxChars * 8) content.takeLast(maxChars * 8) else content
    val flattened = window.replace(THINKING_PREVIEW_WHITESPACE, " ").trim()
    return if (flattened.length <= maxChars) flattened else flattened.takeLast(maxChars)
}

private val THINKING_PREVIEW_WHITESPACE = Regex("\\s+")

/**
 * 进度卡片步骤详情弹窗的目标定位。
 *
 * 不持有 [com.nekobot.app.data.model.ThinkingStep] 快照：思考步骤的正文在流式过程中
 * 会被整张卡片替换着增长，只记录定位信息才能让弹窗内容跟着实时刷新。
 */
internal data class StepDetailTarget(
    val cardId: String,
    val stepIndex: Int,
    val stepType: String?,
    val stepName: String?
)

/**
 * 在最新消息里按定位信息取出步骤本体。
 *
 * 优先用下标命中（进度卡片的步骤只追加不插入）；卡片落库裁剪导致下标漂移时，
 * 取离原下标最近的一条同类步骤——思考步骤的 type+name 每轮都一样，
 * 取「最后一条」会跳到别的一轮去；再取不到就返回原下标处的步骤（可能为 null，调用方不渲染）。
 */
internal fun resolveStepDetailTarget(
    messages: List<Message>,
    target: StepDetailTarget
): com.nekobot.app.data.model.ThinkingStep? {
    val card = messages.asSequence()
        .flatMap { it.thinkingCards.orEmpty().asSequence() }
        .firstOrNull { it.id == target.cardId } ?: return null
    val steps = card.steps
    val byIndex = steps.getOrNull(target.stepIndex)
    if (byIndex != null && matchesStepDetailTarget(byIndex, target)) return byIndex
    return nearestStepDetailIndex(steps, target).takeIf { it >= 0 }?.let { steps[it] } ?: byIndex
}

/** 从原下标向两侧扩散，找到离它最近的同类步骤（找不到返回 -1）。 */
private fun nearestStepDetailIndex(
    steps: List<com.nekobot.app.data.model.ThinkingStep>,
    target: StepDetailTarget
): Int {
    for (offset in 1..steps.size) {
        val after = target.stepIndex + offset
        if (after in steps.indices && matchesStepDetailTarget(steps[after], target)) return after
        val before = target.stepIndex - offset
        if (before in steps.indices && matchesStepDetailTarget(steps[before], target)) return before
    }
    return -1
}

private fun matchesStepDetailTarget(
    step: com.nekobot.app.data.model.ThinkingStep,
    target: StepDetailTarget
): Boolean = step.type.equals(target.stepType, ignoreCase = true) && step.name == target.stepName

/**
 * 步骤显示名：本地已知工具用多语言名称，远程 / MCP 等未知工具保留原始 id。
 *
 * 只影响展示，不参与 [StepDetailTarget] 的定位匹配（匹配始终用 `step.name` 原值）。
 */
@Composable
private fun stepDisplayName(step: com.nekobot.app.data.model.ThinkingStep): String? {
    val raw = step.name?.stripEmoji()?.takeIf { it.isNotBlank() } ?: return null
    val resId = toolNameResId(raw)
    return if (resId != 0) stringResource(resId) else raw
}

/**
 * 进度卡片单步渲染：Material Icon + 名称 + 状态色 + 详情摘要，含详情时可点击。
 *
 * 思考步骤正在流式输出时同样可点击：行内只放一个有界的预览窗口（长思考不拖慢列表），
 * 完整正文通过详情弹窗查看，弹窗会跟随流式内容实时增长。
 */
@Composable
private fun ProgressStepRow(
    step: com.nekobot.app.data.model.ThinkingStep,
    onOpenDetail: () -> Unit = {}
) {
    if (ServiceContainer.prefs.dynamicThinking && isThinkingStep(step)) {
        DynamicThinkingSection(identity = null,
            text = step.thinkingContent?.takeIf(String::isNotBlank) ?: step.detail.orEmpty(),
            thinking = isStreamingThinkingStep(step))
        return
    }
    val statusColor = when (step.status?.lowercase()) {
        "done" -> MaterialTheme.colorScheme.primary
        "error" -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    // step.type 映射到 Material Icon（不使用 emoji）
    val iconVector = when (step.type?.lowercase()) {
        "thinking", "ai_thinking" -> Icons.Filled.Psychology
        "tool", "tool_done" -> Icons.Filled.Build
        "upload" -> Icons.Filled.Upload
        "knowledge" -> Icons.Filled.MenuBook
        "done" -> Icons.Filled.TaskAlt
        else -> Icons.Filled.Circle
    }
    val iconSize = if (step.type?.lowercase() == "done") 14.dp else 16.dp
    val name = stepDisplayName(step) ?: stringResource(R.string.chat_step)
    val detail = step.detail?.stripEmoji()?.takeIf { it.isNotBlank() }
    // 工具执行耗时（本地 Agent 模式在工具完成后写入；远程/运行中为 null 时不展示）
    val durationLabel = step.durationMs?.let { formatToolDuration(it) }
    val isStreamingThinking = isStreamingThinkingStep(step)
    // 思考步骤统一压成一行：运行中跟着流式正文滚动（最新内容停在行尾），
    // 已完成显示该轮思考的末尾摘要；完整正文一律点击步骤查看。
    val thinkingPreview = if (isThinkingStep(step)) {
        if (isStreamingThinking) {
            step.thinkingContent
                ?.let { buildThinkingLinePreview(it).stripEmoji() }
                ?.takeIf(String::isNotBlank)
        } else {
            detail?.let { buildThinkingLinePreview(it) }?.takeIf(String::isNotBlank)
        }
    } else null
    // 含任一详情字段时可点击查看详情；工具步骤一律可点（见 [progressStepHasDetail]），
    // 正在运行、还没有参数与结果的步骤同样能打开，不会出现「点了没反应」。
    val canOpenDetail = progressStepHasDetail(step)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (canOpenDetail) Modifier.clickable { onOpenDetail() } else Modifier),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier.size(20.dp),
            contentAlignment = Alignment.Center
        ) {
            if (step.status == "running" || step.status == "active") {
                CircularProgressIndicator(
                    strokeWidth = 1.5.dp,
                    color = statusColor,
                    modifier = Modifier.size(iconSize)
                )
            } else {
                Icon(
                    imageVector = iconVector,
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(iconSize)
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = statusColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (durationLabel != null) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.chat_step_duration, durationLabel),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                if (canOpenDetail) {
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
            if (!thinkingPreview.isNullOrBlank()) {
                androidx.compose.material3.Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.45f)
                ) {
                    Text(
                        text = thinkingPreview,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else if (!detail.isNullOrBlank()) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * 工具耗时格式化：不足 1 秒显示毫秒，否则以秒显示（保留 1 位小数）。
 * 单位 ms / s 为通用写法，不随语言变化，仅标签部分走多语言资源。
 */
internal fun formatToolDuration(durationMs: Long): String {
    val ms = durationMs.coerceAtLeast(0L)
    return if (ms < 1_000) "${ms}ms" else "%.1f".format(ms / 1000.0) + "s"
}

/** 进度卡片内联展示的变更文件上限，超出部分放进「全部更改」子界面。 */
private const val GIT_DIFF_INLINE_FILE_LIMIT = 5

/**
 * 文件变更 git 摘要卡片区域：始终显示于进度卡片头部之下。
 *
 * 头部即「仓库级」折叠开关：点击收起/展开整个仓库的变更列表，收起后只保留仓库名、
 * 分支与总增减（避免长变更列表把进度卡片撑高）。
 * 下方最多列出 [GIT_DIFF_INLINE_FILE_LIMIT] 个变更文件，每个文件可展开查看完整的统一 diff
 * 内容（上下文 3 行）；文件数超过上限时，底部给出「查看全部」入口，
 * 点击进入 [GitDiffAllDialog] 子界面查看全部更改。
 */
@Composable
private fun GitDiffSummarySection(
    summary: com.nekobot.app.data.model.GitDiffSummary
) {
    val addColor = Color(0xFF2EA043)
    val delColor = Color(0xFFCF6679)
    var showAllChanges by remember { mutableStateOf(false) }
    // 仓库整体折叠：变更区域随卡片实时刷新，折叠状态与卡片更新解耦，只跟随仓库
    var collapsed by rememberSaveable(summary.repoName) { mutableStateOf(false) }
    val collapseState = stringResource(
        if (collapsed) R.string.agent_git_collapsed else R.string.agent_git_expanded
    )
    val headerInteraction = remember { MutableInteractionSource() }
    val visibleFiles = summary.files.take(GIT_DIFF_INLINE_FILE_LIMIT)
    val hiddenCount = summary.files.size - visibleFiles.size
    Column(modifier = Modifier.fillMaxWidth()) {
        // 头部：仓库名 + 分支 + 总增减 + 折叠箭头（整行可点，收起/展开整个仓库）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.45f))
                .clickable(interactionSource = headerInteraction, indication = null) {
                    collapsed = !collapsed
                }
                .semantics { stateDescription = collapseState }
                .padding(start = 8.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Folder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = summary.repoName.ifBlank { "git" },
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!summary.branch.isNullOrBlank()) {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = summary.branch,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 96.dp)
                )
            }
            if (summary.totalAdditions > 0 || summary.totalDeletions > 0) {
                Spacer(Modifier.width(8.dp))
                DiffStatText(
                    additions = summary.totalAdditions,
                    deletions = summary.totalDeletions,
                    addColor = addColor,
                    delColor = delColor
                )
            }
            if (collapsed) {
                // 收起时补一个文件数，避免折叠后看不出仓库里改了多少文件
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.agent_git_file_count, summary.files.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            Spacer(Modifier.width(2.dp))
            Icon(
                imageVector = if (collapsed) Icons.Filled.KeyboardArrowDown
                else Icons.Filled.KeyboardArrowUp,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }

        if (!collapsed) {
            Spacer(Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                visibleFiles.forEach { file ->
                    GitDiffFileRow(file, addColor = addColor, delColor = delColor)
                }
            }
            // 超出内联上限：底部入口进入子界面查看全部更改
            if (hiddenCount > 0) {
                GitDiffViewAllRow(
                    text = stringResource(R.string.agent_git_view_all, summary.files.size),
                    onClick = { showAllChanges = true }
                )
            }
        }
    }

    if (showAllChanges) {
        GitDiffAllDialog(
            summary = summary,
            onDismiss = { showAllChanges = false }
        )
    }
}

/**
 * 「查看全部更改」入口：右对齐的 TextButton，和进度卡片内其它操作按钮（如子代理操作）统一。
 * 点击打开 [GitDiffAllDialog] 子界面。
 */
@Composable
private fun GitDiffViewAllRow(
    text: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp),
        horizontalArrangement = Arrangement.End
    ) {
        TextButton(
            onClick = onClick,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                horizontal = 10.dp,
                vertical = 4.dp
            )
        ) {
            Icon(
                imageVector = Icons.Filled.Checklist,
                contentDescription = null,
                modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.width(2.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

/**
 * 全部更改子界面：列出本轮会话的全部变更文件（不受内联条数限制），
 * 每个文件同样可展开查看完整统一 diff。
 */
@Composable
private fun GitDiffAllDialog(
    summary: com.nekobot.app.data.model.GitDiffSummary,
    onDismiss: () -> Unit
) {
    val addColor = Color(0xFF2EA043)
    val delColor = Color(0xFFCF6679)
    NekoDialog(
        onDismiss = onDismiss,
        title = stringResource(R.string.agent_git_detail_title),
        message = summary.repoName.ifBlank { "git" } +
            (summary.branch?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
        confirmText = stringResource(R.string.common_close),
        onConfirm = null,
        cancelText = null,
        onCancel = null
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.agent_git_files_changed, summary.files.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                DiffStatText(
                    additions = summary.totalAdditions,
                    deletions = summary.totalDeletions,
                    addColor = addColor,
                    delColor = delColor
                )
            }
            Spacer(Modifier.height(8.dp))
            // 弹窗内容区没有高度上界：内嵌滚动必须给出有界最大高度
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    summary.files.forEach { file ->
                        GitDiffFileRow(file, addColor = addColor, delColor = delColor)
                    }
                }
            }
        }
    }
}

/** 新增/删除行数统计，绿色 + 红色。 */
@Composable
private fun DiffStatText(
    additions: Int,
    deletions: Int,
    addColor: Color,
    delColor: Color
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (additions > 0) {
            Text(
                text = "+$additions",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = addColor
            )
        }
        if (deletions > 0) {
            Spacer(Modifier.width(6.dp))
            Text(
                text = "−$deletions",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = delColor
            )
        }
    }
}

/** 单个变更文件行：路径 + 状态标签 + 增删计数，可展开查看 diff 块。 */
@Composable
private fun GitDiffFileRow(
    file: com.nekobot.app.data.model.GitDiffFile,
    addColor: Color,
    delColor: Color
) {
    var expanded by remember(file.path) { mutableStateOf(false) }
    // 禁用点击时的白色圆形水波纹遮罩（ripple），仅保留展开/收起行为
    val interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val (statusLabel, statusColor) = when (file.status) {
        com.nekobot.app.data.model.GitDiffFile.STATUS_ADDED -> {
            stringResource(R.string.agent_git_added) to addColor
        }
        com.nekobot.app.data.model.GitDiffFile.STATUS_DELETED -> {
            stringResource(R.string.agent_git_deleted) to delColor
        }
        else -> stringResource(R.string.agent_git_modified) to MaterialTheme.colorScheme.primary
    }
    val hasContent = file.hunks.isNotEmpty()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.35f))
            .then(
                if (hasContent) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = null
                    ) { expanded = !expanded }
                } else {
                    Modifier
                }
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = file.path,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (file.additions > 0 || file.deletions > 0) {
                Spacer(Modifier.width(6.dp))
                DiffStatText(file.additions, file.deletions, addColor, delColor)
            }
            Spacer(Modifier.width(6.dp))
            androidx.compose.material3.Surface(
                shape = RoundedCornerShape(4.dp),
                color = statusColor.copy(alpha = 0.14f)
            ) {
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = statusColor,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                )
            }
            if (hasContent) {
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        if (expanded && hasContent) {
            HorizontalDivider(
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                thickness = 0.5.dp
            )
            // LazyColumn 子项以无限高度测量：内嵌滚动必须给出有界最大高度，
            // 否则触发 "Vertically scrollable component was measured with an infinity
            // maximum height constraints" 崩溃。
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                file.hunks.forEach { hunk ->
                    Text(
                        text = hunk.header,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                    hunk.lines.forEach { line ->
                        val bg = when (line.kind) {
                            com.nekobot.app.data.model.GitDiffLine.KIND_ADD -> addColor.copy(alpha = 0.14f)
                            com.nekobot.app.data.model.GitDiffLine.KIND_DEL -> delColor.copy(alpha = 0.14f)
                            else -> Color.Transparent
                        }
                        val textColor = when (line.kind) {
                            com.nekobot.app.data.model.GitDiffLine.KIND_ADD -> addColor
                            com.nekobot.app.data.model.GitDiffLine.KIND_DEL -> delColor
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        val prefix = when (line.kind) {
                            com.nekobot.app.data.model.GitDiffLine.KIND_ADD -> "+"
                            com.nekobot.app.data.model.GitDiffLine.KIND_DEL -> "−"
                            else -> " "
                        }
                        Text(
                            text = prefix + " " + line.text,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            color = textColor,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(bg)
                                .padding(horizontal = 10.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            if (file.truncated) {
                Text(
                    text = stringResource(R.string.agent_git_truncated),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        } else if (expanded || !hasContent) {
            // 二进制/不可读/被截断：即使没有可展开内容也给出状态说明
            val note = when {
                file.binary -> stringResource(R.string.agent_git_binary)
                file.unavailable -> stringResource(R.string.agent_git_unavailable)
                else -> null
            }
            if (note != null) {
                Text(
                    text = note,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

/** 详情弹窗流式跟随恢复阈值：用户回滚到距底部不超过该像素数时重新自动跟随。 */
private const val STEP_DETAIL_FOLLOW_SLOP_PX = 240

/** 步骤详情里整理好的内容；任一项解析失败时保持为空，由调用方跳过该区块。 */
private data class StepDetailContent(
    val argumentRows: List<ToolArgumentRow> = emptyList(),
    val argumentsJson: String? = null,
    val fullResultJson: String? = null,
    val toolOutputWasTruncated: Boolean = false,
    val parameterToolId: String? = null
)

/**
 * 把步骤数据整理成详情弹窗要展示的内容，全程兜底。
 *
 * 子代理步骤的参数里带有整段任务指令、结果里带有整段回执，解析（JSON 美化 / 扁平化预览拆分 /
 * 工具 Schema 查表）出任何异常都不应让「点开详情」变成闪退：失败的区块留空或退回原文。
 */
private fun buildStepDetailContent(
    step: com.nekobot.app.data.model.ThinkingStep,
    toolName: String?
): StepDetailContent {
    val stepLabel = "（type=${step.type}, name=${step.name}）"
    val argumentRows = runCatching { toolArgumentRows(step.arguments) }.getOrElse { error ->
        logStepDetailFailure("参数整理$stepLabel", error)
        emptyList()
    }
    val argumentsJson = if (argumentRows.isEmpty()) {
        step.arguments
            ?.takeIf { arguments ->
                arguments.isNotEmpty() &&
                    !(arguments.size == 1 && arguments.keys.firstOrNull() == "preview")
            }
            ?.let { arguments ->
                runCatching { formatJsonForDisplay(arguments) }.getOrElse { error ->
                    logStepDetailFailure("参数 JSON 格式化$stepLabel", error)
                    arguments.toString()
                }
            }
    } else {
        null
    }
    // 结果预览是纯文本（本地 Agent 写入的扁平预览）时直接展示，避免被 JSON 引号与转义包裹
    val fullResultJson = when (val result = step.fullResult) {
        null -> null
        is String -> result.takeIf { it.isNotBlank() }
        else -> runCatching { formatJsonForDisplay(result) }.getOrElse { error ->
            logStepDetailFailure("结果 JSON 格式化$stepLabel", error)
            result.toString()
        }
    }
    val truncated = step.resultTruncated == true ||
        runCatching { fullResultIndicatesTruncation(step.fullResult) }.getOrDefault(false)
    // 参数定义区块的显示条件：本地有 Schema（有参数或有多语言说明）的工具步骤。
    // 没有参数的工具也要显示，用「该工具没有输入参数」占位，而不是整块消失。
    val parameterToolId = toolName?.takeIf { name ->
        isLocalToolStep(step) &&
            (builtinToolParameterEntries(name).isNotEmpty() || toolDescResId(name) != 0)
    }
    return StepDetailContent(
        argumentRows = argumentRows,
        argumentsJson = argumentsJson,
        fullResultJson = fullResultJson,
        toolOutputWasTruncated = truncated,
        parameterToolId = parameterToolId
    )
}

/** 详情整理失败只记日志：弹窗降级展示，不能让主线程抛异常。 */
private fun logStepDetailFailure(stage: String, error: Throwable) {
    com.nekobot.app.data.local.LocalLogger.w(
        "ChatScreen",
        "步骤详情${stage}失败，已降级展示：${error.message}",
        error
    )
}

/**
 * 进度卡片步骤详情弹窗：展示工具说明（多语言）/ 输入参数 / AI 思考内容 / 返回结果。
 *
 * 工具步骤优先展示该工具的说明与输入参数（同一份说明与模型看到的定义一致），
 * 取不到工具说明时（如动态 MCP 工具）回退展示步骤摘要；
 * 其余步骤（思考/等待确认等）沿用原来的摘要展示。
 *
 * 思考步骤仍在流式输出时（status = active/running），弹窗会自动跟随正文尾部，
 * 让用户在 Agent 调用工具的过程中也能看到完整思考内容；用户主动上滑后不再拉回，
 * 手动回到底部附近则恢复自动跟随。
 *
 * @param step 步骤数据（流式期间由调用方按定位实时刷新）
 * @param onDismiss 关闭回调
 */
@Composable
private fun StepDetailDialog(
    step: com.nekobot.app.data.model.ThinkingStep,
    onDismiss: () -> Unit
) {
    val name = stepDisplayName(step) ?: stringResource(R.string.chat_step_details)
    val rawThinkingContent = step.thinkingContent?.takeIf(String::isNotBlank)
    val thinkingWasTruncated = rawThinkingContent?.length
        ?.let { it > AgentToolLimits.PROGRESS_REASONING_CHARS } == true
    val thinkingContent = rawThinkingContent
        ?.takeLast(AgentToolLimits.PROGRESS_REASONING_CHARS)
        ?.stripEmoji()
        ?.takeIf(String::isNotBlank)
    // 参数优先整理成「参数名 → 参数值」列表；整理不出来（空参数 / 旧式 preview 包裹）时不再
    // 回退原始 JSON，避免详情弹窗里出现 {"preview": "..."} 这种对用户没有意义的内部结构。
    val toolName = step.name?.stripEmoji()?.takeIf { it.isNotBlank() }
    // 参数/结果的整理涉及 JSON 美化、扁平化预览拆分与工具 Schema 查表。子代理步骤的参数与结果
    // 正文都很长，任何一处解析异常都会让详情弹窗直接抛到主线程把进程带走，因此统一兜底：
    // 解析失败降级为原文展示，绝不因为「看详情」而失败。
    val detail = remember(step.type, step.arguments, step.fullResult, step.resultTruncated, toolName) {
        buildStepDetailContent(step, toolName)
    }
    val argumentRows = detail.argumentRows
    val argumentsJson = detail.argumentsJson
    val fullResultJson = detail.fullResultJson
    val toolOutputWasTruncated = detail.toolOutputWasTruncated
    val durationLabel = step.durationMs?.let { formatToolDuration(it) }
    // 详情弹窗不再展示「描述/摘要」字段：思考步骤有推理正文、工具步骤有参数与返回结果，
    // 步骤摘要只是重复预览（AI 思考与 MCP 动态工具尤其冗余），任何步骤类型都不再显示。
    // 参数定义（本地已知 Schema 的工具步骤才有）与 hasAny 判定共用这一份缓存结果。
    val parameterToolId = detail.parameterToolId
    // 工具说明：本地已知工具走多语言资源，其余回退到工具定义里的说明。正在运行、还没有参数与
    // 结果的步骤（子代理轮询类工具尤其常见）靠这一块保证详情弹窗有内容可看。
    val toolDescriptionFallback = remember(toolName) {
        if (toolName != null && isLocalToolStep(step)) localToolDefinitionDescription(toolName) else null
    }
    val toolDescriptionResId = toolName?.takeIf { isLocalToolStep(step) }?.let { toolDescResId(it) } ?: 0
    val toolDescription = if (toolDescriptionResId != 0) {
        stringResource(toolDescriptionResId)
    } else {
        toolDescriptionFallback
    }
    val hasAny = parameterToolId != null || thinkingContent != null || !toolDescription.isNullOrBlank() ||
        argumentRows.isNotEmpty() || !argumentsJson.isNullOrBlank() || !fullResultJson.isNullOrBlank()

    val scrollState = rememberScrollState()
    val followThinkingTail = isStreamingThinkingStep(step) && thinkingContent != null
    // 流式追加期间自动贴住正文尾部，用户不用手动滑动；用户主动上滑阅读前文后停止跟随，
    // 手动回到底部附近自动恢复。
    //
    // 判定不能只看「当前距底部多少像素」：单次追加（合并批次最大 256 字符）经常一次就超过阈值，
    // 那样会在跟随状态下被误判成用户上滑，从此不再跟随——只能靠用户自己滑。
    // 这里改为跟踪偏移量变化：偏移量变小＝用户主动上滑；滚动范围变大只是内容增长。
    LaunchedEffect(followThinkingTail, scrollState) {
        if (!followThinkingTail) return@LaunchedEffect
        // 打开弹窗时先等一帧让布局算出 maxValue，再跳到正文尾部
        withFrameNanos { }
        runCatching { scrollState.scrollTo(scrollState.maxValue) }
        var following = true
        var lastValue = scrollState.value
        var lastMax = scrollState.maxValue
        snapshotFlow { scrollState.value to scrollState.maxValue }.collect { (value, max) ->
            // 偏移量变小（且滚动范围没有收缩）＝用户主动上滑：停止跟随，尊重阅读位置
            if (value < lastValue && max >= lastMax) following = false
            // 回到底部附近＝用户想继续看最新内容：恢复跟随
            if (max - value <= STEP_DETAIL_FOLLOW_SLOP_PX) following = true
            // 内容增长时贴住尾部：跟随状态下不管单次追加多少都拉到最新
            if (following && max > lastMax) {
                // 用户此刻正在拖动时，程序滚动会被更高优先级的用户输入取消，忽略即可
                runCatching { scrollState.scrollTo(max) }
            }
            lastValue = scrollState.value
            lastMax = max
        }
    }

    NekoDialog(
        onDismiss = onDismiss,
        title = name,
        confirmText = stringResource(R.string.common_close),
        onConfirm = null,
        cancelText = null,
        onCancel = null,
        borderWidth = 0
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 480.dp)
                .verticalScroll(scrollState)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (durationLabel != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Timer,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.chat_step_duration, durationLabel),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (!toolDescription.isNullOrBlank()) {
                    StepDetailSection(
                        label = stringResource(R.string.chat_step_tool_description),
                        content = toolDescription,
                        icon = Icons.Filled.Build
                    )
                }
                if (!hasAny) {
                    Text(
                        text = stringResource(R.string.chat_step_no_details),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        // 参数定义只对本地已知 Schema 的工具步骤展示；
                        // 思考等非工具步骤与动态 MCP 工具没有本地定义，不渲染这一区块
                        if (parameterToolId != null) {
                            StepToolParameterSection(parameterToolId)
                        }
                        if (!thinkingContent.isNullOrBlank()) {
                            StepDetailSection(
                                label = if (thinkingWasTruncated) {
                                    stringResource(R.string.chat_ai_reasoning_truncated)
                                } else {
                                    stringResource(R.string.chat_ai_reasoning)
                                },
                                icon = Icons.Filled.Psychology,
                                content = thinkingContent,
                                accent = true
                            )
                        }
                        if (argumentRows.isNotEmpty()) {
                            StepArgumentSection(argumentRows)
                        }
                        if (!argumentsJson.isNullOrBlank()) {
                            StepDetailSection(
                                label = stringResource(R.string.chat_step_arguments),
                                icon = Icons.Filled.Key,
                                content = argumentsJson,
                                isCode = true
                            )
                        }
                        if (!fullResultJson.isNullOrBlank()) {
                            StepResultSection(
                                resultText = fullResultJson,
                                truncatedNotice = if (toolOutputWasTruncated) {
                                    stringResource(R.string.chat_step_result_truncated)
                                } else {
                                    null
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 工具输入参数区块：按工具定义展示参数名、多语言参数说明与是否必填，
 * 没有参数的工具显示占位文案。
 */
@Composable
private fun StepToolParameterSection(toolId: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Filled.Tune,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.chat_step_tool_params),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(4.dp))
        androidx.compose.material3.Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        ) {
            Column(
                modifier = Modifier.padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                ToolParameterList(toolId)
            }
        }
    }
}

/**
 * 工具调用参数区块：把本次调用实际传入的参数整理成「参数名 → 参数值」列表。
 *
 * 短值同行展示（名称 + 值），长值/多行值换成堆叠排版，避免原来整段 JSON 里
 * 转义字符和嵌套括号让人读不出到底传了什么。
 */
@Composable
private fun StepArgumentSection(rows: List<ToolArgumentRow>) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Filled.Key,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.chat_step_arguments),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(4.dp))
        androidx.compose.material3.Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        ) {
            Column(
                modifier = Modifier.padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                rows.forEach { row ->
                    if (row.fitsInline()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                text = row.name,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = row.value,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1.7f)
                            )
                        }
                    } else {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            if (row.name.isNotBlank()) {
                                Text(
                                    text = row.name,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(Modifier.height(2.dp))
                            }
                            Text(
                                text = row.value,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 返回结果值的同行展示长度上限：超过（或多行）换为堆叠排版。 */
private const val STEP_RESULT_INLINE_MAX_CHARS = 60

/**
 * 返回结果区块：把返回内容解析成结构化节点树后渲染。
 *
 * 支持：严格 JSON 对象/数组、本地 Agent 的扁平化预览（`{key=value, ...}`）、
 * 字符串值里再嵌一层 JSON 的递归下钻；解析不动的部分按纯文本整段展示。
 */
@Composable
private fun StepResultSection(
    resultText: String,
    truncatedNotice: String?
) {
    val rootNode = remember(resultText) {
        // 解析失败按纯文本展示：详情弹窗的渲染不能因为一段畸形 JSON 直接崩掉进程
        runCatching { parseStepResultNode(resultText) }.getOrElse { error ->
            logStepDetailFailure("结果结构化", error)
            StepResultNode.Text(resultText)
        }
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.chat_step_result),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (!truncatedNotice.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = truncatedNotice,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        androidx.compose.material3.Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        ) {
            Column(
                modifier = Modifier.padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StepResultNodeView(rootNode)
            }
        }
    }
}

/** 结构化结果节点渲染：对象逐键、数组逐项、文本整段。 */
@Composable
private fun StepResultNodeView(node: StepResultNode) {
    when (node) {
        is StepResultNode.Obj -> node.entries.forEach { (name, value) ->
            StepResultEntry(name = name, value = value)
        }
        is StepResultNode.Arr -> node.items.forEachIndexed { index, item ->
            StepResultListItem(index = index + 1, item = item)
        }
        is StepResultNode.Text -> Text(
            text = node.text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

/**
 * 对象单键渲染：键永不换行，键值能否同行由实测总宽决定。
 *
 * 短文本值用 TextMeasurer 分别实测键与值的单行宽度：两者加间距能放进一行就同行
 * （键按实际宽度排、不换行，值占满剩余空间），放不下（键过长 / 值过长）则值换到键的下方。
 * 键在任何布局下都单行展示，超宽时省略号收尾。
 */
@Composable
private fun StepResultEntry(name: String, value: StepResultNode) {
    val inlineText = (value as? StepResultNode.Text)?.text
        ?.takeIf { it.length <= STEP_RESULT_INLINE_MAX_CHARS && !it.contains('\n') }
    if (inlineText == null || name.isBlank()) {
        // 值是多行长文本/嵌套结构，或没有键名：键（如有）单独一行，内容缩进在下方
        Column(modifier = Modifier.fillMaxWidth()) {
            if (name.isNotBlank()) {
                StepResultKeyText(name)
                Spacer(Modifier.height(2.dp))
            }
            StepResultNested(value)
        }
        return
    }
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val keyStyle = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold)
        val valueStyle = MaterialTheme.typography.labelSmall
        val textMeasurer = rememberTextMeasurer()
        val keyWidthPx = remember(name, keyStyle) {
            textMeasurer.measure(
                text = AnnotatedString(name),
                style = keyStyle,
                softWrap = false,
                maxLines = 1
            ).size.width
        }
        val valueWidthPx = remember(inlineText, valueStyle) {
            textMeasurer.measure(
                text = AnnotatedString(inlineText),
                style = valueStyle,
                softWrap = false,
                maxLines = 1
            ).size.width
        }
        val gapPx = with(LocalDensity.current) { 6.dp.toPx() }
        // 键 + 间距 + 值的整体宽度放得下一行才同行；键很长但值很短时同样命中
        if (keyWidthPx + gapPx + valueWidthPx <= constraints.maxWidth) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                StepResultKeyText(name)
                Spacer(Modifier.width(6.dp))
                Text(
                    text = inlineText,
                    style = valueStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
            }
        } else {
            Column(modifier = Modifier.fillMaxWidth()) {
                StepResultKeyText(name)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = inlineText,
                    style = valueStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** 键文本：单行不换行，超宽时省略号收尾。 */
@Composable
private fun StepResultKeyText(name: String, modifier: Modifier = Modifier) {
    Text(
        text = name,
        style = MaterialTheme.typography.bodySmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
        softWrap = false,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

/** 数组单项渲染：短文本带序号同行展示，复杂结构序号在上、内容缩进。 */
@Composable
private fun StepResultListItem(index: Int, item: StepResultNode) {
    val inlineText = (item as? StepResultNode.Text)?.text
    if (inlineText != null &&
        inlineText.length <= STEP_RESULT_INLINE_MAX_CHARS && !inlineText.contains('\n')
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top
        ) {
            Text(
                text = "$index.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(22.dp)
            )
            Text(
                text = inlineText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
        }
    } else {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "$index.",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(2.dp))
            StepResultNested(item)
        }
    }
}

/** 嵌套值渲染：左侧竖线标识层级，内容递归渲染，逐层自然缩进。 */
@Composable
private fun StepResultNested(value: StepResultNode) {
    val guideColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                val x = 1.dp.toPx()
                drawLine(
                    color = guideColor,
                    start = Offset(x, 0f),
                    end = Offset(x, size.height),
                    strokeWidth = 2.dp.toPx()
                )
            }
            .padding(start = 10.dp)
    ) {
        StepResultNodeView(value)
    }
}

@Composable
private fun SubagentTextDisclosure(cardId: String, title: String, text: String) {
    var sectionExpanded by remember(cardId, title) { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable { sectionExpanded = !sectionExpanded }
                .padding(horizontal = 8.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = if (sectionExpanded) Icons.Filled.KeyboardArrowUp
                else Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
        if (sectionExpanded) {
            MarkdownText(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                chatMode = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 8.dp, bottom = 8.dp)
            )
        }
    }
}

/** 步骤详情区块：Icon + 标题 + 内容（普通/代码块/强调样式）。 */
@Composable
private fun StepDetailSection(
    label: String,
    content: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    isCode: Boolean = false,
    accent: Boolean = false,
    notice: String? = null
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (accent) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (accent) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (!notice.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = notice,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        androidx.compose.material3.Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        ) {
            Text(
                text = content,
                style = if (isCode) MaterialTheme.typography.bodySmall
                else MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(8.dp)
            )
        }
    }
}

/** 兼容旧进度卡：早期版本只在结果预览文本中保留 truncated=true。 */
private fun fullResultIndicatesTruncation(fullResult: Any?): Boolean {
    return when (fullResult) {
        is Map<*, *> -> fullResult.entries.any { (key, value) ->
            key?.toString()?.equals("truncated", ignoreCase = true) == true &&
                when (value) {
                    is Boolean -> value
                    is String -> value.equals("true", ignoreCase = true)
                    is Number -> value.toInt() == 1
                    else -> false
                }
        }
        is String -> Regex("\\btruncated\\s*[=:]\\s*true\\b", RegexOption.IGNORE_CASE)
            .containsMatchIn(fullResult)
        else -> false
    }
}

/**
 * Hook 触发通知卡片：磨砂玻璃风格 + 琥珀描边，仿"成就解锁"提示。
 *
 * 设计参考原仓库 web 端 `.hook-notif-card`：
 * - 36dp 渐变图标（琥珀 → 橙）+ 主消息文本 + 副事件标签 + 关闭按钮
 * - 半透明背景 + 琥珀色描边 + 柔和阴影
 * - 整体宽度自适应，最大 380dp
 *
 * @param notification 通知数据（displayMessage 为主文案，hookName/eventType 为副文案）
 * @param onDismiss 用户点击关闭按钮回调
 */
@Composable
private fun HookNotificationCard(
    notification: com.nekobot.app.data.remote.HookNotification,
    onDismiss: () -> Unit
) {
    // 状态色：success=琥珀，partial=橙，failed=红
    val accentColor = when (notification.status.lowercase()) {
        "failed" -> Color(0xFFEF4444)
        "partial" -> Color(0xFFF97316)
        else -> Color(0xFFF59E0B)
    }
    val accentColorLight = Color(0xFFFBBF24)

    val titleText = stringResource(R.string.chat_hook_notif_title)
    val mainText = notification.displayMessage.ifBlank { notification.hookName.ifBlank { titleText } }
    val eventText = buildString {
        if (notification.hookName.isNotBlank()) append(notification.hookName)
        if (notification.eventType.isNotBlank()) {
            if (isNotEmpty()) append(" · ")
            append(notification.eventType)
        }
        if (isEmpty()) append(stringResource(R.string.chat_hook_notif_event_label))
    }

    Box(
        modifier = Modifier
            .widthIn(max = 380.dp)
            .fillMaxWidth()
            .shadow(
                elevation = 8.dp,
                shape = RoundedCornerShape(14.dp),
                ambientColor = accentColor.copy(alpha = 0.18f),
                spotColor = accentColor.copy(alpha = 0.25f)
            )
            .background(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.88f),
                shape = RoundedCornerShape(14.dp)
            )
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        accentColor.copy(alpha = 0.55f),
                        accentColor.copy(alpha = 0.12f)
                    )
                ),
                shape = RoundedCornerShape(14.dp)
            )
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 图标徽章：渐变琥珀 → 橙
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(
                        brush = Brush.linearGradient(
                            colors = listOf(accentColor, accentColorLight)
                        ),
                        shape = RoundedCornerShape(10.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.AutoAwesome,
                    contentDescription = titleText,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            // 正文：主消息 + 副事件标签
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = mainText,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (eventText.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = eventText,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            // 关闭按钮
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.chat_hook_notif_close),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

/** 格式化 JSON 字符串（任意对象转 pretty JSON）。 */
/**
 * 剥离文本中的 emoji 字符与常见 emoji 前缀（如 "🔄 AI 正在处理..." → "AI 正在处理..."）。
 *
 * 后端 progress_card.py 的 STEP_CONFIG 使用 emoji 图标（🤔💭🧠🔧🖼️📄📤📚✅），
 * content 字段也含 emoji 前缀（🔄/✅）。Android 端已改用 Material Icon 渲染，
 * 文本字段需剥离 emoji，避免与 Icon 并列显示。
 */
private fun String.stripEmoji(): String {
    if (isBlank()) return this
    // BMP 内符号区间 + 所有补充平面字符（代理对，覆盖 emoji 主平面 U+1F000-U+1FAFF 等）
    val emojiRegex = Regex(
        "[" +
        "\u2600-\u27BF" +     // 杂项符号与装饰符号（✅✨ etc.）
        "\u2B00-\u2BFF" +     // 其他符号（⬆ etc.）
        "\uFE00-\uFE0F" +     // variation selector
        "\u200D" +            // ZWJ
        "\u20E3" +            // combining enclosing keycap
        "]|" +
        "[\uD800-\uDBFF][\uDC00-\uDFFF]"  // 所有代理对（补充平面字符，含所有 emoji）
    )
    var stripped = emojiRegex.replace(this, "")
    // 折叠多余空格与首尾空白，处理 "AI 正在处理... (1/150)" 前缀被剥离后的残余空格
    stripped = stripped.replace(Regex("\\s{2,}"), " ").trim()
    return stripped
}

/**
 * 背景设定卡片：固定在聊天列表顶部，可折叠展示会话绑定角色卡的「背景设定」(scenario)。
 * 折叠时仅显示标题与首行预览，展开后用 MarkdownText（非 chatMode）渲染完整内容。
 */
@Composable
private fun BackgroundSettingCard(content: String?) {
    if (content.isNullOrBlank()) return
    var expanded by remember { mutableStateOf(false) }
    // 预览取首个非空行，截断到 60 字符
    val preview = remember(content) {
        content.lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.take(60).orEmpty()
    }
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                // 不显示点击水波纹：卡片扁宽，圆形水波纹被圆角裁剪后会变成一块椭圆阴影
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { expanded = !expanded }
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.AutoMirrored.Outlined.MenuBook,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.chat_background_setting),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (!expanded && preview.isNotEmpty()) {
                        Text(
                            text = preview,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Icon(
                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) stringResource(R.string.chat_collapse) else stringResource(R.string.chat_expand),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(modifier = Modifier.padding(top = 10.dp)) {
                    androidx.compose.material3.HorizontalDivider(
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                        thickness = 1.dp
                    )
                    Spacer(Modifier.height(10.dp))
                    MarkdownText(
                        text = content,
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        chatMode = false
                    )
                }
            }
        }
    }
}

/** AI 思考中状态：AI 气泡内的打字圆点动画（等待第一个流式 chunk）。 */
@Composable
private fun ThinkingIndicator(
    portraitUrl: String? = null,
    showAiAvatar: Boolean = true,
    fillAiWidth: Boolean = false,
    fallbackIcon: androidx.compose.ui.graphics.vector.ImageVector = Icons.Outlined.SmartToy
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.Top
    ) {
        if (showAiAvatar) {
            ChatAvatar(portraitUrl = portraitUrl, size = 34.dp, ring = true, fallbackIcon = fallbackIcon)
            Spacer(Modifier.width(8.dp))
        }
        val shape = RoundedCornerShape(
            topStart = 20.dp,
            topEnd = 20.dp,
            bottomStart = 6.dp,
            bottomEnd = 20.dp
        )
        Box(
            modifier = Modifier
                .then(if (fillAiWidth) Modifier.fillMaxWidth() else Modifier)
                .background(color = aiBubbleContainerColor(), shape = shape)
                .border(1.dp, aiBubbleBorderColor(), shape)
                .padding(horizontal = 16.dp, vertical = 13.dp)
        ) {
            TypingDots()
        }
    }
}

/** 打字圆点：三个圆点错峰呼吸，用于思考占位与流式输出提示。 */
@Composable
private fun TypingDots(
    modifier: Modifier = Modifier,
    dotColor: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    val transition = rememberInfiniteTransition(label = "typing_dots")
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(3) { index ->
            val alpha by transition.animateFloat(
                initialValue = 0.25f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(700),
                    repeatMode = RepeatMode.Reverse,
                    initialStartOffset = StartOffset(index * 180)
                ),
                label = "dot_alpha_$index"
            )
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor.copy(alpha = alpha))
            )
        }
    }
}

/** 定向重抽 / 续写进行中：圆点动画 + 对应状态文案，提示目标气泡仍在生成。 */
@Composable
private fun RoleplayInPlaceLoadingIndicator(
    kind: RoleplayInPlaceKind,
    modifier: Modifier = Modifier
) {
    val label = stringResource(
        when (kind) {
            RoleplayInPlaceKind.REROLL -> R.string.rp_rerolling
            RoleplayInPlaceKind.CONTINUATION -> R.string.rp_continuing
        }
    )
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TypingDots()
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** 角色头像：圆形立绘，可带主题色光环；加载中/失败时显示指定的回退图标。 */
@Composable
private fun ChatAvatar(
    portraitUrl: String?,
    size: androidx.compose.ui.unit.Dp,
    ring: Boolean = false,
    fallbackIcon: androidx.compose.ui.graphics.vector.ImageVector = Icons.Outlined.SmartToy,
    fallbackPainter: androidx.compose.ui.graphics.painter.Painter? = null,
    fallbackName: String? = null
) {
    val companionName = LocalCompanionChatName.current
    val avatarShape = if (companionName != null) RoundedCornerShape(8.dp) else CircleShape
    val resolved = resolveAvatarUrl(portraitUrl)
    Box(
        modifier = Modifier
            .size(size)
            .then(
                if (ring) Modifier.border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                    shape = CircleShape
                ) else Modifier
            )
            .padding(if (ring) 2.dp else 0.dp)
            .clip(avatarShape)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
        contentAlignment = Alignment.Center
    ) {
        val fallback: @Composable () -> Unit = {
            if (companionName != null) {
                Text((fallbackName ?: companionName).trim().take(1),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium,
                    color = companionChatPalette().accent)
            } else if (fallbackPainter != null) {
                Icon(
                    painter = fallbackPainter,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(size * 0.55f)
                )
            } else {
                Icon(
                    fallbackIcon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(size * 0.55f)
                )
            }
        }
        if (companionName != null) {
            com.nekobot.app.ui.components.CharacterAvatarPhoto(portraitUrl, LocalCompanionAvatarFallback.current,
                fallbackName ?: companionName, Modifier.fillMaxSize())
        } else if (!resolved.isNullOrBlank()) {
            SubcomposeAsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(resolved)
                    .crossfade(true)
                    .build(),
                contentDescription = stringResource(R.string.chat_character_portrait),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                loading = { fallback() },
                error = { fallback() }
            )
        } else {
            fallback()
        }
    }
}

/** 日期分隔条：居中胶囊样式，在跨天消息之间插入。 */
@Composable
private fun AgentContextCompressionDivider(inProgress: Boolean) {
    InlineNoticeDivider(
        text = stringResource(
            if (inProgress) R.string.chat_agent_context_compressing
            else R.string.chat_agent_context_compressed
        ),
        icon = Icons.Filled.Compress,
        running = inProgress
    )
}

/**
 * 会话内联提示的统一渲染：居中胶囊分隔条（图标/转圈 + 文案）。
 *
 * 新增提示类型时在此补一个 `when` 分支即可（sealed 约束会强制补齐），
 * 锚定位置与外观自动与其他提示保持一致。
 */
@Composable
private fun ChatInlineNoticeDivider(notice: ChatInlineNotice, onDismissMemoryFailure: () -> Unit = {}) {
    when (notice) {
        is CompanionMemoryFailureUiState -> CompanionMemoryFailurePill(
            onOpen = LocalOpenCompanionMemory.current,
            onDismiss = onDismissMemoryFailure
        )
        is ContextCompressionUiState -> InlineNoticeDivider(
            text = stringResource(
                if (notice.memorySummarizing) R.string.memory_v2_summarizing
                else if (notice.running) R.string.chat_agent_context_compressing
                else R.string.chat_agent_context_compressed
            ),
            icon = Icons.Filled.Compress,
            running = notice.running
        )
        is AutoSkillUiState -> InlineNoticeDivider(
            text = when {
                notice.running -> stringResource(R.string.chat_auto_skill_running)
                notice.created -> stringResource(R.string.chat_auto_skill_created, notice.skillName)
                else -> stringResource(R.string.chat_auto_skill_updated, notice.skillName)
            },
            icon = Icons.Filled.AutoAwesome,
            running = notice.running
        )
        is AutoMemoryUiState -> InlineNoticeDivider(
            text = if (notice.running) {
                stringResource(R.string.chat_auto_memory_running)
            } else {
                stringResource(R.string.chat_auto_memory_done, notice.changedItems)
            },
            icon = Icons.Filled.Psychology,
            running = notice.running
        )
    }
}

/** 记忆整理失败：与角色正文对齐，窄屏允许换行，保留查看和关闭。 */
@Composable
private fun CompanionMemoryFailurePill(onOpen: (() -> Unit)?, onDismiss: () -> Unit) {
    val dark = companionChatPalette().background.luminance() < 0.5f
    val amberBg = Color(if (dark) 0xFF3D3423 else 0xFFFFF5DE)
    val amberFg = Color(if (dark) 0xFFEBCB8D else 0xFF9E6517)
    Box(Modifier.fillMaxWidth().padding(start = 44.dp, top = 4.dp, bottom = 4.dp)) {
        androidx.compose.material3.Surface(
            shape = RoundedCornerShape(12.dp),
            color = amberBg,
            modifier = Modifier.fillMaxWidth().testTag("companion-memory-failure-notice")
        ) {
            Row(
                Modifier.padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(androidx.compose.material.icons.Icons.Outlined.WarningAmber, null,
                    tint = amberFg, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.chat_companion_memory_failed),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium, color = amberFg)
                if (onOpen != null) {
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.chat_companion_memory_failed_view),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(4.dp))
                            .clickable(onClick = onOpen).padding(horizontal = 4.dp, vertical = 12.dp))
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(40.dp)) {
                    Icon(androidx.compose.material.icons.Icons.Filled.Close,
                        stringResource(R.string.chat_companion_memory_failed_dismiss),
                        tint = amberFg.copy(alpha = 0.7f), modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}

/** 内联提示条的统一外观：左右分隔线 + 图标/转圈 + 简短文案。 */
@Composable
private fun InlineNoticeDivider(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    running: Boolean = false
) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.62f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = color.copy(alpha = 0.38f)
        )
        Spacer(Modifier.width(10.dp))
        if (running) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 1.5.dp,
                color = color
            )
        } else {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = color
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color
        )
        Spacer(Modifier.width(10.dp))
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = color.copy(alpha = 0.38f)
        )
    }
}

@Composable
private fun DateSeparatorChip(label: String) {    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                .padding(horizontal = 12.dp, vertical = 4.dp)
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** 提取消息时间所属的日期键（yyyy-MM-dd，按手机时区），无法解析返回 null。 */
private fun dayKey(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    val s = raw.trim()
    return try {
        when {
            // 纯数字时间戳（秒/毫秒）
            s.matches(Regex("^\\d{10,13}$")) -> {
                val ms = if (s.length == 10) s.toLong() * 1000 else s.toLong()
                java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
                    .format(java.util.Date(ms))
            }
            // ISO 8601 带时区标识（Z 或 +HH:MM[:SS]）：按手机时区转换日期
            s.contains('T') && (s.endsWith('Z') || s.contains(Regex("[+\\-]\\d{2}:?\\d{2}"))) -> {
                val instant = parseIsoInstant(s) ?: return null
                java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
                    .format(java.util.Date(instant.toEpochMilli()))
            }
            // ISO 或 “日期 时间” 格式（无时区标识）：取前 10 位日期（视为本地时区）
            s.length >= 10 && s.substring(0, 10).matches(Regex("\\d{4}-\\d{2}-\\d{2}")) ->
                s.substring(0, 10)
            else -> null
        }
    } catch (e: Exception) {
        null
    }
}

/** 把日期键（yyyy-MM-dd）转为本地化分隔标签：今天 / 昨天 / M月d日 / yyyy年M月d日。 */
private fun dayLabel(day: String): String {
    return try {
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
        val date = fmt.parse(day) ?: return day
        val now = java.util.Calendar.getInstance()
        if (day == fmt.format(now.time)) return ServiceContainer.getString(R.string.chat_today)
        now.add(java.util.Calendar.DAY_OF_YEAR, -1)
        if (day == fmt.format(now.time)) return ServiceContainer.getString(R.string.chat_yesterday)
        val cal = java.util.Calendar.getInstance().apply { time = date }
        val year = cal.get(java.util.Calendar.YEAR)
        val month = cal.get(java.util.Calendar.MONTH) + 1
        val dom = cal.get(java.util.Calendar.DAY_OF_MONTH)
        if (year == java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)) {
            ServiceContainer.localizedContext?.getString(R.string.chat_month_day, month, dom) ?: day
        } else {
            ServiceContainer.localizedContext?.getString(R.string.chat_year_month_day, year, month, dom) ?: day
        }
    } catch (e: Exception) {
        day
    }
}

/** 剧情选项生成中骨架动画。 */
@Composable
private fun PlotChoicesSkeleton() {
    val transition = rememberInfiniteTransition(label = "plot_skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.3f,
        targetValue = 0.7f,
        animationSpec = infiniteRepeatable(animation = tween(800), repeatMode = RepeatMode.Reverse),
        label = "plot_alpha"
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            repeat(3) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha))
                )
            }
        }
    }
}

/**
 * 剧情选项栏：在输入框上方展示最多 3 个剧情选项卡片，可点击选择、重新生成、隐藏/显示。
 */
@Composable
private fun PlotChoicesBar(
    choices: List<PlotChoice>,
    pendingChoiceId: String?,
    onSelect: (PlotChoice) -> Unit,
    onRegenerate: () -> Unit,
    enabled: Boolean = true,
    layoutMode: ChatInputLayoutMode,
    inputVisible: Boolean,
    panelExpanded: Boolean,
    sending: Boolean,
    onToggleInput: () -> Unit,
    onTogglePanel: () -> Unit,
    onToggleLayout: () -> Unit,
    onStop: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        PlotChoicesHeader(
            title = stringResource(R.string.chat_plot_choices),
            layoutMode = layoutMode,
            inputVisible = inputVisible,
            panelExpanded = panelExpanded,
            sending = sending,
            refreshEnabled = enabled,
            onToggleInput = onToggleInput,
            onTogglePanel = onTogglePanel,
            onToggleLayout = onToggleLayout,
            onRegenerate = onRegenerate,
            onStop = onStop
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            choices.forEach { choice ->
                val levelColor = when (choice.level) {
                    "turning_point" -> Color(0xFFFF6B6B)
                    "important" -> Color(0xFFFFB347)
                    else -> MaterialTheme.colorScheme.primary
                }
                GlassCard(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(enabled = enabled) { onSelect(choice) },
                    cornerRadius = 12,
                    containerColor = if (choice.id == pendingChoiceId || choice.selected) {
                        levelColor.copy(alpha = 0.15f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        horizontal = 8.dp,
                        vertical = 6.dp
                    )
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(levelColor)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = when (choice.level) {
                                "turning_point" -> stringResource(R.string.chat_plot_turning)
                                "important" -> stringResource(R.string.chat_plot_important)
                                else -> stringResource(R.string.chat_plot_normal)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = levelColor,
                            fontSize = androidx.compose.ui.unit.TextUnit(9f, androidx.compose.ui.unit.TextUnitType.Sp)
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = choice.title.ifBlank { stringResource(R.string.chat_plot_choice) },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun PlotChoicesHeader(
    title: String,
    layoutMode: ChatInputLayoutMode,
    inputVisible: Boolean,
    panelExpanded: Boolean,
    sending: Boolean,
    refreshEnabled: Boolean,
    onToggleInput: () -> Unit,
    onTogglePanel: () -> Unit,
    onToggleLayout: () -> Unit,
    onRegenerate: () -> Unit,
    onStop: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.weight(1f))
        if (layoutMode == ChatInputLayoutMode.MERGED) {
            IconButton(onClick = onTogglePanel, modifier = Modifier.size(36.dp)) {
                Icon(
                    if (panelExpanded) Icons.Filled.MoreVert else Icons.Filled.Add,
                    contentDescription = if (panelExpanded) stringResource(R.string.chat_collapse_actions) else stringResource(R.string.chat_expand_actions),
                    tint = if (panelExpanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(onClick = onToggleInput, modifier = Modifier.size(36.dp)) {
                Icon(
                    if (inputVisible) Icons.Filled.KeyboardHide else Icons.Filled.Keyboard,
                    contentDescription = if (inputVisible) stringResource(R.string.chat_hide_input) else stringResource(R.string.chat_show_input),
                    tint = if (inputVisible) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        IconButton(onClick = onToggleLayout, modifier = Modifier.size(36.dp)) {
            Icon(
                if (layoutMode == ChatInputLayoutMode.MERGED) Icons.Filled.VerticalSplit else Icons.Filled.ViewAgenda,
                contentDescription = if (layoutMode == ChatInputLayoutMode.MERGED) stringResource(R.string.chat_switch_separated) else stringResource(R.string.chat_switch_merged),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
        if (sending) {
            IconButton(onClick = onStop, modifier = Modifier.size(36.dp)) {
                Icon(
                    Icons.Filled.Stop,
                    contentDescription = stringResource(R.string.chat_stop),
                    tint = Color(0xFFFF6B6B),
                    modifier = Modifier.size(20.dp)
                )
            }
        } else {
            IconButton(onClick = onRegenerate, enabled = refreshEnabled, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.chat_regenerate_group), modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
internal fun AgentRecoveryBar(
    state: AgentRecoveryState,
    onResume: () -> Unit,
    onDiscard: () -> Unit
) {
    val title = when (state.status) {
        "failed" -> stringResource(R.string.chat_agent_run_failed)
        "paused" -> stringResource(R.string.chat_agent_run_paused)
        else -> stringResource(R.string.chat_agent_run_interrupted)
    }
    val detail = when {
        state.mayHaveUncommittedToolEffect -> stringResource(
            R.string.chat_agent_run_tool_uncertain,
            state.lastToolName ?: stringResource(R.string.chat_tool)
        )
        state.canContinueFromCheckpoint -> stringResource(
            R.string.chat_agent_run_checkpoint_detail,
            state.completedToolCalls
        )
        !state.lastError.isNullOrBlank() -> state.lastError.take(180)
        else -> stringResource(R.string.chat_agent_run_retry_detail)
    }
    androidx.compose.material3.Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 1.dp
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(Modifier.height(5.dp))
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDiscard) {
                    Text(stringResource(R.string.chat_agent_run_discard))
                }
                Spacer(Modifier.width(6.dp))
                OutlinedButton(onClick = onResume) {
                    Text(
                        stringResource(
                            if (state.canContinueFromCheckpoint) {
                                R.string.chat_agent_run_continue
                            } else {
                                R.string.chat_agent_run_retry
                            }
                        )
                    )
                }
            }
        }
    }
}

/** 任务列表展开时的最大显示高度（dp），超过后内部垂直滚动。 */
private val AGENT_TODOS_MAX_HEIGHT = 280.dp

/**
 * Agent 会话目标/规格任务横幅：/goal 与 /spec 命令设置的持久状态在输入框上方的可视化展示。
 * 参考 Claude Code 会话内目标横幅与 Kiro 规格状态展示；目标与规格均不存在时不渲染。
 * 同时挂载在 ChatScreen 内置 bottomBar 与 ModernChatScreen 的 customBottomBar 中。
 */
@Composable
internal fun GoalSpecBanner(
    goal: String?,
    spec: com.nekobot.app.data.model.AgentSessionSpec?
) {
    val goalText = goal?.trim().orEmpty()
    if (goalText.isEmpty() && spec == null) return
    androidx.compose.material3.Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 1.dp
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            if (goalText.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.Flag,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.agent_goal_banner_label),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = goalText,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (goalText.isNotEmpty() && spec != null) {
                Spacer(Modifier.height(6.dp))
            }
            if (spec != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.TaskAlt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.agent_spec_banner_label),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = spec.feature,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(
                            if (spec.status == com.nekobot.app.data.model.AgentSessionSpec.STATUS_APPROVED) {
                                R.string.agent_spec_status_approved
                            } else {
                                R.string.agent_spec_status_draft
                            }
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

/**
 * Agent 任务列表面板（输入框上方，可折叠）。
 *
 * 数据由 todo_write 工具全量写入并持久化到会话；设计参考 opencode / Claude Code
 * 的任务列表可视化：头部显示完成进度，折叠时仅显示进行中的任务，展开查看全部。
 * 同时挂载在 ChatScreen 内置 bottomBar 与 ModernChatScreen 的 customBottomBar 中。
 */
@Composable
internal fun AgentTodosPanel(todos: List<AgentTodo>) {
    if (todos.isEmpty()) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    val completedCount = todos.count { it.status == AgentTodo.STATUS_COMPLETED }
    val cancelledCount = todos.count { it.status == AgentTodo.STATUS_CANCELLED }
    val activeCount = todos.size - completedCount - cancelledCount
    val activeTodo = todos.firstOrNull { it.status == AgentTodo.STATUS_IN_PROGRESS }
    val progress = if (todos.isEmpty()) 0f
    else (completedCount + cancelledCount).toFloat() / todos.size
    androidx.compose.material3.Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 1.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize()
        ) {
            // 头部：进度概览 + 折叠开关
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Filled.Checklist,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.agent_todos_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(
                        R.string.agent_todos_progress,
                        completedCount,
                        todos.size
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.weight(1f))
                if (activeTodo != null) {
                    Text(
                        text = activeTodo.content,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(2.2f, fill = false)
                    )
                }
                Spacer(Modifier.width(6.dp))
                Icon(
                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
            // 完成度进度条
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp)),
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            AnimatedVisibility(visible = expanded) {
                // 任务较多时限制高度，超出部分用垂直滚动展示，避免面板撑满整个屏幕。
                Column(
                    modifier = Modifier
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .heightIn(max = AGENT_TODOS_MAX_HEIGHT)
                        .verticalScroll(rememberScrollState())
                ) {
                    todos.forEachIndexed { index, todo ->
                        AgentTodoRow(todo = todo, index = index)
                    }
                    if (activeCount == 0) {
                        Text(
                            text = stringResource(R.string.agent_todos_all_done),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }
        }
    }
}

/** 任务列表单行：状态图标 + 内容（高优先级红点标注，取消项删除线）。 */
@Composable
private fun AgentTodoRow(todo: AgentTodo, index: Int) {
    val contentColor = when (todo.status) {
        AgentTodo.STATUS_COMPLETED -> MaterialTheme.colorScheme.onSurfaceVariant
        AgentTodo.STATUS_CANCELLED -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        else -> MaterialTheme.colorScheme.onSurface
    }
    val decoration = when (todo.status) {
        AgentTodo.STATUS_COMPLETED -> TextDecoration.LineThrough
        AgentTodo.STATUS_CANCELLED -> TextDecoration.LineThrough
        else -> TextDecoration.None
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(20.dp),
            contentAlignment = Alignment.Center
        ) {
            when (todo.status) {
                AgentTodo.STATUS_COMPLETED -> Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                AgentTodo.STATUS_IN_PROGRESS -> CircularProgressIndicator(
                    modifier = Modifier.size(15.dp),
                    strokeWidth = 2.dp
                )
                AgentTodo.STATUS_CANCELLED -> Icon(
                    Icons.Filled.RemoveCircleOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.size(18.dp)
                )
                else -> Icon(
                    Icons.Outlined.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
        Spacer(Modifier.width(9.dp))
        Text(
            text = todo.content,
            style = MaterialTheme.typography.bodySmall,
            color = contentColor,
            textDecoration = decoration,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (todo.priority == AgentTodo.PRIORITY_HIGH && todo.status != AgentTodo.STATUS_COMPLETED) {
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFFF6B6B))
            )
        }
    }
}

/**
 * 底部输入栏：模仿 webui，左侧 + 按钮点击展开上下文数据与操作按钮面板。
 * - 输入框居中，支持多行
 * - 右侧发送/停止按钮
 * - 展开面板含消息数、字符数、估算 token，以及 滚动到底部 / 我的信息 / 清空 / 压缩 操作
 */
@Composable
private fun ChatInputBar(
    input: String,
    onInputChange: (String) -> Unit,
    sending: Boolean,
    messageCount: Int,
    plotChoices: List<PlotChoice> = emptyList(),
    plotChoicesLoading: Boolean = false,
    pendingPlotChoiceId: String? = null,
    layoutMode: ChatInputLayoutMode = ChatInputLayoutMode.MERGED,
    onLayoutModeChange: (ChatInputLayoutMode) -> Unit = {},
    onSelectPlotChoice: (PlotChoice) -> Unit = {},
    onRegeneratePlotChoices: () -> Unit = {},
    onScrollToBottom: () -> Unit = {},
    onShowMyMessages: () -> Unit = {},
    onSend: () -> Unit,
    onStop: () -> Unit,
    onClear: () -> Unit,
    onCompress: () -> Unit,
    /** 上下文压缩进行中：压缩按钮切换为进行中样式。 */
    compressing: Boolean = false,
    allowCompression: Boolean = true,
    onSendFile: () -> Unit = {},
    onUploadToWorkspace: () -> Unit = {},
    onOpenWorkspace: () -> Unit = {},
    onVoiceInput: () -> Unit = {},
    onShowFavorites: () -> Unit = {},
    onShowSearch: () -> Unit = {},
    fileBusy: Boolean = false
) {
    var panelExpanded by rememberSaveable { mutableStateOf(false) }
    var inputExpanded by rememberSaveable { mutableStateOf(false) }
    // 命令胶囊：/goal、/spec 前缀显示为彩色胶囊（备用输入栏与 ModernChatComposer 保持一致）
    val commandCapsule = remember(input) { matchCommandCapsule(input) }
    val hasPlotSurface = plotChoicesLoading || plotChoices.isNotEmpty()
    val inputVisible = shouldShowChatInput(
        layoutMode = layoutMode,
        inputExpanded = inputExpanded,
        hasPlotSurface = hasPlotSurface,
        hasDraft = input.isNotBlank()
    )
    val toggleInput = {
        if (input.isBlank()) inputExpanded = !inputVisible
    }
    val toggleLayout = {
        onLayoutModeChange(
            if (layoutMode == ChatInputLayoutMode.MERGED) ChatInputLayoutMode.SEPARATE
            else ChatInputLayoutMode.MERGED
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .navigationBarsPadding()
            .imePadding()
    ) {
        // 剧情模式选项（输入框上方，最多展示 3 个）
        if (plotChoicesLoading) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                PlotChoicesHeader(
                    title = stringResource(R.string.chat_plot_choices_loading),
                    layoutMode = layoutMode,
                    inputVisible = inputVisible,
                    panelExpanded = panelExpanded,
                    sending = sending,
                    refreshEnabled = false,
                    onToggleInput = toggleInput,
                    onTogglePanel = { panelExpanded = !panelExpanded },
                    onToggleLayout = toggleLayout,
                    onRegenerate = onRegeneratePlotChoices,
                    onStop = onStop
                )
            }
            PlotChoicesSkeleton()
        } else if (plotChoices.isNotEmpty()) {
            PlotChoicesBar(
                choices = plotChoices.take(3),
                pendingChoiceId = pendingPlotChoiceId,
                onSelect = {
                    inputExpanded = true
                    onSelectPlotChoice(it)
                },
                onRegenerate = onRegeneratePlotChoices,
                enabled = !sending,
                layoutMode = layoutMode,
                inputVisible = inputVisible,
                panelExpanded = panelExpanded,
                sending = sending,
                onToggleInput = toggleInput,
                onTogglePanel = { panelExpanded = !panelExpanded },
                onToggleLayout = toggleLayout,
                onStop = onStop
            )
        }
        // 展开面板（向上展开）
        AnimatedVisibility(visible = panelExpanded) {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                cornerRadius = 14
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    // 上下文数据
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.chat_context), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        Text(stringResource(R.string.chat_context_count, messageCount), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(10.dp))
                    // 操作按钮网格（每行 2 个，按钮更大）
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionChip(
                            icon = Icons.Filled.KeyboardDoubleArrowDown,
                            label = stringResource(R.string.chat_scroll_to_bottom),
                            enabled = messageCount > 0,
                            onClick = onScrollToBottom,
                            modifier = Modifier.weight(1f)
                        )
                        ActionChip(
                            icon = Icons.Outlined.AccountTree,
                            label = stringResource(R.string.chat_my_messages),
                            enabled = messageCount > 0,
                            onClick = onShowMyMessages,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (allowCompression) ActionChip(
                            icon = Icons.Filled.Compress,
                            label = stringResource(
                                if (compressing) R.string.chat_compressing else R.string.chat_compress_context
                            ),
                            enabled = !sending && !compressing,
                            loading = compressing,
                            onClick = onCompress,
                            modifier = Modifier.weight(1f)
                        )
                        ActionChip(
                            icon = Icons.Filled.CleaningServices,
                            label = stringResource(R.string.chat_clear_messages),
                            enabled = !sending,
                            onClick = onClear,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    // 工作区操作：发送文件 / 上传到工作区
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionChip(
                            icon = Icons.Filled.AttachFile,
                            label = stringResource(R.string.chat_send_file),
                            enabled = !fileBusy,
                            onClick = onSendFile,
                            modifier = Modifier.weight(1f)
                        )
                        ActionChip(
                            icon = Icons.Filled.CloudUpload,
                            label = stringResource(R.string.chat_upload_workspace),
                            enabled = !fileBusy,
                            onClick = onUploadToWorkspace,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    // 查看工作区（整行）
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionChip(
                            icon = Icons.Filled.Folder,
                            label = stringResource(R.string.chat_view_workspace),
                            enabled = true,
                            onClick = onOpenWorkspace,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    // 收藏夹 & 搜索对话
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionChip(
                            icon = Icons.Filled.Star,
                            label = stringResource(R.string.chat_favorites),
                            enabled = true,
                            onClick = onShowFavorites,
                            modifier = Modifier.weight(1f)
                        )
                        ActionChip(
                            icon = Icons.Filled.Search,
                            label = stringResource(R.string.chat_search_dialog),
                            enabled = messageCount > 0,
                            onClick = onShowSearch,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        AnimatedVisibility(visible = inputVisible) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 左侧 + 按钮：展开/收起面板
                    IconButton(
                        onClick = { panelExpanded = !panelExpanded },
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(if (panelExpanded) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Icon(
                            if (panelExpanded) Icons.Filled.MoreVert else Icons.Filled.Add,
                            contentDescription = stringResource(R.string.chat_more_actions),
                            tint = if (panelExpanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(
                        value = input,
                        onValueChange = onInputChange,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp, max = 140.dp),
                        placeholder = { Text(if (sending) stringResource(R.string.chat_ai_thinking) else stringResource(R.string.chat_input_placeholder)) },
                        enabled = !sending,
                        maxLines = 5,
                        shape = RoundedCornerShape(24.dp),
                        visualTransformation = commandCapsuleVisualTransformation(),
                        prefix = {
                            if (commandCapsule != null) {
                                CommandCapsuleChip(kind = commandCapsule.kind)
                                Spacer(Modifier.width(6.dp))
                            }
                        }
                    )
                    Spacer(Modifier.width(8.dp))
                    val showSend = sending || input.isNotBlank()
                    val primaryAction: () -> Unit = when {
                        sending -> onStop
                        input.isNotBlank() -> {{ inputExpanded = false; onSend() }}
                        else -> onVoiceInput
                    }
                    IconButton(
                        onClick = primaryAction,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(
                                if (sending) Color(0xFFFF6B6B)
                                else if (showSend) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceVariant
                            )
                    ) {
                        if (sending) {
                            Icon(Icons.Filled.Stop, contentDescription = stringResource(R.string.chat_stop), tint = Color.White, modifier = Modifier.size(22.dp))
                        } else if (input.isNotBlank()) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.chat_send), tint = Color.White, modifier = Modifier.size(22.dp))
                        } else {
                            Icon(Icons.Filled.Mic, contentDescription = stringResource(R.string.chat_voice_input), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
                        }
                    }
                }
            }
        }
    }
}

/** 操作胶囊按钮：图标 + 文案（2 列布局用，按钮更大）。 */
@Composable
private fun ActionChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** 进行中：图标换成进度圈并保持常规配色，点击被忽略。 */
    loading: Boolean = false
) {
    val active = enabled || loading
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .clickable(enabled = enabled && !loading, onClick = onClick)
            .padding(vertical = 14.dp, horizontal = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.primary
            )
        } else {
            Icon(icon, contentDescription = null, tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 从 Uri 读取文件名与字节数组，用于上传到工作区。 */
private fun readUriFile(context: android.content.Context, uri: android.net.Uri): Pair<String, ByteArray>? {
    return try {
        val name = queryFileName(context, uri) ?: "file"
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        name to bytes
    } catch (e: Exception) {
        null
    }
}

private fun queryFileName(context: android.content.Context, uri: android.net.Uri): String? {
    return try {
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) c.getString(idx) else uri.lastPathSegment
        }
    } catch (e: Exception) {
        uri.lastPathSegment
    }
}

private fun guessMime(name: String): String {
    val ext = name.substringAfterLast('.', "").lowercase()
    return when (ext) {
        "txt" -> "text/plain"
        "json" -> "application/json"
        "xml" -> "application/xml"
        "html", "htm" -> "text/html"
        "pdf" -> "application/pdf"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "mp4" -> "video/mp4"
        "mp3" -> "audio/mpeg"
        else -> "application/octet-stream"
    }
}

internal fun isAutoGeneratedTitlePending(name: String?): Boolean {
    val normalized = name?.trim().orEmpty()
    if (normalized.isEmpty()) return true
    val defaultPrefixes = listOf(
        "新会话", "新对话", "Web 会话", "Agent 会话", "群聊",
        "New session", "New conversation", "Web session", "Agent chat", "Group chat",
        "新しい会話", "新規会話", "エージェント会話", "グループ会話",
        "새 대화", "새 세션", "에이전트 대화", "그룹 대화"
    )
    return defaultPrefixes.any { normalized.startsWith(it, ignoreCase = true) } ||
        normalized.endsWith("的对话")
}

internal fun buildChatMessageContent(
    text: String,
    attachments: List<Map<String, Any>>
): String {
    val normalizedText = text.trim()
    val fileReferences = attachments
        .mapNotNull { attachment ->
            ((attachment["name"] as? String) ?: (attachment["filename"] as? String))
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        }
        .distinct()
        .map { name -> "[File: $name]" }
        .filterNot(normalizedText::contains)
    return buildList {
        normalizedText.takeIf { it.isNotEmpty() }?.let(::add)
        addAll(fileReferences)
    }.joinToString("\n")
}

/**
 * 判断消息是否为排队消息“立即发送”的乐观气泡（等待注入/直发期间显示）。
 */
internal fun isUrgentBubbleId(id: String?): Boolean =
    id?.startsWith(ChatViewModel.URGENT_BUBBLE_PREFIX) == true

/**
 * 将排队消息“立即发送”的乐观气泡插入消息流。
 *
 * 放在当前 AI 处理进度卡片（最后一条带进度卡片的用户消息）的下方，
 * 保持发送的先后顺序（后发送的排在旧消息之下），同时仍在 AI 输出之前，
 * 多条插队消息按 FIFO 依次排列在已有插队气泡之后；不存在进度卡片时
 * 回退到最后一条用户消息之后。避免追加到列表末尾而出现在 AI 输出之下，
 * 形成多余的“第二个进度卡片”。
 */
internal fun insertUrgentBubble(
    messages: List<Message>,
    bubble: Message
): List<Message> {
    if (messages.isEmpty()) return listOf(bubble)
    // 已有插队气泡的最后一个（保持 FIFO 顺序：先插队在上方）
    val lastUrgentIndex = messages.indexOfLast { isUrgentBubbleId(it.id) }
    // 当前处理中的进度卡片所在用户消息：插队消息渲染在其下方（其 item 内渲染进度卡片）
    val latestCardIndex = messages.indexOfLast {
        it.isUser && !it.thinkingCards.isNullOrEmpty()
    }
    val insertIndex = when {
        lastUrgentIndex >= 0 -> lastUrgentIndex + 1
        latestCardIndex >= 0 -> latestCardIndex + 1
        else -> messages.indexOfLast { it.isUser } + 1
    }
    return messages.toMutableList().apply {
        add(insertIndex.coerceIn(0, size), bubble)
    }
}

/**
 * 将实时进度卡片挂到父用户消息。
 *
 * 本地发送先插入没有数据库 id 的乐观用户消息，因此按 parentMessageId 找不到时，
 * 回退到最后一条用户消息；同一卡片的后续百分比更新会原位替换。
 * 回退时跳过排队“立即发送”的乐观气泡，避免新进度卡片挂到插队消息下
 * 形成与原有进度卡片并存的“第二个进度卡片”。
 */
internal fun attachThinkingCardToMessages(
    messages: List<Message>,
    card: ThinkingCard
): List<Message> {
    val parentIndex = card.parentMessageId?.let { parentId ->
        messages.indexOfFirst { it.id == parentId && it.isUser }
    } ?: -1
    val targetIndex = if (parentIndex >= 0) {
        parentIndex
    } else {
        messages.indexOfLast { it.isUser && !isUrgentBubbleId(it.id) }
    }
    if (targetIndex < 0) return messages

    val parent = messages[targetIndex]
    val existing = parent.thinkingCards.orEmpty()
    val updated = if (existing.any { it.id == card.id }) {
        existing.map { if (it.id == card.id) card else it }
    } else {
        existing + card
    }
    return messages.toMutableList().apply {
        set(targetIndex, parent.copy(thinkingCards = updated))
    }
}

/**
 * 聊天列表 key 不得调用整条 Message.hashCode()：Agent 用户消息会携带完整思考卡和工具结果，
 * 递归计算嵌套对象既昂贵，也可能在退出重进时触发异常。
 *
 * 持久化消息只使用数据库 ID（不含下标）：向上分页会在列表头部插入更早消息，
 * key 必须稳定，LazyColumn 才能把滚动位置锚定在用户当前阅读的消息上而不是跳到新页开头。
 * 页面内重复 ID 由渲染前的 [deduplicateMessagesById] 保证不会出现；
 * 尚未落库的乐观消息只使用轻量字段和当前位置生成页面内唯一 key。
 */
internal fun chatMessageItemKey(index: Int, message: Message): String {
    message.id?.takeIf(String::isNotBlank)?.let { return "message:$it" }
    return buildString {
        append("pending:")
        append(index)
        append(':')
        append(message.role.orEmpty())
        append(':')
        append(message.timestamp.orEmpty())
        append(':')
        append(message.content.orEmpty().hashCode())
    }
}

internal fun mergeThinkingCardReasoning(
    freshCards: List<ThinkingCard>?,
    currentCards: List<ThinkingCard>?
): List<ThinkingCard>? {
    if (freshCards == null) return currentCards
    if (currentCards.isNullOrEmpty()) return freshCards

    return freshCards.map { freshCard ->
        val currentCard = currentCards.firstOrNull { it.id == freshCard.id } ?: return@map freshCard
        val currentThinking = currentCard.steps.lastOrNull {
            it.type.equals("thinking", ignoreCase = true) && !it.thinkingContent.isNullOrBlank()
        } ?: return@map freshCard
        val freshThinkingIndex = freshCard.steps.indexOfLast {
            it.type.equals("thinking", ignoreCase = true)
        }
        if (freshThinkingIndex < 0) {
            freshCard.copy(steps = freshCard.steps + currentThinking)
        } else {
            val freshThinking = freshCard.steps[freshThinkingIndex]
            val freshContent = freshThinking.thinkingContent.orEmpty()
            val currentContent = currentThinking.thinkingContent.orEmpty()
            if (freshContent.length >= currentContent.length) {
                freshCard
            } else {
                freshCard.copy(
                    steps = freshCard.steps.toMutableList().apply {
                        set(
                            freshThinkingIndex,
                            freshThinking.copy(
                                detail = currentThinking.detail ?: freshThinking.detail,
                                thinkingContent = currentThinking.thinkingContent
                            )
                        )
                    }
                )
            }
        }
    }
}

internal fun shouldApplyThinkingCardUpdate(
    sessionMode: String?,
    isAgentCard: Boolean
): Boolean = isAgentCard || sessionMode.equals("agent", ignoreCase = true)

@Composable
private fun TtsGenerationBar(
    state: MessageTtsUiState,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    GlassCard(
        modifier = modifier,
        cornerRadius = 12,
        containerColor = when (state.status) {
            MessageTtsStatus.Error -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f)
            else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (state.status == MessageTtsStatus.Generating) {
                val transition = rememberInfiniteTransition(label = "tts_generating")
                Row(
                    modifier = Modifier.height(22.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    repeat(7) { index ->
                        val scale by transition.animateFloat(
                            initialValue = 0.25f,
                            targetValue = 1f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(420, easing = LinearEasing),
                                repeatMode = RepeatMode.Reverse,
                                initialStartOffset = StartOffset(index * 70)
                            ),
                            label = "tts_wave_$index"
                        )
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height((5f + scale * 15f).dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(R.string.audio_generating),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
            } else if (state.status == MessageTtsStatus.Stale) {
                // 候选切换后正文变了、音频已作废：中性提示 + 重新生成入口
                Icon(
                    Icons.Outlined.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.audio_variant_stale),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(onClick = onRetry, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.audio_regenerate),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            } else {
                Icon(
                    Icons.Filled.Error,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.audio_generation_failed),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                    state.error?.takeIf { it.isNotBlank() }?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(onClick = onRetry, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.audio_regenerate),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

/**
 * 与原仓库消息 TTS 相同的纯文本清洗：移除 Markdown 标记与代码，再限制为 2000 字。
 */
internal fun prepareTtsText(raw: String): String = raw
    .replace(Regex("```[\\s\\S]*?```"), "")
    .replace(Regex("`[^`]*`"), "")
    .replace(Regex("[#*_~>|\\-\\[\\]()!]"), "")
    .replace(Regex("\\n{2,}"), "\n")
    .trim()
    .take(2000)

/**
 * 对话页 ViewModel：管理消息、会话信息与发送状态。
 *
 * 服务器模式：通过 Socket.IO 接收 AI 的流式回复与消息推送。
 * 本地模式：通过 [UnifiedRepository.chatStream] 返回的 Flow 接收流式分片，不走 Socket。
 */

data class PlotChoice(
    val id: String,
    val title: String,
    val description: String,
    val selected: Boolean = false,
    val level: String = "normal"
)

/**
 * 助手气泡内容：文字段与多媒段分开渲染。
 * 文字段按作者原版由 Markdown 渲染器在正文原位显示（内心独白是正文里的可折叠小块）；
 * 其余段（链接、文件、图片等）按原多媒体渲染器输出。
 */
@Composable
private fun AssistantSegmentContent(
    sourceIndex: Int,
    segments: List<ContentSegment>,
    textColor: androidx.compose.ui.graphics.Color,
    maxBubbleWidth: androidx.compose.ui.unit.Dp,
    sessionId: String,
    isStreaming: Boolean,
    linkColor: androidx.compose.ui.graphics.Color
) {
    val textSegments = segments.filter { it.type == SegmentType.TEXT }
    val otherSegments = segments.filter { it.type != SegmentType.TEXT }
    Column {
        if (textSegments.isNotEmpty()) {
            textSegments.forEachIndexed { index, segment ->
                if (index > 0) Spacer(Modifier.height(6.dp))
                MarkdownText(
                    text = segment.text,
                    color = textColor,
                    style = MaterialTheme.typography.bodyMedium,
                    chatMode = true,
                    processParens = true,
                    isStreaming = isStreaming,
                    modifier = Modifier.widthIn(max = maxBubbleWidth)
                )
            }
        }
        if (otherSegments.isNotEmpty()) {
            if (textSegments.isNotEmpty()) Spacer(Modifier.height(6.dp))
            RenderContentSegments(
                segments = otherSegments,
                textColor = textColor,
                sessionId = sessionId,
                chatMode = true,
                processParens = true,
                isStreaming = isStreaming,
                linkColor = linkColor
            )
        }
    }
}
