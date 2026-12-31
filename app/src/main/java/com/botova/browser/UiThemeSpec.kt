package com.botova.browser

import org.json.JSONObject

/**
 * .botova-ui Runtime UI pack (schema v2).
 *
 * A UI pack is data only. It never contains code. The app loads it at runtime through
 * [UiKit.syncTheme] and renders every screen from it, so a user can replace the whole UI
 * look and layout without rebuilding the APK.
 *
 * Customizable fields:
 * - dark / light palettes (every color token)
 * - radiusScale, densityScale, textScale
 * - toolbarPosition: "top" | "bottom"
 * - toolbar: placement (position), style ("full" | "floating"), slot order ("slots"),
 *   forced overflow slots ("secondarySlots"), extension strip visibility
 * - gestures: swipeLeft / swipeRight / swipeUp / swipeDown -> browser action
 * - home: shortcuts grid columns (3..5) and widget order (clock, library, shortcuts)
 * - sideTab: side ("left" | "right"), widthPercent (60..95), style ("drawer" | "floating" | "full")
 * - menuStyle, settingsStyle, showDescriptions, pinDevTools
 */
data class ToolbarSchema(
    val position: String = "",
    val style: String = "full",
    val slots: List<String> = UiThemeSpec.DEFAULT_TOOLBAR_SLOTS,
    val secondarySlots: List<String> = emptyList(),
    val showExtensions: Boolean = true
)

data class GestureSchema(
    val swipes: Map<String, String> = UiThemeSpec.DEFAULT_GESTURES
) {
    fun actionFor(directionKey: String): String = swipes[directionKey] ?: "none"
}

data class HomeLayoutSchema(
    val columns: Int = 4,
    val widgets: List<String> = UiThemeSpec.DEFAULT_HOME_WIDGETS
)

data class SideTabSchema(
    val side: String = "left",
    val widthPercent: Int = 84,
    val style: String = "drawer"
)

