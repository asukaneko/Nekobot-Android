package app.lianxu.independent

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MixedPresentationTest {
    @Test fun switchingToJsonRetainsPartialAndNestedInputAndKeepsValidation() {
        val half = ThinkingPair("thinking","")
        assertEquals("""{"thinking":}""",half.editorJson())
        assertNotNull(ThinkingFields.customError(half.editorJson()))
        assertNotNull(ThinkingFields.customError(ThinkingPair("","true").editorJson()))
        val nested = ThinkingPair("thinking","""{"budget_tokens":8192}""")
        assertNull(nested.encode())
        assertNull(ThinkingFields.customError(nested.editorJson()))
        assertEquals(8192,JSONObject(nested.editorJson()).getJSONObject("thinking").getInt("budget_tokens"))
        assertEquals("""{"values":[true,0]}""", ThinkingPair("values","[true,0]").editorJson())
        assertNotNull(ThinkingFields.customError(ThinkingPair("messages","[]").editorJson()))
    }

    @Test fun unitsAreExactAndBounded() {
        for ((v,n) in listOf("256K" to 262144,"512k" to 524288,"1M" to 1048576,"1000000" to 1000000,"128000" to 128000)) {
            assertEquals(n, ContextSize.parse(v))
            assertEquals(n, ContextSize.parse(ContextSize.label(n.toString())))
        }
        listOf("3k","2M","512kk","12.5K","1e9","-1","9999999M","").forEach { assertNull(ContextSize.parse(it)) }
    }
    @Test fun customKeysPreserveTypesAndBlockReservedProperties() {
        for ((name,v) in listOf("budget" to 8192,"effort" to "max","think" to true)) {
            val encoded = requireNotNull(ThinkingPair(name,v.toString()).encode())
            assertEquals(v,JSONObject(encoded).get(name))
            assertEquals(encoded,ThinkingPair.from(encoded)?.encode())
        }
        assertNull(ThinkingPair.from("""{"reasoning":{"effort":"max"}}"""))
        assertNull(ThinkingPair.from("""{"reasoning":"123"}"""))
        assertNull(ThinkingPair.from("""{"a":true,"b":0}"""))
        assertNotNull(ThinkingFields.customError(ThinkingPair("messages","hello").encode()!!))
        assertNull(ThinkingPair("effort","").encode())
    }
    @Test fun voiceAndStickerShareOneSequenceOnlyWhenOffered() {
        val data = listOf(ReplyPart("",false,true),ReplyPart("查一下。",true),ReplyPart("等等",false))
        val body = OrderedChatReply.body(data)
        val layout = OrderedChatReply.encode(data)
        assertEquals(3,JSONObject(layout).getInt("version"))
        assertEquals(data,OrderedChatReply.decode(body,layout))
        assertNull(OrderedChatReply.decode(body,JSONObject(layout).put("version",2).toString()))
        assertNull(OrderedChatReply.decode(body+"!",layout))
        val msg=Message(3,"a",body,false,4,sticker=StickerSnapshot("x","好","x"),stickerPosition=1)
        val moved=OrderedChatReply.forMessage(msg,layout)!!
        assertTrue(moved[0].voice && moved[1].sticker)
    }
}
