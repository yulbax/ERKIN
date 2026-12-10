package io.github.yulbax.erkin.desktop

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Test

class PathProgramsTest {

    private fun withHost(block: (HostSystem) -> Unit) {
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
    fun namesStartingWithTheQueryComeFirstAndOnlyExecutablesMatch() = withHost { host ->
        assertEquals(listOf("/usr/bin/curl", "/usr/bin/curlie", "/usr/local/bin/xcurl"), PathPrograms.matching("CURL", host))
    }

    @Test
    fun aLinkIsListedAsTheProgramItRuns() = withHost { host ->
        assertEquals(listOf("/usr/bin/python3.14"), PathPrograms.matching("python", host))
    }

    @Test
    fun aTypedPathIsAcceptedOnlyWhenItIsAProgram() = withHost { host ->
        assertEquals(listOf("/usr/bin/python3.14"), PathPrograms.matching("/bin/python", host))
        assertEquals(listOf("/home/u/tools/fetch"), PathPrograms.matching(" ~/tools/fetch ", host))
        assertEquals(emptyList<String>(), PathPrograms.matching("/usr/bin/curl-config.txt", host))
        assertEquals(emptyList<String>(), PathPrograms.matching("/usr/bin/missing", host))
    }

    @Test
    fun aBlankQueryFindsNothing() = withHost { host ->
        assertEquals(emptyList<String>(), PathPrograms.matching("  ", host))
    }
}
