package com.nekobot.app.ui.screens.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nekobot.app.R
import com.nekobot.app.ServiceContainer
import com.nekobot.app.data.model.RoleplayScene
import com.nekobot.app.data.model.SceneView
import com.nekobot.app.data.model.Session
import com.nekobot.app.ui.components.NekoDialog

@Composable
internal fun rememberChatScene(vm: ChatViewModel, id: String, session: Session?): SceneView? {
    if (session == null || session.id != id || session.sessionMode != "character" ||
        session.characterId.isNullOrBlank() || session.companionMode == true || session.isArchive == true ||
        !ServiceContainer.prefs.isLocalMode || com.nekobot.app.data.local.TemporarySession.isTemporary(id)) return null
    val revision by ServiceContainer.dataSourceRevision.collectAsStateWithLifecycle()
    return key(id, revision) {
        remember(vm) { vm.observeScene(id) }.collectAsStateWithLifecycle(initialValue = null).value
    }
}

@Composable
private fun sceneLabel(field: String): String = when (field) {
    "location" -> stringResource(R.string.scene_location)
    "time" -> stringResource(R.string.scene_time)
    "weather" -> stringResource(R.string.scene_weather)
    "mood" -> stringResource(R.string.scene_mood)
    "current_activity" -> stringResource(R.string.scene_activity)
    "outfit" -> stringResource(R.string.scene_outfit)
    "people" -> stringResource(R.string.scene_people)
    "distance" -> stringResource(R.string.scene_distance)
    else -> field
}

@Composable
private fun sceneInterval(interval: Int) = when {
    interval <= 0 -> stringResource(R.string.scene_manual)
    interval == 1 -> stringResource(R.string.scene_each)
    else -> stringResource(R.string.scene_interval, interval)
}

@Composable
internal fun ChatSceneBar(
    view: SceneView,
    sending: Boolean,
    loadHistory: suspend (String) -> List<RoleplayScene>,
    save: (SceneView, RoleplayScene, () -> Unit) -> Unit
) = key(view.sessionId) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<SceneView?>(null) }
    val scene = view.scene
    val visible = scene.fields.filter { it !in scene.hidden && it in scene.values }
    val colors = MaterialTheme.colorScheme
    val summary = visible.take(3).joinToString("  ·  ") { scene.values.getValue(it) }
    val title = stringResource(R.string.scene_title)
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).clickable { expanded = !expanded }.heightIn(min = 40.dp).padding(start = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(if ("location" in visible) Icons.Outlined.Place else Icons.Outlined.Landscape,
                null, Modifier.size(17.dp), tint = colors.primary)
            Text(if (expanded || summary.isBlank()) title else summary, Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium,
                color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                stringResource(if (expanded) R.string.scene_collapse else R.string.scene_expand),
                Modifier.size(17.dp), tint = colors.onSurfaceVariant)
        }
        IconButton(onClick = { editing = view }, enabled = !sending, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Outlined.Edit, stringResource(R.string.common_edit), Modifier.size(17.dp))
        }
    }
    AnimatedVisibility(expanded) {
        Column(Modifier.fillMaxWidth().heightIn(max = (LocalConfiguration.current.screenHeightDp / 4).dp)
            .verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            visible.forEach { field ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(sceneLabel(field), Modifier.weight(0.31f), style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(scene.values.getValue(field), Modifier.weight(0.69f),
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurface)
                    if (field in scene.locked) Icon(Icons.Outlined.Lock, null, Modifier.size(13.dp), tint = colors.primary)
                }
            }
            Text(sceneInterval(view.interval), style = MaterialTheme.typography.labelSmall, color = colors.outline)
        }
    }
    editing?.let { original ->
        SceneEditor(original, sending, loadHistory, save, onDismiss = { editing = null })
    }
}

private fun Set<String>.toggle(field: String) = if (field in this) this - field else this + field

