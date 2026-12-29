package com.nekobot.app.ui.screens.chat

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.nekobot.app.R
import com.nekobot.app.ServiceContainer
import com.nekobot.app.data.local.NovelLayer
import com.nekobot.app.data.model.Session
import com.nekobot.app.data.model.UpdateSessionRequest
import com.nekobot.app.ui.components.resolveAvatarUrl
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@Composable
internal fun NovelStage(
    sessionKey: String, line: NovelLine?, background: String?, hidden: Boolean, editing: Boolean,
    beat: LiveBeat, trigger: String, characterSpeaking: Boolean, mouth: () -> Float,
    session: Session?, enabled: Boolean, onSave: (UpdateSessionRequest) -> Unit,
    onStarting: (Boolean) -> Unit, close: () -> Unit
) {
    val store = ServiceContainer.prefs.novel
    val bgKey = store.key(sessionKey, "background")
    val portraitKey = store.key(sessionKey, "portrait", line?.portraitKey.orEmpty())
    var bg by remember(bgKey) { mutableStateOf(store.read(bgKey)) }
    var actor by remember(portraitKey) { mutableStateOf(store.read(portraitKey)) }
    val characterId = if (session?.sessionMode.equals("group", true)) line?.characterId else session?.characterId
    val live = rememberNovelActor(portraitKey, characterId)
    val liveKey = store.key(portraitKey, "live")
    var liveLayer by remember(liveKey) { mutableStateOf(store.readLive(liveKey, actor)) }
    var previewing by remember(live, editing) { mutableStateOf(false) }
    val starting = live.starting
    SideEffect { onStarting(starting) }
    val activeModel = live.model
    val showPortrait = !live.ready
    val context = LocalContext.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > maxHeight
        val backdrop = bg.image ?: background
        AsyncImage(model = backdrop ?: R.drawable.novel_coast, contentDescription = null,
            error = androidx.compose.ui.res.painterResource(R.drawable.novel_coast),
            alignment = BiasAlignment(-bg.x, if (wide && backdrop == null) (-.38f - bg.y).coerceIn(-1f, 1f) else -bg.y),
            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = bg.scale
                scaleY = bg.scale
                translationX = size.width * (bg.scale - 1f) * bg.x / 2f
                translationY = size.height * (bg.scale - 1f) * bg.y / 2f
                alpha = bg.opacity
            })
        val path = actor.image ?: resolveAvatarUrl(line?.portrait)
        fun transform(actor: NovelLayer) = Modifier.fillMaxSize().graphicsLayer {
            scaleX = actor.scale
            scaleY = actor.scale
            translationX = size.width * actor.x / 2f
            translationY = size.height * actor.y / 2f
            alpha = actor.opacity
        }
        if (showPortrait) {
            Crossfade(path, Modifier.fillMaxSize(), animationSpec = tween(300), label = "novel-portrait") { image ->
                if (image != null) {
                    val model = remember(image, actor.cutout) {
                        ImageRequest.Builder(context).data(image).apply {
                            if (actor.cutout) {
                                size(1440, 1920)
                                allowHardware(false)
                                transformations(NovelCutout)
                            }
                        }.build()
                    }
                    AsyncImage(model = model, contentDescription = null, contentScale = ContentScale.Fit,
                        modifier = transform(actor))
                }
            }
        }
        activeModel?.let { model ->
            key(model.id) {
                val performance = when {
                    editing && previewing -> live.preview?.performance ?: LivePerformance()
                    !characterSpeaking -> LivePerformance(listening = true)
                    else -> remember(beat, trigger, live.revision) { live.performance(beat, trigger) }
                }
                NovelLiveView(model, transform(liveLayer), performance, mouth) { error ->
                    if (error != null) Toast.makeText(context, error, Toast.LENGTH_LONG).show()
                    live.rendered(model, error == null)
                }
            }
        }
        if (editing) {
            val modifier = if (wide) Modifier.align(Alignment.CenterEnd).width(maxWidth * .48f)
                else Modifier.align(Alignment.BottomCenter).widthIn(max = 560.dp).heightIn(max = maxHeight * .57f)
            StageControls(modifier.safeDrawingPadding().padding(8.dp), session, enabled, onSave, close,
                bgKey, bg, { bg = it }, if (live.enabled) liveKey else portraitKey,
                if (live.enabled) liveLayer else actor,
                { if (live.enabled) liveLayer = it else actor = it }, live, { previewing = it })
        } else if (!hidden) {
            val shade = if (wide) Brush.verticalGradient(
                0f to novelInk.copy(alpha = .84f), .24f to Color.Transparent,
                .48f to novelInk.copy(alpha = .72f), 1f to novelInk
            ) else Brush.verticalGradient(
                0f to novelInk.copy(alpha = .82f), .18f to Color.Transparent,
                .42f to Color.Transparent, .66f to novelInk.copy(alpha = .86f), 1f to novelInk
            )
            Box(Modifier.fillMaxSize().background(shade))
        }
    }
}

