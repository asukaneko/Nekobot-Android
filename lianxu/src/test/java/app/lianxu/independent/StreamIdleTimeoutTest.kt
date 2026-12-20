package app.lianxu.independent

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.SocketException
import java.net.URL
import java.security.cert.Certificate
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

/** 合成半开卡死流：首字节前沿用总预算，首字节后 45s（测试用毫秒级）无字节即 TIMEOUT。 */
class StreamIdleTimeoutTest {
    private val config = ModelConfig("fake", "合成", "custom", "https://example.invalid/v1", "fake-model", 16000, 2048)
    private val key = "synthetic-key-only"

    private class GateStream : InputStream() {
        private val queue = LinkedBlockingQueue<Byte>()
        @Volatile var cleanEof = false
        @Volatile var disconnected = false
        fun feed(bytes: ByteArray) { bytes.forEach { queue.put(it) } }
        private fun next(): Byte {
            while (true) {
                if (disconnected) throw SocketException("Socket closed")
                if (cleanEof && queue.isEmpty()) throw StreamExhausted()
                try {
                    return queue.poll(50, TimeUnit.MILLISECONDS) ?: continue
                } catch (ie: InterruptedException) {
                    Thread.currentThread().interrupt()
                    if (disconnected) throw SocketException("Socket closed")
                    throw ie
                }
            }
        }
        override fun read(): Int = next().toInt() and 0xff
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val first = next()
            b[off] = first
            var n = 1
            while (n < len) {
                val x = queue.poll() ?: break
                if (disconnected) throw SocketException("Socket closed")
                b[off + n] = x
                n++
            }
            return n
        }
    }
    private class StreamExhausted : java.io.IOException("clean eof in test")

    private class IdleFake(url: URL, val gate: GateStream) : HttpsURLConnection(url) {
        val sent = ByteArrayOutputStream()
        override fun connect() {}
        override fun disconnect() { gate.disconnected = true }
        override fun usingProxy() = false
        override fun getOutputStream(): OutputStream = sent
        override fun getResponseCode() = 200
        override fun getContentType() = "text/event-stream"
        override fun getInputStream(): InputStream = gate
        override fun getCipherSuite() = ""
        override fun getLocalCertificates(): Array<Certificate>? = null
        override fun getServerCertificates(): Array<Certificate> = emptyArray()
    }

    private fun sse(vararg payloads: String) = payloads.joinToString("") { "data: $it\n\n" }
    private fun contentChunk(text: String) =
        """{"choices":[{"index":0,"delta":{"content":"$text"},"finish_reason":null}]}"""
    private fun finishChunk() = """{"choices":[{"index":0,"delta":{},"finish_reason":"stop"}]}"""

    private fun request(idleMs: Int, totalMs: Int) = TextChatRequest(
        listOf(WireMessage("user", "hi")), 256, timeoutMillis = totalMs, streamIdleTimeoutMillis = idleMs
    )
    private fun client(gate: GateStream) = HttpsTextChatClient(HttpsConnectionFactory { IdleFake(it, gate) })

    @Test fun slowFirstByteWithinTotalBudgetIsNotKilled() = runBlocking {
        val gate = GateStream()
        val job = async {
            val events = mutableListOf<TextStreamEvent>()
            client(gate).streamEvents(config, key, request(300, 30_000)) { events += it }
        }
        delay(600)
        gate.feed(sse(contentChunk("你好"), finishChunk(), "[DONE]").toByteArray())
        val result = job.await()
        assertTrue(result is TextChatResult.Success)
        assertEquals("你好", (result as TextChatResult.Success).text)
    }

    @Test fun continuousBytesAcrossIdleWindowsSucceed() = runBlocking {
        val gate = GateStream()
        val feeder = launch(Dispatchers.Default) {
            repeat(20) {
                gate.feed(":hb\n".toByteArray())
                delay(50)
            }
            gate.feed((":" + "x".repeat(4000)).toByteArray())
            delay(50)
            gate.feed("\n\n".toByteArray())
            delay(50)
            gate.feed(sse(contentChunk("好"), finishChunk(), "[DONE]").toByteArray())
        }
        val result = client(gate).streamEvents(config, key, request(300, 30_000)) {}
        feeder.join()
        assertTrue(result is TextChatResult.Success)
        assertEquals("好", (result as TextChatResult.Success).text)
    }

    @Test fun stallAfterFirstByteFailsFastWithIdleTimeout() = runBlocking {
        val gate = GateStream()
        gate.feed(sse(contentChunk("hi")).toByteArray())
        val started = System.currentTimeMillis()
        val result = client(gate).streamEvents(config, key, request(300, 30_000)) {}
        val elapsed = System.currentTimeMillis() - started
        assertTrue(result is TextChatResult.Failure)
        assertEquals(ChatFailure.TIMEOUT, (result as TextChatResult.Failure).reason)
        assertTrue("elapsed=$elapsed", elapsed < 10_000)
    }

    @Test fun userCancelPropagatesWithoutIdleTimeout() = runBlocking {
        val gate = GateStream()
        val feeder = launch(Dispatchers.Default) {
            repeat(20) {
                gate.feed(":hb\n".toByteArray())
                delay(50)
            }
        }
        var outcome: Any? = null
        val job = launch {
            try {
                outcome = client(gate).streamEvents(config, key, request(300, 30_000)) {}
            } catch (e: CancellationException) {
                outcome = e
                throw e
            }
        }
        delay(350)
        job.cancelAndJoin()
        feeder.cancelAndJoin()
        assertTrue(outcome is CancellationException)
    }
}
