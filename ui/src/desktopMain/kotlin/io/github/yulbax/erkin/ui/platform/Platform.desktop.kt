package io.github.yulbax.erkin.ui.platform

import androidx.compose.material3.ColorScheme
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.TooltipPlacement
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import java.util.prefs.Preferences
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Toolkit
import java.awt.Image as AwtImage
import java.awt.image.BufferedImage
import java.util.concurrent.ConcurrentHashMap
import org.jetbrains.skia.Rect
import org.jetbrains.skia.svg.SVGDOM
import org.jetbrains.skia.svg.SVGLength
import org.jetbrains.skia.svg.SVGLengthContext
import org.jetbrains.skia.svg.SVGLengthUnit
import org.jetbrains.skia.Surface
import org.jetbrains.skia.Image
import org.jetbrains.skia.Data
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import io.github.yulbax.erkin.qr.QrCodeReader
import io.github.yulbax.erkin.util.readBounded
import io.github.yulbax.erkin.qr.QrCodeWriter
import io.github.yulbax.erkin.qr.QrMatrix
import kotlinx.coroutines.withContext
import kotlinx.io.Source
import kotlinx.io.asSource
import kotlinx.io.buffered
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.FontRasterizationSettings
import androidx.compose.ui.text.FontSmoothing
import androidx.compose.ui.text.PlatformParagraphStyle
import androidx.compose.ui.text.PlatformTextStyle
import java.awt.RenderingHints
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import io.github.yulbax.erkin.ui.res.Res
import io.github.yulbax.erkin.ui.res.share_copied
import org.jetbrains.compose.resources.stringResource

@Composable
actual fun rememberShowMessage(): (String) -> Unit = LocalMessages.current

@Composable
actual fun rememberVpnStartRequest(onGranted: () -> Unit): () -> Unit = onGranted

@Composable
actual fun rememberLocalNetworkRequest(onResult: (granted: Boolean) -> Unit): () -> Unit = { onResult(true) }

@Composable
actual fun localNetworkAllowed(): Boolean = true

@Composable
actual fun rememberSharer(): Sharer {
    val copy = rememberCopyText(stringResource(Res.string.share_copied))
    return remember(copy) { DesktopSharer(copy) }
}

private class DesktopSharer(private val copy: (String) -> Unit) : Sharer {
    override val opensChooser: Boolean = false

    override fun shareText(text: String, title: String) = copy(text)

    override suspend fun shareFile(prefix: String, extension: String, mimeType: String, content: String, title: String) {
        val target = chooseFile(title, FileDialog.SAVE, "$prefix.$extension") ?: return
        withContext(Dispatchers.IO) { target.writeText(content) }
    }

    override suspend fun shareImage(image: ImageBitmap, caption: String, title: String) = copy(caption)
}

@Composable
actual fun rememberCopyText(confirmation: String): (String) -> Unit {
    val showMessage = LocalMessages.current
    return remember(showMessage, confirmation) {
        { text ->
            Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
            showMessage(confirmation)
        }
    }
}

@Composable
actual fun rememberPaste(onText: (String) -> Unit, onQrRead: (String?) -> Unit): (() -> Unit)? {
    val scope = rememberCoroutineScope()
    val focused = LocalWindowInfo.current.isWindowFocused
    val kind = remember(focused) { ClipKind.entries.firstOrNull { clipboardHas(it.flavor) } } ?: return null
    return {
        when (kind) {
            ClipKind.TEXT -> (clipboardData(kind.flavor) as? String)?.let(onText)
            ClipKind.IMAGE -> (clipboardData(kind.flavor) as? AwtImage)?.let { image ->
                scope.launch { onQrRead(withContext(Dispatchers.Default) { readQr(image) }) }
            }
        }
    }
}

private enum class ClipKind(val flavor: DataFlavor) {
    TEXT(DataFlavor.stringFlavor),
    IMAGE(DataFlavor.imageFlavor)
}

private fun clipboardHas(flavor: DataFlavor): Boolean =
    runCatching { Toolkit.getDefaultToolkit().systemClipboard.isDataFlavorAvailable(flavor) }.getOrDefault(false)

private fun clipboardData(flavor: DataFlavor): Any? =
    runCatching { Toolkit.getDefaultToolkit().systemClipboard.getData(flavor) }.getOrNull()

