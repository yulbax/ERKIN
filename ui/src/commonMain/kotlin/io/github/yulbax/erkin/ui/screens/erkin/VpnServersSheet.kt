package io.github.yulbax.erkin.ui.screens.erkin

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AltRoute
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.yulbax.erkin.catalog.Catalog
import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.data.server.ServerFolder
import io.github.yulbax.erkin.data.server.isLink
import io.github.yulbax.erkin.rulelist.RuleListState
import io.github.yulbax.erkin.ui.components.AppIcon
import io.github.yulbax.erkin.ui.components.ChainIcon
import io.github.yulbax.erkin.ui.components.CountryFlag
import io.github.yulbax.erkin.ui.components.ListHeader
import io.github.yulbax.erkin.ui.components.PickerList
import io.github.yulbax.erkin.ui.components.PickerSheet
import io.github.yulbax.erkin.ui.components.ROW_SPACING
import io.github.yulbax.erkin.ui.components.color
import io.github.yulbax.erkin.ui.components.rememberNestedFocus
import io.github.yulbax.erkin.ui.components.serverName
import io.github.yulbax.erkin.ui.res.*
import io.github.yulbax.erkin.ui.screens.rules.displayValue
import io.github.yulbax.erkin.ui.theme.StatusGreen
import io.github.yulbax.erkin.ui.viewmodel.BoundServerUse
import io.github.yulbax.erkin.ui.viewmodel.CurrentServer
import io.github.yulbax.erkin.ui.viewmodel.MainServerHealth
import io.github.yulbax.erkin.ui.viewmodel.MainServerUse
import io.github.yulbax.erkin.ui.viewmodel.ServerChoices
import io.github.yulbax.erkin.ui.viewmodel.ServerPickerPage
import io.github.yulbax.erkin.ui.viewmodel.VpnServersViewModel
import io.github.yulbax.erkin.ui.viewmodel.responds
import io.github.yulbax.erkin.ui.viewmodel.serverPickerPage
import io.github.yulbax.erkin.vpn.ExitCountry
import io.github.yulbax.erkin.vpn.ServerChecks
import io.github.yulbax.erkin.vpn.core.ProbeResult
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import kotlin.math.ceil

private sealed interface VpnServersPage {
    val key: Any

    data object InUse : VpnServersPage {
        override val key: Any get() = this
    }

    class Replace(val use: BoundServerUse, val picker: ServerPickerPage) : VpnServersPage {
        override val key: Any get() = picker.folder
    }
}

