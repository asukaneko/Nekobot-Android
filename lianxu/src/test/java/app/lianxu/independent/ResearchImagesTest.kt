package app.lianxu.independent

import com.fleeksoft.ksoup.Ksoup
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 按需看图：只在文字不够、对方问的就是画面时才取一张；广告图跳过，取不到就当作没看过。 */
class ResearchImagesTest {
    private val server = MockWebServer()
    private lateinit var wire: PublicWebTransport
    private val page = "https://example.invalid/events/bookfair"

    @Before fun setUp() {
        server.start()
        val client = OkHttpClient.Builder().followRedirects(false).addInterceptor { chain ->
            val request = chain.request()
            chain.proceed(request.newBuilder().url(server.url(request.url.encodedPath)).build())
        }.build()
        wire = PublicWebTransport(client)
    }

    @After fun close() = server.shutdown()

    private fun html(body: String) = "<html><body><article>$body</article></body></html>"

    @Test fun candidatesSkipIconsAdsAndDataUrisAndKeepFigureCaptions() {
        val document = Ksoup.parse(html(
            """
            <figure><img src="/img/hall.png" alt="展厅入口"><figcaption>展厅入口实拍</figcaption></figure>
            <img src="/img/qr.png" alt="扫码关注二维码">
            <img src="/img/logo.png" alt="站内导航">
            <img src="data:image/png;base64,AAAA" alt="内联占位">
            <img src="/img/icon.png" alt="" width="16" height="16">
            <img data-src="/img/menu.jpg" alt="周末菜单">
            <img srcset="/img/crowd.webp 1x, /img/crowd@2x.webp 2x" alt="现场人流">
            """.trimIndent(),
        ), page)
        val urls = ResearchImages.candidates(document, page).map { it.url }
        assertEquals(
            listOf(
                "https://example.invalid/img/hall.png",
                "https://example.invalid/img/menu.jpg",
                "https://example.invalid/img/crowd.webp",
            ),
            urls,
        )
        val first = ResearchImages.candidates(document, page).first()
        assertEquals("展厅入口", first.alt)
        assertTrue(first.context.contains("展厅入口实拍"))
    }

    @Test fun browserCandidatesAreFilteredTheSameWay() {
        val raw = JSONArray()
            .put(JSONObject().put("url", "https://example.invalid/img/hall.png").put("alt", "展厅入口").put("context", "入口处"))
            .put(JSONObject().put("url", "https://example.invalid/img/banner.png").put("alt", "活动 banner"))
            .put(JSONObject().put("url", "http://example.invalid/img/plain.png").put("alt", "非公开地址"))
        val kept = ResearchImages.browser(raw)
        assertEquals(1, kept.size)
        assertEquals("https://example.invalid/img/hall.png", kept.single().url)
        assertTrue(ResearchImages.browser(null).isEmpty())
    }

    @Test fun imageIsOnlyWantedWhenTextIsThinOrTheQuestionIsAboutThePicture() {
        val images = listOf(
            PageImage("https://example.invalid/img/menu.jpg", "菜单", "周末菜单"),
            PageImage("https://example.invalid/img/hall.png", "展厅入口", "入口处"),
        )
        val longText = "展厅在二层，周末开到二十一点。".repeat(60)
        // 看图能力关了就不看图。
        assertNull(ResearchImages.wanted("展厅在几层", longText, images, vision = false))
        // 文字够用，问题也不是问画面。
        assertNull(ResearchImages.wanted("展厅在几层", longText, images, vision = true))
        // 对方问的就是画面。
        val wanted = ResearchImages.wanted("入口长什么样子", longText, images, vision = true)
        assertEquals("https://example.invalid/img/hall.png", wanted?.url)
        // 文字太薄，配图能补。
        val thin = ResearchImages.wanted("周末菜单有什么", "未取到正文。", images, vision = true)
        assertEquals("https://example.invalid/img/menu.jpg", thin?.url)
        assertNull(ResearchImages.wanted("展厅在几层", longText, emptyList(), vision = true))
    }

    @Test fun fetchRejectsWrongTypeForbiddenAndTinyPayloads() = runBlocking {
        val png = ByteArray(2048) { 7 }
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "image/png").setBody(Buffer().write(png)))
        server.enqueue(MockResponse().setResponseCode(403))
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "text/html").setBody("<html></html>"))
        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "image/png").setBody(Buffer().write(ByteArray(8))))

        server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "image/gif").setBody(Buffer().write(png)))
        val image = requireNotNull(ResearchImages.fetch("https://example.invalid/img/hall.png", wire))
        assertEquals("image/png", image.mime)
        assertEquals(png.size.toLong(), image.size)
        assertNull(ResearchImages.fetch("https://example.invalid/img/hall.png", wire))
        assertNull(ResearchImages.fetch("https://example.invalid/img/hall.png", wire))
        assertNull(ResearchImages.fetch("https://example.invalid/img/hall.png", wire))
        assertNull(ResearchImages.fetch("https://example.invalid/img/hall.png", wire))
    }

    @Test fun nonPublicAddressesAreNeverFetched() = runBlocking {
        assertNull(ResearchImages.fetch("http://example.invalid/img/hall.png", wire))
        assertNull(ResearchImages.fetch("https://127.0.0.1/img/hall.png", wire))
        assertEquals(0, server.requestCount)
        assertNotNull(wire)
        assertFalse(ResearchImages.MAX_BYTES > 5_000_000)
    }
}
