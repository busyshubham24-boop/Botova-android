package com.botova.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mozilla.geckoview.ContentBlocking

class AuthAndSessionTest {

    @Test
    fun cookiePolicyMapsAllModesAndFallsBackSafely() {
        assertEquals(
            ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS,
            CookiePolicy.STANDARD_ISOLATED.geckoBehavior
        )
        assertEquals(
            ContentBlocking.CookieBehavior.ACCEPT_NON_TRACKERS,
            CookiePolicy.BLOCK_TRACKERS.geckoBehavior
        )
        assertEquals(
            ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY,
            CookiePolicy.FIRST_PARTY_ONLY.geckoBehavior
        )
        assertEquals(
            ContentBlocking.CookieBehavior.ACCEPT_NONE,
            CookiePolicy.BLOCK_ALL.geckoBehavior
        )
        assertEquals(CookiePolicy.STANDARD_ISOLATED, CookiePolicy.fromId("unknown_or_corrupt"))
        assertEquals(CookiePolicy.BLOCK_TRACKERS, CookiePolicy.fromId("block_trackers"))
        assertTrue(CookiePolicy.cookiePurgingForPreset("privacy", CookiePolicy.STANDARD_ISOLATED))
        assertFalse(CookiePolicy.cookiePurgingForPreset("everyday", CookiePolicy.STANDARD_ISOLATED))
        assertFalse(CookiePolicy.cookiePurgingForPreset("privacy", CookiePolicy.BLOCK_ALL))
    }

    @Test
    fun cookieStorageHelperNormalizesHostAndUrls() {
        assertEquals("github.com", CookieStorageHelper.normalizeHost("https://GitHub.com/login?next=1"))
        assertEquals("localhost", CookieStorageHelper.normalizeHost("http://localhost:8080/auth"))
        assertEquals("accounts.google.com", CookieStorageHelper.normalizeHost("accounts.google.com."))
        assertEquals("", CookieStorageHelper.normalizeHost("   "))
    }

    @Test
    fun promptTextSanitizerStripsBidiOverridesControlCharsAndValidatesHttpsUrls() {
        val spoofed = "Google\u202E\u0007\nSign-In\tProvider"
        assertEquals("Google Sign-In Provider", PromptTextSanitizer.sanitizeSingleLine(spoofed))
        assertEquals("Fallback", PromptTextSanitizer.sanitizeSingleLine(" \u202E\n\t ", fallback = "Fallback"))

        assertEquals(
            "https://accounts.google.com/privacy",
            PromptTextSanitizer.sanitizeHttpsPolicyUrl("https://accounts.google.com/privacy")
        )
        assertNull(PromptTextSanitizer.sanitizeHttpsPolicyUrl("http://insecure.example/privacy"))
        assertNull(PromptTextSanitizer.sanitizeHttpsPolicyUrl("javascript:alert(1)"))
        assertNull(PromptTextSanitizer.sanitizeHttpsPolicyUrl("https://example.com/with space"))
        assertNull(PromptTextSanitizer.sanitizeHttpsPolicyUrl("https:///no-host"))
        assertEquals("github.com", PromptTextSanitizer.formatOriginBadge("https://github.com/login"))
        assertEquals("localhost:8443", PromptTextSanitizer.formatOriginBadge("https://localhost:8443/app"))
    }

