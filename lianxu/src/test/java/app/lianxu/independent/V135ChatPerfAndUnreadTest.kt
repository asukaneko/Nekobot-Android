package app.lianxu.independent

import org.junit.Assert.*
import org.junit.Test

/** v135: O(1) large-history unread tracking, steady-state capsule motion reuse, and positive SendSticker wording. */
class V135ChatPerfAndUnreadTest {
    private val role = "synthetic-role"
    private fun msg(id: Long, text: String = "m$id", mine: Boolean = false) = Message(id, role, text, mine, id)

    @Test fun largeHistoryUnreadTrackerIsO1AndAccurateAcrossVoiceReleaseAndDraftHandoff() {
        val baseMessages = (1L..5000L).map { id ->
            msg(id, if (id % 2L == 1L) "用户第 $id 句" else "角色第 $id 句", mine = id % 2L == 1L)
        }.toMutableList()
        var byId = baseMessages.associateBy { it.id }
        val revealed = HashMap<Long, Int>(4).apply { put(5000L, 1) }
        var callbackCount = 0
        fun countRevealed(id: Long): Int {
            callbackCount++
            return revealed[id] ?: 1
        }
        fun nextCallbackCount(): Int {
            val count = callbackCount
            callbackCount = 0
            return count
        }

        val tracker = ChatJumpUnreadTracker()
        val watched = setOf(5000L)

        // First observation with 5,000 messages and one voice-gated tail message.
        var update = tracker.prepare(
            role, baseMessages, null, 0, 0, atBottom = true,
            revealedCount = ::countRevealed, watchedIds = watched, messageById = byId, turnKey = { null },
        )
        tracker.commit(update)
        assertEquals(0, update.snapshot.newCount)
        assertTrue("first observation should touch only tail/watched messages, got $callbackCount", nextCallbackCount() <= 5)

        // 50 steady frames at bottom.
        repeat(50) {
            update = tracker.prepare(
                role, baseMessages, null, 0, 0, atBottom = true,
                revealedCount = ::countRevealed, watchedIds = watched, messageById = byId, turnKey = { null },
            )
            tracker.commit(update)
            assertEquals(0, update.snapshot.newCount)
            assertTrue("atBottom steady call should be O(1), got $callbackCount", nextCallbackCount() <= 5)
        }

        // 50 steady frames scrolled away while voice gate is still at 1 segment.
        repeat(50) {
            update = tracker.prepare(
                role, baseMessages, null, 0, 0, atBottom = false,
                revealedCount = ::countRevealed, watchedIds = watched, messageById = byId, turnKey = { null },
            )
            tracker.commit(update)
            assertEquals(0, update.snapshot.newCount)
            assertTrue("away steady call should be O(1), got $callbackCount", nextCallbackCount() <= 5)
        }

        // Voice gate lifts (1 -> 2) and leaves watchedIds while scrolled away: counts exactly 1 and caps at 1.
        revealed[5000L] = 2
        repeat(10) {
            update = tracker.prepare(
                role, baseMessages, null, 0, 0, atBottom = false,
                revealedCount = ::countRevealed, watchedIds = emptySet(), messageById = byId, turnKey = { null },
            )
            tracker.commit(update)
            assertEquals(1, update.snapshot.savedNew)
            assertEquals(1, update.snapshot.newCount)
            assertTrue("post-release away call should be O(1), got $callbackCount", nextCallbackCount() <= 5)
        }

        // Returning to bottom clears unread count and cleans up unwatched seenRevealed keys.
        update = tracker.prepare(
            role, baseMessages, null, 0, 0, atBottom = true,
            revealedCount = ::countRevealed, watchedIds = emptySet(), messageById = byId, turnKey = { null },
        )
        tracker.commit(update)
        assertEquals(0, update.snapshot.newCount)
        assertTrue("seenRevealed should clear unwatched settled entries", update.state.seenRevealed.isEmpty())
        assertTrue(nextCallbackCount() <= 5)

        // Thinking-only incoming message (0 revealed bubbles) while away must stay silent.
        baseMessages += msg(5001L, "", mine = false)
        byId = baseMessages.associateBy { it.id }
        revealed[5001L] = 0
        update = tracker.prepare(
            role, baseMessages, null, 0, 0, atBottom = false,
            revealedCount = ::countRevealed, watchedIds = emptySet(), messageById = byId, turnKey = { null },
        )
        tracker.commit(update)
        assertEquals(0, update.snapshot.newCount)
        assertTrue(nextCallbackCount() <= 5)

        // Fully watched draft hands off to its saved message without recounting.
        update = tracker.prepare(
            role, baseMessages, "turn-draft" to 1, 2, 2, atBottom = true,
            revealedCount = ::countRevealed, watchedIds = emptySet(), messageById = byId, turnKey = { null },
        )
        tracker.commit(update)
        nextCallbackCount()
        update = tracker.prepare(
            role, baseMessages, "turn-draft" to 1, 2, 2, atBottom = false,
            revealedCount = ::countRevealed, watchedIds = emptySet(), messageById = byId, turnKey = { null },
        )
        tracker.commit(update)
        assertEquals(0, update.snapshot.newCount)
        nextCallbackCount()

        baseMessages += msg(5002L, "草稿落库", mine = false)
        byId = baseMessages.associateBy { it.id }
        update = tracker.prepare(
            role, baseMessages, null, 0, 0, atBottom = false,
            revealedCount = ::countRevealed, watchedIds = emptySet(), messageById = byId,
            turnKey = { id -> if (id == 5002L) "turn-draft" to 1 else null },
        )
        tracker.commit(update)
        assertTrue(5002L in update.snapshot.exemptAssistantIds)
        assertEquals(0, update.snapshot.newCount)
        assertTrue(nextCallbackCount() <= 5)

        // A genuinely new message after the exempted one counts as 1.
        baseMessages += msg(5003L, "下一条新消息", mine = false)
        byId = baseMessages.associateBy { it.id }
        update = tracker.prepare(
            role, baseMessages, null, 0, 0, atBottom = false,
            revealedCount = ::countRevealed, watchedIds = emptySet(), messageById = byId,
            turnKey = { id -> if (id == 5002L) "turn-draft" to 1 else null },
        )
        tracker.commit(update)
        assertEquals(1, update.snapshot.savedNew)
        assertEquals(1, update.snapshot.newCount)
        assertTrue(nextCallbackCount() <= 5)
    }

