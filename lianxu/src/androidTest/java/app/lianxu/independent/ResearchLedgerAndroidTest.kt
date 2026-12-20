package app.lianxu.independent

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*

class ResearchLedgerAndroidTest {
    private val ctx=InstrumentationRegistry.getInstrumentation().targetContext
    private val store=Store(ctx,"research-ledger-"+System.nanoTime()+".db")
    private val tasks=ResearchTasks(store)
    private val ledger=ChatLedger(store)
    @Before fun setup()=runBlocking { store.add(listOf(Friend("a","甲","角色甲"),Friend("b","乙","角色乙")),false);Unit }
    @After fun cleanup(){store.close();ctx.deleteDatabase(store.databaseName)}
    private val evidence=listOf(ResearchEvidence("营业公告","https://example.invalid/read","周六九点关门"))
    @Test fun hanRecallAndHistoryKeywordsWorkOnTheDeviceRuntime() {
        val query = "故宮，藏书 𠀀林 A9"
        assertEquals(1.0, MemoryRecall.relevance(query, "故宮，藏书 𠀀林 a9"), 0.000001)
        assertTrue(MemoryRecall.relevance("𠀀林", "𠀀林") > 0.0)
        assertEquals(3, ProcessingRepository.keywordScore("故宮，藏书 A9", "故宮藏书 a9"))
        assertEquals(0, ProcessingRepository.keywordScore("故，宮", "故宮"))
    }

    @Test fun workerStoreClosesItsDatabaseOnFailure() {
        lateinit var opened: android.database.sqlite.SQLiteDatabase
        val failure = IllegalStateException("interrupted")
        val thrown = runCatching {
            Store(ctx, store.databaseName).use { other ->
                opened = other.readableDatabase
                assertTrue(opened.isOpen)
                throw failure
            }
        }.exceptionOrNull()
        assertSame(failure, thrown)
        assertFalse(opened.isOpen)
        assertTrue(store.readableDatabase.isOpen)
    }

