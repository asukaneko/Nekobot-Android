package com.nekobot.app.ui.screens.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.nekobot.app.R
import com.nekobot.app.ServiceContainer
import com.nekobot.app.data.model.Session
import com.nekobot.app.data.model.UpdateSessionRequest
import com.nekobot.app.data.repository.Resource
import com.nekobot.app.ui.components.NekoDetailTopBar
import com.nekobot.app.ui.components.NekoDialog
import com.nekobot.app.ui.screens.sessions.CharacterRuntimeState
import com.nekobot.app.ui.screens.sessions.PlotOutlineEditorDialog
import com.nekobot.app.ui.screens.sessions.PlotStylePickerDialog
import com.nekobot.app.ui.screens.sessions.ProactiveIntervalSelector
import com.nekobot.app.ui.screens.sessions.TtsModelSelector
import com.nekobot.app.ui.screens.sessions.TtsVoiceSelector
import com.nekobot.app.ui.screens.sessions.UserPersonaEditorDialog
import kotlinx.coroutines.CancellationException
import kotlin.math.roundToInt

private enum class CharacterEditor { PERSONA, STATE, LIFE, LIFE_SETTINGS, DELAY, STYLE, OUTLINE, TTS, INTERVAL }

@Composable
internal fun CharacterChatSettingsPanel(
    session: Session,
    enabled: Boolean,
    onSave: (UpdateSessionRequest) -> Unit
) {
    var editor by remember(session.id) { mutableStateOf<CharacterEditor?>(null) }
    val local = ServiceContainer.prefs.isLocalMode
    val canReadLife = local && !session.characterId.isNullOrBlank() && session.archived != true &&
        !com.nekobot.app.data.local.TemporarySession.isTemporary(session)
    val seconds = normalizeDelayReplySeconds(session.delayReplyDelaySeconds)
    var settings by remember(session.id) { mutableStateOf(false) }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CharacterShortcut(R.string.life_shortcut_persona, Icons.Outlined.PersonOutline, enabled) {
            editor = CharacterEditor.PERSONA
        }
        CharacterShortcut(R.string.life_shortcut_state, Icons.Outlined.FavoriteBorder) {
            editor = CharacterEditor.STATE
        }
        if (canReadLife) {
            CharacterShortcut(R.string.life_journal, Icons.Outlined.AutoStories) {
                editor = CharacterEditor.LIFE
            }
        }
        CharacterShortcut(R.string.life_shortcut_settings, Icons.Outlined.Tune) { settings = true }
    }

    if (settings) {
        CharacterDetailPage(stringResource(R.string.life_shortcut_settings), { settings = false }) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)
            ) {
                if (canReadLife) {
                    SettingsLink(stringResource(R.string.life_settings), enabled, Icons.Outlined.AutoStories) {
                        editor = CharacterEditor.LIFE_SETTINGS
                    }
                    SettingsDivider()
                }
                if (session.canConfigureDelay(local)) {
                    SettingsToggle(R.string.sessions_detail_delay_reply, Icons.Outlined.Timer,
                        session.delayReplyEnabled == true, enabled) {
                        onSave(UpdateSessionRequest(delayReplyEnabled = it, delayReplyDelaySeconds = seconds))
                    }
                    if (session.delayReplyEnabled == true) {
                        SettingsLink(stringResource(R.string.sessions_detail_delay_reply_seconds, seconds), enabled) {
                            editor = CharacterEditor.DELAY
                        }
                    }
                    SettingsDivider()
                }
                SettingsToggle(R.string.chat_plot_mode, Icons.Outlined.Movie, session.plotMode == true, enabled) {
                    onSave(plotModeUpdate(it))
                }
                if (session.plotMode == true) {
                    SettingsToggle(R.string.chat_plot_realtime_sync, null, session.plotRealTimeSync == true, enabled) {
                        onSave(UpdateSessionRequest(plotRealTimeSync = it))
                    }
                    SettingsLink(stringResource(R.string.sessions_detail_reply_style), enabled) { editor = CharacterEditor.STYLE }
                    SettingsLink(stringResource(R.string.sessions_detail_plot_outline), enabled) { editor = CharacterEditor.OUTLINE }
                }
                SettingsDivider()
                SettingsToggle(R.string.chat_character_tts, Icons.Outlined.RecordVoiceOver, session.ttsOn, enabled) {
                    onSave(UpdateSessionRequest(ttsConfig = session.ttsSettings(enabled = it)))
                }
                if (session.ttsOn) {
                    SettingsLink(stringResource(R.string.chat_character_voice_options), enabled) { editor = CharacterEditor.TTS }
                }
                SettingsDivider()
                SettingsToggle(R.string.chat_character_proactive, Icons.Outlined.ChatBubbleOutline, session.proactiveOn, enabled) {
                    onSave(UpdateSessionRequest(proactiveChat = session.proactiveSettings(enabled = it)))
                }
                if (session.proactiveOn) {
                    SettingsLink(stringResource(R.string.chat_character_interval), enabled) { editor = CharacterEditor.INTERVAL }
                }
            }
        }
    }

    val dismiss = { editor = null }
    val save = { change: UpdateSessionRequest ->
        onSave(change)
        dismiss()
    }
    when (editor) {
        CharacterEditor.PERSONA -> UserPersonaEditorDialog(
            session, session.userPersona.orEmpty(), session.personaMacros,
            { text, values -> save(UpdateSessionRequest(userPersona = text, personaMacros = values)) }, dismiss
        )
        CharacterEditor.STYLE -> PlotStylePickerDialog(session.plotChoiceStyle.orEmpty(),
            { save(UpdateSessionRequest(plotChoiceStyle = it)) }, dismiss)
        CharacterEditor.OUTLINE -> PlotOutlineEditorDialog(session.plotOutline.orEmpty(),
            { save(UpdateSessionRequest(plotOutline = it)) }, dismiss)
        CharacterEditor.LIFE -> if (canReadLife) CharacterLifeJournal(session, enabled, dismiss)
        CharacterEditor.LIFE_SETTINGS -> if (canReadLife) CharacterLifeDialog(
            requireNotNull(session.id), onAdvanced = { editor = CharacterEditor.LIFE }, dismiss = dismiss
        )
        CharacterEditor.STATE -> RuntimeStateDialog(requireNotNull(session.id), dismiss)
        CharacterEditor.DELAY -> {
            var value by remember { mutableIntStateOf(seconds) }
            NekoDialog(
                title = stringResource(R.string.chat_character_wait),
                onDismiss = dismiss, onCancel = dismiss,
                onConfirm = { save(UpdateSessionRequest(delayReplyDelaySeconds = value)) }
            ) {
                Text(stringResource(R.string.sessions_detail_delay_reply_seconds, value))
                Slider(
                    value = value.toFloat(),
                    onValueChange = { value = it.roundToInt() },
                    valueRange = MIN_DELAY_REPLY_SECONDS.toFloat()..MAX_DELAY_REPLY_SECONDS.toFloat(),
                    steps = MAX_DELAY_REPLY_SECONDS - MIN_DELAY_REPLY_SECONDS - 1
                )
            }
        }
        CharacterEditor.INTERVAL -> {
            var minutes by remember { mutableIntStateOf(session.proactiveMinutes) }
            NekoDialog(
                title = stringResource(R.string.chat_character_interval),
                onDismiss = dismiss, onCancel = dismiss,
                contentScrollable = true,
                onConfirm = { save(UpdateSessionRequest(proactiveChat = session.proactiveSettings(minutes = minutes))) }
            ) {
                ProactiveIntervalSelector(minutes) { minutes = it }
            }
        }
        CharacterEditor.TTS -> VoiceSettingsDialog(session, save, dismiss)
        null -> Unit
    }
}

