package io.github.yulbax.erkin.desktop

import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SingleInstanceTest {
    private val dir = Files.createTempDirectory("erkin-instance").toFile()
    private val socket = File(dir, "instance.sock")

    @After
    fun cleanup() {
        dir.deleteRecursively()
    }

    @Test
    fun aSecondLaunchWakesTheRunningInstanceAndBacksOff() {
        val activated = CountDownLatch(1)
        val running = SingleInstance(dir, socket)
        assertEquals(InstanceClaim.OWNED, running.claim { activated.countDown() })

        assertEquals(InstanceClaim.ACTIVATED, SingleInstance(dir, socket).claim { fail("the second launch must not become the instance") })
        assertTrue(activated.await(2, TimeUnit.SECONDS))

        running.release()
        val next = SingleInstance(dir, socket)
        assertEquals(InstanceClaim.OWNED, next.claim {})
        next.release()
    }

    @Test
    fun aLockHeldWithoutAWindowIsReportedAsUnreachable() {
        FileChannel.open(File(dir, "instance.lock").toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE).use { channel ->
            channel.lock().use {
                assertEquals(InstanceClaim.UNREACHABLE, SingleInstance(dir, socket).claim { fail("a terminal instance cannot be woken") })
            }
        }
    }
}
