package app.lianxu.independent

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** v2.0.4 memory semantic search, explicit trigger/cancel/cache and offline similar-memory page stack. */
class V204MemorySemanticUiTest {
    @get:Rule(order=0) val fixture=MockChatFixture()
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private val role="seed-lin"
    private lateinit var vm:AppState
    private val embedding=ModelConfig("v204-sem-embed","合成语义向量","custom","https://example.invalid/v1","mock-embed",64000,2048,embedding=true)

    private class Immediate(private val vector:DoubleArray=doubleArrayOf(1.0,0.0)):MemoryEmbeddingClient {
        val requests=CopyOnWriteArrayList<List<String>>()
        override suspend fun embed(credential:ModelCredential,texts:List<String>,timeout:Int):List<DoubleArray>{requests+=texts;return texts.map{vector.copyOf()}}
    }
    private class Gated:MemoryEmbeddingClient {
        val requests=CopyOnWriteArrayList<List<String>>()
        @Volatile var block=true
        @Volatile var started=CompletableDeferred<Unit>()
        @Volatile var stopped=CompletableDeferred<Unit>()
        fun arm(){started=CompletableDeferred();stopped=CompletableDeferred()}
        override suspend fun embed(credential:ModelCredential,texts:List<String>,timeout:Int):List<DoubleArray>{
            requests+=texts
            if(block){started.complete(Unit);try{awaitCancellation()}finally{stopped.complete(Unit)}}
            return texts.map{doubleArrayOf(1.0,0.0)}
        }
    }
    private class Releasing:MemoryEmbeddingClient {
        val requests=CopyOnWriteArrayList<List<String>>()
        val started=CompletableDeferred<Unit>()
        val release=CompletableDeferred<Unit>()
        override suspend fun embed(credential:ModelCredential,texts:List<String>,timeout:Int):List<DoubleArray>{
            requests+=texts
            started.complete(Unit)
            release.await()
            return texts.map{doubleArrayOf(1.0,0.0)}
        }
    }
    private fun app():AppState{
        lateinit var value:AppState
        ui.activityRule.scenario.onActivity{value=ViewModelProvider(it)[AppState::class.java]}
        vm=value;ui.waitUntil(20_000){vm.ready}
        return vm
    }
    private fun waitTag(tag:String,timeout:Long=10_000)=ui.waitUntil(timeout){runCatching{ui.onNodeWithTag(tag).assertExists();true}.getOrDefault(false)}
    private fun configure(){
        val vault=ModelVault(context,fixture.namespace)
        vault.save(embedding,"synthetic-only");vault.setPurpose(ModelPurpose.EMBEDDING,embedding.id)
    }
    private suspend fun evidence():MemoryEvidence{
        val ledger=ChatLedger(vm.processing.store)
        val t=ledger.begin(role,"合成来源原话","fixture")
        check(ledger.finish(t.id,t.attempt,"好"))
        val src=vm.processing.sources(role).last()
        return MemoryEvidence(src.source,"user",src.user.text,src.user.text,src.user.created,src.zone)
    }
    private fun seedAndCache(rows:List<StoredMemory>,vectors:Map<String,DoubleArray>)=runBlocking{
        vm.processing.tx{db->rows.forEach{vm.processing.saveMemory(db,it)}}
        val credential=requireNotNull(vm.modelAccess.credential(ModelPurpose.EMBEDDING))
        val index=MemoryVectorIndex(vm.processing,vm.modelAccess)
        vm.processing.tx{db->rows.forEach{m->MemoryVectorStore.put(db,role,m.id,credential.stamp,index.fingerprint(m),vectors.getValue(m.id))}}
        vm.refreshProcessing()
    }
    private fun openBrowse(){
        ui.runOnIdle{vm.open("processing-role",role)}
        waitTag("memory-timeline")
        ui.waitUntil(8000){vm.vectorBackfillStates.value[role]?.let{it.configured&&it.indexed>0}==true}
    }
    private fun thirtyMemories():Pair<List<StoredMemory>,Map<String,DoubleArray>> = runBlocking{
        val ev=evidence()
        val base=1_800_000_000_000L
        val rows=(0 until 40).map{index->
            val id="mem-${index.toString().padStart(3,'0')}"
            val her=index in setOf(2,7,25,31,36)
            val core=index in setOf(5,10,20,32)
            StoredMemory(id,role,MemoryCategory.STATE_FACT,"合成语义记忆 $index",manual=!her,core=core,about=MemoryAbout.USER,evidence=if(her)listOf(ev) else emptyList(),createdAt=base+index)
        }
        val vectors=rows.associate{m->
            val index=m.id.substringAfterLast('-').toInt()
            m.id to if(index<=34)doubleArrayOf(cos(index*PI/180),sin(index*PI/180)) else doubleArrayOf(-1.0,0.0)
        }
        rows to vectors
    }

