package app.lianxu.independent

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
