package io.github.yulbax.erkin.desktop

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SandboxDataMoveTest {
    private val root = Files.createTempDirectory("erkin-move").toFile()
    private val dir = File(root, "share").apply { mkdirs() }
    private val sandbox = File(root, "sandbox").apply { mkdirs() }

    @After
    fun cleanup() {
        root.deleteRecursively()
    }

    @Test
    fun sandboxDataMovesOutAndTheSandboxCopyIsGone() {
        listOf("erkin.db", "erkin.db-wal", "erkin.db-shm", "device-id", "language", "instance.lock").forEach { File(sandbox, it).writeText(it) }
        File(sandbox, "core").mkdirs()
        File(sandbox, "core/cache.db").writeText("cache")

        SandboxDataMove.into(dir, sandbox, "2026-12-11")

        listOf("erkin.db", "erkin.db-wal", "device-id", "language").forEach { assertEquals(it, File(dir, it).readText()) }
        assertEquals("cache", File(dir, "core/cache.db").readText())
        assertFalse(File(dir, "erkin.db-shm").exists())
        assertFalse(File(dir, "instance.lock").exists())
        assertFalse(sandbox.exists())
    }

    @Test
    fun existingDataIsKeptAsABackupAndTheSandboxWins() {
        File(dir, "erkin.db").writeText("old")
        File(dir, "device-id").writeText("old-id")
        File(sandbox, "erkin.db").writeText("current")

        SandboxDataMove.into(dir, sandbox, "2026-12-11")

        assertEquals("current", File(dir, "erkin.db").readText())
        assertFalse(File(dir, "device-id").exists())
        assertEquals("old", File(dir, "backup-2026-12-11/erkin.db").readText())
        assertEquals("old-id", File(dir, "backup-2026-12-11/device-id").readText())
    }

    @Test
    fun nothingMovesOutsideASandboxOrWithoutASandboxDatabase() {
        File(dir, "erkin.db").writeText("own")
        File(sandbox, "device-id").writeText("sandbox")

        SandboxDataMove.into(dir, null, "2026-12-11")
        SandboxDataMove.into(dir, sandbox, "2026-12-11")

        assertEquals("own", File(dir, "erkin.db").readText())
        assertFalse(File(dir, "device-id").exists())
        assertEquals("sandbox", File(sandbox, "device-id").readText())
    }
}
