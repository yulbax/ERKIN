package io.github.yulbax.erkin.ui.screens.rules

import io.github.yulbax.erkin.ui.components.SelectionBar
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Button
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import io.github.yulbax.erkin.ui.viewmodel.replacing
import io.github.yulbax.erkin.ui.viewmodel.toggling
import io.github.yulbax.erkin.vpn.core.RuleCondition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.yulbax.erkin.catalog.CatalogRuleSet
import io.github.yulbax.erkin.catalog.CatalogSource
import io.github.yulbax.erkin.geodata.GeoAttribute
import io.github.yulbax.erkin.geodata.GeoBase
import io.github.yulbax.erkin.geodata.GeoBaseState
import io.github.yulbax.erkin.geodata.GeoCode
import io.github.yulbax.erkin.geodata.GeoRuleType
import io.github.yulbax.erkin.rulelist.RuleListState
import io.github.yulbax.erkin.ui.components.ChoiceRow
import io.github.yulbax.erkin.ui.components.CountryFlag
import io.github.yulbax.erkin.ui.components.PickerList
import io.github.yulbax.erkin.ui.components.PickerSheet
import io.github.yulbax.erkin.ui.res.*
import io.github.yulbax.erkin.ui.viewmodel.ConditionChoices
import io.github.yulbax.erkin.ui.viewmodel.ConditionKind
import io.github.yulbax.erkin.ui.viewmodel.ConditionPage
import io.github.yulbax.erkin.ui.viewmodel.ConditionRow
import io.github.yulbax.erkin.ui.viewmodel.Country
import io.github.yulbax.erkin.ui.viewmodel.GeoChoices
import io.github.yulbax.erkin.ui.viewmodel.PresetChoices
import io.github.yulbax.erkin.ui.viewmodel.PresetFetch
import io.github.yulbax.erkin.ui.viewmodel.PresetsState
import io.github.yulbax.erkin.ui.viewmodel.RuleOrigin
import io.github.yulbax.erkin.vpn.core.RuleValues
import java.text.NumberFormat
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private val ROW_PADDING = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
private val ROW_HEIGHT = 60.dp
private val LEADING_WIDTH = 32.dp
private val BAR_ROOM = 88.dp
private const val BAR_ROOM_KEY = "bar-room"

private class PageHeader(val title: String, val subtitle: String, val search: StringResource)

@Composable
internal fun ConditionSheet(
    present: List<RuleCondition>,
    editing: RuleCondition?,
    geo: GeoChoices,
    presets: PresetChoices,
    ruleSets: Map<String, RuleListState>,
    catalogSets: List<CatalogRuleSet>,
    onOpenRuleSets: () -> Unit,
    onChange: (List<RuleCondition>) -> Unit,
    onDismiss: () -> Unit
) {
    val inventory by geo.inventory.collectAsStateWithLifecycle()
    val states by geo.states.collectAsStateWithLifecycle()
    val catalog by presets.catalog.collectAsStateWithLifecycle()
    val presetLoad by presets.load.collectAsStateWithLifecycle()
    val downloads by presets.downloads.collectAsStateWithLifecycle()
    LaunchedEffect(presets) { presets.ensure() }
    var selected by remember { mutableStateOf<List<RuleCondition>?>(null) }
    val chosen = selected ?: editing?.let(::listOf) ?: present
    val countries = remember { RuleValues.Country.CODES.map { Country(it, countryName(it)) }.sortedBy { it.name } }
    val choices = remember(chosen, catalog, presetLoad, inventory, downloads) { ConditionChoices(chosen.toSet(), catalog, presetLoad, inventory, countries, downloads) }
    val manual = editing?.takeIf { ConditionPage.of(it, catalog) == ConditionPage.Manual }
    var page by remember { mutableStateOf<ConditionPage>(if (manual != null) ConditionPage.Manual else ConditionPage.Kinds) }
    var query by remember { mutableStateOf("") }
    fun open(next: ConditionPage) {
        page = next
        query = ""
    }
    val shown = page
    val header = pageHeader(shown, choices, states[GeoBase.SITE] ?: GeoBaseState())

    PickerSheet(
        title = header.title,
        subtitle = header.subtitle,
        searchPlaceholder = stringResource(header.search),
        query = query,
        onQueryChange = { query = it },
        onDismiss = onDismiss,
        page = shown,
        pageKey = { it },
        onBack = shown.parent?.let { parent -> { open(parent) } },
        searchable = shown.searchable
    ) { visible, close ->
        val finish = { changed: List<RuleCondition> ->
            presets.fetchAdded(present, changed)
            onChange(changed)
            close {}
        }
        val toggle = { condition: RuleCondition, current: List<RuleCondition> ->
            selected = current.toggling(condition).ifEmpty { null }
        }
        if (visible == ConditionPage.Manual) {
            ManualCondition(
                initial = manual,
                ruleSets = ruleSets,
                catalogSets = catalogSets,
                onOpenRuleSets = { close(onOpenRuleSets) },
                onDone = { typed ->
                    val current = selected
                    if (current == null) {
                        finish(present.replacing(editing, typed))
                    } else {
                        selected = current.replacing(null, typed)
                        open(ConditionPage.Kinds)
                    }
                }
            )
            return@PickerSheet
        }
        val rows = remember(choices, visible, query) { choices.rows(visible, query) }
        val selecting = selected != null
        Box(Modifier.fillMaxWidth()) {
            PickerList {
                items(rows, key = { it.key }) { row ->
                    ConditionRowView(
                        row = row,
                        states = states,
                        selecting = selecting,
                        onOpen = ::open,
                        onPick = { condition -> selected?.let { toggle(condition, it) } ?: finish(present.replacing(editing, listOf(condition))) },
                        onSelect = if (editing != null) null else ({ condition ->
                            selected?.let { toggle(condition, it) } ?: run { selected = present.replacing(null, listOf(condition)) }
                        }),
                        onRetry = presets::retry,
                        onDownload = { base -> geo.download(base) }
                    )
                }
                if (selecting) item(key = BAR_ROOM_KEY) { Spacer(Modifier.height(BAR_ROOM)) }
            }
            SelectionBar(visible = selecting, count = chosen.size, onClear = { selected = null }, onSelectAll = null, onDelete = null) {
                Button(onClick = { finish(chosen) }, modifier = Modifier.padding(horizontal = 4.dp)) { Text(stringResource(Res.string.done)) }
            }
        }
    }
}