data class UiThemeSpec(
    val id: String = ID_CLASSIC,
    val name: String = "Classic",
    val dark: Map<String, String> = emptyMap(),
    val light: Map<String, String> = emptyMap(),
    val radiusScale: Float = 1f,
    val densityScale: Float = 1f,
    val textScale: Float = 1f,
    val toolbarPosition: String = "",
    val menuStyle: String = "",
    val settingsStyle: String = "",
    val showDescriptions: String = "",
    val pinDevTools: String = "",
    val toolbar: ToolbarSchema = ToolbarSchema(),
    val gestures: GestureSchema = GestureSchema(),
    val home: HomeLayoutSchema = HomeLayoutSchema(),
    val sideTab: SideTabSchema = SideTabSchema()
) {
    /** Resolve a palette token to an ARGB color for the active theme (dark or light). */
    fun color(token: String, useLight: Boolean): Int {
        val map = if (useLight) light else dark
        val defaults = if (useLight) DEFAULT_LIGHT else DEFAULT_DARK
        val fallback = defaults[token] ?: "#000000"
        return parseColor(map[token] ?: fallback, parseColor(fallback, 0xFF000000.toInt()))
    }

    /** Stored hex for a token (never empty). */
    fun hex(token: String, useLight: Boolean): String {
        val map = if (useLight) light else dark
        val defaults = if (useLight) DEFAULT_LIGHT else DEFAULT_DARK
        return map[token] ?: defaults[token] ?: "#000000"
    }

    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("schema", SCHEMA_VERSION)
        o.put("id", id)
        o.put("name", name)
        o.put("radiusScale", radiusScale.toDouble())
        o.put("densityScale", densityScale.toDouble())
        o.put("textScale", textScale.toDouble())
        o.put("toolbarPosition", toolbarPosition)
        o.put("menuStyle", menuStyle)
        o.put("settingsStyle", settingsStyle)
        o.put("showDescriptions", showDescriptions)
        o.put("pinDevTools", pinDevTools)

        val toolbarJson = JSONObject()
        toolbarJson.put("position", toolbar.position.ifBlank { toolbarPosition })
        toolbarJson.put("style", toolbar.style.ifBlank { "full" })
        toolbarJson.put("slots", org.json.JSONArray(toolbar.slots.ifEmpty { DEFAULT_TOOLBAR_SLOTS }))
        toolbarJson.put("secondarySlots", org.json.JSONArray(toolbar.secondarySlots))
        toolbarJson.put("showExtensions", toolbar.showExtensions)
        o.put("toolbar", toolbarJson)

        val gesturesJson = JSONObject()
        GESTURE_KEYS.forEach { key -> gesturesJson.put(key, gestures.actionFor(key)) }
        o.put("gestures", gesturesJson)

        val homeJson = JSONObject()
        homeJson.put("columns", home.columns)
        homeJson.put("widgets", org.json.JSONArray(home.widgets.ifEmpty { DEFAULT_HOME_WIDGETS }))
        o.put("home", homeJson)

        val sideJson = JSONObject()
        sideJson.put("side", sideTab.side)
        sideJson.put("widthPercent", sideTab.widthPercent)
        sideJson.put("style", sideTab.style)
        o.put("sideTab", sideJson)

        o.put("dark", paletteToJson(if (dark.isEmpty()) DEFAULT_DARK else dark))
        o.put("light", paletteToJson(if (light.isEmpty()) DEFAULT_LIGHT else light))
        return o
    }

    fun toJsonString(pretty: Boolean = true): String = if (pretty) toJson().toString(2) else toJson().toString()

    companion object {
        const val SCHEMA_VERSION = 2
        const val FILE_EXTENSION = ".botova-ui"
        const val ID_CLASSIC = "classic"
        const val ID_DEVELOPER = "developer"
        const val ID_SECURITY = ID_DEVELOPER
        const val ID_MINIMAL = "minimal"
        const val ID_CUSTOM = "custom"
        const val ID_SAFE = "safe"

        val OPTIONAL_TOOLBAR_SLOTS = listOf("back", "reload", "home", "bookmark", "devtools", "new_tab")
        val REQUIRED_TOOLBAR_SLOTS = listOf("address", "tab_count", "menu")
        val DEFAULT_TOOLBAR_SLOTS = listOf(
            "back", "address", "reload", "home", "bookmark", "devtools", "new_tab", "tab_count", "menu"
        )
        val TOOLBAR_SLOT_IDS = OPTIONAL_TOOLBAR_SLOTS + REQUIRED_TOOLBAR_SLOTS

        val GESTURE_KEYS = listOf("swipeLeft", "swipeRight", "swipeUp", "swipeDown")
        val GESTURE_ACTIONS = listOf(
            "none", "back", "forward", "reload", "new_tab", "tabs", "home", "toggle_toolbar", "side_tab", "menu"
        )
        val DEFAULT_GESTURES: Map<String, String> = linkedMapOf(
            "swipeLeft" to "none",
            "swipeRight" to "none",
            "swipeUp" to "none",
            "swipeDown" to "none"
        )

        val HOME_WIDGET_IDS = listOf("clock", "library", "shortcuts")
        val DEFAULT_HOME_WIDGETS = listOf("clock", "library", "shortcuts")

        val TOKENS = listOf(
            "base", "bar", "pill", "surface", "surfaceTranslucent", "card", "glass",
            "borderSubtle", "borderLight",
            "textPrimary", "textSecondary", "textMuted",
            "success", "danger", "warn", "onAccent",
            "scrim", "scrimStrong", "scrimModal",
            "dangerSoft", "dangerFaint", "dangerSubtle", "successSoft",
            "wallpaperLightSurface", "wallpaperOverlayLight", "wallpaperOverlayDark",
            "wallpaperOverlayCustom", "wallpaperTextOnLight", "wallpaperTextOnDark",
            "tabBadgeBackground",
            "terminalBackground", "terminalMuted", "terminalError", "terminalWarn",
            "terminalSuccess", "terminalOutput", "switchOffTrack"
        )

        val DEFAULT_DARK: Map<String, String> = linkedMapOf(
            "base" to "#0A0C10",
            "bar" to "#0F1218",
            "pill" to "#171B24",
            "surface" to "#12151D",
            "surfaceTranslucent" to "#D812151D",
            "card" to "#181C26",
            "glass" to "#DC11141C",
            "borderSubtle" to "#18FFFFFF",
            "borderLight" to "#0FFFFFFF",
            "textPrimary" to "#F0F3F9",
            "textSecondary" to "#8F98AB",
            "textMuted" to "#616A7E",
            "success" to "#34D399",
            "danger" to "#F43F5E",
            "warn" to "#F59E0B",
            "onAccent" to "#FFFFFF",
            "scrim" to "#3D06080D",
            "scrimStrong" to "#5C06080D",
            "scrimModal" to "#7A06080D",
            "dangerSoft" to "#24E11D48",
            "dangerFaint" to "#20E11D48",
            "dangerSubtle" to "#1FE11D48",
            "successSoft" to "#2010B981",
            "wallpaperLightSurface" to "#ECEFF5",
            "wallpaperOverlayLight" to "#18FFFFFF",
            "wallpaperOverlayDark" to "#38080A10",
            "wallpaperOverlayCustom" to "#66090B10",
            "wallpaperTextOnLight" to "#141821",
            "wallpaperTextOnDark" to "#F1F4FA",
            "tabBadgeBackground" to "#B80D0F14",
            "terminalBackground" to "#05070B",
            "terminalMuted" to "#64748B",
            "terminalError" to "#FB7185",
            "terminalWarn" to "#FBBF24",
            "terminalSuccess" to "#4ADE80",
            "terminalOutput" to "#CBD5E1",
            "switchOffTrack" to "#334155"
        )

        val DEFAULT_LIGHT: Map<String, String> = linkedMapOf(
            "base" to "#F4F5F8",
            "bar" to "#FFFFFF",
            "pill" to "#ECEFF5",
            "surface" to "#FFFFFF",
            "surfaceTranslucent" to "#DEFFFFFF",
            "card" to "#F5F7FB",
            "glass" to "#E0F8F9FC",
            "borderSubtle" to "#140F172A",
            "borderLight" to "#0D0F172A",
            "textPrimary" to "#101521",
            "textSecondary" to "#4E586B",
            "textMuted" to "#7C869A",
            "success" to "#059669",
            "danger" to "#DC2626",
            "warn" to "#D97706",
            "onAccent" to "#FFFFFF",
            "scrim" to "#3D06080D",
            "scrimStrong" to "#5C06080D",
            "scrimModal" to "#7A06080D",
            "dangerSoft" to "#24E11D48",
            "dangerFaint" to "#20E11D48",
            "dangerSubtle" to "#1FE11D48",
            "successSoft" to "#2010B981",
            "wallpaperLightSurface" to "#ECEFF5",
            "wallpaperOverlayLight" to "#18FFFFFF",
            "wallpaperOverlayDark" to "#38080A10",
            "wallpaperOverlayCustom" to "#66090B10",
            "wallpaperTextOnLight" to "#141821",
            "wallpaperTextOnDark" to "#F1F4FA",
            "tabBadgeBackground" to "#B80D0F14",
            "terminalBackground" to "#05070B",
            "terminalMuted" to "#64748B",
            "terminalError" to "#FB7185",
            "terminalWarn" to "#FBBF24",
            "terminalSuccess" to "#4ADE80",
            "terminalOutput" to "#CBD5E1",
            "switchOffTrack" to "#CBD5E1"
        )

        /**
         * Built-in UI modes: Classic, Developer and Minimal.
         * Each mode is a full look and layout inspired by common browser styles,
         * not copied code: Classic keeps the full 6-tab Settings and full menu,
         * Developer pins DevTools and tightens spacing, Minimal rounds everything
         * and hides extra help text.
         */
        val CLASSIC = UiThemeSpec(
            toolbarPosition = "bottom",
            menuStyle = "classic",
            settingsStyle = "classic",
            showDescriptions = "on",
            pinDevTools = "off",
            toolbar = ToolbarSchema(position = "bottom", style = "full")
        )

        val DEVELOPER = UiThemeSpec(
            id = ID_DEVELOPER,
            name = "Developer",
            dark = DEFAULT_DARK + mapOf(
                "base" to "#0B0F14",
                "bar" to "#10161D",
                "pill" to "#18212B",
                "surface" to "#121921",
                "surfaceTranslucent" to "#E6121921",
                "card" to "#17202A",
                "glass" to "#E617202A",
                "borderSubtle" to "#26384A",
                "borderLight" to "#1A2A38",
                "textPrimary" to "#E6F0F7",
                "textSecondary" to "#93A7B8",
                "textMuted" to "#64798B",
                "success" to "#2DD4BF",
                "danger" to "#F87171",
                "warn" to "#FBBF24"
            ),
            light = DEFAULT_LIGHT + mapOf(
                "base" to "#F7F9FB",
                "bar" to "#FFFFFF",
                "pill" to "#EBF0F4",
                "surface" to "#FFFFFF",
                "card" to "#F1F5F8",
                "borderSubtle" to "#1F213343",
                "borderLight" to "#14213343",
                "textPrimary" to "#0F1B24",
                "textSecondary" to "#45596A",
                "textMuted" to "#74879A"
            ),
            radiusScale = 0.35f,
            densityScale = 0.88f,
            textScale = 0.94f,
            toolbarPosition = "bottom",
            menuStyle = "compact",
            settingsStyle = "compact",
            showDescriptions = "off",
            pinDevTools = "on",
            toolbar = ToolbarSchema(position = "bottom", style = "full")
        )

        /** Old name kept as an alias so saved settings never break. */
        val SECURITY: UiThemeSpec get() = DEVELOPER

        val MINIMAL = UiThemeSpec(
            id = ID_MINIMAL,
            name = "Minimal",
            dark = DEFAULT_DARK + mapOf(
                "base" to "#101216",
                "bar" to "#15181D",
                "pill" to "#1D2128",
                "surface" to "#171A20",
                "surfaceTranslucent" to "#E6171A20",
                "card" to "#1B1F26",
                "glass" to "#E61B1F26",
                "borderSubtle" to "#14FFFFFF",
                "borderLight" to "#0DFFFFFF",
                "textPrimary" to "#ECEEF2",
                "textSecondary" to "#9AA1AE",
                "textMuted" to "#6B7280"
            ),
            light = DEFAULT_LIGHT + mapOf(
                "base" to "#FAFAFB",
                "bar" to "#FFFFFF",
                "pill" to "#F1F2F5",
                "surface" to "#FFFFFF",
                "card" to "#F5F6F8",
                "glass" to "#E6FFFFFF",
                "borderSubtle" to "#190F172A",
                "borderLight" to "#0F0F172A",
                "textPrimary" to "#1A1D24",
                "textSecondary" to "#5C6474",
                "textMuted" to "#8A92A1"
            ),
            radiusScale = 1.35f,
            densityScale = 0.94f,
            textScale = 0.95f,
            toolbarPosition = "bottom",
            menuStyle = "compact",
            settingsStyle = "compact",
            showDescriptions = "off",
            pinDevTools = "off",
            toolbar = ToolbarSchema(position = "bottom", style = "full")
        )

        /**
         * Hard-coded recovery layout. It uses only compile-time defaults so even a corrupted
         * saved custom pack can never lock the user out of the browser chrome.
         */
        val SAFE_MODE = UiThemeSpec(
            id = ID_SAFE,
            name = "Safe Mode",
            radiusScale = 1f,
            densityScale = 1f,
            textScale = 1f,
            toolbarPosition = "bottom",
            menuStyle = "compact",
            settingsStyle = "compact",
            showDescriptions = "on",
            pinDevTools = "off",
            toolbar = ToolbarSchema(
                position = "bottom",
                style = "full",
                slots = DEFAULT_TOOLBAR_SLOTS,
                secondarySlots = emptyList(),
                showExtensions = true
            ),
            gestures = GestureSchema(),
            home = HomeLayoutSchema(columns = 4, widgets = DEFAULT_HOME_WIDGETS),
            sideTab = SideTabSchema(side = "left", widthPercent = 84, style = "drawer")
        )

        val BUILTINS: List<UiThemeSpec> = listOf(CLASSIC, DEVELOPER, MINIMAL)

        fun builtin(id: String?): UiThemeSpec? = BUILTINS.firstOrNull { it.id == id }

        /**
         * Parse a UI pack from JSON text. Returns null when the JSON is invalid.
         * Parsing is lenient (clamps ranges, fills safe defaults). Use [LayoutSchema.validate]
         * for strict validation before applying user-supplied layouts.
         */
        fun fromJson(raw: String?): UiThemeSpec? {
            if (raw.isNullOrBlank()) return null
            val cleaned = raw.trim()
                .removePrefix("\uFEFF")
                .replace('“', '"')
                .replace('”', '"')
            return try {
                fromJsonObject(JSONObject(cleaned))
            } catch (_: Exception) {
                null
            }
        }

        fun fromJsonObject(obj: JSONObject): UiThemeSpec {
            fun scaleOf(key: String): Float {
                val v = obj.optDouble(key, 1.0)
                if (v.isNaN() || v.isInfinite()) return 1f
                return v.toFloat().coerceIn(0.5f, 2.5f)
            }

            val topLevelPosition = choiceOf(obj.optString("toolbarPosition", ""), setOf("top", "bottom"))
            val toolbarObj = obj.optJSONObject("toolbar")
            val nestedPosition = choiceOf(toolbarObj?.optString("position", "") ?: "", setOf("top", "bottom"))
            val resolvedPosition = nestedPosition.ifBlank { topLevelPosition }

            val rawSlots = readStringList(toolbarObj, "slots")
            val slots = if (rawSlots == null) DEFAULT_TOOLBAR_SLOTS else sanitizeSlots(rawSlots)
            val rawSecondary = readStringList(toolbarObj, "secondarySlots") ?: emptyList()
            val secondary = rawSecondary
                .map { it.trim().lowercase() }
                .filter { it in OPTIONAL_TOOLBAR_SLOTS && it in slots }
                .distinct()
            val barStyle = choiceOf(toolbarObj?.optString("style", "") ?: "", setOf("full", "floating"))
                .ifBlank { "full" }
            val showExtensions = if (toolbarObj != null && toolbarObj.has("showExtensions")) {
                toolbarObj.optBoolean("showExtensions", true)
            } else true

            val gesturesObj = obj.optJSONObject("gestures")
            val swipes = LinkedHashMap<String, String>()
            GESTURE_KEYS.forEach { key ->
                val action = choiceOf(gesturesObj?.optString(key, "none") ?: "none", GESTURE_ACTIONS.toSet())
                swipes[key] = action.ifBlank { "none" }
            }

            val homeObj = obj.optJSONObject("home")
            val rawColumns = if (homeObj != null && homeObj.has("columns")) homeObj.optInt("columns", 4) else 4
            val columns = if (rawColumns in 3..5) rawColumns else if (rawColumns in 1..10) rawColumns.coerceIn(3, 5) else 4
            val rawWidgets = readStringList(homeObj, "widgets")
            val widgets = if (rawWidgets == null) DEFAULT_HOME_WIDGETS else {
                val filtered = rawWidgets.map { it.trim().lowercase() }.filter { it in HOME_WIDGET_IDS }.distinct()
                filtered.ifEmpty { DEFAULT_HOME_WIDGETS }
            }

            val sideObj = obj.optJSONObject("sideTab")
            val side = choiceOf(sideObj?.optString("side", "") ?: "", setOf("left", "right")).ifBlank { "left" }
            val rawWidth = if (sideObj != null && sideObj.has("widthPercent")) sideObj.optInt("widthPercent", 84) else 84
            val widthPercent = if (rawWidth in 60..95) rawWidth else if (rawWidth in 1..100) rawWidth.coerceIn(60, 95) else 84
            val sideStyle = choiceOf(sideObj?.optString("style", "") ?: "", setOf("drawer", "floating", "full"))
                .ifBlank { "drawer" }

            return UiThemeSpec(
                id = ID_CUSTOM,
                name = obj.optString("name", "Custom pack").trim().take(40).ifBlank { "Custom pack" },
                dark = readPalette(obj.optJSONObject("dark"), DEFAULT_DARK),
                light = readPalette(obj.optJSONObject("light"), DEFAULT_LIGHT),
                radiusScale = scaleOf("radiusScale"),
                densityScale = scaleOf("densityScale"),
                textScale = scaleOf("textScale"),
                toolbarPosition = resolvedPosition,
                menuStyle = choiceOf(obj.optString("menuStyle", ""), setOf("compact", "classic")),
                settingsStyle = choiceOf(obj.optString("settingsStyle", ""), setOf("compact", "classic")),
                showDescriptions = choiceOf(obj.optString("showDescriptions", ""), setOf("on", "off")),
                pinDevTools = choiceOf(obj.optString("pinDevTools", ""), setOf("on", "off")),
                toolbar = ToolbarSchema(
                    position = resolvedPosition,
                    style = barStyle,
                    slots = slots,
                    secondarySlots = secondary,
                    showExtensions = showExtensions
                ),
                gestures = GestureSchema(swipes),
                home = HomeLayoutSchema(columns = columns, widgets = widgets),
                sideTab = SideTabSchema(side = side, widthPercent = widthPercent, style = sideStyle)
            )
        }

        /** Keep valid unique slots and always guarantee the address pill, tab count and menu. */
        fun sanitizeSlots(raw: List<String>): List<String> {
            val out = raw.map { it.trim().lowercase() }
                .filter { it in TOOLBAR_SLOT_IDS }
                .distinct()
                .toMutableList()
            if ("address" !in out) out.add(0, "address")
            if ("tab_count" !in out) out.add(out.indexOf("address") + 1, "tab_count")
            if ("menu" !in out) out.add("menu")
            if (out.isEmpty()) return DEFAULT_TOOLBAR_SLOTS
            return out
        }

        private fun readStringList(obj: JSONObject?, key: String): List<String>? {
            if (obj == null || !obj.has(key)) return null
            val arr = obj.optJSONArray(key) ?: return emptyList()
            val out = ArrayList<String>()
            for (i in 0 until arr.length()) {
                val v = arr.optString(i, "").trim()
                if (v.isNotEmpty()) out.add(v)
            }
            return out
        }

        /** Pure Kotlin color parser returning null on invalid input (avoids -1 == #FFFFFFFF collision). */
        fun parseColorOrNull(raw: String?): Int? {
            val s = raw?.trim()?.removePrefix("#") ?: return null
            if (s.isEmpty()) return null
            if (!s.matches(Regex("[0-9a-fA-F]+"))) return null
            return try {
                when (s.length) {
                    6 -> (0xFF000000L or s.toLong(16)).toInt()
                    8 -> s.toLong(16).toInt()
                    else -> null
                }
            } catch (_: Exception) {
                null
            }
        }

        /** Pure Kotlin color parser (works on JVM unit tests too). Accepts #RRGGBB or #AARRGGBB. */
        fun parseColor(raw: String?, fallback: Int): Int = parseColorOrNull(raw) ?: fallback

        private fun paletteToJson(palette: Map<String, String>): JSONObject {
            val o = JSONObject()
            TOKENS.forEach { token -> o.put(token, palette[token] ?: "") }
            return o
        }

        private fun readPalette(obj: JSONObject?, defaults: Map<String, String>): Map<String, String> {
            val out = LinkedHashMap<String, String>()
            TOKENS.forEach { token -> out[token] = defaults[token] ?: "#000000" }
            if (obj == null) return out
            TOKENS.forEach { token ->
                val raw = obj.optString(token, "").trim()
                if (raw.isNotEmpty() && parseColorOrNull(raw) != null) {
                    out[token] = raw
                }
            }
            return out
        }

        private fun choiceOf(raw: String, allowed: Set<String>): String {
            val v = raw.trim().lowercase()
            return if (v in allowed) v else ""
        }
    }
}
