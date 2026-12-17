package io.github.yulbax.erkin.cli.screens

import io.github.yulbax.erkin.cli.tui.Button
import io.github.yulbax.erkin.cli.tui.KeyColumn
import io.github.yulbax.erkin.cli.tui.Keys
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.prefixWithin
import io.github.yulbax.erkin.cli.tui.textWidth

internal fun TuiFrame.keyBarRows(keys: Keys) {
    val slots = (room() / SLOT_MIN_WIDTH).coerceIn(1, MAX_SLOTS)
    val width = room() / slots
    keys.columns.toList().chunked(slots).forEach { columns ->
        LINES.forEach { line ->
            row {
                text(" ".repeat(INDENT))
                columns.forEach { column -> button(line(column), column.buttons.maxOf { textWidth(it.key.sign) }, width) }
                filler()
            }
        }
    }
}

private fun TuiFrame.button(button: Button, signWidth: Int, width: Int) {
    val sign = button.key.sign
    val room = width - signWidth - 2
    val label = if (textWidth(button.label) <= room) button.label else prefixWithin(button.label, room - 1) + "."
    val off = Look.Foreground(Theme.current.outlineVariant)
    text(sign + " ".repeat(signWidth - textWidth(sign) + 1), if (button.enabled) Look.Foreground(Theme.current.primary) else off, Look.Bold)
    text(label + " ".repeat(room + 1 - textWidth(label)), if (button.enabled) Look.Foreground(Theme.current.onSurfaceVariant) else off)
}

private fun TuiFrame.room(): Int = (size.columns - INDENT * 2).coerceAtLeast(1)

private val LINES: List<(KeyColumn) -> Button> = listOf({ column: KeyColumn -> column.above }, { column: KeyColumn -> column.below })
private const val SLOT_MIN_WIDTH = 13
private const val MAX_SLOTS = 8
private const val INDENT = 1
