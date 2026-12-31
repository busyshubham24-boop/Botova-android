package com.botova.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UserAgentPolicyTest {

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
    fun userAgentIsPinnedToEngineVersion() {
        assertEquals("162.0", UserAgentPolicy.ENGINE_VERSION)
        listOf(UserAgentPolicy.STANDARD_MOBILE_UA, UserAgentPolicy.STANDARD_DESKTOP_UA).forEach { ua ->
            assertTrue("UA must start with the standard Firefox token: $ua", ua.startsWith("Mozilla/5.0 ("))
            assertTrue(
                "UA must pin rv: to the engine version: $ua",
                ua.contains("; rv:${UserAgentPolicy.ENGINE_VERSION}) Gecko/")
            )
            assertTrue(
                "UA must pin Firefox/ to the engine version: $ua",
                ua.endsWith(" Firefox/${UserAgentPolicy.ENGINE_VERSION}")
            )
        }
    }

    @Test
    fun engineVersionMatchesBundledGeckoView() {
        val gradle = repoFile("build.gradle.kts").readText()
        val match = Regex("""geckoview-arm64-v8a:(\d+)\.""").find(gradle)
        assertTrue("GeckoView dependency not found in build.gradle.kts", match != null)
        val major = match!!.groupValues[1]
        assertTrue(
            "User agent must pin the bundled GeckoView major version $major",
            UserAgentPolicy.ENGINE_VERSION.startsWith("$major.")
        )
    }

    @Test
    fun mobileUserAgentMatchesAndroidFirefoxFormat() {
        val ua = UserAgentPolicy.resolveUserAgent(desktopMode = false)
        assertTrue(ua.contains("Android 16; Mobile;"))
        assertTrue(ua.endsWith("Gecko/${UserAgentPolicy.ENGINE_VERSION} Firefox/${UserAgentPolicy.ENGINE_VERSION}"))
    }

    @Test
    fun desktopUserAgentMatchesDesktopFirefoxFormat() {
        val ua = UserAgentPolicy.resolveUserAgent(desktopMode = true)
        assertTrue(ua.contains("X11; Linux x86_64"))
        assertTrue(ua.endsWith("Gecko/20100101 Firefox/${UserAgentPolicy.ENGINE_VERSION}"))
    }
}
