package app.lianxu.independent

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import org.junit.*
import org.junit.Assert.*
import com.google.gson.JsonObject
import java.io.ByteArrayOutputStream

/** Isolated synthetic DBs only. Does not use providers, user databases or model credentials. */
class RoleArchiveAndroidTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var store:Store;private lateinit var repo:ProcessingRepository;private lateinit var transfer:RoleArchiveRepository;private lateinit var dbName:String
    @Before fun setup()=runBlocking{dbName="archive-${System.nanoTime()}.db";store=Store(context,dbName);repo=ProcessingRepository(store);transfer=RoleArchiveRepository(store);store.add(listOf(Friend("a","Synthetic A","Adult test role"),Friend("b","Synthetic B","Unrelated role")),false)}
    @After fun cleanup(){Stickers.directory(store).deleteRecursively();store.close();context.deleteDatabase(dbName)}
    private fun pack(root:JsonObject):RoleArchive.Package=RoleArchive.read(ByteArrayOutputStream().also{RoleArchive.write(root,it)}.toByteArray().inputStream())
    @Test fun theaterArchiveOverwritesRecordScopeAndKeepsOtherStage():Unit=runBlocking{
        val theater=TheaterRepository(repo)
        theater.finish(theater.save("a",TheaterSettings()),"合写虚构学院")
        val a=theater.save("a",TheaterSettings())
        val b=theater.save("b",TheaterSettings())
        theater.begin(b.id,"过期草稿",null)
        val plan=transfer.preview(pack(transfer.export("a",true)),"b")
        transfer.commit(plan,true)
        assertEquals(a,theater.session("a"))
        assertNull(theater.session("b"))
        assertTrue(theater.turns(b.id).isEmpty())
        val memory=repo.memories("b").single()
        assertTrue(memory.manual && memory.evidence.isEmpty())
        assertEquals("【合写虚构番外】合写虚构学院",memory.text)
    }
    @Test fun legacyRecordsOverwriteClearsOnlyReplacedInnerHistory()=runBlocking {
        seed()
        val old=pack(transfer.export("a",true))
        val core=CompanionRepository(store)
        for(role in listOf("a","b")){
            val ledger=ChatLedger(store)
            val t=ledger.begin(role,"旧库外的新原话","test")
            val ref=core.sourceFor(t);assertTrue(ledger.finish(t.id,1,"收到"))
            val now=System.currentTimeMillis()
            repo.tx{db->InnerEvents.insert(db,role,InnerEvent("moment","seg",3,"moment",null,"set",null,null,"model",null,
                "新点滴",now,now,listOf(InnerEvidence(ref,RelationshipBackup.hash("旧库外的新原话")))))}
        }
        assertEquals(1,core.innerWorld("a").traces.size)
        val preview=transfer.preview(old,"a")
        assertTrue(core.editInner("a","moment","correct"))
        assertTrue(runCatching{transfer.commit(preview,true)}.isFailure)
        transfer.commit(transfer.preview(old,"a"),true)
        repo.read{db->assertEquals(0,android.database.DatabaseUtils.longForQuery(db,"SELECT COUNT(*) FROM inner_events WHERE role=?",arrayOf("a")).toInt())}
        assertTrue(core.innerWorld("a").traces.isEmpty());assertEquals(1,core.innerWorld("b").traces.size)
        assertNull(core.legacyInner("a"))
    }
    private suspend fun seed(){val ledger=ChatLedger(store);val t=ledger.begin("a","Synthetic preference: low sugar","unused-config");check(ledger.finish(t.id,1,"Synthetic reply"));val source=repo.sources("a").single()
        val m=StoredMemory("m1","a",MemoryCategory.PREFERENCE_BOUNDARY,"Synthetic low sugar",core=true,locked=true,about=MemoryAbout.USER,evidence=listOf(MemoryEvidence(source.source,"user",source.user.text,source.user.text,source.user.created,source.zone)))
        repo.tx{db->repo.saveMemory(db,m);repo.candidate(db,"a","m1",m,"Synthetic question","candidate1")
        }
    }
    private suspend fun seedPreferences(role: String): Map<String, String> {
        val opportunity = "op-$role"
        val preferences = mutableMapOf(LearningControls.key(role) to """{"habit":{"pinned":true}}""",
            ContactFailures.errorKey(opportunity) to "error-$role", ReplyDelay.WAIT_PREFIX+role to "waiting-$role:1")
        repo.tx { db ->
            db.execSQL("INSERT INTO companion_opportunities(id,role,revision,epoch,policy_version,not_before,expires_at,reason,state) VALUES(?,?,1,0,0,0,1,'fixture','cancelled')",
                arrayOf(opportunity, role))
            for (state in listOf("COMMITTED", "COMPLETED", "FAILED")) {
                val batch = "$role-$state"
                db.execSQL("INSERT INTO memory_batches(id,friend_id,json,state) VALUES(?,?,'{}',?)", arrayOf(batch, role, state))
                preferences["memory-dropped:$batch"] = "dropped-$batch"
            }
        }
        for ((key, value) in preferences) store.setPreference(key, value)
        return preferences
    }
    private suspend fun assertPreferences(expected: Map<String, String>, removed: Set<String> = emptySet()) {
        for ((key, value) in expected) {
            assertEquals(key, if (key in removed) "<absent>" else value, store.preference(key, "<absent>"))
        }
    }
    @Test fun legacyCursorRetiresOnlyEligibleHistoryOutsideTheRecentWindow()=runBlocking{
        val ledger=ChatLedger(store)
        val turns=(1..45).map{n->
            ledger.begin("a","turn $n","fixture").also{assertTrue(ledger.finish(it.id,it.attempt,"reply"))}
        }
        suspend fun importedCount(cursor:Long):Int {
            repo.tx{db->db.execSQL("INSERT OR REPLACE INTO memory_progress(friend_id,cursor) VALUES(?,?)",arrayOf<Any>("a",cursor))}
            val copy=transfer.commit(transfer.preview(pack(transfer.export("a",true)),null))
            return repo.recentSourceCount(copy)
        }
        assertEquals(45,importedCount(0L))
        assertEquals(42,importedCount(turns[2].userMessageId))
        assertEquals(40,importedCount(turns.last().userMessageId))
        val changes=SourceChanges(repo)
        changes.confirm(changes.preview("a",turns[1].userMessageId,"user","导出前编辑过",false))
        assertEquals(41,importedCount(turns.last().userMessageId))
        repo.tx{it.execSQL("INSERT INTO memory_retired VALUES(?,?,?,?)",arrayOf<Any>("a",turns.first().userMessageId,1,"fixture"))}
        assertEquals(44,importedCount(turns.last().userMessageId))
    }
    @Test fun importedCursorKeepsFortyHotRoundsAndSlidesWithoutACredential()=runBlocking {
        val ledger=ChatLedger(store)
        suspend fun exchange(role:String,text:String)=ledger.begin(role,text,"fixture").also{
            assertTrue(ledger.finish(it.id,it.attempt,"收到"))
        }
        val old=List(43){exchange("a","导入原话 ${it+1}")}
        repo.tx{db->
            db.execSQL("INSERT INTO memory_progress VALUES('a',?)",arrayOf(old.last().userMessageId))
            for(t in old.take(3))db.execSQL("INSERT INTO memory_retired VALUES('a',?,1,'fixture')",arrayOf(t.userMessageId))
        }
        val role=transfer.commit(transfer.preview(pack(transfer.export("a",true)),null))
        val original=repo.recentSources(role)
        assertEquals(40,original.size)
        assertEquals(original.last().source.turnId,repo.cursor(role))
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default)
        val noCall=object:TextChatClient{
            override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult =
                error("already summarized history must not call a model")
        }
        try{
            val engine=MemoryEngine(scope,repo,ModelAccess(ModelVault(context,dbName,store)),noCall,{})
            val first=exchange(role,"搬家后第一句")
            engine.afterChat(role)
            withTimeout(15000){while(repo.recentSourceCount(role)!=40)delay(30)}
            assertEquals(original.drop(1).map{it.source.turnId}+first.userMessageId,repo.recentSources(role).map{it.source.turnId})
            val second=exchange(role,"搬家后第二句")
            withTimeout(15000){
                while(!engine.catchUp(role).success)delay(30)
            }
            assertEquals(original.drop(2).map{it.source.turnId}+listOf(first.userMessageId,second.userMessageId),
                repo.recentSources(role).map{it.source.turnId})
            assertEquals(45,repo.sources(role).size)
            assertTrue(repo.memories(role).isEmpty())
            assertEquals(original.last().source.turnId,repo.cursor(role))
            assertEquals(2L,repo.read{db->android.database.DatabaseUtils.longForQuery(db,
                "SELECT count(*) FROM memory_retired WHERE friend_id=? AND batch_id='cursor-retired'",arrayOf(role))})
        }finally{scope.cancel()}
    }
    @Test fun retryOfAHotImportedSupersededSourceCreatesANewTurn()=runBlocking {
        val ledger=ChatLedger(store)
        val old=ledger.begin("a","搬家前曾说过","fixture")
        repo.tx{db->
            db.execSQL("UPDATE chat_turns SET state='SUPERSEDED' WHERE id=?",arrayOf(old.id))
            db.execSQL("INSERT INTO memory_progress VALUES('a',?)",arrayOf(old.userMessageId))
        }
        val role=transfer.commit(transfer.preview(pack(transfer.export("a",true)),null))
        val previous=ledger.all().single{it.friendId==role}
        assertEquals(previous.userMessageId,repo.cursor(role))
        assertEquals(1,repo.recentSourceCount(role))
        val fresh=requireNotNull(ledger.retry(previous.id,"fixture",allowEmptySuperseded=true,resendArchivedText=true))
        assertTrue(fresh.userMessageId>previous.userMessageId)
        assertNotEquals(previous.id,fresh.id)
        assertEquals(TurnState.SUPERSEDED,ledger.all().first{it.id==previous.id}.state)
    }
    @Test fun roundTripAddsIsolatedCopyWithSourcesAndMemory()=runBlocking{seed();val oldB=transfer.export("b",true);val source=repo.sources("a").single();val p=pack(transfer.export("a",true));val id=transfer.commit(transfer.preview(p,null))
        assertNotEquals("a",id);val copied=repo.memories(id).single();assertNotEquals("m1",copied.id);assertTrue(copied.locked);assertTrue(copied.core);assertEquals(id,copied.friendId);assertNotEquals(source.source.turnId,copied.evidence.single().source.turnId);assertTrue(repo.read{repo.sourceValid(it,copied.evidence.single().source)})
        assertEquals(1,repo.candidates(id).size);assertEquals(oldB,transfer.export("b",true));assertEquals(1,repo.memories("a").size)
    }
    @Test fun overwriteNeedsConfirmationAndPreservesUnrelatedRole()=runBlocking {
        seed()
        val other = seedPreferences("a")
        val target = seedPreferences("b")
        store.setPreference(ChatUnread.KEY_PREFIX+"b","42")
        val before = transfer.export("b",true)
        val plan = transfer.preview(pack(transfer.export("a",true)),"b")
        assertTrue(plan.impact.contains("覆盖"))
        assertTrue(runCatching{transfer.commit(plan)}.isFailure)
        assertEquals(before,transfer.export("b",true))
        assertPreferences(target)
        transfer.commit(plan,true)
        assertPreferences(target, target.keys)
        assertPreferences(other)
        assertEquals(store.messagesFor("b").maxOf{it.id}.toString(),store.preference(ChatUnread.KEY_PREFIX+"b",""))
        assertEquals(1,repo.memories("b").size);assertEquals(1,repo.memories("a").size)
    }
    @Test fun onlyCommittedRecordsOverwriteCollectsUnreferencedStickerFiles()=runBlocking {
        val records=pack(transfer.export("a",true))
        val roleOnly=pack(transfer.export("a",false))
        val db=store.writableDatabase
        val ledger=ChatLedger(store)
        fun favorite(caption:String):StickerEntry {
            assertTrue(Stickers.add(store,StickerFixtures.png("猫",caption,0xffeacdae.toInt()).inputStream()))
            return Stickers.list(db).first()
        }
        suspend fun send(id:String,entry:StickerEntry):Long {
            val turn=ledger.begin(id,"","fixture",sticker=StickerSnapshot(entry.hash,entry.label,entry.origin))
            assertTrue(ledger.finish(turn.id,turn.attempt,"收到"))
            return turn.userMessageId
        }
        val exclusive=favorite("仅目标角色")
        val shared=favorite("两人都用过")
        val library=favorite("保留收藏")
        val exclusiveMessage=send("b",exclusive)
        val sharedMessage=send("b",shared)
        val otherMessage=send("a",shared)
        Stickers.remove(store,setOf(exclusive.id,shared.id))
        fun assertTargetIntact() {
            assertEquals(exclusive.hash,Stickers.snapshot(db,exclusiveMessage)?.hash)
            assertEquals(shared.hash,Stickers.snapshot(db,sharedMessage)?.hash)
            assertTrue(Stickers.file(store,exclusive.hash).isFile)
        }
        transfer.commit(transfer.preview(roleOnly,"b"),true)
        assertTargetIntact()
        val overwrite=transfer.preview(records,"b")
        val failure=runCatching { transfer.commit(overwrite,true) { error("interrupt after clear") } }.exceptionOrNull()
        assertEquals("interrupt after clear",failure?.message)
        assertTargetIntact()

        transfer.commit(overwrite,true)
        assertNull(Stickers.snapshot(db,exclusiveMessage))
        assertNull(Stickers.snapshot(db,sharedMessage))
        assertFalse(Stickers.file(store,exclusive.hash).exists())
        assertEquals(shared.hash,Stickers.snapshot(db,otherMessage)?.hash)
        assertTrue(Stickers.file(store,shared.hash).isFile)
        assertEquals(listOf(library),Stickers.list(db))
        assertTrue(Stickers.file(store,library.hash).isFile)
    }
    @Test fun failedTransactionRestoresEverythingAfterPartialWrites()=runBlocking {
        seed()
        val other = seedPreferences("a")
        val target = seedPreferences("b")
        val before = transfer.export("b",true)
        val plan = transfer.preview(pack(transfer.export("a",true)),"b")
        var writes = 0
        val failure = runCatching { transfer.commit(plan,true) { if (++writes == 4) error("synthetic interruption") } }.exceptionOrNull()
        assertEquals("synthetic interruption", failure?.message)
        assertEquals(before,transfer.export("b",true));assertEquals(1,repo.memories("a").size)
        assertPreferences(target)
        assertPreferences(other)
        transfer.commit(plan,true)
        assertPreferences(target, target.keys)
        assertPreferences(other)
    }
    @Test fun stalePreviewRejectedWithoutOverwritingNewData()=runBlocking{seed();val plan=transfer.preview(pack(transfer.export("a",true)),"b");store.exchange(Friend("b","b","b"),"New synthetic message","New synthetic reply");val newer=transfer.export("b",true);assertTrue(runCatching{transfer.commit(plan,true)}.isFailure);assertEquals(newer,transfer.export("b",true))}
    @Test fun invalidSourceVersionAndSnapshotNeverHalfWrite()=runBlocking{seed();val before=store.friends();for(mode in 0..1){val r=transfer.export("a",true);val row=r["records"].asJsonObject["memory_current"].asJsonArray[0].asJsonObject;val j=JSONObject(row["json"].asString);val e=j.getJSONArray("evidence").getJSONObject(0);if(mode==0)e.put("version",999)else e.put("snapshot","not an original message");row.addProperty("json",j.toString());assertTrue(runCatching{transfer.preview(pack(r),null)}.isFailure)};assertEquals(before,store.friends())}
    @Test fun roleOnlyOverwritePreservesAllChatAndMemoryRecords()=runBlocking {
        seed()
        val target = seedPreferences("a")
        val other = seedPreferences("b")
        val before = transfer.export("a",true)["records"]
        val plan = transfer.preview(pack(transfer.export("b",false)),"a")
        transfer.commit(plan,true)
        assertEquals(before,transfer.export("a",true)["records"])
        assertPreferences(target, setOf("memory-dropped:a-FAILED"))
        assertPreferences(other)
    }
    @Test fun runningWorkBlocksExportAndOverwrite()=runBlocking{val p=pack(transfer.export("a",false));ChatLedger(store).begin("b","pending synthetic","unused");assertTrue(runCatching{transfer.export("b",true)}.isFailure);assertTrue(runCatching{transfer.preview(p,"b")}.isFailure)}
    @Test fun editedSourceHistoryAndInvalidMemoryRemainReadable()=runBlocking{seed();val source=repo.sources("a").single();val changes=SourceChanges(repo);changes.confirm(changes.preview("a",source.source.turnId,"user","Synthetic correction",false));val p=pack(transfer.export("a",true));val id=transfer.commit(transfer.preview(p,null));assertEquals(1,repo.memories(id).size);assertFalse(repo.memories(id).single().valid);assertTrue(repo.read{repo.usableMemories(it,id)}.isEmpty())}
    @Test fun deliveredLinchePackageParsesAndImportsWithoutSeededRecords()=runBlocking{
        val testContext=InstrumentationRegistry.getInstrumentation().context
        val p=testContext.assets.open("linche.lianxu.zip").use(RoleArchive::read);assertEquals("林澈",p.name);val id=transfer.commit(transfer.preview(p,null));assertTrue(repo.memories(id).isEmpty());assertTrue(repo.sources(id).isEmpty())
    }
    @Test fun noModelSettingsExportedOrChanged()=runBlocking{store.setPreference("model-secret-synthetic","NOT_A_REAL_SECRET");val p=pack(transfer.export("a",false));assertFalse(p.raw.contains("NOT_A_REAL_SECRET"));transfer.commit(transfer.preview(p,null));assertEquals("NOT_A_REAL_SECRET",store.preference("model-secret-synthetic",""))}
}
