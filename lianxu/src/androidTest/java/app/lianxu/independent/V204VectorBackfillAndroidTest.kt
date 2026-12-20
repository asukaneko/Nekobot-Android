package app.lianxu.independent

import android.view.KeyEvent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.concurrent.CopyOnWriteArrayList

/** v2.0.4 vector status, manual backfill lifecycle/cancellation, metered confirmation and return navigation. */
class V204VectorBackfillAndroidTest {
    @get:Rule(order=0) val fixture=MockChatFixture()
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private val role="seed-lin"
    private lateinit var vm:AppState
    private val embedding=ModelConfig("v204-embed","合成向量","qianfan","https://qianfan.baidubce.com/v2","embedding-v1",64000,2048,embedding=true)

    private fun app():AppState{
        lateinit var value:AppState
        ui.activityRule.scenario.onActivity{value=ViewModelProvider(it)[AppState::class.java]}
        vm=value
        ui.waitUntil(20_000){vm.ready}
        return vm
    }
    private fun configure(config:ModelConfig=embedding){
        val vault=ModelVault(context,fixture.namespace)
        vault.save(config,"synthetic-only");vault.setPurpose(ModelPurpose.EMBEDDING,config.id)
    }
    private fun seedMemories(rows:List<StoredMemory>)=runBlocking{
        vm.processing.tx{db->rows.forEach{vm.processing.saveMemory(db,it)}}
        vm.refreshProcessing()
    }
    private fun cacheVectors(rows:List<StoredMemory>)=runBlocking{
        val credential=requireNotNull(vm.modelAccess.credential(ModelPurpose.EMBEDDING))
        val index=MemoryVectorIndex(vm.processing,vm.modelAccess)
        vm.processing.tx{db->rows.forEach{m->MemoryVectorStore.put(db,role,m.id,credential.stamp,index.fingerprint(m),doubleArrayOf(1.0,0.0))}}
    }
    private fun openMaintenance(){
        ui.runOnIdle{vm.openMaintenance(role)}
        waitTag("memory-manage")
    }
    private fun waitTag(tag:String,timeout:Long=10_000)=ui.waitUntil(timeout){
        runCatching{ui.onNodeWithTag(tag).assertExists();true}.getOrDefault(false)
    }
    private val state get()=vm.vectorBackfillStates.value[role]

    private class BlockingEmbeddings:MemoryEmbeddingClient {
        val requests=CopyOnWriteArrayList<List<String>>()
        @Volatile var block=true
        @Volatile var started=CompletableDeferred<Unit>()
        @Volatile var stopped=CompletableDeferred<Unit>()
        fun arm(){block=true;started=CompletableDeferred();stopped=CompletableDeferred()}
        override suspend fun embed(credential:ModelCredential,texts:List<String>,timeout:Int):List<DoubleArray>{
            requests+=texts
            if(block){
                started.complete(Unit)
                try{awaitCancellation()}finally{stopped.complete(Unit)}
            }
            return texts.map{doubleArrayOf(1.0,0.0)}
        }
    }
    private class ImmediateEmbeddings:MemoryEmbeddingClient {
        val requests=CopyOnWriteArrayList<List<String>>()
        override suspend fun embed(credential:ModelCredential,texts:List<String>,timeout:Int):List<DoubleArray>{requests+=texts;return texts.map{doubleArrayOf(1.0,0.0)}}
    }

    @Test fun unconfiguredVectorEntryJumpsToEmbeddingTabAndReturnsThroughManageToSource(){
        app();seedMemories(listOf(StoredMemory("v204-u1",role,MemoryCategory.STATE_FACT,"未配置向量时的一条记忆",manual=true,about=MemoryAbout.USER)))
        openMaintenance()
        waitTag("memory-vector-entry")
        ui.waitUntil(5000){state!=null&&!state!!.configured}
        ui.onNodeWithTag("memory-vector-entry").assert(hasText("未配置 ›",substring=true)).performClick()
        waitTag("memory-vector-page")
        ui.onNodeWithTag("vector-goto-config").assertIsDisplayed().performClick()
        ui.waitUntil(5000){vm.page=="models"}
        assertTrue(vm.modelsVectorReturnPending)
        waitTag("config-tab-embedding")
        ui.onNodeWithTag("config-tab-embedding").assertIsSelected()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        ui.waitForIdle()
        ui.waitUntil(5000){vm.page=="processing-role"&&vm.activeId==role}
        waitTag("memory-vector-page")
        ui.onNodeWithText("向量建档",substring=true).assertExists()
        ui.onNodeWithTag("back").performClick()
        waitTag("memory-manage")
        ui.onNodeWithTag("back").performClick()
        ui.waitUntil(8000){vm.page=="chat"&&vm.activeId==role}
        waitTag("message-input")
    }

