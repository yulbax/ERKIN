package io.github.yulbax.erkin.cli.screens.apps

import io.github.yulbax.erkin.cli.screens.PageSearch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.yulbax.erkin.cli.screens.Ask
import io.github.yulbax.erkin.cli.screens.ChoiceOption
import io.github.yulbax.erkin.ui.viewmodel.AppScope
import io.github.yulbax.erkin.cli.screens.ChoiceSection
import io.github.yulbax.erkin.cli.screens.Navigator
import io.github.yulbax.erkin.cli.screens.SnackAction
import io.github.yulbax.erkin.cli.screens.Snackbar
import io.github.yulbax.erkin.cli.screens.TuiModels
import io.github.yulbax.erkin.cli.screens.serverName
import io.github.yulbax.erkin.cli.text.Plural
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.ui.viewmodel.AppFilter
import io.github.yulbax.erkin.ui.viewmodel.AppInfo
import io.github.yulbax.erkin.ui.viewmodel.AppsMode
import io.github.yulbax.erkin.ui.viewmodel.ChannelsBefore
import io.github.yulbax.erkin.ui.viewmodel.boundServers

internal sealed interface ServerTarget {
    class One(val app: AppInfo) : ServerTarget

    data object Selection : ServerTarget
}

internal class ServerDialog(val target: ServerTarget, val pick: ServerPick)

internal class AppsSession(val models: TuiModels, val navigator: Navigator) {
    private val viewModel get() = models.apps
    private val choices get() = viewModel.serverChoices.value
    var serverDialog: ServerDialog? by mutableStateOf(null)
    var routingHint: Boolean by mutableStateOf(false)

    val marked: Set<String> get() = (viewModel.mode.value as? AppsMode.Selecting)?.packages.orEmpty()

    fun view() = AppsView(
        apps = if (viewModel.scope.value == AppScope.EVERYTHING) viewModel.everything.value else viewModel.apps.value,
        scope = viewModel.scope.value,
        visible = viewModel.visibleApps.value,
        programs = viewModel.pathPrograms.value,
        filter = viewModel.filter.value,
        choices = choices,
        marked = marked,
        query = viewModel.appSearch.query
    )

    fun toggleMark(app: AppInfo) {
        if (viewModel.mode.value is AppsMode.Selecting) viewModel.toggleSelected(app.packageName) else viewModel.startSelecting(app.packageName)
        if (marked.isEmpty()) viewModel.stopSelecting()
    }

    fun toggleAll() {
        if (marked.isNotEmpty() && marked.containsAll(view().visible.map { it.packageName })) viewModel.stopSelecting() else viewModel.selectAllVisible()
    }

    fun setChannel(type: ConnectionType, app: AppInfo) {
        val selecting = viewModel.mode.value as? AppsMode.Selecting
        when {
            type.needsServer && !choices.vpnEnabled -> navigator.show(Snackbar(Tr(Text.error_no_servers)))
            selecting == null || selecting.packages.isEmpty() -> if (type != app.connectionType || app.inherits) viewModel.setConnectionType(app, type)
            type == ConnectionType.BLOCK && !selecting.canBlock(viewModel.apps.value.size) -> Unit
            else -> offerUndo(type, viewModel.setConnectionTypeForSelection(type))
        }
    }

    fun inherit(app: AppInfo) {
        if (marked.isEmpty()) viewModel.inherit(app) else offerUndo(Tr(Text.apps_inherit), viewModel.inheritForSelection())
    }

    fun choose(app: AppInfo) {
        val bulk = marked.isNotEmpty()
        val inherits = viewModel.inheritsChannels
        val options = buildList {
            if (inherits) add(null to ChoiceOption(Tr(Text.apps_inherit), Tr(Text.apps_inherit_note)) { inherit(app) })
            CHANNELS.filter { choices.vpnEnabled || !it.needsServer }.forEach { type ->
                add(type to ChoiceOption(Tr(type.label)) { setChannel(type, app) })
                if (type == ConnectionType.VPN && canPickServer(app)) {
                    val note = choices.menuServer(app.connectionType, app.serverId)?.name.takeUnless { bulk }
                    add(null to ChoiceOption(Tr(Text.apps_server_title), note) { chooseServer(app) })
                }
            }
        }
        val current = (if (inherits && app.inherits) 0 else options.indexOfFirst { it.first == app.connectionType }).takeIf { it >= 0 && !bulk }
        val title = if (bulk) Tr(Text.servers_selected, marked.size) else app.name
        navigator.ask(Ask.Choice(title, options.map { it.second }, current))
    }