@Composable
internal fun VpnServersSheet(viewModel: VpnServersViewModel, onDismiss: () -> Unit, onOpenApp: (packageName: String) -> Unit) {
    val inUse = viewModel.inUse.collectAsStateWithLifecycle().value
    val choices by viewModel.choices.collectAsStateWithLifecycle()
    val mainHealth by viewModel.mainHealth.collectAsStateWithLifecycle()
    val listStates by viewModel.listStates.collectAsStateWithLifecycle()
    val catalog by viewModel.catalog.collectAsStateWithLifecycle()
    val tests = koinInject<ServerChecks>()
    val test by tests.testing.collectAsState()
    var replacing by remember { mutableStateOf<Long?>(null) }
    var folder by remember { mutableStateOf<ServerFolder>(ServerFolder.Root) }
    var query by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(emptySet<Long>()) }
    val revealed = inUse.bound.associate { use ->
        key(use.server.id) { use.server.id to revealedRows(use, open = use.expandable && use.server.id in expanded) }
    }
    val closeReplacing = {
        replacing = null
        folder = ServerFolder.Root
        query = ""
    }
    val page = inUse.bound.firstOrNull { it.server.id == replacing }?.let { use ->
        VpnServersPage.Replace(use, serverPickerPage(choices, query, folder, CurrentServer.Bound(use.server.id), testing = test.remaining))
    } ?: VpnServersPage.InUse
    val queue = when (page) {
        VpnServersPage.InUse -> choices.tree.testQueue(inUse.testable)
        is VpnServersPage.Replace -> page.picker.testQueue
    }

    PickerSheet(
        title = when (page) {
            VpnServersPage.InUse -> stringResource(Res.string.vpn_servers_title)
            is VpnServersPage.Replace -> page.picker.group ?: stringResource(Res.string.vpn_server_instead, serverName(page.use.server.name))
        },
        subtitle = when (page) {
            VpnServersPage.InUse -> respondingText(listOfNotNull(inUse.main).map { it.responds(choices, mainHealth) } + inUse.bound.map { choices.responds(it.server.id) })
            is VpnServersPage.Replace -> page.use.summary(named = true)
        },
        searchPlaceholder = stringResource(Res.string.search_servers),
        query = query,
        onQueryChange = { query = it },
        onDismiss = onDismiss,
        page = page,
        pageKey = { it.key },
        onBack = when (page) {
            VpnServersPage.InUse -> null
            is VpnServersPage.Replace -> if (page.picker.group != null) ({ folder = ServerFolder.Root }) else closeReplacing
        },
        action = queue.takeIf { it.isNotEmpty() }?.let { ids ->
            { LatencyTestButton(test, onStop = tests::stop) { IconButton(onClick = { tests.run(ids) }) { PingIcon() } } }
        },
        searchable = page is VpnServersPage.Replace
    ) { shown, close ->
        when (shown) {
            VpnServersPage.InUse -> PickerList(spacing = 0.dp) {
                inUse.main?.let { use ->
                    item(key = MAIN_KEY) {
                        ListHeader(stringResource(Res.string.vpn_server_main), HEADER_PADDING)
                        MainServerRow(use, choices, mainHealth, testing = use.server.id in test.remaining)
                    }
                }
                if (inUse.bound.isNotEmpty()) {
                    item(key = ASSIGNED_KEY) { ListHeader(stringResource(Res.string.vpn_servers_assigned), HEADER_PADDING) }
                }
                inUse.bound.forEach { use ->
                    val id = use.server.id
                    val open = use.expandable && id in expanded
                    val openApp: (String) -> Unit = { packageName -> close { onOpenApp(packageName) } }
                    item(key = id) {
                        BoundServerRow(
                            use = use,
                            choices = choices,
                            testing = id in test.remaining,
                            expanded = open,
                            onClick = when {
                                use.expandable -> ({ expanded = if (open) expanded - id else expanded + id })
                                else -> use.apps.singleOrNull()?.let { app -> { openApp(app.packageName) } }
                            },
                            onReplace = { replacing = id }
                        )
                    }
                    assignedTo(use, revealed.getValue(id).value, listStates, catalog, openApp)
                }
            }
            is VpnServersPage.Replace -> PickerList(rememberLazyListState(initialFirstVisibleItemIndex = shown.picker.firstShownRow)) {
                serverPickerRows(
                    page = shown.picker,
                    onPick = { id ->
                        viewModel.replace(shown.use, id)
                        closeReplacing()
                    },
                    onOpenGroup = { folder = ServerFolder.Group(it) }
                )
            }
        }
    }
}

