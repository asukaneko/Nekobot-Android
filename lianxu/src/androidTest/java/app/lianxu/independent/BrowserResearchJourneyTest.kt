package app.lianxu.independent

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.semantics.SemanticsActions
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModelProvider
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

@SdkSuppress(minSdkVersion=29)
class BrowserResearchJourneyTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val live = InstrumentationRegistry.getArguments().getString("stage4LiveModel") == "yes"
    private val role = "seed-lin"
    private val site = Stage4HttpsFixture()
    private val expected = "松果七号"

    @get:Rule(order=0) val fixture = MockChatFixture(clientFactory = {
        if (live) HttpsTextChatClient() else object : TextChatClient {
            override suspend fun complete(config: ModelConfig, key: String, request: TextChatRequest): TextChatResult {
                syntheticCompanionStage(request)?.let { return it }
                val guide = request.messages.first().content
                val input = request.messages.last().content
                val note = request.researchNote()
                if (guide.startsWith("[research.review]")) {
                    check(expected in input && "浏览器读正文" in input)
                    return TextChatResult.Success("夜读会在二楼枫叶阅览室，口令是松果七号。")
                }
                if (note != null) {
                    check(expected in note)
                    return TextChatResult.Success("夜读会在二楼枫叶阅览室，口令是松果七号。")
                }
                if (request.tools.any { toolNameOf(it) == ResearchRuntime.TOOL } && site.url in request.latestUserText()) {
                    val args = JSONObject().put("source","read").put("question",site.url)
                    return TextChatResult.Success("",listOf(ChatToolCall("browser-read",ResearchRuntime.TOOL,args.toString())))
                }
                return TextChatResult.Success("我去查一下，查到后告诉你。")
            }
        }
    },wrapFinalReply=false)
    @get:Rule(order=1) val ui = createAndroidComposeRule<LianxuActivity>()

    private val folder get() = File(inst.targetContext.getExternalFilesDir(null),
        "toolbox-stage4-shots/" + if(live) "live-model" else "controlled-chat").apply { mkdirs() }

    private fun shot(name: String) {
        ui.waitForIdle()
        SystemClock.sleep(600)
        val bitmap = inst.uiAutomation.takeScreenshot()
        try { File(folder,"$name.png").outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) } }
        finally { bitmap.recycle() }
    }

    @Test fun dynamicEvidenceReturnsToTheConversationAndClosingAllPagesKeepsTheSwitchOn() {
        lateinit var vm: AppState
        val originalApi=ToolRegistry.network
        val originalRenderer=OnDemandBrowser.rendererFactory
        val report=JSONObject()
        try {
            ui.runOnIdle { vm=ViewModelProvider(ui.activity)[AppState::class.java] }
            ui.waitUntil(20_000){ vm.ready }
            check(OnDemandBrowser.available(ui.activity)) { "A maintained WebView provider is required for this acceptance test" }
            ToolRegistry.network=ToolboxNetwork(site.wire)
            OnDemandBrowser.rendererFactory={SystemBrowserPageRenderer(site.wire)}
            val store=vm.processing.store
            val vault=ModelVault(inst.targetContext,fixture.namespace,store)
            if(live) {
                val file=File(inst.targetContext.filesDir,"stage4-test-model")
                val secret=try { file.readText().trim() } finally { file.delete() }
                val p=ProviderPresets.get("opendesign-go")
                val model=ModelConfig("browser-main","OpenDesign Go",p.id,p.base,"minimax-m4",64000,8192)
                vault.save(model,secret);vault.setPurpose(ModelPurpose.CHAT,model.id)
                vault.save(model.copy(id="browser-helper"),secret);vault.setPurpose(ModelPurpose.RESEARCH,"browser-helper")
                runBlocking {
                    assertEquals(model.id, vm.modelAccess.credential(ModelPurpose.CHAT)?.config?.id)
                    assertEquals("browser-helper", vm.modelAccess.researchCredential()?.config?.id)
                }
            }
            val registry=ToolRegistry(store)
            runBlocking {
                registry.setSwitch("read",true);registry.setSwitch("browser",true);store.setPreference(ReplyDelay.KEY,"0")
            }
            ui.runOnIdle { vm.open("chat",role) }
            ui.waitUntil(20_000){vm.isReadingChat(role) && vm.chatInputAvailable && !vm.summaryGuard(role,false).sendBlocked}
            val question = "请读一下 "+site.url+" 的夜读会公告，告诉我入场口令。请先读取原链接。"
            val input=ui.onNodeWithTag("message-input")
            input.performTextReplacement(question)
            input.assertTextContains(question,substring=true)
            val send=ui.onNodeWithTag("send-message")
            ui.waitUntil(8000) { runCatching { send.assertIsEnabled() }.isSuccess }
            send.performSemanticsAction(SemanticsActions.OnClick)
            ui.runOnIdle { val a=ui.activity;WindowCompat.getInsetsController(a.window,a.window.decorView).hide(WindowInsetsCompat.Type.ime()) }
            ui.waitUntil(if(live) 300_000 else 70_000){
                vm.turns.lastOrNull { it.friendId==role && it.state==TurnState.FAILED }?.let {
                    error("聊天发送失败 " + it.failure)
                }
                vm.researchRows.any{it.role==role && !it.running && it.message>0}
            }
            val task=vm.researchRows.last{it.role==role}
            val answer=vm.messages.single{it.id==task.message}.text
            report.put("state",task.state).put("source",task.backend).put("answer",answer)
            assertEquals("done",task.state)
            assertTrue(expected in answer)
            val evidence = ResearchEvidence.decode(task.evidence).single()
            assertEquals(site.url,evidence.url)
            assertTrue(evidence.excerpt.startsWith("浏览器读正文：") && expected in evidence.excerpt)
            report.put("evidence",evidence.json()).put("requests",org.json.JSONArray(site.requests)).put("openBefore",OnDemandBrowser.openPages.value)
            assertTrue(site.requests.count { it.startsWith("GET /article HTTP") } >= 2)
            assertTrue(site.requests.any { it.startsWith("GET /article.js ") })
            assertTrue(site.requests.any { it.startsWith("GET /article.css ") })
            assertTrue(site.requests.any { it.startsWith("GET /notice.json ") })
            val chip=ui.onNodeWithTag("reply-receipt-"+task.message)
            repeat(4) {
                if(!runCatching {chip.assertIsDisplayed()}.isSuccess) ui.onNode(hasScrollToIndexAction()).performTouchInput{swipeUp()}
            }
            chip.assertIsDisplayed();shot("chat")
            chip.performClick()
            ui.onNodeWithTag("receipt-browser-source-0").assertTextEquals("浏览器读正文").assertIsDisplayed()
            shot("source")
            ui.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            ui.runOnIdle { vm.open("toolbox") }
            val network=ui.onNodeWithTag("tool-card-network")
            network.assertTextContains("已开 1 页",substring=true);shot("toolbox")
            network.performClick()
            val close=ui.onNodeWithTag("net-browser-close-all")
            close.performScrollTo().assertIsDisplayed();shot("open");close.performClick()
            ui.waitUntil(8000){OnDemandBrowser.openPages.value==0}
            ui.onNodeWithTag("net-browser-idle").performScrollTo().assertIsDisplayed()
            assertTrue(registry.snapshot().browser)
            shot("closed")
            report.put("openAfter",OnDemandBrowser.openPages.value).put("ok",true)
        } finally {
            OnDemandBrowser.closeAll()
            OnDemandBrowser.rendererFactory=originalRenderer
            ToolRegistry.network=originalApi
            report.put("http", org.json.JSONArray(site.requests))
            if (!report.optBoolean("ok")) ui.activityRule.scenario.onActivity { activity ->
                val state=ViewModelProvider(activity)[AppState::class.java]
                report.put("turns", state.turns.map { it.state.name + "/" + it.failure }.joinToString())
                report.put("tasks", state.researchRows.map { it.backend + "/" + it.state + "/" + it.steps }.joinToString())
                report.put("messages", state.messages.count { it.friendId==role })
            }
            File(folder,"journey.json").writeText(report.toString(2))
            site.close()
        }
    }
}
