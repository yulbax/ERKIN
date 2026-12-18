package io.github.yulbax.erkin.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.yulbax.erkin.update.AppRelease
import io.github.yulbax.erkin.update.UpdateChecker
import io.github.yulbax.erkin.update.UpdateDownloader
import io.github.yulbax.erkin.update.UpdatePlatform
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.io.files.Path

sealed interface UpdateUiState {
    data object Hidden : UpdateUiState

    data class Available(val release: AppRelease, val current: String, val installable: Boolean) : UpdateUiState

    data class Downloading(val release: AppRelease, val progress: Float?) : UpdateUiState

    data class Failed(val release: AppRelease) : UpdateUiState
}

enum class UpdateCheckResult { AVAILABLE, UP_TO_DATE, FAILED }

class UpdateViewModel(
    private val checker: UpdateChecker,
    private val downloader: UpdateDownloader,
    private val platform: UpdatePlatform
) : ViewModel() {
    private val _state = MutableStateFlow<UpdateUiState>(UpdateUiState.Hidden)
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()
    private val _found = MutableStateFlow<UpdateUiState.Available?>(null)
    val found: StateFlow<UpdateUiState.Available?> = _found.asStateFlow()
    private val _checking = MutableStateFlow(false)
    val checking: StateFlow<Boolean> = _checking.asStateFlow()
    val currentVersion: String? get() = checker.currentVersion?.toString()
    val selfUpdates: Boolean get() = platform.selfUpdates
    private var download: Job? = null

    init {
        if (platform.checksOnLaunch) viewModelScope.launch { check() }
    }

    fun checkNow(onResult: (UpdateCheckResult) -> Unit) {
        if (_checking.value) return
        viewModelScope.launch {
            val result = check()
            if (result == UpdateCheckResult.AVAILABLE) showFound()
            onResult(result)
        }
    }

    fun showFound() {
        val available = _found.value ?: return
        if (_state.value !is UpdateUiState.Downloading) _state.value = available
    }

    private suspend fun check(): UpdateCheckResult {
        _checking.value = true
        return try {
            val release = checker.check() ?: return UpdateCheckResult.UP_TO_DATE
            _found.value = UpdateUiState.Available(
                release = release,
                current = checker.currentLabel.toString(),
                installable = platform.assetSuffix?.let(release::asset) != null
            )
            UpdateCheckResult.AVAILABLE
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            UpdateCheckResult.FAILED
        } finally {
            _checking.value = false
        }
    }

    fun update() {
        val available = _state.value as? UpdateUiState.Available ?: return
        val release = available.release
        val asset = platform.assetSuffix?.let(release::asset) ?: return
        _state.value = UpdateUiState.Downloading(release, progress = null)
        download = viewModelScope.launch {
            try {
                val file = downloader.download(asset, Path(platform.downloadDir.path)) { progress ->
                    _state.value = UpdateUiState.Downloading(release, progress)
                }
                _state.value = UpdateUiState.Hidden
                platform.install(File(file.toString()))
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _state.value = UpdateUiState.Failed(release)
            }
        }
    }

    fun label(release: AppRelease): String = checker.label(release)

    fun dismiss() {
        download?.cancel()
        download = null
        _state.value = UpdateUiState.Hidden
    }
}
