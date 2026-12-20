package app.lianxu.independent

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class BrowserResearchPermissionTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun closingPagesAndCommittingBrowserEvidenceAreSerialized() = runBlocking {
        val database = "browser-delivery-" + System.nanoTime() + ".db"
        val store = Store(context, database)
        val releaseCommit = CountDownLatch(1)
        try {
            store.add(listOf(Friend("reader", "读者", "喜欢读书。")), false)
            val tasks = ResearchTasks(store)
            val ledger = ChatLedger(store)
            val url = "https://article.example/report"
            val evidence = listOf(ResearchEvidence("公开文章", url, "浏览器读正文：核验标记"))
            suspend fun ready(): String {
                val turn = ledger.begin("reader", "读这篇文章", "model")
                val id = tasks.submit(turn, url, "read", "fixture") { true }
                assertTrue(ledger.finish(turn.id, turn.attempt, "我看看。"))
                assertTrue(tasks.claim(id, "fixture"))
                assertTrue(tasks.finish(id, "ready", "回答里的核验标记", evidence))
                return id
            }
            val first = ready()
            val second = ready()
            val epoch = OnDemandBrowser.generation
            val checked = CountDownLatch(1)
            val delivered = async(Dispatchers.IO) {
                tasks.deliver(first, rendered = true) {
                    val current = OnDemandBrowser.generation == epoch
                    checked.countDown()
                    check(releaseCommit.await(10, TimeUnit.SECONDS))
                    current
                }
            }
            assertTrue(checked.await(5, TimeUnit.SECONDS))
            val closing = CountDownLatch(1)
            val closed = async(Dispatchers.IO) {
                closing.countDown()
                OnDemandBrowser.closeAll()
            }
            try {
                assertTrue(closing.await(5, TimeUnit.SECONDS))
                assertNull(withTimeoutOrNull(250) { closed.await(); true })
            } finally {
                releaseCommit.countDown()
            }
            assertNotNull(delivered.await())
            closed.await()
            assertEquals("done", tasks.one(first)?.state)
            assertTrue(OnDemandBrowser.generation != epoch)
            assertNotNull(tasks.deliver(second, rendered = true) { OnDemandBrowser.generation == epoch })
            val rejected = requireNotNull(tasks.one(second))
            assertEquals("failed", rejected.state)
            assertEquals("[]", rejected.evidence)
            assertFalse("核验标记" in rejected.answer)
        } finally {
            releaseCommit.countDown()
            store.close()
            context.deleteDatabase(database)
        }
    }

    @Test fun placeholderNeverEnablesBrowserAndBackupsNeverExportDevicePreferences() = runBlocking {
        val namespace="browser-upgrade-"+System.nanoTime()
        val store=Store(context,namespace+".db")
        try {
            store.setPreference(ToolRegistry.PREF,"""{"browser":true,"rev-browser":"placeholder"}""")
            val registry=ToolRegistry(store)
            val initial=registry.snapshot()
            assertFalse(initial.browser)
            assertEquals(1,initial.browserMaxPages)
            assertTrue(initial.browserAutoRepair)
            assertTrue(registry.targets().none { it.id=="browser" })
            registry.setBrowserMaxPages(3)
            registry.setBrowserAutoRepair(false)
            registry.setSwitch("browser",true)
            assertTrue(registry.snapshot().browser)
            assertEquals(3,registry.snapshot().browserMaxPages)
            assertFalse(registry.snapshot().browserAutoRepair)
            assertTrue(registry.targets().single().revision!="placeholder")
            val vault=ModelVault(context,namespace,store)
            store.add(listOf(Friend("reader","读者","喜欢读书。")),false)
            val backup=BackupRepository(store,vault)
            for (id in listOf(null,"reader")) backup.export(id).use {
                assertFalse(it.root["preferences"].asJsonObject.has(ToolRegistry.PREF))
                assertFalse("browser-enabled-v1" in it.root.toString())
            }
            registry.setSwitch("browser",false)
            assertTrue(registry.targets().isEmpty())
        } finally {
            store.close()
            context.deleteDatabase(namespace+".db")
        }
    }

    @Test fun workerCanExplainAShellAndClosingAllInvalidatesOnlyRenderedWork() = runBlocking {
        val namespace="browser-worker-"+System.nanoTime()
        val store=Store(context,namespace+".db")
        val vault=ModelVault(context,namespace,store)
        val previousClient=AppServices.createTextClient
        val previousSource=AppServices.researchSource
        val previousNetwork=ToolRegistry.network
        val url="https://article.example/report"
        var shell=true
        val modelInputs=mutableListOf<String>()
        try {
            AppServices.researchSource=null
            AppServices.createTextClient={object:TextChatClient {
                override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
                    val input=request.researchNote() ?: request.messages.last().content
                    modelInputs.add(input)
                    return TextChatResult.Success(if("请回到恋叙前台" in input) "这页要等你回到前台再读。" else "核验标记在正文里。")
                }
            }}
            ToolRegistry.network=object:ToolboxApi by previousNetwork {
                override suspend fun read(url:String):List<ResearchEvidence> {
                    if(shell) throw StaticPageNeedsBrowser(url)
                    return listOf(ResearchEvidence("公开文章",url,"网页正文：核验标记"))
                }
            }
            val registry=ToolRegistry(store)
            registry.setSwitch("read",true)
            registry.setSwitch("browser",true)
            store.add(listOf(Friend("reader","读者","喜欢读书。")),false)
            vault.save(ModelConfig("model","聊天","custom","https://example.invalid","fixture"),"fixture-secret")
            vault.setPurpose(ModelPurpose.CHAT,"model")
            val tasks=ResearchTasks(store)
            suspend fun dispatch():String {
                val target=registry.targets().single{it.id=="read"}
                val stamp=ResearchRuntime.admissionStamp(store,requireNotNull(ModelAccess(vault).researchCredential()).stamp,target)
                val ledger=ChatLedger(store)
                val turn=ledger.begin("reader","帮我读正文","model")
                val id=tasks.submit(turn,url,target.id,stamp){true}
                assertTrue(ledger.finish(turn.id,turn.attempt,"我看看。"))
                return id
            }
            val background=dispatch()
            assertTrue(ResearchRuntime.run(store,vault,background))
            val reply=requireNotNull(tasks.one(background))
            assertEquals("done",reply.state)
            assertTrue("前台" in reply.answer)
            assertEquals("[]",reply.evidence)
            assertEquals(0,OnDemandBrowser.openPages.value)

            val delayed=dispatch()
            OnDemandBrowser.closeAll()
            assertTrue(ResearchRuntime.run(store,vault,delayed,allowBrowser=true))
            assertEquals("cancelled",tasks.one(delayed)?.state)
            assertEquals("[]",tasks.one(delayed)?.evidence)
            assertTrue(registry.snapshot().browser)

            shell=false
            val static=dispatch()
            OnDemandBrowser.closeAll()
            assertTrue(ResearchRuntime.run(store,vault,static))
            val published=requireNotNull(tasks.one(static))
            assertEquals("done",published.state)
            assertTrue(ResearchEvidence.decode(published.evidence).single().excerpt.startsWith("网页正文："))
            assertTrue(modelInputs.any { "核验标记" in it })
            assertEquals(0,OnDemandBrowser.openPages.value)
        } finally {
            AppServices.createTextClient=previousClient
            AppServices.researchSource=previousSource
            ToolRegistry.network=previousNetwork
            vault.delete("model")
            store.close()
            context.deleteDatabase(namespace+".db")
        }
    }
}
