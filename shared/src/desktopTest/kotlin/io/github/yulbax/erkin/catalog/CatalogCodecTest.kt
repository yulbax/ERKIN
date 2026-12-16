package io.github.yulbax.erkin.catalog

import io.github.yulbax.erkin.builtInCatalog
import io.github.yulbax.erkin.geodata.GeoRuleType
import io.github.yulbax.erkin.vpn.core.RuleSetKind
import io.github.yulbax.erkin.vpn.core.RuleTarget
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CatalogCodecTest {
    @Test
    fun theBuiltInCatalogIsReadWithoutSkippingAnything() {
        val raw = Json.parseToJsonElement(BUILT_IN_CATALOG).jsonObject
        fun count(key: String) = raw.getValue(key).jsonArray.size

        assertEquals(count("groups"), builtInCatalog.groups.size)
        assertEquals(count("ruleSets"), builtInCatalog.ruleSets.size)
        assertEquals(count("siteLists"), builtInCatalog.siteLists.size)
        assertEquals(count("strategies"), builtInCatalog.strategies.size)
        assertEquals(raw.getValue("countries").jsonObject.size, builtInCatalog.countries.size)
        assertEquals(
            listOf(RuleSetKind.DOMAIN, RuleSetKind.IPCIDR),
            builtInCatalog.ruleSet("telegram")?.lists?.map { it.kind }
        )
        assertEquals("category-ru", builtInCatalog.countrySites("RU"))
    }

    @Test
    fun brokenEntriesAreSkippedAndTheRestIsKept() {
        val catalog = CatalogCodec.decode(
            """
            {"groups":[{"id":"ads","names":{"en":"Ads","ru":"Реклама"}},{"id":"Bad Id","names":{"en":"x"}}],
             "ruleSets":[
               {"id":"good","group":"ads","name":"Good","target":"BLOCK","author":"someone","sources":[{"url":"https://example.com/a.txt","kind":"domain"},{"geoip":"RU"}],"future":1},
               {"id":"half-broken","group":"ads","name":"Half","target":"block","author":"someone","sources":[{"url":"https://example.com/b.txt","kind":"domain"},{"url":"http://example.com/c.txt","kind":"domain"}]},
               {"id":"no-group","group":"missing","name":"X","target":"block","author":"someone","sources":[{"geosite":"ads"}]},
               {"id":"bad-target","group":"ads","name":"X","target":"teleport","author":"someone","sources":[{"geosite":"ads"}]}
             ],
             "strategies":["-s1 -q1","-s1 -q1","rm -rf /;"],
             "countries":{"RU":"category-ru","xx":"nope"}}
            """
        )!!

        assertEquals(listOf("ads"), catalog.groups.map { it.id })
        assertEquals("Реклама", catalog.groups.single().names.pick("ru"))
        assertEquals("Ads", catalog.groups.single().names.pick("de"))
        assertEquals(listOf("good"), catalog.ruleSets.map { it.id })
        assertEquals(RuleTarget.BLOCK, catalog.ruleSets.single().target)
        assertEquals(CatalogSource.Geo(GeoRuleType.GEOIP, "ru"), catalog.ruleSets.single().sources.last())
        assertEquals(listOf("-s1 -q1"), catalog.strategies)
        assertEquals(mapOf("RU" to "category-ru"), catalog.countries)
    }

    @Test
    fun aCatalogWithoutGroupsIsRejected() {
        assertNull(CatalogCodec.decode("""{"groups":[],"ruleSets":[]}"""))
        assertNull(CatalogCodec.decode("<html>"))
        assertNull(CatalogCodec.decode("[]"))
    }

    @Test
    fun hiddenSetsAreNotOffered() {
        val catalog = CatalogCodec.decode(
            """
            {"groups":[{"id":"ads","names":{"en":"Ads"}}],
             "ruleSets":[
               {"id":"b","group":"ads","name":"Beta","target":"block","author":"someone","sources":[{"geosite":"ads"}]},
               {"id":"a","group":"ads","name":"alpha","target":"block","author":"someone","sources":[{"geosite":"ads"}]},
               {"id":"old","group":"ads","name":"Old","target":"block","author":"someone","hidden":true,"sources":[{"geosite":"ads"}]}
             ]}
            """
        )!!

        assertEquals(listOf("a", "b"), catalog.offered(catalog.groups.single()).map { it.id })
        assertEquals("Old", catalog.ruleSet("old")?.name)
    }
}
