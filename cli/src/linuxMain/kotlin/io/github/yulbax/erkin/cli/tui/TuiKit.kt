package io.github.yulbax.erkin.cli.tui

import androidx.compose.runtime.snapshots.Snapshot
import kotlin.concurrent.AtomicInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.Channel.Factory.CONFLATED
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Look {
    enum class Flag : Look { BOLD, DIM, INVERTED, FLEX, GROW_WIDTH, CENTER, SCROLL, CLEAR_UNDER }
    data class Foreground(val rgb: UInt) : Look
    data class Background(val rgb: UInt) : Look
    data class Width(val cells: Int) : Look
    data class MaxHeight(val cells: Int) : Look
    data class Window(val title: String) : Look
    data class Frame(val rgb: UInt) : Look
    class Click(val action: () -> Unit) : Look
    class Focusable(
        val key: String,
        val initial: Boolean = true,
        val onInput: ((TuiInput) -> Boolean)? = null,
        val onActivate: () -> Unit
    ) : Look

    companion object {
        val Bold = Flag.BOLD
        val Dim = Flag.DIM
        val Inverted = Flag.INVERTED
        val Flex = Flag.FLEX
        val GrowWidth = Flag.GROW_WIDTH
        val Center = Flag.CENTER
        val Scroll = Flag.SCROLL
        val ClearUnder = Flag.CLEAR_UNDER

        fun rounded(rgb: UInt) = Frame(rgb)
        fun width(cells: Int) = Width(cells)
        fun maxHeight(cells: Int) = MaxHeight(cells)
    }
}

enum class TuiKey {
    UP, DOWN, LEFT, RIGHT, ENTER, ESCAPE, BACKSPACE, DELETE, TAB, BACKTAB, HOME, END, PAGE_UP, PAGE_DOWN,
    F1, F2, F3, F4, F5, F6, F7, F8, F9, F10;

    companion object {
        internal fun function(number: Int): TuiKey? = entries.getOrNull(F1.ordinal + number - 1)?.takeIf { it.ordinal >= F1.ordinal }
    }
}

sealed interface TuiInput {
    data class Typed(val text: String) : TuiInput {
        val shortcut: Char? get() = text.singleOrNull()?.let { KeyboardLayout.latin(it).lowercaseChar() }
    }

    data class Key(val key: TuiKey) : TuiInput
}

object KeyboardLayout {
    private const val CYRILLIC = "йцукенгшщзхъфывапролджэячсмитьбюЙЦУКЕНГШЩЗХЪФЫВАПРОЛДЖЭЯЧСМИТЬБЮ"
    private const val LATIN = "qwertyuiop[]asdfghjkl;'zxcvbnm,.QWERTYUIOP{}ASDFGHJKL:\"ZXCVBNM<>"

    fun latin(char: Char): Char = CYRILLIC.indexOf(char).takeIf { it >= 0 }?.let(LATIN::get) ?: char
}

data class TerminalSize(val columns: Int, val rows: Int)

data class Anchor(val x: Int, val y: Int, val width: Int, val height: Int)

interface TuiScreen {
    fun TuiFrame.render()
    fun onInput(input: TuiInput): Boolean
    fun onBack(): Boolean
    fun onCommand(key: TuiKey): Boolean = false
}

class FocusState internal constructor() {
    internal val keys = mutableMapOf<String, String>()
    internal val cursors = mutableMapOf<String, Int>()
    internal val viewports = mutableMapOf<String, Int>()
    internal val offsets = mutableMapOf<String, Int>()
    internal var scope: String = BASE_SCOPE
    internal var requested: String? = null

    val current: String? get() = keys[scope]

    fun request(key: String) {
        requested = key
    }

    internal companion object {
        const val BASE_SCOPE = ""
    }
}

class ListPosition(val index: Int, val count: Int) {
    val label: String get() = "${index + 1}/$count"
}

fun interface TextMeasure {
    fun width(text: String): Int
}

class TuiFrame internal constructor(private val focus: FocusState, val size: TerminalSize, internal val measure: TextMeasure) {
    internal class Target(val layer: Int, val action: (() -> Unit)?, val focusKey: String?)
    internal class Focusable(val key: String, val layer: Int, val target: Int, val initial: Boolean, val onActivate: () -> Unit, val onInput: ((TuiInput) -> Boolean)?)
    internal class Overlay(val scope: String, val onDismiss: () -> Unit, val content: TuiFrame.() -> Unit)

