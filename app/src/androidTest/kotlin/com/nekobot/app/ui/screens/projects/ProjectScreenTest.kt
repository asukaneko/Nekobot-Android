package com.nekobot.app.ui.screens.projects

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.nekobot.app.R
import com.nekobot.app.ServiceContainer
import com.nekobot.app.data.local.db.NekobotDatabase
import com.nekobot.app.ui.theme.NekobotTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class ProjectScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun taskAndMemoryAreSavedFromTheProjectPage() {
        val original = ServiceContainer.prefs.activeDbName
        val profile = "demo-${UUID.randomUUID()}"
        ServiceContainer.switchLocalDb(profile)
        val repo = ServiceContainer.localRepository
        val project = runBlocking { repo.createWorkspaceSet("Demo") }
        try {
            compose.setContent { NekobotTheme { ProjectScreen(project.id, {}, {}) } }
            fun label(id: Int) = compose.activity.getString(id)
            fun click(id: Int) {
                val text = label(id)
                compose.waitUntil(15_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText(text).performClick()
            }
            click(R.string.project_tasks)
            compose.onNodeWithText(label(R.string.project_no_tasks)).assertIsDisplayed()
            compose.onNodeWithText(compose.activity.getString(R.string.project_task_count, 0, 0)).assertDoesNotExist()
            click(R.string.project_new_task)
            compose.onNode(hasSetTextAction()).performTextInput("demo-task")
            click(R.string.project_doing)
            click(R.string.common_save)
            compose.waitUntil(15_000) { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty() }
            compose.onNodeWithText("demo-task").assertIsDisplayed()
            compose.onNodeWithText(label(R.string.project_no_tasks)).assertDoesNotExist()
            compose.onNodeWithText(compose.activity.getString(R.string.project_task_count, 0, 1)).assertIsDisplayed()
            click(R.string.project_settings)
            click(R.string.project_memory)
            compose.onNode(hasSetTextAction()).performTextInput("demo-memory")
            click(R.string.common_save)
            compose.waitUntil(15_000) { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty() }
            val saved = runBlocking { repo.projectOverview(project.id).project }
            assertEquals("demo-memory", saved.memory)
            assertEquals("demo-task", saved.tasks.single().title)
            assertEquals(com.nekobot.app.data.model.ProjectTaskStatus.DOING, saved.tasks.single().status)
        } finally {
            runBlocking { repo.deleteWorkspaceSet(project.id) }
            ServiceContainer.switchLocalDb(original)
            ServiceContainer.prefs.removeDbProfile(profile)
            NekobotDatabase.deleteProfileFile(compose.activity, profile)
        }
    }
}
