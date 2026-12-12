package com.botova.browser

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
            if (isHomeSentinel(cleanUrl)) {
                if (idx == requestedActiveIndex) {
                    mappedActive = valid.size
                }
                valid.add(SavedTabRecord(HOME_TAB_SENTINEL, "New tab"))
                return@forEachIndexed
            }
            if (!isPersistableUrl(cleanUrl)) return@forEachIndexed
            if (idx == requestedActiveIndex) {
                mappedActive = valid.size
            }
            valid.add(SavedTabRecord(cleanUrl, sanitizeTitle(rec.title, cleanUrl)))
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
                eligible.add(tab.id to SavedTabRecord(HOME_TAB_SENTINEL, "New tab"))
                return@forEach
            }
            val cleanUrl = tab.url.trim()
            if (!isPersistableUrl(cleanUrl)) return@forEach
            eligible.add(tab.id to SavedTabRecord(cleanUrl, sanitizeTitle(tab.title, cleanUrl)))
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
    val isHomePage: Boolean
)


/**
 * Silent background cache maintenance policy (runs every 5th cold launch).
 * Clears strictly non-essential temporary caches; never touches cookies,
 * auth sessions, DOM storage, site data, permissions, or user files.
 */
object LaunchCacheMaintenancePolicy {
    const val CLEANUP_INTERVAL_LAUNCHES = 5

    fun shouldClearCaches(launchCount: Int): Boolean =
        launchCount > 0 && launchCount % CLEANUP_INTERVAL_LAUNCHES == 0

    fun safeGeckoClearFlags(): Long =
        org.mozilla.geckoview.StorageController.ClearFlags.ALL_CACHES
}
