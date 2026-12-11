package com.botova.browser

/**
 * Snapshot of a recently closed non-private tab eligible for Undo-Close.
 * Private tabs and blank/home tabs are never captured.
 */
data class ClosedTabSnapshot(
    val url: String,
    val title: String
)

object TabUndoPolicy {

    fun captureIfEligible(
        url: String?,
        title: String?,
        isPrivate: Boolean,
        isHomePage: Boolean
    ): ClosedTabSnapshot? {
        if (isPrivate || isHomePage) return null
        val cleanUrl = url?.trim().orEmpty()
        if (cleanUrl.isBlank() || cleanUrl.equals("about:blank", ignoreCase = true)) return null
        val cleanTitle = title?.trim()?.takeIf { it.isNotBlank() } ?: cleanUrl
        return ClosedTabSnapshot(url = cleanUrl, title = cleanTitle)
    }
}
