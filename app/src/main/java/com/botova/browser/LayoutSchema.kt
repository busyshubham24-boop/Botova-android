package com.botova.browser

import org.json.JSONArray
import org.json.JSONObject

data class LayoutValidationResult(
    val ok: Boolean,
    val errors: List<String>,
    val warnings: List<String>,
    val version: Int? = null
) {
    fun summary(): String = when {
        ok && warnings.isEmpty() -> "Valid .botova-ui schema v${version ?: UiThemeSpec.SCHEMA_VERSION}"
        ok -> "Valid with ${warnings.size} warning(s): ${warnings.take(2).joinToString("; ")}"
        else -> errors.take(3).joinToString("\n")
    }
}

/**
 * Strict validator for .botova-ui layout packs.
 *
 * Schema versions:
 * - v1: colors, scales and legacy UI toggles
 * - v2: adds toolbar placement/slots/floating style, gesture bindings, home grid widgets, side-tab
 *
 * Unknown top-level keys are warnings for forward compatibility. Structural errors block apply.
 */
object LayoutSchema {
    const val MIME_TYPE = "application/json"
    const val CLIP_LABEL = "Botova layout (.botova-ui)"

    private val TOP_LEVEL_KEYS = setOf(
        "schema", "id", "name", "radiusScale", "densityScale", "textScale",
        "toolbarPosition", "menuStyle", "settingsStyle", "showDescriptions", "pinDevTools",
        "dark", "light", "toolbar", "gestures", "home", "sideTab"
    )

    fun validate(raw: String?): LayoutValidationResult {
        if (raw.isNullOrBlank()) return LayoutValidationResult(false, listOf("Layout JSON is empty"), emptyList())
        val cleaned = raw.trim().removePrefix("\uFEFF").replace('“', '"').replace('”', '"')
        val obj = try {
            JSONObject(cleaned)
        } catch (_: Exception) {
            return LayoutValidationResult(false, listOf("Layout JSON is not valid JSON"), emptyList())
        }
        return validateObject(obj)
    }

    fun validateObject(obj: JSONObject): LayoutValidationResult {
        val errors = ArrayList<String>()
        val warnings = ArrayList<String>()

        for (key in obj.keys()) {
            if (key !in TOP_LEVEL_KEYS) warnings.add("Unknown field '$key' is ignored")
        }

        var version: Int? = null
        if (!obj.has("schema")) {
            warnings.add("Missing 'schema'; treated as v1")
        } else {
            val rawSchema = obj.opt("schema")
            if (rawSchema !is Number || rawSchema.toDouble() != rawSchema.toInt().toDouble()) {
                errors.add("'schema' must be an integer version")
            } else {
                version = rawSchema.toInt()
                if (version !in 1..UiThemeSpec.SCHEMA_VERSION) {
                    errors.add("Unsupported schema version $version (supported: 1..${UiThemeSpec.SCHEMA_VERSION})")
                }
            }
        }

        if (obj.has("name") && obj.opt("name") !is String) errors.add("'name' must be a string")
        validateScale(obj, "radiusScale", errors)
        validateScale(obj, "densityScale", errors)
        validateScale(obj, "textScale", errors)

        validateChoice(obj, "toolbarPosition", setOf("", "top", "bottom"), errors)
        validateChoice(obj, "menuStyle", setOf("", "compact", "classic"), errors)
        validateChoice(obj, "settingsStyle", setOf("", "compact", "classic"), errors)
        validateChoice(obj, "showDescriptions", setOf("", "on", "off"), errors)
        validateChoice(obj, "pinDevTools", setOf("", "on", "off"), errors)

        validatePalette(obj, "dark", errors)
        validatePalette(obj, "light", errors)

        if (obj.has("toolbar")) {
            val toolbar = obj.opt("toolbar")
            if (toolbar !is JSONObject) {
                errors.add("'toolbar' must be an object")
            } else {
                validateChoice(toolbar, "position", setOf("", "top", "bottom"), errors, "toolbar.position")
                validateChoice(toolbar, "style", setOf("", "full", "floating"), errors, "toolbar.style")
                if (toolbar.has("showExtensions") && toolbar.opt("showExtensions") !is Boolean) {
                    errors.add("'toolbar.showExtensions' must be true or false")
                }
                val slots = validateSlotList(toolbar, "slots", errors, allowRequired = true)
                if (slots != null && slots.isNotEmpty()) {
                    for (required in UiThemeSpec.REQUIRED_TOOLBAR_SLOTS) {
                        if (required !in slots) errors.add("toolbar.slots must include '$required'")
                    }
                }
                val secondary = validateSlotList(toolbar, "secondarySlots", errors, allowRequired = false)
                if (secondary != null && slots != null) {
                    secondary.filter { it !in slots }.forEach {
                        errors.add("toolbar.secondarySlots contains '$it' which is not in toolbar.slots")
                    }
                }
            }
        }

        if (obj.has("gestures")) {
            val gestures = obj.opt("gestures")
            if (gestures !is JSONObject) {
                errors.add("'gestures' must be an object")
            } else {
                for (key in gestures.keys()) {
                    if (key !in UiThemeSpec.GESTURE_KEYS) {
                        errors.add("Unknown gesture '$key'")
                        continue
                    }
                    val rawAction = gestures.opt(key)
                    if (rawAction !is String || rawAction.trim().lowercase() !in UiThemeSpec.GESTURE_ACTIONS) {
                        errors.add("gestures.$key must be one of: ${UiThemeSpec.GESTURE_ACTIONS.joinToString(", ")}")
                    }
                }
            }
        }

        if (obj.has("home")) {
            val home = obj.opt("home")
            if (home !is JSONObject) {
                errors.add("'home' must be an object")
            } else {
                if (home.has("columns")) {
                    val c = home.opt("columns")
                    if (c !is Number || c.toDouble() != c.toInt().toDouble() || c.toInt() !in 3..5) {
                        errors.add("home.columns must be an integer from 3 to 5")
                    }
                }
                if (home.has("widgets")) {
                    val w = home.opt("widgets")
                    if (w !is JSONArray) {
                        errors.add("home.widgets must be an array")
                    } else {
                        val seen = HashSet<String>()
                        for (i in 0 until w.length()) {
                            val id = w.optString(i, "").trim().lowercase()
                            if (id !in UiThemeSpec.HOME_WIDGET_IDS) {
                                errors.add("home.widgets[$i] '$id' is not one of: ${UiThemeSpec.HOME_WIDGET_IDS.joinToString(", ")}")
                            } else if (!seen.add(id)) {
                                errors.add("home.widgets has duplicate '$id'")
                            }
                        }
                    }
                }
            }
        }

        if (obj.has("sideTab")) {
            val sideTab = obj.opt("sideTab")
            if (sideTab !is JSONObject) {
                errors.add("'sideTab' must be an object")
            } else {
                validateChoice(sideTab, "side", setOf("", "left", "right"), errors, "sideTab.side")
                validateChoice(sideTab, "style", setOf("", "drawer", "floating", "full"), errors, "sideTab.style")
                if (sideTab.has("widthPercent")) {
                    val w = sideTab.opt("widthPercent")
                    if (w !is Number || w.toDouble() != w.toInt().toDouble() || w.toInt() !in 60..95) {
                        errors.add("sideTab.widthPercent must be an integer from 60 to 95")
                    }
                }
            }
        }

        return LayoutValidationResult(errors.isEmpty(), errors, warnings, version)
    }

