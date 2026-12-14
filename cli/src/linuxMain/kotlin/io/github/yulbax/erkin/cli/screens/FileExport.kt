package io.github.yulbax.erkin.cli.screens

import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import kotlinx.io.IOException
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.writeString

internal fun Navigator.saveFile(rawPath: String, content: String) {
    val target = absolutePath(rawPath.trim())
    val message = try {
        target.parent?.let(SystemFileSystem::createDirectories)
        SystemFileSystem.sink(target).buffered().use { it.writeString(content) }
        Tr(Text.rule_saved_as, target)
    } catch (error: IOException) {
        "${Tr(Text.dialog_error)}: ${error.message ?: target}"
    }
    show(Snackbar(message))
}

internal fun absolutePath(raw: String): Path {
    val path = Path(raw)
    return if (path.isAbsolute) path else Path(SystemFileSystem.resolve(Path(".")), raw)
}
