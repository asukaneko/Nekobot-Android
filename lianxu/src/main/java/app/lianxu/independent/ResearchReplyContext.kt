package app.lianxu.independent

/**
 * 查资料最终回复的上下文装配。
 *
 * 主聊天怎么装，这里就怎么装：同一份现役未总结对话、同一套记忆规则、同一份相关记忆与完整人设，
 * 再把幕后蒸馏出的干净要点放进 system 背景参考区。容量不够时从最老的旧轮次往前逐轮裁剪，
 * 必要时再让出非核心的可选回忆，绝不因为装不下就报错或逼对方去做总结。
 */
internal object ResearchPoints {
    private val url = Regex("""https?://\S+""")
    private val directive = Regex("""^(?:(?:读原文|追查)[：:]|补搜[：:\s]).*$""")
    private val bullet = Regex("""^\s*(?:[-*•·—–]|\d+[.、)]|[（(]\d+[）)])\s*""")
    private val header = Regex("""^\s*#{1,6}\s*""")

    /** 单条要点的默认上限；调用方可以按本次预算放宽，长文细节不必被机械截在一处。 */
    const val LINE_LIMIT = 200
    /** 默认保留几条要点；预算够时可以多留，不再固定成三五条。 */
    const val MAX_POINTS = 5

    fun clean(line: String): String = line
        .replace(header, "")
        .replace(bullet, "")
        .replace(url, "")
        .replace(Regex("""\s+"""), " ")
        .trim(' ', '·', '•', '-', '—', ':', '：', '#', '\t')

    /** 整理步的干净事实要点；整理为空时退回精简后的干净摘录，不搬原始 title+url+excerpt。 */
    fun distill(
        review: String,
        evidence: List<ResearchEvidence>,
        fresh: List<ResearchEvidence> = emptyList(),
        max: Int = MAX_POINTS,
        limit: Int = LINE_LIMIT,
    ): List<String> {
        val fromReview = review.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }
            .map(::clean)
            .filterNot { it.matches(directive) }
            .filter { it.length >= 4 }
            .take(max)
            .map { it.take(limit) }
            .toList()
        if (fromReview.isNotEmpty()) {
            // 整理之后又点开核对过一页，这一页的内容整理里还没有，补一条进去。
            val extra = fresh.mapNotNull { brief(it, limit) }.distinct().filter { line ->
                fromReview.none { it.contains(line.take(24)) }
            }
            return (fromReview + extra).take(max)
        }
        return evidence.take(3).mapNotNull { brief(it, limit) }
    }

    private fun brief(item: ResearchEvidence, limit: Int = LINE_LIMIT): String? {
        val title = clean(item.title)
        val excerpt = clean(item.excerpt.removePrefix("搜索结果：").removePrefix("搜索结果:"))
        return when {
            title.isBlank() && excerpt.isBlank() -> null
            title.isBlank() -> excerpt.take(limit)
            excerpt.isBlank() -> title.take(limit)
            else -> "$title：$excerpt".take(limit)
        }
    }
}

/**
 * 这轮真正发生过的查询事实：由程序在本次执行路径上逐件记下，不取自网页内容，也不来自模型的推断。
 * 最终回复据此说明这次到底搜了什么、读了哪篇，还是接着用刚才留下的资料。
 */
