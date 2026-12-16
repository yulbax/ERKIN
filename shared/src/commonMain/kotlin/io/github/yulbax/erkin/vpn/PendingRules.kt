package io.github.yulbax.erkin.vpn

import io.github.yulbax.erkin.data.server.ManagedList
import io.github.yulbax.erkin.geodata.GeoBase

sealed interface PendingRule {
    data class RuleList(val url: String) : PendingRule

    data class Country(val code: String) : PendingRule

    data class GeoCode(val base: GeoBase, val code: String) : PendingRule

    data class CatalogSet(val name: String) : PendingRule

    data class Subscription(val name: String) : PendingRule
}

data class PendingDownloads(
    val lists: Set<String> = emptySet(),
    val managed: Set<ManagedList> = emptySet(),
    val bases: Set<GeoBase> = emptySet(),
    val rules: List<PendingRule> = emptyList()
) {
    val isEmpty: Boolean get() = lists.isEmpty() && managed.isEmpty() && bases.isEmpty()

    val files: List<String> get() = bases.map { it.wire } + (lists + managed.map { it.url }).map(::fileNameOf)

    fun covers(other: PendingDownloads): Boolean =
        lists.containsAll(other.lists) && managed.containsAll(other.managed) && bases.containsAll(other.bases)

    companion object {
        fun fileNameOf(url: String): String = url.substringBefore('?').trimEnd('/').substringAfterLast('/')
    }
}

internal data class DownloadRound(val downloads: PendingDownloads, val route: String, val finished: Boolean = false) {
    fun needsRestartFor(next: PendingDownloads, nextRoute: String): Boolean = !downloads.covers(next) || route != nextRoute

    fun failed(next: PendingDownloads): List<PendingRule> = if (finished && downloads.covers(next)) next.rules else emptyList()
}
