package io.github.yulbax.erkin.vpn

import io.github.yulbax.erkin.geodata.GeoBase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadRoundTest {
    private val ads = "https://example.com/ads.txt"
    private val pending = PendingDownloads(lists = setOf(ads), bases = setOf(GeoBase.IP), rules = listOf(PendingRule.RuleList(ads)))

    @Test
    fun theSameFilesOverTheSameServerKeepTheRound() {
        val round = DownloadRound(pending, "p1")

        assertFalse(round.needsRestartFor(pending, "p1"))
        assertFalse(round.needsRestartFor(pending.copy(bases = emptySet()), "p1"))
    }

    @Test
    fun aNewFileOrAnotherServerStartsARound() {
        val round = DownloadRound(pending, "p1")

        assertTrue(round.needsRestartFor(pending.copy(lists = setOf(ads, "https://example.com/more.txt")), "p1"))
        assertTrue(round.needsRestartFor(pending.copy(bases = setOf(GeoBase.IP, GeoBase.SITE)), "p1"))
        assertTrue(round.needsRestartFor(pending, "p2"))
    }

    @Test
    fun onlyAFinishedRoundReportsWhatStillMisses() {
        assertEquals(emptyList<PendingRule>(), DownloadRound(pending, "p1").failed(pending))
        assertEquals(pending.rules, DownloadRound(pending, "p1", finished = true).failed(pending))
        assertEquals(emptyList<PendingRule>(), DownloadRound(PendingDownloads(bases = setOf(GeoBase.IP)), "p1", finished = true).failed(pending))
    }
}
