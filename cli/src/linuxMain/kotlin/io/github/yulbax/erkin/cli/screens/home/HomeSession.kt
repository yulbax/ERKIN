package io.github.yulbax.erkin.cli.screens.home

import io.github.yulbax.erkin.cli.tui.Keys
import io.github.yulbax.erkin.cli.tui.Key
import io.github.yulbax.erkin.cli.tui.Button
import io.github.yulbax.erkin.cli.screens.PageSearch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.yulbax.erkin.cli.screens.Ask
import io.github.yulbax.erkin.cli.screens.ChoiceOption
import io.github.yulbax.erkin.cli.screens.Marks
import io.github.yulbax.erkin.cli.screens.Navigator
import io.github.yulbax.erkin.cli.screens.SnackAction
import io.github.yulbax.erkin.cli.screens.Snackbar
import io.github.yulbax.erkin.cli.screens.TuiModels
import io.github.yulbax.erkin.cli.screens.chains.ChainEditor
import io.github.yulbax.erkin.cli.screens.serverName
import io.github.yulbax.erkin.cli.screens.serversCount
import io.github.yulbax.erkin.cli.text.Plural
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Clipboard
import io.github.yulbax.erkin.data.server.GroupKind
import io.github.yulbax.erkin.ui.viewmodel.ServerEdit
import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.data.server.ServerKind
import io.github.yulbax.erkin.data.server.ServerNode
import io.github.yulbax.erkin.data.server.canJoinGroup
import io.github.yulbax.erkin.data.server.kind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

