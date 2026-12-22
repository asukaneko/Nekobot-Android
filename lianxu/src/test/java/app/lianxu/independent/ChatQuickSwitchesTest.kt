package app.lianxu.independent

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 快捷布局、开关影响范围与输入区按钮取舍的纯逻辑。 */
class ChatQuickSwitchesTest {
    @Test fun defaultLayoutIsTwoRoleItemsAndFirstFiveSharedTools() {
        assertEquals(
            listOf("voice", "contact", "search", "read", "browser", "theater", "vision"),
            ChatQuickSwitches.defaultLayout,
        )
        assertEquals(ChatQuickSwitches.defaultLayout, ChatQuickSwitches.parse(""))
        assertEquals(ChatQuickSwitches.defaultLayout, ChatQuickSwitches.parse(null))
        // 存了内容但一个都不认识：当作全部移出，不偷偷回到默认。
        assertTrue(ChatQuickSwitches.parse("[1,2]").isEmpty())
    }

    @Test fun visionQuickSwitchIsSharedWithImageSetupAndNeverRevokesBackends() {
        val vision = requireNotNull(ChatQuickSwitches.switch(ChatQuickSwitches.VISION))
        assertEquals("辅助看图", vision.title)
        assertEquals(ChatQuickScope.SHARED, vision.scope)
        assertEquals("eye", vision.icon)
        assertEquals("先用看图模型理解画面，再交给聊天模型", vision.hint)
        assertEquals("toolbox-image", vision.setup)
        val section = ChatQuickSwitches.sections(listOf(ChatQuickSwitches.VISION)).single()
        assertEquals(ChatQuickScope.SHARED, section.first)
        assertEquals(listOf(ChatQuickSwitches.VISION), section.second.map { it.id })
        assertTrue(ChatQuickSwitches.available(ChatQuickSwitches.defaultLayout - ChatQuickSwitches.VISION).any { it.id == ChatQuickSwitches.VISION })
        assertTrue(ChatQuickSwitches.revokedBackends(setOf(ChatQuickSwitches.VISION), readEnabled = true, searchEnabled = true).isEmpty())
    }

    @Test fun storedLayoutKeepsOnlyKnownIdsOnceInTheFixedOrder() {
        val raw = JSONArray().put("theater").put("search").put("search").put("unknown").put("voice").toString()
        assertEquals(listOf("voice", "search", "theater"), ChatQuickSwitches.parse(raw))
        assertEquals(ChatQuickSwitches.parse(ChatQuickSwitches.encode(listOf("theater", "voice"))), listOf("voice", "theater"))
    }

    @Test fun addAndRemoveAreIdempotentAndDoNotDisturbTheOthers() {
        val before = ChatQuickSwitches.defaultLayout
        val removed = ChatQuickSwitches.remove(before, "read")
        assertEquals(listOf("voice", "contact", "search", "browser", "theater", "vision"), removed)
        assertEquals(removed, ChatQuickSwitches.remove(removed, "read"))
        val back = ChatQuickSwitches.add(removed, "read")
        assertEquals(listOf("voice", "contact", "search", "read", "browser", "theater", "vision"), back)
        assertEquals(back, ChatQuickSwitches.add(back, "read"))
    }

    @Test fun removingEverySwitchLeavesNoSectionButKeepsThemAvailable() {
        val empty = ChatQuickSwitches.all.fold(ChatQuickSwitches.defaultLayout) { ids, item -> ChatQuickSwitches.remove(ids, item.id) }
        assertTrue(empty.isEmpty())
        assertTrue(ChatQuickSwitches.sections(empty).isEmpty())
        assertEquals(ChatQuickSwitches.all.map { it.id }, ChatQuickSwitches.available(empty).map { it.id })
    }

    @Test fun sectionsKeepRoleItemsFirstAndSharedItemsInTheDocumentedOrder() {
        val layout = listOf("record", "theater", "voice", "browser")
        val sections = ChatQuickSwitches.sections(layout)
        assertEquals(listOf(ChatQuickScope.ROLE, ChatQuickScope.SHARED), sections.map { it.first })
        assertEquals(listOf("voice"), sections[0].second.map { it.id })
        assertEquals(listOf("browser", "theater", "record"), sections[1].second.map { it.id })
    }

    @Test fun availableListsWhatIsNotPinnedInTheSameOrder() {
        val available = ChatQuickSwitches.available(ChatQuickSwitches.defaultLayout)
        assertEquals(listOf("recall", "record"), available.map { it.id })
        assertFalse(available.any { it.id in ChatQuickSwitches.defaultLayout })
    }

