package com.nekobot.app.ui.screens.characters

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nekobot.app.R
import com.nekobot.app.ServiceContainer
import com.nekobot.app.data.local.NovelLiveModel
import com.nekobot.app.ui.screens.chat.LivePreview
import com.nekobot.app.ui.screens.chat.LivePreviewControls
import com.nekobot.app.ui.screens.chat.NovelLiveView
import com.nekobot.app.ui.screens.chat.liveImportError
import com.nekobot.app.ui.screens.chat.liveModelMimeTypes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** 预览和待保存的模型归草稿管理，角色保存成功后才替换原文件。 */
internal class CharacterLiveDraft(
    characterId: String?,
    private val scope: CoroutineScope,
    private val onError: (Int) -> Unit
) {
    private val prefs = ServiceContainer.prefs
    private val store = prefs.novelLiveModels
    private val key = characterId?.let(prefs::characterLiveKey)
    private val savedId = key?.let(store::id)
    private var staged: NovelLiveModel? = null
    private var removed = false
    var name by mutableStateOf(key?.let(store::name))
        private set
    var previewError by mutableStateOf<String?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var preview by mutableStateOf<NovelLiveModel?>(null)
        private set
    val busy get() = loading || preview != null
    val importing get() = preview?.let { it.id != savedId && it !== staged } == true

    fun open(uri: Uri? = null) {
        if (busy) return
        scope.launch {
            previewError = null
            loading = true
            try {
                preview = when {
                    uri != null -> store.import(uri)
                    staged != null -> staged
                    !removed && savedId != null -> store.load(savedId)
                    else -> null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError(liveImportError(e))
            } finally {
                loading = false
            }
        }
    }

    private fun discard(id: String) {
        ServiceContainer.applicationScope.launch { store.remove(id) }
    }

    fun dismiss(error: String? = null) {
        previewError = error
        if (importing) preview?.let { discard(it.id) }
        preview = null
    }

    fun select(model: NovelLiveModel?) {
        previewError = null
        staged?.takeUnless { it === model }?.let { discard(it.id) }
        staged = model
        removed = model == null
        name = model?.name
        preview = null
    }

    fun commit(id: String?) {
        if (!removed && staged == null) return
        val target = key ?: id?.takeIf { it.isNotBlank() }?.let(prefs::characterLiveKey)
        if (target == null) {
            onError(R.string.live_actor_error)
            return
        }
        store.bind(target, staged)?.let(::discard)
        staged = null
        removed = false
    }

    fun dispose() {
        dismiss()
        staged?.let { discard(it.id) }
        staged = null
    }
}

@Composable
internal fun CharacterLiveField(draft: CharacterLiveDraft, enabled: Boolean) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) draft.open(it)
    }
    val colors = MaterialTheme.colorScheme
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.live_actor_card_local), Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            TextButton(onClick = { picker.launch(liveModelMimeTypes()) }, enabled = enabled && !draft.busy) {
                Text(stringResource(R.string.live_actor_import))
            }
        }
        if (draft.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        draft.previewError?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = colors.error)
        }
        draft.name?.let { name ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { draft.open() }, enabled = enabled && !draft.busy,
                    modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.PlayArrow, stringResource(R.string.live_actor_preview))
                    Spacer(Modifier.width(6.dp))
                    Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { draft.select(null) }, enabled = enabled && !draft.busy) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.common_remove))
                }
            }
        }
    }
    draft.preview?.let { model ->
        var ready by remember(model) { mutableStateOf(false) }
        val preview = remember(model) { LivePreview(model) }
        Dialog(onDismissRequest = { draft.dismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.padding(16.dp).widthIn(max = 720.dp).fillMaxWidth(),
                shape = MaterialTheme.shapes.large, color = colors.surfaceContainer) {
                Column(Modifier.padding(16.dp)) {
                    Text(model.name, style = MaterialTheme.typography.titleMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f, fill = false).height(560.dp)) {
                        val wide = maxWidth > maxHeight && maxWidth >= 480.dp
                        val stage = if (wide) Modifier.align(Alignment.CenterStart).fillMaxWidth(.46f).fillMaxHeight()
                            else Modifier.fillMaxWidth().fillMaxHeight(.70f)
                        Box(stage, contentAlignment = Alignment.Center) {
                            NovelLiveView(model, Modifier.fillMaxSize(), preview.performance, { -1f }) {
                                if (it == null) ready = true else draft.dismiss(it)
                            }
                            if (!ready) CircularProgressIndicator()
                        }
                        val controls = if (wide) Modifier.align(Alignment.CenterEnd).fillMaxWidth(.52f)
                            else Modifier.align(Alignment.BottomCenter).heightIn(max = maxHeight * .30f)
                        Column(controls.verticalScroll(rememberScrollState())) {
                            LivePreviewControls(preview)
                        }
                    }
                    HorizontalDivider(color = colors.outlineVariant)
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { draft.dismiss() }) {
                            Text(stringResource(if (draft.importing) R.string.common_cancel else R.string.common_close))
                        }
                        if (draft.importing) Button(onClick = { draft.select(model) }, enabled = ready) {
                            Text(stringResource(R.string.common_apply))
                        }
                    }
                }
            }
        }
    }
}
