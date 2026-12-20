package app.lianxu.independent

import org.junit.Assert.*
import org.junit.Test

/** Entry anchoring and the bottom-jump control decide without Compose, so a plain JVM test covers them. */
class ChatJumpBottomTest {
    @Test fun tappedNotificationAlwaysWinsOverEveryOtherRule(){
        assertEquals(ChatEntryAnchor.Message(9L), ChatEntry.anchor(9L, null, listOf(5L), 7L))
        assertEquals(ChatEntryAnchor.Message(9L), ChatEntry.anchor(9L, 100L, emptyList(), 120L))
    }

    @Test fun onlyTheFirstOpenConsidersAnUnreadProactiveMessage(){
        assertEquals(ChatEntryAnchor.Message(5L), ChatEntry.anchor(null, null, listOf(5L), 3L))
        assertEquals(ChatEntryAnchor.Message(5L), ChatEntry.anchor(null, null, listOf(5L), null))
        // Re-entering the same page (lastSeen set) must never drag the user back up.
        assertEquals(ChatEntryAnchor.Bottom, ChatEntry.anchor(null, 40L, listOf(5L), 3L))
    }

    @Test fun unreadThatTheUserAlreadyAnsweredIsHistoryNotAnAnchor(){
        assertEquals(ChatEntryAnchor.Bottom, ChatEntry.anchor(null, null, listOf(5L), 6L))
        assertEquals(ChatEntryAnchor.Bottom, ChatEntry.anchor(null, null, listOf(5L), 500L))
        assertEquals(ChatEntryAnchor.Bottom, ChatEntry.anchor(null, null, emptyList(), 6L))
        assertEquals(ChatEntryAnchor.Bottom, ChatEntry.anchor(null, null, emptyList(), null))
    }

    /** Old unread A -> user reply -> new unread B/C: jump to B, never back to A. */
    @Test fun onlyUnreadRowsAfterTheUsersLastLineAreAnchorCandidates(){
        assertEquals(ChatEntryAnchor.Message(7L), ChatEntry.anchor(null, null, listOf(1L, 7L, 9L), 5L))
        assertEquals(ChatEntryAnchor.Message(12L), ChatEntry.anchor(null, null, listOf(12L), 5L))
        assertEquals(ChatEntryAnchor.Bottom, ChatEntry.anchor(null, null, listOf(1L, 2L), 5L))
    }

    @Test fun capsuleCopyStaysShort(){
        assertEquals("\u65b0\u6d88\u606f", ChatJumpBottom.label(0))
        assertEquals("\u65b0\u6d88\u606f", ChatJumpBottom.label(1))
        assertEquals("2 \u6761\u65b0\u6d88\u606f", ChatJumpBottom.label(2))
        assertEquals("12 \u6761\u65b0\u6d88\u606f", ChatJumpBottom.label(12))
    }

    @Test fun farEndTeleportsNearTheTailBeforeTheFinalSmoothScroll(){
        assertFalse(ChatJumpBottom.needsTeleport(40, 50))
        assertTrue(ChatJumpBottom.needsTeleport(39, 50))
        assertEquals(42, ChatJumpBottom.teleportTarget(50))
        assertEquals(0, ChatJumpBottom.teleportTarget(5))
        assertEquals(0, ChatJumpBottom.teleportTarget(0))
    }

    @Test fun distanceOnlyCountsWhatIsStillHiddenBelow(){
        // An earlier row is visible, so the end is far away.
        assertEquals(Float.MAX_VALUE, ChatJumpBottom.distanceFromBottom(3, 9, 900f, 1000f), 0f)
        // The last row ends past the viewport bottom: that remainder is the distance.
        assertEquals(120f, ChatJumpBottom.distanceFromBottom(9, 9, 1120f, 1000f), 0f)
        // Flush with the bottom edge: nothing hidden, so the control stays hidden.
        assertEquals(0f, ChatJumpBottom.distanceFromBottom(9, 9, 980f, 1000f), 0f)
    }

    @Test fun tinyFractionalOffsetsDoNotFlashTheControl(){
        assertFalse(ChatJumpBottom.visible(0f, 24f))
        assertFalse(ChatJumpBottom.visible(24f, 24f))
        assertTrue(ChatJumpBottom.visible(25f, 24f))
    }