internal data class ResearchQueryFacts(
    /** 这轮真正发出去的检索词，按发生顺序，重复的只留一次。 */
    val queries: List<String> = emptyList(),
    /** 这轮是否真的去查了；false 表示接着用了刚才留在手上的资料。 */
    val fresh: Boolean = false,
    /** 中断后接着这同一问继续时，手上已经拿到的资料标题。 */
    val resumed: List<String> = emptyList(),
    /** 这轮复用到的资料标题。 */
    val reused: List<String> = emptyList(),
    /** 这轮真的读到正文的标题。 */
    val read: List<String> = emptyList(),
    /** 这轮只有检索摘要、还没读到正文的标题。 */
    val summaryOnly: List<String> = emptyList(),
    /** 这轮检索一条结果都没有。 */
    val empty: Boolean = false,
    /** 对方这次的原话；检索词和原话一致时不再重复一遍。 */
    val spoken: String = "",
) {
    val known: Boolean get() = queries.isNotEmpty() || reused.isNotEmpty() || resumed.isNotEmpty() ||
        read.isNotEmpty() || summaryOnly.isNotEmpty() || empty

    /** 真正写出来的检索词：和对方原话一模一样的那个不重复。 */
    fun terms(): List<String> = queries.filter { it.trim() != spoken.trim() }

    /** 每行只说一件事，各自带上真实标题或检索词，照原样给角色看。 */
    fun lines(): List<String> = buildList {
        val written = terms()
        // 复用某一份之后又补搜了：合成一句，既不说成「没有重新搜」，也不埋掉被接着用的那份。
        if (reused.isNotEmpty() && fresh) {
            val searched = if (written.isEmpty()) "一遍对方原话" else "：" + written.joinToString("；").take(200)
            add("这轮先接着刚才留下的" + titles(reused) + "，又新搜了" + searched)
        } else {
            when {
                written.isNotEmpty() -> add("这轮真的新搜过，检索词：" + written.joinToString("；").take(200))
                queries.isNotEmpty() -> add("这轮真的新搜过，检索词就是对方原话。")
            }
            if (reused.isNotEmpty()) add("这轮没有重新搜，用的是刚才留下的" + titles(reused))
        }
        if (resumed.isNotEmpty()) add("这轮接着上次中断的同一问继续，手上是已经拿到的" + titles(resumed))
        if (read.isNotEmpty()) add("这轮读到了原文：" + titles(read))
        if (summaryOnly.isNotEmpty()) add("这轮先看了检索摘要：" + titles(summaryOnly))
        if (empty) add("这轮检索没有返回任何结果")
    }

    private fun titles(items: List<String>): String =
        items.distinct().take(3).joinToString("、") { "《" + it.take(40) + "》" }
}

internal object ResearchReply {
    // 聊天气泡只显示纯文本。保留换行和内容，也保留代码示例中的星号。
    private val emphasis = Regex("""\*\*([^*\n]+)\*\*""")
    fun chatText(text: String): String =
        if ('`' in text) text else text.replace(emphasis, "$1")

    /** 背景参考区的分节标题：刚查到的公开资料。 */
    const val POINTS = "[刚查到的公开资料]"
    /** 背景参考区的分节标题：这轮真正做过的事。 */
    const val QUERY = "[这轮查询记录]"
    /** 这次没查成时的背景参考区标题。 */
    const val MISS = "[这次没查成]"
    /** 翻过资料但没有对得上的内容时的背景参考区标题。 */
    const val EMPTY = "[这次没找到]"

    /**
     * 查询记录小节的那句话：机制说清一遍，网页里写的属于网页本身。
     * 这轮的状态与真实材料都在这里，说话仍是角色自己的事。
     */
    const val QUERY_NOTE = "这几行是这轮真正做过的事，网页里写的内容属于网页本身。"

    /** 查询记录小节：只在程序真的记到东西时出现，且整块只有一份。 */
    fun querySection(facts: ResearchQueryFacts?): String {
        if (facts == null || !facts.known) return ""
        return buildString {
            append("\n\n").append(QUERY).append('\n')
            facts.lines().forEach { append(it).append('\n') }
            append(QUERY_NOTE)
        }
    }

    /**
     * 查资料终答这一轮的单点说明：结果以这一轮真实记下的为准，说话按角色自己的口吻。
     * 一遍就够，不加在别处。
     */
    const val STEP_NOTE = "前面查资料的结果以这里的记录为准，这一步按你的口吻把结果告诉对方。"

    /** 背景区统一带上这一句，重复调用只留一份。 */
    fun withStepNote(block: String): String =
        if (STEP_NOTE in block) block else block.trimEnd() + "\n" + STEP_NOTE

    /**
     * 这次查资料的真实结果，压成一行由程序写下的状态。
     * 它跟人设放在一起、随预算先保住：网页内容、标题与检索词仍留在材料区，
     * 这一行只说这次到底有没有取到、是不是接着旧资料说的。
     */
    fun statusLine(facts: ResearchQueryFacts?, offline: Boolean = false): String {
        val state = when {
            offline -> "没连上，网上没取到东西。"
            facts == null || !facts.known -> return ""
            facts.empty -> "网上没有返回结果。"
            facts.read.isNotEmpty() || facts.summaryOnly.isNotEmpty() -> "网上有返回。"
            facts.reused.isNotEmpty() -> "用的是刚才留下的资料。"
            facts.resumed.isNotEmpty() -> "接着上次没查完的同一问继续。"
            else -> return ""
        }
        return "这次查资料：" + state
    }

    /** 这一行接在最前面那条 system 之后：Responses 只把开头连续的 system 当成指令区。 */
    private fun banner(request: TextChatRequest, status: String): TextChatRequest {
        if (status.isBlank()) return request
        val messages = request.messages.toMutableList()
        val at = messages.indexOfFirst { it.role == "system" }
        if (at < 0) messages.add(0, WireMessage("system", status))
        else messages[at] = messages[at].copy(content = messages[at].content.trimEnd() + "\n" + status)
        return request.copy(messages = messages)
    }

