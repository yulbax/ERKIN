package io.github.yulbax.erkin.cli.screens.rules

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.yulbax.erkin.cli.screens.Ask
import io.github.yulbax.erkin.cli.screens.ChoiceOption
import io.github.yulbax.erkin.cli.screens.Navigator
import io.github.yulbax.erkin.cli.screens.Snackbar
import io.github.yulbax.erkin.cli.screens.TuiModels
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Glyph
import io.github.yulbax.erkin.catalog.Catalog
import io.github.yulbax.erkin.catalog.CatalogRuleSet
import io.github.yulbax.erkin.catalog.CatalogSetState
import io.github.yulbax.erkin.data.rules.RoutingRuleEntity
import io.github.yulbax.erkin.geodata.GeoBase
import io.github.yulbax.erkin.geodata.GeoBaseState
import io.github.yulbax.erkin.rulelist.RuleListError
import io.github.yulbax.erkin.rulelist.RuleListException
import io.github.yulbax.erkin.rulelist.RuleListState
import io.github.yulbax.erkin.ui.viewmodel.RuleAppChoice
import io.github.yulbax.erkin.ui.viewmodel.AppSearch
import io.github.yulbax.erkin.ui.viewmodel.GeoChoices
import io.github.yulbax.erkin.ui.viewmodel.PresetChoices
import io.github.yulbax.erkin.ui.viewmodel.ServerChoices
import io.github.yulbax.erkin.vpn.core.RuleListSource
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleTarget
import io.github.yulbax.erkin.vpn.core.RuleValues

internal class AddLinkForm {
    var link: String = ""
    var name: String = ""
}

internal sealed interface RuleSetEntry {
    val name: String

    class Link(val url: String, override val name: String, val state: RuleListState) : RuleSetEntry

    class Shared(val set: CatalogRuleSet, val state: CatalogSetState?) : RuleSetEntry {
        override val name: String get() = set.name
    }
}

internal class RuleSetsView(
    val states: Map<String, RuleListState>,
    val usage: Map<String, List<RoutingRuleEntity>>,
    val catalog: Catalog,
    val catalogSets: List<CatalogRuleSet>,
    val catalogStates: Map<String, CatalogSetState>,
    val catalogUsage: Map<String, List<RoutingRuleEntity>>,
    val choices: ServerChoices,
    val apps: List<RuleAppChoice>,
    val geo: Map<GeoBase, GeoBaseState>,
    presets: PresetChoices,
    appSearch: AppSearch,
    geoChoices: GeoChoices
) {
    val library: List<RuleSetEntry> = (
        states.map { (url, state) -> RuleSetEntry.Link(url, ruleSetName(url, state), state) } +
            catalogSets.map { set -> RuleSetEntry.Shared(set, catalogStates[set.id]) }
        ).sortedBy { it.name.lowercase() }

    val environment = RuleEnvironment(choices, apps, appSearch, states, catalogSets, catalog, presets, geoChoices)
}

internal class RuleSetsSession(models: TuiModels, val navigator: Navigator) {
    private val viewModel = models.ruleSets
    var addLink: AddLinkForm? by mutableStateOf(null)
    var draft: RuleDraft? by mutableStateOf(null)

    fun view() = RuleSetsView(viewModel.states.value, viewModel.usage.value, viewModel.catalog.value, viewModel.catalogSets.value, viewModel.catalogStates.value, viewModel.catalogUsage.value, viewModel.serverChoices.value, viewModel.apps.value, viewModel.geoStates.value, viewModel.presets, viewModel.appSearch, viewModel.geo)

    fun startAddLink() {
        addLink = AddLinkForm()
    }

    fun submitLink(form: AddLinkForm): Boolean {
        val url = viewModel.normalizeLink(form.link) ?: return false
        addLink = null
        viewModel.add(RuleListSource(url, null), form.name) { failure ->
            report(failure)
            if (failure == null) draft = RuleDraft(RuleMatch.RULE_SET, url, RuleTarget.DIRECT, null, null)
        }
        return true
    }

    fun isInvalidLink(form: AddLinkForm): Boolean = form.link.isNotBlank() && viewModel.normalizeLink(form.link) == null

    fun chooseCatalog(view: RuleSetsView) {
        val options = view.catalog.groups.flatMap { group ->
            view.catalog.offered(group).map { set ->
                val added = view.catalogSets.any { it.id == set.id }
                val note = listOfNotNull(group.title(), "${Glyph.TOGGLE_OPEN}${Glyph.TOGGLE_ON}${Glyph.TOGGLE_CLOSE}".takeIf { added }).joinToString(" ")
                ChoiceOption(set.name, note) { if (!added) downloadCatalogSet(set) }
            }
        }
        navigator.ask(Ask.Choice(Tr(Text.rule_sets_title), options))
    }

    fun chooseCountry() {
        navigator.ask(Ask.Input(Tr(Text.rule_country)) { raw ->
            val code = RuleValues.Country.normalize(raw)
            if (code == null) navigator.show(Snackbar(Tr(Text.rule_invalid))) else draft = RuleDraft(RuleMatch.COUNTRY, code, RuleTarget.DIRECT, null, null)
        })
    }

    fun open(entry: RuleSetEntry) {
        when (entry) {
            is RuleSetEntry.Link -> draft = RuleDraft(RuleMatch.RULE_SET, entry.url, RuleTarget.DIRECT, null, null)
            is RuleSetEntry.Shared -> draft = RuleDraft(RuleMatch.CATALOG, entry.set.id, entry.set.target, null, null)
        }
    }

    fun rename(entry: RuleSetEntry) {
        if (entry !is RuleSetEntry.Link) return
        navigator.ask(Ask.Input(Tr(Text.tui_name_prompt), entry.state.name.orEmpty()) { viewModel.rename(entry.url, it) })
    }

    fun delete(view: RuleSetsView, entry: RuleSetEntry) {
        val message = Tr(Text.rule_set_delete_message, entry.name)
        val using = when (entry) {
            is RuleSetEntry.Link -> view.usage[entry.url].orEmpty()
            is RuleSetEntry.Shared -> view.catalogUsage[entry.set.id].orEmpty()
        }
        val question = if (using.isNotEmpty()) "$message ${Tr(Text.rule_set_delete_rules, using.size)}" else message
        navigator.ask(Ask.Confirm(question) {
            when (entry) {
                is RuleSetEntry.Link -> viewModel.delete(entry.url, using)
                is RuleSetEntry.Shared -> viewModel.deleteCatalogSet(entry.set.id, using)
            }
        })
    }

    fun update(entry: RuleSetEntry) {
        when (entry) {
            is RuleSetEntry.Link -> if (!entry.state.downloading) viewModel.update(entry.url, ::report)
            is RuleSetEntry.Shared -> if (entry.state?.downloading != true) viewModel.updateCatalogSet(entry.set, ::report)
        }
    }

    fun updateGeo(base: GeoBase, state: GeoBaseState) {
        if (!state.downloading) viewModel.updateGeo(base, ::report)
    }

    fun save(saved: RuleDraft, raw: String) {
        draft = null
        viewModel.createRule(saved.match, raw, saved.target, saved.serverId, saved.app)
    }

    private fun downloadCatalogSet(set: CatalogRuleSet) {
        viewModel.addCatalogSet(set) { failure ->
            report(failure)
            if (failure == null) draft = RuleDraft(RuleMatch.CATALOG, set.id, set.target, null, null)
        }
    }

    private fun report(failure: Throwable?) {
        val error = (failure as? RuleListException)?.let { RuleListError(it.failure, it.detail) } ?: return
        navigator.show(Snackbar(error.text()))
    }
}
