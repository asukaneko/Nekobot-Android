package app.lianxu.independent

import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream
import java.util.Base64
import java.util.Locale

/** Which chat wire a route speaks. Decided by the saved provider and model, never by the address text. */
internal enum class ChatWireProtocol {
    OPENAI_CHAT, ANTHROPIC_MESSAGES, OPENAI_RESPONSES;

    companion object {
        private val goApiWires=mapOf("chat-completions" to OPENAI_CHAT,"messages" to ANTHROPIC_MESSAGES,"responses" to OPENAI_RESPONSES)
        /** Provider/series fallback that does not depend on mutable directory cache or request-bound capabilities. */
        fun staticOf(config:ModelConfig):ChatWireProtocol=when {
            config.providerId=="custom-responses"->OPENAI_RESPONSES
            config.providerId=="anthropic"||config.providerId=="custom-anthropic"->ANTHROPIC_MESSAGES
            config.providerId=="opencode-go"&&ResponsesWire.goServesResponses(config.modelId)->OPENAI_RESPONSES
            config.providerId=="opencode-go"&&AnthropicWire.goServesMessages(config.modelId)->ANTHROPIC_MESSAGES
            else->OPENAI_CHAT
        }
        private fun fromGoCatalog(entry:ModelDirectoryEntry,modelId:String):ChatWireProtocol? {
            val supported=entry.apis.filter{it in goApiWires}
            val recommended=entry.recommendedApi?.lowercase()
            if(recommended!=null&&(entry.apis.isEmpty()||recommended in entry.apis))goApiWires[recommended]?.let{return it}
            if(supported.size==1)return goApiWires[supported.single()]
            if(supported.size>1){
                if(ResponsesWire.goServesResponses(modelId)&&"responses" in supported)return OPENAI_RESPONSES
                if(AnthropicWire.goServesMessages(modelId)&&"messages" in supported)return ANTHROPIC_MESSAGES
                for(api in listOf("chat-completions","messages","responses"))if(api in supported)return goApiWires[api]
            }
            return null
        }
        fun of(config: ModelConfig): ChatWireProtocol {
            if(config.providerId=="opencode-go"){
                if(ProviderRequestMetadata.verifiedGoBase(config.baseUrl)){
                    config.catalogEntry?.let{entry->fromGoCatalog(entry,config.modelId)?.let{return it}}
                }
                if(ResponsesWire.goServesResponses(config.modelId))return OPENAI_RESPONSES
                if(AnthropicWire.goServesMessages(config.modelId))return ANTHROPIC_MESSAGES
                return OPENAI_CHAT
            }
            return staticOf(config)
        }
    }
}

/** Sends one request through its protocol encoder; OpenAI-compatible routes keep their existing bytes. */
internal object ChatWire {
    fun endpoint(config: ModelConfig): String = when (ChatWireProtocol.of(config)) {
        ChatWireProtocol.OPENAI_CHAT -> config.baseUrl.trimEnd('/') + "/chat/completions"
        ChatWireProtocol.ANTHROPIC_MESSAGES -> AnthropicWire.endpoint(config)
        ChatWireProtocol.OPENAI_RESPONSES -> ResponsesWire.endpoint(config)
    }

    fun body(config: ModelConfig, request: TextChatRequest, stream: Boolean): JSONObject = when (ChatWireProtocol.of(config)) {
        ChatWireProtocol.OPENAI_CHAT -> ImageWire.body(config, request, stream)
        ChatWireProtocol.ANTHROPIC_MESSAGES -> AnthropicWire.body(config, request, stream)
        ChatWireProtocol.OPENAI_RESPONSES -> ResponsesWire.body(config, request, stream)
    }

    fun size(config: ModelConfig, body: JSONObject, request: TextChatRequest): Long = when (ChatWireProtocol.of(config)) {
        ChatWireProtocol.OPENAI_CHAT -> ImageWire.size(body, request)
        ChatWireProtocol.ANTHROPIC_MESSAGES -> AnthropicWire.size(body)
        ChatWireProtocol.OPENAI_RESPONSES -> ResponsesWire.size(body)
    }

    fun write(config: ModelConfig, body: JSONObject, request: TextChatRequest, out: OutputStream) = when (ChatWireProtocol.of(config)) {
        ChatWireProtocol.OPENAI_CHAT -> ImageWire.write(body, request, out)
        ChatWireProtocol.ANTHROPIC_MESSAGES -> AnthropicWire.write(body, out)
        ChatWireProtocol.OPENAI_RESPONSES -> ResponsesWire.write(body, out)
    }

