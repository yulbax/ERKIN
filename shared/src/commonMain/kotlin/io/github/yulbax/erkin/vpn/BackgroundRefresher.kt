package io.github.yulbax.erkin.vpn

import io.github.yulbax.erkin.catalog.CatalogLibrary
import io.github.yulbax.erkin.catalog.CatalogStore
import io.github.yulbax.erkin.data.server.DueSubscriptionRefresher
import io.github.yulbax.erkin.data.server.ServerRepository
import io.github.yulbax.erkin.geodata.GeoBase
import io.github.yulbax.erkin.geodata.GeoDatabase
import io.github.yulbax.erkin.rulelist.RuleListDatabase
import io.github.yulbax.erkin.util.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.minutes

class BackgroundRefresher(
    private val subscriptions: DueSubscriptionRefresher,
    private val servers: ServerRepository,
    private val lists: RuleListDatabase,
    private val geo: GeoDatabase,
    private val catalog: CatalogStore,
    private val library: CatalogLibrary,
    private val commands: VpnCommandBus,
    private val log: AppLog
) {
    fun launchIn(scope: CoroutineScope): Job = scope.launch {
        launch {
            servers.groups
                .map { groups -> groups.filter { it.rulesEnabled }.flatMap { it.subscriptionRules?.managedLists.orEmpty() }.toSet() }
                .distinctUntilChanged()
                .collectLatest { managed -> step("subscription lists") { lists.refreshManaged(managed) } }
        }
        while (isActive) {
            step("catalog") { catalog.refreshIfDue() }
            step("subscriptions") { subscriptions.refreshDue(); false }
            step("rule lists") { lists.refreshStale() }
            step("catalog lists") { lists.refreshManaged(library.managedLists.first()) }
            step("geo databases") { geo.refreshStale(GeoBase.entries) }
            delay(CHECK_PERIOD)
        }
    }

    private suspend fun step(what: String, refresh: suspend () -> Boolean) {
        try {
            if (refresh()) commands.reload()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            log.w(TAG, "background refresh of $what failed", t)
        }
    }

    private companion object {
        const val TAG = "BackgroundRefresh"
        val CHECK_PERIOD = 30.minutes
    }
}
