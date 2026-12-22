package app.lianxu.independent

import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 阅读方式的参数校验、整理步指令解析，以及按预算把原文读出来。 */
class ResearchReadingTest {
    private val long = buildString {
        append("开放公告：周六晚上营业到二十一点。\n\n")
        append("检票安排：周六晚上停止检票的时间是二十点三十分。\n\n")
        append("摄影规定：馆内可以拍照，不能使用三脚架。\n\n")
        repeat(90) { append("补充说明 ").append(it).append("：馆内请保持安静，二楼旧书区照常开放。\n\n") }
        append("最后一页写着：到达闭馆时间会清场。")
    }
    private val material: ResearchMaterial
    private val second: ResearchMaterial

    init {
        ResearchDepot.clock = { 1_700_000_000_000L }
        ResearchDepot.purge()
        val mine = ResearchDepot.register(
            "lianxu.db", "star", "search", 42L, 1L, "周六晚上能入场吗",
            listOf(ResearchEvidence("公告", "https://example.invalid/a", "网页正文：公告", body = long, layer = "网页正文")),
        )
        val other = ResearchDepot.register(
            "lianxu.db", "star", "search", 43L, 1L, "周六能带相机吗",
            listOf(ResearchEvidence("摄影", "https://example.invalid/b", "网页正文：摄影规定", body = "摄影规定：可以拍照，不能使用三脚架。", layer = "网页正文")),
        )
        material = mine.single()
        second = other.single()
    }

    @Before fun setUp() {
        ResearchDepot.clock = { 1_700_000_000_000L }
    }

    @After fun tearDown() {
        ResearchDepot.purge()
        ResearchDepot.clock = { System.currentTimeMillis() }
    }

    private fun args(vararg pairs: Pair<String, Any>) = JSONObject().apply { pairs.forEach { put(it.first, it.second) } }

    @Test fun middleHitsKeepTheDateAndScopeWithinTheirOwnArticleBudget() {
        val header = "2017年10月16日　活动期间临时开放通知"
        val target = "停止入馆安排仅对当日有效"
        val raw = header + "\n\n" + "场馆沿革。".repeat(900) + "\n\n" + target + "\n\n" + "结束".repeat(300)
        val prior = material.copy(article=ResearchArticle("旧通知",material.url,raw))
        for (mode in listOf(ResearchReadMode.AUTO,ResearchReadMode.LOCATE)) {
            val block = ResearchReading.render(listOf(prior), ResearchReadPlan(mode), 900, listOf("停止入馆"))
            assertTrue(header in block.text)
            assertTrue(target in block.text)
            assertTrue(block.text.length < 1000)
        }
        val later = ResearchReading.render(listOf(prior),ResearchReadPlan(ResearchReadMode.PAGE,"M1",2),900)
        assertFalse(header in later.text)
    }

    @Test fun toolArgumentsOnlyAcceptKnownKeysWithinRange() {
        assertEquals(ResearchReadPlan.EMPTY, ResearchReading.of(args("source" to "search", "question" to "书店")))
        val page = requireNotNull(ResearchReading.of(args("source" to "search", "question" to "书店", "mode" to "page", "material" to "M2", "page" to 3)))
        assertEquals(ResearchReadMode.PAGE, page.mode)
        assertEquals("M2", page.material)
        assertEquals(2, page.page)
        val locate = requireNotNull(ResearchReading.of(args("question" to "书店", "mode" to "locate", "keywords" to "拍照 三脚架")))
        assertEquals(listOf("拍照", "三脚架"), locate.keywords)
        assertTrue(locate.local)

        // 角色要一份真正的新查询：布尔由程序校验，和别的读法一起传下去。
        val fresh = requireNotNull(ResearchReading.of(args("source" to "search", "question" to "海边退潮时间表", "fresh" to true)))
        assertTrue(fresh.fresh)
        assertEquals(ResearchReadMode.AUTO, fresh.mode)
        assertEquals(ResearchReadPlan(ResearchReadMode.AUTO, fresh = true), fresh)
        assertNull(ResearchReading.of(args("question" to "书店", "fresh" to "true")))
        assertNull(ResearchReading.of(args("question" to "书店", "fresh" to 1)))

        // 未知键、坏读法、坏页码、坏材料编号、关键词超限、翻页没给页码，一律不合法。
        assertNull(ResearchReading.of(args("question" to "书店", "extra" to 1)))
        assertNull(ResearchReading.of(args("question" to "书店", "mode" to "browse")))
        assertNull(ResearchReading.of(args("question" to "书店", "mode" to "page")))
        assertNull(ResearchReading.of(args("question" to "书店", "mode" to "page", "page" to 0)))
        assertNull(ResearchReading.of(args("question" to "书店", "mode" to "page", "page" to 501)))
        assertNull(ResearchReading.of(args("question" to "书店", "mode" to "page", "page" to 1, "material" to "X1")))
        assertNull(ResearchReading.of(args("question" to "书店", "mode" to "locate")))
        assertNull(ResearchReading.of(args("question" to "书店", "mode" to "locate", "keywords" to JSONArray(listOf("一", "二", "三", "四", "五", "六", "七")))))
        assertNull(ResearchReading.of(args("question" to "书店", "mode" to "locate", "keywords" to "长".repeat(41))))
    }

