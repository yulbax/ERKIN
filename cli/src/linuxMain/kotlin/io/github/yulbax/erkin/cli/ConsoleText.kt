package io.github.yulbax.erkin.cli

object ConsoleText {
    private const val STACK_FRAME = "\n    at "
    private val EXCEPTION_PREFIX = Regex("^[\\w.$]+(Exception|Error): ")

    fun of(text: String): String = text.substringBefore(STACK_FRAME)
        .lines()
        .joinToString(": ") { line -> line.replace(EXCEPTION_PREFIX, "") }
}
