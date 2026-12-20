package app.lianxu.independent

import org.junit.Assert.*
import org.junit.Test

class MessageResendTest {
    private val own=Message(42,"role","原话",true,1)
    private val latest=ChatTurn("turn","role",42,null,TurnState.SUPERSEDED,1,"model",null)

    @Test fun retryOnlyUnansweredLatestStoppedTurnsIncludingImageOnly(){
        for(state in listOf(TurnState.CANCELLED,TurnState.FAILED,TurnState.INTERRUPTED,TurnState.SUPERSEDED)){
            val turn=latest.copy(state=state)
            assertEquals(MessageResend.RETRY,own.copy(text="").resendAction(turn))
            assertEquals(MessageResend.SEND_TEXT,own.resendAction(turn.copy(assistantMessageId=43)))
            assertEquals(MessageResend.SEND_TEXT,own.resendAction(turn.copy(userMessageId=44)))
        }
        assertNull(own.resendAction(latest.copy(state=TurnState.PENDING)))
        assertNull(own.copy(mine=false).resendAction(latest))
        assertNull(own.copy(deleted=true).resendAction(latest))
        assertEquals(MessageResend.RETRY,own.copy(text="【已撤回】").resendAction(latest))
        assertNull(own.copy(text="").resendAction(null))
        assertEquals(MessageResend.SEND_TEXT,own.resendAction(latest.copy(state=TurnState.COMPLETED)))
    }
}
