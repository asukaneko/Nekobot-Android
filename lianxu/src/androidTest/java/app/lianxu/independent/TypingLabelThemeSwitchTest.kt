@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
package app.lianxu.independent

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TypingLabelThemeSwitchTest {
    @get:Rule val ui = createComposeRule(effectContext = object : MotionDurationScale { override val scaleFactor = 1f })

    @Test fun movingHighlightChangesPaletteOnTheFirstDarkFrame() {
        val dark = mutableStateOf(false)
        ui.mainClock.autoAdvance = false
        try {
            ui.setContent {
                LianxuTheme(dark.value) {
                    TypingLabel(Modifier.background(Color.Black).testTag("label"),
                        TextStyle(fontSize = 32.sp, fontWeight = FontWeight.Bold), "对方正在输入…")
                }
            }
            val label = ui.onNodeWithTag("label")
            val output = File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null),
                "evidence-typing-theme").apply { mkdirs() }
            // The background stays black. Only pixels inside the glyphs can match either palette.
            fun sample(name: String, ink: Color, gold: Color): Float {
                val bitmap = label.captureToImage().asAndroidBitmap()
                try {
                    File(output, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    val pixels = IntArray(bitmap.width * bitmap.height)
                    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                    val base = ink.toArgb()
                    val peak = lerp(ink, gold, .87f).toArgb()
                    var inkPixels = 0
                    var shinePixels = 0
                    var sumX = 0L
                    for ((index, pixel) in pixels.withIndex()) {
                        if (close(pixel, base)) inkPixels++
                        if (close(pixel, peak)) { shinePixels++; sumX += index % bitmap.width }
                    }
                    assertTrue("$name ink=$inkPixels highlight=$shinePixels", inkPixels >= 10 && shinePixels >= 10)
                    return sumX.toFloat() / shinePixels / bitmap.width
                } finally { bitmap.recycle() }
            }
            val lightInk = Color(0xFF695B4E)
            val lightGold = Color(0xFFBC9B70)
            val darkInk = Color(0xFFC1B5AA)
            val darkGold = Color(0xFFEDD6B9)
            ui.mainClock.advanceTimeBy(800)
            val early = sample("01-light", lightInk, lightGold)
            ui.mainClock.advanceTimeBy(256)
            val before = sample("02-light", lightInk, lightGold)
            ui.runOnUiThread { dark.value = true }
            ui.mainClock.advanceTimeByFrame()
            val after = sample("03-dark", darkInk, darkGold)
            ui.mainClock.advanceTimeBy(256)
            val late = sample("04-dark", darkInk, darkGold)
            assertTrue("Light sweep $early -> $before", before - early > .1f)
            assertTrue("Sweep position across the switch $before -> $after", abs(after - before) < .1f)
            assertTrue("Dark sweep $after -> $late", late - after > .1f)
        } finally { ui.mainClock.autoAdvance = true }
    }

    private fun close(actual: Int, expected: Int) =
        abs(AndroidColor.red(actual) - AndroidColor.red(expected)) <= 6 &&
        abs(AndroidColor.green(actual) - AndroidColor.green(expected)) <= 6 &&
        abs(AndroidColor.blue(actual) - AndroidColor.blue(expected)) <= 6
}
