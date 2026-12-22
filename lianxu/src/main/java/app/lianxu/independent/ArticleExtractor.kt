package app.lianxu.independent

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Element
import com.fleeksoft.ksoup.nodes.Node
import com.fleeksoft.ksoup.nodes.TextNode
import java.net.URI

/**
 * Small Readability-style extractor on top of Ksoup. It returns the main article as
 * concise Markdown and as cleaned HTML (used to recover omitted reference lists).
 */
internal data class ExtractedArticle(val title: String, val markdown: String, val html: String)

internal object ArticleExtractor {
    private const val NOISE =
        "script, style, noscript, template, iframe, object, embed, svg, canvas, " +
            "form, nav, aside, header, footer, [hidden], [inert], [aria-hidden=true], " +
            "[role=navigation], [role=banner], [role=complementary], [role=contentinfo], " +
            ".breadcrumb, .breadcrumbs, .toc, .navigation, .menu, .sidebar, .share, " +
            ".social-share, .advertisement, .advert, .ads, .related, .comments, #comments"

    private val INVISIBLE = Regex("""(?:display\s*:\s*none|visibility\s*:\s*(?:hidden|collapse))\b""", RegexOption.IGNORE_CASE)
    private val WS = Regex("""\s+""")
    private val POSITIVE = Regex("""(?:article|content|main|post|entry|body|text|story)""", RegexOption.IGNORE_CASE)
    private val NEGATIVE = Regex("""(?:nav|footer|header|sidebar|comment|share|related|menu|advert|promo|banner|breadcrumb|toc)""", RegexOption.IGNORE_CASE)
    private val BLOCK_CONTAINERS = setOf("div", "section", "article", "main", "body", "figure", "figcaption", "details", "summary", "dl", "center")
    private val SECTION = "article, main, [role=main]"

    fun extract(rawHtml: String, url: String): ExtractedArticle {
        val document = Ksoup.parse(rawHtml, url)
        val documentTitle = document.title().trim()
        document.select(NOISE).remove()
        document.select("[style]").filter { INVISIBLE.containsMatchIn(it.attr("style")) }.forEach { it.remove() }
        val body = document.body() ?: return ExtractedArticle(documentTitle, "", "")
        if (body.text().isBlank()) return ExtractedArticle(documentTitle, "", body.outerHtml())
        val main = pickMain(body)
        val title = documentTitle.ifBlank { main.select("h1").firstOrNull()?.text()?.trim().orEmpty() }
        val markdown = toMarkdown(main)
        return ExtractedArticle(title, markdown, main.outerHtml())
    }

    private fun pickMain(body: Element): Element {
        var best: Element = body
        var bestScore = -1.0
        val candidates = body.select("article, main, [role=main], div, section, td")
        for (candidate in candidates) {
            val text = candidate.text().trim()
            if (text.length < 40) continue
            var score = 0.0
            val tag = candidate.normalName()
            if (tag == "article" || tag == "main" || candidate.attr("role") == "main") score += 50
            val signature = candidate.attr("id") + " " + candidate.attr("class")
            if (POSITIVE.containsMatchIn(signature)) score += 25
            if (NEGATIVE.containsMatchIn(signature)) score -= 60
            for (block in candidate.select("p, pre, blockquote, li")) {
                val length = block.text().trim().length
                if (length == 0) continue
                val points = 1 + length / 100.0 + block.text().count { it in ",，。.!！？;；" } * 0.5
                score += if (block.parent() === candidate) points else points * 0.5
            }
            val linkText = candidate.select("a").sumOf { it.text().trim().length }
            val density = linkText.toDouble() / text.length.coerceAtLeast(1)
            if (density > 0.5) score -= 40 * density
            if (score > bestScore || (score == bestScore && candidate.text().length < best.text().length)) {
                best = candidate
                bestScore = score
            }
        }
        // Prefer an <article> inside the winning container when it carries most of the prose.
        val article = best.select("article").firstOrNull()
        if (article != null && article.text().trim().length >= best.text().trim().length * 0.7) return article
        return best
    }

