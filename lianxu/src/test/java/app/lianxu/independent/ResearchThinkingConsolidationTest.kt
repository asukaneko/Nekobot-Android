package app.lianxu.independent

import org.junit.Assert.*
import org.junit.Test

/** 同轮联网搜索的胶囊与思考断点在生成中/提交后各自只保留一份，来源不伪装成记忆。 */
class ResearchThinkingConsolidationTest {
    private fun research(id:String,state:String,title:String="正在查资料",before:String="") =
        ChatToolActivity(id,1,title,state,before=before,kind=ChatToolActivity.READ,tool=ResearchRuntime.TOOL)

    @Test fun pendingResearchHidePredicateKeepsOnlyFailureAndSupersededOut(){
        for(state in listOf("running","staged","success","unknown",ChatToolActivity.SKIPPED,ChatToolActivity.STOPPED)){
            assertTrue("pending research $state should stay out of inline stream",research("r",state).pendingResearchInlineHidden())
        }
        assertFalse("failed research must stay visible as 没查到",research("r","failed","没查到").pendingResearchInlineHidden())
        assertFalse("superseded is already skipped by the stream",research("r",ChatToolActivity.SUPERSEDED).pendingResearchInlineHidden())
        assertFalse("other read tools are untouched",ChatToolActivity("m",1,"正在查","running",tool="agent_history_search").pendingResearchInlineHidden())
    }

    @Test fun researchIsNeverMovedIntoTheTopSlotCompanionList(){
        val recall=ChatToolActivity("m",1,"让我想一想","running",kind=ChatToolActivity.READ,tool="agent_recall_search")
        val write=ChatToolActivity("w",1,"正在记住","staged",kind=ChatToolActivity.WRITE,tool="agent_memory_update")
        val lookup=research("r","running")
        val hosted=topSlotToolActivities(listOf(recall,write,lookup))
        assertEquals(listOf("m","w"),hosted.map{it.id})
        assertTrue("research must stay out of top-slot companion list to avoid a second capsule",lookup.id !in hosted.map{it.id})
    }

    @Test fun completedResearchSuccessMovesBelowReplyWhileFailureStaysInline(){
        assertTrue("finished success merges into the below-reply receipt",research("ok","success","查到了").belowReply())
        for(state in listOf("running","staged","failed","unknown",ChatToolActivity.SKIPPED,ChatToolActivity.STOPPED,ChatToolActivity.SUPERSEDED)){
            assertFalse("research $state must not be swallowed by belowReply",research("r",state).belowReply())
        }
        assertTrue("existing recall behavior unchanged",ChatToolActivity("m",1,"想起来","success",tool="agent_recall_search").belowReply())
        assertTrue("existing write behavior unchanged",ChatToolActivity("w",1,"记住了","success",tool="agent_memory_update").belowReply())
    }

    @Test fun filteringRunningResearchBreakLeavesOneThinkingBlockAndKeepsBeforeText(){
        val lookup=research("r1","running","正在查资料",before="我先查一下资料，再告诉你。")
        val breaks=listOf(ChatThinkingBreak(5,"r1"))
        val hiddenIds=setOf(lookup.id)
        val items=listOf(lookup).filter{it.id !in hiddenIds}
        val visibleBreaks=breaks.filter{it.toolId !in hiddenIds}
        val thinking="先想一步。再想第二步。"
        assertNull("single thinking block needs no split stream",chatThinkingParts(thinking,visibleBreaks,items))
        assertFalse(chatThinkingInterleaved(true,visibleBreaks,items))
        assertEquals("before prose stays available even while the pill is hidden","我先查一下资料，再告诉你。",lookup.before)
        assertTrue(items.isEmpty())

        val failed=research("r2","failed","没查到")
        val failedBreaks=listOf(ChatThinkingBreak(5,"r2"))
        val failedItems=listOf(failed)
        assertTrue(chatThinkingInterleaved(true,failedBreaks,failedItems))
        val parts=requireNotNull(chatThinkingParts("先想一步。再想第二步。",failedBreaks,failedItems))
        assertEquals(listOf("先想一步。","r2","再想第二步。"),parts.map{when(it){is ChatThinkingPart.Text->it.text;is ChatThinkingPart.Tool->it.item.id}})
    }
}
