package app.lianxu.independent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 最终回复的背景区：原文与要点一起给，措辞正向、单处说明，容量不够时按预算收住。 */
class ResearchReadingBlockTest {
    private val long = buildString {
        append("开放公告：周六晚上营业到二十一点。\n\n")
        repeat(90) { append("补充说明 ").append(it).append("：馆内请保持安静，二楼旧书区照常开放。\n\n") }
        append("检票安排：周六晚上停止检票的时间是二十点三十分。")
    }

    private fun reading(budget: Int = 4000) = ResearchReading.render(
        listOf(
            ResearchMaterial(
                id = "M1",
                database = "lianxu.db",
                role = "star",
                backend = "search",
                sourceId = 1L,
                revision = 1L,
                question = "周六晚上能入场吗",
                title = "河边书店公告",
                url = "https://example.invalid/notice",
                layer = "网页正文",
                article = ResearchArticle("河边书店公告", "https://example.invalid/notice", long),
                fetchedAt = 0L,
            )
        ),
        ResearchReadPlan(ResearchReadMode.ORIGINAL),
        budget,
        listOf("停止检票"),
    )

    @Test fun blockCarriesTheRealOriginalTextAndItsSource() {
        val block = ResearchReply.pointsBlock(listOf("周六营业到二十一点"), reading())
        assertTrue(ResearchReply.POINTS in block)
        assertTrue(block.contains("二十点三十分"))
        assertTrue(block.contains("https://example.invalid/notice"))
        assertTrue(block.contains("周六营业到二十一点"))
        // 预算吃紧时明确告诉模型后面还有内容，留给下一轮接着看。
        val tight = ResearchReply.pointsBlock(emptyList(), reading(budget = 600))
        assertTrue(tight.contains("后面还有"))
    }

    @Test fun wordingStaysPositiveAndWithoutWorkOrderShell() {
        val block = ResearchReply.pointsBlock(emptyList(), reading())
        for (shell in listOf("[research.reply]", "[research.unavailable]", "[research.review]", "用户原问题：", "查询结果：")) {
            assertFalse("block should not contain '$shell'", shell in block)
        }
        for (negative in listOf("不要说", "不要提", "别像", "不要念", "不要背", "不像客服")) {
            assertFalse("block should stay positive, found '$negative'", negative in block)
        }
        assertFalse("固定的两三点引导", "两三点" in block)
    }

    @Test fun fitKeepsTheBlockInsideTheBudgetAndStillLeavesTheUserTurnLast() {
        val huge = ResearchReply.pointsBlock(listOf("周六营业到二十一点"), reading(20_000))
        val request = ResearchReply.fit(
            huge, "最后一问", emptyList(), emptyList(), capacity = 8192, outputLimit = 2048,
        ) { _, refs ->
            PromptBuild.Ready(
                TextChatRequest(listOf(WireMessage("system", "[角色定义]"), WireMessage("user", "最后一问")), 2048),
                400, false, refs,
            )
        }
        val limit = AdaptiveContext.inputLimit(8192, 2048)
        val total = request.messages.sumOf { ConservativeTokens.tokens(it.content) }
        assertTrue("total=$total limit=$limit", total <= limit)
        assertEquals("最后一问", request.messages.last { it.role == "user" }.content)
        assertTrue(ResearchReply.POINTS in request.messages.map { it.content }.joinToString("\n"))
    }

    @Test fun emptyReadingStillProducesThePointsBlock() {
        val block = ResearchReply.pointsBlock(listOf("周六营业到二十一点"))
        assertTrue(ResearchReply.POINTS in block)
        assertTrue(block.contains("周六营业到二十一点"))
    }

    @Test fun multiQuestionReviewKeepsTheSeventhPointWhenTheBudgetAllowsIt() {
        // 多问题样例：整理结果里有七条，第六条之后的信息也要完整交到主模型手上。
        val review = listOf(
            "开放时间：周六晚上营业到二十一点",
            "入场方式：北门排队，南门只出",
            "停车：地下一层，前两小时免费",
            "票价：成人三十元，学生十五元",
            "讲解：每小时一场，整点开始",
            "餐饮：一层有咖啡与简餐",
            "寄存：二层免费寄存，闭馆前取走",
        ).joinToString("\n") { "• $it" }
        val long = ResearchPoints.distill(review, emptyList(), max = 8, limit = 400)
        assertEquals(7, long.size)
        assertTrue(long.last().contains("二层免费寄存"))
        val block = ResearchReply.pointsBlock(long)
        assertTrue(block.contains("寄存"))
        assertTrue(block.contains("闭馆前取走"))
        // 旧的默认值仍然保留，供不需要放宽的调用方使用。
        assertEquals(5, ResearchPoints.distill(review, emptyList()).size)
    }
}
