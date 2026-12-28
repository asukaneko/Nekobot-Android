package com.nekobot.app.ui.screens.chat

import com.nekobot.app.R
import com.nekobot.app.data.local.LiveClip
import java.text.BreakIterator

// 保持已有枚举名，用户为模型保存的绑定按名称索引。
internal enum class LiveCue(val label: Int, words: String, assets: String, val gesture: Boolean = false) {
    SHY(R.string.live_actor_shy, "脸红|臉紅|红了脸|紅了臉|害羞|羞涩|羞澀|不好意思|照れ|赤面|부끄|blush|\\bshy\\b", "shy|blush|照れ|害羞|脸红|臉紅"),
    SAD(R.string.live_actor_sad, "难过|難過|流泪|流淚|泪水|淚水|哭|哽咽|伤心|傷心|委屈|失落|好遗憾|好遺憾|对不起|對不起|ごめん|미안|sorry|悲し|泣|슬프|울먹|\\bsad|tears|crying|sobbed", "sad|cry|tear|悲|哭|泣"),
    ANGER(R.string.live_actor_anger, "生气|生氣|愤怒|憤怒|怒|皱眉|皺眉|气鼓鼓|氣鼓鼓|火大|太过分了|太過分了|气死我了|氣死我了|화가|angry|\\banger|furious", "angry|anger|怒|生气|生氣"),
    SURPRISE(R.string.live_actor_surprise, "惊讶|驚訝|震惊|震驚|吃惊|吃驚|惊呆|一惊|一驚|吓了一跳|嚇了一跳|瞪大|愣住|不会吧|不會吧|居然|难以置信|難以置信|no way|まさか|愣了愣|びっくり|驚い|놀라|surpris|shock|gasp|😮|😲", "surpris|shock|驚|惊"),
    LAUGH(R.string.live_actor_laugh, "哈哈+|嘻嘻+|大笑|笑出声|笑出聲|笑出了声|噗嗤|爆笑|깔깔|laugh|giggl|😂|🤣", "laugh|giggle|大笑|爆笑"),
    JOY(R.string.live_actor_joy, "微笑|笑了|笑着|笑著|轻笑|輕笑|笑意|开心|開心|高兴|高興|太好了|太好啦|太棒了|好耶|太喜欢了|太喜歡了|谢谢你|謝謝你|ありがとう|고마워|thank you|笑顔|嬉し|미소|웃|기뻐|smil|\\bhappy|\\bjoy|😊|😄", "smil|happy|joy|笑|开心|開心"),
    WORRY(R.string.live_actor_worry, "担心|擔心|不安|紧张|緊張|害怕|发抖|發抖|慌张|慌張|怎么办|怎麼辦|糟了|心配|怖い|걱정|두려|worr(y|ied)|nervous|afraid|scared|😰", "worr|fear|scared|nervous|不安|紧张|緊張|心配"),
    THINK(R.string.live_actor_think, "沉思|思索|想了想|思考|若有所思|犹豫|猶豫|考え込|고민|ponder|thoughtful|hesitat|🤔", "think|ponder|思考|沉思|考え"),
    CONFUSED(R.string.live_actor_confused, "疑惑|不解|困惑|奇怪|为什么呢|為什麼呢|怎么回事|怎麼回事|何だろう|의아|confus|puzzl|❓", "confus|puzzl|question|疑惑|困惑"),
    RELIEF(R.string.live_actor_relief, "松了?一?口气|鬆了?一?口氣|如释重负|如釋重負|安心|放心了|还好没|還好沒|总算|總算|ほっと|안도|relie(f|ved)|😌", "relie|relax|安心|放松|放鬆"),
    TIRED(R.string.live_actor_tired, "哈欠|困了|疲惫|疲憊|好累|睡眼|眠い|졸리|\\btired|sleepy|yawn|🥱", "tired|sleep|yawn|眠|困倦"),
    NOD(R.string.live_actor_nod, "点(?:了点|了|点)?头|點(?:了點|了|點)?頭|颔首|嗯嗯|没错|沒錯|我同意|说得对|說得對|その通り|맞아요|I agree|頷|うなず|끄덕|\\bnod(?:s|ded|ding)?\\b", "nod|点头|點頭|頷", true),
    SHAKE(R.string.live_actor_shake, "摇(?:了摇|了|摇)?头|搖(?:了搖|了|搖)?頭|绝对不行|絕對不行|我不同意|首を振|가로저|(?:shakes?|shook|shaking) (?:his |her |their |my )?head", "head[_ -]?shake|shake[_ -]?head|摇头|搖頭", true),
    TILT(R.string.live_actor_tilt, "歪(?:了歪|着|著|了)?(?:脑袋|腦袋|头|頭)|首をかしげ|갸웃|tilt(?:s|ed|ing)? (?:his |her |their |my )?head", "tilt|歪头|歪頭|かしげ", true),
    DOWN(R.string.live_actor_down, "低(?:下|着|著|了|下了)?[头頭]|垂(?:下|着|著)?眼|垂眸|俯[头頭]|うつむ|고개를 숙|look(?:s|ed|ing)? down", "look[_ -]?down|bow|低头|低頭|俯", true),
    AWAY(R.string.live_actor_away, "移开(?:视线|目光)|移開(?:視線|目光)|别过脸|別過臉|避开目光|撇过头|目をそら|시선을 돌|look(?:s|ed|ing)? away|avert", "away|avert|移开|移開|そら", true),
    WINK(R.string.live_actor_wink, "眨(?:了眨|了)?一只眼|眨(?:了眨|了)?一隻眼|抛媚眼|ウィンク|윙크|wink|😉", "wink|媚眼|ウィンク", true),
    BLINK(R.string.live_actor_blink, "眨(?:了眨|了|眨)?(?:眼睛|眼)|瞬き|깜빡|blink", "blink|眨眼|瞬き", true),
    CLOSE(R.string.live_actor_close, "[闭閉](?:上了|上|起|着|著)?(?:双|雙)?眼|合上双眼|目を閉じ|눈을 감|clos(?:e|es|ed|ing) (?:her |his |my |their )?eyes", "close[_ -]?eye|eyes?[_ -]?close|闭眼|閉眼", true),
    SIGH(R.string.live_actor_sigh, "[叹嘆](?:了|了口|口|了声|了聲)?[气氣]|叹息|嘆息|唉+|ため息|한숨|\\bsigh(?:s|ed|ing)?\\b", "sigh|叹气|嘆氣|ため息", true),
    PAUSE(R.string.live_actor_pause, "停顿|停頓|顿了顿|頓了頓|停了停|沉默|良久|黙り|沈黙|침묵|paus(?:e|es|ed|ing)|fell silent|…+|\\.{3,}|——+", "pause|silent|沉默|停顿|停頓", true),
    NEUTRAL(R.string.live_actor_neutral, "(?!)", "neutral|normal|default|通常|普通");

