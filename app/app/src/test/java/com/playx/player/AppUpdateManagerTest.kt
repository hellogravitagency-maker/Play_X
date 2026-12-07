package com.playx.player

import com.playx.player.update.AppUpdateManager
import com.playx.player.update.NetworkSecurity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.UnknownHostException

class AppUpdateManagerTest {

    @Test
    fun `isTrustedUpdateUrl enforces https and host allowlist`() {
        assertTrue(NetworkSecurity.isTrustedUpdateUrl("https://cdn.jsdelivr.net/gh/hellogravitagency-maker/Play_X@main/version.json"))
        assertTrue(NetworkSecurity.isTrustedUpdateUrl("https://raw.githubusercontent.com/hellogravitagency-maker/Play_X/main/version.json"))
        assertTrue(NetworkSecurity.isTrustedUpdateUrl("https://github.com/hellogravitagency-maker/Play_X/releases/download/v1.0.5/GX-Player.apk"))

        assertFalse(NetworkSecurity.isTrustedUpdateUrl("http://github.com/hellogravitagency-maker/Play_X/releases/download/v1.0.5/GX-Player.apk"))
        assertFalse(NetworkSecurity.isTrustedUpdateUrl("https://evil.example.com/GX-Player.apk"))
        assertFalse(NetworkSecurity.isTrustedUpdateUrl("https://objects.githubusercontent.com/release.apk").not())
        assertFalse(NetworkSecurity.isTrustedUpdateUrl("https://release-assets.s3.amazonaws.com/asset", allowCdnRedirects = false))
        assertTrue(NetworkSecurity.isTrustedUpdateUrl("https://release-assets.s3.amazonaws.com/asset", allowCdnRedirects = true))
        assertFalse(NetworkSecurity.isTrustedUpdateUrl("file:///sdcard/GX-Player.apk"))
        assertFalse(NetworkSecurity.isTrustedUpdateUrl(""))
    }

    @Test
    fun `isOwnReleaseAsset requires exact repo prefix and rejects traversal`() {
        assertTrue(
            AppUpdateManager.isOwnReleaseAsset(
                "https://github.com/hellogravitagency-maker/Play_X/releases/download/v1.0.5/GX-Player.apk"
            )
        )
        assertFalse(
            AppUpdateManager.isOwnReleaseAsset(
                "https://github.com/other-user/Play_X/releases/download/v1.0.5/GX-Player.apk"
            )
        )
        assertFalse(
            AppUpdateManager.isOwnReleaseAsset(
                "https://github.com/hellogravitagency-maker/Play_X/releases/download/../other/GX-Player.apk"
            )
        )
        assertFalse(
            AppUpdateManager.isOwnReleaseAsset(
                "http://github.com/hellogravitagency-maker/Play_X/releases/download/v1.0.5/GX-Player.apk"
            )
        )
    }

    @Test
    fun `isNewerVersion compares semver and prereleases`() {
        assertTrue(AppUpdateManager.isNewerVersion("1.0.5", "1.0.4"))
        assertTrue(AppUpdateManager.isNewerVersion("v1.1.0", "1.0.9"))
        assertTrue(AppUpdateManager.isNewerVersion("2.0.0", "1.9.9"))
        assertTrue(AppUpdateManager.isNewerVersion("1.0.5", "1.0.5-rc1"))
        assertFalse(AppUpdateManager.isNewerVersion("1.0.4", "1.0.4"))
        assertFalse(AppUpdateManager.isNewerVersion("1.0.3", "1.0.4"))
        assertFalse(AppUpdateManager.isNewerVersion("1.0.5-beta1", "1.0.5"))
    }