@Composable
private fun MainServerRow(use: MainServerUse, choices: ServerChoices, health: MainServerHealth, testing: Boolean) {
    val responds = use.responds(choices, health)
    val group = use.wholeGroup
    if (group != null) {
        ServerInUseRow(responds, result = null) { _ ->
            ServerTitle(wholeGroupName(group.displayName))
            health.group?.let { Note("${it.alive}/${it.total}") } ?: WaveDots(color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    } else {
        val result = choices.resultOf(use.server.id)
        ServerInUseRow(responds, result) { statusColor ->
            ServerTitle(serverName(use.server.name), isChain = !use.server.isLink, country = health.country)
            ServerStatus(use.server, result, testing, statusColor.takeIf { responds == false })
        }
    }
}

@Composable
private fun BoundServerRow(
    use: BoundServerUse,
    choices: ServerChoices,
    testing: Boolean,
    expanded: Boolean,
    onClick: (() -> Unit)?,
    onReplace: () -> Unit
) {
    val responds = choices.responds(use.server.id)
    val result = choices.resultOf(use.server.id)
    ServerInUseRow(
        responds = responds,
        result = result,
        onClick = onClick,
        action = {
            FilledRowButton(onClick = onReplace, modifier = Modifier.padding(horizontal = 4.dp)) {
                Icon(Icons.Default.SwapHoriz, contentDescription = stringResource(Res.string.vpn_server_replace))
            }
        }
    ) { statusColor ->
        ServerTitle(serverName(use.server.name), isChain = !use.server.isLink)
        ServerStatus(use.server, result, testing, statusColor.takeIf { responds == false })
        AssignedSummary(use, expanded, arrow = onClick != null)
    }
}

@Composable
private fun ServerInUseRow(
    responds: Boolean?,
    result: ProbeResult?,
    onClick: (() -> Unit)? = null,
    action: @Composable () -> Unit = {},
    content: @Composable ColumnScope.(statusColor: Color) -> Unit
) {
    val statusColor = when (responds) {
        null -> MaterialTheme.colorScheme.outline
        true -> result?.color() ?: StatusGreen
        false -> result?.color() ?: MaterialTheme.colorScheme.error
    }
    val focus = rememberNestedFocus()
    Surface(
        shape = ROW_SHAPE,
        color = if (responds == false) statusColor.copy(alpha = FAILED_TINT) else Color.Transparent,
        modifier = Modifier
            .padding(bottom = ROW_SPACING)
            .fillMaxWidth()
            .clip(ROW_SHAPE)
            .then(if (onClick != null) focus.ownerModifier.clickable(onClick = onClick) else Modifier)
    ) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(STATUS_DOT).clip(CircleShape).background(statusColor))
            Spacer(Modifier.width(STATUS_GAP))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) { content(statusColor) }
            Box(focus.insideModifier) { action() }
        }
    }
}

@Composable
private fun ServerTitle(name: String, isChain: Boolean = false, country: ExitCountry = ExitCountry.Unknown) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (isChain) LeadingIcon(RowIcon(ChainIcon, Res.string.chain), size = 16.dp, gap = 6.dp)
        Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (country is ExitCountry.Known) {
            Spacer(Modifier.width(8.dp))
            CountryFlag(country.code, fontSize = 16.sp, framed = false)
        }
    }
}

@Composable
private fun ServerStatus(server: ServerEntity, result: ProbeResult?, testing: Boolean, failedColor: Color?) {
    val protocol = server.type.takeIf { server.isLink }.orEmpty()
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (protocol.isNotEmpty()) Note(protocol)
        ResultSuffix(result, testing, color = failedColor ?: MaterialTheme.colorScheme.onSurfaceVariant, separated = protocol.isNotEmpty())
    }
}

@Composable
private fun AssignedSummary(use: BoundServerUse, expanded: Boolean, arrow: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        AnimatedVisibility(
            visible = !expanded && use.apps.isNotEmpty(),
            enter = fadeIn() + expandHorizontally(),
            exit = fadeOut() + shrinkHorizontally()
        ) {
            Row(Modifier.padding(end = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                use.apps.take(SHOWN_ICONS).forEach { app -> AppIcon(app.packageName, app.path, app.name, SUMMARY_ICON) }
            }
        }
        AnimatedContent(
            targetState = use.summary(named = !expanded),
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            modifier = Modifier.weight(1f, fill = false).padding(end = 4.dp)
        ) { summary -> Note(summary) }
        if (arrow) {
            Icon(
                when {
                    !use.expandable -> Icons.AutoMirrored.Filled.KeyboardArrowRight
                    expanded -> Icons.Default.ExpandLess
                    else -> Icons.Default.ExpandMore
                },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(SUMMARY_ICON)
            )
        }
    }
}

