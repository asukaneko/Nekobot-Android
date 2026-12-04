package app.lianxu.independent

import org.junit.Assert.*
import org.junit.Test

class ChatBubbleMotionTest {
    private fun msg(id:Long) = Message(id,"r","正文",false,0)

    @Test fun historyScrollingAndRoleReset() {
        val tracker = ChatBubbleEntranceTracker(setOf(1))
        assertFalse(tracker.saved(msg(1),null,0))
        assertFalse(tracker.saved(msg(2).copy(mine=true),null,0))
        assertFalse(tracker.saved(msg(2).copy(text="【已撤回】"),null,0))
        assertTrue(tracker.saved(msg(2),null,0))
        assertTrue(tracker.saved(msg(2),null,1))
        assertFalse(tracker.saved(msg(2),null,0))
        assertFalse(ChatBubbleEntranceTracker(setOf(2)).saved(msg(2),null,1))
    }

    @Test fun draftsHandOffPerAttemptAndSegment() {
        val tracker = ChatBubbleEntranceTracker(emptySet())
        assertTrue(tracker.draft("turn-1",0))
        assertFalse(tracker.draft("turn-1",0))
        assertTrue(tracker.draft("turn-1",1))
        assertFalse(tracker.saved(msg(3),"turn-1",1))
        assertTrue(tracker.saved(msg(3),"turn-1",2))
        assertTrue(tracker.draft("turn-2",0))
    }
}
