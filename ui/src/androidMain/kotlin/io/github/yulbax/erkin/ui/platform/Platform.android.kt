package io.github.yulbax.erkin.ui.platform

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import io.github.yulbax.erkin.data.ConnectionType
import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.net.Uri
import android.net.VpnService
import android.provider.OpenableColumns
import android.os.Build
import android.provider.Settings
import android.util.LruCache
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.core.graphics.createBitmap
import androidx.core.os.LocaleListCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.io.Source
import kotlinx.io.asSource
import kotlinx.io.buffered
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontFamily

@Composable
actual fun rememberShowMessage(): (String) -> Unit {
    val context = LocalContext.current
    return remember(context) { { message -> Toast.makeText(context, message, Toast.LENGTH_LONG).show() } }
}

@Composable
actual fun rememberVpnStartRequest(onGranted: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) onGranted()
    }
    val requestConsent = {
        val prepareIntent = VpnService.prepare(context)
        if (prepareIntent != null) consentLauncher.launch(prepareIntent) else onGranted()
    }
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { requestConsent() }

    return {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            requestConsent()
        }
    }
}

@Composable
actual fun rememberLocalNetworkRequest(onResult: (granted: Boolean) -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), onResult)
    return {
        if (context.localNetworkAllowed()) onResult(true) else launcher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
    }
}

@Composable
actual fun localNetworkAllowed(): Boolean = LocalContext.current.localNetworkAllowed()

private fun Context.localNetworkAllowed(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN ||
        checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

@Composable
actual fun rememberSharer(): Sharer {
    val context = LocalContext.current
    return remember(context) { AndroidSharer(context) }
}

private const val IMAGE_PREFIX = "erkin-qr"
private const val IMAGE_MIME_TYPE = "image/png"

private class AndroidSharer(private val context: Context) : Sharer {
    override val opensChooser: Boolean = true

    override fun shareText(text: String, title: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        runCatching { context.startActivity(Intent.createChooser(intent, title)) }
    }

    override suspend fun shareImage(image: ImageBitmap, caption: String, title: String) {
        val uri = ShareFiles.writeImage(context, IMAGE_PREFIX, image)
        val intent = ShareFiles.intent(uri, IMAGE_MIME_TYPE).apply {
            putExtra(Intent.EXTRA_TEXT, caption)
            clipData = ClipData.newRawUri(null, uri)
        }
        runCatching { context.startActivity(Intent.createChooser(intent, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    override suspend fun shareFile(prefix: String, extension: String, mimeType: String, content: String, title: String) {
        val uri = ShareFiles.write(context, prefix, extension, content)
        runCatching {
            context.startActivity(
                Intent.createChooser(ShareFiles.intent(uri, mimeType), title)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}

@Composable
actual fun rememberCopyText(confirmation: String): (String) -> Unit {
    val context = LocalContext.current
    return remember(context, confirmation) {
        { text ->
            context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(text, text))
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                Toast.makeText(context, confirmation, Toast.LENGTH_SHORT).show()
            }
        }
    }
}

@Composable
actual fun rememberPaste(onText: (String) -> Unit, onQrRead: (String?) -> Unit): (() -> Unit)? {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = remember(context) { context.getSystemService(ClipboardManager::class.java) }
    val focused = LocalWindowInfo.current.isWindowFocused
    var kind by remember { mutableStateOf<ClipKind?>(null) }
    DisposableEffect(clipboard) {
        val listener = ClipboardManager.OnPrimaryClipChangedListener { kind = clipboard.kind() }
        clipboard?.addPrimaryClipChangedListener(listener)
        onDispose { clipboard?.removePrimaryClipChangedListener(listener) }
    }
    LaunchedEffect(clipboard, focused) {
        if (focused) kind = clipboard.kind()
    }
    val shown = kind ?: return null
    return {
        val item = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
        when (shown) {
            ClipKind.TEXT -> item?.coerceToText(context)?.toString()?.let(onText)
            ClipKind.IMAGE -> item?.uri?.let { uri ->
                scope.launch { onQrRead(withContext(Dispatchers.IO) { readQr { context.contentResolver.openInputStream(uri) } }) }
            }
        }
    }
}

private enum class ClipKind(val mimeType: String) {
    TEXT("text/*"),
    IMAGE("image/*")
}

private fun ClipboardManager?.kind(): ClipKind? {
    val description = this?.primaryClipDescription ?: return null
    return ClipKind.entries.firstOrNull { description.hasMimeType(it.mimeType) }
}

@Composable
actual fun rememberFilePicker(mimeTypes: List<String>, onPicked: (PickedFile) -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            onPicked(object : PickedFile {
                override val name: String? = context.displayName(uri)

                override fun open(): Source? = context.contentResolver.openInputStream(uri)?.asSource()?.buffered()
            })
        }
    }
    return { launcher.launch(mimeTypes.toTypedArray()) }
}

@Composable
actual fun rememberSystemVpnSettings(): (() -> Unit)? {
    val context = LocalContext.current
    return {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_VPN_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}

@Composable
actual fun rememberAppIcon(appId: String, path: String?): ImageBitmap? {
    val context = LocalContext.current
    return produceState(initialValue = AppIconCache.get(appId), key1 = appId) {
        if (value == null) {
            value = withContext(Dispatchers.IO) { AppIconCache.load(context, appId) }
        }
    }.value
}

private object AppIconCache {
    private const val SIZE_PX = 128
    private const val BYTES_PER_ICON = SIZE_PX * SIZE_PX * 4

    private val cache = object : LruCache<String, ImageBitmap>(
        (Runtime.getRuntime().maxMemory() / 8).toInt().coerceAtLeast(4 * 1024 * 1024)
    ) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = BYTES_PER_ICON
    }

    fun get(packageName: String): ImageBitmap? = cache.get(packageName)

    fun load(context: Context, packageName: String): ImageBitmap? {
        cache.get(packageName)?.let { return it }
        return runCatching {
            val drawable = context.packageManager.getApplicationIcon(packageName)
            val bitmap = createBitmap(SIZE_PX, SIZE_PX)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, SIZE_PX, SIZE_PX)
            drawable.draw(canvas)
            bitmap.asImageBitmap()
        }.getOrNull()?.also { cache.put(packageName, it) }
    }
}

@Composable
actual fun platformColorScheme(darkTheme: Boolean): ColorScheme? = dynamicColorScheme(LocalContext.current, darkTheme)

internal fun dynamicColorScheme(context: Context, dark: Boolean): ColorScheme? = when {
    Build.VERSION.SDK_INT < Build.VERSION_CODES.S -> null
    dark -> dynamicDarkColorScheme(context)
    else -> dynamicLightColorScheme(context)
}

actual object AppLocale {
    actual fun currentTag(): String? = AppCompatDelegate.getApplicationLocales()[0]?.language

    actual fun apply(tag: String?) {
        AppCompatDelegate.setApplicationLocales(
            if (tag == null) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag)
        )
    }
}

actual val appsCanBypass: Boolean = true

actual val scrollbarEdgeInset: Dp = 0.dp

actual val revealInFolder: ((path: String) -> Unit)? = null

actual val scrollbarAlwaysVisible: Boolean = false

actual val serverListScrollbar: Boolean = false

actual val drawerSwipeToOpen: Boolean = true

actual val supportsAppIcons: Boolean = true

actual val bundledTextFontFamily: FontFamily? = null

actual val platformTextStyle: PlatformTextStyle? = null

@Composable
actual fun HoverHint(text: String, enabled: Boolean, content: @Composable () -> Unit) = content()

private fun Context.displayName(uri: Uri): String? = runCatching {
    contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }
}.getOrNull()
