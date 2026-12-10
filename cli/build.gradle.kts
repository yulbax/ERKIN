plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    linuxX64 {
        compilations.getByName("main").cinterops.create("erkincore") {
            definitionFile.set(project.file("src/nativeInterop/cinterop/erkincore.def"))
            includeDirs(project.file("libs/linux-x64"))
            extraOpts("-libraryPath", project.file("libs/linux-x64").absolutePath)
        }
        binaries.executable("erkin") {
            entryPoint = "io.github.yulbax.erkin.cli.main"
        }
    }
    compilerOptions {
        allWarningsAsErrors.set(true)
    }
    sourceSets {
        linuxMain.dependencies {
            implementation(project(":shared"))
            implementation(libs.kmp.process)
            implementation(libs.kotlincrypto.hash.sha2)
            implementation(libs.atomicfu)
        }
    }
}
