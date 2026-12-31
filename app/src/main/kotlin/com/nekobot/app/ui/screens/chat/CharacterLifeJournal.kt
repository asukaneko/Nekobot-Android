package com.nekobot.app.ui.screens.chat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nekobot.app.R
import com.nekobot.app.ServiceContainer
import com.nekobot.app.data.model.LifeClock
import com.nekobot.app.data.model.LifeField
import com.nekobot.app.data.model.LifeJournal
import com.nekobot.app.data.model.LifeJournalEntry
import com.nekobot.app.data.model.Session
import com.nekobot.app.data.repository.Resource
import com.nekobot.app.ui.components.CharacterAvatarPhoto
import com.nekobot.app.ui.components.NekoIconAction
import kotlinx.coroutines.CancellationException
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
internal fun CharacterLifeJournal(session: Session, enabled: Boolean, dismiss: () -> Unit) {
    val id = requireNotNull(session.id)
    val characterId = requireNotNull(session.characterId)
    val repository = ServiceContainer.unified
    var retry by remember { mutableIntStateOf(0) }
    var settings by remember { mutableStateOf(false) }
    var profile by rememberSaveable(id) { mutableStateOf(false) }
    val timeline = rememberLazyListState()
    val details = rememberLazyListState()
    val data by produceState<Resource<LifeJournal>>(Resource.Loading, id, characterId, retry) {
        value = Resource.Loading
        try {
            repository.observeLifeJournal(id, characterId).collect {
                value = Resource.Success(requireNotNull(it))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            value = Resource.Error(ServiceContainer.getString(R.string.life_unavailable))
        }
    }

    CharacterDetailPage(stringResource(R.string.life_journal), dismiss, actions = {
        NekoIconAction(Icons.Outlined.Tune, stringResource(R.string.life_settings), enabled = enabled) {
            settings = true
        }
    }) {
        when (val result = data) {
            Resource.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(32.dp))
            }
            is Resource.Error -> Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                Text(result.message)
                TextButton(onClick = { retry++ }) { Text(stringResource(R.string.common_retry)) }
            }
            is Resource.Success -> {
                val journal = result.data
                val entries = journal.entries
                val locale = LocalConfiguration.current.locales[0]
                val dateFormat = remember(locale) {
                    val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "yMMMdEEE")
                    DateTimeFormatter.ofPattern(pattern, locale)
                }
                // 日期为记录日，手动时长和剧情时间保留各自的时间标记。
                val days = remember(entries, dateFormat) {
                    entries.map { entry ->
                        runCatching { LocalDate.parse(entry.recordedAt.take(10)).format(dateFormat) }.getOrNull()
                    }
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    state = if (profile) details else timeline,
                    contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 32.dp)
                ) {
                    item("identity") {
                        JournalIdentity(session, journal, enabled) { settings = true }
                    }
                    item("tabs") {
                        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                            JournalTab(R.string.life_timeline, !profile) { profile = false }
                            JournalTab(R.string.life_profile, profile) { profile = true }
                        }
                    }
                    if (if (profile) journal.fields.isEmpty() else entries.isEmpty()) {
                        item("empty") { JournalEmpty(journal, profile, enabled) { settings = true } }
                    } else if (profile) {
                        items(journal.fields.keys.toList(), key = { it.key }) { field ->
                            Column(Modifier.fillMaxWidth().padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(stringResource(field.label()), style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(journal.fields.getValue(field), style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    } else {
                        itemsIndexed(entries, key = { _, entry -> "entry-${entry.id}" }) { index, entry ->
                            if (index == 0 || days[index] != days[index - 1]) {
                                days[index]?.let { day ->
                                    Text(day, Modifier.padding(top = 24.dp, bottom = 16.dp),
                                        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
                                }
                            }
                            JournalMoment(entry, index == 0, index < entries.lastIndex && days[index] == days[index + 1])
                        }
                    }
                }
            }
        }
        if (settings) {
            CharacterLifeDialog(id, onAdvanced = {
                profile = false
                settings = false
                timeline.requestScrollToItem(0)
            }) { settings = false }
        }
    }
}

@Composable
private fun JournalIdentity(session: Session, journal: LifeJournal, enabled: Boolean, configure: () -> Unit) {
    val name = session.characterName?.takeIf { it.isNotBlank() } ?: session.name.orEmpty()
    val mode = when {
        !journal.enabled -> R.string.life_paused
        journal.clock == LifeClock.REAL -> R.string.life_real
        journal.clock == LifeClock.STORY -> R.string.life_story
        else -> R.string.life_manual
    }
    val manual = journal.enabled && journal.clock == LifeClock.MANUAL && journal.entries.isNotEmpty()
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp).clip(RoundedCornerShape(16.dp))
            .background(colors.onSurface.copy(alpha = 0.045f)).padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CharacterAvatarPhoto(session.characterAvatar, session.portrait, name,
            Modifier.size(48.dp).clip(CircleShape).background(colors.primary.copy(alpha = 0.12f)))
        Column(Modifier.weight(1f).padding(start = 16.dp, top = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(mode), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (manual) {
            TextButton(onClick = configure, enabled = enabled, modifier = Modifier.padding(end = 8.dp)) {
                Text(stringResource(R.string.life_advance))
            }
        } else {
            JournalLandscape(Modifier.width(104.dp).height(72.dp).align(Alignment.Bottom))
        }
    }
}