    internal val targets = mutableListOf<Target>()
    internal val focusables = mutableListOf<Focusable>()
    internal val overlays = mutableListOf<Overlay>()
    internal val layerScopes = mutableListOf(FocusState.BASE_SCOPE)
    internal val layerDismissers = mutableListOf<(() -> Unit)?>(null)
    internal val textInputs = mutableMapOf<Int, (TuiInput) -> Boolean>()
    var focusedList: ListPosition? = null
        private set
    var focusedDetails: String? = null
        private set
    var describesRows = false
        private set
    var focusedKeys: Keys? = null
        private set
    internal var layer = 0
    private val building = ArrayDeque<UiNode>()
    internal lateinit var root: UiNode

    fun isFocused(key: String): Boolean = focus.keys[layerScopes[layer]] == key

    fun cursorOf(key: String, length: Int): Int = (focus.cursors[key] ?: length).coerceIn(0, length)

    fun moveCursor(key: String, position: Int) {
        focus.cursors[key] = position
    }

    fun requestFocus(key: String) = focus.request(key)

    fun rowDetails(key: String, details: () -> String?) {
        if (isFocused(key)) focusedDetails = details()
    }

    fun describeRows() {
        describesRows = true
    }

    fun rowKeys(key: String, keys: () -> Keys) {
        if (layer == 0 && isFocused(key)) focusedKeys = keys()
    }

    fun textInput(handler: (TuiInput) -> Boolean) {
        textInputs[layer] = handler
    }

    fun overlay(scope: String, onDismiss: () -> Unit, content: TuiFrame.() -> Unit) {
        overlays += Overlay(scope, onDismiss, content)
    }

    fun text(value: String, vararg looks: Look) = leaf(UiNode(UiKind.TEXT, text = value), looks)

    fun paragraph(value: String, vararg looks: Look) = leaf(UiNode(UiKind.PARAGRAPH, text = value), looks)

    fun space(columns: Int = 0, rows: Int = 0) = leaf(UiNode(UiKind.BOX).apply {
        width = columns
        height = rows
        fixed = true
    }, emptyArray())

    fun separator(vararg looks: Look) = leaf(UiNode(UiKind.SEPARATOR), looks)

    fun filler() = leaf(UiNode(UiKind.BOX).apply { filler = true }, emptyArray())

    fun column(vararg looks: Look, content: TuiFrame.() -> Unit) {
        box(BoxFlow.COLUMN, looks, content)
    }

    fun list(key: String, count: Int, vararg looks: Look, itemKey: (Int) -> String?, item: TuiFrame.(Int) -> Unit) =
        list(key, count, looks, itemKey, itemLines = { 1 }) { index, _ -> item(index) }

    fun list(
        key: String,
        count: Int,
        looks: Array<out Look>,
        itemKey: (Int) -> String?,
        itemLines: (Int) -> Int,
        item: TuiFrame.(index: Int, lines: Int) -> Unit
    ) {
        val grows = Look.Flex in looks
        val fixedHeight = if (grows) null else minOf((0 until count).sumOf(itemLines), looks.firstNotNullOfOrNull { (it as? Look.MaxHeight)?.cells } ?: Int.MAX_VALUE)
        val height = (focus.viewports[key] ?: fixedHeight ?: size.rows).coerceAtLeast(0)
        val focusedAt = (0 until count).firstOrNull { index -> itemKey(index)?.let(::isFocused) == true }
        var offset = focus.offsets[key] ?: 0
        if (focusedAt != null) offset = offsetShowing(focusedAt, offset, height, itemLines)
        offset = offset.coerceIn(0, lastPageStart(count, height, itemLines))
        focus.offsets[key] = offset
        val window = mutableListOf<Pair<Int, Int>>()
        var used = 0
        var clipped = false
        while (offset + window.size < count && used < height) {
            val index = offset + window.size
            val lines = itemLines(index)
            val shown = minOf(lines, height - used)
            clipped = clipped || shown < lines
            window += index to shown
            used += shown
        }
        val end = offset + window.size
        if (focusedAt != null && (offset > 0 || end < count || clipped)) focusedList = ListPosition(focusedAt, count)
        val placeholder = { index: Int -> itemKey(index)?.let { focusables += Focusable(it, layer, NO_TARGET, true, {}, null) } }
        (0 until offset).forEach { placeholder(it) }
        val node = box(BoxFlow.COLUMN, looks) { window.forEach { (index, lines) -> item(index, lines) } }
        node.viewport = key
        node.height = fixedHeight
        (end until count).forEach { placeholder(it) }
    }

