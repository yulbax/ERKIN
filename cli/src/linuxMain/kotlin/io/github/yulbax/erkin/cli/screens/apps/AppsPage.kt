package io.github.yulbax.erkin.cli.screens.apps

import io.github.yulbax.erkin.cli.tui.Keys
import io.github.yulbax.erkin.cli.screens.otherProgramsTitle
import io.github.yulbax.erkin.cli.screens.PageSearch
import io.github.yulbax.erkin.cli.screens.Navigator
import io.github.yulbax.erkin.cli.screens.NAME_COLUMN_MAX
import io.github.yulbax.erkin.cli.screens.Page
import io.github.yulbax.erkin.cli.screens.TuiModels
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Glyph
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.Column
import io.github.yulbax.erkin.cli.tui.ColumnWidth
import io.github.yulbax.erkin.cli.tui.TableItem
import io.github.yulbax.erkin.cli.tui.table
import io.github.yulbax.erkin.cli.tui.HeaderNote
import io.github.yulbax.erkin.cli.tui.PageHeader
import io.github.yulbax.erkin.ui.viewmodel.AppScope
import io.github.yulbax.erkin.cli.tui.pageMessage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.merge

private val theme get() = Theme.current

class AppsPage(private val models: TuiModels, navigator: Navigator) : Page {
    private val session = AppsSession(models, navigator)

    override val header: PageHeader
        get() {
            val view = session.view()
            return PageHeader(
                view.visible.size.takeIf { it > 0 }?.let { Tr(Text.tui_count_apps, it) },
                listOfNotNull(
                    HeaderNote("${Glyph.DOT} ${Tr(Text.apps_scope_everything)}").takeIf { view.scope == AppScope.EVERYTHING },
                    view.filter?.let { HeaderNote("${Glyph.DOT} ${it.caption(view.choices)}") },
                    HeaderNote(Tr(Text.servers_selected, view.marked.size)).takeIf { view.marked.isNotEmpty() }
                )
            )
        }

    override val changes: Flow<Any?> = models.apps.let {
        merge(it.apps, it.everything, it.visibleApps, it.pathPrograms, it.filter, it.scope, it.mode, it.serverChoices)
    }

    override val search: PageSearch get() = session.search

    override val keys: Keys get() = appKeys(session, null)

    override fun TuiFrame.content() {
        val view = session.view()
        if (view.empty) pageMessage(if (view.query.isBlank()) Tr(Text.no_apps_found) else Tr(Text.no_apps_matching, view.query))
        val programsAt = if (view.programs.isEmpty()) null else view.visible.size
        val rows = view.visible.map { appRow(session, view, it) }
        val items = if (programsAt == null) rows else rows + TableItem.Header(otherProgramsTitle()) + view.programs.map { appRow(session, view, it) }
        table(LIST_KEY, COLUMNS, items, Look.Flex)
        appsOverlays(session, view)
    }

    override fun onBack(): Boolean = session.back()

    private companion object {
        const val LIST_KEY = "apps"
        val COLUMNS = listOf(Column(), Column(ColumnWidth.Content(max = NAME_COLUMN_MAX), gap = 1), Column(), Column(ColumnWidth.Rest))
    }
}
