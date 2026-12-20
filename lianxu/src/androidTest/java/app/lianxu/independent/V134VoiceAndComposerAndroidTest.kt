package app.lianxu.independent

import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.cert.Certificate
import javax.net.ssl.HttpsURLConnection
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

/** v134 voice reveal / top speaking status / composer scheme B evidence. */
class V134VoiceAndComposerAndroidTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private val shots get()=File(context.getExternalFilesDir(null),"research-134-shots").apply{mkdirs()}
    @get:Rule(order=0) val fixture=MockChatFixture({object:TextChatClient{
        override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
            syntheticCompanionStage(request)?.let{return it}
            awaitCancellation()
        }
    }})
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()
    private lateinit var app:AppState

    private fun ready(dark:Boolean=false,width:Int?=null,fontScale:Float=1f){
        ui.runOnIdle{app=ViewModelProvider(ui.activity)[AppState::class.java]}
        ui.waitUntil(15000){app.ready}
        ui.activityRule.scenario.onActivity{activity->
            activity.setContent{
                LianxuTheme(dark){
                    if(width==null) Lianxu(app)
                    else CompositionLocalProvider(LocalDensity provides Density(activity.resources.displayMetrics.density,fontScale)){
                        Box(Modifier.requiredWidth(width.dp).fillMaxHeight()){Lianxu(app)}
                    }
                }
            }
        }
        ui.runOnIdle{app.open("chat","seed-lin")}
        ui.waitUntil(15000){ui.onAllNodesWithTag("message-input").fetchSemanticsNodes().isNotEmpty()}
    }
    private fun hideKeyboard(){
        ui.runOnIdle{ui.activity.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
            .hideSoftInputFromWindow(ui.activity.window.decorView.windowToken,0)}
        ui.waitForIdle()
        InstrumentationRegistry.getInstrumentation().uiAutomation.waitForIdle(300,3000)
    }
    private fun shot(name:String){
        hideKeyboard()
        val bitmap=InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        try{File(shots,"$name.png").outputStream().use{assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}}
        finally{bitmap.recycle()}
    }
    private fun openComposer(dark:Boolean=false,width:Int?=null,fontScale:Float=1f){
        ready(dark,width,fontScale)
        hideKeyboard()
    }
    private fun assertIdleAndType(dark:Boolean,name:String,width:Int,fontScale:Float=1f){
        openComposer(dark,width,fontScale)
        ui.onNodeWithTag("message-placeholder",useUnmergedTree=true).assertExists()
        shot("$name-idle")
        ui.onNodeWithTag("message-input").performTextInput("今天想听你说点什么")
        ui.onNodeWithTag("message-placeholder",useUnmergedTree=true).assertDoesNotExist()
        shot("$name-typing")
    }

    @Test fun lightComposerEvidenceTrayKeyboardAndStop(){
        assertIdleAndType(false,"composer-light-400",400)
        val before=ui.onNodeWithTag("chat-stickers").fetchSemanticsNode().config
        ui.onNodeWithTag("chat-stickers").performClick()
        ui.waitUntil(5000){runCatching{ui.onNodeWithTag("chat-stickers").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription,"表情面板已打开"))}.isSuccess}
        shot("composer-light-400-tray")
        ui.onNodeWithTag("chat-stickers").performClick()
        ui.waitUntil(5000){runCatching{ui.onNodeWithTag("chat-stickers").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription,"表情面板已收起"))}.isSuccess}
        ui.onNodeWithTag("message-input").assertIsFocused()
        ui.onNodeWithTag("message-input").performTextClearance()
        ui.onNodeWithTag("message-input").performTextInput("合成停止态")
        ui.onNodeWithTag("send-message").performClick()
        ui.waitUntil(15000){ui.onAllNodesWithContentDescription("停止回复").fetchSemanticsNodes().isNotEmpty()}
        shot("composer-light-400-stop")
        ui.onNodeWithTag("message-input").performTextClearance()
        ui.waitUntil(3000){android.os.SystemClock.uptimeMillis()-app.chatDrafts.getValue("seed-lin").submittedAt.longValue>1000}
        ui.onNodeWithContentDescription("停止回复").performClick()
        ui.waitUntil(15000){!app.chatSending}
        assertTrue(before.toString().isNotEmpty())
    }

    @Test fun darkComposerEvidence(){
        assertIdleAndType(true,"composer-dark-400",400)
    }

    @Test fun smallScreenLargeMultilineComposerEvidence(){
        openComposer(true,320,2f)
        ui.onNodeWithTag("message-input").performTextInput("第一行\n第二行\n第三行\n第四行")
        val field=ui.onNodeWithTag("message-input").fetchSemanticsNode().boundsInRoot
        val bar=ui.onNodeWithTag("chat-input-bar").fetchSemanticsNode().boundsInRoot
        assertTrue(field.height/ ui.density.density>48f)
        assertTrue("multi-line bar stays usable",bar.height/ui.density.density<250f)
        shot("composer-dark-320-2x-multiline")
    }

    @Test fun voicePendingHidesPlaceholderShowsSpeakingAndReleasesInOrder()=runBlocking {
        ready()
        val store=app.processing.store
        ChatVoiceDelivery.pending.value=emptySet()
        ChatVoiceDelivery.pendingByRole.value=emptyMap()
        ChatVoiceDelivery.revision.value++
        val ledger=ChatLedger(store)
        val parts=listOf(ReplyPart("语音一",true),ReplyPart("文字二",false),ReplyPart("语音三",true),ReplyPart("文字四",false))
        val body=OrderedChatReply.body(parts)
        val layout=OrderedChatReply.encode(parts)
        val turn=ledger.begin("seed-lin","合成语音审核","fixture")
        assertTrue(ledger.finishWithMemory(turn.id,turn.attempt,body,onCompleted={db->OrderedChatReply.save(db,turn.id,layout)},
            displayReasoning="",layout=layout){true})
        val saved=ledger.all().single{it.id==turn.id}
        val messageId=requireNotNull(saved.assistantMessageId)
        val id0=OrderedChatReply.audioKey(saved,body,0,parts[0])
        val id2=OrderedChatReply.audioKey(saved,body,2,parts[2])
        ChatVoiceDelivery.registerPending(context,"seed-lin",listOf(id0,id2))
        ChatVoiceDelivery.revision.value++
        app.refreshChat()
        ui.waitUntil(15000){ui.onAllNodesWithTag("chat-status").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("chat-status").assertTextEquals("对方正在说话…")
        assertTrue("pending reply must not show a text placeholder",ui.onAllNodesWithText("正在合成语音…").fetchSemanticsNodes().isEmpty())
        assertTrue("zero-bubble voice row is hidden",ui.onAllNodesWithTag("message-$messageId").fetchSemanticsNodes().isEmpty())

        val wav=testVoiceWav(context.cacheDir,"v134-voice-one")
        val target=ChatVoiceDelivery.file(context,id0)
        target.parentFile?.mkdirs()
        wav.copyTo(target,overwrite=true)
        ChatVoiceDelivery.revision.value++
        ui.waitUntil(10000){ui.onAllNodesWithTag("message-$messageId").fetchSemanticsNodes().isNotEmpty() && ui.onAllNodesWithTag("chat-voice-bubble").fetchSemanticsNodes().isNotEmpty()}
        assertEquals(1,ui.onAllNodesWithTag("chat-voice-bubble").fetchSemanticsNodes().size)
        ui.onNodeWithTag("reply-part-1").assertIsDisplayed()
        ui.onNodeWithTag("reply-part-2").assertDoesNotExist()
        ui.onNodeWithTag("chat-status").assertTextEquals("对方正在说话…")
        shot("voice-speaking-light")

        ChatVoiceDelivery.pending.value=ChatVoiceDelivery.pending.value-id2
        ChatVoiceDelivery.pendingByRole.value=mapOf("seed-lin" to (ChatVoiceDelivery.pendingByRole.value["seed-lin"].orEmpty()-id2))
        ChatVoiceDelivery.revision.value++
        ui.waitUntil(10000){ui.onAllNodesWithTag("reply-part-2").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("reply-part-2").assertIsDisplayed()
        ui.onNodeWithTag("reply-part-3").assertIsDisplayed()
        ui.waitUntil(5000){ui.onAllNodesWithTag("chat-status").fetchSemanticsNodes().isEmpty()}

        ChatVoiceDelivery.registerPending(context,"seed-an",listOf("synthetic-other-role-voice"))
        ChatVoiceDelivery.revision.value++
        ui.waitUntil(5000){ui.onAllNodesWithTag("chat-status").fetchSemanticsNodes().isEmpty()}
        target.delete()
        ChatVoiceDelivery.pending.value=emptySet()
        ChatVoiceDelivery.pendingByRole.value=emptyMap()
        ChatVoiceDelivery.revision.value++
        Unit
    }

    @Test fun hiddenVoiceNotificationWaitsForRevealThenLocatesAndClearsTarget()=runBlocking{
        ready()
        ChatVoiceDelivery.pending.value=emptySet();ChatVoiceDelivery.pendingByRole.value=emptyMap()
        val ledger=ChatLedger(app.processing.store)
        val parts=listOf(ReplyPart("通知语音",true))
        val body=OrderedChatReply.body(parts)
        val layout=OrderedChatReply.encode(parts)
        val turn=ledger.begin("seed-lin","通知跳转","fixture")
        assertTrue(ledger.finishWithMemory(turn.id,turn.attempt,body,onCompleted={db->OrderedChatReply.save(db,turn.id,layout)},
            displayReasoning="",layout=layout){true})
        val saved=ledger.all().single{it.id==turn.id}
        val messageId=requireNotNull(saved.assistantMessageId)
        val id0=OrderedChatReply.audioKey(saved,body,0,parts[0])
        ChatVoiceDelivery.registerPending(context,"seed-lin",listOf(id0))
        ChatVoiceDelivery.revision.value++
        app.refreshChat()
        app.notificationOpen("seed-lin",messageId)
        ui.waitUntil(10000){app.notificationTarget==messageId}
        assertTrue("hidden voice target must not be located yet",ui.onAllNodesWithTag("message-$messageId").fetchSemanticsNodes().isEmpty())
        kotlinx.coroutines.delay(400)
        assertEquals("a still-hidden target must stay pending",messageId,app.notificationTarget)
        val wav=testVoiceWav(context.cacheDir,"v134-notify-${System.nanoTime()}")
        val target=ChatVoiceDelivery.file(context,id0).apply{parentFile?.mkdirs()}
        wav.copyTo(target,overwrite=true)
        ChatVoiceDelivery.revision.value++
        ui.waitUntil(10000){app.notificationTarget==null && ui.onAllNodesWithTag("message-$messageId").fetchSemanticsNodes().isNotEmpty()}
        target.delete();wav.delete()
        ChatVoiceDelivery.pending.value=emptySet()
        ChatVoiceDelivery.pendingByRole.value=emptyMap()
        ChatVoiceDelivery.revision.value++
        Unit
    }

    @Test fun voiceBarLongPressMenuScreenshot()=runBlocking{
        ready()
        ChatVoiceDelivery.pending.value=emptySet();ChatVoiceDelivery.pendingByRole.value=emptyMap()
        val ledger=ChatLedger(app.processing.store)
        val parts=listOf(ReplyPart("长按语音",true),ReplyPart("后面一句",false))
        val body=OrderedChatReply.body(parts)
        val layout=OrderedChatReply.encode(parts)
        val turn=ledger.begin("seed-lin","长按菜单","fixture")
        assertTrue(ledger.finishWithMemory(turn.id,turn.attempt,body,onCompleted={db->OrderedChatReply.save(db,turn.id,layout)},
            displayReasoning="",layout=layout){true})
        val saved=ledger.all().single{it.id==turn.id}
        val id0=OrderedChatReply.audioKey(saved,body,0,parts[0])
        val target=ChatVoiceDelivery.file(context,id0).apply{parentFile?.mkdirs()}
        val wav=testVoiceWav(context.cacheDir,"v134-menu-${System.nanoTime()}")
        wav.copyTo(target,overwrite=true)
        ChatVoiceDelivery.revision.value++
        app.refreshChat()
        ui.waitUntil(15000){ui.onAllNodesWithTag("chat-voice-bubble",true).fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("chat-voice-bubble",true).performScrollTo().performTouchInput{longClick()}
        ui.waitUntil(5000){ui.onAllNodesWithTag("chat-message-menu").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("chat-menu-copy").assertIsDisplayed()
        shot("voice-longpress-menu-light")
        ui.onNodeWithTag("chat-menu-dismiss").performClick()
        target.delete();wav.delete()
        ChatVoiceDelivery.revision.value++
        Unit
    }

    @Test fun manualSpeechStopsBeforeChainWhenSendingNewMessage()=runBlocking{
        val role="seed-lin"
        val text="今天辛苦了，早点休息。"
        val oldConnections=AppServices.voiceConnections
        val synthetic=SyntheticBreezeAccount(context,listOf("v134-manual"),listOf(role))
        val account=BreezeVoiceAccount(context)
        val audio=InstrumentationRegistry.getInstrumentation().context.assets.open("voice/modulated-tone.mp3").use{it.readBytes()}
        AppServices.voiceConnections=HttpsConnectionFactory{url:URL->
            val data=ByteArrayOutputStream()
            val speech=url.path.contains("text-to-speech")
            object:HttpsURLConnection(url){
                override fun connect(){}
                override fun disconnect(){}
                override fun usingProxy()=false
                override fun getCipherSuite()="fixture"
                override fun getLocalCertificates():Array<Certificate>?=null
                override fun getServerCertificates():Array<Certificate> = emptyArray()
                override fun getOutputStream()=data
                override fun getResponseCode():Int=200
                override fun getContentType()=if(speech)"audio/mpeg" else "application/json"
                override fun getInputStream()=when(url.path){
                    "/v1/models"->"""[{"model_id":"breeze-tts-2"}]""".byteInputStream()
                    "/v1/voices"->"""{"voices":[{"voice_id":"v","name":"样例"}],"has_more":false}""".byteInputStream()
                    else->audio.inputStream()
                }
            }
        }
        try{
            val voice=account.refresh("v134-manual").single()
            account.enable(role,true)
            account.bind(role,voice,account.accountId())
            assertEquals(ManualSpeechStatus.Ready(account.target(role)!!),account.manualSpeechStatus(role))
            val messageId=runBlocking{
                Store(context,fixture.database).use{store->
                    val ledger=ChatLedger(store)
                    val turn=ledger.begin(role,"手动朗读测试","fixture")
                    assertTrue(ledger.finish(turn.id,turn.attempt,text))
                    requireNotNull(ledger.all().single{it.id==turn.id}.assistantMessageId)
                }
            }
            ready()
            ui.waitUntil(15000){ui.onAllNodesWithTag("bubble-$messageId-0",true).fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("bubble-$messageId-0",true).performScrollTo().performTouchInput{longClick()}
            ui.onNodeWithTag("chat-menu-speak").performClick()
            ui.waitUntil(5000){ui.onAllNodesWithTag("chat-speak-pill",true).fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("message-input").performTextInput("新消息")
            ui.onNodeWithTag("send-message").performClick()
            ui.waitUntil(5000){ui.onAllNodesWithTag("chat-speak-pill",true).fetchSemanticsNodes().isEmpty()}
            assertTrue(ui.onAllNodesWithText("正在生成声音…").fetchSemanticsNodes().isEmpty())
            ui.runOnIdle{app.stopReply(role)}
            ui.waitUntil(5000){!app.chatSending}
        }finally{
            synthetic.close()
            AppServices.voiceConnections=oldConnections
        }
        Unit
    }

    private fun shortWav(name:String,milliseconds:Int=260):File{
        val rate=8000
        val samples=(rate*milliseconds/1000).coerceAtLeast(rate/10)
        val data=ByteBuffer.allocate(samples*2).order(ByteOrder.LITTLE_ENDIAN)
        repeat(samples){i->data.putShort((1800*sin(2*PI*440*i/rate)).toInt().toShort())}
        val header=ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply{
            put("RIFF".toByteArray(Charsets.US_ASCII));putInt(36+samples*2)
            put("WAVEfmt ".toByteArray(Charsets.US_ASCII));putInt(16);putShort(1);putShort(1)
            putInt(rate);putInt(rate*2);putShort(2);putShort(16)
            put("data".toByteArray(Charsets.US_ASCII));putInt(samples*2)
        }
        return File(context.cacheDir,"v134-$name.wav").apply{outputStream().use{it.write(header.array());it.write(data.array())}}
    }

    @Test fun preRegisteredBatchStillStartsSynthesisInsteadOfEarlyReturn()=runBlocking{
        ChatVoiceDelivery.pending.value=emptySet();ChatVoiceDelivery.pendingByRole.value=emptyMap()
        val role="seed-lin";val id="v134-pre-${System.nanoTime()}"
        val target=ChatVoiceDelivery.file(context,id).apply{parentFile?.mkdirs()}
        val wav=shortWav("pre-${System.nanoTime()}")
        try{
            ChatVoiceDelivery.registerPending(context,role,listOf(id))
            assertTrue(id in ChatVoiceDelivery.pending.value)
            assertTrue(id in ChatVoiceDelivery.pendingByRole.value[role].orEmpty())
            val decoded=CompletableDeferred<Unit>()
            ChatVoiceDelivery.submitFile(target,role,id,{true},null,null,{decoded.complete(Unit)}){wav.readBytes()}
            withTimeout(3000){decoded.await()}
            withTimeout(5000){while(id in ChatVoiceDelivery.pending.value)delay(10)}
            assertTrue("pre-registration must not skip real synthesis",target.isFile)
            assertTrue(ChatVoiceDelivery.pendingByRole.value[role].orEmpty().isEmpty())
        }finally{
            target.delete();wav.delete();ChatVoiceDelivery.pending.value=emptySet();ChatVoiceDelivery.pendingByRole.value=emptyMap()
        }
        Unit
    }

    @Test fun naturalCompletionAutomaticallyPlaysTheNextVoice()=runBlocking{
        val first=shortWav("chain-first-${System.nanoTime()}")
        val second=shortWav("chain-second-${System.nanoTime()}")
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
        val playback=ChatVoicePlayback(scope)
        playback.chainValid={true}
        playback.chainProvider=VoiceChainProvider{ after->
            if(after.messageId==1L)VoiceChainCandidate(VoiceAnchor(2,0),"chain-next",second) else null
        }
        try{
            withContext(Dispatchers.Main){playback.toggle(first,260,{},VoiceAnchor(1,0))}
            withTimeout(5000){
                while(withContext(Dispatchers.Main){playback.stateFor(second)}!=VoicePlaybackState.Playing)delay(20)
            }
            assertEquals(VoicePlaybackState.Playing,withContext(Dispatchers.Main){playback.stateFor(second)})
        }finally{
            withContext(Dispatchers.Main){playback.cancelChain()}
            scope.cancel();first.delete();second.delete()
        }
        Unit
    }
}
