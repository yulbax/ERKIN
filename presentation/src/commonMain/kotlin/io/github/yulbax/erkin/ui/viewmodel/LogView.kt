package io.github.yulbax.erkin.ui.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.yulbax.erkin.util.LogLevel

class LogLine(val raw: String, val sequence: Long) {
    private val match = HEADER.find(raw)
    val level: LogLevel = match?.groupValues?.get(LEVEL_GROUP)?.let { symbol -> LogLevel.entries.first { it.symbol == symbol } } ?: LogLevel.INFO
    val time: String = match?.groupValues?.get(TIME_GROUP).orEmpty()
    val origin: String = match?.let { it.groupValues[TAG_GROUP].ifEmpty { it.groupValues[SOURCE_GROUP] } }.orEmpty()
    val message: String = match?.groupValues?.get(BODY_GROUP) ?: raw

    val full: String get() = if (origin.isEmpty()) message else "$origin: $message"

    val summary: String
        get() {
            val lines = full.lines()
            return if (lines.size > 1) "${lines.first()} …" else lines.first()
        }

    val multiline: Boolean get() = '\n' in message

    fun matches(query: String): Boolean = query.isEmpty() || raw.contains(query, ignoreCase = true)

    private companion object {
        const val SOURCE_GROUP = 1
        const val TIME_GROUP = 2
        const val LEVEL_GROUP = 3
        const val TAG_GROUP = 4
        const val BODY_GROUP = 5
        val HEADER = Regex("^\\[([a-z]+)] \\d{2}-\\d{2} (\\d{2}:\\d{2}:\\d{2})\\.\\d{3} ([IWE])(?:/([^:]*))?: (.*)$", RegexOption.DOT_MATCHES_ALL)
    }
}

class LogColors(val text: Int, val time: Int, private val info: Int, private val warning: Int, private val error: Int) {
    fun level(level: LogLevel): Int = when (level) {
        LogLevel.INFO -> info
        LogLevel.WARN -> warning
        LogLevel.ERROR -> error
    }

    fun message(level: LogLevel): Int = if (level == LogLevel.INFO) text else level(level)

    companion object {
        val Dark = LogColors(text = 0xE6E0E9, time = 0x938F99, info = 0xCAC4D0, warning = 0xF9A825, error = 0xF2B8B5)
        val Light = LogColors(text = 0x1D1B20, time = 0x79747E, info = 0x49454F, warning = 0x945F00, error = 0xB3261E)
    }
}

class LogView {
    var query by mutableStateOf("")
        private set
    var minLevel by mutableStateOf(LogLevel.INFO)
        private set
    private var parsedFrom: List<String> = emptyList()
    private var parsed: List<LogLine> = emptyList()
    private var firstSequence = 0L

    fun visible(entries: List<String>): List<LogLine> = parse(entries).filter { it.level >= minLevel && it.matches(query) }

    fun search(text: String) {
        query = text
    }

    fun showFrom(level: LogLevel) {
        minLevel = level
    }

    private fun parse(entries: List<String>): List<LogLine> {
        if (entries === parsedFrom) return parsed
        val dropped = droppedBefore(parsedFrom, entries)
        firstSequence += dropped
        val kept = parsed.drop(dropped)
        val reused = kept.indices.firstOrNull { it >= entries.size || kept[it].raw !== entries[it] } ?: kept.size
        parsed = kept.take(reused) + entries.drop(reused).mapIndexed { index, raw -> LogLine(raw, firstSequence + reused + index) }
        parsedFrom = entries
        return parsed
    }

    private fun droppedBefore(previous: List<String>, current: List<String>): Int {
        val head = current.firstOrNull() ?: return previous.size
        return previous.indexOfFirst { it === head }.takeIf { it >= 0 } ?: previous.size
    }
}
