package app.lianxu.independent

import android.graphics.Bitmap
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import org.junit.*
import org.junit.Assert.*

class ModelConfigDuplicateUiTest {
    @get:Rule(order = 0) val isolated = MockChatFixture()
    @get:Rule(order = 1) val ui = createAndroidComposeRule<ComponentActivity>()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val namespace = "duplicate-test-${System.nanoTime()}"
    private val vault get() = ModelVault(context, namespace)
    private val models = ViewModelStore()
    private lateinit var state: ModelConfigState
    private val requests = AtomicInteger()
    private var dark by mutableStateOf(false)
    private val chat = ModelConfig(
        "chat", "日常聊天", "deepseek", "https://api.deepseek.com", "deepseek-flash",
        64000, 5300, 2100, "high", """{"reasoning_effort":"high"}""", false
    )
    private val vector = ModelConfig("vector", "记忆向量", "silicon-cn", "https://api.siliconflow.cn/v1", "BAAI/bge-m3")
    private fun selections() = ModelPurpose.entries.associateWith { vault.purposeId(it) }

    @Before fun setup() {
        vault.save(chat, "synthetic-chat")
        vault.save(vector, "synthetic-vector")
        for (purpose in ModelPurpose.entries) {
            vault.setPurpose(purpose, if (purpose == ModelPurpose.EMBEDDING) vector.id else chat.id)
        }
        Store(context, AppServices.databaseName).use {
            ModelStatusStore(it, vault.statusNamespace).saveTestNow(chat.id, ModelTestRecord(123, chat.baseUrl, chat.modelId, true, ""))
        }
        ui.runOnIdle {
            state = ModelConfigState(ui.activity.application, object : ModelDirectoryClient {
                override suspend fun request(config: ModelConfig, key: String, fetchModels: Boolean): ConfigResult {
                    requests.incrementAndGet()
                    error("unexpected directory request")
                }
            }, namespace)
            state.testClient = object : TextChatClient {
                override suspend fun complete(config: ModelConfig, key: String, request: TextChatRequest): TextChatResult {
                    requests.incrementAndGet()
                    error("unexpected chat request")
                }
            }
            state.embeddingClient = object : MemoryEmbeddingClient {
                override suspend fun embed(credential: ModelCredential, texts: List<String>, timeout: Int): List<DoubleArray> {
                    requests.incrementAndGet()
                    error("unexpected embedding request")
                }
            }
            models.put("state", state)
        }
        ui.setContent {
            LianxuTheme(dark) {
                val a = Ink.luminance()
                val b = Paper.luminance()
                SideEffect { assertTrue((maxOf(a, b) + .05f) / (minOf(a, b) + .05f) >= 4.5f) }
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.3f)) {
                    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                        Box(Modifier.width(320.dp).fillMaxHeight().testTag("duplicate-viewport")) {
                            ModelConfigScreen({}, state)
                        }
                    }
                }
            }
        }
        ui.waitUntil(10000) { state.configs.size == 2 }
    }

    @After fun cleanup() {
        ui.runOnIdle { models.clear() }
        vault.list().forEach { vault.delete(it.id) }
        Store(context, AppServices.databaseName).use {
            ModelStatusStore(it, vault.statusNamespace).clearTestNow(chat.id)
        }
        assertEquals(0, requests.get())
    }

    private fun tag(id: String) = ui.onNodeWithTag(id)
    private fun click(id: String) = tag(id).performScrollTo().performClick()
    /** 面板行在独立窗口里，按「已显示」核对后直接点；不借用主表单的滚动祖先。 */
    private fun tapSheet(id: String) = tag(id).assertIsDisplayed().performClick()
    /** 设为默认、复制和删除已按批准稿收进顶栏「…」的配置操作面板。 */
    private fun openMore() {
        tag("config-more").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithTag("config-more-sheet").fetchSemanticsNodes().isNotEmpty() }
    }
    private fun field(id: String, value: String) = tag(id).performScrollTo().performTextReplacement(value)
    private fun closeKeyboard() {
        ui.activityRule.scenario.onActivity { activity ->
            activity.getSystemService(InputMethodManager::class.java)
                .hideSoftInputFromWindow(activity.window.decorView.windowToken, 0)
            activity.window.decorView.clearFocus()
        }
        ui.waitForIdle()
    }
    private fun duplicate(source: ModelConfig, expected: String): ModelConfig {
        openMore()
        tapSheet("config-duplicate-${source.id}")
        ui.waitUntil(10000) { !state.busy && state.configs.any { it.name == expected } }
        val copy = vault.list().single { it.name == expected }
        tag("config-duplicate-toast").assertTextEquals("复制成功").assertIsDisplayed()
        assertEquals(source.copy(id = copy.id, name = expected), copy)
        assertEquals(vault.secret(source.id), vault.secret(copy.id))
        assertNull(state.tests[copy.id])
        openMore()
        tag("config-duplicate-${copy.id}").assertExists()
        tag("config-more-close").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithTag("config-more-sheet").fetchSemanticsNodes().isEmpty() }
        return copy
    }

    @Test fun chatCopyOpensFullEditorAndSavesIndependently() {
        val before = selections()
        tag("config-edit-chat").assertExists()
        tag("config-add-chat").assertExists()
        ui.onNodeWithText("复制一份").assertDoesNotExist()
        click("config-edit-chat")
        field("config-name", "尚未保存的修改")
        closeKeyboard()
        val copy = duplicate(chat, "日常聊天 · 副本")
        ui.waitUntil(5000) { ui.onAllNodesWithTag("config-duplicate-toast").fetchSemanticsNodes().isEmpty() }
        assertTrue(state.tests[chat.id]?.ok == true)
        tag("config-name").assertTextContains(copy.name)
        field("config-model", "another-chat")
        closeKeyboard()
        click("config-advanced")
        ui.waitUntil(5000) { ui.onAllNodesWithTag("config-context").fetchSemanticsNodes().isNotEmpty() }
        field("config-context", "70000")
        field("config-output", "4200")
        closeKeyboard()
        tag("config-save").performClick()
        ui.waitUntil(10000) { !state.busy && state.configs.any { it.id == copy.id && it.modelId == "another-chat" } }
        val rows = vault.list()
        assertEquals(3, rows.size)
        assertEquals(chat, rows.single { it.id == chat.id })
        assertEquals("synthetic-chat", vault.secret(chat.id))
        assertEquals(copy.copy(modelId = "another-chat", contextTokens = 70000, outputTokens = 4200,
            thinkingMode = "default"), rows.single { it.id == copy.id })
        assertEquals(before, selections())
    }

    @Test fun copyingAgainUsesNextNumberAndBackKeepsBothCopies() {
        click("config-edit-chat")
        val first = duplicate(chat, "日常聊天 · 副本")
        val second = duplicate(first, "日常聊天 · 副本 2")
        tag("config-back").performClick()
        tag("config-duplicate-toast").assertDoesNotExist()
        tag("config-edit-${first.id}").assertExists()
        tag("config-edit-${second.id}").assertExists()
    }

    @Test fun vectorCopyKeepsAllPurposesAndBackgroundDismissesToast() {
        val before = selections()
        tag("config-tab-embedding").performClick()
        click("config-edit-vector")
        val copy = duplicate(vector, "记忆向量 · 副本")
        ui.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        ui.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        tag("config-duplicate-toast").assertDoesNotExist()
        // 回到前台后，副本仍能在「…」面板里继续操作。
        openMore()
        tag("config-duplicate-${copy.id}").assertExists()
        tag("config-more-close").performClick()
        assertEquals(before, selections())
    }

    @Test fun narrowLightActionsAndToast() = captureActions(false)
    @Test fun narrowDarkActionsAndToast() = captureActions(true)

    private fun captureActions(night: Boolean) {
        ui.runOnIdle { dark = night }
        click("config-edit-chat")
        openMore()
        fun actions(id: String) {
            // 面板是独立窗口，按面板自身的边界核对行高、间距与单行文字。
            val viewport = tag("config-more-sheet").getUnclippedBoundsInRoot()
            val buttons = listOf("default", "duplicate", "delete").map { action ->
                val button = tag("config-$action-$id").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
                val node = button.fetchSemanticsNode()
                assertEquals(node.size.height.toFloat(), node.boundsInRoot.height, 1f)
                button.getUnclippedBoundsInRoot()
            }
            buttons.forEachIndexed { index, a ->
                assertTrue(a.left >= viewport.left && a.right <= viewport.right && a.top >= viewport.top && a.bottom <= viewport.bottom)
                for (b in buttons.drop(index + 1)) {
                    assertTrue(a.right <= b.left || a.left >= b.right || a.bottom <= b.top || a.top >= b.bottom)
                }
            }
            for (label in listOf(if (id == chat.id) "已为默认" else "设为默认", "复制一份", "删除配置")) {
                val layouts = mutableListOf<TextLayoutResult>()
                ui.onNodeWithText(label, useUnmergedTree = true)
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
                val layout = layouts.single()
                assertEquals(1, layout.lineCount)
                assertFalse(layout.isLineEllipsized(0))
                assertEquals(label.length, layout.getLineEnd(0, visibleEnd = true))
                // Text positions are fractional pixels, while the measured width is an integer.
                assertTrue("$label extends beyond the button", layout.getBoundingBox(label.lastIndex).right <= layout.size.width + 1f)
                assertFalse(layout.didOverflowHeight)
            }
        }
        shot("actions")
        actions(chat.id)
        tag("config-more-close").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithTag("config-more-sheet").fetchSemanticsNodes().isEmpty() }
        val copy = duplicate(chat, "日常聊天 · 副本")
        openMore()
        actions(copy.id)
        tag("config-more-close").performClick()
        shot("success")
        ui.mainClock.advanceTimeBy(2500)
        tag("config-duplicate-toast").assertDoesNotExist()
    }

    private fun shot(stage: String) {
        val dir = File(context.getExternalFilesDir(null), "duplicate-check").apply { mkdirs() }
        val image = tag("duplicate-viewport").captureToImage().asAndroidBitmap()
        try {
            File(dir, "$stage-${if (dark) "dark" else "light"}-320dp-1.3x.png").outputStream().use {
                assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { image.recycle() }
    }
}
