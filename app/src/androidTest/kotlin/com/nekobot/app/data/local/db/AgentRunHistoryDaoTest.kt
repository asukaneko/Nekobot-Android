package com.nekobot.app.data.local.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.gson.FieldNamingPolicy
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.nekobot.app.data.local.LocalWebDavBackupManager
import com.nekobot.app.data.local.PrefsManager
import com.nekobot.app.data.local.WebDavSyncRecord
import com.nekobot.app.data.local.ai.AgentRunStage
import com.nekobot.app.data.local.ai.AgentRunStatus
import com.nekobot.app.data.local.ai.RoomAgentRunHistoryWriter
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** M2：新库直建、根任务事件代次隔离、旧代次不删除新记录、会话级联。 */
@RunWith(AndroidJUnit4::class)
class AgentRunHistoryDaoTest {
    private lateinit var db: NekobotDatabase
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val now = 1_760_000_000_000L

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, NekobotDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun sanitizedCopyRetainsOnlyRedactedUnresolvedIntent() {
        val source = java.io.File.createTempFile("demo-backup", ".db", context.cacheDir)
        try {
            android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(source, null).use { sql ->
                sql.execSQL("CREATE TABLE local_agent_operation_receipts (state TEXT, target TEXT, intent_digest TEXT)")
                sql.execSQL("INSERT INTO local_agent_operation_receipts VALUES ('running','demo','a'), ('succeeded','demo','b')")
            }
            val copy = com.nekobot.app.data.local.AgentBackupSanitizer.createSanitizedCopy(source, context.cacheDir)
            try {
                android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(copy, null).use { sql ->
                    sql.rawQuery("SELECT * FROM local_agent_operation_receipts", null).use {
                        assertEquals(1, it.count)
                        assertTrue(it.moveToFirst())
                        assertEquals("needs_review", it.getString(0))
                        assertEquals("", it.getString(1))
                        assertEquals("a", it.getString(2))
                    }
                }
            } finally { copy.parentFile?.deleteRecursively() }
        } finally { source.delete() }
    }

    private fun event(root: String, generation: Int, type: String = "tool_result") = LocalAgentEventEntity(
        rootRunId = root,
        sequence = 0,
        sessionId = "session-demo",
        taskId = root,
        generation = generation,
        type = type,
        operationId = "call-demo",
        summary = "合成摘要",
        createdAt = now
    )

    @Test
    fun eventsRejectOldGenerationAndCascadeWithSession() = runBlocking {
        val sessions = db.sessionDao()
        val history = db.agentRunHistoryDao()
        sessions.upsert(LocalSessionEntity(
            id = "session-demo",
            name = "合成会话",
            createdAt = "2026-01-02",
            updatedAt = "2026-01-02"
        ))
        history.insertRootIfAbsent(LocalAgentRootRunEntity(
            rootRunId = "run-demo", sessionId = "session-demo", generation = 1,
            createdAt = now, updatedAt = now
        ))
        assertTrue(history.appendEvent(event("run-demo", 1)))
        assertEquals(1, history.advanceGeneration("run-demo", 2, now + 1))
        assertFalse("旧代次不得追加事件", history.appendEvent(event("run-demo", 1, "old")))
        assertTrue(history.appendEvent(event("run-demo", 2)))
        assertEquals(listOf(1L, 2L), history.events("run-demo").map { it.sequence })
        assertEquals(1, history.finishRun("run-demo", 2, "FINAL_RESPONSE", "not_evaluated", now + 2))
        assertEquals(0, history.finishRun("run-demo", 1, "ERROR", "not_evaluated", now + 3))
        assertEquals("FINAL_RESPONSE", history.root("run-demo")!!.exitReason)

        sessions.deleteById("session-demo")
        assertNull(history.root("run-demo"))
        assertTrue(history.events("run-demo").isEmpty())
    }

    @Test
    fun oldGenerationCannotDeleteNewRunRecordOrTrajectory() = runBlocking {
        val sessions = db.sessionDao()
        val runs = db.agentRunDao()
        val tools = db.agentToolMessageDao()
        sessions.upsert(LocalSessionEntity(
            id = "session-demo", name = "合成会话", createdAt = "2026-01-02", updatedAt = "2026-01-02"
        ))
        val base = LocalAgentRunEntity(
            sessionId = "session-demo", runId = "run-demo", userMessageId = "message-demo",
            prompt = "合成任务", attachmentsJson = null, status = AgentRunStatus.RUNNING,
            stage = AgentRunStage.TOOL, checkpointHistory = null, completedToolCalls = 0,
            lastToolName = null, lastError = null, assistantMessageId = null,
            createdAt = "2026-01-02", updatedAt = "2026-01-02", recoveryGeneration = 1, storageFormat = 1
        )
        runs.upsert(base)
        runs.upsert(base.copy(recoveryGeneration = 2))
        runs.deleteRunForGeneration("session-demo", "run-demo", 1)
        assertNotNull("旧代次不得删除新代次运行记录", runs.getBySession("session-demo"))
        tools.insert(LocalAgentToolMessageEntity(
            sessionId = "session-demo", runId = "run-demo", role = "tool", payload = "{}",
            createdAt = "2026-01-02", recoveryGeneration = 2, storageFormat = 1
        ))
        tools.deleteBySessionGeneration("session-demo", "run-demo", 1)
        assertEquals(1, tools.listBySessionGeneration("session-demo", "run-demo", 2).size)
        runs.deleteRunForGeneration("session-demo", "run-demo", 2)
        assertNull(runs.getBySession("session-demo"))
    }

