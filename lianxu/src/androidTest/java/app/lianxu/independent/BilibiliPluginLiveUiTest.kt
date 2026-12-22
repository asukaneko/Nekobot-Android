package app.lianxu.independent

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource

class BilibiliPluginLiveUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val namespace = "stage3-plugin-live-" + System.nanoTime()
    private val database = "$namespace.db"

    @get:Rule(order = 0)
    val sandbox: ExternalResource = object : ExternalResource() {
        private lateinit var previousDatabase: String
        private lateinit var previousVault: String
        private lateinit var previousAdapter: BilibiliApi

        override fun before() {
            assumeTrue(InstrumentationRegistry.getArguments().getString("stage3PluginLive") == "yes")
            previousDatabase = AppServices.databaseName
            previousVault = AppServices.vaultNamespace
            previousAdapter = ToolRegistry.bilibili
            AppServices.databaseName = database
            AppServices.vaultNamespace = namespace
            initializeTestModule(context)
            ToolRegistry.bilibili = BilibiliAdapter()
            seedLegacyTestRoles(context, database)
            Store(context, database).use { store ->
                val code = InstalledBuild.read(context).versionCode
            }
        }

        override fun after() {
            ToolRegistry.bilibili = previousAdapter
            AppServices.databaseName = previousDatabase
            AppServices.vaultNamespace = previousVault
            LianxuModule.roles.store.close()
            context.deleteDatabase(database)
        }
    }

    @get:Rule(order = 1) val ui = createAndroidComposeRule<LianxuActivity>()

    private fun ready(tag: String) {
        ui.waitUntil(15000) { runCatching { ui.onNodeWithTag(tag).assertIsEnabled() }.isSuccess }
    }

    @Test fun addRecheckDisableAndRemoveOverPublicNetwork() {
        lateinit var vm: AppState
        ui.activityRule.scenario.onActivity { vm = ViewModelProvider(it)[AppState::class.java] }
        ui.waitUntil(20000) { vm.ready }
        ui.runOnIdle { vm.open("toolbox") }
        val registry = ToolRegistry(vm.processing.store)
        assertTrue(registry.snapshot().plugins.isEmpty())
        ready("tool-card-network")
        ui.onNodeWithTag("toolbox-list").performScrollToNode(hasTestTag("add-external-tool"))
        ui.onNodeWithTag("add-external-tool").performClick()
        ready("external-add-bilibili")
        ui.onNodeWithTag("external-add-bilibili").assertIsEnabled().performClick()
        val id = ToolRegistry.BILIBILI
        fun revision() = registry.targets().firstOrNull { it.id.startsWith(id + ".") }?.revision
        ui.waitUntil(60000) { revision() != null }
        val firstRevision = requireNotNull(revision())
        ready("external-enabled")
        ui.onNodeWithText("● 已连上").assertIsDisplayed()
        ui.onNodeWithTag("external-reconnect").performScrollTo().performClick()
        ui.waitUntil(60000) { revision()?.let { it != firstRevision } == true }
        ready("external-enabled")
        ui.onNodeWithText("手机直连适配器").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("● 已连上").assertIsDisplayed()
        assertEquals(BilibiliAdapter.tools.size, registry.targets().count { it.id.startsWith(id + ".") })
        ui.waitForIdle()
        val file = File(context.getExternalFilesDir(null), "toolbox-stage3-shots/live-plugin-detail.png")
        file.parentFile!!.mkdirs()
        val screenshot = instrumentation.uiAutomation.takeScreenshot()
        try {
            file.outputStream().use { assertTrue(screenshot.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally { screenshot.recycle() }

        ui.onNodeWithTag("external-enabled").performScrollTo().performClick()
        ui.waitUntil(10000) { registry.snapshot().plugins.singleOrNull()?.status == "disabled" }
        ready("external-enabled")
        ui.onNodeWithText("○ 未启用").assertIsDisplayed()
        assertNull(revision())
        ui.onNodeWithText("移除").performClick()
        ui.onNodeWithTag("external-confirm-remove").performClick()
        ui.waitUntil(10000) { registry.snapshot().plugins.isEmpty() }
        ready("tool-card-network")
        ui.onNodeWithTag("toolbox-list").performScrollToNode(hasTestTag("add-external-tool"))
        ui.onNodeWithTag("add-external-tool").performClick()
        ui.onNodeWithTag("external-add-bilibili").assertTextContains("添加 B 站").assertIsEnabled()
    }
}