    fun requestSize(config: ModelConfig, request: TextChatRequest, stream: Boolean): Long =
        size(config, body(config, request, stream), request)
}

/**
 * Anthropic Messages wire. Requests are streamed (base64 images are never joined into one string);
 * a complete reply is checked as one message. The streaming transport rebuilds the same message shape
 * from its events and hands it to [parse], so both paths share every secret, tool and stop-reason rule.
 */
internal object AnthropicWire {
    const val VERSION = "2023-06-01"
    const val GO_MESSAGES_URL = "https://opencode.ai/inference/go/anthropic/v1/messages"
    private const val CONVERSATION_START = "（聊天开始）"
    private val goModels = setOf("qwen4-max", "qwen3.7-plus", "minimax-m3")

    fun goServesMessages(modelId: String): Boolean {
        val id = modelId.trim().lowercase(Locale.ROOT)
        return id.startsWith("claude-") || id.startsWith("qwen3.8-") || id in goModels
    }

    fun messagesUrl(base: String): String {
        val root = base.trim().trimEnd('/')
        return when {
            root.endsWith("/messages") -> root
            root.endsWith("/v1") -> "$root/messages"
            else -> "$root/v1/messages"
        }
    }

    fun modelsUrl(base: String): String {
        val root = base.trim().trimEnd('/').removeSuffix("/messages")
        return if (root.endsWith("/v1")) "$root/models" else "$root/v1/models"
    }

    fun endpoint(config: ModelConfig): String =
        if (config.providerId == "opencode-go") GO_MESSAGES_URL else messagesUrl(config.baseUrl)

    fun headers(key: String): Map<String, String> = mapOf("x-api-key" to key, "anthropic-version" to VERSION)

    fun body(config: ModelConfig, request: TextChatRequest, stream: Boolean): JSONObject {
        val (system, rows) = conversation(request.messages)
        val messages = JSONArray()
        for (row in rows) {
            val content = JSONArray()
            row.blocks.forEach { content.put(it) }
            messages.put(JSONObject().put("role", row.role).put("content", content))
        }
        return JSONObject().put("model", config.modelId).put("max_tokens", request.outputLimit).put("stream", stream).apply {
            if (system.isNotEmpty()) put("system", system)
            put("messages", messages)
            if (request.tools.isNotEmpty()) {
                val tools = JSONArray()
                request.tools.forEach { tools.put(tool(it)) }
                put("tools", tools).put("tool_choice", JSONObject().put("type", "auto"))
            }
            ThinkingFields.apply(this, config)
        }
    }

    /** Diagnostics copy: continuation blocks are private provider state and stay out of the journal. */
    fun visibleMessages(messages: JSONArray): JSONArray {
        val visible = JSONArray()
        for (i in 0 until messages.length()) {
            val row = messages.getJSONObject(i)
            val blocks = row.getJSONArray("content")
            val kept = JSONArray()
            for (j in 0 until blocks.length()) {
                val block = blocks.getJSONObject(j)
                if (block.optString("type") !in setOf("thinking", "redacted_thinking")) kept.put(block)
            }
            visible.put(JSONObject().put("role", row.getString("role")).put("content", kept))
        }
        return visible
    }

    private class Row(val role: String, val blocks: MutableList<JSONObject>)

    private fun conversation(messages: List<WireMessage>): Pair<String, List<Row>> {
        val leading = messages.takeWhile { it.role == "system" }
        val rest = messages.drop(leading.size).toMutableList()
        // CompanionPrompt.forSend moves turnContext after tool results on OpenAI routes; on Anthropic
        // anchor it back to the triggering user turn so the prefix before signed thinking stays identical.
        if (rest.size >= 3 && rest.last().role == "system" && rest.last().turnContext) {
            val lastUser = rest.indexOfLast { it.role == "user" }
            if (lastUser in 0 until rest.lastIndex - 1 &&
                rest.subList(lastUser + 1, rest.lastIndex).any { it.role == "tool" || (it.role == "assistant" && it.toolCalls.isNotEmpty()) }
            ) {
                val tail = rest.removeAt(rest.lastIndex)
                rest.add(lastUser + 1, tail)
            }
        }
        val rows = mutableListOf<Row>()
        for (m in rest) {
            val role = if (m.role == "assistant") "assistant" else "user"
            val blocks = when (m.role) {
                "assistant" -> assistantBlocks(m)
                "tool" -> listOf(JSONObject().put("type", "tool_result").put("tool_use_id", m.toolCallId).put("content", m.content))
                else -> userBlocks(m)
            }
            if (blocks.isEmpty()) continue
            val last = rows.lastOrNull()
            if (last != null && last.role == role) last.blocks += blocks else rows += Row(role, blocks.toMutableList())
        }
        if (rows.isEmpty() || rows.first().role != "user") rows.add(0, Row("user", mutableListOf(text(CONVERSATION_START))))
        rows.filter { it.role == "user" }.forEach { row -> row.blocks.sortBy { if (it.optString("type") == "tool_result") 0 else 1 } }
        return leading.joinToString("\n\n") { it.content } to rows
    }

