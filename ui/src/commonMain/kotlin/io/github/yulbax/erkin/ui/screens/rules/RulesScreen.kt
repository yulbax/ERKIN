package io.github.yulbax.erkin.ui.screens.rules

import io.github.yulbax.erkin.ui.viewmodel.ConditionText
import io.github.yulbax.erkin.ui.viewmodel.RuleSummary
import io.github.yulbax.erkin.vpn.core.RoutingRule
import io.github.yulbax.erkin.ui.viewmodel.isBroken
import io.github.yulbax.erkin.data.rules.SavedRule
import io.github.yulbax.erkin.ui.components.GroupListItem
import io.github.yulbax.erkin.ui.components.rememberNestedFocus
import io.github.yulbax.erkin.ui.components.rememberSelection
import io.github.yulbax.erkin.ui.components.DestructiveConfirmDialog
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import io.github.yulbax.erkin.ui.components.ScrollableLazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.yulbax.erkin.data.executableName
import io.github.yulbax.erkin.rulelist.RuleListState
import io.github.yulbax.erkin.ui.components.AppIcon
import io.github.yulbax.erkin.ui.components.AddFab
import io.github.yulbax.erkin.ui.components.EmptyAction
import io.github.yulbax.erkin.ui.components.EmptyState
import io.github.yulbax.erkin.ui.components.HintBanner
import io.github.yulbax.erkin.ui.components.SelectionBar
import io.github.yulbax.erkin.ui.platform.appsCanBypass
import io.github.yulbax.erkin.ui.res.*
import io.github.yulbax.erkin.ui.screens.apps.ChannelButton
import io.github.yulbax.erkin.ui.screens.apps.ChannelMenu
import io.github.yulbax.erkin.ui.screens.apps.ruleChannelChoices
import io.github.yulbax.erkin.ui.screens.apps.menuServer
import io.github.yulbax.erkin.ui.viewmodel.RulesViewModel
import io.github.yulbax.erkin.ui.viewmodel.RuleAppChoice
import io.github.yulbax.erkin.ui.viewmodel.ServerChoices
import io.github.yulbax.erkin.vpn.core.RuleTarget
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import io.github.yulbax.erkin.catalog.Catalog
import io.github.yulbax.erkin.data.server.ServerFolder
import io.github.yulbax.erkin.ui.screens.erkin.ServerSheetMode
import io.github.yulbax.erkin.ui.screens.erkin.ServerSheet

