package io.github.yulbax.erkin.ui.viewmodel

import io.github.yulbax.erkin.catalog.CatalogCodec
import io.github.yulbax.erkin.vpn.core.RuleMatch
import org.junit.Assert.assertEquals
import org.junit.Test

class RuleOriginTest {
    private val catalog = requireNotNull(
        CatalogCodec.decode(
            """{"groups":[{"id":"ads","names":{"en":"Ads"}}],"ruleSets":[""" +
                """{"id":"list","group":"ads","name":"Big list","target":"block","author":"someone","sources":[{"url":"https://example.com/a.txt","kind":"domain"}]}]}"""
        )
    )

    @Test
    fun aRuleComesFromWhereItsConditionWasChosen() {
        assertEquals(RuleOrigin.Preset(catalog.groups.single()), RuleOrigin.of(RuleMatch.CATALOG, "list", catalog))
        assertEquals(RuleOrigin.MissingPreset, RuleOrigin.of(RuleMatch.CATALOG, "gone", catalog))
        assertEquals(RuleOrigin.Kind(ConditionKind.SITES), RuleOrigin.of(RuleMatch.GEOSITE, "google@cn", catalog))
        assertEquals(RuleOrigin.Kind(ConditionKind.COUNTRIES), RuleOrigin.of(RuleMatch.COUNTRY, "DE", catalog))
        assertEquals(RuleOrigin.Kind(ConditionKind.NETWORKS), RuleOrigin.of(RuleMatch.GEOIP, "telegram", catalog))
        assertEquals(RuleOrigin.OwnList, RuleOrigin.of(RuleMatch.RULE_SET, "https://example.com/b.txt", catalog))
        assertEquals(RuleOrigin.Typed(RuleMatch.DOMAIN_SUFFIX), RuleOrigin.of(RuleMatch.DOMAIN_SUFFIX, "ru", catalog))
    }
}
