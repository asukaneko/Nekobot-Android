package com.nekobot.app.ui.screens.characters

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.nekobot.app.R
import com.nekobot.app.ui.theme.NekobotTheme
import org.junit.Rule
import org.junit.Test

class CharacterEditorTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun optionalFieldsAreReachableFromCollapsedSections() {
        compose.setContent { NekobotTheme { CharacterDetailScreen("new") {} } }
        fun label(id: Int) = compose.onNodeWithText(compose.activity.getString(id))

        label(R.string.live_actor_import).assertIsDisplayed()
        label(R.string.character_name_label).assertIsDisplayed()
        for ((section, field) in listOf(
            R.string.character_image_sources to R.string.character_portrait_path_label,
            R.string.character_dialog_settings to R.string.character_first_message_label,
            R.string.character_initial_state to R.string.character_dim_affection
        )) {
            label(field).assertDoesNotExist()
            label(section).performScrollTo().performClick()
            label(field).performScrollTo().assertIsDisplayed()
            label(section).performScrollTo().performClick()
            label(field).assertDoesNotExist()
        }
    }
}
