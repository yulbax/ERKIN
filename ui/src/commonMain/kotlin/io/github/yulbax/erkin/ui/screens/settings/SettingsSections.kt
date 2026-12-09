package io.github.yulbax.erkin.ui.screens.settings

import io.github.yulbax.erkin.ui.components.EditorDialog
import io.github.yulbax.erkin.ui.components.DialogAction
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.yulbax.erkin.ui.res.*
import io.github.yulbax.erkin.ui.res.local_network_denied
import io.github.yulbax.erkin.data.AppConfigBackup
import io.github.yulbax.erkin.data.BackupSelection
import io.github.yulbax.erkin.ui.components.ClickableRow
import io.github.yulbax.erkin.ui.components.CommittedTextField
import io.github.yulbax.erkin.ui.components.DropdownSetting
import io.github.yulbax.erkin.ui.components.GroupCard
import io.github.yulbax.erkin.ui.components.SwitchRow
import io.github.yulbax.erkin.ui.viewmodel.SettingsUiState
import io.github.yulbax.erkin.ui.viewmodel.SettingsViewModel
import io.github.yulbax.erkin.ui.viewmodel.UpdateCheckResult
import io.github.yulbax.erkin.ui.viewmodel.UpdateViewModel
import io.github.yulbax.erkin.ui.platform.rememberFilePicker
import io.github.yulbax.erkin.ui.platform.rememberLocalNetworkRequest
import io.github.yulbax.erkin.ui.platform.rememberSharer
import io.github.yulbax.erkin.ui.platform.rememberShowMessage
import io.github.yulbax.erkin.ui.platform.rememberSystemVpnSettings
import kotlinx.coroutines.launch
import io.github.yulbax.erkin.vpn.ServerProbePolicy
import io.github.yulbax.erkin.vpn.core.ByeDpiDns
import io.github.yulbax.erkin.vpn.core.Ipv6Mode
import io.github.yulbax.erkin.vpn.core.RemoteDns
import io.github.yulbax.erkin.vpn.core.ServiceDns
import io.github.yulbax.erkin.data.profile.ServerSort
import org.jetbrains.compose.resources.StringResource
import io.github.yulbax.erkin.vpn.core.TlsFingerprint
import io.github.yulbax.erkin.data.HomeCardPosition
import io.github.yulbax.erkin.data.Palette
import io.github.yulbax.erkin.data.ThemeMode
import io.github.yulbax.erkin.vpn.core.BalancerMode

@Composable
internal fun InterfaceSection(ui: SettingsUiState, viewModel: SettingsViewModel) {
    val themes = ThemeMode.entries.associateWith { stringResource(it.label) }
    val palettes = Palette.entries.associateWith { it.label() }
    val positions = HomeCardPosition.entries.associateWith { stringResource(it.label) }
    val sorts = ServerSort.entries.associateWith { stringResource(it.label) }
    GroupCard(
        title = stringResource(Res.string.interface_section),
        items = listOf(
            {
                DropdownSetting(
                    label = stringResource(Res.string.theme_mode),
                    options = ThemeMode.entries,
                    selected = ui.themeMode,
                    optionLabel = themes::getValue,
                    onSelect = viewModel::setThemeMode
                )
            },
            {
                DropdownSetting(
                    label = stringResource(Res.string.palette),
                    options = Palette.entries,
                    selected = ui.palette,
                    optionLabel = palettes::getValue,
                    onSelect = viewModel::setPalette
                )
            },
            {
                DropdownSetting(
                    label = stringResource(Res.string.home_card_position),
                    options = HomeCardPosition.entries,
                    selected = ui.homeCardPosition,
                    optionLabel = positions::getValue,
                    onSelect = viewModel::setHomeCardPosition
                )
            },
            {
                DropdownSetting(
                    label = stringResource(Res.string.server_sort),
                    options = ServerSort.entries,
                    selected = ui.serverSort,
                    optionLabel = sorts::getValue,
                    onSelect = viewModel::setServerSort
                )
            }
        )
    )
}

private val ThemeMode.label: StringResource
    get() = when (this) {
        ThemeMode.SYSTEM -> Res.string.theme_system
        ThemeMode.LIGHT -> Res.string.theme_light
        ThemeMode.DARK -> Res.string.theme_dark
    }

