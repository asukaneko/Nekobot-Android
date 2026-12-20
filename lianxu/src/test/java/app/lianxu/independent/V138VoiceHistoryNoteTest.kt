package app.lianxu.independent

import java.time.Instant
import java.time.ZoneOffset
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class V138VoiceHistoryNoteTest {
    private fun voice(text:String)=ReplyPart(text,true)
    private fun text(text:String)=ReplyPart(text,false)
    private fun bodyAndLayout(parts:List<ReplyPart>)=OrderedChatReply.body(parts) to OrderedChatReply.encode(parts)
    private fun note(parts:List<ReplyPart>):String?{
        val (body,layout)=bodyAndLayout(parts)
        return CompanionPrompt.voiceHistoryNote(body,layout)
    }

    @Test fun pureVoiceAndMixedRepliesMapToNeutralHistoryNotes(){
        for(parts in listOf(listOf(voice("一句语音")),listOf(voice("第一段"),voice("第二段")))){
            val value=note(parts)
            assertEquals("[历史记录] 上条回复为语音",value)
            assertFalse(value!!.contains(OrderedChatReply.TOOL_NAME))
            assertFalse("收听" in value)
        }
        val mixed=listOf(text("第一段\n带换行"),voice("语音一"),text("中间文字"),voice("语音二"))
        assertEquals("[历史记录] 上条回复含 2 段语音",note(mixed))
        val (body,layout)=bodyAndLayout(mixed)
        assertEquals(mixed,OrderedChatReply.decode(body,layout))
    }

    @Test fun stickerAndVoiceMergeIntoOneHistoryNoteAndOtherCasesStayUnchanged(){
        val friend=Friend("a","角色","测试")
        val snap=StickerSnapshot("a".repeat(64),"捂脸猫","manual")
        val voiceNote="[历史记录] 上条回复含 1 段语音"
        val user=Message(1,"a","用户原话",true,0)
        fun build(reply:Message,notes:Map<Long,String>)=CompanionPrompt.build(friend,RolePrompts(),listOf(user,reply),"继续聊",
            now=Instant.EPOCH,zone=ZoneOffset.UTC,recentVoiceNotes=notes) as PromptBuild.Ready

        val spokenSticker=Message(2,"a","我也笑出了声。",false,1,sticker=snap)
        val merged=build(spokenSticker,mapOf(2L to voiceNote)).request.messages
        val assistantAt=merged.indexOfFirst{it.role=="assistant"&&it.content==spokenSticker.text}
        assertTrue(assistantAt>=0)
        val after=merged[assistantAt+1]
        assertEquals("system",after.role)
        assertTrue(after.historyNote)
        assertTrue(after.sourceMessageId.isEmpty())
        assertEquals("上条回复里你通过 ${SendSticker.NAME} 工具附发了一张表情包（标签：捂脸猫）\n$voiceNote",after.content)
        assertEquals(1,merged.count{it.role=="system"&&"上条回复" in it.content})
        assertEquals(1,merged.count{it.historyNote})

        val textOnly=Message(2,"a","纯文字回复",false,1)
        val plain=build(textOnly,emptyMap()).request.messages
        assertTrue(plain.none{it.historyNote})
        assertEquals(plain,build(textOnly,mapOf(99L to voiceNote)).request.messages)

        val stickerOnly=Message(2,"a","",false,1,sticker=snap)
        val onlySticker=build(stickerOnly,mapOf(2L to voiceNote)).request.messages
        val onlyNote=onlySticker.single{it.historyNote}
        assertEquals("此时你通过 ${SendSticker.NAME} 工具发了一张表情包（标签：捂脸猫）",onlyNote.content)
        assertTrue(onlyNote.sourceMessageId.isEmpty())
        assertEquals(onlySticker,build(stickerOnly,emptyMap()).request.messages)

        val textAndSticker=Message(2,"a","有字也有图。",false,1,sticker=snap)
        val legacy=build(textAndSticker,emptyMap()).request.messages
        val legacyNote=legacy.single{it.historyNote}
        assertEquals("上条回复里你通过 ${SendSticker.NAME} 工具附发了一张表情包（标签：捂脸猫）",legacyNote.content)
        assertEquals(legacy,build(textAndSticker,mapOf(99L to voiceNote)).request.messages)
    }

    @Test fun mismatchedEditedOrLayoutlessRepliesAreSkippedSilently(){
        assertNull(CompanionPrompt.voiceHistoryNote("",null))
        val (body,layout)=bodyAndLayout(listOf(text("第一句"),voice("语音句")))
        assertNull(CompanionPrompt.voiceHistoryNote("改过的正文",layout))
        assertNull(CompanionPrompt.voiceHistoryNote(body,null))
        assertNull(CompanionPrompt.voiceHistoryNote(body,"  "))
        assertNull(CompanionPrompt.voiceHistoryNote(body,"not-a-layout"))
        val textOnly=bodyAndLayout(listOf(text("只剩文字")))
        assertNull(CompanionPrompt.voiceHistoryNote(textOnly.first,textOnly.second))
        assertNull(CompanionPrompt.voiceHistoryNote("   ",layout))
        val stickerOnly=listOf(ReplyPart("",false,true))
        val (stickerBody,stickerLayout)=bodyAndLayout(stickerOnly)
        assertNull(CompanionPrompt.voiceHistoryNote(stickerBody,stickerLayout))
        val stickerAndVoice=bodyAndLayout(listOf(ReplyPart("",false,true),voice("带表情的语音")))
        assertEquals("[历史记录] 上条回复为语音",CompanionPrompt.voiceHistoryNote(stickerAndVoice.first,stickerAndVoice.second))
    }

    @Test fun transientDirectorModifiersDoNotChangeVoiceHistoryNoteOrLayout(){
        val parts=listOf(
            ReplyPart("第一句",true,voiceTone="轻柔一点",voiceGuidance=2.4),
            ReplyPart("中间文字",false,voiceTone="文字上误填",voiceGuidance=1.2),
            ReplyPart("第二句",true,voiceTone=null,voiceGuidance=3.0),
        )
        val body=OrderedChatReply.body(parts)
        val layout=OrderedChatReply.encode(parts)
        assertFalse(layout.contains("voiceTone"));assertFalse(layout.contains("voiceGuidance"));assertFalse(layout.contains("轻柔"))
        assertEquals(listOf(ReplyPart("第一句",true),ReplyPart("中间文字",false),ReplyPart("第二句",true)),OrderedChatReply.decode(body,layout))
        assertEquals("[历史记录] 上条回复含 2 段语音",CompanionPrompt.voiceHistoryNote(body,layout))
    }

    @Test fun historyNoteKeepsTurnContextAndToolPairsInOrderOnAllThreeWires(){
        val friend=Friend("a","角色","测试")
        val historyNote="[历史记录] 上条回复为语音"
        val current="当前输入XY"
        val history=listOf(Message(1,"a","第一问",true,0),Message(2,"a","上一条是语音回复。",false,1))
        val ready=CompanionPrompt.build(friend,RolePrompts(),history,current,emptyList(),now=Instant.EPOCH,zone=ZoneOffset.UTC,
            recentVoiceNotes=mapOf(2L to historyNote)) as PromptBuild.Ready
        val call=ChatToolCall("call-wire","agent_history_search","{}")
        val result=WireMessage("tool","合成结果",toolCallId=call.id,name=call.name)
        val request=ready.request.copy(messages=ready.request.messages+WireMessage("assistant","",toolCalls=listOf(call))+result)
        val sent=CompanionPrompt.forSend(request,emptyList())

        val chatConfig=ModelConfig("chat","合成","custom","https://example.invalid/v1","gpt-5")
        val chat=ImageWire.body(chatConfig,sent,false).getJSONArray("messages")
        val rows=(0 until chat.length()).map{chat.getJSONObject(it)}
        val assistantIndex=rows.indexOfFirst{it.optString("role")=="assistant"&&it.optString("content")=="上一条是语音回复。"}
        val noteIndex=rows.indexOfFirst{it.optString("role")=="system"&&it.optString("content")==historyNote}
        assertEquals(assistantIndex+1,noteIndex)
        val userIndex=rows.indexOfFirst{it.optString("role")=="user"&&it.optString("content")==current}
        assertTrue(userIndex>noteIndex)
        val toolCallIndex=rows.indexOfFirst{it.has("tool_calls")}
        val toolIndex=rows.indexOfFirst{it.optString("role")=="tool"}
        assertEquals(toolCallIndex+1,toolIndex)
        assertEquals("call-wire",rows[toolIndex].optString("tool_call_id"))
        assertEquals("合成结果",rows[toolIndex].optString("content"))
        assertTrue(rows.last().optString("content").contains("[当前时间]"))

        val anthropicConfig=ModelConfig("anth","合成","custom-anthropic","https://relay.example.com","claude",64000,2048)
        val anthropic=AnthropicWire.body(anthropicConfig,sent,false).toString()
        val orderAnthropic=listOf(historyNote,current,"[当前时间]","call-wire","合成结果").map{anthropic.indexOf(it)}
        assertTrue(orderAnthropic.toString(),orderAnthropic.all{it>=0}&&orderAnthropic.zipWithNext().all{(a,b)->a<b})

        val responsesConfig=ModelConfig("resp","合成","custom-responses","https://relay.example.com","responses-model",64000,2048)
        val responses=ResponsesWire.body(responsesConfig,sent,false).toString()
        val orderResponses=listOf(historyNote,current,"[当前时间]","call-wire","合成结果").map{responses.indexOf(it)}
        assertTrue(orderResponses.toString(),orderResponses.all{it>=0}&&orderResponses.zipWithNext().all{(a,b)->a<b})

        // The merged note is one history message, never two adjacent system rows or a tool definition.
        assertEquals(1,sent.messages.count{it.content==historyNote})
        assertFalse(OrderedChatReply.definition.toString().contains("[历史记录]"))
    }

    @Test fun contextMatchesLegacyStampButRejectsTamperedStamp(){
        val friend=Friend("a","角色","测试")
        val context=ChatLedger.Context(friend,emptyList(),"","","new-stamp",legacyStamp="legacy-stamp")
        assertTrue(context.matchesStamp("new-stamp"))
        assertTrue(context.matchesStamp("legacy-stamp"))
        assertFalse(context.matchesStamp("tampered"))
        assertFalse(context.matchesStamp(""))
        val unchanged=ChatLedger.Context(friend,emptyList(),"","","same-stamp")
        assertEquals("same-stamp",unchanged.legacyStamp)
        assertTrue(unchanged.matchesStamp("same-stamp"))
        assertFalse(unchanged.matchesStamp("other"))
    }

    @Test fun researchFitKeepsOnlyNotesForTrimmedHistory(){
        val friend=Friend("a","角色","测试")
        val recent=listOf(
            Message(1,"a","旧问题",true,0),
            Message(2,"a","旧语音回复",false,1),
            Message(3,"a","新问题",true,2),
            Message(4,"a","新语音回复",false,3),
        )
        val notes=mapOf(
            2L to "[历史记录] 上条回复为语音",
            4L to "[历史记录] 上条回复含 2 段语音",
        )
        val seen=mutableListOf<List<Long>>()
        val request=ResearchReply.fit("[刚查到的公开资料]\n1. 合成要点","当前问题",recent,emptyList(),capacity=16384,outputLimit=2048){history,refs->
            seen+=history.map{it.id}
            if(history.size>2)PromptBuild.Blocked(ChatFailure.CONTEXT_NEEDS_MEMORY)
            else CompanionPrompt.build(friend,RolePrompts(),history,"当前问题",refs,capacity=16384,outputLimit=2048,
                now=Instant.EPOCH,zone=ZoneOffset.UTC,recentVoiceNotes=notes)
        }
        assertEquals(listOf(listOf(1L,2L,3L,4L),listOf(3L,4L)),seen)
        val contents=request.messages.map{it.content}
        assertTrue(contents.none{"上条回复为语音" in it})
        assertTrue(contents.any{"上条回复含 2 段语音" in it})
        assertTrue(request.messages.single{it.historyNote}.content=="[历史记录] 上条回复含 2 段语音")
    }
}
