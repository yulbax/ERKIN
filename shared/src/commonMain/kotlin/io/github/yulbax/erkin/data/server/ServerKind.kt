package io.github.yulbax.erkin.data.server

import io.github.yulbax.erkin.proxy.ProxyProtocol

sealed interface ServerKind {
    data class Link(val protocol: ProxyProtocol?) : ServerKind
    data class Chain(val chain: ProxyChain?) : ServerKind
}

val ServerEntity.kind: ServerKind
    get() = when (type) {
        ProxyChain.TYPE -> ServerKind.Chain(ProxyChain.decode(outboundJson))
        else -> ServerKind.Link(protocol)
    }

val ServerEntity.isLink: Boolean get() = kind is ServerKind.Link

val ServerEntity.protocolLabel: String? get() = type.takeIf { isLink && it.isNotEmpty() }

fun ServerEntity.canJoinGroup(current: ServerGroupEntity?): Boolean = isLink && (current?.kind?.acceptsServers ?: true)