    @Test fun turningOffSearchRevokesOnlyTheSearchTarget() {
        assertEquals(setOf("search"), ChatQuickSwitches.revokedBackends(setOf("search"), readEnabled = false, searchEnabled = true))
        assertEquals(setOf("browser"), ChatQuickSwitches.revokedBackends(setOf("browser"), readEnabled = true, searchEnabled = true))
        assertTrue(ChatQuickSwitches.revokedBackends(setOf("theater"), readEnabled = true, searchEnabled = true).isEmpty())
    }

    @Test fun searchTargetCarriesTheReadRevisionSoBothAreRevoked() {
        // 关掉读正文时，搜索目标的版本也跟着变，正在进行的搜索同样会被取消。
        assertEquals(setOf("read", "search"), ChatQuickSwitches.revokedBackends(setOf("read"), readEnabled = true, searchEnabled = true))
        assertEquals(setOf("read"), ChatQuickSwitches.revokedBackends(setOf("read"), readEnabled = true, searchEnabled = false))
    }

    @Test fun impactTextStatesTheCountAndScopeWithoutNamingAnyRole() {
        assertEquals(
            "这个开关对所有角色生效，也会取消正在进行的 1 项查询。",
            ChatQuickImpact("search", "网页搜索", 1, 1).body(),
        )
        val cross = ChatQuickImpact("search", "网页搜索", 3, 2).body()
        assertTrue(cross.contains("3 项查询"))
        assertTrue(cross.contains("涉及 2 个角色"))
        assertTrue(ChatQuickImpact("search", "网页搜索", 3, 2).crossRole)
        assertFalse(ChatQuickImpact("search", "网页搜索", 3, 1).crossRole)
    }

    @Test fun composerHidesSendUntilThereIsSomethingToSend() {
        assertEquals(ChatComposerAction.HIDDEN, action(draft = "", attachment = false))
        assertEquals(ChatComposerAction.SEND, action(draft = "七点见", attachment = false))
        assertEquals(ChatComposerAction.SEND, action(draft = "", attachment = true))
        assertEquals(ChatComposerAction.SEND, action(draft = "   ", attachment = true))
        assertEquals(ChatComposerAction.SEND, action(draft = "", attachment = false, importing = true))
    }

    @Test fun replyingWithoutDraftShowsStopAndTypingBringsSendBack() {
        assertEquals(ChatComposerAction.STOP, action(draft = "", attachment = false, replyStarted = true))
        assertEquals(ChatComposerAction.SEND, action(draft = "补一句", attachment = false, replyStarted = true))
        assertEquals(ChatComposerAction.SEND, action(draft = "", attachment = true, replyStarted = true))
        // 有回复在跑的时候仍然要能停。
        assertEquals(ChatComposerAction.STOP, action(draft = "", attachment = false, replyStarted = true, sendBlocked = true))
    }

    @Test fun sendIsNotUsableWithoutContentOrWhileBlocked() {
        assertFalse(enabled(ChatComposerAction.HIDDEN, "七点见", false, false, false))
        assertTrue(enabled(ChatComposerAction.SEND, "七点见", false, false, false))
        assertFalse(enabled(ChatComposerAction.SEND, "七点见", false, false, true))
        assertFalse(enabled(ChatComposerAction.SEND, "", false, true, false))
        assertFalse(enabled(ChatComposerAction.SEND, "", false, false, false))
        assertTrue(enabled(ChatComposerAction.STOP, "", false, false, true))
    }

    @Test fun glassGetsMoreOpaqueWhenBlurIsNotAvailable() {
        assertTrue(ChatFrost.surfaceAlpha(dark = false, blurred = true) < ChatFrost.surfaceAlpha(dark = false, blurred = false))
        assertTrue(ChatFrost.surfaceAlpha(dark = true, blurred = true) < ChatFrost.surfaceAlpha(dark = true, blurred = false))
        assertTrue(ChatFrost.surfaceAlpha(dark = true, blurred = false) > .9f)
        assertTrue(ChatFrost.borderAlpha(dark = false, blurred = false) < ChatFrost.borderAlpha(dark = false, blurred = true))
    }

    private fun action(draft: String, attachment: Boolean, importing: Boolean = false, replyStarted: Boolean = false, sendBlocked: Boolean = false) =
        ChatComposerRules.action(draft, attachment, importing, replyStarted)

    private fun enabled(action: ChatComposerAction, draft: String, attachment: Boolean, importing: Boolean, sendBlocked: Boolean) =
        ChatComposerRules.enabled(action, draft, attachment, importing, sendBlocked, inputAvailable = true)
}
