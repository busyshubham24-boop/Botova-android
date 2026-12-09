package com.botova.browser

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Process
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class BotovaApp : Application() {
    @Volatile
    var isMainProcessInitialized: Boolean = false
        private set

    lateinit var prefs: PrefsManager
        private set
    lateinit var geckoRuntime: GeckoRuntime
        private set
    lateinit var adBlockSync: AdBlockSyncManager
        private set
    lateinit var shieldBridge: ShieldBridge
        private set
    lateinit var nsfwGuardBridge: NsfwGuardBridge
        private set
    lateinit var tabManager: TabManager
        private set
    lateinit var passwordManager: PasswordManager
        private set

    val installedExtensionsCache = ConcurrentHashMap<String, WebExtension>()

    override fun onCreate() {
        super.onCreate()
        if (!isMainProcess()) return

        instance = this
        installCrashLogger()

        prefs = PrefsManager(this)
        passwordManager = PasswordManager(this)
        UiKit.syncTheme(this, prefs)

        val contentBlocking = ContentBlocking.Settings.Builder()
            .antiTracking(ContentBlocking.AntiTracking.STRICT)
            .safeBrowsing(ContentBlocking.SafeBrowsing.NONE)
            .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS)
            .enhancedTrackingProtectionLevel(ContentBlocking.EtpLevel.STRICT)
            .strictSocialTrackingProtection(true)
            .cookiePurging(true)
            .build()

        val runtimeSettings = GeckoRuntimeSettings.Builder()
            .contentBlocking(contentBlocking)
            .javaScriptEnabled(prefs.jsEnabled)
            .preferredColorScheme(resolveGeckoColorScheme())
            .allowInsecureConnections(
                if (prefs.httpsOnly) GeckoRuntimeSettings.HTTPS_ONLY
                else GeckoRuntimeSettings.ALLOW_ALL
            )
            .globalPrivacyControlEnabled(true)
            .aboutConfigEnabled(false)
            .consoleOutput(false)
            .remoteDebuggingEnabled(false)
            .automaticFontSizeAdjustment(true)
            .build()

        geckoRuntime = GeckoRuntime.create(this, runtimeSettings)
        applyRuntimePrivacySettings()

        geckoRuntime.webExtensionController.setPromptDelegate(object : WebExtensionController.PromptDelegate {
            override fun onInstallPromptRequest(
                extension: WebExtension,
                permissions: Array<out String>,
                origins: Array<out String>
            ): GeckoResult<WebExtension.PermissionPromptResponse>? {
                return GeckoResult.fromValue(
                    WebExtension.PermissionPromptResponse(true, true)
                )
            }
        })

        nsfwGuardBridge = NsfwGuardBridge(geckoRuntime, prefs)
        nsfwGuardBridge.install()

        shieldBridge = ShieldBridge(geckoRuntime, prefs)
        shieldBridge.install()

        adBlockSync = AdBlockSyncManager(this, prefs)
        adBlockSync.addListener { _, domains ->
            if (domains != null) {
                shieldBridge.pushDomains(domains)
            }
        }
        adBlockSync.loadInitialAsync { domains ->
            shieldBridge.pushDomains(domains)
        }

        tabManager = TabManager(geckoRuntime, prefs)
        isMainProcessInitialized = true
    }

    private fun resolveGeckoColorScheme(): Int {
        if (prefs.forcedDark) return GeckoRuntimeSettings.COLOR_SCHEME_DARK
        return when (prefs.themeMode) {
            ThemeMode.DARK_ONLY -> GeckoRuntimeSettings.COLOR_SCHEME_DARK
            ThemeMode.LIGHT_ONLY -> GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
            ThemeMode.SYSTEM -> GeckoRuntimeSettings.COLOR_SCHEME_SYSTEM
        }
    }

    private fun isMainProcess(): Boolean {
        val currentName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            getProcessName()
        } else {
            val pid = Process.myPid()
            val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            am?.runningAppProcesses?.firstOrNull { it.pid == pid }?.processName
        }
        return currentName == null || currentName == packageName
    }

    private fun installCrashLogger() {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                File(filesDir, "last_crash.txt").writeText(
                    "Thread: ${thread.name}\n${throwable.stackTraceToString()}"
                )
            } catch (_: Exception) {}
            prev?.uncaughtException(thread, throwable)
        }
    }

    fun applyRuntimePrivacySettings() {
        if (!::geckoRuntime.isInitialized) return
        UiKit.syncTheme(this, prefs)
        val settings = geckoRuntime.settings
        settings.javaScriptEnabled = prefs.jsEnabled
        settings.preferredColorScheme = resolveGeckoColorScheme()
        settings.allowInsecureConnections =
            if (prefs.httpsOnly) GeckoRuntimeSettings.HTTPS_ONLY
            else GeckoRuntimeSettings.ALLOW_ALL
        settings.contentBlocking.enhancedTrackingProtectionLevel = ContentBlocking.EtpLevel.STRICT
        settings.contentBlocking.cookieBehavior =
            ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS
        if (::nsfwGuardBridge.isInitialized) {
            nsfwGuardBridge.pushState()
        }
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (!isMainProcessInitialized) return
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            tabManager.hibernateBackgroundTabs()
        }
    }

    companion object {
        lateinit var instance: BotovaApp
            private set
    }
}
