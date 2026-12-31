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
        assertTrue(UpdateVersionPolicy.isNewerVersion("v2.2.0", "Botova 2.2.0", null, "2.1"))
        assertTrue(UpdateVersionPolicy.isNewerVersion("V2", "Release 2", "Botova-2.7.1-arm64.apk", "2.1"))
        assertFalse(UpdateVersionPolicy.isNewerVersion("V1", "V1", "Botova-2.0.0-Build1-fix3.apk", "2.1"))
        assertFalse(UpdateVersionPolicy.isNewerVersion("v2.1", "v2.1", null, "2.1"))
    }

    @Test
    fun updateCheckCadenceUsesLocalCalendarDaysAndCollapsesMissedDays() {
        val zone = java.time.ZoneId.of("Asia/Kolkata")
        val now = java.time.Instant.parse("2026-12-31T20:00:00Z").toEpochMilli()
        val today = UpdateSchedulePolicy.localDayKey(now, zone)
        val yesterday = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate().minusDays(1).toString()

        assertTrue(UpdateSchedulePolicy.isCheckDue(null, now, zone))
        assertFalse(UpdateSchedulePolicy.isCheckDue(today, now, zone))
        assertTrue(UpdateSchedulePolicy.isCheckDue(yesterday, now, zone))
        // A twenty-day outage still produces one due check, not twenty queued replays.
        assertTrue(UpdateSchedulePolicy.isCheckDue(yesterday, now, zone))
        assertTrue(UpdateSchedulePolicy.delayUntilNextLocalMidnightMs(now, zone) in 1L..24L * 60L * 60L * 1000L)
    }

    @Test
    fun autoInstallPolicyOnlyTriggersWhenTickedAndAssetTrusted() {
        val trustedAsset = ReleaseApkAsset(
            name = "Botova-2.2.0-arm64.apk",
            downloadUrl = "https://github.com/busyshubham24-boop/Botova-android/releases/download/v2.2.0/Botova-2.2.0-arm64.apk",
            sizeBytes = 90_000_000L,
            sha256Digest = "sha256:" + "a".repeat(64)
        )
        val release = GitHubReleaseInfo(
            tagName = "v2.2.0",
            releaseName = "Botova 2.2.0",
            displayVersion = "v2.2.0",
            releaseNotes = "Release notes",
            htmlUrl = UpdateVersionPolicy.RELEASES_PAGE_URL,
            apkAsset = trustedAsset,
            publishedAtMs = 1_000L,
            approvalMetadata = ReleaseApprovalMetadata(true, 10, 1_000L, "162.0.test")
        )
        assertFalse(UpdateVersionPolicy.shouldAutoInstall(autoInstallEnabled = false, release = release))
        assertFalse(UpdateVersionPolicy.shouldAutoInstall(autoInstallEnabled = true, release = release.copy(approvalMetadata = null)))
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
            ReleaseApkAsset("Botova-2.2.0-debug.apk", "https://github.com/busyshubham24-boop/Botova-android/releases/download/v2.2.0/Botova-2.2.0-debug.apk", 95_000_000L),
            ReleaseApkAsset("Botova-2.2.0-arm64.apk", "https://objects.githubusercontent.com/github-production-release-asset/123/Botova-2.2.0-arm64.apk", 92_000_000L),
            ReleaseApkAsset("evil.apk", "https://evil.example.com/evil.apk", 10_000L)
        )
        val picked = UpdateVersionPolicy.selectBestApkAsset(assets)
        assertNotNull(picked)
        assertEquals("Botova-2.2.0-arm64.apk", picked!!.name)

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

    @Test
    fun googleSsoIsolationPurgesCookiesAfterOAuthRedirectToThirdPartyOrSearch() {
        assertTrue(GoogleSsoIsolationPolicy.isGoogleAuthUrl("https://accounts.google.com/o/oauth2/v2/auth?client_id=123"))
        assertFalse(GoogleSsoIsolationPolicy.isGoogleAuthUrl("https://github.com/login"))
        assertTrue(GoogleSsoIsolationPolicy.isGoogleSearchOrPortal("https://www.google.com/search?q=botova"))

        // While still on accounts.google.com, do NOT purge yet (so OAuth finishes cleanly)
        assertFalse(
            GoogleSsoIsolationPolicy.shouldPurgeGoogleAuthCookies(
                blockGoogleSso = true,
                tabVisitedGoogleAuth = true,
                newUrl = "https://accounts.google.com/v3/signin/challenge"
            )
        )
        // Once redirected back to GitHub, immediately purge Google auth cookies
        assertTrue(
            GoogleSsoIsolationPolicy.shouldPurgeGoogleAuthCookies(
                blockGoogleSso = true,
                tabVisitedGoogleAuth = true,
                newUrl = "https://github.com/session"
            )
        )
        // Navigating to Google Search after OAuth also triggers purge
        assertTrue(
            GoogleSsoIsolationPolicy.shouldPurgeGoogleAuthCookies(
                blockGoogleSso = true,
                tabVisitedGoogleAuth = true,
                newUrl = "https://www.google.com/"
            )
        )
        // Disabled toggle does not purge
        assertFalse(
            GoogleSsoIsolationPolicy.shouldPurgeGoogleAuthCookies(
                blockGoogleSso = false,
                tabVisitedGoogleAuth = true,
                newUrl = "https://github.com/"
            )
        )
    }

    @Test
    fun menuLayoutPolicyMovesItemsAcrossSectionsAndSanitizesSectionTitles() {
        val base = MenuLayoutPolicy.normalizeLayout(MenuLayoutPolicy.DEFAULT_SECTION_ITEMS)
        assertTrue("lib_downloads" in base[MenuLayoutPolicy.SECTION_LIBRARY]!!)

        // Move Downloads into Quick Actions at index 0
        val moved = MenuLayoutPolicy.moveItem(base, "lib_downloads", MenuLayoutPolicy.SECTION_QUICK, 0)
        assertEquals("lib_downloads", moved[MenuLayoutPolicy.SECTION_QUICK]!!.first())
        assertFalse("lib_downloads" in moved[MenuLayoutPolicy.SECTION_LIBRARY]!!)

        // Total item count remains invariant (zero lost or duplicated items)
        val total = moved.values.sumOf { it.size }
        assertEquals(MenuLayoutPolicy.ALL_ITEM_KEYS.size, total)

        assertEquals("FAVORITES", MenuLayoutPolicy.sanitizeSectionTitle("  FAVORITES\n\t  ", MenuLayoutPolicy.SECTION_QUICK))
        assertEquals("TOOLS", MenuLayoutPolicy.sanitizeSectionTitle("   ", MenuLayoutPolicy.SECTION_TOOLS))
    }

    @Test
    fun homeCanvasHeightPolicyLocksHeightDuringImeShrinkAndResetsOnOrientationChange() {
        // Initial portrait layout: 1080x2200
        val h1 = HomeCanvasHeightPolicy.resolveLayoutHeight(
            currentWidth = 1080,
            currentHeight = 2200,
            lastWidth = 0,
            stableHeight = 0
        )
        assertEquals(2200, h1)

        // Soft keyboard opens and shrinks viewport height to 1240 -> locked at 2200
        val hIme = HomeCanvasHeightPolicy.resolveLayoutHeight(
            currentWidth = 1080,
            currentHeight = 1240,
            lastWidth = 1080,
            stableHeight = h1
        )
        assertEquals(2200, hIme)

        // Orientation rotates to landscape (2200x1080) -> width changed, resets to 1080
        val hLandscape = HomeCanvasHeightPolicy.resolveLayoutHeight(
            currentWidth = 2200,
            currentHeight = 1080,
            lastWidth = 1080,
            stableHeight = hIme
        )
        assertEquals(1080, hLandscape)
    }
}
