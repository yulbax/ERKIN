package io.github.yulbax.erkin.cli.screens.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.yulbax.erkin.cli.screens.Ask
import io.github.yulbax.erkin.cli.screens.Navigator
import io.github.yulbax.erkin.cli.screens.Snackbar
import io.github.yulbax.erkin.cli.screens.TuiModels
import io.github.yulbax.erkin.cli.screens.absolutePath
import io.github.yulbax.erkin.cli.screens.saveFile
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.data.AppConfigBackup
import io.github.yulbax.erkin.data.BackupSection
import io.github.yulbax.erkin.data.profile.Hwid
import io.github.yulbax.erkin.ui.viewmodel.SettingsUiState
import io.github.yulbax.erkin.vpn.core.NetworkOptions
import kotlinx.io.IOException
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

internal class SettingsView(val ui: SettingsUiState, val hwid: Hwid, val systemHwid: String)

internal class SettingsSession(private val models: TuiModels, private val navigator: Navigator) {
    val viewModel get() = models.settings

    var backupChoice: BackupChoice? by mutableStateOf(null)

    fun view() = SettingsView(viewModel.uiState.value, viewModel.hwid.value, viewModel.systemHwid)

    fun editMtu(network: NetworkOptions) {
        val range = NetworkOptions.MTU_RANGE
        navigator.ask(Ask.Input("${Tr(Text.mtu)} ${range.first}–${range.last}", network.mtu.toString()) { raw ->
            val value = raw.trim().toIntOrNull()
            if (value == null || value !in range) reject(Text.rule_invalid) else viewModel.setMtu(value)
        })
    }

    fun editDns(kind: DnsKind, network: NetworkOptions) {
        navigator.ask(Ask.Input(Tr(kind.title), kind.addresses(network).joinToString(SEPARATOR)) { raw ->
            val addresses = raw.split(ADDRESS_SPLIT).filter { it.isNotEmpty() }
            if (!kind.save(viewModel, network, addresses)) reject(Text.dns_invalid)
        })
    }

    fun toggleServiceSystemDns(network: NetworkOptions) {
        viewModel.setServiceDns(network.serviceDns.addresses, !network.serviceDns.system)
    }

    fun editHwid(hwid: Hwid) {
        navigator.ask(Ask.Input(Tr(Text.hwid), hwid.value) { raw -> if (!viewModel.setHwid(raw)) reject(Text.hwid_invalid) })
    }

    fun export() {
        backupChoice = BackupChoice(Text.backup_export_title, Text.export, BackupSection.entries) { selection ->
            navigator.ask(Ask.Input(Tr(Text.export_app_config), EXPORT_FILE) { path ->
                viewModel.exportConfig(selection) { content -> navigator.saveFile(path, content) }
            })
        }
    }

    fun import() {
        navigator.ask(Ask.Input(Tr(Text.import_app_config)) { raw ->
            if (raw.isNotBlank()) inspect(absolutePath(raw.trim()))
        })
    }

    private fun inspect(path: Path) {
        viewModel.prepareImport({ openSource(path) }) { backup ->
            if (backup == null) reject(Text.import_invalid_file) else chooseImport(backup)
        }
    }

    private fun chooseImport(backup: AppConfigBackup) {
        backupChoice = BackupChoice(Text.backup_import_title, Text.ok, BackupSection.offeredBy(backup)) { selection ->
            viewModel.applyImport(backup, selection) { result ->
                val message = result.error?.let { Tr(Text.import_failed, it) }
                    ?: Tr(Text.import_done, result.applied, result.deferred, result.profilesAdded, result.rulesAdded)
                navigator.show(Snackbar(message))
            }
        }
    }

    private fun openSource(path: Path) = try {
        SystemFileSystem.source(path).buffered()
    } catch (_: IOException) {
        null
    }

    private fun reject(message: Text) = navigator.show(Snackbar(Tr(message)))

    private companion object {
        const val EXPORT_FILE = "erkin-config.json"
        const val SEPARATOR = ", "
        val ADDRESS_SPLIT = Regex("[,\\s]+")
    }
}
