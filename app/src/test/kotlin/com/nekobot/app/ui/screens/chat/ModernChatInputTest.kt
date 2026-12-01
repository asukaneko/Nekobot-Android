package com.nekobot.app.ui.screens.chat

import com.nekobot.app.data.model.Skill
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModernChatInputTest {
    @Test
    fun estimateModernChatDraftTokens_handlesMixedText() {
        assertEquals(0, estimateModernChatDraftTokens(""))
        assertEquals(4, estimateModernChatDraftTokens("测试文本"))
        assertEquals(1, estimateModernChatDraftTokens("abcd"))
        assertEquals(3, estimateModernChatDraftTokens("测试abcd"))
    }

    @Test
    fun buildChatMessageContent_addsImageReferenceWithoutReplacingText() {
        val content = buildChatMessageContent(
            text = "看看这张图",
            attachments = listOf(
                mapOf("type" to "image/png", "name" to "cat.png", "path" to "/tmp/cat.png")
            )
        )

        assertTrue(content.startsWith("看看这张图"))
        assertTrue(content.contains("[File: cat.png]"))
    }

    @Test
    fun buildChatMessageContent_supportsImageOnlyMessage() {
        assertEquals(
            "[File: cat.png]",
            buildChatMessageContent(
                text = "",
                attachments = listOf(mapOf("type" to "image/png", "name" to "cat.png"))
            )
        )
    }

    @Test
    fun buildChatMessageContent_doesNotDuplicateExistingFileReference() {
        assertEquals(
            "[File: cat.png]",
            buildChatMessageContent(
                text = "[File: cat.png]",
                attachments = listOf(mapOf("type" to "image/png", "name" to "cat.png"))
            )
        )
    }

    // 新建 Agent 会话页的输入框复用同一套斜杠命令候选（没有 Context 时走中文本地化兜底）
    @Test
    fun buildChatCommandCandidates_listsAllCommandsForSlash() {
        val candidates = buildChatCommandCandidates("/", skills = emptyList(), skillsEnabled = false)

        assertTrue(candidates.isNotEmpty())
        assertTrue(candidates.all { it is ChatCommandCandidate.Command })
        assertTrue(candidates.any { it is ChatCommandCandidate.Command && it.suggestion.command == "/help" })
    }

    @Test
    fun buildChatCommandCandidates_filtersByTypedToken() {
        val candidates = buildChatCommandCandidates("/roll", skills = emptyList(), skillsEnabled = false)

        assertTrue(candidates.any { it is ChatCommandCandidate.Command && it.suggestion.command == "/roll" })
        assertTrue(candidates.none { it is ChatCommandCandidate.Command && it.suggestion.command == "/help" })
        // 带参数的命令选中后自动补一个空格，接着就能输入参数
        val roll = candidates.filterIsInstance<ChatCommandCandidate.Command>()
            .first { it.suggestion.command == "/roll" }
        assertEquals("/roll ", roll.insertion)
    }

    @Test
    fun buildChatCommandCandidates_ignoresPlainTextAndArguments() {
        assertTrue(buildChatCommandCandidates("你好", skills = emptyList(), skillsEnabled = false).isEmpty())
        assertTrue(buildChatCommandCandidates("/roll 2d6", skills = emptyList(), skillsEnabled = false).isEmpty())
        assertTrue(buildChatCommandCandidates("第一行\n/", skills = emptyList(), skillsEnabled = false).isEmpty())
    }

    @Test
    fun buildChatCommandCandidates_offersSkillsOnlyWhenEnabled() {
        val skills = listOf(Skill(id = "skill-1", name = "demo-skill", aliases = listOf("demo")))
        val disabled = buildChatCommandCandidates("/skill", skills, skillsEnabled = false)
        assertTrue(disabled.isEmpty())

        val enabled = buildChatCommandCandidates("/skill", skills, skillsEnabled = true)
        assertTrue(enabled.single() is ChatCommandCandidate.SkillCommand)
        assertEquals("/skill \"demo-skill\" ", enabled.single().insertion)
    }
}