    /**
     * 只有检索摘要、还没读到正文时交给回复者的背景区：这一次真实检索到的标题、网址和摘录原样都在，
     * 整理步的判断盖不住它们。
     */
    fun snippetsBlock(items: List<ResearchEvidence>): ReadingBlock {
        val lines = items.map { item ->
            val excerpt = ResearchPoints.clean(item.excerpt.removePrefix("搜索结果：").removePrefix("搜索结果:"))
            when {
                excerpt.isBlank() -> "${item.title}（${item.url}）"
                else -> "${item.title}（${item.url}）：$excerpt"
            }
        }
        return ReadingBlock(lines.joinToString("\n", prefix = "以下只有检索摘要，原文还没读到；按摘要里写到的说，网址可作线索。\n"))
    }

    fun pointsBlock(
        points: List<String>,
        reading: ReadingBlock = ReadingBlock(""),
        facts: ResearchQueryFacts? = null,
    ): String = buildString {
        append(POINTS).append('\n')
        append("这是查好之后要发的一条回复，按对方指定的顺序，像平时聊天一样先说最关心的答案。简单问题直说，做比较时把对方问的每一项给每一方都说全，缺哪项就顺口说明。")
        append("按问题核对地点、事项和生效日期，现行服务页优先于旧闻。资料冲突时以适用期内的原文为准，分不清就简短说明差异。对方要网址时附直接依据。检索摘要可作线索，只有读到对应机构的原文才算官网核实。")
        append("说多少、分几条，按对方问的、你们的相处和当下的语境来。")
        append(querySection(facts))
        if (!reading.isEmpty) {
            append("\n\n").append(reading.text)
        }
        if (points.isNotEmpty()) {
            append("\n\n整理出来的要点：")
            points.forEachIndexed { index, point ->
                append('\n').append(index + 1).append(". ").append(point)
            }
        }
        if (reading.pagesLeft > 0) {
            append("\n\n这篇后面还有 ").append(reading.pagesLeft).append(" 页，需要的话可以接着往下看。")
        }
    }

    fun missBlock(reason: String?, facts: ResearchQueryFacts? = null): String = buildString {
        append(MISS).append('\n')
        append("这次没查成，是查资料的工具或网络一时连不上。像平时那样顺口跟对方说一声就好，用你自己的口吻。")
        val terms = facts?.terms().orEmpty()
        if (terms.isNotEmpty()) {
            append('\n').append("这轮试的检索词：").append(terms.joinToString("；").take(200))
        }
        reason?.trim()?.takeIf { it.isNotEmpty() }?.let { append('\n').append(it.take(120)) }
    }

    fun emptyBlock(reason: String?, facts: ResearchQueryFacts? = null): String = buildString {
        append(EMPTY).append('\n')
        append("这次翻过公开资料，没有找到跟这个问题对得上的内容。像平时那样顺口跟对方说一声，用你自己的口吻。")
        append(querySection(facts))
        reason?.trim()?.takeIf { it.isNotEmpty() }?.let { append('\n').append(it.take(120)) }
    }

    /** 一轮对话从对方发来的消息开始，后面的回复都跟着这一轮走。 */
    fun rounds(messages: List<Message>): List<List<Message>> {
        val out = mutableListOf<MutableList<Message>>()
        for (message in messages) {
            if (message.mine || out.isEmpty()) out += mutableListOf(message) else out.last() += message
        }
        return out
    }

    /**
     * 历史里的图片和视频在这里没有发送快照，直接带进请求会被三条 wire 拒收。
     * 换成一句如实的中性描述：这一轮发过什么，就当聊过什么。
     */
    fun stripMedia(messages: List<Message>): List<Message> = messages.map { message ->
        val ref = message.image ?: return@map message
        if (message.text.isNotBlank()) message.copy(image = null)
        else message.copy(
            image = null,
            text = if (VideoPolicy.isVideo(ref.mime)) "[之前发过一段视频]" else "[之前发过一张图片]",
        )
    }

    /** 单轮也可能长得放不下：先裁成空，人设与核心记忆还要再试一次。 */
    fun withoutOldestRound(messages: List<Message>): List<Message> {
        val groups = rounds(messages)
        return if (groups.size <= 1) emptyList() else messages.drop(groups.first().size)
    }

