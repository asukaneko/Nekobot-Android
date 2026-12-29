package com.nekobot.app.data.local.db

import androidx.room.RoomDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.sql.DriverManager

class VariantStateMigrationTest {
    private val fixture = UpstreamMigrationTest(73)

    @Test
    fun migration73to74AddsNullableBundleColumnAndKeepsExistingVariants() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { c ->
            val old = fixture.schema(73)
            fixture.createSchema(c, old)
            fixture.insert(c, old, "local_sessions", mapOf("id" to "s1", "name" to "示例会话"))
            fixture.insert(
                c, old, "local_messages",
                mapOf("id" to "m1", "session_id" to "s1", "role" to "assistant", "content" to "候选正文", "created_at" to "2026-01-01")
            )
            fixture.insert(
                c, old, "local_message_variants",
                mapOf(
                    "id" to "v0", "message_id" to "m1", "session_id" to "s1", "variant_index" to 0,
                    "content" to "候选正文", "created_at" to "2026-01-01"
                )
            )
            val bridge = fixture.sqliteBridge(c)
            val path = RoomDatabase.MigrationContainer().apply {
                addMigrations(*NekobotDatabase.ALL_MIGRATIONS)
            }.findMigrationPath(73, fixture.latestSchemaVersion())
            requireNotNull(path).forEach { it.migrate(bridge) }

            fixture.assertSchema(c)
            assertEquals("候选正文", fixture.scalar(c, "SELECT content FROM local_message_variants WHERE id='v0'"))
            assertNull(fixture.scalar(c, "SELECT state_bundle_json FROM local_message_variants WHERE id='v0'"))

            c.createStatement().use {
                it.executeUpdate("UPDATE local_message_variants SET state_bundle_json='{\"v\":1}' WHERE id='v0'")
            }
            assertEquals("{\"v\":1}", fixture.scalar(c, "SELECT state_bundle_json FROM local_message_variants WHERE id='v0'"))
            assertEquals("ok", fixture.scalar(c, "PRAGMA integrity_check"))
        }
    }
}
