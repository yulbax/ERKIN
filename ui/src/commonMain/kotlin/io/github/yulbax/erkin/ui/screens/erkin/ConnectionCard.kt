package io.github.yulbax.erkin.ui.screens.erkin

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import io.github.yulbax.erkin.ui.components.text
import io.github.yulbax.erkin.ui.res.*
import io.github.yulbax.erkin.ui.theme.LocalConnectedPaints
import io.github.yulbax.erkin.ui.theme.LocalDarkTheme
import io.github.yulbax.erkin.ui.theme.Paint
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.ui.screens.apps.channelColor
import io.github.yulbax.erkin.ui.screens.apps.channelTint
import io.github.yulbax.erkin.ui.screens.apps.warningColor
import io.github.yulbax.erkin.ui.screens.rules.pendingRulesText
import androidx.compose.ui.graphics.compositeOver
import io.github.yulbax.erkin.ui.components.formatRate
import io.github.yulbax.erkin.vpn.ConnectionStats
import io.github.yulbax.erkin.vpn.HealthChannel
import io.github.yulbax.erkin.vpn.VpnState
import androidx.compose.ui.input.pointer.pointerInput

@Composable
internal fun ConnectionCard(
    state: VpnState,
    stats: ConnectionStats,
    connected: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    server: String? = null
) {
    val failedRules = (state as? VpnState.LoadingRules)?.failed.orEmpty()
    val busy = state.isBusy && failedRules.isEmpty()
    val tone = when {
        state is VpnState.Error -> CardTone.ERROR
        state.isBusy || state is VpnState.ChannelDown -> CardTone.BUSY
        connected -> CardTone.ON
        else -> CardTone.OFF
    }
    val colors = tone.colors()
    val card = animatePaint(colors.card, "card")
    val content by animateColorAsState(colors.card.content, tween(500), label = "content")
    val button = animatePaint(colors.button, "button")
    val onButton by animateColorAsState(colors.button.content, tween(500), label = "onButton")

    val title = when (state) {
        VpnState.Disconnected -> stringResource(Res.string.vpn_disconnected)
        VpnState.Connecting -> stringResource(Res.string.vpn_connecting)
        VpnState.Verifying -> stringResource(Res.string.vpn_verifying)
        is VpnState.LoadingRules -> stringResource(if (failedRules.isEmpty()) Res.string.vpn_loading_rules else Res.string.vpn_rules_failed)
        is VpnState.Connected -> stringResource(Res.string.vpn_connected)
        is VpnState.ChannelDown -> stringResource(Res.string.vpn_server_down)
        is VpnState.Error -> stringResource(Res.string.vpn_not_connected)
    }
    val subtitle = when (state) {
        VpnState.Disconnected -> server ?: stringResource(Res.string.vpn_tap_to_connect)
        VpnState.Connecting -> stringResource(Res.string.vpn_establishing_tunnel)
        VpnState.Verifying -> stringResource(Res.string.vpn_checking_connectivity)
        is VpnState.LoadingRules -> if (failedRules.isEmpty()) stringResource(Res.string.vpn_loading_rules_hint) else pendingRulesText(failedRules)
        is VpnState.Connected -> stringResource(if (stats.loadingRules) Res.string.vpn_loading_rules_progress else Res.string.vpn_tap_to_disconnect)
        is VpnState.ChannelDown -> when (state.channel) {
            HealthChannel.VPN -> stringResource(Res.string.vpn_server_down_hint)
            HealthChannel.BYEDPI -> stringResource(Res.string.byedpi_down_hint)
        }
        is VpnState.Error -> state.failure.text()
    }
    val hint = if (failedRules.isEmpty()) null else stringResource(Res.string.vpn_rules_failed_hint)
    val loadingRules = state is VpnState.LoadingRules && failedRules.isEmpty()
    val knownProgress = stats.rulesProgress
    val rulesProgress by animateFloatAsState(if (loadingRules) knownProgress ?: 0f else 0f, tween(300), label = "rulesProgress")
    val shape = RoundedCornerShape(CONNECTION_CARD_CORNER)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .shadow(CARD_SHADOW, shape)
            .clip(shape)
            .background(card)
            .opaqueToTouch()
            .padding(horizontal = 24.dp, vertical = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = content,
                    maxLines = 1,
                    modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE)
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = content.copy(alpha = 0.85f),
                    maxLines = 1,
                    modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE)
                )
                val showSpeed = connected && (stats.vpnUp || stats.byedpiUp)
                Spacer(Modifier.height(6.dp))
                if (loadingRules) {
                    Box(Modifier.height(LOADING_LINE_HEIGHT), contentAlignment = Alignment.Center) {
                        val trackColor = content.copy(alpha = 0.2f)
                        if (knownProgress == null) {
                            LinearProgressIndicator(Modifier.fillMaxWidth(), color = content, trackColor = trackColor)
                        } else LinearProgressIndicator(
                            progress = { rulesProgress },
                            modifier = Modifier.fillMaxWidth(),
                            color = content,
                            trackColor = trackColor,
                            drawStopIndicator = {}
                        )
                    }
                } else Text(
                    text = when {
                        hint != null -> hint
                        showSpeed -> "↓ ${formatRate(stats.downlink)}   ↑ ${formatRate(stats.uplink)}"
                        else -> " "
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = content.copy(alpha = if (showSpeed || hint != null) 0.85f else 0f),
                    maxLines = 1,
                    modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE)
                )
            }

            Spacer(Modifier.width(16.dp))
            PowerToggle(
                busy = busy,
                raised = tone == CardTone.OFF,
                enabled = enabled,
                fill = button,
                iconColor = onButton,
                onToggle = onToggle
            )
        }
    }
}

