package io.github.yulbax.erkin.ui.viewmodel

import io.github.yulbax.erkin.catalog.CatalogCodec
import io.github.yulbax.erkin.rulelist.RuleListState
import io.github.yulbax.erkin.vpn.core.RoutingRule
import io.github.yulbax.erkin.vpn.core.RuleCondition
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleFormTest {
    private val catalog = requireNotNull(
        CatalogCodec.decode(
            """{"groups":[{"id":"all","names":{"en":"All"}}],"ruleSets":[""" +
                """{"id":"telegram","group":"all","name":"Telegram","target":"vpn","author":"a","sources":[{"geosite":"telegram"}]},""" +
                """{"id":"chatgpt","group":"all","name":"ChatGPT","target":"vpn","author":"a","sources":[{"geosite":"openai"}]},""" +
                """{"id":"ads","group":"all","name":"Ads","target":"block","author":"a","sources":[{"geosite":"ads"}]}]}"""
        )
    )
    private val telegram = RuleCondition(RuleMatch.CATALOG, "telegram")
    private val chatgpt = RuleCondition(RuleMatch.CATALOG, "chatgpt")
    private val ads = RuleCondition(RuleMatch.CATALOG, "ads")
    private val domain = RuleCondition(RuleMatch.DOMAIN_SUFFIX, "example.com")

    @Test
    fun aNewRuleTakesTheChannelItsPresetsAgreeOn() {
        val agreed = RuleForm().withConditions(listOf(telegram, domain, chatgpt), catalog)

        assertEquals(RoutingRule(listOf(telegram, domain, chatgpt), RuleTarget.VPN), agreed.rule)
        assertEquals(RuleTarget.DIRECT, RuleForm().withConditions(listOf(domain), catalog).target)
    }

    @Test
    fun presetsThatDisagreeLeaveTheChoiceToTheUser() {
        val mixed = RuleForm().withConditions(listOf(telegram, ads), catalog)
        assertNull(mixed.target)
        assertNull(mixed.rule)

        assertEquals(RuleTarget.BLOCK, mixed.withConditions(listOf(ads), catalog).target)
        assertEquals(RuleTarget.DIRECT, mixed.withConditions(listOf(domain), catalog).target)

        val chosen = mixed.withTarget(RuleTarget.BYEDPI)
        assertEquals(RuleTarget.BYEDPI, chosen.rule?.target)
        assertEquals(RuleTarget.BYEDPI, chosen.withConditions(listOf(telegram, chatgpt), catalog).target)
    }

    @Test
    fun anExistingRuleKeepsItsChannelAndServer() {
        val saved = RoutingRule(listOf(domain), RuleTarget.VPN, serverId = 7, app = "org.app")
        val form = RuleForm.of(saved, isNew = false).withConditions(listOf(domain, ads), catalog)

        assertEquals(saved.copy(conditions = listOf(domain, ads)), form.rule)
        assertNull(form.withTarget(RuleTarget.DIRECT).serverId)
        assertNull(form.withConditions(emptyList(), catalog).rule)
    }

    @Test
    fun editingReplacesOneConditionInItsPlace() {
        assertEquals(listOf(telegram, chatgpt, ads), listOf(telegram, domain, ads).replacing(domain, listOf(chatgpt)))
        assertEquals(listOf(telegram, ads), listOf(telegram, domain, ads).replacing(domain, listOf(telegram)))
        assertEquals(listOf(telegram, domain), listOf(telegram).replacing(null, listOf(telegram, domain)))
    }

    @Test
    fun togglingAddsAConditionAndTakesItAway() {
        assertEquals(listOf(telegram, chatgpt), listOf(telegram).toggling(chatgpt))
        assertEquals(listOf(chatgpt), listOf(telegram, chatgpt).toggling(telegram))
    }

    @Test
    fun aSummaryNamesTheOtherConditionsOrTheFirstBrokenOne() {
        val ads = ConditionText("Ads", "Own link", broken = false)
        val site = ConditionText("example.com", "Domain", broken = false)
        val failed = ConditionText("blocked.txt", "Not a list", broken = true)

        assertEquals(RuleSummary("Ads", "Own link", broken = false), RuleSummary.of(listOf(ads)))
        assertEquals(RuleSummary("blocked.txt", "Not a list", broken = true), RuleSummary.of(listOf(failed)))
        assertEquals(RuleSummary("Ads +2", "example.com · Ads", broken = false), RuleSummary.of(listOf(ads, site, ads)))
        assertEquals(RuleSummary("Ads +1", "blocked.txt: Not a list", broken = true), RuleSummary.of(listOf(ads, failed)))
    }

    @Test
    fun titlesAndProblemsComeFromTheConditions() {
        assertEquals("Telegram", ruleTitle(listOf("Telegram")))
        assertEquals("Telegram +2", ruleTitle(listOf("Telegram", "Ads", "example.com")))

        assertTrue(RuleCondition(RuleMatch.CATALOG, "gone").isBroken(emptyMap(), catalog))
        assertFalse(telegram.isBroken(emptyMap(), catalog))
        assertEquals(RuleListState(), RuleCondition(RuleMatch.RULE_SET, "https://example.com/a.txt").listState(emptyMap()))
        assertNull(domain.listState(emptyMap()))
    }
}
