package app.lianxu.independent

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect

/** 松烟青：正在查和已经查好。 */
internal val ResearchPine: Color @Composable get() = if (Paper.luminance() < .5f) Color(0xFF9DC5A7) else Color(0xFF4E7058)

/** 暖赭红：这次没查成。 */
internal val ResearchOchre: Color @Composable get() = if (Paper.luminance() < .5f) Color(0xFFE9B6B1) else Color(0xFF915753)

private val ResearchSteps = listOf("查找资料", "核对来源", "整理回复")

@Composable
internal fun visibleResearch(rows: List<ResearchTask>, role: String): ResearchTask? {
    val latest = rows.lastOrNull { it.role == role && it.running } ?: rows.lastOrNull { it.role == role }
    val duration = when (latest?.state) { "done" -> 1500L; "failed", "tool_offline", "offline" -> 4000L; "cancelled" -> 1000L; else -> 0L }
    val end = (latest?.updated ?: 0L) + duration
    var visible by remember(latest?.id, latest?.state, end) { mutableStateOf(latest?.running == true || end > System.currentTimeMillis()) }
    LaunchedEffect(latest?.id, end, latest?.state) {
        if (latest?.running != true) {
            delay((end - System.currentTimeMillis()).coerceAtLeast(0))
            visible = false
        }
    }
    return latest?.takeIf { visible }
}

private fun researchLabel(t: ResearchTask, progress: ResearchProgress?): String {
    val live = progress?.takeIf { it.actions.isNotEmpty() || it.running != null }
    return when (t.state) {
        "done" -> runCatching { ResearchEvidence.decode(t.evidence) }.getOrDefault(emptyList()).let {
            when {
                it.isEmpty() -> "查好了"
                live != null && live.pages > 0 -> "查好了 · ${it.size} 条来源"
                else -> "查好了 · ${it.size} 条来源"
            }
        }
        "failed", "tool_offline", "offline" -> "查询未完成"
        "cancelled" -> "已取消"
        "ready" -> "查好了 · 正在整理"
        else -> live?.headline()?.takeIf { it.isNotBlank() } ?: "正在查资料…"
    }
}

/** 失败时停在真正卡住的那一步；没走过一步就停在第一步。 */
internal fun researchFailedStep(t: ResearchTask) = (t.steps - 1).coerceIn(0, 2)

internal fun researchFailureReason(t: ResearchTask): String = when (t.state) {
    "offline" -> ResearchRetry.OFFLINE
    "tool_offline" -> "工具暂时连不上"
    else -> t.answer.ifBlank { "查询未完成" }
}

internal fun researchRetryable(t: ResearchTask, newerAttempt: Boolean) =
    t.failed && t.steps < ResearchTasks.budgetOf(t) && !newerAttempt

@Composable
internal fun rememberReducedMotion(): Boolean {
    val scope = rememberCoroutineScope()
    return remember(scope) { scope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f }
}

@Composable
internal fun ResearchOverlayHost(
    task: ResearchTask?, role: String, rows: List<ResearchTask>, vm: AppState, modifier: Modifier,
    toolActivities: List<ChatToolActivity> = emptyList(), toolKey: String? = null, toolTurnId: String? = null,
    onClearance: (Dp) -> Unit = {},
) {
    // 卡片开着的时候即使自动隐藏的时间过了也留在原地，等对方自己关掉。
    var kept by remember { mutableStateOf<ResearchTask?>(null) }
    var openTurns by remember { mutableStateOf(setOf<String>()) }
    var closedTurns by remember { mutableStateOf(setOf<String>()) }
    LaunchedEffect(task?.id, task?.state, task?.steps, task?.answer) { if (task != null) kept = task }
    // 消息被删掉或换了角色，旧失败卡立刻退场，不滞留也不串卡。
    val keptNow = kept?.takeIf { k -> k.role == role && rows.any { it.turn == k.turn } }
    LaunchedEffect(keptNow) {
        if (kept != null && keptNow == null) {
            kept = null
            openTurns = emptySet()
        }
    }
    val current = task?.takeIf { it.role == role }
    val running = current?.running == true
    val live = current != null && (running || current.turn !in closedTurns)
    val sticky = keptNow != null && !live && keptNow.failed &&
        keptNow.turn in openTurns && keptNow.turn !in closedTurns
    val shown = if (live) current else keptNow.takeIf { sticky }
    val activeTools = if (toolKey != null) topSlotToolActivities(toolActivities) else emptyList()
    var keptTools by remember(role) { mutableStateOf(emptyList<ChatToolActivity>()) }
    LaunchedEffect(activeTools) { if (activeTools.isNotEmpty()) keptTools = activeTools }
    var toolOpenKey by remember(role) { mutableStateOf<String?>(null) }
    val researchShown = shown != null || (activeTools.isEmpty() && keptNow != null)
    val visible = shown != null || activeTools.isNotEmpty()
    val expanded = if (shown != null) shown.turn in openTurns else toolOpenKey == toolKey
    val reduced = rememberReducedMotion()
    val density = LocalDensity.current
    var collapsedPx by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) { onDispose { onClearance(0.dp) } }
    LaunchedEffect(collapsedPx, density) {
        if (collapsedPx > 0) onClearance(with(density) { collapsedPx.toDp() }) else onClearance(0.dp)
    }
    // 对齐放在 AnimatedVisibility 这一层：它才是 Box 的直接子节点，交给内部 Column 会被丢掉对齐数据。
    AnimatedVisibility(
        visible = visible, enter = fadeIn(tween(160)), exit = fadeOut(tween(240)), modifier = modifier,
    ) {
        Box(Modifier.onSizeChanged { if (!expanded) collapsedPx = it.height }) {
            // AnimatedVisibility removes this content after the exit fade; only then release the slot clearance.
            DisposableEffect(Unit) { onDispose { collapsedPx = 0 } }
            if (researchShown) {
                val t = shown ?: keptNow ?: return@Box
                val open = t.turn in openTurns
                val newer = rows.any { it.turn == t.turn && it.attempt > t.attempt }
                val companion = if (t.inline && t.turn == toolTurnId) topSlotToolActivities(toolActivities) else emptyList()
                ResearchOverlay(
                    t, open,
                    onToggle = { openTurns = if (open) openTurns - t.turn else openTurns + t.turn },
                    onCancel = { vm.cancelResearch(t.id) },
                    onClose = {
                        closedTurns = closedTurns + t.turn
                        openTurns = openTurns - t.turn
                    },
                    collapsible = live,
                    retry = if (researchRetryable(t, newer)) ({
                        openTurns = openTurns + t.turn
                        closedTurns = closedTurns - t.turn
                        vm.retryResearch(t.id)
                    }) else null,
                    modifier = Modifier,
                    companionTools = companion,
                )
            } else {
                val list = activeTools.ifEmpty { keptTools }
                if (list.isNotEmpty()) {
                    val open = toolOpenKey == toolKey
                    ToolProgressOverlay(
                        list, open,
                        onToggle = { toolOpenKey = if (open) null else toolKey },
                        reduced = reduced,
                    )
                }
            }
        }
    }
}

