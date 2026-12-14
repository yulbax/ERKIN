package io.github.yulbax.erkin.data

import io.github.yulbax.erkin.data.byedpi.ByeDpiSiteLists
import io.github.yulbax.erkin.data.profile.DeviceIdentitySource
import io.github.yulbax.erkin.data.profile.ProfileRepository
import io.github.yulbax.erkin.data.profile.ServerGroupEntity
import io.github.yulbax.erkin.data.profile.ServerKind
import io.github.yulbax.erkin.data.profile.isLink
import io.github.yulbax.erkin.data.profile.kind
import io.github.yulbax.erkin.data.rules.RoutingRuleEntity
import io.github.yulbax.erkin.data.rules.RuleListEntity
import io.github.yulbax.erkin.vpn.core.RuleLists
import io.github.yulbax.erkin.vpn.core.RuleSetKind
import io.github.yulbax.erkin.proxy.LinkParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.io.Source

data class BackupSelection(
    val settings: Boolean,
    val apps: Boolean,
    val profiles: Boolean,
    val rules: Boolean,
    val hwid: Boolean = false
) {
    companion object {
        fun of(sections: Collection<BackupSection>) = BackupSelection(
            settings = BackupSection.SETTINGS in sections,
            apps = BackupSection.APPS in sections,
            profiles = BackupSection.PROFILES in sections,
            rules = BackupSection.RULES in sections,
            hwid = BackupSection.HWID in sections
        )

        fun defaultFor(offered: Collection<BackupSection>) = of(BackupSection.checkedAmong(offered))
    }
}

enum class BackupSection(private val checkedByDefault: Boolean = true) {
    SETTINGS,
    APPS,
    PROFILES,
    RULES,
    HWID(checkedByDefault = false);

    fun isIn(backup: AppConfigBackup): Boolean = when (this) {
        SETTINGS -> backup.settings != null
        APPS -> backup.apps != null
        PROFILES -> backup.profiles != null
        RULES -> backup.rules != null
        HWID -> backup.hwid != null
    }

    companion object {
        fun offeredBy(backup: AppConfigBackup): List<BackupSection> = entries.filter { it.isIn(backup) }

        fun checkedAmong(offered: Collection<BackupSection>): Set<BackupSection> = offered.filterTo(LinkedHashSet()) { it.checkedByDefault }
    }
}

data class ImportResult(
    val applied: Int = 0,
    val deferred: Int = 0,
    val settingsApplied: Boolean = false,
    val profilesAdded: Int = 0,
    val profilesSkipped: Int = 0,
    val rulesAdded: Int = 0,
    val rulesSkipped: Int = 0,
    val error: String? = null
)

private data class SectionResult(val applied: Int, val skipped: Int)

private data class ProfilesImport(val result: SectionResult, val ids: Map<Long, Long>)

