package com.nekobot.app.ui.screens.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageMenuMoreActionsTest {
    @Test
    fun moreMenuContainsOnlyMultiselectAndDetailsWhenMetadataExists() {
        assertEquals(listOf(MessageMenuMoreAction.MULTI_SELECT, MessageMenuMoreAction.DETAILS),
            messageMenuMoreActionTypes(hasDetails = true))
    }

    @Test
    fun messageWithoutMetadataStillSupportsMultiselectWithoutEmptyDetails() {
        assertEquals(listOf(MessageMenuMoreAction.MULTI_SELECT),
            messageMenuMoreActionTypes(hasDetails = false))
    }

    @Test
    fun tavernActionsAppearBeforeMultiselectWhenEnabled() {
        assertEquals(
            listOf(
                MessageMenuMoreAction.DIRECTED_REROLL,
                MessageMenuMoreAction.CONTINUE_WRITING,
                MessageMenuMoreAction.MULTI_SELECT,
                MessageMenuMoreAction.DETAILS
            ),
            messageMenuMoreActionTypes(hasDetails = true, canDirectedReroll = true, canContinueWriting = true)
        )
    }

    @Test
    fun tavernActionsOnlyShownForPersistedRoleplayAssistantBubbles() {
        val base = mapOf(
            "sessionMode" to "character",
            "companionMode" to false,
            "sessionCharacterId" to "char-1",
            "isUser" to false,
            "isLocalCommand" to false,
            "isThinkingCard" to false,
            "hasStableId" to true
        )
        fun check(overrides: Map<String, Any?> = emptyMap()): Boolean {
            val m = base + overrides
            return shouldShowTavernBubbleActions(
                sessionMode = m["sessionMode"] as String?,
                companionMode = m["companionMode"] as Boolean?,
                sessionCharacterId = m["sessionCharacterId"] as String?,
                isUser = m["isUser"] as Boolean,
                isLocalCommand = m["isLocalCommand"] as Boolean,
                isThinkingCard = m["isThinkingCard"] as Boolean,
                hasStableId = m["hasStableId"] as Boolean
            )
        }
        assertTrue(check())
        assertFalse(check(mapOf("companionMode" to true)))
        assertFalse(check(mapOf("sessionMode" to "agent")))
        assertFalse(check(mapOf("sessionMode" to "group")))
        assertFalse(check(mapOf("isUser" to true)))
        assertFalse(check(mapOf("isLocalCommand" to true)))
        assertFalse(check(mapOf("isThinkingCard" to true)))
        assertFalse(check(mapOf("hasStableId" to false)))
    }
}
