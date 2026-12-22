package app.lianxu.independent

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Document
import okhttp3.HttpUrl
import okhttp3.MediaType
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.nio.charset.Charset

internal class StaticPageNeedsBrowser(val url:String) : IOException("静态网页未提供正文")

internal interface ToolboxApi {
    suspend fun search(provider: String, key: String, question: String): List<ResearchEvidence>
    suspend fun read(url: String): List<ResearchEvidence>
    suspend fun inspectMcp(endpoint: String): List<String>
    suspend fun queryMcp(endpoint: String, tool: String, question: String): List<ResearchEvidence>
}

internal class ToolboxNetwork(
    private val wire: PublicWebTransport = PublicWebTransport(),
    private val bocha: String = "https://api.bocha.cn/v1/web-search",
    private val tavily: String = "https://api.tavily.com/search"
) : ToolboxApi {
    override suspend fun search(provider: String, key: String, question: String): List<ResearchEvidence> {
        val query = question.trim()
        require(query.isNotEmpty() && query.length <= 1000) { "查询问题过长或为空" }
        require(key.isNotBlank() && key.length <= 4096 && key.all { it.code in 33..126 }) { "请检查服务商密钥" }
        val body = JSONObject().put("query",query)
        val target = when (provider) {
            "bocha" -> { body.put("summary",true).put("count",ResearchProgress.CANDIDATES); bocha }
            "tavily" -> {
                body.put("search_depth","basic").put("auto_parameters",false).put("max_results",ResearchProgress.CANDIDATES)
                    .put("include_answer",false).put("include_raw_content",false)
                tavily
            }
            else -> throw IOException("未识别的搜索服务商")
        }
        val request = Request.Builder().url(PublicWeb.url(target)).header("Authorization","Bearer "+key)
            .post(PublicWebTransport.json(body.toString())).build()
        return wire.use(request,RequestSafety.MayCharge) { response ->
            PublicWebTransport.requireSuccess(response)
            val result = JSONObject(String(PublicWebTransport.bytes(response,256*1024),Charsets.UTF_8))
            val pages = if (provider == "bocha") {
                if (result.optInt("code") != 200) throw IOException("博查未能完成本次搜索")
                result.getJSONObject("data").optJSONObject("webPages")?.getJSONArray("value") ?: JSONArray()
            } else result.getJSONArray("results")
            val evidence = ArrayList<ResearchEvidence>()
            for (i in 0 until pages.length()) {
                val row = pages.optJSONObject(i) ?: continue
                val text = if (provider == "bocha") row.text("summary").ifEmpty { row.text("snippet") } else row.text("content")
                publicEvidence(row.text(if(provider=="bocha") "name" else "title"),row.text("url"),text,"搜索结果")?.let {
                    if (evidence.none { old -> old.url == it.url }) evidence.add(it)
                }
                if (evidence.size == ResearchProgress.CANDIDATES) break
            }
            evidence
        }
    }

    override suspend fun read(url: String): List<ResearchEvidence> {
        var target = PublicWeb.url(url)
        for (hop in 0..4) {
            var next: HttpUrl? = null
            val result = wire.use(Request.Builder().url(target).header("Accept","text/html, text/plain").build(),RequestSafety.ReadOnly) { response ->
                if (response.code in listOf(301,302,303,307,308)) {
                    val location = response.header("Location") ?: throw IOException("网页跳转地址缺失")
                    next = PublicWeb.url(target.resolve(location)?.toString() ?: throw IOException("网页跳转地址无效"))
                    return@use emptyList()
                }
                PublicWebTransport.requireSuccess(response)
                val type = response.body?.contentType()
                if (type?.toString()?.substringBefore(';') !in setOf("text/html","application/xhtml+xml","text/plain"))
                    throw IOException("仅支持静态 HTML 或纯文本网页")
                val bytes = PublicWebTransport.bytes(response,512*1024)
                val text = decodePage(bytes,type)
                if (type?.subtype == "plain") listOfNotNull(publicEvidence(target.host,target.toString(),text,"网页正文"))
                else extractPage(target.toString(),text).also { evidence ->
                    if (evidence.isEmpty() && text.contains("<script",ignoreCase=true)) throw StaticPageNeedsBrowser(target.toString())
                }
            }
            target = next ?: return result
        }
        throw IOException("网页跳转次数过多")
    }

    override suspend fun inspectMcp(endpoint: String) = ReadOnlyMcp(wire).list(endpoint)
    override suspend fun queryMcp(endpoint: String, tool: String, question: String) =
        ReadOnlyMcp(wire).query(endpoint,tool,question)

    companion object {
        private val metaCharset = Regex("""<meta\b[^>]{0,512}?charset\s*=\s*["']?\s*([a-zA-Z0-9_-]+)""",RegexOption.IGNORE_CASE)
        internal fun decodePage(bytes: ByteArray, type: MediaType?): String {
            if (bytes.size >= 3 && bytes[0] == 0xef.toByte() && bytes[1] == 0xbb.toByte() && bytes[2] == 0xbf.toByte())
                return String(bytes,3,bytes.size-3,Charsets.UTF_8)
            if (bytes.size >= 2 && ((bytes[0] == 0xff.toByte() && bytes[1] == 0xfe.toByte()) ||
                    (bytes[0] == 0xfe.toByte() && bytes[1] == 0xff.toByte()))) return String(bytes,Charsets.UTF_16)
            val declared = type?.charset() ?: metaCharset.find(String(bytes,0,minOf(4096,bytes.size),Charsets.ISO_8859_1))
                ?.groupValues?.get(1)?.let { runCatching { Charset.forName(it) }.getOrNull() }
            return String(bytes,declared ?: Charsets.UTF_8)
        }

        private val loadingPage = Regex("""(?:loading|please wait|正在加载|加载中|请稍候)[\s.。…!]*""",RegexOption.IGNORE_CASE)
        private val blockedPage = Regex("""(?:请(?:先)?登录(?:后(?:查看|阅读)(?:全文)?)?|请完成(?:安全|人机)?验证|请付费(?:阅读|解锁)|sign in to (?:continue|read)|verify (?:you are|that you are) human)[\s。.!！…]*""", RegexOption.IGNORE_CASE)

        internal suspend fun extractPage(url: String, html: String): List<ResearchEvidence> {
            if (html.isBlank()) return emptyList()
            val article = ArticleExtractor.extract(html, url)
            val body = article.markdown.trim()
            if (body.length <= 200) {
                val visible=body.trimStart('#','*','_',' ').trimEnd('*','_',' ')
                if (blockedPage.matches(visible)) throw BrowserReadUnavailable("页面要求登录、验证或付费，本次未读取正文。")
                if (html.contains("<script",ignoreCase=true) && loadingPage.matches(visible)) return emptyList()
            }
            if (body.isEmpty() || body == article.title ||
                Regex("""^(please enable javascript|you need to enable javascript|请开启\s*javascript|请启用\s*javascript).{0,100}$""",RegexOption.IGNORE_CASE).matches(body))
                return emptyList()
            // 先取配图，再清理列表中的导航和隐藏元素。两个步骤共用同一棵文档树。
            val document by lazy(LazyThreadSafetyMode.NONE) { Ksoup.parse(html) }
            val images = if (html.contains("<img", ignoreCase = true))
                ResearchImages.candidates(document, url) else emptyList()
            val text = if (body.length < BODY_LIMIT && (html.contains("<ul", true) || html.contains("<ol", true)))
                restoreArticleLists(document, article.html, body) else body
            return listOfNotNull(publicEvidence(article.title.ifBlank { PublicWeb.url(url).host },url,text,"网页正文",images))
        }

        // A link-heavy reference list can be removed as “related links” even inside the article.
        private fun restoreArticleLists(document: Document, extractedHtml: String, markdown: String): String {
            document.select("nav, aside, header, footer, script, style, template, noscript, form, [hidden], [inert], [aria-hidden=true], [role=navigation], .breadcrumb, .breadcrumbs, .toc, .navigation, .menu").remove()
            val invisible = Regex("""(?:display\s*:\s*none|visibility\s*:\s*(?:hidden|collapse))\b""", RegexOption.IGNORE_CASE)
            document.select("[style]").filter { invisible.containsMatchIn(it.attr("style")) }.forEach { it.remove() }
            val lists = document.select("ul, ol")
            if (lists.isEmpty()) return markdown
            val retained = Ksoup.parse(extractedHtml).text()
            val section = "article, main, [role=main]"
            val articles = document.select("p").filter { p ->
                val prefix = p.text().take(80)
                prefix.isNotBlank() && prefix in retained
            }.mapNotNull { it.closest(section) }.toSet()
            return buildString {
                append(markdown)
                for (list in lists) {
                    if (length >= BODY_LIMIT) break
                    if (list.closest(section) !in articles) continue
                    val heading = list.previousElementSibling() ?: continue
                    if (heading.normalName() !in setOf("h2", "h3", "h4", "h5", "h6")) continue
                    val label = heading.text()
                    for (item in list.children()) {
                        if (length >= BODY_LIMIT) break
                        if (item.normalName() != "li") continue
                        val text = item.text()
                        if (text.isBlank() || text in retained || contains(text)) continue
                        if (label.isNotBlank() && label !in retained && !contains(label)) append("\n\n").append(label)
                        append("\n- ").append(text)
                    }
                }
            }
        }
    }
}

internal fun JSONObject.text(key: String) = (opt(key) as? String)?.trim().orEmpty()

private const val EVIDENCE_LIMIT = 1200
/** 原文在内存里留到这么多字，卡片摘录仍只用 [EVIDENCE_LIMIT]。 */
private const val BODY_LIMIT = ResearchArticle.MAX_TEXT

internal fun publicEvidence(
    title: String,
    url: String,
    text: String,
    provenance: String,
    images: List<PageImage> = emptyList(),
): ResearchEvidence? {
    if (title.isBlank() || text.isBlank()) return null
    val href = try { PublicWeb.url(url).toString() } catch (_: IOException) { return null }
    val body = ResearchArticle.normalize(text).take(BODY_LIMIT)
    return ResearchEvidence(
        title.trim().take(160),
        href,
        (provenance+"："+text.trim()).take(EVIDENCE_LIMIT),
        body = body,
        layer = provenance,
        images = images.take(ResearchImages.MAX_CANDIDATES),
    )
}
