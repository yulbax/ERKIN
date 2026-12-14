@file:OptIn(ExperimentalForeignApi::class)

package io.github.yulbax.erkin.cli.tui

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.free
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import opentui.OT_ALIGN_CENTER
import opentui.OT_ATTR_BOLD
import opentui.OT_ATTR_DIM
import opentui.OT_ATTR_INVERSE
import opentui.OT_ALIGN_STRETCH
import opentui.OT_BORDER_ROUNDED
import opentui.OT_BORDER_SINGLE
import opentui.OT_EDGE_BOTTOM
import opentui.OT_EDGE_LEFT
import opentui.OT_EDGE_NONE
import opentui.OT_EDGE_RIGHT
import opentui.OT_EDGE_TOP
import opentui.OT_FLEX_DIRECTION_COLUMN
import opentui.OT_FLEX_DIRECTION_ROW
import opentui.OT_JUSTIFY_CENTER
import opentui.OT_JUSTIFY_FLEX_START
import opentui.OT_LAYOUT_PUBLIC
import opentui.OT_LAYOUT_YOGA
import opentui.OT_OVERFLOW_HIDDEN
import opentui.OT_OVERFLOW_VISIBLE
import opentui.OT_POSITION_ABSOLUTE
import opentui.OT_POSITION_RELATIVE
import opentui.OT_SCENE_ALIGN_LEFT
import opentui.OT_SCENE_BOX
import opentui.OT_SCENE_ROOT
import opentui.OT_SCENE_SCROLL_ALIGN_NEAREST
import opentui.OT_SCENE_SCROLL_BAR_NEVER
import opentui.OT_SCENE_SCROLL_REQUEST_INTO_VIEW
import opentui.OT_SCENE_SCROLL_Y
import opentui.OT_SCENE_TEXT
import opentui.OT_SCENE_WRAP_NONE
import opentui.OT_SCENE_WRAP_WORD
import opentui.OT_STYLE_ENUM
import opentui.OT_STYLE_ENUM_ALIGN_ITEMS
import opentui.OT_STYLE_ENUM_FLEX_DIRECTION
import opentui.OT_STYLE_ENUM_JUSTIFY_CONTENT
import opentui.OT_STYLE_ENUM_OVERFLOW
import opentui.OT_STYLE_ENUM_POSITION_TYPE
import opentui.OT_STYLE_FLAGS_NONE
import opentui.OT_STYLE_FLOAT
import opentui.OT_STYLE_FLOAT_FLEX_GROW
import opentui.OT_STYLE_FLOAT_FLEX_SHRINK
import opentui.OT_STYLE_VALUE
import opentui.OT_STYLE_VALUE_FLEX_BASIS
import opentui.OT_STYLE_VALUE_HEIGHT
import opentui.OT_STYLE_VALUE_MAX_HEIGHT
import opentui.OT_STYLE_VALUE_POSITION
import opentui.OT_STYLE_VALUE_WIDTH
import opentui.OT_UNIT_AUTO
import opentui.OT_UNIT_POINT
import opentui.OT_UNIT_UNDEFINED
import opentui.ot_handle
import opentui.ot_scene_box_details
import opentui.ot_scene_create_node
import opentui.ot_scene_destroy_node
import opentui.ot_scene_get_layout
import opentui.ot_scene_hit_test
import opentui.ot_scene_layout
import opentui.ot_scene_measure_layout
import opentui.ot_scene_move_node
import opentui.ot_scene_paint_options
import opentui.ot_scene_scroll_options
import opentui.ot_scene_scroll_request
import opentui.ot_scene_scroll_state
import opentui.ot_scene_set_box_details
import opentui.ot_scene_set_paint
import opentui.ot_scene_set_scroll
import opentui.ot_scene_set_style
import opentui.ot_scene_set_text
import opentui.ot_scene_set_text_options
import opentui.ot_scene_text_options

internal enum class TextAttribute(val bit: UInt) {
    BOLD(OT_ATTR_BOLD),
    DIM(OT_ATTR_DIM),
    INVERSE(OT_ATTR_INVERSE)
}

internal enum class UiKind { BOX, SCROLL, TEXT, PARAGRAPH, SEPARATOR }

internal enum class BoxFlow { COLUMN, ROW, LAYERS }

