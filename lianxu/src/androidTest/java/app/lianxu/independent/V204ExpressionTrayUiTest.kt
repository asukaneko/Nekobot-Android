package app.lianxu.independent

import android.graphics.Bitmap
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** v2.0.4 dual Emoji/Sticker tray, selection-safe composer insertion, whole-cluster backspace and persistence. */
class V204ExpressionTrayUiTest {
    @get:Rule(order=0) val fixture=MockChatFixture()
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private val role="seed-lin"
    private lateinit var vm:AppState
    private val prefs get()=context.getSharedPreferences("chat-emoji-tray",android.content.Context.MODE_PRIVATE)

    @Before fun clearPrefs(){prefs.edit().clear().commit()}
    @After fun cleanup(){prefs.edit().clear().commit()}
    private fun app():AppState{
        lateinit var value:AppState
        ui.activityRule.scenario.onActivity{value=ViewModelProvider(it)[AppState::class.java]}
        vm=value;ui.waitUntil(20_000){vm.ready}
        return vm
    }
    private fun waitTag(tag:String,timeout:Long=10_000)=ui.waitUntil(timeout){runCatching{ui.onNodeWithTag(tag).assertExists();true}.getOrDefault(false)}
    private fun openChat(){
        ui.runOnIdle{vm.open("chat",role)}
        waitTag("message-input")
    }
    private fun version()=vm.chatDrafts.getValue(role).version.longValue
    private fun draftText()=vm.chatDrafts.getValue(role).text.value
    private fun shot(name:String){
        ui.waitForIdle();SystemClock.sleep(300);ui.waitForIdle()
        val bitmap=InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        try{
            val folder=File(context.getExternalFilesDir(null),"chat-expression-tray-shots").apply{mkdirs()}
            File(folder,"$name.png").outputStream().use{assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}
        }finally{bitmap.recycle()}
    }

