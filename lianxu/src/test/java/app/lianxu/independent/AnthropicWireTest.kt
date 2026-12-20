package app.lianxu.independent

import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.URL
import java.security.cert.Certificate
import java.util.Base64
import javax.net.ssl.HttpsURLConnection

/** Anthropic Messages wire checked with local bodies and fake connections only. Nothing is sent to a real service. */
class AnthropicWireTest {
    @get:Rule val tmp = TemporaryFolder()
    private val key = "synthetic-anthropic-key-0001"
    private val goBase = "https://opencode.ai/inference/go/openai/v1"
    private val anthropic = ModelConfig("anth", "合成", "anthropic", "https://api.anthropic.com/v1", "claude-haiku-5-5", 64000, 4096)
    private val go = ModelConfig("go", "合成", "opencode-go", goBase, "claude-haiku-5-5", 64000, 4096)
    private val plain = TextChatRequest(listOf(WireMessage("user", "你好")), outputLimit = 256)

    private class Reply(url: URL, private val status: Int, private val body: String, private val mime: String) : HttpsURLConnection(url) {
        val headers = linkedMapOf<String, String>()
        val sent = ByteArrayOutputStream()
        override fun setRequestProperty(key: String, value: String?) { headers[key] = value.orEmpty() }
        override fun getOutputStream(): OutputStream = sent
        override fun getResponseCode(): Int = status
        override fun getResponseMessage(): String? = null
        override fun getContentType(): String = mime
        override fun getInputStream(): InputStream = ByteArrayInputStream(body.toByteArray(Charsets.UTF_8))
        override fun getErrorStream(): InputStream = ByteArrayInputStream(body.toByteArray(Charsets.UTF_8))
        override fun getCipherSuite() = "fixture"
        override fun getLocalCertificates(): Array<Certificate>? = null
        override fun getServerCertificates(): Array<Certificate> = emptyArray()
        override fun connect() {}
        override fun disconnect() {}
        override fun usingProxy() = false
    }

    private fun complete(config: ModelConfig, request: TextChatRequest, body: String): Pair<TextChatResult, Reply> {
        val seen = mutableListOf<Reply>()
        val client = HttpsTextChatClient(HttpsConnectionFactory { url -> Reply(url, 200, body, "application/json").also { seen += it } })
        val result = runBlocking { client.complete(config, key, request) }
        return result to seen.single()
    }

    private fun stream(config: ModelConfig, request: TextChatRequest, sse: String): Triple<TextChatResult, List<TextStreamEvent>, Reply> {
        val seen = mutableListOf<Reply>()
        val events = mutableListOf<TextStreamEvent>()
        val client = HttpsTextChatClient(HttpsConnectionFactory { url -> Reply(url, 200, sse, "text/event-stream").also { seen += it } })
        val result = runBlocking { client.streamEvents(config, key, request) { events += it } }
        return Triple(result, events, seen.single())
    }

    private fun roles(rows: JSONArray) = (0 until rows.length()).map { rows.getJSONObject(it).getString("role") }
    private fun blocks(row: JSONObject): JSONArray = row.getJSONArray("content")
    private fun texts(row: JSONObject): List<String> = (0 until blocks(row).length()).map { blocks(row).getJSONObject(it).getString("text") }
    private fun model(provider: String, base: String, id: String, mode: ThinkingMode = ThinkingMode.DEFAULT) =
        ModelConfig("m", "合成", provider, base, id, 64000, 4096, thinkingMode = mode.key)

    private val textReply = """{"content":[{"type":"text","text":"好的"}],"stop_reason":"end_turn"}"""

    private fun sse(vararg events: String) = events.joinToString("") { "$it\n\n" }
    private fun event(name: String, data: String) = "event: $name\ndata: $data"

    private val textStream = sse(
        event("message_start", """{"type":"message_start","message":{"id":"msg_1","type":"message","role":"assistant","content":[],"model":"claude-haiku-5-5","stop_reason":null,"stop_sequence":null,"usage":{"input_tokens":12,"output_tokens":1}}}"""),
        event("content_block_start", """{"type":"content_block_start","index":0,"content_block":{"type":"thinking","thinking":"","signature":""}}"""),
        event("ping", """{"type":"ping"}"""),
        event("content_block_delta", """{"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":"想一想"}}"""),
        event("content_block_delta", """{"type":"content_block_delta","index":0,"delta":{"type":"signature_delta","signature":"sig-S"}}"""),
        event("content_block_stop", """{"type":"content_block_stop","index":0}"""),
        event("content_block_start", """{"type":"content_block_start","index":1,"content_block":{"type":"text","text":""}}"""),
        event("content_block_delta", """{"type":"content_block_delta","index":1,"delta":{"type":"text_delta","text":"你好"}}"""),
        event("content_block_delta", """{"type":"content_block_delta","index":1,"delta":{"type":"text_delta","text":"，世界"}}"""),
        event("content_block_stop", """{"type":"content_block_stop","index":1}"""),
        event("message_delta", """{"type":"message_delta","delta":{"stop_reason":"end_turn","stop_sequence":null},"usage":{"output_tokens":9}}"""),
        event("message_stop", """{"type":"message_stop"}""")
    )

