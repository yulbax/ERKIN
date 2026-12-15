package io.github.yulbax.erkin.rulelist

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SharedDownloadsTest {
    @Test
    fun theSameKeyRunsOnceAndOtherKeysRunAlongside() = runBlocking {
        val downloads = SharedDownloads<String, Int>()
        val runs = AtomicInteger()
        val bothStarted = CompletableDeferred<Unit>()
        val started = AtomicInteger()
        val release = CompletableDeferred<Unit>()
        suspend fun work(value: Int): Int {
            runs.incrementAndGet()
            if (started.incrementAndGet() == 2) bothStarted.complete(Unit)
            release.await()
            return value
        }

        val results = listOf(
            async { downloads.run("a") { work(1) } },
            async { downloads.run("a") { work(2) } },
            async { downloads.run("b") { work(3) } }
        )
        withTimeout(5_000) { bothStarted.await() }
        release.complete(Unit)

        val values = results.awaitAll()
        assertEquals(values[0], values[1])
        assertEquals(3, values[2])
        assertEquals(2, runs.get())
    }

    @Test
    fun partsOfKnownSizeAddUpByBytesAndUnsizedOnesDoNotHoldTheBar() {
        val seen = mutableListOf<Transfer>()
        val transfers = Transfers(3, seen::add)

        transfers.part(0)(Transfer(100, null))
        assertNull(seen.last().total)

        transfers.part(1)(Transfer(100, 400))
        assertEquals(Transfer(100, 400), seen.last())

        transfers.part(2)(Transfer(0, 100))
        assertEquals(0.2f, seen.last().fraction, 0.0001f)

        transfers.finish(0)
        assertEquals(Transfer(200, 600), seen.last())
    }
}
