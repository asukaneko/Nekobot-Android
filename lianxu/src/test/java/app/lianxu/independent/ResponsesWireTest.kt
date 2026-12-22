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

/** OpenAI Responses wire checked with local bodies and fake connections only. Nothing is sent to a real service. */
class ResponsesWireTest {
    @get:Rule val tmp = TemporaryFolder()
    private val key = "synthetic-responses-key-0001"
    private val goBase = "https://opencode.ai/inference/go/openai/v1"
    private val go = ModelConfig("go", "合成", "opencode-go", goBase, "muse-spark-1.2-contributor", 64000, 4096)
    private val custom = ModelConfig("c", "合成", "custom-responses", "https://relay.example.com/v1", "relay-model", 64000, 4096)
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

    private fun model(provider: String, base: String, id: String, mode: ThinkingMode = ThinkingMode.DEFAULT) =
        ModelConfig("m", "合成", provider, base, id, 64000, 4096, thinkingMode = mode.key)

    private val okReply = """{"id":"resp_1","status":"completed","output":[{"type":"message","role":"assistant","content":[{"type":"output_text","text":"好的"}]}]}"""

    private fun sse(vararg events: String) = events.joinToString("") { "$it\n\n" }
    private fun event(name: String, data: String) = "event: $name\ndata: $data"

    private fun completedRaw(text: String = "好的", reasoning: String = ""): String {
        val out = JSONArray()
        if (reasoning.isNotEmpty()) out.put(JSONObject().put("type", "reasoning").put("summary", JSONArray().put(JSONObject().put("type", "summary_text").put("text", reasoning))))
        out.put(JSONObject().put("type", "message").put("role", "assistant").put("content", JSONArray().put(JSONObject().put("type", "output_text").put("text", text))))
        return JSONObject().put("id", "resp_1").put("status", "completed").put("output", out).toString()
    }

    private fun textStream(text: String = "你好，世界", reasoning: String = "想一想"): String {
        val inner = JSONObject().put("id", "resp_9").put("status", "completed").put("output", JSONArray().apply {
            if (reasoning.isNotEmpty()) put(JSONObject().put("type", "reasoning").put("summary", JSONArray().put(JSONObject().put("type", "summary_text").put("text", reasoning))))
            put(JSONObject().put("type", "message").put("role", "assistant").put("content", JSONArray().put(JSONObject().put("type", "output_text").put("text", text))))
        }).put("usage", JSONObject().put("input_tokens", 12).put("output_tokens", 9).put("input_tokens_details", JSONObject().put("cached_tokens", 4)))
        val done = JSONObject().put("type", "response.completed").put("response", inner).toString()
        return sse(
            event("response.created", """{"type":"response.created","response":{"id":"resp_9"}}"""),
            event("response.in_progress", """{"type":"response.in_progress","response":{"id":"resp_9"}}"""),
            event("response.output_item.added", """{"type":"response.output_item.added","output_index":0,"item":{"type":"reasoning"}}"""),
            event("response.reasoning_summary_text.delta", """{"type":"response.reasoning_summary_text.delta","output_index":0,"delta":"$reasoning"}"""),
            event("response.output_item.added", """{"type":"response.output_item.added","output_index":1,"item":{"type":"message","role":"assistant"}}"""),
            event("response.content_part.added", """{"type":"response.content_part.added","output_index":1,"content_index":0,"part":{"type":"output_text"}}"""),
            event("response.output_text.delta", """{"type":"response.output_text.delta","output_index":1,"content_index":0,"delta":"$text"}"""),
            event("response.completed", done)
        )
    }

    @Test fun routesOnlyTheResponsesWireToResponses() {
        assertEquals(ChatWireProtocol.OPENAI_RESPONSES, ChatWireProtocol.of(model("custom-responses", "https://relay.example.com/v1", "any")))
        for (id in listOf("muse-spark-1.2-contributor", "muse-spark-1.3-contributor", "muse-ember-1.1-free", "subq-savant-1.4-free", "gpt-5.6-luna", "gpt-6-luna", "grok-4.7")) {
            assertEquals(id, ChatWireProtocol.OPENAI_RESPONSES, ChatWireProtocol.of(model("opencode-go", goBase, id)))
        }
        for (id in listOf("deepseek-v4.1-flash", "glm-5.3")) {
            assertEquals(id, ChatWireProtocol.OPENAI_CHAT, ChatWireProtocol.of(model("opencode-go", goBase, id)))
        }
        for (id in listOf("claude-haiku-5-5", "qwen4-max")) {
            assertEquals(id, ChatWireProtocol.ANTHROPIC_MESSAGES, ChatWireProtocol.of(model("opencode-go", goBase, id)))
        }
        assertEquals(ChatWireProtocol.ANTHROPIC_MESSAGES, ChatWireProtocol.of(model("opencode-go", goBase, "claude-haiku-5-5")))
        assertEquals(ChatWireProtocol.OPENAI_CHAT, ChatWireProtocol.of(model("custom", "https://example.invalid/v1", "muse-spark-1.2-contributor")))
        assertEquals(ChatWireProtocol.OPENAI_CHAT, ChatWireProtocol.of(model("openai", "https://api.openai.com/v1", "gpt-4o-mini")))
    }

