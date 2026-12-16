package io.github.yulbax.erkin.data.byedpi

import io.github.yulbax.erkin.data.testDatabase
import io.github.yulbax.erkin.data.testProfiles
import io.github.yulbax.erkin.vpn.SiteResult
import io.github.yulbax.erkin.vpn.core.ByeDpiArgs
import io.github.yulbax.erkin.vpn.core.TestNetwork
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ByeDpiHistoryTest {
    private val database = testDatabase()
    private val profiles = testProfiles(database)
    private var clock = 0L
    private val history = ByeDpiHistory(database, profiles) { ++clock }

    @After
    fun close() = database.close()

    private suspend fun use(args: String) = history.apply(profiles.active().id, args)

    @Test
    fun applyingArgumentsStoresThemAndRecordsTheEffectiveLine() = runBlocking {
        use("  -d1 -s1  ")
        use("")

        assertEquals("", profiles.active().byeDpiArgs)
        assertEquals(
            listOf(ByeDpiArgs.effective(""), "-d1 -s1"),
            history.entries.first().map { it.args }
        )
    }

    @Test
    fun reusingArgumentsKeepsTheirPlaceInsteadOfDuplicating() = runBlocking {
        use("-a")
        use("-b")
        use("-a")

        assertEquals(listOf("-b", "-a"), history.entries.first().map { it.args })
    }

    @Test
    fun editingAStrategyChangesItsNameAndArgumentsTogether() = runBlocking {
        history.remember("-a")
        val id = history.entries.first().single().id

        history.edit(id, "-a", "  Mine  ", activeIn = null)
        assertEquals(listOf("-a" to "Mine"), history.entries.first().map { it.args to it.name })

        history.edit(id, "-b", "Other", activeIn = null)
        assertEquals(listOf("-b" to "Other"), history.entries.first().map { it.args to it.name })
    }

    @Test
    fun editingTheActiveStrategyAppliesItToTheProfile() = runBlocking {
        use("-a")
        val id = history.entries.first().single { it.args == "-a" }.id

        history.edit(id, "-c", "", activeIn = profiles.active().id)

        assertEquals("-c", profiles.active().byeDpiArgs)
        assertEquals(listOf("-c"), history.entries.first().map { it.args })
    }

    @Test
    fun onlyRecentUnpinnedArgumentsAreKept() = runBlocking {
        use("-pinned")
        history.setPinned(history.entries.first().single().id, true)
        repeat(ByeDpiHistory.MAX_UNPINNED + 5) { use("-s$it") }

        val entries = history.entries.first()
        assertEquals(ByeDpiHistory.MAX_UNPINNED + 1, entries.size)
        assertEquals("-pinned", entries.first().args)
        assertTrue(entries.none { it.args == "-s0" })
    }

    @Test
    fun trimmingNeverDropsTheActiveArguments() = runBlocking {
        use("-active")
        repeat(ByeDpiHistory.MAX_UNPINNED + 5) { history.remember("-s$it") }

        val entries = history.entries.first().map { it.args }
        assertTrue("-active" in entries)
        assertEquals(ByeDpiHistory.MAX_UNPINNED + 1, entries.size)
    }

    @Test
    fun aNewTestReplacesTheOldOneOnTheSameNetworkOnly() = runBlocking {
        use("-d1")
        history.saveResults("-d1", TestNetwork.Wifi, listOf(SiteResult("a.test", "Quick", true), SiteResult("b.test", "Quick", false)))
        history.saveResults("-d1", TestNetwork.Cellular("Op"), listOf(SiteResult("a.test", "Quick", false)))
        history.saveResults("-d1", TestNetwork.Wifi, listOf(SiteResult("c.test", "Quick", true)))

        val byNetwork = history.results.first().groupBy { it.network }.mapValues { (_, rows) -> rows.map { it.host } }
        assertEquals(mapOf("wifi" to listOf("c.test"), "cellular:Op" to listOf("a.test")), byNetwork)

        val tested = history.entries.first().single().id
        use("-d2")
        history.delete(tested)
        assertTrue(history.results.first().isEmpty())
    }

    @Test
    fun aStrategyStaysListedWhileAnyProfileUsesIt() = runBlocking {
        use("-shared")
        val home = profiles.active().id
        profiles.create(home, "Work")
        val shared = history.entries.first().single { it.args == "-shared" }.id

        use("-own")
        history.delete(shared)
        repeat(ByeDpiHistory.MAX_UNPINNED + 5) { history.remember("-s$it") }

        assertTrue(history.entries.first().any { it.args == "-shared" })
        profiles.activate(home)
        assertEquals("-shared", profiles.active().byeDpiArgs)
    }

    @Test
    fun networksSurviveTheirWireForm() {
        listOf(TestNetwork.Wifi, TestNetwork.Ethernet, TestNetwork.Cellular("MTS"), TestNetwork.Unknown)
            .forEach { assertEquals(it, TestNetwork.fromWire(it.wire)) }
    }
}
