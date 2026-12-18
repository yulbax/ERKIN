package io.github.yulbax.erkin.ui.screens.apps

import io.github.yulbax.erkin.ui.components.serverName
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.SnackbarDuration
import io.github.yulbax.erkin.ui.components.SwipeableSnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.ui.components.ConnectionTypeIcon
import io.github.yulbax.erkin.ui.components.label
import io.github.yulbax.erkin.ui.res.*
import io.github.yulbax.erkin.ui.viewmodel.AppInfo
import io.github.yulbax.erkin.ui.viewmodel.boundServers
import io.github.yulbax.erkin.ui.viewmodel.ServerChoices
import io.github.yulbax.erkin.ui.viewmodel.AppFilter
import io.github.yulbax.erkin.ui.viewmodel.AppScope
import io.github.yulbax.erkin.ui.components.AppDropdownMenu
import io.github.yulbax.erkin.ui.components.SourceIcon
import io.github.yulbax.erkin.ui.viewmodel.AppsMode
import io.github.yulbax.erkin.ui.viewmodel.AppsViewModel
import io.github.yulbax.erkin.ui.viewmodel.ChannelsBefore
import io.github.yulbax.erkin.ui.viewmodel.CurrentServer
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import io.github.yulbax.erkin.data.server.ServerFolder
import io.github.yulbax.erkin.ui.screens.erkin.ServerSheetMode
import io.github.yulbax.erkin.ui.screens.erkin.ServerSheet

private sealed interface ServerPickTarget {
    data class App(val app: AppInfo) : ServerPickTarget
    data object Selection : ServerPickTarget
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppsSelectionBar(
    count: Int,
    onCancel: () -> Unit,
    onSelectAll: () -> Unit,
    actions: @Composable RowScope.() -> Unit
) {
    TopAppBar(
        title = { Text(stringResource(Res.string.servers_selected, count), fontWeight = FontWeight.Bold) },
        navigationIcon = {
            IconButton(onClick = onCancel) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(Res.string.cancel))
            }
        },
        actions = {
            IconButton(onClick = onSelectAll) {
                Icon(Icons.Filled.SelectAll, contentDescription = stringResource(Res.string.select_all))
            }
            actions()
        }
    )
}

@Composable
fun Apps(viewModel: AppsViewModel = koinViewModel()) {
    val apps by viewModel.apps.collectAsStateWithLifecycle()
    val visible by viewModel.visibleApps.collectAsStateWithLifecycle()
    val programs by viewModel.pathPrograms.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val appScope by viewModel.scope.collectAsStateWithLifecycle()
    val mode by viewModel.mode.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val appsHintSeen by viewModel.appsHintSeen.collectAsStateWithLifecycle()
    val choices by viewModel.serverChoices.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf<ServerPickTarget?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val selectedCount = (mode as? AppsMode.Selecting)?.packages?.size ?: 0

    LaunchedEffect(Unit) { viewModel.refresh() }

    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = mode is AppsMode.Selecting,
        onBackCompleted = viewModel::stopSelecting
    )

    when {
        isLoading -> LoadingContent()
        error != null -> ErrorContent(error = error ?: "", onRetry = viewModel::retry)
        else -> {
            val snackbarPattern = pluralStringResource(Res.plurals.set_apps_snackbar, selectedCount)
            val undoLabel = stringResource(Res.string.undo)
            val typeLabels = ConnectionType.entries.associateWith { it.label() }
            val inheritLabel = stringResource(Res.string.apps_inherit)
            val offerUndoAs: (String, ChannelsBefore?) -> Unit = { label, before ->
                if (before != null) scope.launch {
                    val message = snackbarPattern.format(before.size, label)
                    snackbarHostState.currentSnackbarData?.dismiss()
                    val result = snackbarHostState.showSnackbar(
                        message = message,
                        actionLabel = undoLabel,
                        duration = SnackbarDuration.Short
                    )
                    if (result == SnackbarResult.ActionPerformed) viewModel.restoreConnectionTypes(before)
                }
            }
            val offerUndo: (ConnectionType, ChannelsBefore?) -> Unit = { type, before -> offerUndoAs(typeLabels.getValue(type), before) }

            Box(modifier = Modifier.fillMaxSize()) {
                Column(modifier = Modifier.fillMaxSize()) {
                    if (!appsHintSeen) AppsHint(onDismiss = viewModel::dismissAppsHint)
                    when (val current = mode) {
                        is AppsMode.Selecting -> BulkChannelBar(
                            enabled = selectedCount > 0,
                            blockEnabled = current.canBlock(apps.count { it in appScope }),
                            vpnEnabled = choices.vpnEnabled,
                            canChooseServer = choices.canChoose,
                            onSelect = { type -> offerUndo(type, viewModel.setConnectionTypeForSelection(type)) },
                            onChooseServer = { picking = ServerPickTarget.Selection },
                            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                            onInherit = { offerUndoAs(inheritLabel, viewModel.inheritForSelection()) }.takeIf { viewModel.inheritsChannels }
                        )
                        AppsMode.Browsing -> ChannelFilter(
                            apps = apps,
                            scope = appScope,
                            choices = choices,
                            selected = filter,
                            onSelect = viewModel::selectFilter,
                            onSelectScope = viewModel::selectScope
                        )
                    }
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        when {
                            visible.isEmpty() && programs.isEmpty() && viewModel.appSearch.query.isNotBlank() -> NoResultsContent(query = viewModel.appSearch.query)
                            visible.isEmpty() && programs.isEmpty() -> EmptyContent()
                            else -> AppsList(
                                apps = visible,
                                programs = programs,
                                mode = mode,
                                choices = choices,
                                onConnectionTypeChange = viewModel::setConnectionType,
                                onInherit = viewModel::inherit.takeIf { viewModel.inheritsChannels },
                                onChooseServer = { app -> picking = ServerPickTarget.App(app) },
                                onToggle = viewModel::toggleSelected,
                                onStartSelecting = viewModel::startSelecting
                            )
                        }
                    }
                }
                SwipeableSnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.align(Alignment.BottomCenter),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    actionColor = MaterialTheme.colorScheme.primary
                )
            }

            when (val target = picking) {
                null -> Unit
                is ServerPickTarget.App -> ServerSheet(
                    folder = ServerFolder.Root,
                    choices = choices,
                    mode = ServerSheetMode.Pick(choices.current(target.app), onPick = { serverId -> viewModel.setServer(target.app, serverId) }),
                    onDismiss = { picking = null },
                    subtitle = target.app.name
                )
                ServerPickTarget.Selection -> ServerSheet(
                    folder = ServerFolder.Root,
                    choices = choices,
                    mode = ServerSheetMode.Pick(CurrentServer.None, onPick = { serverId -> offerUndo(ConnectionType.VPN, viewModel.setServerForSelection(serverId)) }),
                    onDismiss = { picking = null },
                    subtitle = stringResource(Res.string.servers_selected, selectedCount)
                )
            }
        }
    }
}

