package com.nekobot.app.ui.screens.home

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nekobot.app.R
import com.nekobot.app.ServiceContainer
import com.nekobot.app.data.model.Skill
import com.nekobot.app.data.model.WorkspaceSet
import com.nekobot.app.data.repository.Resource
import com.nekobot.app.ui.components.ErrorToast
import com.nekobot.app.ui.components.NekoDetailTopBar
import com.nekobot.app.ui.components.NekoIconAction
import com.nekobot.app.ui.components.NekoSegmentedControl
import com.nekobot.app.ui.components.WorkspaceSetEntryRow
import com.nekobot.app.ui.components.WorkspaceSetGroupHeader
import com.nekobot.app.ui.components.WorkspaceSetListModeToggle
import com.nekobot.app.ui.components.WorkspaceSetPickerDialog
import com.nekobot.app.ui.components.nekoCaptionStyle
import com.nekobot.app.ui.components.nekoRowSubtitleStyle
import com.nekobot.app.ui.components.nekoRowTitleStyle
import com.nekobot.app.ui.components.nekoSectionLabelStyle
import com.nekobot.app.ui.components.nekoTextSize
import com.nekobot.app.ui.components.rememberWorkspaceSetController
import com.nekobot.app.ui.components.workspaceSetNameOf
import com.nekobot.app.ui.screens.chat.ChatCommandCandidate
import com.nekobot.app.ui.screens.chat.CommandSuggestionPanel
import com.nekobot.app.ui.screens.chat.MAX_CHAT_ATTACHMENT_PICK
import com.nekobot.app.ui.screens.chat.PendingAttachmentStore
import com.nekobot.app.ui.screens.chat.buildChatCommandCandidates
import com.nekobot.app.ui.screens.chat.chatGuessAttachmentMime
import com.nekobot.app.ui.screens.chat.chatReadUriFile
import com.nekobot.app.ui.screens.sessions.SessionListRow
import com.nekobot.app.ui.screens.sessions.buildWorkspaceSetSections
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val AgentConsole = Color(0xFF1B2329)
private val AgentMint = Color(0xFF8FD3B6)

