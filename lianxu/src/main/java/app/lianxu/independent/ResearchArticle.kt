package app.lianxu.independent

import java.util.Locale

/** 原文的一页：带上总页数与后面还有没有，读到最后一段时 [hasMore] 为 false。 */
internal data class ArticlePage(val index: Int, val total: Int, val text: String, val hasMore: Boolean)

/** 定位结果：命中词附近的相邻上下文，保留数字、例外和表格行的原始措辞。 */
internal data class ArticleHit(val word: String, val position: Int, val text: String)

/**
 * 一篇公开资料的原文。来源摘录只留 1200 字，原文留在这里，
 * 支持通读、按段翻页、按词定位三种读法，全部是本地文本处理，不产生网络请求。
 */
internal class ResearchArticle(val title: String, val url: String, text: String) {
    val body: String = normalize(text).take(MAX_TEXT)
    val length: Int get() = body.length
    val pages: List<String> by lazy { paginate(body) }
    val pageCount: Int get() = pages.size

    fun page(index: Int): ArticlePage? {
        val text = pages.getOrNull(index) ?: return null
        return ArticlePage(index, pages.size, text, index < pages.lastIndex)
    }

    /** 词为空或一个都没命中时返回空表，调用方据此退回通读，不会因此读不到东西。 */
    fun locate(words: List<String>, window: Int = CONTEXT_CHARS, max: Int = MAX_HITS): List<ArticleHit> {
        val terms = words.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (terms.isEmpty() || body.isEmpty() || max <= 0) return emptyList()
        val lower = body.lowercase(Locale.ROOT)
        data class Hit(val at: Int, val size: Int, val word: String)
        val matches = mutableListOf<Hit>()
        for (term in terms) {
            val needle = term.lowercase(Locale.ROOT)
            var from = 0
            // 每个词有独立的候选名额，避免高频词耗尽位置，挤掉后面的细则。
            val stop = matches.size + max * 8
            while (matches.size < stop) {
                val at = lower.indexOf(needle, from)
                if (at < 0) break
                matches += Hit(at, needle.length, term)
                from = at + needle.length
            }
        }
        if (matches.isEmpty()) return emptyList()
        matches.sortBy { it.at }
        val groups = mutableListOf<MutableList<Hit>>()
        for (match in matches) {
            val last = groups.lastOrNull()
            val previousEnd = last?.last()?.let { it.at + it.size } ?: -1
            if (last == null || match.at - previousEnd > window || match.at - last.first().at > window)
                groups += mutableListOf(match) else last += match
        }
        val frequency = matches.groupingBy { it.word }.eachCount()
        return groups.sortedByDescending { group ->
            group.distinctBy { it.word }.sumOf { 1.0 / frequency.getValue(it.word) }
        }.take(max).sortedBy { it.first().at }.map { group ->
            val start = (group.first().at - window).coerceAtLeast(0)
            val end = (group.last().at + group.last().size + window).coerceAtMost(body.length)
            val snippet = body.substring(start, end).trim()
            val text = (if (start > 0) "…" else "") + snippet + (if (end < body.length) "…" else "")
            ArticleHit(group.first().word, start, text)
        }
    }

