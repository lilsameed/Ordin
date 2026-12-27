package com.example

import com.example.storage.AppUpdateRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppUpdateRepositoryTest {

    @Test
    fun parseVersionCodeFromTag_extractsNumericCodeAfterV() {
        assertEquals(105, AppUpdateRepository.parseVersionCodeFromTag("v105"))
        assertEquals(200, AppUpdateRepository.parseVersionCodeFromTag("V200"))
        assertEquals(3, AppUpdateRepository.parseVersionCodeFromTag("  v3  "))
        assertNull(AppUpdateRepository.parseVersionCodeFromTag("v0"))
        assertNull(AppUpdateRepository.parseVersionCodeFromTag("v1.0.5"))
        assertNull(AppUpdateRepository.parseVersionCodeFromTag("105"))
        assertNull(AppUpdateRepository.parseVersionCodeFromTag(""))
        assertNull(AppUpdateRepository.parseVersionCodeFromTag(null))
    }

    @Test
    fun parseGithubReleaseJson_picksApkAssetAndReleaseNotes() {
        val sampleJson = """
            {
              "tag_name": "v105",
              "draft": false,
              "prerelease": false,
              "body": "Fixed timetable sync and improved widget speed.",
              "assets": [
                {
                  "name": "checksums.txt",
                  "content_type": "text/plain",
                  "browser_download_url": "https://github.com/lilsameed/Ordin/releases/download/v105/checksums.txt"
                },
                {
                  "name": "Ordin-v105.apk",
                  "content_type": "application/vnd.android.package-archive",
                  "browser_download_url": "https://github.com/lilsameed/Ordin/releases/download/v105/Ordin-v105.apk"
                }
              ]
            }
        """.trimIndent()

        val parsed = AppUpdateRepository.parseGithubReleaseJson(sampleJson)
        assertNotNull(parsed)
        assertEquals(105, parsed!!.latestVersionCode)
        assertEquals("v105", parsed.tagName)
        assertEquals(
            "https://github.com/lilsameed/Ordin/releases/download/v105/Ordin-v105.apk",
            parsed.apkUrl
        )
        assertEquals("Fixed timetable sync and improved widget speed.", parsed.notes)
    }

    @Test
    fun parseGithubReleaseJson_ignoresDraftsAndNonGithubUrls() {
        val draftJson = """
            {
              "tag_name": "v106",
              "draft": true,
              "body": "Draft release",
              "assets": [
                {
                  "name": "Ordin.apk",
                  "browser_download_url": "https://github.com/lilsameed/Ordin/releases/download/v106/Ordin.apk"
                }
              ]
            }
        """.trimIndent()
        assertNull(AppUpdateRepository.parseGithubReleaseJson(draftJson))

        val untrustedUrlJson = """
            {
              "tag_name": "v107",
              "draft": false,
              "body": "Spoofed host",
              "assets": [
                {
                  "name": "Ordin.apk",
                  "browser_download_url": "https://evil.example.com/Ordin.apk"
                }
              ]
            }
        """.trimIndent()
        assertNull(AppUpdateRepository.parseGithubReleaseJson(untrustedUrlJson))
    }

    @Test
    fun validateGithubDownloadUrl_enforcesHttpsAndGithubHosts() {
        assertNotNull(
            AppUpdateRepository.validateGithubDownloadUrl(
                "https://github.com/lilsameed/Ordin/releases/download/v105/Ordin.apk"
            )
        )
        assertNotNull(
            AppUpdateRepository.validateGithubDownloadUrl(
                "https://objects.githubusercontent.com/github-production-release-asset/123/Ordin.apk"
            )
        )
        assertNull(
            AppUpdateRepository.validateGithubDownloadUrl(
                "http://github.com/lilsameed/Ordin/releases/download/v105/Ordin.apk"
            )
        )
        assertNull(
            AppUpdateRepository.validateGithubDownloadUrl("javascript:alert(1)")
        )
        assertNull(
            AppUpdateRepository.validateGithubDownloadUrl("https://evil.com/Ordin.apk")
        )
    }
}
