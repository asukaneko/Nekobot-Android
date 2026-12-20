package app.lianxu.independent

import android.graphics.Bitmap
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.activity.compose.setContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** 顶栏两个入口、工具面板的加减与持久化、输入区按钮取舍，都在真实的聊天页上跑一遍。 */
class ChatQuickSwitchesUiTest {
    @get:Rule(order = 0) val fixture = MockChatFixture()
    @get:Rule(order = 1) val ui = createAndroidComposeRule<LianxuActivity>()
    private val inst get() = InstrumentationRegistry.getInstrumentation()
    private lateinit var vm: AppState

    private fun waitTag(tag: String, timeout: Long = 10_000) =
        ui.waitUntil(timeout) { runCatching { ui.onNodeWithTag(tag).assertExists() }.isSuccess }

    private fun openChat(theater: Boolean = false): AppState {
        ui.runOnIdle { vm = ViewModelProvider(ui.activity)[AppState::class.java] }
        ui.waitUntil(20_000) { vm.ready }
        runBlocking { vm.processing.store.savePreference(ToolboxPreferences.THEATER_KEY, if (theater) "1" else "0") }
        ui.runOnIdle { vm.open("chat", "seed-lin") }
        waitTag("chat-title", 20_000)
        return vm
    }

    private fun shot(name: String, group: String = "day") {
        ui.waitForIdle()
        SystemClock.sleep(500)
        ui.waitForIdle()
        val folder = File(inst.targetContext.getExternalFilesDir(null), "chat-quick-switches-shots/$group")
        check(folder.mkdirs() || folder.isDirectory)
        val bitmap = if (name.startsWith("role-") || name == "panel-dark")
            ui.onRoot().captureToImage().asAndroidBitmap() else inst.uiAutomation.takeScreenshot()
        try {
            File(folder, "$name.png").outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun headerShowsOnlyToolsWhenTheaterIsOff() {
        openChat(theater = false)
        ui.onNodeWithTag("chat-title").assertTextEquals("林间")
        ui.onNodeWithTag("chat-tools").assertIsDisplayed()
        ui.onNodeWithTag("chat-theater-entry").assertDoesNotExist()
        val title = ui.onNodeWithTag("chat-title").getUnclippedBoundsInRoot()
        val actions = ui.onNodeWithTag("chat-header-actions").getUnclippedBoundsInRoot()
        assertTrue("名字不该压到右侧按钮组", title.right.value <= actions.left.value)
        shot("header-tools-only")
    }

    @Test fun headerKeepsTheaterAndToolsSideBySideAndTheNameOpensTheRole() {
        openChat(theater = true)
        waitTag("chat-theater-entry")
        ui.onNodeWithTag("chat-theater-entry").assertIsDisplayed()
        ui.onNodeWithTag("chat-tools").assertIsDisplayed()
        val theater = ui.onNodeWithTag("chat-theater-entry").getUnclippedBoundsInRoot()
        val tools = ui.onNodeWithTag("chat-tools").getUnclippedBoundsInRoot()
        val actions = ui.onNodeWithTag("chat-header-actions").getUnclippedBoundsInRoot()
        assertTrue(theater.left.value < tools.left.value)
        assertTrue(theater.top.value >= actions.top.value - 1f && theater.bottom.value <= actions.bottom.value + 1f)
        shot("header-both")
        ui.onNodeWithTag("chat-role-detail").performClick()
        ui.waitUntil(8_000) { vm.page == "detail" }
        assertEquals("detail", vm.page)
    }

    @Test fun missingKeyDoesNotEnableSearchAndOffersSetup() {
        val store = openChat().processing.store
        ui.onNodeWithTag("chat-tools").performClick()
        waitTag("quick-switch-search")
        ui.onNodeWithTag("quick-switch-search").performClick()
        waitTag("quick-setup-search")
        ui.onNodeWithTag("quick-setup-search").performScrollTo().assertIsDisplayed().assertHasClickAction()
        assertFalse(runBlocking { ToolRegistry(store).snapshot().search })
    }

    @Test fun panelAddsRemovesAndRemembersTheLayout() {
        val host = openChat()
        val store = host.processing.store
        ui.onNodeWithTag("chat-tools").performClick()
        waitTag("chat-tools-panel")
        ui.onNodeWithText("当前角色").assertExists()
        ui.onNodeWithText("所有角色").assertExists()
        ui.onNodeWithTag("quick-role-voice").assertExists()
        ui.onNodeWithTag("quick-role-contact").assertExists()
        listOf("search", "read", "browser", "theater", "vision").forEach { ui.onNodeWithTag("quick-switch-$it").assertExists() }
        ui.onNodeWithTag("quick-switch-vision").performScrollTo().assertIsDisplayed()
        shot("tools-panel-vision")
        // 初始只常驻五项共用工具，后两项在「更多开关」里。
        ui.onNodeWithTag("quick-switch-recall").assertDoesNotExist()
        ui.onNodeWithTag("quick-switch-record").assertDoesNotExist()
        shot("panel-default")

        ui.onNodeWithTag("quick-edit").performClick()
        waitTag("quick-remove-read")
        val removeNode = ui.onNodeWithTag("quick-remove-read").fetchSemanticsNode()
        assertFalse(removeNode.config.contains(SemanticsProperties.StateDescription))
        assertFalse(ui.onNodeWithTag("quick-running-read").let { runCatching { it.assertExists() }.isSuccess })
        shot("panel-edit")
        ui.onNodeWithTag("quick-remove-read").performClick()
        waitTag("quick-add-read")
        ui.onNodeWithTag("quick-edit-done").performClick()
        waitTag("quick-more")
        ui.onNodeWithTag("quick-switch-read").assertDoesNotExist()
        assertFalse(runBlocking { ChatQuickSwitches.load(store) }.contains("read"))

        ui.onNodeWithTag("quick-more").performScrollTo().performClick()
        waitTag("quick-more-read")
        ui.onNodeWithTag("quick-more-read").performScrollTo().performClick()
        ui.waitUntil(8_000) { runBlocking { ToolRegistry(store).snapshot().read } }
        // 移出常驻不影响功能，也不影响已保存的快捷布局。
        assertFalse(runBlocking { ChatQuickSwitches.load(store) }.contains("read"))

        ui.onNodeWithTag("chat-tools-outside").performTouchInput { click(Offset(width / 2f, height * .92f)) }
        ui.waitUntil(5_000) { runCatching { ui.onNodeWithTag("chat-tools-panel").assertDoesNotExist() }.isSuccess }
        // 换角色回来仍是这份布局。
        ui.runOnIdle { vm.open("chat", "seed-an") }
        waitTag("chat-title")
        ui.onNodeWithTag("chat-tools").performClick()
        waitTag("chat-tools-panel")
        ui.onNodeWithTag("quick-switch-read").assertDoesNotExist()
        // 返回键也能收起。
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.waitUntil(5_000) { runCatching { ui.onNodeWithTag("chat-tools-panel").assertDoesNotExist() }.isSuccess }
        shot("panel-closed")
    }

    @Test fun visionWithoutModelDoesNotEnableAndSetupReturnsToSameChat() {
        val host = openChat()
        val store = host.processing.store
        assertFalse(runBlocking { ChatImages.enabled(store.readableDatabase) })
        ui.onNodeWithTag("chat-tools").performClick()
        waitTag("quick-switch-vision")
        ui.onNodeWithTag("quick-switch-vision").performScrollTo().performClick()
        waitTag("quick-missing-vision")
        ui.onNodeWithTag("quick-missing-vision").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("还没选辅助看图模型或没填密钥。").assertExists()
        ui.onNodeWithTag("quick-setup-vision").assertIsDisplayed().assertHasClickAction()
        ui.onNodeWithTag("quick-switch-vision").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "已关闭"),
        )
        assertFalse(runBlocking { ChatImages.enabled(store.readableDatabase) })
        shot("vision-missing")
        ui.onNodeWithTag("quick-setup-vision").performClick()
        ui.waitUntil(8_000) { vm.page == "toolbox-image" }
        waitTag("toolbox-image-page")
        assertEquals("seed-lin", vm.activeId)
        ui.onNodeWithTag("back").performClick()
        ui.waitUntil(8_000) { vm.page == "chat" }
        assertEquals("seed-lin", vm.activeId)
        waitTag("chat-role-detail")

        // 系统返回键同样回到原聊天。
        ui.onNodeWithTag("chat-tools").performClick()
        waitTag("quick-switch-vision")
        ui.onNodeWithTag("quick-switch-vision").performScrollTo().performClick()
        waitTag("quick-setup-vision")
        ui.onNodeWithTag("quick-setup-vision").performClick()
        ui.waitUntil(8_000) { vm.page == "toolbox-image" }
        waitTag("toolbox-image-page")
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        ui.waitForIdle()
        ui.waitUntil(8_000) { vm.page == "chat" }
        assertEquals("seed-lin", vm.activeId)
        waitTag("chat-role-detail")
    }

