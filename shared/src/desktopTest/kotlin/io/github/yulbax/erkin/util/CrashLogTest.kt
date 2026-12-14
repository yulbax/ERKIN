package io.github.yulbax.erkin.util

import java.io.File
import java.nio.file.Files
import kotlin.concurrent.thread
import kotlinx.io.files.Path
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashLogTest {
    private val dir = Files.createTempDirectory("crash-log").toFile()
    private val log = FileAppLog(Path(File(dir, "erkin.log").path))

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun aCoreCrashReportIsMovedIntoTheLog() {
        val report = File(dir, "core-crash.txt").apply { writeText("panic: boom\n\ngoroutine 7 [running]:\nmain.run()\n") }

        CrashLog(log).collectCoreCrash(Path(report.path))

        val entry = log.entries.value.single()
        assertTrue(entry, entry.contains("E/Crash: the core crashed\npanic: boom"))
        assertTrue(entry, entry.endsWith("main.run()"))
        assertFalse(report.exists())
    }

    @Test
    fun anEmptyCoreCrashFileLeavesNoEntry() {
        val report = File(dir, "core-crash.txt").apply { writeText("") }

        CrashLog(log).collectCoreCrash(Path(report.path))
        CrashLog(log).collectCoreCrash(Path(File(dir, "missing.txt").path))

        assertEquals(emptyList<String>(), log.entries.value)
        assertFalse(report.exists())
    }

    @Test
    fun anUnhandledErrorIsLoggedBeforeTheProcessHandlesIt() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        val handled = mutableListOf<Throwable>()
        Thread.setDefaultUncaughtExceptionHandler { _, error -> handled += error }
        try {
            CrashLog(log).catchUncaught()
            thread(name = "worker") { throw IllegalStateException("broken state") }.join()
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previous)
        }

        val entry = log.entries.value.single()
        assertTrue(entry, entry.contains("E/Crash: unhandled error on thread worker\njava.lang.IllegalStateException: broken state"))
        assertEquals("broken state", handled.single().message)
    }
}
