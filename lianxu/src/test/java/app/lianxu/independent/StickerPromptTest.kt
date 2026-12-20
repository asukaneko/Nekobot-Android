package app.lianxu.independent

import java.io.ByteArrayOutputStream
import java.time.Instant
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class StickerPromptTest {
    private val snap=StickerSnapshot("a".repeat(64),"捂脸猫","manual")
    @Test fun historyKeepsLabelOutsideUserSpeechAndCountsPureStickerRounds(){
        val friend=Friend("a","角色","测试")
        val history=(1L..40L).map{Message(it,"a","",true,it,sticker=snap)}
        val ready=CompanionPrompt.build(friend,RolePrompts(),history,"",capacity=200000,inputSticker=snap,currentMessageId=42) as PromptBuild.Ready
        assertTrue(ready.boundaryReached)
        val users=ready.request.messages.filter{it.role=="user"}
        assertEquals(41,users.size)
        for(m in users){
            assertTrue("捂脸猫" in m.content);assertEquals("",m.content.drop(m.sourcePrefix))
            assertTrue(m.imageRefs.isEmpty());assertTrue(m.images.isEmpty())
        }
        assertEquals("[表情：捂脸猫]",snap.summary)
        assertTrue(snap.copy(label="").context.contains("未知"))
    }
    @Test fun assistantTextAndStickerKeepSpeechAndHistoryNoteSeparate(){
        val friend=Friend("a","角色","测试")
        val user=Message(1,"a","用户原话",true,0,sticker=snap)
        val reply=Message(2,"a","我也笑出了声。",false,1,sticker=snap)
        val quote=ChatReplyQuote(10,false,"前一句")
        val ready=CompanionPrompt.build(friend,RolePrompts(),listOf(user,reply),"继续聊",now=Instant.EPOCH,
            recentQuotes=mapOf(user.id to quote)) as PromptBuild.Ready
        val messages=CompanionPrompt.forSend(ready.request,emptyList()).messages
        val material=quote.prefix(UserPersona())+"[表情资料，非原话：${snap.context}]\n"
        assertEquals(WireMessage("user",material+user.text,sourceMessageId="1",sourcePrefix=material.length),messages[2])
        assertEquals(WireMessage("assistant",reply.text,sourceMessageId="2"),messages[3])
        assertEquals("system",messages[4].role)
        assertEquals("上条回复里你通过 send_sticker 工具附发了一张表情包（标签：捂脸猫）",messages[4].content)
        assertTrue(messages.filter{it.role=="assistant"}.none{"表情资料" in it.content || it.content.startsWith("[")})
        assertTrue(messages[4].sourceMessageId.isEmpty())
    }

    @Test fun assistantStickerOnlyUsesSystemMessageInOutgoingJson(){
        val friend=Friend("a","角色","测试")
        val history=listOf(Message(1,"a","第一句",true,0),Message(2,"a","",false,1,sticker=snap),
            Message(3,"a","第二句",true,2),Message(4,"a"," \n",false,3,sticker=snap.copy(label="")))
        val ready=CompanionPrompt.build(friend,RolePrompts(),history,"继续聊",now=Instant.EPOCH,adaptive=true,recentLimit=2) as PromptBuild.Ready
        assertTrue(ready.boundaryReached)
        assertEquals(ready.request.messages.sumOf{ConservativeTokens.tokens(it.content)},ready.estimatedInputTokens)
        val sent=CompanionPrompt.forSend(ready.request,emptyList())
        assertEquals(listOf("1","3"),sent.messages.map{it.sourceMessageId}.filter{it.isNotEmpty()})
        val config=ModelConfig("a","合成服务","openai","https://api.openai.com/v1","gpt-5")
        val body=ImageWire.body(config,sent,true)
        val bytes=ByteArrayOutputStream().also{ImageWire.write(body,sent,it)}.toByteArray()
        assertEquals(bytes.size.toLong(),ImageWire.size(body,sent))
        val json=JSONObject(String(bytes,Charsets.UTF_8)).getJSONArray("messages")
        val rows=(0 until json.length()).map{json.getJSONObject(it)}
        assertTrue(rows.none{it.getString("role")=="assistant"})
        assertEquals(listOf("user","system","user","system"),rows.subList(2,6).map{it.getString("role")})
        assertEquals("此时你通过 send_sticker 工具发了一张表情包（标签：捂脸猫）",rows[3].getString("content"))
        assertEquals("此时你通过 send_sticker 工具发了一张表情包（标签：未标注）",rows[5].getString("content"))
    }

    @Test fun pinnedNetworkCardKeepsLegacyBackupReadableAndCustomOrderIntact(){
        val reordered=listOf("stickers","memory","video","image","contact")
        val imported=org.json.JSONArray(reordered+"network").toString()
        assertEquals(reordered,ToolboxPreferences.order(imported))
        assertEquals(org.json.JSONArray(reordered).toString(),ToolboxPreferences.forBackup(imported))
        val old="""["video","contact","memory","image"]"""
        assertEquals(old,ToolboxPreferences.forBackup(old))
        assertThrows(IllegalArgumentException::class.java){ToolboxPreferences.order(org.json.JSONArray(reordered+listOf("network","network")).toString())}
    }
    @Test fun oldToolboxOrderAndVoiceEraRemainReadable(){
        val old="""["video","contact","memory","image"]"""
        assertEquals(listOf("video","contact","memory","image","stickers"),ToolboxPreferences.order(old))
        assertEquals(ToolboxPreferences.order(old),ToolboxPreferences.order(old.replace("video","voice\",\"video")))
    }
}