    @Test fun goKeepsTheSavedBaseAndMapsOnlyTheResponsesEndpoint() {
        assertEquals(goBase, go.baseUrl)
        assertTrue(ProviderRequestMetadata.verifiedGoBase(go.baseUrl))
        assertEquals("https://opencode.ai/inference/go/openai/v1/responses", ChatWire.endpoint(go))
        assertEquals("$goBase/chat/completions", ChatWire.endpoint(model("opencode-go", goBase, "glm-5.3")))
    }

    @Test fun responsesUrlsNormalizeOfficialAndRelayRoots() {
        assertEquals("https://relay.example.com/v1/responses", ResponsesWire.responsesUrl("https://relay.example.com"))
        assertEquals("https://relay.example.com/v1/responses", ResponsesWire.responsesUrl("https://relay.example.com/v1"))
        assertEquals("https://relay.example.com/v1/responses", ResponsesWire.responsesUrl("https://relay.example.com/v1/responses"))
        assertEquals("https://relay.example.com/custom/responses", ResponsesWire.responsesUrl("https://relay.example.com/custom/responses"))
        assertEquals("https://relay.example.com/v1/models", ResponsesWire.modelsUrl("https://relay.example.com"))
        assertEquals("https://relay.example.com/v1/models", ResponsesWire.modelsUrl("https://relay.example.com/v1"))
        assertEquals("https://relay.example.com/v1/models", ResponsesWire.modelsUrl("https://relay.example.com/v1/responses"))
    }

    @Test fun goRouteUsesBearerWithSessionHeadersAndCustomUsesBearerOnly() {
        val request = plain.copy(conversationId = ProviderRequestMetadata.conversation("role-a"))
        val (_, goReply) = complete(go, request, okReply)
        assertEquals("https://opencode.ai/inference/go/openai/v1/responses", goReply.url.toString())
        assertEquals("Bearer $key", goReply.headers["Authorization"])
        assertEquals(ProviderRequestMetadata.USER_AGENT, goReply.headers["User-Agent"])
        assertEquals(request.conversationId, goReply.headers["x-opencode-session"])
        val (_, relayReply) = complete(custom, plain, okReply)
        assertEquals("https://relay.example.com/v1/responses", relayReply.url.toString())
        assertEquals("Bearer $key", relayReply.headers["Authorization"])
        assertFalse(relayReply.headers.containsKey("User-Agent"))
        assertFalse(relayReply.headers.containsKey("x-opencode-session"))
    }

    @Test fun unverifiedGoResponsesNeverOpensAConnection() {
        var opened = 0
        val client = HttpsTextChatClient(HttpsConnectionFactory { url -> opened++; Reply(url, 200, okReply, "application/json") })
        val config = model("opencode-go", "https://example.invalid/v1", "muse-spark-1.2-contributor")
        val result = runBlocking { client.complete(config, key, plain) } as TextChatResult.Failure
        assertEquals(ChatFailure.GO_ENDPOINT_UNVERIFIED, result.reason)
        assertEquals(0, opened)
    }

    @Test fun videoOriginalsAreRefusedWhileFramesPassThrough() {
        val file = tmp.newFile("clip.mp4").apply { writeBytes(ByteArray(64) { 7 }) }
        val request = TextChatRequest(listOf(WireMessage("user", "看视频", videos = listOf(WireVideo("video/mp4", file, "")))), outputLimit = 256)
        var opened = 0
        val client = HttpsTextChatClient(HttpsConnectionFactory { url -> opened++; Reply(url, 200, okReply, "application/json") })
        val result = runBlocking { client.complete(go, key, request) } as TextChatResult.Failure
        assertEquals(ChatFailure.VIDEO_PREPARATION, result.reason)
        assertEquals(0, opened)
        val frameFile = tmp.newFile("frame.jpg").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val frame = WireImage.videoFrame(frameFile, "视频第 1 帧")
        val frameRequest = TextChatRequest(listOf(WireMessage("user", "看看视频画面", images = listOf(frame))), outputLimit = 256)
        val ok = complete(go, frameRequest, okReply).first as TextChatResult.Success
        assertEquals("好的", ok.text)
    }

    @Test fun bodyHasStoreFalseInstructionsInputAndNoForbiddenFields() {
        val request = TextChatRequest(listOf(WireMessage("system", "系统一"), WireMessage("system", "系统二"), WireMessage("user", "请返回 JSON")), outputLimit = 256, jsonObject = true)
        val body = ChatWire.body(custom, request, stream = true)
        assertEquals("relay-model", body.getString("model"))
        assertEquals(256, body.getInt("max_output_tokens"))
        assertTrue(body.getBoolean("stream"))
        assertEquals(false, body.getBoolean("store"))
        assertEquals("系统一\n\n系统二", body.getString("instructions"))
        val input = body.getJSONArray("input")
        assertEquals("user", input.getJSONObject(0).getString("role"))
        // 空白 thinkingCustom 的 custom-responses 绝不注入 reasoning：gpt-4o / gpt-4.1 这类非推理模型会直接 400。
        for (field in listOf("messages", "max_tokens", "max_completion_tokens", "response_format", "reasoning_effort", "enable_thinking", "thinking", "output_config", "reasoning")) {
            assertFalse(field, body.has(field))
        }
        val emptyInstructions = ChatWire.body(custom, plain, false)
        assertFalse(emptyInstructions.has("instructions"))
        assertEquals(false, emptyInstructions.getBoolean("store"))
    }

