package io.github.yulbax.erkin.cli

import erkincore.erkinAwaitStopSignal
import erkincore.erkinNetworkManagerRunning
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import platform.posix.geteuid
import platform.posix.getenv
import kotlin.system.exitProcess

private const val ROOT_WORK_DIR = "/run/erkin"
private const val APP_DIR = "erkin"
private const val EXIT_USAGE = 2

@OptIn(ExperimentalForeignApi::class)
fun main(args: Array<String>) {
    val options = CliOptions.parse(args.toList()) ?: usage()
    val root = geteuid() == 0u
    if (!root && erkinNetworkManagerRunning() == 0) {
        fail("NetworkManager is not running, so erkin cannot ask it for a TUN interface. Run erkin as root (sudo erkin) to let it create the interface itself")
    }
    val config = runCatching { SystemFileSystem.resolve(Path(options.config)) }.getOrElse { fail("cannot read ${options.config}") }
    val workDir = (options.workDir ?: defaultWorkDir(root)).let { dir ->
        SystemFileSystem.createDirectories(Path(dir))
        SystemFileSystem.resolve(Path(dir)).toString()
    }
    val code = CliApp(workDir).use { app ->
        val stopSignal = CoroutineScope(Dispatchers.IO).async { erkinAwaitStopSignal() }
        runBlocking { app.run(config, stopSignal) }
    }
    exitProcess(code)
}

data class CliOptions(val config: String, val workDir: String?) {
    companion object {
        fun parse(args: List<String>): CliOptions? {
            var config: String? = null
            var workDir: String? = null
            val rest = args.iterator()
            while (rest.hasNext()) {
                when (val arg = rest.next()) {
                    "--work-dir" -> workDir = if (rest.hasNext()) rest.next() else return null
                    else -> if (config == null && !arg.startsWith("-")) config = arg else return null
                }
            }
            return config?.let { CliOptions(it, workDir) }
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun defaultWorkDir(root: Boolean): String {
    if (root) return ROOT_WORK_DIR
    val runtime = getenv("XDG_RUNTIME_DIR")?.toKString()?.ifBlank { null } ?: fail("cannot find a runtime directory, pass --work-dir")
    return "$runtime/$APP_DIR"
}

private fun usage(): Nothing {
    println("usage: erkin <config.json> [--work-dir dir]")
    exitProcess(EXIT_USAGE)
}

private fun fail(message: String): Nothing {
    println("erkin: $message")
    exitProcess(CliApp.EXIT_FAILED)
}
