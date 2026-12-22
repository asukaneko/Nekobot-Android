package app.lianxu.independent

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * v2.0.6 same-turn public research: one thinking card and no duplicate inline pill while running,
 * before prose kept, finished success merged into the unified receipt, and 没查到 stays honest.
 */
class V206ResearchThinkingUiTest {
    private val inst get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = inst.targetContext
    private val role = "seed-lin"
    private val question = "帮我查一下合成天文馆几点开门"
    private val before = "我先查一下资料，再告诉你。"
    private val sourceTitle = "合成来源"
    private val reads = AtomicInteger()
    private var previousSource: ResearchSource? = null

    private inner class ResearchClient : TextChatClient {
        val searchGate = CompletableDeferred<Unit>()
        val finishGate = CompletableDeferred<Unit>()
        @Volatile var holdSearch = false
        @Volatile var emptyResult = false
        @Volatile var finalText = "九点开门，资料核对好了。"
        val mainRequests = CopyOnWriteArrayList<TextChatRequest>()

        override suspend fun complete(config: ModelConfig, key: String, request: TextChatRequest): TextChatResult {
            syntheticCompanionStage(request)?.let { return it }
            if (request.messages.firstOrNull()?.content?.startsWith("[research.review]") == true) {
                return TextChatResult.Success("资料核对好了。")
            }
            mainRequests += request
            val result = request.messages.lastOrNull { it.role == "tool" && it.name == ResearchRuntime.TOOL }
                ?.content?.let { runCatching { JSONObject(it) }.getOrNull() }
            if (result == null) {
                val args = JSONObject().put("question", "合成天文馆几点开门").put("source", "search").toString()
                return TextChatResult.Success(before, listOf(ChatToolCall("r1", ResearchRuntime.TOOL, args)), displayReasoning = "先想第一步。")
            }
            finishGate.await()
            return TextChatResult.Success(finalText, displayReasoning = "再想第二步。")
        }
    }

    private val client = ResearchClient()
    private val source = object : ResearchSource {
        override val id = "search"
        override suspend fun read(question: String, observeImage: suspend (WireImage) -> String): List<ResearchEvidence> {
            reads.incrementAndGet()
            entered.complete(Unit)
            if (client.holdSearch) client.searchGate.await()
            if (client.emptyResult) return emptyList()
            return listOf(ResearchEvidence(sourceTitle, "https://synthetic.example/hours", "每天九点开门。", body = "每天九点开门，下午五点闭馆。"))
        }
    }
    private val entered = CompletableDeferred<Unit>()

    @get:Rule(order = 0) val mock = MockChatFixture({ client }, wrapFinalReply = false)
    @get:Rule(order = 1) val ui = createAndroidComposeRule<LianxuActivity>()

    private lateinit var vm: AppState

    @Before fun prepare() {
        previousSource = AppServices.researchSource
        AppServices.researchSource = source
        ResearchDepot.purge()
        ui.activityRule.scenario.onActivity { vm = ViewModelProvider(it)[AppState::class.java] }
        ui.waitUntil(30000) { vm.ready }
        runBlocking { vm.processing.store.setPreference(ReplyDelay.KEY, "0") }
        ui.runOnIdle { vm.open("chat", role) }
        waitTag("message-input")
        ui.waitUntil(15000) { vm.isReadingChat(role) && vm.chatInputAvailable }
    }

    @After fun cleanup() {
        client.searchGate.complete(Unit)
        client.finishGate.complete(Unit)
        runCatching { ui.waitUntil(5000) { !vm.isReplying(role) } }
        AppServices.researchSource = previousSource
        ResearchDepot.purge()
    }

