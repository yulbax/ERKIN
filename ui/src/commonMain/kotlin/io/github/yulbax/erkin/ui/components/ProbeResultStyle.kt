package io.github.yulbax.erkin.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import io.github.yulbax.erkin.ui.res.Res
import io.github.yulbax.erkin.ui.res.server_ping_access_denied
import io.github.yulbax.erkin.ui.res.server_ping_dropped
import io.github.yulbax.erkin.ui.res.server_ping_error
import io.github.yulbax.erkin.ui.res.server_ping_handshake
import io.github.yulbax.erkin.ui.res.server_ping_login_rejected
import io.github.yulbax.erkin.ui.res.server_ping_needs_connection
import io.github.yulbax.erkin.ui.res.server_ping_no_address
import io.github.yulbax.erkin.ui.res.server_ping_refused
import io.github.yulbax.erkin.ui.res.server_ping_server_error
import io.github.yulbax.erkin.ui.res.server_ping_timeout
import io.github.yulbax.erkin.ui.res.server_ping_unreachable
import io.github.yulbax.erkin.ui.theme.StatusAmber
import io.github.yulbax.erkin.ui.theme.StatusGreen
import io.github.yulbax.erkin.vpn.core.ProbeFailure
import io.github.yulbax.erkin.vpn.core.ProbeResult
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun ProbeResult.label(): String = when (this) {
    is ProbeResult.NoAnswer -> stringResource(failure.label)
    ProbeResult.NeedsConnection -> stringResource(Res.string.server_ping_needs_connection)
    ProbeResult.LoginRejected -> stringResource(Res.string.server_ping_login_rejected)
    ProbeResult.AccessDenied -> stringResource(Res.string.server_ping_access_denied)
    is ProbeResult.Answered -> "$ms ms"
}

fun ProbeResult.color(): Color = when (this) {
    is ProbeResult.NoAnswer, ProbeResult.LoginRejected, ProbeResult.AccessDenied -> PING_RED
    ProbeResult.NeedsConnection -> StatusAmber
    is ProbeResult.Answered -> when {
        ms <= 100 -> StatusGreen
        ms < 450 -> lerp(StatusGreen, StatusAmber, (ms - 100) / 350f)
        ms < 900 -> lerp(StatusAmber, PING_RED, (ms - 450) / 450f)
        else -> PING_RED
    }
}

private val ProbeFailure.label: StringResource
    get() = when (this) {
        ProbeFailure.UNKNOWN -> Res.string.server_ping_error
        ProbeFailure.TIMED_OUT -> Res.string.server_ping_timeout
        ProbeFailure.NO_ADDRESS -> Res.string.server_ping_no_address
        ProbeFailure.REFUSED -> Res.string.server_ping_refused
        ProbeFailure.UNREACHABLE -> Res.string.server_ping_unreachable
        ProbeFailure.DROPPED -> Res.string.server_ping_dropped
        ProbeFailure.HANDSHAKE -> Res.string.server_ping_handshake
        ProbeFailure.SERVER_ERROR -> Res.string.server_ping_server_error
    }

private val PING_RED = Color(0xFFE53935)
