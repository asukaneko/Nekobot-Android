package app.lianxu.independent

import org.junit.Assert.*
import org.junit.Test

class ChatUnreadTest {
    private fun msg(id:Long) = Message(id,"r","正文",false,0)
    private val history = listOf(msg(1),msg(3))

    @Test fun upgradeImportAndNewGreetingsStartRead() {
        assertEquals(3L,ChatUnread.initial(history,emptySet()))
        assertEquals(0L,ChatUnread.initial(emptyList(),setOf(1)))
        assertEquals(0,ChatUnread.count(history,ChatUnread.initial(history,setOf(42))))
    }

    @Test fun unreadReceiptsSurviveUpgradeAndNewMessagesAccumulate() {
        val watermark = ChatUnread.initial(history,setOf(3,42))
        assertEquals(2L,watermark)
        val current = history + msg(4)
        assertEquals(2,ChatUnread.count(current,watermark))
        assertEquals(0,ChatUnread.count(current,ChatUnread.latest(current)))
    }

    @Test fun minePendingAndRecalledAreExcluded() {
        val literal = msg(8).copy(text="【已撤回】")
        val rows = history + msg(5).copy(mine=true) + msg(6).copy(deleted=true) + msg(7) + literal
        assertEquals(history + literal,ChatUnread.settled(rows,setOf(7)))
    }
}
