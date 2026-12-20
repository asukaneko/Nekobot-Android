package app.lianxu.independent

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*

/** Real Runner/SQLite with isolated synthetic requests; no provider traffic.
 *  Visible answers are plain text; this fixture explicitly drains a one-turn review AFTER delivery. */
class JointReplyAndroidTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var store:Store;private lateinit var repo:ProcessingRepository;private lateinit var vault:ModelVault
    private lateinit var name:String;private lateinit var scope:CoroutineScope
    private val requests=mutableListOf<TextChatRequest>()
    private val reviewEvents=mutableMapOf<String,JSONObject>()
    private var lastAwaited:Pair<String,Int>?=null
    @Before fun prepare()=runBlocking {
        name="joint-reply-${System.nanoTime()}";store=Store(context,"$name.db");repo=ProcessingRepository(store);vault=ModelVault(context,name)
        store.add(listOf(Friend("a","合成甲","只属于角色设定的简介")),false)
        repo.saveMemoryRules(MemoryRules(reviewRounds=1))
        store.savePersona(UserPersona("合成用户","同学","只属于用户资料的介绍"))
        vault.save(ModelConfig("fake","合成模型","custom","https://example.invalid/v1","fake-model",64000,4096),"synthetic-only")
        vault.setPurpose(ModelPurpose.CHAT,"fake");scope=CoroutineScope(SupervisorJob()+Dispatchers.Default)
    }
    /** Cancel and join before closing the store: the runner's NonCancellable finally still writes. */
    @After fun close(){runBlocking{scope.cancel();scope.coroutineContext[kotlinx.coroutines.Job]?.join()};vault.list().forEach{vault.delete(it.id)};store.close();context.deleteDatabase("$name.db")}
    private fun runner(reply:suspend(TextChatRequest)->TextChatResult):ConversationRunner {
        val client=object:TextChatClient{override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
            requests+=request
            syntheticCompanionStage(request)?.let{return it}
            return reply(request)
        }}
        return ConversationRunner(scope,store,vault,client,repo,MemoryEngine(scope,repo,ModelAccess(vault),client,{}),{},{})
    }
    private suspend fun review(){
        val client=object:TextChatClient{override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult{
            requests+=request
            val rows=JSONArray(request.messages.last{it.role=="user"}.content)
            val records=JSONArray()
            val events=JSONArray()
            for(i in 0 until rows.length()){
                val row=rows.getJSONObject(i)
                val id=row.getInt("source")
                records.put(JSONObject().put("source",id).put("record",JSONObject.NULL))
                reviewEvents[row.getString("用户原话")]?.let{event->
                    event.optJSONArray("evidence")?.optJSONObject(0)?.put("source",id)
                    events.put(event)
                }
            }
            return TextChatResult.Success(JSONObject().put("records",records).put("events",events).toString())
        }}
        ReplyAccounting(store,ModelAccess(vault),client).reviewNow("a")
    }
    private suspend fun done():ChatTurn {
        val turn=withTimeout(10000){while(true){val t=ChatLedger(store).all().lastOrNull();if(t!=null&&(t.id to t.attempt)!=lastAwaited&&t.state!=TurnState.PENDING)return@withTimeout t;delay(10)};error("unreachable")}
        lastAwaited=turn.id to turn.attempt
        // The test waits explicitly so existing score/source assertions still exercise publication.
        // ConversationRunner itself never awaits this review.
        review();return turn
    }
    @Test fun markerOnlyReplyFailsWithInvalidText()=runBlocking{
        val r=runner{TextChatResult.Success("[[lx-followup:30]]")}
        assertTrue(r.send("a","你好"){})
        assertEquals(ChatFailure.REPLY_TEXT_INVALID,done().failure)
    }
    private fun contract(request:TextChatRequest)=request.messages.firstOrNull{"[companion.reply.v1]" in it.content}
    private fun protocolC(request:TextChatRequest)=contract(request)!=null
    private fun source(request:TextChatRequest)=request.currentSourceTurn()
    private fun recorded(request:TextChatRequest)=request.recordTaken()
    private fun combined(request:TextChatRequest,text:String,mutate:(JSONObject)->Unit={}):TextChatResult {
        val input=request.latestUserText()
        val event=JSONObject().put("kind","moment").put("op","set").put("line",input.take(50))
            .put("evidence",JSONArray().put(JSONObject().put("quote",input)))
        mutate(event)
        reviewEvents[input]=event
        return TextChatResult.Success(text)
    }
    @Test fun fullDefaultToolsAt16kKeepPersonaAndDropOptionalRecord()=runBlocking {
        // Extreme-value pressure case, not normal use: at a ~16k window the record field guide cannot fit
        // next to every default tool, so the optional accounting round is dropped and she still replies.
        // 16000/2000 is deliberately not the legacy 16384/2048 pair (the vault lifts that untouched pair
        // to the new 1M/64K default, which this test must not inherit).
        val model=vault.list().single();vault.save(model.copy(contextTokens=16000,outputTokens=2000),"synthetic-only")
        val r=runner{combined(it,"容量验证回复")};assertTrue(r.send("a","你好"){})
        val turn=done();assertEquals("turn ended as ${turn.failure}",TurnState.COMPLETED,turn.state)
        val replyRequests=requests.filter(::protocolC)
        assertEquals(1,replyRequests.size)
        val request=replyRequests.single();val joined=request.messages.joinToString("\n"){it.content}
        assertTrue("只属于角色设定的简介" in joined);assertTrue("只属于用户资料的介绍" in joined)
        assertTrue("[companion.reply.v1]" in joined)
        assertFalse("the optional record guide must be the part that is dropped","[companion.record.v1]" in joined)
        // The dropped guide is the one that carries the learning/relationship field rules.
        assertFalse("the dropped record guide carries usedLearningIds","usedLearningIds" in joined)
        assertFalse("[companion.interpret.v2]" in joined)
        assertFalse("Protocol C reply must not force a JSON envelope",request.jsonObject)
        val tools=request.tools.toString();assertFalse("companion_memory_control" in tools);assertTrue("relation_event_search" in tools)
        assertFalse("no record tool is offered when its guide does not fit",CompanionRecord.NAME in tools)
        assertEquals("容量验证回复",store.messages().single{!it.mine}.text)
    }
    @Test fun ordinaryMessageRepliesBeforePrivateReviewAndRetainsOriginalInput()=runBlocking {
        val r=runner{combined(it,"合成自然回复")};assertTrue(r.send("a","你好"){})
        assertEquals(TurnState.COMPLETED,done().state);assertEquals(2,requests.size)
        // A successful record is folded into a short note: its payload is not dialogue.
        val followUp=requests[1]
        assertFalse(followUp.messages.any{it.role=="tool"&&it.name==CompanionRecord.NAME})
        assertTrue(followUp.messages.any{ReviewBatchModel.HEADING in it.content})
        assertFalse(followUp.messages.any{"[思考语言]" in it.content})
        assertEquals(listOf("你好"),requests.first().messages.filter{it.role=="user"}.map{it.content})
        assertEquals(1,requests.first().messages.sumOf{m->Regex.fromLiteral("[思考语言]").findAll(m.content).count()})
        assertTrue("[思考语言]" in requests.first().messages.last().content)
        assertTrue(requests.first().messages.none{it.thinkingContext})
        assertTrue(requests.first().messages.last().turnContext)
        assertTrue(requests.first().messages.any{"只属于角色设定" in it.content})
        val joined=requests.first().messages.joinToString("\n"){it.content}
        assertTrue("当前权限与交流边界" in joined)
        assertEquals(1,Regex(Regex.escape("只属于角色设定的简介")).findAll(joined).count())
        assertEquals(1,Regex(Regex.escape("[人设与成长]")).findAll(joined).count())
        assertFalse("人设与成长共同规则" in joined)
        assertFalse("viewpoint" in joined)
        assertEquals(1,store.messages().count{it.text=="合成自然回复"})
        assertEquals("你好",CompanionRepository(store).innerWorld("a").traces.single().line)
    }
    @Test fun failedRequestRetriesWithoutExtractingTheSameInputAgain()=runBlocking {
        var fail=true;val r=runner{if(fail)TextChatResult.Failure(ChatFailure.TIMEOUT)else combined(it,"重试成功")}
        assertTrue(r.send("a","合成第一次"){});val first=done();assertEquals(TurnState.FAILED,first.state)
        withTimeout(10000){while("a" in r.sending)delay(10)}
        fail=false;r.retry(first)
        withTimeout(10000){while(ChatLedger(store).all().single().attempt==1)delay(10)}
        assertEquals(TurnState.COMPLETED,done().state);assertEquals(3,requests.size)
        assertEquals(0,requests.count{it.messages.any{m->"[companion.interpret.v2]" in m.content}})
        assertEquals(1,store.messages().count{it.mine})
    }
    @Test fun cancelledReplyNeverBecomesAnActionOrLearning()=runBlocking {
        val started=CompletableDeferred<Unit>();val finish=CompletableDeferred<Unit>()
        val r=runner{request->started.complete(Unit);withContext(NonCancellable){finish.await()};combined(request,"不应保存")}
        assertTrue(r.send("a","合成取消"){});withTimeout(10000){started.await()};r.cancel("a");finish.complete(Unit)
        assertEquals(TurnState.CANCELLED,done().state);delay(50)
        assertTrue(store.messages().none{it.text=="不应保存"})
        assertTrue(CompanionRepository(store).roleContext("a",SourceRef("a",0,0)).actions.isEmpty())
        // Cleanup must really run after a cancel: the role lock and the foreground mark are released.
        withTimeout(5000){while(CompanionRuntime.mutex("a").isLocked||CompanionRuntime.busy("a"))delay(10)}
    }
    @Test fun stagedWriteNeverCommitsWhenTheReplyFails()=runBlocking {
        repo.saveMemoryRules(MemoryRules(immediateWrite=true))
        // The staged write is offered once; whatever follows is the reply round, which fails here.
        // Keying this on the record receipt would loop forever because this fixture never records.
        val r=runner{request->
            if(request.messages.none{it.role=="tool"})TextChatResult.Success("",listOf(ChatToolCall("stage","agent_memory_update","""{"op":"add","target":"","category":"STATE_FACT","about":"USER","content":"失败候选不应保存","evidence":["S1"]}""")))
            else TextChatResult.Failure(ChatFailure.NETWORK)
        }
        assertTrue(r.send("a","合成事实原话"){});assertEquals(TurnState.FAILED,done().state)
        assertEquals(2,requests.size);assertTrue(repo.memories("a").isEmpty())
        assertTrue(store.messages().none{it.text=="失败候选不应保存"})
    }
    @Test fun badAccountingSectionIsIgnoredAndThePlainReplyStillSaves()=runBlocking {
        val r=runner{combined(it,"最终合成回复"){json->json.remove("evidence")}}
        assertTrue(r.send("a","合成轻松交流"){});assertEquals(TurnState.COMPLETED,done().state)
        assertEquals(2,requests.size);assertEquals(0,requests.count{it.messages.any{m->"[companion.interpret.v2]" in m.content}})
        val messages=store.messages();assertEquals(2,messages.size)
        assertEquals("最终合成回复",messages.single{!it.mine}.text)
        assertTrue(CompanionRepository(store).innerWorld("a").traces.isEmpty())
    }
    @Test fun unofferedAccountingToolIsRejectedWithoutSavingAnAnswer()=runBlocking {
        val r=runner{TextChatResult.Success("",listOf(ChatToolCall("record",CompanionRecord.NAME,"{}")))}
        assertTrue(r.send("a","合成原话"){});val turn=done()
        assertEquals(TurnState.FAILED,turn.state);assertEquals(ChatFailure.TOOLS_UNAVAILABLE,turn.failure)
        assertEquals(1,requests.size);assertTrue(store.messages().none{!it.mine})
    }
    @Test fun reviewIgnoresLegacyScoresForBothHypotheticalAndReportedDialogue()=runBlocking {
        val r=runner{request->
            combined(request,"合成回复"){json->
                json.put("关系输入",JSONObject().put("P","中"))
            }
        }
        assertTrue(r.send("a","假如我为你准备了礼物"){});val first=done();assertEquals(TurnState.COMPLETED,first.state)
        val core=CompanionRepository(store);assertNull(core.cached(first)?.relationInput);assertEquals("假如我为你准备了礼物",core.innerWorld("a").traces.single().line)
        withTimeout(10000){while("a" in r.sending)delay(10)}
        assertTrue(r.send("a","我为你准备了礼物"){});withTimeout(10000){while(ChatLedger(store).all().size<2)delay(10)};val second=done()
        assertEquals(TurnState.COMPLETED,second.state);assertNull(core.cached(second)?.relationInput);assertEquals(second.userMessageId,core.innerWorld("a").traces.first().evidence.single().ref.turnId)
    }
    @Test fun ordinaryStreamAndNativeReasoningAppearBeforeCompletion()=runBlocking {
        val entered=CompletableDeferred<Unit>();val release=CompletableDeferred<Unit>()
        val client=object:TextChatClient {
            override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest)=error("stream expected")
            override suspend fun streamEvents(config:ModelConfig,key:String,request:TextChatRequest,onEvent:suspend(TextStreamEvent)->Unit):TextChatResult {
                val result=combined(request,"完整校验后显示")
                if(result is TextChatResult.Success&&result.toolCalls.isNotEmpty())return result
                onEvent(TextStreamEvent.Reasoning("可能包含旧来源的合成思考"))
                onEvent(TextStreamEvent.Content("完整校验后显示"))
                entered.complete(Unit);release.await();return result
            }
        }
        val r=ConversationRunner(scope,store,vault,client,repo,MemoryEngine(scope,repo,ModelAccess(vault),client,{}),{},{})
        assertTrue(r.send("a","合成当前原话"){})
        try {withTimeout(10000){entered.await()}
            assertEquals("完整校验后显示",r.previews["a"]!!.text);assertEquals("可能包含旧来源的合成思考",r.previews["a"]!!.reasoning)
            assertTrue(store.messages().none{!it.mine})
        }finally{release.complete(Unit)}
        assertEquals(TurnState.COMPLETED,done().state)
        assertEquals("完整校验后显示",store.messages().single{!it.mine}.text)
    }
    @Test fun historicallyBlockedSourceDoesNotEnterNewReplies():Unit=runBlocking {
        val secret="WITHDRAWN_SYNTHETIC_7788"
        var withdrawn=false
        val r=runner{request->
            if(withdrawn)assertFalse(request.messages.any{secret in it.content})
            combined(request,if(withdrawn)"好，换个话题。" else "听到了。")
        }
        assertTrue(r.send("a",secret){});assertEquals(TurnState.COMPLETED,done().state)
        withTimeout(10000){while("a" in r.sending)delay(10)}
        CompanionRepository(store).forget("a",store.messages().first{it.mine}.id);withdrawn=true
        assertTrue(r.send("a","去散步吧"){});withTimeout(10000){while(ChatLedger(store).all().size<2)delay(10)}
        assertEquals(TurnState.COMPLETED,done().state)
    }
    @Test fun livePreambleFailureRetryAndSuccessStayInOrderAndSurviveReopen()=runBlocking {
        CompanionRepository(store).setPolicy("a",true,"test")
        var mode=false;var phase=0
        val shown=List(4){CompletableDeferred<Unit>()};val proceed=List(4){CompletableDeferred<Unit>()}
        val client=object:TextChatClient {
            override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest)=error("stream only")
            override suspend fun streamEvents(config:ModelConfig,key:String,request:TextChatRequest,onEvent:suspend(TextStreamEvent)->Unit):TextChatResult {
                if(!mode)return combined(request,"先前回复")
                val index=phase++
                if(index<2){
                    val body=if(index==0)"安排好了。"else"刚才没安排好，我再试一次。"
                    onEvent(TextStreamEvent.Reasoning("合成实时思考"));onEvent(TextStreamEvent.Content(body))
                    shown[index].complete(Unit);proceed[index].await()
                    val args=if(index==0)"""{"action":"cancel","id":"R999"}""" else """{"action":"set","when":"25分钟后","content":"聊聊结果"}"""
                    return TextChatResult.Success(body,listOf(ChatToolCall("schedule-$index",AppointmentTool.NAME,args)))
                }
                val result=combined(request,"这次处理好了。")
                if(result is TextChatResult.Success&&result.toolCalls.isNotEmpty())return result
                onEvent(TextStreamEvent.Reasoning("合成实时思考"));onEvent(TextStreamEvent.Content("这次处理好了。"))
                shown[2].complete(Unit);proceed[2].await()
                return result
            }
        }
        val r=ConversationRunner(scope,store,vault,client,repo,MemoryEngine(scope,repo,ModelAccess(vault),client,{}),{},{})
        assertTrue(r.send("a","先前事情"){});assertEquals(TurnState.COMPLETED,done().state)
        withTimeout(10000){while("a" in r.sending)delay(10)};mode=true
        assertTrue(r.send("a","过会儿找我"){})
        try {
            withTimeout(10000){shown[0].await()};assertEquals("安排好了。",r.previews["a"]!!.text)
            assertEquals("合成实时思考",r.previews["a"]!!.reasoning);assertTrue(r.previews["a"]!!.tools.isEmpty())
            proceed[0].complete(Unit);withTimeout(10000){shown[1].await()}
            assertEquals(listOf("failed"),r.previews["a"]!!.tools.map{it.state})
            assertEquals("安排好了。",r.previews["a"]!!.tools.single().before)
            assertEquals("刚才没安排好，我再试一次。",r.previews["a"]!!.text)
            proceed[1].complete(Unit);withTimeout(10000){shown[2].await()}
            // Only the control receipts are asserted here; the record round adds its own write receipt.
            val controls=r.previews["a"]!!.tools.filter{it.kind==ChatToolActivity.OTHER}
            assertEquals(listOf("failed","success"),controls.map{it.state})
            assertEquals(listOf("安排好了。","刚才没安排好，我再试一次。"),controls.map{it.before})
            // The record receipt stays staged until the turn commits; only then does it turn green.
            assertTrue(r.previews["a"]!!.tools.none{it.tool==CompanionRecord.NAME})
            assertEquals("这次处理好了。",r.previews["a"]!!.text)
        }finally{proceed.forEach{it.complete(Unit)}}
        assertEquals(TurnState.COMPLETED,done().state);withTimeout(10000){while("a" in r.sending)delay(10)}
        val t=ChatLedger(store).all().last();val controls=t.toolActivities.filter{it.kind==ChatToolActivity.OTHER}
        assertEquals(listOf("failed","success"),controls.map{it.state})
        assertEquals(listOf("安排好了。",""),controls.map{it.before})
        assertEquals(0,t.toolActivities.count{it.tool==CompanionRecord.NAME})
        assertTrue(store.messages().none{it.text=="安排好了。"});assertTrue(CompanionRepository(store).experiences("a").isEmpty())
        // Same restart rule as above: stop background work before the database is closed.
        scope.cancel();withContext(Dispatchers.IO){Thread.sleep(300)}
        store.close();store=Store(context,"$name.db")
        assertEquals(t.toolActivities,ChatLedger(store).all().last().toolActivities)
    }

    @Test fun replyAndProactiveRoundsHaveNoTemplateTone()=runBlocking {
        val r=runner{combined(it,"合成回复")};assertTrue(r.send("a","合成问候"){})
        assertEquals(TurnState.COMPLETED,done().state)
        val joined=requests.flatMap{req->req.messages.map{it.content}}.joinToString("\n")
        assertFalse("a reply must not be steered by the template tone","主动交流语气" in joined)
        assertFalse("the steady template line is tone too","不催促、不施压" in joined)
        assertFalse(RelationshipPrompt.LABEL in joined);assertFalse("当前关系小结" in joined)
        assertFalse("按模板语气" in joined);assertFalse("结合原话自主理解，不必逐项表达" in joined)
        // Both paths carry independent values and evidence, without prescribing expression.
        val snapshot=CompanionRepository(store).snapshot("a")
        assertFalse("主动交流语气" in snapshot.proactivePrompt);assertFalse("当前关系小结" in snapshot.proactivePrompt);assertFalse("按模板语气" in snapshot.proactivePrompt)
        assertFalse("主动交流语气" in snapshot.replyPrompt)
        assertFalse(RelationshipPrompt.LABEL in snapshot.proactivePrompt)
        assertTrue(snapshot.references.any{it.label==CompanionPrompt.TONE_LABEL})
    }

    @Test fun unrelatedRoundUsesTheEmptyWordingEvenThoughExperiencesExist()=runBlocking {
        val r=runner{req->combined(req,"合成回复"){p->p.put("line","旅人明天上班还得加班")}}
        assertTrue(r.send("a","明天还要上班啊啊啊"){});assertEquals(TurnState.COMPLETED,done().state)
        assertEquals(1,CompanionRepository(store).innerWorld("a").traces.size)
        withTimeout(10000){while("a" in r.sending)delay(10)}
        requests.clear()
        val before=ChatLedger(store).all().map{it.id}.toSet()
        assertTrue(r.send("a","哎"){})
        val next=withTimeout(10000){while(true){val t=ChatLedger(store).all().lastOrNull{it.id !in before};if(t!=null&&t.state!=TurnState.PENDING)return@withTimeout t;delay(10)};error("unreachable")}
        assertEquals(TurnState.COMPLETED,next.state)
        val messages=requests.first().messages
        val current=messages.indexOfLast{it.role=="user"}
        assertFalse(CompanionPrompt.REMEMBERING_EMPTY in messages.first().content)
        assertEquals("哎",messages[current].content)
        assertEquals("assistant",messages[current-1].role)
        assertEquals(1,messages.indexOfFirst{CompanionPrompt.REMEMBERING_EMPTY in it.content})
        assertFalse(messages.any{"[手机保存的经历]" in it.content})
    }

    @Test fun toolReserveCoversThePerTurnRecordGuide(){
        val ledger=ChatLedger(store);val turn=runBlocking{ledger.begin("a","合成原话","synthetic")}
        val refs=runBlocking{repo.references("a","合成原话",turn.userMessageId)}
        val tools=MemoryTools(repo,turn,"合成原话",refs,recordTool={mapOf("success" to false,"error" to "reserve_only")},recordNeedsExperience=true,active={true})
        val guide=ConservativeTokens.tokens(com.google.gson.Gson().toJson(CompanionRecord.definition(turn.userMessageId,true)))
        assertTrue("the reserved budget must cover the definition the request actually carries",tools.reservedTokens()>=guide)
    }

    @Test fun firstPacketCheckIncludesFollowGuideWithoutInnerCandidates(){
        runBlocking {
        CompanionRepository(store).setPolicy("a",true,"test")
        val ledger=ChatLedger(store);val turn=ledger.begin("a","合成问候","synthetic")
        val refs=repo.references("a","合成问候",turn.userMessageId)
        val tools=MemoryTools(repo,turn,"合成问候",refs){true}
        val base=(CompanionPrompt.build(Friend("a","合成甲","只属于角色设定的简介"),RolePrompts(),emptyList(),"合成问候",
            refs.valid,currentMessageId=turn.userMessageId) as PromptBuild.Ready).request
        val cfg=vault.list().single()
        // 无段后回味候选时，首包容量检查也要计入追问说明：找到刚好装下裸包的窗口。
        var lo=0;var hi=4_000_000
        while(lo<hi){val mid=(lo+hi)/2;if(tools.initialCapacityFailure(cfg.copy(contextTokens=mid),base)==null)hi=mid else lo=mid+1}
        val tight=cfg.copy(contextTokens=lo)
        assertNull(tools.initialCapacityFailure(tight,base))
        val guided=CompanionPrompt.withFollowGuide(base,true)
        assertEquals(CompanionPrompt.dynamicInsertIndex(base.messages),guided.messages.indexOfFirst{it.content==FollowupTail.INSTRUCTION})
        assertNotNull("追问说明撑包必须被首包检查拦住",tools.initialCapacityFailure(tight,guided))
        assertNull(tools.initialCapacityFailure(tight.copy(contextTokens=lo+ConservativeTokens.tokens(FollowupTail.INSTRUCTION)+8192),guided))
        ledger.cancel(turn.id,turn.attempt)
        }
    }

    @Test fun adaptiveReplyAlsoDropsTheToneReference()=runBlocking {        repo.saveMemoryRules(MemoryRules(adaptiveContext=true))
        val r=runner{combined(it,"合成回复")};assertTrue(r.send("a","合成问候"){})
        assertEquals(TurnState.COMPLETED,done().state)
        val joined=requests.flatMap{req->req.messages.map{it.content}}.joinToString("\n")
        assertFalse("主动交流语气" in joined)
        assertFalse("不催促、不施压" in joined)
        assertTrue("other adaptive references stay","当前权限与交流边界" in joined)
        assertFalse(RelationshipPrompt.LABEL in joined);assertFalse("当前关系小结" in joined);assertFalse("按模板语气" in joined)
    }

    @Test fun readingLegacyHistoryLeavesItsLedgerReadOnly()=runBlocking {
        // Seed an old broken promise. The reply board no longer carries its evaluation, so the only
        // way back to it is relation_event_search plus the record payload that cites what was found.
        val ledger=ChatLedger(store);val core=CompanionRepository(store);val at=AppServices.companionClock()
        val old=ledger.begin("a","那天我放你鸽子了","unused");val oldRef=core.sourceFor(old)
        val snapshot=core.snapshot("a")
        val seed=ExperienceProposal(relationInput=RelationInput(oldRef,at,at/RelationshipProjector.DAY,"关于关系",v=.9),timingReferenceAt=at)
        check(core.accept(old,seed,snapshot){true});check(ledger.finish(old.id,1,"那天确实爽约了"));repo.tx{core.finish(it,old,snapshot,seed)}

        val before=ChatLedger(store).all().map{it.id}.toSet()
        var step=0
        val r=runner{request->
            when(step++){
                0->TextChatResult.Success("",listOf(ChatToolCall("search","relation_event_search","{\"query\":\"放你鸽子\"}")))
                1->{
                    assertTrue("查到的旧事要出现在工具回执里",request.messages.any{it.role=="tool"&&it.name=="relation_event_search"})
                    combined(request,"那天是我不好")
                }
                else->TextChatResult.Success("那天是我不好")
            }
        }
        assertTrue(r.send("a","那天到底怎么回事"){})
        val turn=withTimeout(10000){while(true){val t=ChatLedger(store).all().lastOrNull{it.id !in before};if(t!=null&&t.state!=TurnState.PENDING)return@withTimeout t;delay(10)};error("unreachable")}
        assertEquals("turn ended as ${turn.failure}",TurnState.COMPLETED,turn.state)
        review()
        assertEquals(listOf(oldRef),core.relationship("a").inputs.map{it.source})
        assertEquals(turn.userMessageId,core.innerWorld("a").traces.single().evidence.single().ref.turnId)
    }

}
