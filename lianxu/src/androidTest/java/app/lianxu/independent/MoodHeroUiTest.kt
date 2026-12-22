package app.lianxu.independent

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class MoodHeroUiTest {
    @get:Rule val ui=createComposeRule()
    @Test fun weatherClockMovesTheWashAndAStaticPhaseStopsIt(){
        var playing by mutableStateOf(true)
        ui.mainClock.autoAdvance=false
        ui.setContent {
            val phase=if(playing) cyclingWeatherPhase() else remember { mutableFloatStateOf(.28f) }
            Spacer(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.White)
                .weatherWash(MoodSky.SNOW,androidx.compose.ui.graphics.Color.White,phase)
                .then(Modifier.testTag("snow-canvas")))
        }
        fun sample():List<ULong>{
            val image=ui.onNodeWithTag("snow-canvas").captureToImage().toPixelMap()
            return (1..8).flatMap { x -> (1..6).map { y -> image[image.width*x/10,image.height*y/10].value } }
        }
        ui.mainClock.advanceTimeByFrame()
        val start=sample()
        ui.mainClock.advanceTimeBy(3000)
        assertNotEquals(start,sample())
        ui.runOnIdle { playing=false }
        ui.mainClock.advanceTimeByFrame()
        val stop=sample()
        ui.mainClock.advanceTimeBy(3000)
        assertEquals(stop,sample())
        ui.mainClock.autoAdvance=true
        ui.waitForIdle()
    }
    @Test fun bothPaperThemesUsePlainPaperUntilWeatherIsAvailable(){
        var dark by mutableStateOf(false)
        var current by mutableStateOf<MoodSky?>(null)
        ui.setContent {
            LianxuTheme(dark) {
                Box(Modifier.fillMaxSize().background(Chrome)){
                    MoodHero(null,current,null,0L){_,_->true}
                }
            }
        }
        ui.onNodeWithText("换").assertDoesNotExist()
        ui.onNodeWithText(RelationTemplate.STEADY.label, substring = true).assertDoesNotExist()
        ui.onNodeWithText("此刻很安静").assertIsDisplayed()
        for(night in listOf(false,true)){
            ui.runOnIdle{dark=night}
            val samples=mutableSetOf<Int>()
            var belowOnPlainPaper:androidx.compose.ui.graphics.Color?=null
            val states=listOf(null)+MoodSky.entries
            for(s in states){
                ui.runOnIdle{current=s}
                val rendered=ui.onNodeWithTag("mood-hero").assertIsDisplayed().captureToImage().toPixelMap()
                val page=ui.onRoot().captureToImage().toPixelMap()
                val bounds=ui.onNodeWithTag("mood-hero").fetchSemanticsNode().boundsInRoot
                val below=page[page.width/2,bounds.bottom.toInt()+8]
                if(s==null) belowOnPlainPaper=below else assertEquals(belowOnPlainPaper,below)
                val wash=rendered[rendered.width/2,rendered.height/4]
                val paper=rendered[rendered.width-1,rendered.height-1]
                val top=rendered[rendered.width/2,0]
                assertEquals(paper.red,top.red,2f/255)
                assertEquals(paper.green,top.green,2f/255)
                assertEquals(paper.blue,top.blue,2f/255)
                samples+=(wash.value shr 32).toInt()
                assertTrue(if(night)paper.luminance()<.15f && wash.luminance()<.4f else paper.luminance()>.75f && wash.luminance()>.55f)
            }
            assertEquals(states.size,samples.size)
        }
    }
}
