package io.github.yulbax.erkin.desktop

import io.github.yulbax.erkin.data.AppDatabase
import io.github.yulbax.erkin.data.DataFiles
import java.io.File

object SandboxDataMove {
    private const val BACKUP_PREFIX = "backup-"
    private val LEFT_BEHIND = listOf(DataFiles.INSTANCE_LOCK, DataFiles.INSTANCE_SOCKET, AppDatabase.FILE_NAME + "-shm")

    fun into(dir: File, sandboxDir: File?, day: String) {
        if (sandboxDir == null || !File(sandboxDir, AppDatabase.FILE_NAME).isFile) return
        runCatching {
            if (File(dir, AppDatabase.FILE_NAME).exists()) backUp(dir, File(dir, BACKUP_PREFIX + day))
            sandboxDir.listFiles().orEmpty().filter { it.name !in LEFT_BEHIND }.forEach { it.copyRecursively(File(dir, it.name), overwrite = true) }
            sandboxDir.deleteRecursively()
        }
    }

    private fun backUp(dir: File, backup: File) {
        backup.mkdirs()
        dir.listFiles().orEmpty().filterNot { it.name.startsWith(BACKUP_PREFIX) }.forEach { it.renameTo(File(backup, it.name)) }
    }
}
