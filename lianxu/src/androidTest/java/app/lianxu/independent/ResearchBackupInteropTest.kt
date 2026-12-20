package app.lianxu.independent

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** The same fixture runs on the released v85 source and the current reader on one device. */
class ResearchBackupInteropTest {
    @Test fun exchangeFullArchives():Unit=runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val args=InstrumentationRegistry.getArguments()
        val writer=args.getString("writer") ?: "local"
        val reader=args.getString("reader") ?: writer
        require(writer in setOf("old","new","local") && reader in setOf("old","new","local"))
        val root=File(context.getExternalFilesDir(null),"research-interop").apply{mkdirs()}
        val name="interop-"+System.nanoTime()
        val store=Store(context,name+".db")
        val vault=ModelVault(context,name,store)
        val repo=BackupRepository(store,vault)
        val secret="synthetic-interop-key"
        fun password()="synthetic-interoperability-passphrase".toCharArray()
        try {
            store.add(listOf(Friend("library","河边书店","合成角色")),false)
            val chat=ChatLedger(store)
            val t=chat.begin("library","营业时间","service")
            assertTrue(chat.finish(t.id,1,"周末九点"))
            vault.save(ModelConfig("service","合成服务","custom","https://example.invalid/v1","fixture"),secret)
            vault.setPurpose(ModelPurpose.CHAT,"service")
            for(keys in listOf(false,true)) {
                val own=File(root,writer+"-"+keys+".zip")
                repo.export(null,keys,if(keys)password() else null).use { data->
                    own.outputStream().use { BackupArchive.write(data.root,data.files,it) }
                }
                val other=File(root,reader+"-"+keys+".zip")
                val ns="reader-"+System.nanoTime()
                val target=Store(context,ns+".db")
                val models=ModelVault(context,ns,target)
                try {
                    val backup=BackupRepository(target,models)
                    other.inputStream().use { stream -> BackupArchive.read(stream).use { archive ->
                        assertFalse(archive.root["selections"].asJsonObject.has("research"))
                        backup.commit(backup.preview(archive,"REPLACE"),true,password=if(keys)password() else null)
                    } }
                    assertEquals("service",models.purposeId(ModelPurpose.CHAT))
                    assertEquals(if(keys) secret else "",models.secret("service"))
                    val role=target.friends().single{it.name=="河边书店"}.id
                    assertEquals("周末九点",ChatLedger(target).completedMessages(role).last().text)
                } finally {
                    models.delete("service");target.close();context.deleteDatabase(ns+".db")
                }
            }
        } finally {
            vault.delete("service");store.close();context.deleteDatabase(name+".db")
        }
    }
}
