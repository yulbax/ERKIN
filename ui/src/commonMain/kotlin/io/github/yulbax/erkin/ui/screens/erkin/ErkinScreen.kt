package io.github.yulbax.erkin.ui.screens.erkin

import io.github.yulbax.erkin.ui.components.AppDialog
import io.github.yulbax.erkin.data.server.ExistingSubscription
import io.github.yulbax.erkin.ui.components.Selection
import io.github.yulbax.erkin.ui.components.LoginDialog
import io.github.yulbax.erkin.ui.components.rememberSelection
import io.github.yulbax.erkin.ui.components.DestructiveConfirmDialog
import io.github.yulbax.erkin.ui.components.serverName
import io.github.yulbax.erkin.ui.components.serverNames
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Apps
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.yulbax.erkin.ui.res.*
import io.github.yulbax.erkin.ui.res.local_network_denied
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.HomeCardPosition
import io.github.yulbax.erkin.data.server.canRunWhole
import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.data.server.ServerKind
import io.github.yulbax.erkin.data.server.GroupKind
import io.github.yulbax.erkin.data.server.ServerGroupEntity
import io.github.yulbax.erkin.data.server.canJoinGroup
import io.github.yulbax.erkin.data.server.SubscriptionRefusal
import io.github.yulbax.erkin.data.server.kind
import io.github.yulbax.erkin.ui.components.ScrollableColumn
import io.github.yulbax.erkin.ui.components.RenameDialog
import io.github.yulbax.erkin.ui.screens.chains.ChainDialog
import io.github.yulbax.erkin.ui.platform.rememberLocalNetworkRequest
import io.github.yulbax.erkin.ui.platform.rememberShowMessage
import io.github.yulbax.erkin.ui.platform.rememberVpnStartRequest
import io.github.yulbax.erkin.ui.viewmodel.ServerError
import io.github.yulbax.erkin.ui.viewmodel.ServerEdit
import io.github.yulbax.erkin.ui.viewmodel.ChainsViewModel
import io.github.yulbax.erkin.ui.viewmodel.ConnectionViewModel
import io.github.yulbax.erkin.ui.viewmodel.ErkinUiState
import io.github.yulbax.erkin.ui.viewmodel.ServersViewModel
import io.github.yulbax.erkin.ui.viewmodel.LoginRequest
import io.github.yulbax.erkin.ui.viewmodel.IncomingServer
import io.github.yulbax.erkin.ui.viewmodel.IncomingServers
import org.koin.compose.koinInject
import io.github.yulbax.erkin.data.server.ServerNode
import io.github.yulbax.erkin.data.server.ServerFolder
import io.github.yulbax.erkin.data.server.protocolLabel
import io.github.yulbax.erkin.ui.viewmodel.ServersUiState
import io.github.yulbax.erkin.vpn.ConnectionStats
import io.github.yulbax.erkin.vpn.VpnState
import org.koin.compose.viewmodel.koinViewModel
import kotlinx.coroutines.Deferred
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.ui.text.style.TextOverflow
import org.jetbrains.compose.resources.getPluralString
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.filled.Lan
import io.github.yulbax.erkin.ui.res.local_network_server_denied
import io.github.yulbax.erkin.ui.res.local_network_server
import io.github.yulbax.erkin.ui.platform.localNetworkAllowed