    private fun toMarkdown(root: Element): String {
        val out = StringBuilder()
        fun blockBreak() {
            var end = out.length
            while (end > 0 && (out[end - 1] == ' ' || out[end - 1] == '\n' || out[end - 1] == '\t')) end--
            out.setLength(end)
            if (out.isNotEmpty()) {
                val trailing = out.substring(maxOf(0, out.length - 2))
                if (!out.endsWith("\n\n")) {
                    if (out.endsWith("\n")) out.append('\n') else out.append("\n\n")
                }
            }
        }
        fun inline(node: Node): String = when (node) {
            is TextNode -> WS.replace(node.text(), " ")
            is Element -> when (node.normalName()) {
                "br" -> "\n"
                "a" -> {
                    val label = node.text().trim()
                    val href = node.attr("href").trim()
                    if (label.isNotEmpty() && (href.startsWith("http://", true) || href.startsWith("https://", true))) "[$label]($href)" else label
                }
                "code" -> node.text().trim().let { if (it.isEmpty()) "" else "`$it`" }
                "img" -> node.attr("alt").trim().let { if (it.isEmpty()) "" else "![$it](${node.attr("src").trim()})" }
                "strong", "b" -> node.text().trim().let { if (it.isEmpty()) "" else "**$it**" }
                "em", "i" -> node.text().trim().let { if (it.isEmpty()) "" else "*$it*" }
                else -> node.childNodes().joinToString("") { inline(it) }
            }
            else -> ""
        }
        fun walk(element: Element) {
            for (node in element.childNodes()) {
                if (node is TextNode) {
                    val text = WS.replace(node.text(), " ")
                    if (text.isNotBlank()) out.append(text.trim())
                    continue
                }
                if (node !is Element) continue
                when (val tag = node.normalName()) {
                    "h1", "h2", "h3", "h4", "h5", "h6" -> {
                        blockBreak()
                        val level = tag.substring(1).toInt().coerceIn(1, 6)
                        out.append("#".repeat(level)).append(' ').append(inline(node).trim())
                        blockBreak()
                    }
                    "p", "dt", "dd", "figcaption", "summary" -> {
                        blockBreak()
                        out.append(inline(node).trim())
                        blockBreak()
                    }
                    "ul", "ol" -> {
                        blockBreak()
                        for (item in node.children()) {
                            if (item.normalName() != "li") continue
                            val text = inline(item).trim()
                            if (text.isEmpty()) continue
                            // Reference lists often repeat a title already named in the prose; keep each label once.
                            if (text.length >= 2 && out.contains(text)) continue
                            out.append("- ").append(text).append('\n')
                        }
                        blockBreak()
                    }
                    "li" -> {
                        val text = inline(node).trim()
                        if (text.isNotEmpty()) out.append("- ").append(text).append('\n')
                    }
                    "blockquote" -> {
                        blockBreak()
                        val quoted = inline(node).trim().split('\n').joinToString("\n") { "> $it" }
                        if (quoted.isNotBlank()) out.append(quoted)
                        blockBreak()
                    }
                    "pre" -> {
                        blockBreak()
                        out.append("```\n").append(node.text().trimEnd()).append("\n```")
                        blockBreak()
                    }
                    "table" -> {
                        blockBreak()
                        for (row in node.select("tr")) {
                            val cells = row.select("th, td").map { WS.replace(inline(it), " ").trim() }.filter { it.isNotEmpty() }
                            if (cells.isNotEmpty()) out.append(cells.joinToString(" | ")).append('\n')
                        }
                        blockBreak()
                    }
                    "hr" -> {
                        blockBreak()
                        out.append("---")
                        blockBreak()
                    }
                    "br" -> out.append('\n')
                    in BLOCK_CONTAINERS -> {
                        val hasBlock = node.select("p, h1, h2, h3, h4, h5, h6, ul, ol, blockquote, pre, table").isNotEmpty()
                        val hasDirectText = node.textNodes().any { it.text().isNotBlank() }
                        if (hasBlock || hasDirectText) {
                            blockBreak()
                            walk(node)
                            blockBreak()
                        } else walk(node)
                    }
                    else -> walk(node)
                }
            }
        }
        walk(root)
        val cleaned = out.toString().trim()
            .replace(Regex("""[ \t]+\n"""), "\n")
            .replace(Regex("""\n{3,}"""), "\n\n")
            .trim()
        return cleaned
    }

    /** Absolute HTTP(S) link resolution kept for callers that normalize extracted links. */
    internal fun resolveLink(base: String, href: String): String? = runCatching {
        val resolved = URI(base).resolve(href).toString()
        if (resolved.startsWith("http://", true) || resolved.startsWith("https://", true)) resolved else null
    }.getOrNull()
}
