package app.lianxu.independent

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.ExternalResource
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class MemoryAudit012UiTest {
    private val calls=AtomicInteger()
    private val client=object:TextChatClient{override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult{
        calls.incrementAndGet();val j=JSONObject(request.messages.last().content);assertEquals(1,j.getJSONArray("already_saved_operations").length())
        return TextChatResult.Success(JSONObject().put("batch_id",j.getString("batch_id")).put("character_id",j.getString("character_id")).put("operations",JSONArray()).put("operation_count",1).put("complete",true).put("end_marker",j.getString("batch_id")).toString())
    }}
    private lateinit var source:SourceDialogue
    private lateinit var memoryId:String
    @get:Rule(order=0) val mock=MockChatFixture({client})
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private fun app():AppState{lateinit var v:AppState;ui.activityRule.scenario.onActivity{v=ViewModelProvider(it)[AppState::class.java]};return v}
    private fun shot(name:String){ui.waitForIdle();android.os.SystemClock.sleep(350);val dir=File(context.getExternalFilesDir(null),"evidence-memory-012").apply{mkdirs()};val b=InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot();File(dir,"$name.png").outputStream().use{b.compress(Bitmap.CompressFormat.PNG,100,it)}}
    @Test fun explicitBatchReviewInvalidCandidateAndCoreChoice(){
        ui.waitUntil(15000){app().ready};val v=app();val repo=v.processing
        ui.runOnIdle{v.open("processing-role","audit-ui")}
        ui.onNodeWithTag("memory-maintenance").performClick()
        ui.onNodeWithTag("batch-keep-$memoryId").performScrollTo();shot("01-batch-review-real-app")
        ui.onNodeWithTag("batch-keep-$memoryId").performClick();ui.waitUntil(10000){runBlocking{MemoryBatchRepository(repo).reviews("audit-ui").single().acknowledged}}
        assertEquals(0,calls.get());assertEquals(0L,runBlocking{repo.cursor("audit-ui")});ui.activityRule.scenario.recreate()
        ui.onNodeWithTag("memory-retry").performScrollTo().performClick();ui.waitUntil(10000){runBlocking{repo.memoryStatus("audit-ui").state=="COMMITTED"}}
        assertEquals(1,calls.get())
        ui.onNodeWithTag("manage-goto-core").performScrollTo().performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("core-budget-warning").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("core-budget-warning").performScrollTo();shot("02-core-over-goal-real-app")
        ui.onNodeWithTag("core-demote-$memoryId").performScrollTo().performClick();ui.onNodeWithText("取消",useUnmergedTree=true).performClick();assertTrue(runBlocking{repo.memories("audit-ui").single().core})
        ui.onNodeWithTag("core-demote-$memoryId").performClick();ui.onNodeWithTag("core-demote-confirm").performClick();ui.waitUntil(10000){runBlocking{!repo.memories("audit-ui").single().core}}
        runBlocking{
            val p=StoredMemory("proposal","audit-ui",MemoryCategory.USER_PROFILE,"来源撤回前的旧候选",evidence=listOf(MemoryEvidence(source.source,"user",source.user.text,source.user.text,source.user.created,source.zone)))
            repo.tx{repo.candidate(it,"audit-ui",memoryId,p,"合成旧候选","withdrawn-ui")};val changes=SourceChanges(repo);val impact=changes.preview("audit-ui",source.source.turnId,"user","",true);assertEquals(1,impact.candidates.size);changes.confirm(impact);v.refreshProcessing()
        }
        ui.waitUntil(15000){ui.onAllNodesWithTag("memory-review-shortcut").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("memory-review-shortcut").performClick()
        ui.onNodeWithText("来源对不上").performScrollTo().assertIsDisplayed();ui.onNodeWithTag("candidate-accept-withdrawn-ui").performScrollTo().assertIsNotEnabled();ui.onNodeWithText("查看原话来源").performClick();shot("03-invalid-candidate-real-app")
        val m=runBlocking{repo.memories("audit-ui").single()};assertTrue(m.manual&&m.locked);assertEquals("人工修正：喜欢安静的花园。",m.text);assertEquals(1,calls.get())
    }
}
