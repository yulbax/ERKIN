package io.github.yulbax.erkin.data.server

import io.github.yulbax.erkin.geodata.GeoBase
import io.github.yulbax.erkin.geodata.GeoInventory
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import io.github.yulbax.erkin.vpn.core.RuleSetKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionRulesTest {

    @Test
    fun rulesProvidersAndSkippedSurviveAStorageRoundTrip() {
        val rules = SubscriptionRules(
            rules = listOf(
                SubscriptionRule("DOMAIN-SUFFIX,openai.com", emptyList(), SubscriptionTarget.VPN),
                SubscriptionRule("IP-CIDR,1.2.3.0/24", listOf("no-resolve"), SubscriptionTarget.BLOCK)
            ),
            providers = listOf(
                SubscriptionProvider(
                    "ads",
                    JsonObject(mapOf("type" to JsonPrimitive("inline"), "payload" to JsonArray(listOf(JsonPrimitive("DOMAIN,a.example")))))
                )
            ),
            skipped = listOf(SkippedRule("SCRIPT,quic,DIRECT", SkipReason.UNSUPPORTED))
        )

        assertEquals(rules, SubscriptionRules.decode(rules.encode()))
    }

    @Test
    fun garbageOrMissingStorageDecodesToNothing() {
        assertNull(SubscriptionRules.decode(null))
        assertNull(SubscriptionRules.decode("not json"))
        assertNull(SubscriptionRules.decode("{}"))
    }

    @Test
    fun providerReferencesAreRenamedInsideNestedConditions() {
        val rule = SubscriptionRule("AND,((RULE-SET,voice),(NETWORK,udp),(RULE-SET,ads))", emptyList(), SubscriptionTarget.DIRECT)

        assertEquals(listOf("voice", "ads"), rule.providers)
        assertEquals("AND,((RULE-SET,x-voice),(NETWORK,udp),(RULE-SET,x-ads))", rule.conditionWith { "x-$it" })
    }

    @Test
    fun onlyHttpMrsAndTextListsWithAKnownBehaviorAreManaged() {
        fun provider(vararg pairs: Pair<String, String>) =
            SubscriptionProvider("p", JsonObject(pairs.associate { it.first to JsonPrimitive(it.second) }))
        val url = "url" to "https://example.org/list"

        assertEquals(
            ManagedList("https://example.org/list", RuleSetKind.DOMAIN),
            provider("type" to "http", "format" to "mrs", "behavior" to "domain", url).managed
        )
        assertEquals(
            ManagedList("https://example.org/list", RuleSetKind.IPCIDR),
            provider("type" to "HTTP", "format" to "text", "behavior" to "ipcidr", url).managed
        )
        assertNull(provider("type" to "http", "behavior" to "domain", url).managed)
        assertNull(provider("type" to "http", "format" to "yaml", "behavior" to "domain", url).managed)
        assertNull(provider("type" to "http", "format" to "mrs", "behavior" to "classical", url).managed)
        assertNull(provider("type" to "inline", "format" to "mrs", "behavior" to "domain", url).managed)
    }

    @Test
    fun rulesOfMissingManagedListsAreLeftOutWithTheirProviders() {
        val ready = managedProvider("ready", "https://example.org/ready.mrs")
        val missing = managedProvider("missing", "https://example.org/missing.mrs")
        val rules = SubscriptionRules(
            rules = listOf(
                SubscriptionRule("RULE-SET,ready", emptyList(), SubscriptionTarget.DIRECT),
                SubscriptionRule("RULE-SET,missing", emptyList(), SubscriptionTarget.DIRECT),
                SubscriptionRule("AND,((RULE-SET,ready),(NOT,((RULE-SET,missing)))),DIRECT", emptyList(), SubscriptionTarget.BLOCK),
                SubscriptionRule("DOMAIN,a.example", emptyList(), SubscriptionTarget.VPN)
            ),
            providers = listOf(ready, missing),
            skipped = emptyList()
        )

        val available = rules.available({ it.url == "https://example.org/ready.mrs" }, { true })

        assertEquals(listOf("RULE-SET,ready", "DOMAIN,a.example"), available.rules.map { it.condition })
        assertEquals(listOf(ready), available.providers)
        assertEquals(rules, rules.available({ true }, { true }))
        assertTrue(rules.isWaiting(rules.rules[1], setOf("https://example.org/missing.mrs")))
        assertFalse(rules.isWaiting(rules.rules[0], setOf("https://example.org/missing.mrs")))
    }

    @Test
    fun geoRulesWaitForTheDatabaseAndTheirCode() {
        val rules = SubscriptionRules(
            rules = listOf(
                SubscriptionRule("GEOIP,RU", emptyList(), SubscriptionTarget.DIRECT),
                SubscriptionRule("GEOSITE,youtube@cn", emptyList(), SubscriptionTarget.VPN),
                SubscriptionRule("AND,((NETWORK,udp),(IP-ASN,13335))", emptyList(), SubscriptionTarget.BLOCK),
                SubscriptionRule("GEOIP,lan", emptyList(), SubscriptionTarget.DIRECT),
                SubscriptionRule("DOMAIN,a.example", emptyList(), SubscriptionTarget.VPN)
            ),
            providers = emptyList(),
            skipped = emptyList()
        )
        val inventory = GeoInventory(mapOf(GeoBase.IP to setOf("ru"), GeoBase.SITE to setOf("google")))

        val available = rules.available({ true }, inventory::has)

        assertEquals(listOf("GEOIP,RU", "GEOIP,lan", "DOMAIN,a.example"), available.rules.map { it.condition })
        assertEquals(setOf(GeoBase.ASN), inventory.missing(rules.geoNeeds))
    }

    @Test
    fun aBlobStoredWithTheRetiredGeoSkipReasonDropsIt() {
        val blob = """{"rules":[{"condition":"DOMAIN,a.example","options":[],"target":"VPN"}],"providers":{},"skipped":[{"text":"GEOIP,CN,DIRECT","reason":"GEODATA"}]}"""

        assertEquals(emptyList<SkippedRule>(), SubscriptionRules.decode(blob)?.skipped)
    }

    @Test
    fun theStoredFormatStaysTheSame() {
        val rules = SubscriptionRules(
            rules = listOf(SubscriptionRule("RULE-SET,ads", listOf("no-resolve"), SubscriptionTarget.BLOCK)),
            providers = listOf(managedProvider("ads", "https://example.org/ads.mrs")),
            skipped = listOf(SkippedRule("SCRIPT,quic,DIRECT", SkipReason.UNSUPPORTED))
        )

        assertEquals(
            """{"rules":[{"condition":"RULE-SET,ads","options":["no-resolve"],"target":"BLOCK"}],""" +
                """"providers":{"ads":{"type":"http","format":"mrs","behavior":"domain","url":"https://example.org/ads.mrs"}},""" +
                """"skipped":[{"text":"SCRIPT,quic,DIRECT","reason":"UNSUPPORTED"}]}""",
            rules.encode()
        )
    }

    private fun managedProvider(name: String, url: String) = SubscriptionProvider(
        name,
        JsonObject(mapOf("type" to JsonPrimitive("http"), "format" to JsonPrimitive("mrs"), "behavior" to JsonPrimitive("domain"), "url" to JsonPrimitive(url)))
    )

    @Test
    fun anEmptyResultHasNeitherRulesNorSkipped() {
        assertTrue(SubscriptionRules(emptyList(), emptyList(), emptyList()).isEmpty)
    }
}
