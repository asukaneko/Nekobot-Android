package app.lianxu.independent

import android.database.sqlite.SQLiteDatabase
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** 面板一次读到的真实开关值；写操作完成后都重新读一遍再显示。 */
internal data class ChatToolsState(
    val voice: Boolean = false,
    val voiceSetup: String = "",
    val contact: String = "disabled",
    val search: Boolean = false,
    val read: Boolean = false,
    val browser: Boolean = false,
    val keyed: Boolean = false,
    val recall: Boolean = true,
    val record: Boolean = false,
    val theater: Boolean = false,
    val vision: Boolean = false,
    val visionReady: Boolean = false,
    val delay: Int = ReplyDelay.DEFAULT,
    val layout: List<String> = ChatQuickSwitches.defaultLayout,
    val running: Map<String, Int> = emptyMap(),
) {
    fun value(id: String): Boolean = when (id) {
        ChatQuickSwitches.VOICE -> voice
        ChatQuickSwitches.CONTACT -> contact == "enabled"
        ChatQuickSwitches.SEARCH -> search
        ChatQuickSwitches.READ -> read
        ChatQuickSwitches.BROWSER -> browser
        ChatQuickSwitches.THEATER -> theater
        ChatQuickSwitches.VISION -> vision
        ChatQuickSwitches.RECALL -> recall
        ChatQuickSwitches.RECORD -> record
        else -> false
    }

    /** 缺什么就说缺什么，交给原来的设置页补。 */
    fun missing(id: String): String = when (id) {
        ChatQuickSwitches.SEARCH -> if (!keyed) "当前搜索服务还没填密钥" else ""
        ChatQuickSwitches.VOICE -> voiceSetup
        ChatQuickSwitches.VISION -> if (!visionReady) "还没选辅助看图模型或没填密钥" else ""
        else -> ""
    }
}

/**
 * 「工具」面板：当前角色两项、所有角色共用项、回复延迟、更多开关与加减编辑。
 * 每个开关都沿用原来的保存路径，成功即同步，失败回读。
 */
