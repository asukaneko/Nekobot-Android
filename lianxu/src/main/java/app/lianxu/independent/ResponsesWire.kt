package app.lianxu.independent

import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream
import java.util.Base64
import java.util.Locale

/**
 * OpenAI Responses wire (`/v1/responses`). Requests are streamed (base64 images are never joined
 * into one string); a complete reply is checked as one response object. The streaming transport
 * rebuilds the same terminal object from its events and hands it to [parse], so both paths share
 * every secret, tool and stop-reason rule.
 */
internal object ResponsesWire {
    const val GO_RESPONSES_URL = "https://opencode.ai/inference/go/openai/v1/responses"
    private const val CONVERSATION_START = "（聊天开始）"

    fun goServesResponses(modelId: String): Boolean {
        val id = modelId.trim().lowercase(Locale.ROOT)
        if (id.startsWith("muse-spark-") || id.startsWith("muse-ember-") || id.startsWith("subq-savant-")) return true
        return id in setOf("gpt-5.6-luna", "gpt-6-luna", "grok-4.7")
    }

    fun responsesUrl(base: String): String {
        val root = base.trim().trimEnd('/')
        return when {
            root.endsWith("/responses") -> root
            root.endsWith("/v1") -> "$root/responses"
            else -> "$root/v1/responses"
        }
    }

    fun modelsUrl(base: String): String {
        val root = base.trim().trimEnd('/').removeSuffix("/responses")
        if (root.endsWith("/models")) return root
        return if (root.endsWith("/v1")) "$root/models" else "$root/v1/models"
    }

    fun endpoint(config: ModelConfig): String =
        if (config.providerId == "opencode-go") GO_RESPONSES_URL else responsesUrl(config.baseUrl)

    fun body(config: ModelConfig, request: TextChatRequest, stream: Boolean): JSONObject {
        val (instructions, input) = conversation(request.messages)
        return JSONObject().put("model", config.modelId).put("max_output_tokens", maxOf(request.outputLimit, 16))
            .put("stream", stream).put("store", false).apply {
                if (instructions.isNotEmpty()) put("instructions", instructions)
                put("input", input)
                if (request.tools.isNotEmpty()) {
                    val tools = JSONArray()
                    request.tools.forEach { tools.put(tool(it)) }
                    put("tools", tools).put("tool_choice", "auto")
                    put("include", JSONArray().put("reasoning.encrypted_content"))
                }
                ThinkingFields.apply(this, config)
            }
    }

    /** Diagnostics copy: reasoning/encrypted_content are private provider state and stay out of the journal. */
    fun visibleInput(input: JSONArray): JSONArray {
        val visible = JSONArray()
        for (i in 0 until input.length()) {
            val item = input.optJSONObject(i) ?: continue
            if (item.optString("type") == "reasoning") continue
            visible.put(item)
        }
        return visible
    }

    private fun conversation(messages: List<WireMessage>): Pair<String, JSONArray> {
        val leading = messages.takeWhile { it.role == "system" }
        val rest = messages.drop(leading.size).toMutableList()
        // CompanionPrompt.forSend moves turnContext after tool results on OpenAI routes; on Responses
        // anchor it back to the triggering user turn so the prefix before reasoning stays identical.
        if (rest.size >= 3 && rest.last().role == "system" && rest.last().turnContext) {
            val lastUser = rest.indexOfLast { it.role == "user" }
            if (lastUser in 0 until rest.lastIndex - 1 &&
                rest.subList(lastUser + 1, rest.lastIndex).any { it.role == "tool" || (it.role == "assistant" && it.toolCalls.isNotEmpty()) }
            ) {
                val tail = rest.removeAt(rest.lastIndex)
                rest.add(lastUser + 1, tail)
            }
        }
        val input = JSONArray()
        for (m in rest) {
            when (m.role) {
                "assistant" -> assistantItems(m).forEach { input.put(it) }
                "tool" -> input.put(
                    JSONObject().put("type", "function_call_output")
                        .put("call_id", m.toolCallId).put("output", m.content)
                )
                else -> userItem(m)?.let { input.put(it) }
            }
        }
        if (input.length() == 0 || input.optJSONObject(0)?.optString("role") != "user" &&
            input.optJSONObject(0)?.optString("type") != "function_call_output"
        ) {
            val start = JSONArray().put(JSONObject().put("type", "input_text").put("text", CONVERSATION_START))
            val first = JSONArray()
            first.put(JSONObject().put("role", "user").put("content", start))
            for (i in 0 until input.length()) first.put(input.get(i))
            while (input.length() > 0) input.remove(0)
            for (i in 0 until first.length()) input.put(first.get(i))
        }
        return leading.joinToString("\n\n") { it.content } to input
    }