internal class UiNode(val kind: UiKind, val flow: BoxFlow = BoxFlow.COLUMN, val text: String = "") {
    val children = mutableListOf<UiNode>()
    var flex = false
    var growWidth = false
    var filler = false
    var fixed = false
    var width: Int? = null
    var height: Int? = null
    var maxHeight: Int? = null
    var centered = false
    var foreground: UInt? = null
    var background: UInt? = null
    var attributes = 0u
    var clearUnder = false
    var title: String? = null
    var frame: UInt? = null
    var focused = false
    var target: Int? = null
    var viewport: String? = null
}

private data class Inherited(val foreground: UInt, val background: UInt, val attributes: UInt)

private data class LayoutProps(
    val direction: UInt,
    val grow: Float,
    val shrink: Float,
    val basisZero: Boolean,
    val width: Int?,
    val height: Int?,
    val maxHeight: Int?,
    val centered: Boolean,
    val absolute: Boolean,
    val clipped: Boolean
)

private data class BoxPaint(val fill: UInt?, val borderSides: UInt, val borderStyle: UInt, val borderColor: UInt, val title: String?)

private data class TextLook(val foreground: UInt, val background: UInt, val attributes: UInt, val wrap: Boolean)

private class SceneNode(val handle: CPointer<ot_handle>, val kind: UiKind?, val num: UInt, val parent: SceneNode?) {
    val children = mutableListOf<SceneNode>()
    var layout: LayoutProps? = null
    var paint: BoxPaint? = null
    var look: TextLook? = null
    var text: String? = null
    var target: Int? = null
    var fitted: Int? = null
    var fitLimit: Int? = null
}

internal class SceneTree(terminal: Terminal) {
    private val context = terminal.context
    private val session = terminal.session
    private val byNum = HashMap<UInt, SceneNode>()
    private val targets = HashMap<Int, SceneNode>()
    private val scrollTargets = mutableListOf<Pair<SceneNode, SceneNode>>()
    private val fitScrolls = mutableListOf<SceneNode>()
    private val viewports = mutableListOf<Pair<String, SceneNode>>()
    private var nextNum = 1u
    private val root = create(null, null).also {
        check("ot_scene_create_node", ot_scene_create_node(context, session, OT_SCENE_ROOT, it.num, it.handle))
    }

    fun sync(top: UiNode) {
        targets.clear()
        scrollTargets.clear()
        fitScrolls.clear()
        viewports.clear()
        val theme = Theme.current
        reconcile(root, listOf(top), BoxFlow.COLUMN, Inherited(theme.onSurface, theme.surface, 0u), null, false)
        if (fitScrolls.isNotEmpty()) fitScrollHeights()
        scrollTargets.forEach { (scroll, target) -> scrollIntoView(scroll, target) }
    }

    fun viewportHeights(): Map<String, Int> {
        if (viewports.isEmpty()) return emptyMap()
        check("ot_scene_measure_layout", ot_scene_measure_layout(context, session, root.handle))
        return viewports.associate { (key, node) -> key to yogaHeight(node) }
    }

    fun boxOf(target: Int): Anchor? {
        val node = targets[target] ?: return null
        return memScoped {
            val layout = alloc<ot_scene_layout> {
                struct_size = sizeOf<ot_scene_layout>().toUInt()
                abi_version = ABI
            }
            if (ot_scene_get_layout(context, node.handle, OT_LAYOUT_PUBLIC, layout.ptr) != 0) return@memScoped null
            Anchor(layout.screen_x.toInt(), layout.screen_y.toInt(), layout.width.toInt(), layout.height.toInt())
        }
    }

    fun targetAt(x: Int, y: Int): Int? = memScoped {
        val num = alloc<UIntVar>()
        if (ot_scene_hit_test(context, session, x, y, num.ptr) != 0) return@memScoped null
        var node = byNum[num.value]
        while (node != null && node.target == null) node = node.parent
        node?.target
    }

    private fun create(kind: UiKind?, parent: SceneNode?): SceneNode {
        val node = SceneNode(nativeHeap.alloc<ot_handle>().ptr, kind, nextNum++, parent)
        byNum[node.num] = node
        return node
    }

    private fun materialize(kind: UiKind, parent: SceneNode): SceneNode {
        val node = create(kind, parent)
        val native = if (kind == UiKind.TEXT || kind == UiKind.PARAGRAPH) OT_SCENE_TEXT else OT_SCENE_BOX
        check("ot_scene_create_node", ot_scene_create_node(context, session, native, node.num, node.handle))
        if (kind == UiKind.SCROLL) enableScroll(node)
        return node
    }

    private fun destroy(node: SceneNode) {
        node.children.forEach(::destroy)
        ot_scene_destroy_node(context, node.handle)
        byNum.remove(node.num)
        nativeHeap.free(node.handle)
    }