    @Test fun defaultStickersRemembersEmojiTabAndDeletesComplexCluster(){
        app();openChat()
        ui.onNodeWithTag("chat-stickers").performClick()
        waitTag("sticker-tray")
        assertTrue(runCatching{ui.onNodeWithTag("sticker-tray").assertExists();true}.getOrDefault(false))
        ui.onNodeWithTag("tray-tab-stickers").assertIsSelected()
        ui.onNodeWithTag("emoji-grid").assertDoesNotExist()
        ui.onNodeWithTag("tray-tab-emoji").performClick()
        waitTag("emoji-grid")
        ui.onNodeWithTag("tray-tab-emoji").assertIsSelected()
        assertTrue(ui.onAllNodesWithTag("sticker-tray").fetchSemanticsNodes().isEmpty())
        ui.onNodeWithTag("emoji-category-全部").assertIsSelected()
        for(label in listOf("全部","情绪","亲密","日常","手势","萌宠","美食","符号"))ui.onNodeWithText(label).assertExists()
        ui.onNodeWithTag("emoji-category-常用").assertDoesNotExist()
        ui.onAllNodesWithText("常用").assertCountEquals(0)
        shot("emoji-all")
        ui.onNodeWithTag("emoji-backspace").assertIsNotEnabled()
        ui.onNodeWithTag("emoji-cell-😊").performClick()
        ui.waitUntil(5000){draftText()=="😊"}
        ui.onNodeWithTag("message-input").assertTextEquals("😊")
        ui.onNodeWithTag("emoji-backspace").assertIsEnabled().performClick()
        ui.waitUntil(5000){draftText()==""}
        ui.onNodeWithTag("emoji-backspace").assertIsNotEnabled()
        ui.onNodeWithTag("emoji-category-亲密").performClick()
        waitTag("emoji-cell-❤️‍🔥")
        ui.onNodeWithTag("emoji-cell-❤️‍🔥").performClick()
        ui.waitUntil(5000){draftText()=="❤️‍🔥"}
        ui.onNodeWithTag("message-input").assertTextEquals("❤️‍🔥")
        ui.onNodeWithTag("emoji-backspace").performClick()
        ui.waitUntil(5000){draftText()==""}
        assertEquals("emoji",prefs.getString("tab",""))
        ui.onNodeWithTag("chat-stickers").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("emoji-grid").fetchSemanticsNodes().isEmpty()}
        ui.onNodeWithTag("chat-stickers").performClick()
        waitTag("emoji-grid")
        ui.onNodeWithTag("tray-tab-emoji").assertIsSelected()
        // System back is consumed by the tray before leaving the chat page.
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        ui.waitForIdle()
        ui.waitUntil(5000){ui.onAllNodesWithTag("emoji-grid").fetchSemanticsNodes().isEmpty()}
        assertEquals("chat",vm.page)
        assertTrue(ui.onAllNodesWithTag("message-input").fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun expandedEmojiCategoriesScrollHorizontallyAndInsertNewCategoryItems(){
        app();openChat()
        ui.onNodeWithTag("chat-stickers").performClick()
        waitTag("sticker-tray")
        ui.onNodeWithTag("tray-tab-emoji").performClick()
        waitTag("emoji-grid")
        for(label in listOf("全部","情绪","亲密","日常","手势","萌宠","美食","符号"))ui.onNodeWithTag("emoji-category-$label").assertExists()
        ui.onNodeWithTag("emoji-category-常用").assertDoesNotExist()
        ui.onNodeWithTag("emoji-category-符号").performScrollTo().assertIsDisplayed().performClick()
        waitTag("emoji-cell-⭐")
        ui.onNodeWithTag("emoji-cell-⭐").performClick()
        ui.waitUntil(5000){draftText()=="⭐"}
        ui.onNodeWithTag("message-input").assertTextEquals("⭐")
        ui.onNodeWithTag("emoji-category-萌宠").performScrollTo().assertIsDisplayed().performClick()
        waitTag("emoji-cell-🦊")
        ui.onNodeWithTag("emoji-cell-🦊").performClick()
        ui.waitUntil(5000){draftText()=="⭐🦊"}
        ui.onNodeWithTag("emoji-backspace").performClick()
        ui.waitUntil(5000){draftText()=="⭐"}
    }

    @Test fun allCategoryScrollsToLaterItemsInsertsAndKeepsGridOrder(){
        app();openChat()
        ui.onNodeWithTag("chat-stickers").performClick()
        waitTag("sticker-tray")
        ui.onNodeWithTag("tray-tab-emoji").performClick()
        waitTag("emoji-grid")
        ui.onNodeWithTag("emoji-category-全部").assertIsSelected()
        // 默认「全部」分类连续滚动找到后面分类的表情并点击插入。
        ui.onNodeWithTag("emoji-grid").performScrollToIndex(EmojiAll.indexOf("🦊"))
        ui.onNodeWithTag("emoji-cell-🦊").assertIsDisplayed().performClick()
        ui.waitUntil(5000){draftText()=="🦊"}
        ui.onNodeWithTag("message-input").assertTextEquals("🦊")
        // 点击不会把它前置到网格首位：回到顶部首位仍是常见表情第一枚 😊，🦊 仍在后段原位置。
        ui.onNodeWithTag("emoji-grid").performScrollToIndex(0)
        ui.onNodeWithTag("emoji-cell-😊").assertIsDisplayed()
        ui.onNodeWithTag("emoji-cell-🦊").assertDoesNotExist()
        ui.onNodeWithTag("emoji-grid").performScrollToIndex(EmojiAll.indexOf("🦊"))
        ui.onNodeWithTag("emoji-cell-🦊").assertIsDisplayed()
        ui.onNodeWithTag("emoji-grid").performScrollToIndex(EmojiAll.indexOf("⭐"))
        ui.onNodeWithTag("emoji-cell-⭐").assertIsDisplayed().performClick()
        ui.waitUntil(5000){draftText()=="🦊⭐"}
        ui.onNodeWithTag("message-input").assertTextEquals("🦊⭐")
    }

    @Test fun horizontalSwipesSyncHighlightActionAreaAndPrefsAndCategoryRowStillScrolls(){
        app();openChat()
        ui.onNodeWithTag("chat-stickers").performClick()
        waitTag("sticker-tray")
        ui.onNodeWithTag("tray-tab-stickers").assertIsSelected()
        assertTrue(ui.onAllNodesWithTag("emoji-backspace").fetchSemanticsNodes().isEmpty())
        ui.onNodeWithText("轻点发送 · 长按预览").assertExists()
        // Swipe right: stickers (page 1) -> emoji (page 0).
        ui.onNodeWithTag("sticker-tray").performTouchInput{swipeRight()}
        waitTag("emoji-grid")
        ui.waitUntil(5000){prefs.getString("tab","")=="emoji"}
        ui.onNodeWithTag("tray-tab-emoji").assertIsSelected()
        ui.onNodeWithTag("tray-tab-stickers").assertIsNotSelected()
        ui.onNodeWithTag("emoji-backspace").assertExists()
        assertTrue(ui.onAllNodesWithText("轻点发送 · 长按预览").fetchSemanticsNodes().isEmpty())
        shot("v214-emoji-page")
        // Category strip scrolls horizontally without flipping the outer pager.
        ui.onNodeWithTag("emoji-category-全部").performTouchInput{swipeLeft()}
        ui.waitForIdle()
        waitTag("emoji-grid")
        ui.onNodeWithTag("tray-tab-emoji").assertIsSelected()
        assertEquals("emoji",prefs.getString("tab",""))
        // Swipe left: emoji (page 0) -> stickers (page 1).
        ui.onNodeWithTag("emoji-grid").performTouchInput{swipeLeft()}
        ui.waitUntil(5000){prefs.getString("tab","")=="stickers"}
        waitTag("sticker-tray")
        ui.onNodeWithTag("tray-tab-stickers").assertIsSelected()
        ui.onNodeWithTag("tray-tab-emoji").assertIsNotSelected()
        ui.onNodeWithText("轻点发送 · 长按预览").assertExists()
        assertTrue(ui.onAllNodesWithTag("emoji-backspace").fetchSemanticsNodes().isEmpty())
        shot("v214-sticker-page")
        // Bottom tab click animates back to emoji and persists once settled.
        ui.onNodeWithTag("tray-tab-emoji").performClick()
        ui.waitUntil(5000){prefs.getString("tab","")=="emoji"}
        waitTag("emoji-grid")
        ui.onNodeWithTag("tray-tab-emoji").assertIsSelected()
        // Reopening the tray restores the settled page from prefs.
        ui.onNodeWithTag("chat-stickers").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("emoji-grid").fetchSemanticsNodes().isEmpty()}
        ui.onNodeWithTag("chat-stickers").performClick()
        waitTag("emoji-grid")
        ui.onNodeWithTag("tray-tab-emoji").assertIsSelected()
    }

