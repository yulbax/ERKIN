import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

val appResources = rootProject.layout.projectDirectory.dir("ui/src/commonMain/composeResources")
val generatedTextDir = layout.buildDirectory.dir("generated/cliText")

class CliTextTable(val strings: Map<String, String>, val plurals: Map<String, Map<String, String>>)

object KotlinLiteral {
    fun of(value: String): String = buildString {
        append('"')
        value.forEach { char ->
            when (char) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '$' -> append("\\$")
                '\n' -> append("\\n")
                else -> append(char)
            }
        }
        append('"')
    }
}

object CliTextGenerator {
    fun generate(sources: List<File>): String {
        val quantities = listOf("zero", "one", "two", "few", "many", "other")
        fun unescaped(raw: String): String {
            val text = raw.trim().removeSurrounding("\"")
            return buildString {
                var index = 0
                while (index < text.length) {
                    val char = text[index]
                    if (char == '\\' && index + 1 < text.length) {
                        when (val next = text[index + 1]) {
                            'n' -> append('\n')
                            't' -> append('\t')
                            else -> append(next)
                        }
                        index += 2
                    } else {
                        append(char)
                        index++
                    }
                }
            }
        }
        fun identifier(name: String) = "`$name`"
        fun read(file: File): CliTextTable {
            val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            val root = document.documentElement
            val strings = LinkedHashMap<String, String>()
            val plurals = LinkedHashMap<String, Map<String, String>>()
            for (index in 0 until root.childNodes.length) {
                val node = root.childNodes.item(index) as? Element ?: continue
                val name = node.getAttribute("name")
                when (node.tagName) {
                    "string" -> strings[name] = unescaped(node.textContent)
                    "plurals" -> {
                        val items = node.getElementsByTagName("item")
                        plurals[name] = (0 until items.length).associate { item ->
                            val element = items.item(item) as Element
                            element.getAttribute("quantity") to unescaped(element.textContent)
                        }
                    }
                }
            }
            return CliTextTable(strings, plurals)
        }
        fun tablesOf(resources: File): Map<String, CliTextTable> =
            mapOf("en" to read(File(resources, "values/strings.xml"))) + resources.listFiles().orEmpty()
                .filter { it.isDirectory && it.name.startsWith("values-") && File(it, "strings.xml").isFile }
                .sortedBy { it.name }
                .associate { it.name.removePrefix("values-") to read(File(it, "strings.xml")) }
        fun merged(first: CliTextTable?, second: CliTextTable?): CliTextTable {
            val left = first ?: CliTextTable(emptyMap(), emptyMap())
            val right = second ?: CliTextTable(emptyMap(), emptyMap())
            val clashes = left.strings.keys.intersect(right.strings.keys) + left.plurals.keys.intersect(right.plurals.keys)
            require(clashes.isEmpty()) { "duplicate text keys: $clashes" }
            return CliTextTable(left.strings + right.strings, left.plurals + right.plurals)
        }
        val tables = sources.map(::tablesOf).reduce { acc, next -> (acc.keys + next.keys).associateWith { merged(acc[it], next[it]) } }
        val defaults = tables.getValue("en")
        val stringKeys = defaults.strings.keys.toList()
        val pluralKeys = defaults.plurals.keys.toList()
        val code = buildString {
            appendLine("package io.github.yulbax.erkin.cli.text")
            appendLine()
            appendLine("enum class Text {")
            appendLine(stringKeys.joinToString(",\n") { "    ${identifier(it)}" } + ";")
            appendLine("}")
            appendLine()
            appendLine("enum class Plural {")
            appendLine(pluralKeys.joinToString(",\n") { "    ${identifier(it)}" } + ";")
            appendLine("}")
            appendLine()
            appendLine("internal object TextTables {")
            appendLine("    val languages: List<String> = listOf(${tables.keys.joinToString { KotlinLiteral.of(it) }})")
            appendLine()
            appendLine("    fun strings(language: String): Array<String?>? = when (language) {")
            tables.keys.forEach { appendLine("        ${KotlinLiteral.of(it)} -> strings_${it}()") }
            appendLine("        else -> null")
            appendLine("    }")
            appendLine()
            appendLine("    fun plurals(language: String): Array<Array<String?>?>? = when (language) {")
            tables.keys.forEach { appendLine("        ${KotlinLiteral.of(it)} -> plurals_${it}()") }
            appendLine("        else -> null")
            appendLine("    }")
            tables.forEach { (language, table) ->
                appendLine()
                appendLine("    private fun strings_${language}(): Array<String?> = arrayOf(")
                appendLine(stringKeys.joinToString(",\n") { key -> "        " + (table.strings[key]?.let(KotlinLiteral::of) ?: "null") })
                appendLine("    )")
                appendLine()
                appendLine("    private fun plurals_${language}(): Array<Array<String?>?> = arrayOf(")
                appendLine(pluralKeys.joinToString(",\n") { key ->
                    val forms = table.plurals[key]
                    if (forms == null) "        null" else "        arrayOf(" + quantities.joinToString { forms[it]?.let(KotlinLiteral::of) ?: "null" } + ")"
                })
                appendLine("    )")
            }
            appendLine("}")
        }
        return code
    }
}

