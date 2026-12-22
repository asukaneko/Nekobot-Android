package app.lianxu.independent

import com.fleeksoft.ksoup.Ksoup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.time.Instant

internal interface BilibiliApi {
    suspend fun probe()
    suspend fun query(tool: String, question: String): List<ResearchEvidence>
}

private class BilibiliDenied(val code: Int) : IOException("B 站限制了本次匿名读取（$code）")

internal class BilibiliAdapter(private val wire: PublicWebTransport = PublicWebTransport()) : BilibiliApi {
    companion object {
        val tools = listOf("bilibili_search_videos", "bilibili_get_video_info", "bilibili_get_video_subtitles", "bilibili_get_popular")
        val bv = Regex("BV[1-9A-HJ-NP-Za-km-z]{10}")
        private val pages = setOf("bilibili.com", "www.bilibili.com", "m.bilibili.com")
        private val shortPath = Regex("/[A-Za-z0-9_-]{1,64}/?")
        private const val popular = "https://api.bilibili.com/x/web-interface/popular"
        private const val meta = "仅标题与简介（无公开字幕）"
        private const val excerptLimit = 1200
        /** 字幕正文在内存里留到这么多字，卡片摘录仍只用 [excerptLimit]。 */
        private const val captionLimit = 12_000

        private fun isVideoPage(url: HttpUrl) = url.host in pages && url.port == 443 &&
            url.pathSegments.let { (it.size==2 || it.size==3 && it.last().isEmpty()) && it[0]=="video" && bv.matches(it[1]) }

        fun publicVideoId(text: String): String? {
            val url = try { PublicWeb.url(text) } catch (_: IOException) { return null }
            return if (isVideoPage(url)) url.pathSegments[1] else null
        }
        /** 字幕、简介这类文字证据都带上原文，摘录只用于卡片；层级写明是字幕还是标题简介。 */
        fun evidence(id: String, title: String, level: String, text: String): ResearchEvidence {
            val full = "$level：" + text
            val excerpt = if (full.length <= excerptLimit) full
            else full.take(excerptLimit - 1).trimEnd { it.isHighSurrogate() } + "…"
            return ResearchEvidence(
                title.take(160),
                "https://www.bilibili.com/video/$id/",
                excerpt,
                body = ResearchArticle.normalize(text).take(ResearchArticle.MAX_TEXT),
                layer = level,
            )
        }
    }

    override suspend fun probe(): Unit = withContext(Dispatchers.Default) {
        if (popularVideos(1).isEmpty()) throw IOException("B 站公开目录没有返回可核对的视频")
    }

    override suspend fun query(tool: String, question: String): List<ResearchEvidence> = withContext(Dispatchers.Default) { when (tool) {
        "bilibili_search_videos" -> {
            val keyword = question.trim()
            require(keyword.length in 1..480)
            search(keyword)
        }
        "bilibili_get_popular" -> popularVideos(3)
        "bilibili_get_video_info", "bilibili_get_video_subtitles" -> listOf(video(question, tool == "bilibili_get_video_subtitles"))
        else -> throw IOException("未知的 B 站只读工具")
    } }

    private fun request(url: HttpUrl) = Request.Builder().url(url)
        .header("User-Agent","Lianxu/2.0.13 (public read-only)")
        .header("Referer","https://www.bilibili.com/").build()

    private suspend fun search(keyword: String): List<ResearchEvidence> {
        var url = PublicWeb.url("https://search.bilibili.com/video").newBuilder().addQueryParameter("keyword",keyword).build()
        repeat(4) { hop ->
            var redirect: HttpUrl? = null
            val html = wire.use(request(url), RequestSafety.ReadOnly) { response ->
                if (response.code in setOf(401,403,412,429)) throw BilibiliDenied(response.code)
                if (response.code in setOf(301,302,303,307,308)) {
                    val destination = response.header("Location")?.let(url::resolve) ?: throw IOException("B 站搜索跳转缺少有效地址")
                    val next = PublicWeb.url(destination.toString())
                    if (next.host != "search.bilibili.com" || next.port != 443)
                        throw IOException("B 站匿名搜索跳转到另一主机，已停止")
                    if (!Regex("""/(?:[a-z]{2}(?:-[A-Za-z]{2,4})?/)?(?:all|video)/?""").matches(next.encodedPath) ||
                        next.queryParameterValues("keyword") != listOf(keyword)) throw IOException("B 站匿名搜索跳转到其他页面或更换了关键词，已停止")
                    if (hop == 3) throw IOException("B 站搜索跳转次数过多")
                    redirect = next
                    null
                } else {
                    PublicWebTransport.requireSuccess(response)
                    String(PublicWebTransport.bytes(response,2L*1024*1024),Charsets.UTF_8)
                }
            }
            if (html != null) return BilibiliSearch.parse(html)
            url = requireNotNull(redirect)
        }
        throw IOException("B 站搜索跳转次数过多")
    }