    private fun validateScale(obj: JSONObject, key: String, errors: MutableList<String>) {
        if (!obj.has(key)) return
        val v = obj.opt(key)
        if (v !is Number) {
            errors.add("'$key' must be a number")
            return
        }
        val d = v.toDouble()
        if (d.isNaN() || d.isInfinite() || d < 0.5 || d > 2.5) {
            errors.add("'$key' must be between 0.5 and 2.5")
        }
    }

    private fun validateChoice(
        obj: JSONObject,
        key: String,
        allowed: Set<String>,
        errors: MutableList<String>,
        label: String = key
    ) {
        if (!obj.has(key)) return
        val v = obj.opt(key)
        if (v !is String || v.trim().lowercase() !in allowed) {
            errors.add("'$label' must be one of: ${allowed.filter { it.isNotEmpty() }.joinToString(", ")}")
        }
    }

    private fun validatePalette(obj: JSONObject, key: String, errors: MutableList<String>) {
        if (!obj.has(key)) return
        val palette = obj.opt(key)
        if (palette !is JSONObject) {
            errors.add("'$key' must be an object")
            return
        }
        for (token in palette.keys()) {
            if (token !in UiThemeSpec.TOKENS) {
                errors.add("Unknown $key color token '$token'")
                continue
            }
            val value = palette.opt(token)
            if (value !is String || UiThemeSpec.parseColorOrNull(value) == null) {
                errors.add("$key.$token must be a hex color (#RRGGBB or #AARRGGBB)")
            }
        }
    }

    private fun validateSlotList(
        toolbar: JSONObject,
        key: String,
        errors: MutableList<String>,
        allowRequired: Boolean
    ): List<String>? {
        if (!toolbar.has(key)) return null
        val raw = toolbar.opt(key)
        if (raw !is JSONArray) {
            errors.add("toolbar.$key must be an array of slot names")
            return null
        }
        val out = ArrayList<String>()
        for (i in 0 until raw.length()) {
            val slot = raw.optString(i, "").trim().lowercase()
            val allowed = if (allowRequired) UiThemeSpec.TOOLBAR_SLOT_IDS else UiThemeSpec.OPTIONAL_TOOLBAR_SLOTS
            if (slot !in allowed) {
                errors.add("toolbar.$key[$i] '$slot' is not allowed")
            } else if (slot in out) {
                errors.add("toolbar.$key has duplicate '$slot'")
            } else {
                out.add(slot)
            }
        }
        return out
    }

    /** JSON template with every v2 section filled with defaults. */
    fun template(base: UiThemeSpec = UiThemeSpec.SAFE_MODE): String = base.toJsonString(pretty = true)

    fun shareSubject(spec: UiThemeSpec): String = "Botova layout: ${spec.name}"

    fun shareText(spec: UiThemeSpec): String = spec.toJsonString(pretty = true)
}
