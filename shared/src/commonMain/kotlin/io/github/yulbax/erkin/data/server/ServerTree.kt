package io.github.yulbax.erkin.data.server

import io.github.yulbax.erkin.data.profile.MainRoute
import io.github.yulbax.erkin.vpn.core.ProbeResult

sealed interface ServerFolder {
    data object Root : ServerFolder
    data class Group(val id: Long) : ServerFolder
}

sealed interface ServerNode {
    val key: Any
    val serverIds: List<Long>
    val server: ServerEntity
    val others: List<ServerEntity>
    val storedIds: List<Long>

    data class Server(override val server: ServerEntity, val group: ServerGroupEntity? = null) : ServerNode {
        override val key: Any get() = server.id
        override val serverIds: List<Long> get() = listOf(server.id)
        override val others: List<ServerEntity> get() = emptyList()
        override val storedIds: List<Long> get() = serverIds
    }

    data class Group(
        val id: Long,
        val kind: GroupKind,
        val name: String,
        val usage: SubscriptionUsage?,
        val members: List<ServerEntity>,
        val rememberedId: Long?,
        val updatedAt: Long? = null,
        val hidden: List<ServerEntity> = emptyList(),
        val notes: SubscriptionNotes? = null,
        val rules: SubscriptionRules? = null,
        val rulesEnabled: Boolean = false,
        val wholeGroup: Boolean = false,
        val updateEveryHours: Int = SubscriptionSchedule.DEFAULT_HOURS
    ) : ServerNode {
        val current: ServerEntity = members.ifEmpty { hidden }.shownServer(rememberedId)

        override val key: Any get() = GROUP_KEY_PREFIX + id
        override val serverIds: List<Long> get() = members.map { it.id }
        override val server: ServerEntity get() = current
        override val others: List<ServerEntity> get() = members.filter { it.id != current.id }
        override val storedIds: List<Long> get() = serverIds + hidden.map { it.id }
    }

    private companion object {
        const val GROUP_KEY_PREFIX = "group:"
    }
}