    @Test fun pendingTurnsHoldPublicationAndReplayIsIdempotent()=runBlocking {
        val origin=ledger.begin("a","书店几点关门","chat")
        val id=tasks.submit(origin,"营业时间","public","stamp"){true}
        assertEquals(id,tasks.submit(origin,"营业时间","public","stamp"){true})
        assertTrue(tasks.claim(id,"dead-process"));assertFalse(tasks.claim(id,"another"))
        assertTrue(tasks.finish(id,"ready","九点",evidence));assertNull(tasks.deliver(id){true})
        assertTrue(ledger.finish(origin.id,1,"我去查"))
        val chat=ledger.begin("a","吃晚饭了吗","chat")
        assertNull(tasks.deliver(id){true});assertTrue(ledger.finish(chat.id,1,"吃过了"))
        val delivered=awaitAll(async{tasks.deliver(id){true}},async{tasks.deliver(id){true}})
        assertNotNull(delivered.first());assertEquals(delivered.first(),delivered.last())
        assertTrue(tasks.recover("fresh-process").contains(id))
        assertEquals(delivered.first(),tasks.deliver(id){true})
        assertEquals("九点",ledger.completedMessages("a").last().text)
        assertTrue(ledger.completedMessages("b").isEmpty())
        store.writableDatabase.execSQL("UPDATE chat_turns SET source_revision=source_revision+1 WHERE id=?",arrayOf(origin.id))
        assertFalse(ledger.completedMessages("a").any{it.text=="九点"})
    }
    @Test fun cancellationAndSuccessHaveOneReceiptAndNoRevival()=runBlocking {
        val origin=ledger.begin("a","旧书店","chat")
        val id=tasks.submit(origin,"旧书店","public","stamp"){true};tasks.claim(id,"old")
        assertTrue(ledger.finish(origin.id,1,"收到"))
        coroutineScope {
            val a=launch{tasks.finish(id,"ready","资料",evidence);tasks.deliver(id){true}}
            val b=launch{tasks.finish(id,"cancelled","已取消");tasks.deliver(id){true}}
            joinAll(a,b)
        }
        val row=requireNotNull(tasks.one(id))
        assertTrue(row.state in setOf("done","cancelled"));assertTrue(row.message>0)
        assertFalse(tasks.finish(id,"ready","迟到的资料",evidence))
        assertEquals(row.message,tasks.deliver(id){true})
        val next=ledger.begin("a","再查一次","chat")
        val other=tasks.submit(next,"旧书店","public","stamp"){true}
        tasks.claim(other,"old");assertTrue(tasks.step(other));assertTrue(tasks.step(other,true));assertFalse(tasks.step(other,true))
        tasks.disable("public",true);assertFalse(tasks.finish(other,"ready","晚到",evidence))
        assertTrue(ledger.finish(next.id,1,"这次取消"));tasks.deliver(other){true}
        tasks.disable("public",false);assertFalse(tasks.claim(other,"new"))
        assertEquals("cancelled",tasks.one(other)?.state)
    }
    @Test fun redispatchRespectsTheVersionOfTheOriginalQuestion()=runBlocking {
        val original="查第一版问题"+"甲".repeat(1300)+"请列出两项细节。"
        val turn=ledger.begin("a",original,"fixture")
        val old=tasks.submit(turn,"第一版","public","stamp"){true}
        store.writableDatabase.execSQL("UPDATE chat_turns SET source_revision=source_revision+1 WHERE id=?",arrayOf(turn.id))
        val next=tasks.submit(turn,"第二版","public","stamp"){true}
        assertNotEquals(old,next)
        assertEquals(next,tasks.submit(turn,"第二版","public","stamp"){true})
        tasks.claim(old,"old");assertFalse(tasks.step(old))
        val stale=requireNotNull(tasks.one(old))
        assertFalse(tasks.canSend(stale))
        assertNull(tasks.originalQuestion(stale))
        tasks.claim(next,"current");assertTrue(tasks.step(next))
        val current=requireNotNull(tasks.one(next))
        assertTrue(tasks.canSend(current))
        assertEquals(original,tasks.originalQuestion(current))
        val other=ledger.begin("b","角色乙的私人问题","fixture")
        store.writableDatabase.execSQL("UPDATE research_tasks SET source_id=? WHERE id=?",arrayOf<Any>(other.userMessageId,next))
        assertNull(tasks.originalQuestion(current))
        store.writableDatabase.execSQL("UPDATE research_tasks SET source_id=? WHERE id=?",arrayOf<Any>(turn.userMessageId,next))
        CompanionRepository(store).forget("a",turn.userMessageId)
        assertFalse(tasks.canSend(current))
        assertNull(tasks.originalQuestion(current))
    }
    @Test fun replacingOrDeletingRoleRevokesOnlyItsUnpublishedWork()=runBlocking {
        val repo=RoleArchiveRepository(store)
        val saved=RoleArchive.validateRoot(repo.export("a",false))
        suspend fun working(role:String):String {
            val chat=ledger.begin(role,"查这间书店","fixture")
            val id=tasks.submit(chat,"营业时间","public","stamp"){true}
            tasks.claim(id,"process");ledger.finish(chat.id,1,"收到")
            return id
        }
        val first=working("a")
        val other=working("b")
        repo.commit(repo.preview(saved,"a"),true)
        assertNull(tasks.one(first));assertFalse(tasks.finish(first,"ready","迟到",evidence))
        val next=working("a")
        val backup=BackupRepository(store,ModelVault(ctx,"delete-research-"+System.nanoTime(),store))
        backup.deleteRole(backup.previewRoleDeletion("a"),true)
        assertNull(tasks.one(next))
        assertTrue(tasks.finish(other,"ready","乙的结果",evidence))
        assertNotNull(tasks.deliver(other){true})
    }
    @Test fun reopenedStoreRecoversInterruptedAttemptWithoutReplayingIt()=runBlocking {
        val origin=ledger.begin("a","再核对一次","chat")
        val id=tasks.submit(origin,"书店","public","stamp"){true}
        tasks.claim(id,"previous-process");tasks.step(id,true);ledger.finish(origin.id,1,"好")
        Store(ctx,store.databaseName).use { reopened->
            val recovered=ResearchTasks(reopened)
            assertTrue(id in recovered.recover("next-process"))
            assertFalse(recovered.claim(id,"next-process"))
            assertFalse(recovered.finish(id,"ready","迟到回调",evidence))
            val receipt=requireNotNull(recovered.deliver(id){true})
            assertEquals(receipt,tasks.deliver(id){true})
            val retry=requireNotNull(recovered.retry(id,"current"))
            assertNull(recovered.retry(id,"current"))
            assertTrue(recovered.claim(retry,"next-process"));assertFalse(recovered.step(retry,true))
            repeat(3){ assertTrue(recovered.step(retry)) }
            assertFalse(recovered.step(retry))
            assertTrue(recovered.finish(retry,"ready","已重新整理",evidence))
            recovered.deliver(retry){false}
            assertEquals("failed",recovered.one(retry)?.state)
            assertEquals("[]",recovered.one(retry)?.evidence)
            assertTrue(ledger.completedMessages("a").none{it.text=="已重新整理"})
        }
    }
    @Test fun longPlainResultIsPreservedThroughDeliveryAndFullRestore() = runBlocking {
        val text = "周六".repeat(999) + "到🌙" + "闭馆时间".repeat(86)
        val turn = ledger.begin("a","查展览","model")
        val id = tasks.submit(turn,"查展览","search","fixture") { true }
        assertTrue(tasks.claim(id,"owner"))
        assertTrue(ledger.finish(turn.id, turn.attempt, "我去查"))
        repeat(7) { assertTrue(tasks.step(id)) }
        assertTrue(tasks.finish(id,"ready",text,evidence))
        assertEquals(text,store.message(requireNotNull(tasks.deliver(id) { true }))?.text)
        checkArchive(true) { target, restore ->
            restore()
            val record = ResearchTasks(target).list().single()
            assertEquals(7,record.steps)
            assertEquals(text,record.answer)
            assertEquals(text,target.message(record.message)?.text)
            assertEquals(evidence,ResearchEvidence.decode(record.evidence))
        }
    }

