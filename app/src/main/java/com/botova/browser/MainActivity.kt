package com.botova.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.ContentValues
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.speech.RecognizerIntent
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.URLUtil
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebRequestError
import org.mozilla.geckoview.WebResponse
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : Activity() {

    companion object {
        private const val REQ_PICK_WALLPAPER = 4012
        private const val REQ_VOICE_SEARCH = 4013
        private const val REQ_VISUAL_GALLERY = 4014
        private const val REQ_VISUAL_CAMERA = 4015
        private const val REQ_WEB_FILE_UPLOAD = 4016
        private const val REQ_IMPORT_PASSWORDS_CSV = 4017
        private const val REQ_GECKO_ANDROID_PERMS = 4018
        private const val REQ_POST_NOTIFICATIONS = 4019
        private const val REQ_PICK_XPI = 4020
        private const val REQ_PICK_LAYOUT = 4021
        private const val REQ_SAVE_LAYOUT = 4022
        private const val MAX_LAYOUT_IMPORT_CHARS = 256 * 1024
    }

    private lateinit var app: BotovaApp
    private lateinit var activityRoot: FrameLayout
    private lateinit var rootLayout: LinearLayout
    private lateinit var overlayHost: FrameLayout
    private lateinit var findBar: LinearLayout
    private lateinit var findInput: EditText
    private lateinit var viewportContainer: FrameLayout
    private var _geckoView: GeckoView? = null
    private val geckoView: GeckoView
        get() = _geckoView ?: GeckoView(this).apply {
            visibility = View.GONE
            coverUntilFirstPaint(UiKit.BG_BASE)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            viewportContainer.addView(this, 0)
            _geckoView = this
        }
    private val pendingContentPermWaiters = HashMap<String, MutableList<GeckoResult<Int>>>()
    @Volatile
    private var googleAuthSessionDirty: Boolean = false
    private lateinit var restoreBarBtn: FrameLayout
    private lateinit var restoreDotInner: View
    private lateinit var homeOverlay: FrameLayout
    private lateinit var recordedPreviewOverlay: FrameLayout
    private lateinit var recordedPreviewImage: ImageView
    private lateinit var recordedPreviewTitle: TextView
    private lateinit var recordedPreviewUrl: TextView
    private lateinit var recordedPreviewStatus: TextView
    private lateinit var homeManager: HomeScreenManager
    private var _settingsController: ControlCenterDialog? = null
    private var pendingLayoutExportJson: String? = null
    private lateinit var extensionUi: ExtensionUiCoordinator
    private val settingsController: ControlCenterDialog
        get() = _settingsController ?: ControlCenterDialog(
            context = this,
            app = app,
            overlayHost = overlayHost,
            onThemeOrLayoutChanged = { applyFullThemeRefresh() },
            onForceDarkChanged = { applyForceDarkChange() },
            onNsfwChanged = { enabled -> handleNsfwToggle(enabled) },
            onEditHomeLayout = { enterHomeLayoutEditMode() },
            onPickCustomWallpaper = { onSaved -> launchWallpaperPicker(onSaved) },
            onOpenPresets = { showOnboarding(isFirstRun = false) },
            onOpenUrl = { url -> navigateInput(url) },
            onImportPasswordsCsv = { onDone -> launchPasswordCsvImporter(onDone) },
            onAddShortcutRequested = { onAdded -> showAddShortcutDialog(onAdded) },
            onPickXpiFile = { launchXpiPicker() },
            onOpenExtensionOptions = { url -> openExtensionUrlInNewTab(url) },
            onPickLayoutFile = { launchLayoutImporter() },
            onSaveLayoutFile = { json, name -> launchLayoutExporter(json, name) },
            onVisibilityChanged = { visible ->
                if (!app.prefs.settingsFloatingMode) {
                    AnimKit.setBackdropBlur(rootLayout, visible, 12f)
                } else {
                    AnimKit.setBackdropBlur(rootLayout, false)
                }
            }
        ).also { _settingsController = it }
    private val backNavTracker = BackNavigationTracker()
    private lateinit var downloadManager: BrowserDownloadManager
    private var pendingGoogleAuthPurge: Runnable? = null
    private lateinit var omnibarContainer: LinearLayout
    private lateinit var omnibarPrimaryRow: LinearLayout
    private lateinit var secondaryActionBar: LinearLayout
    private var lastToolbarLayoutKey: String = ""
    private var cachedToolbarPlanKey: String = ""
    private var cachedStructuralToolbarPlan: ToolbarLayoutPlan? = null
    private var cachedFocusedToolbarPlan: ToolbarLayoutPlan? = null
    private var _sideTabController: HomeSideTabController? = null
    private val sideTabController: HomeSideTabController
        get() = _sideTabController ?: HomeSideTabController(
            context = this,
            app = app,
            host = overlayHost,
            onNavigate = { url -> navigateInput(url) },
            onDataChanged = {
                homeManager.refresh(forceRebuild = true)
                updateChrome()
            }
        ).also { _sideTabController = it }
    private lateinit var addressPill: LinearLayout
    private lateinit var shieldIconView: ImageView
    private lateinit var urlInput: EditText
    private lateinit var hideBarBtn: ImageView
    private lateinit var progressBar: ProgressBar
    private lateinit var suggestionsPanel: LinearLayout
    private lateinit var clearRecentSearchesBtn: ImageView
    private var searchOverlayOpen = false
    private var searchPanelExitPending = false
    private var searchOverlayReturnUrl = ""
    private var suppressSearchOverlayWatcher = false
    private lateinit var suggestionsHeaderTv: TextView
    private lateinit var suggestionsEnginePill: TextView
    private lateinit var suggestionsListContainer: LinearLayout
    private val searchSuggestionClient = SearchSuggestionClient()

    private lateinit var backBtn: ImageView
    private lateinit var reloadBtn: ImageView
    private lateinit var homeBtn: ImageView
    private lateinit var bookmarkBtn: ImageView
    private lateinit var devToolsBtn: ImageView
    private lateinit var newTabBtn: ImageView
    private lateinit var tabCountBtn: TextView
    private lateinit var menuBtn: ImageView
    private lateinit var devToolsHost: FrameLayout
    private var _devToolsSheet: DevToolsSheet? = null
    private val devToolsSheet: DevToolsSheet
        get() = _devToolsSheet ?: DevToolsSheet(
            context = this,
            app = app,
            onClose = { updateChrome() },
            onSettingChanged = {
                app.tabManager.getActiveTab()?.let { requestTabReload(it) }
                updateChrome()
            },
            getCurrentHost = { extractHost(app.tabManager.getActiveTab()?.url ?: "") }
        ).also { sheet ->
            _devToolsSheet = sheet
            devToolsHost.removeAllViews()
            devToolsHost.addView(sheet.root)
        }

    private var lastScrollY: Int = 0
    private var pullRefreshingTabId: String? = null
    private var skipFirstResumeRefresh: Boolean = true
    private var isBarCompressed: Boolean = false
    private var isVideoFullscreen: Boolean = false
    private var pendingWallpaperCallback: (() -> Unit)? = null
    private var pendingPasswordImportCallback: (() -> Unit)? = null
    private var pendingVisualCallback: ((File, Bitmap) -> Unit)? = null
    private var pendingFilePromptResult: GeckoResult<GeckoSession.PromptDelegate.PromptResponse>? = null
    private var pendingFilePromptObj: GeckoSession.PromptDelegate.FilePrompt? = null
    private var pendingAndroidPermCallback: GeckoSession.PermissionDelegate.Callback? = null
    private var lastChromeIconKey: String = ""
    private var lastRecordedPreviewRenderKey: String = ""
    // A single worker keeps pixel scaling/JPEG encoding away from Gecko's UI callbacks.
    // Only one capture may be queued or processed at a time, avoiding bitmap pile-ups.
    private val thumbnailWorkInFlight = AtomicBoolean(false)
    private val thumbnailExecutor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "botova-thumbnail").apply { isDaemon = true }
    }

    @Suppress("DEPRECATION")
    private var backInvokedCallback: Any? = null
    private var progressTrickleAnim: android.animation.ObjectAnimator? = null
    private var pendingProgressValue: Int = 0
    private var lastProgressUiAtMs: Long = 0L
    private val progressUiRunnable = Runnable {
        if (!isFinishing && !isDestroyed) {
            val tab = app.tabManager.getActiveTab()
            if (tab != null && tab.isLoading && !tab.hasPaintedCurrentNavigation) {
                progressTrickleAnim?.cancel()
                progressBar.progress = pendingProgressValue.coerceIn(1, 99)
                progressBar.alpha = 1f
                progressBar.visibility = View.VISIBLE
                lastProgressUiAtMs = android.os.SystemClock.uptimeMillis()
            }
        }
    }
    private val networkStateHandler = Handler(Looper.getMainLooper())
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var pendingNetworkSync: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            splashScreen.setOnExitAnimationListener { splashView ->
                splashView.remove()
            }
        }
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val cb = android.window.OnBackInvokedCallback { handleBackNavigation() }
            backInvokedCallback = cb
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                cb
            )
        }
        app = BotovaApp.instance
        app.tabManager.setNetworkAvailable(isInternetAvailable())
        downloadManager = BrowserDownloadManager(this, app)
        UiKit.syncTheme(this, app.prefs)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(UiKit.BG_BASE))
        SlideNotice.bindActivityWindow(window)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        buildUi()
        if (app.prefs.layoutSafeMode) {
            rootLayout.post {
                if (!isFinishing && !isDestroyed) {
                    SlideNotice.show(this, "Safe Mode active: UI loaded with safe defaults", "shield")
                }
            }
        }
        if (savedInstanceState == null) {
            AnimKit.animateColdStartReveal(rootLayout)
        }
        applySystemBarColors()
        wireInsets()
        applyImmersiveMode()
        wireShieldCallbacks()

        app.extensionManager.onExtensionsChanged = {
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (::extensionUi.isInitialized) {
                    extensionUi.syncInstalledExtensions(force = true)
                    extensionUi.render()
                }
                updateChrome()
            }
        }
        val deferColdStartSession = ColdStartLaunchPolicy.shouldDeferSessionCreation(
            isGeckoReady = app.isGeckoReady(),
            allowDeferredBoot = true
        )
        val handledXpiAtLaunch = handleXpiIntent(intent)
        val incomingUrl = if (handledXpiAtLaunch) null else intent?.dataString
        if (app.tabManager.tabs.isEmpty()) {
            if (!incomingUrl.isNullOrBlank()) {
                app.tabManager.createTab(
                    url = incomingUrl,
                    isPrivate = false,
                    select = true,
                    delegateBinder = ::bindSessionDelegates,
                    deferSession = deferColdStartSession
                )
            } else {
                app.tabManager.restoreSavedTabs(
                    openFreshTab = app.prefs.newTabOnRestart,
                    delegateBinder = ::bindSessionDelegates,
                    deferSession = deferColdStartSession
                )
            }
        } else if (!incomingUrl.isNullOrBlank()) {
            app.tabManager.createTab(
                url = incomingUrl,
                isPrivate = false,
                select = true,
                delegateBinder = ::bindSessionDelegates,
                deferSession = deferColdStartSession
            )
        } else if (savedInstanceState == null && app.prefs.newTabOnRestart) {
            val active = app.tabManager.getActiveTab()
            if (active == null || !active.isHome) {
                app.tabManager.createTab(
                    url = "",
                    isPrivate = false,
                    select = true,
                    delegateBinder = ::bindSessionDelegates,
                    deferSession = deferColdStartSession
                )
            }
        }

        attachActiveTab(forceResume = true, animateKind = "none", allowDeferredBoot = deferColdStartSession)
        handleWidgetActionIntent(intent)

        if (!app.prefs.onboardingCompleted) {
            // Land directly on Home with clean Chrome-like defaults; presets remain available in Settings -> Power tools.
            app.prefs.onboardingCompleted = true
        }

        // Guarantee Frame 1 paints before GeckoRuntime.create() ever touches the UI thread.
        // Restored/incoming web tabs hydrate on the very next frame; Home tabs warm up calmly
        // after initial paint and stagger animations finish so cold start never stalls black.
        window.decorView.post {
            if (isFinishing || isDestroyed) return@post
            val active = app.tabManager.getActiveTab()
            if (active != null && !active.isHome && active.session == null) {
                rootLayout.post {
                    if (isFinishing || isDestroyed) return@post
                    attachActiveTab(forceResume = true, animateKind = "none", allowDeferredBoot = false)
                }
            } else {
                android.os.Looper.myQueue().addIdleHandler {
                    if (!isFinishing && !isDestroyed) {
                        val delayMs = ColdStartLaunchPolicy.postFrameWarmupDelayMs(isHome = true)
                        rootLayout.postDelayed({
                            if (isFinishing || isDestroyed) return@postDelayed
                            app.ensureGeckoRuntime()
                            val current = app.tabManager.getActiveTab()
                            if (current != null && current.isHome && current.session == null) {
                                app.tabManager.ensureSession(current, ::bindSessionDelegates)
                            }
                        }, delayMs)
                    }
                    false
                }
            }
        }
        rootLayout.postDelayed({
            if (isFinishing || isDestroyed) return@postDelayed
            app.adBlockSync.syncIfDue(force = false)
            extensionUi.syncInstalledExtensions()
            app.extensionManager.checkForUpdates(force = false)
            checkBotovaUpdates()
        }, 2800L)
    }

    private fun checkBotovaUpdates() {
        if (isFinishing || isDestroyed) return
        UpdateScheduler.ensureScheduled(this)
        GitHubUpdateManager.checkIfDueInBackground(this, app.prefs) { release ->
            if (isFinishing || isDestroyed) return@checkIfDueInBackground
            if (UpdateVersionPolicy.shouldAutoInstall(app.prefs.autoInstallUpdates, release)) {
                GitHubUpdateManager.autoDownloadAndInstall(this, release)
            } else {
                SlideNotice.show(
                    this,
                    "Botova ${release.displayVersion} available · Tap to update",
                    "download",
                    onClick = {
                        GitHubUpdateManager.showUpdateDialog(this, app, release) { url ->
                            app.tabManager.createTab(url = url, isPrivate = false, select = true, delegateBinder = ::bindSessionDelegates)
                            attachActiveTab(forceResume = true, animateKind = "create")
                        }
                    }
                )
            }
        }
    }

    private fun isLandscape(): Boolean =
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    override fun onConfigurationChanged(newConfig: Configuration) {
        lastToolbarLayoutKey = ""
        if (::omnibarPrimaryRow.isInitialized) {
            omnibarPrimaryRow.post { layoutAdaptiveOmnibar() }
        }
        super.onConfigurationChanged(newConfig)
        val landscape = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        applyImmersiveMode(landscapeOverride = landscape)
        if (landscape) {
            pendingGoogleAuthPurge?.let { rootLayout.removeCallbacks(it) }
        pendingGoogleAuthPurge = null
        SlideNotice.clearImmediate()
            val tab = app.tabManager.getActiveTab()
            if (!isVideoFullscreen && tab != null && !tab.isHome && !urlInput.isFocused) {
                if (!isBarCompressed) {
                    compressToolbar(force = true)
                } else {
                    restoreBarBtn.visibility = View.VISIBLE
                }
            }
        }
        viewportContainer.post { positionRestoreButton() }
        if (app.prefs.themeMode == ThemeMode.SYSTEM) {
            applyFullThemeRefresh()
        } else {
            homeManager.refresh(forceRebuild = true)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applyImmersiveMode()
        }
    }

    override fun onResume() {
        super.onResume()
        SlideNotice.bindActivityWindow(window)
        applyImmersiveMode()
        registerNetworkCallback()
        syncNetworkAvailability()
        UpdateScheduler.ensureScheduled(this)
        if (skipFirstResumeRefresh) {
            skipFirstResumeRefresh = false
            return
        }
        app.adBlockSync.syncIfDue(force = false)
        checkBotovaUpdates()
        app.extensionManager.checkForUpdates(force = false)
        extensionUi.syncInstalledExtensions()
        attachActiveTab(forceResume = true, animateKind = "none")
        homeManager.refresh(forceRebuild = false)
        homeManager.refreshStatsAndClock()
    }

    override fun onPause() {
        unregisterNetworkCallback()
        super.onPause()
        captureActiveThumbnail()
        app.tabManager.persistTabs()
        try {
            app.tabManager.getActiveTab()?.session?.setActive(false)
        } catch (_: Exception) {}
    }

    override fun onDestroy() {
        networkStateHandler.removeCallbacks(progressUiRunnable)
        progressTrickleAnim?.cancel()
        unregisterNetworkCallback()
        if (isFinishing && app.prefs.clearHistoryOnExit) {
            app.prefs.clearHistory()
        }
        SlideNotice.clearImmediate()
        app.shieldBridge.onCredentialDetected = null
        app.shieldBridge.onBlockedHit = null
        app.nsfwGuardBridge.onNsfwBlocked = null
        app.shieldBridge.onRulesSyncedToEngine = null
        if (::extensionUi.isInitialized) extensionUi.hidePopup()
        searchSuggestionClient.shutdown()
        thumbnailExecutor.shutdownNow()
        homeManager.destroy()
        _settingsController?.destroy()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            (backInvokedCallback as? android.window.OnBackInvokedCallback)?.let { cb ->
                try { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(cb) } catch (_: Exception) {}
            }
            backInvokedCallback = null
        }
        try {
            _geckoView?.let { gv ->
                if (gv.session != null) gv.releaseSession()
            }
        } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (handleXpiIntent(intent)) return
        val url = intent?.dataString
        if (!url.isNullOrBlank()) {
            app.tabManager.createTab(url = url, isPrivate = false, select = true, delegateBinder = ::bindSessionDelegates)
            attachActiveTab(forceResume = true, animateKind = "create")
        }
        handleWidgetActionIntent(intent)
    }

    private fun handleWidgetActionIntent(intent: Intent?) {
        val action = intent?.getStringExtra(BotovaSearchWidgetProvider.EXTRA_WIDGET_ACTION) ?: return
        intent.removeExtra(BotovaSearchWidgetProvider.EXTRA_WIDGET_ACTION)
        rootLayout.post {
            when (action) {
                BotovaSearchWidgetProvider.ACTION_SEARCH -> {
                    expandToolbar(animated = true)
                    urlInput.requestFocus()
                    urlInput.selectAll()
                    val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                    imm.showSoftInput(urlInput, InputMethodManager.SHOW_IMPLICIT)
                }
                BotovaSearchWidgetProvider.ACTION_VOICE -> launchVoiceSearch()
                BotovaSearchWidgetProvider.ACTION_VISUAL_SEARCH -> launchVisualSearch()
            }
        }
    }

    private fun updateNativeSearchWidgets() {
        try {
            val mgr = AppWidgetManager.getInstance(this)
            val ids = mgr.getAppWidgetIds(ComponentName(this, BotovaSearchWidgetProvider::class.java))
            for (id in ids) {
                BotovaSearchWidgetProvider.updateWidget(this, mgr, id)
            }
        } catch (_: Exception) {}
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_PICK_WALLPAPER -> {
                if (resultCode == RESULT_OK) {
                    data?.data?.let { saveCustomWallpaperFromUri(it) }
                }
            }
            REQ_VOICE_SEARCH -> {
                if (resultCode == RESULT_OK) {
                    val spoken = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
                    if (!spoken.isNullOrEmpty()) {
                        navigateInput(spoken)
                    }
                }
            }
            REQ_VISUAL_GALLERY -> {
                if (resultCode == RESULT_OK) {
                    data?.data?.let { uri ->
                        prepareSanitizedVisualImageFromUri(uri)
                    }
                }
            }
            REQ_VISUAL_CAMERA -> {
                if (resultCode == RESULT_OK) {
                    @Suppress("DEPRECATION")
                    val bmp = data?.extras?.get("data") as? Bitmap
                    if (bmp != null) {
                        saveSanitizedVisualBitmap(bmp)
                    }
                }
            }
            REQ_IMPORT_PASSWORDS_CSV -> {
                val uri = data?.data
                val cb = pendingPasswordImportCallback
                pendingPasswordImportCallback = null
                if (resultCode == RESULT_OK && uri != null) {
                    Thread {
                        try {
                            val result = contentResolver.openInputStream(uri)?.use { stream ->
                                app.passwordManager.importCsv(stream)
                            }
                            runOnUiThread {
                                if (result != null && (result.imported > 0 || result.updated > 0)) {
                                    val msg = buildString {
                                        append("Imported ${result.imported}")
                                        if (result.updated > 0) append(", updated ${result.updated}")
                                        append(" encrypted logins")
                                    }
                                    SlideNotice.show(this, msg, "check")
                                    cb?.invoke()
                                } else {
                                    SlideNotice.show(this, "No valid logins found in CSV", "close", UiKit.COLOR_WARN)
                                }
                            }
                        } catch (e: Exception) {
                            runOnUiThread {
                                SlideNotice.show(this, "CSV import failed: ${e.message ?: "unreadable file"}", "close", UiKit.COLOR_DANGER)
                            }
                        }
                    }.start()
                }
            }
            REQ_PICK_XPI -> {
                if (resultCode == RESULT_OK) {
                    data?.data?.let { uri -> sideloadExtensionFromUri(uri) }
                }
            }
            REQ_PICK_LAYOUT -> {
                if (resultCode == RESULT_OK) {
                    data?.data?.let { uri ->
                        val text = readLayoutFileText(uri)
                        if (text != null) {
                            _settingsController?.importLayoutText(text)
                        } else {
                            SlideNotice.show(this, "Could not read layout file", "close", UiKit.COLOR_DANGER)
                        }
                    }
                }
            }
            REQ_SAVE_LAYOUT -> {
                val json = pendingLayoutExportJson
                pendingLayoutExportJson = null
                if (resultCode == RESULT_OK && data?.data != null && json != null) {
                    if (writeLayoutFile(data.data!!, json)) {
                        SlideNotice.show(this, "Layout saved as .botova-ui", "check")
                    } else {
                        SlideNotice.show(this, "Could not save layout file", "close", UiKit.COLOR_DANGER)
                    }
                }
            }
            REQ_WEB_FILE_UPLOAD -> {
                val res = pendingFilePromptResult
                val prompt = pendingFilePromptObj
                pendingFilePromptResult = null
                pendingFilePromptObj = null
                if (res != null && prompt != null) {
                    val pickedUri = if (resultCode == RESULT_OK) data?.data else null
                    if (pickedUri != null) {
                        res.complete(prompt.confirm(this, pickedUri))
                    } else {
                        res.complete(prompt.dismiss())
                    }
                }
            }
        }
    }

    private fun launchVoiceSearch() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak to search privately")
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_VOICE_SEARCH)
        } catch (_: Exception) {
            SlideNotice.show(this, "Voice search is unavailable on this device", "mic", UiKit.COLOR_WARN)
        }
    }

    private fun launchVisualSearch(initialQuery: String = "", clipboardImageUri: Uri? = null) {
        VisualSearchDialog(
            context = this,
            app = app,
            initialQuery = initialQuery,
            autoPickImage = clipboardImageUri != null,
            onPickFromGallery = { onReady ->
                pendingVisualCallback = onReady
                if (clipboardImageUri != null) {
                    prepareSanitizedVisualImageFromUri(clipboardImageUri)
                } else {
                    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "image/*"
                    }
                    try {
                        @Suppress("DEPRECATION")
                        startActivityForResult(intent, REQ_VISUAL_GALLERY)
                    } catch (_: Exception) {
                        pendingVisualCallback = null
                        SlideNotice.show(this, "Could not open gallery", "lens", UiKit.COLOR_DANGER)
                    }
                }
            },
            onCaptureFromCamera = { onReady ->
                pendingVisualCallback = onReady
                val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                try {
                    @Suppress("DEPRECATION")
                    startActivityForResult(intent, REQ_VISUAL_CAMERA)
                } catch (_: Exception) {
                    SlideNotice.show(this, "Camera is unavailable", "lens", UiKit.COLOR_WARN)
                }
            },
            onOpenPrivateSearch = { url, uploadEndpoint, stagedFile, searchQuery ->
                captureActiveThumbnail()
                if (stagedFile != null && uploadEndpoint != null) {
                    uploadVisualImageAndOpenResults(url, uploadEndpoint, stagedFile, searchQuery)
                } else {
                    openVisualSearchTab(url, stagedFile, searchQuery)
                }
            }
        ).show()
    }

    private fun openVisualSearchTab(url: String, stagedFile: File?, searchQuery: String) {
        val visualTab = app.tabManager.createTab(
            url = url,
            isPrivate = true,
            select = true,
            delegateBinder = ::bindSessionDelegates
        )
        visualTab.stagedVisualUploadFile = stagedFile
        visualTab.stagedVisualUploadHost = if (stagedFile != null) Uri.parse(url).host?.lowercase() else null
        visualTab.stagedVisualSearchQuery = searchQuery
        attachActiveTab(forceResume = true, animateKind = "create")
        if (stagedFile != null) {
            SlideNotice.show(this, "Private visual search ready — tap upload to use stripped photo", "lens")
        } else {
            SlideNotice.show(this, "Opened visual search in private tab", "lens")
        }
    }

    /** Uploads the sanitized image directly so the image search runs without an extra upload tap. */
    private fun uploadVisualImageAndOpenResults(
        pageUrl: String,
        endpoint: String,
        stagedFile: File,
        searchQuery: String
    ) {
        SlideNotice.show(this, "Searching image…", "lens")
        Thread {
            val resultUrl = ImageSearchPolicy.uploadForResults(
                endpoint = endpoint,
                imageFile = stagedFile,
                userAgent = UserAgentPolicy.STANDARD_MOBILE_UA
            )
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (resultUrl != null) {
                    stagedFile.delete()
                    openVisualSearchTab(resultUrl, null, searchQuery)
                } else {
                    openVisualSearchTab(pageUrl, stagedFile, searchQuery)
                }
            }
        }.apply { isDaemon = true; name = "botova-image-search" }.start()
    }

    private fun prepareSanitizedVisualImageFromUri(uri: Uri) {
        Thread {
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                val maxDim = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
                var sample = 1
                while (maxDim / sample > 1280) sample *= 2
                val decoded = contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
                } ?: return@Thread
                saveSanitizedVisualBitmap(decoded)
            } catch (_: Exception) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        SlideNotice.show(this, "Unable to process image", "lens", UiKit.COLOR_DANGER)
                    }
                }
            }
        }.start()
    }

    /** Re-encodes image into clean JPEG in cacheDir, stripping all GPS/EXIF metadata. */
    private fun saveSanitizedVisualBitmap(bmp: Bitmap) {
        Thread {
            try {
                val cleanFile = File(cacheDir, "visual_search_clean.jpg")
                FileOutputStream(cleanFile).use { fos ->
                    bmp.compress(Bitmap.CompressFormat.JPEG, 90, fos)
                }
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    pendingVisualCallback?.invoke(cleanFile, bmp)
                    pendingVisualCallback = null
                }
            } catch (_: Exception) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        SlideNotice.show(this, "Failed to sanitize image", "lens", UiKit.COLOR_DANGER)
                    }
                }
            }
        }.start()
    }

    @Suppress("DEPRECATION")
    private fun launchPasswordCsvImporter(onDone: () -> Unit) {
        pendingPasswordImportCallback = onDone
        try {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/csv", "text/comma-separated-values", "application/csv", "text/plain", "*/*"))
            }
            startActivityForResult(intent, REQ_IMPORT_PASSWORDS_CSV)
        } catch (_: Exception) {
            try {
                val fallback = Intent(Intent.ACTION_GET_CONTENT).apply { type = "*/*" }
                startActivityForResult(fallback, REQ_IMPORT_PASSWORDS_CSV)
            } catch (_: Exception) {
                SlideNotice.show(this, "No file picker available", "close", UiKit.COLOR_WARN)
            }
        }
    }

    private fun launchWallpaperPicker(onSaved: () -> Unit) {
        pendingWallpaperCallback = onSaved
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_PICK_WALLPAPER)
        } catch (_: Exception) {
            val fallback = Intent(Intent.ACTION_GET_CONTENT).apply { type = "image/*" }
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(fallback, REQ_PICK_WALLPAPER)
            } catch (_: Exception) {
                SlideNotice.show(this, "Could not open photo picker", "close", UiKit.COLOR_DANGER)
            }
        }
    }

    private fun saveCustomWallpaperFromUri(uri: Uri) {
        try {
            val outFile = app.prefs.customWallpaperFile()
            val tmpFile = File(outFile.parentFile, outFile.name + ".tmp")
            val copied = contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tmpFile).use { fos ->
                    input.copyTo(fos, bufferSize = 32768)
                }
                true
            } ?: false

            if (!copied || tmpFile.length() <= 0L) {
                tmpFile.delete()
                SlideNotice.show(this, "Unable to read selected image", "close", UiKit.COLOR_DANGER)
                return
            }
            val check = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(tmpFile.absolutePath, check)
            if (check.outWidth <= 0 || check.outHeight <= 0) {
                tmpFile.delete()
                SlideNotice.show(this, "Unsupported image format", "close", UiKit.COLOR_DANGER)
                return
            }
            if (!tmpFile.renameTo(outFile)) {
                tmpFile.copyTo(outFile, overwrite = true)
                tmpFile.delete()
            }

            app.prefs.wallpaper = WallpaperOption.CUSTOM
            homeManager.refresh(forceRebuild = true)
            pendingWallpaperCallback?.invoke()
            pendingWallpaperCallback = null
            SlideNotice.show(this, "Custom wallpaper saved", "wallpaper")
        } catch (_: Exception) {
            SlideNotice.show(this, "Failed to save wallpaper", "close", UiKit.COLOR_DANGER)
        }
    }

    private fun showOnboarding(isFirstRun: Boolean) {
        OnboardingDialog(
            context = this,
            app = app,
            isFirstRun = isFirstRun,
            onApplied = { presetTitle ->
                app.applyRuntimePrivacySettings()
                app.shieldBridge.pushConfig()
                applyFullThemeRefresh()
                SlideNotice.show(this, "Applied $presetTitle preset", "check")
            }
        ).show()
    }

    @Suppress("DEPRECATION")
    private fun applySystemBarColors() {
        window.statusBarColor = UiKit.BG_BAR
        window.navigationBarColor = UiKit.BG_BAR
        val ctrl = WindowInsetsControllerCompat(window, window.decorView)
        ctrl.isAppearanceLightStatusBars = UiKit.isLightMode
        ctrl.isAppearanceLightNavigationBars = UiKit.isLightMode
    }

    private fun applyFullThemeRefresh() {
        try {
            applyFullThemeRefreshInternal()
        } catch (_: Exception) {
            // Runtime recovery: a broken custom layout falls back to the hard-coded safe pack.
            app.prefs.enterLayoutSafeMode("Layout refresh failed")
            try {
                applyFullThemeRefreshInternal()
                SlideNotice.show(this, "Layout error: Safe Mode enabled", "shield", UiKit.COLOR_DANGER)
            } catch (_: Exception) {}
        }
    }

    private fun applyFullThemeRefreshInternal() {
        UiKit.syncTheme(this, app.prefs)
        applySystemBarColors()
        val chromeBackground = if (app.prefs.glassModeEnabled) Color.TRANSPARENT else UiKit.BG_BAR
        activityRoot.setBackgroundColor(chromeBackground)
        rootLayout.setBackgroundColor(chromeBackground)
        viewportContainer.setBackgroundColor(UiKit.BG_BASE)
        omnibarContainer.setBackgroundColor(chromeBackground)
        addressPill.background = UiKit.roundedBg(this, UiKit.BG_PILL, 20, UiKit.BORDER_LIGHT)
        urlInput.setTextColor(UiKit.TEXT_PRIMARY)
        urlInput.setHintTextColor(UiKit.TEXT_SECONDARY)
        if (app.prefs.glassModeEnabled) {
            findBar.background = UiKit.glassBg(this, UiKit.BG_BAR, UiKit.BORDER_SUBTLE, 14, UiKit.BORDER_SUBTLE)
        } else {
            findBar.setBackgroundColor(UiKit.BG_BAR)
        }
        if (::suggestionsPanel.isInitialized) {
            if (app.prefs.glassModeEnabled) {
                suggestionsPanel.background = UiKit.glassBg(this, UiKit.BG_BAR, UiKit.BORDER_SUBTLE, 16, UiKit.BORDER_SUBTLE)
            } else {
                suggestionsPanel.setBackgroundColor(UiKit.BG_BAR)
            }
            suggestionsHeaderTv.setTextColor(UiKit.TEXT_SECONDARY)
            suggestionsEnginePill.setTextColor(app.prefs.accent.hex)
            suggestionsEnginePill.background = UiKit.roundedBg(this, app.prefs.accent.softHex, 10, app.prefs.accent.hex)
            suggestionsEnginePill.text = "Engine: ${app.prefs.activeSearchProvider.displayName}"
        }
        findInput.setTextColor(UiKit.TEXT_PRIMARY)
        findInput.setHintTextColor(UiKit.TEXT_MUTED)
        findInput.background = UiKit.roundedBg(this, UiKit.BG_CARD, 11, UiKit.BORDER_LIGHT)
        restoreBarBtn.background = UiKit.roundedBg(this, UiKit.BG_GLASS, 21, UiKit.BORDER_SUBTLE, 1)
        applyToolbarStyle()
        lastChromeIconKey = ""
        _devToolsSheet?.applyTheme()
        assembleLayoutOrder()
        homeManager.refresh(forceRebuild = true)
        updateNativeSearchWidgets()
        updateChrome()
    }

    private fun wireInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(activityRoot) { v, insets ->
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            if (isVideoFullscreen || isLandscape()) {
                v.setPadding(0, 0, 0, ime.bottom)
                return@setOnApplyWindowInsetsListener insets
            }
            val sysBars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val bottomInset = maxOf(sysBars.bottom, ime.bottom)
            v.setPadding(sysBars.left, sysBars.top, sysBars.right, bottomInset)
            if (ime.bottom > 0 && isBarCompressed && !app.prefs.lockHiddenToolbar) {
                expandToolbar(animated = true)
            }
            if (::homeManager.isInitialized) {
                homeManager.onImeVisibilityChanged(ime.bottom)
            }
            insets
        }
    }

    @Suppress("DEPRECATION")
    private fun applyImmersiveMode(landscapeOverride: Boolean? = null) {
        val landscape = landscapeOverride ?: isLandscape()
        val immersive = isVideoFullscreen || landscape
        if (immersive) {
            SlideNotice.clearImmediate()
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.let { ctrl ->
                if (immersive) {
                    ctrl.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                    ctrl.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                } else {
                    ctrl.show(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                }
            }
        }
        val compat = WindowInsetsControllerCompat(window, window.decorView)
        if (immersive) {
            compat.hide(WindowInsetsCompat.Type.systemBars())
            compat.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            compat.show(WindowInsetsCompat.Type.systemBars())
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            window.decorView.systemUiVisibility = if (immersive) {
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_FULLSCREEN
            } else {
                View.SYSTEM_UI_FLAG_VISIBLE
            }
        }
        if (::activityRoot.isInitialized) {
            ViewCompat.requestApplyInsets(activityRoot)
        }
    }

    private fun setVideoFullscreenUi(fullscreen: Boolean) {
        isVideoFullscreen = fullscreen
        applyImmersiveMode()
        if (fullscreen) {
            omnibarContainer.visibility = View.GONE
            progressBar.visibility = View.GONE
            findBar.visibility = View.GONE
            restoreBarBtn.visibility = View.GONE
            activityRoot.setPadding(0, 0, 0, 0)
        } else {
            omnibarContainer.visibility = if (isBarCompressed) View.GONE else View.VISIBLE
            restoreBarBtn.visibility = if (isBarCompressed) View.VISIBLE else View.GONE
            ViewCompat.requestApplyInsets(activityRoot)
        }
    }

    private fun buildUi() {
        activityRoot = GestureChromeLayout(
            this,
            onSwipe = { dir -> handleLayoutGesture(dir) },
            canStartPullToRefresh = {
                val tab = app.tabManager.getActiveTab()
                tab != null && !tab.isHome && !isVideoFullscreen &&
                    _geckoView?.visibility == View.VISIBLE && lastScrollY <= 0
            },
            onPullToRefresh = {
                val tab = app.tabManager.getActiveTab()
                if (tab != null && !tab.isHome && !isVideoFullscreen && lastScrollY <= 0) {
                    // A pull is a reload, never a stop command. Chrome restarts the
                    // current navigation when the user deliberately pulls to refresh.
                    pullRefreshingTabId = tab.id
                    requestTabReload(tab)
                    // Offline/pending reloads do not receive a Gecko page-stop callback.
                    (activityRoot as? GestureChromeLayout)?.post {
                        if (!tab.isLoading) {
                            if (pullRefreshingTabId == tab.id) pullRefreshingTabId = null
                            (activityRoot as? GestureChromeLayout)?.setPullRefreshing(false)
                        }
                    }
                    true
                } else false
            }
        ).apply {
            setIndicatorColor(app.prefs.accent.hex)
            setBackgroundColor(UiKit.BG_BAR)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(UiKit.BG_BAR)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        findBar = buildFindInPageBar()

        viewportContainer = FrameLayout(this).apply {
            setBackgroundColor(UiKit.BG_BASE)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        // GeckoView is created lazily on first web navigation so its SurfaceView never
        // causes a 1-2s black screen on cold start.

        val dotSize = UiKit.dp(this, 42)
        restoreBarBtn = FrameLayout(this).apply {
            background = UiKit.roundedBg(this@MainActivity, UiKit.BG_SURFACE, 22, app.prefs.accent.hex, 2)
            elevation = UiKit.dp(this@MainActivity, 18).toFloat()
            layoutParams = FrameLayout.LayoutParams(dotSize, dotSize)
            visibility = View.GONE
        }
        restoreDotInner = View(this).apply {
            val innerSize = UiKit.dp(this@MainActivity, 13)
            background = UiKit.roundedBg(this@MainActivity, app.prefs.accent.hex, 7)
            layoutParams = FrameLayout.LayoutParams(innerSize, innerSize, Gravity.CENTER)
        }
        restoreBarBtn.addView(restoreDotInner)
        setupDraggableRestoreDot()
        viewportContainer.addView(restoreBarBtn)
        positionRestoreButton()

        homeOverlay = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        homeManager = HomeScreenManager(
            context = this,
            app = app,
            homeOverlay = homeOverlay,
            onNavigate = { navigateInput(it) },
            onVoiceSearch = { launchVoiceSearch() },
            onVisualSearch = { launchVisualSearch() },
            onPickSearchEngine = { showQuickSearchEnginePicker() },
            onOpenSettings = { tabIdx -> openControlCenter(tabIdx) },
            onAddShortcutRequested = { onAdded -> showAddShortcutDialog(onAdded) },
            onPrivateSearchToggled = { updateChrome() },
            onOpenSideTab = { initialTab -> sideTabController.open(initialTab) }
        )
        viewportContainer.addView(homeOverlay)

        recordedPreviewImage = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        recordedPreviewOverlay = FrameLayout(this).apply {
            visibility = View.GONE
            isClickable = true
            setBackgroundColor(UiKit.BG_BASE)
            addView(recordedPreviewImage)
            val shade = View(this@MainActivity).apply {
                setBackgroundColor(0x66000000)
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            }
            addView(shade)
            val details = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                background = UiKit.roundedBg(this@MainActivity, UiKit.BG_SURFACE, 16, UiKit.BORDER_SUBTLE)
                setPadding(UiKit.dp(this@MainActivity, 16), UiKit.dp(this@MainActivity, 14),
                    UiKit.dp(this@MainActivity, 16), UiKit.dp(this@MainActivity, 14))
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM
                ).apply {
                    setMargins(UiKit.dp(this@MainActivity, 16), 0, UiKit.dp(this@MainActivity, 16), UiKit.dp(this@MainActivity, 18))
                }
            }
            recordedPreviewTitle = UiKit.label(this@MainActivity, "Saved page", 16f, UiKit.TEXT_PRIMARY, bold = true)
            recordedPreviewUrl = UiKit.label(this@MainActivity, "", 11f, UiKit.TEXT_SECONDARY).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, UiKit.dp(this@MainActivity, 3), 0, 0)
            }
            recordedPreviewStatus = UiKit.label(this@MainActivity, "Waiting for internet", 12f, UiKit.TEXT_SECONDARY).apply {
                setPadding(0, UiKit.dp(this@MainActivity, 8), 0, 0)
            }
            details.addView(recordedPreviewTitle)
            details.addView(recordedPreviewUrl)
            details.addView(recordedPreviewStatus)
            addView(details)
        }
        viewportContainer.addView(recordedPreviewOverlay)

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, UiKit.dp(this@MainActivity, 2))
            max = 100
            visibility = View.INVISIBLE
        }

        devToolsHost = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        overlayHost = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        extensionUi = ExtensionUiCoordinator(
            activity = this,
            app = app,
            popupHost = overlayHost,
            activeSessionProvider = { app.tabManager.getActiveTab()?.session },
            activePrivateProvider = { app.tabManager.getActiveTab()?.isPrivate == true },
            onCreateExtensionTab = { url, isPrivate -> createExtensionTab(url, isPrivate) },
            onOpenUrlInNewTab = { url -> openExtensionUrlInNewTab(url) },
            onChromeChanged = { updateChrome() }
        )

        omnibarContainer = buildOmnibar()
        suggestionsPanel = buildSuggestionsPanel()
        assembleLayoutOrder()

        // ControlCenterDialog & DevToolsSheet are created lazily on first open for instant cold start.

        activityRoot.addView(rootLayout)
        activityRoot.addView(overlayHost)
        setContentView(activityRoot)
        (activityRoot as? GestureChromeLayout)?.apply {
            setRefreshAnchor(viewportContainer)
            bringIndicatorToFront()
        }
        viewportContainer.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            if (left != oldLeft || top != oldTop || right != oldRight || bottom != oldBottom) {
                (activityRoot as? GestureChromeLayout)?.setRefreshAnchor(viewportContainer)
            }
        }
        homeManager.refresh(forceRebuild = true)
        applyToolbarStyle()
    }

    private fun positionRestoreButton() {
        val dotSize = UiKit.dp(this, 42)
        val savedX = app.prefs.barDotX
        val savedY = app.prefs.barDotY
        if (savedX >= 0f && savedY >= 0f) {
            restoreBarBtn.layoutParams = FrameLayout.LayoutParams(dotSize, dotSize)
            viewportContainer.post {
                val maxX = (viewportContainer.width - dotSize - UiKit.dp(this, 8)).coerceAtLeast(UiKit.dp(this, 8)).toFloat()
                val maxY = (viewportContainer.height - dotSize - UiKit.dp(this, 8)).coerceAtLeast(UiKit.dp(this, 8)).toFloat()
                restoreBarBtn.x = savedX.coerceIn(UiKit.dp(this, 8).toFloat(), maxX)
                restoreBarBtn.y = savedY.coerceIn(UiKit.dp(this, 8).toFloat(), maxY)
            }
        } else {
            val lp = FrameLayout.LayoutParams(dotSize, dotSize).apply {
                gravity = if (app.prefs.bottomOmnibar) (Gravity.BOTTOM or Gravity.END) else (Gravity.TOP or Gravity.END)
                setMargins(UiKit.dp(this@MainActivity, 14), UiKit.dp(this@MainActivity, 14), UiKit.dp(this@MainActivity, 14), UiKit.dp(this@MainActivity, 14))
            }
            restoreBarBtn.layoutParams = lp
            restoreBarBtn.translationX = 0f
            restoreBarBtn.translationY = 0f
        }
        restoreDotInner.background = UiKit.roundedBg(this, app.prefs.accent.hex, 7)
        restoreBarBtn.alpha = app.prefs.barDotOpacity / 100f
    }

    private fun setupDraggableRestoreDot() {
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0f
        var startY = 0f
        var dragging = false
        var longPressed = false
        val longPressRunnable = Runnable {
            if (!dragging) {
                longPressed = true
                showDotOpacityDialog()
            }
        }

        restoreBarBtn.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    startX = v.x
                    startY = v.y
                    dragging = false
                    longPressed = false
                    v.postDelayed(longPressRunnable, 420L)
                    AnimKit.animatePressFeedback(v, pressed = true)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    if (!dragging && (kotlin.math.abs(dx) > touchSlop || kotlin.math.abs(dy) > touchSlop)) {
                        dragging = true
                        v.removeCallbacks(longPressRunnable)
                    }
                    if (dragging) {
                        val maxX = (viewportContainer.width - v.width).coerceAtLeast(0).toFloat()
                        val maxY = (viewportContainer.height - v.height).coerceAtLeast(0).toFloat()
                        v.x = (startX + dx).coerceIn(0f, maxX)
                        v.y = (startY + dy).coerceIn(0f, maxY)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.removeCallbacks(longPressRunnable)
                    AnimKit.animatePressFeedback(v, pressed = false)
                    if (dragging) {
                        app.prefs.barDotX = v.x
                        app.prefs.barDotY = v.y
                    } else if (!longPressed && ev.actionMasked == MotionEvent.ACTION_UP) {
                        expandToolbar(animated = true)
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun showDotOpacityDialog() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val pctLabel = UiKit.label(this, "Opacity: ${app.prefs.barDotOpacity}%", 13.5f, UiKit.TEXT_PRIMARY, bold = true)
        val slider = SeekBar(this).apply {
            max = 90
            progress = (app.prefs.barDotOpacity - 10).coerceIn(0, 90)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val pct = p + 10
                    pctLabel.text = "Opacity: $pct%"
                    app.prefs.barDotOpacity = pct
                    restoreBarBtn.alpha = pct / 100f
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        box.addView(pctLabel)
        box.addView(UiKit.spacer(this, 10))
        box.addView(slider)

        UiKit.showModalDialog(
            context = this,
            title = "Floating button opacity",
            content = box,
            positiveText = "Done",
            neutralText = "Reset position",
            accentColor = app.prefs.accent.hex,
            onNeutral = {
                app.prefs.barDotX = -1f
                app.prefs.barDotY = -1f
                positionRestoreButton()
                SlideNotice.show(this, "Button position reset", "check")
            }
        )
    }

    private fun compressToolbar(force: Boolean = false) {
        if (isVideoFullscreen || isBarCompressed) return
        val tab = app.tabManager.getActiveTab()
        if (!force && (tab == null || tab.isHome || urlInput.isFocused)) return
        isBarCompressed = true

        val shift = if (app.prefs.bottomOmnibar) {
            omnibarContainer.height.toFloat().coerceAtLeast(120f)
        } else {
            -omnibarContainer.height.toFloat().coerceAtLeast(120f)
        }
        restoreBarBtn.bringToFront()
        AnimKit.animateToolbarCompress(
            toolbar = omnibarContainer,
            restoreButton = restoreBarBtn,
            shiftPx = shift,
            restoreAlpha = app.prefs.barDotOpacity / 100f
        ) {
            if (isBarCompressed) omnibarContainer.visibility = View.GONE
        }
    }

    private fun expandToolbar(animated: Boolean = true) {
        if (!isBarCompressed && omnibarContainer.visibility == View.VISIBLE) return
        isBarCompressed = false
        omnibarContainer.visibility = View.VISIBLE
        if (animated) {
            AnimKit.animateToolbarExpand(omnibarContainer, restoreBarBtn) {}
        } else {
            AnimKit.cancelManagedTransition(omnibarContainer)
            omnibarContainer.translationY = 0f
            omnibarContainer.alpha = 1f
            omnibarContainer.scaleY = 1f
            restoreBarBtn.visibility = View.GONE
            restoreBarBtn.alpha = 0f
            restoreBarBtn.scaleX = 0.75f
            restoreBarBtn.scaleY = 0.75f
        }
    }

    private fun assembleLayoutOrder() {
        if (isBarCompressed) {
            isBarCompressed = false
            omnibarContainer.visibility = View.VISIBLE
            omnibarContainer.translationY = 0f
            omnibarContainer.alpha = 1f
            omnibarContainer.scaleY = 1f
            restoreBarBtn.visibility = View.GONE
        }
        rootLayout.removeAllViews()
        positionRestoreButton()
        hideBarBtn.setImageDrawable(
            UiKit.iconDrawable(if (app.prefs.bottomOmnibar) "hide_down" else "hide_up", UiKit.TEXT_SECONDARY)
        )
        if (app.prefs.bottomOmnibar) {
            rootLayout.addView(findBar)
            rootLayout.addView(viewportContainer)
            rootLayout.addView(devToolsHost)
            rootLayout.addView(progressBar)
            rootLayout.addView(suggestionsPanel)
            rootLayout.addView(omnibarContainer)
        } else {
            rootLayout.addView(omnibarContainer)
            rootLayout.addView(progressBar)
            rootLayout.addView(suggestionsPanel)
            rootLayout.addView(findBar)
            rootLayout.addView(viewportContainer)
            rootLayout.addView(devToolsHost)
        }
    }

    private fun buildOmnibar(): LinearLayout {
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(UiKit.BG_BAR)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiKit.dp(this@MainActivity, 9), UiKit.sdp(this@MainActivity, 7), UiKit.dp(this@MainActivity, 7), UiKit.sdp(this@MainActivity, 7))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        omnibarPrimaryRow = bar
        secondaryActionBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.CENTER_HORIZONTAL
            visibility = View.GONE
            setPadding(UiKit.dp(this@MainActivity, 10), UiKit.dp(this@MainActivity, 2), UiKit.dp(this@MainActivity, 10), UiKit.dp(this@MainActivity, 5))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }

        backBtn = barIconButton("back", UiKit.TEXT_SECONDARY,
            onClick = {
                if (searchOverlayOpen) {
                    dismissSearchOverlay(restoreUrl = true)
                } else {
                    val tab = app.tabManager.getActiveTab() ?: return@barIconButton
                    handleSmartBack(tab)
                }
            },
            onLongRemove = {
                app.prefs.showBarBackBtn = false
                removeBarOptionNotice("Back")
            }
        )

        addressPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiKit.roundedBg(this@MainActivity, UiKit.BG_PILL, 20, UiKit.BORDER_LIGHT)
            layoutParams = LinearLayout.LayoutParams(0, UiKit.dp(this@MainActivity, 42), 1f).apply {
                marginEnd = UiKit.dp(this@MainActivity, 4)
            }
            setPadding(UiKit.dp(this@MainActivity, 9), 0, UiKit.dp(this@MainActivity, 6), 0)
        }

        shieldIconView = ImageView(this).apply {
            setImageDrawable(UiKit.iconDrawable("shield", UiKit.TEXT_PRIMARY))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(this@MainActivity, 27), UiKit.dp(this@MainActivity, 27))
            setPadding(UiKit.dp(this@MainActivity, 3), UiKit.dp(this@MainActivity, 3), UiKit.dp(this@MainActivity, 3), UiKit.dp(this@MainActivity, 3))
            setOnClickListener { AnimKit.animateTap(this) { showShieldQuickMenu() } }
        }

        urlInput = EditText(this).apply {
            hint = "Search or enter address"
            setHintTextColor(UiKit.TEXT_SECONDARY)
            setTextColor(UiKit.TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            typeface = UiKit.font(this@MainActivity)
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_GO
            setSelectAllOnFocus(true)
            background = null
            setPadding(UiKit.dp(this@MainActivity, 7), UiKit.dp(this@MainActivity, 7), UiKit.dp(this@MainActivity, 4), UiKit.dp(this@MainActivity, 7))
            setOnTouchListener { _, event ->
                if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                    val candidate = AddressInputClassifier.classify(text?.toString().orEmpty())
                    if (candidate is AddressInputAction.Navigate) app.speculativeConnect(candidate.url)
                }
                false
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                    hideAddressBarSuggestions()
                    navigateInput(text.toString())
                    true
                } else false
            }
            setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    val activeTab = app.tabManager.getActiveTab()
                    if (activeTab != null && !activeTab.isHome) {
                        searchOverlayReturnUrl = activeTab.url
                        searchOverlayOpen = true
                        suppressSearchOverlayWatcher = true
                        setText("")
                        setSelection(0)
                        suppressSearchOverlayWatcher = false
                        renderRecentSearchOverlay()
                    } else {
                        showFocusedAddressBarHelper(text?.toString().orEmpty())
                    }
                } else if (searchOverlayOpen) {
                    dismissSearchOverlay(restoreUrl = true)
                } else {
                    hideAddressBarSuggestions()
                }
                omnibarPrimaryRow.post { layoutAdaptiveOmnibar() }
            }
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) {
                    if (hasFocus() && !suppressSearchOverlayWatcher) {
                        showFocusedAddressBarHelper(s?.toString().orEmpty())
                    }
                }
            })
        }

        // Accept image content from the Android clipboard and compatible keyboards.
        // Text content remains handled by EditText's normal paste implementation.
        ViewCompat.setOnReceiveContentListener(
            urlInput,
            arrayOf("image/*"),
            androidx.core.view.OnReceiveContentListener { _, payload ->
                val clip = payload.clip
                var handled = false
                for (index in 0 until clip.itemCount) {
                    val item = clip.getItemAt(index)
                    val uri = item.uri
                    if (uri != null) {
                        handled = true
                        launchVisualSearch(urlInput.text?.toString().orEmpty(), uri)
                        // The image is handed to Visual Search through its normal document
                        // picker path; don't silently consume unsupported clipboard items.
                        break
                    }
                }
                if (handled) null else payload
            }
        )

        hideBarBtn = ImageView(this).apply {
            setImageDrawable(UiKit.iconDrawable("hide_down", UiKit.TEXT_SECONDARY))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(this@MainActivity, 26), UiKit.dp(this@MainActivity, 26))
            setPadding(UiKit.dp(this@MainActivity, 4), UiKit.dp(this@MainActivity, 4), UiKit.dp(this@MainActivity, 4), UiKit.dp(this@MainActivity, 4))
            setOnClickListener {
                AnimKit.animateTap(this) {
                    hideKeyboard()
                    compressToolbar(force = true)
                }
            }
        }

        addressPill.addView(shieldIconView)
        addressPill.addView(urlInput)
        addressPill.addView(hideBarBtn)

        reloadBtn = barIconButton("reload", UiKit.TEXT_PRIMARY,
            onClick = {
                val tab = app.tabManager.getActiveTab() ?: return@barIconButton
                when {
                    tab.isHome -> homeManager.refresh(forceRebuild = true)
                    tab.isLoading -> tab.session?.stop()
                    else -> requestTabReload(tab)
                }
            },
            onLongRemove = {
                app.prefs.showBarReloadBtn = false
                removeBarOptionNotice("Reload")
            }
        )

        homeBtn = barIconButton("home", UiKit.TEXT_PRIMARY,
            onClick = { app.tabManager.getActiveTab()?.let { goHome(it) } },
            onLongRemove = {
                app.prefs.showBarHomeBtn = false
                removeBarOptionNotice("Home")
            }
        )

        bookmarkBtn = barIconButton("star", UiKit.TEXT_PRIMARY,
            onClick = {
                val tab = app.tabManager.getActiveTab() ?: return@barIconButton
                if (tab.url.startsWith("http")) {
                    val added = app.prefs.toggleBookmark(tab.title, tab.url)
                    homeManager.refresh(forceRebuild = true)
                    if (_sideTabController?.isOpen == true) _sideTabController?.refreshContent()
                    updateChrome()
                    SlideNotice.show(this, if (added) "Bookmark saved" else "Bookmark removed", "bookmark")
                }
            },
            onLongRemove = {
                app.prefs.showBarBookmarkBtn = false
                removeBarOptionNotice("Bookmark")
            }
        )

        devToolsBtn = barIconButton("code", UiKit.TEXT_PRIMARY,
            onClick = {
                devToolsSheet.toggle()
                updateChrome()
            },
            onLongRemove = {
                app.prefs.showBarDevToolsBtn = false
                removeBarOptionNotice("DevTools")
            }
        )

        newTabBtn = barIconButton("plus", UiKit.TEXT_PRIMARY,
            onClick = {
                captureActiveThumbnail()
                app.tabManager.createTab(url = "", isPrivate = false, select = true, delegateBinder = ::bindSessionDelegates)
                attachActiveTab(forceResume = true, animateKind = "create")
                homeManager.refresh(forceRebuild = true)
                AnimKit.animateBadgePulse(tabCountBtn)
            },
            onLongRemove = {
                app.prefs.showBarNewTabBtn = false
                removeBarOptionNotice("New tab")
            }
        )

        tabCountBtn = UiKit.label(this, "1", 12f, UiKit.TEXT_PRIMARY, bold = true).apply {
            gravity = Gravity.CENTER
            background = UiKit.roundedBg(this@MainActivity, Color.TRANSPARENT, 6, UiKit.TEXT_PRIMARY, 2)
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(this@MainActivity, 23), UiKit.dp(this@MainActivity, 23)).apply {
                marginStart = UiKit.dp(this@MainActivity, 5)
                marginEnd = UiKit.dp(this@MainActivity, 5)
            }
            setOnClickListener {
                AnimKit.animateTap(this) {
                    captureActiveThumbnail { openTabSwitcher() }
                }
            }
        }

        menuBtn = barIconButton("menu", UiKit.TEXT_PRIMARY, onClick = { openBrowserMenu() })

        bar.addView(backBtn)
        bar.addView(addressPill)
        bar.addView(reloadBtn)
        bar.addView(homeBtn)
        bar.addView(bookmarkBtn)
        bar.addView(devToolsBtn)
        bar.addView(newTabBtn)
        bar.addView(tabCountBtn)
        bar.addView(menuBtn)
        UiKit.setA11yLabel(backBtn, "Go back")
        UiKit.setA11yLabel(hideBarBtn, "Hide address bar")
        UiKit.setA11yLabel(homeBtn, "Home")
        UiKit.setA11yLabel(bookmarkBtn, "Bookmark page")
        UiKit.setA11yLabel(devToolsBtn, "Developer tools")
        UiKit.setA11yLabel(newTabBtn, "New tab")
        UiKit.setA11yLabel(menuBtn, "Browser menu")
        outer.addView(bar)
        bar.addView(extensionUi.indicatorButton)
        outer.addView(secondaryActionBar)
        return outer
    }

    private fun layoutAdaptiveOmnibar() {
        if (!::omnibarPrimaryRow.isInitialized || !::secondaryActionBar.isInitialized) return
        val dm = resources.displayMetrics
        val widthDp = ((dm.widthPixels / dm.density).toInt()).coerceAtLeast(320)
        val barSchema = app.prefs.activeUiThemeSpec().toolbar
        val slotSet = UiThemeSpec.sanitizeSlots(barSchema.slots.ifEmpty { UiThemeSpec.DEFAULT_TOOLBAR_SLOTS }).toSet()
        val enabled = mutableListOf<ToolbarButton>()
        if (app.prefs.showBarBackBtn && "back" in slotSet) enabled.add(ToolbarButton.BACK)
        if (app.prefs.showBarReloadBtn && "reload" in slotSet) enabled.add(ToolbarButton.RELOAD)
        if (app.prefs.showBarHomeBtn && "home" in slotSet) enabled.add(ToolbarButton.HOME)
        if (app.prefs.showBarBookmarkBtn && "bookmark" in slotSet) enabled.add(ToolbarButton.BOOKMARK)
        if (app.prefs.showBarDevToolsBtn && "devtools" in slotSet) enabled.add(ToolbarButton.DEVTOOLS)
        if (app.prefs.showBarNewTabBtn && "new_tab" in slotSet) enabled.add(ToolbarButton.NEW_TAB)

        val focused = ::urlInput.isInitialized && urlInput.isFocused
        val planKey = "$widthDp|${enabled.joinToString(",")}|$barSchema|${focused}"
        if (planKey != cachedToolbarPlanKey ||
            cachedStructuralToolbarPlan == null || cachedFocusedToolbarPlan == null
        ) {
            cachedToolbarPlanKey = planKey
            cachedStructuralToolbarPlan = ToolbarLayoutPolicy.compute(
                widthDp, enabled, isAddressFocused = false, schema = barSchema
            )
            cachedFocusedToolbarPlan = ToolbarLayoutPolicy.compute(
                widthDp, enabled, isAddressFocused = true, schema = barSchema
            )
        }
        val structuralPlan = cachedStructuralToolbarPlan!!
        val focusPlan = cachedFocusedToolbarPlan!!

        fun viewFor(btn: ToolbarButton): View = when (btn) {
            ToolbarButton.BACK -> backBtn
            ToolbarButton.RELOAD -> reloadBtn
            ToolbarButton.HOME -> homeBtn
            ToolbarButton.BOOKMARK -> bookmarkBtn
            ToolbarButton.DEVTOOLS -> devToolsBtn
            ToolbarButton.NEW_TAB -> newTabBtn
        }

        val allOptionalViews = listOf(backBtn, reloadBtn, homeBtn, bookmarkBtn, devToolsBtn, newTabBtn)
        val orderedSlotIds = UiThemeSpec.sanitizeSlots(barSchema.slots.ifEmpty { UiThemeSpec.DEFAULT_TOOLBAR_SLOTS })
        val structuralKey = "$widthDp|${orderedSlotIds.joinToString(",")}|${barSchema.secondarySlots.joinToString(",")}|" +
            "${structuralPlan.primaryButtons.joinToString(",")}|${structuralPlan.overflowButtons.joinToString(",")}"
        if (structuralKey != lastToolbarLayoutKey) {
            lastToolbarLayoutKey = structuralKey
            // Never detach a focused addressPill (it hosts urlInput + IME); reparent siblings around it.
            if (!focused) (addressPill.parent as? ViewGroup)?.removeView(addressPill)
            (allOptionalViews + listOf(tabCountBtn, menuBtn)).forEach { v ->
                (v.parent as? ViewGroup)?.removeView(v)
            }
            val added = HashSet<String>()
            orderedSlotIds.forEach { id ->
                when (id) {
                    "address" -> if (added.add(id) && addressPill.parent == null) omnibarPrimaryRow.addView(addressPill)
                    "tab_count" -> if (added.add(id)) omnibarPrimaryRow.addView(tabCountBtn)
                    "menu" -> if (added.add(id)) omnibarPrimaryRow.addView(menuBtn)
                    else -> {
                        val btn = ToolbarButton.fromSlotId(id)
                        if (btn != null && btn in structuralPlan.primaryButtons && added.add(id)) {
                            val v = viewFor(btn)
                            v.layoutParams = LinearLayout.LayoutParams(UiKit.dp(this, 36), UiKit.dp(this, 36))
                            omnibarPrimaryRow.addView(v)
                        }
                    }
                }
            }
            // Safety net: address pill, tab count and menu must always exist in the bar.
            if (addressPill.parent == null) omnibarPrimaryRow.addView(addressPill)
            if ("tab_count" !in added) omnibarPrimaryRow.addView(tabCountBtn)
            if ("menu" !in added) omnibarPrimaryRow.addView(menuBtn)
            structuralPlan.primaryButtons.filter { it.slotId !in added }.forEach { btn ->
                val v = viewFor(btn)
                v.layoutParams = LinearLayout.LayoutParams(UiKit.dp(this, 36), UiKit.dp(this, 36))
                omnibarPrimaryRow.addView(v)
            }

            structuralPlan.overflowButtons.forEach { btn ->
                val v = viewFor(btn)
                v.layoutParams = LinearLayout.LayoutParams(0, UiKit.dp(this, 34), 1f)
                secondaryActionBar.addView(v)
            }
        }
        extensionUi.indicatorButton.visibility = if (barSchema.showExtensions) extensionUi.indicatorButton.visibility else View.GONE

        // Toggle visibility only on focus transitions so addressPill keeps focus & IME without crashing.
        addressPill.visibility = View.VISIBLE
        if (focusPlan.addressBarExpanded) {
            tabCountBtn.visibility = View.VISIBLE
            menuBtn.visibility = View.VISIBLE
            allOptionalViews.forEach { it.visibility = View.GONE }
            focusPlan.primaryButtons.forEach { btn ->
                if (btn in structuralPlan.primaryButtons) {
                    viewFor(btn).visibility = View.VISIBLE
                }
            }
            secondaryActionBar.visibility = View.GONE
        } else {
            tabCountBtn.visibility = View.VISIBLE
            menuBtn.visibility = View.VISIBLE
            allOptionalViews.forEach { it.visibility = View.GONE }
            structuralPlan.primaryButtons.forEach { viewFor(it).visibility = View.VISIBLE }
            structuralPlan.overflowButtons.forEach { viewFor(it).visibility = View.VISIBLE }
            secondaryActionBar.visibility = if (structuralPlan.overflowButtons.isNotEmpty()) View.VISIBLE else View.GONE
        }
    }

    private fun removeBarOptionNotice(name: String) {
        app.prefs.syncCurrentToActiveProfile()
        updateChrome()
        SlideNotice.show(this, "Hid $name button (restore in Settings)", "sliders")
    }

    private fun barIconButton(
        kind: String,
        color: Int,
        onClick: () -> Unit,
        onLongRemove: (() -> Unit)? = null
    ): ImageView {
        return ImageView(this).apply {
            setImageDrawable(UiKit.iconDrawable(kind, color))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(this@MainActivity, 36), UiKit.dp(this@MainActivity, 36))
            setPadding(UiKit.dp(this@MainActivity, 7), UiKit.dp(this@MainActivity, 7), UiKit.dp(this@MainActivity, 7), UiKit.dp(this@MainActivity, 7))
            setOnClickListener { AnimKit.animateTap(this, onClick) }
            if (onLongRemove != null) {
                setOnLongClickListener {
                    AnimKit.animateTap(this) { onLongRemove() }
                    true
                }
            }
        }
    }

    private fun buildFindInPageBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(UiKit.BG_BAR)
            setPadding(UiKit.dp(this@MainActivity, 10), UiKit.dp(this@MainActivity, 7), UiKit.dp(this@MainActivity, 10), UiKit.dp(this@MainActivity, 7))
            visibility = View.GONE
        }
        findInput = EditText(this).apply {
            hint = "Find in page..."
            setHintTextColor(UiKit.TEXT_MUTED)
            setTextColor(UiKit.TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = UiKit.font(this@MainActivity)
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = UiKit.roundedBg(this@MainActivity, UiKit.BG_CARD, 11, UiKit.BORDER_LIGHT)
            setPadding(UiKit.dp(this@MainActivity, 12), UiKit.dp(this@MainActivity, 8), UiKit.dp(this@MainActivity, 12), UiKit.dp(this@MainActivity, 8))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = UiKit.dp(this@MainActivity, 6)
            }
            setOnEditorActionListener { _, _, _ ->
                runFind(backwards = false)
                true
            }
        }
        val prevBtn = UiKit.pillButton(this, "Prev", UiKit.BG_CARD, UiKit.TEXT_PRIMARY, UiKit.BORDER_LIGHT) { runFind(backwards = true) }
        val nextBtn = UiKit.pillButton(this, "Next", UiKit.BG_CARD, UiKit.TEXT_PRIMARY, UiKit.BORDER_LIGHT) { runFind(backwards = false) }
        val closeBtn = ImageView(this).apply {
            setImageDrawable(UiKit.iconDrawable("close", UiKit.TEXT_SECONDARY))
            background = UiKit.roundedBg(this@MainActivity, UiKit.BG_CARD, 10, UiKit.BORDER_LIGHT)
            setPadding(UiKit.dp(this@MainActivity, 8), UiKit.dp(this@MainActivity, 8), UiKit.dp(this@MainActivity, 8), UiKit.dp(this@MainActivity, 8))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(this@MainActivity, 34), UiKit.dp(this@MainActivity, 34))
            setOnClickListener {
                app.tabManager.getActiveTab()?.session?.finder?.clear()
                findInput.setText("")
                AnimKit.animateSheetExit(findBar) { findBar.visibility = View.GONE }
                hideKeyboard()
            }
        }
        bar.addView(findInput)
        bar.addView(prevBtn)
        bar.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(this@MainActivity, 5), 1) })
        bar.addView(nextBtn)
        bar.addView(View(this@MainActivity).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(this@MainActivity, 5), 1) })
        bar.addView(closeBtn)
        return bar
    }

    private fun runFind(backwards: Boolean) {
        val q = findInput.text.toString().trim()
        if (q.isEmpty()) return
        val flags = if (backwards) GeckoSession.FINDER_FIND_BACKWARDS else 0
        app.tabManager.getActiveTab()?.session?.finder?.find(q, flags)
    }

    private fun purgeGoogleAuthCookies() {
        if (!app.isGeckoReady()) return
        try {
            val flags = org.mozilla.geckoview.StorageController.ClearFlags.COOKIES or org.mozilla.geckoview.StorageController.ClearFlags.AUTH_SESSIONS
            app.geckoRuntime.storageController.clearDataFromHost("accounts.google.com", flags)
            app.geckoRuntime.storageController.clearDataFromHost("google.com", flags)
        } catch (_: Exception) {}
    }

    private fun cancelPendingGoogleAuthPurge() {
        pendingGoogleAuthPurge?.let { rootLayout.removeCallbacks(it) }
        pendingGoogleAuthPurge = null
    }

    private fun scheduleSettledGoogleAuthPurge(tab: TabItem) {
        cancelPendingGoogleAuthPurge()
        val task = Runnable {
            pendingGoogleAuthPurge = null
            if (isFinishing || isDestroyed) return@Runnable
            val isolateGoogle = app.prefs.isolateGoogleAuthToSite || app.prefs.blockGoogleSso
            if (GoogleSsoIsolationPolicy.shouldSchedulePostOAuthPurge(isolateGoogle, tab.visitedGoogleAuth, tab.url)) {
                tab.visitedGoogleAuth = false
                googleAuthSessionDirty = false
                purgeGoogleAuthCookies()
            }
        }
        pendingGoogleAuthPurge = task
        rootLayout.postDelayed(task, 1500L)
    }

    private fun handleSmartBack(tab: TabItem) {
        if (tab.isHome) return
        val hasOpener = app.tabManager.hasLiveOpener(tab)
        val action = backNavTracker.onBackRequested(
            nowMs = android.os.SystemClock.uptimeMillis(),
            currentUrl = tab.url,
            canGoBack = tab.canGoBack,
            hasOpenerTab = hasOpener
        )
        when (action) {
            BackNavigationAction.IGNORE_BOUNCE -> return
            BackNavigationAction.GO_BACK -> {
                _geckoView?.let { AnimKit.animateTabSwitch(it, direction = -1) }
                tab.session?.goBack()
            }
            BackNavigationAction.STOP_AND_GO_BACK -> {
                tab.session?.stop()
                tab.session?.goBack()
            }
            BackNavigationAction.CLOSE_TO_OPENER -> {
                tab.session?.stop()
                val opener = app.tabManager.closeTabAndReturnToOpener(tab.id, ::bindSessionDelegates)
                if (opener != null) {
                    attachActiveTab(forceResume = true, animateKind = "switch")
                } else {
                    goHome(tab)
                }
            }
            BackNavigationAction.ESCAPE_TO_HOME -> {
                tab.session?.stop()
                goHome(tab)
            }
        }
    }

    private fun ensureNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = androidx.core.content.ContextCompat.checkSelfPermission(
                this,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!granted) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), REQ_POST_NOTIFICATIONS)
                    }
                }
            }
        }
    }

    private fun wireShieldCallbacks() {
        app.shieldBridge.onCredentialDetected = { url, title, username, password ->
            showSavePasswordPrompt(url, title, username, password)
        }
        app.shieldBridge.onBlockedHit = { count ->
            if (!isFinishing && !isDestroyed) {
                app.tabManager.getActiveTab()?.let { it.blockedOnTab += count }
            }
        }
        app.nsfwGuardBridge.onNsfwBlocked = { _ ->
            if (!isFinishing && !isDestroyed) {
                SlideNotice.show(this, "Blocked by adult content filter", "filter", UiKit.COLOR_DANGER)
            }
        }
        app.shieldBridge.onRulesSyncedToEngine = {
            if (!isFinishing && !isDestroyed) {
                homeManager.refreshStatsAndClock()
            }
        }
    }

    private fun enterHomeLayoutEditMode() {
        val tab = app.tabManager.getActiveTab()
        if (tab != null && !tab.isHome) {
            goHome(tab)
        }
        homeManager.enterEditMode()
    }

    private fun showAddShortcutDialog(onAdded: (() -> Unit)? = null) {
        val accent = app.prefs.accent.hex
        val soft = app.prefs.accent.softHex
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val nameEt = UiKit.styledEditText(this, "Name (e.g. GitHub)")
        val urlEt = UiKit.styledEditText(this, "Address (e.g. https://github.com)")

        // Quick-fill preset chips so adding common shortcuts takes 1 tap
        box.addView(UiKit.label(this, "Quick fill", 11f, UiKit.TEXT_MUTED, bold = true))
        box.addView(UiKit.spacer(this, 6))
        val presetScroll = android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val presets = listOf(
            "GitHub" to "https://github.com",
            "YouTube" to "https://www.youtube.com",
            "Reddit" to "https://www.reddit.com",
            "Wikipedia" to "https://www.wikipedia.org",
            "DuckDuckGo" to "https://duckduckgo.com"
        )
        presets.forEachIndexed { idx, (pName, pUrl) ->
            presetRow.addView(UiKit.pillButton(this, pName, soft, accent) {
                nameEt.setText(pName)
                urlEt.setText(pUrl)
                urlEt.setSelection(urlEt.text.length)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (idx > 0) marginStart = UiKit.dp(this@MainActivity, 6)
                }
            })
        }
        presetScroll.addView(presetRow)
        box.addView(presetScroll)
        box.addView(UiKit.spacer(this, 10))
        box.addView(nameEt)
        box.addView(UiKit.spacer(this, 8))
        box.addView(urlEt)
        UiKit.showModalDialog(
            context = this,
            title = "Add shortcut",
            content = box,
            positiveText = "Add",
            negativeText = "Cancel",
            accentColor = accent,
            onPositive = {
                val u = urlEt.text.toString().trim()
                if (u.isNotEmpty()) {
                    app.prefs.addHomeShortcut(nameEt.text.toString().trim().ifBlank { u }, u)
                    app.prefs.syncCurrentToActiveProfile()
                    homeManager.refresh(forceRebuild = true)
                    onAdded?.invoke()
                    SlideNotice.show(this, "Shortcut added", "check")
                }
            }
        )
    }

    private fun buildSuggestionsPanel(): LinearLayout {
        val accent = app.prefs.accent.hex
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            if (app.prefs.glassModeEnabled) {
                background = UiKit.glassBg(this@MainActivity, UiKit.BG_BAR, UiKit.BORDER_SUBTLE, 16, UiKit.BORDER_SUBTLE)
            } else {
                setBackgroundColor(UiKit.BG_BAR)
            }
            visibility = View.GONE
            setPadding(UiKit.dp(this@MainActivity, 12), UiKit.dp(this@MainActivity, 6), UiKit.dp(this@MainActivity, 12), UiKit.dp(this@MainActivity, 6))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        suggestionsHeaderTv = UiKit.label(this, "", 11.5f, UiKit.TEXT_SECONDARY).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        suggestionsEnginePill = UiKit.label(this, "Engine: ${app.prefs.activeSearchProvider.displayName}", 11.5f, accent, bold = true).apply {
            background = UiKit.roundedBg(this@MainActivity, app.prefs.accent.softHex, 10, accent)
            setPadding(UiKit.dp(this@MainActivity, 10), UiKit.dp(this@MainActivity, 4), UiKit.dp(this@MainActivity, 10), UiKit.dp(this@MainActivity, 4))
            setOnClickListener {
                AnimKit.animateTap(this) {
                    hideKeyboard()
                    showQuickSearchEnginePicker()
                }
            }
        }
        headerRow.addView(suggestionsHeaderTv)
        headerRow.addView(suggestionsEnginePill)
        headerRow.addView(ImageView(this).apply {
            setImageDrawable(UiKit.iconDrawable("refresh", UiKit.TEXT_SECONDARY))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(this@MainActivity, 30), UiKit.dp(this@MainActivity, 30)).apply {
                marginStart = UiKit.dp(this@MainActivity, 7)
            }
            setPadding(UiKit.dp(this@MainActivity, 6), UiKit.dp(this@MainActivity, 6), UiKit.dp(this@MainActivity, 6), UiKit.dp(this@MainActivity, 6))
            contentDescription = "Refresh recent searches"
            setOnClickListener {
                AnimKit.animateTap(this) {
                    if (searchOverlayOpen) renderRecentSearchOverlay()
                    else showFocusedAddressBarHelper(urlInput.text.toString())
                }
            }
        })
        clearRecentSearchesBtn = ImageView(this).apply {
            setImageDrawable(UiKit.iconDrawable("trash", UiKit.TEXT_SECONDARY))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(this@MainActivity, 30), UiKit.dp(this@MainActivity, 30)).apply {
                marginStart = UiKit.dp(this@MainActivity, 3)
            }
            setPadding(UiKit.dp(this@MainActivity, 6), UiKit.dp(this@MainActivity, 6), UiKit.dp(this@MainActivity, 6), UiKit.dp(this@MainActivity, 6))
            contentDescription = "Clear recent searches"
            visibility = View.GONE
            setOnClickListener {
                AnimKit.animateTap(this) {
                    UiKit.showModalDialog(
                        context = this@MainActivity,
                        title = "Clear recent searches?",
                        content = UiKit.label(this@MainActivity, "This removes the saved list of your ten recent non-private searches.", 13f, UiKit.TEXT_SECONDARY),
                        positiveText = "Clear",
                        negativeText = "Cancel",
                        accentColor = UiKit.COLOR_DANGER,
                        onPositive = {
                            app.prefs.clearRecentSearches()
                            renderRecentSearchOverlay()
                        }
                    )
                }
            }
        }
        headerRow.addView(clearRecentSearchesBtn)
        panel.addView(headerRow)

        suggestionsListContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        val suggestionsScroll = android.widget.ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            addView(suggestionsListContainer)
        }
        panel.addView(suggestionsScroll)
        return panel
    }

    private fun showFocusedAddressBarHelper(rawText: String) {
        if (!::suggestionsPanel.isInitialized) return
        if (searchOverlayOpen && rawText.isBlank()) {
            renderRecentSearchOverlay()
            return
        }
        if (::clearRecentSearchesBtn.isInitialized) clearRecentSearchesBtn.visibility = View.GONE
        val provider = app.prefs.activeSearchProvider
        val activeTab = app.tabManager.getActiveTab()
        val isPrivateCtx = activeTab?.isPrivate == true || app.prefs.privateSearchMode
        val suggestionsOn = app.prefs.searchSuggestionsEnabled

        suggestionsEnginePill.text = "Engine: ${provider.displayName}"
        if (!suggestionsOn || isPrivateCtx || !provider.supportsSuggestions) {
            suggestionsHeaderTv.text = ""
            suggestionsHeaderTv.visibility = View.GONE
            suggestionsListContainer.removeAllViews()
            hideAddressBarSuggestions()
            return
        }
        suggestionsHeaderTv.visibility = View.VISIBLE
        suggestionsHeaderTv.text = "Suggestions via ${provider.displayName}"
        val shouldAnimatePanel = suggestionsPanel.visibility != View.VISIBLE || searchPanelExitPending
        searchPanelExitPending = false
        suggestionsPanel.visibility = View.VISIBLE
        if (shouldAnimatePanel) AnimKit.animateSearchOverlayEntry(suggestionsPanel)

        searchSuggestionClient.requestSuggestions(
            provider = provider,
            rawInput = rawText,
            suggestionsEnabled = suggestionsOn,
            isPrivateContext = isPrivateCtx
        ) { providerName, items ->
            if (!urlInput.hasFocus()) {
                hideAddressBarSuggestions()
                return@requestSuggestions
            }
            suggestionsListContainer.removeAllViews()
            if (items.isNotEmpty()) {
                suggestionsHeaderTv.text = "Suggestions via $providerName"
                items.forEachIndexed { idx, suggestion ->
                    if (idx > 0) suggestionsListContainer.addView(UiKit.divider(this@MainActivity, 4))
                    val row = LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(UiKit.dp(this@MainActivity, 4), UiKit.dp(this@MainActivity, 8), UiKit.dp(this@MainActivity, 4), UiKit.dp(this@MainActivity, 8))
                        setOnTouchListener { _, event ->
                            if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                                app.speculativeConnect(suggestion)
                            }
                            false
                        }
                        setOnClickListener {
                            AnimKit.animateTap(this) {
                                hideAddressBarSuggestions()
                                urlInput.setText(suggestion)
                                urlInput.clearFocus()
                                navigateInput(suggestion)
                            }
                        }
                    }
                    row.addView(ImageView(this@MainActivity).apply {
                        setImageDrawable(UiKit.iconDrawable("search", UiKit.TEXT_SECONDARY))
                        layoutParams = LinearLayout.LayoutParams(UiKit.dp(this@MainActivity, 15), UiKit.dp(this@MainActivity, 15)).apply {
                            marginEnd = UiKit.dp(this@MainActivity, 9)
                        }
                    })
                    row.addView(UiKit.label(this@MainActivity, suggestion, 13.5f, UiKit.TEXT_PRIMARY).apply {
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    suggestionsListContainer.addView(row)
                }
            }
        }
    }

    private fun renderRecentSearchOverlay() {
        if (!::suggestionsPanel.isInitialized || !searchOverlayOpen) return
        val shouldAnimatePanel = suggestionsPanel.visibility != View.VISIBLE || searchPanelExitPending
        searchPanelExitPending = false
        searchSuggestionClient.cancel()
        suggestionsHeaderTv.visibility = View.VISIBLE
        suggestionsHeaderTv.text = "Recent searches"
        suggestionsEnginePill.text = "Engine: ${app.prefs.activeSearchProvider.displayName}"
        suggestionsListContainer.removeAllViews()
        val items = if (app.tabManager.getActiveTab()?.isPrivate == true || app.prefs.privateSearchMode) emptyList() else app.prefs.getRecentSearches()
        clearRecentSearchesBtn.visibility = if (items.isNotEmpty()) View.VISIBLE else View.GONE
        if (items.isEmpty()) {
            suggestionsListContainer.addView(UiKit.label(this, "No recent searches yet", 13f, UiKit.TEXT_SECONDARY).apply {
                setPadding(UiKit.dp(this@MainActivity, 8), UiKit.dp(this@MainActivity, 18), UiKit.dp(this@MainActivity, 8), UiKit.dp(this@MainActivity, 18))
            })
        } else {
            items.take(10).forEachIndexed { index, query ->
                if (index > 0) suggestionsListContainer.addView(UiKit.divider(this, 8))
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(UiKit.dp(this@MainActivity, 8), UiKit.dp(this@MainActivity, 11), UiKit.dp(this@MainActivity, 8), UiKit.dp(this@MainActivity, 11))
                    setOnClickListener {
                        AnimKit.animateTap(this) {
                            searchOverlayOpen = false
                            urlInput.setText(query)
                            urlInput.clearFocus()
                            navigateInput(query)
                        }
                    }
                }
                row.addView(ImageView(this).apply {
                    setImageDrawable(UiKit.iconDrawable("history", UiKit.TEXT_SECONDARY))
                    layoutParams = LinearLayout.LayoutParams(UiKit.dp(this@MainActivity, 17), UiKit.dp(this@MainActivity, 17)).apply { marginEnd = UiKit.dp(this@MainActivity, 12) }
                })
                row.addView(UiKit.label(this, query, 13.5f, UiKit.TEXT_PRIMARY).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                })
                suggestionsListContainer.addView(row)
            }
        }
        val imageRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiKit.dp(this@MainActivity, 8), UiKit.dp(this@MainActivity, 13), UiKit.dp(this@MainActivity, 8), UiKit.dp(this@MainActivity, 13))
            setOnClickListener { AnimKit.animateTap(this) { launchVisualSearch() } }
        }
        imageRow.addView(ImageView(this).apply {
            setImageDrawable(UiKit.iconDrawable("lens", app.prefs.accent.hex))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(this@MainActivity, 18), UiKit.dp(this@MainActivity, 18)).apply { marginEnd = UiKit.dp(this@MainActivity, 12) }
        })
        imageRow.addView(UiKit.label(this, "Search with an image", 13f, UiKit.TEXT_PRIMARY))
        suggestionsListContainer.addView(UiKit.divider(this, 10))
        suggestionsListContainer.addView(imageRow)
        suggestionsPanel.visibility = View.VISIBLE
        val available = (rootLayout.height - omnibarContainer.height - UiKit.dp(this, 12)).coerceAtLeast(UiKit.dp(this, 220))
        suggestionsPanel.layoutParams = (suggestionsPanel.layoutParams as? LinearLayout.LayoutParams ?: LinearLayout.LayoutParams(-1, -2)).apply { height = available }
        (suggestionsPanel.getChildAt(1) as? android.widget.ScrollView)?.let { scroll ->
            scroll.layoutParams = (scroll.layoutParams as? LinearLayout.LayoutParams ?: LinearLayout.LayoutParams(-1, -2)).apply {
                height = (available - UiKit.dp(this@MainActivity, 48)).coerceAtLeast(UiKit.dp(this@MainActivity, 120))
            }
        }
        if (shouldAnimatePanel) AnimKit.animateSearchOverlayEntry(suggestionsPanel)
    }

    private fun dismissSearchOverlay(restoreUrl: Boolean) {
        if (!searchOverlayOpen) return
        searchOverlayOpen = false
        searchSuggestionClient.cancel()
        if (::clearRecentSearchesBtn.isInitialized) clearRecentSearchesBtn.visibility = View.GONE
        if (restoreUrl) {
            val restored = app.tabManager.getActiveTab()?.url?.takeIf { it.startsWith("http") } ?: searchOverlayReturnUrl
            suppressSearchOverlayWatcher = true
            urlInput.setText(restored)
            urlInput.setSelection(urlInput.text.length)
            suppressSearchOverlayWatcher = false
        }
        hideKeyboard()
        urlInput.clearFocus()
        hideAddressBarSuggestions()
    }

    private fun resetSuggestionsPanelLayout() {
        if (!::suggestionsPanel.isInitialized) return
        suggestionsPanel.layoutParams = (suggestionsPanel.layoutParams as? LinearLayout.LayoutParams
            ?: LinearLayout.LayoutParams(-1, -2)).apply {
            height = LinearLayout.LayoutParams.WRAP_CONTENT
        }
        (suggestionsPanel.getChildAt(1) as? android.widget.ScrollView)?.let { scroll ->
            scroll.layoutParams = (scroll.layoutParams as? LinearLayout.LayoutParams
                ?: LinearLayout.LayoutParams(-1, -2)).apply {
                height = LinearLayout.LayoutParams.WRAP_CONTENT
            }
        }
    }

    private fun hideAddressBarSuggestions() {
        searchOverlayOpen = false
        if (::clearRecentSearchesBtn.isInitialized) clearRecentSearchesBtn.visibility = View.GONE
        searchSuggestionClient.cancel()
        if (!::suggestionsPanel.isInitialized) return
        if (suggestionsPanel.visibility != View.VISIBLE || searchPanelExitPending) {
            if (suggestionsPanel.visibility != View.VISIBLE) {
                suggestionsListContainer.removeAllViews()
                resetSuggestionsPanelLayout()
            }
            return
        }
        searchPanelExitPending = true
        AnimKit.animateSearchOverlayExit(suggestionsPanel) {
            searchPanelExitPending = false
            suggestionsPanel.visibility = View.GONE
            suggestionsPanel.alpha = 1f
            suggestionsPanel.translationY = 0f
            suggestionsPanel.scaleY = 1f
            suggestionsListContainer.removeAllViews()
            resetSuggestionsPanelLayout()
        }
    }

    private fun showQuickSearchEnginePicker() {
        SearchEngineDialogs.showProviderPicker(this, app) {
            homeManager.refresh(forceRebuild = true)
            updateNativeSearchWidgets()
            updateChrome()
            _settingsController?.refreshIfOpen()
            if (::suggestionsEnginePill.isInitialized) {
                suggestionsEnginePill.text = "Engine: ${app.prefs.activeSearchProvider.displayName}"
            }
        }
    }

    private fun captureActiveThumbnail(onDone: (() -> Unit)? = null) {
        val tab = app.tabManager.getActiveTab()
        val gv = _geckoView
        if (tab == null || tab.isHome || tab.isPrivate || gv == null ||
            gv.visibility != View.VISIBLE || tab.session == null || gv.session !== tab.session) {
            onDone?.invoke()
            return
        }
        // Throttle captures rather than queueing full-resolution page bitmaps under rapid tab taps.
        if (!thumbnailWorkInFlight.compareAndSet(false, true)) {
            onDone?.invoke()
            return
        }

        val requestedTabId = tab.id
        val requestedUrl = tab.url
        val requestedSession = tab.session
        val snapshotGeneration = ++tab.snapshotGeneration
        var fired = false
        val finish = {
            if (!fired) {
                fired = true
                onDone?.invoke()
            }
        }
        if (onDone != null) {
            geckoView.postDelayed({ finish() }, 280L)
        }

        fun releaseCapture() {
            thumbnailWorkInFlight.set(false)
            runOnUiThread { finish() }
        }

        try {
            gv.capturePixels().accept(
                { bmp ->
                    val captureStillBelongsToTab = tab.id == requestedTabId &&
                        app.tabManager.activeTabId == requestedTabId &&
                        tab.url == requestedUrl &&
                        tab.session === requestedSession &&
                        gv.session === requestedSession
                    if (!captureStillBelongsToTab || bmp == null || bmp.isRecycled ||
                        bmp.width <= 0 || bmp.height <= 0) {
                        if (bmp != null && !bmp.isRecycled) bmp.recycle()
                        releaseCapture()
                        return@accept
                    }

                    try {
                        thumbnailExecutor.execute {
                            var scaled: Bitmap? = null
                            var savedFileName: String? = null
                            try {
                                val targetW = 360
                                val targetH = ((bmp.height.toFloat() / bmp.width.toFloat()) * targetW)
                                    .toInt().coerceIn(200, 720)
                                val resized = Bitmap.createScaledBitmap(bmp, targetW, targetH, true)
                                scaled = if (resized.config == Bitmap.Config.RGB_565) {
                                    resized
                                } else {
                                    resized.copy(Bitmap.Config.RGB_565, false)
                                }
                                if (resized !== bmp && resized !== scaled && !resized.isRecycled) {
                                    resized.recycle()
                                }
                                if (bmp !== scaled && !bmp.isRecycled) bmp.recycle()

                                scaled?.let { preview ->
                                    savedFileName = TabPreviewStore.save(
                                        this@MainActivity,
                                        requestedTabId,
                                        System.currentTimeMillis(),
                                        preview
                                    )
                                }
                            } catch (_: Exception) {
                                if (!bmp.isRecycled && bmp !== scaled) {
                                    try { bmp.recycle() } catch (_: Exception) {}
                                }
                            }

                            runOnUiThread {
                                thumbnailWorkInFlight.set(false)
                                val stillCurrent = !isFinishing && !isDestroyed &&
                                    tab.snapshotGeneration == snapshotGeneration &&
                                    tab.url == requestedUrl &&
                                    app.tabManager.tabs.any { it.id == requestedTabId } &&
                                    !tab.isPrivate
                                val preview = scaled
                                if (stillCurrent && preview != null && !preview.isRecycled) {
                                    val old = tab.thumbnail
                                    tab.thumbnail = preview
                                    if (old != null && old !== preview && !old.isRecycled) old.recycle()
                                    tab.hasRecordedPage = true
                                    tab.previewUrl = requestedUrl
                                    tab.previewTitle = tab.title
                                    if (savedFileName != null) {
                                        val previous = tab.previewFileName
                                        tab.previewFileName = savedFileName
                                        app.tabManager.persistTabs()
                                        if (previous != savedFileName) {
                                            TabPreviewStore.delete(this@MainActivity, requestedTabId, previous)
                                        }
                                    }
                                    if (tab.id == app.tabManager.activeTabId &&
                                        recordedPreviewOverlay.visibility == View.VISIBLE) {
                                        renderRecordedPagePreview(tab)
                                    }
                                } else {
                                    if (preview != null && !preview.isRecycled) preview.recycle()
                                    savedFileName?.let {
                                        TabPreviewStore.delete(this@MainActivity, requestedTabId, it)
                                    }
                                }
                                finish()
                            }
                        }
                    } catch (_: Exception) {
                        if (!bmp.isRecycled) bmp.recycle()
                        releaseCapture()
                    }
                },
                {
                    releaseCapture()
                }
            )
        } catch (_: Exception) {
            thumbnailWorkInFlight.set(false)
            finish()
        }
    }

    private fun errorReasonLabel(code: Int): String = when (code) {
        WebRequestError.ERROR_UNKNOWN_HOST -> "Server not found"
        WebRequestError.ERROR_OFFLINE -> "Device is offline"
        WebRequestError.ERROR_NET_TIMEOUT -> "Connection timed out"
        WebRequestError.ERROR_CONNECTION_REFUSED -> "Connection refused"
        WebRequestError.ERROR_NET_RESET, WebRequestError.ERROR_NET_INTERRUPT -> "Connection interrupted"
        WebRequestError.ERROR_SECURITY_SSL, WebRequestError.ERROR_SECURITY_BAD_CERT -> "Secure connection failed"
        WebRequestError.ERROR_REDIRECT_LOOP -> "Too many redirects"
        WebRequestError.ERROR_MALFORMED_URI, WebRequestError.ERROR_UNKNOWN_PROTOCOL -> "Invalid web address"
        else -> "Page could not be loaded ($code)"
    }

    private fun isInternetAvailable(): Boolean {
        return try {
            val cm = getSystemService(CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            // INTERNET means Android believes this network can carry internet traffic.
            // VALIDATED is only a platform probe result; requiring it rejects usable mobile
            // networks, VPNs and networks that are still validating.
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            false
        }
    }

    private fun registerNetworkCallback() {
        if (networkCallback != null) return
        val manager = getSystemService(CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = scheduleNetworkStateSync()
            override fun onLost(network: Network) = scheduleNetworkStateSync()
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) =
                scheduleNetworkStateSync()
        }
        try {
            manager.registerDefaultNetworkCallback(callback)
            networkCallback = callback
        } catch (_: Exception) {
            networkCallback = null
        }
    }

    private fun unregisterNetworkCallback() {
        pendingNetworkSync?.let { networkStateHandler.removeCallbacks(it) }
        pendingNetworkSync = null
        val callback = networkCallback ?: return
        networkCallback = null
        try {
            (getSystemService(CONNECTIVITY_SERVICE) as? ConnectivityManager)
                ?.unregisterNetworkCallback(callback)
        } catch (_: Exception) {}
    }

    /** Coalesce connectivity callbacks; state checks are capped at five per second. */
    private fun scheduleNetworkStateSync() {
        pendingNetworkSync?.let { networkStateHandler.removeCallbacks(it) }
        val task = Runnable {
            pendingNetworkSync = null
            syncNetworkAvailability()
        }
        pendingNetworkSync = task
        networkStateHandler.postDelayed(task, 200L)
    }

    private fun syncNetworkAvailability() {
        if (!::app.isInitialized || isFinishing || isDestroyed) return
        val available = isInternetAvailable()
        app.tabManager.setNetworkAvailable(available)
        if (available) {
            val tab = app.tabManager.getActiveTab()
            if (tab?.pendingNavigationUrl != null && !tab.isLoading) {
                attachActiveTab(forceResume = true, animateKind = "none")
            }
        } else {
            updateChrome()
        }
    }

    private fun renderRecordedPagePreview(tab: TabItem) {
        val online = isInternetAvailable()
        val existingBitmap = tab.thumbnail?.takeUnless { it.isRecycled }
        val initialKey = buildString {
            append(tab.id).append('|')
            append(tab.previewFileName.orEmpty()).append('|')
            append(tab.previewTitle).append('|').append(tab.previewUrl).append('|')
            append(tab.hasRecordedPage).append('|').append(online).append('|')
            append(existingBitmap?.let { System.identityHashCode(it) } ?: 0)
        }
        // updateChrome() runs for many unrelated state changes. Avoid re-decoding a
        // saved thumbnail and re-binding identical text on every toolbar refresh.
        if (initialKey == lastRecordedPreviewRenderKey) return

        val bitmap = if (tab.isPrivate) {
            null
        } else {
            existingBitmap ?: TabPreviewStore.load(this, tab.id, tab.previewFileName)?.also {
                tab.thumbnail = it
            }
        }
        recordedPreviewImage.setImageBitmap(bitmap)
        recordedPreviewImage.setBackgroundColor(UiKit.BG_BASE)
        recordedPreviewTitle.text = tab.previewTitle.ifBlank {
            tab.title.ifBlank { "Saved page" }
        }
        recordedPreviewUrl.text = tab.previewUrl.ifBlank { tab.url }
        val hasVisualRecord = tab.hasRecordedPage && !tab.isPrivate &&
            (bitmap != null || tab.previewFileName != null)
        recordedPreviewStatus.text = when {
            online && hasVisualRecord ->
                "Reconnecting… your recorded page is being resumed."
            online ->
                "Reconnecting… destination is queued."
            hasVisualRecord ->
                "Waiting for internet · your page record is preserved."
            else ->
                "Waiting for internet · destination is queued."
        }
        lastRecordedPreviewRenderKey = buildString {
            append(tab.id).append('|')
            append(tab.previewFileName.orEmpty()).append('|')
            append(tab.previewTitle).append('|').append(tab.previewUrl).append('|')
            append(tab.hasRecordedPage).append('|').append(online).append('|')
            append(bitmap?.let { System.identityHashCode(it) } ?: 0)
        }
    }

    private fun buildErrorPageDataUri(failedUrl: String, errorCode: Int, forceOffline: Boolean = false): String {
        val accentHex = String.format("#%06X", 0xFFFFFF and app.prefs.accent.hex)
        val offline = forceOffline || !isInternetAvailable()
        return BrowserErrorPageBuilder.buildErrorPageDataUri(
            failedUrl = failedUrl,
            errorCode = errorCode,
            isOffline = offline,
            isLightMode = UiKit.isLightMode,
            accentHex = accentHex
        )
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_GECKO_ANDROID_PERMS) {
            val cb = pendingAndroidPermCallback
            pendingAndroidPermCallback = null
            if (cb != null) {
                val allGranted = grantResults.isNotEmpty() && grantResults.all { it == android.content.pm.PackageManager.PERMISSION_GRANTED }
                if (allGranted) cb.grant() else cb.reject()
            }
        }
    }

    /** Copies the currently visible GeckoView viewport. GeckoView's native context-menu callback
     * does not expose the targeted media element's bounds, so this is intentionally labelled as
     * a page snapshot rather than claiming to crop an exact video frame.
     */
    private fun copyVisiblePageSnapshot() {
        val view = _geckoView
        if (view == null) {
            SlideNotice.show(this, "The page is not ready to capture", "close", UiKit.COLOR_WARN)
            return
        }
        try {
            view.capturePixels().accept(
                { bitmap ->
                    if (bitmap == null || isFinishing || isDestroyed) return@accept
                    Thread {
                        val snapshotUri = try {
                            val snapshotDir = File(cacheDir, "snapshots")
                            if (!snapshotDir.exists() && !snapshotDir.mkdirs()) {
                                throw IllegalStateException("Could not create snapshot cache")
                            }
                            val snapshotFile = File(snapshotDir, "page-${System.currentTimeMillis()}.png")
                            FileOutputStream(snapshotFile).use { out ->
                                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                                    throw IllegalStateException("Could not encode page snapshot")
                                }
                                out.flush()
                            }
                            snapshotDir.listFiles()
                                ?.sortedByDescending { it.lastModified() }
                                ?.drop(4)
                                ?.forEach { old -> try { old.delete() } catch (_: Exception) {} }
                            FileProvider.getUriForFile(this, "$packageName.fileprovider", snapshotFile)
                        } catch (_: Exception) { null }
                        try { bitmap.recycle() } catch (_: Exception) {}
                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            if (snapshotUri == null) {
                                SlideNotice.show(this, "Could not prepare the page snapshot", "close", UiKit.COLOR_DANGER)
                            } else {
                                try {
                                    val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                    clipboard.setPrimaryClip(
                                        android.content.ClipData.newUri(
                                            contentResolver,
                                            "Visible page snapshot",
                                            snapshotUri
                                        )
                                    )
                                    SlideNotice.show(this, "Visible page snapshot copied", "copy")
                                } catch (_: Exception) {
                                    SlideNotice.show(this, "Snapshot is ready, but clipboard copy failed", "close", UiKit.COLOR_WARN)
                                }
                            }
                        }
                    }.start()
                },
                {
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            SlideNotice.show(this, "Could not capture the visible page", "close", UiKit.COLOR_WARN)
                        }
                    }
                }
            )
        } catch (_: Exception) {
            SlideNotice.show(this, "Could not capture the visible page", "close", UiKit.COLOR_WARN)
        }
    }

    private fun copyTextToClipboard(label: String, value: String) {
        try {
            val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText(label, value))
            SlideNotice.show(this, "$label copied", "copy")
        } catch (_: Exception) {
            SlideNotice.show(this, "Could not copy $label", "close", UiKit.COLOR_WARN)
        }
    }

    private fun shareUrl(url: String, title: String) {
        try {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, url)
            }
            startActivity(Intent.createChooser(send, title))
        } catch (_: Exception) {
            SlideNotice.show(this, "No app is available to share this link", "close", UiKit.COLOR_WARN)
        }
    }

    /**
     * Saves the current GeckoView surface as a PNG in Pictures/Botova. For a video long-press
     * this includes the currently rendered frame; GeckoView does not expose the target element's
     * crop rectangle through ContextElement, so the saved image is the visible viewport.
     */
    private fun saveVisibleVideoFrame(kind: String = "video") {
        val view = _geckoView
        val activeTab = app.tabManager.getActiveTab()
        val activeSession = activeTab?.session
        if (view == null || activeSession == null || view.session !== activeSession) {
            SlideNotice.show(this, "The visible page is not ready to capture", "close", UiKit.COLOR_WARN)
            return
        }
        try {
            view.capturePixels().accept(
                { bitmap ->
                    if (bitmap == null) {
                        SlideNotice.show(this, "Could not capture the visible frame", "close", UiKit.COLOR_WARN)
                        return@accept
                    }
                    Thread({
                        var savedUri: Uri? = null
                        var failure: String? = null
                        try {
                            val fileName = "Botova-$kind-${System.currentTimeMillis()}.png"
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                val values = ContentValues().apply {
                                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                                    put(
                                        MediaStore.Images.Media.RELATIVE_PATH,
                                        Environment.DIRECTORY_PICTURES + "/Botova"
                                    )
                                    put(MediaStore.Images.Media.IS_PENDING, 1)
                                }
                                val uri = contentResolver.insert(
                                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                                    values
                                ) ?: throw IllegalStateException("Could not create image entry")
                                savedUri = uri
                                contentResolver.openOutputStream(uri)?.use { out ->
                                    if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                                        throw IllegalStateException("Could not encode PNG")
                                    }
                                } ?: throw IllegalStateException("Could not open image output")
                                val ready = ContentValues().apply {
                                    put(MediaStore.Images.Media.IS_PENDING, 0)
                                }
                                contentResolver.update(uri, ready, null, null)
                            } else {
                                val legacy = MediaStore.Images.Media.insertImage(
                                    contentResolver, bitmap, fileName, "Saved with Botova"
                                )
                                savedUri = legacy?.let(Uri::parse)
                                    ?: throw IllegalStateException("Could not save image")
                            }
                        } catch (error: Exception) {
                            failure = error.message ?: "Could not save image"
                            savedUri?.let { try { contentResolver.delete(it, null, null) } catch (_: Exception) {} }
                        } finally {
                            try { if (!bitmap.isRecycled) bitmap.recycle() } catch (_: Exception) {}
                        }
                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            if (savedUri != null) {
                                SlideNotice.show(this, "Frame saved to Pictures/Botova", "check")
                            } else {
                                SlideNotice.show(this, "Frame save failed: ${failure ?: "error"}", "close", UiKit.COLOR_DANGER)
                            }
                        }
                    }, "botova-frame-save").apply { isDaemon = true; start() }
                },
                {
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            SlideNotice.show(this, "Could not capture the visible frame", "close", UiKit.COLOR_WARN)
                        }
                    }
                }
            )
        } catch (_: Exception) {
            SlideNotice.show(this, "Could not capture the visible frame", "close", UiKit.COLOR_WARN)
        }
    }

    private fun bindSessionDelegates(tab: TabItem, session: GeckoSession) {
        session.scrollDelegate = object : GeckoSession.ScrollDelegate {
            override fun onScrollChanged(session: GeckoSession, scrollX: Int, scrollY: Int) {
                if (session === app.tabManager.getActiveTab()?.session) {
                    lastScrollY = scrollY
                }
            }
        }

        session.promptDelegate = BrowserPromptController(
            activity = this@MainActivity,
            tab = tab,
            accentColorProvider = { app.prefs.accent.hex },
            onOpenPolicyUrl = { policyUrl, isPriv ->
                app.tabManager.createTab(
                    url = policyUrl,
                    isPrivate = isPriv,
                    select = true,
                    delegateBinder = ::bindSessionDelegates
                )
                attachActiveTab(forceResume = true, animateKind = "create")
            },
            onFilePromptRequest = { requestSession, prompt ->
                val res = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                val staged = tab.stagedVisualUploadFile
                val requestHost = Uri.parse(tab.url).host?.lowercase()
                val expectedHost = tab.stagedVisualUploadHost
                val isIntendedVisualSearchPrompt =
                    staged != null &&
                    staged.exists() &&
                    tab.isPrivate &&
                    tab.id == app.tabManager.activeTabId &&
                    requestSession === tab.session &&
                    !expectedHost.isNullOrBlank() &&
                    (requestHost == expectedHost ||
                        requestHost == "www.$expectedHost" ||
                        expectedHost == "www.$requestHost")
                if (isIntendedVisualSearchPrompt) {
                    // Consume this tab's one-shot staged file before showing consent.
                    tab.stagedVisualUploadFile = null
                    tab.stagedVisualUploadHost = null
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Share selected image?")
                        .setMessage("The page at $requestHost will receive the sanitized image you chose for Visual Search. Continue?")
                        .setPositiveButton("Upload") { _, _ ->
                            res.complete(prompt.confirm(this@MainActivity, Uri.fromFile(staged!!)))
                        }
                        .setNegativeButton("Cancel") { _, _ ->
                            res.complete(prompt.dismiss())
                        }
                        .setOnCancelListener {
                            res.complete(prompt.dismiss())
                        }
                        .show()
                    res
                } else {
                    pendingFilePromptResult = res
                    pendingFilePromptObj = prompt
                    val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = prompt.mimeTypes?.firstOrNull()?.takeIf { it.isNotBlank() } ?: "*/*"
                    }
                    try {
                        @Suppress("DEPRECATION")
                        startActivityForResult(pick, REQ_WEB_FILE_UPLOAD)
                    } catch (_: Exception) {
                        pendingFilePromptResult = null
                        pendingFilePromptObj = null
                        res.complete(prompt.dismiss())
                    }
                    res
                }
            }
        )

        session.permissionDelegate = object : GeckoSession.PermissionDelegate {
            override fun onAndroidPermissionsRequest(
                session: GeckoSession,
                permissions: Array<out String>?,
                callback: GeckoSession.PermissionDelegate.Callback
            ) {
                if (permissions.isNullOrEmpty() || isFinishing || isDestroyed) {
                    callback.reject()
                    return
                }
                val missing = permissions.filter {
                    androidx.core.content.ContextCompat.checkSelfPermission(this@MainActivity, it) !=
                        android.content.pm.PackageManager.PERMISSION_GRANTED
                }
                if (missing.isEmpty()) {
                    callback.grant()
                    return
                }
                pendingAndroidPermCallback?.reject()
                pendingAndroidPermCallback = callback
                requestPermissions(missing.toTypedArray(), REQ_GECKO_ANDROID_PERMS)
            }

            override fun onContentPermissionRequest(
                session: GeckoSession,
                perm: GeckoSession.PermissionDelegate.ContentPermission
            ): GeckoResult<Int> {
                if (perm.permission == GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE ||
                    perm.permission == GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE
                ) {
                    return GeckoResult.fromValue(GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW)
                }
                val label = SitePermissionStore.permissionLabel(perm.permission)
                val origin = SitePermissionStore.normalizeOrigin(perm.uri)
                if (label == null || origin == null || isFinishing || isDestroyed) {
                    return GeckoResult.fromValue(GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY)
                }
                if (!perm.privateMode) {
                    app.prefs.sitePermissions.getDecision(origin, perm.permission)?.let { saved ->
                        return GeckoResult.fromValue(
                            if (saved) GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                            else GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
                        )
                    }
                }
                val res = GeckoResult<Int>()
                val waiterKey = "$origin|${perm.permission}|${perm.privateMode}"
                runOnUiThread {
                    // Re-check saved decision on UI thread in case a previous prompt just saved it
                    if (!perm.privateMode) {
                        app.prefs.sitePermissions.getDecision(origin, perm.permission)?.let { saved ->
                            val value = if (saved) GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                            else GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
                            try { app.geckoRuntime.storageController.setPermission(perm, value) } catch (_: Exception) {}
                            res.complete(value)
                            return@runOnUiThread
                        }
                    }
                    // Coalesce concurrent requests for the exact same (origin, permission) so only one dialog shows
                    val existingWaiters = pendingContentPermWaiters[waiterKey]
                    if (existingWaiters != null) {
                        existingWaiters.add(res)
                        return@runOnUiThread
                    }
                    val waiters = mutableListOf(res)
                    pendingContentPermWaiters[waiterKey] = waiters

                    val completed = java.util.concurrent.atomic.AtomicBoolean(false)
                    fun finishWith(allow: Boolean, remember: Boolean) {
                        if (completed.compareAndSet(false, true)) {
                            val list = pendingContentPermWaiters.remove(waiterKey) ?: waiters
                            val value = if (allow) GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                            else GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
                            if (remember && !perm.privateMode) {
                                app.prefs.sitePermissions.saveDecision(origin, perm.permission, allow, perm.privateMode)
                                try { app.geckoRuntime.storageController.setPermission(perm, value) } catch (_: Exception) {}
                            }
                            list.forEach { it.complete(value) }
                        }
                    }
                    val box = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
                    box.addView(UiKit.label(this@MainActivity, "$origin wants access to $label.", 12.5f, UiKit.TEXT_SECONDARY))
                    val rememberCheck = android.widget.CheckBox(this@MainActivity).apply {
                        text = "Remember for this site"
                        isChecked = !perm.privateMode
                        setTextColor(UiKit.TEXT_PRIMARY)
                        textSize = 12f
                    }
                    if (!perm.privateMode) {
                        box.addView(UiKit.spacer(this@MainActivity, 10))
                        box.addView(rememberCheck)
                    }
                    val dialog = UiKit.showModalDialog(
                        context = this@MainActivity,
                        title = "Allow $label?",
                        content = box,
                        positiveText = "Allow",
                        negativeText = "Deny",
                        accentColor = app.prefs.accent.hex,
                        onPositive = { finishWith(true, rememberCheck.isChecked) },
                        onNegative = { finishWith(false, rememberCheck.isChecked) }
                    )
                    dialog.setOnDismissListener { finishWith(false, false) }
                }
                return res
            }

            override fun onMediaPermissionRequest(
                session: GeckoSession,
                uri: String,
                video: Array<out GeckoSession.PermissionDelegate.MediaSource>?,
                audio: Array<out GeckoSession.PermissionDelegate.MediaSource>?,
                callback: GeckoSession.PermissionDelegate.MediaCallback
            ) {
                val origin = SitePermissionStore.normalizeOrigin(uri)
                val wantsVideo = !video.isNullOrEmpty()
                val wantsAudio = !audio.isNullOrEmpty()
                if (origin == null || (!wantsVideo && !wantsAudio) || isFinishing || isDestroyed) {
                    callback.reject()
                    return
                }
                val isPriv = tab.isPrivate
                val savedVideo = if (!isPriv && wantsVideo) app.prefs.sitePermissions.getDecision(origin, SitePermissionStore.PERMISSION_MEDIA_CAMERA) else null
                val savedAudio = if (!isPriv && wantsAudio) app.prefs.sitePermissions.getDecision(origin, SitePermissionStore.PERMISSION_MEDIA_MICROPHONE) else null
                if (!isPriv) {
                    val videoDenied = wantsVideo && savedVideo == false
                    val audioDenied = wantsAudio && savedAudio == false
                    if (videoDenied || audioDenied) {
                        callback.reject()
                        return
                    }
                    val videoReady = !wantsVideo || savedVideo == true
                    val audioReady = !wantsAudio || savedAudio == true
                    if (videoReady && audioReady) {
                        callback.grant(video?.firstOrNull(), audio?.firstOrNull())
                        return
                    }
                }
                val capability = when {
                    wantsVideo && wantsAudio -> "Camera and Microphone"
                    wantsVideo -> "Camera"
                    else -> "Microphone"
                }
                runOnUiThread {
                    if (!isPriv) {
                        val reVideo = if (wantsVideo) app.prefs.sitePermissions.getDecision(origin, SitePermissionStore.PERMISSION_MEDIA_CAMERA) else null
                        val reAudio = if (wantsAudio) app.prefs.sitePermissions.getDecision(origin, SitePermissionStore.PERMISSION_MEDIA_MICROPHONE) else null
                        if ((wantsVideo && reVideo == false) || (wantsAudio && reAudio == false)) {
                            callback.reject()
                            return@runOnUiThread
                        }
                        if ((!wantsVideo || reVideo == true) && (!wantsAudio || reAudio == true)) {
                            callback.grant(video?.firstOrNull(), audio?.firstOrNull())
                            return@runOnUiThread
                        }
                    }
                    val completed = java.util.concurrent.atomic.AtomicBoolean(false)
                    fun finishWith(allow: Boolean, remember: Boolean) {
                        if (completed.compareAndSet(false, true)) {
                            if (remember && !isPriv) {
                                if (wantsVideo) {
                                    app.prefs.sitePermissions.saveDecision(origin, SitePermissionStore.PERMISSION_MEDIA_CAMERA, allow, isPriv)
                                }
                                if (wantsAudio) {
                                    app.prefs.sitePermissions.saveDecision(origin, SitePermissionStore.PERMISSION_MEDIA_MICROPHONE, allow, isPriv)
                                }
                            }
                            if (allow) {
                                callback.grant(video?.firstOrNull(), audio?.firstOrNull())
                            } else {
                                callback.reject()
                            }
                        }
                    }
                    val box = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
                    box.addView(UiKit.label(this@MainActivity, "$origin is requesting access to your $capability.", 12.5f, UiKit.TEXT_SECONDARY))
                    val rememberCheck = android.widget.CheckBox(this@MainActivity).apply {
                        text = "Remember for this site"
                        isChecked = !isPriv
                        setTextColor(UiKit.TEXT_PRIMARY)
                        textSize = 12f
                    }
                    if (!isPriv) {
                        box.addView(UiKit.spacer(this@MainActivity, 10))
                        box.addView(rememberCheck)
                    }
                    val dialog = UiKit.showModalDialog(
                        context = this@MainActivity,
                        title = "Allow $capability?",
                        content = box,
                        positiveText = "Allow",
                        negativeText = "Deny",
                        accentColor = app.prefs.accent.hex,
                        onPositive = { finishWith(true, rememberCheck.isChecked) },
                        onNegative = { finishWith(false, rememberCheck.isChecked) }
                    )
                    dialog.setOnDismissListener { finishWith(false, false) }
                }
            }
        }

        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLoadRequest(
                session: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest
            ): GeckoResult<AllowOrDeny> {
                val uri = request.uri
                if (request.triggerUri != null && uri.startsWith("javascript:", ignoreCase = true)) {
                    return GeckoResult.fromValue(AllowOrDeny.ALLOW)
                }
                if (app.prefs.nsfwFilterEnabled && (uri.startsWith("http://") || uri.startsWith("https://"))) {
                    if (NsfwFilter.isBlockedUrl(uri)) {
                        runOnUiThread {
                            session.loadUri(NsfwFilter.buildBlockedPageDataUri(uri))
                            SlideNotice.show(this@MainActivity, "Blocked by NSFW filter", "filter", UiKit.COLOR_DANGER)
                        }
                        return GeckoResult.fromValue(AllowOrDeny.DENY)
                    }
                }
                when (ExternalProtocolPolicy.classify(uri)) {
                    ExternalProtocolPolicy.Action.ALLOW_INTERNAL -> {
                        return GeckoResult.fromValue(AllowOrDeny.ALLOW)
                    }
                    ExternalProtocolPolicy.Action.BLOCK -> {
                        return GeckoResult.fromValue(AllowOrDeny.DENY)
                    }
                    ExternalProtocolPolicy.Action.CONFIRM_EXTERNAL -> {
                        val scheme = ExternalProtocolPolicy.extractScheme(uri) ?: "external"
                        val pageHost = extractHost(tab.url).ifBlank { "This page" }
                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            try {
                                val intent = if (uri.startsWith("intent://", ignoreCase = true)) {
                                    Intent.parseUri(uri, Intent.URI_INTENT_SCHEME).apply {
                                        addCategory(Intent.CATEGORY_BROWSABLE)
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        component = null
                                        selector = null
                                    }
                                } else {
                                    Intent(Intent.ACTION_VIEW, Uri.parse(uri)).apply {
                                        addCategory(Intent.CATEGORY_BROWSABLE)
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                }
                                val fallbackUrl = intent.getStringExtra("browser_fallback_url")
                                    ?.takeIf { it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true) }
                                val targetPreview = ExternalProtocolPolicy.formatConfirmationTarget(uri)
                                val msgView = UiKit.label(
                                    this@MainActivity,
                                    "$pageHost wants to open an external app ($scheme):\n\n$targetPreview",
                                    13f,
                                    UiKit.TEXT_SECONDARY
                                )
                                UiKit.showModalDialog(
                                    context = this@MainActivity,
                                    title = "Open external app?",
                                    content = msgView,
                                    positiveText = "Open app",
                                    negativeText = "Cancel",
                                    accentColor = app.prefs.accent.hex,
                                    onPositive = {
                                        try {
                                            startActivity(intent)
                                        } catch (_: android.content.ActivityNotFoundException) {
                                            if (fallbackUrl != null) {
                                                session.loadUri(fallbackUrl)
                                            } else {
                                                SlideNotice.show(this@MainActivity, "No app installed for $scheme links", "close")
                                            }
                                        } catch (_: Exception) {
                                            if (fallbackUrl != null) {
                                                session.loadUri(fallbackUrl)
                                            } else {
                                                SlideNotice.show(this@MainActivity, "Could not open external app", "close", UiKit.COLOR_DANGER)
                                            }
                                        }
                                    }
                                )
                            } catch (_: Exception) {
                                SlideNotice.show(this@MainActivity, "Blocked invalid external link", "close")
                            }
                        }
                        return GeckoResult.fromValue(AllowOrDeny.DENY)
                    }
                }
            }

            override fun onLoadError(
                session: GeckoSession,
                uri: String?,
                error: WebRequestError
            ): GeckoResult<String>? {
                val failed = uri ?: tab.url
                val trulyOffline = error.code == WebRequestError.ERROR_OFFLINE || !isInternetAvailable()
                if (trulyOffline && failed == tab.url && SessionRestorePolicy.isPersistableUrl(tab.url)) {
                    app.tabManager.setNetworkAvailable(false)
                    tab.pendingNavigationUrl = tab.url
                    tab.isLoading = false
                    tab.pageStatus = TabPageStatus.WAITING_FOR_NETWORK.storageValue
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            app.tabManager.persistTabs()
                            updateChrome()
                        }
                    }
                    // Never substitute about:blank: that hides the real failure as an empty page.
                    // Return an explanatory local page while preserving the destination for retry.
                    return GeckoResult.fromValue(buildErrorPageDataUri(failed, error.code, forceOffline = true))
                }
                // Timeouts, resets and DNS errors stay distinct from a device-wide disconnect.
                return GeckoResult.fromValue(buildErrorPageDataUri(failed, error.code))
            }

            override fun onLocationChange(
                session: GeckoSession,
                url: String?,
                perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean
            ) {
                val u = url ?: ""
                if (u.isNotBlank() && u != "about:blank" && !u.startsWith("data:text/html")) {
                    // A staged image is valid only for the Visual Search provider page
                    // that was opened for it. Navigation to another host invalidates it.
                    val currentHost = Uri.parse(u).host?.lowercase()
                    val stagedHost = tab.stagedVisualUploadHost
                    if (tab.stagedVisualUploadFile != null &&
                        (currentHost.isNullOrBlank() || stagedHost.isNullOrBlank() ||
                            (currentHost != stagedHost &&
                                currentHost != "www.$stagedHost" &&
                                stagedHost != "www.$currentHost"))
                    ) {
                        tab.stagedVisualUploadFile?.delete()
                        tab.stagedVisualUploadFile = null
                        tab.stagedVisualUploadHost = null
                    }
                    tab.url = u
                    tab.isHomePage = false
                    if (tab.pendingNavigationUrl != null) {
                        tab.pendingNavigationUrl = null
                        tab.pageStatus = TabPageStatus.LOADING.storageValue
                    }
                }
                if (u.startsWith("http")) {
                    tab.isSecure = u.startsWith("https://")
                    session.settings.useTrackingProtection = !app.prefs.isCookieCompatHost(u)
                    if (!tab.isPrivate) app.prefs.recordHistory(tab.title, u)
                    app.tabManager.persistTabs()

                    if (tab.id == app.tabManager.activeTabId) {
                        backNavTracker.onLocationChanged(u)
                    }
                    // Per-site Google Auth isolation: allow multi-hop accounts.google.com OAuth
                    // flows to finish uninterrupted, then purge Google's own session cookies after
                    // onPageStop settles on the destination 3rd-party site (which keeps its own cookie).
                    val isolateGoogle = app.prefs.isolateGoogleAuthToSite || app.prefs.blockGoogleSso
                    if (isolateGoogle) {
                        if (GoogleSsoIsolationPolicy.isGoogleAuthUrl(u)) {
                            tab.visitedGoogleAuth = true
                            googleAuthSessionDirty = true
                            runOnUiThread { cancelPendingGoogleAuthPurge() }
                        } else if (googleAuthSessionDirty && GoogleSsoIsolationPolicy.isGoogleSearchOrPortal(u)) {
                            tab.visitedGoogleAuth = false
                            googleAuthSessionDirty = false
                            runOnUiThread {
                                cancelPendingGoogleAuthPurge()
                                purgeGoogleAuthCookies()
                            }
                        }
                    }
                }
                runOnUiThread {
                    if (!isFinishing && !isDestroyed && tab.id == app.tabManager.activeTabId) {
                        ensureActiveSessionAttached(tab, session)
                        lastScrollY = 0
                        if (!isVideoFullscreen && !app.prefs.lockHiddenToolbar) expandToolbar(animated = true)
                        updateChrome()
                    }
                }
            }

            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
                tab.canGoBack = canGoBack
                runOnUiThread {
                    if (!isFinishing && !isDestroyed && tab.id == app.tabManager.activeTabId) updateChrome()
                }
            }

            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {
                tab.canGoForward = canGoForward
            }

            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession> {
                if (PopupSessionPolicy.shouldDenyNewSession(isFinishing, isDestroyed)) {
                    return GeckoResult.fromValue(null)
                }
                val settings = GeckoSessionSettings.Builder()
                    .usePrivateMode(tab.isPrivate)
                    .useTrackingProtection(true)
                    .allowJavascript(app.prefs.jsEnabled)
                    .userAgentMode(
                        if (app.prefs.desktopMode) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
                        else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
                    )
                    .userAgentOverride(UserAgentPolicy.resolveUserAgent(app.prefs.desktopMode))
                    .viewportMode(
                        if (app.prefs.desktopMode) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
                        else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
                    )
                    .build()
                val newSession = GeckoSession(settings)
                val newTab = TabItem(
                    url = uri,
                    title = uri,
                    isPrivate = tab.isPrivate,
                    isHomePage = false,
                    isLoading = true,
                    isHibernated = false,
                    session = newSession,
                    awaitingGeckoOpen = true,
                    openerTabId = tab.id
                )
                bindSessionDelegates(newTab, newSession)

                runOnUiThread {
                    if (!PopupSessionPolicy.shouldDenyNewSession(isFinishing, isDestroyed)) {
                        captureActiveThumbnail()
                        app.tabManager.getActiveTab()?.session?.let { oldSession ->
                            if (oldSession !== newSession) {
                                try { oldSession.setActive(false) } catch (_: Exception) {}
                            }
                        }
                        app.tabManager.tabs.add(newTab)
                        app.tabManager.setActiveId(newTab.id)
                        geckoView.post {
                            if (isFinishing || isDestroyed) return@post
                            if (app.tabManager.activeTabId != newTab.id) return@post
                            if (PopupSessionPolicy.shouldClearAwaitingFlag(newTab.awaitingGeckoOpen, newSession.isOpen)) {
                                newTab.awaitingGeckoOpen = false
                            }
                            if (!safeSetGeckoSession(newSession)) return@post
                            try { newSession.setActive(true) } catch (_: Exception) {}
                            AnimKit.animateTabCreate(geckoView)
                            AnimKit.animateBadgePulse(tabCountBtn)
                            if (!app.prefs.lockHiddenToolbar) expandToolbar(animated = true)
                            updateChrome()
                        }
                    }
                }
                return GeckoResult.fromValue(newSession)
            }
        }

        if (::extensionUi.isInitialized) extensionUi.attachToSession(session)

        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onFirstContentfulPaint(session: GeckoSession) {
                // Gecko has painted real page content. Hide the indicator now, even if
                // images, scripts, ads, or other subresources are still loading.
                tab.hasPaintedCurrentNavigation = true
                networkStateHandler.removeCallbacks(progressUiRunnable)
                val wasColdRestoring = tab.isColdRestoring
                tab.isColdRestoring = false
                runOnUiThread {
                    if (!isFinishing && !isDestroyed && tab.id == app.tabManager.activeTabId) {
                        progressTrickleAnim?.cancel()
                        AnimKit.animateFadeOut(progressBar, 100L) {
                            if (tab.id == app.tabManager.activeTabId) {
                                progressBar.visibility = View.INVISIBLE
                            }
                        }
                        if (wasColdRestoring) updateChrome()
                    }
                }
            }

            override fun onTitleChange(session: GeckoSession, title: String?) {
                if (!title.isNullOrBlank()) {
                    tab.title = title
                    if (tab.hasRecordedPage && tab.previewUrl == tab.url) tab.previewTitle = title
                    if (!tab.isPrivate && tab.url.startsWith("http")) {
                        app.prefs.recordHistory(title, tab.url)
                    }
                    app.tabManager.persistTabs()
                }
            }

            override fun onContextMenu(
                session: GeckoSession,
                screenX: Int,
                screenY: Int,
                element: GeckoSession.ContentDelegate.ContextElement
            ) {
                if (isFinishing || isDestroyed) return
                val sourceUri = element.srcUri?.takeIf { it.isNotBlank() }
                val mediaUrl = sourceUri?.takeIf {
                    it.startsWith("https://", ignoreCase = true) ||
                        it.startsWith("http://", ignoreCase = true)
                }
                val linkUrl = element.linkUri?.takeIf {
                    it.startsWith("https://", ignoreCase = true) ||
                        it.startsWith("http://", ignoreCase = true)
                }
                val actions = ArrayList<Pair<String, () -> Unit>>()
                fun addAction(label: String, action: () -> Unit) {
                    actions.add(label to action)
                }
                fun openInNewTab(url: String) {
                    captureActiveThumbnail()
                    app.tabManager.createTab(
                        url = url,
                        isPrivate = tab.isPrivate,
                        select = true,
                        delegateBinder = ::bindSessionDelegates
                    )
                    attachActiveTab(forceResume = true, animateKind = "create")
                }
                fun addLinkActions(url: String, prefix: String = "link") {
                    addAction("Open $prefix in new tab") { openInNewTab(url) }
                    addAction("Copy $prefix address") { copyTextToClipboard("$prefix address", url) }
                    addAction("Share $prefix") { shareUrl(url, "Share $prefix") }
                }

                when (element.type) {
                    GeckoSession.ContentDelegate.ContextElement.TYPE_IMAGE -> {
                        if (mediaUrl != null) {
                            addAction("Open image in new tab") { openInNewTab(mediaUrl) }
                            addAction("Download image") {
                                downloadManager.startFromMediaUrl(
                                    mediaUrl, "image/*", isPrivate = tab.isPrivate,
                                    copyToClipboard = false
                                ) { openControlCenter(3, "downloads") }
                            }
                            addAction("Copy image") {
                                downloadManager.startFromMediaUrl(
                                    mediaUrl, "image/*", isPrivate = tab.isPrivate,
                                    copyToClipboard = true
                                ) { openControlCenter(3, "downloads") }
                            }
                            addAction("Copy image address") { copyTextToClipboard("Image address", mediaUrl) }
                            addAction("Share image link") { shareUrl(mediaUrl, "Share image") }
                        } else {
                            // data:/blob: images cannot be fetched by the standalone GeckoWebExecutor.
                            // Keep useful viewport actions instead of silently dismissing the menu.
                            addAction("Save visible page snapshot") { saveVisibleVideoFrame("page") }
                            addAction("Copy visible page snapshot") { copyVisiblePageSnapshot() }
                            sourceUri?.takeIf { it.length <= 4096 }?.let { raw ->
                                addAction("Copy image source") { copyTextToClipboard("Image source", raw) }
                            }
                        }
                        if (linkUrl != null && linkUrl != mediaUrl) addLinkActions(linkUrl, "linked page")
                    }
                    GeckoSession.ContentDelegate.ContextElement.TYPE_VIDEO -> {
                        if (mediaUrl != null) {
                            addAction("Open video in new tab") { openInNewTab(mediaUrl) }
                            addAction("Download video") {
                                downloadManager.startFromMediaUrl(
                                    mediaUrl, "video/*", isPrivate = tab.isPrivate,
                                    copyToClipboard = false
                                ) { openControlCenter(3, "downloads") }
                            }
                            addAction("Copy video address") { copyTextToClipboard("Video address", mediaUrl) }
                            addAction("Share video link") { shareUrl(mediaUrl, "Share video") }
                        } else {
                            sourceUri?.takeIf { it.length <= 4096 }?.let { raw ->
                                addAction("Copy video source") { copyTextToClipboard("Video source", raw) }
                            }
                        }
                        // GeckoView exposes the rendered surface, not the target video element's
                        // crop rectangle. Save/copy the visible frame as a viewport image.
                        addAction("Save video frame screenshot") { saveVisibleVideoFrame("video") }
                        addAction("Copy video-frame screenshot") { copyVisiblePageSnapshot() }
                    }
                    GeckoSession.ContentDelegate.ContextElement.TYPE_AUDIO -> {
                        if (mediaUrl != null) {
                            addAction("Open audio in new tab") { openInNewTab(mediaUrl) }
                            addAction("Download audio") {
                                downloadManager.startFromMediaUrl(
                                    mediaUrl, "audio/*", isPrivate = tab.isPrivate,
                                    copyToClipboard = false
                                ) { openControlCenter(3, "downloads") }
                            }
                            addAction("Copy audio address") { copyTextToClipboard("Audio address", mediaUrl) }
                            addAction("Share audio link") { shareUrl(mediaUrl, "Share audio") }
                        }
                    }
                    else -> {
                        if (linkUrl != null) addLinkActions(linkUrl)
                    }
                }

                if (actions.isEmpty()) return
                val title = when (element.type) {
                    GeckoSession.ContentDelegate.ContextElement.TYPE_IMAGE ->
                        element.title?.takeIf { it.isNotBlank() }
                            ?: element.altText?.takeIf { it.isNotBlank() } ?: "Image"
                    GeckoSession.ContentDelegate.ContextElement.TYPE_VIDEO -> "Video"
                    GeckoSession.ContentDelegate.ContextElement.TYPE_AUDIO -> "Audio"
                    else -> element.linkText?.takeIf { it.isNotBlank() } ?: "Link"
                }
                UiKit.showActionMenuDialog(
                    context = this@MainActivity,
                    title = title,
                    actions = actions,
                    accentColor = app.prefs.accent.hex
                )
            }
            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed && tab.id == app.tabManager.activeTabId) {
                        setVideoFullscreenUi(fullScreen)
                    }
                }
            }

            override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
                val uri = response.uri
                if (uri.startsWith("http://") || uri.startsWith("https://")) {
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        try {
                            ensureNotificationPermissionIfNeeded()
                            downloadManager.startFromWebResponse(response) {
                                openControlCenter(3, "downloads")
                            }
                        } catch (_: Exception) {}
                    }
                }
            }

            override fun onCrash(session: GeckoSession) { recoverKilledTab(tab) }
            override fun onKill(session: GeckoSession) { recoverKilledTab(tab) }
        }

        session.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onSessionStateChange(
                session: GeckoSession,
                sessionState: GeckoSession.SessionState
            ) {
                tab.savedSessionState = sessionState
                if (PopupSessionPolicy.shouldClearAwaitingFlag(tab.awaitingGeckoOpen, session.isOpen)) {
                    tab.awaitingGeckoOpen = false
                    runOnUiThread { ensureActiveSessionAttached(tab, session) }
                }
            }

            override fun onPageStart(session: GeckoSession, url: String) {
                if (PopupSessionPolicy.shouldClearAwaitingFlag(tab.awaitingGeckoOpen, session.isOpen)) {
                    tab.awaitingGeckoOpen = false
                }
                if (url.isNotBlank() && url != "about:blank") {
                    tab.hasPaintedCurrentNavigation = false
                    tab.progress = 0
                    tab.isHomePage = false
                    tab.isLoading = true
                    tab.savedSessionState = null
                    tab.snapshotGeneration++
                    tab.pageStatus = TabPageStatus.LOADING.storageValue
                    tab.pendingNavigationUrl = null
                }
                runOnUiThread {
                    if (!isFinishing && !isDestroyed && tab.id == app.tabManager.activeTabId) {
                        ensureActiveSessionAttached(tab, session)
                        // Never manufacture a 15% loading state. Wait for Gecko's real
                        // progress callback; the bar will disappear on first content paint.
                        networkStateHandler.removeCallbacks(progressUiRunnable)
                        progressTrickleAnim?.cancel()
                        progressBar.animate().cancel()
                        progressBar.alpha = 1f
                        progressBar.visibility = View.INVISIBLE
                        updateChrome()
                    }
                }
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                tab.isLoading = false
                val waitingForNetwork = tab.pendingNavigationUrl != null &&
                    tab.pageStatus == TabPageStatus.WAITING_FOR_NETWORK.storageValue
                if (waitingForNetwork) {
                    // The about:blank fallback used to cancel an offline load is not a real
                    // successful navigation; keep the previous page record and queued URL.
                    tab.pageStatus = TabPageStatus.WAITING_FOR_NETWORK.storageValue
                } else {
                    tab.isColdRestoring = false
                }
                if (success && !waitingForNetwork) {
                    tab.pageStatus = TabPageStatus.LOADED.storageValue
                    tab.hasRecordedPage = true
                    tab.previewUrl = tab.url
                    tab.previewTitle = tab.title
                    tab.pendingNavigationUrl = null
                } else if (!waitingForNetwork) {
                    tab.pageStatus = TabPageStatus.ERROR.storageValue
                }
                app.tabManager.persistTabs()
                runOnUiThread {
                    if (!isFinishing && !isDestroyed && tab.id == app.tabManager.activeTabId) {
                        if (pullRefreshingTabId == tab.id) pullRefreshingTabId = null
                        (activityRoot as? GestureChromeLayout)?.setPullRefreshing(false)
                        updateChrome()
                        progressTrickleAnim?.cancel()
                        AnimKit.animateFadeOut(progressBar, 200L) {
                            progressBar.visibility = View.INVISIBLE
                        }
                        if (success && !waitingForNetwork && !tab.isHome) {
                            val isolateGoogle = app.prefs.isolateGoogleAuthToSite || app.prefs.blockGoogleSso
                            if (GoogleSsoIsolationPolicy.shouldSchedulePostOAuthPurge(isolateGoogle, tab.visitedGoogleAuth, tab.url)) {
                                scheduleSettledGoogleAuthPurge(tab)
                            }
                            _geckoView?.postDelayed({
                                if (!isFinishing && !isDestroyed && tab.id == app.tabManager.activeTabId) {
                                    captureActiveThumbnail()
                                }
                            }, 350L)
                        }
                    }
                }
            }

            override fun onProgressChange(session: GeckoSession, progress: Int) {
                tab.progress = progress
                if (tab.id != app.tabManager.activeTabId || isFinishing || isDestroyed) return
                // Once content is on screen, later network/resource progress must not
                // bring the loading bar back.
                if (tab.hasPaintedCurrentNavigation) {
                    networkStateHandler.removeCallbacks(progressUiRunnable)
                    return
                }
                if (progress >= 100) {
                    networkStateHandler.removeCallbacks(progressUiRunnable)
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed && tab.id == app.tabManager.activeTabId) {
                            progressTrickleAnim?.cancel()
                            AnimKit.animateFadeOut(progressBar, 160L) {
                                progressBar.visibility = View.INVISIBLE
                            }
                        }
                    }
                    return
                }
                pendingProgressValue = progress.coerceIn(1, 99)
                val now = android.os.SystemClock.uptimeMillis()
                val elapsed = now - lastProgressUiAtMs
                networkStateHandler.removeCallbacks(progressUiRunnable)
                networkStateHandler.postDelayed(progressUiRunnable, (48L - elapsed).coerceAtLeast(0L))
            }
        }
    }

    private fun recoverKilledTab(tab: TabItem) {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            val now = System.currentTimeMillis()
            val canAutoRecover = SessionRestorePolicy.shouldAutoRecover(tab.lastCrashTimeMs, now)
            tab.lastCrashTimeMs = now
            try { tab.session?.close() } catch (_: Exception) {}
            tab.session = null
            tab.isLoading = false
            if (tab.id == app.tabManager.activeTabId) {
                if (!canAutoRecover) {
                    tab.isCrashed = true
                    updateChrome()
                    SlideNotice.show(
                        this@MainActivity,
                        "Page engine stopped repeatedly. Tap Reload to try again.",
                        "close",
                        UiKit.COLOR_WARN
                    )
                    return@runOnUiThread
                }
                tab.isCrashed = false
                val fresh = app.tabManager.ensureSession(tab, ::bindSessionDelegates)
                if (safeSetGeckoSession(fresh)) {
                    try {
                        fresh.setActive(true)
                        if (!tab.isHome && tab.url.isNotBlank()) {
                            if (SessionRestorePolicy.isPersistableUrl(tab.url) && !isInternetAvailable()) {
                                app.tabManager.setNetworkAvailable(false)
                                tab.pendingNavigationUrl = tab.url
                                tab.isLoading = false
                                tab.pageStatus = TabPageStatus.WAITING_FOR_NETWORK.storageValue
                            } else {
                                tab.pendingNavigationUrl = null
                                tab.isLoading = true
                                tab.pageStatus = TabPageStatus.LOADING.storageValue
                                fresh.loadUri(tab.url)
                            }
                        }
                    } catch (_: Exception) {}
                }
                updateChrome()
                SlideNotice.show(this@MainActivity, "Tab recovered after engine restart", "reload")
            } else {
                tab.isCrashed = true
            }
        }
    }

    private fun enqueueDownload(url: String, contentDisposition: String?, mimeType: String?) {
        try {
            val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
            val req = DownloadManager.Request(Uri.parse(url)).apply {
                setTitle(fileName)
                setDescription("Downloading with Botova")
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            }
            val dm = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            val id = dm.enqueue(req)
            app.prefs.recordDownload(fileName, url, id)
            SlideNotice.show(this, "Downloading $fileName", "download", onClick = { openControlCenter(3, "downloads") })
        } catch (e: Exception) {
            SlideNotice.show(this, "Download failed: ${e.message}", "close", UiKit.COLOR_DANGER)
        }
    }

    private fun safeSetGeckoSession(session: GeckoSession): Boolean {
        if (isFinishing || isDestroyed) return false
        if (!session.isOpen) return false
        return try {
            val current = geckoView.session
            if (current !== session) {
                if (current != null) {
                    try { geckoView.releaseSession() } catch (_: Exception) {}
                }
                geckoView.setSession(session)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    /** Re-attaches an active popup/redirect session once GeckoView finishes opening it. */
    private fun ensureActiveSessionAttached(tab: TabItem, session: GeckoSession) {
        if (isFinishing || isDestroyed) return
        if (tab.id != app.tabManager.activeTabId || !session.isOpen) return
        if (_geckoView?.session !== session) {
            if (safeSetGeckoSession(session)) {
                try { session.setActive(true) } catch (_: Exception) {}
                updateChrome()
            }
        }
    }

    private fun attachActiveTab(
        forceResume: Boolean = false,
        animateKind: String = "switch",
        allowDeferredBoot: Boolean = false
    ) {
        val tab = app.tabManager.getActiveTab() ?: return
        // Reflect the selected tab before session attachment/restore can touch Gecko.
        if (!urlInput.isFocused) {
            val selectedUrl = if (tab.isHome) "" else tab.url
            if (urlInput.text.toString() != selectedUrl) urlInput.setText(selectedUrl)
        }
        networkStateHandler.removeCallbacks(progressUiRunnable)
        progressTrickleAnim?.cancel()
        progressBar.animate().cancel()
        progressBar.alpha = 1f
        if (!tab.isHome && tab.isLoading && !tab.hasPaintedCurrentNavigation &&
            tab.progress in 1..99) {
            progressBar.progress = tab.progress
            progressBar.visibility = View.VISIBLE
        } else {
            progressBar.visibility = View.INVISIBLE
        }
        if (pullRefreshingTabId != null && pullRefreshingTabId != tab.id) {
            pullRefreshingTabId = null
            (activityRoot as? GestureChromeLayout)?.setPullRefreshing(false)
        }
        lastScrollY = 0
        if (!app.tabManager.isNetworkAvailable() && !tab.isHome && tab.session == null &&
            tab.savedSessionState == null && SessionRestorePolicy.isPersistableUrl(tab.url)) {
            if (tab.pendingNavigationUrl.isNullOrBlank()) tab.pendingNavigationUrl = tab.url
            tab.isLoading = false
            tab.isHibernated = true
            tab.pageStatus = TabPageStatus.WAITING_FOR_NETWORK.storageValue
            app.tabManager.persistTabs()
            updateChrome()
            return
        }
        // Instant cold-start fast path: paint Frame 1 (Home or web-tab chrome) immediately
        // without blocking onCreate() on GeckoRuntime.create() or GeckoView SurfaceView init.
        val deferNow = tab.session == null && !app.isGeckoReady() && (tab.isHome || allowDeferredBoot)
        if (deferNow) {
            progressBar.visibility = View.INVISIBLE
            if (!isBarCompressed || !app.prefs.lockHiddenToolbar || tab.isHome) {
                expandToolbar(animated = false)
            }
            updateChrome()
            return
        }
        var needsReload = false
        val existingSession = tab.session
        if (existingSession != null && PopupSessionPolicy.shouldClearAwaitingFlag(tab.awaitingGeckoOpen, existingSession.isOpen)) {
            tab.awaitingGeckoOpen = false
        }
        if (PopupSessionPolicy.shouldReplaceClosedSession(existingSession != null, existingSession?.isOpen == true, tab.awaitingGeckoOpen)) {
            try { tab.session?.close() } catch (_: Exception) {}
            tab.session = null
            needsReload = !tab.isHome && tab.savedSessionState == null
        }
        if (tab.awaitingGeckoOpen && tab.session != null && tab.session?.isOpen == false) {
            updateChrome()
            return
        }
        val hadSavedState = tab.savedSessionState != null
        val wasNull = tab.session == null && !hadSavedState
        val session = app.tabManager.ensureSession(tab, ::bindSessionDelegates)
        val current = geckoView.session
        if (current !== session) {
            if (safeSetGeckoSession(session)) {
                val targetView: View = if (tab.isHome) homeOverlay else geckoView
                when (animateKind) {
                    "create" -> AnimKit.animateTabCreate(targetView)
                    "switch" -> AnimKit.animateTabSwitch(targetView, direction = 1)
                    else -> Unit
                }
            }
        }
        if (forceResume) {
            try {
                try { session.setActive(true) } catch (_: Exception) {}
                if (!tab.isHome) {
                    val pendingUrl = tab.pendingNavigationUrl
                    val targetUrl = pendingUrl ?: if (needsReload || wasNull) tab.url else null
                    val needsValidatedNetwork = targetUrl?.let { SessionRestorePolicy.isPersistableUrl(it) } == true
                    if (!targetUrl.isNullOrBlank() && (!needsValidatedNetwork || app.tabManager.isNetworkAvailable())) {
                        tab.pendingNavigationUrl = null
                        tab.pageStatus = TabPageStatus.LOADING.storageValue
                        tab.isLoading = true
                        session.loadUri(targetUrl)
                        app.tabManager.persistTabs()
                    }
                }
            } catch (_: Exception) {}
        }
        if (!isBarCompressed || !app.prefs.lockHiddenToolbar || tab.isHome) {
            expandToolbar(animated = false)
        }
        updateChrome()
    }

    private fun goHome(tab: TabItem) {
        val oldSession = tab.session
        if (oldSession != null) {
            if (_geckoView?.session === oldSession) {
                try { _geckoView?.releaseSession() } catch (_: Exception) {}
            }
            try { oldSession.setActive(false) } catch (_: Exception) {}
            try { oldSession.stop() } catch (_: Exception) {}
            try { oldSession.close() } catch (_: Exception) {}
        }
        tab.session = null
        tab.isHomePage = true
        tab.isColdRestoring = false
        tab.hasPaintedCurrentNavigation = false
        tab.isLoading = false
        tab.isHibernated = false
        tab.url = ""
        tab.title = if (tab.isPrivate) "Private tab" else "New tab"
        tab.pendingNavigationUrl = null
        tab.savedSessionState = null
        tab.pageStatus = TabPageStatus.IDLE.storageValue
        tab.hasRecordedPage = false
        tab.previewUrl = ""
        tab.previewTitle = ""
        tab.snapshotGeneration++
        TabPreviewStore.delete(this, tab.id, tab.previewFileName)
        tab.previewFileName = null
        tab.blockedOnTab = 0
        tab.canGoBack = false
        tab.canGoForward = false
        tab.isSecure = false
        tab.visitedGoogleAuth = false
        tab.progress = 0
        tab.thumbnail?.let { bmp -> if (!bmp.isRecycled) bmp.recycle() }
        tab.thumbnail = null
        backNavTracker.reset()
        app.tabManager.persistTabs()
        expandToolbar(animated = true)
        homeManager.refresh(forceRebuild = true)
        updateChrome()
    }

    /**
     * Silently clears volatile HTTP/image/network caches every 5th cold launch without
     * touching cookies, auth sessions, DOM storage, site data, permissions, or vault data.
     */
    private fun runSilentPeriodicCacheCleanup() {
        try {
            if (app.isGeckoReady()) {
                app.geckoRuntime.storageController.clearData(LaunchCacheMaintenancePolicy.safeGeckoClearFlags())
            }
        } catch (_: Exception) {}
        Thread({
            try {
                fun purgeTempDir(dir: java.io.File?) {
                    if (dir == null || !dir.exists() || !dir.isDirectory) return
                    dir.listFiles()?.forEach { child ->
                        val lower = child.name.lowercase()
                        // Never touch Gecko/Mozilla runtime profile directories if any live under cacheDir
                        if (lower.contains("gecko") || lower.contains("mozilla") || lower.contains("profile")) {
                            return@forEach
                        }
                        try { child.deleteRecursively() } catch (_: Exception) {}
                    }
                }
                purgeTempDir(cacheDir)
                purgeTempDir(externalCacheDir)
            } catch (_: Exception) {}
        }, "botova-cache-maint").apply {
            isDaemon = true
            start()
        }
    }

    /**
     * Reload only when the destination can be reached. An offline refresh becomes a
     * pending navigation, keeping the last recorded page visible until connectivity
     * is validated again.
     */
    private fun requestTabReload(tab: TabItem) {
        if (tab.isHome || tab.url.isBlank()) return
        tab.savedSessionState = null
        val requiresNetwork = SessionRestorePolicy.isPersistableUrl(tab.url)
        val online = isInternetAvailable()
        app.tabManager.setNetworkAvailable(online)

        if (requiresNetwork && !online) {
            tab.pendingNavigationUrl = tab.url
            tab.isLoading = false
            tab.pageStatus = TabPageStatus.WAITING_FOR_NETWORK.storageValue
            try { tab.session?.setActive(false) } catch (_: Exception) {}
            app.tabManager.persistTabs()
            updateChrome()
            return
        }

        val session = tab.session
        if (session == null || !session.isOpen) {
            if (requiresNetwork) tab.pendingNavigationUrl = tab.url
            tab.isLoading = true
            tab.pageStatus = TabPageStatus.LOADING.storageValue
            if (tab.id == app.tabManager.activeTabId) {
                attachActiveTab(forceResume = true, animateKind = "none")
            }
            app.tabManager.persistTabs()
            updateChrome()
            return
        }

        tab.pendingNavigationUrl = null
        tab.isLoading = true
        tab.pageStatus = TabPageStatus.LOADING.storageValue
        try {
            session.reload()
        } catch (_: Exception) {
            if (requiresNetwork) {
                tab.pendingNavigationUrl = tab.url
                tab.isLoading = false
                tab.pageStatus = TabPageStatus.WAITING_FOR_NETWORK.storageValue
            } else {
                tab.isLoading = false
                tab.pageStatus = TabPageStatus.ERROR.storageValue
            }
        }
        app.tabManager.persistTabs()
        updateChrome()
    }

    private fun navigateInput(rawInput: String) {
        hideAddressBarSuggestions()
        val action = AddressInputClassifier.classify(rawInput)
        if (action is AddressInputAction.Empty) return
        if (action is AddressInputAction.Search && app.tabManager.getActiveTab()?.isPrivate != true && !app.prefs.privateSearchMode) {
            app.prefs.recordRecentSearch(action.query)
        }
        hideKeyboard()
        if (homeManager.isEditing) homeManager.exitEditMode()

        val rawTarget = when (action) {
            is AddressInputAction.Navigate -> action.url
            is AddressInputAction.Search -> app.prefs.resolveRawSearchUrl(action.query) ?: return
            AddressInputAction.Empty -> return
        }
        val cleaned = if (
            app.prefs.stripTrackingParams && NativeCore.isLoaded &&
            NetworkPrivacyPolicy.shouldStripTrackingParams(rawTarget)
        ) {
            NativeCore.stripUrlParams(rawTarget)
        } else rawTarget
        val targetUrl = if (app.prefs.nsfwFilterEnabled) NsfwFilter.enforceSafeSearch(cleaned) else cleaned

        // Update the address field immediately, but never fabricate a loading percentage.
        // The indicator appears only when Gecko reports real progress before first paint.
        if (urlInput.text.toString() != targetUrl) urlInput.setText(targetUrl)
        networkStateHandler.removeCallbacks(progressUiRunnable)
        progressTrickleAnim?.cancel()
        progressBar.animate().cancel()
        progressBar.alpha = 1f
        progressBar.visibility = View.INVISIBLE

        val currentTab = app.tabManager.getActiveTab()
        val tab = if (app.prefs.privateSearchMode && (currentTab == null || !currentTab.isPrivate)) {
            app.tabManager.createTab(isPrivate = true, delegateBinder = ::bindSessionDelegates)
        } else {
            currentTab ?: app.tabManager.createTab(delegateBinder = ::bindSessionDelegates)
        }
        val blockedByNsfw = app.prefs.nsfwFilterEnabled && NsfwFilter.isBlockedUrl(targetUrl)
        val online = isInternetAvailable()
        app.tabManager.setNetworkAvailable(online)

        // Record the requested destination before creating or attaching a GeckoSession.
        // Offline navigation therefore creates a visible tab record, not a doomed request.
        tab.isColdRestoring = false
        tab.isHomePage = false
        tab.url = targetUrl
        tab.savedSessionState = null
        tab.blockedOnTab = 0
        val requiresNetwork = SessionRestorePolicy.isPersistableUrl(targetUrl)
        if (requiresNetwork && !online && !blockedByNsfw) {
            tab.pendingNavigationUrl = targetUrl
            tab.isLoading = false
            tab.isHibernated = tab.session == null || tab.isHibernated
            tab.pageStatus = TabPageStatus.WAITING_FOR_NETWORK.storageValue
            try { tab.session?.setActive(false) } catch (_: Exception) {}
            app.tabManager.persistTabs()
            expandToolbar(animated = true)
            updateChrome()
            return
        }

        tab.pendingNavigationUrl = null
        tab.isLoading = true
        tab.progress = 0
        tab.hasPaintedCurrentNavigation = false
        tab.pageStatus = if (blockedByNsfw) TabPageStatus.LOADED.storageValue
            else TabPageStatus.LOADING.storageValue
        val session = app.tabManager.ensureSession(tab, ::bindSessionDelegates)
        safeSetGeckoSession(session)
        if (PopupSessionPolicy.shouldClearAwaitingFlag(tab.awaitingGeckoOpen, session.isOpen)) {
            tab.awaitingGeckoOpen = false
        }
        if (PopupSessionPolicy.shouldOpenSessionInApp(session.isOpen, tab.awaitingGeckoOpen)) {
            try { session.open(app.geckoRuntime) } catch (_: Exception) {}
        }
        geckoView.visibility = View.VISIBLE
        recordedPreviewOverlay.visibility = View.GONE
        AnimKit.animateHomeVisibility(homeOverlay, showHome = false)
        AnimKit.animateTabSwitch(geckoView, direction = 1)
        session.setActive(true)

        if (blockedByNsfw) {
            session.loadUri(NsfwFilter.buildBlockedPageDataUri(targetUrl))
            SlideNotice.show(this, "Blocked by NSFW filter", "filter", UiKit.COLOR_DANGER)
        } else {
            session.loadUri(targetUrl)
        }
        app.tabManager.persistTabs()
        expandToolbar(animated = true)
        updateChrome()
    }

    private fun updateChrome() {
        if (isFinishing || isDestroyed) return
        val tab = app.tabManager.getActiveTab()
        val accent = app.prefs.accent.hex
        val isHome = tab == null || tab.isHome
        val hasPendingNavigation = tab?.pendingNavigationUrl != null
        val showRecordedPreview = tab != null && ColdRestorePreviewPolicy.shouldShowRecordedPreview(
            isHome = isHome,
            isColdRestoring = tab.isColdRestoring,
            hasPendingNavigation = hasPendingNavigation,
            isLoading = tab.isLoading
        )
        val showLiveViewBehindPreview = ColdRestorePreviewPolicy.shouldKeepLiveViewVisible(
            isColdRestoring = tab?.isColdRestoring == true,
            hasPendingNavigation = hasPendingNavigation
        )

        if ((isHome || showRecordedPreview) && isBarCompressed) {
            expandToolbar(animated = false)
        }

        if (!isHome && (!showRecordedPreview || showLiveViewBehindPreview) && _geckoView != null) {
            _geckoView?.visibility = View.VISIBLE
        } else {
            _geckoView?.visibility = View.GONE
        }
        when {
            isHome -> {
                try { tab?.session?.setActive(false) } catch (_: Exception) {}
                recordedPreviewOverlay.visibility = View.GONE
                AnimKit.animateHomeVisibility(homeOverlay, showHome = true)
            }
            showRecordedPreview -> {
                // A cold restore must keep Gecko running behind the saved image so it can
                // produce its first live paint. An offline queued navigation stays inactive.
                if (showLiveViewBehindPreview) {
                    try { tab?.session?.setActive(true) } catch (_: Exception) {}
                } else {
                    try { tab?.session?.setActive(false) } catch (_: Exception) {}
                }
                AnimKit.animateHomeVisibility(homeOverlay, showHome = false)
                renderRecordedPagePreview(tab!!)
                recordedPreviewOverlay.visibility = View.VISIBLE
            }
            else -> {
                recordedPreviewOverlay.visibility = View.GONE
                try { tab?.session?.setActive(true) } catch (_: Exception) {}
                AnimKit.animateHomeVisibility(homeOverlay, showHome = false)
            }
        }

        if (!urlInput.isFocused) {
            val desiredUrl = if (isHome) "" else tab.url
            if (urlInput.text.toString() != desiredUrl) {
                urlInput.setText(desiredUrl)
            }
        }

        layoutAdaptiveOmnibar()
        if (::extensionUi.isInitialized) extensionUi.render()

        val isBookmarked = tab != null && tab.url.startsWith("http") && app.prefs.isBookmarked(tab.url)
        val isDevOpen = _devToolsSheet?.root?.visibility == View.VISIBLE
        val isPriv = tab?.isPrivate == true
        val isLoadingNow = tab?.isLoading == true && !isHome
        urlInput.hint = BrowserUiLabels.addressBarHint(app.prefs.activeSearchProvider.displayName, isPriv)
        val hostNow = extractHost(tab?.url ?: "")
        val pausedNow = app.prefs.isHostPaused(hostNow)
        UiKit.setA11yLabel(shieldIconView, BrowserUiLabels.shieldAccessibilityLabel(tab?.url, app.prefs.adBlockEnabled, pausedNow))
        UiKit.setA11yLabel(reloadBtn, if (isLoadingNow) "Stop loading" else "Reload page")
        UiKit.setA11yLabel(tabCountBtn, "${app.tabManager.tabs.size} open tabs. Tap to switch tabs")
        if (isPriv) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        val shieldActiveHere = app.prefs.adBlockEnabled && !pausedNow
        val canGoBackNow = !isHome && tab.canGoBack
        val iconKey = "${UiKit.isLightMode}|${app.prefs.accent.id}|${app.prefs.iconTheme.id}|$shieldActiveHere|$pausedNow|$isBookmarked|$isDevOpen|${app.prefs.bottomOmnibar}|$isPriv|$isLoadingNow|$isHome|$showRecordedPreview|$canGoBackNow"
        if (iconKey != lastChromeIconKey) {
            lastChromeIconKey = iconKey
            backBtn.setImageDrawable(UiKit.iconDrawable("back", if (isHome) UiKit.TEXT_MUTED else UiKit.TEXT_SECONDARY))
            backBtn.alpha = if (isHome) 0.35f else 1f
            backBtn.isEnabled = !isHome
            reloadBtn.setImageDrawable(UiKit.iconDrawable(if (isLoadingNow) "close" else "reload", UiKit.TEXT_PRIMARY))
            homeBtn.setImageDrawable(UiKit.iconDrawable("home", UiKit.TEXT_PRIMARY))
            newTabBtn.setImageDrawable(UiKit.iconDrawable("plus", UiKit.TEXT_PRIMARY))
            menuBtn.setImageDrawable(UiKit.iconDrawable("menu", UiKit.TEXT_PRIMARY))
            hideBarBtn.setImageDrawable(UiKit.iconDrawable(if (app.prefs.bottomOmnibar) "hide_down" else "hide_up", UiKit.TEXT_SECONDARY))
            shieldIconView.setImageDrawable(
                UiKit.iconDrawable(if (shieldActiveHere) "shield" else "shield_off", if (shieldActiveHere) accent else UiKit.TEXT_MUTED)
            )
            bookmarkBtn.setImageDrawable(
                UiKit.iconDrawable(if (isBookmarked) "star_filled" else "star", if (isBookmarked) accent else UiKit.TEXT_PRIMARY)
            )
            val tabBorderColor = if (isPriv) UiKit.COLOR_WARN else UiKit.TEXT_PRIMARY
            tabCountBtn.setTextColor(tabBorderColor)
            tabCountBtn.background = UiKit.roundedBg(this, Color.TRANSPARENT, 6, tabBorderColor, 2)
            devToolsBtn.setImageDrawable(
                UiKit.iconDrawable("code", if (isDevOpen) accent else UiKit.TEXT_PRIMARY)
            )
            progressBar.progressDrawable?.setTint(accent)
        }

        val countStr = app.tabManager.tabs.size.toString()
        if (tabCountBtn.text.toString() != countStr) {
            tabCountBtn.text = countStr
            AnimKit.animateBadgePulse(tabCountBtn)
        }
    }

    private fun handleNsfwToggle(enabled: Boolean) {
        app.prefs.nsfwFilterEnabled = enabled
        app.nsfwGuardBridge.pushState()
        app.shieldBridge.pushConfig()
        val tab = app.tabManager.getActiveTab()
        if (!enabled && tab != null && !tab.isHome) {
            val curUrl = tab.url
            if (curUrl.startsWith("moz-extension://") || curUrl.startsWith("data:text/html")) {
                if (tab.canGoBack) tab.session?.goBack() else goHome(tab)
            } else if (curUrl.startsWith("http")) {
                val cleanUrl = NsfwFilter.stripSafeSearch(curUrl)
                if (cleanUrl != curUrl) {
                    tab.url = cleanUrl
                    requestTabReload(tab)
                } else {
                    requestTabReload(tab)
                }
            }
        }
        SlideNotice.show(
            this,
            if (enabled) "Adult-content filter enabled" else "Adult-content filter disabled",
            "filter"
        )
    }

    private fun applyForceDarkChange() {
        app.applyRuntimePrivacySettings()
        app.shieldBridge.pushConfig()
        val tab = app.tabManager.getActiveTab()
        if (tab != null && !tab.isHome) {
            requestTabReload(tab)
        }
        SlideNotice.show(
            this,
            if (app.prefs.forcedDark) "Dark web pages enabled" else "Dark web pages disabled",
            "moon"
        )
    }

    private fun openBrowserMenu() {
        val decor = window.decorView
        val imeVisible = ViewCompat.getRootWindowInsets(decor)
            ?.isVisible(WindowInsetsCompat.Type.ime()) == true
        if (!imeVisible) {
            urlInput.clearFocus()
            showBrowserMenuDialogNow()
            return
        }

        hideKeyboard()
        urlInput.clearFocus()
        fun showAfterImeCloses(attempt: Int) {
            val stillVisible = ViewCompat.getRootWindowInsets(decor)
                ?.isVisible(WindowInsetsCompat.Type.ime()) == true
            if (stillVisible && attempt < 12) {
                decor.postDelayed({ showAfterImeCloses(attempt + 1) }, 40L)
            } else {
                showBrowserMenuDialogNow()
            }
        }
        decor.post { showAfterImeCloses(0) }
    }

    private fun showBrowserMenuDialogNow() {
        val tab = app.tabManager.getActiveTab()
        BrowserMenuDialog(
            context = this,
            app = app,
            activeTab = tab,
            onBack = {
                if (tab != null) handleSmartBack(tab)
            },
            onForward = { tab?.session?.goForward() },
            onReload = { if (tab != null && !tab.isHome) requestTabReload(tab) else homeManager.refresh(forceRebuild = true) },
            onToggleBookmark = {
                if (tab != null && tab.url.startsWith("http")) {
                    val added = app.prefs.toggleBookmark(tab.title, tab.url)
                    updateChrome()
                    SlideNotice.show(this, if (added) "Bookmark saved" else "Bookmark removed", "bookmark")
                }
            },
            onShare = {
                val u = tab?.url ?: ""
                if (u.startsWith("http")) {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, tab?.title ?: "Link")
                        putExtra(Intent.EXTRA_TEXT, u)
                    }
                    startActivity(Intent.createChooser(shareIntent, "Share page"))
                }
            },
            onNewTab = { priv ->
                captureActiveThumbnail()
                app.tabManager.createTab(url = "", isPrivate = priv, select = true, delegateBinder = ::bindSessionDelegates)
                attachActiveTab(forceResume = true, animateKind = "create")
                homeManager.refresh(forceRebuild = true)
            },
            onOpenLibrary = { section ->
                when (section) {
                    "history" -> sideTabController.open(1)
                    "bookmarks" -> sideTabController.open(0)
                    else -> openControlCenter(3, section)
                }
            },
            onFindInPage = {
                findBar.visibility = View.VISIBLE
                AnimKit.animateSheetEntry(findBar)
                findInput.requestFocus()
            },
            onToggleDesktop = {
                app.prefs.desktopMode = !app.prefs.desktopMode
                app.tabManager.applySessionSettingsToActive()
                tab?.let { requestTabReload(it) }
                SlideNotice.show(this, if (app.prefs.desktopMode) "Desktop user agent on" else "Mobile user agent restored", "desktop")
            },
            onToggleForceDark = {
                app.prefs.forcedDark = !app.prefs.forcedDark
                applyForceDarkChange()
            },
            onToggleShield = {
                app.prefs.adBlockEnabled = !app.prefs.adBlockEnabled
                app.shieldBridge.pushConfig()
                homeManager.refresh(forceRebuild = true)
                updateChrome()
                SlideNotice.show(this, if (app.prefs.adBlockEnabled) "Shield enabled" else "Shield paused", "shield")
            },
            onToggleNsfw = { handleNsfwToggle(!app.prefs.nsfwFilterEnabled) },
            onToggleToolbarPosition = {
                app.prefs.bottomOmnibar = !app.prefs.bottomOmnibar
                app.prefs.syncCurrentToActiveProfile()
                applyFullThemeRefresh()
                SlideNotice.show(
                    this,
                    if (app.prefs.bottomOmnibar) "Toolbar moved to bottom" else "Toolbar moved to top",
                    if (app.prefs.bottomOmnibar) "hide_down" else "hide_up"
                )
            },
            onOpenDevTools = {
                devToolsSheet.show()
                updateChrome()
            },
            onOpenExtensions = { openControlCenter(1, scrollToExtensions = true) },
            onEditHomeLayout = { enterHomeLayoutEditMode() },
            onOpenSettings = { tabIdx -> openControlCenter(tabIdx) },
            onOpenUrl = { targetUrl ->
                app.tabManager.createTab(
                    url = targetUrl,
                    isPrivate = false,
                    select = true,
                    delegateBinder = ::bindSessionDelegates
                )
                attachActiveTab(forceResume = true, animateKind = "create")
            }
        ).show()
    }

    private fun showShieldQuickMenu() {
        val tab = app.tabManager.getActiveTab()
        val url = tab?.url ?: ""
        val host = extractHost(url)
        val isPaused = host.isNotEmpty() && app.prefs.getPausedHosts().contains(host.lowercase())
        val isBookmarked = url.startsWith("http") && app.prefs.isBookmarked(url)
        val accent = app.prefs.accent.hex

        val group = UiKit.groupCard(this)
        var modal: android.app.Dialog? = null

        fun addItem(icon: String, text: String, action: () -> Unit) {
            if (group.childCount > 0) group.addView(UiKit.divider(this, 40))
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(UiKit.dp(this@MainActivity, 13), UiKit.dp(this@MainActivity, 11), UiKit.dp(this@MainActivity, 13), UiKit.dp(this@MainActivity, 11))
                setOnClickListener {
                    AnimKit.animateTap(this) {
                        modal?.dismiss()
                        action()
                    }
                }
            }
            row.addView(ImageView(this).apply {
                setImageDrawable(UiKit.iconDrawable(icon, accent))
                layoutParams = LinearLayout.LayoutParams(UiKit.dp(this@MainActivity, 17), UiKit.dp(this@MainActivity, 17)).apply {
                    marginEnd = UiKit.dp(this@MainActivity, 10)
                }
            })
            row.addView(UiKit.label(this, text, 13.5f, UiKit.TEXT_PRIMARY))
            group.addView(row)
        }

        val connText = BrowserUiLabels.connectionStatusLabel(url)
        group.addView(UiKit.label(this, connText, 11.5f, UiKit.TEXT_SECONDARY).apply {
            setPadding(UiKit.dp(this@MainActivity, 13), UiKit.dp(this@MainActivity, 10), UiKit.dp(this@MainActivity, 13), UiKit.dp(this@MainActivity, 8))
        })
        if (host.isNotEmpty()) {
            val origin = SitePermissionStore.normalizeOrigin(url)
            val savedSitePerms = origin?.let { app.prefs.sitePermissions.listAll()[it] }
            if (!savedSitePerms.isNullOrEmpty()) {
                savedSitePerms.forEach { (permType, allowed) ->
                    val permLabel = SitePermissionStore.permissionLabel(permType) ?: "Permission"
                    val stateLabel = if (allowed) "Allowed" else "Denied"
                    addItem("lock", "$permLabel: $stateLabel (tap to reset)") {
                        app.prefs.sitePermissions.clearPermission(url, permType)
                        SlideNotice.show(this, "Reset $permLabel permission for $host", "check")
                    }
                }
                if (savedSitePerms.size > 1) {
                    addItem("lock", "Reset all ${savedSitePerms.size} saved site permissions") {
                        app.prefs.sitePermissions.clearOrigin(url)
                        SlideNotice.show(this, "All site permissions reset for $host", "check")
                    }
                }
            }
            val cookieModeShort = if (app.prefs.isCookieCompatHost(host)) {
                "Login compatibility ON"
            } else {
                app.prefs.cookiePolicy.shortLabel
            }
            addItem("lock", "Cookies & site data · $cookieModeShort") {
                if (tab != null) {
                    CookieDialogs.showSiteCookiesDialog(
                        context = this,
                        app = app,
                        tab = tab,
                        host = host,
                        onCompatToggled = { enabled ->
                            tab.session?.settings?.useTrackingProtection = !enabled
                            requestTabReload(tab)
                            updateChrome()
                        },
                        onOpenCookieManager = { openControlCenter(0) }
                    )
                }
            }
            addItem("shield", if (isPaused) "Resume shield on $host" else "Pause shield on $host") {
                app.prefs.setHostPaused(host, !isPaused)
                app.shieldBridge.pushConfig()
                tab?.let { requestTabReload(it) }
                homeManager.refresh(forceRebuild = true)
                updateChrome()
                SlideNotice.show(this, if (isPaused) "Shield resumed on $host" else "Shield paused on $host", "shield")
            }
            addItem("bookmark", if (isBookmarked) "Remove bookmark" else "Bookmark page") {
                val added = app.prefs.toggleBookmark(tab?.title ?: host, url)
                updateChrome()
                SlideNotice.show(this, if (added) "Bookmark saved" else "Bookmark removed", "bookmark")
            }
            addItem("home", "Go to home screen") {
                if (tab != null) goHome(tab)
            }
        }
        addItem("lock", "Google sign-in prompt blocker: ${if (app.prefs.blockGoogleSso) "On" else "Off"}") {
            app.prefs.blockGoogleSso = !app.prefs.blockGoogleSso
            app.shieldBridge.pushConfig()
            SlideNotice.show(this, if (app.prefs.blockGoogleSso) "Sign-in prompts blocked" else "Sign-in prompts allowed", "shield")
        }
        addItem("filter", "Adult filter: ${if (app.prefs.nsfwFilterEnabled) "On" else "Off"}") {
            handleNsfwToggle(!app.prefs.nsfwFilterEnabled)
        }
        addItem("settings", "Privacy & filter settings") { openControlCenter(0) }

        modal = UiKit.showModalDialog(
            context = this,
            title = "Shield (${tab?.blockedOnTab ?: 0} blocked)",
            content = group,
            positiveText = "Close",
            accentColor = accent
        )
    }

    private fun openTabSwitcher() {
        TabSwitcherDialog(
            context = this,
            app = app,
            onSelectTab = { id ->
                app.tabManager.selectTab(id, ::bindSessionDelegates)
                attachActiveTab(forceResume = true, animateKind = "switch")
            },
            onCloseTab = { id ->
                val closing = app.tabManager.tabs.firstOrNull { it.id == id }
                val eligibleUndo = closing != null && TabUndoPolicy.captureIfEligible(
                    url = closing.url,
                    title = closing.title,
                    isPrivate = closing.isPrivate,
                    isHomePage = closing.isHomePage
                ) != null
                app.tabManager.closeTab(id, ::bindSessionDelegates)
                attachActiveTab(forceResume = true, animateKind = "switch")
                if (eligibleUndo) {
                    val snap = app.tabManager.lastClosedTab
                    val shortTitle = (snap?.title ?: "tab").take(26)
                    SlideNotice.show(this, "Closed $shortTitle · Tap to undo", "tabs", onClick = {
                        val restored = app.tabManager.restoreLastClosedTab(::bindSessionDelegates)
                        if (restored != null) {
                            attachActiveTab(forceResume = true, animateKind = "create")
                            SlideNotice.show(this, "Tab restored", "check")
                        }
                    })
                }
            },
            onNewTab = { priv ->
                app.tabManager.createTab(url = "", isPrivate = priv, select = true, delegateBinder = ::bindSessionDelegates)
                attachActiveTab(forceResume = true, animateKind = "create")
                homeManager.refresh(forceRebuild = true)
            },
            onBurnAll = {
                val warn = UiKit.label(
                    this,
                    "This closes all open tabs (normal and private). Cookies, website data, and browsing history will be kept.",
                    13f,
                    UiKit.TEXT_SECONDARY
                )
                UiKit.showModalDialog(
                    context = this,
                    title = "Close all tabs?",
                    content = warn,
                    positiveText = "Close all",
                    negativeText = "Cancel",
                    accentColor = UiKit.COLOR_DANGER,
                    onPositive = {
                        app.tabManager.closeAllTabs(::bindSessionDelegates)
                        app.shieldBridge.clearLogs()
                        attachActiveTab(forceResume = true, animateKind = "create")
                        homeManager.refresh(forceRebuild = true)
                        SlideNotice.show(this, "All tabs closed · Cookies and history kept", "tabs")
                    }
                )
            }
        ).show()
    }

    private fun applyToolbarStyle() {
        if (!::omnibarContainer.isInitialized || !::omnibarPrimaryRow.isInitialized) return
        val spec = app.prefs.activeUiThemeSpec()
        val floating = spec.toolbar.style == "floating"
        if (app.prefs.glassModeEnabled) {
            if (::rootLayout.isInitialized) rootLayout.setBackgroundColor(UiKit.BG_BASE)
            omnibarContainer.setBackgroundColor(Color.TRANSPARENT)
            val side = UiKit.dp(this, if (floating) 8 else 5)
            omnibarContainer.setPadding(side, UiKit.dp(this, 4), side, UiKit.dp(this, 4))
            omnibarPrimaryRow.background = UiKit.glassBg(
                this,
                UiKit.BG_PILL,
                app.prefs.accent.hex,
                if (floating) 22 else 16,
                UiKit.BORDER_SUBTLE,
                1
            )
            omnibarPrimaryRow.elevation = UiKit.dp(this, 6).toFloat()
            return
        }
        if (floating) {
            if (::rootLayout.isInitialized) rootLayout.setBackgroundColor(UiKit.BG_BASE)
            omnibarContainer.setBackgroundColor(Color.TRANSPARENT)
            val side = UiKit.dp(this, 8)
            omnibarContainer.setPadding(side, UiKit.dp(this, 4), side, UiKit.dp(this, 4))
            omnibarPrimaryRow.background = UiKit.roundedBg(this, UiKit.BG_GLASS, 22, UiKit.BORDER_SUBTLE, 1)
            omnibarPrimaryRow.elevation = UiKit.dp(this, 7).toFloat()
        } else {
            if (::rootLayout.isInitialized) rootLayout.setBackgroundColor(UiKit.BG_BAR)
            omnibarContainer.setBackgroundColor(UiKit.BG_BAR)
            omnibarContainer.setPadding(0, 0, 0, 0)
            omnibarPrimaryRow.background = null
            omnibarPrimaryRow.elevation = 0f
        }
    }

    private fun handleLayoutGesture(direction: SwipeDirection) {
        if (isFinishing || isDestroyed) return
        val action = SwipeGesturePolicy.actionFor(app.prefs.activeUiThemeSpec(), direction)
        if (action == "none" || action.isBlank()) return
        try {
            when (action) {
                "back" -> app.tabManager.getActiveTab()?.let { handleSmartBack(it) }
                "forward" -> app.tabManager.getActiveTab()?.session?.goForward()
                "reload" -> {
                    val tab = app.tabManager.getActiveTab() ?: return
                    when {
                        tab.isHome -> homeManager.refresh(forceRebuild = true)
                        tab.isLoading -> tab.session?.stop()
                        else -> requestTabReload(tab)
                    }
                }
                "new_tab" -> {
                    captureActiveThumbnail()
                    app.tabManager.createTab(url = "", isPrivate = false, select = true, delegateBinder = ::bindSessionDelegates)
                    attachActiveTab(forceResume = true, animateKind = "create")
                    homeManager.refresh(forceRebuild = true)
                }
                "tabs" -> openTabSwitcher()
                "home" -> app.tabManager.getActiveTab()?.let { goHome(it) }
                "toggle_toolbar" -> if (isBarCompressed) expandToolbar() else compressToolbar(force = true)
                "side_tab" -> sideTabController.open(0)
                "menu" -> openBrowserMenu()
            }
        } catch (_: Exception) {}
    }

    private fun launchLayoutImporter() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/json", "text/plain", "application/octet-stream"))
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_PICK_LAYOUT)
        } catch (_: Exception) {
            SlideNotice.show(this, "Could not open layout file picker", "close", UiKit.COLOR_DANGER)
        }
    }

    private fun launchLayoutExporter(json: String, name: String) {
        pendingLayoutExportJson = json
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = LayoutSchema.MIME_TYPE
            putExtra(Intent.EXTRA_TITLE, name.ifBlank { "botova-layout${UiThemeSpec.FILE_EXTENSION}" })
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_SAVE_LAYOUT)
        } catch (_: Exception) {
            pendingLayoutExportJson = null
            SlideNotice.show(this, "Could not open save dialog", "close", UiKit.COLOR_DANGER)
        }
    }

    private fun readLayoutFileText(uri: Uri): String? = try {
        contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
            val sb = StringBuilder()
            val buf = CharArray(4096)
            while (sb.length < MAX_LAYOUT_IMPORT_CHARS) {
                val n = reader.read(buf)
                if (n <= 0) break
                sb.append(buf, 0, n)
            }
            sb.toString()
        }
    } catch (_: Exception) {
        null
    }

    private fun writeLayoutFile(uri: Uri, json: String): Boolean = try {
        val out = contentResolver.openOutputStream(uri, "wt") ?: return false
        out.use { stream ->
            stream.write(json.toByteArray(Charsets.UTF_8))
            stream.flush()
        }
        true
    } catch (_: Exception) {
        false
    }

    private fun launchXpiPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/x-xpinstall", "application/zip", "application/octet-stream"))
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_PICK_XPI)
        } catch (_: Exception) {
            SlideNotice.show(this, "Could not open file picker", "close", UiKit.COLOR_DANGER)
        }
    }

    private fun sideloadExtensionFromUri(uri: Uri) {
        SlideNotice.show(this, "Sideloading .xpi extension...", "extensions")
        app.extensionManager.sideloadFromUri(uri) { ext, err ->
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (ext != null) {
                    SlideNotice.show(this, "${ext.metaData.name ?: "Extension"} installed", "check")
                    _settingsController?.refreshIfOpen()
                    extensionUi.syncInstalledExtensions()
                    updateChrome()
                } else {
                    SlideNotice.show(this, "Sideload failed: ${err?.message ?: "invalid .xpi file"}", "close", UiKit.COLOR_DANGER)
                }
            }
        }
    }

    private fun handleXpiIntent(intent: Intent?): Boolean {
        val data = intent?.data ?: return false
        if (intent.action != Intent.ACTION_VIEW) return false
        val scheme = data.scheme?.lowercase()
        if (scheme != "content" && scheme != "file") return false
        val mime = intent.type.orEmpty()
        val path = data.toString().substringBefore('?')
        val isXpi = mime == "application/x-xpinstall" || path.endsWith(".xpi", ignoreCase = true) ||
            app.extensionManager.isXpiFileName(data.lastPathSegment)
        if (!isXpi) return false
        sideloadExtensionFromUri(data)
        return true
    }

    private fun openExtensionUrlInNewTab(url: String) {
        if (isFinishing || isDestroyed || url.isBlank()) return
        try {
            captureActiveThumbnail()
            app.tabManager.createTab(
                url = url,
                isPrivate = false,
                select = true,
                delegateBinder = ::bindSessionDelegates
            )
            attachActiveTab(forceResume = true, animateKind = "create")
            updateChrome()
        } catch (_: Exception) {}
    }

    /** Creates a live GeckoSession + tab for WebExtension tabs.create / options pages. */
    private fun createExtensionTab(url: String, isPrivate: Boolean): GeckoSession? {
        if (isFinishing || isDestroyed) return null
        return try {
            val settings = GeckoSessionSettings.Builder()
                .usePrivateMode(isPrivate)
                .useTrackingProtection(true)
                .allowJavascript(app.prefs.jsEnabled)
                .userAgentMode(
                    if (app.prefs.desktopMode) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
                    else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
                )
                .userAgentOverride(UserAgentPolicy.resolveUserAgent(app.prefs.desktopMode))
                .viewportMode(
                    if (app.prefs.desktopMode) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
                    else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
                )
                .build()
            val newSession = GeckoSession(settings)
            val newTab = TabItem(
                url = url,
                title = url,
                isPrivate = isPrivate,
                isHomePage = false,
                isLoading = true,
                isHibernated = false,
                session = newSession,
                awaitingGeckoOpen = true
            )
            bindSessionDelegates(newTab, newSession)
            try { newSession.open(app.geckoRuntime) } catch (_: Exception) {}
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                captureActiveThumbnail()
                app.tabManager.tabs.add(newTab)
                app.tabManager.setActiveId(newTab.id)
                app.tabManager.persistTabs()
                attachActiveTab(forceResume = true, animateKind = "create")
                updateChrome()
            }
            newSession
        } catch (_: Exception) {
            null
        }
    }

    private fun openControlCenter(
        initialTab: Int,
        initialLibrarySection: String = "downloads",
        scrollToExtensions: Boolean = false
    ) {
        if (_sideTabController?.isOpen == true) {
            _sideTabController?.close()
        }
        settingsController.show(initialTab, initialLibrarySection, scrollToExtensions)
    }

    private fun extractHost(url: String): String {
        return try {
            Uri.parse(url).host ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun hideKeyboard() {
        currentFocus?.let { v ->
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(v.windowToken, 0)
            v.clearFocus()
        }
    }

    private fun handleBackNavigation() {
        if (searchOverlayOpen) {
            dismissSearchOverlay(restoreUrl = true)
            return
        }
        if (::extensionUi.isInitialized && extensionUi.isSidebarOpen) {
            extensionUi.closeExtensionSidebar()
            return
        }
        if (isVideoFullscreen) {
            app.tabManager.getActiveTab()?.session?.exitFullScreen()
            setVideoFullscreenUi(false)
            return
        }
        if (_sideTabController?.isOpen == true) {
            _sideTabController?.close()
            return
        }
        if (homeManager.isEditing) {
            homeManager.exitEditMode()
            return
        }
        if (_settingsController?.handleBack() == true) {
            return
        }
        if (findBar.visibility == View.VISIBLE) {
            app.tabManager.getActiveTab()?.session?.finder?.clear()
            AnimKit.animateSheetExit(findBar) { findBar.visibility = View.GONE }
            return
        }
        if (_devToolsSheet?.root?.visibility == View.VISIBLE) {
            _devToolsSheet?.hide()
            return
        }
        val tab = app.tabManager.getActiveTab()
        if (tab != null && !tab.isHome) {
            handleSmartBack(tab)
            return
        }
        finish()
    }

    @Deprecated("Deprecated in Java")
    @SuppressLint("GestureBackNavigation")
    override fun onBackPressed() {
        handleBackNavigation()
    }

    private fun showSavePasswordPrompt(url: String, title: String, username: String, password: String) {
        if (isFinishing || isDestroyed || !app.prefs.passwordAutoSaveEnabled) return
        if (!app.passwordManager.isAccessAllowed() || app.passwordManager.vaultHealth != VaultHealth.HEALTHY) return
        val host = extractHost(url).ifBlank { url }
        val existing = app.passwordManager.search(host).firstOrNull {
            it.host.equals(host, ignoreCase = true) &&
                it.username.equals(username, ignoreCase = true) &&
                it.password == password
        }
        if (existing != null) return

        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(UiKit.label(this, "Encrypted locally with AES-256-GCM. Zero plaintext logs or cache.", 11.5f, UiKit.TEXT_SECONDARY))
        box.addView(UiKit.spacer(this, 10))
        val userEt = UiKit.styledEditText(this, "Username or email", username)
        box.addView(userEt)

        UiKit.showModalDialog(
            context = this,
            title = "Save password for $host?",
            content = box,
            positiveText = "Save encrypted",
            negativeText = "Not now",
            accentColor = app.prefs.accent.hex,
            onPositive = {
                val finalUser = userEt.text.toString().trim()
                val siteName = title.trim().ifBlank { host.substringBefore(".").replaceFirstChar { it.uppercase() } }
                app.passwordManager.addOrUpdate(siteName, url, finalUser, password)
                SlideNotice.show(this, "Login encrypted & saved", "check")
            }
        )
    }
}
