package io.github.yulbax.erkin.desktop

import io.github.yulbax.erkin.data.HostFiles
import io.github.yulbax.erkin.data.ProgramIds
import io.github.yulbax.erkin.data.ProgramSearch
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Test

class ProgramSearchTest {

    private fun withHost(block: (HostSystem) -> Unit) = withRoot { _, host -> block(host) }

    private fun withRoot(block: (File, HostSystem) -> Unit) {
        val root = Files.createTempDirectory("erkin-path").toFile()
        try {
            fun file(path: String) = File(root, path).apply { parentFile.mkdirs() }
            fun binary(path: String) = file(path).apply { writeText("x"); setExecutable(true) }
            fun link(path: String, target: String) = Files.createSymbolicLink(file(path).toPath(), File(target).toPath())

            link("bin", "usr/bin")
            binary("usr/bin/curl")
            binary("usr/bin/python3.14")
            link("usr/bin/python", "python3.14")
            binary("usr/bin/curlie")
            binary("usr/local/bin/xcurl")
            file("usr/bin/curl-config.txt").writeText("x")
            binary("home/u/tools/fetch")
            block(
                root,
                HostSystem(
                    home = "/home/u",
                    dataHome = "/home/u/.local/share",
                    dataDirs = emptyList(),
                    path = listOf("/usr/local/bin", "/usr/bin", "/bin", "/usr/bin"),
                    visible = { root.path + it }
                )
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun everythingListsEachProgramOnPathOnce() = withHost { host ->
        assertEquals(
            listOf("/home/u/tools/fetch", "/usr/bin/curl", "/usr/bin/curlie", "/usr/bin/python3.14", "/usr/local/bin/xcurl").filter { !it.startsWith("/home") },
            ProgramSearch(host).everything().sorted()
        )
    }

    @Test
    fun theBestMatchComesFirstAndOnlyExecutablesMatch() = withHost { host ->
        assertEquals(listOf("/usr/bin/curl", "/usr/bin/curlie", "/usr/local/bin/xcurl"), ProgramSearch(host).matching("CURL"))
    }

    @Test
    fun lettersOfAProgramNameMayBeSkipped() = withHost { host ->
        assertEquals(listOf("/usr/bin/curl", "/usr/bin/curlie", "/usr/local/bin/xcurl"), ProgramSearch(host).matching("crl"))
    }

    @Test
    fun aLinkIsListedAsTheProgramItRuns() = withHost { host ->
        assertEquals(listOf("/usr/bin/python3.14"), ProgramSearch(host).matching("python"))
    }

    @Test
    fun aTypedPathIsAcceptedOnlyWhenItIsAProgram() = withHost { host ->
        assertEquals(listOf("/usr/bin/python3.14"), ProgramSearch(host).matching("/bin/python"))
        assertEquals(listOf("/home/u/tools/fetch"), ProgramSearch(host).matching(" ~/tools/fetch "))
        assertEquals(emptyList<String>(), ProgramSearch(host).matching("/usr/bin/curl-config.txt"))
        assertEquals(emptyList<String>(), ProgramSearch(host).matching("/usr/bin/missing"))
    }

    @Test
    fun aBlankQueryFindsNothing() = withHost { host ->
        assertEquals(emptyList<String>(), ProgramSearch(host).matching("  "))
    }

    @Test
    fun anUnchangedFolderIsReadOnce() = withHost { host ->
        val reads = mutableListOf<String>()
        val counted = object : HostFiles by host {
            override fun entries(dir: String): List<String> = host.entries(dir).also { reads += dir }
        }
        val search = ProgramSearch(counted)
        search.matching("curl")
        search.matching("python")
        assertEquals(listOf("/usr/local/bin", "/usr/bin", "/bin"), reads)
    }

    @Test
    fun aProgramAddedToAFolderIsFoundOnTheNextSearch() = withRoot { root, host ->
        val search = ProgramSearch(host)
        assertEquals(emptyList<String>(), search.matching("wget"))
        val bin = File(root, "usr/local/bin")
        File(bin, "wget").apply { writeText("x"); setExecutable(true) }
        bin.setLastModified(bin.lastModified() + CHANGE_STEP_MILLIS)
        assertEquals(listOf("/usr/local/bin/wget"), search.matching("wget"))
    }

    private companion object {
        const val CHANGE_STEP_MILLIS = 1_000L
    }

    @Test
    fun aSnapCommandIsTheSnapAndNotItsRunner() = withRoot { root, host ->
        File(root, "/usr/bin/snap").apply { parentFile.mkdirs(); writeText("x"); setExecutable(true) }
        File(root, "/snap/bin").mkdirs()
        File(root, "/snap/brave").mkdirs()
        listOf("brave", "alias").forEach { Files.createSymbolicLink(File(root, "/snap/bin/$it").toPath(), File("/usr/bin/snap").toPath()) }
        File(root, "/usr/bin/brave").apply { writeText("#!/bin/sh\nexec /snap/bin/brave \"\$@\"\n"); setExecutable(true) }
        val search = ProgramSearch(host)

        assertEquals(listOf("/snap/bin/brave"), search.matching("/snap/bin/brave"))
        assertEquals(listOf("/snap/bin/brave"), search.matching("/usr/bin/brave"))
        assertEquals(emptyList<String>(), search.matching("/snap/bin/alias"))
        assertEquals("snap.brave", ProgramIds.Paths.stableId("/snap/bin/brave"))
        assertEquals("snap.brave", ProgramIds.Paths.stableId("/var/lib/snapd/snap/brave/512/opt/brave"))
    }
}
