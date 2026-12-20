package app.lianxu.independent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResearchModelRequestTest {
    @Test fun replySeparatesUncheckedSubtitlesFromConfirmedAbsenceAndVisualEvidence() {
        val guide = researchReplyGuide(Friend("role", "晚星", ""))
        assertTrue("未读取字幕时，是否有字幕仍是未知" in guide)
        assertTrue("只有来源明确记录检查结果" in guide)
        assertTrue("字幕都不能证明看过画面" in guide)
    }

    @Test fun researchingPublicSourcesAllowsTheOrdinaryChatDeadlineWithBoundedInputAndOutput() {
        val model = ModelConfig("primary", "聊天模型", "custom", "https://example.org/v1", "model", outputTokens = 4096)
        val request = researchModelRequest(model, "整理资料", "证".repeat(6500))

        assertEquals(120_000, request.timeoutMillis)
        assertEquals(2048, request.outputLimit)
        assertEquals(listOf("system", "user"), request.messages.map { it.role })
        assertEquals(6000, request.messages.last().content.length)
        assertEquals(4096, researchModelRequest(model, "回复", "问题", finalReply = true).outputLimit)
        assertEquals(8192, researchModelRequest(model.copy(outputTokens = 65_536), "回复", "问题", finalReply = true).outputLimit)
        assertEquals(128, researchModelRequest(model.copy(outputTokens = 128), "回复", "问题", finalReply = true).outputLimit)
    }
}
