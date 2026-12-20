package app.lianxu.independent

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Single-side message deletion can leave adjacent user messages, adjacent assistant messages,
 *  or an assistant-only leading history. Every wire must encode those shapes without dropping text. */
class SingleSideDeletionWireTest {
    private val chat=ModelConfig("chat","合成","custom","https://example.invalid/v1","chat-model",64000,4096)
    private val responses=ModelConfig("resp","合成","custom-responses","https://example.invalid/v1","responses-model",64000,4096)
    private val anthropic=ModelConfig("anth","合成","custom-anthropic","https://example.invalid/v1","claude-model",64000,4096)
    private fun request(vararg messages:WireMessage)=TextChatRequest(messages.toList(),outputLimit=1024)
    private fun chatMessages(body:JSONObject)=body.getJSONArray("messages").let{a->(0 until a.length()).map{a.getJSONObject(it)}}
    private fun responsesInput(body:JSONObject)=body.getJSONArray("input").let{a->(0 until a.length()).map{a.getJSONObject(it)}}
    private fun anthropicMessages(body:JSONObject)=body.getJSONArray("messages").let{a->(0 until a.length()).map{a.getJSONObject(it)}}
    private fun textBlocks(item:JSONObject)=item.getJSONArray("content").let{a->(0 until a.length()).map{a.getJSONObject(it).getString("text")}}

    @Test fun consecutiveUserMessagesSurviveEveryProtocol(){
        val req=request(WireMessage("user","第一句"),WireMessage("user","第二句"),WireMessage("assistant","回复"))
        val chatBody=ChatWire.body(chat,req,false)
        assertEquals(listOf("user","user","assistant"),chatMessages(chatBody).map{it.getString("role")})
        assertEquals(listOf("第一句","第二句","回复"),chatMessages(chatBody).map{it.getString("content")})

        val responsesBody=ChatWire.body(responses,req,false)
        val items=responsesInput(responsesBody)
        assertEquals(listOf("user","user","assistant"),items.map{it.optString("role").takeIf{role->role.isNotEmpty()} ?: it.getString("type")})
        assertEquals(listOf("第一句","第二句"),items.take(2).map{it.getJSONArray("content").getJSONObject(0).getString("text")})
        assertEquals("回复",items[2].getString("content"))

        val anthropicBody=ChatWire.body(anthropic,req,false)
        val rows=anthropicMessages(anthropicBody)
        assertEquals(listOf("user","assistant"),rows.map{it.getString("role")})
        assertEquals(listOf("第一句","第二句"),textBlocks(rows[0]))
        assertEquals(listOf("回复"),textBlocks(rows[1]))
    }

    @Test fun consecutiveAssistantMessagesAndLeadingAssistantAreEncodedSafely(){
        val consecutive=request(WireMessage("assistant","回一"),WireMessage("assistant","回二"),WireMessage("user","你好"))
        val chatBody=ChatWire.body(chat,consecutive,false)
        assertEquals(listOf("assistant","assistant","user"),chatMessages(chatBody).map{it.getString("role")})
        assertEquals(listOf("回一","回二","你好"),chatMessages(chatBody).map{it.getString("content")})

        val responsesBody=ChatWire.body(responses,consecutive,false)
        val items=responsesInput(responsesBody)
        // A leading assistant item is anchored by a synthetic user start item.
        assertEquals("user",items[0].getString("role"))
        assertEquals("（聊天开始）",items[0].getJSONArray("content").getJSONObject(0).getString("text"))
        assertEquals(listOf("assistant","assistant","user"),items.drop(1).map{it.getString("role")})
        assertEquals(listOf("回一","回二"),items.drop(1).take(2).map{it.getString("content")})
        assertEquals("你好",items.last().getJSONArray("content").getJSONObject(0).getString("text"))

        val anthropicBody=ChatWire.body(anthropic,consecutive,false)
        val rows=anthropicMessages(anthropicBody)
        assertEquals(listOf("user","assistant","user"),rows.map{it.getString("role")})
        assertEquals(listOf("（聊天开始）"),textBlocks(rows[0]))
        assertEquals(listOf("回一","回二"),textBlocks(rows[1]))
        assertEquals(listOf("你好"),textBlocks(rows[2]))

        // The same rule holds when only the leading assistant message remains after a single-side delete.
        val leading=request(WireMessage("assistant","只留助手回复"),WireMessage("user","下一条"))
        val leadingResponses=responsesInput(ChatWire.body(responses,leading,false))
        assertEquals(listOf("user","assistant","user"),leadingResponses.map{it.getString("role")})
        assertEquals("（聊天开始）",leadingResponses[0].getJSONArray("content").getJSONObject(0).getString("text"))
        assertEquals("只留助手回复",leadingResponses[1].getString("content"))

        val leadingAnthropic=anthropicMessages(ChatWire.body(anthropic,leading,false))
        assertEquals(listOf("user","assistant","user"),leadingAnthropic.map{it.getString("role")})
        assertEquals(listOf("（聊天开始）"),textBlocks(leadingAnthropic[0]))
        assertEquals(listOf("只留助手回复"),textBlocks(leadingAnthropic[1]))
        assertEquals(listOf("下一条"),textBlocks(leadingAnthropic[2]))
        assertTrue(ChatWire.body(chat,leading,false).getJSONArray("messages").length()==2)
    }
}