@Composable
private fun StageControls(
    modifier: Modifier, session: Session?, enabled: Boolean, onSave: (UpdateSessionRequest) -> Unit,
    close: () -> Unit, bgKey: String, bg: NovelLayer, changeBg: (NovelLayer) -> Unit,
    actorKey: String, actor: NovelLayer, changeActor: (NovelLayer) -> Unit, live: NovelActor, onPreview: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = ServiceContainer.prefs.novel
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var voiceOptions by rememberSaveable { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    val portrait = tab == 1
    val useLive = portrait && live.enabled
    var matching by rememberSaveable(useLive) { mutableStateOf(false) }
    val preview = live.preview
    val showPreview = useLive && live.ready && matching && preview != null
    SideEffect { onPreview(showPreview) }
    val key = if (portrait) actorKey else bgKey
    val layer = if (portrait) actor else bg
    val change = if (portrait) changeActor else changeBg
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            importing = true
            val result = store.replace(key, layer, uri)
            if (result != null) change(result)
            else Toast.makeText(context, R.string.novel_image_error, Toast.LENGTH_SHORT).show()
            importing = false
        }
    }
    fun update(value: NovelLayer) {
        change(value)
        store.save(key, value)
    }
    Surface(modifier, shape = RoundedCornerShape(16.dp), color = novelInk.copy(alpha = .94f), contentColor = novelPaper) {
        Column {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                // 按标题实际宽度分配空间，大字号或长译文可横滑，完成按钮始终固定。
                BoxWithConstraints(Modifier.weight(1f)) {
                    Row(Modifier.horizontalScroll(rememberScrollState()).widthIn(min = maxWidth),
                        horizontalArrangement = Arrangement.SpaceEvenly) {
                        listOf(R.string.novel_background, R.string.novel_portrait, R.string.novel_sound).forEachIndexed { i, res ->
                            TextButton({ tab = i }, enabled = !importing, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                Text(stringResource(res), color = if (tab == i) novelGold else novelPaper,
                                    style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
                IconButton(onClick = close) { Icon(Icons.Outlined.Check, stringResource(R.string.common_done), tint = novelGold) }
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = novelPaper.copy(alpha = .16f))
            key(tab, useLive) {
                Column(Modifier.padding(horizontal = 16.dp).clipToBounds()
                    .verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) controls@{
                    if (tab == 2) {
                        if (session != null) {
                            StageSwitch(R.string.chat_plot_mode, session.plotMode == true, enabled) { onSave(plotModeUpdate(it)) }
                            StageSwitch(R.string.chat_character_tts, session.ttsOn, enabled) {
                                onSave(UpdateSessionRequest(ttsConfig = session.ttsSettings(enabled = it)))
                            }
                            TextButton({ voiceOptions = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.chat_character_voice_options), color = novelGold)
                            }
                        }
                    } else if (importing) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    } else {
                        if (portrait) {
                            PortraitMode(live.enabled, !live.loading) { value ->
                                scope.launch { live.toggleLive(value) }
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                        if (useLive) {
                            NovelLiveControls(live)
                            if (!live.ready) return@controls
                            HorizontalDivider(color = novelPaper.copy(alpha = .12f))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton({ matching = false }) {
                                    Text(stringResource(R.string.novel_adjust), color = if (matching) novelPaper else novelGold)
                                }
                                TextButton({ matching = true }) {
                                    Text(stringResource(R.string.live_actor_match), color = if (matching) novelGold else novelPaper)
                                }
                                Spacer(Modifier.weight(1f))
                                if (!matching) IconButton({ update(NovelLayer()) }) {
                                    Icon(Icons.Outlined.RestartAlt, stringResource(R.string.common_reset))
                                }
                            }
                            if (showPreview) {
                                LivePreviewControls(preview, novelGold)
                                TextButton(live::saveMapping, modifier = Modifier.fillMaxWidth()) {
                                    Text(stringResource(R.string.live_actor_bind, stringResource(preview.performance.cue.label)),
                                        color = novelGold)
                                }
                                return@controls
                            }
                        } else {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                TextButton({ picker.launch("image/*") }) {
                                    Icon(Icons.Outlined.Image, null, tint = novelGold)
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.novel_replace), color = novelGold)
                                }
                                TextButton({ update(NovelLayer()) }) {
                                    Text(stringResource(R.string.common_reset), color = novelPaper)
                                }
                            }
                            if (portrait) StageSwitch(R.string.novel_cutout, layer.cutout, true) { update(layer.copy(cutout = it)) }
                        }
                        StageSlider(R.string.novel_scale, layer.scale, if (portrait) .3f..3f else 1f..3f) {
                            update(layer.copy(scale = it))
                        }
                        StageSlider(R.string.novel_opacity, layer.opacity, 0f..1f) { update(layer.copy(opacity = it)) }
                        StageSlider(R.string.novel_x, layer.x, -1f..1f) { update(layer.copy(x = it)) }
                        StageSlider(R.string.novel_y, layer.y, -1f..1f) { update(layer.copy(y = it)) }
                    }
                }
            }
        }
    }
    if (voiceOptions && session != null) VoiceSettingsDialog(session, {
        onSave(it)
        voiceOptions = false
    }) { voiceOptions = false }
}

