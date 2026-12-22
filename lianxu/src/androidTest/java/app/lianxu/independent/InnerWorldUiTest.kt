package app.lianxu.independent

import android.content.res.Configuration
import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

class InnerWorldUiTest {
    @get:Rule(order = 0) val fixture = MockChatFixture()
    @get:Rule(order = 1) val ui = createAndroidComposeRule<LianxuActivity>()
    private val instrument get() = InstrumentationRegistry.getInstrumentation()
    private val role = "seed-lin"

    private fun app(): AppState {
        lateinit var vm: AppState
        ui.activityRule.scenario.onActivity { vm = ViewModelProvider(it)[AppState::class.java] }
        ui.waitUntil(15000) { vm.ready }
        return vm
    }

    private fun shot(page: String) {
        if (InstrumentationRegistry.getArguments().getString("innerWorldScreenshots") != "true") return
        val context = instrument.targetContext
        val dark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val file = File(context.getExternalFilesDir("inner-world"), "${if (dark) "dark" else "light"}-$page.png")
        ui.waitForIdle()
        instrument.uiAutomation.waitForIdle(300, 5000)
        val bitmap = instrument.uiAutomation.takeScreenshot()
        try { file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) } }
        finally { bitmap.recycle() }
    }

    private fun awaitTag(tag: String) {
        ui.waitUntil(12000) { ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun swipe(tag: String, left: Boolean) {
        ui.onNodeWithTag(tag).performTouchInput {
            val start = if (left) .8f else .2f
            swipe(Offset(width * start, height * .7f), Offset(width * (1f-start), height * .7f), 350)
        }
    }

    @Test fun sharedHeaderStaysStillAndBothDetailsReturnToTheirLoadedTab() {
        val vm = app()
        val item = runBlocking {
            val seed = LearningRecordsFixture(vm.processing.store).apply { now = System.currentTimeMillis() }
            seed.proposeHabit(role)
            val core = vm.companion
            val ledger = ChatLedger(vm.processing.store)
            val turn = ledger.begin(role, "下次一起看花吧", "synthetic")
            val snapshot = core.snapshot(role)
            val note = ExperienceProposal(innerNote = ReviewInnerNote("还想和你一起去看花。", System.currentTimeMillis()))
            assertTrue(core.accept(turn, note, snapshot) { true })
            assertTrue(ledger.finish(turn.id, 1, "好呀"))
            vm.processing.tx { db ->
                core.finish(db, turn, snapshot, note)
                vm.processing.saveMemory(db, StoredMemory("flowers", role, MemoryCategory.STATE_FACT,
                    "约好周末一起去公园看花。", core = true, about = MemoryAbout.BOTH))
            }
            vm.refreshProcessing()
            "learning-item-${core.learningRecords(role).single().state.id}"
        }
        ui.runOnIdle { vm.open("detail", role) }
        ui.onNodeWithTag("role-inner-world-open").performScrollTo()
        shot("profile")
        ui.onNodeWithTag("role-inner-world-open").performClick()
        awaitTag("mood-hero")
        ui.onNodeWithTag("mood-hero").assertIsDisplayed()
        (0..1).forEach { ui.onNodeWithTag("relationship-tab-button-$it").assertIsDisplayed() }
        ui.onNodeWithTag("learning-open-search").assertDoesNotExist()
        ui.onNodeWithText("管理").assertDoesNotExist()
        shot("mood")
        val header = ui.onNodeWithTag("inner-header")
        val title = ui.onNodeWithText("林间")
        val tabs = (0..1).map { ui.onNodeWithTag("inner-tab-$it") }
        fun bounds() = (listOf(header, title) + tabs).map { it.fetchSemanticsNode().boundsInRoot }
        val positions = bounds()
        val panel = ui.onNodeWithTag("tab-panel-0")
        panel.performTouchInput {
            down(Offset(width * .8f, height * .7f))
            moveTo(Offset(width * .48f, height * .7f), 180)
        }
        assertEquals(positions, bounds())
        panel.performTouchInput { moveTo(Offset(width * .15f, height * .7f), 140); up() }
        awaitTag(item)
        tabs[1].assertIsSelected()
        assertEquals(positions, bounds())
        ui.onAllNodesWithContentDescription("返回").assertCountEquals(1)
        ui.onNodeWithTag("learning-open-search").assertIsDisplayed()
        ui.onNodeWithTag("memory-browser").assertDoesNotExist()
        val listId = ui.onNodeWithTag("learning-list").fetchSemanticsNode().id
        shot("learning")
        ui.onAllNodesWithTag("inner-tab-2").assertCountEquals(0)
        // Swiping past the last world tab must stay on learning and never reveal memory.
        swipe("learning-list", true)
        ui.waitForIdle()
        tabs[1].assertIsSelected()
        ui.onNodeWithTag("learning-open-search").assertIsDisplayed()
        ui.onNodeWithTag("memory-browser").assertDoesNotExist()
        assertEquals(positions, bounds())
        // Switching back to mood and returning keeps the learning list instance.
        swipe("learning-list", false)
        awaitTag("mood-hero")
        tabs[0].assertIsSelected()
        assertEquals(positions, bounds())
        ui.onNodeWithTag("inner-tab-1").performClick()
        awaitTag(item)
        tabs[1].assertIsSelected()
        assertEquals(listId, ui.onNodeWithTag("learning-list").fetchSemanticsNode().id)
        ui.onNodeWithTag(item).performClick()
        header.assertDoesNotExist()
        ui.onNodeWithText("学习详情").assertIsDisplayed()
        ui.onNodeWithTag("detail-back").performClick()
        tabs[1].assertIsSelected()
        ui.onNodeWithTag("learning-list").assertExists()
        ui.onNodeWithTag("learning-open-search").assertIsDisplayed()
        ui.onNodeWithTag("memory-browser").assertDoesNotExist()
    }

    @Test fun roleEditorKeepsDraftWhenSwipedAwayAndBack() {
        val vm = app()
        ui.runOnIdle { vm.open("role-prompts", role) }
        awaitTag("role-name")
        ui.onNodeWithTag("role-name").performTextReplacement("周末看花")
        swipe("role-page-0", true)
        ui.onNodeWithTag("role-tab-1").assertIsSelected()
        ui.onNodeWithTag("role-name").assertDoesNotExist()
        swipe("role-page-1", false)
        ui.onNodeWithTag("role-name").assertTextContains("周末看花")
    }
}