    private fun reconcile(parent: SceneNode, nodes: List<UiNode>, flow: BoxFlow, inherited: Inherited, scroll: SceneNode?, fitHeight: Boolean) {
        nodes.forEachIndexed { index, ui ->
            val existing = parent.children.getOrNull(index)
            val scene = if (existing != null && existing.kind == ui.kind) {
                existing
            } else {
                val fresh = materialize(ui.kind, parent)
                if (existing != null) {
                    destroy(existing)
                    parent.children[index] = fresh
                } else {
                    parent.children += fresh
                }
                check("ot_scene_move_node", ot_scene_move_node(context, fresh.handle, parent.handle, index.toUInt()))
                fresh
            }
            val resolved = Inherited(
                ui.foreground ?: inherited.foreground,
                ui.background ?: inherited.background,
                inherited.attributes or ui.attributes
            )
            if (ui.kind == UiKind.SCROLL && fitHeight) {
                scene.fitLimit = ui.maxHeight
                fitScrolls += scene
            }
            applyLayout(scene, layoutOf(ui, flow, index, fitHeight, scene.fitted))
            when (ui.kind) {
                UiKind.TEXT, UiKind.PARAGRAPH -> applyText(scene, ui, resolved)
                else -> applyPaint(scene, paintOf(ui, flow, inherited, resolved))
            }
            scene.target = ui.target
            ui.viewport?.let { viewports += it to scene }
            ui.target?.let { targets[it] = scene }
            val within = if (ui.kind == UiKind.SCROLL) scene else scroll
            if (ui.focused && within != null && within !== scene) scrollTargets += within to scene
            reconcile(scene, ui.children, ui.flow, resolved, within, fitHeight || ui.centered)
        }
        while (parent.children.size > nodes.size) destroy(parent.children.removeAt(parent.children.lastIndex))
    }

    private fun fitScrollHeights() {
        check("ot_scene_measure_layout", ot_scene_measure_layout(context, session, root.handle))
        fitScrolls.forEach { scroll ->
            val content = scroll.children.maxOfOrNull { yogaBottom(it) } ?: 0
            val height = scroll.fitLimit?.let { minOf(content, it) } ?: content
            if (scroll.fitted == height) return@forEach
            scroll.fitted = height
            scroll.layout = scroll.layout?.copy(height = height)
            length(scroll.handle, OT_STYLE_VALUE_HEIGHT, height, OT_UNIT_AUTO)
        }
    }

    private fun yogaBottom(node: SceneNode): Int = yogaLayout(node) { (it.top + it.height).toInt() }

    private fun yogaHeight(node: SceneNode): Int = yogaLayout(node) { it.height.toInt() }

    private fun yogaLayout(node: SceneNode, read: (ot_scene_layout) -> Int): Int = memScoped {
        val layout = alloc<ot_scene_layout> {
            struct_size = sizeOf<ot_scene_layout>().toUInt()
            abi_version = ABI
        }
        if (ot_scene_get_layout(context, node.handle, OT_LAYOUT_YOGA, layout.ptr) != 0) return@memScoped 0
        read(layout)
    }

    private fun layoutOf(ui: UiNode, flow: BoxFlow, index: Int, fitHeight: Boolean, fitted: Int?): LayoutProps {
        val alongRow = flow == BoxFlow.ROW
        val separatorWidth = if (ui.kind == UiKind.SEPARATOR && alongRow) 1 else null
        val separatorHeight = if (ui.kind == UiKind.SEPARATOR && !alongRow) 1 else null
        val grows = (ui.flex || ui.filler || (ui.growWidth && alongRow) || ui.centered) && (alongRow || !fitHeight)
        val rigid = ui.fixed || ui.kind == UiKind.SEPARATOR || ui.width != null
        return LayoutProps(
            direction = if (ui.flow == BoxFlow.ROW) OT_FLEX_DIRECTION_ROW else OT_FLEX_DIRECTION_COLUMN,
            grow = if (grows) 1f else 0f,
            shrink = if (rigid) 0f else 1f,
            basisZero = grows && (ui.kind == UiKind.SCROLL || ui.viewport != null),
            width = ui.width ?: separatorWidth,
            height = fitted ?: ui.height ?: separatorHeight,
            maxHeight = ui.maxHeight,
            centered = ui.centered,
            absolute = flow == BoxFlow.LAYERS && index > 0,
            clipped = ui.kind == UiKind.BOX
        )
    }