@Composable
private fun Palette.label(): String = when (this) {
    Palette.SYSTEM -> stringResource(Res.string.palette_system)
    Palette.CATPPUCCIN -> "Catppuccin"
    Palette.TOKYO_NIGHT -> "Tokyo Night"
    Palette.NORD -> "Nord"
    Palette.GRUVBOX -> "Gruvbox"
    Palette.ROSE_PINE -> "Rosé Pine"
    Palette.DRACULA -> "Dracula"
    Palette.NEON_SUNSET -> stringResource(Res.string.palette_neon_sunset)
}

private val HomeCardPosition.label: StringResource
    get() = when (this) {
        HomeCardPosition.TOP -> Res.string.home_card_top
        HomeCardPosition.BOTTOM -> Res.string.home_card_bottom
    }

private val BalancerMode.label: StringResource
    get() = when (this) {
        BalancerMode.BY_SITE -> Res.string.balancer_by_site
        BalancerMode.ROUND_ROBIN -> Res.string.balancer_round_robin
        BalancerMode.FASTEST -> Res.string.balancer_fastest
        BalancerMode.IN_ORDER -> Res.string.balancer_in_order
    }

private val ServerSort.label: StringResource
    get() = when (this) {
        ServerSort.PING -> Res.string.server_sort_ping
        ServerSort.NAME -> Res.string.server_sort_name
        ServerSort.MANUAL -> Res.string.server_sort_manual
    }

@Composable
internal fun AutostartSection(ui: SettingsUiState, viewModel: SettingsViewModel) {
    val openSystemVpnSettings = rememberSystemVpnSettings()
    val autoConnect = ui.autoConnect
    val alwaysOnLabel = stringResource(Res.string.always_on_vpn)
    val defaultMissesLabel = stringResource(Res.string.misses_to_switch_default, ServerProbePolicy.MISSES_TO_SWITCH)

    GroupCard(
        title = stringResource(Res.string.autostart_title),
        items = buildList {
            add {
                SwitchRow(stringResource(Res.string.auto_connect), autoConnect) {
                    viewModel.setAutoConnect(it)
                }
            }
            if (openSystemVpnSettings != null) {
                add { ClickableRow(label = alwaysOnLabel, onClick = openSystemVpnSettings) }
            }
            add {
                DropdownSetting(
                    label = stringResource(Res.string.misses_to_switch),
                    options = ServerProbePolicy.MISSES_TO_SWITCH_RANGE.toList(),
                    selected = ui.missesToSwitch,
                    optionLabel = { if (it == ServerProbePolicy.MISSES_TO_SWITCH) defaultMissesLabel else it.toString() },
                    onSelect = viewModel::setMissesToSwitch
                )
            }
        }
    )
}

