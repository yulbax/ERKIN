package io.github.yulbax.erkin.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type

@Stable
class NestedFocus internal constructor() {
    private val owner = FocusRequester()
    private val inside = FocusRequester()

    val ownerModifier: Modifier = Modifier.focusRequester(owner).focusProperties { end = inside }.keepFocusWhileHeld()
    val insideModifier: Modifier = Modifier.focusRequester(inside).focusProperties { start = owner }.keepFocusWhileHeld()
}

@Composable
fun rememberNestedFocus(): NestedFocus = remember { NestedFocus() }

private fun Modifier.keepFocusWhileHeld(): Modifier = onKeyEvent { it.type == KeyEventType.KeyDown && it.key in SELECT_KEYS }

private val SELECT_KEYS = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)