    private val toolStream = sse(
        event("message_start", """{"type":"message_start","message":{"id":"msg_2","type":"message","role":"assistant","content":[],"model":"claude-haiku-5-5","stop_reason":null,"stop_sequence":null,"usage":{"input_tokens":20,"output_tokens":1}}}"""),
        event("content_block_start", """{"type":"content_block_start","index":0,"content_block":{"type":"thinking","thinking":"","signature":""}}"""),
        event("content_block_delta", """{"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":"要发语音"}}"""),
        event("content_block_delta", """{"type":"content_block_delta","index":0,"delta":{"type":"signature_delta","signature":"sig-T"}}"""),
        event("content_block_stop", """{"type":"content_block_stop","index":0}"""),
        event("content_block_start", """{"type":"content_block_start","index":1,"content_block":{"type":"tool_use","id":"toolu_T1","name":"send_short_voice","input":{}}}"""),
        event("content_block_delta", """{"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"{\"segments\":"}}"""),
        event("content_block_delta", """{"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"[]}"}}"""),
        event("content_block_stop", """{"type":"content_block_stop","index":1}"""),
        event("message_delta", """{"type":"message_delta","delta":{"stop_reason":"tool_use","stop_sequence":null},"usage":{"output_tokens":7}}"""),
        event("message_stop", """{"type":"message_stop"}""")
    )

    @Test fun routesOnlyTheAnthropicWireToMessages() {
        assertEquals(ChatWireProtocol.ANTHROPIC_MESSAGES, ChatWireProtocol.of(model("anthropic", "https://api.anthropic.com/v1", "claude-haiku-5-5")))
        assertEquals(ChatWireProtocol.ANTHROPIC_MESSAGES, ChatWireProtocol.of(model("custom-anthropic", "https://relay.example.com", "any")))
        for (id in listOf("claude-haiku-5-5", "claude-sonnet-5-5", "qwen4-max", "qwen3.7-plus", "qwen3.8-max", "minimax-m3")) {
            assertEquals(id, ChatWireProtocol.ANTHROPIC_MESSAGES, ChatWireProtocol.of(model("opencode-go", goBase, id)))
        }
        for (id in listOf("deepseek-v4.1-flash", "glm-5.3", "glm-5.4", "step-5")) {
            assertEquals(id, ChatWireProtocol.OPENAI_CHAT, ChatWireProtocol.of(model("opencode-go", goBase, id)))
        }
        assertEquals(ChatWireProtocol.OPENAI_CHAT, ChatWireProtocol.of(model("custom", "https://example.invalid/v1", "claude-haiku-5-5")))
        assertEquals(ChatWireProtocol.OPENAI_CHAT, ChatWireProtocol.of(model("openai", "https://api.openai.com/v1", "gpt-4o-mini")))
    }

    @Test fun goKeepsTheSavedBaseAndMapsOnlyTheMessagesEndpoint() {
        assertEquals(goBase, go.baseUrl)
        assertTrue(ProviderRequestMetadata.verifiedGoBase(go.baseUrl))
        assertEquals("https://opencode.ai/inference/go/anthropic/v1/messages", ChatWire.endpoint(go))
        assertEquals("$goBase/chat/completions", ChatWire.endpoint(model("opencode-go", goBase, "glm-5.3")))
    }

    @Test fun anthropicUrlsNormalizeOfficialAndRelayRoots() {
        val expected = "https://api.anthropic.com/v1/messages"
        for (base in listOf("https://api.anthropic.com", "https://api.anthropic.com/", "https://api.anthropic.com/v1", "https://api.anthropic.com/v1/", expected)) {
            assertEquals(base, expected, AnthropicWire.messagesUrl(base))
        }
        assertEquals("https://relay.example.com/v1/messages", AnthropicWire.messagesUrl("https://relay.example.com"))
        assertEquals("https://relay.example.com/anthropic/v1/messages", AnthropicWire.messagesUrl("https://relay.example.com/anthropic/"))
        assertEquals("https://relay.example.com/custom/messages", AnthropicWire.messagesUrl("https://relay.example.com/custom/messages"))
        assertEquals("https://api.anthropic.com/v1/models", AnthropicWire.modelsUrl("https://api.anthropic.com"))
        assertEquals("https://api.anthropic.com/v1/models", AnthropicWire.modelsUrl("https://api.anthropic.com/v1"))
    }

