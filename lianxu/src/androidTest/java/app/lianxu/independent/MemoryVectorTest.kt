package app.lianxu.independent

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*

class MemoryVectorTest {
    private val c get()=InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var store:Store;private lateinit var repo:ProcessingRepository;private lateinit var vault:ModelVault;private lateinit var name:String
    private val config=ModelConfig("embedding","Synthetic embedding","custom","https://example.invalid/v1","mock",64000,2048)
    @Before fun setup()=runBlocking{
        name="vectors-${System.nanoTime()}.db";store=Store(c,name);repo=ProcessingRepository(store);store.add(listOf(Friend("a","A","Synthetic"),Friend("b","B","Synthetic")),false)
        vault=ModelVault(c,"vectors-${System.nanoTime()}");vault.save(config,"synthetic-only")
    }
    @After fun close(){vault.list().forEach{vault.delete(it.id)};store.close();c.deleteDatabase(name)}
    private suspend fun memory(text:String="garden",friend:String="a")=repo.manualSave(friend,null,text,MemoryCategory.STATE_FACT,false,true,MemoryAbout.USER)
    private class Fake:MemoryEmbeddingClient {
        val requests=mutableListOf<List<String>>()
        var action:suspend(List<String>)->List<DoubleArray> = {rows->rows.map{doubleArrayOf(1.0,0.0)}}
        override suspend fun embed(credential:ModelCredential,texts:List<String>,timeout:Int):List<DoubleArray>{requests+=texts;return action(texts)}
    }
    @Test fun backgroundBailianV4IndexesAllTwentyOneMemories()=runBlocking{
        vault.save(config.copy(providerId="bailian-cn",baseUrl="https://dashscope.aliyuncs.com/compatible-mode/v1",modelId="text-embedding-v4"),"synthetic-only")
        repeat(21){memory("garden $it")};vault.setPurpose(ModelPurpose.EMBEDDING,config.id)
        val fake=Fake();MemoryVectorIndex(repo,ModelAccess(vault),fake).index("a")
        assertEquals(listOf(10,10,1),fake.requests.map{it.size})
    }
    @Test fun upgrading21RetiresBothHistoryTablesAndPreservesCurrentData() = runBlocking {
        val kept = memory("升级前保存的记忆")
        val turn = ChatLedger(store).begin("a", "升级前的原话", "synthetic")
        val db = store.writableDatabase
        db.execSQL("CREATE TABLE memory_history(memory_id TEXT NOT NULL,version INTEGER NOT NULL,json TEXT NOT NULL,PRIMARY KEY(memory_id,version))")
        db.execSQL("CREATE TABLE message_history(message_id INTEGER NOT NULL,revision INTEGER NOT NULL,body TEXT NOT NULL,deleted INTEGER NOT NULL,PRIMARY KEY(message_id,revision))")
        db.execSQL("INSERT INTO memory_history VALUES(?,1,'{}')", arrayOf(kept.id))
        db.execSQL("INSERT INTO message_history VALUES(?,1,'旧版本',0)", arrayOf(turn.userMessageId))
        for (table in listOf("message_stickers", "sticker_library", "sticker_assets")) db.execSQL("DROP TABLE $table")
        db.execSQL("DROP TABLE memory_vectors")
        db.execSQL("INSERT INTO preferences VALUES('memory-vectors-v1:a','old cache')")
        db.version = 21
        store.close()
        store = Store(c, name)
        repo = ProcessingRepository(store)
        val upgraded = store.readableDatabase
        assertEquals(24, upgraded.version)
        val tables = upgraded.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { rows ->
            buildSet { while (rows.moveToNext()) add(rows.getString(0)) }
        }
        assertFalse("memory_history" in tables)
        assertFalse("message_history" in tables)
        assertTrue(tables.containsAll(listOf("memory_vectors", "sticker_assets", "sticker_library", "message_stickers")))
        assertEquals(kept.id, repo.memories("a").single().id)
        assertEquals("升级前的原话", store.messagesFor("a").single { it.id == turn.userMessageId }.text)
        assertEquals("", store.preference("memory-vectors-v1:a", ""))
    }

