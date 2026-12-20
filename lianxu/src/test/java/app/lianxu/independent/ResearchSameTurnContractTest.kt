package app.lianxu.independent

import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.URL
import java.security.cert.Certificate
import javax.net.ssl.HttpsURLConnection

/**
 * 同轮查资料的纯逻辑合同：工具结果 JSON 的形状与状态映射、回执的成功/失败文案、
 * 多调用证据聚合上限、追问标记剥离。真查、落库与界面链路由插桩测试覆盖。
 */
class ResearchSameTurnContractTest {

    private fun proof() = ResearchEvidence("开馆时间", "https://museum.example/hours", "每天九点开门。")
    private fun source() = ResearchInlineSource("开馆时间", "https://museum.example/hours", "每天九点开门。")
    private fun result(status: String) = ResearchInlineResult(
        task = "task-1", backend = "search", stamp = "stamp", question = "今天几点开门",
        asked = "今天几点开门", status = status, queries = listOf("今天几点开门"),
        sources = if (status == "ok") listOf(source()) else emptyList(),
        evidence = if (status == "ok") listOf(proof()) else emptyList(),
        material = if (status == "ok") "要点：每天九点开门。" else "",
    )
    private fun item() = ChatToolActivity(
        "activity-1", 0, "正在查资料", "running",
        kind = ChatToolActivity.READ, tool = ResearchRuntime.TOOL,
    )

    @Test fun okOutputCarriesOneToOneSourcesAndMaterial() {
        assertTrue(result("ok").retrieved)
        val out = result("ok").output()
        assertEquals(true, out["success"])
        assertEquals("ok", out["status"])
        val sources = out["sources"] as List<*>
        assertEquals(1, sources.size)
        val first = sources.single() as Map<*, *>
        assertEquals(1, first["index"])
        assertEquals("开馆时间", first["title"])
        assertEquals("https://museum.example/hours", first["url"])
        assertEquals("每天九点开门。", first["excerpt"])
        assertEquals("搜索结果", first["layer"])
        assertTrue((out["material"] as String).contains("每天九点开门"))
        assertTrue((out["note"] as String).isNotBlank())
    }

    @Test fun reusedCountsAsRetrievedWithoutRefetch() {
        val reused = result("reused").copy(reused = true)
        assertTrue(reused.retrieved)
        val out = reused.output()
        assertEquals(true, out["success"])
        assertEquals("reused", out["status"])
        assertEquals(true, out["reused"])
    }

    @Test fun emptyOfflineStoppedAndUnavailableMapHonestly() {
        assertFalse(result("empty").retrieved)
        assertEquals(true, result("empty").output()["success"])
        assertEquals("empty", result("empty").output()["status"])
        for (status in listOf("offline", "stopped", "unavailable")) {
            val out = result(status).output()
            assertEquals(false, out["success"])
            assertEquals(status, out["status"])
        }
    }

    @Test fun failedPagesAreCappedAndProgressOmittedWhenEmpty() {
        val out = result("ok").copy(failedPages = listOf("a", "b", "c", "d")).output()
        assertEquals(listOf("a", "b", "c"), out["page_errors"])
        assertFalse(out.containsKey("progress"))
    }

    @Test fun receiptShowsFailedForEmptyAndOffline() {
        val empty = ChatToolJournal.result(item(), result("empty").output())
        assertEquals("failed", empty.state)
        assertEquals("没查到", empty.title)
        val offline = ChatToolJournal.result(item(), result("offline").output())
        assertEquals("failed", offline.state)
        assertEquals("没查到", offline.title)
    }

    @Test fun receiptShowsSuccessForOkAndReuse() {
        val ok = ChatToolJournal.result(item(), result("ok").output())
        assertEquals("success", ok.state)
        assertEquals("查到了", ok.title)
        val reused = ChatToolJournal.result(item(), result("reused").copy(reused = true).output())
        assertEquals("success", reused.state)
        assertEquals("翻的是刚才的资料", reused.title)
    }

    @Test fun alreadyCheckedSkipsWithoutRequery() {
        val skipped = ChatToolJournal.result(item(), mapOf("success" to true, "status" to "already_checked"))
        assertEquals(ChatToolActivity.SKIPPED, skipped.state)
    }

