package app.lianxu.independent

import org.junit.Assert.*
import org.junit.Test

/** Pure v134 voice reveal prefix and auto-chain scan rules. */
class V134VoiceRevealAndChainTest {
    private val role = "synthetic-role"
    private fun msg(id:Long, text:String, mine:Boolean=false)=Message(id,role,text,mine,id)
    private fun turn(messageId:Long, body:String, layout:String, attempt:Int=1)=ChatTurn(
        "turn-$messageId",role,messageId.toLong(),messageId,TurnState.COMPLETED,attempt,"cfg",null,replyLayout=layout
    )
    private fun voiceLayout(vararg parts:ReplyPart):Pair<String,String>{
        val list=parts.toList()
        val body=OrderedChatReply.body(list)
        return body to OrderedChatReply.encode(list)
    }

    @Test fun orderedGateStopsAtTheFirstPendingVoiceAndReleasesOnFailureOrReady() {
        val text0=ReplyPart("第一句",false)
        val voice0=ReplyPart("语音一",true)
        val voice2=ReplyPart("语音二",true)
        val sticker3=ReplyPart("",false,sticker=true)
        val parts=listOf(voice0,text0,voice2,sticker3)
        val (body,layout)=voiceLayout(*parts.toTypedArray())
        val turn=turn(1,body,layout)
        val id0=OrderedChatReply.audioKey(turn,body,0,voice0)
        val id2=OrderedChatReply.audioKey(turn,body,2,voice2)

        assertEquals(VoiceGate(0,true,0),VoiceReveal.ordered(parts,turn,body,setOf(id0,id2)){false})
        assertEquals(VoiceGate(2,true,2),VoiceReveal.ordered(parts,turn,body,setOf(id2)){it==id0})
        assertEquals(VoiceGate(4,false),VoiceReveal.ordered(parts,turn,body,emptySet()){false})
        assertEquals(VoiceGate(1,false),VoiceReveal.single(id0,emptySet()){false})
        assertEquals(VoiceGate(0,true,0),VoiceReveal.single(id0,setOf(id0)){false})
        assertEquals(VoiceGate(1,false),VoiceReveal.single(id0,setOf(id0)){it==id0})
    }

    @Test fun unreadCountsOnlyNewlyRevealedMessagesAndCapsOnePerMessage() {
        val tracker=ChatJumpUnreadTracker()
        val user=msg(1,"用户",true)
        val first=msg(10,"第一段")
        var update=tracker.prepare("role",listOf(user,first),null,0,0,true,turnKey={null},revealedCount={if(it==10L)1 else 0})
        tracker.commit(update)
        assertEquals(0,update.snapshot.newCount)
        val second=msg(11,"第二段")
        update=tracker.prepare("role",listOf(user,first,second),null,0,0,false,turnKey={null},revealedCount={if(it==10L||it==11L)1 else 0})
        tracker.commit(update)
        assertEquals(1,update.snapshot.newCount)
        update=tracker.prepare("role",listOf(user,first,second),null,0,0,false,turnKey={null},revealedCount={if(it==10L||it==11L)1 else 0})
        tracker.commit(update)
        assertEquals(1,update.snapshot.newCount)
    }

    @Test fun seenFirstSegmentThenSecondSegmentRevealsAndThinkingOnlyStaysZero() {
        val tracker=ChatJumpUnreadTracker()
        val user=msg(1,"用户",true)
        val voice=msg(10,"同一条语音")
        var update=tracker.prepare("role",listOf(user,voice),null,0,0,true,turnKey={null},revealedCount={if(it==10L)1 else 0})
        tracker.commit(update)
        assertEquals(0,update.snapshot.newCount)
        update=tracker.prepare("role",listOf(user,voice),null,0,0,false,turnKey={null},revealedCount={if(it==10L)2 else 0})
        tracker.commit(update)
        assertEquals("second released segment becomes one unread",1,update.snapshot.newCount)
        update=tracker.prepare("role",listOf(user,voice),null,0,0,false,turnKey={null},revealedCount={if(it==10L)2 else 0})
        tracker.commit(update)
        assertEquals("same message never counts twice",1,update.snapshot.newCount)

        val thinking=msg(11,"")
        val thinkingOnly=ChatJumpUnreadTracker()
        val empty=thinkingOnly.prepare("role",listOf(user,thinking),null,0,0,false,turnKey={null},revealedCount={0})
        assertEquals(0,empty.snapshot.newCount)
    }

    @Test fun chainScansAcrossTextAndStickersButStopsAtAUserMessage() {
        val (body1,layout1)=voiceLayout(ReplyPart("语音一",true),ReplyPart("文字",false),ReplyPart("语音二",true))
        val (body2,layout2)=voiceLayout(ReplyPart("开场",false),ReplyPart("语音三",true))
        val m1=msg(10,body1)
        val m2=msg(11,body2)
        val user=msg(12,"用户",true)
        val m4=msg(13,body2)
        val byAssistant=mapOf(10L to turn(10,body1,layout1),11L to turn(11,body2,layout2),13L to turn(13,body2,layout2))
        val messages=listOf(m1,m2,user,m4)
        assertEquals(VoiceAnchor(10,2),VoiceReveal.nextVoice(messages,byAssistant,emptySet(),VoiceAnchor(10,0)))
        assertEquals(VoiceAnchor(11,1),VoiceReveal.nextVoice(messages,byAssistant,emptySet(),VoiceAnchor(10,2)))
        assertNull(VoiceReveal.nextVoice(messages,byAssistant,emptySet(),VoiceAnchor(11,1)))
        assertNull(VoiceReveal.nextVoice(messages,byAssistant,setOf(11L),VoiceAnchor(10,2)))
    }

    @Test fun oldSingleVoiceParticipatesInTheChainWhenReadyOrPending() {
        val old=msg(20,"旧单语音")
        val turn=ChatTurn("turn-old","synthetic-role",20,20,TurnState.COMPLETED,1,"cfg",null)
        val byAssistant=mapOf(20L to turn)
        val pending=VoiceReveal.nextVoice(listOf(old),byAssistant,emptySet(),VoiceAnchor(10,0),
            singleVoice={"single-${it.id}"},pending=setOf("single-20"),fileExists={false})
        assertEquals(VoiceAnchor(20,0),pending)
        val ready=VoiceReveal.nextVoice(listOf(old),byAssistant,emptySet(),VoiceAnchor(10,0),
            singleVoice={"single-${it.id}"},fileExists={it=="single-20"})
        assertEquals(VoiceAnchor(20,0),ready)
    }
}
