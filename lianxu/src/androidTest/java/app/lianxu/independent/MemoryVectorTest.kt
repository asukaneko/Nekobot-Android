package app.lianxu.independent

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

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
        assertTrue("request stayed blocked",android.os.SystemClock.elapsedRealtime()-start<4500)
        assertTrue("connection was not closed",closed.await(1,java.util.concurrent.TimeUnit.SECONDS))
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
        assertEquals(28, upgraded.version)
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
        assertEquals(28,store.readableDatabase.version)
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
        repeat(72){memory("garden $it")};vault.setPurpose(ModelPurpose.EMBEDDING,config.id);val fake=Fake();val index=MemoryVectorIndex(repo,ModelAccess(vault),fake)
        index.index("a");assertEquals(listOf(16,16,16,16),fake.requests.map{it.size});assertEquals(64,index.scores("a","query").size)
        assertEquals(listOf("query"),fake.requests.last());assertEquals(5,fake.requests.size)
        index.index("a");assertEquals(8,fake.requests.last().size);assertEquals(72,index.scores("a","query").size)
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
        fake.action={delay(3500);listOf(doubleArrayOf(1.0,0.0))};assertTrue(index.scores("a","query").isEmpty())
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
    @Test fun secondIndexBatchTimeoutKeepsFirstBatchAndStopsFurtherRequests()=runBlocking{
        repeat(40){memory("timeout garden $it")};vault.setPurpose(ModelPurpose.EMBEDDING,config.id)
        val fake=Fake();var calls=0
        fake.action={rows->if(++calls==1)rows.map{doubleArrayOf(1.0,0.0)}else throw java.net.SocketTimeoutException("synthetic timeout")}
        MemoryVectorIndex(repo,ModelAccess(vault),fake).index("a")
        assertEquals(2,fake.requests.size);assertEquals(16,fake.requests[0].size);assertEquals(16,fake.requests[1].size)
        val stamp=requireNotNull(ModelAccess(vault).credential(ModelPurpose.EMBEDDING)).stamp
        assertEquals(16,MemoryVectorStore.fingerprints(store.readableDatabase,"a",stamp).size)
    }
    @Test fun revocationAfterFirstIndexBatchStopsBeforeSecondRequest()=runBlocking{
        repeat(40){memory("revoke garden $it")};vault.setPurpose(ModelPurpose.EMBEDDING,config.id)
        val fake=Fake();var batches=0
        val stamp=requireNotNull(ModelAccess(vault).credential(ModelPurpose.EMBEDDING)).stamp
        val index=MemoryVectorIndex(repo,ModelAccess(vault),fake,afterIndexBatch={
            if(++batches==1)vault.setPurpose(ModelPurpose.EMBEDDING,"")
        })
        index.index("a")
        assertEquals(1,fake.requests.size);assertEquals(16,fake.requests.single().size)
        assertEquals(16,MemoryVectorStore.fingerprints(store.readableDatabase,"a",stamp).size)
    }
    @Test fun paginatedScoreScanStopsImmediatelyWhenCallerIsCancelled()=runBlocking{
        repeat(70){memory("cancel garden $it")};vault.setPurpose(ModelPurpose.EMBEDDING,config.id)
        val fake=Fake();val index=MemoryVectorIndex(repo,ModelAccess(vault),fake);index.index("a")
        var target:Job?=null;var pages=0
        val cancellable=MemoryVectorIndex(repo,ModelAccess(vault),fake,afterCachePage={reason->
            if(reason=="score"&&++pages==1)target?.cancel(CancellationException("synthetic score cancel"))
        })
        val job=launch(Dispatchers.Default,start=CoroutineStart.LAZY){
            cancellable.scores("a","query")
            error("cancelled score scan must not return")
        }
        target=job;job.start();job.join()
        assertTrue(job.isCancelled);assertEquals(1,pages)
    }
    @Test fun afterChatSchedulesSingleIndexAttemptAfterCommittingCatchUp()=runBlocking{
        val summary=ModelConfig("summary","合成总结","custom","https://example.invalid/v1","mock",64000,2048)
        vault.save(summary,"synthetic-summary-key");vault.setPurpose(ModelPurpose.MEMORY,summary.id)
        val embeddingConfig=ModelConfig("index-embedding","合成索引向量","custom","https://example.invalid/v1","mock",64000,2048)
        vault.save(embeddingConfig,"synthetic-embedding-index-key");vault.setPurpose(ModelPurpose.EMBEDDING,embeddingConfig.id)
        repo.saveMemoryRules(MemoryRules(recentRounds=1,summaryRounds=1))
        val ledger=ChatLedger(store)
        repeat(2){i->val t=ledger.begin("a","synthetic source $i","synthetic-summary");assertTrue(ledger.finish(t.id,t.attempt,"synthetic reply $i"))}
        val summaryClient=object:TextChatClient{
            override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult{
                val d=JSONObject(request.messages.last().content)
                val ops=org.json.JSONArray().put(JSONObject().put("id","one").put("op","ADD").put("target","N1")
                    .put("category","STATE_FACT").put("about","USER").put("text","新记住的索引事实")
                    .put("evidence",org.json.JSONArray().put("S1")))
                return TextChatResult.Success(JSONObject().put("batch_id",d.getString("batch_id")).put("character_id","a")
                    .put("operations",ops).put("operation_count",ops.length()).put("complete",true)
                    .put("end_marker",d.getString("batch_id")).toString())
            }
        }
        val attempts=java.util.concurrent.atomic.AtomicInteger()
        val failingIndex=object:MemoryEmbeddingClient{
            override suspend fun embed(credential:ModelCredential,texts:List<String>,timeout:Int):List<DoubleArray>{
                attempts.incrementAndGet();throw IllegalStateException("synthetic index failure")
            }
        }
        val valScope=CoroutineScope(SupervisorJob()+Dispatchers.Default)
        try{
            val engine=MemoryEngine(valScope,repo,ModelAccess(vault),summaryClient,{})
            engine.indexEmbeddingClient=failingIndex
            engine.afterChat("a")
            withTimeout(15000){
                while(true){
                    val children=valScope.coroutineContext.job.children.toList()
                    if(children.isEmpty())break
                    children.joinAll()
                }
            }
        }finally{valScope.cancel()}
        assertEquals(1,attempts.get())
        assertEquals("COMMITTED",repo.memoryStatus("a").state)
        assertEquals(1,repo.memories("a").size)
    }
    @Test fun deletingQueuedMemoryAfterFirstIndexBatchStopsBeforeSecondRequest()=runBlocking{
        repeat(40){memory("delete garden $it")};vault.setPurpose(ModelPurpose.EMBEDDING,config.id)
        val ordered=repo.read{db->repo.usableMemories(db,"a")}
        val target=ordered[16]
        val fake=Fake();var first=true
        val stamp=requireNotNull(ModelAccess(vault).credential(ModelPurpose.EMBEDDING)).stamp
        val index=MemoryVectorIndex(repo,ModelAccess(vault),fake,afterIndexBatch={
            if(first){first=false;repo.deleteMemory("a",target.id)}
        })
        index.index("a")
        assertEquals(1,fake.requests.size)
        assertTrue("requests=${fake.requests} target=${target.id}:${target.text}",fake.requests.flatten().none{it.trim()==target.text})
        assertEquals(16,MemoryVectorStore.fingerprints(store.readableDatabase,"a",stamp).size)
        assertEquals(39,repo.memories("a").size)
    }
    @Test fun statusCountsIndexableDenominatorOversizedAndStorageBytes()=runBlocking{
        memory("plain one")
        val unconfigured=MemoryVectorIndex(repo,ModelAccess(vault),Fake())
        assertEquals(VectorIndexStatus(configured=false),unconfigured.status("a"))
        assertEquals("约 2.5 MB",vectorStorageLabel((2.5*1024*1024).toLong()))
        assertEquals(50,vectorPercent(1,2))
        val embedding=config.copy(id="qianfan-embed",name="合成向量",providerId="qianfan",baseUrl="https://qianfan.baidubce.com/v2",modelId="embedding-v1")
        vault.save(embedding,"synthetic-only");vault.setPurpose(ModelPurpose.EMBEDDING,embedding.id)
        repeat(2){memory("长".repeat(1100)+it)}
        repeat(3){memory("short garden $it")}
        val fake=Fake();val index=MemoryVectorIndex(repo,ModelAccess(vault),fake)
        index.index("a")
        val status=index.status("a")
        assertTrue(status.configured)
        assertEquals(4,status.indexed);assertEquals(4,status.indexable);assertEquals(2,status.oversized)
        assertEquals("合成向量",status.modelLabel)
        assertEquals(4*24L,status.storageBytes)
        assertEquals(0,status.pending);assertEquals(1f,status.fraction)
        assertTrue(vectorStorageLabel(status.storageBytes).endsWith(" MB"))
        val credential=requireNotNull(ModelAccess(vault).credential(ModelPurpose.EMBEDDING))
        val plan=index.planBackfill("a",credential)
        assertEquals(0,plan.items.size);assertEquals(status,plan.status)
    }
    @Test fun searchScoresUsesOneCachedQueryEmbeddingAcrossPagesAndUpdatesOnNewQuery()=runBlocking{
        repeat(70){memory("search garden $it")};vault.setPurpose(ModelPurpose.EMBEDDING,config.id)
        val fake=Fake();val index=MemoryVectorIndex(repo,ModelAccess(vault),fake)
        index.index("a");index.index("a");fake.requests.clear()
        val cache=QueryEmbeddingCache()
        val scores=index.searchScores("a","query",cache)
        assertEquals(70,scores.size)
        assertEquals(listOf(listOf("query")),fake.requests)
        assertTrue(scores.all{it.key.endsWith("@1")&&it.value>0.99})
        val again=index.searchScores("a","query",cache)
        assertEquals(scores,again);assertEquals(1,fake.requests.size)
        val changed=index.searchScores("a","new query",cache)
        assertEquals(scores,changed);assertEquals(2,fake.requests.size)
        assertTrue(index.searchScores("a","  ",cache).isEmpty())
        val started=CompletableDeferred<Unit>();val blocking=Fake().apply{action={started.complete(Unit);awaitCancellation()}}
        val blockingIndex=MemoryVectorIndex(repo,ModelAccess(vault),blocking)
        val job=launch(Dispatchers.Default){blockingIndex.searchScores("a","cancel me",QueryEmbeddingCache())}
        withTimeout(3000){started.await()};job.cancel();job.join()
        assertTrue(job.isCancelled)
    }
    @Test fun similarMemoriesUsesPrimaryKeySourcePaginatedTopFiveWithZeroNetwork()=runBlocking{
        val rows=(0 until 70).map{i->StoredMemory("sim-${i.toString().padStart(3,'0')}","a",MemoryCategory.STATE_FACT,"similar memory $i",manual=true,about=MemoryAbout.USER)}
        repo.tx{db->rows.forEach{repo.saveMemory(db,it)}}
        vault.setPurpose(ModelPurpose.EMBEDDING,config.id)
        val credential=requireNotNull(ModelAccess(vault).credential(ModelPurpose.EMBEDDING))
        val fingerprintIndex=MemoryVectorIndex(repo,ModelAccess(vault),Fake())
        repo.tx{db->rows.forEachIndexed{i,m->
            MemoryVectorStore.put(db,"a",m.id,credential.stamp,fingerprintIndex.fingerprint(m),doubleArrayOf(cos(i*PI/180),sin(i*PI/180)))
        }}
        val fake=Fake();var pages=0
        val index=MemoryVectorIndex(repo,ModelAccess(vault),fake,afterCachePage={reason->if(reason=="similar")pages++})
        val target=rows.first()
        val raw=repo.read{db->MemoryVectorStore.get(db,"a",credential.stamp,target.id,fingerprintIndex.fingerprint(target))}
        assertNotNull(raw)
        assertNull(repo.read{db->MemoryVectorStore.get(db,"a",credential.stamp,target.id,"stale-fingerprint")})
        assertNull(repo.read{db->MemoryVectorStore.get(db,"a",credential.stamp,"missing-id",fingerprintIndex.fingerprint(target))})
        val hits=index.similarMemories("a",target,limit=5,minScore=0.55)
        assertEquals(listOf("sim-001","sim-002","sim-003","sim-004","sim-005"),hits.map{it.id})
        assertTrue(hits.all{it.score>=0.55&&it.memory.id!=target.id})
        assertTrue(hits.zipWithNext().all{(a,b)->a.score>=b.score})
        assertTrue(fake.requests.isEmpty())
        assertTrue("expected paginated cache scan, pages=$pages",pages>=2)
        val uncached=StoredMemory("sim-uncached","a",MemoryCategory.STATE_FACT,"no vector",manual=true,about=MemoryAbout.USER)
        repo.tx{db->repo.saveMemory(db,uncached)}
        // verify empty for missing source vector and when embedding is cleared
        assertTrue(index.similarMemories("a",uncached).isEmpty())
        vault.setPurpose(ModelPurpose.EMBEDDING,"")
        assertTrue(index.similarMemories("a",target).isEmpty())
    }
    @Test fun manualBackfillRevalidatesEachBatchByIdAndSkipsDeletedChangedAndCached()=runBlocking{
        repeat(40){i->memory("backfill garden $i")}
        vault.setPurpose(ModelPurpose.EMBEDDING,config.id)
        val ordered=repo.read{db->repo.usableMemories(db,"a")}
        val deleted=ordered[16];val changed=ordered[17];val preCached=ordered[18]
        val credential=requireNotNull(ModelAccess(vault).credential(ModelPurpose.EMBEDDING))
        val fingerprintIndex=MemoryVectorIndex(repo,ModelAccess(vault),Fake())
        val fake=Fake();var first=true
        fake.action={inputs->
            if(first){
                first=false
                repo.deleteMemory("a",deleted.id)
                repo.tx{db->repo.saveMemory(db,changed.copy(text="改写的正文",version=2))}
                repo.tx{db->MemoryVectorStore.put(db,"a",preCached.id,credential.stamp,fingerprintIndex.fingerprint(preCached),doubleArrayOf(1.0,0.0))}
            }
            inputs.map{doubleArrayOf(1.0,0.0)}
        }
        val index=MemoryVectorIndex(repo,ModelAccess(vault),fake)
        val plan=index.planBackfill("a",credential)
        assertEquals(40,plan.items.size)
        var added=0;var progress:VectorIndexStatus?=null
        val error=index.executeBackfill("a",credential,plan){st,count->progress=st;added=count}
        assertNull(error)
        assertEquals(listOf(16,13,8),fake.requests.map{it.size})
        assertTrue(fake.requests.flatten().none{it==deleted.text||it==changed.text})
        assertEquals(37,added);assertEquals(37,progress?.indexed)
        val saved=MemoryVectorStore.fingerprints(store.readableDatabase,"a",credential.stamp)
        assertEquals(38,saved.size)
        assertEquals("改写的正文",repo.memories("a").first{it.id==changed.id}.text)
        assertTrue(repo.memories("a").none{it.id==deleted.id})
    }
    @Test fun manualBackfillStopsAfterTwoConsecutiveFailedBatchesWithSavedProgress()=runBlocking{
        repeat(48){memory("fail garden $it")}
        vault.setPurpose(ModelPurpose.EMBEDDING,config.id)
        val credential=requireNotNull(ModelAccess(vault).credential(ModelPurpose.EMBEDDING))
        val fake=Fake();var calls=0
        fake.action={rows->
            if(++calls==1)rows.map{doubleArrayOf(1.0,0.0)} else throw java.net.SocketTimeoutException("synthetic timeout")
        }
        val index=MemoryVectorIndex(repo,ModelAccess(vault),fake)
        val plan=index.planBackfill("a",credential)
        var added=0
        val error=index.executeBackfill("a",credential,plan){_,count->added=count}
        assertEquals(3,calls);assertEquals(16,added)
        assertEquals("网络超时，已保存前 16 条，随时可继续",error)
        assertEquals(16,MemoryVectorStore.fingerprints(store.readableDatabase,"a",credential.stamp).size)
    }
    @Test fun backgroundIndexYieldsImmediatelyWhenManualBackfillIsActive()=runBlocking{
        memory("yield garden")
        vault.setPurpose(ModelPurpose.EMBEDDING,config.id)
        val fake=Fake();val index=MemoryVectorIndex(repo,ModelAccess(vault),fake)
        val token=VectorBackfillCoordinator.begin("a")
        try{
            val start=android.os.SystemClock.elapsedRealtime()
            index.index("a")
            assertTrue(android.os.SystemClock.elapsedRealtime()-start<1500)
            assertTrue(fake.requests.isEmpty())
        }finally{VectorBackfillCoordinator.end("a",token)}
        index.index("a")
        assertEquals(1,fake.requests.size)
    }
}
