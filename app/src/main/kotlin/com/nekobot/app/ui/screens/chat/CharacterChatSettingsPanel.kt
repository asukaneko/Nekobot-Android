package com.nekobot.app.ui.screens.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.nekobot.app.R
import com.nekobot.app.ServiceContainer
import com.nekobot.app.data.model.Session
import com.nekobot.app.data.model.UpdateSessionRequest
import com.nekobot.app.data.repository.Resource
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

private enum class CharacterEditor { PERSONA, STATE, DELAY, STYLE, OUTLINE, TTS, INTERVAL }

@Composable
internal fun CharacterChatSettingsPanel(
    session: Session,
    enabled: Boolean,
    onSave: (UpdateSessionRequest) -> Unit
) {
    var editor by remember(session.id) { mutableStateOf<CharacterEditor?>(null) }
    val delayAvailable = session.canConfigureDelay(ServiceContainer.prefs.isLocalMode)
    val seconds = normalizeDelayReplySeconds(session.delayReplyDelaySeconds)
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.43f)
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp)) {
            Row {
                SettingsLink(stringResource(R.string.sessions_detail_user_persona), enabled, Icons.Filled.AccountCircle) {
                    editor = CharacterEditor.PERSONA
                }
                SettingsLink(stringResource(R.string.sessions_detail_runtime_state), true, Icons.Filled.FavoriteBorder) {
                    editor = CharacterEditor.STATE
                }
            }
            Row {
                if (delayAvailable) {
                    SettingsToggle(R.string.sessions_detail_delay_reply, session.delayReplyEnabled == true, enabled) {
                        onSave(UpdateSessionRequest(delayReplyEnabled = it, delayReplyDelaySeconds = seconds))
                    }
                }
                SettingsToggle(R.string.chat_plot_mode, session.plotMode == true, enabled) {
                    onSave(plotModeUpdate(it))
                }
            }
            Row {
                SettingsToggle(R.string.chat_character_tts, session.ttsOn, enabled) {
                    onSave(UpdateSessionRequest(ttsConfig = session.ttsSettings(enabled = it)))
                }
                SettingsToggle(R.string.chat_character_proactive, session.proactiveOn, enabled) {
                    onSave(UpdateSessionRequest(proactiveChat = session.proactiveSettings(enabled = it)))
                }
            }
            if (delayAvailable && session.delayReplyEnabled == true) {
                Row {
                    SettingsLink(stringResource(R.string.sessions_detail_delay_reply_seconds, seconds), enabled) {
                        editor = CharacterEditor.DELAY
                    }
                }
            }
            if (session.plotMode == true) {
                Row {
                    SettingsToggle(R.string.chat_plot_realtime_sync, session.plotRealTimeSync == true, enabled) {
                        onSave(UpdateSessionRequest(plotRealTimeSync = it))
                    }
                }
                Row {
                    SettingsLink(stringResource(R.string.sessions_detail_reply_style), enabled) { editor = CharacterEditor.STYLE }
                    SettingsLink(stringResource(R.string.sessions_detail_plot_outline), enabled) { editor = CharacterEditor.OUTLINE }
                }
            }
            if (session.ttsOn || session.proactiveOn) {
                Row {
                    if (session.ttsOn) {
                        SettingsLink(stringResource(R.string.chat_character_voice_options), enabled) { editor = CharacterEditor.TTS }
                    }
                    if (session.proactiveOn) {
                        SettingsLink(stringResource(R.string.chat_character_interval), enabled) { editor = CharacterEditor.INTERVAL }
                    }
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
        CharacterEditor.PERSONA -> UserPersonaEditorDialog(session.userPersona.orEmpty(),
            { save(UpdateSessionRequest(userPersona = it)) }, dismiss)
        CharacterEditor.STYLE -> PlotStylePickerDialog(session.plotChoiceStyle.orEmpty(),
            { save(UpdateSessionRequest(plotChoiceStyle = it)) }, dismiss)
        CharacterEditor.OUTLINE -> PlotOutlineEditorDialog(session.plotOutline.orEmpty(),
            { save(UpdateSessionRequest(plotOutline = it)) }, dismiss)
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
private fun RowScope.SettingsToggle(label: Int, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.weight(1f).heightIn(min = 48.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
        Switch(checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun RowScope.SettingsLink(
    label: String, enabled: Boolean, icon: ImageVector? = null, onClick: () -> Unit
) {
    Row(
        Modifier.weight(1f).heightIn(min = 48.dp).clickable(enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        if (icon != null) Icon(icon, null, Modifier.size(18.dp), tint = color)
        Text(label,
            Modifier.weight(1f), color = color, style = MaterialTheme.typography.labelLarge)
        Text("›", color = color, style = MaterialTheme.typography.titleLarge)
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
