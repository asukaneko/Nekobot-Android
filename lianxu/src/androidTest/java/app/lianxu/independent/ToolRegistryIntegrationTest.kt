package app.lianxu.independent

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import com.google.gson.Gson
import java.io.ByteArrayOutputStream
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*

/** The app chooses a registered source and dispatches it through its real chat runtime. Only the remote peers are simulated. */
class ToolRegistryIntegrationTest {
    private val north="https://example.org/north/mcp"
    private val south="https://example.org/south/mcp"
    private val northFact="城北书店周日十点开门。"
    private val southFact="已撤销的旧南店资料"
    private lateinit var northId:String
    private lateinit var southId:String
    private val queried=CopyOnWriteArrayList<Pair<String,String>>()
    private val offered=CopyOnWriteArrayList<Set<String>>()
    private val started=CompletableDeferred<Unit>()
    private val release=CompletableDeferred<Unit>()
    private val returned=CompletableDeferred<Unit>()
    private var searchGate=false
    private var searchArticles=false
    private val article="https://example.org/events/bookfair"
    private val otherArticle="https://example.org/events/archive"
    private val bodyOnlyFact="核对码青铜松果，展览在二层阅览室。"
    @Volatile private var requestedArticle=""
    private val reviews=CopyOnWriteArrayList<Pair<String,String>>()
    private val answers=CopyOnWriteArrayList<String>()
    private val readUrls=CopyOnWriteArrayList<String>()
    private val searchQueries=CopyOnWriteArrayList<String>()
    private val searched=CopyOnWriteArrayList<Pair<String,String>>()
    private val searchOnMain=CopyOnWriteArrayList<Boolean>()
    private lateinit var previous:ToolboxApi
    private var previousSource:ResearchSource?=null

    @get:Rule(order=0) val fixture=MockChatFixture(clientFactory={object:TextChatClient{
        override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult{
            syntheticCompanionStage(request)?.let{return it}
            val system=request.messages.first().content
            if(searchArticles && system.startsWith("[research.review]")){
                check(config.id=="helper-article")
                reviews+=system to request.messages.last().content
                return TextChatResult.Success("读原文："+requestedArticle)
            }
            if(searchArticles && system.startsWith("[research.reply]")){
                check(config.id=="fixture")
                assertTrue(system.contains("后台工具取得") && system.contains("搜索摘要") && system.contains("网页正文"))
                val input=request.messages.last().content
                answers+=input
                return TextChatResult.Success(if(bodyOnlyFact in input)bodyOnlyFact else "目前只有活动摘要。")
            }
            if(system.startsWith("[research.review]")||system.startsWith("[research.reply]")){
                check(northFact in request.messages.last().content)
                return TextChatResult.Success(northFact)
            }
            val ask=request.latestUserText()
            val lookup=request.tools.singleOrNull{toolNameOf(it)==ResearchRuntime.TOOL}
            if(lookup!=null){
                val sources=JSONObject(Gson().toJson(lookup)).getJSONObject("function").getJSONObject("parameters")
                    .getJSONObject("properties").getJSONObject("source").getJSONArray("enum")
                offered+=(0 until sources.length()).map(sources::getString).toSet()
                val id=when{searchArticles && "核对书展" in ask->"search";"北店营业" in ask->northId;"南店营业" in ask->southId;else->null}
                if(id!=null){
                    val question=when {id=="search"->"公开书展地点";id==northId->"北店营业时间";else->"南店营业时间"}
                    val args=JSONObject().put("source",id).put("question",question)
                    return TextChatResult.Success("",listOf(ChatToolCall("dispatch-"+id.take(8),ResearchRuntime.TOOL,args.toString())))
                }
            }
            return TextChatResult.Success("我在。")
        }
    }},wrapFinalReply=false)
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()
    private lateinit var vm:AppState
    private lateinit var store:Store
    private lateinit var registry:ToolRegistry

