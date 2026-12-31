package com.botova.browser

import android.content.Context
import android.os.Handler
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import java.util.Locale

/**
 * Settings UI for Firefox WebExtensions: AMO discovery (Android add-ons),
 * one-tap install/update, .xpi sideloading, compatibility badges, update
 * checks, and management of installed extensions.
 */
class ExtensionSettingsUi(
    private val context: Context,
    private val app: BotovaApp,
    private val uiHandler: Handler,
    private val onPickXpiFile: () -> Unit,
    private val onOpenExtensionOptions: (String) -> Unit
) {
    private val installingExtIds = mutableSetOf<String>()
    private var amoSearchQuery: String = ""
    private var amoSearchResults: List<AmoAddon> = emptyList()
    private var amoSearchInFlight: Boolean = false
    private var amoSearchAttempted: Boolean = false
    private var extensionUpdateSummary: String = ""

    private fun addCompatBadge(row: LinearLayout, badge: Pair<String, Boolean>, accent: Int) {
        val (label, good) = badge
        row.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
        row.addView(UiKit.label(
            context,
            label,
            9.5f,
            if (good) UiKit.COLOR_SUCCESS else UiKit.COLOR_WARN,
            bold = true
        ).apply {
            background = UiKit.roundedBg(context, UiKit.BG_SURFACE, 6, if (good) accent else UiKit.COLOR_WARN, 1)
            setPadding(UiKit.dp(context, 6), UiKit.dp(context, 1), UiKit.dp(context, 6), UiKit.dp(context, 1))
        })
    }

    private fun findMatchingAmo(addon: AmoAddon, installedList: List<WebExtension>): WebExtension? {
        installedList.firstOrNull { ext ->
            ext.id.equals(addon.guid, ignoreCase = true) ||
                (addon.slug.isNotBlank() && ext.id.contains(addon.slug, ignoreCase = true))
        }?.let { return it }
        if (addon.name.isNotBlank()) {
            installedList.firstOrNull { ext -> ext.metaData.name?.equals(addon.name, ignoreCase = true) == true }?.let { return it }
        }
        return app.installedExtensionsCache[addon.guid.lowercase()]
    }

    private fun startInstall(
        key: String,
        name: String,
        accent: Int,
        soft: Int,
        reloadExtensions: () -> Unit,
        btn: TextView,
        starter: ((WebExtension?, Throwable?) -> Unit) -> Unit
    ) {
        if (installingExtIds.contains(key)) return
        installingExtIds.add(key)
        btn.isEnabled = false
        btn.text = "Installing..."
        AnimKit.animateSelectionPop(btn)
        SlideNotice.show(context, "Installing $name...", "extensions")
        starter { ext, err ->
            uiHandler.post {
                installingExtIds.remove(key)
                if (ext != null) {
                    SlideNotice.show(context, "$name installed", "check")
                    app.extensionManager.notifyChanged()
                } else {
                    SlideNotice.show(context, "Install failed: ${err?.message ?: "network error"}", "close", UiKit.COLOR_DANGER)
                }
                reloadExtensions()
            }
        }
    }

    private fun buildAmoCard(
        addon: AmoAddon,
        installed: WebExtension?,
        accent: Int,
        soft: Int,
        reloadExtensions: () -> Unit
    ): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiKit.sdp(context, 12), UiKit.sdp(context, 10), UiKit.sdp(context, 12), UiKit.sdp(context, 10))
        }
        val info = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = UiKit.dp(context, 8)
            }
        }
        val titleRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(UiKit.label(context, addon.name, 13f, UiKit.TEXT_PRIMARY, bold = true))
        addCompatBadge(titleRow, app.extensionManager.compatibilityBadge(addon), accent)
        info.addView(titleRow)
        val meta = buildString {
            if (addon.version.isNotBlank()) append("v${addon.version}")
            if (addon.dailyUsers > 0) {
                if (isNotEmpty()) append(" · ")
                append(if (addon.dailyUsers >= 1_000_000) "${addon.dailyUsers / 1_000_000}M users" else "${addon.dailyUsers / 1000}K users")
            }
            if (addon.reviewCount > 0 && addon.averageRating > 0.0) {
                if (isNotEmpty()) append(" · ")
                append("★ %.1f".format(Locale.US, addon.averageRating))
            }
        }
        if (meta.isNotBlank()) {
            info.addView(UiKit.label(context, meta, 10.5f, UiKit.TEXT_MUTED))
        }
        if (UiKit.showDescriptions && addon.summary.isNotBlank()) {
            info.addView(UiKit.label(context, addon.summary, 11.5f, UiKit.TEXT_SECONDARY).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            })
        }
        card.addView(info)

        val installedVersion = installed?.metaData?.version.orEmpty()
        val canUpdate = installed != null && addon.version.isNotBlank() &&
            AmoApi.isNewerVersion(addon.version, installedVersion)
        if (installed != null && !canUpdate) {
            card.addView(UiKit.label(
                context,
                if (installed.metaData.enabled) "Active" else "Off",
                10f,
                if (installed.metaData.enabled) UiKit.COLOR_SUCCESS else UiKit.TEXT_MUTED,
                bold = true
            ).apply {
                background = UiKit.roundedBg(context, UiKit.BG_SURFACE, 6, UiKit.BORDER_LIGHT)
                setPadding(UiKit.dp(context, 6), UiKit.dp(context, 2), UiKit.dp(context, 6), UiKit.dp(context, 2))
            })
        } else {
            val key = addon.guid.lowercase()
            val isInstalling = installingExtIds.contains(key)
            val btn = UiKit.pillButton(
                context,
                when {
                    isInstalling -> "Installing..."
                    canUpdate -> "Update"
                    else -> "Install"
                },
                soft,
                accent
            ) {}
            btn.isEnabled = !isInstalling
            btn.setOnClickListener {
                startInstall(key, addon.name, accent, soft, reloadExtensions, btn) { done ->
                    app.extensionManager.installFromAmo(addon, done)
                }
            }
            card.addView(btn)
        }
        return card
    }

    private fun renderInstalledRow(
        ext: WebExtension,
        accent: Int,
        soft: Int,
        reloadExtensions: () -> Unit
    ): LinearLayout {
        val enabled = ext.metaData.enabled
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.sdp(context, 12), UiKit.sdp(context, 10), UiKit.sdp(context, 12), UiKit.sdp(context, 10))
        }
        val titleRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(UiKit.label(context, ext.metaData.name?.takeIf { it.isNotBlank() } ?: ext.id, 13f, UiKit.TEXT_PRIMARY, bold = true))
        addCompatBadge(titleRow, app.extensionManager.compatibilityBadge(ext), accent)
        if (ext.isBuiltIn) {
            titleRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
            titleRow.addView(UiKit.label(context, "Built-in", 9.5f, accent, bold = true))
        }
        card.addView(titleRow)
        val sub = buildString {
            append(ext.id)
            ext.metaData.version?.takeIf { it.isNotBlank() }?.let { append(" · v$it") }
            if (!enabled) append(" · Disabled")
        }
        card.addView(UiKit.label(context, sub, 10.5f, UiKit.TEXT_MUTED).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
        })
        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, UiKit.dp(context, 7), 0, 0)
        }
        val optionsUrl = ext.metaData.optionsPageUrl
        if (!optionsUrl.isNullOrBlank()) {
            actions.addView(UiKit.pillButton(context, "Options", soft, accent) {
                onOpenExtensionOptions(optionsUrl)
            })
            actions.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
        }
        if (!ext.isBuiltIn) {
            actions.addView(UiKit.pillButton(
                context,
                if (enabled) "Disable" else "Enable",
                if (enabled) UiKit.DANGER_SOFT else soft,
                if (enabled) UiKit.COLOR_DANGER else accent
            ) {
                val ctrl = app.geckoRuntime.webExtensionController
                val res = if (enabled) {
                    ctrl.disable(ext, WebExtensionController.EnableSource.USER)
                } else {
                    ctrl.enable(ext, WebExtensionController.EnableSource.USER)
                }
                res.accept(
                    { updated ->
                        if (updated != null) app.installedExtensionsCache[updated.id.lowercase()] = updated
                        uiHandler.post {
                            app.extensionManager.notifyChanged()
                            reloadExtensions()
                        }
                    },
                    { uiHandler.post { reloadExtensions() } }
                )
            })
            actions.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
            actions.addView(UiKit.pillButton(context, "Remove", UiKit.BG_CARD, UiKit.COLOR_DANGER, UiKit.BORDER_LIGHT) {
                val name = ext.metaData.name ?: ext.id
                UiKit.showModalDialog(
                    context = context,
                    title = "Remove $name?",
                    content = UiKit.label(context, "This uninstalls the extension and deletes its local data.", 13f, UiKit.TEXT_SECONDARY),
                    positiveText = "Remove",
                    negativeText = "Cancel",
                    accentColor = UiKit.COLOR_DANGER,
                    onPositive = {
                        app.extensionManager.uninstall(ext) { ok, err ->
                            uiHandler.post {
                                if (ok) {
                                    SlideNotice.show(context, "$name removed", "trash")
                                } else {
                                    SlideNotice.show(context, "Remove failed: ${err?.message ?: "error"}", "close", UiKit.COLOR_DANGER)
                                }
                                reloadExtensions()
                            }
                        }
                    }
                )
            })
        }
        card.addView(actions)
        return card
    }

    fun render(
        container: LinearLayout,
        installedList: List<WebExtension>,
        accent: Int,
        reloadExtensions: () -> Unit
    ) {
        container.removeAllViews()
        val soft = app.prefs.accent.softHex

        // Background update checks (once per day) + manual check.
        val updateRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(UiKit.sdp(context, 12), UiKit.sdp(context, 9), UiKit.sdp(context, 12), UiKit.sdp(context, 9))
            background = UiKit.roundedBg(context, UiKit.BG_CARD, 12, UiKit.BORDER_LIGHT)
        }
        val updateCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        updateCol.addView(UiKit.label(context, "Extension updates", 12.5f, UiKit.TEXT_PRIMARY, bold = true))
        updateCol.addView(UiKit.label(
            context,
            extensionUpdateSummary.ifBlank { "Checks addons.mozilla.org automatically once a day" },
            10.5f,
            UiKit.TEXT_MUTED
        ))
        updateRow.addView(updateCol)
        updateRow.addView(UiKit.pillButton(context, "Check now", soft, accent) {
            extensionUpdateSummary = "Checking addons.mozilla.org..."
            reloadExtensions()
            app.extensionManager.checkForUpdates(force = true) { status ->
                uiHandler.post {
                    extensionUpdateSummary = status.summary
                    reloadExtensions()
                }
            }
        })
        container.addView(updateRow)
        container.addView(UiKit.spacer(context, 8))

        // AMO discovery search (Android-compatible add-ons only).
        val searchRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val searchEt = UiKit.styledEditText(context, "Search addons.mozilla.org (Android add-ons)", amoSearchQuery).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            isSingleLine = true
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
        }
        searchRow.addView(searchEt)
        searchRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
        val searchBtn = UiKit.pillButton(context, if (amoSearchInFlight) "Searching..." else "Search", accent, UiKit.ON_ACCENT) {}
        searchBtn.isEnabled = !amoSearchInFlight
        fun submitAmoSearch() {
            AnimKit.animateSelectionPop(searchBtn)
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
            imm?.hideSoftInputFromWindow(searchEt.windowToken, 0)
            val q = searchEt.text.toString().trim()
            amoSearchQuery = q
            amoSearchInFlight = true
            amoSearchAttempted = true
            amoSearchResults = emptyList()
            reloadExtensions()
            app.extensionManager.searchAmo(q) { results ->
                uiHandler.post {
                    amoSearchInFlight = false
                    amoSearchResults = results ?: emptyList()
                    if (results == null) {
                        SlideNotice.show(context, "AMO search failed — check your connection", "close", UiKit.COLOR_WARN)
                    }
                    reloadExtensions()
                }
            }
        }
        searchBtn.setOnClickListener { submitAmoSearch() }
        searchEt.setOnEditorActionListener { _, actionId, event ->
            val enterPressed = event?.keyCode == android.view.KeyEvent.KEYCODE_ENTER &&
                event.action == android.view.KeyEvent.ACTION_DOWN
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH || enterPressed) {
                submitAmoSearch()
                true
            } else {
                false
            }
        }
        searchRow.addView(searchBtn)
        container.addView(searchRow)
        container.addView(UiKit.spacer(context, 6))

        val sideloadRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        sideloadRow.addView(UiKit.pillButton(context, "Sideload .xpi file", soft, accent) {
            onPickXpiFile()
        })
        sideloadRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 8), 1) })
        sideloadRow.addView(UiKit.label(context, "Install a signed or unsigned .xpi from device storage", 10.5f, UiKit.TEXT_MUTED).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        container.addView(sideloadRow)
        container.addView(UiKit.spacer(context, 10))

        if (amoSearchAttempted) {
            container.addView(UiKit.sectionHeader(context, "AMO results"))
            val resGroup = UiKit.groupCard(context)
            when {
                amoSearchInFlight -> resGroup.addView(UiKit.label(context, "Searching addons.mozilla.org...", 12f, UiKit.TEXT_SECONDARY).apply {
                    setPadding(UiKit.dp(context, 12), UiKit.dp(context, 11), UiKit.dp(context, 12), UiKit.dp(context, 11))
                })
                amoSearchResults.isEmpty() -> resGroup.addView(UiKit.label(context, "No Android-compatible add-ons found. Try another name or sideload an .xpi file.", 12f, UiKit.TEXT_SECONDARY).apply {
                    setPadding(UiKit.dp(context, 12), UiKit.dp(context, 11), UiKit.dp(context, 12), UiKit.dp(context, 11))
                })
                else -> amoSearchResults.forEachIndexed { idx, addon ->
                    if (idx > 0) resGroup.addView(UiKit.divider(context, 12))
                    resGroup.addView(buildAmoCard(addon, findMatchingAmo(addon, installedList), accent, soft, reloadExtensions))
                }
            }
            container.addView(resGroup)
            container.addView(UiKit.spacer(context, 10))
        }

        // Installed extensions (AMO, sideloaded, built-in).
        if (installedList.isNotEmpty()) {
            container.addView(UiKit.sectionHeader(context, "Installed extensions (${installedList.size})"))
            val installedGroup = UiKit.groupCard(context)
            installedList.sortedBy { (it.metaData.name ?: it.id).lowercase() }.forEachIndexed { idx, ext ->
                if (idx > 0) installedGroup.addView(UiKit.divider(context, 12))
                installedGroup.addView(renderInstalledRow(ext, accent, soft, reloadExtensions))
            }
            container.addView(installedGroup)
            container.addView(UiKit.spacer(context, 10))
        }

        container.addView(UiKit.sectionHeader(context, "Popular add-ons"))
        val group = UiKit.groupCard(context)
        CATALOG.forEachIndexed { idx, item ->
            if (idx > 0) group.addView(UiKit.divider(context, 12))
            val installed = installedList.firstOrNull { ext ->
                ext.id.equals(item.id, ignoreCase = true) ||
                    ext.metaData.name?.contains(item.matchKeyword, ignoreCase = true) == true
            } ?: app.installedExtensionsCache[item.id.lowercase()]
            val enabled = installed?.metaData?.enabled == true

            val card = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(UiKit.sdp(context, 12), UiKit.sdp(context, 10), UiKit.sdp(context, 12), UiKit.sdp(context, 10))
            }
            val info = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = UiKit.dp(context, 8)
                }
            }
            val titleRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            titleRow.addView(UiKit.label(context, item.name, 13f, UiKit.TEXT_PRIMARY, bold = true))
            val badgeExt = installed ?: app.installedExtensionsCache[item.id.lowercase()]
            if (badgeExt != null) {
                addCompatBadge(titleRow, app.extensionManager.compatibilityBadge(badgeExt), accent)
            }
            if (installed != null) {
                titleRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 6), 1) })
                titleRow.addView(UiKit.label(
                    context,
                    if (enabled) "Active" else "Off",
                    10f,
                    if (enabled) UiKit.COLOR_SUCCESS else UiKit.TEXT_MUTED,
                    bold = true
                ).apply {
                    background = UiKit.roundedBg(context, UiKit.BG_SURFACE, 6, UiKit.BORDER_LIGHT)
                    setPadding(UiKit.dp(context, 6), UiKit.dp(context, 1), UiKit.dp(context, 6), UiKit.dp(context, 1))
                })
            }
            info.addView(titleRow)
            if (UiKit.showDescriptions) {
                info.addView(UiKit.label(context, item.desc, 11.5f, UiKit.TEXT_SECONDARY))
            }
            card.addView(info)

            if (installed == null) {
                val keyId = item.id.lowercase()
                val isInstalling = installingExtIds.contains(keyId)
                val btn = UiKit.pillButton(context, if (isInstalling) "Installing..." else "Install", soft, accent) {}
                btn.isEnabled = !isInstalling
                btn.setOnClickListener {
                    startInstall(keyId, item.name, accent, soft, reloadExtensions, btn) { done ->
                        app.extensionManager.installFromUrl(item.xpiUrl, done)
                    }
                }
                card.addView(btn)
            } else {
                card.addView(UiKit.pillButton(
                    context,
                    if (enabled) "Disable" else "Enable",
                    if (enabled) UiKit.DANGER_SOFT else soft,
                    if (enabled) UiKit.COLOR_DANGER else accent
                ) {
                    val ctrl = app.geckoRuntime.webExtensionController
                    val res = if (enabled) {
                        ctrl.disable(installed, WebExtensionController.EnableSource.USER)
                    } else {
                        ctrl.enable(installed, WebExtensionController.EnableSource.USER)
                    }
                    res.accept(
                        { updated ->
                            if (updated != null) {
                                app.installedExtensionsCache[item.id.lowercase()] = updated
                                app.installedExtensionsCache[updated.id.lowercase()] = updated
                            }
                            uiHandler.post {
                                SlideNotice.show(context, "${item.name} ${if (enabled) "disabled" else "enabled"}", "extensions")
                                reloadExtensions()
                            }
                        },
                        { uiHandler.post { reloadExtensions() } }
                    )
                })
            }
            group.addView(card)
        }
        container.addView(group)
        container.addView(UiKit.spacer(context, 8))

        val xpiInput = UiKit.styledEditText(context, "Custom .xpi URL (https://...)")
        container.addView(xpiInput)
        container.addView(UiKit.spacer(context, 6))
        val installUrlBtn = UiKit.pillButton(context, "Install from URL", soft, accent) {}
        installUrlBtn.setOnClickListener {
            val u = xpiInput.text.toString().trim()
            if (u.startsWith("https://")) {
                startInstall("url:" + u.hashCode(), "extension", accent, soft, reloadExtensions, installUrlBtn) { done ->
                    app.extensionManager.installFromUrl(u, done)
                }
            } else {
                SlideNotice.show(context, "Enter a valid https:// .xpi URL", "close", UiKit.COLOR_WARN)
            }
        }
        container.addView(installUrlBtn)
    }

    data class CatalogItem(
        val id: String,
        val name: String,
        val matchKeyword: String,
        val desc: String,
        val xpiUrl: String
    )

    companion object {
        val CATALOG = listOf(
            CatalogItem(
                id = "uBlock0@raymondhill.net",
                name = "uBlock Origin",
                matchKeyword = "ublock",
                desc = "Advanced ad and cosmetic blocker",
                xpiUrl = "https://addons.mozilla.org/firefox/downloads/latest/ublock-origin/latest.xpi"
            ),
            CatalogItem(
                id = "addon@darkreader.org",
                name = "Dark Reader",
                matchKeyword = "dark reader",
                desc = "Custom dark themes for any site",
                xpiUrl = "https://addons.mozilla.org/firefox/downloads/latest/darkreader/latest.xpi"
            ),
            CatalogItem(
                id = "jid1-MnnxcxisBPnSXQ@jetpack",
                name = "Privacy Badger",
                matchKeyword = "privacy badger",
                desc = "Automatically learns to block trackers",
                xpiUrl = "https://addons.mozilla.org/firefox/downloads/latest/privacy-badger17/latest.xpi"
            ),
            CatalogItem(
                id = "sponsorBlocker@ajay.app",
                name = "SponsorBlock",
                matchKeyword = "sponsorblock",
                desc = "Skips sponsored parts in YouTube videos",
                xpiUrl = "https://addons.mozilla.org/firefox/downloads/latest/sponsorblock/latest.xpi"
            ),
            CatalogItem(
                id = "{aecec67f-0d10-4fa7-b7c7-609a2db280cf}",
                name = "Violentmonkey",
                matchKeyword = "violentmonkey",
                desc = "Run custom userscripts on web pages",
                xpiUrl = "https://addons.mozilla.org/firefox/downloads/latest/violentmonkey/latest.xpi"
            )
        )
    }
}
