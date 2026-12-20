package app.lianxu.independent

import org.junit.Assert.*
import org.junit.Test

class CompanionSendPromptTest {
    private fun tool(name:String)=mapOf<String,Any>("type" to "function","function" to mapOf("name" to name))
    private val read=tool("agent_history_search")
    private val write=tool("agent_memory_update")
    private fun request(input:String="原话")=(CompanionPrompt.build(
        Friend("a","合成角色","合成人设"),RolePrompts(),
        emptyList(),input,listOf(PromptReference("核心记忆 M1@1","合成事实",true,"M1")),pending=listOf("待确认事实")) as PromptBuild.Ready).request
    private fun check(tools:List<Map<String,Any>>,expected:String) {
        val original=request();val sent=CompanionPrompt.forSend(original,tools)
        assertTrue(sent.messages.first().content.contains(expected))
        assertFalse(sent.messages.first().content.contains("目前没有可用的网页搜索或浏览工具"))
        assertTrue(sent.messages.first().content.contains("行动以本轮授权为准"))
        assertFalse(sent.messages.first().content.contains("不要自行给正文加时间标签"))
        assertFalse(sent.messages.first().content.contains("只有对方开启主动联系后，你才有机会再考虑要不要找对方，不能保证准时联系或一定送到"))
        assertFalse(sent.messages.first().content.contains("没有开放联网、主动聊天或工具执行能力"))
        assertEquals(listOf("system","system","user","system"),sent.messages.map{it.role})
        val pending=sent.messages.single{"[几条还不确定的旧印象" in it.content}
        assertTrue("待确认事实" in pending.content)
        assertEquals(write in tools,"若本次提供记忆写入工具" in pending.content)
        assertEquals(read in tools,"想核对以前聊过的事，可以顺手翻一下聊天记录。" in sent.messages.first().content)
        assertEquals(listOf("M1"),pending.memoryIds);assertTrue("合成事实" in pending.content)
        assertEquals(tools,sent.tools)
        assertEquals("原话",original.messages.single{it.role=="user"}.content)
        assertEquals("原话",sent.messages.single{it.role=="user"}.content)
        assertEquals(sent.messages.last(),sent.messages.single{it.turnContext})
        assertTrue(sent.messages.last().turnContext)
        assertEquals(sent,CompanionPrompt.forSend(sent,tools))
        assertFalse(CompanionPrompt.THINKING_REMINDER.contains("【"));assertFalse(CompanionPrompt.THINKING_REMINDER.contains("】"))
        assertTrue(original.messages.first().content.contains(CompanionPrompt.NO_MEMORY_TOOLS))
    }
    @Test fun recalledAndEmptyTurnsShareTheSerializedPrefixThroughAllHistory(){
        val history=listOf(Message(1,"a","昨天的问题",true,0),Message(2,"a","昨天的回答",false,1000),
            Message(3,"a","今天的问题",true,86_400_000),Message(4,"a","今天的回答",false,86_401_000))
        val config=ModelConfig("local","合成","custom","https://example.invalid","local",16384,2048)
        val fact=PromptReference("关键词记忆","窗边座位",related=true,memoryId="M1")
        fun body(refs:List<PromptReference>,tools:List<Map<String,Any>>):org.json.JSONObject {
            val ready=CompanionPrompt.build(Friend("a","角色","人设"),RolePrompts(),history,"继续",refs,
                now=java.time.Instant.ofEpochMilli(86_402_000),zone=java.time.ZoneOffset.UTC) as PromptBuild.Ready
            return ImageWire.body(config,CompanionPrompt.forSend(ready.request,tools),true)
        }
        for(tools in listOf(listOf(read,write),listOf(write),emptyList())){
            val recalled=body(listOf(fact),tools)
            val empty=body(emptyList(),tools)
            assertEquals(recalled.optJSONArray("tools")?.toString(),empty.optJSONArray("tools")?.toString())
            val a=recalled.getJSONArray("messages")
            val b=empty.getJSONArray("messages")
            assertEquals(a.length(),b.length())
            val current=(0 until a.length()).last{a.getJSONObject(it).getString("role")=="user"}
            val differences=(0 until a.length()).filter{a.getJSONObject(it).toString()!=b.getJSONObject(it).toString()}
            assertEquals(listOf(1),differences)
            val prefix=(2 until current).map{a.getJSONObject(it).getString("content")}
            assertEquals(history.map{it.text},prefix.filterNot{it.startsWith("距离上一条消息")})
            assertEquals(1,prefix.count{it.startsWith("距离上一条消息")})
            assertEquals(read in tools,"想核对以前聊过的事，可以顺手翻一下聊天记录" in a.getJSONObject(0).getString("content"))
            assertFalse(CompanionPrompt.REMEMBERING_EMPTY in a.toString())
            assertEquals("system",b.getJSONObject(1).getString("role"))
            val emptyRecallIndex=(0 until b.length()).first{b.getJSONObject(it).getString("content")=="[本轮回忆]\n${CompanionPrompt.REMEMBERING_EMPTY}"}
            assertEquals(1,emptyRecallIndex)
            assertEquals("继续",b.getJSONObject(current).getString("content"))
        }
    }

