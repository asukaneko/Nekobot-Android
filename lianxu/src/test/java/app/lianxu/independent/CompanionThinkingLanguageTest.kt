package app.lianxu.independent

import org.junit.Assert.*
import org.junit.Test

class CompanionThinkingLanguageTest {
    @Test fun defaultOrBlankUsesTheApprovedBodyOnceInTheFooter() {
        val expected = "心里想事情全程用简体中文，直接站在你自己的性格、情绪和当下心境里顺着想，想到{{user}}就按平时习惯的方式叫；想清楚直接开口说给{{user}}听。"
        assertEquals(expected,CompanionPrompt.DEFAULT_THINKING_BODY)
        for (raw in listOf("", " \n\t")) {
            val sent = assemble(raw)
            assertEquals(expected.replace("{{user}}","小星"),thinkingBody(sent))
            assertEquals("你好",sent.messages.single { it.role=="user" }.content)
            assertFalse("默认思考段不留未展开的占位符",thinkingBody(sent).contains("{{"))
        }
    }

    @Test fun customReplacesDefaultInTheFooterAndKeepsEvidenceAndBoundaries() {
        val custom = "按 {{char}} 的习惯想，称呼 {{user}}。"
        val sent = assemble(custom)
        assertEquals("按 林间 的习惯想，称呼 小星。",thinkingBody(sent))
        assertFalse(sent.messages.any{CompanionPrompt.DEFAULT_THINKING_BODY in it.content})
        assertEquals("你好",sent.messages.single { it.role=="user" }.content)
        assertTrue(sent.messages.first().content.contains(CompanionPrompt.NO_MEMORY_TOOLS))
        val proof = MemoryEvidence(SourceRef("test",7,1),"user","你好","你好",0,"UTC")
        assertTrue(ImmediateMemoryEvidence.visible(proof,sent.messages,true))
        assertTrue(ImmediateMemoryEvidence.visible(proof,assemble("").messages,true))
        val next = CompanionPrompt.forSend(sent.copy(messages=sent.messages+WireMessage("assistant","继续")),emptyList())
        assertEquals("你好",next.messages.single { it.role=="user" }.content)
        assertEquals(sent.messages.last(),next.messages.last())
        assertEquals(thinkingBody(sent),thinkingBody(next))
        assertEquals(custom,RolePromptStore.decode(RolePromptStore.encode(RolePrompts(thinkingPrompt=custom))).thinkingPrompt)
    }

    @Test fun toolContinuationKeepsTheFooterAndOnlyTheLatestTime() {
        val original=assemble("")
        val time=original.messages.single{it.turnContext}
        val call=ChatToolCall("synthetic-call","agent_history_search","{}")
        val polluted=original.copy(messages=original.messages.dropLast(1)+listOf(
            WireMessage("system","旧时间",turnContext=true),
            WireMessage("system","旧思考",thinkingContext=true),
            time,
            WireMessage("assistant","",listOf(call)),
            WireMessage("tool","纯虚构结果",toolCallId=call.id,name=call.name)
        ))
        val sent=CompanionPrompt.forSend(polluted,emptyList())
        assertEquals(time,sent.messages.last());assertEquals(original.messages.first(),sent.messages.first())
        assertFalse(sent.messages.any{it.content=="旧时间"||it.content=="旧思考"})
        assertEquals(1,sent.messages.count{it.turnContext||it.thinkingContext})
        assertEquals(sent.messages.indexOfFirst{it.role=="assistant"}+1,sent.messages.indexOfFirst{it.role=="tool"})
        assertEquals("纯虚构结果",sent.messages.single{it.role=="tool"}.content)
    }

    @Test fun internalRequestWithoutTurnContextIsNotInjected() {
        val request=TextChatRequest(listOf(WireMessage("system","内部任务"),WireMessage("user","内部输入")))
        val sent=CompanionPrompt.forSend(request,emptyList())
        assertEquals(request.messages,sent.messages)
        assertFalse(sent.messages.any{it.content.contains("[思考语言]")||it.content.endsWith(CompanionPrompt.THINKING_REMINDER)})
    }

    private fun assemble(value:String):TextChatRequest {
        val ready = CompanionPrompt.build(Friend("test","林间","合成角色"),RolePrompts(thinkingPrompt=value),
            emptyList(),"你好",persona=UserPersona(address="小星"),currentMessageId=7) as PromptBuild.Ready
        return CompanionPrompt.forSend(ready.request,emptyList())
    }
    private fun thinkingBody(request:TextChatRequest):String {
        val messages=request.messages
        assertEquals("system",messages.first().role)
        assertEquals(1,messages.sumOf{Regex.fromLiteral("[思考语言]").findAll(it.content).count()})
        assertTrue(messages.none{it.thinkingContext})
        assertEquals(messages.single{it.turnContext},messages.last())
        return messages.last().content.substringAfter("[思考语言]\n","")
    }

    @Test fun languageAndMemoryRangesRemainValid() {
        for(remembered in listOf(false,true)) {
            val refs=if(remembered)listOf(PromptReference("记忆","合成记忆",true,"M1"))else emptyList()
            val request=(CompanionPrompt.build(Friend("cn","林间","合成角色"),
                RolePrompts(),emptyList(),"你好",refs) as PromptBuild.Ready).request
            val header=request.messages.first().content
            val language=CompanionPrompt.thinkingLanguage("林间","旅人")
            assertTrue(request.messages.last().content.endsWith(language))
            assertFalse(language.contains('【'));assertFalse(language.contains('】'))
            val memory=CompanionPrompt.REMEMBERING_GUIDANCE
            assertEquals(!remembered,request.messages.drop(1).any{CompanionPrompt.REMEMBERING_EMPTY in it.content})
            assertTrue(memory.contains("想核对以前聊过的事，可以顺手翻一下聊天记录。"))
            assertTrue(memory.contains("手头记得的旧事可以自然带进聊天里"));assertFalse(memory.contains("agent_"))
            assertTrue(header.contains(memory.replace("{{user}}","旅人")))
            val tool=mapOf<String,Any>("type" to "function","function" to mapOf("name" to "agent_memory_update"))
            val sent=CompanionPrompt.forSend(request,listOf(tool))
            val expected=header.replace(CompanionPrompt.NO_MEMORY_TOOLS,"本次仅提供记忆写入工具，不能调用记忆回查工具；记下之前仍要核对来源和版本，并遵守保护要求。")
                .removeSuffix("\n").removeSuffix(request.messages.first().toolInstructions.single().text)+"\n"
            assertEquals(expected,sent.messages.first().content)
            assertEquals(CompanionPrompt.DEFAULT_THINKING_BODY.replace("{{user}}","旅人"),thinkingBody(sent))
        }
    }
}
