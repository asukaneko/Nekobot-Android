package app.lianxu.independent

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class MemoryEditorSessionUiTest {
    @get:Rule(order=0) val fixture=MockChatFixture()
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()
    private val role="seed-lin"
    private lateinit var vm:AppState
    private fun tag(s:String)=ui.onNodeWithTag(s)
    private fun waitTag(s:String){
        ui.waitUntil(20000){ui.onAllNodesWithTag(s).fetchSemanticsNodes().size==1}
    }
    private fun seed(text:String,label:String)=runBlocking {
        vm.processing.manualSave(role,null,text,MemoryCategory.STATE_FACT,false,false,MemoryAbout.USER,listOf(label))
    }
    private fun init(){
        ui.activityRule.scenario.onActivity { vm=ViewModelProvider(it)[AppState::class.java] }
        ui.waitUntil(20000){vm.ready}
    }
    private fun enter(){
        runBlocking { vm.refreshProcessing() }
        ui.runOnIdle { vm.open("processing-role",role) }
        waitTag("memory-tab-mine")
        tag("memory-tab-mine").performClick()
    }
    private fun edit(id:String){
        waitTag("memory-list")
        tag("memory-list").performScrollToNode(hasTestTag("memory-$id"))
        tag("memory-$id").performClick()
        waitTag("memory-edit")
        tag("memory-edit").performClick()
        waitTag("memory-text")
    }
    private fun rotate(orientation:Int,expected:Int){
        ui.activityRule.scenario.onActivity { it.requestedOrientation=orientation }
        ui.waitUntil(20000){ui.activity.resources.configuration.orientation==expected}
        waitTag("memory-text")
    }
    private fun rows()=runBlocking {vm.processing.memories(role)}.associateBy{it.id}
    private fun field(id:String,value:String){tag(id).performScrollTo().performTextReplacement(value)}
    private fun dismiss(){ui.onNodeWithContentDescription("关闭").performClick()}
    private fun save(){tag("memory-save").performClick();ui.waitUntil(15000){ui.onAllNodesWithTag("memory-save").fetchSemanticsNodes().isEmpty()}}

    @Test fun concurrentEditsOfOneRevisionCommitOnlyOnce() {
        init()
        val original = seed("原文","原标签")
        val target = MemoryEditTarget(original)
        val results = runBlocking {
            val start = CompletableDeferred<Unit>()
            val writers = listOf("甲", "乙").map { value ->
                async(Dispatchers.IO) {
                    start.await()
                    runCatching { vm.processing.manualSave(role,target,value,original.category,false,true,original.about,listOf(value)) }
                }
            }
            start.complete(Unit)
            writers.map { it.await() }
        }
        val winner = results.single { it.isSuccess }.getOrThrow()
        val loser = results.single { it.isFailure }.exceptionOrNull() as ProcessingRejected
        assertEquals("MEMORY_EDIT_CONFLICT",loser.code)
        assertEquals(original.version + 1,winner.version)
        assertEquals(listOf(winner.text),winner.tags)
        assertEquals(winner,rows().getValue(original.id))
    }

    @Test fun conflictingSavePreservesDraftAcrossRecreationAndShowsStoredText() {
        init()
        val original=seed("原正文","原标签")
        enter();edit(original.id)
        field("memory-text","保留我的草稿")
        field("memory-tags","草稿标签")
        // The sheet still shows the opened revision when the other writer commits.
        val newer=runBlocking {
            vm.processing.manualSave(role,MemoryEditTarget(original),"另一处保存的正文",original.category,
                false,true,original.about,listOf("新标签"))
        }
        tag("memory-save").assertIsEnabled().performClick()
        val conflict=ui.onNodeWithText("这条记忆已更新。",substring=true)
        ui.waitUntil(15000){ui.onAllNodesWithText("当前保存的正文\n另一处保存的正文").fetchSemanticsNodes().size==1}
        conflict.assertIsDisplayed()
        ui.activityRule.scenario.recreate()
        waitTag("memory-text")
        tag("memory-text").assertTextContains("保留我的草稿")
        tag("memory-tags").assertTextContains("草稿标签")
        tag("memory-save").assertIsNotEnabled()
        conflict.assertIsDisplayed()
        assertEquals(newer,rows().getValue(original.id))
        dismiss()
        tag("memory-edit").performClick()
        field("memory-text","核对后保存")
        save()
        assertEquals(newer.version+1,rows().getValue(original.id).version)
    }

    @Test fun existingDraftRetainsIdentityAcrossRotationAndRecreationAndNeverWritesToAnotherRecord(){
        init()
        val a=seed("记录甲","甲标签")
        val b=seed("记录乙","乙标签")
        enter();edit(a.id)
        field("memory-text","甲修改")
        field("memory-tags","甲新增")
        rotate(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,Configuration.ORIENTATION_LANDSCAPE)
        tag("memory-text").assertTextContains("甲修改")
        // Hold repository reads across recreation to exercise the empty initial snapshot.
        val locked=java.util.concurrent.CountDownLatch(1)
        val release=java.util.concurrent.CountDownLatch(1)
        val worker=kotlin.concurrent.thread {
            AppMutationGate.read { locked.countDown();release.await(15,java.util.concurrent.TimeUnit.SECONDS) }
        }
        try {
            assertTrue(locked.await(5,java.util.concurrent.TimeUnit.SECONDS))
            ui.activityRule.scenario.recreate()
            ui.onNodeWithText("记忆详情").assertExists()
            ui.onNodeWithText("记下一件小事").assertDoesNotExist()
            tag("memory-save").assertDoesNotExist()
            assertTrue("重建检查期间读取仍被阻塞",worker.isAlive)
        } finally {release.countDown();worker.join(20000)}
        waitTag("memory-text")
        tag("memory-tags").assertTextContains("甲新增")
        rotate(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,Configuration.ORIENTATION_PORTRAIT)
        save()
        val first=rows()
        assertEquals("甲修改",first.getValue(a.id).text)
        assertEquals(listOf("甲标签","甲新增"),first.getValue(a.id).tags)
        assertEquals(a.version+1,first.getValue(a.id).version)
        assertEquals(b,first[b.id])
        ui.waitUntil(15000){ui.onAllNodes(hasTestTag("memory-edit") and isEnabled()).fetchSemanticsNodes().size==1}
        tag("memory-edit").performClick()
        waitTag("memory-text")
        field("memory-text","甲放弃")
        field("memory-tags","废草稿")
        dismiss()
        tag("back").performClick()
        edit(b.id)
        tag("memory-text").assertTextContains("记录乙")
        ui.onNodeWithText("乙标签").assertExists()
        ui.onNodeWithText("废草稿").assertDoesNotExist()
        field("memory-text","乙修改")
        field("memory-tags","乙新增")
        save()
        val end=rows()
        assertEquals(first.keys,end.keys)
        assertEquals(first[a.id],end[a.id])
        assertEquals("乙修改",end.getValue(b.id).text)
        assertEquals(listOf("乙标签","乙新增"),end.getValue(b.id).tags)
        assertEquals(b.version+1,end.getValue(b.id).version)
    }

    @Test fun newDraftSurvivesRotationAndRecreationAndClosingStartsAnEmptySession(){
        init();enter()
        val before=rows().keys
        tag("memory-add").performClick()
        field("memory-text","新建草稿")
        field("memory-tags","第一项，末项")
        rotate(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,Configuration.ORIENTATION_LANDSCAPE)
        ui.activityRule.scenario.recreate()
        waitTag("memory-text")
        tag("memory-text").assertTextContains("新建草稿")
        ui.onNodeWithText("第一项").assertExists()
        tag("memory-tags").assertTextContains("末项")
        rotate(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,Configuration.ORIENTATION_PORTRAIT)
        dismiss()
        tag("memory-add").performClick()
        tag("memory-text").assertTextContains("")
        tag("memory-save").assertIsNotEnabled()
        ui.onNodeWithText("第一项").assertDoesNotExist()
        field("memory-text","重新新建")
        save()
        val added=rows().filterKeys{it !in before}.values.single()
        assertEquals("重新新建",added.text)
        assertTrue(added.tags.isEmpty())
    }

    @Test fun switchesAnnounceTheirLabelsAndEachInvalidFieldHasItsOwnMessage(){
        init();enter();tag("memory-add").performClick()
        field("memory-text","检查表单")
        val switch=SemanticsMatcher.expectValue(SemanticsProperties.Role,Role.Switch)
        tag("memory-core").performScrollTo().assert(switch).assertTextContains("核心记忆").assertIsOff().performClick().assertIsOn()
        tag("memory-lock").performScrollTo().assert(switch).assertTextContains("锁定").assertIsOn().performClick().assertIsOff()
        fun rejects(field:String,value:String,message:String){
            field(field,value)
            tag("memory-save").performClick()
            ui.onNodeWithText(message).performScrollTo().assertIsDisplayed()
        }
        rejects("memory-tags",(1..13).joinToString("，",postfix="，"),"主题标签最多 12 项，每项最多 24 个字符。")
        rejects("memory-tags","标".repeat(25),"主题标签最多 12 项，每项最多 24 个字符。")
        field("memory-tags","有效")
        rejects("memory-due","2026-02-30","到期提醒请输入有效日期，格式为 YYYY-MM-DD。")
        field("memory-due","2026-12-31")
        rejects("memory-birthday","02-30","年度生日请输入有效月日，格式为 MM-DD。")
        field("memory-birthday","02-29")
        save()
        val m=rows().values.single{it.text=="检查表单"}
        assertTrue(m.core);assertFalse(m.locked);assertEquals("02-29",m.annualMonthDay)
    }
}
