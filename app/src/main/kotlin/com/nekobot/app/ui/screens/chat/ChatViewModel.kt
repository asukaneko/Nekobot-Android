package com.nekobot.app.ui.screens.chat

import com.nekobot.app.data.model.RoleplayScene
import com.nekobot.app.data.model.SceneView
import com.nekobot.app.data.local.LocalSlashCommands

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.LinearEasing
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
import com.nekobot.app.ui.components.withoutBorder as border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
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
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Group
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewModelScope
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
import com.nekobot.app.data.model.CharacterPreset
import com.nekobot.app.data.model.ReasoningEffort
import com.nekobot.app.data.model.ThinkingCard
import com.nekobot.app.data.model.ThinkingStep
import com.nekobot.app.data.local.ChatInputLayoutMode
import com.nekobot.app.data.local.MessageImageGenerationScheduler
import com.nekobot.app.data.local.PrefsManager
import com.nekobot.app.data.local.VISION_FAILURE_MARKER
import com.nekobot.app.data.local.isAgentContextSummary
import com.nekobot.app.data.local.isLocalCommandMessage
import com.nekobot.app.data.local.db.LocalMessageImageEntity
import com.nekobot.app.data.local.db.LocalStickerEntity
import com.nekobot.app.data.local.ai.LocalSandboxCommandResult
import com.nekobot.app.data.local.ai.terminal.LocalTerminalSession
import com.nekobot.app.data.local.ai.AgentRecoveryState
import com.nekobot.app.data.local.ai.AgentToolLimits
import com.nekobot.app.data.local.ai.AgentWelcomeSuggestions
import com.nekobot.app.data.local.ai.AiOutputLanguage
import com.nekobot.app.data.local.ai.toRecoveryState
import com.nekobot.app.data.local.ai.RealtimeContextMessage
import com.nekobot.app.data.local.ai.RealtimeFunctionCall
import com.nekobot.app.data.local.ai.RealtimeModelConfig
import com.nekobot.app.data.local.ai.RealtimeVoiceClient
import com.nekobot.app.data.local.ai.RealtimeVoiceEvent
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
import com.nekobot.app.ui.components.GlassCard
import com.nekobot.app.ui.components.MarkdownText
import com.nekobot.app.ui.components.NekoDialog
import com.nekobot.app.ui.components.resolveAvatarUrl
import com.nekobot.app.ui.theme.BubbleUser
import com.nekobot.app.ui.theme.BubbleUserLight
import com.nekobot.app.ui.theme.parseHexColor
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn

/**
 * 对话状态与实时事件协调器。与 Compose 视图分离，避免界面文件继续承担会话编排职责。
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ChatViewModel : BaseViewModel() {

    companion object {
        /** 流式消息在列表中的临时 id（供 MessageBubble 识别流式占位） */
        const val STREAMING_ID = "_streaming_"
        /** 服务端持久化尚未刷新时使用的临时正式消息 id 前缀。 */
        const val STREAM_FALLBACK_PREFIX = "_stream_fallback_"
        /** 排队消息“立即发送”乐观气泡的 id 前缀（本地注入/服务器直发期间显示）。 */
        const val URGENT_BUBBLE_PREFIX = "_queued_urgent_"
        /** 延迟回复尚未落库时的乐观用户气泡 id 前缀。 */
        const val DELAY_REPLY_BUBBLE_PREFIX = "_delay_reply_"

        /**
         * 聊天界面单页消息条数：进入会话只加载最近一页，向上滚动时按页补更早历史。
         *
         * 超大会话（数万条导入历史）一次性加载全集会阻塞界面，分页后 UI 只持有已加载窗口；
         * AI 上下文/导出等路径不受影响，仍读取完整历史。
         */
        const val MESSAGE_PAGE_SIZE = 80

        /** 本地剧情选项在 StreamEnd 后异步生成（含模型队列与最多 3 次重试），超时兜底保护时长 */
        private const val PLOT_CHOICES_LOCAL_TIMEOUT_MS = 90_000L
        /** 服务器剧情选项优先等 Socket 推送，首次 HTTP 兜底查询前的等待时间 */
        private const val PLOT_CHOICES_REMOTE_FIRST_CHECK_MS = 10_000L
        private const val PLOT_CHOICES_REMOTE_POLL_INTERVAL_MS = 5_000L
        private const val PLOT_CHOICES_REMOTE_TIMEOUT_MS = 75_000L
    }

    private val socket = ServiceContainer.socket

    /**
     * 跨 ViewModel 共享的会话运行时状态。
     *
     * 所有"需要跨 VM 持久"的状态（messages/sending/execConfirmation/plotChoices/
     * plotChoicesLoading/hookNotifications/streamingContent 等）以及后台 Job
     * 都由 [ChatSessionState] 持有。本 VM 只是这些 StateFlow 的订阅者，
     * VM 销毁时只减少引用计数，不取消正在运行的 AI 生成 Job。
     *
     * 在 [init] 调用前为占位状态（sessionId 为空），所有访问都会落到空集合上。
     */
    private val _runtime = MutableStateFlow<ChatSessionState>(ChatSessionState(""))
    private val runtime: ChatSessionState get() = _runtime.value

    /** 关闭聊天中的记忆整理失败提示（临时界面状态）。 */
    fun dismissCompanionMemoryFailure() = runtime.dismissCompanionMemoryFailure()

    private val _session = MutableStateFlow<Session?>(null)
    val session: StateFlow<Session?> = _session.asStateFlow()

    val messages: StateFlow<List<Message>> = _runtime.flatMapLatest { state ->
        combine(state.messages, session) { rows, current ->
            if (current == null || current.id != state.sessionId) rows
            else current.renderCardGreeting(rows)
        }
    }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val _messages: MutableStateFlow<List<Message>> get() = runtime.messages

    val delayReplyPending: StateFlow<Boolean> = _runtime
        .map { it.delayReply.pendingState }
        .distinctUntilChanged()
        .flatMapLatest { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val delayReplyBubbleStatus: StateFlow<DelayReplyBubbleStatus?> = _runtime
        .flatMapLatest { target ->
            target.delayReply.pendingState.flatMapLatest { pending ->
                if (!pending) flowOf<DelayReplyBubbleStatus?>(null) else flow<DelayReplyBubbleStatus?> {
                    while (true) {
                        val last = target.delayReply.pendingMessages().lastOrNull()
                        emit(last?.let {
                            DelayReplyBubbleStatus(
                                bubbleId = it.bubbleId,
                                paused = target.delayReply.isPaused(),
                                remainingSeconds = ((target.delayReply.remainingMs(elapsedRealtimeMs()) + 999L) / 1_000L).toInt()
                            )
                        })
                        kotlinx.coroutines.delay(250L)
                    }
                }
            }
        }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), null)

    /** 是否还有更早的历史消息未加载（聊天界面滚动到顶部时据此触发分页加载）。 */
    val hasOlderMessages: StateFlow<Boolean> = _runtime
        .map { it.hasOlderMessages }
        .distinctUntilChanged()
        .flatMapLatest { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** 是否正在加载更早的历史消息（界面顶部展示加载指示，并防并发重复请求）。 */
    val loadingOlderMessages: StateFlow<Boolean> = _runtime
        .map { it.loadingOlderMessages }
        .distinctUntilChanged()
        .flatMapLatest { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** 当前流式气泡独立订阅，正文分片不再触发整份消息列表和进度卡片重组。 */
    val streamingContentPreview: StateFlow<String> = _runtime
        .map { it.streamingContentPreview }
        .distinctUntilChanged()
        .flatMapLatest { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    /** 非 Agent 会话的流式思考独立预览。 */
    val streamingReasoningPreview: StateFlow<String> = _runtime
        .map { it.streamingReasoningPreview }
        .distinctUntilChanged()
        .flatMapLatest { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    val ttsStates: StateFlow<Map<String, MessageTtsUiState>> = _runtime
        .map { it.ttsStates }
        .distinctUntilChanged()
        .flatMapLatest { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    private val _ttsStates: MutableStateFlow<Map<String, MessageTtsUiState>>
        get() = runtime.ttsStates

    internal val companionExamples = MutableStateFlow<com.nekobot.app.data.local.db.CompanionExamplesEntity?>(null)
    private var companionExamplesJob: kotlinx.coroutines.Job? = null
    /** “对话示例已停用”提示是否已被用户永久关闭（仅界面偏好，不改数据库与提示词）。 */
    internal val companionExamplesNoticeDismissed = MutableStateFlow(false)

    fun dismissCompanionExamplesNotice() {
        val id = currentSessionId
        if (id.isBlank() || !isLocalMode) return
        companionExamplesNoticeDismissed.value = true
        ServiceContainer.localRepository.setCompanionExamplesNoticeDismissed(id, true)
    }

    fun declineCompanionExamples() {
        val id = currentSessionId
        viewModelScope.launch { ServiceContainer.localRepository.declineCompanionExamples(id) }
    }
    fun selectCompanionExamples() {
        val id = currentSessionId
        ServiceContainer.applicationScope.launch {
            try { ServiceContainer.localRepository.selectCompanionExamples(id) }
            catch (_: Exception) { showToast(string(R.string.companion_examples_failed)) }
        }
    }

    fun observeScene(id: String) = unified.observeScene(id)

    suspend fun loadSceneHistory(id: String): List<RoleplayScene> = try {
        unified.sceneHistory(id)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        showError(string(R.string.scene_history_failed))
        emptyList()
    }

    fun editScene(original: SceneView, updated: RoleplayScene, saved: () -> Unit = {}) {
        if (currentSessionId != original.sessionId || !isLocalMode) return
        val repository = unified
        viewModelScope.launch {
            try {
                if (repository.editScene(original, updated)) saved()
                else showError(string(R.string.scene_changed))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                showError(string(R.string.scene_save_failed))
            }
        }
    }
    private val _savingChatSettings = MutableStateFlow(false)
    val savingChatSettings = _savingChatSettings.asStateFlow()

    private val _groupCharacters = MutableStateFlow<List<CharacterPreset>>(emptyList())
    val groupCharacters: StateFlow<List<CharacterPreset>> = _groupCharacters.asStateFlow()

    val sending: StateFlow<Boolean> = _runtime
        .map { it.sending }
        .distinctUntilChanged()
        .flatMapLatest { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    private val _sending: MutableStateFlow<Boolean> get() = runtime.sending

    /** 当前会话正在目标气泡内执行的定向重抽或续写（含目标消息 id）。 */
    val inPlaceRoleplay: StateFlow<RoleplayInPlaceProgress?> = _runtime
        .map { it.inPlaceRoleplay }
        .distinctUntilChanged()
        .flatMapLatest { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * 会话级"AI 正在运行"：前台发送状态（[sending]）∨ 全局生成登记。
     *
     * 本地模式 sending 在最终回复落地时提前释放，而标题总结/剧情选项/记忆沉淀等后台
     * 生成、以及后台唤醒运行仍在进行——这些阶段由 ServiceContainer.generatingSessions
     * 标记（本地为 activeGenerations 登记，服务器为 sending 同步）。会话列表竖条与
     * 停止按钮都跟随本状态，保证重进会话后停止入口不消失。
     */
    val sessionGenerating: StateFlow<Boolean> = combine(
        _runtime.map { it.sessionId }.distinctUntilChanged(),
        sending,
        ServiceContainer.generatingSessions
    ) { sid, sending, generating ->
        sending || (sid.isNotBlank() && sid in generating)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    private val _editingMessage = MutableStateFlow(false)
    internal val memoryMessageDecision = MutableStateFlow<CompanionMessageDecisionState?>(null)
    internal val memoryMessageDecisionBusy = MutableStateFlow(false)
    internal val memoryMessageDecisionError = MutableStateFlow<String?>(null)
    private var memoryDecision: CompanionMessageDecision? = null
    private var memoryDecisionRepository: com.nekobot.app.data.local.LocalRepository? = null
    private var memoryDecisionJob: kotlinx.coroutines.Job? = null
    private var memoryChangeFinished: (CompanionMessageDecisionState) -> Unit = {}
    internal val lockedMemoryReview = MutableStateFlow<com.nekobot.app.data.local.ai.CompanionLockedReviewItem?>(null)
    internal val lockedMemoryReviewBusy = MutableStateFlow(false)
    internal val lockedMemoryReviewError = MutableStateFlow<String?>(null)
    internal val memoryChatForeground = MutableStateFlow(false)
    private val lockedReviewQueue = com.nekobot.app.data.local.ai.CompanionLockedReviewQueue()
    private var lockedReviewBoundary = ""
    private var lockedReviewJob: kotlinx.coroutines.Job? = null
    private var lockedReviewRepository: com.nekobot.app.data.local.LocalRepository? = null

    private fun memoryReviewReady(): Boolean = isChatVisible && isLocalMode && _session.value?.companionMode == true &&
        !_sending.value && !sessionGenerating.value && !runtime.hasBlockingLocalChatJob() &&
        !_editingMessage.value && !generationStopRequested &&
        runtime.inlineNoticeOrNull<ContextCompressionUiState>()?.running != true

    internal fun refreshLockedMemoryReview() {
        if (memoryDecisionRepository != null && memoryDecisionRepository !== ServiceContainer.localRepository) resetMemoryMessageDecision()
        if (lockedReviewRepository != null && lockedReviewRepository !== ServiceContainer.localRepository) {
            lockedMemoryReview.value = null
            lockedMemoryReviewBusy.value = false
            lockedMemoryReviewError.value = null
        }
        if (lockedMemoryReviewBusy.value) return
        lockedReviewJob?.cancel()
        if (!memoryReviewReady()) { lockedMemoryReview.value = null; return }
        val sid = currentSessionId
        val target = runtime
        val repo = ServiceContainer.localRepository
        lockedReviewJob = viewModelScope.launch {
            try {
                val items = repo.pendingLockedReviews(sid)
                val reply = repo.savedCompanionReviewReply(sid)
                if (currentSessionId != sid || runtime !== target || repo !== ServiceContainer.localRepository || !memoryReviewReady()) return@launch
                val state = com.nekobot.app.data.local.ai.CompanionLockedReviewQueue.State(sid, isChatVisible,
                    generating = target.sending.value || sessionGenerating.value,
                    summarizing = target.inlineNoticeOrNull<ContextCompressionUiState>()?.running == true,
                    replySaved = reply != null, generationFinished = !target.hasBlockingLocalChatJob(),
                    boundary = reply?.boundary.orEmpty())
                val next = lockedReviewQueue.next(state, items.filter { reply?.includes(it.review) == true }.map { it.review })
                lockedReviewBoundary = state.boundary
                lockedReviewRepository = repo
                lockedMemoryReview.value = items.firstOrNull { it.review.id == next?.id }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (failure: Exception) {
                if (currentSessionId == sid && runtime === target) {
                    lockedMemoryReview.value = null
                    showError(failure.message ?: string(R.string.single_role_this_action_did_not_complete_please_try_again))
                }
            }
        }
    }

    internal fun dismissLockedMemoryReview() {
        if (lockedMemoryReviewBusy.value) return
        lockedMemoryReview.value?.let { lockedReviewQueue.dismiss(it.review.id, lockedReviewBoundary) }
        lockedMemoryReview.value = null
        lockedMemoryReviewError.value = null
    }

    internal fun resolveLockedMemoryReview(resolution: String, content: String?) {
        val item = lockedMemoryReview.value ?: return
        val repo = lockedReviewRepository ?: return
        val sid = currentSessionId
        if (lockedMemoryReviewBusy.value || !memoryReviewReady() || item.review.sessionId != sid) return
        if (repo !== ServiceContainer.localRepository) { lockedMemoryReview.value = null; return }
        val target = runtime
        lockedMemoryReviewBusy.value = true
        lockedMemoryReviewError.value = null
        viewModelScope.launch {
            var resolved = false
            try {
                repo.resolveLockedReview(sid, item.review.id, resolution, content)
                resolved = true
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (failure: Exception) {
                if (currentSessionId == sid && runtime === target) lockedMemoryReviewError.value =
                    failure.message ?: string(R.string.single_role_this_action_did_not_complete_please_try_again)
            } finally {
                if (currentSessionId == sid && runtime === target) {
                    lockedMemoryReviewBusy.value = false
                    if (resolved) { lockedMemoryReview.value = null; refreshLockedMemoryReview() }
                }
            }
        }
    }

    private fun resetMemoryMessageDecision() {
        memoryDecisionJob?.cancel()
        memoryDecision = null
        memoryDecisionRepository = null
        memoryMessageDecision.value = null
        memoryMessageDecisionBusy.value = false
        memoryMessageDecisionError.value = null
        _editingMessage.value = false
    }

    private fun beginCompanionMessageChange(change: CompanionMessageChange, onSuccess: () -> Unit = {}) {
        if (memoryDecisionJob?.isActive == true || memoryMessageDecision.value != null || _sending.value ||
            sessionGenerating.value || runtime.hasBlockingLocalChatJob()) return
        val repo = ServiceContainer.localRepository
        val target = runtime
        fun stillHere() = currentSessionId == change.sessionId && runtime === target &&
            repo === ServiceContainer.localRepository && isLocalMode
        fun checkOwner() { check(stillHere()) { string(R.string.single_role_the_data_profile_changed_reopen_this_page) } }
        val controller = CompanionMessageDecision(query = { request ->
            checkOwner()
            val ids = if (request.selectedIds.isNotEmpty()) repo.fusedSelectedMessageIds(request.sessionId, request.selectedIds)
                else repo.memoryMutationMessageIds(request.sessionId, request.messageId, request.regenerate)
            val attached = repo.memoriesAttachedTo(request.sessionId, ids)
            checkOwner()
            CompanionMessageDecisionState(request, ids, attached)
        }, apply = { state, keep ->
            checkOwner()
            check(!target.sending.value && !sessionGenerating.value && !target.hasBlockingLocalChatJob()) { string(R.string.chat_edit_message_failed) }
            val expected = com.nekobot.app.data.local.ai.CompanionSourceExpectation(state.messageIds, state.memories.map { it.id }.toSet())
            when {
                change.selectedIds.isNotEmpty() -> repo.deleteFusedMessages(change.sessionId, state.messageIds, keep, expected)
                change.regenerate -> repo.editFusedMessageAndTruncate(change.sessionId, change.messageId, requireNotNull(change.content), keep, expected)
                change.content != null -> repo.updateMessageContent(change.sessionId, change.messageId, change.content, keep, expected)
                else -> repo.deleteMessage(change.sessionId, change.messageId, keep, expected)
            }
        }, cancel = { state -> if (stillHere()) repo.cancelFusedMessageMutation(change.sessionId, state.messageIds) })
        memoryDecision = controller
        memoryDecisionRepository = repo
        memoryChangeFinished = { state ->
            if (stillHere()) {
                val deleted = when {
                    change.content == null -> state.messageIds.toSet()
                    change.regenerate -> state.messageIds.drop(1).toSet()
                    else -> emptySet()
                }
                target.deletedMessageIds.addAll(deleted)
                val editedHadAudio = change.content != null &&
                    target.messages.value.firstOrNull { it.id == change.messageId }?.audioUrl != null
                target.messages.value = target.messages.value.filterNot { it.id in deleted }.map {
                    if (it.id == change.messageId && change.content != null) it.copy(content = change.content, audioUrl = null) else it
                }
                if (change.content != null) {
                    invalidateLocalMessageTts(change.messageId, editedHadAudio)
                }
                loadMessages()
                onSuccess()
                if (change.regenerate) replyToEditedCompanionMessage(change, repo)
            }
        }
        runMemoryMessageDecision(controller, change) { controller.start(change) }
    }

    internal fun chooseMessageMemories(keep: Boolean?) {
        val controller = memoryDecision ?: return
        val change = controller.pending?.change ?: return
        if (memoryMessageDecisionBusy.value) return
        runMemoryMessageDecision(controller, change) { controller.choose(keep) }
    }

    private fun runMemoryMessageDecision(controller: CompanionMessageDecision, change: CompanionMessageChange,
        action: suspend () -> CompanionMessageDecisionState?) {
        _editingMessage.value = true
        memoryMessageDecisionBusy.value = true
        memoryMessageDecisionError.value = null
        val finished = memoryChangeFinished
        memoryDecisionJob = viewModelScope.launch {
            var applied: CompanionMessageDecisionState? = null
            try { applied = action() }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (needsChoice: com.nekobot.app.data.local.ai.MemoryAttachmentDecisionRequired) {
                try { controller.refresh(change) }
                catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (failure: Exception) { if (memoryDecision === controller) showError(failure.message ?: string(R.string.chat_edit_message_failed)) }
            }
            catch (error: Exception) {
                if (memoryDecision === controller) {
                    memoryMessageDecisionError.value = error.message ?: string(R.string.chat_edit_message_failed)
                    if (controller.pending == null) showError(requireNotNull(memoryMessageDecisionError.value))
                }
            }
            finally {
                if (memoryDecision === controller) {
                    memoryMessageDecision.value = controller.pending
                    memoryMessageDecisionBusy.value = false
                    _editingMessage.value = controller.pending != null
                }
            }
            if (memoryDecision === controller && applied != null) finished(applied!!)
        }
    }

    /** 编辑截断已经保存过用户原话，继续管线时必须复用该ID和回执。 */
    private fun replyToEditedCompanionMessage(change: CompanionMessageChange, repo: com.nekobot.app.data.local.LocalRepository) {
        generationStopRequested = false
        _sending.value = true
        startLocalChatCollection { chatJob ->
            try {
                val model = repo.getRoutedModel(change.sessionId, requireNotNull(change.content))
                    ?: error(string(R.string.chat_edit_message_failed))
                repo.chatWithPipeline(change.sessionId, change.content, model, persistUserMessage = false,
                    existingParentMessageId = change.messageId, reasoningEffort = currentReasoningEffort())
                    .collect { event -> handleRealtimeEvent(event, chatJob) }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (error: Exception) { showError(error.message ?: string(R.string.chat_edit_message_failed)) }
        }
    }

    /**
     * 所有会话内联提示（上下文压缩 / 技能沉淀 / 长期记忆，以及后续新增类型）。
     *
     * 统一由 [ChatSessionState.inlineNotices] 持有；聊天界面按每条提示自己的锚点
     * 渲染在**触发它的消息下方**，而不是固定贴在列表末尾。
     */
    val inlineNotices: StateFlow<List<ChatInlineNotice>> = _runtime
        .map { it.inlineNotices }
        .distinctUntilChanged()
        .flatMapLatest { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** 上下文压缩进行中：压缩按钮切换为进行中样式（由统一提示列表派生）。 */
    val agentContextCompressionInProgress: StateFlow<Boolean> = inlineNotices
        .map { notices -> notices.any { it is ContextCompressionUiState } }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /**
     * Agent 任务列表（todo_write 工具写入，会话级持久化）。
     * 输入框上方的可折叠面板按此状态渲染；进入会话时从会话实体恢复。
     */
    val agentTodos: StateFlow<List<com.nekobot.app.data.model.AgentTodo>> = _runtime
        .map { it.agentTodos }
        .distinctUntilChanged()
        .flatMapLatest { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val _agentTodos: MutableStateFlow<List<com.nekobot.app.data.model.AgentTodo>>
        get() = runtime.agentTodos

    /**
     * Agent 会话目标（/goal 命令设置，会话级持久化）。
     * 输入框上方横幅展示；进入会话时从会话实体恢复。
     */
    val agentGoal: StateFlow<String?> = _runtime
        .map { it.agentGoal }
        .distinctUntilChanged()
        .flatMapLatest { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val _agentGoal: MutableStateFlow<String?> get() = runtime.agentGoal

    /** Agent 规格任务（/spec 命令设置，会话级持久化）。 */
    val agentSpec: StateFlow<com.nekobot.app.data.model.AgentSessionSpec?> = _runtime
        .map { it.agentSpec }
        .distinctUntilChanged()
        .flatMapLatest { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val _agentSpec: MutableStateFlow<com.nekobot.app.data.model.AgentSessionSpec?>
        get() = runtime.agentSpec

    val execConfirmation: StateFlow<ExecConfirmationRequest?> = _runtime
        .map { it.execConfirmation }
        .distinctUntilChanged()
        .flatMapLatest { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val _execConfirmation: MutableStateFlow<ExecConfirmationRequest?> get() = runtime.execConfirmation

    /** ask_user_question 提问请求；非空时会话界面展示回答弹窗。 */
    val askUserQuestion: StateFlow<com.nekobot.app.data.local.ai.AskUserQuestionRequest?> = _runtime
        .map { it.askUserQuestion }
        .distinctUntilChanged()
        .flatMapLatest { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val _askUserQuestion: MutableStateFlow<com.nekobot.app.data.local.ai.AskUserQuestionRequest?>
        get() = runtime.askUserQuestion

    /** 第三方插件安装确认请求；非空时会话界面展示第三方插件同意弹窗（协议 + 权限勾选）。 */
    val pluginInstallConfirmation: StateFlow<com.nekobot.app.data.local.ai.PluginInstallConfirmationRequest?> =
        _runtime
            .map { it.pluginInstallConfirmation }
            .distinctUntilChanged()
            .flatMapLatest { it }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val _pluginInstallConfirmation:
        MutableStateFlow<com.nekobot.app.data.local.ai.PluginInstallConfirmationRequest?>
        get() = runtime.pluginInstallConfirmation

    private val _agentRecovery = MutableStateFlow<AgentRecoveryState?>(null)
    val agentRecovery: StateFlow<AgentRecoveryState?> = _agentRecovery.asStateFlow()
    private var agentRecoveryJob: kotlinx.coroutines.Job? = null

    /** 跨 VM 共享的剧情选项列表（plot_mode 开启时从服务器获取） */
    val plotChoices: StateFlow<List<PlotChoice>> = _runtime
        .map { it.plotChoices }
        .distinctUntilChanged()
        .flatMapLatest { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val _plotChoices: MutableStateFlow<List<PlotChoice>> get() = runtime.plotChoices

    /** 跨 VM 共享的剧情选项加载状态（用于骨架动画） */
    val plotChoicesLoading: StateFlow<Boolean> = _runtime
        .map { it.plotChoicesLoading }
        .distinctUntilChanged()
        .flatMapLatest { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    private val _plotChoicesLoading: MutableStateFlow<Boolean> get() = runtime.plotChoicesLoading

    /**
     * 新 Agent 会话欢迎页状态：四条起步候选由全局 Agent 记忆生成。
     *
     * 先展示本地默认候选（或用缓存）避免空白，AI 结果返回后再替换；
     * 状态放在 VM 里而不是 Composable 内，滚动/旋转/重新进入页面都不会重复生成。
     */
    private val _agentWelcomeState = MutableStateFlow(AgentWelcomeState(loading = true))
    val agentWelcomeState: StateFlow<AgentWelcomeState> = _agentWelcomeState.asStateFlow()
    private var agentWelcomeJob: Job? = null

    /**
     * 会话资料与首屏消息是否都已就绪。
     *
     * 进入会话时 session / messages 是并行加载的，首帧两者都还是空的。空态（尤其是欢迎页）
     * 若直接按「消息为空」渲染，会先闪一下旧空态或加载态。界面统一等这个标记为 true 后再
     * 决定显示欢迎页、普通空态还是消息列表。
     */
    private val _initialDataReady = MutableStateFlow(false)
    val initialDataReady: StateFlow<Boolean> = _initialDataReady.asStateFlow()
    private var initialSessionReady = false
    private var initialMessagesReady = false

    /**
     * 当前 VM 已经切换到的会话 id。
     *
     * 平板双栏等场景会复用同一个 ChatViewModel 打开不同会话；界面用它与目标 sessionId 比对，
     * 在 init 尚未完成切换的一两帧里先显示加载态，避免闪出上一个会话的内容。
     */
    private val _activeSessionId = MutableStateFlow("")
    val activeSessionId: StateFlow<String> = _activeSessionId.asStateFlow()

    /**
     * Agent 会话生成期间的排队消息队列（FIFO）。
     * 生成结束后自动发送队顶；也可在队列条上“立即发送”提前注入。
     */
    val queuedMessages: StateFlow<List<QueuedChatMessage>> = _runtime
        .map { it.queuedMessages }
        .distinctUntilChanged()
        .flatMapLatest { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val _queuedMessages: MutableStateFlow<List<QueuedChatMessage>> get() = runtime.queuedMessages

    /**
     * Hook 触发通知列表（成就式弹窗）。
     *
     * - 远程模式：服务端通过 `hook_notification` Socket.IO 事件推送
     * - 本地模式：HookExecutor 执行 hook 成功后构造发出
     *
     * 通知最多保留 5 条，每条 5 秒后自动移除（与原仓库前端 5s 超时一致）。
     */
    val hookNotifications: StateFlow<List<com.nekobot.app.data.remote.HookNotification>> = _runtime
        .map { it.hookNotifications }
        .distinctUntilChanged()
        .flatMapLatest { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val _hookNotifications: MutableStateFlow<List<com.nekobot.app.data.remote.HookNotification>> get() = runtime.hookNotifications

    /**
     * Agent 模式进度卡片（thinking_card）管理。
     *
     * 卡片挂载到父用户消息的 [Message.thinkingCards] 字段上，随消息一起持久化。
     * - 收到 ThinkingCardUpdate 事件时，按 parentMessageId 定位父用户消息
     *   （找不到则回退到最后一条 user 消息，对齐原仓库 orphanCards 兜底逻辑）
     * - 在该消息的 thinkingCards 列表中替换同 id 卡片或追加
     * - StreamEnd 时 loadMessages 会用持久化数据覆盖，保证最终一致
     */
    private fun applyThinkingCardUpdate(card: ThinkingCard) {
        _messages.value = attachThinkingCardToMessages(_messages.value, card)
    }

    private fun isReasoningEnabled(): Boolean =
        // Local companion callbacks already enforce the effort captured for this request.
        // Re-reading a changed setting here would wrongly hide an in-flight reply or old messages.
        (isLocalMode && _session.value?.companionMode == true) || currentReasoningEffort() != ReasoningEffort.NONE

    private fun currentReasoningEffort(): ReasoningEffort =
        if (isLocalMode && _session.value?.companionMode == true) {
            ServiceContainer.localRepository.companionReasoningEffort(currentSessionId)
        } else ServiceContainer.prefs.getReasoningEffort(isAgentSession())

    private fun keepsStandaloneReasoning(): Boolean =
        _session.value?.companionMode == true || (isReasoningEnabled() && !isAgentSession())

    private fun isAgentSession(): Boolean =
        _session.value?.sessionMode.equals("agent", ignoreCase = true) ||
            _messages.value.any { message -> message.thinkingCards.orEmpty().any(ThinkingCard::isAgent) }

    private fun parseRealtimeToolArguments(arguments: String): Map<String, Any> = runCatching {
        @Suppress("UNCHECKED_CAST")
        com.google.gson.Gson().fromJson(
            arguments.ifBlank { "{}" },
            Map::class.java
        ) as? Map<String, Any>
    }.getOrNull().orEmpty()

    private fun enrichAgentThinkingCard(card: ThinkingCard, reasoning: String): ThinkingCard {
        if (reasoning.isBlank()) return card
        val steps = card.steps.toMutableList()
        val thinkingIndex = steps.indexOfLast { it.type.equals("thinking", ignoreCase = true) }
        val status = if (card.isComplete) "done" else "active"
        val detail = reasoning.takeLast(AgentToolLimits.PROGRESS_REASONING_DETAIL_CHARS)
        val enrichedStep = if (thinkingIndex >= 0) {
            steps[thinkingIndex].copy(
                name = steps[thinkingIndex].name?.takeIf(String::isNotBlank)
                    ?: string(R.string.chat_thinking),
                status = steps[thinkingIndex].status?.takeIf(String::isNotBlank) ?: status,
                detail = detail,
                thinkingContent = reasoning
            )
        } else {
            ThinkingStep(
                type = "thinking",
                name = string(R.string.chat_thinking),
                status = status,
                detail = detail,
                thinkingContent = reasoning
            )
        }
        if (thinkingIndex >= 0) steps[thinkingIndex] = enrichedStep else steps.add(enrichedStep)
        return card.copy(steps = steps)
    }

    private fun applyAgentReasoningToLatestCard(reasoning: String) {
        if (reasoning.isBlank()) return
        val latestCard = _messages.value
            .asReversed()
            .asSequence()
            .filter(Message::isUser)
            .flatMap { it.thinkingCards.orEmpty().asReversed().asSequence() }
            .firstOrNull { it.isAgent }
            ?: return
        applyThinkingCardUpdate(enrichAgentThinkingCard(latestCard, reasoning))
    }

    // 多选模式状态
    private val _selectionMode = MutableStateFlow(false)
    val selectionMode: StateFlow<Boolean> = _selectionMode.asStateFlow()
    private val _selectedMessageIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedMessageIds: StateFlow<Set<String>> = _selectedMessageIds.asStateFlow()

    private val _messageImages = MutableStateFlow<List<LocalMessageImageEntity>>(emptyList())
    val messageImages: StateFlow<List<LocalMessageImageEntity>> = _messageImages.asStateFlow()
    private var messageImagesJob: kotlinx.coroutines.Job? = null

    /** 已导入的自定义表情包；`[名称]` 命中时聊天气泡内联渲染原图。 */
    private val _stickers = MutableStateFlow<List<LocalStickerEntity>>(emptyList())
    val stickers: StateFlow<List<LocalStickerEntity>> = _stickers.asStateFlow()
    private var stickersJob: kotlinx.coroutines.Job? = null
    /** 本地后台手动压缩结果事件订阅（随 VM 生命周期；退出页面后再进入时由 loadMessages 恢复状态）。 */
    private var compressionEventsJob: kotlinx.coroutines.Job? = null

    /** 等待中心同步：授权项被悬浮窗/通知等其它入口处理后，收起本页的授权弹窗。 */
    private var attentionSyncJob: kotlinx.coroutines.Job? = null

    private var currentSessionId: String = ""
    private var realtimeLiveJob: kotlinx.coroutines.Job? = null
    private val realtimeVoiceClient = RealtimeVoiceClient()

    /** 流式生成中的临时消息内容累加器（引用 runtime，跨 VM 共享） */
    private val streamingContent: StringBuilder get() = runtime.streamingContent
    private val streamingReasoning: StringBuilder get() = runtime.streamingReasoning
    /** 流式消息在列表中的临时 id */
    private val streamingId = STREAMING_ID
    /**
     * swipes：本轮流式占位要落在哪条消息的位置上。
     *
     * 重新生成时设为被重抽的消息 id，这样流式内容会「就地」出现在原气泡处，
     * 而不是永远追加到列表末尾；普通发送保持为 null（追加到末尾）。
     */
    private var streamingAnchorMessageId: String? = null

    /**
     * swipes：本轮是不是「对已有助手消息重抽」。
     *
     * Agent 会话走工具循环，结束时只发 AiResponse / 进度卡片、**不发 StreamEnd**，
     * 因此不会像流式路径那样自动 `loadMessages()`。缺了这次刷新会出现两个后果：
     * 候选下标/总数停在旧值（气泡上不出现「◀ 1/2 ▶」，要退出重进才有），
     * 以及本轮新建的进度卡片以新 id 追加到父用户消息上（旧卡片也在 → 两张卡片）。
     */
    private var variantRegenerateTargetId: String? = null

    /** 收集 Socket.IO 事件 / 本地 Hook 事件的 Job（挂到 applicationScope，不随 VM 销毁） */
    private var eventsJob: kotlinx.coroutines.Job?
        get() = runtime.eventsJob
        set(value) { runtime.eventsJob = value }
    /** 本地模式流式聊天收集 Job（挂到 applicationScope，不随 VM 销毁） */
    private var localChatJob: kotlinx.coroutines.Job?
        get() = runtime.localChatJob
        set(value) { runtime.localChatJob = value }
    private var generationStopRequested: Boolean
        get() = runtime.generationStopRequested
        set(value) { runtime.generationStopRequested = value }

    /**
     * 启动一轮本地聊天。最终正文到达时先释放发送状态，Job 则继续承载自动命名等后台收尾。
     * 新一轮可抢占已经完成正文的旧 Job；旧 completion 只能清理自己的状态。
     */
    private fun startLocalChatCollection(block: suspend (kotlinx.coroutines.Job) -> Unit): Boolean {
        val target = runtime
        lateinit var job: kotlinx.coroutines.Job
        job = ServiceContainer.applicationScope.launch(
            start = kotlinx.coroutines.CoroutineStart.LAZY
        ) {
            block(job)
        }
        if (!target.installLocalChatJob(job)) {
            job.cancel()
            target.sending.value = true
            return false
        }
        job.invokeOnCompletion { cause ->
            if (target.clearLocalChatJob(job)) {
                target.sending.value = false
                if (cause is kotlinx.coroutines.CancellationException) {
                    target.streamingContentPreview.value = ""
                    target.streamingReasoningPreview.value = ""
                    target.messages.value = target.messages.value.filter { it.id != streamingId }
                }
                // 兜底：任何结束路径（正常/异常/取消）都把未完成的进度卡片标记为完成，
                // 避免上一轮被打断的卡片在下一轮完成后仍停留在加载中。
                target.messages.value = target.messages.value.map { message ->
                    val cards = message.thinkingCards?.map { card ->
                        if (card.isComplete) card else card.copy(isComplete = true)
                    }
                    if (cards != null) message.copy(thinkingCards = cards) else message
                }
                // 未被工具循环消费的“立即发送”消息移回队首，等待自动发送或手动处理
                target.recycleUrgentMessages()
            }
            ChatSessionManager.pruneIfIdle(target.sessionId)
        }
        job.start()
        return true
    }

    /** 当前会话是否对用户可见（在聊天界面且应用在前台） */
    var isChatVisible: Boolean = false
        private set

    /** 标记聊天界面可见性（由 ChatScreen 的 onResume/onPause 调用） */
    fun setChatVisible(visible: Boolean) {
        isChatVisible = visible
        memoryChatForeground.value = visible
        refreshLockedMemoryReview()
        // 回到聊天界面时补一次等待项恢复：从通知点进来、后台期间事件未送达等
        // 情况下，重新进入会话即可看到授权/提问弹窗，而不是一直等到超时。
        if (visible) restorePendingAttention(currentSessionId)
        // 全局登记当前可见会话：等待中心据此判断授权/提问是否需要发系统通知
        com.nekobot.app.ServiceContainer.setActiveChatSession(
            if (visible) currentSessionId.takeIf { it.isNotBlank() } else null
        )
    }

    /** 返回已存在的聊天页时重新把全局 Socket 切换到当前会话 room。 */
    fun activateRealtimeSession() {
        if (!isLocalMode && currentSessionId.isNotBlank()) {
            connectSocket(currentSessionId)
        }
    }

    /**
     * 恢复该会话等待处理的授权/提问弹窗。
     *
     * 等待期间用户可能退出了会话（弹窗状态随 VM 销毁），重新进入时从等待中心取回请求，
     * 保证从通知点进来就能直接处理，而不是一直等到超时。
     */
    private fun restorePendingAttention(sessionId: String) {
        com.nekobot.app.data.local.ai.AgentAttentionCenter
            .pendingExecConfirmation(sessionId)
            ?.let { request ->
                if (runtime.execConfirmation.value == null) runtime.execConfirmation.value = request
            }
        com.nekobot.app.data.local.ai.AgentAttentionCenter
            .pendingAskUserQuestion(sessionId)
            ?.let { request ->
                if (runtime.askUserQuestion.value == null) runtime.askUserQuestion.value = request
            }
        com.nekobot.app.data.local.ai.AgentAttentionCenter
            .pendingPluginInstall(sessionId)
            ?.let { request ->
                if (runtime.pluginInstallConfirmation.value == null) {
                    runtime.pluginInstallConfirmation.value = request
                }
            }
    }

    /** 初始化：加载会话信息与消息列表；服务器模式额外连接 Socket.IO。 */
    fun init(sessionId: String) {
        if (sessionId == currentSessionId && _session.value != null) return
        resetMemoryMessageDecision()
        lockedReviewJob?.cancel()
        lockedMemoryReview.value = null
        lockedMemoryReviewBusy.value = false
        lockedMemoryReviewError.value = null
        // 切换会话时释放旧 runtime 引用
        if (currentSessionId.isNotBlank() && currentSessionId != sessionId) {
            // 同一 VM 切到其它会话时，不能让旧计时器在后台先消费批次、再因会话不匹配而丢弃。
            // 只取消计时任务，保留 delayReply 中的消息；重新进入旧会话后由 currentPlan() 恢复。
            runtime.installDelayReplyJob(null)
            ChatSessionManager.release(currentSessionId)
        }
        currentSessionId = sessionId
        _activeSessionId.value = sessionId
        companionExamplesJob?.cancel()
        companionExamples.value = null
        companionExamplesNoticeDismissed.value = if (isLocalMode) {
            ServiceContainer.localRepository.companionExamplesNoticeDismissed(sessionId)
        } else false
        if (isLocalMode) companionExamplesJob = viewModelScope.launch {
            ServiceContainer.localRepository.observeCompanionExamples(sessionId).collect {
                if (currentSessionId == sessionId) companionExamples.value = it
            }
        }
        messageImagesJob?.cancel()
        messageImagesJob = viewModelScope.launch {
            unified.observeMessageImages(sessionId).collect { images ->
                if (currentSessionId == sessionId) _messageImages.value = images
            }
        }
        // 表情包是全局数据，与当前会话无关；进入聊天页时订阅一次，导入后即时生效。
        if (stickersJob == null) {
            stickersJob = viewModelScope.launch {
                unified.observeStickers().collect { stickers -> _stickers.value = stickers }
            }
        }
        // 获取（或创建）跨 VM 共享的运行时状态，引用计数 +1
        // 通过 _runtime.value 赋值使 Compose 的 flatMapLatest 自动切换到新 runtime
        _runtime.value = ChatSessionManager.acquire(sessionId)
        // 首屏就绪标记按会话重置：session 与消息都返回后才允许渲染欢迎页/普通空态，
        // 避免进入瞬间先闪一帧「消息为空」的旧空态。
        initialSessionReady = false
        initialMessagesReady = false
        _initialDataReady.value = false
        // 欢迎候选按会话重置：避免同一 VM 切换会话时短暂显示上一个会话的候选。
        agentWelcomeJob?.cancel()
        _agentWelcomeState.value = AgentWelcomeState(loading = true)
        if (runtime.delayReply.hasPending() && runtime.delayReplyJob?.isActive != true) {
            runtime.delayReply.currentPlan(elapsedRealtimeMs())?.let { installDelayReplyPlan(runtime, it) }
        }
        // 自动技能沉淀提示是持久显示的：进入会话时从设置恢复上次的沉淀结果。
        runtime.restoreAutoSkillNotice()
        // 自动长期记忆提示同理：恢复上次的写入结果，避免提示消失后无处可查。
        runtime.restoreAutoMemoryNotice()
        // 该会话仍有等待处理的授权/提问时恢复弹窗（例如从通知点进会话）
        restorePendingAttention(sessionId)
        // 授权项被悬浮窗/通知处理完成后，同步收起本页弹窗，避免出现已失效的确认框
        if (attentionSyncJob?.isActive != true) {
            attentionSyncJob = viewModelScope.launch {
                com.nekobot.app.data.local.ai.AgentAttentionCenter.pendingBySession.collect {
                    val request = _execConfirmation.value ?: return@collect
                    val stillPending = com.nekobot.app.data.local.ai.AgentAttentionCenter
                        .isExecAuthorizationPending(request.sessionId, request.requestId)
                    if (!stillPending) {
                        _execConfirmation.value = null
                        restorePendingAttention(request.sessionId)
                    }
                }
            }
        }
        if (isChatVisible) ServiceContainer.setActiveChatSession(sessionId)
        startQueuedAutoSendWatcher()
        // 订阅本地后台压缩结果：仅通知当前存活界面（退出期间完成的压缩由 loadMessages 恢复）。
        compressionEventsJob?.cancel()
        compressionEventsJob = viewModelScope.launch {
            runtime.compressionEvents.collect { event ->
                if (event.sessionId != currentSessionId) return@collect
                when {
                    event.error != null -> showError(event.error)
                    event.compressed -> {
                        event.archiveSessionId?.let { aid ->
                            _session.value = _session.value?.copy(archiveSessionId = aid)
                        }
                        showToast(string(R.string.chat_context_compressed))
                        loadMessages()
                    }
                    else -> showToast(string(R.string.chat_context_compression_not_needed))
                }
            }
        }
        observeAgentRecovery(sessionId)
        _groupCharacters.value = emptyList()
        loadSession(sessionId)
        // 仅当该会话没有正在进行的 AI 生成时才重新加载消息，
        // 否则保留 runtime 中的流式状态（用户切回正在生成的会话时能看到进度）。
        if (runtime.shouldLoadPersistedMessagesOnEntry()) {
            loadMessages()
        } else {
            // 不重拉消息时，runtime 已经持有可直接渲染的内容，首屏无需再等待消息加载。
            markInitialMessagesReady(sessionId)
        }
        if (!isLocalMode) {
            connectSocket(sessionId)
        } else {
            // 本地模式：收集 HookExecutor 事件流（hook 触发通知）
            // 独立于 localChatJob，避免阻塞聊天 flow 的 coroutineScope
            connectLocalHookEvents()
            // 收集后台任务唤醒运行的事件流：会话空闲时收到后台任务通知会自动开一轮
            // 新的 Agent 运行（见 LocalRepository），这里接管其渲染。
            connectAgentWakeEvents()
        }
    }

    /** 唤醒运行的事件采集 Job（viewModelScope：随页面销毁取消，不捕获泄漏） */
    private var wakeEventsJob: kotlinx.coroutines.Job? = null
    /** 是否正在接管一轮唤醒运行（无对应 localChatJob，StreamEnd 需自行释放发送状态） */
    private var adoptingWakeRun = false

    private fun connectAgentWakeEvents() {
        if (wakeEventsJob?.isActive == true) return
        wakeEventsJob = viewModelScope.launch {
            com.nekobot.app.ServiceContainer.localRepository.agentWakeEvents.collect { event ->
                val target = event.targetSessionId()
                // 唤醒事件已统一携带会话 id；不属于当前会话的（其他会话被唤醒）不渲染。
                if (target != null && target != currentSessionId) return@collect
                adoptAgentWakeEvent(event)
            }
        }
    }

    /**
     * 把唤醒运行的事件合并进聊天界面。
     *
     * 与用户发起的生成共用 handleRealtimeEvent 渲染；区别是没有对应的 localChatJob：
     * - 用户自己发起的生成进行中时直接忽略唤醒事件，避免两路流式状态互相污染；
     * - 唤醒运行可能早于本页创建（晚接入），首个流式事件前补一条 StreamStart 占位；
     * - StreamEnd 后需显式释放发送状态（没有 Job completion 兜底）。
     */
    private fun adoptAgentWakeEvent(event: RealtimeEvent) {
        if (runtime.hasBlockingLocalChatJob()) return
        when (event) {
            is RealtimeEvent.ThinkingCardUpdate -> {
                // 后台子代理的进度卡片：主 Agent 已回复/被停止后仍要持续更新到任务终态。
                // 不走 handleRealtimeEvent——generationStopRequested 会拦下停止后的事件；
                // 也不建流式占位——卡片按 parentMessageId/orphan 规则挂到消息上独立渲染。
                if (shouldApplyThinkingCardUpdate(_session.value?.sessionMode, event.card.isAgent)) {
                    applyThinkingCardUpdate(event.card)
                }
            }
            is RealtimeEvent.StreamStart -> {
                adoptingWakeRun = true
                handleRealtimeEvent(event)
            }
            is RealtimeEvent.StreamChunk,
            is RealtimeEvent.ReasoningChunk -> {
                if (!adoptingWakeRun) {
                    adoptingWakeRun = true
                    handleRealtimeEvent(RealtimeEvent.StreamStart(currentSessionId))
                }
                handleRealtimeEvent(event)
            }
            is RealtimeEvent.StreamEnd -> {
                handleRealtimeEvent(event)
                if (adoptingWakeRun) {
                    adoptingWakeRun = false
                    _sending.value = false
                }
            }
            is RealtimeEvent.Error -> {
                handleRealtimeEvent(event)
                if (adoptingWakeRun) {
                    adoptingWakeRun = false
                    _sending.value = false
                }
            }
            else -> handleRealtimeEvent(event)
        }
    }

    /** 本地模式：收集 HookExecutor.events，将 HookNotificationEvent 路由到 handleRealtimeEvent。 */
    private fun connectLocalHookEvents() {
        // 仅当没有现存的 eventsJob 时才启动，避免重复订阅
        if (eventsJob?.isActive == true) return
        val target = runtime
        val targetSessionId = currentSessionId
        val hookEvents = com.nekobot.app.ServiceContainer.localRepository.hookExecutor.events
        val confirmationEvents = com.nekobot.app.ServiceContainer.localRepository.execConfirmationEvents
            .map { request -> RealtimeEvent.ExecConfirmationRequired(request) }
        val askQuestionEvents = com.nekobot.app.ServiceContainer.localRepository.askUserQuestionEvents
            .map { request -> RealtimeEvent.AskUserQuestionRequired(request) }
        val pluginInstallEvents = com.nekobot.app.ServiceContainer.localRepository.pluginInstallConfirmationEvents
            .map { request -> RealtimeEvent.PluginInstallConfirmationRequired(request) }
        // 4. localRepository.autoSkillEvents → 自动技能沉淀状态
        //    统一内联提示并锚定到触发它的回复下方，不再走 Hook 弹窗。
        val autoSkillEvents = com.nekobot.app.ServiceContainer.localRepository.autoSkillEvents
            .map { notice -> RealtimeEvent.AutoSkillDistillStatus(notice) }
        // 5. localRepository.autoMemoryEvents → 自动长期记忆状态
        val autoMemoryEvents = com.nekobot.app.ServiceContainer.localRepository.autoMemoryEvents
            .map { notice -> RealtimeEvent.AutoMemoryStatus(notice) }
        // 同时收集六路：
        // 1. hookExecutor.events → HookNotificationEvent
        // 2. localRepository.execConfirmationEvents → 高风险工具（删除角色卡等）的确认请求
        //    修复"删除角色卡卡住"：原实现把确认事件 emit 到 LocalPipelineCallbacks.eventChannel
        //    但 eventChannel 没人 collect，导致 requestAuthorization 的 runBlocking 永远等待。
        // 3. localRepository.askUserQuestionEvents → ask_user_question 提问请求（挂起等待用户回答）
        // 4. localRepository.pluginInstallConfirmationEvents → Agent 安装工作区 ZIP 的第三方插件同意弹窗
        // 5. localRepository.autoSkillEvents → 自动沉淀 Skill 的进行中/完成提示
        // 6. localRepository.autoMemoryEvents → 自动长期记忆的进行中/完成提示
        eventsJob = ServiceContainer.applicationScope.launch {
            kotlinx.coroutines.flow.merge(
                hookEvents,
                confirmationEvents,
                askQuestionEvents,
                pluginInstallEvents,
                autoSkillEvents,
                autoMemoryEvents
            ).collect { event ->
                // 这里不能调用 ChatViewModel.handleRealtimeEvent：eventsJob 跨页面存活，捕获 this
                // 会永久保留已经退出的 ViewModel 和 Agent 大消息列表。
                when (event) {
                    is RealtimeEvent.HookNotificationEvent -> {
                        val notification = event.notification
                        if (
                            notification.conversationId.isNullOrBlank() ||
                            notification.conversationId == targetSessionId
                        ) {
                            val next = (target.hookNotifications.value + notification).takeLast(5)
                            target.hookNotifications.value = next
                            launch {
                                kotlinx.coroutines.delay(5000)
                                target.hookNotifications.value = target.hookNotifications.value
                                    .filter { it !== notification }
                            }
                        }
                    }
                    is RealtimeEvent.ExecConfirmationRequired -> {
                        val request = event.request
                        if (request.sessionId.isBlank() || request.sessionId == targetSessionId) {
                            if (target.execConfirmation.value == null) {
                                target.execConfirmation.value = request.copy(
                                    sessionId = request.sessionId.ifBlank { targetSessionId }
                                )
                            }
                        }
                    }
                    is RealtimeEvent.AskUserQuestionRequired -> {
                        val request = event.request
                        if (request.sessionId.isBlank() || request.sessionId == targetSessionId) {
                            target.askUserQuestion.value = request.copy(
                                sessionId = request.sessionId.ifBlank { targetSessionId }
                            )
                        }
                    }
                    is RealtimeEvent.PluginInstallConfirmationRequired -> {
                        val request = event.request
                        if (request.sessionId.isBlank() || request.sessionId == targetSessionId) {
                            target.pluginInstallConfirmation.value = request.copy(
                                sessionId = request.sessionId.ifBlank { targetSessionId }
                            )
                        }
                    }
                    is RealtimeEvent.AutoSkillDistillStatus -> {
                        val notice = event.notice
                        if (notice.sessionId.isBlank() || notice.sessionId == targetSessionId) {
                            // 状态应用逻辑在 ChatSessionState 上，避免事件 Job 捕获已退出的 ViewModel。
                            target.applyAutoSkillNotice(notice)
                        }
                    }
                    is RealtimeEvent.AutoMemoryStatus -> {
                        val notice = event.notice
                        if (notice.sessionId.isBlank() || notice.sessionId == targetSessionId) {
                            target.applyAutoMemoryNotice(notice)
                        }
                    }
                    else -> Unit
                }
            }
        }
    }

    /** 连接 Socket.IO 并加入会话 room，监听实时事件。 */
    private fun connectSocket(sessionId: String) {
        socket.connect()
        socket.joinSession(sessionId)
        // 仅当没有现存的 eventsJob 时才启动订阅，避免重复
        if (eventsJob?.isActive == true) return
        eventsJob = ServiceContainer.applicationScope.launch {
            socket.events.collect { event -> handleRealtimeEvent(event) }
        }
    }

    /** 处理 Socket.IO 推送的实时事件。 */
    private fun handleRealtimeEvent(
        event: RealtimeEvent,
        sourceLocalJob: kotlinx.coroutines.Job? = null
    ) {
        if (isLocalMode && sourceLocalJob != null && !runtime.ownsLocalChatJob(sourceLocalJob)) {
            // 被新一轮抢占的旧后处理可能仍有少量排队事件，禁止其污染新一轮 UI。
            return
        }
        if (!isLocalMode && event.targetSessionId() != currentSessionId) {
            android.util.Log.d(
                "NekoSocket",
                "Ignore event for ${event.targetSessionId()} while current=$currentSessionId"
            )
            return
        }
        if (
            generationStopRequested && (
                event is RealtimeEvent.StreamStart ||
                    event is RealtimeEvent.StreamChunk ||
                    event is RealtimeEvent.ReasoningChunk ||
                    event is RealtimeEvent.ThinkingCardUpdate
                )
        ) {
            // 注意：保留 ExecConfirmationRequired 的处理，否则删除角色卡等高风险工具
            // 会因为旧 generation 已停止导致用户收不到确认弹窗 → 工具卡 10 分钟。
            return
        }
        fun completeLocalForeground() {
            if (isLocalMode && sourceLocalJob != null) {
                runtime.markLocalResponseComplete(sourceLocalJob)
            }
        }
        when (event) {
            is RealtimeEvent.StreamStart -> {
                _sending.value = true
                streamingContent.setLength(0)
                streamingReasoning.setLength(0)
                runtime.streamingContentPreview.value = ""
                runtime.streamingReasoningPreview.value = ""
                runtime.resetStreamPreviewThrottle()
                // 插入流式占位消息
                val placeholder = Message(
                    id = streamingId,
                    role = "assistant",
                    content = "",
                    timestamp = System.currentTimeMillis().toString()
                )
                // swipes：重新生成时占位就地替换被重抽的气泡，后续消息保持可见。
                val anchorIndex = streamingAnchorMessageId
                    ?.let { anchor -> _messages.value.indexOfFirst { it.id == anchor } }
                    ?: -1
                _messages.value = if (anchorIndex >= 0) {
                    _messages.value.toMutableList().apply { set(anchorIndex, placeholder) }
                } else {
                    _messages.value.filter { it.id != streamingId } + placeholder
                }
            }
            is RealtimeEvent.StreamChunk -> {
                streamingContent.append(event.chunk)
                // 节流：距上次 UI 更新不足阈值时跳过，避免高频 chunk 触发 MarkdownText 全量重解析
                val now = System.currentTimeMillis()
                if (runtime.shouldUpdateStreamPreview(reasoning = false, nowMs = now)) {
                    runtime.streamingContentPreview.value = buildStreamingDisplayPreview(
                        streamingContent,
                        omittedPrefix = string(R.string.chat_stream_prefix_omitted)
                    )
                }
            }
            is RealtimeEvent.ReasoningChunk -> {
                if (!isReasoningEnabled()) return
                streamingReasoning.append(event.chunk)
                if (isAgentSession() && _session.value?.companionMode != true) {
                    applyAgentReasoningToLatestCard(streamingReasoning.toString())
                    return
                }
                val now = System.currentTimeMillis()
                if (runtime.shouldUpdateStreamPreview(reasoning = true, nowMs = now)) {
                    runtime.streamingReasoningPreview.value = buildStreamingDisplayPreview(
                        streamingReasoning,
                        omittedPrefix = string(R.string.chat_stream_prefix_omitted)
                    )
                }
            }
            is RealtimeEvent.StreamEnd -> {
                if (!isLocalMode) _sending.value = false
                // swipes：占位锚点用完即清，避免影响下一次普通发送的追加行为。
                streamingAnchorMessageId = null
                // 本地流程在 StreamEnd 前已完成 Room 持久化，直接刷新数据库即可。
                // 若再生成随机 ID 的正式消息，刷新时会因时间戳不同同时保留两条相同气泡。
                val finalContent = streamingContent.toString()
                val finalReasoning = streamingReasoning.toString()
                    .takeIf { keepsStandaloneReasoning() }
                    .orEmpty()
                _messages.value = finalizeStreamEndMessages(
                    current = _messages.value,
                    streamingId = streamingId,
                    finalContent = finalContent,
                    finalReasoning = finalReasoning,
                    materializeFallback = !isLocalMode
                )
                runtime.streamingContentPreview.value = ""
                runtime.streamingReasoningPreview.value = ""
                // 刷新列表获取服务端持久化的真实消息（含 id/token 等）
                loadMessages()
                // swipes：上面这次刷新已经把候选下标/总数与进度卡片带回最新状态
                finishVariantRegenerate(alreadyReloaded = true)
                // 远程模式在流结束后触发；本地模式必须等标题总结后处理完成事件，
                // 避免 TTS 与会话命名同时占用模型请求。
                if (!isLocalMode) {
                    scheduleTtsForLatestAssistant(finalContent)
                }
                // 检查是否需要发送通知（用户不在聊天界面时）
                trySendNotification(streamingContent.toString())
                // 如果剧情模式开启：保留上一轮选项展示，进入生成中状态并启动超时/轮询兜底
                if ((_session.value?.companionMode != true && _session.value?.plotMode == true)) {
                    startPlotChoicesPostProcessing(runtime)
                }
                if (event.completesForeground) completeLocalForeground()
            }
            is RealtimeEvent.PlotChoices -> {
                // 服务端推送新剧情选项，直接解析更新
                if (event.sessionId.isNullOrBlank() || event.sessionId == currentSessionId) {
                    val target = runtime
                    target.plotChoicesJob?.cancel()
                    target.plotChoicesJob = null
                    val parsed = parsePlotChoices(event.choices)
                    if (parsed.isNotEmpty()) target.plotChoices.value = parsed
                    target.plotChoicesLoading.value = false
                }
            }
            is RealtimeEvent.PlotChoicesFailed -> {
                // 剧情选项后处理失败：不影响已完成的正文回复，保留旧选项并 Toast 告知用户
                if (event.sessionId.isNullOrBlank() || event.sessionId == currentSessionId) {
                    val target = runtime
                    target.plotChoicesJob?.cancel()
                    target.plotChoicesJob = null
                    target.plotChoicesLoading.value = false
                    showToast(event.message.ifBlank { string(R.string.chat_plot_choices_failed_toast) })
                }
            }
            is RealtimeEvent.AiResponse -> {
                if (!isLocalMode) _sending.value = false
                streamingAnchorMessageId = null
                _execConfirmation.value = null
                _askUserQuestion.value = null
                val msg = event.message?.let { incoming ->
                    if (keepsStandaloneReasoning()) incoming
                    else incoming.copy(reasoningContent = null)
                }
                if (msg != null && !msg.content.isNullOrBlank()) {
                    // 移除流式占位，追加完整回复
                    _messages.value = (_messages.value.filter {
                        it.id != streamingId &&
                            (msg.id == null || it.id != msg.id) &&
                            !(it.id?.startsWith(STREAM_FALLBACK_PREFIX) == true && it.content == msg.content)
                    }) + msg
                    if (!isLocalMode) {
                        scheduleTtsForMessage(msg)
                    }
                    // 通知检查
                    trySendNotification(msg.content.orEmpty())
                } else {
                    // 完整响应缺失或格式异常时刷新持久化消息，不能让空对象静默吞掉最终回复
                    _messages.value = _messages.value.filter { it.id != streamingId }
                    loadMessages()
                }
                // swipes：Agent 工具循环结束只发 AiResponse（无 StreamEnd），
                // 这里补一次 DB 刷新，候选下标与进度卡片才会立刻正确。
                finishVariantRegenerate(alreadyReloaded = false)
                // 非流式回复也需刷新剧情选项
                if ((_session.value?.companionMode != true && _session.value?.plotMode == true)) {
                    startPlotChoicesPostProcessing(runtime)
                }
                if (event.completesForeground) completeLocalForeground()
            }
            is RealtimeEvent.NewMessage -> {
                val msg = event.message.let { incoming ->
                    if (keepsStandaloneReasoning()) incoming
                    else incoming.copy(reasoningContent = null)
                }
                // 过滤进度卡片（thinking_card），不展示在聊天列表
                if (msg.isThinkingCard && !msg.isAgentContextSummary()) return
                _messages.value = mergeRealtimeNewMessage(
                    current = _messages.value,
                    incoming = msg,
                    isSending = _sending.value,
                    streamingId = streamingId
                )
                if (!msg.isUser) {
                    if (!isLocalMode) _sending.value = false
                    if (!isLocalMode) {
                        scheduleTtsForMessage(msg)
                    }
                    if (event.completesForeground) completeLocalForeground()
                }
            }
            is RealtimeEvent.Filtered -> {
                if (!isLocalMode) _sending.value = false
                showToast(event.message ?: string(R.string.chat_message_filtered))
                if (event.completesForeground) completeLocalForeground()
            }
            is RealtimeEvent.ModelRecovery -> showModelRecoveryToast(event)
            is RealtimeEvent.Error -> {
                if (!isLocalMode) _sending.value = false
                showError(event.message)
                if (event.completesForeground) completeLocalForeground()
            }
            is RealtimeEvent.Usage -> {
                // 本地模式 token 用量已由 LocalRepository 保存到消息，UI 无需额外处理
            }
            is RealtimeEvent.ExecConfirmationRequired -> {
                val request = event.request
                if (request.sessionId.isBlank() || request.sessionId == currentSessionId) {
                    if (!isLocalMode) _sending.value = false
                    _messages.value = _messages.value.filter { it.id != streamingId }
                    _execConfirmation.value = request.copy(
                        sessionId = request.sessionId.ifBlank { currentSessionId }
                    )
                }
            }
            is RealtimeEvent.AskUserQuestionRequired -> {
                // 本地 ask_user_question：AI 提问后在会话界面弹窗收集回答
                val request = event.request
                if (request.sessionId.isBlank() || request.sessionId == currentSessionId) {
                    _askUserQuestion.value = request.copy(
                        sessionId = request.sessionId.ifBlank { currentSessionId }
                    )
                }
            }
            is RealtimeEvent.PluginInstallConfirmationRequired -> {
                // 本地第三方插件安装确认：AI 安装工作区 ZIP 后弹同意弹窗（协议 + 权限勾选）
                val request = event.request
                if (request.sessionId.isBlank() || request.sessionId == currentSessionId) {
                    _pluginInstallConfirmation.value = request.copy(
                        sessionId = request.sessionId.ifBlank { currentSessionId }
                    )
                }
            }
            is RealtimeEvent.ExecConfirmationResolved -> {
                if (event.sessionId.isNullOrBlank() || event.sessionId == currentSessionId) {
                    if (!isLocalMode) _sending.value = false
                    _execConfirmation.value = null
                }
            }
            is RealtimeEvent.ThinkingCardUpdate -> {
                // 本地 Agent 的首张卡片可能早于 loadSession 返回；此时以卡片自身的 isAgent
                // 标记为准，不能因为 _session 暂时为空而丢掉整轮进度事件。
                if (shouldApplyThinkingCardUpdate(_session.value?.sessionMode, event.card.isAgent)) {
                    val card = if (
                        event.card.isAgent &&
                        isReasoningEnabled() &&
                        streamingReasoning.isNotBlank()
                    ) {
                        enrichAgentThinkingCard(event.card, streamingReasoning.toString())
                    } else event.card
                    applyThinkingCardUpdate(card)
                    if (!isLocalMode) _sending.value = !event.card.isComplete
                }
            }
            is RealtimeEvent.ContextCompressionStatus -> {
                if (event.sessionId == currentSessionId) {
                    runtime.applyContextCompressionNotice(
                        inProgress = event.inProgress,
                        anchorContent = event.anchorContent,
                        memorySummarizing = event.memorySummarizing
                    )
                    if (!event.inProgress && event.compressed) loadMessages()
                }
            }
            is RealtimeEvent.AgentTodosUpdated -> {
                if (event.sessionId == currentSessionId) {
                    _agentTodos.value = event.todos
                }
            }
            is RealtimeEvent.AgentGoalUpdated -> {
                if (event.sessionId == currentSessionId) {
                    _agentGoal.value = event.goal
                }
            }
            is RealtimeEvent.AgentSpecUpdated -> {
                if (event.sessionId == currentSessionId) {
                    _agentSpec.value = event.spec
                }
            }
            is RealtimeEvent.HookNotificationEvent -> {
                // Hook 触发通知：仅处理当前会话的通知（与远程模式 conversationId 路由一致）
                val notif = event.notification
                if (notif.conversationId.isNullOrBlank() || notif.conversationId == currentSessionId) {
                    addHookNotification(notif)
                }
            }
            is RealtimeEvent.SessionRenamed -> {
                // 本地/远程自动命名：更新当前会话标题
                if (event.sessionId == currentSessionId) {
                    _session.value = _session.value?.copy(name = event.newName)
                }
            }
            is RealtimeEvent.AutoSkillDistillStatus -> {
                // 自动技能沉淀的进行中/完成提示（本地后台审查发出）
                runtime.applyAutoSkillNotice(event.notice)
            }
            is RealtimeEvent.AutoMemoryStatus -> {
                // 自动长期记忆的进行中/完成提示（本地后台抽取发出）
                runtime.applyAutoMemoryNotice(event.notice)
            }
            is RealtimeEvent.ForegroundComplete -> completeLocalForeground()
            is RealtimeEvent.ReplyPostProcessed -> {
                if (
                    isLocalMode &&
                    event.sessionId == currentSessionId
                ) {
                    event.contents
                        .filter(String::isNotBlank)
                        .distinct()
                        .forEach(::scheduleTtsForLatestAssistant)
                }
            }
        }
    }

    /** 故障转移 / 兼容重试提示：走系统 Toast，不打断流式回复。 */
    private fun showModelRecoveryToast(event: RealtimeEvent.ModelRecovery) {
        val failed = event.retriedModel?.takeIf(String::isNotBlank)
        val active = event.activeModel?.takeIf(String::isNotBlank)
        showToast(
            when (event.kind) {
                RealtimeEvent.ModelRecovery.RecoveryKind.FAILOVER ->
                    if (failed != null && active != null) {
                        string(R.string.chat_model_failover_toast, failed, active)
                    } else {
                        string(R.string.chat_model_failover_toast_short)
                    }
                RealtimeEvent.ModelRecovery.RecoveryKind.RETRY ->
                    if (failed != null) {
                        string(R.string.chat_model_retry_toast, failed)
                    } else {
                        string(R.string.chat_model_retry_toast_short)
                    }
            }
        )
    }

    /**
     * 添加 hook 通知到列表，5 秒后自动移除（与原仓库前端 5s 超时一致）。
     * 最多保留 5 条，超出时移除最旧的。
     */
    private fun addHookNotification(notif: com.nekobot.app.data.remote.HookNotification) {
        val current = _hookNotifications.value.toMutableList()
        current.add(notif)
        if (current.size > 5) {
            current.removeAt(0)
        }
        _hookNotifications.value = current
        // 5 秒后自动移除
        ServiceContainer.applicationScope.launch {
            kotlinx.coroutines.delay(5000)
            _hookNotifications.value = _hookNotifications.value.filter { it !== notif }
        }
    }

    /** 手动移除 hook 通知（用户点击关闭按钮） */
    fun dismissHookNotification(notif: com.nekobot.app.data.remote.HookNotification) {
        _hookNotifications.value = _hookNotifications.value.filter { it !== notif }
    }

    /** 提交命令授权结果；Socket 断开时保留弹窗，允许用户稍后重试。 */
    fun respondToExecConfirmation(authorization: ExecAuthorization) {
        val request = _execConfirmation.value ?: return
        val sessionId = request.sessionId.ifBlank { currentSessionId }
        val submitted = if (isLocalMode) {
            unified.respondToLocalExecConfirmation(
                requestId = request.requestId,
                authorization = authorization,
                sessionId = sessionId
            )
        } else {
            socket.respondToExecConfirmation(
                requestId = request.requestId,
                authorization = authorization,
                sessionId = sessionId
            )
        }
        if (!submitted) {
            // 拒绝是安全默认值：即使断线无法回传，也允许关闭弹窗；
            // 未获明确授权的服务端 pending command 不会自动执行。
            if (!authorization.approved) {
                _execConfirmation.value = null
                _sending.value = false
            }
            showError(string(R.string.chat_exec_confirm_socket_disconnected))
            return
        }
        _execConfirmation.value = null
        restorePendingAttention(sessionId)
        _sending.value = true
        showToast(
            string(
                when (authorization) {
                    ExecAuthorization.Reject -> R.string.chat_exec_confirm_rejected
                    ExecAuthorization.Once -> R.string.chat_exec_confirm_approved
                    ExecAuthorization.Always -> R.string.chat_exec_confirm_always_approved
                }
            )
        )
    }

    /** 提交 ask_user_question 的用户回答，解除 AI 工具循环的挂起等待。 */
    fun respondToAskUserQuestion(answers: List<com.nekobot.app.data.local.ai.AskUserQuestionAnswer>) {
        val request = _askUserQuestion.value ?: return
        val sessionId = request.sessionId.ifBlank { currentSessionId }
        val submitted = unified.respondToAskUserQuestion(
            requestId = request.requestId,
            sessionId = sessionId,
            answers = answers
        )
        _askUserQuestion.value = null
        if (submitted) {
            _sending.value = true
            showToast(string(R.string.chat_ask_question_answered))
        } else {
            // requestId 已失效（超时/停止后残留），提示后关闭弹窗即可
            showError(string(R.string.chat_ask_question_expired))
        }
    }

    /**
     * 提交第三方插件安装确认，解除 Agent 工具循环的挂起等待。
     *
     * @param grantedPermissions 用户勾选并授权的权限集合；null 表示拒绝安装。
     */
    fun respondToPluginInstallConfirmation(grantedPermissions: Set<String>?) {
        val request = _pluginInstallConfirmation.value ?: return
        val sessionId = request.sessionId.ifBlank { currentSessionId }
        val submitted = unified.respondToLocalPluginInstallConfirmation(
            requestId = request.requestId,
            sessionId = sessionId,
            grantedPermissions = grantedPermissions
        )
        _pluginInstallConfirmation.value = null
        if (submitted) {
            _sending.value = true
            showToast(
                string(
                    if (grantedPermissions != null) {
                        R.string.chat_plugin_install_approved
                    } else {
                        R.string.chat_plugin_install_rejected
                    }
                )
            )
        } else {
            // requestId 已失效（超时/停止后残留），提示后关闭弹窗即可
            showError(string(R.string.chat_plugin_install_expired))
        }
    }

    /** 跳过 ask_user_question 提问：AI 收到 cancelled 结果后自行继续。 */
    fun skipAskUserQuestion() {
        val request = _askUserQuestion.value ?: return
        val sessionId = request.sessionId.ifBlank { currentSessionId }
        unified.cancelAskUserQuestion(
            requestId = request.requestId,
            sessionId = sessionId
        )
        _askUserQuestion.value = null
        showToast(string(R.string.chat_ask_question_skipped))
    }

    /** 会话资料已返回：首屏就绪的一半（失败也视为返回，避免空态一直转圈）。 */
    private fun markInitialSessionReady(sessionId: String) {
        if (sessionId != currentSessionId || initialSessionReady) return
        initialSessionReady = true
        _initialDataReady.value = initialSessionReady && initialMessagesReady
    }

    /** 首屏消息已返回（或已确认无需加载）：另一半就绪。 */
    private fun markInitialMessagesReady(sessionId: String) {
        if (sessionId != currentSessionId || initialMessagesReady) return
        initialMessagesReady = true
        _initialDataReady.value = initialSessionReady && initialMessagesReady
    }

    /** 加载会话信息。 */
    private fun loadSession(sessionId: String) {
        launchResult(
            block = { unified.getSession(sessionId) },
            onSuccess = {
                // 双栏复用同一 VM 时旧会话的请求可能晚于切换返回，丢弃以免覆盖新会话资料。
                if (currentSessionId != sessionId) return@launchResult
                val companionJustResolved = _session.value?.companionMode != true && it?.companionMode == true
                _session.value = it
                // Session and message loads run in parallel on entry. Re-read saved reasoning
                // if the first page arrived before the companion mode was known.
                if (companionJustResolved && runtime.shouldLoadPersistedMessagesOnEntry()) loadMessages()
                // Agent 任务列表：进入会话时从持久化数据恢复
                _agentTodos.value = com.nekobot.app.data.model.AgentTodo.fromJsonList(it?.agentTodos)
                // Agent 会话目标与规格任务：进入会话时从持久化数据恢复
                _agentGoal.value = it?.agentGoal?.takeIf(String::isNotBlank)
                _agentSpec.value = com.nekobot.app.data.model.AgentSessionSpec.fromJson(it?.agentSpec)
                if (it?.sessionMode.equals("group", ignoreCase = true)) {
                    loadGroupCharacters(it?.characterIds.orEmpty())
                } else {
                    _groupCharacters.value = emptyList()
                }
                // 会话模式就绪后重试一次：进入会话时可能已有排队的待发送消息
                maybeAutoSendQueuedMessage()
                // 剧情模式：立即标记加载中，避免输入框先出现再消失的滑动动画
                if ((it?.companionMode != true && it?.plotMode == true)) {
                    _plotChoicesLoading.value = true
                    ServiceContainer.applicationScope.launch {
                        if (isLocalMode) loadLocalPlotChoices() else loadPlotChoices()
                    }
                }
                markInitialSessionReady(sessionId)
            },
            onError = { message ->
                showError(message)
                markInitialSessionReady(sessionId)
            }
        )
    }

    /**
     * 刷新当前会话信息（用于角色卡立绘变更后同步头像，或改名后同步标题）。
     * [reloadMessages] 为 false 时只更新会话资料，不重拉消息列表。
     * 生成中或延迟回复未完成时也不重拉。
     */
    fun refreshSession(reloadMessages: Boolean = true) {
        val sid = currentSessionId.takeIf { it.isNotBlank() } ?: return
        if (reloadMessages && !runtime.hasActiveGeneration() && !runtime.delayReply.hasPending()) {
            loadMessages()
        }
        launchResult(
            block = { unified.getSession(sid) },
            onSuccess = { latest ->
                if (sid != currentSessionId) return@launchResult
                _session.value = latest
                if (latest?.sessionMode.equals("group", ignoreCase = true)) {
                    loadGroupCharacters(latest?.characterIds.orEmpty())
                }
            }
        )
    }

    /**
     * 加载消息列表。
     *
     * 只拉取最近一页（[MESSAGE_PAGE_SIZE]），已通过向上翻页加载的更早历史前缀
     * 会被保留并参与合并；AI 上下文等完整历史读取不经过这里。
     */
    fun loadMessages() {
        if (currentSessionId.isBlank()) return
        val requestedSessionId = currentSessionId
        val target = runtime
        launchResult(
            block = { unified.listRecentMessages(requestedSessionId, MESSAGE_PAGE_SIZE) },
            onSuccess = { page ->
                if (currentSessionId == requestedSessionId && runtime === target) {
                val fresh = page.messages
                // tool_call_history 只供模型恢复上下文，聊天 UI 不读取也不持有这份大对象。
                val uiFresh = fresh.map { message ->
                    if (message.toolCallHistory != null) message.copy(toolCallHistory = null) else message
                }
                val hasAgentCards = uiFresh.any { message ->
                    message.thinkingCards.orEmpty().any(ThinkingCard::isAgent)
                }
                val showStandaloneReasoning =
                    _session.value?.companionMode == true || (keepsStandaloneReasoning() && !hasAgentCards)
                // 合并：保留现有 thinking_cards，避免被刷新覆盖（对齐原仓库 nbot-methods.js:6221）
                val current = _messages.value.map { message ->
                    if (showStandaloneReasoning || message.isUser) message
                    else message.copy(reasoningContent = null)
                }
                val byId = current.associateBy { it.id }
                val byUserContent = current.filter { it.isUser }
                    .associateBy { it.content to it.timestamp }
                // 当前 UI 中非占位的 assistant 消息（按内容+时间戳匹配，避免刚生成的回复被 fresh 覆盖丢失）
                val currentAssistantByContent = current
                    .filter { !it.isUser && it.id != streamingId && !it.content.isNullOrBlank() }
                    .associateBy { it.content to it.timestamp }

                val merged = uiFresh
                    .filterNot { msg -> msg.isThinkingCard && !msg.isAgentContextSummary() }
                    .map { message ->
                        if (showStandaloneReasoning || message.isUser) message
                        else message.copy(reasoningContent = null)
                    }
                    .map { newMsg ->
                    // 历史加载的 thinking_cards 必定已完成（否则为数据不一致），
                    // 强制最后一张卡片 isComplete=true，避免重进会话还在转圈
                    var normalizedCardsChanged = false
                    val normalizedCards = newMsg.thinkingCards?.map { card ->
                        if (!card.isComplete) {
                            normalizedCardsChanged = true
                            card.copy(isComplete = true)
                        } else card
                    }
                    val withCards = if (normalizedCardsChanged && normalizedCards != null) {
                        newMsg.copy(thinkingCards = normalizedCards)
                    } else newMsg

                    val existing = withCards.id?.let { byId[it] }
                    val mergedCards = mergeThinkingCardReasoning(
                        freshCards = withCards.thinkingCards,
                        currentCards = existing?.thinkingCards
                    )
                    val mergedCard = if (mergedCards !== withCards.thinkingCards) {
                        withCards.copy(thinkingCards = mergedCards)
                    } else withCards
                    val mergedAudio = if (
                        mergedCard.audioUrl.isNullOrBlank() &&
                        !existing?.audioUrl.isNullOrBlank()
                    ) {
                        mergedCard.copy(audioUrl = existing?.audioUrl)
                    } else mergedCard
                    // 兜底：按 user 消息内容+时间戳匹配（乐观消息无 id，被服务器消息替换时保留 thinking_cards）
                    if (mergedAudio.thinkingCards == null && mergedAudio.isUser) {
                        val key = mergedAudio.content to mergedAudio.timestamp
                        byUserContent[key]?.thinkingCards?.let { tc ->
                            mergedAudio.copy(thinkingCards = tc)
                        } ?: mergedAudio
                    } else mergedAudio
                }

                // 分页：refresh 只返回最近一页，必须保留此前向上翻页加载的更早历史前缀，
                // 否则用户翻过的历史会被整段丢掉；hasOlder 只在没有前缀时用本页结论刷新。
                val olderPrefix = olderMessagesPrefixOf(current, uiFresh)
                if (olderPrefix.isEmpty()) {
                    target.hasOlderMessages.value = page.hasMore
                }
                val prefixIds = olderPrefix.mapNotNullTo(HashSet()) { it.id?.takeIf(String::isNotBlank) }
                val mergedIds = merged.mapNotNullTo(HashSet()) { it.id?.takeIf(String::isNotBlank) }

                // 保留 current 中 fresh 没有的 assistant 消息（刚生成的回复可能因 Room 异步竞态未被 fresh 包含）
                val freshAssistantKeys = merged
                    .filter { !it.isUser && !it.content.isNullOrBlank() }
                    .associateBy { it.content to it.timestamp }
                    .keys
                val freshAssistantContents = merged
                    .filter { !it.isUser && !it.content.isNullOrBlank() }
                    .mapTo(mutableSetOf()) { it.content }
                val orphanAssistants = currentAssistantByContent.values.filter { msg ->
                    // 已加载的更早历史前缀不算孤儿（合并时会原样保留在前缀中）
                    val idAlreadyLoaded = msg.id?.let { it in mergedIds || it in prefixIds } == true
                    // 用户已删除的消息不算孤儿，禁止被兜底逻辑重新加回列表
                    val userDeleted = msg.id?.let(runtime.deletedMessageIds::contains) == true
                    !idAlreadyLoaded && !userDeleted &&
                        (msg.content to msg.timestamp) !in freshAssistantKeys &&
                        !(msg.id?.startsWith(STREAM_FALLBACK_PREFIX) == true &&
                            msg.content in freshAssistantContents)
                }

                val delayedBubbles = target.delayReply.pendingMessages().map { pending ->
                    current.firstOrNull { it.id == pending.bubbleId } ?: Message(
                        id = pending.bubbleId,
                        role = "user",
                        content = pending.content,
                        timestamp = pending.timestamp
                    )
                }
                val nextMessages = deduplicateMessagesById(
                    mergeDelayedReplyBubbles(
                        olderPrefix +
                            (if (orphanAssistants.isEmpty()) merged else merged + orphanAssistants),
                        delayedBubbles
                    )
                )
                _messages.value = nextMessages
                val nextTtsStates = _ttsStates.value.toMutableMap()
                nextMessages.forEach { msg ->
                    val messageId = msg.id
                    if (!messageId.isNullOrBlank() && !msg.audioUrl.isNullOrBlank()) {
                        nextTtsStates[messageId] = MessageTtsUiState(MessageTtsStatus.Ready)
                    }
                }
                _ttsStates.value = nextTtsStates
                markInitialMessagesReady(requestedSessionId)
                }
            },
            onError = { message ->
                showError(message)
                markInitialMessagesReady(requestedSessionId)
            }
        )
    }

    /**
     * 向上分页：加载比当前已加载窗口更早的一页历史消息，插入到列表头部。
     *
     * 游标取当前最早一条已加载消息（本地模式由 Room 以 `(created_at, rowid)` 精确解析），
     * 只补"更早"区间、不重复；失败保留"还有更早历史"状态，用户再次滚到顶部可重试。
     */
    fun loadOlderMessages() {
        val requestedSessionId = currentSessionId
        if (requestedSessionId.isBlank()) return
        val target = runtime
        if (!target.hasOlderMessages.value || target.loadingOlderMessages.value) return
        val oldestMessageId = _messages.value.firstOrNull { !it.id.isNullOrBlank() }?.id ?: return
        target.loadingOlderMessages.value = true
        viewModelScope.launch {
            try {
                val res = unified.listMessagesBefore(requestedSessionId, oldestMessageId, MESSAGE_PAGE_SIZE)
                when (res) {
                    is Resource.Success -> {
                        if (currentSessionId == requestedSessionId && runtime === target) {
                            val older = res.data.messages
                            if (older.isNotEmpty()) {
                                _messages.value = deduplicateMessagesById(older + _messages.value)
                            }
                            // 空页说明游标已失效（例如历史被清空），直接结束分页避免死循环重试
                            target.hasOlderMessages.value = res.data.hasMore && older.isNotEmpty()
                        }
                    }
                    is Resource.Error -> showToast(res.message)
                    is Resource.Loading -> Unit
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                showToast(e.message ?: string(R.string.common_unknown_error))
            } finally {
                target.loadingOlderMessages.value = false
            }
        }
    }

    private data class ActiveTtsConfig(
        val modelId: String?,
        val voice: String,
        val speed: Float,
        val pitch: Float,
        val volume: Float
    )

    private fun activeTtsConfig(
        session: Session? = _session.value,
        requireEnabled: Boolean = true
    ): ActiveTtsConfig? {
        val config = session?.ttsConfig
            ?.takeIf { it.isJsonObject }
            ?.asJsonObject
        if (config == null) {
            return if (requireEnabled) null else ActiveTtsConfig(
                modelId = null,
                voice = "",
                speed = 1f,
                pitch = 1f,
                volume = 1f
            )
        }
        val enabled = runCatching {
            config.get("enabled")?.takeIf { !it.isJsonNull }?.asBoolean
        }.getOrNull() == true
        if (requireEnabled && !enabled) return null

        fun stringValue(name: String): String? = runCatching {
            config.get(name)?.takeIf { !it.isJsonNull }?.asString?.trim()
        }.getOrNull()?.takeIf { it.isNotBlank() }

        fun floatValue(name: String): Float = runCatching {
            config.get(name)?.takeIf { !it.isJsonNull }?.asFloat
        }.getOrNull()?.takeIf { it > 0f } ?: 1f

        return ActiveTtsConfig(
            modelId = stringValue("model_id"),
            voice = stringValue("voice").orEmpty(),
            speed = floatValue("speed"),
            pitch = floatValue("pitch"),
            volume = floatValue("volume")
        )
    }

    /**
     * 每次回复结束都从真实仓库读取最新会话配置。
     *
     * 聊天 ViewModel 会在进入会话详情页时保留，若只读 [_session]，返回聊天页后的第一条回复
     * 仍会使用切换 TTS 前的旧快照，造成开关延迟一轮生效。
     */
    private suspend fun resolveLatestTtsConfig(
        sessionId: String,
        requireEnabled: Boolean = true
    ): ActiveTtsConfig? {
        val latest = when (val result = unified.getSession(sessionId)) {
            is Resource.Success -> result.data
            else -> null
        }
        if (latest != null) {
            if (currentSessionId == sessionId) _session.value = latest
            return activeTtsConfig(latest, requireEnabled)
        }
        return activeTtsConfig(requireEnabled = requireEnabled)
    }

    /**
     * 远程端会在助手消息落库后异步生成会话标题。TTS 若立刻发起第二个模型请求，
     * 部分单并发服务会让标题请求失败；因此默认标题尚未更新时先等待重命名事件/REST 状态。
     * 最多等待 30 秒，超时后仍继续生成语音，避免标题服务异常时永久阻塞 TTS。
     */
    private suspend fun waitForRemoteAutoTitle(sessionId: String) {
        if (isLocalMode || !isAutoGeneratedTitlePending(_session.value?.name)) return
        repeat(60) {
            if (!isAutoGeneratedTitlePending(_session.value?.name)) return
            kotlinx.coroutines.delay(500)
            val latest = when (val result = unified.getSession(sessionId)) {
                is Resource.Success -> result.data
                else -> null
            } ?: return@repeat
            if (currentSessionId == sessionId) {
                _session.value = latest
            }
            if (!isAutoGeneratedTitlePending(latest.name)) return
        }
    }

    /** Room 是事实来源；仅当该会话没有活跃内存 Job 时，把 running 记录解释为进程中断。 */
    private fun observeAgentRecovery(sessionId: String) {
        agentRecoveryJob?.cancel()
        _agentRecovery.value = null
        if (!isLocalMode) return
        val target = runtime
        val runFlow = unified.observeLocalAgentRun(sessionId) ?: return
        agentRecoveryJob = viewModelScope.launch {
            combine(runFlow, target.sending) { run, _ ->
                run?.toRecoveryState(target.hasActiveGeneration())
            }.collect { state ->
                if (currentSessionId == sessionId && runtime === target) {
                    _agentRecovery.value = state
                }
            }
        }
    }

    private fun updateTtsState(
        target: ChatSessionState,
        messageId: String,
        state: MessageTtsUiState?
    ) {
        val next = target.ttsStates.value.toMutableMap()
        if (state == null) next.remove(messageId) else next[messageId] = state
        target.ttsStates.value = next
    }

    /** 正文或候选被编辑/切换后作废本地语音：取消进行中的 TTS 任务并提示可重新生成。 */
    private fun invalidateLocalMessageTts(messageId: String, hadAudio: Boolean) {
        val target = runtime
        var wasActive = false
        for (key in listOf(messageId, "_tts_regenerate_$messageId", "_live_tts_prepare_$messageId")) {
            val job = target.ttsJobs.remove(key)
            if (job != null && job.isActive) wasActive = true
            job?.cancel()
        }
        val prevStatus = target.ttsStates.value[messageId]?.status
        if (hadAudio || wasActive || prevStatus == MessageTtsStatus.Ready || prevStatus == MessageTtsStatus.Generating) {
            updateTtsState(target, messageId, MessageTtsUiState(MessageTtsStatus.Stale))
        }
    }

    private fun isPersistedAssistantMessage(message: Message): Boolean {
        val id = message.id
        return !message.isUser &&
            !message.isThinkingCard &&
            !message.content.isNullOrBlank() &&
            !id.isNullOrBlank() &&
            id != streamingId &&
            !id.startsWith(STREAM_FALLBACK_PREFIX)
    }

    /**
     * Socket/本地流结束时真实消息 id 可能尚未回到 UI，因此短暂轮询持久层；
     * 找到对应助手消息后再启动 TTS，避免把音频挂到临时占位消息上。
     */
    private fun scheduleTtsForLatestAssistant(
        finalContent: String? = null,
        excludedMessageIds: Set<String> = emptySet(),
        requireTtsEnabled: Boolean = true
    ) {
        val target = runtime
        val sessionId = currentSessionId
        if (sessionId.isBlank()) return
        val expectedContent = finalContent?.trim().orEmpty()

        fun findCandidate(messages: List<Message>): Message? {
            val eligible = messages.filter {
                isPersistedAssistantMessage(it) && it.id !in excludedMessageIds
            }
            return if (expectedContent.isNotBlank()) {
                eligible.lastOrNull { it.displayContent.trim() == expectedContent }
            } else {
                eligible.lastOrNull()
            }
        }

        val lookupKey = "_tts_lookup_${expectedContent.hashCode()}_${excludedMessageIds.hashCode()}_$requireTtsEnabled"
        if (target.ttsJobs[lookupKey]?.isActive == true) return
        val lookupJob = ServiceContainer.applicationScope.launch(
            start = kotlinx.coroutines.CoroutineStart.LAZY
        ) {
            val config = resolveLatestTtsConfig(sessionId, requireTtsEnabled) ?: return@launch
            findCandidate(target.messages.value)?.let {
                val force = !requireTtsEnabled &&
                    it.id?.let(target.ttsStates.value::get)?.status == MessageTtsStatus.Error
                startMessageTts(
                    target,
                    sessionId,
                    it,
                    config,
                    force = force,
                    waitForAutoTitle = requireTtsEnabled
                )
                return@launch
            }
            repeat(20) {
                val candidate = when (val result = unified.listRecentMessages(sessionId, 24)) {
                    is Resource.Success -> findCandidate(result.data.messages)
                    else -> null
                }
                if (candidate != null) {
                    val existing = target.messages.value.firstOrNull { it.id == candidate.id }
                    val mergedCandidate = candidate.copy(
                        audioUrl = candidate.audioUrl ?: existing?.audioUrl,
                        thinkingCards = candidate.thinkingCards ?: existing?.thinkingCards
                    )
                    target.messages.value = target.messages.value
                        .filterNot { existing ->
                            existing.id?.startsWith(STREAM_FALLBACK_PREFIX) == true &&
                                existing.content == candidate.content
                        }
                        .let { current ->
                            if (current.any { it.id == candidate.id }) {
                                current.map { if (it.id == candidate.id) mergedCandidate else it }
                            } else {
                                current + mergedCandidate
                            }
                        }
                    val force = !requireTtsEnabled &&
                        mergedCandidate.id?.let(target.ttsStates.value::get)?.status == MessageTtsStatus.Error
                    startMessageTts(
                        target,
                        sessionId,
                        mergedCandidate,
                        config,
                        force = force,
                        waitForAutoTitle = requireTtsEnabled
                    )
                    return@launch
                }
                kotlinx.coroutines.delay(250)
            }
        }
        target.ttsJobs[lookupKey] = lookupJob
        lookupJob.invokeOnCompletion {
            target.ttsJobs.remove(lookupKey, lookupJob)
            ChatSessionManager.pruneIfIdle(target.sessionId)
        }
        lookupJob.start()
    }

    private fun scheduleTtsForMessage(message: Message?) {
        if (message == null) return
        if (!isPersistedAssistantMessage(message)) {
            scheduleTtsForLatestAssistant(message.content)
            return
        }
        val target = runtime
        val sessionId = currentSessionId
        val messageId = message.id ?: return
        if (!message.audioUrl.isNullOrBlank()) {
            updateTtsState(target, messageId, MessageTtsUiState(MessageTtsStatus.Ready))
            return
        }
        if (
            target.ttsStates.value[messageId] != null ||
            target.ttsJobs[messageId]?.isActive == true
        ) return

        val prepareKey = "_tts_prepare_$messageId"
        if (target.ttsJobs[prepareKey]?.isActive == true) return
        val prepareJob = ServiceContainer.applicationScope.launch(
            start = kotlinx.coroutines.CoroutineStart.LAZY
        ) {
            val config = resolveLatestTtsConfig(sessionId) ?: return@launch
            startMessageTts(target, sessionId, message, config)
        }
        target.ttsJobs[prepareKey] = prepareJob
        prepareJob.invokeOnCompletion {
            target.ttsJobs.remove(prepareKey, prepareJob)
            ChatSessionManager.pruneIfIdle(target.sessionId)
        }
        prepareJob.start()
    }

    private fun startMessageTts(
        target: ChatSessionState,
        sessionId: String,
        message: Message,
        config: ActiveTtsConfig,
        force: Boolean = false,
        waitForAutoTitle: Boolean = true
    ) {
        val messageId = message.id ?: return
        val text = prepareTtsText(message.displayContent)
        if (text.isBlank() || sessionId.isBlank()) return

        if (!force) {
            if (!message.audioUrl.isNullOrBlank()) {
                updateTtsState(target, messageId, MessageTtsUiState(MessageTtsStatus.Ready))
                return
            }
            if (target.ttsStates.value[messageId] != null) return
        }
        if (target.ttsJobs[messageId]?.isActive == true) return

        updateTtsState(target, messageId, MessageTtsUiState(MessageTtsStatus.Generating))
        if (force) {
            target.messages.value = target.messages.value.map {
                if (it.id == messageId) it.copy(audioUrl = null) else it
            }
        }

        val localMode = isLocalMode
        val ttsJob = ServiceContainer.applicationScope.launch(
            start = kotlinx.coroutines.CoroutineStart.LAZY
        ) {
            try {
                if (waitForAutoTitle) waitForRemoteAutoTitle(sessionId)
                val audioUrl = if (localMode) {
                    when (
                        val result = unified.synthesizeAudio(
                            text = text,
                            voice = config.voice.takeIf { it.isNotBlank() },
                            speed = config.speed,
                            pitch = config.pitch,
                            volume = config.volume,
                            modelId = config.modelId
                        )
                    ) {
                        is Resource.Success -> result.data.cacheUri
                        is Resource.Error -> throw IllegalStateException(result.message)
                        is Resource.Loading -> throw IllegalStateException(string(R.string.tts_synthesis_incomplete))
                    }
                } else {
                    when (
                        val result = unified.synthesizeRemoteTts(
                            TtsPreviewRequest(
                                text = text,
                                modelId = config.modelId,
                                voice = config.voice,
                                speed = config.speed,
                                pitch = config.pitch,
                                volume = config.volume
                            )
                        )
                    ) {
                        is Resource.Success -> {
                            val response = result.data
                            if (response.success != true || response.audioUrl.isNullOrBlank()) {
                                throw IllegalStateException(response.message ?: string(R.string.tts_no_audio_returned))
                            }
                            response.audioUrl
                        }
                        is Resource.Error -> throw IllegalStateException(result.message)
                        is Resource.Loading -> throw IllegalStateException(string(R.string.tts_synthesis_incomplete))
                    }
                }

                // 合成期间若正文被编辑或候选已切换，丢弃旧音频，防止「看着新版、听到旧版」。
                val currentMsg = target.messages.value.firstOrNull { it.id == messageId }
                if (currentMsg == null || prepareTtsText(currentMsg.displayContent) != text ||
                    (currentMsg.variantIndex ?: 0) != (message.variantIndex ?: 0)
                ) {
                    if (currentMsg != null && currentMsg.audioUrl.isNullOrBlank()) {
                        updateTtsState(target, messageId, MessageTtsUiState(MessageTtsStatus.Stale))
                    }
                    return@launch
                }

                target.messages.value = target.messages.value.map {
                    if (it.id == messageId) it.copy(audioUrl = audioUrl) else it
                }
                updateTtsState(target, messageId, MessageTtsUiState(MessageTtsStatus.Ready))

                when (val saved = unified.updateMessageAudioUrl(sessionId, messageId, audioUrl)) {
                    is Resource.Error -> android.util.Log.w(
                        "ChatTts",
                        "音频已生成，但保存到消息失败: ${saved.message}"
                    )
                    else -> Unit
                }
            } catch (e: Exception) {
                updateTtsState(
                    target,
                    messageId,
                    MessageTtsUiState(
                        status = MessageTtsStatus.Error,
                        error = e.message ?: string(R.string.tts_synthesis_failed)
                    )
                )
            }
        }
        target.ttsJobs[messageId] = ttsJob
        ttsJob.invokeOnCompletion {
            target.ttsJobs.remove(messageId, ttsJob)
            ChatSessionManager.pruneIfIdle(target.sessionId)
        }
        ttsJob.start()
    }

    /** 手动重试当前消息的 TTS，并立即切回“生成中”动画。 */
    fun regenerateMessageTts(message: Message) {
        if (!isPersistedAssistantMessage(message)) return
        val target = runtime
        val sessionId = currentSessionId
        val messageId = message.id ?: return
        val prepareKey = "_tts_regenerate_$messageId"
        if (target.ttsJobs[prepareKey]?.isActive == true) return
        val prepareJob = ServiceContainer.applicationScope.launch(
            start = kotlinx.coroutines.CoroutineStart.LAZY
        ) {
            val config = resolveLatestTtsConfig(sessionId)
            if (config == null) {
                updateTtsState(
                    target,
                    messageId,
                    MessageTtsUiState(MessageTtsStatus.Error, string(R.string.tts_session_disabled))
                )
                return@launch
            }
            startMessageTts(target, sessionId, message, config, force = true)
        }
        target.ttsJobs[prepareKey] = prepareJob
        prepareJob.invokeOnCompletion {
            target.ttsJobs.remove(prepareKey, prepareJob)
            ChatSessionManager.pruneIfIdle(target.sessionId)
        }
        prepareJob.start()
    }

    /**
     * Live 对话始终需要语音输出，因此即使普通会话的自动 TTS 开关关闭，
     * 也会使用当前会话参数和已配置的 purpose=tts 模型生成并持久化音频。
     */
    fun prepareMessageTtsForLive(message: Message) {
        val target = runtime
        val sessionId = currentSessionId
        if (sessionId.isBlank() || message.isUser || message.displayContent.isBlank()) return

        if (!isPersistedAssistantMessage(message)) {
            scheduleTtsForLatestAssistant(
                finalContent = message.displayContent,
                requireTtsEnabled = false
            )
            return
        }

        val messageId = message.id ?: return
        if (!message.audioUrl.isNullOrBlank()) {
            updateTtsState(target, messageId, MessageTtsUiState(MessageTtsStatus.Ready))
            return
        }
        if (target.ttsJobs[messageId]?.isActive == true) return

        val prepareKey = "_live_tts_prepare_$messageId"
        if (target.ttsJobs[prepareKey]?.isActive == true) return
        val prepareJob = ServiceContainer.applicationScope.launch(
            start = kotlinx.coroutines.CoroutineStart.LAZY
        ) {
            val config = resolveLatestTtsConfig(sessionId, requireEnabled = false) ?: return@launch
            val force = target.ttsStates.value[messageId]?.status == MessageTtsStatus.Error
            startMessageTts(
                target,
                sessionId,
                message,
                config,
                force = force,
                waitForAutoTitle = false
            )
        }
        target.ttsJobs[prepareKey] = prepareJob
        prepareJob.invokeOnCompletion {
            target.ttsJobs.remove(prepareKey, prepareJob)
            ChatSessionManager.pruneIfIdle(target.sessionId)
        }
        prepareJob.start()
    }

    /** 使用 purpose=live 的 Realtime 模型执行一轮原生语音对话。 */
    internal fun startRealtimeLiveTurn(
        pcm16: ByteArray,
        callbacks: LiveRealtimeTurnCallbacks
    ) {
        val sessionId = currentSessionId
        if (sessionId.isBlank() || pcm16.isEmpty()) return
        launchLiveTurn(flowOf(pcm16), callbacks)
    }

    private suspend fun liveModel(): RealtimeModelConfig = when (val result = unified.getRealtimeLiveModel()) {
        is Resource.Success -> result.data
        is Resource.Error -> throw IllegalStateException(result.message)
        is Resource.Loading -> throw IllegalStateException(string(R.string.live_connecting))
    }

    /** 通话期间复用所选音色和模型，每轮仍使用最新的会话上下文。 */
    internal suspend fun prepareNovelLive(): NovelLiveTurn {
        val sessionId = currentSessionId
        val config = liveModel()
        check(config.apiKey.isNotBlank() && config.apiKey != "********") { string(R.string.novel_live_config) }
        return NovelLiveTurn { audio, callbacks ->
            check(sessionId == currentSessionId && !_sending.value) { string(R.string.live_realtime_failed) }
            launchLiveTurn(audio, callbacks, config)
        }
    }

    private fun launchLiveTurn(
        pcm16: Flow<ByteArray>,
        callbacks: LiveRealtimeTurnCallbacks,
        novelModel: RealtimeModelConfig? = null
    ): Job {
        val sessionId = currentSessionId
        val target = runtime
        realtimeLiveJob?.cancel()
        _sending.value = true
        clearError()

        val currentSession = _session.value
        val context = _messages.value
            .asSequence()
            .filterNot { it.isThinkingCard || it.id == STREAMING_ID || it.displayContent.isBlank() }
            .map {
                RealtimeContextMessage(
                    role = if (it.isUser) "user" else "assistant",
                    content = it.displayContent
                )
            }
            .toList()
        val job = viewModelScope.launch {
            try {
                val preparedPrompt = currentSession?.composedSystemPrompt
                    ?.takeIf(String::isNotBlank)
                    ?: when (val result = unified.prepareRealtimeLivePrompt(sessionId)) {
                        is Resource.Success -> result.data.takeIf(String::isNotBlank)
                        is Resource.Error -> throw IllegalStateException(result.message)
                        is Resource.Loading -> null
                    }
                val config = novelModel ?: liveModel()
                val toolRuntime = if (
                    currentSession?.sessionMode.equals("agent", ignoreCase = true) &&
                    config.supportsRealtimeFunctionCalling
                ) {
                    unified.createRealtimeAgentToolRuntime(sessionId)
                } else {
                    null
                }
                val instructions = buildString {
                    val systemPrompt = preparedPrompt
                        ?: currentSession?.systemPrompt?.takeIf(String::isNotBlank)
                    if (systemPrompt != null) appendLine(systemPrompt)
                    append("你正在与用户进行实时语音通话。延续上述会话设定与完整上下文，使用用户当前的语言自然、简洁地回答。")
                    if (novelModel != null) {
                        append("始终以当前角色的口吻直接说话，只说角色的台词，省略旁白、动作描写和剧情选项。")
                    }
                    if (toolRuntime != null) {
                        append("需要完成实际操作时，使用已提供的工具；工具返回后再向用户说明结果。")
                    }
                }
                val toolCallHandler: (suspend (RealtimeFunctionCall) -> Map<String, Any>)? =
                    toolRuntime?.let { runtime ->
                        { call ->
                            runtime.execute(
                                call.name,
                                parseRealtimeToolArguments(call.arguments)
                            )
                        }
                    }
                var receivedAudio = false
                realtimeVoiceClient.streamTurn(
                    config = config,
                    instructions = instructions,
                    context = context,
                    pcm16 = pcm16,
                    tools = toolRuntime?.tools.orEmpty(),
                    onToolCall = toolCallHandler
                ).buffer(Channel.UNLIMITED).collect { event ->
                    when (event) {
                        RealtimeVoiceEvent.Connected -> callbacks.onConnected()
                        is RealtimeVoiceEvent.UserTranscript ->
                            callbacks.onUserTranscript(event.text, event.isFinal)
                        is RealtimeVoiceEvent.AssistantTranscript ->
                            callbacks.onAssistantTranscript(event.text, event.isFinal)
                        is RealtimeVoiceEvent.AudioDelta -> {
                            if (event.pcm16.isNotEmpty()) receivedAudio = true
                            callbacks.onAudioDelta(event.pcm16)
                        }
                        is RealtimeVoiceEvent.Failure -> throw IllegalStateException(event.message)
                        is RealtimeVoiceEvent.Completed -> {
                            val userText = event.userTranscript.trim().ifBlank {
                                string(R.string.live_voice_message)
                            }
                            val assistantText = event.assistantTranscript.trim().ifBlank {
                                if (novelModel == null || !receivedAudio) {
                                    throw IllegalStateException(string(R.string.live_realtime_empty_response))
                                }
                                string(R.string.live_voice_message)
                            }
                            callbacks.onUserTranscript(userText, true)
                            callbacks.onAssistantTranscript(assistantText, true)
                            // 已收到完整回复，挂断时也应成对写完，避免只保存用户这一半。
                            withContext(NonCancellable) {
                                val savedUser = saveLiveMessage(sessionId, "user", userText)
                                val savedAssistant = saveLiveMessage(
                                    sessionId, "assistant", assistantText,
                                    currentSession?.senderName ?: currentSession?.characterName
                                )
                                toolRuntime?.persistGeneratedImages(
                                    savedAssistant.id ?: savedUser.id
                                        ?: throw IllegalStateException(string(R.string.chat_send_failed))
                                )
                                if (runtime === target && novelModel != null) {
                                    _plotChoices.value = emptyList()
                                    _messages.value = deduplicateMessagesById(_messages.value + savedUser + savedAssistant)
                                }
                            }
                            coroutineContext.ensureActive()
                            if (runtime !== target) return@collect
                            if (novelModel == null) loadMessages()
                            target.sending.value = false
                            callbacks.onCompleted()
                        }
                    }
                }
            } catch (_: kotlinx.coroutines.CancellationException) {
                // 主动挂断或切换链路属于正常取消。
            } catch (error: Exception) {
                coroutineContext.ensureActive()
                val message = error.message ?: string(R.string.live_realtime_failed)
                if (novelModel == null) showError(message)
                callbacks.onError(message)
            }
        }
        realtimeLiveJob = job
        job.invokeOnCompletion {
            if (realtimeLiveJob === job) {
                realtimeLiveJob = null
                target.sending.value = false
            }
        }
        return job
    }

    private suspend fun saveLiveMessage(sessionId: String, role: String, text: String, sender: String? = null): Message =
        when (val saved = unified.addConversationMessage(sessionId, role, text, sender)) {
            is Resource.Error -> throw IllegalStateException(saved.message)
            is Resource.Success -> saved.data
            is Resource.Loading -> throw IllegalStateException(string(R.string.chat_send_failed))
        }

    fun stopRealtimeLiveTurn() {
        realtimeLiveJob?.cancel()
        realtimeLiveJob = null
        _sending.value = false
    }

    /**
     * 发送消息：
     * - 本地模式：调用 [UnifiedRepository.chatStream] 返回的 Flow，直接收集事件
     * - 服务器模式：优先通过 Socket.IO send_message 触发 AI（服务端会推送流式回复），
     *   Socket 未连接时回退到 HTTP /chat
     */
    fun resumeAgentRun() {
        val recovery = _agentRecovery.value ?: return
        if (blockHistoryMutationWhileDelayPending()) return
        if (!isLocalMode || _sending.value || runtime.hasBlockingLocalChatJob()) return

        generationStopRequested = false
        _sending.value = true
        clearError()
        streamingContent.setLength(0)
        streamingReasoning.setLength(0)
        runtime.streamingContentPreview.value = ""
        runtime.streamingReasoningPreview.value = ""

        // 恢复会开启新一轮卡片；上一轮被打断的旧卡片必须先标记完成，
        // 否则新卡片完成后旧卡片仍会停留在加载中。
        _messages.value = _messages.value.map { message ->
            val cards = message.thinkingCards?.map { card ->
                if (card.isComplete) card else card.copy(isComplete = true)
            }
            if (cards != null) message.copy(thinkingCards = cards) else message
        }

        if (recovery.canContinueFromCheckpoint) {
            _messages.value = _messages.value + Message(
                role = "user",
                content = string(R.string.common_continue),
                timestamp = System.currentTimeMillis().toString()
            )
        }
        _messages.value = _messages.value.filter { it.id != streamingId } + Message(
            id = streamingId,
            role = "assistant",
            content = "",
            timestamp = System.currentTimeMillis().toString()
        )

        startLocalChatCollection { chatJob ->
            val flow = try {
                unified.resumeAgentRunStream(
                    currentSessionId,
                    currentReasoningEffort(),
                    pendingUserMessages = ::drainUrgentMessagesForInjection
                )
            } catch (_: kotlinx.coroutines.CancellationException) {
                return@startLocalChatCollection
            } catch (error: Exception) {
                _sending.value = false
                _messages.value = _messages.value.filter { it.id != streamingId }
                showError(error.message ?: string(R.string.chat_agent_run_resume_failed))
                return@startLocalChatCollection
            }
            if (flow == null) {
                _sending.value = false
                _messages.value = _messages.value.filter { it.id != streamingId }
                showError(string(R.string.chat_agent_run_resume_failed))
                return@startLocalChatCollection
            }
            try {
                flow.collect { event -> handleRealtimeEvent(event, chatJob) }
            } catch (_: kotlinx.coroutines.CancellationException) {
                // 用户再次停止属于正常取消，检查点仍由 Room 保留。
            } catch (error: Exception) {
                _sending.value = false
                _messages.value = _messages.value.filter { it.id != streamingId }
                showError(error.message ?: string(R.string.chat_agent_run_resume_failed))
            }
        }
    }

    fun discardAgentRun() {
        val sessionId = currentSessionId.takeIf(String::isNotBlank) ?: return
        viewModelScope.launch {
            unified.discardAgentRun(sessionId)
            _messages.value = _messages.value.map { message ->
                val cards = message.thinkingCards?.map { card ->
                    if (card.isComplete) card else card.copy(isComplete = true)
                }
                if (cards != null) message.copy(thinkingCards = cards) else message
            }
        }
    }

    // ==================== Agent 会话消息排队 ====================

    /** 排队消息“立即发送”的乐观气泡 id 前缀（本地注入/服务器直发期间显示） */
    private fun queuedUrgentBubbleId(itemId: String) = "${URGENT_BUBBLE_PREFIX}$itemId"

    /**
     * 取出（并清空）请求“立即发送”的排队消息。
     * 由本地 Agent 工具循环在每轮模型调用前调用；返回内容会以 user 角色
     * 注入下一次模型上下文，先于后续工具调用被 AI 看到。
     * 持久化由 LocalRepository 在注入时完成。
     */
    private fun drainUrgentMessagesForInjection(): List<String> {
        val target = runtime
        if (target.urgentMessages.isEmpty()) return emptyList()
        val drained = mutableListOf<String>()
        while (true) {
            val item = target.urgentMessages.poll() ?: break
            if (item.content.isNotBlank()) drained += item.content
        }
        return drained
    }

    /** 将消息加入排队队列（AI 生成期间在 Agent 会话中发送的消息）。 */
    private fun enqueueQueuedMessage(
        content: String,
        attachments: List<Map<String, Any>>,
        reasoningEffort: com.nekobot.app.data.model.ReasoningEffort
    ) {
        val item = QueuedChatMessage(
            id = java.util.UUID.randomUUID().toString(),
            content = content,
            attachments = attachments,
            reasoningEffort = reasoningEffort
        )
        _queuedMessages.value = _queuedMessages.value + item
        showToast(string(R.string.chat_queue_enqueued))
    }

    /** 移除一条排队消息。 */
    fun removeQueuedMessage(id: String) {
        _queuedMessages.value = _queuedMessages.value.filter { it.id != id }
    }

    /**
     * 立即发送排队消息：
     * - 本地 Agent 正在执行 → 注入下一次模型调用（在下一次工具调用前被 AI 看到）
     * - 服务器模式生成中 → 直接通过 Socket 发送
     * - 空闲 → 按正常发送流程立即开始新一轮
     */
    fun sendQueuedNow(id: String? = null) {
        val queue = _queuedMessages.value
        if (queue.isEmpty()) return
        val target = id?.let { targetId -> queue.firstOrNull { it.id == targetId } } ?: queue.first()
        _queuedMessages.value = queue.filterNot { it.id == target.id }
        _messages.value = _messages.value.filter { it.id != queuedUrgentBubbleId(target.id) }
        if (runtime.delayReply.hasPending()) {
            val timestamp = System.currentTimeMillis().toString()
            val bubbleId = "$DELAY_REPLY_BUBBLE_PREFIX${java.util.UUID.randomUUID()}"
            val messageContent = buildChatMessageContent(target.content, target.attachments)
            _messages.value = _messages.value + Message(
                id = bubbleId,
                role = "user",
                content = messageContent,
                timestamp = timestamp
            )
            runtime.delayReply.arm(
                DelayedReplyMessage(
                    bubbleId = bubbleId,
                    content = messageContent,
                    attachments = target.attachments,
                    reasoningEffort = target.reasoningEffort,
                    timestamp = timestamp
                ),
                nowMs = elapsedRealtimeMs(),
                delayMs = delayReplyDelayMs()
            )
            runtime.delayReplyJob?.cancel()
            runtime.delayReplyJob = null
            fireDelayedReply(runtime, runtime.delayReply.flush())
            return
        }
        val busyGenerating = _sending.value || runtime.hasBlockingLocalChatJob()
        if (!busyGenerating) {
            sendMessage(
                target.content,
                attachments = target.attachments,
                reasoningEffort = target.reasoningEffort,
                allowDelay = false
            )
            return
        }
        if (isLocalMode) {
            // 注入进行中的本地 Agent 工具循环：乐观气泡 + 等待下一次模型调用前注入
            // 插入位置统一放在当前 AI 处理进度卡片（所在用户消息）的上方，多条插队消息按 FIFO 依次排列，
            // 避免追加到列表末尾而落在 AI 输出之下、看起来像多出的新卡片。
            _messages.value = insertUrgentBubble(
                _messages.value,
                Message(
                    id = queuedUrgentBubbleId(target.id),
                    role = "user",
                    content = buildChatMessageContent(target.content, target.attachments),
                    timestamp = System.currentTimeMillis().toString()
                )
            )
            runtime.urgentMessages.add(target)
            showToast(string(R.string.chat_queue_injecting))
            return
        }
        // 服务器模式无法中途注入：直接经 Socket 发送
        _messages.value = insertUrgentBubble(
            _messages.value,
            Message(
                id = queuedUrgentBubbleId(target.id),
                role = "user",
                content = buildChatMessageContent(target.content, target.attachments),
                timestamp = System.currentTimeMillis().toString()
            )
        )
        socket.sendMessage(
            currentSessionId,
            buildChatMessageContent(target.content, target.attachments),
            target.attachments,
            target.reasoningEffort
        )
        showToast(string(R.string.chat_queue_sent_now))
    }

    /**
     * 生成结束后自动发送队顶排队消息（Agent 会话）。
     * 用户手动停止、等待工具确认或存在可恢复任务时不自动发送。
     */
    private fun maybeAutoSendQueuedMessage() {
        if (currentSessionId.isBlank()) return
        if (!_session.value?.sessionMode.equals("agent", ignoreCase = true)) return
        if (_sending.value || runtime.hasBlockingLocalChatJob() || runtime.delayReply.hasPending()) return
        if (generationStopRequested) return
        if (_execConfirmation.value != null) return
        // AI 正在等待用户回答提问时，不自动发送排队消息
        if (_askUserQuestion.value != null) return
        // AI 正在等待插件安装确认时，不自动发送排队消息
        if (_pluginInstallConfirmation.value != null) return
        if (_agentRecovery.value != null) return
        val queue = _queuedMessages.value
        if (queue.isEmpty()) return
        val top = queue.first()
        _queuedMessages.value = queue.drop(1)
        _messages.value = _messages.value.filter { it.id != queuedUrgentBubbleId(top.id) }
        sendMessage(
            top.content,
            attachments = top.attachments,
            reasoningEffort = top.reasoningEffort,
            allowDelay = false
        )
    }

    /** 订阅生成状态/队列变化，在每轮生成结束后自动发送队顶排队消息。 */
    private fun startQueuedAutoSendWatcher() {
        if (queuedAutoSendJob?.isActive == true) return
        queuedAutoSendJob = viewModelScope.launch {
            _runtime.flatMapLatest { state ->
                kotlinx.coroutines.flow.combine(
                    state.sending,
                    state.queuedMessages,
                    state.execConfirmation,
                    state.askUserQuestion,
                    state.pluginInstallConfirmation
                ) { sending, queue, _, ask, _ -> sending to (queue to ask) }
            }.collect {
                kotlinx.coroutines.delay(200)
                maybeAutoSendQueuedMessage()
            }
        }
    }

    private var queuedAutoSendJob: kotlinx.coroutines.Job? = null

    /**
     * 聊天页和输入框共用的延迟回复资格判断。
     *
     * 资格只在 ViewModel 计算，避免界面与真正发送路径各自复制一份规则后发生偏差。
     */
    fun shouldUseDelayReplyForInput(text: String, allowDelay: Boolean = true): Boolean {
        val current = _session.value
        return shouldUseDelayReply(
            sessionEnabled = current?.delayReplyEnabled == true,
            allowDelay = allowDelay,
            isLocalMode = isLocalMode,
            sessionMode = current?.sessionMode,
            inheritCharacter = current?.inheritCharacter,
            isSlashCommand = LocalSlashCommands.parse(text.trim()) != null
        )
    }

    /** 从子代理中断卡片请求主 Agent 核查并恢复同一任务。 */
    fun resumeSubagentFromCard(taskId: String) {
        if (!isLocalMode || taskId.isBlank()) return
        sendMessage(
            text = string(R.string.chat_subagent_resume_prompt, taskId),
            allowDelay = false
        )
    }

    /** 直接暂停任务卡对应的后台子代理。 */
    fun pauseSubagentFromCard(taskId: String) {
        if (!isLocalMode || taskId.isBlank()) return
        val sessionId = currentSessionId
        viewModelScope.launch {
            val paused = unified.pauseSubagentTask(sessionId, taskId)
            if (paused) showToast(string(R.string.chat_subagent_pause_done))
            else showError(string(R.string.chat_subagent_control_unavailable))
        }
    }

    /** 直接终止任务卡对应的后台子代理。 */
    fun killSubagentFromCard(taskId: String) {
        if (!isLocalMode || taskId.isBlank()) return
        val sessionId = currentSessionId
        viewModelScope.launch {
            val killed = unified.killSubagentTask(sessionId, taskId)
            if (killed) showToast(string(R.string.chat_subagent_kill_done))
            else showError(string(R.string.chat_subagent_control_unavailable))
        }
    }

    /** 以原始指令新建重试任务，并保留来源任务 id。 */
    fun retrySubagentFromCard(taskId: String) {
        if (!isLocalMode || taskId.isBlank()) return
        sendMessage(string(R.string.chat_subagent_retry_prompt, taskId), allowDelay = false)
    }

    internal fun sendNovelReply(text: String, choiceId: String?): Boolean {
        val session = _session.value ?: return false
        if (!session.canReadAsNovel() || session.id != currentSessionId || session.readOnly == true ||
            session.isArchive == true || text.isBlank() || _editingMessage.value || _sending.value ||
            runtime.hasBlockingLocalChatJob() || runtime.delayReply.hasPending()) return false
        sendMessage(text, choiceId, reasoningEffort = currentReasoningEffort())
        return true
    }

    fun sendMessage(
        text: String,
        plotChoiceId: String? = null,
        attachments: List<Map<String, Any>> = emptyList(),
        reasoningEffort: com.nekobot.app.data.model.ReasoningEffort = com.nekobot.app.data.model.ReasoningEffort.NONE,
        allowDelay: Boolean = true
    ) {
        if (_editingMessage.value) return
        val content = text.trim()
        val messageContent = buildChatMessageContent(content, attachments)
        if (messageContent.isBlank()) return
        if (currentSessionId.isBlank()) return
        val delayReplyEnabled = shouldUseDelayReplyForInput(
            text = content,
            allowDelay = allowDelay && plotChoiceId == null
        )
        if (plotChoiceId != null && runtime.delayReply.hasPending()) {
            showToast(string(R.string.chat_delay_reply_plot_blocked))
            return
        }
        // Agent 会话：AI 生成期间发送的消息进入排队队列，生成结束后自动发送队顶
        val busyGenerating =
            _sending.value ||
                runtime.hasBlockingLocalChatJob() ||
                (runtime.delayReply.hasPending() && !delayReplyEnabled)
        if (
            busyGenerating &&
            plotChoiceId == null &&
            _session.value?.sessionMode.equals("agent", ignoreCase = true)
        ) {
            enqueueQueuedMessage(content, attachments, reasoningEffort)
            return
        }
        if (runtime.delayReply.hasPending() && !delayReplyEnabled) {
            showToast(string(R.string.chat_delay_reply_pending_wait))
            return
        }
        if (_sending.value || _editingMessage.value || runtime.hasBlockingLocalChatJob()) return
        if (plotChoiceId != null) {
            viewModelScope.launch {
                commitPlotChoiceSelection(plotChoiceId)
                sendMessage(
                    content,
                    attachments = attachments,
                    reasoningEffort = reasoningEffort,
                    allowDelay = false
                )
            }
            return
        }
        val timestamp = System.currentTimeMillis().toString()
        val delayBubbleId = if (delayReplyEnabled) {
            "$DELAY_REPLY_BUBBLE_PREFIX${java.util.UUID.randomUUID()}"
        } else {
            null
        }
        // 乐观更新
        val optimistic = Message(
            id = delayBubbleId,
            role = "user",
            content = messageContent,
            timestamp = timestamp
        )
        _messages.value = _messages.value + optimistic
        generationStopRequested = false

        // 延迟回复仅用于符合条件的本地角色会话；命令、剧情选择和队列发送保持即时语义。
        if (delayReplyEnabled) {
            armDelayReply(
                DelayedReplyMessage(
                    bubbleId = requireNotNull(delayBubbleId),
                    content = messageContent,
                    attachments = attachments,
                    reasoningEffort = reasoningEffort,
                    timestamp = timestamp
                )
            )
            return
        }

        startAiRequest(messageContent, attachments, reasoningEffort)
    }

    /** 真正发起 AI 请求（延迟倒计时结束后调用，或未启用延迟时直接调用）。 */
    private fun startAiRequest(
        messageContent: String,
        attachments: List<Map<String, Any>>,
        reasoningEffort: com.nekobot.app.data.model.ReasoningEffort,
        batchedUserMessages: List<String> = emptyList()
    ) {
        // 普通发送：流式占位追加到末尾，清掉上一轮 swipes 留下的锚点。
        streamingAnchorMessageId = null
        _sending.value = true
        clearError()

        // 立即创建流式占位消息，显示骨架动画（等待第一个 chunk）
        streamingContent.setLength(0)
        streamingReasoning.setLength(0)
        runtime.streamingContentPreview.value = ""
        runtime.streamingReasoningPreview.value = ""
        val placeholder = Message(
            id = streamingId,
            role = "assistant",
            content = "",
            timestamp = System.currentTimeMillis().toString()
        )
        _messages.value = _messages.value.filter { it.id != streamingId } + placeholder

        if (isLocalMode) {
            // 本地模式：直接收集 Flow 事件
            // 挂到 applicationScope：退出聊天界面后 AI 生成继续后台运行
            startLocalChatCollection { chatJob ->
                val flow = try {
                    unified.chatStream(
                        currentSessionId,
                        messageContent,
                        attachments,
                        reasoningEffort,
                        pendingUserMessages = ::drainUrgentMessagesForInjection,
                        batchedUserMessages = batchedUserMessages
                    )
                } catch (_: kotlinx.coroutines.CancellationException) {
                    return@startLocalChatCollection
                } catch (e: Exception) {
                    _sending.value = false
                    _messages.value = _messages.value.filter { it.id != streamingId }
                    showError(e.message ?: string(R.string.chat_send_failed))
                    return@startLocalChatCollection
                }
                if (flow == null) {
                    _sending.value = false
                    _messages.value = _messages.value.filter { it.id != streamingId }
                    showError(string(R.string.chat_no_ai_model))
                    return@startLocalChatCollection
                }
                try {
                    flow.collect { event -> handleRealtimeEvent(event, chatJob) }
                } catch (_: kotlinx.coroutines.CancellationException) {
                    // 停止生成、应用退出或会话回收都属于正常协程取消，不能显示为聊天错误。
                } catch (e: Exception) {
                    _sending.value = false
                    _messages.value = _messages.value.filter { it.id != streamingId }
                    val errMsg = e.message ?: string(R.string.chat_send_failed)
                    showError(errMsg)
                    // 用户已退出聊天界面时，通过通知栏告知后台生成失败
                    trySendErrorNotification(errMsg)
                }
            }
        } else if (socket.state.value == SocketState.Connected) {
            // Socket.IO 路径：触发 send_message，等待流式推送
            socket.sendMessage(currentSessionId, messageContent, attachments, reasoningEffort)
            // 兜底：若 60 秒仍无 chunk 回调，尝试刷新消息
            ServiceContainer.applicationScope.launch {
                kotlinx.coroutines.delay(60000)
                if (_sending.value && streamingContent.isEmpty()) {
                    _sending.value = false
                    _messages.value = _messages.value.filter { it.id != streamingId }
                    loadMessages()
                }
            }
        } else {
            // Socket 未连接，回退 HTTP
            launchHttpChat(messageContent, attachments, reasoningEffort)
        }
    }

    // ============ 延迟回复（会话级状态，跨页面实例保留） ============
    /** 等待期间一旦输入框出现文字，本批次无限延长；清空草稿不会恢复，发送新消息才重新计时。 */
    fun onChatInputContentChanged(hasText: Boolean) {
        if (!hasText) return
        val target = runtime
        val plan = target.delayReply.latchForDraftText(elapsedRealtimeMs()) ?: return
        installDelayReplyPlan(target, plan)
    }

    private fun armDelayReply(message: DelayedReplyMessage) {
        val target = runtime
        val plan = target.delayReply.arm(
            message = message,
            nowMs = elapsedRealtimeMs(),
            delayMs = delayReplyDelayMs()
        )
        installDelayReplyPlan(target, plan)
    }

    private fun installDelayReplyPlan(target: ChatSessionState, plan: DelayReplyPlan) {
        val duration = plan.delayMs
        if (duration == null) {
            target.installDelayReplyJob(null)
            return
        }
        lateinit var scheduledJob: kotlinx.coroutines.Job
        scheduledJob = ServiceContainer.applicationScope.launch(
            context = kotlinx.coroutines.Dispatchers.Main.immediate,
            start = kotlinx.coroutines.CoroutineStart.LAZY
        ) {
            kotlinx.coroutines.delay(duration)
            // 会话已在同一 VM 中切换时保留旧批次，等待重新进入后恢复计时；不要先消费再丢弃。
            if (runtime !== target || currentSessionId != target.sessionId) return@launch
            // 到期前重新读取会话：删除会话、关闭延迟回复或关闭 Agent 角色继承后必须静默撤回。
            var latestSession: Session? = null
            var readFailures = 0
            while (true) {
                val readResult = unified.getSession(target.sessionId)
                if (readResult is Resource.Success) {
                    latestSession = readResult.data
                    break
                }
                // 读取失败可能是瞬时 IO 错误：保留批次退避重试，而不是误判为“资格已失”撤回。
                // 连续失败达到上限后按不合规处理（此时会话多半已不存在，删除路径本身也会撤回）。
                if (readFailures >= DELAY_REPLY_READ_RETRY_LIMIT) break
                readFailures++
                kotlinx.coroutines.delay(DELAY_REPLY_READ_RETRY_MS)
                if (runtime !== target || currentSessionId != target.sessionId) return@launch
            }
            val stillEligible = shouldUseDelayReply(
                sessionEnabled = latestSession?.delayReplyEnabled == true,
                allowDelay = true,
                isLocalMode = isLocalMode,
                sessionMode = latestSession?.sessionMode,
                inheritCharacter = latestSession?.inheritCharacter,
                isSlashCommand = false
            )
            // getSession 会挂起；期间可能切换会话、撤回批次或重新计时，旧任务不得继续消费。
            if (runtime !== target || currentSessionId != target.sessionId) return@launch
            if (!target.clearDelayReplyJob(scheduledJob)) return@launch
            if (!stillEligible) {
                target.cancelDelayedReply(removeBubbles = true)
                return@launch
            }
            when (val result = target.delayReply.onTimerFired(plan.generation, elapsedRealtimeMs())) {
                DelayReplyTimerResult.Stale -> Unit
                is DelayReplyTimerResult.Reschedule -> installDelayReplyPlan(target, result.plan)
                is DelayReplyTimerResult.Ready -> fireDelayedReply(target, result.messages)
            }
        }
        target.installDelayReplyJob(scheduledJob)
        scheduledJob.start()
    }

    private fun fireDelayedReply(target: ChatSessionState, messages: List<DelayedReplyMessage>) {
        if (messages.isEmpty() || runtime !== target || currentSessionId != target.sessionId) return
        val request = buildDelayReplyRequest(messages) ?: return
        startAiRequest(
            messageContent = request.messageContent,
            attachments = request.attachments,
            reasoningEffort = request.reasoningEffort,
            batchedUserMessages = request.precedingMessages
        )
    }

    private fun cancelDelayedReply(removeBubbles: Boolean) {
        val target = runtime
        target.cancelDelayedReply(removeBubbles)
    }

    /** 撤回尚未发送给 AI 的整批消息，随后让独立的 Agent 排队消息继续按原规则发送。 */
    fun withdrawDelayedReplyBatch() {
        if (!runtime.delayReply.hasPending()) return
        cancelDelayedReply(removeBubbles = true)
        generationStopRequested = false
        maybeAutoSendQueuedMessage()
    }

    private fun blockHistoryMutationWhileDelayPending(): Boolean {
        if (!runtime.delayReply.hasPending()) return false
        showToast(string(R.string.chat_delay_reply_pending_history))
        return true
    }

    private fun delayReplyDelayMs(): Long =
        normalizeDelayReplySeconds(_session.value?.delayReplyDelaySeconds) * 1_000L

    private fun elapsedRealtimeMs(): Long = android.os.SystemClock.elapsedRealtime()

    /** HTTP /chat 回退路径：触发后等待 socket 推送或轮询。 */
    private fun launchHttpChat(
        content: String,
        attachments: List<Map<String, Any>> = emptyList(),
        reasoningEffort: com.nekobot.app.data.model.ReasoningEffort = com.nekobot.app.data.model.ReasoningEffort.NONE
    ) {
        val previousAssistantIds = _messages.value
            .filterNot { it.isUser }
            .mapNotNull { it.id }
            .toSet()
        // 创建流式占位消息，显示骨架动画（等待第一个 chunk）
        streamingContent.setLength(0)
        streamingReasoning.setLength(0)
        runtime.streamingContentPreview.value = ""
        runtime.streamingReasoningPreview.value = ""
        val placeholder = Message(
            id = streamingId,
            role = "assistant",
            content = "",
            timestamp = System.currentTimeMillis().toString()
        )
        _messages.value = _messages.value.filter { it.id != streamingId } + placeholder
        launchResult(
            block = { unified.chat(currentSessionId, content, attachments, reasoningEffort) },
            onSuccess = {
                _sending.value = false
                // HTTP 成功后稍等再刷新，给 AI 生成时间
                ServiceContainer.applicationScope.launch {
                    kotlinx.coroutines.delay(1500)
                    loadMessages()
                    // 再次延迟刷新确保拉到回复
                    kotlinx.coroutines.delay(2000)
                    loadMessages()
                    scheduleTtsForLatestAssistant(excludedMessageIds = previousAssistantIds)
                }
            },
            onError = {
                _sending.value = false
                // 移除占位消息
                _messages.value = _messages.value.filter { it.id != streamingId }
                showError(it)
            }
        )
    }

    /** 检查是否需要发送本地通知（用户不在聊天界面且开启了通知提醒时） */
    private fun trySendNotification(content: String) {
        if (content.isBlank()) return
        if (isChatVisible) return // 用户在聊天界面，不通知
        val sid = currentSessionId
        if (sid.isBlank()) return
        if (!ServiceContainer.prefs.isSessionNotificationEnabled(sid)) return
        ServiceContainer.applicationScope.launch(kotlinx.coroutines.Dispatchers.Main) {
            try {
                val ctx = ServiceContainer.appContext ?: return@launch
                val sender = _session.value?.senderName ?: _session.value?.characterName ?: "AI"
                val preview = content.take(100) + if (content.length > 100) "..." else ""
                val mgr = androidx.core.app.NotificationManagerCompat.from(ctx)
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
                    androidx.core.content.ContextCompat.checkSelfPermission(
                        ctx,
                        android.Manifest.permission.POST_NOTIFICATIONS
                    ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                ) return@launch
                if (!mgr.areNotificationsEnabled()) return@launch
                val channelId = "nekobot_chat_reply"
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    val channel = android.app.NotificationChannel(
                        channelId,
                        string(R.string.chat_notification_channel),
                        android.app.NotificationManager.IMPORTANCE_DEFAULT
                    ).apply { description = string(R.string.chat_notification_desc) }
                    androidx.core.app.NotificationManagerCompat.from(ctx).createNotificationChannel(channel)
                }
                // 点击通知跳转到对应会话聊天界面
                val launchIntent = android.content.Intent(ctx, com.nekobot.app.MainActivity::class.java).apply {
                    putExtra("session_id", sid)
                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
                val pendingIntent = android.app.PendingIntent.getActivity(
                    ctx, sid.hashCode(), launchIntent,
                    android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
                )
                val notif = androidx.core.app.NotificationCompat.Builder(ctx, channelId)
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle(sender)
                    .setContentText(preview)
                    .setStyle(androidx.core.app.NotificationCompat.BigTextStyle().bigText(content.take(500)))
                    .setContentIntent(pendingIntent)
                    .setAutoCancel(true)
                    .setPriority(androidx.core.app.NotificationCompat.PRIORITY_DEFAULT)
                    .build()
                mgr.notify(sid.hashCode(), notif)
            } catch (_: Exception) { /* 忽略通知发送失败 */ }
        }
    }

    /**
     * 后台 AI 生成失败时通过通知栏告知用户。
     *
     * 与 [trySendNotification] 的区别：
     * - 标题明确标注"生成失败"，避免与正常回复通知混淆
     * - 不检查 [isChatVisible]：用户可能已经退出聊天界面，但仍需知道后台生成失败
     * - 仍检查通知开关：尊重用户"不通知"的偏好
     */
    private fun trySendErrorNotification(errorMessage: String) {
        if (errorMessage.isBlank()) return
        val sid = currentSessionId
        if (sid.isBlank()) return
        // 仅在用户不在界面（VM 即将销毁或已销毁）时发送错误通知；
        // 在界面内时 showError 已经显示了 Toast/Banner，无需重复
        if (isChatVisible) return
        if (!ServiceContainer.prefs.isSessionNotificationEnabled(sid)) return
        ServiceContainer.applicationScope.launch(kotlinx.coroutines.Dispatchers.Main) {
            try {
                val ctx = ServiceContainer.appContext ?: return@launch
                val sessionName = _session.value?.name
                    ?: _session.value?.characterName
                    ?: string(R.string.chat_notification_channel)
                val mgr = androidx.core.app.NotificationManagerCompat.from(ctx)
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
                    androidx.core.content.ContextCompat.checkSelfPermission(
                        ctx,
                        android.Manifest.permission.POST_NOTIFICATIONS
                    ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                ) return@launch
                if (!mgr.areNotificationsEnabled()) return@launch
                // 复用 chat_reply 渠道，避免新建渠道打扰用户
                val channelId = "nekobot_chat_reply"
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    val channel = android.app.NotificationChannel(
                        channelId,
                        string(R.string.chat_notification_channel),
                        android.app.NotificationManager.IMPORTANCE_DEFAULT
                    ).apply { description = string(R.string.chat_notification_desc) }
                    mgr.createNotificationChannel(channel)
                }
                val launchIntent = android.content.Intent(ctx, com.nekobot.app.MainActivity::class.java).apply {
                    putExtra("session_id", sid)
                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
                val pendingIntent = android.app.PendingIntent.getActivity(
                    ctx, sid.hashCode(), launchIntent,
                    android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
                )
                val notif = androidx.core.app.NotificationCompat.Builder(ctx, channelId)
                    .setSmallIcon(android.R.drawable.stat_notify_error)
                    .setContentTitle(string(R.string.chat_generation_failed_notification, sessionName))
                    .setContentText(errorMessage.take(200))
                    .setStyle(androidx.core.app.NotificationCompat.BigTextStyle().bigText(errorMessage.take(500)))
                    .setContentIntent(pendingIntent)
                    .setAutoCancel(true)
                    .setPriority(androidx.core.app.NotificationCompat.PRIORITY_DEFAULT)
                    .build()
                // 用 sid.hashCode() + 1 避免与正常回复通知 ID 冲突
                mgr.notify(sid.hashCode() + 1, notif)
            } catch (_: Exception) { /* 忽略通知发送失败 */ }
        }
    }

    /** 重新生成最后一条 AI 回复：旧回复保留为候选（swipes），不再销毁历史。 */
    fun regenerate() {
        val lastAssistant = _messages.value.lastOrNull { !it.isUser }
        val messageId = lastAssistant?.id
        if (messageId.isNullOrBlank()) {
            showError(string(R.string.chat_no_ai_to_regenerate))
            return
        }
        regenerateMessageById(messageId)
    }

    /**
     * 重新生成指定的 AI 回复（swipes 的「再抽一版」）。
     *
     * 与旧实现的区别：任何消息都不再被删除。旧回复被备份为候选 0，
     * 新回复追加为候选 1，气泡上出现「◀ 1/2 ▶」可随时回看。
     */
    fun regenerateMessage(message: Message) {
        val messageId = message.id?.takeIf { it.isNotBlank() } ?: return
        if (message.isUser) return
        regenerateMessageById(messageId)
    }

    fun notifyLocalOnlyFeature() {
        showToast(string(R.string.rp_feature_local_only))
    }

    /** 定向重抽：按用户指定要求重写这条 AI 回复（本地模式；旧版保留为 swipes 候选）。 */
    fun directedRerollMessage(message: Message, instruction: String) {
        val requirement = instruction.trim()
        if (requirement.isEmpty() || message.isUser) return
        val messageId = message.id?.takeIf { it.isNotBlank() } ?: return
        runInPlaceRoleplayStream(
            messageId = messageId,
            continueBaseContent = null,
            kind = RoleplayInPlaceKind.REROLL,
            failureMessage = string(R.string.chat_regenerate_failed)
        ) {
            unified.directedRerollStream(currentSessionId, messageId, requirement, currentReasoningEffort())
        }
    }

    /** 续写：紧接这条 AI 回复末尾继续生成，新增部分拼在同一气泡并用分割线与前文分隔。 */
    fun continueWriting(message: Message) {
        val messageId = message.id?.takeIf { it.isNotBlank() } ?: return
        if (message.isUser) return
        runInPlaceRoleplayStream(
            messageId = messageId,
            continueBaseContent = message.displayContent,
            kind = RoleplayInPlaceKind.CONTINUATION,
            failureMessage = string(R.string.rp_continue_failed)
        ) {
            unified.continueWritingStream(currentSessionId, messageId, currentReasoningEffort())
        }
    }

    /**
     * 就地流式更新目标气泡：不插入 `_streaming_` 占位、不抹掉原消息 id，
     * 因此多次 StreamStart 重试或目标不在最近一页时都不会移位或消失。
     */
    private fun runInPlaceRoleplayStream(
        messageId: String,
        continueBaseContent: String?,
        kind: RoleplayInPlaceKind,
        failureMessage: String,
        flowFactory: suspend () -> kotlinx.coroutines.flow.Flow<com.nekobot.app.data.remote.RealtimeEvent>?
    ) {
        if (_editingMessage.value || blockHistoryMutationWhileDelayPending()) return
        if (!isLocalMode) {
            notifyLocalOnlyFeature()
            return
        }
        if (_sending.value || runtime.hasBlockingLocalChatJob() || currentSessionId.isBlank()) return
        val snapshot = _messages.value.firstOrNull { it.id == messageId && !it.isUser } ?: return

        _sending.value = true
        generationStopRequested = false
        val progress = RoleplayInPlaceProgress(messageId, kind)
        val progressRuntime = runtime
        progressRuntime.inPlaceRoleplay.value = progress
        val started = startLocalChatCollection { chatJob ->
            val rawBuffer = StringBuilder()
            var lastPushMs = 0L
            var receivedEnd = false
            var completedNormally = false

            fun renderBuffer(force: Boolean) {
                val now = System.currentTimeMillis()
                if (!force && now - lastPushMs < 70L) return
                lastPushMs = now
                val raw = rawBuffer.toString()
                if (continueBaseContent != null) {
                    val addition = raw.replace("<||>", "\n\n")
                    val merged = if (addition.isBlank()) continueBaseContent
                    else com.nekobot.app.data.local.ai.RoleplayGenerationPrompts
                        .joinContinuation(continueBaseContent, addition)
                    _messages.value = _messages.value.map { current ->
                        if (current.id == messageId) current.copy(content = merged) else current
                    }
                } else if (raw.isNotBlank()) {
                    _messages.value = _messages.value.map { current ->
                        if (current.id == messageId) current.copy(content = raw) else current
                    }
                }
            }

            try {
                try {
                    val flow = try {
                        flowFactory()
                    } catch (ce: kotlinx.coroutines.CancellationException) {
                        throw ce
                    } catch (e: Exception) {
                        showError(e.message ?: failureMessage)
                        return@startLocalChatCollection
                    }
                    if (flow == null) {
                        showError(string(R.string.chat_no_ai_model))
                        return@startLocalChatCollection
                    }
                    flow.collect { event ->
                        if (!runtime.ownsLocalChatJob(chatJob)) return@collect
                        when (event) {
                            is com.nekobot.app.data.remote.RealtimeEvent.StreamStart -> {
                                val hadPartial = rawBuffer.isNotEmpty()
                                rawBuffer.setLength(0)
                                if (hadPartial) renderBuffer(force = true)
                            }
                            is com.nekobot.app.data.remote.RealtimeEvent.StreamChunk -> {
                                rawBuffer.append(event.chunk)
                                renderBuffer(force = false)
                            }
                            is com.nekobot.app.data.remote.RealtimeEvent.StreamEnd -> {
                                receivedEnd = true
                                renderBuffer(force = true)
                            }
                            is com.nekobot.app.data.remote.RealtimeEvent.Error -> {
                                showError(event.message)
                            }
                            else -> Unit
                        }
                    }
                    completedNormally = true
                } catch (_: kotlinx.coroutines.CancellationException) {
                    // 用户主动停止或新一轮抢占：不保留未落库的内存预览
                } catch (e: Exception) {
                    showError(e.message ?: failureMessage)
                } finally {
                    val generatedText = rawBuffer.toString().let {
                        if (continueBaseContent != null) it.replace("<||>", "\n\n") else it
                    }
                    val keepPreview = completedNormally && receivedEnd && generatedText.isNotBlank()
                    if (!keepPreview) {
                        // 未落库（出错/空回复/取消）：立即恢复原气泡文本，随后以数据库为准回读
                        _messages.value = _messages.value.map { current ->
                            if (current.id == messageId) current.copy(content = snapshot.displayContent) else current
                        }
                    } else {
                        _messages.value = _messages.value.map { current ->
                            if (current.id == messageId) current.copy(audioUrl = null) else current
                        }
                        if (!snapshot.audioUrl.isNullOrBlank()) {
                            updateTtsState(runtime, messageId, MessageTtsUiState(MessageTtsStatus.Stale))
                        }
                    }
                    loadMessages()
                }
            } finally {
                if (progressRuntime.inPlaceRoleplay.value == progress) {
                    progressRuntime.inPlaceRoleplay.value = null
                }
            }
        }
        if (!started) {
            if (progressRuntime.inPlaceRoleplay.value == progress) {
                progressRuntime.inPlaceRoleplay.value = null
            }
            _sending.value = false
        }
    }

    private fun regenerateMessageById(messageId: String) {
        if (_editingMessage.value) return
        if (blockHistoryMutationWhileDelayPending()) return
        if (_sending.value || runtime.hasBlockingLocalChatJob() || currentSessionId.isBlank()) return
        // 流式占位直接落在被重抽的气泡位置，而不是永远追加到列表末尾。
        // 群聊一轮可能由多名角色发言，回复会作为新消息追加而不是候选，因此不设锚点。
        val isGroupSession = _session.value?.sessionMode.equals("group", ignoreCase = true)
        streamingAnchorMessageId = if (isGroupSession) null else messageId
        variantRegenerateTargetId = if (isGroupSession) null else messageId
        // 重抽会用新的执行轨迹替换这一轮：先摘掉父用户消息上的旧进度卡片，
        // 否则新卡片（新 id）会追加到同一列表里，运行期间就会出现两张卡片。
        clearParentProgressCards(messageId)
        generationStopRequested = false
        _sending.value = true
        // 如果剧情模式开启，标记生成中（保留旧选项展示，StreamEnd 后统一走兜底轮询）
        if (!isLocalMode && (_session.value?.companionMode != true && _session.value?.plotMode == true)) {
            _plotChoicesLoading.value = true
        }
        if (isLocalMode) {
            // 本地模式：直接收集 Flow 事件
            // 挂到 applicationScope：退出聊天界面后 AI 生成继续后台运行
            startLocalChatCollection { chatJob ->
                val flow = try {
                    unified.regenerateStream(
                        currentSessionId,
                        messageId,
                        currentReasoningEffort()
                    )
                } catch (_: kotlinx.coroutines.CancellationException) {
                    return@startLocalChatCollection
                } catch (e: Exception) {
                    _sending.value = false
                    streamingAnchorMessageId = null
                    showError(e.message ?: string(R.string.chat_regenerate_failed))
                    return@startLocalChatCollection
                }
                if (flow == null) {
                    _sending.value = false
                    streamingAnchorMessageId = null
                    showError(string(R.string.chat_no_ai_model))
                    return@startLocalChatCollection
                }
                try {
                    flow.collect { event -> handleRealtimeEvent(event, chatJob) }
                } catch (_: kotlinx.coroutines.CancellationException) {
                    // 正常取消不显示 StandaloneCoroutine 错误。
                } catch (e: Exception) {
                    _sending.value = false
                    streamingAnchorMessageId = null
                    _messages.value = _messages.value.filter { it.id != streamingId }
                    val errMsg = e.message ?: string(R.string.chat_regenerate_failed)
                    showError(errMsg)
                    // 用户已退出聊天界面时，通过通知栏告知后台重新生成失败
                    trySendErrorNotification(errMsg)
                }
            }
        } else {
            launchResult(
                block = {
                    unified.regenerate(
                        currentSessionId,
                        messageId,
                        currentReasoningEffort()
                    )
                },
                onSuccess = {
                    // 等待 socket 推送流式，或延迟刷新
                    ServiceContainer.applicationScope.launch {
                        kotlinx.coroutines.delay(3000)
                        if (_sending.value) loadMessages()
                    }
                },
                onError = {
                    _sending.value = false
                    streamingAnchorMessageId = null
                    _plotChoicesLoading.value = false
                    showError(it)
                }
            )
        }
    }

    /**
     * 摘掉被重抽消息之前那条用户消息上的进度卡片。
     *
     * 只有 Agent 会话会挂进度卡片；非 Agent 会话该字段本就为空，这里是空操作。
     */
    private fun clearParentProgressCards(assistantMessageId: String) {
        val current = _messages.value
        val targetIndex = current.indexOfFirst { it.id == assistantMessageId }
        if (targetIndex <= 0) return
        val parentIndex = (0 until targetIndex).lastOrNull { current[it].isUser } ?: return
        val parent = current[parentIndex]
        if (parent.thinkingCards.isNullOrEmpty()) return
        _messages.value = current.toMutableList().apply {
            set(parentIndex, parent.copy(thinkingCards = null))
        }
    }

    /**
     * swipes：重抽结束后的收尾。
     *
     * Agent 工具循环结束不会发 StreamEnd，所以这里补一次 `loadMessages()`，
     * 让候选下标/总数与进度卡片回到数据库的真实状态。
     */
    private fun finishVariantRegenerate(alreadyReloaded: Boolean) {
        if (variantRegenerateTargetId == null) return
        variantRegenerateTargetId = null
        if (!alreadyReloaded) loadMessages()
    }

    /**
     * swipes：同一条 AI 回复的候选之间左右切换。
     *
     * @param delta -1 上一版，+1 下一版
     */
    fun switchMessageVariant(message: Message, delta: Int) {
        if (blockHistoryMutationWhileDelayPending()) return
        if (_sending.value || runtime.hasBlockingLocalChatJob()) return
        val messageId = message.id?.takeIf { it.isNotBlank() } ?: return
        val total = message.variantCount ?: 0
        if (total <= 1) return
        val target = (message.variantIndex ?: 0) + delta
        if (target < 0 || target >= total) return
        // 旧音频是按下标那一版正文合成的，切换后已作废（正文落库时 audio_url 会被清空）。
        val hadAudio = !message.audioUrl.isNullOrBlank()
        viewModelScope.launch {
            when (val result = unified.selectMessageVariant(messageId, target)) {
                is Resource.Success -> {
                    val updated = result.data
                    _messages.value = _messages.value.map { current ->
                        if (current.id != messageId) {
                            current
                        } else {
                            current.copy(
                                content = updated.content,
                                reasoningContent = updated.reasoningContent,
                                model = updated.model,
                                inputTokens = updated.inputTokens,
                                outputTokens = updated.outputTokens,
                                tokens = updated.tokens,
                                durationMs = updated.durationMs,
                                audioUrl = null,
                                variantIndex = updated.variantIndex,
                                variantCount = updated.variantCount
                            )
                        }
                    }
                    invalidateLocalMessageTts(messageId, hadAudio)
                    // 候选绑定的剧情选项/活动节点与关系快照已切换：刷新选项栏与运行时状态。
                    if (isLocalMode && _session.value?.plotMode == true) {
                        loadLocalPlotChoices()
                    }
                    if (isLocalMode) {
                        launch {
                            val res = unified.getSessionWithRuntimeState(currentSessionId)
                            if (res is Resource.Success && currentSessionId.isNotBlank()) {
                                val snap = res.data.characterRuntimeSnapshot
                                if (snap != null && _messages.value.any { it.id == messageId }) {
                                    _session.value = _session.value?.copy(characterRuntimeSnapshot = snap)
                                }
                            }
                        }
                    }
                }
                is Resource.Error -> {
                    loadMessages()
                    showError(result.message ?: string(R.string.chat_variant_switch_failed))
                }
                is Resource.Loading -> Unit
            }
        }
    }

    /**
     * 重新生成开场白（首条 AI 消息）。
     * 本地模式：删除旧开场白，用 AI 生成新的开场白，流式返回。
     * 服务器模式：走 regenerate API（传首条消息 id）。
     */
    fun regenerateGreeting() {
        if (blockHistoryMutationWhileDelayPending()) return
        if (_sending.value || runtime.hasBlockingLocalChatJob() || currentSessionId.isBlank()) return
        // 找到首条 assistant 消息
        val firstAssistant = _messages.value.firstOrNull { !it.isUser }
        val messageId = firstAssistant?.id
        if (messageId.isNullOrBlank()) {
            showError(string(R.string.chat_no_ai_to_regenerate))
            return
        }
        // swipes：不再移除旧开场白，改为就地流式重抽；旧开场白保留为候选 0。
        streamingAnchorMessageId = messageId
        generationStopRequested = false
        _sending.value = true
        if (isLocalMode) {
            startLocalChatCollection { chatJob ->
                val flow = try {
                    unified.regenerateGreetingStream(
                        currentSessionId,
                        currentReasoningEffort()
                    )
                } catch (_: kotlinx.coroutines.CancellationException) {
                    return@startLocalChatCollection
                } catch (e: Exception) {
                    _sending.value = false
                    streamingAnchorMessageId = null
                    showError(e.message ?: string(R.string.chat_regenerate_failed))
                    return@startLocalChatCollection
                }
                if (flow == null) {
                    _sending.value = false
                    streamingAnchorMessageId = null
                    showError(string(R.string.chat_no_ai_model))
                    return@startLocalChatCollection
                }
                try {
                    flow.collect { event -> handleRealtimeEvent(event, chatJob) }
                } catch (_: kotlinx.coroutines.CancellationException) {
                    // 正常取消不显示错误
                } catch (e: Exception) {
                    _sending.value = false
                    streamingAnchorMessageId = null
                    _messages.value = _messages.value.filter { it.id != streamingId }
                    val errMsg = e.message ?: string(R.string.chat_regenerate_failed)
                    showError(errMsg)
                    trySendErrorNotification(errMsg)
                }
            }
        } else {
            launchResult(
                block = {
                    unified.regenerateGreeting(
                        currentSessionId,
                        messageId,
                        currentReasoningEffort()
                    )
                },
                onSuccess = {
                    ServiceContainer.applicationScope.launch {
                        kotlinx.coroutines.delay(3000)
                        if (_sending.value) loadMessages()
                    }
                },
                onError = {
                    _sending.value = false
                    streamingAnchorMessageId = null
                    showError(it)
                }
            )
        }
    }

    /** 停止生成。 */
    fun stop() {
        val sessionId = currentSessionId.ifBlank { return }
        if (runtime.delayReply.hasPending()) {
            withdrawDelayedReplyBatch()
            return
        }
        generationStopRequested = true
        if (runtime.inlineNoticeOrNull<ContextCompressionUiState>()?.memorySummarizing == true) {
            runtime.applyContextCompressionNotice(inProgress = false)
        }

        _execConfirmation.value?.let { request ->
            val confirmationSessionId = request.sessionId.ifBlank { sessionId }
            if (isLocalMode) {
                unified.respondToLocalExecConfirmation(
                    requestId = request.requestId,
                    sessionId = confirmationSessionId,
                    authorization = ExecAuthorization.Reject
                )
            } else {
                socket.respondToExecConfirmation(
                    requestId = request.requestId,
                    authorization = ExecAuthorization.Reject,
                    sessionId = confirmationSessionId
                )
            }
        }
        _execConfirmation.value = null
        // 停止生成同时取消待回答提问，解除 AI 工具循环中的挂起等待
        _askUserQuestion.value?.let { request ->
            if (isLocalMode) {
                unified.cancelAskUserQuestion(
                    requestId = request.requestId,
                    sessionId = request.sessionId.ifBlank { sessionId }
                )
            }
        }
        _askUserQuestion.value = null
        // 停止生成同时拒绝待确认的插件安装，解除 AI 工具循环中的挂起等待
        _pluginInstallConfirmation.value?.let { request ->
            if (isLocalMode) {
                unified.respondToLocalPluginInstallConfirmation(
                    requestId = request.requestId,
                    sessionId = request.sessionId.ifBlank { sessionId },
                    grantedPermissions = null
                )
            }
        }
        _pluginInstallConfirmation.value = null
        _sending.value = false
        runtime.plotChoicesJob?.cancel()
        runtime.plotChoicesJob = null
        _plotChoicesLoading.value = false
        streamingContent.setLength(0)
        streamingReasoning.setLength(0)
        runtime.streamingContentPreview.value = ""
        runtime.streamingReasoningPreview.value = ""
        _messages.value = _messages.value
            .filter { it.id != streamingId }
            .map { message ->
                val cards = message.thinkingCards?.map { card ->
                    if (card.isComplete) card else card.copy(isComplete = true)
                }
                if (cards != null) message.copy(thinkingCards = cards) else message
            }

        val chatJob = localChatJob
        viewModelScope.launch {
            unified.stopGeneration(sessionId)
            if (isLocalMode) {
                chatJob?.cancel()
                if (localChatJob === chatJob) localChatJob = null
            }
            kotlinx.coroutines.delay(150)
            loadMessages()
        }
        showToast(
            string(
                if (isLocalMode) R.string.chat_stopped_toast
                else R.string.chat_stop_requested
            )
        )
    }

    /** 执行聊天页命令行输入，并在主线程返回结果以更新 Compose 状态。 */
    fun executeSandboxCommand(
        command: String,
        onResult: (LocalSandboxCommandResult) -> Unit,
    ) {
        val sessionId = currentSessionId
        if (sessionId.isBlank() || !isLocalMode) return
        viewModelScope.launch {
            onResult(unified.executeSandboxCommand(sessionId, command))
        }
    }

    fun stopSandboxCommand() {
        currentSessionId.takeIf(String::isNotBlank)?.let(unified::stopSandboxCommand)
    }

    // ===== 沙箱终端（真 PTY）=====

    /** 终端的原始 PTY 输出，界面层收集后喂给终端仿真器。 */
    private val _sandboxTerminalOutput = MutableSharedFlow<ByteArray>(
        extraBufferCapacity = 256,
        onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST,
    )
    internal val sandboxTerminalOutput: SharedFlow<ByteArray> = _sandboxTerminalOutput.asSharedFlow()

    /** shell 生命周期状态，界面据此显示"启动中/已退出"等提示。 */
    private val _sandboxTerminalState = MutableStateFlow(LocalTerminalSession.State.IDLE)
    internal val sandboxTerminalState: StateFlow<LocalTerminalSession.State> =
        _sandboxTerminalState.asStateFlow()

    private var sandboxTerminal: LocalTerminalSession? = null
    private var sandboxTerminalOutputJob: Job? = null
    private var sandboxTerminalStateJob: Job? = null

    /**
     * 打开（或复用）当前 Agent 会话的交互终端。
     *
     * 同一个会话在整个 App 进程内复用同一个 shell：关掉终端界面再打开时，
     * cwd、环境变量、正在运行的前台程序都还在。
     */
    internal fun openSandboxTerminal(cols: Int, rows: Int) {
        val sessionId = currentSessionId
        if (sessionId.isBlank() || !isLocalMode) {
            _sandboxTerminalState.value = LocalTerminalSession.State.UNAVAILABLE
            return
        }
        viewModelScope.launch {
            val session = sandboxTerminal?.takeIf { it.sessionId == sessionId }
                ?: unified.sandboxTerminal(sessionId)
            if (session == null) {
                _sandboxTerminalState.value = LocalTerminalSession.State.UNAVAILABLE
                return@launch
            }
            if (sandboxTerminal !== session) {
                sandboxTerminal = session
                sandboxTerminalOutputJob?.cancel()
                sandboxTerminalOutputJob = viewModelScope.launch {
                    session.output.collect { chunk -> _sandboxTerminalOutput.emit(chunk) }
                }
                sandboxTerminalStateJob?.cancel()
                sandboxTerminalStateJob = viewModelScope.launch {
                    session.state.collect { state -> _sandboxTerminalState.value = state }
                }
            }
            if (session.isRunning) {
                session.setWindowSize(cols, rows)
            } else {
                session.start(cols, rows)
            }
        }
    }

    /** 转发一段原始字节（按键、控制码、粘贴文本）。 */
    internal fun sendSandboxTerminalBytes(bytes: ByteArray) {
        sandboxTerminal?.takeIf { it.sessionId == currentSessionId }?.sendBytes(bytes)
    }

    /** 终端可见尺寸变化：同步给 PTY，内核会通知 shell 重排。 */
    internal fun resizeSandboxTerminal(cols: Int, rows: Int) {
        sandboxTerminal?.takeIf { it.sessionId == currentSessionId }?.setWindowSize(cols, rows)
    }

    /** 重启终端：结束当前 shell 后按当前尺寸重新拉起（已安装的软件不受影响）。 */
    internal fun restartSandboxTerminal() {
        val session = sandboxTerminal?.takeIf { it.sessionId == currentSessionId } ?: return
        session.stop()
        session.start()
    }

    /** 群聊气泡需要按每条消息的 sender 匹配成员角色卡头像。 */
    private fun loadGroupCharacters(characterIds: List<String>) {
        val selectedIds = characterIds.filter(String::isNotBlank).toSet()
        viewModelScope.launch {
            when (val result = unified.listCharacters()) {
                is Resource.Success -> {
                    val characters = result.data ?: emptyList()
                    _groupCharacters.value = if (selectedIds.isEmpty()) {
                        characters
                    } else {
                        characters.filter { it.id in selectedIds }
                    }
                }
                is Resource.Error -> _groupCharacters.value = emptyList()
                is Resource.Loading -> Unit
            }
        }
    }

    /** 压缩上下文：将早期消息摘要化以节省 token。 */
    fun compressContext() {
        if (currentSessionId.isBlank()) return
        if (blockHistoryMutationWhileDelayPending()) return
        // AI 持续 loop 期间禁止手动压缩上下文（UI 层禁用）：压缩会重写历史边界，
        // 正在执行的 Agent 任务会因此丢失工作记忆；达到阈值后的自动压缩不受影响。
        if (_sending.value || runtime.hasBlockingLocalChatJob()) {
            showToast(string(R.string.chat_compress_agent_running))
            return
        }
        // 本地模式：压缩挂到应用级作用域后台执行，退出会话页面后仍继续，直到完成或应用退出。
        if (isLocalMode) {
            startBackgroundCompression()
            return
        }
        // 远程模式：压缩由服务端执行，维持原有请求-响应行为；
        // 请求期间同样标记为进行中，压缩按钮切换样式。
        val target = runtime
        target.applyContextCompressionNotice(inProgress = true, anchorContent = latestNoticeAnchor())
        viewModelScope.launch {
            try {
                when (val result = unified.compressContext(currentSessionId)) {
                    is Resource.Success -> {
                        val json = result.data
                        val compressed = json?.takeIf { it.isJsonObject }
                            ?.asJsonObject?.get("compressed")?.asBoolean ?: true
                        // 后端返回 archive_session_id，写回当前 session 状态
                        val archiveId = json?.takeIf { it.isJsonObject }
                            ?.asJsonObject?.get("archive_session_id")?.asString
                        if (archiveId != null) {
                            _session.value = _session.value?.copy(archiveSessionId = archiveId)
                        }
                        if (compressed) {
                            showToast(string(R.string.chat_context_compressed))
                            loadMessages()
                        } else {
                            showToast(string(R.string.chat_context_compression_not_needed))
                        }
                    }
                    is Resource.Error -> showError(result.message)
                    is Resource.Loading -> Unit
                }
            } finally {
                target.applyContextCompressionNotice(inProgress = false)
            }
        }
    }

    /**
     * 手动压缩没有单独的"触发消息"：以触发时刻的最后一条可见消息作为锚点，
     * 让"正在压缩"提示跟随在当前对话位置，而不是贴在列表末尾。
     */
    private fun latestNoticeAnchor(): String =
        _messages.value.asReversed().firstOrNull { message ->
            message.id != streamingId &&
                !message.isThinkingCard &&
                !message.content.isNullOrBlank()
        }?.content.orEmpty()

    /**
     * 本地模式：在 [ServiceContainer.applicationScope] 中执行手动上下文压缩。
     *
     * Job 安装到 [ChatSessionState.compressionJob]（计入 hasRetainedWork），
     * 因此退出会话页面后 ChatSessionState 不会被回收，压缩继续执行；
     * 完成结果通过 [ChatSessionState.compressionEvents] 通知当前存活的界面。
     */
    private fun startBackgroundCompression() {
        val target = runtime
        val sessionId = currentSessionId
        val anchor = latestNoticeAnchor()
        // LAZY 启动：先安装再 start，与 startLocalChatCollection 相同的防重复/防竞态模式。
        val job = ServiceContainer.applicationScope.launch(
            start = kotlinx.coroutines.CoroutineStart.LAZY
        ) {
            target.applyContextCompressionNotice(inProgress = true, anchorContent = anchor)
            try {
                val result = unified.compressContext(sessionId)
                when (result) {
                    is Resource.Success -> {
                        val json = result.data
                        val compressed = json?.takeIf { it.isJsonObject }
                            ?.asJsonObject?.get("compressed")?.asBoolean ?: true
                        val archiveId = json?.takeIf { it.isJsonObject }
                            ?.asJsonObject?.get("archive_session_id")?.asString
                        target.compressionEvents.tryEmit(
                            ContextCompressionEvent(
                                sessionId = sessionId,
                                compressed = compressed,
                                archiveSessionId = archiveId
                            )
                        )
                    }
                    is Resource.Error -> target.compressionEvents.tryEmit(
                        ContextCompressionEvent(
                            sessionId = sessionId,
                            compressed = false,
                            error = result.message
                        )
                    )
                    is Resource.Loading -> Unit
                }
            } finally {
                target.applyContextCompressionNotice(inProgress = false)
            }
        }
        if (!target.installCompressionJob(job)) {
            job.cancel()
            showToast(string(R.string.chat_context_compression_in_progress))
            return
        }
        job.invokeOnCompletion {
            if (target.clearCompressionJob(job)) {
                target.applyContextCompressionNotice(inProgress = false)
            }
            ChatSessionManager.pruneIfIdle(target.sessionId)
        }
        job.start()
    }

    /** 输入栏菜单仅提交当前改动。保存期间禁用开关，避免连续写回旧配置。 */
    internal fun saveChatSettings(sessionId: String, request: UpdateSessionRequest, onSaved: () -> Unit = {}) {
        val current = _session.value ?: return
        if (currentSessionId != sessionId || current.id != sessionId ||
            current.companionMode == true || current.readOnly == true || _savingChatSettings.value
        ) return
        if (request.delayReplyEnabled != null || request.delayReplyDelaySeconds != null) {
            if (!current.canConfigureDelay(isLocalMode) || runtime.delayReply.hasPending()) return
        }
        _savingChatSettings.value = true
        viewModelScope.launch {
            try {
                val result = unified.updateSession(sessionId, request)
                if (sessionId != currentSessionId) return@launch
                when (result) {
                    is Resource.Success -> {
                        // 部分远程接口只返回成功标记，完整资料由 sessionChanged 刷新。
                        if (result.data.id == sessionId) _session.value = result.data
                        onSaved()
                        when (request.plotMode) {
                            true -> if (isLocalMode) regeneratePlotChoices() else loadPlotChoices()
                            false -> {
                                _plotChoices.value = emptyList()
                                _plotChoicesLoading.value = false
                            }
                            null -> Unit
                        }
                    }
                    is Resource.Error -> showToast(result.message)
                    is Resource.Loading -> Unit
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (sessionId == currentSessionId) showToast(e.message ?: string(R.string.common_unknown_error))
            } finally {
                _savingChatSettings.value = false
            }
        }
    }

    /** 从归档会话提取 N 轮对话回到当前会话。 */
    fun restoreFromArchive(turns: Int) {
        if (currentSessionId.isBlank()) return
        launchResult(
            block = { unified.restoreFromArchive(currentSessionId, turns) },
            onSuccess = {
                showToast(string(R.string.chat_extracted_from_archive, turns))
                loadMessages()
            }
        )
    }

    /** 查看归档会话：拉取归档会话详情并以只读方式展示。 */
    fun viewArchive(onLoaded: (Session, List<Message>) -> Unit) {
        val archiveId = _session.value?.archiveSessionId ?: return
        launchResult(
            block = { unified.getSession(archiveId) },
            onSuccess = { archiveSession ->
                val sid = archiveSession.id ?: return@launchResult
                launchResult(
                    block = { unified.listMessages(sid) },
                    onSuccess = { msgs -> onLoaded(archiveSession, msgs ?: emptyList()) }
                )
            }
        )
    }

    /** 从指定消息处分叉新会话，成功后回调 [onSuccess] 传入新会话 ID。 */
    fun forkFromMessage(messageId: String, onSuccess: (String) -> Unit) {
        if (currentSessionId.isBlank()) return
        launchResult(
            block = { unified.forkSession(currentSessionId, messageId) },
            onSuccess = { json ->
                val newId = when {
                    json.isJsonObject -> json.asJsonObject.get("new_session_id")?.asString
                        ?: json.asJsonObject.get("id")?.asString
                        ?: json.asJsonObject.get("session_id")?.asString
                    else -> null
                }
                if (newId != null) {
                    showToast(string(R.string.chat_forked_toast))
                    onSuccess(newId)
                } else {
                    showToast(string(R.string.chat_fork_no_id))
                }
            }
        )
    }

    /** 删除单条消息，成功后回调 [onSuccess]。 */
    fun deleteMessage(sessionId: String, messageId: String, onSuccess: () -> Unit = {}) {
        if (blockHistoryMutationWhileDelayPending()) return
        if (_editingMessage.value) return
        if (isLocalMode && _session.value?.companionMode == true) {
            if (sessionId == currentSessionId) beginCompanionMessageChange(CompanionMessageChange(sessionId, messageId), onSuccess)
            return
        }
        // 先从列表移除：孤儿 assistant 保留逻辑会跳过这里记录的 id，
        // 避免随后的 loadMessages 把刚删除的消息当作未落库的孤儿重新加回。
        runtime.deletedMessageIds.add(messageId)
        launchResult(
            block = { unified.deleteMessage(sessionId, messageId) },
            onSuccess = {
                showToast(string(R.string.chat_deleted_toast))
                removeMessageFromUi(messageId)
                onSuccess()
            },
            onError = { message ->
                runtime.deletedMessageIds.remove(messageId)
                showError(message)
            }
        )
    }

    /** 从 UI 列表移除单条消息；消息本不在列表时退回为整体刷新。 */
    private fun removeMessageFromUi(messageId: String) {
        val current = _messages.value
        if (current.none { it.id == messageId }) {
            loadMessages()
            return
        }
        _messages.value = current.filterNot { it.id == messageId }
    }

    /**
     * 编辑消息。
     *
     * @param regenerateAfter `false`（默认语义）＝ 仅保存正文，后续历史原样保留，不触发重新生成；
     *        `true` ＝ 保存后从该消息处重新生成：先删除该消息及其之后的全部历史，再以编辑后的
     *        文本发起新一轮对话（通过反向删除保持远程与本地会话的上下文一致，避免服务端按
     *        消息顺序校验时产生孤儿记录）。
     *
     * AI 消息只支持「仅保存」——重新生成一条中间位置的 AI 回复没有明确语义，
     * 需要重抽应当使用气泡上的「重新生成」。
     */
    fun editMessage(message: Message, editedContent: String, regenerateAfter: Boolean = false) {
        val content = editedContent.trim()
        if (content.isBlank()) {
            showError(string(R.string.chat_edit_message_empty))
            return
        }
        if (blockHistoryMutationWhileDelayPending()) return
        if (_sending.value || _editingMessage.value || runtime.hasBlockingLocalChatJob()) return
        val sessionId = currentSessionId.takeIf(String::isNotBlank) ?: return
        val messageId = message.id?.takeIf(String::isNotBlank) ?: return
        if (!message.isUser) return

        if (isLocalMode && _session.value?.companionMode == true) {
            beginCompanionMessageChange(CompanionMessageChange(sessionId, messageId, content, regenerateAfter))
            return
        }

        // 仅保存：更新正文，其余历史不动。
        if (!regenerateAfter) {
            viewModelScope.launch {
                _editingMessage.value = true
                try {
                    when (val result = unified.updateMessageContent(sessionId, messageId, content)) {
                        is Resource.Success -> {
                            _messages.value = _messages.value.map { current ->
                                if (current.id == messageId) current.copy(content = content) else current
                            }
                        }
                        is Resource.Error -> {
                            loadMessages()
                            showError(result.message ?: string(R.string.chat_edit_message_failed))
                        }
                        is Resource.Loading -> Unit
                    }
                } catch (error: Exception) {
                    loadMessages()
                    showError(error.message ?: string(R.string.chat_edit_message_failed))
                } finally {
                    _editingMessage.value = false
                }
            }
            return
        }

        // 保存并从此处重新生成：沿用「截断该消息及其之后全部历史 + 重发」的既有语义。
        val history = _messages.value.filterNot { it.id == streamingId }
        val messageIndex = history.indexOfFirst { it.id == message.id }
        if (messageIndex < 0) return
        val deleteIds = history.drop(messageIndex).mapNotNull { it.id?.takeIf(String::isNotBlank) }
        if (deleteIds.isEmpty()) return
        // 登记待删 id：截断期间若触发 loadMessages，孤儿保留逻辑不应复活这些消息。
        runtime.deletedMessageIds.addAll(deleteIds)

        viewModelScope.launch {
            _editingMessage.value = true
            var shouldResend = false
            try {
                if (!isLocalMode) {
                    // 服务器模式：服务端本就支持 truncate_after，一次 PUT 完成编辑 + 截断。
                    // 此前反向逐条 DELETE 在失败时会留下只删了一半的会话。
                    when (val result = unified.updateMessageContentAndTruncate(sessionId, messageId, content)) {
                        is Resource.Success -> Unit
                        is Resource.Error -> throw IllegalStateException(
                            result.message ?: string(R.string.chat_edit_message_failed)
                        )
                        is Resource.Loading -> throw IllegalStateException(
                            string(R.string.chat_edit_message_failed)
                        )
                    }
                } else {
                    for (id in deleteIds.asReversed()) {
                        when (val result = unified.deleteMessage(sessionId, id)) {
                            is Resource.Success -> Unit
                            is Resource.Error -> throw IllegalStateException(
                                result.message ?: string(R.string.chat_edit_message_failed)
                            )
                            is Resource.Loading -> throw IllegalStateException(
                                string(R.string.chat_edit_message_failed)
                            )
                        }
                    }
                }
                _messages.value = history.take(messageIndex)
                shouldResend = true
            } catch (error: Exception) {
                loadMessages()
                showError(error.message ?: string(R.string.chat_edit_message_failed))
            } finally {
                _editingMessage.value = false
            }
            if (shouldResend) sendMessage(content, allowDelay = false)
        }
    }

    /**
     * 编辑 AI 消息：只改写正文并就地更新 UI，不重新生成、不影响后续历史。
     *
     * 与用户消息不同，AI 消息没有「从该处重新生成」的入口（中间位置重抽语义不明确），
     * 但改写错别字、修正细节、修剪多余旁白是高频道操作。
     */
    fun editAssistantMessage(message: Message, editedContent: String) {
        val content = editedContent.trim()
        if (content.isBlank()) {
            showError(string(R.string.chat_edit_message_empty))
            return
        }
        if (message.isUser) return
        if (blockHistoryMutationWhileDelayPending()) return
        if (_sending.value || _editingMessage.value || runtime.hasBlockingLocalChatJob()) return
        val sessionId = currentSessionId.takeIf(String::isNotBlank) ?: return
        val messageId = message.id?.takeIf(String::isNotBlank) ?: return

        if (isLocalMode && _session.value?.companionMode == true) {
            beginCompanionMessageChange(CompanionMessageChange(sessionId, messageId, content))
            return
        }

        viewModelScope.launch {
            _editingMessage.value = true
            try {
                when (val result = unified.updateMessageContent(sessionId, messageId, content)) {
                    is Resource.Success -> {
                        val hadAudio = _messages.value.firstOrNull { it.id == messageId }?.audioUrl != null
                        _messages.value = _messages.value.map { current ->
                            if (current.id == messageId) current.copy(content = content, audioUrl = null) else current
                        }
                        invalidateLocalMessageTts(messageId, hadAudio)
                    }
                    is Resource.Error -> {
                        loadMessages()
                        showError(result.message ?: string(R.string.chat_edit_message_failed))
                    }
                    is Resource.Loading -> Unit
                }
            } catch (error: Exception) {
                loadMessages()
                showError(error.message ?: string(R.string.chat_edit_message_failed))
            } finally {
                _editingMessage.value = false
            }
        }
    }

    /** 删除消息下方失败的 AI 生图记录，使失败气泡从会话中消失。 */
    fun deleteMessageImage(imageId: String) {
        launchWith(block = { unified.deleteMessageImage(imageId) })
    }

    /** 根据长按的消息内容创建持久生图任务，并交给 WorkManager 异步执行。 */
    fun generateImageForMessage(message: Message) {
        val sessionId = currentSessionId.takeIf(String::isNotBlank) ?: return
        val messageId = message.id?.takeIf(String::isNotBlank) ?: return
        val messagePrompt = message.displayContent.trim()
        if (messagePrompt.isBlank()) return

        viewModelScope.launch {
            val currentSession = _session.value
            val characterId = currentSession?.characterId
                ?: currentSession?.characterIds?.firstOrNull()
            val character = characterId?.let { id ->
                when (val result = unified.getCharacter(id)) {
                    is Resource.Success -> result.data
                    else -> null
                }
            }
            val prompt = buildMessageImagePrompt(messagePrompt, currentSession, character)
            val referencePath = resolveAvatarUrl(
                character?.portrait
                    ?: character?.avatar
                    ?: currentSession?.portraitUrl
            )
            when (
                val result = unified.enqueueMessageImage(
                    sessionId = sessionId,
                    messageId = messageId,
                    prompt = prompt,
                    referenceImagePath = referencePath
                )
            ) {
                is Resource.Success -> {
                    val context = ServiceContainer.appContext
                    if (context == null) {
                        ServiceContainer.localRepository.failMessageImage(
                            result.data.id,
                            "应用上下文未初始化"
                        )
                        showError(string(R.string.chat_message_image_failed, "应用上下文未初始化"))
                    } else {
                        MessageImageGenerationScheduler.enqueue(context, result.data.id)
                        showToast(string(R.string.chat_message_image_queued_toast))
                    }
                }

                is Resource.Error -> showError(result.message)
                is Resource.Loading -> Unit
            }
        }
    }

    private fun buildMessageImagePrompt(
        messagePrompt: String,
        session: Session?,
        character: CharacterPreset?
    ): String {
        val sections = mutableListOf<String>()
        fun add(label: String, value: String?) {
            value?.trim()?.takeIf { it.isNotBlank() }?.let {
                sections += "$label：${it.take(8_000)}"
            }
        }

        add("角色名", character?.name ?: session?.characterName)
        add("角色描述", character?.description)
        add("基础信息", character?.basicInfo)
        add("性格", character?.personality)
        add("角色场景", character?.scenario ?: session?.scenario)
        add("系统设定", character?.systemPrompt)
        add("行为规则", character?.rules?.joinToString("\n"))
        add("标签", character?.tags?.joinToString(", "))
        add("首条问候", character?.firstMessage)
        add("备用问候", character?.alternateGreetings?.joinToString("\n"))
        add("示例对话", character?.exampleDialogues)
        add("会话设定", session?.systemPrompt)

        return buildString {
            appendLine("请根据下面的画面要求生成一张图片。")
            if (sections.isNotEmpty()) {
                appendLine("角色卡上下文（仅用于保持角色身份、外观、服装、气质与世界观一致，不要把这些说明文字绘制到图片中）：")
                sections.forEach { appendLine(it) }
            }
            appendLine("本次消息的画面要求：")
            appendLine(messagePrompt)
            append("请优先保持角色卡与参考立绘中的人物特征一致，并将消息内容转化为自然的画面构图；图片中不要出现角色卡、提示词或解释文字。")
        }.take(32_000)
    }

    /** 进入多选模式，并预选指定消息。 */
    fun enterSelectionMode(messageId: String) {
        _selectionMode.value = true
        _selectedMessageIds.value = setOf(messageId)
    }

    /** 切换某条消息的选中状态；全部取消后自动退出多选模式。 */
    fun toggleSelection(messageId: String) {
        val current = _selectedMessageIds.value.toMutableSet()
        if (messageId in current) current.remove(messageId) else current.add(messageId)
        _selectedMessageIds.value = current
        if (current.isEmpty()) _selectionMode.value = false
    }

    /** 退出多选模式并清空选中。 */
    fun exitSelectionMode() {
        _selectionMode.value = false
        _selectedMessageIds.value = emptySet()
    }

    /** 删除所有选中的消息，完成后退出多选模式并刷新列表。 */
    fun deleteSelectedMessages() {
        if (blockHistoryMutationWhileDelayPending()) return
        if (_editingMessage.value) return
        val ids = _selectedMessageIds.value.toList()
        if (ids.isEmpty()) return
        val sid = currentSessionId
        if (isLocalMode && _session.value?.companionMode == true) {
            beginCompanionMessageChange(CompanionMessageChange(sid, ids.first(), selectedIds = ids)) { exitSelectionMode() }
            return
        }
        // 与单条删除一致：先登记，防止 loadMessages 的孤儿保留逻辑复活已删消息。
        runtime.deletedMessageIds.addAll(ids)
        viewModelScope.launch {
            // 逐条删除：单条失败不影响其余条目，但失败条数要告诉用户，不能静默吞掉
            var failed = 0
            ids.forEach { id ->
                try { unified.deleteMessage(sid, id) } catch (_: Exception) { failed++ }
            }
            exitSelectionMode()
            _messages.value = _messages.value.filterNot { it.id in ids }
            loadMessages()
            if (failed > 0) showError(string(R.string.chat_delete_selected_partial_failed, failed))
        }
    }

    /** 清空会话所有消息，成功后回调 [onSuccess]。 */
    fun clearMessages(sessionId: String, onSuccess: () -> Unit = {}) {
        if (sessionId == currentSessionId) cancelDelayedReply(removeBubbles = true)
        launchResult(
            block = { unified.clearMessages(sessionId) },
            onSuccess = {
                showToast(string(R.string.chat_messages_cleared))
                _messages.value = emptyList()
                // 历史已清空：分页状态一并复位，避免界面继续触发向上加载
                if (sessionId == currentSessionId) {
                    runtime.hasOlderMessages.value = false
                    runtime.loadingOlderMessages.value = false
                }
                onSuccess()
            }
        )
    }

    /**
     * 离开临时会话时立即归档。
     *
     * 归档后会话不再出现在常规会话列表，需要时可从「归档」筛选继续查看；
     * 应用重启或手动结束后仍会连同消息一起清除。
     */
    fun archiveTemporarySessionOnLeave(sessionId: String = currentSessionId) {
        if (!com.nekobot.app.data.local.TemporarySession.isTemporary(sessionId)) return
        if (sessionId == currentSessionId && _session.value?.archived == true) return
        // ViewModel 可能随之被清理，归档请求交给应用级作用域完成。
        val repository = ServiceContainer.unified
        ServiceContainer.applicationScope.launch {
            runCatching { repository.archiveSession(sessionId) }
                .onSuccess { ServiceContainer.notifySessionChanged(sessionId) }
        }
    }

    /** 结束临时会话：删除会话与其全部消息，成功后返回列表。 */
    fun endTemporarySession(onDone: () -> Unit = {}) {
        val sid = currentSessionId.takeIf { it.isNotBlank() } ?: return onDone()
        // 先停止本轮生成，避免删除后仍有事件回写已不存在的会话。
        if (_sending.value) stop()
        launchResult(
            block = { unified.deleteSession(sid) },
            onSuccess = {
                _messages.value = emptyList()
                onDone()
            }
        )
    }

    override fun onCleared() {
        stopRealtimeLiveTurn()
        messageImagesJob?.cancel()
        super.onCleared()
        // 不取消 eventsJob / localChatJob：让 AI 生成流程在后台继续运行
        // 仅释放本 VM 对 runtime 的引用计数；若没有其他订阅者且无活跃 Job，状态会被清理
        if (currentSessionId.isNotBlank()) {
            ChatSessionManager.release(currentSessionId)
            // 退出会话后等待提醒仍应生效：清掉"当前可见会话"标记，
            // 由等待中心重新评估是否需要系统通知。
            if (ServiceContainer.activeChatSessionId == currentSessionId) {
                ServiceContainer.setActiveChatSession(null)
            }
        }
        // 服务器模式：不主动 leaveSession，让 Socket.IO 继续接收推送，
        // 用户下次进入会话时通过 loadMessages 拉持久化结果即可
    }

    /** 加载最新剧情选项（仅服务器模式 + plot_mode 开启时调用）。 */
    fun loadPlotChoices() {
        if (isLocalMode || currentSessionId.isBlank()) return
        val target = runtime
        val sessionId = target.sessionId
        target.plotChoicesLoading.value = true
        launchResult(
            block = { repo.getLatestPlotChoices(sessionId) },
            onSuccess = { json ->
                val parsed = parsePlotChoices(json)
                if (parsed.isNotEmpty() || target.plotChoices.value.isEmpty()) {
                    target.plotChoices.value = parsed
                }
                target.plotChoicesLoading.value = false
            },
            onError = { message ->
                target.plotChoicesLoading.value = false
                showToast(message.ifBlank { string(R.string.chat_plot_choices_failed_toast) })
            }
        )
    }

    /** 本地模式：从 SharedPreferences 加载已保存的剧情选项 */
    fun loadLocalPlotChoices() {
        if (currentSessionId.isBlank()) return
        val target = runtime
        val sessionId = target.sessionId
        viewModelScope.launch {
            readLocalPlotChoicesInto(target, sessionId)
            target.plotChoicesLoading.value = false
        }
    }

    /** 从本地持久化读取指定会话已保存的剧情选项并写入对应会话状态（不串写其他会话）。 */
    private suspend fun readLocalPlotChoicesInto(target: ChatSessionState, sessionId: String) {
        val json = withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { ServiceContainer.localRepository.getPlotChoices(sessionId) }.getOrNull()
        } ?: return
        runCatching { parsePlotChoices(com.google.gson.JsonParser.parseString(json)) }
            .getOrNull()
            ?.takeIf { it.isNotEmpty() }
            ?.let { target.plotChoices.value = it }
    }

    /**
     * 新一轮回复正文完成后的剧情选项收尾：
     * 保留上一轮选项卡片原地展示（不先清空再显示骨架），后台等待新选项事件或执行兜底拉取；
     * 超时仍未拿到新选项时结束加载态并 Toast 提示，旧选项保留且可手动刷新重试。
     */
    private fun startPlotChoicesPostProcessing(target: ChatSessionState) {
        val sessionId = target.sessionId
        if (sessionId.isBlank()) return
        target.plotChoicesJob?.cancel()
        target.plotChoicesLoading.value = true
        target.plotChoicesJob = ServiceContainer.applicationScope.launch {
            if (isLocalMode) {
                // 本地模式 Phase 6 在 StreamEnd 后继续生成（含模型队列与最多 3 次重试），给足后处理时间
                kotlinx.coroutines.delay(PLOT_CHOICES_LOCAL_TIMEOUT_MS)
                if (target.plotChoicesLoading.value) {
                    readLocalPlotChoicesInto(target, sessionId)
                    target.plotChoicesLoading.value = false
                    if (currentSessionId == sessionId) {
                        showToast(string(R.string.chat_plot_choices_timeout_toast))
                    }
                }
            } else {
                // 服务器模式优先等 Socket 推送 plot_choices；未收到时延迟轮询 HTTP 新选项兜底
                val previousTitles = target.plotChoices.value.map { it.title }
                val startAt = System.currentTimeMillis()
                var firstCheck = true
                while (target.plotChoicesLoading.value &&
                    System.currentTimeMillis() - startAt < PLOT_CHOICES_REMOTE_TIMEOUT_MS
                ) {
                    kotlinx.coroutines.delay(
                        if (firstCheck) PLOT_CHOICES_REMOTE_FIRST_CHECK_MS
                        else PLOT_CHOICES_REMOTE_POLL_INTERVAL_MS
                    )
                    firstCheck = false
                    if (!target.plotChoicesLoading.value) break
                    val result = runCatching { repo.getLatestPlotChoices(sessionId) }.getOrNull()
                    if (result is Resource.Success) {
                        val parsed = parsePlotChoices(result.data)
                        // 只有拿到非空且不同于上一轮的新选项才替换，避免兜底把旧选项/空列表盖回去
                        if (parsed.isNotEmpty() && parsed.map { it.title } != previousTitles) {
                            target.plotChoices.value = parsed
                            target.plotChoicesLoading.value = false
                        }
                    }
                }
                if (target.plotChoicesLoading.value) {
                    target.plotChoicesLoading.value = false
                    if (currentSessionId == sessionId) {
                        showToast(string(R.string.chat_plot_choices_timeout_toast))
                    }
                }
            }
        }
    }

    /** 在发送消息前提交最终剧情选项，并清除同节点的其他选中状态。 */
    private suspend fun commitPlotChoiceSelection(choiceId: String) {
        if (currentSessionId.isBlank()) return
        _plotChoices.value = _plotChoices.value.map { choice ->
            choice.copy(selected = choice.id == choiceId)
        }
        if (isLocalMode) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    val local = ServiceContainer.localRepository
                    val raw = local
                        .getPlotChoices(currentSessionId) ?: "{\"choices\":[]}"
                    val payload = com.google.gson.JsonParser.parseString(raw).asJsonObject
                    val choicesArr = payload.get("choices")?.takeIf { it.isJsonArray }?.asJsonArray
                    choicesArr?.forEach { element ->
                        if (element.isJsonObject) {
                            val obj = element.asJsonObject
                            val id = obj.get("id")?.takeIf { it.isJsonPrimitive }?.asString
                                ?: obj.get("choice_id")?.takeIf { it.isJsonPrimitive }?.asString
                            if (id != null) {
                                obj.addProperty("selected", id == choiceId)
                            }
                        }
                    }
                    local.commitPlotChoiceSelection(
                        sessionId = currentSessionId,
                        choiceId = choiceId,
                        choicesJson = payload.toString()
                    )
                } catch (_: Exception) { }
            }
            return
        }
        try {
            repo.selectPlotChoice(currentSessionId, choiceId)
        } catch (_: Exception) { }
    }

    /** 重新生成剧情选项。 */
    fun regeneratePlotChoices() {
        val target = runtime
        val sessionId = target.sessionId
        if (sessionId.isBlank()) return
        target.plotChoicesJob?.cancel()
        target.plotChoicesJob = null
        target.plotChoicesLoading.value = true
        if (isLocalMode) {
            // 固定到请求发起时的会话；旧选项保留展示，失败时明确 Toast 提示，不静默失败。
            ServiceContainer.applicationScope.launch {
                try {
                    when (val result = unified.plotRegenerateChoices(sessionId)) {
                        is Resource.Success -> {
                            val parsed = parsePlotChoices(result.data)
                            if (parsed.isNotEmpty()) {
                                target.plotChoices.value = parsed
                            } else if (sessionId == currentSessionId) {
                                showToast(string(R.string.chat_plot_choices_failed_toast))
                            }
                        }
                        is Resource.Error -> {
                            if (sessionId == currentSessionId) {
                                showToast(result.message.ifBlank { string(R.string.chat_plot_choices_failed_toast) })
                            }
                        }
                        is Resource.Loading -> Unit
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (sessionId == currentSessionId) {
                        showToast(e.message ?: string(R.string.chat_plot_choices_failed_toast))
                    }
                } finally {
                    target.plotChoicesLoading.value = false
                }
            }
            return
        }
        launchResult(
            block = { repo.regeneratePlotChoices(sessionId) },
            onSuccess = { json ->
                val parsed = parsePlotChoices(json)
                if (parsed.isNotEmpty()) {
                    target.plotChoices.value = parsed
                } else {
                    showToast(string(R.string.chat_plot_choices_failed_toast))
                }
                target.plotChoicesLoading.value = false
            },
            onError = { message ->
                target.plotChoicesLoading.value = false
                showToast(message.ifBlank { string(R.string.chat_plot_choices_failed_toast) })
            }
        )
    }

    /**
     * 准备新 Agent 会话欢迎页的四条候选。
     *
     * 1. 先读取全局 Agent 记忆，有缓存时直接展示缓存候选；
     * 2. 无缓存时本地模式先用骨架占位再调用模型生成，服务器模式直接展示默认候选；
     * 3. 生成失败则回退默认候选，不阻塞输入与发送。
     *
     * @param force true 表示用户点「换一批」，忽略缓存与当前结果重新生成。
     */
    fun ensureAgentWelcomeSuggestions(force: Boolean = false) {
        if (agentWelcomeJob?.isActive == true) return
        if (!force && _agentWelcomeState.value.suggestions.isNotEmpty()) return
        agentWelcomeJob = viewModelScope.launch {
            val defaults = defaultAgentWelcomeSuggestions()
            // 临时会话不读取全局 Agent 记忆，也不把候选写进设置缓存。
            val temporary = com.nekobot.app.data.local.TemporarySession.isTemporary(currentSessionId)
            val memory = if (temporary) "" else withContext(Dispatchers.IO) {
                runCatching { ServiceContainer.unified.readGlobalAgentMemory().content }
                    .getOrDefault("")
            }
            val prefs = ServiceContainer.prefs
            val cacheKey = "${memory.hashCode()}|${AiOutputLanguage.languageTag()}"
            val cached = if (!temporary && !force && prefs.agentWelcomeKey == cacheKey) {
                AgentWelcomeSuggestions.decode(prefs.agentWelcomeSuggestions)
            } else {
                emptyList()
            }
            // 有缓存直接展示，避免每次进入会话都等一次模型。
            if (cached.isNotEmpty()) {
                _agentWelcomeState.value = AgentWelcomeState(
                    suggestions = cached,
                    loading = false,
                    memoryChars = memory.length
                )
                return@launch
            }
            // 服务器模式没有通用补全接口，直接展示默认候选，不进入加载态。
            if (!prefs.isLocalMode) {
                _agentWelcomeState.value = AgentWelcomeState(
                    suggestions = _agentWelcomeState.value.suggestions.ifEmpty { defaults },
                    loading = false,
                    memoryChars = memory.length
                )
                return@launch
            }
            // 首次生成用骨架占位；「换一批」保留当前内容，只显示加载指示，避免内容闪掉。
            _agentWelcomeState.value = AgentWelcomeState(
                suggestions = if (force) _agentWelcomeState.value.suggestions else emptyList(),
                loading = true,
                memoryChars = memory.length
            )
            val generated = runCatching {
                ServiceContainer.unified.generateAgentWelcomeSuggestions(memory)
            }.getOrNull().let { (it as? Resource.Success<List<String>>)?.data.orEmpty() }
            val finalItems = if (generated.isNotEmpty()) {
                (generated.filter { it.isNotBlank() } + defaults)
                    .distinct()
                    .take(AgentWelcomeSuggestions.COUNT)
            } else {
                // 生成失败：「换一批」保留原候选，首次进入回退默认候选。
                _agentWelcomeState.value.suggestions.ifEmpty { defaults }
            }
            if (generated.isNotEmpty() && !temporary) {
                prefs.agentWelcomeSuggestions = AgentWelcomeSuggestions.encode(finalItems)
                prefs.agentWelcomeKey = cacheKey
            }
            _agentWelcomeState.value = AgentWelcomeState(
                suggestions = finalItems,
                loading = false,
                memoryChars = memory.length
            )
        }
    }

    /** 用户点「换一批」：忽略缓存重新请求模型。 */
    fun refreshAgentWelcomeSuggestions() = ensureAgentWelcomeSuggestions(force = true)

    /** 本地默认候选：模型不可用/服务器模式时保证欢迎页仍有四条可选。 */
    private fun defaultAgentWelcomeSuggestions(): List<String> = listOf(
        R.string.agent_welcome_default_1,
        R.string.agent_welcome_default_2,
        R.string.agent_welcome_default_3,
        R.string.agent_welcome_default_4
    ).map { string(it) }.filter { it.isNotBlank() }

    /** 旧缓存和远程选项可能没有意图短标签。 */
    private fun parsePlotChoices(json: JsonElement?): List<PlotChoice> {
        if (json == null || !json.isJsonObject) return emptyList()
        val arr = json.asJsonObject.get("choices")?.takeIf { it.isJsonArray }?.asJsonArray
            ?: return emptyList()
        return arr.mapNotNull { el ->
            if (!el.isJsonObject) return@mapNotNull null
            val obj = el.asJsonObject
            fun field(name: String) = obj.get(name)?.takeIf { it.isJsonPrimitive }?.asString
            PlotChoice(
                id = field("id") ?: field("choice_id").orEmpty(),
                title = field("text") ?: field("title").orEmpty(),
                description = field("intent") ?: field("description").orEmpty(),
                selected = field("selected").toBoolean(),
                tag = field("tag").orEmpty()
            )
        }.filter { it.id.isNotBlank() && it.title.isNotBlank() }.take(3)
    }
}

/** 剧情选项数据类。 */

/**
 * 计算刷新结果 [fresh] 之前已加载的更早消息前缀。
 *
 * [fresh] 只是最近一页消息；通过向上翻页加载过的更早历史不在其中。刷新合并时
 * 需要按"fresh 首条消息在当前列表中的位置"把前缀保留下来，否则用户翻过的历史会被整段丢掉。
 * 找不到锚点（会话刚被清空、换库等）时返回空列表，退化为只展示 fresh。
 */
internal fun olderMessagesPrefixOf(current: List<Message>, fresh: List<Message>): List<Message> {
    val anchorId = fresh.firstOrNull()?.id?.takeIf(String::isNotBlank) ?: return emptyList()
    val anchorIndex = current.indexOfFirst { it.id == anchorId }
    return if (anchorIndex > 0) current.subList(0, anchorIndex).toList() else emptyList()
}
