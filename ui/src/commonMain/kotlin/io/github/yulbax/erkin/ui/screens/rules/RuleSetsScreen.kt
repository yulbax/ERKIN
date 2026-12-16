package io.github.yulbax.erkin.ui.screens.rules

import io.github.yulbax.erkin.ui.components.EditorDialog
import io.github.yulbax.erkin.ui.components.DialogAction
import io.github.yulbax.erkin.ui.components.DestructiveConfirmDialog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import io.github.yulbax.erkin.ui.components.ScrollableLazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.yulbax.erkin.catalog.CatalogSetState
import io.github.yulbax.erkin.catalog.CatalogRuleSet
import io.github.yulbax.erkin.data.rules.RoutingRuleEntity
import io.github.yulbax.erkin.geodata.GeoBase
import io.github.yulbax.erkin.geodata.GeoBaseState
import io.github.yulbax.erkin.rulelist.RuleListError
import io.github.yulbax.erkin.rulelist.RuleListException
import io.github.yulbax.erkin.rulelist.RuleListState
import io.github.yulbax.erkin.ui.components.GroupCard
import io.github.yulbax.erkin.ui.components.RenameDialog
import io.github.yulbax.erkin.ui.components.transparentFieldColors
import io.github.yulbax.erkin.ui.platform.rememberShowMessage
import io.github.yulbax.erkin.ui.res.*
import io.github.yulbax.erkin.ui.viewmodel.RuleSetsViewModel
import io.github.yulbax.erkin.vpn.core.RuleListSource
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleTarget
import io.github.yulbax.erkin.vpn.core.RuleValues
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun RuleSets(viewModel: RuleSetsViewModel = koinViewModel()) {
    val choices by viewModel.serverChoices.collectAsStateWithLifecycle()
    val states by viewModel.states.collectAsStateWithLifecycle()
    val apps by viewModel.apps.collectAsStateWithLifecycle()
    val usage by viewModel.usage.collectAsStateWithLifecycle()
    val geoStates by viewModel.geoStates.collectAsStateWithLifecycle()
    val catalog by viewModel.catalog.collectAsStateWithLifecycle()
    val catalogSets by viewModel.catalogSets.collectAsStateWithLifecycle()
    val catalogStates by viewModel.catalogStates.collectAsStateWithLifecycle()
    val catalogUsage by viewModel.catalogUsage.collectAsStateWithLifecycle()
    val showMessage = rememberShowMessage()
    val uriHandler = LocalUriHandler.current
    var error by remember { mutableStateOf<RuleListError?>(null) }
    var draft by remember { mutableStateOf<RoutingRuleEntity?>(null) }
    var addingLink by remember { mutableStateOf(false) }
    var pickingCountry by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<String?>(null) }
    var deletingSet by remember { mutableStateOf<String?>(null) }

    val report = { failure: Throwable? -> error = (failure as? RuleListException)?.let { RuleListError(it.failure, it.detail) } }
    val download = { source: RuleListSource, target: RuleTarget, name: String? ->
        viewModel.add(source, name) { failure ->
            report(failure)
            if (failure == null) {
                draft = RoutingRuleEntity(type = RuleMatch.RULE_SET.wire, value = source.url, target = target.wire)
            }
        }
    }
    error?.let { current ->
        val message = current.text()
        LaunchedEffect(current) {
            showMessage(message)
            error = null
        }
    }

    val library = (
        states.entries.map { (url, state) ->
            val name = ruleSetName(url, state)
            Pair<String, @Composable () -> Unit>(name) {
                LibraryRow(
                    name = name,
                    subtitle = state.text(),
                    subtitleColor = state.textColor(),
                    downloading = state.downloading,
                    onClick = { renaming = url },
                    onUpdate = { viewModel.update(url, report) },
                    onDelete = { deleting = url }
                )
            }
        } + catalogSets.map { set ->
            val setState = catalogStates[set.id]
            Pair<String, @Composable () -> Unit>(set.name) {
                LibraryRow(
                    name = set.name,
                    subtitle = setState.text(),
                    subtitleColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    downloading = setState?.downloading == true,
                    onClick = { draft = RoutingRuleEntity(type = RuleMatch.CATALOG.wire, value = set.id, target = set.target.wire) },
                    onUpdate = { viewModel.updateCatalogSet(set, report) },
                    onDelete = { deletingSet = set.id }
                )
            }
        }
    ).sortedBy { it.first.lowercase() }

    ScrollableLazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        item(key = MINE_KEY) {
            GroupCard(
                title = stringResource(Res.string.rule_sets_mine),
                items = library.map { it.second } + listOf<@Composable () -> Unit> {
                    ActionRow(Icons.Default.Add, stringResource(Res.string.rule_sets_add_link)) { addingLink = true }
                },
                description = stringResource(Res.string.rule_sets_empty).takeIf { library.isEmpty() }
            )
        }
        items(catalog.groups.filter { catalog.offered(it).isNotEmpty() }, key = { it.id }) { group ->
            GroupCard(
                title = group.title(),
                items = catalog.offered(group).map<CatalogRuleSet, @Composable () -> Unit> { set ->
                    {
                        PresetRow(
                            name = set.name,
                            detail = set.lists.firstOrNull()?.url?.let(::linkHost) ?: set.author,
                            ready = catalogStates[set.id]?.ready == true,
                            downloading = catalogStates[set.id]?.downloading == true,
                            onOpenSource = { set.page?.let { page -> runCatching { uriHandler.openUri(page) } } },
                            onDownload = {
                                viewModel.addCatalogSet(set) { failure ->
                                    report(failure)
                                    if (failure == null) {
                                        draft = RoutingRuleEntity(type = RuleMatch.CATALOG.wire, value = set.id, target = set.target.wire)
                                    }
                                }
                            }
                        )
                    }
                }
            )
        }
        item(key = COUNTRIES_KEY) {
            GroupCard(
                title = stringResource(Res.string.rule_sets_countries),
                description = stringResource(Res.string.rule_sets_countries_description),
                items = listOf {
                    ActionRow(Icons.Default.Public, stringResource(Res.string.rule_sets_pick_country)) { pickingCountry = true }
                }
            )
        }
        if (geoStates.isNotEmpty()) {
            item(key = GEO_KEY) {
                GroupCard(
                    title = stringResource(Res.string.geo_bases),
                    description = stringResource(Res.string.geo_bases_description),
                    items = geoStates.entries.sortedBy { it.key }.map<Map.Entry<GeoBase, GeoBaseState>, @Composable () -> Unit> { (base, state) ->
                        {
                            GeoBaseRow(
                                name = stringResource(base.label),
                                state = state,
                                onUpdate = { viewModel.updateGeo(base, report) }
                            )
                        }
                    }
                )
            }
        }
    }

    if (addingLink) {
        AddLinkDialog(
            normalize = viewModel::normalizeLink,
            onDismiss = { addingLink = false },
            onAdd = { url, name ->
                addingLink = false
                download(RuleListSource(url, null), RuleTarget.DIRECT, name)
            }
        )
    }

    if (pickingCountry) {
        CountryDialog(
            onDismiss = { pickingCountry = false },
            onPick = { code ->
                pickingCountry = false
                draft = RoutingRuleEntity(type = RuleMatch.COUNTRY.wire, value = code, target = RuleTarget.DIRECT.wire)
            }
        )
    }

    renaming?.let { url ->
        RenameDialog(
            current = states[url]?.name.orEmpty(),
            placeholder = ruleSetName(url, states[url]?.copy(name = null)),
            onDismiss = { renaming = null },
            onSave = { name ->
                viewModel.rename(url, name)
                renaming = null
            }
        )
    }

    deleting?.let { url ->
        val using = usage[url].orEmpty()
        DestructiveConfirmDialog(
            onDismiss = { deleting = null },
            onConfirm = {
                viewModel.delete(url, using)
                deleting = null
            },
            title = { Text(stringResource(Res.string.rule_set_delete_title)) },
            text = {
                val message = stringResource(Res.string.rule_set_delete_message, ruleSetName(url, states[url]))
                Text(if (using.isNotEmpty()) message + "\n\n" + stringResource(Res.string.rule_set_delete_rules, using.size) else message)
            }
        )
    }

    deletingSet?.let { id ->
        val using = catalogUsage[id].orEmpty()
        val setName = catalogSets.firstOrNull { it.id == id }?.name ?: id
        DestructiveConfirmDialog(
            onDismiss = { deletingSet = null },
            onConfirm = {
                viewModel.deleteCatalogSet(id, using)
                deletingSet = null
            },
            title = { Text(stringResource(Res.string.rule_set_delete_title)) },
            text = {
                val message = stringResource(Res.string.rule_set_delete_message, setName)
                Text(if (using.isNotEmpty()) message + "\n\n" + stringResource(Res.string.rule_set_delete_rules, using.size) else message)
            }
        )
    }

    draft?.let { rule ->
        RuleDialog(
            initial = rule,
            ruleSets = states,
            catalogSets = catalogSets,
            presets = viewModel.presets,
            choices = choices,
            apps = apps,
            appSearch = viewModel.appSearch,
            geo = viewModel.geo,
            onDismiss = { draft = null },
            onSave = { match, raw, target, serverId, app ->
                viewModel.createRule(match, raw, target, serverId, app)
                draft = null
            },
            onDelete = null,
            onOpenRuleSets = { draft = null },
            isNew = true
        )
    }
}

