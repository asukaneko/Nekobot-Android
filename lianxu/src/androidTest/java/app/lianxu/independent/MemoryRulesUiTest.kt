package app.lianxu.independent

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import java.io.File

class MemoryRulesUiTest{
    @get:Rule(order=0)val mock=MockChatFixture()
    @get:Rule(order=1)val ui=createAndroidComposeRule<LianxuActivity>()
    private fun app():AppState{lateinit var v:AppState;ui.activityRule.scenario.onActivity{v=ViewModelProvider(it)[AppState::class.java]};return v}
    private fun hideIme(){ui.activityRule.scenario.onActivity{a->(a.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(a.window.decorView.windowToken,0);a.window.decorView.clearFocus()};ui.waitForIdle()}
    private fun open(){
        ui.waitUntil(15000){app().ready}
        ui.runOnIdle{app().tab=2}
        ui.onNodeWithTag("settings-memory-rules").performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("rules-recent-open").fetchSemanticsNodes().isNotEmpty()}
    }
    private fun stored()=runBlocking{app().processing.memoryRules().first}
    private fun waitSaved(value:MemoryRules){ui.waitUntil(10000){stored()==value && ui.onAllNodesWithTag("rules-save").fetchSemanticsNodes().isEmpty()}}
    private fun shot(name:String){
        val inst=InstrumentationRegistry.getInstrumentation()
        val theme=if(inst.targetContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK==Configuration.UI_MODE_NIGHT_YES)"dark" else "light"
        val out=File(inst.targetContext.getExternalFilesDir(null),"memory-rules-v2").apply{mkdirs()}
        ui.waitForIdle()
        // Semantics can be ready while SurfaceFlinger still presents the previous screen or
        // the sheet handle's transient accessibility tooltip. Capture the settled device frame.
        inst.uiAutomation.waitForIdle(400,4000)
        android.os.SystemClock.sleep(2200)
        val image=inst.uiAutomation.takeScreenshot()
        try{File(out,"$name-$theme.png").outputStream().use{assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,it))}}finally{image.recycle()}
    }
    @Test fun defaultPageAndNumberSheet(){
        open()
        ui.onNodeWithTag("rules-rhythm").assertTextEquals("满 40 轮总结最早 30 轮，留 10 轮热聊 · 超 70 轮暂停")
        ui.onNodeWithTag("rules-preset-40-30").assertIsSelected()
        ui.onNodeWithTag("rules-related-open").assertTextContains("15",substring=true)
        ui.onNodeWithTag("rules-review-open").assertTextContains("每 5 轮",substring=true)
        shot("memory-rules")
        ui.onNodeWithTag("rules-summary-open").performClick()
        ui.onNodeWithTag("rules-value").assertTextContains("30")
        ui.onNodeWithTag("rules-save").assertIsDisplayed()
        shot("memory-rules-sheet")
        ui.onNodeWithTag("rules-close").performClick()
        ui.onNodeWithTag("rules-info").performClick()
        ui.onNodeWithTag("rules-info-sheet").assertIsDisplayed()
        ui.onNodeWithTag("rules-info-done").performClick()
        ui.onNodeWithTag("rules-info-sheet").assertDoesNotExist()
    }
    @Test fun presetsValidationClampCancellationAndRestart(){
        open()
        ui.onNodeWithTag("rules-preset-40-20").performClick();waitSaved(MemoryRules(40,20))
        ui.onNodeWithTag("rules-preset-60-30").performClick();waitSaved(MemoryRules(60,30))
        ui.onNodeWithTag("rules-summary-open").performClick()
        for(invalid in listOf("","0","-2","61","2147483648")){
            ui.onNodeWithTag("rules-value").performTextReplacement(invalid)
            ui.onNodeWithTag("rules-save").assertIsNotEnabled()
            ui.onNodeWithTag("rules-hint").assertExists()
        }
        ui.onNodeWithTag("rules-value").performTextReplacement("17")
        hideIme();ui.onNodeWithTag("rules-save").performClick();waitSaved(MemoryRules(60,17))
        ui.onNodeWithTag("rules-recent-open").performClick()
        ui.onNodeWithTag("rules-value").performTextReplacement("12");hideIme()
        ui.onNodeWithTag("rules-hint").assertTextContains("每批总结也会调为 12",substring=true)
        ui.onNodeWithTag("rules-save").performClick();waitSaved(MemoryRules(12,12))
        ui.onNodeWithTag("rules-summary-open").performClick()
        ui.onNodeWithTag("rules-quick-20").assertDoesNotExist()
        ui.onNodeWithTag("rules-quick-10").performClick();ui.onNodeWithTag("rules-close").performClick()
        assertEquals(MemoryRules(12,12),stored())
        ui.onNodeWithTag("rules-related-open").performClick()
        ui.onNodeWithTag("rules-quick-20").performClick();ui.onNodeWithTag("rules-minus").performClick()
        ui.onNodeWithTag("rules-save").performClick();waitSaved(MemoryRules(12,12,19))
        ui.activityRule.scenario.recreate()
        ui.onNodeWithTag("rules-related-open").assertTextContains("19",substring=true)
    }
    @Test fun legacyCountsSurviveOtherEditsAndNewCountsAreBounded(){
        ui.waitUntil(15000){app().ready}
        val repo=app().processing
        val old=MemoryRules(relatedCount=150,reviewRounds=151)
        runBlocking { repo.tx { db ->
            db.execSQL("INSERT OR REPLACE INTO preferences(key,value) VALUES(?,?)",arrayOf(MemoryRules.KEY,old.json().put("version",1).toString()))
        };repo.saveMemoryTools(false,true) }
        assertEquals(old.copy(proactiveRecall=false,immediateWrite=true),stored())
        open()
        for (field in listOf("related","review")) {
            ui.onNodeWithTag("rules-$field-open").performClick()
            for (bad in listOf("101",Int.MAX_VALUE.toString())) {
                ui.onNodeWithTag("rules-value").performTextReplacement(bad)
                ui.onNodeWithTag("rules-save").assertIsNotEnabled()
            }
            ui.onNodeWithTag("rules-value").performTextReplacement("100")
            hideIme();ui.onNodeWithTag("rules-save").performClick()
            ui.waitUntil(5000){ui.onAllNodesWithTag("rules-save").fetchSemanticsNodes().isEmpty()}
        }
        assertEquals(old.copy(relatedCount=100,reviewRounds=100,proactiveRecall=false,immediateWrite=true),stored())
    }
    @Test fun oldCustomCountsArePreservedAndReviewSavesAlone(){
        val old=MemoryRules(46,20,9,proactiveRecall=false,immediateWrite=true,adaptiveContext=true)
        ui.waitUntil(15000){app().ready}
        runBlocking{app().processing.saveMemoryRules(old)}
        open()
        ui.onNodeWithTag("rules-summary-open").assertTextContains("20",substring=true)
        ui.onNodeWithTag("rules-review-open").performClick()
        ui.onNodeWithTag("rules-plus").performClick();ui.onNodeWithTag("rules-value").assertTextContains("6")
        ui.onNodeWithTag("rules-save").performClick();waitSaved(old.copy(reviewRounds=6))
        ui.activityRule.scenario.recreate()
        ui.onNodeWithTag("rules-review-open").assertTextContains("每 6 轮",substring=true)
    }
}
