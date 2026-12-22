package app.lianxu.independent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 这轮查询记录：角色自己挑话题时带出来的是它真正的检索词，网页里写的故障不算这里的状态，
 * 新查和复用各说一句、都不重复；上下文很紧时也保住这次的实际状态与一条真实摘录。
 */
class ResearchQueryFactsTest {

    private fun compact(block: String, budget: Int): String {
        val method = ResearchReply::class.java.getDeclaredMethod(
            "compactBlock", String::class.java, Int::class.javaPrimitiveType,
        )
        method.isAccessible = true
        return method.invoke(ResearchReply, block, budget) as String
    }

    private fun summary(title: String, excerpt: String, url: String = "https://books.example/notice") =
        ResearchEvidence(title, url, "搜索结果：$excerpt", layer = "搜索结果")

    @Test fun characterChosenTopicsCarryTheirOwnRealQueryTerms() {
        val tide = ResearchQueryFacts(
            queries = listOf("海边退潮时间表"), fresh = true, read = listOf("今日潮汐表"),
            spoken = "你自己找点东西跟我聊吧",
        )
        val book = ResearchQueryFacts(
            queries = listOf("青桐书屋 周末营业时间"), fresh = true,
            summaryOnly = listOf("青桐书屋周末公告"), spoken = "你也随便看看网上的事",
        )
        val first = ResearchReply.pointsBlock(listOf("周六五点半退潮"), ResearchReply.snippetsBlock(
            listOf(summary("今日潮汐表", "退潮时间是十七点三十分。", "https://tide.example/today")),
        ), tide)
        val second = ResearchReply.pointsBlock(listOf("周六营业到二十一点"), ResearchReply.snippetsBlock(
            listOf(summary("青桐书屋周末公告", "周六早十点到晚九点。")),
        ), book)
        // 每个角色自己挑的话题各带自己的真实检索词，不串台。
        assertTrue(first, "海边退潮时间表" in first)
        assertFalse(first, "青桐书屋" in first)
        assertTrue(second, "青桐书屋 周末营业时间" in second)
        assertFalse(second, "海边退潮时间表" in second)
        assertTrue(ResearchReply.QUERY in first)
        assertTrue(ResearchReply.QUERY in second)
        // 查询记录整块只有一份。
        assertEquals(1, first.split(ResearchReply.QUERY).size - 1)
        assertEquals(1, first.split(ResearchReply.QUERY_NOTE).size - 1)
    }

    /** 真实返回里就有讲「搜索出问题」的文章：它只是被检索到的一篇，不成为本机这轮的状态。 */
    @Test fun faultArticlesStayInTheSummarySectionNotInThisRunsState() {
        val facts = ResearchQueryFacts(
            queries = listOf("深海鱼为什么发光"), fresh = true,
            summaryOnly = listOf("联网搜索失败怎么排查"), spoken = "你自己找点有意思的说说",
        )
        val block = ResearchReply.pointsBlock(
            listOf("深海鱼靠发光诱捕猎物"),
            ResearchReply.snippetsBlock(
                listOf(summary("联网搜索失败怎么排查", "先看网络，再看服务状态。", "https://search.example/p1")),
            ),
            facts,
        )
        val state = facts.lines().joinToString("\n")
        // 状态行只说这轮真正做过的事：检索词就是角色自己挑的那个话题。
        assertTrue(state, "这轮真的新搜过，检索词：深海鱼为什么发光" in state)
        for (wrong in listOf("不能用了", "没有联网", "搜索有故障", "连不上")) {
            assertFalse("$wrong 不该被当成这轮的状态：$state", wrong in state)
        }
        // 那篇故障文章排在摘要那一行里，仍然看得见、也仍属于网页本身。
        val summaryAt = block.indexOf("这轮先看了检索摘要")
        assertTrue(block, summaryAt >= 0)
        assertTrue(block, block.indexOf("联网搜索失败怎么排查") > summaryAt)
    }