    @Test fun literalEmptySuggestsSemanticSearchThenFourTabsFilterBeforeTopThirtyAndReuseCache(){
        app();configure()
        val (rows,vectors)=thirtyMemories()
        val fake=Immediate();ui.runOnIdle{vm.vectorEmbeddingClient=fake;vm.vectorNetworkMetered={false}}
        seedAndCache(rows,vectors)
        openBrowse()
        waitTag("memory-search-semantic-toggle")
        ui.onNodeWithText("字面").assertExists()
        ui.onNodeWithTag("memory-search").performTextInput("zzz")
        waitTag("memory-semantic-try")
        ui.onNodeWithText("试试按意思搜「zzz」›").assertExists()
        assertTrue(fake.requests.isEmpty())
        ui.onNodeWithTag("memory-semantic-try").performClick()
        ui.waitUntil(5000){fake.requests.size==1}
        assertEquals(listOf(listOf("zzz")),fake.requests.toList())
        ui.waitUntil(8000){ui.onAllNodesWithTag("memory-score-mem-000",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithText("按意思").assertExists()
        ui.onNodeWithTag("memory-score-mem-000",useUnmergedTree=true).assertExists()
        ui.onAllNodesWithText("100% 相关",useUnmergedTree=true).onFirst().assertExists()
        ui.onNodeWithTag("memory-list").performScrollToNode(hasTestTag("memory-mem-029"))
        ui.onNodeWithTag("memory-mem-029").assertExists()
        assertEquals("tabs must not issue new embedding requests",1,fake.requests.size)

        ui.onNodeWithTag("memory-filter-core").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("memory-mem-005").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("memory-list").performScrollToNode(hasTestTag("memory-mem-032"))
        ui.onNodeWithTag("memory-score-mem-032",useUnmergedTree=true).assertExists()
        assertTrue(ui.onAllNodesWithTag("memory-mem-000").fetchSemanticsNodes().isEmpty())
        assertEquals(1,fake.requests.size)

        ui.onNodeWithTag("memory-tab-hers").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("memory-mem-002").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("memory-list").performScrollToNode(hasTestTag("memory-mem-031"))
        ui.onNodeWithTag("memory-score-mem-031",useUnmergedTree=true).assertExists()
        assertTrue("below-threshold her memory stays hidden",ui.onAllNodesWithTag("memory-mem-036").fetchSemanticsNodes().isEmpty())
        assertEquals(1,fake.requests.size)

        ui.onNodeWithTag("memory-tab-mine").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("memory-mem-000").fetchSemanticsNodes().isNotEmpty()}
        assertTrue(ui.onAllNodesWithTag("memory-mem-002").fetchSemanticsNodes().isEmpty())
        assertEquals(1,fake.requests.size)

        ui.onNodeWithTag("memory-tab-all").performClick()
        ui.onNodeWithTag("memory-list").performScrollToNode(hasTestTag("memory-mem-000"))
        ui.onNodeWithTag("memory-mem-000").assertExists()
        assertEquals(1,fake.requests.size)
    }

    @Test fun semanticModeOnlyRequestsOnKeyboardSearchNotPerKeyAndToggleRestoresLiteral(){
        app();configure()
        val rows=(0 until 4).map{i->StoredMemory("kw-$i",role,MemoryCategory.STATE_FACT,"开心记忆 $i",manual=true,about=MemoryAbout.USER,createdAt=1_800_000_000_000L+i)}
        val vectors=rows.associate{it.id to doubleArrayOf(1.0,0.0)}
        val fake=Immediate();ui.runOnIdle{vm.vectorEmbeddingClient=fake;vm.vectorNetworkMetered={false}}
        seedAndCache(rows,vectors)
        openBrowse()
        waitTag("memory-search-semantic-toggle")
        ui.onNodeWithTag("memory-search-semantic-toggle").performClick()
        ui.onNodeWithText("按意思").assertExists()
        assertTrue(fake.requests.isEmpty())
        ui.onNodeWithTag("memory-search").performTextInput("开心")
        ui.waitForIdle()
        assertTrue("typing must not launch semantic requests",fake.requests.isEmpty())
        ui.onNodeWithTag("memory-search").performImeAction()
        ui.waitUntil(8000){fake.requests.size==1&&ui.onAllNodesWithTag("memory-score-kw-0",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}
        assertEquals(listOf(listOf("开心")),fake.requests.toList())
        ui.onNodeWithTag("memory-search-semantic-toggle").performClick()
        ui.onNodeWithText("字面").assertExists()
        assertEquals(1,fake.requests.size)
        ui.onNodeWithTag("memory-search-clear").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("memory-kw-0").fetchSemanticsNodes().isNotEmpty()&&ui.onAllNodesWithTag("memory-score-kw-0",useUnmergedTree=true).fetchSemanticsNodes().isEmpty()}
    }

    @Test fun editingOrClearingQueryAndLeavingCancelInFlightSearch(){
        app();configure()
        val rows=(0 until 3).map{i->StoredMemory("cancel-$i",role,MemoryCategory.STATE_FACT,"取消请求记忆 $i",manual=true,about=MemoryAbout.USER,createdAt=1_800_000_000_000L+i)}
        val vectors=rows.associate{it.id to doubleArrayOf(1.0,0.0)}
        val fake=Gated();ui.runOnIdle{vm.vectorEmbeddingClient=fake;vm.vectorNetworkMetered={false}}
        seedAndCache(rows,vectors)
        openBrowse()
        fun awaitGate(label:String,block:suspend ()->Unit){
            val failure=runCatching{runBlocking{withTimeout(3000){block()}}}.exceptionOrNull()
            if(failure!=null)throw AssertionError("$label requests=${fake.requests}",failure)
        }
        ui.onNodeWithTag("memory-search").performTextInput("zzz")
        waitTag("memory-semantic-try")
        ui.onNodeWithTag("memory-semantic-try").performClick()
        awaitGate("phase1 start"){fake.started.await()}
        ui.onNodeWithTag("memory-search").performTextReplacement("改词")
        ui.waitForIdle()
        awaitGate("phase1 stop"){fake.stopped.await()}
        assertEquals(1,fake.requests.size)
        fake.block=false
        ui.onNodeWithTag("memory-search").performImeAction()
        ui.waitUntil(8000){fake.requests.size==2&&ui.onAllNodesWithTag("memory-score-cancel-0",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}
        assertEquals(listOf("改词"),fake.requests.last())

        fake.block=true;fake.arm()
        ui.onNodeWithTag("memory-search").performTextReplacement("再改")
        ui.waitForIdle()
        ui.onNodeWithTag("memory-search").performImeAction()
        awaitGate("phase2 start"){fake.started.await()}
        ui.onNodeWithTag("memory-search-clear").performClick()
        awaitGate("phase2 stop"){fake.stopped.await()}
        ui.waitUntil(5000){ui.onAllNodesWithTag("memory-score-cancel-0",useUnmergedTree=true).fetchSemanticsNodes().isEmpty()}
        assertEquals(3,fake.requests.size)

        fake.block=true;fake.arm()
        ui.onNodeWithTag("memory-search").performTextInput("离页")
        ui.waitForIdle()
        ui.onNodeWithTag("memory-search").performImeAction()
        awaitGate("phase3 start"){fake.started.await()}
        ui.runOnIdle{vm.open("home")}
        ui.waitUntil(5000){fake.stopped.isCompleted}
        assertEquals(4,fake.requests.size)
        ui.waitUntil(5000){vm.page=="home"}
    }

    @Test fun semanticModePromptBeforeSearchShowsGuideAndOneTapButtonThenLoadingAndHits(){
        app();configure()
        val rows=listOf("guide-0" to "周末散步","guide-1" to "夜晚看星星").mapIndexed{i,pair->
            StoredMemory(pair.first,role,MemoryCategory.STATE_FACT,pair.second,manual=true,about=MemoryAbout.USER,createdAt=1_800_000_000_000L+i)
        }
        val vectors=rows.associate{it.id to doubleArrayOf(1.0,0.0)}
        val fake=Releasing();ui.runOnIdle{vm.vectorEmbeddingClient=fake;vm.vectorNetworkMetered={false}}
        seedAndCache(rows,vectors)
        openBrowse()
        waitTag("memory-search-semantic-toggle")
        ui.onNodeWithTag("memory-search-semantic-toggle").performClick()
        ui.onNodeWithText("按意思").assertExists()
        ui.onNodeWithTag("memory-search").performTextInput("新词")
        ui.waitForIdle()
        assertTrue("typing in semantic mode waits for explicit search",fake.requests.isEmpty())
        ui.onNodeWithText("点键盘搜索，按意思查找「新词」").assertExists()
        ui.onNodeWithText("按意思搜「新词」›").assertExists()
        assertTrue(ui.onAllNodesWithText("没有找到「新词」相关的记忆").fetchSemanticsNodes().isEmpty())
        assertTrue(ui.onAllNodesWithTag("memory-guide-0").fetchSemanticsNodes().isEmpty())
        ui.onNodeWithTag("memory-semantic-try").performClick()
        runBlocking{withTimeout(3000){fake.started.await()}}
        assertEquals(listOf(listOf("新词")),fake.requests.toList())
        ui.waitUntil(5000){ui.onAllNodesWithText("正在按意思查找…").fetchSemanticsNodes().isNotEmpty()}
        assertTrue(ui.onAllNodesWithText("没有找到「新词」相关的记忆").fetchSemanticsNodes().isEmpty())
        fake.release.complete(Unit)
        ui.waitUntil(8000){ui.onAllNodesWithTag("memory-score-guide-0",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithText("周末散步").assertExists()
        assertTrue(ui.onAllNodesWithText("正在按意思查找…").fetchSemanticsNodes().isEmpty())
    }

    @Test fun similarMemoriesPageShowsLocalHitsAndMaintainsDetailReturnStackWithZeroNetwork(){
        app();configure()
        val rows=listOf("target" to "想去海边看日落","near1" to "海边日落真好看","near2" to "周末去海边散步","near3" to "黄昏的海风很舒服","near4" to "喜欢看落日").mapIndexed{i,pair->
            val (id,text)=pair
            StoredMemory("sim-$id",role,MemoryCategory.EXPERIENCE_MEMORY,text,manual=true,about=MemoryAbout.USER,createdAt=1_800_000_000_000L+(if(i==0)100 else 10-i))
        }
        val vectors=rows.mapIndexed{i,m->m.id to if(i==0)doubleArrayOf(1.0,0.0) else doubleArrayOf(cos(i*10*PI/180),sin(i*10*PI/180))}.toMap()
        val fake=Immediate();ui.runOnIdle{vm.vectorEmbeddingClient=fake;vm.vectorNetworkMetered={false}}
        seedAndCache(rows,vectors)
        openBrowse()
        waitTag("memory-sim-target")
        ui.onNodeWithTag("memory-sim-target").performClick()
        waitTag("memory-similar-entry")
        ui.onNodeWithText("意思相近的回忆 · 4 条 ›").assertExists()
        ui.onNodeWithTag("memory-similar-entry").performClick()
        waitTag("memory-similar-page")
        ui.onNodeWithTag("memory-similar-anchor").assert(hasText("想去海边看日落"))
        ui.waitUntil(8000){ui.onAllNodesWithTag("similar-memory-sim-near1").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("similar-memory-sim-near1").assertExists().performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("memory-edit").fetchSemanticsNodes().isNotEmpty()&&ui.onAllNodesWithText("海边日落真好看").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("back").performClick()
        waitTag("memory-similar-page")
        ui.waitUntil(8000){ui.onAllNodesWithTag("similar-memory-sim-near2").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("similar-memory-sim-near2").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithText("周末去海边散步").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("back").performClick()
        waitTag("memory-similar-page")
        ui.onNodeWithTag("back").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithText("想去海边看日落").fetchSemanticsNodes().isNotEmpty()&&ui.onAllNodesWithTag("memory-similar-entry").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("back").performClick()
        waitTag("memory-timeline")
        assertTrue("offline similar recall must never call embedding",fake.requests.isEmpty())
    }
}
