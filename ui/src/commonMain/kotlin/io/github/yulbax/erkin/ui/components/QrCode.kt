package io.github.yulbax.erkin.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOutBack
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.lerp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.hypot
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.luminance
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import io.github.yulbax.erkin.qr.QrMatrix
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp

@Composable
fun QrCode(matrix: QrMatrix, modifier: Modifier = Modifier) {
    val layout = remember(matrix) { QrLayout.of(matrix) }
    QrCode(layout, rememberQrStyle(), modifier)
}

@Composable
internal fun QrCode(layout: QrLayout, style: QrStyle, modifier: Modifier = Modifier) {
    val backdrop = QrBackdrop.behind(MaterialTheme.colorScheme.surface)
    val appear = remember(layout) { Animatable(0f) }
    LaunchedEffect(appear) { appear.animateTo(1f, tween(APPEAR_MILLIS, easing = LinearEasing)) }
    Box(
        modifier.aspectRatio(1f).drawWithCache {
            val picture = QrPicture(layout, style, backdrop, size, this, layoutDirection)
            onDrawBehind { picture.draw(this, appear.value) }
        }
    )
}

internal class QrStyle(val card: Shape, val eye: Shape, val accents: List<Shape>)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun rememberQrStyle(): QrStyle = QrStyle(
    card = MaterialShapes.Cookie4Sided.toShape(),
    eye = MaterialShapes.Cookie9Sided.toShape(),
    accents = listOf(MaterialShapes.Cookie6Sided.toShape(), MaterialShapes.Pentagon.toShape(), MaterialShapes.Clover4Leaf.toShape())
)

internal fun qrImage(layout: QrLayout, style: QrStyle, title: String, titleStyle: TextStyle, measurer: TextMeasurer): ImageBitmap {
    val density = Density(1f)
    val text = title.takeIf { it.isNotBlank() }?.let {
        measurer.measure(
            text = it,
            style = titleStyle.merge(color = QrColors.DARK, fontSize = IMAGE_TITLE_SIZE, textAlign = TextAlign.Center),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            constraints = Constraints(maxWidth = IMAGE_SIDE - 2 * IMAGE_PADDING),
            density = density
        )
    }
    val codeSide = IMAGE_SIDE - 2 * IMAGE_PADDING
    val height = IMAGE_PADDING + codeSide + (text?.let { IMAGE_TITLE_GAP + it.size.height } ?: 0) + IMAGE_PADDING
    val image = ImageBitmap(IMAGE_SIDE, height)
    CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(image), Size(IMAGE_SIDE.toFloat(), height.toFloat())) {
        drawRect(Color.White)
        translate(IMAGE_PADDING.toFloat(), IMAGE_PADDING.toFloat()) {
            QrPicture(layout, style, QrBackdrop.ON_LIGHT, Size(codeSide.toFloat(), codeSide.toFloat()), this, layoutDirection).draw(this, progress = 1f)
        }
        text?.let {
            drawText(it, topLeft = Offset((IMAGE_SIDE - it.size.width) / 2f, (IMAGE_PADDING + codeSide + IMAGE_TITLE_GAP).toFloat()))
        }
    }
    return image
}

private class QrPicture(
    private val layout: QrLayout,
    private val style: QrStyle,
    private val backdrop: QrBackdrop,
    size: Size,
    density: Density,
    layoutDirection: LayoutDirection
) {
    private val cardOutline = style.card.createOutline(size, layoutDirection, density)
    private val cardPath = Path().apply { addOutline(cardOutline) }
    private val side = size.minDimension * CODE_SHARE
    private val module = side / layout.size
    private val inset = (size.minDimension - side) / 2
    private val noiseSide = module * NOISE_SIDE
    private val center = Offset(size.width / 2, size.height / 2)
    private val reach = hypot(size.width, size.height) / 2
    private val noise = CardEdge(cardPath, center).let { edge ->
        layout.noise.mapNotNull { speck ->
            val point = speck.cell.center(module) + Offset(inset, inset)
            val fade = edge.fade(point, side / 2)
            val chance = NOISE_NEAR - (NOISE_NEAR - NOISE_FAR) * fade
            if (fade >= 1f || speck.roll >= chance) null else point to lerp(backdrop.noise, backdrop.card, fade)
        }
    }

    fun draw(scope: DrawScope, progress: Float) = with(scope) {
        val wave = Wave(center, reach, progress)
        val codeWave = Wave(center - Offset(inset, inset), reach, progress)
        drawOutline(cardOutline, backdrop.card)
        clipPath(cardPath) {
            noise.forEach { (point, color) ->
                val grow = wave.grow(point)
                if (grow > 0f) {
                    val speckSide = noiseSide * grow
                    drawRoundRect(
                        color = color,
                        topLeft = point - Offset(speckSide / 2, speckSide / 2),
                        size = Size(speckSide, speckSide),
                        cornerRadius = CornerRadius(speckSide * NOISE_CORNER)
                    )
                }
            }
        }
        translate(inset, inset) {
            layout.texture.forEach { cell ->
                val point = cell.center(module)
                val grow = codeWave.grow(point)
                if (grow > 0f) drawCircle(backdrop.texture, module * TEXTURE_RADIUS * grow, point)
            }
            layout.bars.forEach { bar -> drawBar(bar, module, codeWave) }
            layout.dots.forEach { dot ->
                val color = dot.tone.color
                val point = dot.cell.center(module)
                val grow = codeWave.grow(point)
                if (grow > 0f) when (val accent = dot.accent) {
                    null -> drawCircle(color, module * DOT_RADIUS * grow, point)
                    else -> {
                        val accentSide = module * ACCENT_SIDE * grow
                        val turn = if (accent % 2 == 0) ACCENT_TURN else -ACCENT_TURN
                        rotate(turn * (1 - grow), point) {
                            drawShape(style.accents[accent % style.accents.size], point - Offset(accentSide / 2, accentSide / 2), Size(accentSide, accentSide), color)
                        }
                    }
                }
            }
            layout.finders.forEach { corner -> drawFinder(corner, module, style.eye, codeWave) }
        }
    }
}

