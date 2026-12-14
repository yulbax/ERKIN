package io.github.yulbax.erkin.cli.screens.home

import io.github.yulbax.erkin.cli.screens.PageSearch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.yulbax.erkin.cli.screens.Ask
import io.github.yulbax.erkin.cli.screens.ChoiceOption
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
import io.github.yulbax.erkin.data.server.GroupKind
import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.proxy.ProxyProtocol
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
                navigator.show(Snackbar(message, SnackAction(DELETE_UNREACHABLE, Tr(Text.delete)) { confirmDelete(state.servers.filter { it.id in ids }) }))
            }
        }
    }

    fun rows(): List<HomeRow> {
        marks.retain(state.servers.mapTo(HashSet()) { it.id })
        return HomeRows.of(state, query, expanded)
    }

    fun activate(row: HomeRow) {
        when (row) {
            is HomeRow.Server -> if (!row.server.hidden) servers.select(row.server)
            is HomeRow.Group -> servers.selectGroup(row.node.id)
            is HomeRow.Whole -> servers.selectWholeGroup(row.node.id)
        }
    }

    fun setExpanded(groupId: Long, open: Boolean) {
        expanded = if (open) expanded + groupId else expanded - groupId
    }

    fun toggleMark(row: HomeRow) = marks.toggle(row.ids)

    fun toggleTest() {
        if (state.test.running) servers.stopTest() else servers.test(rows().flatMap { it.ids }.distinct())
    }

    fun add() = navigator.ask(Ask.Input(Tr(Text.tui_add_prompt)) { text -> if (text.isNotBlank()) addFromText(text) })

    fun newChain() {
        dialog = HomeDialog.Chain(ChainEditor(null, state.choices))
    }

    fun edit(row: HomeRow) {
        when (row) {
            is HomeRow.Server -> dialog = when (row.server.kind) {
                is ServerKind.Link -> HomeDialog.Edit(row.server)
                is ServerKind.Chain -> HomeDialog.Chain(ChainEditor(row.server, state.choices))
            }
            is HomeRow.Group -> rename(row.node)
            is HomeRow.Whole -> Unit
        }
    }

    fun delete(row: HomeRow) {
        val targets = marked() ?: when (row) {
            is HomeRow.Server -> return deleteOrHide(row)
            is HomeRow.Group -> state.servers.filter { it.groupId == row.node.id }
            is HomeRow.Whole -> return
        }
        confirmDelete(targets)
    }

    fun share(row: HomeRow) {
        val text = when (row) {
            is HomeRow.Server -> row.server.link.takeIf { row.server.kind is ServerKind.Link }
            is HomeRow.Group -> shareText(row.node.id)
            is HomeRow.Whole -> null
        }
        text?.let { dialog = HomeDialog.Share(it) }
    }

    fun refresh(row: HomeRow) {
        subscriptionOf(row)?.let(servers::refreshSubscription)
    }

    fun changeLink(row: HomeRow) {
        val id = subscriptionOf(row) ?: return
        val url = (state.groups[id]?.kind as? GroupKind.Subscription)?.url ?: return
        navigator.ask(Ask.Input(Tr(Text.subscription_link), url) { servers.changeSubscriptionUrl(id, it) })
    }

    private fun subscriptionOf(row: HomeRow): Long? {
        val groupId = when (row) {
            is HomeRow.Server -> row.server.groupId
            is HomeRow.Group -> row.node.id
            is HomeRow.Whole -> row.node.id
        }
        return groupId?.takeIf { state.groups[it]?.kind is GroupKind.Subscription }
    }

    fun move(row: HomeRow) {
        val ids = marked()?.map { it.id } ?: row.ids
        val picked = state.servers.filter { it.id in ids }
        when {
            picked.isEmpty() -> Unit
            picked.all { it.canJoinGroup(it.groupId?.let(state.groups::get)) } -> askMove(ids)
            picked.all { state.groups[it.groupId]?.kind is GroupKind.Subscription } -> {
                servers.copyToNewGroup(ids)
                marks.clear()
            }
        }
    }

    fun toggleHidden(row: HomeRow) {
        val picked = (marked() ?: (row as? HomeRow.Server)?.let { listOf(it.server) } ?: return)
            .filter { it.hidden || state.groups[it.groupId]?.hidesServers == true }
        if (picked.isEmpty()) return
        val hide = picked.any { !it.hidden }
        val targets = picked.filter { it.hidden != hide }.map { it.id }
        val keepsOneVisible = picked.mapNotNullTo(HashSet()) { it.groupId }.all { group ->
            state.servers.any { it.groupId == group && !it.hidden && it.id !in targets }
        }
        if (hide && !keepsOneVisible) return
        servers.setHidden(targets, hide)
        marks.clear()
    }

    fun ungroup(row: HomeRow) {
        val marked = marked()
        when {
            marked != null -> servers.removeFromGroup(marked.filter { state.groups[it.groupId]?.kind == GroupKind.Local }.map { it.id })
            row is HomeRow.Group && row.node.kind == GroupKind.Local -> servers.dissolveGroup(row.node.id)
            row is HomeRow.Server && state.groups[row.server.groupId]?.kind == GroupKind.Local -> servers.removeFromGroup(listOf(row.server.id))
            else -> return
        }
        marks.clear()
    }

    fun login(row: HomeRow) {
        val server = (row as? HomeRow.Server)?.server?.takeIf { it.protocol == ProxyProtocol.OPENVPN } ?: return
        servers.editLogin(server)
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
        if (row.server.hidden || (group?.hidesServers == true && siblings > 1)) toggleHidden(row) else confirmDelete(listOf(row.server))
    }

    private fun rename(group: ServerNode.Group) {
        val stored = state.groups[group.id] ?: return
        navigator.ask(Ask.Input(Tr(Text.tui_name_prompt), stored.name.orEmpty()) { servers.renameGroup(group.id, it) })
    }

    private fun askMove(ids: List<Long>) {
        val groups = state.tree.root.filterIsInstance<ServerNode.Group>().filter { it.kind == GroupKind.Local }
        val options = listOf(ChoiceOption(Tr(Text.new_group)) { servers.moveToNewGroup(ids) }) +
            groups.map { group -> ChoiceOption(group.name, serversCount(group.members.size)) { servers.moveToGroup(ids, group.id) } }
        navigator.ask(Ask.Choice(Tr(Text.move_to_group), options.map { option -> ChoiceOption(option.label, option.note) { option.onPick(); marks.clear() } }))
    }

    private fun marked(): List<ServerEntity>? = marks.ids.takeIf { it.isNotEmpty() }?.let { ids -> state.servers.filter { it.id in ids } }

    private fun shareText(groupId: Long): String? = when (val kind = state.groups[groupId]?.kind) {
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

    private companion object {
        const val DELETE_UNREACHABLE = 'D'
    }
}

internal class Marks {
    var ids: Set<Long> = emptySet()
        private set

    val active: Boolean get() = ids.isNotEmpty()

    fun allOf(of: List<Long>): Boolean = of.isNotEmpty() && ids.containsAll(of)

    fun toggle(of: List<Long>) {
        ids = if (allOf(of)) ids - of.toSet() else ids + of
    }

    fun clear() {
        ids = emptySet()
    }

    fun forget(of: Collection<Long>) {
        ids = ids - of.toSet()
    }

    fun retain(existing: Set<Long>) {
        if (!existing.containsAll(ids)) ids = ids.intersect(existing)
    }
}
