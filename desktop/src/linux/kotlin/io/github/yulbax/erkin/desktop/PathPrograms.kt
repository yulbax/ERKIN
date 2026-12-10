package io.github.yulbax.erkin.desktop

import io.github.yulbax.erkin.data.executableName

object PathPrograms {
    private const val LIMIT = 20
    private const val HOME = "~/"

    fun matching(query: String, host: HostSystem = HostSystem.current()): List<String> {
        val text = query.trim()
        if (text.isEmpty()) return emptyList()
        if (text.startsWith('/') || text.startsWith(HOME)) return listOfNotNull(program(expanded(text, host), host))
        return host.path.distinct()
            .flatMap { dir -> host.file(dir).list().orEmpty().filter { it.contains(text, ignoreCase = true) }.map { "$dir/$it" } }
            .sortedWith(compareBy({ !executableName(it).startsWith(text, ignoreCase = true) }, { executableName(it).length }, { it }))
            .asSequence()
            .mapNotNull { program(it, host) }
            .distinct()
            .take(LIMIT)
            .toList()
    }

    private fun expanded(path: String, host: HostSystem): String =
        if (path.startsWith(HOME)) host.home.trimEnd('/') + "/" + path.removePrefix(HOME) else path

    private fun program(path: String, host: HostSystem): String? = host.realPath(path)?.takeIf(host::isProgram)
}
