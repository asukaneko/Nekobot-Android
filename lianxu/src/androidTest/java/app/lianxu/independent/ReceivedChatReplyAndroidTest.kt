package app.lianxu.independent

import androidx.test.platform.app.InstrumentationRegistry
import com.google.gson.Gson
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*

/** Exercises two process-session identities and the real SQLite transaction. No provider is constructed. */
class ReceivedChatReplyAndroidTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private val name="received-chat-"+System.nanoTime()+".db"
    private lateinit var store:Store
    @Before fun setup()=runBlocking{
        store=Store(context,name)
        store.add(listOf(Friend("a","甲","合成角色"),Friend("b","乙","合成角色")),false)
    }
    @After fun close(){store.close();context.deleteDatabase(name)}
    private suspend fun receipt(l:ChatLedger,t:ChatTurn)=ReceivedChatReply(listOf("一","二"),"",l.context(t.id).stamp,"ref","model",
        CompanionSnapshot(t.friendId,0,0,"",emptyList(),"","disabled"),ReceivedImageEffects(false,"",emptyMap(),emptyList(),emptyList(),null),
        ReceivedMemoryEffects(emptyMap(),0,""),false)
    private fun count()=store.readableDatabase.rawQuery("SELECT count(*) FROM received_chat_replies",null).use{it.moveToFirst();it.getInt(0)}
    @Test fun coldClaimOnceAndStopKeepsOnlyShownPrefix()=runBlocking{
        val old=ChatLedger(store,"old")
        val a=old.begin("a","本地甲","cfg");val b=old.begin("b","本地乙","cfg")
        val result=receipt(old,a)
        assertTrue(old.recordSpoken(a.id,1,"一",AppMutationGate.dataEpoch()))
        assertTrue(old.saveReceived(a,result,ChatAttemptLease()){true})
        assertEquals(TurnState.PENDING,old.all().first{it.id==a.id}.state)
        store.close();store=Store(context,name)
        val fresh=ChatLedger(store,"fresh")
        assertEquals(1,fresh.recoverInterrupted())
        assertEquals(TurnState.INTERRUPTED,fresh.all().first{it.id==b.id}.state)
        assertEquals(result,fresh.claimReceived().single().second)
        assertTrue(fresh.claimReceived().isEmpty())
        assertFalse(old.run { ChatLedger(store,"old").interrupt(a.id,1,"二") })
        assertTrue(fresh.interrupt(a.id,1,"一"));assertEquals("一",fresh.spoken(a.id));assertEquals(0,count())
    }
    @Test fun stickerReceiptSurvivesLibraryRemovalAndColdClaimButStopCannotPublishItsTail():Unit=runBlocking {
        val bytes=StickerFixtures.gif
        Stickers.add(store,bytes.inputStream())
        val e=Stickers.list(store.readableDatabase).single()
        Stickers.update(store.writableDatabase,e,"挥手")
        val art=StickerSnapshot(e.hash,"挥手","manual")
        val ledger=ChatLedger(store,"old")
        val layout=OrderedChatReply.encode(listOf(ReplyPart("已显示",false),ReplyPart("",false,true),ReplyPart("再见",false)))
        for(role in listOf("a","b")) {
            val turn=ledger.begin(role,"发个表情包","cfg")
            val received=receipt(ledger,turn).copy(bubbles=listOf("已显示","再见"),replyLayout=layout,sticker=art)
            assertTrue(ledger.recordSpoken(turn.id,1,"已显示",AppMutationGate.dataEpoch()))
            assertTrue(ledger.saveReceived(turn,received,ChatAttemptLease()){true})
        }
        Stickers.remove(store,setOf(e.id))
        assertTrue(Stickers.file(store,e.hash).exists())
        store.close();store=Store(context,name)
        val fresh=ChatLedger(store,"fresh")
        assertEquals(0,fresh.recoverInterrupted())
        val claims=fresh.claimReceived()
        assertEquals(2,claims.size);assertTrue(fresh.claimReceived().isEmpty())
        for((turn,result) in claims) {
            if(turn.friendId=="a"){
                assertTrue(fresh.interrupt(turn.id,1,fresh.spoken(turn.id)))
                assertNull(store.messagesFor("a").last().sticker)
                assertEquals("已显示",store.messagesFor("a").last().text)
            }else{
                val body=result.bubbles.joinToString("\n\n")
                suspend fun publish()=fresh.finishWithMemory(turn.id,1,body,onCompleted={db->OrderedChatReply.save(db,turn.id,result.replyLayout)},
                    displayReasoning="",sticker=result.sticker,layout=result.replyLayout)
                assertTrue(publish());assertFalse(publish())
                assertEquals(art,store.messagesFor("b").last().sticker)
                assertEquals(body,store.messagesFor("b").last().text)
            }
        }
        assertEquals(0,count())
        Stickers.directory(store).deleteRecursively()
    }

    private suspend fun failSticker(
        ledger: ChatLedger, role: String, first: String, shown: Boolean, deleted: Boolean = false
    ): ChatTurn {
        if (Stickers.list(store.readableDatabase).isEmpty()) Stickers.add(store, StickerFixtures.gif.inputStream())
        val sticker = Stickers.list(store.readableDatabase).single()
        Stickers.update(store.writableDatabase, sticker, "挥手")
        val turn = ledger.begin(role, "合成资料有更正", "cfg")
        val parts = listOfNotNull(first.takeIf { it.isNotEmpty() }?.let { ReplyPart(it, false) },
            ReplyPart("", false, true), ReplyPart("尚未展示的尾段", false))
        val received = receipt(ledger, turn).copy(
            bubbles = parts.filterNot { it.sticker }.map { it.text },
            replyLayout = OrderedChatReply.encode(parts), sticker = StickerSnapshot(sticker.hash, "挥手", "manual"))
        assertTrue(ledger.saveReceived(turn, received, ChatAttemptLease()) { true })
        assertTrue(ledger.recordSpoken(turn.id, turn.attempt, first, AppMutationGate.dataEpoch(), stickerShown = shown))
        if (deleted) {
            val message = requireNotNull(ledger.all().single { it.id == turn.id }.assistantMessageId)
            store.writableDatabase.execSQL("INSERT OR REPLACE INTO message_state(message_id,revision,deleted) VALUES(?,2,1)", arrayOf(message))
        }
        ledger.fail(turn.id, turn.attempt, ChatFailure.SOURCE_CHANGED)
        assertEquals(0, count())
        return ledger.all().single { it.id == turn.id }.also { assertEquals(TurnState.FAILED, it.state) }
    }

    @Test fun failureKeepsOnlyAnAcknowledgedStickerAndRespectsDeletion(): Unit = runBlocking {
        val ledger = ChatLedger(store)
        val unseen = failSticker(ledger, "a", "看过文字", shown = false)
        val only = failSticker(ledger, "b", "", shown = true)
        assertNull(store.message(requireNotNull(unseen.assistantMessageId))?.sticker)
        val visible = requireNotNull(store.message(requireNotNull(only.assistantMessageId)))
        assertEquals("", visible.text)
        assertEquals("挥手", visible.sticker?.label)
        assertEquals(0, visible.stickerPosition)
        assertEquals(listOf(ReplyPart("", false, true)), OrderedChatReply.decode(visible.text, only.replyLayout))
        val removed = failSticker(ledger, "a", "已删除", shown = true, deleted = true)
        val message = requireNotNull(store.message(requireNotNull(removed.assistantMessageId)))
        assertTrue(message.deleted)
        assertNull(message.sticker)
        assertNull(removed.replyLayout)
    }

    @Test fun retryContinuesAfterShownStickerWithoutSendingItTwice(): Unit = runBlocking {
        val ledger = ChatLedger(store)
        val failed = failSticker(ledger, "a", "看过文字", shown = true)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val vault = ModelVault(context, name, store)
        try {
            vault.save(ModelConfig("cfg", "合成", "custom", "https://example.invalid/v1", "fake"), "synthetic-only")
            vault.setPurpose(ModelPurpose.CHAT, "cfg")
            val repo = ProcessingRepository(store)
            val client = object : TextChatClient {
                override suspend fun complete(config: ModelConfig, key: String, request: TextChatRequest): TextChatResult {
                    syntheticCompanionStage(request)?.let { return it }
                    return TextChatResult.Success("继续聊。")
                }
            }
            val runner = ConversationRunner(scope, store, vault, client, repo,
                MemoryEngine(scope, repo, ModelAccess(vault), client, {}), {}, {})
            withContext(Dispatchers.Main.immediate) {
                assertTrue(runner.retry(failed))
                withTimeout(15000) { while ("a" in runner.sending) delay(10) }
            }
            val completed = ledger.all().single()
            assertEquals(TurnState.COMPLETED, completed.state)
            assertEquals(2, completed.attempt)
            assertEquals(failed.assistantMessageId, completed.assistantMessageId)
            val reply = store.messagesFor("a").single { !it.mine }
            assertEquals("看过文字\n\n继续聊。", reply.text)
            assertEquals("挥手", reply.sticker?.label)
            assertEquals(1, reply.stickerPosition)
            assertEquals(listOf(ReplyPart("看过文字", false), ReplyPart("", false, true), ReplyPart("继续聊。", false)),
                OrderedChatReply.decode(reply.text, completed.replyLayout))
        } finally {
            scope.coroutineContext[Job]?.cancelAndJoin()
            vault.delete("cfg")
        }
    }

    @Test fun migrationPreservesPendingTurnAndSourceChangeInvalidatesReceipt()=runBlocking{
        val original=ChatLedger(store).begin("a","升级前","cfg")
        val db=store.writableDatabase
        db.execSQL("DROP TRIGGER discard_received_reply")
        db.execSQL("DROP TABLE received_chat_replies")
        db.version=18
        store.close();store=Store(context,name)
        val l=ChatLedger(store)
        assertEquals(original,l.all().single());assertEquals(0,count())
        assertTrue(l.saveReceived(original,receipt(l,original),ChatAttemptLease()){true})
        store.writableDatabase.execSQL("UPDATE chat_turns SET source_revision=source_revision+1 WHERE id=?",arrayOf(original.id))
        assertEquals(0,count());assertTrue(ChatLedger(store,"new").claimReceived().isEmpty())
    }

    @Test fun coldRestoreMasksAbsorbedBeforeInPreviewAndClearsItInReplyTransaction()=runBlocking {
        val vault=ModelVault(context,"received-cold-${System.nanoTime()}",store)
        val cfg=ModelConfig("cold-cfg","合成模型","custom","https://example.invalid/v1","fake",64000,2048)
        vault.save(cfg,"synthetic-only");vault.setPurpose(ModelPurpose.CHAT,cfg.id)
        val repo=ProcessingRepository(store)
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
        try{
            val old=ChatLedger(store,"cold-old-session")
            val companion=CompanionRepository(store){System.currentTimeMillis()}
            companion.checkContinuity(CompanionRuntime.owner);companion.beginInput("a")
            val turn=old.begin("a","冷恢复原话",cfg.id)
            repo.tx{db->ChatToolJournal.put(db,turn.id,ChatToolActivity("act-cold",turn.attempt,"正在记住","success",
                before="已经记下啦。",kind=ChatToolActivity.WRITE,tool="agent_memory_update",operation="op-cold",memoryId="mem-cold"))}
            val reply=ReceivedChatReply(listOf("已经记下啦。"),"",old.context(turn.id).stamp,
                repo.referenceStamp(store.readableDatabase,"a"),stableDigest(cfg.toString()),companion.snapshot("a"),
                ReceivedImageEffects(false,"",emptyMap(),emptyList(),emptyList(),null),
                ReceivedMemoryEffects(emptyMap(),0,stableDigest(Gson().toJson(repo.memoryRules(store.readableDatabase)))),false,
                absorbedBeforeIds=listOf("act-cold"),recoveredWrites=mapOf("old-failed" to "digest-x"))
            assertTrue(old.saveReceived(turn,reply,ChatAttemptLease()){true})
            val client=object:TextChatClient{override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest)=error("unexpected network")}
            val runner=ConversationRunner(scope,store,vault,client,repo,MemoryEngine(scope,repo,ModelAccess(vault),client,{}),{}, {},displayReplies=true)
            withContext(Dispatchers.Main.immediate){runner.restoreReceived()}
            withTimeout(15000){while(withContext(Dispatchers.Main){runner.previews["a"]?.bubbles?.size!=1})delay(10)}
            val preview=withContext(Dispatchers.Main){runner.previews.getValue("a")}
            assertEquals("",preview.tools.single{it.id=="act-cold"}.before)
            assertEquals(listOf("已经记下啦。"),preview.bubbles)
            assertEquals("已经记下啦。",ChatLedger(store).activities(turn.id).single{it.id=="act-cold"}.before)
            withContext(Dispatchers.Main){runner.acknowledge("a",preview.turnId,preview.attempt,1)}
            withTimeout(15000){while(withContext(Dispatchers.Main){"a" in runner.sending})delay(10)}
            val done=ChatLedger(store).all().single{it.id==turn.id}
            assertEquals(TurnState.COMPLETED,done.state)
            assertEquals("已经记下啦。",store.messagesFor("a").last().text)
            val stored=ChatLedger(store).activities(turn.id).single{it.id=="act-cold"}
            assertEquals("",stored.before)
            assertEquals("success",stored.state)
            assertEquals("mem-cold",stored.memoryId)
            assertTrue(ChatLedger(store).claimReceived().isEmpty())
        }finally{
            scope.cancel();vault.list().forEach{vault.delete(it.id)}
        }
    }

    @Test fun oldReceiptJsonWithoutNewFieldsStillClaimsWithNullDefaults()=runBlocking {
        val ledger=ChatLedger(store,"old-session")
        val turn=ledger.begin("a","旧收据原话","cfg")
        val original=receipt(ledger,turn).copy(absorbedBeforeIds=listOf("act-1"),recoveredWrites=mapOf("failed" to "digest"))
        assertTrue(ledger.saveReceived(turn,original,ChatAttemptLease()){true})
        val gson=Gson()
        val tree=gson.toJsonTree(original).asJsonObject
        tree.remove("absorbedBeforeIds");tree.remove("recoveredWrites")
        store.writableDatabase.execSQL("UPDATE received_chat_replies SET payload=? WHERE turn_id=? AND attempt=?",
            arrayOf(tree.toString(),turn.id,turn.attempt.toString()))
        val (claimedTurn,claimed)=ChatLedger(store,"fresh").claimReceived().single()
        assertEquals(turn.id,claimedTurn.id)
        assertEquals(listOf("一","二"),claimed.bubbles)
        assertNull(claimed.absorbedBeforeIds)
        assertNull(claimed.recoveredWrites)
    }
    @Test fun staleAttemptAndFailedWriteNeverDeclareSuccess()=runBlocking{
        val l=ChatLedger(store);val a=l.begin("a","本地","cfg")
        val r=receipt(l,a)
        assertFalse(l.saveReceived(a,r,ChatAttemptLease()){false})
        assertTrue(l.fail(a.id,1,ChatFailure.NETWORK))
        val next=requireNotNull(l.retry(a.id,"cfg"))
        assertFalse(l.saveReceived(a,r,ChatAttemptLease()){true})
        val payload=receipt(l,next)
        store.writableDatabase.execSQL("CREATE TRIGGER fail_receipt BEFORE INSERT ON received_chat_replies BEGIN SELECT RAISE(ABORT,'write failed'); END")
        assertTrue(runCatching{l.saveReceived(next,payload,ChatAttemptLease()){true}}.isFailure)
        assertEquals(0,count());assertEquals(TurnState.PENDING,l.all().single().state)
        store.writableDatabase.execSQL("DROP TRIGGER fail_receipt")
        assertTrue(l.saveReceived(next,payload,ChatAttemptLease()){true})
        assertTrue(runCatching{l.finishWithMemory(next.id,next.attempt,"一\n\n二",onCompleted={error("settlement failure")})}.isFailure)
        assertEquals(1,count());assertEquals(TurnState.PENDING,l.all().single().state)
        assertTrue(l.finish(next.id,next.attempt,"一\n\n二"));assertEquals(0,count());assertEquals(1,store.messages().count{!it.mine})
    }
}