    private suspend fun deliverWithSteps(backend: String, steps: Int): String {
        val question = "查询 $backend 第 $steps 组"
        val turn = ledger.begin("a", question, "model")
        val id = tasks.submit(turn, question, backend, "fixture") { true }
        assertTrue(tasks.claim(id, "owner"))
        assertTrue(ledger.finish(turn.id, turn.attempt, "我去查"))
        repeat(steps) { assertTrue(tasks.step(id)) }
        assertTrue(tasks.finish(id, "ready", "已查到 $question", evidence))
        assertNotNull(tasks.deliver(id) { true })
        return id
    }

    private suspend fun checkArchive(all: Boolean, forgeInline: Boolean = false, verify: suspend (Store, suspend () -> Unit) -> Unit) {
        val source = BackupRepository(store, ModelVault(ctx, store.databaseName, store))
        val target = Store(ctx, "research-budget-" + System.nanoTime() + ".db")
        try {
            target.add(listOf(Friend("existing", "原有角色", "保留原有记录")), false)
            val reader = BackupRepository(target, ModelVault(ctx, target.databaseName, target))
            source.export(if (all) null else "a").use { data ->
                val files = if (forgeInline) data.files.mapValues { (_, raw) ->
                    val obj = runCatching { JSONObject(String(raw, Charsets.UTF_8)) }.getOrNull()
                    if (obj != null && obj.optString("state") == "done" && obj.optString("backend") == "read")
                        obj.put("inline", true).toString().toByteArray(Charsets.UTF_8) else raw
                } else data.files
                val bytes = java.io.ByteArrayOutputStream().also { BackupArchive.write(data.root, files, it) }
                BackupArchive.read(bytes.toByteArray().inputStream()).use { archive ->
                    val plan = reader.preview(archive, if (all) "REPLACE" else "ADD")
                    verify(target) { reader.commit(plan, all) }
                }
            }
        } finally {
            target.close()
            ctx.deleteDatabase(target.databaseName)
        }
    }

    private suspend fun verifyMultiPageArchive(all: Boolean) {
        val expected = listOf("search" to 5, "search" to 14, "read" to 4)
        val originalIds = expected.map { (backend, steps) -> deliverWithSteps(backend, steps) }
        checkArchive(all) { target, restore ->
            restore()
            val restored = ResearchTasks(target).list()
            assertEquals(expected.size, restored.size)
            assertEquals(expected.toSet(), restored.map { it.backend to it.steps }.toSet())
            assertEquals(!all, target.friends().any { it.id == "existing" })
            for (row in restored) {
                assertFalse(row.id in originalIds)
                assertEquals("done", row.state)
                assertEquals(row.question, target.message(row.source)?.text)
                assertEquals("已查到 " + row.question, target.message(row.message)?.text)
                assertEquals(evidence, ResearchEvidence.decode(row.evidence))
            }
            assertTrue(ResearchTasks(target).recover("restored").isEmpty())
        }
    }

