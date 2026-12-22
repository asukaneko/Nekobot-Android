package app.lianxu.independent

import android.graphics.Bitmap
import android.os.SystemClock
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.*
import org.junit.Assert.*
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class EmbeddingOptionsUiTest {
    @get:Rule(order = 0) val fixture = MockChatFixture()
    @get:Rule(order = 1) val ui = createAndroidComposeRule<LianxuActivity>()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val vault get() = ModelVault(context, fixture.namespace)
    private lateinit var state: ModelConfigState
    private val directoryCalls = AtomicInteger()
    private val official = ModelConfig("vector-official", "OpenAI · 向量", "openai",
        ProviderPresets.get("openai").base, "text-embedding-3-small")
    private val relay = ModelConfig("vector-relay", "自定义中转 · 向量", "custom",
        "https://example.invalid/v1", "relay-text-embedding-v2", embedding = true)

    @Before fun setup() {
        ui.activityRule.scenario.onActivity { activity ->
            state = ViewModelProvider(activity, object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    ModelConfigState(activity.application, object : ModelDirectoryClient {
                        override suspend fun request(config: ModelConfig, key: String, fetchModels: Boolean): ConfigResult {
                            directoryCalls.incrementAndGet()
                            error("Directory access in a local configuration test")
                        }
                    }, fixture.namespace) as T
            })["purpose-sheet-v4", ModelConfigState::class.java]
        }
    }

    @After fun noDirectoryRequests() { assertEquals(0, directoryCalls.get()) }

    private fun render(purposes: Boolean = true, dark: Boolean = false) {
        ui.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                LianxuTheme(dark) {
                    Surface(Modifier.fillMaxSize(), color = Chrome) {
                        Box(Modifier.safeDrawingPadding().imePadding()) {
                            ModelConfigScreen({}, state, startAtPurposes = purposes)
                        }
                    }
                }
            }
        }
        ui.waitUntil(10_000) { state.loaded }
    }

    private fun seed(vararg configs: ModelConfig, purpose: ModelPurpose, selected: String) {
        configs.forEach { vault.save(it, "synthetic-only") }
        vault.setPurpose(purpose, selected)
        ui.runOnIdle { state.refresh() }
        ui.waitUntil(10_000) {
            configs.all { it in state.configs } && state.purposes[purpose] == selected
        }
    }

    private fun sheet(key: String) = ui.onNodeWithTag("purpose-select-$key").performScrollTo().performClick()

    @Test fun emptyVectorSheetShowsClearChoiceAndWhereToAdd() {
        render()
        ui.onNodeWithTag("purpose-select-embedding").performScrollTo().assertTextContains("未选择")
        sheet("embedding")
        ui.onNodeWithTag("purpose-clear-embedding").assertIsSelected().assertIsDisplayed()
        ui.onNodeWithText("暂无向量模型，可前往「向量」页添加").assertIsDisplayed()
        ui.onNodeWithTag("purpose-option-embedding-fixture").assertDoesNotExist()
        shot("purpose-embedding-empty-light")
        ui.onNodeWithTag("purpose-sheet-close").performClick()
        ui.onNodeWithTag("purpose-sheet").assertDoesNotExist()
    }

    @Test fun memorySheetDisplaysSelectionAndTwoLineModelNames() {
        val first = relay.copy(id = "chat-glm", name = "OpenDesign Go · 日常聊天", modelId = "glm-5.4", embedding = false)
        val memory = first.copy(id = "chat-memory", name = "OpenDesign Go · 整理记忆", modelId = "deepseek-v4.1-flash")
        seed(first, memory, purpose = ModelPurpose.MEMORY, selected = memory.id)
        render()
        sheet("memory")
        ui.onNodeWithTag("purpose-clear-memory").assertIsNotSelected()
        ui.onNodeWithTag("purpose-option-memory-${first.id}").assertIsDisplayed().assertIsNotSelected()
        ui.onNodeWithTag("purpose-option-memory-${memory.id}").assertIsDisplayed().assertIsSelected()
            .assertTextContains(memory.name).assertTextContains(memory.modelId)
        shot("purpose-memory-light")
    }

    @Test fun officialAndExplicitRelayAppearTogetherAndSwitchWithoutDirectoryCalls() {
        seed(official, relay, purpose = ModelPurpose.EMBEDDING, selected = relay.id)
        render(dark = true)
        sheet("embedding")
        ui.onNodeWithTag("purpose-clear-embedding").assertIsNotSelected()
        ui.onNodeWithTag("purpose-option-embedding-${official.id}").assertIsDisplayed().assertIsNotSelected()
        ui.onNodeWithTag("purpose-option-embedding-${relay.id}").assertIsDisplayed().assertIsSelected()
        ui.onNodeWithTag("purpose-option-embedding-fixture").assertDoesNotExist()
        shot("purpose-embedding-dark")
        ui.onNodeWithTag("purpose-option-embedding-${official.id}").performClick()
        ui.waitUntil(10_000) { !state.busy && vault.purposeId(ModelPurpose.EMBEDDING) == official.id }
    }

    @Test fun savedLegacyAssignmentIsVisibleUntilCleared() {
        seed(purpose = ModelPurpose.EMBEDDING, selected = "fixture")
        render()
        sheet("embedding")
        ui.onNodeWithTag("purpose-option-embedding-fixture").assertIsSelected()
        ui.onNodeWithTag("purpose-clear-embedding").performClick()
        ui.waitUntil(10_000) { !state.busy && vault.purposeId(ModelPurpose.EMBEDDING).isEmpty() }
        sheet("embedding")
        ui.onNodeWithTag("purpose-option-embedding-fixture").assertDoesNotExist()
    }

    @Test fun explicitClassificationIsSavedThroughTheVectorEditor() {
        render(purposes = false)
        ui.onNodeWithTag("config-tab-embedding").performClick()
        ui.onNodeWithTag("config-add-embedding").performScrollTo().performClick()
        ui.onNodeWithTag("provider-custom").performScrollTo().performClick()
        ui.onNodeWithTag("config-name").performTextReplacement(relay.name)
        ui.onNodeWithTag("config-model").performTextReplacement(relay.modelId)
        ui.onNodeWithTag("config-url").performScrollTo().performTextReplacement(relay.baseUrl)
        ui.onNodeWithTag("config-key").performScrollTo().performTextReplacement("synthetic-only")
        ui.onNodeWithTag("config-advanced").assertDoesNotExist()
        ui.activityRule.scenario.onActivity { activity ->
            activity.getSystemService(InputMethodManager::class.java)
                .hideSoftInputFromWindow(activity.window.decorView.windowToken, 0)
        }
        ui.onNodeWithTag("config-save").performClick()
        ui.waitUntil(10_000) { !state.busy && state.configs.any { it.name == relay.name } }
        val saved = vault.list().single { it.name == relay.name }
        assertTrue(saved.embedding)
        assertEquals(saved.id, vault.purposeId(ModelPurpose.EMBEDDING))
        ui.onNodeWithTag("config-edit-${saved.id}").performScrollTo().assertIsDisplayed()
        ui.onNodeWithTag("config-tab-chat").performClick()
        ui.onNodeWithTag("config-edit-${saved.id}").assertDoesNotExist()
        ui.onNodeWithTag("config-tab-embedding").performClick()
        ui.onNodeWithTag("config-edit-${saved.id}").performScrollTo().performClick()
        ui.onNodeWithText("向量模型配置").assertIsDisplayed()
        ui.onNodeWithTag("config-advanced").assertDoesNotExist()
        ui.onNodeWithTag("config-url").performScrollTo().assertTextContains(relay.baseUrl, substring = true)
    }

    @Test fun longNameAndModelIdWrapWithoutClipping() {
        val long = relay.copy(name = "自定义中转 · 用于长期记忆语义检索的合成配置",
            modelId = "synthetic-relay/long-model-id-for-semantic-memory-embedding-v2")
        seed(long, purpose = ModelPurpose.EMBEDDING, selected = long.id)
        render()
        sheet("embedding")
        val configuration = ui.activity.resources.configuration
        val narrow = InstrumentationRegistry.getArguments().getString("purposeNarrow") == "true"
        if (narrow) {
            assertEquals(320, configuration.screenWidthDp)
            assertEquals(1.6f, configuration.fontScale, 0.001f)
            ui.onNodeWithTag("purpose-sheet").assertWidthIsEqualTo(292.dp)
        }
        val rowTag = "purpose-option-embedding-${long.id}"
        ui.onNodeWithTag("purpose-sheet-close").assertHeightIsAtLeast(48.dp)
        ui.onNodeWithTag(rowTag).assertHeightIsAtLeast(48.dp).assertIsSelected()
        for (content in listOf(long.name, long.modelId)) {
            val layouts = mutableListOf<TextLayoutResult>()
            ui.onNode(hasText(content) and hasAnyAncestor(hasTestTag(rowTag)), useUnmergedTree = true).assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
            val layout = layouts.single()
            if (narrow) assertTrue(layout.lineCount > 1)
            assertFalse(layout.hasVisualOverflow)
            assertEquals(content.length, layout.getLineEnd(layout.lineCount - 1, visibleEnd = true))
        }
    }

    private fun shot(name: String) {
        ui.waitForIdle()
        SystemClock.sleep(300)
        val image = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        assertEquals(1080, image.width)
        assertEquals(2400, image.height)
        val dir = File(context.filesDir, "purpose-sheet-v4").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }
}