@Composable
actual fun rememberFilePicker(mimeTypes: List<String>, onPicked: (PickedFile) -> Unit): () -> Unit = {
    chooseFile(title = "", mode = FileDialog.LOAD, suggestedName = null)?.let { file ->
        onPicked(object : PickedFile {
            override val name: String = file.name

            override fun open(): Source = file.inputStream().asSource().buffered()
        })
    }
}

actual fun encodeQr(text: String): QrMatrix? = QrCodeWriter.encode(text)

@Composable
actual fun rememberQrScan(onRead: (String?) -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    return {
        chooseFile(title = "", mode = FileDialog.LOAD, suggestedName = null)?.let { file ->
            scope.launch { onRead((withContext(Dispatchers.IO) { readQrImage { file.inputStream().asSource().buffered() } } as? QrFile.Read)?.text) }
        }
    }
}

private fun readQr(image: AwtImage): String? = runCatching {
    val width = image.getWidth(null)
    val height = image.getHeight(null)
    if (width <= 0 || height <= 0) return@runCatching null
    val argb = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
    argb.createGraphics().apply { drawImage(image, 0, 0, null) }.dispose()
    QrCodeReader.read(width, height, argb.getRGB(0, 0, width, height, null, 0, width))
}.getOrNull()

actual suspend fun readQrFile(file: PickedFile): QrFile = withContext(Dispatchers.IO) { readQrImage(file::open) }

private fun readQrImage(open: () -> Source?): QrFile {
    val image = runCatching {
        open()?.use { Image.makeFromEncoded(it.readBounded(QrCodeReader.MAX_FILE_BYTES)) }
    }.getOrNull() ?: return QrFile.NotImage
    return QrFile.Read(runCatching {
        val bitmap = image.toComposeImageBitmap()
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.readPixels(pixels)
        QrCodeReader.read(bitmap.width, bitmap.height, pixels)
    }.getOrNull())
}

@Composable
actual fun rememberSystemVpnSettings(): (() -> Unit)? = null

@Composable
actual fun rememberAppIcon(appId: String, path: String?): ImageBitmap? {
    val key = path ?: appId
    return produceState(initialValue = ExecutableIcons.cached(key), key1 = key) {
        if (value == null) value = withContext(Dispatchers.IO) { ExecutableIcons.load(key) }
    }.value
}

private object ExecutableIcons {
    private const val SIZE = 64
    private val icons = ConcurrentHashMap<String, ImageBitmap>()

    fun cached(path: String): ImageBitmap? = icons[path]

    fun load(path: String): ImageBitmap? {
        icons[path]?.let { return it }
        DesktopAppIcons.fileFor(path)?.let { icon -> decode(icon)?.let { return it.also { bitmap -> icons[path] = bitmap } } }
        val image = DesktopShell.executableIcon?.invoke(path, SIZE) ?: return null
        return image.toComposeImageBitmap().also { icons[path] = it }
    }

    private fun decode(icon: File): ImageBitmap? = runCatching {
        val bytes = icon.readBytes()
        if (icon.extension.equals("svg", ignoreCase = true)) {
            renderSvg(bytes, SIZE)
        } else {
            Image.makeFromEncoded(bytes).toComposeImageBitmap()
        }
    }.getOrNull()
}

internal fun renderSvg(bytes: ByteArray, size: Int): ImageBitmap {
    val svg = SVGDOM(Data.makeFromBytes(bytes))
    svg.root?.let { root ->
        if (root.viewBox == null) {
            val intrinsic = root.getIntrinsicSize(SVGLengthContext(size.toFloat(), size.toFloat()))
            if (intrinsic.x > 0f && intrinsic.y > 0f) root.viewBox = Rect.makeWH(intrinsic.x, intrinsic.y)
        }
        root.width = SVGLength(100f, SVGLengthUnit.PERCENTAGE)
        root.height = SVGLength(100f, SVGLengthUnit.PERCENTAGE)
    }
    svg.setContainerSize(size.toFloat(), size.toFloat())
    val surface = Surface.makeRasterN32Premul(size, size)
    svg.render(surface.canvas)
    return surface.makeImageSnapshot().toComposeImageBitmap()
}

object DesktopShell {
    @Volatile var executableIcon: ((path: String, size: Int) -> BufferedImage?)? = null
        private set
    @Volatile var revealInFolder: ((path: String) -> Unit)? = null
        private set

    fun install(
        executableIcon: ((path: String, size: Int) -> BufferedImage?)?,
        revealInFolder: ((path: String) -> Unit)?
    ) {
        this.executableIcon = executableIcon
        this.revealInFolder = revealInFolder
    }
}

