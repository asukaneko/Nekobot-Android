package app.lianxu.independent

import okhttp3.HttpUrl
import okhttp3.Request
import okhttp3.Response
import okio.BufferedSource
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** Only these locally defined signatures can be called. Descriptions supplied by a server never enter a prompt. */
internal object McpContract {
    private val arguments = mapOf("search" to "query", "search_public" to "query", "search_docs" to "query",
        "web_search" to "query", "read_public_page" to "url", "read_webpage" to "url")

    fun acceptsQuery(name: String) = arguments[name] == "query"

    fun accepted(tool: JSONObject): String? {
        val name = tool.text("name")
        val arg = arguments[name] ?: return null
        val hints = tool.optJSONObject("annotations") ?: return null
        if (hints.opt("readOnlyHint") != true || hints.opt("destructiveHint") == true) return null
        val schema = tool.optJSONObject("inputSchema") ?: return null
        if (schema.text("type") != "object" || schema.opt("additionalProperties") == true ||
            schema.keys().asSequence().any { it !in setOf("type","properties","required","additionalProperties","title","description","\$schema") }) return null
        val props = schema.optJSONObject("properties") ?: return null
        val required = schema.optJSONArray("required") ?: return null
        val field = props.optJSONObject(arg) ?: return null
        if (props.length() != 1 || required.length() != 1 || required.optString(0) != arg || field.text("type") != "string" ||
            field.keys().asSequence().any { it !in setOf("type","title","description","maxLength","minLength","format") }) return null
        return name
    }

    fun args(name: String, input: String): JSONObject {
        val field = arguments[name] ?: throw IOException("工具超出只读范围")
        val value = if (field == "url") PublicWeb.url(input).toString() else input.trim()
        if (value.isBlank() || value.length > if (field == "url") 2048 else 1000) throw IOException("工具输入为空或过长")
        return JSONObject().put(field,value)
    }

    fun evidence(result: JSONObject): List<ResearchEvidence> {
        if (result.optBoolean("isError")) throw IOException("只读插件未能返回结果")
        val items = mutableListOf<ResearchEvidence>()
        fun row(obj: JSONObject) {
            if(items.size == 3) return
            val snippet = obj.text("excerpt").ifEmpty { obj.text("snippet") }.ifEmpty { obj.text("content") }.ifEmpty { obj.text("text") }
            publicEvidence(obj.text("title"),obj.text("url"),snippet,"插件资料")?.let { item ->
                if (items.none { it.url == item.url }) items.add(item)
            }
        }
        fun group(obj: JSONObject) {
            val rows = obj.optJSONArray("results") ?: obj.optJSONArray("sources")
            if (rows == null) row(obj)
            else for (i in 0 until minOf(rows.length(),100)) rows.optJSONObject(i)?.let(::row)
        }
        result.optJSONObject("structuredContent")?.let(::group)
        val blocks = result.optJSONArray("content")
        if (blocks != null) for (i in 0 until minOf(blocks.length(),50)) {
            val block = blocks.optJSONObject(i) ?: continue
            when(block.text("type")) {
                "text" -> {
                    val raw = block.text("text")
                    if(raw.startsWith("{")) runCatching { JSONObject(raw) }.getOrNull()?.let(::group)
                    else if(raw.startsWith("[")) runCatching { JSONArray(raw) }.getOrNull()?.let { list ->
                        for (j in 0 until minOf(list.length(),100)) list.optJSONObject(j)?.let(::row)
                    }
                }
                "resource_link" -> publicEvidence(block.text("title").ifEmpty { block.text("name") },block.text("uri"),block.text("description"),"插件资料")
                    ?.let { item -> if(items.size<3 && items.none { it.url == item.url }) items.add(item) }
            }
        }
        return items
    }
}

private class McpStream(private val source: BufferedSource) {
    private var remaining = 256*1024L
    fun next(): Pair<String,String> {
        var event = "message"
        val data = mutableListOf<String>()
        while (remaining > 0) {
            val end = source.indexOf('\n'.code.toByte(),0,remaining)
            if(end < 0) {
                if (source.buffer.size < remaining) throw java.io.EOFException("插件事件流提前关闭")
                throw IOException("插件事件过长")
            }
            val line = source.readUtf8(end).removeSuffix("\r")
            source.skip(1)
            remaining -= end + 1
            if (line.isEmpty()) {
                if (data.isNotEmpty()) return event to data.joinToString("\n")
                event = "message"
            } else {
                val field = line.substringBefore(':')
                val value = line.substringAfter(':',"").removePrefix(" ")
                when(field) { "event" -> event=value; "data" -> data.add(value) }
            }
        }
        throw IOException("插件事件超出大小限制")
    }

    fun result(id: Int): JSONObject {
        repeat(32) {
            val (event, data) = next()
            if (event == "message" && data.isNotBlank()) {
                val message = JSONObject(data)
                if (message.has("method") && !message.has("id") && message.text("method").startsWith("notifications/")) return@repeat
                return checkedResult(message,id)
            }
        }
        throw IOException("插件未按协议返回结果")
    }
}

private fun checkedResult(message: JSONObject,id: Int): JSONObject {
    if (message.text("jsonrpc") != "2.0" || message.has("method") || message.opt("id") != id || message.has("error"))
        throw IOException("插件调用失败或返回了不支持的请求")
    return message.optJSONObject("result") ?: throw IOException("插件返回缺少结果")
}

private class LegacyRequired : IOException()
private val supportedMcpVersions = setOf("2025-11-25","2025-06-18","2025-03-26","2024-11-05")