    private fun userItem(m: WireMessage): JSONObject? {
        require(m.imageRefs.isEmpty()) { "图片尚未建立发送快照" }
        val content = JSONArray()
        if (m.content.isNotBlank()) content.put(JSONObject().put("type", "input_text").put("text", m.content))
        m.images.forEach { image ->
            if (image.description.isNotBlank()) content.put(JSONObject().put("type", "input_text").put("text", image.description))
            content.put(JSONObject().put("type", "input_image").put("image_url", ImageData(image)))
        }
        if (content.length() == 0) return null
        return JSONObject().put("role", "user").put("content", content)
    }

    private fun assistantItems(m: WireMessage): List<JSONObject> {
        if (m.toolCalls.isEmpty()) {
            if (m.content.isBlank()) return emptyList()
            return listOf(JSONObject().put("role", "assistant").put("content", m.content))
        }
        val saved = m.continuation?.let { runCatching { JSONArray(it.wireValue()) }.getOrNull() }
        if (saved != null && saved.length() > 0) {
            val preserved = (0 until saved.length()).mapNotNull { saved.optJSONObject(it) }
            val preservedCallIds = preserved.filter { it.optString("type") == "function_call" }.map { it.optString("call_id") }
            if (preservedCallIds.isNotEmpty() && preservedCallIds == m.toolCalls.map { it.id }) return preserved
            val reasoningOnly = preserved.filter {
                it.optString("type") == "reasoning" && !it.isNull("encrypted_content") && it.optString("encrypted_content").isNotEmpty()
            }
            if (reasoningOnly.isNotEmpty()) return buildList {
                addAll(reasoningOnly)
                if (m.content.isNotBlank()) add(JSONObject().put("role", "assistant").put("content", m.content))
                m.toolCalls.forEach { call ->
                    add(JSONObject().put("type", "function_call").put("call_id", call.id).put("name", call.name).put("arguments", call.arguments))
                }
            }
        }
        // Non-JSON or another protocol continuation (plain text or Anthropic blocks) is ignored safely.
        return buildList {
            if (m.content.isNotBlank()) add(JSONObject().put("role", "assistant").put("content", m.content))
            m.toolCalls.forEach { call ->
                add(JSONObject().put("type", "function_call").put("call_id", call.id).put("name", call.name).put("arguments", call.arguments))
            }
        }
    }

    private fun tool(definition: Map<String, Any>): JSONObject {
        val function = definition["function"] as? Map<*, *> ?: throw IllegalArgumentException("工具定义缺少 function")
        return JSONObject().put("type", "function").put("name", function["name"]).put("strict", false).apply {
            function["description"]?.let { put("description", it) }
            put("parameters", JSONObject((function["parameters"] as? Map<*, *>) ?: emptyMap<String, Any>()))
        }
    }

    /** Stands in for the base64 text; only the streaming writer ever reads the bytes. */
    private class ImageData(val image: WireImage) {
        override fun toString() = "[${image.mime}; ${image.size} bytes; 图片数据已省略]"
    }

    private class Counter : OutputStream() {
        var size = 0L
        override fun write(b: Int) {
            size++
        }
        override fun write(b: ByteArray, off: Int, len: Int) {
            size += len
        }
    }

    /** Exact UTF-8 JSON size, computed by the same walk that writes the request. */
    fun size(body: JSONObject): Long = Counter().also { write(body, it) }.size

    fun write(body: JSONObject, out: OutputStream) {
        fun text(value: String) = out.write(value.toByteArray(Charsets.UTF_8))
        fun node(value: Any?) {
            when (value) {
                is JSONObject -> {
                    text("{")
                    val keys = value.keys()
                    var first = true
                    while (keys.hasNext()) {
                        val key = keys.next()
                        if (!first) text(",")
                        first = false
                        text(JSONObject.quote(key))
                        text(":")
                        node(value.get(key))
                    }
                    text("}")
                }
                is JSONArray -> {
                    text("[")
                    for (i in 0 until value.length()) {
                        if (i > 0) text(",")
                        node(value.get(i))
                    }
                    text("]")
                }
                is ImageData -> {
                    text("\"data:${value.image.mime};base64,")
                    if (out is Counter) out.size += ImagePolicy.encodedLength(value.image.size)
                    else encodedImage(value.image, out)
                    text("\"")
                }
                else -> text(JSONArray().put(value).toString().let { it.substring(1, it.length - 1) })
            }
        }
        node(body)
    }

