package com.nekobot.app.data.local.ai

import com.google.gson.Gson
import com.nekobot.app.data.local.ai.harness.ScriptedModel
import com.nekobot.app.data.local.ai.harness.ScriptedModelTurn
import com.nekobot.app.data.local.ai.harness.ScriptedToolCall
import com.nekobot.app.data.local.ai.harness.VirtualClock
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M3 操作回执与恢复协议单元测试。全部使用合成占位数据，不访问 Room、网络或真实文件。
 */
class AgentOperationJournalTest {

    @Test
    fun recoveryIsTaskScopedAndUnknownSurvivesAllLaterGenerations() {
        val journal = InMemoryAgentOperationJournal()
        val first = controller(journal)
        val sibling = AgentOperationController(scope().copy(taskId = "sibling"), journal)
        val a = (first.prepare(writeCall("a"), 1) as AgentOperationPreparation.Execute).record
        assertTrue(first.markRunning(a.operationId))
        val b = (sibling.prepare(writeCall("b", "other.txt"), 1) as AgentOperationPreparation.Execute).record
        val resumed = controller(journal, 2)
        assertEquals(1, resumed.recoverStale())
        assertTrue(sibling.markRunning(b.operationId))
        val old = controller(journal, 3).unresolvedForTask().single()
        assertEquals(a.operationId, old.operationId)
        assertEquals(AgentOperationStates.UNKNOWN, old.state)
        assertTrue(resumed.recordUserDecision(a.operationId, "discard"))
        assertTrue(resumed.unresolvedForTask().isEmpty())
    }

    private fun scope(generation: Int = 1) = AgentOperationScope(
        sessionId = "demo-session",
        rootRunId = "demo-root",
        taskId = "demo-root",
        generation = generation
    )

    private fun controller(
        journal: InMemoryAgentOperationJournal,
        generation: Int = 1,
        ids: Iterator<String> = generateSequence(1) { it + 1 }.map { "demo-op-$it" }.iterator()
    ) = AgentOperationController(
        scope = scope(generation),
        journal = journal,
        nowMs = { 1_760_000_000_000L },
        idGenerator = { ids.next() }
    )

    private fun writeCall(id: String, path: String = "demo.txt", content: String = "合成内容") = mapOf(
        "id" to id,
        "name" to "file_write",
        "arguments" to mapOf("path" to path, "content" to content)
    )

    @Test
    fun `read only tools skip receipts while writes require prepared and running states`() {
        val journal = InMemoryAgentOperationJournal()
        val controller = controller(journal)

        val read = controller.prepare(
            mapOf("id" to "call-read", "name" to "file_read", "arguments" to mapOf("path" to "demo.txt")),
            iteration = 0
        )
        assertEquals(AgentOperationPreparation.ReadOnly, read)
        assertTrue(journal.all("demo-root").isEmpty())

        val prepared = controller.prepare(writeCall("call-write"), iteration = 0)
        assertTrue(prepared is AgentOperationPreparation.Execute)
        val record = (prepared as AgentOperationPreparation.Execute).record
        assertEquals(AgentOperationStates.PREPARED, record.state)
        assertEquals("reversible_write", record.riskLevel)

        assertTrue(controller.markRunning(record.operationId))
        assertEquals(AgentOperationStates.RUNNING, journal.find(record.operationId)?.state)
        // 重复调用不能把 RUNNING 重置回 PREPARED。
        assertFalse(controller.markRunning(record.operationId))

        assertTrue(controller.settleResult(record.operationId, mapOf("success" to true, "bytes" to 3)))
        assertEquals(AgentOperationStates.SUCCEEDED, journal.find(record.operationId)?.state)
        // 迟到回执不能覆盖终态。
        assertFalse(controller.settleResult(record.operationId, mapOf("success" to false)))
        assertEquals(AgentOperationStates.SUCCEEDED, journal.find(record.operationId)?.state)
    }

