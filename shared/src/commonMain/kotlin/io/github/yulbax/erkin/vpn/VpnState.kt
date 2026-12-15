package io.github.yulbax.erkin.vpn

sealed interface VpnState {
    val isActive: Boolean get() = this is LoadingRules || this is Verifying || this is Connected || this is ChannelDown

    val isBusy: Boolean get() = this is Connecting || this is Verifying || this is LoadingRules

    data object Disconnected : VpnState

    data object Connecting : VpnState

    data class LoadingRules(val failed: List<PendingRule> = emptyList()) : VpnState

    data object Verifying : VpnState

    data class Connected(val latencyMs: Int) : VpnState

    data class ChannelDown(val channel: HealthChannel) : VpnState

    data class Error(val failure: VpnFailure) : VpnState

}
