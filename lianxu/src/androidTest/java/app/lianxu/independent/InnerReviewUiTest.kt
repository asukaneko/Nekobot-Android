package app.lianxu.independent

import android.app.UiModeManager
import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@SdkSuppress(minSdkVersion=31)
class InnerReviewUiTest {
    private val calls=AtomicInteger()
    private val release=CompletableDeferred<Unit>()
    @get:Rule(order=0) val fixture=MockChatFixture({object:TextChatClient {
        override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
            val count=calls.incrementAndGet()
            if(count==2)return TextChatResult.Failure(ChatFailure.NETWORK)
            if(count==3)release.await()
            val input=JSONArray(request.messages.last{it.role=="user"}.content)
            val rows=JSONArray()
            for(i in 0 until input.length()){
                val record=JSONObject().put("关系输入",JSONObject().put("P","轻"))
                if(i==input.length()-1)record.put("innerNote","刚才听你说今天顺了不少，我也跟着松了口气。")
                rows.put(JSONObject().put("source",input.getJSONObject(i).getLong("source")).put("record",record))
            }
            return TextChatResult.Success(JSONObject().put("records",rows).toString())
        }
    }})
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()
    private val inst get()=InstrumentationRegistry.getInstrumentation()
    private fun capture(page:String,dark:Boolean){
        ui.mainClock.advanceTimeBy(600)
        ui.waitForIdle()
        inst.waitForIdleSync()
        // The accessibility tree can switch pages before SurfaceFlinger presents the new frame.
        android.os.SystemClock.sleep(350)
        val dir=File(inst.targetContext.getExternalFilesDir(null),"inner-review-v4").apply{mkdirs()}
        val bitmap=inst.uiAutomation.takeScreenshot()
        try{
            File(dir,(if(dark)"dark" else "light")+"-$page.png").outputStream().use{assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}
        }finally{bitmap.recycle()}
    }

    @Test fun lightScreensAndManualRetry()=scenario(false)
    @Test fun darkScreensAndManualRetry()=scenario(true)

    private fun scenario(dark:Boolean){
        val manager=ui.activity.getSystemService(UiModeManager::class.java)
        val original=ui.activity.resources.configuration.isNightModeActive
        fun theme(night:Boolean)=manager.setApplicationNightMode(if(night)UiModeManager.MODE_NIGHT_YES else UiModeManager.MODE_NIGHT_NO)
        try{
            theme(dark)
            ui.waitUntil(10000){ui.activity.resources.configuration.isNightModeActive==dark}
            lateinit var vm:AppState
            ui.activityRule.scenario.onActivity{vm=ViewModelProvider(it)[AppState::class.java]}
            ui.waitUntil(15000){vm.ready}
            val vault=ModelVault(inst.targetContext,fixture.namespace)
            vault.save(ModelConfig("fixture","智谱","custom","https://example.invalid/v1","glm-5.4"),"synthetic-key-only")
            vault.save(ModelConfig("memory","OpenDesign","custom","https://example.invalid/v1","deepseek-v4.1-flash"),"synthetic-key-only")
            vault.setPurpose(ModelPurpose.MEMORY,"memory")
            runBlocking{
                vm.processing.saveMemoryCounts(MemoryRules(adaptiveContext=true))
                val ledger=ChatLedger(vm.processing.store)
                suspend fun talk(input:String,reply:String){
                    val t=ledger.begin("seed-lin",input,"fixture")
                    assertTrue(ledger.finish(t.id,t.attempt,reply))
                }
                talk("今天下班早，买束花回来","好啊，我把花瓶洗了。")
                talk("我永远不会忘的","听到你这么说，我很开心。")
                talk("今天顺了不少","那我也放心了。")
                assertTrue(vm.reviewNow("seed-lin"))
                talk("刚在路边看到一只小橘猫","它也出来散步啦。")
                talk("等回家再给你看","好呀。")
            }
            ui.runOnIdle{vm.open("settings-memory")}
            ui.onNodeWithTag("rules-review-open").performScrollTo().performClick()
            ui.onNodeWithTag("rules-idle-15").assertIsSelected()
            capture("rules-sheet",dark)
            ui.onNodeWithTag("rules-close").performClick()
            ui.runOnIdle{vm.open("role-relationship","seed-lin")}
            val button=ui.onNodeWithTag("review-now-button")
            ui.waitUntil(15000){button.isDisplayed()}
            ui.onNodeWithText("截至",substring=true).assertIsDisplayed()
            ui.onNodeWithText("刚才有 2 轮新对话待回味",substring=true).assertIsDisplayed()
            capture("mood",dark)
            button.performClick()
            ui.waitUntil(10000){ui.onNodeWithText("暂时未能整理，请检查网络或模型后重试").isDisplayed()}
            button.performClick()
            ui.waitUntil(10000){ui.onNodeWithText("正在整理刚才的对话…").isDisplayed()}
            button.assertDoesNotExist()
            release.complete(Unit)
            ui.waitUntil(15000){runBlocking{vm.reviewStatus("seed-lin")}.pendingRounds==0 && !ui.onNodeWithText("正在整理刚才的对话…").isDisplayed()}
            button.assertDoesNotExist()
            assertEquals(3,calls.get())
            ui.runOnIdle{vm.open("models-purposes")}
            val review=ui.onNodeWithTag("purpose-select-review")
            ui.waitUntil(15000){ui.onAllNodes(hasTestTag("purpose-select-review") and hasText("↳ 沿用记忆")).fetchSemanticsNodes().isNotEmpty()}
            review.assertTextContains("deepseek-v4.1-flash")
            ui.onNodeWithTag("purpose-select-embedding").assertIsDisplayed().assertTextContains("未选择")
            ui.waitUntil(10000){ui.onAllNodesWithTag("relationship-page").fetchSemanticsNodes().isEmpty()}
            capture("model-purposes",dark)
            review.performClick()
            ui.onNodeWithTag("purpose-option-review-fixture").performClick()
            ui.waitUntil(10000){ui.onAllNodesWithTag("purpose-dot-review",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}
            review.assertTextContains("智谱").assertTextContains("glm-5.4")
        }finally{
            release.complete(Unit)
            theme(original)
        }
    }
}
