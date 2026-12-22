package app.lianxu.independent

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.URL
import java.security.cert.Certificate
import javax.net.ssl.HttpsURLConnection

/** Protocol-level normal empty completion must be distinguishable from truncation, refusal and malformed streams. */
class EmptyNormalCompletionTest {
    private val key="synthetic-empty-normal-key-0001"
    private val request=TextChatRequest(listOf(WireMessage("user","synthetic request")),outputLimit=256)
    private val chat=ModelConfig("chat","Synthetic","custom","https://example.invalid/v1","chat-model",64000,4096)
    private val anthropic=ModelConfig("anth","Synthetic","anthropic","https://api.anthropic.com/v1","claude-haiku-5-5",64000,4096)
    private val responses=ModelConfig("resp","Synthetic","custom-responses","https://relay.example.com/v1","relay-model",64000,4096)

    private class Reply(url:URL,private val status:Int,private val body:String,private val mime:String):HttpsURLConnection(url) {
        override fun setRequestProperty(key:String,value:String?) {}
        override fun getOutputStream():OutputStream=ByteArrayOutputStream()
        override fun getResponseCode():Int=status
        override fun getResponseMessage():String?=null
        override fun getContentType():String=mime
        override fun getInputStream():InputStream=ByteArrayInputStream(body.toByteArray(Charsets.UTF_8))
        override fun getErrorStream():InputStream=ByteArrayInputStream(body.toByteArray(Charsets.UTF_8))
        override fun getCipherSuite()="fixture"
        override fun getLocalCertificates():Array<Certificate>?=null
        override fun getServerCertificates():Array<Certificate> = emptyArray()
        override fun connect() {}
        override fun disconnect() {}
        override fun usingProxy()=false
    }

    private fun client(status:Int,body:String,mime:String)=HttpsTextChatClient(HttpsConnectionFactory{url->Reply(url,status,body,mime)})
    private fun complete(config:ModelConfig,body:String,status:Int=200,mime:String="application/json")=
        runBlocking{client(status,body,mime).complete(config,key,request)}
    private fun stream(config:ModelConfig,sse:String,status:Int=200)=
        runBlocking{client(status,sse,"text/event-stream").streamEvents(config,key,request){}}
    private fun assertEmptyNormal(result:TextChatResult,expected:Boolean,label:String){
        val failure=result as? TextChatResult.Failure ?: throw AssertionError("$label should be a FORMAT failure")
        assertEquals(label,ChatFailure.FORMAT,failure.reason)
        assertEquals(label,expected,failure.emptyNormalCompletion)
    }
    private fun assertInvalid(result:TextChatResult,label:String){
        val failure=result as? TextChatResult.Failure ?: throw AssertionError("$label should fail")
        assertFalse("$label must not be treated as a normal empty completion",failure.emptyNormalCompletion)
    }
    private fun assertFailure(result:TextChatResult,reason:ChatFailure,label:String){
        val failure=result as? TextChatResult.Failure ?: throw AssertionError("$label should fail")
        assertEquals(label,reason,failure.reason)
        assertFalse("$label must not be treated as a normal empty completion",failure.emptyNormalCompletion)
    }
    private fun sse(vararg events:String)=events.joinToString(""){"$it\n\n"}
    private fun data(json:String)="data: $json"
    private fun event(name:String,json:String)="event: $name\ndata: $json"

    private val chatNormal=sse(
        data("""{"choices":[{"index":0,"delta":{"role":"assistant"}}]}"""),
        data("""{"choices":[{"index":0,"delta":{},"finish_reason":"stop"}]}"""),
        data("[DONE]")
    )
    private val anthropicNormal=sse(
        event("message_start","""{"type":"message_start","message":{"id":"m1","type":"message","role":"assistant","content":[]}}"""),
        event("message_delta","""{"type":"message_delta","delta":{"stop_reason":"end_turn"}}"""),
        event("message_stop","""{"type":"message_stop"}""")
    )
    private val responsesNormal=sse(
        event("response.created","""{"type":"response.created","response":{"id":"r1"}}"""),
        event("response.completed","""{"type":"response.completed","response":{"id":"r1","status":"completed","output":[]}}""")
    )

    @Test fun normalEmptyCompletionIsMarkedForAllThreeProtocolsStreamingAndNonStreaming(){
        assertEmptyNormal(complete(chat,"""{"choices":[{"finish_reason":"stop","message":{"role":"assistant","content":"   "}}]}"""),true,"chat nonstream")
        assertEmptyNormal(stream(chat,chatNormal),true,"chat stream")
        assertEmptyNormal(complete(anthropic,"""{"content":[],"stop_reason":"end_turn"}"""),true,"anthropic nonstream")
        assertEmptyNormal(stream(anthropic,anthropicNormal),true,"anthropic stream")
        assertEmptyNormal(complete(responses,"""{"id":"r","status":"completed","output":[]}"""),true,"responses nonstream")
        assertEmptyNormal(stream(responses,responsesNormal),true,"responses stream")
        assertEmptyNormal(complete(chat,"""{"choices":[{"finish_reason":"stop","message":{"role":"assistant","content":""}}]}""",status=201),false,"non-200 status")
    }

