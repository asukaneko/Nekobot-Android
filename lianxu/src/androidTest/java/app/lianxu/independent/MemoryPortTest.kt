package app.lianxu.independent

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import java.time.LocalDate

/** Synthetic stores and credentials only. No production database, phone or provider is used. */
class MemoryPortTest {
    private val c get()=InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var store:Store;private lateinit var repo:ProcessingRepository;private lateinit var vault:ModelVault
    private lateinit var dbName:String;private lateinit var scope:CoroutineScope
    private val config=ModelConfig("chat","Synthetic","custom","https://example.invalid/v1","mock",64000,2048)
    @Before fun setup()=runBlocking{
        dbName="port-${System.nanoTime()}.db";store=Store(c,dbName);repo=ProcessingRepository(store)
        repo.saveMemoryRules(MemoryRules(proactiveRecall=true,immediateWrite=true))
        store.add(listOf(Friend("a","A","Synthetic"),Friend("b","B","Synthetic")),false)
        vault=ModelVault(c,"port-${System.nanoTime()}");vault.save(config,"synthetic-only");vault.setPurpose(ModelPurpose.CHAT,config.id)
        scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
    }
    @After fun close():Unit=runBlocking{scope.coroutineContext.job.cancelAndJoin();vault.list().forEach{vault.delete(it.id)};store.close();c.deleteDatabase(dbName)}
    private fun client(block:suspend(TextChatRequest)->TextChatResult)=object:TextChatClient{override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest)=block(request)}
    private suspend fun completed(input:String="garden",friend:String="a",reply:String="Synthetic reply"):SourceDialogue{
        val l=ChatLedger(store);val t=l.begin(friend,input,config.id);assertTrue(l.finish(t.id,1,reply));return repo.sources(friend).last()
    }
    private fun request(input:String)=TextChatRequest(listOf(WireMessage("system","Synthetic rules"),WireMessage("user",input),WireMessage("system","Synthetic time")))
    @Test fun measureSyntheticPrompt()=runBlocking {
        repeat(32){completed("历史第${it+1}句")}
        val ledger=ChatLedger(store)
        val turn=ledger.begin("a","哎",config.id)
        val ctx=ledger.context(turn.id)
        val refs=repo.references("a","哎",turn.userMessageId)
        val ready=CompanionPrompt.build(Friend("a","A","Synthetic"),RolePrompts(),ctx.recent,"哎",
            listOf(PromptReference("参考","示例",mandatory=true)),currentMessageId=turn.userMessageId,now=java.time.Instant.ofEpochMilli(ctx.recent.last().created),zone=java.time.ZoneId.of("Asia/Shanghai")) as PromptBuild.Ready
        val tools=MemoryTools(repo,turn,"哎",refs,relationEnabled=true,contactChanged={}){true}
        val result=tools.run(config,"synthetic-only",ready.request,client{r->
            val user=r.messages.indexOfLast{it.role=="user"}
            val before=r.messages.take(user).takeLastWhile{it.role=="system"}
            assertEquals(6,r.tools.size)
            assertFalse(r.tools.any{toolNameOf(it)=="agent_memory_read"})
            assertEquals(0,before.size)
            assertTrue("示例" in r.messages[1].content)
            assertFalse(r.messages.any{"S1 ->" in it.content})
            android.util.Log.i("SlimMetrics","tools=${r.tools.size} json=${com.google.gson.Gson().toJson(r.tools).length} history=${ctx.recent.size} before=${before.size}/${before.sumOf{it.content.length}} tail=${r.messages.last().content.length}")
            TextChatResult.Success("好")
        })
        assertTrue(result is TextChatResult.Success)
    }
    private suspend fun runtime(turn:ChatTurn)=MemoryTools(repo,turn,ChatLedger(store).context(turn.id).input,repo.references(turn.friendId,ChatLedger(store).context(turn.id).input,turn.userMessageId)){true}
    private suspend fun write(tools:MemoryTools,turn:ChatTurn,arguments:JSONObject,fail:Boolean=false):TextChatResult{
        var n=0
        return tools.run(config,"synthetic-only",request(ChatLedger(store).context(turn.id).input),client{r->
            if(n++==0)TextChatResult.Success("",listOf(ChatToolCall("call-1","agent_memory_update",arguments.toString())))
            else {assertTrue(r.messages.any{it.role=="tool"});if(fail)TextChatResult.Failure(ChatFailure.NETWORK) else TextChatResult.Success("Synthetic final reply")}
        })
    }
    private suspend fun commit(turn:ChatTurn,tools:MemoryTools)=ChatLedger(store).finishWithMemory(turn.id,turn.attempt,"Synthetic final reply",onCompleted={tools.commit(it)})
    private suspend fun automatic():StoredMemory{
        val source=completed("garden preference")
        val m=StoredMemory("auto","a",MemoryCategory.PREFERENCE_BOUNDARY,"garden preference",about=MemoryAbout.USER,evidence=listOf(MemoryEvidence(source.source,"user",source.user.text,source.user.text,source.user.created,source.zone)))
        repo.tx{repo.saveMemory(it,m)};return m
    }
    @Test fun cancelUsesOnlyTheVisibleTargetAndDefaultsToCurrentSource()=runBlocking{
        val old=automatic()
        val input="取消 garden preference"
        val turn=ChatLedger(store).begin("a",input,config.id)
        val refs=repo.references("a",input,turn.userMessageId)
        val request=(CompanionPrompt.build(Friend("a","A","Synthetic"),RolePrompts(),emptyList(),input,
            references=refs.valid,currentMessageId=turn.userMessageId) as PromptBuild.Ready).request
        val tools=MemoryTools(repo,turn,input,refs){true}
        val result=tools.run(config,"synthetic-only",request,client{outgoing->
            if(outgoing.messages.none{it.role=="tool"}){
                assertTrue(outgoing.messages.any{"[已有记忆编号]\nM1 -> ${old.id}@${old.version}" in it.content})
                TextChatResult.Success("",listOf(ChatToolCall("cancel","agent_memory_update","""{"op":"cancel","target":"M1"}""")))
            } else TextChatResult.Success("好")
        })
        assertTrue(result is TextChatResult.Success);assertTrue(commit(turn,tools))
        val memory=repo.memories("a").single()
        assertEquals(MemoryLife.CANCELLED,memory.life)
        assertTrue(memory.evidence.any{it.source.turnId==turn.userMessageId && it.snapshot==input})
    }
    private fun assembled()=(CompanionPrompt.build(Friend("a","A","Synthetic"),
        RolePrompts(),emptyList(),"garden") as PromptBuild.Ready).request
    @Test fun actualClientCapabilitiesFollowAllFourToolSwitches()=runBlocking {
        for(recall in listOf(false,true))for(write in listOf(false,true)) {
            repo.saveMemoryRules(MemoryRules(proactiveRecall=recall,immediateWrite=write))
            val t=ChatLedger(store).begin("a","garden",config.id)
            val expected=when {recall&&write->"本次提供记忆回查与写入工具";recall->"本次仅提供记忆回查工具";write->"本次仅提供记忆写入工具";else->CompanionPrompt.NO_MEMORY_TOOLS}
            val result=runtime(t).run(config,"synthetic-only",assembled(),client{r->
                assertTrue(r.messages.first().content.contains(expected))
                assertEquals(recall,r.tools.any{toolNameOf(it)=="agent_history_search"})
                assertEquals(write,r.tools.any{toolNameOf(it)=="agent_memory_update"})
                val system=r.messages.filter{it.role=="system"}.joinToString("\n"){it.content}
                assertEquals(recall,CompanionRecallBudget.QUERY_RULES in r.messages.first().content)
                assertFalse("[记忆工具编号]" in system)
                assertFalse("S1 ->" in system)
                assertTrue(r.messages.single{it.turnContext}.content.contains("[当前时间]"));assertTrue(r.messages.last().turnContext);assertFalse(r.messages.last().content.contains("内部判断提示"))
                TextChatResult.Success("final")
            })
            assertTrue(result is TextChatResult.Success);assertTrue(ChatLedger(store).finish(t.id,t.attempt,"final"))
        }
    }
    @Test fun actualToolRoundsKeepTailAndReturnDuplicateFeedback()=runBlocking {
        run {
            repo.saveMemoryRules(MemoryRules(proactiveRecall=true,recallRounds=2))
            val t=ChatLedger(store).begin("a","garden",config.id);val original=assembled();var calls=0
            val result=runtime(t).run(config,"synthetic-only",original,client{r->
                assertEquals(original.messages.last(),r.messages.last());assertEquals(1,r.messages.count{it.turnContext});assertTrue(r.messages.none{it.thinkingContext})
                assertFalse(r.messages.last().content.contains("内部判断提示"))
                val pairs=r.messages.filter{it.role=="assistant"||it.role=="tool"}
                assertEquals(calls*2,pairs.size)
                pairs.chunked(2).forEach{pair->assertEquals(pair[0].toolCalls.single().id,pair[1].toolCallId)}
                calls++
                if(calls<=2) TextChatResult.Success("",listOf(ChatToolCall("round-$calls","agent_history_search","{\"query\":\"garden\"}")))
                else {assertTrue(r.tools.any{toolNameOf(it) in CompanionRecallBudget.readNames});assertTrue(JSONObject(r.messages.last{it.role=="tool"}.content).getBoolean("query_duplicate"));TextChatResult.Success("final")}
            })
            assertTrue(result is TextChatResult.Success);assertEquals(3,calls);assertTrue(ChatLedger(store).finish(t.id,t.attempt,"final"))
        }
    }
    @Test fun exhaustedWriteBatchesRemoveOnlyTheWriteGuidance()=runBlocking {
        val turn=ChatLedger(store).begin("a","garden",config.id)
        val tools=runtime(turn)
        var batches=0
        val result=tools.run(config,"synthetic-only",assembled(),client{r->
            val system=r.messages.filter{it.role=="system"}.joinToString("\n"){it.content}
            assertTrue(CompanionRecallBudget.QUERY_RULES in system)
            val canWrite=batches<7
            assertEquals(canWrite,r.tools.any{toolNameOf(it)=="agent_memory_update"})
            assertFalse("[记忆工具编号]" in system)
            assertFalse("S1 ->" in system)
            if(canWrite){
                batches++
                TextChatResult.Success("",listOf(ChatToolCall("attempt-$batches","agent_memory_update","{}")))
            }else TextChatResult.Success("final")
        })
        assertEquals(7,batches)
        assertTrue(result is TextChatResult.Success)
    }
    @Test fun actualUnsupportedFallbackRemovesCapabilityClaimAndKeepsTail()=runBlocking {
        val t=ChatLedger(store).begin("a","garden",config.id);val original=assembled();var calls=0
        val result=runtime(t).run(config,"synthetic-only",original,client{r->
            calls++;assertEquals(original.messages.last(),r.messages.last())
            if(calls==1){assertTrue(r.messages.first().content.contains("本次提供记忆回查与写入工具"));TextChatResult.Failure(ChatFailure.UNSUPPORTED_TOOLS)}
            else {
                assertTrue(r.tools.isEmpty())
                assertEquals(CompanionPrompt.forSend(original,emptyList()).messages,r.messages)
                assertFalse(r.messages.any{CompanionRecallBudget.QUERY_RULES in it.content || "[记忆工具编号]" in it.content})
                assertFalse(r.messages.first().content.contains("本次提供记忆回查与写入工具"))
                assertTrue(r.messages.first().content.contains(CompanionPrompt.NO_MEMORY_TOOLS))
                TextChatResult.Success("final")
            }
        })
        assertTrue(result is TextChatResult.Success);assertEquals(2,calls)
    }
}
