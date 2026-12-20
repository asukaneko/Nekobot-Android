package app.lianxu.independent

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.URL
import java.security.cert.Certificate
import javax.net.ssl.HttpsURLConnection

/** Model directory requests over fake connections: headers, URLs and the per-scope catalog filter. Nothing touches the network. */
class HttpsModelClientTest {
    private val key = "synthetic-directory-key-0001"

    private class Fake(url: URL, private val body: String) : HttpsURLConnection(url) {
        val headers = linkedMapOf<String, String>()
        override fun setRequestProperty(key: String, value: String?) { headers[key] = value.orEmpty() }
        override fun getOutputStream(): OutputStream = ByteArrayOutputStream()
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

    private fun fetch(config: ModelConfig, body: String, fetchModels: Boolean = true): Pair<ConfigResult, Fake> {
        val seen = mutableListOf<Fake>()
        val client = HttpsModelClient(HttpsConnectionFactory { url -> Fake(url, body).also { seen += it } })
        val result = runBlocking { client.request(config, key, fetchModels) }
        return result to seen.single()
    }

    private val goCatalog = """{"data":[
        {"id":"deepseek-v4.1-flash","api":{"chat-completions":{}}},
        {"id":"claude-haiku-5-5","api":{"messages":{}}},
        {"id":"grok-4.7","api":{"responses":{}}},
        {"id":"glm-5.3","api":{"chat-completions":{}}},
        {"id":"qwen4-max","api":{"messages":{}}},
        {"id":"step-5","api":{"chat-completions":{}}},
        {"id":"glm-5.4","api":{"chat-completions":{}}},
        {"id":"text-embedding-3-small","api":{"embeddings":{}}},
        {"id":"qwen3-embedding-8b","api":{"embeddings":{}}}
    ]}"""
    private val go = ModelConfig("go", "合成", "opencode-go", "https://opencode.ai/inference/go/openai/v1", "glm-5.3")

    @Test fun goChatDirectoryListsChatMessagesAndResponsesModels() {
        val (result, fake) = fetch(go, goCatalog)
        assertEquals(listOf("deepseek-v4.1-flash", "claude-haiku-5-5", "grok-4.7", "glm-5.3", "qwen4-max", "step-5", "glm-5.4"), (result as ConfigResult.Success).modelIds)
        assertEquals("https://opencode.ai/inference/go/v1/models", fake.url.toString())
        assertEquals("Bearer $key", fake.headers["Authorization"])
        assertFalse(fake.headers.containsKey("anthropic-version"))
    }

    @Test fun goVectorDirectoryListsOnlyEmbeddingModels() {
        val (result, _) = fetch(go.copy(modelId = "text-embedding-3-small", embedding = true), goCatalog)
        assertEquals(listOf("text-embedding-3-small", "qwen3-embedding-8b"), (result as ConfigResult.Success).modelIds)
    }

    @Test fun anthropicDirectoryAddsTheVersionHeaderWithXApiKey() {
        val anthropic = ModelConfig("a", "合成", "anthropic", "https://api.anthropic.com/v1", "claude-haiku-5-5")
        val body = """{"data":[{"type":"model","id":"claude-haiku-5-5"},{"type":"model","id":"claude-sonnet-5-5"}],"has_more":false}"""
        val (result, fake) = fetch(anthropic, body)
        assertEquals(listOf("claude-haiku-5-5", "claude-sonnet-5-5"), (result as ConfigResult.Success).modelIds)
        assertEquals("https://api.anthropic.com/v1/models", fake.url.toString())
        assertEquals(key, fake.headers["x-api-key"])
        assertEquals("2023-06-01", fake.headers["anthropic-version"])
        assertFalse(fake.headers.containsKey("Authorization"))
    }

    @Test fun anthropicConnectionTestUsesTheSameVersionedRouteWithoutModelIds() {
        val anthropic = ModelConfig("a", "合成", "anthropic", "https://api.anthropic.com", "claude-haiku-5-5")
        val (result, fake) = fetch(anthropic, """{"data":[]}""", fetchModels = false)
        assertTrue(result is ConfigResult.Success)
        assertEquals("https://api.anthropic.com/v1/models", fake.url.toString())
        assertEquals("2023-06-01", fake.headers["anthropic-version"])
    }

    @Test fun anthropicDirectoryFollowsHasMorePaginationWithAfterId() {
        val anthropic = ModelConfig("a", "合成", "anthropic", "https://api.anthropic.com/v1", "claude-haiku-5-5")
        val seen = mutableListOf<String>()
        val pages = listOf(
            """{"data":[{"type":"model","id":"claude-haiku-5-5"}],"has_more":true,"last_id":"claude-haiku-5-5"}""",
            """{"data":[{"type":"model","id":"claude-sonnet-5-5"}],"has_more":false,"last_id":"claude-sonnet-5-5"}"""
        )
        val client = HttpsModelClient(HttpsConnectionFactory { url ->
            seen += url.toString()
            Fake(url, pages[seen.size - 1])
        })
        val result = runBlocking { client.request(anthropic, key, fetchModels = true) } as ConfigResult.Success
        assertEquals(listOf("claude-haiku-5-5", "claude-sonnet-5-5"), result.modelIds)
        assertEquals(listOf("https://api.anthropic.com/v1/models", "https://api.anthropic.com/v1/models?after_id=claude-haiku-5-5"), seen)
    }
}