    @Test fun requestSendsXApiKeyAndVersionWithoutBearerOrGoHeaders() {
        val (result, reply) = complete(anthropic, plain, textReply)
        assertEquals("好的", (result as TextChatResult.Success).text)
        assertEquals("https://api.anthropic.com/v1/messages", reply.url.toString())
        assertEquals(key, reply.headers["x-api-key"])
        assertEquals("2023-06-01", reply.headers["anthropic-version"])
        assertEquals("application/json; charset=utf-8", reply.headers["Content-Type"])
        assertEquals("application/json", reply.headers["Accept"])
        assertFalse(reply.headers.containsKey("Authorization"))
        assertFalse(reply.headers.containsKey("User-Agent"))
        assertFalse(reply.headers.containsKey("x-opencode-session"))
    }

    @Test fun streamingRequestAcceptsEventStreams() {
        val (_, _, reply) = stream(anthropic, plain, textStream)
        assertEquals("text/event-stream, application/json", reply.headers["Accept"])
        assertTrue(JSONObject(String(reply.sent.toByteArray(), Charsets.UTF_8)).getBoolean("stream"))
    }

    @Test fun goRouteUsesTheGoMessagesEndpointWithSessionHeaders() {
        val request = plain.copy(conversationId = ProviderRequestMetadata.conversation("role-a"))
        val (_, reply) = complete(go, request, textReply)
        assertEquals("https://opencode.ai/inference/go/anthropic/v1/messages", reply.url.toString())
        assertEquals(key, reply.headers["x-api-key"])
        assertEquals("2023-06-01", reply.headers["anthropic-version"])
        assertEquals(ProviderRequestMetadata.USER_AGENT, reply.headers["User-Agent"])
        assertEquals(request.conversationId, reply.headers["x-opencode-session"])
        assertFalse(reply.headers.containsKey("Authorization"))
    }

    @Test fun unverifiedGoBaseNeverOpensAConnection() {
        var opened = 0
        val client = HttpsTextChatClient(HttpsConnectionFactory { url -> opened++; Reply(url, 200, textReply, "application/json") })
        val config = model("opencode-go", "https://example.invalid/v1", "claude-haiku-5-5")
        val result = runBlocking { client.complete(config, key, plain) } as TextChatResult.Failure
        assertEquals(ChatFailure.GO_ENDPOINT_UNVERIFIED, result.reason)
        assertEquals(0, opened)
    }

    @Test fun videoOriginalsAreRefusedBeforeAnyConnection() {
        val file = tmp.newFile("clip.mp4").apply { writeBytes(ByteArray(64) { 7 }) }
        val request = TextChatRequest(listOf(WireMessage("user", "看视频", videos = listOf(WireVideo("video/mp4", file, "")))), outputLimit = 256)
        var opened = 0
        val client = HttpsTextChatClient(HttpsConnectionFactory { url -> opened++; Reply(url, 200, textReply, "application/json") })
        val result = runBlocking { client.complete(anthropic, key, request) } as TextChatResult.Failure
        assertEquals(ChatFailure.VIDEO_PREPARATION, result.reason)
        assertEquals(0, opened)
    }

    @Test fun systemNotesMergeWithoutSystemRolesAndHistoryStartsWithUser() {
        val request = TextChatRequest(listOf(
            WireMessage("system", "系统一"), WireMessage("system", "系统二"),
            WireMessage("user", "你好"), WireMessage("user", "第二句"),
            WireMessage("assistant", "嗯"), WireMessage("system", "距离上次聊天过了一段时间"), WireMessage("user", "在吗")
        ), outputLimit = 256)
        val body = ChatWire.body(anthropic, request, stream = false)
        assertEquals("系统一\n\n系统二", body.getString("system"))
        assertEquals(256, body.getInt("max_tokens"))
        assertFalse(body.getBoolean("stream"))
        val rows = body.getJSONArray("messages")
        assertEquals(listOf("user", "assistant", "user"), roles(rows))
        assertEquals(listOf("你好", "第二句"), texts(rows.getJSONObject(0)))
        assertEquals(listOf("嗯"), texts(rows.getJSONObject(1)))
        assertEquals(listOf("距离上次聊天过了一段时间", "在吗"), texts(rows.getJSONObject(2)))
        val assistantFirst = ChatWire.body(anthropic, TextChatRequest(listOf(WireMessage("assistant", "我在。"), WireMessage("user", "你好"))), false)
        assertEquals(listOf("user", "assistant", "user"), roles(assistantFirst.getJSONArray("messages")))
        assertEquals(listOf("（聊天开始）"), texts(assistantFirst.getJSONArray("messages").getJSONObject(0)))
        assertFalse(assistantFirst.has("system"))
    }

    @Test fun openAiOnlyFieldsNeverReachAnAnthropicBody() {
        val request = TextChatRequest(listOf(WireMessage("user", "请返回 JSON")), outputLimit = 256, jsonObject = true)
        val body = ChatWire.body(anthropic.copy(thinkingMode = ThinkingMode.HIGH.key), request, stream = true)
        for (field in listOf("response_format", "reasoning_effort", "max_completion_tokens", "enable_thinking", "reasoning")) {
            assertFalse(field, body.has(field))
        }
        assertEquals(256, body.getInt("max_tokens"))
        assertTrue(body.getBoolean("stream"))
    }

