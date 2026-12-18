package io.github.yulbax.erkin.cli.update

import io.github.yulbax.erkin.cli.CliBuild
import io.github.yulbax.erkin.update.AppVersion
import io.github.yulbax.erkin.update.ReleaseTrack
import io.github.yulbax.erkin.update.UpdateChecker
import io.github.yulbax.erkin.update.UpdateDownloader
import io.github.yulbax.erkin.update.UpdateTarget
import io.github.yulbax.erkin.util.AppLog
import io.github.yulbax.erkin.util.VersionInfo
import io.github.yulbax.erkin.vpn.DownloadRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlin.time.Duration.Companion.hours

sealed interface TerminalUpdate {
    val version: AppVersion

    data class Downloaded(override val version: AppVersion) : TerminalUpdate

    data class Available(override val version: AppVersion) : TerminalUpdate
}

class TerminalUpdater(route: DownloadRoute, private val downloads: Path, private val log: AppLog) {
    private val checker = UpdateChecker(CliVersion, TerminalTarget, route)
    private val downloader = UpdateDownloader(route)
    private val _state = MutableStateFlow<TerminalUpdate?>(null)
    val state: StateFlow<TerminalUpdate?> = _state.asStateFlow()

    fun launchIn(scope: CoroutineScope): Job = scope.launch {
        while (true) {
            val next = try {
                update()
                CHECK_INTERVAL
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                log.w(TAG, "update failed: ${error.message}")
                RETRY_INTERVAL
            }
            delay(next)
        }
    }

    private suspend fun update() {
        val release = checker.check() ?: return
        if (_state.value.let { it is TerminalUpdate.Downloaded && it.version >= release.version }) return
        val asset = release.asset(ASSET_SUFFIX) ?: return
        val program = InstalledProgram.locate()
        if (program == null) {
            announce(TerminalUpdate.Available(release.version))
            return
        }
        withContext(Dispatchers.IO) {
            if (program.installedVersion()?.let { it >= release.version } != true) {
                val archive = downloader.download(asset, downloads) { }
                try {
                    program.install(archive, release.version)
                } finally {
                    SystemFileSystem.delete(archive, mustExist = false)
                }
            }
        }
        announce(TerminalUpdate.Downloaded(release.version))
    }

    private fun announce(update: TerminalUpdate) {
        if (_state.value == update) return
        _state.value = update
        log.i(
            TAG,
            when (update) {
                is TerminalUpdate.Downloaded -> "ERKIN ${update.version} is downloaded, restart erkin to update"
                is TerminalUpdate.Available -> "ERKIN ${update.version} is available, update erkin with install.sh"
            }
        )
    }

    private object TerminalTarget : UpdateTarget {
        override val track = ReleaseTrack.TERMINAL
        override val assetSuffix = ASSET_SUFFIX
    }

    private object CliVersion : VersionInfo {
        override val appVersion = CliBuild.VERSION
        override val build: String? = null
        override val byeDpiVersion = CliBuild.BYEDPI_VERSION

        override suspend fun coreVersion(): String? = null
    }

    private companion object {
        const val TAG = "Update"
        const val ASSET_SUFFIX = "linux-x86_64-terminal.tar.gz"
        val CHECK_INTERVAL = 24.hours
        val RETRY_INTERVAL = 1.hours
    }
}