    @Test fun toolDefinitionsUseFlatFunctionShape() {
        val request = plain.copy(tools = listOf(OrderedChatReply.definition))
        val body = ChatWire.body(custom, request, false)
        val tool = body.getJSONArray("tools").getJSONObject(0)
        assertEquals("function", tool.getString("type"))
        assertEquals(OrderedChatReply.TOOL_NAME, tool.getString("name"))
        assertEquals(false, tool.getBoolean("strict"))
        assertEquals("object", tool.getJSONObject("parameters").getString("type"))
        assertFalse(tool.has("function"))
        assertFalse(tool.has("input_schema"))
        assertEquals("auto", body.getString("tool_choice"))
        assertEquals("reasoning.encrypted_content", body.getJSONArray("include").getString(0))
    }

    @Test fun toolCallsBecomeFunctionCallsAndResultsLeadNextTurn() {
        val call = ChatToolCall("call_01", OrderedChatReply.TOOL_NAME, """{"segments":[]}""")
        val request = TextChatRequest(listOf(
            WireMessage("user", "帮我发一句"),
            WireMessage("assistant", "先说一声", toolCalls = listOf(call)),
            WireMessage("tool", "已发送", toolCallId = "call_01", name = OrderedChatReply.TOOL_NAME),
            WireMessage("user", "然后呢")
        ), tools = listOf(OrderedChatReply.definition), outputLimit = 256)
        val body = ChatWire.body(custom, request, false)
        val input = body.getJSONArray("input")
        val assistantMessage = (0 until input.length()).map { input.getJSONObject(it) }.first { it.optString("role") == "assistant" }
        assertEquals("先说一声", assistantMessage.getString("content"))
        val functionCall = (0 until input.length()).map { input.getJSONObject(it) }.first { it.optString("type") == "function_call" }
        assertEquals("call_01", functionCall.getString("call_id"))
        assertEquals(OrderedChatReply.TOOL_NAME, functionCall.getString("name"))
        val output = (0 until input.length()).map { input.getJSONObject(it) }.first { it.optString("type") == "function_call_output" }
        assertEquals("call_01", output.getString("call_id"))
        assertEquals("已发送", output.getString("output"))
    }

    @Test fun multiStepToolTurnAnchorsTurnContextAndPreservesEncryptedReasoning() {
        val timeNote = WireMessage("system", "[当前时间] 2026年12月11日 星期五 11:00", turnContext = true)
        val step0 = TextChatRequest(listOf(WireMessage("system", "系统规则"), WireMessage("user", "帮我查记忆"), timeNote), tools = listOf(OrderedChatReply.definition), outputLimit = 256)
        val step0Body = ChatWire.body(custom, step0, false)
        assertEquals("系统规则", step0Body.getString("instructions"))
        val firstInput = step0Body.getJSONArray("input")
        assertEquals("user", firstInput.getJSONObject(0).getString("role"))

        val interleaved = """{"id":"resp_2","status":"completed","output":[
            {"type":"reasoning","id":"rs_1","encrypted_content":"enc-1","summary":[{"type":"summary_text","text":"先查一下"}]},
            {"type":"message","id":"msg_1","status":"completed","phase":"commentary","role":"assistant","content":[{"type":"output_text","text":"我看看","annotations":[]}]},
            {"type":"reasoning","id":"rs_2","encrypted_content":"enc-2","summary":[{"type":"summary_text","text":"再确认"}]},
            {"type":"function_call","id":"fc_1","call_id":"call_m1","name":"send_short_voice","arguments":"{}"}
        ]}"""
        val first = complete(custom, step0, interleaved).first as TextChatResult.Success
        assertNotNull(first.continuation)
        assertEquals("先查一下再确认", first.displayReasoning)

        val step1 = step0.copy(messages = listOf(
            WireMessage("system", "系统规则"),
            WireMessage("user", "帮我查记忆"),
            WireMessage("assistant", first.text, toolCalls = first.toolCalls, continuation = first.continuation),
            WireMessage("tool", """{"ok":true}""", toolCallId = "call_m1", name = OrderedChatReply.TOOL_NAME),
            timeNote
        ))
        val step1Body = ChatWire.body(custom, step1, false)
        assertEquals(step0Body.getString("instructions"), step1Body.getString("instructions"))
        val input = step1Body.getJSONArray("input")
        val types = (0 until input.length()).map { input.getJSONObject(it).optString("type").ifEmpty { input.getJSONObject(it).optString("role") } }
        assertEquals(listOf("user", "user", "reasoning", "message", "reasoning", "function_call", "function_call_output"), types)
        assertEquals("enc-1", input.getJSONObject(2).getString("encrypted_content"))
        assertEquals("commentary", input.getJSONObject(3).getString("phase"))
        assertEquals("msg_1", input.getJSONObject(3).getString("id"))
        assertEquals("enc-2", input.getJSONObject(4).getString("encrypted_content"))
        val visible = ResponsesWire.visibleInput(input)
        assertTrue((0 until visible.length()).none { visible.getJSONObject(it).optString("type") == "reasoning" })

        val plainContinuation = TextChatRequest(listOf(
            WireMessage("user", "你好"),
            WireMessage("assistant", "先调用", toolCalls = listOf(ChatToolCall("call_1", OrderedChatReply.TOOL_NAME, "{}")), continuation = ProviderContinuation("plain-openai-reasoning")),
            WireMessage("tool", "ok", toolCallId = "call_1", name = OrderedChatReply.TOOL_NAME)
        ), tools = listOf(OrderedChatReply.definition), outputLimit = 256)
        val rows = ChatWire.body(custom, plainContinuation, false).getJSONArray("input")
        assertTrue(rows.length() > 0)
    }

