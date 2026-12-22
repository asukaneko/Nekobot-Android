package app.lianxu.independent

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class TheaterUiTest {
    private val plays=AtomicInteger()
    private val cancelled=AtomicBoolean()
    private val supplements=AtomicInteger()
    @get:Rule(order=0) val fixture=MockChatFixture(clientFactory={object:TextChatClient{
        override suspend fun streamEvents(config:ModelConfig,key:String,request:TextChatRequest,onEvent:suspend(TextStreamEvent)->Unit):TextChatResult{
            onEvent(TextStreamEvent.Content("流式片段"))
            return complete(config,key,request)
        }
        override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult{
            val header=request.messages.first().content
            val text=when{
                "只输出新增的后半段" in header->"灯塔亮了"+supplements.incrementAndGet()
                "从现实视角" in header->"我们一起合写了虚构的灯塔故事。"
                request.conversationId.startsWith("theater-")->if(plays.incrementAndGet()==1)try{awaitCancellation()}finally{cancelled.set(true)} else "我看见了那束光。"
                else->"{}"
            }
            return TextChatResult.Success(text)
        }
    }},wrapFinalReply=false)
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()

    private fun waitText(label:String)=ui.waitUntil(15000){ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()}
    private fun tap(label:String){waitText(label);ui.onNodeWithText(label).performClick()}
    private fun shot(name:String){
        ui.waitForIdle()
        val i=InstrumentationRegistry.getInstrumentation()
        val dir=File(i.targetContext.getExternalFilesDir(null),"theater-shots").apply{mkdirs()}
        val image=i.uiAutomation.takeScreenshot()
        try{File(dir,"$name.png").outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)}}finally{image.recycle()}
    }

    @Test fun changingRoleCancelsInFlightReply():Unit{
        lateinit var vm:AppState
        ui.activityRule.scenario.onActivity{vm=ViewModelProvider(it)[AppState::class.java]}
        ui.waitUntil(15000){vm.ready}
        val a=runBlocking{vm.theater.save("seed-lin",TheaterSettings())}
        val b=runBlocking{vm.theater.save("seed-an",TheaterSettings())}
        ui.runOnIdle{vm.open("theater","seed-lin")}
        waitText("小剧场 · 轻点改设定")
        ui.onNode(hasSetTextAction()).performTextInput("旧角色台词")
        tap("发送")
        ui.waitUntil(8000){plays.get()==1}
        ui.runOnIdle{vm.open("theater","seed-an")}
        waitText("时安")
        ui.onNode(hasSetTextAction()).performTextInput("新角色台词")
        tap("发送");waitText("我看见了那束光。")
        assertTrue(cancelled.get())
        assertNull(runBlocking{vm.theater.turns(a.id)}.single().answer)
        assertEquals("新角色台词",runBlocking{vm.theater.turns(b.id)}.single().input)
    }

    @Test fun toolboxSwitchUpdatesBadgeAndChatEntry(){
        lateinit var vm:AppState
        ui.activityRule.scenario.onActivity{vm=ViewModelProvider(it)[AppState::class.java]}
        ui.waitUntil(15000){vm.ready}
        ui.runOnIdle{vm.open("chat","seed-lin")}
        ui.waitUntil(10000){ui.onAllNodesWithTag("chat-title").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithText("剧场").assertDoesNotExist()
        fun theaterCard(label: String): SemanticsNodeInteraction {
            ui.waitUntil(10000) { ui.onAllNodesWithTag("toolbox-list").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithTag("toolbox-list").performScrollToNode(hasTestTag("tool-card-theater"))
            val card = hasTestTag("tool-card-theater") and hasText(label)
            ui.waitUntil(5000) { ui.onAllNodes(card).fetchSemanticsNodes().isNotEmpty() }
            return ui.onNode(card).assertIsDisplayed()
        }
        fun changeEntry(previous: String, next: Boolean) {
            ui.runOnIdle { vm.open("toolbox") }
            theaterCard(previous).performClick()
            val toggle = hasTestTag("theater-enabled")
            ui.waitUntil(5000) { ui.onAllNodes(toggle and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithTag("toolbox-theater-page").assertIsDisplayed()
            ui.onNode(toggle).assert(if (next) isOff() else isOn()).performClick()
            ui.waitUntil(5000) { ui.onAllNodes(toggle and if (next) isOn() else isOff()).fetchSemanticsNodes().isNotEmpty() }
            assertEquals(next, runBlocking { ToolboxPreferences.theaterEnabled(vm.processing.store) })
            if (next) shot("toolbox-theater")
            ui.onNodeWithTag("back").performClick()
            theaterCard(if (next) "已开启" else "未开启")
            if (next) shot("toolbox-list")
            ui.runOnIdle { vm.open("chat", "seed-lin") }
            ui.waitUntil(5000) { ui.onAllNodesWithTag("chat-title").fetchSemanticsNodes().isNotEmpty() }
        }
        changeEntry("未开启", true)
        waitText("剧场")
        changeEntry("已开启", false)
        ui.onNodeWithText("剧场").assertDoesNotExist()
    }

    @Test fun openExtendUndoRetryResumeAndFinish(){
        lateinit var vm:AppState
        ui.activityRule.scenario.onActivity{vm=ViewModelProvider(it)[AppState::class.java]}
        ui.waitUntil(15000){vm.ready}
        ui.runOnIdle{vm.open("chat","seed-lin")}
        ui.waitUntil(10000){ui.onAllNodesWithTag("chat-title").fetchSemanticsNodes().isNotEmpty()}
        fun refreshEntry(value: String) = runBlocking {
            vm.processing.store.setPreference(ToolboxPreferences.THEATER_KEY, value)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { vm.refreshProcessing() }
        }
        refreshEntry("1")
        waitText("剧场")
        refreshEntry("0")
        ui.waitUntil(10000){ui.onAllNodesWithText("剧场").fetchSemanticsNodes().isEmpty()}
        refreshEntry("1")
        tap("剧场");waitText("故事设定")
        ui.onNodeWithContentDescription("故事设定").performTextInput("雾港。")
        tap("让林间补充");waitText("换一版")
        ui.onNodeWithContentDescription("故事设定").assertTextContains("雾港。\n灯塔亮了1")
        tap("换一版")
        ui.waitUntil(10000){ui.onAllNodesWithText("雾港。\n灯塔亮了2").fetchSemanticsNodes().isNotEmpty()}
        tap("还原")
        ui.onNodeWithContentDescription("故事设定").assertTextContains("雾港。")
        shot("setup")
        ui.onNodeWithContentDescription("故事设定").performClick()
        ui.onNodeWithText("开始").assertIsDisplayed()
        tap("开始");waitText("小剧场 · 轻点改设定")
        ui.onNode(hasSetTextAction()).performTextInput("谁在塔上？")
        tap("发送")
        ui.waitUntil(8000){plays.get()==1}
        waitText("流式片段")
        tap("停止");tap("重试");waitText("我看见了那束光。")
        shot("dialogue")
        ui.onNode(hasSetTextAction()).performTextInput("下一幕")
        ui.onNodeWithContentDescription("返回日常").performClick()
        tap("剧场");waitText("下一幕")
        tap("结束");waitText("结束小剧场");tap("帮我总结");waitText("我们一起合写了虚构的灯塔故事。")
        shot("ending")
        tap("保存并结束");waitText("剧场")
        assertNull(runBlocking{vm.theater.session("seed-lin")})
        assertTrue(runBlocking{vm.processing.memories("seed-lin")}.any{it.manual&&it.tags==listOf("番外故事")})
    }
}
