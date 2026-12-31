package com.nekobot.app.data.local

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nekobot.app.data.local.ai.AIPipeline
import com.nekobot.app.data.local.ai.PipelineCallbacks
import com.nekobot.app.data.local.ai.PipelineContext
import com.nekobot.app.data.local.ai.CharacterIdentity
import com.nekobot.app.data.local.ai.CharacterRuntime
import com.nekobot.app.data.local.ai.ChatRequest
import com.nekobot.app.data.local.ai.MemoryFS
import com.nekobot.app.data.local.db.LocalCharacterEntity
import com.nekobot.app.data.local.db.LocalSessionEntity
import com.nekobot.app.data.local.db.NekobotDatabase
import com.nekobot.app.data.model.LifeClock
import com.nekobot.app.data.model.LifeField
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

class CharacterLifeStoreTest {
    @Test fun manualStepsCommitAtomicallyAndStayInTheirSession() = runBlocking<Unit> {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), NekobotDatabase::class.java).build()
        try {
            val session = LocalSessionEntity("a", "demo", characterId = "demo-role", createdAt = "1", updatedAt = "1")
            val other = session.copy(id = "b")
            db.sessionDao().upsert(session)
            db.sessionDao().upsert(other)
            db.characterDao().upsert(LocalCharacterEntity("demo-role", "demo", createdAt = "1", updatedAt = "1"))
            val scenes = RoleplaySceneStore(db)
            var response = """{"activity":"demo-task","experience":"demo-event","shortGoal":"demo-goal","promise":"demo-plan"}"""
            var calls = 0
            val store = CharacterLifeStore(db, scenes) { _, _ -> calls++; response }
            store.configure("a", true, LifeClock.MANUAL)
            assertNull(store.dueAt(session))
            assertNull(store.advance("a", background = true))
            assertNull(store.advance("a"))
            assertEquals(0, calls)
            assertEquals("demo-task", store.advance("a", hours = 6))
            val saved = store.read(session)
            assertEquals(6L, saved.manualHours)
            assertEquals("demo-goal", saved.fields[LifeField.SHORT_GOAL])
            assertEquals(listOf("[+6h] demo-event"), saved.experiences)
            store.configure("b", true, LifeClock.MANUAL)
            assertTrue(store.read(other).experiences.isEmpty())
            response = "invalid"
            assertNull(store.advance("a", hours = 24))
            assertEquals(saved, store.read(session))
            val runtime = CharacterRuntime(memoryFS = MemoryFS(db.memoryDao()))
            val callbacks = object : PipelineCallbacks() {
                override fun getCharacterContext(ctx: PipelineContext) = CharacterIdentity("demo-role", "local-user", "a")
                override fun getCharacterRuntime(ctx: PipelineContext) = runtime
            }
            suspend fun prompt(): String {
                val ctx = PipelineContext(ChatRequest.forLocal(
                    sessionId = "a", content = "demo", userId = "local-user",
                    metadata = mapOf("plot_mode" to true, "plot_realtime_sync" to true)
                ))
                ctx.characterLife = store.read(session)
                AIPipeline().prepareContext(ctx, callbacks)
                if (ctx.characterLife?.enabled == true) {
                    assertNull(ctx.promptStack.get("real_time.continuity"))
                    assertNull(ctx.promptStack.get("character.circadian"))
                    assertNull(ctx.promptStack.get("plot.real_time_sync"))
                }
                return ctx.metadata["composed_system_prompt"].toString()
            }
            val text = prompt()
            assertEquals(1, Regex("demo-event").findAll(text).count())
            assertTrue("demo-plan" in text)
            val stale = CharacterLifeStore(db, scenes) { _, _ ->
                store.configure("a", false, LifeClock.MANUAL)
                """{"activity":"stale","experience":"stale"}"""
            }
            assertNull(stale.advance("a", hours = 1))
            assertFalse("demo-event" in prompt())
            val journal = requireNotNull(store.observeJournal("a", "demo-role").first())
            assertFalse(journal.enabled)
            assertEquals("demo-event", journal.entries.single().body)
            assertEquals("+6h", journal.entries.single().stamp)
            assertEquals("demo-task", journal.entries.single().activity)
            assertNull(store.observeJournal("a", "other-role").first())
            assertTrue(requireNotNull(store.observeJournal("b", "demo-role").first()).entries.isEmpty())
            store.configure("a", true, LifeClock.MANUAL)
            assertEquals(saved, store.read(session))
        } finally {
            db.close()
        }
    }
}