/**
 * 截图用：把真实的胶囊和卡片按指定展开状态摆出来，渲染的就是聊天里那一套组件。
 * 只在测试里调用，不参与线上界面。
 */
@Composable
internal fun ResearchProgressPreview(task: ResearchTask, expanded: Boolean, dark: Boolean = false, records: Boolean = false) {
    LianxuTheme(dark) {
        Box(Modifier.background(Paper).padding(10.dp)) {
            ResearchOverlay(
                task, expanded, {}, {}, {}, collapsible = task.running, retry = null, modifier = Modifier,
                initialRecords = records,
            )
        }
    }
}

/**
 * 完整流程用：聊天里那一枚胶囊和同一张卡片，展开、记录、收起都由真实点击驱动。
 * 只在测试里调用，事件与运行时写下的进度记录是同一份。
 */
@Composable
internal fun ResearchFlowPreview(task: ResearchTask, dark: Boolean = false, startOpen: Boolean = false) {
    LianxuTheme(dark) {
        var open by remember { mutableStateOf(startOpen) }
        Box(Modifier.fillMaxWidth().background(Paper).padding(8.dp)) {
            ResearchOverlay(
                task, open,
                onToggle = { open = !open }, onCancel = {}, onClose = {},
                collapsible = true, retry = null, modifier = Modifier,
            )
        }
    }
}

