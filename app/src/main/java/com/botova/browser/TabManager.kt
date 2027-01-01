package com.botova.browser

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.graphics.Bitmap
import java.io.File
import android.os.Debug
import android.os.Handler
import android.os.Looper
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.StorageController
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

data class TabItem(
    val id: String = UUID.randomUUID().toString().take(8),
    var url: String = "",
    var title: String = "New tab",
    val isPrivate: Boolean = false,
    var isHomePage: Boolean = true,
    var isLoading: Boolean = false,
    var isHibernated: Boolean = false,
    var isColdRestoring: Boolean = false,
    // Activity recreation must not resurrect the loading indicator after real content painted.
    // Reset only when Gecko reports a new navigation start.
    var hasPaintedCurrentNavigation: Boolean = false,
    var isCrashed: Boolean = false,
    var lastCrashTimeMs: Long = 0L,
    var blockedOnTab: Int = 0,
    var canGoBack: Boolean = false,
    var canGoForward: Boolean = false,
    var progress: Int = 0,
    var isSecure: Boolean = false,
    var visitedGoogleAuth: Boolean = false,
    var thumbnail: Bitmap? = null,
    var session: GeckoSession? = null,
    var awaitingGeckoOpen: Boolean = false,
    var openerTabId: String? = null,
    var savedSessionState: GeckoSession.SessionState? = null,
    // Durable, non-private visual record of the last successfully rendered page.
    var previewFileName: String? = null,
    var pendingNavigationUrl: String? = null,
    var pageStatus: String = TabPageStatus.IDLE.storageValue,
    var hasRecordedPage: Boolean = false,
    var previewUrl: String = "",
    var previewTitle: String = "",
    var snapshotGeneration: Long = 0L,
    // Visual Search staging belongs to this tab and is never persisted.
    var stagedVisualUploadFile: File? = null,
    var stagedVisualUploadHost: String? = null,
    var stagedVisualSearchQuery: String = "",
    // Monotonic in-process recency for deciding which background sessions stay resident.
    var lastSelectedAtNs: Long = 0L
) {
    val isHome: Boolean get() = isHomePage
}

data class RamSnapshot(
    val jvmUsedMb: Int,
    val nativeUsedMb: Int,
    val liveTabs: Int,
    val hibernatedTabs: Int
)

object ColdStartLaunchPolicy {
    fun shouldDeferSessionCreation(isGeckoReady: Boolean, allowDeferredBoot: Boolean): Boolean =
        allowDeferredBoot && !isGeckoReady

    fun shouldShowGeckoView(isHome: Boolean, hasGeckoViewInstance: Boolean): Boolean =
        !isHome && hasGeckoViewInstance

    fun postFrameWarmupDelayMs(isHome: Boolean): Long =
        if (isHome) 800L else 0L
}

