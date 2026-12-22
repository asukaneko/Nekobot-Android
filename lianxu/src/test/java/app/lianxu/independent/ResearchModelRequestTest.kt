package app.lianxu.independent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResearchModelRequestTest {
    @Test fun chatBubbleShowsNaturalTextAndKeepsCode() {
        assertEquals("十点开门，\n周六也一样。", ResearchReply.chatText("**十点**开门，\n周六也一样。"))
        assertEquals("`x ** 2`", ResearchReply.chatText("`x ** 2`"))
    }

    @Test fun researchHelperCallsKeepOneGuideOneQuestionWithinBounds() {
        val model = ModelConfig("primary", "聊天模型", "custom", "https://example.org/v1", "model", outputTokens = 4096)
        val request = researchModelRequest(model, "整理资料", "证".repeat(6500))

        assertEquals(120_000, request.timeoutMillis)
        assertEquals(2048, request.outputLimit)
        assertEquals(listOf("system", "user"), request.messages.map { it.role })
        // 整理步的输入上限跟着这台模型的真实上下文走，不再固定截在 6000 字。
        assertEquals(24_000, reviewInputChars(model))
        assertEquals(6_500, request.messages.last().content.length)
        assertEquals(8_192, reviewInputChars(model.copy(contextTokens = 16_384)))
        assertEquals(4096, researchModelRequest(model, "筛选", "候选", searchReview = true).outputLimit)
        assertEquals(128, researchModelRequest(model.copy(outputTokens = 128), "筛选", "候选", searchReview = true).outputLimit)
        assertEquals(2048, researchModelRequest(model.copy(contextTokens = 8192), "筛选", "候选", searchReview = true).outputLimit)
        assertEquals(4_000, reviewInputChars(model.copy(contextTokens = 2_048)))
        // 最终回复单独算输出上限，和整理步的上限分开。
        assertEquals(4096, ModelTokenPolicy.researchOutputLimit(model, finalReply = true))
        assertEquals(8192, ModelTokenPolicy.researchOutputLimit(model.copy(outputTokens = 65_536), finalReply = true))
        assertEquals(128, ModelTokenPolicy.researchOutputLimit(model.copy(outputTokens = 128), finalReply = true))
    }

    @Test fun multipleQueriesKeepTheSameValidationAndSingleToolContract() {
        val web = ResearchTarget("search", "网页搜索", "rev")
        val text = "追查：\n追查: ${"过".repeat(481)}\n追查：甲馆\n读原文：https://b.example\n追查: 乙馆"
        assertEquals(listOf("甲馆","乙馆"), web.followUpQuestions(text).toList())
        assertEquals("甲馆", web.followUpQuestion(text))
        assertFalse(web.copy(acceptsQuery=false).followUpQuestions(text).any())
    }

    @Test fun followUpQuestionScansMultilineReviewForFullAndHalfWidthColon() {
        val searchable = ResearchTarget("search", "网页搜索", "r1", acceptsQuery = true)
        val nonSearchable = ResearchTarget("read", "读网页", "r1", acceptsQuery = false)

        assertEquals("二层开放时间", searchable.followUpQuestion("追查：二层开放时间"))
        assertEquals("门票价格", searchable.followUpQuestion("追查: 门票价格"))
        assertEquals("二层开放时间", searchable.followUpQuestion("简短整理：目前只查到地址。\n追查：二层开放时间"))
        assertEquals("门票价格", searchable.followUpQuestion("简短整理：需要再核对。\n  追查: 门票价格  "))
        assertNull(searchable.followUpQuestion("已够回答，展览在二层。"))
        assertNull(searchable.followUpQuestion("简短整理。\n追查：   "))
        assertNull(searchable.followUpQuestion("简短整理。\n追查：${"问".repeat(481)}"))
        assertNull(nonSearchable.followUpQuestion("简短整理。\n追查：二层开放时间"))
    }

    @Test fun reviewExtractsTrailingReadPageDirectiveAndStripsInternalCommands() {
        val article = "https://example.org/events/bookfair"
        val other = "https://example.org/events/archive"
        val evidence = listOf(
            ResearchEvidence("过往活动", other, "搜索结果：去年的目录。"),
            ResearchEvidence("本期书展", article, "搜索结果：原文里有楼层。")
        )

        assertEquals(article, extractReadPageUrl("读原文：$article", evidence))
        assertEquals(article, extractReadPageUrl("读原文: $article", evidence))
        assertEquals(article, extractReadPageUrl("初步整理：条目里只写了有楼层，需要点开确认。\n读原文：$article", evidence))
        assertEquals(article, extractReadPageUrl("初步整理：需要核对。\n  读原文: $article  ", evidence))
        assertNull(extractReadPageUrl("初步整理。\n读原文：https://example.org/not-offered", evidence))
        assertNull(extractReadPageUrl("已够回答，展览在二层。", evidence))

        assertEquals("", stripResearchDirectiveLines("读原文：$article"))
        assertEquals("初步整理：条目里只写了有楼层。", stripResearchDirectiveLines("初步整理：条目里只写了有楼层。\n读原文：$article"))
        assertEquals("初步整理。", stripResearchDirectiveLines("初步整理。\n读原文: $article\n追查：二层开放时间\n追查: 门票价格"))
    }

    @Test fun researchingPublicSourcesAllowsTheOrdinaryChatDeadlineWithBoundedInputAndOutput() {
        val model = ModelConfig("primary", "聊天模型", "custom", "https://example.org/v1", "model", outputTokens = 4096)
        val request = researchModelRequest(model, "整理资料", "证".repeat(6500))

        assertEquals(120_000, request.timeoutMillis)
        assertEquals(2048, request.outputLimit)
        assertEquals(listOf("system", "user"), request.messages.map { it.role })
        // 输入上限按模型上下文算，最大 24000 字；超出时也只截在预算内。
        assertEquals(24_000, reviewInputChars(model))
        assertEquals(6_500, request.messages.last().content.length)
        val capped = researchModelRequest(model, "整理资料", "证".repeat(30_000))
        assertEquals(24_000, capped.messages.last().content.length)
        assertEquals(4096, ModelTokenPolicy.researchOutputLimit(model, finalReply = true))
        assertEquals(8192, ModelTokenPolicy.researchOutputLimit(model.copy(outputTokens = 65_536), finalReply = true))
        assertEquals(128, ModelTokenPolicy.researchOutputLimit(model.copy(outputTokens = 128), finalReply = true))
    }
}
