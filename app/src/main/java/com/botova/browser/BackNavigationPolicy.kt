package com.botova.browser

enum class BackNavigationAction {
    IGNORE_BOUNCE,
    GO_BACK,
    STOP_AND_GO_BACK,
    ESCAPE_TO_HOME
}

/**
 * Prevents back-button spam loops on slow-loading or history-trapping sites.
 * - Ignores accidental rapid double-bounce (< 200ms) on the same URL.
 * - Escalates 2nd press on a stuck URL to stop() + goBack().
 * - Escalates 3rd press on the same stuck URL within 1.6s to escape cleanly to Home.
 */
class BackNavigationTracker(
    private val bounceWindowMs: Long = 200L,
    private val stuckWindowMs: Long = 1600L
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

    fun onBackRequested(nowMs: Long, currentUrl: String, canGoBack: Boolean): BackNavigationAction {
        if (!canGoBack) {
            reset()
            return BackNavigationAction.ESCAPE_TO_HOME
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
                BackNavigationAction.ESCAPE_TO_HOME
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
