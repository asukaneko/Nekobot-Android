package app.lianxu.independent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 查资料终答这一轮的请求文字：能力说明只按这一轮实际提供的工具写，没提供的翻记录提示整句收回，
 * 消息顺序、本轮时间与思考段都原样；背景区补上真实检索摘要，本步说明只出现一次。
 */
class ResearchReplyToolsTest {

    private fun ready() = CompanionPrompt.build(
        Friend("a", "合成角色", "合成人设"), RolePrompts(), emptyList(), "青桐书屋几点开门",
        listOf(PromptReference("核心记忆 M1@1", "合成事实", true, "M1")),
    ) as PromptBuild.Ready

    @Test fun capabilitiesFollowOnlyThisStepsTools() {
        val built = ready().request
        // 刚建出来的请求带着给普通聊天用的翻记录提示，终答这一轮要先按实际工具收掉它。
        assertTrue(built.messages.first().content.contains("翻一下聊天记录"))
        val cleaned = CompanionPrompt.withCapabilities(built, emptyList())
        val head = cleaned.messages.first()
        assertFalse(head.content.contains("翻一下聊天记录"))
        assertTrue(head.content.contains(CompanionPrompt.NO_MEMORY_TOOLS))
        // 消息顺序、这一问、本轮时间与思考段都原样保留。
        assertEquals(built.messages.map { it.role }, cleaned.messages.map { it.role })
        assertEquals("青桐书屋几点开门", cleaned.messages.single { it.role == "user" }.content)
        assertTrue(cleaned.messages.last().turnContext)
        assertEquals(1, cleaned.messages.count { it.turnContext })
        // 清过再清不变，且和 forSend 的这两处结果一致。
        assertEquals(cleaned, CompanionPrompt.withCapabilities(cleaned, emptyList()))
        val sent = CompanionPrompt.forSend(built, emptyList())
        assertEquals(sent.messages.first().content, head.content)
        assertEquals(built.tools, cleaned.tools)
    }

    @Test fun stepNoteAppearsOnce() {
        val block = ResearchReply.pointsBlock(listOf("周六早十点到晚九点"))
        val once = ResearchReply.withStepNote(block)
        assertTrue(once.startsWith(ResearchReply.POINTS))
        assertEquals(1, once.split(ResearchReply.STEP_NOTE).size - 1)
        assertEquals(once, ResearchReply.withStepNote(once))
        assertTrue("以这里的记录为准" in once)
        assertTrue("按你的口吻" in once)
    }

    @Test fun snippetsKeepThisRunsRealExcerpts() {
        val block = ResearchReply.snippetsBlock(
            listOf(
                ResearchEvidence("青桐书屋周末公告", "https://books.example/notice", "搜索结果：周六早十点到晚九点。"),
                ResearchEvidence("河边书店营业时间", "https://river.example/hours", "周末两天都是上午十点开门。"),
            )
        )
        assertFalse(block.isEmpty)
        assertTrue("检索摘要" in block.text)
        assertTrue("周六早十点到晚九点" in block.text)
        assertTrue("周末两天都是上午十点开门" in block.text)
        assertTrue("https://books.example/notice" in block.text)
        assertTrue("https://river.example/hours" in block.text)
        // 摘录里不再带内部前缀。
        assertFalse("搜索结果：" in block.text)
    }
}
