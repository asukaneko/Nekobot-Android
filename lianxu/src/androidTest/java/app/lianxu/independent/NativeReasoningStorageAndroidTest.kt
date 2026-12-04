package app.lianxu.independent

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

/** Isolated SQLite/archive fixtures; no UI, network or real role data. */
class NativeReasoningStorageAndroidTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private data class Fixture(var store:Store,val name:String)
    private val fixtures=mutableListOf<Fixture>()
    private fun fixture():Fixture {
        val name="reasoning-storage-${System.nanoTime()}"
        return Fixture(Store(context,"$name.db"),name).also{fixtures+=it}
    }
    private suspend fun reply(f:Fixture,id:String,body:String="answer",reasoning:String="native thought"):ChatTurn {
        val ledger=ChatLedger(f.store);val turn=ledger.begin(id,"synthetic user","synthetic")
        check(ledger.finishWithMemory(turn.id,turn.attempt,body,onCompleted={},displayReasoning=reasoning))
        return ledger.all().single{it.id==turn.id}
    }
    @After fun cleanup(){fixtures.forEach{f->f.store.close();context.deleteDatabase("${f.name}.db");val dir=java.io.File(context.noBackupFilesDir,f.name);require(dir.name.startsWith("reasoning-storage-"));dir.deleteRecursively()}}

    @Test fun tenThousandTurnsLoadTwentyThousandLightMessagesAndCountOnlyUnretired():Unit=runBlocking {
        val f=fixture()
        f.store.add(listOf(Friend("scale","合成角色","长聊读测试")),false)
        val repo=ProcessingRepository(f.store)
        repo.tx { db ->
            db.execSQL("CREATE TEMP TABLE scale_numbers(n INTEGER PRIMARY KEY)")
            db.execSQL("""WITH RECURSIVE numbers(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM numbers WHERE n<10000)
                INSERT INTO scale_numbers SELECT n FROM numbers""")
            db.execSQL("""INSERT INTO messages(id,friend_id,body,mine,created)
                SELECT 50000+2*n,'scale','合成提问',1,2*n FROM scale_numbers
                UNION ALL SELECT 50001+2*n,'scale','合成回复',0,2*n+1 FROM scale_numbers""")
            db.execSQL("""INSERT INTO chat_turns(id,friend_id,user_message_id,assistant_message_id,state,attempt,config_id,owner_session)
                SELECT 'turn-'||n,'scale',50000+2*n,50001+2*n,'COMPLETED',1,'synthetic','fixture' FROM scale_numbers""")
            db.execSQL("""INSERT INTO memory_retired(friend_id,source_user_id,source_version,batch_id)
                SELECT 'scale',50000+2*n,1,'fixture' FROM scale_numbers WHERE n<=9900""")
            db.execSQL("""INSERT INTO message_reasoning(message_id,display_reasoning)
                SELECT 50001+2*n,? FROM scale_numbers""",arrayOf("这是一段历史思考".repeat(180)))
            db.execSQL("DROP TABLE scale_numbers")
        }
        val start=android.os.SystemClock.elapsedRealtime()
        val messages=f.store.messagesFor("scale",includeReasoning=false)
        val listMs=android.os.SystemClock.elapsedRealtime()-start
        assertEquals(20000,messages.size)
        assertEquals(10000,messages.count{it.hasStoredReasoning})
        assertTrue(messages.all{it.displayReasoning.isEmpty()})
        val counting=android.os.SystemClock.elapsedRealtime()
        assertEquals(100,repo.recentSourceCount("scale"))
        android.util.Log.i("LianxuScale","messages=20000 read_ms=$listMs pending=100 count_ms=${android.os.SystemClock.elapsedRealtime()-counting}")
    }

    @Test fun listLoadsMetadataAndCountMatchesReviewedBlockedAndEditedSources()=runBlocking {
        val f=fixture();val role="a"
        f.store.add(listOf(Friend(role,"测试","合成")),false)
        val turns=(1..6).map{reply(f,role,reasoning="合成思考".repeat(500))}
        val db=f.store.writableDatabase
        val repo=ProcessingRepository(f.store)
        val compact=f.store.messages(includeReasoning=false)
        assertTrue(compact.all{it.displayReasoning.isEmpty()})
        assertEquals(6,compact.count{it.hasStoredReasoning})
        assertEquals("合成思考".repeat(500),f.store.reasoning(role,turns.first().assistantMessageId!!))
        assertEquals("",f.store.reasoning("other",turns.first().assistantMessageId!!))
        db.execSQL("INSERT INTO memory_retired VALUES(?,?,?,?)",arrayOf<Any>(role,turns[0].userMessageId,1,"done"))
        db.execSQL("INSERT INTO memory_retired VALUES(?,?,?,?)",arrayOf<Any>(role,turns[1].userMessageId,1,"old"))
        db.execSQL("UPDATE chat_turns SET source_revision=2 WHERE id=?",arrayOf(turns[1].id))
        db.execSQL("INSERT INTO companion_blocks VALUES(?,?)",arrayOf<Any>(role,turns[2].userMessageId))
        db.execSQL("INSERT OR REPLACE INTO message_state(message_id,revision,deleted) VALUES(?,2,1)",arrayOf(turns[3].assistantMessageId!!))
        db.execSQL("UPDATE chat_turns SET state='SUPERSEDED' WHERE id=?",arrayOf(turns[4].id))
        assertEquals(3,repo.recentSources(role).size)
        assertEquals(repo.recentSources(role).size,repo.recentSourceCount(role))
    }

}
