package io.github.yulbax.erkin.util

actual fun CrashLog.catchUncaught() {
    val previous = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { thread, error ->
        runCatching { uncaught(error, thread.name) }
        previous?.uncaughtException(thread, error) ?: error.printStackTrace()
    }
}
