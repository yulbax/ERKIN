package io.github.yulbax.erkin.data.server

import io.github.yulbax.erkin.data.AppDatabase
import io.github.yulbax.erkin.data.BackupCodec
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.SettingsEntity
import io.github.yulbax.erkin.data.profile.MainRoute
import io.github.yulbax.erkin.data.profile.ProfileId
import io.github.yulbax.erkin.proxy.LinkParser
import io.github.yulbax.erkin.proxy.ParsedServer
import io.github.yulbax.erkin.proxy.SubscriptionParser
import io.github.yulbax.erkin.util.AppLog
import io.github.yulbax.erkin.util.readBounded
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.io.Source

enum class ExistingSubscription { ASK, REFRESH, COPY }

interface SubscriptionServerSource {
    suspend fun fetch(url: String): FetchedSubscription
}

class ServerRepository(
    private val database: AppDatabase,
    private val serverDao: ServerDao,
    private val subscriptionSource: SubscriptionServerSource,
    private val log: AppLog
) {
    val servers: Flow<List<ServerEntity>> = serverDao.observeAll()
    val groups: Flow<List<ServerGroupEntity>> = database.serverGroupDao().observeAll()
    private val profileDao = database.profileDao()

    suspend fun add(
        raw: String,
        fileName: String?,
        target: AddTarget,
        existing: ExistingSubscription = ExistingSubscription.ASK
    ): ServerOperationResult {
        val input = raw.trim()
        val servers = SubscriptionParser.parseBody(input)
        val fileTitle = fileName?.let(::nameOfFile)
        return when {
            servers.size == 1 ->
                insert(listOf(fileTitle?.let { servers.single().copy(name = it) } ?: servers.single()), target)
            servers.isEmpty() && input.isHttpUrl() -> addSubscription(input, existing)
            else -> insert(servers, fileTitle?.let { target.named(it) } ?: target)
        }
    }

    fun readConfigFile(open: () -> Source?): String? = runCatching {
        open()?.use { it.readBounded(MAX_CONFIG_FILE_BYTES) }?.decodeToString()
    }.getOrNull()?.takeIf { it.isNotBlank() }

    suspend fun update(
        server: ServerEntity,
        name: String,
        link: String
    ): ServerOperationResult {
        val trimmedLink = link.trim()
        if (trimmedLink.isNotEmpty() && trimmedLink != server.link) {
            val parsed = LinkParser.parse(trimmedLink) ?: return ServerOperationResult.InvalidLink
            reshape {
                serverDao.updateConfig(
                    id = server.id,
                    name = name.trim().ifBlank { parsed.name },
                    type = parsed.protocol.wire,
                    link = trimmedLink,
                    outboundJson = parsed.proxyJson()
                )
            }
        } else {
            reshape { serverDao.updateName(server.id, name.trim().ifBlank { server.name }) }
        }
        return ServerOperationResult.Success()
    }

    private suspend fun addSubscription(url: String, existing: ExistingSubscription): ServerOperationResult {
        val copies = database.serverGroupDao().findAll(url)
        return when {
            copies.isEmpty() || existing == ExistingSubscription.COPY -> fetchInto(url, addCopy = true)
            existing == ExistingSubscription.REFRESH -> fetchInto(url, addCopy = false)
            else -> ServerOperationResult.SubscriptionExists(url)
        }
    }

    suspend fun refreshSubscription(id: Long): ServerOperationResult {
        val subscription = database.serverGroupDao().get(id)?.kind as? GroupKind.Subscription
            ?: return ServerOperationResult.Success(affected = 0)
        return fetchInto(subscription.url, addCopy = false)
    }

    suspend fun changeSubscriptionUrl(id: Long, url: String): ServerOperationResult {
        val groups = database.serverGroupDao()
        val stored = groups.get(id)?.kind as? GroupKind.Subscription ?: return ServerOperationResult.Success(affected = 0)
        val fresh = url.trim()
        if (!fresh.isHttpUrl() || fresh.any(Char::isWhitespace)) return ServerOperationResult.InvalidLink
        if (fresh == stored.url) return ServerOperationResult.Success(affected = 0)
        if (groups.findAll(fresh).isNotEmpty()) return ServerOperationResult.SubscriptionExists(fresh)
        val fetched = fetchSubscription(fresh)
        if (fetched !is FetchResult.Success) return fetched.toOperationResult()
        if (fetched.subscription.servers.isEmpty()) return ServerOperationResult.EmptySubscription
        return reshape {
            val current = groups.get(id) ?: return@reshape ServerOperationResult.Success(affected = 0)
            groups.update(current.copy(url = fresh))
            sync(id, fetched.subscription)
        }
    }

    private suspend fun fetchInto(url: String, addCopy: Boolean): ServerOperationResult {
        val fetched = fetchSubscription(url)
        if (fetched !is FetchResult.Success) return fetched.toOperationResult()
        if (fetched.subscription.servers.isEmpty()) return ServerOperationResult.EmptySubscription
        return reshape {
            val groups = database.serverGroupDao()
            val copies = groups.findAll(url)
            val added = if (addCopy) groups.insert(ServerGroupEntity(url = url, name = copyName(copies))) else null
            (copies.map { it.id } + listOfNotNull(added))
                .map { sync(it, fetched.subscription) }
                .reduce(ServerOperationResult.SubscriptionSynced::plus)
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
            val all = serverDao.getAll()
            val moving = all.filter { it.id in ids && it.canJoinGroup(it.groupId?.let(stored::get)) }
            if (moving.isEmpty()) return@reshape
            val groupId = when (target) {
                is GroupTarget.New -> groups.insert(ServerGroupEntity(name = target.name.trim()))
                is GroupTarget.Existing -> target.id.takeIf { stored[it]?.kind?.acceptsServers == true } ?: return@reshape
            }
            val movingIds = moving.mapTo(HashSet()) { it.id }
            serverDao.moveToGroup(movingIds.toList(), groupId)
            val rest = all.filterNot { it.id in movingIds }
            val anchor = rest.indexOfLast { it.groupId == groupId }.takeIf { it >= 0 }?.plus(1)
                ?: all.indexOfFirst { it.id in movingIds }
            serverDao.reorder(rest.take(anchor).map { it.id } + moving.map { it.id } + rest.drop(anchor).map { it.id })
        }
    }

    suspend fun copyToNewGroup(ids: Collection<Long>) {
        reshape {
            val groups = database.serverGroupDao()
            val all = serverDao.getAll()
            val source = all.filter { it.id in ids }.map { it.groupId }.distinct().singleOrNull()?.let { groups.get(it) }
            val url = source?.url ?: return@reshape
            val members = all.filter { it.groupId == source.id }
            val copyId = groups.insert(source.copy(id = 0, name = copyName(groups.findAll(url)), currentId = null))
            val copied = serverDao.insertAll(
                members.map { it.copy(id = 0, groupId = copyId, hidden = it.id !in ids) }
            )
            val order = all.map { it.id }
            val after = all.indexOfLast { it.groupId == source.id } + 1
            serverDao.reorder(order.take(after) + copied + order.drop(after))
        }
    }

    suspend fun removeFromGroup(ids: Collection<Long>) {
        reshape {
            val stored = database.serverGroupDao().getAll().associateBy { it.id }
            val all = serverDao.getAll()
            val leaving = all.filter { server ->
                server.id in ids && server.groupId?.let(stored::get)?.kind?.acceptsServers == true
            }
            if (leaving.isEmpty()) return@reshape
            val leavingIds = leaving.mapTo(HashSet()) { it.id }
            serverDao.moveToGroup(leavingIds.toList(), null)
            val lastStaying = all.filterNot { it.id in leavingIds }.filter { it.groupId != null }
                .associate { it.groupId to it.id }
            val leftBehind = leaving.groupBy { it.groupId }
            val order = all.flatMap { server ->
                when {
                    server.id in leavingIds -> if (lastStaying[server.groupId] == null) listOf(server.id) else emptyList()
                    lastStaying[server.groupId] == server.id -> listOf(server.id) + leftBehind[server.groupId].orEmpty().map { it.id }
                    else -> listOf(server.id)
                }
            }
            serverDao.reorder(order)
        }
    }

    suspend fun setSubscriptionRulesEnabled(groupId: Long, enabled: Boolean) {
        database.serverGroupDao().setRulesEnabled(groupId, enabled)
    }

    suspend fun dissolveGroup(id: Long) {
        reshape {
            if (database.serverGroupDao().get(id)?.kind != GroupKind.Local) return@reshape
            serverDao.moveToGroup(serverDao.getAll().filter { it.groupId == id }.map { it.id }, null)
        }
    }

    private suspend fun sync(groupId: Long, subscription: FetchedSubscription): ServerOperationResult.SubscriptionSynced {
        val subscriptions = database.serverGroupDao()
        val stored = checkNotNull(subscriptions.get(groupId))
        val all = serverDao.getAll()
        val members = all.filter { it.isLink && it.groupId == stored.id }
        val unmatched = members.toMutableList()
        val matches = arrayOfNulls<ServerEntity>(subscription.servers.size)
        subscription.servers.forEachIndexed { index, fresh ->
            val key = fresh.link.serverKey()
            unmatched.firstOrNull { it.link.serverKey() == key }?.let {
                matches[index] = it
                unmatched -= it
            }
        }
        subscription.servers.forEachIndexed { index, fresh ->
            if (matches[index] != null) return@forEachIndexed
            val sameName = subscription.servers.indices.count { matches[it] == null && subscription.servers[it].name == fresh.name }
            val candidate = unmatched.singleOrNull { it.name == fresh.name }
            if (sameName == 1 && candidate != null) {
                matches[index] = candidate
                unmatched -= candidate
            }
        }

        var updated = 0
        val orderedIds = subscription.servers.mapIndexed { index, fresh ->
            val match = matches[index]
            if (match == null) {
                serverDao.append(fresh.toEntity(stored.id))
            } else {
                val descriptor = fresh.proxyJson()
                if (match.link != fresh.link || match.outboundJson != descriptor || match.type != fresh.protocol.wire) {
                    serverDao.updateConfig(match.id, match.name, fresh.protocol.wire, fresh.link, descriptor)
                    updated++
                }
                match.id
            }
        }
        val chained = all.mapNotNull { (it.kind as? ServerKind.Chain)?.chain }
        val running = profileDao.rows().firstOrNull { it.active }?.main
        val (kept, stale) = unmatched.partition { server ->
            running == MainRoute.Server(server.id) || chained.any { it.uses(server.id) }
        }
        remove(stale)

        val listed = orderedIds + kept.map { it.id }
        val groupIds = if (keepsOwnOrder()) {
            val memberIds = members.mapTo(LinkedHashSet()) { it.id }
            memberIds.filter { it in listed } + listed.filterNot { it in memberIds }
        } else {
            listed
        }
        val others = serverDao.getAll().map { it.id }.filterNot { it in groupIds }
        val anchor = all.indexOfFirst { it.groupId == stored.id }
            .let { first -> if (first < 0) others.size else all.take(first).count { it.id in others } }
        serverDao.reorder(others.take(anchor) + groupIds + others.drop(anchor))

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
        return ServerOperationResult.SubscriptionSynced(
            added = matches.count { it == null },
            updated = updated,
            removed = stale.size,
            selectedDropped = kept.any { running == MainRoute.Server(it.id) }
        )
    }

    suspend fun reorder(ids: List<Long>) {
        serverDao.reorder(ids)
    }

    suspend fun reorderChains(ids: List<Long>) {
        serverDao.reorderChains(ids)
    }

    private suspend fun serverSort(): ServerSort = (database.settingsDao().getSettings() ?: SettingsEntity()).serverSort()

    private suspend fun keepsOwnOrder(): Boolean = serverSort() != ServerSort.MANUAL

    suspend fun applySort() = reshape {}

    suspend fun select(profile: ProfileId, server: ServerEntity) {
        change {
            setMain(profile, MainRoute.Server(server.id))
            server.groupId?.let { database.serverGroupDao().setWholeGroup(it, false) }
        }
    }

    suspend fun selectGroup(profile: ProfileId, groupId: Long) {
        change {
            val group = database.serverGroupDao().get(groupId) ?: return@change
            val shown = serverDao.getAll().filter { it.groupId == groupId }.offered().ifEmpty { return@change }
            setMain(profile, if (group.wholeGroup) MainRoute.WholeGroup(groupId) else MainRoute.Server(shown.shownServer(group.currentId).id))
        }
    }

    suspend fun selectWholeGroup(profile: ProfileId, groupId: Long) {
        change {
            if (serverDao.getAll().offered().none { it.groupId == groupId }) return@change
            setMain(profile, MainRoute.WholeGroup(groupId))
            database.serverGroupDao().setWholeGroup(groupId, true)
        }
    }

    private suspend fun setMain(profile: ProfileId, route: MainRoute) = profileDao.setMain(
        profileId = profile.value,
        serverId = (route as? MainRoute.Server)?.id,
        groupId = (route as? MainRoute.WholeGroup)?.groupId
    )

    suspend fun saveChain(existing: ServerEntity?, name: String, chain: ProxyChain): Boolean {
        val servers = serverDao.getAll().filter { it.isLink }.associateBy { it.id }
        if (!chain.isValid || chain.serverIds.any { it !in servers }) return false
        val hopNames = chain.hops.map { hop ->
            when (hop) {
                ChainEntry.ByeDpi -> CHAIN_BYEDPI_NAME
                is ChainEntry.Server -> servers.getValue(hop.serverId).name
            }
        }
        val title = name.trim().ifBlank { (hopNames + servers.getValue(chain.exitId).name).joinToString(" → ") }
        reshape {
            if (existing == null) {
                serverDao.appendChain(
                    ServerEntity(name = title, type = ProxyChain.TYPE, link = "", outboundJson = chain.encode())
                )
            } else {
                serverDao.updateConfig(existing.id, title, ProxyChain.TYPE, "", chain.encode())
            }
        }
        return true
    }

    suspend fun delete(servers: List<ServerEntity>) {
        change {
            val ids = servers.mapTo(HashSet()) { it.id }
            val orphanedChains = serverDao.getAll().filter { server ->
                server.id !in ids && (server.kind as? ServerKind.Chain)?.chain?.let { chain -> ids.any(chain::uses) } == true
            }
            remove(servers + orphanedChains)
            if (serverDao.getAll().isEmpty()) {
                profileDao.rows().forEach { profileDao.reassign(it.id, ConnectionType.VPN, ConnectionType.DIRECT) }
            }
        }
    }

    suspend fun setHidden(ids: Collection<Long>, hidden: Boolean) {
        reshape {
            val groups = database.serverGroupDao().getAll().associateBy { it.id }
            val all = serverDao.getAll()
            val changing = all.filter { it.id in ids && it.hidden != hidden && it.groupId?.let(groups::get)?.hidesServers == true }
            if (changing.isEmpty()) return@reshape
            val changingIds = changing.mapTo(HashSet()) { it.id }
            if (hidden) handOver(changingIds)
            serverDao.setHidden(changingIds.toList(), hidden)
        }
    }

    private suspend fun remove(servers: List<ServerEntity>) {
        if (servers.isEmpty()) return
        handOver(servers.mapTo(HashSet()) { it.id })
        serverDao.deleteMany(servers)
    }

    private suspend fun handOver(leaving: Set<Long>) {
        val all = serverDao.getAll()
        val staying = all.offered().filterNot { it.id in leaving }
        if (staying.isEmpty()) return
        profileDao.rows().forEach { profile ->
            val neighbour = when (val main = profile.main) {
                MainRoute.None -> return@forEach
                is MainRoute.WholeGroup -> if (staying.any { it.groupId == main.groupId }) return@forEach else null
                is MainRoute.Server -> {
                    if (main.id !in leaving) return@forEach
                    val group = all.first { it.id == main.id }.groupId
                    staying.firstOrNull { group != null && it.groupId == group }
                }
            }
            setMain(ProfileId(profile.id), neighbour?.let { MainRoute.Server(it.id) } ?: MainRoute.None)
        }
    }

    suspend fun refreshDescriptors() {
        val rebuilt = mutableListOf<Long>()
        val unparseable = mutableListOf<Long>()
        database.transaction {
            serverDao.getAll().filter { it.isLink }.forEach { server ->
                val parsed = LinkParser.parse(server.link)
                if (parsed == null) {
                    unparseable += server.id
                    return@forEach
                }
                val descriptor = parsed.proxyJson()
                if (descriptor == server.outboundJson && parsed.protocol.wire == server.type) return@forEach
                serverDao.updateConfig(
                    id = server.id,
                    name = server.name,
                    type = parsed.protocol.wire,
                    link = server.link,
                    outboundJson = descriptor
                )
                rebuilt += server.id
            }
        }
        if (rebuilt.isNotEmpty()) log.i(TAG, "descriptors rebuilt for servers $rebuilt")
        if (unparseable.isNotEmpty()) {
            log.w(TAG, "servers $unparseable keep a stale descriptor: their link no longer parses")
        }
    }

    suspend fun serverDiagnostics(): List<String> {
        val running = profileDao.rows().firstOrNull { it.active }?.main
        return serverDao.getAll().map { describe(it, selected = running == MainRoute.Server(it.id)) }
    }

    private fun describe(server: ServerEntity, selected: Boolean): String {
        when (server.kind) {
            is ServerKind.Chain -> return "id=${server.id} type=chain chain=${server.outboundJson} selected=$selected"
            is ServerKind.Link -> Unit
        }
        val parsed = LinkParser.parse(server.link)
        return buildString {
            append("id=").append(server.id)
            append(" type=").append(server.type)
            if (server.protocol == null) append(" (unknown to this build)")
            append(" parses=").append(parsed != null)
            if (parsed != null) append(" fresh=").append(parsed.proxyJson() == server.outboundJson)
            append(" selected=").append(selected)
            append(" group=").append(server.groupId != null)
        }
    }

    private suspend fun <T> change(block: suspend () -> T): T = database.transaction { block().also { settle() } }

    private suspend fun <T> reshape(block: suspend () -> T): T = change { block().also { settleOrder() } }

    private suspend fun settleOrder() {
        if (serverSort() != ServerSort.NAME) return
        val all = serverDao.getAll()
        val order = ServerTree(all, database.serverGroupDao().getAll().associateBy { it.id }).orderedByName()
        if (order != all.map { it.id }) serverDao.reorder(order)
    }

    suspend fun settle() {
        val groups = database.serverGroupDao()
        profileDao.leaveEmptiedGroups()
        groups.deleteEmpty()
        groups.syncRemembered()
        profileDao.settleMains()
    }

    private fun AddTarget.named(name: String): AddTarget = when (this) {
        is AddTarget.Main -> AddTarget.Main(newGroupName = name)
        is AddTarget.Group -> this
    }

    private suspend fun insert(servers: List<ParsedServer>, target: AddTarget): ServerOperationResult {
        if (servers.isEmpty()) return ServerOperationResult.InvalidLink
        reshape {
            val groups = database.serverGroupDao()
            val groupId = when (target) {
                is AddTarget.Group -> target.id.takeIf { groups.get(it)?.kind?.acceptsServers == true }
                is AddTarget.Main -> if (servers.size > 1) groups.insert(ServerGroupEntity(name = target.newGroupName)) else null
            }
            serverDao.appendAll(servers.map { it.toEntity(groupId) })
        }
        return ServerOperationResult.Success(affected = servers.size)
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

    private fun ParsedServer.toEntity(groupId: Long? = null) = ServerEntity(
        name = name,
        type = protocol.wire,
        link = link,
        outboundJson = proxyJson(),
        groupId = groupId
    )

    private companion object {
        const val TAG = "ServerRepository"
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

    private fun FetchResult.toOperationResult(): ServerOperationResult = when (this) {
        is FetchResult.Success -> ServerOperationResult.Success(affected = subscription.servers.size)
        is FetchResult.Failed -> ServerOperationResult.FetchFailed(cause)
        is FetchResult.Refused -> ServerOperationResult.Refused(refusal)
    }
}