internal class HomeSession(val models: TuiModels, val navigator: Navigator) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val servers get() = models.servers
    private val state get() = servers.uiState.value
    val marks = Marks()
    var query: String? = null

    val search: PageSearch get() = PageSearch(query.orEmpty()) { query = it.ifEmpty { null } }
    var expanded: Set<Long> = emptySet()
    var dialog: HomeDialog? by mutableStateOf(null)
    var loginForm: LoginForm? = null

    init {
        scope.launch {
            servers.unreachable.collect { ids ->
                val message = Tr.plural(Plural.unreachable_servers, ids.size, ids.size)
                navigator.show(Snackbar(message, SnackAction(Tr(Text.delete)) { confirmDelete(state.servers.filter { it.id in ids }) }))
            }
        }
    }

    fun rows(): List<HomeRow> {
        marks.retain(state.servers.mapTo(HashSet()) { it.id })
        return HomeRows.of(state, query, expanded)
    }

    private fun activate(row: HomeRow) {
        when (row) {
            is HomeRow.Server -> if (!row.server.hidden) servers.select(row.server)
            is HomeRow.Group -> servers.selectGroup(row.node.id)
            is HomeRow.Whole -> servers.selectWholeGroup(row.node.id)
        }
    }

    fun setExpanded(groupId: Long, open: Boolean) {
        expanded = if (open) expanded + groupId else expanded - groupId
    }

    fun keysOf(row: HomeRow?, focus: (String) -> Unit = {}): Keys {
        val single = row?.takeIf { it !is HomeRow.Whole }
        val subscription = row?.let(::subscriptionOf)
        val moving = row?.let(::moving)
        val hiding = row?.let(::hiding)
        val ungrouping = row?.let(::ungrouping)
        val shared = row?.let(::shareText)
        return Keys(
            Button(Key.ENTER, Text.tui_key_select, row != null) { row?.let(::activate) } over
                Button(Key.SPACE, Text.tui_key_mark, !row?.ids.isNullOrEmpty()) { row?.let { marks.toggle(it.ids) } },
            navigator.search over navigator.tabs,
            Button(Key.A, Text.tui_key_add) { add() } over
                Button(Key.D, Text.tui_key_delete, single != null || marks.active) { row?.let(::delete) },
            Button(Key.E, Text.tui_key_edit, single != null) { single?.let(::edit) } over
                Button(Key.R, Text.tui_key_refresh, subscription != null) { subscription?.let(servers::refreshSubscription) },
            Button(Key.T, if (state.test.running) Text.tui_key_stop else Text.tui_key_test) { toggleTest() } over
                Button(Key.W, Text.tui_key_hide, hiding != null) { hiding?.invoke() },
            Button(Key.G, Text.tui_key_group, moving != null) { moving?.invoke() } over
                Button(Key.X, Text.tui_key_ungroup, ungrouping != null) { ungrouping?.invoke() },
            Button(Key.LEFT_RIGHT, Text.tui_key_expand, row is HomeRow.Group || row?.parent != null) { step -> row?.let { unfold(it, step > 0, focus) } } over
                Button(Key.S, Text.tui_key_share, shared != null) { shared?.let(::copy) },
            navigator.power
        )
    }

    private fun unfold(row: HomeRow, open: Boolean, focus: (String) -> Unit) {
        val parent = row.parent
        when {
            row is HomeRow.Group -> setExpanded(row.node.id, open)
            parent != null && !open -> {
                setExpanded(parent, false)
                focus(HomeRow.groupKey(parent))
            }
        }
    }

    private fun toggleTest() {
        if (state.test.running) servers.stopTest() else servers.test(rows().flatMap { it.ids }.distinct())
    }

    private fun add() = navigator.ask(Ask.Input(Tr(Text.tui_add_prompt)) { text -> if (text.isNotBlank()) addFromText(text) })

    private fun edit(row: HomeRow) {
        when (row) {
            is HomeRow.Server -> dialog = when (row.server.kind) {
                is ServerKind.Link -> HomeDialog.Edit(ServerEdit(row.server))
                is ServerKind.Chain -> HomeDialog.Chain(ChainEditor(row.server, state.choices))
            }
            is HomeRow.Group -> editGroup(row.node)
            is HomeRow.Whole -> Unit
        }
    }

    private fun delete(row: HomeRow) {
        val targets = marked() ?: when (row) {
            is HomeRow.Server -> return deleteOrHide(row)
            is HomeRow.Group -> state.servers.filter { it.groupId == row.node.id }
            is HomeRow.Whole -> return
        }
        confirmDelete(targets)
    }

    private fun copy(text: String) =
        navigator.show(Snackbar(Tr(if (Clipboard.write(text)) Text.share_copied else Text.tui_copy_failed)))

    private fun shareText(row: HomeRow): String? = when (row) {
        is HomeRow.Server -> row.server.link.takeIf { row.server.kind is ServerKind.Link }
        is HomeRow.Group -> groupText(row.node.id)
        is HomeRow.Whole -> null
    }

    private fun subscriptionOf(row: HomeRow): Long? {
        val groupId = when (row) {
            is HomeRow.Server -> row.server.groupId
            is HomeRow.Group -> row.node.id
            is HomeRow.Whole -> row.node.id
        }
        return groupId?.takeIf { state.groups[it]?.kind is GroupKind.Subscription }
    }

    private fun moving(row: HomeRow): (() -> Unit)? {
        val ids = marked()?.map { it.id } ?: row.ids
        val picked = state.servers.filter { it.id in ids }
        return when {
            picked.isEmpty() -> null
            picked.all { it.canJoinGroup(it.groupId?.let(state.groups::get)) } -> { { askMove(ids) } }
            picked.all { state.groups[it.groupId]?.kind is GroupKind.Subscription } -> { {
                servers.copyToNewGroup(ids)
                marks.clear()
            } }
            else -> null
        }
    }

    private fun hiding(row: HomeRow): (() -> Unit)? {
        val picked = (marked() ?: (row as? HomeRow.Server)?.let { listOf(it.server) } ?: return null)
            .filter { it.hidden || state.groups[it.groupId]?.hidesServers == true }
        if (picked.isEmpty()) return null
        val hide = picked.any { !it.hidden }
        val targets = picked.filter { it.hidden != hide }.map { it.id }
        val keepsOneVisible = picked.mapNotNullTo(HashSet()) { it.groupId }.all { group ->
            state.servers.any { it.groupId == group && !it.hidden && it.id !in targets }
        }
        if (hide && !keepsOneVisible) return null
        return {
            servers.setHidden(targets, hide)
            marks.clear()
        }
    }

    private fun ungrouping(row: HomeRow): (() -> Unit)? {
        fun isLocal(groupId: Long?) = state.groups[groupId]?.kind == GroupKind.Local
        val members = (marked() ?: listOfNotNull((row as? HomeRow.Server)?.server)).filter { isLocal(it.groupId) }.map { it.id }
        val run: () -> Unit = when {
            members.isNotEmpty() -> { { servers.removeFromGroup(members) } }
            !marks.active && row is HomeRow.Group && row.node.kind == GroupKind.Local -> { { servers.dissolveGroup(row.node.id) } }
            else -> return null
        }
        return {
            run()
            marks.clear()
        }
    }

    fun confirmDelete(targets: List<ServerEntity>) {
        if (targets.isEmpty()) return
        val last = targets.size >= state.servers.size && models.connection.uiState.value.hasVpnApps
        val single = targets.singleOrNull()
        val question = when {
            single != null -> Tr(if (last) Text.delete_last_server_message else Text.delete_server_message, serverName(single.name))
            else -> Tr(if (last) Text.delete_all_servers_message else Text.delete_servers_message, targets.size)
        }
        navigator.ask(Ask.Confirm(question) {
            servers.delete(targets)
            marks.forget(targets.map { it.id })
        })
    }

    private fun deleteOrHide(row: HomeRow.Server) {
        val group = state.groups[row.server.groupId]
        val siblings = state.servers.count { it.groupId != null && it.groupId == row.server.groupId }
        if (row.server.hidden || (group?.hidesServers == true && siblings > 1)) hiding(row)?.invoke() ?: Unit else confirmDelete(listOf(row.server))
    }

    private fun editGroup(group: ServerNode.Group) {
        val stored = state.groups[group.id] ?: return
        val url = (stored.kind as? GroupKind.Subscription)?.url
        when {
            url == null -> navigator.ask(Ask.Input(Tr(Text.tui_name_prompt), stored.name.orEmpty()) { servers.renameGroup(group.id, it) })
            group.id !in state.refreshing -> dialog = HomeDialog.Subscription(group.id, stored.name.orEmpty(), url)
        }
    }

    private fun askMove(ids: List<Long>) {
        val groups = state.tree.root.filterIsInstance<ServerNode.Group>().filter { it.kind == GroupKind.Local }
        val options = listOf(ChoiceOption(Tr(Text.new_group)) { servers.moveToNewGroup(ids) }) +
            groups.map { group -> ChoiceOption(group.name, serversCount(group.members.size)) { servers.moveToGroup(ids, group.id) } }
        navigator.ask(Ask.Choice(Tr(Text.move_to_group), options.map { option -> ChoiceOption(option.label, option.note) { option.onPick(); marks.clear() } }))
    }

    private fun marked(): List<ServerEntity>? = marks.ids.takeIf { it.isNotEmpty() }?.let { ids -> state.servers.filter { it.id in ids } }

    private fun groupText(groupId: Long): String? = when (val kind = state.groups[groupId]?.kind) {
        is GroupKind.Subscription -> kind.url
        GroupKind.Local -> state.servers.filter { it.groupId == groupId }.joinToString("\n") { it.link }
        null -> null
    }

    private fun addFromText(text: String) {
        val path = Path(text.trim())
        if (SystemFileSystem.metadataOrNull(path)?.isRegularFile == true) {
            servers.readConfigFile({ SystemFileSystem.source(path).buffered() }) { content ->
                if (content == null) navigator.show(Snackbar(Tr(Text.import_invalid_file))) else servers.add(content.trim(), path.name, null)
            }
        } else {
            servers.add(text.trim(), null, null)
        }
    }

}
