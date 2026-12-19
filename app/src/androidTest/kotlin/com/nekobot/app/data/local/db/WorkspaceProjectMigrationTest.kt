package com.nekobot.app.data.local.db

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class WorkspaceProjectMigrationTest {
    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), NekobotDatabase::class.java)

    @Test
    fun existingWorksetsAreUsableWithoutNewSettings() {
        val name = "demo-project-migration"
        helper.createDatabase(name, 67).use { db ->
            db.execSQL("INSERT INTO local_workspace_sets(id,name,description,created_at,updated_at) VALUES ('p','Demo','sample','old','old')")
        }
        helper.runMigrationsAndValidate(name, 68, true, *NekobotDatabase.ALL_MIGRATIONS).use { db ->
            db.query("SELECT description, project_json FROM local_workspace_sets WHERE id='p'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("sample", cursor.getString(0))
                assertTrue(cursor.isNull(1))
            }
        }
    }
}
