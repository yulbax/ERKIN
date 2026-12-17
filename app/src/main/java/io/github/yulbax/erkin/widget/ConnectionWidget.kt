package io.github.yulbax.erkin.widget

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.widget.RemoteViews
import androidx.annotation.DrawableRes
import androidx.annotation.LayoutRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.CircularProgressIndicator
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.action.actionStartService
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import io.github.yulbax.erkin.MainActivity
import io.github.yulbax.erkin.R
import io.github.yulbax.erkin.ui.widget.WidgetColors
import io.github.yulbax.erkin.ui.widget.WidgetLook
import io.github.yulbax.erkin.ui.widget.look
import io.github.yulbax.erkin.ui.widget.widgetInputs
import io.github.yulbax.erkin.vpn.VpnPress
import io.github.yulbax.erkin.vpn.VpnToggle
import kotlinx.coroutines.flow.first
import org.koin.core.component.KoinComponent
import org.koin.core.component.get

class ConnectionWidget : GlanceAppWidget(), KoinComponent {
    override val sizeMode: SizeMode = WIDGET_SIZES

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val toggle: VpnToggle = get()
        val inputs = widgetInputs(get(), get())
        val initial = inputs.first()
        val initialLook = initial.look(context)
        provideContent {
            val current by inputs.collectAsState(initial)
            val look by produceState(initialLook, current) { value = current.look(context) }
            val press = remember(current.state) { toggle.press(context) }
            WidgetContent(look, press.action())
        }
    }
}

class ConnectionWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ConnectionWidget()
}

private enum class WidgetShape(val sizes: List<DpSize>) {
    BUTTON(listOf(DpSize(48.dp, 48.dp))),
    WIDE(listOf(DpSize(110.dp, 48.dp))),
    CARD(listOf(DpSize(180.dp, 48.dp))),
    ROOMY_CARD(listOf(DpSize(260.dp, 48.dp))),
    SQUARE(listOf(DpSize(110.dp, 150.dp), DpSize(180.dp, 150.dp), DpSize(260.dp, 150.dp)));

    companion object {
        fun of(size: DpSize): WidgetShape = entries
            .flatMap { shape -> shape.sizes.map { it to shape } }
            .filter { (layout, _) -> layout.width <= size.width && layout.height <= size.height }
            .maxByOrNull { (layout, _) -> layout.width.value * layout.height.value }
            ?.second ?: BUTTON
    }
}

internal val WIDGET_SIZES: SizeMode = SizeMode.Responsive(WidgetShape.entries.flatMap { it.sizes }.toSet())

private fun VpnPress.action(): Action = when (this) {
    is VpnPress.Open -> actionStartActivity(intent)
    is VpnPress.Service -> actionStartService(intent, isForegroundService = foreground)
}

@Composable
internal fun WidgetContent(look: WidgetLook, toggle: Action) {
    when (WidgetShape.of(LocalSize.current)) {
        WidgetShape.BUTTON -> Bare(look, toggle)
        WidgetShape.WIDE -> Wide(look, toggle)
        WidgetShape.CARD -> Card(look, toggle, CardMetrics.COMPACT)
        WidgetShape.ROOMY_CARD -> Card(look, toggle, CardMetrics.ROOMY)
        WidgetShape.SQUARE -> Square(look, toggle)
    }
}

private enum class CardMetrics(val padding: Dp, val button: Dp, val gap: Dp, @param:LayoutRes val title: Int, val titleHeight: Dp) {
    COMPACT(18.dp, 56.dp, 12.dp, R.layout.widget_title, 32.dp),
    ROOMY(24.dp, 64.dp, 16.dp, R.layout.widget_title_large, 38.dp)
}

@Composable
private fun Bare(look: WidgetLook, toggle: Action) {
    Column(GlanceModifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
        Power(look, toggle, 52.dp)
        Spacer(GlanceModifier.height(4.dp))
        Text(look.short, maxLines = 1, style = TextStyle(color = ColorProvider(Color.White, Color.White), fontSize = 12.sp, fontWeight = FontWeight.Medium))
    }
}