@Composable
internal fun ChatToolsPanelHost(
    vm: AppState,
    role: String,
    onClose: () -> Unit,
    visible: MutableTransitionState<Boolean>,
    modifier: Modifier = Modifier,
) {
    val store = vm.processing.store
    val account = rememberBreezeAccount()
    val scope = rememberCoroutineScope()
    var state by remember(role) { mutableStateOf<ChatToolsState?>(null) }
    var editing by remember(role) { mutableStateOf(false) }
    var more by remember(role) { mutableStateOf(false) }
    var error by remember(role) { mutableStateOf("") }
    var missingId by remember(role) { mutableStateOf<String?>(null) }
    var busy by remember(role) { mutableStateOf(false) }
    var confirm by remember(role) { mutableStateOf<ChatQuickImpact?>(null) }
    var delayOpen by remember(role) { mutableStateOf(false) }
    var savingDelay by remember(role) { mutableStateOf(false) }
    var generation by remember(role) { mutableIntStateOf(0) }
    val dark = Paper.luminance() < .5f
    val blur = ChatFrost.blurAvailable()

    LaunchedEffect(role, vm.processingRevision, generation) {
        try {
            state = loadChatTools(vm, role, account)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            error = "读不到本机设置，请重试。"
        }
    }

    suspend fun saveDelay(value: Int) {
        if (store.savePreference(ReplyDelay.KEY, value.toString()) == -1L) throw android.database.SQLException("保存失败")
        state = state?.copy(delay = value)
    }

    fun commitDelay(value: Int) {
        if (savingDelay || value == state?.delay) return
        val previous = state?.delay ?: return
        savingDelay = true
        error = ""
        state = state?.copy(delay = value)
        // 松手即提交。面板收起时，已经确认的写入仍由当前页面所属的 ViewModel 完成。
        vm.viewModelScope.launch {
            try {
                saveDelay(value)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state = state?.copy(delay = previous)
                error = "回复延迟保存失败，请重试。"
            } finally {
                savingDelay = false
            }
        }
    }

    fun apply(sw: ChatQuickSwitch, next: Boolean) {
        if (busy) return
        busy = true
        error = ""
        scope.launch {
            try {
                when (sw.id) {
                    ChatQuickSwitches.VOICE -> account.enable(role, next)
                    ChatQuickSwitches.CONTACT -> awaitPermission(vm, role, next)
                    ChatQuickSwitches.SEARCH, ChatQuickSwitches.READ, ChatQuickSwitches.BROWSER ->
                        withContext(Dispatchers.IO) { ToolRegistry(store).setSwitch(sw.id, next) }
                    ChatQuickSwitches.RECALL, ChatQuickSwitches.RECORD -> {
                        val rules = vm.processing.memoryRules().first
                        vm.processing.saveMemoryTools(
                            if (sw.id == ChatQuickSwitches.RECALL) next else rules.proactiveRecall,
                            if (sw.id == ChatQuickSwitches.RECORD) next else rules.immediateWrite,
                        )
                    }
                    ChatQuickSwitches.THEATER -> awaitTheater(vm, next)
                    ChatQuickSwitches.VISION -> {
                        val ok = withContext(Dispatchers.IO) {
                            AppMutationGate.read {
                                ChatImages.setEnabled(store.writableDatabase, next)
                                ChatImages.enabled(store.readableDatabase) == next
                            }
                        }
                        if (!ok) throw IllegalStateException("保存辅助看图开关失败，请重试。")
                        vm.refreshProcessing()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message?.takeIf { it.isNotBlank() } ?: "没能保存，请重试。"
            } finally {
                busy = false
                generation++
            }
        }
    }

    fun request(sw: ChatQuickSwitch, next: Boolean) {
        val snapshot = state ?: return
        missingId = sw.id.takeIf { next && snapshot.missing(it).isNotBlank() }
        if (missingId != null) return
        if (next || sw.id !in setOf(ChatQuickSwitches.SEARCH, ChatQuickSwitches.READ, ChatQuickSwitches.BROWSER)) {
            apply(sw, next)
            return
        }
        scope.launch {
            val backends = ChatQuickSwitches.revokedBackends(setOf(sw.id), snapshot.read, snapshot.search)
            val impact = withContext(Dispatchers.IO) { chatQuickImpact(store.readableDatabase, backends) }
            if (impact.first == 0) apply(sw, next)
            else confirm = ChatQuickImpact(sw.id, sw.title, impact.first, impact.second)
        }
    }

    fun applyConfirmed() {
        val pending = confirm ?: return
        val snapshot = state ?: return
        scope.launch {
            val backends = ChatQuickSwitches.revokedBackends(setOf(pending.switchId), snapshot.read, snapshot.search)
            // 执行前重验：数量和范围变了就带新数字再问一次。
            val impact = withContext(Dispatchers.IO) { chatQuickImpact(store.readableDatabase, backends) }
            if (impact.first > 0 && (impact.first != pending.tasks || impact.second != pending.roles)) {
                confirm = pending.copy(tasks = impact.first, roles = impact.second)
                return@launch
            }
            confirm = null
            ChatQuickSwitches.switch(pending.switchId)?.let { apply(it, false) }
        }
    }

    fun move(id: String, add: Boolean) {
        val snapshot = state ?: return
        val next = if (add) ChatQuickSwitches.add(snapshot.layout, id) else ChatQuickSwitches.remove(snapshot.layout, id)
        state = snapshot.copy(layout = next)
        error = ""
        vm.viewModelScope.launch {
            val saved = try {
                ChatQuickSwitches.save(store, next)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            if (!saved && state?.layout == next) {
                error = "快捷项没保存成功，请重试。"
                generation++
            }
        }
    }

    fun setup(route: String) {
        if (route.isBlank()) return
        onClose()
        vm.open(route, role)
    }

    val surface = state
    Box(modifier.fillMaxSize().testTag("chat-tools-layer")) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (dark) .18f else .105f))
                .pointerInput(onClose) { detectTapGestures(onTap = { onClose() }) }
                .testTag("chat-tools-outside"),
        )
        AnimatedVisibility(
            visibleState = visible,
            enter = fadeIn(tween(120)) + scaleIn(tween(160), initialScale = .94f, transformOrigin = TransformOrigin(1f, 0f)),
            exit = fadeOut(tween(90)) + scaleOut(tween(120), targetScale = .96f, transformOrigin = TransformOrigin(1f, 0f)),
        ) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopEnd) {
                ChatFrostSurface(
                    dark, blur, RoundedCornerShape(ChatFrostRadius),
                    Modifier.widthIn(max = 440.dp).fillMaxWidth().padding(horizontal = 12.dp).padding(top = 6.dp)
                        .testTag("chat-tools-panel"),
                ) {
                    Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp)) {
                        val first = surface?.layout?.firstOrNull()?.let(ChatQuickSwitches::switch)
                        val title = when (first?.scope) {
                            ChatQuickScope.ROLE -> "当前角色"
                            ChatQuickScope.SHARED -> "所有角色"
                            null -> "工具"
                        }
                        if (editing) EditHeader { editing = false } else PanelHeader(title, onClose) { editing = true }
                        when {
                            surface == null -> Text(
                                "正在读取本机设置…", Modifier.padding(vertical = 12.dp),
                                style = MaterialTheme.typography.bodySmall, color = Muted,
                            )
                            editing -> EditBody(
                                surface.layout,
                                onRemove = { move(it, false) },
                                onAdd = { move(it, true) },
                            )
                            else -> PanelBody(
                                state = surface,
                                missingId = missingId,
                                busy = busy,
                                more = more,
                                onMore = { more = !more },
                                onToggle = ::request,
                                onDelay = { delayOpen = true },
                                savingDelay = savingDelay,
                                onDelayChange = ::commitDelay,
                                onSetup = ::setup,
                            )
                        }
                        if (error.isNotBlank()) Text(
                            error, Modifier.padding(top = 10.dp).testTag("quick-status"),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }

    if (delayOpen && surface != null) ReplyDelaySheet(surface.delay, { delayOpen = false }) { value ->
        saveDelay(value)
        delayOpen = false
    }
    confirm?.let { impact ->
        ChatQuickConfirmDialog(impact, keep = { confirm = null }, apply = { applyConfirmed() })
    }
}