    @Test
    fun `parseVersionJson handles versionCode upgrades, downgrades, and untrusted assets`() {
        val validJson = """
            {
              "versionCode": 7,
              "versionName": "1.0.6",
              "releaseTitle": "GX Player v1.0.6",
              "releaseNotes": "Cleaner OTA flow",
              "downloadUrl": "https://github.com/hellogravitagency-maker/Play_X/releases/download/v1.0.6/GX-Player.apk",
              "apkSize": 95942136,
              "sha256": "ABCDEF0123",
              "mandatory": true,
              "publishedAt": "2026-12-08T02:00:00Z"
            }
        """.trimIndent()

        val upgrade = AppUpdateManager.parseVersionJson(validJson, currentVersion = "1.0.5", currentCode = 6L).update
        assertNotNull(upgrade)
        assertEquals(7L, upgrade!!.versionCode)
        assertEquals("1.0.6", upgrade.versionName)
        assertEquals("abcdef0123", upgrade.sha256)
        assertTrue(upgrade.isMandatory)

        // Same version returns null
        assertNull(AppUpdateManager.parseVersionJson(validJson, currentVersion = "1.0.6", currentCode = 7L).update)

        // Higher installed versionCode must not accept an older build even if versionName looks higher
        val mismatchedDowngradeJson = validJson.replace("\"versionCode\": 7", "\"versionCode\": 6")
        assertNull(AppUpdateManager.parseVersionJson(mismatchedDowngradeJson, currentVersion = "1.0.5", currentCode = 8L).update)

        // Untrusted URL is rejected
        val untrustedJson = validJson.replace(
            "https://github.com/hellogravitagency-maker/Play_X/releases/download/v1.0.6/GX-Player.apk",
            "https://evil.example.com/GX-Player.apk"
        )
        assertNull(AppUpdateManager.parseVersionJson(untrustedJson, currentVersion = "1.0.5", currentCode = 6L).update)

        // Upgrade from 1.0.6 (Build 7) to 1.0.7 (Build 8) is accepted
        val nextReleaseJson = validJson
            .replace("\"versionCode\": 7", "\"versionCode\": 8")
            .replace("1.0.6", "1.0.7")
        val nextUpgrade = AppUpdateManager.parseVersionJson(nextReleaseJson, currentVersion = "1.0.6", currentCode = 7L).update
        assertNotNull(nextUpgrade)
        assertEquals(8L, nextUpgrade!!.versionCode)
        assertEquals("1.0.7", nextUpgrade.versionName)
    }

    @Test
    fun `parseGitHubReleaseJson prefers GX-Player apk asset and guards build downgrades`() {
        val releaseJson = """
            {
              "tag_name": "v1.0.6",
              "name": "GX Player v1.0.6 (Build 7)",
              "body": "UI and OTA updates",
              "published_at": "2026-12-08T02:00:00Z",
              "assets": [
                {
                  "name": "other-debug.apk",
                  "size": 1234567,
                  "browser_download_url": "https://github.com/hellogravitagency-maker/Play_X/releases/download/v1.0.6/other-debug.apk"
                },
                {
                  "name": "GX-Player.apk",
                  "size": 95942136,
                  "browser_download_url": "https://github.com/hellogravitagency-maker/Play_X/releases/download/v1.0.6/GX-Player.apk"
                }
              ]
            }
        """.trimIndent()

        val parsed = AppUpdateManager.parseGitHubReleaseJson(releaseJson, cleanCurrent = "1.0.5", currentCode = 6L)
        assertNotNull(parsed)
        assertEquals(7L, parsed!!.versionCode)
        assertEquals("1.0.6", parsed.versionName)
        assertTrue(parsed.downloadUrl.endsWith("/GX-Player.apk"))
        assertEquals(95942136L, parsed.apkSize)

        // Build downgrade rejected
        assertNull(AppUpdateManager.parseGitHubReleaseJson(releaseJson, cleanCurrent = "1.0.5", currentCode = 9L))
    }

    @Test
    fun `formatByteCount and describeCheckError return clean user strings`() {
        assertEquals("", AppUpdateManager.formatByteCount(0L))
        assertEquals("91.5 MB", AppUpdateManager.formatByteCount(95_942_136L))
        assertEquals("No internet connection.", AppUpdateManager.describeCheckError(UnknownHostException("github.com")))
    }

    @Test
    fun `readBoundedText and sha256Hex enforce limits and hash accurately`() {
        val text = "hello playx ota"
        assertEquals(text, NetworkSecurity.readBoundedText(ByteArrayInputStream(text.toByteArray()), maxBytes = 64))

        var threw = false
        try {
            NetworkSecurity.readBoundedText(ByteArrayInputStream(ByteArray(32)), maxBytes = 16)
        } catch (_: IOException) {
            threw = true
        }
        assertTrue(threw)

        val tmp = File.createTempFile("playx_hash_test", ".bin")
        try {
            tmp.writeText("abc")
            assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", NetworkSecurity.sha256Hex(tmp))
        } finally {
            tmp.delete()
        }
    }
}
