package app.lianxu.independent

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** v131：同批多调用时允许结构合法的未知工具名进入执行层逐调用回错；其余协议硬门不退化。 */
class MixedToolBatchWireTest {
    private val key="synthetic-key-mixed-batch"
    private val allowed=setOf(SendSticker.NAME,"agent_memory_update")

    private data class Call(val id:String?,val name:String?,val args:String)

    private fun chatBody(calls:List<Call>):String {
        val array=JSONArray()
        calls.forEach{c->
            val function=JSONObject()
            if(c.name!=null)function.put("name",c.name)
            function.put("arguments",c.args)
            val call=JSONObject().put("type","function").put("function",function)
            if(c.id!=null)call.put("id",c.id)
            array.put(call)
        }
        if(calls.size==1&&calls[0].id==null){
            // 缺 id 的单调用继续保持原有兼容：只要求整体 FORMAT/TOOLS_UNAVAILABLE，不抛出。
            return JSONObject().put("choices",JSONArray().put(JSONObject()
                .put("finish_reason","tool_calls")
                .put("message",JSONObject().put("content","").put("tool_calls",JSONArray().put(JSONObject().put("type","function").put("function",JSONObject().put("name",calls[0].name.orEmpty()).put("arguments",calls[0].args))))))).toString()
        }
        return JSONObject().put("choices",JSONArray().put(JSONObject()
            .put("finish_reason","tool_calls")
            .put("message",JSONObject().put("content","").put("tool_calls",array)))).toString()
    }
    private fun anthropicBody(calls:List<Call>):String {
        val content=JSONArray()
        calls.forEach{c->
            val block=JSONObject().put("type","tool_use").put("input",runCatching{JSONObject(c.args)}.getOrElse{JSONObject()})
            if(c.id!=null)block.put("id",c.id)
            if(c.name!=null)block.put("name",c.name)
            content.put(block)
        }
        return JSONObject().put("content",content).put("stop_reason","tool_use").toString()
    }
    private fun responsesBody(calls:List<Call>):String {
        val output=JSONArray()
        calls.forEach{c->
            val item=JSONObject().put("type","function_call").put("arguments",c.args)
            if(c.id!=null)item.put("call_id",c.id)
            if(c.name!=null)item.put("name",c.name)
            output.put(item)
        }
        return JSONObject().put("status","completed").put("output",output).toString()
    }
    private val chatClient=HttpsTextChatClient(HttpsConnectionFactory{error("parse-only test never connects")})
    private fun parseChat(raw:String,tools:Set<String>,allow:Boolean=false)=chatClient.parse(raw,key,tools,false,null,false,false,allow){}
    private fun parseAnthropic(raw:String,tools:Set<String>,allow:Boolean=false)=AnthropicWire.parse(raw,key,tools,false,null,{},allow)
    private fun parseResponses(raw:String,tools:Set<String>,allow:Boolean=false)=ResponsesWire.parse(raw,key,tools,false,null,{},allow)

    @Test fun multiCallWithUnknownToolPassesAllThreeProtocolsOnlyWhenExplicitlyEnabled(){
        val calls=listOf(
            Call("unknown_1","mystery_tool","""{"x":1}"""),
            Call("known_1",SendSticker.NAME,"""{}"""),
            Call("unknown_2","another.unknown","""{"y":[1,2]}"""),
        )
        val expected=listOf(Triple("unknown_1","mystery_tool","""{"x":1}"""),Triple("known_1",SendSticker.NAME,"""{}"""),Triple("unknown_2","another.unknown","""{"y":[1,2]}"""))
        val chat=parseChat(chatBody(calls),allowed,true) as TextChatResult.Success
        assertEquals(expected,chat.toolCalls.map{Triple(it.id,it.name,it.arguments)})
        val anth=parseAnthropic(anthropicBody(calls),allowed,true) as TextChatResult.Success
        assertEquals(expected,anth.toolCalls.map{Triple(it.id,it.name,it.arguments)})
        val resp=parseResponses(responsesBody(calls),allowed,true) as TextChatResult.Success
        assertEquals(expected,resp.toolCalls.map{Triple(it.id,it.name,it.arguments)})
        // 默认关闭：结构化评估/总结等普通请求仍严格 FORMAT 拒绝未知工具名。
        for(result in listOf(parseChat(chatBody(calls),allowed),parseAnthropic(anthropicBody(calls),allowed),parseResponses(responsesBody(calls),allowed)))
            assertEquals(ChatFailure.FORMAT,(result as TextChatResult.Failure).reason)
    }