    val dialogue = Regex(words, RegexOption.IGNORE_CASE)
    private val filenames = Regex(assets, RegexOption.IGNORE_CASE)

    fun matches(clip: LiveClip) = filenames.containsMatchIn(clip.name)
    fun match(clips: List<LiveClip>): Int = clips.indexOfFirst(::matches)
}

/** 一个表情可以带多个先后出现的手势。offset 是打字机已经显示的 UTF-16 长度。 */
internal data class LiveBeat(
    val offset: Int = 0,
    val face: LiveCue = LiveCue.NEUTRAL,
    val action: LiveCue = face,
    val holdMs: Int = 0
)

private val negated = Regex(
    "(?:你怎么|你怎麼|你在|你别|你別|别再|別再|并不|並不|没[有再]?|沒[有再]?|不[再会會是]?|别|別|并非|並非|没有丝毫|毫无|毫無|不要|\\b(?:not|never|no|didn't|don't|isn't)\\s+)(?:很|太|那么|那麼|真的|really )?$",
    RegexOption.IGNORE_CASE
)
private val question = Regex("[?!！？]+")
private val boundaries = "，,。、!！?？；;：:\n…—"
private data class Signal(val start: Int, val end: Int, val cue: LiveCue)

/** 按出现顺序排演，同一小句中的表情和动作可以叠加；语气标点只在缺少明确线索时补位。 */
internal fun liveBeats(text: String): List<LiveBeat> {
    val signals = LiveCue.entries.filterNot { it == LiveCue.NEUTRAL }.flatMap { cue ->
        cue.dialogue.findAll(text).map { Signal(it.range.first, it.range.last + 1, cue) }
    }.sortedWith(compareBy<Signal> { it.start }.thenByDescending { it.end })
    val result = mutableListOf<LiveBeat>()
    var end = 0
    var face = LiveCue.NEUTRAL
    var lastFace = -100
    fun emit(hit: Signal) {
        if (hit.start < end) return
        val cue = hit.cue
        val gap = text.substring(end, hit.start)
        end = hit.end
        if (cue != LiveCue.PAUSE && negated.containsMatchIn(text.substring(maxOf(0, hit.start - 18), hit.start))) return
        if (hit.start - lastFace > 42 || gap.count { it in "。！？!?\n" } >= 2) face = LiveCue.NEUTRAL
        val previous = result.lastOrNull()
        val repeatDistance = if (cue == LiveCue.PAUSE) 4 else 24
        if (previous?.action == cue && hit.start - previous.offset < repeatDistance) return
        if (!cue.gesture) {
            face = cue
            lastFace = end
        }
        val hold = if (cue != LiveCue.PAUSE) 0 else when (text[hit.start]) {
            '…', '.', '—' -> 430
            else -> 650
        }
        val together = previous != null && gap.length <= 4 && gap.none { it in boundaries } &&
            previous.action != LiveCue.PAUSE && cue != LiveCue.PAUSE && previous.action.gesture != cue.gesture
        if (together) {
            val prior = result.removeAt(result.lastIndex)
            result.add(LiveBeat(end, face, if (cue.gesture) cue else prior.action))
        } else result.add(LiveBeat(end, face, cue, hold))
    }
    var cursor = 0
    for (punctuation in question.findAll(text)) {
        while (cursor < signals.size && signals[cursor].start < punctuation.range.first) emit(signals[cursor++])
        val last = result.lastOrNull()
        if (last == null || punctuation.range.first - last.offset >= 14) {
            val mark = punctuation.value
            if ('?' in mark || '？' in mark || mark.length > 1) {
                emit(Signal(punctuation.range.first, punctuation.range.last + 1,
                    if (mark.length > 1) LiveCue.SURPRISE else LiveCue.CONFUSED))
            }
        }
    }
    while (cursor < signals.size) emit(signals[cursor++])
    return result
}