    @Test fun freshAndReusedStatesAreDistinctAndEachAppearsOnce() {
        val fresh = ResearchQueryFacts(queries = listOf("夜场开放时间"), fresh = true, read = listOf("夜场公告"))
        val reused = ResearchQueryFacts(reused = listOf("河边书店公告"), read = listOf("河边书店公告"))
        // 真新查的那一轮只说新查，复用那一轮只说复用：两边的状态词各自只有一份。
        assertEquals(
            listOf("这轮真的新搜过，检索词：夜场开放时间", "这轮读到了原文：《夜场公告》"),
            fresh.lines(),
        )
        assertEquals(
            listOf("这轮没有重新搜，用的是刚才留下的《河边书店公告》", "这轮读到了原文：《河边书店公告》"),
            reused.lines(),
        )
        assertEquals(1, fresh.lines().count { "新搜过" in it })
        assertEquals(0, fresh.lines().count { "没有重新搜" in it })
        assertEquals(1, reused.lines().count { "没有重新搜" in it })
        assertEquals(0, reused.lines().count { "新搜过" in it })
        // 每行只说一件事，不会重复叠同一句。
        assertEquals(fresh.lines().distinct(), fresh.lines())
        assertEquals(reused.lines().distinct(), reused.lines())
        // 检索词就是对方原话时不再重复念一遍，状态照样写清楚。
        val sameWords = ResearchQueryFacts(queries = listOf("周六晚上能入场吗"), fresh = true, spoken = "周六晚上能入场吗")
        assertEquals(listOf("这轮真的新搜过，检索词就是对方原话。"), sameWords.lines())
        // 检索词和原话不同时照原样写出来。
        val mixed = ResearchQueryFacts(queries = listOf("周六晚上能入场吗", "周六夜场入场规则"), fresh = true, spoken = "周六晚上能入场吗")
        assertEquals(listOf("这轮真的新搜过，检索词：周六夜场入场规则"), mixed.lines())
        // 中断后接着同一问继续是一种独立状态：说成恢复，不说成新查或复用。
        val resumed = ResearchQueryFacts(resumed = listOf("河边书店公告"))
        assertEquals(listOf("这轮接着上次中断的同一问继续，手上是已经拿到的《河边书店公告》"), resumed.lines())
        // 复用一份之后又补搜了：一句里说清两件事，不冒充「没有重新搜」。
        val both = ResearchQueryFacts(queries = listOf("另一家最晚入场"), fresh = true, reused = listOf("河边书店公告"))
        val line = both.lines().single()
        assertTrue(line, "接着刚才留下的《河边书店公告》" in line)
        assertTrue(line, "又新搜了：另一家最晚入场" in line)
        assertFalse(line, "没有重新搜" in line)
    }

    /** 这次查资料的真实结果压成一行，按真实结局措辞，不写操作指令。 */
    @Test fun statusLineIsOneShortRealOutcome() {
        assertEquals("", ResearchReply.statusLine(null))
        assertEquals("", ResearchReply.statusLine(ResearchQueryFacts()))
        val returned = ResearchReply.statusLine(
            ResearchQueryFacts(queries = listOf("退潮时间表"), fresh = true, read = listOf("今日潮汐表")),
        )
        assertEquals("这次查资料：网上有返回。", returned)
        // 直接打开网页取到的内容也按真实结局说，不冒充一次检索。
        assertEquals(
            "这次查资料：网上有返回。",
            ResearchReply.statusLine(ResearchQueryFacts(read = listOf("河边书店公告"))),
        )
        assertEquals(
            "这次查资料：网上没有返回结果。",
            ResearchReply.statusLine(ResearchQueryFacts(queries = listOf("夜场魔术巡演"), fresh = true, empty = true)),
        )
        assertEquals(
            "这次查资料：用的是刚才留下的资料。",
            ResearchReply.statusLine(ResearchQueryFacts(reused = listOf("河边书店公告"))),
        )
        assertEquals(
            "这次查资料：接着上次没查完的同一问继续。",
            ResearchReply.statusLine(ResearchQueryFacts(resumed = listOf("河边书店公告"))),
        )
        assertEquals(
            "这次查资料：没连上，网上没取到东西。",
            ResearchReply.statusLine(ResearchQueryFacts(queries = listOf("夜场魔术巡演")), offline = true),
        )
        for (line in listOf(returned, ResearchReply.statusLine(ResearchQueryFacts(empty = true, fresh = true)))) {
            assertEquals(line, 1, line.lines().size)
            for (negative in listOf("不要", "别像", "注意")) assertFalse(line, negative in line)
        }
    }

    /** 这一行状态跟着人设待在开头的指令区，材料与检索词仍在后面的背景区。 */
    @Test fun thisRunsStateRidesWithThePersonaUnderTheInstructionsArea() {
        val facts = ResearchQueryFacts(
            queries = listOf("海边退潮时间表"), fresh = true,
            summaryOnly = listOf("今日潮汐表"), spoken = "你自己找个话题说说",
        )
        val block = ResearchReply.withStepNote(
            ResearchReply.pointsBlock(listOf("周六十七点三十分退潮"), ResearchReply.snippetsBlock(
                listOf(summary("今日潮汐表", "周六十七点三十分退潮。", "https://tide.example/today")),
            ), facts),
        )
        val persona = "你是合成角色，说话像平时发微信。"
        val status = ResearchReply.statusLine(facts)
        val ready = TextChatRequest(
            listOf(WireMessage("system", persona), WireMessage("user", "你自己找个话题说说")),
            outputLimit = 2048,
        )
        val request = ResearchReply.fit(
            block, "你自己找个话题说说", emptyList(), emptyList(), 64_000, 2048,
            fallbackPersona = persona, status = status,
        ) { _, _ -> PromptBuild.Ready(ready, 60, false) }
        val first = request.messages.first()
        assertEquals("system", first.role)
        assertTrue(first.content, first.content.startsWith(persona))
        assertTrue(first.content, first.content.trimEnd().endsWith(status))
        val firstUser = request.messages.indexOfFirst { it.role == "user" }
        val blockAt = request.messages.indexOfFirst { ResearchReply.POINTS in it.content }
        // 材料区仍在最后一句对方的话之前，跟原来一样。
        assertTrue("blockAt=$blockAt firstUser=$firstUser", blockAt in 0 until firstUser)
        assertFalse(request.messages[blockAt].content, status in request.messages[blockAt].content)

        // 预算紧到只能截短时，这一行状态照样在，材料区先让位。
        val tight = ResearchReply.fit(
            block + "\n" + "补充说明".repeat(600), "你自己找个话题说说", emptyList(), emptyList(),
            4_096, 2_048, fallbackPersona = persona, status = status,
        ) { _, _ -> PromptBuild.Ready(ready, 60, false) }
        assertEquals("system", tight.messages.first().role)
        assertTrue(tight.messages.first().content, status in tight.messages.first().content)
    }