    @Test fun toolCallsBecomeToolUseAndResultsLeadTheNextUserTurn() {
        val call = ChatToolCall("toolu_01", OrderedChatReply.TOOL_NAME, """{"segments":[{"type":"text","text":"好"}]}""")
        val request = TextChatRequest(listOf(
            WireMessage("user", "帮我发一句"),
            WireMessage("assistant", "先说一声", toolCalls = listOf(call)),
            WireMessage("tool", "已发送", toolCallId = "toolu_01", name = OrderedChatReply.TOOL_NAME),
            WireMessage("user", "然后呢")
        ), tools = listOf(OrderedChatReply.definition))
        val body = ChatWire.body(anthropic, request, stream = false)
        val rows = body.getJSONArray("messages")
        assertEquals(listOf("user", "assistant", "user"), roles(rows))
        val assistant = blocks(rows.getJSONObject(1))
        assertEquals("text", assistant.getJSONObject(0).getString("type"))
        val use = assistant.getJSONObject(1)
        assertEquals("tool_use", use.getString("type"))
        assertEquals("toolu_01", use.getString("id"))
        assertEquals(OrderedChatReply.TOOL_NAME, use.getString("name"))
        assertEquals("好", use.getJSONObject("input").getJSONArray("segments").getJSONObject(0).getString("text"))
        val answer = blocks(rows.getJSONObject(2))
        assertEquals("tool_result", answer.getJSONObject(0).getString("type"))
        assertEquals("toolu_01", answer.getJSONObject(0).getString("tool_use_id"))
        assertEquals("已发送", answer.getJSONObject(0).getString("content"))
        assertEquals("然后呢", answer.getJSONObject(1).getString("text"))
        val tool = body.getJSONArray("tools").getJSONObject(0)
        assertEquals(OrderedChatReply.TOOL_NAME, tool.getString("name"))
        assertEquals("object", tool.getJSONObject("input_schema").getString("type"))
        assertFalse(tool.has("function"))
        assertFalse(tool.has("type"))
        assertEquals("auto", body.getJSONObject("tool_choice").getString("type"))
    }

    @Test fun imagesStreamAsBase64WithExactByteCountsAndNoBinaryInDiagnostics() {
        val bytes = ByteArray(40_001) { (it * 31 % 251).toByte() }
        val request = TextChatRequest(listOf(WireMessage("user", "看看这张图", images = listOf(WireImage("image/jpeg", bytes, "一张照片")))), outputLimit = 256)
        val body = ChatWire.body(anthropic, request, stream = false)
        val out = ByteArrayOutputStream()
        ChatWire.write(anthropic, body, request, out)
        val written = out.toByteArray()
        assertEquals(written.size.toLong(), ChatWire.requestSize(anthropic, request, stream = false))
        val image = blocks(JSONObject(String(written, Charsets.UTF_8)).getJSONArray("messages").getJSONObject(0)).getJSONObject(2)
        assertEquals("image", image.getString("type"))
        val source = image.getJSONObject("source")
        assertEquals("base64", source.getString("type"))
        assertEquals("image/jpeg", source.getString("media_type"))
        assertEquals(Base64.getEncoder().encodeToString(bytes), source.getString("data"))
        val diagnostic = body.toString()
        assertFalse(diagnostic.contains(Base64.getEncoder().encodeToString(bytes.copyOf(96))))
        assertTrue(diagnostic.contains("图片数据已省略"))
    }

    @Test fun thinkingBudgetNeverReachesOrExceedsTheOutputLimit() {
        fun thinking(base: String, id: String, mode: ThinkingMode, limit: Int): JSONObject? =
            ChatWire.body(model("anthropic", base, id, mode), TextChatRequest(listOf(WireMessage("user", "hi")), outputLimit = limit), false).optJSONObject("thinking")
        for (limit in listOf(1, 512, 1024, 1025, 2048, 4095, 4096, 8192, 8193, 65536)) for (mode in ThinkingMode.entries) {
            val t = thinking("https://api.anthropic.com/v1", "claude-sonnet-4-5", mode, limit)
            if (t != null && t.getString("type") == "enabled") {
                val budget = t.getInt("budget_tokens")
                assertTrue("$mode/$limit", budget >= 1024 && budget < limit)
            }
        }
        assertEquals(4096, thinking("https://api.anthropic.com/v1", "claude-sonnet-4-5", ThinkingMode.MEDIUM, 65536)!!.getInt("budget_tokens"))
        assertNull(thinking("https://api.anthropic.com/v1", "claude-sonnet-4-5", ThinkingMode.MEDIUM, 4096))
        assertEquals(1024, thinking("https://api.anthropic.com/v1", "claude-sonnet-4-5", ThinkingMode.LOW, 2000)!!.getInt("budget_tokens"))
        assertEquals("disabled", thinking("https://api.anthropic.com/v1", "claude-sonnet-4-5", ThinkingMode.OFF, 2000)!!.getString("type"))
        assertNull(thinking("https://api.anthropic.com/v1", "claude-sonnet-4-5", ThinkingMode.DEFAULT, 65536))
    }

