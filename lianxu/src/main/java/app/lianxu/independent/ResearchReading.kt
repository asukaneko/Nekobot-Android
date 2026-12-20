package app.lianxu.independent

import org.json.JSONArray
import org.json.JSONObject

/** 读法：摘要、原文直读、按段翻页、按词定位。 */
internal enum class ResearchReadMode(val wire: String) {
    AUTO("auto"), SUMMARY("summary"), ORIGINAL("original"), PAGE("page"), LOCATE("locate");

    companion object {
        fun of(value: String?): ResearchReadMode? {
            if (value == null) return AUTO
            val text = value.trim().lowercase()
            if (text.isEmpty()) return AUTO
            return entries.firstOrNull { it.wire == text }
        }
    }
}

/**
 * 一次阅读选择。材料编号、页码和词都由程序校验：编号必须是本角色临时资料夹里的短索引，
 * 页码落在真实页数内，词有长度上限；越界一律当作参数不合法，不会把别的材料读进来。
 */
internal data class ResearchReadPlan(
    val mode: ResearchReadMode = ResearchReadMode.AUTO,
    val material: String? = null,
    val page: Int = 0,
    val keywords: List<String> = emptyList(),
    /**
     * 这次要一份真正的新查询：由角色自己决定。填了就不翻资料夹里留下的旧正文，
     * 按它给的检索词重新去查；普通追问不填，沿用原来的复用与按页读。
     */
    val fresh: Boolean = false,
) {
    /** 翻页和定位只在本地资料夹里做，按实际成本算作零步。 */
    val local: Boolean get() = mode == ResearchReadMode.PAGE || mode == ResearchReadMode.LOCATE

    companion object {
        const val MAX_KEYWORDS = 6
        const val MAX_KEYWORD = 40
        val MATERIAL = Regex("""M\d{1,3}""")
        val EMPTY = ResearchReadPlan()
    }
}

/** 一次阅读的结果：可直接放进回复背景区的文本、用到的材料、以及是否还有后续页。 */
internal data class ReadingBlock(
    val text: String,
    val used: List<ResearchMaterial> = emptyList(),
    val pagesLeft: Int = 0,
    val matched: Boolean = false,
) {
    val isEmpty: Boolean get() = text.isBlank()
}

internal object ResearchReading {
    private val directivePage = Regex("""^翻页[：:]\s*(?:(M\d{1,3})\s*)?(\d{1,3})\s*$""")
    private val directiveLocate = Regex("""^定位[：:]\s*(.+)$""")
    private val control = Regex("""[\u0000-\u001f\u007f]""")

    /** 估算一段 N token 的预算能装多少汉字正文；按本机保守估算约 1.5 token/汉字。 */
    fun charsFor(tokens: Int): Int = (tokens * 2 / 3).coerceAtLeast(0)

    /**
     * 工具参数：source/question 之外只认识 mode、material、page、keywords、fresh。
     * 返回 null 表示这组参数不合法，整批调用作废。
     */
    fun of(args: JSONObject): ResearchReadPlan? {
        val allowed = setOf("source", "question", "mode", "material", "page", "keywords", "fresh")
        if (args.keys().asSequence().any { it !in allowed }) return null
        val mode = if (args.has("mode")) ResearchReadMode.of(args.opt("mode") as? String ?: return null) ?: return null
        else ResearchReadMode.AUTO
        val material = if (args.has("material")) {
            val raw = args.opt("material") as? String ?: return null
            if (!ResearchReadPlan.MATERIAL.matches(raw.trim())) return null
            raw.trim()
        } else null
        val page = if (args.has("page")) {
            val raw = args.opt("page")
            val number = (raw as? Number)?.toInt() ?: (raw as? String)?.trim()?.toIntOrNull() ?: return null
            if (number !in 1..500) return null
            number - 1
        } else 0
        val keywords = if (args.has("keywords")) keywords(args.opt("keywords")) ?: return null else emptyList()
        // 只想新查一次时也该带上检索词，空查询在提交前就会被拒。
        val fresh = if (args.has("fresh")) args.opt("fresh") as? Boolean ?: return null else false
        if (mode == ResearchReadMode.PAGE && !args.has("page")) return null
        if (mode == ResearchReadMode.LOCATE && keywords.isEmpty()) return null
        return ResearchReadPlan(mode, material, page, keywords, fresh)
    }

    private fun keywords(value: Any?): List<String>? {
        val raw = when (value) {
            is String -> value.split(' ', '　', '、', '，', ',', '|')
            is JSONArray -> (0 until value.length()).map { value.optString(it) }
            else -> return null
        }
        val words = raw.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (words.size > ResearchReadPlan.MAX_KEYWORDS) return null
        if (words.any { it.length > ResearchReadPlan.MAX_KEYWORD || control.containsMatchIn(it) }) return null
        if (words.sumOf { it.length } > 200) return null
        return words
    }