    fun chooseServer(app: AppInfo) {
        if (!canPickServer(app)) return choose(app)
        val target = if (marked.isEmpty()) ServerTarget.One(app) else ServerTarget.Selection
        val current = (target as? ServerTarget.One)?.let { choices.current(it.app) }
        serverDialog = ServerDialog(target, ServerPick.opening(choices, current))
    }

    fun pickServer(target: ServerTarget, serverId: Long?) {
        when (target) {
            is ServerTarget.One -> viewModel.setServer(target.app, serverId)
            ServerTarget.Selection -> offerUndo(ConnectionType.VPN, viewModel.setServerForSelection(serverId))
        }
    }

    val search: PageSearch get() = PageSearch(viewModel.appSearch.query, viewModel.appSearch::search)

    fun addProgram() = navigator.ask(Ask.Input(Tr(Text.tui_program_prompt)) { text -> if (text.isNotBlank()) viewModel.appSearch.search(text.trim()) })

    fun filter() {
        val view = view()
        val counts = view.apps.filterNot { it.inheritsFromLauncher }.groupingBy { it.connectionType }.eachCount()
        val inheriting = view.apps.count { it.inheritsFromLauncher }
        val entries = buildList<Pair<AppFilter?, ChoiceOption>> {
            add(null to ChoiceOption(Tr(Text.apps_filter_all), view.apps.size.toString()) { viewModel.selectFilter(null) })
            if (inheriting > 0) add(AppFilter.Inherits to ChoiceOption(Tr(Text.apps_inherits), inheriting.toString()) { viewModel.selectFilter(AppFilter.Inherits) })
            CHANNELS.forEach { type ->
                val filter = AppFilter.Channel(type)
                add(filter to ChoiceOption(Tr(type.label), (counts[type] ?: 0).toString()) { viewModel.selectFilter(filter) })
            }
            choices.boundServers(view.apps).forEach { (serverId, count) ->
                val server = choices.label(ConnectionType.VPN, serverId) ?: return@forEach
                val filter = AppFilter.Server(serverId)
                add(filter to ChoiceOption(serverName(server.name), count.toString()) { viewModel.selectFilter(filter) })
            }
        }
        val filters = ChoiceSection(null, entries.map { it.second }, entries.indexOfFirst { it.first == view.filter })
        val scopes = viewModel.scopes.takeIf { it.size > 1 }?.let { offered ->
            val sizes = mapOf(AppScope.MAIN to viewModel.apps.value.size, AppScope.EVERYTHING to viewModel.everything.value.size)
            ChoiceSection(
                null,
                offered.map { scope -> ChoiceOption(Tr(scope.label), sizes[scope]?.toString()) { viewModel.selectScope(scope) } },
                offered.indexOf(view.scope)
            )
        }
        navigator.ask(Ask.Choice(Tr(Text.tui_filter_title), listOfNotNull(scopes, filters)))
    }

    fun showRouting() {
        routingHint = true
    }

    fun hideRouting() {
        routingHint = false
        viewModel.dismissAppsHint()
    }

    fun back(): Boolean = when {
        viewModel.mode.value is AppsMode.Selecting -> {
            viewModel.stopSelecting()
            true
        }
        viewModel.filter.value != null -> {
            viewModel.selectFilter(null)
            true
        }
        else -> false
    }

    private fun canPickServer(app: AppInfo): Boolean =
        choices.canChoose && (marked.isNotEmpty() || app.connectionType == ConnectionType.VPN)

    private fun offerUndo(type: ConnectionType, before: ChannelsBefore?) = offerUndo(Tr(type.label), before)

    private fun offerUndo(label: String, before: ChannelsBefore?) {
        if (before == null) return
        val message = Tr.plural(Plural.set_apps_snackbar, before.size, before.size, label)
        navigator.show(Snackbar(message, SnackAction(Tr(Text.undo)) { viewModel.restoreConnectionTypes(before) }))
    }
}
