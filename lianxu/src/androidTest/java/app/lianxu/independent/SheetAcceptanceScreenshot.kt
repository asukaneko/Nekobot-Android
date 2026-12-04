package app.lianxu.independent

import android.graphics.Bitmap
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

internal fun ComposeTestRule.captureSheet(name:String) {
    waitForIdle()
    val instrumentation=InstrumentationRegistry.getInstrumentation()
    instrumentation.uiAutomation.waitForIdle(350,5000)
    val bitmap=instrumentation.uiAutomation.takeScreenshot()
    try {
        val folder=instrumentation.targetContext.getExternalFilesDir("v75-final-screenshots")
        File(folder,"$name.png").outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) }
    } finally {bitmap.recycle()}
}