@Composable
private fun LibraryRow(
    name: String,
    subtitle: String,
    subtitleColor: Color,
    downloading: Boolean,
    onClick: () -> Unit,
    onUpdate: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RowText(name, subtitle, subtitleColor, Modifier.weight(1f))
        if (downloading) {
            Progress()
        } else {
            IconButton(onClick = onUpdate) {
                Icon(Icons.Default.Refresh, contentDescription = stringResource(Res.string.rule_list_update))
            }
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Default.Delete, contentDescription = stringResource(Res.string.delete))
        }
    }
}

@Composable
private fun GeoBaseRow(name: String, state: GeoBaseState, onUpdate: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RowText(name, state.text(), state.textColor(), Modifier.weight(1f))
        if (state.downloading) {
            Progress()
        } else {
            IconButton(onClick = onUpdate) {
                Icon(Icons.Default.Refresh, contentDescription = stringResource(Res.string.rule_list_update))
            }
        }
    }
}

@Composable
private fun PresetRow(name: String, detail: String, ready: Boolean, downloading: Boolean, onOpenSource: () -> Unit, onDownload: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RowText(
            title = name,
            subtitle = if (downloading) stringResource(Res.string.rule_list_downloading) else detail,
            subtitleColor = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = onOpenSource) {
            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = stringResource(Res.string.rule_set_source))
        }
        when {
            downloading -> Progress()
            ready -> Icon(
                Icons.Default.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(12.dp)
            )
            else -> IconButton(onClick = onDownload) {
                Icon(Icons.Default.Download, contentDescription = stringResource(Res.string.rule_set_download))
            }
        }
    }
}

