package io.github.yulbax.erkin.ui.viewmodel

import io.github.yulbax.erkin.data.InstalledApp
import org.junit.Assert.assertEquals
import org.junit.Test

class RuleAppChoicesTest {

    @Test
    fun aFoundProgramIsChosenByItsPath() {
        val curl = InstalledApp("/usr/bin/curl", "curl", isSystemApp = false, isLaunchable = true, path = "/usr/bin/curl")
        assertEquals(listOf(RuleAppChoice("/usr/bin/curl", "curl", "/usr/bin/curl", regular = true)), programChoices(listOf(curl)))
    }
}