    @Test fun noTools(){check(emptyList(),CompanionPrompt.NO_MEMORY_TOOLS)}
    @Test fun recallOnly(){check(listOf(read),"本次仅提供记忆回查工具，不能调用记忆写入工具")}
    @Test fun writeOnly(){check(listOf(write),"本次仅提供记忆写入工具，不能调用记忆回查工具")}
    @Test fun bothTools(){check(listOf(read,write),"本次提供记忆回查与写入工具")}
    @Test fun readablePermissionsOnlyReplaceTheOwnedSpanAndPreserveProtectedPayloads(){
        val input="写入仍须通过来源、版本及保护校验。\n{\"source\":12,\"state\":\"active\"}"
        val profile="用户自写：viewpoint/interest/habit；来源12v1，不能替换这些字。"
        val base=(CompanionPrompt.build(Friend("a","角色",profile),RolePrompts(),emptyList(),input) as PromptBuild.Ready).request
        val call=ChatToolCall("call-12","agent_memory_update","{\"source\":12,\"revision\":1}")
        val result=WireMessage("tool","{\"success\":true,\"source\":12,\"version\":1}",toolCallId=call.id,name=call.name)
        val request=base.copy(messages=base.messages+WireMessage("assistant","",listOf(call))+result)
        val original=request.messages.first();val originalRange=original.capabilityRange!!
        for(tools in listOf(emptyList(),listOf(read),listOf(write),listOf(read,write))){
            val sent=CompanionPrompt.forSend(request,tools);val head=sent.messages.first();val range=head.capabilityRange!!
            val expected=original.content.removeRange(originalRange).let { text ->
                if(read in tools) text else text.removeSuffix("\n").removeSuffix(original.toolInstructions.single().text)+"\n"
            }
            assertEquals(expected,head.content.removeRange(range))
            assertTrue(head.content.contains(profile));assertEquals(result,sent.messages.single{it.role=="tool"})
            assertEquals(call,sent.messages.single{it.toolCalls.isNotEmpty()}.toolCalls.single())
            assertEquals(input,sent.messages.single{it.role=="user"}.content)
            assertEquals(tools,sent.tools)
            assertEquals(sent.messages.indexOfFirst{it.role=="assistant"}+1,sent.messages.indexOfFirst{it.role=="tool"})
            assertTrue(sent.messages.last().turnContext)
            if(write in tools)assertTrue(head.content.substring(range).contains("核对来源和版本，并遵守保护要求"))
        }
    }
    @Test fun repeatedToolRoundsKeepOneOriginalTailAfterIntactPairs(){
        val original=request();val context=original.messages.last();var current=original
        repeat(3){i->
            val call=ChatToolCall("call-$i","agent_history_search","{}")
            current=current.copy(messages=current.messages+WireMessage("assistant","",listOf(call))+WireMessage("tool","原始结果 $i",toolCallId=call.id,name=call.name))
            val before=current.messages.filterNot{it.turnContext||it.thinkingContext}
            current=CompanionPrompt.forSend(current,listOf(read))
            assertEquals(context,current.messages.last());assertEquals(1,current.messages.count{it.turnContext||it.thinkingContext})
            // The program-owned capability wording in the first message changes on the first send.
            assertEquals(before.filter{it.role!="system"},current.messages.filter{it.role!="system"})
            assertTrue(current.messages.first().content.contains("本次仅提供记忆回查工具"))
            assertEquals("原话",current.messages.single{it.role=="user"}.content)
            assertEquals(1,current.messages.sumOf{m->Regex.fromLiteral("[思考语言]").findAll(m.content).count()})
            assertEquals(before.filter{it.role=="tool"},current.messages.filter{it.role=="tool"})
            assertEquals(current,CompanionPrompt.forSend(current,listOf(read)))
        }
        assertEquals(listOf("call-0","call-1","call-2"),current.messages.filter{it.role=="tool"}.map{it.toolCallId})
    }
    @Test fun lookalikeUserTextStaysUntouched(){
        val input="[程序时间参考，不是用户原话] 用户引用\n"+CompanionPrompt.NO_MEMORY_TOOLS
        val original=request(input)
        val sent=CompanionPrompt.forSend(original,listOf(write))
        assertEquals(input,sent.messages.single{it.role=="user"}.content)
        assertFalse(sent.messages.last().content.contains("内部判断提示"))
        assertTrue(sent.messages.single{it.turnContext}.content.contains("[当前时间]"))
        assertEquals(original.messages.last(),sent.messages.last())
    }
    @Test fun droppedToolsAndFallbackDoNotRetainPermissionClaims(){
        val base=request()
        val both=CompanionPrompt.forSend(base,listOf(read,write))
        val writeOnly=CompanionPrompt.forSend(both,listOf(write))
        assertTrue(writeOnly.messages.first().content.contains("本次仅提供记忆写入工具"))
        val none=CompanionPrompt.forSend(writeOnly,emptyList())
        assertTrue(none.messages.first().content.contains(CompanionPrompt.NO_MEMORY_TOOLS))
        assertFalse(none.messages.first().content.contains("本次提供记忆回查与写入工具"))
        assertEquals(CompanionPrompt.forSend(base,emptyList()),none)
        val candidate=none.messages.single { "待确认事实" in it.content }
        assertTrue("还不确定的旧印象" in candidate.content)
        assertFalse("可顺手更新" in candidate.content)
        assertEquals(both,CompanionPrompt.forSend(none,listOf(read,write)))
    }
    @Test fun userTextAndMediaStayVerbatimWhenTheTailMoves(){
        val image=ChatImageRef("a",7,"/synthetic/image.jpg","image/jpeg","synthetic-hash",32,32)
        val base=(CompanionPrompt.build(Friend("a","角色","合成人设"),RolePrompts(),emptyList(),"带图原话",inputImage=image,currentMessageId=7) as PromptBuild.Ready).request
        val call=ChatToolCall("media-call","agent_history_search","{}")
        val tool=WireMessage("tool","合成结果",toolCallId=call.id,name=call.name)
        val sent=CompanionPrompt.forSend(base.copy(messages=base.messages+WireMessage("assistant","",listOf(call))+tool),emptyList())
        val user=sent.messages.single{it.role=="user"}
        assertEquals("带图原话",user.content);assertEquals(listOf(image),user.imageRefs);assertEquals("7",user.sourceMessageId)
        assertEquals(tool,sent.messages.single{it.role=="tool"})
        assertTrue(sent.messages.last().turnContext)
        assertEquals(sent.messages.last(),sent.messages.single{it.turnContext})
    }
    @Test fun naturalRulesSurviveToolContinuationWithoutMovingTimeOrPayloads(){
        val original=request();val call=ChatToolCall("natural-call","agent_history_search","{}")
        val result=WireMessage("tool","原始来源结果",toolCallId=call.id,name=call.name)
        val continued=CompanionPrompt.forSend(original.copy(messages=original.messages+WireMessage("assistant","",listOf(call))+result),listOf(read))
        assertTrue(continued.messages.first().content.contains(CompanionPrompt.REMEMBERING_GUIDANCE.replace("{{user}}","旅人")))
        assertEquals(1,continued.messages.count{CompanionPrompt.REMEMBERING_GUIDANCE.replace("{{user}}","旅人") in it.content})
        assertEquals(original.messages.last(),continued.messages.last());assertEquals(result,continued.messages.first{it.role=="tool"})
        assertTrue(continued.messages.first().content.contains("不能调用记忆写入工具"))
    }
}
