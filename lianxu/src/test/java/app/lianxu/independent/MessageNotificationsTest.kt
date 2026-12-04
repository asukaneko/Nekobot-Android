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
}