    /** Mid-conversation system notes arrive here as user text, so the API never sees a system role in messages. */
    private fun userBlocks(m: WireMessage): List<JSONObject> {
        require(m.imageRefs.isEmpty()) { "图片尚未建立发送快照" }
        return buildList {
            if (m.content.isNotBlank()) add(text(m.content))
            m.images.forEach { image ->
                if (image.description.isNotBlank()) add(text(image.description))
                add(JSONObject().put("type", "image").put("source", JSONObject().put("type", "base64")
                    .put("media_type", image.mime).put("data", ImageData(image))))
            }
        }
    }

    private fun assistantBlocks(m: WireMessage): List<JSONObject> {
        if (m.toolCalls.isNotEmpty()) {
            val saved = m.continuation?.let { runCatching { JSONArray(it.wireValue()) }.getOrNull() }
            if (saved != null && saved.length() > 0) {
                val preserved = (0 until saved.length()).mapNotNull { saved.optJSONObject(it) }
                val preservedToolIds = preserved.filter { it.optString("type") == "tool_use" }.map { it.optString("id") }
                if (preservedToolIds.isNotEmpty() && preservedToolIds == m.toolCalls.map { it.id }) return preserved
                val thinkingOnly = preserved.filter { it.optString("type") in setOf("thinking", "redacted_thinking") }
                if (thinkingOnly.isNotEmpty()) return buildList {
                    addAll(thinkingOnly)
                    if (m.content.isNotBlank()) add(text(m.content))
                    m.toolCalls.forEach { call ->
                        add(JSONObject().put("type", "tool_use").put("id", call.id).put("name", call.name).put("input", input(call.arguments)))
                    }
                }
            }
        }
        return buildList {
            if (m.content.isNotBlank()) add(text(m.content))
            m.toolCalls.forEach { call ->
                add(JSONObject().put("type", "tool_use").put("id", call.id).put("name", call.name).put("input", input(call.arguments)))
            }
        }
    }

    private fun input(arguments: String): JSONObject = runCatching { JSONObject(arguments) }.getOrElse { JSONObject() }

    private fun text(value: String) = JSONObject().put("type", "text").put("text", value)

