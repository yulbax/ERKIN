package io.github.yulbax.erkin.ui.viewmodel

import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.InstalledApp
import io.github.yulbax.erkin.data.InstalledAppsSource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.WhileSubscribed
import kotlin.time.Duration.Companion.milliseconds

data class RuleAppChoice(
    val packageName: String,
    val name: String,
    val path: String?,
    val regular: Boolean,
    val bypassed: Boolean = false
)

internal fun ViewModel.ruleAppChoicesOf(installed: InstalledAppsSource, stored: StoredDataCache): StateFlow<List<RuleAppChoice>> =
    ruleAppChoices(installed, stored).stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptyList())

private fun ruleAppChoices(installed: InstalledAppsSource, stored: StoredDataCache): Flow<List<RuleAppChoice>> =
    combine(installed.installedApps, stored.profile) { apps, profile ->
        val bypassed = profile.channels.filterValues { it.type == ConnectionType.BYPASS }.keys
        apps.map { RuleAppChoice(it.packageName, it.name, it.path, it.isRegular, it.packageName in bypassed) }
            .sortedBy { it.name.lowercase() }
    }

fun programChoices(found: List<InstalledApp>): List<RuleAppChoice> =
    found.map { RuleAppChoice(it.packageName, it.name, it.path, regular = true) }

private val STOP_TIMEOUT = 5_000.milliseconds
