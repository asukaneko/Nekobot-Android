package com.nekobot.app.data.local.ai

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M1 退出原因与统一映射：
 * 最后一轮正常答复、轮次耗尽、重复调用、过滤、空回复、等待确认、取消与截断分别可辨。
 */
class AgentLoopExitReasonTest {

    @Test
    fun returnedUsageIsSettledBeforeStopAndToolsStayIdle() = runBlocking {
        val ledger = AgentRunBudgetLedger(AgentRunBudget(maxTokens = 200))
        var stop = false
        var overheadCalls = 0
        val result = runToolLoopSession(ToolLoopSession(
            initialMessages = userMessage(), budgetLedger = ledger,
            budgetReservation = { AgentBudgetReservationRequest(90) },
            inputOverheadTokensProvider = { overheadCalls++; 2 },
            shouldStop = { stop },
            modelCall = { _, _ ->
                stop = true
                toolCallResponse + ("usage" to mapOf("prompt" to 12, "completion" to 3, "total" to 15))
            },
            toolExecutor = { _, _, _, _ -> error("停止后不应分派工具") }
        )).loopResult
        assertTrue(overheadCalls > 0)
        assertEquals(AgentLoopExitReason.CANCELLED, result.exitReason)
        assertEquals(15L, ledger.snapshot().usedTokens)
        assertEquals(0L, ledger.snapshot().reservedTokens)
        assertEquals(1, result.usageRecords.size)
    }

    @Test
    fun successfulMessageToolSuppliesTheFinalAnswerOnlyForThisTurn() = runBlocking {
        for (ok in listOf(true, false)) {
            var calls = 0
            val result = runToolCallLoop(
                initialMessages = userMessage(),
                modelCall = { _, _ ->
                    if (calls++ == 0) toolCallResponse + ("tool_calls" to listOf(mapOf(
                        "id" to "demo", "name" to "send_message", "arguments" to mapOf("content" to "demo")
                    ))) else mapOf("content" to "", "finish_reason" to "stop")
                },
                toolExecutor = { _, _, _, _ -> mapOf("success" to ok, "_send_message" to "demo") }
            )
            assertEquals(if (ok) AgentLoopExitReason.FINAL_RESPONSE else AgentLoopExitReason.EMPTY_RESPONSE, result.exitReason)
            if (ok) assertEquals("demo", result.finalContent)
        }
    }

    @Test
    fun followUpCannotReuseAnEarlierSentAnswer() = runBlocking {
        var calls = 0
        val result = runToolCallLoop(
            initialMessages = userMessage(),
            pendingUserMessages = { if (calls == 1) listOf("新问题") else emptyList() },
            modelCall = { _, _ ->
                if (calls++ == 0) toolCallResponse + ("tool_calls" to listOf(mapOf(
                    "id" to "demo", "name" to "send_message", "arguments" to mapOf("content" to "demo")
                ))) else mapOf("content" to "", "finish_reason" to "stop")
            },
            toolExecutor = { _, _, _, _ -> mapOf("success" to true, "_send_message" to "demo") }
        )
        assertEquals(AgentLoopExitReason.EMPTY_RESPONSE, result.exitReason)
        assertTrue(result.finalContent.isBlank())
    }

    @Test
    fun plainResponsesKeepTheRealTerminationReason() {
        assertEquals(AgentLoopExitReason.EMPTY_RESPONSE, classifyPlainResponse(" ", "stop"))
        assertEquals(AgentLoopExitReason.TRUNCATED, classifyPlainResponse("demo", "length"))
        assertEquals(AgentLoopExitReason.FILTERED, classifyPlainResponse("", "content_filter"))
        assertEquals(AgentLoopExitReason.FINAL_RESPONSE, classifyPlainResponse("demo", "stop"))
    }

    private val toolCallResponse = mapOf(
        "content" to "",
        "finish_reason" to "tool_calls",
        "tool_calls" to listOf(
            mapOf(
                "id" to "synthetic-call",
                "name" to "get_date_time",
                "arguments" to emptyMap<String, Any>()
            )
        )
    )

    private fun userMessage(content: String = "合成任务") =
        listOf(mapOf("role" to "user", "content" to content))