@Composable
private fun PowerToggle(
    busy: Boolean,
    raised: Boolean,
    enabled: Boolean,
    fill: Brush,
    iconColor: Color,
    onToggle: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(64.dp)
            .alpha(if (enabled) 1f else 0.5f)
            .shadow(if (raised) 4.dp else 0.dp, CircleShape)
            .clip(CircleShape)
            .background(fill)
            .clickable(enabled = enabled, role = Role.Button, onClick = onToggle)
    ) {
        if (busy) {
            CircularProgressIndicator(
                color = iconColor,
                strokeWidth = 3.dp,
                modifier = Modifier.size(26.dp)
            )
        } else {
            Icon(
                Icons.Default.PowerSettingsNew,
                contentDescription = stringResource(Res.string.toggle_connection_cd),
                tint = iconColor,
                modifier = Modifier.size(30.dp)
            )
        }
    }
}

internal val CONNECTION_CARD_CORNER = 28.dp
private val CARD_SHADOW = 6.dp
private val LOADING_LINE_HEIGHT = 16.dp

private class ToneColors(val card: Paint, val button: Paint)

@Composable
private fun animatePaint(paint: Paint, label: String): Brush {
    val start by animateColorAsState(paint.start, tween(500), label = "${label}Start")
    val end by animateColorAsState(paint.end, tween(500), label = "${label}End")
    return Brush.linearGradient(listOf(start, end))
}

private enum class CardTone {
    OFF,
    BUSY,
    ON,
    ERROR;

    @Composable
    fun colors(): ToneColors {
        val scheme = MaterialTheme.colorScheme
        val accent = when (this) {
            OFF -> return ToneColors(
                Paint.solid(if (LocalDarkTheme.current) scheme.surfaceContainerHigh else scheme.surfaceContainerHighest, scheme.onSurfaceVariant),
                Paint.solid(Color.White, Color(0xFF1C1B1F))
            )
            BUSY -> warningColor()
            ON -> LocalConnectedPaints.current?.let { return ToneColors(it.card, it.power) } ?: channelColor(ConnectionType.VPN)
            ERROR -> channelColor(ConnectionType.BLOCK)
        }
        val onAccent = if (LocalDarkTheme.current) Color(0xFF1C1B1F) else Color.White
        return ToneColors(Paint.solid(channelTint(accent).compositeOver(scheme.surface), scheme.onSurface), Paint.solid(accent, onAccent))
    }
}

private fun Modifier.opaqueToTouch(): Modifier = pointerInput(Unit) {}
