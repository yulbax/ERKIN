package io.github.yulbax.erkin.util

import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readString

class CrashLog(private val log: AppLog) {
    fun uncaught(error: Throwable, thread: String? = null) =
        log.e(CRASH, "unhandled error" + thread?.let { " on thread $it" }.orEmpty(), error)

    fun collectCoreCrash(file: Path) {
        if (!SystemFileSystem.exists(file)) return
        val report = runCatching { SystemFileSystem.source(file).buffered().use { it.readString() } }.getOrDefault("").trim()
        runCatching { SystemFileSystem.delete(file, mustExist = false) }
        if (report.isNotEmpty()) log.e(CRASH, "the core crashed\n" + report.take(CORE_REPORT_LIMIT))
    }

    fun previousRunEnded(level: LogLevel, report: String) = when (level) {
        LogLevel.INFO -> log.i(EXIT, report)
        LogLevel.WARN -> log.w(EXIT, report)
        LogLevel.ERROR -> log.e(EXIT, report)
    }

    private companion object {
        const val CRASH = "Crash"
        const val EXIT = "ProcessExit"
        const val CORE_REPORT_LIMIT = 32 * 1024
    }
}

expect fun CrashLog.catchUncaught()
