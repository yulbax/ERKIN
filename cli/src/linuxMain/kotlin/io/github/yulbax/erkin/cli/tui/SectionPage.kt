package io.github.yulbax.erkin.cli.tui

class PageHeader(val lead: String? = null, val notes: List<HeaderNote> = emptyList()) {
    val isEmpty: Boolean get() = lead == null && notes.isEmpty()
}

class HeaderNote(val text: String, val tone: NoteTone = NoteTone.ACCENT, val typing: Boolean = false)

enum class NoteTone { ACCENT, WARNING, MUTED }

fun TuiFrame.sectionPage(header: PageHeader, onBack: (() -> Unit)?, content: TuiFrame.() -> Unit) = rowAbove({ column(Look.Flex) { content() } }) {
    text(HEADER_INDENT)
    onBack?.let { back -> text("${Glyph.BACK} ", Look.Foreground(theme.onSurfaceVariant), Look.Click(back)) }
    header.lead?.let { text(it, Look.Bold) }
    header.notes.forEachIndexed { index, note ->
        val gap = if (index == 0 && header.lead == null) "" else NOTE_GAP
        text("$gap${note.text}", Look.Foreground(note.tone.color()))
        if (note.typing) text(" ", Look.Inverted)
    }
    filler()
    focusedList?.let { text("$NOTE_GAP${it.label} ", Look.Foreground(theme.onSurfaceVariant)) }
}

fun TuiFrame.inset(vararg looks: Look, content: TuiFrame.() -> Unit) = row(*looks) {
    text(CONTENT_INSET)
    content()
}

fun TuiFrame.pageMessage(message: String) = inset { text(message, Look.Foreground(theme.onSurfaceVariant)) }

val TuiFrame.insetWidth: Int get() = (size.columns - 2 * CONTENT_INSET.length).coerceAtLeast(0)

private fun NoteTone.color(): UInt = when (this) {
    NoteTone.ACCENT -> theme.primary
    NoteTone.WARNING -> theme.warning
    NoteTone.MUTED -> theme.onSurfaceVariant
}

private val theme get() = Theme.current

private const val HEADER_INDENT = " "
private const val CONTENT_INSET = " "
private const val NOTE_GAP = "   "
