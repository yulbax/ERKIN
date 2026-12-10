package io.github.yulbax.erkin.util

import java.io.File
import java.nio.file.Files
import kotlinx.io.files.Path
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileAppLogTest {
    private val dir = Files.createTempDirectory("app-log").toFile()
    private val file = File(dir, "erkin.log")

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun entriesStartWithTheirSource() {
        val log = FileAppLog(Path(file.path))

        log.i("VpnSession", "started")
        log.of(LogSource.BYEDPI).w("ByeDpi", "exited")
        log.core("warning", "dial failed")

        val entries = log.entries.value
        assertEquals(entries.toString(), 3, entries.size)
        assertTrue(entries[0].matches(Regex("""\[app] \d{2}-\d{2} [\d:.]{12} I/VpnSession: started""")))
        assertTrue(entries[1].matches(Regex("""\[byedpi] \d{2}-\d{2} [\d:.]{12} W/ByeDpi: exited""")))
        assertTrue(entries[2].matches(Regex("""\[core] \d{2}-\d{2} [\d:.]{12} W: dial failed""")))
    }

    @Test
    fun reloadingKeepsStackTracesWithTheirEntry() {
        file.writeText(
            "10-17 19:02:25.367 E/VpnController: Reload failed\n" +
                "java.lang.IllegalStateException: Could not create NetworkMonitor\n" +
                "    at android.os.Parcel.readException(Parcel.java:3324)\n" +
                "[core] 10-17 19:02:26.001 W: dial failed\n"
        )

        val entries = FileAppLog(Path(file.path)).entries.value

        assertEquals(2, entries.size)
        assertTrue(entries[0].endsWith("(Parcel.java:3324)"))
        assertEquals("[core] 10-17 19:02:26.001 W: dial failed", entries[1])
    }

    @Test
    fun aFullLogMovesToTheBackupBeforeTheNextEntry() {
        val old = "[app] 10-17 19:02:25.367 I: old\n".repeat(40_000)
        file.writeText(old)
        val backup = File(dir, "erkin.log.1")

        FileAppLog(Path(file.path)).i("VpnSession", "fresh")

        assertEquals(old, backup.readText())
        assertTrue(file.readText().matches(Regex("""\[app] \d{2}-\d{2} [\d:.]{12} I/VpnSession: fresh\n""")))
    }

    @Test
    fun dumpShowsTheFileAndClearRemovesItWithTheBackup() {
        val log = FileAppLog(Path(file.path))
        assertEquals("(empty)", log.dump())

        log.i("VpnSession", "started")
        File(dir, "erkin.log.1").writeText("older\n")
        assertTrue(log.dump().endsWith("I/VpnSession: started\n"))

        log.clear()
        assertFalse(file.exists())
        assertFalse(File(dir, "erkin.log.1").exists())
        assertTrue(log.entries.value.isEmpty())
    }
}
