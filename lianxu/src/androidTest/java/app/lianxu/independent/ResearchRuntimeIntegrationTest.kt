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

    @Test fun unavailableResearchStillLoadsNewRolePromptsWhenLegacyPromptIsBlank():Unit=runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val namespace="research-persona-"+System.nanoTime()
        val store=Store(context,namespace+".db")
        val vault=ModelVault(context,namespace,store)
        val previous=AppServices.researchSource
        val priorClient=AppServices.createTextClient
        val capturedGuides=mutableListOf<String>()
        try {
            store.add(listOf(Friend("star","姜晚星",bio="合成角色",prompt="")),false)
            store.savePersona(UserPersona(address="小星"))
            store.updateRolePrompts("star"){
                it.copy(
                    characterDefinition="{{char}}是住在海边的独立插画师，平时爱画速写。",
                    expression="轻松直爽，句尾爱带一点俏皮。",
                    extra="说话简洁利落，喜欢顺口关心对方。"
                )
            }
            val config=ModelConfig("model","资料","custom","https://example.invalid/v1","fixture")
            vault.save(config,"synthetic-one");vault.setPurpose(ModelPurpose.CHAT,config.id)
            AppServices.createTextClient={object:TextChatClient {
                override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
                    capturedGuides+=request.messages.first().content
                    return TextChatResult.Success("刚连不上资料站啦，等会儿我再帮你看一眼。")
                }
            }}
            AppServices.researchSource=object:ResearchSource {
                override val id="offline-source"
                override suspend fun read(question:String,observeImage:suspend (WireImage)->String):List<ResearchEvidence> =
                    throw ResearchTransportFailure("连接失败")
            }
            val ledger=ChatLedger(store);val tasks=ResearchTasks(store)
            val turn=ledger.begin("star","帮我查一下今天展讯","model")
            val stamp=requireNotNull(ModelAccess(vault).researchCredential()).stamp
            val id=tasks.submit(turn,"今天展讯","offline-source",stamp){true}
            ledger.finish(turn.id,1,"我去查一下，查到后告诉你。")
            assertTrue(ResearchRuntime.run(store,vault,id))
            val guide=capturedGuides.single()
            assertTrue(guide.startsWith("[角色定义]"))
            assertTrue("姜晚星是住在海边的独立插画师，平时爱画速写。" in guide)
            assertTrue("平时希望你叫对方：小星" in guide)
            assertTrue("轻松直爽，句尾爱带一点俏皮。" in guide)
            assertTrue("说话简洁利落，喜欢顺口关心对方。" in guide)
        } finally {
            AppServices.researchSource=previous;AppServices.createTextClient=priorClient
            vault.delete("model");store.close();context.deleteDatabase(namespace+".db")
        }
    }

    @Test fun researchReplyIncludesUserAddressAndExtraWithoutPlaceholder():Unit=runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val namespace="research-reply-persona-"+System.nanoTime()
        val store=Store(context,namespace+".db")
        val vault=ModelVault(context,namespace,store)
        val previous=AppServices.researchSource
        val priorClient=AppServices.createTextClient
        val capturedGuides=mutableListOf<String>()
        try {
            store.add(listOf(Friend("star","姜晚星",bio="合成角色",prompt="")),false)
            store.savePersona(UserPersona(address="小星"))
            store.updateRolePrompts("star"){
                it.copy(
                    characterDefinition="住在海边的独立插画师，爱看独立书展。",
                    expression="口语松弛自然，喜欢分短句。",
                    extra="聊完资料顺口问一句要不要一起去。"
                )
            }
            val config=ModelConfig("model","资料","custom","https://example.invalid/v1","fixture")
            vault.save(config,"synthetic-one");vault.setPurpose(ModelPurpose.CHAT,config.id)
            AppServices.createTextClient={object:TextChatClient {
                override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
                    val sys=request.messages.first().content
                    capturedGuides+=sys
                    return TextChatResult.Success(if(sys.startsWith("[research.review]"))"周六上午十点开门。" else "帮你查好啦小星，周六上午十点开门，要不要一起去？")
                }
            }}
            AppServices.researchSource=object:ResearchSource {
                override val id="online-source"
                override suspend fun read(question:String,observeImage:suspend (WireImage)->String):List<ResearchEvidence> =
                    listOf(ResearchEvidence("书展公告","https://example.invalid/fair","周六上午十点开门。"))
            }
            val ledger=ChatLedger(store);val tasks=ResearchTasks(store)
            val turn=ledger.begin("star","帮我查一下书展几点开门","model")
            val stamp=requireNotNull(ModelAccess(vault).researchCredential()).stamp
            val id=tasks.submit(turn,"书展几点开门","online-source",stamp){true}
            ledger.finish(turn.id,1,"我去查一下。")
            assertTrue(ResearchRuntime.run(store,vault,id))
            val replyGuide=capturedGuides.single { !it.startsWith("[research.review]") }
            assertTrue("平时希望你叫对方：小星" in replyGuide)
            assertTrue("口语松弛自然，喜欢分短句。" in replyGuide)
            assertTrue("聊完资料顺口问一句要不要一起去。" in replyGuide)
        } finally {
            AppServices.researchSource=previous;AppServices.createTextClient=priorClient
            vault.delete("model");store.close();context.deleteDatabase(namespace+".db")
        }
    }
}
