package io.github.yulbax.erkin.cli.screens.settings

import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.data.server.Hwid

internal sealed interface SettingValue {
    class Label(val text: String) : SettingValue

    class Toggle(val on: Boolean) : SettingValue

    class Cycle(val text: String, val step: (Int) -> Unit) : SettingValue

    data object Action : SettingValue
}

internal class SettingRow(val key: String, val title: String, val value: SettingValue, val activate: () -> Unit)

internal class SettingSection(val title: Text, val rows: List<SettingRow>)

internal fun settingSections(session: SettingsSession, view: SettingsView): List<SettingSection> {
    val ui = view.ui
    val network = ui.network
    val model = session.viewModel

    fun choice(setting: SettingChoice): SettingRow {
        val step = { by: Int -> setting.step(ui, by)?.apply?.invoke(model) ?: Unit }
        return SettingRow("setting.${setting.name}", Tr(setting.title), SettingValue.Cycle(setting.summary(ui), step)) { step(1) }
    }

    fun toggle(name: String, title: Text, on: Boolean, change: (Boolean) -> Unit) =
        SettingRow("setting.$name", Tr(title), SettingValue.Toggle(on)) { change(!on) }

    fun dns(kind: DnsKind) = SettingRow(
        "setting.dns.${kind.name}", Tr(kind.title), SettingValue.Label(dnsSummary(kind.addresses(network))), { session.editDns(kind, network) }
    )

    fun action(name: String, title: Text, run: () -> Unit) = SettingRow("setting.$name", Tr(title), SettingValue.Action, run)

    return listOf(
        SettingSection(Text.interface_section, listOf(choice(SettingChoice.SERVER_SORT))),
        SettingSection(Text.applications, listOf(choice(SettingChoice.NEW_APPS))),
        SettingSection(Text.subscriptions_section, listOf(choice(SettingChoice.SUBSCRIPTION_UPDATE))),
        SettingSection(
            Text.autostart_title,
            listOf(toggle("autoconnect", Text.auto_connect, ui.autoConnect, model::setAutoConnect), choice(SettingChoice.MISSES))
        ),
        SettingSection(
            Text.network_title,
            listOf(
                choice(SettingChoice.BALANCER),
                choice(SettingChoice.FINGERPRINT),
                SettingRow("setting.mtu", Tr(Text.mtu), SettingValue.Label(network.mtu.toString())) { session.editMtu(network) },
                choice(SettingChoice.IPV6),
                dns(DnsKind.REMOTE),
                dns(DnsKind.SERVICE),
                toggle("dns.system", Text.dns_system, network.serviceDns.system) { session.toggleServiceSystemDns(network) },
                dns(DnsKind.BYEDPI),
                toggle("byedpidnsencrypted", Text.byedpi_dns_encrypted, network.byeDpiDns.transport.encrypted, model::setByeDpiDnsEncrypted),
                toggle("sniff", Text.sniff_destination, network.sniff, model::setSniff),
                toggle("blockquic", Text.block_quic, network.blockQuic, model::setBlockQuic),
                toggle("bypasslan", Text.bypass_lan, network.bypassLan, model::setBypassLan)
            )
        ),
        SettingSection(
            Text.device_title,
            listOf(SettingRow("setting.hwid", Tr(Text.hwid), SettingValue.Label(hwidSummary(view.hwid))) { session.editHwid(view.hwid) })
        ),
        SettingSection(
            Text.backup_title,
            listOf(action("export", Text.export_app_config, session::export), action("import", Text.import_app_config, session::import))
        )
    )
}

internal fun dnsSummary(addresses: List<String>): String {
    val rest = addresses.size - 1
    return if (rest > 0) Tr(Text.dns_summary_more, addresses.first(), rest) else addresses.firstOrNull().orEmpty()
}

private fun hwidSummary(hwid: Hwid): String = when (hwid) {
    is Hwid.System -> Tr(Text.hwid_system_summary, hwid.value)
    is Hwid.Custom -> Tr(Text.hwid_custom_summary, hwid.value)
}