    @Test fun imagesStreamAsBase64WithExactByteCountsAndNoBinaryInDiagnostics() {
        val bytes = ByteArray(40_001) { (it * 31 % 251).toByte() }
        val request = TextChatRequest(listOf(WireMessage("user", "看看这张图", images = listOf(WireImage("image/jpeg", bytes, "一张照片")))), outputLimit = 256)
        val body = ChatWire.body(custom, request, false)
        val out = ByteArrayOutputStream()
        ChatWire.write(custom, body, request, out)
        val written = out.toByteArray()
        assertEquals(written.size.toLong(), ChatWire.requestSize(custom, request, false))
        val image = JSONObject(String(written, Charsets.UTF_8)).getJSONArray("input").getJSONObject(0).getJSONArray("content").getJSONObject(2)
        assertEquals("input_image", image.getString("type"))
        val url = image.getString("image_url")
        assertTrue(url.startsWith("data:image/jpeg;base64,"))
        assertEquals(Base64.getEncoder().encodeToString(bytes), url.removePrefix("data:image/jpeg;base64,"))
        val diagnostic = body.toString()
        assertFalse(diagnostic.contains(Base64.getEncoder().encodeToString(bytes.copyOf(96))))
        assertTrue(diagnostic.contains("图片数据已省略"))
    }

    @Test fun completeReplyKeepsTextThinkingAndSkipsEmptyContinuation() {
        val success = complete(custom, plain, completedRaw("好的", "先想")).first as TextChatResult.Success
        assertEquals("好的", success.text)
        assertEquals("先想", success.displayReasoning)
        assertNull(success.continuation)
    }

    @Test fun thinkingWithToolUseIsReturnedFirstOnTheNextTurn() {
        val reply = """{"id":"resp_3","status":"completed","output":[
            {"type":"reasoning","id":"rs_a","encrypted_content":"sig-A","summary":[{"type":"summary_text","text":"要发语音"}]},
            {"type":"function_call","call_id":"call_A1","name":"send_short_voice","arguments":"{}"}
        ]}"""
        val request = plain.copy(tools = listOf(OrderedChatReply.definition))
        val first = complete(custom, request, reply).first as TextChatResult.Success
        assertEquals(OrderedChatReply.TOOL_NAME, first.toolCalls.single().name)
        assertEquals("要发语音", first.displayReasoning)
        assertNotNull(first.continuation)
        val followUp = request.copy(messages = request.messages + listOf(
            WireMessage("assistant", "", toolCalls = first.toolCalls, continuation = first.continuation),
            WireMessage("tool", "ok", toolCallId = "call_A1", name = OrderedChatReply.TOOL_NAME)
        ))
        val input = ChatWire.body(custom, followUp, false).getJSONArray("input")
        assertEquals("reasoning", input.getJSONObject(1).optString("type"))
        assertEquals("sig-A", input.getJSONObject(1).getString("encrypted_content"))
        assertEquals("function_call", input.getJSONObject(2).optString("type"))
    }