    @Test
    fun `unknown write blocks identical intent until the user decides`() {
        val journal = InMemoryAgentOperationJournal()
        val controller = controller(journal)
        val first = (controller.prepare(writeCall("call-1"), 0) as AgentOperationPreparation.Execute).record
        assertTrue(controller.markRunning(first.operationId))
        assertTrue(controller.markUnknown(first.operationId, "合成：已生效但回执丢失"))

        val blocked = controller.prepare(writeCall("call-2"), 1)
        assertTrue(blocked is AgentOperationPreparation.Blocked)
        assertEquals(first.operationId, (blocked as AgentOperationPreparation.Blocked).existing.operationId)
        assertEquals(1, journal.all("demo-root").size)

        // 相同参数但用户明确重试：记录决定后才允许新的逻辑操作。
        assertTrue(controller.recordUserDecision(first.operationId, "retry"))
        assertEquals(AgentOperationStates.FAILED, journal.find(first.operationId)?.state)
        assertEquals("retry", journal.find(first.operationId)?.userDecision)

        val retried = controller.prepare(writeCall("call-3"), 2)
        assertTrue(retried is AgentOperationPreparation.Execute)
        assertNotEquals(first.operationId, (retried as AgentOperationPreparation.Execute).record.operationId)
    }

    @Test
    fun `user discard keeps the operation blocked and writes no new receipt`() {
        val journal = InMemoryAgentOperationJournal()
        val controller = controller(journal)
        val record = (controller.prepare(writeCall("call-1"), 0) as AgentOperationPreparation.Execute).record
        assertTrue(controller.markRunning(record.operationId))
        assertTrue(controller.markUnknown(record.operationId))

        assertTrue(controller.recordUserDecision(record.operationId, "discard"))
        assertEquals(AgentOperationStates.CANCELLED, journal.find(record.operationId)?.state)
        // 用户已明确放弃该操作，之后不再把它当作未决写操作拦截。
        assertTrue(controller.prepare(writeCall("call-2"), 1) is AgentOperationPreparation.Execute)
    }

    @Test
    fun `recovery cancels prepared operations and marks running operations unknown`() {
        val journal = InMemoryAgentOperationJournal()
        val oldScopeController = controller(journal, generation = 1)
        val running = (oldScopeController.prepare(writeCall("call-1", "demo-a.txt"), 0) as AgentOperationPreparation.Execute).record
        assertTrue(oldScopeController.markRunning(running.operationId))
        val prepared = (oldScopeController.prepare(
            mapOf("id" to "call-2", "name" to "workspace_delete_file", "arguments" to mapOf("path" to "demo-b.txt")),
            1
        ) as AgentOperationPreparation.Execute).record

        val recovered = controller(journal, generation = 2)
        assertEquals(2, recovered.recoverStale())
        assertEquals(AgentOperationStates.UNKNOWN, journal.find(running.operationId)?.state)
        assertEquals(AgentOperationStates.CANCELLED, journal.find(prepared.operationId)?.state)

        // 旧代次已分派的写操作即使回到同一会话，也不能自动重放。
        val blocked = recovered.prepare(writeCall("call-3", "demo-a.txt"), 0)
        assertTrue(blocked is AgentOperationPreparation.Blocked)
    }

    @Test
    fun `intent digest is order independent and targets drop private paths and credentials`() {
        val first = AgentToolOperationPolicy.intentDigest(
            "file_write",
            mapOf("path" to "demo.txt", "content" to "合成内容", "meta" to mapOf("b" to 2, "a" to 1))
        )
        val second = AgentToolOperationPolicy.intentDigest(
            "file_write",
            mapOf("meta" to mapOf("a" to 1, "b" to 2), "content" to "合成内容", "path" to "demo.txt")
        )
        val changed = AgentToolOperationPolicy.intentDigest(
            "file_write",
            mapOf("path" to "demo.txt", "content" to "不同内容")
        )
        assertEquals(first, second)
        assertNotEquals(first, changed)

        val fileTarget = AgentToolOperationPolicy.describeTarget(
            "file_write",
            mapOf("path" to "/private/root/demo/report.json")
        )
        assertEquals("report.json", fileTarget)

        val urlTarget = AgentToolOperationPolicy.describeTarget(
            "http_get",
            mapOf("url" to "https://user:secret@example.com/demo?token=hidden")
        )
        assertTrue(urlTarget.startsWith("https://example.com/demo"))
        assertFalse(urlTarget.contains("secret"))
        assertFalse(urlTarget.contains("token"))
    }

