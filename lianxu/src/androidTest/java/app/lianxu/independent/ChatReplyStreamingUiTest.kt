package app.lianxu.independent

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import java.util.concurrent.atomic.AtomicInteger

class ChatReplyStreamingUiTest {
    private val allowBody = CompletableDeferred<Unit>()
    private val calls = AtomicInteger()
    private val reply = "那今晚先休息一下"
    private val client = object : TextChatClient {
        override suspend fun complete(config: ModelConfig, key: String, request: TextChatRequest) =
            syntheticCompanionStage(request) ?: syntheticFinalReply(request, TextChatResult.Success(reply))

        override suspend fun streamEvents(config: ModelConfig, key: String, request: TextChatRequest,
                                          onEvent: suspend (TextStreamEvent) -> Unit): TextChatResult {
            syntheticCompanionStage(request)?.let { return it }
            calls.incrementAndGet()
            allowBody.await()
            onEvent(TextStreamEvent.Content(reply))
            return TextChatResult.Success(reply)
        }
    }
    @get:Rule(order=0) val fixture=MockChatFixture({client})
    @get:Rule(order=1) val nativeStream=object:ExternalResource(){
        private lateinit var previous:()->TextChatClient
        override fun before(){
            previous=AppServices.createTextClient;AppServices.createTextClient={client}
            ModelVault(InstrumentationRegistry.getInstrumentation().targetContext,fixture.namespace).let{v->
                val model=v.list().single();v.save(model.copy(contextTokens=131072,outputTokens=16384),"synthetic-key-only")
            }
        }
        override fun after(){AppServices.createTextClient=previous}
    }
    @get:Rule(order=2) val ui=createAndroidComposeRule<LianxuActivity>()
    private lateinit var vm:AppState
    // Sample the label only once the 220ms page slide has settled.
    private fun start(input:String="今天有点累，想聊点轻松的。"){
        ui.activityRule.scenario.onActivity{vm=ViewModelProvider(it)[AppState::class.java]}
        ui.waitUntil(15000){vm.ready}
        ui.runOnIdle{vm.open("chat","seed-lin");assertTrue(vm.send(input))}
        ui.waitUntil(15000){calls.get()==1&&vm.turns.any{it.friendId=="seed-lin"}}
    }
    @After fun release() { allowBody.complete(Unit) }

    @Test fun cancelledEmptyTurnHasNoStatusOrRetryRow(){
        start()
        val turn=vm.turns.single{it.friendId=="seed-lin"}
        ui.runOnIdle {
            assertFalse(vm.resendMessage(vm.messages.single{it.id==turn.userMessageId}))
            vm.cancelChat(turn.friendId)
        }
        ui.waitUntil(15000){vm.turns.single{it.id==turn.id}.state==TurnState.CANCELLED}
        ui.onNodeWithTag("turn-state-${turn.id}").assertDoesNotExist()
        ui.onNodeWithTag("retry-turn-${turn.id}").assertDoesNotExist()
        ui.onNodeWithText("已取消，没有自动重发。").assertDoesNotExist()
    }
    @Test fun stoppedBeforeFirstBubbleResendsOriginalTurnFromMenu(){
        val input="这句话只留一个气泡"
        start(input)
        val turn=vm.turns.single{it.friendId=="seed-lin"}
        ui.onNodeWithTag("bubble-${turn.userMessageId}-0",true).performTouchInput{longClick()}
        ui.onNodeWithTag("chat-menu-resend").assertDoesNotExist()
        ui.onNodeWithTag("chat-menu-dismiss").performClick()
        ui.onNodeWithTag("cancel-turn-${turn.id}").performClick()
        ui.waitUntil(15000){vm.turns.single{it.id==turn.id}.state==TurnState.SUPERSEDED}
        ui.onNodeWithText("已取消，没有自动重发。").assertDoesNotExist()
        ui.onNodeWithTag("retry-turn-${turn.id}").assertDoesNotExist()
        ui.onNodeWithTag("bubble-${turn.userMessageId}-0",true).performTouchInput{longClick()}
        ui.onNodeWithTag("chat-menu-copy").assertIsDisplayed()
        ui.onNodeWithTag("chat-menu-quote").assertIsDisplayed()
        ui.onNodeWithTag("chat-menu-resend").assertIsDisplayed().performClick()
        ui.waitUntil(15000){calls.get()==2}
        allowBody.complete(Unit)
        ui.waitUntil(20000){vm.turns.single{it.id==turn.id}.state==TurnState.COMPLETED}
        assertEquals(2,vm.turns.single{it.id==turn.id}.attempt)
        assertEquals(1,vm.messages.count{it.mine&&it.text==input})
        assertTrue(vm.messages.any{!it.mine&&it.text==reply})
    }
}
