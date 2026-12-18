package io.github.yulbax.erkin.cli

import erkincore.erkinAwaitStopSignal
import erkincore.erkinNetworkManagerRunning
import io.github.yulbax.erkin.cli.screens.ErkinApp
import io.github.yulbax.erkin.cli.tui.TuiRunner
import io.github.yulbax.erkin.data.AppDatabase
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.pointed
import kotlinx.cinterop.toKString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import platform.posix.getenv
import platform.posix.STDIN_FILENO
import platform.posix.STDOUT_FILENO
import platform.posix.geteuid
import platform.posix.getpwuid
import platform.posix.isatty
import kotlin.system.exitProcess

private const val ROOT_WORK_DIR = "/run/erkin"
private const val APP_DIR = "erkin"
private const val DATA_DIR = ".local/share/erkin"
private const val EXIT_USAGE = 2
private const val VERSION_FLAG = "--version"
private const val STDERR_FILE = "stderr.log"

sealed interface CliCommand {
    val needsTunnel: Boolean

    data object Tui : CliCommand {
        override val needsTunnel = true
    }

    data object Run : CliCommand {
        override val needsTunnel = true
    }

    data class Import(val config: String) : CliCommand {
        override val needsTunnel = false
    }
}

data class CliOptions(val command: CliCommand, val workDir: String?, val dataDir: String?) {
    companion object {
        fun parse(args: List<String>): CliOptions? {
            val words = mutableListOf<String>()
            var workDir: String? = null
            var dataDir: String? = null
            val rest = args.iterator()
            while (rest.hasNext()) {
                when (val arg = rest.next()) {
                    "--work-dir" -> workDir = if (rest.hasNext()) rest.next() else return null
                    "--data-dir" -> dataDir = if (rest.hasNext()) rest.next() else return null
                    else -> if (arg.startsWith("-")) return null else words += arg
                }
            }
            val command = when (words.firstOrNull()) {
                null -> CliCommand.Tui
                "run" -> CliCommand.Run.takeIf { words.size == 1 }
                "import" -> words.getOrNull(1)?.takeIf { words.size == 2 }?.let(CliCommand::Import)
                else -> null
            } ?: return null
            return CliOptions(command, workDir, dataDir)
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
fun main(args: Array<String>) {
    if (args.toList() == listOf(VERSION_FLAG)) {
        println("erkin ${CliBuild.VERSION}")
        exitProcess(0)
    }
    val options = CliOptions.parse(args.toList()) ?: usage()
    val root = geteuid() == 0u
    if (!root && options.command.needsTunnel && erkinNetworkManagerRunning() == 0) {
        fail("NetworkManager is not running, so erkin cannot ask it for a TUN interface. Run erkin as root (sudo erkin) to let it create the interface itself")
    }
    val command = when (val command = options.command) {
        is CliCommand.Import -> CliCommand.Import(absolute(command.config) ?: fail("cannot read ${command.config}"))
        else -> command
    }
    val dataDir = prepared(options.dataDir ?: defaultDataDir())
    when (InstanceLock.claim(dataDir)) {
        InstanceClaim.OWNED -> Unit
        InstanceClaim.HELD -> fail("ERKIN is already running in a window or another terminal, close it first")
        InstanceClaim.UNAVAILABLE -> fail("cannot lock $dataDir, pass --data-dir")
    }
    if (AppDatabase.isNewerThanThisBuild(Path(dataDir, AppDatabase.FILE_NAME))) {
        fail("the data in $dataDir was saved by a newer ERKIN and this erkin would erase it, update erkin first")
    }
    val workDir = prepared(options.workDir ?: defaultWorkDir(root))
    val code = CliApp(workDir, dataDir, echoLog = command != CliCommand.Tui).use { app ->
        val stopSignal = CoroutineScope(Dispatchers.IO).async { erkinAwaitStopSignal() }
        runBlocking {
            when (command) {
                is CliCommand.Import -> app.import(Path(command.config))
                CliCommand.Run -> {
                    app.watchUpdates()
                    app.runHeadless(stopSignal)
                }
                CliCommand.Tui -> {
                    app.watchUpdates()
                    runTui(app, stopSignal, Path(workDir, STDERR_FILE))
                }
            }
        }
    }
    exitProcess(code)
}

private suspend fun runTui(app: CliApp, stopSignal: Deferred<Int>, stderrLog: Path): Int = coroutineScope {
    if (isatty(STDIN_FILENO) == 0 || isatty(STDOUT_FILENO) == 0) {
        println("erkin: no terminal to draw on, use 'erkin run' instead")
        return@coroutineScope CliApp.EXIT_FAILED
    }
    lateinit var runner: TuiRunner
    val screen = ErkinApp(app.models) { runner.exit() }
    runner = TuiRunner(screen)
    val stopping = launch { stopSignal.await(); runner.exit() }
    var failure: Throwable? = null
    StderrRedirect.to(stderrLog).use {
        try {
            runner.run(screen.changes)
        } catch (error: Throwable) {
            failure = error
            app.reportTuiFailure(error)
        } finally {
            stopping.cancel()
            app.shutdown()
        }
    }
    failure?.let { error ->
        println("erkin: the terminal interface stopped: ${error.message ?: error::class.simpleName}. Details are in ${app.logFile}")
        return@coroutineScope CliApp.EXIT_FAILED
    }
    CliApp.EXIT_OK
}

@OptIn(ExperimentalForeignApi::class)
private fun defaultWorkDir(root: Boolean): String {
    if (root) return ROOT_WORK_DIR
    val runtime = getenv("XDG_RUNTIME_DIR")?.toKString()?.ifBlank { null } ?: fail("cannot find a runtime directory, pass --work-dir")
    return "$runtime/$APP_DIR"
}

@OptIn(ExperimentalForeignApi::class)
private fun defaultDataDir(): String {
    val home = getenv("HOME")?.toKString()?.ifBlank { null }
        ?: getpwuid(geteuid())?.pointed?.pw_dir?.toKString()?.ifBlank { null }
        ?: fail("cannot find a home directory, pass --data-dir")
    return "$home/$DATA_DIR"
}

private fun absolute(path: String): String? = runCatching { SystemFileSystem.resolve(Path(path)).toString() }.getOrNull()

private fun prepared(dir: String): String {
    SystemFileSystem.createDirectories(Path(dir))
    return absolute(dir) ?: fail("cannot use $dir")
}

private fun usage(): Nothing {
    println(
        """
        usage: erkin [run | import <config.json>] [--work-dir dir] [--data-dir dir] | --version
          erkin                    open the terminal interface
          erkin run                connect without the interface, until SIGINT or SIGTERM
          erkin import <file>      load an ERKIN config export into the local database
          erkin --version          print the version
        """.trimIndent()
    )
    exitProcess(EXIT_USAGE)
}

private fun fail(message: String): Nothing {
    println("erkin: $message")
    exitProcess(CliApp.EXIT_FAILED)
}
