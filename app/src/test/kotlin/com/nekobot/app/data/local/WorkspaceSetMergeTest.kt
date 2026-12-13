package com.nekobot.app.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** 工作集合并：同名文件保留两者，绝不覆盖工作集里已有的文件。 */
class WorkspaceSetMergeTest {

    @Test
    fun failedCopyForSecondMemberCanRollBackTheWholeBatch() {
        val root = Files.createTempDirectory("workset-copy-failure").toFile()
        try {
            val shared = root.resolve("shared").apply { mkdirs() }
            shared.resolve("docs").mkdirs()
            shared.resolve("docs/data.txt").writeText("data")
            val first = root.resolve("first").apply { mkdirs() }
            val second = root.resolve("second").apply { mkdirs() }
            second.resolve("docs").writeText("existing file")
            val batch = WorkspaceSetMerge.CopyBatch()
            batch.copyInto(shared, first)
            org.junit.Assert.assertThrows(IllegalStateException::class.java) { batch.copyInto(shared, second) }
            batch.rollback()
            assertFalse(first.resolve("docs").exists())
            assertEquals("existing file", second.resolve("docs").readText())
            assertEquals("data", shared.resolve("docs/data.txt").readText())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun archiveScopeIncludesOnlyCurrentWorksetsAndTheirIndexes() {
        val scope = WorkspaceArchiveScope(setOf("demo-session"), setOf("demo-set"))
        assertTrue(scope.includes("workspace", "demo-session/file.txt"))
        assertTrue(scope.includes("workspace", "shared/file.txt"))
        assertTrue(scope.includes(WorkspaceArchiveScope.SETS_ROOT, "demo-set/file.txt"))
        assertTrue(scope.includes(WorkspaceArchiveScope.PROVENANCE_ROOT, "demo-set.json"))
        assertFalse(scope.includes(WorkspaceArchiveScope.SETS_ROOT, ".members/demo-session"))
        assertFalse(scope.includes(WorkspaceArchiveScope.SETS_ROOT, "other-set/file.txt"))
        assertFalse(scope.includes(WorkspaceArchiveScope.PROVENANCE_ROOT, "other-set.json"))
    }

    @Test
    fun movesFilesAndKeepsBothOnNameConflict() {
        val root = Files.createTempDirectory("nekobot-merge").toFile()
        try {
            val source = root.resolve("session").apply {
                mkdirs()
                resolve("plan.md").writeText("会话自己的版本")
                resolve("only-source.txt").writeText("只在这个会话里")
            }
            source.resolve("docs").apply {
                mkdirs()
                resolve("plan.md").writeText("子目录里的同名文件")
            }
            val target = root.resolve("workset").apply {
                mkdirs()
                resolve("plan.md").writeText("工作集里已有")
                resolve("only-target.txt").writeText("工作集独有")
            }

            val moved = WorkspaceSetMerge.moveInto(source, target)

            // plan.md、only-source.txt、docs/plan.md
            assertEquals(3, moved.size)
            assertTrue("plan (2).md" in moved)
            assertTrue("only-source.txt" in moved)
            assertTrue("docs/plan.md" in moved)
            // 工作集原有内容不被覆盖，新来的同名文件改名保留
            assertEquals("工作集里已有", target.resolve("plan.md").readText())
            assertEquals("会话自己的版本", target.resolve("plan (2).md").readText())
            assertEquals("只在这个会话里", target.resolve("only-source.txt").readText())
            assertEquals("工作集独有", target.resolve("only-target.txt").readText())
            // 子目录结构保留，同名冲突同样保留两者
            assertEquals("子目录里的同名文件", target.resolve("docs/plan.md").readText())
            // 源文件已移动
            assertFalse(source.resolve("plan.md").exists())
            assertFalse(source.resolve("only-source.txt").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun copyIntoKeepsSourceFiles() {
        val root = Files.createTempDirectory("nekobot-merge-copy").toFile()
        try {
            val source = root.resolve("workset").apply {
                mkdirs()
                resolve("shared.txt").writeText("共享内容")
            }
            val target = root.resolve("session").apply { mkdirs() }

            val copied = WorkspaceSetMerge.copyInto(source, target)

            assertEquals(1, copied.size)
            assertEquals("shared.txt", copied.single())
            assertEquals("共享内容", target.resolve("shared.txt").readText())
            assertTrue(source.resolve("shared.txt").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun uniqueFileCountsUpwardsUntilFree() {
        val root = Files.createTempDirectory("nekobot-merge-name").toFile()
        try {
            root.resolve("a.txt").writeText("1")
            root.resolve("a (2).txt").writeText("2")
            assertEquals("a (3).txt", WorkspaceSetMerge.uniqueFile(root, "a.txt").name)
            assertEquals("README (2)", WorkspaceSetMerge.uniqueFile(root, "README").name)
        } finally {
            root.deleteRecursively()
        }
    }
}
