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
    private val source=object:ResearchSource {
        override val id="fixture-bookshop"
        override suspend fun read(question:String,observeImage:suspend (WireImage)->String):List<ResearchEvidence>{
            reads.incrementAndGet();entered.complete(Unit);gate.await()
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
            if(system.startsWith("[research.unavailable]")){
                return if(modelOffline) TextChatResult.Failure(ChatFailure.NETWORK) else TextChatResult.Success("我刚才没能连上书店的资料，等会儿再看看。")
            }
            if(system.startsWith("[research.reply]")){
                if(empty)return TextChatResult.Success("我翻了一遍，还没找到书店的营业时间。")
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
    private fun send(text:String) {
        ui.waitUntil(10000){vm.isReadingChat(role) && vm.chatInputAvailable && !vm.summaryGuard(role,false).sendBlocked}
        val input=ui.onNodeWithTag("message-input")
        input.performTextReplacement(text)
        input.assertTextContains(text,substring=true)
        val button=ui.onNodeWithTag("send-message")
        ui.waitUntil(10000){runCatching { button.assertIsEnabled() }.isSuccess}
        button.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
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
        send(question)
        ui.waitUntil(12000){entered.isCompleted}
        ui.onNodeWithTag("research-capsule").assertIsDisplayed();shot("02-running")
        ui.onNodeWithTag("research-capsule").performClick()
        ui.onNodeWithTag("research-process").assertIsDisplayed();shot("03-process")
        ui.onNodeWithTag("research-capsule").performClick()
        send("晚饭吃什么好");send("那我们吃番茄炒蛋")
        assertEquals(1,vm.researchRows.count{it.role==role})
        gate.complete(Unit)
        ui.waitUntil(20000){vm.researchRows.any{it.state=="done" && it.message>0} && vm.messages.any{it.text==finding}}
        val row=vm.researchRows.single{it.role==role}
        assertTrue(row.message>vm.turns.last{it.friendId==role}.assistantMessageId!!)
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
        val remembered="周末会去河边书店。"
        runBlocking {
            val saved=vm.processing.manualSave(role,null,remembered,MemoryCategory.STATE_FACT,false,false,MemoryAbout.USER)
            vm.processing.tx { db ->
                db.execSQL("INSERT INTO memory_batches(id,friend_id,json,state) VALUES(?,?,'{}','COMMITTED')",arrayOf("web-summary",role))
                db.execSQL("""INSERT INTO memory_operations(batch_id,op_key,json,digest,result_id,result_version,saved)
                    VALUES('web-summary','add','{"op":"ADD"}','synthetic',?,?,1)""",arrayOf<Any>(saved.id,saved.version))
                ChatMemoryPills.record(db,role,"web-summary",1)
            }
            withContext(Dispatchers.Main){vm.refreshChat()}
        }
        chip.assertTextContains("记下 · 来源（2）")
        chip.performClick()
        ui.onNodeWithText(remembered).assertIsDisplayed()
        ui.onNodeWithText("example.invalid ↗").assertIsDisplayed()
        shot("06-mixed-receipt-sheet")
        ui.onNodeWithTag("receipt-close").performClick()
        send("刚才查到几点？")
        assertTrue(vm.messages.any{!it.mine && it.text=="刚查到九点关门。"})
        assertEquals(1,vm.messages.count{it.text==finding})
    }
    @Test fun lastStepRetryReusesEvidenceWithoutAnotherLookup() {
        finalFails=true;send(question);gate.complete(Unit)
        ui.waitUntil(20000){vm.researchRows.any{it.state=="failed" && it.message>0}}
        assertEquals(3,vm.researchRows.last().steps)
        assertEquals(1,ResearchEvidence.decode(vm.researchRows.last().evidence).size)
        finalFails=false;ui.onNodeWithTag("research-retry").performScrollTo().performClick()
        ui.waitUntil(20000){vm.researchRows.any{it.state=="done" && it.message>0}}
        assertEquals(1,reads.get());assertEquals(4,vm.researchRows.last().steps)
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
        send(question);ui.waitUntil(12000){entered.isCompleted}
        val history=ui.onNodeWithTag("chat-history")
        val oldest=ui.onNodeWithTag("bubble-"+vm.messages.first{it.text=="旧问题 0"}.id+"-0",useUnmergedTree=true)
        history.performScrollToIndex(0)
        oldest.assertIsDisplayed()
        gate.complete(Unit)
        ui.waitUntil(20000){vm.researchRows.any{it.state=="done" && it.message>0}}
        oldest.assertIsDisplayed()
        ui.onNodeWithText("查好了",substring=true).assertExists()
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
        assertEquals(bubble.left,chip.left,1.5f);assertTrue(chip.top>bubble.bottom)
        shot("08-memory-folded")
        summary.performClick()
        ui.onNodeWithText("这条回复的记忆记录").assertIsDisplayed()
        ui.onNodeWithText(recalled,substring=true).assertIsDisplayed()
        ui.onNodeWithTag("memory-peek-new").performScrollTo().assertTextContains(written)
        shot("09-memory-sheet")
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
        send(question)
        ui.waitUntil(12000){entered.isCompleted}
        ui.onNodeWithTag("research-capsule").performClick()
        ui.onNodeWithText("取消这次查询").performClick()
        ui.waitUntil(20000){vm.researchRows.any{it.state=="cancelled" && it.message>0}}
        ui.onNodeWithTag("research-notice-cancelled").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("已取消这次查询").assertExists()
        shot("07-cancelled")
        gate.complete(Unit)
        send("就聊聊今天吧")
        assertTrue(vm.messages.none{it.text==finding})
        assertEquals(1,vm.researchRows.count{it.message>0})
    }
    @Test fun failedReceiptHasDurableRetry(){
        fail=true;send(question);gate.complete(Unit)
        ui.waitUntil(30000){vm.researchRows.any{it.state=="tool_offline" && it.message>0}}
        assertEquals(6,reads.get())
        ui.onNodeWithText("我刚才没能连上书店的资料，等会儿再看看。").assertIsDisplayed()
        val retry=ui.onNodeWithTag("research-retry").performScrollTo().assertIsDisplayed().assertHasClickAction()
        retry.assertHeightIsAtLeast(48.dp)
        fun labelStyle(text:String,substring:Boolean=false): androidx.compose.ui.text.TextStyle {
            val layouts=mutableListOf<TextLayoutResult>()
            ui.onNodeWithText(text,substring=substring,useUnmergedTree=true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult){it(layouts)}
            return layouts.single().layoutInput.style
        }
        val action=labelStyle("重新查")
        assertTrue((action.fontWeight ?: FontWeight.Normal)>=FontWeight.Medium)
        val actionLuminance=action.color.luminance()+.05f
        val messageLuminance=labelStyle("工具暂时连不上",substring=true).color.luminance()+.05f
        assertTrue("重查链接应与灰色提示清楚区分",maxOf(actionLuminance,messageLuminance)/minOf(actionLuminance,messageLuminance)>1.4f)
        shot("06-retry")
        send("刚才为什么没查成")
        ui.waitUntil(14000){history.any{r->r.messages.any{"因工具或网络连不上而未完成" in it.content}}}
        ui.onNodeWithTag("research-capsule").assertDoesNotExist()
        ui.onNodeWithText("重新查").assertIsDisplayed()
        fail=false;retry.performClick()
        ui.waitUntil(20000){vm.researchRows.any{it.state=="done" && it.message>0}}
        assertEquals(1,vm.messages.count{it.text==finding})
        assertEquals(4,vm.researchRows.last().steps)
    }
    @Test fun noResultsUsesRoleVoiceOnly(){
        empty=true;send(question);gate.complete(Unit)
        ui.waitUntil(20000){vm.researchRows.any{it.state=="done" && it.message>0}}
        ui.onNodeWithText("我翻了一遍，还没找到书店的营业时间。").assertIsDisplayed()
        ui.onNodeWithTag("research-retry").assertDoesNotExist()
        shot("empty-natural")
    }
    @Test fun bothOfflineLeavesOnlyNoticeAndNextTurnKnowsWhatHappened(){
        fail=true;modelOffline=true;send(question);gate.complete(Unit)
        ui.waitUntil(30000){vm.researchRows.any{it.state=="offline" && it.message>0}}
        assertEquals(6,reads.get())
        ui.onNodeWithText(ResearchRetry.OFFLINE,substring=true).assertIsDisplayed()
        ui.onNodeWithText("我刚才没能连上书店的资料，等会儿再看看。").assertDoesNotExist()
        shot("both-offline")
        send("刚才怎么没查成")
        ui.waitUntil(14000){history.any{r->r.messages.any{"因工具或网络连不上而未完成" in it.content}}}
    }
    @Test fun differentRoleAndBackgroundNotificationOpenOriginalMessage(){
        send(question);ui.waitUntil(12000){entered.isCompleted}
        ui.runOnIdle{vm.open("chat","seed-an")}
        ui.onNodeWithTag("research-capsule").assertDoesNotExist()
        android.os.ParcelFileDescriptor.AutoCloseInputStream(inst.uiAutomation.executeShellCommand("input keyevent KEYCODE_HOME")).use{it.readBytes()}
        ui.waitUntil(10000){vm.chatHostLifecycle?.currentState?.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)==false}
        gate.complete(Unit)
        val manager=inst.targetContext.getSystemService(NotificationManager::class.java)
        fun resultNotice()=manager.activeNotifications.firstOrNull{it.tag==ChatReplyNotifications.TAG &&
            it.notification.extras.getString(CompanionNotifications.ROLE)==role &&
            it.notification.extras.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString()==finding}
        ui.waitUntil(30000){resultNotice()!=null}
        val note=requireNotNull(resultNotice())
        assertEquals(finding,note.notification.extras.getCharSequence(android.app.Notification.EXTRA_TEXT))
        val msg=note.id.toLong()
        assertTrue(note.id>0)
        fun shell(command:String){
            android.os.ParcelFileDescriptor.AutoCloseInputStream(inst.uiAutomation.executeShellCommand(command)).use { it.readBytes() }
        }
        val automation=inst.uiAutomation
        val info=automation.serviceInfo
        val flags=info.flags
        try {
        info.flags=flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        automation.serviceInfo=info
        shell("cmd statusbar expand-notifications")
        var bounds:android.graphics.Rect?=null
        fun visible(node:android.view.accessibility.AccessibilityNodeInfo):android.graphics.Rect? {
            if(node.isVisibleToUser && node.text?.contains(finding)==true) {
                return android.graphics.Rect().also{node.getBoundsInScreen(it)}
            }
            for(index in 0 until node.childCount) node.getChild(index)?.let{visible(it)}?.let{return it}
            return null
        }
        repeat(80){
            if(bounds==null){
                val roots=listOfNotNull(automation.rootInActiveWindow)+automation.windows.mapNotNull{it.root}
                bounds=roots.filter{it.packageName=="com.android.systemui"}.firstNotNullOfOrNull(::visible)
                if(bounds==null)Thread.sleep(150)
            }
        }
        if(bounds==null) {
            val screen=automation.takeScreenshot()
            try { File(inst.targetContext.getExternalFilesDir(null),"notification-diagnostic.png").outputStream().use{screen.compress(Bitmap.CompressFormat.PNG,100,it)} }
            finally { screen.recycle() }
        }
        val target=requireNotNull(bounds){"通知栏未显示查询结果"}
        shell("input tap "+target.centerX()+" "+target.centerY())
        ui.waitUntil(25000){vm.isReadingChat(role) && vm.messages.any{it.id==msg && it.text==finding}}
        ui.onNodeWithText(finding).assertExists()
        } finally {
            info.flags=flags
            automation.serviceInfo=info
            shell("cmd statusbar collapse")
        }
    }
}
