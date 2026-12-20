package app.lianxu.independent

import android.app.NotificationManager
import android.graphics.Bitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

class ResearchJourneyTest {
    private val inst=InstrumentationRegistry.getInstrumentation()
    private val gate=CompletableDeferred<Unit>()
    private val entered=CompletableDeferred<Unit>()
    private var fail=false
    private var empty=false
    private var modelOffline=false
    @Volatile private var finalFails=false
    private val reads=java.util.concurrent.atomic.AtomicInteger()
    private val history=CopyOnWriteArrayList<TextChatRequest>()
    private val role="seed-lin"
    private val question="帮我查一下河边书店几点关门"
    private val finding="河边书店周六营业到九点。"
    /** 只有想看清“查询进行中”的用例才把这次读取按住，其余都当场返回。 */
    @Volatile private var holdOpen=false
    private val source=object:ResearchSource {
        override val id="fixture-bookshop"
        override suspend fun read(question:String,observeImage:suspend (WireImage)->String):List<ResearchEvidence>{
            reads.incrementAndGet();entered.complete(Unit)
            if(holdOpen)gate.await()
            if(fail)throw ResearchTransportFailure("连接未建立")
            if(empty)return emptyList()
            return listOf(ResearchEvidence("河边书店 · 营业时间","https://example.invalid/bookshop",finding))
        }
    }
    @get:Rule(order=0) val fixture=MockChatFixture(clientFactory={object:TextChatClient {
        override suspend fun complete(config:ModelConfig,key:String,request:TextChatRequest):TextChatResult {
            syntheticCompanionStage(request)?.let{return it}
            val system=request.messages.first().content
            if(system.startsWith("[research.review]")){
                check(config.id=="helper" && request.messages.size==2 && "晚饭" !in request.messages.last().content)
                return TextChatResult.Success(finding)
            }
            val note=request.researchNote()
            // 同轮查资料：角色直接看到这次查询的真实结果，自己决定怎么开口。
            val outcome=request.messages.lastOrNull{it.role=="tool"}
                ?.content?.let{runCatching{org.json.JSONObject(it)}.getOrNull()}
            if(outcome!=null && outcome.has("queries") && outcome.has("status")){
                return when(outcome.getString("status")){
                    "empty"->TextChatResult.Success("我翻了一遍，还没找到书店的营业时间。")
                    "offline","unavailable"->TextChatResult.Success("我刚才没能连上书店的资料，等会儿再看看。")
                    "stopped"->TextChatResult.Success("好，这次就不查了。")
                    else->{check(config.id=="fixture");TextChatResult.Success(finding)}
                }
            }
            if(note!=null){
                if(ResearchReply.MISS in note){
                    return if(modelOffline) TextChatResult.Failure(ChatFailure.NETWORK) else TextChatResult.Success("我刚才没能连上书店的资料，等会儿再看看。")
                }
                if(ResearchReply.EMPTY in note)return TextChatResult.Success("我翻了一遍，还没找到书店的营业时间。")
                check(config.id=="fixture");if(finalFails)error("合成回复故障");return TextChatResult.Success(finding)
            }
            val input=request.latestUserText()
            if(question in input && request.tools.any{toolNameOf(it)==ResearchRuntime.TOOL})
                return TextChatResult.Success("",listOf(ChatToolCall("dispatch",ResearchRuntime.TOOL,"{\"question\":\"河边书店周六几点关门？\"}")))
            history+=request
            return TextChatResult.Success(if("刚才查到" in input && request.messages.any{finding in it.content})"刚查到九点关门。" else "听到了，"+input.takeLast(16))
        }
    }},wrapFinalReply=false)
    @get:Rule(order=1) val ui=createAndroidComposeRule<LianxuActivity>()
    private lateinit var vm:AppState
    @Before fun prepare(){
        if(android.os.Build.VERSION.SDK_INT>=33)inst.uiAutomation.grantRuntimePermission(inst.targetContext.packageName,android.Manifest.permission.POST_NOTIFICATIONS)
        android.os.ParcelFileDescriptor.AutoCloseInputStream(inst.uiAutomation.executeShellCommand("cmd statusbar collapse")).use{it.readBytes()}
        AppServices.researchSource=source
        val vault=ModelVault(inst.targetContext,fixture.namespace)
        vault.save(vault.list().first().copy(id="helper",name="资料小助手"),"fixture-helper")
        vault.setPurpose(ModelPurpose.RESEARCH,"helper")
        ui.activityRule.scenario.onActivity{vm=ViewModelProvider(it)[AppState::class.java]}
        ui.waitUntil(30000){vm.ready}
        runBlocking {vm.processing.store.setPreference(ReplyDelay.KEY,"0")}
        ui.runOnIdle{vm.open("chat",role)}
    }
    @After fun cleanup(){gate.complete(Unit);AppServices.researchSource=null}
    private fun send(text:String,waitForReply:Boolean=true) {
        ui.waitUntil(10000){vm.isReadingChat(role) && vm.chatInputAvailable && !vm.summaryGuard(role,false).sendBlocked}
        val input=ui.onNodeWithTag("message-input")
        input.performTextReplacement(text)
        input.assertTextContains(text,substring=true)
        val button=ui.onNodeWithTag("send-message")
        ui.waitUntil(10000){runCatching { button.assertIsEnabled() }.isSuccess}
        button.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        if(!waitForReply){
            ui.waitUntil(10000){vm.messages.any{it.friendId==role && it.mine && it.text==text}}
            return
        }
        try {
            ui.waitUntil(35000){ !vm.isReplying(role) && vm.messages.any{it.friendId==role && it.mine && it.text==text} }
        } catch(error:AssertionError) {
            throw AssertionError("role="+vm.activeId+" page="+vm.page+" sending="+vm.isReplying(role)+
                " turns="+vm.turns.map{it.state to it.failure}+" ownMessages="+vm.messages.count{it.friendId==role&&it.mine},error)
        }
        assertEquals(TurnState.COMPLETED,vm.turns.last{it.friendId==role}.state)
    }
    private fun shot(name:String){
        if (name!="02-running") ui.activityRule.scenario.onActivity { activity ->
            val window=activity.window
            androidx.core.view.WindowCompat.getInsetsController(window,window.decorView).hide(androidx.core.view.WindowInsetsCompat.Type.ime())
        }
        ui.waitForIdle();Thread.sleep(360)
        val dir=File(inst.targetContext.getExternalFilesDir(null),"stage2-shots").apply{mkdirs()}
        val bitmap=inst.uiAutomation.takeScreenshot()
        try{File(dir,name+".png").outputStream().use{assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}}finally{bitmap.recycle()}
    }
    @Test fun slowLookupKeepsChatLiveAndAnswersFollowup(){
        ui.runOnIdle{vm.open("models-purposes")}
        ui.onNodeWithTag("purpose-select-research").assertIsDisplayed();shot("01-purpose")
        ui.runOnIdle{vm.open("chat",role)}
        holdOpen=true
        send(question,waitForReply=false)
        ui.waitUntil(12000){entered.isCompleted}
        ui.onNodeWithTag("research-capsule").assertIsDisplayed();shot("02-running")
        ui.onNodeWithTag("research-capsule").performClick()
        ui.onNodeWithTag("research-process").assertIsDisplayed();shot("03-process")
        ui.onNodeWithTag("research-collapse").performClick()
        ui.onNodeWithTag("research-capsule").assertIsDisplayed()
        gate.complete(Unit)
        ui.waitUntil(20000){vm.researchRows.any{it.state=="done" && it.message>0} && vm.messages.any{it.text==finding}}
        val row=vm.researchRows.single{it.role==role}
        assertTrue(row.message==vm.turns.last{it.friendId==role}.assistantMessageId!!)
        val chip=ui.onNodeWithTag("reply-receipt-"+row.message)
        chip.performScrollTo().assertTextContains("河边书店 · 营业时间").assertIsDisplayed();shot("04-receipt")
        chip.performClick()
        ui.onNodeWithTag("research-sources").performScrollTo().assertIsDisplayed();shot("05-sources")
        ui.onNodeWithTag("research-origin").assertDoesNotExist()
        val domain=ui.onNodeWithText("example.invalid ↗")
        domain.assertIsDisplayed()
        ui.onNodeWithTag("receipt-close").performClick()
        ui.onNodeWithTag("receipt-sheet").assertDoesNotExist()
        ui.onNodeWithTag("research-capsule").assertDoesNotExist()
        val manager=inst.targetContext.getSystemService(NotificationManager::class.java)
        assertFalse(manager.activeNotifications.any{it.tag==ChatReplyNotifications.TAG && it.id==row.message.toInt()})
        send("晚饭吃什么好")
        assertTrue(vm.messages.any{!it.mine && it.text.startsWith("听到了")})
        assertEquals(1,vm.researchRows.count{it.role==role})
        send("刚才查到几点？")
        assertTrue(vm.messages.any{!it.mine && it.text=="刚查到九点关门。"})
        assertEquals(1,vm.messages.count{it.text==finding})
    }
    /** 同轮查过一次之后，下一轮追问直接用这一轮留下的材料，不再重新联网检索。 */
    @Test fun followUpReusesThisTurnEvidenceWithoutAnotherLookup() {
        send(question)
        assertEquals(1,reads.get())
        val row=vm.researchRows.single{it.role==role}
        assertTrue(row.message>0)
        assertEquals("done",row.state)
        assertEquals(1,ResearchEvidence.decode(row.evidence).size)
        assertEquals(1,vm.messages.count{it.text==finding})
        send("那周六呢")
        assertEquals("追问不再重新检索同一个话题",1,reads.get())
        assertEquals(1,vm.messages.count{it.text==finding})
    }
    @Test fun readingOldMessagesKeepsPositionUntilUserScrollsToReceipt(){
        runBlocking {
            val ledger=ChatLedger(vm.processing.store)
            repeat(18){i->
                val t=ledger.begin(role,"旧问题 "+i,"fixture")
                ledger.finish(t.id,t.attempt,"旧回复 "+i)
            }
            withContext(Dispatchers.Main){vm.refreshChat()}
        }
        holdOpen=true
        send(question,waitForReply=false);ui.waitUntil(12000){entered.isCompleted}
        val history=ui.onNodeWithTag("chat-history")
        history.performScrollToIndex(0)
        gate.complete(Unit)
        ui.waitUntil(20000){vm.researchRows.any{it.state=="done" && it.message>0}}
        // 旧消息一条不少，新的回答只多一条，同一条回话上挂着来源回执。
        assertEquals(18,vm.messages.count{it.text.startsWith("旧问题 ")})
        assertEquals(1,vm.messages.count{it.text==finding})
        ui.onNodeWithText(finding).assertExists()
        history.performScrollToNode(hasTestTag("reply-receipt-"+vm.researchRows.last().message))
        ui.onNodeWithTag("research-capsule").assertDoesNotExist()
    }
    @Test fun memoriesShareOneChipAndOpenInOneBottomSheet(){
        val repo=vm.processing
        val recalled="周末喜欢在旧书店看书。"
        val written="这周想去河边书店。"
        val message=runBlocking {
            val old=repo.manualSave(role,null,recalled,MemoryCategory.STATE_FACT,false,false,MemoryAbout.USER)
            val saved=repo.manualSave(role,null,written,MemoryCategory.STATE_FACT,false,false,MemoryAbout.USER)
            val ledger=ChatLedger(repo.store)
            val turn=ledger.begin(role,"还记得周末想去哪吗？","fixture")
            val rows=listOf(mapOf<String,Any>("id" to old.id,"source_type" to "companion_memory","content" to MemoryForgetting.text(old,100.0){repo.describe(old)}.take(600)))
            val refs=RecallContentCapture(repo,role).capture(rows,mapOf("status" to "found","results" to rows),listOf(RecallContentOrigin("memory",old.id,old.version,"full")))
            ledger.recordActivity(turn.id,turn.attempt,ChatToolActivity("old",turn.attempt,"回想","success",kind=ChatToolActivity.READ,tool="agent_memory_read",recallRefs=refs))
            ledger.recordActivity(turn.id,turn.attempt,ChatToolActivity("new",turn.attempt,"记下","success",kind=ChatToolActivity.WRITE,tool="agent_memory_update",memoryId=saved.id))
            check(ledger.finish(turn.id,turn.attempt,"记得，我们这周去河边书店。"))
            repo.store.messages().last{it.friendId==role}.id
        }
        ui.runOnUiThread { vm.open("chat",role) }
        runBlocking { withContext(Dispatchers.Main){vm.refreshChat()} }
        val summary=ui.onNodeWithTag("reply-receipt-"+message)
        summary.performScrollTo().assertTextContains("回忆 · 记下（2）").assertIsDisplayed()
        val bubble=ui.onNodeWithTag("message-"+message).fetchSemanticsNode().boundsInRoot
        val chip=summary.fetchSemanticsNode().boundsInRoot
        assertTrue("回执在正文下方并与正文缩进一致：$chip / $bubble",chip.top>bubble.bottom&&chip.left>=bubble.left)
        shot("08-memory-folded")
        summary.performClick()
        ui.onNodeWithText("这条回复的记忆记录").assertIsDisplayed()
        ui.onNodeWithTag("receipt-tab-write").assertIsDisplayed()
        ui.onNodeWithTag("receipt-tab-recall").assertIsDisplayed()
        ui.onNodeWithTag("memory-peek-new").performScrollTo().assertTextContains(written)
        ui.onNodeWithText(recalled,substring=true).assertDoesNotExist()
        shot("09-memory-sheet")
        ui.onNodeWithTag("receipt-tab-recall").performClick()
        ui.onNodeWithText(recalled,substring=true).performScrollTo().assertIsDisplayed()
        ui.onNodeWithTag("memory-peek-new").assertDoesNotExist()
        ui.onNodeWithTag("receipt-close").performClick()
        assertEquals(chip,summary.fetchSemanticsNode().boundsInRoot)
    }
    @Test fun queuedLookupFinishesThroughOrdinaryWorkManager() {
        val store=vm.processing.store
        val vault=ModelVault(inst.targetContext,fixture.namespace,store)
        val id=runBlocking {
            val ledger=ChatLedger(store)
            val turn=ledger.begin(role,"回退到普通后台作业","fixture")
            val stamp=requireNotNull(ModelAccess(vault).researchCredential()).stamp
            val task=ResearchTasks(store).submit(turn,"书店几点关门",source.id,stamp){true}
            ledger.finish(turn.id,1,"我来查")
            ResearchRuntime.recover(store,vault)
            task
        }
        ui.waitUntil(30000){entered.isCompleted}
        gate.complete(Unit)
        ui.waitUntil(30000){vm.researchRows.any{it.id==id && it.state=="done" && it.message>0}}
        val jobs=androidx.work.WorkManager.getInstance(inst.targetContext).getWorkInfosForUniqueWork("research-"+id)
        assertTrue(jobs.get().isNotEmpty())
        assertEquals(1,vm.messages.count{it.text==finding})
    }
    @Test fun cancelFromProcessCardLeavesChatUsable() {
        holdOpen=true
        send(question,waitForReply=false)
        ui.waitUntil(12000){entered.isCompleted}
        ui.onNodeWithTag("research-capsule").performClick()
        ui.onNodeWithText("取消").performClick()
        // 停下以后这一轮照常由角色自己收尾，不留孤儿查询行。
        send("就聊聊今天吧")
        assertTrue(vm.messages.none{it.text==finding})
        assertTrue(vm.researchRows.none{it.state=="working"})
        shot("07-cancelled")
    }
    /** 独立的查资料任务（旧路径与备份恢复仍在用）保留自己的重查入口。 */
    @Test fun failedLegacyLookupKeepsItsDurableRetry(){
        fail=true
        val store=vm.processing.store
        val vault=ModelVault(inst.targetContext,fixture.namespace,store)
        val id=runBlocking {
            val ledger=ChatLedger(store)
            val turn=ledger.begin(role,"回退到普通后台作业","fixture")
            val stamp=requireNotNull(ModelAccess(vault).researchCredential()).stamp
            val task=ResearchTasks(store).submit(turn,"书店几点关门",source.id,stamp){true}
            ledger.finish(turn.id,1,"我来查")
            ResearchRuntime.recover(store,vault)
            task
        }
        ui.waitUntil(30000){vm.researchRows.any{it.id==id && it.message>0}}
        val row=vm.researchRows.single{it.id==id}
        assertTrue("失败的查询仍留一条自己的消息",row.message>0)
        assertNotEquals("done",row.state)
        ui.onNodeWithTag("research-retry").performScrollTo().assertIsDisplayed().assertHasClickAction()
        shot("06-retry")
    }
    @Test fun noResultsUsesRoleVoiceOnly(){
        empty=true;send(question)
        ui.waitUntil(20000){vm.messages.any{!it.mine && it.text=="我翻了一遍，还没找到书店的营业时间。"}}
        ui.onNodeWithText("我翻了一遍，还没找到书店的营业时间。").assertIsDisplayed()
        ui.onNodeWithTag("research-retry").assertDoesNotExist()
        // 无源不挂完成行：空结果直接丢弃同轮行，不留无源回执。
        assertTrue("空结果不留完成行",vm.researchRows.none{it.state=="done" && it.message>0})
        shot("empty-natural")
    }
    @Test fun bothOfflineLeavesOnlyTheRoleVoiceAndNextTurnKnowsWhatHappened(){
        fail=true;send(question)
        ui.waitUntil(20000){vm.messages.any{!it.mine && it.text=="我刚才没能连上书店的资料，等会儿再看看。"}}
        ui.onNodeWithText("我刚才没能连上书店的资料，等会儿再看看。").assertIsDisplayed()
        assertTrue("断网没有留下假资料行",vm.researchRows.none{it.state=="done" && it.message>0})
        shot("both-offline")
        val before=history.size
        send("刚才怎么没查成")
        ui.waitUntil(14000){history.size>before}
        val carried=history.last().messages.any{it.content.contains("我刚才没能连上书店的资料")}
        assertTrue("下一轮仍记得上一轮没查成",carried)
    }
    /** 同轮查询不再单独投递：换角色查看、退到后台都不会多出胶囊或通知。 */
    @Test fun switchingRolesAndGoingBackgroundLeavesNoExtraCapsuleOrNotice(){
        send(question)
        ui.onNodeWithTag("research-capsule").assertDoesNotExist()
        val manager=inst.targetContext.getSystemService(NotificationManager::class.java)
        assertFalse("同轮回复不该再单独发查资料通知",
            manager.activeNotifications.any{it.tag==ChatReplyNotifications.TAG && it.id==vm.researchRows.last().message.toInt()})
        ui.runOnIdle{vm.open("chat","seed-an")}
        ui.onNodeWithTag("research-capsule").assertDoesNotExist()
        ui.runOnIdle{vm.open("chat",role)}
        ui.onNodeWithText(finding).assertExists()
    }
}
