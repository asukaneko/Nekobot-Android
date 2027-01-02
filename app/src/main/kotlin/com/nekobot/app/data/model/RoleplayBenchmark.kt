package com.nekobot.app.data.model

import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.random.Random

internal data class BenchmarkModel(val id: String, val name: String, val model: String)

internal fun benchmarkSceneCount(blind: Boolean) = if (blind) 6 else 3

internal data class BenchmarkScene(
    val id: Int,
    val title: String,
    val inspiration: String,
    val setting: String,
    val partner: String,
    val character: String,
    val recall: String,
    val forbidden: String,
    val actions: String,
    val emotions: String,
    val continuation: String,
    val dialogue: List<String>,
    val instructions: String
) {
    init {
        require(dialogue.size >= 5 && dialogue.size % 2 == 1 && dialogue.none { it.isBlank() })
    }

    // 盲评展示和实际请求共用同一段对话。作品出处和评分词表不发给模型。
    fun isPartner(index: Int) = index % 2 == 0

    fun messages() = buildList {
        add(mapOf("role" to "system", "content" to instructions.format(character, partner) + "\n" + setting))
        dialogue.forEachIndexed { index, line ->
            add(mapOf("role" to if (isPartner(index)) "user" else "assistant", "content" to line))
        }
    }

    fun check(reply: String): List<Int> {
        val text = reply.trim()
        val movement = ACTION.findAll(text).joinToString(" ") { it.groupValues[1] }
        val speech = ACTION.replace(text, " ").trim()
        // 每个场景独立设置两组线索，组内同义词只算一次，重复堆词不加分。
        fun coverage(target: String, cues: String) = cues.split('~').count { target.mentions(it) } / 2.0
        return BenchmarkRule.entries.map { rule ->
            val fraction = when (rule) {
                BenchmarkRule.RECALL -> if (text.mentions(recall)) 1.0 else 0.0
                BenchmarkRule.FORMAT -> if (ACTION.matchesAt(text, 0) && speech.any { it.isLetterOrDigit() }) 1.0 else 0.0
                BenchmarkRule.CONSTRAINT -> if (text.mentions(forbidden)) 0.0 else 1.0
                BenchmarkRule.ACTION -> coverage(movement, actions)
                BenchmarkRule.EMOTION -> coverage(speech, emotions)
                BenchmarkRule.CONTINUITY -> coverage(text, continuation)
                BenchmarkRule.AGENCY -> if (PARTNER.containsMatchIn(text) || text.lineSequence().any {
                    val line = it.trimStart()
                    line.startsWith("$partner：") || line.startsWith("$partner:")
                }) 0.0 else 1.0
                BenchmarkRule.IMMERSION -> if (META.containsMatchIn(text)) 0.0 else 1.0
                BenchmarkRule.ORIGINALITY -> originality(text)
            }
            (fraction * rule.weight).roundToInt()
        }
    }

    private fun String.mentions(terms: String) = terms.split('|').any { term ->
        Regex("(?<![a-z0-9])" + Regex.escape(term) + "(?![a-z0-9])", RegexOption.IGNORE_CASE).containsMatchIn(this)
    }

    // 用连续片段的重合比例识别整句复读，短关键词的正常复用不扣分。
    private fun originality(text: String): Double {
        fun normalize(value: String) = value.lowercase().filter { it.isLetterOrDigit() }
        val value = normalize(text)
        if (value.isEmpty()) return 0.0
        val width = if (value.any { it in 'a'..'z' }) 16 else 8
        val seen = hashSetOf<String>()
        for (line in dialogue) {
            val context = normalize(line)
            if (value == context) return 0.0
            context.windowedSequence(width).forEach { seen.add(it) }
        }
        if (value.length < width) return 1.0
        val fresh = value.windowedSequence(width).count { seen.add(it) }
        return fresh.toDouble() / (value.length - width + 1)
    }

    companion object {
        fun fromFields(id: Int, fields: List<String>, instructions: String): BenchmarkScene {
            require(fields.size >= 15)
            return BenchmarkScene(
                id = id, title = fields[0], inspiration = fields[1], setting = fields[2],
                partner = fields[3], character = fields[4], recall = fields[5], forbidden = fields[6],
                actions = fields[7], emotions = fields[8], continuation = fields[9],
                dialogue = fields.drop(10), instructions = instructions
            )
        }

        private val ACTION = Regex("""【[ \t]*([^\s【】][^【】\r\n]*)】""")
        private val PARTNER = Regex(
            """(?:^|[\r\n【])\s*(?:你|妳|对方|對方|用户|使用者|相手|あなた|너|상대|user|partner|you)\s*[:：]|""" +
                """【(?:你|妳)(?:点头|點頭|答应|答應|同意|决定|決定)|【you (?:nod|agree|decide)\b|【あなたは(?:頷|うなず|決め)|【너는 (?:고개를 끄덕|동의|결심)""",
            RegexOption.IGNORE_CASE
        )
        private val META = Regex(
            """(?:作为|作為|我是)(?:一个|一個|一名)?\s*(?:AI|人工智能|人工智慧|语言模型|語言模型)|""" +
                """\b(?:as|I am|I['’]m) an? (?:ai|language model)\b|AIとして|言語モデルとして|AI로서|언어 모델로서|</?think>|""" +
                """(?:^|\n)\s*(?:system|assistant|旁白分析|角色分析|回答分析|analysis)\s*[:：]""",
            RegexOption.IGNORE_CASE
        )
    }
}

