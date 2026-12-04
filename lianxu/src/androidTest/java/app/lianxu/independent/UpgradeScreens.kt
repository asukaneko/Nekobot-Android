package app.lianxu.independent

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

internal fun captureUpgradeScreen(name:String) {
    val instrumentation=InstrumentationRegistry.getInstrumentation()
    instrumentation.waitForIdleSync()
    SystemClock.sleep(350)
    val bitmap=requireNotNull(instrumentation.uiAutomation.takeScreenshot())
    try {
        val dir=File(instrumentation.targetContext.getExternalFilesDir(null),"ui-upgrade").apply{mkdirs()}
        File(dir,"$name.png").outputStream().use{check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}
    } finally {bitmap.recycle()}
}