@Composable
private fun ResearchOverlay(
    t: ResearchTask, open: Boolean, onToggle: () -> Unit, onCancel: () -> Unit,
    onClose: () -> Unit, collapsible: Boolean, retry: (() -> Unit)?, modifier: Modifier,
    initialRecords: Boolean = false, companionTools: List<ChatToolActivity> = emptyList(),
) {
    val reduced = rememberReducedMotion()
    // 进度按任务各记一份：跟着任务的更新时间走，重进界面或重启后仍按已验证的进度显示。
    val progress = remember(t.id, t.updated, t.steps) {
        t.progress.takeIf { it.isNotBlank() }?.let(ResearchProgress::decode)
    }
    val shape = if (open) RoundedCornerShape(16.dp) else RoundedCornerShape(50)
    Column(modifier.padding(horizontal = 12.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        // 一枚胶囊原地换成同一张卡片：同一层阴影，不叠第二条浮层。
        Surface(
            shape = shape, color = Paper, shadowElevation = if (open) 2.dp else 1.dp,
            modifier = Modifier.widthIn(max = if (open) 268.dp else 320.dp)
                .then(if (open) Modifier.fillMaxWidth() else Modifier)
                .then(Modifier.border(.5.dp, Line, shape))
                .animateContentSize(),
        ) {
            Crossfade(open, label = "查资料浮层") { expanded ->
                if (expanded) key(t.id) { ResearchCard(t, progress, onCancel, onClose, retry, reduced, onCollapse = onToggle.takeIf { collapsible }, initialRecords = initialRecords, companionTools = companionTools) }
                else ResearchCapsuleRow(t, progress, onToggle, onCancel, retry, reduced)
            }
        }
    }
}

@Composable
private fun ResearchCapsuleRow(
    t: ResearchTask, progress: ResearchProgress?, onToggle: () -> Unit, onCancel: () -> Unit, retry: (() -> Unit)?, reduced: Boolean,
) {
    val failed = t.failed
    Row(Modifier.heightIn(min = 28.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.testTag("research-capsule").clickable(role = Role.Button, onClick = onToggle)
                .semantics { contentDescription = if (failed) "查询未完成，点开看看" else "查资料进度，点开看看" }
                .padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            when {
                t.running -> ResearchBusyLabel(researchLabel(t, progress))
                failed -> {
                    BeadMark(ResearchOchre, Mark.Cross, 1f, 15.dp)
                    Text("查询未完成", color = Ink, style = MaterialTheme.typography.labelMedium)
                }
                else -> {
                    BeadMark(ResearchPine, Mark.Check, 1f, 15.dp)
                    Text(researchLabel(t, progress), color = Ink, style = MaterialTheme.typography.labelMedium)
                }
            }
            Chevron(up = false, color = Muted, size = 10.dp)
        }
        when {
            t.running -> Text(
                "取消",
                Modifier.testTag("research-cancel").clickable(role = Role.Button, onClick = onCancel)
                    .minimumInteractiveComponentSize().padding(horizontal = 6.dp),
                color = Muted, style = MaterialTheme.typography.labelMedium,
            )
            failed && retry != null -> Text(
                "重试",
                Modifier.testTag("research-retry-capsule").clickable(role = Role.Button, onClick = retry)
                    .minimumInteractiveComponentSize().padding(horizontal = 6.dp),
                color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
private fun ResearchCard(
    t: ResearchTask, progress: ResearchProgress?, onCancel: () -> Unit, onClose: () -> Unit, retry: (() -> Unit)?,
    reduced: Boolean, onCollapse: (() -> Unit)?, initialRecords: Boolean = false, companionTools: List<ChatToolActivity> = emptyList(),
) {
    val live = progress?.takeIf { it.actions.isNotEmpty() || it.running != null }
    // 正常进行中的查资料按已批准稿显示动态进度；失败态和其他工具保持原来的界面与交互。
    if (live != null && !t.failed) {
        LiveResearchCard(t, live, onCancel, onCollapse, reduced, initialRecords, companionTools)
        return
    }
    LegacyResearchCard(t, progress, onCancel, onClose, retry, reduced, onCollapse, initialRecords, companionTools)
}

@Composable
private fun LegacyResearchCard(
    t: ResearchTask, progress: ResearchProgress?, onCancel: () -> Unit, onClose: () -> Unit, retry: (() -> Unit)?,
    reduced: Boolean, onCollapse: (() -> Unit)?, initialRecords: Boolean = false, companionTools: List<ChatToolActivity> = emptyList(),
) {
    val doneAll = t.state == "done" || t.state == "ready"
    val current = (t.steps - 1).coerceIn(0, 2)
    val failedAt = if (t.failed) researchFailedStep(t) else -1
    val tone = if (t.failed) ResearchOchre else ResearchPine
    val hint = Muted
    // 有真实进度就按真实进度显示动作记录；别的工具仍用原来的三步样式。
    val live = progress?.takeIf { it.actions.isNotEmpty() || it.running != null }
    var records by remember(t.id) { mutableStateOf(t.failed || initialRecords) }
    Column(Modifier.testTag("research-process").padding(horizontal = 16.dp, vertical = 14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(8.dp)) { drawCircle(tone) }
            Spacer(Modifier.width(7.dp))
            Text(
                researchLabel(t, progress),
                Modifier.weight(1f, fill = false).testTag("research-headline"),
                color = if (t.failed) tone else Ink,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (onCollapse != null) {
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier.testTag("research-collapse")
                        .clickable(role = Role.Button, onClick = onCollapse)
                        .minimumInteractiveComponentSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.size(14.dp)) {
                        val stroke = 1.4.dp.toPx()
                        drawLine(hint, Offset(size.width * .24f, size.height * .6f), Offset(size.width * .5f, size.height * .34f), stroke, StrokeCap.Round)
                        drawLine(hint, Offset(size.width * .76f, size.height * .6f), Offset(size.width * .5f, size.height * .34f), stroke, StrokeCap.Round)
                    }
                }
            }
        }
        // 标题下面的小字：此刻的来源，以及已经读过几篇。
        val subtitle = live?.subtitle().orEmpty()
        if (t.running && subtitle.isNotBlank() && !records) {
            Spacer(Modifier.height(3.dp))
            Text(
                subtitle, Modifier.testTag("research-subtitle"), color = Muted,
                style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (t.question.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                    .background(Line.copy(alpha = .32f))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Canvas(Modifier.size(11.dp)) {
                    val stroke = 1.2.dp.toPx()
                    val radius = size.minDimension * .3f
                    val center = Offset(size.width * .42f, size.height * .42f)
                    drawCircle(hint, radius, center, style = Stroke(stroke))
                    drawLine(
                        hint, Offset(center.x + radius * .72f, center.y + radius * .72f),
                        Offset(size.width * .94f, size.height * .94f), stroke, StrokeCap.Round,
                    )
                }
                Spacer(Modifier.width(7.dp))
                Text(
                    t.question, Modifier.weight(1f), color = Muted,
                    style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        if (live != null) {
            if (records) {
                // 记录按实际发生的先后一行一行往下排，多了就在卡片里滚动。
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 132.dp).verticalScroll(rememberScrollState())
                        .testTag("research-records"),
                ) {
                    live.legacyRecords().forEachIndexed { index, line ->
                        RecordRow(index, line, done = true, reduced = reduced, last = index == live.legacyRecords().lastIndex && live.running == null)
                    }
                    live.running?.let { running ->
                        RecordRow(
                            live.legacyRecords().size,
                            when (running.stage) {
                                ResearchStage.SEARCH -> "检索「${running.detail}」"
                                ResearchStage.RESCUE -> "补搜「${running.detail}」"
                                ResearchStage.READ -> "读第 ${(live.pages + 1)} 篇原文"
                                ResearchStage.REUSE -> "翻看刚才查到的资料"
                                ResearchStage.REVIEW -> "整理回复"
                            },
                            done = false, reduced = reduced, last = true,
                        )
                    }
                }
            }
        } else {
            ResearchSteps.forEachIndexed { index, text ->
                val stage = when {
                    failedAt >= 0 && index == failedAt -> StepStage.FAILED
                    doneAll -> StepStage.DONE
                    index < current -> StepStage.DONE
                    index == current && t.running -> StepStage.RUNNING
                    else -> StepStage.PENDING
                }
                ResearchStepRow(index, text, stage, connector = index < ResearchSteps.lastIndex, reduced = reduced)
            }
        }
        if (companionTools.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            TopToolStepList(companionTools, reduced)
        }
        if (t.failed) {
            Spacer(Modifier.height(4.dp))
            Text(
                researchFailureReason(t), color = Muted,
                style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
        }
        if (t.running || t.failed) {
            Spacer(Modifier.height(2.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (live != null && !t.failed) {
                    // 底部一行：检索几次、已读几篇、记录入口。
                    Text(
                        live.tally(), Modifier.testTag("research-tally"), color = Muted,
                        style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.weight(1f))
                    CardAction(if (records) "收起记录" else "记录", "research-records-toggle", { records = !records }, Muted)
                } else {
                    Spacer(Modifier.weight(1f))
                }
                if (t.failed) {
                    CardAction("关闭", "research-close", onClose, Muted)
                    if (retry != null) CardAction("重试", "research-retry-card", retry, MaterialTheme.colorScheme.onPrimaryContainer, FontWeight.SemiBold)
                } else {
                    CardAction("取消", "research-cancel-card", onCancel, Muted)
                }
            }
        }
    }
}

/**
 * 正常进行中的那张卡（已批准稿）：唯一标题写出此刻在做什么，下面一行小字是来源与第几篇，
 * 底部一行是检索次数、已读篇数、记录箭头和取消；记录里只有真实发生过的检索与阅读。
 */
@Composable
private fun LiveResearchCard(
    t: ResearchTask, live: ResearchProgress, onCancel: () -> Unit, onCollapse: (() -> Unit)?,
    reduced: Boolean, initialRecords: Boolean, companionTools: List<ChatToolActivity> = emptyList(),
) {
    var records by remember(t.id) { mutableStateOf(initialRecords) }
    val headline = live.headline(prefix = false).ifBlank { researchLabel(t, live) }
    val subtitle = live.subtitle()
    Column(Modifier.testTag("research-process").padding(horizontal = 16.dp, vertical = 14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ResearchGlyph(Glyph.Book, ResearchPine, 16.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                headline,
                Modifier.weight(1f).testTag("research-headline"),
                color = Ink, style = MaterialTheme.typography.titleSmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (onCollapse != null) {
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier.testTag("research-collapse")
                        .clickable(role = Role.Button, onClick = onCollapse)
                        .minimumInteractiveComponentSize(),
                    contentAlignment = Alignment.Center,
                ) { Chevron(up = true, color = Muted, size = 14.dp) }
            }
        }
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(
                subtitle,
                Modifier.padding(start = 24.dp).testTag("research-subtitle"),
                color = Muted, style = MaterialTheme.typography.labelSmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (records) {
            Spacer(Modifier.height(8.dp))
            ResearchHistory(live, reduced)
        }
        if (companionTools.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            TopToolStepList(companionTools, reduced)
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // 底部统计本身就是记录的展开入口：数字和箭头在同一处，收起时也不多占一行字。
            Row(
                Modifier.testTag("research-records-toggle")
                    .clickable(role = Role.Button) { records = !records }
                    .minimumInteractiveComponentSize().padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    live.tally(), Modifier.testTag("research-tally"), color = Muted,
                    style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(3.dp))
                Chevron(up = records, color = Muted, size = 11.dp)
            }
            Spacer(Modifier.weight(1f))
            CardAction("取消", "research-cancel-card", onCancel, Muted)
        }
    }
}

/** 记录最多露四条：高度按真实行高算整行，滚到头也停在一行的边界上。 */
private const val HISTORY_ROWS = 4
private val HISTORY_ROW_MIN = 32.dp

@Composable
private fun ResearchHistory(live: ResearchProgress, reduced: Boolean) {
    val rows = live.history()
    val running = live.running
    val rowPx = remember { mutableStateOf(0) }
    val density = LocalDensity.current
    val scroll = rememberScrollState()
    val limit = if (rowPx.value > 0) with(density) { (rowPx.value * HISTORY_ROWS).toDp() } else HISTORY_ROW_MIN * HISTORY_ROWS
    Column(
        Modifier.fillMaxWidth().heightIn(max = limit).verticalScroll(scroll).testTag("research-records"),
    ) {
        rows.forEachIndexed { index, row ->
            HistoryRow(index, row, running = false, reduced = reduced, onMeasured = if (index == 0) { height -> rowPx.value = height } else null)
        }
        if (running != null) {
            HistoryRow(
                rows.size,
                live.runningRecord() ?: ResearchRecord(running.stage, "整理回复", ""),
                running = true, reduced = reduced,
                onMeasured = if (rows.isEmpty()) { height -> rowPx.value = height } else null,
            )
        }
    }
    // 滚动停下来时对齐到整行，底部露出的记录不会只露半条。
    LaunchedEffect(scroll, rowPx.value) {
        if (rowPx.value <= 0) return@LaunchedEffect
        snapshotFlow { scroll.isScrollInProgress }.collect { moving ->
            if (moving) return@collect
            val step = rowPx.value
            val target = ((scroll.value + step / 2) / step) * step
            if (target != scroll.value) scroll.animateScrollTo(target.coerceIn(0, scroll.maxValue))
        }
    }
}

/** 历史里的一行：左边是检索词或网页标题，右边是结果数或站点；只有一条细线图标，没有时间线。 */
@Composable
private fun HistoryRow(index: Int, row: ResearchRecord, running: Boolean, reduced: Boolean, onMeasured: ((Int) -> Unit)?) {
    val glyph = when (row.stage) {
        ResearchStage.SEARCH, ResearchStage.RESCUE -> Glyph.Search
        else -> Glyph.Book
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = HISTORY_ROW_MIN)
            .onGloballyPositioned { if (onMeasured != null) onMeasured(it.size.height) }
            .semantics(mergeDescendants = true) {}
            .testTag("research-history-$index"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ResearchGlyph(glyph, Muted.copy(alpha = .8f), 12.dp)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (running) StepText(row.text, StepStage.RUNNING, reduced)
            else Text(
                row.text, color = Ink, style = MaterialTheme.typography.labelMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (row.meta.isNotBlank()) {
            Spacer(Modifier.width(8.dp))
            Text(
                row.meta, color = Muted, style = MaterialTheme.typography.labelSmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private enum class Glyph { Book, Search }

/** 线稿小图标：读原文是打开的书，检索与补搜是放大镜。 */
@Composable
private fun ResearchGlyph(kind: Glyph, color: Color, size: Dp) {
    Canvas(Modifier.size(size)) {
        val stroke = (size.toPx() / 14f).coerceAtLeast(1f)
        if (kind == Glyph.Book) {
            val top = this.size.height * .18f
            val bottom = this.size.height * .82f
            val mid = this.size.width * .5f
            drawLine(color, Offset(mid, top + stroke), Offset(mid, bottom - stroke), stroke, StrokeCap.Round)
            for (left in listOf(true, false)) {
                val x0 = if (left) this.size.width * .12f else mid
                val x1 = if (left) mid - stroke * .4f else this.size.width * .88f
                val path = Path().apply {
                    moveTo(x0, top + stroke)
                    lineTo(x1, top)
                    lineTo(x1, bottom - stroke)
                    lineTo(x0, bottom)
                    close()
                }
                drawPath(path, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        } else {
            val radius = this.size.minDimension * .30f
            val center = Offset(this.size.width * .42f, this.size.height * .42f)
            drawCircle(color, radius, center, style = Stroke(stroke))
            drawLine(
                color, Offset(center.x + radius * .72f, center.y + radius * .72f),
                Offset(this.size.width * .94f, this.size.height * .94f), stroke, StrokeCap.Round,
            )
        }
    }
}

/** 展开箭头：朝上表示记录已展开，朝下表示收起。 */
@Composable
private fun Chevron(up: Boolean, color: Color, size: Dp) {
    Canvas(Modifier.size(size)) {
        val stroke = 1.3.dp.toPx()
        val y1 = if (up) this.size.height * .34f else this.size.height * .62f
        val y2 = if (up) this.size.height * .62f else this.size.height * .34f
        drawLine(color, Offset(this.size.width * .22f, y2), Offset(this.size.width * .5f, y1), stroke, StrokeCap.Round)
        drawLine(color, Offset(this.size.width * .78f, y2), Offset(this.size.width * .5f, y1), stroke, StrokeCap.Round)
    }
}

/** 记录里的一行：做完的打勾，正在做的走流光，先后顺序就是发生顺序。 */
@Composable
private fun RecordRow(index: Int, text: String, done: Boolean, reduced: Boolean, last: Boolean) {
    val pine = ResearchPine
    val paper = Paper.copy(alpha = .96f)
    Row(Modifier.fillMaxWidth()) {
        Column(Modifier.width(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.testTag("research-step-$index").size(18.dp)) {
                if (done) {
                    drawCircle(pine, 7.4.dp.toPx())
                    drawMark(Mark.Check, paper, 1f)
                } else {
                    drawRipple(pine, .35f)
                }
            }
            if (!last) {
                Box(Modifier.width(1.4.dp).height(18.dp).background(Line.copy(alpha = .55f), RoundedCornerShape(50)))
                Spacer(Modifier.height(4.dp))
            }
        }
        Spacer(Modifier.width(10.dp))
        Box(Modifier.height(18.dp), contentAlignment = Alignment.CenterStart) {
            StepText(text, if (done) StepStage.DONE else StepStage.RUNNING, reduced)
        }
    }
}

@Composable
private fun CardAction(label: String, tag: String, action: () -> Unit, color: Color, weight: FontWeight? = null) {
    Text(
        label,
        Modifier.testTag(tag).clickable(role = Role.Button, onClick = action)
            .minimumInteractiveComponentSize().padding(horizontal = 10.dp, vertical = 4.dp),
        color = color, style = MaterialTheme.typography.labelMedium,
        fontWeight = weight ?: FontWeight.Normal,
    )
}

private enum class StepStage { PENDING, RUNNING, DONE, FAILED }
private enum class Mark { Check, Cross }

@Composable
private fun ResearchStepRow(index: Int, text: String, stage: StepStage, connector: Boolean, reduced: Boolean) {
    val pine = ResearchPine
    val ochre = ResearchOchre
    val paper = Paper.copy(alpha = .96f)
    val pending = Muted.copy(alpha = .22f)
    val done = stage == StepStage.DONE
    val failed = stage == StepStage.FAILED
    var seenDone by remember { mutableStateOf(done) }
    var seenFailed by remember { mutableStateOf(failed) }
    val bloom = remember { Animatable(if (done) 1f else .55f) }
    val check = remember { Animatable(if (done) 1f else 0f) }
    val line = remember { Animatable(if (done) 1f else 0f) }
    val cross = remember { Animatable(if (failed) 1f else 0f) }
    val rippleState = if (stage == StepStage.RUNNING && !reduced)
        rememberInfiniteTransition(label = "水波").animateFloat(
            0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "涟漪",
        )
    else rememberUpdatedState(.35f)
    LaunchedEffect(stage, reduced) {
        if (done && !seenDone) {
            if (reduced) {
                bloom.snapTo(1f); check.snapTo(1f); line.snapTo(1f)
            } else {
                // 三拍：圆点绽开 → 勾一笔画出来 → 竖线自上而下染青。
                bloom.snapTo(.55f); check.snapTo(0f); line.snapTo(0f)
                bloom.animateTo(1f, tween(220, easing = FastOutSlowInEasing))
                check.animateTo(1f, tween(320, easing = FastOutSlowInEasing))
                line.animateTo(1f, tween(280, easing = LinearEasing))
            }
        } else if (done) {
            bloom.snapTo(1f); check.snapTo(1f); line.snapTo(1f)
        } else if (!seenDone) {
            check.snapTo(0f); line.snapTo(0f); bloom.snapTo(1f)
        }
        if (failed && !seenFailed) {
            if (reduced) cross.snapTo(1f)
            else { cross.snapTo(0f); cross.animateTo(1f, tween(260, easing = FastOutSlowInEasing)) }
        }
        seenDone = done
        seenFailed = failed
    }
    Row(Modifier.fillMaxWidth()) {
        Column(Modifier.width(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.testTag("research-step-$index").size(18.dp)) {
                when (stage) {
                    StepStage.PENDING -> drawCircle(pending, 5.2.dp.toPx(), style = Stroke(1.1.dp.toPx()))
                    StepStage.RUNNING -> drawRipple(pine, rippleState.value)
                    StepStage.DONE -> {
                        drawCircle(pine, 7.4.dp.toPx() * bloom.value)
                        drawMark(Mark.Check, paper, check.value)
                    }
                    StepStage.FAILED -> {
                        drawCircle(ochre, 7.4.dp.toPx())
                        drawMark(Mark.Cross, paper, cross.value)
                    }
                }
            }
            if (connector) {
                Box(Modifier.width(1.4.dp).height(18.dp)) {
                    Box(
                        Modifier.matchParentSize()
                            .background(Line.copy(alpha = .55f), RoundedCornerShape(50)),
                    )
                    Box(
                        Modifier.fillMaxWidth().fillMaxHeight(line.value.coerceIn(0f, 1f))
                            .background(pine, RoundedCornerShape(50)),
                    )
                }
                Spacer(Modifier.height(4.dp))
            }
        }
        Spacer(Modifier.width(10.dp))
        Box(Modifier.height(18.dp), contentAlignment = Alignment.CenterStart) {
            StepText(text, stage, reduced)
        }
    }
}

@Composable
private fun StepText(text: String, stage: StepStage, reduced: Boolean) {
    val running = stage == StepStage.RUNNING
    val base = MaterialTheme.typography.bodySmall
        .copy(fontWeight = if (stage == StepStage.PENDING) FontWeight.Normal else FontWeight.Medium)
    val color = when (stage) {
        StepStage.FAILED -> ResearchOchre
        StepStage.PENDING -> Muted
        else -> Ink
    }
    if (!running || reduced) {
        Text(text, style = base, color = color)
        return
    }
    val shift = rememberInfiniteTransition(label = "当前步骤流光").animateFloat(
        0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "流光",
    )
    val span = with(LocalDensity.current) { 220.dp.toPx() }
    val center = -span + 2 * span * shift.value
    Text(
        text,
        style = base.copy(
            brush = Brush.linearGradient(
                listOf(color.copy(alpha = .38f), color, color.copy(alpha = .38f)),
                start = Offset(center - span / 2, 0f), end = Offset(center + span / 2, 0f),
            ),
        ),
    )
}

/** 双层水波：两圈交错扩散又淡开，中间一颗实心松烟青。 */
private fun DrawScope.drawRipple(color: Color, phase: Float, center: Offset = this.center) {
    for (ring in 0..1) {
        val p = (phase + ring * .5f) % 1f
        drawCircle(color.copy(alpha = .32f * (1f - p)), radius = (3.6.dp.toPx() + 5.2.dp.toPx() * p), center = center, style = Stroke(1.dp.toPx()))
    }
    drawCircle(color, 3.2.dp.toPx(), center = center)
}

/** 画勾或画叉：按进度一笔一笔描出来，尺寸跟着画布走，任何直径的圆珠都居中对齐。 */
private fun DrawScope.drawMark(mark: Mark, color: Color, progress: Float) {
    val side = this.size.minDimension
    val stroke = side * (1.7f / 18f)
    if (mark == Mark.Check) {
        val path = Path().apply {
            moveTo(side * .30f, side * .52f)
            lineTo(side * .44f, side * .66f)
            lineTo(side * .70f, side * .35f)
        }
        val measure = PathMeasure().apply { setPath(path, false) }
        val drawn = Path()
        measure.getSegment(0f, measure.length * progress.coerceIn(0f, 1f), drawn, true)
        drawPath(drawn, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    } else {
        val first = (progress * 2f).coerceIn(0f, 1f)
        val second = (progress * 2f - 1f).coerceIn(0f, 1f)
        if (first > 0f) drawLine(
            color, Offset(side * .34f, side * .34f),
            Offset(side * .34f + side * .32f * first, side * .34f + side * .32f * first),
            stroke, StrokeCap.Round,
        )
        if (second > 0f) drawLine(
            color, Offset(side * .66f, side * .34f),
            Offset(side * .66f - side * .32f * second, side * .34f + side * .32f * second),
            stroke, StrokeCap.Round,
        )
    }
}

/** 胶囊上用的小圆牌：完成是青底白勾，失败是赭红底白叉。 */
@Composable
private fun BeadMark(color: Color, mark: Mark, progress: Float, size: Dp) {
    val paper = Paper.copy(alpha = .96f)
    Canvas(Modifier.size(size)) {
        val radius = this.size.minDimension / 2f
        drawCircle(color, radius)
        drawMark(mark, paper, progress)
    }
}

/** 气泡冒完以后，来源卡片和时间轻轻出现，不硬切。 */
@Composable
internal fun SoftReveal(reduced: Boolean = false, content: @Composable () -> Unit) {
    if (reduced) { content(); return }
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(Unit) { alpha.animateTo(1f, tween(220, easing = LinearOutSlowInEasing)) }
    Box(Modifier.graphicsLayer { this.alpha = alpha.value }) { content() }
}

@Composable
internal fun ResearchNotice(task: ResearchTask, retry: (() -> Unit)?) {
    val failed = task.failed
    val reason = researchFailureReason(task)
    Row(
        Modifier.fillMaxWidth().testTag("research-notice-" + task.state),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (failed) reason + if (retry != null) " · " else "" else "已取消这次查询",
            Modifier.weight(1f, fill = false), color = Muted, style = MaterialTheme.typography.bodySmall,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        if (failed && retry != null) Text(
            "重新查",
            Modifier.testTag("research-retry").clickable(role = Role.Button, onClick = retry).minimumInteractiveComponentSize(),
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** One shared top-slot overlay for active-turn recall/write/appointment steps. */
@Composable
private fun ToolProgressOverlay(items: List<ChatToolActivity>, open: Boolean, onToggle: () -> Unit, reduced: Boolean) {
    val title = toolOverlayTitle(items)
    val showOchre = items.none { it.state == "running" || it.state == "staged" } && items.any { it.state in setOf("failed", "unknown") }
    val shape = if (open) RoundedCornerShape(16.dp) else RoundedCornerShape(50)
    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            shape = shape, color = Paper, shadowElevation = if (open) 2.dp else 1.dp,
            modifier = Modifier.widthIn(max = if (open) 268.dp else 320.dp)
                .then(if (open) Modifier.fillMaxWidth() else Modifier)
                .border(.5.dp, Line, shape),
        ) {
            if (!open) {
                Row(
                    Modifier.testTag("top-slot-capsule").heightIn(min = 28.dp)
                        .clickable(role = Role.Button, onClick = onToggle)
                        .padding(start = 10.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BreathingDot(if (showOchre) ResearchOchre else ResearchPine, reduced)
                    Text(title, color = Ink, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Chevron(up = false, color = Muted, size = 10.dp)
                }
            } else {
                Column(Modifier.testTag("top-slot-card").padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        BreathingDot(if (showOchre) ResearchOchre else ResearchPine, reduced)
                        Spacer(Modifier.width(7.dp))
                        Text(title, Modifier.weight(1f).testTag("top-slot-title"), color = Ink,
                            style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Box(Modifier.testTag("top-slot-collapse").clickable(role = Role.Button, onClick = onToggle).minimumInteractiveComponentSize(), contentAlignment = Alignment.Center) {
                            Chevron(up = true, color = Muted, size = 14.dp)
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Line.copy(alpha = .5f)))
                    TopToolStepList(items, reduced)
                }
            }
        }
    }
}

@Composable
private fun BreathingDot(color: Color, reduced: Boolean) {
    val alpha = if (reduced) 1f else rememberInfiniteTransition(label = "顶部细丝呼吸").animateFloat(
        .42f, 1f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "呼吸",
    ).value
    Canvas(Modifier.size(8.dp)) {
        drawCircle(color.copy(alpha = .16f), 4.dp.toPx())
        drawCircle(color.copy(alpha = alpha), 2.6.dp.toPx())
    }
}

@Composable
private fun TopToolStepList(items: List<ChatToolActivity>, reduced: Boolean) {
    val pine = ResearchPine
    val ochre = ResearchOchre
    val paper = Paper
    val muted = Muted
    val rippleState = if (!reduced) rememberInfiniteTransition(label = "顶部细丝水波").animateFloat(
        0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "水波",
    ).value else .35f
    Column(Modifier.fillMaxWidth().testTag("top-slot-steps")) {
        items.forEachIndexed { index, item ->
            val (label, trailing) = toolStepDisplay(item)
            val running = item.state == "running" || item.state == "staged"
            val failed = item.state in setOf("failed", "unknown")
            val done = !running && !failed && item.state == "success"
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).testTag("top-slot-step-${item.id}")) {
                // One continuous 1dp thread spans full row heights so beads sit on an unbroken string.
                Box(Modifier.width(18.dp).fillMaxHeight()) {
                    Canvas(Modifier.fillMaxSize()) {
                        val cx = size.width / 2f
                        val cy = 9.dp.toPx()
                        val c = Offset(cx, cy)
                        if (index > 0 || index < items.lastIndex) {
                            drawLine(
                                pine.copy(alpha = .48f),
                                Offset(cx, if (index == 0) cy else 0f),
                                Offset(cx, if (index == items.lastIndex) cy else size.height),
                                strokeWidth = 1.dp.toPx(),
                            )
                        }
                        when {
                            done -> {
                                drawCircle(paper, 6.dp.toPx(), c)
                                drawCircle(pine, 3.dp.toPx(), c, style = Stroke(1.5.dp.toPx()))
                            }
                            running -> {
                                drawCircle(paper, 6.dp.toPx(), c)
                                if (reduced) drawCircle(pine, 3.2.dp.toPx(), c)
                                else drawRipple(pine, rippleState, center = c)
                            }
                            failed -> {
                                drawCircle(paper, 5.5.dp.toPx(), c)
                                drawCircle(ochre, 4.2.dp.toPx(), c)
                                val d = 1.7.dp.toPx()
                                val cross = 1.3.dp.toPx()
                                drawLine(paper, Offset(c.x - d, c.y - d), Offset(c.x + d, c.y + d), strokeWidth = cross, cap = StrokeCap.Round)
                                drawLine(paper, Offset(c.x - d, c.y + d), Offset(c.x + d, c.y - d), strokeWidth = cross, cap = StrokeCap.Round)
                            }
                            else -> {
                                drawCircle(paper, 6.dp.toPx(), c)
                                drawCircle(muted.copy(alpha = .55f), 3.dp.toPx(), c, style = Stroke(1.5.dp.toPx()))
                            }
                        }
                    }
                }
                Spacer(Modifier.width(9.dp))
                Row(Modifier.weight(1f).heightIn(min = 18.dp).padding(bottom = if (index < items.lastIndex) 8.dp else 0.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1f).testTag("top-slot-step-label-$index"),
                        color = if (running) Ink else Muted,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (trailing.isNotBlank()) Text(trailing, Modifier.testTag("top-slot-step-count-$index"),
                        color = if (failed) ochre else Muted, style = MaterialTheme.typography.labelSmall,
                        maxLines = 1)
                }
            }
        }
    }
}

private fun toolOverlayTitle(items: List<ChatToolActivity>): String {
    val current = items.lastOrNull { it.state == "running" }
        ?: items.lastOrNull { it.state == "staged" }
        ?: items.lastOrNull()
        ?: return "正在处理…"
    return when {
        current.state == "failed" || current.state == "unknown" -> when (current.tool) {
            "agent_memory_update" -> "这次没记下"
            AppointmentTool.NAME -> "这次没安排好"
            else -> "这次没找到"
        }
        current.state == "running" || current.state == "staged" -> when (current.tool) {
            "agent_memory_update" -> "正在记下新约定…"
            AppointmentTool.NAME -> "正在安排联系…"
            else -> "正在翻找回忆…"
        }
        else -> "正在整理回复…"
    }
}

private fun toolStepDisplay(item: ChatToolActivity): Pair<String, String> {
    val label = when (item.tool) {
        "agent_memory_update" -> if (item.retracts) "撤回这条记忆" else "记下新约定"
        AppointmentTool.NAME -> "安排联系"
        "agent_history_search", "agent_history_read" -> "翻找聊天记录"
        RelationshipRecall.NAME -> "翻找关系线索"
        else -> "翻找回忆"
    }
    val trailing = when (item.state) {
        "running" -> "进行中"
        "staged" -> "待提交"
        "failed", "unknown" -> "失败"
        ChatToolActivity.SKIPPED -> "已跳过"
        ChatToolActivity.STOPPED -> "已停止"
        "success" -> when {
            item.tool == "agent_memory_update" -> if (item.memoryId != null) "1 条" else ""
            item.tool == AppointmentTool.NAME -> "1 条"
            item.tool in ChatToolActivity.RECALL_TOOLS || item.tool == RelationshipRecall.NAME ->
                "${item.recallRefs?.filterNotNull()?.size ?: 0} 段"
            else -> ""
        }
        else -> ""
    }
    return label to trailing
}

@Composable
internal fun ResearchBusyLabel(text: String) {
    val reduced = rememberReducedMotion()
    val alpha = if (reduced) rememberUpdatedState(1f) else rememberInfiniteTransition(label = "查资料").animateFloat(
        .45f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "呼吸光点",
    )
    Row(Modifier.testTag("research-busy-label"), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.size(6.dp).graphicsLayer { this.alpha = alpha.value }.background(ResearchPine, RoundedCornerShape(50)))
        TypingLabel(Modifier, MaterialTheme.typography.labelMedium, text)
    }
}
