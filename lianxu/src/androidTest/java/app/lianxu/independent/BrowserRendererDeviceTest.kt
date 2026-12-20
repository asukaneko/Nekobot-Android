package app.lianxu.independent

import android.app.Activity
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class BrowserRendererDeviceTest {
    @get:Rule(order=0) val fixture=MockChatFixture()
    @get:Rule(order=1) val activity=ActivityScenarioRule(LianxuActivity::class.java)

    /**
     * The WebView runs in the module's ":lianxu_web" process. Rendering must not change the
     * host process's CookieManager acceptance state or its existing cookies, and must not
     * attach any WebView to the host activity.
     */
    @SdkSuppress(minSdkVersion=29)
    @Test fun isolatedRendererLeavesHostCookiesAndViewHierarchyUntouched(): Unit = runBlocking {
        val wire=PublicWebTransport(OkHttpClient.Builder().addInterceptor { chain ->
            val doc="<style>body.guarded [data-note=private]{display:none}</style><body class='guarded'><main id='entry'></main><div class='private' data-note='private'></div>"+
                "<script>document.getElementById('entry').textContent='公开活动已开始';document.querySelector('.private').textContent='不可见的文字';</script>"
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
                .body(doc.toResponseBody("text/html".toMediaType())).build()
        }.build())
        val cookies=CookieManager.getInstance()
        val origin="https://public.example.org"
        cookies.setAcceptCookie(true)
        cookies.setCookie(origin,"host_session=keep; Path=/")
        runCatching { cookies.flush() }
        val acceptBefore=cookies.acceptCookie()
        val cookieBefore=cookies.getCookie(origin)
        assertTrue(acceptBefore)
        assertNotNull(cookieBefore)

        val engine=SystemBrowserPageRenderer(wire)
        val gone=CompletableDeferred<Unit>()
        lateinit var host: Activity
        activity.scenario.onActivity { host=it }
        try {
            val result=withTimeout(15_000) { engine.render(host,"https://public.example.org/read",{true},{}){gone.complete(Unit)} }
            assertEquals("公开活动已开始",result.text)
            assertEquals("https://public.example.org/read",result.url)
            assertFalse(result.text.contains("不可见的文字"))
            activity.scenario.onActivity {
                val parent=it.findViewById<ViewGroup>(android.R.id.content)
                assertFalse((0 until parent.childCount).map(parent::getChildAt).any { child -> child is WebView })
            }
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { engine.destroy() }
        }
        assertEquals("主进程 Cookie 开关被改动",acceptBefore,CookieManager.getInstance().acceptCookie())
        assertTrue(CookieManager.getInstance().acceptCookie())
        assertEquals("主进程已有 Cookie 被改动",cookieBefore,CookieManager.getInstance().getCookie(origin))
        // Clean up the synthetic cookie without touching the acceptance flag.
        CookieManager.getInstance().setCookie(origin,"host_session=; Max-Age=0; Path=/")
    }
}