    @Test fun reviewDirectivesCoverPagingAndLocating() {
        val page = requireNotNull(ResearchReading.directive("先翻回去看看\n翻页：M2 2"))
        assertEquals(ResearchReadMode.PAGE, page.mode)
        assertEquals("M2", page.material)
        assertEquals(1, page.page)
        val locate = requireNotNull(ResearchReading.directive("定位：拍照 闪光灯"))
        assertEquals(ResearchReadMode.LOCATE, locate.mode)
        assertEquals(listOf("拍照", "闪光灯"), locate.keywords)
        assertNull(ResearchReading.directive("没有指令的一行"))
        assertNull(ResearchReading.directive("翻页：0"))
        assertNull(ResearchReading.directive("定位："))
    }

    @Test fun originalReadFitsWholeArticleWhenTheBudgetAllowsIt() {
        val block = ResearchReading.render(listOf(second), ResearchReadPlan(ResearchReadMode.ORIGINAL), 4000, emptyList())
        assertFalse(block.isEmpty)
        assertTrue(block.text.contains("不能使用三脚架"))
        assertEquals(0, block.pagesLeft)
        assertEquals("M2", block.used.single().id)
        assertTrue(block.text.contains("https://example.invalid/b"))
    }

    @Test fun longArticleWithinBudgetKeepsTheLateDetailsAndSaysHowManyPagesAreLeft() {
        val block = ResearchReading.render(listOf(material), ResearchReadPlan(ResearchReadMode.ORIGINAL), 900, listOf("停止检票"))
        assertTrue(block.text.contains("二十点三十分"))
        assertTrue("pagesLeft=${block.pagesLeft}", block.pagesLeft > 0)
        assertTrue(block.text.length <= 900 + 400)
    }

    @Test fun pagingWalksToTheLastPageAndStopsSayingThereIsMore() {
        val first = ResearchReading.render(listOf(material), ResearchReadPlan(ResearchReadMode.PAGE, "M1", 0), 900)
        assertTrue(first.text.contains("第 1/"))
        assertTrue(first.pagesLeft > 0)
        val lastIndex = material.pageCount - 1
        val last = ResearchReading.render(listOf(material), ResearchReadPlan(ResearchReadMode.PAGE, "M1", lastIndex), 900)
        assertTrue(last.text.contains("已经到最后一页"))
        assertTrue(last.text.contains("清场"))
        assertEquals(0, last.pagesLeft)
        // 页码越界时退回最后一页，仍然读得到东西。
        val beyond = ResearchReading.render(listOf(material), ResearchReadPlan(ResearchReadMode.PAGE, "M1", 99), 900)
        assertFalse(beyond.isEmpty)
    }

    @Test fun locatingWithoutAHitStillHandsBackReadableText() {
        val hit = ResearchReading.render(listOf(material, second), ResearchReadPlan(ResearchReadMode.LOCATE, null, 0, listOf("三脚架")), 2000)
        assertTrue(hit.matched)
        assertTrue(hit.text.contains("三脚架"))
        val miss = ResearchReading.render(listOf(second), ResearchReadPlan(ResearchReadMode.LOCATE, null, 0, listOf("无人机")), 2000)
        assertFalse(miss.isEmpty)
        assertFalse(miss.matched)
        assertTrue(miss.text.contains("摄影规定"))
    }