    @Before fun prepare(){
        previous=ToolRegistry.network
        previousSource=AppServices.researchSource
        AppServices.researchSource=null
        ToolRegistry.network=object:ToolboxApi{
            override suspend fun search(provider:String,key:String,question:String):List<ResearchEvidence>{
                searchOnMain+=(android.os.Looper.myLooper()==android.os.Looper.getMainLooper())
                searched+=provider to key
                searchQueries+=question
                if(searchGate){started.complete(Unit);release.await()}
                if(searchArticles)return listOf(
                    requireNotNull(publicEvidence("过往活动",otherArticle,"去年的目录。","搜索摘要（未读原文）")),
                    requireNotNull(publicEvidence("本期书展",article,"原文里有楼层。","搜索摘要（未读原文）"))
                )
                return listOf(ResearchEvidence("书讯","https://example.org/report","公开摘要"))
            }
            override suspend fun read(url:String):List<ResearchEvidence> {
                check(searchArticles)
                readUrls+=url
                return listOf(requireNotNull(publicEvidence("书展地点公告",url,bodyOnlyFact,"网页正文")))
            }
            override suspend fun inspectMcp(endpoint:String)=listOf("search_public")
            override suspend fun queryMcp(endpoint:String,tool:String,question:String):List<ResearchEvidence>{
                check(tool=="search_public")
                queried+=endpoint to question
                if(endpoint==south){
                    started.complete(Unit)
                    // A remote peer can still return after local cancellation.
                    withContext(NonCancellable){release.await();returned.complete(Unit)}
                }
                val fact=if(endpoint==south)southFact else northFact
                return listOf(ResearchEvidence("书店公告","https://example.org/schedule",fact))
            }
        }
        ui.activityRule.scenario.onActivity{vm=ViewModelProvider(it)[AppState::class.java]}
        ui.waitUntil(20000){vm.ready}
        store=vm.processing.store
        registry=ToolRegistry(store)
    }
    @After fun restore(){
        release.complete(Unit)
        try {
            if(::store.isInitialized) runBlocking {
                withTimeout(30000){
                    val ledger=ChatLedger(store)
                    while(ledger.all().any{it.state==TurnState.PENDING}) delay(50)
                    val manager=androidx.work.WorkManager.getInstance(store.applicationContext)
                    for(task in ResearchTasks(store).list()){
                        ResearchRuntime.awaitForeground(task.id)
                        // The fallback and notification jobs open their own handle to this fixture's database.
                        for(name in listOf("research-"+task.id,"research-receipt-"+task.id)){
                            while(manager.getWorkInfosForUniqueWork(name).get(5,java.util.concurrent.TimeUnit.SECONDS).any{!it.state.isFinished}) delay(50)
                        }
                    }
                }
            }
        } finally {
            ToolRegistry.network=previous
            AppServices.researchSource=previousSource
        }
    }

    @Test fun sealedAndKeylessArchivesKeepDeviceRegistryPrivateAndRetainDestinationSettings()=runBlocking{
        val backup=vm.backup
        val pw={ "synthetic-archive-passphrase".toCharArray() }
        val searchKey="fixture-source-search-token"
        registry.configure("bocha",searchKey)
        registry.setSwitch("search",true)
        val plugin=registry.addPlugin("来源端点",north)
        val stored=store.preference(ToolRegistry.PREF,"")
        assertFalse(stored.contains(searchKey))
        val cipher=JSONObject(stored).getString("key-bocha")
        assertTrue(cipher.isNotBlank())
        val archives=listOf(false,true).map{keys->
            val bytes=ByteArrayOutputStream()
            backup.export(includeKeys=keys,password=if(keys)pw() else null).use{out->BackupArchive.write(out.root,out.files,bytes)}
            keys to bytes.toByteArray()
        }
        registry.removePlugin(plugin.id)
        registry.configure("bocha","")
        registry.configure("tavily","fixture-device-key")
        registry.addPlugin("接收本机",south)
        val local=registry.snapshot()
        for((keys,bytes) in archives){
            BackupArchive.read(bytes.inputStream()).use{pack->
                assertEquals(keys,BackupKeySeal.sealed(pack.root))
                val restored=BackupKeySeal.open(pack.root,if(keys)pw() else null)
                val json=restored.toString()
                assertFalse(restored["preferences"].asJsonObject.has(ToolRegistry.PREF))
                for(sensitive in listOf(north,plugin.id,searchKey,cipher))assertFalse(json.contains(sensitive))
                assertEquals(keys,json.contains("synthetic-key-only"))
                backup.commit(backup.preview(pack,"REPLACE"),true,password=if(keys)pw() else null)
            }
            assertEquals(local,registry.snapshot())
            registry.testSearch()
            assertEquals("tavily" to "fixture-device-key",searched.last())
        }
    }