    @Test fun singleUnknownToolIsStillRejectedByAllThreeProtocols(){
        val calls=listOf(Call("u1","mystery_tool","""{}"""))
        assertEquals(ChatFailure.FORMAT,(parseChat(chatBody(calls),allowed) as TextChatResult.Failure).reason)
        assertEquals(ChatFailure.FORMAT,(parseAnthropic(anthropicBody(calls),allowed) as TextChatResult.Failure).reason)
        assertEquals(ChatFailure.FORMAT,(parseResponses(responsesBody(calls),allowed) as TextChatResult.Failure).reason)
    }

    @Test fun emptyAllowedToolsRejectsMultipleCallsWithToolsUnavailable(){
        val calls=listOf(Call("k1",SendSticker.NAME,"""{}"""),Call("u1","mystery_tool","""{}"""))
        assertEquals(ChatFailure.TOOLS_UNAVAILABLE,(parseChat(chatBody(calls),emptySet(),true) as TextChatResult.Failure).reason)
        assertEquals(ChatFailure.TOOLS_UNAVAILABLE,(parseAnthropic(anthropicBody(calls),emptySet(),true) as TextChatResult.Failure).reason)
        assertEquals(ChatFailure.TOOLS_UNAVAILABLE,(parseResponses(responsesBody(calls),emptySet(),true) as TextChatResult.Failure).reason)
    }

    @Test fun duplicateMissingInvalidIdAndOverEightCallsStayHardRejected(){
        val duplicate=listOf(Call("dup","mystery_tool","{}"),Call("dup",SendSticker.NAME,"{}"))
        for(result in listOf(parseChat(chatBody(duplicate),allowed,true),parseAnthropic(anthropicBody(duplicate),allowed,true),parseResponses(responsesBody(duplicate),allowed,true)))
            assertEquals(ChatFailure.FORMAT,(result as TextChatResult.Failure).reason)
        val invalid=listOf(Call("bad id","mystery_tool","{}"),Call("ok",SendSticker.NAME,"{}"))
        for(result in listOf(parseChat(chatBody(invalid),allowed,true),parseAnthropic(anthropicBody(invalid),allowed,true),parseResponses(responsesBody(invalid),allowed,true)))
            assertEquals(ChatFailure.FORMAT,(result as TextChatResult.Failure).reason)
        val missing=listOf(Call(null,"mystery_tool","{}"))
        val allowMissing=setOf("mystery_tool")
        assertEquals(ChatFailure.FORMAT,(parseChat(chatBody(missing),allowMissing,true) as TextChatResult.Failure).reason)
        assertEquals(ChatFailure.FORMAT,(parseAnthropic(anthropicBody(missing),allowMissing,true) as TextChatResult.Failure).reason)
        assertEquals(ChatFailure.FORMAT,(parseResponses(responsesBody(missing),allowMissing,true) as TextChatResult.Failure).reason)
        val nine=(1..9).map{Call("c$it",if(it%2==0)"mystery_tool" else SendSticker.NAME,"{}")}
        for(result in listOf(parseChat(chatBody(nine),allowed,true),parseAnthropic(anthropicBody(nine),allowed,true),parseResponses(responsesBody(nine),allowed,true)))
            assertEquals(ChatFailure.FORMAT,(result as TextChatResult.Failure).reason)
    }

    @Test fun oversizedArgumentsInvalidJsonAndSecretLeakStayHardRejected(){
        val huge="x".repeat(16001)
        val oversized=listOf(Call("c1","mystery_tool",JSONObject().put("blob",huge).toString()),Call("c2",SendSticker.NAME,"{}"))
        for(result in listOf(parseChat(chatBody(oversized),allowed,true),parseAnthropic(anthropicBody(oversized),allowed,true),parseResponses(responsesBody(oversized),allowed,true)))
            assertEquals(ChatFailure.FORMAT,(result as TextChatResult.Failure).reason)
        val badJson=listOf(Call("c1","mystery_tool","{"),Call("c2",SendSticker.NAME,"{}"))
        for(result in listOf(parseChat(chatBody(badJson),allowed,true),parseResponses(responsesBody(badJson),allowed,true)))
            assertEquals(ChatFailure.FORMAT,(result as TextChatResult.Failure).reason)
        val leaked=listOf(Call("c1","mystery_tool",JSONObject().put("token",key).toString()),Call("c2",SendSticker.NAME,"{}"))
        for(result in listOf(parseChat(chatBody(leaked),allowed,true),parseAnthropic(anthropicBody(leaked),allowed,true),parseResponses(responsesBody(leaked),allowed,true)))
            assertEquals(ChatFailure.FORMAT,(result as TextChatResult.Failure).reason)
    }
}
