package io.github.yulbax.erkin.desktop

import io.github.yulbax.erkin.data.RunningProcess
import io.github.yulbax.erkin.service.HostProcess
import java.io.File

object AppBundles {
    private const val SUFFIX = ".app"
    private const val EVERYTHING_INSIDE = "/*"
    private val OUTERMOST = Regex("^(/.*?[^/]\\.app)(?:/.*)?$")
    private val SYSTEM_ROOTS = listOf("/System/Library/", "/Library/Apple/", "/usr/")

    fun of(path: String): String? = OUTERMOST.find(path)?.groupValues?.get(1)

    fun idOf(path: String): String = of(path)?.let { it + EVERYTHING_INSIDE } ?: path

    fun isId(id: String): Boolean = id.endsWith(SUFFIX + EVERYTHING_INSIDE)

    fun isSystem(bundle: String): Boolean = SYSTEM_ROOTS.any(bundle::startsWith)

    fun inside(roots: List<File>): List<File> = roots.flatMap { root ->
        root.listFiles().orEmpty().flatMap { entry ->
            if (entry.isBundle) listOf(entry) else entry.listFiles().orEmpty().filter { it.isBundle }
        }
    }

    private val File.isBundle: Boolean get() = isDirectory && name.endsWith(SUFFIX)
}

object MacPrograms : DesktopPrograms {
    private val roots = listOf(File("/Applications"), File("/System/Applications"), File(System.getProperty("user.home"), "Applications"))
    private val ownBundle: String? = ProcessHandle.current().info().command().map(AppBundles::of).orElse(null)

    override fun programs(): List<CatalogProgram> = AppBundles.inside(roots)
        .filterNot { it.path == ownBundle }
        .map { CatalogProgram.executable(it.nameWithoutExtension, it, id = AppBundles.idOf(it.path)) }

    override fun running(hostProcesses: () -> List<HostProcess>): List<RunningProcess> =
        ProcessHandle.allProcesses().toList()
            .mapNotNull { it.info().command().orElse(null) }
            .mapNotNull { command ->
                val bundle = AppBundles.of(command)
                if (bundle != null && bundle == ownBundle) null
                else RunningProcess(executable = bundle ?: command, isProgram = bundle != null && !AppBundles.isSystem(bundle))
            }

    override fun stableId(path: String): String = AppBundles.idOf(path)

    override fun isStableId(id: String): Boolean = AppBundles.isId(id)

    override fun matching(query: String): List<String> = emptyList()
}