internal fun novelCue(text: String) = liveBeats(text).firstOrNull()?.action ?: LiveCue.NEUTRAL

private val narrationPairs = mapOf(
    '(' to ')', '[' to ']', '{' to '}', '【' to '】', '〔' to '〕', '〖' to '〗', '〘' to '〙', '〚' to '〛'
)
private val dialoguePairs = mapOf('「' to '」', '『' to '』', '“' to '”', '‘' to '’')

/** 只控制口型。跨页保留括号层级，流式字幕遇到左括号就立即生效，描写里嵌套的引语也可开口。 */
internal fun novelNarration(pages: List<String>): List<BooleanArray> {
    val closers = ArrayDeque<Char>()
    return pages.map { text ->
        BooleanArray(text.length) { index ->
            val char = when (val raw = text[index]) {
                '（' -> '('
                '）' -> ')'
                '［' -> '['
                '］' -> ']'
                '｛' -> '{'
                '｝' -> '}'
                else -> raw
            }
            val close = narrationPairs[char] ?: dialoguePairs[char]
            val wasNarrating = closers.lastOrNull() in narrationPairs.values
            if (close != null) closers.addLast(close)
            else if (char == closers.lastOrNull()) closers.removeLast()
            wasNarrating || closers.lastOrNull() in narrationPairs.values
        }
    }
}

internal data class NovelTick(val offset: Int, val startMs: Int, val beat: LiveBeat?, val narrating: Boolean)

/** 标点连写只停一次。时间表同时供文字揭示和语音播放进度使用。 */
internal class NovelTiming(
    text: String, role: Boolean, narration: BooleanArray = novelNarration(listOf(text)).single()
) {
    val ticks: List<NovelTick>
    val duration: Int
    init {
        val events = if (role) liveBeats(text).associateBy { it.offset } else emptyMap()
        val breaks = BreakIterator.getCharacterInstance().apply { setText(text) }
        var ms = 0
        ticks = buildList {
            var end = breaks.next()
            while (end != BreakIterator.DONE) {
                val beat = events[end]
                add(NovelTick(end, ms, beat, narration[end - 1]))
                val char = text[end - 1]
                val next = text.getOrNull(end)
                val base = when {
                    next != null && next in "…。！？!?.,—" -> 28
                    char == '\n' -> 320
                    char in "。！？!?" || char == '.' && next?.isWhitespace() == true -> 240
                    char in "，、；：,:;" -> 140
                    char == '…' -> 380
                    char.code > 255 -> 46
                    else -> 30
                }
                ms += maxOf(base, beat?.holdMs ?: 0, if (beat != null) 270 else 0)
                end = breaks.next()
            }
        }
        duration = ms
    }
}

// TTS 返回整条消息的音频，没有逐字时间戳。按各页长度分配播放区间，页内保留标点和动作的时间权重。
internal fun voicePageRange(pages: List<String>, page: Int): ClosedFloatingPointRange<Double> {
    if (pages.size <= 1) return 0.0..1.0
    val total = pages.sumOf { it.length }.coerceAtLeast(1).toDouble()
    val before = (0 until page).sumOf { pages[it].length }
    return (before / total)..((before + pages[page].length) / total)
}

internal fun voiceElapsed(position: Double, range: ClosedFloatingPointRange<Double>, duration: Int): Int =
    ((position - range.start) / (range.endInclusive - range.start) * duration).toInt()

/** 自动选择轮换同类片段。-1 表示自动，-2 是用户明确选择的“无”。 */
internal class LiveClipCycle {
    private val previous = mutableMapOf<LiveCue, Int>()

    fun pick(cue: LiveCue, clips: List<LiveClip>, saved: Int, motion: Boolean = false): Int {
        if (saved == -2 || saved in clips.indices) return saved
        // “normal”常指普通配音动作，不能在每次翻页时自动播放。
        if (motion && cue == LiveCue.NEUTRAL) return -1
        var matches = clips.indices.filter { cue.matches(clips[it]) }
        if (matches.isEmpty() && !motion && cue == LiveCue.LAUGH) {
            matches = clips.indices.filter { LiveCue.JOY.matches(clips[it]) }
        }
        if (matches.isEmpty()) return -1
        val last = previous[cue] ?: -1
        val next = matches.firstOrNull { it > last } ?: matches.first()
        previous[cue] = next
        return next
    }
}
