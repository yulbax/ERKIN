package io.github.yulbax.erkin.cli.screens.connections

import io.github.yulbax.erkin.cli.screens.apps.color
import io.github.yulbax.erkin.cli.screens.apps.label
import io.github.yulbax.erkin.cli.screens.formatBytes
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Glyph
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.inset
import io.github.yulbax.erkin.cli.tui.insetWidth
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.ui.viewmodel.ConnectionApp

private val theme get() = Theme.current

internal fun TuiFrame.trafficSummary(traffic: Map<ConnectionType, Long>, attempts: Int) {
    val shown = ConnectionApp.TRAFFIC_CHANNELS.mapNotNull { channel -> traffic[channel]?.takeIf { it > 0 }?.let { channel to it } }
    inset {
        text(formatBytes(shown.sumOf { it.second }), Look.Bold)
        text(" ${Tr(Text.connections_session)}", Look.Foreground(theme.onSurfaceVariant))
        filler()
    }
    inset {
        bar(shown, insetWidth)
        filler()
    }
    inset {
        ConnectionApp.TRAFFIC_CHANNELS.forEach { channel ->
            val amount = when {
                channel == ConnectionType.BLOCK && attempts > 0 -> attempts.toString()
                else -> shown.firstOrNull { it.first == channel }?.second?.let(::formatBytes)
            } ?: return@forEach
            text("${Glyph.DOT} ", Look.Foreground(channel.color()))
            text("${Tr(channel.label)} $amount$LEGEND_GAP")
        }
        filler()
    }
}

private fun TuiFrame.bar(shown: List<Pair<ConnectionType, Long>>, width: Int) {
    val total = shown.sumOf { it.second }
    if (width <= 0) return
    if (total == 0L) {
        text(BAR.repeat(width), Look.Foreground(theme.outlineVariant))
        return
    }
    val cells = shown.map { (_, bytes) -> (bytes * width / total).toInt().coerceAtLeast(1) }.toMutableList()
    val widest = cells.indices.maxBy { cells[it] }
    cells[widest] = (cells[widest] + width - cells.sum()).coerceAtLeast(1)
    shown.forEachIndexed { index, (channel, _) -> text(BAR.repeat(cells[index]), Look.Foreground(channel.color())) }
}

private const val LEGEND_GAP = "   "
private const val BAR = "━"
