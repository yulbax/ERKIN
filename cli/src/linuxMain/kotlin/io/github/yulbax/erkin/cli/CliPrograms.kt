package io.github.yulbax.erkin.cli

import io.github.yulbax.erkin.data.DesktopEntries
import io.github.yulbax.erkin.data.DesktopLaunchers
import io.github.yulbax.erkin.data.HostPrograms
import io.github.yulbax.erkin.data.InstalledApp
import io.github.yulbax.erkin.data.OwnApp
import io.github.yulbax.erkin.data.ProgramIds
import io.github.yulbax.erkin.data.ProgramSearch
import io.github.yulbax.erkin.data.RunningProcess
import io.github.yulbax.erkin.data.executableName
import io.github.yulbax.erkin.service.HostProcess

class CliPrograms(private val language: () -> String) : HostPrograms, ProgramIds by ProgramIds.Paths {
    private val search = ProgramSearch(NativeHost)

    override fun catalog(): List<InstalledApp> = DesktopEntries.catalog(NativeHost, language()).map { it.asInstalledApp() }

    override fun running(hostProcesses: () -> List<HostProcess>): List<RunningProcess> = DesktopLaunchers.running(hostProcesses())

    override fun matching(query: String): List<String> = search.matching(query)

    override val listsEveryProgram: Boolean = true

    override fun everything(): List<String> = search.everything()

    companion object {
        private const val SELF_EXECUTABLE = "/proc/self/exe"

        val own: OwnApp get() = OwnApp(NativeHost.realPath(SELF_EXECUTABLE)?.let(::executableName), null)
    }
}
