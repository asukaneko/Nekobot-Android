package app.lianxu.independent

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** Real device screenshots for the six approved batch-2 UI states (light and dark). */
class Batch2ScreenshotsTest {
    @get:Rule(order=0) val mock=MockChatFixture()
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private val dark=mutableStateOf(false)
    private val shotDir get()=File(context.getExternalFilesDir(null),"batch2-screens").apply{mkdirs()}

    private fun hideKeyboard(){
        ui.activityRule.scenario.onActivity{a->
            (a.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(a.window.decorView.windowToken,0)
            a.window.decorView.clearFocus()
        }
        ui.waitForIdle()
    }

    private fun capture(name:String){
        hideKeyboard()
        SystemClock.sleep(350)
        ui.waitForIdle()
        val inst=InstrumentationRegistry.getInstrumentation()
        inst.uiAutomation.waitForIdle(300,3000)
        val bitmap=inst.uiAutomation.takeScreenshot()
        try{
            File(shotDir,"$name.png").outputStream().use{check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}
        }finally{bitmap.recycle()}
    }

    @Test fun receiptGroupedSheetLightAndDark(){
        val read=ChatToolActivity("read",1,"回想","success",tool="agent_memory_read",
            recallRefs=listOf(RecallContentRef("memory","old",1,"full","digest",0,1)))
        val write=ChatToolActivity("write",1,"记忆","success",tool="agent_memory_update",memoryId="new")
        val sources=listOf(
            ResearchEvidence("河边书店 · 营业时间","https://example.invalid/bookshop","周六营业到晚上九点。"),
            ResearchEvidence("活动公告","https://notice.invalid/events","周日书友会照常开放。")
        )
        val receipt=ReplyReceipt(listOf(read),listOf(write),emptyList(),sources)
        val recallText="周六上午十点到晚上九点，周日上午十一点到晚上八点。\n节假日如有调整会提前在门口贴公告。\n二楼有阅读区，靠窗位置比较安静。\n雨天入口可能只开一侧，请留意现场指示。\n需要核对库存时可以直接致电店里。"
        ui.activityRule.scenario.onActivity{activity->
            activity.setContent{
                LianxuTheme(dark.value){
                    Box(Modifier.fillMaxSize().background(ChatBackground)){
                        ReplyReceiptSheet(receipt,{listOf(RecallContentPart.Text(recallText))},{null},{MemoryPillDetails.Unavailable},ownerId="batch2-shot"){}
                    }
                }
            }
        }
        ui.waitUntil(10000){ui.onAllNodesWithTag("receipt-tab-recall").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("receipt-tab-write").assertIsDisplayed()
        ui.onNodeWithTag("receipt-tab-recall").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("recall-toggle-0").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("recall-toggle-0").assertTextEquals("展开全文")
        capture("receipt-grouped-light")
        ui.runOnIdle{dark.value=true}
        ui.waitForIdle()
        ui.onNodeWithTag("recall-toggle-0").assertTextEquals("展开全文")
        capture("receipt-grouped-dark")
    }

    @Test fun topSlotExpandedThinThreadCapsuleLightAndDark(){
        lateinit var vm:AppState
        ui.activityRule.scenario.onActivity{vm=ViewModelProvider(it)[AppState::class.java]}
        ui.waitUntil(30000){vm.ready}
        val refs=listOf(
            RecallContentRef("memory","m1",1,"full","d1",0,1),
            RecallContentRef("memory","m2",1,"full","d2",0,2),
            RecallContentRef("memory","m3",1,"full","d3",0,3)
        )
        val steps=listOf(
            ChatToolActivity("step-recall",1,"回想","success",tool="agent_history_search",recallRefs=refs),
            ChatToolActivity("step-write",1,"记忆","success",tool="agent_memory_update",memoryId="memory-new"),
            ChatToolActivity("step-call",1,"安排联系","failed",tool=AppointmentTool.NAME),
            ChatToolActivity("step-read",1,"翻看回忆","running",tool="agent_recall_search")
        )
        ui.activityRule.scenario.onActivity{activity->
            activity.setContent{
                LianxuTheme(dark.value){
                    Box(Modifier.fillMaxSize().background(ChatPageBackground).safeDrawingPadding()){
                        ResearchOverlayHost(null,"seed-lin",emptyList(),vm,Modifier.align(Alignment.TopCenter).padding(top=28.dp),
                            toolActivities=steps,toolKey="screenshot-turn:1",toolTurnId="screenshot-turn",onClearance={})
                    }
                }
            }
        }
        ui.waitUntil(10000){ui.onAllNodesWithTag("top-slot-capsule").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithText("正在翻找回忆…").assertExists()
        ui.onNodeWithTag("top-slot-capsule").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("top-slot-card").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("top-slot-step-step-recall").assertExists()
        ui.onNodeWithTag("top-slot-step-step-write").assertExists()
        ui.onNodeWithTag("top-slot-step-step-call").assertExists()
        ui.onNodeWithTag("top-slot-step-step-read").assertExists()
        ui.onNodeWithText("3 段").assertExists();ui.onNodeWithText("1 条").assertExists()
        capture("top-slot-expanded-light")
        ui.runOnIdle{dark.value=true}
        ui.waitForIdle()
        ui.onNodeWithTag("top-slot-card").assertExists()
        capture("top-slot-expanded-dark")
    }

    @Test fun voiceDirectorSettingsLightAndDark(){
        val role="seed-lin"
        val syntheticKey="fixture-voice-key"
        val accountId=stableDigest(syntheticKey)
        val prefs=context.getSharedPreferences("breezeblue-roles",Context.MODE_PRIVATE)
        val previous= listOf("account","voices","ready","catalog").associateWith{prefs.all[it]}
        val account=BreezeVoiceAccount(context)
        try{
            prefs.edit().putString("account",accountId).putBoolean("ready",true)
                .putString("voices","""[{"id":"v-demo","name":"岸边磁声"}]""").putLong("catalog",1L).apply()
            account.bind(role,SavedVoice("v-demo","岸边磁声"),accountId)
            account.enable(role,true)
            lateinit var vm:AppState
            ui.activityRule.scenario.onActivity{vm=ViewModelProvider(it)[AppState::class.java]}
            ui.waitUntil(30000){vm.ready}
            ui.activityRule.scenario.onActivity{activity->
                activity.setContent{LianxuTheme(dark.value){Lianxu(vm)}}
            }
            ui.runOnIdle{vm.open("role-voice",role)}
            ui.waitUntil(10000){ui.onAllNodesWithTag("voice-director-toggle").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("voice-allow").assertIsOn()
            ui.onNodeWithTag("voice-choose").assertTextContains("岸边磁声",substring=true)
            ui.onNodeWithTag("voice-director-toggle").performClick()
            ui.waitUntil(5000){ui.onAllNodesWithTag("voice-director-tone-row").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("voice-director-tone-row").performClick()
            ui.waitUntil(5000){ui.onAllNodesWithTag("voice-director-tone-custom").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("voice-director-tone-custom").performClick()
            ui.waitUntil(5000){ui.onAllNodesWithTag("voice-director-tone-input").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("voice-director-tone-input").performTextInput("慢一点，温柔些")
            ui.onNodeWithTag("voice-director-guidance-row").performClick()
            ui.waitUntil(5000){ui.onAllNodesWithTag("voice-director-guidance-manual").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("voice-director-guidance-manual").performClick()
            ui.waitUntil(5000){ui.onAllNodesWithTag("voice-director-guidance-slider").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("voice-director-guidance-slider").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress){it(2.4f)}
            ui.waitUntil(5000){account.voiceDirector(role).manualGuidance==2.4f&&account.voiceDirector(role).customTone=="慢一点，温柔些"}
            ui.onNodeWithTag("voice-director-guidance-readout").assertExists()
            ui.onNodeWithTag("voice-director-toggle").assertIsOn()
            capture("voice_director_light")
            ui.runOnIdle{dark.value=true}
            ui.waitForIdle()
            ui.onNodeWithTag("voice-director-guidance-readout").assertExists()
            capture("voice_director_dark")
        }finally{
            account.clearRole(role)
            val edit=prefs.edit()
            for((key,value) in previous){
                when(value){
                    null->edit.remove(key)
                    is String->edit.putString(key,value)
                    is Boolean->edit.putBoolean(key,value)
                    is Long->edit.putLong(key,value)
                    else->edit.remove(key)
                }
            }
            edit.apply()
        }
    }

    @Test fun modelConfigQuietPickerAndExpandedCustomLightAndDark(){
        val ns="shot-models-${System.nanoTime()}"
        val vault=ModelVault(context,ns)
        val config=ModelConfig("shot-config","合成聊天模型","opencode-go","https://opencode.ai/inference/go/openai/v1","glm-5.3",
            128000,8192,0,thinkingMode=ThinkingMode.HIGH.key)
        val officialDir=ModelVault(context,ns).apply{vault.save(config,"synthetic-key-only")}
        officialDir.publishCatalog(listOf(ModelDirectoryEntry("glm-5.3",setOf("chat-completions"),efforts=setOf("low","high","max"),context=128000,output=8192)))
        val directory=object:ModelDirectoryClient{
            val calls=AtomicInteger(0)
            override suspend fun request(config:ModelConfig,key:String,fetchModels:Boolean):ConfigResult{
                calls.incrementAndGet();return ConfigResult.Success(emptyList())
            }
        }
        lateinit var state:ModelConfigState
        ui.activityRule.scenario.onActivity{activity->
            state=ViewModelProvider(activity,object:ViewModelProvider.Factory{
                @Suppress("UNCHECKED_CAST") override fun <T:ViewModel> create(modelClass:Class<T>):T=
                    ModelConfigState(activity.application as Application,directory,ns) as T
            })[ModelConfigState::class.java]
            state.testClient=object:TextChatClient{override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest)=TextChatResult.Success("OK")}
            activity.setContent{
                LianxuTheme(dark.value){
                    Box(Modifier.fillMaxSize().background(ChatBackground).safeDrawingPadding().imePadding()){
                        ModelConfigScreen(onBack={},state=state,initialEditConfigId=config.id)
                    }
                }
            }
        }
        ui.waitUntil(15000){state.loaded&&state.configs.any{it.id==config.id}}
        ui.waitUntil(10000){ui.onAllNodesWithTag("thinking-picker").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("thinking-picker").performScrollTo()
        ui.onNodeWithTag("thinking-custom-toggle").performScrollTo().performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("thinking-field").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("thinking-field").performScrollTo().performTextReplacement("reasoning_effort")
        ui.onNodeWithTag("thinking-value").performScrollTo().performTextReplacement("low")
        hideKeyboard()
        ui.onNodeWithTag("thinking-info").performScrollTo().performClick()
        ui.onNodeWithTag("thinking-note").performScrollTo()
        // Move the section toward the center so the expanded editor sits fully above the navigation bar.
        ui.onNodeWithTag("config-editor").performTouchInput{swipeUp(startY=height*.72f,endY=height*.58f,durationMillis=250)}
        ui.waitForIdle()
        ui.onNodeWithTag("thinking-picker").assertIsDisplayed()
        ui.onNodeWithTag("thinking-default").assertIsDisplayed()
        ui.onNodeWithTag("thinking-low").assertIsDisplayed()
        ui.onNodeWithTag("thinking-high").assertIsDisplayed().assertIsSelected()
        ui.onNodeWithTag("thinking-max").assertIsDisplayed()
        ui.onNodeWithTag("thinking-picker-arrow",useUnmergedTree=true).assertDoesNotExist()
        ui.onNodeWithTag("thinking-custom-toggle").assertIsDisplayed()
        ui.onNodeWithTag("thinking-field").assertIsDisplayed()
        capture("model-config-light")
        ui.runOnIdle{dark.value=true}
        ui.waitForIdle()
        ui.onNodeWithTag("thinking-picker").assertIsDisplayed()
        ui.onNodeWithTag("thinking-high").assertIsSelected()
        capture("model-config-dark")
        ui.runOnIdle{state.clearResult()}
        runCatching{vault.list().forEach{vault.delete(it.id)}}
        runCatching{context.getSharedPreferences(ModelCatalogStore.prefsName(ns),Context.MODE_PRIVATE).edit().clear().commit()}
        ModelCatalogCache.resetForTest()
    }
}
