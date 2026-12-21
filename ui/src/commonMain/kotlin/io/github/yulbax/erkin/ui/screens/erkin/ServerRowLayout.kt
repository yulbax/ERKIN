package io.github.yulbax.erkin.ui.screens.erkin

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.yulbax.erkin.ui.components.IconSource
import io.github.yulbax.erkin.ui.components.SELECTION_MARK_START
import io.github.yulbax.erkin.ui.components.SELECTION_MARK_WIDTH
import io.github.yulbax.erkin.ui.components.SelectionMark
import io.github.yulbax.erkin.ui.components.SourceIcon
import io.github.yulbax.erkin.ui.components.rememberNestedFocus
import io.github.yulbax.erkin.ui.res.*
import io.github.yulbax.erkin.ui.components.color
import io.github.yulbax.erkin.ui.components.label
import io.github.yulbax.erkin.vpn.core.ProbeResult
import kotlin.math.PI
import kotlin.math.sin
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration.Companion.milliseconds
import androidx.compose.material.icons.filled.Speed
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.DpSize
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledIconButton
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.ripple
import androidx.compose.ui.semantics.Role
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.remember
import io.github.yulbax.erkin.vpn.TestProgress

internal class RowIcon(val source: IconSource, val description: StringResource)

internal sealed interface RowMode {
    data object Normal : RowMode

    data class Selecting(val state: ToggleableState, val handle: @Composable () -> Unit) : RowMode
}

@Composable
internal fun ServerRowLayout(
    title: String,
    subtitle: String,
    isSelected: Boolean,
    mode: RowMode,
    result: ProbeResult?,
    testing: Boolean,
    isBest: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    titleIcon: RowIcon? = null,
    subtitleIcon: RowIcon? = null,
    details: String? = null,
    menu: @Composable RowScope.() -> Unit
) {
    val pingColor = result?.color()
    val shape = RoundedCornerShape(18.dp)
    val marquee = if (isSelected) Modifier.overflowMarquee() else Modifier
    val focus = rememberNestedFocus()
    Surface(
        shape = shape,
        color = when {
            mode is RowMode.Selecting && mode.state != ToggleableState.Off -> MaterialTheme.colorScheme.secondaryContainer
            isBest && pingColor != null -> pingColor.copy(alpha = 0.14f)
            isSelected -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
            else -> Color.Transparent
        },
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .then(focus.ownerModifier)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .semantics { selected = isSelected }
    ) {
        Box {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = SELECTION_MARK_START, end = 4.dp, top = 10.dp, bottom = 10.dp)
                    .heightIn(min = ROW_CONTENT_MIN_HEIGHT),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (mode) {
                    RowMode.Normal -> Spacer(Modifier.width(SELECTION_MARK_WIDTH))
                    is RowMode.Selecting -> TriStateCheckbox(state = mode.state, onClick = null)
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        titleIcon?.let { LeadingIcon(it, size = 16.dp, gap = 6.dp) }
                        Text(
                            title,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false).then(marquee)
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        subtitleIcon?.let { LeadingIcon(it, size = 14.dp, gap = 4.dp) }
                        if (subtitle.isNotEmpty()) {
                            Text(
                                subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false).then(marquee)
                            )
                        }
                        if (details != null) {
                            Text(
                                if (subtitle.isEmpty()) details else " · $details",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                        ResultSuffix(result = result, testing = testing)
                    }
                }
                when (mode) {
                    RowMode.Normal -> Row(focus.insideModifier, verticalAlignment = Alignment.CenterVertically, content = menu)
                    is RowMode.Selecting -> mode.handle()
                }
            }
            if (isSelected && mode == RowMode.Normal) SelectionMark()
        }
    }
}

