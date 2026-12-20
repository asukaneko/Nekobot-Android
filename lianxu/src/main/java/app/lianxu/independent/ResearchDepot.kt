package app.lianxu.independent

/**
 * 手机进程内的临时资料夹：只在内存里留查过的正文、字幕和必要的定位信息，按获取时间满 30 分钟释放，
 * 重启即失效。正文与媒体字节不进 SQLite、长期记忆、备份或日志。
 * 作用域按数据库、角色、来源分别记账，权限关了、原消息删了、话题换了都就地淘汰。
 */
internal data class ResearchMaterial(
    val id: String,
    val database: String,
    val role: String,
    val backend: String,
    val sourceId: Long,
    val revision: Long,
    val question: String,
    val title: String,
    val url: String,
    val layer: String,
    val article: ResearchArticle,
    val fetchedAt: Long,
    /** 取得这份材料时的来源许可戳；配置一变，旧材料不再复用。 */
    val stamp: String = "",
    /** 留在内存中的原任务编号。不同重试、不同提问的材料各自归属。 */
    val taskId: String = "",
) {
    val pageCount: Int get() = article.pageCount.coerceAtLeast(1)
    val length: Int get() = article.length

    /** 回到来源回执与卡片时用的证据行：摘录仍是 1200 字以内的短摘要，原文留在 [article]。 */
    fun evidence(): ResearchEvidence {
        val prefix = (if (layer.isBlank()) "资料" else layer) + "："
        return ResearchEvidence(
            title.ifBlank { url }.take(160),
            url,
            prefix + article.excerpt((1200 - prefix.length).coerceAtLeast(200)),
            body = article.body,
            layer = layer,
        )
    }

    fun describe(): String = if (title.isBlank()) url else "$title（$url）"
}

/** 复用判定的结果：选中的材料，以及在本轮问题里定位到的上下文。 */
internal data class ResearchReuse(val material: ResearchMaterial, val hits: List<ArticleHit>) {
    val matched: Boolean get() = hits.isNotEmpty()
}

internal object ResearchDepot {
    /** 获取后保留 30 分钟；到期即释放，不再参与复用。 */
    const val TTL = 30 * 60 * 1000L
    /** 单个角色最多留几份材料与多少字正文，超出按获取顺序淘汰最旧的。 */
    const val MAX_MATERIALS = 12
    const val MAX_CHARS = 60_000

    /** 测试可替换的时钟；线上就是系统时间。 */
    @Volatile
    var clock: () -> Long = { System.currentTimeMillis() }

    private val lock = Any()
    private data class Slot(val database:String,val role:String,val id:String)
    private val ResearchMaterial.slot get() = Slot(database, role, id)
    private val materials = LinkedHashMap<Slot, ResearchMaterial>()
    private val counters = mutableMapOf<String, Int>()

    fun now(): Long = clock()

    private fun scope(database: String, role: String) = database + "|" + role

    private fun sweepLocked(at: Long) {
        val expired = materials.values.filter { it.fetchedAt + TTL <= at }.map { it.slot }
        expired.forEach { materials.remove(it) }
    }

    private fun evictLocked(database: String, role: String) {
        while (true) {
            val rows = materials.values.filter { it.database == database && it.role == role }
            val chars = rows.sumOf { it.length }
            if (rows.size <= MAX_MATERIALS && chars <= MAX_CHARS) return
            val victim = rows.minByOrNull { it.fetchedAt } ?: return
            materials.remove(victim.slot)
        }
    }

    /** 把一批刚取得的证据登记进临时资料夹，返回本次真正留下的材料。 */
    fun register(
        database: String,
        role: String,
        backend: String,
        sourceId: Long,
        revision: Long,
        question: String,
        evidence: List<ResearchEvidence>,
        at: Long = now(),
        stamp: String = "",
        taskId: String = "",
    ): List<ResearchMaterial> {
        if (evidence.isEmpty() || role.isBlank() || database.isBlank()) return emptyList()
        synchronized(lock) {
            sweepLocked(at)
            val out = mutableListOf<ResearchMaterial>()
            val key = scope(database, role)
            for (item in evidence) {
                val body = ResearchArticle.normalize(item.body.ifBlank { item.excerpt })
                if (body.isBlank()) continue
                val existing = materials.values.firstOrNull {
                    it.database == database && it.role == role && it.url == item.url &&
                        it.backend == backend && it.sourceId == sourceId && it.revision == revision &&
                        it.question == question && it.article.body == body && it.stamp == stamp && it.taskId == taskId
                }
                if (existing != null) {
                    out += existing
                    continue
                }
                val next = (counters[key] ?: 0) + 1
                counters[key] = next
                val material = ResearchMaterial(
                    id = "M$next",
                    database = database,
                    role = role,
                    backend = backend,
                    sourceId = sourceId,
                    revision = revision,
                    question = question,
                    title = item.title,
                    url = item.url,
                    layer = item.layer,
                    article = ResearchArticle(item.title, item.url, body),
                    fetchedAt = at,
                    stamp = stamp,
                    taskId = taskId,
                )
                materials[material.slot] = material
                evictLocked(database, role)
                if (materials.containsKey(material.slot)) out += material
            }
            return out
        }
    }

