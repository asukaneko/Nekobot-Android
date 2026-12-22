package app.lianxu.independent

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import org.junit.*
import org.junit.Assert.*

class ToolboxStage2UiTest {
    @get:Rule(order=0) val fixture=MockChatFixture()
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()
    private lateinit var vm:AppState
    private lateinit var registry:ToolRegistry
    private lateinit var previous:ToolboxApi
    private var allowMcp=false
    private var gate:CompletableDeferred<Unit>?=null
    private val searchProviders=mutableListOf<String>()

    @Before fun prepare(){
        previous=ToolRegistry.network
        ToolRegistry.network=object:ToolboxApi{
            override suspend fun search(provider:String,key:String,question:String):List<ResearchEvidence>{
                assertEquals("fixture-"+provider,key)
                searchProviders.add(provider)
                return listOf(ResearchEvidence("城市书店","https://example.org/books","周六开放"))
            }
            override suspend fun read(url:String):List<ResearchEvidence> = error("No page reads in UI settings")
            override suspend fun inspectMcp(endpoint:String):List<String>{
                gate?.await()
                check(allowMcp)
                return listOf("read_public_page")
            }
            override suspend fun queryMcp(endpoint:String,tool:String,question:String):List<ResearchEvidence> = error("No tool calls in settings")
        }
        ui.activityRule.scenario.onActivity{vm=ViewModelProvider(it)[AppState::class.java]}
        ui.waitUntil(15000){vm.ready}
        registry=ToolRegistry(vm.processing.store)
        ui.runOnIdle{vm.open("toolbox")}
        waitEnabled("tool-card-network")
    }
    @After fun restore(){ gate?.complete(Unit);ToolRegistry.network=previous }
    private fun waitEnabled(tag:String){
        ui.waitUntil(10000){runCatching{ui.onNodeWithTag(tag).assertIsEnabled();true}.getOrDefault(false)}
    }
    private fun scrollList(tag:String)=ui.onNodeWithTag("toolbox-list").performScrollToNode(hasTestTag(tag))
    private fun shot(name:String){
        ui.waitForIdle()
        val i=InstrumentationRegistry.getInstrumentation()
        val folder=File(i.targetContext.getExternalFilesDir(null),"toolbox-stage2-shots").apply{mkdirs()}
        i.uiAutomation.takeScreenshot().let{bitmap->
            try{File(folder,"$name.png").outputStream().use{assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}}
            finally{bitmap.recycle()}
        }
    }
    @Test fun switchesAndSeparateProviderKeysPersistAndTestSelectedProvider(){
        shot("01-toolbox")
        ui.onNodeWithTag("tool-card-network").performClick()
        waitEnabled("net-switch-read")
        val wasRead=registry.snapshot().read
        ui.onNodeWithTag("net-switch-read").performClick()
        ui.waitUntil(5000){registry.snapshot().read!=wasRead}
        shot("02-network")
        ui.onNodeWithText("静态正文读不到时，临时打开公开网页读取").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("仅读取公开内容",substring=true).performScrollTo().assertIsDisplayed()
        shot("03-browser-scope")
        ui.onNodeWithTag("net-search-config").performScrollTo().performClick()
        for(provider in listOf("bocha","tavily")){
            ui.onNodeWithTag("net-provider-"+provider).performClick()
            waitEnabled("net-provider-key")
            ui.waitUntil(5000){registry.snapshot().provider==provider}
            ui.onNodeWithTag("net-provider-key").performTextInput("fixture-"+provider)
            ui.onNodeWithTag("net-save-key").performScrollTo().performClick()
            waitEnabled("net-test-search")
            ui.onNodeWithTag("net-test-search").performScrollTo().performClick()
            ui.waitUntil(5000){ui.onAllNodesWithText("测试完成，收到 1 条搜索结果").fetchSemanticsNodes().isNotEmpty()}
        }
        assertEquals(listOf("bocha","tavily"),searchProviders)
        assertTrue(registry.snapshot().keyed.containsAll(searchProviders))
        shot("04-provider")
        ui.onNodeWithContentDescription("关闭").performClick()
        ui.onNodeWithTag("back").performClick()
        waitEnabled("tool-card-network")
        ui.onNodeWithTag("tool-card-network").performClick()
        waitEnabled("net-switch-read")
        if(wasRead)ui.onNodeWithTag("net-switch-read").assertIsOff() else ui.onNodeWithTag("net-switch-read").assertIsOn()
    }
    @Test fun systemBackAndNotificationNavigateAwayFromToolPages(){
        ui.onNodeWithTag("tool-card-network").performClick()
        waitEnabled("net-switch-read")
        val inst=InstrumentationRegistry.getInstrumentation()
        inst.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        waitEnabled("tool-card-network")
        assertEquals("toolbox",vm.page)
        allowMcp=true
        val tool=kotlinx.coroutines.runBlocking { registry.addPlugin("书讯","https://example.org/catalog") }
        ui.runOnIdle{vm.open("toolbox-plugin",tool.id)}
        waitEnabled("external-enabled")
        inst.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        waitEnabled("tool-card-network")
        val tag="tool-plugin-"+tool.id
        scrollList(tag)
        ui.onNodeWithTag(tag).performClick()
        waitEnabled("external-enabled")
        val target=kotlinx.coroutines.runBlocking{vm.processing.store.messagesFor("seed-lin").first()}
        ui.activityRule.scenario.onActivity{activity->
            activity.startActivity(android.content.Intent(activity,LianxuActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(CompanionNotifications.ROLE,target.friendId)
                .putExtra(CompanionNotifications.MESSAGE,target.id))
        }
        ui.waitUntil(10000){vm.page=="chat" && vm.activeId==target.friendId}
        ui.onNodeWithTag("chat-history").assertIsDisplayed()
        ui.onNodeWithText(target.text).assertExists()
    }
    @Test fun pluginHandshakeBeforeInsertRetryDisableReconnectAndRemove(){
        scrollList("add-external-tool")
        ui.onNodeWithTag("add-external-tool").performClick()
        shot("05-plugin-add")
        ui.onNodeWithTag("external-source-url").performClick()
        ui.onNodeWithTag("external-endpoint").performTextInput("https://example.org/mcp")
        ui.onNodeWithTag("external-name").performTextInput("公开书讯")
        ui.onNodeWithTag("external-connect").performClick()
        ui.waitUntil(7000){ui.onAllNodesWithTag("external-add-error").fetchSemanticsNodes().isNotEmpty()}
        assertTrue(registry.snapshot().plugins.isEmpty())
        shot("06-plugin-error")
        allowMcp=true
        gate=CompletableDeferred()
        ui.onNodeWithTag("external-connect").performClick()
        ui.onNodeWithTag("external-connect").assertTextContains("正在连接…")
        shot("07-connecting")
        gate!!.complete(Unit)
        gate=null
        ui.waitUntil(8000){registry.snapshot().plugins.size==1}
        val id=registry.snapshot().plugins.single().id
        val tag="tool-plugin-"+id
        ui.waitUntil(5000){ui.onAllNodesWithTag("external-connect").fetchSemanticsNodes().isEmpty()}
        scrollList(tag)
        shot("08-external")
        ui.onNodeWithTag(tag).performClick()
        waitEnabled("external-enabled")
        ui.onNodeWithText("read_public_page").assertExists()
        shot("09-plugin-connected")
        ui.onNodeWithTag("external-enabled").performClick()
        ui.waitUntil(5000){registry.snapshot().plugins.single().status=="disabled"}
        ui.onNodeWithTag("external-enabled").assertIsOff()
        shot("10-plugin-disabled")
        ui.onNodeWithTag("external-enabled").performClick()
        ui.waitUntil(5000){registry.snapshot().plugins.single().status=="connected"}
        waitEnabled("external-reconnect")
        allowMcp=false
        gate=CompletableDeferred()
        ui.onNodeWithTag("external-reconnect").performScrollTo().performClick()
        ui.waitUntil(5000){registry.snapshot().plugins.single().status=="connecting"}
        ui.onNodeWithText("● 正在连接…").performScrollTo().assertIsDisplayed()
        shot("10b-plugin-connecting")
        gate!!.complete(Unit)
        gate=null
        ui.waitUntil(5000){registry.snapshot().plugins.single().status=="failed"}
        waitEnabled("external-reconnect")
        shot("11-plugin-failed")
        allowMcp=true
        ui.onNodeWithTag("external-reconnect").performClick()
        ui.waitUntil(5000){registry.snapshot().plugins.single().status=="connected"}
        // The registry has committed the handshake before the UI has reloaded the status and re-enabled actions.
        val remove=ui.onNodeWithText("移除")
        ui.waitUntil(5000){runCatching{remove.assertIsEnabled()}.isSuccess}
        remove.performClick()
        waitEnabled("external-confirm-remove")
        ui.onNodeWithText("移除插件不会删除以前的聊天记录。").assertIsDisplayed()
        shot("12-plugin-remove")
        ui.onNodeWithTag("external-confirm-remove").performClick()
        ui.waitUntil(5000){registry.snapshot().plugins.isEmpty()}
        waitEnabled("tool-card-network")
    }

    private fun captureFullScreen(name:String){
        ui.waitForIdle()
        val i=InstrumentationRegistry.getInstrumentation()
        val bitmap=checkNotNull(i.uiAutomation.takeScreenshot())
        try {
            assertEquals(1080,bitmap.width)
            assertEquals(2400,bitmap.height)
            File(i.targetContext.filesDir,"$name.png").outputStream().use {
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))
            }
        } finally { bitmap.recycle() }
    }

    @Test fun networkPagePutsSearchKeyFirstAndGuidesBothProvidersWithCopy(){
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val clipboard=context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        ui.onNodeWithTag("tool-card-network").performClick()
        waitEnabled("net-search-config")
        waitEnabled("net-switch-search")

        ui.onNodeWithText("查资料").assertIsDisplayed()
        ui.onNodeWithTag("net-switch-browser").assertIsDisplayed()
        ui.onNodeWithTag("net-switch-read").assertIsDisplayed()
        ui.onNodeWithText("未读原文",substring=true).assertDoesNotExist()
        ui.onNodeWithTag("net-search-status",useUnmergedTree=true).assertTextEquals("待填写")

        val keyBounds=ui.onNodeWithTag("net-search-config").getUnclippedBoundsInRoot()
        val switchBounds=ui.onNodeWithTag("net-switch-search").getUnclippedBoundsInRoot()
        assertTrue("net-search-config ($keyBounds) should be immediately below net-switch-search ($switchBounds)",
            switchBounds.bottom <= keyBounds.top && keyBounds.bottom <= ui.onNodeWithTag("net-switch-read").getUnclippedBoundsInRoot().top)
        captureFullScreen("network-page-top-key")

        ui.onNodeWithTag("net-search-config").performClick()
        waitEnabled("net-provider-key")
        ui.onNodeWithText("博查开放平台（新手 3 步）").assertIsDisplayed()
        ui.onNodeWithTag("net-provider-url").assertTextEquals("https://open.bochaai.com")
        ui.onNodeWithText("国内直连 · 中文更准").assertIsDisplayed()
        ui.onNodeWithText("海外资料 · 有免费额度").assertIsDisplayed()
        ui.onNodeWithText("API KEY 管理",substring=true).assertIsDisplayed()
        captureFullScreen("network-sheet-bocha")

        ui.onNodeWithTag("net-provider-tavily").performClick()
        ui.waitUntil(5000){registry.snapshot().provider=="tavily"}
        ui.waitUntil(5000){ui.onAllNodesWithText("Tavily 控制台（新手 3 步）").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("net-provider-url").assertTextEquals("https://app.tavily.com")
        ui.onNodeWithText("tvly-",substring=true).assertIsDisplayed()
        captureFullScreen("network-sheet-tavily")

        ui.onNodeWithTag("net-provider-copy-url").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithText("已复制官网地址").fetchSemanticsNodes().isNotEmpty()}
        assertEquals("https://app.tavily.com",clipboard.primaryClip?.getItemAt(0)?.text?.toString())

        ui.onNodeWithTag("net-provider-bocha").performClick()
        ui.waitUntil(5000){registry.snapshot().provider=="bocha"}
        ui.onNodeWithTag("net-provider-copy-url").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithText("已复制官网地址").fetchSemanticsNodes().isNotEmpty()}
        assertEquals("https://open.bochaai.com",clipboard.primaryClip?.getItemAt(0)?.text?.toString())

        ui.onNodeWithTag("net-provider-tavily").performClick()
        ui.waitUntil(5000){registry.snapshot().provider=="tavily"}
        ui.onNodeWithTag("net-provider-key").performTextInput("fixture-tavily")
        ui.onNodeWithTag("net-save-key").performScrollTo().performClick()
        waitEnabled("net-test-search")
        ui.onNodeWithTag("net-test-search").performScrollTo().performClick()
        ui.waitUntil(5000){ui.onAllNodesWithText("测试完成，收到 1 条搜索结果").fetchSemanticsNodes().isNotEmpty()}

        ui.onNodeWithContentDescription("关闭").performClick()
        ui.waitUntil(5000){
            runCatching { ui.onNodeWithTag("net-search-status",useUnmergedTree=true).assertTextEquals("已保存"); true }.getOrDefault(false)
        }

        ui.onNodeWithTag("net-search-config").performClick()
        waitEnabled("net-clear-key")
        ui.onNodeWithTag("net-clear-key").performScrollTo().performClick()
        ui.onNodeWithText("清除").performClick()
        ui.waitUntil(5000){"tavily" !in registry.snapshot().keyed}
        ui.onNodeWithContentDescription("关闭").performClick()
        ui.waitUntil(5000){
            runCatching { ui.onNodeWithTag("net-search-status",useUnmergedTree=true).assertTextEquals("待填写"); true }.getOrDefault(false)
        }
    }
}