/**
 * Agent 模式首页：一个还没建会话的欢迎页。
 *
 * 页面本身只在内存里维护草稿，只有点发送时才真正创建会话，
 * 然后把这句话交给会话页作为第一条消息（见 ChatPendingPrompt）。
 * 草稿可以带附件（+ 号上传）与斜杠命令（输入 / 弹出命令面板）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AgentModeScreen(
    sessions: List<SessionListRow>,
    creating: Boolean,
    error: String?,
    onErrorShown: () -> Unit,
    onBack: () -> Unit,
    onHome: () -> Unit,
    onOpenChat: (String) -> Unit,
    /** 新建会话后进入聊天：这一页从返回栈退掉，返回时直接回首页。 */
    onChatCreated: (String) -> Unit,
    onOpenSessions: () -> Unit,
    onProjects: (String?) -> Unit,
    onSwitchMode: (HomeMode) -> Unit,
    /** 工作集列表：新建会话时可选，侧栏按工作集折叠时用来取名称。 */
    workspaceSets: List<WorkspaceSet>,
    /** 工作集有变化（新建 / 重命名 / 删除）后刷新列表。 */
    onWorkspaceSetsChanged: () -> Unit,
    /** 建会话并把草稿附件上传到新会话；工作集为 null 表示不加入工作集。 */
    onCreateSession: (String, List<Map<String, Any>>, String?, (String, Int) -> Unit) -> Unit
) {
    val context = LocalContext.current
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var input by rememberSaveable { mutableStateOf("") }
    // 草稿附件：会话还没创建，先暂存在固定的草稿目录里，发送后随第一句话上传
    var draftAttachments by remember { mutableStateOf<List<Map<String, Any>>>(emptyList()) }
    var fileBusy by remember { mutableStateOf(false) }
    // 选中命令后先收起面板，等输入变化再重新弹出（与聊天页一致）
    var dismissedCommandInput by rememberSaveable { mutableStateOf<String?>(null) }
    var enabledSkills by remember { mutableStateOf<List<Skill>>(emptyList()) }
    // 新会话要加入的工作集：默认不加入，可在这里选择或在弹窗里新建
    var selectedWorksetId by rememberSaveable { mutableStateOf<String?>(null) }
    var showWorksetPicker by remember { mutableStateOf(false) }
    val worksetController = rememberWorkspaceSetController()
    val busy = creating || fileBusy
    val canSend = (input.isNotBlank() || draftAttachments.isNotEmpty()) && !busy
    val activeWorksetId = selectedWorksetId?.takeIf { id ->
        worksetController.sets.any { it.id == id } || workspaceSets.any { it.id == id }
    }
    val activeWorksetName = workspaceSetNameOf(
        worksetController.sets.ifEmpty { workspaceSets },
        activeWorksetId
    )

    // 真正落库建会话：草稿（可带附件）作为新会话的第一句话。
    // 抽屉里的「新建 Agent 会话」也走这里：草稿为空时就是直接开一段空白会话。
    val startSession: () -> Unit = {
        onCreateSession(input.trim(), draftAttachments, activeWorksetId) { sessionId, failedAttachments ->
            if (failedAttachments > 0) {
                Toast.makeText(
                    context,
                    context.getString(R.string.chat_attachments_failed, failedAttachments),
                    Toast.LENGTH_SHORT
                ).show()
            }
            // 暂存副本已上传到新会话工作区，这里清掉，避免留下孤儿文件
            PendingAttachmentStore.discard(context, PendingAttachmentStore.DRAFT_STAGING_KEY)
            input = ""
            draftAttachments = emptyList()
            onChatCreated(sessionId)
        }
    }
    val submit: () -> Unit = {
        if (canSend) startSession()
    }

    // 上次没发出去就退出页面时残留的草稿暂存，在进入页面时清掉
    LaunchedEffect(Unit) {
        PendingAttachmentStore.discard(context, PendingAttachmentStore.DRAFT_STAGING_KEY)
    }
    // /skill 候选与聊天页同源：只列已启用且有名字的 Skill
    LaunchedEffect(Unit) {
        enabledSkills = when (val result = ServiceContainer.unified.listSkills()) {
            is Resource.Success -> result.data.orEmpty()
                .filter { it.enabled && it.name.isNotBlank() }
                .sortedBy { it.name.lowercase() }
            else -> emptyList()
        }
    }
    val commandCandidates = remember(input, enabledSkills, dismissedCommandInput) {
        if (input == dismissedCommandInput) {
            emptyList()
        } else {
            buildChatCommandCandidates(input, enabledSkills, skillsEnabled = true, context = context)
        }
    }

    // 文件选择器：任意类型、可多选，选中后复制到草稿暂存目录
    val pickFile = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        fileBusy = true
        scope.launch {
            var failedCount = 0
            val staged = withContext(Dispatchers.IO) {
                uris.take(MAX_CHAT_ATTACHMENT_PICK).mapNotNull { uri ->
                    val payload = chatReadUriFile(context, uri)
                    if (payload == null) {
                        failedCount++
                        return@mapNotNull null
                    }
                    val (name, bytes) = payload
                    PendingAttachmentStore.stage(
                        context,
                        PendingAttachmentStore.DRAFT_STAGING_KEY,
                        name,
                        chatGuessAttachmentMime(name),
                        bytes
                    ) ?: run {
                        failedCount++
                        null
                    }
                }
            }
            fileBusy = false
            if (staged.isNotEmpty()) draftAttachments = draftAttachments + staged
            if (failedCount > 0) {
                Toast.makeText(
                    context,
                    context.getString(R.string.chat_attachments_failed, failedCount),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    BackHandler(enabled = drawerState.isOpen) {
        scope.launch { drawerState.close() }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                modifier = Modifier.fillMaxWidth(0.8f),
                drawerShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
                drawerContainerColor = MaterialTheme.colorScheme.background,
                windowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0)
            ) {
                AgentDrawerContent(
                    sessions = sessions,
                    workspaceSets = workspaceSets,
                    creating = creating,
                    busy = busy,
                    onClose = { scope.launch { drawerState.close() } },
                    onNewSession = {
                        // 先收起抽屉再建会话：成功后这一页会被退掉，直接进聊天
                        scope.launch { drawerState.close() }
                        startSession()
                    },
                    onHome = onHome,
                    onOpenSessions = onOpenSessions,
                    onProjects = onProjects,
                    onSwitchMode = onSwitchMode,
                    onOpenChat = { id ->
                        scope.launch { drawerState.close() }
                        onOpenChat(id)
                    }
                )
            }
        }
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                NekoDetailTopBar(
                    title = stringResource(R.string.home_agent_bar_title),
                    onBack = onBack,
                    backContentDescription = stringResource(R.string.common_back),
                    actions = {
                        NekoIconAction(
                            icon = Icons.Filled.Menu,
                            contentDescription = stringResource(R.string.home_agent_menu),
                            onClick = { scope.launch { drawerState.open() } }
                        )
                    }
                )
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .imePadding()
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp)
                ) {
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(6.dp)
                                .background(AgentMint, CircleShape)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "AGENT",
                            style = nekoCaptionStyle().copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.home_agent_title),
                        style = nekoRowTitleStyle().copy(
                            fontSize = nekoTextSize(28f),
                            lineHeight = nekoTextSize(36f),
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.4).sp
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.home_agent_hint),
                        style = nekoRowSubtitleStyle().copy(
                            fontSize = nekoTextSize(13f),
                            lineHeight = nekoTextSize(20f)
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(20.dp))
                    // 工作集：新会话可以加入某个工作集（多个会话共用一个工作区）
                    if (ServiceContainer.prefs.isLocalMode) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            WorkspaceSetEntryRow(
                                currentName = activeWorksetName,
                                onClick = { showWorksetPicker = true },
                                modifier = Modifier.weight(1f)
                            )
                            androidx.compose.material3.TextButton(onClick = { onProjects(null) },
                                modifier = Modifier.widthIn(max = 144.dp)) {
                                Text(stringResource(R.string.project_center))
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    AgentConsolePanel(input = input, creating = creating)
                    Spacer(Modifier.height(22.dp))
                    Text(
                        text = stringResource(R.string.home_agent_try),
                        style = nekoSectionLabelStyle(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 2.dp, bottom = 10.dp)
                    )
                    listOf(
                        R.string.home_agent_try_1,
                        R.string.home_agent_try_2,
                        R.string.home_agent_try_3
                    ).forEach { res ->
                        val text = stringResource(res)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                                .clickable { input = text }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = text,
                                style = nekoRowSubtitleStyle().copy(fontSize = nekoTextSize(13f)),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }
                AgentComposer(
                    input = input,
                    onInputChange = {
                        input = it
                        // 输入变化后重新允许命令面板弹出
                        if (it != dismissedCommandInput) dismissedCommandInput = null
                    },
                    canSend = canSend,
                    creating = creating,
                    busy = busy,
                    attachments = draftAttachments,
                    onRemoveAttachment = { target ->
                        draftAttachments = draftAttachments.filterNot { it === target }
                        PendingAttachmentStore.deleteStaged(context, target["path"] as? String)
                    },
                    onPickFile = { pickFile.launch("*/*") },
                    commandCandidates = commandCandidates,
                    onPickCommand = { candidate ->
                        input = candidate.insertion
                        dismissedCommandInput = candidate.insertion
                    },
                    onSubmit = submit
                )
            }
        }
    }

    ErrorToast(message = error, onShown = onErrorShown)
    ErrorToast(message = worksetController.error, onShown = worksetController::clearError)

    if (showWorksetPicker) {
        WorkspaceSetPickerDialog(
            controller = worksetController,
            selectedId = activeWorksetId,
            allowNone = true,
            onPick = { picked ->
                selectedWorksetId = picked
                showWorksetPicker = false
            },
            onDismiss = { showWorksetPicker = false },
            onDataChanged = onWorkspaceSetsChanged
        )
    }
}

