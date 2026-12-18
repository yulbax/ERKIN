@file:OptIn(ExperimentalForeignApi::class)

package io.github.yulbax.erkin.cli.tui

import cnames.structs.ot_context
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.allocPointerTo
import kotlinx.cinterop.convert
import kotlinx.cinterop.free
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.plus
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import opentui.OT_CONTEXT_ABI_VERSION
import opentui.OT_CONTROL_CAPABILITY_RESPONSE
import opentui.OT_INPUT_EXPECT_CURSOR_POSITION
import opentui.OT_INPUT_KEY
import opentui.OT_INPUT_KEY_BACKSPACE
import opentui.OT_INPUT_KEY_DELETE
import opentui.OT_INPUT_KEY_DOWN
import opentui.OT_INPUT_KEY_END
import opentui.OT_INPUT_KEY_ENTER
import opentui.OT_INPUT_KEY_ESCAPE
import opentui.OT_INPUT_KEY_F1
import opentui.OT_INPUT_KEY_HOME
import opentui.OT_INPUT_KEY_KP_ENTER
import opentui.OT_INPUT_KEY_LEFT
import opentui.OT_INPUT_KEY_PAGE_DOWN
import opentui.OT_INPUT_KEY_PAGE_UP
import opentui.OT_INPUT_KEY_RELEASE
import opentui.OT_INPUT_KEY_RIGHT
import opentui.OT_INPUT_KEY_TAB
import opentui.OT_INPUT_KEY_UP
import opentui.OT_INPUT_MOD_ALT
import opentui.OT_INPUT_MOD_CTRL
import opentui.OT_INPUT_MOD_SHIFT
import opentui.OT_INPUT_MOUSE
import opentui.OT_INPUT_MOUSE_DOWN
import opentui.OT_INPUT_MOUSE_SCROLL
import opentui.OT_INPUT_PASTE
import opentui.OT_INPUT_REPLY
import opentui.OT_KITTY_KEYBOARD_ALTERNATE_KEYS
import opentui.OT_KITTY_KEYBOARD_DISAMBIGUATE
import opentui.OT_OK
import opentui.OT_WIDTH_METHOD_UNICODE
import opentui.ot_edit_measure_text
import opentui.ot_session_get_capabilities
import opentui.ot_session_capabilities
import opentui.OT_PUMP_AGAIN
import opentui.OT_PUMP_OUTPUT_PENDING
import opentui.OT_PUMP_WAIT_UNTIL
import opentui.OT_RENDER_FAILED
import opentui.OT_RENDER_SKIPPED
import opentui.OT_SESSION_CLOSED_STATE
import opentui.OT_SESSION_REMOTE_AUTO
import opentui.OT_TERMINAL_ACTIVE
import opentui.OT_TERMINAL_ALTERNATE_SCREEN
import opentui.OT_TERMINAL_CANCELLED
import opentui.OT_TERMINAL_FAILED
import opentui.OT_TERMINAL_MOUSE
import opentui.ot_context_create
import opentui.ot_context_destroy
import opentui.ot_context_options
import opentui.ot_handle
import opentui.ot_input_drain
import opentui.ot_input_event
import opentui.ot_scene_frame_commit
import opentui.ot_scene_frame_request
import opentui.ot_scene_paint
import opentui.ot_session_attach_renderer_with_env
import opentui.ot_session_clipboard
import opentui.ot_session_close
import opentui.ot_session_control
import opentui.ot_session_control_options
import opentui.ot_session_create
import opentui.ot_session_destroy
import opentui.ot_session_drain_stdout
import opentui.ot_session_drop_output
import opentui.ot_session_get_state
import opentui.ot_session_get_terminal_state
import opentui.ot_session_input_expect
import opentui.ot_session_input_feed
import opentui.ot_session_options
import opentui.ot_session_pump
import opentui.ot_session_pump_result
import opentui.ot_session_renderer_env_options
import opentui.ot_session_resize_renderer
import opentui.ot_session_setup_terminal
import opentui.ot_session_terminal_options
import platform.posix.CLOCK_MONOTONIC
import platform.posix.EINTR
import platform.posix.F_GETFL
import platform.posix.F_SETFL
import platform.posix.O_NONBLOCK
import platform.posix.POLLIN
import platform.posix.STDIN_FILENO
import platform.posix.STDOUT_FILENO
import platform.posix.TCSANOW
import platform.posix.TIOCGWINSZ
import platform.posix.cfmakeraw
import platform.posix.clock_gettime
import platform.posix.close
import platform.posix.errno
import platform.posix.fcntl
import platform.posix.getenv
import platform.posix.ioctl
import platform.posix.pipe
import platform.posix.poll
import platform.posix.pollfd
import platform.posix.read
import platform.posix.tcgetattr
import platform.posix.tcsetattr
import platform.posix.termios
import platform.posix.timespec
import platform.posix.usleep
import platform.posix.winsize
import platform.posix.write

