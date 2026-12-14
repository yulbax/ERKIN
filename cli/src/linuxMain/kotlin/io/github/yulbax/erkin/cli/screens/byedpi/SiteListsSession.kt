package io.github.yulbax.erkin.cli.screens.byedpi

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.yulbax.erkin.cli.screens.Ask
import io.github.yulbax.erkin.cli.screens.Navigator
import io.github.yulbax.erkin.cli.screens.TuiModels
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.data.byedpi.SiteList
import io.github.yulbax.erkin.data.byedpi.SiteListDraft
import io.github.yulbax.erkin.data.byedpi.canDisable

internal class SiteListForm(val existing: SiteList?) {
    private val initial = existing?.let(SiteListDraft::of) ?: SiteListDraft("", "")
    var name: String = initial.name
    var text: String = initial.text
    var focusPending: Boolean = true
    val draft: SiteListDraft get() = SiteListDraft(name, text)
}

internal class SiteListsView(val lists: List<SiteList>) {
    fun canToggle(list: SiteList): Boolean = lists.canDisable(list)
}

internal class SiteListsSession(models: TuiModels, private val navigator: Navigator) {
    private val viewModel = models.siteLists
    var form: SiteListForm? by mutableStateOf(null)

    fun view() = SiteListsView(viewModel.lists.value)

    fun add() {
        form = SiteListForm(null)
    }

    fun edit(list: SiteList) {
        form = SiteListForm(list)
    }

    fun toggle(view: SiteListsView, list: SiteList) {
        if (view.canToggle(list)) viewModel.setActive(list.id, !list.active)
    }

    fun delete(view: SiteListsView, list: SiteList) {
        if (!list.deletable || !view.canToggle(list)) return
        navigator.ask(Ask.Confirm(Tr(Text.tui_delete_prompt, list.name)) { viewModel.delete(list.id) })
    }

    fun reset(list: SiteList) {
        if (list.resettable) viewModel.reset(list.id)
    }

    fun save(saved: SiteListForm) {
        val draft = saved.draft
        if (!draft.valid) return
        form = null
        val existing = saved.existing
        if (existing == null) viewModel.add(draft) else viewModel.edit(existing.id, draft)
    }
}
