package io.github.yulbax.erkin.ui.components

import androidx.compose.runtime.Composable
import io.github.yulbax.erkin.ui.res.*
import io.github.yulbax.erkin.vpn.VpnFailure
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

@Composable
fun VpnFailure.text(): String = phrase()?.let { stringResource(it.res, *it.args) } ?: rawMessage

suspend fun VpnFailure.loadText(): String = phrase()?.let { getString(it.res, *it.args) } ?: rawMessage

private class Phrase(val res: StringResource, vararg val args: Any)

private fun VpnFailure.phrase(): Phrase? = when (this) {
    VpnFailure.NoServerSelected -> Phrase(Res.string.error_no_server_selected)
    VpnFailure.NoServers -> Phrase(Res.string.error_no_servers)
    VpnFailure.NoRoutedApps -> Phrase(Res.string.error_no_routed_apps)
    is VpnFailure.BrokenChain -> Phrase(Res.string.error_broken_chain, chain)
    is VpnFailure.ChainServerRemoved -> Phrase(Res.string.error_chain_server_removed, chain)
    is VpnFailure.ByeDpiCrashed -> Phrase(Res.string.error_byedpi_crashed, code)
    VpnFailure.MissingVpnPermission -> Phrase(Res.string.error_vpn_permission)
    VpnFailure.TunUnavailable -> Phrase(Res.string.error_tun_unavailable)
    VpnFailure.ProcessLookupUnavailable -> Phrase(Res.string.error_process_lookup)
    VpnFailure.LoginRejected -> Phrase(Res.string.login_wrong)
    is VpnFailure.Other -> null
}

private val VpnFailure.rawMessage: String get() = (this as? VpnFailure.Other)?.message.orEmpty()
