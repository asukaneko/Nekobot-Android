package app.lianxu.independent

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import java.io.File

/** research-129：记忆分组清晰化 + 总结与维护弹窗美化的合成数据验收。 */
class MemoryUiRedesignTest {
    @get:Rule(order=0)val mock=MockChatFixture()
    @get:Rule(order=1)val ui=createAndroidComposeRule<LianxuActivity>()
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private fun app():AppState{lateinit var v:AppState;ui.activityRule.scenario.onActivity{v=ViewModelProvider(it)[AppState::class.java]};return v}
    private fun hideIme(){ui.activityRule.scenario.onActivity{a->(a.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(a.window.decorView.windowToken,0);a.window.decorView.clearFocus()};ui.waitForIdle()}
    private fun shot(name:String){
        hideIme();SystemClock.sleep(500)
        val dir=File(context.getExternalFilesDir(null),"research-129").apply{mkdirs()}
        val b=InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        try{File(dir,"$name.png").outputStream().use{check(b.compress(Bitmap.CompressFormat.PNG,100,it))}}finally{b.recycle()}
    }
    private fun setNight(yes:Boolean){
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("cmd uimode night ${if(yes)"yes" else "no"}").close()
        SystemClock.sleep(1200)
    }
    private fun openMemory(role:String){
        val v=app()
        ui.runOnIdle{v.open("processing-role",role)}
        ui.waitUntil(15000){ui.onAllNodesWithTag("memory-tab-all").fetchSemanticsNodes().isNotEmpty()}
    }
    private fun openMaintenance(role:String){
        val v=app()
        ui.runOnIdle{v.open("detail",role)}
        ui.onNodeWithTag("role-memory-open").performScrollTo().performClick()
        ui.waitUntil(15000){ui.onAllNodesWithTag("memory-timeline").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("memory-maintenance").performClick()
        ui.waitUntil(15000){ui.onAllNodesWithTag("memory-task-status").fetchSemanticsNodes().isNotEmpty()}
    }

    @Test fun chatMemoryCoreStaysInHersWithBadges(){
        val v=app();val repo=v.processing;val role="redesign-group"
        runBlocking{
            repo.store.add(listOf(Friend(role,"合成群","合成数据")),false)
            val ledger=ChatLedger(repo.store);val t=ledger.begin(role,"记得周六一起去看展","test")
            check(ledger.finish(t.id,t.attempt,"好啊"));val src=repo.sources(role).last()
            val evidence=MemoryEvidence(src.source,"user",src.user.text,src.user.text,src.user.created,src.zone)
            repo.tx{db->
                repo.saveMemory(db,StoredMemory("chat1",role,MemoryCategory.STATE_FACT,"周六一起去看展",evidence=listOf(evidence),about=MemoryAbout.BOTH))
                repo.saveMemory(db,StoredMemory("hand1",role,MemoryCategory.PREFERENCE_BOUNDARY,"喜欢清淡的茶",manual=true,about=MemoryAbout.USER))
            }
            v.refreshProcessing()
        }
        openMemory(role)
        ui.onNodeWithTag("memory-tab-all").assertIsSelected()
        ui.onNodeWithText("搜索 2 条记忆…").assertIsDisplayed()
        ui.onNodeWithTag("memory-tab-hers").performClick()
        ui.onNodeWithText("周六一起去看展").assertIsDisplayed()
        ui.onNodeWithText("喜欢清淡的茶").assertDoesNotExist()
        ui.onNodeWithTag("memory-tab-mine").performClick()
        ui.onNodeWithText("喜欢清淡的茶").assertIsDisplayed()
        ui.onNodeWithText("周六一起去看展").assertDoesNotExist()
        ui.onNodeWithTag("memory-tab-all").performClick()
        ui.onNodeWithTag("memory-chat1").performClick()
        ui.onNodeWithText("从聊天里记下的",substring=true).assertIsDisplayed()
        ui.onNodeWithTag("memory-detail-menu").performClick()
        ui.onNodeWithText("设为核心").performClick()
        ui.waitUntil(10000){runBlocking{repo.memories(role).first{it.id=="chat1"}.core}}
        ui.onNodeWithText("已人工确认保护",substring=true).assertIsDisplayed()
        ui.onNodeWithTag("back").performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("memory-tab-all").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("memory-tab-hers").performClick()
        ui.onNodeWithText("周六一起去看展").assertIsDisplayed()
        ui.onAllNodesWithText("· 核心").onLast().assertIsDisplayed()
        ui.onNodeWithTag("memory-timeline").assertIsDisplayed()
        ui.onNodeWithTag("memory-tab-mine").performClick()
        ui.onNodeWithText("周六一起去看展").assertDoesNotExist()
        ui.onNodeWithText("喜欢清淡的茶").assertIsDisplayed()
        val after=runBlocking{repo.memories(role).first{it.id=="chat1"}}
        assertTrue(after.manual&&after.core&&after.evidence.isNotEmpty())
    }

    @Test fun threeTabsAndCoreFilter(){
        val v=app();val repo=v.processing;val role="redesign-filter"
        runBlocking{
            repo.store.add(listOf(Friend(role,"合成筛","合成数据")),false)
            val ledger=ChatLedger(repo.store);val t=ledger.begin(role,"阳台的多肉长得很好","test")
            check(ledger.finish(t.id,t.attempt,"嗯"));val src=repo.sources(role).last()
            val evidence=MemoryEvidence(src.source,"user",src.user.text,src.user.text,src.user.created,src.zone)
            repo.tx{db->
                repo.saveMemory(db,StoredMemory("coreA",role,MemoryCategory.STATE_FACT,"核心习惯早起",core=true,manual=true,about=MemoryAbout.USER))
                repo.saveMemory(db,StoredMemory("plainB",role,MemoryCategory.STATE_FACT,"随手记的便签",manual=true,about=MemoryAbout.USER))
                repo.saveMemory(db,StoredMemory("chatC",role,MemoryCategory.STATE_FACT,"阳台的多肉长得很好",evidence=listOf(evidence),about=MemoryAbout.BOTH))
            }
            v.refreshProcessing()
        }
        openMemory(role)
        ui.onNodeWithText("搜索 3 条记忆…").assertIsDisplayed()
        ui.onNodeWithTag("memory-tab-hers").performClick()
        ui.onNodeWithText("阳台的多肉长得很好").assertIsDisplayed()
        ui.onNodeWithText("核心习惯早起").assertDoesNotExist()
        ui.onNodeWithTag("memory-tab-mine").performClick()
        ui.onNodeWithText("核心习惯早起").assertIsDisplayed()
        ui.onNodeWithText("阳台的多肉长得很好").assertDoesNotExist()
        ui.onNodeWithTag("memory-tab-all").performClick()
        ui.onNodeWithTag("memory-filter-core").performClick()
        ui.onNodeWithText("核心习惯早起").assertIsDisplayed()
        ui.onNodeWithText("随手记的便签").assertDoesNotExist()
        ui.onNodeWithText("阳台的多肉长得很好").assertDoesNotExist()
        ui.onNodeWithTag("memory-tab-hers").performClick()
        ui.onNodeWithText("阳台的多肉长得很好").assertIsDisplayed()
        ui.onNodeWithText("核心习惯早起").assertDoesNotExist()
        ui.onNodeWithTag("memory-tab-mine").performClick()
        ui.onNodeWithText("核心习惯早起").assertIsDisplayed()
        ui.onNodeWithTag("memory-filter-core").performClick()
        ui.onNodeWithText("核心习惯早起").assertIsDisplayed()
        ui.onNodeWithTag("memory-tab-all").performClick()
        ui.onNodeWithText("随手记的便签").assertIsDisplayed()
    }

    @Test fun maintenanceOvergoalFoldExpandAndDemote(){
        setNight(false);ui.activityRule.scenario.recreate()
        val v=app();val repo=v.processing;val role="redesign-maint"
        runBlocking{
            repo.store.add(listOf(Friend(role,"合成护","合成数据")),false)
            val ledger=ChatLedger(repo.store);val t=ledger.begin(role,"第一次去海边","test")
            check(ledger.finish(t.id,t.attempt,"记得"));val src=repo.sources(role).last()
            val evidence=MemoryEvidence(src.source,"user",src.user.text,src.user.text,src.user.created,src.zone)
            repo.tx{db->
                repo.saveMemory(db,StoredMemory("over-1",role,MemoryCategory.STATE_FACT,"核心记忆一号内容足够长一些",core=true,manual=true,evidence=listOf(evidence),about=MemoryAbout.BOTH))
                repo.saveMemory(db,StoredMemory("over-2",role,MemoryCategory.STATE_FACT,"核心记忆二号内容足够长一些",core=true,manual=true,about=MemoryAbout.USER))
                repo.saveMemory(db,StoredMemory("over-3",role,MemoryCategory.PREFERENCE_BOUNDARY,"核心记忆三号内容足够长一些",core=true,manual=true,about=MemoryAbout.USER))
                repo.saveMemory(db,StoredMemory("over-4",role,MemoryCategory.EXPERIENCE_MEMORY,"核心记忆四号内容足够长一些",core=true,manual=true,about=MemoryAbout.BOTH))
            }
            repo.savePolicy(role,ProcessingPolicy(coreGoal=100))
            v.refreshProcessing()
        }
        openMaintenance(role)
        ui.onNodeWithTag("memory-manage").assertIsDisplayed()
        ui.onNodeWithTag("core-budget-status").assertIsDisplayed()
        ui.onNodeWithText(" / 100",substring=true).assertIsDisplayed()
        ui.onNodeWithTag("memory-rules-open").performScrollTo().assertIsDisplayed()
        ui.onNodeWithTag("manage-goto-core").performScrollTo().assertIsDisplayed()
        ui.onNodeWithTag("core-demote-over-1").assertDoesNotExist()
        shot("maintenance-overgoal-light")
        ui.onNodeWithTag("manage-goto-core").performScrollTo().performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("memory-filter-core").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("memory-filter-core").assertIsSelected()
        ui.onNodeWithTag("core-budget-warning").assertIsDisplayed()
        ui.onNodeWithTag("core-demote-over-1").assertIsDisplayed()
        ui.onNodeWithTag("core-demote-over-2").assertIsDisplayed()
        ui.onNodeWithTag("core-demote-over-3").assertExists()
        ui.onNodeWithTag("core-demote-over-4").assertExists()
        shot("core-overgoal-light")
        ui.onNodeWithTag("core-demote-over-1").performClick()
        ui.onNodeWithTag("core-demote-confirm").performClick()
        ui.waitUntil(10000){runBlocking{!repo.memories(role).first{it.id=="over-1"}.core}}
        ui.waitUntil(5000){ui.onAllNodesWithTag("core-demote-over-1").fetchSemanticsNodes().isEmpty()}
        ui.onNodeWithTag("core-demote-over-2").assertExists()
    }

    @Test fun maintenanceOvergoalDarkShot(){
        val v=app();val repo=v.processing;val role="redesign-dark"
        runBlocking{
            repo.store.add(listOf(Friend(role,"合成夜","合成数据")),false)
            repo.tx{db->
                repeat(4){i->repo.saveMemory(db,StoredMemory("dark-$i",role,MemoryCategory.STATE_FACT,"深色核心记忆第${i+1}条内容",core=true,manual=true,about=MemoryAbout.USER))}
            }
            repo.savePolicy(role,ProcessingPolicy(coreGoal=100))
            v.refreshProcessing()
        }
        try{
            setNight(true);ui.activityRule.scenario.recreate()
            openMaintenance(role)
            ui.onNodeWithTag("memory-manage").assertIsDisplayed()
            ui.onNodeWithTag("memory-task-status").assertIsDisplayed()
            ui.onNodeWithTag("core-budget-status").assertIsDisplayed()
            ui.onNodeWithTag("manage-goto-core").assertExists()
            shot("maintenance-overgoal-dark")
        }finally{
            setNight(false);ui.activityRule.scenario.recreate()
        }
    }

    @Test fun memoryTabsLightShot(){
        setNight(false);ui.activityRule.scenario.recreate()
        val v=app();val repo=v.processing;val role="redesign-tabs"
        runBlocking{
            repo.store.add(listOf(Friend(role,"合成页","合成数据")),false)
            val ledger=ChatLedger(repo.store);val t=ledger.begin(role,"楼下的桂花开了","test")
            check(ledger.finish(t.id,t.attempt,"好香"));val src=repo.sources(role).last()
            val evidence=MemoryEvidence(src.source,"user",src.user.text,src.user.text,src.user.created,src.zone)
            repo.tx{db->
                repo.saveMemory(db,StoredMemory("tab-chat",role,MemoryCategory.STATE_FACT,"楼下的桂花开了",core=true,manual=true,evidence=listOf(evidence),about=MemoryAbout.BOTH))
                repo.saveMemory(db,StoredMemory("tab-hand",role,MemoryCategory.PREFERENCE_BOUNDARY,"睡前要喝温水",manual=true,locked=true,about=MemoryAbout.USER))
            }
            v.refreshProcessing()
        }
        openMemory(role)
        ui.onNodeWithTag("memory-tab-hers").performClick()
        ui.waitForIdle()
        ui.onAllNodesWithText("· 核心").onLast().assertIsDisplayed()
        ui.onNodeWithTag("memory-timeline").assertIsDisplayed()
        shot("memory-tabs-light")
    }
}
