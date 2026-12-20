package app.lianxu.independent

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.security.cert.Certificate
import javax.net.ssl.HttpsURLConnection

class HttpUsageTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var journal: DiagnosticJournal
    private val config = ModelConfig("fixture", "fixture", "custom", "https://example.invalid/v1", "fixture", 16000, 2048)
    private val request = TextChatRequest(listOf(WireMessage("user", "hello")), 256)
    private val finish = """{"choices":[{"delta":{"content":"ok"},"finish_reason":"stop"}]}"""

    @Before fun start() {
        journal = DiagnosticJournal(tmp.newFolder(), "test")
        Diagnostics.installForTest(journal)
    }

    @After fun stop() {
        Diagnostics.installForTest(null)
        journal.close()
    }

    private fun receive(body: String, stream: Boolean): TextChatResult = runBlocking {
        val sent = ByteArrayOutputStream()
        val client = HttpsTextChatClient(HttpsConnectionFactory { url ->
            object : HttpsURLConnection(url) {
                override fun getInputStream() = body.byteInputStream()
                override fun getOutputStream() = sent
                override fun getResponseCode() = 200
                override fun getContentType() = if (stream) "text/event-stream" else "application/json"
                override fun getCipherSuite() = "fixture"
                override fun getLocalCertificates(): Array<Certificate>? = null
                override fun getServerCertificates(): Array<Certificate> = emptyArray()
                override fun connect() {}
                override fun disconnect() {}
                override fun usingProxy() = false
            }
        })
        val result = if (stream) client.streamEvents(config, "fixture-key", request) {} else client.complete(config, "fixture-key", request)
        val expected = ByteArrayOutputStream()
        ImageWire.write(ImageWire.body(config, request, stream), request, expected)
        assertArrayEquals(expected.toByteArray(), sent.toByteArray())
        assertFalse(sent.toString("UTF-8").contains("stream_options"))
        result
    }

    private fun complete(usage: String) = receive("""{"choices":[{"message":{"content":"ok"},"finish_reason":"stop"}],"usage":$usage}""", false)
    private fun stream(vararg frames: String) = receive(frames.joinToString("") { "data: $it\n\n" }, true)
    private fun rows() = journal.export(false).decodeToString().lineSequence().filter(String::isNotBlank)
        .map { JsonParser.parseString(it).asJsonObject }.filter { it["event"]?.asString == "http.usage" }
        .map { it["data"].asJsonObject.entrySet().associate { (name, value) -> name to value.asLong } }.toList()

    private fun ok(result: TextChatResult) = assertEquals("ok", (result as TextChatResult.Success).text)

    @Test fun nestedCacheZeroWinsAndAllCountsSurviveBasicExport() {
        ok(complete("""{"prompt_tokens":40,"completion_tokens":2,"total_tokens":42,"prompt_tokens_details":{"cached_tokens":0,"cache_creation_tokens":12},"prompt_cache_hit_tokens":30,"cache_read_input_tokens":25,"prompt_cache_miss_tokens":40}"""))
        assertEquals(listOf(mapOf("input_count" to 40L, "output_count" to 2L, "total_count" to 42L,
            "cache_read_count" to 0L, "cache_write_count" to 12L, "cache_miss_count" to 40L)), rows())
    }

    @Test fun readsProviderAliasesAndPreservesMissingCounts() {
        ok(complete("""{"prompt_cache_hit_tokens":17,"cache_read_input_tokens":1,"prompt_cache_miss_tokens":3}"""))
        ok(complete("""{"input_tokens":3,"output_tokens":2.0,"cache_read_input_tokens":17,"cache_creation_input_tokens":8,"prompt_tokens_details":{"cache_creation_tokens":1}}"""))
        assertEquals(listOf(mapOf("cache_read_count" to 17L, "cache_miss_count" to 3L),
            mapOf("input_count" to 3L, "output_count" to 2L, "cache_read_count" to 17L, "cache_write_count" to 8L)), rows())
    }

    @Test fun invalidCountsAreSkippedIndividually() {
        ok(complete("""{"prompt_tokens":"5","completion_tokens":true,"total_tokens":4.1,"cache_read_input_tokens":-1,"cache_creation_input_tokens":1e40,"prompt_cache_miss_tokens":0}"""))
        ok(complete("false"))
        assertEquals(listOf(mapOf("cache_miss_count" to 0L)), rows())
    }

    @Test fun usageOnDeltaAndFinishDoesNotEatText() {
        ok(stream("""{"choices":[{"delta":{"content":"o"}}],"usage":{"prompt_tokens":8}}""",
            """{"choices":[{"delta":{"content":"k"},"finish_reason":"stop"}],"usage":{"total_tokens":10}}""", "[DONE]"))
        ok(stream("""{"choices":[{"delta":{"content":"ok"}}],"usage":{"output_tokens":2}}""",
            """{"choices":[{"finish_reason":"stop"}],"usage":false}""", "[DONE]"))
        assertEquals(listOf(mapOf("total_count" to 10L), mapOf("output_count" to 2L)), rows())
    }

    @Test fun onlyLastRecognizedTailSnapshotIsReportedOnce() {
        ok(stream(finish, """{"choices":[],"usage":{"total_tokens":7}}""", "[DONE]"))
        ok(stream(finish, """{"choices":null,"usage":{"total_tokens":9}}""", "[DONE]"))
        ok(stream(finish, """{"choices":[],"usage":{"input_tokens":5,"cache_read_input_tokens":2}}""",
            """{"usage":{"output_tokens":3}}""", """{"choices":[],"usage":{"output_tokens":"4"}}""", "[DONE]"))
        assertEquals(listOf(mapOf("total_count" to 7L), mapOf("total_count" to 9L), mapOf("output_count" to 3L)), rows())
    }

    @Test fun missingOrMalformedChoicesStillRejectUnlessPureUsageTail() {
        fun rejected(check: String, vararg frames: String) {
            val failure = stream(*frames) as TextChatResult.Failure
            assertTrue(failure.detail, failure.detail.contains(check))
        }
        val usage = """{"usage":{"total_tokens":2}}"""
        rejected("no_choices", usage, finish, "[DONE]")
        rejected("no_choices", """{"choices":null,"usage":{"total_tokens":5}}""", finish, "[DONE]")
        rejected("no_choices", finish, """{"usage":{"total_tokens":false}}""", "[DONE]")
        rejected("no_choices", finish, """{"choices":null,"usage":{"total_tokens":false}}""", "[DONE]")
        rejected("no_choices", finish, """{"choices":{},"usage":{"total_tokens":5}}""", "[DONE]")
        rejected("service_error", finish, """{"error":{},"usage":{"total_tokens":5}}""", "[DONE]")
        rejected("after_finish", finish, finish, "[DONE]")
        rejected("done_before_finish", """{"choices":[],"usage":{"total_tokens":5}}""", "[DONE]")
        rejected("incomplete", finish, usage)
    }

    @Test fun basicProjectionLimitsUsageFieldsToTheirOwnEvent() {
        val input = JsonObject().apply { addProperty("input_count", 4); addProperty("private_extra", "unknown") }
        val expected = JsonObject().apply { addProperty("input_count", 4) }
        assertEquals(expected, BasicDiagnosticFields.project("http.usage", input))
        assertNull(BasicDiagnosticFields.project("http.response", input))
    }
}
