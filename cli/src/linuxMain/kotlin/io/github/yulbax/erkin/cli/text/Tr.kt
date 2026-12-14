package io.github.yulbax.erkin.cli.text

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString
import platform.posix.getenv

enum class Quantity { ZERO, ONE, TWO, FEW, MANY, OTHER }

enum class PluralRule(val languages: Set<String>) {
    EAST_SLAVIC(setOf("ru", "uk")) {
        override fun quantity(count: Int): Quantity {
            val units = count % 10
            val tens = count % 100
            return when {
                units == 1 && tens != 11 -> Quantity.ONE
                units in 2..4 && tens !in 12..14 -> Quantity.FEW
                else -> Quantity.MANY
            }
        }
    },
    ZERO_OR_ONE(setOf("fa")) {
        override fun quantity(count: Int) = if (count == 0 || count == 1) Quantity.ONE else Quantity.OTHER
    },
    NO_FORMS(setOf("zh")) {
        override fun quantity(count: Int) = Quantity.OTHER
    },
    ONE_OR_OTHER(emptySet()) {
        override fun quantity(count: Int) = if (count == 1) Quantity.ONE else Quantity.OTHER
    };

    abstract fun quantity(count: Int): Quantity

    companion object {
        fun of(language: String): PluralRule = entries.firstOrNull { language in it.languages } ?: ONE_OR_OTHER
    }
}

object Tr {
    private const val FALLBACK = "en"
    private val LOCALE_VARIABLES = listOf("LC_ALL", "LC_MESSAGES", "LANG")

    val language: String = detectLanguage()
    private val rule = PluralRule.of(language)
    private val strings = TextTables.strings(language)
    private val plurals = TextTables.plurals(language)
    private val fallbackStrings = TextTables.strings(FALLBACK)
    private val fallbackPlurals = TextTables.plurals(FALLBACK)

    operator fun invoke(text: Text, vararg args: Any?): String {
        val pattern = strings?.get(text.ordinal) ?: fallbackStrings?.get(text.ordinal) ?: text.name
        return format(pattern, args)
    }

    fun plural(plural: Plural, count: Int, vararg args: Any?): String {
        val forms = plurals?.get(plural.ordinal)
        val pattern = forms?.get(rule.quantity(count).ordinal) ?: forms?.get(Quantity.OTHER.ordinal)
            ?: fallbackPlurals?.get(plural.ordinal)?.let { it[PluralRule.ONE_OR_OTHER.quantity(count).ordinal] ?: it[Quantity.OTHER.ordinal] }
            ?: plural.name
        return format(pattern, if (args.isEmpty()) arrayOf(count) else args)
    }

    @OptIn(ExperimentalForeignApi::class)
    private fun detectLanguage(): String {
        val locale = LOCALE_VARIABLES.firstNotNullOfOrNull { name -> getenv(name)?.toKString()?.takeIf { it.isNotBlank() } }
        val tag = locale?.substringBefore('.')?.substringBefore('_')?.substringBefore('@')?.lowercase()
        return tag?.takeIf { it in TextTables.languages } ?: FALLBACK
    }

    internal fun format(pattern: String, args: Array<out Any?>): String = buildString {
        var index = 0
        var next = 0
        while (index < pattern.length) {
            val char = pattern[index]
            if (char != '%' || index + 1 >= pattern.length) {
                append(char)
                index++
                continue
            }
            if (pattern[index + 1] == '%') {
                append('%')
                index += 2
                continue
            }
            var cursor = index + 1
            while (cursor < pattern.length && pattern[cursor].isDigit()) cursor++
            val positional = cursor < pattern.length && pattern[cursor] == '$' && cursor > index + 1
            val argument = if (positional) pattern.substring(index + 1, cursor).toInt() - 1 else next++
            val conversion = if (positional) cursor + 1 else index + 1
            if (conversion < pattern.length && pattern[conversion] in "sd") {
                append(args.getOrNull(argument)?.toString().orEmpty())
                index = conversion + 1
            } else {
                append(char)
                index++
            }
        }
    }
}