    @Test fun roleArchivePreservesMultiPageSearchBudget() = runBlocking { verifyMultiPageArchive(false) }
    @Test fun fullArchivePreservesMultiPageSearchBudget() = runBlocking { verifyMultiPageArchive(true) }

    @Test fun invalidReceiptBudgetsStillRejectAndRollBack() = runBlocking {
        val id = deliverWithSteps("read", 4)
        for ((backend, count) in listOf("read" to 5, "search" to 15, "search" to -1)) {
            store.writableDatabase.execSQL(
                "UPDATE research_tasks SET backend=?,steps=? WHERE id=?", arrayOf<Any>(backend, count, id)
            )
            checkArchive(true) { target, restore ->
                try {
                    restore()
                    fail("Invalid receipt accepted for $backend at $count steps")
                } catch (expected: IllegalArgumentException) {
                    assertTrue(expected.stackTrace.any { it.className == ResearchBackup::class.java.name })
                }
                assertEquals(listOf("existing"), target.friends().map { it.id })
                assertTrue(ResearchTasks(target).list().isEmpty())
            }
        }
    }

    @Test fun forgedInlineFlagCannotBypassBackgroundReadBudget()=runBlocking {
        val id=deliverWithSteps("read",4)
        // A forged receipt flag must not turn a 5-step background read into an allowed inline record.
        store.writableDatabase.execSQL("UPDATE research_tasks SET steps=5 WHERE id=?",arrayOf(id))
        checkArchive(true,forgeInline=true){target,restore->
            try{
                restore()
                fail("forged inline flag bypassed the background read budget")
            }catch(expected:IllegalArgumentException){
                assertTrue(expected.stackTrace.any{it.className==ResearchBackup::class.java.name})
            }
            assertEquals(listOf("existing"),target.friends().map{it.id})
            assertTrue(ResearchTasks(target).list().isEmpty())
        }
    }

    @Test fun completedEvidenceRemapsButUnfinishedJobsNeverRestore()=runBlocking {
        val vault=ModelVault(ctx,"research-vault-"+System.nanoTime(),store)
        val repo=BackupRepository(store,vault)
        val origin=ledger.begin("a","测试原话","model")
        val id=tasks.submit(origin,"测试问题","public","stamp"){true};tasks.claim(id,"old")
        ledger.finish(origin.id,1,"我去查");tasks.finish(id,"ready","找到啦",evidence);tasks.deliver(id){true}
        val next=ledger.begin("a","再查一次","model")
        val pending=tasks.submit(next,"另一个问题","public","stamp"){true}
        ledger.finish(next.id,1,"稍等")
        for(all in listOf(false,true)){
            val target=Store(ctx,"research-restore-"+System.nanoTime()+".db")
            try {
                val targetRepo=BackupRepository(target,ModelVault(ctx,"research-restore-vault-"+System.nanoTime(),target))
                repo.export(if(all)null else "a").use { export ->
                    val bytes=java.io.ByteArrayOutputStream().also{BackupArchive.write(export.root,export.files,it)}.toByteArray()
                    BackupArchive.read(bytes.inputStream()).use { archive ->
                        val ids=targetRepo.commit(targetRepo.preview(archive,if(all)"REPLACE" else "ADD"),all)
                        val row=ResearchTasks(target).list().single()
                        assertTrue(row.role in ids);assertNotEquals(id,row.id);assertNotEquals(pending,row.id)
                        assertEquals("测试原话",target.message(row.source)?.text)
                        assertEquals("找到啦",target.message(row.message)?.text)
                        assertEquals(evidence,ResearchEvidence.decode(row.evidence))
                        assertEquals("找到啦",ChatLedger(target).completedMessages(row.role).first{it.id==row.message}.text)
                        assertTrue(ResearchTasks(target).recover("new").isEmpty())
                    }
                }
            }finally{target.close();ctx.deleteDatabase(target.databaseName)}
        }
    }
}
