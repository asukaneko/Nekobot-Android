package com.nekobot.app.data.local.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * M1 根任务共享预算账本：
 * 原子预留、实际结算、迟到替换、取消释放、计时与并发争抢。
 */
class AgentRunBudgetLedgerTest {

    private fun request(input: Long, output: Long = 0L, model: String? = "synthetic-model") =
        AgentBudgetReservationRequest(
            estimatedInputTokens = input,
            maxOutputTokens = output,
            modelName = model
        )

    @Test
    fun `concurrent contenders get only one reservation when budget fits one call`() = runBlocking {
        val ledger = AgentRunBudgetLedger(AgentRunBudget(maxTokens = 100))
        val decisions = coroutineScope {
            (1..2).map {
                async(Dispatchers.Default) {
                    ledger.tryReserve(request(input = 60))
                }
            }.awaitAll()
        }

        assertEquals(1, decisions.count { it is AgentBudgetDecision.Allowed })
        val denied = decisions.single { it is AgentBudgetDecision.Denied } as AgentBudgetDecision.Denied
        assertEquals(AgentBudgetBreach.TOKENS, denied.outcome.breach)
        val snapshot = ledger.snapshot()
        assertEquals(60L, snapshot.reservedTokens)
        assertEquals(0L, snapshot.usedTokens)
    }

    @Test
    fun `two concurrent tool loops share one root ledger and only one model call is admitted`() = runBlocking {
        val ledger = AgentRunBudgetLedger(AgentRunBudget(maxTokens = 100))
        val modelCalls = AtomicInteger()
        val results = coroutineScope {
            (1..2).map {
                async(Dispatchers.Default) {
                    runToolCallLoop(
                        initialMessages = listOf(mapOf("role" to "user", "content" to "合成任务")),
                        modelCall = { _, _ ->
                            modelCalls.incrementAndGet()
                            mapOf(
                                "content" to "完成",
                                "finish_reason" to "stop",
                                "usage" to mapOf("prompt_tokens" to 30, "completion_tokens" to 30)
                            )
                        },
                        toolExecutor = { _, _, _, _ -> mapOf("success" to true) },
                        budgetLedger = ledger,
                        budgetReservation = { request(input = 60) }
                    )
                }
            }.awaitAll()
        }

        assertEquals("根预算只够一次调用，只能有一个任务获准", 1, modelCalls.get())
        assertEquals(
            setOf(AgentLoopExitReason.FINAL_RESPONSE, AgentLoopExitReason.BUDGET_LIMIT),
            results.map { it.exitReason }.toSet()
        )
        assertTrue(ledger.snapshot().usedTokens <= 100L)
    }

    @Test
    fun `settlement is idempotent and never double charges`() {
        val ledger = AgentRunBudgetLedger(AgentRunBudget(maxTokens = 1_000))
        val reservation = (ledger.tryReserve(request(input = 100, output = 50)) as AgentBudgetDecision.Allowed).reservation
        assertTrue(ledger.markDispatched(reservation.requestId))

        assertTrue(ledger.settle(reservation.requestId, inputTokens = 60, outputTokens = 20, modelName = "m"))
        assertEquals(80L, ledger.snapshot().usedTokens)
        assertEquals(0L, ledger.snapshot().reservedTokens)

        // 重复结算同一请求编号必须忽略，不累加。
        assertFalse(ledger.settle(reservation.requestId, inputTokens = 60, outputTokens = 20, modelName = "m"))
        assertFalse(ledger.settle(reservation.requestId, inputTokens = 1_000, outputTokens = 1_000, modelName = "m"))
        assertEquals(80L, ledger.snapshot().usedTokens)
    }

    @Test
    fun `unknown usage keeps estimate and late actual record replaces it by request id`() {
        val ledger = AgentRunBudgetLedger(AgentRunBudget(maxTokens = 1_000))
        val reservation = (ledger.tryReserve(request(input = 40, output = 20)) as AgentBudgetDecision.Allowed).reservation
        ledger.markDispatched(reservation.requestId)

        assertTrue(ledger.settleUnknown(reservation.requestId))
        assertEquals("未返回用量时先保留估算占用", 60L, ledger.snapshot().usedTokens)

        assertTrue(ledger.settleLate(reservation.requestId, inputTokens = 70, outputTokens = 20, modelName = "backup"))
        assertEquals("迟到记录替换估算而不是叠加", 90L, ledger.snapshot().usedTokens)
        val record = ledger.reservation(reservation.requestId)
        assertNotNull(record)
        assertTrue(record!!.actualKnown)
        assertEquals(90L, record.actualTokens)
        assertEquals("backup", record.actualModel)
    }

