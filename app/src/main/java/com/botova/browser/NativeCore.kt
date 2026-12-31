package com.botova.browser

/**
 * JNI wrapper around libbotova_core.so (Rust + C native engine).
 */
object NativeCore {
    @Volatile
    var isLoaded: Boolean = false
        private set

    init {
        try {
            System.loadLibrary("botova_core")
            isLoaded = true
        } catch (_: UnsatisfiedLinkError) {
            isLoaded = false
        }
    }

    external fun parseAndLoadHosts(rawText: String, maxCap: Int): String
    external fun isBlockedHost(host: String): Boolean
    external fun stripUrlParams(url: String): String
    external fun domainCount(): Int
    external fun clearDomains()
    external fun dohPresetUrl(preset: String): String
    external fun validateDohUrl(url: String): Boolean
}
