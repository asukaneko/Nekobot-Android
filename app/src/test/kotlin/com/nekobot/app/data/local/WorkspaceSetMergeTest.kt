package com.nekobot.app.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** 工作集合并：同名文件保留两者，绝不覆盖工作集里已有的文件。 */
class WorkspaceSetMergeTest {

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