    @Test fun configuredEntryShowsOversizedDenominatorAndBackfillCompletesToGreenState(){
        app();configure()
        val normal=(0 until 4).map{i->StoredMemory("v204-c$i",role,MemoryCategory.STATE_FACT,"可建档记忆 $i",manual=true,about=MemoryAbout.USER)}
        val oversized=StoredMemory("v204-over",role,MemoryCategory.STATE_FACT,"长".repeat(1100),manual=true,about=MemoryAbout.USER)
        seedMemories(normal+oversized)
        cacheVectors(normal.take(2))
        val fake=ImmediateEmbeddings();ui.runOnIdle{vm.vectorEmbeddingClient=fake;vm.vectorNetworkMetered={false}}
        openMaintenance()
        ui.waitUntil(5000){state?.let{it.configured&&it.indexed==2&&it.indexable==4&&it.oversized==1}==true}
        ui.onNodeWithTag("memory-vector-entry").assert(hasText("2 / 4 ›",substring=true)).performClick()
        waitTag("memory-vector-page")
        ui.onNodeWithText("2 / 4 条").assertIsDisplayed()
        ui.onNodeWithText("合成向量").assertIsDisplayed()
        ui.onNodeWithTag("vector-oversized-note").assert(hasText("另有 1 条内容过长已自动跳过，不计入总数"))
        ui.onNodeWithTag("vector-backfill-start").assert(hasText("开始补建剩余 2 条",substring=true)).performClick()
        ui.waitUntil(8000){state?.let{it.indexed==4&&!it.running&&it.addedThisRun==2}==true}
        waitTag("vector-complete-state")
        assertTrue(fake.requests.isNotEmpty())
        assertEquals(4,MemoryVectorStore.fingerprints(vm.processing.store.readableDatabase,role,runBlocking{vm.modelAccess.credential(ModelPurpose.EMBEDDING)!!.stamp}).size)
    }

    @Test fun meteredNetworkAsksFirstAndNonMeteredStartsImmediatelyWithImmediateStop(){
        app();configure()
        seedMemories((0 until 3).map{i->StoredMemory("v204-m$i",role,MemoryCategory.STATE_FACT,"移动网络补建 $i",manual=true,about=MemoryAbout.USER)})
        val fake=BlockingEmbeddings();ui.runOnIdle{vm.vectorEmbeddingClient=fake;vm.vectorNetworkMetered={true}}
        openMaintenance()
        waitTag("memory-vector-entry")
        ui.onNodeWithTag("memory-vector-entry").performClick()
        waitTag("vector-backfill-start")
        ui.onNodeWithTag("vector-backfill-start").performClick()
        waitTag("vector-metered-confirm")
        assertTrue(fake.requests.isEmpty())
        ui.onNodeWithTag("vector-metered-confirm").performClick()
        runBlocking{withTimeout(3000){fake.started.await()}}
        ui.waitUntil(5000){state?.running==true&&fake.requests.size==1}
        ui.onNodeWithTag("vector-backfill-stop").assertIsDisplayed().performClick()
        runBlocking{withTimeout(3000){fake.stopped.await()}}
        ui.waitUntil(5000){state?.running==false&&state?.error.isNullOrEmpty()}

        fake.arm();ui.runOnIdle{vm.vectorNetworkMetered={false}}
        waitTag("vector-backfill-start")
        ui.onNodeWithTag("vector-backfill-start").performClick()
        runBlocking{withTimeout(3000){fake.started.await()}}
        ui.waitUntil(5000){state?.running==true&&fake.requests.size==2}
        assertTrue(ui.onAllNodesWithTag("vector-metered-confirm").fetchSemanticsNodes().isEmpty())
        ui.onNodeWithTag("vector-backfill-stop").performClick()
        runBlocking{withTimeout(3000){fake.stopped.await()}}
        ui.waitUntil(5000){state?.running==false}
    }

