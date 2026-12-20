package app.lianxu.independent

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ChatSummaryGuardUiTest {
    private val role = "summary-ui"
    private val gates = List(2) { CompletableDeferred<Unit>() }
    private val calls = AtomicInteger()
    private val client = object : TextChatClient {
        override suspend fun complete(config: ModelConfig, key: String, request: TextChatRequest): TextChatResult {
            val document = JSONObject(request.messages.last().content)
            val batch = document.getString("batch_id")
            gates[calls.getAndIncrement()].await()
            return TextChatResult.Success(JSONObject().put("batch_id",batch).put("character_id",role)
                .put("operations",JSONArray()).put("operation_count",0).put("complete",true)
                .put("end_marker",batch).toString())
        }
    }
    @get:Rule(order=0) val fixture = MockChatFixture({client})
    @get:Rule(order=1) val ui = createAndroidComposeRule<LianxuActivity>()

    private fun prepare(count: Int): AppState {
        lateinit var vm: AppState
        ui.activityRule.scenario.onActivity { vm = ViewModelProvider(it)[AppState::class.java] }
        ui.waitUntil(15000) { vm.ready }
        runBlocking {
            val repo = vm.processing
            repo.store.add(listOf(Friend(role,"合成角色","测试")),false)
            repo.saveMemoryRules(MemoryRules(2,1))
            val ledger = ChatLedger(repo.store)
            repeat(count) {
                val t = ledger.begin(role,"问题 $it","fixture")
                assertTrue(ledger.finish(t.id,1,"答复 $it"))
            }
            val batches = MemoryBatchRepository(repo)
            val work = batches.prepare(role,repo.recentSources(role).take(1),"synthetic")
            batches.fail(work,"SUMMARY_TIMEOUT")
            batches.recordFailure(work,"SUMMARY_TIMEOUT","",1)
            vm.refreshProcessing()
        }
        ui.runOnIdle { vm.open("chat",role) }
        return vm
    }

    @Test fun warningAllowsDraftAndOpensMaintenanceWithDirectReturn() {
        val vm = prepare(3)
        ui.onNodeWithTag("chat-summary-banner-title").assertTextEquals("记忆总结卡住了")
        ui.onNodeWithTag("message-input").performTextInput("草稿")
        ui.onNodeWithTag("send-message").assertIsEnabled()
        ui.onNodeWithTag("chat-summary-detail").performClick()
        ui.onNodeWithText("记忆管理").assertIsDisplayed()
        ui.waitUntil(10_000) { ui.onAllNodesWithText("待重试").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("memory-task-status").assertTextEquals("待重试")
        ui.waitUntil(10_000) { ui.onAllNodesWithText("2 / 1 ›").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("memory-rules-open").assertTextContains("2 / 1 ›")
        ui.dismissMemoryMaintenance()
        ui.onNodeWithTag("message-input").assertTextContains("草稿")
        assertEquals(role,vm.activeId)
    }

    @Test fun blockedSummaryDisablesStickerLabelRetryAndSwitchingRolesCannotStartIt() {
        val vm=prepare(4)
        val store=vm.processing.store
        val db=store.writableDatabase
        val ledger=ChatLedger(store)
        val failed=runBlocking {
            assertTrue(Stickers.add(store,StickerFixtures.stillGif.inputStream()))
            val entry=Stickers.list(db).single()
            assertTrue(Stickers.update(db,entry,"圆点"))
            val turn=ledger.begin(role,"","fixture",sticker=StickerSnapshot(entry.hash,"圆点","manual"))
            assertTrue(ledger.fail(turn.id,turn.attempt,ChatFailure.IMAGE_LIMIT))
            vm.refreshChat()
            vm.turns.single{it.id==turn.id}
        }
        ui.onNode(hasTestTag("retry-sticker-label-${failed.id}") and hasAnyAncestor(hasTestTag("turn-state-${failed.id}")))
            .assertIsDisplayed().assertIsNotEnabled()
        ui.runOnIdle {
            assertTrue(vm.summaryGuard(role,false).sendBlocked)
            vm.retryStickerLabel(failed)
            assertFalse(vm.isReplying(role))
            vm.open("chat","seed-lin")
            assertFalse(vm.summaryGuard(vm.activeId,false).sendBlocked)
            vm.retryStickerLabel(failed)
            assertFalse(vm.isReplying(role))
        }
        assertEquals(false,Stickers.snapshot(db,failed.userMessageId)?.textOnly)
        assertEquals(failed,runBlocking{ledger.all().single{it.id==failed.id}})
        assertEquals(0,calls.get())
    }

    @Test fun stopInMaintenanceCancelsTheRunningSummaryAndKeepsTheSources() {
        val vm = prepare(3)
        ui.onNodeWithTag("chat-summary-detail").performClick()
        ui.waitUntil(10_000) { ui.onAllNodesWithText("重新总结").fetchSemanticsNodes().isNotEmpty() }
        try {
            ui.onNodeWithTag("memory-retry").performClick()
            ui.waitUntil(15_000) { calls.get() == 1 }
            ui.waitUntil(5_000) { ui.onAllNodes(hasTestTag("memory-stop") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithTag("memory-stop").assertTextContains("停止本次总结",substring=true).performClick()
            ui.waitUntil(15_000) { runBlocking { vm.processing.memoryStatus(role).error == "CANCELLED" } }
            ui.waitUntil(10_000) { ui.onAllNodesWithTag("memory-retry").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(3, runBlocking { vm.processing.recentSources(role).size })
        } finally { gates.forEach { it.complete(Unit) } }
    }

    @Test fun missingSummaryAndChatModelsOpenMemoryPurposeAndReturnDirectly() {
        val vm = prepare(4)
        ModelVault(ui.activity.applicationContext,fixture.namespace).setPurpose(ModelPurpose.CHAT,"")
        ui.onNodeWithTag("chat-summary-model").performClick()
        val memory = ui.onNodeWithTag("purpose-select-${ModelPurpose.MEMORY.key}")
        ui.waitUntil(10000) { ui.onAllNodesWithTag("purpose-select-${ModelPurpose.MEMORY.key}").fetchSemanticsNodes().isNotEmpty() }
        memory.assertIsDisplayed()
        ui.onNodeWithTag("purpose-select-${ModelPurpose.CHAT.key}").assertDoesNotExist()
        ui.onNodeWithTag("config-back").performClick()
        ui.onNodeWithTag("chat-summary-banner").assertExists()
        assertEquals(role,vm.activeId)
    }

    @Test fun blockedDraftSurvivesModelNavigationAndUnlocksAfterFirstCommit() {
        val vm = prepare(4)
        ui.onNodeWithTag("message-input").performTextInput("保留这句")
        val bitmap = android.graphics.Bitmap.createBitmap(2,2,android.graphics.Bitmap.Config.ARGB_8888)
        val image = java.io.ByteArrayOutputStream().use { out ->
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out)
            PendingChatImage("image/png",out.toByteArray(),2,2)
        }
        bitmap.recycle()
        val source = vm.messages.first { it.friendId == role }
        val quote = ChatReplyQuote(source.id,source.mine,source.text)
        ui.runOnIdle {
            vm.chatDrafts.getValue(role).apply { this.image.value=image; this.quote.value=quote }
        }
        ui.onNodeWithTag("send-message").assertIsNotEnabled()
        ui.onNodeWithTag("message-input").performImeAction()
        ui.runOnIdle {
            assertFalse(vm.send("不能绕过"))
            assertFalse(vm.resendMessage(vm.messages.first{it.friendId==role&&it.mine}))
        }
        ui.onNodeWithTag("chat-summary-send-guard").assertExists()
        ui.onNodeWithTag("chat-summary-model").performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithTag("config-name").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("config-name").assertTextContains("合成测试服务")
        ui.onNodeWithTag("config-back").performClick()
        ui.onNodeWithTag("message-input").assertTextContains("保留这句")
        try {
            ui.onNodeWithTag("chat-summary-retry").performClick()
            ui.waitUntil(15000) { calls.get() == 1 }
            ui.onNodeWithTag("chat-summary-banner-title").assertTextEquals("正在补跑记忆总结…")
            ui.onNodeWithTag("chat-summary-progress").assertIsDisplayed()
            ui.onNodeWithTag("send-message").assertIsNotEnabled()
            gates[0].complete(Unit)
            ui.waitUntil(15000) { calls.get() == 2 }
            ui.onNodeWithTag("send-message").assertIsEnabled()
            ui.onNodeWithTag("chat-summary-send-guard").assertDoesNotExist()
            ui.onNodeWithTag("message-input").assertTextContains("保留这句")
        } finally { gates.forEach { it.complete(Unit) } }
        ui.waitUntil(15000) { ui.onAllNodesWithTag("chat-summary-banner").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithTag("pending-picture").assertExists()
        ui.onNodeWithTag("chat-composer-quote").assertExists()
        ui.runOnIdle {
            assertSame(image,vm.chatDrafts.getValue(role).image.value)
            assertEquals(quote,vm.chatDrafts.getValue(role).quote.value)
        }
        assertEquals(2,runBlocking { vm.processing.recentSources(role).size })
    }
}
