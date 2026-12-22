package app.lianxu.independent

import org.junit.Assert.*
import org.junit.Test

/** v128 连发频道契约：多段用户原话之间无系统资料墙、无虚构 assistant；三协议输出一致，工具配对与唯一 turnContext 完好。 */
class PromptContinuityContractTest {
    private val friend = Friend("a", "合成角色", "合成设定")
    private val openAi = ModelConfig("chat", "聊天模型", "custom", "https://example.invalid/v1", "model")
    private val anthropic = openAi.copy(id = "claude", providerId = "custom-anthropic")
    private val responses = openAi.copy(id = "responses", providerId = "custom-responses")
    private val search = mapOf<String, Any>("type" to "function", "function" to mapOf("name" to "agent_history_search"))

    private fun sent(history: List<Message>, input: String, tools: List<Map<String, Any>> = emptyList()): TextChatRequest {
        val ready = CompanionPrompt.build(friend, RolePrompts(), history, input, adaptive = true) as PromptBuild.Ready
        return CompanionPrompt.forSend(ready.request, tools)
    }

    /** 预发送装配不变量：历史首条到当前用户之间只有原话类消息，动态区绝不插队。 */
    private fun assertNoWallBetweenHistoryAndUser(messages: List<WireMessage>, vararg texts: String) {
        val firstHistory = messages.indexOfFirst { it.sourceMessageId.isNotBlank() }
        val current = messages.indexOfLast { it.role == "user" }
        assertTrue(firstHistory in 0 until current)
        val between = messages.subList(firstHistory, current + 1)
        assertTrue(between.none { it.role == "system" && !it.historyNote })
        assertEquals(texts.toList(), between.filter { it.role == "user" }.map { it.content })
        assertTrue(between.filter { it.role == "assistant" }.all { it.sourceMessageId.isNotBlank() || it.toolCalls.isNotEmpty() })
    }

    @Test fun twoConsecutiveUserTextsStayAdjacentOnAllWires() {
        val history = listOf(
            Message(1, "a", "第一段", true, 0),
            Message(2, "a", "第二段", true, 60_000),
        )
        val request = sent(history, "第三段")
        assertNoWallBetweenHistoryAndUser(request.messages, "第一段", "第二段", "第三段")

        val chat = ChatWire.body(openAi, request, false).getJSONArray("messages")
        val chatTexts = (0 until chat.length()).map { chat.getJSONObject(it).getString("content") }
        val order = listOf("第一段", "第二段", "第三段").map { chatTexts.indexOf(it) }
        assertTrue(order.all { it >= 0 } && order == order.sorted())
        assertTrue((order[0] until order[2]).none { chat.getJSONObject(it).getString("role") == "system" })
        assertTrue((0 until chat.length()).none {
            chat.getJSONObject(it).getString("role") == "assistant" &&
                chat.getJSONObject(it).optJSONArray("tool_calls") == null
        })

        val anthropicRows = AnthropicWire.body(anthropic, request, false).getJSONArray("messages")
        assertTrue((0 until anthropicRows.length()).none { anthropicRows.getJSONObject(it).getString("role") == "system" })
        val userTexts = (0 until anthropicRows.length()).filter { anthropicRows.getJSONObject(it).getString("role") == "user" }
            .flatMap { r ->
                val blocks = anthropicRows.getJSONObject(r).getJSONArray("content")
                (0 until blocks.length()).mapNotNull { b ->
                    blocks.getJSONObject(b).takeIf { it.optString("type") == "text" }?.optString("text")
                }
            }
        val flat = userTexts.joinToString("\n")
        assertTrue("第一段" in flat && "第二段" in flat && "第三段" in flat)
        assertTrue(flat.indexOf("第一段") < flat.indexOf("第二段") && flat.indexOf("第二段") < flat.indexOf("第三段"))

        val input = ResponsesWire.body(responses, request, false).getJSONArray("input")
        val inTexts = (0 until input.length()).mapNotNull { i ->
            input.optJSONObject(i)?.takeIf { it.optString("role") == "user" }?.optJSONArray("content")
                ?.let { c -> (0 until c.length()).mapNotNull { b -> c.optJSONObject(b)?.optString("text") } }
        }.flatten().joinToString("\n")
        assertTrue("第一段" in inTexts && "第二段" in inTexts && "第三段" in inTexts)
        assertTrue((0 until input.length()).none {
            input.optJSONObject(it)?.optString("role") == "assistant" &&
                input.optJSONObject(it)?.optJSONArray("tool_calls") == null
        })
    }

    @Test fun stickerMessageAndFollowUpStayAdjacentWithSourceIntact() {
        val snap = StickerSnapshot("a".repeat(64), "捂脸猫", "manual")
        val history = listOf(
            Message(1, "a", "看这个表情", true, 0, sticker = snap),
            Message(2, "a", "好不好笑", true, 60_000),
        )
        val request = sent(history, "回我一下")
        val first = request.messages.single { it.sourceMessageId == "1" }
        assertTrue("捂脸猫" in first.content)
        assertEquals("看这个表情", first.content.substring(first.sourcePrefix))
        assertNoWallBetweenHistoryAndUser(request.messages, first.content, "好不好笑", "回我一下")
    }