    @Test fun upgrading22DropsOnlyRebuildableVectorRows()=runBlocking {
        val m=memory()
        val db=store.writableDatabase
        for (table in listOf("message_stickers", "sticker_library", "sticker_assets")) db.execSQL("DROP TABLE $table")
        db.execSQL("DROP TABLE memory_vectors")
        db.execSQL("INSERT INTO preferences VALUES(?,?)",arrayOf("memory-vectors-v1:a","x".repeat(3*1024*1024)))
        db.execSQL("INSERT INTO preferences VALUES('retained-setting','kept')")
        db.version=22;store.close()
        store=Store(c,name);repo=ProcessingRepository(store)
        assertEquals(25,store.readableDatabase.version)
        assertEquals("kept",store.preference("retained-setting",""))
        assertEquals("",store.preference("memory-vectors-v1:a",""))
        assertEquals(m.id,repo.memories("a").single().id)
        assertTrue(MemoryVectorStore.fingerprints(store.readableDatabase,"a","model").isEmpty())
    }
    @Test fun threeHundredTwentyEmbeddingsRemainSearchableAcrossCursorWindows()=runBlocking {
        repo.tx{db->repeat(320){n->repo.saveMemory(db,StoredMemory("row-$n","a",MemoryCategory.STATE_FACT,"garden $n",manual=true,about=MemoryAbout.USER))}}
        vault.setPurpose(ModelPurpose.EMBEDDING,config.id)
        val fake=Fake().apply{action={rows->rows.map{DoubleArray(1024){(it+1)/1025.0}}}}
        val index=MemoryVectorIndex(repo,ModelAccess(vault),fake)
        repeat(10){index.index("a")}
        assertEquals(320,MemoryVectorStore.fingerprints(store.readableDatabase,"a",ModelAccess(vault).credential(ModelPurpose.EMBEDDING)!!.stamp).size)
        assertEquals(320,index.scores("a","query").size)
    }
    @Test fun oversizedDocumentDoesNotBlockShortDocuments()=runBlocking {
        vault.save(config.copy(providerId="qianfan",baseUrl="https://qianfan.baidubce.com/v2",modelId="embedding-v1"),"synthetic-only")
        vault.setPurpose(ModelPurpose.EMBEDDING,config.id)
        repeat(35){memory("中".repeat(1100)+it)}
        val short=memory("short garden");val fake=Fake();val index=MemoryVectorIndex(repo,ModelAccess(vault),fake)
        index.index("a")
        assertEquals(listOf("short garden"),fake.requests.flatten().map{it.trim()})
        val facts=repo.memories("a").map{SemanticFact(it.id,it)}
        assertEquals(setOf(short.id),index.semanticVectors("a",facts,ModelAccess(vault).credential(ModelPurpose.EMBEDDING)!!){true}.keys)
        assertEquals(1,fake.requests.size)
    }
    @Test fun unconfiguredVectorPurposeNeverCallsBackend()=runBlocking{
        memory();val fake=Fake();val index=MemoryVectorIndex(repo,ModelAccess(vault),fake)
        index.index("a");assertTrue(index.scores("a","garden").isEmpty());assertTrue(fake.requests.isEmpty())
    }
    @Test fun backgroundDocumentsAreBoundedAndForegroundOnlyEmbedsOneQuery()=runBlocking{
        repeat(40){memory("garden $it")};vault.setPurpose(ModelPurpose.EMBEDDING,config.id);val fake=Fake();val index=MemoryVectorIndex(repo,ModelAccess(vault),fake)
        index.index("a");assertEquals(listOf(32),fake.requests.map{it.size});val scores=index.scores("a","query")
        assertEquals(32,scores.size);assertEquals(listOf("query"),fake.requests.last());assertEquals(2,fake.requests.size)
        index.index("a");assertEquals(8,fake.requests.last().size);assertEquals(40,index.scores("a","query").size)
    }
    @Test fun editedDeletedExpiredAndCrossRoleRecordsCannotUseStaleVectors()=runBlocking{
        val a=memory();val b=memory(friend="b");vault.setPurpose(ModelPurpose.EMBEDDING,config.id);val fake=Fake();val index=MemoryVectorIndex(repo,ModelAccess(vault),fake)
        index.index("a");index.index("b");assertEquals(setOf("${a.id}@1"),index.scores("a","query").keys)
        assertEquals(setOf("${b.id}@1"),index.scores("b","query").keys)
        repo.manualSave("a",MemoryEditTarget(a),"changed",a.category,false,true,MemoryAbout.USER)
        val before=fake.requests.size;assertTrue(index.scores("a","query").isEmpty());assertEquals(before,fake.requests.size)
        index.index("a");val current=repo.memories("a").single();repo.tx{repo.saveMemory(it,current.copy(version=current.version+1,expiresAt=1))}
        assertTrue(index.scores("a","query").isEmpty());assertTrue(repo.references("a","changed",99).valid.isEmpty())
    }
    @Test fun sourceInvalidationRejectsCachedEmbeddingBeforeAnyQueryCall()=runBlocking{
        val l=ChatLedger(store);val t=l.begin("a","garden",config.id);l.finish(t.id,1,"reply");val source=repo.sources("a").single()
        repo.tx{repo.saveMemory(it,StoredMemory("auto","a",MemoryCategory.STATE_FACT,"garden",about=MemoryAbout.USER,evidence=listOf(MemoryEvidence(source.source,"user","garden","garden",source.user.created,source.zone))))}
        vault.setPurpose(ModelPurpose.EMBEDDING,config.id);val fake=Fake();val index=MemoryVectorIndex(repo,ModelAccess(vault),fake);index.index("a")
        val changes=SourceChanges(repo);changes.confirm(changes.preview("a",source.source.turnId,"user","",true))
        val count=fake.requests.size;assertTrue(index.scores("a","query").isEmpty());assertEquals(count,fake.requests.size)
    }
    @Test fun changedSelectionInvalidatesCacheWithoutSendingDocumentsToFallback()=runBlocking{
        memory();vault.setPurpose(ModelPurpose.EMBEDDING,config.id);val fake=Fake();val index=MemoryVectorIndex(repo,ModelAccess(vault),fake);index.index("a")
        vault.save(config,"changed-synthetic-key");val count=fake.requests.size
        assertTrue(index.scores("a","query").isEmpty());assertEquals(count,fake.requests.size)
        vault.setPurpose(ModelPurpose.EMBEDDING,"");index.index("a");assertEquals(count,fake.requests.size)
    }
    @Test fun malformedBackendOrTimeoutLeavesMemoryAndKeywordRecallIntact()=runBlocking{
        val m=memory();vault.setPurpose(ModelPurpose.EMBEDDING,config.id);val fake=Fake();val index=MemoryVectorIndex(repo,ModelAccess(vault),fake)
        fake.action={listOf(doubleArrayOf(0.0,0.0))};index.index("a");assertTrue(index.scores("a","query").isEmpty());assertEquals(m,repo.memories("a").single())
        fake.action={rows->rows.map{doubleArrayOf(1.0,0.0)}};index.index("a")
        fake.action={delay(2500);listOf(doubleArrayOf(1.0,0.0))};assertTrue(index.scores("a","query").isEmpty())
        assertTrue(repo.references("a","garden",99).valid.any{it.memoryId==m.id})
    }
    @Test fun cachedForegroundDoesNotWaitForDocumentIndexMutex()=runBlocking{
        memory("old garden");vault.setPurpose(ModelPurpose.EMBEDDING,config.id);val fake=Fake();val index=MemoryVectorIndex(repo,ModelAccess(vault),fake);index.index("a")
        memory("new garden");val started=CompletableDeferred<Unit>();val release=CompletableDeferred<Unit>()
        fake.action={texts->if(texts.any{it.startsWith("new garden")}){started.complete(Unit);release.await()};texts.map{doubleArrayOf(1.0,0.0)}}
        val job=launch(Dispatchers.IO){index.index("a")};try{withTimeout(2000){started.await()};assertEquals(1,withTimeout(1000){index.scores("a","query")}.size)}finally{release.complete(Unit);job.join()}
    }
    @Test fun lateIndexResultAfterCorrectionCannotBecomeCurrentCache()=runBlocking{
        val old=memory("old-coffee-sentinel");vault.setPurpose(ModelPurpose.EMBEDDING,config.id)
        val started=CompletableDeferred<Unit>();val release=CompletableDeferred<Unit>();val fake=Fake()
        fake.action={texts->started.complete(Unit);release.await();texts.map{doubleArrayOf(1.0,0.0)}}
        val index=MemoryVectorIndex(repo,ModelAccess(vault),fake);val job=launch(Dispatchers.IO){index.index("a")}
        try{withTimeout(2000){started.await()};repo.manualSave("a",MemoryEditTarget(old),"current-tea",old.category,false,true,MemoryAbout.USER)}finally{release.complete(Unit);job.join()}
        val calls=fake.requests.size;assertTrue(index.scores("a","query").isEmpty());assertEquals(calls,fake.requests.size)
        assertEquals("current-tea",repo.memories("a").single().text)
    }
    @Test fun correctionInvalidatesDerivedFactsButPreservesUnrelatedGraphAndHistory()=runBlocking{
        suspend fun source(input:String):SourceDialogue{val l=ChatLedger(store);val t=l.begin("a",input,config.id);assertTrue(l.finish(t.id,t.attempt,"synthetic reply"));return repo.sources("a").last()}
        val old=source("old-coffee-sentinel original evidence");val fresh=source("unrelated garden original evidence")
        fun fact(id:String,text:String,s:SourceDialogue)=StoredMemory(id,"a",MemoryCategory.STATE_FACT,text,evidence=listOf(MemoryEvidence(s.source,"user",s.user.text,s.user.text,s.user.created,s.zone)),about=MemoryAbout.USER,tags=listOf("query"))
        val a=fact("old","old-coffee-sentinel",old);val derived=fact("derived","derived-old-coffee-sentinel",old)
        val u=fact("unrelated","unrelated garden",fresh);val v=fact("unrelated-two","unrelated walk",fresh)
        fun edge(s:StoredMemory,t:StoredMemory)=JSONObject().put("character","a").put("source",s.id).put("source_version",s.version).put("target",t.id).put("target_version",t.version).put("kind","explicit_reference").put("reason","synthetic explicit reference").put("quote",s.evidence.single().quote).put("target_quote",t.text).put("batch","synthetic")
        repo.tx{db->listOf(a,derived,u,v).forEach{repo.saveMemory(db,it)};MemoryReferenceHistory.snapshot(db,"a",fresh.user.id,listOf(a.id,derived.id,u.id,v.id));db.execSQL("INSERT OR REPLACE INTO preferences(key,value) VALUES(?,?)",arrayOf(MemoryAssociations.key("a"),org.json.JSONArray().put(edge(a,u)).put(edge(u,v)).toString()))}
        vault.setPurpose(ModelPurpose.EMBEDDING,config.id);val fake=Fake();val index=MemoryVectorIndex(repo,ModelAccess(vault),fake);index.index("a")
        val changes=SourceChanges(repo);changes.confirm(changes.preview("a",old.source.turnId,"user","corrected current source",false))
        val scores=index.scores("a","query");assertEquals(setOf("${u.id}@1","${v.id}@1"),scores.keys)
        val refs=repo.references("a","query",999,scores);val wire=(CompanionPrompt.build(Friend("a","A","Synthetic"),RolePrompts(),emptyList(),"query",refs.valid,refs.pending) as PromptBuild.Ready).request.messages
        assertFalse(wire.any{"old-coffee-sentinel" in it.content});assertTrue(wire.any{"unrelated garden" in it.content})
        assertEquals(a.copy(version=a.version+1,valid=false),repo.memories("a").single{it.id==a.id});assertEquals(u,repo.memories("a").first{it.id==u.id})
        repo.read{db->val graph=MemoryAssociations(repo);assertEquals(2,graph.read(db,"a").size);assertEquals(1,graph.verified(db,"a",repo.usableMemories(db,"a")).size)}
    }
    @Test fun queryDeadlineDisconnectsBlockedResponseBeforeReturningToChat():Unit=runBlocking {
        memory();vault.setPurpose(ModelPurpose.EMBEDDING,config.id)
        val access=ModelAccess(vault);MemoryVectorIndex(repo,access,Fake()).index("a")
        val entered=java.util.concurrent.CountDownLatch(1);val closed=java.util.concurrent.CountDownLatch(1)
        val http=HttpsMemoryEmbeddingClient(HttpsConnectionFactory{url->object:ProviderMockConnection(url,""){
            override fun getInputStream()=object:java.io.InputStream(){
                override fun read():Int {entered.countDown();closed.await(8,java.util.concurrent.TimeUnit.SECONDS);return -1}
            }
            override fun disconnect(){closed.countDown()}
        }})
        val start=android.os.SystemClock.elapsedRealtime()
        assertTrue(MemoryVectorIndex(repo,access,http).scores("a","new query").isEmpty())
        assertEquals(0L,entered.count)
        assertTrue("request stayed blocked",android.os.SystemClock.elapsedRealtime()-start<2700)
        assertTrue("connection was not closed",closed.await(1,java.util.concurrent.TimeUnit.SECONDS))
    }
}
