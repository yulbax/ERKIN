package io.github.yulbax.erkin.vpn.core

import io.github.yulbax.erkin.data.LegacyRule
import io.github.yulbax.erkin.data.geo.GeoMigrations
import io.github.yulbax.erkin.builtInCatalog
import io.github.yulbax.erkin.geodata.GeoBase
import io.github.yulbax.erkin.geodata.GeoNeed
import io.github.yulbax.erkin.geodata.GeoNeeds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutingRulesTest {
    @Test
    fun domainZonesAreNormalizedToTheFormTheCoreMatches() {
        assertEquals("ru", RuleMatch.DOMAIN_SUFFIX.normalize(" .RU "))
        assertEquals("xn--p1ai", RuleMatch.DOMAIN_SUFFIX.normalize("рф"))
        assertEquals("youtube.com", RuleMatch.DOMAIN_SUFFIX.normalize("*.youtube.com"))
        assertEquals("www.youtube.com", RuleMatch.DOMAIN.normalize("https://www.youtube.com/watch?v=1"))
        assertEquals("рф", RuleMatch.DOMAIN_SUFFIX.display("xn--p1ai"))
    }

    @Test
    fun valuesThatWouldBreakTheConfigAreRejected() {
        assertNull(RuleMatch.DOMAIN_SUFFIX.normalize(""))
        assertNull(RuleMatch.DOMAIN_SUFFIX.normalize("a,b"))
        assertNull(RuleMatch.DOMAIN.normalize("two words"))
        assertNull(RuleMatch.DOMAIN_KEYWORD.normalize("go,ogle"))
        assertNull(RuleMatch.IP_CIDR.normalize("example.com"))
        assertNull(RuleMatch.IP_CIDR.normalize("300.1.1.1"))
        assertNull(RuleMatch.IP_CIDR.normalize("10.0.0.0/33"))
    }

    @Test
    fun addressesGetAPrefix() {
        assertEquals("1.1.1.1/32", RuleMatch.IP_CIDR.normalize("1.1.1.1"))
        assertEquals("10.0.0.0/8", RuleMatch.IP_CIDR.normalize("10.0.0.0/8"))
        assertEquals("2001:db8:0:0:0:0:0:0/32", RuleMatch.IP_CIDR.normalize("2001:DB8::/32"))
        assertEquals("google", RuleMatch.DOMAIN_KEYWORD.normalize("Google"))
    }

    @Test
    fun ipv6KeepsTheUncompressedFormStoredRulesUse() {
        assertEquals("0:0:0:0:0:0:0:1/128", RuleMatch.IP_CIDR.normalize("::1"))
        assertEquals("fe80:0:0:0:0:0:1:2/64", RuleMatch.IP_CIDR.normalize("FE80::1:2/64"))
        assertEquals("2001:db8:0:0:0:0:0:1/128", RuleMatch.IP_CIDR.normalize("2001:0db8::0001"))
        assertEquals("0:0:0:0:0:0:0:0/0", RuleMatch.IP_CIDR.normalize("::/0"))
        assertEquals("64:ff9b:0:0:0:0:c000:221/96", RuleMatch.IP_CIDR.normalize("64:ff9b::192.0.2.33/96"))
        assertEquals("0:0:0:0:0:ffff:102:304/128", RuleMatch.IP_CIDR.normalize("::ffff:1.2.3.4"))
    }

    @Test
    fun addressesWithoutAHostAreRejected() {
        assertNull(RuleValues.Link.normalize("https://"))
        assertNull(RuleValues.Link.normalize("http://:80/list.txt"))
        assertNull(RuleValues.Domain.normalize("https://user@/x"))
        assertEquals("https://example.com/list.txt", RuleValues.Link.normalize(" https://example.com/list.txt "))
        assertEquals("example.com", RuleValues.Domain.normalize("https://Example.com/path"))
    }

    @Test
    fun installedListsKeepTheirFileNames() {
        assertEquals("1eff600fcaa08eb9", RuleLists.key("https://example.com/ads.txt"))
    }

    @Test
    fun ipv4WithLeadingZerosIsRejected() {
        assertNull(RuleMatch.IP_CIDR.normalize("001.002.003.004"))
    }

    @Test
    fun internationalDomainsAreStoredAsPunycodeAndShownInUnicode() {
        assertEquals("xn--d1acufc.xn--p1ai", RuleMatch.DOMAIN_SUFFIX.normalize("Домен.РФ"))
        assertEquals("домен.рф", RuleMatch.DOMAIN_SUFFIX.format.display("xn--d1acufc.xn--p1ai"))
        assertTrue("RU" in RuleValues.Country.CODES && "XX" !in RuleValues.Country.CODES)
    }

    @Test
    fun aCountryNeedsItsAddressesAndItsDomainCategoryWhenItHasOne() {
        fun needs(match: RuleMatch, value: String) =
            RuleSource.of(RuleCondition(match, value), builtInCatalog).filterIsInstance<RuleSource.Geo>().mapNotNull { it.need }
        assertEquals(listOf(GeoNeed(GeoBase.SITE, "category-ru"), GeoNeed(GeoBase.IP, "ru")), needs(RuleMatch.COUNTRY, "RU"))
        assertEquals(listOf(GeoNeed(GeoBase.SITE, "cn"), GeoNeed(GeoBase.IP, "cn")), needs(RuleMatch.COUNTRY, "CN"))
        assertEquals(listOf(GeoNeed(GeoBase.IP, "de")), needs(RuleMatch.COUNTRY, "DE"))
        assertEquals(emptyList<GeoNeed>(), needs(RuleMatch.DOMAIN_SUFFIX, "ru"))
        assertEquals("RU", RuleMatch.COUNTRY.normalize(" ru "))
        assertNull(RuleMatch.COUNTRY.normalize("xx"))
    }

    @Test
    fun geoConditionsNameTheirDatabaseAndCode() {
        assertEquals(
            listOf(GeoNeed(GeoBase.SITE, "google"), GeoNeed(GeoBase.SITE, "category-ads"), GeoNeed(GeoBase.ASN)),
            GeoNeeds.of("OR,((GEOSITE,google@cn),(NOT,((GEOSITE,!category-ads))),(IP-ASN,13335))")
        )
        assertEquals(emptyList<GeoNeed>(), GeoNeeds.of("GEOIP,lan"))
        assertEquals(emptyList<GeoNeed>(), GeoNeeds.of("RULE-SET,geoip-ru"))
    }

    @Test
    fun severalValuesCanBeTypedAtOnce() {
        val input = ConditionInput.of(RuleMatch.DOMAIN_SUFFIX, " example.com, EXAMPLE.org\nhttps://example.net/path example.com;exam..ple ")

        assertEquals(listOf("example.com", "example.org", "example.net"), input.conditions.map { it.value })
        assertEquals(listOf("exam..ple"), input.invalid)
        assertEquals(emptyList<RuleCondition>(), ConditionInput.of(RuleMatch.DOMAIN, "  ").conditions)
    }

    @Test
    fun legacyCountryAndListRulesBecomeCountryAndRuleSetRules() {
        fun upgraded(type: String, value: String) = LegacyRule(type, value).upgraded().let { it.type to it.value }

        assertEquals("country" to "RU", upgraded("country", "ru"))
        assertEquals("country" to "IR", upgraded("ruleset", GeoMigrations.LEGACY_COUNTRY_URL_PREFIX + "ir" + GeoMigrations.LEGACY_COUNTRY_URL_SUFFIX))
        assertEquals("ruleset" to "https://example.com/ads.txt", upgraded("list", "https://example.com/ads.txt"))
    }
}