    @Test
    fun `unsent reservation can be released but dispatched unknown keeps estimate`() {
        val ledger = AgentRunBudgetLedger(AgentRunBudget(maxTokens = 1_000))
        val first = (ledger.tryReserve(request(100)) as AgentBudgetDecision.Allowed).reservation
        assertTrue(ledger.cancelUnsent(first.requestId))
        assertEquals(0L, ledger.snapshot().reservedTokens)
        assertEquals(0L, ledger.snapshot().usedTokens)

        val second = (ledger.tryReserve(request(100)) as AgentBudgetDecision.Allowed).reservation
        ledger.markDispatched(second.requestId)
        assertFalse("已发送请求不能按未发送释放", ledger.cancelUnsent(second.requestId))
        assertEquals(100L, ledger.snapshot().reservedTokens)

        assertTrue(ledger.settleUnknown(second.requestId))
        assertEquals(100L, ledger.snapshot().usedTokens)
        assertEquals(0L, ledger.snapshot().reservedTokens)
    }

    @Test
    fun `cancellation before network dispatch releases reservation and propagates`() = runBlocking {
        val ledger = AgentRunBudgetLedger(AgentRunBudget(maxTokens = 1_000))
        var thrown: Throwable? = null
        try {
            runToolCallLoop(
                initialMessages = listOf(mapOf("role" to "user", "content" to "合成任务")),
                modelCall = { _, _ -> throw kotlinx.coroutines.CancellationException("合成取消") },
                toolExecutor = { _, _, _, _ -> mapOf("success" to true) },
                budgetLedger = ledger,
                budgetReservation = { request(input = 100) }
            )
        } catch (e: Throwable) {
            thrown = e
        }
        assertTrue("取消异常必须继续传播", thrown is kotlinx.coroutines.CancellationException)
        assertEquals("未发送的预留应释放", 0L, ledger.snapshot().reservedTokens)
        assertEquals(0L, ledger.snapshot().usedTokens)
    }

    @Test
    fun `cancellation after dispatch keeps estimate until late usage arrives`() = runBlocking {
        val ledger = AgentRunBudgetLedger(AgentRunBudget(maxTokens = 1_000))
        var thrown: Throwable? = null
        try {
            runToolCallLoop(
                initialMessages = listOf(mapOf("role" to "user", "content" to "合成任务")),
                modelCall = { _, _ ->
                    markAgentBudgetRequestDispatched()
                    throw kotlinx.coroutines.CancellationException("合成取消")
                },
                toolExecutor = { _, _, _, _ -> mapOf("success" to true) },
                budgetLedger = ledger,
                budgetReservation = { request(input = 100) }
            )
        } catch (e: Throwable) {
            thrown = e
        }
        assertTrue(thrown is kotlinx.coroutines.CancellationException)
        assertEquals("已发送但用量未知：保留估算", 100L, ledger.snapshot().usedTokens)
        assertEquals(0L, ledger.snapshot().reservedTokens)
    }

    @Test
    fun `model switch settles by actual model pricing without resetting prior spend`() {
        val ledger = AgentRunBudgetLedger(AgentRunBudget(maxCostUsd = 10.0))
        ledger.configureCostEstimators(
            costEstimator = { _, _ -> 0.0 },
            modelCostEstimator = { model, input, output ->
                val tokens = input + output
                when (model) {
                    "model-a" -> tokens / 100.0
                    "model-b" -> tokens / 200.0
                    else -> null
                }
            }
        )

        val first = (ledger.tryReserve(request(input = 100, model = "model-a")) as AgentBudgetDecision.Allowed).reservation
        assertEquals("1.0", first.estimatedCostUsd.toString())
        assertTrue(ledger.settle(first.requestId, inputTokens = 40, outputTokens = 20, modelName = "model-a"))

        val second = (ledger.tryReserve(request(input = 100, model = "model-b")) as AgentBudgetDecision.Allowed).reservation
        assertEquals("0.5", second.estimatedCostUsd.toString())
        assertTrue(ledger.settle(second.requestId, inputTokens = 60, outputTokens = 20, modelName = "model-b"))

        val snapshot = ledger.snapshot()
        assertEquals("切换模型后不重置旧花费，并按实际模型计价", 1.0, snapshot.usedCostUsd, 1e-9)
        assertEquals(140L, snapshot.usedTokens)
        assertFalse(snapshot.costEstimateIncomplete)
    }

    @Test
    fun `missing model price marks estimate incomplete and keeps token limit`() {
        val ledger = AgentRunBudgetLedger(AgentRunBudget(maxTokens = 80, maxCostUsd = 1.0))
        ledger.configureCostEstimators(
            costEstimator = { _, _ -> 0.0 },
            modelCostEstimator = { _, _, _ -> null }
        )
        val reservation = (ledger.tryReserve(request(input = 40, output = 20, model = "unknown")) as AgentBudgetDecision.Allowed)
            .reservation
        assertTrue(ledger.settle(reservation.requestId, inputTokens = 40, outputTokens = 20, modelName = "unknown"))
        val snapshot = ledger.snapshot()
        assertTrue("缺少价格必须明确标记估算不完整", snapshot.costEstimateIncomplete)

        val denied = ledger.tryReserve(request(input = 40, output = 20, model = "unknown")) as AgentBudgetDecision.Denied
        assertEquals("价格未知时 Token 限制仍然生效", AgentBudgetBreach.TOKENS, denied.outcome.breach)
    }

