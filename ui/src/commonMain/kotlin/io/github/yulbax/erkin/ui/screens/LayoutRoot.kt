package io.github.yulbax.erkin.ui.screens

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.PermanentDrawerSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import io.github.yulbax.erkin.ui.components.SwipeableSnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalWindowInfo
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.yulbax.erkin.ui.res.*
import io.github.yulbax.erkin.ui.components.AppSearchBar
import io.github.yulbax.erkin.ui.components.ScrollableColumn
import io.github.yulbax.erkin.ui.components.SourceIcon
import io.github.yulbax.erkin.ui.components.UpdatePrompt
import io.github.yulbax.erkin.ui.platform.LocalMessages
import io.github.yulbax.erkin.ui.platform.drawerSwipeToOpen
import io.github.yulbax.erkin.ui.screens.apps.AppsSelectionBar
import io.github.yulbax.erkin.ui.screens.erkin.VpnServersEntry
import io.github.yulbax.erkin.ui.screens.erkin.VpnServersSheet
import io.github.yulbax.erkin.ui.theme.readableOn
import io.github.yulbax.erkin.ui.viewmodel.AppsMode
import io.github.yulbax.erkin.ui.viewmodel.AppsViewModel
import io.github.yulbax.erkin.ui.viewmodel.IncomingServers
import io.github.yulbax.erkin.ui.viewmodel.UpdateViewModel
import io.github.yulbax.erkin.ui.viewmodel.VpnServersViewModel
import org.koin.compose.viewmodel.koinViewModel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.material3.SnackbarResult
import org.koin.compose.koinInject
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.distinctUntilChanged
import io.github.yulbax.erkin.vpn.VpnStateRepository
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.drop
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    windowDragArea: @Composable (content: @Composable () -> Unit) -> Unit = { it() },
    topBarActions: @Composable RowScope.() -> Unit = {},
    updates: UpdateViewModel = koinViewModel()
) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val currentScreen = (navPages + subPages).firstOrNull { it.route == currentRoute } ?: Screen.Main
    val onSubPage = currentScreen in subPages

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val menuButton = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val showMessage: (String) -> Unit = { message ->
        scope.launch { snackbarHostState.showSnackbar(message, duration = SnackbarDuration.Long) }
    }
    val vpnServers: VpnServersViewModel = koinViewModel()
    val serversInUse by vpnServers.inUse.collectAsStateWithLifecycle()
    val serverChoices by vpnServers.choices.collectAsStateWithLifecycle()
    var vpnServersOpen by rememberSaveable { mutableStateOf(false) }
    UnreachableServersMessage(snackbarHostState, onShow = { vpnServersOpen = true })

    val incoming = koinInject<IncomingServers>()
    val incomingServer by incoming.next.collectAsStateWithLifecycle()
    LaunchedEffect(incomingServer) {
        if (incomingServer != null) navController.navigateToScreen(Screen.Main)
    }

    val appsViewModel: AppsViewModel = koinViewModel()
    val appsMode by appsViewModel.mode.collectAsStateWithLifecycle()
    val foundUpdate by updates.found.collectAsStateWithLifecycle()
    val onAppsScreen = currentRoute == Screen.Apps.route
    val uriHandler = LocalUriHandler.current
    LaunchedEffect(currentRoute) {
        if (currentRoute != null && !onAppsScreen) appsViewModel.stopSelecting()
    }

    val pinned = PinnedMenu.fits(windowSize())
    LaunchedEffect(pinned) {
        if (pinned) drawerState.snapTo(DrawerValue.Closed)
    }
    if (!pinned) ReturnFocusFromDrawer(drawerState, menuButton)
    val menu: @Composable () -> Unit = {
        MenuSections(currentRoute, if (pinned) Modifier.height(PinnedMenu.ROW_HEIGHT) else Modifier) { screen ->
            if (!pinned) scope.launch { drawerState.close() }
            navController.navigateToScreen(screen)
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = !pinned && (drawerSwipeToOpen || drawerState.isOpen),
        drawerContent = {
            ModalDrawerSheet(drawerState) { if (!pinned) menu() }
        }
    ) {
        Row(Modifier.fillMaxSize()) {
            if (pinned) windowDragArea {
                PermanentDrawerSheet(
                    modifier = Modifier.width(PinnedMenu.WIDTH),
                    drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ) { menu() }
            }
            Scaffold(
                modifier = Modifier.weight(1f),
                snackbarHost = { SwipeableSnackbarHost(snackbarHostState) },
                topBar = {
                    windowDragArea {
                        val selecting = (appsMode as? AppsMode.Selecting)?.takeIf { onAppsScreen }
                        if (selecting != null) {
                            AppsSelectionBar(
                                count = selecting.packages.size,
                                onCancel = appsViewModel::stopSelecting,
                                onSelectAll = appsViewModel::selectAllVisible,
                                actions = topBarActions
                            )
                        } else TopAppBar(
                            title = {
                                if (onAppsScreen) {
                                    AppSearchBar(
                                        query = appsViewModel.appSearch.query,
                                        onQueryChange = appsViewModel.appSearch::search,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp),
                                        trailing = {
                                            IconButton(
                                                onClick = { appsViewModel.startSelecting() },
                                                modifier = Modifier.padding(end = 1.5.dp)
                                            ) {
                                                Icon(Icons.Filled.Checklist, contentDescription = stringResource(Res.string.apps_select_cd))
                                            }
                                        }
                                    )
                                } else {
                                    Text(
                                        text = stringResource(currentScreen.title),
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            },
                            navigationIcon = {
                                if (onSubPage) {
                                    IconButton(onClick = { navController.popBackStack() }) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                            contentDescription = stringResource(Res.string.back)
                                        )
                                    }
                                } else if (!pinned) {
                                    IconButton(onClick = { scope.launch { drawerState.open() } }, modifier = Modifier.focusRequester(menuButton)) {
                                        Icon(
                                            imageVector = Icons.Filled.Menu,
                                            contentDescription = stringResource(Res.string.open_menu_cd)
                                        )
                                    }
                                }
                            },
                            actions = {
                                if (currentScreen == Screen.Main) {
                                    foundUpdate?.let { UpdateButton(it.release.version.toString(), updates::showFound) }
                                }
                                if (currentScreen == Screen.About) {
                                    IconButton(onClick = { runCatching { uriHandler.openUri(REPOSITORY_URL) } }) {
                                        Icon(
                                            painter = painterResource(Res.drawable.ic_github),
                                            contentDescription = stringResource(Res.string.about_repository_cd),
                                            modifier = Modifier.size(24.dp)
                                        )
                                    }
                                }
                                if (currentScreen == Screen.ByeDpi) {
                                    IconButton(onClick = { navController.navigate(Screen.SiteLists.route) }) {
                                        Icon(
                                            imageVector = Icons.Filled.Settings,
                                            contentDescription = stringResource(Res.string.byedpi_site_lists)
                                        )
                                    }
                                }
                                if (currentScreen == Screen.Rules) {
                                    IconButton(onClick = { navController.navigate(Screen.RuleSets.route) }) {
                                        Icon(
                                            imageVector = Icons.Filled.Download,
                                            contentDescription = stringResource(Res.string.rule_sets_title)
                                        )
                                    }
                                }
                                if (currentScreen == Screen.Logs) LogsActions()
                                topBarActions()
                            }
                        )
                    }
                }
            ) { innerPadding ->
                CompositionLocalProvider(LocalMessages provides showMessage) {
                    ErkinNavHost(
                        navController = navController,
                        appsViewModel = appsViewModel,
                        updates = updates,
                        vpnServers = VpnServersEntry(
                            anyDown = serversInUse.anyDown(serverChoices),
                            onOpen = { vpnServersOpen = true }.takeIf { serversInUse.bound.isNotEmpty() }
                        ),
                        modifier = Modifier.padding(innerPadding)
                    )
                }
                if (vpnServersOpen) VpnServersSheet(
                    viewModel = vpnServers,
                    onDismiss = { vpnServersOpen = false },
                    onOpenApp = { packageName ->
                        appsViewModel.reveal(packageName)
                        navController.navigateToScreen(Screen.Apps)
                    }
                )
                UpdatePrompt(updates)
            }
        }
    }
}

