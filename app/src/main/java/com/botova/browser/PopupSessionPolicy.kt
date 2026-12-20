package com.botova.browser

/**
 * Pure lifecycle rules for GeckoView popup/new-window sessions returned from
 * NavigationDelegate.onNewSession().
 *
 * GeckoView opens the returned GeckoSession itself so window.opener stays wired
 * and asserts that the instance is still unopened. Botova must never open or
 * replace a session while it is awaiting GeckoView's own open().
 */
object PopupSessionPolicy {

    fun shouldDenyNewSession(isFinishing: Boolean, isDestroyed: Boolean): Boolean =
        isFinishing || isDestroyed

    fun shouldOpenSessionInApp(isOpen: Boolean, awaitingGeckoOpen: Boolean): Boolean =
        !isOpen && !awaitingGeckoOpen

    fun shouldReplaceClosedSession(
        hasSession: Boolean,
        isOpen: Boolean,
        awaitingGeckoOpen: Boolean
    ): Boolean = hasSession && !isOpen && !awaitingGeckoOpen

    fun shouldClearAwaitingFlag(awaitingGeckoOpen: Boolean, sessionIsOpen: Boolean): Boolean =
        awaitingGeckoOpen && sessionIsOpen
}
