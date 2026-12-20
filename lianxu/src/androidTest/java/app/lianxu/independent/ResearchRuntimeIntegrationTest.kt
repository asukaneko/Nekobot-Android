package app.lianxu.independent

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class ResearchRuntimeIntegrationTest {
    @Test fun changedModelAndRemovedSourceRejectLateEvidence():Unit=runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val namespace="research-runtime-"+System.nanoTime()
        val store=Store(context,namespace+".db")
        val vault=ModelVault(context,namespace,store)
        val previous=AppServices.researchSource
        val priorClient=AppServices.createTextClient
        try {
            store.add(listOf(Friend("reader","读者","合成角色")),false)
            val config=ModelConfig("model","资料","custom","https://example.invalid/v1","fixture")
            vault.save(config,"synthetic-one");vault.setPurpose(ModelPurpose.CHAT,config.id)
            // Any model invocation here would disclose stale evidence or incur an avoidable request.
            val calls=java.util.concurrent.atomic.AtomicInteger()
            AppServices.createTextClient={object:TextChatClient {
                override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
                    calls.incrementAndGet();return TextChatResult.Success("合成回复")
                }
            }}
            for(remove in listOf(false,true)) {
                val entered=CompletableDeferred<Unit>();val gate=CompletableDeferred<Unit>()
                val source=object:ResearchSource {
                    override val id="runtime-source"
                    override suspend fun read(question:String,observeImage:suspend (WireImage)->String):List<ResearchEvidence>{
                        entered.complete(Unit);gate.await()
                        return listOf(ResearchEvidence("书讯","https://example.invalid/n","旧记录"))
                    }
                }
                AppServices.researchSource=source
                val ledger=ChatLedger(store);val tasks=ResearchTasks(store)
                val turn=ledger.begin("reader","查一下","model")
                val stamp=requireNotNull(ModelAccess(vault).researchCredential()).stamp
                val id=tasks.submit(turn,"查书讯",source.id,stamp){true}
                ledger.finish(turn.id,1,"收到")
                val job=async(Dispatchers.Default){ResearchRuntime.run(store,vault,id)}
                withTimeout(8000){entered.await()}
                if(remove) ResearchRuntime.remove(store,vault,source) else vault.save(config,"synthetic-changed")
                gate.complete(Unit)
                assertTrue(withTimeout(10000){job.await()})
                val row=requireNotNull(tasks.one(id))
                assertEquals(if(remove)"cancelled" else "failed",row.state)
                assertEquals("[]",row.evidence)
                assertTrue(row.message>0)
                assertEquals(0,calls.get())
                if(remove) assertFalse(ResearchTasks.enabled(store.readableDatabase,source.id))
            }
        } finally {
            AppServices.researchSource=previous;AppServices.createTextClient=priorClient
            vault.delete("model");store.close();context.deleteDatabase(namespace+".db")
        }
    }
}
