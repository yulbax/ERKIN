package io.github.yulbax.erkin.ui.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import io.github.yulbax.erkin.data.InstalledApp
import io.github.yulbax.erkin.data.InstalledAppsSource
import io.github.yulbax.erkin.data.isExecutablePath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlin.time.Duration.Companion.milliseconds

class AppSearch internal constructor(installed: InstalledAppsSource, listed: Flow<List<String>>, scope: CoroutineScope) {
    var query by mutableStateOf("")
        private set

    val programs: StateFlow<List<InstalledApp>> = installed.unlistedPrograms(snapshotFlow { query }, listed)
        .stateIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptyList())

    fun search(text: String) {
        query = text
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
private fun InstalledAppsSource.unlistedPrograms(query: Flow<String>, listed: Flow<List<String>>): Flow<List<InstalledApp>> =
    query.mapLatest { it to programsMatching(it) }.combine(listed) { (text, found), ids ->
        val shown = ids.toHashSet()
        val typedPath = isExecutablePath(text)
        found.filterNot { it.packageName in shown && (isExecutablePath(it.packageName) || !typedPath) }
    }

private val STOP_TIMEOUT = 5_000.milliseconds