    @Test fun journalAggregatesEvidenceAcrossCallsCappedAtThree() {
        val journal = ResearchInlineJournal()
        assertFalse(journal.used)
        journal.add(result("ok"))
        journal.add(result("ok").copy(evidence = listOf(
            ResearchEvidence("闭馆安排", "https://museum.example/close", "周一闭馆。"),
            proof(),
        )))
        assertTrue(journal.used)
        // 同一篇重复调用按一次算，最多三条。
        assertEquals(
            listOf("https://museum.example/hours", "https://museum.example/close"),
            journal.evidence.map { it.url },
        )
    }

    @Test fun compactSnapshotCapsSourcesAndStripsBodies() {
        val journal = ResearchInlineJournal()
        val proof = proof()
        journal.add(result("ok").copy(
            revision = 7L,
            steps = 5,
            evidence = listOf(
                ResearchEvidence("一", "https://a.example/1", "摘要一", body = "长正文".repeat(500)),
                proof.copy(body = "长正文".repeat(500)),
                ResearchEvidence("三", "https://c.example/3", "摘要三", body = "长正文".repeat(500)),
                ResearchEvidence("四", "https://d.example/4", "摘要四"),
            ),
        ))
        val snapshot = requireNotNull(journal.snapshot(2))
        assertEquals("task-1", snapshot.taskId)
        assertEquals(2, snapshot.attempt)
        assertEquals(7L, snapshot.revision)
        assertEquals(3, snapshot.sources.size)
        assertTrue(snapshot.sources.all { it.body.isEmpty() })
        val restored = ResearchInlineJournal()
        restored.restore(snapshot)
        assertEquals(3, restored.evidence.size)
        assertEquals(snapshot.sources.map { it.url }, restored.evidence.map { it.url })
        assertEquals("task-1", restored.task)
        assertEquals(5, restored.steps)
    }

    @Test fun followupMarkerIsStrippedKeepingNullVsZero() {
        val (clean, minutes) = FollowupTail.read("明天见\n[[lx-followup:30]]")
        assertEquals("明天见", clean)
        assertEquals(30, minutes)
        val (plain, none) = FollowupTail.read("明天见")
        assertEquals("明天见", plain)
        assertEquals(null, none)
        val (zero, terminal) = FollowupTail.read("晚安\n[[lx-followup:0]]")
        assertEquals("晚安", zero)
        assertEquals(0, terminal)
    }

    private class FakeHttps(url: URL, private val body: String) : HttpsURLConnection(url) {
        val sent = ByteArrayOutputStream()
        override fun setRequestProperty(key: String, value: String?) {}
        override fun getOutputStream(): OutputStream = sent
        override fun getResponseCode(): Int = 200
        override fun getResponseMessage(): String? = null
        override fun getContentType(): String = "application/json"
        override fun getInputStream(): InputStream = ByteArrayInputStream(body.toByteArray(Charsets.UTF_8))
        override fun getErrorStream(): InputStream = ByteArrayInputStream(body.toByteArray(Charsets.UTF_8))
        override fun getCipherSuite() = "fixture"
        override fun getLocalCertificates(): Array<Certificate>? = null
        override fun getServerCertificates(): Array<Certificate> = emptyArray()
        override fun connect() {}
        override fun disconnect() {}
        override fun usingProxy() = false
    }