private suspend fun awaitPermission(vm: AppState, role: String, next: Boolean): String = suspendCancellableCoroutine { cont ->
    vm.updateCompanionPermission(role, next) { result ->
        result.onSuccess { cont.resume(it) }.onFailure { cont.resumeWithException(it) }
    }
}

private suspend fun awaitTheater(vm: AppState, next: Boolean) = suspendCancellableCoroutine { cont ->
    vm.saveTheaterEnabled(next) { saved ->
        if (saved) cont.resume(true)
        else cont.resumeWithException(IllegalStateException("小剧场开关没能保存，请重试。"))
    }
}

private fun chatQuickImpact(db: SQLiteDatabase, backends: Set<String>): Pair<Int, Int> =
    ChatQuickSwitches.impactRows(db, backends).sumOf { it.second } to ChatQuickSwitches.affectedRoles(db, backends)

private fun runningByBackend(db: SQLiteDatabase): Map<String, Int> =
    db.rawQuery(
        "SELECT backend,COUNT(*) FROM research_tasks WHERE state IN ('queued','working') AND message_id IS NULL GROUP BY backend",
        null,
    ).use { cursor -> buildMap { while (cursor.moveToNext()) put(cursor.getString(0), cursor.getInt(1)) } }

private suspend fun loadChatTools(vm: AppState, role: String, account: BreezeVoiceAccount): ChatToolsState {
    val store = vm.processing.store
    val policy = vm.companion.contactPolicies()[role] ?: "disabled"
    return withContext(Dispatchers.IO) {
        val tools = ToolRegistry(store).snapshot()
        val rules = vm.processing.memoryRules().first
        val visionReady = vm.modelAccess.credential(ModelPurpose.AUX_VISION) != null
        ChatToolsState(
            voice = account.enabled(role),
            voiceSetup = when(account.manualSpeechStatus(role)) {
                ManualSpeechStatus.NeedVoiceService -> "请先连接语音服务并准备音色"
                ManualSpeechStatus.NeedRoleVoice -> "请先为这个角色选择音色"
                is ManualSpeechStatus.Ready -> ""
            },
            contact = policy,
            search = tools.search,
            read = tools.read,
            browser = tools.browser,
            keyed = tools.provider in tools.keyed,
            recall = rules.proactiveRecall,
            record = rules.immediateWrite,
            theater = ToolboxPreferences.theaterEnabled(store),
            vision = ChatImages.enabled(store.readableDatabase),
            visionReady = visionReady,
            delay = ReplyDelay.seconds(store),
            layout = ChatQuickSwitches.load(store),
            running = runningByBackend(store.readableDatabase),
        )
    }
}

