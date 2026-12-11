package io.github.yulbax.erkin.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Test

class VerticalScrollbarTest {
    @Test
    fun aListShorterThanTheThumbStillDraws() {
        val scene = ImageComposeScene(400, 400, Density(2.625f)) {
            Box(Modifier.width(150.dp).height(40.dp)) {
                ScrollableLazyColumn {
                    items(57) { Text("server $it") }
                }
            }
        }
        try {
            scene.render(0)
            scene.render(16_000_000)
        } finally {
            scene.close()
        }
    }
}
