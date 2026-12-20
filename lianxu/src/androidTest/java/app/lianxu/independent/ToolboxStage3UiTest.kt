package app.lianxu.independent

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import java.io.ByteArrayOutputStream
import java.io.File

class ToolboxStage3UiTest {
    @get:Rule(order = 0) val fixture = MockChatFixture()
    @get:Rule(order = 1) val ui = createAndroidComposeRule<LianxuActivity>()
    private lateinit var vm: AppState
    private lateinit var registry: ToolRegistry
    private lateinit var previous: BilibiliApi
    private var probes = 0
    private var available = true
    private val id = ToolRegistry.BILIBILI

    @Before fun prepare() {
        previous = ToolRegistry.bilibili
        ToolRegistry.bilibili = object : BilibiliApi {
            override suspend fun probe() { probes++; check(available) }
            override suspend fun query(tool: String, question: String) =
                listOf(ResearchEvidence("公开视频", "https://www.bilibili.com/video/BV1xx411c7mD", "仅标题与简介（无公开字幕）：书店里的猫"))
        }
        ui.activityRule.scenario.onActivity { vm = ViewModelProvider(it)[AppState::class.java] }
        ui.waitUntil(15000) { vm.ready }
        registry = ToolRegistry(vm.processing.store)
        ui.runOnIdle { vm.open("toolbox") }
        ready("tool-card-network")
    }

    @After fun restore() { ToolRegistry.bilibili = previous }

    private fun ready(tag: String) {
        ui.waitUntil(15000) { runCatching { ui.onNodeWithTag(tag).assertIsEnabled() }.isSuccess }
    }

    private fun openAdd() {
        ui.onNodeWithTag("toolbox-list").performScrollToNode(hasTestTag("add-external-tool"))
        ui.onNodeWithTag("add-external-tool").performClick()
        ready("external-add-bilibili")
    }