    private fun offsetShowing(focused: Int, offset: Int, height: Int, itemLines: (Int) -> Int): Int {
        if (focused < offset) return focused
        var start = focused
        var used = itemLines(focused)
        while (start > offset && used + itemLines(start - 1) <= height) used += itemLines(--start)
        return start
    }

    private fun lastPageStart(count: Int, height: Int, itemLines: (Int) -> Int): Int {
        var start = count
        var used = 0
        while (start > 0 && used + itemLines(start - 1) <= height) used += itemLines(--start)
        return start.coerceAtMost((count - 1).coerceAtLeast(0))
    }

    fun row(vararg looks: Look, content: TuiFrame.() -> Unit) {
        box(BoxFlow.ROW, looks, content)
    }

    fun rowAbove(content: TuiFrame.() -> Unit, fill: TuiFrame.() -> Unit) {
        val node = UiNode(UiKind.BOX, BoxFlow.ROW)
        attach(node)
        content()
        building.addLast(node)
        fill()
        building.removeLast()
    }

    internal fun layers(vararg looks: Look, content: TuiFrame.() -> Unit) {
        box(BoxFlow.LAYERS, looks, content)
    }

    private fun leaf(node: UiNode, looks: Array<out Look>) {
        attach(node)
        apply(node, looks)
    }

    private fun box(flow: BoxFlow, looks: Array<out Look>, content: TuiFrame.() -> Unit): UiNode {
        val kind = if (Look.Scroll in looks) UiKind.SCROLL else UiKind.BOX
        val node = UiNode(kind, flow)
        attach(node)
        building.addLast(node)
        content()
        building.removeLast()
        apply(node, looks)
        return node
    }

    private fun attach(node: UiNode) {
        val parent = building.lastOrNull()
        if (parent == null) root = node else parent.children += node
    }

    private fun apply(node: UiNode, looks: Array<out Look>) = looks.forEach { look ->
        when (look) {
            Look.Flag.BOLD -> node.attributes = node.attributes or TextAttribute.BOLD.bit
            Look.Flag.DIM -> node.attributes = node.attributes or TextAttribute.DIM.bit
            Look.Flag.INVERTED -> {
                node.foreground = Theme.current.surface
                node.background = Theme.current.onSurface
            }
            Look.Flag.FLEX -> node.flex = true
            Look.Flag.GROW_WIDTH -> node.growWidth = true
            Look.Flag.CENTER -> node.centered = true
            Look.Flag.SCROLL -> Unit
            Look.Flag.CLEAR_UNDER -> node.clearUnder = true
            is Look.Foreground -> node.foreground = look.rgb
            is Look.Background -> node.background = look.rgb
            is Look.Width -> node.width = look.cells
            is Look.MaxHeight -> node.maxHeight = look.cells
            is Look.Window -> node.title = look.title
            is Look.Frame -> node.frame = look.rgb
            is Look.Click -> node.target = target(Target(layer, look.action, null))
            is Look.Focusable -> {
                val index = target(Target(layer, look.onActivate, look.key))
                node.target = index
                node.focused = isFocused(look.key)
                focusables += Focusable(look.key, layer, index, look.initial, look.onActivate, look.onInput)
            }
        }
    }

    private fun target(target: Target): Int {
        targets += target
        return targets.lastIndex
    }

    internal fun renderOverlays() {
        var index = 0
        while (index < overlays.size) {
            val overlay = overlays[index]
            layer = layerScopes.size
            layerScopes += overlay.scope
            layerDismissers += overlay.onDismiss
            overlay.content(this)
            index++
        }
    }

