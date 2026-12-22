package app.lianxu.independent

import org.junit.Assert.*
import org.junit.Test

class MemoryEditTargetTest {
    private val opened = StoredMemory("memory", "role", MemoryCategory.STATE_FACT, "原文", createdAt = 1L)

    @Test fun laterRevisionConflictsEvenWhenTheTextMatches() {
        val draft = MemoryEditTarget(opened)
        assertSame(opened, draft.requireCurrent(opened))
        val locked = opened.copy(version = opened.version + 1, locked = true)
        assertEquals("MEMORY_EDIT_CONFLICT", assertThrows(ProcessingRejected::class.java) { draft.requireCurrent(locked) }.code)
        assertSame(locked, MemoryEditTarget(locked).requireCurrent(locked))
    }

    @Test fun deletedOrDifferentMemoryCannotReceiveTheDraft() {
        val draft = MemoryEditTarget(opened)
        for (other in listOf(null, opened.copy(userDeleted = true), opened.copy(id = "other"))) {
            assertEquals("MEMORY_EDIT_CONFLICT", assertThrows(ProcessingRejected::class.java) { draft.requireCurrent(other) }.code)
        }
    }
}
