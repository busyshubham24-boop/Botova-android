package com.botova.browser

import android.content.Context
import android.graphics.Typeface
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Shared dialogs for Search Engine selection and Custom Search Provider CRUD
 * with live HTTPS validation and test-query URL preview.
 */
object SearchEngineDialogs {

    fun showProviderPicker(
        context: Context,
        app: BotovaApp,
        onChanged: () -> Unit
    ) {
        val providers = app.prefs.enabledSearchProviders()
        val activeId = app.prefs.activeSearchProvider.id
        val accent = app.prefs.accent.hex
        val soft = app.prefs.accent.softHex

        val outer = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                UiKit.dp(context, 360)
            )
        }
        val group = UiKit.groupCard(context)
        var modal: android.app.Dialog? = null

        providers.forEachIndexed { idx, provider ->
            if (idx > 0) group.addView(UiKit.divider(context, 12))
            val selected = provider.id == activeId
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(
                    UiKit.dp(context, 14),
                    UiKit.dp(context, 10),
                    UiKit.dp(context, 14),
                    UiKit.dp(context, 10)
                )
                setOnClickListener {
                    AnimKit.animateTap(this) {
                        app.prefs.activeSearchProviderId = provider.id
                        onChanged()
                        modal?.dismiss()
                        SlideNotice.show(context, "Search engine: ${provider.displayName}", "search")
                    }
                }
            }

            val textCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = UiKit.dp(context, 8)
                }
            }

            val titleRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            titleRow.addView(
                UiKit.label(
                    context,
                    provider.displayName,
                    13.5f,
                    if (selected) accent else UiKit.TEXT_PRIMARY,
                    bold = selected
                )
            )
            if (provider.isCustom) {
                titleRow.addView(capabilityTag(context, "Custom", accent, soft))
            }
            titleRow.addView(capabilityTag(context, "SafeSearch: Off", UiKit.TEXT_MUTED, UiKit.BG_CARD))
            if (provider.supportsSuggestions) {
                titleRow.addView(capabilityTag(context, "Suggestions", UiKit.TEXT_SECONDARY, UiKit.BG_CARD))
            }
            textCol.addView(titleRow)
            textCol.addView(
                UiKit.label(context, provider.description, 11.5f, UiKit.TEXT_SECONDARY).apply {
                    setPadding(0, UiKit.dp(context, 2), 0, 0)
                }
            )
            row.addView(textCol)

            if (selected) {
                row.addView(ImageView(context).apply {
                    setImageDrawable(UiKit.iconDrawable("check", accent))
                    layoutParams = LinearLayout.LayoutParams(UiKit.dp(context, 16), UiKit.dp(context, 16))
                })
            }
            group.addView(row)
        }
        scroll.addView(group)
        outer.addView(scroll)

        outer.addView(UiKit.spacer(context, 10))
        outer.addView(
            UiKit.pillButton(context, "+ Add custom search engine", soft, accent, accent) {
                modal?.dismiss()
                showCustomProviderEditor(context, app, existing = null) {
                    onChanged()
                }
            }
        )

        modal = UiKit.showModalDialog(
            context = context,
            title = "Search engine",
            content = outer,
            positiveText = "Close",
            accentColor = accent
        )
    }

    fun showCustomProviderEditor(
        context: Context,
        app: BotovaApp,
        existing: SearchProvider? = null,
        onSaved: (SearchProvider) -> Unit
    ) {
        val accent = app.prefs.accent.hex
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        box.addView(
            UiKit.label(
                context,
                "Use an HTTPS URL with {searchTerms} or %s where the query belongs.",
                12f,
                UiKit.TEXT_SECONDARY
            )
        )
        box.addView(UiKit.spacer(context, 10))

        val nameEt = UiKit.styledEditText(
            context,
            "Engine name (e.g. Wikipedia)",
            existing?.displayName ?: ""
        )
        val templateEt = UiKit.styledEditText(
            context,
            "https://en.wikipedia.org/w/index.php?search={searchTerms}",
            existing?.queryTemplate ?: ""
        )
        val testQueryEt = UiKit.styledEditText(
            context,
            "Test query",
            SearchProviderRegistry.PREVIEW_TEST_QUERY
        )

        val previewCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.roundedBg(context, UiKit.BG_CARD, 12, UiKit.BORDER_LIGHT)
            setPadding(
                UiKit.dp(context, 12),
                UiKit.dp(context, 10),
                UiKit.dp(context, 12),
                UiKit.dp(context, 10)
            )
        }
        val statusTv = UiKit.label(context, "Enter an HTTPS template to preview", 11.5f, UiKit.TEXT_SECONDARY, bold = true)
        val previewUrlTv = TextView(context).apply {
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setTextColor(UiKit.TEXT_PRIMARY)
            setPadding(0, UiKit.dp(context, 4), 0, 0)
        }
        previewCard.addView(statusTv)
        previewCard.addView(previewUrlTv)

        fun updatePreview() {
            val rawTemplate = templateEt.text.toString()
            val query = testQueryEt.text.toString().ifBlank { SearchProviderRegistry.PREVIEW_TEST_QUERY }
            when (val res = SearchProviderRegistry.validateCustomTemplate(rawTemplate, query)) {
                is SearchTemplateValidation.Valid -> {
                    statusTv.text = "Valid HTTPS template — preview URL:"
                    statusTv.setTextColor(UiKit.COLOR_SUCCESS)
                    previewUrlTv.text = res.previewUrl
                    previewUrlTv.visibility = View.VISIBLE
                }
                is SearchTemplateValidation.Invalid -> {
                    statusTv.text = res.reason
                    statusTv.setTextColor(UiKit.COLOR_DANGER)
                    previewUrlTv.text = ""
                    previewUrlTv.visibility = View.GONE
                }
            }
        }

        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = updatePreview()
        }
        templateEt.addTextChangedListener(watcher)
        testQueryEt.addTextChangedListener(watcher)
        updatePreview()

        box.addView(UiKit.label(context, "Name", 11.5f, UiKit.TEXT_SECONDARY, bold = true))
        box.addView(UiKit.spacer(context, 4))
        box.addView(nameEt)
        box.addView(UiKit.spacer(context, 8))
        box.addView(UiKit.label(context, "Search URL template (HTTPS only)", 11.5f, UiKit.TEXT_SECONDARY, bold = true))
        box.addView(UiKit.spacer(context, 4))
        box.addView(templateEt)
        box.addView(UiKit.spacer(context, 8))
        box.addView(UiKit.label(context, "Test query preview", 11.5f, UiKit.TEXT_SECONDARY, bold = true))
        box.addView(UiKit.spacer(context, 4))
        box.addView(testQueryEt)
        box.addView(UiKit.spacer(context, 10))
        box.addView(previewCard)

        UiKit.showModalDialog(
            context = context,
            title = if (existing == null) "Add custom search engine" else "Edit custom search engine",
            content = box,
            positiveText = "Save & use",
            negativeText = "Cancel",
            accentColor = accent,
            onPositive = {
                val name = nameEt.text.toString().trim()
                val tpl = templateEt.text.toString().trim()
                if (name.isEmpty()) {
                    SlideNotice.show(context, "Enter an engine name", "close", UiKit.COLOR_WARN)
                    return@showModalDialog
                }
                when (val validation = SearchProviderRegistry.validateCustomTemplate(tpl)) {
                    is SearchTemplateValidation.Invalid -> {
                        SlideNotice.show(context, validation.reason, "close", UiKit.COLOR_DANGER)
                    }
                    is SearchTemplateValidation.Valid -> {
                        val created = SearchProviderRegistry.newCustomProvider(
                            name = name,
                            template = validation.normalizedTemplate,
                            existingId = existing?.id
                        )
                        if (created != null) {
                            app.prefs.saveCustomSearchProvider(created, makeActive = true)
                            onSaved(created)
                            SlideNotice.show(context, "Saved search engine: ${created.displayName}", "check")
                        }
                    }
                }
            }
        )
    }

    private fun capabilityTag(context: Context, text: String, fg: Int, bg: Int): TextView {
        return UiKit.label(context, text, 10f, fg, bold = true).apply {
            background = UiKit.roundedBg(context, bg, 6, UiKit.BORDER_LIGHT)
            setPadding(UiKit.dp(context, 6), UiKit.dp(context, 2), UiKit.dp(context, 6), UiKit.dp(context, 2))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = UiKit.dp(context, 6)
            }
        }
    }
}