@Composable
fun ErkinScreen(
    onNavigateToApps: () -> Unit = {},
    onNavigateToByeDpi: () -> Unit = {},
    vpnServers: VpnServersEntry = VpnServersEntry(),
    viewModel: ConnectionViewModel = koinViewModel(),
    serversViewModel: ServersViewModel = koinViewModel(),
    chainsViewModel: ChainsViewModel = koinViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val stats by viewModel.stats.collectAsStateWithLifecycle()
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val servers by serversViewModel.uiState.collectAsStateWithLifecycle()
    val waitingLists by serversViewModel.waitingLists.collectAsStateWithLifecycle()
    val login by serversViewModel.login.collectAsStateWithLifecycle()
    val existingSubscription by serversViewModel.existingSubscription.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf<AddRequest?>(null) }
    val incoming = koinInject<IncomingServers>()
    val incomingServer by incoming.next.collectAsStateWithLifecycle()
    LaunchedEffect(incomingServer) {
        when (val server = incoming.take()) {
            is IncomingServer.File -> serversViewModel.add(server.raw, server.fileName)
            is IncomingServer.Link -> adding = AddRequest(groupId = null, text = server.raw)
            null -> Unit
        }
    }
    val chainChoices by chainsViewModel.serverChoices.collectAsStateWithLifecycle()

    var sharing by remember { mutableStateOf<ShareRequest?>(null) }
    var moving by remember { mutableStateOf<MoveRequest?>(null) }
    var editing by remember { mutableStateOf<ServerEntity?>(null) }
    var editingChain by remember { mutableStateOf<ServerEntity?>(null) }
    var deleting by remember { mutableStateOf<List<ServerEntity>?>(null) }
    var sheetId by remember { mutableStateOf<Long?>(null) }
    var editingGroupId by remember { mutableStateOf<Long?>(null) }
    val selection = rememberSelection(servers.servers.map { it.id })
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    val found = query?.takeIf { it.isNotBlank() }?.let(servers::search)
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = query != null && !selection.active,
        onBackCompleted = { query = null }
    )

    val startVpn = rememberVpnStartRequest(onGranted = viewModel::startVpn)
    val showMessage = rememberShowMessage()
    val localNetworkDenied = stringResource(Res.string.local_network_denied)
    val requestLocalNetwork = rememberLocalNetworkRequest { granted ->
        if (!granted) showMessage(localNetworkDenied)
        startVpn()
    }
    val onConnectClick = { if (ui.bypassLan) requestLocalNetwork() else startVpn() }
    val localServerDenied = stringResource(Res.string.local_network_server_denied)
    val allowLocalNetwork = rememberLocalNetworkRequest { granted -> if (!granted) showMessage(localServerDenied) }
    val unreachableLocalServers = if (localNetworkAllowed()) emptyList() else servers.servers.filter { it.id in stats.deniedServers }

    val connected = state.isActive
    val snackbarHostState = remember { SnackbarHostState() }
    val deleteLabel = stringResource(Res.string.delete)
    LaunchedEffect(serversViewModel) {
        serversViewModel.unreachable.collect { ids ->
            val message = getPluralString(Res.plurals.unreachable_servers, ids.size, ids.size)
            val result = snackbarHostState.showSnackbar(message, actionLabel = deleteLabel, duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) {
                deleting = serversViewModel.uiState.value.servers.filter { it.id in ids }.ifEmpty { null }
            }
        }
    }

    val bulk = ServerBulkActions(
        onSetHidden = serversViewModel::setHidden,
        onDelete = { ids -> deleting = servers.servers.filter { it.id in ids } },
        onRemoveFromGroup = serversViewModel::removeFromGroup,
        onMove = { ids, done -> moving = MoveRequest(ids, done) },
        canMove = { ids ->
            servers.servers.filter { it.id in ids }
                .let { picked -> picked.isNotEmpty() && picked.all { it.canJoinGroup(it.groupId?.let(servers.groups::get)) } }
        },
        onNewGroup = serversViewModel::copyToNewGroup
    )

    val content = ErkinScreenContent(
        ui = ui,
        state = state,
        stats = stats,
        servers = servers,
        query = query,
        shown = found ?: servers.tree.root,
        onQueryChange = { query = it },
        connected = connected,
        onToggle = { if (connected) viewModel.stopVpn() else onConnectClick() },
        onDismissHint = { viewModel.dismissHomeHint() },
        onNavigateToApps = onNavigateToApps,
        localServers = unreachableLocalServers.map { serverName(it.name) },
        onAllowLocalNetwork = allowLocalNetwork,
        onByedpiClick = onNavigateToByeDpi,
        vpnServers = vpnServers,
        onAddServerClick = { adding = AddRequest(groupId = null) },
        onTest = serversViewModel::test,
        onStopTest = serversViewModel::stopTest,
        onReorder = serversViewModel::reorder,
        onSelect = { serversViewModel.select(it) },
        onSelectGroup = serversViewModel::selectGroup,
        onSelectWholeGroup = serversViewModel::selectWholeGroup,
        onEdit = { server ->
            when (server.kind) {
                is ServerKind.Link -> editing = server
                is ServerKind.Chain -> editingChain = server
            }
        },
        onShare = { server -> sharing = ShareRequest(server.name, server.link) },
        onDelete = { deleting = listOf(it) },
        groups = GroupActions(
            refreshing = servers.refreshing,
            waitingLists = waitingLists,
            onOpen = { sheetId = it },
            onTest = serversViewModel::test,
            onStopTest = serversViewModel::stopTest,
            onRefresh = serversViewModel::refreshSubscription,
            onAdd = { adding = AddRequest(groupId = it) },
            onEdit = { editingGroupId = it },
            onShare = { id -> shareText(servers, id)?.let { sharing = ShareRequest(groupName(servers, id), it) } },
            onUngroup = serversViewModel::dissolveGroup,
            onDelete = { id -> deleting = servers.servers.filter { it.groupId == id } },
            onRulesEnabled = serversViewModel::setSubscriptionRulesEnabled
        ),
        onRemoveFromGroup = { serversViewModel.removeFromGroup(listOf(it.id)) },
        snackbarHostState = snackbarHostState,
        selection = selection,
        bulk = bulk,
        onSetHidden = serversViewModel::setHidden
    )

    BoxWithConstraints {
        if (needsTwoColumns(maxWidth, maxHeight)) ErkinScreenLandscape(content) else ErkinScreenPortrait(content)
    }

    sheetId?.let { id ->
        val item = servers.group(id)
        if (item == null) {
            LaunchedEffect(id) { sheetId = null }
        } else {
            ServerSheet(
                folder = ServerFolder.Group(id),
                choices = servers.choices,
                mode = ServerSheetMode.Manage(
                    actions = content.groups,
                    servers = bulk,
                    lead = if (servers.servers.canRunWhole(item.id)) ({ close: () -> Unit -> WholeGroupRow(content, item, onSelected = close) }) else null
                ) { node, check, handle, close ->
                    FolderNodeRow(content, node, check, handle, sheet = item, onSelected = close)
                },
                onDismiss = { sheetId = null }
            )
        }
    }

    sharing?.let { request ->
        ShareDialog(title = serverName(request.name), text = request.text, onDismiss = { sharing = null })
    }

    adding?.let { request ->
        key(request) {
            AddServerDialog(
                initialText = request.text,
                onDismiss = { adding = null },
                onReadFile = { file, onRead -> serversViewModel.readConfigFile(file::open, onRead) },
                onAdd = { raw, fileName -> serversViewModel.add(raw, fileName, request.groupId); adding = null }
            )
        }
    }

    moving?.let { request ->
        MoveToGroupDialog(
            groups = servers.tree.root.filterIsInstance<ServerNode.Group>().filter { it.kind == GroupKind.Local },
            onDismiss = { moving = null },
            onNewGroup = {
                serversViewModel.moveToNewGroup(request.ids)
                request.done()
                moving = null
            },
            onGroup = { groupId ->
                serversViewModel.moveToGroup(request.ids, groupId)
                request.done()
                moving = null
            }
        )
    }

    editingChain?.let { chain ->
        val chainInvalid = stringResource(Res.string.chain_invalid)
        ChainDialog(
            initial = chain,
            choices = chainChoices,
            onDismiss = { editingChain = null },
            onSave = { name, spec ->
                chainsViewModel.save(chain, name, spec) { saved -> if (saved) editingChain = null else showMessage(chainInvalid) }
            },
            onDelete = {
                editingChain = null
                deleting = listOf(chain)
            }
        )
    }

    editingGroupId?.let { id ->
        val stored = servers.groups[id]
        val url = stored?.url
        val placeholder = stored?.title ?: url?.let(ServerGroupEntity::hostOf) ?: stored?.name.orEmpty()
        when {
            stored == null -> LaunchedEffect(id) { editingGroupId = null }
            url != null -> EditSubscriptionDialog(
                name = stored.name.orEmpty(),
                placeholder = placeholder,
                link = url,
                onDismiss = { editingGroupId = null },
                onSave = { name, link ->
                    serversViewModel.editSubscription(id, name, link)
                    editingGroupId = null
                }
            )
            else -> RenameDialog(
                current = stored.name.orEmpty(),
                placeholder = placeholder,
                onDismiss = { editingGroupId = null },
                onSave = { name ->
                    serversViewModel.renameGroup(id, name)
                    editingGroupId = null
                }
            )
        }
    }

    editing?.let { server ->
        val edit = remember(server) { ServerEdit(server) }
        EditServerDialog(
            edit = edit,
            onDismiss = { editing = null },
            onSave = { name, link, login ->
                serversViewModel.save(edit, name, link, login)
                editing = null
            }
        )
    }

    deleting?.let { targets ->
        DestructiveConfirmDialog(
            onDismiss = { deleting = null },
            onConfirm = {
                serversViewModel.delete(targets)
                selection.forget(targets.map { it.id })
                deleting = null
            },
            title = {
                val title = if (targets.size == 1) Res.string.delete_server_title else Res.string.delete_servers_title
                Text(stringResource(title))
            },
            text = {
                val last = targets.size >= servers.servers.size && ui.hasVpnApps
                val single = targets.singleOrNull()
                if (single != null) {
                    val displayName = serverName(single.name)
                    val message = if (last) Res.string.delete_last_server_message else Res.string.delete_server_message
                    Text(stringResource(message, displayName))
                } else {
                    val message = if (last) Res.string.delete_all_servers_message else Res.string.delete_servers_message
                    val names = serverNames()
                    Column {
                        Text(stringResource(message, targets.size))
                        Spacer(Modifier.height(12.dp))
                        ScrollableColumn(modifier = Modifier.heightIn(max = 240.dp)) {
                            targets.forEach { server ->
                                Text(
                                    text = "• ${names.of(server.name)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        )
    }

    if (login != null) {
        val request = login
        LoginDialog(
            hint = stringResource(
                when {
                    request is LoginRequest.NewServer -> Res.string.login_openvpn_hint
                    else -> Res.string.login_wrong
                }
            ),
            confirmLabel = stringResource(if (request is LoginRequest.NewServer) Res.string.add else Res.string.save),
            initialUsername = (request as? LoginRequest.Existing)?.username.orEmpty(),
            onDismiss = serversViewModel::cancelLogin,
            onSubmit = serversViewModel::submitLogin
        )
    }

    if (existingSubscription != null) {
        AppDialog(
            title = stringResource(Res.string.subscription_exists_title),
            onDismiss = serversViewModel::cancelExistingSubscription,
            buttons = {
                TextButton(onClick = { serversViewModel.addExistingSubscription(ExistingSubscription.COPY) }) {
                    Text(stringResource(Res.string.subscription_add_copy))
                }
                TextButton(onClick = { serversViewModel.addExistingSubscription(ExistingSubscription.REFRESH) }) {
                    Text(stringResource(Res.string.refresh_subscription))
                }
            }
        ) {
            Text(stringResource(Res.string.subscription_exists_text))
        }
    }

    servers.error?.let { error ->
        val message = when (error) {
            ServerError.InvalidLink -> stringResource(Res.string.invalid_link_error)
            ServerError.EmptySubscription -> stringResource(Res.string.no_servers_in_subscription)
            ServerError.SubscriptionLinkTaken -> stringResource(Res.string.subscription_link_taken)
            is ServerError.FetchFailed -> stringResource(Res.string.fetch_subscription_failed, error.reason)
            is ServerError.Refused -> when (error.refusal) {
                SubscriptionRefusal.DEVICE_LIMIT -> stringResource(Res.string.subscription_device_limit)
                SubscriptionRefusal.HWID_REQUIRED -> stringResource(Res.string.subscription_hwid_required)
            }
        }
        AlertDialog(
            onDismissRequest = { serversViewModel.clearError() },
            confirmButton = {
                TextButton(onClick = { serversViewModel.clearError() }) { Text(stringResource(Res.string.ok)) }
            },
            title = { Text(stringResource(Res.string.dialog_error)) },
            text = { Text(message) }
        )
    }
}

class VpnServersEntry(val anyDown: Boolean = false, val onOpen: (() -> Unit)? = null)

private class AddRequest(val groupId: Long?, val text: String = "")

private class ShareRequest(val name: String, val text: String)

private class MoveRequest(val ids: List<Long>, val done: () -> Unit)

private fun groupName(servers: ServersUiState, groupId: Long): String =
    servers.tree.root.filterIsInstance<ServerNode.Group>().firstOrNull { it.id == groupId }?.name.orEmpty()

private fun shareText(servers: ServersUiState, groupId: Long): String? = when (val kind = servers.groups[groupId]?.kind) {
    is GroupKind.Subscription -> kind.url
    GroupKind.Local -> servers.servers.filter { it.groupId == groupId }.joinToString("\n") { it.link }
    null -> null
}

@Composable
private fun mainServerLabel(c: ErkinScreenContent, server: ServerEntity): String =
    c.servers.tree.wholeGroup?.let { group -> wholeGroupName(group.displayName) }
        ?: listOfNotNull(serverName(server.name), server.protocolLabel).joinToString(" · ")

internal class ErkinScreenContent(
    val ui: ErkinUiState,
    val state: VpnState,
    val stats: ConnectionStats,
    val servers: ServersUiState,
    val query: String?,
    val shown: List<ServerNode>,
    val onQueryChange: (String?) -> Unit,
    val connected: Boolean,
    val onToggle: () -> Unit,
    val onDismissHint: () -> Unit,
    val onNavigateToApps: () -> Unit,
    val localServers: List<String>,
    val onAllowLocalNetwork: () -> Unit,
    val onByedpiClick: () -> Unit,
    val vpnServers: VpnServersEntry,
    val onAddServerClick: () -> Unit,
    val onTest: (servers: List<Long>) -> Deferred<List<Long>?>,
    val onStopTest: () -> Unit,
    val onReorder: (List<Long>) -> Unit,
    val onSelect: (ServerEntity) -> Unit,
    val onSelectGroup: (groupId: Long) -> Unit,
    val onSelectWholeGroup: (groupId: Long) -> Unit,
    val onEdit: (ServerEntity) -> Unit,
    val onShare: (ServerEntity) -> Unit,
    val onDelete: (ServerEntity) -> Unit,
    val groups: GroupActions,
    val onRemoveFromGroup: (ServerEntity) -> Unit,
    val snackbarHostState: SnackbarHostState,
    val selection: Selection,
    val bulk: ServerBulkActions,
    val onSetHidden: (ids: Collection<Long>, hidden: Boolean) -> Unit
) {
    val searching: Boolean get() = query != null
    val filtering: Boolean get() = !query.isNullOrBlank()
    val showsAppsHint: Boolean get() = ui.homeHintSeen && !connected && !ui.hasRoutedApps
}

internal fun needsTwoColumns(width: Dp, height: Dp): Boolean = height < ONE_COLUMN_HEIGHT && width > height

private val ONE_COLUMN_HEIGHT = 560.dp

@Composable
private fun ErkinScreenPortrait(c: ErkinScreenContent) {
    val cardBelow = c.ui.cardPosition == HomeCardPosition.BOTTOM
    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(KEYBOARD_INSETS)
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(8.dp))
        if (cardBelow) {
            Hints(c)
        } else {
            ConnectionSection(c)
            Spacer(Modifier.height(16.dp))
        }
        ServerListPanel(
            c = c,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        )
        if (cardBelow && !c.searching) {
            Spacer(Modifier.height(16.dp))
            ConnectionSection(c, cardBelow = true)
        }
        if (c.servers.servers.isNotEmpty() || cardBelow) Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun ErkinScreenLandscape(c: ErkinScreenContent) {
    Row(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(KEYBOARD_INSETS)
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        ScrollableColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            ConnectionSection(c)
        }

        Spacer(Modifier.width(16.dp))

        Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
            ServerListPanel(
                c = c,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )
        }
    }
}

@Composable
private fun ColumnScope.Hints(c: ErkinScreenContent) {
    SetupHint(c)
    if (c.localServers.isNotEmpty()) {
        LocalNetworkCard(c)
        Spacer(Modifier.height(12.dp))
    }
    if (c.showsAppsHint) {
        AddAppsCard(onClick = c.onNavigateToApps)
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun ColumnScope.SetupHint(c: ErkinScreenContent) {
    if (c.ui.homeHintSeen) return
    val hasServers = c.servers.servers.isNotEmpty()
    SetupChecklist(
        done = { step ->
            when (step) {
                SetupStep.Server -> hasServers
                SetupStep.Apps -> c.ui.hasByedpiApps || (hasServers && c.ui.hasVpnApps)
                SetupStep.Connect -> c.connected
            }
        },
        onStep = { step ->
            when (step) {
                SetupStep.Server -> c.onAddServerClick
                SetupStep.Apps -> c.onNavigateToApps
                SetupStep.Connect -> null
            }
        },
        onDismiss = c.onDismissHint
    )
    Spacer(Modifier.height(12.dp))
}

@Composable
private fun ColumnScope.ConnectionSection(c: ErkinScreenContent, cardBelow: Boolean = false) {
    if (!cardBelow) SetupHint(c)

    val canStart = c.ui.runsWithoutServer || (c.servers.selected != null && c.ui.hasRoutedApps)
    val enabled = c.state != VpnState.Connecting && (c.connected || canStart)
    val card: @Composable () -> Unit = {
        ConnectionCard(
            state = c.state,
            stats = c.stats,
            connected = c.connected,
            enabled = enabled,
            onToggle = c.onToggle,
            modifier = Modifier.zIndex(1f),
            server = c.servers.selected?.takeIf { c.ui.hasVpnApps }?.let { server -> mainServerLabel(c, server) }
        )
    }

    if (cardBelow) {
        ChannelsRow(c, cardBelow = true)
        card()
    } else {
        card()
        ChannelsRow(c)
    }

    if (!cardBelow && c.localServers.isNotEmpty()) {
        Spacer(Modifier.height(12.dp))
        LocalNetworkCard(c)
    }
    if (!cardBelow && c.showsAppsHint) {
        Spacer(Modifier.height(12.dp))
        AddAppsCard(onClick = c.onNavigateToApps)
    }
}

@Composable
private fun ChannelsRow(c: ErkinScreenContent, cardBelow: Boolean = false) {
    val corner = CONNECTION_CARD_CORNER
    val topInset = if (cardBelow) 0.dp else corner
    val bottomInset = if (cardBelow) corner else 0.dp
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tucked(corner, underCard = !cardBelow)
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        val cardModifier = Modifier.weight(1f).fillMaxHeight()
        ChannelStatusCard(
            type = ConnectionType.VPN,
            tone = ChannelTone.vpn(c.stats, c.servers.noServers),
            active = c.stats.vpnActive,
            up = c.stats.vpnUp,
            hasApps = c.ui.hasVpnApps,
            noServers = c.servers.noServers,
            latencyMs = c.stats.vpnLatencyMs,
            country = c.stats.vpnCountry,
            wholeGroup = c.servers.tree.wholeGroup != null,
            groupHealth = c.stats.groupHealth,
            serverDown = c.vpnServers.anyDown,
            onClick = c.vpnServers.onOpen?.takeIf { c.stats.vpnActive },
            shape = if (cardBelow) RoundedCornerShape(topStart = corner) else RoundedCornerShape(bottomStart = corner),
            topInset = topInset,
            bottomInset = bottomInset,
            modifier = cardModifier
        )
        ChannelStatusCard(
            type = ConnectionType.BYEDPI,
            tone = ChannelTone.byedpi(c.stats),
            active = c.stats.byedpiActive,
            up = c.stats.byedpiUp,
            hasApps = c.ui.hasByedpiApps,
            shape = if (cardBelow) RoundedCornerShape(topEnd = corner) else RoundedCornerShape(bottomEnd = corner),
            topInset = topInset,
            bottomInset = bottomInset,
            modifier = cardModifier,
            reachable = c.stats.byedpiReachable,
            total = c.stats.byedpiTotal,
            checking = c.stats.byedpiChecking,
            onClick = c.onByedpiClick
        )
    }
}

private fun Modifier.tucked(depth: Dp, underCard: Boolean): Modifier = layout { measurable, constraints ->
    val shift = depth.roundToPx()
    val placeable = measurable.measure(
        constraints.copy(
            minHeight = constraints.minHeight + shift,
            maxHeight = if (constraints.hasBoundedHeight) constraints.maxHeight + shift else Constraints.Infinity
        )
    )
    layout(placeable.width, placeable.height - shift) { placeable.place(0, if (underCard) -shift else 0) }
}

@Composable
private fun AddAppsCard(onClick: () -> Unit) {
    HintCard(Icons.Default.Apps, stringResource(Res.string.connection_no_routed_apps), onClick)
}

@Composable
private fun LocalNetworkCard(c: ErkinScreenContent) {
    HintCard(Icons.Default.Lan, stringResource(Res.string.local_network_server, c.localServers.joinToString()), c.onAllowLocalNetwork)
}

@Composable
private fun HintCard(icon: ImageVector, text: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f)
            )
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

private val KEYBOARD_INSETS: WindowInsets
    @Composable get() = WindowInsets.ime.exclude(WindowInsets.navigationBars)