    /** 整理步在原文里继续读的指令：翻页、定位。读原文仍按原来的「读原文：URL」走网络。 */
    fun directive(review: String): ResearchReadPlan? {
        for (line in review.lineSequence()) {
            val trimmed = line.trim()
            directivePage.matchEntire(trimmed)?.let { match ->
                val page = match.groupValues[2].toIntOrNull() ?: return null
                if (page < 1) return null
                return ResearchReadPlan(
                    ResearchReadMode.PAGE,
                    match.groupValues[1].takeIf { it.isNotEmpty() },
                    page - 1,
                )
            }
            directiveLocate.matchEntire(trimmed)?.let { match ->
                val words = keywords(match.groupValues[1]) ?: return null
                if (words.isEmpty()) return null
                return ResearchReadPlan(ResearchReadMode.LOCATE, null, 0, words)
            }
        }
        return null
    }

    /**
     * 按预算把材料读出来。原文够装就给全，装不下就从和这一问有关的段落开始保留，
     * 并告诉模型后面还有几页；翻页读到底、定位没命中也都还能读到东西。
     */
    fun render(
        materials: List<ResearchMaterial>,
        plan: ResearchReadPlan,
        budgetChars: Int,
        terms: List<String> = emptyList(),
    ): ReadingBlock {
        val picked = when {
            plan.material != null -> materials.filter { it.id == plan.material }
            else -> materials
        }
        if (picked.isEmpty() || budgetChars <= 0) return ReadingBlock("")
        // 只点页码、没点材料时，资料夹里只剩一份才是这一页的归属；多份无法确定指向哪一篇，
        // 仍按原来的第一页各读一页。正文和剩余页数共用这一个页码，两处不会各算一次。
        val pageIndex = if (plan.material != null || picked.size == 1) plan.page else 0
        val ordered = when (plan.mode) {
            ResearchReadMode.PAGE -> picked
            ResearchReadMode.LOCATE -> picked
            else -> picked.sortedByDescending { material -> material.article.locate(terms).size }
        }
        val share = (budgetChars / ordered.size).coerceAtLeast(minOf(400, budgetChars))
        val blocks = mutableListOf<String>()
        val used = mutableListOf<ResearchMaterial>()
        var left = 0
        var matched = false
        var room = budgetChars
        for (material in ordered) {
            if (room <= 0) break
            val width = minOf(share, room)
            fun extract(space: Int): String = when (plan.mode) {
                ResearchReadMode.PAGE -> {
                    val page = material.article.page(pageIndex)
                    if (page == null) {
                        val last = material.article.pageCount - 1
                        val fallback = material.article.page(last.coerceAtLeast(0))
                        if (fallback == null) "" else pageNote(material, fallback) + "\n" + fallback.text.take(space)
                    } else {
                        pageNote(material, page) + "\n" + page.text.take(space)
                    }
                }
                ResearchReadMode.LOCATE -> {
                    val words = if (plan.keywords.isEmpty()) terms else plan.keywords
                    val hits = material.article.locate(words)
                    if (hits.isEmpty()) {
                        // 没命中也能读：先把原文开头交出来，词留给下一轮换。
                        material.article.head(space)
                    } else {
                        matched = true
                        val located = hits.joinToString("\n…\n") { it.text }
                        if(located.length <= space) located else material.article.focus(words, space)
                    }
                }
                ResearchReadMode.SUMMARY -> material.article.excerpt().take(space)
                ResearchReadMode.ORIGINAL, ResearchReadMode.AUTO -> material.article.focus(terms, space)
            }
            val excerpt = extract(width)
            // 片段经常在正文中间，带上原始抬头可核对发布日期、活动范围。显式翻页仍读指定页。
            val head = material.article.body.take(150)
            val rendered = if (width >= 500 && head.isNotEmpty() && head !in excerpt &&
                plan.mode != ResearchReadMode.PAGE && plan.mode != ResearchReadMode.SUMMARY) {
                val divider = "\n…\n"
                val remaining = width - head.length - divider.length
                head + divider + (if (excerpt.length <= remaining) excerpt else extract(remaining))
            } else excerpt
            if (rendered.isBlank()) continue
            blocks += buildString {
                append('M').append(material.id.removePrefix("M")).append("《").append(material.describe()).append("》")
                append('\n').append(rendered.trim())
                if (material.layer.isNotBlank()) append("\n（").append(material.layer).append("）")
            }
            used += material
            left += remaining(material, plan, pageIndex, width, terms)
            room -= rendered.length + 8
        }
        return ReadingBlock(blocks.joinToString("\n\n"), used, left, matched)
    }

    private fun pageNote(material: ResearchMaterial, page: ArticlePage): String {
        val label = "第 ${page.index + 1}/${page.total} 页"
        return if (page.hasMore) "$label，后面还有 ${page.total - page.index - 1} 页" else "$label，已经到最后一页"
    }

    private fun remaining(
        material: ResearchMaterial,
        plan: ResearchReadPlan,
        pageIndex: Int,
        width: Int,
        terms: List<String>,
    ): Int {
        if (plan.mode == ResearchReadMode.PAGE) {
            val page = material.article.page(pageIndex) ?: return 0
            return page.total - page.index - 1
        }
        return remainingPages(material, width, terms)
    }

    private fun remainingPages(material: ResearchMaterial, width: Int, terms: List<String>): Int {
        val shown = material.article.focus(terms, width).length
        if (shown >= material.length) return 0
        var consumed = 0
        var pages = 0
        for (page in material.article.pages) {
            if (consumed >= shown) break
            consumed += page.length
            pages++
        }
        return (material.pageCount - pages).coerceAtLeast(1)
    }
}