    private companion object {
        const val NO_TARGET = -1
    }
}

class TuiRunner(private val screen: TuiScreen) {
    private val focus = FocusState()
    private var frame: TuiFrame? = null
    private var terminal: Terminal? = null
    private var scene: SceneTree? = null
    private val dirty = AtomicInt(1)
    private val stopping = AtomicInt(0)
    private var forceNext = true

    suspend fun run(changes: Flow<Any?>) = coroutineScope {
        val snapshotWrites = Channel<Unit>(CONFLATED)
        val observer = Snapshot.registerGlobalWriteObserver { snapshotWrites.trySend(Unit) }
        val redraws = launch(Dispatchers.Default) {
            launch {
                for (write in snapshotWrites) {
                    Snapshot.sendApplyNotifications()
                    redraw()
                }
            }
            changes.collect { redraw() }
        }
        try {
            withContext(Dispatchers.IO) { loop() }
        } finally {
            redraws.cancel()
            observer.dispose()
        }
    }

    fun exit() {
        stopping.value = 1
        terminal?.wake()
    }

    fun redraw() {
        dirty.value = 1
        terminal?.wake()
    }

    private fun loop() {
        val opened = Terminal.open()
        terminal = opened
        Clipboard.terminal = opened::copy
        try {
            scene = SceneTree(opened)
            while (stopping.value == 0) {
                if (opened.refreshSize()) forceNext = true
                if (dirty.compareAndSet(1, 0) || forceNext) renderFrame(opened)
                if (stopping.value != 0) break
                var stale = false
                opened.await(IDLE_MS).forEach { event ->
                    val acts = event is TerminalEvent.Input || event is TerminalEvent.Click || event is TerminalEvent.Wheel || event is TerminalEvent.PasteClipboard
                    if (acts && stale) renderFrame(opened)
                    if (!dispatch(event)) stopping.value = 1
                    stale = stale || acts
                }
                Snapshot.sendApplyNotifications()
            }
        } finally {
            Clipboard.terminal = null
            terminal = null
            scene = null
            opened.close()
        }
    }

    private fun dispatch(event: TerminalEvent): Boolean {
        val built = frame
        when (event) {
            TerminalEvent.Interrupt -> return false
            TerminalEvent.Repaint -> forceNext = true
            TerminalEvent.Wake -> Unit
            TerminalEvent.PasteClipboard -> Clipboard.read()?.let { text -> if (built != null) input(built, TuiInput.Typed(text)).also { dirty.value = 1 } }
            is TerminalEvent.Click -> if (built != null) click(built, scene?.targetAt(event.x, event.y)).also { dirty.value = 1 }
            is TerminalEvent.Wheel -> if (built != null) move(built, event.by).also { dirty.value = 1 }
            is TerminalEvent.Input -> if (built != null) input(built, event.input).also { dirty.value = 1 }
        }
        return true
    }

    private fun renderFrame(terminal: Terminal) {
        val tree = scene ?: return
        val measure = terminal.textMeasure()
        var built = layout(tree, terminal.size, measure)
        var passes = 0
        while (settleFocus(built)) {
            if (passes++ == SETTLE_PASSES) {
                dirty.value = 1
                break
            }
            built = layout(tree, terminal.size, measure)
        }
        frame = built
        if (!terminal.present(forceNext)) dirty.value = 1
        forceNext = false
    }

    private fun layout(tree: SceneTree, size: TerminalSize, measure: TextMeasure): TuiFrame {
        var built = compose(size, measure)
        tree.sync(built.root)
        var passes = 0
        while (passes++ < SETTLE_PASSES) {
            val heights = tree.viewportHeights()
            if (heights.all { (key, height) -> focus.viewports[key] == height }) break
            focus.viewports += heights
            built = compose(size, measure)
            tree.sync(built.root)
        }
        return built
    }

    private fun compose(size: TerminalSize, measure: TextMeasure): TuiFrame {
        val built = TuiFrame(focus, size, measure)
        built.layers(Look.Flex, Look.Background(Theme.current.surface), Look.Foreground(Theme.current.onSurface)) {
            column(Look.Flex) { with(screen) { render() } }
            renderOverlays()
        }
        return built
    }