    /** 要点进入顶部动态区，紧跟人设、其他参考与历史之前，后面才是本轮时间与思考节奏。 */
    fun insert(request: TextChatRequest, block: String): TextChatRequest {
        val messages = request.messages.toMutableList()
        messages.add(CompanionPrompt.dynamicInsertIndex(messages), WireMessage("system", block))
        return request.copy(messages = messages)
    }

    fun minimal(block: String, input: String, outputLimit: Int, status: String = "") = TextChatRequest(
        listOf(WireMessage("system", listOf(block, status).filter { it.isNotBlank() }.joinToString("\n")), WireMessage("user", input)),
        outputLimit = outputLimit,
    )

    /** 按预算截短：先按比例估，再逐步收紧，保证结果真的落在预算内。 */
    private fun truncate(text: String, tokens: Int): String {
        if (text.isEmpty()) return text
        val current = ConservativeTokens.tokens(text)
        if (current <= tokens) return text
        if (tokens <= 0) return ""
        var chars = (text.length.toLong() * tokens / current).toInt().coerceIn(1, text.length)
        while (chars > 1 && ConservativeTokens.tokens(text.take(chars)) > tokens) chars = chars * 4 / 5
        while (chars < text.length && ConservativeTokens.tokens(text.take(chars + 1)) <= tokens) chars++
        return text.take(chars).trimEnd()
    }

    /** 编号要点：整理步给的结论。 */
    private val pointLine = Regex("""^\d+\.\s.*""")

    /** 一条摘要或原文条目：带网址，且不是编号要点。 */
    private fun excerptLine(line: String) = "https://" in line && !pointLine.matches(line)

    /** 这轮真正做过的事：检索词、是否新查、读到还是复用。 */
    private fun factLine(line: String) = line.startsWith("这轮")

    /**
     * 预算紧时的取舍顺序：这次的结果状态（标题行）→ 必要要点 → 这一轮的说明（只一句）→
     * 至少一条真实短摘录（连它前面那句说明这是摘要还是原文）→ 还有余量才补长段引导。
     * 全程按原文顺序输出。
     */
    private fun compactBlock(block: String, budget: Int): String {
        if (ConservativeTokens.tokens(block) <= budget) return block
        val lines = block.lines().filter { it.isNotBlank() }
        if (lines.isEmpty()) return block
        val picked = linkedMapOf<Int, String>()
        var used = 0
        fun room() = budget - used
        fun keep(index: Int, text: String = lines[index]) {
            // 同一行可能因为两重理由被留两次：换掉旧值，只算一份。
            picked[index]?.let { old -> used -= ConservativeTokens.tokens(old) + 2 }
            picked[index] = text
            used += ConservativeTokens.tokens(text) + 2
        }
        val header = lines.indexOfFirst { it.startsWith("[") }
        val note = lines.indexOfFirst { it == STEP_NOTE }
        val excerpt = lines.indexOfFirst(::excerptLine)
        // 摘录前面那一句说明它到底是检索摘要还是读到的原文，跟着这条摘录一起留。
        val section = excerpt.takeIf { it > 0 }?.minus(1)?.takeIf {
            it != header && it != note && !pointLine.matches(lines[it]) && !lines[it].endsWith("：")
        }
        if (header >= 0) keep(header)
        // 这轮的标题行、两条状态和那句机制说明：都比长段引导省，先留住。
        lines.indices.filter { it != header && lines[it].startsWith("[") }.take(1).forEach { keep(it) }
        lines.indices.filter { factLine(lines[it]) }.take(2).forEach { keep(it) }
        lines.indexOfFirst { it == QUERY_NOTE }.takeIf { at -> at >= 0 }?.let { keep(it) }
        // 必要要点：一条条留，放不下就按余量截短，再放不下才丢。
        for (index in lines.indices.filter { pointLine.matches(lines[it]) }) {
            if (ConservativeTokens.tokens(lines[index]) + 2 <= room()) keep(index)
            else if (room() >= 48) keep(index, truncate(lines[index], room() - 2))
        }
        // 这一轮的说明只有一句，比长段引导和整条摘录都省，先留住。
        if (note >= 0 && ConservativeTokens.tokens(lines[note]) + 2 <= room()) keep(note)
        if (section != null && ConservativeTokens.tokens(lines[section]) + 2 <= room()) keep(section)
        // 至少留下这一条真实摘录；它太长就把摘录本身截短，不整条丢掉。
        if (excerpt >= 0 && room() >= 48) {
            val full = ConservativeTokens.tokens(lines[excerpt]) + 2
            keep(excerpt, if (full <= room()) lines[excerpt] else truncate(lines[excerpt], room() - 2))
        }
        // 还有余量再按原文顺序补长段引导与其余条目。
        for (index in lines.indices) {
            if (index in picked) continue
            if (ConservativeTokens.tokens(lines[index]) + 2 <= room()) keep(index)
        }
        return picked.keys.sorted().joinToString("\n") { picked.getValue(it) }
    }

