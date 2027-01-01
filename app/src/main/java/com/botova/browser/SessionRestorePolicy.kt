package com.botova.browser

import java.util.UUID

/**
 * Pure, unit-testable rules for session restoration and crash-loop protection.
 *
 * Guarantees:
 * - Private tabs are never persisted into normal session restore.
 * - Only valid http:// or https:// URLs are saved or restored (rejecting javascript:, file:, data:, about:).
 * - Titles are sanitized and bounded to prevent malformed restore state.
 * - Repeated content-process crashes within a short window trip a loop guard instead of reloading infinitely.
 */
object SessionRestorePolicy {

    const val MAX_SAVED_TABS = 150
    const val MAX_TITLE_LENGTH = 160
    const val MAX_URL_LENGTH = 4096
    const val CRASH_LOOP_WINDOW_MS = 10_000L
    const val HOME_TAB_SENTINEL = "botova:home"

    private val TAB_ID_PATTERN = Regex("[a-f0-9]{8}")
    private val PREVIEW_FILE_PATTERN = Regex("tab_([a-f0-9]{8})_([0-9]{1,16})\\.jpg")

    fun sanitizeTabId(value: String?): String =
        value?.lowercase()?.takeIf { TAB_ID_PATTERN.matches(it) }
            ?: UUID.randomUUID().toString().take(8)

    fun sanitizePreviewFileName(value: String?, tabId: String): String? {
        val candidate = value?.trim() ?: return null
        val match = PREVIEW_FILE_PATTERN.matchEntire(candidate) ?: return null
        return candidate.takeIf { match.groupValues[1] == tabId }
    }

    fun isHomeSentinel(url: String?): Boolean =
        url?.trim()?.equals(HOME_TAB_SENTINEL, ignoreCase = true) == true

