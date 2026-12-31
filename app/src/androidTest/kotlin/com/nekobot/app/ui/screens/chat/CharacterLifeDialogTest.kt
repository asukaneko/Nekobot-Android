package com.nekobot.app.ui.screens.chat

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.nekobot.app.R
import com.nekobot.app.ServiceContainer
import com.nekobot.app.data.local.db.LocalSessionEntity
import com.nekobot.app.data.local.db.NekobotDatabase
import com.nekobot.app.data.model.LifeClock
import com.nekobot.app.ui.theme.NekobotTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class CharacterLifeDialogTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun savingManualModeDoesNotAdvanceAndPersistsAcrossReopen() {
        assumeTrue(ServiceContainer.prefs.isLocalMode)
        val id = "demo-" + UUID.randomUUID()
        val db = NekobotDatabase.get(compose.activity, ServiceContainer.prefs.activeDbName)
        val session = LocalSessionEntity(id, "demo", characterId = "demo-role", createdAt = "1", updatedAt = "1")
        val visible = mutableStateOf(true)
        fun label(res: Int) = compose.activity.getString(res)
        fun waitFor(res: Int) {
            val text = label(res)
            compose.waitUntil(15000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        }
        try {
            runBlocking { db.sessionDao().upsert(session) }
            compose.setContent {
                NekobotTheme(darkTheme = false) {
                    if (visible.value) CharacterLifeDialog(id) { visible.value = false }
                }
            }
            waitFor(R.string.life_enable)
            compose.onNodeWithText(label(R.string.life_enable)).performClick()
            compose.onNodeWithText(label(R.string.life_story)).performClick()
            compose.onNodeWithText(label(R.string.life_story_hint)).assertIsDisplayed()
            compose.onNodeWithText(label(R.string.life_manual)).performClick()
            compose.onNodeWithText(label(R.string.life_day)).performClick()
            compose.onNodeWithText(label(R.string.life_advance)).assertIsDisplayed()
            compose.onNodeWithText(label(R.string.common_save)).performClick()
            compose.waitUntil(15000) { !visible.value }
            compose.waitForIdle()
            val settings = runBlocking { requireNotNull(ServiceContainer.unified.readLife(id)) }
            assertTrue(settings.enabled)
            assertEquals(LifeClock.MANUAL, settings.clock)
            assertEquals(0L, settings.manualHours)
            compose.runOnIdle { visible.value = true }
            waitFor(R.string.life_manual)
            compose.onNodeWithText(label(R.string.life_manual)).assertIsSelected()
        } finally {
            runBlocking { db.sessionDao().deleteById(id) }
        }
    }
}
