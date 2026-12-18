package io.github.yulbax.erkin.cli.tui

import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr

enum class Key(val sign: String) {
    ENTER("Enter"),
    SPACE("Space"),
    ESCAPE("Esc"),
    TAB("Tab"),
    LEFT_RIGHT("←→"),
    F1("F1"), F5("F5"), F6("F6"),
    A("a"), B("b"), C("c"), D("d"), E("e"), F("f"), G("g"), I("i"), Q("q"), R("r"), S("s"), T("t"), V("v"), W("w"), X("x"), Z("z");

    fun stepOf(input: TuiInput): Int? = when (input) {
        is TuiInput.Typed -> 1.takeIf { input.shortcut?.toString() == if (this == SPACE) " " else sign }
        is TuiInput.Key -> when (input.key) {
            TuiKey.ENTER -> 1.takeIf { this == ENTER }
            TuiKey.ESCAPE -> 1.takeIf { this == ESCAPE }
            TuiKey.TAB, TuiKey.BACKTAB -> (if (input.key == TuiKey.TAB) 1 else -1).takeIf { this == TAB }
            TuiKey.RIGHT, TuiKey.LEFT -> (if (input.key == TuiKey.RIGHT) 1 else -1).takeIf { this == LEFT_RIGHT }
            TuiKey.F1 -> 1.takeIf { this == F1 }
            TuiKey.F5 -> 1.takeIf { this == F5 }
            TuiKey.F6 -> 1.takeIf { this == F6 }
            else -> null
        }
    }
}

class Button(val key: Key, text: Text, val enabled: Boolean = true, val run: (step: Int) -> Unit) {
    val label: String = Tr(text)

    infix fun over(below: Button) = KeyColumn(this, below)
}

class KeyColumn(val above: Button, val below: Button) {
    val buttons: List<Button> get() = listOf(above, below)
}

class Keys(vararg val columns: KeyColumn) {
    init {
        val used = columns.flatMap { it.buttons }.map { it.key }
        require(used.size == used.toSet().size) { "one key for two buttons: $used" }
    }

    fun press(input: TuiInput): Boolean {
        columns.forEach { column ->
            column.buttons.filter { it.enabled }.forEach { button ->
                button.key.stepOf(input)?.let { step ->
                    button.run(step)
                    return true
                }
            }
        }
        return false
    }

    fun pressEnter() {
        press(TuiInput.Key(TuiKey.ENTER))
    }

    companion object {
        val NONE = Keys()
    }
}
