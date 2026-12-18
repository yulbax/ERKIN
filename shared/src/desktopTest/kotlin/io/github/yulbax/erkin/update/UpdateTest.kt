package io.github.yulbax.erkin.update

import io.github.yulbax.erkin.util.VersionInfo
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateTest {
    @Test
    fun versionsCompareNumerically() {
        assertTrue(AppVersion.parse("v1.0.10")!! > AppVersion.parse("1.0.9")!!)
        assertTrue(AppVersion.parse("1.1")!! > AppVersion.parse("1.0.5")!!)
        assertEquals(0, AppVersion.parse("1.0")!!.compareTo(AppVersion.parse("1.0.0")!!))
        assertNull(AppVersion.parse("1.0.0-beta"))
    }

    @Test
    fun parsesLatestReleaseAndPicksAsset() {
        val release = GitHubReleases.parse(
            """
            [{"tag_name":"v1.0.1","html_url":"https://github.com/yulbax/ERKIN/releases/tag/v1.0.1","draft":false,"prerelease":false,
             "body":"## ERKIN 1.0.1\r\n- Fixes\r\n",
             "assets":[
               {"name":"ERKIN-1.0.1-android-arm64-v8a.apk","browser_download_url":"https://example.com/a.apk","size":42,"digest":"sha256:abc"},
               {"name":"ERKIN-1.0.1-windows-x86_64.msi","browser_download_url":"https://example.com/w.msi","size":7,
                "label":"ERKIN-1.0.1-windows-x86_64.msi (1cdb23f)"}
             ]}]
            """.trimIndent(),
            ReleaseTrack.APPS
        ).single()
        assertEquals("1.0.1", release.version.toString())
        assertEquals("## ERKIN 1.0.1\r\n- Fixes", release.notes)
        assertEquals("abc", release.asset("android-arm64-v8a.apk")!!.sha256)
        assertNull(release.asset("windows-x86_64.msi")!!.sha256)
        assertNull(release.asset("android-arm64-v8a.apk")!!.build)
        assertEquals("1cdb23f", release.asset("windows-x86_64.msi")!!.build)
        assertNull(release.asset("android-x86_64.apk"))
    }

    @Test
    fun eachTrackTakesOnlyItsOwnTags() {
        val body = """[{"tag_name":"v4.1.0","html_url":"a"},{"tag_name":"cli-v1.0.1","html_url":"b"},{"tag_name":"4.0.0","html_url":"c"}]"""
        assertEquals(listOf("4.1.0"), GitHubReleases.parse(body, ReleaseTrack.APPS).map { it.version.toString() })
        assertEquals(listOf("1.0.1"), GitHubReleases.parse(body, ReleaseTrack.TERMINAL).map { it.version.toString() })
    }

    @Test
    fun ignoresPrereleases() {
        assertTrue(GitHubReleases.parse("""[{"tag_name":"v2.0.0","html_url":"x","prerelease":true}]""", ReleaseTrack.APPS).isEmpty())
    }

    @Test
    fun reportsOnlyNewerReleases() = runBlocking {
        fun checker(installed: String) = UpdateChecker(FixedVersion(installed), Platform) {
            listOf(release("1.0.1"))
        }
        assertEquals("1.0.1", checker("1.0.0").check()?.version.toString())
        assertNull(checker("1.0.1").check())
        assertNull(checker("1.1.0").check())
    }

    @Test
    fun reportsRebuildsOfTheInstalledVersionForThisPlatformOnly() = runBlocking {
        val release = AppRelease(
            AppVersion.parse("1.0.1")!!,
            "page",
            listOf(
                ReleaseAsset("ERKIN-1.0.1-$SUFFIX", "a", 1, null, build = "bbbbbbb"),
                ReleaseAsset("ERKIN-1.0.1-windows-x86_64.msi", "w", 1, null, build = "aaaaaaa")
            )
        )
        fun checker(installed: String, build: String?) = UpdateChecker(FixedVersion(installed, build), Platform) { listOf(release) }
        val outdated = checker("1.0.1", "a".repeat(40))
        assertEquals("1.0.1 (bbbbbbb)", outdated.check()?.let(outdated::label))
        assertNull(checker("1.0.1", "b".repeat(40)).check())
        assertNull(checker("1.0.1", null).check())
        assertNull(checker("1.0.2", "a".repeat(40)).check())
        val unlabelled = AppRelease(release.version, "page", listOf(ReleaseAsset("ERKIN-1.0.1-$SUFFIX", "a", 1, null)))
        assertNull(UpdateChecker(FixedVersion("1.0.1", "a".repeat(40)), Platform) { listOf(unlabelled) }.check())
    }

    @Test
    fun collectsTheNotesOfEveryReleaseAfterTheInstalledOne() = runBlocking {
        val releases = listOf(release("1.0.2", "two"), release("1.1.0", "three"), release("1.0.1", "one"), release("1.0.0", "zero"))
        val update = UpdateChecker(FixedVersion("1.0.0"), Platform) { releases }.check()!!
        assertEquals("1.1.0", update.version.toString())
        assertEquals("## 1.1.0\n\nthree\n\n## 1.0.2\n\ntwo\n\n## 1.0.1\n\none", update.notes)
        assertEquals("three", UpdateChecker(FixedVersion("1.0.2"), Platform) { releases }.check()!!.notes)
    }

    @Test
    fun skipsReleasesWithoutAFileForThisPlatform() = runBlocking {
        val windowsOnly = AppRelease(AppVersion.parse("1.0.2")!!, "page", listOf(ReleaseAsset("ERKIN-1.0.2-windows-x86_64.msi", "w", 1, null)), "windows")
        val releases = listOf(windowsOnly, release("1.0.1", "one"))
        val update = UpdateChecker(FixedVersion("1.0.0"), Platform) { releases }.check()!!
        assertEquals("1.0.1", update.version.toString())
        assertEquals("one", update.notes)
        assertNull(UpdateChecker(FixedVersion("1.0.1"), Platform) { releases }.check())
        assertEquals("1.0.2", UpdateChecker(FixedVersion("1.0.1"), Unknown) { releases }.check()?.version.toString())
    }

    private fun release(version: String, notes: String = "") =
        AppRelease(AppVersion.parse(version)!!, "page", listOf(ReleaseAsset("ERKIN-$version-$SUFFIX", "a", 1, null)), notes)

    private object Unknown : UpdatePlatform {
        override val assetSuffix: String? = null
        override val downloadDir: File = File("build/update-test")
        override fun install(file: File) = Unit
    }

    private object Platform : UpdatePlatform {
        override val assetSuffix: String = SUFFIX
        override val downloadDir: File = File("build/update-test")
        override fun install(file: File) = Unit
    }

    private class FixedVersion(override val appVersion: String, override val build: String? = null) : VersionInfo {
        override val byeDpiVersion: String = ""

        override suspend fun coreVersion(): String? = null
    }

    private companion object {
        const val SUFFIX = "android-arm64-v8a.apk"
    }
}