@Composable
private fun PortraitMode(live: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().selectableGroup().background(novelPaper.copy(alpha = .08f),
        RoundedCornerShape(12.dp)).padding(4.dp)) {
        listOf(R.string.novel_static_portrait, R.string.novel_live_model).forEachIndexed { index, label ->
            val selected = live == (index == 1)
            Box(Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                .background(if (selected) novelGold else Color.Transparent)
                .selectable(selected, enabled, Role.RadioButton) { change(index == 1) }
                .heightIn(min = 44.dp).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(label), color = if (selected) novelInk else novelPaper,
                    style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun StageSwitch(label: Int, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked, change, enabled = enabled, colors = SwitchDefaults.colors(
            checkedThumbColor = novelInk, checkedTrackColor = novelGold,
            uncheckedThumbColor = novelPaper, uncheckedTrackColor = novelPaper.copy(alpha = .18f),
            uncheckedBorderColor = Color.Transparent
        ))
    }
}

@Composable
private fun StageSlider(label: Int, value: Float, range: ClosedFloatingPointRange<Float>, change: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.width(80.dp), style = MaterialTheme.typography.bodySmall)
        Slider(value, change, Modifier.weight(1f), valueRange = range,
            colors = SliderDefaults.colors(thumbColor = novelGold, activeTrackColor = novelGold,
                inactiveTrackColor = novelPaper.copy(alpha = .24f)))
        Text("${(value * 100).roundToInt()}%", Modifier.width(52.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.End, style = MaterialTheme.typography.labelMedium)
    }
}
