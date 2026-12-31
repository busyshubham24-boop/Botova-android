package com.botova.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Automated UI state-sync, structural integrity, and regression audit tests.
 * Designed to fail whenever a known state-sync, cache-key, session-reset, or
 * duplicate-key bug is present in production sources.
 */
class UiStateSyncAuditTest {

    private fun repoFile(relPath: String): File {
        val candidates = listOf(
            File(relPath),
            File("..", relPath),
            File("app", relPath)
        )
        return candidates.firstOrNull { it.exists() }
            ?: throw IllegalStateException("Could not locate $relPath from ${File(".").absolutePath}")
    }

    @Test
    fun controlCenterRemovableSettingKeysAreUnique() {
        val src = repoFile("src/main/java/com/botova/browser/ControlCenterDialog.kt").readText()
        val regex = Regex("""addRemovable(?:GroupRow|Setting)\s*\([^,]+,\s*"([^"]+)"""")
        val keys = regex.findAll(src).map { it.groupValues[1] }.toList()
        assertTrue("Expected removable setting keys in ControlCenterDialog.kt", keys.isNotEmpty())

        val duplicates = keys.groupingBy { it }.eachCount().filterValues { it > 1 }
        assertTrue(
            "Duplicate removable setting keys found in ControlCenterDialog.kt (removing one hides both): $duplicates",
            duplicates.isEmpty()
        )
    }

    @Test
    fun homeShortcutSignatureIncludesUrlForLiveUpdates() {
        val src = repoFile("src/main/java/com/botova/browser/HomeScreenManager.kt").readText()
        val sigLine = src.lineSequence().firstOrNull { it.contains("val shortcutSig =") }
            ?: throw AssertionError("shortcutSig not found in HomeScreenManager.kt")
        assertTrue(
            "shortcutSig must include shortcut url so URL/host edits rebuild Home live; got: $sigLine",
            sigLine.contains("it.url")
        )
    }

    @Test
    fun homeBuiltKeyIncludesAllRenderedSettings() {
        val src = repoFile("src/main/java/com/botova/browser/HomeScreenManager.kt").readText()
        val keyLine = src.lineSequence().firstOrNull { it.trimStart().startsWith("val key =") }
            ?: throw AssertionError("builtKey expression not found in HomeScreenManager.kt")

        val requiredTokens = listOf(
            "wallpaper.id",
            "accent.id",
            "clockUse24Hour",
            "shortcutSig"
        )
        val missing = requiredTokens.filterNot { keyLine.contains(it) }
        assertTrue(
            "HomeScreenManager builtKey is missing rendered state fields $missing; line: $keyLine",
            missing.isEmpty()
        )
    }

    @Test
    fun toolbarChromeIconKeyTracksPerSiteShieldPause() {
        val src = repoFile("src/main/java/com/botova/browser/MainActivity.kt").readText()
        val iconKeyLine = src.lineSequence().firstOrNull { it.contains("val iconKey =") }
            ?: throw AssertionError("iconKey not found in MainActivity.kt")
        assertTrue(
            "MainActivity iconKey must include pausedNow so per-site Shield pause updates toolbar icon live; line: $iconKeyLine",
            iconKeyLine.contains("pausedNow")
        )
    }

    @Test
    fun goHomeClosesSessionInsteadOfPushingAboutBlankHistory() {
        val src = repoFile("src/main/java/com/botova/browser/MainActivity.kt").readText()
        val start = src.indexOf("private fun goHome(tab: TabItem)")
        assertTrue("goHome(tab) not found in MainActivity.kt", start >= 0)
        val body = src.substring(start, (start + 1400).coerceAtMost(src.length))

        assertFalse(
            "goHome(tab) must NOT call loadUri(\"about:blank\") on an existing GeckoSession (causes Issue #20 history resurrection)",
            body.contains("loadUri(\"about:blank\")")
        )
        assertTrue(
            "goHome(tab) must reset tab.canGoBack = false",
            body.contains("canGoBack = false")
        )
        assertTrue(
            "goHome(tab) must close/clear tab.session",
            body.contains("tab.session = null")
        )
    }

    @Test
    fun forceDarkDoesNotUseNaiveHtmlInvertFilter() {
        val js = repoFile("src/main/assets/extensions/botova_shield/content.js").readText()
        assertFalse(
            "botova_shield/content.js must not use naive html { filter: invert(...) } for Force Dark Pages (Issue #21)",
            js.contains("filter: invert(")
        )
    }

    @Test
    fun noStale280Or270VersionStringsInAppSource() {
        val gradle = repoFile("build.gradle.kts").readText()
        val updater = repoFile("src/main/java/com/botova/browser/GitHubUpdateManager.kt").readText()
        assertFalse("app/build.gradle.kts still contains 2.8.0", gradle.contains("\"2.8.0\""))
        assertFalse("GitHubUpdateManager.kt still contains stale 2.7.0 fallback", updater.contains("\"2.7.0\""))
    }

    @Test
    fun homeCanvasHeightPolicyHandlesZeroAndOrientationChange() {
        // Basic invariants
        assertEquals(1800, HomeCanvasHeightPolicy.resolveLayoutHeight(1080, 1800, 0, 0))
        // Orientation swap resets height
        assertEquals(900, HomeCanvasHeightPolicy.resolveLayoutHeight(1920, 900, 1080, 1800))
        // Zero dimensions return previous stable height safely
        assertEquals(1800, HomeCanvasHeightPolicy.resolveLayoutHeight(0, 0, 1080, 1800))
    }

    @Test
    fun toolbarPositionTopBottomOptionIsWiredInMenuSettingsAndMainActivity() {
        assertTrue(
            "MenuLayoutPolicy must include tog_toolbar_pos",
            MenuLayoutPolicy.ALL_ITEM_KEYS.contains("tog_toolbar_pos")
        )
        // Existing saved layouts without tog_toolbar_pos must auto-receive it on normalizeLayout
        val legacyLayout = mapOf(
            MenuLayoutPolicy.SECTION_QUICK to listOf("qa_new_tab", "qa_private", "qa_share", "qa_find"),
            MenuLayoutPolicy.SECTION_LIBRARY to listOf("lib_history", "lib_bookmarks", "lib_downloads", "lib_passwords"),
            MenuLayoutPolicy.SECTION_TOGGLES to listOf("tog_shield", "tog_desktop", "tog_dark", "tog_nsfw"),
            MenuLayoutPolicy.SECTION_TOOLS to listOf("tool_devtools", "tool_extensions", "tool_edit_home")
        )
        val normalized = MenuLayoutPolicy.normalizeLayout(legacyLayout)
        assertTrue(
            "normalizeLayout must inject tog_toolbar_pos for existing users",
            normalized[MenuLayoutPolicy.SECTION_TOGGLES].orEmpty().contains("tog_toolbar_pos")
        )

        val menuSrc = repoFile("src/main/java/com/botova/browser/BrowserMenuDialog.kt").readText()
        assertTrue("BrowserMenuDialog must expose tog_toolbar_pos", menuSrc.contains("\"tog_toolbar_pos\""))
        assertTrue("BrowserMenuDialog must invoke onToggleToolbarPosition", menuSrc.contains("onToggleToolbarPosition"))

        val ccSrc = repoFile("src/main/java/com/botova/browser/ControlCenterDialog.kt").readText()
        assertTrue("ControlCenterDialog must expose Toolbar position Top/Bottom selector", ccSrc.contains("\"Address bar position\""))

        val maSrc = repoFile("src/main/java/com/botova/browser/MainActivity.kt").readText()
        assertTrue("MainActivity must wire onToggleToolbarPosition", maSrc.contains("onToggleToolbarPosition ="))
        assertTrue("MainActivity must reset compressed toolbar state when switching top/bottom", maSrc.contains("if (isBarCompressed)"))
    }
}