@Composable
fun Rules(onOpenRuleSets: () -> Unit, viewModel: RulesViewModel = koinViewModel()) {
    val rules by viewModel.rules.collectAsStateWithLifecycle()
    val hintSeen by viewModel.hintSeen.collectAsStateWithLifecycle()
    val listStates by viewModel.listStates.collectAsStateWithLifecycle()
    val catalogSets by viewModel.catalogSets.collectAsStateWithLifecycle()
    val catalog by viewModel.catalog.collectAsStateWithLifecycle()
    val choices by viewModel.serverChoices.collectAsStateWithLifecycle()
    val apps by viewModel.apps.collectAsStateWithLifecycle()
    var pickingServer by remember { mutableStateOf<SavedRule?>(null) }
    var editing by remember { mutableStateOf<SavedRule?>(null) }
    var adding by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<List<SavedRule>?>(null) }
    val selection = rememberSelection(rules.map { it.id })
    val checked = selection.checked
    val selecting = selection.active
    val toggle = { rule: SavedRule -> selection.toggle(rule.id) }

    var order by remember { mutableStateOf(rules) }
    LaunchedEffect(rules) { order = rules }
    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val fromIndex = order.indexOfFirst { it.id == from.key }
        val toIndex = order.indexOfFirst { it.id == to.key }
        if (fromIndex >= 0 && toIndex >= 0) {
            order = order.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
        }
    }

    val hint = stringResource(Res.string.rules_description) + "\n\n" +
        stringResource(
            if (appsCanBypass) Res.string.rules_scope_tunneled else Res.string.rules_scope_all
        )

    Box(modifier = Modifier.fillMaxSize()) {
        ScrollableLazyColumn(
            state = listState,
            contentPadding = PaddingValues(top = 8.dp, bottom = 96.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            if (!hintSeen) {
                item(key = HINT_KEY) {
                    HintBanner(
                        text = hint,
                        onDismiss = viewModel::dismissHint,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                    )
                }
            }
            itemsIndexed(order, key = { _, rule -> rule.id }) { index, rule ->
                ReorderableItem(reorderState, key = rule.id) { dragging ->
                    val elevation by animateDpAsState(if (dragging) 6.dp else 0.dp)
                    val isChecked = rule.id in checked
                    GroupListItem(
                        index = if (dragging) 0 else index,
                        count = if (dragging) 1 else order.size,
                        checked = isChecked,
                        shadowElevation = elevation
                    ) {
                        RuleRow(
                            rule = rule.rule,
                            listStates = listStates,
                            catalog = catalog,
                            selecting = selecting,
                            checked = isChecked,
                            onClick = { if (selecting) toggle(rule) else editing = rule },
                            onLongClick = { toggle(rule) },
                            choices = choices,
                            app = rule.rule.app?.let { id -> apps.firstOrNull { it.packageName == id } ?: RuleAppChoice(id, executableName(id), null, regular = true) },
                            onTargetChange = { viewModel.setTarget(rule, it) },
                            onChooseServer = { pickingServer = rule },
                            handle = {
                                IconButton(
                                    onClick = {},
                                    modifier = Modifier.draggableHandle(
                                        onDragStopped = { viewModel.reorder(order.map { it.id }) }
                                    )
                                ) {
                                    Icon(
                                        Icons.Default.DragHandle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        )
                    }
                }
            }
        }
        if (order.isEmpty()) {
            EmptyState(
                text = stringResource(Res.string.rules_empty),
                action = EmptyAction(stringResource(Res.string.add_rule)) { adding = true },
                modifier = Modifier.align(Alignment.Center)
            )
        }
        SelectionBar(
            visible = selecting,
            count = checked.size,
            onClear = selection::clear,
            onSelectAll = selection::selectAll,
            onDelete = { deleting = rules.filter { it.id in checked } }
        )
        if (!selecting && order.isNotEmpty()) {
            AddFab(
                onClick = { adding = true },
                contentDescription = stringResource(Res.string.add_rule),
                size = 64.dp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
            )
        }
    }

    if (adding || editing != null) {
        val existing = editing
        RuleDialog(
            initial = existing?.rule,
            onDismiss = {
                adding = false
                editing = null
            },
            onSave = { rule ->
                viewModel.save(existing?.id, rule)
                adding = false
                editing = null
            },
            onDelete = existing?.let {
                {
                    editing = null
                    deleting = listOf(it)
                }
            },
            ruleSets = listStates,
            catalogSets = catalogSets,
            presets = viewModel.presets,
            choices = choices,
            apps = apps,
            appSearch = viewModel.appSearch,
            geo = viewModel.geo,
            onOpenRuleSets = {
                adding = false
                editing = null
                onOpenRuleSets()
            }
        )
    }

    pickingServer?.let { rule ->
        ServerSheet(
            folder = ServerFolder.Root,
            choices = choices,
            mode = ServerSheetMode.Pick(
                current = choices.current(rule.rule.target.channel, rule.rule.serverId),
                onPick = { serverId -> viewModel.setServer(rule, serverId) }
            ),
            onDismiss = { pickingServer = null },
            subtitle = rule.rule.title(listStates, catalog)
        )
    }

    deleting?.let { targets ->
        DestructiveConfirmDialog(
            onDismiss = { deleting = null },
            onConfirm = {
                viewModel.delete(targets)
                selection.forget(targets.map { it.id })
                deleting = null
            },
            title = { Text(stringResource(Res.string.delete_rules_title)) },
            text = {
                val single = targets.singleOrNull()
                if (single != null) {
                    Text(stringResource(Res.string.delete_rule_message, single.rule.title(listStates, catalog)))
                } else {
                    Text(stringResource(Res.string.delete_rules_message, targets.size))
                }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RuleRow(
    rule: RoutingRule,
    listStates: Map<String, RuleListState>,
    catalog: Catalog,
    selecting: Boolean,
    checked: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    choices: ServerChoices,
    app: RuleAppChoice?,
    onTargetChange: (RuleTarget) -> Unit,
    onChooseServer: () -> Unit,
    handle: @Composable () -> Unit
) {
    val target = rule.target
    val summary = RuleSummary.of(rule.conditions.map { ConditionText(it.name(listStates, catalog), it.description(listStates, catalog), it.isBroken(listStates, catalog)) })
    var menuOpen by remember { mutableStateOf(false) }
    val focus = rememberNestedFocus()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(focus.ownerModifier)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = 4.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        handle()
        Spacer(Modifier.width(4.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = summary.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = summary.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = if (summary.broken) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (app != null) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                    AppIcon(app.packageName, app.path, app.name, 16.dp, Modifier.padding(end = 6.dp))
                    Text(
                        text = app.name,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        if (selecting) {
            Checkbox(checked = checked, onCheckedChange = null)
        } else {
            Box(focus.insideModifier) {
                ChannelButton(
                    type = target.channel,
                    server = choices.label(target.channel, rule.serverId),
                    enabled = true,
                    onClick = { menuOpen = true }
                )
                ChannelMenu(
                    channels = ruleChannelChoices,
                    expanded = menuOpen,
                    current = target.channel,
                    vpnEnabled = true,
                    server = choices.menuServer(target.channel, rule.serverId),
                    onDismiss = { menuOpen = false },
                    onSelect = { type ->
                        menuOpen = false
                        if (type != target.channel) RuleTarget.of(type)?.let(onTargetChange)
                    },
                    onChooseServer = {
                        menuOpen = false
                        onChooseServer()
                    }
                )
            }
        }
    }
}

private const val HINT_KEY = "hint"
