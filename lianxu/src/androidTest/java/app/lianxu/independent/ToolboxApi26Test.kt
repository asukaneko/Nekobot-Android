package app.lianxu.independent

import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Test

class ToolboxApi26Test {
    @Test fun chineseStaticArticleAndEmptyShell() = runBlocking {
        // Exercise OkHttp's Android platform initialization and dial-time DNS guard without external traffic.
        val denied = runCatching {
            PublicWebTransport().use(Request.Builder().url("https://localhost/").build()) { error("只读客户端访问了回环地址") }
        }.exceptionOrNull()
        assertTrue(denied is java.net.UnknownHostException)
        val article = "河边书店周六早上九点开门，下午举办阅读分享会。".repeat(8)
        val html = "<html><head><title>河边书店</title><meta charset='GB18030'></head><body><nav>广告导航</nav><article><h1>河边书店</h1><p>$article</p></article></body></html>"
        val decoded = ToolboxNetwork.decodePage(html.toByteArray(charset("GB18030")),"text/html".toMediaType())
        val result = ToolboxNetwork.extractPage("https://bookshop.example/story",decoded).single()
        assertTrue(result.excerpt.startsWith("网页正文"))
        assertTrue(result.excerpt.contains("周六早上九点"))
        assertFalse(result.excerpt.contains("广告导航"))
        assertTrue(ToolboxNetwork.extractPage("https://bookshop.example/shell","<div id='app'></div><script>init()</script>").isEmpty())
    }
}
