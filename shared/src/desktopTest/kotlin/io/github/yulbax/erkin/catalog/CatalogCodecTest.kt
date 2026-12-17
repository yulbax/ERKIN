package io.github.yulbax.erkin.catalog

import io.github.yulbax.erkin.builtInCatalog
import io.github.yulbax.erkin.geodata.GeoRuleType
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleTarget
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
            listOf(CatalogSource.Geo(GeoRuleType.GEOSITE, "telegram"), CatalogSource.Geo(GeoRuleType.GEOIP, "telegram")),
            builtInCatalog.ruleSet("telegram")?.sources
        )
        assertFalse(builtInCatalog.ruleSet("telegram")?.downloadable == true)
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
    fun everyShownSetIsAPresetAndSetsWithListsAreDownloadable() {
        val catalog = CatalogCodec.decode(
            """
            {"groups":[{"id":"ads","names":{"en":"Ads"}}],
             "ruleSets":[
               {"id":"b","group":"ads","name":"Beta","target":"block","author":"someone","sources":[{"geosite":"ads"}]},
               {"id":"a","group":"ads","name":"alpha","target":"block","author":"someone","sources":[{"geosite":"ads"}]},
               {"id":"old","group":"ads","name":"Old","target":"block","author":"someone","hidden":true,"sources":[{"geosite":"ads"}]},
               {"id":"list","group":"ads","name":"List","target":"block","author":"someone","sources":[{"geosite":"ads"},{"url":"https://example.com/ads.txt","kind":"domain"}]}
             ]}
            """
        )!!
        val group = catalog.groups.single()

        assertEquals(listOf("a", "b", "list"), catalog.presetGroups.single().second.map { it.id })
        assertEquals(group, catalog.group("ads"))
        assertEquals("a", catalog.preset(RuleMatch.CATALOG, "a")?.id)
        assertEquals("list", catalog.preset(RuleMatch.CATALOG, "list")?.id)
        assertTrue(catalog.ruleSet("list")?.downloadable == true)
        assertFalse(catalog.ruleSet("a")?.downloadable == true)
        assertNull(catalog.preset(RuleMatch.RULE_SET, "a"))
        assertTrue(catalog.lacks(RuleMatch.CATALOG, "missing"))
        assertFalse(catalog.lacks(RuleMatch.CATALOG, "old"))
        assertFalse(catalog.lacks(RuleMatch.RULE_SET, "missing"))
        assertEquals(listOf("a", "b", "list"), catalog.findPresets(" ADS ").single().second.map { it.id })
        assertEquals(listOf("a"), catalog.findPresets("alp").single().second.map { it.id })
        assertEquals(emptyList<Any>(), catalog.findPresets("nothing"))
        assertEquals("Old", catalog.ruleSet("old")?.name)
    }
}