/** 用主题色绘制小幅日景，留出左边的文字区域。 */
@Composable
private fun JournalLandscape(modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawCircle(colors.primary.copy(alpha = 0.65f), w * .105f, Offset(.64f * w, .38f * h))
        drawPath(Path().apply {
            moveTo(0f, h)
            cubicTo(.35f * w, .82f * h, .5f * w, .42f * h, w, .59f * h)
            lineTo(w, h)
            close()
        }, colors.primary.copy(alpha = .14f))
        drawPath(Path().apply {
            moveTo(.2f * w, h)
            cubicTo(.4f * w, .77f * h, .66f * w, .87f * h, w, .46f * h)
            lineTo(w, h)
            close()
        }, colors.primary.copy(alpha = .25f))
        for ((x, y) in listOf(.26f to .36f, .41f to .24f)) {
            drawPath(Path().apply {
                moveTo((x - .05f) * w, y * h)
                quadraticTo(x * w, y * h, (x + .01f) * w, (y + .05f) * h)
                quadraticTo((x + .02f) * w, (y - .01f) * h, (x + .06f) * w, (y - .02f) * h)
            }, colors.onSurfaceVariant.copy(alpha = .55f), style = Stroke(1.3.dp.toPx(), cap = StrokeCap.Round))
        }
    }
}

@Composable
private fun JournalTab(label: Int, selected: Boolean, onSelect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.heightIn(min = 48.dp).selectable(selected, role = Role.Tab, onClick = onSelect)
            .drawBehind {
                if (selected) {
                    val y = size.height - 1.dp.toPx()
                    drawLine(colors.primary, Offset(0f, y), Offset(size.width, y), 2.dp.toPx())
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Text(stringResource(label), style = MaterialTheme.typography.titleMedium,
            color = if (selected) colors.onSurface else colors.onSurfaceVariant,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
    }
}

@Composable
private fun JournalMoment(entry: LifeJournalEntry, latest: Boolean, connected: Boolean) {
    val colors = MaterialTheme.colorScheme
    val stamp = entry.stamp
    val time = when {
        stamp.matches(Regex("""\d{4}-\d\d-\d\d \d\d:\d\d""")) -> stamp.takeLast(5)
        stamp.matches(Regex("""\+\d+h""")) -> stringResource(R.string.life_elapsed, stamp.drop(1).dropLast(1))
        stamp.matches(Regex("""#\d+""")) -> stringResource(R.string.life_turn, stamp.drop(1))
        stamp.isNotBlank() -> stamp
        else -> entry.recordedAt.substringAfter("T", "").take(5)
    }
    Column(
        Modifier.fillMaxWidth().drawBehind {
            val center = Offset(6.dp.toPx(), 10.dp.toPx())
            if (connected) drawLine(colors.onSurface.copy(alpha = .12f), center,
                Offset(center.x, size.height + center.y), 1.dp.toPx())
            drawCircle(colors.surface, 6.dp.toPx(), center)
            if (latest) drawCircle(colors.primary.copy(alpha = .18f), 6.dp.toPx(), center)
            drawCircle(if (latest) colors.primary else colors.onSurfaceVariant.copy(alpha = .5f), 3.dp.toPx(), center)
        }.padding(start = 24.dp, bottom = if (connected) 24.dp else 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (time.isNotEmpty()) Text(time, style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            color = colors.onSurfaceVariant)
        if (entry.activity.isNotBlank()) Text(entry.activity, style = MaterialTheme.typography.titleMedium)
        Text(entry.body, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface.copy(alpha = .82f))
    }
}

@Composable
private fun JournalEmpty(journal: LifeJournal, profile: Boolean, enabled: Boolean, configure: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 56.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Outlined.AutoStories, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stringResource(if (profile) R.string.life_empty_profile else R.string.life_empty),
            style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (!journal.enabled || journal.clock == LifeClock.MANUAL) {
            TextButton(onClick = configure, enabled = enabled) {
                Text(stringResource(if (journal.enabled) R.string.life_advance else R.string.life_settings))
            }
        } else {
            Text(stringResource(if (journal.clock == LifeClock.STORY) R.string.life_empty_story else R.string.life_empty_real),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
