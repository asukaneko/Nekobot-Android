package app.lianxu.independent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 查资料回复逐条冒泡：只有本页会话里新落库的那一条才排节奏，历史消息一直完整显示。 */
class ResearchPacingTest {
    private fun task(state: String, updated: Long) = ResearchTask(
        "id", "role", "turn", 1L, 1L, 1, "search", "河边书店几点关门", "stamp",
        state, 3, false, "[]", "答案", 2L, updated,
    )

    @Test fun onlyRepliesThatLandInThisPageSessionArePaced() {
        val opened = 1_000_000L
        assertTrue(ResearchPacing.paced(task("done", opened + 50), opened, reduced = false, selecting = false))
        assertTrue(ResearchPacing.paced(task("tool_offline", opened + 50), opened, reduced = false, selecting = false))
        assertFalse(ResearchPacing.paced(task("done", opened - 60_000), opened, reduced = false, selecting = false))
        assertFalse(ResearchPacing.paced(task("failed", opened + 50), opened, reduced = false, selecting = false))
        assertFalse(ResearchPacing.paced(task("done", opened + 50), opened, reduced = true, selecting = false))
        assertFalse(ResearchPacing.paced(task("done", opened + 50), opened, reduced = false, selecting = true))
        assertFalse(ResearchPacing.paced(null, opened, reduced = false, selecting = false))
    }

    @Test fun repliesOwnedByAChatTurnAreNeverPacedAgain() {
        val opened = 1_000_000L
        assertFalse(ResearchPacing.paced(task("done", opened + 50), opened, reduced = false, selecting = false, ownedByChatTurn = true))
        assertFalse(ResearchPacing.paced(task("tool_offline", opened + 50), opened, reduced = false, selecting = false, ownedByChatTurn = true))
        assertTrue(ResearchPacing.paced(task("done", opened + 50), opened, reduced = false, selecting = false, ownedByChatTurn = false))
        assertTrue(ResearchPacing.paced(task("tool_offline", opened + 50), opened, reduced = false, selecting = false, ownedByChatTurn = false))
    }

    @Test fun bubblesGrowOneAtATimeAndStopAtTheEnd() {
        val text = "第一句\n\n第二句\n\n第三句"
        assertEquals(3, ResearchPacing.total(text))
        assertEquals(1, ResearchPacing.initial(3))
        assertEquals(2, ResearchPacing.advance(1, 3))
        assertEquals(3, ResearchPacing.advance(2, 3))
        assertEquals(3, ResearchPacing.advance(3, 3))
        assertEquals(0, ResearchPacing.initial(0))
        assertEquals(0, ResearchPacing.total(""))
    }
}
