package app.lianxu.independent

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.setContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** v139: 极简两行记忆主页、实时搜索/高亮、★核心容量与直接取消核心、平铺「记忆管理」子页。 */
class V139MemorySearchAndCleanUiTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private val shots get()=File(context.getExternalFilesDir(null),"research-139-shots").apply{mkdirs()}

    @get:Rule(order=0) val fixture=MockChatFixture()
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()

    private fun app():AppState{
        lateinit var vm:AppState
        ui.activityRule.scenario.onActivity{vm=ViewModelProvider(it)[AppState::class.java]}
        return vm
    }
    private fun hideIme(){
        ui.runOnIdle{ui.activity.getSystemService(InputMethodManager::class.java)
            .hideSoftInputFromWindow(ui.activity.window.decorView.windowToken,0)}
        ui.waitForIdle()
    }
    private fun shot(name:String){
        hideIme();SystemClock.sleep(250)
        val inst=InstrumentationRegistry.getInstrumentation();inst.uiAutomation.waitForIdle(300,3000)
        val bitmap=inst.uiAutomation.takeScreenshot()
        try{File(shots,"$name.png").outputStream().use{assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}}
        finally{bitmap.recycle()}
    }
    private fun seed(role:String,vm:AppState){
        val repo=vm.processing
        runBlocking{
            repo.store.add(listOf(Friend(role,"合成记忆角色","合成验收")),false)
            val ledger=ChatLedger(repo.store)
            val turn=ledger.begin(role,"周六一起去看展，记得带伞","test")
            check(ledger.finish(turn.id,turn.attempt,"好呀，我会记得。"))
            val source=repo.sources(role).last()
            val evidence=MemoryEvidence(source.source,"user",source.user.text,source.user.text,source.user.created,source.zone)
            val now=System.currentTimeMillis()
            repo.tx{db->
                repo.saveMemory(db,StoredMemory("core-1",role,MemoryCategory.STATE_FACT,"清晨去公园散步看花开",core=true,manual=true,about=MemoryAbout.USER,createdAt=now-600_000))
                repo.saveMemory(db,StoredMemory("core-2",role,MemoryCategory.PREFERENCE_BOUNDARY,"喝咖啡一定要加燕麦奶",core=true,manual=true,about=MemoryAbout.USER,tags=listOf("饮食"),createdAt=now-500_000))
                repo.saveMemory(db,StoredMemory("core-3",role,MemoryCategory.EXPERIENCE_MEMORY,"雨天喜欢坐在窗边听老歌",core=true,manual=true,about=MemoryAbout.BOTH,createdAt=now-400_000))
                repo.saveMemory(db,StoredMemory("core-4",role,MemoryCategory.COMMITMENT_OPEN,"下周三去书店买画册和明信片",core=true,manual=true,about=MemoryAbout.BOTH,tags=listOf("约会"),createdAt=now-300_000))
                repo.saveMemory(db,StoredMemory("hers-1",role,MemoryCategory.EXPERIENCE_MEMORY,"周末去海边看日落",evidence=listOf(evidence),about=MemoryAbout.BOTH,createdAt=now-200_000))
                repo.saveMemory(db,StoredMemory("mine-1",role,MemoryCategory.STATE_FACT,"我亲手写下的睡前小习惯",manual=true,locked=true,about=MemoryAbout.USER,createdAt=now-100_000))
            }
            repo.savePolicy(role,ProcessingPolicy(coreGoal=100))
            vm.refreshProcessing()
        }
    }
    private fun open(role:String,dark:Boolean,vm:AppState){
        ui.activityRule.scenario.onActivity{it.setContent{LianxuTheme(dark){Lianxu(vm)}}}
        ui.runOnIdle{vm.open("processing-role",role)}
        ui.waitUntil(15000){ui.onAllNodesWithTag("memory-tab-all").fetchSemanticsNodes().isNotEmpty()&&
            ui.onAllNodesWithTag("memory-timeline").fetchSemanticsNodes().isNotEmpty()}
    }
    private fun filterTops()=listOf("memory-tab-all","memory-filter-core","memory-tab-hers","memory-tab-mine")
        .map{ui.onNodeWithTag(it).fetchSemanticsNode().boundsInRoot.top}

    @Test fun minimalBrowserSearchCoreStripAndFlatManagePage(){
        val vm=app();ui.waitUntil(15000){vm.ready}
        val role="v139-light"
        seed(role,vm)
        open(role,false,vm)
        val repo=vm.processing
        assertTrue(runBlocking{repo.coreBudget(role).overGoal})

        ui.onNodeWithTag("memory-search").assertIsDisplayed()
        ui.onNodeWithTag("memory-add").assertIsDisplayed()
        ui.onNodeWithText("搜索 6 条记忆…").assertIsDisplayed()
        ui.onNodeWithTag("memory-search").assertIsNotFocused()
        // 点击搜索胶囊左侧放大镜与上下留白区域，必须聚焦输入框并弹出软键盘。
        val density=ui.density.density
        ui.onNodeWithTag("memory-search-capsule").performTouchInput{click(Offset(6f*density,3f*density))}
        ui.waitUntil(5000){runCatching{ui.onNodeWithTag("memory-search").assertIsFocused();true}.getOrDefault(false)}
        ui.waitUntil(5000){runCatching{
            assertTrue(ViewCompat.getRootWindowInsets(ui.activity.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime())==true);true
        }.getOrDefault(false)}
        hideIme()
        for(tag in listOf("memory-tab-all","memory-filter-core","memory-tab-hers","memory-tab-mine"))ui.onNodeWithTag(tag).assertExists()
        ui.onNodeWithTag("memory-tab-all").assertIsSelected()
        val tops=filterTops()
        assertTrue("四枚筛选芯片必须保持单行：$tops",tops.max()-tops.min()<2f)
        val searchBottom=ui.onNodeWithTag("memory-search").fetchSemanticsNode().boundsInRoot.bottom
        assertTrue("筛选条必须在搜索行下方",tops.min()>searchBottom)
        assertTrue(ui.onAllNodesWithText("更多").fetchSemanticsNodes().isEmpty())
        assertTrue(ui.onAllNodesWithText("共 6 条记忆").fetchSemanticsNodes().isEmpty())
        assertTrue(ui.onAllNodesWithText("★ 只看核心").fetchSemanticsNodes().isEmpty())
        ui.onNodeWithTag("memory-list").performScrollToNode(hasTestTag("memory-mine-1"))
        ui.onNodeWithTag("memory-mine-1").assertExists()
        ui.onNodeWithText("· 已锁定",substring=true).assertExists()
        ui.onNodeWithTag("memory-list").performScrollToIndex(0)
        shot("memory-main-light")

        // 实时搜索 + 清除 + ★核心容量条（超额）
        ui.onNodeWithTag("memory-search").performTextInput("咖啡")
        ui.waitUntil(10000){ui.onAllNodesWithTag("memory-core-2").fetchSemanticsNodes().isNotEmpty()&&
            ui.onAllNodesWithTag("memory-core-1").fetchSemanticsNodes().isEmpty()}
        ui.onNodeWithTag("memory-search-clear").assertIsDisplayed()
        ui.onNodeWithTag("memory-filter-core").performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("core-budget-strip").fetchSemanticsNodes().isNotEmpty()&&
            ui.onAllNodesWithTag("core-budget-warning").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithText("核心容量有点满",substring=true).assertIsDisplayed()
        ui.onNodeWithTag("core-budget-warning").assertIsDisplayed()
        ui.onNodeWithTag("memory-filter-core").assertIsSelected()
        shot("memory-search-core-light")

        ui.onNodeWithTag("memory-search-clear").performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("memory-search-clear").fetchSemanticsNodes().isEmpty()&&
            ui.onAllNodesWithTag("memory-core-1").fetchSemanticsNodes().isNotEmpty()}
        assertEquals("搜索 6 条记忆…",ui.onNodeWithText("搜索 6 条记忆…").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString(""){it.text})
        // 超额时直接取消一条核心记忆
        ui.onNodeWithTag("core-demote-core-1").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("core-demote-confirm").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("core-demote-confirm").performClick()
        ui.waitUntil(10000){runBlocking{!repo.memories(role).first{it.id=="core-1"}.core}}
        ui.waitUntil(5000){ui.onAllNodesWithTag("memory-core-1").fetchSemanticsNodes().isEmpty()}

        // 返回全部，右上角「管理」一步直达平铺「记忆管理」页
        ui.onNodeWithTag("memory-tab-all").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("memory-mine-1").fetchSemanticsNodes().isNotEmpty()||
            ui.onAllNodesWithTag("memory-hers-1").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("memory-maintenance").assertIsDisplayed().performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("memory-manage").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithText("记忆管理").assertIsDisplayed()
        for(tag in listOf("memory-task-status","memory-retry","memory-rules-open","core-budget-status","processing-sources"))
            ui.onNodeWithTag(tag).assertExists()
        ui.onNodeWithTag("memory-core-goal").assertDoesNotExist()
        ui.onNodeWithTag("memory-batch-failure").assertDoesNotExist()
        shot("memory-manage-light")

        // 调整容量上限弹窗
        ui.onNodeWithTag("core-budget-status").performScrollTo().performClick()
        ui.waitUntil(5000){ui.onAllNodesWithTag("memory-core-goal").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("memory-core-goal").performTextReplacement("99")
        ui.onNodeWithTag("memory-core-save").assertIsNotEnabled()
        ui.onNodeWithTag("memory-core-goal").performTextReplacement("1500")
        ui.onNodeWithTag("memory-core-save").assertIsEnabled().performClick()
        ui.waitUntil(10000){runBlocking{repo.policy(role).first.coreGoal==1500}}
        ui.waitUntil(5000){ui.onAllNodesWithTag("memory-core-goal").fetchSemanticsNodes().isEmpty()}

        // 原始聊天来源记录直接可见可点
        ui.onNodeWithTag("processing-sources").performScrollTo().performClick()
        ui.waitUntil(10000){ui.onAllNodesWithText("聊天原话").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithText("周六一起去看展，记得带伞").assertExists()
        ui.onNodeWithText("关闭").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithText("聊天原话").fetchSemanticsNodes().isEmpty()}

        // 总结规则行进入设置页并返回记忆管理页
        ui.onNodeWithTag("memory-rules-open").performScrollTo().performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("memory-rules-page").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("back").performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("memory-manage").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("memory-manage").assertIsDisplayed()
        ui.onNodeWithTag("memory-rules-open").performScrollTo().assertExists()
    }

    @Test fun darkMainBrowserScreenshotUsesCleanTwoRowLayout(){
        val vm=app();ui.waitUntil(15000){vm.ready}
        val role="v139-dark"
        seed(role,vm)
        open(role,true,vm)
        ui.onNodeWithTag("memory-search").assertIsDisplayed()
        ui.onNodeWithTag("memory-add").assertIsDisplayed()
        for(tag in listOf("memory-tab-all","memory-filter-core","memory-tab-hers","memory-tab-mine"))ui.onNodeWithTag(tag).assertExists()
        val tops=filterTops()
        assertTrue("四枚筛选芯片必须保持单行：$tops",tops.max()-tops.min()<2f)
        shot("memory-main-dark")
    }
}
