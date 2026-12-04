package app.lianxu.independent

import android.view.KeyEvent
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.test.platform.app.InstrumentationRegistry

internal fun ComposeContentTestRule.dismissMemoryMaintenance() {
    waitForIdle()
    InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
    waitUntil(5_000) { onAllNodesWithTag("memory-task-status").fetchSemanticsNodes().isEmpty() }
}