internal class ReadOnlyMcp(private val wire: PublicWebTransport) {
    suspend fun list(endpoint: String): List<String> = session(endpoint) { conn -> conn.tools() }
    suspend fun query(endpoint: String, name: String, question: String): List<ResearchEvidence> {
        val args = McpContract.args(name,question)
        if (args.has("url")) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            PublicWeb.publicDns().lookup(PublicWeb.url(args.getString("url")).host)
        }
        return session(endpoint) { conn ->
            if (name !in conn.tools()) throw IOException("插件工具已变更或超出只读范围")
            McpContract.evidence(conn.rpc("tools/call",JSONObject().put("name",name).put("arguments",args)))
        }
    }

    private suspend fun <T> session(endpoint: String, run: suspend (Connection) -> T): T {
        val url = PublicWeb.url(endpoint)
        val streamable = Connection(url)
        try {
            streamable.initialize()
        } catch (_: LegacyRequired) {
            return wire.use(Request.Builder().url(url).header("Accept","text/event-stream").build(),RequestSafety.ReadOnly) { response ->
                PublicWebTransport.requireSuccess(response)
                val body = response.body ?: throw IOException("插件未提供 SSE 响应")
                if (body.contentType()?.subtype != "event-stream") throw IOException("插件未提供 SSE")
                val stream = McpStream(body.source())
                val (field,value) = stream.next()
                val post = url.resolve(value)?.toString()?.let(PublicWeb::url)
                if(field!="endpoint" || post==null || post.host!=url.host || post.port!=url.port)
                    throw IOException("插件要求向其他来源发送数据")
                val legacy = Connection(post,stream)
                legacy.initialize()
                run(legacy)
            }
        }
        return try { run(streamable) } finally { streamable.close() }
    }

    private inner class Connection(val url: HttpUrl, val stream: McpStream?=null) {
        private var version: String? = null
        private var sessionId: String? = null
        private var counter = 0

        private fun request(): Request.Builder = Request.Builder().url(url).header("Accept","application/json, text/event-stream").also { builder ->
            sessionId?.let { builder.header("Mcp-Session-Id",it) }
            if (stream == null) version?.let { builder.header("MCP-Protocol-Version",it) }
        }

        suspend fun initialize() {
            val versionWanted = if (stream == null) "2025-11-25" else "2024-11-05"
            val params = JSONObject().put("protocolVersion",versionWanted).put("capabilities",JSONObject())
                .put("clientInfo",JSONObject().put("name","Lianxu").put("version","1"))
            val reply = rpc("initialize",params)
            version = reply.text("protocolVersion").takeIf { it in supportedMcpVersions } ?: throw IOException("插件协议版本不兼容")
            if (reply.optJSONObject("capabilities")?.optJSONObject("tools")==null) throw IOException("插件不提供工具")
            val notification = JSONObject().put("jsonrpc","2.0").put("method","notifications/initialized")
            wire.use(request().post(PublicWebTransport.json(notification.toString())).build(),RequestSafety.ReadOnly){ response -> PublicWebTransport.requireSuccess(response) }
        }

        suspend fun rpc(method: String, params: JSONObject): JSONObject {
            val id = ++counter
            val rpc = JSONObject().put("jsonrpc","2.0").put("id",id).put("method",method).put("params",params)
            val safety = if (method=="tools/call") RequestSafety.MayCharge else RequestSafety.ReadOnly
            return wire.use(request().post(PublicWebTransport.json(rpc.toString())).build(),safety) { response ->
                if (stream == null && method == "initialize" && response.code in listOf(404,405,415)) throw LegacyRequired()
                PublicWebTransport.requireSuccess(response)
                if (stream != null) return@use stream.result(id)
                if (method == "initialize") response.header("Mcp-Session-Id")?.let {
                    if(it.length !in 1..256 || it.any { ch -> ch.code !in 33..126 }) throw IOException("插件会话标识无效")
                    sessionId=it
                }
                val body = response.body ?: throw IOException("插件未返回内容")
                when(body.contentType()?.subtype) {
                    "json" -> checkedResult(JSONObject(String(PublicWebTransport.bytes(response,256*1024),Charsets.UTF_8)),id)
                    "event-stream" -> McpStream(body.source()).result(id)
                    else -> throw IOException("插件未返回 JSON 或 SSE")
                }
            }
        }

        suspend fun tools(): List<String> {
            val names=linkedSetOf<String>()
            val seenCursors=mutableSetOf<String>()
            val seenNames=mutableSetOf<String>()
            var params=JSONObject()
            repeat(8) {
                val page=rpc("tools/list",params)
                val rows=page.getJSONArray("tools")
                if(rows.length()>128) throw IOException("插件工具列表过长")
                for(i in 0 until rows.length()) {
                    val tool=rows.getJSONObject(i)
                    if (!seenNames.add(tool.text("name"))) throw IOException("插件工具名重复")
                    McpContract.accepted(tool)?.let(names::add)
                }
                val cursor=page.text("nextCursor")
                if(cursor.isEmpty()) return names.toList()
                if(cursor.length>1024 || !seenCursors.add(cursor)) throw IOException("插件工具分页异常")
                params=JSONObject().put("cursor",cursor)
            }
            throw IOException("插件工具分页过多")
        }

        suspend fun close() {
            if (sessionId != null) {
                try { wire.use(request().delete().build()) { } } catch (_: IOException) { /* optional protocol teardown */ }
            }
        }
    }
}