@Composable
internal fun NetworkSection(ui: SettingsUiState, viewModel: SettingsViewModel) {
    val network = ui.network
    val fromConfigLabel = stringResource(Res.string.fingerprint_from_config)
    val balancerModes = BalancerMode.entries.associateWith { stringResource(it.label) }
    val showMessage = rememberShowMessage()
    val localNetworkDenied = stringResource(Res.string.local_network_denied)
    var openDns by remember { mutableStateOf<DnsDialog?>(null) }
    val requestLocalNetwork = rememberLocalNetworkRequest { granted ->
        if (granted) viewModel.setBypassLan(true) else showMessage(localNetworkDenied)
    }

    GroupCard(
        title = stringResource(Res.string.network_title),
        items = listOfNotNull(
            {
                DropdownSetting(
                    label = stringResource(Res.string.balancer_mode),
                    options = BalancerMode.entries,
                    selected = ui.balancerMode,
                    optionLabel = { balancerModes.getValue(it) },
                    onSelect = viewModel::setBalancerMode
                )
            },
            {
                DropdownSetting(
                    label = stringResource(Res.string.tls_fingerprint),
                    options = listOf<TlsFingerprint?>(null) + TlsFingerprint.entries,
                    selected = network.preferredFingerprint,
                    optionLabel = { it?.wire ?: fromConfigLabel },
                    onSelect = viewModel::setPreferredFingerprint
                )
            },
            {
                CommittedTextField(
                    label = stringResource(Res.string.mtu),
                    saved = network.mtu.toString(),
                    keyboardType = KeyboardType.Number,
                    onCommit = { it.trim().toIntOrNull()?.let(viewModel::setMtu) }
                )
            },
            {
                DropdownSetting(
                    label = stringResource(Res.string.ipv6),
                    options = Ipv6Mode.entries,
                    selected = network.ipv6Mode,
                    optionLabel = Ipv6Mode::wire,
                    onSelect = viewModel::setIpv6Mode
                )
            },
            {
                DnsListRow(stringResource(Res.string.remote_dns), dnsSummary(network.dnsRemote)) { openDns = DnsDialog.REMOTE }
            },
            {
                DnsListRow(stringResource(Res.string.byedpi_dns), dnsSummary(network.byeDpiDns.addresses)) { openDns = DnsDialog.BYEDPI }
            },
            {
                DnsListRow(
                    stringResource(Res.string.direct_dns),
                    dnsSummary(network.serviceDns.addresses, network.serviceDns.system)
                ) { openDns = DnsDialog.SERVICE }
            },
            {
                SwitchRow(stringResource(Res.string.byedpi_dns_encrypted), network.byeDpiDns.transport.encrypted) {
                    viewModel.setByeDpiDnsEncrypted(it)
                }
            },
            {
                SwitchRow(stringResource(Res.string.sniff_destination), network.sniff) { viewModel.setSniff(it) }
            },
            {
                SwitchRow(stringResource(Res.string.block_quic), network.blockQuic) { viewModel.setBlockQuic(it) }
            },
            {
                SwitchRow(stringResource(Res.string.bypass_lan), network.bypassLan) { enabled ->
                    if (enabled) requestLocalNetwork() else viewModel.setBypassLan(false)
                }
            }
        )
    )

    when (openDns) {
        DnsDialog.REMOTE -> DnsListDialog(
            title = stringResource(Res.string.remote_dns),
            description = stringResource(Res.string.dns_remote_hint),
            initial = network.dnsRemote,
            isValid = { RemoteDns.normalize(it) != null },
            system = null,
            onDismiss = { openDns = null },
            onSave = { list, _ -> if (viewModel.setDnsRemote(list)) openDns = null }
        )
        DnsDialog.BYEDPI -> DnsListDialog(
            title = stringResource(Res.string.byedpi_dns),
            description = stringResource(Res.string.dns_byedpi_hint),
            initial = network.byeDpiDns.addresses,
            isValid = { ByeDpiDns.normalizeAddress(it) != null },
            system = null,
            onDismiss = { openDns = null },
            onSave = { list, _ -> if (viewModel.setByeDpiDns(list)) openDns = null }
        )
        DnsDialog.SERVICE -> DnsListDialog(
            title = stringResource(Res.string.direct_dns),
            description = stringResource(Res.string.dns_service_hint),
            initial = network.serviceDns.addresses,
            isValid = { ServiceDns.normalizeAddress(it) != null },
            system = network.serviceDns.system,
            onDismiss = { openDns = null },
            onSave = { list, system -> if (viewModel.setServiceDns(list, system)) openDns = null }
        )
        null -> Unit
    }
}

private enum class DnsDialog { REMOTE, BYEDPI, SERVICE }

