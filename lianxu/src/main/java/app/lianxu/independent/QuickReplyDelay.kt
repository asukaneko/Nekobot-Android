package app.lianxu.independent

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** 横拖只改变预览，松手才写入。手势取消、上下滚动、轻点精调分别处理。 */
@Composable
internal fun QuickReplyDelay(seconds: Int, enabled: Boolean, onTap: () -> Unit, commit: (Int) -> Unit) {
    val max = ReplyDelay.MAX_SECONDS
    val save by rememberUpdatedState(commit)
    var drag by remember { mutableStateOf<Float?>(null) }
    val active = drag != null
    val position = drag ?: seconds.toFloat()
    val shown = position.roundToInt()
    val snapPosition by animateFloatAsState(position, if (active) snap() else tween(160), label = "延迟吸附")
    val lift by animateFloatAsState(if (active) 1f else 0f, tween(if (active) 100 else 185), label = "延迟按住")
    val label = if (shown == 0) "立刻" else "$shown 秒"
    val shape = RoundedCornerShape(20.dp)
    val filled = if (ChatFrostDark) Color(0xFFEAF0FC) else Color(0xFF2478E6)
    val inverse = if (ChatFrostDark) Color(0xFF243450) else Color.White
    Box(Modifier.fillMaxWidth().padding(top = 16.dp).heightIn(min = 58.dp)
        .testTag("quick-delay")
        .semantics {
            contentDescription = "回复延迟"
            stateDescription = label
            progressBarRangeInfo = ProgressBarRangeInfo(shown.toFloat(), 0f..max.toFloat(), max - 1)
            if (enabled) setProgress { target ->
                val next = target.coerceIn(0f, max.toFloat()).roundToInt()
                if (next != seconds) save(next)
                next != seconds
            }
        }
        .pointerInput(enabled) {
            if (!enabled) return@pointerInput
            fun preview(x: Float) { drag = (x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f) * max }
            detectHorizontalDragGestures(
                onDragStart = { preview(it.x) },
                onHorizontalDrag = { change, _ -> preview(change.position.x) },
                onDragCancel = { drag = null },
                onDragEnd = {
                    val next = drag?.roundToInt()
                    drag = null
                    if (next != null) save(next)
                }
            )
        }
        .clickable(remember { MutableInteractionSource() }, indication = null, enabled = enabled,
            onClickLabel = "精确设置回复延迟", onClick = onTap)
        .graphicsLayer { scaleX = 1f + .018f * lift; scaleY = scaleX }
        .clip(shape).background(fogTile()).border(.5.dp, Color.White.copy(alpha = .33f), shape),
        contentAlignment = Alignment.CenterStart,
    ) {
        // 同样的排版画两次，沿进度裁剪亮色层，文字跨越边缘时也清楚。
        @Composable fun Face(color: Color, modifier: Modifier) {
            Row(modifier.clearAndSetSemantics { }.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ControlIcon("clock", color, 24.dp)
                Text("回复延迟", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = color)
                Text(label, Modifier.graphicsLayer {
                    transformOrigin = TransformOrigin(1f, .5f)
                    scaleX = 1f + .12f * lift
                    scaleY = scaleX
                }, style = MaterialTheme.typography.titleSmall, color = color)
            }
        }
        Face(Ink, Modifier.fillMaxWidth().heightIn(min = 58.dp))
        Face(inverse, Modifier.matchParentSize().drawWithContent {
            val edge = size.width * (drag ?: snapPosition).coerceIn(0f, max.toFloat()) / max
            clipRect(right = edge) {
                drawRect(filled)
                this@drawWithContent.drawContent()
                if (active) drawRoundRect(inverse.copy(alpha = .67f),
                    Offset(edge - 6.dp.toPx(), (size.height - 23.dp.toPx()) / 2f),
                    Size(3.dp.toPx(), 23.dp.toPx()), CornerRadius(2.dp.toPx()))
            }
        })
    }
}
