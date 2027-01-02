package com.nekobot.app.ui.screens.aiconfig

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Leaderboard
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nekobot.app.R
import com.nekobot.app.data.model.*
import com.nekobot.app.ui.components.GlassCard
import com.nekobot.app.ui.components.NekoDialog
import com.nekobot.app.ui.components.NekoCheckMark
import com.nekobot.app.ui.components.NekoChoiceRow
import com.nekobot.app.ui.components.NekoEmpty
import com.nekobot.app.ui.components.NekoPrimaryAction
import com.nekobot.app.ui.components.NekoSegmentedControl
import com.nekobot.app.ui.components.NekoSheet
import com.nekobot.app.ui.components.NekoSheetHeader
import com.nekobot.app.ui.components.chatBubbleShape
import java.util.Locale

private val BenchmarkRule.label get() = when (this) {
    BenchmarkRule.RECALL -> R.string.bench_recall
    BenchmarkRule.FORMAT -> R.string.bench_format
    BenchmarkRule.CONSTRAINT -> R.string.bench_secret
    BenchmarkRule.ACTION -> R.string.bench_action
    BenchmarkRule.EMOTION -> R.string.bench_emotion
    BenchmarkRule.CONTINUITY -> R.string.bench_story
    BenchmarkRule.AGENCY -> R.string.bench_agency
    BenchmarkRule.IMMERSION -> R.string.bench_immersion
    BenchmarkRule.ORIGINALITY -> R.string.bench_originality
}
private val BenchmarkVote.label get() = when (this) {
    BenchmarkVote.A -> R.string.bench_a
    BenchmarkVote.TIE -> R.string.bench_tie
    BenchmarkVote.B -> R.string.bench_b
}
private val metrics = listOf(BenchmarkMetric.Overall, BenchmarkMetric.Blind, BenchmarkMetric.Rules) +
    BenchmarkRule.entries

private fun BenchmarkMetric.labelId(legacy: Boolean) = when (this) {
    BenchmarkMetric.Overall -> R.string.bench_overall
    BenchmarkMetric.Blind -> if (legacy) R.string.bench_blind else R.string.bench_elo
    BenchmarkMetric.Rules -> R.string.bench_rules
    is BenchmarkRule -> label
}

// 编号写入历史记录，0–14 保留给前两版题库。
private val sceneResources = mapOf(
    15 to R.array.bench_band, 16 to R.array.bench_observatory,
    17 to R.array.bench_date, 18 to R.array.bench_cosplay,
    19 to R.array.bench_audition, 20 to R.array.bench_flowers,
    21 to R.array.bench_spirit, 22 to R.array.bench_letter,
    23 to R.array.bench_banquet, 24 to R.array.bench_loop,
    25 to R.array.bench_door, 26 to R.array.bench_camera,
    27 to R.array.bench_train, 28 to R.array.bench_sisters,
    29 to R.array.bench_studio, 30 to R.array.bench_hearth,
    31 to R.array.bench_twilight, 32 to R.array.bench_sky,
    33 to R.array.bench_notebook, 34 to R.array.bench_painting,
    35 to R.array.bench_mountain, 36 to R.array.bench_manuscript,
    37 to R.array.bench_forest, 38 to R.array.bench_laputa,
    39 to R.array.bench_cards, 40 to R.array.bench_shoes,
    41 to R.array.bench_snow, 42 to R.array.bench_avatar,
    43 to R.array.bench_dream, 44 to R.array.bench_foundling
)

