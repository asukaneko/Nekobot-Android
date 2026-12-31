package com.nekobot.app.ui.screens.chat

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.nekobot.app.R
import com.nekobot.app.ServiceContainer
import com.nekobot.app.data.local.db.LocalCharacterEntity
import com.nekobot.app.data.local.db.LocalSessionEntity
import com.nekobot.app.data.local.db.NekobotDatabase
import com.nekobot.app.data.local.toSession
import com.nekobot.app.data.model.UpdateSessionRequest
import com.nekobot.app.data.repository.Resource
import com.nekobot.app.ui.theme.NekobotTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.UUID

class PersonaMacrosUiTest {
    // 让数据库查询返回后的界面更新由测试时钟调度。
    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>(
        effectContext = kotlinx.coroutines.test.StandardTestDispatcher()
    )

    @Test fun editAndClearDetectedFields() {
        assumeTrue(ServiceContainer.prefs.isLocalMode)
        val id = "demo-" + UUID.randomUUID()
        val role = "role-" + UUID.randomUUID()
        val db = NekobotDatabase.get(compose.activity, ServiceContainer.prefs.activeDbName)
        val card = LocalCharacterEntity(role, "Demo", description = "{{ User }} {{char}} {{user}}",
            alternateGreetings = """["{{故乡}}"]""", createdAt = "1", updatedAt = "1")
        val row = LocalSessionEntity(id, "demo", characterId = role, createdAt = "1", updatedAt = "1",
            userPersona = "喜欢清晨写生，随身带着速写本。")
        val arguments = InstrumentationRegistry.getArguments()
        var change: UpdateSessionRequest? = null
        fun label(res: Int) = compose.activity.getString(res)
        fun open() {
            compose.waitUntil(15000) { compose.activity.hasWindowFocus() }
            compose.onNodeWithText(label(R.string.life_shortcut_persona)).assertIsDisplayed()
                .performClick()
            compose.waitUntil(15000) {
                compose.onAllNodesWithText(label(R.string.persona_macro_user)).fetchSemanticsNodes().isNotEmpty()
            }
        }
        try {
            runBlocking {
                db.characterDao().upsert(card)
                db.sessionDao().upsert(row)
                assertTrue(ServiceContainer.unified.getCharacter(role) is Resource.Success)
            }
            val session = androidx.compose.runtime.mutableStateOf(row.toSession())
            compose.setContent {
                NekobotTheme(darkTheme = arguments.getString("dark") == "true") {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CharacterChatSettingsPanel(session.value, true) { change = it }
                    }
                }
            }
            open()
            compose.onNodeWithText("{{char}}").assertDoesNotExist()
            compose.onNodeWithText(label(R.string.persona_macro_user)).assertIsDisplayed().performTextReplacement("Demo")
            compose.onNodeWithText("{{故乡}}").performTextReplacement("海边小镇")
            compose.onNodeWithText(label(R.string.common_confirm)).performClick()
            compose.waitForIdle()
            val saved = runBlocking { ServiceContainer.unified.updateSession(id, requireNotNull(change)) }
            assertTrue(saved is Resource.Success)
            val refreshed = runBlocking { requireNotNull(db.sessionDao().getById(id)).toSession() }
            assertEquals(mapOf("user" to "Demo", "故乡" to "海边小镇"), refreshed.personaMacros)
            assertEquals(row.userPersona, refreshed.userPersona)
            compose.runOnIdle { session.value = refreshed }
            open()
            compose.onNodeWithText("Demo").assertIsDisplayed()
            compose.onNodeWithText("海边小镇").assertIsDisplayed()
            if (arguments.getString("captureJournal") == "true") {
                compose.waitForIdle()
                val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
                automation.waitForIdle(650, 5000)
                val shot = requireNotNull(automation.takeScreenshot())
                File(compose.activity.cacheDir, "demo-macros.png").outputStream().use {
                    shot.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
                shot.recycle()
            }
            compose.onNodeWithText(label(R.string.sessions_detail_plot_outline_clear)).performScrollTo().performClick()
            compose.onNodeWithText(label(R.string.common_confirm)).performClick()
            compose.waitForIdle()
            assertEquals(emptyMap<String, String>(), change?.personaMacros)
            runBlocking {
                ServiceContainer.unified.updateSession(id, requireNotNull(change))
                assertNull(db.sessionDao().getById(id)?.personaMacros)
                assertEquals(card, db.characterDao().getById(role))
            }
        } finally {
            runBlocking {
                db.sessionDao().deleteById(id)
                db.characterDao().deleteById(role)
            }
        }
    }
}
