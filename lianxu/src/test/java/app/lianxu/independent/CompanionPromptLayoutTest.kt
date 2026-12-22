package app.lianxu.independent

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

/** v128 排布回归：动态资料区紧跟首条 system 在历史之前，间隔提示留守历史原位，历史直达当前用户。 */
class CompanionPromptLayoutTest {
    private val friend = Friend("a", "合成角色", "合成设定")
    private fun history() = listOf(
        Message(1, "a", "第一句", true, 0),
        Message(2, "a", "第一答", false, 1_000),
        Message(3, "a", "第二句", true, 3_601_000),
        Message(4, "a", "第二答", false, 3_602_000),
    )
    private fun ready(refs: List<PromptReference> = emptyList(), pending: List<String> = emptyList()) =
        CompanionPrompt.build(friend, RolePrompts(), history(), "当前问", refs, pending,
            now = Instant.EPOCH, zone = ZoneId.of("UTC"), adaptive = true) as PromptBuild.Ready

    @Test fun dynamicZoneSitsBeforeHistoryAndHistoryReachesUserWithoutGap() {
        val refs = listOf(PromptReference("记忆", "有效事实", true, "M1"))
        val m = ready(refs, listOf("待确认")).request.messages
        assertEquals("system", m[0].role)
        assertTrue(m[1].content.contains("有效事实"))
        assertTrue(m[2].content.contains("待确认"))
        assertEquals(3, CompanionPrompt.dynamicInsertIndex(m))
        assertEquals("第一句", m[3].content)
        val gap = m.single { it.content.startsWith("距离上一条消息") }
        assertTrue(gap.historyNote)
        assertEquals("第二句", m[m.indexOf(gap) + 1].content)
        val userIdx = m.indexOfLast { it.role == "user" }
        assertEquals("第二答", m[userIdx - 1].content)
        assertEquals("当前问", m[userIdx].content)
        assertEquals(m.last(), m.single { it.turnContext })
    }

    @Test fun emptyRecallSitsRightAfterHeadWhenNothingRemembered() {
        val m = ready().request.messages
        assertEquals("[本轮回忆]\n${CompanionPrompt.REMEMBERING_EMPTY}", m[1].content)
        assertEquals("第一句", m[2].content)
    }

    @Test fun insertionHelperSkipsOnlyTheHeadAdjacentDynamicZone() {
        val head = WireMessage("system", "人设")
        val dynamic = WireMessage("system", "动态")
        val user = WireMessage("user", "嗨")
        val note = WireMessage("system", "间隔", historyNote = true)
        val tail = WireMessage("system", "时间", turnContext = true)
        assertEquals(1, CompanionPrompt.dynamicInsertIndex(listOf(head, user)))
        assertEquals(2, CompanionPrompt.dynamicInsertIndex(listOf(head, dynamic, user)))
        assertEquals(1, CompanionPrompt.dynamicInsertIndex(listOf(head, note, user)))
        assertEquals(2, CompanionPrompt.dynamicInsertIndex(listOf(head, dynamic, note, user, tail)))
    }

    @Test fun forSendMergesDynamicZoneAndKeepsHistoryAndToolPairs() {
        val call = ChatToolCall("c1", "agent_history_search", "{}")
        val refs = listOf(PromptReference("记忆", "有效事实", true, "M1"))
        val base = ready(refs, listOf("待确认")).request
        val sent = CompanionPrompt.forSend(
            base.copy(messages = base.messages + WireMessage("assistant", "", listOf(call)) +
                WireMessage("tool", "结果", toolCallId = call.id, name = call.name)), emptyList()).messages
        val dyn = sent[1]
        assertEquals("system", dyn.role)
        assertTrue("有效事实" in dyn.content && "待确认" in dyn.content)
        assertEquals(listOf("M1"), dyn.memoryIds)
        assertEquals(listOf("第一句", "第一答", "第二句", "第二答"),
            sent.filter { it.sourceMessageId.isNotBlank() }.map { it.content })
        val toolIdx = sent.indexOfFirst { it.role == "assistant" && it.toolCalls.isNotEmpty() }
        assertEquals("tool", sent[toolIdx + 1].role)
        assertEquals(call.id, sent[toolIdx + 1].toolCallId)
        assertEquals(sent.last(), sent.single { it.turnContext })
    }
}
