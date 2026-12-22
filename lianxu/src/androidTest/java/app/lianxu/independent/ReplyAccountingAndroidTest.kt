package app.lianxu.independent

import androidx.test.platform.app.InstrumentationRegistry
import com.google.gson.JsonParser
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*

/** Isolated SQLite + fake transport. Never opens the user's database or calls a provider. */
class ReplyAccountingAndroidTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var name:String
    private lateinit var store:Store
    private lateinit var repo:ProcessingRepository
    private lateinit var core:CompanionRepository
    private lateinit var vault:ModelVault
    @Before fun setup()=runBlocking {
        name="batch-review-${System.nanoTime()}";store=Store(context,"$name.db");repo=ProcessingRepository(store);core=CompanionRepository(store)
        store.add(listOf(Friend("a","合成甲","角色设定"),Friend("b","合成乙","角色设定")),false)
        vault=ModelVault(context,name);vault.save(ModelConfig("fake","合成模型","custom","https://example.invalid","fake",128000,4096),"synthetic-only");vault.setPurpose(ModelPurpose.CHAT,"fake")
    }
    @After fun close(){vault.list().forEach{vault.delete(it.id)};store.close();context.deleteDatabase("$name.db")}
    @Test fun contactGuideExampleSchedulesTheSameInstantOnAndroid():Unit=runBlocking {
        core.setPolicy("a",true,CompanionRuntime.owner)
        val now=java.time.Instant.parse("2026-11-13T10:00:00Z").toEpochMilli()
        val zone=java.time.ZoneId.of("Asia/Shanghai")
        val turn=ChatLedger(store).begin("a","明天 18:00 再聊","fake")
        val args=org.json.JSONObject("""{"action":"set","when":"1天后","content":"见面"}""")
        assertEquals("R1",AppointmentTool.run(repo,turn,args,now,{null}){true}["id"])
        assertEquals(now+86400000,core.queued().single().notBefore)
    }
    private suspend fun closed(role:String="a",text:String="合成用户原话",spoken:String="确实显示的正文"):ChatTurn {
        val ledger=ChatLedger(store);val t=ledger.begin(role,text,"fake")
        assertTrue(ledger.finish(t.id,t.attempt,spoken));return ledger.all().single{it.id==t.id}
    }
    private fun processor(reply:suspend(TextChatRequest)->TextChatResult)=ReplyAccounting(store,ModelAccess(vault),object:TextChatClient{
        override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest)=reply(request)
    })
    @Test fun explicitReviewSelectionOverridesChatAndInvalidatesFallback()=runBlocking {
        val access=ModelAccess(vault)
        val original=requireNotNull(access.reviewCredential())
        assertEquals("fake",original.config.id);assertTrue(access.reviewCurrent(original.stamp))
        vault.save(original.config.copy(id="review-only",name="回顾模型"),"synthetic-only")
        vault.setPurpose(ModelPurpose.REVIEW,"review-only")
        val explicit=requireNotNull(access.reviewCredential())
        assertEquals("review-only",explicit.config.id);assertFalse(access.reviewCurrent(original.stamp))
        assertEquals("fake",vault.purposeId(ModelPurpose.CHAT))
        vault.setPurpose(ModelPurpose.REVIEW,"")
        assertFalse(access.reviewCurrent(explicit.stamp));assertEquals("fake",access.reviewCredential()?.config?.id)
    }

    @Test fun factOnlyReviewHeatFollowsTheValidMessageAcrossEditsWithdrawalAndForgetting()=runBlocking {
        repo.saveMemoryRules(MemoryRules(reviewRounds=1))
        suspend fun review(turn:ChatTurn,phase:String,id:String,content:String){
            val source=1
            val quote=store.message(turn.userMessageId)!!.text
            val response="""{"records":[{"source":$source,"record":{"备注":"附注","learning":{"phase":"$phase","id":"$id","kind":"interest","scope":"读书","content":"$content","basis":"confirm","quote":"$quote","evidence":[{"source":$source,"layer":"fact"}]}}}]}"""
            assertTrue(processor{TextChatResult.Success(response)}.reviewNow("a"))
        }
        review(closed(text="想看这本书"),"propose","","偶尔一起读")
        val original=core.learningRecords("a").single().state
        for(mode in listOf("edit","retract","forget")){
            val turn=closed(text="今天又聊到了这本书")
            review(turn,"revise",original.id,"想继续一起读")
            val revised=core.learningRecords("a").single().state
            assertEquals(60.0,revised.temperature.anchor,.1);assertEquals(28,revised.temperature.days)
            when(mode){
                "forget"->core.forget("a",turn.userMessageId)
                else->SourceChanges(repo).run{confirm(preview("a",turn.userMessageId,"user","聊的是另外一本",mode=="retract"))}
            }
            val restored=core.learningRecords("a").single().state
            assertEquals(original.content,restored.content);assertEquals(original.temperature,restored.temperature)
        }
    }

    @Test fun wakeIncludesConfirmedLearningAndRejectsRevokedEvidence():Unit=runBlocking {
        suspend fun learn(input:String,instant:String,phase:String,id:String,basis:String) {
            val turn=closed(text=input)
            repo.tx{db->
                db.execSQL("UPDATE messages SET created=? WHERE id=?",arrayOf<Any>(java.time.Instant.parse(instant).toEpochMilli(),turn.userMessageId))
                db.execSQL("UPDATE chat_turns SET source_zone='Asia/Shanghai' WHERE id=?",arrayOf(turn.id))
            }
            val json="""{"records":[{"source":1,"record":{"learning":{"phase":"$phase","id":"$id","kind":"interest","scope":"读书","content":"喜欢科幻小说","basis":"$basis","quote":"科幻"}}}],"events":[]}"""
            assertTrue(processor{TextChatResult.Success(json)}.reviewNow("a"))
        }
        val o=CompanionOpportunity("wake","a",0,1,0,0,0,Long.MAX_VALUE,"","queued",0,"wake")
        val zone=java.time.ZoneId.of("Asia/Shanghai")
        val midnight=java.time.LocalDate.now(zone).atStartOfDay(zone).toInstant()
        learn("喜欢科幻",midnight.minusSeconds(300).toString(),"propose","","observe")
        val first=core.learningRecords("a").single().state
        assertEquals("观察中",first.evidenceLabel);assertTrue(core.contactSnapshot(o,"读书",4000).learning.isEmpty())
        learn("还是喜欢科幻",midnight.plusSeconds(300).toString(),"revise",first.id,"confirm")
        val ready=core.contactSnapshot(o,"读书",4000)
        assertEquals(first.id,ready.learning.single().id);assertTrue(first.id in ready.proactivePrompt)
        assertTrue(core.current(ready));assertTrue(core.contactSnapshot(o.copy(kind="remind"),"读书",4000).learning.any{it.id==first.id})
        core.forget("a",ready.learning.single().source.turnId)
        assertFalse(core.current(ready));assertTrue(core.contactSnapshot(o,"读书",4000).learning.isEmpty())
    }
    @Test fun noteOnlyReviewKeepsTheRelationshipEventAcceptedDuringChat()=runBlocking {
        repo.saveMemoryRules(MemoryRules(reviewRounds=1))
        val ledger=ChatLedger(store)
        val turn=ledger.begin("a","谢谢你陪我看电影","fake")
        val source=core.sourceFor(turn)
        val event=RelationInputContract.reviewEvent(JsonParser.parseString("""{"P":"轻"}""").asJsonObject,source)
        val accepted=requireNotNull(RelationInputContract.parse(event,source,System.currentTimeMillis(),0,emptyList()))
        assertTrue(core.accept(turn,ExperienceProposal(relationInput=accepted),core.snapshot("a")){true})
        assertTrue(ledger.finish(turn.id,turn.attempt,"我也很开心"))
        val response=atmosphere("谢谢你陪我看电影","下次也想一起看")
        assertTrue(processor{TextChatResult.Success(response)}.reviewNow("a"))
        assertEquals(.3,core.relationship("a").inputs.single{it.source==source}.p!!,0.0)
        assertEquals("下次也想一起看",core.innerWorld("a").atmosphere!!.line)
    }
    private fun atmosphere(quote:String,line:String)="""{"records":[{"source":1,"record":null}],"events":[{"kind":"atmosphere","op":"set","tone":"CALM","line":"$line","evidence":[{"source":1,"quote":"$quote"}]}]}"""
    @Test fun committedAtmosphereFollowsSourceEditsWithdrawalAndPermission()=runBlocking {
        for(mode in listOf("edit","retract","forget","dispute")){
            val turn=closed(text="我们明天去看电影")
            val note="我还期待这场电影$mode"
            assertTrue(processor{TextChatResult.Success(atmosphere("去看电影",note))}.reviewNow("a"))
            val event=requireNotNull(core.innerWorld("a").atmosphere)
            assertEquals(note,event.line);assertNull(core.innerWorld("b").atmosphere)
            when(mode){
                "forget"->core.forget("a",turn.userMessageId)
                "dispute"->assertTrue(core.editInner("a",event.id,"correct"))
                else->SourceChanges(repo).run{confirm(preview("a",turn.userMessageId,"user","计划变了",mode=="retract"))}
            }
            assertNull(core.innerWorld("a").atmosphere)
        }
    }
    @Test fun proactiveReferencesAreReadOnlyAndIncludeCoreMemories():Unit=runBlocking {
        val coreMemory=repo.manualSave("a",null,"合成核心复诊安排",MemoryCategory.STATE_FACT,true,true,MemoryAbout.USER)
        val normal=repo.manualSave("a",null,"复诊记得带医保卡",MemoryCategory.STATE_FACT,false,true,MemoryAbout.USER)
        repo.tx{db->
            db.delete("memory_recall_state",null,null)
            db.delete("preferences","key=?",arrayOf("memory-core-set:a"))
            db.delete("candidate_injections",null,null)
        }
        val refs=repo.read{db->repo.proactiveReferences(db,"a","复诊",emptyMap(),System.currentTimeMillis(),null)}
        assertTrue(refs.any{it.memoryId==coreMemory.id})
        assertTrue(refs.any{it.memoryId==normal.id})
        repo.read{db->
            assertEquals(0L,android.database.DatabaseUtils.longForQuery(db,"SELECT COUNT(*) FROM memory_recall_state",null))
            assertEquals(0L,android.database.DatabaseUtils.longForQuery(db,"SELECT COUNT(*) FROM preferences WHERE key=?",arrayOf("memory-core-set:a")))
            assertEquals(0L,android.database.DatabaseUtils.longForQuery(db,"SELECT COUNT(*) FROM candidate_injections",null))
        }
    }
    @Test fun proactiveSnapshotConsistencyTracksRulesHistoryTopicsAndAtmosphere():Unit=runBlocking {
        repo.saveMemoryRules(MemoryRules())
        val turn=closed(text="合成复诊安排")
        repo.tx{db->
            db.execSQL("INSERT INTO companion_opportunities(id,role,source_id,revision,epoch,policy_version,not_before,expires_at,reason,state) VALUES('daily:probe','a',NULL,0,0,0,0,0,'已发话题','send')")
            val mid=db.insertOrThrow("messages",null,android.content.ContentValues().apply{put("friend_id","a");put("body","最近发出的主动话题");put("mine",0);put("created",System.currentTimeMillis())})
            db.execSQL("INSERT INTO companion_receipts(message_id,role,opportunity_id,delivery) VALUES(?,?,?,'ready')",arrayOf<Any>(mid,"a","daily:probe"))
        }
        assertTrue(processor{TextChatResult.Success(atmosphere("合成复诊安排","有点惦记明天的复诊"))}.reviewNow("a"))
        val o=CompanionOpportunity("followup","a",0,1,0,0,0,Long.MAX_VALUE,"接着上次的话聊聊","running",1,"followup")
        val snap=core.contactSnapshot(o,"复诊",4000)
        assertTrue(snap.historySources.any{it.turnId==turn.userMessageId})
        assertTrue(snap.recentTopics!!.contains("最近发出的主动话题"))
        assertTrue(snap.proactivePrompt.contains("有点惦记明天的复诊"))
        assertTrue(core.current(snap))
        repo.saveMemoryRules(MemoryRules(recentRounds=41))
        assertFalse(core.current(snap))
        val snap2=core.contactSnapshot(o,"复诊",4000)
        assertTrue(core.current(snap2))
        repo.tx{db->db.execSQL("UPDATE messages SET body='最近话题已被改写' WHERE friend_id='a' AND body='最近发出的主动话题'")}
        assertFalse(core.current(snap2))
        val snap3=core.contactSnapshot(o,"复诊",4000)
        assertTrue(core.current(snap3))
        val event=requireNotNull(core.innerWorld("a").atmosphere)
        assertTrue(core.editInner("a",event.id,"correct"))
        assertFalse(core.current(snap3))
        val snap4=core.contactSnapshot(o,"复诊",4000)
        assertTrue(core.current(snap4))
        SourceChanges(repo).run{confirm(preview("a",turn.userMessageId,"user","复诊安排改了",false))}
        assertFalse(core.current(snap4))
    }
}
