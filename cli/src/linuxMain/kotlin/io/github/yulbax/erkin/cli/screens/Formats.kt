package io.github.yulbax.erkin.cli.screens

import io.github.yulbax.erkin.cli.text.Plural
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.data.profile.ChainEntry
import io.github.yulbax.erkin.data.profile.ProfileEntity
import io.github.yulbax.erkin.data.profile.ServerKind
import io.github.yulbax.erkin.data.profile.SubscriptionRefusal
import io.github.yulbax.erkin.data.profile.kind
import io.github.yulbax.erkin.ui.viewmodel.ServerError
import io.github.yulbax.erkin.vpn.VpnFailure
import io.github.yulbax.erkin.vpn.core.BalancerMode
import io.github.yulbax.erkin.vpn.core.ProbeFailure
import io.github.yulbax.erkin.vpn.core.ProbeResult
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.math.roundToInt
import kotlin.time.Instant

internal fun serverName(name: String): String = name.ifEmpty { Tr(Text.unnamed_profile) }

internal fun otherProgramsTitle(): String = "${Tr(Text.apps_other_programs)} (\$PATH)"

internal fun wholeGroupName(groupName: String): String = "$groupName · ${Tr(Text.server_group_whole)}"

internal fun formatRate(bytesPerSecond: Long): String = "${formatBytes(bytesPerSecond)}/s"

internal fun formatBytes(bytes: Long): String {
    if (bytes < BYTES_PER_UNIT) return "$bytes B"
    var value = bytes.toDouble()
    var unit = 0
    while (value >= BYTES_PER_UNIT && unit < BYTE_UNITS.lastIndex) {
        value /= BYTES_PER_UNIT
        unit++
    }
    return "${shortNumber(value)} ${BYTE_UNITS[unit]}"
}

private fun shortNumber(value: Double): String {
    if (value >= TENS) return value.roundToInt().toString()
    val tenths = (value * TENS).roundToInt()
    return "${tenths / TENS.toInt()}.${tenths % TENS.toInt()}"
}

internal fun formatDate(epochSeconds: Long): String {
    val time = Instant.fromEpochSeconds(epochSeconds).toLocalDateTime(TimeZone.currentSystemDefault())
    return "${time.year}-${pad(time.month.ordinal + 1)}-${pad(time.day)}"
}

internal fun formatDateTime(epochMillis: Long): String {
    val time = Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(TimeZone.currentSystemDefault())
    return "${formatDate(epochMillis / MILLIS)} ${pad(time.hour)}:${pad(time.minute)}"
}

private fun pad(value: Int): String = value.toString().padStart(2, '0')

internal fun ProbeResult.label(): String = when (this) {
    is ProbeResult.NoAnswer -> Tr(failure.text)
    ProbeResult.NeedsConnection -> Tr(Text.server_ping_needs_connection)
    ProbeResult.LoginRejected -> Tr(Text.server_ping_login_rejected)
    ProbeResult.AccessDenied -> Tr(Text.server_ping_access_denied)
    is ProbeResult.Answered -> "$ms ms"
}

internal fun ProbeResult.color(): UInt = when (this) {
    is ProbeResult.NoAnswer, ProbeResult.LoginRejected, ProbeResult.AccessDenied -> PING_RED
    ProbeResult.NeedsConnection -> PING_AMBER
    is ProbeResult.Answered -> when {
        ms <= FAST_MS -> PING_GREEN
        ms < MEDIUM_MS -> Theme.blend(PING_AMBER, PING_GREEN, (ms - FAST_MS).toDouble() / (MEDIUM_MS - FAST_MS))
        ms < SLOW_MS -> Theme.blend(PING_RED, PING_AMBER, (ms - MEDIUM_MS).toDouble() / (SLOW_MS - MEDIUM_MS))
        else -> PING_RED
    }
}

