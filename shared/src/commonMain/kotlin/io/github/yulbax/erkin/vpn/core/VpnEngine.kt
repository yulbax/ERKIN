package io.github.yulbax.erkin.vpn.core

interface VpnEngine {
    val probeSocksPort: Int
    val probeUsername: String
    val probePassword: String

    fun start(config: EngineConfig)

    fun reloadRouting(config: EngineConfig)

    fun byeDpiProbePort(byeDpiPort: Int): Int = byeDpiPort

    fun stop()
}

interface EngineListener {
    fun onThroughput(uplinkBytesPerSec: Long, downlinkBytesPerSec: Long)
    fun onGroupHealth(health: GroupHealth?)
    fun onStopRequested()
}

data class GroupHealth(val alive: Int, val total: Int)

fun interface DefaultInterfaceListener {
    fun onDefaultInterfaceChanged(name: String, index: Int)
}

enum class ProbeFailure(val wire: Int) {
    UNKNOWN(-1),
    TIMED_OUT(-4),
    NO_ADDRESS(-5),
    REFUSED(-6),
    UNREACHABLE(-7),
    DROPPED(-8),
    HANDSHAKE(-9),
    SERVER_ERROR(-10);

    companion object {
        fun fromWire(value: Int): ProbeFailure = entries.firstOrNull { it.wire == value } ?: UNKNOWN
    }
}

sealed interface ProbeResult {
    data class Answered(val ms: Int) : ProbeResult
    data class NoAnswer(val failure: ProbeFailure) : ProbeResult
    data object LoginRejected : ProbeResult
    data object AccessDenied : ProbeResult
    data object NeedsConnection : ProbeResult

    companion object {
        private const val LOGIN_REJECTED = -2
        private const val ACCESS_DENIED = -3

        fun fromWire(value: Int): ProbeResult = when {
            value > 0 -> Answered(value)
            value == LOGIN_REJECTED -> LoginRejected
            value == ACCESS_DENIED -> AccessDenied
            else -> NoAnswer(ProbeFailure.fromWire(value))
        }
    }
}
