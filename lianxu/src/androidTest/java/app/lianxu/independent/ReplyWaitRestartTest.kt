package app.lianxu.independent

import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ReplyWaitRestartTest {
    private val replies=mutableListOf<String>()
    @get:Rule val fixture=MockChatFixture({ object:TextChatClient {
        override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
            syntheticCompanionStage(request)?.let { return it }
            synchronized(replies) { replies+=request.latestUserText() }
            return syntheticFinalReply(request,TextChatResult.Success("收到"))
        }
    } })

    @Test fun survivesProcessDeathBeforeDispatchOnly():Unit=runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val checkpoint=seedAndStopFixture(context,"wait",fixture.database)
        val queued=requireNotNull(checkpoint.getString("queued"))
        val started=requireNotNull(checkpoint.getString("started"))
        Store(context,fixture.database).use { store ->
            val ledger=ChatLedger(store)
            ActivityScenario.launch(LianxuActivity::class.java).use { scenario ->
                scenario.onActivity { ViewModelProvider(it)[AppState::class.java] }
                withTimeout(20000){while(ledger.all().none{it.id==queued && it.state==TurnState.COMPLETED})delay(100)}
                assertEquals(TurnState.INTERRUPTED,ledger.all().single{it.id==started}.state)
                assertEquals(1,store.messagesFor("seed-lin").count{!it.mine && it.text=="收到"})
                assertFalse(synchronized(replies){replies.any{"已经放行" in it}})
                assertTrue(ledger.waitingTurns().isEmpty())
            }
        }
    }
}
