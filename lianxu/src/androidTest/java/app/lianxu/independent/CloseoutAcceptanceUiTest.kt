package app.lianxu.independent

import android.content.Context
import android.graphics.Bitmap
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

/** Dedicated synthetic stores; no provider requests or real account data. */
@OptIn(ExperimentalTestApi::class)
class CloseoutAcceptanceUiTest {
    @get:Rule(order = 0) val mock = MockChatFixture()
    // Repository effects resume after IO; keep the test recomposer on the UI thread.
    @get:Rule(order = 1) val ui = createAndroidComposeRule<LianxuActivity>()

    private fun app(): AppState {
        lateinit var state: AppState
        ui.activityRule.scenario.onActivity { state = ViewModelProvider(it)[AppState::class.java] }
        return state
    }

    private fun ready(): AppState {
        ui.waitUntil(30_000) { app().ready }
        return app()
    }

    private fun hideIme() {
        ui.activityRule.scenario.onActivity { activity ->
            (activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                .hideSoftInputFromWindow(activity.window.decorView.windowToken, 0)
            activity.window.decorView.clearFocus()
        }
        ui.waitForIdle()
    }

    private fun screenshot(name: String) {
        hideIme()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val dir = File(instrumentation.targetContext.getExternalFilesDir(null), "evidence-closeout").apply { mkdirs() }
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun optionalSwitchesAndQuotaValidationPersistWithoutChangingRetention() {
        val state = ready()
        ui.runOnIdle { state.open("toolbox-memory") }
        ui.onNodeWithTag("rules-recall-enabled").performScrollTo().assertIsOn().performClick()
        ui.onNodeWithTag("rules-recall-enabled").assertIsOff().performClick()
        ui.onNodeWithTag("rules-write-enabled").performScrollTo().assertIsOff().performClick()
        ui.onNodeWithTag("memory-tools-save").performClick()
        val expected = MemoryRules(proactiveRecall = true, immediateWrite = true)
        ui.waitUntil(30_000) { runBlocking { state.processing.memoryRules().first == expected } }
        ui.runOnIdle { state.open("settings-memory") }
        // Recall quotas were intentionally removed from this page. Validate the remaining
        // retention inputs and ensure switching tools does not silently change their values.
        ui.onNodeWithTag("rules-recall-rounds").assertDoesNotExist()
        ui.onNodeWithTag("rules-recall-tokens").assertDoesNotExist()
        ui.onNodeWithTag("rules-recall-per-call").assertDoesNotExist()
        ui.onNodeWithTag("rules-summary-open").performClick()
        ui.onNodeWithTag("rules-value").performTextReplacement("41")
        hideIme()
        ui.onNodeWithTag("rules-save").assertIsNotEnabled()
        ui.onNodeWithTag("rules-hint").assertTextContains("不能超过", substring=true)
        assertEquals(expected, runBlocking { state.processing.memoryRules().first })
        ui.onNodeWithTag("rules-quick-30").performClick()
        ui.onNodeWithTag("rules-save").performClick()
        ui.waitUntil(30_000) { ui.onAllNodesWithTag("rules-summary-sheet").fetchSemanticsNodes().isEmpty() }
        ui.activityRule.scenario.recreate()
        ui.onNodeWithTag("rules-recall-enabled").assertDoesNotExist()
        ui.onNodeWithTag("rules-write-enabled").assertDoesNotExist()
        ui.onNodeWithTag("rules-summary-open").assertTextContains("30",substring=true)
        ui.runOnIdle { app().open("toolbox-memory") }
        ui.onNodeWithTag("rules-recall-enabled").assertIsOn()
        ui.onNodeWithTag("rules-write-enabled").assertIsOn()
        screenshot("01-saved-tools-and-quotas")
        assertEquals(expected, runBlocking { app().processing.memoryRules().first })
    }

    @Test fun annualBirthdayRejectsInvalidDateAndPreservesUnknownYearOnEdit() {
        val state = ready()
        val repo = state.processing
        runBlocking { repo.store.add(listOf(Friend("annual-ui", "年度日期验收", "仅合成数据")), false); state.refreshProcessing() }
        ui.runOnIdle { state.open("processing-role", "annual-ui") }
        ui.onNodeWithText("我写的").performClick();ui.onNodeWithTag("memory-add").performClick()
        ui.onNodeWithTag("memory-text").performTextInput("生日是二月二十九日，出生年份未知。")
        ui.onNodeWithTag("memory-birthday").performScrollTo().performTextInput("02-30")
        hideIme()
        ui.onNodeWithTag("memory-save").performClick()
        ui.onNodeWithText("年度生日请输入有效月日，格式为 MM-DD。").performScrollTo().assertIsDisplayed()
        assertTrue(runBlocking { repo.memories("annual-ui").isEmpty() })
        ui.onNodeWithTag("memory-birthday").performScrollTo().performTextReplacement("02-29")
        hideIme()
        ui.onNodeWithTag("memory-save").performClick()
        ui.waitUntil(30_000) { runBlocking { repo.memories("annual-ui").size == 1 } }
        val saved = runBlocking { repo.memories("annual-ui").single() }
        assertNull(saved.eventDate)
        assertEquals("02-29", saved.annualMonthDay)
        ui.onNodeWithTag("memory-${saved.id}").performClick()
        ui.onNodeWithText("生日 02-29").assertIsDisplayed()
        screenshot("02-annual-birthday")
        ui.onNodeWithTag("memory-edit").performClick()
        ui.onNodeWithTag("memory-text").performTextReplacement("只修改正文，仍然不知道出生年份。")
        hideIme()
        ui.onNodeWithTag("memory-save").performClick()
        ui.waitUntil(30_000) { runBlocking { repo.memories("annual-ui").single().version > saved.version } }
        val edited = runBlocking { repo.memories("annual-ui").single() }
        assertEquals("02-29", edited.annualMonthDay)
        assertNull(edited.eventDate)
    }

    @Test fun sourceKeepConfirmsWholeCollectionWithoutRestoringEvidence() = sourceChoice(SourceMemoryChoice.KEEP)
    @Test fun sourceInvalidatePreservesProtectedTextForReview() = sourceChoice(SourceMemoryChoice.INVALIDATE)

    private fun sourceChoice(choice: SourceMemoryChoice) {
        val state = ready()
        val repo = state.processing
        runBlocking {
            repo.store.add(listOf(Friend("source-ui", "来源确认验收", "仅合成数据")), false)
            val ledger = ChatLedger(repo.store)
            val turn = ledger.begin("source-ui", "合成来源原话", "fixture")
            assertTrue(ledger.finish(turn.id, turn.attempt, "合成回复"))
            val source = repo.sources("source-ui").single()
            val memory = StoredMemory("source-normal", "source-ui", MemoryCategory.STATE_FACT, "普通来源记忆",
                about = MemoryAbout.USER, evidence = listOf(MemoryEvidence(source.source, "user", source.user.text, source.user.text, source.user.created, source.zone)))
            repo.tx { repo.saveMemory(it, memory); repo.saveMemory(it, memory.copy(id = "source-protected", text = "受保护来源记忆", manual = true, locked = true)) }
            state.refreshProcessing()
        }
        ui.runOnIdle { state.open("processing-role", "source-ui") }
        ui.onNodeWithText("更多",substring=true).performClick();ui.onNodeWithTag("memory-maintenance").performClick()
        ui.onNodeWithTag("processing-sources").assertDoesNotExist()
        ui.onNodeWithTag("core-budget-status").performClick()
        ui.onNodeWithTag("processing-sources").performScrollTo().performClick()
        ui.onNodeWithText("编辑 / 撤回原话").performClick()
        ui.onNodeWithText("我的原话").assertIsDisplayed()
        ui.onNodeWithText("角色原话").performClick()
        ui.onNodeWithTag("source-text").assertTextContains("合成回复")
        ui.onNodeWithText("我的原话").performClick()
        ui.onNodeWithText("历史 v",substring=true).assertDoesNotExist()
        if(choice==SourceMemoryChoice.KEEP)ui.captureSheet("05-source-editor-light")
        ui.onNodeWithTag("source-text").performTextReplacement("修订后的合成来源原话")
        hideIme()
        ui.onNodeWithText("保存修改").performClick()
        // The impact preview reads SQLite asynchronously; Compose idleness alone
        // does not mean that the preview coroutine has returned.
        ui.waitUntil(30_000) { ui.onAllNodesWithText("确认影响范围").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("确认影响范围").assertIsDisplayed()
        val affectedMemory = hasAnySibling(hasText("受影响的记忆", substring = true))
        ui.onNode(hasText("普通来源记忆") and affectedMemory).performScrollTo().assertIsDisplayed()
        ui.onNode(hasText("受保护来源记忆") and affectedMemory).performScrollTo().assertIsDisplayed()
        if (choice == SourceMemoryChoice.INVALIDATE) ui.onNodeWithText("连同相关自动记忆一起作废").performScrollTo().performClick()
        screenshot("03-source-${choice.name.lowercase()}-confirmation")
        ui.onNodeWithText("确认修改").performClick()
        ui.waitUntil(30_000) { runBlocking { repo.memories("source-ui").all { !it.valid } } }
        runBlocking {
            val memories = repo.memories("source-ui")
            assertEquals(2, memories.size)
            val normal = memories.first { it.id == "source-normal" }
            assertEquals(if (choice == SourceMemoryChoice.KEEP) MemoryLife.ACTIVE else MemoryLife.RETRACTED, normal.life)
            val protected = memories.first { it.id == "source-protected" }
            assertEquals("受保护来源记忆", protected.text)
            assertTrue(protected.manual && protected.locked)
            assertEquals(MemoryLife.ACTIVE, protected.life)
            assertTrue(repo.candidates("source-ui").any { it.targetId == protected.id && !it.valid })
            assertTrue(repo.read { repo.usableMemories(it, "source-ui").isEmpty() })
        }
    }
}
