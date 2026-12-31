package com.nekobot.app.data.local.ai

import com.nekobot.app.data.local.db.CharacterLifeEntity
import com.nekobot.app.data.local.db.LocalSessionEntity
import com.nekobot.app.data.local.supportsLife
import com.nekobot.app.data.model.CharacterLife
import com.nekobot.app.data.model.LifeClock
import com.nekobot.app.data.model.LifeField
import org.junit.Assert.*
import org.junit.Test

class CharacterLifeTest {
    private val real = CharacterLifeEntity("demo-session", "demo-role", enabled = true)
    private val hour = 3_600_000L

    @Test fun onlySupportedSessionsCanSimulateLife() {
        val session = LocalSessionEntity("demo", "demo", characterId = "demo-role", createdAt = "1", updatedAt = "1")
        assertTrue(session.supportsLife())
        assertFalse(session.copy(characterId = null).supportsLife())
        assertFalse(session.copy(id = "temp_demo").supportsLife())
        assertFalse(session.copy(companionMode = true).supportsLife())
        assertFalse(session.copy(sessionMode = "group").supportsLife())
        assertFalse(session.copy(sessionMode = "agent").supportsLife())
        assertTrue(session.copy(sessionMode = "agent", inheritCharacter = true).supportsLife())
    }

    @Test fun realTimeCapsBackgroundAndResumesAfterNewUserMessage() {
        val first = LifeSimulator.plan(real, hour, "a", "", 0, background = true)!!.next
        assertEquals(25 * hour, LifeSimulator.dueAt(first, "a"))
        assertNull(LifeSimulator.plan(first, 2 * hour, "a", "", 1, background = true))
        val second = LifeSimulator.plan(first, 25 * hour, "a", "", 1, background = true)!!.next
        assertNull(LifeSimulator.dueAt(second, "a"))
        assertNull(LifeSimulator.plan(second, 120 * hour, "a", "", 1, background = true))
        val returned = LifeSimulator.plan(second, 120 * hour, "b", "", 2)!!
        assertTrue(returned.timeContext.contains("95小时"))
        assertEquals(0, returned.next.idleRuns)
        assertNull(LifeSimulator.plan(returned.next, 120 * hour, "c", "", 3))
        assertNull(LifeSimulator.plan(real.copy(enabled = false), hour, "a", "", 0))
        assertNull(LifeSimulator.plan(real, hour, "a", "", 0, hours = 1))
    }

    @Test fun storyUsesSceneTimeOrTurnCountAndIgnoresWallTime() {
        val row = real.copy(clock = "story", fields = """{"activity":"demo"}""", storyTime = "清晨", storyTurn = 2)
        assertNull(LifeSimulator.dueAt(row, null))
        assertNull(LifeSimulator.plan(row, 999 * hour, null, "清晨", 40))
        assertNull(LifeSimulator.plan(row, hour, null, "傍晚", 3, background = true))
        assertNull(LifeSimulator.plan(row, hour, null, "傍晚", 3, hours = 24))
        val changed = LifeSimulator.plan(row, hour, null, "傍晚", 3)!!
        assertEquals("傍晚", changed.label)
        assertNull(LifeSimulator.plan(changed.next, 60 * hour, null, "傍晚", 4))
        assertNull(LifeSimulator.plan(row, 999 * hour, null, "", 7))
        assertEquals("#8", LifeSimulator.plan(row, hour, null, "", 8)?.label)
    }

    @Test fun manualOnlyAdvancesOnExplicitAllowedSteps() {
        val manual = real.copy(clock = "manual")
        assertNull(LifeSimulator.dueAt(manual, null))
        assertNull(LifeSimulator.plan(manual, 999 * hour, "b", "傍晚", 44))
        assertNull(LifeSimulator.plan(manual, hour, null, "", 0, background = true, hours = 1))
        assertNull(LifeSimulator.plan(manual, hour, null, "", 0, hours = 48))
        assertNull(LifeSimulator.plan(manual.copy(enabled = false), hour, null, "", 0, hours = 1))
        val step = LifeSimulator.plan(manual, hour, null, "", 0, hours = 6)!!
        assertEquals(6L, step.next.manualHours)
        assertEquals("+30h", LifeSimulator.plan(step.next, hour, null, "", 0, hours = 24)?.label)
    }

    @Test fun partialUpdatesPreserveLongTermGoalsAndAllowClearingPlans() {
        val previous = mapOf(LifeField.LONG_GOAL to "demo-goal", LifeField.PROMISE to "demo-plan")
        val raw = """```json
            {"experience":"demo-event","activity":"demo-task","longGoal":null,"hobbies":"demo-hobby","promise":"-","unknown":"ignored"}
            ```"""
        val result = LifeSimulator.decode(raw, previous)!!
        assertEquals("demo-event", result.experience)
        assertEquals("demo-goal", result.fields[LifeField.LONG_GOAL])
        assertEquals("demo-hobby", result.fields[LifeField.HOBBIES])
        assertFalse(LifeField.PROMISE in result.fields)
        assertEquals(result.fields, LifeSimulator.fields(LifeSimulator.encode(result.fields).toString()))
        assertNull(LifeSimulator.decode("error", previous))
        assertNull(LifeSimulator.decode("""{"experience":"demo"}""", previous))
        assertNull(LifeSimulator.decode("""{"activity":"demo","experience":[]}""", previous))
        val life = CharacterLife(true, LifeClock.MANUAL, previous, listOf("demo-event"))
        val prompt = LifeSimulator.prompt(life)
        assertTrue("demo-event" in prompt && "demo-plan" in prompt)
        assertEquals("", LifeSimulator.prompt(life.copy(enabled = false)))
    }
}