    @Test
    fun sessionRestorePolicyExcludesPrivateTabsAndInvalidUrls() {
        val liveTabs = listOf(
            PersistableTabCandidate("t1", "https://github.com", "GitHub", isPrivate = false, isHomePage = false),
            PersistableTabCandidate("t2", "https://secret.example", "Secret", isPrivate = true, isHomePage = false),
            PersistableTabCandidate("t3", "", "New tab", isPrivate = false, isHomePage = true),
            PersistableTabCandidate("t4", "javascript:alert(1)", "Bad", isPrivate = false, isHomePage = false),
            PersistableTabCandidate("t5", "https://mozilla.org", "Mozilla\u0007\nOrg", isPrivate = false, isHomePage = false)
        )
        val (records, activeIdx) = SessionRestorePolicy.filterPersistableTabs(liveTabs, activeTabId = "t5")
        assertEquals(3, records.size)
        assertEquals("https://github.com", records[0].url)
        assertEquals(SessionRestorePolicy.HOME_TAB_SENTINEL, records[1].url)
        assertEquals("https://mozilla.org", records[2].url)
        assertEquals("Mozilla Org", records[2].title)
        assertEquals(2, activeIdx)

        // Active newly-opened Home tab must stay active across restart (Issue #24)
        val (homeRecords, homeActiveIdx) = SessionRestorePolicy.filterPersistableTabs(liveTabs, activeTabId = "t3")
        assertEquals(1, homeActiveIdx)
        val (sanitized, restoredIdx) = SessionRestorePolicy.sanitizeRestoredTabs(homeRecords, homeActiveIdx)
        assertEquals(3, sanitized.size)
        assertEquals(1, restoredIdx)
        assertTrue(SessionRestorePolicy.isHomeSentinel(sanitized[restoredIdx].url))
    }

    @Test
    fun sessionRestorePolicySanitizesCorruptRestoreAndClampsActiveIndex() {
        val raw = listOf(
            SavedTabRecord("file:///etc/hosts", "Local"),
            SavedTabRecord("https://example.com/app", ""),
            SavedTabRecord("data:text/html,hi", "Data"),
            SavedTabRecord("http://192.168.1.1/status", "Router")
        )
        val (clean, activeIdx) = SessionRestorePolicy.sanitizeRestoredTabs(raw, requestedActiveIndex = 3)
        assertEquals(2, clean.size)
        assertEquals("https://example.com/app", clean[0].url)
        assertEquals("https://example.com/app", clean[0].title)
        assertEquals("http://192.168.1.1/status", clean[1].url)
        assertEquals(1, activeIdx)

        val (emptyClean, emptyIdx) = SessionRestorePolicy.sanitizeRestoredTabs(
            listOf(SavedTabRecord("about:blank", "Blank")),
            requestedActiveIndex = 0
        )
        assertTrue(emptyClean.isEmpty())
        assertEquals(-1, emptyIdx)
    }

    @Test
    fun crashLoopGuardAndCrashedTabBadgeWorkAsExpected() {
        assertTrue(SessionRestorePolicy.shouldAutoRecover(lastCrashTimestampMs = 0L, nowMs = 5_000L))
        assertFalse(SessionRestorePolicy.shouldAutoRecover(lastCrashTimestampMs = 10_000L, nowMs = 14_000L))
        assertTrue(SessionRestorePolicy.shouldAutoRecover(lastCrashTimestampMs = 10_000L, nowMs = 20_500L))

        assertEquals(
            "CRASHED",
            BrowserUiLabels.tabStateBadge(isActive = false, isPrivate = false, isHibernated = false, isCrashed = true)
        )
        assertEquals(
            "PRIVATE · CRASHED",
            BrowserUiLabels.tabStateBadge(isActive = false, isPrivate = true, isHibernated = false, isCrashed = true)
        )
    }

    @Test
    fun mediaWidgetVisibilityPolicyHidesWhenPlaybackStopsOutsideEditMode() {
        assertFalse(MediaWidgetVisibilityPolicy.shouldShow(widgetEnabled = false, isMusicActive = true, isEditing = false))
        assertFalse(MediaWidgetVisibilityPolicy.shouldShow(widgetEnabled = false, isMusicActive = true, isEditing = true))
        assertFalse(MediaWidgetVisibilityPolicy.shouldShow(widgetEnabled = true, isMusicActive = false, isEditing = false))
        assertTrue(MediaWidgetVisibilityPolicy.shouldShow(widgetEnabled = true, isMusicActive = true, isEditing = false))
        assertTrue(MediaWidgetVisibilityPolicy.shouldShow(widgetEnabled = true, isMusicActive = false, isEditing = true))
    }
}
