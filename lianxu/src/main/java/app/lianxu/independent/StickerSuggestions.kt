package app.lianxu.independent

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

internal object StickerSuggestions {
    const val MAX_QUERY_CHARS = 8
    const val MAX_RESULTS = 12

    fun query(draft: String): String? {
        val trimmed = draft.trim()
        if (trimmed.isEmpty() || '\n' in trimmed || '\r' in trimmed) return null
        if (trimmed.codePointCount(0, trimmed.length) > MAX_QUERY_CHARS) return null
        return trimmed
    }

    fun shouldShow(
        draft: String,
        dismissedQuery: String?,
        trayOpen: Boolean,
        toolsOpen: Boolean,
        selecting: Boolean,
        hasAttachment: Boolean,
        importingImage: Boolean,
        sendBlocked: Boolean,
        inputAvailable: Boolean,
        menuOpen: Boolean,
    ): Boolean {
        if (trayOpen || toolsOpen || selecting || hasAttachment || importingImage || sendBlocked || !inputAvailable || menuOpen) {
            return false
        }
        val active = query(draft) ?: return false
        return active != dismissedQuery
    }

    fun match(draft: String, stickers: List<StickerEntry>, limit: Int = MAX_RESULTS): List<StickerEntry> {
        if (limit <= 0 || stickers.isEmpty()) return emptyList()
        val active = query(draft) ?: return emptyList()
        val needle = active.lowercase(Locale.ROOT)
        return stickers.mapNotNull { entry ->
            val label = entry.label.trim()
            if (label.isEmpty()) return@mapNotNull null
            val normalized = label.lowercase(Locale.ROOT)
            val tier = when {
                normalized == needle -> 0
                normalized.startsWith(needle) -> 1
                needle in normalized -> 2
                else -> return@mapNotNull null
            }
            tier to entry
        }.sortedBy { it.first }.take(limit).map { it.second }
    }
}

@Composable
internal fun StickerSuggestionBar(
    store: Store,
    items: List<StickerEntry>,
    onSelect: (StickerEntry) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val reduced = rememberReducedMotion()
    val dark = Paper.luminance() < .5f
    val barShape = RoundedCornerShape(16.dp)
    val tileShape = RoundedCornerShape(12.dp)
    val barSurface = if (dark) MaterialTheme.colorScheme.surfaceContainerHigh else Paper
    val tileSurface = if (dark) MaterialTheme.colorScheme.surfaceContainer else Chrome
    val dismissColor = Muted

    AnimatedVisibility(
        visible = items.isNotEmpty(),
        modifier = modifier,
        enter = fadeIn(if (reduced) snap() else tween(140)) + slideInVertically(if (reduced) snap() else tween(160)) { it / 3 },
        exit = fadeOut(if (reduced) snap() else tween(100)) + slideOutVertically(if (reduced) snap() else tween(120)) { it / 3 },
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .shadow(if (dark) 8.dp else 6.dp, barShape)
                .background(barSurface, barShape)
                .border(.5.dp, Line, barShape)
                .padding(start = 8.dp, top = 7.dp, end = 6.dp, bottom = 7.dp)
                .testTag("sticker-suggestion-bar"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LazyRow(
                Modifier.weight(1f).testTag("sticker-suggestion-list"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(items, key = { it.id }) { entry ->
                    Column(
                        Modifier
                            .width(64.dp)
                            .clip(tileShape)
                            .clickable(role = Role.Button, onClick = { onSelect(entry) })
                            .testTag("sticker-suggest-${entry.id}")
                            .semantics { contentDescription = "发送表情：${entry.label}" },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Box(Modifier.size(56.dp).clip(tileShape).background(tileSurface)) {
                            StickerArt(store, entry.hash, entry.label, Modifier.fillMaxSize().padding(4.dp))
                            if (entry.info.frames > 1) {
                                Text(
                                    "GIF",
                                    Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(3.dp)
                                        .background(Color.Black.copy(alpha = .60f), RoundedCornerShape(4.dp))
                                        .padding(horizontal = 3.dp),
                                    color = Color.White,
                                    fontSize = 9.sp,
                                    lineHeight = 12.sp,
                                )
                            }
                        }
                        Text(
                            entry.label.trim(),
                            Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                            color = Muted,
                            fontSize = 10.5.sp,
                            lineHeight = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            Box(Modifier.width(.5.dp).height(38.dp).background(Line))
            Box(
                Modifier
                    .size(width = 32.dp, height = 44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button, onClick = onDismiss)
                    .testTag("sticker-suggestion-dismiss")
                    .semantics { contentDescription = "收起表情联想" },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(12.dp)) {
                    val stroke = 1.6.dp.toPx()
                    drawLine(dismissColor, Offset(0f, 0f), Offset(size.width, size.height), strokeWidth = stroke, cap = StrokeCap.Round)
                    drawLine(dismissColor, Offset(size.width, 0f), Offset(0f, size.height), strokeWidth = stroke, cap = StrokeCap.Round)
                }
            }
        }
    }
}
