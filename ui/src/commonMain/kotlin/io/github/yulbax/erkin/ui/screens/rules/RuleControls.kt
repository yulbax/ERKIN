package io.github.yulbax.erkin.ui.screens.rules

import io.github.yulbax.erkin.ui.components.rememberNestedFocus
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Add
import io.github.yulbax.erkin.ui.viewmodel.ruleTitle
import io.github.yulbax.erkin.ui.viewmodel.listState
import io.github.yulbax.erkin.ui.viewmodel.isBroken
import io.github.yulbax.erkin.ui.viewmodel.RuleOrigin
import io.github.yulbax.erkin.ui.viewmodel.MANUAL_MATCHES
import io.github.yulbax.erkin.ui.viewmodel.RuleForm
import io.github.yulbax.erkin.vpn.core.ConditionInput
import io.github.yulbax.erkin.vpn.core.RuleCondition
import io.github.yulbax.erkin.ui.components.EditorDialog
import io.github.yulbax.erkin.ui.components.DialogAction
import io.github.yulbax.erkin.ui.components.DestructiveButton
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonColors
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.yulbax.erkin.catalog.Catalog
import io.github.yulbax.erkin.catalog.CatalogRuleSet
import io.github.yulbax.erkin.catalog.CatalogSetState
import io.github.yulbax.erkin.data.executableName
import io.github.yulbax.erkin.geodata.GeoBaseState
import io.github.yulbax.erkin.rulelist.RuleListError
import io.github.yulbax.erkin.rulelist.RuleListFailure
import io.github.yulbax.erkin.rulelist.RuleListState
import io.github.yulbax.erkin.ui.components.AllAppsIcon
import io.github.yulbax.erkin.ui.components.AppIcon
import io.github.yulbax.erkin.ui.components.ConnectionTypeIcon
import io.github.yulbax.erkin.ui.components.GroupCard
import io.github.yulbax.erkin.ui.components.formatBytes
import io.github.yulbax.erkin.ui.components.label
import io.github.yulbax.erkin.ui.components.transparentFieldColors
import io.github.yulbax.erkin.ui.res.*
import io.github.yulbax.erkin.ui.screens.apps.ServerChoiceText
import io.github.yulbax.erkin.ui.screens.apps.menuServer
import io.github.yulbax.erkin.ui.viewmodel.RuleAppChoice
import io.github.yulbax.erkin.ui.viewmodel.AppSearch
import io.github.yulbax.erkin.ui.viewmodel.GeoChoices
import io.github.yulbax.erkin.ui.viewmodel.PresetChoices
import io.github.yulbax.erkin.ui.viewmodel.ServerChoices
import io.github.yulbax.erkin.vpn.core.RoutingRule
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleTarget
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import org.jetbrains.compose.resources.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.yulbax.erkin.data.server.ServerFolder
import io.github.yulbax.erkin.ui.screens.erkin.ServerSheetMode
import io.github.yulbax.erkin.ui.screens.erkin.ServerSheet