/** 快照式终端面板：把「还没发出的那句话」和两条状态回显出来。 */
@Composable
private fun AgentConsolePanel(input: String, creating: Boolean) {
    val placeholder = stringResource(R.string.home_agent_console_placeholder)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(AgentConsole)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        ConsoleLine(
            marker = "›",
            text = input.ifBlank { placeholder },
            highlighted = input.isNotBlank(),
            dim = input.isBlank()
        )
        ConsoleLine(
            marker = "·",
            text = stringResource(
                if (creating) R.string.home_agent_console_creating else R.string.home_agent_console_ready
            ),
            highlighted = creating,
            dim = !creating
        )
        ConsoleLine(
            marker = "→",
            text = stringResource(R.string.home_agent_console_next),
            highlighted = false,
            dim = true
        )
    }
}

@Composable
private fun ConsoleLine(marker: String, text: String, highlighted: Boolean, dim: Boolean) {
    Row(verticalAlignment = Alignment.Top) {
        Text(
            text = marker,
            style = nekoCaptionStyle().copy(fontFamily = FontFamily.Monospace),
            color = if (highlighted) AgentMint else Color(0xFF8FD3B6).copy(alpha = 0.45f),
            modifier = Modifier.width(16.dp)
        )
        Text(
            text = text,
            style = nekoRowSubtitleStyle().copy(
                fontSize = nekoTextSize(12.5f),
                lineHeight = nekoTextSize(19f),
                fontFamily = FontFamily.Monospace
            ),
            color = Color(0xFFE8EFEC).copy(alpha = if (dim) 0.55f else 0.92f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** 底部输入区：+ 号上传附件、斜杠命令面板、细边框输入框 + 圆形发送键。 */
@Composable
private fun AgentComposer(
    input: String,
    onInputChange: (String) -> Unit,
    canSend: Boolean,
    /** 会话创建中：发送键转圈。 */
    creating: Boolean,
    /** 附件处理/会话创建等任一进行中：禁用输入与按钮。 */
    busy: Boolean,
    attachments: List<Map<String, Any>>,
    onRemoveAttachment: (Map<String, Any>) -> Unit,
    onPickFile: () -> Unit,
    commandCandidates: List<ChatCommandCandidate>,
    onPickCommand: (ChatCommandCandidate) -> Unit,
    onSubmit: () -> Unit
) {
    val shape = RoundedCornerShape(30.dp)
    // 与聊天页输入胶囊同一套：暖白渐变底 + 细描边 + 内嵌圆形发送键
    val fill = Brush.linearGradient(
        colorStops = arrayOf(
            0f to MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            0.55f to MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
            1f to MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
        )
    )
    val borderBrush = Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = 0.55f),
            MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
        )
    )
    val sendBrush = if (canSend) {
        Brush.linearGradient(
            listOf(
                MaterialTheme.colorScheme.primary,
                MaterialTheme.colorScheme.primary.copy(alpha = 0.72f)
            )
        )
    } else {
        SolidColor(MaterialTheme.colorScheme.surface.copy(alpha = 0.55f))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(top = 8.dp, bottom = 10.dp)
    ) {
        if (attachments.isNotEmpty()) {
            AgentDraftAttachments(attachments = attachments, onRemove = onRemoveAttachment)
        }
        // 输入 / 后弹出命令面板：与聊天页同一组件（长按看完整说明）
        if (commandCandidates.isNotEmpty()) {
            CommandSuggestionPanel(
                candidates = commandCandidates,
                showAllCommands = input.trimStart() == "/",
                onPick = onPickCommand
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .shadow(
                    elevation = 12.dp,
                    shape = shape,
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = 0.06f),
                    spotColor = Color.Black.copy(alpha = 0.09f)
                )
                .clip(shape)
                .background(brush = fill, shape = shape)
                .border(width = 1.dp, brush = borderBrush, shape = shape)
                .padding(6.dp)
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                // + 号：选择文件作为草稿附件，发送时随第一句话上传
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f))
                        .clickable(enabled = !busy, onClick = onPickFile),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = stringResource(R.string.home_agent_attach),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(Modifier.width(4.dp))
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp, max = 120.dp)
                        .padding(horizontal = 8.dp, vertical = 11.dp)
                ) {
                    if (input.isEmpty()) {
                        Text(
                            text = stringResource(R.string.home_agent_placeholder),
                            style = nekoRowSubtitleStyle().copy(fontSize = nekoTextSize(13.5f)),
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = input,
                        onValueChange = onInputChange,
                        enabled = !busy,
                        textStyle = TextStyle(
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = nekoTextSize(14f),
                            lineHeight = nekoTextSize(21f)
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(brush = sendBrush, shape = CircleShape)
                        .clickable(enabled = canSend, onClick = onSubmit),
                    contentAlignment = Alignment.Center
                ) {
                    if (creating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            // 创建中按钮是浅色底，转圈用主色才看得见
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = stringResource(R.string.home_agent_send),
                            tint = if (canSend) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
            }
        }
    }
}

/** 草稿附件条：文件名 + 移除按钮，只保留必要信息。 */
@Composable
private fun AgentDraftAttachments(
    attachments: List<Map<String, Any>>,
    onRemove: (Map<String, Any>) -> Unit
) {
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(
            items = attachments,
            key = { attachment -> "${attachment["name"]}:${attachment["path"]}" }
        ) { attachment ->
            val name = attachment["name"] as? String ?: return@items
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Row(
                    modifier = Modifier.padding(start = 10.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.AttachFile,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = name,
                        style = nekoCaptionStyle(),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 180.dp)
                    )
                    IconButton(
                        onClick = { onRemove(attachment) },
                        modifier = Modifier.size(26.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.common_remove),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }
        }
    }
}

