package io.github.yulbax.erkin.ui.platform

import androidx.compose.ui.unit.Dp
import io.github.yulbax.erkin.data.ConnectionType
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.io.Source
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontFamily
import io.github.yulbax.erkin.qr.QrMatrix

interface Sharer {
    val opensChooser: Boolean

    fun shareText(text: String, title: String)

    suspend fun shareFile(prefix: String, extension: String, mimeType: String, content: String, title: String)

    suspend fun shareImage(image: ImageBitmap, caption: String, title: String)
}

interface PickedFile {
    val name: String?

    fun open(): Source?
}

sealed interface QrFile {
    data object NotImage : QrFile

    class Read(val text: String?) : QrFile
}

val LocalMessages = compositionLocalOf<(String) -> Unit> { {} }

@Composable
expect fun rememberShowMessage(): (String) -> Unit

@Composable
expect fun rememberVpnStartRequest(onGranted: () -> Unit): () -> Unit

@Composable
expect fun rememberLocalNetworkRequest(onResult: (granted: Boolean) -> Unit): () -> Unit

@Composable
expect fun localNetworkAllowed(): Boolean

@Composable
expect fun rememberSharer(): Sharer

@Composable
expect fun rememberCopyText(confirmation: String): (String) -> Unit

@Composable
expect fun rememberFilePicker(mimeTypes: List<String>, onPicked: (PickedFile) -> Unit): () -> Unit

@Composable
expect fun rememberQrScan(onRead: (String?) -> Unit): () -> Unit

expect suspend fun readQrFile(file: PickedFile): QrFile

@Composable
expect fun rememberPaste(onText: (String) -> Unit, onQrRead: (String?) -> Unit): (() -> Unit)?

expect fun encodeQr(text: String): QrMatrix?

@Composable
expect fun rememberSystemVpnSettings(): (() -> Unit)?

@Composable
expect fun rememberAppIcon(appId: String, path: String?): ImageBitmap?

@Composable
expect fun HoverHint(text: String, enabled: Boolean, content: @Composable () -> Unit)

@Composable
expect fun platformColorScheme(darkTheme: Boolean): ColorScheme?

expect object AppLocale {
    fun currentTag(): String?

    fun apply(tag: String?)
}

expect val appsCanBypass: Boolean

val newAppsChannels: List<ConnectionType> = ConnectionType.FOR_NEW_APPS.filter { appsCanBypass || it != ConnectionType.BYPASS }

expect val revealInFolder: ((path: String) -> Unit)?

expect val scrollbarAlwaysVisible: Boolean

expect val scrollbarEdgeInset: Dp

expect val serverListScrollbar: Boolean

expect val drawerSwipeToOpen: Boolean

expect val supportsAppIcons: Boolean

expect val bundledTextFontFamily: FontFamily?

expect val platformTextStyle: PlatformTextStyle?
