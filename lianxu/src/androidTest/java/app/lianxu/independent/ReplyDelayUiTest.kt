package app.lianxu.independent

import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class ReplyDelayUiTest {
    private val visualRequests=java.util.concurrent.CopyOnWriteArrayList<List<String>>()
    @get:Rule(order=0) val fixture=MockChatFixture({object:TextChatClient {
        override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
            syntheticCompanionStage(request)?.let { return it }
            visualRequests+=request.messages.filter { it.images.isNotEmpty() }.map { it.sourceMessageId }
            return TextChatResult.Success("收到")
        }
    }})
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()
    private fun appState():AppState {
        lateinit var vm:AppState
        ui.activityRule.scenario.onActivity { vm=ViewModelProvider(it)[AppState::class.java] }
        ui.waitUntil(20000){vm.ready}
        return vm
    }
    private fun shot(name:String) {
        val inst=InstrumentationRegistry.getInstrumentation()
        ui.waitForIdle();Thread.sleep(500);inst.uiAutomation.waitForIdle(200,3000)
        val night=inst.targetContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK==Configuration.UI_MODE_NIGHT_YES
        val file=File(inst.targetContext.getExternalFilesDir("reply-delay"),name+"-"+(if(night)"dark" else "light")+".png")
        val bitmap=inst.uiAutomation.takeScreenshot()
        try{file.outputStream().use{assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}}finally{bitmap.recycle()}
    }
    @Test fun highlightTravelsBetweenPresetsBeforeSettling() {
        val vm=appState()
        ui.runOnIdle { vm.home();vm.tab=2 }
        ui.onNodeWithTag("settings-reply-delay").performClick()
        val marker=ui.onNodeWithTag("delay-highlight",useUnmergedTree=true)
        fun center()=marker.fetchSemanticsNode().boundsInRoot.center.x
        val start=center()
        val last=ui.onNodeWithTag("delay-preset-5")
        val end=last.fetchSemanticsNode().boundsInRoot.center.x
        assertTrue(start<end)
        ui.mainClock.autoAdvance=false
        try {
            last.performClick()
            ui.mainClock.advanceTimeBy(80)
            if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
                assertTrue("选中胶囊应经过两档之间",center() in (start+1f)..(end-1f))
            } else {
                assertEquals("系统关闭动画时直接到达选中的档位",end,center(),2f)
            }
            ui.mainClock.advanceTimeBy(1000)
            assertEquals(end,center(),2f)
        } finally { ui.mainClock.autoAdvance=true }
    }

    @Test fun settingsSheetHelpValidationAndSave() {
        val vm=appState()
        ui.runOnIdle{vm.home();vm.tab=2}
        val row=ui.onNodeWithTag("settings-reply-delay")
        row.assertIsDisplayed();shot("01-settings")
        row.performClick()
        val info=ui.onNodeWithTag("delay-info")
        info.assertIsDisplayed()
        val error=ui.onNodeWithText("请输入 0 到 30 之间的整数秒")
        error.assertDoesNotExist();shot("02-sheet")
        info.performTouchInput { longClick() }
        ui.onNodeWithText("回复延迟说明").assertIsDisplayed();shot("03-info")
        val automation=InstrumentationRegistry.getInstrumentation().uiAutomation
        val outside = ui.onNodeWithText("保存").fetchSemanticsNode().boundsInWindow.center
        android.os.ParcelFileDescriptor.AutoCloseInputStream(
            automation.executeShellCommand("input tap ${outside.x.toInt()} ${outside.y.toInt()}")
        ).use { it.readBytes() }
        ui.waitUntil(5000) { ui.onAllNodesWithText("回复延迟说明").fetchSemanticsNodes().isEmpty() }
        info.performClick()
        ui.onNodeWithText("回复延迟说明").assertIsDisplayed()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        ui.onNodeWithTag("delay-input").performTextReplacement("31")
        error.assertExists();ui.onNodeWithText("保存").assertIsNotEnabled()
        ui.onNodeWithTag("delay-preset-3").performClick().assertIsSelected()
        ui.onNodeWithText("+").performClick()
        ui.onNodeWithTag("delay-input").assertTextContains("4")
        for (v in listOf(0,1,2,3,5)) ui.onNodeWithTag("delay-preset-$v").assertIsNotSelected()
        ui.onNodeWithText("−").performClick()
        ui.onNodeWithTag("delay-preset-3").assertIsSelected()
        ui.onNodeWithTag("delay-preset-0").performClick().assertIsSelected()
        ui.onNodeWithText("保存").performClick()
        ui.waitUntil(5000){runBlocking { ReplyDelay.seconds(vm.processing.store)==0 }}
        row.assertTextContains("立刻回复")
    }

    @Test fun typingAndTrayPauseThenBlankRestartsFullCountdown() {
        val vm=appState();val role="seed-lin"
        ui.runOnIdle { vm.open("chat",role) }
        val input=ui.onNodeWithTag("message-input")
        input.performTextReplacement("第一句")
        ui.onNodeWithTag("send-message").performClick()
        input.performTextReplacement("半句")
        fun pending()=vm.turns.lastOrNull { it.friendId==role }?.state==TurnState.PENDING
        ui.waitUntil(5000){pending()}
        Thread.sleep(2200)
        assertTrue(pending());ui.onNodeWithTag("chat-title").assertTextContains("林间")
        input.performTextReplacement("   ")
        ui.onNodeWithTag("chat-stickers").performClick()
        Thread.sleep(2100)
        assertTrue(pending());assertFalse(vm.chatReplyStarted)
        var closedAt=0L
        ui.onNodeWithTag("chat-stickers").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick){ action ->
            closedAt=android.os.SystemClock.elapsedRealtime();action()
        }
        ui.waitUntil(12000){vm.chatReplyStarted || !pending()}
        assertTrue(android.os.SystemClock.elapsedRealtime()-closedAt >= 1900)
        ui.waitUntil(20000){vm.turns.lastOrNull{it.friendId==role}?.state==TurnState.COMPLETED}
    }

    @Test fun burstThroughComposerSendsOneVisualReply() {
        val vm=appState();val role="seed-lin";val store=vm.processing.store
        assertTrue(Stickers.add(store,StickerFixtures.gif.inputStream()))
        ChatImages.setEnabled(store.writableDatabase,false)
        val entry=Stickers.list(store.readableDatabase).first()
        ui.runOnIdle { vm.open("chat",role) }
        val field=ui.onNodeWithTag("message-input")
        field.performTextReplacement("两张图一起看")
        repeat(2) {
            ui.onNodeWithTag("chat-stickers").performClick()
            val tag="sticker-"+entry.id
            ui.waitUntil(5000){ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag(tag).performClick()
        }
        val send=ui.onNodeWithTag("send-message")
        send.performClick()
        ui.waitUntil(20000){vm.turns.count{it.friendId==role}==3 && vm.turns.last().state==TurnState.COMPLETED}
        val turns=vm.turns.filter{it.friendId==role}
        assertEquals(listOf(TurnState.SUPERSEDED,TurnState.SUPERSEDED,TurnState.COMPLETED),turns.map{it.state})
        assertEquals(listOf(turns.take(2).map{it.userMessageId.toString()}),visualRequests.toList())
    }

    @Test fun stickerPreservesDraftQuoteAndPhotoThroughCompletion() {
        val vm=appState();val store=vm.processing.store;val role="seed-lin"
        assertTrue(Stickers.add(store,StickerFixtures.gif.inputStream()))
        val entry=Stickers.list(store.readableDatabase).first()
        val photo=ChatImages.prepare(StickerFixtures.png("抱","合成",android.graphics.Color.WHITE).inputStream())
        val original=runBlocking { store.messagesFor(role).first() }
        val quote=ChatReplyQuote(original.id,original.mine,original.text)
        ui.runOnIdle { vm.open("chat",role) }
        ui.onNodeWithTag("message-input").performTextReplacement("半句草稿")
        ui.runOnIdle { vm.chatDrafts.getValue(role).apply { image.value=photo;this.quote.value=quote } }
        ui.onNodeWithTag("chat-stickers").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("sticker-"+entry.id).fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("sticker-"+entry.id).performClick()
        ui.waitUntil(5000){vm.turns.any{it.friendId==role}}
        val t=vm.turns.last{it.friendId==role}
        val message=runBlocking{requireNotNull(store.message(t.userMessageId))}
        assertEquals("",message.text);assertEquals(entry.hash,message.sticker?.hash)
        assertNull(message.image);assertNull(t.replyQuote)
        Thread.sleep(2200)
        assertFalse(vm.chatReplyStarted)
        ui.onNodeWithTag("back").performClick()
        ui.waitUntil(20000){vm.turns.any{it.id==t.id && it.state==TurnState.COMPLETED}}
        val draft=vm.chatDrafts.getValue(role)
        assertEquals("半句草稿",draft.text.value);assertEquals(quote,draft.quote.value);assertSame(photo,draft.image.value)
    }

    @Test fun leavingAndBackgroundingReleasePausedReplies() {
        val vm=appState()
        runBlocking{vm.processing.store.setPreference(ReplyDelay.KEY,"30")}
        for((index,role) in listOf("seed-lin","seed-an").withIndex()){
            ui.runOnIdle{vm.open("chat",role)}
            val field=ui.onNodeWithTag("message-input")
            field.performTextReplacement("已发");ui.onNodeWithTag("send-message").performClick()
            field.performTextReplacement("未发")
            ui.waitUntil(5000){vm.turns.any{it.friendId==role && it.state==TurnState.PENDING}}
            if(index==0)ui.onNodeWithTag("back").performClick()
            else {
                val automation=InstrumentationRegistry.getInstrumentation().uiAutomation
                android.os.ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand("input keyevent KEYCODE_HOME")).use { it.readBytes() }
            }
            ui.waitUntil(16000){vm.turns.any{it.friendId==role && it.state==TurnState.COMPLETED}}

        }
    }
}