    private val manager by lazy { LocalWebDavBackupManager(context, PrefsManager(context)) }
    private val gson = GsonBuilder().setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES).create()

    private fun receive(table: String, entity: Any) {
        val value = JsonObject().apply {
            addProperty("table", table)
            add("row", gson.toJsonTree(entity))
        }
        manager.upsertGenericIncrementalRecord(db, WebDavSyncRecord(type = "conversations"), value)
    }

    @Test
    fun incrementalRootWithLowerSequenceStillAllowsResume() = runBlocking {
        val history = db.agentRunHistoryDao()
        val root = LocalAgentRootRunEntity("demo-root", "session-demo", createdAt = now, updatedAt = now)
        db.sessionDao().upsert(LocalSessionEntity(root.sessionId, "示例会话", createdAt = "now", updatedAt = "now"))
        receive("local_agent_root_runs", root)
        repeat(2) { assertTrue(history.appendEvent(event(root.rootRunId, 1))) }

        receive("local_agent_root_runs", root.copy(lastSequence = 1, updatedAt = now + 1))
        assertEquals(2L, history.root(root.rootRunId)!!.lastSequence)
        assertTrue(RoomAgentRunHistoryWriter(db).startRoot(root.rootRunId, root.sessionId, 2, now + 2, resumed = true))
        assertEquals(listOf(1L, 2L, 3L), history.events(root.rootRunId).map { it.sequence })

        // 模拟旧版留下的计数落后于已有事件的记录。
        history.insertEvent(event(root.rootRunId, 2).copy(sequence = 4))
        receive("local_agent_root_runs", root.copy(generation = 2, lastSequence = 2, updatedAt = now + 3))
        assertEquals(4L, history.root(root.rootRunId)!!.lastSequence)
        receive("local_agent_root_runs", root.copy(generation = 2, lastSequence = 8, updatedAt = now + 4))
        assertEquals(8L, history.root(root.rootRunId)!!.lastSequence)
    }

    @Test
    fun incrementalEventsAdvanceSequenceEvenWithoutANewerRoot() = runBlocking {
        val history = db.agentRunHistoryDao()
        val root = LocalAgentRootRunEntity("demo-root", "session-demo", createdAt = now, updatedAt = now)
        db.sessionDao().upsert(LocalSessionEntity(root.sessionId, "示例会话", createdAt = "now", updatedAt = "now"))
        receive("local_agent_root_runs", root)
        for (sequence in listOf(5L, 2L, 5L)) {
            receive("local_agent_events", event(root.rootRunId, 1).copy(sequence = sequence))
        }
        assertEquals(5L, history.root(root.rootRunId)!!.lastSequence)
        assertTrue(history.appendEvent(event(root.rootRunId, 1)))
        assertEquals(listOf(2L, 5L, 6L), history.events(root.rootRunId).map { it.sequence })

        // 清理历史事件后也不能重复分配曾用过的序号。
        history.deleteEventsBefore(root.rootRunId, now + 1, 6)
        receive("local_agent_root_runs", root.copy(lastSequence = 1, updatedAt = now + 2))
        assertEquals(6L, history.root(root.rootRunId)!!.lastSequence)
    }

    @Test
    fun incrementalRootUpdatesPreserveChildrenAndImportedEvidenceHasNoBody() = runBlocking {
        val history = db.agentRunHistoryDao()
        val root = LocalAgentRootRunEntity("demo-root", "session-demo", createdAt = now, updatedAt = now)
        db.sessionDao().upsert(LocalSessionEntity(root.sessionId, "示例会话", createdAt = "now", updatedAt = "now"))
        receive("local_agent_root_runs", root)
        assertTrue(history.appendEvent(event(root.rootRunId, 1)))
        val evidence = LocalAgentEvidenceEntity(
            evidenceId = "demo-index", profileId = "demo", rootRunId = root.rootRunId,
            sessionId = root.sessionId, taskId = root.rootRunId, operationId = null,
            sourceVersion = "demo", mimeType = "text/plain", sizeBytes = 100, available = true,
            storageKey = "demo.bin", summary = "示例", createdAt = now, updatedAt = now
        )
        receive("local_agent_evidence", evidence)
        assertEquals(false, history.evidence(evidence.evidenceId)?.available)
        history.upsertBudgetRecord(LocalAgentBudgetRecordEntity(
            rootRunId = root.rootRunId, requestId = "demo-budget", modelName = "demo",
            estimatedTokens = 20, createdAt = now, updatedAt = now
        ))
        history.upsertOperationReceipt(LocalAgentOperationReceiptEntity(
            operationId = "demo-write", rootRunId = root.rootRunId, sessionId = root.sessionId,
            taskId = root.rootRunId, generation = 1, target = "demo", riskLevel = "low",
            state = "needs_review", createdAt = now, updatedAt = now
        ))
        val updated = requireNotNull(history.root(root.rootRunId)).copy(generation = 2, updatedAt = now + 1)
        repeat(2) { receive("local_agent_root_runs", updated) }
        assertEquals(2, history.root(root.rootRunId)?.generation)
        assertEquals(1, history.events(root.rootRunId).size)
        assertEquals(1, history.budgetRecords(root.rootRunId).size)
        assertEquals(1, history.operationReceipts(root.rootRunId).size)
        assertEquals(false, history.evidence(evidence.evidenceId)?.available)
    }

    @Test
    fun newDatabaseBuildsAndEvidenceBudgetRowsCascade() = runBlocking {
        val sessions = db.sessionDao()
        val history = db.agentRunHistoryDao()
        sessions.upsert(LocalSessionEntity(
            id = "session-demo", name = "合成会话", createdAt = "2026-01-02", updatedAt = "2026-01-02"
        ))
        history.insertRootIfAbsent(LocalAgentRootRunEntity(
            rootRunId = "run-demo", sessionId = "session-demo", createdAt = now, updatedAt = now
        ))
        assertEquals(null, history.root("run-demo")?.contractJson)
        assertEquals(0, history.root("run-demo")?.repairAttempts)
        assertEquals(
            1,
            history.updateTaskContract("run-demo", 1, "{\"conditions\":[]}", 2, now + 1)
        )
        assertEquals("{\"conditions\":[]}", history.root("run-demo")?.contractJson)
        assertEquals(2, history.root("run-demo")?.goalRevision)
        assertEquals(1, history.incrementRepairAttempt("run-demo", 1, 2, now + 2))
        assertEquals(1, history.incrementRepairAttempt("run-demo", 1, 2, now + 3))
        assertEquals(0, history.incrementRepairAttempt("run-demo", 1, 2, now + 4))
        assertEquals(2, history.root("run-demo")?.repairAttempts)
        assertEquals(0, history.updateTaskContract("run-demo", 99, "{}", 3, now + 5))
        history.upsertEvidence(LocalAgentEvidenceEntity(
            evidenceId = "evidence-demo", profileId = "demo.db", rootRunId = "run-demo",
            sessionId = "session-demo", taskId = "run-demo", operationId = "call-demo",
            sourceVersion = "tool-result", mimeType = "text/plain", sizeBytes = 3,
            expiresAt = null, available = true, storageKey = "run-demo/evidence-demo.bin",
            summary = "合成摘要", createdAt = now, updatedAt = now
        ))
        history.upsertBudgetRecord(LocalAgentBudgetRecordEntity(
            rootRunId = "run-demo", requestId = "budget-1", modelName = "合成模型",
            estimatedTokens = 10, estimatedCostUsd = 0.0, createdAt = now, updatedAt = now
        ))
        history.upsertOperationReceipt(LocalAgentOperationReceiptEntity(
            operationId = "operation-demo", rootRunId = "run-demo", sessionId = "session-demo",
            taskId = "run-demo", generation = 1, target = "合成目标", riskLevel = "low",
            state = "unknown", toolName = "file_write", toolCallId = "call-demo",
            stepIndex = 2, intentDigest = "demo-intent", createdAt = now, updatedAt = now
        ))
        assertEquals(1, history.evidenceForOperation("run-demo", "call-demo")?.let { 1 } ?: 0)
        assertEquals(1, history.budgetRecords("run-demo").size)
        assertEquals(1, history.unresolvedOperationReceipts("run-demo").size)
        assertEquals("operation-demo", history.operationReceiptByToolCallGeneration("run-demo", "call-demo", 1)?.operationId)
        assertEquals("file_write", history.operationReceipt("operation-demo")?.toolName)
        assertEquals("demo-intent", history.operationReceipt("operation-demo")?.intentDigest)
        assertEquals(2, history.operationReceipt("operation-demo")?.stepIndex)

        sessions.deleteById("session-demo")
        assertNull(history.evidence("evidence-demo"))
        assertTrue(history.budgetRecords("run-demo").isEmpty())
        assertNull(history.operationReceipt("operation-demo"))
    }
}
