package app.lianxu.independent

import android.graphics.Bitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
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
            val label=if(pure)"挥手动图" else "抱着"
            assertFalse("抱着" in tool || "挥手动图" in tool)
            val guide=request.messages.first()
            assertEquals("system",guide.role)
            val labels=org.json.JSONObject(guide.content.substringAfter("[可用表情目录]\n以下标签仅作图片说明："))
            assertEquals(2,labels.length())
            val candidate=labels.keys().asSequence().single { labels.getString(it)==label }
            val sticker="""{"type":"sticker","id":"$candidate"}"""
            val parts=if(pure) sticker else """{"type":"text","text":"今天辛苦啦，抱抱你。"},{"type":"text","text":"先歇一会儿，晚点再聊。\n[[lx-followup:60]]"},$sticker"""
            val reasoning=if(pure) "" else "先回应对方今天的疲惫，再顺着她想要抱抱的语气发一张表情。"
            val arguments=if(pure) """{"segments":[$parts],"sticker_only":true}""" else """{"segments":[$parts]}"""
            return TextChatResult.Success("",listOf(ChatToolCall("media",SendSticker.NAME,arguments)),displayReasoning=reasoning)
        }
    }})
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()
    private fun shot(){
        val file=File(inst.targetContext.filesDir,"role-sticker-with-reasoning.png")
        ui.waitForIdle();inst.uiAutomation.waitForIdle(400,3000)
        val b=inst.uiAutomation.takeScreenshot()
        try{file.outputStream().use { assertTrue(b.compress(Bitmap.CompressFormat.PNG,100,it)) }}finally{b.recycle()}
    }

    @Test fun mixedAndPureRepliesHaveAlignedAvatarsAccessibleArtworkAndNoSpeechAction(){
        lateinit var vm:AppState
        ui.activityRule.scenario.onActivity{vm=ViewModelProvider(it)[AppState::class.java]}
        ui.waitUntil(20000){vm.ready}
        val store=vm.processing.store
        runBlocking {
            vm.companion.setPolicy("seed-lin",true,"test")
            store.savePreference(QuietHours.KEY,QuietHours(enabled=false).encode())
        }
        for((bytes,label) in listOf(StickerFixtures.png("🐧","抱抱",0xffece4f0.toInt()) to "抱着",StickerFixtures.gif to "挥手动图")) {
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
        val first=send("今天有点累，想要抱抱表情包",1)
        fun rect(tag:String)=ui.onNodeWithTag(tag,true).fetchSemanticsNode().boundsInWindow
        fun avatar(id:Long,index:Int=0):androidx.compose.ui.geometry.Rect {
            val base="reply-avatar-$id"
            val tag=if(index==0) base else "$base-$index"
            ui.onNodeWithTag(tag,true).assertIsDisplayed()
            return rect(tag)
        }
        val timeline="timeline-node-thinking-message-$first"
        ui.waitUntil(10000){ui.onAllNodesWithTag(timeline,true).fetchSemanticsNodes().size==1}
        val words=rect("reply-part-0")
        val lastWords=rect("reply-part-1")
        val art=rect("sticker-message-$first")
        // 微信风：每个独立气泡各带一个左侧头像；思考条在气泡上方并左缩进 40dp 与气泡左边对齐。
        val firstAvatar=avatar(first,0)
        val secondAvatar=avatar(first,1)
        val thirdAvatar=avatar(first,2)
        val thinking=rect(timeline)
        val dp=ui.activity.resources.displayMetrics.density
        assertEquals(words.left,lastWords.left,1f)
        assertEquals(words.left,art.left,1f)
        assertEquals(words.left,thinking.left,1f)
        assertEquals(8f,(words.left-firstAvatar.right)/dp,1f)
        assertEquals(8f,(lastWords.left-secondAvatar.right)/dp,1f)
        assertEquals(8f,(art.left-thirdAvatar.right)/dp,1f)
        assertEquals(firstAvatar.top,words.top,1f)
        assertEquals(secondAvatar.top,lastWords.top,1f)
        assertEquals(thirdAvatar.top,art.top,1f)
        assertTrue(thinking.top<=words.top+1f)
        assertEquals(12f,(art.top-lastWords.bottom)/dp,1f)
        ui.onNodeWithTag("thinking-toggle-message-$first").performClick()
        ui.onNodeWithTag("thinking-text-message-$first",true).assertIsDisplayed()
        shot()

        ui.runOnIdle{vm.open("role-companion","seed-lin")}
        ui.waitUntil(10000){ui.onAllNodesWithText("追问 1").fetchSemanticsNodes().size==1}
        ui.onNodeWithTag("contact-pending").performScrollTo().performClick()
        ui.onNodeWithText("短时追问").assertIsDisplayed()
        ui.runOnIdle{vm.open("chat","seed-lin")}
        ui.waitUntil(10000){ui.onAllNodesWithTag("message-input").fetchSemanticsNodes().size==1}
        val second=send("再发一张挥手动图表情包吧",2)
        val gif=ui.onNodeWithTag("sticker-message-$second",true)
        gif.assertContentDescriptionEquals("表情包：挥手动图")
        ui.onNodeWithText("GIF",useUnmergedTree=true).assertDoesNotExist()
        val pureAvatar=avatar(second)
        val pureSticker=rect("sticker-message-$second")
        assertEquals(pureAvatar.top,pureSticker.top,1f)
        assertEquals(8f,(pureSticker.left-pureAvatar.right)/dp,1f)
        assertTrue(runBlocking { vm.queuedContacts("seed-lin").none { it.kind=="followup" } })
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
        gif.performTouchInput { longClick() }
        ui.onNodeWithTag("chat-menu-speak").assertDoesNotExist()
        ui.onNodeWithTag("chat-menu-quote").performClick()
        ui.onNodeWithText("[表情：挥手动图]",substring=true,useUnmergedTree=true).assertExists()
    }
}
