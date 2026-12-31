package com.nekobot.app.data.local.db

import android.database.Cursor
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.File
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.DriverManager

/** Runs the production Kotlin migrations against real SQLite without building/installing an APK. */
@RunWith(Parameterized::class)
class UpstreamMigrationTest(private val version: Int) {
    companion object {
        @JvmStatic @Parameterized.Parameters(name = "v{0} to latest")
        fun versions() = ((31..63) + listOf(68, 69, 70, 71, 72, 73, 74, 75)).map { arrayOf(it) }
    }

    @Test fun upgradePreservesDataAndMatchesCurrentSchemaAfterReopen() {
        val file = File.createTempFile("nekobot-main-$version-", ".db")
        try {
            connect(file).use { connection ->
                val original = schema(version)
                createSchema(connection, original)
                insert(connection, original, "local_sessions", mapOf("id" to "session", "name" to "Original session"))
                insert(connection, original, "local_messages", mapOf("id" to "message", "session_id" to "session",
                    "role" to "user", "content" to "Original quote", "created_at" to "2026-01-02"))
                if (version >= 48) {
                    insert(connection, original, "local_experience_archives", mapOf("id" to "archive", "session_id" to "session",
                        "summary" to "Manually edited summary", "summary_edited" to 1, "tags_edited" to 1))
                }
                if (version >= 49) {
                    insert(connection, original, "local_subagent_tasks", mapOf("task_id" to "task", "session_id" to "session",
                        "result_text" to "Original task result"))
                }
                if (version >= 53) {
                    insert(connection, original, "companion_scopes", mapOf("id" to "scope", "sessionId" to "session"))
                    insert(connection, original, "companion_memories", mapOf("id" to "memory", "scopeId" to "scope",
                        "content" to "Preserved memory", "locked" to 1, "manual" to 1, "alwaysProvide" to 1))
                    insert(connection, original, "companion_sources", mapOf("memoryId" to "memory", "messageId" to "message",
                        "quote" to "Original quote"))
                }
                val database = sqliteBridge(connection)
                connection.autoCommit = false
                val path = RoomDatabase.MigrationContainer().apply {
                    addMigrations(*NekobotDatabase.ALL_MIGRATIONS)
                }.findMigrationPath(version, latestSchemaVersion())
                requireNotNull(path).forEach { it.migrate(database) }
                connection.commit()
                connection.autoCommit = true
                assertSchema(connection)
                assertEquals("Original quote", scalar(connection, "SELECT content FROM local_messages WHERE id='message'"))
                assertEquals("Original session", scalar(connection, "SELECT name FROM local_sessions WHERE id='session'"))
                assertEquals("0", scalar(connection, "SELECT companion_mode FROM local_sessions WHERE id='session'"))
                assertEquals(if (version >= 53) "1" else "0", scalar(connection, "SELECT COUNT(*) FROM companion_memories"))
                assertEquals("0", scalar(connection, "SELECT COUNT(*) FROM companion_owners"))
                if (version >= 53) {
                    assertEquals("Preserved memory", scalar(connection, "SELECT content FROM companion_memories WHERE id='memory'"))
                    for (column in listOf("locked", "manual", "alwaysProvide")) {
                        assertEquals("1", scalar(connection, "SELECT $column FROM companion_memories WHERE id='memory'"))
                    }
                    assertEquals("Original quote", scalar(connection, "SELECT quote FROM companion_sources WHERE memoryId='memory'"))
                }
                if (version >= 48) {
                    assertEquals("Manually edited summary", scalar(connection, "SELECT summary FROM local_experience_archives WHERE id='archive'"))
                    assertEquals("1", scalar(connection, "SELECT summary_edited FROM local_experience_archives WHERE id='archive'"))
                }
                if (version >= 49) {
                    assertEquals("Original task result",
                        scalar(connection, "SELECT result_text FROM local_subagent_tasks WHERE task_id='task'"))
                    // M2：旧任务保留旧存储格式，缺失退出原因，不能升级成"成功"或新格式。
                    assertEquals("0", scalar(connection, "SELECT storage_format FROM local_subagent_tasks WHERE task_id='task'"))
                    assertEquals("1", scalar(connection, "SELECT COUNT(*) FROM local_subagent_tasks WHERE task_id='task' AND exit_reason IS NULL"))
                }
                // Exercise the newly installed message triggers, not only table existence.
                connection.createStatement().use { it.executeUpdate("UPDATE local_messages SET content='Updated quote' WHERE id='message'") }
                assertEquals("Updated quote", scalar(connection, "SELECT content FROM local_messages WHERE id='message'"))
                // M2 根任务与子表随会话删除级联清理，不依赖临时 local_agent_runs 的删除。
                connection.createStatement().use { statement ->
                    statement.executeUpdate(
                        "INSERT INTO local_sessions (id,name,favorite,pinned,archived,created_at,updated_at," +
                            "message_count,plot_mode,plot_realtime_sync,auto_state_interval,is_public) VALUES " +
                            "('agent-session','Agent',0,0,0,'2026-01-02','2026-01-02',0,0,0,0,0)"
                    )
                    statement.executeUpdate(
                        "INSERT INTO local_agent_root_runs (root_run_id,session_id,generation,goal_revision,last_sequence," +
                            "exit_reason,verdict_status,storage_format,created_at,updated_at) VALUES " +
                            "('root-agent','agent-session',1,0,0,NULL,'not_evaluated',1,1,1)"
                    )
                    statement.executeUpdate(
                        "INSERT INTO local_agent_events (root_run_id,sequence,session_id,task_id,generation,type," +
                            "operation_id,summary,evidence_refs_json,created_at) VALUES " +
                            "('root-agent',1,'agent-session','root-agent',1,'run_started',NULL,'合成事件','[]',1)"
                    )
                    statement.executeUpdate(
                        "INSERT INTO local_agent_evidence (evidence_id,profile_id,root_run_id,session_id,task_id," +
                            "operation_id,source_version,mime_type,size_bytes,expires_at,available,storage_key," +
                            "summary,created_at,updated_at) VALUES ('evidence-agent','demo.db','root-agent'," +
                            "'agent-session','root-agent','call-1','1','text/plain',1,NULL,1,'root-agent/evidence.bin'," +
                            "'合成摘要',1,1)"
                    )
                    statement.executeUpdate(
                        "INSERT INTO local_agent_budget_records (root_run_id,request_id,model_name,estimated_tokens," +
                            "estimated_cost_usd,actual_tokens,actual_cost_usd,actual_model,dispatched,settled,cancelled," +
                            "actual_known,applied_tokens,applied_cost_usd,elapsed_ms,pricing_status,created_at,updated_at) " +
                            "VALUES ('root-agent','budget-1','合成模型',1,0,1,0,'合成模型',1,1,0,1,1,0,1,'complete',1,1)"
                    )
                    statement.executeUpdate(
                        "INSERT INTO local_agent_operation_receipts (operation_id,root_run_id,session_id,task_id," +
                            "generation,target,risk_level,state,result_ref,created_at,updated_at) VALUES " +
                            "('operation-1','root-agent','agent-session','root-agent',1,'合成目标','low','unknown',NULL,1,1)"
                    )
                    // M3：旧回执保持空工具名/空意图摘要/零步骤，不推测历史操作内容。
                    assertEquals("", scalar(connection, "SELECT tool_name FROM local_agent_operation_receipts WHERE operation_id='operation-1'"))
                    assertEquals("", scalar(connection, "SELECT intent_digest FROM local_agent_operation_receipts WHERE operation_id='operation-1'"))
                    assertEquals("0", scalar(connection, "SELECT step_index FROM local_agent_operation_receipts WHERE operation_id='operation-1'"))
                    assertEquals("1", scalar(connection, "SELECT COUNT(*) FROM local_agent_operation_receipts WHERE operation_id='operation-1' AND tool_call_id IS NULL AND user_decision IS NULL"))
                    // M4：旧根任务没有验收契约与修复次数，保持 NULL / 0。
                    assertEquals("0", scalar(connection, "SELECT repair_attempts FROM local_agent_root_runs WHERE root_run_id='root-agent'"))
                    assertEquals("1", scalar(connection, "SELECT COUNT(*) FROM local_agent_root_runs WHERE root_run_id='root-agent' AND contract_json IS NULL"))
                    statement.executeUpdate("DELETE FROM local_sessions WHERE id='agent-session'")
                }
                for (table in listOf(
                    "local_agent_root_runs", "local_agent_events", "local_agent_evidence",
                    "local_agent_budget_records", "local_agent_operation_receipts"
                )) {
                    assertEquals("会话删除后 $table 必须级联清理", "0",
                        scalar(connection, "SELECT COUNT(*) FROM $table"))
                }
                assertEquals("ok", scalar(connection, "PRAGMA integrity_check"))
                connection.createStatement().use { it.executeQuery("PRAGMA foreign_key_check").use { rows -> assertFalse(rows.next()) } }
            }
            connect(file).use { reopened ->
                assertEquals("Updated quote", scalar(reopened, "SELECT content FROM local_messages WHERE id='message'"))
                assertSchema(reopened)
            }
        } finally { file.delete() }
    }

