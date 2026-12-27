package com.nekobot.app.ui.screens.chat

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.nekobot.app.R
import com.nekobot.app.data.model.RoleplayScene
import com.nekobot.app.data.model.SceneView
import com.nekobot.app.ui.theme.NekobotTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ChatSceneBarTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun expandEditLockHideAndRestore() {
        val initial = RoleplayScene(values = mapOf("location" to "Area A", "weather" to "Rain"))
        val view = mutableStateOf(SceneView("demo", null, 0, initial, 2))
        compose.setContent {
            NekobotTheme {
                Column {
                    ChatSceneBar(view.value, false, { listOf(RoleplayScene(values = mapOf("location" to "Area B", "time" to "Noon"))) }) {
                        original, updated, done ->
                        view.value = original.copy(scene = updated)
                        done()
                    }
                }
            }
        }
        fun label(id: Int) = compose.activity.getString(id)
        fun action(id: Int, field: Int) = compose.onNodeWithContentDescription(compose.activity.getString(id, label(field)))
        fun edit() = compose.onNodeWithContentDescription(label(R.string.common_edit)).performClick()
        fun save() = compose.onNodeWithText(label(R.string.common_save)).performClick()
        compose.onNodeWithText("Area A", substring = true).performClick()
        compose.onNodeWithText("Rain").assertIsDisplayed()
        edit()
        compose.onAllNodes(hasSetTextAction())[0].performTextReplacement("Area C")
        action(R.string.scene_lock, R.string.scene_location).performClick()
        action(R.string.scene_hide, R.string.scene_weather).performClick()
        save()
        compose.onNodeWithText("Area C").assertIsDisplayed()
        compose.onNodeWithText("Rain").assertDoesNotExist()
        edit()
        compose.onNodeWithText(label(R.string.scene_history)).performClick()
        compose.onNodeWithText(label(R.string.scene_restore)).performClick()
        save()
        compose.onNodeWithText("Noon").assertIsDisplayed()
        compose.runOnIdle { assertEquals("Area C", view.value.scene.values["location"]) }
    }
}