    fun materials(database: String, role: String, backend: String? = null, at: Long = now()): List<ResearchMaterial> =
        synchronized(lock) {
            sweepLocked(at)
            materials.values.filter {
                it.database == database && it.role == role && (backend == null || it.backend == backend)
            }.sortedBy { it.fetchedAt }
        }

    fun find(database: String, role: String, id: String, at: Long = now()): ResearchMaterial? =
        synchronized(lock) {
            sweepLocked(at)
            materials[Slot(database, role, id)]
        }

    /**
     * 同一话题内的追问先在本地找：命中词就带回相邻上下文，问题本身和原文有交集就整份可读。
     * 换了主体（另一家、改成别处）时不自动套用旧材料，交回调用方重新去查；
     * 要接着读某一份，由调用方明确指定材料短索引。
     * [keep] 由调用方按来源权限、原消息归属和有效期逐条核验。
     */
    fun reuse(
        database: String,
        role: String,
        question: String,
        backend: String,
        at: Long = now(),
        keep: (ResearchMaterial) -> Boolean = { true },
    ): List<ResearchReuse> {
        if (switchMarker.containsMatchIn(question)) return emptyList()
        val fresh = materials(database, role, at = at).filter(keep)
        if (fresh.isEmpty()) return emptyList()
        // 并发时，后问可能先完成。按发问顺序选一组，不能拼接不同问题的材料。
        val named = fresh.filter { namesTopic(it, question) }.ifEmpty { fresh }
        val candidates = named.filter { it.backend == backend }.ifEmpty { named }
        val latest = candidates.maxOf { it.sourceId }
        val current = candidates.filter { it.sourceId == latest && canAnswer(it, question) }
        if (current.isEmpty()) return emptyList()
        if (question.startsWith("https://", ignoreCase = true)) return current.map { ResearchReuse(it, emptyList()) }
        val terms = ResearchArticle.terms(question)
        val words = Regex("""[A-Za-z][A-Za-z0-9-]{2,}""").findAll(question).map { it.value }.toList()
        // 中文细节已在 canAnswer 中核对过，问得长也能凭两个字定位。英文专名仍逐词核对。
        val ordered = if (words.isEmpty()) current else current.filter { material ->
            val subject = material.question + " " + material.title
            subject.contains(words.first(), true) &&
                words.all { subject.contains(it, true) || material.article.body.contains(it, true) }
        }
        val out = mutableListOf<ResearchReuse>()
        for (material in ordered.asReversed()) {
            val hits = material.article.locate(terms)
            if (hits.isNotEmpty()) out += ResearchReuse(material, hits)
        }
        if (out.isNotEmpty()) return out
        // 没有命中词时，问题本身和这份材料问的是同一件事才退回通读。
        val shared = ordered.asReversed().filter { material ->
            val tokens = ResearchArticle.terms(material.question)
            tokens.count { token -> token.length >= 2 && question.contains(token) } > 0
        }
        return shared.map { ResearchReuse(it, emptyList()) }
    }

    /** 先核对指向的对象，再在正文找细节。正文里顺带提到的另一家不能作为主体依据。 */
    fun canAnswer(material: ResearchMaterial, question: String): Boolean {
        if (material.layer == "搜索结果") return false
        val text = question.trim()
        if (text.startsWith("https://", ignoreCase = true)) {
            val url = text.substringBefore('#')
            return url == material.url.substringBefore('#') || url == material.question.substringBefore('#')
        }
        if (switchMarker.containsMatchIn(text) || refresh.containsMatchIn(text)) return false
        val topic = topicOf(text)
        val prefix = prefixOf(topic)
        if (navigation.matches(topic)) return true
        val subject = material.question + " " + material.title
        if (prefix.isNotEmpty() && prefix !in implicit && !subject.contains(prefix, true)) {
            // “那学生票有优惠吗”问的是正文里的“学生票优惠”。只凭零散关键词不能认作同一件事。
            if (!text.startsWith("那") || !topic.endsWith("吗")) return false
            val phrase = topic.dropLast(1)
            val verb = questionVerb.find(phrase) ?: return false
            if (verb.range.first != prefix.length || verb.range.last == phrase.lastIndex) return false
            if (phrase !in material.article.body && phrase.removeRange(verb.range) !in material.article.body) return false
        }
        // 仅同名（如一个城市）还不够。把主语、疑问词拿掉，再看问到的细节是否有出处。
        val rest = topic.drop(prefix.length).trimStart('的')
        return inquiry.split(rest).all { part ->
            val terms = ResearchArticle.terms(part).filter { it.any(Char::isLetter) }
            terms.isEmpty() || terms.any { subject.contains(it, true) || material.article.body.contains(it, true) }
        }
    }

