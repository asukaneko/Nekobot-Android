package app.lianxu.independent

import android.content.Intent
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class V136TimeDividerAndQuoteStickerTest {
    private val zone=ZoneId.of("UTC")
    private val today=LocalDate.of(2026,12,16)
    private fun at(date:LocalDate,hour:Int,minute:Int,second:Int=0)=date.atTime(hour,minute,second).atZone(zone).toInstant().toEpochMilli()
    private fun local(date:LocalDate,hour:Int,minute:Int,second:Int=0)=date.atTime(hour,minute,second).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test fun chatTimelineSplitsAtFirstDayChangeAndFiveMinuteGapOnly(){
        assertEquals(5*60_000L,CHAT_TIME_DIVIDER_GAP_MS)
        val day=today.toEpochDay()
        val t1=local(today,8,10);val t2=local(today,8,12);val t3=local(today,8,14)
        val within=chatTimeline(listOf(
            Message(1,"a","一",false,t1),
            Message(2,"a","二",true,t2),
            Message(3,"a","三",false,t3),
        ))
        assertEquals(listOf(1L),within.filterIsInstance<ChatRow.Date>().map{it.firstId})
        assertEquals(ChatRow.Date(day,1,t1),within.first())

        val g1=local(today,8,10);val g2=local(today,9,0);val g3=local(today,9,2)
        val split=chatTimeline(listOf(
            Message(1,"a","一",false,g1),
            Message(2,"a","二",false,g2),
            Message(3,"a","三",true,g3),
        ))
        val dates=split.filterIsInstance<ChatRow.Date>()
        assertEquals(listOf(1L,2L),dates.map{it.firstId})
        assertEquals(listOf(g1,g2),dates.map{it.created})
        assertEquals(listOf(day,day),dates.map{it.day})
        assertEquals(listOf("date-$day-1","date-$day-2"),dates.map{it.key})
        assertEquals(split.size,split.map{it.key}.distinct().size)
        assertTrue(g2-g1>=CHAT_TIME_DIVIDER_GAP_MS)

        val late=local(today,23,59);val early=local(today.plusDays(1),0,1)
        val cross=chatTimeline(listOf(
            Message(1,"a","夜话",false,late),
            Message(2,"a","晨安",true,early),
        ))
        val crossDates=cross.filterIsInstance<ChatRow.Date>()
        assertEquals(listOf(1L,2L),crossDates.map{it.firstId})
        assertEquals(listOf(today.toEpochDay(),today.plusDays(1).toEpochDay()),crossDates.map{it.day})
        assertEquals(listOf(late,early),crossDates.map{it.created})
    }

    @Test fun formatChatTimeDividerCoversTodayYesterdayThisYearAndEarlierYears(){
        assertEquals("09:05",formatChatTimeDivider(at(today,9,5),today,zone))
        assertEquals("昨天 23:40",formatChatTimeDivider(at(today.minusDays(1),23,40),today,zone))
        assertEquals("12月14日 21:15",formatChatTimeDivider(at(LocalDate.of(2026,12,14),21,15),today,zone))
        assertEquals("2025年12月31日 23:50",formatChatTimeDivider(at(LocalDate.of(2025,12,31),23,50),today,zone))
    }

    @Test fun contactTimeAcceptsSpacedRelativeAndSecondIsoFormsWhileKeepingStrictRejections(){
        val now=Instant.parse("2026-11-13T10:00:00Z").toEpochMilli()
        val shanghai=ZoneId.of("Asia/Shanghai")
        assertEquals(now+1_800_000L,ContactTime.parse("30 分钟后",now,shanghai))
        assertEquals(now+3_600_000L,ContactTime.parse("1 小时后",now,shanghai))
        assertEquals(now+1_800_000L,ContactTime.parse("半 小时后",now,shanghai))
        assertEquals(now+1_800_000L,ContactTime.parse("2026-11-13 18:30:00",now,shanghai))
        assertEquals(now+1_800_000L,ContactTime.parse("2026-11-13T18:30",now,shanghai))
        assertEquals(now+1_800_000L,ContactTime.parse("2026-11-13T18:30:00",now,shanghai))
        assertEquals(now+1_815_000L,ContactTime.parse("今天 18:30:15",now,shanghai))
        assertEquals(now+54_300_000L,ContactTime.parse("明天 9:05:00",now,shanghai))
        for(text in listOf("晚点","一会儿","18:30","今天 17:00","今天 18:30:60","2026-02-30 18:30:00",
            "2026-11-13T18:30:00Z","0 分钟后","-1 小时后","999999999999999999999 天后","一百天后"))
            assertTrue(text,runCatching{ContactTime.parse(text,now,shanghai)}.isFailure)
        val before=Instant.parse("2026-01-01T00:00:00Z").toEpochMilli()
        for(text in listOf("2026-03-08T02:30:00","2026-11-01T01:30:00"))
            assertTrue(text,runCatching{ContactTime.parse(text,before,ZoneId.of("America/New_York"))}.isFailure)
    }

    @Test fun reconsiderPromptCarriesContactTimeGuideForNextWhen()=runBlocking {
        val now=1_800_000_000_000L
        val config=ModelConfig("synthetic","synthetic","opencode-go","https://opencode.ai/inference/go/openai/v1","deepseek-v4.1-flash",1048576,65536,32768)
        val snapshot=CompanionSnapshot("A",1,1,"stamp",listOf(SourceRef("A",2,1)),"合成原话","enabled")
        val opportunity=CompanionOpportunity("A:2:1","A",2,1,1,1,now-1000,Long.MAX_VALUE,"合成回访","running",1)
        val silent="""{"action":"silent","reason":"合成材料暂无需要打扰的新线索","text":"","nextWhen":null,"consideredLearningIds":[],"usedLearningIds":[],"judgmentKind":"uncertain"}"""
        var captured:TextChatRequest?=null
        val client=object:TextChatClient{
            override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult{
                captured=request;return TextChatResult.Success(silent)
            }
        }
        val decision=CompanionModel(client).reconsider(config,"synthetic-key",opportunity,snapshot,"合成角色",now,"",zone=zone)
        assertEquals("silent",decision.action)
        val system=requireNotNull(captured).messages.first{it.role=="system"}.content
        for(form in listOf("现在","N秒后","N分钟后","N小时后","N天后","N周后","今天","明天","后天","yyyy-MM-dd HH:mm"))
            assertTrue(form,form in ContactTime.GUIDE)
        assertTrue(system.contains("发完这条消息后，如果你惦记着过一会儿再来看看对方（对方还没回也可以），send 的 nextWhen 可填 5 至 180 分钟后的自然时间（${ContactTime.GUIDE}）；不需要再约时填 null。"))
        assertTrue(system.contains("\"nextWhen\":\"45分钟后\""))
        assertTrue(system.contains("\"action\":\"silent\",\"reason\":\"当前没有需要打扰的新线索\",\"text\":\"\",\"nextWhen\":null"))
        assertFalse(system.contains("事情解决或失效时cancel"))
        assertFalse(system.contains("defer时由你选择"))
    }

    @Test fun packageReplacementRestoresContactWakeAlarm(){
        assertTrue(Intent.ACTION_MY_PACKAGE_REPLACED in ContactWake.restoreActions)
        assertTrue(Intent.ACTION_BOOT_COMPLETED in ContactWake.restoreActions)
        assertTrue("app.lianxu.CONTACT_DUE" in ContactWake.restoreActions)
    }
}