    @Test fun cursorInsertionSelectionMovesAndWholeEmojiOverflowRejectionRespectDraftVersion(){
        app();openChat()
        ui.onNodeWithTag("message-input").performTextInput("你好")
        ui.waitUntil(5000){draftText()=="你好"}
        val initial=version()
        ui.onNodeWithTag("message-input").performTextInputSelection(TextRange(0))
        ui.waitForIdle()
        assertEquals("cursor movement must not bump draftVersion",initial,version())
        ui.onNodeWithTag("message-input").performTextInputSelection(TextRange(1))
        ui.waitForIdle()
        assertEquals(initial,version())
        ui.onNodeWithTag("chat-stickers").performClick()
        waitTag("sticker-tray")
        ui.onNodeWithTag("tray-tab-emoji").performClick()
        waitTag("emoji-cell-😊")
        ui.onNodeWithTag("emoji-cell-😊").performClick()
        ui.waitUntil(5000){draftText()=="你😊好"}
        assertEquals(initial+1,version())
        assertEquals(TextRange(3),vm.chatDrafts.getValue(role).selection.value)
        ui.onNodeWithTag("emoji-cell-😊").performClick()
        ui.waitUntil(5000){draftText()=="你😊😊好"}
        assertEquals(initial+2,version())
        ui.onNodeWithTag("emoji-backspace").performClick()
        ui.waitUntil(5000){draftText()=="你😊好"}
        assertEquals(initial+3,version())
        val atLimit=initial+3
        ui.runOnIdle{
            vm.chatDrafts.getValue(role).apply{
                text.value="a".repeat(ChatComposerRules.MAX_CHARS-1)
                selection.value=TextRange(ChatComposerRules.MAX_CHARS-1)
                composition.value=null
            }
        }
        ui.waitUntil(5000){draftText().length==ChatComposerRules.MAX_CHARS-1}
        ui.onNodeWithTag("emoji-cell-😊").performClick()
        ui.waitForIdle()
        assertEquals("whole emoji cannot fit",ChatComposerRules.MAX_CHARS-1,draftText().length)
        assertEquals("rejected insert keeps draftVersion unchanged",atLimit,version())
        assertFalse(draftText().contains("😊"))
    }
}
