package app.lianxu.independent

import android.graphics.Bitmap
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

@SdkSuppress(minSdkVersion=29)
class ContactRhythmUiTest {
    @get:Rule(order=0) val fixture=MockChatFixture({object:TextChatClient{
        override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult = error("界面测试不应调用模型")
    }})
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()
    private lateinit var vm:AppState
    private val inst=InstrumentationRegistry.getInstrumentation()
    private val role="seed-lin"
    private val now=System.currentTimeMillis()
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
            activity.setContent{LianxuTheme(dark){Lianxu(vm)}}
        }
    }
    private fun waitTag(tag:String){ui.waitUntil(10000){ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()}}
    private fun click(tag:String){
        ui.waitUntil(10000){ui.onAllNodes(hasTestTag(tag) and isEnabled()).fetchSemanticsNodes().size==1}
        ui.onNodeWithTag(tag).performScrollTo().performClick()
    }
    private fun shot(name:String,visibleText:String){
        ui.waitForIdle()
        ui.onNodeWithText(visibleText,substring=true).assertIsDisplayed()
        inst.waitForIdleSync()
        android.os.SystemClock.sleep(350)
        inst.uiAutomation.waitForIdle(250,4000)
        val image=inst.uiAutomation.takeScreenshot()
        try{File(inst.targetContext.getExternalFilesDir("step2-shots"),"$name.png").outputStream().use{
            assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,it))
        }}finally{image.recycle()}
    }
    @Test fun globalRoleAndTimelineScreens(){
        runBlocking {
            vm.companion.setPolicy(role,true,"test")
            vm.processing.tx{db->
                ContactSchedule.anchor(db,role,now)
                ContactSchedule.add(db,role,"followup",now+1800000,"接着刚才的话聊聊")
                ContactSchedule.add(db,role,"say",now+3600000,"生日快乐",ContactSchedule.allocate(db,role))
                val memory=StoredMemory("book",role,MemoryCategory.STATE_FACT,"约好带书",about=MemoryAbout.USER)
                vm.processing.saveMemory(db,memory)
                ContactSchedule.add(db,role,"remind",now+5400000,"提醒你带书",ContactSchedule.allocate(db,role),memory=memory.id)
            }
        }
        page("toolbox-contact",false)
        waitTag(ContactSchedule.WAKE)
        click("contact-cap-3")
        ui.waitUntil{runBlocking{vm.contactSettings()[ContactSchedule.CAP]==3}}
        ui.onNodeWithText("每天最多 3 次").assertIsDisplayed()
        click("contact-cap-0")
        ui.waitUntil{ui.onAllNodesWithText("自然不限").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithText("关闭").assertIsDisplayed()
        shot("toolbox-contact","自然不限")
        click("toolbox-contact-"+role);waitTag("contact-pending")
        ui.onNodeWithText("今日陪伴节律").assertIsDisplayed();ui.onNodeWithText("08:00 醒来").assertIsDisplayed()
        shot("role-contact","今日陪伴节律")
        click("contact-pending");ui.onNodeWithText("生日快乐").assertIsDisplayed()
        listOf("短时追问","必发定约","定时提醒","关联记忆 · 事完自动消").forEach{ui.onNodeWithText(it).assertIsDisplayed()}
        shot("pending-timeline-sheet","事完自动消")
        page("toolbox-contact",true);waitTag(ContactSchedule.WAKE);shot("dark-toolbox","自然不限")
        click("toolbox-contact-"+role);waitTag("contact-pending");shot("dark-role","今日陪伴节律")
        click("contact-pending");ui.onNodeWithText("关联记忆 · 事完自动消").assertIsDisplayed();shot("dark-sheet","事完自动消")
        ui.onAllNodesWithText("取消").onFirst().performClick()
        ui.waitUntil { runBlocking {
            val queued = vm.queuedContacts(role)
            queued.size == 2 && queued.none { it.kind == "followup" }
        } }
        // The database commit precedes the coroutine that removes the row after its exit.
        ui.waitUntil { ui.onAllNodesWithText("短时追问").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithText("必发定约").assertIsDisplayed()
        ui.onNodeWithText("定时提醒").assertIsDisplayed()
        ui.onNodeWithText("短时追问").assertDoesNotExist()
    }
}