val cliStrings = layout.projectDirectory.dir("src/linuxMain/strings")

val generateCliText = tasks.register("generateCliText") {
    val sources = listOf(appResources, cliStrings)
    val outputDir = generatedTextDir
    sources.forEach { source ->
        inputs.files(fileTree(source) { include("values*/strings.xml") }).withPathSensitivity(PathSensitivity.RELATIVE)
    }
    outputs.dir(outputDir)
    doLast {
        outputDir.get().file("io/github/yulbax/erkin/cli/text/Text.kt").asFile.apply {
            parentFile.mkdirs()
            writeText(CliTextGenerator.generate(sources.map { it.asFile }))
        }
    }
}

val generatedBuildDir = layout.buildDirectory.dir("generated/cliBuild")

val generateCliBuild = tasks.register("generateCliBuild") {
    val version = providers.gradleProperty("erkin.cliVersionName")
    val byeDpiVersion = providers.gradleProperty("erkin.byeDpiCommit").map { it.take(7) }
    val outputDir = generatedBuildDir
    inputs.property("version", version)
    inputs.property("byeDpiVersion", byeDpiVersion)
    outputs.dir(outputDir)
    doLast {
        outputDir.get().file("io/github/yulbax/erkin/cli/CliBuild.kt").asFile.apply {
            parentFile.mkdirs()
            writeText(
                "package io.github.yulbax.erkin.cli\n\n" +
                    "internal object CliBuild {\n" +
                    "    const val VERSION = ${KotlinLiteral.of(version.get())}\n" +
                    "    const val BYEDPI_VERSION = ${KotlinLiteral.of(byeDpiVersion.get())}\n" +
                    "}\n"
            )
        }
    }
}

kotlin {
    linuxX64 {
        compilations.getByName("main").cinterops.create("erkincore") {
            definitionFile.set(project.file("src/nativeInterop/cinterop/erkincore.def"))
            includeDirs(project.file("libs/linux-x64"))
            extraOpts("-libraryPath", project.file("libs/linux-x64").absolutePath)
        }
        compilations.getByName("main").cinterops.create("opentui") {
            definitionFile.set(project.file("src/nativeInterop/cinterop/opentui.def"))
            includeDirs(project.file("libs/linux-x64"))
            extraOpts("-libraryPath", project.file("libs/linux-x64").absolutePath)
        }
        binaries.executable("erkin") {
            entryPoint = "io.github.yulbax.erkin.cli.main"
            linkerOpts("--as-needed")
        }
    }
    compilerOptions {
        freeCompilerArgs.add("-Xbinary=pagedAllocator=false")
        allWarningsAsErrors.set(true)
    }
    sourceSets {
        linuxMain {
            kotlin.srcDir(generateCliText)
            kotlin.srcDir(generateCliBuild)
            dependencies {
                implementation(project(":presentation"))
                implementation(libs.kmp.process)
                implementation(libs.atomicfu)
                implementation(libs.kotlinx.datetime)
            }
        }
    }
}
