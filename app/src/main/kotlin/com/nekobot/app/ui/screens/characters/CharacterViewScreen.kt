package com.nekobot.app.ui.screens.characters

import com.nekobot.app.data.repository.CharacterDeleteApproval
import androidx.compose.ui.platform.LocalResources

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material3.*
import com.nekobot.app.ui.components.BorderlessAssistChip as AssistChip
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import coil.compose.AsyncImage
import com.nekobot.app.R
import com.nekobot.app.ServiceContainer
import com.nekobot.app.data.local.AppMode
import com.nekobot.app.data.local.card.CharacterExportFormat
import com.nekobot.app.data.model.CharacterPreset
import com.nekobot.app.data.model.CreateSessionRequest
import com.nekobot.app.data.model.GreetingProfileCodec
import com.nekobot.app.data.model.RELATIONSHIP_STATE_SOURCE_INHERIT
import com.nekobot.app.data.repository.Resource
import com.nekobot.app.ui.screens.sessions.CompanionRelationshipScreen
import com.nekobot.app.ui.components.GlassCard
import com.nekobot.app.ui.components.LoadingOverlay
import com.nekobot.app.ui.components.MarkdownText
import com.nekobot.app.ui.components.NekoDialog
import com.nekobot.app.ui.components.RelationshipStateSourceSelector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 角色详情只读视图 ViewModel：仅加载展示，不维护编辑字段。
 */
class CharacterViewModelView(characterId: String) : com.nekobot.app.ui.BaseViewModel() {

    private val _character = MutableStateFlow<CharacterPreset?>(null)
    val character: StateFlow<CharacterPreset?> = _character.asStateFlow()
    val companionSessionId = MutableStateFlow<String?>(null)
    val modeResolved = MutableStateFlow(false)

    init { load(characterId) }

    fun load(id: String) {
        modeResolved.value = false
        launchResult(
            block = {
                val owner = if (isLocalMode) ServiceContainer.localRepository.companionSessionForCharacter(id) else null
                unified.getCharacter(id).also { result -> if (result is Resource.Success) {
                    companionSessionId.value = owner; modeResolved.value = true
                } }
            },
            onSuccess = { _character.value = it }
        )
    }

    fun delete(approval:CharacterDeleteApproval, onSuccess: () -> Unit) {
        val id = _character.value?.id ?: return
        launchResult(
            block = { unified.deleteCharacter(id,approval) },
            onSuccess = { onSuccess() }
        )
    }

    /**
     * 用当前角色直接创建一个名为"新会话"的会话，成功后回调 [onSuccess] 传入新会话 ID。
     * 复用与 SessionsScreen 一致的请求结构（character 模式）。
     */
    fun createSessionWithCharacter(
        relationshipStateSource: String,
        onSuccess: (String) -> Unit,
        onError: () -> Unit = {},
        firstMessage: String? = null,
        initialRelationshipOverride: Map<String, Int>? = null,
        initialSceneOverride: Map<String, String>? = null
    ) {
        val c = _character.value ?: return
        if (!modeResolved.value) { onError(); return }
        if (companionSessionId.value != null) {
            launchResult(
                block = { Resource.Success(requireNotNull(ServiceContainer.localRepository.companionSessionForCharacter(requireNotNull(c.id))) { string(R.string.single_role_character_ownership_changed_reopen_this_page) }) },
                onSuccess = onSuccess,
                onError = { showError(it); onError() }
            )
            return
        }
        val req = CreateSessionRequest(
            name = string(R.string.character_new_session),
            sessionMode = "character",
            characterId = c.id,
            systemPrompt = c.systemPrompt?.takeIf { it.isNotBlank() },
            firstMessage = firstMessage?.takeIf { it.isNotBlank() } ?: c.firstMessage?.takeIf { it.isNotBlank() },
            scenario = c.scenario?.takeIf { it.isNotBlank() },
            senderName = c.displayName,
            senderAvatar = c.avatar,
            senderPortrait = c.portrait,
            userId = ServiceContainer.prefs.username.takeIf { it.isNotBlank() },
            relationshipStateSource = relationshipStateSource,
            initialRelationshipOverride = initialRelationshipOverride?.takeIf { it.isNotEmpty() },
            initialSceneOverride = initialSceneOverride?.takeIf { it.isNotEmpty() }
        )
        launchResult(
            block = { unified.createSession(req) },
            onSuccess = { session ->
                val id = session?.id
                if (id != null) onSuccess(id) else onError()
            },
            onError = {
                showError(it)
                onError()
            }
        )
    }

}

