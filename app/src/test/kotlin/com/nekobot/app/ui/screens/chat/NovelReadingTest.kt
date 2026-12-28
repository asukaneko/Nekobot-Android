package com.nekobot.app.ui.screens.chat

import com.nekobot.app.data.model.CharacterPreset
import com.nekobot.app.data.model.Message
import com.nekobot.app.data.model.RoleplayScene
import com.nekobot.app.data.model.Session
import org.junit.Assert.*
import org.junit.Test

class NovelReadingTest {
    @Test fun modeIsLimitedToRoleplayAndGroup() {
        assertTrue(Session(sessionMode = "character").canReadAsNovel())
        assertTrue(Session(characterId = "demo").canReadAsNovel())
        assertTrue(Session(sessionMode = "group").canReadAsNovel())
        assertFalse(Session(sessionMode = "agent", inheritCharacter = true).canReadAsNovel())
        assertFalse(Session(sessionMode = "character", companionMode = true).canReadAsNovel())
        assertFalse(Session(sessionMode = "independent").canReadAsNovel())
    }

    @Test fun groupKeepsLastPortraitWhilePlayerSpeaksAndSkipsInternalMessages() {
        val cast = listOf(CharacterPreset(id = "a", name = "Demo A", portrait = "a.png"),
            CharacterPreset(id = "b", name = "Demo B", portrait = "b.png"))
        val messages = listOf(
            Message("0", "system", "internal"),
            Message("1", "assistant", "first", sender = "a"),
            Message("2", "user", "second"),
            Message("3", "tool", "output"),
            Message("4", "assistant", "third", sender = "Demo B"),
            Message("5", "assistant", "internal", type = "thinking_card"),
            Message(ChatViewModel.STREAMING_ID, "assistant", "pending")
        )
        val result = novelLines(Session(sessionMode = "group"), messages, cast, "player", "fallback")
        assertEquals(listOf("1", "2", "4"), result.map { it.key })
        assertEquals(listOf("Demo A", "player", "Demo B"), result.map { it.speaker })
        assertEquals(listOf("a", "a", "b"), result.map { it.portraitKey })
        assertEquals(listOf("a.png", "a.png", "b.png"), result.map { it.portrait })
        assertEquals(listOf("a", "a", "b"), result.map { it.characterId })
    }

    @Test fun groupUsesSenderIdBeforeDuplicateNamesAndClearsUnknownSpeaker() {
        val cast = listOf(CharacterPreset(id = "a", name = "Demo"), CharacterPreset(id = "b", name = "Demo"))
        val messages = listOf(
            Message("1", "assistant", "first", sender = "b", name = "Demo"),
            Message("2", "user", "second"),
            Message("3", "assistant", "third", sender = "unknown")
        )
        val lines = novelLines(Session(sessionMode = "group"), messages, cast, "player", "fallback")
        assertEquals(listOf("b", "b", null), lines.map { it.characterId })
        assertEquals(listOf("b", "b", "unknown"), lines.map { it.portraitKey })
    }

    @Test fun soloCardIsIndependentOfSessionPortraitOverride() {
        val lines = novelLines(Session(characterId = "demo"), listOf(Message("1", "user", "text")),
            emptyList(), "player", "fallback")
        assertEquals("demo", lines.single().characterId)
        assertEquals("", lines.single().portraitKey)
    }

    @Test fun splitOnBubblesAndContinuationWithoutEditingMessages() {
        val text = "*sample*<||>另一行\n\n---\n\n**demo** ![](https://example.com/image.png)"
        assertEquals(listOf("sample", "另一行", "demo 〔图〕"), novelParagraphs(text, "图"))
        assertTrue(novelParagraphs(" <||> ", "图").isEmpty())
    }

    @Test fun paginationNeverDropsLongTextOrSplitsSurrogatePairs() {
        val content = "x".repeat(1023) + "\uD83C\uDF15" + "中文abc".repeat(2000)
        val pages = novelPages(listOf(content)) { minOf(32, it.length) }
        assertEquals(content, pages.joinToString(""))
        assertFalse(pages.any { it.first().isLowSurrogate() || it.last().isHighSurrogate() })
        assertEquals(listOf("1", "2", "3"), novelPages(listOf("123")) { 0 })
    }

    @Test fun titleHonorsHiddenAndDisabledFields() {
        val scene = RoleplayScene(mapOf("location" to "demo", "time" to "noon", "weather" to "rain"), hidden = setOf("time"))
        assertEquals("demo  ·  rain", novelSceneTitle(scene))
        assertEquals("", novelSceneTitle(scene.copy(enabled = false)))
        assertEquals("", novelSceneTitle(null))
    }

    @Test fun cutoutRemovesOnlyConnectedSolidColor() {
        val light = 0xffeeeeee.toInt()
        val dark = 0xff111122.toInt()
        val pixels = IntArray(25) { light }
        listOf(7, 11, 13, 17).forEach { pixels[it] = dark }
        pixels[2] = 0xffefefef.toInt()
        assertTrue(clearNovelMatte(pixels, 5, 5))
        assertEquals(0, pixels[0])
        assertEquals(0, pixels[2])
        assertEquals(light, pixels[12])
        assertEquals(dark, pixels[17])
    }

    @Test fun cutoutLeavesMixedAndTransparentCornersAlone() {
        val pixels = intArrayOf(-1, 0, 0xff0011aa.toInt(), 0xff110022.toInt())
        val original = pixels.copyOf()
        assertFalse(clearNovelMatte(pixels, 2, 2))
        assertArrayEquals(original, pixels)
    }
}