    /** 12288 is a multiple of 3, so every full chunk encodes without padding; only the final chunk may pad. */
    private fun encodedImage(image: WireImage, out: OutputStream) {
        image.input().use { source ->
            val buffer = ByteArray(12288)
            var total = 0L
            while (true) {
                var n = 0
                while (n < buffer.size) {
                    val got = source.read(buffer, n, buffer.size - n)
                    if (got < 0) break
                    n += got
                }
                if (n == 0) break
                out.write(Base64.getEncoder().encode(if (n == buffer.size) buffer else buffer.copyOf(n)))
                total += n
            }
            check(total == image.size) { "附件原文件读取不完整" }
        }
    }

    internal fun statusDetail(status: String, key: String) = "status=${Diagnostics.redact(status, listOf(key)).take(64)}"

    internal fun errorReason(error: JSONObject?): ChatFailure {
        val code = error?.optString("code").orEmpty().trim().lowercase(Locale.ROOT)
        val type = error?.optString("type").orEmpty().trim().lowercase(Locale.ROOT)
        return when {
            code == "rate_limit_exceeded" || type == "rate_limit_error" -> ChatFailure.RATE_LIMIT
            code == "server_error" || code == "overloaded_error" || type == "server_error" || type == "overloaded_error" -> ChatFailure.SERVER
            else -> ChatFailure.REJECTED
        }
    }

