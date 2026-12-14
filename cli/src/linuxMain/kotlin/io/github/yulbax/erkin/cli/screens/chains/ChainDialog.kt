package io.github.yulbax.erkin.cli.screens.chains

import io.github.yulbax.erkin.cli.screens.apps.ServerPick
import io.github.yulbax.erkin.cli.screens.apps.serverPickerDialog
import io.github.yulbax.erkin.cli.screens.serverName
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Glyph
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.cli.tui.TuiInput
import io.github.yulbax.erkin.cli.tui.cursorRow
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.dialog
import io.github.yulbax.erkin.cli.tui.textField
import io.github.yulbax.erkin.data.profile.ChainEntry
import io.github.yulbax.erkin.data.profile.ProfileEntity
import io.github.yulbax.erkin.data.profile.ProxyChain
import io.github.yulbax.erkin.data.profile.ServerKind
import io.github.yulbax.erkin.data.profile.kind
import io.github.yulbax.erkin.ui.viewmodel.ChainDraft
import io.github.yulbax.erkin.ui.viewmodel.CurrentServer
import io.github.yulbax.erkin.ui.viewmodel.PickerLead
import io.github.yulbax.erkin.ui.viewmodel.ServerChoices

internal class HopPick(val index: Int, val pick: ServerPick)

internal class ChainEditor(val existing: ProfileEntity?, choices: ServerChoices) {
    var name: String = existing?.name.orEmpty()
    var draft: ChainDraft = ChainDraft.of((existing?.kind as? ServerKind.Chain)?.chain, choices.linksOnly().servers.firstOrNull()?.id)
    var picking: HopPick? = null
}

internal fun TuiFrame.chainDialog(
    editor: ChainEditor,
    choices: ServerChoices,
    onDismiss: () -> Unit,
    onSave: (String, ProxyChain) -> Unit,
    onDelete: (() -> Unit)?
) {
    val links = choices.linksOnly()
    val servers = links.servers
    val draft = editor.draft
    val chain = draft.chain
    val valid = chain != null && chain.isValid && chain.serverIds.all { id -> servers.any { it.id == id } }
    val unused = servers.firstOrNull { !draft.uses(it.id) }
    val save = { if (chain != null && valid) onSave(editor.name, chain) }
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
        onDelete?.let {
            cursorRow("chain.delete", onActivate = it) { text(Tr(Text.delete), Look.Foreground(Theme.current.error)) }
        }
    }
    picker(editor, links)
}

private fun TuiFrame.hopRow(editor: ChainEditor, links: ServerChoices, index: Int, node: ChainEntry) {
    val draft = editor.draft
    val first = if (draft.isPinned(0)) 1 else 0
    val move = { by: Int ->
        val target = index + by
        if (draft.isMovable(index) && target in first..draft.lastIndex) {
            editor.draft = draft.move(index, target)
            requestFocus("$HOP_KEY.$target")
        }
    }
    cursorRow(
        "$HOP_KEY.$index",
        onActivate = { editor.picking = HopPick(index, ServerPick.opening(links, currentOf(node), if (draft.acceptsByeDpi(index)) PickerLead.BYEDPI else PickerLead.NONE)) },
        onInput = { input ->
            when ((input as? TuiInput.Typed)?.shortcut) {
                'K' -> move(-1)
                'J' -> move(1)
                'x' -> if (draft.isRemovable(index)) editor.draft = draft.remove(index)
                else -> return@cursorRow false
            }
            true
        }
    ) {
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
    is ChainEntry.Server -> CurrentServer.Bound(node.profileId)
}

private fun nodeLabel(links: ServerChoices, node: ChainEntry): String = when (node) {
    ChainEntry.ByeDpi -> Tr(Text.chain_byedpi)
    is ChainEntry.Server -> links.servers.firstOrNull { it.id == node.profileId }?.let { serverName(it.name) } ?: MISSING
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
