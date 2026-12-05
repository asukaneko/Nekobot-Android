package app.lianxu.independent

import android.graphics.Bitmap
import android.view.View
import android.view.inspector.WindowInspector
import android.widget.TimePicker
import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

@SdkSuppress(minSdkVersion=29)
class DailyPlanUiTest {
    @Volatile private var invalidPoints=false
    @Volatile private var expireDuringRequest=false
    private val reason="专门用于验证内容不会提前显示"
    @get:Rule(order=0) val fixture=MockChatFixture({object:TextChatClient{
        override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
            if(expireDuringRequest)AppServices.companionClock={now+6*3600000}
            return TextChatResult.Success(if(invalidPoints)"""{"points":[{}]}""" else """{"points":[{"when":"3小时后","reason":"$reason"},{"when":"5小时后","reason":"$reason"}] }""")
        }
    }})
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()
    private lateinit var vm:AppState
    private val inst=InstrumentationRegistry.getInstrumentation()
    private val role="seed-lin"
    private val now=LocalDate.now().atTime(9,0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val originalClock=AppServices.companionClock
    @Before fun setup(){
        AppServices.companionClock={now}
        ui.activityRule.scenario.onActivity { vm=ViewModelProvider(it)[AppState::class.java] }
        ui.waitUntil(15000){vm.ready}
    }
    @After fun restore(){runBlocking{vm.companion.setPolicy(role,false,"test")};AppServices.companionClock=originalClock}
    private fun page(name:String,dark:Boolean){
        ui.activityRule.scenario.onActivity{activity->
            vm.open(name,role)
            activity.setContent{LianxuTheme(dark){activity.Lianxu(vm,activity::finish)}}
        }
    }
    private fun waitTag(tag:String){ui.waitUntil(10000){ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()}}
    private fun click(tag:String){
        ui.waitUntil(10000){ui.onAllNodes(hasTestTag(tag) and isEnabled()).fetchSemanticsNodes().size==1}
        ui.onNodeWithTag(tag).performScrollTo().performClick()
    }
    private fun pick(h:Int,m:Int){
        ui.runOnIdle{
            val dialog=WindowInspector.getGlobalWindowViews().single{it.findViewById<View>(android.R.id.button1)!=null}
            val picker=dialog.findViewById<TimePicker>(ui.activity.resources.getIdentifier("timePicker","id","android"))
            picker.hour=h;picker.minute=m
            dialog.findViewById<View>(android.R.id.button1).performClick()
        }
    }
    private fun shot(name:String){
        ui.waitForIdle();inst.uiAutomation.waitForIdle(250,4000)
        val image=inst.uiAutomation.takeScreenshot()
        try{File(inst.targetContext.getExternalFilesDir("v76-screenshots"),"$name.png").outputStream().use{
            assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,it))
        }}finally{image.recycle()}
    }
    @Test fun globalPreferencesAndThemes(){
        page("toolbox-contact",false)
        click("daily-plan-enabled")
        ui.waitUntil(5000){!runBlocking{vm.dailyPlanSettings()}.enabled}
        click("daily-plan-enabled")
        click("daily-plan-time");pick(8,17)
        ui.waitUntil(5000){runBlocking{vm.dailyPlanSettings()}.minute==497}
        for(cap in listOf(1,2,3,5,0)){
            click("daily-plan-cap-$cap")
            ui.waitUntil(5000){runBlocking{vm.dailyPlanSettings()}.maxPerDay==cap}
        }
        click("daily-plan-time");pick(8,0)
        ui.waitUntil(5000){ui.onAllNodes(hasTestTag("daily-plan-time") and hasText("08:00 ›") and isEnabled()).fetchSemanticsNodes().isNotEmpty()}
        for(dark in listOf(false,true)){
            if(dark)page("toolbox-contact",true)
            waitTag("toolbox-banner-settings");ui.onNodeWithTag("toolbox-banner-settings").performScrollTo()
            shot("toolbox-contact-"+if(dark)"dark" else "light")
        }
    }
    @Test fun failedReplanPreservesScheduleAndClaimedTimeShowsCancellationFeedback(){
        runBlocking{
            vm.companion.setPolicy(role,true,"test")
            vm.replanDailyContacts(role)
        }
        val old=runBlocking{vm.queuedContacts(role)}
        assertTrue(old.isNotEmpty())
        expireDuringRequest=true
        val expired=runBlocking{runCatching{vm.replanDailyContacts(role)}.exceptionOrNull()};assertTrue(expired?.message.orEmpty().contains("已保留原计划"))
        expireDuringRequest=false;AppServices.companionClock={now};assertEquals(old,runBlocking{vm.queuedContacts(role)})
        invalidPoints=true
        assertTrue(runBlocking{runCatching{vm.replanDailyContacts(role)}.isFailure})
        assertEquals(old,runBlocking{vm.queuedContacts(role)})
        page("role-companion",false)
        ui.onNodeWithText("每日规划时间（全部角色共用）").assertExists()
        click("role-pending-plans");waitTag("pending-plans-grid")
        val id=old.first().id
        runBlocking{vm.processing.tx{db->db.execSQL("UPDATE companion_opportunities SET state='running' WHERE id=?",arrayOf(id))}}
        ui.onNodeWithTag("plan-delete-$id").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithText("已开始处理，无法取消").fetchSemanticsNodes().isNotEmpty()}
        AppServices.companionClock={now+20_000}
        ui.onNodeWithTag("plan-add-time").performClick();pick(9,1)
        ui.waitUntil(5000){runBlocking{vm.queuedContacts(role)}.any{it.notBefore==now+60_000}}
    }
    @Test fun orderedTimesManualAddDeleteAndReplan(){
        runBlocking{
            vm.companion.setPolicy(role,true,"test")
            vm.processing.tx{db->db.execSQL("UPDATE companion_state SET plan_due=? WHERE role=?",arrayOf<Any>(now+23*3600000L,role))}
            for(hour in listOf(1,2,4,6,24))vm.companion.addManualOpportunity(role,now+hour*3600000L)
        }
        page("role-companion",false)
        waitTag("role-pending-plans")
        ui.onNodeWithText("5 个时间 ›").assertExists()
        ui.onNodeWithTag("contact-banner-settings").assertDoesNotExist()
        shot("role-contact-light")
        click("role-pending-plans")
        waitTag("pending-plans-grid")
        val first=runBlocking{vm.queuedContacts(role)}.first()
        ui.onNodeWithTag("plan-delete-${first.id}").performClick()
        ui.waitUntil(5000){runBlocking{vm.queuedContacts(role)}.size==4}
        assertFalse(runBlocking{vm.cancelQueuedContact(role,first.id)})
        ui.onNodeWithTag("plan-add-time").performClick();pick(13,30)
        ui.waitUntil(5000){ui.onAllNodesWithText("已添加 今天 13:30").fetchSemanticsNodes().isNotEmpty()}
        val manual=runBlocking{vm.queuedContacts(role)}
        assertEquals(5,manual.size)
        assertEquals(now+270*60000L,manual[2].notBefore)
        runBlocking{vm.saveDailyPlanSettings(DailyPlanSettings(enabled=false))}
        ui.onNodeWithTag("plan-replan").performClick()
        ui.waitUntil(15000){ui.onAllNodesWithText("已重新规划").fetchSemanticsNodes().isNotEmpty()}
        val planned=runBlocking{vm.queuedContacts(role)}
        assertEquals(7,planned.size)
        assertEquals(manual,planned.filter{it.id.startsWith("daily:manual:")})
        ui.onNodeWithText(reason).assertDoesNotExist()
        ui.onNodeWithText("改时间").assertDoesNotExist()
        ui.onNodeWithTag("pending-plans-close").performClick()
        click("role-pending-plans")
        shot("pending-plans-sheet-light")
        ui.onNodeWithTag("pending-plans-close").performClick()
        page("role-companion",true)
        click("role-pending-plans");waitTag("pending-plans-grid")
        shot("pending-plans-sheet-dark")
    }
}