    /** 已聊过别的事时，须由用户明确说出旧对象，不能由工具补写的关键词替用户决定。 */
    fun namesTopic(material: ResearchMaterial, original: String): Boolean {
        val topic = topicOf(original.trim())
        if (topic.startsWith("https://", true)) return canAnswer(material, topic)
        val prefix = prefixOf(topic)
        return prefix.length >= 2 && prefix !in implicit && !navigation.matches(topic) &&
            (material.question.contains(prefix, true) || material.title.contains(prefix, true))
    }

    fun matchesNamedTopic(material: ResearchMaterial, original: String, query: String): Boolean {
        val name = prefixOf(topicOf(original.trim()))
        return namesTopic(material, original) && query.contains(name, ignoreCase = true)
    }

    // 来源要求留给核对步骤，定位主体时只看对象和所问的细节。
    val officialSource = Regex("""(?:官方网站|官网)(?:上)?(?:写|说)?的?""")
    private fun topicOf(text: String) = text.replaceFirst(lead, "").replaceFirst(officialSource, "")
        .replaceFirst(whenFirst, "").trimStart().trimEnd('？', '?', '。')
    private fun prefixOf(topic: String) = topic.take(detail.find(topic)?.range?.first ?: topic.length).trimEnd('的')
    private val lead = Regex("""^(?:(?:请问(?:一下)?|请|帮我|麻烦|查一下|查查|查询|看看|那么|那|这个|刚才的)\s*)+""")
    private const val WHEN = """(?:周|星期|礼拜)[一二三四五六日天末]|今天|明天|后天"""
    private const val VERB = """有没有|有无|是不是|有|是"""
    private val questionVerb = Regex(VERB)
    private const val INQUIRY = """几点|多少|什么时候|哪些|哪家|哪座|哪几|能否|可以|是否|怎么|如何|需要|要不要|允许|(?:$VERB)(?=.*吗$)"""
    private val whenFirst = Regex("^(?:$WHEN)(?:早上|上午|中午|下午|晚上)?[，,\\s]*")
    private val inquiry = Regex("""$WHEN|$INQUIRY|开放|营业|[，,。？?\s]""")
    private val detail = Regex("""[\s,，。？?：:、]|$WHEN|$INQUIRY|现在|淡季|旺季|能|入场|门票|票价|免费|优惠|开放|营业|闭馆|开门|关门|开吗""")
    private val navigation = Regex("""(?:接着|继续|再)?(?:看|读|翻)?(?:原文|全文|下一页|第[一二三四五六七八九十0-9]+页)[。？?]?""")
    private val implicit = setOf("它", "这里", "那里", "里面", "馆里", "店里", "场内", "馆内", "店内")
    val refresh = Regex("""重新查|再(?:帮我)?查|再搜|重搜|重查""")

    /** 换了主体再问时，旧材料不再自动套用；需要就重新查。 */
    private val switchMarker = Regex("""(?:另|别家|别的|其他|其它|换|改问|改聊|再问一|换一家|改去|另一家)""")

    fun purge(at: Long = now()) = synchronized(lock) {
        sweepLocked(at)
        materials.clear()
        counters.clear()
    }

    fun clearScope(database: String, role: String) = synchronized(lock) {
        materials.values.filter { it.database == database && it.role == role }.map { it.slot }.forEach { materials.remove(it) }
        counters.remove(scope(database, role))
    }

    fun clearRole(role: String) = synchronized(lock) {
        materials.values.filter { it.role == role }.map { it.slot }.forEach { materials.remove(it) }
        counters.keys.filter { it.substringAfter('|') == role }.forEach { counters.remove(it) }
    }

    fun clearAll() = synchronized(lock) {
        materials.clear()
        counters.clear()
    }

    fun clearSource(database: String, role: String, sourceId: Long) = synchronized(lock) {
        materials.values.filter { it.database == database && it.role == role && it.sourceId == sourceId }
            .map { it.slot }.forEach { materials.remove(it) }
    }

    fun clearBackend(backend: String) = synchronized(lock) {
        materials.values.filter { it.backend == backend }.map { it.slot }.forEach { materials.remove(it) }
    }

    fun size(at: Long = now()): Int = synchronized(lock) { sweepLocked(at); materials.size }

    fun chars(at: Long = now()): Int = synchronized(lock) { sweepLocked(at); materials.values.sumOf { it.length } }
}