    @Test fun statusAndSecretChecksAreRejectedWithTheirReason() {
        val truncated = complete(custom, plain, """{"id":"r","status":"incomplete","incomplete_details":{"reason":"max_output_tokens"},"output":[]}""").first as TextChatResult.Failure
        assertEquals(ChatFailure.TRUNCATED, truncated.reason)
        assertTrue(truncated.detail.contains("256"))
        val filtered = complete(custom, plain, """{"id":"r","status":"incomplete","incomplete_details":{"reason":"content_filter"},"output":[]}""").first as TextChatResult.Failure
        assertEquals(ChatFailure.CONTENT_FILTERED, filtered.reason)
        val otherIncomplete = complete(custom, plain, """{"id":"r","status":"incomplete","incomplete_details":{"reason":"other"},"output":[]}""").first as TextChatResult.Failure
        assertEquals(ChatFailure.FORMAT, otherIncomplete.reason)
        val failed = complete(custom, plain, """{"id":"r","status":"failed","output":[],"error":{"message":"bad"}}}""").first as TextChatResult.Failure
        assertEquals(ChatFailure.REJECTED, failed.reason)
        val unknown = complete(custom, plain, """{"id":"r","status":"queued","output":[]}""").first as TextChatResult.Failure
        assertEquals(ChatFailure.FORMAT, unknown.reason)
        val refused = complete(custom, plain, """{"id":"r","status":"completed","output":[{"type":"message","role":"assistant","content":[{"type":"refusal","refusal":"no"}]}]}""").first as TextChatResult.Failure
        assertEquals(ChatFailure.CONTENT_FILTERED, refused.reason)
        val leaked = complete(custom, plain, completedRaw("好 $key")).first
        assertEquals(ChatFailure.FORMAT, (leaked as TextChatResult.Failure).reason)
        assertFalse(leaked.detail.contains(key))
    }

    @Test fun toolUseIsRefusedWhenNoToolWasOfferedOrTheNameIsNotAllowed() {
        val call = """{"id":"r","status":"completed","output":[{"type":"function_call","call_id":"call_X","name":"send_short_voice","arguments":"{}"}]}"""
        assertEquals(ChatFailure.TOOLS_UNAVAILABLE, (complete(custom, plain, call).first as TextChatResult.Failure).reason)
        val wrongName = """{"id":"r","status":"completed","output":[{"type":"function_call","call_id":"call_X","name":"shell","arguments":"{}"}]}"""
        assertEquals(ChatFailure.FORMAT, (complete(custom, plain.copy(tools = listOf(OrderedChatReply.definition)), wrongName).first as TextChatResult.Failure).reason)
    }

    @Test fun streamedTextAndThinkingAssembleIntoOneReply() {
        val (result, events, _) = stream(custom, plain, textStream())
        val success = result as TextChatResult.Success
        assertEquals("你好，世界", success.text)
        assertEquals("想一想", success.displayReasoning)
        assertEquals("你好，世界", events.filterIsInstance<TextStreamEvent.Content>().joinToString("") { it.text })
        assertEquals("想一想", events.filterIsInstance<TextStreamEvent.Reasoning>().joinToString("") { it.text })
    }

    @Test fun streamedToolInputAssemblesAndKeepsEncryptedReasoningForTheNextTurn() {
        val inner = JSONObject().put("id", "resp_t").put("status", "completed").put("output", JSONArray().apply {
            put(JSONObject().put("type", "reasoning").put("id", "rs_t").put("encrypted_content", "sig-T").put("summary", JSONArray().put(JSONObject().put("type", "summary_text").put("text", "要发语音"))))
            put(JSONObject().put("type", "function_call").put("call_id", "call_T1").put("name", "send_short_voice").put("arguments", """{"segments":[]}"""))
        })
        val terminal = JSONObject().put("type", "response.completed").put("response", inner).toString()
        val sseBody = sse(
            event("response.output_item.added", """{"type":"response.output_item.added","output_index":0,"item":{"type":"function_call","call_id":"call_T1","name":"send_short_voice"}}"""),
            event("response.function_call_arguments.delta", """{"type":"response.function_call_arguments.delta","output_index":0,"delta":"{\"segments\":"}"""),
            event("response.function_call_arguments.delta", """{"type":"response.function_call_arguments.delta","output_index":0,"delta":"[]}"}"""),
            event("response.reasoning_summary_text.delta", """{"type":"response.reasoning_summary_text.delta","output_index":1,"delta":"要发语音"}"""),
            event("response.completed", terminal)
        )
        val request = plain.copy(tools = listOf(OrderedChatReply.definition))
        val (result, _, _) = stream(custom, request, sseBody)
        val success = result as TextChatResult.Success
        assertEquals(OrderedChatReply.TOOL_NAME, success.toolCalls.single().name)
        assertEquals("call_T1", success.toolCalls.single().id)
        assertEquals("""{"segments":[]}""", success.toolCalls.single().arguments)
        assertNotNull(success.continuation)
    }

    @Test fun streamErrorsAndTruncationStayVisibleAsFailures() {
        val error = stream(custom, plain, sse(event("error", """{"type":"error","message":"Overloaded"}"""))).first
        assertEquals(ChatFailure.REJECTED, (error as TextChatResult.Failure).reason)
        val unfinished = stream(custom, plain, sse(
            event("response.created", """{"type":"response.created"}"""),
            event("response.output_text.delta", """{"type":"response.output_text.delta","output_index":0,"delta":"半"}""")
        )).first
        assertEquals(ChatFailure.TRUNCATED, (unfinished as TextChatResult.Failure).reason)
        val capped = sse(
            event("response.output_text.delta", """{"type":"response.output_text.delta","output_index":0,"delta":"写到"}"""),
            event("response.incomplete", """{"type":"response.incomplete","response":{"id":"r","status":"incomplete","incomplete_details":{"reason":"max_output_tokens"},"output":[]}}""")
        )
        val cappedRes = stream(custom, plain, capped).first as TextChatResult.Failure
        assertEquals(ChatFailure.TRUNCATED, cappedRes.reason)
        assertTrue(cappedRes.detail, cappedRes.detail.contains("256"))
    }