    /** 查好之后的引导不假设前面已经发过话，说不说、先说后说都交给角色。 */
    @Test fun postResearchGuidanceNeverAssumesAnEarlierLine() {
        val block = ResearchReply.pointsBlock(listOf("周六十七点三十分退潮"))
        assertFalse("查前的回应已经发过了" in block)
        assertTrue("这是查好之后要发的一条回复" in block)
        for (negative in listOf("不要", "别像", "不许")) assertFalse("$negative 不该出现在引导里", negative in block)
    }

    @Test fun emptyAndOfflineSectionsUseTheirOwnHeadingsAndRealTerms() {
        val empty = ResearchReply.emptyBlock(null, ResearchQueryFacts(queries = listOf("夜场魔术巡演"), fresh = true, empty = true))
        assertTrue(ResearchReply.EMPTY in empty)
        assertTrue(empty, "这轮检索没有返回任何结果" in empty)
        assertTrue(empty, "夜场魔术巡演" in empty)
        assertFalse(empty, ResearchReply.MISS in empty)

        val miss = ResearchReply.missBlock(null, ResearchQueryFacts(queries = listOf("夜场魔术巡演")))
        assertTrue(ResearchReply.MISS in miss)
        assertTrue(miss, "这轮试的检索词：夜场魔术巡演" in miss)
        assertFalse(miss, "这轮检索没有返回任何结果" in miss)
        // 没有记录时不额外冒出一节。
        assertEquals("", ResearchReply.querySection(null))
        assertEquals("", ResearchReply.querySection(ResearchQueryFacts()))
        assertFalse(ResearchReply.QUERY in ResearchReply.missBlock(null))
    }

    @Test fun tightBudgetKeepsThisRunsStateAndOneShortExcerpt() {
        val facts = ResearchQueryFacts(
            queries = listOf("青桐书屋 周末营业时间"), fresh = true,
            summaryOnly = listOf("青桐书屋周末公告"), spoken = "你自己看看网上怎么说",
        )
        val evidence = listOf(
            summary("青桐书屋周末公告", "周六早十点到晚九点。" + "相关说明内容".repeat(120)),
        )
        val full = ResearchReply.withStepNote(
            ResearchReply.pointsBlock(listOf("整理意见"), ResearchReply.snippetsBlock(evidence), facts),
        )
        assertTrue(ConservativeTokens.tokens(full) > 512)
        for (budget in listOf(512, 1024, 2048)) {
            val out = compact(full, budget)
            val used = ConservativeTokens.tokens(out)
            assertTrue("budget=$budget used=$used", used <= budget)
            // 这轮的实际状态（标题与被检索词）一直在。
            assertTrue("budget=$budget", ResearchReply.QUERY in out)
            assertTrue("budget=$budget 丢了这次的真实检索词：$out", "青桐书屋 周末营业时间" in out)
            // 至少一条真实短摘录在了，它前面那句说明它属于网页。
            assertTrue("budget=$budget 少了真实摘录：$out", "十点到晚九点" in out)
            assertTrue("budget=$budget", ResearchReply.STEP_NOTE in out)
        }
    }

    /** 查询记录仍然只讲机制与真实材料，不写固定角色台词，也不写负面举例。 */
    @Test fun querySectionIsPositiveAndCarriesNoCannedRoleLine() {
        val block = ResearchReply.querySection(
            ResearchQueryFacts(queries = listOf("退潮时间表"), fresh = true, read = listOf("今日潮汐表")),
        )
        for (negative in listOf("不要", "别像", "不要说", "不像客服", "不能提")) {
            assertFalse("found '$negative'", negative in block)
        }
        assertFalse("搜到了，这次联网搜索是通的。" in block)
        assertTrue(ResearchReply.QUERY_NOTE in block)
        // 角色自己的口吻与是否说、怎么说留给模型，这里只给事实。
        assertFalse("你必须" in block)
        assertTrue("今日潮汐表" in block)
    }
}