    private fun msg(id:Long,mine:Boolean=false)=Message(id,"a","m$id",mine,id)
    private fun initial(t:ChatJumpUnreadTracker)=t.update("a",listOf(msg(1,true),msg(2)),null,0,0,true){null}
    private fun turnKey(id:Long)=if(id==5L) "t1" to 1 else null

    @Test fun zeroBubbleRequestOrThinkingPeriodNeverShowsNewMessage(){
        val t=ChatJumpUnreadTracker();initial(t)
        val thinking=t.update("a",listOf(msg(1,true),msg(2)),"t1" to 1,0,0,false){turnKey(it)}
        assertEquals(0,thinking.streamingNew);assertEquals(0,thinking.newCount)
        val stillThinking=t.update("a",listOf(msg(1,true),msg(2)),"t1" to 1,0,0,true){turnKey(it)}
        assertEquals(0,stillThinking.streamingNew)
    }

    @Test fun twoBubblesSeenAtBottomStayQuietAndThirdWhileAwayIsOneNewReply(){
        val t=ChatJumpUnreadTracker();initial(t)
        val seen=t.update("a",listOf(msg(1,true),msg(2)),"t1" to 1,3,2,true){turnKey(it)}
        assertEquals(2,seen.seenDraftBubbles);assertEquals(0,seen.streamingNew)
        val away=t.update("a",listOf(msg(1,true),msg(2)),"t1" to 1,3,2,false){turnKey(it)}
        assertEquals(0,away.streamingNew)
        val third=t.update("a",listOf(msg(1,true),msg(2)),"t1" to 1,3,3,false){turnKey(it)}
        assertEquals(1,third.streamingNew);assertEquals(1,third.newCount)
    }

    @Test fun partialDraftHandsOffToOneSavedNewWithoutFlicker(){
        val t=ChatJumpUnreadTracker();initial(t)
        t.update("a",listOf(msg(1,true),msg(2)),"t1" to 1,2,1,true){turnKey(it)}
        val away=t.update("a",listOf(msg(1,true),msg(2)),"t1" to 1,2,1,false){turnKey(it)}
        assertEquals(0,away.streamingNew)
        val saved=t.update("a",listOf(msg(1,true),msg(2),msg(5)),null,0,0,false){turnKey(it)}
        assertEquals(0,saved.streamingNew);assertEquals(1,saved.savedNew);assertEquals(1,saved.newCount)
    }

    @Test fun fullyWatchedDraftExemptsOnlyItsOwnSavedIdWithoutSwallowingOthers(){
        val t=ChatJumpUnreadTracker();initial(t)
        t.update("a",listOf(msg(1,true),msg(2)),"t1" to 1,2,2,true){turnKey(it)}
        val away=t.update("a",listOf(msg(1,true),msg(2)),"t1" to 1,2,2,false){turnKey(it)}
        assertEquals(0,away.streamingNew)
        val saved=t.update("a",listOf(msg(1,true),msg(2),msg(5)),null,0,0,false){turnKey(it)}
        assertTrue(5L in saved.exemptAssistantIds)
        assertEquals(0,saved.savedNew);assertEquals(0,saved.newCount)
        val other=t.update("a",listOf(msg(1,true),msg(2),msg(5),msg(9)),null,0,0,false){null}
        assertEquals(1,other.savedNew);assertEquals(1,other.newCount)
    }

    @Test fun prepareIsPureAndOnlyCommitAdvancesTrackerState(){
        val t=ChatJumpUnreadTracker()
        val first=t.prepare("a",listOf(msg(1,true),msg(2)),null,0,0,true){null}
        val cancelled=t.prepare("a",listOf(msg(1,true),msg(2)),null,0,0,true){null}
        assertEquals(first.snapshot,cancelled.snapshot)
        t.commit(first)
        val added=t.prepare("a",listOf(msg(1,true),msg(2),msg(5)),null,0,0,false){null}
        assertEquals(1,added.snapshot.savedNew)
        assertEquals(1,added.snapshot.newCount)
        val again=t.prepare("a",listOf(msg(1,true),msg(2),msg(5)),null,0,0,false){null}
        assertEquals(1,again.snapshot.savedNew)
    }
}