private class Wave(private val center: Offset, private val reach: Float, private val progress: Float) {
    fun grow(point: Offset): Float {
        val delay = (point - center).getDistance() / reach * WAVE_SPREAD
        val own = ((progress - delay) / (1 - WAVE_SPREAD)).coerceIn(0f, 1f)
        return EaseOutBack.transform(own)
    }
}

private class CardEdge(outline: Path, private val center: Offset) {
    private val radii = FloatArray(BUCKETS)

    init {
        val measure = PathMeasure().apply { setPath(outline, false) }
        val length = measure.length
        repeat(SAMPLES) { index ->
            val offset = measure.getPosition(length * index / SAMPLES) - center
            val bucket = bucketOf(offset)
            radii[bucket] = maxOf(radii[bucket], offset.getDistance())
        }
        repeat(2 * BUCKETS) { step ->
            val bucket = step % BUCKETS
            if (radii[bucket] == 0f) radii[bucket] = radii[(bucket + BUCKETS - 1) % BUCKETS]
        }
    }

    fun fade(point: Offset, codeHalf: Float): Float {
        val offset = point - center
        val code = codeHalf / maxOf(abs(offset.x), abs(offset.y)) * offset.getDistance()
        val card = radii[bucketOf(offset)]
        if (card <= code) return 1f
        return ((offset.getDistance() - code) / (card - code)).coerceIn(0f, 1f)
    }

    private fun bucketOf(offset: Offset): Int =
        ((atan2(offset.y, offset.x) + PI.toFloat()) / (2 * PI.toFloat()) * BUCKETS).toInt().coerceIn(0, BUCKETS - 1)

    private companion object {
        const val SAMPLES = 1440
        const val BUCKETS = 360
    }
}

private fun DrawScope.drawBar(bar: QrLayout.Bar, module: Float, wave: Wave) {
    val full = bar.length * module
    val center = Offset(bar.cell.x * module, bar.cell.y * module) + if (bar.horizontal) Offset(full / 2, module / 2) else Offset(module / 2, full / 2)
    val grow = wave.grow(center)
    if (grow <= 0f) return
    val inset = module * BAR_INSET
    val length = (full - 2 * inset) * grow
    val thickness = (module - 2 * inset) * grow
    val size = if (bar.horizontal) Size(length, thickness) else Size(thickness, length)
    drawRoundRect(
        color = bar.tone.color,
        topLeft = center - Offset(size.width / 2, size.height / 2),
        size = size,
        cornerRadius = CornerRadius(thickness / 2)
    )
}

private fun DrawScope.drawFinder(corner: QrLayout.Cell, module: Float, eye: Shape, wave: Wave) {
    val center = Offset((corner.x + 3.5f) * module, (corner.y + 3.5f) * module)
    val grow = wave.grow(center)
    if (grow <= 0f) return
    drawCircle(QrColors.DARK, radius = 3f * module * grow, center = center, style = Stroke(width = module * grow))
    val side = module * EYE_SIDE * grow
    rotate(EYE_TURN * (1 - grow), center) {
        drawShape(eye, center - Offset(side / 2, side / 2), Size(side, side), QrColors.DARK)
    }
}

private fun DrawScope.drawShape(shape: Shape, topLeft: Offset, size: Size, color: Color) {
    val outline = shape.createOutline(size, layoutDirection, this)
    translate(topLeft.x, topLeft.y) { drawOutline(outline, color) }
}

