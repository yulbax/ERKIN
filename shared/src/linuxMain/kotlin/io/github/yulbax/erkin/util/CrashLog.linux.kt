package io.github.yulbax.erkin.util

import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ReportUnhandledExceptionHook
import kotlin.native.setUnhandledExceptionHook
import kotlin.native.terminateWithUnhandledException

@OptIn(ExperimentalNativeApi::class)
actual fun CrashLog.catchUncaught() {
    var previous: ReportUnhandledExceptionHook? = null
    previous = setUnhandledExceptionHook { error ->
        runCatching { uncaught(error) }
        previous?.invoke(error) ?: terminateWithUnhandledException(error)
    }
}