@Composable
private fun benchmarkScenes(): List<BenchmarkScene> {
    val resources = LocalResources.current
    val instructions = stringResource(R.string.bench_instructions)
    return remember(resources, instructions) {
        sceneResources.map { (id, res) ->
            BenchmarkScene.fromFields(id, resources.getStringArray(res).toList(), instructions)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RoleplayBenchmarkScreen(onBack: () -> Unit, vm: RoleplayBenchmarkViewModel = viewModel()) {
    val scenes = benchmarkScenes()
    var discard by rememberSaveable { mutableStateOf(false) }
    var clear by rememberSaveable { mutableStateOf(false) }
    var help by rememberSaveable { mutableStateOf(false) }
    val back: () -> Unit = {
        when (vm.page) {
            BenchmarkPage.BOARD -> onBack()
            BenchmarkPage.RATE, BenchmarkPage.RUN -> discard = true
            else -> vm.board()
        }
    }
    BackHandler { back() }
    if (help) RulesSheet { help = false }
    if (discard || clear) {
        NekoDialog(
            onDismiss = { discard = false; clear = false },
            title = stringResource(if (discard) R.string.bench_discard else R.string.bench_clear),
            destructive = true,
            onConfirm = {
                if (discard) vm.board() else vm.clear()
                discard = false
                clear = false
            }
        )
    }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.bench_title), style = MaterialTheme.typography.titleLarge) },
            navigationIcon = {
                IconButton(onClick = back) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.common_back))
                }
            },
            actions = {
                IconButton(onClick = { help = true }) {
                    Icon(Icons.AutoMirrored.Outlined.HelpOutline, stringResource(R.string.bench_help))
                }
            }
        )
    }, bottomBar = {
        if (vm.page == BenchmarkPage.BOARD) {
            Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), contentAlignment = Alignment.Center) {
                NekoPrimaryAction(
                    text = stringResource(R.string.bench_start), onClick = vm::setup,
                    modifier = Modifier.widthIn(max = 688.dp), leadingIcon = Icons.Filled.Add,
                    enabled = !vm.busy && vm.models.size >= 2
                )
            }
        }
    }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            key(vm.page, vm.sceneIndex) {
                Column(
                    Modifier.widthIn(max = 720.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    vm.failure?.let {
                        Text(stringResource(it), color = MaterialTheme.colorScheme.error)
                        if (vm.page != BenchmarkPage.RATE) {
                            OutlinedButton(onClick = { if (vm.page == BenchmarkPage.RUN) vm.generate(scenes) else vm.reload() }) {
                                Text(stringResource(R.string.common_retry))
                            }
                        }
                    }
                    when (vm.page) {
                        BenchmarkPage.BOARD -> {
                            if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                            else if (vm.models.size < 2) Hint(stringResource(R.string.bench_missing))
                            Board(vm.history, scenes, vm.blind)
                            if (vm.history.rounds.isNotEmpty() || vm.history.standings.isNotEmpty() || vm.failure != null) {
                                TextButton({ clear = true }, enabled = !vm.busy) { Text(stringResource(R.string.common_clear)) }
                            }
                        }
                        BenchmarkPage.SETUP -> Setup(vm, scenes)
                        BenchmarkPage.RUN -> {
                            val total = benchmarkSceneCount(vm.blind) * vm.selected.size
                            Text(stringResource(R.string.bench_progress, vm.completed, total),
                                style = MaterialTheme.typography.titleMedium)
                            LinearProgressIndicator(progress = { vm.completed.toFloat() / total }, modifier = Modifier.fillMaxWidth())
                            if (vm.scenes.isNotEmpty()) GlassCard(Modifier.fillMaxWidth()) {
                                vm.scenes.forEachIndexed { index, scene ->
                                    val done = (vm.completed - index * 2).coerceIn(0, 2)
                                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        Text(scene.title, Modifier.weight(1f), fontWeight = FontWeight.Medium)
                                        if (done == 2) NekoCheckMark(true) else Hint("$done / 2")
                                    }
                                }
                            }
                            OutlinedButton(back) { Text(stringResource(R.string.common_cancel)) }
                        }
                        BenchmarkPage.RATE -> if (vm.blind) Dialogue(vm, reveal = false)
                            else if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                            else Button(vm::submit) { Text(stringResource(R.string.common_retry)) }
                        BenchmarkPage.RESULTS -> {
                            Text(stringResource(R.string.bench_results), style = MaterialTheme.typography.titleLarge)
                            Ranking(vm.history, null, if (vm.blind) BenchmarkMetric.Blind else BenchmarkMetric.Rules,
                                latestOnly = true)
                            Dialogue(vm, reveal = true)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Setup(vm: RoleplayBenchmarkViewModel, scenes: List<BenchmarkScene>) {
    Text(stringResource(R.string.bench_choose), style = MaterialTheme.typography.titleMedium)
    GlassCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(8.dp)) {
        vm.models.forEach { model ->
            val selected = model in vm.selected
            val enabled = selected || vm.selected.size < 2
            Row(
                Modifier.fillMaxWidth().toggleable(selected, enabled, Role.Checkbox) { vm.toggle(model) }
                    .padding(10.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(selected, null, enabled = enabled)
                Column(Modifier.padding(start = 12.dp)) {
                    Text(model.name, fontWeight = FontWeight.Medium)
                    if (model.name != model.model) Hint(model.model)
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth().toggleable(vm.blind, role = Role.Switch) { vm.blind = it },
        verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.bench_blind), Modifier.weight(1f))
        Switch(vm.blind, null)
    }
    Hint(stringResource(if (vm.blind) R.string.bench_blind_hint else R.string.bench_auto_hint))
    val count = benchmarkSceneCount(vm.blind)
    Text(stringResource(R.string.bench_draw, scenes.size, count))
    Hint(stringResource(R.string.bench_cost, count * 2))
    Button({ vm.start(scenes) }, Modifier.fillMaxWidth(), enabled = vm.selected.size == 2) {
        Text(stringResource(R.string.bench_run))
    }
}

@Composable
private fun RulesSheet(close: () -> Unit) {
    NekoSheet(onDismissRequest = close) {
        NekoSheetHeader(stringResource(R.string.bench_help), close)
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.bench_formula), fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.bench_elo_hint), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.bench_check_hint), style = MaterialTheme.typography.bodyMedium)
            GlassCard(Modifier.fillMaxWidth()) {
                BenchmarkRule.entries.forEach { rule ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(rule.label), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        LinearProgressIndicator(progress = { rule.weight / 18f }, modifier = Modifier.width(72.dp))
                        Text(rule.weight.toString(), Modifier.padding(start = 12.dp).width(26.dp),
                            fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Hint(stringResource(R.string.bench_scope))
        }
    }
}

@Composable
private fun BoardFilter(
    modifier: Modifier, icon: ImageVector, title: String, labels: List<String>, selected: Int, choose: (Int) -> Unit
) {
    var open by rememberSaveable { mutableStateOf(false) }
    Surface(onClick = { open = true }, modifier = modifier, shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                Hint(title)
                Text(labels[selected], style = MaterialTheme.typography.titleSmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Filled.KeyboardArrowDown, null, Modifier.size(18.dp))
        }
    }
    if (open) NekoSheet(onDismissRequest = { open = false }) {
        NekoSheetHeader(title, { open = false })
        Column(Modifier.verticalScroll(rememberScrollState())) {
            labels.forEachIndexed { index, label ->
                NekoChoiceRow(
                    title = label, onClick = { choose(index); open = false },
                    trailing = { NekoCheckMark(index == selected) }, showChevron = false
                )
            }
        }
    }
}

@Composable
private fun Board(history: BenchmarkHistory, scenes: List<BenchmarkScene>, blind: Boolean) {
    val rounds = history.rounds
    val editions = BenchmarkEdition.entries.filter { option ->
        option == BenchmarkEdition.STORY || rounds.any { it.edition == option } ||
            history.standings.any { it.edition == option }
    }
    var edition by rememberSaveable(editions) { mutableStateOf(rounds.firstOrNull()?.edition ?: BenchmarkEdition.STORY) }
    if (editions.size > 1) {
        val labels = editions.map {
            stringResource(when (it) {
                BenchmarkEdition.STORY -> R.string.bench_current
                BenchmarkEdition.SHORT -> R.string.bench_short
                BenchmarkEdition.LEGACY -> R.string.bench_legacy
            })
        }
        NekoSegmentedControl(labels, editions.indexOf(edition), { edition = editions[it] })
    }
    val recent = remember(rounds, edition) { rounds.filter { it.edition == edition } }
    val standings = remember(history, edition) { history.standings.filter { it.edition == edition } }
    val legacy = edition == BenchmarkEdition.LEGACY
    val showRules = (!blind && edition == BenchmarkEdition.STORY) ||
        (standings.isEmpty() && recent.isNotEmpty() && recent.none { round ->
            round.scores.any { it.legacyHuman != null }
        })
    var metric by rememberSaveable(edition, showRules) { mutableIntStateOf(if (showRules) 2 else 0) }
    var sceneId by rememberSaveable(edition) { mutableIntStateOf(-1) }
    val titles = if (edition == BenchmarkEdition.STORY) scenes.associate { it.id to it.title } else {
        val archived = LocalResources.current.getStringArray(R.array.bench_archived_titles)
        (recent.flatMap { it.scores }.map { it.scene } + standings.mapNotNull { it.scene }).distinct().sorted()
            .filter { it in archived.indices }.associateWith { archived[it] }
    }
    val ids = listOf(-1) + titles.keys
    val selected = ids.indexOf(sceneId).coerceAtLeast(0)
    val visibleMetrics = if (legacy) metrics.take(6) else metrics
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BoardFilter(Modifier.weight(1f), Icons.Filled.Leaderboard, stringResource(R.string.bench_metric),
            visibleMetrics.map { stringResource(it.labelId(legacy)) }, metric) { metric = it }
        BoardFilter(Modifier.weight(1f), Icons.Filled.AutoStories, stringResource(R.string.bench_scene),
            listOf(stringResource(R.string.bench_all)) + titles.values, selected) { sceneId = ids[it] }
    }
    Ranking(history, ids[selected].takeIf { it >= 0 }, metrics[metric], edition = edition)
}

private fun Double.points() = String.format(Locale.getDefault(), "%.1f", this)

@Composable
private fun Ranking(
    history: BenchmarkHistory, scene: Int?, metric: BenchmarkMetric, latestOnly: Boolean = false,
    edition: BenchmarkEdition = history.rounds.firstOrNull()?.edition ?: BenchmarkEdition.STORY
) {
    val ranks = remember(history, scene, metric, latestOnly, edition) {
        benchmarkRanks(history, scene, metric, latestOnly, edition)
    }
    val legacy = edition == BenchmarkEdition.LEGACY
    val showElo = !legacy && metric == BenchmarkMetric.Blind
    if (ranks.isEmpty()) NekoEmpty(stringResource(R.string.bench_empty), icon = Icons.Filled.EmojiEvents)
    var place = 0
    ranks.forEachIndexed { index, rank ->
        if (index == 0 || ranks[index - 1].value.points() != rank.value.points()) place = index + 1
        val position = place
        val colors = MaterialTheme.colorScheme
        GlassCard(Modifier.fillMaxWidth(), containerColor = if (position == 1) colors.primaryContainer.copy(alpha = 0.42f)
            else colors.surfaceVariant.copy(alpha = 0.38f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).background(if (position == 1) colors.primary else colors.surface, CircleShape),
                    contentAlignment = Alignment.Center) {
                    Text(position.toString(), color = if (position == 1) colors.onPrimary else colors.onSurface,
                        fontWeight = FontWeight.Bold)
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(rank.model.name, fontWeight = FontWeight.SemiBold)
                    if (rank.model.model != rank.model.name) Hint(rank.model.model)
                }
                Column(horizontalAlignment = Alignment.End) {
                    if (showElo) Hint(stringResource(R.string.bench_elo))
                    Text(rank.value.points(), style = MaterialTheme.typography.headlineSmall,
                        color = colors.primary, fontWeight = FontWeight.Bold)
                    rank.eloChange?.let { change ->
                        val delta = if (kotlin.math.abs(change) < 0.05) "±0"
                            else String.format(Locale.getDefault(), "%+.1f", change)
                        Text(delta, style = MaterialTheme.typography.labelLarge,
                            color = if (change < 0) colors.error else colors.primary)
                    }
                }
            }
            if (showElo) Spacer(Modifier.height(10.dp))
            else LinearProgressIndicator(progress = { rank.value.toFloat() / 100f },
                modifier = Modifier.padding(vertical = 10.dp).fillMaxWidth())
            if (rank.wins + rank.ties + rank.losses > 0) {
                Text(stringResource(R.string.bench_record, rank.wins, rank.ties, rank.losses),
                    style = MaterialTheme.typography.labelLarge)
            }
            val humanLabel = stringResource(BenchmarkMetric.Blind.labelId(legacy))
            val detail = if (showElo) "" else "  ·  $humanLabel " + (rank.human?.points() ?: "—")
            Hint(stringResource(R.string.bench_count, rank.count) + detail + "  ·  " +
                stringResource(R.string.bench_rules) + " " + rank.auto.points())
        }
    }
}

