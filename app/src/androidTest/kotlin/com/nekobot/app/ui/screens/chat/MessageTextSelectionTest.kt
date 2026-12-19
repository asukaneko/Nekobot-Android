package com.nekobot.app.ui.screens.chat

import android.content.ClipboardManager
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import com.nekobot.app.ServiceContainer
import com.nekobot.app.data.local.db.LocalMessageEntity
import com.nekobot.app.data.local.db.LocalSessionEntity
import com.nekobot.app.data.local.db.NekobotDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class MessageTextSelectionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val body = "red green blue"
    private val handles = SemanticsMatcher("文字选择手柄") { node ->
        node.config.any { it.key.name == "SelectionHandleInfo" }
    }

    private fun inChat(role: String, check: () -> Unit) {
        val db = NekobotDatabase.get(compose.activity, ServiceContainer.prefs.activeDbName)
        val id = "selection-${UUID.randomUUID()}"
        val time = "2026-01-01T12:00:00"
        runBlocking {
            db.sessionDao().upsert(LocalSessionEntity(id, "选区测试", createdAt = time, updatedAt = time))
            db.messageDao().upsert(LocalMessageEntity(
                "$id-example", id, role, "red **green** blue<||>other segment",
                timestamp = "1", createdAt = time
            ))
        }
        try {
            compose.setContent { MaterialTheme { ChatScreen(id, onBack = {}) } }
            compose.waitUntil(15000) {
                compose.onAllNodesWithText(body).fetchSemanticsNodes().isNotEmpty()
            }
            check()
        } finally {
            runBlocking { db.sessionDao().deleteById(id) }
        }
    }

    private fun selectWord(): TextLayoutResult {
        val node = compose.onNodeWithText(body)
        val layouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        node.performTouchInput { longClick(layout.getBoundingBox(body.indexOf('e', startIndex = 4)).center) }
        awaitMenu()
        return layout
    }

    private fun awaitMenu() {
        compose.waitUntil(8000) {
            compose.onAllNodesWithTag("message-action-copy").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("message-action-copy").assertIsEnabled()
        compose.onAllNodes(handles, useUnmergedTree = true).assertCountEquals(2)
    }

    private fun copyAndCheck(expected: String) {
        compose.onNodeWithTag("message-action-copy").performTouchInput { click() }
        compose.onNodeWithTag("message-action-popup").assertDoesNotExist()
        compose.onAllNodes(handles, useUnmergedTree = true).assertCountEquals(0)
        compose.runOnIdle {
            val clipboard = requireNotNull(compose.activity.getSystemService(ClipboardManager::class.java))
            assertEquals(expected, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
        }
    }

    @Test fun copyOnlyHighlightedWordFromFormattedReply() = inChat("assistant") {
        selectWord()
        copyAndCheck("green")
    }

    @Test fun adjustBothHandlesWhileMenuIsOpen() = inChat("user") {
        val width = selectWord().size.width.toFloat()
        for (left in listOf(false, true)) {
            val nodes = compose.onAllNodes(handles, useUnmergedTree = true)
            val positions = nodes.fetchSemanticsNodes().map { it.positionOnScreen.x }
            val index = if ((positions[0] < positions[1]) == left) 0 else 1
            nodes[index].performTouchInput {
                swipe(center, center + Offset(if (left) -width else width, 0f))
            }
            awaitMenu()
        }
        copyAndCheck(body)
    }

    @Test fun dismissAndSwitchToMessageSelection() = inChat("assistant") {
        selectWord()
        compose.onNodeWithText("other segment").performTouchInput { click() }
        compose.onNodeWithTag("message-action-popup").assertDoesNotExist()
        compose.onAllNodes(handles, useUnmergedTree = true).assertCountEquals(0)
        selectWord()
        compose.onNodeWithTag("message-action-more").performClick()
        compose.onNodeWithTag("message-action-multiselect").performClick()
        compose.onNodeWithText(body).performTouchInput { longClick() }
        compose.onNodeWithTag("message-action-popup").assertDoesNotExist()
        compose.onAllNodes(handles, useUnmergedTree = true).assertCountEquals(0)
    }

    @Test fun selectAllIsLimitedToThePressedBubble() = inChat("assistant") {
        selectWord()
        compose.onNodeWithTag("message-action-more").performClick()
        compose.onNodeWithTag("message-action-select-all").performClick()
        awaitMenu()
        copyAndCheck(body)
    }
}
