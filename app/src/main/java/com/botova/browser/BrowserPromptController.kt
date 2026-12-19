package com.botova.browser

import android.app.Activity
import android.app.Dialog
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Pure, unit-testable sanitizer for untrusted strings and policy URLs coming from
 * websites, HTTP auth realms, and FedCM identity providers.
 */
object PromptTextSanitizer {

    private val BIDI_AND_CONTROL = Regex(
        "[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\u007F" +
            "\\u202A-\\u202E\\u2066-\\u2069\\u200E\\u200F\\u061C]"
    )

    fun sanitizeSingleLine(raw: String?, maxLen: Int = 120, fallback: String = ""): String {
        val cleaned = (raw ?: "")
            .replace(BIDI_AND_CONTROL, "")
            .replace(Regex("[\\r\\n\\t]+"), " ")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
            .take(maxLen)
        return cleaned.ifBlank { fallback }
    }

    fun sanitizeMultiline(raw: String?, maxLen: Int = 600, fallback: String = ""): String {
        val cleaned = (raw ?: "")
            .replace(BIDI_AND_CONTROL, "")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .trim()
            .take(maxLen)
        return cleaned.ifBlank { fallback }
    }

    /**
     * Validates an identity-provider policy/terms link: must be strictly HTTPS with a non-blank host
     * and free of control characters or whitespace.
     */
    fun sanitizeHttpsPolicyUrl(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.length > 1024) return null
        if (trimmed.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7F }) return null
        if (!trimmed.startsWith("https://", ignoreCase = true)) return null
        return try {
            val uri = URI(trimmed)
            val host = uri.host
            if (uri.scheme.equals("https", ignoreCase = true) && !host.isNullOrBlank()) {
                trimmed
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun formatOriginBadge(urlOrHost: String?): String {
        val raw = urlOrHost?.trim().orEmpty()
        if (raw.isEmpty()) return "This website"
        return try {
            val uri = if (raw.contains("://")) URI(raw) else URI("https://$raw")
            val host = uri.host
            if (!host.isNullOrBlank()) {
                val portPart = if (uri.port > 0 && uri.port != 80 && uri.port != 443) ":${uri.port}" else ""
                sanitizeSingleLine("$host$portPart", 100, "This website")
            } else {
                sanitizeSingleLine(raw, 100, "This website")
            }
        } catch (_: Exception) {
            sanitizeSingleLine(raw, 100, "This website")
        }
    }
}

/**
 * Modular GeckoSession.PromptDelegate implementation handling:
 * - FedCM (IdentityCredential provider, account, and privacy-policy prompts)
 * - HTTP Basic/Digest authentication prompts (onAuthPrompt)
 * - JavaScript alert / confirm / prompt / beforeunload dialogs
 * - HTML <select> single/menu/multiple choice pickers
 * - File upload prompts (delegated to MainActivity's document picker)
 *
 * Every prompt displays a trusted origin badge, sanitizes untrusted web text,
 * guards against double completion, and dismisses safely on lifecycle destruction.
 */
class BrowserPromptController(
    private val activity: Activity,
    private val tab: TabItem,
    private val accentColorProvider: () -> Int,
    private val onOpenPolicyUrl: (String, Boolean) -> Unit,
    private val onFilePromptRequest: (GeckoSession, GeckoSession.PromptDelegate.FilePrompt) -> GeckoResult<GeckoSession.PromptDelegate.PromptResponse>
) : GeckoSession.PromptDelegate {

    private fun isActivityUnavailable(): Boolean = activity.isFinishing || activity.isDestroyed

    private fun originHeaderView(originText: String): View {
        return UiKit.label(activity, originText, 11.5f, accentColorProvider(), bold = true).apply {
            setPadding(0, 0, 0, UiKit.dp(activity, 6))
        }
    }

    override fun onFilePrompt(
        session: GeckoSession,
        prompt: GeckoSession.PromptDelegate.FilePrompt
    ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
        return onFilePromptRequest(session, prompt)
    }

    // ==================== HTTP AUTHENTICATION ====================

    override fun onAuthPrompt(
        session: GeckoSession,
        prompt: GeckoSession.PromptDelegate.AuthPrompt
    ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
        val res = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
        if (isActivityUnavailable()) {
            res.complete(prompt.dismiss())
            return res
        }
        val opts = prompt.authOptions
        val flags = opts.flags
        val onlyPassword = (flags and GeckoSession.PromptDelegate.AuthPrompt.AuthOptions.Flags.ONLY_PASSWORD) != 0
        val isProxy = (flags and GeckoSession.PromptDelegate.AuthPrompt.AuthOptions.Flags.PROXY) != 0
        val prevFailed = (flags and GeckoSession.PromptDelegate.AuthPrompt.AuthOptions.Flags.PREVIOUS_FAILED) != 0
        val crossOrigin = (flags and GeckoSession.PromptDelegate.AuthPrompt.AuthOptions.Flags.CROSS_ORIGIN_SUB_RESOURCE) != 0

        activity.runOnUiThread {
            if (isActivityUnavailable()) {
                res.complete(prompt.dismiss())
                return@runOnUiThread
            }
            val completed = AtomicBoolean(false)
            fun finishWith(r: GeckoSession.PromptDelegate.PromptResponse) {
                if (completed.compareAndSet(false, true)) res.complete(r)
            }

            val originLabel = PromptTextSanitizer.formatOriginBadge(opts.uri ?: tab.url)
            val realmMsg = PromptTextSanitizer.sanitizeMultiline(prompt.message, 300)
            val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

            val roleText = when {
                isProxy -> "Proxy authentication · $originLabel"
                crossOrigin -> "Third-party resource sign-in · $originLabel"
                else -> "Sign in required · $originLabel"
            }
            box.addView(originHeaderView(roleText))
            if (realmMsg.isNotBlank()) {
                box.addView(UiKit.label(activity, realmMsg, 12.5f, UiKit.TEXT_SECONDARY))
                box.addView(UiKit.spacer(activity, 8))
            }
            if (prevFailed) {
                box.addView(UiKit.label(activity, "Previous credentials were rejected. Check your username and password.", 12f, UiKit.COLOR_WARN))
                box.addView(UiKit.spacer(activity, 8))
            }

            var userInput: EditText? = null
            if (!onlyPassword) {
                val u = EditText(activity).apply {
                    hint = "Username"
                    setText(PromptTextSanitizer.sanitizeSingleLine(opts.username, 120))
                    setTextColor(UiKit.TEXT_PRIMARY)
                    setHintTextColor(UiKit.TEXT_MUTED)
                    background = UiKit.roundedBg(activity, UiKit.BG_CARD, 10, UiKit.BORDER_LIGHT, 1)
                    setPadding(UiKit.dp(activity, 12), UiKit.dp(activity, 10), UiKit.dp(activity, 12), UiKit.dp(activity, 10))
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                    isSingleLine = true
                }
                userInput = u
                box.addView(u)
                box.addView(UiKit.spacer(activity, 8))
            }

            val passInput = EditText(activity).apply {
                hint = "Password"
                setText(opts.password ?: "")
                setTextColor(UiKit.TEXT_PRIMARY)
                setHintTextColor(UiKit.TEXT_MUTED)
                background = UiKit.roundedBg(activity, UiKit.BG_CARD, 10, UiKit.BORDER_LIGHT, 1)
                setPadding(UiKit.dp(activity, 12), UiKit.dp(activity, 10), UiKit.dp(activity, 12), UiKit.dp(activity, 10))
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                isSingleLine = true
            }
            box.addView(passInput)

            val dialog = UiKit.showModalDialog(
                context = activity,
                title = if (isProxy) "Proxy sign in" else "Authentication required",
                content = box,
                positiveText = "Sign in",
                negativeText = "Cancel",
                accentColor = accentColorProvider(),
                onPositive = {
                    val pass = passInput.text?.toString() ?: ""
                    if (onlyPassword) {
                        finishWith(prompt.confirm(pass))
                    } else {
                        val user = userInput?.text?.toString() ?: ""
                        finishWith(prompt.confirm(user, pass))
                    }
                },
                onNegative = { finishWith(prompt.dismiss()) }
            )
            dialog.setOnDismissListener { finishWith(prompt.dismiss()) }
        }
        return res
    }

    // ==================== JAVASCRIPT DIALOGS ====================

    override fun onAlertPrompt(
        session: GeckoSession,
        prompt: GeckoSession.PromptDelegate.AlertPrompt
    ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
        val res = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
        if (isActivityUnavailable()) {
            res.complete(prompt.dismiss())
            return res
        }
        activity.runOnUiThread {
            if (isActivityUnavailable()) {
                res.complete(prompt.dismiss())
                return@runOnUiThread
            }
            val completed = AtomicBoolean(false)
            fun finishWith(r: GeckoSession.PromptDelegate.PromptResponse) {
                if (completed.compareAndSet(false, true)) res.complete(r)
            }
            val origin = PromptTextSanitizer.formatOriginBadge(tab.url)
            val msg = PromptTextSanitizer.sanitizeMultiline(prompt.message, 600, "Notice from $origin")
            val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            box.addView(originHeaderView("$origin says:"))
            box.addView(UiKit.label(activity, msg, 13f, UiKit.TEXT_PRIMARY))

            val scroll = ScrollView(activity).apply { addView(box) }
            val dialog = UiKit.showModalDialog(
                context = activity,
                title = "Page message",
                content = scroll,
                positiveText = "OK",
                accentColor = accentColorProvider(),
                onPositive = { finishWith(prompt.dismiss()) }
            )
            dialog.setOnDismissListener { finishWith(prompt.dismiss()) }
        }
        return res
    }

    override fun onButtonPrompt(
        session: GeckoSession,
        prompt: GeckoSession.PromptDelegate.ButtonPrompt
    ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
        val res = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
        if (isActivityUnavailable()) {
            res.complete(prompt.dismiss())
            return res
        }
        activity.runOnUiThread {
            if (isActivityUnavailable()) {
                res.complete(prompt.dismiss())
                return@runOnUiThread
            }
            val completed = AtomicBoolean(false)
            fun finishWith(r: GeckoSession.PromptDelegate.PromptResponse) {
                if (completed.compareAndSet(false, true)) res.complete(r)
            }
            val origin = PromptTextSanitizer.formatOriginBadge(tab.url)
            val msg = PromptTextSanitizer.sanitizeMultiline(prompt.message, 600, "Confirm action on $origin?")
            val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            box.addView(originHeaderView("$origin asks:"))
            box.addView(UiKit.label(activity, msg, 13f, UiKit.TEXT_PRIMARY))

            val scroll = ScrollView(activity).apply { addView(box) }
            val dialog = UiKit.showModalDialog(
                context = activity,
                title = "Confirm",
                content = scroll,
                positiveText = "OK",
                negativeText = "Cancel",
                accentColor = accentColorProvider(),
                onPositive = { finishWith(prompt.confirm(GeckoSession.PromptDelegate.ButtonPrompt.Type.POSITIVE)) },
                onNegative = { finishWith(prompt.confirm(GeckoSession.PromptDelegate.ButtonPrompt.Type.NEGATIVE)) }
            )
            dialog.setOnDismissListener { finishWith(prompt.dismiss()) }
        }
        return res
    }

    override fun onTextPrompt(
        session: GeckoSession,
        prompt: GeckoSession.PromptDelegate.TextPrompt
    ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
        val res = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
        if (isActivityUnavailable()) {
            res.complete(prompt.dismiss())
            return res
        }
        activity.runOnUiThread {
            if (isActivityUnavailable()) {
                res.complete(prompt.dismiss())
                return@runOnUiThread
            }
            val completed = AtomicBoolean(false)
            fun finishWith(r: GeckoSession.PromptDelegate.PromptResponse) {
                if (completed.compareAndSet(false, true)) res.complete(r)
            }
            val origin = PromptTextSanitizer.formatOriginBadge(tab.url)
            val msg = PromptTextSanitizer.sanitizeMultiline(prompt.message, 400, "Enter a response for $origin:")
            val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            box.addView(originHeaderView("$origin asks:"))
            box.addView(UiKit.label(activity, msg, 13f, UiKit.TEXT_SECONDARY))
            box.addView(UiKit.spacer(activity, 10))

            val input = EditText(activity).apply {
                setText(prompt.defaultValue ?: "")
                setTextColor(UiKit.TEXT_PRIMARY)
                setHintTextColor(UiKit.TEXT_MUTED)
                background = UiKit.roundedBg(activity, UiKit.BG_CARD, 10, UiKit.BORDER_LIGHT, 1)
                setPadding(UiKit.dp(activity, 12), UiKit.dp(activity, 10), UiKit.dp(activity, 12), UiKit.dp(activity, 10))
                isSingleLine = false
                maxLines = 4
            }
            box.addView(input)

            val dialog = UiKit.showModalDialog(
                context = activity,
                title = "Input required",
                content = box,
                positiveText = "OK",
                negativeText = "Cancel",
                accentColor = accentColorProvider(),
                onPositive = { finishWith(prompt.confirm(input.text?.toString() ?: "")) },
                onNegative = { finishWith(prompt.dismiss()) }
            )
            dialog.setOnDismissListener { finishWith(prompt.dismiss()) }
        }
        return res
    }

    override fun onBeforeUnloadPrompt(
        session: GeckoSession,
        prompt: GeckoSession.PromptDelegate.BeforeUnloadPrompt
    ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
        val res = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
        if (isActivityUnavailable()) {
            res.complete(prompt.confirm(AllowOrDeny.DENY))
            return res
        }
        activity.runOnUiThread {
            if (isActivityUnavailable()) {
                res.complete(prompt.confirm(AllowOrDeny.DENY))
                return@runOnUiThread
            }
            val completed = AtomicBoolean(false)
            fun finishWith(decision: AllowOrDeny) {
                if (completed.compareAndSet(false, true)) res.complete(prompt.confirm(decision))
            }
            val origin = PromptTextSanitizer.formatOriginBadge(tab.url)
            val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            box.addView(originHeaderView(origin))
            box.addView(
                UiKit.label(
                    activity,
                    "Changes you made on this page may not be saved if you leave now.",
                    13f,
                    UiKit.TEXT_SECONDARY
                )
            )
            val dialog = UiKit.showModalDialog(
                context = activity,
                title = "Leave this page?",
                content = box,
                positiveText = "Leave",
                negativeText = "Stay",
                accentColor = UiKit.COLOR_WARN,
                onPositive = { finishWith(AllowOrDeny.ALLOW) },
                onNegative = { finishWith(AllowOrDeny.DENY) }
            )
            dialog.setOnDismissListener { finishWith(AllowOrDeny.DENY) }
        }
        return res
    }

    // ==================== HTML <SELECT> / CHOICE PROMPTS ====================

    override fun onChoicePrompt(
        session: GeckoSession,
        prompt: GeckoSession.PromptDelegate.ChoicePrompt
    ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
        val res = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
        val choices = prompt.choices
        if (choices.isNullOrEmpty() || isActivityUnavailable()) {
            res.complete(prompt.dismiss())
            return res
        }
        activity.runOnUiThread {
            if (isActivityUnavailable()) {
                res.complete(prompt.dismiss())
                return@runOnUiThread
            }
            val completed = AtomicBoolean(false)
            fun finishWith(r: GeckoSession.PromptDelegate.PromptResponse) {
                if (completed.compareAndSet(false, true)) res.complete(r)
            }

            val isMultiple = prompt.type == GeckoSession.PromptDelegate.ChoicePrompt.Type.MULTIPLE
            val selectedIds = LinkedHashSet<String>()
            fun collectInitial(items: Array<GeckoSession.PromptDelegate.ChoicePrompt.Choice>) {
                items.forEach { c ->
                    if (c.selected && !c.disabled && !c.separator) selectedIds.add(c.id)
                    c.items?.let { collectInitial(it) }
                }
            }
            collectInitial(choices)

            val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            val accent = accentColorProvider()
            var dialogRef: Dialog? = null

            fun renderItems(items: Array<GeckoSession.PromptDelegate.ChoicePrompt.Choice>, indentDp: Int) {
                items.forEach { item ->
                    if (item.separator) {
                        box.addView(UiKit.divider(activity, indentDp))
                        return@forEach
                    }
                    val label = PromptTextSanitizer.sanitizeSingleLine(item.label, 140, "Option")
                    val subItems = item.items
                    if (subItems != null && subItems.isNotEmpty()) {
                        box.addView(
                            UiKit.label(activity, label, 11.5f, UiKit.TEXT_MUTED, bold = true).apply {
                                setPadding(UiKit.dp(activity, indentDp + 4), UiKit.dp(activity, 8), 0, UiKit.dp(activity, 4))
                            }
                        )
                        renderItems(subItems, indentDp + 12)
                        return@forEach
                    }

                    if (isMultiple) {
                        val cb = CheckBox(activity).apply {
                            text = label
                            isChecked = selectedIds.contains(item.id)
                            isEnabled = !item.disabled
                            setTextColor(if (item.disabled) UiKit.TEXT_MUTED else UiKit.TEXT_PRIMARY)
                            setPadding(UiKit.dp(activity, indentDp + 8), UiKit.dp(activity, 8), UiKit.dp(activity, 8), UiKit.dp(activity, 8))
                            setOnCheckedChangeListener { _, checked ->
                                if (checked) selectedIds.add(item.id) else selectedIds.remove(item.id)
                            }
                        }
                        box.addView(cb)
                    } else {
                        val isSel = item.selected
                        val row = LinearLayout(activity).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            background = UiKit.roundedBg(
                                activity,
                                if (isSel) UiKit.BG_SURFACE else UiKit.BG_CARD,
                                10,
                                if (isSel) accent else UiKit.BORDER_SUBTLE,
                                1
                            )
                            setPadding(UiKit.dp(activity, indentDp + 12), UiKit.dp(activity, 11), UiKit.dp(activity, 12), UiKit.dp(activity, 11))
                            isEnabled = !item.disabled
                            alpha = if (item.disabled) 0.45f else 1f
                            if (!item.disabled) {
                                setOnClickListener {
                                    AnimKit.animateTap(this) {
                                        finishWith(prompt.confirm(item))
                                        dialogRef?.dismiss()
                                    }
                                }
                            }
                        }
                        row.addView(
                            UiKit.label(
                                activity,
                                label,
                                13.5f,
                                if (isSel) accent else UiKit.TEXT_PRIMARY,
                                bold = isSel
                            )
                        )
                        box.addView(row)
                        box.addView(UiKit.spacer(activity, 6))
                    }
                }
            }
            renderItems(choices, 0)

            val scroll = ScrollView(activity).apply { addView(box) }
            val title = PromptTextSanitizer.sanitizeSingleLine(prompt.title, 80, if (isMultiple) "Select options" else "Choose an option")
            dialogRef = if (isMultiple) {
                UiKit.showModalDialog(
                    context = activity,
                    title = title,
                    content = scroll,
                    positiveText = "Done",
                    negativeText = "Cancel",
                    accentColor = accent,
                    onPositive = { finishWith(prompt.confirm(selectedIds.toTypedArray())) },
                    onNegative = { finishWith(prompt.dismiss()) }
                )
            } else {
                UiKit.showModalDialog(
                    context = activity,
                    title = title,
                    content = scroll,
                    positiveText = "Cancel",
                    accentColor = accent,
                    onPositive = { finishWith(prompt.dismiss()) }
                )
            }
            dialogRef.setOnDismissListener { finishWith(prompt.dismiss()) }
        }
        return res
    }

    // ==================== FEDCM / IDENTITY CREDENTIALS ====================

    override fun onSelectIdentityCredentialProvider(
        session: GeckoSession,
        prompt: GeckoSession.PromptDelegate.IdentityCredential.ProviderSelectorPrompt
    ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
        val res = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
        val providers = prompt.providers
        if (providers.isNullOrEmpty() || isActivityUnavailable()) {
            res.complete(prompt.dismiss())
            return res
        }
        activity.runOnUiThread {
            if (isActivityUnavailable()) {
                res.complete(prompt.dismiss())
                return@runOnUiThread
            }
            val completed = AtomicBoolean(false)
            fun finishWith(r: GeckoSession.PromptDelegate.PromptResponse) {
                if (completed.compareAndSet(false, true)) res.complete(r)
            }
            val siteHost = PromptTextSanitizer.formatOriginBadge(tab.url)
            val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            box.addView(originHeaderView(siteHost))
            box.addView(UiKit.label(activity, "$siteHost wants to sign you in using an identity provider:", 12.5f, UiKit.TEXT_SECONDARY))
            box.addView(UiKit.spacer(activity, 10))
            var dialogRef: Dialog? = null
            providers.forEach { p ->
                val title = PromptTextSanitizer.sanitizeSingleLine(
                    p.name.ifBlank { p.domain },
                    80,
                    "Identity provider"
                )
                val domain = PromptTextSanitizer.sanitizeSingleLine(p.domain, 120)
                val row = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    background = UiKit.roundedBg(activity, UiKit.BG_CARD, 12, UiKit.BORDER_SUBTLE, 1)
                    setPadding(UiKit.dp(activity, 12), UiKit.dp(activity, 10), UiKit.dp(activity, 12), UiKit.dp(activity, 10))
                    contentDescription = "Sign in with $title"
                    setOnClickListener {
                        AnimKit.animateTap(this) {
                            finishWith(prompt.confirm(p.id))
                            dialogRef?.dismiss()
                        }
                    }
                }
                row.addView(UiKit.label(activity, title, 13.5f, UiKit.TEXT_PRIMARY, bold = true))
                if (domain.isNotBlank() && domain != title) {
                    row.addView(UiKit.label(activity, domain, 11.5f, UiKit.TEXT_MUTED))
                }
                box.addView(row)
                box.addView(UiKit.spacer(activity, 8))
            }
            val scroll = ScrollView(activity).apply { addView(box) }
            dialogRef = UiKit.showModalDialog(
                context = activity,
                title = "Choose sign-in provider",
                content = scroll,
                positiveText = "Cancel",
                accentColor = accentColorProvider(),
                onPositive = { finishWith(prompt.dismiss()) }
            )
            dialogRef.setOnDismissListener { finishWith(prompt.dismiss()) }
        }
        return res
    }

    override fun onSelectIdentityCredentialAccount(
        session: GeckoSession,
        prompt: GeckoSession.PromptDelegate.IdentityCredential.AccountSelectorPrompt
    ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
        val res = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
        val accounts = prompt.accounts
        if (accounts.isNullOrEmpty() || isActivityUnavailable()) {
            res.complete(prompt.dismiss())
            return res
        }
        activity.runOnUiThread {
            if (isActivityUnavailable()) {
                res.complete(prompt.dismiss())
                return@runOnUiThread
            }
            val completed = AtomicBoolean(false)
            fun finishWith(r: GeckoSession.PromptDelegate.PromptResponse) {
                if (completed.compareAndSet(false, true)) res.complete(r)
            }
            val providerLabel = PromptTextSanitizer.sanitizeSingleLine(
                prompt.provider.name.ifBlank { prompt.provider.domain },
                80,
                "identity provider"
            )
            val siteHost = PromptTextSanitizer.formatOriginBadge(tab.url)
            val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            box.addView(originHeaderView(siteHost))
            box.addView(UiKit.label(activity, "Sign in to $siteHost with $providerLabel:", 12.5f, UiKit.TEXT_SECONDARY))
            box.addView(UiKit.spacer(activity, 10))
            var dialogRef: Dialog? = null
            accounts.forEach { acc ->
                val displayName = PromptTextSanitizer.sanitizeSingleLine(
                    acc.name.ifBlank { acc.email },
                    80,
                    "Account"
                )
                val email = PromptTextSanitizer.sanitizeSingleLine(acc.email, 120)
                val row = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    background = UiKit.roundedBg(activity, UiKit.BG_CARD, 12, UiKit.BORDER_SUBTLE, 1)
                    setPadding(UiKit.dp(activity, 12), UiKit.dp(activity, 10), UiKit.dp(activity, 12), UiKit.dp(activity, 10))
                    contentDescription = "Continue as $displayName"
                    setOnClickListener {
                        AnimKit.animateTap(this) {
                            finishWith(prompt.confirm(acc.id))
                            dialogRef?.dismiss()
                        }
                    }
                }
                row.addView(UiKit.label(activity, displayName, 13.5f, UiKit.TEXT_PRIMARY, bold = true))
                if (email.isNotBlank() && email != displayName) {
                    row.addView(UiKit.label(activity, email, 11.5f, UiKit.TEXT_MUTED))
                }
                box.addView(row)
                box.addView(UiKit.spacer(activity, 8))
            }
            val scroll = ScrollView(activity).apply { addView(box) }
            dialogRef = UiKit.showModalDialog(
                context = activity,
                title = "Choose an account",
                content = scroll,
                positiveText = "Cancel",
                accentColor = accentColorProvider(),
                onPositive = { finishWith(prompt.dismiss()) }
            )
            dialogRef.setOnDismissListener { finishWith(prompt.dismiss()) }
        }
        return res
    }

    override fun onShowPrivacyPolicyIdentityCredential(
        session: GeckoSession,
        prompt: GeckoSession.PromptDelegate.IdentityCredential.PrivacyPolicyPrompt
    ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
        val res = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
        if (isActivityUnavailable()) {
            res.complete(prompt.confirm(false))
            return res
        }
        activity.runOnUiThread {
            if (isActivityUnavailable()) {
                res.complete(prompt.confirm(false))
                return@runOnUiThread
            }
            val completed = AtomicBoolean(false)
            fun finishWith(allow: Boolean) {
                if (completed.compareAndSet(false, true)) res.complete(prompt.confirm(allow))
            }
            val host = PromptTextSanitizer.formatOriginBadge(prompt.host.ifBlank { tab.url })
            val providerDomain = PromptTextSanitizer.sanitizeSingleLine(
                prompt.providerDomain,
                120,
                "your identity provider"
            )
            val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            box.addView(originHeaderView(host))
            box.addView(
                UiKit.label(
                    activity,
                    "To continue signing in, $providerDomain will share your account details with $host.",
                    12.5f,
                    UiKit.TEXT_SECONDARY
                )
            )
            val pp = PromptTextSanitizer.sanitizeHttpsPolicyUrl(prompt.privacyPolicyUrl)
            val tos = PromptTextSanitizer.sanitizeHttpsPolicyUrl(prompt.termsOfServiceUrl)
            val accent = accentColorProvider()
            if (pp != null) {
                box.addView(UiKit.spacer(activity, 8))
                box.addView(
                    UiKit.label(activity, "Privacy policy: ${pp.take(96)}", 11.5f, accent).apply {
                        setPadding(0, UiKit.dp(activity, 4), 0, UiKit.dp(activity, 4))
                        setOnClickListener { AnimKit.animateTap(this) { onOpenPolicyUrl(pp, tab.isPrivate) } }
                    }
                )
            }
            if (tos != null) {
                box.addView(UiKit.spacer(activity, 6))
                box.addView(
                    UiKit.label(activity, "Terms of service: ${tos.take(96)}", 11.5f, accent).apply {
                        setPadding(0, UiKit.dp(activity, 4), 0, UiKit.dp(activity, 4))
                        setOnClickListener { AnimKit.animateTap(this) { onOpenPolicyUrl(tos, tab.isPrivate) } }
                    }
                )
            }
            val dialog = UiKit.showModalDialog(
                context = activity,
                title = "Continue signing in?",
                content = box,
                positiveText = "Continue",
                negativeText = "Cancel",
                accentColor = accent,
                onPositive = { finishWith(true) },
                onNegative = { finishWith(false) }
            )
            dialog.setOnDismissListener { finishWith(false) }
        }
        return res
    }
}