    @Test fun adaptiveModelsSendEffortAndAllowedOffOrOnWithoutBudget() {
        val high = ChatWire.body(model("anthropic", "https://api.anthropic.com/v1", "claude-haiku-5-5", ThinkingMode.HIGH), plain, false)
        assertEquals("adaptive", high.getJSONObject("thinking").getString("type"))
        assertEquals("high", high.getJSONObject("output_config").getString("effort"))
        val on = ChatWire.body(model("anthropic", "https://api.anthropic.com/v1", "claude-haiku-5-5", ThinkingMode.ON), plain, false)
        assertEquals("adaptive", on.getJSONObject("thinking").getString("type"))
        assertFalse(on.has("output_config"))
        val off = ChatWire.body(model("anthropic", "https://api.anthropic.com/v1", "claude-haiku-5-5", ThinkingMode.OFF), plain, false)
        assertEquals("disabled", off.getJSONObject("thinking").getString("type"))
        assertFalse(off.has("output_config"))
        val defaults = ChatWire.body(model("anthropic", "https://api.anthropic.com/v1", "claude-haiku-5-5"), plain, false)
        assertFalse(defaults.has("thinking"))
        assertFalse(defaults.has("output_config"))
        assertEquals(listOf(ThinkingMode.DEFAULT), ThinkingFields.options(model("opencode-go", goBase, "qwen4-max")))
        assertTrue(ThinkingMode.HIGH in ThinkingFields.options(go))
    }

    @Test fun completeReplyKeepsTextThinkingAndSkipsEmptyContinuation() {
        val body = """{"content":[{"type":"thinking","thinking":"先想","signature":"s-1"},{"type":"text","text":"好的"}],"stop_reason":"end_turn","usage":{"input_tokens":5,"output_tokens":2}}"""
        val success = complete(anthropic, plain, body).first as TextChatResult.Success
        assertEquals("好的", success.text)
        assertEquals("先想", success.displayReasoning)
        assertNull(success.continuation)
    }

    @Test fun thinkingWithToolUseIsReturnedFirstOnTheNextTurn() {
        val reply = """{"content":[{"type":"thinking","thinking":"要发语音","signature":"sig-A"},{"type":"tool_use","id":"toolu_A1","name":"send_short_voice","input":{"segments":[]}}],"stop_reason":"tool_use"}"""
        val request = plain.copy(tools = listOf(OrderedChatReply.definition))
        val first = complete(anthropic, request, reply).first as TextChatResult.Success
        assertEquals(OrderedChatReply.TOOL_NAME, first.toolCalls.single().name)
        assertEquals("要发语音", first.displayReasoning)
        val followUp = request.copy(messages = request.messages + listOf(
            WireMessage("assistant", "", toolCalls = first.toolCalls, continuation = first.continuation),
            WireMessage("tool", "ok", toolCallId = "toolu_A1", name = OrderedChatReply.TOOL_NAME)
        ))
        val assistant = blocks(ChatWire.body(anthropic, followUp, false).getJSONArray("messages").getJSONObject(1))
        assertEquals("thinking", assistant.getJSONObject(0).getString("type"))
        assertEquals("sig-A", assistant.getJSONObject(0).getString("signature"))
        assertEquals("tool_use", assistant.getJSONObject(1).getString("type"))
    }

    @Test fun stopReasonsAndSecretChecksAreRejectedWithTheirReason() {
        val truncated = complete(anthropic, plain, """{"content":[{"type":"text","text":"写到一半"}],"stop_reason":"max_tokens"}""").first as TextChatResult.Failure
        assertEquals(ChatFailure.TRUNCATED, truncated.reason)
        assertTrue(truncated.detail, truncated.detail.contains("stop_reason=max_tokens") && truncated.detail.contains("256"))
        val refused = complete(anthropic, plain, """{"content":[],"stop_reason":"refusal"}""").first as TextChatResult.Failure
        assertEquals(ChatFailure.CONTENT_FILTERED, refused.reason)
        assertTrue(refused.detail.contains("stop_reason=refusal"))
        val paused = complete(anthropic, plain, """{"content":[{"type":"text","text":"稍等"}],"stop_reason":"pause_turn"}""").first as TextChatResult.Failure
        assertEquals(ChatFailure.FORMAT, paused.reason)
        assertTrue(paused.detail.contains("stop_reason=pause_turn"))
        val leakedThinking = complete(anthropic, plain, """{"content":[{"type":"thinking","thinking":"泄露 $key","signature":"s"},{"type":"text","text":"好"}],"stop_reason":"end_turn"}""").first
        assertEquals(ChatFailure.FORMAT, (leakedThinking as TextChatResult.Failure).reason)
        val leakedText = complete(anthropic, plain, """{"content":[{"type":"text","text":"好 $key"}],"stop_reason":"end_turn"}""").first
        assertEquals(ChatFailure.FORMAT, (leakedText as TextChatResult.Failure).reason)
        assertFalse(leakedText.detail.contains(key))
    }

