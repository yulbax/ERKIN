package io.github.yulbax.erkin.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import io.github.yulbax.erkin.ui.theme.ERKINTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.runtime.remember
import org.jetbrains.skia.Image
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.yulbax.erkin.qr.QrCodeReader
import io.github.yulbax.erkin.qr.QrCodeWriter
import java.io.File
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Test

private const val FONT_FRAMES = 10
private const val APPEAR_FRAMES = 20
private const val FRAME_NANOS = 100_000_000L

class QrCodeRenderTest {
    private val outputDir = File("build/screenshots").apply { mkdirs() }

    @Test
    fun aShortLinkReadsBackOnDarkAndLightBackgrounds() {
        val link = "vless://0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0@a.example:443?security=tls&sni=a.example#Home"
        assertEquals(link, renderAndRead(link, Color.Black, "qr-short-dark"))
        assertEquals(link, renderAndRead(link, Color.White, "qr-short-light"))
    }

    @Test
    fun aLongRealityLinkReadsBack() {
        val link = "vless://0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0@203.0.113.42:443?encryption=none&flow=xtls-rprx-vision" +
            "&security=reality&sni=www.microsoft.com&fp=chrome&pbk=Zq3mK8vN2xR7tY5uW1oP9aS4dF6gH0jL3kQ8zX2cV7b" +
            "&sid=6ba85179e30d4fc2&spx=%2F&type=tcp&headerType=none#%F0%9F%87%B3%F0%9F%87%B1%20Amsterdam%20Reality%20%E2%80%94%20main"
        assertEquals(link, renderAndRead(link, Color.Black, "qr-long-dark"))
        assertEquals(link, renderAndRead(link, Color.White, "qr-long-light"))
    }

    @Test
    fun theSharedImageReadsBackWithItsTitle() {
        val link = "vless://0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0@a.example:443?security=reality&sni=www.microsoft.com&fp=chrome&type=tcp#Amsterdam"
        val layout = QrLayout.of(QrCodeWriter.encode(link)!!)
        var image: ImageBitmap? = null
        val scene = ImageComposeScene(width = 100, height = 100) {
            ERKINTheme {
                val style = rememberQrStyle()
                val measurer = rememberTextMeasurer()
                val titleStyle = MaterialTheme.typography.headlineSmall
                image = remember(titleStyle) { qrImage(layout, style, "Amsterdam", titleStyle, measurer) }
            }
        }
        try {
            repeat(FONT_FRAMES) { scene.render(it * FRAME_NANOS) }
        } finally {
            scene.close()
        }
        val shared = image!!
        File(outputDir, "qr-shared.png").writeBytes(Image.makeFromBitmap(shared.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        val pixels = IntArray(shared.width * shared.height)
        shared.readPixels(pixels)
        assertEquals(link, QrCodeReader.read(shared.width, shared.height, pixels))
    }

    private fun renderAndRead(text: String, background: Color, name: String): String? {
        val matrix = QrCodeWriter.encode(text)!!
        val side = 720
        val scene = ImageComposeScene(width = side, height = side, density = Density(2f)) {
            MaterialTheme(colorScheme = if (background == Color.Black) darkColorScheme() else lightColorScheme()) {
                Box(Modifier.fillMaxSize().background(background).padding(24.dp)) { QrCode(matrix, Modifier.fillMaxSize()) }
            }
        }
        try {
            repeat(APPEAR_FRAMES - 1) { scene.render(it * FRAME_NANOS) }
            val image = scene.render((APPEAR_FRAMES - 1) * FRAME_NANOS)
            File(outputDir, "$name.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            val bitmap = image.toComposeImageBitmap()
            val pixels = IntArray(side * side)
            bitmap.readPixels(pixels)
            return QrCodeReader.read(side, side, pixels)
        } finally {
            scene.close()
        }
    }
}
