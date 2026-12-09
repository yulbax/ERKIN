package io.github.yulbax.erkin.vpn

import io.github.yulbax.erkin.data.SettingsEntity
import io.github.yulbax.erkin.data.profile.ProfileEntity
import io.github.yulbax.erkin.data.profile.ProfileOperationResult
import io.github.yulbax.erkin.data.profile.ServerGroupEntity
import io.github.yulbax.erkin.util.AppLog
import io.github.yulbax.erkin.vpn.core.ProbeFailure
import io.github.yulbax.erkin.vpn.core.ProbeResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerChecksTest {

    @Test
    fun aFailedMeasurementIsNotReportedAsEveryServerUnreachable() = runBlocking {
        val results = ProbeResults()
        val checks = ServerChecks(ServerLatencyProbe(Store) { _, _, _, _, _, _ -> error("core is down") }, results, SilentLog)

        assertNull(checks.check(listOf(1L, 2L)))
        assertEquals(emptyMap<Long, Any>(), results.results.value)
    }

    @Test
    fun aServerTheCoreLeftOutOfItsAnswerShowsAsTimedOut() = runBlocking {
        val results = ProbeResults()
        val checks = ServerChecks(ServerLatencyProbe(Store) { _, _, _, _, _, _ -> "{}" }, results, SilentLog)

        assertEquals(mapOf(1L to ProbeResult.NoAnswer(ProbeFailure.TIMED_OUT)), checks.check(listOf(1L)))
    }

    @Test
    fun forgettingTheBackgroundKeepsWhatATestRunMeasured() = runBlocking {
        val results = ProbeResults()
        val checks = ServerChecks(ServerLatencyProbe(Store) { proxies, _, _, _, _, _ ->
            val tag = proxies.single().tag
            """{"$tag":40}"""
        }, results, SilentLog)
        checks.check(listOf(1L, 2L))
        checks.run(listOf(2L)).await()
        checks.forgetBackground()

        assertEquals(setOf(2L), results.results.value.keys)
    }

    @Test
    fun onlyAServerFromATestRunCanBeTheFastest() = runBlocking {
        val results = ProbeResults()
        val checks = ServerChecks(ServerLatencyProbe(Store) { proxies, _, _, _, _, _ ->
            val tag = proxies.single().tag
            """{"$tag":${if (tag == "p1") 20 else 60}}"""
        }, results, SilentLog)

        checks.check(listOf(1L))
        assertNull(ProbeResults.fastest(results.results.value, results.compared.value))

        checks.run(listOf(2L)).await()
        assertEquals(setOf(2L), results.compared.value)
        assertEquals(2L, ProbeResults.fastest(results.results.value, results.compared.value))
    }

    @Test
    fun stoppingATestKeepsWhatItMeasuredAndEndsItAtOnce() = runBlocking {
        val results = ProbeResults()
        val stuck = CompletableDeferred<Unit>()
        val nextHeld = CompletableDeferred<Unit>()
        val firstRunAsked = CompletableDeferred<Unit>()
        val checks = ServerChecks(ServerLatencyProbe(Store) { proxies, _, _, _, _, _ ->
            val tag = proxies.single().tag
            when {
                tag == "p2" -> withContext(NonCancellable) { stuck.await() }
                !firstRunAsked.complete(Unit) -> nextHeld.await()
            }
            """{"$tag":40}"""
        }, results, SilentLog)
        val run = checks.run(listOf(1L, 2L))
        checks.testing.first { it == TestProgress(setOf(2L), 2) }

        checks.stop()

        assertEquals(TestProgress(), checks.testing.value)
        assertEquals(mapOf(1L to ProbeResult.Answered(40)), results.results.value)
        val next = checks.run(listOf(1L))
        assertEquals(TestProgress(setOf(1L), 1), checks.testing.value)
        stuck.complete(Unit)
        assertTrue(runCatching { run.await() }.exceptionOrNull() is CancellationException)
        nextHeld.complete(Unit)
        assertEquals(mapOf(1L to ProbeResult.Answered(40)), next.await())
        assertEquals(TestProgress(), checks.testing.value)
        assertEquals(mapOf(1L to ProbeResult.Answered(40)), results.results.value)
    }

    @Test
    fun theTestShowsWhatShareOfItsServersAnswered() = runBlocking {
        val held = CompletableDeferred<Unit>()
        val checks = ServerChecks(ServerLatencyProbe(Store) { proxies, _, _, _, _, _ ->
            val tag = proxies.single().tag
            if (tag == "p2") held.await()
            """{"$tag":40}"""
        }, ProbeResults(), SilentLog)
        val run = checks.run(listOf(1L, 2L))

        assertEquals(0.5f, checks.testing.first { it.remaining == setOf(2L) }.done)
        held.complete(Unit)
        run.await()
        assertEquals(TestProgress(), checks.testing.value)
    }

    private object Store : VpnSessionStore {
        private val servers = (1L..2L).map { ProfileEntity(id = it, name = "s$it") }
        override suspend fun refreshProfiles() = Unit
        override suspend fun load() = SessionInputs(servers.first(), servers, SettingsEntity(), emptyList())
        override fun routingChanges(): Flow<Unit> = emptyFlow()
        override fun byeDpiArgsChanges(): Flow<String> = emptyFlow()
        override suspend fun selectedGroup(): ServerGroupEntity? = null
        override suspend fun refreshSubscription(groupId: Long): ProfileOperationResult = ProfileOperationResult.EmptySubscription
        override suspend fun refreshDueSubscriptions() = Unit
        override suspend fun select(profile: ProfileEntity) = Unit
    }

    private object SilentLog : AppLog {
        override fun i(tag: String, message: String) = Unit
        override fun w(tag: String, message: String, t: Throwable?) = Unit
        override fun e(tag: String, message: String, t: Throwable?) = Unit
    }
}
