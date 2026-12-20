package app.lianxu.independent

import androidx.test.platform.app.InstrumentationRegistry
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Test
import org.junit.Assert.*
import java.io.ByteArrayOutputStream
import java.io.File

/** Upgrade/import fixtures only: no real provider, user database or phone. */
class RetiredRelationshipAndroidTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private suspend fun seed(store:Store){
        store.add(listOf(Friend("a","合成甲","迁移测试")),false)
        val ledger=ChatLedger(store);val turn=ledger.begin("a","合成原话","unused")
        assertTrue(ledger.finish(turn.id,1,"合成回复"))
        ProcessingRepository(store).manualSave("a",null,"应保留的记忆",MemoryCategory.STATE_FACT,true,true,MemoryAbout.USER)
        CompanionRepository(store).beginInput("a")
        store.updateRolePrompts("a"){it.copy(initialRelationship="老朋友",characterDefinition="合成人设")}
    }
    private fun assertAbsent(store:Store){
        assertFalse(store.readableDatabase.rawQuery("SELECT 1 FROM sqlite_master WHERE name IN ('relationship_state','relationship_history','relationship_jobs')",null).use{it.moveToFirst()})
    }
    private val retiredHistory = listOf("memory_history", "message_history")
    private fun addLegacyHistory(tables: JsonObject) {
        retiredHistory.forEach { name ->
            assertFalse(tables.has(name))
            tables.add(name, JsonArray().apply { add(JsonObject().apply {
                if (name == "memory_history") {
                    addProperty("memory_id", "retired"); addProperty("version", 1); addProperty("json", "{}")
                } else {
                    addProperty("message_id", 1); addProperty("revision", 1); addProperty("body", "旧原话"); addProperty("deleted", 0)
                }
            }) })
        }
    }
    @Test fun version21PreservesCurrentRecordsAndDropsBothHistoryTables()=runBlocking {
        val name="history-migration-${System.nanoTime()}.db"
        var store=Store(context,name)
        try {
            seed(store)
            val messages=store.messages()
            val memories=ProcessingRepository(store).memories("a")
            val db=store.writableDatabase
            // 迁移必须到达产品当前的 schema（与 versionEightUpgradeDeletesOnlySixDimensionalData 同一写法），
            // 不写死当时退役两张历史表时的 v26。
            val currentVersion=db.version
            retiredHistory.forEach {
                db.execSQL("CREATE TABLE $it(body TEXT)")
                db.execSQL("INSERT INTO $it VALUES('旧内容')")
            }
            db.version=21;store.close();store=Store(context,name)
            assertEquals(currentVersion,store.readableDatabase.version)
            retiredHistory.forEach {
                assertFalse(store.readableDatabase.rawQuery("SELECT 1 FROM sqlite_master WHERE name=?",arrayOf(it)).use { row->row.moveToFirst() })
            }
            assertEquals(messages,store.messages())
            assertEquals(memories,ProcessingRepository(store).memories("a"))
        } finally { store.close();context.deleteDatabase(name) }
    }
    @Test fun oldBackupsCannotRestoreRemovedData():Unit=runBlocking {
        val name="retire-import-${System.nanoTime()}";val store=Store(context,"$name.db");val vault=ModelVault(context,name,store)
        try{
            seed(store);val repo=ProcessingRepository(store);val backup=BackupRepository(store,vault)
            val old=backup.export()
            val role=old.root["roles"].asJsonArray[0].asJsonObject
            addLegacyHistory(role["tables"].asJsonObject)
            RetiredRelationshipData.tables.forEach{role["tables"].asJsonObject.add(it,JsonArray().apply{add(JsonObject().apply{addProperty("json","old-six-data")})})}
            val prefs=role["preferences"].asJsonObject
            val prompts=JSONObject(prefs[RolePromptStore.key("a")].asString).put("initialScores",JSONObject().put("TRUST",99))
            prefs.addProperty(RolePromptStore.key("a"),prompts.toString())
            val bytes=ByteArrayOutputStream().also{BackupArchive.write(old.root,old.files,it)}.toByteArray()
            val pack=BackupArchive.read(bytes.inputStream())
            val id=backup.commit(backup.preview(pack,"ADD")).single()
            assertAbsent(store);assertEquals(1,repo.memories(id).size);assertEquals(2,store.messages().count{it.friendId==id})
            assertEquals("老朋友",RolePromptStore.decode(store.preference(RolePromptStore.key(id),"")).initialRelationship)
            assertFalse(store.preference(RolePromptStore.key(id),"").contains("initialScores"))
            // The original portable v1 role format also strips retired fields on read.
            val legacy=RoleArchiveRepository(store).export("a",true)
            addLegacyHistory(legacy["records"].asJsonObject)
            legacy["prompts"].asJsonObject.add("initialScores",JsonObject())
            RetiredRelationshipData.tables.forEach{legacy["records"].asJsonObject.add(it,JsonArray())}
            val legacyPack=RoleArchive.read(ByteArrayOutputStream().also{RoleArchive.write(legacy,it)}.toByteArray().inputStream())
            assertFalse(legacyPack.raw.contains("initialScores"));assertFalse(legacyPack.raw.contains("relationship_state"))
            val legacyRepo=RoleArchiveRepository(store);val copy=legacyRepo.commit(legacyRepo.preview(legacyPack,null))
            assertEquals(1,repo.memories(copy).size)
            InstrumentationRegistry.getArguments().getString("legacyFixture")?.let { filename ->
                val file=File(context.getExternalFilesDir(null),filename)
                file.inputStream().use { input -> BackupArchive.read(input) }.use { oldPack ->
                    val restored=backup.commit(backup.preview(oldPack,"ADD")).single()
                    assertEquals(36,store.messages().count{it.friendId==restored})
                    assertEquals(5,repo.memories(restored).size)
                }
            }
        }finally{vault.list().forEach{vault.delete(it.id)};store.close();context.deleteDatabase("$name.db");File(context.noBackupFilesDir,name).deleteRecursively()}
    }
}
