package app.lianxu.independent

import org.junit.Assert.*
import org.junit.Test

class EditedMemoryCountsTest {
    @Test fun onlyChangedCountsHaveTheNewLimit() {
        val old = MemoryRules(relatedCount=150, reviewRounds=175)
        assertEquals(old, MemoryRules.from(old.json()))
        assertTrue(old.copy(immediateWrite=true).editedCountsValid(old))
        for (value in listOf(1, 100, 101, Int.MAX_VALUE)) {
            assertEquals(value<=100, old.copy(relatedCount=value).editedCountsValid(old))
            assertEquals(value<=100, old.copy(reviewRounds=value).editedCountsValid(old))
        }
    }
}
