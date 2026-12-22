package app.lianxu.independent

import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class ResearchFailureArchiveTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = Store(context, "research-failure-" + System.nanoTime() + ".db")
    private val role = "bookshop"
    private val explanation = "书店网站暂时连不上，我没能核实营业时间。"

    @Before fun setup() = runBlocking { store.add(listOf(Friend(role,"林间","合成测试角色")),false);Unit }
    @After fun cleanup() { store.close();context.deleteDatabase(store.databaseName) }

    private suspend fun fail(state: String, question: String): ResearchTask {
        val ledger = ChatLedger(store)
        val tasks = ResearchTasks(store)
        val turn = ledger.begin(role,question,"fixture")
        val id = tasks.submit(turn,question,"public","stamp"){true}
        assertTrue(tasks.claim(id,"owner"))
        assertTrue(ledger.finish(turn.id,turn.attempt,"我去查"))
        assertTrue(tasks.finish(id,state,if(state=="tool_offline")explanation else ResearchRetry.OFFLINE))
        assertNotNull(tasks.deliver(id){true})
        return requireNotNull(tasks.one(id))
    }

    private suspend fun assertContext(db: Store, row: ResearchTask) {
        val message = requireNotNull(db.message(row.message))
        val fact = ChatLedger(db).completedMessages(row.role).single{it.id==row.message}.text
        assertTrue(row.failed)
        assertTrue(fact.contains(row.question))
        assertTrue(fact.contains("未完成"))
        assertEquals(row.state=="tool_offline",fact.contains(explanation))
        assertEquals(if(row.state=="tool_offline")explanation else ResearchRetry.OFFLINE,message.text)
        assertTrue(ResearchEvidence.decode(row.evidence).isEmpty())
    }

    @Test fun bothFailureKindsSurviveWholeAndSingleRoleRestoreWithRemappedAnchors() = runBlocking {
        val originals = listOf(fail("tool_offline","书店几点开门？"),fail("offline","咖啡馆有活动吗？")).associateBy{it.state}
        val backup = BackupRepository(store,ModelVault(context,store.databaseName,store))
        for(all in listOf(false,true)){
            val target = Store(context,"research-failure-restore-"+System.nanoTime()+".db")
            try {
                val destination = BackupRepository(target,ModelVault(context,target.databaseName,target))
                backup.export(if(all)null else role).use { export ->
                    val assets = export.root["roles"].asJsonArray.single().asJsonObject["assets"].asJsonArray
                    val failureKinds = assets.map{it.asJsonObject}.filter(ResearchBackup::matches).map{asset->
                        val json = BackupAssetIO.open(export.files,asset["entry"].asString).bufferedReader().use{JSONObject(it.readText())}
                        assertEquals("failed",json.getString("state"))
                        json.getString("failureKind")
                    }
                    assertEquals(originals.keys,failureKinds.toSet())
                    val bytes = ByteArrayOutputStream().also{BackupArchive.write(export.root,export.files,it)}.toByteArray()
                    BackupArchive.read(bytes.inputStream()).use { archive ->
                        val roles = destination.commit(destination.preview(archive,if(all)"REPLACE" else "ADD"),all)
                        val ledger = ResearchTasks(target)
                        val restored = ledger.list()
                        assertEquals(2,restored.size)
                        assertEquals(originals.keys,restored.map{it.state}.toSet())
                        for(row in restored){
                            val old = originals.getValue(row.state)
                            assertNotEquals(old.id,row.id)
                            assertTrue(row.role in roles)
                            assertEquals(old.question,target.message(row.source)?.text)
                            assertContext(target,row)
                            assertEquals(row.message,ledger.deliver(row.id){true})
                        }
                        assertTrue(ledger.recover("new-process").isEmpty())
                    }
                }
            } finally { target.close();context.deleteDatabase(target.databaseName) }
        }
    }

    @Test fun withdrawingOrForgettingTheOriginDropsItsFailureFactFromTheNextConversation() = runBlocking {
        val tool = fail("tool_offline","书店几点开门？")
        val offline = fail("offline","周末咖啡馆营业吗？")
        assertContext(store,tool)
        assertContext(store,offline)
        val history = ChatLedger(store)
        val edits = SourceChanges(ProcessingRepository(store))
        edits.confirm(edits.preview(role,tool.source,"user","",true).copy(choice=SourceMemoryChoice.INVALIDATE))
        assertFalse(history.completedMessages(role).any{it.id==tool.message})
        assertContext(store,offline)
        CompanionRepository(store).forget(role,offline.source)
        assertFalse(history.completedMessages(role).any{it.id==offline.message})
    }
}