object PinnedMenu {
    val WIDTH = 280.dp
    val ROW_HEIGHT = 48.dp
    private val MIN_WINDOW = DpSize(640.dp, 480.dp)

    fun fits(window: DpSize): Boolean = window.width >= MIN_WINDOW.width && window.height >= MIN_WINDOW.height
}

@Composable
private fun windowSize(): DpSize = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.toSize().toDpSize() }

@Composable
private fun MenuSections(currentRoute: String?, rowModifier: Modifier, onNavigate: (Screen) -> Unit) {
    val items: @Composable (List<Screen>) -> Unit = { screens ->
        screens.forEach { screen ->
            DrawerItem(
                screen = screen,
                selected = currentRoute == screen.route,
                onClick = { onNavigate(screen) },
                modifier = rowModifier
            )
        }
    }
    BoxWithConstraints {
        ScrollableColumn(
            contentModifier = Modifier.heightIn(min = maxHeight)
        ) {
            Spacer(Modifier.height(12.dp))
            items(primaryNavPages)
            Spacer(Modifier.weight(1f))
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 28.dp, vertical = 8.dp)
            )
            items(secondaryNavPages)
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun UpdateButton(version: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = readableOn(colors.onSurface, colors.surface, listOf(colors.primary, colors.tertiary))),
        contentPadding = PaddingValues(horizontal = 12.dp),
        modifier = Modifier
            .padding(end = 12.dp)
            .height(36.dp)
            .shadow(UPDATE_GLOW, CircleShape, ambientColor = colors.primary, spotColor = colors.primary)
            .background(Brush.horizontalGradient(listOf(colors.primary, colors.tertiary)), CircleShape)
    ) {
        Icon(
            imageVector = Icons.Filled.Download,
            contentDescription = stringResource(Res.string.update_available_title, version),
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(version)
    }
}

