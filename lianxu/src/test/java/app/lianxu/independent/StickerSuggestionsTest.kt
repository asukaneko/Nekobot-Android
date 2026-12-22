package app.lianxu.independent

import org.junit.Assert.*
import org.junit.Test

class StickerSuggestionsTest {
    private fun entry(id: String, label: String, frames: Int = 1) = StickerEntry(
        id = id,
        hash = id.padEnd(64, 'a'),
        info = StickerInfo("image/png", 128, 128, frames),
        label = label,
        origin = "manual",
        version = 1L,
    )

    @Test
    fun ranksExactThenPrefixThenContainsPreservingLibraryOrder() {
        val library = listOf(
            entry("c1", "生气炸毛小猫"),
            entry("p1", "气鼓鼓的小青蛙"),
            entry("other", "抱抱求安慰"),
            entry("blank", "   "),
            entry("exact", "气"),
            entry("p2", "气死我了拍桌"),
            entry("c2", "小兔子气呼呼"),
        )
        val matched = StickerSuggestions.match(" 气 ", library)
        assertEquals(listOf("exact", "p1", "p2", "c1", "c2"), matched.map { it.id })
    }

    @Test
    fun rejectsEmptyMultilineAndOverEightCodePoints() {
        val library = listOf(entry("s1", "今天气死我了真无语啊"))
        assertNull(StickerSuggestions.query(""))
        assertNull(StickerSuggestions.query("   "))
        assertNull(StickerSuggestions.query("气\n死"))
        assertEquals("12345678", StickerSuggestions.query("12345678"))
        assertNull(StickerSuggestions.query("123456789"))
        assertTrue(StickerSuggestions.match("今天气死我了真无语", library).isEmpty())
        // 8 surrogate-pair emoji = 8 code points (allowed), 9 = rejected
        val eightEmoji = "😤".repeat(8)
        assertEquals(eightEmoji, StickerSuggestions.query(eightEmoji))
        assertNull(StickerSuggestions.query("😤".repeat(9)))
    }

    @Test
    fun matchesAsciiCaseInsensitivelyAndRespectsLimit() {
        val library = (1..20).map { entry("s$it", "OK手势$it") }
        val matched = StickerSuggestions.match("ok", library)
        assertEquals(StickerSuggestions.MAX_RESULTS, matched.size)
        assertEquals((1..12).map { "s$it" }, matched.map { it.id })
    }

    @Test
    fun shouldShowGatesAllBlockingStatesAndDismissedQuery() {
        fun show(
            draft: String = "气",
            dismissed: String? = null,
            tray: Boolean = false,
            tools: Boolean = false,
            selecting: Boolean = false,
            attachment: Boolean = false,
            importing: Boolean = false,
            blocked: Boolean = false,
            available: Boolean = true,
            menu: Boolean = false,
        ) = StickerSuggestions.shouldShow(draft, dismissed, tray, tools, selecting, attachment, importing, blocked, available, menu)

        assertTrue(show())
        assertFalse(show(dismissed = "气"))
        assertTrue(show(draft = "抱", dismissed = "气"))
        assertFalse(show(tray = true))
        assertFalse(show(tools = true))
        assertFalse(show(selecting = true))
        assertFalse(show(attachment = true))
        assertFalse(show(importing = true))
        assertFalse(show(blocked = true))
        assertFalse(show(available = false))
        assertFalse(show(menu = true))
        assertFalse(show(draft = "今天气死我了真无语啊"))
    }
}
