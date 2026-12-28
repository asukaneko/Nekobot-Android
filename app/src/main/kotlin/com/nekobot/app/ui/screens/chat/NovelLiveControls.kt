package com.nekobot.app.ui.screens.chat

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nekobot.app.R
import com.nekobot.app.ServiceContainer
import com.nekobot.app.data.local.LiveClip
import com.nekobot.app.data.local.NovelLiveModel
import kotlinx.coroutines.*

internal fun liveModelMimeTypes() = arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")

internal class NovelActor(
    private val key: String,
    private val cardModelId: String?,
    private val context: Context
) {
    private val store = ServiceContainer.prefs.novelLiveModels
    var model by mutableStateOf<NovelLiveModel?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var ready by mutableStateOf(false)
        private set
    var preview by mutableStateOf<LivePreview?>(null)
        private set
    private var overrideId by mutableStateOf(store.id(key))
    val hasOverride get() = overrideId != null
    var enabled by mutableStateOf(store.liveEnabled(key, cardModelId != null))
        private set
    var starting by mutableStateOf(enabled && (hasOverride || cardModelId != null))
        private set
    private var pending: String? = null
    private var previous: NovelLiveModel? = null
    var revision by mutableIntStateOf(0)
        private set

    suspend fun load(uri: Uri? = null) {
        if (loading || !enabled) return
        val id = overrideId ?: cardModelId
        if (uri == null && id == null) return
        loading = true
        try {
            val next = if (uri == null) store.load(requireNotNull(id)) else store.import(uri)
            previous = model.takeIf { uri != null }
            pending = next.id.takeIf { uri != null }
            ready = false
            model = next
            preview = model?.let(::LivePreview)
        } catch (e: CancellationException) {
            loading = false
            throw e
        } catch (_: Exception) {
            starting = false
            loading = false
            error()
        }
    }

    private fun error() = Toast.makeText(context, R.string.live_actor_error, Toast.LENGTH_LONG).show()

    fun rendered(candidate: NovelLiveModel, success: Boolean) {
        if (candidate !== model) return
        starting = false
        val imported = pending != null
        pending = null
        loading = false
        ready = success
        if (success) {
            if (imported) {
                overrideId = candidate.id
                store.bind(key, candidate)?.let(::discard)
            }
        } else {
            model = previous
            loading = previous != null
            preview = model?.let(::LivePreview)
            error()
            if (imported) discard(candidate.id)
        }
        previous = null
    }

    private fun discard(id: String) {
        ServiceContainer.applicationScope.launch { store.remove(id) }
    }

    fun dispose() {
        pending?.let(::discard)
        pending = null
    }

    suspend fun remove() {
        if (loading || !hasOverride) return
        overrideId = null
        store.bind(key, null)?.let(::discard)
        model = null
        preview = null
        ready = false
        if (cardModelId == null) toggleLive(false) else load()
    }

    suspend fun toggleLive(value: Boolean) {
        if (loading || value == enabled) return
        enabled = value
        store.setLiveEnabled(key, value)
        model = null
        preview = null
        ready = false
        if (value) load()
    }

    private val faces = LiveClipCycle()
    private val moves = LiveClipCycle()

    fun performance(beat: LiveBeat, trigger: String): LivePerformance {
        val current = model ?: return LivePerformance()
        val gesture = beat.action
        val gestureFace = store.mapping(current.id, gesture.name, "face")
        val face = if (gesture.gesture && (gestureFace != -1 || beat.face == LiveCue.NEUTRAL)) gesture else beat.face
        val expression = faces.pick(face, current.expressions, store.mapping(current.id, face.name, "face"))
        val saved = store.mapping(current.id, gesture.name, "move")
        val motion = if (gesture == LiveCue.NEUTRAL && beat.offset != 0) -2 else
            moves.pick(gesture, current.motions, saved, motion = true)
        return LivePerformance(face, expression, motion, trigger, gesture, beat.holdMs,
            pinned = saved in current.motions.indices)
    }

    fun saveMapping() {
        val current = model ?: return
        val selection = preview ?: return
        store.map(current.id, selection.performance.cue.name, selection.faceChoice, selection.moveChoice)
        revision++
        Toast.makeText(context, R.string.live_actor_saved, Toast.LENGTH_SHORT).show()
    }
}

/** 两处预览只更新临时选择，只有在对白联动中明确保存才写入绑定。 */
internal class LivePreview(val model: NovelLiveModel) {
    private var count = 0
    var performance by mutableStateOf(LivePerformance())
        private set
    var faceChoice by mutableIntStateOf(-1)
        private set
    var moveChoice by mutableIntStateOf(-1)
        private set

    init { select(LiveCue.NEUTRAL) }

    fun select(cue: LiveCue) {
        val store = ServiceContainer.prefs.novelLiveModels
        faceChoice = store.mapping(model.id, cue.name, "face")
        moveChoice = store.mapping(model.id, cue.name, "move")
        replay(cue)
    }

