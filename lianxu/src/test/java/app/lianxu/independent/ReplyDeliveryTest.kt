package app.lianxu.independent

import org.junit.Assert.*
import org.junit.Test

class ReplyDeliveryTest {
    private val sticker=ReplyPart("",false,true)
    private fun assertLayout(delivery:ReplyDelivery,parts:List<ReplyPart>?,lines:List<String>) {
        val layout=requireNotNull(parts)
        assertEquals(lines,delivery.bubbles)
        assertEquals(lines.map{ReplyPart(it,false)}+sticker,layout)
        assertEquals(layout,OrderedChatReply.decode(lines.joinToString("\n\n"),OrderedChatReply.encode(layout)))
    }

    @Test fun previewAcknowledgementDoesNotCompleteOrMutateAndFailedSaveNeverAdvances() {
        val delivery=ReplyDelivery()
        delivery.update("一\n\n二",true)
        val preview=requireNotNull(delivery.previewAcknowledgement(1,false))
        assertEquals(1,preview.visible)
        assertEquals("一",preview.spoken)
        assertEquals(0,delivery.visible)
        assertFalse(delivery.completed.isCompleted)
        // A failed recordSpoken never calls acknowledge: visible and completion stay untouched.
        assertEquals(0,delivery.visible)
        assertFalse(delivery.completed.isCompleted)
        delivery.acknowledge(1,false)
        assertEquals(1,delivery.visible)
        assertFalse(delivery.completed.isCompleted)
    }

    @Test fun repeatedInFlightAndMismatchedAcknowledgementsScheduleNothing() {
        val delivery=ReplyDelivery()
        delivery.update("一\n\n二",true)
        assertFalse(delivery.shouldScheduleAcknowledgement(0,false,0))
        assertTrue(delivery.shouldScheduleAcknowledgement(1,false,0))
        assertFalse(delivery.shouldScheduleAcknowledgement(1,false,1))
        assertFalse(delivery.shouldScheduleAcknowledgement(2,true,0))
        delivery.acknowledge(1,false)
        assertFalse(delivery.shouldScheduleAcknowledgement(1,false,0))
        assertTrue(delivery.shouldScheduleAcknowledgement(2,false,1))
        assertFalse(delivery.shouldScheduleAcknowledgement(2,false,2))
    }

    @Test fun withoutAStickerTheAcknowledgedLeadStillPrecedesTheToolReply() {
        val lead = ReplyPart("查到了。", false)
        val voice = ReplyPart("还有半小时。", true)
        for (tail in listOf(listOf(voice), listOf(ReplyPart("七点。", false),voice))) {
            val delivery = ReplyDelivery()
            delivery.update(lead.text + "\n\n未显示的草稿")
            delivery.acknowledge(1)
            val combined = requireNotNull(delivery.finishOrdered(tail))
            assertEquals(listOf(lead) + tail, combined)
            assertEquals(lead.text, delivery.spoken)
            assertEquals(1,delivery.visible)
            assertFalse(delivery.completed.isCompleted)
            assertEquals(combined,OrderedChatReply.decode(delivery.transcript,OrderedChatReply.encode(combined)))
            delivery.acknowledge(combined.size)
            assertTrue(delivery.completed.isCompleted)
            assertEquals(combined.joinToString("\n\n") { it.text },delivery.spoken)
        }
    }

    @Test fun noStickerReplyStillHonorsTheCombinedLimitAndAvoidsReplayingTheLead() {
        val delivery = ReplyDelivery()
        delivery.update("第一句\n\n已经提过\n\n还没说")
        delivery.acknowledge(2)
        val parts=listOf(ReplyPart("已经提过",false),ReplyPart("补一句",true))
        assertEquals(listOf(ReplyPart("第一句",false))+parts,delivery.finishOrdered(parts))
        assertEquals(listOf("第一句","已经提过","补一句"),delivery.bubbles)
        assertEquals("第一句\n\n已经提过",delivery.stop())
        val oversized = ReplyDelivery()
        oversized.update("已经发出\n\n")
        oversized.acknowledge(1)
        assertNull(oversized.finishOrdered(listOf(ReplyPart("长".repeat(15995),false))))
        assertEquals("已经发出",oversized.stop())
    }

