package io.github.yulbax.erkin.vpn

import io.github.yulbax.erkin.vpn.core.ProbeResult
import org.junit.Assert.assertEquals
import org.junit.Test
import io.github.yulbax.erkin.vpn.core.ProbeFailure

class VpnLivenessTest {

    private fun actionsOf(vararg results: ProbeResult): List<LivenessAction> {
        var counters = LivenessCounters()
        return results.map { result ->
            val step = counters.after(result)
            counters = step.counters
            step.action
        }
    }

    @Test
    fun everySecondFailureRecoversTheVpn() {
        val actions = actionsOf(*Array(4) { ProbeResult.NoAnswer(ProbeFailure.TIMED_OUT) })

        assertEquals(
            listOf(LivenessAction.VPN_MISSED, LivenessAction.VPN_DOWN, LivenessAction.VPN_MISSED, LivenessAction.VPN_DOWN),
            actions
        )
    }

    @Test
    fun aRejectedLoginStopsTheVpnAtOnce() {
        val actions = actionsOf(ProbeResult.NoAnswer(ProbeFailure.TIMED_OUT), ProbeResult.LoginRejected)

        assertEquals(listOf(LivenessAction.VPN_MISSED, LivenessAction.LOGIN_REJECTED), actions)
    }

    @Test
    fun anAnswerResetsTheFailures() {
        val failures = actionsOf(
            ProbeResult.NoAnswer(ProbeFailure.TIMED_OUT), ProbeResult.NoAnswer(ProbeFailure.TIMED_OUT), ProbeResult.NoAnswer(ProbeFailure.TIMED_OUT),
            ProbeResult.Answered(40),
            ProbeResult.NoAnswer(ProbeFailure.TIMED_OUT), ProbeResult.NoAnswer(ProbeFailure.TIMED_OUT), ProbeResult.NoAnswer(ProbeFailure.TIMED_OUT)
        )

        assertEquals(LivenessAction.VPN_UP, failures[3])
        assertEquals(listOf(LivenessAction.VPN_MISSED, LivenessAction.VPN_DOWN, LivenessAction.VPN_MISSED), failures.drop(4))
    }

    @Test
    fun anotherServerIsLookedForOnlyAfterEveryThirdMissInARow() {
        val checks = MissedChecks()

        assertEquals(listOf(false, false, true, false, false, true), List(6) { checks.missed() })
        checks.reset()
        assertEquals(listOf(false, false, true), List(3) { checks.missed() })
    }

    @Test
    fun theNumberOfMissesBeforeLookingForAnotherServerFollowsTheSetting() {
        val checks = MissedChecks()

        checks.toSwitch = 1
        assertEquals(listOf(true, true), List(2) { checks.missed() })
        checks.reset()
        checks.toSwitch = 5
        assertEquals(listOf(false, false, false, false, true), List(5) { checks.missed() })
    }
}
