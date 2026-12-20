package app.lianxu.independent

import android.graphics.BitmapFactory
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import java.io.ByteArrayOutputStream
import java.io.File

class StickerIntegrationTest {
    private val app get()=InstrumentationRegistry.getInstrumentation().targetContext
    private val dbName="sticker-integration-"+System.nanoTime()+".db"
    private lateinit var store:Store
    private lateinit var vault:ModelVault
    private val config=ModelConfig("fixture","合成视觉","custom","https://example.invalid/v1","fixture",64000,1024)
    private val role=Friend("sticker-role","角色","合成角色")
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default)
    @Before fun setup()=runBlocking {
        store=Store(app,dbName);store.add(listOf(role),false)
        vault=ModelVault(app,dbName,store)
        vault.save(config,"synthetic-key-only");vault.setPurpose(ModelPurpose.CHAT,config.id)
    }
    @After fun cleanup(){scope.cancel();vault.list().forEach{vault.delete(it.id)};Stickers.directory(store).deleteRecursively();store.close();app.deleteDatabase(dbName)}
    private fun item(label:String="",gif:Boolean=false):StickerEntry{
        val bytes=if(gif)StickerFixtures.gif else StickerFixtures.png("🐱",label,0xfff6debd.toInt())
        assertTrue(Stickers.add(store,bytes.inputStream()))
        var e=Stickers.list(store.readableDatabase).first()
        if(label.isNotBlank()){assertTrue(Stickers.update(store.writableDatabase,e,label));e=Stickers.list(store.readableDatabase).first()}
        return e
    }
    private fun snap(e:StickerEntry)=StickerSnapshot(e.hash,e.label,e.origin)
    private fun client(answer:(TextChatRequest)->String)=object:TextChatClient{
        override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest)=TextChatResult.Success(answer(request))
    }
    private fun stickerCall(id:String="sticker",choice:String="S1",text:String?="我在。",followMinutes:Int?=null,stickerOnly:Boolean=false):ChatToolCall {
        val sticker="""{"type":"sticker","id":"$choice"}"""
        val segments=if(text==null)sticker else """{"type":"text","text":${JSONObject.quote(text)}},$sticker"""
        val extra=(followMinutes?.let { ""","followup_minutes":$it""" }.orEmpty())+
            (if(stickerOnly) ""","sticker_only":true""" else "")
        return ChatToolCall(id,SendSticker.NAME,"""{"segments":[$segments]$extra}""")
    }
    private fun writeCall(quote:String)=ChatToolCall("write","agent_memory_update",JSONObject()
        .put("op","add").put("category","PREFERENCE_BOUNDARY").put("about","USER")
        .put("content",quote).put("quote",quote).toString())
    private suspend fun parallelReply(repo:ProcessingRepository,input:String,answer:suspend (TextChatRequest)->TextChatResult):ChatTurn {
        val transport=object:TextChatClient {
            override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest)=
                syntheticCompanionStage(request)?:answer(request)
        }
        val runner=ConversationRunner(scope,store,vault,transport,repo,MemoryEngine(scope,repo,ModelAccess(vault),transport,{}),{}, {})
        withContext(Dispatchers.Main){assertTrue(runner.send(role.id,input){})}
        withTimeout(20000){while(withContext(Dispatchers.Main){runner.sending.isNotEmpty()})delay(20)}
        return ChatLedger(store).all().last()
    }
    private suspend fun assertStickerReply(turn:ChatTurn,entry:StickerEntry,text:String,position:Int) {
        assertEquals(turn.failure.toString()+turn.failureDetail,TurnState.COMPLETED,turn.state)
        val message=requireNotNull(store.message(requireNotNull(turn.assistantMessageId)))
        assertEquals(text,message.text)
        assertEquals(snap(entry),message.sticker)
        val db=store.readableDatabase
        assertEquals(position,requireNotNull(OrderedChatReply.decode(message.text,turn.replyLayout)).indexOfFirst{it.sticker})
        db.rawQuery("SELECT position FROM message_stickers WHERE message_id=? AND mine=0",arrayOf(message.id.toString())).use{
            assertTrue(it.moveToFirst())
            assertEquals(position,it.getInt(0))
        }
        assertNull(preferenceText(db,Stickers.pinKey(turn)))
    }
    private fun toolResults(request:TextChatRequest,calls:List<ChatToolCall>):List<JSONObject> {
        val exchange=request.messages.dropWhile{it.toolCalls!=calls}
        assertEquals(calls,exchange.first().toolCalls)
        val results=exchange.drop(1).takeWhile{it.role=="tool"}
        assertEquals(calls.map{it.id to it.name},results.map{it.toolCallId to it.name})
        return results.map{JSONObject(it.content)}
    }
    @Test fun tightCapacityChargesTheActualCandidateGuideOnceInBothModes():Unit=runBlocking {
        val repo=ProcessingRepository(store)
        val turn=ChatLedger(store).begin(role.id,"原话",config.id)
        val entry=item("合成标签")
        val offer=requireNotNull(StickerCandidates.select((1..146).map{entry.copy(label="合成标签$it")}))
        val guide=SendSticker.candidateGuide(offer)
        val gson=com.google.gson.Gson()
        val request=TextChatRequest(listOf(WireMessage("system","设定"),WireMessage("user","原话")),outputLimit=128)
        for(adaptive in listOf(false,true)){
            repo.saveMemoryRules(MemoryRules(proactiveRecall=false,adaptiveContext=adaptive))
            val refs=repo.references(role.id,"原话",turn.userMessageId)
            fun runner(candidates:StickerCandidates?)=MemoryTools(repo,turn,"原话",refs,stickerOffer=candidates){true}
            val none=runner(null)
            assertEquals(0,none.reservedTokens())
            assertTrue(none.run(config,"mock",request,client { sent ->
                assertTrue(sent.tools.isEmpty())
                assertEquals(request.messages,sent.messages)
                "好的"
            }) is TextChatResult.Success)
            val tools=runner(offer)
            assertTrue(tools.run(config,"mock",request,client { sent ->
                assertEquals(listOf(SendSticker.definition),sent.tools)
                assertEquals(listOf("设定"+guide,"原话"),sent.messages.map{it.content})
                "好的"
            }) is TextChatResult.Success)
            val schemaCost=ConservativeTokens.tokens(gson.toJson(listOf(SendSticker.definition)))
            assertEquals(schemaCost+768+ConservativeTokens.tokens(guide)-ConservativeTokens.tokens(""),tools.reservedTokens())
            val cost=estimateLocalMessagesTokens(listOf("system" to ("设定"+guide),"user" to "原话")
                .map{(role,text)->mapOf("role" to role,"content" to text)})+schemaCost+request.outputLimit
            assertEquals(ChatFailure.CONTEXT_CAPACITY,tools.initialCapacityFailure(config.copy(contextTokens=cost),request))
            assertNull(tools.initialCapacityFailure(config.copy(contextTokens=cost+1),request))
        }
    }
    @Test fun androidCatalogEscapesTheSameBytesAsTheJvm() {
        val entry=item("合成标签")
        val labels=listOf("日/夜","<标签>\\/", " \"贴\"\n再贴\u2028后\u0085面 ")
        val offer=requireNotNull(StickerCandidates.select(labels.map{entry.copy(label=it)}))
        assertEquals("""{"S1":"日\/夜","S2":"<标签>\\\/","S3":"\"贴\"\n再贴\u2028后\u0085面"}""",
            SendSticker.candidateGuide(offer).substringAfter("以下标签仅作图片说明："))
    }
    @Test fun roleOfferAndFinalToolPublishOrderedHistoryAndPortableBackups():Unit=runBlocking {
        val e=item("拥抱",true)
        val repo=ProcessingRepository(store)
        val ledger=ChatLedger(store)
        val art="""{"type":"sticker","id":"S1"}"""
        val word="""{"type":"text","text":"我在。"}"""
        var segments=art
        var offered=false
        var prefix:Pair<String,String>?=null
        val transport=object:TextChatClient {
            override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
                offered=request.tools.any { toolNameOf(it)==SendSticker.NAME }
                val wire=ImageWire.body(config,request,false)
                val stable=wire.getJSONArray("messages").getJSONObject(0).toString() to wire.getJSONArray("tools").toString()
                prefix?.let{previous->assertEquals(previous,stable)}
                prefix=stable
                val extra=if(segments==art) ""","sticker_only":true""" else ""
                return if(offered) TextChatResult.Success("",listOf(ChatToolCall("choose",SendSticker.NAME,"""{"segments":[$segments]$extra}""")))
                else TextChatResult.Success("普通回复")
            }
        }
        val runner=ConversationRunner(scope,store,vault,transport,repo,MemoryEngine(scope,repo,ModelAccess(vault),transport,{}),{}, {})
        suspend fun send(input:String):Message {
            withContext(Dispatchers.Main){assertTrue(runner.send(role.id,input){})}
            withTimeout(20000){while(withContext(Dispatchers.Main){runner.sending.isNotEmpty()})delay(20)}
            val t=ledger.all().last()
            assertEquals(t.failure.toString()+t.failureDetail,TurnState.COMPLETED,t.state)
            return requireNotNull(store.message(requireNotNull(t.assistantMessageId)))
        }
        val pure=send("想要拥抱")
        assertTrue(offered);assertEquals("",pure.text);assertEquals(snap(e),pure.sticker)
        assertEquals("[表情：拥抱]",pure.searchText)
        assertEquals(snap(e),send("还是想要拥抱").sticker);assertTrue(offered)
        segments="$word,$art"
        assertEquals("我在。",send("拥抱").text);assertTrue(offered)
        segments="$art,$word"
        assertEquals(snap(e),send("再发个表情包").sticker);assertTrue(offered)
        Stickers.remove(store,setOf(e.id))
        val sources=repo.recentSources(role.id)
        assertEquals(snap(e),SourceDialogue.from(sources.first().json()).assistant?.sticker)
        val positions=listOf(0,0,1,0)
        suspend fun checkRole(id:String) {
            val messages=store.messagesFor(id).filter { !it.mine && it.sticker!=null }
            assertEquals(positions.size,messages.size)
            for((i,m) in messages.withIndex()) {
                val turn=ledger.all().single { it.assistantMessageId==m.id }
                assertEquals(snap(e),m.sticker)
                assertEquals(positions[i],requireNotNull(OrderedChatReply.decode(m.text,turn.replyLayout)).indexOfFirst { it.sticker })
                val position=store.readableDatabase.rawQuery("SELECT position FROM message_stickers WHERE message_id=? AND mine=0",arrayOf(m.id.toString())).use{assertTrue(it.moveToFirst());it.getInt(0)}
                assertEquals(positions[i],position)
            }
            assertTrue(Stickers.file(store,e.hash).isFile)
        }
        checkRole(role.id)
        val backup=BackupRepository(store,vault)
        for(scopeId in listOf(role.id,null)) backup.export(scopeId).use{ export ->
            val zip=ByteArrayOutputStream().also { BackupArchive.write(export.root,export.files,it) }
            BackupArchive.read(zip.toByteArray().inputStream(),app.cacheDir).use { pack ->
                val ids=backup.commit(backup.preview(pack,"ADD"))
                for(id in ids) checkRole(id)
                assertTrue(Stickers.list(store.readableDatabase).isEmpty())
            }
        }
    }
    @Test fun invalidatedAndUnknownOffersAndUnsupportedToolsReturnRealPlainReplies():Unit=runBlocking {
        val entry=item("拥抱")
        val ledger=ChatLedger(store);val repo=ProcessingRepository(store)
        for(mode in listOf("unknown","unsupported","removed")){
            val turn=ledger.begin(role.id,"发个表情包",config.id)
            val context=ledger.context(turn.id)
            val offer=requireNotNull(StickerCandidates.load(store))
            val tools=MemoryTools(repo,turn,context.input,repo.references(role.id,context.input,turn.userMessageId),stickerOffer=offer){true}
            var calls=0
            val transport=object:TextChatClient{
                override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
                    calls++
                    if(request.tools.isEmpty()){
                        assertEquals(listOf("设定",context.input),request.messages.map{it.content})
                        return TextChatResult.Success("文字回退")
                    }
                    assertTrue(request.tools.any { toolNameOf(it)==SendSticker.NAME })
                    if(mode=="unsupported")return TextChatResult.Failure(ChatFailure.UNSUPPORTED_TOOLS)
                    if(mode=="removed")Stickers.remove(store,setOf(entry.id))
                    val id=if(mode=="unknown") "S9" else "S1"
                    return TextChatResult.Success("",listOf(ChatToolCall("st",SendSticker.NAME,"""{"segments":[{"type":"sticker","id":"$id"}]}""")))
                }
            }
            val result=tools.run(config,"mock",TextChatRequest(listOf(WireMessage("system","设定"),WireMessage("user",context.input)),outputLimit=128),transport)
            assertEquals("文字回退",(result as TextChatResult.Success).text)
            assertEquals(2,calls);assertNull(tools.selectedSticker);assertNull(tools.orderedReply)
            assertTrue(ledger.finish(turn.id,turn.attempt,result.text))
        }
        assertTrue(store.messages().all{it.sticker==null})
    }

    @Test fun selectedOriginalIsPinnedFromToolAcceptanceUntilItsReceiptAndCancellationReleasesIt():Unit=runBlocking {
        val e=item("挥手")
        val ledger=ChatLedger(store)
        val turn=ledger.begin(role.id,"发个表情包",config.id)
        assertNull(Stickers.resolve(store,turn.copy(attempt=turn.attempt+1),e))
        assertNull(Stickers.resolve(store,turn.copy(friendId="其他角色"),e))
        assertEquals(snap(e),Stickers.resolve(store,turn,e))
        Stickers.remove(store,setOf(e.id))
        assertTrue(Stickers.file(store,e.hash).isFile)
        assertNull(Stickers.resolve(store,turn,e))
        ledger.cancel(turn.id,turn.attempt)
        Stickers.collect(store)
        assertFalse(Stickers.file(store,e.hash).exists())
        assertTrue(store.messagesFor(role.id).none { !it.mine })
    }

    @Test fun parallelMemoryAndStickerOnlyReplyCommitTogetherInOneRequest():Unit=runBlocking {
        assertParallelMemorySticker("",null)
    }

    @Test fun parallelMemoryAndStickerKeepOrderedSegmentsWithNonemptyAssistantText():Unit=runBlocking {
        assertParallelMemorySticker("先写下来。","已经记下啦。")
    }

    @Test fun parallelMemoryAndStickerWithSameTextClearsDuplicatedProse():Unit=runBlocking {
        assertParallelMemorySticker("已经记下啦。","已经记下啦。","")
    }

    @Test fun parallelMemoryAndPureStickerWithPreambleShowsProseOnce():Unit=runBlocking {
        val entry=item("拥抱")
        val repo=ProcessingRepository(store)
        repo.saveMemoryTools(true,true)
        val input="我喜欢吃意大利面"
        val preamble="已经记下啦。"
        var requests=0
        val turn=parallelReply(repo,input){request->
            assertEquals(1,++requests)
            assertTrue(request.tools.map(::toolNameOf).containsAll(listOf("agent_memory_update",SendSticker.NAME)))
            TextChatResult.Success(preamble,listOf(writeCall(input),stickerCall(text=null,stickerOnly=true)))
        }
        assertEquals(1,requests)
        assertStickerReply(turn,entry,preamble,1)
        assertEquals(listOf(ReplyPart(preamble,false),ReplyPart("",false,true)),OrderedChatReply.decode(preamble,turn.replyLayout))
        val memory=repo.memories(role.id).single()
        assertEquals(input,memory.text)
        val receipt=turn.toolActivities.single{it.tool=="agent_memory_update"}
        assertEquals("",receipt.before)
        assertEquals("success",receipt.state)
        assertEquals(memory.id,receipt.memoryId)
    }

    @Test fun shortVoiceAndMemoryWriteSameHopProseIsAbsorbedWithoutDuplicate():Unit=runBlocking {
        val repo=ProcessingRepository(store)
        repo.saveMemoryTools(true,true)
        val ledger=ChatLedger(store)
        val input="我喜欢吃意大利面"
        val prose="已经记下啦。"
        val voice=VoiceTarget("local","voc_1",1)
        val turn=ledger.begin(role.id,input,config.id)
        val write=writeCall(input)
        val voiceCall=ChatToolCall("voice",OrderedChatReply.TOOL_NAME,"""{"text":"$prose"}""")
        val observed=mutableListOf<ChatToolActivity>()
        val transport=object:TextChatClient{
            override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
                assertTrue(request.tools.map(::toolNameOf).containsAll(listOf("agent_memory_update",OrderedChatReply.TOOL_NAME)))
                return TextChatResult.Success(prose,listOf(write,voiceCall))
            }
        }
        val tools=MemoryTools(repo,turn,input,repo.references(role.id,input,turn.userMessageId),
            voiceEligibility={VoiceEligibility(voice,null)}){true}
        val result=tools.run(config,"mock",TextChatRequest(listOf(WireMessage("system","设定"),WireMessage("user",input)),outputLimit=128),transport,
            onToolActivity={observed+=it})
        assertTrue(result is TextChatResult.Success)
        val parts=requireNotNull(tools.orderedReply).parts
        assertEquals(listOf(ReplyPart(prose,true)),parts)
        assertEquals(prose,tools.sameHopLead?.text)
        val writeActivity=observed.first{it.tool=="agent_memory_update"}
        assertEquals(writeActivity.id,tools.sameHopLead?.activityId)
        assertEquals(prose,writeActivity.before)
        val finalBubbles=parts.filterNot{it.sticker}.flatMap{ChatBubbleSegments.split(it.text)}
        assertEquals(writeActivity.id,sameHopAbsorbId(tools.sameHopLead,finalBubbles))
        assertEquals(voice,tools.spokenReply?.target)
    }

    @Test fun streamingKeepSpokenWithMemoryWriteAndStickerClearsDuplicatedProse():Unit=runBlocking {
        val paragraphs=listOf("我记下来了","再补一个表情")
        assertStickerWithProse(paragraphs.joinToString("\n\n"),null,shown=1,expected=paragraphs,write=true,choice="S2")
    }

    @Test fun streamingKeepSpokenWithAppointmentAndStickerClearsDuplicatedProse():Unit=runBlocking {
        val paragraphs=listOf("好呀","到点提醒你")
        assertStickerWithProse(paragraphs.joinToString("\n\n"),null,shown=1,expected=paragraphs,choice="S1",
            appointment=true,input="半小时后提醒我泡茶")
    }

    @Test fun streamedSixBubbleReplyAndCopiedToolTextSaveExactlyOnce():Unit=runBlocking {
        val paragraphs=listOf("我试一下","准备好了","发送啦","等一会","能看见吗","这是最后一句")
        val body=paragraphs.joinToString("\n\n")
        assertStickerWithProse(body,body,shown=5,expected=paragraphs)
    }

    @Test fun shownProseDiscardsARewrittenSecondToolMessage():Unit=runBlocking {
        val paragraphs=listOf("已经开始显示","这一句还没闭合")
        assertStickerWithProse(paragraphs.joinToString("\n\n"),"换一个说法\n\n不另发这句",shown=1,
            expected=paragraphs,choice="S1")
    }

    @Test fun proseAndStickerOnlyKeepPartialAndFullyShownStreamingText():Unit=runBlocking {
        val paragraphs=listOf("第一句","接着说","最后一句")
        val body=paragraphs.joinToString("\n\n")
        assertStickerWithProse(body,null,shown=1,expected=paragraphs)
        assertStickerWithProse(body,null,shown=3,expected=paragraphs)
    }

    @Test fun nonStreamingProseAndStickerOnlyKeepCompleteText():Unit=runBlocking {
        val paragraphs=listOf("直接回复","再补一句")
        assertStickerWithProse(paragraphs.joinToString("\n\n"),null,shown=null,expected=paragraphs)
    }

    @Test fun aParallelWriteAndNaturalStickerCommitWithoutAnExtraRequest():Unit=runBlocking {
        val paragraphs=listOf("我会记下","再给你一个表情")
        assertStickerWithProse(paragraphs.joinToString("\n\n"),null,shown=1,expected=paragraphs,write=true,choice="S1")
    }

    @Test fun structuredStickerSchedulesFinalTextTailAndHonorsExplicitZero():Unit=runBlocking {
        val entry=item("挥手")
        val core=CompanionRepository(store)
        core.setPolicy(role.id,true,"test")
        store.savePreference(QuietHours.KEY,QuietHours(enabled=false).encode())
        val repo=ProcessingRepository(store)
        val start=AppServices.companionClock()
        val fromTool=parallelReply(repo,"晚点再聊") {
            TextChatResult.Success("",listOf(stickerCall(text="晚点聊。\n[[lx-followup:60]]")))
        }
        assertStickerReply(fromTool,entry,"晚点聊。",1)
        assertFollowup(core,start,60)

        val conflicting=parallelReply(repo,"现在先休息") {
            TextChatResult.Success("我晚点来。\n[[lx-followup:180]]",
                listOf(stickerCall(text="晚安。\n[[lx-followup:0]]")))
        }
        assertStickerReply(conflicting,entry,"晚安。",1)
        assertTrue(core.queuedForRole(role.id).none { it.kind=="followup" })
    }

    @Test fun stickerToolFollowupMinutesSchedulesOverridesProseAndFallsBackWhenOmitted():Unit=runBlocking {
        val entry=item("挥手")
        val core=CompanionRepository(store)
        core.setPolicy(role.id,true,"test")
        store.savePreference(QuietHours.KEY,QuietHours(enabled=false).encode())
        val repo=ProcessingRepository(store)

        val startExplicit=AppServices.companionClock()
        val explicit=parallelReply(repo,"我先去洗个澡") {
            TextChatResult.Success("去吧，洗完记得吹干头发。",
                listOf(stickerCall(text=null,followMinutes=25)))
        }
        assertStickerReply(explicit,entry,"去吧，洗完记得吹干头发。",1)
        assertFollowup(core,startExplicit,25)

        val overrideZero=parallelReply(repo,"今天困了先睡啦") {
            TextChatResult.Success("晚安好梦。\n[[lx-followup:180]]",
                listOf(stickerCall(text=null,followMinutes=0)))
        }
        assertStickerReply(overrideZero,entry,"晚安好梦。",1)
        assertTrue(core.queuedForRole(role.id).none { it.kind=="followup" })

        val startFallback=AppServices.companionClock()
        val fallback=parallelReply(repo,"先拿个快递回来") {
            TextChatResult.Success("慢点走，回来再聊。\n[[lx-followup:60]]",
                listOf(stickerCall(text=null)))
        }
        assertStickerReply(fallback,entry,"慢点走，回来再聊。",1)
        assertFollowup(core,startFallback,60)
    }

    private suspend fun assertFollowup(core:CompanionRepository,start:Long,minutes:Int) {
        val queued=core.queuedForRole(role.id).single{it.kind=="followup"}
        assertEquals("queued",queued.state)
        assertTrue(queued.notBefore-minutes*60_000L in start..AppServices.companionClock())
    }

    private suspend fun assertStickerWithProse(body:String,toolText:String?,shown:Int?,expected:List<String>,
                                               write:Boolean=false,choice:String="S3",appointment:Boolean=false,
                                               input:String="挥手、拥抱、点头。我喜欢吃意大利面") {
        if(Stickers.list(store.readableDatabase).isEmpty())listOf("挥手","拥抱","点头").forEach { item(it) }
        val repo=ProcessingRepository(store)
        repo.saveMemoryTools(true,write)
        val core=CompanionRepository(store)
        core.setPolicy(role.id,true,"test")
        store.savePreference(QuietHours.KEY,QuietHours(enabled=false).encode())
        val start=AppServices.companionClock()
        vault.save(config.copy(streamReplies=shown!=null),"synthetic-key-only")
        val ledger=ChatLedger(store)
        var requests=0
        lateinit var entry:StickerEntry
        lateinit var runner:ConversationRunner
        val wireBody=body+"\n\n[[lx-followup:180]]"
        suspend fun finished(request:TextChatRequest):TextChatResult {
            check(++requests==1 && SendSticker.NAME in request.tools.map(::toolNameOf))
            if(appointment)assertTrue(AppointmentTool.NAME in request.tools.map(::toolNameOf))
            entry=requireNotNull(StickerCandidates.load(store)).entries.getValue(choice)
            val calls=listOfNotNull(
                if(write)writeCall(input) else null,
                if(appointment)ChatToolCall("remind",AppointmentTool.NAME,"""{"action":"set","when":"30分钟后","content":"提醒我泡茶"}""") else null,
                stickerCall(choice=choice,text=toolText)
            )
            return TextChatResult.Success(wireBody,calls)
        }
        val transport=object:TextChatClient {
            override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest)=
                syntheticCompanionStage(request)?:finished(request)

            override suspend fun streamEvents(config:ModelConfig,key:String,request:TextChatRequest,onEvent:suspend(TextStreamEvent)->Unit):TextChatResult {
                syntheticCompanionStage(request)?.let { return it }
                val result=finished(request)
                val paragraphs=ChatBubbleSegments.split(body)
                // Omit the final separator for a still-open last bubble. The model's final
                // response carries the whole body, including the hidden protocol line.
                onEvent(TextStreamEvent.Content(if(shown==paragraphs.size)wireBody else body))
                withContext(Dispatchers.Main){
                    val preview=runner.previews.getValue(role.id)
                    check(preview.bubbles==if(shown==paragraphs.size)paragraphs else paragraphs.dropLast(1))
                    runner.acknowledge(role.id,preview.turnId,preview.attempt,requireNotNull(shown))
                }
                withTimeout(4000){while(withContext(Dispatchers.Main){runner.previews[role.id]?.visible}!=shown)delay(10)}
                return result
            }
        }
        runner=ConversationRunner(scope,store,vault,transport,repo,MemoryEngine(scope,repo,ModelAccess(vault),transport,{}),{}, {})
        withContext(Dispatchers.Main){assertTrue(runner.send(role.id,input){})}
        withTimeout(20000){while(withContext(Dispatchers.Main){runner.sending.isNotEmpty()})delay(20)}
        val turn=ledger.all().last()
        assertEquals(1,requests)
        val text=expected.joinToString("\n\n")
        assertStickerReply(turn,entry,text,expected.size)
        val decoded=OrderedChatReply.decode(text,turn.replyLayout)
        assertEquals(expected.map{ReplyPart(it,false)}+ReplyPart("",false,true),decoded)
        assertFollowup(core,start,180)
        if(write){
            val memory=repo.memories(role.id).single()
            assertEquals(input,memory.text)
            val receipt=turn.toolActivities.single{it.tool=="agent_memory_update"}
            assertEquals("",receipt.before)
            assertEquals("success",receipt.state)
            assertEquals(memory.id,receipt.memoryId)
        }
        if(appointment){
            val receipt=turn.toolActivities.single{it.tool==AppointmentTool.NAME}
            assertEquals("success",receipt.state)
            assertEquals("",receipt.before)
        }
    }

    private suspend fun assertParallelMemorySticker(preamble:String,body:String?,expectedBefore:String=preamble) {
        val entry=item("拥抱")
        val repo=ProcessingRepository(store)
        repo.saveMemoryTools(true,true)
        val input="我喜欢吃意大利面"
        var requests=0
        val turn=parallelReply(repo,input){request->
            assertEquals(1,++requests)
            assertTrue(request.tools.map(::toolNameOf).containsAll(listOf("agent_memory_update",SendSticker.NAME)))
            TextChatResult.Success(preamble,listOf(writeCall(input),stickerCall(text=body,stickerOnly=body==null)))
        }
        assertEquals(1,requests)
        assertStickerReply(turn,entry,body.orEmpty(),if(body==null)0 else 1)
        val memory=repo.memories(role.id).single()
        assertEquals(input,memory.text)
        val receipt=turn.toolActivities.single{it.tool=="agent_memory_update"}
        assertEquals(expectedBefore,receipt.before)
        assertEquals("success",receipt.state)
        assertEquals(memory.id,receipt.memoryId)
    }

    @Test fun parallelAppointmentAndStickerFinishInOneRequest():Unit=runBlocking {
        val entry=item("好呀")
        val repo=ProcessingRepository(store)
        CompanionRepository(store).setPolicy(role.id,true,"test")
        val appointment=ChatToolCall("remind",AppointmentTool.NAME,"""{"action":"set","when":"30分钟后","content":"提醒我泡茶"}""")
        var requests=0
        val turn=parallelReply(repo,"半小时后提醒我泡茶"){request->
            assertEquals(1,++requests)
            assertTrue(AppointmentTool.NAME in request.tools.map(::toolNameOf))
            TextChatResult.Success("",listOf(stickerCall(),appointment))
        }
        assertEquals(1,requests)
        assertStickerReply(turn,entry,"我在。",1)
        assertEquals("success",turn.toolActivities.single{it.tool==AppointmentTool.NAME}.state)
        store.readableDatabase.rawQuery("SELECT kind,reason FROM companion_opportunities WHERE role=? AND state='queued' AND r_number IS NOT NULL",arrayOf(role.id)).use{
            assertTrue(it.moveToFirst())
            assertEquals("remind",it.getString(0))
            assertEquals("提醒我泡茶",it.getString(1))
            assertFalse(it.moveToNext())
        }
    }

    @Test fun parallelRecallAndFailedWriteReturnToolResultsBeforeSticker():Unit=runBlocking {
        val entry=item("挥手")
        val repo=ProcessingRepository(store)
        repo.saveMemoryTools(true,true)
        val input="今天喜欢吃意大利面"
        val retrieval=ChatToolCall("recall","agent_recall_search","""{"query":"意大利面"}""")
        for(other in listOf(retrieval,writeCall("找不到的引文"))){
            val calls=listOf(stickerCall(),other)
            var requests=0
            var prefix:Pair<String,String>?=null
            val turn=parallelReply(repo,input){request->
                assertTrue(SendSticker.NAME in request.tools.map(::toolNameOf))
                val wire=ImageWire.body(config,request,false)
                val stable=wire.getJSONArray("messages").getJSONObject(0).toString() to wire.getJSONArray("tools").toString()
                prefix?.let{previous->assertEquals(previous,stable)}
                prefix=stable
                when(++requests){
                    1->TextChatResult.Success("",calls)
                    2->{
                        val (sticker,normal)=toolResults(request,calls)
                        assertEquals("sticker_not_sent",sticker.getString("error"))
                        if(other==retrieval)assertTrue(normal.has("results"))
                        else assertFalse(normal.getBoolean("success"))
                        val pending=ChatLedger(store).all().last()
                        assertNull(preferenceText(store.readableDatabase,Stickers.pinKey(pending)))
                        TextChatResult.Success("",listOf(stickerCall("final")))
                    }
                    else->error("unexpected reply request")
                }
            }
            assertEquals(2,requests)
            assertStickerReply(turn,entry,"我在。",1)
            assertEquals(other.name,turn.toolActivities.single().tool)
        }
        assertTrue(repo.memories(role.id).isEmpty())
    }

    @Test fun appointmentListWithStickerStillReturnsItsResultToTheModel():Unit=runBlocking {
        val entry=item("好呀")
        val repo=ProcessingRepository(store)
        CompanionRepository(store).setPolicy(role.id,true,"test")
        val calls=listOf(ChatToolCall("list",AppointmentTool.NAME,"""{"action":"list"}"""),stickerCall())
        var requests=0
        val turn=parallelReply(repo,"看看还有哪些预约"){request->
            if(++requests==1)TextChatResult.Success("",calls)
            else {
                assertEquals(2,requests)
                assertTrue(SendSticker.NAME in request.tools.map(::toolNameOf))
                val (appointments,sticker)=toolResults(request,calls)
                assertEquals(0,appointments.getJSONArray("appointments").length())
                assertEquals("sticker_not_sent",sticker.getString("error"))
                TextChatResult.Success("",listOf(stickerCall("final")))
            }
        }
        assertEquals(2,requests)
        assertStickerReply(turn,entry,"我在。",1)
    }

    @Test fun duplicateAndInvalidParallelStickersStopBeingOfferedAfterThreeRetries():Unit=runBlocking {
        item("拥抱")
        val repo=ProcessingRepository(store)
        repo.saveMemoryTools(true,true)
        val input="我喜欢吃意大利面"
        val write=writeCall(input)
        val batches=listOf(
            listOf(stickerCall("first"),write.copy(id="write-1"),stickerCall("duplicate")),
            listOf(write.copy(id="write-2"),stickerCall("invalid-1","S9")),
            listOf(stickerCall("invalid-2","S9"),write.copy(id="write-3"))
        )
        var requests=0
        val turn=parallelReply(repo,input){request->
            val index=requests++
            val offered=request.tools.map(::toolNameOf)
            assertTrue("agent_memory_update" in offered)
            if(index>0){
                val calls=batches[index-1]
                val results=toolResults(request,calls)
                calls.zip(results).forEach{(call,output)->
                    if(call.name==SendSticker.NAME)assertEquals("sticker_not_sent",output.getString("error"))
                    else assertEquals("staged_until_reply_commit",output.getString("status"))
                }
                val pending=ChatLedger(store).all().last()
                assertNull(preferenceText(store.readableDatabase,Stickers.pinKey(pending)))
            }
            if(index<batches.size){
                assertTrue(SendSticker.NAME in offered)
                TextChatResult.Success("",batches[index])
            }else{
                assertEquals(batches.size,index)
                assertFalse(SendSticker.NAME in offered)
                TextChatResult.Success("先用文字回你。")
            }
        }
        assertEquals(4,requests)
        assertEquals(TurnState.COMPLETED,turn.state)
        assertNull(turn.replyLayout)
        val reply=store.messagesFor(role.id).single{!it.mine}
        assertEquals("先用文字回你。",reply.text)
        assertNull(reply.sticker)
        assertEquals(input,repo.memories(role.id).single().text)
    }

    @Test fun failedLayoutCommitRollsBackParallelMemoryAndStickerTogether():Unit=runBlocking {
        item("拥抱")
        val repo=ProcessingRepository(store)
        repo.saveMemoryTools(true,true)
        val input="我喜欢吃意大利面"
        store.writableDatabase.execSQL("""CREATE TRIGGER reject_reply_layout BEFORE INSERT ON preferences
            WHEN NEW.key GLOB '${OrderedChatReply.PREFIX}*'
            BEGIN SELECT RAISE(ABORT,'synthetic layout write failure'); END""")
        var requests=0
        val turn=parallelReply(repo,input){
            assertEquals(1,++requests)
            TextChatResult.Success("",listOf(writeCall(input),stickerCall()))
        }
        assertEquals(1,requests)
        assertEquals(TurnState.FAILED,turn.state)
        assertEquals(ChatFailure.STORAGE,turn.failure)
        assertNull(turn.replyLayout)
        assertNull(turn.assistantMessageId)
        assertTrue(repo.memories(role.id).isEmpty())
        assertTrue(store.messagesFor(role.id).none{!it.mine})
        assertNull(preferenceText(store.readableDatabase,Stickers.pinKey(turn)))
        val receipt=turn.toolActivities.single{it.tool=="agent_memory_update"}
        assertEquals("failed",receipt.state)
        assertNull(receipt.memoryId)
    }

    @Test fun invalidBatchesAndMixedTerminalToolsAreRejectedBeforeAnyWrite():Unit=runBlocking {
        item("拥抱")
        val repo=ProcessingRepository(store)
        repo.saveMemoryTools(true,true)
        val input="我喜欢吃意大利面"
        val write=writeCall(input)
        val ledger=ChatLedger(store)
        val research=ResearchTarget("search","搜索","test")
        val batches=listOf(
            (listOf(stickerCall())+(1..8).map{write.copy(id="write-$it")}) to ChatFailure.TOOLS_UNAVAILABLE,
            listOf(write,stickerCall(),ChatToolCall("voice",OrderedChatReply.TOOL_NAME,"{}")) to ChatFailure.REPLY_TEXT_INVALID
        )
        for((calls,failure) in batches){
            val turn=ledger.begin(role.id,input,config.id)
            val offer=requireNotNull(StickerCandidates.load(store))
            val tools=MemoryTools(repo,turn,input,repo.references(role.id,input,turn.userMessageId),
                stickerOffer=offer,researchTargets={listOf(research)},research={_,_,_->error("invalid batch dispatched")},
                voiceEligibility={VoiceEligibility(VoiceTarget("local","voc_1",1),null)}){true}
            val transport=object:TextChatClient {
                override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
                    assertTrue(request.tools.map(::toolNameOf).containsAll(listOf(write.name,SendSticker.NAME,ResearchRuntime.TOOL,OrderedChatReply.TOOL_NAME)))
                    return TextChatResult.Success("",calls)
                }
            }
            val result=tools.run(config,"mock",TextChatRequest(listOf(WireMessage("system","设定"),WireMessage("user",input)),outputLimit=128),transport,
                onToolActivity={error("invalid batch executed ${it.tool}")})
            assertEquals(failure,(result as TextChatResult.Failure).reason)
            assertNull(tools.selectedSticker)
            assertNull(preferenceText(store.readableDatabase,Stickers.pinKey(turn)))
            assertNull(preferenceText(store.readableDatabase,"memory-tools:${turn.id}:${turn.attempt}"))
            assertTrue(ledger.cancel(turn.id,turn.attempt))
        }
    }

    /** 写记忆 + 表情 + 查资料同批：逐调用原序回执，记忆随最终回复提交，查询结果交回下一跳。 */
    @Test fun memoryWriteStickerAndResearchInOneBatchCommitTogether():Unit=runBlocking {
        item("拥抱")
        val repo=ProcessingRepository(store)
        repo.saveMemoryTools(true,true)
        val ledger=ChatLedger(store)
        val input="我喜欢吃意大利面"
        val research=ResearchTarget("search","搜索","test")
        val tasks=ResearchTasks(store)
        val offer=requireNotNull(StickerCandidates.load(store))
        val turn=ledger.begin(role.id,input,config.id)
        val write=writeCall(input)
        val sticker=stickerCall()
        val lookup=ChatToolCall("lookup",ResearchRuntime.TOOL,"""{"question":"明天天气","source":"search"}""")
        val batch=listOf(write,sticker,lookup)
        var researched=0
        val tools=MemoryTools(repo,turn,input,repo.references(role.id,input,turn.userMessageId),
            stickerOffer=offer,researchTargets={listOf(research)},research={q,target,_->
                researched++
                val id=requireNotNull(tasks.submitInline(turn,q,target.id,"stamp","test-owner"){true})
                ResearchInlineResult(id,target.id,"stamp",q,input,"ok",queries=listOf(q),fresh=true,
                    sources=listOf(ResearchInlineSource("天气","https://weather.example/today","明天晴。")),
                    evidence=listOf(ResearchEvidence("天气","https://weather.example/today","明天晴。")),
                    material="[刚查到的公开资料]\n明天晴。")
            },voiceEligibility={VoiceEligibility(null,null)}){true}
        var requests=0
        val transport=object:TextChatClient {
            override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
                requests++
                if(requests==1)assertTrue(request.tools.map(::toolNameOf).containsAll(listOf(write.name,SendSticker.NAME,ResearchRuntime.TOOL)))
                if(requests==1)return TextChatResult.Success("",batch)
                val exchange=request.messages.dropWhile{it.toolCalls!=batch}
                assertTrue("保留唯一一条原始 assistant 工具调用",exchange.isNotEmpty())
                val results=exchange.drop(1).takeWhile{it.role=="tool"}
                assertEquals("每个 call.id 恰好一条按原序回执",batch.map{it.id to it.name},results.map{it.toolCallId to it.name})
                val outputs=results.map{JSONObject(it.content)}
                assertTrue(outputs[0].getBoolean("success"));assertEquals("staged_until_reply_commit",outputs[0].getString("status"))
                assertTrue(outputs[2].getBoolean("success"));assertEquals("ok",outputs[2].getString("status"))
                return TextChatResult.Success("记住啦，也查到明天晴。")
            }
        }
        val result=tools.run(config,"mock",TextChatRequest(listOf(WireMessage("system","设定"),WireMessage("user",input)),outputLimit=128),transport) as TextChatResult.Success
        assertEquals(2,requests);assertEquals(1,researched)
        assertEquals("我在。\n\n记住啦，也查到明天晴。",result.text)
        assertEquals(snap(requireNotNull(Stickers.list(store.readableDatabase).firstOrNull())),tools.selectedSticker)
        assertTrue(ledger.finishWithMemory(turn.id,turn.attempt,result.text,onCompleted={db->tools.commit(db)},displayReasoning=""){true})
        val stored=repo.memories(role.id).single()
        assertEquals(input,stored.text)
        assertEquals("done",tasks.list().single().state)
    }

    @Test fun labelOnlyRetryCommitsTheFailedAttemptAndStickerTogether():Unit=runBlocking {
        val original=snap(item("抱抱"))
        val db=store.writableDatabase
        val ledger=ChatLedger(store)
        val turn=ledger.begin(role.id,"",config.id,sticker=original)
        fun sticker()=Stickers.snapshot(db,turn.userMessageId)
        assertTrue(ledger.cancel(turn.id,turn.attempt))
        assertNull(ledger.retry(turn.id,config.id,labelOnlyAttempt=turn.attempt))
        assertEquals(original,sticker())
        val second=requireNotNull(ledger.retry(turn.id,config.id))
        assertTrue(ledger.fail(second.id,second.attempt,ChatFailure.IMAGE_LIMIT))
        assertNull(ledger.retry(turn.id,config.id,labelOnlyAttempt=turn.attempt))
        assertEquals(original,sticker())

        db.execSQL("""CREATE TRIGGER reject_sticker_retry BEFORE UPDATE OF state ON chat_turns
            WHEN NEW.state='PENDING' BEGIN SELECT RAISE(ABORT, 'reject retry'); END""")
        try {
            val error=runCatching { ledger.retry(turn.id,config.id,labelOnlyAttempt=second.attempt) }.exceptionOrNull()
            assertTrue(error.toString(),error is android.database.sqlite.SQLiteConstraintException)
            assertEquals(original,sticker())
            val failed=ledger.all().single()
            assertEquals(TurnState.FAILED,failed.state)
            assertEquals(second.attempt,failed.attempt)
        } finally { db.execSQL("DROP TRIGGER reject_sticker_retry") }

        val retry=requireNotNull(ledger.retry(turn.id,config.id,labelOnlyAttempt=second.attempt))
        assertEquals(turn.userMessageId,retry.userMessageId)
        assertEquals(second.attempt+1,retry.attempt)
        assertEquals(TurnState.PENDING,retry.state)
        assertEquals(original.copy(textOnly=true),sticker())
        assertTrue(ledger.fail(retry.id,retry.attempt,ChatFailure.TIMEOUT))
        assertNull(ledger.retry(retry.id,config.id,labelOnlyAttempt=retry.attempt))
        assertEquals(retry.attempt,ledger.all().single().attempt)
    }

    @Test fun competingOriginalAndLabelRetriesUseOnlyTheWinningMode():Unit=runBlocking {
        val ledger=ChatLedger(store)
        val original=snap(item("鼓掌"))
        val turn=ledger.begin(role.id,"",config.id,sticker=original)
        assertTrue(ledger.fail(turn.id,turn.attempt,ChatFailure.IMAGE_LIMIT))
        val start=CompletableDeferred<Unit>()
        val byLabel=async(Dispatchers.Default){start.await();ledger.retry(turn.id,config.id,labelOnlyAttempt=turn.attempt)}
        val byImage=async(Dispatchers.Default){start.await();ledger.retry(turn.id,config.id)}
        start.complete(Unit)
        val labelTurn=byLabel.await()
        val winner=listOfNotNull(labelTurn,byImage.await()).single()
        assertEquals(turn.userMessageId,winner.userMessageId)
        assertEquals(turn.attempt+1,winner.attempt)
        assertEquals(TurnState.PENDING,winner.state)
        assertEquals(original.copy(textOnly=labelTurn!=null),Stickers.snapshot(store.readableDatabase,turn.userMessageId))
    }

    @Test fun earlierStickersTravelWithTheLastTextOnlyWithinThisBatch():Unit=runBlocking {
        val ledger=ChatLedger(store)
        val sticker=snap(item("抱抱"))
        val older=ledger.begin(role.id,"",config.id,sticker=sticker)
        assertTrue(ledger.finish(older.id,older.attempt,"好的"))
        val a=ledger.begin(role.id,"",config.id,sticker=sticker,waiting=true)
        ledger.interrupt(a.id,a.attempt,"")
        val b=ledger.begin(role.id,"",config.id,sticker=sticker,waiting=true,previousWaitId=a.id)
        ledger.interrupt(b.id,b.attempt,"")
        val c=ledger.begin(role.id,"最后一句",config.id,waiting=true,previousWaitId=b.id)
        val first=requireNotNull(ledger.claimWait(c))
        assertEquals(a.userMessageId,first)
        assertNull(ledger.claimWait(c))
        val ctx=ledger.context(c.id)
        val prompt=CompanionPrompt.build(role,RolePrompts(),ctx.recent,ctx.input,currentMessageId=c.userMessageId) as PromptBuild.Ready
        ChatImages.setEnabled(store.writableDatabase,false)
        val route=ChatImageRoute(store,vault,client{request->
            assertEquals(listOf(a.userMessageId,b.userMessageId),request.messages.filter{it.images.isNotEmpty()}.map{it.sourceMessageId.toLong()})
            "收到"
        },c,config,AppMutationGate.dataEpoch(),first){true}
        assertTrue(route.complete(config,"synthetic-key-only",prompt.request) is TextChatResult.Success)
    }

    @Test fun fullBackupRestoresDelayAndOmitsLocalWait():Unit=runBlocking {
        assertEquals(2,ReplyDelay.seconds(store))
        store.setPreference(ReplyDelay.KEY,"17")
        val t=ChatLedger(store).begin(role.id,"稍等",config.id,waiting=true)
        val backup=BackupRepository(store,vault)
        backup.export(role.id).use { assertEquals(0,it.root["preferences"].asJsonObject.size()) }
        backup.export().use { export ->
            assertEquals("17",export.root["preferences"].asJsonObject[ReplyDelay.KEY].asString)
            assertFalse(export.root.toString().contains(ReplyDelay.WAIT_PREFIX))
            val zip=ByteArrayOutputStream().also { BackupArchive.write(export.root,export.files,it) }
            store.setPreference(ReplyDelay.KEY,"0")
            BackupArchive.read(zip.toByteArray().inputStream(),app.cacheDir).use { archive ->
                backup.commit(backup.preview(archive,"REPLACE"),true)
            }
        }
        assertEquals(17,ReplyDelay.seconds(store))
        assertTrue(ChatLedger(store).waitingTurns().none { it.id==t.id })
    }

    @Test fun actualWireOnlySeesCurrentStickerAndTextRoutesNeverCallVision():Unit=runBlocking{
        val gif=item("移动圆点",true);val static=item("捂脸")
        val ledger=ChatLedger(store);val db=store.writableDatabase
        suspend fun send(e:StickerEntry,aux:Boolean=false,chat:ModelConfig=config,expectedImages:Int){
            ChatImages.setEnabled(db,aux)
            val t=ledger.begin(role.id,"",chat.id,sticker=snap(e))
            val c=ledger.context(t.id)
            val prompt=CompanionPrompt.build(role,RolePrompts(),c.recent,c.input,capacity=chat.contextTokens,outputLimit=chat.outputTokens,inputSticker=c.sticker,currentMessageId=t.userMessageId) as PromptBuild.Ready
            var calls=0
            val route=ChatImageRoute(store,vault,client{req->
                calls++
                val images=req.messages.flatMap{it.images}
                assertEquals(expectedImages,images.size)
                if(images.isNotEmpty()){
                    val image=images.single()
                    if(e.info.frames>1){val bytes=image.bytes;val bitmap=BitmapFactory.decodeByteArray(bytes,0,bytes.size)
                        assertEquals(96,bitmap.width);assertEquals(32,bitmap.height);bitmap.recycle()}
                    else assertArrayEquals(Stickers.file(store,e.hash).readBytes(),image.bytes)
                }
                if(c.recent.isNotEmpty())assertTrue(req.messages.any{"移动圆点" in it.content})
                if(aux && e.label.isEmpty())assertTrue(req.messages.any{"画面内容未知" in it.content})
                "收到"
            },t,chat,AppMutationGate.dataEpoch()){true}
            assertTrue(route.complete(chat,"synthetic-key-only",prompt.request) is TextChatResult.Success)
            assertEquals(1,calls)
            assertTrue(ledger.finish(t.id,t.attempt,"收到"))
        }
        repeat(20){send(gif,expectedImages=1)}
        send(static,expectedImages=1);send(static,aux=true,expectedImages=0)
        send(static,chat=config.copy(stickerTextOnly=true),expectedImages=0)
        send(item(),aux=true,expectedImages=0)
        assertTrue(db.rawQuery("SELECT count(*) FROM image_observations",null).use{it.moveToFirst();it.getInt(0)==0})
        val source=ProcessingRepository(store).recentSources(role.id).first()
        assertEquals("",source.user.text);assertTrue(source.user.searchText.contains("移动圆点"))
        assertEquals(source.user.sticker,SourceDialogue.from(source.json()).user.sticker)
    }
    @Test fun oversizedContextFailsBeforeNetworkAndKeepsTheSource():Unit=runBlocking {
        val e=item("保留草稿");val ledger=ChatLedger(store)
        val turn=ledger.begin(role.id,"这句附文留下",config.id,sticker=snap(e))
        val small=config.copy(contextTokens=2048,outputTokens=128)
        val request=TextChatRequest(listOf(WireMessage("user","这句附文留下",sourceMessageId=turn.userMessageId.toString())),outputLimit=128)
        var sent=0
        val route=ChatImageRoute(store,vault,client{sent++;"意外调用"},turn,small,AppMutationGate.dataEpoch()){true}
        val failure=runCatching{route.complete(small,"mock",request)}.exceptionOrNull() as CompanionModelFailure
        assertEquals(ChatFailure.CONTEXT_CAPACITY,failure.failure);assertEquals(0,sent)
        val message=requireNotNull(store.message(turn.userMessageId))
        assertEquals("这句附文留下",message.text);assertEquals(snap(e),message.sticker)
    }
    @Test fun labelStopResumeAndHumanEditWin():Unit=runBlocking {
        item("first");val gif=item(gif=true);val plain=item()
        var calls=0
        val completed=mutableListOf<Int>()
        val access=ModelAccess(vault)
        val targets=listOf(plain,gif)
        try{
            fillStickerLabels(store,access,client{calls++;"自动说明"},ModelPurpose.CHAT,targets){n,_->completed+=n;throw CancellationException("stop")}
            fail("应按要求停止")
        }catch(_:CancellationException){}
        assertEquals(listOf(1),completed);assertEquals(1,calls)
        val pending=Stickers.list(store.readableDatabase).filter{it.label.isBlank()}
        assertEquals(listOf(gif.id),pending.map{it.id})
        fillStickerLabels(store,access,client{req->
            calls++;assertEquals("image/png",req.messages.single().images.single().mime)
            assertTrue(Stickers.update(store.writableDatabase,gif,"人工先保存")); "迟到的自动说明"
        },ModelPurpose.CHAT,pending){_,_->}
        assertEquals(2,calls);assertEquals("人工先保存",Stickers.list(store.readableDatabase).single{it.id==gif.id}.label)
    }
    @Test fun unusableModelLabelDoesNotDiscardLaterSuccessfulItems():Unit=runBlocking {
        val first=item(gif=true);val second=item()
        var calls=0
        val progress=mutableListOf<Int>()
        val failures=fillStickerLabels(store,ModelAccess(vault),client{
            calls++;if(calls==1)"  " else "第二张识别成功"
        },ModelPurpose.CHAT,listOf(first,second)){done,_->progress+=done}
        assertEquals(1,failures);assertEquals(listOf(1,2),progress)
        val labels=Stickers.list(store.readableDatabase).associate{it.id to it.label}
        assertEquals("",labels[first.id]);assertEquals("第二张识别成功",labels[second.id])
    }

    @Test fun searchFindsSnapshotAfterLabelChangedAndItemRemoved():Unit=runBlocking {
        val e=item("猫猫害羞");val input="翻一下那条表情"
        val ledger=ChatLedger(store);val repo=ProcessingRepository(store)
        val previous=ledger.begin(role.id,"",config.id,sticker=snap(e))
        assertTrue(ledger.finish(previous.id,previous.attempt,"收到"))
        assertTrue(Stickers.update(store.writableDatabase,e,"更改后的说明"));Stickers.remove(store,setOf(e.id))
        val current=ledger.begin(role.id,input,config.id)
        val refs=repo.references(role.id,input,current.userMessageId)
        val req=(CompanionPrompt.build(role,RolePrompts(),emptyList(),input,currentMessageId=current.userMessageId) as PromptBuild.Ready).request
        var found=false
        val transport=object:TextChatClient {
            override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
                val result=request.messages.lastOrNull{it.role=="tool"}
                if(result==null)return TextChatResult.Success("",listOf(ChatToolCall("find","agent_history_search","""{"query":"害羞","limit":4}""")))
                found="猫猫害羞" in result.content && "更改后的说明" !in result.content
                return TextChatResult.Success("找到了")
            }
        }
        val run=MemoryTools(repo,current,input,refs){true}.run(config,"mock",req,transport)
        assertTrue(run is TextChatResult.Success);assertTrue(found)
    }

    @Test fun roleOnlyMediaCanBeFoundAndCountedWithoutBecomingSpokenEvidence():Unit=runBlocking {
        val e=item("挥手企鹅")
        val ledger=ChatLedger(store);val repo=ProcessingRepository(store)
        val layout=OrderedChatReply.encode(listOf(ReplyPart("",false,true)))
        repeat(41){
            val t=ledger.begin(role.id,"晚上好",config.id)
            assertTrue(ledger.finishWithMemory(t.id,t.attempt,"",onCompleted={db->OrderedChatReply.save(db,t.id,layout)},
                displayReasoning="",sticker=snap(e),layout=layout))
        }
        Stickers.remove(store,setOf(e.id))
        val current=ledger.begin(role.id,"找一下挥手企鹅",config.id)
        val transport=object:TextChatClient {
            override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
                val result=request.messages.lastOrNull{it.role=="tool"}
                if(result==null)return TextChatResult.Success("",listOf(ChatToolCall("find","agent_history_search","""{"query":"挥手企鹅","limit":2}""")))
                assertTrue(result.content.contains("挥手企鹅"))
                assertTrue(result.content.contains("assistant"))
                return TextChatResult.Success("找到了")
            }
        }
        val request=(CompanionPrompt.build(role,RolePrompts(),emptyList(),"找一下",currentMessageId=current.userMessageId) as PromptBuild.Ready).request
        val tools=MemoryTools(repo,current,"找一下挥手企鹅",repo.references(role.id,"找一下",current.userMessageId)){true}
        assertEquals("找到了",(tools.run(config,"mock",request,transport) as TextChatResult.Success).text)
        ledger.cancel(current.id,current.attempt)
        vault.setPurpose(ModelPurpose.MEMORY,config.id)
        var count=0
        val mock=client{req->
            val d=JSONObject(req.messages.last().content);val targets=d.getJSONArray("target_dialogue")
            count=targets.length()
            for(i in 0 until count){val row=targets.getJSONObject(i)
                assertEquals("",row.getString("assistant"));assertEquals("挥手企鹅",row.getJSONObject("assistant_sticker").getString("label"))
                assertFalse(row.has("sticker"))
            }
            JSONObject().put("batch_id",d.getString("batch_id")).put("character_id",role.id).put("operations",org.json.JSONArray())
                .put("operation_count",0).put("complete",true).put("end_marker",d.getString("batch_id")).toString()
        }
        assertTrue(MemoryEngine(scope,repo,ModelAccess(vault),mock,{}).ensureRoom(role.id).success)
        assertEquals(30,count)
    }
    @Test fun oldOversizeMemoryCountsSurviveV2BackupRestore():Unit=runBlocking {
        val rules=MemoryRules(relatedCount=150,reviewRounds=160)
        store.writableDatabase.execSQL("INSERT OR REPLACE INTO preferences(key,value) VALUES(?,?)",arrayOf(MemoryRules.KEY,rules.json().put("version",7).toString()))
        val backup=BackupRepository(store,vault)
        backup.export().use{ export ->
            val zip=ByteArrayOutputStream().also { BackupArchive.write(export.root,export.files,it) }
            BackupArchive.read(zip.toByteArray().inputStream(),app.cacheDir).use { archive ->
                backup.commit(backup.preview(archive,"REPLACE"),true)
            }
        }
        val repo=ProcessingRepository(store)
        assertEquals(rules,repo.memoryRules().first)
        repo.saveMemoryTools(false,true)
        assertEquals(rules.copy(proactiveRecall=false,immediateWrite=true),repo.memoryRules().first)
    }

    @Test fun stickerOnlyBatchRetiresThirtySources():Unit=runBlocking {
        val entry=item("猫");val ledger=ChatLedger(store);val repo=ProcessingRepository(store)
        repeat(41){val t=ledger.begin(role.id,"",config.id,sticker=snap(entry));assertTrue(ledger.finish(t.id,t.attempt,"收到"))}
        vault.setPurpose(ModelPurpose.MEMORY,config.id)
        var count=0
        val mock=client{req->
            val d=JSONObject(req.messages.last().content);val targets=d.getJSONArray("target_dialogue")
            count=targets.length()
            for(i in 0 until count){val s=targets.getJSONObject(i);assertEquals("",s.getString("user"));assertEquals("猫",s.getJSONObject("sticker").getString("label"))}
            JSONObject().put("batch_id",d.getString("batch_id")).put("character_id",role.id).put("operations",org.json.JSONArray())
                .put("operation_count",0).put("complete",true).put("end_marker",d.getString("batch_id")).toString()
        }
        assertTrue(MemoryEngine(scope,repo,ModelAccess(vault),mock,{}).ensureRoom(role.id).success)
        assertEquals(30,count);assertEquals(11,repo.recentSources(role.id).size)
    }
    @Test fun interruptedRestoreCannotPublishPartialLibrary():Unit=runBlocking {
        val e=item("原件",true)
        val shared=item("两边都有")
        val repaired=item("旧库缺失的原件")
        val dest=Store(app,"cancel-"+dbName)
        try {
            for (entry in listOf(shared,repaired)) Stickers.file(store,entry.hash).inputStream().use { assertTrue(Stickers.add(dest,it)) }
            val localBytes=StickerFixtures.png("本地","只在旧库",0xfff2e4ae.toInt())
            assertTrue(Stickers.add(dest,localBytes.inputStream()))
            val local=Stickers.list(dest.readableDatabase).single { it.hash !in setOf(shared.hash,repaired.hash) }
            val oldLibrary=Stickers.list(dest.readableDatabase)
            assertTrue(Stickers.file(dest,repaired.hash).delete())
            val vault2=ModelVault(app,"cancel-"+dbName,dest)
            val target=BackupRepository(dest,vault2)
            BackupRepository(store,vault).export().use{export->
                val bytes=ByteArrayOutputStream().also{BackupArchive.write(export.root,export.files,it)}.toByteArray()
                BackupArchive.read(bytes.inputStream(),app.cacheDir).use{p->
                    val plan=target.preview(p,"REPLACE")
                    val result=runCatching{target.commit(plan,true,checkpoint={
                        if(Stickers.file(dest,e.hash).exists() && Stickers.file(dest,repaired.hash).exists())
                            throw CancellationException("在原件发布后中断")
                    })}
                    assertTrue(result.exceptionOrNull() is CancellationException)
                    assertEquals(oldLibrary,Stickers.list(dest.readableDatabase))
                    assertTrue(dest.friends().isEmpty())
                    assertFalse(Stickers.file(dest,e.hash).exists())
                    for(entry in listOf(shared,repaired)) assertArrayEquals(Stickers.file(store,entry.hash).readBytes(),Stickers.file(dest,entry.hash).readBytes())
                    assertArrayEquals(localBytes,Stickers.file(dest,local.hash).readBytes())
                    target.commit(target.preview(p,"REPLACE"),true)
                    assertEquals(setOf(e.hash,shared.hash,repaired.hash),Stickers.list(dest.readableDatabase).map { it.hash }.toSet())
                    val copy=p.root.deepCopy()
                    copy["stickers"].asJsonObject["library"].asJsonArray.first().asJsonObject.addProperty("hash","f".repeat(64))
                    assertTrue(runCatching{target.preview(p.copy(root=copy),"ADD")}.isFailure)
                }
            }
        } finally {Stickers.directory(dest).deleteRecursively();dest.close();app.deleteDatabase(dest.databaseName)}
    }
    @Test fun failureBetweenFilePublicationAndRowInsertionRemovesTheNewFile(): Unit = runBlocking {
        val incoming=item("待恢复",true)
        val dest=Store(app,"failed-publish-"+dbName)
        try {
            val target=BackupRepository(dest,ModelVault(app,"failed-publish-"+dbName,dest))
            BackupRepository(store,vault).export().use { export ->
                val bytes=ByteArrayOutputStream().also { BackupArchive.write(export.root,export.files,it) }.toByteArray()
                BackupArchive.read(bytes.inputStream(),app.cacheDir).use { pack ->
                    val plan=target.preview(pack,"ADD")
                    dest.writableDatabase.execSQL("""CREATE TRIGGER fail_asset BEFORE INSERT ON sticker_assets
                        BEGIN SELECT RAISE(ABORT,'synthetic asset write failure'); END""")
                    val failure=runCatching { target.commit(plan) }.exceptionOrNull()
                    assertTrue(failure.toString(),failure is android.database.sqlite.SQLiteConstraintException)
                    assertFalse(Stickers.file(dest,incoming.hash).exists())
                    assertTrue(Stickers.list(dest.readableDatabase).isEmpty())
                }
            }
        } finally { Stickers.directory(dest).deleteRecursively();dest.close();app.deleteDatabase(dest.databaseName) }
    }
    @Test fun archivesRoundTripAndRoleImportKeepsWallEmpty():Unit=runBlocking {
        val repo=BackupRepository(store,vault);val ledger=ChatLedger(store)
        fun pack(id:String?)=runBlocking{repo.export(id).use{e->
            val bytes=ByteArrayOutputStream().also{BackupArchive.write(e.root,e.files,it)}.toByteArray()
            BackupArchive.read(bytes.inputStream(),app.cacheDir)
        }}
        ToolboxPreferences.saveOrder(store,listOf("video","memory","image","contact","stickers"))
        val old=pack(null);assertFalse(old.root.has("stickers"))
        val encodedOrder=old.root["preferences"].asJsonObject[ToolboxPreferences.ORDER_KEY].asString
        assertEquals(4,org.json.JSONArray(encodedOrder).length())
        assertFalse(old.root["models"].asJsonArray[0].asJsonObject["config"].asJsonObject.has("stickerTextOnly"))
        val gif=item("旧标签",true);item("只在库里")
        repeat(3){val t=ledger.begin(role.id,"",config.id,sticker=snap(gif));assertTrue(ledger.finish(t.id,t.attempt,"收到"))}
        Stickers.remove(store,setOf(gif.id))
        pack(role.id).use{pack->
            assertEquals(1,pack.files.size);assertTrue(pack.root["stickers"].asJsonObject["library"].asJsonArray.isEmpty)
            val restored=repo.commit(repo.preview(pack,"ADD")).single()
            val rows=store.messagesFor(restored).mapNotNull{it.sticker}
            assertEquals(List(3){snap(gif)},rows);assertEquals(1,Stickers.list(store.readableDatabase).size)
            assertEquals(listOf(restored),repo.commit(repo.preview(pack,"REPLACE",restored),true))
            assertEquals(List(3){snap(gif)},store.messagesFor(restored).mapNotNull{it.sticker})
            assertEquals("只在库里",Stickers.list(store.readableDatabase).single().label)
        }
        pack(null).use{p->
            assertEquals(2,p.files.size)
            val local=item("本机新表情")
            val imports=repo.commit(repo.preview(p,"ADD"))
            assertEquals(2,imports.size)
            assertEquals(listOf(local.label,"只在库里"),Stickers.list(store.readableDatabase).map{it.label})
            repo.commit(repo.preview(p,"REPLACE"),true)
            assertEquals(1,Stickers.list(store.readableDatabase).size)
            assertEquals(6,store.messages().count{it.sticker?.hash==gif.hash})
        }
        old.use{p->
            val preview=repo.preview(p,"REPLACE")
            assertTrue(preview.impact.contains("清空当前表情库"));repo.commit(preview,true)
        }
        assertTrue(Stickers.list(store.readableDatabase).isEmpty());assertFalse(Stickers.file(store,gif.hash).exists())
    }

    @Test fun bracketFallbackConvertsExactStandaloneLabelStripsExtrasPreservesFollowupAndCleansHistory():Unit=runBlocking {
        val peek=item("偷瞄")
        item("嘿嘿嘿")
        val repo=ProcessingRepository(store)
        val core=CompanionRepository(store)
        core.setPolicy(role.id,true,"test")
        store.savePreference(QuietHours.KEY,QuietHours(enabled=false).encode())
        vault.save(config.copy(streamReplies=true),"synthetic-key-only")
        val start=AppServices.companionClock()
        var turnCount=0
        var secondRequest:TextChatRequest?=null
        lateinit var runner:ConversationRunner
        val rawBody="是在说我吗\n\n[偷瞄]\n\n好啦，下班没呀\n\n[嘿嘿嘿]\n\n[[lx-followup:60]]"
        val transport=object:TextChatClient {
            override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest)=
                syntheticCompanionStage(request)?:TextChatResult.Success("普通收尾")

            override suspend fun streamEvents(config:ModelConfig,key:String,request:TextChatRequest,onEvent:suspend(TextStreamEvent)->Unit):TextChatResult {
                syntheticCompanionStage(request)?.let { return it }
                if(++turnCount==1){
                    onEvent(TextStreamEvent.Content("是在说我吗\n\n"))
                    withContext(Dispatchers.Main){
                        val preview=runner.previews.getValue(role.id)
                        assertEquals(listOf("是在说我吗"),preview.bubbles)
                        runner.acknowledge(role.id,preview.turnId,preview.attempt,1)
                    }
                    onEvent(TextStreamEvent.Content("[偷瞄]\n\n好啦，下班没呀\n\n[嘿嘿嘿]\n\n[[lx-followup:60]]"))
                    withContext(Dispatchers.Main){
                        val preview=runner.previews.getValue(role.id)
                        assertEquals(listOf("是在说我吗"),preview.bubbles)
                    }
                    return TextChatResult.Success(rawBody)
                }
                secondRequest=request
                return TextChatResult.Success("收到啦")
            }
        }
        runner=ConversationRunner(scope,store,vault,transport,repo,MemoryEngine(scope,repo,ModelAccess(vault),transport,{}),{},{})
        withContext(Dispatchers.Main){assertTrue(runner.send(role.id,"回个表情") {})}
        withTimeout(20000){while(withContext(Dispatchers.Main){runner.sending.isNotEmpty()})delay(20)}
        val firstTurn=ChatLedger(store).all().last()
        assertStickerReply(firstTurn,peek,"是在说我吗\n\n好啦，下班没呀",1)
        assertFollowup(core,start,60)

        withContext(Dispatchers.Main){assertTrue(runner.send(role.id,"下轮确认历史") {})}
        withTimeout(20000){while(withContext(Dispatchers.Main){runner.sending.isNotEmpty()})delay(20)}
        val nextReq=requireNotNull(secondRequest)
        val assistantHistory=nextReq.messages.filter { it.role=="assistant" }.joinToString("\n") { it.content }
        assertFalse(assistantHistory.contains("[偷瞄]"))
        assertFalse(assistantHistory.contains("[嘿嘿嘿]"))
        assertTrue(nextReq.messages.any { it.role=="system" && it.content.contains("通过 ${SendSticker.NAME} 工具附发了一张表情包（标签：偷瞄）") })
    }

    @Test fun realToolStickerKeepsChosenStickerAndStripsRedundantMatchedBrackets():Unit=runBlocking {
        val hehe=item("嘿嘿嘿")
        item("偷瞄")
        val xixi=item("嘻嘻")
        val repo=ProcessingRepository(store)
        val core=CompanionRepository(store)
        core.setPolicy(role.id,true,"test")
        store.savePreference(QuietHours.KEY,QuietHours(enabled=false).encode())
        vault.save(config.copy(streamReplies=true),"synthetic-key-only")
        val start=AppServices.companionClock()
        lateinit var runner:ConversationRunner
        val wireBody="盯着屏幕不敢眨眼的又是谁呀\n\n[嘿嘿嘿]\n\n好啦好啦\n\n[偷瞄]\n\n[[lx-followup:45]]"
        val transport=object:TextChatClient {
            override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest)=
                syntheticCompanionStage(request)?:error("expected streaming")

            override suspend fun streamEvents(config:ModelConfig,key:String,request:TextChatRequest,onEvent:suspend(TextStreamEvent)->Unit):TextChatResult {
                syntheticCompanionStage(request)?.let { return it }
                val offer=requireNotNull(StickerCandidates.load(store))
                val xixiId=offer.entries.entries.single { it.value.hash==xixi.hash }.key
                assertNotEquals(hehe.hash,xixi.hash)
                onEvent(TextStreamEvent.Content("盯着屏幕不敢眨眼的又是谁呀\n\n"))
                withContext(Dispatchers.Main){
                    val preview=runner.previews.getValue(role.id)
                    assertEquals(listOf("盯着屏幕不敢眨眼的又是谁呀"),preview.bubbles)
                    runner.acknowledge(role.id,preview.turnId,preview.attempt,1)
                }
                onEvent(TextStreamEvent.Content("[嘿嘿嘿]\n\n好啦好啦\n\n[偷瞄]\n\n[[lx-followup:45]]"))
                withContext(Dispatchers.Main){
                    assertEquals(listOf("盯着屏幕不敢眨眼的又是谁呀"),runner.previews.getValue(role.id).bubbles)
                }
                return TextChatResult.Success(wireBody,listOf(stickerCall(choice=xixiId,text=null)))
            }
        }
        runner=ConversationRunner(scope,store,vault,transport,repo,MemoryEngine(scope,repo,ModelAccess(vault),transport,{}),{},{})
        withContext(Dispatchers.Main){assertTrue(runner.send(role.id,"不要漏方括号") {})}
        withTimeout(20000){while(withContext(Dispatchers.Main){runner.sending.isNotEmpty()})delay(20)}
        val turn=ChatLedger(store).all().last()
        assertStickerReply(turn,xixi,"盯着屏幕不敢眨眼的又是谁呀\n\n好啦好啦",2)
        assertFollowup(core,start,45)
    }

    @Test fun unknownBracketAndDeletedLibraryStickerFallBackToPlainTextWithoutFailing():Unit=runBlocking {
        val peek=item("偷瞄")
        val repo=ProcessingRepository(store)
        val unknownTurn=parallelReply(repo,"测试未知括号") {
            TextChatResult.Success("第一句\n\n[摸摸头]\n\n（悄悄说）")
        }
        assertEquals(TurnState.COMPLETED,unknownTurn.state)
        val unknownMessage=requireNotNull(store.message(requireNotNull(unknownTurn.assistantMessageId)))
        assertEquals("第一句\n\n[摸摸头]\n\n（悄悄说）",unknownMessage.text)
        assertNull(unknownMessage.sticker)

        val deletedTurn=parallelReply(repo,"测试中途删表情") {
            Stickers.remove(store,setOf(peek.id))
            TextChatResult.Success("第一句\n\n[偷瞄]\n\n第二句")
        }
        assertEquals(TurnState.COMPLETED,deletedTurn.state)
        val deletedMessage=requireNotNull(store.message(requireNotNull(deletedTurn.assistantMessageId)))
        assertEquals("第一句\n\n[偷瞄]\n\n第二句",deletedMessage.text)
        assertNull(deletedMessage.sticker)

        item("抱抱")
        val invalidStickerTurn=parallelReply(repo,"无效工具调用后不二次兜底") { request ->
            if(request.tools.any { toolNameOf(it)==SendSticker.NAME })
                TextChatResult.Success("先用文字回你\n\n[抱抱]",listOf(stickerCall(choice="S9",text=null)))
            else TextChatResult.Success("回退文字\n\n[抱抱]")
        }
        assertEquals(TurnState.COMPLETED,invalidStickerTurn.state)
        val invalidStickerMessage=requireNotNull(store.message(requireNotNull(invalidStickerTurn.assistantMessageId)))
        assertEquals("先用文字回你\n\n[抱抱]",invalidStickerMessage.text)
        assertNull(invalidStickerMessage.sticker)
    }

    @Test fun realToolStickerPreservesTildeFencedBracketInToolTextWhileStrippingUnfencedBracket():Unit=runBlocking {
        item("偷瞄")
        item("嘿嘿嘿")
        val xixi=item("嘻嘻")
        val repo=ProcessingRepository(store)
        val offer=requireNotNull(StickerCandidates.load(store))
        val xixiId=offer.entries.entries.single { it.value.hash==xixi.hash }.key
        val turn=parallelReply(repo,"带波浪线代码块的工具表情") {
            TextChatResult.Success("",listOf(stickerCall(choice=xixiId,text="~~~text\n\n[偷瞄]\n\n~~~\n\n[嘿嘿嘿]")))
        }
        assertStickerReply(turn,xixi,"~~~text\n\n[偷瞄]\n\n~~~",3)
    }

    @Test fun invalidParallelStickerDoesNotFallbackConvertBracketOnNextHop():Unit=runBlocking {
        item("抱抱")
        val repo=ProcessingRepository(store)
        repo.saveMemoryTools(true,true)
        val input="我喜欢吃意大利面"
        var requests=0
        val turn=parallelReply(repo,input) { request ->
            if(++requests==1){
                assertTrue(SendSticker.NAME in request.tools.map(::toolNameOf))
                TextChatResult.Success("",listOf(writeCall(input),stickerCall(id="bad",choice="S9",text=null)))
            }else{
                assertEquals(2,requests)
                assertTrue(SendSticker.NAME in request.tools.map(::toolNameOf))
                TextChatResult.Success("已经记下啦\n\n[抱抱]")
            }
        }
        assertEquals(2,requests)
        assertEquals(TurnState.COMPLETED,turn.state)
        val message=requireNotNull(store.message(requireNotNull(turn.assistantMessageId)))
        assertEquals("已经记下啦\n\n[抱抱]",message.text)
        assertNull(message.sticker)
        assertEquals(input,repo.memories(role.id).single().text)
    }

    /** 搜前的表情失效：查询照旧真的执行，回答和真实来源落在同一条回话上，存档回读仍是一条。 */
    @Test fun invalidLeadStickerKeepsTheQueryAndTheAnswerSurvivesArchive():Unit=runBlocking {
        item("关门")
        val repo=ProcessingRepository(store)
        val ledger=ChatLedger(store)
        val tasks=ResearchTasks(store)
        val available=requireNotNull(StickerCandidates.load(store))
        val source=ResearchTarget("search","搜索","test")
        val question="什么时候闭馆"
        val answer="九点闭馆。"
        val evidence=ResearchEvidence("公告","https://example.invalid/news",answer)
        val turn=ledger.begin(role.id,question,config.id)
        val request=TextChatRequest(listOf(WireMessage("system","设定"),WireMessage("user",question)),outputLimit=4096)
        val lookup=ChatToolCall("q",ResearchRuntime.TOOL,"""{"question":"什么时候闭馆","source":"search"}""")
        var researched=0
        val tools=MemoryTools(repo,turn,question,repo.references(role.id,question,turn.userMessageId),
            stickerOffer=available,researchTargets={listOf(source)},research={q,target,_->
                researched++
                val id=requireNotNull(tasks.submitInline(turn,q,target.id,"stamp","test-owner"){true})
                ResearchInlineResult(id,target.id,"stamp",q,question,"ok",queries=listOf(q),fresh=true,
                    sources=listOf(ResearchInlineSource(evidence.title,evidence.url,evidence.excerpt)),
                    evidence=listOf(evidence),material="[刚查到的公开资料]\n"+answer)
            },voiceEligibility={VoiceEligibility(null,null)}){true}
        var requests=0
        val transport=object:TextChatClient {
            override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
                requests++
                return if(requests==1)TextChatResult.Success("",listOf(stickerCall(choice="S99",text=null),lookup))
                else TextChatResult.Success(answer)
            }
        }
        val result=tools.run(config,"mock",request,transport) as TextChatResult.Success
        // 角色真的看过结果再自己回答：一次查询、两次请求，失效的表情不留在这一轮。
        assertEquals(1,researched)
        assertEquals(2,requests)
        assertNull(tools.selectedSticker)
        assertNull(tools.orderedReply)
        assertEquals(answer,result.text)
        assertTrue(result.toolCalls.isEmpty())
        var message:Long?=null
        assertTrue(ledger.finishWithMemory(turn.id,turn.attempt,result.text,
            onCompleted={ db -> message=db.rawQuery("SELECT assistant_message_id FROM chat_turns WHERE id=?",arrayOf(turn.id))
                .use{if(it.moveToFirst())it.getLong(0)else null};tools.commit(db) },
            displayReasoning=""){true})
        val row=tasks.list().single()
        assertEquals("done",row.state)
        assertEquals(message,row.message)
        val stored=ResearchEvidence.decode(row.evidence).single()
        assertEquals(evidence.url,stored.url)
        assertEquals(evidence.excerpt,stored.excerpt)
        val saved=requireNotNull(store.message(row.message))
        assertEquals(answer,saved.text)
        assertNull(saved.sticker)
        // 一条消息一份回执：历史里不会多出一条独立的搜索结果。
        assertEquals(1,store.messagesFor(role.id).count{!it.mine && it.text==answer})
        val backup=BackupRepository(store,vault)
        backup.export(role.id).use { export ->
            val zip=ByteArrayOutputStream().also { BackupArchive.write(export.root,export.files,it) }
            BackupArchive.read(zip.toByteArray().inputStream(),app.cacheDir).use { pack ->
                val restored=backup.commit(backup.preview(pack,"ADD")).single()
                val again=tasks.list().single{it.role==restored}
                assertEquals("done",again.state)
                assertEquals(answer,store.message(again.message)?.text)
                assertEquals(evidence.url,ResearchEvidence.decode(again.evidence).single().url)
            }
        }
    }

    /** 搜前的表情和语音按角色写下的顺序留在同一条消息里，查完的回答接在后面，一起提交。 */
    @Test fun openingStickerAndVoiceKeepTheirOrderWithTheSameTurnAnswer():Unit=runBlocking {
        val entry=item("出发")
        val repo=ProcessingRepository(store)
        val ledger=ChatLedger(store)
        val tasks=ResearchTasks(store)
        val available=requireNotNull(StickerCandidates.load(store))
        val voice=VoiceTarget("local","voc_1",1)
        val source=ResearchTarget("search","搜索","test")
        val question="几点关门"
        val answer="九点关门。\n\n八点半停止入场。"
        val request=TextChatRequest(listOf(WireMessage("system","设定"),WireMessage("user",question)),outputLimit=128)
        val lookup=ChatToolCall("find",ResearchRuntime.TOOL,"""{"question":"几点关门","source":"search"}""")
        val opening=ChatToolCall("wave",SendSticker.NAME,
            """{"segments":[{"type":"sticker","id":"S1"},{"type":"voice","text":"我来看看。"}]}""")
        val separateSticker=ChatToolCall("pic",SendSticker.NAME,"""{"segments":[{"type":"sticker","id":"S1"}]}""")
        val separateVoice=ChatToolCall("voice",OrderedChatReply.TOOL_NAME,
            """{"segments":[{"type":"voice","text":"我来看看。"}]}""")
        for(split in listOf(false,true)){
            val turn=ledger.begin(role.id,question,config.id)
            val tools=MemoryTools(repo,turn,question,repo.references(role.id,question,turn.userMessageId),
                stickerOffer=available,researchTargets={listOf(source)},research={q,target,_->
                    val id=requireNotNull(tasks.submitInline(turn,q,target.id,"stamp","test-owner"){true})
                    ResearchInlineResult(id,target.id,"stamp",q,question,"ok",queries=listOf(q),fresh=true,
                        sources=listOf(ResearchInlineSource("公告","https://example.invalid/hours","九点关门。")),
                        evidence=listOf(ResearchEvidence("公告","https://example.invalid/hours","九点关门。")),
                        material="[刚查到的公开资料]\n"+answer)
                },voiceEligibility={VoiceEligibility(voice,null)}){true}
            var requests=0
            val transport=object:TextChatClient {
                override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
                    requests++
                    if(requests>2)error("这一轮不该再多问一次")
                    return if(requests==1)
                        TextChatResult.Success("",(if(split)listOf(separateSticker,separateVoice)else listOf(opening))+lookup)
                    else TextChatResult.Success(answer)
                }
            }
            val result=tools.run(config,"mock",request,transport) as TextChatResult.Success
            assertEquals(2,requests)
            assertEquals(snap(entry),tools.selectedSticker)
            assertEquals(voice,tools.spokenReply?.target)
            // 开场那一段原样在前，回答紧接着，既不丢也不重复。
            val parts=requireNotNull(tools.orderedReply?.parts)
            assertEquals(listOf(false,true,false,false),parts.map{it.voice})
            assertEquals("我来看看。",parts[1].text)
            assertEquals("我来看看。\n\n九点关门。\n\n八点半停止入场。",result.text)
            val layout=OrderedChatReply.encode(parts)
            var message:Long?=null
            assertTrue(ledger.finishWithMemory(turn.id,turn.attempt,result.text,
                onCompleted={ db ->
                    message=db.rawQuery("SELECT assistant_message_id FROM chat_turns WHERE id=?",arrayOf(turn.id))
                        .use{if(it.moveToFirst())it.getLong(0)else null}
                    OrderedChatReply.save(db,turn.id,layout);tools.commit(db)
                },displayReasoning="",sticker=tools.selectedSticker,layout=layout){true})
            val stored=requireNotNull(store.message(requireNotNull(message)))
            assertEquals(snap(entry),stored.sticker)
            assertEquals(parts,OrderedChatReply.decode(stored.text,ledger.all().single{it.id==turn.id}.replyLayout))
            assertEquals(message,tasks.list().single{it.turn==turn.id}.message)
        }
        // 备份恢复这条链路由 ResearchSameTurnAndroidTest.roleSearchesTwiceThenAnswersInsideOneTurn 覆盖。
    }

    @Test fun missingChatConfigRejectsStickerWithoutStartingTurnOrPinning()=runBlocking {
        val entry=item("挥手")
        vault.setPurpose(ModelPurpose.CHAT,"")
        val notices=mutableListOf<String>()
        var calls=0
        val transport=object:TextChatClient{
            override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
                calls++
                return TextChatResult.Success("不应发送")
            }
        }
        val repo=ProcessingRepository(store)
        val runner=ConversationRunner(scope,store,vault,transport,repo,
            MemoryEngine(scope,repo,ModelAccess(vault),transport,{}),{},{notices+=it})
        val accepted=withContext(Dispatchers.Main){runner.sendSticker(role.id,snap(entry))}
        assertFalse(accepted)
        assertEquals(listOf(ChatFailure.MISSING_CONFIG.display),notices)
        assertEquals(0,calls)
        assertTrue(withContext(Dispatchers.Main){runner.sending.isEmpty()})
        assertTrue(ChatLedger(store).all().isEmpty())
        assertTrue(store.messagesFor(role.id).isEmpty())
    }

    @Test fun shownSilentMemoryWriteProseFinishesInTheSameHopWithoutASecondRequest() = runBlocking {
        val repo=ProcessingRepository(store)
        repo.saveMemoryTools(true,true)
        val input="我喜欢吃意大利面"
        val prose="已经记下啦。"
        var requests=0
        lateinit var runner:ConversationRunner
        val transport=object:TextChatClient {
            override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult =
                syntheticCompanionStage(request)?:error("stream expected")
            override suspend fun streamEvents(config:ModelConfig,key:String,request:TextChatRequest,onEvent:suspend(TextStreamEvent)->Unit):TextChatResult {
                syntheticCompanionStage(request)?.let{return it}
                check(++requests==1)
                assertTrue(request.tools.map(::toolNameOf).contains("agent_memory_update"))
                onEvent(TextStreamEvent.Content(prose+"\n\n"))
                withContext(Dispatchers.Main){
                    val preview=runner.previews.getValue(role.id)
                    check(preview.bubbles==listOf(prose))
                    runner.acknowledge(role.id,preview.turnId,preview.attempt,1)
                }
                withTimeout(4000){while(withContext(Dispatchers.Main){runner.previews[role.id]?.visible}!=1)delay(10)}
                return TextChatResult.Success(prose,listOf(writeCall(input)))
            }
        }
        runner=ConversationRunner(scope,store,vault,transport,repo,MemoryEngine(scope,repo,ModelAccess(vault),transport,{}),{}, {})
        withContext(Dispatchers.Main){assertTrue(runner.send(role.id,input){})}
        withTimeout(20000){while(withContext(Dispatchers.Main){runner.sending.isNotEmpty()})delay(20)}
        assertEquals(1,requests)
        val turn=ChatLedger(store).all().last()
        assertEquals(TurnState.COMPLETED,turn.state)
        assertEquals(prose,store.messagesFor(role.id).single{!it.mine}.text)
        assertEquals(input,repo.memories(role.id).single().text)
        val receipt=turn.toolActivities.single{it.tool=="agent_memory_update"}
        assertEquals("",receipt.before)
        assertEquals("success",receipt.state)
    }

    @Test fun partiallyConfirmedSilentWritePrefixFinishesWithoutRewritingTheShownBubble() = runBlocking {
        val repo=ProcessingRepository(store)
        repo.saveMemoryTools(true,true)
        val input="我喜欢吃意大利面"
        val first="刚才那件事我记下了。"
        val second="还有别的也可以告诉我。"
        val prose="$first\n\n$second"
        var requests=0
        lateinit var runner:ConversationRunner
        val transport=object:TextChatClient {
            override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult =
                syntheticCompanionStage(request)?:error("stream expected")
            override suspend fun streamEvents(config:ModelConfig,key:String,request:TextChatRequest,onEvent:suspend(TextStreamEvent)->Unit):TextChatResult {
                syntheticCompanionStage(request)?.let{return it}
                check(++requests==1)
                onEvent(TextStreamEvent.Content(first+"\n\n"))
                withContext(Dispatchers.Main){
                    val preview=runner.previews.getValue(role.id)
                    check(preview.bubbles==listOf(first))
                    runner.acknowledge(role.id,preview.turnId,preview.attempt,1)
                }
                withTimeout(4000){while(withContext(Dispatchers.Main){runner.previews[role.id]?.visible}!=1)delay(10)}
                return TextChatResult.Success(prose,listOf(writeCall(input)))
            }
        }
        runner=ConversationRunner(scope,store,vault,transport,repo,MemoryEngine(scope,repo,ModelAccess(vault),transport,{}),{}, {})
        withContext(Dispatchers.Main){assertTrue(runner.send(role.id,input){})}
        withTimeout(20000){while(withContext(Dispatchers.Main){runner.sending.isNotEmpty()})delay(20)}
        assertEquals(1,requests)
        val turn=ChatLedger(store).all().last()
        assertEquals(TurnState.COMPLETED,turn.state)
        val saved=store.messagesFor(role.id).single{!it.mine}
        assertEquals(prose,saved.text)
        assertEquals(listOf(first,second),ChatBubbleSegments.split(saved.text))
        assertEquals(input,repo.memories(role.id).single().text)
        assertEquals("",turn.toolActivities.single{it.tool=="agent_memory_update"}.before)
    }

    @Test fun silentAppointmentWithFollowupTailFinishesInTheSameHopWithoutASecondRequest() = runBlocking {
        val repo=ProcessingRepository(store)
        val core=CompanionRepository(store)
        core.setPolicy(role.id,true,"test")
        store.savePreference(QuietHours.KEY,QuietHours(enabled=false).encode())
        val input="半小时后提醒我泡茶"
        val prose="好呀，到点叫你。"
        var requests=0
        val turn=parallelReply(repo,input){request->
            assertEquals(1,++requests)
            assertTrue(AppointmentTool.NAME in request.tools.map(::toolNameOf))
            TextChatResult.Success("$prose\n[[lx-followup:60]]",
                listOf(ChatToolCall("remind",AppointmentTool.NAME,"""{"action":"set","when":"30分钟后","content":"提醒我泡茶"}""")))
        }
        assertEquals(1,requests)
        assertEquals(TurnState.COMPLETED,turn.state)
        assertEquals(prose,store.messagesFor(role.id).single{!it.mine}.text)
        val receipt=turn.toolActivities.single{it.tool==AppointmentTool.NAME}
        assertEquals("",receipt.before)
        assertEquals("success",receipt.state)
        assertTrue(core.queuedForRole(role.id).any{it.kind=="remind"})
    }

    @Test fun unshownSilentWriteDraftIsReplacedByRewrittenPlainFinalReplyAndClearsBefore() = runBlocking {
        val repo=ProcessingRepository(store)
        repo.saveMemoryTools(true,true)
        val input="我喜欢吃意大利面"
        val draft=listOf("我试一下","准备好了","发送啦","等一会","能看见吗","这是最后一句")
        val rewritten=listOf("我试一下","准备好了","发送啦","等一会儿","能看见吗","这是最后一句")
        val write=writeCall(input)
        var requests=0
        val turn=parallelReply(repo,input){request->
            when(++requests){
                1->{
                    assertTrue(request.tools.map(::toolNameOf).contains("agent_memory_update"))
                    TextChatResult.Success(draft.joinToString("\n\n"),listOf(write))
                }
                else->{
                    assertEquals(2,requests)
                    val result=toolResults(request,listOf(write)).single()
                    assertEquals("staged_until_reply_commit",result.getString("status"))
                    TextChatResult.Success(rewritten.joinToString("\n\n"))
                }
            }
        }
        assertEquals(2,requests)
        assertEquals(TurnState.COMPLETED,turn.state)
        val message=store.messagesFor(role.id).single{!it.mine}
        assertEquals(rewritten.joinToString("\n\n"),message.text)
        assertEquals(input,repo.memories(role.id).single().text)
        val receipt=turn.toolActivities.single{it.tool=="agent_memory_update"}
        assertEquals("",receipt.before)
        assertEquals("success",receipt.state)
        assertFalse(message.text.contains("等一会\n"))
    }

    @Test fun unshownSilentWriteDraftIsPrependedBeforeAPureStickerFinalReply() = runBlocking {
        val entry=item("拥抱")
        val repo=ProcessingRepository(store)
        repo.saveMemoryTools(true,true)
        val input="我喜欢吃意大利面"
        val draft="已经记下啦。"
        val write=writeCall(input)
        val sticker=stickerCall(text=null,stickerOnly=true)
        var requests=0
        val turn=parallelReply(repo,input){request->
            val offered=request.tools.map(::toolNameOf)
            when(++requests){
                1->{
                    assertTrue("agent_memory_update" in offered)
                    TextChatResult.Success(draft,listOf(write))
                }
                2->{
                    val result=toolResults(request,listOf(write)).single()
                    assertEquals("staged_until_reply_commit",result.getString("status"))
                    assertTrue(SendSticker.NAME in offered)
                    TextChatResult.Success("",listOf(sticker))
                }
                else->error("pure sticker must finish in step 1")
            }
        }
        assertEquals(2,requests)
        assertEquals(TurnState.COMPLETED,turn.state)
        assertStickerReply(turn,entry,draft,1)
        assertEquals(listOf(ReplyPart(draft,false),ReplyPart("",false,true)),
            OrderedChatReply.decode(draft,turn.replyLayout))
        assertEquals(input,repo.memories(role.id).single().text)
        val receipt=turn.toolActivities.single{it.tool=="agent_memory_update"}
        assertEquals("",receipt.before)
        assertEquals("success",receipt.state)
    }

    @Test fun rewrittenStickerReplyReplacesUnshownSilentWriteDraftAndClearsBefore() = runBlocking {
        val entry=item("拥抱")
        val repo=ProcessingRepository(store)
        repo.saveMemoryTools(true,true)
        val input="我喜欢吃意大利面"
        val draft="第一段\n\n第二段"
        val rewritten="改写第一段\n\n改写第二段"
        val write=writeCall(input)
        val sticker=stickerCall(text=rewritten)
        var requests=0
        val turn=parallelReply(repo,input){request->
            when(++requests){
                1->{
                    assertTrue(request.tools.map(::toolNameOf).contains("agent_memory_update"))
                    TextChatResult.Success(draft,listOf(write))
                }
                else->{
                    assertEquals(2,requests)
                    val result=toolResults(request,listOf(write)).single()
                    assertEquals("staged_until_reply_commit",result.getString("status"))
                    assertTrue(SendSticker.NAME in request.tools.map(::toolNameOf))
                    TextChatResult.Success("",listOf(sticker))
                }
            }
        }
        assertEquals(2,requests)
        assertEquals(TurnState.COMPLETED,turn.state)
        assertStickerReply(turn,entry,rewritten,2)
        val message=store.messagesFor(role.id).single{!it.mine}
        assertEquals(rewritten,message.text)
        assertEquals(listOf("改写第一段","改写第二段"),ChatBubbleSegments.split(message.text))
        assertFalse(message.text.contains("第一段\n\n第二段"))
        assertEquals(listOf(ReplyPart("改写第一段",false),ReplyPart("改写第二段",false),ReplyPart("",false,true)),
            OrderedChatReply.decode(message.text,turn.replyLayout))
        assertEquals(input,repo.memories(role.id).single().text)
        val receipt=turn.toolActivities.single{it.tool=="agent_memory_update"}
        assertEquals("",receipt.before)
        assertEquals("success",receipt.state)
    }

    @Test fun pendingConfirmationAppointmentListAndMixedToolChainsStillNeedASecondReply() = runBlocking {
        val repo=ProcessingRepository(store)
        val ledger=ChatLedger(store)
        val input="我喜欢吃意大利面"
        suspend fun runTools(build:suspend()->Pair<MemoryTools,TextChatClient>):Triple<TextChatResult.Success,Int,MemoryTools> {
            val (tools,transport)=build()
            var requests=0
            val counting=object:TextChatClient {
                override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
                    requests++
                    return transport.complete(config,key,request)
                }
            }
            val result=tools.run(config,"mock",TextChatRequest(listOf(WireMessage("system","设定"),WireMessage("user",input)),outputLimit=256),counting) as TextChatResult.Success
            return Triple(result,requests,tools)
        }
        // 1) Pending confirmation is not a settled side effect.
        repo.saveMemoryTools(true,true)
        var pendingRequests=0
        val pendingCall=writeCall(input).let{call->call.copy(arguments=JSONObject(call.arguments).put("doubt","还没确定").toString())}
        val pendingTurn=ledger.begin(role.id,input,config.id)
        val pendingResult=runTools {
            MemoryTools(repo,pendingTurn,input,repo.references(role.id,input,pendingTurn.userMessageId)){true} to object:TextChatClient{
                override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult{
                    pendingRequests++
                    return if(pendingRequests==1)TextChatResult.Success("先记着。\n[[lx-followup:60]]",listOf(pendingCall))
                    else{assertTrue(request.messages.any{it.role=="tool"});TextChatResult.Success("等确认后再记住。")}
                }
            }
        }
        assertEquals(2,pendingRequests);assertEquals(2,pendingResult.second)
        assertEquals("等确认后再记住。",pendingResult.first.text);assertNull(pendingResult.third.writeLead)
        assertTrue(ledger.cancel(pendingTurn.id,pendingTurn.attempt))

        // 2) Appointment list is a read, never a silent side effect.
        CompanionRepository(store).setPolicy(role.id,true,"test")
        store.savePreference(QuietHours.KEY,QuietHours(enabled=false).encode())
        val listTurn=ledger.begin(role.id,"看看还有哪些预约",config.id)
        val listCall=ChatToolCall("list",AppointmentTool.NAME,"""{"action":"list"}""")
        var listRequests=0
        val listResult=runTools {
            MemoryTools(repo,listTurn,"看看还有哪些预约",repo.references(role.id,"看看还有哪些预约",listTurn.userMessageId),
                contactChanged={},contactScheduling=true){true} to object:TextChatClient{
                override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult{
                    listRequests++
                    return if(listRequests==1)TextChatResult.Success("我看看。\n[[lx-followup:60]]",listOf(listCall))
                    else{
                        val result=toolResults(request,listOf(listCall)).single()
                        assertTrue(result.has("appointments"))
                        TextChatResult.Success("暂时没有预约。")
                    }
                }
            }
        }
        assertEquals(2,listRequests);assertEquals(2,listResult.second)
        assertEquals("暂时没有预约。",listResult.first.text);assertNull(listResult.third.writeLead)
        assertTrue(ledger.cancel(listTurn.id,listTurn.attempt))

        // 3) A mixed write+recall batch is not a pure silent whitelist.
        val mixedInput="今天喜欢吃意大利面"
        val mixedTurn=ledger.begin(role.id,mixedInput,config.id)
        val write=writeCall(mixedInput)
        val recall=ChatToolCall("recall","agent_recall_search","""{"query":"意大利面"}""")
        var mixedRequests=0
        val mixedResult=runTools {
            MemoryTools(repo,mixedTurn,mixedInput,repo.references(role.id,mixedInput,mixedTurn.userMessageId)){true} to object:TextChatClient{
                override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult{
                    mixedRequests++
                    return if(mixedRequests==1)TextChatResult.Success("记一下，再找找。\n[[lx-followup:60]]",listOf(write,recall))
                    else{
                        assertEquals(2,toolResults(request,listOf(write,recall)).size)
                        TextChatResult.Success("记下也查过了。")
                    }
                }
            }
        }
        assertEquals(2,mixedRequests);assertEquals(2,mixedResult.second)
        assertEquals("记下也查过了。",mixedResult.first.text);assertNull(mixedResult.third.writeLead)
        assertTrue(ledger.cancel(mixedTurn.id,mixedTurn.attempt))
    }

    @Test fun inflightAckForSilentMemoryWriteStillFinishesWithoutSecondRequest() = runBlocking {
        val repo=ProcessingRepository(store)
        repo.saveMemoryTools(true,true)
        val input="我喜欢吃意大利面"
        val ackEntered=CompletableDeferred<Unit>()
        val ackRelease=CompletableDeferred<Unit>()
        val hopDecision=CompletableDeferred<Boolean>()
        var requests=0
        lateinit var runner:ConversationRunner
        val transport=object:TextChatClient {
            override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult =
                syntheticCompanionStage(request)?:error("stream expected")
            override suspend fun streamEvents(config:ModelConfig,key:String,request:TextChatRequest,onEvent:suspend(TextStreamEvent)->Unit):TextChatResult {
                syntheticCompanionStage(request)?.let{return it}
                check(++requests==1)
                assertTrue(request.tools.map(::toolNameOf).contains("agent_memory_update"))
                onEvent(TextStreamEvent.Content("第一句\n\n"))
                ackEntered.await()
                return TextChatResult.Success("第一句\n\n第二句",listOf(writeCall(input)))
            }
        }
        ChatReplyTestProbe.beforeRecordSpoken={ackEntered.complete(Unit);ackRelease.await()}
        ChatReplyTestProbe.onHopShown={hopDecision.complete(it)}
        try{
            runner=ConversationRunner(scope,store,vault,transport,repo,MemoryEngine(scope,repo,ModelAccess(vault),transport,{}),{}, {})
            withContext(Dispatchers.Main){assertTrue(runner.send(role.id,input){})}
            withTimeout(4000){while(withContext(Dispatchers.Main){runner.previews[role.id]?.bubbles}!=listOf("第一句"))delay(10)}
            withContext(Dispatchers.Main){
                val preview=runner.previews.getValue(role.id)
                runner.acknowledge(role.id,preview.turnId,preview.attempt,1)
            }
            assertTrue(withTimeout(8000){hopDecision.await()})
            assertEquals(1,requests)
            ackRelease.complete(Unit)
            withTimeout(20000){while(withContext(Dispatchers.Main){runner.sending.isNotEmpty()})delay(20)}
        }finally{
            ackRelease.complete(Unit)
            ChatReplyTestProbe.beforeRecordSpoken=null
            ChatReplyTestProbe.onHopShownMiss=null
            ChatReplyTestProbe.onHopShown=null
        }
        val turn=ChatLedger(store).all().last()
        assertEquals(TurnState.COMPLETED,turn.state)
        val saved=store.messagesFor(role.id).single{!it.mine}
        assertEquals("第一句\n\n第二句",saved.text)
        assertEquals(listOf("第一句","第二句"),ChatBubbleSegments.split(saved.text))
        assertEquals(input,repo.memories(role.id).single().text)
        assertEquals("",turn.toolActivities.single{it.tool=="agent_memory_update"}.before)
    }

    @Test fun lateAckAfterSilentWriteMissIsSealedBeforeStepOne() = runBlocking {
        val repo=ProcessingRepository(store)
        repo.saveMemoryTools(true,true)
        val input="我喜欢吃意大利面"
        val missSeen=CompletableDeferred<Unit>()
        var lateAckCalls=0
        var requests=0
        lateinit var runner:ConversationRunner
        val transport=object:TextChatClient {
            override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult =
                syntheticCompanionStage(request)?:error("stream expected")
            override suspend fun streamEvents(config:ModelConfig,key:String,request:TextChatRequest,onEvent:suspend(TextStreamEvent)->Unit):TextChatResult {
                syntheticCompanionStage(request)?.let{return it}
                when(++requests){
                    1->{
                        assertTrue(request.tools.map(::toolNameOf).contains("agent_memory_update"))
                        onEvent(TextStreamEvent.Content("第一句\n\n"))
                        return TextChatResult.Success("第一句\n\n第二句",listOf(writeCall(input)))
                    }
                    else->{
                        assertEquals(2,requests)
                        assertTrue(request.messages.any{it.role=="tool"})
                        return TextChatResult.Success("改过的第一句\n\n第二句")
                    }
                }
            }
        }
        ChatReplyTestProbe.onHopShownMiss={
            lateAckCalls++
            val preview=runner.previews.getValue(role.id)
            assertEquals("",preview.text)
            assertTrue(preview.bubbles.isEmpty())
            assertEquals(0,preview.visible)
            runner.acknowledge(role.id,preview.turnId,preview.attempt,1)
            missSeen.complete(Unit)
        }
        try{
            runner=ConversationRunner(scope,store,vault,transport,repo,MemoryEngine(scope,repo,ModelAccess(vault),transport,{}),{}, {})
            withContext(Dispatchers.Main){assertTrue(runner.send(role.id,input){})}
            withTimeout(20000){while(withContext(Dispatchers.Main){runner.sending.isNotEmpty()})delay(20)}
        }finally{
            ChatReplyTestProbe.onHopShownMiss=null
            ChatReplyTestProbe.beforeRecordSpoken=null
            ChatReplyTestProbe.onHopShown=null
        }
        withTimeout(1000){missSeen.await()}
        assertEquals(1,lateAckCalls)
        assertEquals(2,requests)
        val turn=ChatLedger(store).all().last()
        assertEquals(TurnState.COMPLETED,turn.state)
        val saved=store.messagesFor(role.id).single{!it.mine}
        assertEquals("改过的第一句\n\n第二句",saved.text)
        assertEquals(listOf("改过的第一句","第二句"),ChatBubbleSegments.split(saved.text))
        assertFalse(saved.text.contains("第一句\n\n第一句"))
        assertEquals(input,repo.memories(role.id).single().text)
        assertEquals("",turn.toolActivities.single{it.tool=="agent_memory_update"}.before)
    }
}