    @Test
    fun `final response on last iteration is accepted and natural break suffix is preserved`() = runBlocking {
        var calls = 0
        val result = runToolCallLoop(
            initialMessages = userMessage(),
            modelCall = { _, _ ->
                calls += 1
                if (calls < 3) {
                    toolCallResponse
                } else {
                    mapOf(
                        "content" to "This is a natural break",
                        "finish_reason" to "stop",
                        "usage" to mapOf("prompt_tokens" to 10, "completion_tokens" to 5)
                    )
                }
            },
            toolExecutor = { _, _, _, _ -> mapOf("success" to true) },
            maxIterations = 3
        )

        assertEquals(AgentLoopExitReason.FINAL_RESPONSE, result.exitReason)
        assertEquals("最后一轮正常答复不能被误判为超限", 3, result.iterations)
        assertEquals("正文自然以相同字符结尾时保持原文", "This is a natural break", result.finalContent)
        assertFalse(result.stopped)
        assertNull(result.budgetBreach)
        val outcome = resolveAgentLoopOutcome(result.exitReason)
        assertTrue(outcome.completed)
        assertTrue(outcome.notifySuccess)
    }

    @Test
    fun `legacy standalone break marker remains compatible`() = runBlocking {
        val result = runToolCallLoop(
            initialMessages = userMessage(),
            modelCall = { _, _ -> mapOf("content" to "合成答复\nbreak", "finish_reason" to "") },
            toolExecutor = { _, _, _, _ -> mapOf("success" to true) },
            maxIterations = 4
        )

        assertEquals(AgentLoopExitReason.FINAL_RESPONSE, result.exitReason)
        assertEquals("合成答复", result.finalContent)
    }

    @Test
    fun `iteration limit only when last round still calls tools`() = runBlocking {
        var calls = 0
        val result = runToolCallLoop(
            initialMessages = userMessage(),
            modelCall = { _, _ ->
                calls += 1
                mapOf(
                    "content" to "",
                    "finish_reason" to "tool_calls",
                    "tool_calls" to listOf(
                        mapOf(
                            "id" to "call-$calls",
                            "name" to "get_date_time",
                            "arguments" to emptyMap<String, Any>()
                        )
                    )
                )
            },
            toolExecutor = { _, _, _, _ -> mapOf("success" to true) },
            maxIterations = 2
        )

        assertEquals(AgentLoopExitReason.ITERATION_LIMIT, result.exitReason)
        assertEquals(2, result.iterations)
        assertFalse(result.stopped)
        val outcome = resolveAgentLoopOutcome(result.exitReason, cancelledResumable = true)
        assertFalse(outcome.completed)
        assertFalse(outcome.failed)
        assertTrue(outcome.canContinue)
        assertTrue(outcome.resumable)
        assertEquals(SubagentTaskStatus.INTERRUPTED, outcome.subagentStatus)
        assertFalse(outcome.notifySuccess)
    }

    @Test
    fun `repeated identical call reports stalled without success`() = runBlocking {
        var calls = 0
        val result = runToolCallLoop(
            initialMessages = userMessage(),
            modelCall = { _, _ ->
                calls += 1
                mapOf(
                    "content" to "",
                    "finish_reason" to "tool_calls",
                    "tool_calls" to listOf(
                        mapOf(
                            "id" to "call-$calls",
                            "name" to "get_date_time",
                            "arguments" to emptyMap<String, Any>()
                        )
                    )
                )
            },
            toolExecutor = { _, _, _, _ -> mapOf("success" to true) },
            maxIterations = 8
        )

        assertEquals(AgentLoopExitReason.STALLED, result.exitReason)
        assertTrue(result.finalContent.contains("无进展循环"))
        val outcome = resolveAgentLoopOutcome(result.exitReason)
        assertFalse(outcome.completed)
        assertTrue(outcome.resumable)
        assertFalse(outcome.notifySuccess)
        assertEquals(SubagentTaskStatus.INTERRUPTED, outcome.subagentStatus)
    }

    @Test
    fun `empty response is classified as empty rather than success`() = runBlocking {
        val result = runToolCallLoop(
            initialMessages = userMessage(),
            modelCall = { _, _ -> mapOf("content" to "", "finish_reason" to "stop") },
            toolExecutor = { _, _, _, _ -> mapOf("success" to true) },
            maxIterations = 4
        )

        assertEquals(AgentLoopExitReason.EMPTY_RESPONSE, result.exitReason)
        val outcome = resolveAgentLoopOutcome(result.exitReason)
        assertFalse(outcome.completed)
        assertTrue(outcome.failed)
        assertEquals(SubagentTaskStatus.FAILED, outcome.subagentStatus)
    }

    @Test
    fun `content filter is classified separately`() = runBlocking {
        val result = runToolCallLoop(
            initialMessages = userMessage(),
            modelCall = { _, _ -> mapOf("content" to "", "finish_reason" to "content_filter") },
            toolExecutor = { _, _, _, _ -> mapOf("success" to true) },
            maxIterations = 4
        )

        assertEquals(AgentLoopExitReason.FILTERED, result.exitReason)
        assertTrue(result.finalContent.contains("过滤"))
        assertFalse(resolveAgentLoopOutcome(result.exitReason).completed)
    }

