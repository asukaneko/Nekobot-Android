package app.lianxu.independent

import android.app.Activity
import android.os.Looper
import androidx.test.ext.junit.rules.ActivityScenarioRule
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class BrowserEnginePolicyTest {
    @get:Rule(order = 0) val fixture = MockChatFixture()
    @get:Rule(order = 1) val host = ActivityScenarioRule(LianxuActivity::class.java)

    private class TestPage(val action: suspend (() -> Unit) -> Unit) : BrowserPageRenderer {
        val destroyed = AtomicBoolean()
        override suspend fun render(activity: Activity, url: String, isCurrent: () -> Boolean, onOpened: () -> Unit, onGone: () -> Unit): BrowserRenderedPage {
            check(Looper.myLooper() == Looper.getMainLooper())
            onOpened()
            action(onGone)
            return BrowserRenderedPage("公开资料",url,"书店在二楼。")
        }
        override fun destroy() {
            check(Looper.myLooper() == Looper.getMainLooper())
            assertTrue(destroyed.compareAndSet(false,true))
        }
    }

    private fun attach(engine: ControlledSystemWebViewEngine) = host.scenario.onActivity(engine::attach)
    private suspend fun read(engine: ControlledSystemWebViewEngine,id: String, max: Int, heal: Boolean=true, role:String=id) =
        engine.read(id,role,"https://example.org/$id",engine.generation,max,heal){true}

    @Test fun limitsAreGlobalAndLeastRecentlyUsedIdlePagesAreDestroyedOnMain() = runBlocking {
        val pages = mutableListOf<TestPage>()
        val engine = ControlledSystemWebViewEngine({TestPage { }.also(pages::add)}, { true })
        attach(engine)
        try {
            read(engine,"one",1)
            read(engine,"two",1)
            assertEquals(1,engine.openPages.value)
            assertTrue(pages[0].destroyed.get())
            engine.setLimit(3)
            read(engine,"three",3)
            read(engine,"four",3)
            assertEquals(3,engine.openPages.value)
            engine.setLimit(2)
            withContext(Dispatchers.Main) {}
            assertTrue(pages[1].destroyed.get())
            assertFalse(pages[2].destroyed.get())
            read(engine,"five",3) // Queued parameters cannot undo the newer limit of two.
            assertEquals(2,engine.openPages.value)
            assertTrue(pages[2].destroyed.get())
            engine.cancelTask("four")
            withContext(Dispatchers.Main) {}
            assertEquals(1,engine.openPages.value)
            engine.closeRole("five")
            withContext(Dispatchers.Main) {}
            assertEquals(0,engine.openPages.value)
        } finally { engine.closeAll() }
    }

    @Test fun crashOrHangMayReopenOnceAndContentBoundariesNeverReopen() = runBlocking {
        suspend fun attempts(heal: Boolean, action: suspend ((() -> Unit),Int) -> Unit): Pair<Int,Result<ResearchEvidence>> {
            val count=AtomicInteger()
            val engine=ControlledSystemWebViewEngine({TestPage { gone -> action(gone,count.incrementAndGet()) }},{true},300)
            attach(engine)
            return try {
                val result=runCatching { read(engine,"one",1,heal) }
                count.get() to result
            } finally { engine.closeAll(); withContext(Dispatchers.Main) {} }
        }
        val recovered=attempts(true){gone,n->if(n==1) gone()}
        assertEquals(2,recovered.first);assertTrue(recovered.second.isSuccess)
        val crash=attempts(true){gone,_->gone()}
        assertEquals(2,crash.first);assertTrue(crash.second.exceptionOrNull() is BrowserReadUnavailable)
        val timeout=attempts(true){_,_->awaitCancellation()}
        assertEquals(2,timeout.first);assertTrue(timeout.second.exceptionOrNull() is BrowserReadUnavailable)
        assertEquals(1,attempts(false){gone,_->gone()}.first)
        assertEquals(1,attempts(true){_,_->throw BrowserReadUnavailable("网页要求验证")}.first)
    }

    @Test fun closeAllRevokesBothActiveAndQueuedReadsAndAllowsOnlyANewRequest() = runBlocking {
        val entered=CompletableDeferred<Unit>()
        val count=AtomicInteger()
        val engine=ControlledSystemWebViewEngine({TestPage { if (count.incrementAndGet()==1){entered.complete(Unit);awaitCancellation()} }},{true})
        attach(engine)
        val oldEpoch=engine.generation
        val active=async { runCatching { read(engine,"first",3) } }
        entered.await()
        val queued=async(start=CoroutineStart.UNDISPATCHED) { runCatching { read(engine,"next",3) } }
        engine.closeAll()
        assertTrue(active.await().exceptionOrNull() is BrowserPageClosed)
        assertTrue(queued.await().exceptionOrNull() is BrowserPageClosed)
        assertTrue(runCatching { engine.read("late","role","https://example.org",oldEpoch,3,true){true} }.exceptionOrNull() is BrowserPageClosed)
        withContext(Dispatchers.Main) {}
        assertEquals(0,engine.openPages.value);assertEquals(1,count.get())
        read(engine,"new",2)
        assertEquals(2,count.get())
        host.scenario.onActivity(engine::detach)
        assertEquals(0,engine.openPages.value)
        assertTrue(runCatching { read(engine,"background",1) }.exceptionOrNull() is BrowserReadUnavailable)
        assertEquals(2,count.get())
    }
}