/** 左侧抽屉：新建会话 + 返回主页 + 快速切模式 + 会话列表。 */
@Composable
private fun AgentDrawerContent(
    sessions: List<SessionListRow>,
    workspaceSets: List<WorkspaceSet>,
    /** 会话创建中：新建按钮转圈并禁用。 */
    creating: Boolean,
    /** 任一进行中（附件处理/会话创建）：按钮不可点。 */
    busy: Boolean,
    onClose: () -> Unit,
    onNewSession: () -> Unit,
    onHome: () -> Unit,
    onOpenSessions: () -> Unit,
    onProjects: (String?) -> Unit,
    onSwitchMode: (HomeMode) -> Unit,
    onOpenChat: (String) -> Unit
) {
    // 排列方式偏好与会话页共用：切换后两处同时生效
    val groupBySet by ServiceContainer.prefs.agentSessionGroupByWorkspaceSetFlow.collectAsStateWithLifecycle()
    // 折叠的分组（仅在当前抽屉存活期间有效）
    var collapsedSections by remember { mutableStateOf(emptySet<String>()) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.home_agent_drawer_title),
                style = nekoRowTitleStyle().copy(
                    fontSize = nekoTextSize(18f),
                    fontWeight = FontWeight.SemiBold
                ),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            NekoIconAction(
                icon = Icons.Filled.Close,
                contentDescription = stringResource(R.string.common_close),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                onClick = onClose
            )
        }
        // 新建 Agent 会话：不等输入，直接开一段新会话（草稿有内容会一并带过去）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f))
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                    shape = RoundedCornerShape(14.dp)
                )
                .clickable(enabled = !busy, onClick = onNewSession)
                .heightIn(min = 44.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.home_agent_drawer_new),
                style = nekoRowTitleStyle(),
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (creating) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        // 返回主页
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onHome)
                .padding(vertical = 12.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Home,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(19.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.home_agent_drawer_home),
                style = nekoRowTitleStyle(),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        ModeThinDivider(Modifier.padding(vertical = 6.dp))
        ModeSectionLabel(stringResource(R.string.home_agent_drawer_modes))
        NekoSegmentedControl(
            options = listOf(
                stringResource(R.string.shell_seg_character),
                stringResource(R.string.shell_seg_agent)
            ),
            selectedIndex = HomeMode.AGENT.ordinal,
            onSelect = { index ->
                val target = HomeMode.entries.getOrNull(index) ?: return@NekoSegmentedControl
                if (target != HomeMode.AGENT) {
                    onClose()
                    onSwitchMode(target)
                }
            }
        )
        ModeThinDivider(Modifier.padding(vertical = 12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.home_agent_drawer_sessions),
                style = nekoSectionLabelStyle(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = stringResource(R.string.home_mode_all_sessions),
                style = nekoCaptionStyle(),
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = {
                        onClose()
                        onOpenSessions()
                    })
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            )
        }
        // 排列方式：按时间列表 / 按工作集折叠（与会话页共用同一份偏好）
        if (ServiceContainer.prefs.isLocalMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.workspace_set_list_mode),
                    style = nekoCaptionStyle(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                WorkspaceSetListModeToggle(
                    groupBySet = groupBySet,
                    onToggle = { ServiceContainer.prefs.agentSessionGroupByWorkspaceSet = it }
                )
            }
        }
        if (sessions.isEmpty()) {
            Text(
                text = stringResource(R.string.home_agent_drawer_empty),
                style = nekoRowSubtitleStyle(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 18.dp, horizontal = 4.dp)
            )
        } else if (!groupBySet) {
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(sessions, key = { it.key }) { row ->
                    val id = row.id ?: return@items
                    ModeSessionRow(
                        row = row,
                        tint = MaterialTheme.colorScheme.tertiary,
                        onClick = { onOpenChat(id) }
                    )
                }
            }
        } else {
            val sections = remember(sessions, workspaceSets) {
                buildWorkspaceSetSections(sessions, workspaceSets)
            }
            LazyColumn(modifier = Modifier.weight(1f)) {
                sections.forEach { section ->
                    val sectionCollapsed = section.key in collapsedSections
                    item(key = "section:${section.key}") {
                        WorkspaceSetGroupHeader(
                            title = section.title ?: stringResource(R.string.workspace_set_group_other),
                            onOpenProject = section.worksetId?.let { id ->
                                {
                                    onClose()
                                    onProjects(id)
                                }
                            },
                            sessionCount = section.sessionCount,
                            collapsed = sectionCollapsed,
                            onToggle = {
                                collapsedSections = if (sectionCollapsed) {
                                    collapsedSections - section.key
                                } else {
                                    collapsedSections + section.key
                                }
                            }
                        )
                    }
                    if (!sectionCollapsed) {
                        items(section.rows, key = { it.key }) { row ->
                            val id = row.id ?: return@items
                            ModeSessionRow(
                                row = row,
                                tint = MaterialTheme.colorScheme.tertiary,
                                onClick = { onOpenChat(id) }
                            )
                        }
                    }
                }
            }
        }
    }
}
