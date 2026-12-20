package app.lianxu.independent

import androidx.compose.ui.test.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*

class RelationshipUiAndroidTest {
    @get:Rule(order=0) val fixture=MockChatFixture({object:TextChatClient{override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult=error("No network")}})
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()
    private lateinit var vm:AppState
    @Test fun legacyArchiveCanBeReadAndHiddenWithoutAlteringScores(){
        seed()
        val before=runBlocking{
            vm.processing.tx{db->
                InnerEvents.markLegacy(db,"seed-lin")
                val saved=requireNotNull(RelationFeeling.read(db,"seed-lin"))
                RelationFeeling.write(db,"seed-lin",saved.copy(attributionIncomplete=true))
            }
            requireNotNull(vm.companion.legacyInner("seed-lin")).state
        }
        ui.runOnIdle{vm.open("role-relationship","seed-lin")}
        await("此刻")
        ui.onNodeWithTag("mood-menu").performClick()
        ui.onNodeWithText("查看过往旧记录").performClick()
        await(RelationshipPrompt.UNVERIFIED_STATUS)
        ui.onNodeWithText("隐藏旧档").performClick()
        ui.waitUntil(5000){runBlocking{vm.companion.legacyInner("seed-lin")==null}}
        ui.onNodeWithTag("mood-menu").performClick()
        ui.onNodeWithText("查看过往旧记录").assertDoesNotExist()
        assertEquals(before,runBlocking{vm.companion.legacyInner("seed-lin",true)!!.state})
    }
    private fun shot(name:String){
        ui.waitForIdle();android.os.SystemClock.sleep(700)
        val i=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        val dir=java.io.File(i.targetContext.getExternalFilesDir(null),"evidence-ui1").apply{mkdirs()}
        val bitmap=i.uiAutomation.takeScreenshot()
        java.io.File(dir,"$name.png").outputStream().use{bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}
        bitmap.recycle()
    }
    private fun seed(){
        ui.activityRule.scenario.onActivity{vm=ViewModelProvider(it)[AppState::class.java]}
        ui.waitUntil(15000){vm.ready}
        runBlocking{
            val core=vm.companion;val ledger=ChatLedger(vm.processing.store)
            val turn=ledger.begin("seed-lin","合成失约原话","synthetic");val ref=core.sourceFor(turn);val snapshot=core.snapshot("seed-lin");val now=System.currentTimeMillis()
            val p=ExperienceProposal(relationInput=RelationInput(ref,now,now/RelationshipProjector.DAY,"关于关系",v=.9),relationAttempted=true,timingReferenceAt=now,parameterProposal=RelationParameterProposal(ref,mapOf("tone" to "温柔简洁"),"说得温柔简洁些",now))
            assertTrue(core.accept(turn,p,snapshot){true});assertTrue(ledger.finish(turn.id,1,"合成回复"))
            ProcessingRepository(vm.processing.store).tx{core.finish(it,turn,snapshot,p)}
            vm.refreshProcessing()
        }
    }
    private fun await(text:String){ui.waitUntil(10000){ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()}}
    @Test fun confirmReenterAndUndoOnlyOnce(){
        seed();val old=runBlocking{vm.companion.relationship("seed-lin").parameters}
        ui.runOnIdle{vm.open("chat","seed-lin")};await("就这样");shot("card-pending");ui.onNodeWithText("就这样").performScrollTo().assertIsDisplayed().performClick();await("✓ 已改，从现在起生效 ·")
        runBlocking{assertEquals(old.copy(tone="温柔简洁"),vm.companion.relationship("seed-lin").parameters)}
        ui.runOnIdle{vm.open("detail","seed-lin")};ui.waitForIdle();ui.runOnIdle{vm.open("chat","seed-lin")};await("✓ 已改，从现在起生效 ·")
        shot("card-confirmed");ui.onNodeWithText("撤销").performScrollTo().assertIsDisplayed().performClick();await("已撤销")
        runBlocking{
            val receipt=vm.companion.relationshipParameterReceipts("seed-lin").single();assertTrue(receipt.undone)
            val history=vm.companion.relationshipChangeHistory("seed-lin");assertEquals(2,history.size);assertEquals(history.first().new,history.last().old);assertEquals(old,history.last().new)
            vm.companion.changeRelationshipParameters("seed-lin",old,"合成",receipt.source)
            assertEquals(history,vm.companion.relationshipChangeHistory("seed-lin"))
        }
    }
    @Test fun rejectLeavesParametersUnchanged(){seed();val old=runBlocking{vm.companion.relationship("seed-lin").parameters};ui.runOnIdle{vm.open("chat","seed-lin")};await("不用改");ui.onNodeWithText("不用改").performScrollTo().assertIsDisplayed().performClick();ui.waitUntil(10000){ui.onAllNodesWithText("不用改").fetchSemanticsNodes().isEmpty()};runBlocking{assertEquals(old,vm.companion.relationship("seed-lin").parameters);assertTrue(vm.companion.relationshipParameterReceipts("seed-lin").isEmpty())}}
}
