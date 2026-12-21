package io.github.yulbax.erkin.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(InternalComposeUiApi::class)
class NestedFocusTest {
    private val focused = mutableSetOf<String>()

    @Test
    fun arrowsMoveBetweenTheRowAndItsButton() = withRow { row ->
        assertEquals(setOf("row"), focused)
        row.move(FocusDirection.Right)
        assertEquals(setOf("button"), focused)
        row.move(FocusDirection.Left)
        assertEquals(setOf("row"), focused)
    }

    @Test
    fun holdingSelectKeepsTheFocusOnTheRow() = withRow { row ->
        repeat(5) { row.press(Key.DirectionCenter) }
        assertEquals(setOf("row"), focused)
    }

    private class FocusedRow(private val scene: ImageComposeScene, private val focusManager: () -> FocusManager) {
        private var frame = 0L

        fun settle() = repeat(3) { scene.render(frame++ * FRAME) }

        fun move(direction: FocusDirection) {
            focusManager().moveFocus(direction)
            settle()
        }

        fun press(key: Key) {
            scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown))
            settle()
        }
    }

    private fun withRow(check: (FocusedRow) -> Unit) {
        lateinit var focusManager: FocusManager
        val scene = ImageComposeScene(200, 100) {
            focusManager = LocalFocusManager.current
            val nested = rememberNestedFocus()
            val start = remember { FocusRequester() }
            LaunchedEffect(Unit) { start.requestFocus() }
            Row(
                Modifier.fillMaxWidth()
                    .focusRequester(start)
                    .onFocusChanged { mark("row", it.isFocused) }
                    .then(nested.ownerModifier)
                    .combinedClickable(onLongClick = {}, onClick = {})
            ) {
                Box(nested.insideModifier) {
                    Box(Modifier.size(20.dp).onFocusChanged { mark("button", it.isFocused) }.clickable {})
                }
            }
        }
        try {
            check(FocusedRow(scene) { focusManager }.apply { settle() })
        } finally {
            scene.close()
        }
    }

    private fun mark(name: String, isFocused: Boolean) {
        if (isFocused) focused += name else focused -= name
    }

    private companion object {
        const val FRAME = 16_000_000L
    }
}
