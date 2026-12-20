package app.lianxu.independent

import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Dns
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Ignore
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList

internal const val MDN_PAGE = "https://mdn.github.io/learning-area/javascript/oojs/json/heroes-finished.html"
internal const val DOCS_PAGE = "https://microsoft.github.io/Web-Dev-For-Beginners/"

internal class PublicPageFixture {
    val requests = CopyOnWriteArrayList<String>()
    val folder = File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), "real-webview").apply { mkdirs() }
    private val records = InstrumentationRegistry.getArguments().getString("dns").orEmpty().split("~")
        .filter { "=" in it }.associate { it.substringBefore("=") to InetAddress.getByName(it.substringAfter("=")) }
    val wire = PublicWebTransport(PublicWebTransport().client.newBuilder().dns(PublicWeb.publicDns(object : Dns {
        override fun lookup(hostname: String): List<InetAddress> =
            records[hostname]?.let(::listOf) ?: Dns.SYSTEM.lookup(hostname)
    })).addNetworkInterceptor { chain ->
        chain.proceed(chain.request()).also { requests += "${it.code} ${it.request.url} ${it.body?.contentLength()}" }
    }.build())
}

@Ignore("手动公网探针：需要联网并使用 instrumentation 参数 page 启用")
class BrowserPublicProbeTest {
    @get:Rule(order=0) val fixture = MockChatFixture()
    @get:Rule(order=1) val activity = ActivityScenarioRule(LianxuActivity::class.java)
    @Test fun modelTransport() {
        assumeTrue(InstrumentationRegistry.getArguments().containsKey("modelProbe"))
        val conn = java.net.URL("https://amr-link.open-design.ai/v1/models").openConnection() as javax.net.ssl.HttpsURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        try { assertEquals(401, conn.responseCode) } finally { conn.disconnect() }
    }

    @Test fun probe() = runBlocking {
        val arg = InstrumentationRegistry.getArguments()
        assumeTrue(arg.containsKey("page"))
        val url = if (arg.getString("page") == "mdn") MDN_PAGE else DOCS_PAGE
        val fixture = PublicPageFixture()
        val renderer = SystemBrowserPageRenderer(fixture.wire)
        lateinit var host: LianxuActivity
        activity.scenario.onActivity { host = it }
        val outcome = StringBuilder()
        try {
            val fallback = runCatching { ToolboxNetwork(fixture.wire).read(url) }.exceptionOrNull()
            outcome.appendLine("static: ${fallback?.javaClass?.simpleName} ${fallback?.message}")
            assertTrue("static fallback required", fallback is StaticPageNeedsBrowser)
            val rendered = withTimeout(22000) { renderer.render(host, url, { true }, {}, {}) }
            outcome.appendLine(rendered.url).appendLine(rendered.text)
            assertTrue(rendered.text.contains(if (url == MDN_PAGE) "Dan Jukes" else "24 lessons"))
        } finally {
            activity.scenario.onActivity { renderer.destroy() }
            File(fixture.folder, "probe-${arg.getString("page")}.txt").writeText(outcome.toString() + fixture.requests.joinToString("\n"))
        }
    }
}