    @Test
    fun `protocol repair fills only missing results and distinguishes unknown not started and rejected`() {
        val assistant = mapOf<String, Any>(
            "role" to "assistant",
            "content" to "",
            "tool_calls" to listOf(
                mapOf("id" to "call-done", "type" to "function", "function" to mapOf("name" to "file_write", "arguments" to "{}")),
                mapOf("id" to "call-unknown", "type" to "function", "function" to mapOf("name" to "file_write", "arguments" to "{}")),
                mapOf("id" to "call-not-started", "type" to "function", "function" to mapOf("name" to "workspace_delete_file", "arguments" to "{}")),
                mapOf("id" to "call-rejected", "type" to "function", "function" to mapOf("name" to "file_edit", "arguments" to "{}"))
            )
        )
        val history = listOf(
            mapOf("role" to "system", "content" to "合成系统提示"),
            mapOf("role" to "user", "content" to "合成任务"),
            assistant,
            mapOf(
                "role" to "tool",
                "tool_call_id" to "call-done",
                "name" to "file_write",
                "content" to mapOf("success" to true, "path" to "demo.txt").let { Gson().toJson(it) }
            )
        )
        val repaired = repairIncompleteAgentToolTail(history) { callId ->
            when (callId) {
                "call-unknown" -> AgentToolRecoveryState(AgentOperationStates.UNKNOWN)
                "call-not-started" -> AgentToolRecoveryState(AgentOperationStates.CANCELLED)
                "call-rejected" -> AgentToolRecoveryState(AgentOperationStates.CANCELLED, "discard")
                else -> null
            }
        }
        val toolMessages = repaired.filter { it["role"] == "tool" }
        assertEquals(4, toolMessages.size)
        assertEquals(listOf("call-done", "call-unknown", "call-not-started", "call-rejected"), toolMessages.map { it["tool_call_id"] })

        val parsed = toolMessages.associate { message ->
            message["tool_call_id"] as String to AgentOperationController.parseToolResultContent(message["content"])
        }
        assertEquals(true, parsed.getValue("call-done")?.get("success"))
        assertEquals("result_unknown", parsed.getValue("call-unknown")?.get("recovery"))
        assertEquals("not_started", parsed.getValue("call-not-started")?.get("recovery"))
        assertEquals("rejected", parsed.getValue("call-rejected")?.get("recovery"))
        // 不伪造未知操作为成功。
        assertEquals(false, parsed.getValue("call-unknown")?.get("success"))
    }

    @Test
    fun `repaired history pairs tool calls and results in all four protocols`() {
        val history = listOf(
            mapOf("role" to "system", "content" to "合成系统提示"),
            mapOf("role" to "user", "content" to "合成任务"),
            mapOf<String, Any>(
                "role" to "assistant",
                "content" to "",
                "tool_calls" to listOf(
                    mapOf("id" to "call-1", "type" to "function", "function" to mapOf("name" to "file_write", "arguments" to "{}")),
                    mapOf("id" to "call-2", "type" to "function", "function" to mapOf("name" to "workspace_delete_file", "arguments" to "{}"))
                )
            )
        )
        val repaired = repairIncompleteAgentToolTail(history) { callId ->
            if (callId == "call-1") AgentToolRecoveryState(AgentOperationStates.UNKNOWN)
            else AgentToolRecoveryState(AgentOperationStates.PREPARED)
        }
        val payloads = listOf(
            OpenAIChatProtocol to OpenAIChatProtocol.buildPayload("synthetic-model", repaired, false, emptyMap()),
            OpenAIResponsesProtocol to OpenAIResponsesProtocol.buildPayload("synthetic-model", repaired, false, emptyMap()),
            AnthropicMessagesProtocol to AnthropicMessagesProtocol.buildPayload("synthetic-model", repaired, false, emptyMap()),
            GeminiNativeProtocol to GeminiNativeProtocol.buildPayload("synthetic-model", repaired, false, emptyMap())
        )
        payloads.forEach { (protocol, payload) ->
            val json = Gson().toJson(payload)
            assertTrue("${protocol.name} 缺少 call-1", json.contains("call-1"))
            assertTrue("${protocol.name} 缺少 call-2", json.contains("call-2"))
            assertTrue("${protocol.name} 缺少未知结果响应", json.contains("result_unknown"))
            assertTrue("${protocol.name} 缺少未执行响应", json.contains("not_started"))
        }
    }

