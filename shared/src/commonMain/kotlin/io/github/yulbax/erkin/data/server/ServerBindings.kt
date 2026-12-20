package io.github.yulbax.erkin.data.server

import io.github.yulbax.erkin.data.profile.Channel

class ServerBindings<R> private constructor(val apps: Map<Long, List<String>>, val rules: Map<Long, List<R>>) {
    val serverIds: Set<Long> get() = apps.keys + rules.keys

    companion object {
        fun <R> of(main: MainServer, channels: Map<String, Channel>, rules: List<R>, serverOf: (R) -> Long?): ServerBindings<R> {
            val running = (main as? MainServer.Single)?.server?.id
            return ServerBindings(
                apps = channels.entries.bound(running, { it.value.boundServerId }, { it.key }),
                rules = rules.bound(running, serverOf) { it }
            )
        }

        private fun <T, V> Collection<T>.bound(running: Long?, serverOf: (T) -> Long?, value: (T) -> V): Map<Long, List<V>> =
            mapNotNull { item -> serverOf(item)?.takeIf { it != running }?.let { it to value(item) } }.groupBy({ it.first }, { it.second })
    }
}
