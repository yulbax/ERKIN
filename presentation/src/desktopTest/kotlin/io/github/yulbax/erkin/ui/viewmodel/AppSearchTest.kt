package io.github.yulbax.erkin.ui.viewmodel

import io.github.yulbax.erkin.data.InstalledApp
import io.github.yulbax.erkin.data.InstalledAppsSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

class AppSearchTest {

    private class FoundPrograms(private val paths: List<String>) : InstalledAppsSource {
        override val installedApps = MutableStateFlow(emptyList<InstalledApp>())
        override val isLoading = MutableStateFlow(false)
        override val error = MutableStateFlow<String?>(null)

        override fun retry() = Unit

        override fun refresh() = Unit

        override suspend fun programsMatching(query: String): List<InstalledApp> =
            paths.filter { query.isNotEmpty() && query in it }.map { InstalledApp(it, it.substringAfterLast('/'), isSystemApp = false, isLaunchable = true, path = it) }
    }

    @Test
    fun programsAlreadyListedAreNotOfferedAgain() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default)
        try {
            val search = AppSearch(FoundPrograms(listOf("/usr/bin/firefox", "/usr/bin/curl")), flowOf(listOf("/usr/bin/firefox")), scope)
            search.search("/usr/bin")
            val offered = withTimeout(5.seconds) { search.programs.first { it.isNotEmpty() } }
            assertEquals(listOf("/usr/bin/curl"), offered.map { it.packageName })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun aListedSnapIsStillFoundByTheTypedPathOfItsCommand() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default)
        try {
            val snap = InstalledApp("snap.brave", "Brave", isSystemApp = false, isLaunchable = true, path = null)
            val source = object : InstalledAppsSource by FoundPrograms(emptyList()) {
                override suspend fun programsMatching(query: String): List<InstalledApp> = listOf(snap).filter { query.isNotEmpty() }
            }
            val search = AppSearch(source, flowOf(listOf(snap.packageName)), scope)
            search.search("/snap/bin/brave")
            assertEquals(listOf(snap), withTimeout(5.seconds) { search.programs.first { it.isNotEmpty() } })
        } finally {
            scope.cancel()
        }
    }
}
