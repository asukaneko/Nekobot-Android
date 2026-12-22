package app.lianxu.independent

import androidx.compose.animation.core.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import kotlin.math.exp

@Composable
internal fun TypingLabel(
    modifier: Modifier,
    style: TextStyle = MaterialTheme.typography.titleSmall,
    text: String = "对方正在输入",
    maxLines: Int = 1,
) {
    val dark = Paper.luminance() < .5f
    val ink = if (dark) Muted else Color(0xFF695B4E)
    val gold = if (dark) Color(0xFFEDD6B9) else Color(0xFFBC9B70)
    val reduced = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor == 0f
    val phase = if (reduced) rememberUpdatedState(1f) else rememberInfiniteTransition(label="输入状态").animateFloat(
        initialValue=0f, targetValue=1f,
        animationSpec=infiniteRepeatable(keyframes { durationMillis=2670; 0f at 0 using LinearEasing; 1f at 2130 }),
        label="文字柔光"
    )
    val colors = remember(ink,gold) {
        (0..16).map { i ->
            val x = (i - 8) / 2.6
            lerp(ink,gold,(.87 * exp(-x*x/2)).toFloat())
        }
    }
    val currentColors = rememberUpdatedState(colors)
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(text, modifier = modifier.drawWithCache {
        val glyphs = layout
        if (glyphs == null || size.isEmpty() || reduced) return@drawWithCache onDrawWithContent { drawContent() }
        // Rasterize the moving ink into the measured glyph bounds. The window only composites a bitmap.
        val image = ImageBitmap(kotlin.math.ceil(size.width).toInt(), kotlin.math.ceil(size.height).toInt())
        val canvas = Canvas(image)
        val software = CanvasDrawScope()
        val radius = size.width * .38f
        onDrawWithContent {
            val progress = phase.value
            if (progress <= 0f || progress >= 1f) {
                drawContent()
            } else {
                val center = progress * (size.width + 2 * radius) - radius
                val brush = Brush.horizontalGradient(currentColors.value, center - radius, center + radius)
                software.draw(this, layoutDirection, canvas, size) {
                    drawRect(Color.Transparent, blendMode = BlendMode.Clear)
                    drawText(glyphs, brush)
                }
                drawImage(image)
            }
        }
    }, style=style.copy(color=ink),maxLines=maxLines,overflow=TextOverflow.Ellipsis,onTextLayout={layout=it})
}
