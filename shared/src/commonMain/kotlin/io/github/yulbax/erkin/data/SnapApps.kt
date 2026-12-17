package io.github.yulbax.erkin.data

object SnapApps {
    const val DATA_DIR = "/var/lib/snapd/desktop"
    private const val PREFIX = "snap."
    private val PROGRAM = Regex("^(?:/var/lib/snapd)?/snap/(?!bin/)([^/]+)/[^/]+/.+$")
    private val COMMAND = Regex("^((?:/var/lib/snapd)?/snap)/bin/([^/.]+)[^/]*$")
    private val RUNNERS = setOf("snap", "snapd")

    fun idOf(instance: String): String = PREFIX + instance

    fun idByPath(path: String): String? =
        PROGRAM.find(path)?.let { idOf(it.groupValues[1]) } ?: COMMAND.find(path)?.let { idOf(it.groupValues[2]) }

    fun nameOf(id: String): String = id.removePrefix(PREFIX)

    fun isRunner(program: String): Boolean = executableName(program) in RUNNERS

    fun appDirOf(command: String): String? = COMMAND.find(command)?.let { "${it.groupValues[1]}/${it.groupValues[2]}" }
}
