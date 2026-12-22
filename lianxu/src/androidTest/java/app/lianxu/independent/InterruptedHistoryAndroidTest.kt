package app.lianxu.independent

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*

/** Isolated SQLite only. No provider, user database or credentials. */
class InterruptedHistoryAndroidTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var store:Store
    private lateinit var name:String
    @Before fun setup()=runBlocking {
        name="interrupted-history-${System.nanoTime()}.db";store=Store(context,name)
        store.add(listOf(Friend("a","甲","合成角色"),Friend("b","乙","合成角色")),false)
    }
    @After fun close(){store.close();context.deleteDatabase(name)}
    @Test fun resendUnansweredTurnReusesMessageQuoteAndQueuesNewAttempt()=runBlocking {
        val ledger=ChatLedger(store)
        val previous=ledger.begin("a","先前原话","fake");ledger.finish(previous.id,1,"收到")
        val quote=ChatReplyQuote(previous.userMessageId,true,"先前原话")
        val t=ledger.begin("a","重发这句","old",quote=quote)
        assertTrue(ledger.interrupt(t.id,1,""));assertNull(ledger.retry(t.id,"new"))
        val retry=requireNotNull(ledger.retry(t.id,"new",allowEmptySuperseded=true))
        assertEquals(t.userMessageId,retry.userMessageId);assertEquals(quote,retry.replyQuote)
        assertEquals(2,retry.attempt);assertEquals(TurnState.PENDING,retry.state);assertEquals("new",retry.configId)
        assertEquals(1,store.messages().count{it.text=="重发这句"})
        val marker=store.readableDatabase.rawQuery("SELECT value FROM preferences WHERE key=?",arrayOf(ReplyAccountingQueue.key(t.id))).use{
            check(it.moveToFirst());org.json.JSONObject(it.getString(0))
        }
        assertEquals(2,marker.getInt("attempt"));assertEquals("pending",marker.getString("state"))
        assertTrue(ledger.interrupt(t.id,2,"已经弹出"))
        assertNull(ledger.retry(t.id,"new",allowEmptySuperseded=true))
    }
    @Test fun archivedUnansweredResendCreatesFreshTextOnlyWhenRequested()=runBlocking {
        val ledger=ChatLedger(store);val t=ledger.begin("a","已归档原话","fake")
        ledger.interrupt(t.id,1,"")
        store.writableDatabase.execSQL("INSERT INTO memory_retired SELECT friend_id,user_message_id,source_revision,'batch' FROM chat_turns WHERE id=?",arrayOf(t.id))
        assertNull(ledger.retry(t.id,"new",allowEmptySuperseded=true))
        val fresh=requireNotNull(ledger.retry(t.id,"new",allowEmptySuperseded=true,resendArchivedText=true))
        assertNotEquals(t.userMessageId,fresh.userMessageId);assertEquals(1,fresh.attempt)
        assertNull(ledger.retry(t.id,"new",allowEmptySuperseded=true,resendArchivedText=true))
        assertEquals(2,store.messages().count{it.text=="已归档原话"})
        assertEquals(TurnState.SUPERSEDED,ledger.all().first().state)
    }
    @Test fun deletedUnansweredTurnCannotBeResentInPlaceOrCopied()=runBlocking {
        val ledger=ChatLedger(store);val t=ledger.begin("a","原话","fake")
        ledger.interrupt(t.id,1,"")
        store.writableDatabase.execSQL("INSERT OR REPLACE INTO message_state(message_id,revision,deleted) VALUES(?,2,1)",arrayOf(t.userMessageId))
        assertNull(ledger.retry(t.id,"new",allowEmptySuperseded=true,resendArchivedText=true))
        assertEquals(1,ledger.all().size)
    }
}
