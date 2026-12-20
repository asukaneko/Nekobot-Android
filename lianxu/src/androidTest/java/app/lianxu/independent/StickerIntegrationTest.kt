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
    @Test fun roleOfferAndFinalToolPublishOrderedHistoryAndPortableBackups():Unit=runBlocking {
        val e=item("拥抱",true)
        val repo=ProcessingRepository(store)
        val ledger=ChatLedger(store)
        val art="""{"type":"sticker","id":"S1"}"""
        val word="""{"type":"text","text":"我在。"}"""
        var segments=art
        var offered=false
        val transport=object:TextChatClient {
            override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
                offered=request.tools.any { toolNameOf(it)==SendSticker.NAME }
                return if(offered) TextChatResult.Success("",listOf(ChatToolCall("choose",SendSticker.NAME,"""{"segments":[$segments]}""")))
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
            val offer=requireNotNull(StickerCandidates.load(store,turn,context))
            val tools=MemoryTools(repo,turn,context.input,repo.references(role.id,context.input,turn.userMessageId),stickerOffer=offer){true}
            var calls=0
            val transport=object:TextChatClient{
                override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
                    calls++
                    if(request.tools.isEmpty())return TextChatResult.Success("文字回退")
                    assertTrue(request.tools.any { toolNameOf(it)==SendSticker.NAME })
                    if(mode=="unsupported")return TextChatResult.Failure(ChatFailure.UNSUPPORTED_TOOLS)
                    if(mode=="removed")Stickers.remove(store,setOf(entry.id))
                    val id=if(mode=="unknown") "S9" else "S1"
                    return TextChatResult.Success("",listOf(ChatToolCall("st",SendSticker.NAME,"""{"segments":[{"type":"sticker","id":"$id"}]}""")))
                }
            }
            val result=tools.run(config,"mock",TextChatRequest(listOf(WireMessage("user",context.input)),outputLimit=128),transport)
            assertEquals("文字回退",(result as TextChatResult.Success).text)
            assertEquals(2,calls);assertNull(tools.selectedSticker);assertNull(tools.orderedParts)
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
        },c,config,AppMutationGate.epoch(),first){true}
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
            },t,chat,AppMutationGate.epoch()){true}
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
        val route=ChatImageRoute(store,vault,client{sent++;"意外调用"},turn,small,AppMutationGate.epoch()){true}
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
}
