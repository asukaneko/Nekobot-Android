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

/** Memory embedding requests over fake connections: Go session headers only on the verified route. */
class MemoryVectorIndexTest {
    private val key = "synthetic-embedding-key-0001"
    private val vectorBody = """{"data":[{"index":0,"embedding":[0.5,0.25]}]}"""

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

    private fun embed(config: ModelConfig, seen: MutableList<Fake>): List<DoubleArray> = runBlocking {
        HttpsMemoryEmbeddingClient(HttpsConnectionFactory { url -> Fake(url, vectorBody).also { seen += it } })
            .embed(ModelCredential(config, key, "stamp-1"), listOf("合成记忆"), 5000)
    }

    private val go = ModelConfig("e", "合成", "opencode-go", "https://opencode.ai/inference/go/openai/v1", "text-embedding-3-small", 64000, 2048, embedding = true)

    @Test fun goVectorRequestsCarryTheGoSessionHeadersOnTheVerifiedRoute() {
        val seen = mutableListOf<Fake>()
        val vectors = embed(go, seen)
        assertEquals(listOf(2), vectors.map { it.size })
        val fake = seen.single()
        assertEquals("https://opencode.ai/inference/go/openai/v1/embeddings", fake.url.toString())
        assertEquals("Bearer $key", fake.headers["Authorization"])
        assertEquals(ProviderRequestMetadata.USER_AGENT, fake.headers["User-Agent"])
        assertEquals("lianxu-embedding", fake.headers["x-opencode-session"])
    }

    @Test fun unverifiedGoRouteNeverSendsAVectorRequest() {
        val seen = mutableListOf<Fake>()
        val unverified = go.copy(baseUrl = "https://example.invalid/v1")
        assertTrue(runCatching { embed(unverified, seen) }.isFailure)
        assertTrue(seen.isEmpty())
    }

    @Test fun otherProvidersNeverReceiveGoHeaders() {
        val seen = mutableListOf<Fake>()
        val custom = ModelConfig("e", "合成", "custom", "https://example.invalid/v1", "my-embedding", 64000, 2048, embedding = true)
        embed(custom, seen)
        val fake = seen.single()
        assertFalse(fake.headers.containsKey("x-opencode-session"))
        assertFalse(fake.headers["User-Agent"] == ProviderRequestMetadata.USER_AGENT)
    }
}
