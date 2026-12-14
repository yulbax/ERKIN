package io.github.yulbax.erkin.util

import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

object DiagnosticsReport {
    fun build(
        environment: List<Pair<String, String>>,
        log: String,
        servers: List<String> = emptyList()
    ): String = buildString {
        append("=== ERKIN diagnostics ===\n")
        val zone = TimeZone.currentSystemDefault()
        append("time: ").append(Clock.System.now().toLocalDateTime(zone)).append(' ').append(zone).append('\n')
        environment.forEach { (key, value) -> append(key).append(": ").append(value).append('\n') }
        append("\n=== servers ===\n")
        if (servers.isEmpty()) append("(none)\n") else servers.forEach { append(it).append('\n') }
        append("\n=== log ===\n")
        append(redactSensitiveData(log))
    }
}
