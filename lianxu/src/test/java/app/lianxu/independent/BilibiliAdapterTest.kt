package app.lianxu.independent

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

class BilibiliAdapterTest {
    private val server = MockWebServer()
    private val requests = CopyOnWriteArrayList<String>()
    private lateinit var adapter: BilibiliAdapter
    private val id = "BV1KNNSeHEwb"
    private val page = "https://www.bilibili.com/video/$id/"

    @Before fun setUp() {
        server.start()
        // Terminate the fixture HTTP requests locally. The adapter still validates each original HTTPS target.
        val client = OkHttpClient.Builder().followRedirects(false).addInterceptor { chain ->
            val request = chain.request()
            check(request.method=="GET" && request.header("Cookie")==null && request.header("Authorization")==null)
            requests += request.url.toString()
            chain.proceed(request.newBuilder().url(server.url(request.url.encodedPath)).build())
        }.build()
        adapter = BilibiliAdapter(PublicWebTransport(client))
    }
    @After fun close() { server.shutdown() }
    private fun response(body: String) = MockResponse().setBody(body)
    private fun entry() = JSONObject().put("bvid",id).put("title","一棵树的年轮").put("desc","公开简介讲年轮。")
        .put("owner",JSONObject().put("name","植物观察员")).put("duration",95).put("pubdate",1700000000).put("tname","自然")
        .put("stat",JSONObject().put("view",1200).put("reply",5).put("like",30).put("danmaku",8).put("coin",7).put("favorite",6))
    private fun html(vararg tracks: JSONObject): String {
        val video = entry().put("subtitle",JSONObject().put("list",JSONArray(tracks.toList())))
        return "<html><head><meta property='video:tag' content='树木'></head><body><script>window.__INITIAL_STATE__="+
            JSONObject().put("videoData",video)+";</script></body></html>"
    }

    @Test fun publicSearchReadsBoundLiteralRowsWithoutExecutingPageScripts() = runBlocking {
        val markup = """
            <script>window.__pinia=(function(a,b,c,d,e,f,g,h){return {search:{result:[{type:a,bvid:b,title:c,author:d,duration:e,description:f,play:g,like:h}]}}}("video","BV1KNNSeHEwb","<em>年轮</em>的秘密","植物观察员","01:35","公开简介，含 { 提示 }",1200,30))</script>
        """.trimIndent()
        server.enqueue(response(markup))
        val row = adapter.query("bilibili_search_videos","年轮 & 生长").single()
        assertEquals(page,row.url)
        assertEquals("年轮的秘密",row.title)
        assertTrue(listOf("植物观察员","01:35","1200","30","公开简介").all { it in row.excerpt })
        assertTrue(requests.single().startsWith("https://search.bilibili.com/video?keyword="))
        assertEquals(1,server.requestCount)
    }

    @Test fun emptySearchAndMissingPublicDataHaveDifferentOutcomes() = runBlocking {
        server.enqueue(response("<html><nav><a href='$page'>推荐视频</a></nav><p>没有找到相关视频</p></html>"))
        assertTrue(adapter.query("bilibili_search_videos","无结果").isEmpty())
        server.enqueue(response("<html><div id='app'></div></html>"))
        assertThrows(IOException::class.java) { runBlocking { adapter.query("bilibili_search_videos","受限") } }
        Unit
    }

    @Test fun searchFollowsOnlySameTermOnOfficialLocalizedResultPages() = runBlocking {
        fun redirect(to: String) = MockResponse().setResponseCode(302).setHeader("Location",to)
        server.enqueue(redirect("/zh-Hans/video/?keyword=Linux"))
        server.enqueue(response("<p>没有找到相关视频</p>"))
        assertTrue(adapter.query("bilibili_search_videos","Linux").isEmpty())
        for (target in listOf("/challenge?keyword=Linux","/all?keyword=other","https://www.bilibili.com/video?keyword=Linux",
            "http://search.bilibili.com/all?keyword=Linux","https://search.bilibili.com:9443/video?keyword=Linux")) {
            server.enqueue(redirect(target))
            assertThrows(IOException::class.java) { runBlocking { adapter.query("bilibili_search_videos","Linux") } }
        }
        assertEquals(7,requests.size)
        assertEquals("https://search.bilibili.com/zh-Hans/video/?keyword=Linux",requests[1])
    }

