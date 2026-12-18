package io.github.yulbax.erkin.cli.screens

import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.tui.Button
import io.github.yulbax.erkin.cli.tui.Key
import io.github.yulbax.erkin.cli.tui.KeyColumn

internal fun <T> List<T>.moved(item: T, by: Int): List<T>? {
    val index = indexOf(item)
    val target = index + by
    if (index < 0 || target !in indices) return null
    return toMutableList().apply { add(target, removeAt(index)) }
}

internal fun moveColumn(canMove: (by: Int) -> Boolean, move: (by: Int) -> Unit): KeyColumn =
    Button(Key.F5, Text.tui_key_up, canMove(UP)) { move(UP) } over Button(Key.F6, Text.tui_key_down, canMove(DOWN)) { move(DOWN) }

private const val UP = -1
private const val DOWN = 1
