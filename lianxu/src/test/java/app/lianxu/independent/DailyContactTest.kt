package app.lianxu.independent

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class DailyContactTest {
    @Test fun agendaWorkSharesTheRoleCancellationTagAndKeepsWakeGenerationsDistinct() {
        assertEquals("lianxu_companion:a", ContactWake.roleTag("a"))
        assertEquals("lianxu_contact_wake_reconcile", ContactWake.RECONCILE_WORK)
    }

    @Test fun wakeCooldownUsesTheMostRecentMessageInEitherDirection(){
        assertEquals(0L,ContactPace(0,0,0).wakeAfter)
        assertEquals(at("09:15"),ContactPace(at("08:30"),1,1,at("09:00")).wakeAfter)
        assertEquals(at("09:25"),ContactPace(at("09:10"),0,1,at("09:00")).wakeAfter)
    }

    private val zone=ZoneId.of("UTC")
    private fun at(hour:String)=Instant.parse("2026-11-25T"+hour+":00Z").toEpochMilli()
    @Test fun quietCrossesMidnightAndRejectsInvalidBackup(){
        val q=QuietHours()
        assertTrue(q.contains(at("23:00"),zone));assertTrue(q.contains(at("07:59"),zone));assertFalse(q.contains(at("08:00"),zone))
        assertEquals(at("08:00"),q.nextMorning(at("03:00"),zone));assertEquals(q,QuietHours.decode(q.encode()))
        assertThrows(IllegalArgumentException::class.java){QuietHours.decode("0,1440,8")}
    }
    @Test fun batteryGuideRecognizesBrandsFromEitherField(){
        for((brand,menu) in mapOf("POCO" to "省电策略","HUAWEI" to "启动管理","Honor" to "启动管理","OnePlus" to "耗电管理","iQOO" to "后台耗电管理","Samsung" to "休眠","other" to "应用耗电量")){
            assertTrue(backgroundSteps("vendor",brand).contains("本应用"));assertFalse(backgroundSteps("vendor",brand).contains("恋叙"))
            assertTrue(backgroundSteps("vendor",brand).contains(menu));assertTrue(backgroundSteps(brand,"other").contains(menu))
        }
    }
    @Test fun silenceIsCountedInUnansweredSends(){
        assertTrue(ContactPace(0,2,2).skip(at("09:00"),2))
        assertFalse(ContactPace(0,2,0).skip(at("09:00")))
        assertFalse(ContactPace(0,3,0).skip(at("09:00")))
        assertTrue(ContactPace(0,4,3).skip(at("09:00"),2))
        assertTrue(ContactPace(at("08:50"),0,0).skip(at("09:00")))
        assertFalse(ContactPace(at("08:45"),0,0).skip(at("09:00")))
        val facts=ContactPace(at("08:30"),3,2,at("08:30")).facts(at("09:00"),2)
        assertEquals("上次用户发言：30 分钟前。此后连续主动发出 3 条（最近一条在 30 分钟前），今天共主动 2 条。每日上限 2 条。",facts)
        val unansweredOnly=ContactPace(at("08:30"),3,2).facts(at("09:00"))
        assertFalse(unansweredOnly.contains("最近一条在"))
        assertTrue(unansweredOnly.endsWith("此后连续主动发出 3 条，今天共主动 2 条。当天次数不限。"))
    }
    @Test fun retryStopsAfterThreeAndSkipsAuth(){
        assertEquals(listOf(300000L,900000L,1800000L,null),(0..3).map(ContactFailures::retryDelay))
        for(kind in listOf(ChatFailure.NETWORK,ChatFailure.RATE_LIMIT,ChatFailure.SERVER,ChatFailure.STRUCTURED_FORMAT))assertTrue(ContactFailures.transient(CompanionModelFailure(kind)))
        for(kind in listOf(ChatFailure.UNAUTHORIZED,ChatFailure.FORBIDDEN,ChatFailure.INVALID_CONFIG))assertFalse(ContactFailures.transient(CompanionModelFailure(kind)))
    }
}