    @Test
    fun `duration accumulates monotonic wall time once and pauses when no work is active`() {
        var now = 0L
        val ledger = AgentRunBudgetLedger(
            AgentRunBudget(maxDurationMs = 100L),
            nowMs = { now }
        )

        ledger.beginWork()
        ledger.beginWork()
        now += 30
        assertEquals("父子并发不重复累计墙钟", 30L, ledger.elapsedMs())
        ledger.endWork()
        now += 50
        assertEquals("仍有后台工作租约时继续计时", 80L, ledger.elapsedMs())
        ledger.endWork()
        now += 200
        assertEquals("显式暂停/无活动任务不计时", 80L, ledger.elapsedMs())
        assertNull(ledger.checkBreach())
        ledger.beginWork()
        now += 30
        ledger.endWork()
        assertEquals("暂停后恢复仍可继续累计并保留此前预算", AgentBudgetBreach.DURATION, ledger.checkBreach())
    }

    @Test
    fun `child budget can only tighten root limits`() {
        val root = AgentRunBudget(maxTokens = 100, maxDurationMs = 0, maxCostUsd = 0.0)
        val child = AgentRunBudget(maxTokens = 500, maxDurationMs = 60_000, maxCostUsd = 0.5)
        val restricted = child.restrictTo(root)

        assertEquals(100L, restricted.maxTokens)
        assertEquals(60_000L, restricted.maxDurationMs)
        assertEquals(0.5, restricted.maxCostUsd, 0.0)
    }

    @Test
    fun `unknown budget after restart denies new reservations instead of granting fresh quota`() {
        val ledger = AgentRunBudgetLedger(AgentRunBudget(maxTokens = 100), budgetUnknown = true)
        val decision = ledger.tryReserve(request(50)) as AgentBudgetDecision.Denied
        assertEquals(AgentBudgetBreach.UNKNOWN, decision.outcome.breach)
        assertTrue(decision.outcome.budgetUnknown)
        assertEquals(AgentBudgetBreach.UNKNOWN, ledger.checkBreach())
    }

    @Test
    fun `registry reuses ledger in same process and marks restarted resume unknown`() {
        AgentRunBudgetRegistry.clearForTest()
        try {
            val budget = AgentRunBudget(maxTokens = 100)
            val started = AgentRunBudgetRegistry.start("run-a", budget)
            assertTrue(AgentRunBudgetRegistry.resume("run-a", budget) === started)

            val restarted = AgentRunBudgetRegistry.resume("run-after-restart", budget)
            assertTrue(restarted.budgetUnknown)
            val decision = restarted.tryReserve(request(10)) as AgentBudgetDecision.Denied
            assertEquals(AgentBudgetBreach.UNKNOWN, decision.outcome.breach)
        } finally {
            AgentRunBudgetRegistry.clearForTest()
        }
    }

    @Test
    fun `subagent delegation shares root ledger and cannot exceed remaining quota`() = runBlocking {
        val ledger = AgentRunBudgetLedger(AgentRunBudget(maxTokens = 100))
        val sessionId = "m1-subagent-ledger"
        SubagentTaskStore.clearSession(sessionId)
        try {
            suspend fun runOne(): SubagentRunResult {
                var modelCalls = 0
                val task = SubagentTaskStore.register(
                    sessionId = sessionId,
                    parentRunId = "root-run",
                    description = "合成子任务",
                    prompt = "合成任务",
                    depth = 1,
                    parentTaskId = null
                )
                val delegate = SubagentDelegateScope(
                    buildModelCall = {
                        { _, _ ->
                            modelCalls += 1
                            mapOf(
                                "content" to "完成",
                                "finish_reason" to "stop",
                                "usage" to mapOf("prompt_tokens" to 30, "completion_tokens" to 30)
                            )
                        }
                    },
                    toolExecutor = { _, _, _, _ -> mapOf("success" to true) },
                    budgetLedger = ledger,
                    budgetReservation = { request(input = 60) }
                )
                val result = SubagentRunner.runForeground(
                    delegate = delegate,
                    taskId = task.id,
                    description = task.description,
                    prompt = task.prompt,
                    language = "zh",
                    maxToolIterations = 2,
                    shouldStop = { false }
                )
                assertEquals("第二个子任务不应再触达模型", if (result.exitReason == AgentLoopExitReason.BUDGET_LIMIT) 0 else 1, modelCalls)
                return result
            }

            val first = runOne()
            assertEquals(AgentLoopExitReason.FINAL_RESPONSE, first.exitReason)
            assertEquals(SubagentTaskStatus.SUCCEEDED, first.status)
            assertEquals(60L, ledger.snapshot().usedTokens)

            val second = runOne()
            assertEquals(AgentLoopExitReason.BUDGET_LIMIT, second.exitReason)
            assertEquals(SubagentTaskStatus.INTERRUPTED, second.status)
            assertFalse(second.status == SubagentTaskStatus.SUCCEEDED)
            assertEquals("被预算拦截的子任务不能改变根账本用量", 60L, ledger.snapshot().usedTokens)
        } finally {
            SubagentTaskStore.clearSession(sessionId)
        }
    }
}
