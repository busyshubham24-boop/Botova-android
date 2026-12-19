package com.botova.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuditFixesRegressionTest {

    @Test
    fun bot010_adBlockHostParserSkipsCosmeticAndExceptionRules() {
        val raw = """
            # comment line
            example.com##.ad-banner
            news.site#@#.sponsored
            shop.test#?#.promo:-abp-has(span)
            @@||allowed.example.org^
            0.0.0.0 tracker.example.net
            ||ads.domain.org^
        """.trimIndent()
        val parsed = AdBlockHostParser.parseHosts(raw, 100)
        assertFalse("Cosmetic rule must not block example.com", parsed.contains("example.com"))
        assertFalse("Cosmetic exception must not block news.site", parsed.contains("news.site"))
        assertFalse("Procedural cosmetic rule must not block shop.test", parsed.contains("shop.test"))
        assertFalse("Exception rule must not block allowed.example.org", parsed.contains("allowed.example.org"))
        assertTrue(parsed.contains("tracker.example.net"))
        assertTrue(parsed.contains("ads.domain.org"))
    }

    @Test
    fun bot009_nsfwSafeSearchHostMatchingIsDotAnchored() {
        assertTrue(NsfwFilter.isGoogleHost("www.google.com"))
        assertTrue(NsfwFilter.isGoogleHost("google.co.in"))
        assertFalse(NsfwFilter.isGoogleHost("notgoogle.com"))
        assertFalse(NsfwFilter.isGoogleHost("mygoogle.evil.org"))
        assertTrue(NsfwFilter.hostMatchesDomain("www.bing.com", "bing.com"))
        assertTrue(NsfwFilter.hostMatchesDomain("bing.com", "bing.com"))
        assertFalse(NsfwFilter.hostMatchesDomain("notbing.com", "bing.com"))
    }

    @Test
    fun bot008_sessionRestoreKeepsMoreThan30TabsWithActiveIndexInBounds() {
        val tabs = (0 until 50).map { i ->
            PersistableTabCandidate(
                id = "tab-$i",
                url = "https://example.com/$i",
                title = "Tab $i",
                isPrivate = false,
                isHomePage = false
            )
        }
        val (records, activeIdx) = SessionRestorePolicy.filterPersistableTabs(tabs, "tab-45")
        assertEquals(50, records.size)
        assertEquals(45, activeIdx)
    }
}
