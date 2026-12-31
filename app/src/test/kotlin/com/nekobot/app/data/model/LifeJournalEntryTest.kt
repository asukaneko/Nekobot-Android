package com.nekobot.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Test

class LifeJournalEntryTest {
    @Test fun keepsStoryTimeAndOnlyRemovesLeadingStamp() {
        val entry = LifeJournalEntry.from("demo", "2026-01-01", "demo-task",
            "[Day 2 [evening]] demo [entry]\nsecond line")
        assertEquals("Day 2 [evening]", entry.stamp)
        assertEquals("demo [entry]\nsecond line", entry.body)
        assertEquals("demo-task", entry.activity)
    }

    @Test fun keepsUnstampedTextAndOmitsDuplicateTitle() {
        val entry = LifeJournalEntry.from("demo", "", "demo", "demo")
        assertEquals("", entry.stamp)
        assertEquals("", entry.activity)
        assertEquals("demo", entry.body)
    }
}