    fun isPersistableUrl(url: String?): Boolean {
        val trimmed = url?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.length > MAX_URL_LENGTH) return false
        if (trimmed.any { it.code < 0x20 || it.code == 0x7F }) return false
        val lower = trimmed.lowercase()
        return (lower.startsWith("https://") || lower.startsWith("http://")) &&
            lower.substringAfter("://").substringBefore('/').isNotBlank()
    }

    fun sanitizeTitle(title: String?, fallbackUrl: String): String {
        val cleaned = (title ?: "")
            .replace(Regex("[\\u0000-\\u001F\\u007F]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(MAX_TITLE_LENGTH)
        return cleaned.ifBlank { fallbackUrl.take(MAX_TITLE_LENGTH) }
    }

    /**
     * Filters and sanitizes raw restored tab records and clamps [requestedActiveIndex]
     * into the valid range of the sanitized list (or -1 if empty).
     */
    fun sanitizeRestoredTabs(
        records: List<SavedTabRecord>,
        requestedActiveIndex: Int
    ): Pair<List<SavedTabRecord>, Int> {
        val valid = ArrayList<SavedTabRecord>(records.size.coerceAtMost(MAX_SAVED_TABS))
        var mappedActive = -1
        records.forEachIndexed { idx, rec ->
            if (valid.size >= MAX_SAVED_TABS) return@forEachIndexed
            val cleanUrl = rec.url.trim()
            val tabId = sanitizeTabId(rec.id)
            if (isHomeSentinel(cleanUrl)) {
                if (idx == requestedActiveIndex) mappedActive = valid.size
                valid.add(SavedTabRecord(HOME_TAB_SENTINEL, "New tab", id = tabId))
                return@forEachIndexed
            }
            if (!isPersistableUrl(cleanUrl)) return@forEachIndexed
            if (idx == requestedActiveIndex) mappedActive = valid.size
            val wasInterrupted = rec.pageStatus == TabPageStatus.LOADING.storageValue
            val pending = rec.pendingNavigationUrl?.trim()?.takeIf { isPersistableUrl(it) }
                ?: if (wasInterrupted) cleanUrl else null
            val restoredStatus = if (wasInterrupted || pending != null) {
                TabPageStatus.WAITING_FOR_NETWORK
            } else {
                TabPageStatus.fromStorage(rec.pageStatus)
            }
            valid.add(
                SavedTabRecord(
                    url = cleanUrl,
                    title = sanitizeTitle(rec.title, cleanUrl),
                    id = tabId,
                    previewFileName = sanitizePreviewFileName(rec.previewFileName, tabId),
                    pageStatus = restoredStatus.storageValue,
                    pendingNavigationUrl = pending,
                    hasRecordedPage = rec.hasRecordedPage,
                    previewUrl = if (isPersistableUrl(rec.previewUrl)) rec.previewUrl else cleanUrl,
                    previewTitle = sanitizeTitle(rec.previewTitle, cleanUrl)
                )
            )
        }
        if (valid.isEmpty()) return emptyList<SavedTabRecord>() to -1
        val finalActive = if (mappedActive in valid.indices) mappedActive else 0
        return valid to finalActive
    }

    /**
     * Filters live tabs for persistence: strictly excludes private tabs, home tabs,
     * and non-web URLs.
     */
    fun filterPersistableTabs(
        tabs: List<PersistableTabCandidate>,
        activeTabId: String?
    ): Pair<List<SavedTabRecord>, Int> {
        val eligible = ArrayList<Pair<String, SavedTabRecord>>()
        tabs.forEach { tab ->
            if (tab.isPrivate) return@forEach
            if (tab.isHomePage) {
                eligible.add(tab.id to SavedTabRecord(HOME_TAB_SENTINEL, "New tab", id = sanitizeTabId(tab.id)))
                return@forEach
            }
            val cleanUrl = tab.url.trim()
            if (!isPersistableUrl(cleanUrl)) return@forEach
            val tabId = sanitizeTabId(tab.id)
            val pending = tab.pendingNavigationUrl?.takeIf { isPersistableUrl(it) }
                ?: if (tab.isLoading) cleanUrl else null
            val status = if (tab.isLoading || pending != null) TabPageStatus.WAITING_FOR_NETWORK
                else TabPageStatus.fromStorage(tab.pageStatus)
            eligible.add(
                tab.id to SavedTabRecord(
                    url = cleanUrl,
                    title = sanitizeTitle(tab.title, cleanUrl),
                    id = tabId,
                    previewFileName = sanitizePreviewFileName(tab.previewFileName, tabId),
                    pageStatus = status.storageValue,
                    pendingNavigationUrl = pending,
                    hasRecordedPage = tab.hasRecordedPage,
                    previewUrl = tab.previewUrl,
                    previewTitle = tab.previewTitle
                )
            )
        }
        if (eligible.isEmpty()) return emptyList<SavedTabRecord>() to 0

        val window = if (eligible.size <= MAX_SAVED_TABS) {
            eligible
        } else {
            val activePos = eligible.indexOfFirst { it.first == activeTabId }
            if (activePos < 0 || activePos < MAX_SAVED_TABS) {
                eligible.subList(0, MAX_SAVED_TABS)
            } else {
                val start = (activePos - MAX_SAVED_TABS + 1).coerceAtLeast(0)
                eligible.subList(start, (start + MAX_SAVED_TABS).coerceAtMost(eligible.size))
            }
        }
        var activeIdx = 0
        val out = ArrayList<SavedTabRecord>(window.size)
        window.forEachIndexed { idx, (id, rec) ->
            if (id == activeTabId) activeIdx = idx
            out.add(rec)
        }
        return out to activeIdx
    }

    /**
     * Returns true if auto-reloading is safe, or false if the tab has already crashed
     * within [CRASH_LOOP_WINDOW_MS] (preventing infinite crash-reload loops).
     */
    fun shouldAutoRecover(lastCrashTimestampMs: Long, nowMs: Long): Boolean {
        if (lastCrashTimestampMs <= 0L) return true
        return (nowMs - lastCrashTimestampMs) >= CRASH_LOOP_WINDOW_MS
    }
}

data class PersistableTabCandidate(
    val id: String,
    val url: String,
    val title: String,
    val isPrivate: Boolean,
    val isHomePage: Boolean,
    val isLoading: Boolean = false,
    val previewFileName: String? = null,
    val pageStatus: String = TabPageStatus.IDLE.storageValue,
    val pendingNavigationUrl: String? = null,
    val hasRecordedPage: Boolean = false,
    val previewUrl: String = "",
    val previewTitle: String = ""
)


enum class TabPageStatus(val storageValue: String) {
    IDLE("idle"),
    LOADING("loading"),
    LOADED("loaded"),
    WAITING_FOR_NETWORK("waiting_for_network"),
    ERROR("error"),
    CRASHED("crashed");

    companion object {
        fun fromStorage(value: String?): TabPageStatus =
            values().firstOrNull { it.storageValue == value } ?: IDLE
    }
}

/**
 * Keeps a small LRU window of background Gecko sessions alive. Older sessions are still
 * closed to bound memory use, while recent tabs can be resurfaced without a cold restore.
 */
object BackgroundSessionRetentionPolicy {
    const val MAX_BACKGROUND_SESSIONS = 3

    fun retainedIds(
        sessionsByLastSelectedNanos: List<Pair<String, Long>>,
        maxRetained: Int = MAX_BACKGROUND_SESSIONS
    ): Set<String> {
        if (maxRetained <= 0) return emptySet()
        return sessionsByLastSelectedNanos
            .sortedByDescending { it.second }
            .take(maxRetained)
            .mapTo(LinkedHashSet<String>()) { it.first }
    }
}

/**
 * Rules for surfacing a recorded page while a hibernated tab is being restored.
 * An online restore keeps GeckoView live behind the preview; an offline queued
 * destination remains a preview-only state until connectivity returns.
 */
object ColdRestorePreviewPolicy {
    fun shouldShowRecordedPreview(
        isHome: Boolean,
        isColdRestoring: Boolean,
        hasPendingNavigation: Boolean,
        isLoading: Boolean
    ): Boolean = !isHome && (isColdRestoring || (hasPendingNavigation && !isLoading))

    fun shouldKeepLiveViewVisible(
        isColdRestoring: Boolean,
        hasPendingNavigation: Boolean
    ): Boolean = isColdRestoring && !hasPendingNavigation
}

/**
 * Legacy automatic cache-cleanup hook. Automatic HTTP-cache eviction is disabled because
 * preserving reusable responses is important for fast cold-page resurfacing.
 */
object LaunchCacheMaintenancePolicy {

    // Browser HTTP cache is part of fast cold-page surfacing. Clear it only on an explicit
    // user request (for example, the manual memory/cache maintenance action), never by launch count.
    fun shouldClearCaches(launchCount: Int): Boolean = false

    fun safeGeckoClearFlags(): Long =
        org.mozilla.geckoview.StorageController.ClearFlags.ALL_CACHES
}