    /** A complete Responses object (also the shape the stream transport assembles from its terminal event). */
    fun parse(raw: String, key: String, allowedTools: Set<String>, retainContinuation: Boolean, outputLimit: Int?, observeVoice: () -> Unit, allowUnknownTools: Boolean = false): TextChatResult {
        val response = JSONObject(raw)
        val status = if (response.isNull("status")) "" else response.optString("status").trim()
        when (status) {
            "completed" -> Unit
            "incomplete" -> {
                val reason = response.optJSONObject("incomplete_details")?.optString("reason").orEmpty().trim()
                return when (reason) {
                    "max_output_tokens" -> TextChatResult.Failure(ChatFailure.TRUNCATED, detail = "模型返回 status=incomplete（reason=max_output_tokens），" +
                        (outputLimit?.let { "达到了当前配置的输出上限（$it token）。" } ?: "达到了输出上限。"))
                    "content_filter" -> TextChatResult.Failure(ChatFailure.CONTENT_FILTERED, detail = "模型服务商的内容安全审核拦截了这次回复（status=incomplete/reason=content_filter）。")
                    else -> TextChatResult.Failure(ChatFailure.FORMAT, detail = statusDetail("incomplete/$reason", key))
                }
            }
            "failed" -> {
                val err = response.optJSONObject("error")
                val code = err?.optString("code").orEmpty().trim()
                return TextChatResult.Failure(errorReason(err), detail = statusDetail(if (code.isNotEmpty()) "failed/$code" else status, key))
            }
            else -> return TextChatResult.Failure(ChatFailure.FORMAT, detail = statusDetail(status.ifEmpty { "(empty)" }, key))
        }
        val output = response.optJSONArray("output") ?: return TextChatResult.Failure(ChatFailure.FORMAT)
        val visible = StringBuilder()
        val reasoning = StringBuilder()
        val preserved = JSONArray()
        var hasEncrypted = false
        var hasMessage = false
        val calls = mutableListOf<ChatToolCall>()
        for (i in 0 until output.length()) {
            val item = output.optJSONObject(i) ?: return TextChatResult.Failure(ChatFailure.FORMAT)
            when (item.optString("type")) {
                "message" -> {
                    val content = item.optJSONArray("content") ?: return TextChatResult.Failure(ChatFailure.FORMAT)
                    for (j in 0 until content.length()) {
                        val block = content.optJSONObject(j) ?: return TextChatResult.Failure(ChatFailure.FORMAT)
                        when (block.optString("type")) {
                            "output_text" -> {
                                val part = block.opt("text") as? String ?: return TextChatResult.Failure(ChatFailure.FORMAT)
                                visible.append(part)
                            }
                            "refusal" -> return TextChatResult.Failure(ChatFailure.CONTENT_FILTERED, detail = "模型服务商的内容安全审核拦截了这次回复（message/refusal）。")
                            else -> return TextChatResult.Failure(ChatFailure.FORMAT)
                        }
                    }
                    hasMessage = true
                    preserved.put(item)
                }
                "reasoning" -> {
                    val summary = item.optJSONArray("summary")
                    var sawSummary = false
                    if (summary != null) {
                        for (j in 0 until summary.length()) {
                            val part = summary.optJSONObject(j) ?: return TextChatResult.Failure(ChatFailure.FORMAT)
                            val text = (part.opt("text") as? String) ?: return TextChatResult.Failure(ChatFailure.FORMAT)
                            if (text.isNotEmpty()) {
                                reasoning.append(text)
                                sawSummary = true
                            }
                        }
                    }
                    if (!sawSummary) {
                        val content = item.optJSONArray("content")
                        if (content != null) {
                            for (j in 0 until content.length()) {
                                val part = content.optJSONObject(j) ?: return TextChatResult.Failure(ChatFailure.FORMAT)
                                (part.opt("text") as? String)?.takeIf { it.isNotEmpty() }?.let { reasoning.append(it) }
                            }
                        }
                    }
                    if (!item.isNull("encrypted_content") && item.optString("encrypted_content").isNotEmpty()) {
                        hasEncrypted = true
                        preserved.put(item)
                    }
                }
                "function_call" -> {
                    val id = item.opt("call_id") as? String ?: return TextChatResult.Failure(ChatFailure.FORMAT)
                    val name = item.opt("name") as? String ?: return TextChatResult.Failure(ChatFailure.FORMAT)
                    val arguments = item.opt("arguments") as? String ?: return TextChatResult.Failure(ChatFailure.FORMAT)
                    calls += ChatToolCall(id, name, arguments)
                    preserved.put(item)
                }
                else -> return TextChatResult.Failure(ChatFailure.FORMAT)
            }
        }
        if (calls.any { it.name == OrderedChatReply.TOOL_NAME }) observeVoice()
        val displayReasoning = reasoning.toString()
        if (displayReasoning.length > 256 * 1024 || displayReasoning.isNotEmpty() && displayReasoning.contains(key)) return TextChatResult.Failure(ChatFailure.FORMAT)
        val text = visible.toString().replace(Regex("(?is)<think>.*?</think>"), "").trim()
        if (calls.isNotEmpty()) {
            if (allowedTools.isEmpty()) return TextChatResult.Failure(ChatFailure.TOOLS_UNAVAILABLE)
            if (calls.size > 8) return TextChatResult.Failure(ChatFailure.FORMAT)
            val idPattern = Regex("[A-Za-z0-9_-]{1,160}")
            val multiCall = calls.size > 1 && allowUnknownTools
            if (calls.any { (it.name.isBlank() || it.name.length > 160) || (!multiCall && it.name !in allowedTools) || !it.id.matches(idPattern) || it.arguments.length > 16000 || it.arguments.contains(key) || runCatching { JSONObject(it.arguments) }.isFailure })
                return TextChatResult.Failure(ChatFailure.FORMAT)
            if (calls.map { it.id }.distinct().size != calls.size) return TextChatResult.Failure(ChatFailure.FORMAT)
            if (text.contains(key) || text.contains("<think>", true) || text.length > 100000) return TextChatResult.Failure(ChatFailure.FORMAT)
            val continuation = if (retainContinuation && (hasEncrypted || hasMessage) && preserved.length() > 0) {
                val blob = preserved.toString()
                if (blob.length > 256 * 1024 || blob.contains(key)) return TextChatResult.Failure(ChatFailure.FORMAT)
                ProviderContinuation(blob)
            } else null
            return TextChatResult.Success(text, calls, continuation, displayReasoning)
        }
        if (text.contains("<think>", true) || text.length > 100000 || text.contains(key)) return TextChatResult.Failure(ChatFailure.FORMAT)
        if (text.isBlank()) return TextChatResult.Failure(ChatFailure.FORMAT, emptyNormalCompletion = status == "completed")
        return TextChatResult.Success(text, displayReasoning = displayReasoning)
    }
}
