package com.botova.browser

import android.app.Dialog
import android.content.Context
import android.view.Gravity
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView

/**
 * Dedicated UI dialogs for on-site cookie controls (launched from the Shield quick menu)
 * and granular browsing-data clearing (launched from Control Center -> Privacy).
 */
object CookieDialogs {

    fun showSiteCookiesDialog(
        context: Context,
        app: BotovaApp,
        tab: TabItem,
        host: String,
        onCompatToggled: (Boolean) -> Unit,
        onOpenCookieManager: () -> Unit
    ) {
        val accent = app.prefs.accent.hex
        val cleanHost = CookieStorageHelper.normalizeHost(host)
        if (cleanHost.isEmpty()) return

        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        var modalRef: Dialog? = null

        // Status card: active cookie policy + session mode
        val statusCard = UiKit.groupCard(context)
        val policy = app.prefs.cookiePolicy
        val isCompat = app.prefs.isCookieCompatHost(cleanHost)

        val statusBody = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(context, 13), UiKit.dp(context, 11), UiKit.dp(context, 13), UiKit.dp(context, 11))
        }
        statusBody.addView(
            UiKit.label(
                context,
                if (tab.isPrivate) "Private tab · $cleanHost" else cleanHost,
                13.5f,
                UiKit.TEXT_PRIMARY,
                bold = true
            )
        )
        statusBody.addView(UiKit.spacer(context, 4))
        statusBody.addView(
            UiKit.label(
                context,
                "Active policy: ${policy.title}" + if (isCompat) " · Cross-site login compatibility ON" else "",
                11.5f,
                if (isCompat) accent else UiKit.TEXT_SECONDARY
            )
        )
        if (tab.isPrivate) {
            statusBody.addView(UiKit.spacer(context, 4))
            statusBody.addView(
                UiKit.label(
                    context,
                    "Private tab cookies are isolated from normal tabs and discarded when all private tabs close.",
                    11f,
                    UiKit.TEXT_MUTED
                )
            )
        }
        statusCard.addView(statusBody)
        box.addView(statusCard)
        box.addView(UiKit.spacer(context, 10))

        // Per-site cross-site login compatibility toggle
        val compatCard = UiKit.groupCard(context)
        compatCard.addView(
            UiKit.toggleRow(
                context = context,
                title = "Cross-site login compatibility",
                subtitle = "Relaxes tracking protection on $cleanHost if SSO, OAuth, or payment widgets fail to sign in.",
                checked = isCompat,
                accentColor = accent,
                grouped = true,
                alwaysShowSubtitle = true
            ) { enabled ->
                app.prefs.setCookieCompatHost(cleanHost, enabled)
                onCompatToggled(enabled)
                SlideNotice.show(
                    context,
                    if (enabled) "Login compatibility enabled for $cleanHost" else "Standard protection restored for $cleanHost",
                    "lock"
                )
            }
        )
        box.addView(compatCard)
        box.addView(UiKit.spacer(context, 10))

        // Per-site cookie & storage clear actions
        val actionsCard = UiKit.groupCard(context)

        fun addActionRow(title: String, subtitle: String, danger: Boolean = false, onClick: () -> Unit) {
            if (actionsCard.childCount > 0) actionsCard.addView(UiKit.divider(context, 13))
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(UiKit.dp(context, 13), UiKit.dp(context, 11), UiKit.dp(context, 13), UiKit.dp(context, 11))
                setOnClickListener { AnimKit.animateTap(this) { onClick() } }
            }
            row.addView(
                UiKit.label(
                    context,
                    title,
                    13.5f,
                    if (danger) UiKit.COLOR_DANGER else UiKit.TEXT_PRIMARY,
                    bold = true
                )
            )
            row.addView(UiKit.label(context, subtitle, 11.5f, UiKit.TEXT_SECONDARY))
            actionsCard.addView(row)
        }

        addActionRow(
            title = "Clear cookies for $cleanHost",
            subtitle = "Signs you out of $cleanHost while keeping cached assets."
        ) {
            val confirmMsg = UiKit.label(
                context,
                "Delete cookies and active sign-in sessions for $cleanHost? You will need to sign in again on this site.",
                13f,
                UiKit.TEXT_SECONDARY
            )
            UiKit.showModalDialog(
                context = context,
                title = "Clear cookies for $cleanHost?",
                content = confirmMsg,
                positiveText = "Clear cookies",
                negativeText = "Cancel",
                accentColor = UiKit.COLOR_WARN,
                onPositive = {
                    CookieStorageHelper.clearHostCookies(app.geckoRuntime, cleanHost) { ok ->
                        modalRef?.dismiss()
                        if (ok) {
                            tab.session?.reload()
                            SlideNotice.show(context, "Cleared cookies for $cleanHost", "check")
                        } else {
                            SlideNotice.show(context, "Could not clear cookies for $cleanHost", "close", UiKit.COLOR_DANGER)
                        }
                    }
                }
            )
        }

        addActionRow(
            title = "Clear all site data for $cleanHost",
            subtitle = "Clears cookies, local storage, IndexedDB, and site cache for $cleanHost.",
            danger = true
        ) {
            val confirmMsg = UiKit.label(
                context,
                "Clear all cookies, storage, and cached data for $cleanHost? You will be signed out of this site.",
                13f,
                UiKit.TEXT_SECONDARY
            )
            UiKit.showModalDialog(
                context = context,
                title = "Clear site data?",
                content = confirmMsg,
                positiveText = "Clear data",
                negativeText = "Cancel",
                accentColor = UiKit.COLOR_DANGER,
                onPositive = {
                    CookieStorageHelper.clearHostSiteData(app.geckoRuntime, cleanHost) { ok ->
                        modalRef?.dismiss()
                        if (ok) {
                            tab.session?.reload()
                            SlideNotice.show(context, "Cleared site data for $cleanHost", "check")
                        } else {
                            SlideNotice.show(context, "Could not clear site data", "close", UiKit.COLOR_DANGER)
                        }
                    }
                }
            )
        }

        addActionRow(
            title = "Open Cookie & Site Data Manager",
            subtitle = "Change global cookie policy, manage site exceptions, or clear browsing data."
        ) {
            modalRef?.dismiss()
            onOpenCookieManager()
        }

        box.addView(actionsCard)

        val scroll = ScrollView(context).apply { addView(box) }
        modalRef = UiKit.showModalDialog(
            context = context,
            title = "Cookies & site data",
            content = scroll,
            positiveText = "Done",
            accentColor = accent
        )
    }

    fun showClearBrowsingDataDialog(
        context: Context,
        app: BotovaApp,
        onCleared: () -> Unit = {}
    ) {
        val accent = app.prefs.accent.hex
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        box.addView(
            UiKit.label(
                context,
                "Choose what to clear. Saved passwords and bookmarks are not affected.",
                12.5f,
                UiKit.TEXT_SECONDARY
            )
        )
        box.addView(UiKit.spacer(context, 10))

        fun makeOption(label: String, defaultChecked: Boolean): CheckBox {
            return CheckBox(context).apply {
                text = label
                isChecked = defaultChecked
                setTextColor(UiKit.TEXT_PRIMARY)
                setPadding(UiKit.dp(context, 6), UiKit.dp(context, 8), UiKit.dp(context, 6), UiKit.dp(context, 8))
            }
        }

        val cbCookies = makeOption("Cookies & active sign-in sessions", true)
        val cbStorage = makeOption("Site storage (localStorage, IndexedDB)", true)
        val cbCache = makeOption("Cached images & files", true)
        val cbHistory = makeOption("Browsing history", false)
        val cbPerms = makeOption("Saved site permissions", false)

        val group = UiKit.groupCard(context).apply {
            setPadding(UiKit.dp(context, 8), UiKit.dp(context, 4), UiKit.dp(context, 8), UiKit.dp(context, 4))
            addView(cbCookies)
            addView(cbStorage)
            addView(cbCache)
            addView(cbHistory)
            addView(cbPerms)
        }
        box.addView(group)

        UiKit.showModalDialog(
            context = context,
            title = "Clear browsing data",
            content = box,
            positiveText = "Clear selected",
            negativeText = "Cancel",
            accentColor = UiKit.COLOR_DANGER,
            onPositive = {
                val anySelected = cbCookies.isChecked || cbStorage.isChecked || cbCache.isChecked ||
                    cbHistory.isChecked || cbPerms.isChecked
                if (!anySelected) {
                    SlideNotice.show(context, "Select at least one category", "info")
                    return@showModalDialog
                }
                if (cbHistory.isChecked) app.prefs.clearHistory()
                if (cbPerms.isChecked) app.prefs.sitePermissions.clearAll()
                CookieStorageHelper.clearSelectedGlobalData(
                    runtime = app.geckoRuntime,
                    clearCookiesAndAuth = cbCookies.isChecked,
                    clearDomStorage = cbStorage.isChecked,
                    clearCaches = cbCache.isChecked
                ) { ok ->
                    if (ok) {
                        SlideNotice.show(context, "Selected browsing data cleared", "check")
                        onCleared()
                    } else {
                        SlideNotice.show(context, "Could not clear some site data", "close", UiKit.COLOR_DANGER)
                    }
                }
            }
        )
    }
}
