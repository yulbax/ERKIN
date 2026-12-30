package io.github.yulbax.erkin.data.profile

import io.github.yulbax.erkin.data.App
import io.github.yulbax.erkin.data.AppDatabase
import io.github.yulbax.erkin.data.AppEntity
import io.github.yulbax.erkin.data.AppMerge
import io.github.yulbax.erkin.data.AppRouteEntity
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.InstalledApp
import io.github.yulbax.erkin.data.withChannels
import io.github.yulbax.erkin.vpn.core.NetworkOptions
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map

class ProfileRepository(
    private val database: AppDatabase,
    internal val platform: PlatformChannels
) {
    private val dao = database.profileDao()
    private val catalog = database.appDao()

    val profiles: Flow<List<Profile>> = dao.observeAll().map { stored -> stored.map { it.toProfile(platform) } }

    val active: Flow<Profile> = dao.observeActive().filterNotNull().map { it.toProfile(platform) }

    val knownApps: Flow<List<AppEntity>> = catalog.observeAll()

    val inheritsChannels: Boolean get() = platform.inherits

    val apps: Flow<List<App>> = combine(knownApps, active) { known, profile -> known.withChannels(profile.channels) }

    suspend fun active(): Profile = checkNotNull(dao.getActive()) { "no active profile" }.toProfile(platform)

    suspend fun all(): List<Profile> = dao.getAll().map { it.toProfile(platform) }

    suspend fun create(source: ProfileId, rawName: String): ProfileId? {
        val name = Profile.normalizedName(rawName) ?: return null
        return database.transaction {
            val row = dao.row(source.value) ?: return@transaction null
            val rules = all().first { it.id == source }.rules.map { it.rule }
            val id = dao.insert(row.copy(id = 0, uid = ProfileEntity.newUid(), name = name, position = dao.lastPosition() + 1, active = false))
            dao.copyRoutes(row.id, id)
            database.routingRuleDao().insertAll(id, rules)
            dao.activate(id)
            ProfileId(id)
        }
    }

    suspend fun rename(id: ProfileId, rawName: String) {
        Profile.normalizedName(rawName)?.let { dao.rename(id.value, it) }
    }

    suspend fun delete(id: ProfileId): Boolean = dao.deleteInactive(id.value) > 0

    suspend fun activate(id: ProfileId) = dao.activate(id.value)

    suspend fun setChannels(id: ProfileId, apps: List<App>) {
        database.transaction {
            catalog.insertMissing(apps.map(App::entry))
            dao.upsertRoutes(routes(id, apps.associate { it.packageName to it.channel }))
        }
    }

    suspend fun setNewApps(id: ProfileId, channel: ConnectionType, known: List<InstalledApp>) {
        database.transaction {
            val profile = all().firstOrNull { it.id == id } ?: return@transaction
            if (profile.newApps != channel && !platform.inherits) {
                catalog.insertMissing(known.map(InstalledApp::entry))
                dao.insertRoutes(known.map { AppRouteEntity(id.value, it.packageName, profile.newApps) })
            }
            updateSettings(id) { it.copy(newAppsConnectionType = channel.wire) }
        }
    }

    suspend fun learn(installed: List<InstalledApp>) {
        if (platform.inherits) return learnCatalog(installed)
        fun unknownTo(profile: Profile) = installed.filter { it.packageName !in profile.channels }
        if (all().all { unknownTo(it).isEmpty() }) return
        database.transaction {
            catalog.insertMissing(installed.map(InstalledApp::entry))
            all().forEach { profile ->
                dao.insertRoutes(
                    unknownTo(profile).map { AppRouteEntity(profile.id.value, it.packageName, platform.channelOf(it.packageName, profile.newApps)) }
                )
            }
        }
    }

    private suspend fun learnCatalog(installed: List<InstalledApp>) {
        val known = catalog.getAll().mapTo(HashSet()) { it.packageName }
        val unknown = installed.filter { it.packageName !in known }
        if (unknown.isNotEmpty()) catalog.insertMissing(unknown.map(InstalledApp::entry))
    }

    suspend fun merge(merges: List<AppMerge>) {
        if (merges.isEmpty()) return
        database.transaction {
            val profiles = dao.rows().map { it.id }
            merges.forEach { merge ->
                profiles.forEach { profile ->
                    dao.deleteRoutes(profile, merge.drop)
                    database.routingRuleDao().moveApp(profile, merge.drop, merge.keep)
                }
                dao.upsertRoutes(merge.channels.map { (profile, channel) -> AppRouteEntity(profile.value, merge.keep, channel.type, channel.serverId) })
                catalog.delete(merge.drop)
            }
        }
    }

    suspend fun inherit(id: ProfileId, packageNames: List<String>) = dao.deleteRoutes(id.value, packageNames)

    suspend fun setByeDpiArgs(id: ProfileId, args: String) = updateSettings(id) { it.copy(byeDpiArgs = args) }

    suspend fun updateNetwork(id: ProfileId, transform: (NetworkOptions) -> NetworkOptions) =
        updateSettings(id) { it.withNetwork(transform(it.network())) }

    suspend fun replaceServer(id: ProfileId, from: Long, to: Long?) {
        database.transaction {
            if (to != null && database.serverDao().existing(listOf(to)).isEmpty()) return@transaction
            dao.rebindRoutes(id.value, from, to)
            dao.rebindRules(id.value, from, to)
        }
    }

    suspend fun fixNewApps(channel: ConnectionType) = dao.fillNewApps(channel.wire)

    internal suspend fun add(profile: Profile): ProfileId {
        val row = ProfileEntity(
            uid = profile.uid,
            name = profile.name,
            position = dao.lastPosition() + 1,
            mainServerId = (profile.main as? MainRoute.Server)?.id,
            mainGroupId = (profile.main as? MainRoute.WholeGroup)?.groupId,
            settings = ProfileSettings.of(profile)
        )
        val id = dao.insert(row)
        dao.insertRoutes(routes(ProfileId(id), profile.channels))
        database.routingRuleDao().insertAll(id, profile.rules.map { it.rule })
        return ProfileId(id)
    }

    private suspend fun routes(id: ProfileId, channels: Map<String, Channel>): List<AppRouteEntity> {
        val servers = database.serverDao().existing(channels.values.mapNotNull { it.serverId }.distinct()).toSet()
        return channels.map { (app, channel) ->
            AppRouteEntity(id.value, app, channel.type, channel.serverId?.takeIf { it in servers })
        }
    }

    private suspend fun updateSettings(id: ProfileId, transform: (ProfileSettings) -> ProfileSettings) {
        database.transaction {
            dao.row(id.value)?.let { dao.update(it.copy(settings = transform(it.settings))) }
        }
    }
}