    @Test fun toolUseIsRefusedWhenNoToolWasOfferedOrTheNameIsNotAllowed() {
        val call = """{"content":[{"type":"tool_use","id":"toolu_X","name":"send_short_voice","input":{}}],"stop_reason":"tool_use"}"""
        assertEquals(ChatFailure.TOOLS_UNAVAILABLE, (complete(anthropic, plain, call).first as TextChatResult.Failure).reason)
        val wrongName = """{"content":[{"type":"tool_use","id":"toolu_X","name":"shell","input":{}}],"stop_reason":"tool_use"}"""
        assertEquals(ChatFailure.FORMAT, (complete(anthropic, plain.copy(tools = listOf(OrderedChatReply.definition)), wrongName).first as TextChatResult.Failure).reason)
    }

    @Test fun streamedTextAndThinkingAssembleIntoOneReply() {
        val (result, events, _) = stream(anthropic, plain, textStream)
        val success = result as TextChatResult.Success
        assertEquals("你好，世界", success.text)
        assertEquals("想一想", success.displayReasoning)
        assertEquals("你好，世界", events.filterIsInstance<TextStreamEvent.Content>().joinToString("") { it.text })
        assertEquals("想一想", events.filterIsInstance<TextStreamEvent.Reasoning>().joinToString("") { it.text })
    }

    @Test fun streamedToolInputAssemblesAndKeepsSignedThinkingForTheNextTurn() {
        val request = plain.copy(tools = listOf(OrderedChatReply.definition))
        val (result, _, _) = stream(anthropic, request, toolStream)
        val success = result as TextChatResult.Success
        assertEquals(OrderedChatReply.TOOL_NAME, success.toolCalls.single().name)
        assertEquals("toolu_T1", success.toolCalls.single().id)
        assertEquals("""{"segments":[]}""", success.toolCalls.single().arguments)
        val followUp = request.copy(messages = request.messages + listOf(
            WireMessage("assistant", "", toolCalls = success.toolCalls, continuation = success.continuation),
            WireMessage("tool", "ok", toolCallId = "toolu_T1", name = OrderedChatReply.TOOL_NAME)
        ))
        val assistant = blocks(ChatWire.body(anthropic, followUp, false).getJSONArray("messages").getJSONObject(1))
        assertEquals("sig-T", assistant.getJSONObject(0).getString("signature"))
        assertEquals("tool_use", assistant.getJSONObject(1).getString("type"))
    }

    @Test fun streamErrorsAndTruncationStayVisibleAsFailures() {
        val error = stream(anthropic, plain, sse(event("error", """{"type":"error","error":{"type":"overloaded_error","message":"Overloaded"}}"""))).first
        assertEquals(ChatFailure.REJECTED, (error as TextChatResult.Failure).reason)
        val unfinished = stream(anthropic, plain, sse(
            event("message_start", """{"type":"message_start","message":{"usage":{"input_tokens":1,"output_tokens":1}}}"""),
            event("content_block_start", """{"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}"""),
            event("content_block_delta", """{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"半"}}""")
        )).first
        assertEquals(ChatFailure.TRUNCATED, (unfinished as TextChatResult.Failure).reason)
        val capped = stream(anthropic, plain, sse(
            event("content_block_start", """{"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}"""),
            event("content_block_delta", """{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"写到"}}"""),
            event("content_block_stop", """{"type":"content_block_stop","index":0}"""),
            event("message_delta", """{"type":"message_delta","delta":{"stop_reason":"max_tokens"}}"""),
            event("message_stop", """{"type":"message_stop"}""")
        )).first as TextChatResult.Failure
        assertEquals(ChatFailure.TRUNCATED, capped.reason)
        assertTrue(capped.detail, capped.detail.contains("256"))
    }

    @Test fun usageFromBothReplyShapesReachesTheJournal() {
        val journal = DiagnosticJournal(tmp.newFolder(), "anthropic-usage")
        Diagnostics.installForTest(journal)
        try {
            complete(anthropic, plain, """{"content":[{"type":"text","text":"好"}],"stop_reason":"end_turn","usage":{"input_tokens":10,"output_tokens":2,"cache_read_input_tokens":4,"cache_creation_input_tokens":3}}""")
            stream(anthropic, plain, textStream)
            val rows = journal.export(false).decodeToString().lineSequence().filter { it.isNotBlank() }
                .map { JsonParser.parseString(it).asJsonObject }.filter { it["event"]?.asString == "http.usage" }
                .map { it["data"].asJsonObject.entrySet().associate { (name, value) -> name to value.asLong } }.toList()
            assertEquals(listOf(
                mapOf("input_count" to 10L, "output_count" to 2L, "cache_read_count" to 4L, "cache_write_count" to 3L),
                mapOf("input_count" to 12L, "output_count" to 9L)
            ), rows)
        } finally {
            Diagnostics.installForTest(null)
            journal.close()
        }
    }

