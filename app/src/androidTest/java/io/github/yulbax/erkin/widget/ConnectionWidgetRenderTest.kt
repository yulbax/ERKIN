package io.github.yulbax.erkin.widget

import io.github.yulbax.erkin.ui.screens.erkin.ChannelTone
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.action.actionStartActivity
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.compose
import androidx.glance.appwidget.provideContent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.yulbax.erkin.MainActivity
import io.github.yulbax.erkin.ui.widget.WidgetInputs
import io.github.yulbax.erkin.ui.widget.WidgetLook
import io.github.yulbax.erkin.ui.widget.look
import io.github.yulbax.erkin.vpn.HealthChannel
import io.github.yulbax.erkin.vpn.VpnFailure
import io.github.yulbax.erkin.vpn.VpnState
import java.io.File
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ConnectionWidgetRenderTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val density = context.resources.displayMetrics.density
    private val provider: AppWidgetProviderInfo = AppWidgetManager.getInstance(context).installedProviders
        .first { it.provider == ComponentName(context, ConnectionWidgetReceiver::class.java) }

    @Test
    fun renderEverySizeAndState() = runBlocking {
        Locale.setDefault(Locale.forLanguageTag("ru"))
        val out = File(context.getExternalFilesDir(null), "widget-renders").apply { deleteRecursively(); mkdirs() }
        val looks = CASES.map { it.look(context) }
        for (night in listOf(false, true)) {
            val themed = context.themed(night)
            val tiles = looks.map { look -> CELLS.map { cell -> render(themed, look, cell) } }
            File(out, if (night) "dark.png" else "light.png").outputStream().use { sheet(tiles, night).compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private suspend fun render(themed: Context, look: WidgetLook, cell: DpSize): Bitmap {
        val views = Preview(look).compose(context, size = cell)
        val width = (cell.width.value * density).toInt()
        val height = (cell.height.value * density).toInt()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        instrumentation.runOnMainSync {
            val host = AppWidgetHostView(themed)
            host.setAppWidget(1, provider)
            host.setPadding(0, 0, 0, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) host.updateAppWidgetSize(Bundle(), listOf(SizeF(cell.width.value, cell.height.value)))
            host.updateAppWidget(views)
            host.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            host.layout(0, 0, width, height)
            host.draw(Canvas(bitmap))
        }
        return bitmap
    }

    private fun sheet(tiles: List<List<Bitmap>>, night: Boolean): Bitmap {
        val gap = (16 * density).toInt()
        val columns = CELLS.indices.map { column -> tiles.maxOf { it[column].width } }
        val rows = tiles.map { row -> row.maxOf { it.height } }
        val sheet = Bitmap.createBitmap(columns.sum() + gap * (columns.size + 1), rows.sum() + gap * (rows.size + 1), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        val wall = if (night) intArrayOf(0xFF141026.toInt(), 0xFF2B1A3D.toInt(), 0xFF0E2233.toInt()) else intArrayOf(0xFF7FA7D9.toInt(), 0xFFB59BD8.toInt(), 0xFFE8B7A8.toInt())
        canvas.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, sheet.width.toFloat(), sheet.height.toFloat(), wall, null, Shader.TileMode.CLAMP) })
        var top = gap
        tiles.forEachIndexed { row, line ->
            var left = gap
            line.forEachIndexed { column, tile ->
                canvas.drawBitmap(tile, left.toFloat(), top.toFloat(), null)
                left += columns[column] + gap
            }
            top += rows[row] + gap
        }
        return sheet
    }

    private fun Context.themed(night: Boolean): Context {
        val config = Configuration(resources.configuration)
        config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
            if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        return createConfigurationContext(config)
    }

    private class Preview(private val look: WidgetLook) : GlanceAppWidget() {
        override val sizeMode: SizeMode = WIDGET_SIZES

        override suspend fun provideGlance(context: Context, id: GlanceId) {
            provideContent { WidgetContent(look, actionStartActivity<MainActivity>()) }
        }
    }

    private companion object {
        val CELLS = listOf(
            DpSize(64.dp, 100.dp),
            DpSize(140.dp, 100.dp),
            DpSize(218.dp, 100.dp),
            DpSize(296.dp, 100.dp),
            DpSize(140.dp, 204.dp),
            DpSize(218.dp, 204.dp)
        )

        val CASES = listOf(
            WidgetInputs(VpnState.Disconnected, server = "alpha"),
            WidgetInputs(VpnState.Connecting, server = "alpha", vpn = ChannelTone.WAITING, byedpi = ChannelTone.WAITING),
            WidgetInputs(VpnState.Connected(42), latencyMs = 42, server = "alpha", vpn = ChannelTone.UP, byedpi = ChannelTone.UP),
            WidgetInputs(VpnState.Connected(42), latencyMs = 42, server = "alpha", vpn = ChannelTone.UP, byedpi = ChannelTone.BLOCKED),
            WidgetInputs(VpnState.ChannelDown(HealthChannel.VPN), server = "alpha", vpn = ChannelTone.WAITING, byedpi = ChannelTone.UP),
            WidgetInputs(VpnState.Error(VpnFailure.NoServerSelected)),
            WidgetInputs(VpnState.Disconnected, server = "🇳🇱 Обход [Leaderboard] Нидерланды")
        )
    }
}