    @Test fun capsuleMotionTrackerReusesSeenAndEventsReferencesWhenSteady() {
        val tool = ChatToolActivity("t1", 1, "让我想一想", "success", kind = ChatToolActivity.READ, tool = "agent_memory_read", recallGroup = "r")
        val pill = MemoryPill("b1", role, 1, 1, 0)
        val initialFrames = chatCapsuleFrames(listOf(tool), listOf(pill))
        val tracker = ChatCapsuleMotionTracker(initialFrames)

        val first = tracker.prepare(initialFrames, 100L, 1f)
        assertSame(initialFrames, first.seen)
        assertTrue(first.events.isEmpty())
        tracker.commit(first)

        val second = tracker.prepare(initialFrames, 250L, 1f)
        assertSame(first.seen, second.seen)
        assertSame(first.events, second.events)

        // After a new capsule finishes animating, steady recompositions also reuse references.
        val updatedFrames = chatCapsuleFrames(listOf(tool, tool.copy(id = "t2", state = "running")), listOf(pill))
        val animating = tracker.prepare(updatedFrames, 300L, 1f)
        assertEquals(1, animating.events.size)
        tracker.commit(animating)

        val finishedFrames = chatCapsuleFrames(listOf(tool, tool.copy(id = "t2", state = "success")), listOf(pill))
        val fading = tracker.prepare(finishedFrames, 350L, 1f)
        tracker.commit(fading)
        val settled = tracker.prepare(finishedFrames, 3000L, 1f)
        assertTrue(settled.events.isEmpty())
        tracker.commit(settled)

        val steadyAfter = tracker.prepare(finishedFrames, 3100L, 1f)
        assertSame(settled.seen, steadyAfter.seen)
        assertSame(settled.events, steadyAfter.events)
    }

    @Test fun sendStickerDefinitionGuidesMultiBubblePositivelyWithoutNegativeExamples() {
        val plainDesc = org.json.JSONObject(com.google.gson.Gson().toJson(SendSticker.definition))
            .getJSONObject("function").getString("description")
        val voiceDesc = org.json.JSONObject(com.google.gson.Gson().toJson(SendSticker.definition(true)))
            .getJSONObject("function").getString("description")

        for (desc in listOf(plainDesc, voiceDesc)) {
            assertTrue(desc.contains("按发送顺序把每条独立文字气泡分别放进一个 type=text（或用空行隔开）"))
            assertTrue(desc.contains("type=sticker"))
            assertTrue(desc.contains("sticker_only=true"))
            assertTrue(desc.contains("一次即可直接发出"))
            for (forbidden in listOf("不要", "禁止", "严禁", "切勿", "不得")) {
                assertFalse("must not contain negative phrasing '$forbidden': $desc", desc.contains(forbidden))
            }
        }
        assertTrue(voiceDesc.contains("type=voice"))
        assertTrue(voiceDesc.contains("口语原话 text"))
    }
}