    private suspend fun content(url: HttpUrl, limit: Long): String = wire.use(request(url), RequestSafety.ReadOnly) {
        if (it.code in setOf(401,403,412,429)) throw BilibiliDenied(it.code)
        PublicWebTransport.requireSuccess(it)
        String(PublicWebTransport.bytes(it,limit),Charsets.UTF_8)
    }

    private suspend fun popularVideos(count: Int): List<ResearchEvidence> {
        val url = PublicWeb.url(popular).newBuilder().addQueryParameter("pn","1").addQueryParameter("ps",count.toString()).build()
        val result = JSONObject(content(url,512*1024))
        val code = result.getInt("code")
        if (code in setOf(-101,-352,-403,-412)) throw BilibiliDenied(code)
        if (code != 0) throw IOException("B 站公开目录返回 $code")
        val list = result.getJSONObject("data").getJSONArray("list")
        return buildList {
            for (i in 0 until list.length()) {
                val video = list.optJSONObject(i) ?: continue
                val id = video.text("bvid")
                val title = video.text("title")
                if (bv.matches(id) && title.isNotBlank()) add(evidence(id,title,"公开热门视频数据",details(video,emptyList())+"；未读取字幕或画面。"))
                if (size == count) break
            }
        }
    }

    private suspend fun resolve(input: String): HttpUrl {
        val raw = input.trim()
        if (bv.matches(raw)) return PublicWeb.url("https://www.bilibili.com/video/$raw/")
        val text = if (raw.substringBefore('/') in pages+"b23.tv") "https://$raw" else raw
        var url = PublicWeb.url(text)
        repeat(5) {
            if (isVideoPage(url)) {
                val part = url.queryParameter("p")
                if (part != null && part != "1") throw IOException("暂时只能核对视频第一分 P 的公开资料")
                return PublicWeb.url("https://www.bilibili.com/video/"+url.pathSegments[1]+"/")
            }
            if (url.host!="b23.tv" || url.port!=443 || !shortPath.matches(url.encodedPath)) throw IOException("请填写 BV 号或 B 站视频链接")
            url = wire.use(request(url.newBuilder().query(null).fragment(null).build()),RequestSafety.ReadOnly) { response ->
                if (response.code in setOf(401,403,412,429)) throw BilibiliDenied(response.code)
                val location = response.header("Location")
                if (response.code !in setOf(301,302,303,307,308) || location==null) throw IOException("短链未指向公开视频")
                val next = url.resolve(location) ?: throw IOException("B 站短链地址无效")
                PublicWeb.url(next.toString())
            }
        }
        throw IOException("B 站短链跳转次数过多")
    }