    @Test
    fun `truncated finish reason is not treated as final response`() = runBlocking {
        val result = runToolCallLoop(
            initialMessages = userMessage(),
            modelCall = { _, _ -> mapOf("content" to "未完成的输出", "finish_reason" to "length") },
            toolExecutor = { _, _, _, _ -> mapOf("success" to true) },
            maxIterations = 4
        )

        assertEquals(AgentLoopExitReason.TRUNCATED, result.exitReason)
        assertFalse(resolveAgentLoopOutcome(result.exitReason).completed)
        assertTrue(resolveAgentLoopOutcome(result.exitReason).failed)
    }

    @Test
    fun `waiting confirmation carries waiting user reason and keeps progress`() = runBlocking {
        val result = runToolCallLoop(
            initialMessages = userMessage(),
            modelCall = { _, _ -> toolCallResponse },
            toolExecutor = { _, _, _, _ -> throw ToolLoopExit("需要用户确认后继续") },
            maxIterations = 4
        )

        assertEquals(AgentLoopExitReason.WAITING_USER, result.exitReason)
        assertEquals("需要用户确认后继续", result.finalContent)
        val outcome = resolveAgentLoopOutcome(result.exitReason)
        assertFalse(outcome.completed)
        assertTrue(outcome.waitingForUser)
        assertTrue(outcome.resumable)
        assertFalse(outcome.notifySuccess)
        assertEquals(SubagentTaskStatus.INTERRUPTED, outcome.subagentStatus)
    }

    @Test
    fun `user stop maps to cancelled and stays distinguishable`() = runBlocking {
        val result = runToolCallLoop(
            initialMessages = userMessage(),
            modelCall = { _, _ -> mapOf("content" to "不应调用", "finish_reason" to "stop") },
            toolExecutor = { _, _, _, _ -> mapOf("success" to true) },
            shouldStop = { true },
            maxIterations = 4
        )

        assertEquals(AgentLoopExitReason.CANCELLED, result.exitReason)
        assertTrue(result.stopped)
        val foreground = resolveAgentLoopOutcome(result.exitReason, cancelledResumable = true)
        assertTrue(foreground.cancelled)
        assertTrue(foreground.resumable)
        assertEquals(SubagentTaskStatus.INTERRUPTED, foreground.subagentStatus)
        val background = resolveAgentLoopOutcome(result.exitReason, cancelledResumable = false)
        assertFalse(background.resumable)
        assertEquals(SubagentTaskStatus.KILLED, background.subagentStatus)
        assertFalse(background.notifySuccess)
    }

    @Test
    fun `coroutine cancellation propagates instead of becoming model error`() {
        val thrown = runCatching {
            runBlocking {
                runToolCallLoop(
                    initialMessages = userMessage(),
                    modelCall = { _, _ -> throw kotlinx.coroutines.CancellationException("合成取消") },
                    toolExecutor = { _, _, _, _ -> mapOf("success" to true) },
                    maxIterations = 4
                )
            }
        }.exceptionOrNull()

        assertTrue("取消异常必须保持为 CancellationException", thrown is kotlinx.coroutines.CancellationException)
    }

    @Test
    fun `degraded no tool fallback keeps marker and cannot pass environment change task`() {
        val metadata = mutableMapOf<String, Any>()
        markAgentDegradedFallback(metadata)

        assertEquals(true, metadata[AGENT_METADATA_DEGRADED])
        assertEquals(false, metadata[AGENT_METADATA_COMPLETION_VERIFIED])
        assertEquals(AgentLoopExitReason.FINAL_RESPONSE.name, metadata[AGENT_METADATA_EXIT_REASON])
        assertTrue(canAcceptDegradedFallback(requiresEnvironmentChange = false))
        assertFalse(canAcceptDegradedFallback(requiresEnvironmentChange = true))

        val degraded = resolveAgentLoopOutcome(AgentLoopExitReason.FINAL_RESPONSE, degraded = true)
        assertFalse(degraded.completed)
        assertTrue(degraded.degraded)
        assertFalse(degraded.notifySuccess)
        assertEquals(SubagentTaskStatus.INTERRUPTED, degraded.subagentStatus)
    }

