package io.github.yulbax.erkin.desktop

import io.github.yulbax.erkin.data.DesktopEntries
import io.github.yulbax.erkin.data.HostFiles
import io.github.yulbax.erkin.data.SnapApps
import java.io.File
import java.nio.file.Files
import java.util.Locale
import java.util.concurrent.TimeUnit

class HostSystem(
    override val home: String,
    override val dataHome: String,
    override val dataDirs: List<String>,
    override val path: List<String>,
    private val visible: (String) -> String,
    private val hidden: (String) -> Boolean = { false }
) : HostFiles {
    fun file(hostPath: String): File = File(visible(hostPath))

    override fun entries(dir: String): List<String> = file(dir).list().orEmpty().toList()

    override fun changedAt(dir: String): Long? =
        file(dir).takeIf { it.isDirectory }?.let { runCatching { Files.getLastModifiedTime(it.toPath()).to(TimeUnit.NANOSECONDS) }.getOrNull() }

    override fun read(path: String, limit: Int): String? =
        runCatching { file(path).inputStream().use { String(it.readNBytes(limit)) } }.getOrNull()

    override fun isFile(path: String): Boolean = file(path).isFile

    override fun isHidden(path: String): Boolean = hidden(path)

    override fun isProgram(path: String): Boolean = realPath(path)?.let(::file)?.let { it.isFile && it.canExecute() } == true

    override fun realPath(path: String): String? {
        val pending = ArrayDeque(components(path))
        var resolved = ""
        var links = 0
        while (pending.isNotEmpty()) {
            val part = pending.removeFirst()
            if (part == ".") continue
            if (part == "..") {
                resolved = resolved.substringBeforeLast('/', "")
                continue
            }
            val candidate = "$resolved/$part"
            val shown = file(candidate).toPath()
            if (!Files.isSymbolicLink(shown)) {
                resolved = candidate
                continue
            }
            if (++links > MAX_LINKS) return null
            val target = Files.readSymbolicLink(shown).toString()
            if (target.startsWith("/")) resolved = ""
            components(target).asReversed().forEach(pending::addFirst)
        }
        return resolved.ifEmpty { "/" }.takeIf { file(it).exists() }
    }

    private fun components(path: String): List<String> = path.split('/').filter { it.isNotEmpty() }

    companion object {
        private const val MAX_LINKS = 40
        private const val SANDBOX_HOST_ROOT = "/run/host"
        private val HOST_OS_DIRS = listOf("/usr", "/etc", "/bin", "/sbin", "/lib", "/lib32", "/lib64")
        private val DEFAULT_DATA_DIRS = listOf("/usr/local/share", "/usr/share")
        private val DEFAULT_PATH = listOf("/usr/local/sbin", "/usr/local/bin", "/usr/bin", "/usr/sbin", "/bin", "/sbin")
        private val SNAP_PATH = listOf("/snap/bin", "/var/lib/snapd/snap/bin")
        private const val SYSTEM_FLATPAK_EXPORTS = "/var/lib/flatpak/exports/share"

        fun current(): HostSystem {
            val home = System.getProperty("user.home")
            val dataHome = "$home/.local/share"
            if (FlatpakSandbox.isActive) {
                return HostSystem(
                    home = home,
                    dataHome = dataHome,
                    dataDirs = listOf("$dataHome/flatpak/exports/share", SYSTEM_FLATPAK_EXPORTS) + DEFAULT_DATA_DIRS + SnapApps.DATA_DIR,
                    path = DEFAULT_PATH + SNAP_PATH,
                    visible = { path -> if (HOST_OS_DIRS.any { path == it || path.startsWith("$it/") }) SANDBOX_HOST_ROOT + path else path },
                    hidden = { path -> path.startsWith("$home/") && !File(path).exists() }
                )
            }
            return HostSystem(
                home = home,
                dataHome = System.getenv("XDG_DATA_HOME")?.ifBlank { null } ?: dataHome,
                dataDirs = System.getenv("XDG_DATA_DIRS")?.ifBlank { null }?.split(':').orEmpty().ifEmpty { DEFAULT_DATA_DIRS } + SnapApps.DATA_DIR,
                path = System.getenv("PATH").orEmpty().split(File.pathSeparatorChar),
                visible = { it }
            )
        }
    }
}

