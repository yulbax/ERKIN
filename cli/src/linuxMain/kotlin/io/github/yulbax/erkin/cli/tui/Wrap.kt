package io.github.yulbax.erkin.cli.tui

fun TuiFrame.wrap(text: String, width: Int): List<String> {
    val lines = mutableListOf<String>()
    text.split('\n').forEach { paragraph -> wrapParagraph(paragraph.replace("\t", TAB), width.coerceAtLeast(1), lines) }
    return lines
}

private fun TuiFrame.wrapParagraph(text: String, width: Int, lines: MutableList<String>) {
    val line = StringBuilder()
    var used = 0
    fun breakLine() {
        lines += line.toString().trimEnd()
        line.clear()
        used = 0
    }
    TOKEN.findAll(text).forEach { match ->
        var token = match.value
        var tokenWidth = textWidth(token)
        when {
            used + tokenWidth <= width -> {
                line.append(token)
                used += tokenWidth
            }
            token.isBlank() -> if (used > 0) breakLine()
            else -> {
                if (used > 0) breakLine()
                while (tokenWidth > width) {
                    val head = prefixWithin(token, width).ifEmpty { token.take(if (token[0].isHighSurrogate()) 2 else 1) }
                    lines += head
                    token = token.substring(head.length)
                    tokenWidth = textWidth(token)
                }
                line.append(token)
                used = tokenWidth
            }
        }
    }
    breakLine()
}

private val TOKEN = Regex("\\s+|\\S+")
private const val TAB = "    "
