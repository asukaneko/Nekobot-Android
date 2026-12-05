package app.lianxu.independent

import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class RoleStickerUiTest {
    private val inst=InstrumentationRegistry.getInstrumentation()
    @get:Rule(order=0) val fixture=MockChatFixture({object:TextChatClient{
        override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
            syntheticCompanionStage(request)?.let { return it }
            val tool=request.tools.single { toolNameOf(it)==SendSticker.NAME }.toString()
            val pure="动图" in request.latestUserText()
            val label=if(pure)"挥手动图" else "企鹅抱抱"
            val candidate=Regex("""(S[1-8])[^S]{0,12}$label""").find(tool)?.groupValues?.get(1)?:error("missing $label")
            val sticker="""{"type":"sticker","id":"$candidate"}"""
            val parts=if(pure) sticker else """{"type":"text","text":"今天辛苦啦，抱抱你。"},$sticker"""
            return TextChatResult.Success("",listOf(ChatToolCall("media",SendSticker.NAME,"""{"segments":[$parts]}""")))
        }
    }})
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()
    private fun shot(name:String){
        val night=inst.targetContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK==Configuration.UI_MODE_NIGHT_YES
        val file=File(inst.targetContext.getExternalFilesDir("sticker-p2"),name+"-"+(if(night)"dark"else"light")+".png")
        ui.waitForIdle();inst.uiAutomation.waitForIdle(400,3000)
        val b=inst.uiAutomation.takeScreenshot()
        try{file.outputStream().use { assertTrue(b.compress(Bitmap.CompressFormat.PNG,100,it)) }}finally{b.recycle()}
    }

    @Test fun mixedAndPureRepliesHaveAlignedAvatarsAccessibleArtworkAndNoSpeechAction(){
        lateinit var vm:AppState
        ui.activityRule.scenario.onActivity{vm=ViewModelProvider(it)[AppState::class.java]}
        ui.waitUntil(20000){vm.ready}
        val store=vm.processing.store
        for((bytes,label) in listOf(StickerFixtures.png("🐧","抱抱",0xffece4f0.toInt()) to "企鹅抱抱",StickerFixtures.gif to "挥手动图")) {
            assertTrue(Stickers.add(store,bytes.inputStream()))
            assertTrue(Stickers.update(store.writableDatabase,Stickers.list(store.readableDatabase).first(),label))
        }
        ui.runOnIdle{vm.open("chat","seed-lin")}
        fun send(input:String,number:Int):Long {
            ui.runOnIdle { assertTrue(vm.send(input)) }
            ui.waitUntil(30000){vm.turns.count { it.friendId=="seed-lin" && it.state in setOf(TurnState.COMPLETED,TurnState.FAILED) }>=number}
            val t=vm.turns.last { it.friendId=="seed-lin" }
            assertEquals(t.failure.toString()+t.failureDetail,TurnState.COMPLETED,t.state)
            val id=requireNotNull(t.assistantMessageId)
            ui.onNodeWithTag("sticker-message-$id",true).assertIsDisplayed()
            return id
        }
        val first=send("今天有点累，能发张企鹅抱抱的表情包吗？",1)
        fun rect(tag:String)=ui.onNodeWithTag(tag,true).fetchSemanticsNode().boundsInWindow
        val words=rect("reply-part-0")
        val art=rect("sticker-message-$first")
        val avatar1=rect("reply-avatar-$first-0")
        val avatar2=rect("reply-avatar-$first-1")
        val dp=ui.activity.resources.displayMetrics.density
        assertEquals(words.left,art.left,1f);assertEquals(avatar1.left,avatar2.left,1f)
        assertEquals(art.top,avatar2.top,1f);assertEquals(12f,(art.top-words.bottom)/dp,1f)
        shot("role-mixed")
        val second=send("再发一张挥手动图表情包吧",2)
        val gif=ui.onNodeWithTag("sticker-message-$second",true)
        gif.assertContentDescriptionEquals("表情包：挥手动图")
        ui.onNodeWithText("GIF",useUnmergedTree=true).assertDoesNotExist()
        assertEquals(rect("reply-avatar-$second-0").top,rect("sticker-message-$second").top,1f)
        val bounds=rect("sticker-message-$second")
        val positions=mutableSetOf<Int>()
        repeat(12) {
            val bitmap=inst.uiAutomation.takeScreenshot()
            try {
                var dots=0;var sum=0
                for(y in bounds.top.toInt()+5 until bounds.bottom.toInt()-5 step 3)
                    for(x in bounds.left.toInt()+5 until bounds.right.toInt()-5 step 3)
                        if(bitmap.getPixel(x,y) and 0xffffff==0x544432){sum+=x;dots++}
                if(dots>0)positions+=sum/dots
            }finally{bitmap.recycle()}
            android.os.SystemClock.sleep(75)
        }
        assertTrue("GIF distinct positions $positions",positions.size>=2)
        shot("role-sticker")
        gif.performTouchInput { longClick() }
        ui.onNodeWithTag("chat-menu-speak").assertDoesNotExist()
        ui.onNodeWithTag("chat-menu-quote").performClick()
        ui.onNodeWithText("[表情：挥手动图]",substring=true,useUnmergedTree=true).assertExists()
    }
}
