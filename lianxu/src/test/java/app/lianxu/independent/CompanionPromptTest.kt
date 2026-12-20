package app.lianxu.independent

import org.junit.Test
import org.junit.Assert.*
import java.time.Instant
import java.time.ZoneId

class CompanionPromptTest {
    private val f=Friend("a","合成甲","仅供测试的人设","角色固定要求")
    @Test fun sharedProfileUsesTheCharacterNameAndKeepsAuthoredWords(){
        val p=RolePrompts(characterDefinition="用户原设定：我是 AI 研究员",extra="附加要求",expression="轻声说话")
        val profile=CompanionPrompt.profile(f,p,UserPersona())
        assertTrue(profile.contains("你就是合成甲，正在和"))
        assertFalse(profile.contains("AI 伴侣角色"))
        assertTrue(profile.contains("用户原设定：我是 AI 研究员"))
        assertTrue(profile.contains("附加要求"));assertTrue(profile.contains("轻声说话"))
        val head=(CompanionPrompt.build(f,p,emptyList(),"你好") as PromptBuild.Ready).request.messages.first().content
        assertFalse(head.contains("当前程序"));assertFalse(head.contains("没法上网"))
        assertFalse(head.contains("目前没有可用的网页搜索或浏览工具"));assertFalse(head.contains("不能假称查过网页"))
        assertTrue(head.contains("行动以本轮授权为准"))
        assertFalse(head.contains("只有对方开启主动联系后"));assertFalse(head.contains("不能保证准时联系或一定送到"))
    }
    @Test fun orderedLayersRawUserAndTimeFooter(){
        val p=RolePrompts(expression="自定义表达 {{character}}",extra="附加要求",examples=listOf(DialogueExample("示例用户","示例回复")),examplesEnabled=true)
        val history=listOf(Message(1,"a","近期原话",true,0),Message(2,"a","近期回复",false,1))
        val result=CompanionPrompt.build(f,p,history,"当前\n用户原文",listOf(PromptReference("记忆","有效事实",true,"M1")),listOf("待确认"),Instant.parse("2026-10-25T12:00:00Z"),ZoneId.of("Asia/Shanghai")) as PromptBuild.Ready
        val m=result.request.messages
        assertTrue(m[0].content.contains("角色固定要求"));assertTrue(m[0].content.contains("自定义表达 合成甲"));assertFalse(m[0].content.contains(CompanionPrompt.DEFAULT_EXPRESSION))
        assertFalse(m.any{"语气示例" in it.content||it.content in setOf("示例用户","示例回复")})
        assertEquals("近期原话",m[3].content);assertEquals("近期回复",m[4].content);assertEquals(0,m[3].sourcePrefix);assertTrue(m[1].content.contains("有效事实"));assertTrue(m[2].content.contains("待确认"))
        assertEquals(WireMessage("user","当前\n用户原文"),m[5]);assertTrue(m.single{it.turnContext}.content.contains("2026年10月25日 星期日 20:00"));assertTrue(m.last().turnContext);assertFalse(m.any{"内部判断提示" in it.content})
        assertEquals(1,m.count{it.content.contains("[当前时间]")});assertEquals(1,m.count{it.content=="当前\n用户原文"});assertEquals(1,m.count{it.content.contains("[思考语言]")});assertEquals("自定义表达 {{character}}",p.expression)
    }
    /** 「内部判断提示」已整套删掉：角色以前写过、开过的也不再拼进去，末尾只留程序时间参考。 */
    @Test fun oldInternalPromptIsIgnoredAndTailKeepsOnlyTime(){
        val old=RolePromptStore.decode("""{"expression":"","extra":"","internalPrompt":"旧的内部规则","internalEnabled":true,"thinkingNone":false}""")
        assertFalse("internalPrompt" in RolePromptStore.encode(old));assertFalse("thinkingNone" in RolePromptStore.encode(old))
        for(p in listOf(RolePrompts(),old)){
            val m=(CompanionPrompt.build(f,p,emptyList(),"hi") as PromptBuild.Ready).request.messages
            assertFalse(m.any{"内部判断提示" in it.content||"旧的内部规则" in it.content});assertTrue(m.single{it.turnContext}.content.contains("[当前时间]"));assertTrue(m.last().turnContext)
        }
    }
    @Test fun noSilentHistoryOrCoreTrimming(){
        val over=(1..41).flatMap{listOf(Message(it*2L,"a","用户",true,0),Message(it*2L+1,"a","回复",false,1))}
        // Over the round limit is no longer a block; every round still goes in (no silent trimming).
        assertEquals(82,(CompanionPrompt.build(f,RolePrompts(),over,"hi") as PromptBuild.Ready).request.messages.count{it.sourceMessageId.isNotBlank()})
        val core=listOf(PromptReference("core","x".repeat(10000),true))
        assertEquals(ChatFailure.CONTEXT_CAPACITY,(CompanionPrompt.build(f,RolePrompts(),emptyList(),"hi",core,capacity=4096,outputLimit=1024) as PromptBuild.Blocked).reason)
    }
    @Test(expected=IllegalArgumentException::class) fun crossRoleHistoryRejected(){CompanionPrompt.build(f,RolePrompts(),listOf(Message(1,"b","other",true,0)),"hi")}
    @Test fun retiredEnabledExamplesStaySavedButNeverEnterPrompt(){
        val p=RolePrompts(examples=listOf(DialogueExample("saved-example","saved-reply")),examplesEnabled=true,examplesClosed=false)
        val m=(CompanionPrompt.build(f,p,emptyList(),"hi",pending=listOf("one","two","three","four")) as PromptBuild.Ready).request.messages
        assertFalse(m.any{it.content=="saved-example"||it.content=="saved-reply"});assertFalse(m.any{it.content.contains("four")});assertEquals(1,p.examples.size)
    }
    @Test fun replyRoundDropsTheTemplateToneReference(){
        val tone=PromptReference(CompanionPrompt.TONE_LABEL,RelationTemplate.STEADY.prompt(),true)
        val summary=PromptReference(RelationshipPrompt.LABEL,"信任=0.3，亲近=0.2",true)
        val kept=CompanionPrompt.replyReferences(listOf(tone,summary))
        assertEquals(listOf(summary),kept)
        assertFalse(kept.any{"主动交流语气" in it.text||"不催促、不施压" in it.text})
        // The original bundle keeps the tone for control interpretation; reply/proactive filter it.
        assertTrue(listOf(tone,summary).any{it.label==CompanionPrompt.TONE_LABEL})
    }
    @Test fun duplicateGuidanceInUserTextIsNotMistakenForTheProgramSpan(){
        val copy=CompanionPrompt.REMEMBERING_GUIDANCE.replace("{{user}}","旅人")
        val ready=CompanionPrompt.build(f,RolePrompts(extra="自填要求里引用了一段：\n$copy"),emptyList(),"哎") as PromptBuild.Ready
        val first=ready.request.messages.first().content
        assertTrue("the user's own copy stays verbatim",first.contains(copy))
        assertEquals(2,first.split(copy).size-1)
        val withoutHistory=CompanionPrompt.forSend(ready.request,emptyList()).messages.first().content
        assertEquals(1,withoutHistory.split(copy).size-1)
        assertTrue(withoutHistory.contains("自填要求里引用了一段：\n$copy"))
        val sent=CompanionPrompt.forSend(ready.request,listOf(mapOf<String,Any>("type" to "function","function" to mapOf<String,Any>("name" to "agent_history_search"))))
        assertFalse(sent.messages.first().content.contains(CompanionPrompt.NO_MEMORY_TOOLS))
        assertTrue(sent.messages.first().content.contains("本次仅提供记忆回查工具"))
        assertTrue("the user's copy is untouched by the capability rewrite",sent.messages.first().content.contains(copy))
    }
    @Test fun aReferenceThatCarriesExperiencesCountsAsRemembering(){
        val blob=PromptReference("可撤回的经历与状态","[手机保存的经历]来源12v1（昨天）: 她说还得加班",true,remembers=true)
        val messages=(CompanionPrompt.build(f,RolePrompts(),emptyList(),"哎",listOf(blob)) as PromptBuild.Ready).request.messages
        assertTrue(messages.any{blob.text in it.content})
        assertFalse(messages.any{CompanionPrompt.REMEMBERING_EMPTY in it.content})
    }
    @Test fun nonMemoryReferencesPrecedeTheTurnSpecificEmptyNote(){
        val role=PromptReference("关系","合成关系资料",mandatory=true)
        val ready=CompanionPrompt.build(f,RolePrompts(),emptyList(),"哎",listOf(role)) as PromptBuild.Ready
        val messages=ready.request.messages
        assertFalse(CompanionPrompt.REMEMBERING_EMPTY in messages.first().content)
        assertTrue(role.text in messages[1].content)
        assertEquals(WireMessage("system","[本轮回忆]\n${CompanionPrompt.REMEMBERING_EMPTY}"),messages[2])
        assertEquals(WireMessage("user","哎"),messages[3])
    }
    @Test fun memorySelectionAndCapacityChargeOnlyTheEmittedMessages(){
        val ref=PromptReference("事实","短记忆",mandatory=true,memoryId="M1")
        for(adaptive in listOf(false,true))for(refs in listOf(emptyList(),listOf(ref))){
            fun build(cap:Int)=CompanionPrompt.build(f,RolePrompts(),emptyList(),"你好",refs,capacity=cap,
                adaptive=adaptive,outputLimit=256,now=Instant.EPOCH,zone=ZoneId.of("UTC"))
            val ready=build(8192) as PromptBuild.Ready
            val cost=ready.request.messages.sumOf{ConservativeTokens.tokens(it.content)}
            assertEquals(cost,ready.estimatedInputTokens)
            val capacity=(cost..8192).first{(if(adaptive)AdaptiveContext.inputLimit(it,256) else it-256)>=cost}
            assertTrue(build(capacity) is PromptBuild.Ready)
            assertEquals(ChatFailure.CONTEXT_CAPACITY,(build(capacity-1) as PromptBuild.Blocked).reason)
        }
    }
    @Test fun adaptiveReferencesCanSpendTheEmptyNoteBudgetOnlyIfAMemoryReplacesIt(){
        fun build(cap:Int,refs:List<PromptReference>)=CompanionPrompt.build(f,RolePrompts(),emptyList(),"你好",refs,
            adaptive=true,capacity=cap,outputLimit=512,now=Instant.EPOCH,zone=ZoneId.of("UTC")) as PromptBuild.Ready
        val emptyCost=build(8192,emptyList()).estimatedInputTokens
        // 精简后的空回忆句更短，留 10 token 余量让短记忆能实测替换空回忆的预算路径。
        val tight=(emptyCost..8192).first{AdaptiveContext.inputLimit(it,512)>=emptyCost+10}
        val fact=PromptReference("事实","短记忆",memoryId="M1",priority=1.0)
        val recalled=build(tight,listOf(fact))
        assertEquals(listOf(fact),recalled.selectedReferences)
        assertFalse(recalled.request.messages.any{CompanionPrompt.REMEMBERING_EMPTY in it.content})

        val unrelated=fact.copy(text="太长".repeat(100),priority=0.0)
        val context=PromptReference("关系","合成状态",priority=1.0)
        val empty=build(tight,listOf(unrelated,context))
        assertTrue(empty.selectedReferences.isEmpty())
        assertEquals(emptyCost,empty.estimatedInputTokens)
    }
    @Test fun roughRecencyOnlyNamesHowLongAgoItWas(){
        val day=86_400_000L
        val now=1_700_000_000_000L
        assertEquals("今天",MemoryDates.relative(now,now))
        assertEquals("昨天",MemoryDates.relative(now-day,now))
        assertEquals("前天",MemoryDates.relative(now-2*day,now))
        assertEquals("5天前",MemoryDates.relative(now-5*day,now))
        assertEquals("10天前",MemoryDates.relative(now-10*day,now))
        assertTrue(MemoryDates.relative(now-60*day,now).let{it.endsWith("日")})
    }
    @Test fun cancelLeaseRejectsLateCommit(){val l=ChatAttemptLease();l.cancel();var wrote=false;assertFalse(l.commit{wrote=true;true});assertFalse(wrote)}
    @Test fun successfulLeaseCommitsOnce(){val l=ChatAttemptLease();var writes=0;assertTrue(l.commit{writes++;true});assertFalse(l.commit{writes++;true});assertEquals(1,writes)}
    @Test fun naturalMemoryRulesApplyWithCustomExpressionAndKeepEvidenceSeparate(){
        val raw="你还记得我之前说过什么吗？";val p=RolePrompts(expression="自定义语气",extra="保留附加要求")
        val m=(CompanionPrompt.build(f,p,emptyList(),raw,listOf(PromptReference("已确认","当前事实",true,"M1")),listOf("未确认建议")) as PromptBuild.Ready).request.messages
        val fixed=m.first().content
        assertTrue(fixed.contains(CompanionPrompt.REMEMBERING_GUIDANCE.replace("{{user}}","旅人")));assertEquals(1,fixed.split(CompanionPrompt.REMEMBERING_GUIDANCE.replace("{{user}}","旅人")).size-1);assertFalse(fixed.contains("{{user}}"))
        assertTrue(fixed.contains("手头记得的旧事可以自然带进聊天里"));assertTrue(fixed.contains("想核对以前聊过的事，可以顺手翻一下聊天记录。"))
        assertTrue(fixed.contains("自定义语气"));assertTrue(fixed.contains("保留附加要求"))
        assertEquals(raw,m.single{it.role=="user"}.content);assertTrue(m.single{it.turnContext}.content.contains("[当前时间]"));assertTrue(m.last().turnContext)
        assertTrue(m.any{"几条还不确定的旧印象" in it.content&&"未确认建议" in it.content})
    }
    @Test fun overhauledPromptsDropCustomerServiceToneAndBackendStateJargon(){
        val planner=RolePlanner(object:TextChatClient{override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest)=TextChatResult.Failure(ChatFailure.NETWORK)})
        val config=ModelConfig("m","m","custom","https://example.invalid","m",64000,2048)
        val persona=UserPersona(address="小星")
        val now=1_700_000_000_000L
        val current=SourceRef(f.id,1L,1)
        val roleContext=RoleContext(f.id,current,mapOf(1L to current),emptyList(),emptyList(),listOf(RoleLearningState("learning-1","habit","聊天方式","先听再问","active",current)),emptyList())
        val formalPrompts=RolePrompts(characterDefinition="克制稳重的博物馆修复师，说话正式有分寸。",expression="用词正式、言简意赅，想清楚再回答。")
        val possessivePrompts=RolePrompts(characterDefinition="黏人爱吃醋的青梅竹马。",expression="短句直来直去，爱耍小性子。")
        for(prompts in listOf(RolePrompts(),formalPrompts,possessivePrompts)){
            val base=CompanionPrompt.build(f,prompts,emptyList(),"你好",persona=persona) as PromptBuild.Ready
            val prepared=planner.prepareReply(base,config,"你好",ExperienceProposal(),roleContext,now,readAllowed=false,semantic=emptyMap(),toolReserve=0,recordEnabled=false,persona=persona) as PromptBuild.Ready
            val systemText=prepared.request.messages.filter{it.role=="system"}.joinToString("\n"){it.content}
            assertTrue(systemText.contains("[companion.reply.v1]"))
            assertTrue(systemText.contains(UserPersona.expand(RoleConsistency.REPLY_RULES,f.name,persona)))
            assertTrue("positive non-exclusive boundary must stay active even with custom expression",systemText.contains("尊重小星自己的选择、朋友和生活"))
            assertFalse("frontstage growth rule carries no old exclusion negative wording","不诱导排他依赖" in systemText)
            if(prompts.expression.isNotBlank())assertTrue(systemText.contains(prompts.expression))
            for(banned in listOf("适度关心","温和表达不同意见","脱口而出","别端着","viewpoint","interest","habit","candidate","developing","active","paused","人设与成长共同规则",
                "目前没有可用的网页搜索或浏览工具","查不到新东西就坦白说不确定","拿不准就直接说不确定","不是你亲眼看到的","但须忠于依据并说明不确定","别把任一条说成定论")){
                assertFalse("prepared foreground system prompts should not contain '$banned'",banned in systemText)
            }
            val thinking=prepared.request.messages.last().content
            assertTrue(thinking.contains("心里想事情全程用简体中文"))
            assertTrue(thinking.contains("想清楚直接开口说给小星听"))
            assertFalse(thinking.contains("{{user}}"))
        }
        val polish=RolePolishProtocol.request(RoleCreationText("合成名","话少毒舌。","","短句","",""),config)
        assertTrue(polish.messages.first().content.contains("保留原文的口语感、性格棱角和个人味道"))
        assertTrue(polish.messages.first().content.contains("不补写空白字段"))
        @Suppress("UNCHECKED_CAST") val voiceDesc=(OrderedChatReply.definition["function"] as Map<String,Any>)["description"] as String
        assertTrue(voiceDesc.contains("自然口语化"))
    }
}
