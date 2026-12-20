@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
package app.lianxu.independent

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

abstract class CapsuleMotionCheck(private val reduced:Boolean) {
    @get:Rule val ui=createComposeRule(effectContext=object:MotionDurationScale{override val scaleFactor=if(reduced)0f else 1f})
    @Test fun busyLabelTracksFramesAndPalette(){
        var dark by mutableStateOf(false)
        ui.mainClock.autoAdvance=false
        ui.setContent{LianxuTheme(dark){Box(Modifier.background(Paper).padding(6.dp).testTag("paint")){
            ResearchBusyLabel("正在查资料…")
        }}}
        ui.mainClock.advanceTimeByFrame()
        try{
            val node=ui.onNodeWithTag("paint")
            fun image()=node.captureToImage().asAndroidBitmap()
            val light=image()
            ui.mainClock.advanceTimeBy(680)
            val later=image()
            ui.runOnUiThread{dark=true};ui.mainClock.advanceTimeByFrame()
            val night=image()
            ui.mainClock.advanceTimeBy(500)
            val nightLater=image()
            try{
                assertEquals(reduced,light.sameAs(later))
                assertFalse(later.sameAs(night))
                assertEquals(reduced,night.sameAs(nightLater))
            }finally{listOf(light,later,night,nightLater).forEach{it.recycle()}}
        }finally{ui.mainClock.autoAdvance=true}
    }
}
class ResearchCapsuleMotionTest:CapsuleMotionCheck(false)
class ResearchCapsuleReducedMotionTest:CapsuleMotionCheck(true)
