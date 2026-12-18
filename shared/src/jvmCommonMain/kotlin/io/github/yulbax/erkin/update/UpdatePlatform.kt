package io.github.yulbax.erkin.update

import java.io.File

interface UpdatePlatform : UpdateTarget {
    override val track: ReleaseTrack get() = ReleaseTrack.APPS
    val downloadDir: File
    val selfUpdates: Boolean get() = true
    val checksOnLaunch: Boolean get() = selfUpdates

    fun install(file: File)
}