    private fun tool(definition: Map<String, Any>): JSONObject {
        val function = definition["function"] as? Map<*, *> ?: throw IllegalArgumentException("工具定义缺少 function")
        return JSONObject().put("name", function["name"]).apply {
            function["description"]?.let { put("description", it) }
        }.put("input_schema", JSONObject((function["parameters"] as? Map<*, *>) ?: emptyMap<String, Any>()))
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
                    text("\"")
                    if (out is Counter) out.size += ImagePolicy.encodedLength(value.image.size) else encodedImage(value.image, out)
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

    internal fun stopDetail(reason: String, key: String) = "stop_reason=${Diagnostics.redact(reason, listOf(key)).take(64)}"

    internal fun refusalDetail(reason: String, key: String) = "模型服务商的内容安全审核拦截了这次回复（${stopDetail(reason, key)}）。"

    /** A complete Anthropic message (also the shape the stream transport assembles). */
    fun parse(raw: String, key: String, allowedTools: Set<String>, retainContinuation: Boolean, outputLimit: Int?, observeVoice: () -> Unit, allowUnknownTools: Boolean = false): TextChatResult {
        val message = JSONObject(raw)
        val reason = if (message.isNull("stop_reason")) "" else message.optString("stop_reason").trim()
        when (reason) {
            "max_tokens" -> return TextChatResult.Failure(ChatFailure.TRUNCATED, detail = "模型返回 ${stopDetail(reason, key)}，" +
                (outputLimit?.let { "达到了当前配置的输出上限（$it token）。" } ?: "达到了输出上限。"))
            "model_context_window_exceeded" -> return TextChatResult.Failure(ChatFailure.TRUNCATED,
                detail = "模型返回 ${stopDetail(reason, key)}，达到了上下文窗口上限，回复未生成完。")
            "refusal" -> return TextChatResult.Failure(ChatFailure.CONTENT_FILTERED, detail = refusalDetail(reason, key))
            "end_turn", "stop_sequence", "tool_use" -> Unit
            else -> return TextChatResult.Failure(ChatFailure.FORMAT, detail = stopDetail(reason, key))
        }
        val content = message.optJSONArray("content") ?: return TextChatResult.Failure(ChatFailure.FORMAT)
        val visible = StringBuilder()
        val reasoning = StringBuilder()
        val preserved = JSONArray()
        var hasSignedThinking = false
        var textBlocks = 0
        val calls = mutableListOf<ChatToolCall>()
        for (i in 0 until content.length()) {
            val block = content.optJSONObject(i) ?: return TextChatResult.Failure(ChatFailure.FORMAT)
            when (block.optString("type")) {
                "text" -> {
                    val part = block.opt("text") as? String ?: return TextChatResult.Failure(ChatFailure.FORMAT)
                    visible.append(part)
                    textBlocks++
                    preserved.put(JSONObject().put("type", "text").put("text", part))
                }
                "thinking" -> {
                    val part = block.opt("thinking") as? String ?: return TextChatResult.Failure(ChatFailure.FORMAT)
                    val signature = (block.opt("signature") as? String).orEmpty()
                    reasoning.append(part)
                    if (signature.isNotEmpty()) {
                        hasSignedThinking = true
                        preserved.put(JSONObject().put("type", "thinking").put("thinking", part).put("signature", signature))
                    }
                }
                "redacted_thinking" -> {
                    val data = block.opt("data") as? String ?: return TextChatResult.Failure(ChatFailure.FORMAT)
                    if (data.isNotEmpty()) {
                        hasSignedThinking = true
                        preserved.put(JSONObject().put("type", "redacted_thinking").put("data", data))
                    }
                }
                "tool_use" -> {
                    val id = block.opt("id") as? String ?: return TextChatResult.Failure(ChatFailure.FORMAT)
                    val name = block.opt("name") as? String ?: return TextChatResult.Failure(ChatFailure.FORMAT)
                    val input = block.optJSONObject("input") ?: return TextChatResult.Failure(ChatFailure.FORMAT)
                    calls += ChatToolCall(id, name, input.toString())
                    preserved.put(JSONObject().put("type", "tool_use").put("id", id).put("name", name).put("input", input))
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
            if (reason != "tool_use" || calls.size > 8) return TextChatResult.Failure(ChatFailure.FORMAT)
            val idPattern = Regex("[A-Za-z0-9_-]{1,160}")
            val multiCall = calls.size > 1 && allowUnknownTools
            if (calls.any { (it.name.isBlank() || it.name.length > 160) || (!multiCall && it.name !in allowedTools) || !it.id.matches(idPattern) || it.arguments.length > 16000 || it.arguments.contains(key) })
                return TextChatResult.Failure(ChatFailure.FORMAT)
            if (calls.map { it.id }.distinct().size != calls.size) return TextChatResult.Failure(ChatFailure.FORMAT)
            if (text.contains(key) || text.contains("<think>", true) || text.length > 100000) return TextChatResult.Failure(ChatFailure.FORMAT)
            val needsExactReplay = hasSignedThinking || textBlocks > 1 || (textBlocks == 1 && preserved.optJSONObject(0)?.optString("type") != "text")
            val continuation = if (retainContinuation && needsExactReplay && preserved.length() > 0) {
                val blob = preserved.toString()
                if (blob.length > 256 * 1024 || blob.contains(key)) return TextChatResult.Failure(ChatFailure.FORMAT)
                ProviderContinuation(blob)
            } else null
            return TextChatResult.Success(text, calls, continuation, displayReasoning)
        }
        if (reason == "tool_use") return TextChatResult.Failure(ChatFailure.FORMAT)
        if (text.contains("<think>", true) || text.length > 100000 || text.contains(key)) return TextChatResult.Failure(ChatFailure.FORMAT)
        if (text.isBlank()) return TextChatResult.Failure(ChatFailure.FORMAT, emptyNormalCompletion = reason in setOf("end_turn", "stop_sequence"))
        return TextChatResult.Success(text, displayReasoning = displayReasoning)
    }
}