    @Test fun emptyMaterialsOrZeroBudgetProduceNothingInsteadOfFailing() {
        assertTrue(ResearchReading.render(emptyList(), ResearchReadPlan.EMPTY, 1000).isEmpty)
        assertTrue(ResearchReading.render(listOf(second), ResearchReadPlan.EMPTY, 0).isEmpty)
    }

    @Test fun budgetInTokensBecomesReadableCharacters() {
        assertEquals(0, ResearchReading.charsFor(0))
        assertEquals(600, ResearchReading.charsFor(900))
        assertTrue(ResearchReading.charsFor(7000) < 7000)
    }

    @Test fun materialOnlyReadWhenExplicitlyChosen() {
        val block = ResearchReading.render(
            listOf(material, second), ResearchReadPlan(ResearchReadMode.ORIGINAL, "M2"), 4000, emptyList(),
        )
        assertEquals("M2", block.used.single().id)
        assertFalse(block.text.contains("停止检票"))
    }

    @Test fun reuseKeepsTheFollowUpInsideTheSameTopic() {
        assertNotNull(ResearchDepot.find("lianxu.db", "star", "M1"))
    }

    @Test fun pageWithoutMaterialFollowsTheOnlyMaterialInsteadOfSnappingBack() {
        // 工具参数只给 mode=page、page=2，没点材料：资料夹里只有一篇时，页码属于这一篇。
        val asked = requireNotNull(ResearchReading.of(args("question" to "书店", "mode" to "page", "page" to 2)))
        assertNull(asked.material)
        val only = ResearchReading.render(listOf(material), asked, 900)
        assertFalse(only.isEmpty)
        assertTrue("text=${only.text.take(80)}", only.text.contains("第 2/${material.pageCount} 页"))
        assertEquals(material.pageCount - 2, only.pagesLeft)
        assertFalse(only.text.contains("第 1/${material.pageCount} 页"))
        // 单篇可确定时，点不点材料读到的是同一页，翻页不会被重置回首页。
        val named = ResearchReading.render(listOf(material), ResearchReadPlan(ResearchReadMode.PAGE, "M1", 1), 900)
        assertEquals(named.text, only.text)
        assertEquals(named.pagesLeft, only.pagesLeft)
    }

    @Test fun directivePagingKeepsTheRequestedPageEvenWhenTheWindowIsTight() {
        // 整理步写「翻页：2」时没有材料编号；只有一篇时照样翻到第二页，窗口不够也先交代是第几页。
        val page = requireNotNull(ResearchReading.directive("翻页：2"))
        assertNull(page.material)
        assertEquals(1, page.page)
        for (budget in listOf(900, 600)) {
            val block = ResearchReading.render(listOf(material), page, budget)
            assertFalse("budget=$budget", block.isEmpty)
            assertTrue("budget=$budget text=${block.text.take(80)}", block.text.contains("第 2/${material.pageCount} 页"))
            assertEquals("budget=$budget", material.pageCount - 2, block.pagesLeft)
        }
    }

    @Test fun ambiguousMultiMaterialPagingKeepsTheExistingFirstPageSemantics() {
        // 两篇以上又没点材料时，「第 2 页」指哪一篇不确定，仍按原来的第一页各给一页。
        val page = requireNotNull(ResearchReading.directive("翻页：2"))
        val block = ResearchReading.render(listOf(material, second), page, 2000)
        assertTrue(block.text.contains("第 1/${material.pageCount} 页"))
        assertTrue(block.text.contains("第 1/${second.pageCount} 页"))
        assertFalse(block.text.contains("第 2/${material.pageCount} 页"))
        assertTrue(block.pagesLeft > 0)
    }

    @Test fun pageBeyondTheEndFallsBackToTheLastPageWithoutMaterialToo() {
        // 没点材料时越界也退回最后一页，和点了材料的分支是同一套语义。
        val beyond = ResearchReading.render(listOf(material), ResearchReadPlan(ResearchReadMode.PAGE, null, 99), 900)
        assertFalse(beyond.isEmpty)
        assertTrue(beyond.text.contains("第 ${material.pageCount}/${material.pageCount} 页"))
        assertTrue(beyond.text.contains("已经到最后一页"))
        assertEquals(0, beyond.pagesLeft)
        val named = ResearchReading.render(listOf(material), ResearchReadPlan(ResearchReadMode.PAGE, "M1", 99), 900)
        assertEquals(named.text, beyond.text)
    }
}
