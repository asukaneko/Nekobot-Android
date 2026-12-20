package com.nekobot.app.ui.screens.home

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.nekobot.app.R
import com.nekobot.app.data.local.HomeStyle
import com.nekobot.app.ui.theme.NekobotTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class HomeStyleDialogTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun switchingPreviewDoesNotApplyTheLayoutUntilConfirmed() {
        var chosen: HomeStyle? = null
        compose.setContent {
            NekobotTheme { HomeStyleDialog(HomeStyle.MODE_CARDS, { chosen = it }, {}) }
        }
        fun label(id: Int) = compose.onNodeWithText(compose.activity.getString(id))
        label(R.string.home_guide_choose_modes).assertIsSelected()
        label(R.string.home_guide_choose_sessions).performClick()
        label(R.string.home_guide_choose_sessions).assertIsSelected()
        assertNull(chosen)
        label(R.string.common_confirm).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(HomeStyle.SESSIONS, chosen) }
    }
}