internal sealed interface TerminalEvent {
    data class Input(val input: TuiInput) : TerminalEvent
    data class Click(val x: Int, val y: Int) : TerminalEvent
    data class Wheel(val by: Int) : TerminalEvent
    data object Interrupt : TerminalEvent
    data object Repaint : TerminalEvent
    data object Wake : TerminalEvent
    data object PasteClipboard : TerminalEvent
}

internal class TuiFailure(operation: String, status: Int) : IllegalStateException("$operation failed with status $status")

internal fun check(operation: String, status: Int) {
    if (status != OT_OK) throw TuiFailure(operation, status)
}

internal val ABI = OT_CONTEXT_ABI_VERSION

internal class Terminal private constructor(val context: CPointer<ot_context>, val session: CPointer<ot_handle>) {
    private val saved = nativeHeap.alloc<termios>()
    private val wakePipe = IntArray(2)
    private val wakeLock = SynchronizedObject()
    private var wakeClosed = false
    private val origin = monotonicNs()
    private val readBuffer = ByteArray(READ_BYTES)
    private val records = nativeHeap.allocArray<ot_input_event>(RECORDS)
    private val payload = nativeHeap.allocArray<UByteVar>(PAYLOAD_BYTES)
    private var capabilityUntil = 0uL
    private var expecting = false
    private var parserDeadline = 0uL
    private var pumpDeadline = 0uL
    private var rawMode = false
    var size: TerminalSize = TerminalSize(DEFAULT_COLUMNS, DEFAULT_ROWS)
        private set

    private fun now(): ULong = monotonicNs() - origin

    private fun start() {
        size = measure() ?: size
        attachRenderer()
        enterRawMode()
        openWakePipe()
        memScoped {
            val options = alloc<ot_session_terminal_options> {
                struct_size = sizeOf<ot_session_terminal_options>().toUInt()
                abi_version = ABI
                flags = OT_TERMINAL_ALTERNATE_SCREEN or OT_TERMINAL_MOUSE
                kitty_keyboard_flags = OT_KITTY_KEYBOARD_DISAMBIGUATE or OT_KITTY_KEYBOARD_ALTERNATE_KEYS
            }
            check("ot_session_setup_terminal", ot_session_setup_terminal(context, session, options.ptr))
        }
        capabilityUntil = now() + CAPABILITY_WINDOW_NS
        driveUntilActive()
        expect(true)
    }