@Composable
private fun ChannelFilter(
    apps: List<AppInfo>,
    scope: AppScope,
    choices: ServerChoices,
    selected: AppFilter?,
    onSelect: (AppFilter?) -> Unit,
    onSelectScope: (AppScope) -> Unit
) {
    val sizes = AppScope.entries.associateWith { entry -> apps.count { it in entry } }
    val shown = apps.filter { it in scope }
    val counts = shown.groupingBy { it.connectionType }.eachCount()
    val servers = choices.boundServers(shown).let { bound ->
        val chosen = (selected as? AppFilter.Server)?.serverId
        if (chosen == null || bound.any { it.first == chosen }) bound else bound + (chosen to 0)
    }
    val toggle = { filter: AppFilter -> onSelect(if (selected == filter) null else filter) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (sizes.getValue(AppScope.SYSTEM) > 0) {
            ScopeChip(scope, sizes, selected = selected == null, onSelectScope, onReturn = { onSelect(null) })
        } else {
            FilterChip(
                selected = selected == null,
                onClick = { onSelect(null) },
                label = { Text("${AppScope.ALL.label()} ${sizes.getValue(AppScope.ALL)}") }
            )
        }
        ConnectionType.entries.forEach { type ->
            val filter = AppFilter.Channel(type)
            FilterChip(
                selected = selected == filter,
                onClick = { toggle(filter) },
                label = { Text("${type.label()} ${counts[type] ?: 0}") },
                leadingIcon = { ConnectionTypeIcon(type, Modifier.size(16.dp)) }
            )
        }
        servers.forEach { (serverId, count) ->
            val server = choices.label(ConnectionType.VPN, serverId) ?: return@forEach
            val filter = AppFilter.Server(serverId)
            FilterChip(
                selected = selected == filter,
                onClick = { toggle(filter) },
                label = { Text("${serverName(server.name)} $count", maxLines = 1) },
                leadingIcon = {
                    CompositionLocalProvider(LocalContentColor provides if (server.unreachable) warningColor() else LocalContentColor.current) {
                        SourceIcon(server.icon(ConnectionType.VPN), contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                }
            )
        }
    }
}

@Composable
private fun ScopeChip(
    scope: AppScope,
    sizes: Map<AppScope, Int>,
    selected: Boolean,
    onSelectScope: (AppScope) -> Unit,
    onReturn: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = selected,
            onClick = { if (selected) expanded = true else onReturn() },
            label = { Text("${scope.label()} ${sizes.getValue(scope)}") },
            leadingIcon = { Icon(scope.icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
            trailingIcon = { Icon(Icons.Filled.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp)) }
        )
        AppDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            AppScope.entries.forEach { entry ->
                DropdownMenuItem(
                    text = { Text("${entry.label()} ${sizes.getValue(entry)}") },
                    leadingIcon = { Icon(entry.icon, contentDescription = null) },
                    trailingIcon = if (entry == scope) {
                        { Icon(Icons.Filled.Check, contentDescription = null) }
                    } else {
                        null
                    },
                    onClick = {
                        expanded = false
                        onSelectScope(entry)
                    }
                )
            }
        }
    }
}

private val AppScope.icon: ImageVector
    get() = when (this) {
        AppScope.ALL -> Icons.Filled.Apps
        AppScope.SYSTEM -> Icons.Filled.Android
    }

@Composable
private fun AppScope.label(): String = stringResource(
    when (this) {
        AppScope.ALL -> Res.string.apps_filter_all
        AppScope.SYSTEM -> Res.string.apps_filter_system
    }
)