    @Test fun publicStatisticsAndCanonicalLinkWithNoPublicCaptionClaim() = runBlocking {
        server.enqueue(response(html()))
        val info=adapter.query("bilibili_get_video_info","m.bilibili.com/video/$id?from=test").single()
        assertEquals(page, info.url)
        assertTrue(listOf("播放 1200","弹幕 8","投币 7","收藏 6","评论 5","树木","自然","95 秒","未读取字幕").all { it in info.excerpt })
        assertTrue("未检查是否提供字幕" in info.excerpt)
        assertFalse("无公开字幕" in info.excerpt)
        server.enqueue(response(html()))
        val row=adapter.query("bilibili_get_video_subtitles",id).single()
        assertTrue(row.excerpt.startsWith("仅标题与简介（无公开字幕）"))
        assertTrue(row.excerpt.contains("本次匿名页面") && row.excerpt.contains("公开简介"))
        assertFalse("未检查是否提供字幕" in row.excerpt)
    }

    @Test fun availablePublicTrackYieldsOnlyCaptionText() = runBlocking {
        val src = JSONObject().put("subtitle_url","//i0.hdslb.com/bfs/subtitle/fixture.json")
        server.enqueue(response(html(src)))
        server.enqueue(response("""{"body":[{"content":"第一句讲年轮。"},{"content":"第二句讲生长。"}]}"""))
        val row=adapter.query("bilibili_get_video_subtitles",id).single()
        assertTrue(row.excerpt.startsWith("已读公开字幕"))
        assertTrue(listOf("UP 主 植物观察员","分区 自然","未观看视频画面","字幕节选：","第二句讲生长").all { it in row.excerpt })
        assertEquals(listOf(page,"https://i0.hdslb.com/bfs/subtitle/fixture.json"),requests)
    }

    @Test fun longCaptionKeepsAuthorGenreAndMarksTruncationWithinTheEvidenceLimit() = runBlocking {
        val src = JSONObject().put("subtitle_url","https://i0.hdslb.com/bfs/subtitle/fixture.json")
        server.enqueue(response(html(src)))
        val body = JSONArray().put(JSONObject().put("content","树木🌱".repeat(700)))
        server.enqueue(response(JSONObject().put("body",body).toString()))
        val row = adapter.query("bilibili_get_video_subtitles",id).single()
        assertEquals("一棵树的年轮",row.title)
        assertTrue(listOf("UP 主 植物观察员","分区 自然","未观看视频画面","字幕节选：树木").all { it in row.excerpt })
        assertTrue(row.excerpt.length in 1198..1200 && row.excerpt.endsWith('…'))
        assertFalse(row.excerpt.dropLast(1).last().isHighSurrogate())
    }

    @Test fun publicStructuredMetadataFillsOnlyTheMatchingVideoGenre() = runBlocking {
        val data=html().replace("\"tname\":\"自然\"","\"tname\":\"\"")
        fun schema(url:String,name:String) = "<script type='application/ld+json'>"+JSONObject()
            .put("@type","VideoObject").put("url",url).put("genre",JSONArray().put(name))+"</script>"
        server.enqueue(response(data.replace("</head>",schema("https://www.bilibili.com/video/BV1n84y1i7td/","其他视频分区")+schema(page,"机器人")+"</head>")))
        val result=adapter.query("bilibili_get_video_info",id).single()
        assertTrue("分区 机器人" in result.excerpt)
        assertFalse("其他视频分区" in result.excerpt)
    }