    private fun waitTag(tag: String, timeout: Long = 15000) =
        ui.waitUntil(timeout) { ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

    private fun assertNoTag(tag: String, message: String) =
        assertTrue(message, ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty())

    private fun sendQuestion() {
        ui.waitUntil(10000) { vm.chatInputAvailable && !vm.summaryGuard(role, false).sendBlocked }
        val input = ui.onNodeWithTag("message-input")
        input.performTextReplacement(question)
        ui.waitUntil(5000) { vm.chatDrafts.getValue(role).text.value == question }
        ui.onNodeWithTag("send-message").performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun turn(): ChatTurn = runBlocking {
        val store = Store(context, mock.database)
        try { ChatLedger(store).all().last { it.friendId == role } } finally { store.close() }
    }

    private fun researchTask() = collectResearchRows(vm)

    private fun collectResearchRows(state: AppState): List<ResearchTask> = runBlocking {
        val store = Store(context, mock.database)
        try { ResearchTasks(store).list().filter { it.role == role } } finally { store.close() }
    }

    private fun expandCompletedThinking(messageId: Long) {
        waitTag("thinking-card-message-$messageId")
        if (ui.onAllNodesWithText("先想第一步。再想第二步。").fetchSemanticsNodes().isEmpty()) {
            ui.onNodeWithTag("thinking-toggle-message-$messageId").performClick()
        }
        ui.waitUntil(5000) { ui.onAllNodesWithText("先想第一步。再想第二步。").fetchSemanticsNodes().isNotEmpty() }
        ui.onAllNodesWithText("思考内容").assertCountEquals(1)
    }

    @Test fun runningAndCompletedResearchKeepOneThinkingCardBeforeProseAndUnifiedReceipt() {
        client.holdSearch = true
        sendQuestion()
        ui.waitUntil(12000) { entered.isCompleted }
        ui.waitUntil(15000) {
            val preview = vm.chatPreview
            preview?.tools?.any { it.tool == ResearchRuntime.TOOL && it.state == "running" } == true &&
                preview.tools.any { it.tool == ResearchRuntime.TOOL && it.reasoningKnown }
        }
        val pending = turn()
        assertEquals(TurnState.PENDING, pending.state)
        val owner = "${pending.id}-${pending.attempt}"
        val activityId = requireNotNull(vm.chatPreview?.tools?.firstOrNull { it.tool == ResearchRuntime.TOOL }).id
        waitTag("tool-before-$activityId")
        ui.onNodeWithTag("tool-before-$activityId").assertTextEquals(before)
        ui.onNodeWithText("先想第一步。").assertExists()
        waitTag("thinking-card-$owner")
        assertNoTag("thinking-stream-$owner", "running research must not split thinking into a stream")
        assertNoTag("tool-result-$activityId", "running research must not render a duplicate inline capsule")
        ui.onAllNodesWithText("思考内容").assertCountEquals(1)
        waitTag("research-capsule")

        // Search has succeeded but the final model call is still held: success is merged too, not only running.
        client.searchGate.complete(Unit)
        ui.waitUntil(15000) {
            vm.turns.lastOrNull { it.friendId == role }?.state == TurnState.PENDING &&
                vm.chatPreview?.tools?.firstOrNull { it.tool == ResearchRuntime.TOOL }?.state == "success"
        }
        ui.waitForIdle()
        assertNoTag("tool-result-$activityId", "successful pending research must stay out of the inline stream")
        ui.onNodeWithTag("tool-before-$activityId").assertTextEquals(before)
        ui.onAllNodesWithText("思考内容").assertCountEquals(1)

        client.finishGate.complete(Unit)
        ui.waitUntil(20000) { vm.turns.lastOrNull { it.friendId == role }?.state == TurnState.COMPLETED }
        val done = turn()
        val id = requireNotNull(done.assistantMessageId)
        expandCompletedThinking(id)
        assertNoTag("thinking-stream-message-$id", "finished success research must not split the completed thinking stream")
        assertNoTag("tool-result-$activityId", "successful research capsule must not appear inline after completion")
        waitTag("tool-before-$activityId")
        ui.onNodeWithTag("tool-before-$activityId").assertTextEquals(before)
        waitTag("reply-receipt-$id")
        ui.onNodeWithText(sourceTitle).assertExists()
        assertTrue("research sources must not be counted as recalled memories", ui.onAllNodesWithText("想起了", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue("research sources must not be counted as saved memories", ui.onAllNodesWithText("记下了", substring = true).fetchSemanticsNodes().isEmpty())
        val task = researchTask().single()
        assertEquals("done", task.state)
        assertEquals(id, task.message)
        assertTrue(ResearchEvidence.decode(task.evidence).isNotEmpty())
        assertEquals("transcript kept only the final reply", "九点开门，资料核对好了。", vm.messages.last { !it.mine }.text)
        assertTrue(runBlocking { vm.processing.memories(role) }.isEmpty())
    }

    @Test fun emptySearchStaysHonestlyVisibleAsNotFoundBeforeAndAfterCompletion() {
        client.emptyResult = true
        client.finalText = "这次没查到，我晚点再看看。"
        sendQuestion()
        ui.waitUntil(12000) { entered.isCompleted }
        ui.waitUntil(15000) {
            vm.turns.lastOrNull { it.friendId == role }?.state == TurnState.PENDING &&
                vm.chatPreview?.tools?.firstOrNull { it.tool == ResearchRuntime.TOOL }?.state == "failed"
        }
        val pending = turn()
        val owner = "${pending.id}-${pending.attempt}"
        val activityId = requireNotNull(vm.chatPreview?.tools?.firstOrNull { it.tool == ResearchRuntime.TOOL }).id
        waitTag("tool-result-$activityId")
        ui.waitUntil(6000) { ui.onAllNodesWithText("没查到").fetchSemanticsNodes().isNotEmpty() }
        waitTag("tool-before-$activityId")
        ui.onNodeWithTag("tool-before-$activityId").assertTextEquals(before)
        waitTag("thinking-stream-$owner")
        assertTrue("failed research must not be hidden into a single plain block", ui.onAllNodesWithTag("thinking-card-$owner").fetchSemanticsNodes().isEmpty())

        client.finishGate.complete(Unit)
        ui.waitUntil(20000) { vm.turns.lastOrNull { it.friendId == role }?.state == TurnState.COMPLETED }
        val done = turn()
        requireNotNull(done.assistantMessageId)
        waitTag("tool-result-$activityId")
        ui.waitUntil(6000) { ui.onAllNodesWithText("没查到").fetchSemanticsNodes().isNotEmpty() }
        waitTag("tool-before-$activityId")
        ui.onNodeWithTag("tool-before-$activityId").assertTextEquals(before)
        assertTrue(ui.onAllNodesWithText("查到了").fetchSemanticsNodes().isEmpty())
        assertEquals("这次没查到，我晚点再看看。", vm.messages.last { !it.mine }.text)
    }
}
