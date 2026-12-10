package io.github.yulbax.erkin.data.profile

import io.github.yulbax.erkin.data.AppDatabase
import io.github.yulbax.erkin.data.BackupCodec
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.SettingsEntity
import io.github.yulbax.erkin.proxy.LinkParser
import io.github.yulbax.erkin.proxy.ParsedProfile
import io.github.yulbax.erkin.proxy.SubscriptionParser
import io.github.yulbax.erkin.util.AppLog
import io.github.yulbax.erkin.util.readBounded
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.io.Source

enum class ExistingSubscription { ASK, REFRESH, COPY }

interface SubscriptionProfileSource {
    suspend fun fetch(url: String): FetchedSubscription
}

class ProfileRepository(
    private val database: AppDatabase,
    private val profileDao: ProfileDao,
    private val subscriptionSource: SubscriptionProfileSource,
    private val log: AppLog
) {
    val profiles: Flow<List<ProfileEntity>> = profileDao.observeAll()
    val selected: Flow<ProfileEntity?> = profileDao.observeSelected()
    val groups: Flow<List<ServerGroupEntity>> = database.serverGroupDao().observeAll()

    suspend fun add(
        raw: String,
        fileName: String?,
        target: AddTarget,
        existing: ExistingSubscription = ExistingSubscription.ASK
    ): ProfileOperationResult {
        val input = raw.trim()
        val profiles = SubscriptionParser.parseBody(input)
        val fileTitle = fileName?.let(::nameOfFile)
        return when {
            profiles.size == 1 ->
                insert(listOf(fileTitle?.let { profiles.single().copy(name = it) } ?: profiles.single()), target)
            profiles.isEmpty() && input.isHttpUrl() -> addSubscription(input, existing)
            else -> insert(profiles, fileTitle?.let { target.named(it) } ?: target)
        }
    }

    fun readConfigFile(open: () -> Source?): String? = runCatching {
        open()?.use { it.readBounded(MAX_CONFIG_FILE_BYTES) }?.decodeToString()
    }.getOrNull()?.takeIf { it.isNotBlank() }

    suspend fun update(
        profile: ProfileEntity,
        name: String,
        link: String
    ): ProfileOperationResult {
        val trimmedLink = link.trim()
        if (trimmedLink.isNotEmpty() && trimmedLink != profile.link) {
            val parsed = LinkParser.parse(trimmedLink) ?: return ProfileOperationResult.InvalidLink
            reshape {
                profileDao.updateConfig(
                    id = profile.id,
                    name = name.trim().ifBlank { parsed.name },
                    type = parsed.protocol.wire,
                    link = trimmedLink,
                    outboundJson = parsed.proxyJson()
                )
            }
        } else {
            reshape { profileDao.updateName(profile.id, name.trim().ifBlank { profile.name }) }
        }
        return ProfileOperationResult.Success()
    }

    private suspend fun addSubscription(url: String, existing: ExistingSubscription): ProfileOperationResult {
        val copies = database.serverGroupDao().findAll(url)
        return when {
            copies.isEmpty() || existing == ExistingSubscription.COPY -> fetchInto(url, addCopy = true)
            existing == ExistingSubscription.REFRESH -> fetchInto(url, addCopy = false)
            else -> ProfileOperationResult.SubscriptionExists(url)
        }
    }

    suspend fun refreshSubscription(id: Long): ProfileOperationResult {
        val subscription = database.serverGroupDao().get(id)?.kind as? GroupKind.Subscription
            ?: return ProfileOperationResult.Success(affected = 0)
        return fetchInto(subscription.url, addCopy = false)
    }

    suspend fun changeSubscriptionUrl(id: Long, url: String): ProfileOperationResult {
        val groups = database.serverGroupDao()
        val stored = groups.get(id)?.kind as? GroupKind.Subscription ?: return ProfileOperationResult.Success(affected = 0)
        val fresh = url.trim()
        if (!fresh.isHttpUrl() || fresh.any(Char::isWhitespace)) return ProfileOperationResult.InvalidLink
        if (fresh == stored.url) return ProfileOperationResult.Success(affected = 0)
        if (groups.findAll(fresh).isNotEmpty()) return ProfileOperationResult.SubscriptionExists(fresh)
        val fetched = fetchSubscription(fresh)
        if (fetched !is FetchResult.Success) return fetched.toOperationResult()
        if (fetched.subscription.profiles.isEmpty()) return ProfileOperationResult.EmptySubscription
        return reshape {
            val current = groups.get(id) ?: return@reshape ProfileOperationResult.Success(affected = 0)
            groups.update(current.copy(url = fresh))
            sync(id, fetched.subscription)
        }
    }

    private suspend fun fetchInto(url: String, addCopy: Boolean): ProfileOperationResult {
        val fetched = fetchSubscription(url)
        if (fetched !is FetchResult.Success) return fetched.toOperationResult()
        if (fetched.subscription.profiles.isEmpty()) return ProfileOperationResult.EmptySubscription
        return reshape {
            val groups = database.serverGroupDao()
            val copies = groups.findAll(url)
            val added = if (addCopy) groups.insert(ServerGroupEntity(url = url, name = copyName(copies))) else null
            (copies.map { it.id } + listOfNotNull(added))
                .map { sync(it, fetched.subscription) }
                .reduce(ProfileOperationResult.SubscriptionSynced::plus)
        }
    }

    private fun copyName(copies: List<ServerGroupEntity>): String? =
        copies.firstOrNull()?.let { "${it.displayName} ${copies.size + 1}" }

    suspend fun renameGroup(id: Long, name: String) {
        val groups = database.serverGroupDao()
        val group = groups.get(id) ?: return
        val trimmed = name.trim().takeIf { it.isNotEmpty() }
        if (trimmed == null && group.kind == GroupKind.Local) return
        reshape { groups.rename(id, trimmed) }
    }

    suspend fun moveToGroup(ids: Collection<Long>, target: GroupTarget) {
        reshape {
            val groups = database.serverGroupDao()
            val stored = groups.getAll().associateBy { it.id }
            val all = profileDao.getAll()
            val moving = all.filter { it.id in ids && it.canJoinGroup(it.groupId?.let(stored::get)) }
            if (moving.isEmpty()) return@reshape
            val groupId = when (target) {
                is GroupTarget.New -> groups.insert(ServerGroupEntity(name = target.name.trim()))
                is GroupTarget.Existing -> target.id.takeIf { stored[it]?.kind?.acceptsServers == true } ?: return@reshape
            }
            val movingIds = moving.mapTo(HashSet()) { it.id }
            profileDao.moveToGroup(movingIds.toList(), groupId)
            val rest = all.filterNot { it.id in movingIds }
            val anchor = rest.indexOfLast { it.groupId == groupId }.takeIf { it >= 0 }?.plus(1)
                ?: all.indexOfFirst { it.id in movingIds }
            profileDao.reorder(rest.take(anchor).map { it.id } + moving.map { it.id } + rest.drop(anchor).map { it.id })
        }
    }

    suspend fun copyToNewGroup(ids: Collection<Long>) {
        reshape {
            val groups = database.serverGroupDao()
            val all = profileDao.getAll()
            val source = all.filter { it.id in ids }.map { it.groupId }.distinct().singleOrNull()?.let { groups.get(it) }
            val url = source?.url ?: return@reshape
            val members = all.filter { it.groupId == source.id }
            val copyId = groups.insert(source.copy(id = 0, name = copyName(groups.findAll(url)), currentId = null))
            val copied = profileDao.insertAll(
                members.map { it.copy(id = 0, groupId = copyId, selected = false, hidden = it.id !in ids) }
            )
            val order = all.map { it.id }
            val after = all.indexOfLast { it.groupId == source.id } + 1
            profileDao.reorder(order.take(after) + copied + order.drop(after))
        }
    }

    suspend fun removeFromGroup(ids: Collection<Long>) {
        reshape {
            val stored = database.serverGroupDao().getAll().associateBy { it.id }
            val all = profileDao.getAll()
            val leaving = all.filter { profile ->
                profile.id in ids && profile.groupId?.let(stored::get)?.kind?.acceptsServers == true
            }
            if (leaving.isEmpty()) return@reshape
            val leavingIds = leaving.mapTo(HashSet()) { it.id }
            profileDao.moveToGroup(leavingIds.toList(), null)
            val lastStaying = all.filterNot { it.id in leavingIds }.filter { it.groupId != null }
                .associate { it.groupId to it.id }
            val leftBehind = leaving.groupBy { it.groupId }
            val order = all.flatMap { profile ->
                when {
                    profile.id in leavingIds -> if (lastStaying[profile.groupId] == null) listOf(profile.id) else emptyList()
                    lastStaying[profile.groupId] == profile.id -> listOf(profile.id) + leftBehind[profile.groupId].orEmpty().map { it.id }
                    else -> listOf(profile.id)
                }
            }
            profileDao.reorder(order)
        }
    }

    suspend fun setSubscriptionRulesEnabled(groupId: Long, enabled: Boolean) {
        database.serverGroupDao().setRulesEnabled(groupId, enabled)
    }

    suspend fun dissolveGroup(id: Long) {
        reshape {
            val groups = database.serverGroupDao()
            if (groups.get(id)?.kind != GroupKind.Local) return@reshape
            profileDao.moveToGroup(profileDao.getAll().filter { it.groupId == id }.map { it.id }, null)
            groups.delete(id)
        }
    }

    private suspend fun sync(groupId: Long, subscription: FetchedSubscription): ProfileOperationResult.SubscriptionSynced {
        val subscriptions = database.serverGroupDao()
        val stored = checkNotNull(subscriptions.get(groupId))
        val all = profileDao.getAll()
        val members = all.filter { it.isLink && it.groupId == stored.id }
        val unmatched = members.toMutableList()
        val matches = arrayOfNulls<ProfileEntity>(subscription.profiles.size)
        subscription.profiles.forEachIndexed { index, fresh ->
            val key = fresh.link.serverKey()
            unmatched.firstOrNull { it.link.serverKey() == key }?.let {
                matches[index] = it
                unmatched -= it
            }
        }
        subscription.profiles.forEachIndexed { index, fresh ->
            if (matches[index] != null) return@forEachIndexed
            val sameName = subscription.profiles.indices.count { matches[it] == null && subscription.profiles[it].name == fresh.name }
            val candidate = unmatched.singleOrNull { it.name == fresh.name }
            if (sameName == 1 && candidate != null) {
                matches[index] = candidate
                unmatched -= candidate
            }
        }

        var updated = 0
        val orderedIds = subscription.profiles.mapIndexed { index, fresh ->
            val match = matches[index]
            if (match == null) {
                profileDao.append(fresh.toEntity(stored.id))
            } else {
                val descriptor = fresh.proxyJson()
                if (match.link != fresh.link || match.outboundJson != descriptor || match.type != fresh.protocol.wire) {
                    profileDao.updateConfig(match.id, match.name, fresh.protocol.wire, fresh.link, descriptor)
                    updated++
                }
                match.id
            }
        }
        val chained = all.mapNotNull { (it.kind as? ServerKind.Chain)?.chain }
        val (kept, stale) = unmatched.partition { profile -> profile.selected || chained.any { it.uses(profile.id) } }
        profileDao.deleteMany(stale)
        clearServers(stale)

        val listed = orderedIds + kept.map { it.id }
        val groupIds = if (keepsOwnOrder()) {
            val memberIds = members.mapTo(LinkedHashSet()) { it.id }
            memberIds.filter { it in listed } + listed.filterNot { it in memberIds }
        } else {
            listed
        }
        val others = profileDao.getAll().map { it.id }.filterNot { it in groupIds }
        val anchor = all.indexOfFirst { it.groupId == stored.id }
            .let { first -> if (first < 0) others.size else all.take(first).count { it.id in others } }
        profileDao.reorder(others.take(anchor) + groupIds + others.drop(anchor))
        pickSelection(preferredId = orderedIds.firstOrNull())

        val usage = subscription.info.usage
        subscriptions.update(
            stored.copy(
                title = subscription.info.title,
                upload = usage?.upload,
                download = usage?.download,
                total = usage?.total,
                expire = usage?.expire,
                supportUrl = subscription.info.notes.supportUrl,
                pageUrl = subscription.info.notes.pageUrl,
                announce = subscription.info.notes.announce,
                updateHours = subscription.info.notes.updateHours,
                rules = subscription.rules?.encode(),
                updatedAt = Clock.System.now().toEpochMilliseconds()
            )
        )
        return ProfileOperationResult.SubscriptionSynced(
            added = matches.count { it == null },
            updated = updated,
            removed = stale.size,
            selectedDropped = kept.any { it.selected }
        )
    }

    suspend fun reorder(ids: List<Long>) {
        profileDao.reorder(ids)
    }

    suspend fun reorderChains(ids: List<Long>) {
        profileDao.reorderChains(ids)
    }

    private suspend fun serverSort(): ServerSort = (database.settingsDao().getSettings() ?: SettingsEntity()).serverSort()

    private suspend fun keepsOwnOrder(): Boolean = serverSort() != ServerSort.MANUAL

    suspend fun applySort() = reshape {}

    suspend fun select(profile: ProfileEntity) {
        change {
            profileDao.selectExclusive(profile.id)
            profile.groupId?.let { database.serverGroupDao().setWholeGroup(it, false) }
        }
    }

    suspend fun selectGroup(groupId: Long) {
        change { selectShownServer(groupId) }
    }

    suspend fun selectWholeGroup(groupId: Long) {
        change {
            if (selectShownServer(groupId)) database.serverGroupDao().setWholeGroup(groupId, true)
        }
    }

    private suspend fun selectShownServer(groupId: Long): Boolean {
        val group = database.serverGroupDao().get(groupId) ?: return false
        val shown = profileDao.getAll().filter { it.groupId == groupId }.offered().ifEmpty { return false }
        profileDao.selectExclusive(shown.shownServer(group.currentId).id)
        return true
    }

    suspend fun saveChain(existing: ProfileEntity?, name: String, chain: ProxyChain): Boolean {
        val servers = profileDao.getAll().filter { it.isLink }.associateBy { it.id }
        if (!chain.isValid || chain.serverIds.any { it !in servers }) return false
        val hopNames = chain.hops.map { hop ->
            when (hop) {
                ChainEntry.ByeDpi -> CHAIN_BYEDPI_NAME
                is ChainEntry.Server -> servers.getValue(hop.profileId).name
            }
        }
        val title = name.trim().ifBlank { (hopNames + servers.getValue(chain.exitId).name).joinToString(" → ") }
        reshape {
            if (existing == null) {
                val id = profileDao.appendChain(
                    ProfileEntity(name = title, type = ProxyChain.TYPE, link = "", outboundJson = chain.encode())
                )
                pickSelection(preferredId = id)
            } else {
                profileDao.updateConfig(existing.id, title, ProxyChain.TYPE, "", chain.encode())
            }
        }
        return true
    }

    suspend fun delete(profiles: List<ProfileEntity>) {
        change {
            val ids = profiles.mapTo(HashSet()) { it.id }
            val orphanedChains = profileDao.getAll().filter { profile ->
                profile.id !in ids && (profile.kind as? ServerKind.Chain)?.chain?.let { chain -> ids.any(chain::uses) } == true
            }
            profileDao.deleteMany(profiles + orphanedChains)
            clearServers(profiles + orphanedChains)
            pickSelection()
            if (profileDao.getAll().isEmpty()) {
                database.appDao().reassignConnectionType(ConnectionType.VPN, ConnectionType.DIRECT)
            }
        }
    }

    suspend fun setHidden(ids: Collection<Long>, hidden: Boolean) {
        reshape {
            val groups = database.serverGroupDao().getAll().associateBy { it.id }
            val all = profileDao.getAll()
            val changing = all.filter { it.id in ids && it.hidden != hidden && it.groupId?.let(groups::get)?.hidesServers == true }
            if (changing.isEmpty()) return@reshape
            val changingIds = changing.mapTo(HashSet()) { it.id }
            profileDao.setHidden(changingIds.toList(), hidden)
            val selected = all.firstOrNull { it.selected }
            if (hidden && selected != null && selected.id in changingIds) {
                val visible = all.filter { !it.hidden && it.id !in changingIds }
                (visible.firstOrNull { it.groupId == selected.groupId } ?: visible.firstOrNull())?.let { profileDao.selectExclusive(it.id) }
            }
        }
    }

    suspend fun unbindServers(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        database.transaction { clearServerIds(ids.toList()) }
    }

    private suspend fun clearServers(profiles: List<ProfileEntity>) = clearServerIds(profiles.map { it.id })

    private suspend fun clearServerIds(ids: List<Long>) {
        database.appDao().clearServers(ids)
        database.routingRuleDao().clearServers(ids)
    }

    suspend fun refreshDescriptors() {
        val rebuilt = mutableListOf<Long>()
        val unparseable = mutableListOf<Long>()
        database.transaction {
            profileDao.getAll().filter { it.isLink }.forEach { profile ->
                val parsed = LinkParser.parse(profile.link)
                if (parsed == null) {
                    unparseable += profile.id
                    return@forEach
                }
                val descriptor = parsed.proxyJson()
                if (descriptor == profile.outboundJson && parsed.protocol.wire == profile.type) return@forEach
                profileDao.updateConfig(
                    id = profile.id,
                    name = profile.name,
                    type = parsed.protocol.wire,
                    link = profile.link,
                    outboundJson = descriptor
                )
                rebuilt += profile.id
            }
        }
        if (rebuilt.isNotEmpty()) log.i(TAG, "descriptors rebuilt for profiles $rebuilt")
        if (unparseable.isNotEmpty()) {
            log.w(TAG, "profiles $unparseable keep a stale descriptor: their link no longer parses")
        }
    }

    suspend fun profileDiagnostics(): List<String> = profileDao.getAll().map { profile ->
        when (profile.kind) {
            is ServerKind.Chain -> return@map "id=${profile.id} type=chain chain=${profile.outboundJson} selected=${profile.selected}"
            is ServerKind.Link -> Unit
        }
        val parsed = LinkParser.parse(profile.link)
        buildString {
            append("id=").append(profile.id)
            append(" type=").append(profile.type)
            if (profile.protocol == null) append(" (unknown to this build)")
            append(" parses=").append(parsed != null)
            if (parsed != null) append(" fresh=").append(parsed.proxyJson() == profile.outboundJson)
            append(" selected=").append(profile.selected)
            append(" group=").append(profile.groupId != null)
        }
    }

    suspend fun ensureSelection(preferredId: Long? = null) {
        pickSelection(preferredId)
        settleGroups()
    }

    private suspend fun <T> change(block: suspend () -> T): T = database.transaction { block().also { settleGroups() } }

    private suspend fun <T> reshape(block: suspend () -> T): T = change { block().also { settleOrder() } }

    private suspend fun settleOrder() {
        if (serverSort() != ServerSort.NAME) return
        val all = profileDao.getAll()
        val order = ServerTree(all, database.serverGroupDao().getAll().associateBy { it.id }).orderedByName()
        if (order != all.map { it.id }) profileDao.reorder(order)
    }

    private suspend fun settleGroups() {
        val groups = database.serverGroupDao()
        groups.deleteEmpty()
        groups.syncRemembered()
    }

    private suspend fun pickSelection(preferredId: Long? = null) {
        if (profileDao.getSelected() != null) return
        val id = preferredId ?: firstRowServer()?.id ?: return
        profileDao.selectExclusive(id)
    }

    private suspend fun firstRowServer(): ProfileEntity? {
        val all = profileDao.getAll()
        val first = all.firstOrNull() ?: return null
        val group = first.groupId?.let { database.serverGroupDao().get(it) } ?: return first
        return all.filter { it.groupId == group.id }.shownServer(group.currentId)
    }

    private fun AddTarget.named(name: String): AddTarget = when (this) {
        is AddTarget.Main -> AddTarget.Main(newGroupName = name)
        is AddTarget.Group -> this
    }

    private suspend fun insert(profiles: List<ParsedProfile>, target: AddTarget): ProfileOperationResult {
        if (profiles.isEmpty()) return ProfileOperationResult.InvalidLink
        reshape {
            val groups = database.serverGroupDao()
            val groupId = when (target) {
                is AddTarget.Group -> target.id.takeIf { groups.get(it)?.kind?.acceptsServers == true }
                is AddTarget.Main -> if (profiles.size > 1) groups.insert(ServerGroupEntity(name = target.newGroupName)) else null
            }
            val ids = profileDao.appendAll(profiles.map { it.toEntity(groupId) })
            pickSelection(preferredId = ids.firstOrNull())
        }
        return ProfileOperationResult.Success(affected = profiles.size)
    }

    private suspend fun fetchSubscription(url: String): FetchResult = try {
        FetchResult.Success(subscriptionSource.fetch(url))
    } catch (error: CancellationException) {
        throw error
    } catch (error: SubscriptionRefusedException) {
        FetchResult.Refused(error.refusal)
    } catch (error: Exception) {
        FetchResult.Failed(error)
    }

    private fun ParsedProfile.toEntity(groupId: Long? = null) = ProfileEntity(
        name = name,
        type = protocol.wire,
        link = link,
        outboundJson = proxyJson(),
        groupId = groupId
    )

    private companion object {
        const val TAG = "ProfileRepository"
        const val CHAIN_BYEDPI_NAME = "ByeDPI"
        const val MAX_CONFIG_FILE_BYTES = 1L shl 20
    }

    private fun nameOfFile(fileName: String): String? {
        val name = fileName.trim()
        val dot = name.lastIndexOf('.')
        return (if (dot > 0) name.substring(0, dot) else name).trim().takeIf { it.isNotEmpty() }
    }

    private fun String.isHttpUrl(): Boolean =
        startsWith("http://", ignoreCase = true) || startsWith("https://", ignoreCase = true)

    private fun String.serverKey(): String = trim().let { if ('\n' in it) it else it.substringBefore('#') }

    private sealed interface FetchResult {
        data class Success(val subscription: FetchedSubscription) : FetchResult
        data class Failed(val cause: Throwable) : FetchResult
        data class Refused(val refusal: SubscriptionRefusal) : FetchResult
    }

    private fun FetchResult.toOperationResult(): ProfileOperationResult = when (this) {
        is FetchResult.Success -> ProfileOperationResult.Success(affected = subscription.profiles.size)
        is FetchResult.Failed -> ProfileOperationResult.FetchFailed(cause)
        is FetchResult.Refused -> ProfileOperationResult.Refused(refusal)
    }
}