@Composable
private fun PanelHeader(title: String, onClose: () -> Unit, onEdit: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = Muted)
        SoftTextButton(onClick = onEdit, modifier = Modifier.testTag("quick-edit")) {
            ControlIcon("edit", MaterialTheme.colorScheme.primary, 15.dp)
            Spacer(Modifier.width(5.dp))
            Text("编辑", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Box(
            Modifier.size(48.dp).clip(CircleShape)
                .clickable(role = Role.Button, onClick = onClose)
                .testTag("quick-panel-close").semantics { contentDescription = "收起工具" },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(34.dp).clip(CircleShape).background(fogTile()),
                contentAlignment = Alignment.Center,
            ) { Box(Modifier.rotate(45f)) { ControlIcon("plus", Ink, 20.dp) } }
        }
    }
}

@Composable
private fun EditHeader(done: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("编辑快捷开关", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = Ink)
        Box(
            Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable(role = Role.Button, onClick = done).testTag("quick-edit-done")
                .semantics { contentDescription = "完成编辑" }.padding(horizontal = 14.dp, vertical = 8.dp),
        ) { Text("完成", style = MaterialTheme.typography.labelLarge, color = Ink) }
    }
}

@Composable
private fun PanelBody(
    missingId: String?,
    state: ChatToolsState,
    busy: Boolean,
    more: Boolean,
    onMore: () -> Unit,
    onToggle: (ChatQuickSwitch, Boolean) -> Unit,
    onDelay: () -> Unit,
    savingDelay: Boolean,
    onDelayChange: (Int) -> Unit,
    onSetup: (String) -> Unit,
) {
    val sections = ChatQuickSwitches.sections(state.layout)
    if (sections.isEmpty()) {
        Text(
            "快捷项都移出了。可以直接用下面的「更多开关」，或点「编辑」加回来。",
            Modifier.padding(top = 12.dp).testTag("quick-empty"),
            style = MaterialTheme.typography.bodySmall, color = Muted,
        )
    }
    sections.forEach { (scope, items) ->
        if (scope != sections.first().first) Text(
            if (scope == ChatQuickScope.ROLE) "当前角色" else "所有角色",
            Modifier.padding(top = 14.dp, bottom = 8.dp),
            style = MaterialTheme.typography.labelLarge, color = Muted,
        )
        if (scope == ChatQuickScope.ROLE) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items.forEach { item ->
                    RoleQuickButton(item, state.value(item.id), busy) { next -> onToggle(item, next) }
                }
            }
        } else {
            QuickGrid(items) { item ->
                SwitchTile(item, state.value(item.id), state.running[item.id] ?: 0, busy) { next -> onToggle(item, next) }
            }
        }
        items.forEach { item ->
            val missing = state.missing(item.id)
            if (missing.isNotBlank() && (state.value(item.id) || missingId == item.id))
                MissingConfigRow(item, missing) { onSetup(item.setup) }
        }
    }
    QuickReplyDelay(state.delay, enabled = !savingDelay, onDelay, onDelayChange)
    val available = ChatQuickSwitches.available(state.layout)
    if (available.isNotEmpty()) {
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp).heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button, onClick = onMore).testTag("quick-more")
                .semantics { contentDescription = if (more) "收起更多开关" else "展开更多开关" },
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("更多开关", style = MaterialTheme.typography.labelLarge, color = Muted)
            Spacer(Modifier.width(4.dp))
            Box(Modifier.size(14.dp).rotate(if (more) -90f else 90f)) { ControlIcon("chevron", Muted, 14.dp) }
        }
        AnimatedVisibility(more) {
            Column(Modifier.fillMaxWidth().testTag("quick-more-list")) {
                available.forEach { item ->
                    MoreRow(item, state.value(item.id), busy) { next -> onToggle(item, next) }
                    if ((state.value(item.id) || missingId == item.id) && state.missing(item.id).isNotBlank())
                        MissingConfigRow(item, state.missing(item.id)) { onSetup(item.setup) }
                }
            }
        }
    }
}

@Composable internal fun fogTile() =
    if (ChatFrostDark) Color(0xFFA0ADC5).copy(alpha=.22f) else Color(0xFF8D9BB1).copy(alpha=.19f)


