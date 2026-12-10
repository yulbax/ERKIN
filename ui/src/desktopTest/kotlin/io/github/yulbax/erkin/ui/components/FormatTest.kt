package io.github.yulbax.erkin.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {
    @Test
    fun speedAndSizeUseTheSameUnits() {
        assertEquals("${formatBytes(1_500_000)}/s", formatRate(1_500_000))
        assertEquals("1.4 MB", formatBytes(1_500_000))
        assertEquals("512 B/s", formatRate(512))
    }
}
