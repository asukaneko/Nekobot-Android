package app.lianxu.independent

import androidx.test.platform.app.InstrumentationRegistry
import com.google.gson.JsonObject
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

/** P0-1 regression: stopping live research work must never delete authored receipts outside the caller's DB transaction. */
class ResearchDeletionIsolationAndroidTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private class Fixture(val store:Store,val dbName:String,val namespace:String,val vault:ModelVault) {
        val backup get()=BackupRepository(store,vault)
    }
    private val fixtures=mutableListOf<Fixture>()

    private fun fixture():Fixture {
        val id=System.nanoTime()
        val dbName="research-delete-$id.db"
        val namespace="research-delete-vault-$id"
        val store=Store(context,dbName)
        val vault=ModelVault(context,namespace,store)
        return Fixture(store,dbName,namespace,vault).also{fixtures+=it}
    }

    @After fun cleanup(){
        fixtures.forEach{f->
            runCatching{f.vault.list().forEach{f.vault.delete(it.id)}}
            runCatching{File(context.noBackupFilesDir,f.namespace).deleteRecursively()}
            runCatching{Stickers.directory(f.store).deleteRecursively()}
            f.store.close()
            context.deleteDatabase(f.dbName)
        }
    }

    private val evidence=listOf(ResearchEvidence("营业公告","https://example.invalid/hours","周六九点关门"))

    private suspend fun deliverResearch(store:Store,role:String,question:String,answer:String):Pair<String,ResearchTask>{
        val ledger=ChatLedger(store)
        val tasks=ResearchTasks(store)
        val turn=ledger.begin(role,question,"fixture")
        val id=tasks.submit(turn,question,"public","stamp"){true}
        assertTrue(tasks.claim(id,"owner"))
        assertTrue(ledger.finish(turn.id,turn.attempt,"已收到，这就去查。"))
        assertTrue(tasks.step(id))
        assertTrue(tasks.finish(id,"ready",answer,evidence))
        assertNotNull(tasks.deliver(id){true})
        return id to requireNotNull(tasks.one(id))
    }

    private suspend fun leavePending(store:Store,role:String,question:String):String{
        val ledger=ChatLedger(store)
        val tasks=ResearchTasks(store)
        val turn=ledger.begin(role,question,"fixture")
        val id=tasks.submit(turn,question,"public","stamp"){true}
        assertTrue(tasks.claim(id,"pending-owner"))
        assertTrue(ledger.finish(turn.id,turn.attempt,"稍等，我查一下。"))
        val pending=requireNotNull(tasks.one(id))
        assertTrue(pending.message==0L && pending.running)
        return id
    }

    private fun pack(export:BackupRepository.Export):BackupArchive.Package =
        ByteArrayOutputStream().also{BackupArchive.write(export.root,export.files,it)}.toByteArray().inputStream().use(BackupArchive::read)

    private fun rolePackage(root:JsonObject):RoleArchive.Package =
        ByteArrayOutputStream().also{RoleArchive.write(root,it)}.toByteArray().inputStream().use(RoleArchive::read)

    @Test fun fullKeyedOverwriteWithWrongPasswordKeepsDeliveredReceiptAndSource()=runBlocking{
        val source=fixture()
        source.store.add(listOf(Friend("s","备份源角色","合成角色")),false)
        source.vault.save(ModelConfig("service","合成服务","custom","https://example.invalid/v1","fixture-model",32000,1024),"synthetic-secret-key")
        source.vault.setPurpose(ModelPurpose.CHAT,"service")
        val good="synthetic-export-passphrase".toCharArray()
        val wrong="synthetic-wrong-passphrase".toCharArray()
        val archiveBytes=source.backup.export(null,true,good).use{data->
            ByteArrayOutputStream().also{BackupArchive.write(data.root,data.files,it)}.toByteArray()
        }

        val target=fixture()
        target.store.add(listOf(Friend("a","目标角色","合成角色")),false)
        val (id,beforeTask)=deliverResearch(target.store,"a","河边书店周末几点关门","周六九点关门。")
        val beforeMessages=target.store.messagesFor("a")
        assertTrue(beforeMessages.any{it.id==beforeTask.source&&it.text=="河边书店周末几点关门"})
        assertTrue(beforeMessages.any{it.id==beforeTask.message&&it.text=="周六九点关门。"})

        BackupArchive.read(archiveBytes.inputStream()).use{archive->
            assertTrue(archive.includesKeys)
            val plan=target.backup.preview(archive,"REPLACE")
            val failure=runCatching{target.backup.commit(plan,true,password=wrong)}.exceptionOrNull()
            assertNotNull("错误密码必须拒绝覆盖",failure)
            assertTrue("应报告密码不对而不是继续覆盖：$failure",failure is BackupKeySeal.WrongPassword)
        }

        val afterTask=requireNotNull(ResearchTasks(target.store).one(id))
        assertEquals(beforeTask,afterTask)
        assertEquals(beforeMessages,target.store.messagesFor("a"))
        assertNotNull(target.store.message(afterTask.source))
        assertNotNull(target.store.message(afterTask.message))
        assertEquals(evidence,ResearchEvidence.decode(afterTask.evidence))
        target.backup.export("a",false).use{exported->
            val role=exported.root["roles"].asJsonArray.single().asJsonObject
            assertTrue("已投递回执必须仍可随备份导出",role["assets"].asJsonArray.any{ResearchBackup.matches(it.asJsonObject)})
        }
    }

    @Test fun failedRoleDeletionKeepsDeliveredReceiptAndSource()=runBlocking{
        val f=fixture()
        f.store.add(listOf(Friend("a","目标角色","合成角色")),false)
        val (id,beforeTask)=deliverResearch(f.store,"a","书店营业时间","九点关门。")
        val beforeMessages=f.store.messagesFor("a")

        // Validation failure: stale preview after role data changed.
        val stale=f.backup.previewRoleDeletion("a")
        f.store.writableDatabase.execSQL("UPDATE friends SET bio=? WHERE id=?",arrayOf<Any>("资料已变化","a"))
        val staleFailure=runCatching{f.backup.deleteRole(stale,true)}.exceptionOrNull()
        assertNotNull(staleFailure)
        assertEquals(beforeTask,ResearchTasks(f.store).one(id))
        assertEquals(beforeMessages,f.store.messagesFor("a"))

        // Mid-transaction rollback: clearRole runs, then the transaction fails.
        val fresh=f.backup.previewRoleDeletion("a")
        val rollbackFailure=runCatching{
            f.backup.deleteRole(fresh,true,checkpoint={error("synthetic deletion rollback")})
        }.exceptionOrNull()
        assertEquals("synthetic deletion rollback",rollbackFailure?.message)

        val afterTask=requireNotNull(ResearchTasks(f.store).one(id))
        assertEquals(beforeTask,afterTask)
        assertEquals(beforeMessages,f.store.messagesFor("a"))
        assertNotNull(f.store.message(afterTask.source))
        assertNotNull(f.store.message(afterTask.message))
        assertEquals(evidence,ResearchEvidence.decode(afterTask.evidence))
        assertTrue(f.store.friends().any{it.id=="a"})
    }

    @Test fun roleScopeOverwriteKeepsDeliveredReceiptAndOnlyClearsItsPendingWork()=runBlocking{
        val f=fixture()
        f.store.add(listOf(Friend("a","目标角色","合成角色"),Friend("b","来源角色","另一角色")),false)
        val (deliveredId,beforeTask)=deliverResearch(f.store,"a","旧问题","旧回答。")
        val pendingA=leavePending(f.store,"a","还没答的问题")
        val pendingB=leavePending(f.store,"b","另一个角色的挂起问题")
        val beforeMessages=f.store.messagesFor("a")
        val transfer=RoleArchiveRepository(f.store)
        val sourceArchive=rolePackage(transfer.export("b",false))

        // First commit fails after deletePendingRoleInTx, so rollback must restore the pending row too.
        val interrupted=transfer.preview(sourceArchive,"a")
        val rollbackFailure=runCatching{
            transfer.commit(interrupted,true,checkpoint={error("synthetic role archive rollback")})
        }.exceptionOrNull()
        assertEquals("synthetic role archive rollback",rollbackFailure?.message)
        assertNotNull("回滚后未投递任务不能丢",ResearchTasks(f.store).one(pendingA))
        assertEquals(beforeMessages,f.store.messagesFor("a"))
        assertEquals(beforeTask,ResearchTasks(f.store).one(deliveredId))
        assertEquals("目标角色",f.store.friends().single{it.id=="a"}.name)

        // Successful role-only overwrite keeps delivered receipts/sources and removes only pending work.
        val plan=transfer.preview(sourceArchive,"a")
        val newId=transfer.commit(plan,true)
        assertEquals("a",newId)
        assertEquals("来源角色",f.store.friends().single{it.id=="a"}.name)
        assertNull("仅未投递的挂起任务应被清理",ResearchTasks(f.store).one(pendingA))
        assertNotNull("其他角色的任务不受影响",ResearchTasks(f.store).one(pendingB))
        val kept=requireNotNull(ResearchTasks(f.store).one(deliveredId))
        assertEquals(beforeTask,kept)
        assertEquals(beforeMessages,f.store.messagesFor("a"))
        assertNotNull(f.store.message(kept.source))
        assertNotNull(f.store.message(kept.message))
        assertEquals(evidence,ResearchEvidence.decode(kept.evidence))
    }
}
