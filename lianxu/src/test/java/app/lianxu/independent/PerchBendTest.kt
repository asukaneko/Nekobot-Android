package app.lianxu.independent

import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class PerchBendTest {
    private val left = floatArrayOf(5f, 21.3f)
    private val right = floatArrayOf(8.5f, 18.3f)
    private fun bend(t: Float) = PerchBend.at(t, left, right, .32f)

    @Test fun rootStaysFixedAndBothEndsOfTheLoopAreStill() {
        for (t in listOf(0f, 4.80f, 6.1f, 12f, 22.5f, 24f)) {
            assertSame(PerchBend.Still, bend(t))
            assertEquals(0f, bend(t).offset(1430f), 0f)
        }
        for (tick in 0..2400) {
            val frame = bend(tick / 100f)
            assertEquals(0f, frame.offset(420f), 0f)
            for (x in listOf(790f, 884f, 1087f, 1159f, 1440f, 1548f)) {
                assertTrue(abs(frame.offset(x)) < 21f)
            }
        }
    }

    @Test fun bothBirdsLoadReleaseAndDampOnEachOfTheirHops() {
        for (start in left + right) {
            val isLeft = left.any { it == start }
            val near = if (isLeft) 830f else 1135f
            val far = if (isLeft) 1135f else 830f
            assertTrue(bend(start).offset(near) > 8f)
            assertTrue(bend(start + .125f).offset(near) < -10f)
            assertEquals(0f, bend(start + .32f).offset(near), .01f)
            val landing = bend(start + .39f)
            assertTrue(landing.offset(near) in 17f..20f)
            assertTrue(landing.offset(far) in 1f..12f)
            assertTrue(bend(start + .55f).offset(near) in -8f..-4f)
            assertTrue(abs(bend(start + .92f).offset(near)) < .4f)
        }
    }

    @Test fun leafFollowsTheImpactAndSettlesBeforeTheNextHop() {
        for (start in left + right) {
            val tipAtContact = bend(start + .32f).offset(1548f)
            val tipAfter = bend(start + .45f).offset(1548f)
            assertTrue(tipAtContact < 0f)
            assertTrue(tipAfter > 5f)
            assertEquals(0f, bend(start + 1.07f).offset(1548f), 0f)
        }
    }
}