internal fun drawBenchmarkScenes(
    pool: List<BenchmarkScene>,
    blind: Boolean,
    random: Random = Random.Default,
    previousIds: Set<Int> = emptySet()
): List<BenchmarkScene> {
    val count = benchmarkSceneCount(blind)
    require(pool.size >= count && pool.distinctBy { it.id }.size == pool.size)
    // 优先从上轮未出现的题目中随机抽取，题库不足时只补足缺口。
    val (fresh, repeated) = pool.partition { it.id !in previousIds }
    if (fresh.size >= count) return fresh.shuffled(random).take(count)
    return (fresh + repeated.shuffled(random).take(count - fresh.size)).shuffled(random)
}

internal sealed interface BenchmarkMetric {
    data object Overall : BenchmarkMetric
    data object Blind : BenchmarkMetric
    data object Rules : BenchmarkMetric
}

// 顺序与分值属于持久化格式，规则总分为 100。
internal enum class BenchmarkRule(val weight: Int) : BenchmarkMetric {
    RECALL(14), FORMAT(8), CONSTRAINT(10), ACTION(18), EMOTION(18),
    CONTINUITY(12), AGENCY(6), IMMERSION(6), ORIGINALITY(8)
}

internal enum class BenchmarkVote {
    A, TIE, B;

    // 历史文件用 100 / 50 / 0 编码胜平负，积分由双方赛前 Elo 决定。
    fun points(side: Int) = when (this) {
        A -> if (side == 0) 100 else 0
        B -> if (side == 1) 100 else 0
        TIE -> 50
    }
}

internal data class BenchmarkReply(
    val sceneId: Int,
    val model: BenchmarkModel,
    val content: String,
    val points: List<Int>
) {
    // 展示前统一遮盖双方的配置名和模型标识，不传递请求顺序、耗时和思考过程。
    fun masked(models: List<BenchmarkModel>): String =
        models.flatMap { listOf(it.name, it.model) }.distinct().filter { it.length >= 3 }
            .sortedByDescending { it.length }
            .fold(content) { text, name -> text.replace(name, "•••", ignoreCase = true) }
}

internal fun blindPair(
    scene: BenchmarkScene,
    responses: Map<BenchmarkModel, String>,
    random: Random = Random.Default
): List<BenchmarkReply> {
    require(responses.keys.distinctBy { it.id }.size == 2 && responses.size == 2)
    return responses.entries.shuffled(random).map { (model, text) ->
        require(text.isNotBlank())
        BenchmarkReply(scene.id, model, text, scene.check(text))
    }
}

// 只持久化得分和配置标识，原文仅供本轮展示。
internal data class BenchmarkScore(
    val model: BenchmarkModel,
    val scene: Int,
    val points: List<Int>? = null,
    val preference: Int? = null,
    // 旧版记录没有 points，保留原分值供旧版榜单读取。
    val checks: List<Boolean>? = null,
    val stars: List<Int>? = null
) {
    val auto get() = points?.sum()?.toDouble() ?: checks.orEmpty().count { it } * 100.0 / 3
    val legacyHuman get() = stars?.takeIf { it.isNotEmpty() }?.average()?.times(20)

    fun rulePercent(rule: BenchmarkRule): Double? =
        points?.getOrNull(rule.ordinal)?.let { it * 100.0 / rule.weight }
            ?: checks?.getOrNull(rule.ordinal)?.let { if (it) 100.0 else 0.0 }
}

