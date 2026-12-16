package io.github.yulbax.erkin.geodata

import io.github.yulbax.erkin.vpn.core.RuleValues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GeoCodeTest {
    @Test
    fun attributeVariantsGroupUnderTheirCategory() {
        val codes = GeoCode.listOf(listOf("google@ads", "telegram", "google", "google@!cn"))

        assertEquals(listOf(GeoCode("google", listOf("!cn", "ads")), GeoCode("telegram")), codes)
        assertEquals("google@ads", codes.first().code("ads"))
        assertEquals(2, GeoCode.count(listOf("google", "google@ads", "telegram")))
    }

    @Test
    fun searchPutsExactAndPrefixMatchesBeforeWordsAndSubstrings() {
        val codes = listOf("category-telemetry", "rostelecom", "telegram", "telekom", "tele").map { GeoCode(it) }

        assertEquals(
            listOf("tele", "telekom", "telegram", "category-telemetry", "rostelecom"),
            GeoCode.search(codes, " Tele").map { it.name }
        )
    }

    @Test
    fun networksAreTheIpCodesThatAreNotCountries() {
        val inventory = GeoInventory(mapOf(GeoBase.IP to setOf("ru", "telegram", "cn-without-bgp", "private")))

        assertEquals(listOf("cn-without-bgp", "private", "telegram"), inventory.networks)
        assertNull(GeoInventory().sites)
        assertNull(RuleValues.GeoIp.normalize("RU"))
        assertEquals("google@ads", RuleValues.GeoSite.normalize(" Google@ADS "))
    }
}
