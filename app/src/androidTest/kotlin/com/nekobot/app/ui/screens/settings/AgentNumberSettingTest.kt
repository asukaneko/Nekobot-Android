package com.nekobot.app.ui.screens.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.nekobot.app.R
import com.nekobot.app.ServiceContainer
import com.nekobot.app.ui.theme.NekobotTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AgentNumberSettingTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun onlyValidConfirmedValuesAreSaved() {
        val prefs = ServiceContainer.prefs
        val original = prefs.agentMaxToolCalls
        fun label(id: Int) = compose.onNodeWithText(compose.activity.getString(id))
        try {
            prefs.agentMaxToolCalls = 150
            compose.setContent { NekobotTheme { AgentSettingsScreen(onBack = {}) } }
            compose.onNode(hasSetTextAction()).assertDoesNotExist()
            label(R.string.agent_settings_max_tool_calls).performClick()
            compose.onNode(hasSetTextAction()).performTextReplacement("1001")
            label(R.string.common_save).assertIsNotEnabled()
            compose.onNode(hasSetTextAction()).performTextReplacement("25")
            label(R.string.common_cancel).performClick()
            compose.waitForIdle()
            assertEquals(150, prefs.agentMaxToolCalls)
            label(R.string.agent_settings_max_tool_calls).performClick()
            compose.onNode(hasSetTextAction()).performTextReplacement("41")
            label(R.string.common_save).performClick()
            compose.onNode(hasSetTextAction()).assertDoesNotExist()
            compose.onNodeWithText("41").assertIsDisplayed()
            assertEquals(41, prefs.agentMaxToolCalls)
        } finally {
            prefs.agentMaxToolCalls = original
        }
    }
}