    @Test fun toolRoundsKeepPairsAndSingleTailOnAllWires() {
        val history = listOf(Message(1, "a", "查一下", true, 0))
        val request = sent(history, "继续")
        val call = ChatToolCall("call-1", "agent_history_search", "{}")
        val looped = request.copy(messages = request.messages +
            WireMessage("assistant", "", listOf(call)) +
            WireMessage("tool", "合成结果", toolCallId = call.id, name = call.name))
        for (tools in listOf(emptyList(), listOf(search))) {
            val out = CompanionPrompt.forSend(looped, tools)
            val assistantIdx = out.messages.indexOfFirst { it.role == "assistant" && it.toolCalls.isNotEmpty() }
            assertTrue(assistantIdx >= 0)
            assertEquals("tool", out.messages[assistantIdx + 1].role)
            assertEquals(call.id, out.messages[assistantIdx + 1].toolCallId)
            assertEquals(out.messages.last(), out.messages.single { it.turnContext })

            val chat = ChatWire.body(openAi, out, false).getJSONArray("messages")
            val callIdx = (0 until chat.length()).first {
                chat.getJSONObject(it).optJSONArray("tool_calls")?.length() ?: 0 > 0
            }
            assertEquals("tool", chat.getJSONObject(callIdx + 1).getString("role"))
            assertEquals(call.id, chat.getJSONObject(callIdx + 1).getString("tool_call_id"))

            val anthropicRows = AnthropicWire.body(anthropic, out, false).getJSONArray("messages")
            val flat = (0 until anthropicRows.length()).flatMap { r ->
                val blocks = anthropicRows.getJSONObject(r).getJSONArray("content")
                (0 until blocks.length()).map { b -> blocks.getJSONObject(b).optString("type") }
            }
            val useIdx = flat.indexOf("tool_use")
            assertTrue(useIdx >= 0 && flat[useIdx + 1] == "tool_result")

            val input = ResponsesWire.body(responses, out, false).getJSONArray("input")
            val kinds = (0 until input.length()).map { i ->
                val item = input.getJSONObject(i)
                item.optString("type").ifEmpty { item.optString("role") }
            }
            val fnIdx = kinds.indexOf("function_call")
            assertTrue(fnIdx >= 0 && kinds[fnIdx + 1] == "function_call_output")
        }
    }

    @Test fun followGuideLandsInDynamicZoneAheadOfHistoryAndTools(){
        val base = TextChatRequest(listOf(
            WireMessage("system", "人设"),
            WireMessage("system", "动态"),
            WireMessage("user", "早", sourceMessageId = "1"),
            WireMessage("assistant", "早安", sourceMessageId = "2"),
            WireMessage("user", "今天", sourceMessageId = "3"),
            WireMessage("system", "时间", turnContext = true),
        ))
        val guided = CompanionPrompt.withFollowGuide(base, true)
        assertEquals(base.messages.size + 1, guided.messages.size)
        assertEquals(2, guided.messages.indexOfFirst { it.content == FollowupTail.INSTRUCTION })
        assertEquals("早", guided.messages[3].content)
        assertEquals(base, CompanionPrompt.withFollowGuide(base, false))
        val sent = CompanionPrompt.forSend(guided, emptyList())
        assertEquals(1, sent.messages.count { FollowupTail.INSTRUCTION in it.content })
        assertEquals("早", sent.messages.single { it.sourceMessageId == "1" }.content)
    }

    @Test fun writeGuideLandsInDynamicZoneAndCollapsesWithoutItsTool(){
        val guide = WireMessage("system", "[已有记忆编号]\nS1 -> M1@1",
            toolInstructions = listOf(ToolInstruction(0, "编号标记", setOf("agent_memory_update"))))
        val base = TextChatRequest(listOf(
            WireMessage("system", "人设"),
            WireMessage("system", "参考"),
            WireMessage("user", "早", sourceMessageId = "1"),
            WireMessage("user", "今天", sourceMessageId = "3"),
            WireMessage("system", "时间", turnContext = true),
        ))
        val out = initialToolMessages(base, 3, null, guide)
        assertEquals(2, out.indexOf(guide))
        assertEquals("早", out[3].content)
        val sent = CompanionPrompt.forSend(TextChatRequest(out), listOf(mapOf("type" to "function", "function" to mapOf("name" to "agent_memory_update"))))
        val dyn = sent.messages[1]
        assertTrue("[已有记忆编号]" in dyn.content)
        assertEquals("参考\n\n".length, dyn.toolInstructions.single { it.text == "编号标记" }.start)
        val dropped = CompanionPrompt.forSend(TextChatRequest(out), emptyList())
        assertTrue(dropped.messages.none { "[已有记忆编号]" in it.content })
        assertEquals("早", dropped.messages.single { it.sourceMessageId == "1" }.content)
    }
}
