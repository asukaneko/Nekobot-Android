package com.nekobot.app.data.local

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nekobot.app.data.local.ai.*
import com.nekobot.app.data.local.db.LocalAiModelEntity
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import com.nekobot.app.data.local.db.LocalMessageEntity
import com.nekobot.app.data.local.db.LocalSessionEntity
import com.nekobot.app.data.local.db.NekobotDatabase
import com.nekobot.app.data.model.RoleplayScene
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class RoleplaySceneStoreTest {
    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), NekobotDatabase::class.java)

    @Test fun migrationPreservesOldConversations() {
        val name = "demo-scene-upgrade"
        helper.createDatabase(name, 72).use {
            it.execSQL("INSERT INTO local_sessions(id,name,character_id,favorite,pinned,archived,created_at,updated_at,message_count,plot_mode,plot_realtime_sync,auto_state_interval,is_public,companion_mode) VALUES ('s','demo','c',0,0,0,'1','1',1,0,0,2,0,0)")
            it.execSQL("INSERT INTO local_messages(id,session_id,role,content,timestamp,created_at) VALUES ('m','s','assistant','demo','1','1')")
        }
        helper.runMigrationsAndValidate(name, 73, true, *NekobotDatabase.ALL_MIGRATIONS).use { db ->
            db.query("SELECT content,scene_settings,scene_frames FROM local_messages JOIN local_sessions ON session_id=local_sessions.id").use {
                assertTrue(it.moveToFirst())
                assertEquals("demo", it.getString(0))
                assertTrue(it.isNull(1))
                assertTrue(it.isNull(2))
            }
        }
    }

    @Test fun sceneUsesExistingStateAssessmentAndRespectsInterval() = runBlocking<Unit> {
        val model = LocalAiModelEntity("test", "test", "openai_chat", apiKey = "", baseUrl = "https://example.com", model = "demo", createdAt = "1")
        var calls = 0
        val auto = AutoState(LocalAiClient(), failoverExecutor = LocalChatFailoverExecutor { request ->
            calls++
            assertTrue(request.first()["content"].toString().contains("scene"))
            FailoverExecution(LocalAiResult("""{"mood":"专注","scene":{"weather":"雪","location":"乙"}}"""), model, listOf("demo"))
        })
        val turn = SceneTurn(RoleplayScene(values = mapOf("location" to "甲"), locked = setOf("location")))
        suspend fun assess(interval: Int) = auto.updateStateFromRecentTurns(
            CharacterProfile(id = "demo"), CharacterState(scopeId = "a"), RelationshipState(targetId = "demo-user"),
            "demo input", "demo output", metadata = mapOf("auto_state_interval" to interval), sceneTurn = turn
        )
        assertFalse(assess(2).third)
        assertTrue(assess(2).third)
        assertEquals(mapOf("weather" to "雪", "location" to "甲", "mood" to "专注"), turn.result.values)
        assertFalse(assess(0).third)
        assertEquals(1, calls)
    }

    @Test fun snapshotsFollowSelectedVariantAndRollback() = runBlocking<Unit> {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), NekobotDatabase::class.java).build()
        try {
            val store = RoleplaySceneStore(db)
            val session = LocalSessionEntity("a", "demo", characterId = "demo-role", createdAt = "1", updatedAt = "1")
            db.sessionDao().upsert(session)
            db.sessionDao().upsert(session.copy(id = "b"))
            db.sessionDao().upsert(session.copy(id = "c", sessionMode = "agent"))
            suspend fun current() = requireNotNull(store.observe("a").first())
            fun scene(value: String) = RoleplayScene(values = mapOf("location" to value))
            suspend fun record(id: String, variant: Int, value: String) {
                val frames = db.messageDao().getById(id)?.sceneFrames
                store.record("a", SceneTurn(scene(value)).also {
                    it.messageId = id
                    it.variant = variant
                    it.originalFrames = frames
                })
            }
            val original = current()
            assertTrue(store.edit(original, scene("甲")))
            assertFalse(store.edit(original, scene("乙")))
            assertNull(store.observe("c").first())
            assertEquals(RoleplayScene(), store.beforeTurn("b", null))
            val first = LocalMessageEntity("m1", "a", "assistant", "demo", timestamp = "1", createdAt = "1")
            db.messageDao().upsert(first)
            record("m1", 0, "乙")
            db.messageDao().upsert(first.copy(id = "m2"))
            record("m2", 0, "丙")
            assertEquals(scene("乙"), store.beforeTurn("a", "m2"))
            record("m2", 1, "丁")
            assertEquals(scene("丙"), current().scene)
            db.messageDao().updateVariantIndex("m2", 1, 2)
            assertEquals(scene("丁"), current().scene)
            assertEquals(listOf(scene("丁"), scene("乙")), store.history("a"))
            db.messageDao().updateDeleted("m2", true)
            assertEquals(scene("乙"), current().scene)
            assertTrue(store.edit(current(), current().scene.copy(enabled = false)))
            assertNull(store.beforeTurn("a", null))
        } finally {
            db.close()
        }
    }
}