    @Test fun embeddingModelSwitchAndEditCancelInFlightBackfill(){
        app();configure()
        val second=embedding.copy(id="v204-embed-2",name="合成向量二")
        val vault=ModelVault(context,fixture.namespace);vault.save(second,"synthetic-only")
        seedMemories((0 until 3).map{i->StoredMemory("v204-s$i",role,MemoryCategory.STATE_FACT,"切换模型取消 $i",manual=true,about=MemoryAbout.USER)})
        val fake=BlockingEmbeddings();ui.runOnIdle{vm.vectorEmbeddingClient=fake;vm.vectorNetworkMetered={false}}
        ui.runOnIdle{vm.startVectorBackfill(role)}
        runBlocking{withTimeout(3000){fake.started.await()}}
        ui.waitUntil(5000){state?.running==true}
        ui.runOnIdle{vault.setPurpose(ModelPurpose.EMBEDDING,second.id)}
        runBlocking{withTimeout(3000){fake.stopped.await()}}
        ui.waitUntil(5000){state?.running==false&&state?.error?.contains("向量模型配置已变更")==true}
        assertEquals(1,fake.requests.size)

        fake.arm()
        ui.runOnIdle{vm.startVectorBackfill(role)}
        runBlocking{withTimeout(3000){fake.started.await()}}
        ui.waitUntil(5000){state?.running==true}
        ui.runOnIdle{vault.save(second.copy(name="合成向量已编辑"),"synthetic-only")}
        runBlocking{withTimeout(3000){fake.stopped.await()}}
        ui.waitUntil(5000){state?.running==false}
        assertEquals(2,fake.requests.size)
    }

    @Test fun roleDeletionCancelsInFlightBackfillAndRemovesItsState(){
        app();configure()
        seedMemories((0 until 3).map{i->StoredMemory("v204-d$i",role,MemoryCategory.STATE_FACT,"删除角色取消 $i",manual=true,about=MemoryAbout.USER)})
        val fake=BlockingEmbeddings();ui.runOnIdle{vm.vectorEmbeddingClient=fake;vm.vectorNetworkMetered={false}}
        ui.runOnIdle{vm.startVectorBackfill(role)}
        runBlocking{withTimeout(3000){fake.started.await()}}
        ui.waitUntil(5000){state?.running==true}
        runBlocking{vm.deleteRole(vm.previewRoleDeletion(role),true)}
        runBlocking{withTimeout(3000){fake.stopped.await()}}
        ui.waitUntil(5000){vm.vectorBackfillStates.value[role]==null}
        assertEquals(1,fake.requests.size)
        assertTrue(runBlocking{vm.processing.store.friends().none{it.id==role}})
    }

    @Test fun replaceRestoreCancelsInFlightBackfill(){
        app();configure()
        seedMemories((0 until 3).map{i->StoredMemory("v204-r$i",role,MemoryCategory.STATE_FACT,"备份覆盖取消 $i",manual=true,about=MemoryAbout.USER)})
        val pack=runBlocking{
            vm.exportBackup(role,false).use{exported->
                val out=ByteArrayOutputStream();BackupArchive.write(exported.root,exported.files,out)
                BackupArchive.read(out.toByteArray().inputStream())
            }
        }
        try{
            val plan=runBlocking{vm.backup.preview(pack,"REPLACE",role)}
            val fake=BlockingEmbeddings();ui.runOnIdle{vm.vectorEmbeddingClient=fake;vm.vectorNetworkMetered={false}}
            ui.runOnIdle{vm.startVectorBackfill(role)}
            runBlocking{withTimeout(3000){fake.started.await()}}
            ui.waitUntil(5000){state?.running==true}
            runBlocking{vm.importBackup(plan,true,ChatAttemptLease())}
            runBlocking{withTimeout(3000){fake.stopped.await()}}
            ui.waitUntil(5000){state?.running==false}
            assertEquals(1,fake.requests.size)
            assertTrue(state?.error?.contains("备份已恢复")==true)
        }finally{pack.close()}
    }
}