    @Test fun streamedLeadKeepsFollowingStickerVoiceAndText() {
        val delivery = ReplyDelivery()
        delivery.update("查到了。\n\n还有一段未显示的草稿")
        delivery.acknowledge(1)
        val planned = listOf(sticker, ReplyPart("七点。", true), ReplyPart("还有半小时。", false))
        val final = delivery.finishOrdered(planned, listOf("查到了。", "还有一段未显示的草稿"))
        assertEquals(listOf(ReplyPart("查到了。", false)) + planned, final)
        assertEquals(listOf("查到了。", "七点。", "还有半小时。"), delivery.bubbles)
        assertEquals("查到了。", delivery.spoken)
    }

    @Test fun naturalStickerPreservesAllTextAcrossAcknowledgementStates() {
        val body=listOf("第一句","第二句","最后一句")
        for(acknowledged in 0..body.size){
            val delivery=ReplyDelivery()
            delivery.update(body.joinToString("\n\n")+if(acknowledged==body.size)"\n\n" else "")
            delivery.acknowledge(acknowledged)
            assertEquals(acknowledged,delivery.visible)
            assertLayout(delivery,delivery.finishOrdered(listOf(sticker),body),body)
        }
    }

    @Test fun onlyTheUnshownResponseCanBeReplacedByToolText() {
        val body=listOf("已显示","未闭合尾句")
        val delivery=ReplyDelivery().also { it.update(body.joinToString("\n\n"));it.acknowledge(1) }
        val rewritten=listOf(ReplyPart("另写的话",false),sticker)
        assertLayout(delivery,delivery.finishOrdered(rewritten,body),body)
        val unshown=ReplyDelivery().also { it.update(body.joinToString("\n\n")) }
        assertLayout(unshown,unshown.finishOrdered(rewritten,body),listOf("另写的话"))
        unshown.acknowledge(1,ordered=false) // A callback from the replaced text layout cannot publish the new draft.
        assertEquals("",unshown.stop())
    }

    @Test fun orderedStickerCountsAsABubbleWithoutAddingTextToTheSpokenPrefix() {
        val first=ReplyPart("已显示",false)
        val tail=ReplyPart("未显示",false)
        val parts=listOf(first,sticker,tail)
        for(count in 0..parts.size){
            val delivery=ReplyDelivery()
            assertEquals(parts,delivery.finishOrdered(parts))
            for(index in 1..count)delivery.acknowledge(index)
            assertEquals(count,delivery.visible)
            assertEquals(parts.take(count),delivery.shownParts)
            assertEquals(OrderedChatReply.body(parts.take(count)),delivery.stop())
            delivery.acknowledge(parts.size)
            assertEquals(count,delivery.visible)
        }
    }

    @Test fun receiptRestoresLeadingStickerEvenWhenTheSpokenBodyIsEmpty(){
        val parts=listOf(sticker,ReplyPart("后面这句",false))
        val d=ReplyDelivery()
        d.restoreSticker(parts,"",stickerShown=true)
        assertEquals(1,d.visible)
        assertEquals(listOf(sticker),d.shownParts)
        assertFalse(d.completed.isCompleted)
        assertEquals("后面这句",d.transcript)
        d.acknowledge(2)
        assertTrue(d.completed.isCompleted)
        assertEquals("后面这句",d.spoken)
    }

    @Test fun sameResponseTextDoesNotConsumePreviousRoundAndRestoredPrefixIsReused() {
        val delivery=ReplyDelivery()
        delivery.restore("已存")
        delivery.update("已存\n\n相同一句\n\n未显示")
        delivery.acknowledge(2)
        delivery.nextResponse()
        val body=listOf("已存","相同一句","新尾句")
        delivery.update(body.joinToString("\n\n"))
        delivery.acknowledge(3)
        assertLayout(delivery,delivery.finishOrdered(listOf(ReplyPart("重写",false),sticker),body),
            listOf("已存","相同一句","相同一句","新尾句"))
    }

