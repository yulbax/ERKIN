package io.github.yulbax.erkin.cli.screens.chains

import io.github.yulbax.erkin.cli.screens.moveColumn
import io.github.yulbax.erkin.cli.tui.keyRow
import io.github.yulbax.erkin.cli.tui.Keys
import io.github.yulbax.erkin.cli.tui.Key
import io.github.yulbax.erkin.cli.tui.Button
import io.github.yulbax.erkin.cli.screens.Navigator
import io.github.yulbax.erkin.cli.screens.Snackbar
import io.github.yulbax.erkin.cli.screens.TuiModels
import io.github.yulbax.erkin.cli.screens.apps.ServerPick
import io.github.yulbax.erkin.cli.screens.apps.serverPickerDialog
import io.github.yulbax.erkin.cli.screens.serverName
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Glyph
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.cli.tui.cursorRow
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.dialog
import io.github.yulbax.erkin.cli.tui.textField
import io.github.yulbax.erkin.data.server.ChainEntry
import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.data.server.ServerKind
import io.github.yulbax.erkin.data.server.kind
import io.github.yulbax.erkin.ui.viewmodel.ChainDraft
import io.github.yulbax.erkin.ui.viewmodel.CurrentServer
import io.github.yulbax.erkin.ui.viewmodel.PickerLead
import io.github.yulbax.erkin.ui.viewmodel.ServerChoices

internal class HopPick(val index: Int, val pick: ServerPick)

internal class ChainEditor(val existing: ServerEntity?, choices: ServerChoices) {
    var name: String = existing?.name.orEmpty()
    var draft: ChainDraft = ChainDraft.of((existing?.kind as? ServerKind.Chain)?.chain, choices.linksOnly().servers.firstOrNull()?.id)
    var picking: HopPick? = null
}

internal fun TuiFrame.chainDialog(editor: ChainEditor, models: TuiModels, navigator: Navigator, onDismiss: () -> Unit, onDelete: (ServerEntity) -> Unit) {
    val links = models.chains.serverChoices.value.linksOnly()
    val servers = links.servers
    val draft = editor.draft
    val chain = draft.chain
    val valid = chain != null && chain.isValid && chain.serverIds.all { id -> servers.any { it.id == id } }
    val unused = servers.firstOrNull { !draft.uses(it.id) }
    val save = {
        if (chain != null && valid) {
            models.chains.save(editor.existing, editor.name, chain) { saved -> if (saved) onDismiss() else navigator.show(Snackbar(Tr(Text.chain_invalid))) }
        }
    }
    val title = if (editor.existing == null) Text.new_chain else Text.edit_chain
    dialog("chain", Tr(title), onDismiss, Tr(Text.save) to save, Tr(Text.cancel) to onDismiss) {
        textField("chain.name", editor.name, { editor.name = it.replace("\n", "") }, placeholder = Tr(Text.chain_name_hint), label = Tr(Text.name_label), onSubmit = save)
        draft.nodes.forEachIndexed { index, node -> hopRow(editor, links, index, node) }
        text("   ${Tr(Text.tui_chain_keys)}", Look.Foreground(Theme.current.onSurfaceVariant))
        if (unused != null) {
            cursorRow("chain.add", onActivate = { editor.draft = draft.add(unused.id) }) {
                text("${Glyph.ADD} ${Tr(Text.chain_add_hop)}", Look.Foreground(Theme.current.primary))
            }
        }
        editor.existing?.let { existing ->
            cursorRow("chain.delete", onActivate = { onDelete(existing) }) { text(Tr(Text.delete), Look.Foreground(Theme.current.error)) }
        }
    }
    picker(editor, links)
}

private fun TuiFrame.hopRow(editor: ChainEditor, links: ServerChoices, index: Int, node: ChainEntry) {
    val draft = editor.draft
    val first = if (draft.isPinned(0)) 1 else 0
    val canMove = { by: Int -> draft.isMovable(index) && index + by in first..draft.lastIndex }
    val move = { by: Int ->
        editor.draft = draft.move(index, index + by)
        requestFocus("$HOP_KEY.${index + by}")
    }
    val pick = { editor.picking = HopPick(index, ServerPick.opening(links, currentOf(node), if (draft.acceptsByeDpi(index)) PickerLead.BYEDPI else PickerLead.NONE)) }
    val keys = Keys(
        Button(Key.ENTER, Text.tui_key_server) { pick() } over
            Button(Key.D, Text.tui_key_delete, draft.isRemovable(index)) { editor.draft = draft.remove(index) },
        moveColumn(canMove, move)
    )
    keyRow("$HOP_KEY.$index", { keys }) {
        text(nodeLabel(links, node))
        filler()
        text(hopLabel(index, draft.lastIndex), Look.Foreground(Theme.current.onSurfaceVariant))
    }
}

private fun TuiFrame.picker(editor: ChainEditor, links: ServerChoices) {
    val hop = editor.picking ?: return
    val node = editor.draft.nodes.getOrNull(hop.index)
    if (node == null) {
        editor.picking = null
        return
    }
    serverPickerDialog(hop.pick, links, currentOf(node), hopLabel(hop.index, editor.draft.lastIndex), { editor.picking = null }) { serverId ->
        editor.draft = editor.draft.select(hop.index, serverId?.let(ChainEntry::Server) ?: ChainEntry.ByeDpi)
    }
}

private fun currentOf(node: ChainEntry): CurrentServer = when (node) {
    ChainEntry.ByeDpi -> CurrentServer.ByeDpi
    is ChainEntry.Server -> CurrentServer.Bound(node.serverId)
}

private fun nodeLabel(links: ServerChoices, node: ChainEntry): String = when (node) {
    ChainEntry.ByeDpi -> Tr(Text.chain_byedpi)
    is ChainEntry.Server -> links.servers.firstOrNull { it.id == node.serverId }?.let { serverName(it.name) } ?: MISSING
}

private fun hopLabel(index: Int, lastIndex: Int): String = Tr(
    when (index) {
        0 -> Text.chain_entry
        lastIndex -> Text.chain_exit
        else -> Text.chain_via
    }
)

private const val MISSING = "—"
private const val HOP_KEY = "chain.hop"