object DesktopAppIcons {
    private val files = ConcurrentHashMap<String, File>()

    fun remember(app: String, icon: File) {
        files[app] = icon
    }

    fun fileFor(app: String): File? = files[app]
}

@Composable
actual fun platformColorScheme(darkTheme: Boolean): ColorScheme? = null

actual object AppLocale {
    private const val KEY = "language"
    private val PREFERENCE_NODES = listOf("io/github/yulbax/erkin", "io/github/yulbax/frkn")
    private val systemLocale: Locale = Locale.getDefault()
    private var file: File? = null
    private var selected: String? = null

    val revision = mutableIntStateOf(0)

    fun storeIn(file: File, importFromPreferences: Boolean) {
        this.file = file
        val stored = runCatching { file.takeIf { it.isFile }?.readText()?.trim() }.getOrNull()
        selected = (stored ?: if (importFromPreferences) importedLanguage(file) else null)?.ifBlank { null }
        selected?.let { Locale.setDefault(Locale.forLanguageTag(it)) }
    }

    actual fun currentTag(): String? = selected

    private fun importedLanguage(file: File): String? = runCatching {
        val root = Preferences.userRoot()
        PREFERENCE_NODES.firstNotNullOfOrNull { node -> root.takeIf { it.nodeExists(node) }?.node(node)?.get(KEY, null) }
            ?.also { file.writeText(it) }
    }.getOrNull()

    actual fun apply(tag: String?) {
        selected = tag
        Locale.setDefault(tag?.let(Locale::forLanguageTag) ?: systemLocale)
        runCatching { file?.let { if (tag == null) it.delete() else it.writeText(tag) } }
        revision.intValue++
    }
}

@Composable
fun ProvideAppLocale(content: @Composable () -> Unit) {
    val revision = AppLocale.revision.intValue
    val density = LocalDensity.current
    val localeDensity = remember(density, revision) { object : Density by density {} }
    CompositionLocalProvider(LocalDensity provides localeDensity, content = content)
}

private fun chooseFile(title: String, mode: Int, suggestedName: String?): File? {
    val dialog = FileDialog(null as Frame?, title, mode)
    suggestedName?.let { dialog.file = it }
    dialog.isVisible = true
    val name = dialog.file ?: return null
    return File(dialog.directory, name)
}

actual val appsCanBypass: Boolean = false

actual val scrollbarEdgeInset: Dp = 6.dp

actual val revealInFolder: ((path: String) -> Unit)? get() = DesktopShell.revealInFolder

actual val scrollbarAlwaysVisible: Boolean = true

actual val serverListScrollbar: Boolean = true

actual val drawerSwipeToOpen: Boolean = false

actual val supportsAppIcons: Boolean = true

actual val bundledTextFontFamily: FontFamily? by lazy {
    BundledResources.fontFamily(
        "google_sans_regular.ttf" to FontWeight.Normal,
        "google_sans_medium.ttf" to FontWeight.Medium,
        "google_sans_bold.ttf" to FontWeight.Bold
    )
}

@OptIn(ExperimentalTextApi::class)
actual val platformTextStyle: PlatformTextStyle? by lazy {
    if (!systemUsesRgbClearType()) return@lazy null
    val defaults = FontRasterizationSettings.PlatformDefault
    PlatformTextStyle(
        spanStyle = null,
        paragraphStyle = PlatformParagraphStyle(
            FontRasterizationSettings(
                smoothing = FontSmoothing.SubpixelAntiAlias,
                hinting = defaults.hinting,
                subpixelPositioning = defaults.subpixelPositioning,
                autoHintingForced = defaults.autoHintingForced
            )
        )
    )
}

private fun systemUsesRgbClearType(): Boolean {
    val hints = runCatching { Toolkit.getDefaultToolkit().getDesktopProperty("awt.font.desktophints") }
        .getOrNull() as? Map<*, *> ?: return false
    return hints[RenderingHints.KEY_TEXT_ANTIALIASING] == RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
actual fun HoverHint(text: String, enabled: Boolean, content: @Composable () -> Unit) {
    if (!enabled) {
        content()
        return
    }
    TooltipArea(
        tooltip = {
            Surface(
                shape = MaterialTheme.shapes.extraSmall,
                color = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                shadowElevation = 4.dp
            ) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        },
        delayMillis = 500,
        tooltipPlacement = TooltipPlacement.CursorPoint(offset = DpOffset(0.dp, 16.dp))
    ) {
        content()
    }
}
