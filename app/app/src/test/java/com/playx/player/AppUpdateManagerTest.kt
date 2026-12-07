package com.playx.player

import com.playx.player.update.AppUpdateManager
import com.playx.player.update.NetworkSecurity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException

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
