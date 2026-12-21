package com.nekobot.app.data.local

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nekobot.app.data.local.db.LocalMessageEntity
import com.nekobot.app.data.local.db.LocalSessionEntity
import com.nekobot.app.data.local.db.NekobotDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class PortableDataArchiveManagerTest {
    @Test fun relationshipTextHistoryAndLegacyValuesSurvivePortableRestore() = runBlocking {
        var db = NekobotDatabase.get(context, com.nekobot.app.ServiceContainer.prefs.activeDbName)
        val stamp = "2026-10-11T02:00:00Z"
        val characterId = "$mergeSessionId-character"
        db.characterDao().upsert(com.nekobot.app.data.local.db.LocalCharacterEntity(characterId, "Synthetic relationship fixture", createdAt = stamp, updatedAt = stamp))
        db.sessionDao().upsert(LocalSessionEntity(mergeSessionId, "文字关系备份", characterId = characterId, companionMode = true,
            sessionMode = "agent", inheritCharacter = true, longConversationEnabled = true, createdAt = stamp, updatedAt = stamp))
        val words = "{\"description\":\"愿意分享日常，但对承诺仍有保留\"}"
        val oldWords = "{\"origin\":\"旧版记录\"}"
        val state = com.nekobot.app.data.local.db.CompanionRelationshipEntity(mergeSessionId, characterId, version = 20,
            baselineJson = "{\"trust\":50}", moodIntensity = 0.35f, narrativeJson = words, legacySnapshotJson = oldWords)
        db.companionRelationshipDao().save(state)
        val event = com.nekobot.app.data.local.db.CompanionRelationshipEventEntity("$mergeSessionId-event", mergeSessionId, "promise", 20,
            "兑现约定", "按时完成", "reliability", "{}", "[]", 1, impactsJson = "{\"trust\":\"增加了可靠性\"}")
        db.companionRelationshipDao().append(listOf(event))
        val assessment = com.nekobot.app.data.local.db.CompanionRelationshipAssessmentEntity("$mergeSessionId-assessment", mergeSessionId, 20, words, 1)
        db.companionRelationshipDao().appendAssessment(assessment)
        val output = ByteArrayOutputStream()
        manager.export(setOf(PortableDataCategory.CONVERSATIONS), "", output, "test")
        db.sessionDao().deleteById(mergeSessionId)
        manager.import(ByteArrayInputStream(output.toByteArray()), "", setOf(PortableDataCategory.CONVERSATIONS))
        db = NekobotDatabase.get(context, com.nekobot.app.ServiceContainer.prefs.activeDbName)
        val restored = requireNotNull(db.companionRelationshipDao().state(mergeSessionId))
        assertEquals(words, restored.narrativeJson); assertEquals(oldWords, restored.legacySnapshotJson)
        assertEquals(state.baselineJson, restored.baselineJson); assertEquals(state.moodIntensity, restored.moodIntensity)
        assertEquals(listOf(assessment), db.companionRelationshipDao().assessments(mergeSessionId))
        assertEquals(event.impactsJson, db.companionRelationshipDao().currentEvents(mergeSessionId).single().impactsJson)
        // 旧状态合并回来后，历史的最高编号仍可作为下次评估的下限。
        db.companionRelationshipDao().save(restored.copy(version = 2))
        assertEquals(20L, db.companionRelationshipDao().latestRevision(mergeSessionId))
    }

    @Test fun transferredHistoryAndUnverifiedExpirySurvivePortableRestoreWithoutHistoricalReprocessing() = runBlocking {
        var db = NekobotDatabase.get(context, com.nekobot.app.ServiceContainer.prefs.activeDbName)
        val character = "transfer-portable-${UUID.randomUUID()}"
        val source = LocalSessionEntity(mergeSessionId, "迁入备份测试", characterId = character, createdAt = "old", updatedAt = "old")
        var targetId: String? = null
        var targetCharacter: String? = null
        var jobId: String? = null
        try {
            db.characterDao().upsert(com.nekobot.app.data.local.db.LocalCharacterEntity(character, "旧角色", createdAt = "old", updatedAt = "old"))
            db.sessionDao().upsert(source)
            db.messageDao().upsert(LocalMessageEntity("$mergeSessionId-raw", source.id, "user", "原有聊天", timestamp = "2026-01-01", createdAt = "2026-01-01"))
            val memory = com.nekobot.app.data.local.db.LocalCharacterMemoryEntity("$mergeSessionId-fact", character, "local-user", "long", "user_persona", "饮食", "", "喜欢茉莉茶", 5, createdAt = "old")
            db.memoryDao().upsert(memory)
            db.memoryDao().upsert(memory.copy(id = "$mergeSessionId-expired", content = "已经过期的安排", expiresAt = "2000-01-01T00:00:00Z"))
            val service = CompanionTransferService(context, db)
            val preview = service.preview(source.id); jobId = preview.jobId
            targetId = service.execute(preview.jobId, "迁入副本")
            val target = requireNotNull(db.sessionDao().getById(targetId)); targetCharacter = target.characterId
            val output = ByteArrayOutputStream()
            manager.export(setOf(PortableDataCategory.CONVERSATIONS, PortableDataCategory.CHARACTERS), "", output, "test")
            db.sessionDao().deleteById(target.id)
            db.openHelper.writableDatabase.execSQL("DELETE FROM companion_transfer_jobs WHERE id=?", arrayOf(preview.jobId))
            manager.import(ByteArrayInputStream(output.toByteArray()), "", setOf(PortableDataCategory.CONVERSATIONS, PortableDataCategory.CHARACTERS))
            db = NekobotDatabase.get(context, com.nekobot.app.ServiceContainer.prefs.activeDbName)
            assertEquals(null, db.companionTransferDao().get(preview.jobId))
            val restored = requireNotNull(db.sessionDao().getById(target.id))
            val store = com.nekobot.app.data.local.ai.CompanionMemoryStore(db)
            val scope = store.ensureScope(restored)
            val fact = store.validatedMemories(scope).single()
            assertEquals("喜欢茉莉茶", fact.content)
            assertEquals("imported_unverified", fact.provenance)
            assertFalse(fact.manual)
            assertTrue(db.companionMemoryDao().pending(scope.id).isEmpty())
            assertEquals(0, store.process(restored, { _, _ -> error("不得重新整理迁入历史") }, 24000))
            db.messageDao().upsert(LocalMessageEntity("$mergeSessionId-new", target.id, "user", "备份后的新聊天", timestamp = "2026-10-09", createdAt = "2026-10-09"))
            manager.import(ByteArrayInputStream(output.toByteArray()), "", setOf(PortableDataCategory.CONVERSATIONS, PortableDataCategory.CHARACTERS))
            db = NekobotDatabase.get(context, com.nekobot.app.ServiceContainer.prefs.activeDbName)
            assertEquals(listOf("$mergeSessionId-new"), db.companionMemoryDao().pending(scope.id).map { it.id })
            val expired = db.companionMemoryDao().memories(scope.id).single { it.content == "已经过期的安排" }
            assertEquals("2000-01-01T00:00:00Z", expired.expiresAt)
        } finally {
            db = NekobotDatabase.get(context, com.nekobot.app.ServiceContainer.prefs.activeDbName)
            targetId?.let { db.sessionDao().deleteById(it) }
            targetCharacter?.let { db.characterDao().deleteById(it) }
            db.characterDao().deleteById(character)
            jobId?.let { db.openHelper.writableDatabase.execSQL("DELETE FROM companion_transfer_jobs WHERE id=?", arrayOf(it)) }
        }
    }

    @Test fun fusedModeBackupRestoresOwnershipFactsSourcesAndProgressWithoutRequestCache() = runBlocking {
        val db = NekobotDatabase.get(context, com.nekobot.app.ServiceContainer.prefs.activeDbName)
        val characterId = "fused-portable-${UUID.randomUUID()}"
        db.characterDao().upsert(com.nekobot.app.data.local.db.LocalCharacterEntity(characterId, "Synthetic fused fixture", createdAt = "now", updatedAt = "now"))
        val row = LocalSessionEntity(mergeSessionId,"Portable fused fixture",characterId=characterId,
            sessionMode="agent",inheritCharacter=true,longConversationEnabled=true,companionMode=true,createdAt="now",updatedAt="now")
        db.sessionDao().upsert(row)
        val store=com.nekobot.app.data.local.ai.CompanionMemoryStore(db)
        val scope=store.ensureScope(row)
        val source=LocalMessageEntity("$mergeSessionId-source",row.id,"user","我怕辣",timestamp="2026-10-08",createdAt="2026-10-08")
        db.messageDao().upsert(source)
        val written = store.fusedTool(row,"agent_memory_update",mapOf("op" to "add","category" to "user_profile",
            "content" to "用户怕辣","evidence" to listOf("S1"),"date_type" to "habit"),
            com.nekobot.app.data.local.ai.FusedMemoryReferences(listOf(source)))
        assertEquals(true, written["success"])
        db.companionMemoryDao().saveReceipts(listOf(com.nekobot.app.data.local.db.CompanionReceiptEntity(scope.id,source.id,
            com.nekobot.app.data.local.ai.CompanionMemoryPolicy.fingerprint(source))))
        val pending = db.companionMemoryDao().memories(scope.id).single().copy(pendingConfirm = true, uncertainInjectedTurns = 2)
        db.companionMemoryDao().saveMemory(pending)
        com.nekobot.app.data.local.ai.FusedUncertainMemory.recordInjected(db.companionMemoryDao(), scope.id, source.id, listOf(pending), "now")
        val operationKeys = db.companionMemoryDao().appliedOpKeys(scope.id, "").toSet()
        assertEquals(2, operationKeys.size)
        val output=ByteArrayOutputStream()
        manager.export(setOf(PortableDataCategory.CONVERSATIONS),"",output,"test")
        db.sessionDao().deleteById(row.id)
        db.openHelper.writableDatabase.execSQL("DELETE FROM companion_applied_ops WHERE scopeId=?", arrayOf(scope.id))
        manager.import(ByteArrayInputStream(output.toByteArray()),"",setOf(PortableDataCategory.CONVERSATIONS))
        // Committing an import rebuilds the active Room instance. Read through the new connection.
        val reopenedDb=NekobotDatabase.get(context, com.nekobot.app.ServiceContainer.prefs.activeDbName)
        val reopenedStore=com.nekobot.app.data.local.ai.CompanionMemoryStore(reopenedDb)
        val restored=requireNotNull(reopenedDb.sessionDao().getById(row.id))
        assertTrue(restored.companionMode)
        assertEquals(row.id,reopenedDb.companionMemoryDao().owner(characterId)?.sessionId)
        val restoredScope=reopenedStore.ensureScope(restored)
        val fact=reopenedStore.validatedMemories(restoredScope).single { it.current }
        assertEquals("用户怕辣",fact.content)
        assertEquals(source.id,reopenedDb.companionMemoryDao().sources(fact.id).single().messageId)
        assertEquals(operationKeys, reopenedDb.companionMemoryDao().appliedOpKeys(restoredScope.id, "").toSet())
        com.nekobot.app.data.local.ai.FusedUncertainMemory.recordInjected(reopenedDb.companionMemoryDao(), restoredScope.id, source.id, listOf(fact), "later")
        assertEquals(3, reopenedDb.companionMemoryDao().memory(fact.id)!!.uncertainInjectedTurns)
        assertEquals(true, reopenedStore.fusedTool(restored, "agent_memory_update", mapOf("op" to "add", "category" to "user_profile",
            "content" to "用户怕辣", "evidence" to listOf("S1"), "date_type" to "habit"),
            com.nekobot.app.data.local.ai.FusedMemoryReferences(listOf(source)))["success"])
        assertEquals(1, reopenedDb.companionMemoryDao().memories(restoredScope.id).size)
        assertTrue(reopenedDb.companionMemoryDao().pending(restoredScope.id).isEmpty())
        assertTrue(reopenedDb.companionMemoryDao().contextMaterials(restoredScope.id).isEmpty())
    }
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private lateinit var manager: PortableDataArchiveManager
    private lateinit var workspaceRoot: File
    private lateinit var memoryFile: File
    private var originalMemory: ByteArray? = null
    private var originalRecentSessionsIncludeArchived: Boolean = false
    private lateinit var mergeSessionId: String
    private lateinit var previousProfile: String
    private lateinit var testProfile: String

    @Before
    fun setUp() {
        // Export includes all conversations in the active profile. Isolate every case so a
        // previous interrupted test cannot become part of this case's archive.
        previousProfile = com.nekobot.app.ServiceContainer.prefs.activeDbName
        testProfile = "portable-archive-test-${UUID.randomUUID()}"
        com.nekobot.app.ServiceContainer.switchLocalDb(testProfile)
        manager = PortableDataArchiveManager(context)
        memoryFile = com.nekobot.app.data.local.ai.GlobalAgentMemoryStore.memoryFileFor(
            context,
            com.nekobot.app.ServiceContainer.prefs.activeDbName
        )
        originalMemory = memoryFile.takeIf(File::isFile)?.readBytes()
        originalRecentSessionsIncludeArchived = com.nekobot.app.ServiceContainer.prefs.recentSessionsIncludeArchived
        mergeSessionId = "portable-merge-${UUID.randomUUID()}"
        workspaceRoot = File(context.filesDir, "workspace/$mergeSessionId")
        workspaceRoot.deleteRecursively()
        workspaceRoot.mkdirs()
        memoryFile.parentFile?.mkdirs()
    }

    @After
    fun tearDown() {
        try {
            workspaceRoot.deleteRecursively()
            originalMemory?.let(memoryFile::writeBytes) ?: memoryFile.delete()
            com.nekobot.app.ServiceContainer.prefs.recentSessionsIncludeArchived =
                originalRecentSessionsIncludeArchived
        } finally {
            com.nekobot.app.ServiceContainer.switchLocalDb(previousProfile)
            com.nekobot.app.ServiceContainer.prefs.removeDbProfile(testProfile)
            NekobotDatabase.deleteProfileFile(context, testProfile)
        }
    }

    @Test
    fun worksetRoundTripRestoresMembershipFilesAndOwnership() = runBlocking {
        val db = manager.activeDatabase()
        val setId = "portable-workset-${UUID.randomUUID()}"
        val shared = requireNotNull(LocalWorkspaceStorage.resolveWorkspaceSet(context.filesDir, setId))
        val ownership = WorkspaceSetProvenance
        try {
            db.workspaceSetDao().upsert(com.nekobot.app.data.local.db.LocalWorkspaceSetEntity(
                setId, "Synthetic workset", description = "Sample notes", createdAt = "now", updatedAt = "now"))
            db.sessionDao().upsert(LocalSessionEntity(mergeSessionId, "Synthetic session", createdAt = "now",
                updatedAt = "now", sessionMode = "agent", workspaceSetId = setId))
            assertTrue(LocalWorkspaceStorage.bindSession(context.filesDir, mergeSessionId, setId))
            shared.resolve("notes.txt").writeText("sample")
            ownership.record(context.filesDir, setId, mergeSessionId, listOf("notes.txt"))
            val categories = setOf(PortableDataCategory.CONVERSATIONS, PortableDataCategory.WORKSPACE)
            val output = ByteArrayOutputStream()
            manager.export(categories, "", output, "test")
            shared.deleteRecursively()
            ownership.deleteIndex(context.filesDir, setId)
            LocalWorkspaceStorage.bindSession(context.filesDir, mergeSessionId, null)
            db.sessionDao().deleteById(mergeSessionId)
            db.workspaceSetDao().deleteById(setId)

            manager.import(ByteArrayInputStream(output.toByteArray()), "", categories)
            assertEquals(setId, manager.activeDatabase().sessionDao().getById(mergeSessionId)?.workspaceSetId)
            assertEquals("Sample notes", manager.activeDatabase().workspaceSetDao().getById(setId)?.description)
            assertEquals(shared, LocalWorkspaceStorage.resolve(context.filesDir, mergeSessionId))
            assertEquals("sample", shared.resolve("notes.txt").readText())
            assertEquals(listOf("notes.txt"), ownership.ownedPaths(context.filesDir, setId, mergeSessionId))
        } finally {
            LocalWorkspaceStorage.bindSession(context.filesDir, mergeSessionId, null)
            ownership.deleteIndex(context.filesDir, setId)
            shared.deleteRecursively()
        }
    }

    @Test
    fun projectMembershipUpdatesDefaultsAndRestoresDeletedUploads() = runBlocking {
        val db = manager.activeDatabase()
        val repo = com.nekobot.app.ServiceContainer.localRepository
        val set = repo.createWorkspaceSet("Demo")
        val original = repo.projectOverview(set.id).project
        val config = original.copy(memory = "demo-shared", tools = repo.toolSetModes().first { it.id == "minimal" })
        val session = LocalSessionEntity(mergeSessionId, "Example", createdAt = "now", updatedAt = "now", sessionMode = "agent")
        try {
            db.sessionDao().upsert(session)
            repo.saveProject(set.id, original, config)
            assertTrue(runCatching { repo.saveProject(set.id, original, original) }.isFailure)
            assertTrue(repo.projectOverview(set.id).candidates.any { it.id == session.id })
            repo.setSessionWorkspaceSet(session.id, set.id)
            assertEquals(config.tools, repo.projectToolMode(session.id))
            assertEquals(session.id, repo.projectOverview(set.id).members.single().id)
            repo.uploadWorkspaceFile(session.id, "demo".toByteArray(), "demo.txt")
            repo.deleteWorkspaceFile(session.id, "demo.txt")
            val history = repo.projectVersions(set.id)
            assertTrue(history.first().deleted)
            repo.projectVersions(set.id, history.last().id)
            assertEquals("demo", repo.downloadWorkspaceFile(session.id, "demo.txt")?.readText())
            repo.setSessionWorkspaceSet(session.id, null)
            assertEquals(null, repo.projectToolMode(session.id))
            assertEquals(null, repo.workspaceSetPromptNote(requireNotNull(db.sessionDao().getById(session.id))))
            assertTrue(repo.projectOverview(set.id).members.isEmpty())
        } finally {
            repo.deleteWorkspaceSet(set.id)
            LocalWorkspaceStorage.bindSession(context.filesDir, session.id, null)
        }
    }

    @Test
    fun projectExportIsScopedAndRestoresSettingsVersionsAndDefaults() = runBlocking {
        val db = manager.activeDatabase()
        val repo = com.nekobot.app.ServiceContainer.localRepository
        val project = repo.createWorkspaceSet("Demo A")
        val excluded = repo.createWorkspaceSet("Demo B")
        val root = requireNotNull(LocalWorkspaceStorage.resolveWorkspaceSet(context.filesDir, project.id))
        val otherRoot = requireNotNull(LocalWorkspaceStorage.resolveWorkspaceSet(context.filesDir, excluded.id))
        val file = root.resolve("sample.txt")
        val otherId = UUID.randomUUID().toString()
        val model = com.nekobot.app.data.local.db.LocalAiModelEntity("model-a", "Demo A", "openai_chat",
            apiKey = "", baseUrl = "https://example.com", model = "sample", createdAt = "now")
        val config = com.nekobot.app.data.model.WorkspaceProject(
            memory = "demo-memory", modelId = "model-b",
            tools = com.nekobot.app.data.local.ai.ToolSetModeCatalog.builtinModes().first(),
            tasks = listOf(com.nekobot.app.data.model.ProjectTask("task", "demo-task", com.nekobot.app.data.model.ProjectTaskStatus.DOING))
        )
        try {
            db.aiModelDao().upsert(model)
            db.aiModelDao().upsert(model.copy(id = "model-b", priority = 2))
            db.sessionDao().upsert(LocalSessionEntity(mergeSessionId, "Demo", createdAt = "now",
                updatedAt = "now", sessionMode = "agent", workspaceSetId = project.id))
            db.sessionDao().upsert(LocalSessionEntity(otherId, "Other", createdAt = "now",
                updatedAt = "now", sessionMode = "agent", workspaceSetId = excluded.id))
            db.messageDao().upsert(LocalMessageEntity("demo-message", mergeSessionId, "user", "sample", timestamp = "now", createdAt = "now"))
            db.messageDao().upsert(LocalMessageEntity("other-message", otherId, "user", "other", timestamp = "now", createdAt = "now"))
            val history = db.agentRunHistoryDao()
            for ((run, session) in listOf("demo-run" to mergeSessionId, "excluded-run" to otherId)) {
                history.upsertRoot(com.nekobot.app.data.local.db.LocalAgentRootRunEntity(
                    rootRunId = run, sessionId = session, createdAt = 1, updatedAt = 1))
                history.upsertEvidence(com.nekobot.app.data.local.db.LocalAgentEvidenceEntity(
                    evidenceId = "$run-evidence", profileId = "demo", rootRunId = run, sessionId = session,
                    taskId = run, operationId = null, sourceVersion = "demo", mimeType = "text/plain",
                    sizeBytes = 6, storageKey = "$run-key", summary = "sample", createdAt = 1, updatedAt = 1))
                history.upsertBudgetRecord(com.nekobot.app.data.local.db.LocalAgentBudgetRecordEntity(
                    rootRunId = run, requestId = "$run-budget", modelName = "demo", estimatedTokens = 50, createdAt = 1, updatedAt = 1))
                history.upsertOperationReceipt(com.nekobot.app.data.local.db.LocalAgentOperationReceiptEntity(
                    operationId = "$run-write", rootRunId = run, sessionId = session, taskId = run,
                    generation = 1, target = "demo", riskLevel = "high_risk", state = "running",
                    createdAt = 1, updatedAt = 1))
            }
            LocalWorkspaceStorage.bindSession(context.filesDir, mergeSessionId, project.id)
            val data = repo.projectOverview(project.id)
            assertEquals(listOf(mergeSessionId), data.members.map { it.id })
            assertTrue(data.candidates.none { it.id == otherId })
            repo.saveProject(project.id, data.project, config)
            assertFalse(repo.isSessionToolEnabled(mergeSessionId, "file_write"))
            assertEquals("model-b", repo.getRoutedModel(mergeSessionId, "demo")?.id)
            repo.setSessionChatModel(mergeSessionId, "model-a")
            assertEquals("model-a", repo.getRoutedModel(mergeSessionId, "demo")?.id)
            repo.setSessionChatModel(mergeSessionId, null)
            assertEquals("model-b", repo.getSessionChatModels(mergeSessionId).models.first().id)
            val prompt = repo.workspaceSetPromptNote(requireNotNull(db.sessionDao().getById(mergeSessionId)))
            assertTrue(prompt!!.second.contains("demo-memory"))
            assertTrue(prompt.second.contains("demo-task"))
            file.writeText("v1")
            ProjectFileHistory.capture(root, file)
            file.writeText("v2")
            otherRoot.resolve("excluded.txt").writeText("other")
            ProjectFileHistory.capture(otherRoot, otherRoot.resolve("excluded.txt"))
            WorkspaceSetProvenance.record(context.filesDir, project.id, mergeSessionId, listOf(file.name))
            val bytes = ByteArrayOutputStream()
            repo.exportProject(project.id, bytes, "")
            val entries = mutableListOf<String>()
            java.util.zip.ZipInputStream(ByteArrayInputStream(bytes.toByteArray())).use { zip ->
                while (true) {
                    val item = zip.nextEntry ?: break
                    entries += item.name
                    if (item.name == "data/conversations.json") {
                        val contents = zip.readBytes().decodeToString()
                        assertFalse(contents.contains(excluded.id))
                        assertFalse(contents.contains(otherId))
                        assertTrue(contents.contains("demo-message"))
                        assertTrue(contents.contains("demo-run-budget"))
                        assertTrue(contents.contains("demo-run-evidence"))
                        assertFalse(contents.contains("excluded-run"))
                    }
                }
            }
            assertFalse(entries.any { it.contains(excluded.id) || it.contains("ai_config") })
            LocalWorkspaceStorage.bindSession(context.filesDir, mergeSessionId, null)
            root.deleteRecursively()
            ProjectFileHistory.clear(root)
            WorkspaceSetProvenance.deleteIndex(context.filesDir, project.id)
            db.sessionDao().deleteById(mergeSessionId)
            db.workspaceSetDao().deleteById(project.id)
            manager.import(ByteArrayInputStream(bytes.toByteArray()), "", ProjectArchiveScope.categories)
            val restored = manager.activeDatabase()
            assertEquals(config, restored.workspaceSetDao().getById(project.id)?.projectData())
            assertEquals(50L, restored.agentRunHistoryDao().budgetRecords("demo-run").single().estimatedTokens)
            assertEquals(false, restored.agentRunHistoryDao().evidence("demo-run-evidence")?.available)
            assertEquals("needs_review", restored.agentRunHistoryDao().operationReceipt("demo-run-write")?.state)
            assertEquals("sample", restored.messageDao().getById("demo-message")?.content)
            assertEquals("v2", file.readText())
            ProjectFileHistory.restore(root, ProjectFileHistory.list(root).single().id)
            assertEquals("v1", file.readText())
            assertEquals(listOf(file.name), WorkspaceSetProvenance.ownedPaths(context.filesDir, project.id, mergeSessionId))
        } finally {
            listOf(mergeSessionId, otherId).forEach { LocalWorkspaceStorage.bindSession(context.filesDir, it, null) }
            listOf(root, otherRoot).forEach {
                WorkspaceSetProvenance.deleteIndex(context.filesDir, it.name)
                ProjectFileHistory.clear(it)
                it.deleteRecursively()
            }
        }
    }

    @Test
    fun encryptedArchiveCanPreviewAndSelectivelyRestoreFiles() = runBlocking {
        // v0.8.3 exports only workspaces belonging to this profile's sessions.
        val db = NekobotDatabase.get(context, com.nekobot.app.ServiceContainer.prefs.activeDbName)
        db.sessionDao().upsert(LocalSessionEntity(mergeSessionId, "Portable files", createdAt = "now", updatedAt = "now"))
        File(workspaceRoot, "notes/todo.txt").apply {
            parentFile?.mkdirs()
            writeText("portable workspace")
        }
        memoryFile.writeText("portable memory")
        val output = ByteArrayOutputStream()

        manager.export(
            selected = setOf(PortableDataCategory.WORKSPACE, PortableDataCategory.GLOBAL_MEMORY),
            password = "portable-password",
            output = output,
            appVersion = "test"
        )

        val archive = output.toByteArray()
        val preview = manager.inspect(ByteArrayInputStream(archive), "portable-password")
        assertTrue(preview.encrypted)
        assertEquals(
            setOf(PortableDataCategory.WORKSPACE, PortableDataCategory.GLOBAL_MEMORY),
            preview.categories.mapTo(linkedSetOf()) { it.category }
        )

        workspaceRoot.deleteRecursively()
        memoryFile.delete()
        manager.import(
            input = ByteArrayInputStream(archive),
            password = "portable-password",
            selected = setOf(PortableDataCategory.GLOBAL_MEMORY)
        )
        assertEquals("portable memory", memoryFile.readText())
        assertFalse(File(workspaceRoot, "notes/todo.txt").exists())

        manager.import(
            input = ByteArrayInputStream(archive),
            password = "portable-password",
            selected = setOf(PortableDataCategory.WORKSPACE)
        )
        assertEquals("portable workspace", File(workspaceRoot, "notes/todo.txt").readText())
    }

    @Test(expected = IllegalArgumentException::class)
    fun credentialsRequirePassword(): Unit = runBlocking {
        manager.export(
            selected = setOf(PortableDataCategory.CREDENTIALS),
            password = "",
            output = ByteArrayOutputStream(),
            appVersion = "test"
        )
    }

    @Test
    fun appSettingsUseTheirDedicatedRestorePath() = runBlocking {
        val expected = !originalRecentSessionsIncludeArchived
        com.nekobot.app.ServiceContainer.prefs.recentSessionsIncludeArchived = expected
        val output = ByteArrayOutputStream()
        manager.export(
            selected = setOf(PortableDataCategory.APP_SETTINGS),
            password = "",
            output = output,
            appVersion = "test"
        )

        com.nekobot.app.ServiceContainer.prefs.recentSessionsIncludeArchived = !expected
        manager.prepareImport(ByteArrayInputStream(output.toByteArray()), "").use { source ->
            val selected = mapOf(PortableDataCategory.APP_SETTINGS to setOf("app_settings"))
            val keep = manager.commitImport(source, manager.previewImport(source, selected))
            assertEquals(!expected, com.nekobot.app.ServiceContainer.prefs.recentSessionsIncludeArchived)
            assertEquals(0, keep.settingsUpdated)
            val chosen = PortableImportChoices(settings = setOf("recent_sessions_include_archived"))
            val result = manager.commitImport(source, manager.previewImport(source, selected, chosen))
            assertEquals(expected, com.nekobot.app.ServiceContainer.prefs.recentSessionsIncludeArchived)
            assertEquals(1, result.settingsUpdated)
        }
    }

    @Test
    fun mergingParentRowsKeepsNewerChildRows() = runBlocking {
        val database = NekobotDatabase.get(context, com.nekobot.app.ServiceContainer.prefs.activeDbName)
        val timestamp = "2026-01-01T00:00:00Z"
        database.sessionDao().upsert(
            LocalSessionEntity(
                id = mergeSessionId,
                name = "portable merge test",
                createdAt = timestamp,
                updatedAt = timestamp
            )
        )
        database.messageDao().upsert(
            LocalMessageEntity(
                id = "$mergeSessionId-before",
                sessionId = mergeSessionId,
                role = "user",
                content = "before export",
                timestamp = timestamp,
                createdAt = timestamp
            )
        )
        val output = ByteArrayOutputStream()
        manager.export(
            selected = setOf(PortableDataCategory.CONVERSATIONS),
            password = "",
            output = output,
            appVersion = "test"
        )

        database.messageDao().upsert(
            LocalMessageEntity(
                id = "$mergeSessionId-after",
                sessionId = mergeSessionId,
                role = "user",
                content = "created after export",
                timestamp = timestamp,
                createdAt = timestamp
            )
        )
        manager.import(
            input = ByteArrayInputStream(output.toByteArray()),
            password = "",
            selected = setOf(PortableDataCategory.CONVERSATIONS)
        )

        val restored = NekobotDatabase.get(context, com.nekobot.app.ServiceContainer.prefs.activeDbName)
            .messageDao()
            .listBySession(mergeSessionId)
            .map { it.id }
            .toSet()
        assertTrue("$mergeSessionId-before" in restored)
        assertTrue("$mergeSessionId-after" in restored)
    }
}
