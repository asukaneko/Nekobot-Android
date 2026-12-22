package app.lianxu.independent

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

private const val AMP = 1.45f
private const val TAU = 6.2831855f
private val still = mutableFloatStateOf(.28f)

@Composable internal fun weatherPhase(animate: Boolean): State<Float> {
    if (!animate) return still
    val resolver = LocalContext.current.contentResolver
    fun allowed() = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    var enabled by remember(resolver) { mutableStateOf(allowed()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { enabled = allowed() }
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        enabled = allowed()
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    if (!enabled) return still
    return cyclingWeatherPhase()
}

@Composable internal fun cyclingWeatherPhase(): State<Float> {
    // One full icon turn per 24 s. Two wash cycles use the same clock.
    return rememberInfiniteTransition(label = "weather").animateFloat(0f, 1f,
        infiniteRepeatable(tween(24_000, easing = LinearEasing), RepeatMode.Restart), label = "weather phase")
}

internal fun Modifier.weatherWash(sky: MoodSky, paper: Color, phase: State<Float>) = drawWithCache {
    if (size.isEmpty()) return@drawWithCache onDrawBehind {}
    val w = size.width
    val h = size.height
    val dark = paper.luminance() < .3f
    val opacity = if (dark) .24f else .86f
    val radius = w * .76f
    fun wash(color: Color) = Brush.radialGradient(listOf(color.copy(alpha = opacity), color.copy(alpha = 0f)), Offset.Zero, radius)
    val washes = arrayOf(wash(sky.a), wash(sky.b), wash(sky.c))
    val top = Brush.verticalGradient(0f to paper, .28f to paper.copy(alpha = .72f),
        .62f to paper.copy(alpha = .24f), 1f to paper.copy(alpha = 0f), endY = h * .36f)
    val bottom = Brush.verticalGradient(listOf(paper.copy(alpha = 0f), paper), startY = h * .48f)
    val cloudRadius = 84.dp.toPx()
    val cloud = Brush.radialGradient(listOf(Color.White.copy(alpha = AMP * if (dark) .09f else .42f), Color.Transparent), Offset.Zero, cloudRadius)
    val beam = Brush.verticalGradient(listOf(Color(0xFFFFF5DC).copy(alpha = AMP * if (dark) .05f else .16f), Color.Transparent), endY = h * .9f)
    val ray = Path().apply {
        moveTo(-16.dp.toPx(), 0f); lineTo(22.dp.toPx(), 0f)
        lineTo(-28.dp.toPx(), h * .9f); lineTo(-64.dp.toPx(), h * .9f); close()
    }
    val rain = if (dark) Color(0xFFBACED6) else Color(0xFF6C7E86)
    val ripple = Stroke(1.dp.toPx())
    onDrawBehind {
        val p = phase.value
        val angle = TAU * p
        val dx = sin(2 * angle) * 20.dp.toPx()
        val dy = cos(2 * angle) * 10.dp.toPx()
        fun pigment(i: Int, x: Float, y: Float) {
            translate(x, y) { drawCircle(washes[i], radius, Offset.Zero) }
        }
        pigment(0, w * sky.x + dx, h * .36f + dy)
        pigment(1, w * .85f - dx, h * .30f - dy)
        pigment(2, w * .50f + dx * .5f, h * .58f - dy)
        when (sky) {
            MoodSky.HAPPY -> {
                repeat(2) { i -> translate(w * (.68f + .18f * i) + sin(angle + i) * 10.dp.toPx()) { drawPath(ray, beam) } }
                repeat(9) { i ->
                    val x = ((p + i * .137f) % 1f) * (w + 20.dp.toPx()) - 10.dp.toPx()
                    val y = h * (.15f + (i * .213f % .55f)) + sin(2 * angle + i) * 6.dp.toPx()
                    drawCircle(Color(0xFFFFF8E4).copy(alpha = (.18f + .18f * sin(angle + i)) * AMP),
                        (1.4f + i % 3 * .6f).dp.toPx(), Offset(x, y))
                }
            }
            MoodSky.MISSING -> repeat(7) { i ->
                val center = Offset(w * (.17f + i * .111f), h * (.15f + (i * .147f % .37f)))
                val twinkle = .22f + .275f * (1f + sin(3 * angle + i * 1.37f))
                val star = (if (dark) Color(0xFFF4E0BA) else Color(0xFF947A58)).copy(alpha = (twinkle * AMP * if (dark) .85f else .45f).coerceAtMost(.9f))
                drawCircle(star, (1f + i % 3 * .25f).dp.toPx(), center)
                if (i % 3 == 0) {
                    val arm = 3.2.dp.toPx()
                    drawLine(star, center - Offset(arm, 0f), center + Offset(arm, 0f), .7.dp.toPx())
                    drawLine(star, center - Offset(0f, arm), center + Offset(0f, arm), .7.dp.toPx())
                }
            }
            MoodSky.CALM -> repeat(3) { i ->
                val x = ((p + i / 3f) % 1f) * (w + 2 * cloudRadius) - cloudRadius
                translate(x, h * (.24f + .18f * i)) {
                    scale(1f, .3f, Offset.Zero) { drawCircle(cloud, cloudRadius, Offset.Zero) }
                }
            }
            MoodSky.HURT -> {
                repeat(16) { i ->
                    val length = (14 + i % 3 * 6).dp.toPx()
                    val y = ((p * (6 + i % 4) + i * .173f) % 1f) * (h + length) - length
                    val x = w * ((i * .371f + .08f) % 1f) - y * .16f
                    drawLine(rain.copy(alpha = .28f * AMP * (.7f + i % 3 * .15f)), Offset(x,y),
                        Offset(x - length * .16f, y + length), 1.dp.toPx(), StrokeCap.Round)
                }
                repeat(2) { i ->
                    val cycle = (p * 4 + i * .5f) % 1f
                    val r = (4 + 24 * cycle).dp.toPx()
                    val center = Offset(w * (.28f + .46f * i), h * (.78f + .06f * i))
                    drawOval(rain.copy(alpha = sin(cycle * TAU / 2) * .28f * AMP), center - Offset(r, .3f*r), Size(2*r, .6f*r), style = ripple)
                }
            }
            MoodSky.SNOW -> repeat(18) { i ->
                val y = ((p * (2 + i % 3) + i * .137f) % 1f) * (h + 16.dp.toPx()) - 8.dp.toPx()
                val x = w * ((i * .317f + .03f) % 1f) + sin((2 + i % 3) * angle + i) * 10.dp.toPx()
                drawCircle(Color.White.copy(alpha = if (dark) .52f * AMP else .85f),
                    (1.3f + i % 3 * .9f).dp.toPx(), Offset(x, y))
            }
        }
        drawRect(top)
        drawRect(bottom)
    }
}
