package io.github.yulbax.erkin.data

data class DesktopEntry(
    val name: String,
    val command: String,
    val icon: String?,
    val hidden: Boolean,
    val packaged: String? = null
)

data class CatalogEntry(val name: String, val id: String, val path: String?, val icon: String?) {
    fun asInstalledApp() = InstalledApp(id, name, isSystemApp = false, isLaunchable = true, path = path)

    companion object {
        fun executable(name: String, path: String, icon: String?) = CatalogEntry(name, path, path, icon)

        fun packaged(name: String, app: String, icon: String?) = CatalogEntry(name, app, null, icon)
    }
}

interface HostFiles {
    val home: String
    val dataHome: String
    val dataDirs: List<String>
    val path: List<String>

    fun entries(dir: String): List<String>

    fun changedAt(dir: String): Long?

    fun read(path: String, limit: Int): String?

    fun realPath(path: String): String?

    fun isFile(path: String): Boolean

    fun isProgram(path: String): Boolean

    fun isHidden(path: String): Boolean = false
}

object DesktopEntries {
    private const val ENTRY_GROUP = "[Desktop Entry]"
    private const val APPLICATION = "Application"
    private const val EXTENSION = ".desktop"
    private const val ENTRY_READ_LIMIT = 1024 * 1024
    private val FIELD_CODE = Regex("%[a-zA-Z%]")
    private val ENVIRONMENT_ASSIGNMENT = Regex("^[A-Za-z_][A-Za-z0-9_]*=.*")
    private val SKIPPED_LAUNCHERS = setOf("env", "flatpak", "snap")
    private const val SCRIPT_MARK = "#!"
    private const val SCRIPT_READ_LIMIT = 64 * 1024
    private val SCRIPT_PATH = Regex("(/[A-Za-z0-9._+@/-]+)")

    fun catalog(host: HostFiles, language: String): List<CatalogEntry> =
        applicationDirs(host)
            .flatMap { dir -> host.entries(dir).filter { it.endsWith(EXTENSION) }.sorted().map { it to "$dir/$it" } }
            .distinctBy { (name, _) -> name }
            .mapNotNull { (_, path) -> host.read(path, ENTRY_READ_LIMIT)?.let { parse(it, language) } }
            .filterNot { it.hidden }
            .mapNotNull { entry ->
                entry.packaged?.let { CatalogEntry.packaged(entry.name, it, entry.icon) }
                    ?: executableOf(entry.command, host)?.let { path ->
                        SnapApps.idByPath(path)?.let { CatalogEntry.packaged(entry.name, it, entry.icon) } ?: CatalogEntry.executable(entry.name, path, entry.icon)
                    }
            }

    fun parse(text: String, language: String = ""): DesktopEntry? {
        val fields = mutableMapOf<String, String>()
        var inEntry = false
        text.lineSequence().map { it.trim() }.forEach { line ->
            when {
                line.startsWith("[") -> inEntry = line == ENTRY_GROUP
                inEntry && '=' in line -> fields.getOrPut(line.substringBefore('=').trim()) { line.substringAfter('=').trim() }
            }
        }
        if (fields["Type"] != APPLICATION) return null
        val name = fields["Name[$language]"] ?: fields["Name"] ?: return null
        val command = fields["Exec"] ?: return null
        val hidden = fields["NoDisplay"].toBoolean() || fields["Hidden"].toBoolean() || fields["Terminal"].toBoolean()
        val packaged = fields["X-Flatpak"]?.ifBlank { null } ?: fields["X-SnapInstanceName"]?.ifBlank { null }?.let(SnapApps::idOf)
        return DesktopEntry(name, command, fields["Icon"]?.ifBlank { null }, hidden, packaged)
    }

    fun programOf(command: String): String? =
        tokens(command.replace(FIELD_CODE, ""))
            .dropWhile { ENVIRONMENT_ASSIGNMENT.matches(it) }
            .firstOrNull()
            ?.takeUnless { executableName(it) in SKIPPED_LAUNCHERS }

    fun scriptTarget(script: String, host: HostFiles): String? {
        val text = host.read(script, SCRIPT_READ_LIMIT) ?: return null
        if (!text.startsWith(SCRIPT_MARK)) return null
        val interpreter = text.lineSequence().first().removePrefix(SCRIPT_MARK).trim().substringBefore(' ')
        return text.lineSequence().drop(1)
            .filterNot { it.trimStart().startsWith("#") }
            .flatMap { line -> SCRIPT_PATH.findAll(line).map { it.value } }
            .filter { it != interpreter && host.isProgram(it) && !isScript(checkNotNull(host.realPath(it)), host) }
            .firstOrNull()
    }

    private fun executableOf(command: String, host: HostFiles): String? {
        val program = programOf(command) ?: return null
        val located = if (program.startsWith("/")) program else host.path.map { "$it/$program" }.firstOrNull(host::isProgram)
        val real = located?.let(host::realPath)?.takeIf(host::isFile)
            ?: return located?.takeIf { it.startsWith("/") && host.isHidden(it) }
        if (SnapApps.isRunner(real)) return null
        return scriptTarget(real, host) ?: real
    }

    private fun isScript(path: String, host: HostFiles): Boolean = host.read(path, SCRIPT_MARK.length) == SCRIPT_MARK

    private fun tokens(command: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var quote: Char? = null
        var escaped = false
        command.forEach { char ->
            when {
                escaped -> { current.append(char); escaped = false }
                char == '\\' -> escaped = true
                quote != null && char == quote -> quote = null
                quote == null && (char == '"' || char == '\'') -> quote = char
                quote == null && char.isWhitespace() -> {
                    if (current.isNotEmpty()) result += current.toString()
                    current.clear()
                }
                else -> current.append(char)
            }
        }
        if (current.isNotEmpty()) result += current.toString()
        return result
    }

    private fun applicationDirs(host: HostFiles): List<String> =
        (listOf(host.dataHome) + host.dataDirs).filter { it.isNotBlank() }.distinct().map { "$it/applications" }
}
