package com.botova.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mozilla.geckoview.GeckoRuntimeSettings

class NetworkAndExtensionsTest {

    @Test
    fun dohPresetsResolveToExpectedEndpointsAndModes() {
        val off = NetworkPrivacyPolicy.resolve(false, "quad9", "", "", false)
        assertFalse(off.enabled)
        assertEquals(GeckoRuntimeSettings.TRR_MODE_OFF, off.mode)

        val quad9 = NetworkPrivacyPolicy.resolve(true, "quad9", "", "", false)
        assertTrue(quad9.enabled)
        assertEquals(GeckoRuntimeSettings.TRR_MODE_ONLY, quad9.mode)
        assertEquals("https://dns.quad9.net/dns-query", quad9.uri)

        val mullvad = NetworkPrivacyPolicy.resolve(true, "mullvad", "", "", true)
        assertEquals(GeckoRuntimeSettings.TRR_MODE_FIRST, mullvad.mode)
        assertEquals("https://dns.mullvad.net/dns-query", mullvad.uri)

        val cloudflare = NetworkPrivacyPolicy.resolve(true, "cloudflare", "", "", false)
        assertEquals("https://cloudflare-dns.com/dns-query", cloudflare.uri)

        val nextDefault = NetworkPrivacyPolicy.resolve(true, "nextdns", "", "", false)
        assertEquals("https://dns.nextdns.io/", nextDefault.uri)

        val nextId = NetworkPrivacyPolicy.resolve(true, "nextdns", "", "abc123", false)
        assertEquals("https://dns.nextdns.io/abc123", nextId.uri)

        val nextBad = NetworkPrivacyPolicy.nextDnsUrl("bad/id")
        assertEquals("https://dns.nextdns.io/", nextBad)
    }

    @Test
    fun youtubeShareUrlsKeepTheirQueryContextWithoutTrackerRedirects() {
        assertFalse(NetworkPrivacyPolicy.shouldStripTrackingParams("https://www.youtube.com/watch?v=abc&si=share-token"))
        assertFalse(NetworkPrivacyPolicy.shouldStripTrackingParams("https://m.youtube.com/shorts/abc?si=share-token"))
        assertFalse(NetworkPrivacyPolicy.shouldStripTrackingParams("https://youtu.be/abc?si=share-token"))
        assertTrue(NetworkPrivacyPolicy.shouldStripTrackingParams("https://example.com/page?utm_source=newsletter"))
    }

    @Test
    fun customDohEndpointRequiresHttpsAndHost() {
        assertTrue(NetworkPrivacyPolicy.isValidCustomUrl("https://doh.example.com/dns-query"))
        assertTrue(NetworkPrivacyPolicy.isValidCustomUrl("https://dns.example.com:8443/dns-query"))
        assertFalse(NetworkPrivacyPolicy.isValidCustomUrl("http://doh.example.com/dns-query"))
        assertFalse(NetworkPrivacyPolicy.isValidCustomUrl("https://"))
        assertFalse(NetworkPrivacyPolicy.isValidCustomUrl("https://user@doh.example.com/dns-query"))
        assertFalse(NetworkPrivacyPolicy.isValidCustomUrl("https://bad host/dns-query"))

        val customBad = NetworkPrivacyPolicy.resolve(true, "custom", "http://insecure.example/dns-query", "", false)
        assertFalse(customBad.enabled)
        assertEquals(GeckoRuntimeSettings.TRR_MODE_OFF, customBad.mode)

        val customGood = NetworkPrivacyPolicy.resolve(true, "custom", "https://doh.example.com/dns-query", "", false)
        assertTrue(customGood.enabled)
        assertEquals("https://doh.example.com/dns-query", customGood.uri)
    }