    private fun attachRenderer() = memScoped {
        val environment = forwardedEnvironment()
        val options = alloc<ot_session_renderer_env_options> {
            struct_size = sizeOf<ot_session_renderer_env_options>().toUInt()
            abi_version = ABI
            width = size.columns.toUInt()
            height = size.rows.toUInt()
            remote_mode = OT_SESSION_REMOTE_AUTO
            entry_count = environment.second.toUInt()
            byte_count = environment.first.size.toUInt()
        }
        val bytes = environment.first
        val status = if (bytes.isEmpty()) {
            ot_session_attach_renderer_with_env(context, session, options.ptr, null)
        } else {
            bytes.usePinned { ot_session_attach_renderer_with_env(context, session, options.ptr, it.addressOf(0).reinterpret()) }
        }
        check("ot_session_attach_renderer_with_env", status)
    }

    private fun forwardedEnvironment(): Pair<ByteArray, Int> {
        val out = mutableListOf<Byte>()
        var count = 0
        FORWARDED_ENVIRONMENT.forEach { name ->
            val value = getenv(name)?.toKString() ?: return@forEach
            if (value.isEmpty()) return@forEach
            val key = name.encodeToByteArray()
            val bytes = value.encodeToByteArray()
            out += littleEndian(key.size)
            out += littleEndian(bytes.size)
            out += key.toList()
            out += bytes.toList()
            count++
        }
        return out.toByteArray() to count
    }

    private fun littleEndian(value: Int): List<Byte> = List(4) { (value shr (it * 8)).toByte() }

    private fun enterRawMode() {
        tcgetattr(STDIN_FILENO, saved.ptr)
        memScoped {
            val raw = alloc<termios>()
            tcgetattr(STDIN_FILENO, raw.ptr)
            cfmakeraw(raw.ptr)
            tcsetattr(STDIN_FILENO, TCSANOW, raw.ptr)
        }
        rawMode = true
    }

    private fun openWakePipe() {
        wakePipe.usePinned { pipe(it.addressOf(0)) }
        wakePipe.forEach { fcntl(it, F_SETFL, fcntl(it, F_GETFL) or O_NONBLOCK) }
    }

    private fun driveUntilActive() {
        val deadline = now() + MODE_CHANGE_NS
        while (true) {
            flush()
            val state = terminalState()
            if (state == OT_TERMINAL_ACTIVE) return
            if (state == OT_TERMINAL_FAILED || state == OT_TERMINAL_CANCELLED || now() > deadline) {
                throw TuiFailure("terminal setup", state.toInt())
            }
            usleep(SETTLE_US)
        }
    }

    private fun terminalState(): UInt = memScoped {
        val state = alloc<UIntVar>()
        check("ot_session_get_terminal_state", ot_session_get_terminal_state(context, session, state.ptr))
        state.value
    }

    private fun expect(replies: Boolean) {
        expecting = replies
        val flags = if (replies) OT_INPUT_EXPECT_CURSOR_POSITION else 0u
        check("ot_session_input_expect", ot_session_input_expect(context, session, flags))
    }

    fun flush() = memScoped {
        pumpDeadline = 0uL
        val result = alloc<ot_session_pump_result>()
        val written = alloc<UIntVar>()
        repeat(FLUSH_STEPS) {
            result.struct_size = sizeOf<ot_session_pump_result>().toUInt()
            result.abi_version = ABI
            check("ot_session_pump", ot_session_pump(context, session, now(), PUMP_BUDGET, result.ptr))
            when (result.status) {
                OT_PUMP_AGAIN -> Unit
                OT_PUMP_OUTPUT_PENDING -> {
                    check("ot_session_drain_stdout", ot_session_drain_stdout(context, session, DRAIN_BYTES, written.ptr))
                    if (written.value == 0u) usleep(SETTLE_US)
                }
                OT_PUMP_WAIT_UNTIL -> {
                    pumpDeadline = result.deadline_ns
                    return@memScoped
                }
                else -> return@memScoped
            }
        }
    }

    fun copy(text: String): Boolean {
        val bytes = text.encodeToByteArray()
        if (bytes.isEmpty()) return false
        val accepted = memScoped {
            val written = alloc<UIntVar>()
            val status = bytes.usePinned { ot_session_clipboard(context, session, SYSTEM_CLIPBOARD, it.addressOf(0).reinterpret(), bytes.size.toUInt(), written.ptr) }
            status == OT_OK && written.value > 0u
        }
        if (accepted) flush()
        return accepted
    }