    private fun settleFocus(built: TuiFrame): Boolean {
        val top = built.layerScopes.lastIndex
        focus.scope = built.layerScopes[top]
        val candidates = built.focusables.filter { it.layer == top }
        val keys = candidates.map { it.key }
        focus.requested?.takeIf { it in keys }?.let {
            focus.keys[focus.scope] = it
            focus.requested = null
            return true
        }
        var moved = false
        if (focus.keys[focus.scope] !in keys) {
            (candidates.firstOrNull { it.initial } ?: candidates.firstOrNull())?.let { focus.keys[focus.scope] = it.key } ?: focus.keys.remove(focus.scope)
            moved = keys.isNotEmpty()
        }
        focus.keys.keys.retainAll(built.layerScopes.toSet())
        return moved
    }

    private fun topLayer(built: TuiFrame) = built.layerScopes.lastIndex

    private fun dismissTop(built: TuiFrame): Boolean {
        val dismiss = built.layerDismissers.getOrNull(topLayer(built)) ?: return false
        dismiss()
        return true
    }

    private fun click(built: TuiFrame, id: Int?): Boolean {
        val target = id?.let { built.targets.getOrNull(it) }
        if (target == null || target.layer < topLayer(built)) return dismissTop(built)
        target.focusKey?.let { focus.keys[built.layerScopes[target.layer]] = it }
        target.action?.invoke()
        return true
    }

    private fun move(built: TuiFrame, by: Int): Boolean {
        val top = topLayer(built)
        val keys = built.focusables.filter { it.layer == top }.map { it.key }
        if (keys.isEmpty()) return false
        val scope = built.layerScopes[top]
        val index = keys.indexOf(focus.keys[scope])
        focus.keys[scope] = keys[(index + by).coerceIn(0, keys.lastIndex)]
        return true
    }

    private fun input(built: TuiFrame, input: TuiInput): Boolean {
        if (input is TuiInput.Key && screen.onCommand(input.key)) return true
        val top = topLayer(built)
        if (built.textInputs[top]?.invoke(input) == true) return true
        val focused = built.focusables.firstOrNull { it.layer == top && it.key == focus.keys[built.layerScopes[top]] }
        if (focused?.onInput?.invoke(input) == true) return true
        if (input is TuiInput.Key) {
            when (input.key) {
                TuiKey.DOWN -> return move(built, 1)
                TuiKey.UP -> return move(built, -1)
                TuiKey.TAB -> if (top > 0) return move(built, 1)
                TuiKey.BACKTAB -> if (top > 0) return move(built, -1)
                TuiKey.PAGE_DOWN -> return move(built, PAGE)
                TuiKey.PAGE_UP -> return move(built, -PAGE)
                TuiKey.ENTER -> focused?.let {
                    it.onActivate()
                    return true
                }
                TuiKey.ESCAPE -> if (top > 0) return dismissTop(built)
                TuiKey.LEFT -> if (sideways(built, focused, -1)) return true
                TuiKey.RIGHT -> if (sideways(built, focused, 1)) return true
                else -> Unit
            }
        }
        if (top > 0) return false
        if (screen.onInput(input)) return true
        return input is TuiInput.Key && input.key == TuiKey.ESCAPE && screen.onBack()
    }

    private fun sideways(built: TuiFrame, from: TuiFrame.Focusable?, direction: Int): Boolean {
        val tree = scene ?: return false
        val origin = from?.let { tree.boxOf(it.target) } ?: return false
        val top = topLayer(built)
        val next = built.focusables
            .filter { it.layer == top && it.key != from.key }
            .mapNotNull { candidate -> tree.boxOf(candidate.target)?.let { candidate.key to it } }
            .filter { (_, box) -> box.y < origin.y + origin.height && origin.y < box.y + box.height }
            .filter { (_, box) -> if (direction > 0) box.x >= origin.x + origin.width else box.x + box.width <= origin.x }
            .minByOrNull { (_, box) -> if (direction > 0) box.x - origin.x else origin.x - box.x }
            ?: return false
        focus.keys[built.layerScopes[top]] = next.first
        return true
    }

    private companion object {
        const val PAGE = 10
        const val SETTLE_PASSES = 2
        const val IDLE_MS = 250
    }
}