/**
 * 角色详情只读展示页：点击角色卡片进入；右上角"编辑"按钮进入 [CharacterDetailScreen]。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CharacterViewScreen(
    characterId: String,
    onBack: () -> Unit,
    onEdit: (String) -> Unit,
    onOpenChat: (String) -> Unit = {}
) {
    val textResources = LocalResources.current
    val vm: CharacterViewModelView = viewModel(
        key = "char_view_$characterId",
        factory = viewModelFactory { initializer { CharacterViewModelView(characterId) } }
    )
    val character by vm.character.collectAsStateWithLifecycle()
    val loading by vm.loading.collectAsStateWithLifecycle()
    val companionSessionId by vm.companionSessionId.collectAsStateWithLifecycle()
    val modeResolved by vm.modeResolved.collectAsStateWithLifecycle()
    val loadError by vm.error.collectAsStateWithLifecycle()
    var showDeleteDialog by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var pendingExportFormat by remember { mutableStateOf<CharacterExportFormat?>(null) }
    var creatingSession by remember { mutableStateOf(false) }
    var showRelationshipSourceDialog by remember { mutableStateOf(false) }
    var relationshipStateSource by remember { mutableStateOf(RELATIONSHIP_STATE_SOURCE_INHERIT) }
    var selectedGreetingPos by remember(characterId) { mutableIntStateOf(0) }
    val greetingChoices = remember(character?.id, character?.firstMessage, character?.alternateGreetings, character?.state) {
        character?.let {
            GreetingProfileCodec.options(it.firstMessage ?: it.greeting, it.alternateGreetings, it.state)
        }.orEmpty().filter { it.text.isNotBlank() }.distinctBy { it.text }
    }
    val greetingPos = if (greetingChoices.isEmpty()) 0 else selectedGreetingPos.coerceIn(0, greetingChoices.lastIndex)
    val selectedGreetingOption = greetingChoices.getOrNull(greetingPos)
    val appMode by ServiceContainer.appModeFlow.collectAsStateWithLifecycle()
    var modelQueueOpen by androidx.compose.runtime.saveable.rememberSaveable(characterId) { mutableStateOf(false) }
    var relationshipOpen by androidx.compose.runtime.saveable.rememberSaveable(characterId) { mutableStateOf(false) }
    if (appMode == AppMode.LOCAL && relationshipOpen && companionSessionId != null) {
        CompanionRelationshipScreen(companionSessionId!!) { relationshipOpen = false }
        return
    }
    if (appMode == AppMode.LOCAL && modelQueueOpen) {
        CharacterModelQueueScreen(characterId) { modelQueueOpen = false }
        return
    }
    val context = LocalContext.current
    LaunchedEffect(loadError) { loadError?.let { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show(); vm.clearError() } }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val exportSuccessText = stringResource(R.string.character_export_success)
    val exportFailedText = stringResource(R.string.character_export_failed)

    fun writeExport(uri: android.net.Uri?, format: CharacterExportFormat?) {
        pendingExportFormat = null
        val preset = character
        if (uri == null || format == null || preset == null) return
        scope.launch {
            exporting = true
            try {
                val bytes = buildCharacterExportBytes(context, preset, format)
                val ok = writeCharacterExportToUri(context, uri, bytes)
                android.widget.Toast.makeText(
                    context, if (ok) exportSuccessText else exportFailedText, android.widget.Toast.LENGTH_SHORT
                ).show()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                android.widget.Toast.makeText(context, exportFailedText, android.widget.Toast.LENGTH_SHORT).show()
            } finally {
                exporting = false
            }
        }
    }
    val jsonExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> writeExport(uri, pendingExportFormat) }
    val pngExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/png")
    ) { uri -> writeExport(uri, pendingExportFormat) }

    fun selectGreetingAt(position: Int) {
        if (greetingChoices.isEmpty()) return
        val size = greetingChoices.size
        selectedGreetingPos = ((position % size) + size) % size
    }

    fun selectRandomGreeting() {
        if (greetingChoices.size <= 1) return
        val others = greetingChoices.indices.filter { it != greetingPos }
        if (others.isNotEmpty()) selectedGreetingPos = others.random()
    }

    fun createCharacterSession(source: String) {
        if (creatingSession) return
        creatingSession = true
        vm.createSessionWithCharacter(
            relationshipStateSource = source,
            onSuccess = { sessionId ->
                creatingSession = false
                onOpenChat(sessionId)
            },
            onError = { creatingSession = false },
            firstMessage = selectedGreetingOption?.text,
            initialRelationshipOverride = selectedGreetingOption?.profile?.relationship?.takeIf { it.isNotEmpty() },
            initialSceneOverride = selectedGreetingOption?.profile?.scene?.takeIf { it.isNotEmpty() }
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        character?.displayName ?: stringResource(R.string.character_detail_title),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.common_back),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                },
                actions = {
                    // 导出角色卡：选择 Nekobot JSON 或酒馆 PNG / V2 / V3 JSON
                    IconButton(
                        onClick = { showExportDialog = true },
                        enabled = !exporting && character != null
                    ) {
                        if (exporting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            Icon(Icons.Filled.IosShare, contentDescription = stringResource(R.string.character_export_title), tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                    IconButton(onClick = { character?.id?.let(onEdit) }) {
                        Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.common_edit), tint = MaterialTheme.colorScheme.primary)
                    }
                    IconButton(onClick = { showDeleteDialog = true }) {
                        Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.common_delete), tint = MaterialTheme.colorScheme.error)
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val c = character
                if (c != null) {
                    // 顶部：头像/立绘 + 名称 + 标签
                    HeaderCard(c, companionSessionId != null)
                    if (appMode == AppMode.LOCAL) {
                        OutlinedButton(onClick = { modelQueueOpen = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(textResources.getString(R.string.single_role_chat_models))
                        }
                    }
                    // 用此角色新建会话
                    Button(
                        onClick = {
                            selectedGreetingPos = 0
                            if (companionSessionId != null) createCharacterSession(RELATIONSHIP_STATE_SOURCE_INHERIT)
                            else if (appMode == AppMode.LOCAL) showRelationshipSourceDialog = true
                            else createCharacterSession(RELATIONSHIP_STATE_SOURCE_INHERIT)
                        },
                        enabled = !creatingSession && modeResolved && !loading,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (creatingSession) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else if (companionSessionId == null) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(if (companionSessionId != null) textResources.getString(R.string.single_role_continue_chatting) else stringResource(R.string.character_new_session_button))
                    }
                    if (companionSessionId != null) Surface(onClick = { relationshipOpen = true }, modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
                        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(textResources.getString(R.string.portability_detail_local_relationship_states), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(textResources.getString(R.string.single_role_view_this_conversation_s_relationship_and_last_recorded_feelings), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                        }
                    }
                    // 各字段分区
                    FieldSection(stringResource(R.string.character_field_basic_info), c.basicInfo)
                    FieldSection(stringResource(R.string.character_personality), c.personality)
                    FieldSection(stringResource(R.string.character_scenario), c.scenario)
                    FieldSection(stringResource(R.string.character_field_first_message), c.firstMessage)
                    FieldSection(stringResource(R.string.character_field_dialog_examples), c.exampleDialogues)
                    FieldSection(stringResource(R.string.character_field_response_format), c.responseFormat)
                    if (!c.rules.isNullOrEmpty()) {
                        FieldSection(stringResource(R.string.character_field_rules), c.rules.joinToString("\n") { "• $it" })
                    }
                    if (!c.systemPrompt.isNullOrBlank()) {
                        FieldSection(stringResource(R.string.character_field_system_prompt), c.systemPrompt)
                    }
                    // 六维关系状态
                    val st = c.state
                    if (modeResolved && companionSessionId == null && st != null && st.isJsonObject) {
                        val obj = st.asJsonObject
                        StateCard(obj)
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
            LoadingOverlay(visible = loading)
        }
    }

    if (showRelationshipSourceDialog && modeResolved && companionSessionId == null) {
        NekoDialog(
            onDismiss = { showRelationshipSourceDialog = false },
            title = stringResource(R.string.sessions_relationship_state_source),
            confirmText = stringResource(R.string.common_create),
            onConfirm = {
                showRelationshipSourceDialog = false
                createCharacterSession(relationshipStateSource)
            },
            onCancel = { showRelationshipSourceDialog = false },
            content = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (greetingChoices.size > 1) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { selectGreetingAt(greetingPos - 1) }) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.chat_variant_prev))
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                selectedGreetingOption?.profile?.title?.takeIf { it.isNotBlank() }?.let { optionTitle ->
                                    Text(
                                        optionTitle,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    "${greetingPos + 1}/${greetingChoices.size}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { selectGreetingAt(greetingPos + 1) }) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.chat_variant_next))
                            }
                            TextButton(onClick = { selectRandomGreeting() }) {
                                Text(stringResource(R.string.greeting_random))
                            }
                        }
                    }
                    RelationshipStateSourceSelector(
                        selectedSource = relationshipStateSource,
                        onSourceSelected = { relationshipStateSource = it },
                        initialState = character?.state
                    )
                }
            }
        )
    }

    if (showDeleteDialog) {
        CharacterDeletion(characterId,onCancel={ showDeleteDialog=false }) { approval ->
            showDeleteDialog=false
            vm.delete(approval,onBack)
        }
    }

    if (showExportDialog) {
        CharacterExportDialog(
            exporting = exporting,
            onDismiss = { if (!exporting) showExportDialog = false },
            onConfirm = { format ->
                showExportDialog = false
                pendingExportFormat = format
                val fileName = format.suggestedFileName(character?.name)
                if (format.mimeType == "image/png") pngExportLauncher.launch(fileName)
                else jsonExportLauncher.launch(fileName)
            }
        )
    }
}

/** 顶部头像/立绘 + 名称 + 标签卡片 */
@Composable
private fun HeaderCard(c: CharacterPreset, companion: Boolean = false) {
    val textResources = LocalResources.current
    var fullscreenUrl by remember { mutableStateOf<String?>(null) }
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val avatarUrl = if (companion) com.nekobot.app.ui.components.resolveAvatarUrl(c.avatarUrl) else c.avatarUrl?.let { resolveImageUrl(it) }
            if (companion && avatarUrl.isNullOrBlank()) {
                Box(Modifier.size(72.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                    Text(c.displayName.take(1), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                }
            } else AsyncImage(
                model = avatarUrl,
                contentDescription = stringResource(R.string.character_avatar),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable {
                        if (!avatarUrl.isNullOrBlank()) fullscreenUrl = avatarUrl
                    }
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = c.displayName,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (companion) {
                    Spacer(Modifier.height(6.dp))
                    Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)) {
                        Text(textResources.getString(R.string.sessions_filter_agent_characters), Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(textResources.getString(R.string.single_role_one_chat_window_for_each_character), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!c.description.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = c.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        val tags = c.tags
        if (!tags.isNullOrEmpty()) {
            Spacer(Modifier.height(10.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                tags.forEach { tag ->
                    AssistChip(
                        onClick = {},
                        label = {
                            Text(
                                tag,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        shape = RoundedCornerShape(8.dp),
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                            labelColor = MaterialTheme.colorScheme.primary
                        )
                    )
                }
            }
        }
    }

    // 全屏立绘预览：支持双指缩放与拖动，单击或点击关闭按钮退出
    val url = fullscreenUrl
    if (url != null) {
        Dialog(onDismissRequest = { fullscreenUrl = null }) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.92f))
            ) {
                var scale by remember { mutableStateOf(1f) }
                var offsetX by remember { mutableStateOf(0f) }
                var offsetY by remember { mutableStateOf(0f) }
                AsyncImage(
                    model = url,
                    contentDescription = stringResource(R.string.character_portrait),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                scale = (scale * zoom).coerceIn(0.5f, 5f)
                                offsetX += pan.x
                                offsetY += pan.y
                            }
                        }
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offsetX,
                            translationY = offsetY
                        )
                        .clickable { fullscreenUrl = null }
                )
                // 顶部关闭按钮
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .clickable { fullscreenUrl = null }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.common_close),
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}

/** 单个字段分区：标题 + Markdown 渲染内容（为空则不展示） */
@Composable
private fun FieldSection(title: String, content: String?) {
    if (content.isNullOrBlank()) return
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(6.dp))
        MarkdownText(
            text = content,
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

/** 六维关系状态展示卡片 */
@Composable
private fun StateCard(state: com.google.gson.JsonObject) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.character_initial_state),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(10.dp))
        val rows = listOf(
            stringResource(R.string.character_dim_affection) to "affection",
            stringResource(R.string.character_dim_trust) to "trust",
            stringResource(R.string.character_dim_familiarity) to "familiarity",
            stringResource(R.string.character_dim_dependency) to "dependency",
            stringResource(R.string.character_dim_security) to "security"
        )
        rows.forEach { (label, key) ->
            val v = state.get(key)?.takeIf { !it.isJsonNull }?.asInt ?: 0
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(60.dp)
                )
                LinearProgressIndicator(
                    progress = { (v.coerceIn(0, 100) / 100f) },
                    modifier = Modifier
                        .weight(1f)
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = v.toString(),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.width(32.dp)
                )
            }
        }
        val mood = state.get("mood")?.takeIf { !it.isJsonNull }?.asString
        if (!mood.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.character_mood_label, mood),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

/** 把相对路径图片地址拼成完整 URL（兼容本地 file: 路径） */
private fun resolveImageUrl(path: String): String {
    if (path.startsWith("file:") || path.startsWith("content://")) return path
    if (path.startsWith("http://") || path.startsWith("https://")) return path
    val base = ServiceContainer.network.baseUrl().trimEnd('/')
    return base + "/" + path.trimStart('/')
}
