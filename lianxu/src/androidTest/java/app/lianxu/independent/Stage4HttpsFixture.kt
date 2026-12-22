package app.lianxu.independent

import okhttp3.OkHttpClient
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import java.net.InetAddress
import java.net.Proxy
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.ssl.SSLServerSocket
import kotlin.concurrent.thread

/** A real local TLS origin, trusted only by this fixture. The production URL policy stays in the adapter. */
internal class Stage4HttpsFixture : AutoCloseable {
    val url = "https://journal.example.org/article"
    val requests = CopyOnWriteArrayList<String>()
    private val module = """const terms = ["body", 7]; const response = await fetch("/notice.json"); const data = await response.json(); document.getElementById("app").textContent = data[terms[0]];"""
    private val digest = android.util.Base64.encodeToString(
        java.security.MessageDigest.getInstance("SHA-256").digest(module.toByteArray()), android.util.Base64.NO_WRAP)
    private val identity = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
    private val server = HandshakeCertificates.Builder().heldCertificate(identity).build()
    private val trust = HandshakeCertificates.Builder().addTrustedCertificate(identity.certificate).build()
    private val socket = server.sslContext().serverSocketFactory
        .createServerSocket(0, 8, InetAddress.getByName("127.0.0.1")) as SSLServerSocket
    private val worker = thread(isDaemon = true, name = "stage4-https-fixture") {
        while (!socket.isClosed) try {
            socket.accept().use { connection ->
                connection.soTimeout = 4000
                val input = connection.getInputStream().bufferedReader(Charsets.US_ASCII)
                val request = input.readLine().orEmpty()
                while (!input.readLine().isNullOrEmpty()) { }
                val path = request.split(" ").getOrNull(1).orEmpty()
                requests += request
                val (mime, body) = when (path.substringBefore('?')) {
                    "/static" -> "text/html" to """<!doctype html><html><head><title>书店静态公告</title></head><body><article><h1>书店静态公告</h1><p>本周六的公开读书会在二楼青竹厅举行，下午两点开放签到。请带上报名回执，在一楼服务台领取座位号。</p><p>活动结束后，读者可以把喜欢的段落抄在门口的留言本上，与其他参加活动的读者交流。</p></article></body></html>"""
                    "/article" -> "text/html" to """<!doctype html><html><head><title>河边书店 · 公开活动日历</title><link rel="stylesheet" href="https://cdn.journal.example.org/article.css"></head><body><main id="app"></main><script type="module" crossorigin="anonymous" integrity="sha256-$digest" src="https://cdn.journal.example.org/article.js"></script></body></html>"""
                    "/article.js" -> "application/javascript" to module
                    "/article.css" -> "text/css" to "main { white-space: pre-wrap }"
                    "/notice.json" -> "application/json" to """{"body":"河边书店本周六的夜读会在晚上七点四十分开始，集合地点是二楼枫叶阅览室。入场口令为松果七号。请提前十分钟到服务台签到，自带一本想要分享的书。"}"""
                    else -> "text/plain" to ""
                }
                val bytes = body.toByteArray(Charsets.UTF_8)
                val status = if (bytes.isEmpty()) "404 Not Found" else "200 OK"
                val policy = when (path) {
                    "/article" -> "Content-Security-Policy: default-src 'self'; script-src https://cdn.journal.example.org; style-src https://cdn.journal.example.org\r\n"
                    "/article.js" -> "Access-Control-Allow-Origin: https://journal.example.org\r\n"
                    else -> ""
                }
                connection.getOutputStream().apply {
                    write("HTTP/1.1 $status\r\nContent-Type: $mime; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n${policy}\r\n".toByteArray())
                    write(bytes)
                    flush()
                }
            }
        } catch (e: java.io.IOException) {
            if (!socket.isClosed) throw e
        }
    }
    private val client = OkHttpClient.Builder().proxy(Proxy.NO_PROXY).followRedirects(false).followSslRedirects(false)
        .sslSocketFactory(trust.sslSocketFactory(), trust.trustManager)
        .addInterceptor { chain ->
            val req = chain.request()
            val expectedHost = when (req.url.encodedPath) {
                "/article.js", "/article.css" -> "cdn.journal.example.org"
                else -> "journal.example.org"
            }
            check(req.url.host == expectedHost && req.method == "GET" && req.header("Cookie") == null)
            chain.proceed(req.newBuilder().url(req.url.newBuilder().host("localhost").port(socket.localPort).build()).build())
        }.build()
    val wire = PublicWebTransport(client)
    override fun close() {
        socket.close()
        worker.join(2000)
        client.connectionPool.evictAll()
    }
}