    @Test
    fun `completion notice is idempotent when recovery repeats`() {
        val sessionId = "demo-notice-session"
        val task = SubagentTaskStore.register(
            sessionId = sessionId,
            parentRunId = "demo-root",
            description = "合成子任务",
            prompt = "合成提示",
            depth = 1,
            parentTaskId = null
        )
        SubagentTaskStore.update(
            id = task.id,
            status = SubagentTaskStatus.SUCCEEDED,
            result = "合成结论",
            exitReason = AgentLoopExitReason.FINAL_RESPONSE
        )
        val finished = SubagentTaskStore.get(task.id)!!
        // 模拟"通知前退出并重复恢复"：同一执行代次重复发布只能留下一条有效通知。
        SubagentTaskStore.publishCompletionNotice(finished, null)
        SubagentTaskStore.publishCompletionNotice(finished, null)
        val notices = AgentNoticeBus.drain(sessionId)
        assertEquals(1, notices.size)
        assertTrue(notices.single().contains("合成子任务"))
        AgentNoticeBus.clear(sessionId)
        SubagentTaskStore.clearSession(sessionId)
    }

    @Test
    fun `subagent unknown write pauses and blocks the next generation from replaying it`() = runBlocking {
        val sessionId = "demo-subagent-session"
        val task = SubagentTaskStore.register(
            sessionId = sessionId,
            parentRunId = "demo-root",
            description = "合成子任务",
            prompt = "合成提示",
            depth = 1,
            parentTaskId = null
        )
        val journal = InMemoryAgentOperationJournal()
        val clock = VirtualClock()
        val model = ScriptedModel(
            listOf(
                ScriptedModelTurn(
                    toolCalls = listOf(
                        ScriptedToolCall(
                            id = "call-1",
                            name = "file_write",
                            arguments = mapOf("path" to "demo.txt", "content" to "合成内容")
                        )
                    )
                ),
                ScriptedModelTurn(content = "不应到达")
            ),
            clock
        )
        var executions = 0
        val controller = AgentOperationController(
            scope = AgentOperationScope(
                sessionId = sessionId,
                rootRunId = "demo-root",
                taskId = task.id,
                generation = task.executionGeneration
            ),
            journal = journal,
            nowMs = clock::nowMs,
            idGenerator = { "demo-sub-op-${executions + 1}" }
        )
        val result = SubagentRunner.runForeground(
            delegate = SubagentDelegateScope(
                buildModelCall = { model.modelCall },
                toolExecutor = { _, _, _, _ ->
                    executions += 1
                    throw IllegalStateException("合成：写入已生效但回执丢失")
                },
                operationController = controller
            ),
            taskId = task.id,
            description = "合成子任务",
            prompt = "合成提示",
            language = "zh",
            maxToolIterations = 3,
            shouldStop = { false }
        )
        assertEquals(1, executions)
        assertEquals(AgentLoopExitReason.WAITING_USER, result.exitReason)
        assertFalse(resolveAgentLoopOutcome(result.exitReason).completed)
        val unknown = journal.all("demo-root").single()
        assertEquals(AgentOperationStates.UNKNOWN, unknown.state)

        // 新执行代次先恢复旧回执；同一参数的写操作在分派层被拦截，模型不能自动重放。
        val next = AgentOperationController(
            scope = AgentOperationScope(
                sessionId = sessionId,
                rootRunId = "demo-root",
                taskId = task.id,
                generation = task.executionGeneration + 1
            ),
            journal = journal,
            nowMs = clock::nowMs,
            idGenerator = { "demo-sub-op-next" }
        )
        assertEquals(0, next.recoverStale())
        val blocked = next.prepare(
            mapOf(
                "id" to "call-2",
                "name" to "file_write",
                "arguments" to mapOf("path" to "demo.txt", "content" to "合成内容")
            ),
            iteration = 0
        )
        assertTrue(blocked is AgentOperationPreparation.Blocked)
        assertEquals(1, executions)
        SubagentTaskStore.clearSession(sessionId)
    }
}
