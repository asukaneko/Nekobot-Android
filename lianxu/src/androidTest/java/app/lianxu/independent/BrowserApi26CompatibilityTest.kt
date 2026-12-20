package app.lianxu.independent

import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.filters.SdkSuppress
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@SdkSuppress(minSdkVersion = 26, maxSdkVersion = 26)
class BrowserApi26CompatibilityTest {
    @get:Rule(order = 0) val fixture = MockChatFixture()
    @get:Rule(order = 1) val host = ActivityScenarioRule(LianxuActivity::class.java)

    @Test fun staticHttpsArticleIsReadableAndDynamicShellStopsBeforeOpeningAWebView(): Unit = runBlocking {
        Stage4HttpsFixture().use { site ->
            val api = ToolboxNetwork(site.wire)
            val staticUrl = site.url.substringBeforeLast('/') + "/static"
            val evidence = api.read(staticUrl).single()
            assertEquals(staticUrl, evidence.url)
            assertTrue(evidence.excerpt.startsWith("网页正文："))
            assertTrue("二楼青竹厅" in evidence.excerpt)
            val shell = runCatching { api.read(site.url) }.exceptionOrNull()
            assertTrue(shell is StaticPageNeedsBrowser)
            val engine = ControlledSystemWebViewEngine(rendererFactory = { error("旧内核不应创建渲染器") })
            host.scenario.onActivity {
                engine.attach(it)
                assertFalse(engine.available(it))
            }
            try {
                val failure = runCatching {
                    engine.read("api26", "reader", (shell as StaticPageNeedsBrowser).url, engine.generation, 1, true) { true }
                }.exceptionOrNull()
                assertTrue(failure is BrowserReadUnavailable && "内核较旧" in failure.message.orEmpty())
                assertEquals(0, engine.openPages.value)
                assertEquals(listOf("GET /static HTTP/1.1", "GET /article HTTP/1.1"), site.requests.toList())
            } finally {
                host.scenario.onActivity(engine::detach)
            }
        }
    }
}
