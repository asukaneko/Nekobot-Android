package app.lianxu.independent

import android.graphics.Bitmap
import android.net.LocalServerSocket
import android.os.SystemClock
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.HttpsURLConnection

/** Opt-in device acceptance. The host supplies a one-use ADB socket. Only a dummy key reaches the vault. */
class BrowserPublicChatTest {
    private val modelRequests = AtomicInteger()
    @Volatile private var token = ""
    private val instrument = InstrumentationRegistry.getInstrumentation()
    private val pages = PublicPageFixture()
    private val role = "seed-lin"
    private val client = HttpsTextChatClient(HttpsConnectionFactory { url ->
        check(url.protocol == "https" && url.host == "amr-link.open-design.ai")
        File(pages.folder,"model-calls.txt").writeText(modelRequests.incrementAndGet().toString())
        val port=InstrumentationRegistry.getArguments().getString("modelTunnel")?.toInt()
        val connection=if(port==null) url.openConnection() else url.openConnection(
            java.net.Proxy(java.net.Proxy.Type.HTTP,java.net.InetSocketAddress("127.0.0.1",port)))
        connection as HttpsURLConnection
    })
    @get:Rule(order=0) val fixture = MockChatFixture(clientFactory = { object : TextChatClient {
        override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest) = client.complete(config,token,request)
        override suspend fun stream(config:ModelConfig,key:String,request:TextChatRequest,onChunk:suspend(String)->Unit) =
            client.stream(config,token,request,onChunk)
        override suspend fun streamEvents(config:ModelConfig,key:String,request:TextChatRequest,onEvent:suspend(TextStreamEvent)->Unit) =
            client.streamEvents(config,token,request,onEvent)
    } }, wrapFinalReply=false)
    @get:Rule(order=1) val ui = createAndroidComposeRule<LianxuActivity>()
    private lateinit var vm: AppState

    private fun shot(name:String) {
        ui.waitForIdle()
        SystemClock.sleep(350)
        val bitmap = instrument.uiAutomation.takeScreenshot()
        try { File(pages.folder,"$name.png").outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) } }
        finally { bitmap.recycle() }
    }

    private fun send(question:String) {
        ui.waitUntil(20000) { vm.isReadingChat(role) && vm.chatInputAvailable && !vm.summaryGuard(role,false).sendBlocked }
        ui.onNodeWithTag("message-input").performTextReplacement(question)
        ui.onNodeWithTag("send-message").performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun drawer(message:Long, host:String, picture:String) {
        val chip=ui.onNodeWithTag("reply-receipt-$message")
        val list = ui.onNode(hasScrollToIndexAction())
        list.performScrollToNode(hasTestTag("reply-receipt-$message"))
        ui.onAllNodesWithTag("reply-receipt-$message").assertCountEquals(1)
        if (picture.endsWith("-source")) shot(picture.removeSuffix("-source")+"-chat")
        chip.assertIsDisplayed().performClick()
        ui.onNodeWithTag("receipt-browser-source-0").assertTextEquals("浏览器读正文")
        ui.onNodeWithText("$host ↗").assertExists()
        shot(picture)
        ui.onNodeWithTag("receipt-close").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithTag("receipt-sheet").fetchSemanticsNodes().isEmpty() }
    }

    private fun readTurn(index:Int, url:String, question:String, expected:List<String>):Long {
        val prior=vm.researchRows.map { it.id }.toSet()
        send("请用查资料工具读取原网页 $url ，$question 请根据实际网页内容回答。")
        ui.waitUntil(300_000) {
            vm.turns.lastOrNull { it.friendId==role && it.state==TurnState.FAILED }?.let { error("聊天发送失败 ${it.failure}") }
            vm.researchRows.any { it.role==role && it.id !in prior && !it.running && it.message>0 }
        }
        val row=vm.researchRows.last { it.role==role && it.id !in prior }
        assertEquals(row.answer, "done",row.state)
        val answer=vm.messages.single { it.id==row.message }.text
        val evidence=ResearchEvidence.decode(row.evidence).single()
        File(pages.folder,"round-$index.json").writeText(JSONObject().put("answer",answer).put("evidence",evidence.json())
            .put("message",row.message).put("open",OnDemandBrowser.openPages.value).put("modelCalls",modelRequests.get()).toString(2))
        assertEquals(url,evidence.url)
        assertTrue(evidence.excerpt.startsWith("浏览器读正文："))
        expected.forEach { assertTrue(answer,answer.contains(it,true)); assertTrue(evidence.excerpt.contains(it,true)) }
        drawer(row.message,PublicWeb.url(url).host,"round-$index-source")
        return row.message
    }

    private fun closePages(label:String) {
        ui.runOnIdle { vm.open("toolbox") }
        val network=ui.onNodeWithTag("tool-card-network")
        network.assertTextContains("已开 1 页",substring=true).performClick()
        val close=ui.onNodeWithTag("net-browser-close-all")
        close.performScrollTo().assertIsDisplayed()
        shot("open-$label")
        close.performClick()
        ui.waitUntil(8000){OnDemandBrowser.openPages.value==0}
        ui.onNodeWithTag("net-browser-idle").performScrollTo().assertIsDisplayed()
        shot("closed-$label")
        ui.runOnIdle { vm.open("chat",role) }
    }

    @Test fun threeTurns() {
        val args=InstrumentationRegistry.getArguments()
        assumeTrue(args.containsKey("keySocket"))
        val originalNetwork=ToolRegistry.network
        val originalRenderer=OnDemandBrowser.rendererFactory
        val rendererCount=AtomicInteger()
        try {
            val server = LocalServerSocket(args.getString("keySocket"))
            try {
                File(pages.folder,"socket-ready").writeText(args.getString("keySocket")!!)
                server.accept().use { peer ->
                    check(peer.peerCredentials.uid in setOf(0,2000))
                    peer.outputStream.write(1)
                    peer.outputStream.flush()
                    token=peer.inputStream.bufferedReader().readLine()
                }
            } finally {
                server.close()
            }
            val transport=ToolboxNetwork(pages.wire)
            ToolRegistry.network=object : ToolboxApi by transport {
                override suspend fun search(provider:String,key:String,question:String):List<ResearchEvidence> = error("此测试只读取给定链接")
            }
            OnDemandBrowser.rendererFactory={rendererCount.incrementAndGet(); SystemBrowserPageRenderer(pages.wire)}
            ui.runOnIdle { vm=ViewModelProvider(ui.activity)[AppState::class.java] }
            ui.waitUntil(20000) { vm.ready }
            val store=vm.processing.store
            val preset=ProviderPresets.get("opendesign-go")
            val model=ModelConfig("public-chat","OpenDesign Go",preset.id,preset.base,"minimax-m4",64000,8192)
            ModelVault(instrument.targetContext,fixture.namespace,store).apply {
                save(model,"fixture-memory-key"); setPurpose(ModelPurpose.CHAT,model.id)
                save(model.copy(id="public-research"),"fixture-memory-key"); setPurpose(ModelPurpose.RESEARCH,"public-research")
            }
            runBlocking { ToolRegistry(store).apply { setSwitch("read",true);setSwitch("browser",true) };store.setPreference(ReplyDelay.KEY,"0") }
            ui.runOnIdle { vm.open("chat",role) }
            val first=readTurn(1,MDN_PAGE,"Molecule Man 的真实姓名和年龄各是什么？请保留英文姓名。",listOf("Dan Jukes","29"))
            val prior=vm.turns.map { it.id }.toSet()
            val tasks=vm.researchRows.map { it.id }.toSet()
            val opens=rendererCount.get()
            send("那他到三十岁生日还差几年？沿用你刚读过的资料，别再打开网页。")
            ui.waitUntil(180000) { vm.turns.any { it.id !in prior && it.state in setOf(TurnState.COMPLETED,TurnState.FAILED) } }
            val turn=vm.turns.last { it.id !in prior }
            assertEquals(TurnState.COMPLETED,turn.state)
            val followup=vm.messages.single { it.id==turn.assistantMessageId }.text
            File(pages.folder,"round-2.json").writeText(JSONObject().put("answer",followup).put("modelCalls",modelRequests.get())
                .put("renderersBefore",opens).put("renderersAfter",rendererCount.get()).toString(2))
            assertTrue(followup,Regex("(?:一|1|壹)\\s*年").containsMatchIn(followup))
            assertEquals(opens,rendererCount.get());assertEquals(tasks,vm.researchRows.map { it.id }.toSet())
            shot("round-2-chat")
            closePages("round2")
            val different=args.getString("second")=="docs"
            val third=if(different) readTurn(3,DOCS_PAGE,"微软这门课程有多少课？用阿拉伯数字回答。",listOf("24"))
                else readTurn(3,MDN_PAGE,"这一次请查 Madame Uppercut 的真实姓名与年龄，保留英文姓名。",listOf("Jane Wilson","39"))
            assertNotEquals(first,third)
            assertEquals(2,rendererCount.get())
            drawer(first,PublicWeb.url(MDN_PAGE).host,"round-1-reopened")
            closePages("round3")
        } finally {
            File(pages.folder,"call-count-final.txt").writeText(modelRequests.get().toString())
            token=""
            OnDemandBrowser.closeAll()
            OnDemandBrowser.rendererFactory=originalRenderer
            ToolRegistry.network=originalNetwork
            File(pages.folder,"web-requests.txt").writeText(pages.requests.joinToString("\n"))
        }
    }
}
