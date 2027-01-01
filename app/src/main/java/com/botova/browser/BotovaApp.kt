package com.botova.browser

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import java.io.File
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class BotovaApp : Application() {
    @Volatile
    var isMainProcessInitialized: Boolean = false
        private set

    @Volatile
    var currentActivityRef: WeakReference<Activity>? = null
        private set

    @Volatile
    private var pendingAppIcon: AppIconOption? = null
    private var startedActivityCount: Int = 0

    lateinit var prefs: PrefsManager
        private set
    @Volatile
    private var _geckoRuntime: GeckoRuntime? = null
    @Volatile
    private var _geckoWebExecutor: org.mozilla.geckoview.GeckoWebExecutor? = null
    @Volatile
    private var pendingSpeculativeOrigin: String? = null
    private val runtimeBootScheduled = AtomicBoolean(false)

    val geckoRuntime: GeckoRuntime
        get() = ensureGeckoRuntime()

    fun isGeckoReady(): Boolean = _geckoRuntime != null
    lateinit var adBlockSync: AdBlockSyncManager
        private set
    lateinit var extensionManager: ExtensionManager
        private set
    lateinit var shieldBridge: ShieldBridge
        private set
    lateinit var nsfwGuardBridge: NsfwGuardBridge
        private set
    lateinit var tabManager: TabManager
        private set
    val passwordManager: PasswordManager by lazy { PasswordManager(this) }

    val installedExtensionsCache = ConcurrentHashMap<String, WebExtension>()
    val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate() {
        super.onCreate()
        if (!isMainProcess()) return

        instance = this
        installCrashLogger()
        registerForegroundActivityTracker()

        prefs = PrefsManager(this)
        UpdateScheduler.ensureScheduled(this)
        UiKit.syncTheme(this, prefs)

        // Zero GeckoRuntime / libxul work in Application.onCreate() so MainActivity draws
        // Frame 1 immediately (Search bar, Engine switcher, Shortcuts, Clock are interactive
        // right away while GeckoRuntime warms up on post-Frame-1 idle or first navigation).
        nsfwGuardBridge = NsfwGuardBridge(::ensureGeckoRuntime, prefs)
        shieldBridge = ShieldBridge(::ensureGeckoRuntime, prefs)
        adBlockSync = AdBlockSyncManager(this, prefs)
        extensionManager = ExtensionManager(this)
        adBlockSync.addListener { _, domains ->
            if (domains != null) {
                shieldBridge.pushDomains(domains)
            }
        }
        tabManager = TabManager(::ensureGeckoRuntime, prefs, this)
        isMainProcessInitialized = true
    }

    @Synchronized
    fun ensureGeckoRuntime(): GeckoRuntime {
        _geckoRuntime?.let { return it }

        val contentBlocking = buildContentBlockingSettings()
        val doh = prefs.resolveDohConfig()
        val settingsBuilder = GeckoRuntimeSettings.Builder()
            .contentBlocking(contentBlocking)
            .javaScriptEnabled(prefs.jsEnabled)
            .preferredColorScheme(resolveGeckoColorScheme())
            .locales(resolvePreferredLocales())
            .allowInsecureConnections(
                if (prefs.httpsOnly) GeckoRuntimeSettings.HTTPS_ONLY
                else GeckoRuntimeSettings.ALLOW_ALL
            )
            .globalPrivacyControlEnabled(isStrictPrivacyPreset())
            .aboutConfigEnabled(false)
            .consoleOutput(false)
            .remoteDebuggingEnabled(false)
            // Prevent surprise zoom when focusing inputs or double-tapping page content.
            // Pinch-to-zoom remains available to the user.
            .inputAutoZoomEnabled(false)
            .doubleTapZoomingEnabled(false)
            .automaticFontSizeAdjustment(true)
        if (doh.enabled) {
            settingsBuilder.trustedRecursiveResolverMode(doh.mode)
            settingsBuilder.trustedRecursiveResolverUri(doh.uri)
        } else {
            settingsBuilder.trustedRecursiveResolverMode(GeckoRuntimeSettings.TRR_MODE_OFF)
        }
        val runtimeSettings = settingsBuilder.build()
        applyFingerprintProtection(runtimeSettings)

        val created = GeckoRuntime.create(this, runtimeSettings)
        // GeckoView 150+ no longer eagerly starts a child process at runtime creation.
        // Warm it now, after the first frame / idle callback, so the first navigation does not pay that startup cost.
        created.warmUp()
        created.webExtensionController.setPromptDelegate(object : WebExtensionController.PromptDelegate {
            override fun onInstallPromptRequest(
                extension: WebExtension,
                permissions: Array<out String>,
                origins: Array<out String>,
                dataCollectionPermissions: Array<out String>
            ): GeckoResult<WebExtension.PermissionPromptResponse> {
                val result = GeckoResult<WebExtension.PermissionPromptResponse>()
                showExtensionInstallConsent(extension, permissions, origins, dataCollectionPermissions, result)
                return result
            }

            override fun onUpdatePrompt(
                extension: WebExtension,
                permissions: Array<out String>,
                origins: Array<out String>,
                dataCollectionPermissions: Array<out String>
            ): GeckoResult<AllowOrDeny> {
                val result = GeckoResult<AllowOrDeny>()
                showExtensionPermissionChangeConsent(
                    title = "Update extension permissions?",
                    subtitle = "${extension.metaData.name?.takeIf { it.isNotBlank() } ?: extension.id} is requesting additional access.",
                    permissions = permissions,
                    origins = origins,
                    dataCollectionPermissions = dataCollectionPermissions,
                    positiveLabel = "Allow update",
                    result = result
                )
                return result
            }

            override fun onOptionalPrompt(
                extension: WebExtension,
                permissions: Array<out String>,
                origins: Array<out String>,
                dataCollectionPermissions: Array<out String>
            ): GeckoResult<AllowOrDeny> {
                val result = GeckoResult<AllowOrDeny>()
                showExtensionPermissionChangeConsent(
                    title = "Allow optional permissions?",
                    subtitle = "${extension.metaData.name?.takeIf { it.isNotBlank() } ?: extension.id} is requesting optional access.",
                    permissions = permissions,
                    origins = origins,
                    dataCollectionPermissions = dataCollectionPermissions,
                    positiveLabel = "Allow",
                    result = result
                )
                return result
            }
        })
        _geckoWebExecutor = org.mozilla.geckoview.GeckoWebExecutor(created)
        _geckoRuntime = created
        applyNetworkPrivacyPrefs(created)
        // A first-touch hint may arrive before GeckoRuntime exists. Drain only after
        // the runtime and executor are ready; never boot Gecko from ACTION_DOWN.
        pendingSpeculativeOrigin?.also { origin ->
            pendingSpeculativeOrigin = null
            if (!prefs.privateSearchMode && tabManager.getActiveTab()?.isPrivate != true) {
                runCatching { _geckoWebExecutor?.speculativeConnect(origin) }
            }
        }

        if (runtimeBootScheduled.compareAndSet(false, true)) {
            mainHandler.post {
                nsfwGuardBridge.install()
                shieldBridge.install()
                adBlockSync.loadInitialAsync { domains ->
                    shieldBridge.pushDomains(domains)
                }
            }
        }
        return created
    }

    private fun registerForegroundActivityTracker() {
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                currentActivityRef = WeakReference(activity)
            }
            override fun onActivityPaused(activity: Activity) {
                if (currentActivityRef?.get() === activity) {
                    currentActivityRef = null
                }
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                if (currentActivityRef?.get() == null) currentActivityRef = WeakReference(activity)
            }
            override fun onActivityStarted(activity: Activity) {
                startedActivityCount++
            }
            override fun onActivityStopped(activity: Activity) {
                startedActivityCount = (startedActivityCount - 1).coerceAtLeast(0)
                if (startedActivityCount == 0 && !activity.isChangingConfigurations) {
                    // The app left the foreground (Home, Recents swipe, or kill): wipe history
                    // now, because Android may skip onDestroy when the task is swiped or killed.
                    clearHistoryOnExitIfNeeded()
                    applyPendingAppIconIfNeeded()
                }
            }
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {
                if (currentActivityRef?.get() === activity) currentActivityRef = null
                if (activity.isFinishing && !activity.isChangingConfigurations) {
                    clearHistoryOnExitIfNeeded()
                }
            }
        })
    }

    private fun showExtensionInstallConsent(
        extension: WebExtension,
        permissions: Array<out String>,
        origins: Array<out String>,
        dataCollectionPermissions: Array<out String>,
        result: GeckoResult<WebExtension.PermissionPromptResponse>
    ) {
        val completed = AtomicBoolean(false)
        fun completeOnce(resp: WebExtension.PermissionPromptResponse) {
            if (completed.compareAndSet(false, true)) {
                result.complete(resp)
            }
        }

        mainHandler.post {
            val activity = currentActivityRef?.get()
            if (activity == null || activity.isFinishing || activity.isDestroyed) {
                // Fail-closed when no foreground UI can obtain explicit user consent
                completeOnce(WebExtension.PermissionPromptResponse(false, false, false))
                return@post
            }

            val extName = extension.metaData.name?.takeIf { it.isNotBlank() } ?: extension.id
            val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            box.addView(UiKit.label(activity, "Extension: $extName", 13f, UiKit.TEXT_PRIMARY, bold = true))
            box.addView(UiKit.label(activity, "ID: ${extension.id}", 11f, UiKit.TEXT_MUTED))
            box.addView(UiKit.spacer(activity, 10))

            appendPermissionSummary(activity, box, permissions, origins, dataCollectionPermissions)

            box.addView(UiKit.spacer(activity, 10))
            val privateCheck = CheckBox(activity).apply {
                text = "Allow in Private Browsing tabs"
                isChecked = false
                setTextColor(UiKit.TEXT_PRIMARY)
                textSize = 12.5f
            }
            box.addView(privateCheck)

            val scroll = ScrollView(activity).apply { addView(box) }
            val dialog = UiKit.showModalDialog(
                context = activity,
                title = "Install extension?",
                content = scroll,
                positiveText = "Install",
                negativeText = "Cancel",
                accentColor = prefs.accent.hex,
                onPositive = {
                    completeOnce(
                        WebExtension.PermissionPromptResponse(
                            true,
                            privateCheck.isChecked,
                            false
                        )
                    )
                }
            )
            dialog.setOnDismissListener {
                completeOnce(WebExtension.PermissionPromptResponse(false, false, false))
            }
        }
    }

    private fun showExtensionPermissionChangeConsent(
        title: String,
        subtitle: String,
        permissions: Array<out String>,
        origins: Array<out String>,
        dataCollectionPermissions: Array<out String>,
        positiveLabel: String,
        result: GeckoResult<AllowOrDeny>
    ) {
        val completed = AtomicBoolean(false)
        fun completeOnce(decision: AllowOrDeny) {
            if (completed.compareAndSet(false, true)) {
                result.complete(decision)
            }
        }

        mainHandler.post {
            val activity = currentActivityRef?.get()
            if (activity == null || activity.isFinishing || activity.isDestroyed) {
                completeOnce(AllowOrDeny.DENY)
                return@post
            }
            val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            box.addView(UiKit.label(activity, subtitle, 12.5f, UiKit.TEXT_SECONDARY))
            box.addView(UiKit.spacer(activity, 10))
            appendPermissionSummary(activity, box, permissions, origins, dataCollectionPermissions)

            val scroll = ScrollView(activity).apply { addView(box) }
            val dialog = UiKit.showModalDialog(
                context = activity,
                title = title,
                content = scroll,
                positiveText = positiveLabel,
                negativeText = "Deny",
                accentColor = prefs.accent.hex,
                onPositive = { completeOnce(AllowOrDeny.ALLOW) }
            )
            dialog.setOnDismissListener {
                completeOnce(AllowOrDeny.DENY)
            }
        }
    }

    private fun appendPermissionSummary(
        context: Context,
        container: LinearLayout,
        permissions: Array<out String>,
        origins: Array<out String>,
        dataCollectionPermissions: Array<out String>
    ) {
        val cleanPerms = permissions.filter { it.isNotBlank() }
        val cleanOrigins = origins.filter { it.isNotBlank() }
        val cleanData = dataCollectionPermissions.filter { it.isNotBlank() }

        if (cleanPerms.isEmpty() && cleanOrigins.isEmpty() && cleanData.isEmpty()) {
            container.addView(UiKit.label(context, "No special browser permissions requested.", 12f, UiKit.TEXT_SECONDARY))
            return
        }

        if (cleanPerms.isNotEmpty()) {
            container.addView(UiKit.label(context, "Requested permissions:", 12f, UiKit.TEXT_PRIMARY, bold = true))
            cleanPerms.forEach { p ->
                container.addView(UiKit.label(context, "• $p", 11.5f, UiKit.TEXT_SECONDARY))
            }
            container.addView(UiKit.spacer(context, 8))
        }

        if (cleanOrigins.isNotEmpty()) {
            container.addView(UiKit.label(context, "Site access (${cleanOrigins.size}):", 12f, UiKit.TEXT_PRIMARY, bold = true))
            cleanOrigins.take(12).forEach { o ->
                container.addView(UiKit.label(context, "• $o", 11.5f, UiKit.TEXT_SECONDARY))
            }
            if (cleanOrigins.size > 12) {
                container.addView(UiKit.label(context, "• +${cleanOrigins.size - 12} more sites", 11.5f, UiKit.TEXT_MUTED))
            }
            container.addView(UiKit.spacer(context, 8))
        }

        if (cleanData.isNotEmpty()) {
            container.addView(UiKit.label(context, "Data collection permissions:", 12f, UiKit.COLOR_WARN, bold = true))
            cleanData.forEach { d ->
                container.addView(UiKit.label(context, "• $d", 11.5f, UiKit.TEXT_SECONDARY))
            }
        }
    }

    private fun resolveGeckoColorScheme(): Int {
        if (prefs.forcedDark) return GeckoRuntimeSettings.COLOR_SCHEME_DARK
        return when (prefs.themeMode) {
            ThemeMode.DARK_ONLY -> GeckoRuntimeSettings.COLOR_SCHEME_DARK
            ThemeMode.LIGHT_ONLY -> GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
            ThemeMode.SYSTEM -> GeckoRuntimeSettings.COLOR_SCHEME_SYSTEM
        }
    }

    private fun resolvePreferredLocales(): Array<String> {
        val configured = resources.configuration.locales
        val result = mutableListOf<String>()
        for (index in 0 until configured.size()) {
            val tag = configured[index].toLanguageTag()
            if (tag.isNotBlank() && tag != "und") result += tag
        }
        if (result.isEmpty()) result += java.util.Locale.getDefault().toLanguageTag()
        if (result.none { it.startsWith("en", ignoreCase = true) }) result += "en-US"
        return result.distinct().toTypedArray()
    }

    private fun isStrictPrivacyPreset(): Boolean =
        prefs.selectedPresetId == "privacy" || prefs.selectedPresetId == "family"

    private fun buildContentBlockingSettings(): ContentBlocking.Settings {
        val strict = isStrictPrivacyPreset()
        val policy = prefs.cookiePolicy
        return ContentBlocking.Settings.Builder()
            .antiTracking(if (strict) ContentBlocking.AntiTracking.STRICT else ContentBlocking.AntiTracking.DEFAULT)
            .safeBrowsing(ContentBlocking.SafeBrowsing.DEFAULT)
            .cookieBehavior(policy.geckoBehavior)
            .enhancedTrackingProtectionLevel(if (strict) ContentBlocking.EtpLevel.STRICT else ContentBlocking.EtpLevel.DEFAULT)
            .strictSocialTrackingProtection(strict)
            .cookiePurging(CookiePolicy.cookiePurgingForPreset(prefs.selectedPresetId, policy))
            .build()
    }

    private fun applyFingerprintProtection(settings: GeckoRuntimeSettings) {
        val enabled = prefs.fingerprintProtection
        settings.setFingerprintingProtection(enabled)
        settings.setFingerprintingProtectionPrivateBrowsing(enabled)
        settings.setFingerprintingProtectionOverrides(FingerprintProtectionPolicy.overridesFor(enabled))
        settings.setFdlibmMathEnabled(enabled)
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
                if (::prefs.isInitialized && prefs.clearHistoryOnExit) prefs.clearHistory()
            } catch (_: Exception) {}
            try {
                File(filesDir, "last_crash.txt").writeText(
                    "Thread: ${thread.name}\n${throwable.stackTraceToString()}"
                )
            } catch (_: Exception) {}
            prev?.uncaughtException(thread, throwable)
        }
    }

    fun applyRuntimePrivacySettings() {
        if (!isGeckoReady()) return
        UiKit.syncTheme(this, prefs)
        val settings = geckoRuntime.settings
        settings.javaScriptEnabled = prefs.jsEnabled
        settings.preferredColorScheme = resolveGeckoColorScheme()
        settings.locales = resolvePreferredLocales()
        settings.allowInsecureConnections =
            if (prefs.httpsOnly) GeckoRuntimeSettings.HTTPS_ONLY
            else GeckoRuntimeSettings.ALLOW_ALL
        val doh = prefs.resolveDohConfig()
        NetworkPrivacyPolicy.applyRuntimeSettings(geckoRuntime, doh)
        applyNetworkPrivacyPrefs(geckoRuntime)
        val strict = isStrictPrivacyPreset()
        settings.setGlobalPrivacyControl(strict)
        val policy = prefs.cookiePolicy
        settings.contentBlocking.setAntiTracking(
            if (strict) ContentBlocking.AntiTracking.STRICT else ContentBlocking.AntiTracking.DEFAULT
        )
        settings.contentBlocking.setSafeBrowsing(ContentBlocking.SafeBrowsing.DEFAULT)
        settings.contentBlocking.cookieBehavior = policy.geckoBehavior
        settings.contentBlocking.enhancedTrackingProtectionLevel =
            if (strict) ContentBlocking.EtpLevel.STRICT else ContentBlocking.EtpLevel.DEFAULT
        settings.contentBlocking.strictSocialTrackingProtection = strict
        settings.contentBlocking.cookiePurging =
            CookiePolicy.cookiePurgingForPreset(prefs.selectedPresetId, policy)
        applyFingerprintProtection(settings)
        if (::nsfwGuardBridge.isInitialized) {
            nsfwGuardBridge.pushState()
        }
    }

    /**
     * Warm a likely next origin through Gecko's own network stack so its DNS/TCP/TLS
     * connection can be reused by the subsequent GeckoSession navigation.
     *
     * This is deliberately origin-only: no page is fetched, no cookies are sent, and
     * private browsing contexts never trigger speculative network activity.
     */
    @Synchronized
    fun speculativeConnect(rawUrl: String) {
        if (prefs.privateSearchMode || tabManager.getActiveTab()?.isPrivate == true) return
        val uri = try {
            java.net.URI(rawUrl.trim())
        } catch (_: Exception) {
            return
        }
        val scheme = uri.scheme?.lowercase()
        if ((scheme != "http" && scheme != "https") || uri.host.isNullOrBlank()) return
        val safeOrigin = try {
            java.net.URI(scheme, null, uri.host, uri.port, null, null, null).toASCIIString()
        } catch (_: Exception) {
            return
        }
        val executor = _geckoWebExecutor
        if (executor == null) {
            // Keep only the latest likely destination. The actual navigation can
            // initialize Gecko normally; this hint must not trigger startup itself.
            pendingSpeculativeOrigin = safeOrigin
            return
        }
        runCatching { executor.speculativeConnect(safeOrigin) }
    }

    fun applyNetworkPrivacyPrefs(runtime: GeckoRuntime? = _geckoRuntime) {
        val rt = runtime ?: return
        NetworkPrivacyPolicy.applyRuntimePrefs(rt, prefs.echEnabled, prefs.webrtcLeakProtection)
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (!isMainProcessInitialized) return
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            tabManager.hibernateBackgroundTabs()
        }
    }


    fun clearHistoryOnExitIfNeeded() {
        try {
            if (::prefs.isInitialized && prefs.clearHistoryOnExit) prefs.clearHistory()
        } catch (_: Exception) {}
    }

    fun scheduleAppIconSwitch(chosen: AppIconOption) {
        pendingAppIcon = chosen
    }

    private fun applyPendingAppIconIfNeeded() {
        val chosen = pendingAppIcon ?: return
        pendingAppIcon = null
        val pm = packageManager
        val pkg = packageName
        // Always enable the chosen launcher alias first so Android never sees 0 enabled launchers.
        try {
            val targetComp = ComponentName(pkg, chosen.aliasName)
            if (pm.getComponentEnabledSetting(targetComp) != PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
                pm.setComponentEnabledSetting(
                    targetComp,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
        } catch (_: Exception) {}
        AppIconOption.values().forEach { opt ->
            if (opt == chosen) return@forEach
            try {
                val comp = ComponentName(pkg, opt.aliasName)
                if (pm.getComponentEnabledSetting(comp) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                    pm.setComponentEnabledSetting(
                        comp,
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP
                    )
                }
            } catch (_: Exception) {}
        }
    }

    companion object {
        lateinit var instance: BotovaApp
            private set
    }
}