    /**
     * 预算只够一部分时，优先留下和这一问有关、带数字、带例外和表格的段落，
     * 仍按原文顺序拼回去；一个相关的都没有才退回从头读。
     */
    fun focus(terms: List<String>, budget: Int): String {
        if (budget <= 0) return ""
        if (body.length <= budget) return body
        val needles = terms.map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }.distinct()
        if (needles.isEmpty()) return head(budget)
        // 有些网页是一整段。按窗口找命中位置，保留跨边界的词和条件，避免每次只拿到开头。
        val width = minOf(budget, PAGE_CHARS)
        val paragraphs = splitParagraphs(body).flatMap { paragraph ->
            if (paragraph.length <= width) listOf(paragraph)
            else paragraph.windowed(width, maxOf(1, width * 3 / 4), partialWindows = true)
        }
        val found = paragraphs.map { paragraph ->
            val lower = paragraph.lowercase(Locale.ROOT)
            needles.filter { it in lower }
        }
        // 名称可能一页出现几十次，让只出现一次的细则也有机会进正文。
        val frequency = found.flatten().groupingBy { it }.eachCount()
        val hits = found.map { words -> words.sumOf { 1.0 / frequency.getValue(it) } }
        if (hits.any { it > 0 }) {
            val kept = mutableListOf<Pair<Int, String>>()
            var room = budget
            val ranked = paragraphs.indices.sortedWith(
                compareByDescending<Int> { hits[it] }.thenByDescending { numericWeight(paragraphs[it]) }.thenBy { it }
            )
            val chosen = ranked.filter { hits[it] > 0 }
            for (index in chosen) {
                val paragraph = paragraphs[index]
                if (paragraph.length + 2 > room && kept.isNotEmpty()) continue
                kept += index to paragraph
                room -= paragraph.length + 2
                if (room <= 0) break
            }
            if (kept.isNotEmpty()) {
                val text = kept.sortedBy { it.first }.joinToString("\n\n") { it.second }
                return if (text.length <= budget) text else text.take(budget).trimEnd()
            }
        }
        return head(budget)
    }

    fun head(budget: Int): String {
        if (budget <= 0) return ""
        if (body.length <= budget) return body
        val cut = body.take(budget)
        // 尽量停在句子或段落末尾，避免半个数字被截断成另一个意思。
        val stop = cut.lastIndexOfAny(charArrayOf('。', '！', '？', '；', '\n', '.', '!', '?', ';'))
        return if (stop >= budget / 3) cut.take(stop + 1).trimEnd() else cut.trimEnd()
    }

    /** 来源摘录用的短摘要：只用于卡片和旧路径，正文本身留在 [body]。 */
    fun excerpt(limit: Int = EXCERPT_CHARS): String = body.take(limit)

    private fun numericWeight(paragraph: String): Int = DIGITS.findAll(paragraph).count().coerceAtMost(8)

    companion object {
        const val MAX_TEXT = 40_000
        const val PAGE_CHARS = 1_200
        const val CONTEXT_CHARS = 320
        const val MAX_HITS = 3
        const val EXCERPT_CHARS = 1_200
        private val DIGITS = Regex("""\d""")
        private val BLANK_LINES = Regex("""\n{3,}""")

        fun normalize(text: String): String = text.replace("\r\n", "\n").replace('\r', '\n')
            .lineSequence().map { it.trimEnd() }.joinToString("\n")
            .replace(BLANK_LINES, "\n\n")
            .trim()

        private fun splitParagraphs(text: String): List<String> =
            text.split(Regex("""\n{2,}""")).map { it.trim() }.filter { it.isNotBlank() }

        private fun paginate(text: String): List<String> {
            if (text.isBlank()) return emptyList()
            val pages = mutableListOf<String>()
            val current = StringBuilder()
            fun flush() {
                if (current.isNotEmpty()) {
                    pages += current.toString().trim()
                    current.clear()
                }
            }
            for (paragraph in splitParagraphs(text)) {
                for (chunk in chunk(paragraph)) {
                    if (current.isNotEmpty() && current.length + chunk.length + 2 > PAGE_CHARS) flush()
                    if (current.isNotEmpty()) current.append("\n\n")
                    current.append(chunk)
                }
            }
            flush()
            return pages
        }

        private fun chunk(paragraph: String): List<String> {
            if (paragraph.length <= PAGE_CHARS) return listOf(paragraph)
            val out = mutableListOf<String>()
            var rest = paragraph
            while (rest.length > PAGE_CHARS) {
                val window = rest.take(PAGE_CHARS)
                val stop = window.lastIndexOfAny(charArrayOf('。', '！', '？', '；', '\n', '.', '!', '?', ';'))
                val cut = if (stop >= PAGE_CHARS / 2) stop + 1 else PAGE_CHARS
                out += rest.take(cut).trimEnd()
                rest = rest.drop(cut).trimStart()
            }
            if (rest.isNotEmpty()) out += rest
            return out
        }

        /** 从提问里取候选词：中英数字都留，中文取二元与三元片段，用来在原文里定位。 */
        private val latin = Regex("""[A-Za-z][A-Za-z0-9_\-]{2,}""")
        private val cjk = Regex("""[\u4e00-\u9fff]{2,}""")
        private val generic = setOf(
            "什么", "怎么", "可以", "我们", "你们", "他们", "这个", "那个", "现在", "时候", "一下",
            "请问", "帮我", "看看", "是否", "有没有", "还有", "那么", "然后", "就是", "因为", "所以",
        )

        fun terms(question: String): List<String> {
            val out = LinkedHashSet<String>()
            for (match in latin.findAll(question)) out += match.value
            for (match in Regex("""\d{2,}""").findAll(question)) out += match.value
            for (match in cjk.findAll(question)) {
                val text = match.value
                if (out.size < 24) out += text
                for (size in 2..3) {
                    var index = 0
                    while (index + size <= text.length && out.size < 48) {
                        val piece = text.substring(index, index + size)
                        if (piece !in generic) out += piece
                        index++
                    }
                }
            }
            return out.filter { it.isNotBlank() }.take(48)
        }
    }
}