    @Test fun trimmedWireEdgesDoNotRewriteAcknowledgedWhitespace() {
        val delivery=ReplyDelivery()
        delivery.update("  原话\n\n尾句  \n\n")
        delivery.acknowledge(2)
        assertLayout(delivery,delivery.finishOrdered(listOf(sticker),listOf("原话","尾句")),listOf("  原话","尾句  "))
        val restored=ReplyDelivery().also { it.restore("  原话");it.update("  原话\n\n尾句") }
        assertLayout(restored,restored.finishOrdered(listOf(sticker),listOf("原话","尾句")),listOf("  原话","尾句"))
    }

    @Test fun oversizedStickerTranscriptDoesNotPublishAnUnclosedTail() {
        val delivery=ReplyDelivery()
        delivery.update("已显示\n\n")
        delivery.acknowledge(1)
        assertNull(delivery.finishOrdered(listOf(sticker),listOf("已显示","长".repeat(16_000))))
        assertEquals("已显示",delivery.stop())
    }

    @Test fun repeatedFinalTextKeepsConfirmedPrefixOnceAndPreservesUnseenTail(){
        val delivery=ReplyDelivery()
        delivery.update("第一段\n\n第二段",true)
        delivery.acknowledge(1)
        delivery.nextResponse()
        assertEquals(listOf("第一段"),delivery.bubbles)
        assertEquals(1,delivery.visible)
        delivery.finishRepeated("第一段\n\n第二段")
        assertEquals(listOf("第一段","第二段"),delivery.bubbles)
        assertEquals(1,delivery.visible)
        assertEquals("第一段",delivery.spoken)
        assertFalse(delivery.completed.isCompleted)
        delivery.acknowledge(2)
        assertTrue(delivery.completed.isCompleted)
        assertEquals("第一段\n\n第二段",delivery.spoken)
    }

    @Test fun repeatedFinalTextWithPriorDistinctBubbleDeduplicatesOnlyTrailingSameResponse(){
        val delivery=ReplyDelivery()
        delivery.update("先查一下。",true)
        delivery.acknowledge(1)
        delivery.nextResponse()
        delivery.update("旧回答",true)
        delivery.acknowledge(2)
        delivery.nextResponse()
        delivery.finishRepeated("旧回答")
        assertEquals(listOf("先查一下。","旧回答"),delivery.bubbles)
        assertEquals(2,delivery.visible)
        assertEquals("先查一下。\n\n旧回答",delivery.spoken)
    }