    fun textMeasure(): TextMeasure {
        val method = memScoped {
            val capabilities = alloc<ot_session_capabilities> {
                struct_size = sizeOf<ot_session_capabilities>().toUInt()
                abi_version = ABI
            }
            if (ot_session_get_capabilities(context, session, capabilities.ptr) == OT_OK) capabilities.width_method else OT_WIDTH_METHOD_UNICODE
        }
        return TextMeasure { text -> measure(text, method) }
    }

    private fun measure(text: String, method: UInt): Int {
        val bytes = text.encodeToByteArray()
        if (bytes.isEmpty()) return 0
        return memScoped {
            val width = alloc<UIntVar>()
            val status = bytes.usePinned { pinned -> ot_edit_measure_text(context, pinned.addressOf(0).reinterpret(), bytes.size.toUInt(), method, 0u, width.ptr) }
            if (status == OT_OK) width.value.toInt() else text.length
        }
    }

    fun present(force: Boolean): Boolean = memScoped {
        val frame = alloc<ot_scene_frame_request> {
            struct_size = sizeOf<ot_scene_frame_request>().toUInt()
            abi_version = ABI
        }
        val background = allocArray<kotlinx.cinterop.UShortVar>(4)
        background.color(Theme.current.surface)
        check("ot_scene_paint", ot_scene_paint(context, session, background, 1u, 0u, frame.ptr))
        val status = alloc<UIntVar>()
        check("ot_scene_frame_commit", ot_scene_frame_commit(context, session, frame.ptr, if (force) 1u else 0u, status.ptr))
        flush()
        status.value != OT_RENDER_SKIPPED && status.value != OT_RENDER_FAILED
    }

    fun refreshSize(): Boolean {
        val measured = measure() ?: return false
        if (measured == size) return false
        size = measured
        check("ot_session_resize_renderer", ot_session_resize_renderer(context, session, measured.columns.toUInt(), measured.rows.toUInt()))
        return true
    }

    private fun measure(): TerminalSize? = memScoped {
        val window = alloc<winsize>()
        val measured = listOf(STDOUT_FILENO, STDIN_FILENO).firstNotNullOfOrNull { fd ->
            if (ioctl(fd, TIOCGWINSZ.convert(), window.ptr) == 0 && window.ws_col.toInt() > 0 && window.ws_row.toInt() > 0) {
                TerminalSize(window.ws_col.toInt(), window.ws_row.toInt())
            } else {
                null
            }
        }
        measured
    }

    fun wake() = synchronized(wakeLock) {
        if (wakeClosed) return@synchronized
        val byte = ByteArray(1)
        byte.usePinned { write(wakePipe[1], it.addressOf(0), 1u) }
    }

    fun await(timeoutMs: Int): List<TerminalEvent> = memScoped {
        val events = mutableListOf<TerminalEvent>()
        if (expecting && now() >= capabilityUntil) {
            expect(false)
            feed(ByteArray(0), 0, events)
        }
        val fds = allocArray<pollfd>(2)
        fds[0].fd = STDIN_FILENO
        fds[0].events = POLLIN.toShort()
        fds[1].fd = wakePipe[0]
        fds[1].events = POLLIN.toShort()
        val ready = poll(fds, 2u.convert(), waitFor(timeoutMs))
        if (ready < 0 && errno != EINTR) throw TuiFailure("poll", errno)
        if (ready > 0 && fds[1].revents.toInt() and POLLIN != 0) {
            drainWakePipe()
            events += TerminalEvent.Wake
        }
        if (ready > 0 && fds[0].revents.toInt() != 0) {
            val count = readBuffer.usePinned { read(STDIN_FILENO, it.addressOf(0), READ_BYTES.toULong()) }
            when {
                count > 0 -> feed(readBuffer, count.toInt(), events)
                count == 0L || errno != EINTR -> events += TerminalEvent.Interrupt
            }
        } else if (parserDeadline != 0uL && now() >= parserDeadline) {
            feed(ByteArray(0), 0, events)
        }
        if (pumpDeadline != 0uL && now() >= pumpDeadline) flush()
        events
    }

