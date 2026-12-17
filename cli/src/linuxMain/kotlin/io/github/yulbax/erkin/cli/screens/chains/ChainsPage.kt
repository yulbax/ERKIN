package io.github.yulbax.erkin.cli.screens.chains

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.yulbax.erkin.cli.screens.moveColumn
import io.github.yulbax.erkin.cli.screens.moved
import io.github.yulbax.erkin.cli.screens.Ask
import io.github.yulbax.erkin.cli.screens.Marks
import io.github.yulbax.erkin.cli.screens.NAME_COLUMN_MAX
import io.github.yulbax.erkin.cli.screens.Navigator
import io.github.yulbax.erkin.cli.screens.Page
import io.github.yulbax.erkin.cli.screens.TuiModels
import io.github.yulbax.erkin.cli.screens.chainLabel
import io.github.yulbax.erkin.cli.screens.serverName
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Button
import io.github.yulbax.erkin.cli.tui.Cell
import io.github.yulbax.erkin.cli.tui.Column
import io.github.yulbax.erkin.cli.tui.ColumnWidth
import io.github.yulbax.erkin.cli.tui.HeaderNote
import io.github.yulbax.erkin.cli.tui.Key
import io.github.yulbax.erkin.cli.tui.Keys
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.PageHeader
import io.github.yulbax.erkin.cli.tui.Span
import io.github.yulbax.erkin.cli.tui.TableItem
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.inset
import io.github.yulbax.erkin.cli.tui.pageMessage
import io.github.yulbax.erkin.cli.tui.table
import io.github.yulbax.erkin.cli.tui.toggleSpans
import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.data.server.chainsInOrder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.merge

internal class ChainsPage(private val models: TuiModels, private val navigator: Navigator) : Page {
    private val marks = Marks()
    private var editor: ChainEditor? by mutableStateOf(null)
    private val chains: List<ServerEntity> get() = models.chains.servers.value.chainsInOrder()

    override val header: PageHeader
        get() = PageHeader(
            "${Tr(Text.chains_title)} · ${chains.size}",
            listOfNotNull(HeaderNote(Tr(Text.servers_selected, marks.ids.size)).takeIf { marks.active })
        )

    override val changes: Flow<Any?> = merge(models.chains.servers, models.chains.serverChoices)

    override val keys: Keys get() = keysOf(null)

    override fun TuiFrame.content() {
        val shown = chains
        marks.retain(shown.mapTo(HashSet()) { it.id })
        if (shown.isEmpty()) {
            pageMessage(Tr(Text.chains_empty))
            inset { paragraph(Tr(Text.chains_description), Look.Foreground(Theme.current.onSurfaceVariant)) }
        } else {
            table(LIST_KEY, COLUMNS, shown.map { chainRow(it) }, Look.Flex)
        }
        editor?.let { current -> chainDialog(current, models, navigator, { editor = null }) { chain ->
            editor = null
            confirmDelete(listOf(chain))
        } }
    }

    override fun onBack(): Boolean = marks.active.also { marks.clear() }

    private fun chainRow(chain: ServerEntity): TableItem.Row {
        val lead = if (marks.active) toggleSpans(chain.id in marks.ids) + Span(" ") else emptyList()
        return TableItem.Row(
            "chain.${chain.id}",
            listOf(
                Cell(lead + Span(serverName(chain.name))),
                Cell(chainLabel(chain, models.chains.servers.value).orEmpty(), Look.Foreground(Theme.current.onSurfaceVariant))
            ),
            keys = { keysOf(chain) }
        )
    }

    private fun keysOf(chain: ServerEntity?) = Keys(
        Button(Key.ENTER, Text.tui_key_change, chain != null) { editor = ChainEditor(chain, models.chains.serverChoices.value) } over
            Button(Key.SPACE, Text.tui_key_mark, chain != null) { chain?.let { marks.toggle(listOf(it.id)) } },
        Button(Key.A, Text.tui_key_add) { editor = ChainEditor(null, models.chains.serverChoices.value) } over
            Button(Key.D, Text.tui_key_delete, chain != null) { chain?.let { delete(it) } },
        moveColumn({ by -> chain != null && order().moved(chain.id, by) != null }) { by -> chain?.let { move(it, by) } },
        navigator.power
    )

    private fun order(): List<Long> = chains.map { it.id }

    private fun move(chain: ServerEntity, by: Int) {
        order().moved(chain.id, by)?.let(models.chains::reorder)
    }

    private fun delete(chain: ServerEntity) = confirmDelete(if (marks.active) chains.filter { it.id in marks.ids } else listOf(chain))

    private fun confirmDelete(targets: List<ServerEntity>) {
        val question = targets.singleOrNull()?.let { Tr(Text.delete_server_message, serverName(it.name)) } ?: Tr(Text.delete_chains_message, targets.size)
        navigator.ask(Ask.Confirm(question) {
            models.chains.delete(targets)
            marks.forget(targets.map { it.id })
        })
    }

    private companion object {
        const val LIST_KEY = "chains"
        val COLUMNS = listOf(Column(ColumnWidth.Content(max = NAME_COLUMN_MAX)), Column(ColumnWidth.Rest))
    }
}
