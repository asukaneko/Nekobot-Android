package app.lianxu.independent

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.URL
import java.security.cert.Certificate
import javax.net.ssl.HttpsURLConnection

/**
 * The theatre used to call the legacy [TextChatClient.stream], whose tool-less reply collapses to
 * the literal "stream-complete" placeholder. This pins the real [HttpsTextChatClient] SSE path:
 * only the socket is a local fixture, the parsing and placeholder logic are the production ones.
 */
class TheaterStreamTest {
    private val key = "synthetic-theater-key-0001"
    private val config = ModelConfig("t", "合成剧场", "custom", "https://example.invalid/v1", "synthetic-model")

    private class Reply(url: URL, private val body: String) : HttpsURLConnection(url) {
        override fun setRequestProperty(key: String, value: String?) = Unit
        override fun getOutputStream(): OutputStream = ByteArrayOutputStream()
        override fun getResponseCode(): Int = 200
        override fun getResponseMessage(): String? = null
        override fun getContentType(): String = "text/event-stream"
        override fun getInputStream(): InputStream = ByteArrayInputStream(body.toByteArray(Charsets.UTF_8))
        override fun getErrorStream(): InputStream = ByteArrayInputStream(body.toByteArray(Charsets.UTF_8))
        override fun getCipherSuite() = "fixture"
        override fun getLocalCertificates(): Array<Certificate>? = null
        override fun getServerCertificates(): Array<Certificate> = emptyArray()
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
    }

    private fun event(delta: String, finish: String? = null) =
        "data: " + JSONObject().put("choices", org.json.JSONArray().put(JSONObject().put("index", 0)
            .put("delta", JSONObject().put("content", delta))
            .put("finish_reason", finish ?: JSONObject.NULL))).toString() + "\n\n"

    private val body = event("第一段") + event("第二段", finish = "stop") + "data: [DONE]\n\n"
    private fun client() = HttpsTextChatClient(HttpsConnectionFactory { url -> Reply(url, body) })

    private val request = TextChatRequest(listOf(WireMessage("user", "谁在塔上？")), outputLimit = 256,
        conversationId = "theater-fixture")

    @Test fun legacyStreamCollapsesButStreamEventsKeepsTheScene() {
        val legacy = runBlocking { client().stream(config, key, request) {} }
        assertEquals("stream-complete", (legacy as TextChatResult.Success).text)

        val chunks = mutableListOf<String>()
        val events = runBlocking {
            client().streamEvents(config, key, request) { if (it is TextStreamEvent.Content) chunks += it.text }
        }
        assertEquals("第一段第二段", (events as TextChatResult.Success).text)
        assertEquals(listOf("第一段", "第二段"), chunks)
    }

    @Test fun nonStreamingReplyIsUnaffected() {
        // The placeholder is produced by the transport for a *stream* request only; the plain
        // non-streaming theatre actions keep their real text.
        val result = runBlocking {
            HttpsTextChatClient(HttpsConnectionFactory { url ->
                Reply(url, JSONObject().put("choices", org.json.JSONArray().put(JSONObject()
                    .put("index", 0)
                    .put("message", JSONObject().put("content", "灯塔亮了。"))
                    .put("finish_reason", "stop"))).toString())
            }).complete(config, key, request)
        }
        assertEquals("灯塔亮了。", (result as TextChatResult.Success).text)
    }
}
