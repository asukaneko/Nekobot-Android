package app.lianxu.independent

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class HostModelBackupAndroidTest {
    @Test fun damagedLocalPurposesLeaveMirrorsAndSelectionsUntouched() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val namespace = "damaged-purposes-" + UUID.randomUUID()
        val store = Store(context, "$namespace.db")
        val vault = ModelVault(context, namespace, store)
        val file = context.noBackupFilesDir.resolve(namespace).resolve("purpose-selections")
        fun mirror(key:String) = HostModelSnapshot("one","镜像","https://example.invalid/v1","model",key,"chat",true,16000,2048)
        val first = mirror("synthetic-old")
        try {
            HostModelSync.refresh(store,vault,HostModelBridge { listOf(first) })
            assertEquals(first.config().id, vault.purposeId(ModelPurpose.CHAT))
            val broken = file.readBytes() + "broken".toByteArray()
            file.writeBytes(broken)
            val changed = mirror("synthetic-new")
            HostModelSync.refresh(store,vault,HostModelBridge { listOf(changed) })
            HostModelSync.refresh(store,vault,HostModelBridge { emptyList() })
            assertArrayEquals(broken, file.readBytes())
            assertEquals(listOf(first.config()), vault.list())
            assertEquals("synthetic-old", vault.secret(first.config().id))
            assertTrue(runCatching { vault.purposeId(ModelPurpose.CHAT) }.exceptionOrNull() is ModelVault.InvalidSelections)
        } finally {
            file.delete()
            vault.list().forEach { vault.delete(it.id) }
            store.close()
            context.deleteDatabase("$namespace.db")
            context.noBackupFilesDir.resolve(namespace).deleteRecursively()
        }
    }

    @Test fun streamedRestoreAcceptsBothPasswordVersionsAndRejectsHostConfigurations() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val namespace = UUID.randomUUID().toString()
        val store = Store(context, "$namespace.db")
        val vault = ModelVault(context, namespace, store)
        val repository = BackupRepository(store, vault)
        val local = ModelConfig("chat-1", "本地测试服务", "custom", "https://example.invalid/v1", "mock")
        val mirror = HostModelSnapshot("fixture", "宿主", local.baseUrl, local.modelId, "host-fixture-key", "chat", true, 32768, 1024).config()
        try {
            store.add(listOf(Friend("role", "角色", "测试资料")), false)
            vault.save(local, "fixture-v2")
            vault.setPurpose(ModelPurpose.CHAT, local.id)
            for ((version, password, expected) in listOf(
                Triple(1, "legacy123", "synthetic-old"), Triple(2, "fixture-password", "fixture-v2")
            )) {
                vault.save(local, "fixture-v2")
                repository.export(includeKeys = version == 2, password = if (version == 2) password.toCharArray() else null).use { snapshot ->
                    val root = snapshot.root
                    if (version == 1) {
                        root.addProperty("includesKeys", true)
                        root.add(BackupKeySeal.FIELD,com.google.gson.JsonParser.parseString("""{"v":1,"kdf":"PBKDF2WithHmacSHA256","iterations":100000,"salt":"AAAAAAAAAAAAAAAAAAAAAA==","iv":"AAAAAAAAAAAAAAAA","data":"JiYKuEmJfdGk+JhXrudJEloj7tvuqFuoB45xxSkf5g1oJ5il1fc4EOsjw6WOR/Sh3VeQnDIo+cciCw=="}"""))
                    }
                    val out = java.io.ByteArrayOutputStream()
                    BackupArchive.write(root, snapshot.files, out)
                    BackupArchive.read(out.toByteArray().inputStream()).use { archive ->
                        vault.save(local, "value-before-import")
                        val preview = repository.preview(archive, "REPLACE")
                        repository.commit(preview, true, password = password.toCharArray())
                        assertEquals(expected, vault.secret(local.id))
                        assertEquals(local.id, vault.purposeId(ModelPurpose.CHAT))
                    }
                }
            }
            vault.save(mirror, "host-fixture-key")
            repository.export().use { snapshot ->
                snapshot.root["models"].asJsonArray.single().asJsonObject["config"].asJsonObject.addProperty("id", mirror.id)
                snapshot.root["selections"].asJsonObject.addProperty(ModelPurpose.CHAT.key, mirror.id)
                val out = java.io.ByteArrayOutputStream()
                BackupArchive.write(snapshot.root, snapshot.files, out)
                BackupArchive.read(out.toByteArray().inputStream()).use { forged ->
                    assertTrue(runCatching { repository.preview(forged, "REPLACE") }.exceptionOrNull() is IllegalArgumentException)
                }
                assertEquals("host-fixture-key", vault.secret(mirror.id))
                assertEquals(local.id, vault.purposeId(ModelPurpose.CHAT))
            }
        } finally {
            vault.list().forEach { vault.delete(it.id) }
            store.close()
            context.deleteDatabase("$namespace.db")
            context.noBackupFilesDir.resolve(namespace).deleteRecursively()
        }
    }

    @Test fun mirrorsFollowAndSecretsStayOutOfRestoreAndExport() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val scope = UUID.randomUUID().toString()
        val store = Store(context, scope)
        val vault = ModelVault(context, scope, store)
        val key = "fixture-host-secret"
        val host = HostModelSnapshot("host-source","Fixture","https://example.test/v1","sample",
            key,"chat",true,16384,2048)
        val id = host.config().id
        var rows = listOf(host)
        val bridge = HostModelBridge { rows }
        val local = host.config().copy(id="private-local",contextTokens=32768)
        try {
            vault.save(local,"fixture-local-secret")
            HostModelSync.refresh(store,vault,bridge)
            assertEquals(id,vault.defaultId())
            val stamp = vault.recordStamp(id)
            val selection = vault.selectionStamp(ModelPurpose.CHAT)
            HostModelSync.refresh(store,vault,bridge)
            assertEquals(stamp,vault.recordStamp(id))
            assertEquals(selection,vault.selectionStamp(ModelPurpose.CHAT))
            rows = listOf(HostModelSnapshot("host-source","Fixture","https://example.test/v1","sample",
                key,"chat",true,16384,2048,supportsStream = false))
            HostModelSync.refresh(store,vault,bridge)
            assertFalse(vault.list().single { it.id == id }.streamReplies)
            assertNotEquals(stamp, vault.recordStamp(id))
            val streamStamp = vault.recordStamp(id)
            HostModelSync.refresh(store,vault,bridge)
            assertEquals(streamStamp, vault.recordStamp(id))
            HostModelSync.select(store,vault,ModelPurpose.REVIEW,id)
            assertEquals(id,ModelAccess(vault).reviewCredential()?.config?.id)
            for (withKeys in listOf(false,true)) {
                val (models, selections) = vault.backup(withKeys)
                assertEquals(listOf(local.id), models.map { it.config.id })
                assertEquals("", selections[ModelPurpose.CHAT])
                assertEquals("", selections[ModelPurpose.REVIEW])
                assertTrue(models.none { it.secret == key })
            }
            HostModelSync.select(store,vault,ModelPurpose.MEMORY,id)
            val pass = "synthetic-password"
            BackupRepository(store,vault).export(includeKeys=true,password=pass.toCharArray()).use { export ->
                assertEquals(2, export.root[BackupKeySeal.FIELD].asJsonObject["v"].asInt)
                for (field in listOf("id", "providerId", "baseUrl")) {
                    val altered = export.root.deepCopy()
                    altered["models"].asJsonArray.single().asJsonObject["config"].asJsonObject.addProperty(field, "changed")
                    assertThrows(BackupKeySeal.EndpointChanged::class.java) { BackupKeySeal.open(altered, pass.toCharArray()) }
                }
                val opened = BackupKeySeal.open(export.root,pass.toCharArray())
                assertFalse(opened.toString().contains(key))
                assertFalse(opened.toString().contains(id))
                assertTrue(opened.toString().contains("fixture-local-secret"))
                assertFalse(opened.toString().contains(FOLLOW_PREFIX))
            }
            val (saved, selections) = vault.backup(false)
            assertTrue(runCatching {
                vault.prepareRestore(listOf(BackupModel(host.config(), key)),selections,true)
            }.isFailure)
            val staged = vault.prepareRestore(saved,selections,false)
            try {
                assertEquals(listOf(local.id), staged.directory.listFiles().orEmpty().filter { it.extension=="enc" }.map { it.nameWithoutExtension })
            } finally { vault.abort(staged) }
            HostModelSync.select(store,vault,ModelPurpose.CHAT,local.id)
            rows = listOf(HostModelSnapshot("host-source","Renamed","https://example.test/v1","other",
                "rotated-fixture","chat",true,32768,2048))
            HostModelSync.refresh(store,vault,bridge)
            assertEquals(local.id,vault.defaultId())
            assertEquals("rotated-fixture",vault.secret(id))
            assertNotEquals(stamp,vault.recordStamp(id))
            HostModelSync.select(store,vault,ModelPurpose.CHAT,"")
            HostModelSync.refresh(store,vault,bridge)
            assertEquals("",vault.defaultId())
            HostModelSync.select(store,vault,ModelPurpose.CHAT,local.id)
            rows = emptyList()
            HostModelSync.refresh(store,vault,bridge)
            assertEquals(listOf(local),vault.list())
            assertEquals(local.id,vault.defaultId())
            assertEquals("",vault.purposeId(ModelPurpose.MEMORY))
        } finally {
            vault.list().forEach { vault.delete(it.id) }
            store.close()
            context.deleteDatabase(scope)
            context.noBackupFilesDir.resolve(scope).deleteRecursively()
        }
    }
}
