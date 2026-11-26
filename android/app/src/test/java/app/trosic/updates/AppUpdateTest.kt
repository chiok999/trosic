package app.trosic.updates

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateTest {

    private val releaseJson = """
        {
          "tag_name": "v1.5.0",
          "html_url": "https://github.com/chiok999/trosic/releases/tag/v1.5.0",
          "body": "Bug fixes and native updates.",
          "assets": [
            {
              "name": "app-arm64-v8a-release.apk",
              "browser_download_url": "https://github.com/chiok999/trosic/releases/download/v1.5.0/app-arm64-v8a-release.apk"
            },
            {
              "name": "app-release.apk",
              "browser_download_url": "https://github.com/chiok999/trosic/releases/download/v1.5.0/app-release.apk"
            },
            {
              "name": "release-notes.txt",
              "browser_download_url": "https://github.com/chiok999/trosic/releases/download/v1.5.0/release-notes.txt"
            }
          ]
        }
    """.trimIndent()

    @Test
    fun `parses the release tag notes page and only supported APKs`() {
        val release = parseGitHubRelease(releaseJson)

        assertNotNull(release)
        assertEquals("v1.5.0", release!!.tag)
        assertEquals("Bug fixes and native updates.", release.notes)
        assertEquals(2, release.apks.size)
        assertTrue(release.apks.all { it.name.endsWith(".apk") })
    }

    @Test
    fun `a universal release APK is preferred over a device specific asset`() {
        val release = parseGitHubRelease(releaseJson)!!

        assertEquals("app-release.apk", release.apkFor(listOf("arm64-v8a"))?.name)
    }

    @Test
    fun `older releases select the first APK matching a supported device ABI`() {
        val release = parseGitHubRelease(releaseJson)!!
        val oldRelease = release.copy(apks = release.apks.filter { it.name != "app-release.apk" })

        assertEquals("app-arm64-v8a-release.apk", oldRelease.apkFor(listOf("arm64-v8a"))?.name)
        assertNull(oldRelease.apkFor(listOf("mips")))
    }

    @Test
    fun `release metadata from another host or repository is rejected`() {
        val wrongPage = releaseJson.replace(
            "https://github.com/chiok999/trosic/releases/tag/v1.5.0",
            "https://example.com/chiok999/trosic/releases/tag/v1.5.0",
        )
        val wrongAsset = releaseJson.replace(
            "https://github.com/chiok999/trosic/releases/download/v1.5.0/app-release.apk",
            "https://example.com/chiok999/trosic/releases/download/v1.5.0/app-release.apk",
        )

        assertNull(parseGitHubRelease(wrongPage))
        assertEquals(1, parseGitHubRelease(wrongAsset)?.apks?.size)
    }

    @Test
    fun `release URLs reject credentials and nonstandard ports`() {
        assertFalse(
            isReleaseDownloadUrl(
                "https://user@github.com/chiok999/trosic/releases/download/v1.5.0/app-release.apk",
            ),
        )
        assertFalse(
            isReleaseDownloadUrl(
                "https://github.com:8443/chiok999/trosic/releases/download/v1.5.0/app-release.apk",
            ),
        )
        assertFalse(
            isReleasePageUrl("https://github.com:8443/chiok999/trosic/releases/tag/v1.5.0"),
        )
    }

    @Test
    fun `a tag with no semantic version is not treated as an update`() {
        assertNull(AppVersion.parse("nightly"))
        assertNull(AppVersion.parse("1.5"))
        assertNull(AppVersion.parse("1.5.0-"))
    }

    @Test
    fun `stable versions compare by major minor and patch`() {
        assertTrue(AppVersion.parse("1.5.0")!! > AppVersion.parse("1.4.99")!!)
        assertTrue(AppVersion.parse("2.0.0")!! > AppVersion.parse("1.99.99")!!)
        assertFalse(AppVersion.parse("1.4.6")!! > AppVersion.parse("1.4.6")!!)
        assertFalse(hasNewerRelease(parseGitHubRelease(releaseJson)!!, "1.5.0"))
        assertTrue(hasNewerRelease(parseGitHubRelease(releaseJson)!!, "1.4.6"))
    }

    @Test
    fun `a stable release sorts after the same prerelease`() {
        assertTrue(AppVersion.parse("1.5.0")!! > AppVersion.parse("1.5.0-rc.2")!!)
        assertTrue(AppVersion.parse("1.5.0-rc.2")!! > AppVersion.parse("1.5.0-rc.1")!!)
        assertFalse(AppVersion.parse("1.5.0-rc.1")!! > AppVersion.parse("1.5.0")!!)
    }

    @Test
    fun `a prerelease build is offered its own stable promotion, and not itself`() {
        // The reason v1.9.0-test.1 can be put on a phone safely.
        //
        // Two separate properties, and it is easy to break the first while "cleaning up" the
        // second. An installed prerelease must be offered the stable release of the same number
        // when it ships - so versionName must NOT have its prerelease suffix stripped before
        // comparison, because "1.9.0-test.1" stripped to "1.9.0" would compare equal to the stable
        // and never be updated.
        val testBuild = "1.9.0-test.1"
        val stable = AppVersion.parse("1.9.0")!!
        assertTrue("the promotion must reach a test build", stable > AppVersion.parse(testBuild)!!)
        assertFalse("and the test build must not look stale to itself", stable > AppVersion.parse("1.9.0")!!)

        // Also: it is newer than the release it was built on, which is what lets an existing 1.8.2
        // install move onto it by download. Android refuses a lower versionCode over a higher one.
        assertTrue(AppVersion.parse(testBuild)!! > AppVersion.parse("1.8.2")!!)
    }

    @Test
    fun `malformed installed version safely reports no available update`() {
        val release = parseGitHubRelease(releaseJson)!!
        assertFalse(hasNewerRelease(release, "dev-build"))
    }

    @Test
    fun `automatic release checks are due once a day and tolerate a clock change`() {
        val day = UPDATE_CHECK_INTERVAL_MS
        assertTrue(updateCheckIsDue(nowMillis = 1_000_000L, lastCheckMillis = 0L))
        assertFalse(updateCheckIsDue(nowMillis = 1_000L + day - 1L, lastCheckMillis = 1_000L))
        assertTrue(updateCheckIsDue(nowMillis = 1_000L + day, lastCheckMillis = 1_000L))
        assertTrue(updateCheckIsDue(nowMillis = 1L, lastCheckMillis = day))
    }

    @Test
    fun `installer only offers a strictly higher Android version code`() {
        assertTrue(hasHigherAndroidVersionCode(installed = 16L, candidate = 17L))
        assertFalse(hasHigherAndroidVersionCode(installed = 16L, candidate = 16L))
        assertFalse(hasHigherAndroidVersionCode(installed = 17L, candidate = 16L))
    }
}