    @Test fun videoFramesAreAllowedWhileEmptyRowsAndPlainContinuationStaySafe() {
        val frameFile = tmp.newFile("frame.jpg").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val frame = WireImage.videoFrame(frameFile, "视频第 1 帧")
        val frameRequest = TextChatRequest(listOf(WireMessage("user", "看看视频画面", images = listOf(frame))), outputLimit = 256)
        val ok = complete(anthropic, frameRequest, """{"content":[{"type":"text","text":"看到了"}],"stop_reason":"end_turn"}""").first
        assertEquals("看到了", (ok as TextChatResult.Success).text)

        val plainContinuation = TextChatRequest(listOf(
            WireMessage("user", "你好"),
            WireMessage("assistant", "先调用", toolCalls = listOf(ChatToolCall("toolu_1", OrderedChatReply.TOOL_NAME, "{}")),
                continuation = ProviderContinuation("plain-openai-reasoning")),
            WireMessage("tool", "ok", toolCallId = "toolu_1", name = OrderedChatReply.TOOL_NAME)
        ), tools = listOf(OrderedChatReply.definition), outputLimit = 256)
        val rows = ChatWire.body(anthropic, plainContinuation, false).getJSONArray("messages")
        assertEquals(listOf("user", "assistant", "user"), roles(rows))
        for (i in 0 until rows.length()) assertTrue(blocks(rows.getJSONObject(i)).length() > 0)

        val afterFinish = sse(
            event("content_block_start", """{"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}"""),
            event("content_block_delta", """{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"好"}}"""),
            event("content_block_stop", """{"type":"content_block_stop","index":0}"""),
            event("message_delta", """{"type":"message_delta","delta":{"stop_reason":"end_turn"}}"""),
            event("content_block_delta", """{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"尾"}}"""),
            event("message_stop", """{"type":"message_stop"}""")
        )
        assertEquals(ChatFailure.STREAM_PROTOCOL, (stream(anthropic, plain, afterFinish).first as TextChatResult.Failure).reason)

        val unexpectedVoice = sse(
            event("content_block_start", """{"type":"content_block_start","index":0,"content_block":{"type":"tool_use","id":"toolu_v","name":"send_short_voice","input":{}}}"""),
            event("message_stop", """{"type":"message_stop"}""")
        )
        val voiceReject = stream(anthropic, plain, unexpectedVoice).first as TextChatResult.Failure
        assertEquals(ChatFailure.TOOLS_UNAVAILABLE, voiceReject.reason)
        assertTrue(voiceReject.rejectedVoiceCall)
    }

    @Test fun streamingSecretInTextStopsBeforeEmittingContentEvent() {
        val leaked = sse(
            event("content_block_start", """{"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}"""),
            event("content_block_delta", """{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"密钥是 $key\n\n"}}"""),
            event("content_block_stop", """{"type":"content_block_stop","index":0}"""),
            event("message_delta", """{"type":"message_delta","delta":{"stop_reason":"end_turn"}}"""),
            event("message_stop", """{"type":"message_stop"}""")
        )
        val (result, events, _) = stream(anthropic, plain, leaked)
        assertEquals(ChatFailure.FORMAT, (result as TextChatResult.Failure).reason)
        assertTrue(events.filterIsInstance<TextStreamEvent.Content>().none { it.text.contains(key) })
    }

    @Test fun directorFieldsStayOptionalInAnthropicInputSchema(){
        val director=VoiceDirectorConfig(true,"",null)
        val request=plain.copy(tools=listOf(OrderedChatReply.definition(director),SendSticker.definition(true,director)))
        val body=AnthropicWire.body(anthropic,request,false)
        val tools=body.getJSONArray("tools")
        assertEquals(2,tools.length())
        for(i in 0 until tools.length()){
            val tool=tools.getJSONObject(i)
            val schema=tool.getJSONObject("input_schema")
            val items=schema.getJSONObject("properties").getJSONObject("segments").getJSONObject("items")
            val props=items.getJSONObject("properties")
            assertTrue(props.has("tone"));assertTrue(props.has("guidance"))
            assertEquals("string",props.getJSONObject("tone").getString("type"))
            assertEquals("number",props.getJSONObject("guidance").getString("type"))
            val req=items.getJSONArray("required")
            assertFalse((0 until req.length()).any{req.getString(it)=="tone"||req.getString(it)=="guidance"})
        }
        // Disabled director keeps the original schema without tone/guidance.
        val plainBody=AnthropicWire.body(anthropic,plain.copy(tools=listOf(OrderedChatReply.definition)),false)
        val originalProps=plainBody.getJSONArray("tools").getJSONObject(0).getJSONObject("input_schema")
            .getJSONObject("properties").getJSONObject("segments").getJSONObject("items").getJSONObject("properties")
        assertFalse(originalProps.has("tone"));assertFalse(originalProps.has("guidance"))
    }

