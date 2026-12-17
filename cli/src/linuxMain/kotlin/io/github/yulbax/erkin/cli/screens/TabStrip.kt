package io.github.yulbax.erkin.cli.screens

import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.prefixWithin
import io.github.yulbax.erkin.cli.tui.textWidth

internal class TabStrip(val labels: Map<Tab, String>, val roomy: Boolean)

internal fun TuiFrame.roomyTabsWidth(): Int = Tab.entries.sumOf { textWidth(roomyLabel(it)) + ROOMY_PADDING }

internal fun TuiFrame.tabStrip(selected: Tab): TabStrip {
    if (roomyTabsWidth() <= size.columns) return TabStrip(Tab.entries.associateWith(::roomyLabel), roomy = true)
    val titles = Tab.entries.associateWith { Tr(it.title) }
    val widths = titles.values.map { textWidth(it) }
    val longest = (widths.max() downTo MIN_TITLE).firstOrNull { limit ->
        widths.sumOf { minOf(it, limit) + DIGIT_WIDTH } + widths.size + 1 <= size.columns
    }
    return TabStrip(
        titles.mapValues { (tab, title) ->
            if (longest == null && tab != selected) tab.digit.toString() else "${tab.digit} ${shortened(title, longest ?: textWidth(title))}"
        },
        roomy = longest == null
    )
}

private fun roomyLabel(tab: Tab): String = "${tab.digit} ${Tr(tab.title)}"

private fun TuiFrame.shortened(title: String, width: Int): String =
    if (textWidth(title) <= width) title else prefixWithin(title, width - 1).trimEnd() + "."

private const val ROOMY_PADDING = 3
private const val DIGIT_WIDTH = 2
private const val MIN_TITLE = 4
