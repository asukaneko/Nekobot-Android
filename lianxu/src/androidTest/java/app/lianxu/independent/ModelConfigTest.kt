package app.lianxu.independent

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ModelConfigTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    @Test fun corruptSelectedRecordDoesNotHideOtherModelsOrBlockFullBackup():Unit=runBlocking{
        val ns="isolated-corrupt-${System.nanoTime()}"
        val file=File(context.noBackupFilesDir,"$ns/bad.enc");val db="$ns.db"
        Store(context,db).use{store->
            store.add(listOf(Friend("a","角色","合成资料")),false)
            val vault=ModelVault(context,ns,store);val good=ModelConfig("ok","合成服务","custom","https://example.invalid/v1","mock")
            try{
                vault.save(good,"synthetic-ok");vault.save(good.copy(id="bad"),"synthetic-bad");vault.setDefault("bad")
                file.writeBytes(byteArrayOf(0));ModelVaultCache.invalidate(ns)
                assertEquals(listOf("ok"),vault.list().map{it.id})
                val export=BackupRepository(store,vault).export(null)
                assertEquals("ok",export.root["models"].asJsonArray.single().asJsonObject["config"].asJsonObject["id"].asString)
                assertEquals("",export.root["selections"].asJsonObject[ModelPurpose.CHAT.key].asString)
                assertArrayEquals(byteArrayOf(0),file.readBytes())
            }finally{vault.delete("bad");vault.delete("ok")}
        };context.deleteDatabase(db);Unit
    }
}