private const val CODE_SHARE = 0.72f
private const val APPEAR_MILLIS = 700
private const val WAVE_SPREAD = 0.6f
private const val ACCENT_TURN = 90f
private const val EYE_TURN = 120f
private const val IMAGE_SIDE = 1024
private const val IMAGE_PADDING = 64
private const val IMAGE_TITLE_GAP = 32
private val IMAGE_TITLE_SIZE = 56.sp
private const val NOISE_NEAR = 55f
private const val NOISE_FAR = 15f
private const val NOISE_SIDE = 0.78f
private const val NOISE_CORNER = 0.3f
private const val TEXTURE_RADIUS = 0.22f
private const val DOT_RADIUS = 0.42f
private const val ACCENT_SIDE = 1.15f
private const val BAR_INSET = 0.08f
private const val EYE_SIDE = 3.3f

internal enum class QrBackdrop(val card: Color, val texture: Color, val noise: Color) {
    ON_DARK(Color(0xFFE6E6E9), Color(0xFFD2D2D6), Color(0xFFD0D0D4)),
    ON_LIGHT(Color(0xFFD5D5DA), Color(0xFFC1C1C6), Color(0xFFBFBFC4));

    companion object {
        fun behind(surface: Color): QrBackdrop = if (surface.luminance() < HALF) ON_DARK else ON_LIGHT

        private const val HALF = 0.5f
    }
}

internal object QrColors {
    val DARK = Color(0xFF1C1B1F)
    val GRAY = Color(0xFF5E5E62)
}

internal class QrLayout(
    val size: Int,
    val finders: List<Cell>,
    val bars: List<Bar>,
    val dots: List<Dot>,
    val texture: List<Cell>,
    val noise: List<Speck>
) {
    data class Cell(val x: Int, val y: Int) {
        fun center(module: Float) = Offset((x + 0.5f) * module, (y + 0.5f) * module)
    }

    enum class Tone(val color: Color) { DARK(QrColors.DARK), GRAY(QrColors.GRAY) }

    data class Bar(val cell: Cell, val length: Int, val horizontal: Boolean, val tone: Tone)

    data class Dot(val cell: Cell, val accent: Int?, val tone: Tone)

    data class Speck(val cell: Cell, val roll: Int)

    companion object {
        private const val FINDER = 7
        private const val FINDER_ZONE = FINDER + 1
        private const val ACCENT_EVERY = 7
        private const val GRAY_SHARE = 3
        private const val TONES = 10
        private const val PERCENT = 100
        private const val NOISE_SEED = 7919

        fun of(matrix: QrMatrix): QrLayout {
            val size = matrix.size
            val finders = listOf(Cell(0, 0), Cell(size - FINDER, 0), Cell(0, size - FINDER))
            fun inFinder(x: Int, y: Int) = finders.any { x - it.x in -1 until FINDER_ZONE && y - it.y in -1 until FINDER_ZONE }
            fun dark(x: Int, y: Int) = matrix[x, y] && !inFinder(x, y)
            val taken = Array(size) { BooleanArray(size) }
            val bars = mutableListOf<Bar>()
            for (y in 0 until size) {
                var x = 0
                while (x < size) {
                    val start = x
                    while (x < size && dark(x, y)) x++
                    if (x - start >= 2) {
                        bars += Bar(Cell(start, y), x - start, horizontal = true, tone(start, y))
                        for (i in start until x) taken[y][i] = true
                    }
                    if (x == start) x++
                }
            }
            for (x in 0 until size) {
                var y = 0
                while (y < size) {
                    val start = y
                    while (y < size && dark(x, y) && !taken[y][x]) y++
                    if (y - start >= 2) {
                        bars += Bar(Cell(x, start), y - start, horizontal = false, tone(x, start))
                        for (i in start until y) taken[i][x] = true
                    }
                    if (y == start) y++
                }
            }
            val dots = mutableListOf<Dot>()
            val texture = mutableListOf<Cell>()
            for (y in 0 until size) for (x in 0 until size) {
                when {
                    inFinder(x, y) -> Unit
                    dark(x, y) && !taken[y][x] -> dots += Dot(Cell(x, y), hash(x, y).takeIf { it % ACCENT_EVERY == 0 }?.div(ACCENT_EVERY), tone(x, y))
                    !matrix[x, y] -> texture += Cell(x, y)
                }
            }
            val noiseReach = ceil((1 - CODE_SHARE) / (2 * CODE_SHARE) * size).toInt()
            return QrLayout(size, finders, bars, dots, texture, noise(size, noiseReach))
        }

        private fun noise(size: Int, reach: Int): List<Speck> {
            val specks = mutableListOf<Speck>()
            for (y in -reach until size + reach) for (x in -reach until size + reach) {
                if (x in 0 until size && y in 0 until size) continue
                specks += Speck(Cell(x, y), hash(x + NOISE_SEED, y + NOISE_SEED) % PERCENT)
            }
            return specks
        }

        private fun tone(x: Int, y: Int) = if (hash(y, x) % TONES < GRAY_SHARE) Tone.GRAY else Tone.DARK

        private fun hash(x: Int, y: Int) = (x * 73856093 xor y * 19349663) and Int.MAX_VALUE
    }
}