class ServerTree(
    val servers: List<ServerEntity> = emptyList(),
    val groups: Map<Long, ServerGroupEntity> = emptyMap(),
    private val route: MainRoute = MainRoute.None,
    private val subscriptionHours: Int = SubscriptionSchedule.DEFAULT_HOURS
) {
    val main: MainServer = route.resolve(servers, groups)

    val selected: ServerEntity? get() = main.server

    val wholeGroup: ServerGroupEntity? get() = (main as? MainServer.Whole)?.group

    val root: List<ServerNode> = nodesOf(servers, groups, main, subscriptionHours)

    private val testOrder: List<Long> = (root.map { it.server } + root.flatMap { it.others }).map { it.id }

    fun only(wanted: (ServerEntity) -> Boolean): ServerTree = ServerTree(servers.filter(wanted), groups, route)

    fun group(id: Long): ServerNode.Group? = root.firstOrNull { it is ServerNode.Group && it.id == id } as ServerNode.Group?

    fun children(folder: ServerFolder): List<ServerNode> = when (folder) {
        ServerFolder.Root -> root
        is ServerFolder.Group -> group(folder.id)?.members.orEmpty().map { ServerNode.Server(it) }
    }

    fun hidden(folder: ServerFolder): List<ServerEntity> = when (folder) {
        ServerFolder.Root -> emptyList()
        is ServerFolder.Group -> group(folder.id)?.hidden.orEmpty()
    }

    fun search(folder: ServerFolder, query: String): List<ServerNode.Server> = when (folder) {
        ServerFolder.Root -> servers.offered().matching(query).map { ServerNode.Server(it, it.groupId?.let(groups::get)) }
        is ServerFolder.Group -> group(folder.id)?.members.orEmpty().matching(query).map { ServerNode.Server(it) }
    }

    fun testQueue(servers: Collection<Long>): List<Long> = servers.toSet().let { ids -> testOrder.filter { it in ids } }

    fun testQueue(): List<Long> = testOrder

    fun orderedByName(): List<Long> =
        root.sortedWith(compareBy(ServerNameOrder) { node -> (node as? ServerNode.Group)?.name ?: node.server.name })
            .flatMap { node ->
                when (node) {
                    is ServerNode.Server -> node.storedIds
                    is ServerNode.Group -> (node.members.byName() + node.hidden.byName()).map { it.id }
                }
            }

    fun orderedByDelay(tested: Set<Long>, results: Map<Long, ProbeResult>): List<Long> =
        ServerTree(servers.sortedByDelay(tested, results) { it }, groups, route, subscriptionHours).root
            .sortedByDelay(tested, results) { it.server }
            .flatMap { it.storedIds }

    private fun List<ServerEntity>.byName(): List<ServerEntity> = sortedWith(compareBy(ServerNameOrder) { it.name })

    private companion object {
        fun nodesOf(servers: List<ServerEntity>, groups: Map<Long, ServerGroupEntity>, main: MainServer, subscriptionHours: Int): List<ServerNode> {
            val membersOf = servers.filter { it.groupId != null }.groupBy { it.groupId }
            val seen = HashSet<Long>()
            val running = main.server?.takeIf { it.groupId != null }
            return servers.mapNotNull { server ->
                val id = server.groupId
                val members = membersOf[id]
                val stored = id?.let(groups::get)
                when {
                    id == null || members == null || stored == null -> ServerNode.Server(server)
                    stored.showsAsServer(members.size) -> ServerNode.Server(server, stored)
                    !seen.add(id) -> null
                    else -> ServerNode.Group(
                        id = id,
                        kind = stored.kind,
                        name = stored.displayName,
                        usage = stored.usage,
                        notes = stored.notes.takeIf { stored.kind is GroupKind.Subscription },
                        rules = stored.subscriptionRules.takeIf { stored.kind is GroupKind.Subscription },
                        rulesEnabled = stored.rulesEnabled,
                        wholeGroup = if (running?.groupId == id) main is MainServer.Whole else stored.runsWhole(servers),
                        members = members.filterNot { it.hidden },
                        rememberedId = running?.takeIf { it.groupId == id }?.id ?: stored.currentId,
                        updatedAt = stored.updatedAt.takeIf { stored.kind is GroupKind.Subscription && it > 0 },
                        updateEveryHours = SubscriptionSchedule.intervalHours(stored.updateHours, subscriptionHours),
                        hidden = members.filter { it.hidden }
                    )
                }
            }
        }

        fun <T> List<T>.sortedByDelay(tested: Set<Long>, results: Map<Long, ProbeResult>, server: (T) -> ServerEntity): List<T> {
            val isTested: (T) -> Boolean = { server(it).id in tested }
            val ranked = filter(isTested).sortedBy { results[server(it).id].rank() }.iterator()
            return map { if (isTested(it)) ranked.next() else it }
        }

        fun ProbeResult?.rank(): Int = when (this) {
            is ProbeResult.Answered -> ms
            null, ProbeResult.NeedsConnection -> Int.MAX_VALUE - 1
            is ProbeResult.NoAnswer, ProbeResult.LoginRejected, ProbeResult.AccessDenied -> Int.MAX_VALUE
        }
    }
}

fun List<ServerEntity>.matching(query: String): List<ServerEntity> {
    val needle = query.trim()
    return if (needle.isEmpty()) this else filter { it.name.contains(needle, ignoreCase = true) }
}

fun List<ServerEntity>.offered(): List<ServerEntity> = filterNot { it.hidden }

fun List<ServerEntity>.runnableIn(groupId: Long): List<ServerEntity> = filter { it.groupId == groupId && it.isLink }.offered()

fun List<ServerEntity>.canRunWhole(groupId: Long): Boolean = runnableIn(groupId).size > 1

fun ServerGroupEntity.runsWhole(servers: List<ServerEntity>): Boolean = wholeGroup && servers.canRunWhole(id)