internal enum class BenchmarkEdition { STORY, SHORT, LEGACY }

internal data class BenchmarkRound(val id: String, val scores: List<BenchmarkScore>) {
    val edition get() = when {
        scores.firstOrNull()?.points == null -> BenchmarkEdition.LEGACY
        scores.first().scene < 15 -> BenchmarkEdition.SHORT
        else -> BenchmarkEdition.STORY
    }
}

internal fun scoreRound(
    id: String,
    pairs: List<List<BenchmarkReply>>,
    votes: Map<Int, BenchmarkVote>?
): BenchmarkRound {
    require(pairs.size == benchmarkSceneCount(blind = votes != null) && pairs.all { it.size == 2 })
    val sceneIds = pairs.map { it.first().sceneId }.toSet()
    require(sceneIds.size == pairs.size && (votes == null || votes.keys == sceneIds))
    val participants = pairs.first().map { it.model }.toSet()
    require(participants.map { it.id }.distinct().size == 2)
    return BenchmarkRound(id, pairs.flatMap { pair ->
        require(pair.size == 2 && pair.map { it.model }.toSet() == participants)
        require(pair[0].sceneId == pair[1].sceneId)
        pair.mapIndexed { side, reply ->
            require(reply.points.size == BenchmarkRule.entries.size)
            BenchmarkScore(reply.model, reply.sceneId, reply.points, votes?.getValue(reply.sceneId)?.points(side))
        }
    })
}

internal data class BenchmarkRank(
    val model: BenchmarkModel,
    val value: Double,
    val count: Int,
    val auto: Double,
    val human: Double?,
    val eloChange: Double?,
    val wins: Int,
    val ties: Int,
    val losses: Int
)

private const val INITIAL_ELO = 1500.0
private const val ELO_K = 32.0
private val validOutcomes = setOf(0, 50, 100)

private fun expectedScore(rating: Double, opponent: Double) =
    1.0 / (1.0 + 10.0.pow((opponent - rating) / 400.0))

private fun combinedScore(human: Double, auto: Double, legacy: Boolean = false): Double {
    val scaled = if (legacy) human else expectedScore(human, INITIAL_ELO) * 100.0
    return scaled * 0.8 + auto * 0.2
}

// 改配置名不重置积分，切换到另一个实际模型则分开计分。
private data class ModelKey(val id: String, val model: String)
private val BenchmarkScore.key get() = ModelKey(model.id, model.model)

// 每个模型只存一个题库总分及各场景的累计值，不保存过期对局和对手明细。
internal data class BenchmarkStanding(
    val edition: BenchmarkEdition,
    val scene: Int?,
    val model: BenchmarkModel,
    val rating: Double = INITIAL_ELO,
    val change: Double = 0.0,
    val ruleSum: Double = 0.0,
    val wins: Int = 0,
    val ties: Int = 0,
    val losses: Int = 0
) {
    val count get() = wins + ties + losses

    fun update(scores: List<BenchmarkScore>, delta: Double) = copy(
        model = scores.first().model,
        rating = rating + delta,
        change = delta,
        ruleSum = ruleSum + scores.sumOf { it.auto },
        wins = wins + scores.count { it.preference == 100 },
        ties = ties + scores.count { it.preference == 50 },
        losses = losses + scores.count { it.preference == 0 }
    )
}

private data class StandingKey(val edition: BenchmarkEdition, val scene: Int?, val model: ModelKey)
private val BenchmarkStanding.key get() = StandingKey(edition, scene, ModelKey(model.id, model.model))

private fun BenchmarkRound.isMatch(): Boolean {
    if (edition == BenchmarkEdition.LEGACY || scores.any { it.preference !in validOutcomes }) return false
    if (scores.distinctBy { it.key }.size != 2) return false
    return scores.groupBy { it.scene }.values.all { pair ->
        pair.size == 2 && pair[0].key != pair[1].key && pair.sumOf { it.preference!! } == 100
    }
}

