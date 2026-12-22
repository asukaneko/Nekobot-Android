package app.lianxu.independent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResearchProgressTest {

    private fun action(stage: ResearchStage, detail: String = "", count: Int = 0, source: String = "") =
        ResearchAction(stage, detail, count, 1L, source)

    @Test fun onlyFinishedWorkCounts() {
        var progress = ResearchProgress()
        // 检索还没回来时不算一次检索，正在读第三篇时已读仍是两篇。
        progress = progress.start(action(ResearchStage.SEARCH, "河边书店"))
        assertEquals(0, progress.searches)
        progress = progress.finish(count = 5)
        assertEquals(1, progress.searches)
        assertEquals(5, progress.candidates)
        assertNull(progress.running)
        progress = progress.start(action(ResearchStage.READ))
        progress = progress.finish(detail = "公告一", count = 1)
        progress = progress.start(action(ResearchStage.READ))
        progress = progress.finish(detail = "公告二", count = 2)
        assertEquals(2, progress.pages)
        progress = progress.start(action(ResearchStage.READ))
        assertEquals(2, progress.pages)
        assertEquals("正在读第 3 篇原文", progress.headline())
    }

    @Test fun droppedWorkIsNotCounted() {
        var progress = ResearchProgress().start(action(ResearchStage.READ))
        progress = progress.abandon()
        assertEquals(0, progress.pages)
        assertTrue(progress.actions.isEmpty())
        assertNull(progress.running)
    }

    @Test fun capsFollowTheApprovedBudget() {
        val searches = ResearchProgress(
            listOf(action(ResearchStage.SEARCH, "一"), action(ResearchStage.RESCUE, "二"), action(ResearchStage.SEARCH, "三"))
        )
        assertFalse(searches.canSearch)
        assertEquals(3, searches.searches)
        val pages = ResearchProgress(List(5) { action(ResearchStage.READ, "第$it 篇") })
        assertEquals(5, pages.pages)
        assertFalse(pages.canRead)
        assertTrue(ResearchProgress(pages.actions.take(4)).canRead)
    }

    @Test fun attemptsAreCountedApartFromSuccesses() {
        // 打不开的页只占尝试，不加已读；五次尝试用完就不再发第六次。
        var progress = ResearchProgress()
        repeat(5) { progress = progress.attempted() }
        assertEquals(0, progress.pages)
        assertEquals(5, progress.tries)
        assertFalse(progress.canRead)
        val twoOfFive = ResearchProgress(
            listOf(action(ResearchStage.READ, "公告一", 1), action(ResearchStage.READ, "公告二", 2)),
            tries = 5,
        )
        assertEquals(2, twoOfFive.pages)
        assertFalse(twoOfFive.canRead)
        assertEquals("检索 0 次 · 已读 2 篇", twoOfFive.tally())
    }

    @Test fun aFailedSearchConsumesBudgetWithoutInflatingHistory() {
        val first = ResearchProgress().start(action(ResearchStage.SEARCH)).finish()
        val failed = first.start(action(ResearchStage.RESCUE)).abandon()
        val resumed = ResearchProgress.decode(failed.encode())
        assertEquals(1, resumed.searches)
        assertEquals(1, resumed.remainingSearches)
        val last = resumed.start(action(ResearchStage.RESCUE)).finish()
        assertFalse(last.canSearch)
        assertEquals(2, last.searches)
        val legacy = ResearchProgress(actions = last.actions)
        assertEquals(1, legacy.remainingSearches)
        assertFalse(legacy.start(action(ResearchStage.RESCUE)).abandon().canSearch)
    }

    @Test fun candidatesComeFromTheLatestSearch() {
        val progress = ResearchProgress(
            listOf(
                action(ResearchStage.SEARCH, "河边书店", 5),
                action(ResearchStage.READ, "公告一", 1),
                action(ResearchStage.RESCUE, "河边书店 周五", 2),
            )
        )
        assertEquals(2, progress.candidates)
        assertEquals(2, progress.searches)
        assertEquals(1, progress.pages)
    }

    @Test fun headlineNamesTheConcreteAction() {
        assertEquals("正在查资料…", ResearchProgress().headline())
        assertEquals("正在检索「河边书店」", ResearchProgress().start(action(ResearchStage.SEARCH, "河边书店")).headline())
        assertEquals("正在补搜「周五几点关门」", ResearchProgress().start(action(ResearchStage.RESCUE, "周五几点关门")).headline())
        assertEquals("正在翻看刚才查到的资料", ResearchProgress().start(action(ResearchStage.REUSE)).headline())
        assertEquals("正在整理回复", ResearchProgress().start(action(ResearchStage.REVIEW)).headline())
        assertEquals("正在读第 1 篇原文", ResearchProgress().start(action(ResearchStage.READ)).headline())
        // 已经知道是哪一篇时，标题直接写书名。
        assertEquals("正在读《周六夜场公告》", ResearchProgress().start(action(ResearchStage.READ, "周六夜场公告", 3)).headline())
        assertEquals("正在读《周六夜场公告》", ResearchProgress().start(action(ResearchStage.READ, "周六夜场公告", 3)).headline(prefix = false))
    }

    @Test fun subtitleAndTallyStayShortAndTruthful() {
        val progress = ResearchProgress(
            listOf(action(ResearchStage.SEARCH, "河边书店", 5), action(ResearchStage.READ, "公告一", 1)),
            running = action(ResearchStage.READ),
        )
        assertEquals("已读 1 篇", progress.subtitle())
        assertEquals("检索 1 次 · 已读 1 篇", progress.tally())
        val reading = ResearchProgress(
            emptyList(), running = action(ResearchStage.READ, "周六夜场公告", 3, "a.example"),
        )
        // 小字写的是真实站点和读的是第几篇，与底部统计对得上。
        assertEquals("a.example · 第 1 篇原文", reading.subtitle())
        assertEquals("检索 0 次 · 已读 0 篇", reading.tally())
    }

    @Test fun recordsKeepOrderResultsAndSources() {
        val progress = ResearchProgress(
            listOf(
                action(ResearchStage.SEARCH, "河边书店", 5),
                action(ResearchStage.REVIEW, "", 5),
                action(ResearchStage.READ, "河边书店公告", 1, "a.example"),
                action(ResearchStage.RESCUE, "河边书店 周五", 3),
                action(ResearchStage.READ, "社区公告栏", 2, "b.example"),
            )
        )
        assertEquals(
            listOf(
                "河边书店 · 5 条结果",
                "河边书店公告 · a.example",
                "补搜 河边书店 周五 · 3 条结果",
                "社区公告栏 · b.example",
            ),
            progress.records(),
        )
        // 整理回复不是一次外部动作，不占历史行，也不拿候选条数冒充读过几篇。
        assertTrue(progress.history().none { it.stage == ResearchStage.REVIEW })
        assertEquals(4, progress.history().size)
        assertEquals("5 条结果", progress.history().first().meta)
    }

    @Test fun encodedProgressSurvivesAndGarbageFallsBack() {
        val progress = ResearchProgress(
            listOf(action(ResearchStage.SEARCH, "河边书店", 5), action(ResearchStage.READ, "公告一", 1, "a.example")),
            running = action(ResearchStage.REVIEW),
            tries = 4,
        )
        val restored = ResearchProgress.decode(progress.encode())
        assertEquals(progress.actions, restored.actions)
        assertEquals(ResearchStage.REVIEW, restored.running?.stage)
        assertEquals(4, restored.tries)
        assertEquals(ResearchProgress(), ResearchProgress.decode("不是 JSON"))
        assertEquals(ResearchProgress(), ResearchProgress.decode("{}"))
    }

    @Test fun oldRecordsWithoutTriesStillRead() {
        // 上一版只写了四个字段、也没有尝试次数：按当时读成的篇数还原，界面照旧能用。
        val legacy = """{"a":[["SEARCH","河边书店",5,1],["REVIEW","",5,2],["READ","公告",1,3]],"r":null}"""
        val restored = ResearchProgress.decode(legacy)
        assertEquals(3, restored.actions.size)
        assertEquals(1, restored.pages)
        assertEquals(1, restored.tries)
        assertEquals("公告", restored.history().last().text)
        assertTrue(restored.canRead)
    }

    @Test fun halfBookTitleNeverReachesTheScreen() {
        // 检索词被截断时不会留下半截书名号，落单的》也不单独出现。
        assertEquals("追光展", researchTitle("追光展《周六夜场公告"))
        assertEquals("《追光》展览介绍", researchTitle("《追光》展览介绍"))
        assertEquals("公告", researchTitle("公告》"))
        assertEquals("这个问题", researchTitle("《"))
        assertEquals("这个问题", researchTitle("   "))
        val rescued = ResearchProgress().start(action(ResearchStage.RESCUE, "追光展《周六夜场"))
        assertEquals("正在补搜「追光展」", rescued.headline())
    }

    @Test fun digestKeepsSearchTermsReadable() {
        assertEquals("河边书店 周五几点关门", researchDigest("河边书店\n周五几点关门  "))
        assertEquals(6, researchDigest("一二三四五六七八九十", 6).length)
        assertEquals("这个问题", researchDigest("   "))
    }

    @Test fun wordingStaysPositive() {
        val progress = ResearchProgress(
            listOf(action(ResearchStage.SEARCH, "书店", 5), action(ResearchStage.READ, "公告", 1)),
            running = action(ResearchStage.REVIEW),
        )
        val text = listOf(progress.headline(), progress.subtitle(), progress.tally()) + progress.records()
        assertTrue(text.all { line -> listOf("不要", "别像", "不需", "不能").none { it in line } })
    }

    @Test fun budgetKeepsOtherToolsAtFourSteps() {
        assertEquals(14, ResearchTasks.budgetOf("search"))
        assertEquals(4, ResearchTasks.budgetOf("read"))
        assertEquals(4, ResearchTasks.budgetOf("browser"))
        assertEquals(4, ResearchTasks.budgetOf("bilibili.bilibili_get_video_info"))
        assertEquals(14, ResearchTasks.budgetOf("read", inline = true))
        assertEquals(14, ResearchTasks.budgetOf("browser", inline = true))
    }

    @Test fun retryableUsesTheBackendBudget() {
        val base = ResearchTask(
            "id", "reader", "turn", 1L, 1L, 1, "search", "问", "stamp", "failed", 4, false, "[]", "没查成", 0L, 1L,
        )
        // 搜资料的后端用完之后就不再给重试；读单页的后端到第四步就停。
        assertTrue(researchRetryable(base, false))
        assertTrue(researchRetryable(base.copy(steps = 13), false))
        assertFalse(researchRetryable(base.copy(steps = 14), false))
        assertFalse(researchRetryable(base.copy(backend = "read", steps = 4), false))
        assertFalse(researchRetryable(base.copy(steps = 0), newerAttempt = true))
        assertTrue(researchRetryable(base.copy(backend = "read", steps = 13, inline = true), false))
        assertFalse(researchRetryable(base.copy(backend = "read", steps = 14, inline = true), false))
    }
}