private val UPDATE_GLOW = 6.dp

@Composable
private fun ReturnFocusFromDrawer(drawerState: DrawerState, menuButton: FocusRequester) {
    val inputMode = LocalInputModeManager.current
    LaunchedEffect(drawerState, menuButton, inputMode) {
        snapshotFlow { drawerState.isClosed }
            .drop(1)
            .filter { it && inputMode.inputMode == InputMode.Keyboard }
            .collect { menuButton.requestFocus() }
    }
}

@Composable
private fun DrawerItem(screen: Screen, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    NavigationDrawerItem(
        icon = { SourceIcon(screen.icon, contentDescription = null) },
        label = { Text(stringResource(screen.title)) },
        selected = selected,
        onClick = onClick,
        modifier = modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
    )
}

private const val REPOSITORY_URL = "https://github.com/yulbax/ERKIN"

@Composable
private fun UnreachableServersMessage(snackbarHostState: SnackbarHostState, onShow: () -> Unit) {
    val states = koinInject<VpnStateRepository>()
    val message = stringResource(Res.string.servers_unreachable_message)
    val show = stringResource(Res.string.servers_show)
    val currentOnShow by rememberUpdatedState(onShow)
    LaunchedEffect(states, message, show) {
        states.stats
            .map { it.unreachableServers }
            .distinctUntilChanged { old, new -> old.isNotEmpty() == new.isNotEmpty() }
            .filter { it.isNotEmpty() }
            .collectLatest {
                val result = snackbarHostState.showSnackbar(message, actionLabel = show, duration = SnackbarDuration.Long)
                if (result == SnackbarResult.ActionPerformed) currentOnShow()
            }
    }
}
