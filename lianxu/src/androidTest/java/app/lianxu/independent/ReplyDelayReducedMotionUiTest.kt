@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
package app.lianxu.independent

import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ReplyDelayReducedMotionUiTest {
    @get:Rule val ui=createComposeRule(effectContext=object:MotionDurationScale { override val scaleFactor=0f })

    @Test fun highlightReachesPresetInOneFrameAndCustomValueKeepsNoSelection() {
        ui.setContent { LianxuTheme { ReplyDelaySheet(2,{},{}) } }
        val preset=ui.onNodeWithTag("delay-preset-5")
        preset.assertExists()
        ui.mainClock.autoAdvance=false
        try {
            preset.performClick()
            ui.mainClock.advanceTimeByFrame()
            preset.assertIsSelected()
            val target=preset.fetchSemanticsNode().boundsInRoot.center.x
            val highlight=ui.onNodeWithTag("delay-highlight",useUnmergedTree=true)
            assertEquals(target,highlight.fetchSemanticsNode().boundsInRoot.center.x,2f)
            ui.onNodeWithText("+").performClick()
            ui.mainClock.advanceTimeByFrame()
            preset.assertIsNotSelected()
            ui.onNodeWithTag("delay-input").assertTextContains("6")
        } finally { ui.mainClock.autoAdvance=true }
    }
}
