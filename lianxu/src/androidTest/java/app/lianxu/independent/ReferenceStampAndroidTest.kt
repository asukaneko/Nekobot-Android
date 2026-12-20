package app.lianxu.independent

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ReferenceStampAndroidTest {
    @Test fun v3IgnoresToolSwitchesButCoreRulesAndLegacyV2StayStrict()=runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="reference-v3-${System.nanoTime()}.db"
        val store=Store(context,name)
        try {
            store.add(listOf(Friend("a","A","Synthetic")),false)
            val repo=ProcessingRepository(store);val ledger=ChatLedger(store);val companion=CompanionRepository(store)
            val turn=ledger.begin("a","question","local");assertTrue(ledger.finish(turn.id,1,"answer"))
            val db=store.readableDatabase
            val v3=repo.referenceStamp(db,"a")
            assertTrue(v3.startsWith("v3:"))
            val digest=ReferenceStamp::class.java.declaredMethods.first{it.name=="digest"&&it.parameterTypes.size==4}.apply{isAccessible=true}
            val legacyDigest=digest.invoke(ReferenceStamp,repo,db,"a",true) as String
            val v2="v2:${Long.MIN_VALUE}:${Long.MAX_VALUE}:$legacyDigest"
            assertTrue(repo.tx{dbx->ReferenceStamp.current(repo,dbx,"a",v2)})
            assertTrue(repo.tx{dbx->ReferenceStamp.restore(repo,dbx,"a",v2)}!!.startsWith("v3:"))
            val rules=repo.memoryRules().first
            repo.saveMemoryTools(recall=!rules.proactiveRecall,write=!rules.immediateWrite)
            assertTrue("v3 ignores the two tool switches",repo.referenceCurrent("a",v3))
            assertFalse("old v2 remains strict about full rules",repo.tx{dbx->ReferenceStamp.current(repo,dbx,"a",v2)})
            assertNull(repo.tx{dbx->ReferenceStamp.restore(repo,dbx,"a",v2)})
            repo.saveMemoryRules(rules.copy(recentRounds=41))
            assertFalse("core rule change still invalidates v3",repo.referenceCurrent("a",v3))
        } finally { store.close();context.deleteDatabase(name) }
    }

    @Test fun retiredVersionsBlocksAndAssistantDeletionUseDistinctValidityRules()=runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="reference-${System.nanoTime()}.db"
        val store=Store(context,name)
        try {
            store.add(listOf(Friend("a","A","Synthetic")),false)
            val repo=ProcessingRepository(store)
            val ledger=ChatLedger(store)
            val companion=CompanionRepository(store)
            val turn=ledger.begin("a","question","local")
            assertTrue(ledger.finish(turn.id,1,"answer"))
            val source=repo.recentSources("a").single()
            val snapshot=companion.snapshot("a")
            fun stamp()=repo.referenceStamp(store.readableDatabase,"a")
            val original=stamp()
            val legacy=repo.read{db->stableDigest(repo.memoryRules(db).toString()+repo.policy(db,"a").first.coreGoal+"[]"+source.json())}
            assertEquals(original,repo.tx{db->ReferenceStamp.restore(repo,db,"a",legacy)})
            repo.tx{db->db.execSQL("INSERT INTO memory_retired VALUES(?,?,?,?)",arrayOf<Any>("a",source.user.id,source.source.version,"batch"))}
            assertFalse(repo.referenceCurrent("a",original))
            assertEquals(0,repo.recentSourceCount("a"));assertTrue(repo.recentSources("a").isEmpty())
            repo.tx{db->db.execSQL("UPDATE chat_turns SET source_revision=source_revision+1 WHERE id=?",arrayOf(turn.id))}
            val revised=repo.recentSources("a").single()
            assertEquals(source.source.version+1,revised.source.version)
            assertNull(repo.tx{db->ReferenceStamp.restore(repo,db,"a",legacy)})
            assertFalse(repo.tx{db->companion.current(db,snapshot)})
            val beforeDelete=companion.snapshot("a")
            val beforeStamp=stamp()
            repo.tx{db->db.execSQL("INSERT OR REPLACE INTO message_state(message_id,revision,deleted) VALUES(?,2,1)",arrayOf(requireNotNull(revised.assistant).id))}
            assertTrue(repo.recentSources("a").isEmpty());assertFalse(repo.referenceCurrent("a",beforeStamp))
            assertTrue(repo.tx{db->companion.current(db,beforeDelete)})
            repo.tx{db->db.execSQL("INSERT INTO companion_blocks VALUES(?,?)",arrayOf<Any>("a",source.user.id))}
            assertFalse(repo.tx{db->companion.current(db,beforeDelete)})
        } finally {store.close();context.deleteDatabase(name)}
    }
}
