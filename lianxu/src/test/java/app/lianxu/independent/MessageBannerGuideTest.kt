package app.lianxu.independent

import android.app.NotificationManager
import org.junit.Assert.*
import org.junit.Test

class MessageBannerGuideTest {
    @Test fun manufacturerAndBrandAliasesSelectBothSteps() {
        val cases=listOf(
            Triple(listOf("Xiaomi","Redmi","POCO"),"悬浮通知","显示通知详情"),
            Triple(listOf("HUAWEI","Honor"),"横幅","隐藏通知内容"),
            Triple(listOf("OPPO","OnePlus","realme"),"横幅通知","显示通知详情"),
            Triple(listOf("vivo","iQOO"),"顶部预览 / 悬浮通知","锁屏显示详情"),
            Triple(listOf("Samsung"),"显示为弹出窗口","显示内容"),
            Triple(listOf("generic"),"在屏幕上弹出","显示通知内容"))
        for((aliases,first,second) in cases) for(name in aliases) {
            val guide=bannerGuide("vendor",name)
            assertEquals(guide,bannerGuide(name,"vendor"))
            assertEquals(2,guide.lines.size)
            assertTrue(name,"「$first」" in guide.lines[0])
            assertTrue(name,"「$second」" in guide.lines[1])
        }
    }

    @Test fun statusReflectsPermissionAndImportance() {
        val states=listOf(
            Triple(false,4,BannerNotificationStatus.APP_DISABLED),
            Triple(true,0,BannerNotificationStatus.CHANNEL_BLOCKED),
            Triple(true,3,BannerNotificationStatus.CHANNEL_LOW_IMPORTANCE),
            Triple(true,NotificationManager.IMPORTANCE_HIGH,BannerNotificationStatus.READY))
        states.forEachIndexed { i,(enabled,importance,status) ->
            assertEquals(status,BannerNotificationStatus.classify(enabled,importance))
            assertEquals(i>=2,status.canTest)
        }
    }

    @Test fun testNotificationUsesAnIndependentIdentityAndRealChannel() {
        assertEquals("lianxu_companion_messages_v2",CompanionNotifications.CHANNEL)
        assertEquals("lianxu-banner-test",MessageNotifications.TEST_TAG)
        assertEquals(10086,MessageNotifications.TEST_ID)
        assertEquals("恋叙 · 横幅测试",MessageNotifications.TEST_TITLE)
        assertEquals("看到顶部弹出这条消息，就说明悬浮横幅已经生效啦。",MessageNotifications.TEST_BODY)
    }
}
