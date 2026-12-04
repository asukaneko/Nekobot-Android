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

    private fun replies() = manager.activeNotifications.filter { it.tag == ChatReplyNotifications.TAG }
    private var waitingId: Int? = null
    private fun waiting() = manager.activeNotifications.filter { it.id == waitingId && it.notification.channelId == ChatRequestService.CHANNEL_ID }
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
                        val previous = ChatRequestOwner.active.keys.toSet()
                        assertTrue(vm.send(if(sticker)"发个挥手表情包" else "合成测试输入"))
                        waitingId = ChatRequestOwner.active.values.single { it.id !in previous }.notificationId
                    }
                    withTimeout(45_000) { received.await() }
                    if (manager.areNotificationsEnabled()) until { waiting().isNotEmpty() }
                    test(scenario, vm)
                } finally {
                    result.complete(TextChatResult.Failure(ChatFailure.NETWORK))
                    replies().forEach { manager.cancel(it.tag, it.id) }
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
        result.complete(TextChatResult.Success("",listOf(ChatToolCall("choose",SendSticker.NAME,"""{"segments":[{"type":"sticker","id":"S1"}]}"""))))
        settled(vm,TurnState.COMPLETED,"")
        until { replies().size==1 }
        val entry=replies().single()
        assertEquals(vm.turns.single().assistantMessageId,entry.id.toLong())
        assertEquals("[表情：挥手]",entry.notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
    }
    @Test fun backgroundSavesThenPostsOneRoleMessage() = chat { _, vm ->
        shell("input keyevent KEYCODE_HOME")
        withContext(Dispatchers.Main) { until { !vm.isReadingChat(role) } }
        result.complete(TextChatResult.Success(reply))
        settled(vm, TurnState.COMPLETED)
        until { replies().size == 1 }
        val entry = replies().single()
        assertEquals(vm.turns.single().assistantMessageId, entry.id.toLong())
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

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(inst.uiAutomation.executeShellCommand(command))
            .bufferedReader().use { it.readText() }
}
