package app.lianxu.independent

import org.junit.Assert.*
import org.junit.Test

/** Single-side user deletion leaves standalone assistant replies that have no summarizable user source.
 *  They may be trimmed for physical capacity, but only when overflow cannot be resolved by summary. */
class OrphanAssistantHistoryTest {
    private val friend=Friend("a","合成角色","合成设定")
    private val orphanA="甲".repeat(900)
    private val orphanB="乙".repeat(700)
    private val orphanC="丙".repeat(40)
    private fun msgs()=listOf(
        Message(1,"a",orphanA,false,1000),
        Message(2,"a",orphanB,false,200000),
        Message(3,"a",orphanC,false,400000),
    )

    private fun adaptiveCapacityFor(inputLimit:Int,output:Int):Int {
        var capacity=4096
        while(AdaptiveContext.inputLimit(capacity,output)<inputLimit)capacity+=256
        return capacity
    }

    @Test fun overflowingOrphanOnlyHistoryDropsOldestOrphansButKeepsNewerRepliesAndNeverTrimsWhenItFits(){
        val output=1024
        val empty=CompanionPrompt.build(friend,RolePrompts(),emptyList(),"短消息") as PromptBuild.Ready
        val keepCost=ConservativeTokens.tokens(orphanB)+ConservativeTokens.tokens(orphanC)+140
        val target=empty.estimatedInputTokens+keepCost
        val orphanIds=setOf(1L,2L,3L)
        val plain=CompanionPrompt.build(friend,RolePrompts(),msgs(),"短消息",capacity=target+output,outputLimit=output,orphanAssistantIds=orphanIds)
        assertTrue(plain is PromptBuild.Ready)
        plain as PromptBuild.Ready
        val plainIds=plain.request.messages.filter{it.sourceMessageId.isNotBlank()}.map{it.sourceMessageId.toLong()}
        assertEquals(listOf(2L,3L),plainIds)
        assertEquals("短消息",plain.request.messages.last{it.role=="user"&&it.sourceMessageId.isEmpty()}.content)
        assertFalse(plain.request.messages.any{it.content==orphanA})
        assertTrue(plain.request.messages.any{it.content==orphanB})
        assertTrue(plain.request.messages.any{it.content==orphanC})

        val adaptiveCap=adaptiveCapacityFor(target,output)
        val adaptive=CompanionPrompt.build(friend,RolePrompts(),msgs(),"短消息",capacity=adaptiveCap,outputLimit=output,adaptive=true,orphanAssistantIds=orphanIds)
        assertTrue(adaptive is PromptBuild.Ready)
        adaptive as PromptBuild.Ready
        val adaptiveIds=adaptive.request.messages.filter{it.sourceMessageId.isNotBlank()}.map{it.sourceMessageId.toLong()}
        assertEquals(listOf(2L,3L),adaptiveIds)

        val totalCost=ConservativeTokens.tokens(orphanA)+ConservativeTokens.tokens(orphanB)+ConservativeTokens.tokens(orphanC)+300
        val roomy=CompanionPrompt.build(friend,RolePrompts(),msgs(),"短消息",capacity=empty.estimatedInputTokens+totalCost+output,outputLimit=output,orphanAssistantIds=orphanIds)
        assertTrue(roomy is PromptBuild.Ready)
        roomy as PromptBuild.Ready
        assertEquals(listOf(1L,2L,3L),roomy.request.messages.filter{it.sourceMessageId.isNotBlank()}.map{it.sourceMessageId.toLong()})
    }

    @Test fun nonLeadingOrphanAssistantIdIsTrimmedWhileNormalUserRoundsStay(){
        val output=1024
        val history=listOf(
            Message(1,"a","很早的一句",true,0),
            Message(2,"a",orphanA,false,1000),
            Message(3,"a","后来的一句话",true,200000),
            Message(4,"a","后来的一句回复",false,201000),
        )
        val empty=CompanionPrompt.build(friend,RolePrompts(),emptyList(),"现在",references=listOf(PromptReference("保留","背景信息",true)),capacity=64000,outputLimit=output) as PromptBuild.Ready
        val keptCost=ConservativeTokens.tokens("很早的一句")+ConservativeTokens.tokens("后来的一句话")+ConservativeTokens.tokens("后来的一句回复")+180
        val target=empty.estimatedInputTokens+keptCost
        val built=CompanionPrompt.build(friend,RolePrompts(),history,"现在",references=listOf(PromptReference("保留","背景信息",true)),
            capacity=target+output,outputLimit=output,orphanAssistantIds=setOf(2L))
        assertTrue(built is PromptBuild.Ready)
        built as PromptBuild.Ready
        assertEquals(listOf(1L,3L,4L),built.request.messages.filter{it.sourceMessageId.isNotBlank()}.map{it.sourceMessageId.toLong()})
        assertFalse(built.request.messages.any{it.content==orphanA})
    }
}
