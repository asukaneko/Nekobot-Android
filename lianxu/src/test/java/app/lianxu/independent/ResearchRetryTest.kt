package app.lianxu.independent

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class ResearchRetryTest {
    @Test fun fiveBackoffsAreSharedAcrossReadsAndNeverReplayAnUncertainCharge() = runBlocking {
        val waits = mutableListOf<Long>()
        val retry = ResearchRetry { waits.add(it) }
        var calls = 0
        assertEquals("ok", retry.read({}) {
            if (++calls <= 2) throw ResearchTransportFailure("not connected")
            "ok"
        })
        try { retry.read({}) { calls++; throw ResearchTransportFailure("not connected") } }
        catch (_: ResearchTransportFailure) { }
        assertEquals(listOf(250L, 500L, 1000L, 2000L, 4000L), waits)
        assertEquals(7, calls)
        var uncertain = 0
        try { ResearchRetry { fail("must not replay") }.read({}) { uncertain++; throw IOException("response unknown") } }
        catch (_: IOException) { }
        assertEquals(1, uncertain)
    }

    @Test fun cancellationDuringBackoffPreventsAnotherRequest() = runBlocking {
        var calls = 0
        try { ResearchRetry { throw CancellationException() }.read({}) { calls++; throw ResearchTransportFailure("offline") } }
        catch (_: CancellationException) { }
        assertEquals(1, calls)
    }
}
