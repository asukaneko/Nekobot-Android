package app.lianxu.independent
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.json.*
import org.junit.*
import org.junit.Assert.*

class MemoryCountsEngineTest{
    private val c get()=InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var store:Store;private lateinit var repo:ProcessingRepository;private lateinit var vault:ModelVault;private lateinit var name:String;private lateinit var scope:CoroutineScope
    @Before fun setup()=runBlocking{name="counts-${System.nanoTime()}.db";store=Store(c,name);repo=ProcessingRepository(store);store.add(listOf(Friend("a","A","Synthetic"),Friend("b","B","Synthetic")),false);vault=ModelVault(c,"counts-${System.nanoTime()}");val cfg=ModelConfig("memory","Synthetic","custom","https://example.invalid/v1","memory",contextTokens=64000,outputTokens=2048);vault.save(cfg,"synthetic-key-only");vault.setPurpose(ModelPurpose.MEMORY,cfg.id);scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)}
    @After fun close(){scope.cancel();vault.list().forEach{vault.delete(it.id)};store.close();c.deleteDatabase(name)}
    private suspend fun turns(n:Int,text:String="Synthetic user",id:String="a"){val l=ChatLedger(store);repeat(n){val t=l.begin(id,text,"synthetic");assertTrue(l.finish(t.id,t.attempt,"Synthetic reply"))}}
    private fun receipt(request:TextChatRequest):TextChatResult{val d=JSONObject(request.messages.last().content);return TextChatResult.Success(JSONObject().put("batch_id",d.getString("batch_id")).put("character_id","a").put("operations",JSONArray()).put("operation_count",0).put("complete",true).put("end_marker",d.getString("batch_id")).toString())}
    @Test fun manualCatchUpGivesEachBatchAFreshDeadline() = runBlocking {
        repo.saveMemoryRules(MemoryRules(2,1))
        turns(5)
        var calls = 0
        val client = object : TextChatClient {
            override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
                calls++
                delay(2100)
                return receipt(request)
            }
        }
        val engine = MemoryEngine(scope,repo,ModelAccess(vault),client,{},summaryTimeoutMillis=5000)
        assertTrue(engine.catchUp("a",forceFirst=true,manualRetry=true).success)
        assertEquals(3,calls)
        assertEquals(2,repo.recentSources("a").size)
    }

    @Test fun recoveryResumesPendingBatchAndObservesNewRuleAfterNextCommit() = runBlocking {
        repo.saveMemoryRules(MemoryRules(2,1))
        turns(6)
        val batches = MemoryBatchRepository(repo)
        val work = batches.prepare("a",repo.recentSources("a").take(1),"old")
        batches.beginAttempt(work,"previous-process")
        var calls = 0
        val client = object : TextChatClient {
            override suspend fun complete(config: ModelConfig,key: String,request: TextChatRequest): TextChatResult {
                calls++
                return receipt(request)
            }
        }
        val engine = MemoryEngine(scope,repo,ModelAccess(vault),client,{
            if (calls == 2 && repo.recentSources("a").size == 4) {
                repo.saveMemoryRules(MemoryRules(4,1))
            }
        })
        engine.recover()
        withTimeout(15000) {
            while (repo.memoryRules().first.recentRounds != 4 || "a" in engine.catchUpRoles.value) delay(10)
        }
        assertEquals(2,calls)
        assertEquals(4,repo.recentSources("a").size)
    }

    @Test fun oldProactiveMessagesRetireWithTheirDialogueAndRemainQuotable() = runBlocking {
        val ledger = ChatLedger(store)
        suspend fun contact(label: String, source: Long? = null): Long = repo.tx { db ->
            val message = db.insertOrThrow("messages",null,android.content.ContentValues().apply {
                put("friend_id","a"); put("body",label); put("mine",0); put("created",1L)
            })
            val opportunity = "daily:$label"
            db.execSQL("INSERT INTO companion_opportunities(id,role,source_id,revision,epoch,policy_version,not_before,expires_at,reason,state) VALUES(?, 'a', ?, 1, 1, 1, 0, 1, 'fixture', 'sent')",
                arrayOf<Any?>(opportunity,source))
            db.execSQL("INSERT INTO companion_receipts(message_id,role,opportunity_id,delivery) VALUES(?,'a',?,'sent')",
                arrayOf<Any>(message,opportunity))
            message
        }
        val old = contact("old")
        turns(1)
        val source = repo.recentSources("a").single().source
        val linked = contact("linked",source.turnId)
        val fresh = contact("fresh")
        val before = ledger.completedMessages("a").map { it.id }
        assertTrue(before.containsAll(listOf(old,linked,fresh)))
        repo.tx { db -> db.execSQL("INSERT INTO memory_retired VALUES(?,?,?,?)",
            arrayOf<Any>("a",source.turnId,source.version,"fixture")) }
        assertEquals(listOf(fresh),ledger.completedMessages("a").map { it.id })
        assertTrue(store.messages().map { it.id }.containsAll(listOf(old,linked,fresh)))
        val quote = ChatReplyQuote(old,false,"old")
        val turn = ledger.begin("a","引用","synthetic",quote=quote)
        assertEquals(quote,ledger.context(turn.id).quote)
    }

    @Test fun fortyNoRequestFortyOneRetiresExactlyEarliestThirty()=runBlocking{
        turns(40);turns(1,id="b");val targets=mutableListOf<List<Long>>()
        val client=object:TextChatClient{override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult{val a=JSONObject(request.messages.last().content).getJSONArray("target_dialogue");targets+=(0 until a.length()).map{a.getJSONObject(it).getLong("turn")};return receipt(request)}}
        val e=MemoryEngine(scope,repo,ModelAccess(vault),client,{})
        assertTrue(e.ensureRoom("a","x".repeat(12000)).success);assertTrue(targets.isEmpty());turns(1);val originals=repo.sources("a");assertTrue(e.ensureRoom("a").success)
        assertEquals(listOf(originals.take(30).map{it.source.turnId}),targets);assertEquals(11,repo.recentSources("a").size);assertEquals(82,store.messages().count{it.friendId=="a"});assertEquals(1,repo.recentSources("b").size)
    }
}
