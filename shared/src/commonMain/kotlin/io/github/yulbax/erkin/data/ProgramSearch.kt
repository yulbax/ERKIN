package io.github.yulbax.erkin.data

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

class ProgramSearch(private val host: HostFiles) {
    private val lock = SynchronizedObject()
    private val listings = HashMap<String, Listing>()

    fun matching(query: String): List<String> {
        val text = query.trim()
        if (text.isEmpty()) return emptyList()
        if (text.startsWith('/') || text.startsWith(HOME)) return listOfNotNull(program(expanded(text, host.home)))
        return host.path.distinct()
            .flatMap { dir -> entries(dir).mapNotNull { name -> fuzzyScore(text, name)?.let { Found("$dir/$name", it) } } }
            .sortedWith(compareByDescending<Found> { it.score }.thenBy { it.path })
            .asSequence()
            .mapNotNull { program(it.path) }
            .distinct()
            .take(LIMIT)
            .toList()
    }

    fun everything(): List<String> = host.path.distinct()
        .flatMap { dir -> entries(dir).map { name -> "$dir/$name" } }
        .mapNotNull(::program)
        .distinct()

    private fun program(path: String): String? {
        val snap = SnapApps.appDirOf(path)
        if (snap != null) return path.takeIf { host.changedAt(snap) != null && host.isProgram(it) }
        val real = host.realPath(path)?.takeIf(host::isProgram) ?: return null
        return DesktopEntries.scriptTarget(real, host)?.takeIf { SnapApps.appDirOf(it) != null }?.let(::program) ?: real
    }

    private fun entries(dir: String): List<String> {
        val changedAt = host.changedAt(dir) ?: return emptyList()
        synchronized(lock) { listings[dir]?.takeIf { it.changedAt == changedAt }?.let { return it.names } }
        val names = host.entries(dir)
        synchronized(lock) { listings[dir] = Listing(changedAt, names) }
        return names
    }

    private fun expanded(path: String, home: String): String =
        if (path.startsWith(HOME)) home.trimEnd('/') + "/" + path.removePrefix(HOME) else path

    private class Listing(val changedAt: Long, val names: List<String>)

    private class Found(val path: String, val score: Int)

    private companion object {
        const val LIMIT = 20
        const val HOME = "~/"
    }
}
