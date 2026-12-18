package io.github.yulbax.erkin.ui.viewmodel

import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.fuzzyScore

sealed interface AppsMode {
    data object Browsing : AppsMode
    data class Selecting(val packages: Set<String> = emptySet()) : AppsMode {
        fun toggled(packageName: String): Selecting =
            Selecting(if (packageName in packages) packages - packageName else packages + packageName)

        fun canBlock(totalApps: Int): Boolean = packages.size < totalApps
    }

    fun rowMode(packageName: String): AppRowMode = when (this) {
        Browsing -> AppRowMode.Browsing
        is Selecting -> AppRowMode.Selecting(checked = packageName in packages)
    }
}

sealed interface AppRowMode {
    data object Browsing : AppRowMode
    data class Selecting(val checked: Boolean) : AppRowMode
}

sealed interface AppFilter {
    fun matches(app: AppInfo): Boolean

    data class Channel(val type: ConnectionType) : AppFilter {
        override fun matches(app: AppInfo): Boolean = app.connectionType == type && !app.inheritsFromLauncher
    }

    data object Inherits : AppFilter {
        override fun matches(app: AppInfo): Boolean = app.inheritsFromLauncher
    }

    data class Server(val serverId: Long) : AppFilter {
        override fun matches(app: AppInfo): Boolean = app.connectionType == ConnectionType.VPN && app.serverId == serverId
    }
}

enum class AppScope {
    ALL, SYSTEM, MAIN, EVERYTHING;

    operator fun contains(app: AppInfo): Boolean = when (this) {
        ALL -> !app.listedUnderSystem
        SYSTEM -> app.listedUnderSystem
        MAIN, EVERYTHING -> true
    }

    companion object {
        fun offered(systemApart: Boolean, everyProgram: Boolean): List<AppScope> = when {
            systemApart -> listOf(ALL, SYSTEM)
            everyProgram -> listOf(MAIN, EVERYTHING)
            else -> emptyList()
        }
    }
}

fun ServerChoices.boundServers(apps: List<AppInfo>): List<Pair<Long, Int>> =
    apps.mapNotNull { app -> (current(app) as? CurrentServer.Bound)?.serverId }
        .groupingBy { it }
        .eachCount()
        .toList()
        .sortedWith(compareByDescending<Pair<Long, Int>> { it.second }.thenBy { it.first })

fun <T> List<T>.matchingAppQuery(query: String, name: (T) -> String, id: (T) -> String): List<T> {
    val text = query.trim()
    if (text.isEmpty()) return this
    return mapNotNull { item -> appQueryScore(text, name(item), id(item))?.let { item to it } }
        .sortedByDescending { it.second }
        .map { it.first }
}

private fun appQueryScore(query: String, name: String, id: String): Int? =
    fuzzyScore(query, name) ?: ID_ONLY_SCORE.takeIf { id.contains(query, ignoreCase = true) }

private const val ID_ONLY_SCORE = Int.MIN_VALUE

internal fun filterApps(apps: List<AppInfo>, query: String, scope: AppScope, filter: AppFilter?): List<AppInfo> =
    apps.filter { app -> app in scope && (filter?.matches(app) ?: true) }.matchingAppQuery(query, AppInfo::name, AppInfo::packageName)
