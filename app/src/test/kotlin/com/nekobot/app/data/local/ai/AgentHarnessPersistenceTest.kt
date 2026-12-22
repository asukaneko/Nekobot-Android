package com.nekobot.app.data.local.ai

import com.nekobot.app.data.local.PortableDataCategory
import com.nekobot.app.data.local.db.LocalAgentEventEntity
import kotlinx.coroutines.runBlocking
import com.nekobot.app.data.local.ai.harness.ScriptedModel
import com.nekobot.app.data.local.ai.harness.ScriptedModelTurn
import com.nekobot.app.data.local.ai.harness.ScriptedToolCall
import com.nekobot.app.data.local.ai.harness.VirtualClock
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Agent Harness M2：事件/证据索引、根任务代次、预算流水与上下文取证。
 * 全部使用合成占位数据和临时目录，不依赖真实会话、设备或外部服务。
 */
class AgentHarnessPersistenceTest {

    @Test
    fun parallelWritersAndCleanupShareOneProfileQuota() {
        val root = tempDir()
        val pool = java.util.concurrent.Executors.newFixedThreadPool(5)
        try {
            val index = InMemoryAgentEvidenceIndex()
            val stores = List(4) { store(root, index, profileMax = 5000) }
            val start = java.util.concurrent.CountDownLatch(1)
            val writes = stores.map { store ->
                pool.submit<AgentEvidenceWriteResult> {
                    start.await()
                    store.write("run-demo", "session-demo", "task-demo", null, "a".repeat(5000))
                }
            }
            val cleanup = pool.submit { start.await(); repeat(4) { stores.first().cleanupOrphans() } }
            start.countDown()
            val written = writes.map { it.get() }
            cleanup.get()
            assertEquals(3, written.count { it == AgentEvidenceWriteResult.ProfileQuotaExceeded })
            val id = written.filterIsInstance<AgentEvidenceWriteResult.Stored>().single().record.evidenceId
            val reader = stores.first()
            val first = reader.readPage(id, access(), 0)
            val second = reader.readPage(id, access(), first.getValue("next_offset") as Int)
            assertEquals("a".repeat(5000), first["content"].toString() + second["content"])
            assertEquals(false, reader.readPage(id, access(authorized = false), 0)["success"])
            assertEquals(false, reader.readPage(id, access(root = "another"), 0)["success"])
        } finally {
            pool.shutdownNow()
            root.deleteRecursively()
        }
    }

    @Test
    fun previousProgressCardsDecodeWithEmptyCoordinationDetails() {
        val cards = decodeThinkingCardsForUi("demo", """[{"id":"demo","content":"demo","steps":[]}]""")
        val card = requireNotNull(cards).single()
        assertTrue(card.subagentWaitingOn.isEmpty())
        assertTrue(card.subagentUnmetConditions.isEmpty())
        assertTrue(card.subagentEvidenceRefs.isEmpty())
        assertTrue(card.subagentChangedResources.isEmpty())
    }

    private fun tempDir(): File = Files.createTempDirectory("agent-harness-persistence-").toFile()

    private fun store(
        root: File,
        index: AgentEvidenceIndex,
        profile: String = "demo.db",
        taskMax: Long = MAX_AGENT_TASK_EVIDENCE_BYTES,
        profileMax: Long = MAX_AGENT_PROFILE_EVIDENCE_BYTES,
        now: () -> Long = { 1_760_000_000_000L }
    ) = AgentEvidenceStore(
        rootDir = root,
        profileId = profile,
        index = index,
        nowMs = now,
        taskMaxBytes = taskMax,
        profileMaxBytes = profileMax
    )

    private fun access(
        profile: String = "demo.db",
        session: String = "session-demo",
        root: String = "run-demo",
        task: String? = "task-demo",
        authorized: Boolean = true
    ) = AgentEvidenceAccess(profile, session, root, task, authorized)

