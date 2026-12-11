package com.botova.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Full-end payload & stress tests exercising Botova's core limits:
 * - 100+ / 250+ tabs persistence, active-tab retention, and sanitization
 * - 250+ encrypted credentials + extreme 20KB/10KB/Unicode/injection password payloads
 * - 50,000-char & adversarial omnibar/search payloads
 * - Extreme shortcut payloads across all 4 ShortcutStyle layout modes
 */
class StressAndPayloadTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class InMemoryAesGcmCrypto(
        private val secretKey: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    ) : VaultCrypto {
        override fun encrypt(plainBytes: ByteArray): ByteArray {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
            val enc = cipher.doFinal(plainBytes)
            val out = ByteArray(1 + iv.size + enc.size)
            out[0] = 1
            System.arraycopy(iv, 0, out, 1, iv.size)
            System.arraycopy(enc, 0, out, 1 + iv.size, enc.size)
            return out
        }

        override fun decrypt(payload: ByteArray): ByteArray {
            val iv = payload.copyOfRange(1, 13)
            val enc = payload.copyOfRange(13, payload.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
            return cipher.doFinal(enc)
        }
    }

    @Test
    fun stressTest250TabsPersistencePreservesActiveTabAndFiltersPrivateAndMalformed() {
        val t0 = System.nanoTime()
        val candidates = ArrayList<PersistableTabCandidate>(260)

        // 220 normal web tabs + 20 private tabs + 10 home tabs + 10 dangerous/oversized tabs
        for (i in 0 until 220) {
            candidates.add(
                PersistableTabCandidate(
                    id = "tab_$i",
                    url = "https://site$i.example.com/path/page?id=$i",
                    title = "Tab #$i " + "x".repeat(200) + "\u0000\n\t",
                    isPrivate = false,
                    isHomePage = false
                )
            )
        }
        for (i in 0 until 20) {
            candidates.add(
                PersistableTabCandidate(
                    id = "priv_$i",
                    url = "https://secret$i.example.com",
                    title = "Private $i",
                    isPrivate = true,
                    isHomePage = false
                )
            )
        }
        for (i in 0 until 10) {
            candidates.add(
                PersistableTabCandidate(
                    id = "home_$i",
                    url = "",
                    title = "New tab",
                    isPrivate = false,
                    isHomePage = true
                )
            )
        }
        candidates.add(PersistableTabCandidate("bad_js", "javascript:alert(1)", "XSS", false, false))
        candidates.add(PersistableTabCandidate("bad_file", "file:///etc/passwd", "File", false, false))
        candidates.add(PersistableTabCandidate("bad_huge", "https://example.com/" + "a".repeat(5000), "Huge", false, false))

        // Active tab is tab #205 (well past 100 and past MAX_SAVED_TABS=150)
        val (saved, activeIdx) = SessionRestorePolicy.filterPersistableTabs(candidates, activeTabId = "tab_205")
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000L

        assertEquals(SessionRestorePolicy.MAX_SAVED_TABS, saved.size)
        assertTrue("Active tab #205 must be retained inside persisted window", saved[activeIdx].url.contains("site205.example.com"))
        assertTrue("All titles must be bounded to MAX_TITLE_LENGTH", saved.all { it.title.length <= SessionRestorePolicy.MAX_TITLE_LENGTH })
        assertTrue("No private tab may ever leak into saved session", saved.none { it.url.contains("secret") })
        assertTrue("No dangerous scheme may leak into saved session", saved.none { it.url.startsWith("javascript:") || it.url.startsWith("file:") })

        // Round-trip through sanitizeRestoredTabs
        val (restored, restoredActive) = SessionRestorePolicy.sanitizeRestoredTabs(saved, activeIdx)
        assertEquals(saved.size, restored.size)
        assertEquals(activeIdx, restoredActive)
        println("[STRESS] 253 tabs filtered+sanitized -> ${restored.size} persisted (active=$restoredActive) in ${elapsedMs}ms")
        assertTrue("250+ tab persistence must stay fast (<500ms)", elapsedMs < 500L)
    }

    @Test
    fun stressTestPasswordVaultWith250EntriesAndMassiveUnusualPayloads() {
        val dir = tempFolder.newFolder("vault_stress")
        val crypto = InMemoryAesGcmCrypto()
        val pm = PasswordManager(dir, crypto)

        val t0 = System.nanoTime()
        // Bulk import 240 credentials via Chrome CSV importer
        val csv = StringBuilder("name,url,username,password\n")
        for (i in 0 until 240) {
            csv.append("Service $i,https://service$i.example.com/login,user_$i@example.com,P@ssw0rd_${i}_!#\$%^&*()\n")
        }
        val importRes = pm.importCsv(ByteArrayInputStream(csv.toString().toByteArray(Charsets.UTF_8)))
        assertEquals(240, importRes.imported)

        // Add extreme unusual payloads: 10KB username, 20KB password, JSON/SQLi/XSS/emoji/RTL/control chars
        val hugeUser = "u_🔐🇮🇳_مرحبا_" + "A".repeat(10_000)
        val hugePass = "{\"p\":\"\\\"\\\\\n\t\r'}' OR 1=1;--<script>alert(1)</script>🚀" + "Z".repeat(20_000)
        val extreme = pm.addOrUpdate(
            siteName = "Extreme Payload Site 💥",
            url = "https://extreme.example.com/auth?next=/dashboard&x=1",
            username = hugeUser,
            password = hugePass
        )
        assertNotNull(extreme.id)
        assertEquals(241, pm.count())

        // Reload from encrypted AES-256-GCM file into a brand-new PasswordManager instance
        val pmReloaded = PasswordManager(dir, crypto)
        val matches = pmReloaded.search("extreme.example.com")
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000L

        assertEquals(1, matches.size)
        assertEquals(hugeUser, matches.first().username)
        assertEquals(hugePass, matches.first().password)
        assertEquals(241, pmReloaded.count())
        assertEquals(VaultHealth.HEALTHY, pmReloaded.vaultHealth)

        val vaultKb = (dir.listFiles()?.firstOrNull { it.name == "botova_passwords.enc" }?.length() ?: 0L) / 1024L
        println("[STRESS] 241 encrypted credentials + 30KB extreme payload -> ${vaultKb}KB AES-GCM file, round-trip in ${elapsedMs}ms")
        assertTrue("240+ credential encrypt+reload should finish under 3000ms", elapsedMs < 3000L)
    }

    @Test
    fun stressTestSearchAndOmnibarWith50KBQueriesAndAdversarialPayloads() {
        val t0 = System.nanoTime()
        val provider = SearchProviderRegistry.builtInById("google")!!

        // 50,000-character search query must cap cleanly to MAX_RAW_QUERY_LENGTH without OOM or hang
        val hugeQuery = "botova stress query 🔍 " + "loremipsum ".repeat(5_000)
        val action = AddressInputClassifier.classify(hugeQuery)
        assertTrue(action is AddressInputAction.Search)
        val searchUrl = SearchUrlBuilder.buildUrl(provider, (action as AddressInputAction.Search).query)
        assertNotNull(searchUrl)
        assertTrue(searchUrl!!.startsWith("https://"))
        assertTrue(searchUrl.length <= SearchUrlBuilder.MAX_RAW_QUERY_LENGTH * 3 + 256)

        // Adversarial schemes & malformed inputs must NEVER classify as Navigate
        val adversarial = listOf(
            "javascript:alert(document.cookie)",
            "JAVASCRIPT:void(0)",
            "data:text/html,<script>alert(1)</script>",
            "file:///data/data/com.botova.browser/files/botova_passwords.enc",
            "intent://scan/#Intent;scheme=zxing;end",
            "content://com.android.contacts/data",
            "blob:https://example.com/1234",
            "a.".repeat(150) + "com",
            "user@example.com",
            "999.999.999.999",
            "%25%00%FF".repeat(400),
            "🚀".repeat(3000)
        )
        repeat(40) {
            for (payload in adversarial) {
                val classified = AddressInputClassifier.classify(payload)
                assertFalse("Adversarial payload must not navigate directly: ${payload.take(40)}", classified is AddressInputAction.Navigate)
                if (classified is AddressInputAction.Search) {
                    val built = SearchUrlBuilder.buildUrl(provider, classified.query)
                    assertNotNull(built)
                    assertTrue(built!!.startsWith("https://"))
                }
            }
        }
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
        println("[STRESS] 50KB query + 480 adversarial omnibar/search payloads classified & built in ${elapsedMs}ms")
        assertTrue("Omnibar/search stress test must complete under 1000ms", elapsedMs < 1000L)
    }

    @Test
    fun stressTestShortcutsWithExtremeTitlesUrlsAnd50ItemsAcrossAllStyles() {
        val hugeTitle = "🔥\u0000\n\t" + "VeryLongShortcutTitle".repeat(200)
        val hugeUrl = "example.com/" + "segment/".repeat(500)
        val normUrl = ShortcutPolicy.normalizeUrl(hugeUrl)
        val cleanTitle = ShortcutPolicy.sanitizeTitle(hugeTitle, normUrl)

        assertTrue(normUrl.startsWith("https://"))
        assertTrue(normUrl.length <= ShortcutPolicy.MAX_URL_LENGTH + 8)
        assertTrue(cleanTitle.length <= ShortcutPolicy.MAX_TITLE_LENGTH)
        assertFalse(cleanTitle.contains('\u0000'))
        assertFalse(cleanTitle.contains('\n'))

        ShortcutStyle.values().forEach { style ->
            for (idx in 0 until 50) {
                val (x, y) = ShortcutPolicy.gridPositionForIndex(idx, style, 0.65f)
                assertTrue("x out of bounds for $style[$idx]: $x", x in 0.08f..0.92f)
                assertTrue("y out of bounds for $style[$idx]: $y", y in 0.06f..0.92f)
            }
        }
    }
}