    private fun waitFor(timeoutMs: Int): Int {
        val deadlines = listOfNotNull(parserDeadline.takeIf { it != 0uL }, pumpDeadline.takeIf { it != 0uL }, capabilityUntil.takeIf { expecting })
        val nearest = deadlines.minOrNull() ?: return timeoutMs
        val until = ((nearest.toLong() - now().toLong()) / NS_PER_MS).toInt().coerceAtLeast(0) + 1
        return minOf(timeoutMs, until)
    }

    private fun drainWakePipe() {
        val sink = ByteArray(WAKE_BYTES)
        sink.usePinned {
            do {
                val count = read(wakePipe[0], it.addressOf(0), WAKE_BYTES.toULong())
            } while (count > 0)
        }
    }

    private fun feed(bytes: ByteArray, count: Int, events: MutableList<TerminalEvent>) = memScoped {
        val drain = alloc<ot_input_drain>()
        var offset = 0
        bytes.usePinned { pinned ->
            do {
                drain.struct_size = sizeOf<ot_input_drain>().toUInt()
                drain.abi_version = ABI
                val start = if (count == 0) null else (pinned.addressOf(0) + offset)!!.reinterpret<UByteVar>()
                check(
                    "ot_session_input_feed",
                    ot_session_input_feed(context, session, start, (count - offset).toUInt(), now(), records, RECORDS.toUInt(), payload, PAYLOAD_BYTES.toUInt(), drain.ptr)
                )
                parserDeadline = drain.deadline_ns
                repeat(drain.count.toInt()) { translate(records[it], events) }
                offset += drain.consumed.toInt()
            } while (offset < count && (drain.consumed > 0u || drain.count > 0u))
        }
    }

    private fun translate(record: ot_input_event, events: MutableList<TerminalEvent>) {
        when (record.kind.toUInt()) {
            OT_INPUT_KEY -> key(record)?.let(events::add)
            OT_INPUT_MOUSE -> mouse(record)?.let(events::add)
            OT_INPUT_PASTE -> textOf(record).takeIf { it.isNotEmpty() }?.let { events += TerminalEvent.Input(TuiInput.Typed(it)) }
            OT_INPUT_REPLY -> if (reply(record)) events += TerminalEvent.Repaint
        }
    }

