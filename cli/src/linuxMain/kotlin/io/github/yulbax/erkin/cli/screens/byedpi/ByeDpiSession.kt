package io.github.yulbax.erkin.cli.screens.byedpi

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.yulbax.erkin.cli.screens.Ask
import io.github.yulbax.erkin.cli.screens.Navigator
import io.github.yulbax.erkin.cli.screens.Snackbar
import io.github.yulbax.erkin.cli.screens.TuiModels
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.ui.viewmodel.ByeDpiViewModel.StrategyCard
import io.github.yulbax.erkin.ui.viewmodel.ByeDpiViewModel.UiState
import io.github.yulbax.erkin.vpn.StrategyRunKind
import kotlinx.io.IOException
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readString

internal sealed interface ByeDpiDialog {
    class Search(var sni: String) : ByeDpiDialog {
        var path: String = ""
    }

    class Details(val id: Long, val expanded: MutableSet<String>) : ByeDpiDialog

    class Edit(val card: StrategyCard) : ByeDpiDialog {
        var name: String = card.name
        var args: String = card.args
    }
}

internal class ByeDpiView(val ui: UiState) {
    val run = ui.run
    val idle: Boolean = run == null
    val running: Boolean = run != null && run.kind != StrategyRunKind.Search
    val searching: Boolean = run?.kind == StrategyRunKind.Search
    val canTest: Boolean = idle && ui.cards.isNotEmpty()
}

internal class ByeDpiSession(val models: TuiModels, private val navigator: Navigator) {
    val viewModel get() = models.byeDpi
    var dialog: ByeDpiDialog? by mutableStateOf(null)

    fun view() = ByeDpiView(viewModel.uiState.value)

    fun openSiteLists() = navigator.open(SiteListsPage(models, navigator))

    fun apply(card: StrategyCard) = viewModel.apply(card.args)

    fun toggleTest(view: ByeDpiView) {
        if (view.running) viewModel.stop() else if (view.canTest) viewModel.testAll()
    }

    fun testOne(view: ByeDpiView, card: StrategyCard) {
        if (view.idle) viewModel.test(card.args)
    }

    fun add() = navigator.ask(Ask.Input(Tr(Text.byedpi_args_label)) { viewModel.save(it) })

    fun edit(card: StrategyCard) {
        dialog = ByeDpiDialog.Edit(card)
    }

    fun save(edit: ByeDpiDialog.Edit) {
        if (edit.args.isBlank()) return
        viewModel.edit(edit.card, edit.name, edit.args)
        dialog = null
    }

    fun togglePin(card: StrategyCard) = viewModel.setPinned(card.id, !card.pinned)

    fun delete(card: StrategyCard) {
        if (card.active) return
        navigator.ask(Ask.Confirm(Tr(Text.tui_delete_prompt, card.name.ifBlank { card.args })) { viewModel.delete(card.id) })
    }

    fun openDetails(card: StrategyCard) {
        dialog = ByeDpiDialog.Details(card.id, setOfNotNull(card.results.firstOrNull()?.network?.wire).toMutableSet())
    }

    fun openSearch(view: ByeDpiView) {
        dialog = ByeDpiDialog.Search(view.ui.searchSni)
    }

    fun closeSearch(search: ByeDpiDialog.Search) {
        viewModel.rememberSni(search.sni)
        dialog = null
    }

    fun startSearch(search: ByeDpiDialog.Search) {
        if (search.path.isBlank()) {
            viewModel.search(search.sni, null)
            return
        }
        val strategies = readStrategies(search.path)
        if (strategies == null) navigator.show(Snackbar(Tr(Text.import_invalid_file))) else viewModel.search(search.sni, strategies)
    }

    private fun readStrategies(text: String): String? {
        val path = Path(text.trim())
        if (SystemFileSystem.metadataOrNull(path)?.isRegularFile != true) return null
        val content = try {
            SystemFileSystem.source(path).buffered().use { it.readString() }
        } catch (_: IOException) {
            return null
        }
        return content.takeIf { it.isNotBlank() }
    }
}
