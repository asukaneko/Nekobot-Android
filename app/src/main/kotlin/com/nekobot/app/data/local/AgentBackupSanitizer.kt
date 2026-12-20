package com.nekobot.app.data.local

import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.util.UUID

/**
 * 全量数据库导出前的隔离副本（M2）。
 *
 * 证据正文本来就在应用私有目录、不会进入数据库备份；这里再把事件摘要、证据索引和
 * 未决操作回执从导出副本中清空，避免把它们带到其它设备或普通备份介质。
 * 只在副本上操作，原数据库不受影响。
 */
internal object AgentBackupSanitizer {
    internal val TEMPORARY_AGENT_TABLES = listOf(
        "local_agent_events",
        "local_agent_evidence",
        "local_agent_operation_receipts"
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
