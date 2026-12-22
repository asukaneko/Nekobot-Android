package app.lianxu.independent

import com.google.gson.Gson
import com.google.gson.JsonParser
import org.junit.Assert.*
import org.junit.Test

class InnerWorldProjectionTest {
    @Test fun reviewTimeUsesTheLocalCalendarDay(){
        val zone=java.time.ZoneId.of("Asia/Shanghai")
        val midnight=java.time.Instant.parse("2026-12-08T16:00:00Z").toEpochMilli()
        assertEquals("00:00",reviewTimeLabel(midnight,midnight+1000,zone))
        assertEquals("12月8日 23:59",reviewTimeLabel(midnight-1,midnight,zone))
    }
    private val start=1000L
    private val day=RelationshipProjector.DAY
    private val ref=SourceRef("a",7,1)
    private val state=RoleLearningState("l","habit","读书时","先读后聊","candidate",ref,temperature=LearningHeat(at=start))
    private fun project(at:Long,control:LearningControl=LearningControl())=
        LearningControls.apply(listOf(state),mapOf(state.id to control),at)
    private fun prompt(values:List<RoleLearningState>)=RoleContext("a",ref,mapOf(7L to ref),emptyList(),emptyList(),values,emptyList()).prompt()
    @Test fun heatDecaysAndEachIndependentConfirmationHasACap(){
        val base=state.temperature
        assertEquals(17.5,base.value(start+14*day),1e-9)
        val second=base.reinforced(start+14*day)
        assertEquals(42.5,second.anchor,1e-9);assertEquals(28,second.days)
        assertEquals("刚了解",project(start).single().familiarity)
        assertEquals("挺上心",state.copy(heat=42.5).familiarity)
        var hot=second
        repeat(6){hot=hot.reinforced(second.at)}
        assertEquals(120,hot.days);assertEquals(100.0,hot.anchor,1e-9)
        val faded=project(start+28*day)
        assertEquals("faded",faded.single().state);assertFalse(prompt(faded).contains(state.content))
    }
    @Test fun resumingAFadedImpressionRestoresChatAndRestartsCooling(){
        val at=start+28*day
        val faded=project(at).single()
        val control=LearningControl().change("resume",faded,at)
        assertEquals(35.0,project(at,control).single().heat,1e-9)
        assertTrue(prompt(project(at,control)).contains(state.content))
        assertEquals("faded",project(at+28*day,control).single().state)
    }
    @Test fun pinningAPausedImpressionResumesItAboveTheHeatFloor(){
        val at=start+28*day
        val paused=LearningControl().change("pause",project(at).single(),at)
        val pin=paused.change("pin",project(at,paused).single(),at+1)
        assertFalse(pin.paused)
        assertEquals(at+1,pin.resumedAt)
        val active=project(at+200*day,pin)
        assertEquals(35.0,active.single().heat,1e-9)
        assertTrue(active.single().pinned)
        assertTrue(prompt(active).contains(state.content))
    }
    @Test fun controlsSurviveBackupAndNeverRestoreWithdrawnSources(){
        val at=start+28*day
        val pin=LearningControl(pinned=true,heldHeat=8.75,changedAt=at)
        val saved=LearningControls.decode(Gson().toJson(mapOf("l" to pin)))
        assertEquals(mapOf("l" to pin),saved)
        val active=project(at+200*day,saved.getValue("l"))
        assertEquals(3,active.single().dots);assertTrue(prompt(active).contains("已记牢"))
        assertEquals(8.75,active.single().heat,1e-9)
        assertTrue(LearningControls.apply(emptyList(),saved,at).isEmpty())
        assertFalse(prompt(project(at,pin.copy(paused=true))).contains(state.content))
        assertTrue(project(at,pin.copy(deleted=true)).isEmpty())
        assertEquals("faded",project(at,pin.copy(pinned=false)).single().state)
        assertTrue(runCatching{LearningControls.decode("""{"l":{"pinned":"true"}}""")}.isFailure)
    }
    @Test fun oldChatAndNotesRetainDefaultsAndDisputeSurvivesRoundTrip(){
        val gson=Gson()
        val legacy=gson.fromJson("""{"id":"l","kind":"habit","scope":"读书","content":"聊天","phase":"propose","evidence":[]}""",RoleLearning::class.java)
        assertEquals("chat",legacy.origin)
        val old=gson.fromJson("""{"text":"想分享今天的书","at":1000}""",ReviewInnerNote::class.java)
        assertTrue(old.visible(start,ref){true})
        val archived=BackupRemapper("a","b",emptyMap(),mapOf(7L to 10L)).json(JsonParser.parseString(gson.toJson(old.copy(disputed=true))))
        val restored=gson.fromJson(archived,ReviewInnerNote::class.java)
        assertTrue(restored.disputed);assertFalse(restored.visible(start,ref){true})
        assertFalse(old.visible(start+day,ref){true})
    }
    @Test fun weatherArtUsesDaylightAndWeatherCodes(){
        assertEquals(MoodSky.HAPPY,WeatherReading(1,true).sky)
        assertEquals(MoodSky.MISSING,WeatherReading(0,false).sky)
        for(code in listOf(2,3,45,48,90))assertEquals(MoodSky.CALM,WeatherReading(code,false).sky)
        for(code in listOf(71,75,77,85,86))assertEquals(MoodSky.SNOW,WeatherReading(code,false).sky)
        for(code in listOf(51,61,67,80,82,95,99))assertEquals(MoodSky.HURT,WeatherReading(code,true).sky)
    }
    @Test fun weatherCachePermissionAndProviderFailure()=kotlinx.coroutines.runBlocking{
        val cached=WeatherReading(1,true);val fresh=WeatherReading(80,false)
        var fetches=0;var writes=0
        suspend fun read(at:Long,on:Boolean=true,allowed:Boolean=true,fail:Boolean=false)=
            LocalWeatherSky.resolve(on,allowed,at,1,cached,{fetches++;if(fail)error("offline")else fresh},{writes++})
        assertNull(read(2,on=false));assertNull(read(2,allowed=false))
        assertEquals(cached,read(LocalWeatherSky.TTL));assertEquals(0,fetches)
        assertEquals(fresh,read(LocalWeatherSky.TTL+1));assertNull(read(LocalWeatherSky.TTL+2,fail=true))
        assertEquals(1,writes);assertEquals(2,fetches)
    }
    @Test fun diaryKeepsOriginalThoughtAndShowsOnlySettlementEvidenceAsReason(){
        val a=SourceRef("r",1,1);val b=SourceRef("r",2,1)
        val first=InnerEvent("root","s",1,"thought","care","create",null,null,"model",null,"挂念检查",10,10,listOf(InnerEvidence(a,"a")))
        val done=first.copy(id="done",segment="next",previous="root",root="root",op="settle",line="已经安心",at=20,evidence=listOf(InnerEvidence(b,"b")))
        val quotes=mapOf(a to DiaryQuote("明天去检查",10),b to DiaryQuote("刚看完，结果很好",20))
        val view=diaryEntries(listOf(first,done),quotes,30)
        assertTrue(view.thoughts.isEmpty())
        assertEquals(first.line,view.traces.single().line)
        assertEquals(quotes[b],view.traces.single().settlement)
        assertEquals(listOf(quotes[a],quotes[b]),view.traces.single().quotes)
        val manual=done.copy(actor="user",evidence=emptyList())
        assertNull(diaryEntries(listOf(first,manual),quotes,30).traces.single().settlement)
    }
    @Test fun learningLabelsFollowEvidenceAndUserControls(){
        val state=RoleLearningState("a","habit","忙时","先听","active",SourceRef("r",1,1))
        assertEquals("旧记录",state.displayStatus)
        val first=state.copy(evidenceDays=setOf("2026-12-01"))
        assertEquals("观察中",first.displayStatus)
        assertEquals("你明确说过",first.copy(explicit=true).displayStatus)
        val confirmed=first.copy(evidenceDays=setOf("2026-12-01","2026-12-02"))
        assertEquals("已成默契",confirmed.displayStatus)
        assertEquals("来自 2 天里 3 句原话",LearningRecord(confirmed,null,emptyList(),emptyList(),factCount=3).evidenceNote)
        assertEquals("一直记住",confirmed.copy(pinned=true).displayStatus)
        assertEquals("已暂停",confirmed.copy(pinned=true,state="paused").displayStatus)
        assertEquals("已自然淡忘",confirmed.copy(state="faded").displayStatus)
    }
}
