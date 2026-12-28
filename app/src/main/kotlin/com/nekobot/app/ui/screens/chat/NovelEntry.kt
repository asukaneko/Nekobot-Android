package com.nekobot.app.ui.screens.chat

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SwipeLeft
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.nekobot.app.R
import kotlin.math.abs

// 子项优先处理候选气泡、横向代码和选区。确认横向意图后再拦截点击。
internal fun Modifier.novelSwipe(enabled: Boolean, label: String, onOpen: () -> Unit): Modifier {
    if (!enabled) return this
    return semantics { customActions = listOf(CustomAccessibilityAction(label) { onOpen(); true }) }
        .pointerInput(Unit) {
            val threshold = 80.dp.toPx()
            awaitEachGesture {
                val start = awaitFirstDown(requireUnconsumed = false)
                var dragging = false
                while (true) {
                    val change = awaitPointerEvent().changes.singleOrNull() ?: break
                    if (change.id != start.id || change.isConsumed) break
                    val delta = change.position - start.position
                    if (!change.pressed) {
                        if (dragging && -delta.x >= threshold && -delta.x > abs(delta.y) * 2) onOpen()
                        break
                    }
                    if (!dragging && delta.getDistance() > viewConfiguration.touchSlop) {
                        if (abs(delta.x) <= abs(delta.y) * 2) break
                        dragging = true
                    }
                    if (dragging) change.consume()
                }
            }
        }
}

@Composable
internal fun NovelTutorial(modifier: Modifier, dismiss: () -> Unit) {
    Surface(modifier.padding(16.dp).widthIn(max = 480.dp), shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.inverseSurface, shadowElevation = 4.dp) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.SwipeLeft, null)
            Text(stringResource(R.string.novel_tutorial), Modifier.weight(1f).padding(horizontal = 12.dp),
                style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = dismiss) {
                Text(stringResource(R.string.common_ok), color = MaterialTheme.colorScheme.inversePrimary)
            }
        }
    }
}