class TabManager(
    private val runtimeProvider: () -> GeckoRuntime,
    private val prefs: PrefsManager,
    private val context: Context
) {
    @Volatile
    private var networkAvailable: Boolean = false

    fun setNetworkAvailable(available: Boolean) {
        networkAvailable = available
    }

    fun isNetworkAvailable(): Boolean {
        if (!networkAvailable) return false
        return try {
            val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val active = manager.activeNetwork ?: return false
            val capabilities = manager.getNetworkCapabilities(active) ?: return false
            // NET_CAPABILITY_VALIDATED only reflects Android's connectivity probe. A usable
            // mobile/VPN network may carry traffic before that probe succeeds.
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            false
        }
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val persistGeneration = AtomicLong(0L)
    private val persistExecutor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "botova-tab-state-writer").apply { isDaemon = true }
    }
    val tabs = mutableListOf<TabItem>()
    var activeTabId: String? = null
        private set

    fun getActiveTab(): TabItem? = tabs.firstOrNull { it.id == activeTabId } ?: tabs.firstOrNull()

    fun setActiveId(id: String) {
        activeTabId = id
    }

    fun persistTabs() {
        // Snapshot mutable tab state on the caller thread, then do filtering, JSON
        // serialization and SharedPreferences writes on one background worker.
        val candidates = tabs.map {
            PersistableTabCandidate(
                id = it.id,
                url = it.url,
                title = it.title,
                isPrivate = it.isPrivate,
                isHomePage = it.isHomePage,
                isLoading = it.isLoading,
                previewFileName = it.previewFileName,
                pageStatus = it.pageStatus,
                pendingNavigationUrl = it.pendingNavigationUrl,
                hasRecordedPage = it.hasRecordedPage,
                previewUrl = it.previewUrl,
                previewTitle = it.previewTitle
            )
        }
        val selectedId = activeTabId
        val generation = persistGeneration.incrementAndGet()
        persistExecutor.execute {
            // Navigation can emit several updates in quick succession. Only the newest
            // snapshot needs to hit disk; older queued writes are discarded.
            if (generation != persistGeneration.get()) return@execute
            val (records, activeIdx) =
                SessionRestorePolicy.filterPersistableTabs(candidates, selectedId)
            if (generation != persistGeneration.get()) return@execute
            if (records.isEmpty()) {
                prefs.clearSavedSessionTabs()
            } else {
                prefs.saveSessionTabs(records, activeIdx)
            }
        }
    }

    private fun clearPersistedTabs() {
        val generation = persistGeneration.incrementAndGet()
        // Keep clear/write ordering on the same worker so an older in-flight snapshot
        // can never recreate saved tabs after the user has cleared them.
        persistExecutor.execute {
            if (generation == persistGeneration.get()) {
                prefs.clearSavedSessionTabs()
            }
        }
    }

    fun restoreSavedTabs(
        openFreshTab: Boolean,
        delegateBinder: (TabItem, GeckoSession) -> Unit,
        deferSession: Boolean = false
    ) {
        val (rawSaved, rawActiveIdx) = prefs.getSavedSessionTabs()
        val (saved, savedActiveIdx) = SessionRestorePolicy.sanitizeRestoredTabs(rawSaved, rawActiveIdx)
        if (saved.isNotEmpty()) {
            val online = isNetworkAvailable()
            saved.forEach { rec ->
                val isHomeRec = SessionRestorePolicy.isHomeSentinel(rec.url)
                tabs.add(
                    TabItem(
                        id = rec.id,
                        url = if (isHomeRec) "" else rec.url,
                        title = if (isHomeRec) "New tab" else rec.title,
                        isPrivate = false,
                        isHomePage = isHomeRec,
                        isHibernated = !isHomeRec,
                        previewFileName = rec.previewFileName,
                        pendingNavigationUrl = rec.pendingNavigationUrl
                            ?: if (!isHomeRec && !online) rec.url else null,
                        pageStatus = if (!isHomeRec && !online && rec.pendingNavigationUrl.isNullOrBlank())
                            TabPageStatus.WAITING_FOR_NETWORK.storageValue else rec.pageStatus,
                        hasRecordedPage = rec.hasRecordedPage,
                        previewUrl = rec.previewUrl,
                        previewTitle = rec.previewTitle
                    )
                )
            }
            if (openFreshTab) {
                createTab(url = "", isPrivate = false, select = true, delegateBinder = delegateBinder, deferSession = deferSession)
            } else {
                val target = tabs.getOrNull(savedActiveIdx) ?: tabs.first()
                selectTab(target.id, delegateBinder, deferSession = deferSession)
            }
        } else {
            if (rawSaved.isNotEmpty()) clearPersistedTabs()
            createTab(url = "", isPrivate = false, select = true, delegateBinder = delegateBinder, deferSession = deferSession)
        }
    }

    fun createTab(
        url: String = "",
        isPrivate: Boolean = false,
        select: Boolean = true,
        delegateBinder: (TabItem, GeckoSession) -> Unit,
        deferSession: Boolean = false
    ): TabItem {
        if (select) {
            // Only the selected tab should stay active. GeckoView says inactive sessions
            // significantly reduce their memory footprint while preserving session state.
            getActiveTab()?.session?.let { oldSession ->
                try { oldSession.setActive(false) } catch (_: Exception) {}
            }
        }
        if (select && prefs.autoHibernateTabs) {
            hibernateBackgroundTabs(exceptId = null)
        }
        val hasUrl = url.isNotBlank() && url != "about:blank"
        val waitingForNetwork = SessionRestorePolicy.isPersistableUrl(url) && !isNetworkAvailable()
        val shouldDefer = hasUrl && (deferSession || waitingForNetwork)
        val tab = TabItem(
            url = if (hasUrl) url else "",
            title = if (hasUrl) url else (if (isPrivate) "Private tab" else "New tab"),
            isPrivate = isPrivate,
            isHomePage = !hasUrl,
            isLoading = hasUrl && !shouldDefer,
            isHibernated = (!select && prefs.autoHibernateTabs) || shouldDefer,
            pendingNavigationUrl = if (waitingForNetwork) url else null,
            pageStatus = when {
                waitingForNetwork -> TabPageStatus.WAITING_FOR_NETWORK.storageValue
                hasUrl -> TabPageStatus.LOADING.storageValue
                else -> TabPageStatus.IDLE.storageValue
            }
        )
        if (select) tab.lastSelectedAtNs = System.nanoTime()
        tabs.add(tab)
        if (select) {
            activeTabId = tab.id
            if (hasUrl && !shouldDefer) {
                ensureSession(tab, delegateBinder)
                tab.session?.loadUri(url)
            }
        }
        persistTabs()
        return tab
    }

    fun selectTab(
        tabId: String,
        delegateBinder: (TabItem, GeckoSession) -> Unit,
        deferSession: Boolean = false
    ): TabItem? {
        val target = tabs.firstOrNull { it.id == tabId } ?: return null
        if (activeTabId != target.id) {
            getActiveTab()?.session?.let { oldSession ->
                try { oldSession.setActive(false) } catch (_: Exception) {}
            }
        }
        target.lastSelectedAtNs = System.nanoTime()
        if (prefs.autoHibernateTabs) {
            hibernateBackgroundTabs(exceptId = tabId)
        }
        activeTabId = target.id
        val wasHibernatedOrCrashed = target.isHibernated || target.isCrashed || target.session == null
        target.isColdRestoring = wasHibernatedOrCrashed &&
            !target.isPrivate && target.hasRecordedPage &&
            SessionRestorePolicy.isPersistableUrl(target.url)
        target.isCrashed = false
        if (!isNetworkAvailable() && target.session == null && target.savedSessionState == null &&
            !target.isHomePage && SessionRestorePolicy.isPersistableUrl(target.url)) {
            if (target.pendingNavigationUrl.isNullOrBlank()) target.pendingNavigationUrl = target.url
            target.isLoading = false
            target.isHibernated = true
            target.pageStatus = TabPageStatus.WAITING_FOR_NETWORK.storageValue
            persistTabs()
            return target
        }
        if (deferSession) {
            if (!target.isHomePage && target.url.isNotBlank()) {
                target.isLoading = true
                target.isHibernated = true
            }
            persistTabs()
            return target
        }
        val hadSavedState = target.savedSessionState != null
        ensureSession(target, delegateBinder)
        val restoreUrl = target.pendingNavigationUrl
            ?: if (wasHibernatedOrCrashed && !hadSavedState && !target.awaitingGeckoOpen && !target.isHomePage) target.url else null
        val requiresNetwork = restoreUrl?.let { SessionRestorePolicy.isPersistableUrl(it) } == true
        if (!restoreUrl.isNullOrBlank() && (!requiresNetwork || isNetworkAvailable()) && !target.awaitingGeckoOpen) {
            target.pendingNavigationUrl = null
            target.isLoading = true
            target.pageStatus = TabPageStatus.LOADING.storageValue
            target.session?.loadUri(restoreUrl)
        }
        persistTabs()
        return target
    }

    fun ensureSession(tab: TabItem, delegateBinder: (TabItem, GeckoSession) -> Unit): GeckoSession {
        tab.session?.let { existing ->
            if (PopupSessionPolicy.shouldClearAwaitingFlag(tab.awaitingGeckoOpen, existing.isOpen)) {
                tab.awaitingGeckoOpen = false
            }
            if (PopupSessionPolicy.shouldOpenSessionInApp(existing.isOpen, tab.awaitingGeckoOpen)) {
                existing.open(runtimeProvider())
            }
            tab.isHibernated = false
            return existing
        }
        val compatHost = prefs.isCookieCompatHost(tab.url)
        val settings = GeckoSessionSettings.Builder()
            .usePrivateMode(tab.isPrivate)
            .useTrackingProtection(!compatHost)
            .allowJavascript(prefs.jsEnabled)
            .userAgentMode(
                if (prefs.desktopMode) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
                else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
            )
            .userAgentOverride(UserAgentPolicy.resolveUserAgent(prefs.desktopMode))
            .viewportMode(
                if (prefs.desktopMode) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
                else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
            )
            .build()
        val session = GeckoSession(settings)
        delegateBinder(tab, session)
        session.open(runtimeProvider())
        val savedState = tab.savedSessionState
        if (savedState != null) {
            val restored = try {
                session.restoreState(savedState)
                true
            } catch (_: Exception) {
                false
            }
            // Never keep a failed state object as if it were restorable; the caller will
            // use the preserved URL as the recovery target when connectivity permits.
            tab.savedSessionState = null
            if (!restored && !tab.isHomePage && SessionRestorePolicy.isPersistableUrl(tab.url)) {
                tab.pendingNavigationUrl = tab.url
                tab.isLoading = false
                tab.pageStatus = TabPageStatus.WAITING_FOR_NETWORK.storageValue
            }
        }
        tab.session = session
        tab.awaitingGeckoOpen = false
        tab.isHibernated = false
        return session
    }

    fun applySessionSettingsToActive() {
        val session = getActiveTab()?.session ?: return
        session.settings.allowJavascript = prefs.jsEnabled
        session.settings.userAgentMode =
            if (prefs.desktopMode) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
            else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
        session.settings.userAgentOverride = UserAgentPolicy.resolveUserAgent(prefs.desktopMode)
        session.settings.viewportMode =
            if (prefs.desktopMode) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
            else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
    }

    fun hibernateBackgroundTabs(
        exceptId: String? = activeTabId,
        force: Boolean = false
    ): Int {
        val keepAliveIds = if (force) {
            emptySet()
        } else {
            BackgroundSessionRetentionPolicy.retainedIds(
                tabs.asSequence()
                    .filter { it.id != exceptId && it.session != null }
                    .map { it.id to it.lastSelectedAtNs }
                    .toList()
            )
        }
        var count = 0
        for (tab in tabs) {
            if (tab.id != exceptId && tab.session != null &&
                (force || tab.id !in keepAliveIds)
            ) {
                try {
                    tab.session?.setActive(false)
                    tab.session?.close()
                } catch (_: Exception) {}
                tab.session = null
                tab.isHibernated = true
                if (tab.isLoading && tab.url.isNotBlank()) {
                    tab.pendingNavigationUrl = tab.url
                    tab.pageStatus = TabPageStatus.WAITING_FOR_NETWORK.storageValue
                    tab.isLoading = false
                }
                count++
            }
        }
        return count
    }

    var lastClosedTab: ClosedTabSnapshot? = null
        private set

    fun restoreLastClosedTab(delegateBinder: (TabItem, GeckoSession) -> Unit): TabItem? {
        val snap = lastClosedTab ?: return null
        lastClosedTab = null
        return createTab(url = snap.url, isPrivate = false, select = true, delegateBinder = delegateBinder).also {
            it.title = snap.title
        }
    }

    fun hasLiveOpener(tab: TabItem): Boolean {
        val opener = tab.openerTabId ?: return false
        return opener != tab.id && tabs.any { it.id == opener }
    }

    fun closeTabAndReturnToOpener(tabId: String, delegateBinder: (TabItem, GeckoSession) -> Unit): TabItem? {
        val tab = tabs.firstOrNull { it.id == tabId } ?: return null
        val openerId = tab.openerTabId ?: return null
        if (openerId == tabId || tabs.none { it.id == openerId }) return null
        closeTab(tabId, delegateBinder)
        return selectTab(openerId, delegateBinder)
    }

    fun closeTab(tabId: String, delegateBinder: (TabItem, GeckoSession) -> Unit): TabItem {
        val idx = tabs.indexOfFirst { it.id == tabId }
        if (idx >= 0) {
            val removed = tabs.removeAt(idx)
            val snap = TabUndoPolicy.captureIfEligible(
                url = removed.url,
                title = removed.title,
                isPrivate = removed.isPrivate,
                isHomePage = removed.isHomePage
            )
            if (snap != null) {
                lastClosedTab = snap
            }
            try { removed.session?.close() } catch (_: Exception) {}
            removed.session = null
            removed.thumbnail?.recycle()
            removed.thumbnail = null
            TabPreviewStore.delete(context, removed.id, removed.previewFileName)
            removed.previewFileName = null
            removed.stagedVisualUploadFile?.delete()
            removed.stagedVisualUploadFile = null
            removed.stagedVisualUploadHost = null
        }
        if (tabs.isEmpty()) {
            return createTab(url = "", isPrivate = false, select = true, delegateBinder = delegateBinder)
        }
        if (activeTabId == tabId) {
            val nextIdx = (idx - 1).coerceIn(0, tabs.lastIndex)
            val next = tabs[nextIdx]
            selectTab(next.id, delegateBinder)
            persistTabs()
            return next
        }
        persistTabs()
        return getActiveTab() ?: tabs.first()
    }

    fun closeAllTabs(delegateBinder: (TabItem, GeckoSession) -> Unit): TabItem {
        lastClosedTab = null
        for (tab in tabs) {
            try { tab.session?.close() } catch (_: Exception) {}
            tab.session = null
            tab.thumbnail?.recycle()
            tab.thumbnail = null
            TabPreviewStore.delete(context, tab.id, tab.previewFileName)
            tab.previewFileName = null
            tab.stagedVisualUploadFile?.delete()
            tab.stagedVisualUploadFile = null
            tab.stagedVisualUploadHost = null
        }
        tabs.clear()
        clearPersistedTabs()
        // Closing tabs is not a request to erase shared profile data.
        // Keep cookies, site storage, and browsing history intact.
        return createTab(url = "", isPrivate = false, select = true, delegateBinder = delegateBinder)
    }

    /**
     * Single-tap thorough memory trim:
     * 1. Hibernates all background tabs
     * 2. Recycles cached tab thumbnails & clears UI thumbnail cache
     * 3. Awaits GeckoView ALL_CACHES clear, then performs two-pass GC & reports final memory
     */
    fun trimMemory(onComplete: ((hibernatedCount: Int, finalMb: Int) -> Unit)? = null): Int {
        val hibernated = hibernateBackgroundTabs(exceptId = activeTabId, force = true)
        for (tab in tabs) {
            if (tab.id != activeTabId) {
                tab.thumbnail?.let { bmp ->
                    if (!bmp.isRecycled) bmp.recycle()
                }
                tab.thumbnail = null
            }
        }
        UiKit.clearThumbnailCache()

        val finishCleanup = {
            Thread {
                try {
                    val rt = Runtime.getRuntime()
                    rt.gc()
                    rt.runFinalization()
                    Thread.sleep(90)
                    rt.gc()
                } catch (_: Exception) {}
                val snap = getRamSnapshot()
                val totalMb = snap.jvmUsedMb + snap.nativeUsedMb
                onComplete?.let { cb ->
                    mainHandler.post { cb(hibernated, totalMb) }
                }
            }.start()
        }

        try {
            runtimeProvider().storageController.clearData(StorageController.ClearFlags.ALL_CACHES)
                .accept({ finishCleanup() }, { finishCleanup() })
        } catch (_: Exception) {
            finishCleanup()
        }
        return hibernated
    }

    fun getRamSnapshot(): RamSnapshot {
        val rt = Runtime.getRuntime()
        val jvmUsed = ((rt.totalMemory() - rt.freeMemory()) / (1024 * 1024)).toInt().coerceAtLeast(1)
        val nativeUsed = (Debug.getNativeHeapAllocatedSize() / (1024 * 1024)).toInt().coerceAtLeast(0)
        val live = tabs.count { it.session != null }
        val hib = tabs.count { it.session == null }
        return RamSnapshot(jvmUsed, nativeUsed, live, hib)
    }
}