    @Test
    fun amoApiParsesSearchResultsAndCompatibility() {
        val raw = """
            {
              "results": [
                {
                  "guid": "addon@darkreader.org",
                  "slug": "darkreader",
                  "name": {"en-US": "Dark Reader"},
                  "summary": {"en-US": "Dark mode for every site"},
                  "icon_url": "https://addons.mozilla.org/icon.png",
                  "average_daily_users": 1500000,
                  "ratings": {"average": 4.8, "count": 1200},
                  "current_version": {
                    "version": "4.9.138",
                    "compatibility": {"firefox": {"min": "78.0"}, "android": {"min": "113.0"}},
                    "file": {"url": "https://addons.mozilla.org/firefox/downloads/file/1/darkreader.xpi"}
                  }
                },
                {
                  "guid": "desktop-only@example.org",
                  "slug": "desktop-only",
                  "name": {"en-US": "Desktop Only"},
                  "summary": {"en-US": "Not for Android"},
                  "current_version": {
                    "version": "1.0",
                    "compatibility": {"firefox": {"min": "78.0"}},
                    "file": {"url": "https://addons.mozilla.org/firefox/downloads/file/2/desktop.xpi"}
                  }
                }
              ]
            }
        """.trimIndent()
        val list = AmoApi.parseSearch(raw)
        assertEquals(2, list.size)
        val dark = list[0]
        assertEquals("Dark Reader", dark.name)
        assertEquals("4.9.138", dark.version)
        assertTrue(dark.supportsAndroid)
        assertTrue(dark.supportsFirefox)
        assertEquals("Android compatible", dark.compatibilityLabel)
        assertEquals("https://addons.mozilla.org/firefox/downloads/file/1/darkreader.xpi", dark.installUrl)
        assertEquals(1500000, dark.dailyUsers)
        assertEquals(4.8, dark.averageRating, 0.001)

        val desktop = list[1]
        assertFalse(desktop.supportsAndroid)
        assertEquals("Desktop only", desktop.compatibilityLabel)
        assertEquals("https://addons.mozilla.org/firefox/downloads/file/2/desktop.xpi", desktop.installUrl)
        val noFile = AmoApi.parseAddon(org.json.JSONObject("{\"guid\":\"g@x\",\"slug\":\"no-file\",\"name\":{\"en-US\":\"No File\"}}"))
        assertEquals("https://addons.mozilla.org/firefox/downloads/latest/no-file/latest.xpi", noFile?.installUrl)
    }

    @Test
    fun amoSearchUrlTargetsAndroidAddons() {
        val blank = AmoApi.searchUrl("")
        assertTrue(blank.contains("app=android"))
        assertTrue(blank.contains("type=extension"))
        val q = AmoApi.searchUrl("dark reader")
        assertTrue(q.contains("q=dark%20reader"))
        assertTrue(q.contains("app=android"))
        val detail = AmoApi.detailUrl("addon@darkreader.org")
        assertTrue(detail.contains("addon%40darkreader.org"))
        assertTrue(detail.contains("app=android"))
    }

    @Test
    fun amoVersionComparisonHandlesMultiDigitSegments() {
        assertTrue(AmoApi.isNewerVersion("1.78.2", "1.78.1"))
        assertTrue(AmoApi.isNewerVersion("1.78.10", "1.78.9"))
        assertTrue(AmoApi.isNewerVersion("2.0", "1.99.99"))
        assertFalse(AmoApi.isNewerVersion("1.78.2", "1.78.2"))
        assertFalse(AmoApi.isNewerVersion("1.78.1", "1.78.2"))
        assertFalse(AmoApi.isNewerVersion("", "1.0"))
        assertTrue(AmoApi.isNewerVersion("v1.2.3", "1.2"))
    }

    @Test
    fun filterParserHandlesEasyListEasyPrivacyAndOisdSyntax() {
        val raw = """
            [Adblock Plus 2.0]
            ! Title: EasyList
            ||ads.easylist.example^${'$'}third-party
            ||tracker.easyprivacy.example^
            ads.oisd.example^
            0.0.0.0 hosts.oisd.example
            @@||allowed.example^
            example.com##.banner
            /regex-ad/
        """.trimIndent()
        val parsed = AdBlockHostParser.parseHosts(raw, 100)
        assertTrue(parsed.contains("ads.easylist.example"))
        assertTrue(parsed.contains("tracker.easyprivacy.example"))
        assertTrue(parsed.contains("ads.oisd.example"))
        assertTrue(parsed.contains("hosts.oisd.example"))
        assertFalse(parsed.contains("allowed.example"))
        assertFalse(parsed.contains("example.com"))
    }
}