@Composable
internal fun LeadingIcon(icon: RowIcon, size: Dp, gap: Dp) {
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) {
        SourceIcon(icon.source, contentDescription = stringResource(icon.description), modifier = Modifier.size(size))
    }
    Spacer(Modifier.width(gap))
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MenuTrailingButton(expanded: Boolean, onExpandedChange: (Boolean) -> Unit) {
    SplitButtonDefaults.TrailingButton(
        checked = expanded,
        onCheckedChange = onExpandedChange,
        modifier = Modifier.width(rowButtonSize().width),
        colors = splitButtonColors(),
        contentPadding = PaddingValues(0.dp)
    ) {
        Icon(Icons.Filled.MoreVert, contentDescription = stringResource(Res.string.more_options_cd))
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun FilledRowButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable () -> Unit) {
    FilledIconButton(
        onClick = onClick,
        enabled = enabled,
        shapes = IconButtonDefaults.shapes(),
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = MaterialTheme.colorScheme.secondary,
            contentColor = MaterialTheme.colorScheme.onSecondary,
            disabledContainerColor = MaterialTheme.colorScheme.secondary,
            disabledContentColor = MaterialTheme.colorScheme.onSecondary
        ),
        modifier = modifier.size(rowButtonSize()),
        content = content
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun FilledRowToggle(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    FilledIconToggleButton(
        checked = checked,
        onCheckedChange = onCheckedChange,
        shapes = IconButtonDefaults.toggleableShapes(),
        colors = IconButtonDefaults.filledIconToggleButtonColors(
            containerColor = MaterialTheme.colorScheme.secondary,
            contentColor = MaterialTheme.colorScheme.onSecondary,
            checkedContainerColor = MaterialTheme.colorScheme.secondary,
            checkedContentColor = MaterialTheme.colorScheme.onSecondary
        ),
        modifier = modifier.size(rowButtonSize()),
        content = content
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun rowButtonSize(): DpSize = IconButtonDefaults.smallContainerSize(IconButtonDefaults.IconButtonWidthOption.Uniform)

private val ROW_CONTENT_MIN_HEIGHT = 48.dp
private val MARQUEE_GAP = 24.dp

internal fun Modifier.overflowMarquee(): Modifier = basicMarquee(iterations = Int.MAX_VALUE, spacing = MarqueeSpacing(MARQUEE_GAP))

@Composable
internal fun splitButtonColors() = ButtonColors(
    containerColor = MaterialTheme.colorScheme.secondary,
    contentColor = MaterialTheme.colorScheme.onSecondary,
    disabledContentColor = MaterialTheme.colorScheme.surface,
    disabledContainerColor = MaterialTheme.colorScheme.onSurface
)

@Composable
internal fun ResultSuffix(
    result: ProbeResult?,
    testing: Boolean,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    separated: Boolean = true
) {
    if (!testing && result == null) return
    if (separated) Text(
        " · ",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    if (testing) {
        WaveDots(color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else if (result != null) {
        Text(
            text = result.label(),
            style = MaterialTheme.typography.bodySmall,
            color = color
        )
    }
}

@Composable
internal fun PingIcon() {
    Icon(Icons.Default.Speed, contentDescription = stringResource(Res.string.server_test_latency))
}

@Composable
internal fun LatencyTestButton(test: TestProgress, onStop: () -> Unit, idle: @Composable () -> Unit) {
    AnimatedContent(
        targetState = test,
        contentKey = { it.running },
        contentAlignment = Alignment.Center,
        transitionSpec = {
            (fadeIn(tween(SWAP_MS)) + scaleIn(tween(SWAP_MS), initialScale = SWAP_SCALE)) togetherWith
                (fadeOut(tween(SWAP_MS)) + scaleOut(tween(SWAP_MS), targetScale = SWAP_SCALE))
        },
        label = "latencyTest"
    ) { shown ->
        if (shown.running) StopTestButton(done = shown.done, onClick = onStop) else idle()
    }
}

@Composable
private fun StopTestButton(done: Float, onClick: () -> Unit) {
    val shown by animateFloatAsState(done, ProgressIndicatorDefaults.ProgressAnimationSpec)
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) PRESSED_SCALE else 1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
    val color = MaterialTheme.colorScheme.secondary
    Box(
        modifier = Modifier
            .size(rowButtonSize())
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .clickable(interactionSource = press, indication = ripple(), role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(
            progress = { shown },
            color = color,
            trackColor = color.copy(alpha = STOP_TRACK_ALPHA),
            strokeWidth = STOP_RING_WIDTH,
            strokeCap = StrokeCap.Round,
            modifier = Modifier.size(STOP_RING_SIZE)
        )
        Icon(
            Icons.Rounded.Stop,
            contentDescription = stringResource(Res.string.server_test_stop),
            tint = color,
            modifier = Modifier.size(STOP_ICON_SIZE)
        )
    }
}

private val STOP_RING_SIZE = 38.dp
private val STOP_RING_WIDTH = 4.dp
private val STOP_ICON_SIZE = 26.dp
private const val STOP_TRACK_ALPHA = 0.2f
private const val PRESSED_SCALE = 0.88f
private const val SWAP_SCALE = 0.6f
private const val SWAP_MS = 200

@Composable
internal fun WaveDots(color: Color, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "pingWave")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(WAVE_PERIOD.inWholeMilliseconds.toInt(), easing = LinearEasing)),
        label = "pingWavePhase"
    )
    val lift = with(LocalDensity.current) { WAVE_LIFT.toPx() }
    Row(
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.height(16.dp)
    ) {
        repeat(WAVE_DOTS) { index ->
            Box(
                modifier = Modifier
                    .graphicsLayer {
                        translationY = -lift * sin(2 * PI.toFloat() * (phase - index * WAVE_DOT_SHIFT)).coerceAtLeast(0f)
                    }
                    .size(4.dp)
                    .clip(CircleShape)
                    .background(color)
            )
        }
    }
}

private const val WAVE_DOTS = 3
private val WAVE_PERIOD = 1_000.milliseconds
private const val WAVE_DOT_SHIFT = 0.15f
private val WAVE_LIFT = 4.dp