    @Test fun truncatedAndFilteredEmptyCompletionsNeverCountAsNormal(){
        assertInvalid(complete(chat,"""{"choices":[{"finish_reason":"length","message":{"role":"assistant","content":""}}]}"""),"chat length")
        assertInvalid(stream(chat,sse(
            data("""{"choices":[{"index":0,"delta":{},"finish_reason":"length"}]}"""),
            data("[DONE]")
        )),"chat stream length")
        assertInvalid(complete(chat,"""{"choices":[{"finish_reason":"content_filter","message":{"role":"assistant","content":""}}]}"""),"chat filter")
        assertInvalid(stream(chat,sse(
            data("""{"choices":[{"index":0,"delta":{},"finish_reason":"content_filter"}]}"""),
            data("[DONE]")
        )),"chat stream filter")
        assertInvalid(complete(anthropic,"""{"content":[],"stop_reason":"max_tokens"}"""),"anthropic max_tokens")
        assertInvalid(stream(anthropic,sse(
            event("message_start","""{"type":"message_start","message":{"id":"m","content":[]}}"""),
            event("message_delta","""{"type":"message_delta","delta":{"stop_reason":"max_tokens"}}"""),
            event("message_stop","""{"type":"message_stop"}""")
        )),"anthropic stream max_tokens")
        assertInvalid(complete(anthropic,"""{"content":[],"stop_reason":"refusal"}"""),"anthropic refusal")
        assertInvalid(stream(anthropic,sse(
            event("message_start","""{"type":"message_start","message":{"id":"m","content":[]}}"""),
            event("message_delta","""{"type":"message_delta","delta":{"stop_reason":"refusal"}}"""),
            event("message_stop","""{"type":"message_stop"}""")
        )),"anthropic stream refusal")
        assertInvalid(complete(responses,"""{"id":"r","status":"incomplete","incomplete_details":{"reason":"max_output_tokens"},"output":[]}"""),"responses incomplete")
        assertInvalid(stream(responses,sse(
            event("response.incomplete","""{"type":"response.incomplete","response":{"id":"r","status":"incomplete","incomplete_details":{"reason":"max_output_tokens"},"output":[]}}""")
        )),"responses stream incomplete")
        assertInvalid(complete(responses,"""{"id":"r","status":"completed","output":[{"type":"message","role":"assistant","content":[{"type":"refusal","refusal":"no"}]}]}"""),"responses refusal")
        assertInvalid(stream(responses,sse(
            event("response.refusal.delta","""{"type":"response.refusal.delta","output_index":0,"delta":"no"}"""),
            event("response.completed","""{"type":"response.completed","response":{"id":"r","status":"completed","output":[]}}""")
        )),"responses stream refusal")
        assertInvalid(stream(responses,sse(
            event("response.failed","""{"type":"response.failed","response":{"id":"r","status":"failed","error":{"message":"bad"}}}""")
        )),"responses failed")
    }

    @Test fun chatRefusalAndResponsesTerminalMismatchAreNeverNormalEmptyCompletions(){
        assertFailure(complete(chat,
            """{"choices":[{"finish_reason":"stop","message":{"role":"assistant","content":"","refusal":"no"}}]}"""),
            ChatFailure.CONTENT_FILTERED,"chat nonstream refusal")
        assertFailure(stream(chat,sse(
            data("""{"choices":[{"index":0,"delta":{"refusal":"no"}}]}"""),
            data("""{"choices":[{"index":0,"delta":{},"finish_reason":"stop"}]}"""),
            data("[DONE]")
        )),ChatFailure.CONTENT_FILTERED,"chat stream refusal")
        assertFailure(stream(responses,sse(
            event("response.created","""{"type":"response.created","response":{"id":"r"}}"""),
            event("response.output_text.delta","""{"type":"response.output_text.delta","output_index":0,"content_index":0,"delta":"已经说出口"}"""),
            event("response.completed","""{"type":"response.completed","response":{"id":"r","status":"completed","output":[]}}""")
        )),ChatFailure.STREAM_PROTOCOL,"responses text delta followed by empty terminal")
        assertFailure(stream(responses,sse(
            event("response.created","""{"type":"response.created","response":{"id":"r"}}"""),
            event("response.function_call_arguments.delta","""{"type":"response.function_call_arguments.delta","output_index":0,"delta":"{\"x\":1}"}"""),
            event("response.completed","""{"type":"response.completed","response":{"id":"r","status":"completed","output":[]}}""")
        )),ChatFailure.STREAM_PROTOCOL,"responses tool delta followed by empty terminal")
    }

    @Test fun malformedJsonAndUnclosedStreamsNeverCountAsNormal(){
        assertInvalid(complete(chat,"{broken"),"chat bad json")
        assertInvalid(stream(chat,sse(data("""{"choices":[{"index":0,"delta":{"content":"partial"}}]}"""))),"chat unclosed stream")
        assertInvalid(complete(anthropic,"{broken"),"anthropic bad json")
        assertInvalid(stream(anthropic,sse(
            event("message_start","""{"type":"message_start","message":{"id":"m","content":[]}}"""),
            event("content_block_start","""{"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}""")
        )),"anthropic unclosed stream")
        assertInvalid(complete(responses,"{broken"),"responses bad json")
        assertInvalid(stream(responses,sse(
            event("response.created","""{"type":"response.created","response":{"id":"r"}}""")
        )),"responses unclosed stream")
    }
}