@Composable
internal fun BackupSection(viewModel: SettingsViewModel) {
    val sharer = rememberSharer()
    val showMessage = rememberShowMessage()
    val scope = rememberCoroutineScope()
    val exportAppConfigLabel = stringResource(Res.string.export_app_config)
    val importFailedFormat = stringResource(Res.string.import_failed)
    val importDoneFormat = stringResource(Res.string.import_done)
    val invalidFileMessage = stringResource(Res.string.import_invalid_file)

    var showExportDialog by remember { mutableStateOf(false) }
    var importPreview by remember { mutableStateOf<AppConfigBackup?>(null) }

    val pickImportFile = rememberFilePicker(listOf("application/json", "text/plain", "*/*")) { file ->
        viewModel.prepareImport(file::open) { backup ->
            if (backup == null) showMessage(invalidFileMessage) else importPreview = backup
        }
    }

    GroupCard(
        title = stringResource(Res.string.backup_title),
        items = listOf(
            {
                ClickableRow(
                    label = stringResource(Res.string.export_app_config),
                    trailingIcon = Icons.Filled.Upload
                ) {
                    showExportDialog = true
                }
            },
            {
                ClickableRow(
                    label = stringResource(Res.string.import_app_config),
                    trailingIcon = Icons.Filled.Download
                ) {
                    pickImportFile()
                }
            }
        )
    )

    if (showExportDialog) {
        BackupSelectionDialog(
            title = stringResource(Res.string.backup_export_title),
            confirmLabel = stringResource(Res.string.export),
            settingsAvailable = true,
            appsAvailable = true,
            profilesAvailable = true,
            rulesAvailable = true,
            hwidAvailable = true,
            onConfirm = { selection ->
                showExportDialog = false
                viewModel.exportConfig(selection) { content ->
                    scope.launch {
                        sharer.shareFile("erkin-config", "json", "application/json", content, exportAppConfigLabel)
                    }
                }
            },
            onDismiss = { showExportDialog = false }
        )
    }

    importPreview?.let { backup ->
        BackupSelectionDialog(
            title = stringResource(Res.string.backup_import_title),
            confirmLabel = stringResource(Res.string.ok),
            settingsAvailable = backup.settings != null,
            appsAvailable = backup.apps != null,
            profilesAvailable = backup.profiles != null,
            rulesAvailable = backup.rules != null,
            hwidAvailable = backup.hwid != null,
            onConfirm = { selection ->
                importPreview = null
                viewModel.applyImport(backup, selection) { result ->
                    val message = if (result.error != null) {
                        importFailedFormat.format(result.error)
                    } else {
                        importDoneFormat.format(result.applied, result.deferred, result.profilesAdded, result.rulesAdded)
                    }
                    showMessage(message)
                }
            },
            onDismiss = { importPreview = null }
        )
    }
}

@Composable
private fun BackupSelectionDialog(
    title: String,
    confirmLabel: String,
    settingsAvailable: Boolean,
    appsAvailable: Boolean,
    profilesAvailable: Boolean,
    rulesAvailable: Boolean,
    hwidAvailable: Boolean,
    onConfirm: (BackupSelection) -> Unit,
    onDismiss: () -> Unit
) {
    var settings by remember { mutableStateOf(settingsAvailable) }
    var apps by remember { mutableStateOf(appsAvailable) }
    var profiles by remember { mutableStateOf(profilesAvailable) }
    var rules by remember { mutableStateOf(rulesAvailable) }
    var hwid by remember { mutableStateOf(false) }

    EditorDialog(
        title = title,
        onDismiss = onDismiss,
        confirm = DialogAction(confirmLabel, enabled = settings || apps || profiles || rules || hwid) {
            onConfirm(BackupSelection(settings, apps, profiles, rules, hwid))
        }
    ) {
        GroupCard(
            itemColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            items = buildList {
                if (settingsAvailable) {
                    add { CheckRow(stringResource(Res.string.settings), settings) { settings = it } }
                }
                if (appsAvailable) {
                    add { CheckRow(stringResource(Res.string.applications), apps) { apps = it } }
                }
                if (profilesAvailable) {
                    add { CheckRow(stringResource(Res.string.backup_servers), profiles) { profiles = it } }
                }
                if (rulesAvailable) {
                    add { CheckRow(stringResource(Res.string.rules_title), rules) { rules = it } }
                }
                if (hwidAvailable) {
                    add { CheckRow(stringResource(Res.string.hwid), hwid) { hwid = it } }
                }
            }
        )
    }
}

@Composable
private fun CheckRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        Checkbox(checked = checked, onCheckedChange = null)
    }
}

@Composable
internal fun UpdatesSection(updates: UpdateViewModel) {
    val checking by updates.checking.collectAsStateWithLifecycle()
    val showMessage = rememberShowMessage()
    val upToDate = stringResource(Res.string.update_up_to_date)
    val failed = stringResource(Res.string.update_check_failed)

    GroupCard(
        title = stringResource(Res.string.updates_title),
        items = listOf {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .clickable(enabled = !checking) {
                        updates.checkNow { result ->
                            when (result) {
                                UpdateCheckResult.UP_TO_DATE -> showMessage(upToDate)
                                UpdateCheckResult.FAILED -> showMessage(failed)
                                UpdateCheckResult.AVAILABLE -> Unit
                            }
                        }
                    }
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(Res.string.update_check), style = MaterialTheme.typography.bodyLarge)
                    updates.currentVersion?.let {
                        Text(
                            text = stringResource(Res.string.update_current, it),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (checking) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 3.dp)
                } else {
                    Icon(Icons.Filled.Refresh, contentDescription = null)
                }
            }
        }
    )
}