object LinuxApplications {
    fun list(host: HostSystem = HostSystem.current()): List<CatalogProgram> {
        val icons = IconThemes(host)
        return DesktopEntries.catalog(host, Locale.getDefault().language).map { entry ->
            CatalogProgram(entry.name, entry.id, entry.path, entry.icon?.let(icons::find))
        }
    }
}

object IniFiles {
    fun value(text: String, group: String, key: String): String? {
        var inGroup = false
        text.lineSequence().map { it.trim() }.forEach { line ->
            if (line.startsWith("[")) inGroup = line == group
            else if (inGroup && line.substringBefore('=').trim() == key) return line.substringAfter('=').trim().ifBlank { null }
        }
        return null
    }
}

class IconThemes(private val host: HostSystem) {
    private val roots: List<String> = listOf("${host.home}/.local/share/icons", "${host.home}/.icons") + host.dataDirs.map { "$it/icons" }
    private val themes: List<String> by lazy { themeChain(currentTheme()) }
    private val index: Map<String, List<File>> by lazy { buildIndex() }

    fun find(icon: String): File? {
        if (icon.startsWith("/")) return host.file(icon).takeIf { it.isFile }
        val candidates = index[icon].orEmpty()
        return themes.firstNotNullOfOrNull { theme -> best(candidates.filter { "/icons/$theme/" in it.path }) }
            ?: best(candidates)
    }

    private fun best(files: List<File>): File? =
        files.maxWithOrNull(compareBy<File> { it.extension == "svg" }.thenBy { sizeOf(it) })

    private fun sizeOf(file: File): Int =
        Regex("/(\\d+)(x\\d+)?(@\\d+x?)?/").findAll(file.path).lastOrNull()?.groupValues?.get(1)?.toIntOrNull()?.coerceAtMost(256) ?: 0

    private fun buildIndex(): Map<String, List<File>> {
        val themed = (themes.flatMap { theme -> roots.map { host.file("$it/$theme") } } + host.file(PIXMAPS)).filter { it.isDirectory }.distinct()
            .flatMap { dir -> dir.walkTopDown().filter { it.isFile && it.extension in IMAGE_TYPES }.toList() }
        val loose = roots.map(host::file).flatMap { dir -> dir.listFiles { file -> file.isFile && file.extension in IMAGE_TYPES }.orEmpty().toList() }
        return (themed + loose).groupBy { it.nameWithoutExtension }
    }

    private fun currentTheme(): String? {
        val kde = host.file("${host.home}/.config/kdeglobals").takeIf { it.isFile }?.let { IniFiles.value(it.readText(), "[Icons]", "Theme") }
        val gtk = host.file("${host.home}/.config/gtk-3.0/settings.ini").takeIf { it.isFile }
            ?.let { IniFiles.value(it.readText(), "[Settings]", "gtk-icon-theme-name") }
        return kde ?: gtk
    }

    private fun themeChain(theme: String?): List<String> {
        val chain = mutableListOf<String>()
        fun visit(name: String) {
            if (name in chain || chain.size > 8) return
            chain += name
            roots.map { host.file("$it/$name/index.theme") }.firstOrNull { it.isFile }
                ?.let { IniFiles.value(it.readText(), "[Icon Theme]", "Inherits") }
                ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.forEach(::visit)
        }
        theme?.let(::visit)
        visit(HICOLOR)
        return chain
    }

    private companion object {
        const val HICOLOR = "hicolor"
        const val PIXMAPS = "/usr/share/pixmaps"
        val IMAGE_TYPES = setOf("svg", "png")
    }
}
