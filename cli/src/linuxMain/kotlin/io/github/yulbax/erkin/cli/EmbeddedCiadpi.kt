package io.github.yulbax.erkin.cli

import erkincore.erkin_ciadpi_image
import erkincore.erkin_ciadpi_size
import io.github.yulbax.erkin.util.AppLog
import io.github.yulbax.erkin.vpn.core.ByeDpiProcess
import io.matthewnelson.kmp.process.OutputFeed
import io.matthewnelson.kmp.process.Process
import io.matthewnelson.kmp.process.Signal
import io.matthewnelson.kmp.process.Stdio
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.convert
import kotlinx.cinterop.cstr
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.plus
import kotlinx.cinterop.ptr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import platform.posix.SIGKILL
import platform.posix.SIGTERM
import platform.posix.kill
import platform.posix.EINTR
import platform.posix.errno
import platform.posix.getpid
import platform.posix.syscall
import platform.posix.write
import kotlin.concurrent.Volatile
import kotlin.time.Duration.Companion.seconds

class EmbeddedCiadpi(private val protectPath: String, private val log: AppLog) : ByeDpiProcess {
    private val lock = SynchronizedObject()
    @Volatile private var process: Process? = null

    override val isRunning: Boolean get() = process != null

    override fun start(port: Int, args: List<String>, onUnexpectedExit: (code: Int) -> Unit) {
        synchronized(lock) { launch(port, args, onUnexpectedExit) }
    }

    private fun launch(port: Int, args: List<String>, onUnexpectedExit: (code: Int) -> Unit) {
        if (process != null) return
        val started = Process.Builder(CiadpiImage.path)
            .args("-i", LOOPBACK, "-p", port.toString(), "-P", protectPath)
            .args(args)
            .stdin(Stdio.Null)
            .stdout(Stdio.Pipe)
            .stderr(Stdio.Pipe)
            .destroySignal(Signal.SIGTERM)
            .createProcess()
        process = started
        val output = OutputTail()
        started.stdoutFeed(output).stderrFeed(output)
        log.i(TAG, "ciadpi started on port $port args=$args")
        CoroutineScope(Dispatchers.IO).launch {
            val code = started.waitForAsync()
            if (process !== started) return@launch
            val tail = output.joined()
            log.w(TAG, "ciadpi exited with code $code" + if (tail.isNotBlank()) ": $tail" else "")
            onUnexpectedExit(code)
        }
    }

    override fun stop() {
        val current = synchronized(lock) { process.also { process = null } } ?: return
        kill(current.pid(), SIGTERM)
        if (current.waitFor(STOP_TIMEOUT) == null) {
            log.w(TAG, "ciadpi did not stop in $STOP_TIMEOUT, killing it")
            kill(current.pid(), SIGKILL)
            current.waitFor(STOP_TIMEOUT)
        }
        current.destroy()
    }

    private class OutputTail : OutputFeed {
        private val lock = SynchronizedObject()
        private val lines = ArrayDeque<String>()

        override fun onOutput(line: String?) {
            if (line == null) return
            synchronized(lock) {
                lines.addLast(line)
                if (lines.size > OUTPUT_LINES) lines.removeFirst()
            }
        }

        fun joined(): String = synchronized(lock) { lines.joinToString(" | ") }
    }

    private companion object {
        const val TAG = "Ciadpi"
        const val LOOPBACK = "127.0.0.1"
        const val OUTPUT_LINES = 10
        val STOP_TIMEOUT = 3.seconds
    }
}

@OptIn(ExperimentalForeignApi::class)
object CiadpiImage {
    private const val NAME = "ciadpi"
    private const val SYS_MEMFD_CREATE = 319L
    private const val MFD_CLOEXEC = 1

    val processName: String = "memfd:$NAME"

    val path: String by lazy { "/proc/${getpid()}/fd/${load()}" }

    private fun load(): Int {
        val fd = memScoped { syscall(SYS_MEMFD_CREATE, NAME.cstr.ptr, MFD_CLOEXEC).toInt() }
        check(fd >= 0) { "memfd_create failed (errno $errno)" }
        val image = checkNotNull(erkin_ciadpi_image())
        val size = erkin_ciadpi_size().toLong()
        var offset = 0L
        while (offset < size) {
            val written = write(fd, image + offset, (size - offset).convert())
            if (written < 0 && errno == EINTR) continue
            check(written > 0) { "could not load ciadpi into memory (errno $errno)" }
            offset += written
        }
        return fd
    }
}