    @Test fun usageFromBothReplyShapesReachesTheJournal() {
        val journal = DiagnosticJournal(tmp.newFolder(), "responses-usage")
        Diagnostics.installForTest(journal)
        try {
            complete(custom, plain, """{"id":"r","status":"completed","output":[{"type":"message","role":"assistant","content":[{"type":"output_text","text":"好"}]}],"usage":{"input_tokens":10,"output_tokens":2,"input_tokens_details":{"cached_tokens":4}}}""")
            stream(custom, plain, textStream())
            val rows = journal.export(false).decodeToString().lineSequence().filter { it.isNotBlank() }
                .map { JsonParser.parseString(it).asJsonObject }.filter { it["event"]?.asString == "http.usage" }
                .map { it["data"].asJsonObject.entrySet().associate { (name, value) -> name to value.asLong } }.toList()
            assertEquals(listOf(mapOf("input_count" to 10L, "output_count" to 2L, "cache_read_count" to 4L), mapOf("input_count" to 12L, "output_count" to 9L, "cache_read_count" to 4L)), rows)
        } finally {
            Diagnostics.installForTest(null)
            journal.close()
        }
    }

    @Test fun streamingSecretInTextStopsBeforeEmittingContentEvent() {
        val innerLeak = JSONObject(JSONObject().put("id","r").put("status","completed").put("output",JSONArray().put(JSONObject().put("type","message").put("role","assistant").put("content",JSONArray().put(JSONObject().put("type","output_text").put("text","密钥是 $key"))))).toString())
        val leaked = sse(
            event("response.output_text.delta", """{"type":"response.output_text.delta","output_index":0,"delta":"密钥是 $key\n\n"}"""),
            event("response.completed", JSONObject().put("type","response.completed").put("response",innerLeak).toString())
        )
        val (result, events, _) = stream(custom, plain, leaked)
        assertEquals(ChatFailure.FORMAT, (result as TextChatResult.Failure).reason)
        assertTrue(events.filterIsInstance<TextStreamEvent.Content>().none { it.text.contains(key) })
    }

    @Test fun afterFinishDeltasAreRejectedAndDoneIsTolerated() {
        val inner = JSONObject(completedRaw("好"))
        val terminal = JSONObject().put("type","response.completed").put("response",inner).toString()
        val afterFinish = sse(
            event("response.completed", terminal),
            event("response.output_text.delta", """{"type":"response.output_text.delta","output_index":0,"delta":"尾"}""")
        )
        assertEquals(ChatFailure.STREAM_PROTOCOL, (stream(custom, plain, afterFinish).first as TextChatResult.Failure).reason)
        val withDone = textStream() + "data: [DONE]\n\n"
        val ok = stream(custom, plain, withDone).first as TextChatResult.Success
        assertEquals("你好，世界", ok.text)

        val unexpectedVoice = sse(
            event("response.output_item.added", """{"type":"response.output_item.added","output_index":0,"item":{"type":"function_call","call_id":"call_v","name":"send_short_voice"}}"""),
            event("response.completed", terminal)
        )
        val voiceReject = stream(custom, plain, unexpectedVoice).first as TextChatResult.Failure
        assertEquals(ChatFailure.TOOLS_UNAVAILABLE, voiceReject.reason)
        assertTrue(voiceReject.rejectedVoiceCall)
    }

    @Test fun thinkingEffortAndCustomProtectionFollowTheResponsesWire() {
        val high = ChatWire.body(model("opencode-go", goBase, "muse-spark-1.2-contributor", ThinkingMode.HIGH), plain, false)
        assertEquals("high", high.getJSONObject("reasoning").getString("effort"))
        assertEquals("auto", high.getJSONObject("reasoning").getString("summary"))
        assertFalse(high.has("reasoning_effort"))
        // 跟随默认强度也要请求思考摘要，否则 Responses 模型在聊天里永远看不到思考。
        val defaults = ChatWire.body(model("opencode-go", goBase, "muse-spark-1.2-contributor"), plain, false)
        val defaultReasoning = defaults.getJSONObject("reasoning")
        assertEquals("auto", defaultReasoning.getString("summary"))
        assertEquals(1, defaultReasoning.length())
        assertFalse(defaults.has("reasoning_effort"))
        // 空白 thinkingCustom 的 custom-responses 保持不写 reasoning。
        val blankCustom = ChatWire.body(model("custom-responses", "https://relay.example.com/v1", "relay-model"), plain, false)
        assertFalse(blankCustom.has("reasoning"))
        // 手写 thinkingCustom 原样发送。
        val handwritten = ChatWire.body(
            model("custom-responses", "https://relay.example.com/v1", "relay-model").copy(thinkingCustom = """{"reasoning":{"summary":"detailed"}}"""),
            plain, false
        )
        assertEquals("detailed", handwritten.getJSONObject("reasoning").getString("summary"))
        assertNull(ThinkingFields.customError("""{"reasoning":{"effort":"high"}}""", responses = true))
        assertNotNull(ThinkingFields.customError("""{"instructions":"x"}""", responses = true))
        assertNotNull(ThinkingFields.customError("""{"input":"x"}""", responses = true))
        assertNotNull(ThinkingFields.customError("""{"max_output_tokens":1}""", responses = true))
        assertNotNull(ThinkingFields.customError("""{"store":true}""", responses = true))
        assertNull(ThinkingFields.customError("""{"instructions":"x"}""", responses = false))
        assertTrue(validModelMetadata(ModelConfig("m","合成","custom-responses","https://relay.example.com/v1","m",thinkingMode=ThinkingMode.DEFAULT.key,thinkingCustom="""{"reasoning":{"effort":"high"}}""")))
        assertFalse(validModelMetadata(ModelConfig("m","合成","custom-responses","https://relay.example.com/v1","m",thinkingMode=ThinkingMode.DEFAULT.key,thinkingCustom="""{"store":true}""")))
        assertTrue(validModelMetadata(ModelConfig("m","合成","custom","https://example.invalid/v1","m",thinkingMode=ThinkingMode.DEFAULT.key,thinkingCustom="""{"store":true}""")))
    }

