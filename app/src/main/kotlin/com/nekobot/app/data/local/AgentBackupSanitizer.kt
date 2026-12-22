package com.nekobot.app.data.local

import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.util.UUID

/**
 * 全量数据库导出前的隔离副本（M2）。
 *
 * 证据正文本来就在应用私有目录、不会进入数据库备份；这里再把事件摘要和证据索引清空。
 * 未决操作只保留防重放所需的信息并标记待核查，避免把它们带到其它设备或普通备份介质。
 * 只在副本上操作，原数据库不受影响。
 */
internal object AgentBackupSanitizer {
    internal val TEMPORARY_AGENT_TABLES = listOf(
        "local_agent_events",
        "local_agent_evidence"
    )

    fun createSanitizedCopy(sourceDatabase: File, cacheDir: File): File {
        require(sourceDatabase.isFile) { "待导出的数据库文件不存在" }
        val directory = File(cacheDir, "agent-export-${UUID.randomUUID()}").apply {
            check(mkdirs()) { "无法创建数据库导出临时目录" }
        }
        val target = File(directory, sourceDatabase.name)
        try {
            sourceDatabase.copyTo(target, overwrite = true)
            // WAL 中的新页也要一起复制，打开副本时由 SQLite 合并。
            listOf("-wal", "-shm").forEach { suffix ->
                val sidecar = File(sourceDatabase.parentFile, sourceDatabase.name + suffix)
                if (sidecar.isFile) sidecar.copyTo(File(directory, target.name + suffix), overwrite = true)
            }
            val database = SQLiteDatabase.openDatabase(
                target.absolutePath,
                null,
                SQLiteDatabase.OPEN_READWRITE
            )
            try {
                database.beginTransaction()
                try {
                    TEMPORARY_AGENT_TABLES.forEach { table ->
                        val exists = database.rawQuery(
                            "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?",
                            arrayOf(table)
                        ).use { it.moveToFirst() }
                        if (exists) database.execSQL("DELETE FROM `$table`")
                    }
                    // 旧库没有回执表。保留未决意图摘要，避免恢复把已分派操作当成未开始。
                    val columns = database.rawQuery("PRAGMA table_info(local_agent_operation_receipts)", null).use {
                        buildSet { while (it.moveToNext()) add(it.getString(1)) }
                    }
                    if (columns.isNotEmpty()) {
                        database.execSQL("DELETE FROM local_agent_operation_receipts WHERE state IN ('succeeded','failed','cancelled')")
                        val fields = listOf("target = ''", "result_ref = NULL", "user_decision = NULL")
                            .filter { it.substringBefore(' ') in columns }
                        database.execSQL("UPDATE local_agent_operation_receipts SET " +
                            (fields + "state = 'needs_review'").joinToString(", "))
                    }
                    database.setTransactionSuccessful()
                } finally {
                    database.endTransaction()
                }
                database.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
            } finally {
                database.close()
            }
            listOf("-wal", "-shm").forEach { suffix -> File(target.absolutePath + suffix).delete() }
            return target
        } catch (error: Throwable) {
            directory.deleteRecursively()
            throw error
        }
    }
}
