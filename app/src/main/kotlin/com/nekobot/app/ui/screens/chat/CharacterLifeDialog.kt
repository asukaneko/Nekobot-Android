package com.nekobot.app.ui.screens.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.nekobot.app.R
import com.nekobot.app.ServiceContainer
import com.nekobot.app.data.model.CharacterLife
import com.nekobot.app.data.model.LifeClock
import com.nekobot.app.data.model.LifeField
import com.nekobot.app.ui.components.NekoDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun CharacterLifeDialog(id: String, onAdvanced: (() -> Unit)? = null, dismiss: () -> Unit) {
    val repository = ServiceContainer.unified
    val scope = rememberCoroutineScope()
    var saved by remember(id) { mutableStateOf<CharacterLife?>(null) }
    var enabled by remember(id) { mutableStateOf(false) }
    var clock by remember(id) { mutableStateOf(LifeClock.REAL) }
    var hours by remember(id) { mutableIntStateOf(1) }
    var busy by remember(id) { mutableStateOf(false) }
    var error by remember(id) { mutableIntStateOf(0) }
    val manual = enabled && clock == LifeClock.MANUAL
    val changed = saved?.let { enabled != it.enabled || clock != it.clock } == true

    LaunchedEffect(id) {
        try {
            val current = requireNotNull(repository.readLife(id))
            saved = current
            enabled = current.enabled
            clock = current.clock
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            error = R.string.life_settings_failed
        }
    }

    fun save(advance: Boolean) {
        if (busy || saved == null) return
        busy = true
        error = 0
        scope.launch {
            try {
                if (changed) repository.configureLife(id, enabled, clock)
                if (advance) {
                    if (repository.advanceLife(id, hours)) (onAdvanced ?: dismiss)()
                    else {
                        error = R.string.life_failed
                        saved = repository.readLife(id)
                    }
                } else dismiss()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = if (advance) R.string.life_failed else R.string.life_settings_failed
            } finally {
                busy = false
            }
        }
    }

    NekoDialog(
        title = stringResource(R.string.life_settings),
        onDismiss = dismiss, contentScrollable = true,
        confirmText = stringResource(if (changed) R.string.common_save else R.string.common_close),
        confirmEnabled = !busy,
        onConfirm = { if (changed) save(false) else dismiss() },
        extraActionText = if (manual) stringResource(R.string.life_advance) else null,
        extraActionEnabled = !busy, onExtraAction = { save(true) }
    ) {
        if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error)
        if (saved == null) {
            if (error == 0) Text(stringResource(R.string.common_loading))
            return@NekoDialog
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .toggleable(enabled, !busy, Role.Switch) { enabled = it; error = 0 },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(stringResource(R.string.life_enable), Modifier.weight(1f))
            Switch(enabled, onCheckedChange = null, enabled = !busy)
        }
        if (!enabled) return@NekoDialog
        Column(Modifier.selectableGroup()) {
            for (mode in LifeClock.entries) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .selectable(clock == mode, !busy, Role.RadioButton) { clock = mode; error = 0 },
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(clock == mode, onClick = null, enabled = !busy)
                    Text(stringResource(when (mode) {
                        LifeClock.REAL -> R.string.life_real
                        LifeClock.STORY -> R.string.life_story
                        LifeClock.MANUAL -> R.string.life_manual
                    }))
                }
            }
        }
        Text(stringResource(when (clock) {
            LifeClock.REAL -> R.string.life_real_hint
            LifeClock.STORY -> R.string.life_story_hint
            LifeClock.MANUAL -> R.string.life_manual_hint
        }), style = MaterialTheme.typography.bodySmall)
        if (manual) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (step in listOf(1, 6, 24)) {
                    FilterChip(hours == step, onClick = { hours = step }, enabled = !busy, label = {
                        Text(if (step == 24) stringResource(R.string.life_day) else stringResource(R.string.life_hours, step))
                    })
                }
            }
        }
        Text(stringResource(if (busy && manual) R.string.life_pending else R.string.life_cost),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal fun LifeField.label() = when (this) {
    LifeField.ACTIVITY -> R.string.life_activity
    LifeField.ROUTINE -> R.string.life_routine
    LifeField.SCHEDULE -> R.string.life_schedule
    LifeField.SHORT_GOAL -> R.string.life_short
    LifeField.LONG_GOAL -> R.string.life_long
    LifeField.HOBBIES -> R.string.life_hobbies
    LifeField.RELATIONS -> R.string.life_relations
    LifeField.ANTICIPATION -> R.string.life_anticipation
    LifeField.PROMISE -> R.string.life_promise
}
