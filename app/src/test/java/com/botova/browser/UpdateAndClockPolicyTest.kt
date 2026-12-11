package com.botova.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Locale

class UpdateAndClockPolicyTest {

    @Test
    fun clockFormatPolicySwitchesBetween12HourAnd24HourCleanly() {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 15)
            set(Calendar.MINUTE, 5)
            set(Calendar.SECOND, 0)
        }
        assertEquals("15:05", ClockFormatPolicy.formatTime(cal.time, use24Hour = true, locale = Locale.US))
        assertEquals("3:05 PM", ClockFormatPolicy.formatTime(cal.time, use24Hour = false, locale = Locale.US))
    }

    @Test
    fun semverComparisonDetectsNewerReleasesFromTagOrApkName() {
        assertTrue(UpdateVersionPolicy.isNewerVersion("v2.8.0", "Botova 2.8.0", null, "2.7.0"))
        assertTrue(UpdateVersionPolicy.isNewerVersion("V2", "Release 2", "Botova-2.7.1-arm64.apk", "2.7.0"))
        assertFalse(UpdateVersionPolicy.isNewerVersion("V1", "V1", "Botova-2.6.0-Build1-fix3.apk", "2.7.0"))
        assertFalse(UpdateVersionPolicy.isNewerVersion("v2.7.0", "v2.7.0", null, "2.7.0"))
    }

    @Test
    fun updateCheckCadenceEnforcesThreeDayInterval() {
        val threeDaysMs = 3L * 24L * 60L * 60L * 1000L
        assertEquals(threeDaysMs, UpdateVersionPolicy.AUTO_CHECK_INTERVAL_MS)
        assertTrue(UpdateVersionPolicy.isCheckDue(lastCheckMs = 0L, nowMs = 1_000L))
        assertFalse(UpdateVersionPolicy.isCheckDue(lastCheckMs = 10_000L, nowMs = 10_000L + threeDaysMs - 1L))
        assertTrue(UpdateVersionPolicy.isCheckDue(lastCheckMs = 10_000L, nowMs = 10_000L + threeDaysMs))
    }

    @Test
    fun autoInstallPolicyOnlyTriggersWhenTickedAndAssetTrusted() {
        val trustedAsset = ReleaseApkAsset(
            name = "Botova-2.8.0-arm64.apk",
            downloadUrl = "https://github.com/busyshubham24-boop/Botova-android/releases/download/v2.8.0/Botova-2.8.0-arm64.apk",
            sizeBytes = 90_000_000L
        )
        val release = GitHubReleaseInfo(
            tagName = "v2.8.0",
            releaseName = "Botova 2.8.0",
            displayVersion = "v2.8.0",
            releaseNotes = "Release notes",
            htmlUrl = UpdateVersionPolicy.RELEASES_PAGE_URL,
            apkAsset = trustedAsset
        )
        assertFalse(UpdateVersionPolicy.shouldAutoInstall(autoInstallEnabled = false, release = release))
        assertTrue(UpdateVersionPolicy.shouldAutoInstall(autoInstallEnabled = true, release = release))
        assertFalse(
            UpdateVersionPolicy.shouldAutoInstall(
                autoInstallEnabled = true,
                release = release.copy(apkAsset = null)
            )
        )
        assertFalse(
            UpdateVersionPolicy.shouldAutoInstall(
                autoInstallEnabled = true,
                release = release.copy(apkAsset = trustedAsset.copy(downloadUrl = "https://evil.example/a.apk"))
            )
        )
    }

    @Test
    fun apkAssetSelectionEnforcesTrustedHttpsHostsAndPrefersArm64Release() {
        val assets = listOf(
            ReleaseApkAsset("Botova-2.8.0-debug.apk", "https://github.com/busyshubham24-boop/Botova-android/releases/download/v2.8.0/Botova-2.8.0-debug.apk", 95_000_000L),
            ReleaseApkAsset("Botova-2.8.0-arm64.apk", "https://objects.githubusercontent.com/github-production-release-asset/123/Botova-2.8.0-arm64.apk", 92_000_000L),
            ReleaseApkAsset("evil.apk", "https://evil.example.com/evil.apk", 10_000L)
        )
        val picked = UpdateVersionPolicy.selectBestApkAsset(assets)
        assertNotNull(picked)
        assertEquals("Botova-2.8.0-arm64.apk", picked!!.name)

        assertNull(
            UpdateVersionPolicy.selectBestApkAsset(
                listOf(ReleaseApkAsset("bad.apk", "http://github.com/a/b.apk", 100L))
            )
        )
        assertFalse(UpdateVersionPolicy.isAllowedDownloadUrl("https://evil.example.com/app.apk"))
        assertTrue(UpdateVersionPolicy.isAllowedDownloadUrl("https://release-assets.githubusercontent.com/foo/bar.apk"))
    }

    @Test
    fun apkHeaderValidationVerifiesZipMagicBytes() {
        assertTrue(UpdateVersionPolicy.isValidApkHeader(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14)))
        assertFalse(UpdateVersionPolicy.isValidApkHeader("<html>404</html>".toByteArray()))
        assertFalse(UpdateVersionPolicy.isValidApkHeader(byteArrayOf(0x50, 0x4B)))
    }

    @Test
    fun shortcutStyleAndPolicyNormalizeUrlsAndGridPositions() {
        assertEquals(ShortcutStyle.PILL, ShortcutStyle.fromId(null))
        assertEquals(ShortcutStyle.PILL, ShortcutStyle.fromId("unknown"))
        assertEquals(ShortcutStyle.TILE, ShortcutStyle.fromId("tile"))
        assertEquals(ShortcutStyle.ICON_ONLY, ShortcutStyle.fromId("icon"))
        assertEquals(ShortcutStyle.WIDE_BAR, ShortcutStyle.fromId("wide"))

        assertEquals("https://github.com", ShortcutPolicy.normalizeUrl("github.com"))
        assertEquals("github.com", ShortcutPolicy.displayHost("https://www.github.com/busyshubham24-boop/Botova-android"))
        assertEquals("G", ShortcutPolicy.badgeLetter("GitHub", "https://github.com"))
        assertEquals(3, ShortcutPolicy.defaultShortcuts().size)

        ShortcutStyle.values().forEach { style ->
            val (x, y) = ShortcutPolicy.gridPositionForIndex(0, style, 0.65f)
            assertTrue(x in 0.08f..0.92f)
            assertTrue(y in 0.06f..0.92f)
        }
    }
}