    private fun paintOf(ui: UiNode, flow: BoxFlow, inherited: Inherited, resolved: Inherited): BoxPaint {
        val fill = if (ui.background != null || ui.clearUnder) resolved.background else null
        return when {
            ui.kind == UiKind.SEPARATOR -> BoxPaint(null, if (flow == BoxFlow.ROW) BORDER_LEFT else BORDER_TOP, OT_BORDER_SINGLE, resolved.foreground, null)
            ui.title != null -> BoxPaint(fill, BORDER_ALL, OT_BORDER_ROUNDED, inherited.foreground, ui.title)
            ui.frame != null -> BoxPaint(fill, BORDER_ALL, OT_BORDER_ROUNDED, ui.frame!!, null)
            else -> BoxPaint(fill, 0u, OT_BORDER_SINGLE, resolved.foreground, null)
        }
    }

    private fun applyLayout(scene: SceneNode, props: LayoutProps) {
        if (scene.layout == props) return
        scene.layout = props
        val node = scene.handle
        style(node, OT_STYLE_ENUM, OT_STYLE_ENUM_FLEX_DIRECTION, OT_EDGE_NONE, OT_UNIT_UNDEFINED, props.direction.toFloat())
        style(node, OT_STYLE_FLOAT, OT_STYLE_FLOAT_FLEX_GROW, OT_EDGE_NONE, OT_UNIT_UNDEFINED, props.grow)
        style(node, OT_STYLE_FLOAT, OT_STYLE_FLOAT_FLEX_SHRINK, OT_EDGE_NONE, OT_UNIT_UNDEFINED, props.shrink)
        length(node, OT_STYLE_VALUE_FLEX_BASIS, if (props.basisZero) 0 else null, OT_UNIT_AUTO)
        length(node, OT_STYLE_VALUE_WIDTH, props.width, OT_UNIT_AUTO)
        length(node, OT_STYLE_VALUE_HEIGHT, props.height, OT_UNIT_AUTO)
        length(node, OT_STYLE_VALUE_MAX_HEIGHT, props.maxHeight, OT_UNIT_UNDEFINED)
        val justify = if (props.centered) OT_JUSTIFY_CENTER else OT_JUSTIFY_FLEX_START
        val align = if (props.centered) OT_ALIGN_CENTER else OT_ALIGN_STRETCH
        style(node, OT_STYLE_ENUM, OT_STYLE_ENUM_JUSTIFY_CONTENT, OT_EDGE_NONE, OT_UNIT_UNDEFINED, justify.toFloat())
        style(node, OT_STYLE_ENUM, OT_STYLE_ENUM_ALIGN_ITEMS, OT_EDGE_NONE, OT_UNIT_UNDEFINED, align.toFloat())
        val position = if (props.absolute) OT_POSITION_ABSOLUTE else OT_POSITION_RELATIVE
        style(node, OT_STYLE_ENUM, OT_STYLE_ENUM_POSITION_TYPE, OT_EDGE_NONE, OT_UNIT_UNDEFINED, position.toFloat())
        INSET_EDGES.forEach { edge ->
            val unit = if (props.absolute) OT_UNIT_POINT else OT_UNIT_UNDEFINED
            style(node, OT_STYLE_VALUE, OT_STYLE_VALUE_POSITION, edge, unit, if (props.absolute) 0f else Float.NaN)
        }
        if (scene.kind == UiKind.BOX) {
            val overflow = if (props.clipped) OT_OVERFLOW_HIDDEN else OT_OVERFLOW_VISIBLE
            style(node, OT_STYLE_ENUM, OT_STYLE_ENUM_OVERFLOW, OT_EDGE_NONE, OT_UNIT_UNDEFINED, overflow.toFloat())
        }
    }

    private fun length(node: CPointer<ot_handle>, kind: UInt, cells: Int?, absent: UInt) {
        if (cells != null) {
            style(node, OT_STYLE_VALUE, kind, OT_EDGE_NONE, OT_UNIT_POINT, cells.toFloat())
        } else {
            style(node, OT_STYLE_VALUE, kind, OT_EDGE_NONE, absent, Float.NaN)
        }
    }

    private fun style(node: CPointer<ot_handle>, group: UInt, kind: UInt, edge: UInt, unit: UInt, value: Float) =
        check("ot_scene_set_style", ot_scene_set_style(context, node, group, kind, edge, unit, value, OT_STYLE_FLAGS_NONE))