@Composable
private fun pageHeader(page: ConditionPage, choices: ConditionChoices, siteState: GeoBaseState): PageHeader = when (page) {
    ConditionPage.Kinds -> PageHeader(stringResource(Res.string.rule_type), stringResource(Res.string.rule_condition_subtitle), Res.string.rule_condition_search)
    ConditionPage.Presets -> PageHeader(stringResource(Res.string.rule_presets), stringResource(Res.string.rule_presets_hint), Res.string.rule_search_presets)
    ConditionPage.Sites -> PageHeader(
        stringResource(Res.string.rule_type_geosite_short),
        choices.sites?.let { sites -> siteState.updatedAt?.let { stringResource(Res.string.geo_sites_info, count(sites.size), it.date()) } }
            ?: stringResource(GeoBase.SITE.label),
        Res.string.geo_search_site
    )
    is ConditionPage.Attributes -> PageHeader(page.code.name, stringResource(Res.string.geo_attributes), Res.string.geo_search_site)
    ConditionPage.Countries -> PageHeader(
        stringResource(Res.string.rule_type_geoip_short),
        stringResource(Res.string.geo_countries_info, count(choices.countries.size)),
        Res.string.geo_search_ip
    )
    ConditionPage.Networks -> PageHeader(stringResource(Res.string.geo_networks), stringResource(Res.string.geo_networks_hint), Res.string.geo_search_network)
    ConditionPage.Manual -> PageHeader(stringResource(Res.string.rule_manual), stringResource(Res.string.rule_manual_subtitle), Res.string.geo_search_network)
}

@Composable
private fun ConditionRowView(
    row: ConditionRow,
    states: Map<GeoBase, GeoBaseState>,
    selecting: Boolean,
    onOpen: (ConditionPage) -> Unit,
    onPick: (RuleCondition) -> Unit,
    onSelect: ((RuleCondition) -> Unit)?,
    onRetry: () -> Unit,
    onDownload: (GeoBase) -> Unit
) {
    val pressOf = { condition: RuleCondition -> ConditionPress(selecting, { onPick(condition) }, onSelect?.let { { it(condition) } }) }
    when (row) {
        is ConditionRow.Presets -> PresetsKindRow(row.state, onRetry) { onOpen(ConditionPage.Presets) }
        is ConditionRow.Kind -> KindRow(row.kind) { onOpen(row.kind.page) }
        is ConditionRow.Group -> Text(
            text = row.group.title(),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp)
        )
        is ConditionRow.Preset -> PresetRow(row, pressOf(row.condition))
        is ConditionRow.CountryCode -> CountryRow(row, pressOf(row.condition))
        is ConditionRow.Network -> NetworkRow(row, pressOf(row.condition))
        is ConditionRow.Site -> {
            val whole = pressOf(row.condition)
            if (row.code.attributes.isEmpty()) SiteRow(row, whole)
            else SiteRow(row, ConditionPress(selecting = false, { onOpen(ConditionPage.Attributes(row.code)) }, whole.onLongClick))
        }
        is ConditionRow.Attribute -> AttributeRow(row, pressOf(row.condition))
        is ConditionRow.MissingBase -> MissingBaseRow(row.base, states[row.base] ?: GeoBaseState()) { onDownload(row.base) }
    }
}

