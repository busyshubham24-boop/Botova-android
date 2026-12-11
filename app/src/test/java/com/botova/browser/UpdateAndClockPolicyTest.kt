package com.botova.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Locale

class UpdateAndClockPolicyTest {

    @Test
    fun versionComparisonHandlesTagsAssetNamesAndDowngrades() {
        assertTrue(UpdateVersionPolicy.isNewerVersion("v2.8.0", "Botova 2.8.0", null, "2.7.0"))
        assertTrue(UpdateVersionPolicy.isNewerVersion("2.7.1", null, null, "2.7.0"))
        assertFalse(UpdateVersionPolicy.isNewerVersion("v2.7.0", null, null, "2.7.0"))
        assertFalse(UpdateVersionPolicy.isNewerVersion("V1", "V1", "Botova-2.6.0-Build1-fix3.apk", "2.7.0"))
        assertTrue(UpdateVersionPolicy.isNewerVersion("V2", "Release 2", "Botova-2.7.1-arm64.apk", "2.7.0"))
        assertFalse(UpdateVersionPolicy.isNewerVersion("nightly", "latest", null, "2.7.0"))
    }

    @Test
    fun downloadUrlAndAssetSelectionEnforceHttpsGitHubHosts() {
        assertTrue(UpdateVersionPolicy.isAllowedDownloadUrl("https://github.com/busyshubham24-boop/Botova-android/releases/download/v2.8.0/Botova.apk"))
        assertTrue(UpdateVersionPolicy.isAllowedDownloadUrl("https://objects.githubusercontent.com/some-asset"))
        assertFalse(UpdateVersionPolicy.isAllowedDownloadUrl("http://github.com/insecure.apk"))
        assertFalse(UpdateVersionPolicy.isAllowedDownloadUrl("https://evil.example/Botova.apk"))

        val chosen = UpdateVersionPolicy.selectBestApkAsset(
            listOf(
                ReleaseApkAsset("notes.txt", "https://github.com/notes.txt", 100),
                ReleaseApkAsset("Botova-universal.apk", "https://github.com/u.apk", 90_000_000),
                ReleaseApkAsset("Botova-arm64-v8a.apk", "https://github.com/a.apk", 85_000_000)
            )
        )
        assertEquals("Botova-arm64-v8a.apk", chosen?.name)
        assertNull(
            UpdateVersionPolicy.selectBestApkAsset(
                listOf(ReleaseApkAsset("Botova.apk", "https://evil.example/Botova.apk", 100))
            )
        )
    }

    @Test
    fun apkHeaderValidationDetectsZipMagicBytes() {
        assertTrue(UpdateVersionPolicy.isValidApkHeader(byteArrayOf(0x50, 0x4B, 0x03, 0x04)))
        assertFalse(UpdateVersionPolicy.isValidApkHeader(byteArrayOf(0x3C, 0x68, 0x74, 0x6D)))
        assertFalse(UpdateVersionPolicy.isValidApkHeader(byteArrayOf(0x50, 0x4B)))
    }

    @Test
    fun clockFormatPolicySwitchesBetween12HourAnd24Hour() {
        val cal = Calendar.getInstance(Locale.US).apply {
            set(Calendar.HOUR_OF_DAY, 15)
            set(Calendar.MINUTE, 7)
        }
        assertEquals("15:07", ClockFormatPolicy.formatTime(cal.time, use24Hour = true, locale = Locale.US))
        assertEquals("3:07 PM", ClockFormatPolicy.formatTime(cal.time, use24Hour = false, locale = Locale.US))
    }
}
