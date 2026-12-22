package app.lianxu.independent

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** A single hop, in the original artwork's coordinates. Positive displacement is down. */
internal class PerchBend(private val elapsed: Float, private val left: Boolean, private val flight: Float) {
    private fun ease(x: Float) = ((1 - cos(PI * x.coerceIn(0f, 1f))) / 2).toFloat()

    private fun spring(t: Float): Float {
        if (t < 0f) return 9f * ease((t + Anticipation) / Anticipation)
        if (t < .125f) return 9f - 20f * ease(t / .125f)
        if (t < flight) return -11f * (1f - ease((t - .125f) / (flight - .125f)))
        val after = t - flight
        return 30f * sin(20f * after) * exp(-6.4f * after) * (1f - ease((after - .43f) / .24f))
    }

    // The other foot and the leaf pick up a weaker, slightly delayed motion.
    private val tipBend = (if (left) .32f else .43f) * spring(elapsed - TipDelay)

    fun offset(x: Float): Float {
        if (this === Still) return 0f
        val root = ((x - 433f) / 425f).coerceIn(0f, 1f)
        val tip = ((x - 1185f) / 350f).coerceIn(0f, 1f)
        val distance = if (left) (x - 830f) / 263f else (x - 1135f) / 275f
        val local = exp(-distance * distance)
        val weight = if (left) .26f + .74f * local else .16f + .84f * local
        val delay = if (left) ((x - 895f) / 555f).coerceIn(0f, 1f) else tip
        return root * weight * spring(elapsed - .046f * delay) + tip * tipBend
    }

    companion object {
        private const val Anticipation = .18f
        private const val TipDelay = .07f
        private const val Settle = .67f
        val Still = PerchBend(-1f, false, .32f)

        fun at(time: Float, left: FloatArray, right: FloatArray, flight: Float): PerchBend {
            val end = flight + Settle + TipDelay
            for (start in left) {
                val elapsed = time - start
                if (elapsed >= -Anticipation && elapsed <= end) return PerchBend(elapsed, true, flight)
            }
            for (start in right) {
                val elapsed = time - start
                if (elapsed >= -Anticipation && elapsed <= end) return PerchBend(elapsed, false, flight)
            }
            return Still
        }
    }
}

private val BranchColor = Color(0xFFA88A53)
private val BranchStroke = Stroke(10f, cap = StrokeCap.Round)
private val StemStroke = Stroke(7f, cap = StrokeCap.Round)
private val Stem = Path().apply {
    moveTo(1334f, 303f)
    quadraticTo(1362f, 291f, 1381f, 271f)
}
private val Leaf = PathParser().parsePathString(
    "M1372 275 L1374 260 L1389 211 L1481 204 L1463 260 L1418 281 L1382 277Z"
).toPath()

/** Trace the three sweeps of the original twig. The leaf keeps the original paper texture. */
internal fun DrawScope.drawCompanionPerch(artwork: ImageBitmap, bend: PerchBend, branch: Path) {
    branch.rewind()
    branch.moveTo(420f, 233f)
    branch.cubicTo(548f, 343f + bend.offset(548f), 683f, 328f + bend.offset(683f), 821f, 313f + bend.offset(821f))
    branch.cubicTo(951f, 297f + bend.offset(951f), 966f, 290f + bend.offset(966f), 1136f, 317f + bend.offset(1136f))
    branch.cubicTo(1274f, 340f + bend.offset(1274f), 1409f, 264f + bend.offset(1409f), 1548f, 288f + bend.offset(1548f))
    drawPath(branch, BranchColor, style = BranchStroke)
    withTransform({
        translate(0f, bend.offset(1330f))
        rotate(-.6f + (bend.offset(1440f) - bend.offset(1310f)) * .71f, Offset(1330f, 307f))
    }) {
        drawPath(Stem, BranchColor, style = StemStroke)
        clipPath(Leaf) { drawImage(artwork) }
    }
}