    @Test fun streamingWithoutDoneFlushesTrailingVisibilityAndHandlesRealWorldPayloads() {
        // 1. Trailing '<' buffered in StreamVisibleText must flush at response.completed even without [DONE].
        val inner = JSONObject().put("id", "r").put("status", "completed").put("error", JSONObject.NULL)
            .put("output", JSONArray().put(JSONObject().put("type", "message").put("role", "assistant")
                .put("content", JSONArray().put(JSONObject().put("type", "output_text").put("text", "你好<")))))
        val noDone = sse(
            event("response.created", """{"type":"response.created","error":null}"""),
            event("response.output_text.delta", """{"type":"response.output_text.delta","output_index":0,"delta":"你好<"}"""),
            event("response.completed", JSONObject().put("type", "response.completed").put("response", inner).toString())
        )
        val (res, events, _) = stream(custom, plain, noDone)
        assertEquals("你好<", (res as TextChatResult.Success).text)
        assertEquals("你好<", events.filterIsInstance<TextStreamEvent.Content>().joinToString("") { it.text })

        // 2. Malformed function_call arguments are rejected as FORMAT.
        val badArgs = """{"id":"r","status":"completed","output":[{"type":"function_call","call_id":"call_bad","name":"send_short_voice","arguments":"{broken"}]}"""
        assertEquals(ChatFailure.FORMAT, (complete(custom, plain.copy(tools = listOf(OrderedChatReply.definition)), badArgs).first as TextChatResult.Failure).reason)

        // 3. Tool output_index >= 8 (e.g. after reasoning + message items) and >256 KiB response.completed stay valid.
        val largeInstructions = "a".repeat(300_000)
        val largeResp = JSONObject().put("id", "r").put("status", "completed").put("instructions", largeInstructions)
            .put("output", JSONArray()
                .put(JSONObject().put("type", "reasoning").put("encrypted_content", JSONObject.NULL)
                    .put("summary", JSONArray())
                    .put("content", JSONArray().put(JSONObject().put("type", "reasoning_text").put("text", "内层思考"))))
                .put(JSONObject().put("type", "function_call").put("call_id", "call_9").put("name", OrderedChatReply.TOOL_NAME).put("arguments", """{"segments":[]}""")))
        val highIndexStream = sse(
            event("response.function_call_arguments.delta", """{"type":"response.function_call_arguments.delta","output_index":9,"delta":"{\"segments\":[]}"}"""),
            event("response.completed", JSONObject().put("type", "response.completed").put("response", largeResp).toString())
        )
        val highRes = stream(custom, plain.copy(tools = listOf(OrderedChatReply.definition)), highIndexStream).first as TextChatResult.Success
        assertEquals("内层思考", highRes.displayReasoning)
        assertNull(highRes.continuation)
        assertEquals("call_9", highRes.toolCalls.single().id)
    }