    fun replay(cue: LiveCue = performance.cue) {
        val face = LiveClipCycle().pick(cue, model.expressions, faceChoice)
        val move = LiveClipCycle().pick(cue, model.motions, moveChoice, motion = true)
        performance = LivePerformance(cue, face, move, (++count).toString(), preview = true)
    }

    fun choose(face: Boolean, index: Int) {
        if (face) faceChoice = index else moveChoice = index
        replay()
    }
}

@Composable
internal fun rememberNovelActor(key: String, characterId: String?): NovelActor {
    val prefs = ServiceContainer.prefs
    val cardKey = remember(characterId) { characterId?.takeIf { it.isNotBlank() }?.let(prefs::characterLiveKey) }
    val cardId = cardKey?.let(prefs.novelLiveModels::id)
    val context = LocalContext.current
    val actor = remember(key, cardId) { NovelActor(key, cardId, context.applicationContext) }
    LaunchedEffect(actor) { actor.load() }
    DisposableEffect(actor) {
        onDispose { actor.dispose() }
    }
    return actor
}

@Composable
internal fun NovelLiveControls(actor: NovelActor) {
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { actor.load(uri) }
    }
    val model = actor.model
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (model != null) {
            Column(Modifier.weight(1f)) {
                Text(model.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(if (actor.hasOverride) R.string.live_actor_session else R.string.live_actor_card),
                    style = MaterialTheme.typography.bodySmall, color = novelPaper.copy(alpha = .7f))
            }
        }
        TextButton(enabled = !actor.loading, onClick = { picker.launch(liveModelMimeTypes()) },
            modifier = if (model == null) Modifier.weight(1f) else Modifier) {
            Icon(Icons.Outlined.FileUpload, null, tint = novelGold)
            Spacer(Modifier.width(4.dp))
            Text(stringResource(if (model == null) R.string.live_actor_import else R.string.live_actor_replace),
                color = novelGold)
        }
        if (actor.hasOverride) {
            IconButton(onClick = { scope.launch { actor.remove() } }, enabled = !actor.loading) {
                Icon(Icons.Outlined.DeleteOutline, stringResource(R.string.common_remove))
            }
        }
    }
    if (actor.loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = novelGold)
}

@Composable
internal fun LivePreviewControls(preview: LivePreview, accent: Color = MaterialTheme.colorScheme.primary) {
    val cue = preview.performance.cue
    val contentColor = LocalContentColor.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        var menu by remember { mutableStateOf(false) }
        Text(stringResource(R.string.live_actor_preset), Modifier.width(80.dp), style = MaterialTheme.typography.bodyMedium)
        Box(Modifier.weight(1f)) {
            TextButton({ menu = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(cue.label), Modifier.weight(1f), color = contentColor,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Outlined.ArrowDropDown, null, tint = accent)
            }
            DropdownMenu(menu, { menu = false }, Modifier.heightIn(max = 320.dp)) {
                LiveCue.entries.forEach { item ->
                    DropdownMenuItem(text = { Text(stringResource(item.label)) }, onClick = {
                        menu = false
                        preview.select(item)
                    })
                }
            }
        }
        IconButton(onClick = { preview.replay() }) {
            Icon(Icons.Outlined.Replay, stringResource(R.string.live_actor_replay), tint = accent)
        }
    }
    ClipPicker(R.string.live_actor_expression, preview.model.expressions, preview.faceChoice, accent) {
        preview.choose(true, it)
    }
    ClipPicker(R.string.live_actor_motion, preview.model.motions, preview.moveChoice, accent) {
        preview.choose(false, it)
    }
}

@Composable
private fun ClipPicker(label: Int, clips: List<LiveClip>, selected: Int, accent: Color, select: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val contentColor = LocalContentColor.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.width(80.dp), style = MaterialTheme.typography.bodyMedium)
        Box(Modifier.weight(1f)) {
            TextButton({ expanded = true }, modifier = Modifier.fillMaxWidth()) {
                val fallback = if (selected == -2) R.string.common_none else R.string.live_actor_auto
                Text(clips.getOrNull(selected)?.name ?: stringResource(fallback),
                    Modifier.weight(1f), color = contentColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Outlined.ArrowDropDown, null, tint = accent)
            }
            DropdownMenu(expanded, { expanded = false }, Modifier.heightIn(max = 300.dp)) {
                fun choose(index: Int) {
                    expanded = false
                    select(index)
                }
                DropdownMenuItem(text = { Text(stringResource(R.string.live_actor_auto)) }, onClick = { choose(-1) })
                DropdownMenuItem(text = { Text(stringResource(R.string.common_none)) }, onClick = { choose(-2) })
                clips.forEachIndexed { index, clip ->
                    DropdownMenuItem(text = { Text(clip.name) }, onClick = { choose(index) })
                }
            }
        }
    }
}
