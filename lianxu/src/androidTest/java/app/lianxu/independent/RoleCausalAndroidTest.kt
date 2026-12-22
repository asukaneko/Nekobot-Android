package app.lianxu.independent

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*

/** Actual SQLite/C1/C2/backup, with synthetic model responses and no network. */
class RoleCausalAndroidTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var store:Store
    private lateinit var core:CompanionRepository
    private lateinit var ledger:ChatLedger
    private lateinit var database:String
    private var now=1_800_000_000_000L
    @Before fun setup()=runBlocking {
        database="role-causal-${System.nanoTime()}.db";store=Store(context,database)
        core=CompanionRepository(store){now};ledger=ChatLedger(store)
        store.savePreference(QuietHours.KEY,QuietHours(enabled=false).encode())
        store.add(listOf(Friend("a","合成甲","独立判断"),Friend("b","合成乙","独立判断")),false)
    }
    @After fun close(){store.close();context.deleteDatabase(database)}
    private suspend fun event(input:String,commit:Boolean=true,change:(JSONObject,RoleContext)->Unit={_,_->}):ChatTurn {
        core.beginInput("a");val turn=ledger.begin("a",input,"synthetic")
        val source=core.sourceFor(turn);val context=core.roleContext("a",source)
        val json=JSONObject(RoleModelPayload.json(source.turnId,action=if(context.learning.isEmpty())"listen"else"explore"))
        change(json,context)
        val fact=ExperienceProposal(quote=input,memory=input,claimKind="reported_event")
        val flow=RoleUnderstandingContract.parse(json.toString(),input,fact,context,now,false,false)
        val proposal=fact.copy(understanding=flow)
        assertTrue(core.accept(turn,proposal,core.snapshot("a")){true})
        if(commit){val snapshot=core.snapshot("a")
            val reply=if(flow.usedLearningIds.isEmpty())"合成正式回复：听你说共同解题"else"合成正式回复：我想继续探索共同解题的解法"
            assertTrue(ledger.finishWithMemory(turn.id,turn.attempt,reply,expectedStamp=ledger.context(turn.id).stamp,onCompleted={core.finish(it,turn,snapshot,proposal)}){core.current(store.readableDatabase,snapshot)})
            // Preserve the source and revision of a reminder migrated from v26.
            json.optJSONObject("future")?.let{old->ProcessingRepository(store).tx{db->
                val id=ContactSchedule.add(db,"a","remind",old.getLong("notBefore"),old.getString("reason"),ContactSchedule.allocate(db,"a"))
                db.execSQL("UPDATE companion_opportunities SET source_id=?,revision=? WHERE id=?",arrayOf<Any>(source.turnId,source.version,id))
            }}
        }else ledger.fail(turn.id,turn.attempt,ChatFailure.NETWORK)
        return ledger.all().single{it.id==turn.id}
    }
    @Test fun scheduledMessagesSupportFeedbackUntilTheirOwnMessageIsForgotten():Unit=runBlocking{
        val db=store.writableDatabase
        for((index,id) in listOf("daily:example","daily:manual:example","new-offline-say").withIndex()){
            db.execSQL("INSERT INTO companion_opportunities(id,role,source_id,revision,epoch,policy_version,not_before,expires_at,reason,state) VALUES(?,'a',NULL,0,0,1,1,2,'合成','sent')",arrayOf(id))
            if(id=="new-offline-say")db.execSQL("UPDATE companion_opportunities SET kind='say' WHERE id=?",arrayOf(id))
            db.execSQL("INSERT INTO messages(friend_id,body,mine,created) VALUES('a',?,0,?)",arrayOf<Any>("主动提醒$index",now))
            val message=android.database.DatabaseUtils.longForQuery(db,"SELECT last_insert_rowid()",null)
            db.execSQL("INSERT INTO companion_receipts(message_id,role,opportunity_id,delivery) VALUES(?,'a',?,'unknown')",arrayOf<Any>(message,id))
            val response=event("这次提醒很及时"){json,c->
                assertEquals(message,c.actions.single{it.replyId==message}.source.turnId)
                json.put("feedback",JSONArray().put(JSONObject().put("actionMessage",message).put("verdict","helpful").put("quote","很及时")))
            }
            assertEquals(message,core.roleContext("a",SourceRef("a",0,0)).entries.single{it.source.turnId==response.userMessageId}.flow.feedback.single().actionMessage)
            core.forget("a",message)
            assertTrue(core.roleContext("a",SourceRef("a",0,0)).entries.none{it.source.turnId==response.userMessageId})
        }
    }
}
