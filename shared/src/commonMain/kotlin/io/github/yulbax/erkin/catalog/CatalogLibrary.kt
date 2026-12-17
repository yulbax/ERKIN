package io.github.yulbax.erkin.catalog

import io.github.yulbax.erkin.data.AppDatabase
import io.github.yulbax.erkin.data.catalog.CatalogSetEntity
import io.github.yulbax.erkin.data.server.ManagedList
import io.github.yulbax.erkin.geodata.GeoBase
import io.github.yulbax.erkin.geodata.GeoBaseState
import io.github.yulbax.erkin.geodata.GeoDatabase
import io.github.yulbax.erkin.rulelist.RuleListDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlin.time.Clock

data class CatalogSetState(val ready: Boolean, val downloading: Boolean, val updatedAt: Long?, val entries: Long? = null)

class CatalogLibrary(
    private val database: AppDatabase,
    private val catalog: StateFlow<Catalog>,
    private val lists: RuleListDatabase,
    private val geo: GeoDatabase,
    private val nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() }
) {
    private val dao get() = database.catalogSetDao()
    private val downloading = MutableStateFlow(emptySet<String>())

    val added: Flow<List<CatalogRuleSet>> = combine(dao.observeIds(), catalog) { ids, current -> ids.mapNotNull(current::ruleSet).filter { it.downloadable } }

    val managedLists: Flow<Set<ManagedList>> = added.map { sets -> sets.flatMapTo(HashSet()) { it.lists } }.distinctUntilChanged()

    val states: Flow<Map<String, CatalogSetState>> =
        combine(added, lists.changes, geo.states, downloading) { sets, _, bases, active ->
            sets.associate { set -> set.id to stateOf(set, bases, active) }
        }.flowOn(Dispatchers.IO)

    suspend fun add(set: CatalogRuleSet): Result<Unit> {
        withContext(Dispatchers.IO) { dao.insertIfAbsent(CatalogSetEntity(set.id, nowMs())) }
        return download(set)
    }

    suspend fun download(set: CatalogRuleSet): Result<Unit> {
        downloading.update { it + set.id }
        try {
            val inventory = geo.inventory()
            val bases = set.geoNeeds.map { it.base }.distinct().filterNot(inventory::installed)
            val results = coroutineScope {
                (set.lists.map { list -> async { lists.downloadManaged(list) } } + bases.map { base -> async { geo.download(base) } }).awaitAll()
            }
            return results.firstOrNull { it.isFailure } ?: Result.success(Unit)
        } finally {
            downloading.update { it - set.id }
        }
    }

    suspend fun remove(id: String) {
        val removed = catalog.value.ruleSet(id)
        val kept = withContext(Dispatchers.IO) {
            dao.delete(id)
            val others = dao.ids().mapNotNull(catalog.value::ruleSet).flatMap { set -> set.lists.map { it.url } }
            others.toSet() + database.ruleListDao().observeAll().first().map { it.source }
        }
        removed?.lists?.map { it.url }?.distinct()?.filterNot { it in kept }?.forEach { lists.deleteFiles(it) }
    }

    private fun stateOf(set: CatalogRuleSet, bases: Map<GeoBase, GeoBaseState>, active: Set<String>): CatalogSetState {
        val installed = set.lists.map { list -> lists.installed(list.url)?.takeIf { list.kind in it.kinds } }
        val baseTimes = set.geoNeeds.map { bases[it.base]?.updatedAt }
        val times = installed.map { it?.updatedAt } + baseTimes
        val counts = set.lists.map { list -> lists.entries(list.url, list.kind) }
        return CatalogSetState(
            ready = times.none { it == null },
            downloading = set.id in active,
            updatedAt = times.filterNotNull().maxOrNull(),
            entries = counts.takeIf { set.geoNeeds.isEmpty() && it.isNotEmpty() && it.none { count -> count == null } }?.sumOf { it ?: 0 }
        )
    }
}
