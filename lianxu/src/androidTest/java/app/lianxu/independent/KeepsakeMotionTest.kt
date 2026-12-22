@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package app.lianxu.independent

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate

class KeepsakeMotionTest {
    @get:Rule(order=0) val fixture=MockChatFixture()
    @get:Rule(order=1) val ui=createAndroidComposeRule<ComponentActivity>(
        effectContext=object:MotionDurationScale { override val scaleFactor=1f })
    @Test fun darkSignatureMovesThenRests(){
        val vm=ViewModelProvider(ui.activity)[AppState::class.java]
        ui.setContent {
            LianxuTheme(true){
                val volume=remember{KeepsakeVolume(Friend("test","晚星",""))}
                Box(Modifier.width(330.dp)){Photograph(vm,volume,"小星 & 晚星",LocalDate.now(),"未启封")}
            }
        }
        ui.mainClock.autoAdvance=false
        try{
            ui.onNodeWithTag("keepsake-polaroid").performClick()
            ui.mainClock.advanceTimeBy(120)
            ui.onNodeWithText("点我翻面 ↻",useUnmergedTree=true).assertExists()
            ui.mainClock.advanceTimeBy(750)
            val signature=ui.onNodeWithTag("keepsake-signature",useUnmergedTree=true)
            fun pixels():IntArray{
                val b=signature.captureToImage().asAndroidBitmap()
                return IntArray(b.width*b.height).also{b.getPixels(it,0,b.width,0,0,b.width,b.height)}
            }
            val early=pixels()
            ui.mainClock.advanceTimeBy(1000)
            assertFalse("烫金字形应缓慢变化",early.contentEquals(pixels()))
            ui.mainClock.advanceTimeBy(2400)
            val still=pixels()
            ui.mainClock.advanceTimeBy(1800)
            assertArrayEquals("停歇期间落款应保持静止",still,pixels())
        }finally{ui.mainClock.autoAdvance=true}
    }
}
