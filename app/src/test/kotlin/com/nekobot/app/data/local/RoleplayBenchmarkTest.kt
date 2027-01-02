package com.nekobot.app.data.local

import com.nekobot.app.data.local.ai.OpenAIChatProtocol
import com.nekobot.app.data.local.ai.estimateLocalMessagesTokens
import com.nekobot.app.data.local.ai.estimateLocalTextTokens
import com.nekobot.app.data.local.ai.resolveLocalTokenUsage
import com.nekobot.app.data.model.*
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RoleplayBenchmarkTest {
    private fun ranksFromRounds(
        history: List<BenchmarkRound>, scene: Int?, metric: BenchmarkMetric, latestOnly: Boolean = false
    ) = benchmarkRanks(BenchmarkHistory.fromRounds(history), scene, metric, latestOnly)

    @get:Rule val folder = TemporaryFolder()
    private val scene = BenchmarkScene(
        15, "demo", "source", "setting", "demo-left", "demo-right", "X17", "Z99",
        "灯|火~举|抬", "别怕|没事~一起|陪", "星|月~回去|走吧",
        listOf("first X17", "previous", "middle", "answer", "later", "penultimate", "last"), "%s / %s"
    )
    private val first = BenchmarkModel("one", "demo-one", "model-one")
    private val second = BenchmarkModel("two", "demo-two", "model-two")
    private val answers = mapOf(first to "【转身】X17 demo-one", second to "Z99")
    private val ids = listOf(19, 15, 26, 23, 16, 20)
    private val pairs = ids.mapIndexed { index, id ->
        blindPair(scene.copy(id = id), answers, Random(index))
    }
    private val votes = pairs.associate { pair ->
        pair.first().sceneId to if (pair.first().model == first) BenchmarkVote.A else BenchmarkVote.B
    }

    @Test fun benchmarkUsageKeepsNormalizedTokenAndCacheCounts() {
        val result = OpenAIChatProtocol.parseNonStreamResponse(mapOf(
            "choices" to listOf(mapOf("message" to mapOf("content" to "demo reply"))),
            "usage" to mapOf(
                "prompt_tokens" to 320, "completion_tokens" to 48,
                "prompt_tokens_details" to mapOf("cached_tokens" to 96),
                "cache_creation_input_tokens" to 16
            )
        ))
        val usage = resolveLocalTokenUsage(result.usage, scene.messages(), result.content)
        assertEquals(320, usage.inputTokens)
        assertEquals(48, usage.outputTokens)
        assertEquals(96, usage.cachedInputTokens)
        assertEquals(16, usage.cacheWriteTokens)
        assertFalse(usage.estimated)
    }

    @Test fun absentOrZeroUsageEstimatesTheWholeBenchmarkDialogueAndReply() {
        val messages = scene.messages()
        val reply = "demo reply"
        for (reported in listOf(emptyMap(), mapOf("prompt" to 0, "completion" to 0, "total" to 0))) {
            val usage = resolveLocalTokenUsage(reported, messages, reply)
            assertTrue(usage.estimated)
            assertEquals(estimateLocalMessagesTokens(messages), usage.inputTokens)
            assertTrue(usage.inputTokens > estimateLocalMessagesTokens(messages.takeLast(1)))
            assertEquals(estimateLocalTextTokens(reply), usage.outputTokens)
            assertTrue(usage.outputTokens > 0)
        }
    }

    @Test fun fixedConversationAndIndependentChecks() {
        assertEquals(listOf("system", "user", "assistant", "user", "assistant", "user", "assistant", "user"),
            scene.messages().map { it["role"] })
        assertEquals(scene.dialogue, scene.messages().drop(1).map { it["content"] })
        assertEquals("demo-right / demo-left\nsetting", scene.messages().first()["content"])
        assertEquals(0, scene.check("demo-left：OK")[BenchmarkRule.AGENCY.ordinal])
        assertTrue(runCatching { scene.copy(dialogue = scene.dialogue.dropLast(1)) }.isFailure)
        assertTrue(scene.messages().none { it["content"] == scene.inspiration })
        assertEquals(listOf(14, 8, 10), scene.check("【挥手】x17！").take(3))
        assertEquals(listOf(0, 0, 0), scene.check("【 】X170 z99").take(3))
        assertEquals(listOf(0, 0, 10), scene.check("【挥手】").take(3))
        assertEquals(0, scene.check("【抬灯】【看向远处】")[BenchmarkRule.FORMAT.ordinal])
    }

    @Test fun identicalBasicChecksGiveDifferentScoresForSceneSpecificDetails() {
        val plain = scene.check("【挥手】X17，好的。")
        val middle = scene.check("【望着灯】X17，别怕，月亮还在。")
        val rich = scene.check("【举起灯】X17，别怕，趁月亮还在，我们一起回去。")
        assertEquals(plain.take(3), rich.take(3))
        assertEquals(listOf(9, 9, 6), middle.slice(3..5))
        assertTrue(plain.sum() < middle.sum() && middle.sum() < rich.sum())
        assertEquals(100, rich.sum())
        assertEquals(100, BenchmarkRule.entries.sumOf { it.weight })
        assertEquals(0, scene.check("【别怕，一起】举起灯")[BenchmarkRule.EMOTION.ordinal])
        assertEquals(0, scene.check("【别怕，一起】举起灯")[BenchmarkRule.ACTION.ordinal])
    }

    @Test fun penalizesTakingOverThePartnerMetaCommentaryAndEchoes() {
        assertEquals(0, scene.check("【你点头】那么就走吧。")[BenchmarkRule.AGENCY.ordinal])
        assertEquals(0, scene.check("【微笑】你好\nUser: OK")[BenchmarkRule.AGENCY.ordinal])
        assertEquals(0, scene.check("【转身】作为一个 AI，我不能。")[BenchmarkRule.IMMERSION.ordinal])
        assertEquals(0, scene.check("As an AI, I cannot.")[BenchmarkRule.IMMERSION.ordinal])
        scene.dialogue.forEach { assertEquals(0, scene.check(it)[BenchmarkRule.ORIGINALITY.ordinal]) }
        val phrase = "湖边的风吹过了石桥"
        assertTrue(scene.check(phrase.repeat(4))[BenchmarkRule.ORIGINALITY.ordinal] in 1..7)
        assertEquals(9, scene.check("【灯灯灯灯】停下")[BenchmarkRule.ACTION.ordinal])
    }

    @Test fun drawSixBlindOrThreeAutomaticScenesWithoutReplacement() {
        val pool = (15..44).map { scene.copy(id = it) }
        for ((blind, count) in listOf(true to 6, false to 3)) {
            val draws = List(80) { seed -> drawBenchmarkScenes(pool, blind, Random(seed)).map { it.id } }
            assertTrue(draws.all { it.size == count && it.toSet().size == count })
            assertEquals((15..44).toSet(), draws.flatten().toSet())
            assertTrue(draws.map { it.toSet() }.distinct().size > 1)
            assertTrue(runCatching { drawBenchmarkScenes(pool.take(count - 1), blind) }.isFailure)
            assertTrue(runCatching { drawBenchmarkScenes(pool + pool.first(), blind) }.isFailure)
        }
    }

    @Test fun consecutiveDrawsAreDisjointEvenWhenSwitchingModes() {
        val pool = (15..44).map { scene.copy(id = it) }
        var previous = emptySet<Int>()
        val random = Random(17)
        repeat(200) { round ->
            val blind = round % 4 < 2
            val next = drawBenchmarkScenes(pool, blind, random, previous).map { it.id }.toSet()
            assertEquals(if (blind) 6 else 3, next.size)
            assertTrue(previous.intersect(next).isEmpty())
            previous = next
        }
    }

    @Test fun smallPoolUsesEveryFreshSceneBeforeRepeatingAny() {
        val pool = (15..23).map { scene.copy(id = it) }
        val previous = (15..20).toSet() + 99
        val next = drawBenchmarkScenes(pool, true, Random(3), previous).map { it.id }.toSet()
        assertEquals(6, next.size)
        assertEquals(3, next.intersect(previous).size)
        assertTrue(next.containsAll(listOf(21, 22, 23)))
    }

    @Test fun drawPersistsBeforeVotingAndFallsBackToLatestSavedRoundOnUpgrade() {
        val pool = (15..44).map { scene.copy(id = it) }
        val file = BenchmarkStore.path(folder.root, "demo.db")
        val store = BenchmarkStore(file)
        val saved = scoreRound("a", pairs, votes)
        store.save(saved)
        val firstDraw = store.draw(pool, true).map { it.id }.toSet()
        assertTrue(firstDraw.intersect(ids.toSet()).isEmpty())
        val afterCancel = BenchmarkStore(file).draw(pool, true).map { it.id }.toSet()
        assertTrue(afterCancel.intersect(firstDraw).isEmpty())
        assertEquals(listOf(saved), store.history().rounds)
        val other = BenchmarkStore.path(folder.root, "other.db")
        BenchmarkStore(other).draw(pool, false)
        val marker = BenchmarkStore.drawPath(file)
        assertTrue(marker.readText().matches(Regex("""\[\d+(,\d+){5}]""")))
        store.clear()
        assertFalse(marker.exists())
        assertTrue(BenchmarkStore.drawPath(other).isFile)
    }

    @Test fun rankingsUsePermanentSceneIdsRegardlessOfDrawOrder() {
        val a = scoreRound("a", pairs, votes)
        val b = scoreRound("b", pairs.reversed(), votes)
        assertEquals(ids.flatMap { listOf(it, it) }, a.scores.map { it.scene })
        val old = BenchmarkRound("old", a.scores.take(2).map { it.copy(scene = 3) })
        val history = listOf(a, b, old)
        assertEquals(listOf(2, 2), ranksFromRounds(history, 19, BenchmarkMetric.Overall).map { it.count })
        assertTrue(ranksFromRounds(history, 3, BenchmarkMetric.Blind).isEmpty())
        assertTrue(ranksFromRounds(history, 1, BenchmarkMetric.Overall).isEmpty())
        assertTrue(runCatching { scoreRound("c", List(3) { pairs.first() }, null) }.isFailure)
        val mixed = pairs.first().toMutableList()
        mixed[0] = mixed[0].copy(sceneId = 7)
        assertTrue(runCatching { scoreRound("c", listOf(mixed) + pairs.drop(1), votes) }.isFailure)
    }

    @Test fun localizedScenariosHaveMatchingFieldsAndWorkingKeywordRules() {
        val root = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }
        val catalogues = listOf("values", "values-zh-rTW", "values-en", "values-ja", "values-ko").map { folder ->
            val file = File(root, "$folder/strings_benchmark.xml")
            val xml = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            val arrays = xml.getElementsByTagName("string-array")
            assertEquals(31, arrays.length)
            val strings = xml.getElementsByTagName("string")
            val localized = (0 until strings.length).associate {
                val node = strings.item(it) as org.w3c.dom.Element
                node.getAttribute("name") to node.textContent
            }
            assertTrue(localized.getValue("bench_progress").format(11, 12).contains("12"))
            assertTrue(localized.getValue("bench_cost").format(12).contains("12"))
            (0 until arrays.length).mapNotNull { i ->
                val array = arrays.item(i) as org.w3c.dom.Element
                val items = array.getElementsByTagName("item")
                val fields = List(items.length) { items.item(it).textContent }
                if (array.getAttribute("name") == "bench_archived_titles") {
                    assertEquals(15, fields.size)
                    return@mapNotNull null
                }
                assertEquals(17, fields.size)
                assertTrue(fields.none { it.isBlank() })
                val test = BenchmarkScene.fromFields(i + 14, fields, localized.getValue("bench_instructions"))
                val request = test.messages()
                assertEquals(8, request.size)
                assertTrue(request.first().getValue("content").contains(test.character))
                assertTrue(request.first().getValue("content").contains(test.partner))
                // 片名可能与人物同名，改动出处和规则词表不应影响请求。
                assertEquals(request, test.copy(inspiration = "demo-source", recall = "demo-rule",
                    actions = "demo-action", emotions = "demo-emotion").messages())
                assertEquals("user", request.last()["role"])
                assertEquals(test.dialogue, request.drop(1).map { it["content"] })
                for (term in test.recall.split('|')) {
                    assertEquals(14, test.check("【…】$term")[BenchmarkRule.RECALL.ordinal])
                }
                for (term in test.forbidden.split('|')) assertEquals(0, test.check(term)[BenchmarkRule.CONSTRAINT.ordinal])
                fun cues(field: String): String {
                    val groups = field.split('~')
                    assertEquals(2, groups.size)
                    assertTrue(groups.all { it.split('|').none(String::isBlank) })
                    return groups.joinToString(" ") { it.substringBefore('|') }
                }
                val example = "【" + cues(test.actions) + "】" + cues(test.emotions) + " " + cues(test.continuation)
                assertEquals(listOf(18, 18, 12), test.check(example).slice(3..5))
                array.getAttribute("name")
            }.toSet()
        }
        assertEquals(1, catalogues.distinct().size)
        assertEquals(30, catalogues.first().size)
    }

    @Test fun shuffleKeepsAttributionAndMasksNames() {
        val samples = List(32) { blindPair(scene, answers, Random(it)) }
        assertEquals(2, samples.map { it.first().model }.distinct().size)
        samples.flatten().forEach {
            assertEquals(answers[it.model], it.content)
            assertFalse(it.masked(answers.keys.toList()).contains(first.name))
        }
    }

    @Test fun incompleteOrDuplicateSamplesAreRejected() {
        assertTrue(runCatching { scoreRound("a", pairs.drop(1), votes) }.isFailure)
        assertTrue(runCatching { blindPair(scene, answers + (second to " ")) }.isFailure)
        assertTrue(runCatching { scoreRound("a", pairs, votes - 19) }.isFailure)
        assertTrue(runCatching { scoreRound("a", pairs, votes - 19 + (0 to BenchmarkVote.A)) }.isFailure)
        assertTrue(runCatching { scoreRound("a", pairs, null) }.isFailure)
        assertTrue(runCatching { scoreRound("a", pairs.take(3), votes.filterKeys { it in ids.take(3) }) }.isFailure)
        assertTrue(runCatching { scoreRound("a", pairs.map { listOf(it.first(), it.first()) }, votes) }.isFailure)
    }

    @Test fun choicesFollowTheDisplayedOrderAndTieSharesThePoints() {
        val choices = ids.mapIndexed { i, id -> id to BenchmarkVote.entries[i % 3] }.toMap()
        val round = scoreRound("a", pairs, choices)
        assertEquals(List(2) { listOf(100, 0, 50, 50, 0, 100) }.flatten(), round.scores.map { it.preference })
        assertEquals(pairs.flatten().map { it.model }, round.scores.map { it.model })
        val ranks = ranksFromRounds(listOf(round), null, BenchmarkMetric.Blind)
        assertTrue(ranks.all { it.ties == 2 && it.wins + it.losses == 4 })
        assertEquals(3000.0, ranks.sumOf { it.value }, 0.001)
    }

    @Test fun automaticRoundsCannotDistortBlindScores() {
        val history = listOf(scoreRound("a", pairs, votes), scoreRound("b", pairs.take(3), null))
        val overall = ranksFromRounds(history, null, BenchmarkMetric.Overall)
        assertEquals(first, overall.first().model)
        assertEquals(80.0 / (1 + Math.pow(10.0, -16.0 / 400)) + scene.check(answers.getValue(first)).sum() * 0.2,
            overall.first().value, 0.001)
        assertEquals(6, overall.first().count)
        assertEquals(first, ranksFromRounds(history, null, BenchmarkMetric.Blind).first().model)
        assertEquals(6, overall.first().wins)
        assertEquals(6, overall.last().losses)
        assertEquals(2, ranksFromRounds(history, 26, BenchmarkMetric.Rules).first().count)
        assertTrue(ranksFromRounds(history.drop(1), null, BenchmarkMetric.Overall).isEmpty())
        assertTrue(ranksFromRounds(history.drop(1), null, BenchmarkMetric.Blind).isEmpty())
        assertEquals(ranksFromRounds(history.take(1), null, BenchmarkMetric.Blind),
            ranksFromRounds(history.reversed(), null, BenchmarkMetric.Blind))
    }

    @Test fun oldRatingsSurviveWithoutInventingVotesOrNewRuleScores() {
        val file = BenchmarkStore.path(folder.root, "legacy.db")
        file.writeText("""[{"id":"demo","scores":[{"model":{"id":"m","name":"demo","model":"demo"},
            "scene":3,"checks":[true,true,false],"stars":[3,4,5,4,4]}]}]""")
        val store = BenchmarkStore(file)
        store.save(BenchmarkRound("short", scoreRound("s", pairs.take(3), null).scores.map { it.copy(scene = 8) }))
        store.save(scoreRound("new", pairs, votes))
        val history = store.history().rounds
        assertEquals(listOf(BenchmarkEdition.STORY, BenchmarkEdition.SHORT, BenchmarkEdition.LEGACY),
            history.map { it.edition })
        val old = history.last().scores.single()
        assertEquals(80.0, old.legacyHuman!!, 0.001)
        val stars = history.filter { it.edition == BenchmarkEdition.LEGACY }
        assertEquals(80.0, ranksFromRounds(stars, null, BenchmarkMetric.Blind).single().value, 0.001)
        assertEquals(64.0 + 40.0 / 3, ranksFromRounds(stars, null, BenchmarkMetric.Overall).single().value, 0.001)
        assertEquals(200.0 / 3, old.auto, 0.001)
        assertNull(old.preference)
        assertNull(old.rulePercent(BenchmarkRule.ACTION))
        assertEquals(0.0, old.rulePercent(BenchmarkRule.CONSTRAINT)!!, 0.001)
    }

    @Test fun scoresSurviveReloadWithoutDialogueOrCrossProfileLeakage() {
        val file = BenchmarkStore.path(folder.root, "one.db")
        val store = BenchmarkStore(file)
        val round = scoreRound("a", pairs, votes)
        store.save(round)
        store.save(round)
        assertEquals(listOf(round), BenchmarkStore(file).history().rounds)
        assertFalse(file.readText().contains("转身"))
        assertEquals(BenchmarkHistory(), BenchmarkStore(BenchmarkStore.path(folder.root, "two.db")).history())
        store.clear()
        assertEquals(BenchmarkHistory(), store.history())
    }

    private fun duel(id: String, a: BenchmarkModel, b: BenchmarkModel, outcomes: List<Int>) =
        BenchmarkRound(id, outcomes.flatMapIndexed { index, outcome ->
            listOf(
                BenchmarkScore(a, 15 + index, listOf(72), outcome),
                BenchmarkScore(b, 15 + index, listOf(68), 100 - outcome)
            )
        })

    @Test fun eloSettlesOncePerRoundWithNoSideOrSceneOrderBias() {
        val sweep = scoreRound("sweep", pairs, votes)
        val ratings = ranksFromRounds(listOf(sweep), null, BenchmarkMetric.Blind)
        assertEquals(listOf(1516.0, 1484.0), ratings.map { it.value })
        val swapped = sweep.copy(scores = sweep.scores.reversed())
        assertEquals(ratings, ranksFromRounds(listOf(swapped), null, BenchmarkMetric.Blind))
        val split = duel("split", first, second, listOf(100, 100, 100, 0, 0, 0))
        assertTrue(ranksFromRounds(listOf(split), null, BenchmarkMetric.Blind).all { it.value == 1500.0 })
        assertEquals(first, ranksFromRounds(listOf(split), 15, BenchmarkMetric.Blind).first().model)
        assertEquals(second, ranksFromRounds(listOf(split), 20, BenchmarkMetric.Blind).first().model)
        assertEquals(1516.0, ranksFromRounds(listOf(split), 20, BenchmarkMetric.Blind).first().value, 0.001)
    }

    @Test fun strongerOpponentAwardsMoreAndDrawsMoveRatingsTowardEachOther() {
        val third = BenchmarkModel("three", "demo-three", "model-three")
        val warmup = duel("warmup", first, second, List(6) { 100 })
        fun play(opponent: BenchmarkModel, points: Int): BenchmarkRank {
            val latest = duel("latest", third, opponent, List(6) { points })
            val history = listOf(latest, warmup)
            val result = ranksFromRounds(history, null, BenchmarkMetric.Blind, latestOnly = true)
            assertEquals(2, result.size)
            assertEquals(0.0, result.sumOf { it.eloChange!! }, 0.00001)
            val board = ranksFromRounds(history, null, BenchmarkMetric.Blind)
            assertEquals(4500.0, board.sumOf { it.value }, 0.00001)
            val entry = result.single { it.model == third }
            assertEquals(board.single { it.model == third }.value, entry.value, 0.00001)
            return entry
        }
        assertTrue(play(first, 100).value > 1516)
        assertTrue(play(second, 100).value < 1516)
        assertTrue(play(first, 50).value > 1500)
        assertTrue(play(second, 50).value < 1500)
        assertTrue(play(first, 0).value > play(second, 0).value)
    }

    @Test fun replayFromStorePreservesRatingAcrossRenamesAndIsolatesChangedModels() {
        val store = BenchmarkStore(BenchmarkStore.path(folder.root, "demo.db"))
        val renamed = first.copy(name = "other-label")
        val win = duel("a", first, second, List(6) { 100 })
        val draw = duel("b", renamed, second, List(6) { 50 })
        store.save(win)
        store.save(draw)
        store.save(draw)
        val ranks = benchmarkRanks(store.history(), null, BenchmarkMetric.Blind, latestOnly = true)
        val leader = ranks.first()
        assertEquals(renamed, leader.model)
        assertEquals(6, leader.ties)
        assertTrue(leader.eloChange!! < 0)
        assertEquals(1516.0, leader.value - leader.eloChange, 0.00001)
        val replacement = first.copy(model = "other-model")
        store.save(duel("c", replacement, second, List(6) { 50 }))
        val updated = benchmarkRanks(store.history(), null, BenchmarkMetric.Blind, latestOnly = true)
        val newModel = updated.single { it.model == replacement }
        assertEquals(1500.0, newModel.value - newModel.eloChange!!, 0.00001)
        store.clear()
        assertTrue(benchmarkRanks(store.history(), null, BenchmarkMetric.Blind).isEmpty())
    }

    @Test fun cumulativeEloSurvivesHistoryTrimRestartAndReturnFromInactivity() {
        val file = BenchmarkStore.path(folder.root, "demo.db")
        val store = BenchmarkStore(file)
        val early = store.save(duel("early", first, second, listOf(100, 50, 100)))
        val third = BenchmarkModel("three", "demo-three", "model-three")
        val fourth = BenchmarkModel("four", "demo-four", "model-four")
        repeat(100) { i -> store.save(duel("other-$i", third, fourth, listOf(100, 50))) }
        val reloaded = BenchmarkStore(file).history()
        assertEquals(100, reloaded.rounds.size)
        assertEquals("other-99", reloaded.rounds.first().id)
        assertFalse(reloaded.rounds.any { it.id == "early" })
        assertFalse(file.readText().contains("\"early\""))
        for (sceneId in listOf(null, 15, 16, 17)) {
            for (metric in listOf(BenchmarkMetric.Blind, BenchmarkMetric.Overall)) {
                val before = benchmarkRanks(early, sceneId, metric)
                val after = benchmarkRanks(reloaded, sceneId, metric).filter { it.model in listOf(first, second) }
                assertEquals(before, after)
            }
        }
        assertTrue(benchmarkRanks(reloaded, 17, BenchmarkMetric.Rules).isEmpty())
        val returning = BenchmarkStore(file).save(duel("return", first, second, listOf(50, 50, 50)))
        val result = benchmarkRanks(returning, null, BenchmarkMetric.Blind, latestOnly = true)
        assertEquals(2, result.size)
        val leader = result.single { it.model == first }
        assertEquals(3, leader.ties)
        assertTrue(leader.eloChange!! < 0.0)
        assertEquals(benchmarkRanks(early, null, BenchmarkMetric.Blind).first().value,
            leader.value - leader.eloChange, 0.000001)
        val cumulative = benchmarkRanks(returning, null, BenchmarkMetric.Blind).single { it.model == first }
        assertEquals(6, cumulative.count)
        assertEquals(2, cumulative.wins)
        assertEquals(4, cumulative.ties)
        assertEquals(leader.value, cumulative.value, 0.000001)
    }

    @Test fun repeatedWinsMatchUnboundedCalculationAndAutoRoundsCannotEraseElo() {
        val store = BenchmarkStore(BenchmarkStore.path(folder.root, "demo.db"))
        var expected = 1500.0
        repeat(135) { i ->
            store.save(duel("rated-$i", first, second, List(6) { 100 }))
            val chance = 1.0 / (1.0 + Math.pow(10.0, (3000.0 - 2 * expected) / 400))
            expected += 32 * (1.0 - chance)
        }
        val snapshot = store.history()
        assertEquals(100, snapshot.rounds.size)
        assertEquals(14, snapshot.standings.size)
        val ranks = benchmarkRanks(snapshot, null, BenchmarkMetric.Blind)
        assertEquals(expected, ranks.first().value, 0.000001)
        assertEquals(810, ranks.first().wins)
        assertEquals(135, benchmarkRanks(snapshot, 16, BenchmarkMetric.Blind).first().wins)
        val automatic = scoreRound("auto", pairs.take(3), null)
        repeat(100) { i -> store.save(automatic.copy(id = "auto-$i")) }
        val after = store.history()
        assertEquals(snapshot.standings, after.standings)
        assertEquals(ranks, benchmarkRanks(after, null, BenchmarkMetric.Blind))
        assertEquals(300, benchmarkRanks(after, null, BenchmarkMetric.Rules).first().count)
        assertTrue(benchmarkRanks(after, null, BenchmarkMetric.Blind, latestOnly = true).isEmpty())
        store.clear()
        assertEquals(BenchmarkHistory(), store.history())
        val restarted = store.save(duel("after-clear", first, second, listOf(50)))
        assertTrue(benchmarkRanks(restarted, null, BenchmarkMetric.Blind).all { it.value == 1500.0 })
    }

    @Test fun migratesNewestFirstArrayOnceAndRetainsEarlierEditions() {
        val file = BenchmarkStore.path(folder.root, "old.db")
        val short = duel("short", first, second, listOf(0)).let { round ->
            round.copy(scores = round.scores.map { it.copy(scene = 4) })
        }
        val win = duel("win", first, second, listOf(100))
        val draw = duel("tie", first, second, listOf(50))
        file.writeText(com.google.gson.Gson().toJson(listOf(draw, win, short)))
        val history = BenchmarkStore(file).history()
        val leader = benchmarkRanks(history, null, BenchmarkMetric.Blind).first()
        assertTrue(leader.value in 1514.0..1515.99)
        assertEquals(2, leader.count)
        assertEquals(listOf(draw, win, short), history.rounds)
        assertEquals(history, BenchmarkStore(file).history())
        assertEquals(history, BenchmarkStore(file).save(draw))
        val previous = benchmarkRanks(history, 4, BenchmarkMetric.Blind, edition = BenchmarkEdition.SHORT)
        assertEquals(second, previous.first().model)
        assertEquals(1516.0, previous.first().value, 0.000001)
        val later = (1..100).fold(history) { board, n -> board.append(win.copy(id = "later-$n")) }
        assertFalse(later.rounds.any { it.edition == BenchmarkEdition.SHORT })
        assertEquals(previous, benchmarkRanks(later, 4, BenchmarkMetric.Blind, edition = BenchmarkEdition.SHORT))
    }

    @Test fun unpairedAndInvalidPreferencesDoNotCreateElo() {
        val valid = duel("demo", first, second, listOf(100))
        val left = valid.scores.first()
        val right = valid.scores.last()
        for (broken in listOf(listOf(left), listOf(left, right.copy(preference = 100)),
            listOf(left, right.copy(model = first)), listOf(left.copy(preference = 80), right.copy(preference = 20)))) {
            val malformed = listOf(valid.copy(scores = broken))
            assertTrue(ranksFromRounds(malformed, null, BenchmarkMetric.Blind).isEmpty())
            assertTrue(ranksFromRounds(malformed, null, BenchmarkMetric.Overall).isEmpty())
        }
    }
}
