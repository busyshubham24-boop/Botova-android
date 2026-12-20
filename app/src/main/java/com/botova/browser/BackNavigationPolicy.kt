package com.botova.browser

enum class BackNavigationAction {
    IGNORE_BOUNCE,
    GO_BACK,
    STOP_AND_GO_BACK,
    CLOSE_TO_OPENER,
    ESCAPE_TO_HOME
}

/**
 * Chrome-like back navigation policy with history-trap protection:
 * - When a tab has no back history and was opened by another tab (target=_blank / window.open),
 *   closes the child tab and returns to the opener tab where the user left off.
 * - Ignores accidental rapid double-bounce (< 200ms) on the same URL.
 * - Escalates 2nd press on a stuck URL to stop() + goBack().
 * - Escalates repeated stuck presses on the same URL within 2s to escape cleanly.
 */
class BackNavigationTracker(
    private val bounceWindowMs: Long = 200L,
    private val stuckWindowMs: Long = 2000L
) {
    private var lastUrl: String = ""
    private var lastPressMs: Long = 0L
    private var stuckCount: Int = 0

    fun onLocationChanged(newUrl: String?) {
        val clean = newUrl.orEmpty()
        if (clean != lastUrl) {
            lastUrl = clean
            lastPressMs = 0L
            stuckCount = 0
        }
    }

    fun onBackRequested(
        nowMs: Long,
        currentUrl: String,
        canGoBack: Boolean,
        hasOpenerTab: Boolean = false
    ): BackNavigationAction {
        if (!canGoBack) {
            reset()
            return if (hasOpenerTab) {
                BackNavigationAction.CLOSE_TO_OPENER
            } else {
                BackNavigationAction.ESCAPE_TO_HOME
            }
        }
        val elapsed = nowMs - lastPressMs
        if (stuckCount > 0 && currentUrl == lastUrl && elapsed in 0 until bounceWindowMs) {
            return BackNavigationAction.IGNORE_BOUNCE
        }
        if (stuckCount > 0 && currentUrl == lastUrl && elapsed in bounceWindowMs until stuckWindowMs) {
            stuckCount++
            lastPressMs = nowMs
            return if (stuckCount >= 3) {
                reset()
                if (hasOpenerTab) BackNavigationAction.CLOSE_TO_OPENER else BackNavigationAction.ESCAPE_TO_HOME
            } else {
                BackNavigationAction.STOP_AND_GO_BACK
            }
        }
        lastUrl = currentUrl
        lastPressMs = nowMs
        stuckCount = 1
        return BackNavigationAction.GO_BACK
    }

    fun reset() {
        lastUrl = ""
        lastPressMs = 0L
        stuckCount = 0
    }
}
