package app.lianxu.independent

import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class StickerWallUiTest {
    @Volatile private var rejectImages=false
    @Volatile private var rejectRetry=false
    @Volatile private var beforeImageReply:(suspend ()->Unit)?=null
    @get:Rule(order=0) val fixture=MockChatFixture({object:TextChatClient{
        override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
            if(request.messages.any{it.images.isNotEmpty()}){
                beforeImageReply?.invoke()
                if(rejectImages)return TextChatResult.Failure(ChatFailure.IMAGE_LIMIT)
            }
            if(rejectRetry)return TextChatResult.Failure(ChatFailure.TIMEOUT)
            return syntheticCompanionStage(request)?:TextChatResult.Success("【Mock API 测试】"+request.latestUserText())
        }
    }})
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()
    private val inst=InstrumentationRegistry.getInstrumentation()
    private fun shot(part:String){
        ui.waitForIdle();inst.uiAutomation.waitForIdle(180,2500)
        val night=inst.targetContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK==Configuration.UI_MODE_NIGHT_YES
        val file=File(inst.targetContext.getExternalFilesDir("sticker-p1"),part+"-"+(if(night)"dark"else"light")+".png")
        val image=inst.uiAutomation.takeScreenshot()
        file.outputStream().use{assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,it))};image.recycle()
    }
    @Test fun panelPreservesBottomAndHistoricalReadingPosition() {
        val vm=ViewModelProvider(ui.activity)[AppState::class.java]
        ui.waitUntil(20000){vm.ready}
        val role="seed-lin"
        val ledger=ChatLedger(vm.processing.store)
        kotlinx.coroutines.runBlocking {
            repeat(18) { i ->
                val turn=ledger.begin(role,"第${i+1}次散步","fixture")
                check(ledger.finish(turn.id,turn.attempt,"今天也一起走到了第${i+1}站。"))
            }
            vm.refreshChat()
        }
        ui.runOnIdle { vm.open("chat",role) }
        val latest=ui.onNodeWithText("今天也一起走到了第18站。",useUnmergedTree=true)
        val toggle=ui.onNodeWithTag("chat-stickers")
        fun assertBottom() {
            latest.assertIsDisplayed()
            val bottom=latest.fetchSemanticsNode().boundsInRoot.bottom
            val input=ui.onNodeWithTag("message-input").fetchSemanticsNode().boundsInRoot.top
            assertTrue(bottom <= input)
        }
        assertBottom()
        shot("chat-before")
        toggle.performClick()
        assertBottom()
        shot("chat-anchored-panel")
        ui.activityRule.scenario.onActivity{it.onBackPressedDispatcher.onBackPressed()}
        ui.onNodeWithTag("sticker-tray").assertDoesNotExist()
        assertBottom()
        ui.onNodeWithTag("message-input").performClick()
        fun imeVisible()=ui.activity.window.decorView.rootWindowInsets?.isVisible(android.view.WindowInsets.Type.ime())==true
        ui.waitUntil(6000){imeVisible()}
        toggle.performClick()
        ui.waitUntil(6000){!imeVisible()}
        assertBottom()
        ui.onNodeWithTag("message-input").performClick()
        ui.waitUntil(6000){imeVisible()}
        ui.onNodeWithTag("sticker-tray").assertDoesNotExist()
        assertBottom()
        ui.activityRule.scenario.onActivity { it.window.insetsController?.hide(android.view.WindowInsets.Type.ime()) }
        ui.waitUntil(6000){!imeVisible()}
        ui.onNodeWithTag("chat-history").performScrollToIndex(7)
        val anchor=ui.onNodeWithText("第4次散步",useUnmergedTree=true)
        val y=anchor.fetchSemanticsNode().boundsInRoot.top
        toggle.performClick()
        assertEquals(y,anchor.fetchSemanticsNode().boundsInRoot.top,1f)
        toggle.performClick()
        assertEquals(y,anchor.fetchSemanticsNode().boundsInRoot.top,1f)
    }

    @Test fun panelSendsWithoutCaptionAndRoundCompletes(){
        lateinit var vm:AppState
        ui.activityRule.scenario.onActivity{vm=ViewModelProvider(it)[AppState::class.java]}
        ui.waitUntil(20000){vm.ready}
        val store=vm.processing.store
        assertTrue(Stickers.add(store,StickerFixtures.gif.inputStream()))
        val entry=Stickers.list(store.readableDatabase).first()
        ui.runOnIdle{vm.open("chat","seed-lin")}
        ui.onNodeWithTag("chat-stickers").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("sticker-"+entry.id).fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("sticker-"+entry.id).performClick()
        ui.waitUntil(30000){vm.turns.any{it.friendId=="seed-lin" && it.state in setOf(TurnState.COMPLETED,TurnState.FAILED)}}
        val turn=vm.turns.last{it.friendId=="seed-lin"}
        assertEquals(turn.failure.toString()+" "+turn.failureDetail,TurnState.COMPLETED,turn.state)
        ui.onNodeWithTag("sticker-message-"+turn.userMessageId,useUnmergedTree=true).assertExists()
        assertEquals(entry.hash,Stickers.snapshot(store.readableDatabase,turn.userMessageId)?.hash)
    }

    @Test fun outgoingStickersAlignWithAvatarAndClipBothMediaTypes(){
        lateinit var vm:AppState
        ui.activityRule.scenario.onActivity{vm=ViewModelProvider(it)[AppState::class.java]}
        ui.waitUntil(20000){vm.ready}
        val store=vm.processing.store
        val role="seed-lin"
        val caption="看这张表情，你觉得我想说些什么？"
        val ledger=ChatLedger(store)
        fun seed(bytes:ByteArray,body:String):Long=kotlinx.coroutines.runBlocking {
            check(Stickers.add(store,bytes.inputStream()))
            val entry=Stickers.list(store.readableDatabase).first()
            val turn=ledger.begin(role,body,"fixture",sticker=StickerSnapshot(entry.hash,entry.label,entry.origin))
            check(ledger.finish(turn.id,turn.attempt,"收到啦。"))
            turn.userMessageId
        }
        val photo=seed(StickerFixtures.png("🐧","抱抱",0xffece4f0.toInt()),caption)
        val gif=seed(StickerFixtures.gif,"")
        kotlinx.coroutines.runBlocking{vm.refreshChat()}
        ui.runOnIdle{vm.open("chat",role)}
        val history=ui.onNodeWithTag("chat-history")
        val dp=ui.activity.resources.displayMetrics.density
        for(id in listOf(photo,gif)){
            val tag="sticker-message-$id"
            history.performScrollToNode(hasTestTag(tag))
            val art=ui.onNodeWithTag(tag,true).assertIsDisplayed().fetchSemanticsNode().boundsInWindow
            val avatar=ui.onNodeWithTag("self-avatar-$id",true).fetchSemanticsNode().boundsInWindow
            assertEquals(8f,(avatar.left-art.right)/dp,1f)
            assertEquals(avatar.top,art.top,1f)
            if(id==photo){
                val words=ui.onNodeWithTag("bubble-$id-0",true).fetchSemanticsNode().boundsInWindow
                assertEquals(art.right,words.right,1f)
                assertEquals(12f,(words.top-art.bottom)/dp,1f)
            }
            val screen=inst.uiAutomation.takeScreenshot()
            try{
                val x=art.left.toInt()
                val y=art.top.toInt()
                val background=screen.getPixel(x-2,y+2)
                assertEquals(background,screen.getPixel(x+1,y+1))
                assertNotEquals(background,screen.getPixel(x+(12*dp).toInt(),y+2))
            }finally{screen.recycle()}
        }
        history.performScrollToNode(hasTestTag("sticker-message-$photo"));shot("user-alignment")
    }

    @Test fun imageLimitKeepsCaptionAndLabelRetryUsesSameUserMessage(){
        lateinit var vm:AppState
        ui.activityRule.scenario.onActivity{vm=ViewModelProvider(it)[AppState::class.java]}
        ui.waitUntil(20000){vm.ready}
        val store=vm.processing.store
        assertTrue(Stickers.add(store,StickerFixtures.gif.inputStream()))
        val entry=Stickers.list(store.readableDatabase).single()
        assertTrue(Stickers.update(store.writableDatabase,entry,"移动圆点"))
        kotlinx.coroutines.runBlocking { store.setPreference(ReplyDelay.KEY,"0") }
        rejectImages=true
        ui.runOnIdle{vm.open("chat","seed-lin")}
        ui.onNodeWithTag("message-input").performTextReplacement("保留这句附文")
        ui.onNodeWithTag("chat-stickers").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("sticker-"+entry.id).fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("sticker-"+entry.id).performClick()
        ui.waitUntil(30000){vm.turns.any{it.state==TurnState.FAILED}}
        val failed=vm.turns.last{it.friendId=="seed-lin"}
        assertEquals(ChatFailure.IMAGE_LIMIT,failed.failure)
        ui.onNodeWithTag("message-input").assertTextContains("保留这句附文")
        ui.waitUntil(5000) {
            ui.onAllNodes(hasText("改用标签发送") and isEnabled()).fetchSemanticsNodes().size == 1
        }
        ui.onNodeWithText("改用标签发送").performClick()
        ui.waitUntil(30000){vm.turns.any{it.id==failed.id && it.state==TurnState.COMPLETED}}
        ui.onNodeWithTag("message-input").assertTextContains("保留这句附文")
        assertEquals("",kotlinx.coroutines.runBlocking { store.message(failed.userMessageId) }?.text)
        val snapshot=Stickers.snapshot(store.readableDatabase,failed.userMessageId)
        assertEquals("移动圆点",snapshot?.label);assertTrue(snapshot?.textOnly==true)
    }

    @Test fun labelRetryIsDisabledWhileThePreviousRequestIsStillSending(){
        val vm=ViewModelProvider(ui.activity)[AppState::class.java]
        ui.waitUntil(20000){vm.ready}
        val store=vm.processing.store
        val ledger=ChatLedger(store)
        val db=store.writableDatabase
        assertTrue(Stickers.add(store,StickerFixtures.stillGif.inputStream()))
        val entry=Stickers.list(db).single()
        assertTrue(Stickers.update(db,entry,"移动圆点"))
        val sticker=StickerSnapshot(entry.hash,"移动圆点","manual")
        runBlocking { store.setPreference(ReplyDelay.KEY,"0") }
        val entered=CompletableDeferred<Unit>()
        val release=CompletableDeferred<Unit>()
        beforeImageReply={entered.complete(Unit);release.await()}
        rejectImages=true
        var failedId=""
        try {
            ui.runOnIdle { vm.open("chat","seed-lin");assertTrue(vm.sendSticker(sticker)) }
            ui.waitUntil(20000){entered.isCompleted}
            val failed=runBlocking {
                val turn=ledger.all().last{it.friendId=="seed-lin"}
                assertTrue(ledger.fail(turn.id,turn.attempt,ChatFailure.IMAGE_LIMIT))
                vm.refreshChat()
                vm.turns.single{it.id==turn.id}
            }
            failedId=failed.id
            ui.runOnIdle {
                assertEquals(TurnState.FAILED,failed.state)
                assertTrue(vm.chatSending)
                vm.retryStickerLabel(failed)
            }
            ui.onNodeWithTag("retry-sticker-label-$failedId").assertIsNotEnabled()
            assertEquals(sticker,Stickers.snapshot(db,failed.userMessageId))
        } finally { release.complete(Unit) }
        ui.waitUntil(20000){!vm.chatSending}
        ui.onNodeWithTag("retry-sticker-label-$failedId").assertIsEnabled()
    }

    @Test fun failedLabelRetryUpdatesTheOpenPageWithoutAddingAMessage(){
        lateinit var vm:AppState
        ui.activityRule.scenario.onActivity{vm=ViewModelProvider(it)[AppState::class.java]}
        ui.waitUntil(20000){vm.ready}
        val store=vm.processing.store
        assertTrue(Stickers.add(store,StickerFixtures.gif.inputStream()))
        val entry=Stickers.list(store.readableDatabase).single()
        assertTrue(Stickers.update(store.writableDatabase,entry,"移动圆点"))
        kotlinx.coroutines.runBlocking { store.setPreference(ReplyDelay.KEY,"0") }
        rejectImages=true
        ui.runOnIdle{vm.open("chat","seed-lin")}
        ui.onNodeWithTag("chat-stickers").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("sticker-"+entry.id).fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("sticker-"+entry.id).performClick()
        ui.waitUntil(30000){vm.turns.any{it.friendId=="seed-lin" && it.state==TurnState.FAILED}}
        val failed=vm.turns.last{it.friendId=="seed-lin"}
        val ids=vm.messages.map{it.id}
        val before=kotlinx.coroutines.runBlocking{store.messageFingerprints().getValue("seed-lin")}
        rejectRetry=true
        ui.waitUntil(5000) {
            ui.onAllNodes(hasText("改用标签发送") and isEnabled()).fetchSemanticsNodes().size == 1
        }
        ui.onNodeWithText("改用标签发送").performClick()
        ui.waitUntil(30000){vm.turns.any{it.id==failed.id && it.attempt>failed.attempt && it.state==TurnState.FAILED}}
        val fresh=kotlinx.coroutines.runBlocking{store.message(failed.userMessageId)}
        assertEquals(true,fresh?.sticker?.textOnly)
        assertNotEquals(before,kotlinx.coroutines.runBlocking{store.messageFingerprints().getValue("seed-lin")})
        assertEquals(ids,vm.messages.map{it.id})
        assertEquals(fresh?.sticker,vm.messages.single{it.id==failed.userMessageId}.sticker)
        ui.onNodeWithTag("retry-sticker-label-${failed.id}").assertDoesNotExist()
    }

    private fun showStickerFailure(dark:Boolean,narrow:Boolean=false,label:String="开心"):ChatTurn {
        val vm=ViewModelProvider(ui.activity)[AppState::class.java]
        ui.waitUntil(20000){vm.ready}
        val store=vm.processing.store
        val ledger=ChatLedger(store)
        val failed=runBlocking {
            check(Stickers.add(store,StickerFixtures.png("🐱","开心",0xfff4ecd9.toInt()).inputStream()))
            val entry=Stickers.list(store.readableDatabase).single()
            if(label.isNotBlank())check(Stickers.update(store.writableDatabase,entry,label))
            val turn=ledger.begin("seed-lin","今天天气真好呀","fixture",
                sticker=StickerSnapshot(entry.hash,label,if(label.isBlank())entry.origin else "manual"))
            check(ledger.fail(turn.id,turn.attempt,ChatFailure.IMAGE_LIMIT))
            vm.refreshChat()
            turn
        }
        ui.activityRule.scenario.onActivity{ activity->
            vm.open("chat","seed-lin")
            activity.setContent{
                LianxuTheme(dark){
                    if(narrow){
                        val density=LocalDensity.current.density
                        CompositionLocalProvider(LocalDensity provides Density(density,1.6f)){
                            Box(Modifier.requiredWidth(320.dp).fillMaxHeight()){Lianxu(vm)}
                        }
                    }else Lianxu(vm)
                }
            }
        }
        return failed
    }

    @Test fun stickerLabelRetrySitsBesideRetryBelowTheFailedMessage(){
        val mode=InstrumentationRegistry.getArguments().getString("stickerRetryShots")
        val turn=showStickerFailure(dark=mode=="dark")
        val controls=hasAnyAncestor(hasTestTag("turn-state-${turn.id}"))
        val retry=ui.onNode(hasTestTag("retry-turn-${turn.id}") and controls).assertIsDisplayed()
        val label=ui.onNode(hasTestTag("retry-sticker-label-${turn.id}") and controls).assertIsDisplayed()
        val reason=ui.onNodeWithTag("turn-failure-${turn.id}").assertTextEquals("没发出去，点这里看原因")
        val sticker=ui.onNodeWithTag("sticker-message-${turn.userMessageId}",true).assertIsDisplayed()
        val composer=ui.onNodeWithTag("chat-input-bar")
        val retryBounds=retry.fetchSemanticsNode().boundsInWindow
        val labelBounds=label.fetchSemanticsNode().boundsInWindow
        assertTrue(sticker.fetchSemanticsNode().boundsInWindow.bottom<=reason.fetchSemanticsNode().boundsInWindow.top)
        assertTrue(reason.fetchSemanticsNode().boundsInWindow.bottom<=retryBounds.top)
        assertEquals(retryBounds.top,labelBounds.top,1f)
        assertTrue(retryBounds.right<labelBounds.left)
        assertTrue(labelBounds.bottom<composer.fetchSemanticsNode().boundsInWindow.top)
        retry.assertHeightIsAtLeast(48.dp)
        label.assertHeightIsAtLeast(48.dp)
        ui.onAllNodesWithText("改用标签发送").assertCountEquals(1)
        if(mode!=null){
            ui.waitForIdle()
            val image=checkNotNull(inst.uiAutomation.takeScreenshot())
            try {
                assertEquals(1080,image.width)
                assertEquals(2400,image.height)
                File(ui.activity.filesDir,"sticker-retry-$mode.png").outputStream().use{
                    assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,it))
                }
            } finally { image.recycle() }
        }
    }

    @Test fun stickerLabelRetryWrapsBelowRetryOnNarrowChatWithoutClipping(){
        val turn=showStickerFailure(dark=false,narrow=true)
        val retry=ui.onNodeWithTag("retry-turn-${turn.id}").assertIsDisplayed()
        val label=ui.onNodeWithTag("retry-sticker-label-${turn.id}").assertIsDisplayed()
        val retryBounds=retry.fetchSemanticsNode().boundsInWindow
        val labelBounds=label.fetchSemanticsNode().boundsInWindow
        assertEquals(retryBounds.left,labelBounds.left,1f)
        assertTrue(retryBounds.bottom<labelBounds.top)
        for(text in listOf("重试","改用标签发送")){
            val results=mutableListOf<TextLayoutResult>()
            ui.onNodeWithText(text,useUnmergedTree=true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult){assertTrue(it(results))}
            val layout=results.single()
            assertEquals(text,1,layout.lineCount)
            assertFalse(text,layout.isLineEllipsized(0))
            assertEquals(text,text.length,layout.getLineEnd(0))
            assertTrue("$text exceeds width: ${layout.getLineRight(0)} / ${layout.size.width}",
                layout.getLineRight(0)<=layout.size.width+1f)
            assertTrue("$text exceeds height: ${layout.getLineBottom(0)} / ${layout.size.height}",
                layout.getLineBottom(0)<=layout.size.height+1f)
        }
    }

    @Test fun failedStickerWithoutLabelOnlyOffersRetry(){
        val turn=showStickerFailure(dark=false,label="")
        ui.onNodeWithTag("retry-turn-${turn.id}").assertIsDisplayed().assertIsEnabled()
        ui.onNodeWithTag("retry-sticker-label-${turn.id}").assertDoesNotExist()
    }

    @Test fun blankStickerInTextModeOffersManualLabelAndNoModelDisablesFill(){
        lateinit var vm:AppState
        ui.activityRule.scenario.onActivity{vm=ViewModelProvider(it)[AppState::class.java]}
        ui.waitUntil(20000){vm.ready}
        val store=vm.processing.store
        ChatImages.setEnabled(store.writableDatabase,true)
        assertTrue(Stickers.add(store,StickerFixtures.gif.inputStream()))
        val entry=Stickers.list(store.readableDatabase).single()
        ui.runOnIdle{vm.open("chat","seed-lin")}
        ui.onNodeWithTag("chat-stickers").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("sticker-"+entry.id).fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("sticker-"+entry.id).performClick()
        ui.onNodeWithText("补标签").assertIsDisplayed().performClick()
        ui.onNodeWithTag("sticker-label").assertIsDisplayed()
        inst.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        ui.waitUntil(30000){vm.turns.any{it.state==TurnState.COMPLETED}}
        val vault=ModelVault(inst.targetContext,fixture.namespace,store)
        vault.list().forEach{vault.delete(it.id)}
        ui.runOnIdle{vm.open("toolbox-stickers")}
        ui.onNodeWithText("一键补全").performClick()
        ui.onNodeWithText("请先配置可看图的聊天模型或辅助视觉模型").assertIsDisplayed()
        ui.onNodeWithText("开始补全").assertIsNotEnabled()
    }

    @Test fun visibleGifActuallyAnimatesInPanelAndInChatBubble(){
        lateinit var vm:AppState
        ui.activityRule.scenario.onActivity{vm=ViewModelProvider(it)[AppState::class.java]}
        ui.waitUntil(20000){vm.ready}
        val store=vm.processing.store
        assertTrue(Stickers.add(store,StickerFixtures.gif.inputStream()))
        val entry=Stickers.list(store.readableDatabase).single()
        fun changes(tag:String){
            val node=ui.onNodeWithTag(tag,useUnmergedTree=true)
            node.assertIsDisplayed()
            val rect=node.fetchSemanticsNode().boundsInWindow
            val samples=mutableSetOf<Int>()
            for(i in 0..9){
                val b=inst.uiAutomation.takeScreenshot()
                try{
                    var hash=1
                    var dots=0
                    val pad=10
                    for(y in rect.top.toInt()+pad until rect.bottom.toInt()-pad step 4){
                        for(x in rect.left.toInt()+pad until rect.right.toInt()-pad step 4){
                            // Track the GIF's moving brown dot. Ignore placeholders and changes outside the artwork.
                            if((b.getPixel(x,y) and 0x00ffffff)==0x544432){hash=31*hash+x+193*y;dots++}
                        }
                    }
                    if(dots>2)samples+=hash
                }finally{b.recycle()}
                if(samples.size>=2)return
                Thread.sleep(81)
            }
            fail("可见 GIF 在十次实屏采样中未改变")
        }
        ui.runOnIdle{vm.open("chat","seed-lin")}
        ui.onNodeWithTag("chat-stickers").performClick()
        changes("sticker-"+entry.id)
        ui.waitUntil(5000){ui.onAllNodesWithTag("sticker-"+entry.id).fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("sticker-"+entry.id).performClick()
        ui.waitUntil(30000){vm.turns.any{it.state==TurnState.COMPLETED}}
        val turn=vm.turns.last{it.friendId=="seed-lin"}
        changes("sticker-message-"+turn.userMessageId)
    }

    @Test fun trayWallOrganizeEditAndFill(){
        lateinit var vm:AppState
        ui.activityRule.scenario.onActivity{vm=ViewModelProvider(it)[AppState::class.java]}
        ui.waitUntil(20000){vm.ready}
        val store=vm.processing.store
        val icons=listOf("🐱","🐻","🐼","🐰","🐶","🦊","🐧","🐥","🦦","🐸","🐯")
        val words=listOf("收到","晚安","摸鱼","等等我","好耶","偷笑","抱抱","早呀","发呆","点头","加油")
        val colors=listOf(0xffffe5cf,0xffede4f2,0xffe4ebdc,0xfff6e0e7,0xffe2edf3)
        icons.forEachIndexed{i,icon->
            val bytes=StickerFixtures.png(icon,words[i],colors[i%colors.size].toInt())
            assertTrue(Stickers.add(store,bytes.inputStream()))
            if(i%3!=0)Stickers.update(store.writableDatabase,Stickers.list(store.readableDatabase).first(),words[i])
        }
        assertTrue(Stickers.add(store,StickerFixtures.gif.inputStream()))
        ui.runOnIdle{vm.open("chat","seed-lin")}
        ui.onNodeWithTag("chat-stickers").performClick()
        ui.onNodeWithTag("sticker-manage").assertIsDisplayed();shot("chat-panel")
        ui.onNodeWithTag("sticker-manage").performClick()
        ui.onNodeWithTag("sticker-import").assertIsDisplayed();ui.onNodeWithText("一键补全").assertIsDisplayed()
        shot("library")
        val item=Stickers.list(store.readableDatabase)[1]
        ui.onNodeWithText("整理").performClick();ui.onNodeWithTag("sticker-"+item.id).performClick()
        ui.onNodeWithText("移到最前").assertIsEnabled();shot("organize")
        ui.onNodeWithText("移到最前").performClick()
        ui.onNodeWithTag("sticker-"+item.id).performClick()
        ui.onNodeWithTag("sticker-label").assertIsDisplayed();shot("editor")
        ui.onNodeWithTag("sticker-label").performTextReplacement("新标签");ui.onNodeWithText("保存").performClick()
        ui.onNodeWithText("一键补全").performClick();ui.onNodeWithText("开始补全").assertIsEnabled();shot("fill-confirm")
        ui.onNodeWithText("取消").performClick()
        ui.onNodeWithTag("back").performClick()
        ui.onNodeWithTag("message-input").assertIsDisplayed()
    }

    @Test fun panelLibraryShowLabelCaptionsWithShots(){
        lateinit var vm:AppState
        ui.activityRule.scenario.onActivity{vm=ViewModelProvider(it)[AppState::class.java]}
        ui.waitUntil(20000){vm.ready}
        val store=vm.processing.store
        assertTrue(Stickers.add(store,StickerFixtures.png("🐱","开心",0xfff4ecd9.toInt()).inputStream()))
        assertTrue(Stickers.add(store,StickerFixtures.gif.inputStream()))
        assertTrue(Stickers.update(store.writableDatabase,Stickers.list(store.readableDatabase).first(),"开心"))
        val entry=Stickers.list(store.readableDatabase).first{it.label.isNotBlank()}
        ui.runOnIdle{vm.open("chat","seed-lin")}
        ui.onNodeWithTag("chat-stickers").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("sticker-manage").fetchSemanticsNodes().isNotEmpty()}
        ui.waitUntil(10000){ui.onAllNodesWithTag("sticker-"+entry.id).fetchSemanticsNodes().isNotEmpty()}
        // 选表情面板：首格“管理”、标签小字、未标注格子。
        ui.onNodeWithText("管理").assertIsDisplayed()
        ui.onNodeWithText("开心").assertExists()
        ui.onAllNodesWithText("未标注",substring=false).assertCountEquals(1)
        Thread.sleep(300)
        shot130("sticker-panel-light")
        // 表情管理页：首格“添加”、同名标签小字。
        ui.onNodeWithTag("sticker-manage").performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("sticker-"+entry.id).fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithText("添加").assertIsDisplayed()
        ui.onNodeWithText("开心").assertExists()
        Thread.sleep(300)
        shot130("sticker-library-light")
    }

    private fun shot130(part:String){
        ui.waitForIdle();inst.uiAutomation.waitForIdle(180,2500)
        val dir=checkNotNull(inst.targetContext.getExternalFilesDir("research-130")).apply{mkdirs()}
        val image=inst.uiAutomation.takeScreenshot()
        File(dir,"$part.png").outputStream().use{assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,it))};image.recycle()
    }

    @Test fun panelDarkShot(){
        lateinit var vm:AppState
        ui.activityRule.scenario.onActivity{vm=ViewModelProvider(it)[AppState::class.java]}
        ui.waitUntil(20000){vm.ready}
        val store=vm.processing.store
        assertTrue(Stickers.add(store,StickerFixtures.png("🐱","开心",0xfff4ecd9.toInt()).inputStream()))
        assertTrue(Stickers.update(store.writableDatabase,Stickers.list(store.readableDatabase).single(),"开心"))
        val entry=Stickers.list(store.readableDatabase).single()
        ui.activityRule.scenario.onActivity{ activity->
            vm.open("chat","seed-lin")
            activity.setContent{ LianxuTheme(dark=true){ Lianxu(vm) } }
        }
        ui.onNodeWithTag("chat-stickers").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("sticker-manage").fetchSemanticsNodes().isNotEmpty()}
        ui.waitUntil(10000){ui.onAllNodesWithTag("sticker-"+entry.id).fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithText("开心").assertExists()
        Thread.sleep(300)
        shot130("sticker-panel-dark")
    }
}
