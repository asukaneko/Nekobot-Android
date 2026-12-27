package com.nekobot.app.ui.screens.chat

import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.nekobot.app.data.model.Session
import org.junit.Assert.*
import org.junit.Test

class CharacterChatSettingsTest {
    private val session = Session(id = "demo-session", sessionMode = "character")

    @Test fun menuFollowsSessionCapabilities() {
        assertTrue(session.hasCharacterChatSettings())
        assertTrue(session.canConfigureDelay(local = true))
        assertFalse(session.canConfigureDelay(local = false))
        val agent = session.copy(sessionMode = "agent")
        assertFalse(agent.hasCharacterChatSettings())
        assertTrue(agent.copy(inheritCharacter = true).canConfigureDelay(local = true))
        assertFalse(session.copy(companionMode = true).hasCharacterChatSettings())
        assertFalse(session.copy(sessionMode = "group").hasCharacterChatSettings())
        assertFalse(session.copy(readOnly = true).hasCharacterChatSettings())
        assertFalse(session.copy(id = null).hasCharacterChatSettings())
        val legacy = session.copy(sessionMode = null, characterId = "demo-character")
        assertTrue(legacy.hasCharacterChatSettings())
        assertFalse(legacy.canConfigureDelay(local = true))
    }

    @Test fun togglingVoicePreservesModelVoiceAndExtraSettingsWithoutMutatingOriginal() {
        val configured = session.copy(ttsConfig = JsonObject().apply {
            addProperty("enabled", true)
            addProperty("model_id", "demo-model")
            addProperty("voice", "demo-voice")
            addProperty("speed", 1.2)
        })
        val changed = configured.ttsSettings(enabled = false)
        assertTrue(configured.ttsOn)
        assertFalse(changed["enabled"].asBoolean)
        assertEquals("demo-model", changed["model_id"].asString)
        assertEquals("demo-voice", changed["voice"].asString)
        assertEquals(1.2, changed["speed"].asDouble, 0.001)
    }

    @Test fun proactiveChatKeepsItsIntervalAndHandlesMissingSettings() {
        val blank = session.copy(ttsConfig = JsonNull.INSTANCE, proactiveChat = JsonNull.INSTANCE)
        assertFalse(blank.ttsOn)
        assertFalse(blank.proactiveOn)
        assertEquals(60, blank.proactiveMinutes)
        val configured = session.copy(proactiveChat = blank.proactiveSettings(enabled = true, minutes = 120))
        val changed = configured.proactiveSettings(enabled = false)
        assertTrue(configured.proactiveOn)
        assertEquals(120, changed["interval_minutes"].asInt)
        assertFalse(changed["enabled"].asBoolean)
    }

    @Test fun turningPlotOffClearsTimeSyncWithoutChangingTheStory() {
        val request = plotModeUpdate(false)
        assertEquals(false, request.plotMode)
        assertEquals(false, request.plotRealTimeSync)
        assertNull(request.plotOutline)
        assertNull(request.plotChoiceStyle)
        assertNull(request.userPersona)
    }
}