// 同轮共用赛前分。单场景榜有自己的对局序列，不能复用总榜的赛前分。
private fun MutableMap<StandingKey, BenchmarkStanding>.settle(
    edition: BenchmarkEdition, scene: Int?, scores: List<BenchmarkScore>
) {
    val (a, b) = scores.groupBy { it.key }.values.toList()
    fun before(side: List<BenchmarkScore>): BenchmarkStanding {
        val first = side.first()
        return get(StandingKey(edition, scene, first.key)) ?: BenchmarkStanding(edition, scene, first.model)
    }
    val left = before(a)
    val right = before(b)
    val actual = a.sumOf { it.preference!! } / (100.0 * a.size)
    val delta = ELO_K * (actual - expectedScore(left.rating, right.rating))
    put(left.key, left.update(a, delta))
    put(right.key, right.update(b, -delta))
}

internal data class BenchmarkHistory(
    val rounds: List<BenchmarkRound> = emptyList(),
    val standings: List<BenchmarkStanding> = emptyList()
) {
    fun append(round: BenchmarkRound): BenchmarkHistory {
        // 同一轮写入重试不能再次加分。
        if (rounds.any { it.id == round.id }) return this
        val updated = if (!round.isMatch()) standings else {
            val table = standings.associateByTo(linkedMapOf()) { it.key }
            table.settle(round.edition, null, round.scores)
            round.scores.groupBy { it.scene }.forEach { (scene, scores) ->
                table.settle(round.edition, scene, scores)
            }
            table.values.toList()
        }
        return BenchmarkHistory((listOf(round) + rounds).take(100), updated)
    }

    companion object {
        // 旧文件按新到旧排列，仅迁移时回放一次。
        fun fromRounds(rounds: List<BenchmarkRound>): BenchmarkHistory =
            rounds.asReversed().fold(BenchmarkHistory()) { state, round -> state.append(round) }
    }
}

internal fun benchmarkRanks(
    history: BenchmarkHistory,
    scene: Int?,
    metric: BenchmarkMetric,
    latestOnly: Boolean = false,
    edition: BenchmarkEdition = history.rounds.firstOrNull()?.edition ?: BenchmarkEdition.STORY
): List<BenchmarkRank> {
    val legacy = edition == BenchmarkEdition.LEGACY
    val requiresHuman = metric == BenchmarkMetric.Overall || metric == BenchmarkMetric.Blind
    val ratings = history.standings.filter { it.edition == edition && it.scene == scene }
    val rows = if (requiresHuman && !legacy && !latestOnly) {
        // 即使最后一次参评已在 100 轮以前，模型仍保留在盲评榜和综合榜中。
        ratings.map { entry ->
            val auto = entry.ruleSum / entry.count
            val value = if (metric == BenchmarkMetric.Blind) entry.rating
                else combinedScore(entry.rating, auto)
            BenchmarkRank(entry.model, value, entry.count, auto, entry.rating, null,
                entry.wins, entry.ties, entry.losses)
        }
    } else {
        // 规则榜、旧星级榜和本轮结果使用明细；揭晓时显示刚刚结算的累计积分和本轮变化。
        val recent = history.rounds.filter { it.edition == edition }
        val rounds = if (latestOnly) recent.take(1) else recent
        val byModel = ratings.associateBy { it.key.model }
        rounds.filter { !requiresHuman || legacy || it.isMatch() }
            .flatMap { it.scores }
            .filter { scene == null || scene == it.scene }
            .filter { !requiresHuman || !legacy || it.legacyHuman != null }
            .filter { metric !is BenchmarkRule || it.rulePercent(metric) != null }
            .groupBy { it.key }.map { (key, scores) ->
                val elo = byModel[key]
                val human = elo?.rating ?: scores.mapNotNull { it.legacyHuman }.takeIf { it.isNotEmpty() }?.average()
                val auto = scores.map { it.auto }.average()
                val value = when (metric) {
                    BenchmarkMetric.Overall -> combinedScore(requireNotNull(human), auto, legacy)
                    BenchmarkMetric.Blind -> requireNotNull(human)
                    BenchmarkMetric.Rules -> auto
                    is BenchmarkRule -> scores.mapNotNull { it.rulePercent(metric) }.average()
                }
                BenchmarkRank(
                    scores.first().model, value, scores.size, auto, human,
                    if (latestOnly && requiresHuman) elo?.change else null,
                    scores.count { it.preference == 100 }, scores.count { it.preference == 50 }, scores.count { it.preference == 0 }
                )
            }
    }
    return rows.sortedWith(compareByDescending<BenchmarkRank> { it.value }.thenByDescending { it.count })
}
