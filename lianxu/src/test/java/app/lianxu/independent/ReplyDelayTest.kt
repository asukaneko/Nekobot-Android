package app.lianxu.independent

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class ReplyDelayTest {
    @Test fun integerBoundsAndDefault() {
        assertEquals(2,ReplyDelay.DEFAULT)
        for(i in 0..30)assertEquals(i,ReplyDelay.parse(i.toString()))
        for(raw in listOf("","-1","31","1.5","abc"))assertNull(ReplyDelay.parse(raw))
    }
    @Test fun releaseAndZeroBypassPause()=runBlocking {
        val gate=ReplyWait()
        gate.pause(true)
        withTimeout(500){gate.await(0)}
        val waiting=async(start=CoroutineStart.UNDISPATCHED){gate.await(30)}
        assertFalse(waiting.isCompleted)
        gate.release()
        gate.pause(true)
        withTimeout(500){waiting.await()}
    }
}
