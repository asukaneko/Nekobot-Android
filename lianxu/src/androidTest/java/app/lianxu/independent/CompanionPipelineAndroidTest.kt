package app.lianxu.independent

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.flow.first
import com.google.gson.Gson
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*

internal suspend fun stopRemindersThroughModel(core: CompanionRepository, ledger: ChatLedger, role: String, source: Long) {
    val request = "请别再提醒我这件事了"
    val turn = ledger.begin(role, request, "synthetic")
    for(item in core.queuedForRole(role).filter{it.source==source}){
        val args=JSONObject().put("action","cancel").put("id","R"+requireNotNull(item.number))
        assertEquals(true,AppointmentTool.run(ProcessingRepository(core.store),turn,args,core.clock(),{null}){true}["success"])
    }
    assertTrue(ledger.finish(turn.id,turn.attempt,"已取消待发提醒"))
}

/** All IDs, bodies, clocks and credentials are synthetic. No external request. */
class CompanionPipelineAndroidTest {
    @get:Rule val host = MockChatFixture()
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var store:Store
    private lateinit var core:CompanionRepository
    private lateinit var ledger:ChatLedger
    private lateinit var database:String
    // 和聊天记录同一个钟：原话按真实时间落库，固定的假时间会让关系主动联系误以为好久没聊而抢先发出。
    private var now=System.currentTimeMillis()
    private val gson=Gson()
    private val config=ModelConfig("synthetic-companion","合成测试","custom","https://example.invalid/v1","synthetic",128000,2048)
    @Before fun setup()=runBlocking{
        database="companion-phase1-${System.nanoTime()}.db";store=Store(context,database);core=CompanionRepository(store){now};ledger=ChatLedger(store)
        store.add(listOf(Friend("a","合成角色甲","合成设定"),Friend("b","合成角色乙","合成设定")),false)
        store.savePreference(QuietHours.KEY,QuietHours(enabled=false).encode())
        core.setPolicy("a",true,CompanionRuntime.owner)
    }
    @After fun close(){store.close();context.deleteDatabase(database)}
    private suspend fun event(text:String,role:String="a",reconsider:Boolean=false,relation:String="none",reply:String="合成回复"):ChatTurn {
        core.beginInput(role)
        val t=ledger.begin(role,text,config.id)
        now=maxOf(now,store.readableDatabase.rawQuery("SELECT created FROM messages WHERE id=?",arrayOf(t.userMessageId.toString())).use{it.moveToFirst();it.getLong(0)})
        val p=ExperienceProposal(quote=text,memory=text,emotion="happy",valence=1,relationship=relation,reconsider=if(reconsider)Reconsideration("合成事件结束后关心",now+900_000,now+7_200_000)else null)
        val s=core.snapshot(role);assertTrue(core.accept(t,p,s){true});assertTrue(core.accept(t,p,s){true})
        val after=core.snapshot(role)
        assertTrue(ledger.finishWithMemory(t.id,t.attempt,reply,expectedStamp=ledger.context(t.id).stamp,onCompleted={core.finish(it,t,after,p)}){core.current(store.readableDatabase,after)})
        // Model accounting no longer schedules contacts. Exercise a migrated, source-bound reminder.
        if(reconsider && after.policy=="enabled")ProcessingRepository(store).tx{db->
            val old=requireNotNull(p.reconsider)
            val id=ContactSchedule.add(db,role,"remind",old.notBefore,old.reason,ContactSchedule.allocate(db,role))
            db.execSQL("UPDATE companion_opportunities SET source_id=?,revision=?,expires_at=? WHERE id=?",arrayOf<Any>(t.userMessageId,1,old.expiresAt,id))
        }
        return t
    }
    @Test fun withdrawalChecksCurrentEvidenceAndInvalidatesDependentCandidates():Unit=runBlocking{
        val t=event("合成不再使用的事实")
        val repo=ProcessingRepository(store);val source=repo.sources("a").single()
        val original=StoredMemory("historical-private","a",MemoryCategory.EXPERIENCE_MEMORY,"合成不再使用的事实",about=MemoryAbout.USER,
            evidence=listOf(MemoryEvidence(source.source,"user",source.user.text,source.user.text,source.user.created,source.zone)))
        repo.tx{repo.saveMemory(it,original)}
        repo.manualSave("a",MemoryEditTarget(original),original.text,original.category,false,true,MemoryAbout.USER)
        val manual=repo.memories("a").single();assertTrue(manual.evidence.isEmpty())
        repo.tx{repo.candidate(it,"a",manual.id,original,"合成人工历史候选","old-candidate")}
        core.forget("a",t.userMessageId)
        assertEquals(manual,repo.memories("a").single())
        assertFalse(repo.candidates("a").single().valid)
        assertTrue(runCatching{repo.resolveCandidate("a","old-candidate",true,repo.memories("a").single().version)}.isFailure)
        assertTrue(repo.read{repo.usableMemories(it,"a").any{m->m.id==manual.id}})
        assertTrue(store.messages().any{it.text==original.text})
    }
    private suspend fun workerScenario(block:suspend(CompanionOpportunity,ModelVault)->Unit){
        event("合成Worker恢复与调度",reconsider=true);now+=900_000
        val o=core.queued().single()
        val oldDb=AppServices.databaseName;val oldNamespace=AppServices.vaultNamespace;val oldClient=AppServices.createTextClient;val oldClock=AppServices.companionClock
        val vault=ModelVault(context,"synthetic-worker-continuity-${System.nanoTime()}",store)
        try{
            vault.save(config,"synthetic-only");vault.setPurpose(ModelPurpose.CHAT,config.id)
            AppServices.databaseName=database;AppServices.vaultNamespace=vault.statusNamespace;AppServices.companionClock={now}
            AppServices.createTextClient={object:TextChatClient{override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult=error("Unexpected synthetic model call")}}
            block(o,vault)
        }finally{
            CompanionScheduler.cancel(context,"a").result.get()
            AppServices.databaseName=oldDb;AppServices.vaultNamespace=oldNamespace;AppServices.createTextClient=oldClient;AppServices.companionClock=oldClock;vault.delete(config.id)
        }
    }

