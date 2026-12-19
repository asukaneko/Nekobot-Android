package com.nekobot.app.data.local

import com.nekobot.app.data.local.ai.SessionToolRegistry
import com.nekobot.app.data.local.ai.ToolSetModeCatalog
import com.nekobot.app.data.model.ProjectTask
import com.nekobot.app.data.model.ProjectTaskStatus
import com.nekobot.app.data.model.WorkspaceProject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class WorkspaceProjectTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun legacyAndSharedPrompt() {
        assertEquals(WorkspaceProject(), WorkspaceProjectData.decode(null))
        val project = WorkspaceProject(memory = "demo-memory", tasks = listOf(
            ProjectTask("1", "demo-active", ProjectTaskStatus.DOING),
            ProjectTask("2", "demo-closed", ProjectTaskStatus.DONE)
        ), tools = ToolSetModeCatalog.builtinModes().first())
        assertEquals(project, WorkspaceProjectData.decode(WorkspaceProjectData.encode(project)))
        val prompt = WorkspaceProjectData.prompt("demo-context", project)
        assertTrue(prompt.contains("demo-context"))
        assertTrue(prompt.contains("demo-memory"))
        assertTrue(prompt.contains("demo-active"))
        assertFalse(prompt.contains("demo-closed"))
    }

    @Test
    fun projectToolModeSupportsOverridesAndResetIncludingDynamicTools() {
        val minimal = ToolSetModeCatalog.builtinModes().first { it.id == ToolSetModeCatalog.MINIMAL_MODE_ID }
        val saved = mutableMapOf<String, Set<String>>()
        val touched = mutableMapOf<String, Set<String>>()
        val registry = SessionToolRegistry(
            loadEnabled = saved::get, saveEnabled = { id, tools -> saved[id] = tools },
            clearEnabled = { saved.remove(it) }, loadTouchedCategories = touched::get,
            saveTouchedCategories = { id, values -> touched[id] = values },
            loadProjectMode = { if (it == "member") minimal else null }
        )
        assertFalse(registry.isToolEnabled("member", "file_write"))
        assertTrue(registry.isToolEnabled("other", "file_write"))
        assertFalse(registry.dynamicCategoriesDefaultOn("member"))
        registry.setToolEnabled("member", "file_write", true)
        assertTrue(registry.isToolEnabled("member", "file_write"))
        assertFalse(registry.dynamicCategoriesDefaultOn("member"))
        registry.resetToAll("member")
        assertFalse(registry.isToolEnabled("member", "file_write"))
    }

    @Test
    fun restoreSavesCurrentCopyAndRejectsCorruptionAndSymlinks() {
        val root = temp.newFolder("worksets", "demo")
        val file = root.resolve("docs/sample.txt").apply { parentFile.mkdirs() }
        file.writeText("first")
        ProjectFileHistory.capture(root, file)
        ProjectFileHistory.capture(root, file)
        val version = ProjectFileHistory.list(root).single()
        file.writeText("second")
        ProjectFileHistory.restore(root, version.id)
        assertEquals("first", file.readText())
        val previous = ProjectFileHistory.list(root)[1]
        ProjectFileHistory.restore(root, previous.id)
        assertEquals("second", file.readText())
        val outside = temp.newFolder("other")
        file.parentFile.deleteRecursively()
        Files.createSymbolicLink(file.parentFile.toPath(), outside.toPath())
        assertTrue(runCatching { ProjectFileHistory.restore(root, version.id) }.isFailure)
        assertFalse(outside.resolve("sample.txt").exists())
        Files.delete(file.parentFile.toPath())
        val meta = File(WorkspaceSetProvenance.indexDirectory(temp.root), "demo")
        meta.resolve(version.id).appendText("damaged")
        assertTrue(runCatching { ProjectFileHistory.restore(root, version.id) }.isFailure)
        assertFalse(file.exists())
    }

    @Test
    fun commandDeletionCanBeRecoveredAndDoesNotCrossProjects() {
        val root = temp.newFolder("worksets", "demo")
        val file = root.resolve("sample.txt").apply { writeText("original") }
        val before = ProjectFileHistory.beforeCommand(root)
        file.delete()
        ProjectFileHistory.afterCommand(root, before)
        val versions = ProjectFileHistory.list(root)
        assertTrue(versions.first().deleted)
        val entry = versions.last()
        assertTrue(WorkspaceArchiveScope(emptySet(), setOf("demo")).includes("workset_provenance", "demo/${entry.id}"))
        assertFalse(WorkspaceArchiveScope(emptySet(), setOf("other")).includes("workset_provenance", "demo/${entry.id}"))
        ProjectFileHistory.restore(root, entry.id)
        assertEquals("original", file.readText())
        assertTrue(ProjectFileHistory.list(temp.newFolder("worksets", "other")).isEmpty())
    }
}
