package app.lianxu.independent

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class BrowserNetworkGateTest {
    private fun gate(
        maxRequests: Int = 40,
        maxBytes: Long = 4L * 1024 * 1024,
        handler: (okhttp3.Request) -> Response
    ): BrowserNetworkGate {
        val client = OkHttpClient.Builder().addInterceptor { chain -> handler(chain.request()) }.build()
        return BrowserNetworkGate(PublicWebTransport(client), { true }, maxRequests, maxBytes)
    }

    private fun ok(req: okhttp3.Request, body: String, mime: String, headers: Map<String, String> = emptyMap()): Response {
        val b = Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(body.toResponseBody(mime.toMediaType()))
        headers.forEach { (k, v) -> b.addHeader(k, v) }
        return b.build()
    }

    @Test fun allowsModernCdnScriptsStripsCookiesAndInjectsSandboxCsp() {
        val seen = mutableListOf<String>()
        val g = gate { req ->
            seen += req.url.toString()
            when (req.url.host) {
                "docs.example.org" -> ok(req, "<html><body><div id='app'></div></body></html>", "text/html",
                    mapOf("Set-Cookie" to "sid=secret", "Content-Security-Policy" to "script-src 'self'"))
                "cdn.example.net" -> ok(req, "const items=[1,2,3]; export default () => items.map(n=>`#\${n}`);", "application/javascript")
                else -> error("unexpected ${req.url}")
            }
        }
        val main = g.intercept("GET", "https://docs.example.org/guide", isMainFrame = true)
        assertEquals(200, main.statusCode)
        assertEquals("https://docs.example.org/guide", g.finalMainUrl)
        assertFalse(main.headers.keys.any { it.equals("Set-Cookie", ignoreCase = true) })
        assertEquals("script-src 'self', " + BrowserNetworkGate.SANDBOX_CSP, main.headers["Content-Security-Policy"])

        val cdn = g.intercept("GET", "https://cdn.example.net/app.mjs", isMainFrame = false)
        assertEquals(200, cdn.statusCode)
        assertNull(cdn.headers["Access-Control-Allow-Origin"])
        assertEquals(2, seen.size)
    }

    @Test fun blocksNonGetPrivateHostsAndPrivateRedirects() {
        var hits = 0
        val g = gate { req ->
            hits++
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(302).message("Found")
                .header("Location", "https://127.0.0.1/secret")
                .body("".toResponseBody("text/plain".toMediaType())).build()
        }
        assertEquals(403, g.intercept("POST", "https://docs.example.org/submit", false).statusCode)
        assertEquals(403, g.intercept("GET", "http://docs.example.org/plain", true).statusCode)
        assertEquals(403, g.intercept("GET", "file:///etc/hosts", false).statusCode)
        assertEquals(403, g.intercept("GET", "https://127.0.0.1/admin", false).statusCode)
        assertEquals(0, hits)

        val redirected = g.intercept("GET", "https://docs.example.org/jump", true)
        assertEquals(403, redirected.statusCode)
        assertEquals("网页跳转目标无效。", g.mainFrameFailure)
    }

    @Test fun skipsMediaSubresourcesWithoutNetworkCallsAndEnforcesBudget() {
        var hits = 0
        val g = gate(maxRequests = 2, maxBytes = 64) { req ->
            hits++
            ok(req, "0123456789".repeat(4), "text/plain")
        }
        assertEquals(204, g.intercept("GET", "https://cdn.example.org/hero.png", false).statusCode)
        assertEquals(204, g.intercept("GET", "https://cdn.example.org/font.woff2", false).statusCode)
        assertEquals(0, hits)

        assertEquals(200, g.intercept("GET", "https://docs.example.org/a", false).statusCode)
        assertEquals(502, g.intercept("GET", "https://docs.example.org/b", false).statusCode)
        assertEquals(403, g.intercept("GET", "https://docs.example.org/c", false).statusCode)
        assertEquals(2, hits)
    }

    @Test fun redirectHopsSpendRequestsAndFinalMainUrlKeepsItsOrigin() {
        fun redirected(budget: Int) = gate(maxRequests = budget) { req ->
            if (req.url.host == "docs.example.org")
                ok(req, "", "text/html").newBuilder().code(302).header("Location", "https://cdn.example.org/guide/").build()
            else ok(req, "<main>Latest</main>", "text/html; charset=iso-8859-1")
        }
        assertEquals(403, redirected(1).intercept("GET", "https://docs.example.org/start", true).statusCode)
        val loaded = redirected(2)
        assertEquals("ISO-8859-1", loaded.intercept("GET", "https://docs.example.org/start", true).encoding)
        assertEquals("https://cdn.example.org/guide/", loaded.finalMainUrl)
        assertEquals(403, redirected(2).intercept("GET", "https://docs.example.org/start", false).statusCode)
    }

    @Test fun concurrentBodiesShareOneBudget() {
        val rendezvous = java.util.concurrent.CyclicBarrier(2)
        val g = gate(maxBytes = 80) { req ->
            rendezvous.await(3, java.util.concurrent.TimeUnit.SECONDS)
            ok(req, "x".repeat(60), "text/plain")
        }
        val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            val results = (1..2).map { index ->
                pool.submit<Int> { g.intercept("GET","https://docs.example.org/$index",false).statusCode }
            }
            assertEquals(listOf(200,502), results.map { it.get(5, java.util.concurrent.TimeUnit.SECONDS) }.sorted())
        } finally { pool.shutdownNow() }
    }

    @Test fun closedPageCancelsItsInFlightRequest() {
        val started = java.util.concurrent.CountDownLatch(1)
        lateinit var call: okhttp3.Call
        val release = java.util.concurrent.CountDownLatch(1)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            call = chain.call()
            started.countDown()
            release.await(3, java.util.concurrent.TimeUnit.SECONDS)
            throw java.io.IOException("closed")
        }.build()
        val gate = BrowserNetworkGate(PublicWebTransport(client), { true })
        val pool = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            val task = pool.submit { gate.intercept("GET","https://docs.example.org/guide",true) }
            assertTrue(started.await(3, java.util.concurrent.TimeUnit.SECONDS))
            gate.close()
            assertTrue(call.isCanceled())
            release.countDown()
            task.get(3, java.util.concurrent.TimeUnit.SECONDS)
            assertEquals(499,gate.intercept("GET","https://docs.example.org/guide",true).statusCode)
        } finally { release.countDown(); pool.shutdownNow() }
    }

    @Test fun detectsLoginAndCaptchaWallText() {
        assertTrue(BrowserNetworkGate.wallText("请先完成验证后继续浏览"))
        assertTrue(BrowserNetworkGate.wallText("Please sign in to continue reading"))
        assertFalse(BrowserNetworkGate.wallText("河边书店本周六夜读会公开公告"))
    }
}