    private fun key(record: ot_input_event): TerminalEvent? {
        if (record.action.toUInt() == OT_INPUT_KEY_RELEASE) return null
        val modifiers = record.modifiers.toUInt()
        val control = modifiers and OT_INPUT_MOD_CTRL != 0u
        val code = record.code
        val base = record.base_code.takeIf { it != 0u } ?: code
        if (control && (base == 'c'.code.toUInt() || base == 'C'.code.toUInt())) return TerminalEvent.Interrupt
        if (control && (base == 'v'.code.toUInt() || base == 'V'.code.toUInt())) return TerminalEvent.PasteClipboard
        if (control) return null
        val named = when (code) {
            OT_INPUT_KEY_ESCAPE -> TuiKey.ESCAPE
            OT_INPUT_KEY_ENTER, OT_INPUT_KEY_KP_ENTER -> TuiKey.ENTER
            OT_INPUT_KEY_BACKSPACE, BACKSPACE_LEGACY -> TuiKey.BACKSPACE
            OT_INPUT_KEY_TAB -> if (modifiers and OT_INPUT_MOD_SHIFT != 0u) TuiKey.BACKTAB else TuiKey.TAB
            OT_INPUT_KEY_DELETE -> TuiKey.DELETE
            OT_INPUT_KEY_LEFT -> TuiKey.LEFT
            OT_INPUT_KEY_RIGHT -> TuiKey.RIGHT
            OT_INPUT_KEY_UP -> TuiKey.UP
            OT_INPUT_KEY_DOWN -> TuiKey.DOWN
            OT_INPUT_KEY_HOME -> TuiKey.HOME
            OT_INPUT_KEY_END -> TuiKey.END
            OT_INPUT_KEY_PAGE_UP -> TuiKey.PAGE_UP
            OT_INPUT_KEY_PAGE_DOWN -> TuiKey.PAGE_DOWN
            in FUNCTION_KEYS -> TuiKey.function((code - OT_INPUT_KEY_F1).toInt() + 1)
            else -> null
        }
        if (named != null) return TerminalEvent.Input(TuiInput.Key(named))
        if (modifiers and OT_INPUT_MOD_ALT != 0u) return null
        val text = if (record.text_len > 0u) {
            textOf(record)
        } else {
            code.toInt().takeIf { it >= FIRST_PRINTABLE && it < MAX_SCALAR }?.let { buildString { appendCodePoint(it) } }.orEmpty()
        }
        if (text.isEmpty() || text.first().code < FIRST_PRINTABLE) return null
        return TerminalEvent.Input(TuiInput.Typed(text))
    }

    private fun textOf(record: ot_input_event): String =
        if (record.text_len == 0u) "" else payload.plus(record.text_offset.toInt())!!.reinterpret<ByteVar>().readBytes(record.text_len.toInt()).decodeToString()

    private fun StringBuilder.appendCodePoint(code: Int) {
        if (code < SUPPLEMENTARY) {
            append(code.toChar())
        } else {
            val shifted = code - SUPPLEMENTARY
            append((HIGH_SURROGATE + (shifted shr 10)).toChar())
            append((LOW_SURROGATE + (shifted and SURROGATE_MASK)).toChar())
        }
    }

    private fun mouse(record: ot_input_event): TerminalEvent? = when (record.action.toUInt()) {
        OT_INPUT_MOUSE_DOWN -> if (record.code == 0u) TerminalEvent.Click(record.x.toInt(), record.y.toInt()) else null
        OT_INPUT_MOUSE_SCROLL -> when (record.code and 3u) {
            0u -> TerminalEvent.Wheel(-1)
            1u -> TerminalEvent.Wheel(1)
            else -> null
        }
        else -> null
    }

    private fun reply(record: ot_input_event): Boolean = memScoped {
        if (record.raw_len == 0u) return@memScoped false
        val options = alloc<ot_session_control_options> {
            struct_size = sizeOf<ot_session_control_options>().toUInt()
            abi_version = ABI
            kind = OT_CONTROL_CAPABILITY_RESPONSE
        }
        ot_session_control(context, session, options.ptr, payload.plus(record.raw_offset.toInt()), record.raw_len) == OT_OK
    }

    fun close() {
        runCatching { shutdownSession() }
        if (rawMode) tcsetattr(STDIN_FILENO, TCSANOW, saved.ptr)
        synchronized(wakeLock) {
            wakeClosed = true
            wakePipe.forEach { if (it > 0) platform.posix.close(it) }
        }
        nativeHeap.free(saved)
        nativeHeap.free(records)
        nativeHeap.free(payload)
        ot_session_destroy(context, session)
        nativeHeap.free(session)
        ot_context_destroy(context)
    }

    private fun shutdownSession() {
        check("ot_session_close", ot_session_close(context, session))
        var deadline = now() + MODE_CHANGE_NS
        var dropped = false
        while (sessionState() != OT_SESSION_CLOSED_STATE) {
            flush()
            if (now() > deadline) {
                if (dropped) return
                ot_session_drop_output(context, session)
                dropped = true
                deadline = now() + MODE_CHANGE_NS
            }
            usleep(SETTLE_US)
        }
    }