    private fun shot(name: String) {
        ui.waitForIdle()
        // Dialog windows and Android's ripple run on the device clock after Compose is idle.
        android.os.SystemClock.sleep(650)
        ui.waitForIdle()
        val inst = InstrumentationRegistry.getInstrumentation()
        val folder = File(inst.targetContext.getExternalFilesDir(null), "toolbox-stage3-shots").apply { mkdirs() }
        val bitmap = inst.uiAutomation.takeScreenshot()
        try { File(folder, name + ".png").outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) } }
        finally { bitmap.recycle() }
    }

    @Test fun builtInPluginCanBeAddedCheckedDisabledAndRemoved() {
        openAdd()
        shot("bilibili-add")
        ui.onNodeWithTag("external-add-bilibili").performClick()
        ready("external-enabled")
        assertEquals(1, probes)
        ui.onNodeWithText("手机直连适配器").assertIsDisplayed()
        ui.onNodeWithText("● 已连上").assertIsDisplayed()
        ui.onNodeWithText("按 BV 号或 B 站链接读公开字幕，仅限文字").assertExists()
        shot("bilibili-detail")
        ui.onNodeWithTag("back").performClick()
        ready("tool-card-network")
        val card = "tool-plugin-" + id
        ui.onNodeWithTag("toolbox-list").performScrollToNode(hasTestTag(card))
        ui.onNodeWithTag(card).assertIsDisplayed()
        shot("bilibili-installed")
        openAdd()
        ui.onNodeWithTag("external-add-bilibili").assertTextContains("已添加", substring = true).performClick()
        ready("external-enabled")
        assertEquals(1, probes)
        available = false
        ui.onNodeWithTag("external-reconnect").performScrollTo().performClick()
        ui.waitUntil(8000) { registry.snapshot().plugins.single().status == "failed" }
        ready("external-reconnect")
        assertTrue(registry.targets().none { it.id.startsWith(id + ".") })
        available = true
        ui.onNodeWithTag("external-reconnect").performScrollTo().performClick()
        ui.waitUntil(8000) { registry.snapshot().plugins.single().status == "connected" }
        ready("external-enabled")
        ui.onNodeWithTag("external-enabled").performScrollTo().performClick()
        ui.waitUntil(8000) { registry.snapshot().plugins.single().status == "disabled" }
        ready("external-enabled")
        ui.onNodeWithText("○ 未启用").assertIsDisplayed()
        shot("bilibili-disabled")
        ui.onNodeWithTag("external-reconnect").performScrollTo().performClick()
        ui.waitUntil(8000) { ui.onAllNodesWithText("检测通过，插件仍未启用。").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(registry.targets().none { it.id.startsWith(id + ".") })
        ui.onNodeWithText("移除").performClick()
        ready("external-confirm-remove")
        shot("bilibili-remove")
        ui.onNodeWithTag("external-confirm-remove").performClick()
        ready("tool-card-network")
        openAdd()
        ui.onNodeWithTag("external-add-bilibili").assertTextContains("添加 B 站")
        assertTrue(registry.snapshot().plugins.isEmpty())
    }

    @Test fun deliveredSourceAndChatSurviveDisablingAndRemoving() = runBlocking {
        registry.addBilibili()
        val targets = registry.targets().filter { it.id.startsWith(id + ".") }
        assertEquals(BilibiliAdapter.tools.map { id + "." + it }.toSet(), targets.map { it.id }.toSet())
        val target = targets.single { it.id.endsWith("bilibili_get_video_subtitles") }
        val evidence = registry.read(target, "BV1xx411c7mD")
        val ledger = ChatLedger(vm.processing.store)
        val tasks = ResearchTasks(vm.processing.store)
        val turn = ledger.begin("seed-lin", "查一查视频", "fixture")
        val task = tasks.submit(turn, "BV1xx411c7mD", target.id, target.revision) { true }
        check(ledger.finish(turn.id, turn.attempt, "我去查查。"))
        check(tasks.claim(task, "fixture"))
        check(tasks.finish(task, "ready", "目前只有标题和简介。", evidence))
        val message = requireNotNull(tasks.deliver(task) { true })
        registry.enablePlugin(id, false)
        assertFalse(target in registry.targets())
        assertTrue(runCatching { registry.read(target, "BV1xx411c7mD") }.isFailure)
        registry.removePlugin(id)
        assertFalse(registry.targets().any { it.id.startsWith(id + ".") })
        assertEquals(evidence, ResearchEvidence.decode(requireNotNull(tasks.one(task)).evidence))
        assertEquals("目前只有标题和简介。", vm.processing.store.message(message)?.text)
    }

    @Test fun portablePreferenceRequiresNewProbeAndNeverExportsTheDeviceRegistry() = runBlocking {
        fun write(pack: BackupRepository.Export) = pack.use {
            ByteArrayOutputStream().also { bytes -> BackupArchive.write(it.root, it.files, bytes) }.toByteArray()
        }
        val key = ToolRegistry.BILIBILI_BACKUP
        val backup = vm.backup
        val old = write(backup.export())
        registry.addBilibili()
        val enabled = write(backup.export())
        backup.export("seed-lin").use { assertFalse(it.root["preferences"].asJsonObject.has(key)) }
        registry.enablePlugin(id, false)
        val disabled = write(backup.export())
        registry.removePlugin(id)
        for ((bytes, state) in listOf(enabled to "unverified", disabled to "disabled", old to "absent")) {
            BackupArchive.read(bytes.inputStream()).use { pack ->
                val prefs = pack.root["preferences"].asJsonObject
                assertFalse(prefs.has(ToolRegistry.PREF))
                assertEquals(state != "absent", prefs.has(key))
                backup.commit(backup.preview(pack, "REPLACE"), true)
            }
            assertEquals(state, registry.snapshot().plugins.singleOrNull { it.builtIn }?.status ?: "absent")
            assertFalse(registry.targets().any { it.id.startsWith(id + ".") })
            if (state == "unverified") {
                registry.reconnect(id)
                assertTrue(registry.targets().any { it.id.startsWith(id + ".") })
            }
        }
    }
}