@Composable
private fun Wide(look: WidgetLook, toggle: Action) {
    Shell(look) {
        Row(GlanceModifier.fillMaxSize().padding(start = 14.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(GlanceModifier.defaultWeight()) {
                Line(look.server ?: look.short, look, 16.sp, FontWeight.Medium)
                if (look.server != null) Line(look.short, look, 12.sp, faded = true)
            }
            Spacer(GlanceModifier.width(6.dp))
            Power(look, toggle, 44.dp)
        }
    }
}

@Composable
private fun Square(look: WidgetLook, toggle: Action) {
    Shell(look) {
        Column(GlanceModifier.fillMaxSize().padding(SQUARE_PADDING)) {
            Row(GlanceModifier.fillMaxWidth().defaultWeight()) {
                Channels(look, sideBySide = LocalSize.current.width >= CHANNELS_IN_ROW)
                Spacer(GlanceModifier.defaultWeight())
                Power(look, toggle, SQUARE_BUTTON)
            }
            Title(look, R.layout.widget_title, 32.dp)
            Line(look.detail, look, 14.sp, faded = true)
        }
    }
}

@Composable
private fun Card(look: WidgetLook, toggle: Action, metrics: CardMetrics) {
    Shell(look) {
        Row(
            GlanceModifier.fillMaxSize().padding(horizontal = metrics.padding, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(GlanceModifier.defaultWeight()) {
                Title(look, metrics.title, metrics.titleHeight)
                Spacer(GlanceModifier.height(4.dp))
                Line(look.detail, look, 14.sp, faded = true)
            }
            Spacer(GlanceModifier.width(metrics.gap))
            Power(look, toggle, metrics.button)
        }
    }
}

@Composable
private fun Shell(look: WidgetLook, content: @Composable () -> Unit) {
    Box(
        GlanceModifier
            .fillMaxSize()
            .background(ImageProvider(R.drawable.widget_card), colorFilter = ColorFilter.tint(look.paint { card }))
            .clickable(actionStartActivity<MainActivity>()),
        contentAlignment = Alignment.CenterStart
    ) {
        content()
    }
}

@Composable
private fun Channels(look: WidgetLook, sideBySide: Boolean) {
    val vpn = @Composable { Channel(look, R.drawable.ic_widget_vpn, look.vpnName) { vpn } }
    val byedpi = @Composable { Channel(look, R.drawable.ic_widget_byedpi, look.byedpiName) { byedpi } }
    if (sideBySide) {
        Row(GlanceModifier.padding(top = 4.dp)) {
            vpn()
            Spacer(GlanceModifier.width(CHANNEL_GAP))
            byedpi()
        }
    } else {
        Column(GlanceModifier.padding(top = 4.dp)) {
            vpn()
            Spacer(GlanceModifier.height(CHANNEL_GAP))
            byedpi()
        }
    }
}

private val CHANNEL_ICON = 22.dp
private val CHANNEL_GAP = 10.dp
private val SQUARE_PADDING = 18.dp
private val SQUARE_BUTTON = 60.dp
private val CHANNELS_IN_ROW = SQUARE_PADDING * 2 + CHANNEL_ICON * 2 + CHANNEL_GAP * 2 + SQUARE_BUTTON

@Composable
private fun Channel(look: WidgetLook, @DrawableRes icon: Int, name: String, tint: WidgetColors.() -> Color) {
    Image(ImageProvider(icon), contentDescription = name, colorFilter = ColorFilter.tint(look.paint(tint)), modifier = GlanceModifier.size(CHANNEL_ICON))
}

@Composable
private fun Power(look: WidgetLook, toggle: Action, size: Dp) {
    Box(
        GlanceModifier
            .size(size)
            .background(ImageProvider(R.drawable.widget_circle), colorFilter = ColorFilter.tint(look.paint { button }))
            .clickable(toggle),
        contentAlignment = Alignment.Center
    ) {
        if (look.spins) {
            CircularProgressIndicator(GlanceModifier.size(size * 0.42f), color = look.paint { onButton })
        } else {
            Image(
                ImageProvider(R.drawable.ic_widget_power),
                contentDescription = look.toggle,
                colorFilter = ColorFilter.tint(look.paint { onButton }),
                modifier = GlanceModifier.size(size * 0.47f)
            )
        }
    }
}

@Composable
private fun Title(look: WidgetLook, @LayoutRes layout: Int, height: Dp) {
    val context = LocalContext.current
    AndroidRemoteViews(
        RemoteViews(context.packageName, layout).apply {
            setTextViewText(R.id.widget_title, look.title)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setColorInt(R.id.widget_title, "setTextColor", look.light.content.toArgb(), look.dark.content.toArgb())
            } else {
                setTextColor(R.id.widget_title, (if (context.isNight) look.dark else look.light).content.toArgb())
            }
        },
        GlanceModifier.fillMaxWidth().height(height)
    )
}

@Composable
private fun Line(text: String, look: WidgetLook, size: TextUnit, weight: FontWeight = FontWeight.Normal, faded: Boolean = false) {
    Text(
        text,
        maxLines = 1,
        style = TextStyle(color = look.paint { if (faded) content.copy(alpha = 0.85f) else content }, fontSize = size, fontWeight = weight)
    )
}

private val Context.isNight: Boolean
    get() = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

private fun WidgetLook.paint(pick: WidgetColors.() -> Color): ColorProvider = ColorProvider(day = light.pick(), night = dark.pick())
