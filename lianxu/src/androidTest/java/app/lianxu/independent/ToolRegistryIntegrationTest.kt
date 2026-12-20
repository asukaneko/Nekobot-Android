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
    @Volatile private var reviewPrefix=""
    private val reviews=CopyOnWriteArrayList<Pair<String,String>>()
    private val replyGuides=CopyOnWriteArrayList<String>()
    private val answers=CopyOnWriteArrayList<String>()
    private val notes=CopyOnWriteArrayList<String>()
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
            val note=request.researchNote()
            // 同轮查资料：结果只通过原生 tool 消息回到这一轮，不再额外追加 system 便签。
            val inlineMsgs=request.messages.filter{it.role=="tool"&&it.content.startsWith("{")}
                .mapNotNull{msg->runCatching{JSONObject(msg.content)}.getOrNull()
                    ?.takeIf{it.has("queries")&&it.has("status")}?.let{msg to it}}
            if(inlineMsgs.isNotEmpty()){
                assertNull("同轮查资料结果不应再塞进 system 消息", note)
                // 调用与结果一一对应：每条工具结果都带调用编号，名字都是查资料工具，编号互不相同。
                check(inlineMsgs.all{it.first.name==ResearchRuntime.TOOL})
                check(inlineMsgs.map{it.first.toolCallId}.toSet().size==inlineMsgs.size)
                val facts=inlineMsgs.joinToString("\n"){it.second.optString("material")}
                val statuses=inlineMsgs.map{it.second.optString("status")}.toSet()
                if(searchArticles){
                    check(config.id=="fixture")
                    assertTrue(ResearchReply.POINTS in facts)
                    assertFalse(system.contains("按每条资料的证据标记作答"))
                    replyGuides+=system
                    notes+=facts
                    answers+=request.messages.last{it.role=="user"}.content
                }
                return TextChatResult.Success(when{
                    bodyOnlyFact.isNotBlank() && bodyOnlyFact in facts->bodyOnlyFact
                    northFact in facts && southFact in facts->northFact+" 南店那份已撤销。"
                    northFact in facts->northFact
                    statuses.any{it in setOf("offline","unavailable","stopped")}->"这会儿查不了，等我回头再看。"
                    else->"目前只有活动摘要。"
                })
            }
            if(searchArticles && note!=null){
                check(config.id=="fixture")
                assertTrue(ResearchReply.POINTS in note)
                assertFalse(system.contains("按每条资料的证据标记作答"))
                replyGuides+=system
                notes+=note
                answers+=request.messages.last{it.role=="user"}.content
                return TextChatResult.Success(if(bodyOnlyFact in note)bodyOnlyFact else "目前只有活动摘要。")
            }
            if(searchArticles && system.startsWith("[research.review]")){
                check(config.id=="helper-article")
                reviews+=system to request.messages.last().content
                return TextChatResult.Success(reviewPrefix+"读原文："+requestedArticle)
            }
            if(system.startsWith("[research.review]")||note!=null){
                val facts=if(note!=null)note else request.messages.last().content
                check(northFact in facts)
                return TextChatResult.Success(northFact)
            }
            val ask=request.latestUserText()
            val lookup=request.tools.singleOrNull{toolNameOf(it)==ResearchRuntime.TOOL}
            if(lookup!=null){
                val sources=JSONObject(Gson().toJson(lookup)).getJSONObject("function").getJSONObject("parameters")
                    .getJSONObject("properties").getJSONObject("source").getJSONArray("enum")
                offered+=(0 until sources.length()).map(sources::getString).toSet()
                // 同一轮问两家店：一次发出两个调用，各查各的来源。
                if("北店" in ask && "南店" in ask){
                    fun args(id:String,q:String)=JSONObject().put("source",id).put("question",q).toString()
                    return TextChatResult.Success("",listOf(
                        ChatToolCall("dispatch-"+northId.take(8),ResearchRuntime.TOOL,args(northId,"北店营业时间")),
                        ChatToolCall("dispatch-"+southId.take(8),ResearchRuntime.TOOL,args(southId,"南店营业时间"))))
                }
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
                    requireNotNull(publicEvidence("过往活动",otherArticle,"去年的目录。","搜索结果")),
                    requireNotNull(publicEvidence("本期书展",article,"原文里有楼层。","搜索结果"))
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
                // 南北各给不同地址：同轮双调用各自的来源按地址区分，不会互相覆盖。
                val url=if(endpoint==south)"https://example.org/south/notice" else "https://example.org/schedule"
                return listOf(ResearchEvidence("书店公告",url,fact))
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
                        val backup = "research-" + task.id
                        // An offline AVD may leave the network fallback queued after foreground delivery.
                        val delivered = ResearchTasks(store).list().singleOrNull { it.id == task.id }
                        if (delivered != null && !delivered.running && delivered.message > 0 &&
                            manager.getWorkInfosForUniqueWork(backup).get(5,java.util.concurrent.TimeUnit.SECONDS)
                                .any { it.state == androidx.work.WorkInfo.State.ENQUEUED }) {
                            manager.cancelUniqueWork(backup).result.get(5,java.util.concurrent.TimeUnit.SECONDS)
                        }
                        for(name in listOf(backup,"research-receipt-"+task.id)){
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
        send("帮我查南店营业时间",waitForCompletion=false)
        ui.waitUntil(15000){started.isCompleted}
        runBlocking{registry.enablePlugin(southId.substringBefore('.'),false)}
        release.complete(Unit)
        ui.waitUntil(30000){turnOf("帮我查南店营业时间")?.let{it.state!=TurnState.PENDING}==true}
        assertEquals(TurnState.COMPLETED,turnOf("帮我查南店营业时间")?.state)
        ui.waitUntil(20000){returned.isCompleted && vm.researchRows.any{it.backend==southId&&it.state=="cancelled"&&it.message>0}}
        val cancelled=vm.researchRows.single{it.backend==southId}
        assertTrue(ResearchEvidence.decode(cancelled.evidence).isEmpty())
        assertFalse(vm.messages.any{southFact in it.text})
        assertEquals(listOf(north to "北店营业时间",south to "南店营业时间"),queried.toList())
        send("还在吗")
        assertEquals(setOf(northId),offered.last())
    }

    /** 同一轮里两个插件各查各的：两条工具结果按调用编号一一回来，各自的来源不串味，角色一次答完。 */
    @Test fun twoPluginsAnswerInOneTurnWithOneReceiptPerCall(){
        runBlocking{
            store.setPreference(ReplyDelay.KEY,"0")
            northId=registry.addPlugin("北店书讯",north).id+".search_public"
            southId=registry.addPlugin("南店书讯",south).id+".search_public"
            // 南店本轮不设卡：两个调用都要一次跑完，不能让南店在门上等。
            release.complete(Unit)
        }
        ui.runOnIdle{vm.open("chat","seed-lin")}
        val text="帮我查北店和南店营业时间"
        send(text)
        // 同一行挂两家各自的来源：北店那条是现行安排，南店那条是已撤销的旧资料。
        ui.waitUntil(30000){vm.researchRows.any{it.state=="done"&&it.message>0}}
        val row=vm.researchRows.single{it.state=="done"&&it.message>0}
        val urls=ResearchEvidence.decode(row.evidence).map{it.url}.toSet()
        assertEquals(setOf("https://example.org/schedule","https://example.org/south/notice"),urls)
        val reply=vm.messages.single{it.id==row.message}.text
        assertTrue(northFact in reply)
        assertTrue("撤销" in reply)
        assertFalse(southFact in reply)
        // 两个调用各有一张回执：都是成功，调用编号互不相同，不多也不少。
        val userId=vm.messages.last{it.friendId=="seed-lin"&&it.mine&&it.text==text}.id
        val turn=vm.turns.single{it.friendId=="seed-lin"&&it.userMessageId==userId}
        val receipts=ChatToolJournal.read(store.readableDatabase,turn.id)
        assertEquals(2,receipts.size)
        assertTrue(receipts.all{it.state=="success"&&it.tool==ResearchRuntime.TOOL})
        assertEquals(2,receipts.map{it.id}.toSet().size)
        assertEquals(setOf(northId,southId),offered.last())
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
            store.savePersona(UserPersona(address="阿明"))
            store.updateRolePrompts("seed-lin"){
                it.copy(characterDefinition="{{char}}爱逛独立书展，常和{{user}}分享见闻。",expression="自然口语、带点轻快感。")
            }
            registry.configure("tavily","fixture-unused-search")
            registry.configure("bocha","fixture-selected-search")
            registry.setSwitch("search",true)
            registry.setSwitch("read",true)
            val vault=ModelVault(store.applicationContext,fixture.namespace,store)
            vault.save(vault.list().first().copy(id="helper-article",name="书展核对助手"),"fixture-helper-article")
            vault.setPurpose(ModelPurpose.RESEARCH,"helper-article")
        }
        ui.runOnIdle{vm.open("chat","seed-lin")}
        fun original(n:Int)="请重新查并核对书展地点，第"+n+"次：只告诉我核对码和展览所在的楼层。"
        fun runTurn(n:Int):ResearchTask{
            send(original(n))
            ui.waitUntil(30000){vm.researchRows.count{it.backend=="search"&&it.state=="done"&&it.message>0}==n}
            return vm.researchRows.filter{it.backend=="search"&&it.state=="done"}.maxBy{it.message}
        }

        // Model outputs a draft summary followed by a standalone trailing 读原文：URL line.
        reviewPrefix="初步整理：搜索结果提到原文里有楼层，点开确认。\n"
        requestedArticle=article
        val first=runTurn(1)
        // 多页检索用实际搜索、取页与读成次数；followed 只管旧单次追查路径。
        val progress=ResearchProgress.decode(first.progress)
        assertEquals(1,progress.searches)
        assertEquals(1,progress.tries)
        assertEquals(1,progress.pages)
        assertEquals(4,first.steps)
        assertEquals(listOf(article),readUrls.toList())
        assertTrue("读原文：" in reviews.single().first)
        assertTrue(article in reviews.single().second && otherArticle in reviews.single().second && bodyOnlyFact !in reviews.single().second)
        assertTrue("公开书展地点" in reviews.single().second)
        assertTrue(original(1) in reviews.single().second)
        val full="网页正文："+bodyOnlyFact
        val summary="原文里有楼层。"
        assertTrue(full in notes.single() && summary !in notes.single())
        assertFalse("读原文：" in notes.single())
        assertTrue("爱逛独立书展，常和阿明分享见闻。" in replyGuides.first())
        assertTrue("自然口语、带点轻快感。" in replyGuides.first())
        val facts=ResearchEvidence.decode(first.evidence)
        assertEquals(listOf(article),facts.map{it.url})
        assertEquals(full,facts.single().excerpt)
        ui.onNodeWithTag("reply-receipt-"+first.message).performScrollTo().performClick()
        ui.onNodeWithText(full).performScrollTo().assertIsDisplayed()
        ui.onNodeWithTag("receipt-close").performClick()

        // The helper proposes a valid HTTPS address that was absent from its candidates.
        reviewPrefix=""
        requestedArticle="https://example.org/not-offered"
        val outside=runTurn(2)
        val outsideProgress=ResearchProgress.decode(outside.progress)
        assertEquals(1,outsideProgress.searches)
        assertEquals(0,outsideProgress.tries)
        assertEquals(0,outsideProgress.pages)
        assertFalse(outsideProgress.reused)
        assertTrue(ResearchEvidence.decode(outside.evidence).none { it.url==requestedArticle })
        assertEquals(3,outside.steps)
        assertTrue(summary in notes[1] && bodyOnlyFact !in notes[1])
        assertFalse("读原文：" in notes[1])

        runBlocking {registry.setSwitch("read",false)}
        requestedArticle=article
        val disabled=runTurn(3)
        assertFalse(disabled.followed)
        assertEquals(3,disabled.steps)
        assertFalse("读原文：" in reviews[2].first)
        assertTrue(summary in notes[2] && bodyOnlyFact !in notes[2])
        assertTrue(ResearchEvidence.decode(disabled.evidence).all{it.excerpt.startsWith("搜索结果")})
        assertEquals(listOf(article),readUrls.toList())
        assertEquals(List(3){"bocha"},searched.map{it.first})
        assertEquals(List(3){"公开书展地点"},searchQueries.toList())
        assertTrue(searchQueries.none { "只告诉我核对码" in it })
        answers.forEachIndexed { index, input ->
            assertTrue(original(index+1) in input)
            assertTrue((1..3).filter { it!=index+1 }.none { original(it) in input })
        }
    }
    private fun send(text:String,waitForCompletion:Boolean=true){
        ui.waitUntil(15000){vm.isReadingChat("seed-lin")&&vm.chatInputAvailable&&!vm.summaryGuard("seed-lin",false).sendBlocked}
        ui.onNodeWithTag("message-input").performTextReplacement(text)
        val send=ui.onNodeWithTag("send-message")
        ui.waitUntil(8000){runCatching{send.assertIsEnabled()}.isSuccess}
        send.performSemanticsAction(SemanticsActions.OnClick)
        if(!waitForCompletion)return
        ui.waitUntil(30000){turnOf(text)?.let{it.state!=TurnState.PENDING}==true}
        assertEquals(TurnState.COMPLETED,turnOf(text)?.state)
    }
    private fun turnOf(text:String):ChatTurn? {
        val id=vm.messages.lastOrNull{it.friendId=="seed-lin"&&it.mine&&it.text==text}?.id ?: return null
        return vm.turns.singleOrNull{it.friendId=="seed-lin"&&it.userMessageId==id}
    }
}
