package com.nekobot.app.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/**
 * 工作集文件来源索引：会话换工作集时只带走自己带进来的文件。
 */
class WorkspaceSetProvenanceTest {

    @Test
    fun aSecondSessionCannotClaimAnotherSessionsFile() {
        val files = Files.createTempDirectory("workset-owner").toFile()
        try {
            val index = WorkspaceSetProvenance
            index.record(files, "demo-set", "demo-a", listOf("draft.txt"))
            index.record(files, "demo-set", "demo-b", listOf("draft.txt"))
            index.rename(files, "demo-set", "draft.txt", "final.txt")
            assertTrue(index.ownedPaths(files, "demo-set", "demo-b").isEmpty())
            assertEquals(listOf("final.txt"), index.ownedPaths(files, "demo-set", "demo-a"))
            index.forget(files, "demo-set", "final.txt")
            assertTrue(index.ownedPaths(files, "demo-set", "demo-a").isEmpty())
        } finally {
            files.deleteRecursively()
        }
    }

    @Test
    fun recordsAndTakesOwnedPaths() {
        val filesDir = Files.createTempDirectory("nekobot-provenance").toFile()
        try {
            WorkspaceSetProvenance.record(filesDir, "set-a", "session-1", listOf("a.txt", "docs/b.md"))
            WorkspaceSetProvenance.record(filesDir, "set-a", "session-2", listOf("c.txt"))
            // 重复记录不会产生重复条目
            WorkspaceSetProvenance.record(filesDir, "set-a", "session-1", listOf("a.txt"))

            assertEquals(listOf("a.txt", "docs/b.md"), WorkspaceSetProvenance.takeOwned(filesDir, "set-a", "session-1"))
            // 取走之后不再属于该会话，其他会话不受影响
            assertTrue(WorkspaceSetProvenance.takeOwned(filesDir, "set-a", "session-1").isEmpty())
            assertEquals(listOf("c.txt"), WorkspaceSetProvenance.takeOwned(filesDir, "set-a", "session-2"))
        } finally {
            filesDir.deleteRecursively()
        }
    }

    @Test
    fun renameMovesOwnershipIncludingChildren() {
        val filesDir = Files.createTempDirectory("nekobot-provenance-rename").toFile()
        try {
            WorkspaceSetProvenance.record(
                filesDir, "set-a", "session-1",
                listOf("docs/a.md", "docs/b.md", "keep.txt")
            )

            WorkspaceSetProvenance.rename(filesDir, "set-a", "docs", "notes")

            assertEquals(
                listOf("keep.txt", "notes/a.md", "notes/b.md"),
                WorkspaceSetProvenance.takeOwned(filesDir, "set-a", "session-1")
            )
        } finally {
            filesDir.deleteRecursively()
        }
    }

    @Test
    fun forgetSessionDropsOnlyThatSessionEntries() {
        val filesDir = Files.createTempDirectory("nekobot-provenance-forget").toFile()
        try {
            WorkspaceSetProvenance.record(filesDir, "set-a", "session-1", listOf("a.txt"))
            WorkspaceSetProvenance.record(filesDir, "set-b", "session-1", listOf("b.txt"))
            WorkspaceSetProvenance.record(filesDir, "set-a", "session-2", listOf("c.txt"))

            WorkspaceSetProvenance.forgetSession(filesDir, "session-1")

            assertTrue(WorkspaceSetProvenance.takeOwned(filesDir, "set-a", "session-1").isEmpty())
            assertTrue(WorkspaceSetProvenance.takeOwned(filesDir, "set-b", "session-1").isEmpty())
            assertEquals(listOf("c.txt"), WorkspaceSetProvenance.takeOwned(filesDir, "set-a", "session-2"))
        } finally {
            filesDir.deleteRecursively()
        }
    }

    @Test
    fun leavingWorksetMovesOnlyOwnedFiles() {
        val filesDir = Files.createTempDirectory("nekobot-provenance-move").toFile()
        try {
            val shared = filesDir.resolve("worksets/set-a").apply {
                mkdirs()
                resolve("mine.txt").writeText("我的文件")
                resolve("theirs.txt").writeText("别人的文件")
            }
            shared.resolve("docs").apply {
                mkdirs()
                resolve("mine.md").writeText("我的文档")
                resolve("theirs.md").writeText("别人的文档")
            }
            val own = filesDir.resolve("workspace/session-1").apply { mkdirs() }

            WorkspaceSetProvenance.record(
                filesDir, "set-a", "session-1",
                listOf("mine.txt", "docs/mine.md")
            )

            val owned = WorkspaceSetProvenance.takeOwned(filesDir, "set-a", "session-1")
            WorkspaceSetMerge.movePaths(shared, own, owned)

            // 自己的文件被搬走
            assertFalse(shared.resolve("mine.txt").exists())
            assertFalse(shared.resolve("docs/mine.md").exists())
            assertEquals("我的文件", own.resolve("mine.txt").readText())
            assertEquals("我的文档", own.resolve("docs/mine.md").readText())
            // 别人的文件留在工作集里
            assertEquals("别人的文件", shared.resolve("theirs.txt").readText())
            assertEquals("别人的文档", shared.resolve("docs/theirs.md").readText())
            // 子目录还有别人的文件，所以不能删掉整个目录
            assertTrue(shared.resolve("docs").isDirectory)
        } finally {
            filesDir.deleteRecursively()
        }
    }

    @Test
    fun recordForRootIgnoresNonWorksetWorkspaces() {
        val filesDir = Files.createTempDirectory("nekobot-provenance-root").toFile()
        try {
            val plain = filesDir.resolve("workspace/session-1").apply { mkdirs() }
            WorkspaceSetProvenance.recordForRoot(plain, "session-1", "a.txt")

            val worksetRoot = filesDir.resolve("worksets/set-a").apply { mkdirs() }
            WorkspaceSetProvenance.recordForRoot(worksetRoot, "session-1", "b.txt")

            assertTrue(WorkspaceSetProvenance.takeOwned(filesDir, "set-a", "session-1").contains("b.txt"))
        } finally {
            filesDir.deleteRecursively()
        }
    }
}
