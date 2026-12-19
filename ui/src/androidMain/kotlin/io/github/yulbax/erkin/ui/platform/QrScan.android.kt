package io.github.yulbax.erkin.ui.platform

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import io.github.yulbax.erkin.qr.QrCodeReader
import io.github.yulbax.erkin.qr.QrCodeWriter
import io.github.yulbax.erkin.qr.QrMatrix
import io.github.yulbax.erkin.ui.res.Res
import io.github.yulbax.erkin.ui.res.qr_code
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.io.asInputStream
import org.jetbrains.compose.resources.stringResource

actual fun encodeQr(text: String): QrMatrix? = QrCodeWriter.encode(text)

private const val PHOTO_DIRECTORY = "qr"
private const val PHOTO_NAME = "photo.jpg"

@Composable
actual fun rememberQrScan(onRead: (String?) -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val title = stringResource(Res.string.qr_code)
    val photo = remember(context) { File(File(context.cacheDir, PHOTO_DIRECTORY), PHOTO_NAME) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val picked = result.data?.data
            scope.launch {
                onRead(withContext(Dispatchers.IO) {
                    when {
                        picked != null -> readQr { context.contentResolver.openInputStream(picked) }
                        photo.length() > 0 -> readQr { photo.inputStream() }
                        else -> null
                    }.also { photo.delete() }
                })
            }
        }
    }
    return {
        photo.parentFile?.mkdirs()
        photo.delete()
        val chooser = Intent.createChooser(
            Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE),
            title
        )
        if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
            val output = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photo)
            val camera = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                .putExtra(MediaStore.EXTRA_OUTPUT, output)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .apply { clipData = ClipData.newRawUri(null, output) }
            chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(camera))
        }
        try {
            launcher.launch(chooser)
        } catch (_: ActivityNotFoundException) {
            onRead(null)
        }
    }
}

actual suspend fun readQrFile(file: PickedFile): QrFile = withContext(Dispatchers.IO) {
    val open = { file.open()?.asInputStream() }
    val side = imageSide(open)
    if (side <= 0) QrFile.NotImage else QrFile.Read(readQr(open, side))
}

internal fun readQr(open: () -> InputStream?): String? = readQr(open, imageSide(open))

private fun imageSide(open: () -> InputStream?): Int = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open()?.use { BitmapFactory.decodeStream(it, null, bounds) }
    maxOf(bounds.outWidth, bounds.outHeight)
}.getOrDefault(0)

private fun readQr(open: () -> InputStream?, side: Int): String? = runCatching {
    if (side <= 0) return@runCatching null
    var sample = 1
    while (side / sample > QrCodeReader.MAX_SIDE) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val bitmap = open()?.use { BitmapFactory.decodeStream(it, null, options) } ?: return@runCatching null
    val width = bitmap.width
    val height = bitmap.height
    val pixels = IntArray(width * height)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    bitmap.recycle()
    QrCodeReader.read(width, height, pixels)
}.getOrNull()
