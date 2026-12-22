package app.lianxu.independent

import android.Manifest
import android.app.UiModeManager
import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

@SdkSuppress(minSdkVersion=31)
class InnerDiaryUiTest{
    private val inst=InstrumentationRegistry.getInstrumentation()
    private val role="seed-lin"
    private var reply=""
    @get:Rule(order=0) val fixture=MockChatFixture({object:TextChatClient{
        override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult{
            check(request.messages.any{ReviewBatchModel.HEADING in it.content})
            return TextChatResult.Success(reply)
        }
    }},wrapFinalReply=false)
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()
    private fun await(text:String){ui.waitUntil(10000){ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()}}
    private fun capture(name:String,folder:String="phase2-shots"){
        ui.waitForIdle()
        android.os.SystemClock.sleep(350)
        val image=inst.uiAutomation.takeScreenshot()
        try{
            assertEquals(1080,image.width);assertEquals(2400,image.height)
            val dir=File(inst.targetContext.getExternalFilesDir(null),folder).apply{mkdirs()}
            File(dir,"$name.png").outputStream().use{assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,it))}
        }finally{image.recycle()}
    }

    @Test fun dayOnPaper()=exercise(false)
    @Test fun nightOnPaper()=exercise(true)
    private fun exercise(dark:Boolean){
        val context=inst.targetContext
        val mode=ui.activity.getSystemService(UiModeManager::class.java)
        val original=ui.activity.resources.configuration.isNightModeActive
        val provider=AppServices.weatherProvider
        val clock=AppServices.companionClock
        val prefs=LocalWeatherSky.prefs(context)
        val zone=ZoneId.systemDefault()
        val now=LocalDate.now(zone).atTime(if(dark)22 else 18,15).atZone(zone).toInstant().toEpochMilli()
        val theme=if(dark)"dark" else "light"
        val thought="明天上午去医院体检，有点替你紧张"
        val atmosphere="听你说项目终于过审，我也跟着松了口气。"
        val proof="明早八点半去体检，其实有点怕抽血。"
        val second="还好你陪我聊了会儿，没那么慌了。"
        try{
            prefs.edit().clear().commit()
            var fetches=0
            var weatherCode=0
            AppServices.weatherProvider={fetches++;WeatherReading(weatherCode,!dark)}
            AppServices.companionClock={now}
            mode.setApplicationNightMode(if(dark)UiModeManager.MODE_NIGHT_YES else UiModeManager.MODE_NIGHT_NO)
            ui.waitUntil(10000){ui.activity.resources.configuration.isNightModeActive==dark}
            lateinit var vm:AppState
            ui.activityRule.scenario.onActivity{vm=ViewModelProvider(it)[AppState::class.java]}
            ui.waitUntil(10000){vm.ready}
            runBlocking{
                val ledger=ChatLedger(vm.processing.store)
                suspend fun talk(input:String,at:Long):SourceRef{
                    val turn=ledger.begin(role,input,"fixture")
                    val source=vm.companion.sourceFor(turn)
                    assertTrue(ledger.finish(turn.id,turn.attempt,"我听着呢。"))
                    vm.processing.tx{db->
                        db.execSQL("UPDATE messages SET created=? WHERE id IN (?,?)",arrayOf(at,turn.userMessageId,turn.assistantMessageId))
                        db.execSQL("UPDATE chat_turns SET source_zone='Asia/Shanghai' WHERE id=?",arrayOf(turn.id))
                    }
                    return source
                }
                suspend fun learn(text:String,at:Long,kind:String,scope:String,line:String,basis:String,id:String=""){
                    talk(text,at)
                    val record=JSONObject().put("learning",JSONObject().put("kind",kind).put("scope",scope).put("content",line)
                        .put("quote",text).put("basis",basis).put("phase",if(id=="")"propose" else "revise").put("id",id))
                    reply="""{"records":[{"source":1,"record":$record}],"events":[]}"""
                    assertTrue(vm.reviewNow(role))
                }
                learn("这杯少糖桂花拿铁很好喝。",now-3*InnerEvents.DAY,"interest","咖啡与饮品","你好像挺喜欢少糖的桂花拿铁。","observe")
                learn("我加班时想安静，不用追问进度。",now-2*InnerEvents.DAY,"habit","晚上加班时","你加班太晚的时候，只想要一句轻声陪伴，不太想被追问进度。","observe")
                val confirmed=vm.companion.learningRecords(role).single{it.state.scope=="晚上加班时"}.state.id
                learn("记住，白天忙时别连发消息。",now-InnerEvents.DAY,"habit","工作时间","工作日白天忙的时候，先别连续发消息追问。","direct")
                learn("加班时陪我说一句就好，别催进度。",now-600000,"habit","晚上加班时","你加班太晚的时候，只想要一句轻声陪伴，不太想被追问进度。","confirm",confirmed)
                val sources=listOf("总算熬出头了，评审全票通过。",proof,second,"周末我们一起去看海吧。","有点想换一把安静点的键盘。","今天退烧，精神好多了。","那次玩笑开得有点过，我其实还在意。")
                val proofs=sources.mapIndexed{i,text->
                    val ref=talk(text,now-(sources.size-i)*60000)
                    InnerEvidence(ref,RelationshipBackup.hash(text))
                }
                reply="""{"records":[${sources.indices.joinToString{"""{"source":${it+1},"record":null}"""}}],"events":[]}"""
                assertTrue(vm.reviewNow(role))
                vm.processing.tx{db->
                    fun add(id:String,kind:String,line:String,at:Long,topic:String?,vararg indexes:Int){
                        val evidence=indexes.map{proofs[it]}
                        InnerEvents.insert(db,role,InnerEvent(id,id,if(kind=="atmosphere")0 else if(kind=="thought")1 else 3,
                            kind,topic,if(kind=="thought")"create" else "set",null,null,"model",null,line,at,at,evidence))
                    }
                    add("mood","atmosphere",atmosphere,now,null,0)
                    add("trip","thought","约好周末一起去看海",now-3600000,"promise",3)
                    add("knot","thought","上次开玩笑过头，心里还有点在意",now-2*3600000,"knot",6)
                    add("key","thought","顺耳提过想换一把安静点的键盘",now-4*3600000,"spark",4)
                    add("doctor","thought",thought,now,"care",1,2)
                    add("fever","thought","前两天发烧，有点担心你没按时吃药",now-2*InnerEvents.DAY,"care",5)
                    assertTrue(InnerEvents.edit(db,role,"fever","settle",now-InnerEvents.DAY))
                    add("moment","moment","听你说评审全票通过，替你松了一大口气。",now,null,0)
                }
                talk("等会再说。",now);talk("先去吃点东西。",now)
                vm.refreshProcessing()
            }
            ui.runOnIdle{vm.open("role-relationship",role)}
            await(thought);await("刚才有 2 轮新对话待回味 ·")
            ui.onNodeWithTag("weather-wash",useUnmergedTree=true).assertDoesNotExist()
            if(!dark)capture("light-mood-plain")
            ui.onNodeWithTag("mood-menu").performClick()
            ui.onNodeWithText("查看过往旧记录").assertDoesNotExist()
            if(!LocalWeatherSky.granted(context)){
                ui.onNodeWithTag("mood-weather-toggle").performClick()
                val deny="com.android.permissioncontroller:id/permission_deny_button"
                ui.waitUntil(12000){inst.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByViewId(deny)?.isNotEmpty()==true}
                assertTrue(inst.uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByViewId(deny).first()
                    .performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))
                await(thought)
                assertFalse(prefs.getBoolean(LocalWeatherSky.ENABLED,false))
                assertEquals(0,fetches)
                ui.onNodeWithTag("weather-wash",useUnmergedTree=true).assertDoesNotExist()
                ui.onNodeWithTag("mood-menu").performClick()
            }
            inst.uiAutomation.grantRuntimePermission(context.packageName,Manifest.permission.ACCESS_COARSE_LOCATION)
            ui.onNodeWithTag("mood-weather-toggle").performClick()
            ui.waitUntil(10000){ui.onAllNodesWithTag("weather-wash",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}
            assertEquals(1,fetches)
            capture("$theme-mood-now")
            val weatherFolder="phase2-weather-shots"
            capture(if(dark)"weather-night-dark" else "weather-sunny-light",weatherFolder)
            val skies=if(dark)listOf(75 to "weather-snow-dark") else listOf(3 to "weather-cloudy-light",61 to "weather-rain-light")
            for((code,name) in skies){
                ui.onNodeWithTag("mood-menu").performClick()
                ui.onNodeWithTag("mood-weather-toggle").performClick()
                ui.waitUntil(10000){ui.onAllNodesWithTag("weather-wash",useUnmergedTree=true).fetchSemanticsNodes().isEmpty()}
                weatherCode=code
                prefs.edit().remove("fetchedAt").commit()
                ui.onNodeWithTag("mood-menu").performClick()
                ui.onNodeWithTag("mood-weather-toggle").performClick()
                ui.waitUntil(10000){ui.onAllNodesWithTag("weather-wash",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}
                assertEquals(code,prefs.getInt("weatherCode",-1))
                capture(name,weatherFolder)
            }
            ui.onNodeWithTag("atmosphere-origin").performClick()
            await("总算熬出头了，评审全票通过。")
            ui.onNodeWithTag("atmosphere-origin").performClick()
            ui.onNodeWithText(thought).performClick()
            await("源自 2 句原话 ▾")
            ui.onNodeWithText(proof).assertDoesNotExist()
            capture("$theme-mood-inline-expand")
            ui.onNodeWithTag("diary-origin").performClick()
            await(proof);await(second)
            ui.onNodeWithText("已了却").performClick()
            ui.waitUntil(10000){!ui.onNodeWithTag("diary-open").isDisplayed()}
            ui.onNodeWithText("留痕").performClick()
            await(thought);capture("$theme-mood-traces")
            ui.onNodeWithText(thought).performClick()
            await("源自 2 句原话 ▾")
            ui.onAllNodesWithText("记错了").onLast().performClick()
            ui.waitUntil(10000){runBlocking{vm.companion.innerWorld(role).thoughts.any{it.id=="doctor"}}}
            ui.onNodeWithText("此刻").performClick()
            await(thought)
            ui.onNodeWithText("记错了").performClick()
            await("此刻很安静")
            ui.onNodeWithTag("inner-tab-1").performClick()
            await("已成默契");await("观察中");await("你明确说过")
            capture("$theme-learning-v2")
        }finally{
            prefs.edit().clear().commit()
            AppServices.weatherProvider=provider;AppServices.companionClock=clock
            mode.setApplicationNightMode(if(original)UiModeManager.MODE_NIGHT_YES else UiModeManager.MODE_NIGHT_NO)
        }
    }
}