    @Test fun restoredReceiptShowsOnlyTheRemainingBubbles(){
        val d=ReplyDelivery();d.restore("一");d.restoreFinal(listOf("一","二","三"))
        assertEquals(1,d.visible);assertFalse(d.completed.isCompleted)
        d.acknowledge(2);assertEquals("一\n\n二",d.stop())
        d.acknowledge(3);assertEquals(2,d.visible);assertFalse(d.completed.isCompleted)
    }
    @Test fun retryRestoresPublishedPrefixAndOnlyAddsNewBubbles() {
        val d=ReplyDelivery();d.restore("已经说过")
        assertEquals(1,d.visible);d.update("接着说的",true)
        assertEquals("已经说过",d.spoken);d.acknowledge(2)
        assertEquals("已经说过\n\n接着说的",d.spoken)
    }
    @Test fun regeneratedPrefixIsNotPublishedTwice() {
        val d=ReplyDelivery();d.restore("第一段\n\n第二段")
        d.update("第一段\n\n第二段\n\n新内容",true)
        assertEquals(listOf("第一段","第二段","新内容"),d.bubbles)
        d.acknowledge(3);assertEquals("第一段\n\n第二段\n\n新内容",d.spoken)
    }
    @Test fun anIdenticalRetryAnswerCompletesWithoutAnExtraBubble() {
        val d=ReplyDelivery();d.restore("已说的话");d.update("已说的话",true)
        assertTrue(d.completed.isCompleted);assertEquals(1,d.bubbles.size)
        assertEquals("已说的话",d.spoken)
    }
    @Test fun receivedTailIsNotSpoken() {
        val d=ReplyDelivery();d.update("第一句\n\n第二句\n\n未写完")
        assertEquals(listOf("第一句","第二句"),d.bubbles)
        assertEquals("",d.spoken)
        d.acknowledge(1)
        assertEquals("第一句",d.stop())
    }
    @Test fun finalResponseWaitsForTheLastBubbleToActuallyAppear() {
        val d=ReplyDelivery();d.update("一\n\n二",true)
        assertFalse(d.completed.isCompleted)
        d.acknowledge(1);assertFalse(d.completed.isCompleted)
        d.acknowledge(2);assertTrue(d.completed.isCompleted)
        assertEquals("一\n\n二",d.spoken)
    }
    @Test fun lateContentAndLayoutCannotReviveStoppedReply() {
        val d=ReplyDelivery();d.update("显示\n\n丢弃",true);d.acknowledge(1);d.stop()
        d.update("晚到答案",true);d.acknowledge(99);d.nextResponse()
        assertEquals("显示",d.spoken);assertFalse(d.completed.isCompleted)
    }
    @Test fun stopBeforeFirstBubbleDoesNotInventReply() {
        val d=ReplyDelivery();d.update("已经生成，但没显示",true)
        assertEquals("",d.stop());assertFalse(d.completed.isCompleted)
    }
    @Test fun switchingAwayAndBackKeepsTheAcknowledgedCount() {
        val d=ReplyDelivery();d.update("一\n\n二\n\n三",true);d.acknowledge(1)
        assertEquals(1,d.visible);assertEquals(3,d.bubbles.size)
        d.acknowledge(0);assertEquals(1,d.visible)
        d.acknowledge(2);assertEquals("一\n\n二",d.stop())
    }
    @Test fun rolesAndAttemptsNeverShareDelivery() {
        val a=ReplyDelivery();val b=ReplyDelivery()
        a.update("甲",true);b.update("乙",true);a.acknowledge(1)
        assertEquals("",b.spoken);a.stop();b.acknowledge(1)
        assertEquals("乙",b.spoken)
    }
    @Test fun toolContinuationPreservesOnlyPreviouslyShownText() {
        val d=ReplyDelivery();d.update("先说过的话\n\n未说完");d.acknowledge(1)
        d.nextResponse();d.update("查完再说的话",true)
        assertEquals(listOf("先说过的话","查完再说的话"),d.bubbles)
        assertEquals("先说过的话",d.spoken)
        d.acknowledge(2);assertEquals("先说过的话\n\n查完再说的话",d.spoken)
    }
    @Test fun streamingAppendDoesNotDuplicateTheFirstBubble() {
        val d=ReplyDelivery();d.update("甲\n\n乙");d.acknowledge(1)
        d.update("甲\n\n乙完成",true);d.acknowledge(2)
        assertEquals("甲\n\n乙完成",d.spoken)
    }
    @Test fun fifthParagraphIsRevealedAndAcknowledgedSeparately() {
        val d=ReplyDelivery();val text="一\n\n二\n\n三\n\n四\n\n五"
        d.update(text);d.acknowledge(3);assertEquals(3,d.visible)
        d.update(text,true);assertEquals(5,d.bubbles.size)
        d.acknowledge(4);assertFalse(d.spoken.endsWith("五"))
        d.acknowledge(5);assertEquals(text,d.spoken)
    }

    @Test fun sameResponseFallbackStickerPreservesStreamedPrefixWhitespaceAndRetryHistory() {
        val delivery=ReplyDelivery()
        delivery.update("  原话  \n\n")
        delivery.acknowledge(1)
        val middle=listOf(ReplyPart("原话  ",false),sticker,ReplyPart("后句",false))
        val parts=requireNotNull(delivery.finishOrdered(middle,fromSameResponse=true))
        assertEquals(listOf(ReplyPart("  原话  ",false),sticker,ReplyPart("后句",false)),parts)
        assertEquals(1,delivery.visible)
        assertEquals("  原话  ",delivery.spoken)
        delivery.acknowledge(2,ordered=true)
        assertEquals(listOf(ReplyPart("  原话  ",false),sticker),delivery.shownParts)
        delivery.acknowledge(3,ordered=true)
        assertTrue(delivery.completed.isCompleted)
        assertEquals("  原话  \n\n后句",delivery.spoken)

        val retried=ReplyDelivery()
        retried.restore("已存")
        retried.update("已存\n\n新句\n\n")
        retried.acknowledge(2)
        val retryParts=requireNotNull(
            retried.finishOrdered(listOf(ReplyPart("已存",false),ReplyPart("新句",false),sticker,ReplyPart("尾句",false)),fromSameResponse=true)
        )
        assertEquals(listOf(ReplyPart("已存",false),ReplyPart("新句",false),sticker,ReplyPart("尾句",false)),retryParts)
        assertEquals(2,retried.visible)
        assertEquals("已存\n\n新句",retried.spoken)

        val paddedRetry=ReplyDelivery()
        paddedRetry.restore("旧话")
        paddedRetry.update("  旧话\n\n")
        paddedRetry.acknowledge(2)
        val paddedParts=requireNotNull(
            paddedRetry.finishOrdered(listOf(ReplyPart("旧话",false),sticker),fromSameResponse=true)
        )
        assertEquals(listOf(ReplyPart("旧话",false),ReplyPart("  旧话",false),sticker),paddedParts)
        assertEquals(2,paddedRetry.visible)
        assertEquals("旧话\n\n  旧话",paddedRetry.spoken)
    }