@Composable
private fun revealedRows(use: BoundServerUse, open: Boolean): State<Float> {
    val animated = animateFloatAsState(
        targetValue = if (open) minOf(use.assigned, ANIMATED_ROWS).toFloat() else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
    )
    return remember(animated, use.assigned, open) {
        derivedStateOf { if (open && animated.value >= ANIMATED_ROWS) use.assigned.toFloat() else animated.value }
    }
}

private val BoundServerUse.assigned: Int get() = apps.size + rules.size

private val BoundServerUse.expandable: Boolean get() = apps.size > 1 || rules.isNotEmpty()

private fun LazyListScope.assignedTo(
    use: BoundServerUse,
    revealed: Float,
    listStates: Map<String, RuleListState>,
    catalog: Catalog,
    onOpenApp: (packageName: String) -> Unit
) {
    val shown = ceil(revealed).toInt()
    itemsIndexed(use.apps.take(shown), key = { _, app -> "${use.server.id}:app:${app.packageName}" }) { index, app ->
        AssignedRow(app.name, revealed - index, onClick = { onOpenApp(app.packageName) }) { AppIcon(app.packageName, app.path, app.name, ASSIGNED_ICON) }
    }
    itemsIndexed(use.rules.take((shown - use.apps.size).coerceAtLeast(0)), key = { _, used -> "${use.server.id}:rule:${used.rule.id}" }) { index, (rule, app) ->
        val title = rule.displayValue(listStates[rule.value], catalog)
        AssignedRow(listOfNotNull(title, app?.name).joinToString(" · "), revealed - use.apps.size - index) {
            Icon(
                Icons.AutoMirrored.Filled.AltRoute,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(ASSIGNED_ICON).padding(2.dp)
            )
        }
    }
}

@Composable
private fun AssignedRow(name: String, revealed: Float, onClick: (() -> Unit)? = null, icon: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(ASSIGNED_HEIGHT * revealed.coerceIn(0f, 1f))
            .clipToBounds()
            .wrapContentHeight(Alignment.Top, unbounded = true)
            .height(ASSIGNED_HEIGHT)
            .clip(ROW_SHAPE)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(start = 12.dp + STATUS_DOT + STATUS_GAP, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        icon()
        Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun BoundServerUse.summary(named: Boolean): String = listOfNotNull(
    when {
        apps.isEmpty() -> null
        named && apps.size <= NAMED_APPS -> apps.joinToString { it.name }
        else -> pluralStringResource(Res.plurals.profile_apps, apps.size, apps.size)
    },
    rules.size.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.subscription_rules_count, it, it) }
).joinToString(" · ")

@Composable
private fun respondingText(answers: List<Boolean?>): String {
    val failed = answers.count { it == false }
    return when {
        failed > 0 -> stringResource(Res.string.vpn_servers_some_respond, answers.size - failed, answers.size)
        null in answers -> pluralStringResource(Res.plurals.subscription_servers, answers.size, answers.size)
        else -> stringResource(Res.string.vpn_servers_all_respond)
    }
}

private val HEADER_PADDING = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 6.dp)
private const val MAIN_KEY = "main"
private const val ASSIGNED_KEY = "assigned"
private val ROW_SHAPE = RoundedCornerShape(18.dp)
private val STATUS_DOT = 10.dp
private val STATUS_GAP = 14.dp
private val SUMMARY_ICON = 18.dp
private val ASSIGNED_ICON = 24.dp
private val ASSIGNED_HEIGHT = 36.dp
private const val ANIMATED_ROWS = 16
private const val FAILED_TINT = 0.12f
private const val SHOWN_ICONS = 3
private const val NAMED_APPS = 2
