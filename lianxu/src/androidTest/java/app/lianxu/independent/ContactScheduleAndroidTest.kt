package app.lianxu.independent

import androidx.test.platform.app.InstrumentationRegistry
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.UUID

class ContactScheduleAndroidTest {
    private val context=InstrumentationRegistry.getInstrumentation().targetContext
    private val name="contact-schedule-"+UUID.randomUUID()+".db"
    private lateinit var store:Store
    private lateinit var core:CompanionRepository
    private lateinit var repo:ProcessingRepository
    private var now=1800000000000L
    @Before fun setup():Unit=runBlocking{
        store=Store(context,name)
        repo=ProcessingRepository(store);core=CompanionRepository(store){now}
        store.add(listOf(Friend("a","小禾","测试角色")),false);core.setPolicy("a",true,"test")
    }
    @After fun close(){store.close();context.deleteDatabase(name)}
    private suspend fun add(kind:String,due:Long,repeat:Boolean=false,memory:String?=null)=repo.tx{db->
        ContactSchedule.add(db,"a",kind,due,"生日快乐",ContactSchedule.allocate(db,"a"),repeat,memory,minute=600)
    }
    @Test fun sayAtDeadlineBypassesNightPendingAndQuotaButExpiresOneMillisecondLater():Unit=runBlocking{
        store.savePreference(ContactSchedule.CAP,"1")
        ChatLedger(store).begin("a","正在聊天","no-model")
        val accepted=add("say",now-ContactSchedule.GRACE)
        val expired=add("say",now-ContactSchedule.GRACE-1)
        val early=add("say",now+1)
        val first=requireNotNull(core.deliverSay(accepted))
        assertTrue(core.claimNotification(first));assertFalse(core.claimNotification(first));assertNull(core.deliverSay(accepted))
        assertNull(core.deliverSay(expired));assertNull(core.deliverSay(early))
        core.setPolicy("a",false,"test");now+=2;assertNull(core.deliverSay(early))
        assertEquals(1,store.messages().count{!it.mine && it.text=="生日快乐"})
        assertTrue(ChatLedger(store).completedMessages("a").any{it.text=="生日快乐"})
    }
    @Test fun offlineSchedulerDeliversAndSettlesNotificationWithoutAModel():Unit=runBlocking{
        ChatLedger(store).begin("a","刚刚开口","no-credential")
        val id=add("say",now-60000)
        CompanionScheduler.enqueue(context,core,true)
        CompanionScheduler.enqueue(context,core,true)
        val receipt=repo.read{db->db.rawQuery("SELECT message_id,delivery FROM companion_receipts WHERE opportunity_id=?",arrayOf(id)).use{
            assertEquals(1,it.count);assertTrue(it.moveToFirst());it.getLong(0) to it.getString(1)
        }}
        assertEquals("生日快乐",store.message(receipt.first)?.text)
        assertEquals(if(CompanionNotifications(context,store,core).allowed())"requested" else "permission_missing",receipt.second)
    }
    @Test fun repeatedRemindGetsNewOccurrenceSameNumberThenCompletionAndDeletionCancel():Unit=runBlocking{
        store.savePreference(QuietHours.KEY,QuietHours(enabled=false).encode())
        val memory=StoredMemory("stable-memory","a",MemoryCategory.STATE_FACT,"周末买书",about=MemoryAbout.USER)
        repo.tx{db->repo.saveMemory(db,memory)}
        val first=add("remind",now,true,memory.id)
        repo.tx{db->repo.saveMemory(db,memory.copy(text="读书",version=2))}
        repeat(2){index->
            val item=core.queued().single();if(index==1)assertNotEquals(first,item.id)
            assertEquals(1,item.number);now=item.notBefore
            val claim=requireNotNull(core.claim(item.id,"test"))
            assertNotNull(core.conclude(claim,"test",OpportunityDecision("send","按约问候","书读了吗"),core.snapshot("a")){true})
            assertNull(core.claim(item.id,"test"))
        }
        repo.tx{db->repo.saveMemory(db,memory.copy(life=MemoryLife.COMPLETED,version=3))}
        assertTrue(core.queued().isEmpty())
        val other=memory.copy(id="delete-me")
        repo.tx{repo.saveMemory(it,other)}
        val deleted=add("remind",now+60000,true,other.id);repo.deleteMemory("a",other.id)
        val orphan=add("remind",now+60000,false,other.id)
        core.checkContinuity("test")
        repo.read{db->assertEquals(2,android.database.DatabaseUtils.longForQuery(db,
            "SELECT count(*) FROM companion_opportunities WHERE id IN (?,?) AND state='cancelled'",arrayOf(deleted,orphan)).toInt())}
        assertTrue(core.queued().isEmpty())
    }
    @Test fun missedDailySkipsPastDatesAndFailedOccurrenceLeavesOneActiveRNumber():Unit=runBlocking{
        store.savePreference(QuietHours.KEY,QuietHours(enabled=false).encode())
        val missed=add("remind",now-3*86400000L,true)
        assertNull(core.claim(missed,"test"))
        val next=core.queued().single()
        assertEquals(1,next.number);assertTrue(next.notBefore>now)
        now=next.notBefore
        core.release(requireNotNull(core.claim(next.id,"test")),"test",false,ContactFailureKind.OTHER)
        assertEquals(0,core.retryable("a"))
        assertEquals(1,core.queued().single().number)
        assertTrue(core.queued().single().notBefore>now)
    }
    @Test fun justChattedDelaysWakeButNotDueFollowupOrReminder():Unit=runBlocking {
        store.savePreference(QuietHours.KEY,QuietHours(enabled=false).encode())
        val ledger=ChatLedger(store)
        val turn=ledger.begin("a","过一会儿提醒我","test")
        val last=repo.read{db->android.database.DatabaseUtils.longForQuery(db,"SELECT created FROM messages WHERE id=?",arrayOf(turn.userMessageId.toString()))}
        assertTrue(ledger.finish(turn.id,turn.attempt,"好"))
        val reminder=add("remind",last+5*60_000)
        val followup=add("followup",last+10*60_000)
        val wake=add("wake",last+10*60_000)
        now=last+5*60_000
        assertNotNull(core.claim(reminder,"test"))
        now=last+10*60_000
        assertNotNull(core.claim(followup,"test"))
        assertNull(core.claim(wake,"test"))
        assertEquals(last+15*60_000,core.queued().single{it.id==wake}.notBefore)
    }
    @Test fun explicitReminderTakesPriorityAndItsReceiptDefersWakeAgain():Unit=runBlocking {
        store.savePreference(QuietHours.KEY,QuietHours(enabled=false).encode())
        val wake=add("wake",now)
        val reminder=add("remind",now+60_000)
        assertNull(core.claim(wake,"test"))
        val deferred=now+900_000
        assertEquals(deferred,core.queued().single{it.id==wake}.notBefore)
        now+=60_000
        val due=requireNotNull(core.claim(reminder,"test"))
        assertNotNull(core.conclude(due,"test",OpportunityDecision("send","到约定时间","吃维生素了吗？"),core.snapshot("a")){true})
        val last=repo.read{ContactPace.read(it,"a",now).lastProactive}
        assertEquals(now,last)
        now=deferred
        assertNull(core.claim(wake,"test"))
        assertEquals(last+900_000,core.queued().single{it.id==wake}.notBefore)
        now=last+900_000
        assertNotNull(core.claim(wake,"test"))
    }
    @Test fun changingOnlyTimeKeepsContentAndNumber():Unit=runBlocking {
        val turn=ChatLedger(store).begin("a","稍后提醒","test")
        suspend fun run(args:JSONObject)=AppointmentTool.run(repo,turn,args,now,{null}){true}
        val set=JSONObject().put("action","set").put("when","10分钟后")
        for(value in listOf("",JSONObject.NULL)){
            try { run(set.put("content",value));fail("空正文不能新建") }
            catch(e:ProcessingRejected){assertEquals("INVALID_APPOINTMENT",e.code)}
        }
        val id=run(set.put("content","提醒买书"))["id"]
        for((i,value) in listOf("",JSONObject.NULL).withIndex()){
            val minutes=20+i
            assertEquals(id,run(JSONObject().put("action","update").put("id",id)
                .put("when","${minutes}分钟后").put("content",value))["id"])
            val row=core.queued().single()
            assertEquals("R"+row.number,id);assertEquals("提醒买书",row.reason)
            assertEquals(now+minutes*60_000L,row.notBefore)
        }
    }
    @Test fun optionalMemoryCanBeBlankOrJsonNull():Unit=runBlocking {
        val turn=ChatLedger(store).begin("a","稍后提醒","test")
        for((i,value) in listOf("",JSONObject.NULL).withIndex()){
            val args=JSONObject().put("action","set").put("when","10分钟后").put("content","提醒"+i).put("memory_id",value)
            repeat(2){assertEquals("R"+(i+1),AppointmentTool.run(repo,turn,args,now,{error("空别名不应解析")}){true}["id"])}
        }
        val rows=core.queued()
        assertEquals(2,rows.size);assertTrue(rows.all{it.memoryId==null})
    }
    @Test fun aliasesAndRepeatedToolCallsAreScopedAndNewInputClearsFollowup():Unit=runBlocking{
        val memory=StoredMemory("real","a",MemoryCategory.STATE_FACT,"约好读书",about=MemoryAbout.USER)
        repo.tx{repo.saveMemory(it,memory)}
        val ledger=ChatLedger(store);val t=ledger.begin("a","提醒我","fake")
        val args=JSONObject("""{"action":"set","when":"1小时后","content":"读书","memory_id":"M1"}""")
        repeat(2){assertEquals("R1",AppointmentTool.run(repo,t,args,now,{memory.id}){true}["id"])}
        assertEquals("real",core.queued().single().memoryId)
        repo.tx{ContactSchedule.followup(it,t,25,now)}
        assertEquals(2,core.queued().size);ledger.finish(t.id,t.attempt,"好")
        ledger.begin("a","下一句","fake")
        repo.tx{ContactSchedule.followup(it,t,25,now)}
        assertEquals(listOf("remind"),core.queued().map{it.kind})
    }
    @Test fun upgradesV26KeepsDeliveredHistoryAndOnlyConvertsUnsentAppointments():Unit=runBlocking{
        store.close()
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path,null,SQLiteDatabase.OPEN_READWRITE).use{db->
            db.execSQL("DROP INDEX contact_request");db.execSQL("DROP INDEX contact_due")
            db.legacyTestTable("companion_opportunities", """
                id TEXT PRIMARY KEY,role TEXT NOT NULL REFERENCES friends(id) ON DELETE CASCADE,
                source_id INTEGER,revision INTEGER NOT NULL,epoch INTEGER NOT NULL,policy_version INTEGER NOT NULL,
                not_before INTEGER NOT NULL,expires_at INTEGER NOT NULL,reason TEXT NOT NULL,
                state TEXT NOT NULL,attempt INTEGER NOT NULL DEFAULT 0,owner TEXT NOT NULL DEFAULT '',
                fail_kind TEXT,fail_at INTEGER,retry_count INTEGER NOT NULL DEFAULT 0,FOREIGN KEY(role,source_id) REFERENCES messages(friend_id,id) ON DELETE CASCADE
            """, "kind", "r_number", "repeats", "memory_id", "local_minute", "request_key")
            db.legacyTestTable("companion_state", """
                role TEXT PRIMARY KEY REFERENCES friends(id) ON DELETE CASCADE,epoch INTEGER NOT NULL DEFAULT 0,
                policy_version INTEGER NOT NULL DEFAULT 0,policy TEXT NOT NULL DEFAULT 'disabled',
                owner TEXT NOT NULL DEFAULT '',plan_due INTEGER NOT NULL DEFAULT 0,plan_user INTEGER NOT NULL DEFAULT 0,
                plan_retry INTEGER NOT NULL DEFAULT 0,plan_ran_at INTEGER NOT NULL DEFAULT 0,
                plan_error TEXT NOT NULL DEFAULT '',plan_failed_at INTEGER NOT NULL DEFAULT 0
            """, "next_r", "next_due")
            db.execSQL("INSERT INTO preferences VALUES('proactive-daily-plan-v1','0,480,3')")
            for((id,state) in listOf("daily:auto" to "queued","daily:manual:old" to "running","daily:sent" to "send")){
                db.execSQL("INSERT INTO companion_opportunities(id,role,revision,epoch,policy_version,not_before,expires_at,reason,state) VALUES(?,'a',0,1,1,?,0,'旧约',?)",arrayOf<Any>(id,now+1000,state))
            }
            db.execSQL("INSERT INTO messages(id,friend_id,body,mine,created) VALUES(100,'a','已经发过',0,1)")
            db.execSQL("INSERT INTO companion_receipts(message_id,role,opportunity_id,delivery) VALUES(100,'a','daily:sent','read')")
            db.version=26
        }
        store=Store(context,name);core=CompanionRepository(store){now}
        assertEquals(28,store.readableDatabase.version);assertEquals("0",store.preference(ContactSchedule.WAKE,""))
        assertEquals("3",store.preference(ContactSchedule.CAP,""));assertEquals("remind",core.queued().single().kind)
        assertEquals(1,core.queued().single().number);assertTrue(ChatLedger(store).completedMessages("a").any{it.text=="已经发过"})
    }

    @Test fun wakeChecksConsumedCareAtSendAndWithdrawalAtNotification():Unit=runBlocking {
        store.savePreference(QuietHours.KEY,QuietHours(enabled=false).encode())
        val ledger=ChatLedger(store)
        val turn=ledger.begin("a","明天带猫去复诊","test")
        val ref=core.sourceFor(turn)
        assertTrue(ledger.finish(turn.id,1,"好"))
        now=store.messages().maxOf{it.created}+1800000L
        fun care(id:String)=InnerEvent(id,"segment-$id",1,"thought","care","create",null,null,"model",null,
            "挂念猫咪复诊",now-1800000,now,listOf(InnerEvidence(ref,RelationshipBackup.hash("明天带猫去复诊"))))
        suspend fun claim():CompanionOpportunity=requireNotNull(core.claim(add("wake",now),"test"))
        repo.tx{InnerEvents.insert(it,"a",care("care1"))}
        val o=claim()
        val snap=core.contactSnapshot(o,"复诊",4000)
        assertEquals("care1",snap.wakeCare)
        val d=OpportunityDecision("send","顺着上次的话","今天天气好吗？")
        val id=requireNotNull(core.conclude(o,"test",d,snap){true})
        assertTrue(core.notificationCurrent(id));assertNull(core.contactSnapshot(o,"复诊",4000).wakeCare)
        assertTrue(core.editInner("a","care1","correct"))
        assertFalse(core.notificationCurrent(id))
        now+=1800000
        repo.tx{InnerEvents.insert(it,"a",care("care2"))}
        val next=claim();val second=core.contactSnapshot(next,"复诊",4000)
        assertEquals("care2",second.wakeCare);assertTrue(core.editInner("a","care2","settle"))
        assertNull(core.conclude(next,"test",d,second){true})
        assertEquals(1,store.messages().count{it.text==d.text})
    }

}
