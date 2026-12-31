package com.nekobot.app.data.local.db

import org.junit.Assert.assertEquals
import org.junit.Test
import java.sql.DriverManager

class CharacterLifeMigrationTest {
    @Test fun migrationOnlyEnablesPreviousRealTimeSessionsAndCascadesDelete() {
        val fixture = UpstreamMigrationTest(74)
        DriverManager.getConnection("jdbc:sqlite::memory:").use { connection ->
            connection.createStatement().use { it.execute("PRAGMA foreign_keys=ON") }
            val schema = fixture.schema(74)
            fixture.createSchema(connection, schema)
            val base = mapOf("character_id" to "demo-role", "session_mode" to "character",
                "plot_mode" to 1, "plot_realtime_sync" to 1)
            fun insert(id: String, changes: Map<String, Any> = emptyMap()) {
                fixture.insert(connection, schema, "local_sessions", base + changes + ("id" to id))
            }
            insert("demo")
            insert("off", mapOf("plot_realtime_sync" to 0))
            insert("temp_demo")
            insert("agent", mapOf("session_mode" to "agent"))
            insert("companion", mapOf("companion_mode" to 1))
            NekobotDatabase.MIGRATION_74_75.migrate(fixture.sqliteBridge(connection))
            NekobotDatabase.MIGRATION_75_76.migrate(fixture.sqliteBridge(connection))
            fixture.assertSchema(connection)
            assertEquals("1", fixture.scalar(connection, "SELECT COUNT(*) FROM character_life"))
            assertEquals("real", fixture.scalar(connection, "SELECT clock FROM character_life WHERE sessionId='demo' AND enabled=1"))
            connection.createStatement().use { it.executeUpdate("DELETE FROM local_sessions WHERE id='demo'") }
            assertEquals("0", fixture.scalar(connection, "SELECT COUNT(*) FROM character_life"))
        }
    }
}