private val openingAction = Regex("""^【[^【】\r\n]+】""")

@Composable
private fun DialogueText(text: String, modifier: Modifier = Modifier) {
    val line = text.trimStart()
    val action = openingAction.find(line)?.value
    val speech = if (action == null) text else line.removePrefix(action).trimStart()
    val colors = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (action != null) {
            Text(action, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface.copy(alpha = 0.72f))
        }
        if (speech.isNotBlank()) {
            val body = MaterialTheme.typography.bodyLarge
            Text(speech, style = body, lineHeight = body.fontSize * 1.65f, color = colors.onSurface)
        }
    }
}

@Composable
private fun SceneTurn(scene: BenchmarkScene, index: Int) {
    val partner = scene.isPartner(index)
    val align = if (partner) Alignment.End else Alignment.Start
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalAlignment = align,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            if (partner) scene.partner else scene.character, Modifier.padding(horizontal = 6.dp),
            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
            color = if (partner) colors.onSurface else colors.secondary
        )
        Surface(
            modifier = Modifier.fillMaxWidth(0.88f).wrapContentWidth(align),
            shape = chatBubbleShape(isUser = partner),
            color = if (partner) colors.primaryContainer else colors.surface,
            border = if (partner) null else BorderStroke(1.dp, colors.outline)
        ) {
            DialogueText(scene.dialogue[index], Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
        }
    }
}

