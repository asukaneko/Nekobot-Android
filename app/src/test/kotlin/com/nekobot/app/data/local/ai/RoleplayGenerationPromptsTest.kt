package com.nekobot.app.data.local.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoleplayGenerationPromptsTest {
    @Test
    fun joinContinuationUsesMarkdownHorizontalRuleInsideSingleText() {
        val merged = RoleplayGenerationPrompts.joinContinuation("第一段结尾。\n\n", "\n\n第二段开头。")
        assertEquals("第一段结尾。\n\n---\n\n第二段开头。", merged)
        assertFalse(merged.contains("<||>"))
        val dividerLine = merged.lines().first { it == "---" }
        assertTrue(Regex("^(-{3,}|\\*{3,}|_{3,})\\s*$").matches(dividerLine))
    }

    @Test
    fun joinContinuationHandlesBlankInputs() {
        assertEquals("新增", RoleplayGenerationPrompts.joinContinuation("  ", " 新增 "))
        assertEquals("原文", RoleplayGenerationPrompts.joinContinuation("原文", "   "))
    }

    @Test
    fun directedRerollKeepsContextBeforeTargetAndAppendsDraftPlusInstruction() {
        val history = listOf(
            "assistant" to "开场白",
            "user" to "你好",
            "assistant" to "上一轮回复",
            "user" to "今天天气如何？"
        )
        val tail = RoleplayGenerationPrompts.buildDirectedRerollTail(history, "旧稿：很热。", "更冷淡一些")
        assertEquals("user", tail.last()["role"])
        assertTrue(tail.last()["content"]!!.contains("更冷淡一些"))
        assertEquals("assistant", tail[tail.size - 2]["role"])
        assertEquals("旧稿：很热。", tail[tail.size - 2]["content"])
        assertEquals("今天天气如何？", tail[tail.size - 3]["content"])
        assertEquals("assistant", tail[tail.size - 4]["role"])
        // 末尾 user 指令不能只是裸「继续」
        assertFalse(tail.last()["content"]!!.trim() in setOf("继续", "continue"))
    }

    @Test
    fun directedRerollWithoutPriorUserStillProducesUserTurn() {
        val tail = RoleplayGenerationPrompts.buildDirectedRerollTail(emptyList(), "旧开场白", "减少动作描写")
        assertEquals(1, tail.size)
        assertEquals("user", tail.first()["role"])
        assertTrue(tail.first()["content"]!!.contains("减少动作描写"))
        assertTrue(tail.first()["content"]!!.contains("旧开场白"))
    }

    @Test
    fun continueTailEndsWithDirectiveAfterCurrentReply() {
        val tail = RoleplayGenerationPrompts.buildContinueTail(
            listOf("assistant" to "开场白", "user" to "第一句话", "user" to "补充一句"),
            "当前 AI 回复"
        )
        assertEquals("user", tail.last()["role"])
        assertEquals("assistant", tail[tail.size - 2]["role"])
        assertEquals("当前 AI 回复", tail[tail.size - 2]["content"])
        assertEquals("user", tail[tail.size - 3]["role"])
        assertEquals("第一句话\n\n补充一句", tail[tail.size - 3]["content"])
        assertFalse(tail.last()["content"]!!.contains("\n<||>\n"))
    }

    @Test
    fun macrosAndDepthInjectionBehavePredictably() {
        val replaced = RoleplayGenerationPrompts.applyMacros(
            "{{char}}看着{{ user }}，{{ Char }}笑了。",
            userName = "PlayerA",
            charName = "RoleB"
        )
        assertEquals("RoleB看着PlayerA，RoleB笑了。", replaced)

        val history = listOf<Map<String, Any>>(
            mapOf("role" to "user", "content" to "u1"),
            mapOf("role" to "assistant", "content" to "a1")
        )
        val injected = RoleplayGenerationPrompts.applyDepthInjections(
            history,
            listOf("depth-note" to 0, "top-note" to 99)
        )
        assertEquals("top-note", injected.first()["content"])
        assertEquals("depth-note", injected.last()["content"])
        assertEquals("u1", injected[1]["content"])
        assertEquals("a1", injected[2]["content"])
    }
}
