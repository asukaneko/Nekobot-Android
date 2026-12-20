package app.lianxu.independent

import com.fleeksoft.ksoup.nodes.Document
import com.fleeksoft.ksoup.nodes.Element
import okhttp3.Request
import org.json.JSONArray
import java.io.IOException
import java.util.Locale

/** 正文里的候选配图：地址、替代文字，以及它所在段落的上下文。 */
internal data class PageImage(val url: String, val alt: String = "", val context: String = "") {
    fun matches(terms: List<String>): Int {
        val text = (alt + " " + context).lowercase(Locale.ROOT)
        return terms.count { it.isNotBlank() && text.contains(it.lowercase(Locale.ROOT)) }
    }
}

/**
 * 按需看图：先从正文里挑和问题有关的公开配图，只在文字确实不够、且有能用的看图能力时才取一张。
 * 取图走既有公开 HTTPS 通道，校验地址、类型与大小；失败就当没看过图，原来的文字结果照旧保留。
 */
internal object ResearchImages {
    const val MAX_BYTES = 2_000_000L
    const val MAX_CANDIDATES = 8
    val types = setOf("image/jpeg", "image/png", "image/webp")
    private val adWords = listOf("广告", "推广", "赞助", "二维码", "logo", "icon", "avatar", "banner", "sprite", "pixel")
    private val lazy = listOf("data-src", "data-original", "data-lazy-src", "data-actualsrc")

    /** 从已经解析好的正文里挑候选配图，广告图、图标和数据 URI 直接跳过。 */
    fun candidates(document: Document, baseUrl: String): List<PageImage> {
        val out = LinkedHashMap<String, PageImage>()
        val images = document.select("article img, main img, [role=main] img, figure img, .content img, .article img")
            .ifEmpty { document.select("img") }
        for (image in images) {
            if (out.size >= MAX_CANDIDATES) break
            val url = resolve(image, baseUrl) ?: continue
            val alt = image.attr("alt").trim()
            if (adWords.any { it in alt.lowercase(Locale.ROOT) || it in url.lowercase(Locale.ROOT) }) continue
            if (image.attr("width").toIntOrNull() in 1..64 || image.attr("height").toIntOrNull() in 1..64) continue
            val caption = caption(image)
            if (url !in out) out[url] = PageImage(url, alt, caption)
        }
        return out.values.toList()
    }

    private fun caption(image: Element): String {
        val own = image.parent()?.takeIf { it.normalName() == "figure" }?.let { figure ->
            figure.selectFirst("figcaption")?.text()
        }
        val text = own?.takeIf { it.isNotBlank() }
            ?: image.parent()?.let { parent -> parent.text().take(240) }
            ?: ""
        return text.trim().take(240)
    }

    private fun resolve(image: Element, baseUrl: String): String? {
        val raw = lazy.map { image.attr(it) }.firstOrNull { it.isNotBlank() }
            ?: image.attr("src").takeIf { it.isNotBlank() }
            ?: image.attr("srcset").split(',').firstOrNull()?.trim()?.substringBefore(' ')
        if (raw.isNullOrBlank() || raw.startsWith("data:")) return null
        val resolved = runCatching {
            val base = PublicWeb.url(baseUrl)
            PublicWeb.url(base.resolve(raw)?.toString() ?: return null).toString()
        }.getOrNull() ?: return null
        return resolved
    }

    /** 浏览器渲染页交回来的候选配图，同样先滤掉广告、图标与非公开地址。 */
    fun browser(raw: JSONArray?): List<PageImage> {
        if (raw == null) return emptyList()
        val out = mutableListOf<PageImage>()
        for (index in 0 until raw.length()) {
            if (out.size >= MAX_CANDIDATES) break
            val item = raw.optJSONObject(index) ?: continue
            val url = runCatching { PublicWeb.url(item.optString("url")) .toString() }.getOrNull() ?: continue
            val alt = item.optString("alt")
            if (adWords.any { it in alt.lowercase(Locale.ROOT) || it in url.lowercase(Locale.ROOT) }) continue
            if (out.any { it.url == url }) continue
            out += PageImage(url, alt, item.optString("context").take(240))
        }
        return out
    }

    private val shared by lazy { PublicWebTransport() }

    /** 取一张公开配图；地址、类型、大小都验过才交给看图模型。 */
    suspend fun fetch(url: String, wire: PublicWebTransport = shared): WireImage? = try {
        val target = PublicWeb.url(url)
        wire.use(Request.Builder().url(target).header("Accept", types.joinToString(", ")).build(), RequestSafety.ReadOnly) { response ->
            PublicWebTransport.requireSuccess(response)
            val type = response.body?.contentType()?.toString()?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
            if (type !in types) throw IOException("配图类型不可读")
            val bytes = PublicWebTransport.bytes(response, MAX_BYTES)
            if (bytes.size < 64) throw IOException("配图内容过小")
            WireImage(requireNotNull(type), bytes, "公开资料配图")
        }
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    /**
     * 文字够用就先用文字。只有文字确实不够（或对方问的就是画面本身）并且有可用看图能力时，
     * 才挑一张最相关的公开配图去看。
     */
    fun wanted(question: String, text: String, images: List<PageImage>, vision: Boolean): PageImage? {
        if (!vision || images.isEmpty()) return null
        val terms = ResearchArticle.terms(question)
        val visual = terms.any { it in visualCues } || visualCue.containsMatchIn(question)
        val thin = text.trim().length < 400
        if (!visual && !thin) return null
        return images.maxByOrNull { it.matches(terms) } ?: images.firstOrNull()
    }

    private val visualCue = Regex("""(?:配图|图片|照片|图里|图中|封面|海报|长什么|什么样子|看起来|画面|招牌|菜单|地图)""")
    private val visualCues = setOf("配图", "图片", "照片", "图里", "图中", "封面", "海报", "画面")
}