    private fun sessionState(): UInt = memScoped {
        val state = alloc<UIntVar>()
        check("ot_session_get_state", ot_session_get_state(context, session, state.ptr))
        state.value
    }

    companion object {
        fun open(): Terminal = memScoped {
            val options = alloc<ot_context_options> {
                struct_size = sizeOf<ot_context_options>().toUInt()
                abi_version = ABI
                object_capacity = OBJECT_CAPACITY
                render_cells_max = RENDER_CELLS_MAX
            }
            val out = allocPointerTo<ot_context>()
            check("ot_context_create", ot_context_create(options.ptr, out.ptr))
            val context = out.value!!
            val sessionOptions = alloc<ot_session_options> {
                struct_size = sizeOf<ot_session_options>().toUInt()
                abi_version = ABI
                chunk_size = CHUNK_BYTES
                span_capacity = SPANS
                max_bytes = CHUNK_BYTES.toULong() * SPANS
                control_capacity = CONTROL_BYTES
            }
            val session = nativeHeap.alloc<ot_handle>()
            val created = ot_session_create(context, sessionOptions.ptr, session.ptr)
            if (created != OT_OK) {
                nativeHeap.free(session)
                ot_context_destroy(context)
                throw TuiFailure("ot_session_create", created)
            }
            val terminal = Terminal(context, session.ptr)
            try {
                terminal.start()
            } catch (error: Throwable) {
                terminal.close()
                throw error
            }
            terminal
        }

        private fun monotonicNs(): ULong = memScoped {
            val time = alloc<timespec>()
            clock_gettime(CLOCK_MONOTONIC, time.ptr)
            time.tv_sec.toULong() * NS_PER_S + time.tv_nsec.toULong()
        }

        private val FORWARDED_ENVIRONMENT = listOf(
            "TERM", "COLORTERM", "TERM_PROGRAM", "TERM_PROGRAM_VERSION", "TERM_FEATURES", "VTE_VERSION", "XTERM_VERSION",
            "KONSOLE_VERSION", "TMUX", "ZELLIJ", "SSH_CONNECTION", "SSH_CLIENT", "SSH_TTY", "MOSH_CONNECTION", "TERMUX_VERSION"
        )
        private val FUNCTION_KEYS = OT_INPUT_KEY_F1..(OT_INPUT_KEY_F1 + 9u)
        private const val BACKSPACE_LEGACY = 8u
        private const val OBJECT_CAPACITY = 1024u
        private const val RENDER_CELLS_MAX = 4_000_000u
        private const val CHUNK_BYTES = 65536u
        private const val SPANS = 64u
        private const val CONTROL_BYTES = 8192u
        private const val PUMP_BUDGET = 64u
        private const val DRAIN_BYTES = 65536u
        private const val FLUSH_STEPS = 4096
        private const val SYSTEM_CLIPBOARD = 0u
        private const val READ_BYTES = 4096
        private const val RECORDS = 64
        private const val PAYLOAD_BYTES = 8192
        private const val WAKE_BYTES = 64
        private const val DEFAULT_COLUMNS = 80
        private const val DEFAULT_ROWS = 24
        private const val SETTLE_US = 2000u
        private const val NS_PER_S = 1_000_000_000uL
        private const val NS_PER_MS = 1_000_000L
        private const val CAPABILITY_WINDOW_NS = 5_000_000_000uL
        private const val MODE_CHANGE_NS = 2_000_000_000uL
        private const val FIRST_PRINTABLE = 0x20
        private const val MAX_SCALAR = 0x110000
        private const val SUPPLEMENTARY = 0x10000
        private const val HIGH_SURROGATE = 0xD800
        private const val LOW_SURROGATE = 0xDC00
        private const val SURROGATE_MASK = 0x3FF
    }
}