    @Test fun restrictedCaptionsAndExternalTracksNeverProduceInventedText() = runBlocking {
        server.enqueue(response(html(JSONObject().put("need_login",1).put("subtitle_url","https://aisubtitle.hdslb.com/bfs/ai_subtitle/private.json"),
            JSONObject().put("subtitle_url","https://outside.example/track.vtt"))))
        assertTrue(adapter.query("bilibili_get_video_subtitles",id).single().excerpt.startsWith("仅标题与简介"))
        server.enqueue(response(html(JSONObject().put("subtitle_url","https://i0.hdslb.com/bfs/subtitle/public.json"))))
        server.enqueue(MockResponse().setResponseCode(403))
        assertTrue(adapter.query("bilibili_get_video_subtitles",id).single().excerpt.contains("403"))
        assertEquals(3,server.requestCount)
    }

    @Test fun vttRequiresAnActualCaptionCueAndIgnoresStylingNotesAndCueIdentifiers() = runBlocking {
        val pageWithTrack = html().replace("</body>", "<video><track kind='captions' src='https://i0.hdslb.com/fixture.vtt'></video></body>")
        val styles = "WEBVTT\n\nNOTE note\nprivate notes\n\nSTYLE\n::cue { color: red; }\n\nREGION\nid:lower-left\n"
        server.enqueue(response(pageWithTrack)); server.enqueue(response(styles))
        val missing=adapter.query("bilibili_get_video_subtitles",id).single()
        assertTrue(missing.excerpt.startsWith("仅标题与简介"))
        server.enqueue(response(pageWithTrack))
        server.enqueue(response(styles+"\nchapter 2\n00:01.000 --> 00:03.000 align:start\n<b>树木生长</b>。\n"))
        val ok=adapter.query("bilibili_get_video_subtitles",id).single()
        assertTrue(ok.excerpt.startsWith("已读公开字幕") && "树木生长" in ok.excerpt)
        assertFalse(listOf("private notes", "chapter 2","::cue","lower-left").any { it in ok.excerpt })
    }

    @Test fun shortLinksValidateEveryHostBeforeSendingAndDropTrackingParameters() = runBlocking {
        fun redirect(url:String)=MockResponse().setResponseCode(302).addHeader("Location",url)
        server.enqueue(redirect("https://m.bilibili.com/video/$id/?tracking=test"))
        server.enqueue(response(html()))
        assertEquals(page,adapter.query("bilibili_get_video_info","b23.tv/short?tracking=test").single().url)
        assertEquals(listOf("https://b23.tv/short",page),requests)
        for (invalid in listOf("https://127.0.0.1/video/$id","https://bilibili.com.evil.example/video/$id",
            "https://www.bilibili.com:9443/video/$id","http://www.bilibili.com/video/$id","https://user@www.bilibili.com/video/$id",
            "https://www.bilibili.com/account/","https://www.bilibili.com/video/$id/?p=2")) {
            server.enqueue(redirect(invalid))
            assertThrows(IOException::class.java) { runBlocking { adapter.query("bilibili_get_video_info","https://b23.tv/safe") } }
        }
        assertEquals(9,requests.size)
        assertTrue(requests.drop(2).all { it=="https://b23.tv/safe" })
    }

    @Test fun popularReadsAnAnonymousListAndTreatsDenialAsFailure() = runBlocking {
        server.enqueue(response(JSONObject().put("code",0).put("data",JSONObject().put("list",JSONArray().put(entry()))).toString()))
        assertEquals(page,adapter.query("bilibili_get_popular","最近热门").single().url)
        server.enqueue(response("""{"code":-352,"message":"restricted"}"""))
        val error=assertThrows(IOException::class.java) { runBlocking { adapter.probe() } }
        assertTrue(error.message.orEmpty().contains("-352"))
        assertEquals(2,requests.size)
    }
}