    @Test
    fun `evidence is written atomically and can be read back by id in pages`() {
        val root = tempDir()
        try {
            val index = InMemoryAgentEvidenceIndex()
            val store = store(root, index)
            val content = (1..1200).joinToString("\n") { "合成证据行-$it" }
            val written = store.write("run-demo", "session-demo", "task-demo", "call-1", content)
            val record = (written as AgentEvidenceWriteResult.Stored).record

            assertEquals(record.evidenceId, index.forOperation("run-demo", "call-1")?.evidenceId)
            val pages = mutableListOf<String>()
            var offset = 0
            while (true) {
                val page = store.read(record.evidenceId, access(), offset = offset, maxBytes = 700)
                val available = page as AgentEvidenceReadResult.Available
                pages += available.text
                assertEquals(available.offset, offset)
                offset = available.nextOffset ?: break
            }
            assertEquals(content, pages.joinToString(""))
            val profileDir = File(root, "demo.db")
            assertEquals(1, profileDir.walkTopDown().filter { it.isFile }.count())
            assertTrue(profileDir.walkTopDown().none { it.name.endsWith(".tmp") })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `expired or missing evidence is reported as expired and never treated as available`() {
        val root = tempDir()
        try {
            val index = InMemoryAgentEvidenceIndex()
            var now = 1_760_000_000_000L
            val store = store(root, index, now = { now })
            val record = (store.write("run-demo", "session-demo", "task-demo", "call-1", "合成证据") as
                AgentEvidenceWriteResult.Stored).record

            store.expireRoot("run-demo", now)
            now += AGENT_EVIDENCE_RETENTION_MS + 1
            store.cleanupExpired(now)
            assertTrue(store.read(record.evidenceId, access()) is AgentEvidenceReadResult.Expired)
            assertFalse(index.get(record.evidenceId)!!.available)

            val second = (store.write("run-demo", "session-demo", "task-demo", "call-2", "另一份证据") as
                AgentEvidenceWriteResult.Stored).record
            val file = root.walkTopDown().first { it.name == "${second.evidenceId}.bin" }
            file.delete()
            assertTrue(store.read(second.evidenceId, access()) is AgentEvidenceReadResult.Expired)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `evidence is invisible across profiles sessions roots and tasks and honors current authorization`() {
        val root = tempDir()
        try {
            val index = InMemoryAgentEvidenceIndex()
            val store = store(root, index)
            val record = (store.write("run-demo", "session-demo", "task-demo", "call-1", "合成证据") as
                AgentEvidenceWriteResult.Stored).record

            assertTrue(store.read(record.evidenceId, access(profile = "other.db")) is AgentEvidenceReadResult.NotFound)
            assertTrue(store.read(record.evidenceId, access(session = "other-session")) is AgentEvidenceReadResult.NotFound)
            assertTrue(store.read(record.evidenceId, access(root = "other-run")) is AgentEvidenceReadResult.NotFound)
            assertTrue(store.read(record.evidenceId, access(task = "other-task")) is AgentEvidenceReadResult.NotFound)
            assertTrue(store.read(record.evidenceId, access(authorized = false)) is AgentEvidenceReadResult.Denied)
            assertTrue(store.read(record.evidenceId, access()) is AgentEvidenceReadResult.Available)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `task and profile quotas reject new evidence without writing files`() {
        val root = tempDir()
        try {
            val index = InMemoryAgentEvidenceIndex()
            val taskCapped = store(root, index, taskMax = 100, profileMax = 10_000)
            assertTrue(taskCapped.write("run-demo", "session-demo", "task-demo", "call-1", "x".repeat(120)) is
                AgentEvidenceWriteResult.TaskQuotaExceeded)
            assertTrue(index.all().isEmpty())
            assertEquals(0, File(root, "demo.db").walkTopDown().filter { it.isFile }.count())

            val profileCapped = store(root, index, taskMax = 10_000, profileMax = 100)
            assertTrue(profileCapped.write("run-a", "session-demo", "task-a", "call-1", "x".repeat(60)) is
                AgentEvidenceWriteResult.Stored)
            assertTrue(profileCapped.write("run-b", "session-demo", "task-b", "call-1", "x".repeat(60)) is
                AgentEvidenceWriteResult.ProfileQuotaExceeded)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `credential and private path values are redacted before evidence and event summaries are stored`() {
        val root = tempDir()
        try {
            val index = InMemoryAgentEvidenceIndex()
            val store = store(root, index)
            val raw = """{"api_key":"synthetic-key-value","password":"synthetic-password","content":"正文 /Users/example/private.txt"}"""
            val record = (store.write("run-demo", "session-demo", "task-demo", "call-1", raw) as
                AgentEvidenceWriteResult.Stored).record
            val read = (store.read(record.evidenceId, access()) as AgentEvidenceReadResult.Available).text
            assertFalse(read.contains("synthetic-key-value"))
            assertFalse(read.contains("synthetic-password"))
            assertFalse(read.contains("/Users/example/private.txt"))
            assertTrue(read.contains("[已隐藏]"))
            assertTrue(read.contains("[私有路径已隐藏]"))

            val event = AgentEventPayloadSanitizer.summary("token=synthetic-token-value " + "摘要".repeat(6000))
            assertTrue(event.toByteArray(Charsets.UTF_8).size <= MAX_AGENT_EVENT_SUMMARY_BYTES)
            assertFalse(event.contains("synthetic-token-value"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `orphan cleanup removes unreferenced files but keeps indexed evidence`() {
        val root = tempDir()
        try {
            val index = InMemoryAgentEvidenceIndex()
            val store = store(root, index)
            val record = (store.write("run-demo", "session-demo", "task-demo", "call-1", "合成证据") as
                AgentEvidenceWriteResult.Stored).record
            val profileDir = File(root, "demo.db")
            File(profileDir, "orphan.bin").writeText("合成孤立文件")
            File(profileDir, ".partial.tmp").writeText("合成临时文件")

            assertEquals(2, store.cleanupOrphans())
            assertEquals(1, profileDir.walkTopDown().filter { it.isFile }.count())
            assertTrue(store.read(record.evidenceId, access()) is AgentEvidenceReadResult.Available)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `event log sanitizes summaries and rejects callbacks from an older generation`() {
        val rootGeneration = mutableMapOf("run-demo" to 1)
        val events = mutableListOf<LocalAgentEventEntity>()
        val log = AgentEventLog(nowMs = { 42L }) { event ->
            if (rootGeneration[event.rootRunId] != event.generation) {
                false
            } else {
                events += event.copy(sequence = events.size + 1L)
                true
            }
        }

        assertTrue(log.append("run-demo", "session-demo", "task-demo", 1, "tool_result", "call-1", "api_key=demo-secret"))
        rootGeneration["run-demo"] = 2
        assertFalse(log.append("run-demo", "session-demo", "task-demo", 1, "tool_result", "call-2", "旧代次"))
        assertTrue(log.append("run-demo", "session-demo", "task-demo", 2, "tool_result", "call-3", "新代次"))

        assertEquals(2, events.size)
        assertEquals(listOf(1L, 2L), events.map { it.sequence })
        assertFalse(events.first().summary.contains("demo-secret"))
        assertTrue(events.first().summary.contains("[已隐藏]"))
    }

    @Test
    fun `budget journal keeps unknown in-flight usage and late real usage replaces the estimate`() {
        val journal = object : AgentBudgetJournal {
            val records = mutableMapOf<String, AgentBudgetPersistedRecord>()
            override fun upsert(rootRunId: String, record: AgentBudgetPersistedRecord) {
                records[record.requestId] = record
            }
        }
        val budget = AgentRunBudget(maxTokens = 10_000)
        val first = AgentRunBudgetLedger(budget).also { it.bindPersistence("run-demo", journal) }
        val reservation = (first.tryReserve(AgentBudgetReservationRequest(100, 200)) as
            AgentBudgetDecision.Allowed).reservation
        first.markDispatched(reservation.requestId)
        first.settleUnknown(reservation.requestId)
        assertEquals(300L, first.snapshot().usedTokens)

        val restored = AgentRunBudgetLedger(budget).also { it.restore(journal.records.values.toList()) }
        assertEquals(first.snapshot().usedTokens, restored.snapshot().usedTokens)
        assertEquals(0L, restored.snapshot().reservedTokens)
        assertTrue(restored.settleLate(reservation.requestId, 120, 80))
        assertEquals(200L, restored.snapshot().usedTokens)

        val next = (restored.tryReserve(AgentBudgetReservationRequest(1, 1)) as
            AgentBudgetDecision.Allowed).reservation
        assertTrue(next.requestId != reservation.requestId)
    }

    @Test
    fun `unsent reservation is released on restore while dispatched unknown usage is retained`() {
        val records = listOf(
            AgentBudgetPersistedRecord(
                requestId = "budget-1", modelName = null, estimatedTokens = 500, estimatedCostUsd = null,
                actualTokens = null, actualCostUsd = null, actualModel = null, dispatched = false,
                settled = false, cancelled = false, actualKnown = false,
                appliedTokens = 0, appliedCostUsd = 0.0, elapsedMs = 10, pricingIncomplete = false
            ),
            AgentBudgetPersistedRecord(
                requestId = "budget-2", modelName = null, estimatedTokens = 700, estimatedCostUsd = null,
                actualTokens = null, actualCostUsd = null, actualModel = null, dispatched = true,
                settled = true, cancelled = false, actualKnown = false,
                appliedTokens = 700, appliedCostUsd = 0.0, elapsedMs = 20, pricingIncomplete = false
            )
        )
        val ledger = AgentRunBudgetLedger(AgentRunBudget(maxTokens = 10_000)).also { it.restore(records) }
        assertEquals(700L, ledger.snapshot().usedTokens)
        assertEquals(0L, ledger.snapshot().reservedTokens)
        assertEquals(3L, (ledger.tryReserve(AgentBudgetReservationRequest(1, 1)) as
            AgentBudgetDecision.Allowed).reservation.requestId.substringAfterLast('-').toLong())
    }

    @Test
    fun `one hundred tool rounds with repeated compression still retrieve the first evidence by id`() {
        val root = tempDir()
        try {
            val index = InMemoryAgentEvidenceIndex()
            val store = store(root, index)
            val rootRunId = "run-100"
            val sessionId = "session-100"
            var firstEvidenceId: String? = null
            var trimCount = 0
            val largeResult = "合成结果".repeat(3_000)
            val turns = (1..100).map { indexTurn ->
                ScriptedModelTurn(
                    toolCalls = listOf(
                        ScriptedToolCall(
                            id = "call-100-$indexTurn",
                            name = "file_read",
                            arguments = mapOf("path" to "demo-$indexTurn.txt")
                        )
                    )
                )
            } + ScriptedModelTurn(content = "合成任务完成")
            val model = ScriptedModel(turns, VirtualClock())
            val session = ToolLoopSession(
                initialMessages = listOf(
                    mapOf("role" to "system", "content" to "合成系统约束"),
                    mapOf("role" to "user", "content" to "合成任务：读取一百份输入并给出结论")
                ),
                modelCall = model.modelCall,
                toolExecutor = { _, _, _, _ -> mapOf("success" to true, "content" to largeResult) },
                maxIterations = 110,
                hooks = ToolLoopHooks(
                    onToolMessageAppended = { message, _ ->
                        if (message["role"] == "tool") {
                            val callId = message["tool_call_id"] as? String
                            if (callId != null) {
                                val result = store.write(rootRunId, sessionId, "task-$rootRunId", callId,
                                    message["content"] as? String ?: "")
                                if (firstEvidenceId == null && result is AgentEvidenceWriteResult.Stored) {
                                    firstEvidenceId = result.record.evidenceId
                                }
                            }
                        }
                    },
                    onContextTrimmed = { trimCount += 1 }
                ),
                contextBudgetTokens = { 8_000 },
                inputOverheadTokens = 200,
                evidenceReference = { message ->
                    val callId = message["tool_call_id"] as? String
                    if (callId == null) null else index.forOperation(rootRunId, callId)?.evidenceId
                }
            )
            val result = runBlocking { runToolLoopSession(session).loopResult }

            assertEquals(AgentLoopExitReason.FINAL_RESPONSE, result.exitReason)
            assertEquals(101, model.callCount)
            assertNotNull(firstEvidenceId)
            assertTrue("应发生多次上下文压缩", trimCount > 1)
            val first = store.read(firstEvidenceId!!, access(session = sessionId, root = rootRunId, task = "task-$rootRunId"))
            assertTrue(first is AgentEvidenceReadResult.Available)
            assertTrue((first as AgentEvidenceReadResult.Available).text.contains("合成结果"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `parallel tool results keep the order of the model tool calls`() {
        val calls = listOf(
            ScriptedToolCall("parallel-1", "file_read", mapOf("path" to "demo-a.txt")),
            ScriptedToolCall("parallel-2", "file_read", mapOf("path" to "demo-b.txt")),
            ScriptedToolCall("parallel-3", "file_read", mapOf("path" to "demo-c.txt"))
        )
        val model = ScriptedModel(
            listOf(
                ScriptedModelTurn(toolCalls = calls),
                ScriptedModelTurn(content = "合成任务完成")
            ),
            VirtualClock()
        )
        val result = runBlocking { runToolLoopSession(
            ToolLoopSession(
                initialMessages = listOf(mapOf("role" to "user", "content" to "合成并行读取")),
                modelCall = model.modelCall,
                toolExecutor = { call, _, _, _ ->
                    mapOf("success" to true, "content" to "结果-${call["id"]}")
                },
                maxIterations = 4
            )
        ).loopResult }

        val toolIds = result.toolMessages.filter { it["role"] == "tool" }.map { it["tool_call_id"] }
        assertEquals(listOf("parallel-1", "parallel-2", "parallel-3"), toolIds)
    }

    @Test
    fun `agent history tables are part of portable conversation data but evidence bodies are not files`() {
        val tables = PortableDataCategory.CONVERSATIONS.tables
        listOf(
            "local_agent_root_runs",
            "local_agent_events",
            "local_agent_evidence",
            "local_agent_budget_records",
            "local_agent_operation_receipts"
        ).forEach { assertTrue(it, it in tables) }
        // 证据正文不进入数据库表；便携目录只传输索引，恢复时索引会被标为不可用。
        assertFalse(PortableDataCategory.CONVERSATIONS.tables.any { it.contains("evidence_body") })
    }
}