    private fun applyPaint(scene: SceneNode, paint: BoxPaint) {
        if (scene.paint == paint) return
        scene.paint = paint
        memScoped {
            val options = alloc<ot_scene_paint_options> {
                struct_size = sizeOf<ot_scene_paint_options>().toUInt()
                abi_version = ABI
                opacity = 1f
                border_sides = paint.borderSides
                should_fill = if (paint.fill != null) 1u else 0u
                background.color(paint.fill ?: 0u, opaque = paint.fill != null)
                border_color.color(paint.borderColor)
                border_style = paint.borderStyle
                focused_border_color.color(paint.borderColor)
            }
            check("ot_scene_set_paint", ot_scene_set_paint(context, scene.handle, options.ptr))
            if (paint.borderSides != 0u) {
                val details = alloc<ot_scene_box_details> {
                    struct_size = sizeOf<ot_scene_box_details>().toUInt()
                    abi_version = ABI
                }
                val title = paint.title.orEmpty().encodeToByteArray()
                val status = if (title.isEmpty()) {
                    ot_scene_set_box_details(context, scene.handle, details.ptr, null, 0u, null, 0u)
                } else {
                    title.usePinned { ot_scene_set_box_details(context, scene.handle, details.ptr, it.addressOf(0).reinterpret(), title.size.toUInt(), null, 0u) }
                }
                check("ot_scene_set_box_details", status)
            }
        }
    }

    private fun applyText(scene: SceneNode, ui: UiNode, resolved: Inherited) {
        val look = TextLook(resolved.foreground, resolved.background, resolved.attributes, ui.kind == UiKind.PARAGRAPH)
        if (scene.look != look) {
            scene.look = look
            memScoped {
                val options = alloc<ot_scene_text_options> {
                    struct_size = sizeOf<ot_scene_text_options>().toUInt()
                    abi_version = ABI
                    foreground.color(look.foreground)
                    background.color(look.background)
                    attributes = look.attributes
                    wrap_mode = if (look.wrap) OT_SCENE_WRAP_WORD else OT_SCENE_WRAP_NONE
                    text_align = OT_SCENE_ALIGN_LEFT
                }
                check("ot_scene_set_text_options", ot_scene_set_text_options(context, scene.handle, options.ptr))
            }
        }
        if (scene.text != ui.text) {
            scene.text = ui.text
            val bytes = ui.text.encodeToByteArray()
            val status = if (bytes.isEmpty()) {
                ot_scene_set_text(context, scene.handle, null, 0u)
            } else {
                bytes.usePinned { ot_scene_set_text(context, scene.handle, it.addressOf(0).reinterpret(), bytes.size.toUInt()) }
            }
            check("ot_scene_set_text", status)
        }
    }

    private fun enableScroll(node: SceneNode) = memScoped {
        val options = alloc<ot_scene_scroll_options> {
            struct_size = sizeOf<ot_scene_scroll_options>().toUInt()
            abi_version = ABI
            axes = OT_SCENE_SCROLL_Y
            culling = 1u
            repeat(2) {
                bars[it].policy = OT_SCENE_SCROLL_BAR_NEVER
                bars[it].thickness = 1u
            }
        }
        check("ot_scene_set_scroll", ot_scene_set_scroll(context, node.handle, options.ptr))
    }

    private fun scrollIntoView(scroll: SceneNode, target: SceneNode) = memScoped {
        val state = alloc<ot_scene_scroll_state> {
            struct_size = sizeOf<ot_scene_scroll_state>().toUInt()
            abi_version = ABI
        }
        check(
            "ot_scene_scroll_request",
            ot_scene_scroll_request(context, scroll.handle, OT_SCENE_SCROLL_REQUEST_INTO_VIEW, target.handle, OT_SCENE_SCROLL_ALIGN_NEAREST, 0u, state.ptr)
        )
    }

    private companion object {
        const val BORDER_LEFT = 1u
        const val BORDER_TOP = 8u
        const val BORDER_ALL = 15u
        val INSET_EDGES = listOf(OT_EDGE_LEFT, OT_EDGE_TOP, OT_EDGE_RIGHT, OT_EDGE_BOTTOM)
    }
}

internal fun CPointer<UShortVar>.color(rgb: UInt, opaque: Boolean = true) {
    this[0] = ((rgb shr 16) and 0xFFu).toUShort()
    this[1] = ((rgb shr 8) and 0xFFu).toUShort()
    this[2] = (rgb and 0xFFu).toUShort()
    this[3] = if (opaque) 0xFFu else 0u
}
