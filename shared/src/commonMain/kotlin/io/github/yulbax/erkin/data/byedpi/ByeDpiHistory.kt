package io.github.yulbax.erkin.data.byedpi

import io.github.yulbax.erkin.data.AppDatabase
import io.github.yulbax.erkin.data.profile.ProfileId
import io.github.yulbax.erkin.data.profile.ProfileRepository
import io.github.yulbax.erkin.vpn.SiteResult
import io.github.yulbax.erkin.vpn.core.ByeDpiArgs
import io.github.yulbax.erkin.vpn.core.TestNetwork
import kotlin.time.Clock
import kotlinx.coroutines.flow.Flow

class ByeDpiHistory(
    private val database: AppDatabase,
    private val profiles: ProfileRepository,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() }
) {
    private val dao: ByeDpiHistoryDao get() = database.byeDpiHistoryDao()

    val entries: Flow<List<ByeDpiArgsEntity>> get() = dao.observeArgs()
    val results: Flow<List<ByeDpiSiteResultEntity>> get() = dao.observeResults()

    suspend fun apply(profile: ProfileId, line: String) {
        val stored = line.trim()
        profiles.setByeDpiArgs(profile, stored)
        record(ByeDpiArgs.effective(stored), markUsed = true)
    }

    suspend fun remember(line: String) = record(ByeDpiArgs.effective(line), markUsed = false)

    suspend fun edit(id: Long, line: String, name: String, activeIn: ProfileId?) {
        if (activeIn != null) apply(activeIn, line) else remember(line)
        database.transaction {
            val edited = dao.find(ByeDpiArgs.effective(line)) ?: return@transaction
            dao.rename(edited.id, name.trim())
            if (edited.id != id) dao.delete(id, kept = usedByProfiles())
        }
    }

    suspend fun setPinned(id: Long, pinned: Boolean) = dao.setPinned(id, pinned)

    suspend fun delete(id: Long) = dao.delete(id, kept = usedByProfiles())

    suspend fun saveResults(line: String, network: TestNetwork, results: List<SiteResult>) {
        val testedAt = now()
        database.transaction {
            val id = idOf(ByeDpiArgs.effective(line))
            dao.clearResults(id, network.wire)
            dao.insertResults(
                results.map { ByeDpiSiteResultEntity(id, network.wire, it.host, it.group, it.reachable, testedAt) }
            )
        }
    }

    private suspend fun record(args: String, markUsed: Boolean) {
        database.transaction {
            val existing = dao.find(args)
            if (existing == null) {
                dao.insert(ByeDpiArgsEntity(args = args, lastUsedAt = now()))
            } else if (markUsed) {
                dao.markUsed(existing.id, now())
            }
            dao.trimUnpinned(MAX_UNPINNED, kept = usedByProfiles())
        }
    }

    private suspend fun usedByProfiles(): List<String> = profiles.all().map { ByeDpiArgs.effective(it.byeDpiArgs) }.distinct()

    private suspend fun idOf(args: String): Long =
        dao.find(args)?.id ?: dao.insert(ByeDpiArgsEntity(args = args, lastUsedAt = now()))

    companion object {
        const val MAX_UNPINNED = 30
    }
}