class ConfigBackupRepository(
    private val database: AppDatabase,
    private val profileRepository: ProfileRepository,
    private val siteLists: ByeDpiSiteLists,
    private val deviceIdentity: DeviceIdentitySource,
    private val appsCanBypass: Boolean
) {

    suspend fun export(selection: BackupSelection): String = withContext(Dispatchers.IO) {
        val backup = database.transaction {
            val apps = database.appDao().getAllAppsSnapshot().sortedBy { it.packageName }
            AppConfigBackup(
                version = AppConfigBackup.CURRENT_VERSION,
                apps = if (selection.apps) {
                    apps.associate { it.packageName to it.connectionType.wire }
                } else {
                    null
                },
                appServers = if (selection.apps && selection.profiles) {
                    apps.mapNotNull { app -> app.serverId?.let { app.packageName to it } }.toMap().ifEmpty { null }
                } else {
                    null
                },
                settings = if (selection.settings) {
                    database.settingsDao().getSettings() ?: SettingsEntity()
                } else {
                    null
                },
                siteLists = if (selection.settings) siteLists.backup() else null,
                profiles = if (selection.profiles) {
                    val groups = database.serverGroupDao().getAll().associateBy { it.id }
                    database.profileDao().getAll().map { ProfileBackup.of(it, it.groupId?.let(groups::get)) }
                } else {
                    null
                },
                rules = if (selection.rules) {
                    database.routingRuleDao().getAll().map { rule -> if (selection.profiles) rule else rule.copy(serverId = null) }
                } else {
                    null
                },
                hwid = if (selection.hwid) deviceIdentity.current.hwid else null
            )
        }
        BackupCodec.encode(backup)
    }

    suspend fun inspect(open: () -> Source?): AppConfigBackup? = withContext(Dispatchers.IO) {
        try {
            open()?.use(BackupCodec::read)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    }

    suspend fun apply(backup: AppConfigBackup, selection: BackupSelection): ImportResult =
        withContext(Dispatchers.IO) {
            if (!BackupCodec.isValid(backup)) return@withContext ImportResult(error = "Invalid backup")
            try {
                database.transaction { applyInTransaction(backup.adaptedTo(appsCanBypass), selection) }
                    .also { backup.hwid?.takeIf { selection.hwid }?.let(deviceIdentity::replace) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                ImportResult(error = error.message ?: "Import failed")
            }
        }

    private suspend fun applyInTransaction(
        backup: AppConfigBackup,
        selection: BackupSelection
    ): ImportResult {
        val profiles = backup.profiles?.let { applyProfiles(it, insert = selection.profiles) }
        val apps = backup.apps?.takeIf { selection.apps }?.let { applyApps(it, backup.appServers.orEmpty(), profiles?.ids.orEmpty()) }
        val settings = backup.settings?.takeIf { selection.settings }
        settings?.let { database.settingsDao().upsertSettings(it) }
        backup.siteLists?.takeIf { selection.settings }?.let { siteLists.restoreWithinTransaction(it) }
        val added = profiles?.result?.takeIf { selection.profiles }
        val rules = backup.rules?.takeIf { selection.rules }?.let { applyRules(it, profiles?.ids.orEmpty()) }
        return ImportResult(
            applied = apps?.applied ?: 0,
            deferred = apps?.skipped ?: 0,
            settingsApplied = settings != null,
            profilesAdded = added?.applied ?: 0,
            profilesSkipped = added?.skipped ?: 0,
            rulesAdded = rules?.applied ?: 0,
            rulesSkipped = rules?.skipped ?: 0
        )
    }

    private suspend fun applyApps(apps: Map<String, String>, servers: Map<String, Long>, ids: Map<Long, Long>): SectionResult {
        val appDao = database.appDao()
        val existing = appDao.getAllAppsSnapshot().associateBy { it.packageName }
        val updates = mutableListOf<App>()
        val created = mutableListOf<App>()
        var applied = 0
        for ((packageName, typeWire) in apps) {
            val type = ConnectionType.fromWire(typeWire) ?: continue
            val serverId = servers[packageName]?.let(ids::get)?.takeIf { type == ConnectionType.VPN }
            val app = existing[packageName]
            if (app == null) {
                created.add(App(packageName, name = packageName, isSystemApp = false, connectionType = type, serverId = serverId))
                continue
            }
            if (app.connectionType != type || app.serverId != serverId) {
                updates.add(app.copy(connectionType = type, serverId = serverId))
            }
            applied++
        }
        if (updates.isNotEmpty()) appDao.upsertApps(updates)
        if (created.isNotEmpty()) appDao.addApps(created)
        return SectionResult(applied, created.size)
    }

    private suspend fun applyRules(rules: List<RoutingRuleEntity>, ids: Map<Long, Long>): SectionResult {
        val dao = database.routingRuleDao()
        val existing = dao.getAll().mapTo(HashSet()) { it.identity() }
        var added = 0
        var skipped = 0
        for (rule in rules) {
            if (!existing.add(rule.identity())) {
                skipped++
                continue
            }
            dao.append(rule.copy(id = 0, serverId = rule.serverId?.let(ids::get)))
            rule.toRule()?.let(RuleLists::url)?.let { url ->
                val kind = RuleLists.countryOf(url)?.let { RuleSetKind.IPCIDR.behavior }
                database.ruleListDao().insertIfAbsent(RuleListEntity(source = url, kind = kind))
            }
            added++
        }
        return SectionResult(added, skipped)
    }

    private suspend fun applyProfiles(backups: List<ProfileBackup>, insert: Boolean): ProfilesImport {
        val profileDao = database.profileDao()
        val groupDao = database.serverGroupDao()
        val localGroups = HashMap<Long, Long>()
        val subscriptionGroups = SubscriptionGroups(groupDao.getAll())
        val profiles = backups.map { it to it.toEntity() }
        val stored = profileDao.getAll()
        val existingByLink = stored.filter { it.isLink }.associateTo(HashMap()) { it.link to it.id }
        val existingInGroup = stored.filter { it.isLink && it.groupId != null }
            .associateTo(HashMap()) { (it.groupId to it.link) to it.id }
        val existingChains = stored.mapNotNull { profile ->
            (profile.kind as? ServerKind.Chain)?.chain?.let { it to profile.id }
        }.toMap(HashMap())
        val newIds = HashMap<Long, Long>()
        var importedSelectedId: Long? = null
        var added = 0
        var skipped = 0
        for ((backup, profile) in profiles.filter { (_, it) -> it.isLink }) {
            val subscription = backup.subscriptionKey
            val subscriptionGroupId = subscription?.let(subscriptionGroups::existing)
            val existingId = if (subscription == null) existingByLink[profile.link]
            else subscriptionGroupId?.let { existingInGroup[it to profile.link] }
            val id = if (existingId != null) {
                skipped++
                existingId
            } else if (!insert) {
                continue
            } else {
                val parsed = checkNotNull(LinkParser.parse(profile.link))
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
                profileDao.append(
                    profile.copy(
                        id = 0,
                        type = parsed.protocol.wire,
                        outboundJson = parsed.proxyJson(),
                        selected = false,
                        groupId = groupId
                    )
                ).also {
                    if (subscription == null) existingByLink[profile.link] = it else existingInGroup[groupId to profile.link] = it
                }
            }
            newIds[profile.id] = id
            if (profile.selected) importedSelectedId = id
        }
        for ((_, profile) in profiles) {
            val chain = (profile.kind as? ServerKind.Chain)?.chain ?: continue
            val remapped = chain.remap(newIds)
            val existingId = remapped?.let(existingChains::get)
            if (remapped == null || existingId != null || !insert) {
                existingId?.let { newIds[profile.id] = it }
                skipped++
                continue
            }
            val id = profileDao.appendChain(profile.copy(id = 0, outboundJson = remapped.encode(), selected = false))
            existingChains[remapped] = id
            newIds[profile.id] = id
            if (profile.selected) importedSelectedId = id
            added++
        }
        if (insert) {
            restoreSubscriptionNames(backups, subscriptionGroups)
            restoreRemembered(backups, newIds)
            profileRepository.ensureSelection(preferredId = importedSelectedId)
        }
        return ProfilesImport(SectionResult(added, skipped), newIds)
    }

    private suspend fun restoreSubscriptionNames(backups: List<ProfileBackup>, groups: SubscriptionGroups) {
        val groupDao = database.serverGroupDao()
        backups.mapNotNull { backup -> backup.subscriptionName?.let { name -> backup.subscriptionKey?.let { it to name } } }
            .distinctBy { (key, _) -> key }
            .forEach { (key, name) ->
                groups.resolved(key)?.let { groupDao.get(it) }?.takeIf { it.name == null }?.let { groupDao.rename(it.id, name) }
            }
    }

    private val ProfileBackup.subscriptionKey: SubscriptionKey?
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

    private suspend fun restoreRemembered(backups: List<ProfileBackup>, ids: Map<Long, Long>) {
        val groupDao = database.serverGroupDao()
        val stored = database.profileDao().getAll().associateBy { it.id }
        backups.filter { it.remembered }.forEach { backup ->
            val profile = ids[backup.id]?.let(stored::get) ?: return@forEach
            val group = profile.groupId?.let { groupDao.get(it) } ?: return@forEach
            val remembers = group.currentId?.let(stored::get)?.groupId == group.id
            if (remembers) return@forEach
            groupDao.updateCurrent(group.id, profile.id)
            if (backup.wholeGroup) groupDao.setWholeGroup(group.id, true)
        }
    }

    private fun RoutingRuleEntity.identity() = Triple(type, value, target)
}