@Composable
private fun RowScope.CharacterShortcut(label: Int, icon: ImageVector, enabled: Boolean = true, onClick: () -> Unit) {
    Column(
        Modifier.weight(1f)
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (enabled) 0.54f else 0.26f))
            .clickable(enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
        Icon(icon, null, Modifier.size(22.dp), tint = if (enabled) MaterialTheme.colorScheme.primary else color)
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = color,
            textAlign = TextAlign.Center)
    }
}

@Composable
internal fun CharacterDetailPage(
    title: String,
    dismiss: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        val lightSurface = MaterialTheme.colorScheme.surface.luminance() > 0.5f
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { window ->
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = lightSurface
                    isAppearanceLightNavigationBars = lightSurface
                }
            }
        }
        CompositionLocalProvider(LocalContext provides context, LocalConfiguration provides configuration) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                androidx.compose.foundation.layout.Box(Modifier.safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
                    Column(Modifier.widthIn(max = 680.dp).fillMaxSize()) {
                        NekoDetailTopBar(title, dismiss, actions = actions)
                        content()
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(Modifier.padding(start = 40.dp, top = 8.dp, bottom = 8.dp),
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f))
}

@Composable
private fun RowScope.SettingTitle(label: String, icon: ImageVector?, enabled: Boolean) {
    if (icon != null) {
        Icon(icon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Text(label, Modifier.weight(1f).padding(start = if (icon == null) 40.dp else 16.dp, end = 8.dp),
        style = if (icon == null) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium,
        color = if (enabled && icon != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SettingsToggle(label: Int, icon: ImageVector?, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SettingTitle(stringResource(label), icon, enabled)
        Switch(checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun SettingsLink(label: String, enabled: Boolean, icon: ImageVector? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SettingTitle(label, icon, enabled)
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun RuntimeStateDialog(sessionId: String, dismiss: () -> Unit) {
    NekoDialog(
        title = stringResource(R.string.sessions_detail_runtime_state),
        onDismiss = dismiss, confirmText = stringResource(R.string.common_close), cancelText = null, contentScrollable = true
    ) {
        SettingsData(load = { ServiceContainer.unified.getSessionWithRuntimeState(sessionId) }) { session ->
            val snapshot = session.characterRuntimeSnapshot?.takeIf { it.isJsonObject }?.asJsonObject
            if (snapshot == null || snapshot.size() == 0) Text(stringResource(R.string.state_history_empty_title))
            else CharacterRuntimeState(snapshot)
        }
    }
}

@Composable
internal fun VoiceSettingsDialog(session: Session, save: (UpdateSessionRequest) -> Unit, dismiss: () -> Unit) {
    var modelId by remember { mutableStateOf(session.voiceModelId) }
    var voice by remember { mutableStateOf(session.voiceName) }
    var speed by remember {
        mutableStateOf(runCatching { session.ttsConfig?.asJsonObject?.get("speed")?.asFloat }.getOrNull()
            ?.takeIf { it.isFinite() && it > 0 } ?: 1f)
    }
    var speedChanged by remember { mutableStateOf(false) }
    NekoDialog(
        title = stringResource(R.string.chat_character_voice_options),
        onDismiss = dismiss, onCancel = dismiss, contentScrollable = true,
        onConfirm = {
            val config = session.ttsSettings(modelId = modelId, voice = voice)
            if (speedChanged) config.addProperty("speed", speed)
            save(UpdateSessionRequest(ttsConfig = config))
        }
    ) {
        SettingsData(load = { ServiceContainer.unified.sessionTtsModels() }) { models ->
            Text(stringResource(R.string.sessions_detail_tts_model))
            TtsModelSelector(modelId, models) {
                if (modelId != it) voice = ""
                modelId = it
            }
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.sessions_detail_voice))
            TtsVoiceSelector(voice, models.firstOrNull { it.id == modelId }?.provider.orEmpty()) { voice = it }
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.aimodel_editor_tts_speed) + "  ${(speed * 100).roundToInt()}%")
            Slider(speed, {
                speed = (it * 20).roundToInt() / 20f
                speedChanged = true
            }, valueRange = .5f..2f, steps = 29)
        }
    }
}

/** 仅在打开对应弹窗时加载，关闭时取消请求。 */
@Composable
private fun <T> SettingsData(load: suspend () -> Resource<T>, content: @Composable (T) -> Unit) {
    val result by produceState<Resource<T>>(Resource.Loading) {
        value = try {
            load()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Resource.Error(e.message ?: ServiceContainer.getString(R.string.common_unknown_error))
        }
    }
    when (val data = result) {
        Resource.Loading -> Text(stringResource(R.string.common_loading))
        is Resource.Error -> Text(data.message, color = MaterialTheme.colorScheme.error)
        is Resource.Success -> content(data.data)
    }
}
