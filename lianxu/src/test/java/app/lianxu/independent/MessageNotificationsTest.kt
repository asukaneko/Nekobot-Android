package app.lianxu.independent

import org.junit.Assert.*
import org.junit.Test

class MessageNotificationsTest {
    @Test fun previewsAndChannel() {
        assertEquals("甲\n乙",MessageNotifications.preview("  甲\r\n \r\n乙  ",false))
        assertEquals("发来了一张图片",MessageNotifications.preview(" ",true))
        assertEquals("收到新消息",MessageNotifications.preview("",false))
        assertEquals("lianxu_companion_messages_v2",CompanionNotifications.CHANNEL)
    }

    @Test fun cancellationRequiresRoleAndReplyTag() {
        assertTrue(ChatReplyNotifications.matchesRole(ChatReplyNotifications.TAG,"r","r"))
        assertFalse(ChatReplyNotifications.matchesRole(ChatReplyNotifications.TAG,"s","r"))
        assertFalse(ChatReplyNotifications.matchesRole(CompanionNotifications.TAG,"r","r"))
    }

    @Test fun multipleBubblesRespectOrderStickerLayoutAndTailCap() {
        val sticker=StickerSnapshot("fixture","抱着","manual")
        val parts=listOf(ReplyPart("先说",false),ReplyPart("",false,true),ReplyPart("再说",false))
        val mixed=Message(1,"r",OrderedChatReply.body(parts),false,10,sticker=sticker,stickerPosition=1)
        assertEquals(listOf("先说","[表情：抱着]","再说"),MessageNotifications.bubbles(mixed,OrderedChatReply.encode(parts)))
        assertEquals(listOf("[表情：抱着]"),MessageNotifications.bubbles(mixed.copy(text="",stickerPosition=0),null))
        val image=ChatImageRef("r",1,"fixture.png","image/png","fixture",1,1)
        assertEquals(listOf("发来了一张图片"),MessageNotifications.bubbles(mixed.copy(text="",sticker=null,image=image),null))
        val lines=(1..11).map{"气泡 $it"}
        assertEquals(lines.take(7)+lines.drop(7).joinToString("\n"),
            MessageNotifications.bubbles(mixed.copy(text=lines.joinToString("\n\n"),sticker=null),null))
        val fenced="代码\n```\n甲\n\n乙\n```"
        assertEquals(listOf(fenced,"最后一句"),MessageNotifications.bubbles(mixed.copy(text=fenced+"\n\n最后一句",sticker=null),null))
    }
}
