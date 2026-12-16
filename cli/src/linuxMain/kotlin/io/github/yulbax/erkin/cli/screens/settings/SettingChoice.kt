package io.github.yulbax.erkin.cli.screens.settings

import io.github.yulbax.erkin.cli.CliApp
import io.github.yulbax.erkin.cli.screens.apps.label
import io.github.yulbax.erkin.cli.text.Plural
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.server.ServerSort
import io.github.yulbax.erkin.data.server.SubscriptionSchedule
import io.github.yulbax.erkin.ui.viewmodel.SettingsUiState
import io.github.yulbax.erkin.ui.viewmodel.SettingsViewModel
import io.github.yulbax.erkin.vpn.ServerProbePolicy
import io.github.yulbax.erkin.vpn.core.BalancerMode
import io.github.yulbax.erkin.vpn.core.Ipv6Mode
import io.github.yulbax.erkin.vpn.core.TlsFingerprint

internal class SettingOption(val label: String, val selected: Boolean, val apply: (SettingsViewModel) -> Unit)

private fun <T> optionsOf(values: List<T>, current: T, label: (T) -> String, apply: SettingsViewModel.(T) -> Unit) =
    values.map { value -> SettingOption(label(value), value == current) { it.apply(value) } }

internal enum class SettingChoice(val title: Text) {
    NEW_APPS(Text.new_apps_channel) {
        override fun options(ui: SettingsUiState) = optionsOf(
            ConnectionType.FOR_NEW_APPS.filter { CliApp.APPS_CAN_BYPASS || it != ConnectionType.BYPASS },
            ui.newAppsConnectionType, { Tr(it.label) }, SettingsViewModel::setNewAppsConnectionType
        )
    },
    SERVER_SORT(Text.server_sort) {
        override fun options(ui: SettingsUiState) =
            optionsOf(ServerSort.entries, ui.serverSort, { Tr(it.label) }, SettingsViewModel::setServerSort)
    },
    MISSES(Text.misses_to_switch) {
        override fun options(ui: SettingsUiState) = optionsOf(
            ServerProbePolicy.MISSES_TO_SWITCH_RANGE.toList(), ui.missesToSwitch,
            { if (it == ServerProbePolicy.MISSES_TO_SWITCH) Tr(Text.misses_to_switch_default, it) else it.toString() },
            SettingsViewModel::setMissesToSwitch
        )
    },
    SUBSCRIPTION_UPDATE(Text.subscription_update_fallback) {
        override fun options(ui: SettingsUiState) = optionsOf(
            SubscriptionSchedule.HOURS_CHOICES, ui.subscriptionUpdateHours,
            { Tr.plural(Plural.subscription_update_every, it, it) }, SettingsViewModel::setSubscriptionUpdateHours
        )
    },
    BALANCER(Text.balancer_mode) {
        override fun options(ui: SettingsUiState) =
            optionsOf(BalancerMode.entries, ui.balancerMode, { Tr(it.label) }, SettingsViewModel::setBalancerMode)
    },
    FINGERPRINT(Text.tls_fingerprint) {
        override fun options(ui: SettingsUiState) = optionsOf(
            listOf<TlsFingerprint?>(null) + TlsFingerprint.entries, ui.network.preferredFingerprint,
            { it?.wire ?: Tr(Text.fingerprint_from_config) }, SettingsViewModel::setPreferredFingerprint
        )
    },
    IPV6(Text.ipv6) {
        override fun options(ui: SettingsUiState) =
            optionsOf(Ipv6Mode.entries, ui.network.ipv6Mode, Ipv6Mode::wire, SettingsViewModel::setIpv6Mode)
    };

    abstract fun options(ui: SettingsUiState): List<SettingOption>

    fun summary(ui: SettingsUiState): String = options(ui).firstOrNull { it.selected }?.label.orEmpty()

    fun step(ui: SettingsUiState, by: Int): SettingOption? {
        val options = options(ui)
        if (options.isEmpty()) return null
        val current = options.indexOfFirst { it.selected }.coerceAtLeast(0)
        return options[(current + by).mod(options.size)]
    }
}

internal val ServerSort.label: Text
    get() = when (this) {
        ServerSort.PING -> Text.server_sort_ping
        ServerSort.NAME -> Text.server_sort_name
        ServerSort.MANUAL -> Text.server_sort_manual
    }

internal val BalancerMode.label: Text
    get() = when (this) {
        BalancerMode.BY_SITE -> Text.balancer_by_site
        BalancerMode.ROUND_ROBIN -> Text.balancer_round_robin
        BalancerMode.FASTEST -> Text.balancer_fastest
        BalancerMode.IN_ORDER -> Text.balancer_in_order
    }
