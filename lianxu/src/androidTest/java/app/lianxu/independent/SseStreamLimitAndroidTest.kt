package app.lianxu.independent

import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*

/**
 * 事件流读不动时要分清是哪一种：读超限、根本不是事件流、内容校验不过。
 * 同时保证长但正常的事件流不再被 2MB 老闸门误杀，失败后同一批还能补上且原话不动。
 */
class SseStreamLimitAndroidTest {
    private val key="synthetic-key-only-for-test"
    private fun config()=ModelConfig("synthetic","Synthetic","custom","https://example.invalid/v1","fake",64000,2048)
    private fun request()=TextChatRequest(listOf(WireMessage("user","synthetic")),256)
    private fun client(body:String,mime:String)=HttpsTextChatClient(HttpsConnectionFactory{url->ProviderMockConnection(url,body,mime)},20000)
    private fun frame(content:String)=
        "data: "+JSONObject().put("choices",JSONArray().put(JSONObject().put("index",0)
            .put("delta",JSONObject().put("content",content)).put("finish_reason",JSONObject.NULL))).toString()+"\n\n"
    private fun done()="data: [DONE]\n\n"
    private fun finish()="data: "+JSONObject().put("choices",JSONArray().put(JSONObject().put("index",0)
        .put("delta",JSONObject()).put("finish_reason","stop"))).toString()+"\n\n"

    @Test fun terminalFrameEndsAnOpenConnectionAndHiddenTextNeverReachesPreview():Unit=runBlocking {
        val raw=frame("先<Th")+frame("InK>秘密\n\n")+frame("推理</t")+frame("hink>后")+finish()+done()
        val bytes=raw.byteInputStream()
        val transport=HttpsTextChatClient(HttpsConnectionFactory{url->object:ProviderMockConnection(url,"","text/event-stream"){
            override fun getInputStream()=object:java.io.InputStream(){
                override fun read()=error("expected a buffered read")
                override fun read(b:ByteArray,off:Int,len:Int):Int{
                    check(bytes.available()>0){"client waited for EOF after DONE"};return bytes.read(b,off,len)
                }
            }
        }},3000)
        val chunks=mutableListOf<String>()
        val result=transport.streamEvents(config(),key,request()){if(it is TextStreamEvent.Content)chunks+=it.text}
        assertEquals("先后",(result as TextChatResult.Success).text);assertEquals("先后",chunks.joinToString(""))
        assertEquals(ChatFailure.TRUNCATED,(client(frame("半句")+done(),"text/event-stream").stream(config(),key,request()){} as TextChatResult.Failure).reason)
    }
}