private class ConditionPress(val selecting: Boolean, val onClick: () -> Unit, val onLongClick: (() -> Unit)?)

@Composable
private fun ConditionChoice(
    title: String,
    checked: Boolean,
    press: ConditionPress,
    subtitle: String?,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    ChoiceRow(
        title = title,
        checked = checked,
        onClick = press.onClick,
        subtitle = subtitle,
        padding = ROW_PADDING,
        minHeight = ROW_HEIGHT,
        leading = leading,
        trailing = if (press.selecting) ({ Checkbox(checked = checked, onCheckedChange = null) }) else trailing,
        onLongClick = press.onLongClick
    )
}

@Composable
private fun PresetsKindRow(state: PresetsState, onRetry: () -> Unit, onOpen: () -> Unit) {
    ChoiceRow(
        title = stringResource(Res.string.rule_presets),
        checked = false,
        onClick = if (state == PresetsState.FAILED) onRetry else onOpen,
        subtitle = stringResource(
            when (state) {
                PresetsState.AVAILABLE -> Res.string.rule_presets_hint
                PresetsState.LOADING -> Res.string.rule_presets_loading
                PresetsState.FAILED -> Res.string.rule_presets_failed
                PresetsState.NONE -> Res.string.rule_presets_none
            }
        ),
        padding = ROW_PADDING,
        minHeight = ROW_HEIGHT,
        leading = { LeadingSlot { Icon(Icons.Default.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary) } },
        trailing = when (state) {
            PresetsState.AVAILABLE -> ({ NextIcon() })
            PresetsState.LOADING -> ({ CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) })
            PresetsState.FAILED -> ({ Icon(Icons.Default.Refresh, null, tint = MaterialTheme.colorScheme.primary) })
            PresetsState.NONE -> null
        },
        enabled = state == PresetsState.AVAILABLE || state == PresetsState.FAILED
    )
}

@Composable
private fun KindRow(kind: ConditionKind, onClick: () -> Unit) {
    val (icon, hint) = when (kind) {
        ConditionKind.SITES -> Icons.Default.Language to Res.string.rule_geosite_hint
        ConditionKind.COUNTRIES -> Icons.Default.Lan to Res.string.rule_geoip_hint
        ConditionKind.NETWORKS -> Icons.Default.Hub to Res.string.geo_networks_hint
        ConditionKind.MANUAL -> Icons.Default.Edit to Res.string.rule_manual_hint
    }
    ChoiceRow(
        title = stringResource(kind.title),
        checked = false,
        onClick = onClick,
        subtitle = stringResource(hint),
        padding = ROW_PADDING,
        minHeight = ROW_HEIGHT,
        leading = { LeadingSlot { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) } },
        trailing = { NextIcon() }
    )
}

@Composable
private fun PresetRow(row: ConditionRow.Preset, press: ConditionPress) {
    val list = stringResource(Res.string.rule_preset_list)
    val parts = when (row.fetch) {
        PresetFetch.NONE -> presetParts(row.set)
        PresetFetch.ON_PICK -> "$list · ${stringResource(Res.string.rule_preset_on_pick)}"
        PresetFetch.DOWNLOADING, PresetFetch.READY -> "$list · ${row.download.text()}"
    }
    ConditionChoice(
        title = row.set.name,
        checked = row.checked,
        press = press,
        subtitle = if (row.found) "${stringResource(Res.string.rule_preset)} · $parts" else parts,
        leading = {
            LeadingSlot {
                if (row.found) Icon(Icons.Default.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary) else RuleTargetIcon(row.set.target)
            }
        },
        trailing = when (row.fetch) {
            PresetFetch.NONE, PresetFetch.READY -> null
            PresetFetch.DOWNLOADING -> ({ CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) })
            PresetFetch.ON_PICK -> ({ Icon(Icons.Default.Download, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) })
        }
    )
}

@Composable
private fun CountryRow(row: ConditionRow.CountryCode, press: ConditionPress) {
    val code = row.country.code
    ConditionChoice(
        title = row.country.name,
        checked = row.checked,
        press = press,
        subtitle = if (row.found) "${stringResource(Res.string.rule_type_country_short)} · $code" else code,
        leading = { LeadingSlot { CountryFlag(code, 20.sp) } }
    )
}