@Composable
private fun SceneEditor(
    view: SceneView,
    sending: Boolean,
    loadHistory: suspend (String) -> List<RoleplayScene>,
    save: (SceneView, RoleplayScene, () -> Unit) -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember { mutableStateOf(view.scene) }
    var newField by remember { mutableStateOf("") }
    var showHistory by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    NekoDialog(
        title = stringResource(R.string.scene_title), onDismiss = onDismiss, onCancel = onDismiss,
        contentScrollable = true, confirmText = stringResource(R.string.common_save),
        confirmEnabled = !sending, onConfirm = { save(view, draft, onDismiss) }
    ) {
        Text(stringResource(R.string.scene_hint), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(sceneInterval(view.interval), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
            TextButton(onClick = { showHistory = true }) {
                Icon(Icons.Outlined.History, null, Modifier.size(18.dp))
                Spacer(Modifier.width(5.dp))
                Text(stringResource(R.string.scene_history))
            }
        }
        draft.fields.forEach { field ->
            key(field) {
                val label = sceneLabel(field)
                val fixed = field in draft.locked
                val hidden = field in draft.hidden
                val custom = field in draft.custom
                OutlinedTextField(
                    value = draft.values[field].orEmpty(),
                    onValueChange = { draft = draft.copy(values = draft.values + (field to it.take(RoleplayScene.MAX_VALUE))) },
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true, shape = MaterialTheme.shapes.medium,
                    trailingIcon = {
                        Row {
                            IconButton(onClick = { draft = draft.copy(locked = draft.locked.toggle(field)) }, Modifier.size(38.dp)) {
                                Icon(if (fixed) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                                    stringResource(if (fixed) R.string.scene_unlock else R.string.scene_lock, label),
                                    Modifier.size(18.dp), tint = if (fixed) colors.primary else colors.outline)
                            }
                            IconButton(onClick = { draft = draft.copy(hidden = draft.hidden.toggle(field)) }, Modifier.size(38.dp)) {
                                Icon(if (hidden) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    stringResource(if (hidden) R.string.scene_show else R.string.scene_hide, label), Modifier.size(18.dp))
                            }
                            if (custom) IconButton(onClick = {
                                draft = draft.copy(custom = draft.custom - field, values = draft.values - field,
                                    locked = draft.locked - field, hidden = draft.hidden - field)
                            }, Modifier.size(38.dp)) {
                                Icon(Icons.Outlined.Close, stringResource(R.string.common_delete), Modifier.size(18.dp))
                            }
                        }
                    }
                )
            }
        }
        if (draft.custom.size < RoleplayScene.MAX_CUSTOM) {
            val next = draft.copy(custom = draft.custom + newField).normalized().custom
            OutlinedTextField(
                value = newField, onValueChange = { newField = it.take(18) }, singleLine = true,
                modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
                label = { Text(stringResource(R.string.scene_custom)) },
                trailingIcon = {
                    IconButton(enabled = next.size > draft.custom.size, onClick = {
                        draft = draft.copy(custom = next)
                        newField = ""
                    }) { Icon(Icons.Outlined.Add, stringResource(R.string.common_add)) }
                }
            )
        }
    }
    if (showHistory) {
        var history by remember { mutableStateOf<List<RoleplayScene>?>(null) }
        LaunchedEffect(view.sessionId) { history = loadHistory(view.sessionId) }
        NekoDialog(onDismiss = { showHistory = false }, title = stringResource(R.string.scene_history),
            contentScrollable = true, cancelText = null) {
            if (history == null) CircularProgressIndicator(Modifier.size(24.dp))
            val items = history.orEmpty().filter { old -> old.values.keys.any { it !in draft.hidden } }
            if (history != null && items.isEmpty()) Text(stringResource(R.string.scene_empty))
            items.forEach { old ->
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    old.values.filterKeys { it !in draft.hidden }.forEach { (key, value) ->
                        Text(sceneLabel(key) + "  " + value, style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = {
                        draft = draft.copy(values = old.values.filterKeys { it !in draft.locked } +
                            draft.values.filterKeys { it in draft.locked })
                        showHistory = false
                    }) { Text(stringResource(R.string.scene_restore)) }
                }
                HorizontalDivider()
            }
        }
    }
}
