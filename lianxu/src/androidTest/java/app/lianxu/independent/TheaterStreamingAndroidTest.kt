package app.lianxu.independent

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.URL
import java.security.cert.Certificate
import javax.net.ssl.HttpsURLConnection

/**
 * Regression for the theatre saving the transport placeholder "stream-complete" as the scene.
 * Runs the real [HttpsTextChatClient] SSE parser through [TheaterModel.generate]; only the socket
 * is a local fixture. No network, no real credentials, no user data.
 */
class TheaterStreamingAndroidTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val namespace = "theater-stream-${System.nanoTime()}"
    private val database = "theater-stream-${System.nanoTime()}.db"
    private lateinit var store: Store
    private lateinit var vault: ModelVault
    private lateinit var repo: TheaterRepository
    private lateinit var access: ModelAccess

    private class Reply(url: URL, private val body: String) : HttpsURLConnection(url) {
        val sent = ByteArrayOutputStream()
        override fun setRequestProperty(key: String, value: String?) = Unit
        override fun getOutputStream(): OutputStream = sent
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
        "data: " + JSONObject().put("choices", JSONArray().put(JSONObject().put("index", 0)
            .put("delta", JSONObject().put("content", delta))
            .put("finish_reason", finish ?: JSONObject.NULL))).toString() + "\n\n"

    private val scene = "灯塔亮了。镜子里的海也亮了。"
    private val body = event("灯塔亮了。") + event("镜子里的海也亮了。", finish = "stop") + "data: [DONE]\n\n"

    @Before fun open() {
        store = Store(context, database)
        vault = ModelVault(context, namespace)
        runBlocking { store.add(listOf(Friend("a", "测试角色", "合成资料")), false) }
        vault.save(ModelConfig("t", "合成剧场", "custom", "https://example.invalid/v1", "synthetic-model"), "synthetic-key-only")
        vault.setPurpose(ModelPurpose.CHAT, "t")
        vault.setPurpose(ModelPurpose.MEMORY, "t")
        val processing = ProcessingRepository(store)
        repo = TheaterRepository(processing)
        access = ModelAccess(vault)
    }

    @After fun close() {
        runCatching { vault.list().forEach { vault.delete(it.id) } }
        store.close()
        context.deleteDatabase(database)
    }

    @Test fun playingSceneKeepsRealStreamedTextInsteadOfTheTransportPlaceholder() {
        val session = runBlocking { repo.save("a", TheaterSettings()) }
        val friend = runBlocking { store.friends() }.single { it.id == "a" }
        val sent = mutableListOf<Reply>()
        val model = TheaterModel(repo, access, HttpsTextChatClient(HttpsConnectionFactory { url ->
            Reply(url, body).also { sent += it }
        }))
        val chunks = mutableListOf<String>()
        val text = runBlocking {
            model.generate(friend, session, TheaterAction.PLAY, "谁在塔上？", emptyList()) { chunks += it }
        }
        assertEquals(scene, text)
        assertNotEquals("stream-complete", text)
        assertEquals("第一段流式内容应逐块转发", scene, chunks.joinToString(""))
        assertTrue(chunks.isNotEmpty())
        // The theatre must ask for an event stream, not the collapsed legacy path.
        assertEquals(1, sent.size)
        assertTrue(String(sent.single().sent.toByteArray(), Charsets.UTF_8).contains("\"stream\":true"))
    }

    @Test fun summaryActionStaysNonStreamingAndKeepsItsOwnText() {
        val session = runBlocking { repo.save("a", TheaterSettings()) }
        val friend = runBlocking { store.friends() }.single { it.id == "a" }
        val json = JSONObject().put("choices", JSONArray().put(JSONObject().put("index", 0)
            .put("message", JSONObject().put("content", "我们一起合写了灯塔的故事。"))
            .put("finish_reason", "stop"))).toString()
        val model = TheaterModel(repo, access, HttpsTextChatClient(HttpsConnectionFactory { url -> Reply(url, json) }))
        val text = runBlocking { model.generate(friend, session, TheaterAction.SUMMARY, "本场片段", emptyList()) }
        assertEquals("我们一起合写了灯塔的故事。", text)
        assertNotEquals("stream-complete", text)
    }
}