    private suspend fun video(input: String, captions: Boolean): ResearchEvidence {
        val url = resolve(input)
        val id = url.pathSegments[1]
        val doc = Ksoup.parse(content(url,2L*1024*1024),url.toString())
        val initial = doc.select("script").asSequence().map { it.data().trimStart() }
            .firstOrNull { it.startsWith("window.__INITIAL_STATE__=") }
        val v = initial?.let {
            (JSONTokener(it.substringAfter('=')).nextValue() as? JSONObject)?.optJSONObject("videoData")
        }?.takeIf { it.text("bvid") == id }
        val canonicalId = publicVideoId(doc.selectFirst("meta[property=og:url]")?.attr("content").orEmpty())
        if (v == null && canonicalId != id) throw IOException("B 站匿名页面未提供该 BV 的公开资料")
        fun og(key: String) = doc.selectFirst("meta[property=$key]")?.attr("content").orEmpty()
        val title = v?.text("title").orEmpty().ifBlank { og("og:title").removeSuffix("_哔哩哔哩_bilibili") }
        if (title.isBlank()) throw IOException("公开视频标题缺失")
        val tags = doc.select("meta[property=video:tag]").map { it.attr("content") }.filter(String::isNotBlank)
        val genre = if (v?.text("tname").isNullOrBlank()) doc.select("script[type=application/ld+json]").asSequence()
            .mapNotNull { runCatching { JSONObject(it.data()) }.getOrNull() }
            .firstOrNull { it.optString("@type")=="VideoObject" && publicVideoId(it.text("url"))==id }
            ?.let { it.optJSONArray("genre")?.optString(0).orEmpty().ifBlank { it.text("genre") } }.orEmpty() else ""
        val facts = (if (v!=null) details(v,tags) else og("og:description").ifBlank { "页面只提供标题。" }) +
            (if (genre.isNotBlank()) "；分区 "+genre.take(80) else "")
        if (!captions) return evidence(id,title,"仅标题与简介（未读取字幕）","本次只查询公开视频资料，未检查是否提供字幕，未观看视频画面。$facts")
        val items = v?.optJSONObject("subtitle")?.optJSONArray("list") ?: JSONArray()
        val tracks = buildList {
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                if (item.opt("need_login")?.toString() in setOf(null, "false", "0")) add(item.text("subtitle_url"))
            }
            addAll(doc.select("track[kind=captions][src],track[kind=subtitles][src]").map { it.attr("src") })
        }
        val track = tracks.asSequence().mapNotNull { subtitleUrl(url,it) }.firstOrNull()
        var status = "本次匿名页面未提供可读的公开字幕；未读字幕、未观看视频画面。"
        if (track != null) {
            try {
                val body = content(track,512*1024).trimStart('\uFEFF',' ','\n','\r','\t')
                val text = captionText(body)
                if (text.isNotBlank()) {
                    val author = v?.optJSONObject("owner")?.text("name").orEmpty().ifBlank {
                        doc.selectFirst("meta[name=author]")?.attr("content").orEmpty()
                    }
                    val category = v?.text("tname").orEmpty().ifBlank { genre }
                    val intro = buildString {
                        if (author.isNotBlank()) append("UP 主 ").append(author.take(80)).append("；")
                        if (category.isNotBlank()) append("分区 ").append(category.take(80)).append("；")
                        append("只读到字幕文字，未观看视频画面。字幕节选：")
                    }
                    val level = "已读公开字幕"
                    // 原文整份留在内存里按段读，卡片摘录照样只取前 1200 字。
                    return evidence(id,title,level,intro+text)
                }
                status = "本次公开字幕地址未返回可读字幕正文；未观看视频画面。"
            } catch (denied: BilibiliDenied) {
                status = "字幕匿名访问受限（HTTP 或服务状态 "+denied.code+"），未读到字幕、未观看视频画面。"
            }
        }
        return evidence(id,title,meta,status+" "+facts)
    }

    private fun subtitleUrl(base: HttpUrl, ref: String): HttpUrl? {
        if (ref.isBlank()) return null
        val resolved = base.resolve(ref) ?: return null
        val url = try { PublicWeb.url(resolved.toString()) } catch (_: IOException) { return null }
        val path = url.encodedPath.lowercase()
        val official = url.host in pages || url.host.endsWith(".hdslb.com") || url.host.endsWith(".bilivideo.com")
        return url.takeIf { official && it.port==443 && (path.endsWith(".vtt") || path.endsWith(".bcc") ||
            path.endsWith(".json") && ("subtitle" in path || "subtitle" in url.host) ||
            url.host.endsWith(".hdslb.com") && (path.startsWith("/bfs/ai_subtitle/") || path.startsWith("/bfs/subtitle/"))) }
    }

    private fun captionText(body: String): String {
        if (body.startsWith("WEBVTT")) return vttText(body)
        if (!body.startsWith('{')) return ""
        val obj = JSONObject(body)
        if (obj.optInt("code") in setOf(-101,-352,-403,-412)) throw BilibiliDenied(obj.getInt("code"))
        val lines = obj.optJSONArray("body") ?: return ""
        return buildString {
            for (i in 0 until lines.length()) {
                val line = lines.optJSONObject(i)?.text("content").orEmpty()
                if (line.isNotBlank()) {
                    if (isNotEmpty()) append(' ')
                    append(line.take(captionLimit-length))
                }
                if (length >= captionLimit) break
            }
        }
    }

    private fun vttText(body: String): String {
        val blocks = body.replace("\r\n","\n").replace('\r','\n').split(Regex("\n[ \\t]*\n"))
        if (!blocks.first().lineSequence().first().matches(Regex("WEBVTT(?:[ \\t].*)?"))) return ""
        val time = """(?:(?:\d{2,}):)?[0-5]\d:[0-5]\d\.\d{3}"""
        val timing = Regex("""$time[ \t]+-->[ \t]+$time(?:[ \t]+.*)?""")
        return buildString {
            for (block in blocks.drop(1)) {
                val lines = block.trim().lines()
                if (lines.first().substringBefore(' ').substringBefore('\t') in setOf("NOTE","STYLE","REGION")) continue
                val at = lines.take(2).indexOfFirst { timing.matches(it.trim()) }
                if (at < 0) continue
                val spoken = Ksoup.parseBodyFragment(lines.drop(at+1).joinToString(" ")).text().trim()
                if (spoken.isEmpty()) continue
                if (isNotEmpty()) append(' ')
                append(spoken.take(captionLimit-length))
                if (length >= captionLimit) break
            }
        }
    }

    private fun details(v: JSONObject, tags: List<String>): String = buildList {
        add("BV 号 "+v.getString("bvid"))
        v.optJSONObject("owner")?.text("name")?.takeIf(String::isNotBlank)?.let { add("UP 主 $it") }
        v.text("tname").takeIf(String::isNotBlank)?.let { add("分区 $it") }
        if (v.has("pubdate") && v.optLong("pubdate")>0) add("发布时间 "+Instant.ofEpochSecond(v.getLong("pubdate")))
        if (v.has("duration")) add("时长 "+v.getLong("duration")+" 秒")
        val stats = v.optJSONObject("stat")
        for ((key,label) in listOf("view" to "播放", "danmaku" to "弹幕", "like" to "点赞", "coin" to "投币", "favorite" to "收藏", "reply" to "评论")) {
            if (stats != null && stats.optLong(key,-1)>=0) add(label+" "+stats.getLong(key))
        }
        if (tags.isNotEmpty()) add("标签 "+tags.take(12).joinToString("、"))
        v.text("desc").takeIf(String::isNotBlank)?.let { add("简介 "+it.take(720)) }
    }.joinToString("；")
}
