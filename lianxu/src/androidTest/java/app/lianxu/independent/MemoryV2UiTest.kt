package app.lianxu.independent

import androidx.activity.compose.setContent
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import java.io.File

class MemoryV2UiTest {
    @get:Rule(order=0)val mock=MockChatFixture()
    @get:Rule(order=1)val ui=createAndroidComposeRule<LianxuActivity>()
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private fun app():AppState{lateinit var v:AppState;ui.activityRule.scenario.onActivity{v=ViewModelProvider(it)[AppState::class.java]};return v}
    private fun hideIme(){ui.activityRule.scenario.onActivity{a->(a.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(a.window.decorView.windowToken,0);a.window.decorView.clearFocus()};ui.waitForIdle()}
    private fun shot(name:String){hideIme();android.os.SystemClock.sleep(400);val dir=File(context.getExternalFilesDir(null),"evidence-memory-013").apply{mkdirs()};
      val bitmap=InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
      try {
          File(dir,"$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
      } finally { bitmap.recycle() }
    }
    @Test fun bothMemoryTabsSwipeAndKeepIndependentScrollsAndEditorDraft(){
        ui.waitUntil(15000){app().ready};val v=app();val repo=v.processing
        runBlocking{repo.tx{db->repeat(12){index->for(manual in listOf(false,true))repo.saveMemory(db,StoredMemory("swipe-$manual-$index","seed-lin",MemoryCategory.STATE_FACT,"合成${if(manual)"人工"else"角色"}记忆$index",manual=manual,about=MemoryAbout.USER,createdAt=System.currentTimeMillis()+index))}};v.refreshProcessing()}
        val before=runBlocking{repo.memories("seed-lin")}
        ui.runOnIdle{v.open("processing-role","seed-lin")};ui.waitUntil(15000){ui.onAllNodesWithTag("memory-tab-hers").fetchSemanticsNodes().isNotEmpty()}
        fun swipe(left:Boolean){ui.onNodeWithTag("memory-browser").performTouchInput{swipe(Offset(width*(if(left).8f else .2f),height*.65f),Offset(width*(if(left).2f else .8f),height*.65f),400)}}
        fun scroll()=ui.onNodeWithTag("memory-list").fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        ui.onNodeWithTag("memory-timeline").assertIsDisplayed()
        ui.onNodeWithTag("memory-tab-all").assertIsSelected()
        ui.onNodeWithText("搜索 ${before.size} 条记忆…").assertIsDisplayed()
        ui.onNodeWithTag("memory-list").performScrollToIndex(6);val all=scroll();assertTrue(all>0)
        ui.onNodeWithTag("memory-tab-hers").performClick()
        ui.onNodeWithTag("memory-list").performScrollToIndex(5);val hers=scroll();assertTrue(hers>0)
        ui.onNodeWithTag("memory-tab-mine").performClick()
        ui.onNodeWithTag("memory-list").performScrollToIndex(7);val mine=scroll();assertTrue(mine>0)
        ui.onNodeWithTag("memory-tab-hers").performClick();assertEquals(hers,scroll(),2f)
        ui.onNodeWithTag("memory-tab-all").performClick();assertEquals(all,scroll(),2f)
        ui.onNodeWithTag("memory-hub-tab-vectors").performClick()
        ui.waitUntil(15000){ui.onAllNodesWithTag("memory-vector-page").fetchSemanticsNodes().isNotEmpty()}
        ui.onAllNodesWithTag("inner-tab-2").assertCountEquals(0)
        ui.onNodeWithTag("memory-hub-tab-list").performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("memory-timeline").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("memory-tab-mine").performClick()
        assertEquals(mine,scroll(),2f)
        ui.onNodeWithTag("memory-list").performScrollToIndex(0);ui.onNodeWithTag("memory-add").performClick();ui.onNodeWithTag("memory-text").performTextInput("滑屏不能丢失的合成草稿")
        ui.onNodeWithTag("memory-text").performTouchInput{swipeLeft()};ui.onNodeWithTag("memory-text").assertTextContains("滑屏不能丢失的合成草稿");hideIme();ui.onNodeWithText("取消").performClick()
        ui.onNodeWithTag("memory-tab-mine").assertIsSelected();assertEquals(before,runBlocking{repo.memories("seed-lin")})
    }
    @Test fun overviewOpensThePendingProposalAndKeepsBothMemoryTabs() {
        ui.waitUntil(15000){app().ready}
        val vm=app()
        val repo=vm.processing
        runBlocking {
            val proposal=StoredMemory("overview-proposal","seed-lin",MemoryCategory.USER_PROFILE,"周末喜欢去书店")
            repo.tx{repo.candidate(it,"seed-lin",null,proposal,"待核对","overview-proposal")}
            vm.refreshProcessing()
        }
        ui.runOnIdle{vm.open("processing-role","seed-lin")}
        ui.waitUntil(10000){ui.onAllNodesWithTag("memory-review-shortcut").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithText("1 条待确认",substring=true).assertIsDisplayed()
        ui.onNodeWithTag("memory-review-shortcut").performClick()
        ui.onNodeWithTag("candidate-accept-overview-proposal").assertIsDisplayed()
        ui.onNodeWithTag("back").performClick()
        ui.onNodeWithTag("memory-tab-all").assertIsSelected()
        ui.onNodeWithTag("memory-tab-mine").assertExists()
    }

    @Test fun verifiedTimelineLinkOpensTheOtherDetailAndLockPersists(){
        ui.waitUntil(15000){app().ready};val vm=app();val role="seed-lin";val repo=vm.processing
        runBlocking {
            val ledger=ChatLedger(repo.store);val t=ledger.begin(role,"雨天一起看电影","test")
            check(ledger.finish(t.id,1,"记得那天"));val src=repo.sources(role).last()
            val first=StoredMemory("film",role,MemoryCategory.STATE_FACT,"一起看电影",core=true,about=MemoryAbout.BOTH,
                evidence=listOf(MemoryEvidence(src.source,"user",src.user.text,src.user.text,src.user.created,src.zone)))
            val other=first.copy(id="rain",text="那天一直下雨",core=false,locked=false)
            repo.tx{db->repo.saveMemory(db,first);repo.saveMemory(db,other)}
            repo.store.setPreference(MemoryAssociations.key(role),"""[{"character":"$role","source":"film","source_version":1,"target":"rain","target_version":1,"kind":"same_event","reason":"同一天","quote":"一起看电影","target_quote":"一直下雨","batch":"synthetic"}]""")
            vm.refreshProcessing()
        }
        ui.onNodeWithTag("tab-1").performClick()
        ui.onNodeWithTag("friend-row-$role").performScrollTo().performClick()
        ui.onNodeWithTag("role-memory-open").performScrollTo().performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("memory-link-film-rain").fetchSemanticsNodes().isNotEmpty()}
        shot("polish-timeline")
        ui.onNodeWithTag("memory-link-film-rain").performClick()
        ui.onNodeWithText("那天一直下雨").assertIsDisplayed()
        ui.onNodeWithTag("memory-detail-menu").performClick()
        ui.onNodeWithText("查看来源快照").assertIsDisplayed()
        ui.onNodeWithText("版本历史").assertDoesNotExist()
        ui.captureSheet("06-memory-detail-menu-light")
        ui.onNodeWithTag("memory-lock-toggle").performClick()
        ui.waitUntil(10000){runBlocking{repo.memories(role).first{it.id=="rain"}.locked}}
        ui.onNodeWithTag("back").performClick();ui.onNodeWithTag("memory-timeline").assertExists()
        ui.onNodeWithTag("memory-maintenance").performClick()
        ui.onNodeWithTag("memory-task-status").assertExists()
        ui.onNodeWithTag("memory-core-goal").assertDoesNotExist()
        ui.onNodeWithTag("core-budget-warning").assertDoesNotExist()
        val rules=runBlocking{repo.memoryRules().first}
        ui.onNodeWithTag("memory-rules-open").assertTextContains("${rules.recentRounds} / ${rules.summaryRounds} ›")
        shot("maintenance-collapsed")
        ui.onNodeWithTag("core-budget-status").performClick()
        val field=ui.onNodeWithTag("memory-core-goal").assertIsDisplayed()
        ui.onNodeWithTag("processing-sources").assertIsDisplayed()
        shot("maintenance-expanded")
        field.performTextReplacement("99")
        ui.onNodeWithText("保存").assertIsNotEnabled()
        field.performTextReplacement("1500")
        ui.onNodeWithText("保存").performClick()
        ui.waitUntil(10_000){runBlocking{repo.policy(role).first.coreGoal==1500}}
        ui.onNodeWithTag("processing-sources").assertExists()
        hideIme()
        ui.waitUntil(5000) {
            androidx.core.view.ViewCompat.getRootWindowInsets(ui.activity.window.decorView)
                ?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) != true
        }
        ui.dismissMemoryMaintenance()
        ui.onNodeWithTag("memory-timeline").assertExists()
        ui.onNodeWithTag("memory-maintenance").performClick()
        ui.onNodeWithTag("memory-core-goal").assertDoesNotExist()
        ui.onNodeWithTag("memory-rules-open").performClick()
        ui.onNodeWithTag("memory-rules-page").assertExists()
        ui.onNodeWithTag("back").performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("memory-manage").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("memory-manage").assertExists()
        ui.onNodeWithTag("back").performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("memory-timeline").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("back").performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("role-inner-world-open").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("role-inner-world-open").assertExists()
        ui.onNodeWithTag("back").performClick()
        ui.onNodeWithTag("friend-row-$role").assertExists()
    }
    @Test fun originalContentBrowserNewEditorIndependentFiltersAndLegacyDetails(){
        ui.waitUntil(15000){app().ready};val v=app();val repo=v.processing;var preferenceId="";var legacyId=""
        runBlocking{
            repo.store.add(listOf(Friend("modern-ui","时安","合成数据 · 本机验收")),false)
            repo.manualSave("modern-ui",null,"最近在学烘焙，想把面包做得松软一点。",MemoryCategory.STATE_FACT,false,false,MemoryAbout.CHARACTER,listOf("日常"))
            preferenceId=repo.manualSave("modern-ui",null,"不喜欢太甜的饮料，更爱清淡一点。",MemoryCategory.PREFERENCE_BOUNDARY,true,true,MemoryAbout.USER,listOf("饮食")).id
            repo.manualSave("modern-ui",null,"一起讨论过旅行计划，想找个安静的地方。",MemoryCategory.EXPERIENCE_MEMORY,false,false,MemoryAbout.BOTH,listOf("旅行"))
            repo.manualSave("modern-ui",null,"周五聊聊最近读的书。",MemoryCategory.COMMITMENT_OPEN,false,false,MemoryAbout.BOTH,listOf("阅读"),"2000-01-01")
            legacyId=repo.manualSave("modern-ui",null,"旧版原文，不做迁移。",MemoryCategory.USER_PROFILE,true,true).id;v.refreshProcessing()
        }
        ui.runOnIdle{v.open("processing-role","modern-ui")};ui.onNodeWithTag("memory-list").assertExists();shot("01-memory-browser-real-app")
        ui.onNodeWithText("我写的").performClick();ui.onNodeWithTag("memory-add").performClick();ui.onNodeWithTag("memory-text").performTextInput("喜欢夜晚散步。")
        ui.onNodeWithTag("memory-category-picker").performScrollTo().performClick();ui.onNodeWithTag("category-option-PREFERENCE_BOUNDARY").performClick();ui.onNodeWithTag("about-BOTH").performScrollTo().performClick();ui.onNodeWithTag("memory-tags").performScrollTo().performTextInput("习惯，散步")
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        ui.waitForIdle()
        ui.onNodeWithTag("memory-tags").performScrollTo();captureUpgradeScreen("memory-tags")
        ui.onNodeWithTag("memory-save").assertIsDisplayed();shot("02-memory-editor-real-app");ui.onNodeWithTag("memory-save").performClick();ui.waitUntil(10000){runBlocking{repo.memories("modern-ui").size==6}}
        ui.onNodeWithText("她记下的").performClick();ui.onNodeWithText("还没有记下什么，多聊聊吧").assertExists();ui.onNodeWithText("我写的").performClick()
        ui.onNodeWithTag("memory-list").performScrollToNode(hasText("喜欢夜晚散步。"));ui.onNodeWithText("喜欢夜晚散步。").assertExists()
        ui.onNodeWithTag("memory-list").performScrollToNode(hasTestTag("memory-$preferenceId"));ui.onNodeWithTag("memory-$preferenceId").performClick();shot("04-memory-detail-real-app");ui.onNodeWithTag("memory-edit").performClick()
        ui.onNodeWithTag("memory-text").assertIsDisplayed()
        ui.captureSheet("04-memory-editor-light")
        ui.onNodeWithTag("memory-text").performTextReplacement("清淡就好，不爱太甜。");hideIme();ui.onNodeWithTag("memory-save").performClick()
        ui.waitUntil(10000){runBlocking{repo.memories("modern-ui").single{it.id==preferenceId}.version==2}};ui.onNodeWithTag("back").performClick()
        ui.onNodeWithTag("memory-filter-legacy").assertDoesNotExist()
        val original=runBlocking{repo.memories("modern-ui").single{it.id==legacyId}}
        ui.onNodeWithTag("memory-list").performScrollToNode(hasTestTag("memory-$legacyId"));ui.onNodeWithTag("memory-$legacyId").performClick()
        ui.onNodeWithTag("memory-edit").assertDoesNotExist();ui.onNodeWithTag("memory-detail-menu").performClick();ui.onNodeWithText("查看来源快照").performClick();ui.onNodeWithText("原分类：旧版：用户画像",substring=true).assertExists();ui.onNodeWithText("关闭").performClick()
        ui.activityRule.scenario.recreate();ui.onNodeWithText("旧版原文，不做迁移。").assertExists()
        assertEquals(original,runBlocking{repo.memories("modern-ui").single{it.id==legacyId}})
        runBlocking{val p=repo.memories("modern-ui").first{it.id==preferenceId};assertEquals(MemoryAbout.USER,p.about);assertTrue(p.core&&p.locked&&p.manual);assertEquals(listOf("饮食"),p.tags);assertEquals(MemoryLife.ACTIVE,repo.memories("modern-ui").first{it.category==MemoryCategory.COMMITMENT_OPEN}.life);assertTrue(repo.memories("seed-an").isEmpty())}
    }

    @Test fun sourceImpactKeepsSelectionInDraftUntilConfirmed(){
        val vm=app()
        ui.waitUntil(15000){vm.ready}
        val repo=vm.processing
        val source=runBlocking {
            val ledger=ChatLedger(repo.store)
            val turn=ledger.begin("seed-lin","合成原话","fixture")
            ledger.finish(turn.id,turn.attempt,"合成回复")
            val row=repo.sources("seed-lin").first{it.source.turnId==turn.userMessageId}
            val evidence=MemoryEvidence(row.source,"user",row.user.text,row.user.text,row.user.created,row.zone)
            val proposal=StoredMemory("source-test","seed-lin",MemoryCategory.USER_PROFILE,"合成候选",evidence=listOf(evidence))
            repo.tx{repo.candidate(it,"seed-lin",null,proposal,"合成建议","source-test")}
            row
        }
        var confirmed:SourceImpact?=null
        ui.activityRule.scenario.onActivity { activity->
            activity.setContent{LianxuTheme{SourceEditor(repo,source,{}){confirmed=it}}}
        }
        ui.onNodeWithTag("source-text").performTextReplacement("已修订的原话")
        ui.onNodeWithTag("source-save").performClick()
        val keep="保留记忆文字（仅标旧证据失效）"
        val invalidate="连同相关自动记忆一起作废"
        ui.waitUntil(10000){ui.onAllNodesWithTag("source-confirm").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithText(keep).assertIsSelected()
        ui.onNodeWithText(invalidate).performClick().assertIsSelected()
        assertNull(confirmed)
        ui.onNodeWithTag("source-confirm").performClick()
        assertEquals(SourceMemoryChoice.INVALIDATE,confirmed?.choice)
        assertEquals("已修订的原话",confirmed?.text)
    }
}