@Composable
private fun RowScope.RoleQuickButton(item: ChatQuickSwitch, on: Boolean, busy: Boolean, onToggle: (Boolean) -> Unit) {
    val source = remember { MutableInteractionSource() }
    val fog = fogTile()
    val start by animateColorAsState(if (on) Color(0xFF2786F2) else fog, tween(180), label = "快捷底色")
    val end by animateColorAsState(if (on) Color(0xFF145ED1) else fog.copy(alpha = .26f), tween(180), label = "快捷渐变")
    val fill = Brush.linearGradient(listOf(start, end))
    val ink by animateColorAsState(if (on) Color.White else Ink, tween(150), label = "快捷文字")
    Row(
        Modifier.weight(1f).heightIn(min = 78.dp)
            .clickable(source, indication = null, enabled = !busy, role = Role.Switch) { onToggle(!on) }
            .pressedFace(source, .04f).clip(RoundedCornerShape(22.dp)).background(fill)
            .border(.5.dp, Color.White.copy(alpha=.27f), RoundedCornerShape(22.dp))
            .testTag("quick-role-${item.id}")
            .semantics {
                contentDescription = item.title
                stateDescription = if (on) "已开启" else "已关闭"
            }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(
                Color.White.copy(alpha = if (on || ChatFrostDark) .16f else .45f),
            ),
            contentAlignment = Alignment.Center,
        ) { ControlIcon(item.icon, ink, 22.dp) }
        Column(Modifier.padding(start = 7.dp)) {
            Text(item.title, style = MaterialTheme.typography.titleSmall, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(if (on) "已开启" else "已关闭", style = MaterialTheme.typography.labelSmall, color = if (on) ink.copy(alpha = .78f) else Muted)
        }
    }
}

