package app.lianxu.independent

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Opens a hand-degraded v24-shaped database and checks the full v24 -> v28 upgrade path. */
class LegacyV24UpgradeAndroidTest {
    @Test fun v24DatabaseUpgradesThroughV28WithNewTablesColumnsAndLegacyMarker(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "legacy-v24-${System.nanoTime()}.db"
        try {
            Store(context, name).use { old ->
                old.add(listOf(Friend("a", "阿星", "旧版角色")), false)
                val ledger = ChatLedger(old)
                val turn = ledger.begin("a", "旧版原话", "v24")
                assertTrue(ledger.finish(turn.id, 1, "旧版回复"))
                old.writableDatabase.apply {
                    execSQL("INSERT OR REPLACE INTO preferences(key,value) VALUES(?,?)", arrayOf<Any>(DailyPlanSettings.KEY, "1,480,2"))
                    execSQL("INSERT OR REPLACE INTO companion_sources(role,source_id,revision,created,proposal,committed) VALUES('a',?,0,?,?,1)",
                        arrayOf<Any>(turn.userMessageId, System.currentTimeMillis(), "{\"relationInput\":{\"信息\":\"a\"}}"))
                    execSQL("DROP TABLE IF EXISTS research_tasks")
                    execSQL("DROP TABLE IF EXISTS research_disabled")
                    execSQL("DROP TABLE IF EXISTS theater_messages")
                    execSQL("DROP TABLE IF EXISTS theater_sessions")
                    execSQL("DROP TABLE IF EXISTS inner_evidence")
                    execSQL("DROP TABLE IF EXISTS inner_events")
                    execSQL("DROP TABLE IF EXISTS inner_legacy")
                    execSQL("DROP INDEX IF EXISTS contact_request")
                    execSQL("DROP INDEX IF EXISTS contact_due")
                    for (column in listOf("kind", "r_number", "repeats", "memory_id", "local_minute", "request_key")) {
                        execSQL("ALTER TABLE companion_opportunities DROP COLUMN $column")
                    }
                    for (column in listOf("next_r", "next_due")) {
                        execSQL("ALTER TABLE companion_state DROP COLUMN $column")
                    }
                    version = 24
                }
            }
            Store(context, name).use { store ->
                assertEquals(28, store.readableDatabase.version)
                val tables = store.readableDatabase.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { c ->
                    buildSet { while (c.moveToNext()) add(c.getString(0)) }
                }
                assertTrue(tables.containsAll(setOf("research_tasks", "research_disabled", "theater_sessions", "theater_messages",
                    "inner_events", "inner_evidence", "inner_legacy")))
                assertEquals("1", store.preference(ContactSchedule.WAKE, ""))
                assertEquals("2", store.preference(ContactSchedule.CAP, ""))
                assertEquals("", store.preference(DailyPlanSettings.KEY, ""))
                val opportunityColumns = store.readableDatabase.rawQuery("PRAGMA table_info(companion_opportunities)", null).use { c ->
                    buildSet { while (c.moveToNext()) add(c.getString(1)) }
                }
                assertTrue(opportunityColumns.containsAll(setOf("kind", "r_number", "repeats", "memory_id", "local_minute", "request_key")))
                val stateColumns = store.readableDatabase.rawQuery("PRAGMA table_info(companion_state)", null).use { c ->
                    buildSet { while (c.moveToNext()) add(c.getString(1)) }
                }
                assertTrue(stateColumns.containsAll(setOf("next_r", "next_due")))
                assertTrue(store.readableDatabase.rawQuery("SELECT 1 FROM inner_legacy WHERE role='a'", null).use { it.moveToFirst() })
                assertEquals("旧版回复", store.messages().single { !it.mine }.text)
                val theater = TheaterRepository(ProcessingRepository(store))
                theater.save("a", TheaterSettings())
                assertNotNull(theater.session("a"))
            }
        } finally {
            context.deleteDatabase(name)
        }
    }
}