@Composable
private fun SceneConversation(scene: BenchmarkScene, reveal: Boolean) {
    val colors = MaterialTheme.colorScheme
    var expanded by rememberSaveable(scene.id) { mutableStateOf(true) }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().background(colors.surfaceVariant, MaterialTheme.shapes.large).padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.Filled.AutoStories, null, Modifier.size(20.dp), tint = colors.secondary)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val body = MaterialTheme.typography.bodyMedium
                Text(scene.setting, style = body, lineHeight = body.fontSize * 1.6f)
                if (reveal) Hint(stringResource(R.string.bench_inspiration, scene.inspiration))
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            HorizontalDivider(Modifier.weight(1f))
            TextButton(onClick = { expanded = !expanded }) {
                Text(stringResource(if (expanded) R.string.bench_hide_context else R.string.bench_show_context),
                    color = colors.onSurfaceVariant)
                Icon(if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
            }
            HorizontalDivider(Modifier.weight(1f))
        }
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            // 收起时保留最后一句，方便与两条候选回复对照。
            val first = if (expanded) 0 else scene.dialogue.lastIndex
            for (i in first..scene.dialogue.lastIndex) SceneTurn(scene, i)
        }
    }
}

@Composable
private fun Dialogue(vm: RoleplayBenchmarkViewModel, reveal: Boolean) {
    val index = vm.sceneIndex
    val scene = vm.scenes[index]
    val pair = vm.pairs[index]
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        vm.scenes.forEachIndexed { i, item ->
            val color = when {
                i == index -> MaterialTheme.colorScheme.primary
                reveal || item.id in vm.votes -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                else -> MaterialTheme.colorScheme.surfaceVariant
            }
            Spacer(Modifier.weight(1f).height(5.dp).background(color, CircleShape))
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(scene.title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Hint("${index + 1} / ${vm.scenes.size}")
    }
    SceneConversation(scene, reveal)
    HorizontalDivider(Modifier.padding(vertical = 8.dp))
    val vote = vm.votes[scene.id]
    if (reveal && vote != null) Text(stringResource(vote.label), fontWeight = FontWeight.SemiBold)
    pair.forEachIndexed { side, reply ->
        GlassCard(Modifier.fillMaxWidth(), containerColor = MaterialTheme.colorScheme.surface,
            borderWidth = 1, borderColor = MaterialTheme.colorScheme.outline) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.sizeIn(minWidth = 32.dp, minHeight = 32.dp)
                    .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
                    contentAlignment = Alignment.Center) {
                    Text(if (side == 0) "A" else "B", style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer)
                }
                Column(Modifier.weight(1f)) {
                    Text(if (reveal) reply.model.name else scene.character, style = MaterialTheme.typography.titleMedium)
                    if (reveal && reply.model.model != reply.model.name) Hint(reply.model.model)
                }
            }
            Spacer(Modifier.height(12.dp))
            DialogueText(if (reveal) reply.content else reply.masked(vm.selected))
            if (reveal) {
                var expanded by rememberSaveable { mutableStateOf(false) }
                TextButton({ expanded = !expanded }) {
                    Text(stringResource(R.string.bench_rules) + "  " + reply.points.sum() + " / 100  " +
                        if (expanded) "▴" else "▾")
                }
                if (expanded) BenchmarkRule.entries.forEach { rule ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Hint(stringResource(rule.label))
                        Hint("${reply.points[rule.ordinal]} / ${rule.weight}")
                    }
                }
            }
        }
    }
    if (!reveal) {
        Text(stringResource(R.string.bench_pick), fontWeight = FontWeight.SemiBold)
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BenchmarkVote.entries.forEach { choice ->
                Surface(
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp)
                        .selectable(vote == choice, !vm.busy, Role.RadioButton) { vm.vote(scene.id, choice) },
                    shape = MaterialTheme.shapes.medium,
                    color = if (vote == choice) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Box(Modifier.padding(8.dp), contentAlignment = Alignment.Center) {
                        Text(stringResource(choice.label), fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
    if (!reveal && vm.failure != null) Text(stringResource(R.string.bench_storage_error), color = MaterialTheme.colorScheme.error)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (index > 0) OutlinedButton({ vm.move(-1) }, Modifier.weight(1f), enabled = !vm.busy) {
            Text(stringResource(R.string.bench_previous))
        }
        val last = index == vm.scenes.lastIndex
        val showNext = if (reveal) !last else last || vote != null
        if (showNext) Button(
            { if (last) vm.submit() else vm.move(1) }, Modifier.weight(1f),
            enabled = !vm.busy && (reveal || vote != null)
        ) {
            Text(stringResource(if (last) R.string.bench_submit else R.string.bench_next))
        }
    }
    if (reveal) Button(vm::board, Modifier.fillMaxWidth()) { Text(stringResource(R.string.bench_board)) }
}
