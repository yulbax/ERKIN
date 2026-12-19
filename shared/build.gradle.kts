import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

object BuiltInCatalogSource {
    private const val CHUNK = 8_000

    fun generate(json: String): String = buildString {
        appendLine("package io.github.yulbax.erkin.catalog")
        appendLine()
        appendLine("internal val BUILT_IN_CATALOG: String")
        appendLine("    get() = arrayOf(")
        appendLine(chunks(json).joinToString(",\n") { "        " + literal(it) })
        appendLine("    ).joinToString(\"\")")
    }

    private fun chunks(text: String): List<String> {
        val parts = mutableListOf<String>()
        var start = 0
        while (start < text.length) {
            var end = minOf(start + CHUNK, text.length)
            if (end < text.length && text[end - 1].isHighSurrogate()) end--
            parts += text.substring(start, end)
            start = end
        }
        return parts.ifEmpty { listOf("") }
    }

    private fun literal(value: String): String = buildString {
        append('"')
        value.forEach { char ->
            when (char) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '$' -> append("\\$")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                else -> append(char)
            }
        }
        append('"')
    }
}

val generateBuiltInCatalog = tasks.register("generateBuiltInCatalog") {
    val source = rootProject.layout.projectDirectory.file("catalog/catalog.json")
    val outputDir = layout.buildDirectory.dir("generated/builtInCatalog")
    inputs.file(source).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.dir(outputDir)
    doLast {
        outputDir.get().file("io/github/yulbax/erkin/catalog/BuiltInCatalog.kt").asFile.apply {
            parentFile.mkdirs()
            writeText(BuiltInCatalogSource.generate(source.asFile.readText()))
        }
    }
}

kotlin {
    android {
        namespace = "io.github.yulbax.erkin.shared"
        compileSdk = 37
        minSdk = 29
        compilerOptions { jvmTarget.set(JvmTarget.JVM_11) }
    }
    jvm("desktop") {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_11) }
    }
    linuxX64()
    compilerOptions {
        allWarningsAsErrors.set(true)
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    applyDefaultHierarchyTemplate {
        common {
            group("jvmCommon") {
                withCompilations { it.platformType == KotlinPlatformType.jvm || it.platformType == KotlinPlatformType.androidJvm }
            }
        }
    }

    sourceSets {
        commonMain {
            kotlin.srcDir(generateBuiltInCatalog)
        }
        commonMain.dependencies {
            api(libs.kotlinx.coroutines.core)
            api(libs.androidx.room.runtime)
            implementation(libs.androidx.sqlite.bundled)
            api(libs.kotlinx.io.core)
            implementation(libs.kotlinx.datetime)
            implementation(libs.cidre)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.snakeyaml.engine.kmp)
            implementation(libs.sublime.fuzzy)
            implementation(libs.kotlincrypto.hash.sha2)
            implementation(libs.kotlincrypto.random)
            api(libs.ktor.client.core)
            implementation(libs.ktor.network)
            implementation(libs.atomicfu)
        }
        getByName("jvmCommonMain").dependencies {
            implementation(libs.ktor.client.android)
            implementation(libs.zxing.core)
        }
        linuxMain.dependencies {
            implementation(libs.ktor.client.curl)
        }
        linuxTest.dependencies {
            implementation(kotlin("test"))
        }
        getByName("desktopTest").dependencies {
            implementation(libs.junit)
        }
    }
}

dependencies {
    add("kspAndroid", libs.androidx.room.compiler)
    add("kspDesktop", libs.androidx.room.compiler)
    add("kspLinuxX64", libs.androidx.room.compiler)
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}