    @Test fun visionWithKeyedModelTogglesOnAndOffAndPersists() {
        val host = openChat()
        val store = host.processing.store
        val vault = ModelVault(ui.activity, fixture.namespace)
        vault.save(ModelConfig("vision-aux", "合成看图服务", "custom", "https://example.invalid/v1", "synthetic-vision-model"), "synthetic-key-only")
        vault.setPurpose(ModelPurpose.AUX_VISION, "vision-aux")
        assertFalse(runBlocking { ChatImages.enabled(store.readableDatabase) })
        ui.onNodeWithTag("chat-tools").performClick()
        waitTag("quick-switch-vision")
        ui.onNodeWithTag("quick-switch-vision").performScrollTo().performClick()
        ui.waitUntil(8_000) { runBlocking { ChatImages.enabled(store.readableDatabase) } }
        ui.waitUntil(8_000) {
            runCatching {
                ui.onNodeWithTag("quick-switch-vision").assert(
                    SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "已开启"),
                )
            }.isSuccess
        }
        ui.onNodeWithTag("quick-missing-vision").assertDoesNotExist()
        ui.onNodeWithTag("quick-switch-vision").performScrollTo().assertIsDisplayed()
        shot("panel-vision-on")
        ui.onNodeWithTag("quick-switch-vision").performClick()
        ui.waitUntil(8_000) { runBlocking { !ChatImages.enabled(store.readableDatabase) } }
        ui.waitUntil(8_000) {
            runCatching {
                ui.onNodeWithTag("quick-switch-vision").assert(
                    SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "已关闭"),
                )
            }.isSuccess
        }
    }

    @Test fun dragDelayInExpandedPanelPersistsAndTapStillOpensTheExactEditor() {
        val store = openChat().processing.store
        val tools = ui.onNodeWithTag("chat-tools")
        val slider = ui.onNodeWithTag("quick-delay")
        fun read() = runBlocking { ReplyDelay.seconds(store) }
        val original = read()
        fun drag(a: Float, b: Float) = slider.performTouchInput {
            swipe(Offset(width * a, center.y), Offset(width * b, center.y), durationMillis = 320)
        }
        try {
            tools.performClick()
            waitTag("quick-more")
            ui.onNodeWithTag("quick-more").performScrollTo().performClick()
            waitTag("quick-more-recall")
            slider.performScrollTo()
            slider.performTouchInput {
                down(Offset(width * .09f, center.y))
                moveTo(Offset(width * .45f, center.y), 100)
            }
            assertEquals(original, read())
            slider.performTouchInput { cancel() }
            slider.performTouchInput { swipe(center, Offset(center.x + 1, -90f), 200) }
            assertEquals(original, read())
            slider.performScrollTo()
            drag(.08f, .8f)
            ui.waitUntil(5000) { read() == 24 }
            slider.assertContentDescriptionEquals("回复延迟")
            shot("delay-24")
            tools.performClick()
            ui.waitUntil(5000) { ui.onAllNodesWithTag("quick-delay").fetchSemanticsNodes().isEmpty() }
            tools.performClick()
            waitTag("quick-delay")
            slider.assertRangeInfoEquals(androidx.compose.ui.semantics.ProgressBarRangeInfo(24f, 0f..30f, 29))
            drag(.8f, .001f)
            ui.waitUntil(5000) { read() == 0 }
            drag(.03f, .999f)
            ui.waitUntil(5000) { read() == 30 }
            slider.performClick()
            waitTag("delay-input")
            ui.onNodeWithTag("delay-input").assertTextContains("30")
        } finally {
            runBlocking { store.savePreference(ReplyDelay.KEY, original.toString()) }
        }
    }

    @Test fun headerPressOnlyMovesOneHalfAndReleasesOnce() {
        var left = 0
        var right = 0
        ui.activityRule.scenario.onActivity { activity ->
            activity.setContent { LianxuTheme(false) {
                ChatTopBar("林间", false, true, false, {}, {}, { right++ }, speaking=false) { modifier ->
                    ChatHeaderButton({ left++ }, modifier) { androidx.compose.material3.Text("剧场") }
                }
            } }
        }
        val a = ui.onNodeWithTag("chat-theater-entry")
        val b = ui.onNodeWithTag("chat-tools")
        fun pixels(node: SemanticsNodeInteraction): IntArray {
            val img = node.captureToImage()
            return IntArray(img.width * img.height).also { img.readPixels(it) }
        }
        val idleA = pixels(a)
        val idleB = pixels(b)
        ui.mainClock.autoAdvance = false
        try {
            a.performTouchInput { down(center) }
            ui.mainClock.advanceTimeBy(150)
            if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
                assertFalse(idleA.contentEquals(pixels(a)))
                assertTrue(idleB.contentEquals(pixels(b)))
            }
            assertEquals(0, left)
            a.performTouchInput { up() }
            ui.mainClock.advanceTimeBy(350)
            assertEquals(1, left)
            b.performTouchInput { click() }
            ui.mainClock.advanceTimeBy(80)
            assertEquals(1, right)
            if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
                assertTrue(idleA.contentEquals(pixels(a)))
                assertFalse(idleB.contentEquals(pixels(b)))
            }
            ui.mainClock.advanceTimeBy(400)
            assertTrue(idleB.contentEquals(pixels(b)))
            b.performTouchInput { down(center); cancel() }
            ui.mainClock.advanceTimeBy(350)
            assertEquals(1, right)
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }

    @Test fun composerHidesSendUntilThereIsSomethingToSend() {
        openChat()
        ui.onNodeWithText("说点什么…").assertIsDisplayed()
        ui.onNodeWithText("她查的时候也能继续聊…").assertDoesNotExist()
        ui.onNodeWithContentDescription("输入消息").assertIsDisplayed()
        ui.onNodeWithTag("chat-attach").assertIsDisplayed()
        ui.onNodeWithTag("chat-stickers").assertIsDisplayed()
        ui.onNodeWithTag("send-message").assertDoesNotExist()

        ui.onNodeWithTag("message-input").performClick()
        ui.onNodeWithTag("message-input").performTextInput("七点见")
        waitTag("send-message")
        ui.onNodeWithTag("send-message").assertIsEnabled()
        ui.onNodeWithTag("chat-send-face", useUnmergedTree = true).assertIsDisplayed()
        ui.onNodeWithTag("send-message").assertTextContains("发送")
        shot("composer-draft")

        ui.onNodeWithTag("message-input").performTextClearance()
        ui.waitUntil(5_000) { runCatching { ui.onNodeWithTag("send-message").assertDoesNotExist() }.isSuccess }
        shot("composer-idle")
    }

    @Test fun detailOpensOnlyTheSelectedBookAndBackRestoresTheSameRole() {
        val host = openChat()
        ui.runOnIdle { host.open("detail", "seed-lin") }
        waitTag("role-keepsake-open")
        ui.onNodeWithText("AI 角色 · 本地创建").assertDoesNotExist()
        ui.onNodeWithText("角色提示词").assertDoesNotExist()
        shot("role-detail")
        ui.onNodeWithTag("role-keepsake-open").performScrollTo().performClick()
        waitTag("keepsake-polaroid")
        ui.onNodeWithTag("keepsake-book-seed-an").assertDoesNotExist()
        ui.onNodeWithText("林间", substring = true).assertExists()
        ui.onNodeWithTag("keepsake-polaroid").assertIsDisplayed()
        ui.waitUntil(10000) { ui.onAllNodesWithTag("role-avatar").fetchSemanticsNodes().isEmpty() }
        ui.mainClock.advanceTimeBy(550)
        shot("role-book")
        ui.onNodeWithTag("back").performClick()
        waitTag("role-prompts-open")
        ui.runOnIdle {
            assertEquals("detail", host.page)
            assertEquals("seed-lin", host.activeId)
        }
        ui.onNodeWithTag("role-prompts-open").performScrollTo().performClick()
        waitTag("role-tab-3")
        ui.onNodeWithTag("role-tab-3").performClick()
        waitTag("role-extra")
        ui.onNodeWithText("自定义提示词").assertExists()
        shot("role-prompts")
    }

    @Test fun darkGlassStillOpensTheSamePanel() {
        val host = openChat(theater = true)
        ui.activityRule.scenario.onActivity { activity -> activity.setContent { LianxuTheme(true) { Lianxu(host) } } }
        waitTag("chat-tools")
        ui.onNodeWithTag("chat-tools").performClick()
        waitTag("chat-tools-panel")
        ui.onNodeWithTag("quick-switch-search").assertExists()
        ui.onNodeWithTag("quick-switch-read").performClick()
        ui.waitUntil(5000) { runBlocking { ToolRegistry(host.processing.store).snapshot().read } }
        ui.mainClock.advanceTimeBy(500)
        shot("panel-dark", "night")
    }
}