    internal fun schema(version: Int): JsonObject {
        val directory = listOf(File("schemas"), File("app/schemas")).first { it.isDirectory }
        return JsonParser.parseString(File(directory, "com.nekobot.app.data.local.db.NekobotDatabase/$version.json").readText())
            .asJsonObject.getAsJsonObject("database")
    }

    /**
     * 期望结构跟随导出的最新 schema，不在测试里写死版本号。
     * 产品升版本并导出 schema 后，这里自动指向新结构；漏导出则会明确报错。
     */
    internal fun latestSchemaVersion(): Int = latestExportedSchemaVersion()

    private fun connect(file: File): Connection = DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}").also {
        it.createStatement().use { statement -> statement.execute("PRAGMA foreign_keys=ON") }
    }

    internal fun createSchema(connection: Connection, schema: JsonObject) {
        connection.createStatement().use { statement ->
            schema.getAsJsonArray("entities").forEach { entry ->
                val entity = entry.asJsonObject
                statement.execute(entity["createSql"].asString.replace("\${TABLE_NAME}", entity["tableName"].asString))
                // Room 新导出格式省略空索引数组；非空索引仍逐个创建并核对。
                entity.getAsJsonArray("indices")?.forEach {
                    statement.execute(it.asJsonObject["createSql"].asString.replace("\${TABLE_NAME}", entity["tableName"].asString))
                }
            }
        }
    }

    internal fun insert(connection: Connection, schema: JsonObject, table: String, values: Map<String, Any>) {
        val fields = schema.getAsJsonArray("entities").single { it.asJsonObject["tableName"].asString == table }
            .asJsonObject.getAsJsonArray("fields").map { it.asJsonObject }
        val names = fields.joinToString(",") { "`${it["columnName"].asString}`" }
        connection.prepareStatement("INSERT INTO $table ($names) VALUES (${fields.joinToString(",") { "?" }})").use { statement ->
            fields.forEachIndexed { index, field ->
                val value = values[field["columnName"].asString] ?: if (field["notNull"]?.asBoolean != true) null
                    else if (field["affinity"].asString == "INTEGER") 0 else ""
                statement.setObject(index + 1, value)
            }
            statement.executeUpdate()
        }
    }

    internal fun scalar(connection: Connection, sql: String): String? = connection.createStatement().use { statement ->
        statement.executeQuery(sql).use { rows -> assertTrue(rows.next()); rows.getString(1) }
    }

    private fun rows(connection: Connection, sql: String): List<List<String?>> = connection.createStatement().use { statement ->
        statement.executeQuery(sql).use { result -> buildList {
            while (result.next()) add((1..result.metaData.columnCount).map { result.getString(it) })
        } }
    }

    internal fun assertSchema(connection: Connection) {
        // Compare PRAGMA metadata with a freshly created current Room export. Triggers are
        // migration-only; defaults are checked whenever the Room entity declares one.
        // 期望结构取自最新导出，因此新增的表（如 portable_import_commits）也会被核对。
        val expected = schema(latestSchemaVersion())
        DriverManager.getConnection("jdbc:sqlite::memory:").use { fresh ->
            createSchema(fresh, expected)
            expected.getAsJsonArray("entities").forEach { entry ->
                val table = entry.asJsonObject["tableName"].asString
                val expected = rows(fresh, "PRAGMA table_info(`$table`)").associateBy { it[1] }
                val actual = rows(connection, "PRAGMA table_info(`$table`)").associateBy { it[1] }
                assertEquals("$table columns", expected.keys, actual.keys)
                expected.forEach { (name, field) ->
                    val migrated = actual.getValue(name)
                    for (index in listOf(2, 3, 5)) assertEquals("$table.$name metadata[$index]", field[index], migrated[index])
                    if (field[4] != null) assertEquals("$table.$name default", field[4], migrated[4])
                }
                assertEquals("$table foreign keys", rows(fresh, "PRAGMA foreign_key_list(`$table`)"),
                    rows(connection, "PRAGMA foreign_key_list(`$table`)"))
                entry.asJsonObject.getAsJsonArray("indices")?.forEach { index ->
                    val name = index.asJsonObject["name"].asString
                    assertEquals("$name columns", rows(fresh, "PRAGMA index_info(`$name`)").map { it[0] to it[2] },
                        rows(connection, "PRAGMA index_info(`$name`)").map { it[0] to it[2] })
                    assertEquals("$name unique", rows(fresh, "PRAGMA index_list(`$table`)").single { it[1] == name }[2],
                        rows(connection, "PRAGMA index_list(`$table`)").single { it[1] == name }[2])
                }
            }
        }
    }

    /** Only adapts the SQLite transport. All migration SQL comes from production code. */
    internal fun sqliteBridge(connection: Connection): SupportSQLiteDatabase = Proxy.newProxyInstance(
        SupportSQLiteDatabase::class.java.classLoader, arrayOf(SupportSQLiteDatabase::class.java)
    ) { _, method, args ->
        when (method.name) {
            "execSQL" -> { connection.createStatement().use { it.execute(args!![0] as String) }; null }
            "query" -> {
                val sql = args!![0] as String
                val data = rows(connection, sql)
                var position = -1
                Proxy.newProxyInstance(Cursor::class.java.classLoader, arrayOf(Cursor::class.java)) { _, cursorMethod, cursorArgs ->
                    when (cursorMethod.name) {
                        "moveToFirst" -> { position = 0; data.isNotEmpty() }
                        "moveToNext" -> { position++; position < data.size }
                        "getString" -> data[position][cursorArgs!![0] as Int]
                        "getInt" -> data[position][cursorArgs!![0] as Int]!!.toInt()
                        "close" -> null
                        else -> error("Unsupported cursor call: ${cursorMethod.name}")
                    }
                }
            }
            else -> error("Unsupported database call: ${method.name}")
        }
    } as SupportSQLiteDatabase
}

/** 最新导出的 schema 版本；其它迁移用例据此跟随产品版本，不在用例里写死数字。 */
internal fun latestExportedSchemaVersion(): Int {
    val directory = listOf(File("schemas"), File("app/schemas")).firstOrNull { it.isDirectory }
        ?: error("找不到 schemas 导出目录，当前工作目录=${File(".").absolutePath}")
    val schemas = File(directory, "com.nekobot.app.data.local.db.NekobotDatabase")
    return schemas.listFiles { file -> file.extension == "json" }
        ?.mapNotNull { it.nameWithoutExtension.toIntOrNull() }
        ?.maxOrNull()
        ?: error("$schemas 下没有可用的 schema 导出文件")
}
