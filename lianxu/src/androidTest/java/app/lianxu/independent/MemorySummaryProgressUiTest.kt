package app.lianxu.independent

import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

/** 总结追平分批进度卡：合成慢速总结 + 真实 LianxuActivity 实屏留档。 */
class MemorySummaryProgressUiTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private val summaryClientFactory = {
        object : TextChatClient {
            override suspend fun complete(config: ModelConfig, key: String, request: TextChatRequest): TextChatResult {
                val last = request.messages.last().content
                if ("target_dialogue" in last) {
                    delay(1200)
                    val data = JSONObject(last)
                    val batch = data.getString("batch_id")
                    val cid = data.getString("character_id")
                    return TextChatResult.Success(
                        JSONObject().put("type", "complete").put("batch_id", batch).put("character_id", cid)
                            .put("operation_count", 0).put("complete", true).put("end_marker", batch).toString()
                    )
                }
                syntheticCompanionStage(request)?.let { return it }
                return TextChatResult.Success("【Mock API 测试】" + request.latestUserText())
            }
        }
    }

    @get:Rule(order = 0)
    val fixture = MockChatFixture(clientFactory = summaryClientFactory)

    @get:Rule(order = 1)
    val ui = createAndroidComposeRule<LianxuActivity>()

    private fun app(): AppState {
        lateinit var v: AppState
        ui.activityRule.scenario.onActivity { v = ViewModelProvider(it)[AppState::class.java] }
        return v
    }

    private fun seed(role: String, rounds: Int) {
        val vm = app()
        ui.waitUntil(15000) { vm.ready }
        runBlocking {
            vm.processing.store.add(listOf(Friend(role, "合成追平", "合成数据")), false)
            val ledger = ChatLedger(vm.processing.store)
            repeat(rounds) {
                val t = ledger.begin(role, "第${it + 1}轮原话", "fixture")
                check(ledger.finish(t.id, t.attempt, "第${it + 1}轮回复"))
            }
            ModelVault(context, fixture.namespace).setPurpose(ModelPurpose.MEMORY, "fixture")
            vm.refreshProcessing()
        }
    }

    private fun openMaintenance(role: String) {
        val vm = app()
        ui.runOnIdle { vm.open("detail", role) }
        ui.onNodeWithTag("role-memory-open").performScrollTo().performClick()
        ui.waitUntil(15000) { ui.onAllNodesWithTag("memory-timeline").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("memory-maintenance").performClick()
        ui.waitUntil(15000) { ui.onAllNodesWithTag("memory-task-status").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun shot(name: String) {
        Thread.sleep(400)
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        val dir = File(context.getExternalFilesDir(null), "research-130").apply { mkdirs() }
        try {
            File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun multiBatchCatchUpShowsProgressCardAndClearsOnDone() {
        val role = "progress-light"
        seed(role, 120)
        val vm = app()
        ui.runOnIdle { vm.retryMemory(role) }
        openMaintenance(role)
        ui.waitUntil(20000) {
            ui.onAllNodesWithTag("memory-summary-progress").fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithTag("memory-summary-progress").assertIsDisplayed()
        ui.onNodeWithText("正在总结第 1 批", substring = true).assertIsDisplayed()
        ui.waitUntil(30000) {
            ui.onAllNodesWithText("正在总结第 3 批", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        ui.waitUntil(20000) {
            ui.onAllNodesWithText("已落库", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        Thread.sleep(300)
        shot("summary-progress-light")
        ui.waitUntil(120000) {
            vm.processing.store.memorySummary.roles.value.isEmpty() &&
                ui.onAllNodesWithTag("memory-summary-progress").fetchSemanticsNodes().isEmpty()
        }
        assertTrue(runBlocking { vm.processing.recentSources(role).size } <= AdaptiveContext.TARGET_ROUNDS)
    }

    @Test fun stopDuringCatchUpClearsProgressCard() {
        val role = "progress-stop"
        seed(role, 120)
        val vm = app()
        ui.runOnIdle { vm.retryMemory(role) }
        openMaintenance(role)
        ui.waitUntil(20000) {
            ui.onAllNodesWithTag("memory-summary-progress").fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithTag("memory-stop").performClick()
        ui.waitUntil(20000) {
            vm.processing.store.memorySummary.roles.value.isEmpty() &&
                ui.onAllNodesWithTag("memory-summary-progress").fetchSemanticsNodes().isEmpty()
        }
    }

    @Test fun summaryProgressDarkShot() {
        val role = "progress-dark"
        seed(role, 120)
        val vm = app()
        ui.activityRule.scenario.onActivity { activity ->
            vm.open("detail", role)
            activity.setContent { LianxuTheme(dark = true) { Lianxu(vm) } }
        }
        ui.runOnIdle { vm.retryMemory(role) }
        ui.onNodeWithTag("role-memory-open").performScrollTo().performClick()
        ui.waitUntil(15000) { ui.onAllNodesWithTag("memory-timeline").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("memory-maintenance").performClick()
        ui.waitUntil(20000) {
            ui.onAllNodesWithTag("memory-summary-progress").fetchSemanticsNodes().isNotEmpty()
        }
        Thread.sleep(300)
        shot("summary-progress-dark")
        ui.onNodeWithTag("memory-stop").performClick()
        ui.waitUntil(20000) {
            vm.processing.store.memorySummary.roles.value.isEmpty()
        }
    }
}
