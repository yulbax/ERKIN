package io.github.yulbax.erkin.util

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.format.char
import kotlinx.datetime.toLocalDateTime
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readString
import kotlinx.io.writeString
import kotlin.time.Clock

enum class LogLevel(val symbol: String) {
    INFO("I"),
    WARN("W"),
    ERROR("E");

    companion object {
        fun fromCore(level: String): LogLevel = when (level) {
            "warning" -> WARN
            "error" -> ERROR
            else -> INFO
        }
    }
}

class FileAppLog(
    private val logFile: Path,
    private val echo: (LogLevel, String, String) -> Unit = { _, _, _ -> }
) : AppLog, LogFeed {
    private val zone = TimeZone.currentSystemDefault()
    private val backupFile = logFile.name.plus(".1").let { name -> logFile.parent?.let { Path(it, name) } ?: Path(name) }
    private val lock = SynchronizedObject()
    private val recent by lazy { MutableStateFlow(load()) }
    private val views = LogSource.entries.associateWith { SourceLog(it) }

    override val entries: StateFlow<List<String>> get() = recent.asStateFlow()

    override fun i(tag: String, message: String) = write(LogSource.APP, LogLevel.INFO, tag, message, null)

    override fun w(tag: String, message: String, t: Throwable?) = write(LogSource.APP, LogLevel.WARN, tag, message, t)

    override fun e(tag: String, message: String, t: Throwable?) = write(LogSource.APP, LogLevel.ERROR, tag, message, t)

    override fun of(source: LogSource): AppLog = views.getValue(source)

    fun dump(): String = synchronized(lock) {
        if (SystemFileSystem.exists(logFile)) readText(logFile) else "(empty)"
    }

    fun clear() = synchronized(lock) {
        runCatching { SystemFileSystem.delete(logFile, mustExist = false) }
        runCatching { SystemFileSystem.delete(backupFile, mustExist = false) }
        recent.value = emptyList()
    }

    private fun write(source: LogSource, level: LogLevel, tag: String, message: String, t: Throwable?) {
        val text = buildString {
            append(redactSensitiveData(message))
            if (t != null) {
                append('\n')
                append(redactSensitiveData(t.stackTraceToString()).trimEnd())
            }
        }
        echo(level, tag.ifEmpty { source.label }, text)
        val label = if (tag.isEmpty()) level.symbol else "${level.symbol}/$tag"
        val entry = "[${source.label}] ${TIME_FORMAT.format(Clock.System.now().toLocalDateTime(zone))} $label: $text"
        synchronized(lock) {
            val loaded = recent.value
            runCatching {
                logFile.parent?.let(SystemFileSystem::createDirectories)
                if ((SystemFileSystem.metadataOrNull(logFile)?.size ?: 0) > MAX_BYTES) {
                    SystemFileSystem.delete(backupFile, mustExist = false)
                    runCatching { SystemFileSystem.atomicMove(logFile, backupFile) }
                }
                SystemFileSystem.sink(logFile, append = true).buffered().use { it.writeString(entry + "\n") }
            }
            recent.value = (loaded + entry).takeLast(MAX_ENTRIES)
        }
    }

    private fun load(): List<String> {
        val lines = runCatching { if (SystemFileSystem.exists(logFile)) readText(logFile).removeSuffix("\n").takeIf { it.isNotEmpty() }?.lines().orEmpty() else emptyList() }
            .getOrDefault(emptyList())
        val entries = mutableListOf<String>()
        lines.forEach { line ->
            if (ENTRY_START.containsMatchIn(line) || entries.isEmpty()) entries += line else entries[entries.lastIndex] += "\n" + line
        }
        return entries.takeLast(MAX_ENTRIES)
    }

    private fun readText(path: Path): String = SystemFileSystem.source(path).buffered().use { it.readString() }

    private inner class SourceLog(private val source: LogSource) : AppLog {
        override fun i(tag: String, message: String) = write(source, LogLevel.INFO, tag, message, null)

        override fun w(tag: String, message: String, t: Throwable?) = write(source, LogLevel.WARN, tag, message, t)

        override fun e(tag: String, message: String, t: Throwable?) = write(source, LogLevel.ERROR, tag, message, t)

        override fun of(source: LogSource): AppLog = this@FileAppLog.of(source)
    }

    private companion object {
        const val MAX_BYTES = 1024 * 1024L
        const val MAX_ENTRIES = 2000
        val TIME_FORMAT = LocalDateTime.Format {
            monthNumber()
            char('-')
            day()
            char(' ')
            hour()
            char(':')
            minute()
            char(':')
            second()
            char('.')
            secondFraction(3)
        }
        val ENTRY_START = Regex("^(\\[[a-z]+] )?\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}\\.\\d{3} ")
    }
}
