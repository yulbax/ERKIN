package io.github.yulbax.erkin.data.server

import io.github.yulbax.erkin.data.profile.MainRoute

sealed interface MainServer {
    val server: ServerEntity?

    data object None : MainServer {
        override val server: ServerEntity? get() = null
    }

    data class Single(override val server: ServerEntity) : MainServer

    data class Whole(val group: ServerGroupEntity, override val server: ServerEntity) : MainServer
}

fun MainRoute.resolve(servers: List<ServerEntity>, groups: Map<Long, ServerGroupEntity>): MainServer = when (this) {
    MainRoute.None -> MainServer.None
    is MainRoute.Server -> servers.firstOrNull { it.id == id }?.let(MainServer::Single) ?: MainServer.None
    is MainRoute.WholeGroup -> {
        val group = groups[groupId]
        val members = servers.filter { it.groupId == groupId }
        val shown = members.offered().ifEmpty { members }
        when {
            group == null || shown.isEmpty() -> MainServer.None
            servers.canRunWhole(groupId) -> MainServer.Whole(group, shown.shownServer(group.currentId))
            else -> MainServer.Single(shown.shownServer(group.currentId))
        }
    }
}