    @Test fun sameHopAbsorptionRequiresTheExactFinalTextBubbleSequence() {
        val lead=MemoryWriteLead("先写下来。\n\n已经记下啦。","act-1")
        assertEquals("act-1",sameHopAbsorbId(lead,listOf("先写下来。","已经记下啦。")))
        assertNull("independent transition sentence must not absorb",sameHopAbsorbId(lead,listOf("已经记下啦。")))
        assertNull("partial match must not absorb",sameHopAbsorbId(lead,listOf("先写下来。")))
        assertNull("blank tool prose must not absorb",sameHopAbsorbId(MemoryWriteLead("  ","act-1"),listOf("先写下来。")))
        assertNull("empty final text bubbles must not absorb",sameHopAbsorbId(lead,emptyList()))
        assertNull(sameHopAbsorbId(null,listOf("先写下来。")))
    }

    @Test fun sameHopAbsorptionMatchesATrailingLeadSequenceAfterEarlierBubbles(){
        val lead=MemoryWriteLead("先写下来。\n\n已经记下啦。","act-1")
        assertEquals("act-1",sameHopAbsorbId(lead,listOf("前面回查的气泡","先写下来。","已经记下啦。")))
        assertEquals("act-1",sameHopAbsorbId(lead,listOf("更早的回复","另一个前序","先写下来。","已经记下啦。")))
        assertNull("prefix before the lead must not match a suffix",sameHopAbsorbId(lead,listOf("先写下来。","已经记下啦。","后面的独立尾句")))
        assertNull("non-trailing lead bubbles must not match",sameHopAbsorbId(lead,listOf("先写下来。","已经记下啦。","换了一句")))
    }

    @Test fun pureSilentWhitelistExcludesPendingConfirmationsAndAppointmentLists(){
        assertTrue(successfulStickerSideEffect("agent_memory_update",mapOf("success" to true,"status" to "staged_until_reply_commit")))
        assertFalse(successfulStickerSideEffect("agent_memory_update",mapOf("success" to true,"pending_confirmation" to true)))
        assertFalse(successfulStickerSideEffect("agent_memory_update",mapOf("success" to false)))
        assertTrue(successfulStickerSideEffect(AppointmentTool.NAME,mapOf("success" to true,"id" to "R1")))
        assertFalse(successfulStickerSideEffect(AppointmentTool.NAME,mapOf("success" to true,"appointments" to emptyList<Any>())))
        assertFalse(successfulStickerSideEffect("agent_recall_search",mapOf("success" to true)))
    }

    @Test fun responseShownTracksOnlyTheConfirmedCurrentHop(){
        val d=ReplyDelivery()
        d.update("本跳第一句\n\n本跳未闭合")
        assertEquals(0,d.responseShown)
        d.acknowledge(1)
        assertEquals(1,d.responseShown)
        assertEquals(1,d.visible)
        d.nextResponse()
        assertEquals(0,d.responseShown)
        assertEquals(1,d.visible)
        d.update("下一跳草稿\n\n未闭合")
        d.acknowledge(0)
        assertEquals(0,d.responseShown)
        assertEquals(1,d.visible)
        d.acknowledge(2)
        assertEquals(1,d.responseShown)
        assertEquals(2,d.visible)
    }
}
