package app.lianxu.independent

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class BrowserStage4UiTest {
    @get:Rule(order=0) val fixture=MockChatFixture()
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()
    private val inst get()=InstrumentationRegistry.getInstrumentation()

    private fun ready(tag:String) {
        ui.waitUntil(15_000) { runCatching { ui.onNodeWithTag(tag).assertIsEnabled() }.isSuccess }
    }

    private fun shot(dark:Boolean,name:String,group:String=if(dark)"dark" else "light") {
        ui.waitForIdle()
        SystemClock.sleep(650)
        ui.waitForIdle()
        val folder=File(inst.targetContext.getExternalFilesDir(null),"toolbox-stage4-shots/$group")
        check(folder.mkdirs() || folder.isDirectory)
        val bitmap=inst.uiAutomation.takeScreenshot()
        try { File(folder,"$name.png").outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) } }
        finally { bitmap.recycle() }
    }

    private fun openNetwork():AppState {
        lateinit var vm:AppState
        ui.runOnIdle { vm=ViewModelProvider(ui.activity)[AppState::class.java] }
        ui.waitUntil(20_000) { vm.ready }
        ui.runOnIdle { vm.open("toolbox") }
        ready("tool-card-network")
        ui.onNodeWithTag("tool-card-network").performClick()
        ready("net-switch-browser")
        return vm
    }

    @SdkSuppress(maxSdkVersion=28)
    @Test fun oldProviderExplainsStaticFallback() {
        openNetwork()
        ui.onNodeWithTag("net-switch-browser").assertIsOff().performClick()
        ready("net-browser-auto-repair")
        ui.onNodeWithTag("net-browser-unavailable").performScrollTo().assertIsDisplayed()
        shot(false,"old-provider","api26")
    }

    @SdkSuppress(minSdkVersion=29)
    @Test fun light()=exercise(false)

    @SdkSuppress(minSdkVersion=29)
    @Test fun dark()=exercise(true)

    private fun exercise(dark:Boolean) {
        val vm=openNetwork()
        val registry=ToolRegistry(vm.processing.store)
        ui.activityRule.scenario.onActivity { activity -> activity.setContent { LianxuTheme(dark) { Lianxu(vm) } } }
        ready("net-switch-browser")
        ui.onNodeWithTag("net-switch-browser").assertIsOff().performClick()
        ready("net-browser-auto-repair")
        ui.onNodeWithTag("net-browser-limit-1").assertIsSelected()
        for(limit in listOf(3,2)) {
            val tag="net-browser-limit-$limit"
            ready(tag)
            ui.onNodeWithTag(tag).performClick()
            ui.waitUntil(4000) { registry.snapshot().browserMaxPages==limit }
            ready(tag)
            ui.onNodeWithTag(tag).assertIsSelected()
        }
        val repair=ui.onNodeWithTag("net-browser-auto-repair")
        repair.assertIsOn().performClick()
        ui.waitUntil(4000){ !registry.snapshot().browserAutoRepair }
        ready("net-browser-auto-repair")
        repair.assertIsOff().performClick()
        ui.waitUntil(4000){ registry.snapshot().browserAutoRepair }
        ready("net-browser-auto-repair")
        ui.onNodeWithTag("net-browser-idle").performScrollTo().assertIsDisplayed()
        shot(dark,"network-idle")

        val previous=OnDemandBrowser.rendererFactory
        try {
            Stage4HttpsFixture().use { site ->
                OnDemandBrowser.rendererFactory={ SystemBrowserPageRenderer(site.wire) }
                val role="seed-lin"
                val evidence=runBlocking {
                    OnDemandBrowser.read("browser-ui",role,site.url,OnDemandBrowser.generation,2,true){ true }
                }
                assertTrue(evidence.excerpt.startsWith("浏览器读正文："))
                val close=ui.onNodeWithTag("net-browser-close-all")
                ready("net-browser-close-all")
                close.performScrollTo().assertIsDisplayed()
                ui.onNodeWithText("当前打开 1 个网页").assertIsDisplayed()
                shot(dark,"network-active")
                ui.onNodeWithTag("back").performClick()
                ready("tool-card-network")
                val networkCard=ui.onNodeWithTag("tool-card-network")
                networkCard.assertTextContains("已开 1 页").assertTextContains("搜索、正文、按需浏览器 · 已开 1 页",substring=true)
                shot(dark,"toolbox-active")
                networkCard.performClick()
                ready("net-browser-close-all")
                close.performScrollTo().performClick()
                ui.waitUntil(4000){ OnDemandBrowser.openPages.value==0 }
                ui.onNodeWithTag("net-browser-idle").performScrollTo().assertIsDisplayed()
                ui.onNodeWithTag("net-switch-browser").assertIsOn()
                assertTrue(registry.snapshot().browser)
                verifySourceSheet(vm,role,evidence,dark)
            }
        } finally {
            OnDemandBrowser.closeAll()
            OnDemandBrowser.rendererFactory=previous
        }
    }

    private fun verifySourceSheet(vm:AppState,role:String,source:ResearchEvidence,dark:Boolean) {
        val published=runBlocking {
            val store=vm.processing.store
            val ledger=ChatLedger(store)
            val turn=ledger.begin(role,"帮我看一下这个动态文档页。","fixture")
            val tasks=ResearchTasks(store)
            val id=tasks.submit(turn,source.url,"public","fixture"){ true }
            check(tasks.claim(id,"fixture"))
            check(tasks.finish(id,"ready","我读到了这页的正文，来源在下面。",listOf(source)))
            check(ledger.finish(turn.id,turn.attempt,"我去看一下。"))
            requireNotNull(tasks.deliver(id){ true }).also { tasks.notified(id) }
        }
        ui.runOnIdle { vm.foreground(); vm.open("chat",role) }
        ui.waitUntil(20_000){ vm.researchRows.any { it.message==published } }
        val chip=ui.onNodeWithTag("reply-receipt-$published")
        chip.performScrollTo().performClick()
        ui.onNodeWithTag("receipt-browser-source-0").assertTextEquals("浏览器读正文").assertIsDisplayed()
        ui.onNode(hasText(source.title) and hasAnyAncestor(hasTestTag("research-sources"))).assertIsDisplayed()
        shot(dark,"browser-source")
    }
}
