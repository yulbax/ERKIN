package io.github.yulbax.erkin.ui.viewmodel

import io.github.yulbax.erkin.util.LogLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class LogViewTest {

    @Test
    fun aLineIsSplitIntoLevelTimeAndTaggedMessage() {
        val line = LogLine("[app] 12-14 09:28:06.148 W/Servers: add server: +4", 0)

        assertEquals(LogLevel.WARN, line.level)
        assertEquals("09:28:06", line.time)
        assertEquals("Servers: add server: +4", line.full)
    }

    @Test
    fun anUntaggedLineIsNamedByItsSourceAndExtraLinesAreFolded() {
        val line = LogLine("[core] 12-14 09:28:06.148 E: dial failed\nat proxy\nat route", 0)

        assertEquals(LogLevel.ERROR, line.level)
        assertEquals("core: dial failed …", line.summary)
        assertEquals("core: dial failed\nat proxy\nat route", line.full)
    }

    @Test
    fun theViewKeepsLinesFromTheChosenLevelThatMatchTheQuery() {
        val entries = listOf(
            "[app] 12-14 09:00:00.000 I/Vpn: started",
            "[core] 12-14 09:00:01.000 W: dial example.com failed",
            "[core] 12-14 09:00:02.000 E: dial example.org failed",
            "[app] 12-14 09:00:03.000 W/Servers: example.com unreachable"
        )
        val view = LogView()
        view.showFrom(LogLevel.WARN)
        view.search("EXAMPLE.COM")

        assertEquals(listOf(1L, 3L), view.visible(entries).map { it.sequence })
    }

    @Test
    fun onlyNewLinesAreParsedAndKeptLinesKeepTheirSequence() {
        val first = List(3) { "[app] 12-14 09:00:0$it.000 I/Vpn: line $it" }
        val view = LogView()
        val before = view.visible(first)
        val next = first.drop(1) + "[app] 12-14 09:00:09.000 W/Vpn: line 3"
        val after = view.visible(next)

        assertEquals(listOf(1L, 2L, 3L), after.map { it.sequence })
        assertSame(before[1], after[0])
        assertSame(before[2], after[1])
        assertEquals(LogLevel.WARN, after[2].level)
    }

    @Test
    fun aClearedLogStartsOver() {
        val view = LogView()
        view.visible(List(2) { "[app] 12-14 09:00:0$it.000 I/Vpn: line $it" })
        val fresh = view.visible(listOf("[app] 12-14 09:01:00.000 I/Vpn: again"))

        assertEquals(listOf(2L), fresh.map { it.sequence })
        assertEquals("Vpn: again", fresh.single().full)
    }

    @Test
    fun onlyWarningsAndErrorsAreColouredByLevel() {
        val colors = LogColors.Dark

        assertEquals(colors.text, colors.message(LogLevel.INFO))
        assertEquals(colors.level(LogLevel.WARN), colors.message(LogLevel.WARN))
        assertEquals(colors.level(LogLevel.ERROR), colors.message(LogLevel.ERROR))
    }
}
