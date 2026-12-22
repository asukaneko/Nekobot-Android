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

    @Test fun openrouterEmbeddingDirectoryUsesEmbeddingsModelsWhileChatAndKeyStayUnchanged() {
        val config = ModelConfig("or", "合成", "openrouter", "https://openrouter.ai/api/v1", "openai/text-embedding-3-small", embedding = true)
        val body = """{"data":[{"id":"openai/text-embedding-3-small"},{"id":"qwen/qwen3-embedding-8b"}]}"""
        val (embeddingResult, embeddingFake) = fetch(config, body)
        assertEquals(listOf("openai/text-embedding-3-small", "qwen/qwen3-embedding-8b"), (embeddingResult as ConfigResult.Success).modelIds)
        assertEquals("https://openrouter.ai/api/v1/embeddings/models", embeddingFake.url.toString())
        val (chatResult, chatFake) = fetch(config.copy(embedding = false), body)
        assertTrue(chatResult is ConfigResult.Success)
        assertEquals("https://openrouter.ai/api/v1/models", chatFake.url.toString())
        val (keyResult, keyFake) = fetch(config, """{"data":{"label":"synthetic"}}""", fetchModels = false)
        assertTrue(keyResult is ConfigResult.Success)
        assertEquals("https://openrouter.ai/api/v1/key", keyFake.url.toString())
    }

    @Test fun goDirectoryCarriesOnlySanitizedCapabilityFields() {
        val body="""{"data":[{"id":"future-model","recommended_api":"responses","api":{"responses":{},"chat-completions":{}},"capabilities":{"reasoning":{"effort":["low","high","bogus value"]}},"limit":{"context":200000,"output":16384},"type":"chat","context_length":999999,"base_url":"https://secret.invalid/v1","key":"synthetic-directory-key-0001"},{"id":"future-embed","api":{"embeddings":{}},"type":"embedding"},{"id":"bad id","api":{"messages":{}}}]}"""
        val (result, _) = fetch(go, body)
        val success=result as ConfigResult.Success
        assertEquals(listOf("future-model"),success.modelIds)
        val entry=success.directory.single{it.id=="future-model"}
        assertEquals("responses",entry.recommendedApi)
        assertEquals(setOf("responses","chat-completions"),entry.apis)
        assertEquals(setOf("low","high"),entry.efforts)
        assertEquals(200000,entry.context);assertEquals(16384,entry.output);assertEquals("chat",entry.type)
        assertTrue(success.directory.none{it.id.contains("synthetic-directory-key-0001")})
        val embed=success.directory.single{it.id=="future-embed"}
        assertTrue(embed.isEmbeddingOnly())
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