private val TARGET_ORDER = listOf(RuleTarget.BLOCK, RuleTarget.DIRECT, RuleTarget.BYEDPI, RuleTarget.VPN)
private val GROUP_HEIGHT = 48.dp
private val ICON_BUTTON_WIDTH = 44.dp

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun RuleTargetGroup(
    selected: RuleTarget?,
    onSelect: (RuleTarget) -> Unit,
    modifier: Modifier = Modifier,
    showLabel: Boolean = false,
    colors: ToggleButtonColors = ToggleButtonDefaults.toggleButtonColors()
) {
    Row(
        modifier = modifier.height(GROUP_HEIGHT),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        TARGET_ORDER.forEachIndexed { index, target ->
            val isSelected = target == selected
            ToggleButton(
                checked = isSelected,
                onCheckedChange = { if (it) onSelect(target) },
                shapes = connectedShapes(index, TARGET_ORDER.size),
                colors = colors,
                contentPadding = PaddingValues(horizontal = 4.dp),
                modifier = if (isSelected || selected == null) Modifier.weight(1f) else Modifier.width(ICON_BUTTON_WIDTH)
            ) {
                RuleTargetIcon(target, Modifier.size(16.dp))
                if (showLabel && isSelected) {
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = target.label(),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RuleMatchGroup(
    options: List<RuleMatch>,
    selected: RuleMatch,
    onSelect: (RuleMatch) -> Unit,
    colors: ToggleButtonColors,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.height(GROUP_HEIGHT),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        options.forEachIndexed { index, match ->
            ToggleButton(
                checked = match == selected,
                onCheckedChange = { if (it) onSelect(match) },
                shapes = connectedShapes(index, options.size),
                colors = colors,
                contentPadding = PaddingValues(horizontal = 4.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = match.shortLabel(),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
internal fun RuleDialog(
    initial: RoutingRule?,
    ruleSets: Map<String, RuleListState>,
    catalogSets: List<CatalogRuleSet>,
    presets: PresetChoices,
    choices: ServerChoices,
    apps: List<RuleAppChoice>,
    appSearch: AppSearch,
    geo: GeoChoices,
    onDismiss: () -> Unit,
    onSave: (RoutingRule) -> Unit,
    onDelete: (() -> Unit)?,
    onOpenRuleSets: () -> Unit,
    isNew: Boolean = initial == null
) {
    val catalog by presets.catalog.collectAsStateWithLifecycle()
    var form by remember { mutableStateOf(initial?.let { RuleForm.of(it, isNew) } ?: RuleForm()) }
    var choosing by remember { mutableStateOf<ConditionEdit?>(null) }
    var expanded by remember { mutableStateOf(isNew) }
    var pickingServer by remember { mutableStateOf(false) }
    var pickingApp by remember { mutableStateOf(false) }
    val target = form.target
    val app = form.app
    val groupColors = ToggleButtonDefaults.toggleButtonColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest
    )

    EditorDialog(
        title = stringResource(if (isNew) Res.string.new_rule else Res.string.edit_rule),
        onDismiss = onDismiss,
        confirm = DialogAction(stringResource(Res.string.save), enabled = form.rule != null) { form.rule?.let(onSave) },
        startActions = { if (onDelete != null) DestructiveButton(onDelete) }
    ) {
        SectionLabel(stringResource(Res.string.rule_type))
        if (form.conditions.isEmpty()) {
            EmptyConditionField { choosing = ConditionEdit(null) }
        } else {
            ConditionItems(
                conditions = form.conditions,
                ruleSets = ruleSets,
                catalog = catalog,
                expanded = expanded,
                onExpand = { expanded = true },
                onEdit = { choosing = ConditionEdit(it) },
                onRemove = { form = form.withConditions(form.conditions - it, catalog) },
                onAdd = { choosing = ConditionEdit(null) }
            )
        }
        SectionLabel(stringResource(Res.string.rule_target))
        RuleTargetGroup(
            selected = target,
            onSelect = { form = form.withTarget(it) },
            showLabel = true,
            colors = groupColors,
            modifier = Modifier.fillMaxWidth()
        )
        if (target == null) {
            Text(
                text = stringResource(Res.string.rule_target_differs),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 8.dp)
            )
        }
        if (target == RuleTarget.VPN) {
            choices.menuServer(target.channel, form.serverId)?.let { server ->
                Surface(
                    onClick = { pickingServer = true },
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ServerChoiceText(server, Modifier.weight(1f))
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = stringResource(Res.string.apps_choose_server_cd),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
        SectionLabel(stringResource(Res.string.rule_app))
        val chosen = app?.let { id -> apps.firstOrNull { it.packageName == id } }
        Surface(
            onClick = {
                appSearch.search("")
                pickingApp = true
            },
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val name = app?.let { chosen?.name ?: executableName(it) } ?: stringResource(Res.string.rule_app_all)
                if (app == null) {
                    AllAppsIcon(32.dp, Modifier.padding(end = 12.dp))
                } else {
                    AppIcon(app, chosen?.path, name, 32.dp, Modifier.padding(end = 12.dp))
                }
                Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = stringResource(Res.string.rule_app),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }

    choosing?.let { edit ->
        ConditionSheet(
            present = form.conditions,
            editing = edit.condition,
            geo = geo,
            presets = presets,
            ruleSets = ruleSets,
            catalogSets = catalogSets,
            onOpenRuleSets = onOpenRuleSets,
            onChange = {
                form = form.withConditions(it, catalog)
                expanded = true
            },
            onDismiss = { choosing = null }
        )
    }

    if (pickingApp) {
        RuleAppPickerSheet(apps = apps, appSearch = appSearch, current = app, onPick = { form = form.copy(app = it) }, onDismiss = { pickingApp = false })
    }

    if (pickingServer && target != null) {
        ServerSheet(
            folder = ServerFolder.Root,
            choices = choices,
            mode = ServerSheetMode.Pick(choices.current(target.channel, form.serverId), onPick = { form = form.copy(serverId = it) }),
            onDismiss = { pickingServer = false },
            subtitle = form.rule?.title(ruleSets, catalog) ?: stringResource(if (isNew) Res.string.new_rule else Res.string.edit_rule)
        )
    }
}

private val VALUE_LINES = 3..6
private const val COLLAPSED_CONDITIONS = 4

private class ConditionEdit(val condition: RuleCondition?)

@Composable
private fun EmptyConditionField(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.FilterAlt, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(Res.string.rule_condition_choose), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = stringResource(Res.string.rule_condition_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun ConditionItems(
    conditions: List<RuleCondition>,
    ruleSets: Map<String, RuleListState>,
    catalog: Catalog,
    expanded: Boolean,
    onExpand: () -> Unit,
    onEdit: (RuleCondition) -> Unit,
    onRemove: (RuleCondition) -> Unit,
    onAdd: () -> Unit
) {
    val shown = if (expanded || conditions.size <= COLLAPSED_CONDITIONS + 1) conditions else conditions.take(COLLAPSED_CONDITIONS)
    GroupCard(
        itemColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        items = buildList<@Composable () -> Unit> {
            shown.forEach { condition ->
                add { ConditionItem(condition, ruleSets, catalog, onEdit = { onEdit(condition) }, onRemove = { onRemove(condition) }) }
            }
            if (shown.size < conditions.size) {
                add { ActionRow(Icons.Default.KeyboardArrowDown, stringResource(Res.string.rule_conditions_more, conditions.size - shown.size), onExpand) }
            }
            add { ActionRow(Icons.Default.Add, stringResource(Res.string.rule_condition_add), onAdd) }
        }
    )
}

@Composable
private fun ConditionItem(condition: RuleCondition, ruleSets: Map<String, RuleListState>, catalog: Catalog, onEdit: () -> Unit, onRemove: () -> Unit) {
    val focus = rememberNestedFocus()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(focus.ownerModifier)
            .clickable(onClick = onEdit)
            .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(condition.name(ruleSets, catalog), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = condition.description(ruleSets, catalog),
                style = MaterialTheme.typography.bodySmall,
                color = if (condition.isBroken(ruleSets, catalog)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onRemove, modifier = focus.insideModifier) {
            Icon(Icons.Default.Close, contentDescription = stringResource(Res.string.delete), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun RuleCondition.name(ruleSets: Map<String, RuleListState>, catalog: Catalog): String = when (match.ui.input) {
    RuleInput.Text -> match.display(value)
    RuleInput.RuleSet ->
        if (match == RuleMatch.CATALOG) catalog.ruleSet(value)?.name ?: value else ruleSetName(value, ruleSets[value])
    RuleInput.Country -> countryName(value)
    RuleInput.Geo -> value
}

@Composable
internal fun RuleCondition.description(ruleSets: Map<String, RuleListState>, catalog: Catalog): String =
    listState(ruleSets)?.takeIf { it.failed }?.text() ?: RuleOrigin.of(match, value, catalog).text()

@Composable
internal fun RoutingRule.title(ruleSets: Map<String, RuleListState>, catalog: Catalog): String = ruleTitle(conditions.map { it.name(ruleSets, catalog) })

@Composable
internal fun ManualCondition(
    initial: RuleCondition?,
    ruleSets: Map<String, RuleListState>,
    catalogSets: List<CatalogRuleSet>,
    onOpenRuleSets: () -> Unit,
    onDone: (List<RuleCondition>) -> Unit
) {
    var match by remember { mutableStateOf(initial?.match ?: RuleMatch.DOMAIN_SUFFIX) }
    var text by remember { mutableStateOf(initial?.let { it.match.display(it.value) }.orEmpty()) }
    val typed = remember(match, text) { ConditionInput.of(match, text) }
    val ready = typed.conditions.isNotEmpty() && typed.invalid.isEmpty()
    val groupColors = ToggleButtonDefaults.toggleButtonColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest
    )
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        RuleMatchGroup(
            options = MANUAL_MATCHES,
            selected = if (match == RuleMatch.CATALOG) RuleMatch.RULE_SET else match,
            onSelect = {
                if (!(it == RuleMatch.RULE_SET && match == RuleMatch.CATALOG)) {
                    if (it.ui.input != match.ui.input) text = ""
                    match = it
                }
            },
            colors = groupColors,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = match.label(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, top = 6.dp, bottom = 12.dp)
        )
        if (match.ui.input == RuleInput.RuleSet) {
            RuleSetChoice(
                ruleSets = ruleSets,
                catalogSets = catalogSets,
                selectedMatch = match,
                selected = text,
                onSelect = { chosenMatch, value ->
                    match = chosenMatch
                    text = value
                },
                onOpenRuleSets = onOpenRuleSets
            )
        } else {
            GroupCard(
                itemColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                items = listOf {
                    TextField(
                        value = text,
                        onValueChange = { text = it },
                        label = { Text(stringResource(Res.string.rule_values)) },
                        placeholder = { Text(match.example()) },
                        minLines = VALUE_LINES.first,
                        maxLines = VALUE_LINES.last,
                        isError = typed.invalid.isNotEmpty(),
                        colors = transparentFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            )
            val hint = when {
                typed.invalid.isNotEmpty() -> stringResource(Res.string.rule_values_invalid, typed.invalid.joinToString(", "))
                else -> typed.conditions.singleOrNull()?.value?.takeIf { it != text.trim() }?.let { stringResource(Res.string.rule_saved_as, it) }
            }
            if (hint != null) {
                Text(
                    text = hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (typed.invalid.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, top = 6.dp)
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.End) {
            Button(onClick = { onDone(typed.conditions) }, enabled = ready) { Text(stringResource(Res.string.done)) }
        }
    }
}

private class RuleSetOption(val match: RuleMatch, val value: String, val name: String, val state: RuleListState?, val detail: String?)

@Composable
private fun RuleSetChoice(
    ruleSets: Map<String, RuleListState>,
    catalogSets: List<CatalogRuleSet>,
    selectedMatch: RuleMatch,
    selected: String,
    onSelect: (RuleMatch, String) -> Unit,
    onOpenRuleSets: () -> Unit
) {
    if (ruleSets.isEmpty() && catalogSets.isEmpty()) {
        Text(
            text = stringResource(Res.string.rule_sets_none),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp)
        )
        TextButton(onClick = onOpenRuleSets) { Text(stringResource(Res.string.rule_sets_open)) }
        return
    }
    val options = (
        ruleSets.map { (url, state) -> RuleSetOption(RuleMatch.RULE_SET, url, ruleSetName(url, state), state, null) } +
            catalogSets.map { set -> RuleSetOption(RuleMatch.CATALOG, set.id, set.name, null, set.author) }
        ).sortedBy { it.name.lowercase() }
    GroupCard(
        itemColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        items = options.map<RuleSetOption, @Composable () -> Unit> { option ->
            {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(option.match, option.value) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = option.match == selectedMatch && option.value == selected, onClick = null)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(option.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = option.state?.text() ?: option.detail.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = option.state?.textColor() ?: MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    )
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 8.dp)
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun connectedShapes(index: Int, count: Int): ToggleButtonShapes = when (index) {
    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
    count - 1 -> ButtonGroupDefaults.connectedTrailingButtonShapes()
    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
}

@Composable
internal fun RuleTargetIcon(target: RuleTarget, modifier: Modifier = Modifier) {
    ConnectionTypeIcon(target.channel, modifier)
}

@Composable
internal fun RuleListState.text(): String {
    val error = error
    val installed = installed
    return when {
        downloading -> stringResource(Res.string.rule_list_downloading)
        error != null && installed != null -> stringResource(Res.string.rule_list_stale, error.text(), installed.updatedAt.date())
        error != null -> error.text()
        installed != null -> entriesText(entries, installed.updatedAt.date())
        else -> stringResource(Res.string.rule_list_missing)
    }
}

@Composable
internal fun entriesText(entries: Long, date: String): String =
    stringResource(Res.string.rule_list_entries, NumberFormat.getIntegerInstance().format(entries), date)

@Composable
internal fun RuleListState.textColor(): Color =
    if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant

@Composable
internal fun CatalogSetState?.text(): String = when {
    this == null -> stringResource(Res.string.rule_list_missing)
    downloading -> stringResource(Res.string.rule_list_downloading)
    ready -> {
        val date = updatedAt?.date().orEmpty()
        entries?.let { entriesText(it, date) } ?: date
    }
    else -> stringResource(Res.string.rule_list_missing)
}

@Composable
internal fun GeoBaseState.text(): String {
    val error = error
    val updatedAt = updatedAt
    return when {
        downloading -> stringResource(Res.string.rule_list_downloading)
        error != null -> error.text()
        updatedAt != null -> stringResource(Res.string.geo_base_info, formatBytes(bytes), updatedAt.date())
        else -> stringResource(Res.string.rule_list_missing)
    }
}

@Composable
internal fun GeoBaseState.textColor(): Color =
    if (!downloading && error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant

@Composable
internal fun RuleListError.text(): String = when (failure) {
    RuleListFailure.DOWNLOAD -> stringResource(Res.string.rule_list_failed_download, detail.orEmpty())
    RuleListFailure.NOT_A_LIST -> stringResource(Res.string.rule_list_failed_not_a_list)
    RuleListFailure.EMPTY -> stringResource(Res.string.rule_list_failed_empty)
    RuleListFailure.CORRUPT -> stringResource(Res.string.rule_list_failed_corrupt)
    RuleListFailure.WRONG_KIND -> stringResource(Res.string.rule_list_failed_wrong_kind)
    RuleListFailure.TOO_LARGE -> stringResource(Res.string.rule_list_failed_too_large)
    RuleListFailure.SAVE -> stringResource(Res.string.rule_list_failed_save, detail.orEmpty())
}

internal fun Long.date(): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(this))

@Composable
internal fun RuleMatch.label(): String = stringResource(ui.label)

@Composable
private fun RuleMatch.shortLabel(): String = stringResource(ui.shortLabel)

@Composable
private fun RuleMatch.example(): String = stringResource(ui.example)

@Composable
private fun RuleTarget.label(): String = channel.label()

