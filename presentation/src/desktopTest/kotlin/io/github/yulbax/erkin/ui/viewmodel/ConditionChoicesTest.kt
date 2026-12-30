package io.github.yulbax.erkin.ui.viewmodel

import io.github.yulbax.erkin.vpn.core.RuleCondition
import io.github.yulbax.erkin.catalog.Catalog
import io.github.yulbax.erkin.catalog.CatalogCodec
import io.github.yulbax.erkin.catalog.CatalogSetState
import io.github.yulbax.erkin.geodata.GeoBase
import io.github.yulbax.erkin.geodata.GeoCode
import io.github.yulbax.erkin.geodata.GeoInventory
import io.github.yulbax.erkin.vpn.core.RuleMatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConditionChoicesTest {
    private val catalog = requireNotNull(
        CatalogCodec.decode(
            """{"groups":[{"id":"services","names":{"en":"Services"}},{"id":"ads","names":{"en":"Ads"}}],"ruleSets":[""" +
                """{"id":"telegram","group":"services","name":"Telegram","target":"vpn","author":"someone","sources":[{"geosite":"telegram"},{"geoip":"telegram"}]},""" +
                """{"id":"ads","group":"ads","name":"Ad blocking","target":"block","author":"someone","sources":[{"geosite":"category-ads-all"}]},""" +
                """{"id":"list","group":"ads","name":"Big list","target":"block","author":"someone","sources":[{"url":"https://example.com/a.mrs","kind":"domain"}]}]}"""
        )
    )
    private val inventory = GeoInventory(
        mapOf(
            GeoBase.SITE to setOf("google", "google@cn", "google@ads", "telegram", "category-ads-all"),
            GeoBase.IP to setOf("telegram", "google", "private", "de")
        )
    )
    private val countries = listOf(Country("DE", "Germany"), Country("NL", "Netherlands"))

    private fun choices(
        vararg chosen: RuleCondition,
        catalog: Catalog = this.catalog,
        load: PresetLoad = PresetLoad.IDLE,
        inventory: GeoInventory = this.inventory,
        downloads: Map<String, CatalogSetState> = emptyMap()
    ) = ConditionChoices(chosen.toSet(), catalog, load, inventory, countries, downloads)

    @Test
    fun theFirstLevelOffersPresetsAndEveryKind() {
        assertEquals(
            listOf(ConditionRow.Presets(PresetsState.AVAILABLE)) + ConditionKind.entries.map { ConditionRow.Kind(it) },
            choices().rows(ConditionPage.Kinds, "")
        )
    }

    @Test
    fun presetsAreLoadingUntilTheDownloadEndsAndThenFailedOrNone() {
        val empty = Catalog()
        fun state(load: PresetLoad) = (choices(catalog = empty, load = load).rows(ConditionPage.Kinds, "").first() as ConditionRow.Presets).state

        assertEquals(PresetsState.LOADING, state(PresetLoad.IDLE))
        assertEquals(PresetsState.LOADING, state(PresetLoad.LOADING))
        assertEquals(PresetsState.FAILED, state(PresetLoad.FAILED))
        assertEquals(PresetsState.NONE, state(PresetLoad.LOADED))
    }

    @Test
    fun searchOnTheFirstLevelFindsPresetsCountriesNetworksAndSitesInThatOrder() {
        val rows = choices().rows(ConditionPage.Kinds, " Tele ")

        assertEquals(
            listOf("preset:telegram", "network:telegram", "site:telegram"),
            rows.map { it.key }
        )
        assertTrue(rows.all { it is ConditionRow.Preset && it.found || it is ConditionRow.Network && it.found || it is ConditionRow.Site && it.found })
        assertEquals(listOf("country:DE"), choices().rows(ConditionPage.Kinds, "de").map { it.key })
    }

    @Test
    fun thePresetsPageGroupsEveryPresetAndCarriesListDownloads() {
        val downloading = CatalogSetState(ready = false, downloading = true, updatedAt = null)
        val rows = choices(downloads = mapOf("list" to downloading)).rows(ConditionPage.Presets, "")

        assertEquals(
            listOf("group:services", "preset:telegram", "group:ads", "preset:ads", "preset:list"),
            rows.map { it.key }
        )
        assertEquals(downloading, rows.filterIsInstance<ConditionRow.Preset>().single { it.set.id == "list" }.download)
        assertEquals(listOf(PresetFetch.NONE, PresetFetch.NONE, PresetFetch.DOWNLOADING), rows.filterIsInstance<ConditionRow.Preset>().map { it.fetch })
        assertEquals(PresetFetch.ON_PICK, choices().rows(ConditionPage.Presets, "").filterIsInstance<ConditionRow.Preset>().single { it.set.id == "list" }.fetch)
        assertEquals(listOf("group:ads", "preset:ads"), choices().rows(ConditionPage.Presets, "ads").map { it.key })
    }

    @Test
    fun theChosenConditionIsCheckedOnItsPage() {
        val preset = choices(RuleCondition(RuleMatch.CATALOG, "telegram")).rows(ConditionPage.Presets, "")
        val site = choices(RuleCondition(RuleMatch.GEOSITE, "google@cn")).rows(ConditionPage.Sites, "google")
        val google = GeoCode("google", listOf("ads", "cn"))
        val attributes = choices(RuleCondition(RuleMatch.GEOSITE, "google@cn")).rows(ConditionPage.Attributes(google), "")

        assertEquals(listOf("preset:telegram"), preset.filter { it is ConditionRow.Preset && it.checked }.map { it.key })
        assertEquals(ConditionRow.Site(google, checked = true, found = false), site.single())
        assertEquals(listOf(false, false, true), attributes.map { (it as ConditionRow.Attribute).checked })
        assertEquals(listOf(null, "ads", "cn"), attributes.map { (it as ConditionRow.Attribute).attribute })
    }

    @Test
    fun aMissingBaseIsOfferedForDownloadOnItsPage() {
        val none = choices(inventory = GeoInventory())

        assertEquals(listOf(ConditionRow.MissingBase(GeoBase.SITE)), none.rows(ConditionPage.Sites, ""))
        assertEquals(listOf(ConditionRow.MissingBase(GeoBase.IP)), none.rows(ConditionPage.Networks, ""))
        assertEquals(listOf("country:DE", "country:NL"), none.rows(ConditionPage.Countries, "").map { it.key })
    }

    @Test
    fun networksLeaveOutCountryCodesAndAttributesFilterBySearch() {
        val google = GeoCode("google", listOf("ads", "cn"))

        assertEquals(listOf("network:google", "network:private", "network:telegram"), choices().rows(ConditionPage.Networks, "").map { it.key })
        assertEquals(listOf("attribute:", "attribute:cn"), choices().rows(ConditionPage.Attributes(google), "CN").map { it.key })
        assertEquals(emptyList<ConditionRow>(), choices().rows(ConditionPage.Manual, ""))
    }
}
