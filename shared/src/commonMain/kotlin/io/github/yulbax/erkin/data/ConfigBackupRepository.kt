package io.github.yulbax.erkin.data

import io.github.yulbax.erkin.data.byedpi.ByeDpiSiteLists
import io.github.yulbax.erkin.data.catalog.CatalogSetEntity
import io.github.yulbax.erkin.data.server.DeviceIdentitySource
import io.github.yulbax.erkin.data.server.ServerRepository
import io.github.yulbax.erkin.data.server.ServerGroupEntity
import io.github.yulbax.erkin.data.server.ServerKind
import io.github.yulbax.erkin.data.server.isLink
import io.github.yulbax.erkin.data.server.kind
import io.github.yulbax.erkin.data.profile.Channel
import io.github.yulbax.erkin.data.profile.MainRoute
import io.github.yulbax.erkin.data.profile.Profile
import io.github.yulbax.erkin.data.profile.ProfileEntity
import io.github.yulbax.erkin.data.profile.ProfileId
import io.github.yulbax.erkin.data.profile.ProfileRepository
import io.github.yulbax.erkin.data.profile.ProfileSettings
import io.github.yulbax.erkin.data.rules.RuleListEntity
import io.github.yulbax.erkin.data.rules.SavedRule
import io.github.yulbax.erkin.vpn.core.RuleLists
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleSetKind
import io.github.yulbax.erkin.proxy.LinkParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.io.Source
import kotlin.time.Clock

data class BackupSelection(
    val profiles: Boolean = false,
    val servers: Boolean = false,
    val settings: Boolean = false,
    val hwid: Boolean = false
) {
    companion object {
        fun of(sections: Collection<BackupSection>) = BackupSelection(
            profiles = BackupSection.PROFILES in sections,
            servers = BackupSection.SERVERS in sections,
            settings = BackupSection.SETTINGS in sections,
            hwid = BackupSection.HWID in sections
        )

        fun defaultFor(offered: Collection<BackupSection>) = of(BackupSection.checkedAmong(offered))
    }
}

enum class BackupSection(private val checkedByDefault: Boolean = true) {
    PROFILES,
    SERVERS,
    SETTINGS,
    HWID(checkedByDefault = false);

    fun isIn(backup: AppConfigBackup): Boolean = when (this) {
        PROFILES -> backup.profiles != null
        SERVERS -> backup.servers != null
        SETTINGS -> backup.settings != null
        HWID -> backup.hwid != null
    }

    companion object {
        fun offeredBy(backup: AppConfigBackup): List<BackupSection> = entries.filter { it.isIn(backup) }

        fun checkedAmong(offered: Collection<BackupSection>): Set<BackupSection> = offered.filterTo(LinkedHashSet()) { it.checkedByDefault }
    }
}

data class ImportResult(
    val profilesAdded: Int = 0,
    val profilesSkipped: Int = 0,
    val serversAdded: Int = 0,
    val serversSkipped: Int = 0,
    val error: String? = null
)

private data class SectionResult(val applied: Int, val skipped: Int)

private class ServersImport(val result: SectionResult, val servers: Map<Long, Long>, val groups: Map<Long, Long>) {
    companion object {
        val NONE = ServersImport(SectionResult(0, 0), emptyMap(), emptyMap())
    }
}

