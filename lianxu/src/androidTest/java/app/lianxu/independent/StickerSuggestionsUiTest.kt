package app.lianxu.independent

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** 打字联想弹表情包：真实 MainActivity + ChatScreen 交互回归与实屏截图留档。 */
class StickerSuggestionsUiTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @get:Rule(order = 0)
    val fixture = MockChatFixture(clientFactory = {
        object : TextChatClient {
            override suspend fun complete(config: ModelConfig, key: String, request: TextChatRequest): TextChatResult =
                TextChatResult.Success("哄哄你呀")
        }
    })

    @get:Rule(order = 1)
    val ui = createAndroidComposeRule<LianxuActivity>()

    private fun makePng(color: Int, accent: Int, glyph: String): ByteArray {
        val bmp = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = color
        canvas.drawRoundRect(10f, 10f, 150f, 150f, 36f, 36f, p)
        p.color = accent
        canvas.drawCircle(54f, 62f, 9f, p)
        canvas.drawCircle(106f, 62f, 9f, p)
        p.textSize = 40f
        p.textAlign = Paint.Align.CENTER
        canvas.drawText(glyph, 80f, 122f, p)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }

    private fun addSticker(store: Store, label: String, color: Int, accent: Int, glyph: String): StickerEntry {
        assertTrue(Stickers.add(store, ByteArrayInputStream(makePng(color, accent, glyph))))
        val latest = Stickers.list(store.readableDatabase).first()
        if (label.isNotEmpty()) {
            assertTrue(Stickers.update(store.writableDatabase, latest, label))
        }
        return Stickers.list(store.readableDatabase).single { it.id == latest.id }
    }

    private fun shot(name: String) {
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        val dir = File(context.getExternalFilesDir(null), "sticker-suggest-shots").apply { mkdirs() }
        try {
            File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            bitmap.recycle()
        }
    }

    private fun shot130(name: String) {
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        val dir = File(context.getExternalFilesDir(null), "research-130").apply { mkdirs() }
        try {
            File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun typingKeywordShowsSuggestionsDismissesAndSendsStickerClearingDraft() {
        val store = Store(context, fixture.database)
        val sContains: StickerEntry
        val sPrefix: StickerEntry
        val sExact: StickerEntry
        val sHug: StickerEntry
        try {
            runBlocking {
                store.add(listOf(Friend("suggest-ui", "姜晚星", "温柔御姐设定")), true)
            }
            sContains = addSticker(store, "生气炸毛小猫", 0xFFF6DFC4.toInt(), 0xFF7A5A42.toInt(), "怒")
            sPrefix = addSticker(store, "气鼓鼓小青蛙", 0xFF8CC67D.toInt(), 0xFF3E5E36.toInt(), "哼")
            sExact = addSticker(store, "气", 0xFFFFE5B8.toInt(), 0xFF8A5D2E.toInt(), "气")
            sHug = addSticker(store, "抱抱求安慰", 0xFFFCE6D8.toInt(), 0xFF8A6653.toInt(), "抱")
            addSticker(store, "", 0xFFE5DED7.toInt(), 0xFF756B62.toInt(), "?")
        } finally {
            store.close()
        }

        lateinit var vm: AppState
        ui.activityRule.scenario.onActivity { vm = ViewModelProvider(it)[AppState::class.java] }
        ui.waitUntil(15000) { vm.ready }
        ui.runOnIdle { vm.foreground() }
        ui.waitUntil(15000) { vm.friends.any { it.id == "suggest-ui" } }
        ui.runOnIdle { vm.open("chat", "suggest-ui") }
        ui.waitUntil(15000) { ui.onAllNodesWithTag("message-input").fetchSemanticsNodes().isNotEmpty() }

        assertEquals(0, ui.onAllNodesWithTag("sticker-suggestion-bar").fetchSemanticsNodes().size)

        // 1. Type "气": 3 matched stickers appear, "抱抱" excluded
        ui.onNodeWithTag("message-input").performTextInput("气")
        ui.waitUntil(10000) {
            ui.onAllNodesWithTag("sticker-suggestion-bar").fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithTag("sticker-suggestion-bar").assertIsDisplayed()
        ui.onNodeWithTag("sticker-suggest-${sExact.id}").assertIsDisplayed()
        ui.onNodeWithTag("sticker-suggest-${sPrefix.id}").assertIsDisplayed()
        ui.onNodeWithTag("sticker-suggest-${sContains.id}").assertIsDisplayed()
        assertEquals(0, ui.onAllNodesWithTag("sticker-suggest-${sHug.id}").fetchSemanticsNodes().size)
        // 联想条每张图下方显示标签小字。
        ui.waitUntil(5000) { ui.onAllNodesWithText("气鼓鼓小青蛙", substring = true).fetchSemanticsNodes().isNotEmpty() }
        ui.waitUntil(5000) { ui.onAllNodesWithText("生气炸毛小猫", substring = true).fetchSemanticsNodes().isNotEmpty() }
        Thread.sleep(300)
        shot("sticker-suggest-showing")
        shot130("sticker-suggest-light")

        // 2. Tap × dismisses bar while keeping typed draft
        ui.onNodeWithTag("sticker-suggestion-dismiss").performClick()
        ui.waitUntil(5000) {
            ui.onAllNodesWithTag("sticker-suggestion-bar").fetchSemanticsNodes().isEmpty()
        }
        ui.onNodeWithTag("message-input").assertTextEquals("气")

        // 3. Long sentence (>8 chars) stays hidden
        ui.onNodeWithTag("message-input").performTextInput("死我了今天真是无语")
        ui.waitForIdle()
        assertEquals(0, ui.onAllNodesWithTag("sticker-suggestion-bar").fetchSemanticsNodes().size)

        // 4. Typing "抱" shows hug sticker
        ui.onNodeWithTag("message-input").performTextClearance()
        ui.onNodeWithTag("message-input").performTextInput("抱")
        ui.waitUntil(5000) {
            ui.onAllNodesWithTag("sticker-suggest-${sHug.id}").fetchSemanticsNodes().isNotEmpty()
        }

        // 5. Tapping suggested sticker sends sticker, clears draft, and hides bar
        ui.onNodeWithTag("sticker-suggest-${sHug.id}").performClick()
        ui.waitUntil(10000) {
            ui.onAllNodesWithTag("sticker-suggestion-bar").fetchSemanticsNodes().isEmpty() &&
                vm.messages.any { it.mine && it.sticker?.hash == sHug.hash }
        }
        ui.onNodeWithTag("message-placeholder", useUnmergedTree = true).assertIsDisplayed()
        assertEquals("", vm.chatDrafts["suggest-ui"]?.text?.value.orEmpty())
        Thread.sleep(300)
        shot("sticker-suggest-after-send")
    }
}
