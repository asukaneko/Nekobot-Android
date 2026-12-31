package com.nekobot.app.ui.screens.chat

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.google.gson.JsonObject
import com.nekobot.app.R
import com.nekobot.app.ServiceContainer
import com.nekobot.app.data.local.db.CharacterLifeEntity
import com.nekobot.app.data.local.db.LocalCharacterMemoryEntity
import com.nekobot.app.data.local.db.LocalSessionEntity
import com.nekobot.app.data.local.db.NekobotDatabase
import com.nekobot.app.data.local.toSession
import com.nekobot.app.ui.theme.NekobotTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.UUID

class CharacterLifeJournalTest {
    // 让数据库查询返回后的界面更新由测试时钟调度。
    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>(
        effectContext = kotlinx.coroutines.test.StandardTestDispatcher()
    )

    @Test fun journalAndSettingsAreSeparateFromShortcuts() {
        assumeTrue(ServiceContainer.prefs.isLocalMode)
        val id = "demo-" + UUID.randomUUID()
        val role = "demo-role"
        val db = NekobotDatabase.get(compose.activity, ServiceContainer.prefs.activeDbName)
        val session = LocalSessionEntity(id, "demo", characterId = role, characterName = "示例角色",
            createdAt = "1", updatedAt = "1", plotMode = true, delayReplyEnabled = true,
            ttsConfig = """{"enabled":true}""", proactiveChat = """{"enabled":true}""")
        val arguments = InstrumentationRegistry.getArguments()
        val dark = arguments.getString("dark") == "true"
        val context = compose.activity
        fun label(res: Int) = context.getString(res)
        fun waitFor(res: Int) {
            val text = label(res)
            compose.waitUntil(15000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        }
        fun capture(name: String) {
            if (arguments.getString("captureJournal") != "true") return
            compose.waitForIdle()
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            // 仅导出预览时等系统窗口转场完成，避免截图停在前一帧。
            InstrumentationRegistry.getInstrumentation().uiAutomation.waitForIdle(650, 5000)
            val shot = requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
            File(compose.activity.cacheDir, "demo-$name.png").outputStream().use {
                shot.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            shot.recycle()
        }
        try {
            val fields = JsonObject().apply {
                addProperty("activity", "为新画册挑选封面")
                addProperty("routine", "清晨去公园写生，下午在工作室整理画稿。")
                addProperty("shortGoal", "画完街角的四季")
                addProperty("longGoal", "办一场小型插画展")
                addProperty("hobbies", "水彩、旧书、观鸟")
                addProperty("promise", "周末一起去看展览")
            }
            runBlocking {
                db.sessionDao().upsert(session)
                db.characterLifeDao().save(CharacterLifeEntity(id, role, enabled = true, fields = fields.toString()))
                suspend fun record(date: String, title: String, text: String) {
                    db.memoryDao().upsert(LocalCharacterMemoryEntity(
                        UUID.randomUUID().toString(), role, "demo-user", "long", category = "life_sim",
                        title = "demo", summary = title, content = "[$date] $text", importance = 5,
                        createdAt = date.replace(' ', 'T'), conversationId = id
                    ))
                }
                record("2026-05-16 17:30", "收集颜色", "把傍晚的云调成三种颜色，记在了速写本上。")
                record("2026-05-17 08:20", "晨间写生", "公园里的木椅还沾着露水。站在树下画了几笔，一只小鸟落在了画架边。")
                record("2026-05-17 14:15", "为新画册挑选封面", "从一叠画稿里选出两张。一张是盛开的花，另一张只有一扇半开的窗。想了很久，还是把那扇窗留在了最上面。")
            }
            compose.setContent {
                NekobotTheme(darkTheme = dark) {
                    ModernChatComposer(
                        sessionId = id, session = session.toSession(), isAgentSession = false, skillsEnabled = false,
                        onSend = { _, _, _, _ -> error("阅读不应发送消息") }
                    )
                }
            }
            compose.onNodeWithContentDescription(label(R.string.chat_more_actions)).performClick()
            waitFor(R.string.life_journal)
            compose.onNodeWithText(label(R.string.chat_plot_mode)).assertDoesNotExist()
            capture("shortcuts")
            compose.onNodeWithText(label(R.string.life_journal)).performClick()
            waitFor(R.string.life_timeline)
            compose.onNodeWithText("14:15").assertIsDisplayed()
            capture("journal")
            compose.onNodeWithText(label(R.string.life_profile)).performClick()
            compose.onNodeWithText("画完街角的四季").assertIsDisplayed()
            capture("profile")
            compose.onNodeWithContentDescription(label(R.string.common_back)).performClick()
            compose.onNodeWithText(label(R.string.life_shortcut_settings)).performClick()
            waitFor(R.string.life_settings)
            capture("settings")
            compose.onNodeWithText(label(R.string.chat_character_interval)).performScrollTo().assertIsDisplayed()
        } finally {
            runBlocking {
                db.memoryDao().deleteByCharacterCategoryAndConversation(role, "life_sim", id)
                db.sessionDao().deleteById(id)
            }
        }
    }
}
