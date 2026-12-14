package io.github.yulbax.erkin.cli.screens.settings

import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.ui.viewmodel.SettingsViewModel
import io.github.yulbax.erkin.vpn.core.NetworkOptions

internal enum class DnsKind(val title: Text) {
    REMOTE(Text.remote_dns) {
        override fun addresses(network: NetworkOptions) = network.dnsRemote
        override fun save(model: SettingsViewModel, network: NetworkOptions, addresses: List<String>) = model.setDnsRemote(addresses)
    },
    BYEDPI(Text.byedpi_dns) {
        override fun addresses(network: NetworkOptions) = network.byeDpiDns.addresses
        override fun save(model: SettingsViewModel, network: NetworkOptions, addresses: List<String>) = model.setByeDpiDns(addresses)
    },
    SERVICE(Text.direct_dns) {
        override fun addresses(network: NetworkOptions) = network.serviceDns.addresses
        override fun save(model: SettingsViewModel, network: NetworkOptions, addresses: List<String>) =
            model.setServiceDns(addresses, network.serviceDns.system)
    };

    abstract fun addresses(network: NetworkOptions): List<String>

    abstract fun save(model: SettingsViewModel, network: NetworkOptions, addresses: List<String>): Boolean
}