    /**
     * 容量小到连人设加这一问都放不下时的保底：角色身份、要点、这一问一起按预算截短，
     * 每段都单独测过，加起来天然不超过 limit，不会再原样透传超预算请求。
     */
    private fun budgeted(
        persona: String,
        block: String,
        input: String,
        tail: String,
        limit: Int,
        outputLimit: Int,
        status: String = "",
    ): TextChatRequest {
        val usable = (limit - 24).coerceAtLeast(48)
        // 这一行状态先占住自己的位置，再按剩下预算分配，保证它不会被挤掉。
        val statusCost = if (status.isBlank()) 0 else ConservativeTokens.tokens(status) + 6
        val pool = (usable - statusCost).coerceAtLeast(24)
        val tailBudget = minOf(ConservativeTokens.tokens(tail), pool / 8)
        var personaBudget = minOf(ConservativeTokens.tokens(persona), pool * 55 / 100)
        var blockBudget = minOf(ConservativeTokens.tokens(block), pool * 30 / 100)
        var inputBudget = pool - personaBudget - blockBudget - tailBudget
        if (inputBudget < pool / 10) {
            val give = (pool / 10 - inputBudget).coerceAtMost(blockBudget).coerceAtLeast(0)
            blockBudget -= give
            inputBudget += give
        }
        if (personaBudget < 16) personaBudget = minOf(16, pool / 8)
        blockBudget = blockBudget.coerceAtLeast(16)
        inputBudget = inputBudget.coerceAtLeast(16)
        val messages = mutableListOf<WireMessage>()
        if (persona.isNotBlank() || status.isNotBlank()) {
            val text = listOf(truncate(persona, personaBudget).trimEnd(), status).filter { it.isNotBlank() }
            messages += WireMessage("system", text.joinToString("\n"))
        }
        messages += WireMessage("system", compactBlock(block, blockBudget))
        messages += WireMessage("user", truncate(input, inputBudget))
        if (tail.isNotBlank() && tailBudget >= 16) {
            messages += WireMessage("system", truncate(tail, tailBudget), turnContext = true)
        }
        return TextChatRequest(messages, outputLimit = outputLimit)
    }

    /**
     * 先按现役上下文装一次；装不下就丢最老的一轮重来，再到可选回忆；
     * 最后仍超预算时按预算截短人设、要点与这一问，永远不把超预算请求交给客户端。
     * [build] 是注入点，测试里可以换成不碰数据库的构造器。
     */
    fun fit(
        block: String,
        input: String,
        recent: List<Message>,
        references: List<PromptReference>,
        capacity: Int,
        outputLimit: Int,
        fallbackPersona: String = "",
        status: String = "",
        build: (List<Message>, List<PromptReference>) -> PromptBuild,
    ): TextChatRequest {
        val limit = AdaptiveContext.inputLimit(capacity, outputLimit)
        val blockCost = ConservativeTokens.tokens(block) + 16
        val statusCost = if (status.isBlank()) 0 else ConservativeTokens.tokens(status) + 8
        var history = recent
        var refs = references
        var lastReady: TextChatRequest? = null
        while (true) {
            val attempt = build(history, refs)
            if (attempt is PromptBuild.Ready) {
                lastReady = attempt.request
                if (attempt.estimatedInputTokens + blockCost + statusCost <= limit)
                    return banner(insert(attempt.request, block), status)
            }
            val trimmed = withoutOldestRound(history)
            if (trimmed.size < history.size) {
                history = trimmed
                continue
            }
            val optional = refs.filterNot { it.mandatory }
            if (optional.isNotEmpty()) {
                refs = refs - optional.last()
                continue
            }
            val ready = lastReady
            if (ready != null) {
                val tail = ready.messages.lastOrNull { it.role == "system" && it.turnContext }?.content.orEmpty()
                val persona = ready.messages.firstOrNull { it.role == "system" }?.content.orEmpty()
                return budgeted(persona, block, input, tail, limit, outputLimit, status)
            }
            return if (fallbackPersona.isNotBlank()) {
                budgeted(fallbackPersona, block, input, "", limit, outputLimit, status)
            } else minimal(block, input, outputLimit, status)
        }
    }
}