    /** 三协议同轮混发开场表情 + 查资料：每个 call_id 都有唯一匹配的 tool 结果，且不夹带额外 system 便签。 */
    @Test fun threeProtocolsSerializeMixedOpeningAndInlineResearchWithOneToOneIds() = runBlocking {
        val stickerCall = ChatToolCall("call_s1", SendSticker.NAME, """{"sticker":1}""")
        val researchCall = ChatToolCall("call_r1", ResearchRuntime.TOOL, """{"source":"search","question":"开馆时间"}""")
        val researchToolJson = com.google.gson.Gson().toJson(result("ok").output())
        val request = TextChatRequest(
            messages = listOf(
                WireMessage("system", "你是晚星。"),
                WireMessage("user", "今天几点开门"),
                WireMessage("assistant", "", listOf(stickerCall, researchCall)),
                WireMessage("tool", """{"success":true,"status":"accepted"}""", toolCallId = "call_s1", name = SendSticker.NAME),
                WireMessage("tool", researchToolJson, toolCallId = "call_r1", name = ResearchRuntime.TOOL),
            ),
            tools = listOfNotNull(ResearchRuntime.definition(listOf(ResearchTarget("search", "公开资料", "")))),
            outputLimit = 256,
        )
        val key = "synthetic-key-three-wire"

        // 1. OpenAI Chat Completions
        val chatReply = FakeHttps(URL("https://relay.example.com/v1/chat/completions"),
            """{"choices":[{"message":{"role":"assistant","content":"九点开门。"},"finish_reason":"stop"}]}""")
        val chatConfig = ModelConfig("c", "合成", "custom", "https://relay.example.com/v1", "fixture", 64_000, 4096)
        assertTrue(HttpsTextChatClient(HttpsConnectionFactory { chatReply }).complete(chatConfig, key, request) is TextChatResult.Success)
        val chatBody = JsonParser.parseString(chatReply.sent.toString(Charsets.UTF_8.name())).asJsonObject
        val chatMsgs = chatBody["messages"].asJsonArray.map { it.asJsonObject }
        assertEquals(1, chatMsgs.count { it["role"].asString == "system" })
        val chatToolIds = chatMsgs.filter { it["role"].asString == "tool" }.map { it["tool_call_id"].asString }
        assertEquals(listOf("call_s1", "call_r1"), chatToolIds)

        // 2. Anthropic Messages
        val anthReply = FakeHttps(URL("https://api.anthropic.com/v1/messages"),
            """{"id":"msg_1","type":"message","role":"assistant","content":[{"type":"text","text":"九点开门。"}],"stop_reason":"end_turn"}""")
        val anthConfig = ModelConfig("a", "合成", "anthropic", "https://api.anthropic.com/v1", "claude-haiku-5-5", 64_000, 4096)
        assertTrue(HttpsTextChatClient(HttpsConnectionFactory { anthReply }).complete(anthConfig, key, request) is TextChatResult.Success)
        val anthBody = JsonParser.parseString(anthReply.sent.toString(Charsets.UTF_8.name())).asJsonObject
        val anthMsgs = anthBody["messages"].asJsonArray.map { it.asJsonObject }
        val anthUseIds = anthMsgs.first { it["role"].asString == "assistant" }["content"].asJsonArray
            .map { it.asJsonObject }.filter { it["type"].asString == "tool_use" }.map { it["id"].asString }
        val anthResultIds = anthMsgs.last { it["role"].asString == "user" }["content"].asJsonArray
            .map { it.asJsonObject }.filter { it["type"].asString == "tool_result" }.map { it["tool_use_id"].asString }
        assertEquals(listOf("call_s1", "call_r1"), anthUseIds)
        assertEquals(listOf("call_s1", "call_r1"), anthResultIds)

        // 3. OpenAI Responses
        val respReply = FakeHttps(URL("https://relay.example.com/v1/responses"),
            """{"id":"resp_1","status":"completed","output":[{"type":"message","role":"assistant","content":[{"type":"output_text","text":"九点开门。"}]}]}""")
        val respConfig = ModelConfig("r", "合成", "custom-responses", "https://relay.example.com/v1", "relay-model", 64_000, 4096)
        assertTrue(HttpsTextChatClient(HttpsConnectionFactory { respReply }).complete(respConfig, key, request) is TextChatResult.Success)
        val respBody = JsonParser.parseString(respReply.sent.toString(Charsets.UTF_8.name())).asJsonObject
        val respItems = respBody["input"].asJsonArray.map { it.asJsonObject }
        val respCallIds = respItems.filter { it["type"]?.asString == "function_call" }.map { it["call_id"].asString }
        val respOutIds = respItems.filter { it["type"]?.asString == "function_call_output" }.map { it["call_id"].asString }
        assertEquals(listOf("call_s1", "call_r1"), respCallIds)
        assertEquals(listOf("call_s1", "call_r1"), respOutIds)
    }
}