class ConfigBackupRepository(
    private val database: AppDatabase,
    private val profiles: ProfileRepository,
    private val serverRepository: ServerRepository,
    private val siteLists: ByeDpiSiteLists,
    private val deviceIdentity: DeviceIdentitySource,
    private val appsCanBypass: Boolean
) {
    suspend fun export(selection: BackupSelection): String = withContext(Dispatchers.IO) {
        val backup = database.transaction {
            AppConfigBackup(
                version = AppConfigBackup.CURRENT_VERSION,
                profiles = if (selection.profiles) profiles.all().map { backupOf(it, withServers = selection.servers) } else null,
                servers = if (selection.servers) {
                    val groups = database.serverGroupDao().getAll().associateBy { it.id }
                    database.serverDao().getAll().map { ServerBackup.of(it, it.groupId?.let(groups::get)) }
                } else {
                    null
                },
                settings = if (selection.settings) database.settingsDao().getSettings() ?: SettingsEntity() else null,
                siteLists = if (selection.settings) siteLists.backup() else null,
                hwid = if (selection.hwid) deviceIdentity.current.hwid else null
            )
        }
        BackupCodec.encode(backup)
    }

    private fun backupOf(profile: Profile, withServers: Boolean) = ProfileBackup(
        uid = profile.uid,
        name = profile.name,
        active = profile.active,
        mainServer = (profile.main as? MainRoute.Server)?.id?.takeIf { withServers },
        mainGroup = (profile.main as? MainRoute.WholeGroup)?.groupId?.takeIf { withServers },
        settings = ProfileSettings.of(profile),
        apps = profile.channels.mapValues { it.value.type.wire },
        appServers = if (withServers) profile.channels.mapNotNull { (app, channel) -> channel.serverId?.let { app to it } }.toMap() else emptyMap(),
        explicitApps = profile.inherits,
        rules = profile.rules.map { saved -> RuleBackup.of(saved.rule).let { if (withServers) it else it.copy(serverId = null) } }
    )

    suspend fun inspect(open: () -> Source?): AppConfigBackup? = withContext(Dispatchers.IO) {
        try {
            open()?.use { BackupCodec.read(it, appsCanBypass) }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    }

    suspend fun apply(backup: AppConfigBackup, selection: BackupSelection, activate: Boolean = false): ImportResult =
        withContext(Dispatchers.IO) {
            if (!BackupCodec.isValid(backup)) return@withContext ImportResult(error = "Invalid backup")
            try {
                database.transaction { applyInTransaction(backup, selection, activate) }
                    .also { backup.hwid?.takeIf { selection.hwid }?.let(deviceIdentity::replace) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                ImportResult(error = error.message ?: "Import failed")
            }
        }

    private suspend fun applyInTransaction(backup: AppConfigBackup, selection: BackupSelection, activate: Boolean): ImportResult {
        val servers = backup.servers?.let { applyServers(it, insert = selection.servers) } ?: ServersImport.NONE
        if (selection.settings) {
            backup.settings?.let { database.settingsDao().upsertSettings(it) }
            backup.siteLists?.let { siteLists.restoreWithinTransaction(it) }
        }
        val added = backup.profiles?.takeIf { selection.profiles }?.let { addProfiles(it, servers, activate) }
        serverRepository.settle()
        return ImportResult(
            profilesAdded = added?.applied ?: 0,
            profilesSkipped = added?.skipped ?: 0,
            serversAdded = if (selection.servers) servers.result.applied else 0,
            serversSkipped = if (selection.servers) servers.result.skipped else 0
        )
    }

    private suspend fun addProfiles(backups: List<ProfileBackup>, imported: ServersImport, activate: Boolean): SectionResult {
        val stored = profiles.all()
        val current = stored.first { it.active }
        val clean = stored.singleOrNull()?.takeIf { it.isUntouched(profiles.platform) }
        val matched = HashSet<ProfileId>()
        val added = mutableListOf<ProfileId>()
        var chosen: ProfileId? = null
        for (backup in backups) {
            val incoming = backup.importedWith(imported)
            val same = stored.firstOrNull { it.holdsTheSameAs(incoming) }
            val id = same?.id?.also(matched::add) ?: add(
                if (incoming.main == MainRoute.None) incoming.copy(main = current.main) else incoming,
                taken = stored.any { it.uid == incoming.uid }
            ).also(added::add)
            if (backup.active) chosen = id
        }
        if (activate || clean != null) (chosen ?: added.firstOrNull())?.let { profiles.activate(it) }
        if (clean != null && clean.id !in matched && added.isNotEmpty()) profiles.delete(clean.id)
        return SectionResult(added.size, backups.size - added.size)
    }

    private fun ProfileBackup.importedWith(imported: ServersImport): Profile {
        val platform = profiles.platform
        val newApps = settings.newApps(platform.newApps)
        val channels = apps.mapNotNull { (app, wire) ->
            val type = ConnectionType.fromWire(wire) ?: return@mapNotNull null
            app to Channel(type, appServers[app]?.let(imported.servers::get)?.takeIf { type == ConnectionType.VPN })
        }.toMap()
        return Profile(
            id = ProfileId(0),
            uid = uid,
            name = name,
            active = false,
            main = mainGroup?.let(imported.groups::get)?.let(MainRoute::WholeGroup)
                ?: mainServer?.let(imported.servers::get)?.let(MainRoute::Server)
                ?: MainRoute.None,
            newApps = newApps,
            channels = platform.imported(channels, newApps, explicitApps),
            rules = rules.mapNotNull { it.toRule() }.map { rule -> SavedRule(0, rule.copy(serverId = rule.serverId?.let(imported.servers::get))) },
            byeDpiArgs = settings.byeDpiArgs,
            network = settings.network(),
            inherits = platform.inherits
        )
    }

    private suspend fun add(profile: Profile, taken: Boolean): ProfileId {
        database.appDao().insertMissing(profile.channels.keys.map { AppEntity(it, name = it, isSystemApp = false) })
        val conditions = profile.rules.flatMap { it.rule.conditions }
        conditions.mapNotNull(RuleLists::url).distinct().forEach { url ->
            database.ruleListDao().insertIfAbsent(RuleListEntity(source = url))
        }
        conditions.filter { it.match == RuleMatch.CATALOG }.map { it.value }.distinct().forEach { id ->
            database.catalogSetDao().insertIfAbsent(CatalogSetEntity(id, Clock.System.now().toEpochMilliseconds()))
        }
        return profiles.add(if (taken) profile.copy(uid = ProfileEntity.newUid()) else profile)
    }

    private suspend fun applyServers(backups: List<ServerBackup>, insert: Boolean): ServersImport {
        val serverDao = database.serverDao()
        val groupDao = database.serverGroupDao()
        val localGroups = HashMap<Long, Long>()
        val subscriptionGroups = SubscriptionGroups(groupDao.getAll())
        val servers = backups.map { it to it.toEntity() }
        val stored = serverDao.getAll()
        val existingByLink = stored.filter { it.isLink }.associateTo(HashMap()) { it.link to it.id }
        val existingInGroup = stored.filter { it.isLink && it.groupId != null }
            .associateTo(HashMap()) { (it.groupId to it.link) to it.id }
        val existingChains = stored.mapNotNull { server ->
            (server.kind as? ServerKind.Chain)?.chain?.let { it to server.id }
        }.toMap(HashMap())
        val newIds = HashMap<Long, Long>()
        var added = 0
        var skipped = 0
        for ((backup, server) in servers.filter { (_, it) -> it.isLink }) {
            val subscription = backup.subscriptionKey
            val subscriptionGroupId = subscription?.let(subscriptionGroups::existing)
            val existingId = if (subscription == null) existingByLink[server.link]
            else subscriptionGroupId?.let { existingInGroup[it to server.link] }
            val id = if (existingId != null) {
                skipped++
                existingId
            } else if (!insert) {
                continue
            } else {
                val parsed = checkNotNull(LinkParser.parse(server.link))
                added++
                val groupId = if (subscription != null) {
                    subscriptionGroupId ?: subscriptionGroups.create(subscription) {
                        groupDao.insert(ServerGroupEntity(url = subscription.url))
                    }
                } else {
                    backup.groupId?.let { original ->
                        localGroups.getOrPut(original) { groupDao.insert(ServerGroupEntity(name = backup.subscriptionName)) }
                    }
                }
                serverDao.append(
                    server.copy(
                        id = 0,
                        type = parsed.protocol.wire,
                        outboundJson = parsed.proxyJson(),
                        groupId = groupId
                    )
                ).also {
                    if (subscription == null) existingByLink[server.link] = it else existingInGroup[groupId to server.link] = it
                }
            }
            newIds[server.id] = id
        }
        for ((_, server) in servers) {
            val chain = (server.kind as? ServerKind.Chain)?.chain ?: continue
            val remapped = chain.remap(newIds)
            val existingId = remapped?.let(existingChains::get)
            if (remapped == null || existingId != null || !insert) {
                existingId?.let { newIds[server.id] = it }
                skipped++
                continue
            }
            val id = serverDao.appendChain(server.copy(id = 0, outboundJson = remapped.encode()))
            existingChains[remapped] = id
            newIds[server.id] = id
            added++
        }
        if (insert) {
            restoreSubscriptionNames(backups, subscriptionGroups)
            restoreRemembered(backups, newIds)
        }
        val groupOf = serverDao.getAll().associate { it.id to it.groupId }
        val newGroups = backups.mapNotNull { backup ->
            val group = newIds[backup.id]?.let(groupOf::get) ?: return@mapNotNull null
            backup.groupId?.let { it to group }
        }.toMap()
        return ServersImport(SectionResult(added, skipped), newIds, newGroups)
    }

    private suspend fun restoreSubscriptionNames(backups: List<ServerBackup>, groups: SubscriptionGroups) {
        val groupDao = database.serverGroupDao()
        backups.mapNotNull { backup -> backup.subscriptionName?.let { name -> backup.subscriptionKey?.let { it to name } } }
            .distinctBy { (key, _) -> key }
            .forEach { (key, name) ->
                groups.resolved(key)?.let { groupDao.get(it) }?.takeIf { it.name == null }?.let { groupDao.rename(it.id, name) }
            }
    }

    private val ServerBackup.subscriptionKey: SubscriptionKey?
        get() = subscriptionUrl.takeIf { it.isNotBlank() }?.let { SubscriptionKey(it, groupId) }

    private data class SubscriptionKey(val url: String, val backupGroupId: Long?)

    private class SubscriptionGroups(stored: List<ServerGroupEntity>) {
        private val unclaimed = stored.mapNotNull { group -> group.url?.let { it to group.id } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, ids) -> ArrayDeque(ids) }
        private val claimed = HashMap<SubscriptionKey, Long?>()

        fun existing(key: SubscriptionKey): Long? =
            if (key in claimed) claimed[key] else unclaimed[key.url]?.removeFirstOrNull().also { claimed[key] = it }

        suspend fun create(key: SubscriptionKey, insert: suspend () -> Long): Long = insert().also { claimed[key] = it }

        fun resolved(key: SubscriptionKey): Long? = claimed[key]
    }

    private suspend fun restoreRemembered(backups: List<ServerBackup>, ids: Map<Long, Long>) {
        val groupDao = database.serverGroupDao()
        val stored = database.serverDao().getAll().associateBy { it.id }
        backups.filter { it.remembered }.forEach { backup ->
            val server = ids[backup.id]?.let(stored::get) ?: return@forEach
            val group = server.groupId?.let { groupDao.get(it) } ?: return@forEach
            val remembers = group.currentId?.let(stored::get)?.groupId == group.id
            if (remembers) return@forEach
            groupDao.updateCurrent(group.id, server.id)
            if (backup.wholeGroup) groupDao.setWholeGroup(group.id, true)
        }
    }
}
