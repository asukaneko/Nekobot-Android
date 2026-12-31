package com.nekobot.app.ui.screens.chat

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.nekobot.app.R
import com.nekobot.app.data.model.Session
import com.nekobot.app.data.model.UpdateSessionRequest
import com.nekobot.app.ui.theme.NekobotTheme
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import com.nekobot.app.ServiceContainer
import org.junit.Rule
import org.junit.Test

class CharacterChatSettingsUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun plusMenuExposesCharacterSettingsAndSavesOnlyEditedFields() {
        assumeTrue(ServiceContainer.prefs.isLocalMode)
        val initial = Session(id = "demo-chat", sessionMode = "character", userPersona = "demo")
        var lastChange: UpdateSessionRequest? = null
        compose.setContent {
            var session by remember { mutableStateOf(initial) }
            NekobotTheme {
                ModernChatComposer(
                    sessionId = session.id, session = session, isAgentSession = false, skillsEnabled = false,
                    onSend = { _, _, _, _ -> error("设置不应发送消息") },
                    onSaveChatSettings = {
                        lastChange = it
                        session = session.copy(
                            plotMode = it.plotMode ?: session.plotMode,
                            ttsConfig = it.ttsConfig ?: session.ttsConfig,
                            proactiveChat = it.proactiveChat ?: session.proactiveChat,
                            delayReplyEnabled = it.delayReplyEnabled ?: session.delayReplyEnabled
                        )
                    }
                )
            }
        }
        fun label(id: Int) = compose.activity.getString(id)
        fun entry(id: Int) = compose.onNodeWithText(label(id))
        compose.onNodeWithContentDescription(label(R.string.chat_more_actions)).performClick()
        compose.waitUntil(5000) {
            compose.onAllNodesWithText(label(R.string.life_shortcut_settings)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(hasText(label(R.string.life_shortcut_state)) and hasClickAction()).assertIsDisplayed()
        entry(R.string.life_journal).assertDoesNotExist()
        entry(R.string.sessions_detail_delay_reply).assertDoesNotExist()
        entry(R.string.chat_plot_mode).assertDoesNotExist()
        entry(R.string.life_shortcut_persona).assertIsDisplayed().performClick()
        compose.onNodeWithText("demo").performTextReplacement("")
        entry(R.string.common_confirm).performClick()
        compose.runOnIdle { assertEquals(UpdateSessionRequest(userPersona = ""), lastChange) }
        entry(R.string.life_shortcut_settings).performClick()
        entry(R.string.sessions_detail_delay_reply).performClick().assertIsOn()
        entry(R.string.sessions_detail_delay_reply).assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.sessions_detail_delay_reply_seconds, DEFAULT_DELAY_REPLY_SECONDS)).performClick()
        entry(R.string.common_confirm).performClick()
        compose.runOnIdle { assertEquals(UpdateSessionRequest(delayReplyDelaySeconds = DEFAULT_DELAY_REPLY_SECONDS), lastChange) }
        entry(R.string.chat_character_tts).performScrollTo().performClick().assertIsOn()
        entry(R.string.chat_character_voice_options).performScrollTo().performClick()
        compose.waitUntil(5000) {
            compose.onAllNodesWithText(label(R.string.sessions_detail_voice)).fetchSemanticsNodes().isNotEmpty()
        }
        entry(R.string.common_cancel).performClick()
        entry(R.string.chat_character_proactive).performScrollTo().performClick().assertIsOn()
        entry(R.string.chat_character_interval).performScrollTo().performClick()
        entry(R.string.sessions_detail_duration_30m).performClick()
        entry(R.string.common_confirm).performClick()
        compose.runOnIdle { assertEquals(30, lastChange?.proactiveChat?.asJsonObject?.get("interval_minutes")?.asInt) }
        entry(R.string.chat_plot_mode).performScrollTo().performClick().assertIsOn()
        entry(R.string.chat_plot_realtime_sync).assertIsDisplayed()
        entry(R.string.chat_plot_mode).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(plotModeUpdate(false), lastChange) }
    }
}