@Composable
private fun NetworkRow(row: ConditionRow.Network, press: ConditionPress) {
    ConditionChoice(
        title = row.code,
        checked = row.checked,
        press = press,
        subtitle = if (row.found) "${stringResource(Res.string.rule_type_geoip_short)} · ${stringResource(Res.string.geo_network)}" else null,
        leading = if (row.found) ({ LeadingSlot { Icon(Icons.Default.Lan, null, tint = MaterialTheme.colorScheme.primary) } }) else null
    )
}

@Composable
private fun SiteRow(row: ConditionRow.Site, press: ConditionPress) {
    val attributes = row.code.attributes.takeIf { it.isNotEmpty() }?.joinToString("  ") { "${GeoCode.ATTRIBUTE}$it" }
    ConditionChoice(
        title = row.code.name,
        checked = row.checked,
        press = press,
        subtitle = if (row.found) listOfNotNull(stringResource(Res.string.rule_type_geosite_short), attributes).joinToString(" · ") else attributes,
        leading = if (row.found) ({ LeadingSlot { Icon(Icons.Default.Language, null, tint = MaterialTheme.colorScheme.primary) } }) else null,
        trailing = if (row.code.attributes.isEmpty()) null else ({ NextIcon() })
    )
}

@Composable
private fun AttributeRow(row: ConditionRow.Attribute, press: ConditionPress) {
    val attribute = row.attribute
    ConditionChoice(
        title = attribute?.let { "${GeoCode.ATTRIBUTE}$it" } ?: stringResource(Res.string.geo_attribute_all),
        checked = row.checked,
        press = press,
        subtitle = if (attribute == null) row.code.name else GeoAttribute.fromWire(attribute)?.let { stringResource(it.meaning) }
    )
}

@Composable
private fun MissingBaseRow(base: GeoBase, state: GeoBaseState, onDownload: () -> Unit) {
    ChoiceRow(
        title = stringResource(base.label),
        checked = false,
        onClick = { if (!state.downloading) onDownload() },
        subtitle = state.text(),
        padding = ROW_PADDING,
        minHeight = ROW_HEIGHT,
        trailing = if (state.downloading) null else ({ TextButton(onClick = onDownload) { Text(stringResource(Res.string.rule_set_download)) } })
    )
}

internal val ConditionKind.title: StringResource
    get() = when (this) {
        ConditionKind.SITES -> Res.string.rule_type_geosite_short
        ConditionKind.COUNTRIES -> Res.string.rule_type_geoip_short
        ConditionKind.NETWORKS -> Res.string.geo_networks
        ConditionKind.MANUAL -> Res.string.rule_manual
    }

@Composable
internal fun RuleOrigin.text(): String = when (this) {
    is RuleOrigin.Preset -> group.title()
    is RuleOrigin.Kind -> stringResource(kind.title)
    is RuleOrigin.Typed -> match.label()
    RuleOrigin.OwnList -> stringResource(Res.string.rule_set_own_link)
    RuleOrigin.MissingPreset -> stringResource(Res.string.rule_catalog_missing)
}

@Composable
private fun LeadingSlot(content: @Composable () -> Unit) {
    Box(Modifier.padding(end = 12.dp).width(LEADING_WIDTH), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun NextIcon() {
    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun geoTypeName(type: GeoRuleType): String = when (type) {
    GeoRuleType.GEOSITE -> stringResource(Res.string.rule_type_geosite_short)
    GeoRuleType.GEOIP -> stringResource(Res.string.rule_type_geoip_short)
    GeoRuleType.SRC_GEOIP, GeoRuleType.IP_ASN, GeoRuleType.SRC_IP_ASN -> type.mihomo
}

@Composable
internal fun presetParts(set: CatalogRuleSet): String =
    set.sources.filterIsInstance<CatalogSource.Geo>().map { "${geoTypeName(it.type)} ${it.code}" }.joinToString(", ")

private val GeoAttribute.meaning: StringResource
    get() = when (this) {
        GeoAttribute.ADS -> Res.string.geo_attribute_ads
        GeoAttribute.TELEMETRY -> Res.string.geo_attribute_telemetry
        GeoAttribute.CHINA -> Res.string.geo_attribute_cn
        GeoAttribute.OUTSIDE_CHINA -> Res.string.geo_attribute_not_cn
    }

private fun count(value: Int): String = NumberFormat.getIntegerInstance().format(value)