@Composable
private fun CatalogSetState?.text(): String = when {
    this == null -> stringResource(Res.string.rule_list_missing)
    downloading -> stringResource(Res.string.rule_list_downloading)
    ready -> {
        val date = updatedAt?.date().orEmpty()
        entries?.let { entriesText(it, date) } ?: date
    }
    else -> stringResource(Res.string.rule_list_missing)
}

@Composable
private fun ActionRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun RowText(title: String, subtitle: String, subtitleColor: Color, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = subtitleColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Progress() {
    CircularProgressIndicator(modifier = Modifier.padding(14.dp).size(20.dp), strokeWidth = 2.dp)
}

@Composable
private fun AddLinkDialog(normalize: (String) -> String?, onDismiss: () -> Unit, onAdd: (String, String) -> Unit) {
    var link by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    val url = normalize(link)
    EditorDialog(
        title = stringResource(Res.string.rule_sets_add_title),
        onDismiss = onDismiss,
        confirm = DialogAction(stringResource(Res.string.rule_set_download), enabled = url != null) { url?.let { onAdd(it, name) } }
    ) {
        GroupCard(
            itemColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            items = listOf(
                {
                    TextField(
                        value = link,
                        onValueChange = { link = it },
                        label = { Text(stringResource(Res.string.rule_set_link)) },
                        placeholder = { Text(stringResource(Res.string.rule_set_link_example)) },
                        singleLine = true,
                        isError = link.isNotBlank() && url == null,
                        colors = transparentFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                {
                    TextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(stringResource(Res.string.rule_set_name_optional)) },
                        singleLine = true,
                        colors = transparentFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            )
        )
        Text(
            text = stringResource(Res.string.rule_sets_formats),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, top = 8.dp)
        )
    }
}

@Composable
private fun CountryDialog(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var code by remember { mutableStateOf("") }
    val valid = RuleValues.Country.normalize(code)
    EditorDialog(
        title = stringResource(Res.string.rule_sets_pick_country),
        onDismiss = onDismiss,
        confirm = DialogAction(stringResource(Res.string.add), enabled = valid != null) { valid?.let(onPick) }
    ) {
        GroupCard(
            itemColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            items = listOf { CountryPicker(code = code, onSelect = { code = it }, modifier = Modifier.fillMaxWidth()) }
        )
    }
}

private const val MINE_KEY = "mine"
private const val COUNTRIES_KEY = "countries"
private const val GEO_KEY = "geo"
