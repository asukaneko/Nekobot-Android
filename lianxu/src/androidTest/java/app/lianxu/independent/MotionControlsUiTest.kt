package app.lianxu.independent

import android.animation.ValueAnimator
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class MotionControlsUiTest {
    @get:Rule val ui=createComposeRule()

    @Test fun closedSwitchKeepsACenteredSevenDpDotInBothThemes() {
        ui.setContent {
            Column {
                for (dark in listOf(false, true)) {
                    LianxuTheme(dark=dark) {
                        var checked by remember { mutableStateOf(false) }
                        LianxuInkSwitch(checked, { checked=it }, Modifier.testTag("dot-$dark"))
                    }
                }
            }
        }
        for (dark in listOf(false, true)) {
            val node=ui.onNodeWithTag("dot-$dark")
            val off=node.assertIsOff().captureToImage().asAndroidBitmap()
            val dp=off.width / 52f
            val cx=15*dp
            val cy=off.height/2f
            val dot=off.getPixel(cx.toInt(),cy.toInt())
            val paper=off.getPixel((cx+8*dp).toInt(),cy.toInt())
            assertNotEquals(paper,dot)
            // Check the full disk and surrounding thumb, allowing for anti-aliasing at the edge.
            for (y in 0 until off.height) for (x in 0 until off.width) {
                val distance=kotlin.math.hypot(x+.5f-cx,y+.5f-cy)
                if (distance < 3.5f*dp-1.25f) assertEquals(dot,off.getPixel(x,y))
                if (distance > 3.5f*dp+1.25f && distance < 8*dp) assertEquals(paper,off.getPixel(x,y))
            }
            // The Android press ripple runs on the render thread, outside the Compose test clock.
            node.performClick().assertIsOn()
            ui.mainClock.advanceTimeBy(600)
            ui.waitUntil("The open thumb returns to its paper color", timeoutMillis=3000) {
                val on=node.captureToImage().asAndroidBitmap()
                on.getPixel(on.width-1-cx.toInt(),cy.toInt()) == paper
            }
            node.performClick().assertIsOff()
            ui.mainClock.advanceTimeBy(600)
            ui.waitUntil("The closed switch returns to its original pixels", timeoutMillis=3000) {
                off.sameAs(node.captureToImage().asAndroidBitmap())
            }
        }
    }

    @Test fun inkAndMovingFrameDrawIntermediateFramesWithoutMovingTheCards() {
        var checked by mutableStateOf(false)
        var selection by mutableStateOf<Int?>(null)
        var clicks=0
        ui.setContent {
            LianxuTheme {
                Column(Modifier.background(Paper).padding(12.dp)) {
                    LianxuInkSwitch(checked,{clicks++;checked=it},Modifier.testTag("ink"))
                    Box(Modifier.testTag("plans")){
                        LianxuPlanPicker(listOf(0,1),selection,tag={"choice-$it"},select={selection=it}){
                            Text(if(it==0)"短卡" else "换行高度")
                            Spacer(Modifier.height(if(it==0)12.dp else 52.dp))
                        }
                    }
                }
            }
        }
        ui.onNodeWithTag("choice-0").assertIsNotSelected().performClick()
        ui.waitForIdle()
        fun image(tag:String):Bitmap=ui.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        val off=image("ink")
        val start=image("plans")
        val bounds=ui.onNodeWithTag("choice-1").getUnclippedBoundsInRoot()
        ui.mainClock.autoAdvance=false
        try {
            ui.onNodeWithTag("ink").performClick()
            ui.onNodeWithTag("choice-1").performClick()
            ui.mainClock.advanceTimeBy(96)
            val inkFrame=image("ink")
            val slideFrame=image("plans")
            ui.mainClock.advanceTimeBy(1400)
            val on=image("ink")
            val end=image("plans")
            assertFalse(off.sameAs(on))
            assertFalse(start.sameAs(end))
            if(ValueAnimator.areAnimatorsEnabled()){
                assertFalse("墨滴中间帧应区别于两端",inkFrame.sameAs(off)||inkFrame.sameAs(on))
                assertFalse("滑框应跨卡移动",slideFrame.sameAs(start)||slideFrame.sameAs(end))
            } else {
                assertTrue(inkFrame.sameAs(on))
                assertTrue(slideFrame.sameAs(end))
            }
            assertEquals(bounds,ui.onNodeWithTag("choice-1").getUnclippedBoundsInRoot())
            assertEquals(1,clicks)
            ui.onNodeWithTag("choice-1").assertIsSelected()
        } finally {ui.mainClock.autoAdvance=true}
    }

    @Test fun rejectedClickCannotAnimateALaterExternalRefresh() {
        val action=InkAction()
        var checked by mutableStateOf(false)
        var saving by mutableStateOf(false)
        ui.setContent { LianxuTheme { LianxuInkSwitch(checked,null,Modifier.testTag("ink"),enabled=!saving,action=action) } }
        fun image()=ui.onNodeWithTag("ink").captureToImage().asAndroidBitmap()
        val off=image()
        for (deferred in listOf(false,true)){
            ui.runOnIdle { action.change(true){saving=deferred} }
            ui.waitForIdle()
            ui.runOnIdle { saving=false }
            ui.waitForIdle()
            ui.mainClock.autoAdvance=false
            try {
                ui.runOnIdle { checked=true }
                ui.mainClock.advanceTimeBy(96)
                val middle=image()
                ui.mainClock.advanceTimeBy(720)
                val end=image()
                assertFalse(off.sameAs(end))
                assertTrue("拒绝后外部刷新应直接就位",middle.sameAs(end))
            } finally { ui.mainClock.autoAdvance=true }
            ui.runOnIdle { checked=false }
        }
        // A successful asynchronous write still animates when its owner publishes the value.
        ui.runOnIdle { action.change(true){saving=true} }
        ui.waitForIdle()
        ui.mainClock.autoAdvance=false
        try {
            ui.runOnIdle { checked=true;saving=false }
            ui.mainClock.advanceTimeBy(96)
            val middle=image()
            ui.mainClock.advanceTimeBy(720)
            val end=image()
            if(ValueAnimator.areAnimatorsEnabled())assertFalse(middle.sameAs(off)||middle.sameAs(end))
            else assertTrue(middle.sameAs(end))
        } finally {ui.mainClock.autoAdvance=true}
    }

    @Test fun stepperEntersFromThePressedDirectionAndStopsDuringEditing() {
        var value by mutableIntStateOf(4)
        var direction by mutableIntStateOf(0)
        var focused by mutableStateOf(false)
        ui.setContent {
            Box(Modifier.testTag("odometer").background(androidx.compose.ui.graphics.Color.White)) {
                LianxuOdometerValue(value.toString(),direction,focused) {
                    Box(Modifier.size(48.dp),contentAlignment=androidx.compose.ui.Alignment.Center) {
                        Spacer(Modifier.size(6.dp).background(androidx.compose.ui.graphics.Color.Red))
                    }
                }
            }
        }
        fun redCenter(): Float {
            val bitmap=ui.onNodeWithTag("odometer").captureToImage().asAndroidBitmap()
            val x=bitmap.width/2
            val pixels=(0 until bitmap.height).filter { y ->
                val pixel=bitmap.getPixel(x,y)
                android.graphics.Color.red(pixel)-android.graphics.Color.green(pixel)>25
            }
            return pixels.average().toFloat().also { assertFalse(it.isNaN()) }
        }
        val resting=redCenter()
        ui.mainClock.autoAdvance=false
        try {
            for(sign in listOf(1,-1)){
                ui.runOnIdle { direction=sign;value+=sign }
                ui.mainClock.advanceTimeBy(64)
                val shift=redCenter()-resting
                if(ValueAnimator.areAnimatorsEnabled())assertTrue("步进方向 $sign 的实际位移 $shift",shift*sign>1f)
                else assertEquals(0f,shift,.5f)
                ui.mainClock.advanceTimeBy(350)
                assertEquals(resting,redCenter(),.5f)
            }
            ui.runOnIdle { focused=true;direction=1;value++ }
            ui.mainClock.advanceTimeBy(64)
            assertEquals(resting,redCenter(),.5f)
        } finally { ui.mainClock.autoAdvance=true }
    }

    @Test fun copyAndTrackReflectTheCompletedBusinessAction(){
        var step by mutableIntStateOf(0)
        ui.setContent { LianxuTheme { Column {
            LianxuStepTrack(step)
            LianxuCopyButton("复制原文",Modifier.testTag("copy")){step++}
        } } }
        ui.onNodeWithTag("copy").performClick()
        ui.onNodeWithTag("copy").assertTextContains("✓ 已复制")
        assertEquals(1,step)
        ui.mainClock.advanceTimeBy(2050)
        ui.onNodeWithTag("copy").assertTextContains("复制原文")
    }
}