    private suspend fun runWorker(id: String) {
        val manager = WorkManager.getInstance(context)
        val request = OneTimeWorkRequestBuilder<CompanionWorker>()
            .setInputData(Data.Builder().putString("opportunity", id).build())
            .addTag(ContactWake.roleTag("a"))
            .build()
        manager.enqueue(request).result.get()
        val result = withTimeout(30_000L) { manager.getWorkInfoByIdFlow(request.id).first { it?.state?.isFinished == true } }
        assertEquals(WorkInfo.State.SUCCEEDED, result?.state)
    }
    private fun opportunityState(id:String)=store.readableDatabase.rawQuery("SELECT state FROM companion_opportunities WHERE id=?",arrayOf(id)).use{it.moveToFirst();it.getString(0)}
    @Test fun laterWorkerKeepsIndependentTurnsAfterForget():Unit=runBlocking{
        val allowed=event("仍可使用的合成话题哨兵").let{initial->ledger.all().single{it.id==initial.id}}
        val forgotten=event("已经忘记的合成秘密哨兵",reply="忘记前对秘密的合成回复哨兵").let{initial->ledger.all().single{it.id==initial.id}}
        val derivative=event("仍可独立使用的合成后续事实",reply="下次可以接着聊这个话题").let{initial->ledger.all().single{it.id==initial.id}}
        for(turn in listOf(allowed,forgotten,derivative))assertNotNull("检查实际持久化后的助手消息",turn.assistantMessageId)
        event("另一个角色的合成私话哨兵",role="b")
        assertEquals(0,android.database.DatabaseUtils.queryNumEntries(store.readableDatabase,"companion_uses").toInt())
        store.writableDatabase.execSQL("INSERT INTO companion_uses VALUES(?,?,?,?)",arrayOf<Any>("a",derivative.userMessageId,forgotten.userMessageId,1))
        core.forget("a",forgotten.userMessageId)
        assertTrue("独立的用户事实仍有效",core.snapshot("a","仍可独立使用的合成后续事实").prompt.contains("仍可独立使用的合成后续事实"))
        val history=core.contactHistory("a")
        assertTrue(history.any{it.id==allowed.userMessageId})
        assertFalse(history.any{it.id in setOf(forgotten.userMessageId,forgotten.assistantMessageId)})
        assertTrue(history.any{it.id==derivative.assistantMessageId})
        workerScenario{o,_->
            var calls=0
            AppServices.createTextClient={object:TextChatClient{override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult{
                calls++;val text=request.messages.joinToString("\n"){it.content}
                assertTrue("仍可使用的合成话题哨兵" in text)
                assertTrue("合成Worker恢复与调度" in text)
                for(blocked in listOf("已经忘记的合成秘密哨兵","忘记前对秘密的合成回复哨兵","另一个角色的合成私话哨兵"))assertFalse("不得重新提供：$blocked",blocked in text)
                return TextChatResult.Success("""{"action":"silent","reason":"合成检查后不打扰"}""")
            }}}
            runWorker(o.id);assertEquals(1,calls);assertEquals("silent",opportunityState(o.id))
        }
        val raw=store.messages()
        for(turn in listOf(allowed,forgotten,derivative)){
            assertTrue(raw.any{it.id==turn.userMessageId});assertTrue(raw.any{it.id==turn.assistantMessageId})
        }
        assertTrue(raw.any{it.text=="已经忘记的合成秘密哨兵"})
    }
}
