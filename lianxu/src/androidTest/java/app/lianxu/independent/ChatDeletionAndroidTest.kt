package app.lianxu.independent

import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class ChatDeletionAndroidTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "chat-deletion-${System.nanoTime()}.db"
    private lateinit var store: Store
    private lateinit var repo: ProcessingRepository
    private lateinit var ledger: ChatLedger
    private lateinit var changes: SourceChanges

    @Before fun setup() = runBlocking {
        store = Store(context, name)
        repo = ProcessingRepository(store)
        ledger = ChatLedger(store)
        changes = SourceChanges(repo)
        store.add(listOf(Friend("a", "测试甲", "合成聊天角色"), Friend("b", "测试乙", "另一位合成角色")), false)
    }

    @After fun close() {
        store.close()
        context.deleteDatabase(name)
    }

    private suspend fun turn(input: String, reply: String): ChatTurn {
        val pending = ledger.begin("a", input, "mock")
        assertTrue(ledger.finish(pending.id, 1, reply))
        return ledger.all().single { it.id == pending.id }
    }

    private suspend fun ids(): Set<Long> = store.messagesFor("a").filter { it.deleted }.mapTo(hashSetOf()) { it.id }

    private suspend fun bubble(id: Long, index: Int, kind: String = "text"): ChatDeletion {
        val current = store.messagesFor("a").single { it.id == id }
        return changes.previewChatBubbleDeletion(current, index, kind,
            ledger.all().singleOrNull { it.assistantMessageId == id }?.replyLayout)
    }

    @Test fun bubbleDeletionReopensWithEditedHistoryAndKeepsUnchangedUserEvidence() = runBlocking {
        val turn = turn("I go by Lin.", "Drop this.\n\nKeep the middle.\n\nKeep the last.")
        val id = requireNotNull(turn.assistantMessageId)
        val source = repo.sources("a").single()
        val userProof = MemoryEvidence(source.source, "user", source.user.text, source.user.text, source.user.created, source.zone)
        val user = StoredMemory("user-proof", "a", MemoryCategory.STATE_FACT, "The user goes by Lin.",
            about = MemoryAbout.USER, evidence = listOf(userProof))
        val role = requireNotNull(source.assistant)
        val assistantProof = user.copy(id = "assistant-proof",
            evidence = listOf(MemoryEvidence(source.source, "assistant", "Drop this.", role.text, role.created, source.zone)))
        repo.tx { db ->
            repo.saveMemory(db, user)
            repo.saveMemory(db, assistantProof)
        }

        val stale = bubble(id, 1)
        val first = bubble(id, 0)
        assertNotNull(first.bubble)
        assertTrue(first.memories.isEmpty())
        changes.confirmChatDeletion(first, false)
        assertEquals("SOURCE_CHANGED", (runCatching { changes.confirmChatDeletion(stale, false) }
            .exceptionOrNull() as? ProcessingRejected)?.code)
        assertEquals(source.source.version + 1, repo.sources("a").single().source.version)
        val rebound = userProof.copy(source = source.source.copy(version = source.source.version + 1))
        assertEquals(user.copy(version = user.version + 1, evidence = listOf(rebound)), repo.memories("a").single { it.id == user.id })
        assertFalse(repo.memories("a").single { it.id == assistantProof.id }.valid)

        Store(context, name).use { reopened ->
            val saved = reopened.messagesFor("a").single { it.id == id }
            assertFalse(saved.deleted)
            assertEquals("Keep the middle.\n\nKeep the last.", saved.text)
            val newLedger = ChatLedger(reopened)
            val next = newLedger.begin("a", "Next turn", "mock")
            val modelContext = newLedger.context(next.id)
            val projected = modelContext.recent.single { it.id == id }
            assertEquals(saved.text, projected.text)
            val prompt = CompanionPrompt.build(modelContext.friend, RolePrompts(), modelContext.recent, modelContext.input) as PromptBuild.Ready
            val wire = CompanionPrompt.forSend(prompt.request, emptyList()).messages
            assertEquals(saved.text, wire.single { it.role == "assistant" && it.sourceMessageId == id.toString() }.content)
            assertTrue(wire.none { "Drop this." in it.content })
        }

        changes.confirmChatDeletion(bubble(id, 0), false)
        val last = bubble(id, 0)
        assertNull(last.bubble)
        assertEquals(listOf(user.id), last.memories.map { it.id })
        changes.confirmChatDeletion(last, false)
        assertEquals(setOf(id), ids())
    }

    @Test fun orderedStickerShiftAndRemovalBothSurviveBackup() = runBlocking {
        assertTrue(Stickers.add(store, StickerFixtures.stillGif.inputStream()))
        val entry = Stickers.list(store.readableDatabase).single()
        val sticker = StickerSnapshot(entry.hash, "sample", "manual")
        val text = listOf(ReplyPart("A\n\ninside one bubble", false), ReplyPart("B", false))
        val parts = listOf(text[0], ReplyPart("", false, true), text[1])
        suspend fun create(input: String): Long {
            val pending = ledger.begin("a", input, "mock")
            val layout = OrderedChatReply.encode(parts)
            assertTrue(ledger.finishWithMemory(pending.id, 1, OrderedChatReply.body(parts),
                onCompleted = { OrderedChatReply.save(it, pending.id, layout) },
                displayReasoning = "", sticker = sticker, layout = layout))
            return requireNotNull(ledger.all().single { it.id == pending.id }.assistantMessageId)
        }
        val shifted = create("Keep the sticker")
        val removed = create("Remove the sticker")
        assertFalse(changes.confirmChatDeletion(bubble(shifted, 0), false))
        assertTrue(changes.confirmChatDeletion(bubble(removed, 1, "sticker"), false))
        Stickers.collect(store)
        assertEquals(listOf(entry), Stickers.list(store.readableDatabase))

        suspend fun verify(current: Store, role: String) {
            val messages = current.messagesFor(role).filterNot { it.mine }
            val turns = ChatLedger(current).all().associateBy { it.assistantMessageId }
            assertEquals(2, messages.size)
            assertEquals(sticker, messages[0].sticker)
            assertEquals(0, messages[0].stickerPosition)
            assertEquals("B", messages[0].text)
            assertNull(messages[1].sticker)
            assertEquals(OrderedChatReply.body(text), messages[1].text)
            assertEquals(text, OrderedChatReply.forMessage(messages[1], turns.getValue(messages[1].id).replyLayout))
        }
        verify(store, "a")
        val vault = ModelVault(context, "bubble-backup-${System.nanoTime()}")
        val bytes = BackupRepository(store, vault).export("a").use { exported ->
            ByteArrayOutputStream().also { BackupArchive.write(exported.root, exported.files, it) }.toByteArray()
        }
        try {
            Store(context, "$name-restored").use { target ->
                val importer = BackupRepository(target, vault)
                BackupArchive.read(bytes.inputStream()).use { pack ->
                    verify(target, importer.commit(importer.preview(pack, "ADD")).single())
                }
            }
        } finally {
            context.deleteDatabase("$name-restored")
        }
    }

    @Test fun mixedBatchKeepsUnselectedCounterpartAndExcludesAllDeletedSources() = runBlocking {
        val own = turn("要删的原话", "保留的角色回复")
        val role = turn("保留的用户原话", "要删的角色回复")
        val both = turn("一轮的原话", "一轮的回复")
        val failure = ledger.begin("a", "失败原话", "mock")
        assertTrue(ledger.fail(failure.id, 1, ChatFailure.NETWORK))
        val proactive = repo.tx { db ->
            db.execSQL("INSERT INTO messages(id,friend_id,body,mine,created) VALUES(500,'a','主动消息',0,10)")
            db.execSQL("INSERT INTO companion_receipts(message_id,role,delivery) VALUES(500,'a','sent')")
            db.execSQL("INSERT INTO messages(id,friend_id,body,mine,created) VALUES(501,'a','独立导入',0,11)")
            db.execSQL("INSERT INTO message_reasoning(message_id,display_reasoning) VALUES(500,'草稿')")
            500L
        }
        val before = ledger.begin("a", "下一条", "mock", quote = ChatReplyQuote(proactive, false, "主动消息"))
        assertEquals(proactive, ledger.context(before.id).quote?.messageId)
        val selected = setOf(own.userMessageId, requireNotNull(role.assistantMessageId), both.userMessageId,
            requireNotNull(both.assistantMessageId), failure.userMessageId, proactive, 501L)
        changes.confirmChatDeletion(changes.previewChatDeletion("a", selected), false)
        assertEquals(selected, ids())
        val messages = store.messagesFor("a")
        assertEquals(listOf("保留的角色回复", "保留的用户原话", "下一条"), messages.filterNot { it.deleted }.map { it.text })
        assertTrue(messages.filter { it.deleted }.all { it.text == "【已撤回】" })
        val revisions = repo.read { db ->
            db.rawQuery("SELECT source_revision FROM chat_turns WHERE id<>? ORDER BY user_message_id", arrayOf(before.id))
                .use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getLong(0)) } }
        }
        assertEquals(listOf(2L, 2L, 2L, 2L), revisions)
        val survivors = repo.sources("a")
        assertEquals(listOf(role.userMessageId), survivors.map { it.source.turnId })
        assertNull(survivors.single().assistant)
        assertEquals("保留的用户原话", survivors.single().user.text)
        assertEquals(listOf("保留的角色回复", "保留的用户原话"), ledger.completedMessages("a").map { it.text })
        assertEquals(listOf("保留的角色回复", "保留的用户原话"), ledger.context(before.id).recent.map { it.text })
        assertNull(ledger.context(before.id).quote)
        repo.read { db ->
            assertFalse(db.rawQuery("SELECT 1 FROM message_reasoning WHERE message_id=500", null).use { it.moveToFirst() })
        }
        assertNull(ledger.retry(failure.id, "mock"))
    }

    @Test fun pendingSummaryAndChangedPreviewLeaveEntireBatchUntouched() = runBlocking {
        val first = turn("第一条", "回答一")
        val second = turn("第二条", "回答二")
        val pending = ledger.begin("a", "生成中", "mock")
        val both = setOf(first.userMessageId, second.userMessageId)
        suspend fun rejected(code: String, action: suspend () -> Unit) {
            val error = runCatching { action() }.exceptionOrNull() as? ProcessingRejected
            assertEquals(code, error?.code)
            assertTrue(ids().isEmpty())
        }
        rejected("MESSAGE_REPLY_PENDING") { changes.previewChatDeletion("a", both + pending.userMessageId) }
        val plan = changes.previewChatDeletion("a", both)
        val ticket = requireNotNull(store.memorySummary.begin("a", ChatAttemptLease(), 60_000) {})
        try {
            rejected("MEMORY_SUMMARIZING") { changes.previewChatDeletion("a", both) }
            rejected("MEMORY_SUMMARIZING") { changes.confirmChatDeletion(plan, true) }
        } finally { store.memorySummary.finish(ticket) }
        changes.confirm(changes.preview("a", first.userMessageId, "user", "改过的第一条", false))
        rejected("SOURCE_CHANGED") { changes.confirmChatDeletion(plan, true) }
        rejected("SOURCE_CHANGED") { changes.previewChatDeletion("b", both) }
    }

    @Test fun memoryChoiceVersionsAndTombstonesSurviveBackup() = runBlocking {
        val keep = turn("想保留关联记忆", "好")
        val remove = turn("需要作废关联记忆", "好的")
        val memory = repo.sources("a").map { source ->
            StoredMemory("memory-${source.source.turnId}", "a", MemoryCategory.STATE_FACT, "保留的合成文字 ${source.source.turnId}",
                about = MemoryAbout.USER, evidence = listOf(MemoryEvidence(source.source, "user", source.user.text,
                    source.user.text, source.user.created, source.zone)))
        }
        val locked = memory[1].copy(id = "locked", locked = true)
        val manual = memory[1].copy(id = "manual", manual = true)
        repo.tx { db -> (memory + locked + manual).forEach { repo.saveMemory(db, it) } }
        val first = changes.previewChatDeletion("a", setOf(keep.userMessageId))
        assertEquals(listOf(memory[0].id), first.memories.map { it.id })
        changes.confirmChatDeletion(first, false)
        val second = changes.previewChatDeletion("a", setOf(requireNotNull(remove.assistantMessageId)))
        assertEquals(setOf(memory[1].id, locked.id, manual.id), second.memories.mapTo(hashSetOf()) { it.id })
        changes.confirmChatDeletion(second, true)
        assertEquals(listOf(memory[0].copy(version = 2, valid = false), memory[1].copy(version = 2, valid = false, life = MemoryLife.RETRACTED),
            locked.copy(version = 2, valid = false), manual.copy(version = 2, valid = false)).associateBy { it.id },
            repo.memories("a").associateBy { it.id })
        assertEquals(setOf(locked.id, manual.id), repo.candidates("a").mapTo(hashSetOf()) { it.targetId })

        val namespace = "chat-delete-backup-${System.nanoTime()}"
        val backup = BackupRepository(store, ModelVault(context, namespace))
        val bytes = backup.export("a").use { exported ->
            ByteArrayOutputStream().also { BackupArchive.write(exported.root, exported.files, it) }.toByteArray()
        }
        Store(context, "$name-restored").use { target ->
            val importer = BackupRepository(target, ModelVault(context, "$namespace-restored"))
            BackupArchive.read(bytes.inputStream()).use { pack ->
                val role = importer.commit(importer.preview(pack, "ADD")).single()
                val restored = target.messagesFor(role)
                assertEquals(store.messagesFor("a").map { it.text to it.deleted }, restored.map { it.text to it.deleted })
                val survivingSources = ProcessingRepository(target).sources(role)
                assertEquals(1, survivingSources.size)
                assertNull(survivingSources.single().assistant)
                assertEquals("需要作废关联记忆", survivingSources.single().user.text)
                assertTrue(survivingSources.single().source.version > 1)
            }
        }
        context.deleteDatabase("$name-restored")
        Unit
    }

    @Test fun mixedBatchSelectionEditsPartialBubblesDeletesWholeMessagesAndGuardsStamps() = runBlocking {
        assertTrue(Stickers.add(store, StickerFixtures.stillGif.inputStream()))
        val stickerEntry = Stickers.list(store.readableDatabase).single()
        val sticker = StickerSnapshot(stickerEntry.hash, "抱着", "manual")

        val t1 = turn("我叫林川。", "第一条要删。\n\n第二条保留。\n\n第三条保留。")
        val t1ReplyId = requireNotNull(t1.assistantMessageId)
        val t2 = turn("周六去爬山。", "好呀。\n\n我们早点出发。")
        val t2ReplyId = requireNotNull(t2.assistantMessageId)
        val t3Pending = ledger.begin("a", "发个表情给我。", "mock")
        val t3Parts = listOf(ReplyPart("给你一个。", false), ReplyPart("", false, true), ReplyPart("收好啦。", false))
        val t3Layout = OrderedChatReply.encode(t3Parts)
        assertTrue(
            ledger.finishWithMemory(
                t3Pending.id, 1, OrderedChatReply.body(t3Parts),
                onCompleted = { OrderedChatReply.save(it, t3Pending.id, t3Layout) },
                displayReasoning = "", sticker = sticker, layout = t3Layout
            )
        )
        val t3ReplyId = requireNotNull(ledger.all().single { it.id == t3Pending.id }.assistantMessageId)

        val sources = repo.sources("a").associateBy { it.source.turnId }
        val s1 = sources.getValue(t1.userMessageId)
        val s2 = sources.getValue(t2.userMessageId)
        val m1User = StoredMemory(
            "m1-user", "a", MemoryCategory.STATE_FACT, "用户叫林川。", about = MemoryAbout.USER,
            evidence = listOf(MemoryEvidence(s1.source, "user", s1.user.text, s1.user.text, s1.user.created, s1.zone))
        )
        val m1Role = StoredMemory(
            "m1-role", "a", MemoryCategory.STATE_FACT, "第一条要删。", about = MemoryAbout.USER,
            evidence = listOf(MemoryEvidence(s1.source, "assistant", "第一条要删。", requireNotNull(s1.assistant).text, s1.assistant.created, s1.zone))
        )
        val m2User = StoredMemory(
            "m2-user", "a", MemoryCategory.STATE_FACT, "周六计划去爬山。", about = MemoryAbout.USER,
            evidence = listOf(MemoryEvidence(s2.source, "user", s2.user.text, s2.user.text, s2.user.created, s2.zone))
        )
        repo.tx { db -> listOf(m1User, m1Role, m2User).forEach { repo.saveMemory(db, it) } }

        // Select: t1 bubble 0 (partial), ALL 2 bubbles of t2 reply (downgrades to whole delete), t3 sticker (partial)
        val keys = setOf(
            ChatSelectionKey(t1ReplyId, 0, "text"),
            ChatSelectionKey(t2ReplyId, 0, "text"),
            ChatSelectionKey(t2ReplyId, 1, "text"),
            ChatSelectionKey(t3ReplyId, 1, "sticker")
        )
        val plan = changes.previewChatSelectionDeletion("a", keys)
        val stale = changes.previewChatSelectionDeletion("a", setOf(ChatSelectionKey(t1ReplyId, 1, "text")))
        assertEquals(4, plan.selectedCount)
        assertEquals(setOf(t2ReplyId), plan.ids)
        assertTrue(plan.hasWholeDeletes && plan.hasBubbleEdits)
        assertEquals(listOf(ChatBubbleTarget(t1ReplyId, 0, "text"), ChatBubbleTarget(t3ReplyId, 1, "sticker")), plan.bubbles)
        assertEquals(listOf("m2-user"), plan.memories.map { it.id })

        val removedSticker = changes.confirmChatDeletion(plan, deleteMemories = true)
        assertTrue(removedSticker)
        assertEquals(
            "SOURCE_CHANGED",
            (runCatching { changes.confirmChatDeletion(stale, false) }.exceptionOrNull() as? ProcessingRejected)?.code
        )

        val msgs = store.messagesFor("a").associateBy { it.id }
        assertFalse(msgs.getValue(t1ReplyId).deleted)
        assertEquals("第二条保留。\n\n第三条保留。", msgs.getValue(t1ReplyId).text)
        assertTrue(msgs.getValue(t2ReplyId).deleted)
        assertFalse(msgs.getValue(t3ReplyId).deleted)
        assertEquals("给你一个。\n\n收好啦。", msgs.getValue(t3ReplyId).text)
        assertNull(msgs.getValue(t3ReplyId).sticker)

        val mems = repo.memories("a").associateBy { it.id }
        assertTrue(mems.getValue("m1-user").valid)
        assertFalse(mems.getValue("m1-role").valid)
        assertFalse(mems.getValue("m2-user").valid)
        assertEquals(MemoryLife.RETRACTED, mems.getValue("m2-user").life)

        // Same-turn mix: whole-delete t1 user message + partial-delete t1 reply bubble 0 in one transaction
        val sameTurnPlan = changes.previewChatSelectionDeletion(
            "a",
            setOf(ChatSelectionKey(t1.userMessageId), ChatSelectionKey(t1ReplyId, 0, "text"))
        )
        assertEquals(2, sameTurnPlan.selectedCount)
        assertEquals(setOf(t1.userMessageId), sameTurnPlan.ids)
        assertEquals(listOf(ChatBubbleTarget(t1ReplyId, 0, "text")), sameTurnPlan.bubbles)
        assertEquals(listOf("m1-user"), sameTurnPlan.memories.map { it.id })
        assertFalse(changes.confirmChatDeletion(sameTurnPlan, deleteMemories = true))

        val afterSameTurn = store.messagesFor("a").associateBy { it.id }
        assertTrue(afterSameTurn.getValue(t1.userMessageId).deleted)
        assertFalse(afterSameTurn.getValue(t1ReplyId).deleted)
        assertEquals("第三条保留。", afterSameTurn.getValue(t1ReplyId).text)
        val m1After = repo.memories("a").single { it.id == "m1-user" }
        assertFalse(m1After.valid)
        assertEquals(MemoryLife.RETRACTED, m1After.life)
    }

    @Test fun bubbleDeletionPreservesManualReviewForProtectedMemories() = runBlocking {
        val turn = turn("今天下雨了。", "带好伞。\n\n别着凉了。")
        val replyId = requireNotNull(turn.assistantMessageId)
        val source = repo.sources("a").single()
        val role = requireNotNull(source.assistant)
        val userProof = MemoryEvidence(source.source, "user", source.user.text, source.user.text, source.user.created, source.zone)
        val roleProof = MemoryEvidence(source.source, "assistant", "带好伞。", role.text, role.created, source.zone)
        val lockedUser = StoredMemory(
            "locked-user", "a", MemoryCategory.STATE_FACT, "今天下雨了。",
            about = MemoryAbout.USER, locked = true, evidence = listOf(userProof)
        )
        val lockedRole = StoredMemory(
            "locked-role", "a", MemoryCategory.STATE_FACT, "提醒带伞。",
            about = MemoryAbout.CHARACTER, locked = true, evidence = listOf(roleProof)
        )
        val manualRole = StoredMemory(
            "manual-role", "a", MemoryCategory.STATE_FACT, "嘱咐别着凉。",
            about = MemoryAbout.CHARACTER, manual = true, evidence = listOf(roleProof)
        )
        val plainRole = StoredMemory(
            "plain-role", "a", MemoryCategory.STATE_FACT, "普通回复记录。",
            about = MemoryAbout.CHARACTER, evidence = listOf(roleProof)
        )
        repo.tx { db ->
            listOf(lockedUser, lockedRole, manualRole, plainRole).forEach { repo.saveMemory(db, it) }
            repo.candidate(db, "a", plainRole.id, plainRole, "旧候选", "stale-role-candidate")
        }

        changes.confirmChatDeletion(bubble(replyId, 0), false)

        val memories = repo.memories("a").associateBy { it.id }
        assertTrue(memories.getValue(lockedUser.id).valid)
        assertEquals(source.source.version + 1, memories.getValue(lockedUser.id).evidence.single().source.version)
        assertFalse(memories.getValue(lockedRole.id).valid)
        assertEquals(MemoryLife.ACTIVE, memories.getValue(lockedRole.id).life)
        assertFalse(memories.getValue(manualRole.id).valid)
        assertEquals(MemoryLife.ACTIVE, memories.getValue(manualRole.id).life)
        assertFalse(memories.getValue(plainRole.id).valid)

        val candidates = repo.candidates("a")
        val reviewByTarget = candidates.filter { it.id.startsWith("chat-bubble-") }.associateBy { it.targetId }
        assertEquals(setOf(lockedRole.id, manualRole.id), reviewByTarget.keys)
        assertEquals(2, reviewByTarget.getValue(lockedRole.id).targetVersion)
        assertEquals(lockedRole.text, reviewByTarget.getValue(lockedRole.id).proposed.text)
        assertEquals(2, reviewByTarget.getValue(manualRole.id).targetVersion)
        assertEquals(manualRole.text, reviewByTarget.getValue(manualRole.id).proposed.text)
        assertFalse(candidates.single { it.id == "stale-role-candidate" }.valid)
    }

    @Test fun singleSideAssistantDeletionKeepsUserVisibleAndProactive() = runBlocking {
        val original = turn("用户留存原话", "要删的助手回复")
        val replyId = requireNotNull(original.assistantMessageId)
        changes.confirmChatDeletion(changes.previewChatDeletion("a", setOf(replyId)), false)

        val sources = repo.sources("a")
        assertEquals(1, sources.size)
        val kept = sources.single()
        assertEquals(original.userMessageId, kept.source.turnId)
        assertEquals(original.userMessageId, kept.user.id)
        assertNull(kept.assistant)
        assertEquals(2L, kept.source.version)
        val completed = ledger.completedMessages("a")
        assertEquals(listOf("用户留存原话"), completed.map { it.text })
        assertTrue(completed.none { it.id == replyId })

        val next = ledger.begin("a", "下一句", "mock")
        val context = ledger.context(next.id)
        assertTrue(context.recent.any { it.id == original.userMessageId && it.text == "用户留存原话" })
        val prompt = CompanionPrompt.build(context.friend, RolePrompts(), context.recent, context.input) as PromptBuild.Ready
        val wire = CompanionPrompt.forSend(prompt.request, emptyList()).messages
        assertTrue(wire.any { it.role == "user" && it.content.contains("用户留存原话") })
        assertFalse(wire.any { it.content.contains("要删的助手回复") })

        val core = CompanionRepository(store) { System.currentTimeMillis() }
        val recentTurn = core.recentContactTurns("a").single { it.user.id == original.userMessageId }
        assertNull(recentTurn.assistant)
        assertTrue(core.recentContactRounds("a").any { it.id == original.userMessageId })
        assertTrue(core.contactHistory("a").any { it.id == original.userMessageId })
        assertFalse(core.contactHistory("a").any { it.id == replyId })
    }

    @Test fun singleSideUserDeletionKeepsAssistantVisibleAndSideValidationAccurate() = runBlocking {
        val original = turn("要删的用户原话", "留存的助手回复")
        val replyId = requireNotNull(original.assistantMessageId)
        changes.confirmChatDeletion(changes.previewChatDeletion("a", setOf(original.userMessageId)), false)

        val messages = store.messagesFor("a")
        assertTrue(messages.single { it.id == original.userMessageId }.deleted)
        assertFalse(messages.single { it.id == replyId }.deleted)
        assertEquals("留存的助手回复", messages.single { it.id == replyId }.text)
        val completed = ledger.completedMessages("a")
        assertEquals(listOf("留存的助手回复"), completed.map { it.text })
        assertTrue(completed.single().mine.not())
        val next = ledger.begin("a", "看见助手后继续", "mock")
        val context = ledger.context(next.id)
        assertTrue(context.recent.any { it.id == replyId && it.text == "留存的助手回复" })
        assertTrue(ledger.context(next.id).recent.none { it.id == original.userMessageId })
        val prompt = CompanionPrompt.build(context.friend, RolePrompts(), context.recent, context.input) as PromptBuild.Ready
        val wire = CompanionPrompt.forSend(prompt.request, emptyList()).messages
        assertTrue(wire.any { it.role == "assistant" && it.content.contains("留存的助手回复") })
        assertFalse(wire.any { it.content.contains("要删的用户原话") })

        val db = store.readableDatabase
        val revision = repo.read { d -> d.rawQuery("SELECT source_revision FROM chat_turns WHERE id=?", arrayOf(original.id)).use { it.moveToFirst(); it.getLong(0) } }
        val ref = SourceRef("a", original.userMessageId, revision)
        assertFalse(ProcessingRepository.validSourceOnly(db, ref, "user"))
        assertFalse(ProcessingRepository.validSourceOnly(db, ref, "image"))
        assertTrue(ProcessingRepository.validSourceOnly(db, ref, "assistant"))
        assertFalse(ProcessingRepository.validSourceOnly(db, ref, "other"))
        val userEvidence = MemoryEvidence(ref, "user", "要删的用户原话", "要删的用户原话", messages.single { it.id == original.userMessageId }.created, timezone())
        val assistantEvidence = MemoryEvidence(ref, "assistant", "留存的助手回复", "留存的助手回复", messages.single { it.id == replyId }.created, timezone())
        assertFalse(repo.evidenceValid(db, userEvidence))
        assertTrue(repo.evidenceValid(db, assistantEvidence))
        assertFalse(repo.evidenceValid(db, assistantEvidence.copy(side = "bogus")))
    }

    @Test fun roleArchiveRoundTripKeepsUserMemoryAfterAssistantSingleSideDeletion() = runBlocking {
        val original = turn("导出仍保留的用户原话", "被单边删除的助手回复")
        val replyId = requireNotNull(original.assistantMessageId)
        changes.confirmChatDeletion(changes.previewChatDeletion("a", setOf(replyId)), false)
        val source = repo.sources("a").single()
        assertNull(source.assistant)
        val memory = StoredMemory(
            "single-side-user-memory", "a", MemoryCategory.STATE_FACT, "用户原话仍然有效",
            about = MemoryAbout.USER,
            evidence = listOf(MemoryEvidence(source.source, "user", source.user.text, source.user.text, source.user.created, source.zone))
        )
        repo.tx { db -> repo.saveMemory(db, memory) }

        val transfer = RoleArchiveRepository(store)
        val root = transfer.export("a", true)
        val archive = RoleArchive.validate(root.toString().toByteArray(Charsets.UTF_8))
        val restoredId = transfer.commit(transfer.preview(archive, null))
        val restored = repo.memories(restoredId).single()
        assertEquals(memory.text, restored.text)
        assertEquals(memory.category, restored.category)
        assertEquals(listOf("user"), restored.evidence.map { it.side })
        assertEquals("导出仍保留的用户原话", restored.evidence.single().quote)
        assertNull(repo.sources(restoredId).single().assistant)
        assertTrue(repo.read { db -> repo.evidenceValid(db, restored.evidence.single()) })
        assertTrue(repo.usableMemories(store.readableDatabase, restoredId).any { it.text == memory.text })
    }

    @Test fun retiredTurnInheritsRetirementAcrossWholeDeleteAndImpactEdit() = runBlocking {
        val first = turn("已经退休的原话", "已经退休的回复")
        val firstSource = repo.sources("a").single { it.source.turnId == first.userMessageId }
        repo.tx { db ->
            db.execSQL("INSERT INTO memory_retired(friend_id,source_user_id,source_version,batch_id) VALUES(?,?,?,?)",
                arrayOf<Any>("a", first.userMessageId, firstSource.source.version, "summary-retired"))
        }
        assertTrue(repo.recentSources("a").isEmpty())
        changes.confirmChatDeletion(changes.previewChatDeletion("a", setOf(requireNotNull(first.assistantMessageId))), false)
        val revised = repo.sources("a").single { it.source.turnId == first.userMessageId }
        assertEquals(firstSource.source.version + 1, revised.source.version)
        assertNull(revised.assistant)
        assertTrue(repo.recentSources("a").isEmpty())
        assertEquals(0, repo.recentSourceCount("a"))
        assertEquals(1, retiredCount(first.userMessageId, revised.source.version))

        val second = turn("第二条退休原话", "第二条回复")
        val secondSource = repo.sources("a").single { it.source.turnId == second.userMessageId }
        repo.tx { db ->
            db.execSQL("INSERT INTO memory_retired(friend_id,source_user_id,source_version,batch_id) VALUES(?,?,?,?)",
                arrayOf<Any>("a", second.userMessageId, secondSource.source.version, "summary-retired"))
        }
        assertTrue(repo.recentSources("a").isEmpty())
        val impact = changes.preview("a", second.userMessageId, "user", "修改后仍不重新总结", false)
        changes.confirm(impact)
        val edited = repo.sources("a").single { it.source.turnId == second.userMessageId }
        assertEquals(secondSource.source.version + 1, edited.source.version)
        assertEquals("修改后仍不重新总结", edited.user.text)
        assertTrue(repo.recentSources("a").isEmpty())
        assertEquals(1, retiredCount(second.userMessageId, edited.source.version))
    }

    private suspend fun retiredCount(source: Long, version: Long): Int = repo.read { db ->
        db.rawQuery("SELECT count(*) FROM memory_retired WHERE friend_id=? AND source_user_id=? AND source_version=?",
            arrayOf("a", source.toString(), version.toString())).use { it.moveToFirst(); it.getInt(0) }
    }

    @Test fun orphanAssistantRepliesTrimForSmallWindowInsteadOfDeadlockingCapacity() = runBlocking {
        val oldLong = "旧".repeat(900)
        val middleLong = "中".repeat(700)
        val newer = "新".repeat(40)
        val first = turn("删掉的用户一", oldLong)
        val second = turn("删掉的用户二", middleLong)
        val third = turn("删掉的用户三", newer)
        val a1 = requireNotNull(first.assistantMessageId)
        val a2 = requireNotNull(second.assistantMessageId)
        val a3 = requireNotNull(third.assistantMessageId)
        for (turn in listOf(first, second, third)) {
            changes.confirmChatDeletion(changes.previewChatDeletion("a", setOf(turn.userMessageId)), false)
        }
        val next = ledger.begin("a", "短消息", "mock")
        val context = ledger.context(next.id)
        assertEquals(setOf(a1, a2, a3), context.orphanAssistantIds)
        assertEquals(listOf(oldLong, middleLong, newer), context.recent.filter { !it.mine }.map { it.text })
        assertEquals("短消息", context.input)

        val output = 1024
        val empty = CompanionPrompt.build(context.friend, RolePrompts(), emptyList(), "短消息") as PromptBuild.Ready
        val keepCost = ConservativeTokens.tokens(middleLong) + ConservativeTokens.tokens(newer) + 180
        val target = empty.estimatedInputTokens + keepCost
        val plain = CompanionPrompt.build(context.friend, RolePrompts(), context.recent, context.input,
            capacity = target + output, outputLimit = output, orphanAssistantIds = context.orphanAssistantIds)
        assertTrue(plain is PromptBuild.Ready)
        plain as PromptBuild.Ready
        assertEquals(listOf(a2, a3), plain.request.messages.filter { it.sourceMessageId.isNotBlank() }.map { it.sourceMessageId.toLong() })
        assertFalse(plain.request.messages.any { it.content == oldLong })
        assertTrue(plain.request.messages.any { it.content == middleLong })
        assertTrue(plain.request.messages.any { it.content == newer })
        assertTrue(plain.request.messages.any { it.role == "user" && it.content == "短消息" })

        var adaptiveCapacity = 4096
        while (AdaptiveContext.inputLimit(adaptiveCapacity, output) < target) adaptiveCapacity += 256
        val adaptive = CompanionPrompt.build(context.friend, RolePrompts(), context.recent, context.input,
            capacity = adaptiveCapacity, outputLimit = output, adaptive = true, orphanAssistantIds = context.orphanAssistantIds)
        assertTrue(adaptive is PromptBuild.Ready)
        adaptive as PromptBuild.Ready
        assertEquals(listOf(a2, a3), adaptive.request.messages.filter { it.sourceMessageId.isNotBlank() }.map { it.sourceMessageId.toLong() })
        assertFalse(adaptive.request.messages.any { it.content == oldLong })
        assertTrue(ledger.cancel(next.id, next.attempt))
    }

    @Test fun retiredBoundaryDropsEarlierOrphanAssistantRepliesAndKeepsLaterOnes() = runBlocking {
        val first = turn("删掉的用户一", "第一条孤立助手回复")
        val second = turn("删掉的用户二", "第二条孤立助手回复")
        val third = turn("保留的用户三", "第三条正常回复")
        val fourth = turn("删掉的用户四", "第四条晚于边界的孤立回复")
        val a1 = requireNotNull(first.assistantMessageId)
        val a2 = requireNotNull(second.assistantMessageId)
        val a3 = requireNotNull(third.assistantMessageId)
        val a4 = requireNotNull(fourth.assistantMessageId)
        for (turn in listOf(first, second, fourth)) {
            changes.confirmChatDeletion(changes.previewChatDeletion("a", setOf(turn.userMessageId)), false)
        }
        val beforeIds = ledger.completedMessages("a").map { it.id }
        assertTrue(beforeIds.containsAll(listOf(a1, a2, third.userMessageId, a3, a4)))
        val thirdSource = repo.sources("a").first { it.source.turnId == third.userMessageId }
        repo.tx { db ->
            db.execSQL("INSERT INTO memory_retired(friend_id,source_user_id,source_version,batch_id) VALUES(?,?,?,?)",
                arrayOf<Any>("a", third.userMessageId, thirdSource.source.version, "summary-boundary"))
        }
        val after = ledger.completedMessages("a")
        assertEquals(listOf("第四条晚于边界的孤立回复"), after.map { it.text })
        assertEquals(listOf(a4), after.map { it.id })
        assertEquals(listOf(a4), ledger.completedWithVoiceNotes("a").first.map { it.id })
        val next = ledger.begin("a", "退休边界后的短消息", "mock")
        val context = ledger.context(next.id)
        assertEquals(setOf(a4), context.orphanAssistantIds)
        assertEquals(listOf(a4), context.recent.map { it.id })
        assertTrue(ledger.cancel(next.id, next.attempt))
    }

    @Test fun runnerBuildTrimsOrphansWhenPromptPassesButPlannerOrFirstPacketStillBlocks() = runBlocking {
        // 默认关闭自适应；先在大窗口产生多轮对话，再仅删用户留下多条长孤立助手回复。
        repo.saveMemoryRules(MemoryRules(adaptiveContext = false))
        val oldest = "早".repeat(18000)
        val middle = "中".repeat(15800)
        val newest = "新".repeat(300)
        val first = turn("最早的用户原话", oldest)
        val second = turn("中间的用户原话", middle)
        val third = turn("最新的用户原话", newest)
        val a1 = requireNotNull(first.assistantMessageId)
        val a2 = requireNotNull(second.assistantMessageId)
        val a3 = requireNotNull(third.assistantMessageId)
        for (t in listOf(first, second, third)) {
            changes.confirmChatDeletion(changes.previewChatDeletion("a", setOf(t.userMessageId)), false)
        }
        val vault = ModelVault(context, "deletion-budget-${System.nanoTime()}", store)
        val cfg = ModelConfig("budget-small", "小窗口合成", "custom", "https://example.invalid/v1", "small", 32768, 4096, streamReplies = false)
        vault.save(cfg, "synthetic-only")
        vault.setPurpose(ModelPurpose.CHAT, cfg.id)
        val requests = mutableListOf<TextChatRequest>()
        val client = object : TextChatClient {
            override suspend fun complete(config: ModelConfig, key: String, request: TextChatRequest): TextChatResult {
                requests += request
                syntheticCompanionStage(request)?.let { return it }
                return TextChatResult.Success("短消息已收到。")
            }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val engine = MemoryEngine(scope, repo, ModelAccess(vault), client, {})
            val runner = ConversationRunner(scope, store, vault, client, repo, engine, {}, {})
            assertTrue(withContext(Dispatchers.Main) { runner.send("a", "短消息") {} })
            withTimeout(20000) { while (withContext(Dispatchers.Main) { runner.sending.isNotEmpty() }) delay(20) }
            val completedTurn = ledger.all().last()
            assertEquals("failure=${completedTurn.failure} detail=${completedTurn.failureDetail}", TurnState.COMPLETED, completedTurn.state)
            assertNull(completedTurn.failure)
            assertEquals("短消息已收到。", requireNotNull(store.message(requireNotNull(completedTurn.assistantMessageId))).text)
            val chat = requests.last { req -> req.messages.any { it.role == "user" && it.content == "短消息" } }
            val body = chat.messages.joinToString("\n") { it.content }
            assertFalse("earliest orphan must be trimmed from the outgoing prompt", body.contains(oldest))
            assertFalse("runner must trim again when the planner/first-packet budget still blocks", body.contains(middle))
            assertTrue("the newest fitting orphan assistant reply must remain", body.contains(newest))
            assertTrue(chat.messages.any { it.role == "user" && it.content == "短消息" })
            val retained = store.messagesFor("a").filter { it.id in setOf(a1, a2, a3) }
            assertEquals(3, retained.size)
            assertTrue("prompt trimming must never delete ledger messages", retained.none { it.deleted })
            assertEquals(listOf(oldest, middle, newest), retained.sortedBy { it.id }.map { it.text })
        } finally {
            scope.cancel()
            scope.coroutineContext[Job]?.join()
            vault.list().forEach { vault.delete(it.id) }
        }
    }

    private fun timezone(): String = java.time.ZoneId.systemDefault().id
}
