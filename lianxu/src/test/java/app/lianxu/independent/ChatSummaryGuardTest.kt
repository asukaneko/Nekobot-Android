package app.lianxu.independent

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ChatSummaryGuardTest {
    private val failed = MemoryBatchRepository.Failure("b","SUMMARY_TIMEOUT","",1,1,10,1)
    private fun guard(count: Int, recent: Int = 20, batch: Int = 10, adaptive: Boolean = false,
                      failure: Boolean = false, review: Boolean = false, running: Boolean = false, show: Boolean = false) =
        ChatSummaryGuard.evaluate(MemoryRules(recent, batch, adaptiveContext = adaptive), count,
            failed.takeIf { failure }, running, review, show)

    @Test fun dynamicCapAllowsEqualityAndHandlesOverflow() {
        for ((recent, batch) in listOf(20 to 10, 40 to 20, 80 to 30)) {
            assertEquals(ChatSummaryGuard.State.Hidden, guard(recent + batch, recent, batch).state)
            val over = guard(recent + batch + 1, recent, batch)
            assertTrue(over.sendBlocked)
            assertEquals("立即总结", over.primary)
            assertTrue(over.description.contains("$recent + $batch = ${recent + batch}"))
        }
        assertFalse(guard(Int.MAX_VALUE, Int.MAX_VALUE, Int.MAX_VALUE).sendBlocked)
    }

    @Test fun failuresAndReviewsInGraceAndOverCap() {
        for (review in listOf(true,false)) {
            val warning = guard(30, failure=true, review=review)
            assertEquals(ChatSummaryGuard.State.Warning, warning.state)
            assertFalse(warning.sendBlocked)
            assertEquals("第 1—10 轮", warning.label)
            assertEquals(if(review) "去核对" else "重试总结", warning.primary)
            if(!review) assertTrue(warning.description.contains(MemoryRepairFeedback.reason(failed.code)))
            val block = guard(31, failure=true, review=review)
            assertTrue(block.sendBlocked)
            assertEquals("卡在第 1—10 轮", block.label)
            assertEquals(warning.primary, block.primary)
        }
        assertEquals("记忆总结待核对", guard(5, review=true).title)
    }

    @Test fun runningUnlocksWithinLimitAndOrdinaryBackgroundStaysQuiet() {
        assertEquals("还剩 3 批",guard(41,running=true).label)
        assertTrue(guard(31,running=true).sendBlocked)
        assertFalse(guard(30,running=true,show=true).sendBlocked)
        assertEquals(ChatSummaryGuard.State.Running, guard(30,running=true,show=true).state)
        assertEquals(ChatSummaryGuard.State.Hidden, guard(30,running=true).state)
        assertEquals("还剩 1 批",guard(2,running=true,show=true).label)
    }

    @Test fun adaptiveModeShowsOnlyActionableNotices() {
        assertEquals(ChatSummaryGuard.State.Hidden,guard(90,adaptive=true,running=true).state)
        assertFalse(guard(90,adaptive=true,review=true).sendBlocked)
        assertEquals(ChatSummaryGuard.State.Warning,guard(90,adaptive=true,failure=true).state)
        assertEquals("整理中",guard(90,adaptive=true,failure=true,running=true).label)
    }

    @Test fun retryRunsThreeSeparateBatchesAndOnlyForcesFirst() = runBlocking {
        var left = 45
        val calls = mutableListOf<Boolean>()
        val result = catchUpBatches(true, { left > 20 }) { force ->
            calls += force
            left -= 10
            ProcessingRun(true, changed=true)
        }
        assertEquals(ProcessingRun(true, changed=true), result)
        assertEquals(listOf(true,false,false), calls)
        assertEquals(15, left)
    }

    @Test fun failureStopsAndKeepsEarlierProgress() = runBlocking {
        var calls = 0
        val result = catchUpBatches(true, { true }) {
            if (++calls == 2) ProcessingRun(false,"MANUAL_RETRY") else ProcessingRun(true, changed=true)
        }
        assertEquals(2,calls)
        assertEquals(ProcessingRun(false,"MANUAL_RETRY",true),result)
    }

    @Test fun newRuleIsUsedAfterEachCommit() = runBlocking {
        var recent = 20
        var left = 45
        val result = catchUpBatches(false, { left > recent }) {
            left -= 10
            recent = 40
            ProcessingRun(true,changed=true)
        }
        assertTrue(result.success)
        assertEquals(35,left)
    }
}
