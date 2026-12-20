package app.lianxu.independent

import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class SourceReceiptPolishUiTest {
    @get:Rule(order=0) val fixture = MockChatFixture()
    @get:Rule(order=1) val ui = createAndroidComposeRule<LianxuActivity>()
    private val instrument get() = InstrumentationRegistry.getInstrumentation()
    private val firstTitle = "为什么技术文档总是使用 example.com？这些保留域名的来历、用途与注册限制"
    private val first = "网页正文：### 示例域名\n\n" +
        "**example.com** 和 example.org 都是 IANA 维护的示例域名，在技术文档中可以直接引用。\n" +
        "| 域名 | 用途 |\n|---|---|\n| `example.com` | 技术文档与配置示例 |\n" +
        "这些名称不会开放注册或转让。域名上的示例网页提供基础说明，不适合作为生产服务依赖。"
    private val second = "网页正文：## 保留名称\nRFC 2606 说明哪些名称专供测试与文档示例使用。\n" +
        "文档中的域名可以用来演示配置方式，避免混用普通用户真实注册的域名。\n" +
        "其中也包括 example.net 与 example.org。"
    private val sources = listOf(
        ResearchEvidence(firstTitle, "https://www.iana.org/help/example-domains", first),
        ResearchEvidence("RFC 2606 · 保留域名", "https://www.rfc-editor.org/rfc/rfc2606", second),
        ResearchEvidence("RFC 6761 · 特殊用途域名", "https://www.rfc-editor.org/rfc/rfc6761", "网页正文：示例域名由 IANA 管理。")
    )

    @Test fun lightSources() = exercise(false)
    @Test fun darkSources() = exercise(true)

    private fun exercise(dark: Boolean) {
        lateinit var vm: AppState
        ui.runOnIdle { vm = ViewModelProvider(ui.activity)[AppState::class.java] }
        ui.waitUntil(20_000) { vm.ready }
        val role = "source-preview"
        val published = runBlocking {
            val store = vm.processing.store
            store.add(listOf(Friend(role,"晚星","喜欢把事情查清楚。")),false)
            val ledger = ChatLedger(store)
            val turn = ledger.begin(role, "为什么技术文档都喜欢用 example.com？它可以注册吗？", "fixture")
            val tasks = ResearchTasks(store)
            val task = tasks.submit(turn,"example.com 用途","public","fixture"){true}
            check(tasks.claim(task, "fixture"))
            check(tasks.finish(task, "ready", "它是专门留给文档举例用的域名，可以放心写在教程里，但不能注册或转让。", sources))
            check(ledger.finish(turn.id,1,"我去看看它的来历。"))
            val id = requireNotNull(tasks.deliver(task){true})
            tasks.notified(task)
            id
        }
        ui.runOnIdle { vm.foreground() }
        ui.waitUntil(20_000) { vm.researchRows.any { it.message == published } }
        ui.activityRule.scenario.onActivity { activity -> activity.setContent { LianxuTheme(dark) { Lianxu(vm) } } }
        ui.runOnIdle { vm.open("chat",role) }
        val chip = ui.onNodeWithTag("reply-receipt-$published")
        chip.performScrollTo().assertIsDisplayed()
        val titleLayout = layout(firstTitle)
        assertEquals(1, titleLayout.lineCount)
        assertTrue(titleLayout.isLineEllipsized(0))
        val suffix = layout("· 等 3 处来源")
        assertFalse(suffix.isLineEllipsized(0))
        shot(dark,"receipt-chip")
        chip.performClick()
        val firstToggle = ui.onNodeWithTag("receipt-source-toggle-0")
        val secondToggle = ui.onNodeWithTag("receipt-source-toggle-1")
        firstToggle.assertTextContains("展开全文")
        secondToggle.assertTextContains("展开全文")
        ui.onNodeWithTag("receipt-source-toggle-2").assertDoesNotExist()
        ui.onNodeWithText("iana.org ↗").assertIsDisplayed()
        val display = sourceDisplayExcerpt(first)
        assertEquals(3, layout(display).lineCount)
        assertTrue(layout(display).isLineEllipsized(2))
        shot(dark,"receipt-folded")
        firstToggle.performClick()
        firstToggle.assertTextContains("收起")
        assertTrue(layout(display).lineCount > 3)
        secondToggle.assertTextContains("展开全文")
        shot(dark,"receipt-expanded")
        firstToggle.performScrollTo().performClick()
        assertEquals(3,layout(display).lineCount)
        secondToggle.performScrollTo().performClick()
        firstToggle.assertTextContains("展开全文")
        secondToggle.assertTextContains("收起")
        ui.onNodeWithTag("receipt-close").performClick()
        chip.assertIsDisplayed()
        assertEquals(first,ResearchEvidence.decode(vm.researchRows.single{it.message==published}.evidence).first().excerpt)
    }

    private fun layout(text: String): TextLayoutResult {
        val found = mutableListOf<TextLayoutResult>()
        ui.onNodeWithText(text, useUnmergedTree=true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(found) }
        return found.single()
    }

    private fun shot(dark: Boolean, name: String) {
        ui.waitForIdle()
        // Dialog windows and Android's ripple run on the device clock after Compose is idle.
        android.os.SystemClock.sleep(650)
        ui.waitForIdle()
        val theme = if (dark) "dark" else "light"
        val dir = File(instrument.targetContext.getExternalFilesDir(null), "stage3-shots/$theme").apply { mkdirs() }
        val bitmap = instrument.uiAutomation.takeScreenshot()
        try {
            File(dir,"$name.png").outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) }
        } finally {
            bitmap.recycle()
        }
    }
}