private val ProbeFailure.text: Text
    get() = when (this) {
        ProbeFailure.UNKNOWN -> Text.server_ping_error
        ProbeFailure.TIMED_OUT -> Text.server_ping_timeout
        ProbeFailure.NO_ADDRESS -> Text.server_ping_no_address
        ProbeFailure.REFUSED -> Text.server_ping_refused
        ProbeFailure.UNREACHABLE -> Text.server_ping_unreachable
        ProbeFailure.DROPPED -> Text.server_ping_dropped
        ProbeFailure.HANDSHAKE -> Text.server_ping_handshake
        ProbeFailure.SERVER_ERROR -> Text.server_ping_server_error
    }

internal fun VpnFailure.text(): String = when (this) {
    VpnFailure.NoServerSelected -> Tr(Text.error_no_server_selected)
    VpnFailure.NoServers -> Tr(Text.error_no_servers)
    VpnFailure.NoRoutedApps -> Tr(Text.error_no_routed_apps)
    is VpnFailure.BrokenChain -> Tr(Text.error_broken_chain, chain)
    is VpnFailure.ChainServerRemoved -> Tr(Text.error_chain_server_removed, chain)
    is VpnFailure.ByeDpiCrashed -> Tr(Text.error_byedpi_crashed, code)
    VpnFailure.MissingVpnPermission -> Tr(Text.error_vpn_permission)
    VpnFailure.TunUnavailable -> Tr(Text.error_tun_unavailable)
    VpnFailure.ProcessLookupUnavailable -> Tr(Text.error_process_lookup)
    VpnFailure.LoginRejected -> Tr(Text.login_wrong)
    is VpnFailure.Other -> message
}

internal fun ServerError.message(): String = when (this) {
    ServerError.InvalidLink -> Tr(Text.invalid_link_error)
    ServerError.EmptySubscription -> Tr(Text.no_servers_in_subscription)
    ServerError.SubscriptionLinkTaken -> Tr(Text.subscription_link_taken)
    is ServerError.FetchFailed -> Tr(Text.fetch_subscription_failed, reason)
    is ServerError.Refused -> when (refusal) {
        SubscriptionRefusal.DEVICE_LIMIT -> Tr(Text.subscription_device_limit)
        SubscriptionRefusal.HWID_REQUIRED -> Tr(Text.subscription_hwid_required)
    }
}

internal fun BalancerMode.summary(): String = Tr(
    when (this) {
        BalancerMode.BY_SITE -> Text.balancer_by_site_summary
        BalancerMode.ROUND_ROBIN -> Text.balancer_round_robin_summary
        BalancerMode.FASTEST -> Text.balancer_fastest_summary
        BalancerMode.IN_ORDER -> Text.balancer_in_order_summary
    }
)

internal fun chainLabel(profile: ProfileEntity, profiles: List<ProfileEntity>): String? {
    val chain = (profile.kind as? ServerKind.Chain)?.chain ?: return null
    fun nameOf(id: Long) = profiles.firstOrNull { it.id == id }?.let { serverName(it.name) } ?: MISSING
    val hops = chain.hops.map { hop ->
        when (hop) {
            ChainEntry.ByeDpi -> Tr(Text.chain_byedpi)
            is ChainEntry.Server -> nameOf(hop.profileId)
        }
    }
    return (hops + nameOf(chain.exitId)).joinToString(" → ")
}

internal fun serversCount(count: Int): String = Tr.plural(Plural.subscription_servers, count, count)

internal const val NAME_COLUMN_MAX = 32
private const val BYTES_PER_UNIT = 1024
private const val TENS = 10.0
private const val MILLIS = 1000L
private const val MISSING = "—"
private val BYTE_UNITS = listOf("B", "KB", "MB", "GB", "TB", "PB")
private const val FAST_MS = 100
private const val MEDIUM_MS = 450
private const val SLOW_MS = 900
private const val PING_GREEN = 0x4CAF50u
private const val PING_AMBER = 0xFFC107u
private const val PING_RED = 0xE53935u

internal fun String.fitted(width: Int): String = when {
    width < 1 -> ""
    length > width -> take(width - 1) + "…"
    else -> padEnd(width)
}
