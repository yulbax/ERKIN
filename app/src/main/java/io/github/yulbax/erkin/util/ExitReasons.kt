package io.github.yulbax.erkin.util

import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@RequiresApi(Build.VERSION_CODES.R)
class ExitReasons(private val context: Context, private val crashes: CrashLog) {
    private val seen = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    fun record() {
        val exits = runCatching {
            context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 0)
        }.getOrDefault(emptyList())
        val last = seen.getLong(LAST_SEEN, 0L)
        val fresh = exits.filter { it.timestamp > last }.sortedBy { it.timestamp }
        fresh.forEach { exit -> exit.level()?.let { crashes.previousRunEnded(it, exit.report()) } }
        fresh.lastOrNull()?.let { seen.edit().putLong(LAST_SEEN, it.timestamp).apply() }
    }

    private fun ApplicationExitInfo.level(): LogLevel? = when (reason) {
        ApplicationExitInfo.REASON_CRASH -> null
        ApplicationExitInfo.REASON_ANR,
        ApplicationExitInfo.REASON_CRASH_NATIVE,
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> LogLevel.ERROR
        ApplicationExitInfo.REASON_EXIT_SELF -> LogLevel.ERROR.takeIf { status != 0 }
        else -> LogLevel.WARN.takeIf { importance <= RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE }
    }

    private fun ApplicationExitInfo.report(): String = buildString {
        append("the previous run ended at ").append(TIME.format(Instant.ofEpochMilli(timestamp)))
        append(": ").append(cause()).append(", ").append(state())
        description?.takeIf { it.isNotBlank() }?.let { append(" (").append(it).append(')') }
        if (reason == ApplicationExitInfo.REASON_ANR) mainThread()?.let { append('\n').append(it) }
    }

    private fun ApplicationExitInfo.cause(): String = when (reason) {
        ApplicationExitInfo.REASON_ANR -> "not responding (ANR)"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
        ApplicationExitInfo.REASON_EXIT_SELF -> "exited with code $status"
        ApplicationExitInfo.REASON_SIGNALED -> "killed by signal $status"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "killed for low memory"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "killed for excessive resource use"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "stopped on request"
        ApplicationExitInfo.REASON_USER_STOPPED -> "stopped with its user"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "killed after a permission change"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "killed because a dependency died"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "failed to start"
        ApplicationExitInfo.REASON_OTHER -> "killed by the system"
        REASON_FREEZER -> "killed while frozen"
        REASON_PACKAGE_STATE_CHANGE -> "killed after a package state change"
        REASON_PACKAGE_UPDATED -> "stopped for an update"
        else -> "ended for reason $reason"
    }

    private fun ApplicationExitInfo.state(): String = when {
        importance <= RunningAppProcessInfo.IMPORTANCE_FOREGROUND -> "on screen"
        importance <= RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE -> "with a foreground service"
        else -> "in the background"
    }

    private fun ApplicationExitInfo.mainThread(): String? = runCatching {
        traceInputStream?.bufferedReader()?.use { trace ->
            trace.lineSequence().dropWhile { !it.startsWith("\"main\"") }.takeWhile { it.isNotBlank() }.take(ANR_LINES).joinToString("\n")
        }
    }.getOrNull()?.takeIf { it.isNotEmpty() }

    private companion object {
        const val PREFERENCES = "exit_reasons"
        const val LAST_SEEN = "last_seen"
        const val ANR_LINES = 60
        const val REASON_FREEZER = 14
        const val REASON_PACKAGE_STATE_CHANGE = 15
        const val REASON_PACKAGE_UPDATED = 16
        val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())
    }
}
