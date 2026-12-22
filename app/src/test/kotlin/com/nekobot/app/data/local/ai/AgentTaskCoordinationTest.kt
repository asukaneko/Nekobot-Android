package com.nekobot.app.data.local.ai

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentTaskCoordinationTest {

    @Test
    fun sharedWritersSerializeAcrossSessionsAndStopLeavesNoWaiter() = runBlocking {
        val root = java.nio.file.Files.createTempDirectory("demo-lock").toFile()
        val shared = root.resolve("shared")
        val a = AgentWorkspacePaths(root.resolve("a"), shared)
        val b = AgentWorkspacePaths(root.resolve("b"), shared)
        val registry = AgentTaskResourceLockRegistry
        val key = setOf("file:shared://demo.txt")
        val controller = LocalGenerationController()
        val held = requireNotNull(registry.acquire("a", "owner", key, a))
        try {
            val stopped = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                registry.acquire("b", "owner", key, b, controller = controller)
            }
            assertFalse(stopped.isCompleted)
            controller.requestStop()
            assertNull(withTimeout(2000) { stopped.await() })
            val next = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                registry.acquire("b", "next", key, b)
            }
            assertFalse(next.isCompleted)
            val privateKey = setOf("file:demo.txt")
            val privateA = requireNotNull(registry.acquire("a", "writer", privateKey, a))
            try {
                val privateB = withTimeout(2000) { registry.acquire("b", "writer", privateKey, b) }
                requireNotNull(privateB).release()
            } finally { privateA.release() }
            held.release()
            requireNotNull(withTimeout(2000) { next.await() }).release()
        } finally {
            held.release()
            root.deleteRecursively()
        }
    }

    @Test
    fun synchronousDelegationAddsWaitEdgesButBackgroundDelegationDoesNot() {
        val parent = syntheticTask("parent")
        val child = syntheticTask("child").copy(parentTaskId = parent.id)
        val sibling = syntheticTask("other", dependsOn = listOf(parent.id)).copy(runInBackground = true)
        val tasks = listOf(parent, child, sibling)
        assertNotNull(AgentTaskDependencyPolicy.cyclePath(child.id, listOf(parent.id), tasks))
        assertNotNull(AgentTaskDependencyPolicy.cyclePath(child.id, listOf(sibling.id), tasks))
        assertNull(AgentTaskDependencyPolicy.cyclePath(null, listOf(parent.id), tasks))
        assertNull(AgentTaskDependencyPolicy.cyclePath(child.id, listOf(parent.id),
            listOf(parent, child.copy(runInBackground = true))))
    }

    @Test
    fun synchronousWriteRefreshesOnlyTheAffectedAncestorsAndTargets() {
        val session = "demo-chain"
        val key = "file:demo.txt"
        val original = mapOf(key to "before", "file:other.txt" to "unchanged")
        fun register(parent: SubagentTask?, background: Boolean = false) = SubagentTaskStore.register(
            session, "run", "demo", "demo", (parent?.depth ?: 0) + 1, parent?.id,
            runInBackground = background, resourceVersions = original
        )
        try {
            val outer = register(null)
            val parent = register(outer, background = true)
            val child = register(parent)
            val leaf = register(child)
            val generations = SubagentTaskStore.synchronousOwnerGenerations(leaf)
            SubagentTaskStore.checkpointWrites(leaf.id, leaf.executionGeneration, mapOf(key to "after"), generations)
            for (task in listOf(leaf, child, parent)) {
                assertEquals(original + (key to "after"), SubagentTaskStore.get(task.id)?.resourceVersions)
            }
            assertEquals(original, SubagentTaskStore.get(outer.id)?.resourceVersions)
            SubagentTaskStore.interruptIfActive(parent.id, "pause")
            val resumed = requireNotNull(SubagentTaskStore.beginResume(parent.id))
            SubagentTaskStore.checkpointWrites(leaf.id, leaf.executionGeneration, mapOf(key to "late"), generations)
            assertEquals("after", SubagentTaskStore.get(resumed.id)?.resourceVersions?.get(key))
        } finally { SubagentTaskStore.clearSession(session) }
    }

    @Test
    fun malformedCountsAndEscapingPathsDoNotWeakenTheContract() {
        for (count in listOf("-1", "x", "2147483648", "")) {
            val parsed = SubagentDelegationParser.parse(mapOf("acceptance" to listOf(
                mapOf("path" to "demo.json", "kind" to "records", "value" to count))))
            assertTrue(parsed is SubagentDelegationParseResult.Invalid)
        }
        assertNull(AgentTaskCoordination.normalizeDeclaredTarget("../demo.txt"))
        assertNull(AgentTaskCoordination.normalizeDeclaredTarget("shared://../demo.txt"))
        for (name in listOf("./demo.txt", "a/../demo.txt", "/workspace/demo.txt", "file:demo.txt")) {
            assertEquals("file:demo.txt", AgentTaskCoordination.normalizeDeclaredTarget(name))
        }
    }

    @Test
    fun scopeChecksTheOutputThatTheExecutorWillActuallyWrite() {
        val root = java.nio.file.Files.createTempDirectory("demo-output").toFile()
        try {
            val paths = AgentWorkspacePaths(root, null)
            val task = syntheticTask("demo", writeTargets = listOf("file:out.txt"))
            fun denied(tool: String, args: Map<String, Any>) =
                AgentTaskCoordination.writeDeniedReason(task, tool, args, paths)
            assertNull(denied("workspace_extract_epub", mapOf("path" to "in.epub", "output_path" to "out.txt")))
            assertNotNull(denied("workspace_extract_epub", mapOf("path" to "in.epub", "output_path" to "other.txt")))
            assertNull(denied("workspace_extract_epub", mapOf("path" to "out.epub")))
            assertNull(denied("file_write", mapOf("filename" to "out.txt")))
            assertNotNull(denied("download_file", mapOf("path" to "out.txt", "save_path" to "other.txt")))
        } finally { root.deleteRecursively() }
    }

    @Test
    fun asynchronousChildrenCannotReenterAncestorLocks() {
        val parent = syntheticTask("parent")
        val child = syntheticTask("child").copy(parentTaskId = parent.id, runInBackground = false)
        val lookup = listOf(parent, child).associateBy { it.id }
        assertEquals(setOf(parent.id), AgentTaskCoordination.synchronousAncestors(child, lookup::get))
        assertTrue(AgentTaskCoordination.synchronousAncestors(child.copy(runInBackground = true), lookup::get).isEmpty())
    }

    @Test
    fun sameSizeBinaryAndLargeFileChangesRequireReview() {
        val root = java.nio.file.Files.createTempDirectory("demo-version").toFile()
        try {
            val environment = WorkspaceTaskVerificationEnvironment(root)
            val file = root.resolve("demo.bin")
            for (size in listOf(10, 2 * 1024 * 1024 + 4)) {
                val data = ByteArray(size) { 0x80.toByte() }
                file.writeBytes(data)
                val version = AgentTaskCoordination.versionOf(file.name, environment)
                data[data.lastIndex] = 0x81.toByte()
                file.writeBytes(data)
                assertFalse(version == AgentTaskCoordination.versionOf(file.name, environment))
            }
        } finally { root.deleteRecursively() }
    }

    @Test
    fun ownSuccessfulWriteUpdatesResumeVersionButDoesNotHideExternalChanges() {
        val environment = MemoryFiles()
        val session = "demo-checkpoint"
        val targets = listOf("file:demo.txt")
        try {
            val task = SubagentTaskStore.register(session, "run", "demo", "demo", 2, null,
                metadata = SubagentDelegationMetadata(writeTargets = targets),
                resourceVersions = AgentTaskCoordination.captureVersions(targets, environment))
            environment.files["demo.txt"] = "first"
            SubagentTaskStore.checkpointWrites(task.id, task.executionGeneration,
                AgentTaskCoordination.captureVersions(targets, environment))
            SubagentTaskStore.interruptIfActive(task.id, "pause")
            val resumed = requireNotNull(SubagentTaskStore.beginResume(task.id))
            assertTrue(AgentTaskCoordination.versionConflicts(resumed.resourceVersions, environment).isEmpty())
            environment.files["demo.txt"] = "second"
            SubagentTaskStore.checkpointWrites(task.id, task.executionGeneration,
                AgentTaskCoordination.captureVersions(targets, environment))
            assertEquals(targets, AgentTaskCoordination.versionConflicts(
                requireNotNull(SubagentTaskStore.get(task.id)).resourceVersions, environment))
        } finally { SubagentTaskStore.clearSession(session) }
    }

    private class MemoryFiles(var files: MutableMap<String, String> = mutableMapOf()) :
        TaskVerificationEnvironment {
        override fun read(path: String): TaskFileObservation {
            val content = files[sanitizeTaskPath(path)]
                ?: return TaskFileObservation(false, false, failure = "missing")
            return TaskFileObservation(
                exists = true,
                readable = true,
                text = content,
                sizeBytes = content.toByteArray(Charsets.UTF_8).size.toLong()
            )
        }
    }

    private fun register(
        session: String,
        metadata: SubagentDelegationMetadata = SubagentDelegationMetadata(),
        background: Boolean = false
    ): SubagentTask = SubagentTaskStore.register(
        sessionId = session,
        parentRunId = "root-demo",
        description = "合成子任务",
        prompt = "合成任务说明",
        depth = 2,
        parentTaskId = null,
        runInBackground = background,
        metadata = metadata
    )

    @Test
    fun `delegation metadata builds deterministic acceptance and rejects unsafe scopes`() {
        val parsed = SubagentDelegationParser.parse(
            mapOf(
                "depends_on" to listOf("task-a"),
                "write_targets" to listOf("file:report.json", "device:foreground"),
                "expected_artifacts" to listOf("report.json"),
                "acceptance" to listOf(
                    mapOf("kind" to "file_contains", "path" to "report.json", "value" to "ok"),
                    mapOf("kind" to "file_size", "path" to "report.json", "value" to "12")
                )
            ),
            now = 100L
        )
        val metadata = (parsed as SubagentDelegationParseResult.Valid).metadata
        assertEquals(listOf("task-a"), metadata.dependsOn)
        assertEquals(listOf("file:report.json", "device:foreground"), metadata.writeTargets)
        val kinds = metadata.contract!!.conditions.map { it.verification }
        assertTrue(kinds.contains(TaskVerificationKinds.FILE_JSON))
        assertTrue(kinds.contains(TaskVerificationKinds.FILE_CONTAINS))
        assertTrue(kinds.contains(TaskVerificationKinds.FILE_SIZE))
        assertTrue(metadata.contract!!.toJson().contains("report.json"))

        assertTrue(
            SubagentDelegationParser.parse(
                mapOf("read_only" to true, "write_targets" to listOf("file:report.json"))
            ) is SubagentDelegationParseResult.Invalid
        )
        assertTrue(
            SubagentDelegationParser.parse(
                mapOf("acceptance" to listOf(mapOf("kind" to "unknown", "path" to "demo.txt")))
            ) is SubagentDelegationParseResult.Invalid
        )
        assertTrue(
            SubagentDelegationParser.parse(mapOf("write_targets" to listOf("secret:value"))) is
                SubagentDelegationParseResult.Invalid
        )
    }

    @Test
    fun `dependency inspection waits for active prerequisites and blocks failed ones`() = runBlocking {
        val session = "coordination-deps"
        try {
            val first = register(session)
            val second = register(
                session,
                SubagentDelegationMetadata(dependsOn = listOf(first.id))
            )
            SubagentTaskStore.listForSession(session).first { it.id == second.id }
            val waiting = AgentTaskDependencyPolicy.inspect(second, SubagentTaskStore.listForSession(session))
            assertEquals(listOf(first.id), waiting.waiting)
            assertFalse(waiting.ready)

            SubagentTaskStore.update(first.id, status = SubagentTaskStatus.SUCCEEDED)
            val ready = AgentTaskDependencyPolicy.inspect(second, SubagentTaskStore.listForSession(session))
            assertTrue(ready.ready)

            SubagentTaskStore.update(first.id, status = SubagentTaskStatus.FAILED)
            val blocked = AgentTaskDependencyPolicy.inspect(second, SubagentTaskStore.listForSession(session))
            assertEquals(listOf(first.id), blocked.failed)
            assertFalse(blocked.ready)
        } finally {
            SubagentTaskStore.clearSession(session)
        }
    }

    @Test
    fun `dependency graph rejects cycles and reports missing tasks`() {
        val existing = listOf(
            syntheticTask("task-b", dependsOn = listOf("task-c")),
            syntheticTask("task-c", dependsOn = listOf("task-a"))
        )
        val cycle = AgentTaskDependencyPolicy.cyclePath(
            candidateTaskId = "task-a",
            dependencies = listOf("task-b"),
            tasks = existing
        )
        assertNotNull(cycle)
        assertTrue(cycle!!.first() == "task-a" && cycle.last() == "task-a")
        assertEquals(
            listOf("missing-task"),
            AgentTaskDependencyPolicy.missingOrForeign(
                listOf("missing-task"),
                existing
            )
        )
        assertNull(
            AgentTaskDependencyPolicy.cyclePath(
                candidateTaskId = "task-new",
                dependencies = listOf("task-b"),
                tasks = existing
            )
        )
    }

    @Test
    fun `readers do not lock and independent writers can hold different resources`() = runBlocking(Dispatchers.Unconfined) {
        val reader = syntheticTask("reader", readOnly = true)
        assertEquals(emptySet<String>(), AgentTaskCoordination.lockKeysFor(reader))

        val locks = AgentTaskResourceLocks()
        val first = locks.acquire("first", setOf("file:a.txt"))
        val acquired = CompletableDeferred<String>()
        val job = launch {
            val second = locks.acquire("second", setOf("file:b.txt"))
            acquired.complete("second")
            second.release()
        }
        yield()
        assertEquals("second", acquired.await())
        job.join()
        first.release()
    }

    @Test
    fun `same resource and wildcard writers wait for release`() = runBlocking(Dispatchers.Unconfined) {
        val locks = AgentTaskResourceLocks()
        val first = locks.acquire("first", setOf("file:a.txt"))
        val sameReady = CompletableDeferred<Unit>()
        val sameJob = launch {
            val permit = locks.acquire("same", setOf("file:a.txt"))
            sameReady.complete(Unit)
            permit.release()
        }
        yield()
        assertFalse("同资源写入必须串行", sameReady.isCompleted)
        first.release()
        yield()
        assertTrue(sameReady.isCompleted)
        sameJob.join()

        val concrete = locks.acquire("concrete", setOf("file:a.txt"))
        val globalReady = CompletableDeferred<Unit>()
        val globalJob = launch {
            val permit = locks.acquire("global", setOf(AgentTaskCoordination.GLOBAL_RESOURCE))
            globalReady.complete(Unit)
            permit.release()
        }
        yield()
        assertFalse("未知写范围必须等待当前写锁", globalReady.isCompleted)
        concrete.release()
        yield()
        assertTrue(globalReady.isCompleted)
        globalJob.join()
    }

    @Test
    fun `descendant task reenters parent lock and keeps it after parent release`() = runBlocking(Dispatchers.Unconfined) {
        val locks = AgentTaskResourceLocks()
        val parent = locks.acquire("parent", setOf("file:a.txt"))
        val childPermit = CompletableDeferred<AgentTaskResourceLocks.Permit>()
        val childJob = launch {
            childPermit.complete(
                locks.acquire("child", setOf("file:a.txt"), ancestors = setOf("parent"))
            )
        }
        yield()
        assertTrue("子任务重入父任务已持有的资源不应互相等待", childPermit.isCompleted)
        childJob.join()
        val child = childPermit.await()

        parent.release()
        val otherReady = CompletableDeferred<Unit>()
        val otherJob = launch {
            val permit = locks.acquire("other", setOf("file:a.txt"))
            otherReady.complete(Unit)
            permit.release()
        }
        yield()
        assertFalse("父任务结束后子任务仍持有资源锁", otherReady.isCompleted)
        child.release()
        yield()
        assertTrue(otherReady.isCompleted)
        otherJob.join()
    }

    @Test
    fun `resource versions detect concurrent replacement and unrelated files stay valid`() {
        val environment = MemoryFiles(mutableMapOf("a.txt" to "old", "b.txt" to "same"))
        val snapshots = AgentTaskCoordination.captureVersions(
            listOf("file:a.txt", "file:b.txt"),
            environment
        )
        environment.files["a.txt"] = "new"
        assertEquals(
            listOf("file:a.txt"),
            AgentTaskCoordination.versionConflicts(snapshots, environment)
        )
        environment.files.remove("a.txt")
        assertEquals(
            listOf("file:a.txt"),
            AgentTaskCoordination.versionConflicts(snapshots, environment)
        )
    }

    @Test
    fun `write allow list rejects read only and undeclared resources`() = runBlocking {
        val session = "coordination-write"
        try {
            val readOnly = register(
                session,
                SubagentDelegationMetadata(readOnly = true)
            )
            assertNotNull(
                AgentTaskCoordination.writeDeniedReason(
                    readOnly,
                    "file_write",
                    mapOf("path" to "demo.txt")
                )
            )
            assertNull(
                AgentTaskCoordination.writeDeniedReason(
                    readOnly,
                    "file_read",
                    mapOf("path" to "demo.txt")
                )
            )

            val scoped = register(
                session,
                SubagentDelegationMetadata(writeTargets = listOf("file:demo.txt"))
            )
            assertNull(
                AgentTaskCoordination.writeDeniedReason(
                    scoped,
                    "file_write",
                    mapOf("path" to "demo.txt")
                )
            )
            assertNotNull(
                AgentTaskCoordination.writeDeniedReason(
                    scoped,
                    "file_write",
                    mapOf("path" to "other.txt")
                )
            )
            assertNotNull(
                AgentTaskCoordination.writeDeniedReason(
                    scoped,
                    "exec_command",
                    mapOf("command" to "合成命令")
                )
            )
            assertNull(
                "子任务委派由子任务自己校验范围，不当作父任务直接写资源",
                AgentTaskCoordination.writeDeniedReason(
                    scoped,
                    "subagent",
                    mapOf("description" to "合成子任务", "prompt" to "合成说明")
                )
            )
            assertNull(
                AgentTaskCoordination.writeDeniedReason(
                    scoped,
                    "todo_write",
                    mapOf("todos" to listOf(mapOf("content" to "合成步骤")))
                )
            )
        } finally {
            SubagentTaskStore.clearSession(session)
        }
    }

    @Test
    fun `child delegation inherits or narrows parent write scope`() {
        val parent = syntheticTask(
            "parent-scope",
            writeTargets = listOf("file:demo.txt", "device:foreground")
        )
        val inherited = AgentTaskCoordination.constrainChildDelegation(
            parent,
            SubagentDelegationMetadata()
        ) as SubagentDelegationParseResult.Valid
        assertEquals(
            setOf("file:demo.txt", "device:foreground"),
            inherited.metadata.writeTargets.toSet()
        )

        val narrowed = AgentTaskCoordination.constrainChildDelegation(
            parent,
            SubagentDelegationMetadata(writeTargets = listOf("file:demo.txt"))
        ) as SubagentDelegationParseResult.Valid
        assertEquals(listOf("file:demo.txt"), narrowed.metadata.writeTargets)

        assertTrue(
            AgentTaskCoordination.constrainChildDelegation(
                parent,
                SubagentDelegationMetadata(writeTargets = listOf("file:other.txt"))
            ) is SubagentDelegationParseResult.Invalid
        )
        assertTrue(
            AgentTaskCoordination.constrainChildDelegation(
                parent,
                SubagentDelegationMetadata(writeTargets = listOf("*"))
            ) is SubagentDelegationParseResult.Invalid
        )
        assertTrue(
            AgentTaskCoordination.constrainChildDelegation(
                syntheticTask("readonly-parent", readOnly = true),
                SubagentDelegationMetadata()
            ) is SubagentDelegationParseResult.Invalid
        )
    }

    @Test
    fun `read only failures may retry once unless operations are unresolved`() {
        val task = syntheticTask("read-only", readOnly = true)
        val failed = SubagentRunResult(
            content = "",
            status = SubagentTaskStatus.FAILED,
            exitReason = AgentLoopExitReason.ERROR,
            retryable = true
        )
        assertTrue(AgentTaskCoordination.canAutoRetry(task, failed, emptyList()))
        assertFalse(AgentTaskCoordination.canAutoRetry(task, failed, listOf("op-1")))
        assertFalse(
            AgentTaskCoordination.canAutoRetry(
                task.copy(autoRetryCount = 1),
                failed,
                emptyList()
            )
        )
        assertFalse(
            AgentTaskCoordination.canAutoRetry(
                task.copy(readOnly = false),
                failed,
                emptyList()
            )
        )
        assertFalse(
            AgentTaskCoordination.canAutoRetry(
                task,
                failed.copy(retryable = false),
                emptyList()
            )
        )
    }

    @Test
    fun `task store persists structured result and retry keeps repair budget`() {
        val session = "coordination-store"
        try {
            val task = register(
                session,
                SubagentDelegationMetadata(
                    readOnly = true,
                    dependsOn = emptyList()
                )
            )
            assertTrue(SubagentTaskStore.tryConsumeRepair(task.id, task.executionGeneration, 2))
            val failedCondition = TaskCondition(
                id = "c1",
                goalRevision = 1,
                source = TaskConditionSources.DELEGATED_TASK,
                verification = TaskVerificationKinds.FILE_JSON,
                summary = "report.json",
                parameters = mapOf("path" to "report.json"),
                status = TaskConditionStatuses.FAIL
            )
            val verdict = TaskVerdict(
                status = TaskVerdictStatuses.FAILED,
                contract = TaskContract(goalRevision = 1, conditions = listOf(failedCondition)),
                failedConditionIds = listOf("c1")
            )
            val failure = SubagentRunResult(
                content = "",
                error = "synthetic failure",
                status = SubagentTaskStatus.FAILED,
                exitReason = AgentLoopExitReason.ERROR,
                verdict = verdict,
                evidenceRefs = listOf("tool:file_write#demo"),
                changedResources = listOf("file:report.json"),
                remainingIssues = listOf("operation_unresolved:op-demo"),
                retryable = true
            )
            val recorded = SubagentTaskStore.recordRunResult(
                task.id,
                task.executionGeneration,
                failure,
                toolCallsTotal = 1
            )
            assertNotNull(recorded)
            assertEquals(TaskVerdictStatuses.FAILED, recorded!!.verdictStatus)
            assertTrue(recorded.needsReview)
            assertTrue(recorded.partial)
            assertTrue(recorded.unmetConditions.single().startsWith("file_json|report.json|"))

            val retried = SubagentTaskStore.beginAutoRetry(task.id, task.executionGeneration)
            assertNotNull(retried)
            assertEquals(task.executionGeneration + 1, retried!!.executionGeneration)
            assertEquals(1, retried.autoRetryCount)
            assertEquals(1, retried.repairAttempts)
            assertEquals(SubagentTaskStatus.RUNNING, retried.status)
            assertTrue(retried.remainingIssues.isEmpty())
            assertNull(
                SubagentTaskStore.recordRunResult(
                    task.id,
                    task.executionGeneration,
                    failure,
                    toolCallsTotal = 1
                )
            )
            assertNull(SubagentTaskStore.beginAutoRetry(task.id, retried.executionGeneration))
        } finally {
            SubagentTaskStore.clearSession(session)
        }
    }

    private fun syntheticTask(
        id: String,
        readOnly: Boolean = false,
        writeTargets: List<String> = emptyList(),
        dependsOn: List<String> = emptyList(),
        autoRetryCount: Int = 0
    ): SubagentTask = SubagentTask(
        id = id,
        sessionId = "coordination-demo",
        parentRunId = "root-demo",
        description = "合成任务",
        prompt = "合成说明",
        depth = 2,
        parentTaskId = null,
        status = SubagentTaskStatus.RUNNING,
        readOnly = readOnly,
        writeTargets = writeTargets,
        dependsOn = dependsOn,
        autoRetryCount = autoRetryCount
    )
}
