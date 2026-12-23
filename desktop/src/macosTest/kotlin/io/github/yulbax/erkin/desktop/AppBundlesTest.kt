package io.github.yulbax.erkin.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppBundlesTest {
    private val chrome = "/Applications/Google Chrome.app"

    @Test
    fun helpersBelongToTheOutermostBundle() {
        val helper = "$chrome/Contents/Frameworks/Google Chrome Framework.framework/Helpers/Google Chrome Helper.app/Contents/MacOS/Google Chrome Helper"
        assertEquals(chrome, AppBundles.of(helper))
        assertEquals(chrome, AppBundles.of(chrome))
        assertEquals(null, AppBundles.of("/opt/homebrew/bin/curl"))
    }

    @Test
    fun theIdCoversEverythingInsideAndStaysTheSame() {
        val id = AppBundles.idOf("$chrome/Contents/MacOS/Google Chrome")
        assertEquals("$chrome/*", id)
        assertEquals(id, AppBundles.idOf(id))
        assertTrue(AppBundles.isId(id))
        assertFalse(AppBundles.isId("/opt/homebrew/bin/curl"))
        assertEquals("/opt/homebrew/bin/curl", AppBundles.idOf("/opt/homebrew/bin/curl"))
    }
}
