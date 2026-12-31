package com.botova.browser

/**
 * Pinned user agent for the bundled GeckoView engine.
 *
 * Keep [ENGINE_VERSION] equal to the GeckoView/Firefox version in app/build.gradle.kts,
 * so the user agent never ages past the engine. FPP user-agent targets stay off because
 * this policy sets the user agent itself for both HTTP and JavaScript.
 *
 * Desktop mode sends a desktop Firefox user agent and desktop viewport. It does not
 * hide the phone: maxTouchPoints, screen size, and other device signals stay as they are.
 */
object UserAgentPolicy {
    const val ENGINE_VERSION = "162.0"

    const val STANDARD_MOBILE_UA =
        "Mozilla/5.0 (Android 16; Mobile; rv:$ENGINE_VERSION) Gecko/$ENGINE_VERSION Firefox/$ENGINE_VERSION"

    const val STANDARD_DESKTOP_UA =
        "Mozilla/5.0 (X11; Linux x86_64; rv:$ENGINE_VERSION) Gecko/20100101 Firefox/$ENGINE_VERSION"

    fun resolveUserAgent(desktopMode: Boolean): String =
        if (desktopMode) STANDARD_DESKTOP_UA else STANDARD_MOBILE_UA
}
