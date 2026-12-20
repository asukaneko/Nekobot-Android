package app.lianxu.independent

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Notification
import android.app.NotificationManager
import android.os.ParcelFileDescriptor
import android.view.accessibility.AccessibilityNodeInfo
import android.graphics.Rect
import android.util.Log
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.*
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test

class ChatReplyNotificationTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val role = "seed-lin"
    private val reply = "本地测试的完整回复"
    private val received = CompletableDeferred<Unit>()
    private val result = CompletableDeferred<TextChatResult>()

    @get:Rule val fixture = MockChatFixture(clientFactory = { object : TextChatClient {
        override suspend fun complete(config: ModelConfig, key: String, request: TextChatRequest): TextChatResult {
            received.complete(Unit)
            val answer = result.await()
            if (answer is TextChatResult.Failure) return answer
            return syntheticCompanionStage(request) ?: syntheticFinalReply(request, answer)
        }
    } })

    @org.junit.Before fun allowNotificationsInTestPackage() {
        check(app.packageName == "app.lianxu.independent.test")
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            inst.uiAutomation.grantRuntimePermission(app.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    @Test fun channelMigrationKeepsTheHostChannel() {
        val host = "companion_messages"
        val legacy = "lianxu_companion_messages"
        for (id in listOf(host, legacy)) {
            manager.createNotificationChannel(android.app.NotificationChannel(id, id, NotificationManager.IMPORTANCE_LOW))
        }
        MessageNotifications.ensureChannel(manager)
        assertNotNull(manager.getNotificationChannel(host))
        assertNull(manager.getNotificationChannel(legacy))
        assertEquals(NotificationManager.IMPORTANCE_HIGH,
            manager.getNotificationChannel("lianxu_companion_messages_v2").importance)
    }

    private fun replies() = manager.activeNotifications.filter { MessageNotifications.isChild(it.tag,ChatReplyNotifications.TAG) }
    private fun summaries() = manager.activeNotifications.filter {
        it.notification.group=="lianxu-role-$role" && it.notification.flags and Notification.FLAG_GROUP_SUMMARY!=0
    }
    private fun waiting() = manager.activeNotifications.filter { it.notification.channelId == ChatRequestService.CHANNEL_ID }
    private suspend fun until(condition: () -> Boolean) = withTimeout(45_000) {
        while (!condition()) delay(100)
    }

    private fun chat(sticker:Boolean=false,test: suspend (ActivityScenario<LianxuActivity>, AppState) -> Unit) {
        ActivityScenario.launch(LianxuActivity::class.java).use { scenario ->
            lateinit var vm: AppState
            scenario.onActivity { vm = ViewModelProvider(it)[AppState::class.java] }
            runBlocking {
                try {
                    withContext(Dispatchers.Main) {
                        until { vm.ready }
                        vm.open("chat", role)
                        assertTrue(vm.isReadingChat(role))
                        if(sticker) withContext(Dispatchers.IO) {
                            val store=vm.processing.store
                            Stickers.add(store,StickerFixtures.gif.inputStream())
                            Stickers.update(store.writableDatabase,Stickers.list(store.readableDatabase).single(),"挥手")
                        }
                        assertTrue(vm.send(if(sticker)"发个挥手表情包" else "合成测试输入"))
                    }
                    withTimeout(45_000) { received.await() }
                    if (manager.areNotificationsEnabled()) until { waiting().isNotEmpty() }
                    test(scenario, vm)
                } finally {
                    result.complete(TextChatResult.Failure(ChatFailure.NETWORK))
                    ChatReplyNotifications.cancelForRole(app,role)
                }
            }
        }
    }

    private suspend fun settled(vm: AppState, state: TurnState, expectedText:String=reply) = withContext(Dispatchers.Main) {
        val finished = withTimeoutOrNull(45_000) {
            while (vm.turns.singleOrNull()?.state != state || vm.isReplying(role)) delay(100)
            true
        }
        assertEquals("Expected $state, got ${vm.turns.map { it.state to it.failure }} (active=${vm.isReplying(role)})", true, finished)
        if (state == TurnState.COMPLETED) {
            val id = vm.turns.single().assistantMessageId
            assertEquals(expectedText, vm.messages.single { it.id == id }.text)
        }
        until { waiting().isEmpty() }
    }

    @Test fun backgroundStickerOnlyReplyPostsSnapshotOnce() = chat(sticker=true) { _,vm ->
        shell("input keyevent KEYCODE_HOME")
        withContext(Dispatchers.Main) { until { !vm.isReadingChat(role) } }
        result.complete(TextChatResult.Success("",listOf(ChatToolCall("choose",SendSticker.NAME,"""{"segments":[{"type":"sticker","id":"S1"}],"sticker_only":true}"""))))
        settled(vm,TurnState.COMPLETED,"")
        until { replies().size==1 }
        val entry=replies().single()
        assertEquals(vm.turns.single().assistantMessageId,MessageNotifications.targetMessageId(vm.processing.store,entry))
        assertEquals("[表情：挥手]",entry.notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
    }
    @Test fun backgroundSavesThenPostsOneRoleMessage() = chat { _, vm ->
        shell("input keyevent KEYCODE_HOME")
        withContext(Dispatchers.Main) { until { !vm.isReadingChat(role) } }
        result.complete(TextChatResult.Success(reply))
        settled(vm, TurnState.COMPLETED)
        until { replies().size == 1 }
        val entry = replies().single()
        assertEquals(vm.turns.single().assistantMessageId, MessageNotifications.targetMessageId(vm.processing.store,entry))
        assertEquals(Notification.CATEGORY_MESSAGE, entry.notification.category)
        assertEquals(CompanionNotifications.CHANNEL, entry.notification.channelId)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, manager.getNotificationChannel(entry.notification.channelId).importance)
        assertEquals("林间",entry.notification.extras.getCharSequence(Notification.EXTRA_TITLE))
        assertEquals(Notification.VISIBILITY_PRIVATE, entry.notification.visibility)
        assertEquals(reply, entry.notification.extras.getCharSequence(Notification.EXTRA_TEXT))

        val automation = inst.uiAutomation
        val info = automation.serviceInfo
        val previousFlags = info.flags
        try {
            info.flags = previousFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = info
            shell("cmd statusbar expand-notifications")
            visibleText("com.android.systemui", "林间")
            val bounds = visibleText("com.android.systemui", reply)
            shell("input tap ${bounds.centerX()} ${bounds.centerY()}")
            withContext(Dispatchers.Main) { until { vm.isReadingChat(role) } }
            visibleText(app.packageName, reply)
        } finally {
            info.flags = previousFlags
            automation.serviceInfo = info
            shell("cmd statusbar collapse")
        }
        until { replies().isEmpty() }
    }

    private suspend fun visibleText(pkg: String, text: String): Rect {
        fun find(node: AccessibilityNodeInfo): Rect? {
            if (node.isVisibleToUser && node.text?.contains(text) == true) {
                return Rect().also { node.getBoundsInScreen(it) }
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let { find(it) }?.let { return it }
            return null
        }
        Log.i("LianxuReplyTest", "Checking visible text in $pkg")
        return withTimeoutOrNull(45_000) {
            var bounds: Rect? = null
            while (bounds == null) {
                bounds = (listOfNotNull(inst.uiAutomation.rootInActiveWindow) + inst.uiAutomation.windows.mapNotNull { it.root }).filter { it.packageName == pkg }
                    .firstNotNullOfOrNull { find(it) }
                if (bounds == null) delay(250)
            }
            bounds
        } ?: error("Visible text missing in $pkg")
    }

    @Test fun openingChatFromHomeClearsReply() = chat { _, vm ->
        withContext(Dispatchers.Main) { vm.open("home") }
        result.complete(TextChatResult.Success(reply))
        settled(vm, TurnState.COMPLETED)
        until { replies().size == 1 }
        val bounds = visibleText(app.packageName, "林间")
        shell("input tap ${bounds.centerX()} ${bounds.centerY()}")
        withContext(Dispatchers.Main) { until { vm.isReadingChat(role) } }
        until { replies().isEmpty() }
    }

    @Test fun sixBubblesGroupInOrderWithOneAlertAndAnyChildOpensTheChat()=chat{_,vm->
        withContext(Dispatchers.Main){vm.open("home")}
        val words=(1..6).map{"合成通知第 $it 句："+"用于核对逐条出现的速度。".repeat(4)}
        val body=words.joinToString("\n\n")
        result.complete(TextChatResult.Success(body))
        until { replies().size==1 && summaries().size==1 }
        val firstSeen=android.os.SystemClock.elapsedRealtime()
        val firstPostedAt=replies().single().postTime
        assertEquals(Notification.GROUP_ALERT_CHILDREN,replies().single().notification.groupAlertBehavior)
        assertTrue(waiting().isNotEmpty())
        until { replies().size==2 }
        assertTrue(android.os.SystemClock.elapsedRealtime()-firstSeen>=1600)
        assertEquals(listOf(Notification.GROUP_ALERT_CHILDREN,Notification.GROUP_ALERT_SUMMARY),
            replies().sortedBy{it.notification.sortKey}.map{it.notification.groupAlertBehavior})
        settled(vm,TurnState.COMPLETED,body)
        until{replies().size==6 && summaries().size==1}
        val children=replies().sortedBy{it.notification.sortKey}
        val saved=vm.turns.single().assistantMessageId
        assertEquals(words,children.map{it.notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()})
        assertTrue(children.all{MessageNotifications.targetMessageId(vm.processing.store,it)==saved && it.notification.group=="lianxu-role-$role"})
        assertTrue(children.zipWithNext().all{(a,b)->a.notification.`when`<b.notification.`when`})
        assertEquals(firstPostedAt,children.first().postTime)
        assertEquals(listOf(Notification.GROUP_ALERT_CHILDREN)+List(5){Notification.GROUP_ALERT_SUMMARY},
            children.map{it.notification.groupAlertBehavior})
        assertEquals(Notification.GROUP_ALERT_CHILDREN,summaries().single().notification.groupAlertBehavior)
        children[2].notification.contentIntent.send()
        withContext(Dispatchers.Main){until{vm.isReadingChat(role)}}
        until{replies().isEmpty() && summaries().isEmpty()}
    }

    @Test fun awayDeliveryCountsStickerAndMergesTheTailIntoBubbleEight()=chat(sticker=true){_,vm->
        withContext(Dispatchers.Main){vm.open("home")}
        val lines=(1..10).map { "通知第 $it 句" }
        val segments=org.json.JSONArray().apply {
            lines.forEachIndexed { i,line ->
                if(i==2)put(org.json.JSONObject().put("type","sticker").put("id","S1"))
                put(org.json.JSONObject().put("type","text").put("text",line))
            }
        }
        result.complete(TextChatResult.Success("",listOf(ChatToolCall("choose",SendSticker.NAME,
            org.json.JSONObject().put("segments",segments).toString()))))
        until { replies().size==1 }
        assertTrue(waiting().isNotEmpty())
        settled(vm,TurnState.COMPLETED,lines.joinToString("\n\n"))
        until { replies().size==8 }
        val ordered=lines.take(2)+"[表情：挥手]"+lines.drop(2)
        assertEquals(ordered.take(7)+ordered.drop(7).joinToString("\n"),
            replies().sortedBy{it.notification.sortKey}.map{it.notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString()})
        assertEquals(2,vm.messages.single{it.id==vm.turns.single().assistantMessageId}.stickerPosition)
    }

    @Test fun tappingPendingNoticeHandsOffToChatAndLeavingContinuesAtNextBubble()=chat { _,vm ->
        withContext(Dispatchers.Main){vm.open("home")}
        val lines=(1..6).map{"接力第 $it 句："+"用于核对在切换页面之后的气泡顺序。".repeat(3)}
        val body=lines.joinToString("\n\n")
        result.complete(TextChatResult.Success(body))
        until { replies().size==1 }
        val first=replies().single()
        assertEquals(vm.turns.single().userMessageId,MessageNotifications.messageId(first))
        first.notification.contentIntent.send()
        withContext(Dispatchers.Main){until{vm.isReadingChat(role)}}
        until { replies().isEmpty() && summaries().isEmpty() }
        withContext(Dispatchers.Main){
            until { vm.chatPreview?.visible==2 }
            assertEquals(TurnState.PENDING,vm.turns.single().state)
        }
        shell("input keyevent KEYCODE_HOME")
        withContext(Dispatchers.Main){until{!vm.isReadingChat(role)}}
        until { replies().size==1 }
        assertEquals(lines[2],replies().single().notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        settled(vm,TurnState.COMPLETED,body)
        until { replies().size==4 }
        assertEquals(lines.drop(2),replies().sortedBy{it.notification.sortKey}
            .map{it.notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString()})
    }

    @Test fun deletingOneMessageCancelsAllOfItsBubblesAndKeepsOtherMessages()=chat{_,vm->
        withContext(Dispatchers.Main){vm.open("home")}
        val body="第一气泡\n\n第二气泡\n\n第三气泡"
        result.complete(TextChatResult.Success(body))
        settled(vm,TurnState.COMPLETED,body)
        val id=requireNotNull(vm.turns.single().assistantMessageId)
        until{replies().size==3 && summaries().size==1}
        val store=vm.processing.store
        val ledger=ChatLedger(store)
        val other=ledger.begin(role,"另一个话题","fixture")
        assertTrue(ledger.finish(other.id,other.attempt,"保留的通知"))
        val otherId=requireNotNull(ledger.all().last().assistantMessageId)
        assertEquals(LocalResult.SUBMITTED,ChatReplyNotifications.post(store,other,otherId){false})
        until{replies().size==4}
        withContext(Dispatchers.Main){
            val plan=SourceChanges(vm.processing).previewChatDeletion(role,setOf(id))
            vm.deleteChatMessages(plan,false)
        }
        until{replies().size==1}
        assertEquals(otherId,MessageNotifications.messageId(replies().single()))
        val changes=SourceChanges(vm.processing)
        changes.confirmChatDeletion(changes.previewChatDeletion(role,setOf(otherId)),false)
        CompanionNotifications(app,store,CompanionRepository(store)).reconcile()
        until{replies().isEmpty() && summaries().isEmpty()}
    }

    @Test fun visibleChatFinishesWithoutNotification() = chat { _, vm ->
        result.complete(TextChatResult.Success(reply))
        settled(vm, TurnState.COMPLETED)
        assertTrue(replies().isEmpty())
    }

    @Test fun otherChatReceivesNotificationAndTapOpensSavedReply() = chat { _, vm ->
        withContext(Dispatchers.Main) { vm.open("chat", "seed-an") }
        result.complete(TextChatResult.Success(reply))
        settled(vm, TurnState.COMPLETED)
        until { replies().size == 1 }
        replies().single().notification.contentIntent.send()
        withContext(Dispatchers.Main) { until { vm.isReadingChat(role) } }
        assertEquals(vm.turns.single().assistantMessageId, vm.messages.single { it.text == reply }.id)
    }

    // Revoke on the disposable device before starting the runner. A live permission
    // revocation terminates the instrumentation process on Android 13 and higher.
    @Test fun disabledNotificationsKeepSavedReply() {
        assumeFalse("Run separately with notifications disabled", manager.areNotificationsEnabled())
        chat { _, vm ->
            withContext(Dispatchers.Main) { vm.open("home") }
            result.complete(TextChatResult.Success(reply))
            settled(vm, TurnState.COMPLETED)
            assertFalse(manager.areNotificationsEnabled())
            assertTrue(replies().isEmpty())
        }
    }

    @Test fun failureAwayDoesNotPost() = chat { _, vm ->
        withContext(Dispatchers.Main) { vm.open("home") }
        result.complete(TextChatResult.Failure(ChatFailure.NETWORK))
        settled(vm, TurnState.FAILED)
        assertTrue(replies().isEmpty())
    }

    @Test fun stoppedFromWaitingNotificationDoesNotPost() = chat { _, vm ->
        withContext(Dispatchers.Main) { vm.open("home") }
        waiting().single().notification.actions.single().actionIntent.send()
        settled(vm, TurnState.SUPERSEDED)
        result.complete(TextChatResult.Success(reply))
        assertTrue(replies().isEmpty())
    }

    @Test fun stoppingFromTheServiceDuringPacingKeepsOnlyTheNotifiedPrefix()=chat{_,vm->
        withContext(Dispatchers.Main){vm.open("home")}
        val first="先发这一条。"
        result.complete(TextChatResult.Success(first+"\n\n"+"这个尾部不应送达。".repeat(10)))
        until { replies().size==1 && waiting().isNotEmpty() }
        val postedAt=replies().single().postTime
        waiting().single().notification.actions.single().actionIntent.send()
        settled(vm,TurnState.SUPERSEDED)
        val saved=requireNotNull(vm.turns.single().assistantMessageId)
        assertEquals(first,vm.messages.single{it.id==saved}.text)
        assertEquals(saved,MessageNotifications.targetMessageId(vm.processing.store,replies().single()))
        assertEquals(postedAt,replies().single().postTime)
    }

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(inst.uiAutomation.executeShellCommand(command))
            .bufferedReader().use { it.readText() }
}
