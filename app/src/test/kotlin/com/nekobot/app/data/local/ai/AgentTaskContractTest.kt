package com.nekobot.app.data.local.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentTaskContractTest {

    @Test
    fun requestsRespectIntentAndDistinguishInputFromOutput() {
        for (request in listOf("Explain how to create demo.json", "Do not create demo.json",
            "如何创建 demo.json？", "不要生成 demo.json", "Never write demo.json")) {
            assertTrue(request, TaskContractBuilder.build(request, 1, 1).conditions.isEmpty())
        }
        val contract = TaskContractBuilder.build("Read input.json and create /workspace/out.json with 3 records", 1, 1)
        assertEquals(setOf("out.json"), contract.conditions.map { it.parameters["path"] }.toSet())
        assertEquals("3", contract.conditions.single { it.verification == TaskVerificationKinds.JSON_RECORDS }
            .parameters["expectedCount"])
    }

    @Test
    fun fileBeforeActionKeepsOnlyTheExplicitDeliverable() {
        val request = "读取 input.json，把 report.json 更新为三条记录，每条都有非空编号。"
        val contract = TaskContractBuilder.build(request, 1, 1)
        assertEquals(setOf("report.json"), contract.conditions.map { it.parameters["path"] }.toSet())
        val records = contract.conditions.single { it.verification == TaskVerificationKinds.JSON_RECORDS }
        assertEquals("3", records.parameters["expectedCount"])
        assertEquals("true", records.parameters["requireNonBlankId"])
        assertTrue(TaskContractBuilder.build("请解释如何把 demo.json 修改为数组", 1, 1).conditions.isEmpty())
    }

    @Test
    fun negativeCancellationKeepsExistingGoal() {
        val acceptance = controller(MemoryVerificationEnvironment())
        acceptance.ensureContract("创建 demo.txt")
        for (request in listOf(
            "不要取消文件任务，继续", "别改成其他目标", "Do not cancel the task",
            "请不要直接取消之前的任务", "不要继续检查也别取消文件任务", "解释如何取消任务",
            "不要继续了请勿取消任务", "不要申请取消任务", "不要为了取消任务而重启"
        )) {
            acceptance.reviseGoal(request)
            assertTrue(acceptance.hasConditions())
            assertFalse(acceptance.evaluate().completed)
        }
        acceptance.reviseGoal("取消文件任务，只回答问题")
        assertFalse(acceptance.hasConditions())
    }

    @Test
    fun negatingAnEarlierActionDoesNotBlockExplicitCancellation() {
        for (request in listOf(
            "不要继续检查了请取消之前的任务", "不要继续检查了，请取消之前的任务",
            "别继续了取消文件任务", "不要再检查请直接取消任务", "Do not continue please cancel the previous task"
        )) {
            val acceptance = controller(MemoryVerificationEnvironment())
            acceptance.ensureContract("创建 demo.txt")
            acceptance.reviseGoal(request)
            assertFalse(request, acceptance.hasConditions())
            assertTrue(request, acceptance.evaluate().completed)
        }
    }

    @Test
    fun appendPreservesDeliverablesAndCancellationClearsThem() {
        val acceptance = controller(MemoryVerificationEnvironment())
        acceptance.ensureContract("创建 a.txt")
        acceptance.reviseGoal("另外创建 b.txt")
        assertEquals(setOf("a.txt", "b.txt"), acceptance.currentContract()!!.conditions.map { it.parameters["path"] }.toSet())
        assertFalse(acceptance.evaluate().completed)
        acceptance.reviseGoal("取消文件任务，只回答问题")
        assertTrue(acceptance.evaluate().completed)
        assertFalse(acceptance.hasConditions())
    }

    @Test
    fun rejectedSaveCannotPublishPassedVerdict() {
        val initial = TaskContractBuilder.build("创建 demo.txt", 1, 1)
        val store = object : AgentTaskContractStore {
            override fun load(rootRunId: String) = StoredTaskContract(initial)
            override fun save(rootRunId: String, generation: Int, contract: TaskContract) = false
            override fun tryConsumeRepair(rootRunId: String, generation: Int, maxRepairs: Int, now: Long) = false
        }
        val acceptance = AgentTaskAcceptanceController(AgentTaskScope("demo", "run", "run", 1),
            MemoryVerificationEnvironment(mutableMapOf("demo.txt" to "demo")), store)
        assertTrue(runCatching { acceptance.evaluate() }.isFailure)
        assertEquals(null, acceptance.lastVerdict())
        assertEquals(initial, acceptance.currentContract())
    }

    private class MemoryVerificationEnvironment(
        var files: MutableMap<String, String> = mutableMapOf(),
        var state: String? = null
    ) : TaskVerificationEnvironment {
        override fun read(path: String): TaskFileObservation {
            val normalized = sanitizeTaskPath(path)
            val content = files[normalized]
            if (content == null) return TaskFileObservation(false, false, failure = "文件不存在")
            return TaskFileObservation(
                exists = true,
                readable = true,
                text = content,
                sizeBytes = content.toByteArray(Charsets.UTF_8).size.toLong()
            )
        }

        override fun state(key: String): String? = state
    }

    private fun controller(
        environment: MemoryVerificationEnvironment,
        operationController: AgentOperationController? = null
    ) = AgentTaskAcceptanceController(
        scope = AgentTaskScope("session-demo", "root-demo", "root-demo", 1),
        environment = environment,
        operationController = operationController,
        nowMs = { 100L }
    )

    @Test
    fun `explicit file requirements become verifiable conditions without adding read-only work`() {
        val contract = TaskContractBuilder.build(
            "合成任务：生成 report.json，包含三条记录，每条都有非空编号。",
            goalRevision = 2,
            now = 100L
        )
        assertEquals(2, contract.goalRevision)
        val kinds = contract.conditions.map { it.verification }
        assertTrue(kinds.contains(TaskVerificationKinds.FILE_READABLE))
        assertTrue(kinds.contains(TaskVerificationKinds.FILE_JSON))
        val records = contract.conditions.single { it.verification == TaskVerificationKinds.JSON_RECORDS }
        assertEquals("report.json", records.parameters["path"])
        assertEquals("3", records.parameters["expectedCount"])
        assertEquals("true", records.parameters["requireNonBlankId"])

        val readOnly = TaskContractBuilder.build("合成任务：读取 demo-input.txt 并解释。", 0, 100L)
        assertTrue("只读问答不生成验收条件", readOnly.conditions.isEmpty())
    }

    @Test
    fun `valid report passes and corrupted or incomplete output fails`() {
        val valid = """{"records":[{"id":"r1"},{"id":"r2"},{"id":"r3"}]}"""
        val environment = MemoryVerificationEnvironment(mutableMapOf("report.json" to valid))
        val acceptance = controller(environment)
        acceptance.ensureContract("合成任务：生成 report.json，包含三条记录，每条都有非空编号。")
        val passed = acceptance.evaluate()
        assertTrue(passed.completed)
        assertEquals(TaskVerdictStatuses.PASSED, passed.status)

        environment.files["report.json"] = """{"records":[{"id":"r1"},{"id":"r2"}]}"""
        val incomplete = acceptance.evaluate()
        assertFalse(incomplete.completed)
        assertEquals(TaskVerdictStatuses.FAILED, incomplete.status)
        assertTrue(incomplete.failedConditionIds.isNotEmpty())
        assertTrue(incomplete.contract.conditions.any {
            it.verification == TaskVerificationKinds.JSON_RECORDS &&
                it.observed?.contains("记录数 2") == true
        })

        environment.files["report.json"] = """{"records":[{"id":"r1"},{"id":"r2"}"""
        val corrupted = acceptance.evaluate()
        assertFalse(corrupted.completed)
        assertTrue(corrupted.contract.conditions.any {
            it.verification == TaskVerificationKinds.FILE_JSON &&
                it.status == TaskConditionStatuses.FAIL
        })
    }

    @Test
    fun `blank record ids fail even when record count matches`() {
        val environment = MemoryVerificationEnvironment(
            mutableMapOf("report.json" to """{"records":[{"id":"r1"},{"id":""},{"id":"r3"}]}""")
        )
        val acceptance = controller(environment)
        acceptance.ensureContract("合成任务：生成 report.json，包含三条记录，每条都有非空编号。")
        val verdict = acceptance.evaluate()
        assertFalse(verdict.completed)
        assertTrue(verdict.contract.conditions.any {
            it.verification == TaskVerificationKinds.JSON_RECORDS &&
                it.observed?.contains("编号") == true
        })
    }

    @Test
    fun `content containment condition checks text without treating hash as substring`() {
        val environment = MemoryVerificationEnvironment(
            mutableMapOf("report.txt" to "prefix-expected-value-suffix")
        )
        val verifier = TaskConditionVerifier(environment, nowMs = { 100L })
        val base = TaskCondition(
            id = "contains-demo",
            goalRevision = 1,
            source = TaskConditionSources.DELEGATED_TASK,
            verification = TaskVerificationKinds.FILE_CONTAINS,
            summary = "report.txt",
            parameters = mapOf(
                "path" to "report.txt",
                "expectedText" to "expected-value"
            )
        )
        val passed = verifier.verify(base)
        assertEquals(TaskConditionStatuses.PASS, passed.status)
        assertTrue(passed.evidenceRefs.single().startsWith("file:report.txt#sha256:"))

        val failed = verifier.verify(
            base.copy(parameters = base.parameters + ("expectedText" to "missing-value"))
        )
        assertEquals(TaskConditionStatuses.FAIL, failed.status)
    }

    @Test
    fun `write observation replaces stale digest conditions for the same target`() {
        val environment = MemoryVerificationEnvironment()
        val acceptance = controller(environment)
        acceptance.ensureContract("合成任务：生成 report.json，包含三条记录，每条都有非空编号。")
        val first = """{"records":[{"id":"r1"},{"id":"r2"},{"id":"r3"}]}"""
        val second = """{"records":[{"id":"r4"},{"id":"r5"},{"id":"r6"}]}"""
        environment.files["report.json"] = first
        acceptance.observeToolResult(
            mapOf(
                "name" to "file_write",
                "arguments" to mapOf("path" to "report.json", "content" to first)
            ),
            mapOf("success" to true, "path" to "report.json", "size" to first.toByteArray().size)
        )
        assertTrue(acceptance.evaluate().completed)

        environment.files["report.json"] = second
        acceptance.observeToolResult(
            mapOf(
                "name" to "file_write",
                "arguments" to mapOf("path" to "report.json", "content" to second)
            ),
            mapOf("success" to true, "path" to "report.json", "size" to second.toByteArray().size)
        )
        val current = acceptance.currentContract().orEmptyContract()
        val digests = current.conditions.filter {
            it.verification == TaskVerificationKinds.FILE_CONTENT_DIGEST
        }
        assertEquals("同一目标只保留最新一次写入的预期摘要", 1, digests.size)
        assertEquals(sha256Hex(second), digests.single().parameters["expectedSha256"])
        assertTrue(acceptance.evaluate().completed)
    }

    @Test
    fun `unresolved write operation blocks completion even without explicit conditions`() {
        val journal = InMemoryAgentOperationJournal()
        val operations = AgentOperationController(
            scope = AgentOperationScope("session-demo", "root-demo", "root-demo", 1),
            journal = journal,
            nowMs = { 100L },
            idGenerator = { "operation-demo" }
        )
        operations.prepare(
            mapOf(
                "name" to "file_write",
                "arguments" to mapOf("path" to "demo.txt", "content" to "合成内容")
            ),
            0
        )
        val acceptance = controller(MemoryVerificationEnvironment(), operations)
        acceptance.ensureContract("合成任务：继续。")
        val verdict = acceptance.evaluate()
        assertFalse(verdict.completed)
        assertEquals(TaskVerdictStatuses.BLOCKED, verdict.status)
        assertEquals(listOf("operation-demo"), verdict.unresolvedOperationIds)
    }

    @Test
    fun `repair attempts are limited and reset by a new goal revision`() {
        val environment = MemoryVerificationEnvironment()
        val acceptance = controller(environment)
        acceptance.ensureContract("合成任务：生成 report.json，包含三条记录，每条都有非空编号。")
        assertTrue(acceptance.tryConsumeRepairRound())
        assertTrue(acceptance.tryConsumeRepairRound())
        assertFalse("默认每个根任务最多两轮自动修复", acceptance.tryConsumeRepairRound())

        val revised = acceptance.reviseGoal("合成任务：生成 other.json。", goalRevision = 1)
        assertEquals(1, revised.goalRevision)
        assertEquals(TaskConditionStatuses.PENDING, revised.conditions.first().status)
        assertFalse("同一根任务的修复次数不因目标修订而清零", acceptance.tryConsumeRepairRound())
    }

    @Test
    fun `progress monitor escalates across windows and resets on real progress`() {
        val monitor = ProgressMonitor(windowSize = 3)
        repeat(2) { assertEquals(ProgressAction.NONE, monitor.observe(TaskProgressSnapshot(it))) }
        assertEquals(ProgressAction.SUGGEST_STRATEGY, monitor.observe(TaskProgressSnapshot(2)))
        repeat(2) { assertEquals(ProgressAction.NONE, monitor.observe(TaskProgressSnapshot(3 + it))) }
        assertEquals(ProgressAction.REBUILD_CONTEXT, monitor.observe(TaskProgressSnapshot(5)))
        repeat(2) { assertEquals(ProgressAction.NONE, monitor.observe(TaskProgressSnapshot(6 + it))) }
        assertEquals(ProgressAction.PAUSE, monitor.observe(TaskProgressSnapshot(8)))

        monitor.reset()
        repeat(5) { monitor.observe(TaskProgressSnapshot(it, newPassedConditions = 1)) }
        assertEquals(ProgressAction.NONE, monitor.observe(TaskProgressSnapshot(99, newEvidenceRefs = 1)))
    }

    @Test
    fun `progress monitor does not treat pagination background work or waiting as stall`() {
        val monitor = ProgressMonitor(windowSize = 2)
        repeat(10) { index ->
            assertEquals(
                ProgressAction.NONE,
                monitor.observe(
                    TaskProgressSnapshot(
                        iteration = index,
                        waitingForUser = index % 4 == 0,
                        awaitingBackgroundTask = index % 4 == 1,
                        longRunningOperation = index % 4 == 2,
                        paginationProgress = index % 4 == 3
                    )
                )
            )
        }
    }

    @Test
    fun `contract rounds trip through json without content`() {
        val contract = TaskContractBuilder.build(
            "合成任务：生成 report.json，包含三条记录。",
            0,
            100L
        )
        val restored = TaskContract.fromJson(contract.toJson())
        assertNotNull(restored)
        assertEquals(contract, restored)
        assertFalse(contract.toJson().contains("合成任务"))
        assertTrue(contract.toJson().contains("report.json"))
    }

    @Test
    fun `alternating read write request has acceptance conditions and monitor eventually pauses`() {
        val environment = MemoryVerificationEnvironment(mutableMapOf("demo-input.txt" to "合成输入内容"))
        val acceptance = controller(environment)
        acceptance.ensureContract("合成任务：交替读取并写入 demo-input.txt，直到满足要求。")
        assertTrue("读写请求应生成目标文件条件", acceptance.hasConditions())
        val monitor = ProgressMonitor(windowSize = 6)
        var action = ProgressAction.NONE
        for (iteration in 0 until 20) {
            action = monitor.observe(acceptance.progressSnapshot(iteration))
            if (action == ProgressAction.PAUSE) break
        }
        assertEquals(ProgressAction.PAUSE, action)
    }

    private fun TaskContract?.orEmptyContract(): TaskContract =
        this ?: TaskContract(goalRevision = 0, conditions = emptyList(), createdAt = 100L, updatedAt = 100L)
}