    @Test fun multiStepToolTurnAnchorsTurnContextAndPreservesExactSignedBlocks() {
        val timeNote = WireMessage("system", "[当前时间] 2026年12月11日 星期五 11:00", turnContext = true)
        val step0 = TextChatRequest(listOf(
            WireMessage("system", "系统规则"),
            WireMessage("user", "帮我查记忆"),
            timeNote
        ), tools = listOf(OrderedChatReply.definition), outputLimit = 256)
        val step0Body = ChatWire.body(anthropic, step0, false)

        val interleavedReply = """{"content":[
            {"type":"thinking","thinking":"先查一下","signature":"sig-1"},
            {"type":"text","text":"我看看\n"},
            {"type":"thinking","thinking":"再确认","signature":"sig-2"},
            {"type":"tool_use","id":"toolu_m1","name":"send_short_voice","input":{"segments":[]}}
        ],"stop_reason":"tool_use"}"""
        val first = complete(anthropic, step0, interleavedReply).first as TextChatResult.Success
        assertNotNull(first.continuation)

        // CompanionPrompt.forSend places turnContext after the tool result; Anthropic must keep it before the signed assistant turn.
        val step1 = step0.copy(messages = listOf(
            WireMessage("system", "系统规则"),
            WireMessage("user", "帮我查记忆"),
            WireMessage("assistant", first.text, toolCalls = first.toolCalls, continuation = first.continuation),
            WireMessage("tool", """{"ok":true}""", toolCallId = "toolu_m1", name = OrderedChatReply.TOOL_NAME),
            timeNote
        ))
        val step1Body = ChatWire.body(anthropic, step1, false)
        assertEquals(step0Body.getString("system"), step1Body.getString("system"))
        val rows0 = step0Body.getJSONArray("messages")
        val rows1 = step1Body.getJSONArray("messages")
        assertEquals(rows0.getJSONObject(0).toString(), rows1.getJSONObject(0).toString())
        assertEquals(listOf("user", "assistant", "user"), roles(rows1))
        val assistantBlocks = blocks(rows1.getJSONObject(1))
        assertEquals(listOf("thinking", "text", "thinking", "tool_use"), (0 until assistantBlocks.length()).map { assistantBlocks.getJSONObject(it).getString("type") })
        assertEquals("sig-1", assistantBlocks.getJSONObject(0).getString("signature"))
        assertEquals("我看看\n", assistantBlocks.getJSONObject(1).getString("text"))
        assertEquals("sig-2", assistantBlocks.getJSONObject(2).getString("signature"))
        assertEquals("toolu_m1", assistantBlocks.getJSONObject(3).getString("id"))
        val toolResultBlocks = blocks(rows1.getJSONObject(2))
        assertEquals(1, toolResultBlocks.length())
        assertEquals("tool_result", toolResultBlocks.getJSONObject(0).getString("type"))
    }

    @Test fun unclosedContentBlockAndContextWindowStopReasonAreHandledExplicitly() {
        val missingStop = sse(
            event("content_block_start", """{"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}"""),
            event("content_block_delta", """{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"未关闭"}}"""),
            event("message_delta", """{"type":"message_delta","delta":{"stop_reason":"end_turn"}}"""),
            event("message_stop", """{"type":"message_stop"}""")
        )
        assertEquals(ChatFailure.STREAM_PROTOCOL, (stream(anthropic, plain, missingStop).first as TextChatResult.Failure).reason)

        val completeWindow = complete(anthropic, plain, """{"content":[{"type":"text","text":"满窗"}],"stop_reason":"model_context_window_exceeded"}""").first as TextChatResult.Failure
        assertEquals(ChatFailure.TRUNCATED, completeWindow.reason)
        assertTrue(completeWindow.detail.contains("上下文窗口上限"))

        val streamWindow = sse(
            event("content_block_start", """{"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}"""),
            event("content_block_delta", """{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"满窗"}}"""),
            event("content_block_stop", """{"type":"content_block_stop","index":0}"""),
            event("message_delta", """{"type":"message_delta","delta":{"stop_reason":"model_context_window_exceeded"}}"""),
            event("message_stop", """{"type":"message_stop"}""")
        )
        val streamWindowRes = stream(anthropic, plain, streamWindow).first as TextChatResult.Failure
        assertEquals(ChatFailure.TRUNCATED, streamWindowRes.reason)
        assertTrue(streamWindowRes.detail.contains("上下文窗口上限"))
    }
}