    @Test
    fun `subagent iteration limit is interrupted and completion notice never claims success`() = runBlocking {
        val sessionId = "m1-outcome-test"
        SubagentTaskStore.clearSession(sessionId)
        val task = SubagentTaskStore.register(
            sessionId = sessionId,
            parentRunId = "run",
            description = "合成子任务",
            prompt = "合成任务",
            depth = 1,
            parentTaskId = null
        )
        var calls = 0
        val delegate = SubagentDelegateScope(
            buildModelCall = {
                { _, _ ->
                    calls += 1
                    mapOf(
                        "content" to "",
                        "finish_reason" to "tool_calls",
                        "tool_calls" to listOf(
                            mapOf(
                                "id" to "call-$calls",
                                "name" to "get_date_time",
                                "arguments" to emptyMap<String, Any>()
                            )
                        )
                    )
                }
            },
            toolExecutor = { _, _, _, _ -> mapOf("success" to true) }
        )
        var finalHeader = ""
        val result = try {
            SubagentRunner.runForeground(
                delegate = delegate,
                taskId = task.id,
                description = task.description,
                prompt = task.prompt,
                language = "zh",
                maxToolIterations = 1,
                shouldStop = { false },
                onProgress = { header, complete, _ -> if (complete) finalHeader = header }
            )
        } finally {
            SubagentTaskStore.clearSession(sessionId)
        }

        assertEquals(AgentLoopExitReason.ITERATION_LIMIT, result.exitReason)
        assertEquals(SubagentTaskStatus.INTERRUPTED, result.status)
        assertFalse(result.error.isNullOrBlank())
        assertFalse("子代理轮次耗尽不能以成功卡片收尾", finalHeader.startsWith("✅"))

        SubagentTaskStore.clearSession(sessionId)
        val noticeTask = SubagentTaskStore.register(
            sessionId = sessionId,
            parentRunId = "run",
            description = "合成子任务",
            prompt = "合成任务",
            depth = 1,
            parentTaskId = null
        )
        SubagentTaskStore.update(
            id = noticeTask.id,
            status = SubagentTaskStatus.INTERRUPTED,
            error = "达到子代理工具轮次上限",
            exitReason = AgentLoopExitReason.ITERATION_LIMIT
        )
        val pausedNotice = buildSubagentCompletionNotice(SubagentTaskStore.get(noticeTask.id)!!, addressedToParentTask = false)
        assertTrue(pausedNotice.contains("已暂停"))
        assertTrue(pausedNotice.contains("subagent_resume"))
        assertFalse(pausedNotice.contains("结果摘要"))
        assertFalse(pausedNotice.contains("任务已完成"))

        val failedTask = SubagentTaskStore.register(
            sessionId = sessionId,
            parentRunId = "run",
            description = "合成失败任务",
            prompt = "合成任务",
            depth = 1,
            parentTaskId = null
        )
        SubagentTaskStore.update(
            id = failedTask.id,
            status = SubagentTaskStatus.FAILED,
            error = "合成模型失败",
            exitReason = AgentLoopExitReason.ERROR
        )
        val failedNotice = buildSubagentCompletionNotice(SubagentTaskStore.get(failedTask.id)!!, addressedToParentTask = false)
        assertTrue(failedNotice.contains("失败原因：合成模型失败"))

        val unknownTask = SubagentTaskStore.register(
            sessionId = sessionId,
            parentRunId = "run",
            description = "合成旧记录任务",
            prompt = "合成任务",
            depth = 1,
            parentTaskId = null
        )
        SubagentTaskStore.update(
            id = unknownTask.id,
            status = SubagentTaskStatus.INTERRUPTED,
            error = null
        )
        val unknownNotice = buildSubagentCompletionNotice(SubagentTaskStore.get(unknownTask.id)!!, addressedToParentTask = false)
        assertFalse("旧状态无法还原原因时不能推断成功", unknownNotice.contains("结果摘要"))

        val reviewTask = SubagentTaskStore.register(
            sessionId = sessionId,
            parentRunId = "run",
            description = "合成待核查任务",
            prompt = "合成任务",
            depth = 1,
            parentTaskId = null
        )
        SubagentTaskStore.recordCoordinationFailure(
            id = reviewTask.id,
            expectedGeneration = reviewTask.executionGeneration,
            status = SubagentTaskStatus.INTERRUPTED,
            error = "合成未决操作",
            issues = listOf("dependency|demo-task|fail"),
            needsReview = true,
            exitReason = AgentLoopExitReason.CANCELLED
        )
        val reviewNotice = buildSubagentCompletionNotice(
            SubagentTaskStore.get(reviewTask.id)!!,
            addressedToParentTask = false
        )
        assertTrue(reviewNotice.contains("需要核查"))
        assertFalse("待核查任务不能提供直接恢复入口", reviewNotice.contains("subagent_resume"))
        SubagentTaskStore.clearSession(sessionId)
    }
}
