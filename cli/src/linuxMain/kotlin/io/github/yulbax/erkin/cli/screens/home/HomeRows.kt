package io.github.yulbax.erkin.cli.screens.home

import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.data.server.ServerGroupEntity
import io.github.yulbax.erkin.data.server.ServerNode
import io.github.yulbax.erkin.ui.viewmodel.ServersUiState

internal sealed interface HomeRow {
    val key: String
    val ids: List<Long>
    val parent: Long?

    class Server(val server: ServerEntity, val group: ServerGroupEntity?, override val parent: Long?) : HomeRow {
        override val key: String get() = "server.${server.id}"
        override val ids: List<Long> get() = listOf(server.id)
    }

    class Group(val node: ServerNode.Group, val expanded: Boolean) : HomeRow {
        override val key: String get() = groupKey(node.id)
        override val ids: List<Long> get() = node.serverIds
        override val parent: Long? get() = null
    }

    class Whole(val node: ServerNode.Group) : HomeRow {
        override val key: String get() = "whole.${node.id}"
        override val ids: List<Long> get() = emptyList()
        override val parent: Long get() = node.id
    }

    companion object {
        fun groupKey(id: Long) = "group.$id"
    }
}

internal object HomeRows {
    fun of(state: ServersUiState, query: String?, expanded: Set<Long>): List<HomeRow> {
        val nodes = query?.takeIf { it.isNotBlank() }?.let(state::search) ?: state.tree.root
        return nodes.flatMap { node ->
            when (node) {
                is ServerNode.Server -> listOf(HomeRow.Server(node.server, node.group, parent = null))
                is ServerNode.Group -> listOf(HomeRow.Group(node, node.id in expanded)) + if (node.id in expanded) members(state, node) else emptyList()
            }
        }
    }

    private fun members(state: ServersUiState, node: ServerNode.Group): List<HomeRow> =
        listOfNotNull(HomeRow.Whole(node).takeIf { node.members.size > 1 }) +
            (node.members + node.hidden).map { HomeRow.Server(it, state.groups[node.id], parent = node.id) }
}