    @Test fun directorFieldsStayOptionalOnAllThreeWireSchemas(){
        val director=VoiceDirectorConfig(true,"",null)
        val request=plain.copy(tools=listOf(OrderedChatReply.definition(director),SendSticker.definition(true,director)))
        fun segmentProps(parameters:JSONObject):JSONObject=parameters.getJSONObject("properties")
            .getJSONObject("segments").getJSONObject("items").getJSONObject("properties")
        fun required(parameters:JSONObject):List<String>{
            val arr=parameters.getJSONObject("properties").getJSONObject("segments").getJSONObject("items").getJSONArray("required")
            return (0 until arr.length()).map{arr.getString(it)}
        }
        // 1) OpenAI Chat Completions (function wrapper)
        val chat=ImageWire.body(ModelConfig("c","合成","custom","https://example.invalid/v1","gpt-5"),request,false)
        val chatTools=chat.getJSONArray("tools")
        assertEquals(2,chatTools.length())
        for(i in 0 until chatTools.length()){
            val tool=chatTools.getJSONObject(i).getJSONObject("function")
            val params=tool.getJSONObject("parameters")
            assertTrue(segmentProps(params).has("tone"))
            assertTrue(segmentProps(params).has("guidance"))
            assertFalse(required(params).any{it=="tone"||it=="guidance"})
        }
        // 2) Responses wire (flat function tool with strict=false)
        val responses=ResponsesWire.body(ModelConfig("r","合成","custom-responses","https://relay.example.com/v1","m",64000,4096),request,false)
        val responseTools=responses.getJSONArray("tools")
        assertEquals(2,responseTools.length())
        for(i in 0 until responseTools.length()){
            val tool=responseTools.getJSONObject(i)
            assertFalse(tool.getBoolean("strict"))
            assertTrue(segmentProps(tool.getJSONObject("parameters")).has("tone"))
            assertTrue(segmentProps(tool.getJSONObject("parameters")).has("guidance"))
            assertFalse(required(tool.getJSONObject("parameters")).any{it=="tone"||it=="guidance"})
        }
        // 3) Anthropic Messages (input_schema)
        val anthropic=AnthropicWire.body(ModelConfig("a","合成","anthropic","https://api.anthropic.com/v1","claude-haiku-5-5"),request,false)
        val anthropicTools=anthropic.getJSONArray("tools")
        assertEquals(2,anthropicTools.length())
        for(i in 0 until anthropicTools.length()){
            val schema=anthropicTools.getJSONObject(i).getJSONObject("input_schema")
            assertTrue(segmentProps(schema).has("tone"))
            assertTrue(segmentProps(schema).has("guidance"))
            assertFalse(required(schema).any{it=="tone"||it=="guidance"})
        }
    }

    @Test fun reviewHardeningBlocksStatefulFieldsClampsMinTokensChecksDriftAndMapsErrors() {
        // P0 #1: conversation / previous_response_id blocked on custom-responses, allowed on legacy custom OpenAI.
        assertNotNull(ThinkingFields.customError("""{"conversation":"conv_1"}""", responses = true))
        assertNotNull(ThinkingFields.customError("""{"previous_response_id":"resp_1"}""", responses = true))
        assertNull(ThinkingFields.customError("""{"conversation":"conv_1"}""", responses = false))

        // P0 #2: plain historical assistant message uses canonical string content.
        val hist = TextChatRequest(listOf(WireMessage("user", "你好"), WireMessage("assistant", "我在"), WireMessage("user", "嗯")), outputLimit = 8)
        val histBody = ChatWire.body(custom, hist, false)
        assertEquals(16, histBody.getInt("max_output_tokens"))
        assertEquals("我在", histBody.getJSONArray("input").getJSONObject(1).getString("content"))

        // P1 #3: output_item.done supplements encrypted_content missing in response.completed.
        val doneStream = sse(
            event("response.output_item.done", """{"type":"response.output_item.done","output_index":0,"item":{"type":"reasoning","id":"rs_done","encrypted_content":"enc-done","summary":[]}}"""),
            event("response.completed", """{"type":"response.completed","response":{"id":"r","status":"completed","output":[{"type":"reasoning","id":"rs_done","summary":[]},{"type":"function_call","call_id":"call_d","name":"send_short_voice","arguments":"{\"segments\":[]}"}]}}""")
        )
        val doneRes = stream(custom, plain.copy(tools = listOf(OrderedChatReply.definition)), doneStream).first as TextChatResult.Success
        assertNotNull(doneRes.continuation)
        assertTrue(doneRes.continuation!!.wireValue().contains("enc-done"))

        // P1 #5: mismatched streamed output_text vs terminal response.completed is rejected.
        val mismatch = sse(
            event("response.output_text.delta", """{"type":"response.output_text.delta","output_index":0,"delta":"已展示A"}"""),
            event("response.completed", """{"type":"response.completed","response":{"id":"r","status":"completed","output":[{"type":"message","role":"assistant","content":[{"type":"output_text","text":"完全不同的B"}]}]}}""")
        )
        assertEquals(ChatFailure.STREAM_PROTOCOL, (stream(custom, plain, mismatch).first as TextChatResult.Failure).reason)

        // P1 #6: rate_limit_exceeded -> RATE_LIMIT, server_error -> SERVER (complete + SSE).
        val rateLimited = complete(custom, plain, """{"id":"r","status":"failed","error":{"code":"rate_limit_exceeded","message":"slow down"}}""").first as TextChatResult.Failure
        assertEquals(ChatFailure.RATE_LIMIT, rateLimited.reason)
        val serverErr = stream(custom, plain, sse(event("response.failed", """{"type":"response.failed","response":{"id":"r","status":"failed","error":{"code":"server_error"}}}"""))).first as TextChatResult.Failure
        assertEquals(ChatFailure.SERVER, serverErr.reason)
    }
}
