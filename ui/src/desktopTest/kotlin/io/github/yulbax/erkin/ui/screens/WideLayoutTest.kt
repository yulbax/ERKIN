package io.github.yulbax.erkin.ui.screens

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import io.github.yulbax.erkin.ui.screens.erkin.needsTwoColumns
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WideLayoutTest {
    @Test
    fun theMenuIsPinnedOnTabletsAndTvsButNotOnPhones() {
        assertTrue(PinnedMenu.fits(DpSize(640.dp, 780.dp)))
        assertTrue(PinnedMenu.fits(DpSize(960.dp, 540.dp)))
        assertFalse(PinnedMenu.fits(DpSize(639.dp, 780.dp)))
        assertFalse(PinnedMenu.fits(DpSize(411.dp, 860.dp)))
        assertFalse(PinnedMenu.fits(DpSize(860.dp, 411.dp)))
    }

    @Test
    fun theHomeSplitsOnlyWhenTheListHasNoRoomUnderTheCard() {
        assertTrue(needsTwoColumns(680.dp, 476.dp))
        assertTrue(needsTwoColumns(860.dp, 300.dp))
        assertFalse(needsTwoColumns(920.dp, 716.dp))
        assertFalse(needsTwoColumns(1000.dp, 736.dp))
        assertFalse(needsTwoColumns(411.dp, 500.dp))
    }
}