@Composable
private fun QuickGrid(items: List<ChatQuickSwitch>, tile: @Composable RowScope.(ChatQuickSwitch) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { tile(it) }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun RowScope.SwitchTile(item: ChatQuickSwitch, on: Boolean, running: Int, busy: Boolean, onToggle: (Boolean) -> Unit) {
    val source = remember { MutableInteractionSource() }
    val fill by animateColorAsState(if (on) Color(0xFF2478E6) else fogTile(), tween(180), label = "开关底色")
    val ink by animateColorAsState(if (on) Color.White else Ink, tween(160), label = "开关图标")
    Column(
        Modifier.weight(1f).clip(RoundedCornerShape(16.dp))
            .clickable(source, indication = null, enabled = !busy, role = Role.Switch) { onToggle(!on) }
            .testTag("quick-switch-${item.id}")
            .semantics {
                contentDescription = item.title
                stateDescription = if (on) "已开启" else "已关闭"
            }
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(58.dp).pressedFace(source, .095f).background(fill, CircleShape)
                .border(.7.dp, Color.White.copy(alpha=.38f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            ControlIcon(item.icon, ink, 27.dp)
            if (running > 0) Box(
                Modifier.align(Alignment.TopEnd).offset((-1).dp, 1.dp).size(11.dp).background(Color(0xFF26C68B), CircleShape).border(1.dp, Paper, CircleShape)
                    .testTag("quick-running-${item.id}"),
            )
        }
        Text(
            item.title, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelSmall,
            color = Ink, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MoreRow(item: ChatQuickSwitch, on: Boolean, busy: Boolean, onToggle: (Boolean) -> Unit) {
    val ink = remember { InkAction() }
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(30.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) { ControlIcon(item.icon, Muted, 17.dp) }
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(item.title, style = MaterialTheme.typography.titleSmall, color = Ink)
            Text(item.hint, style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        LianxuInkSwitch(on, { next -> onToggle(next) }, Modifier.testTag("quick-more-${item.id}"), enabled = !busy, action = ink)
    }
}

@Composable
private fun MissingConfigRow(item: ChatQuickSwitch, text: String, onSetup: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp).testTag("quick-missing-${item.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text + "。", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = Muted)
        SoftTextButton(onClick = onSetup, modifier = Modifier.testTag("quick-setup-${item.id}")) {
            Text("去设置", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun EditBody(layout: List<String>, onRemove: (String) -> Unit, onAdd: (String) -> Unit) {
    val added = ChatQuickSwitches.normalize(layout).mapNotNull { ChatQuickSwitches.switch(it) }
    val available = ChatQuickSwitches.available(layout)
    @Composable fun Section(title:String, items:List<ChatQuickSwitch>, pinned:Boolean, change:(String)->Unit) {
        Text(title, Modifier.padding(top = 8.dp, bottom = 8.dp), style = MaterialTheme.typography.labelLarge, color = Muted)
        if (items.isEmpty()) {
            Text(if (pinned) "从下方添加常用开关" else "已全部添加",
                Modifier.testTag(if(pinned) "quick-none-added" else "quick-all-added"),
                style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        val roles = items.filter { it.scope == ChatQuickScope.ROLE }
        val shared = items - roles.toSet()
        if (roles.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                roles.forEach { item -> EditTile(item,pinned,true) { change(item.id) } }
            }
            Spacer(Modifier.height(12.dp))
        }
        QuickGrid(shared) { item -> EditTile(item,pinned,false) { change(item.id) } }
    }
    Section("已添加", added, true, onRemove)
    HorizontalDivider(Modifier.padding(top=12.dp,bottom=6.dp),color=Ink.copy(alpha=.12f),thickness=.5.dp)
    Section("可添加", available, false, onAdd)
}

@Composable
private fun RowScope.EditTile(item: ChatQuickSwitch, added: Boolean, wide:Boolean, onClick: () -> Unit) {
    val tag = if (added) "quick-remove-" else "quick-add-"
    Column(Modifier.weight(1f).clickable(role=Role.Button, onClick=onClick)
        .testTag(tag+item.id)
        .semantics { contentDescription=(if(added) "移出" else "加入")+item.title }
        .padding(top=6.dp,bottom=4.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        // 角标与磁贴为同级节点，圆形底纹的裁切范围只包含图标。
        Box(if(wide) Modifier.fillMaxWidth().heightIn(min=64.dp) else Modifier.size(56.dp)) {
            val shape=if(wide) RoundedCornerShape(20.dp) else CircleShape
            Row(Modifier.matchParentSize().background(fogTile(), shape)
                .border(.5.dp, Color.White.copy(alpha=.28f), shape),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center) {
                ControlIcon(item.icon, Ink, 24.dp)
                if(wide) Text(item.title, Modifier.padding(start=6.dp),style=MaterialTheme.typography.labelLarge,color=Ink,maxLines=2)
            }
            androidx.compose.foundation.Canvas(Modifier.align(Alignment.TopStart).offset(0.dp,(-5).dp)
                .size(21.dp).background(if(added) Color(0xFFED5156) else Color(0xFF0EB780),CircleShape)
                .border(1.dp,Color.White.copy(alpha=.9f),CircleShape)) {
                val d=4.3.dp.toPx()
                val dx=androidx.compose.ui.geometry.Offset(d,0f)
                val dy=androidx.compose.ui.geometry.Offset(0f,d)
                drawLine(Color.White,center-dx,center+dx,2.dp.toPx(),androidx.compose.ui.graphics.StrokeCap.Round)
                if(!added) drawLine(Color.White,center-dy,center+dy,2.dp.toPx(),androidx.compose.ui.graphics.StrokeCap.Round)
            }
        }
        if(!wide) Text(item.title,Modifier.padding(top=6.dp),style=MaterialTheme.typography.labelSmall,color=Ink,maxLines=2)
    }
}

/** 关闭会取消在途查询时才出现；「继续查询」保持原值。 */
@Composable
private fun ChatQuickConfirmDialog(impact: ChatQuickImpact, keep: () -> Unit, apply: () -> Unit) {
    Dialog(onDismissRequest = keep) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Paper).padding(20.dp)
                .testTag("quick-confirm"),
        ) {
            Text("关闭${impact.title}？", style = MaterialTheme.typography.titleMedium, color = Ink)
            Text(impact.body(), Modifier.padding(top = 8.dp).testTag("quick-confirm-body"), style = MaterialTheme.typography.bodyMedium, color = Muted)
            Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .clickable(role = Role.Button, onClick = keep).testTag("quick-confirm-keep"),
                    contentAlignment = Alignment.Center,
                ) { Text("继续查询", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSecondaryContainer) }
                Box(
                    Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(50))
                        .background(Color(0xFFF1D6D2))
                        .clickable(role = Role.Button, onClick = apply).testTag("quick-confirm-apply"),
                    contentAlignment = Alignment.Center,
                ) { Text("仍要关闭", style = MaterialTheme.typography.labelLarge, color = Color(0xFF8E4F4B)) }
            }
        }
    }
}
