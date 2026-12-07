package com.nekobot.app.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** 工作集目录解析与成员标记：会话加入工作集后工作区指向共享目录。 */
class LocalWorkspaceStorageWorksetTest {

    @Test
    fun sessionInWorksetResolvesToSharedDirectory() {
        val filesDir = Files.createTempDirectory("nekobot-workset-resolve").toFile()
        try {
            val own = LocalWorkspaceStorage.resolve(filesDir, "session-1")
            assertTrue(own?.isDirectory == true)

            assertTrue(LocalWorkspaceStorage.bindSession(filesDir, "session-1", "set-1"))
            val shared = LocalWorkspaceStorage.resolve(filesDir, "session-1")

            assertEquals(
                filesDir.resolve("worksets/set-1").canonicalFile,
                shared?.canonicalFile
            )
            assertEquals("set-1", LocalWorkspaceStorage.workspaceSetIdOfSession(filesDir, "session-1"))

            // 两个成员会话看到同一个目录
            assertTrue(LocalWorkspaceStorage.bindSession(filesDir, "session-2", "set-1"))
            assertEquals(
                LocalWorkspaceStorage.resolve(filesDir, "session-1")?.canonicalFile,
                LocalWorkspaceStorage.resolve(filesDir, "session-2")?.canonicalFile
            )

            // 解除标记后回到自己的工作区
            assertTrue(LocalWorkspaceStorage.bindSession(filesDir, "session-1", null))
            assertNull(LocalWorkspaceStorage.workspaceSetIdOfSession(filesDir, "session-1"))
            assertEquals(
                filesDir.resolve("workspace/session-1").canonicalFile,
                LocalWorkspaceStorage.resolve(filesDir, "session-1")?.canonicalFile
            )
        } finally {
            filesDir.deleteRecursively()
        }
    }

    @Test
    fun rejectsUnsafeWorksetIds() {
        val filesDir = Files.createTempDirectory("nekobot-workset-unsafe").toFile()
        try {
            assertNull(LocalWorkspaceStorage.resolveWorkspaceSet(filesDir, "../outside"))
            assertFalse(filesDir.resolve("outside").exists())
            assertFalse(LocalWorkspaceStorage.bindSession(filesDir, "session-1", "../outside"))
            assertNull(LocalWorkspaceStorage.workspaceSetIdOfSession(filesDir, "../outside"))
            assertTrue(LocalWorkspaceStorage.resolveWorkspaceSet(filesDir, "safe-set")?.isDirectory == true)
        } finally {
            filesDir.deleteRecursively()
        }
    }
}
