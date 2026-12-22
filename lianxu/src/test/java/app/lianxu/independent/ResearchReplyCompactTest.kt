package app.lianxu.independent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 上下文很小时的背景区取舍：结果状态、必要要点、至少一条真实摘录和这一轮的说明都要保住，
 * 长段引导最后才补；摘录太长就截短这一条，不能整段丢掉。
 */
class ResearchReplyCompactTest {

    private fun compact(block: String, budget: Int): String {
        val method = ResearchReply::class.java.getDeclaredMethod(
            "compactBlock", String::class.java, Int::class.javaPrimitiveType,
        )
        method.isAccessible = true
        return method.invoke(ResearchReply, block, budget) as String
    }

    /** 三次检索、每次一千来字的合法摘要，再加上整理步的一句结论。 */
    private fun block(): String {
        val evidence = (1..3).map { index ->
            ResearchEvidence(
                "书店$index", "https://books.example/$index",
                "搜索结果：周六上午十点开门。" + "相关说明内容".repeat(140),
                layer = "搜索结果",
            )
        }
        return ResearchReply.withStepNote(ResearchReply.pointsBlock(listOf("整理意见"), ResearchReply.snippetsBlock(evidence)))
    }

    @Test fun tightBudgetKeepsStatePointsOneRealExcerptAndTheStepNote() {
        val full = block()
        assertTrue(ConservativeTokens.tokens(full) > 2048)
        var previous = 0
        for (budget in listOf(512, 1024, 2048)) {
            val out = compact(full, budget)
            val used = ConservativeTokens.tokens(out)
            assertTrue("budget=$budget used=$used", used <= budget)
            // 这次的结果状态（标题行）一直在。
            assertTrue("budget=$budget", ResearchReply.POINTS in out)
            // 整理步的结论在。
            assertTrue("budget=$budget", "整理意见" in out)
            // 至少一条真实短摘录在，且它前面那句仍然说明这是摘要、不是原文。
            assertTrue("budget=$budget 少了真实摘录：$out", "十点开门" in out)
            assertTrue("budget=$budget 少了摘要/原文区分：$out", "检索摘要" in out)
            // 这一轮的说明也在，不再被挤掉。
            assertTrue("budget=$budget 少了本步说明：$out", ResearchReply.STEP_NOTE in out)
            // 预算越宽，留下的内容越多。
            assertTrue("budget=$budget", out.length >= previous)
            previous = out.length
        }
    }

    @Test fun roomyBudgetLeavesTheBlockUntouched() {
        val full = block()
        assertEquals(full, compact(full, ConservativeTokens.tokens(full) + 64))
    }

    @Test fun stepNoteStaysOnePositiveSentence() {
        val note = ResearchReply.STEP_NOTE
        assertTrue(note.length <= 40)
        assertTrue(note.endsWith("。"))
        // 不宣称这一轮一定有表达工具，也不把各种失败情况堆进同一句。
        assertTrue("工具" !in note)
        assertTrue("失败" !in note)
        assertTrue("没查到" !in note)
        assertTrue("没查成" !in note)
        assertTrue("以这里的记录为准" in note)
        assertTrue("按你的口吻" in note)
    }
}