    @Test fun lateProviderProbeAfterKeyChangeCannotReturnOldResult()=runBlocking{
        registry.configure("tavily","fixture-probe-old")
        searchGate=true
        val probe=async(Dispatchers.IO){runCatching{registry.testSearch()}}
        try{
            withTimeout(10000){started.await()}
            registry.configure("tavily","fixture-probe-new")
            release.complete(Unit)
            assertTrue(withTimeout(10000){probe.await()}.exceptionOrNull() is IllegalStateException)
            registry.testSearch()
            assertEquals(listOf("tavily" to "fixture-probe-old","tavily" to "fixture-probe-new"),searched.toList())
            registry.setSwitch("search",true)
            val target=registry.targets().single{it.id=="search"}
            withContext(Dispatchers.Main){registry.read(target,"检查发送线程")}
            assertEquals("tavily" to "fixture-probe-new",searched.last())
            assertFalse("decrypt and handoff must leave the calling main thread",searchOnMain.last())
        }finally{release.complete(Unit)}
    }

    @Test fun twoPluginsShareChatDispatcherAndDisabledPluginLosesInFlightAuthority(){
        runBlocking{
            store.setPreference(ReplyDelay.KEY,"0")
            northId=registry.addPlugin("北店书讯",north).id+".search_public"
            southId=registry.addPlugin("南店书讯",south).id+".search_public"
        }
        ui.runOnIdle{vm.open("chat","seed-lin")}
        send("帮我查北店营业时间")
        ui.waitUntil(30000){vm.researchRows.any{it.backend==northId&&it.state=="done"&&it.message>0}}
        val done=vm.researchRows.single{it.backend==northId}
        assertEquals(northFact,vm.messages.single{it.id==done.message}.text)
        ui.onNodeWithTag("reply-receipt-"+done.message).performScrollTo().assertTextContains("书店公告")
        assertEquals(setOf(northId,southId),offered.first())
        send("帮我查南店营业时间")
        ui.waitUntil(15000){started.isCompleted}
        runBlocking{registry.enablePlugin(southId.substringBefore('.'),false)}
        release.complete(Unit)
        ui.waitUntil(20000){returned.isCompleted && vm.researchRows.any{it.backend==southId&&it.state=="cancelled"&&it.message>0}}
        val cancelled=vm.researchRows.single{it.backend==southId}
        assertTrue(ResearchEvidence.decode(cancelled.evidence).isEmpty())
        assertFalse(vm.messages.any{southFact in it.text})
        assertEquals(listOf(north to "北店营业时间",south to "南店营业时间"),queried.toList())
        send("还在吗")
        assertEquals(setOf(northId),offered.last())
    }
    @Test fun retryOfFailureAfterPluginRemovalShowsNoticeAndCreatesNoAttempt(){
        val taskId=runBlocking{
            val backend=registry.addPlugin("旧书讯",north).id
            val ledger=ChatLedger(store)
            val turn=ledger.begin("seed-lin","查旧店","fixture")
            val tasks=ResearchTasks(store)
            val id=tasks.submit(turn,"旧店营业时间",backend+".search_public","fixture-stamp"){true}
            check(ledger.finish(turn.id,turn.attempt,"我帮你查查。"))
            check(tasks.claim(id,"fixture-worker"))
            check(tasks.finish(id,"failed","上次没能连接"))
            check(tasks.deliver(id){true}!=null)
            registry.removePlugin(backend)
            withContext(Dispatchers.Main){vm.refreshChat()}
            id
        }
        ui.runOnIdle{vm.open("chat","seed-lin")}
        ui.onNodeWithTag("research-retry").performScrollTo().performClick()
        ui.waitUntil(5000){"原来的资料来源已不可用" in vm.error}
        ui.onNodeWithText(vm.error).assertIsDisplayed()
        assertEquals(listOf(taskId),runBlocking{ResearchTasks(store).list()}.map{it.id})
        assertTrue(queried.isEmpty())
    }
    @Test fun selectedSearchCanFollowExactlyOneOfferedArticleWhileReadIsEnabled(){
        searchArticles=true
        runBlocking{
            store.setPreference(ReplyDelay.KEY,"0")
            registry.configure("tavily","fixture-unused-search")
            registry.configure("bocha","fixture-selected-search")
            registry.setSwitch("search",true)
            registry.setSwitch("read",true)
            val vault=ModelVault(store.applicationContext,fixture.namespace,store)
            vault.save(vault.list().first().copy(id="helper-article",name="书展核对助手"),"fixture-helper-article")
            vault.setPurpose(ModelPurpose.RESEARCH,"helper-article")
        }
        ui.runOnIdle{vm.open("chat","seed-lin")}
        fun original(n:Int)="请核对书展地点，第"+n+"次：只告诉我核对码和展览所在的楼层。"
        fun runTurn(n:Int):ResearchTask{
            send(original(n))
            ui.waitUntil(30000){vm.researchRows.count{it.backend=="search"&&it.state=="done"&&it.message>0}==n}
            return vm.researchRows.filter{it.backend=="search"&&it.state=="done"}.maxBy{it.message}
        }

        requestedArticle=article
        val first=runTurn(1)
        assertTrue(first.followed)
        assertEquals(4,first.steps)
        assertEquals(listOf(article),readUrls.toList())
        assertTrue("读原文：" in reviews.single().first)
        assertTrue(article in reviews.single().second && otherArticle in reviews.single().second && bodyOnlyFact !in reviews.single().second)
        assertTrue("公开书展地点" in reviews.single().second)
        assertFalse("只告诉我核对码" in reviews.single().second)
        val full="网页正文："+bodyOnlyFact
        val summary="搜索摘要（未读原文）：原文里有楼层。"
        assertTrue(full in answers.single() && summary !in answers.single())
        val facts=ResearchEvidence.decode(first.evidence)
        assertEquals(2,facts.size)
        assertEquals(full,facts.single{it.url==article}.excerpt)
        assertTrue(facts.single{it.url==otherArticle}.excerpt.startsWith("搜索摘要（未读原文）"))
        ui.onNodeWithTag("reply-receipt-"+first.message).performScrollTo().performClick()
        ui.onNodeWithText(full).performScrollTo().assertIsDisplayed()
        ui.onNodeWithTag("receipt-close").performClick()

        // The helper proposes a valid HTTPS address that was absent from its candidates.
        requestedArticle="https://example.org/not-offered"
        val outside=runTurn(2)
        assertFalse(outside.followed)
        assertEquals(3,outside.steps)
        assertTrue(summary in answers[1] && bodyOnlyFact !in answers[1])

        runBlocking {registry.setSwitch("read",false)}
        requestedArticle=article
        val disabled=runTurn(3)
        assertFalse(disabled.followed)
        assertEquals(3,disabled.steps)
        assertFalse("读原文：" in reviews[2].first)
        assertTrue(summary in answers[2] && bodyOnlyFact !in answers[2])
        assertTrue(ResearchEvidence.decode(disabled.evidence).all{it.excerpt.startsWith("搜索摘要（未读原文）")})
        assertEquals(listOf(article),readUrls.toList())
        assertEquals(List(3){"bocha"},searched.map{it.first})
        assertEquals(List(3){"公开书展地点"},searchQueries.toList())
        answers.forEachIndexed { index, input ->
            assertTrue(original(index+1) in input)
            assertTrue((1..3).filter { it!=index+1 }.none { original(it) in input })
        }
    }
    private fun send(text:String){
        ui.waitUntil(15000){vm.isReadingChat("seed-lin")&&vm.chatInputAvailable&&!vm.summaryGuard("seed-lin",false).sendBlocked}
        ui.onNodeWithTag("message-input").performTextReplacement(text)
        val send=ui.onNodeWithTag("send-message")
        ui.waitUntil(8000){runCatching{send.assertIsEnabled()}.isSuccess}
        send.performSemanticsAction(SemanticsActions.OnClick)
        fun submittedTurn():ChatTurn? {
            val id=vm.messages.lastOrNull{it.friendId=="seed-lin"&&it.mine&&it.text==text}?.id ?: return null
            return vm.turns.singleOrNull{it.friendId=="seed-lin"&&it.userMessageId==id}
        }
        ui.waitUntil(30000){submittedTurn()?.let{it.state!=TurnState.PENDING}==true}
        assertEquals(TurnState.COMPLETED,submittedTurn()?.state)
    }
}
