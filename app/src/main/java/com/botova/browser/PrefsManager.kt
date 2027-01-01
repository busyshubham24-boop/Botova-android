package com.botova.browser

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

data class BookmarkItem(val title: String, val url: String, val addedAt: Long)
data class HistoryItem(val title: String, val url: String, val visitedAt: Long)
data class UrlShortcutItem(val title: String, val url: String)
data class DownloadRecord(val fileName: String, val url: String, val downloadId: Long, val addedAt: Long)
data class SavedTabRecord(
    val url: String,
    val title: String,
    val id: String = "",
    val previewFileName: String? = null,
    val pageStatus: String = TabPageStatus.IDLE.storageValue,
    val pendingNavigationUrl: String? = null,
    val hasRecordedPage: Boolean = false,
    val previewUrl: String = "",
    val previewTitle: String = ""
)

data class HomeWidgetItem(
    val id: String,
    val label: String,
    val enabled: Boolean,
    val xFrac: Float,
    val yFrac: Float
)

data class HomeShortcutItem(
    val id: String,
    val title: String,
    val url: String,
    val xFrac: Float,
    val yFrac: Float
)

data class UiProfile(
    val id: String,
    val name: String,
    val themeModeId: String,
    val uiDensityId: String,
    val iconThemeId: String,
    val menuSideId: String,
    val wallpaperId: String,
    val accentId: String,
    val bottomOmnibar: Boolean,
    val showDescriptions: Boolean,
    val motionBlurEnabled: Boolean,
    val showBarNewTabBtn: Boolean,
    val showBarBackBtn: Boolean,
    val showBarReloadBtn: Boolean,
    val showBarHomeBtn: Boolean,
    val showBarBookmarkBtn: Boolean,
    val showBarDevToolsBtn: Boolean,
    val settingsFloatingMode: Boolean,
    val homeWidgetsJson: String,
    val homeShortcutsJson: String,
    val removedSettings: List<String>
)

enum class ThemeMode(val id: String, val label: String) {
    DARK_ONLY("dark", "Dark only"),
    LIGHT_ONLY("light", "Light only"),
    SYSTEM("system", "System");

    companion object {
        fun fromId(id: String?): ThemeMode = values().firstOrNull { it.id == id } ?: DARK_ONLY
    }
}

enum class UiDensity(val id: String, val label: String, val scale: Float) {
    COMPACT("compact", "Compact", 0.84f),
    COMFORTABLE("comfortable", "Comfortable", 1.0f),
    SPACIOUS("spacious", "Spacious", 1.14f);

    companion object {
        fun fromId(id: String?): UiDensity = values().firstOrNull { it.id == id } ?: COMPACT
    }
}

enum class IconTheme(val id: String, val label: String) {
    LINE("line", "Minimal Line"),
    BOLD("bold", "Bold Stroke"),
    DUOTONE("duotone", "Duotone Tint");

    companion object {
        fun fromId(id: String?): IconTheme = values().firstOrNull { it.id == id } ?: LINE
    }
}

enum class MenuSide(val id: String, val label: String) {
    RIGHT("right", "Right side"),
    LEFT("left", "Left side");

    companion object {
        fun fromId(id: String?): MenuSide = values().firstOrNull { it.id == id } ?: RIGHT
    }
}

enum class ShortcutStyle(val id: String, val label: String, val shortLabel: String) {
    PILL("pill", "Horizontal pill", "Pill"),
    TILE("tile", "Compact tile", "Tile"),
    ICON_ONLY("icon", "Icon only", "Icon"),
    WIDE_BAR("wide", "Wide button", "Wide");

    companion object {
        fun fromId(id: String?): ShortcutStyle = values().firstOrNull { it.id == id } ?: PILL
    }
}

object ShortcutPolicy {
    const val MAX_TITLE_LENGTH = 64
    const val MAX_URL_LENGTH = 2048

    fun normalizeUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().take(MAX_URL_LENGTH)
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) trimmed else "https://$trimmed"
    }

    fun sanitizeTitle(rawTitle: String, normalizedUrl: String): String {
        val cleaned = rawTitle
            .map { if (it.code < 0x20 || it.code == 0x7F) ' ' else it }.joinToString("")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(MAX_TITLE_LENGTH)
        return cleaned.ifBlank { displayHost(normalizedUrl).ifBlank { normalizedUrl.take(MAX_TITLE_LENGTH) } }
    }

    fun displayHost(url: String): String {
        val noScheme = url.trim().substringAfter("://", url.trim())
        val authority = noScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        val host = authority.substringBefore(':').lowercase()
        return host.removePrefix("www.")
    }

    fun badgeLetter(title: String, url: String): String {
        val fromTitle = title.trim().firstOrNull { it.isLetterOrDigit() }
        if (fromTitle != null) return fromTitle.uppercase()
        val fromHost = displayHost(url).firstOrNull { it.isLetterOrDigit() }
        return fromHost?.uppercase() ?: "W"
    }

    fun defaultShortcuts(): List<HomeShortcutItem> = listOf(
        HomeShortcutItem("sc_default_github", "GitHub", "https://github.com", 0.22f, 0.65f),
        HomeShortcutItem("sc_default_youtube", "YouTube", "https://www.youtube.com", 0.50f, 0.65f),
        HomeShortcutItem("sc_default_wiki", "Wikipedia", "https://www.wikipedia.org", 0.78f, 0.65f)
    )

    fun gridPositionForIndex(index: Int, style: ShortcutStyle, startY: Float = 0.65f): Pair<Float, Float> {
        val idx = index.coerceAtLeast(0)
        return when (style) {
            ShortcutStyle.WIDE_BAR -> {
                val col = idx % 2
                val row = idx / 2
                val x = if (col == 0) 0.27f else 0.73f
                val y = (startY + row * 0.095f).coerceAtMost(0.92f)
                x to y
            }
            ShortcutStyle.ICON_ONLY -> {
                val col = idx % 4
                val row = idx / 4
                val x = 0.20f + col * 0.20f
                val y = (startY + row * 0.10f).coerceAtMost(0.92f)
                x to y
            }
            ShortcutStyle.PILL -> {
                val col = idx % 3
                val row = idx / 3
                val x = 0.20f + col * 0.30f
                val y = (startY + row * 0.085f).coerceAtMost(0.92f)
                x to y
            }
            ShortcutStyle.TILE -> {
                val col = idx % 3
                val row = idx / 3
                val x = 0.20f + col * 0.30f
                val y = (startY + row * 0.13f).coerceAtMost(0.92f)
                x to y
            }
        }
    }
}

/**
 * Pure, unit-testable Google SSO cross-site session isolation policy.
 * When Google SSO blocking is enabled, signing into a third-party site (like GitHub)
 * via accounts.google.com immediately purges Google's first-party auth cookies once
 * the OAuth redirect completes so Google Search and other tabs stay signed out.
 */
object GoogleSsoIsolationPolicy {
    fun extractHost(rawUrl: String?): String {
        val u = rawUrl?.trim().orEmpty()
        if (u.isEmpty()) return ""
        val noScheme = u.substringAfter("://", u)
        val authority = noScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        return authority.substringBefore(':').lowercase()
    }

    fun isGoogleAuthUrl(rawUrl: String?): Boolean {
        val host = extractHost(rawUrl)
        return host == "accounts.google.com" || host.endsWith(".accounts.google.com")
    }

    fun isGoogleSearchOrPortal(rawUrl: String?): Boolean {
        val host = extractHost(rawUrl)
        return host == "google.com" ||
            host == "www.google.com" ||
            host.endsWith(".google.com") && !isGoogleAuthUrl(rawUrl)
    }

    fun shouldPurgeGoogleAuthCookies(
        blockGoogleSso: Boolean,
        tabVisitedGoogleAuth: Boolean,
        newUrl: String?
    ): Boolean {
        if (!blockGoogleSso || !tabVisitedGoogleAuth) return false
        val host = extractHost(newUrl)
        if (host.isEmpty()) return false
        // Purge as soon as the tab leaves accounts.google.com (either returning to a 3rd-party
        // site like GitHub after OAuth, or navigating to google.com search).
        return !isGoogleAuthUrl(newUrl)
    }

    /**
     * Settled post-OAuth purge check: returns true only once the tab has finished landing on a
     * non-Google destination website (after visiting accounts.google.com), so the third-party
     * site keeps its own first-party session cookie while Google's own auth cookies are cleared.
     */
    fun shouldSchedulePostOAuthPurge(
        isolateGoogleAuth: Boolean,
        tabVisitedGoogleAuth: Boolean,
        settledUrl: String?
    ): Boolean {
        if (!isolateGoogleAuth || !tabVisitedGoogleAuth) return false
        val host = extractHost(settledUrl)
        if (host.isEmpty()) return false
        return !isGoogleAuthUrl(settledUrl) && !isGoogleSearchOrPortal(settledUrl)
    }
}

data class MenuDragSlot(
    val sectionId: String,
    val index: Int,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

data class MenuSectionDropZone(
    val sectionId: String,
    val itemCount: Int,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

object MenuDragLayoutPolicy {
    /**
     * Resolves the closest (sectionId, index) drop target for a dragged menu item center
     * across 2-column Quick Action tiles, full-width rows, section ends, and empty sections.
     */
    fun resolveTargetSlot(
        dragCenterX: Float,
        dragCenterY: Float,
        slots: List<MenuDragSlot>,
        sectionZones: List<MenuSectionDropZone> = emptyList()
    ): Pair<String, Int>? {
        // 1. Direct hit on an existing item slot
        slots.firstOrNull { s ->
            dragCenterX in s.left..s.right && dragCenterY in s.top..s.bottom
        }?.let { return it.sectionId to it.index }

        // 2. Direct hit inside a section container (supports empty sections & appending at end)
        sectionZones.firstOrNull { z ->
            dragCenterX in z.left..z.right && dragCenterY in z.top..z.bottom
        }?.let { zone ->
            val secSlots = slots.filter { it.sectionId == zone.sectionId }
            if (secSlots.isEmpty()) return zone.sectionId to 0
            val last = secSlots.maxByOrNull { it.bottom }
            if (last != null && dragCenterY > last.bottom) {
                return zone.sectionId to zone.itemCount
            }
            val nearestInSec = secSlots.minByOrNull { s ->
                val cx = (s.left + s.right) * 0.5f
                val cy = (s.top + s.bottom) * 0.5f
                val dx = dragCenterX - cx
                val dy = (dragCenterY - cy) * 1.25f
                dx * dx + dy * dy
            }
            if (nearestInSec != null) return nearestInSec.sectionId to nearestInSec.index
        }

        if (slots.isEmpty()) {
            val nearestZone = sectionZones.minByOrNull { z ->
                val cy = (z.top + z.bottom) * 0.5f
                kotlin.math.abs(dragCenterY - cy)
            } ?: return null
            return nearestZone.sectionId to nearestZone.itemCount
        }

        // 3. Nearest slot fallback
        val best = slots.minByOrNull { s ->
            val cx = (s.left + s.right) * 0.5f
            val cy = (s.top + s.bottom) * 0.5f
            val dx = dragCenterX - cx
            val dy = (dragCenterY - cy) * 1.25f
            dx * dx + dy * dy
        } ?: return null
        return best.sectionId to best.index
    }
}

/**
 * Pure, unit-testable layout model for movable Browser Menu items and client-side
 * customizable section titles.
 */
object MenuLayoutPolicy {
    const val SECTION_QUICK = "quick"
    const val SECTION_LIBRARY = "library"
    const val SECTION_TOGGLES = "toggles"
    const val SECTION_TOOLS = "tools"

    val SECTION_IDS = listOf(SECTION_QUICK, SECTION_LIBRARY, SECTION_TOGGLES, SECTION_TOOLS)

    val DEFAULT_SECTION_TITLES = mapOf(
        SECTION_QUICK to "QUICK ACTIONS",
        SECTION_LIBRARY to "LIBRARY",
        SECTION_TOGGLES to "TOGGLES",
        SECTION_TOOLS to "TOOLS"
    )

    val DEFAULT_SECTION_ITEMS = mapOf(
        SECTION_QUICK to listOf("qa_new_tab", "qa_private", "qa_share", "qa_find"),
        SECTION_LIBRARY to listOf("lib_history", "lib_bookmarks", "lib_downloads", "lib_passwords"),
        SECTION_TOGGLES to listOf("tog_shield", "tog_desktop", "tog_dark", "tog_nsfw", "tog_toolbar_pos"),
        SECTION_TOOLS to listOf("tool_devtools", "tool_extensions", "tool_edit_home")
    )

    val ALL_ITEM_KEYS: List<String> = SECTION_IDS.flatMap { DEFAULT_SECTION_ITEMS[it].orEmpty() }

    fun normalizeLayout(raw: Map<String, List<String>>): LinkedHashMap<String, MutableList<String>> {
        val out = linkedMapOf<String, MutableList<String>>()
        val seen = HashSet<String>()
        SECTION_IDS.forEach { sec ->
            val list = mutableListOf<String>()
            raw[sec].orEmpty().forEach { key ->
                if (key in ALL_ITEM_KEYS && seen.add(key)) {
                    list.add(key)
                }
            }
            out[sec] = list
        }
        // Ensure no valid menu item is ever lost
        SECTION_IDS.forEach { sec ->
            DEFAULT_SECTION_ITEMS[sec].orEmpty().forEach { key ->
                if (seen.add(key)) {
                    out[sec]!!.add(key)
                }
            }
        }
        return out
    }

    fun moveItem(
        layout: Map<String, List<String>>,
        itemKey: String,
        targetSection: String,
        targetIndex: Int? = null
    ): LinkedHashMap<String, MutableList<String>> {
        val normalized = normalizeLayout(layout)
        if (itemKey !in ALL_ITEM_KEYS || targetSection !in SECTION_IDS) return normalized
        SECTION_IDS.forEach { sec -> normalized[sec]?.remove(itemKey) }
        val dest = normalized[targetSection]!!
        val idx = (targetIndex ?: dest.size).coerceIn(0, dest.size)
        dest.add(idx, itemKey)
        return normalized
    }

    fun sanitizeSectionTitle(raw: String, sectionId: String): String {
        val cleaned = raw
            .map { if (it.code < 0x20 || it.code == 0x7F) ' ' else it }
            .joinToString("")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(32)
        return cleaned.ifBlank { DEFAULT_SECTION_TITLES[sectionId] ?: sectionId.uppercase() }
    }
}

enum class WallpaperOption(
    val id: String,
    val label: String,
    val drawableRes: Int,
    val isLightWallpaper: Boolean = false
) {
    OBSIDIAN_DUSK("obsidian_dusk", "Obsidian", R.drawable.wp_obsidian_dusk, false),
    COBALT_HORIZON("cobalt_horizon", "Cobalt", R.drawable.wp_cobalt_horizon, false),
    EMERALD_MIST("emerald_mist", "Forest", R.drawable.wp_emerald_mist, false),
    CRIMSON_EMBER("crimson_ember", "Crimson", R.drawable.wp_crimson_ember, false),
    NORDIC_FROST("nordic_frost", "Nordic", R.drawable.wp_nordic_frost, false),
    MIDNIGHT_COPPER("midnight_copper", "Copper", R.drawable.wp_midnight_copper, false),
    PURE_VOID("pure_void", "Matte Black", R.drawable.wp_pure_void, false),
    WARM_SAND("warm_sand", "Warm Sand", R.drawable.wp_warm_sand, true),
    ALABASTER_PAPER("alabaster_paper", "Alabaster", R.drawable.wp_alabaster_paper, true),
    ARCTIC_DAWN("arctic_dawn", "Arctic", R.drawable.wp_arctic_dawn, true),
    CUSTOM("custom", "Custom", R.drawable.wp_obsidian_dusk, false);

    companion object {
        fun fromId(id: String?): WallpaperOption = values().firstOrNull { it.id == id } ?: OBSIDIAN_DUSK
    }
}

enum class AccentOption(val id: String, val label: String, val hex: Int, val softHex: Int) {
    INDIGO("indigo", "Indigo", Color.parseColor("#6366F1"), Color.parseColor("#246366F1")),
    OCEAN("cyan", "Ocean", Color.parseColor("#0EA5E9"), Color.parseColor("#240EA5E9")),
    PINE("emerald", "Pine", Color.parseColor("#10B981"), Color.parseColor("#2410B981")),
    CRIMSON("crimson", "Crimson", Color.parseColor("#E11D48"), Color.parseColor("#24E11D48")),
    AMBER("amber", "Amber", Color.parseColor("#D97706"), Color.parseColor("#24D97706")),
    COPPER("copper", "Copper", Color.parseColor("#D97757"), Color.parseColor("#24D97757")),
    VIOLET("violet", "Violet", Color.parseColor("#8B5CF6"), Color.parseColor("#248B5CF6")),
    GRAPHITE("silver", "Graphite", Color.parseColor("#94A3B8"), Color.parseColor("#2494A3B8"));

    companion object {
        fun fromId(id: String?): AccentOption = values().firstOrNull { it.id == id } ?: INDIGO
    }
}

enum class AppIconOption(val id: String, val label: String, val aliasName: String, val mipmapRes: Int) {
    OBSIDIAN("obsidian", "Slate", "com.botova.browser.IconObsidian", R.mipmap.ic_launcher_obsidian),
    COBALT("cobalt", "Cobalt", "com.botova.browser.IconCobalt", R.mipmap.ic_launcher_cobalt),
    EMERALD("emerald", "Forest", "com.botova.browser.IconEmerald", R.mipmap.ic_launcher_emerald),
    CRIMSON("crimson", "Crimson", "com.botova.browser.IconCrimson", R.mipmap.ic_launcher_crimson),
    FROST("frost", "Ivory", "com.botova.browser.IconFrost", R.mipmap.ic_launcher_frost),
    AMBER("amber", "Amber", "com.botova.browser.IconAmber", R.mipmap.ic_launcher_amber),
    COPPER("copper", "Copper", "com.botova.browser.IconCopper", R.mipmap.ic_launcher_copper),
    MONO("mono", "Mono", "com.botova.browser.IconMono", R.mipmap.ic_launcher_mono);

    companion object {
        fun fromId(id: String?): AppIconOption = values().firstOrNull { it.id == id } ?: OBSIDIAN
    }
}

enum class SearchEngine(val id: String, val label: String, val queryUrl: String) {
    GOOGLE("google", "Google", "https://www.google.com/search?q="),
    DUCKDUCKGO("ddg", "DuckDuckGo", "https://duckduckgo.com/?q="),
    BRAVE("brave", "Brave", "https://search.brave.com/search?q="),
    STARTPAGE("startpage", "Startpage", "https://www.startpage.com/sp/search?query="),
    BING("bing", "Bing", "https://www.bing.com/search?q="),
    ECOSIA("ecosia", "Ecosia", "https://www.ecosia.org/search?q="),
    QWANT("qwant", "Qwant", "https://www.qwant.com/?q="),
    KAGI("kagi", "Kagi", "https://kagi.com/search?q="),
    MOJEEK("mojeek", "Mojeek", "https://www.mojeek.com/search?q="),
    YAHOO("yahoo", "Yahoo", "https://search.yahoo.com/search?p="),
    CUSTOM("custom", "Custom", "");

    companion object {
        fun fromId(id: String?): SearchEngine = values().firstOrNull { it.id == id } ?: GOOGLE
    }
}

data class BrowserPreset(
    val id: String,
    val title: String,
    val subtitle: String,
    val iconKind: String,
    val tags: List<String>
)


enum class NotificationPosition(val id: String, val label: String) {
    TOP_RIGHT("top_right", "Top right"),
    TOP_CENTER("top_center", "Top center"),
    TOP_LEFT("top_left", "Top left"),
    BOTTOM_RIGHT("bottom_right", "Bottom right"),
    BOTTOM_CENTER("bottom_center", "Bottom center"),
    BOTTOM_LEFT("bottom_left", "Bottom left");
    companion object {
        fun fromId(id: String?) = values().firstOrNull { it.id == id } ?: TOP_RIGHT
    }
}

enum class NotificationOrigin(val id: String, val label: String) {
    SLIDE_RIGHT("slide_right", "Slide from right"),
    SLIDE_LEFT("slide_left", "Slide from left"),
    SLIDE_TOP("slide_top", "Drop from top"),
    SLIDE_BOTTOM("slide_bottom", "Rise from bottom"),
    FADE_SCALE("fade_scale", "Pop & fade");
    companion object {
        fun fromId(id: String?) = values().firstOrNull { it.id == id } ?: SLIDE_RIGHT
    }
}

class PrefsManager(private val appContext: Context) {
    private val prefs: SharedPreferences =
        appContext.applicationContext.getSharedPreferences("botova_prefs_v2", Context.MODE_PRIVATE)
    private val bookmarkIndexLock = Any()

    // Navigation delegates can emit several location/title updates for one page load.
    // Serialize and coalesce history writes off the UI thread instead of parsing and
    // rewriting the full 300-entry history JSON for every redirect.
    private val historyWriteLock = Any()
    private val historyIoLock = Any()
    private val historyWriteExecutor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "botova-history-writer").apply { isDaemon = true }
    }
    private val pendingHistoryWrites = LinkedHashMap<String, HistoryItem>()
    private var historyWriteScheduled = false
    @Volatile private var historyWriteGeneration = 0L
    @Volatile private var cachedBookmarksRaw: String? = null
    @Volatile private var cachedBookmarkUrls: Set<String> = emptySet()

    init {
        // Earlier builds enabled the Google sign-in blocker and password-form capture by default.
        // Turn both off once during upgrade; users can explicitly opt back in from Settings.
        if (!prefs.getBoolean("compatibility_privacy_migration_2026_12", false)) {
            prefs.edit()
                .putBoolean("block_google_sso", false)
                .putBoolean("password_auto_save", false)
                .putBoolean("compatibility_privacy_migration_2026_12", true)
                .apply()
        }
        if (!prefs.getBoolean("v31_sso_and_widgets_migration", false)) {
            prefs.edit()
                .putBoolean("block_google_sso", false)
                .putBoolean("isolate_google_auth_to_site", false)
                .putBoolean("v31_sso_and_widgets_migration", true)
                .apply()
        }
    }

    companion object {
        const val WIDGET_CLOCK = "clock"
        const val WIDGET_STATS = "stats"
        const val WIDGET_SEARCH = "search"
        const val WIDGET_ENGINE = "engine"
        const val WIDGET_ACTIONS = "actions"
        const val WIDGET_DESIGN = "design"
        const val WIDGET_ADD_SHORTCUT = "add_shortcut"
        const val WIDGET_EDIT_LAYOUT = "edit_layout"
        const val WIDGET_BOOKMARKS = "bookmarks"
        const val WIDGET_MEDIA = "media"
        const val WIDGET_SHIELD = "shield"

        val BUILTIN_PRESETS = listOf(
            BrowserPreset(
                id = "everyday",
                title = "Everyday browsing",
                subtitle = "Fast, clean browsing with ads blocked.",
                iconKind = "home",
                tags = listOf("Ad blocker", "Bottom bar", "Compact")
            ),
            BrowserPreset(
                id = "privacy",
                title = "Strict privacy",
                subtitle = "Blocks trackers and opens a fresh tab on restart.",
                iconKind = "shield",
                tags = listOf("DuckDuckGo", "HTTPS only", "New tab on start")
            ),
            BrowserPreset(
                id = "developer",
                title = "Web development",
                subtitle = "Pins developer tools and reload to the bar.",
                iconKind = "code",
                tags = listOf("DevTools pinned", "Compact UI", "Brave Search")
            ),
            BrowserPreset(
                id = "reading",
                title = "Focus & reading",
                subtitle = "Minimal home screen with saved site shortcuts.",
                iconKind = "bookmark",
                tags = listOf("Minimal home", "Shortcuts", "Ad blocker")
            ),
            BrowserPreset(
                id = "family",
                title = "Clean browsing",
                subtitle = "Strong ad & tracker shield with HTTPS-only upgrades and fresh tabs on restart.",
                iconKind = "shield",
                tags = listOf("Ad blocker", "HTTPS only", "Fresh start")
            )
        )

        fun defaultHomeWidgets(): List<HomeWidgetItem> = listOf(
            HomeWidgetItem(WIDGET_CLOCK, "Clock & date", true, 0.50f, 0.16f),
            HomeWidgetItem(WIDGET_STATS, "Privacy stats", false, 0.50f, 0.24f),
            HomeWidgetItem(WIDGET_SEARCH, "Search bar", true, 0.50f, 0.33f),
            HomeWidgetItem(WIDGET_ENGINE, "Engine switcher", false, 0.50f, 0.42f),
            HomeWidgetItem(WIDGET_DESIGN, "Design", false, 0.22f, 0.50f),
            HomeWidgetItem(WIDGET_ADD_SHORTCUT, "Add shortcut", false, 0.52f, 0.50f),
            HomeWidgetItem(WIDGET_EDIT_LAYOUT, "Edit home", false, 0.80f, 0.50f),
            HomeWidgetItem(WIDGET_MEDIA, "Media player", false, 0.50f, 0.78f),
            HomeWidgetItem(WIDGET_SHIELD, "Shield status", false, 0.50f, 0.88f)
        )
    }

    // Onboarding & Preset
    var onboardingCompleted: Boolean
        get() = prefs.getBoolean("onboarding_done_v2", false)
        set(v) = prefs.edit().putBoolean("onboarding_done_v2", v).apply()

    var selectedPresetId: String
        get() = prefs.getString("selected_preset", "everyday") ?: "everyday"
        set(v) = prefs.edit().putString("selected_preset", v).apply()

    var clockUse24Hour: Boolean
        get() = prefs.getBoolean("clock_use_24h", true)
        set(v) = prefs.edit().putBoolean("clock_use_24h", v).apply()

    var autoCheckUpdates: Boolean
        get() = prefs.getBoolean("auto_check_updates", true)
        set(v) = prefs.edit().putBoolean("auto_check_updates", v).apply()

    var autoInstallUpdates: Boolean
        get() = prefs.getBoolean("auto_install_updates", false)
        set(v) = prefs.edit().putBoolean("auto_install_updates", v).apply()

    var lastUpdateCheckMs: Long
        get() = prefs.getLong("last_update_check_ms", 0L)
        set(v) = prefs.edit().putLong("last_update_check_ms", v).apply()

    var lastUpdateCheckLocalDay: String?
        get() = prefs.getString("last_update_check_local_day", null)
        set(value) {
            val editor = prefs.edit()
            if (value.isNullOrBlank()) editor.remove("last_update_check_local_day")
            else editor.putString("last_update_check_local_day", value)
            editor.commit()
        }

    /**
     * Claims today's check before network I/O but does not mark it complete yet.
     * A stale in-progress claim (process death / force-stop) can be retried after 15 minutes.
     */
    @Synchronized
    fun beginDailyUpdateCheck(dayKey: String, nowMs: Long): Boolean {
        if (!autoCheckUpdates || dayKey.isBlank()) return false
        if (prefs.getString("last_update_check_local_day", null) == dayKey) return false

        val inProgressDay = prefs.getString("update_check_in_progress_day", null)
        val startedAt = prefs.getLong("update_check_started_at_ms", 0L)
        val retryWindowMs = 15L * 60L * 1000L
        if (inProgressDay == dayKey && startedAt > 0L &&
            nowMs >= startedAt && nowMs - startedAt < retryWindowMs
        ) return false

        // Migrate the previous timestamp cadence. Old versions recorded the timestamp
        // before networking, so treat a same-day legacy timestamp as already checked.
        if (prefs.getString("last_update_check_local_day", null).isNullOrBlank()) {
            val legacyCheck = prefs.getLong("last_update_check_ms", 0L)
            if (legacyCheck > 0L && UpdateSchedulePolicy.localDayKey(legacyCheck) == dayKey) {
                prefs.edit().putString("last_update_check_local_day", dayKey).commit()
                return false
            }
        }

        return prefs.edit()
            .putString("update_check_in_progress_day", dayKey)
            .putLong("update_check_started_at_ms", nowMs)
            .commit()
    }

    @Synchronized
    fun isDailyUpdateCheckInProgress(dayKey: String, nowMs: Long): Boolean {
        if (prefs.getString("update_check_in_progress_day", null) != dayKey) return false
        val startedAt = prefs.getLong("update_check_started_at_ms", 0L)
        return startedAt > 0L && nowMs >= startedAt && nowMs - startedAt < 15L * 60L * 1000L
    }

    @Synchronized
    fun completeDailyUpdateCheck(dayKey: String, completedAtMs: Long): Boolean {
        if (prefs.getString("update_check_in_progress_day", null) != dayKey) return false
        return prefs.edit()
            .putString("last_update_check_local_day", dayKey)
            .putLong("last_update_check_ms", completedAtMs)
            .remove("update_check_in_progress_day")
            .remove("update_check_started_at_ms")
            .commit()
    }

    var pendingUpdateReleaseJson: String?
        get() = prefs.getString("pending_update_release_json", null)
        set(value) {
            val editor = prefs.edit()
            if (value.isNullOrBlank()) editor.remove("pending_update_release_json")
            else editor.putString("pending_update_release_json", value)
            editor.commit()
        }

    @Synchronized
    fun getOrCreateUpdateRolloutCohortId(): String {
        val existing = prefs.getString("update_rollout_cohort_id", null)
        if (!existing.isNullOrBlank()) return existing
        val created = UUID.randomUUID().toString()
        prefs.edit().putString("update_rollout_cohort_id", created).commit()
        return created
    }

    var shortcutStyle: ShortcutStyle
        get() = ShortcutStyle.fromId(prefs.getString("home_shortcut_style", ShortcutStyle.PILL.id))
        set(v) = prefs.edit().putString("home_shortcut_style", v.id).apply()

    var showHomeShortcutPill: Boolean
        get() = prefs.getBoolean("show_home_shortcut_pill", true)
        set(v) = prefs.edit().putBoolean("show_home_shortcut_pill", v).apply()

    var cookiePolicy: CookiePolicy
        get() = CookiePolicy.fromId(prefs.getString("cookie_policy_v1", null) ?: CookiePolicy.defaultForPreset(selectedPresetId).id)
        set(v) = prefs.edit().putString("cookie_policy_v1", v.id).apply()

    fun getCookieCompatHosts(): Set<String> =
        prefs.getStringSet("cookie_compat_hosts", emptySet())?.toSet() ?: emptySet()

    fun isCookieCompatHost(host: String): Boolean {
        val key = CookieStorageHelper.normalizeHost(host)
        return key.isNotEmpty() && getCookieCompatHosts().contains(key)
    }

    fun setCookieCompatHost(host: String, enabled: Boolean) {
        val key = CookieStorageHelper.normalizeHost(host)
        if (key.isEmpty()) return
        val set = getCookieCompatHosts().toMutableSet()
        if (enabled) set.add(key) else set.remove(key)
        prefs.edit().putStringSet("cookie_compat_hosts", set).apply()
    }

    fun clearCookieCompatHosts() {
        prefs.edit().remove("cookie_compat_hosts").apply()
    }

    fun applyPreset(presetId: String) {
        selectedPresetId = presetId
        cookiePolicy = CookiePolicy.defaultForPreset(presetId)
        when (presetId) {
            "privacy" -> {
                adBlockEnabled = true
                blockGoogleSso = false
                stripTrackingParams = true
                httpsOnly = true
                dohEnabled = true
                dohPresetId = DohPreset.QUAD9.id
                echEnabled = true
                webrtcLeakProtection = true
                autoHibernateTabs = true
                nsfwFilterEnabled = false
                newTabOnRestart = true
                searchEngine = SearchEngine.DUCKDUCKGO
                showHomeStats = false
                setHomeWidgetEnabled(WIDGET_STATS, false)
                showBarDevToolsBtn = false
                uiDensity = UiDensity.COMPACT
            }
            "developer" -> {
                adBlockEnabled = true
                blockGoogleSso = false
                stripTrackingParams = true
                httpsOnly = false
                autoHibernateTabs = false
                nsfwFilterEnabled = false
                newTabOnRestart = false
                searchEngine = SearchEngine.BRAVE
                showBarDevToolsBtn = true
                showBarReloadBtn = true
                showHomeStats = false
                setHomeWidgetEnabled(WIDGET_STATS, false)
                uiDensity = UiDensity.COMPACT
            }
            "reading" -> {
                adBlockEnabled = true
                blockGoogleSso = false
                stripTrackingParams = true
                httpsOnly = true
                autoHibernateTabs = true
                nsfwFilterEnabled = false
                newTabOnRestart = false
                searchEngine = SearchEngine.DUCKDUCKGO
                showHomeStats = false
                setHomeWidgetEnabled(WIDGET_STATS, false)
                showUrlShortcuts = true
                showBarDevToolsBtn = false
                showBarBookmarkBtn = true
                uiDensity = UiDensity.COMFORTABLE
            }
            "family" -> {
                adBlockEnabled = true
                blockGoogleSso = false
                stripTrackingParams = true
                httpsOnly = true
                dohEnabled = true
                dohPresetId = DohPreset.QUAD9.id
                echEnabled = true
                webrtcLeakProtection = true
                autoHibernateTabs = true
                nsfwFilterEnabled = false
                newTabOnRestart = true
                searchEngine = SearchEngine.DUCKDUCKGO
                showHomeStats = false
                setHomeWidgetEnabled(WIDGET_STATS, false)
                showBarDevToolsBtn = false
                uiDensity = UiDensity.COMPACT
            }
            else -> { // everyday
                adBlockEnabled = true
                blockGoogleSso = false
                stripTrackingParams = true
                httpsOnly = true
                autoHibernateTabs = true
                nsfwFilterEnabled = false
                newTabOnRestart = false
                searchEngine = SearchEngine.GOOGLE
                showHomeStats = false
                setHomeWidgetEnabled(WIDGET_STATS, false)
                showBarNewTabBtn = true
                showBarDevToolsBtn = false
                uiDensity = UiDensity.COMPACT
            }
        }
        syncCurrentToActiveProfile()
    }

    // Privacy & Shield
    var adBlockEnabled: Boolean
        get() = prefs.getBoolean("ad_block", true)
        set(v) = prefs.edit().putBoolean("ad_block", v).apply()

    var blockGoogleSso: Boolean
        get() = prefs.getBoolean("block_google_sso", false)
        set(v) = prefs.edit().putBoolean("block_google_sso", v).apply()

    /** Keep user logged into 3rd-party sites signed into with Google, while purging Google's own session cookies afterward. */
    var isolateGoogleAuthToSite: Boolean
        get() = prefs.getBoolean("isolate_google_auth_to_site", false)
        set(v) = prefs.edit().putBoolean("isolate_google_auth_to_site", v).apply()

    var stripTrackingParams: Boolean
        get() = prefs.getBoolean("strip_params", true)
        set(v) = prefs.edit().putBoolean("strip_params", v).apply()

    var httpsOnly: Boolean
        get() = prefs.getBoolean("https_only", true)
        set(v) = prefs.edit().putBoolean("https_only", v).apply()

    var nsfwFilterEnabled: Boolean
        get() = prefs.getBoolean("nsfw_filter", false)
        set(v) = prefs.edit().putBoolean("nsfw_filter", v).apply()

    var jsEnabled: Boolean
        get() = prefs.getBoolean("js_enabled", true)
        set(v) = prefs.edit().putBoolean("js_enabled", v).apply()

    var fingerprintProtection: Boolean
        get() = prefs.getBoolean("fingerprint_protection", FingerprintProtectionPolicy.DEFAULT_ENABLED)
        set(v) = prefs.edit().putBoolean("fingerprint_protection", v).apply()

    var desktopMode: Boolean
        get() = prefs.getBoolean("desktop_mode", false)
        set(v) = prefs.edit().putBoolean("desktop_mode", v).apply()

    var forcedDark: Boolean
        get() = prefs.getBoolean("forced_dark", false)
        set(v) = prefs.edit().putBoolean("forced_dark", v).apply()

    var autoHibernateTabs: Boolean
        get() = prefs.getBoolean("auto_hibernate", true)
        set(v) = prefs.edit().putBoolean("auto_hibernate", v).apply()

    var newTabOnRestart: Boolean
        get() = prefs.getBoolean("new_tab_on_restart", false)
        set(v) = prefs.edit().putBoolean("new_tab_on_restart", v).apply()

    // Animations & Visual Effects
    var motionBlurEnabled: Boolean
        get() = prefs.getBoolean("motion_blur_enabled", false)
        set(v) = prefs.edit().putBoolean("motion_blur_enabled", v).apply()

    /** Glass styling is a global visual mode, independent of UI profile presets. */
    var glassModeEnabled: Boolean
        get() = prefs.getBoolean("glass_mode_enabled", false)
        set(v) = prefs.edit().putBoolean("glass_mode_enabled", v).apply()

    // Appearance & Layout
    var themeMode: ThemeMode
        get() = ThemeMode.fromId(prefs.getString("theme_mode", ThemeMode.DARK_ONLY.id))
        set(v) = prefs.edit().putString("theme_mode", v.id).apply()

    fun isEffectiveLightMode(context: Context): Boolean {
        return when (themeMode) {
            ThemeMode.LIGHT_ONLY -> true
            ThemeMode.DARK_ONLY -> false
            ThemeMode.SYSTEM -> {
                val mask = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                mask != Configuration.UI_MODE_NIGHT_YES
            }
        }
    }

    var uiDensity: UiDensity
        get() = UiDensity.fromId(prefs.getString("ui_density", UiDensity.COMPACT.id))
        set(v) = prefs.edit().putString("ui_density", v.id).apply()

    var showDescriptions: Boolean
        get() = prefs.getBoolean("show_descriptions", true)
        set(v) = prefs.edit().putBoolean("show_descriptions", v).apply()

    var iconTheme: IconTheme
        get() = IconTheme.fromId(prefs.getString("icon_theme", IconTheme.LINE.id))
        set(v) = prefs.edit().putString("icon_theme", v.id).apply()

    var menuSide: MenuSide
        get() = MenuSide.fromId(prefs.getString("menu_side", MenuSide.RIGHT.id))
        set(v) = prefs.edit().putString("menu_side", v.id).apply()

    var wallpaper: WallpaperOption
        get() = WallpaperOption.fromId(prefs.getString("wallpaper", WallpaperOption.OBSIDIAN_DUSK.id))
        set(v) = prefs.edit().putString("wallpaper", v.id).apply()

    fun customWallpaperFile(): File = File(appContext.filesDir, "custom_wallpaper.jpg")

    fun hasCustomWallpaper(): Boolean {
        val f = customWallpaperFile()
        return f.exists() && f.length() > 128
    }

    var accent: AccentOption
        get() = AccentOption.fromId(prefs.getString("accent", AccentOption.INDIGO.id))
        set(v) = prefs.edit().putString("accent", v.id).apply()

    // ==================== RUNTIME UI PACKS ====================
    var uiThemeSpecId: String
        get() = prefs.getString("ui_theme_spec_id", UiThemeSpec.ID_MINIMAL) ?: UiThemeSpec.ID_MINIMAL
        set(v) = prefs.edit().putString("ui_theme_spec_id", v).apply()

    var uiThemeSpecJson: String
        get() = prefs.getString("ui_theme_spec_json", "") ?: ""
        set(v) = prefs.edit().putString("ui_theme_spec_json", v).apply()

    /** Compact 4-button Browser Menu (v3). */
    var compactMenu: Boolean
        get() = prefs.getBoolean("compact_menu_v3", true)
        set(v) = prefs.edit().putBoolean("compact_menu_v3", v).apply()

    /** Compact 4-button Settings launcher (v3). */
    var compactSettings: Boolean
        get() = prefs.getBoolean("compact_settings_v3", true)
        set(v) = prefs.edit().putBoolean("compact_settings_v3", v).apply()

    // ==================== SAFE MODE / LAYOUT RECOVERY ====================
    var layoutSafeMode: Boolean
        get() = prefs.getBoolean("ui_layout_safe_mode", false)
        set(v) = prefs.edit().putBoolean("ui_layout_safe_mode", v).apply()

    var layoutSafeModeReason: String
        get() = prefs.getString("ui_layout_safe_reason", "") ?: ""
        set(v) = prefs.edit().putString("ui_layout_safe_reason", v).apply()

    /** Hard-coded fallback. Never reads custom JSON, so it works even when a saved pack is corrupt. */
    fun enterLayoutSafeMode(reason: String = "") {
        layoutSafeMode = true
        layoutSafeModeReason = reason.take(180)
        prefs.edit()
            .putString("ui_theme_spec_id", UiThemeSpec.ID_SAFE)
            .putBoolean("bottom_omnibar", true)
            .putBoolean("compact_menu_v3", true)
            .putBoolean("compact_settings_v3", true)
            .putBoolean("settings_floating_mode", false)
            .putBoolean("show_descriptions", true)
            .putBoolean("bar_btn_devtools", false)
            .putBoolean("bar_btn_back", false)
            .putBoolean("bar_btn_reload", false)
            .putBoolean("bar_btn_home", false)
            .putBoolean("bar_btn_bookmark", false)
            .putBoolean("bar_btn_newtab", false)
            .apply()
    }

    fun activeUiThemeSpec(): UiThemeSpec {
        if (layoutSafeMode) return UiThemeSpec.SAFE_MODE
        val id = uiThemeSpecId
        if (id == UiThemeSpec.ID_SAFE) return UiThemeSpec.SAFE_MODE
        if (id == UiThemeSpec.ID_CUSTOM) {
            val parsed = try { UiThemeSpec.fromJson(uiThemeSpecJson) } catch (_: Exception) { null }
            if (parsed == null) {
                enterLayoutSafeMode("Saved custom layout could not be read")
                return UiThemeSpec.SAFE_MODE
            }
            return parsed
        }
        // Old "security" id maps to the Developer mode so saved settings never break.
        val resolved = if (id == "security") UiThemeSpec.ID_DEVELOPER else id
        return UiThemeSpec.builtin(resolved) ?: UiThemeSpec.SAFE_MODE
    }

    fun applyUiThemePreset(id: String) {
        val spec = UiThemeSpec.builtin(id) ?: return
        layoutSafeMode = false
        layoutSafeModeReason = ""
        uiThemeSpecId = spec.id
        applyUiThemeLayout(spec)
    }

    /** Strict: rejects any schema-invalid pack so a broken layout can never be saved. */
    fun applyCustomUiThemeSpec(raw: String): UiThemeSpec? {
        val validation = LayoutSchema.validate(raw)
        if (!validation.ok) return null
        val spec = try { UiThemeSpec.fromJson(raw) } catch (_: Exception) { null } ?: return null
        return try {
            uiThemeSpecJson = spec.toJsonString()
            uiThemeSpecId = UiThemeSpec.ID_CUSTOM
            layoutSafeMode = false
            layoutSafeModeReason = ""
            applyUiThemeLayout(spec)
            spec
        } catch (_: Exception) {
            enterLayoutSafeMode("Custom layout could not be applied")
            null
        }
    }

    fun resetUiThemeSpec() {
        layoutSafeMode = false
        layoutSafeModeReason = ""
        uiThemeSpecId = UiThemeSpec.ID_MINIMAL
        uiThemeSpecJson = ""
        applyUiThemeLayout(UiThemeSpec.MINIMAL)
    }

    private fun applyUiThemeLayout(spec: UiThemeSpec) {
        try {
            when (spec.toolbarPosition) {
                "top" -> bottomOmnibar = false
                "bottom" -> bottomOmnibar = true
            }
            when (spec.toolbar.position) {
                "top" -> bottomOmnibar = false
                "bottom" -> bottomOmnibar = true
            }
            when (spec.menuStyle) {
                "compact" -> compactMenu = true
                "classic" -> compactMenu = false
            }
            when (spec.settingsStyle) {
                "compact" -> compactSettings = true
                "classic" -> compactSettings = false
            }
            when (spec.showDescriptions) {
                "on" -> showDescriptions = true
                "off" -> showDescriptions = false
            }
            when (spec.pinDevTools) {
                "on" -> showBarDevToolsBtn = true
                "off" -> showBarDevToolsBtn = false
            }
        } catch (_: Exception) {
            enterLayoutSafeMode("Layout settings failed to apply")
        }
    }

    var appIcon: AppIconOption
        get() = AppIconOption.fromId(prefs.getString("app_icon", AppIconOption.OBSIDIAN.id))
        set(v) = prefs.edit().putString("app_icon", v.id).apply()

    var bottomOmnibar: Boolean
        get() = prefs.getBoolean("bottom_omnibar", true)
        set(v) = prefs.edit().putBoolean("bottom_omnibar", v).apply()

    var lockHiddenToolbar: Boolean
        get() = prefs.getBoolean("lock_hidden_toolbar", true)
        set(v) = prefs.edit().putBoolean("lock_hidden_toolbar", v).apply()

    var showHomeStats: Boolean
        get() = prefs.getBoolean("show_home_stats", true)
        set(v) {
            prefs.edit().putBoolean("show_home_stats", v).apply()
            setHomeWidgetEnabled(WIDGET_STATS, v)
        }

    var showUrlShortcuts: Boolean
        get() = prefs.getBoolean("show_url_shortcuts", true)
        set(v) = prefs.edit().putBoolean("show_url_shortcuts", v).apply()

    // Toolbar Buttons
    var showBarNewTabBtn: Boolean
        get() = prefs.getBoolean("bar_btn_newtab", true)
        set(v) = prefs.edit().putBoolean("bar_btn_newtab", v).apply()

    var showBarBackBtn: Boolean
        get() = prefs.getBoolean("bar_btn_back", false)
        set(v) = prefs.edit().putBoolean("bar_btn_back", v).apply()

    var showBarReloadBtn: Boolean
        get() = prefs.getBoolean("bar_btn_reload", false)
        set(v) = prefs.edit().putBoolean("bar_btn_reload", v).apply()

    var showBarDevToolsBtn: Boolean
        get() = prefs.getBoolean("bar_btn_devtools", false)
        set(v) = prefs.edit().putBoolean("bar_btn_devtools", v).apply()

    var showBarHomeBtn: Boolean
        get() = prefs.getBoolean("bar_btn_home", false)
        set(v) = prefs.edit().putBoolean("bar_btn_home", v).apply()

    var showBarBookmarkBtn: Boolean
        get() = prefs.getBoolean("bar_btn_bookmark", false)
        set(v) = prefs.edit().putBoolean("bar_btn_bookmark", v).apply()

    // Floating restore button
    var barDotX: Float
        get() = prefs.getFloat("bar_dot_x", -1f)
        set(v) = prefs.edit().putFloat("bar_dot_x", v).apply()

    var barDotY: Float
        get() = prefs.getFloat("bar_dot_y", -1f)
        set(v) = prefs.edit().putFloat("bar_dot_y", v).apply()

    var barDotOpacity: Int
        get() = prefs.getInt("bar_dot_opacity", 80).coerceIn(10, 100)
        set(v) = prefs.edit().putInt("bar_dot_opacity", v.coerceIn(10, 100)).apply()

    // In-app notifications
    var notificationsEnabled: Boolean
        get() = prefs.getBoolean("notices_enabled", true)
        set(v) = prefs.edit().putBoolean("notices_enabled", v).apply()

    var notificationOpacity: Int
        get() = prefs.getInt("notices_opacity", 95).coerceIn(10, 100)
        set(v) = prefs.edit().putInt("notices_opacity", v.coerceIn(10, 100)).apply()

    // Floating / Resizable Settings Window State
    var settingsFloatingMode: Boolean
        get() = prefs.getBoolean("settings_floating_mode", false)
        set(v) = prefs.edit().putBoolean("settings_floating_mode", v).apply()

    var settingsFloatX: Float
        get() = prefs.getFloat("settings_float_x", -1f)
        set(v) = prefs.edit().putFloat("settings_float_x", v).apply()

    var settingsFloatY: Float
        get() = prefs.getFloat("settings_float_y", -1f)
        set(v) = prefs.edit().putFloat("settings_float_y", v).apply()

    var settingsFloatW: Int
        get() = prefs.getInt("settings_float_w", -1)
        set(v) = prefs.edit().putInt("settings_float_w", v).apply()

    var settingsFloatH: Int
        get() = prefs.getInt("settings_float_h", -1)
        set(v) = prefs.edit().putInt("settings_float_h", v).apply()

    // Saved custom positions for floating panels (Menu, Tabs)
    fun getPanelPos(key: String): Pair<Float, Float>? {
        val x = prefs.getFloat("panel_pos_${key}_x", -1f)
        val y = prefs.getFloat("panel_pos_${key}_y", -1f)
        return if (x >= 0f && y >= 0f) (x to y) else null
    }

    fun setPanelPos(key: String, x: Float, y: Float) {
        prefs.edit()
            .putFloat("panel_pos_${key}_x", x)
            .putFloat("panel_pos_${key}_y", y)
            .apply()
    }

    fun clearPanelPos(key: String) {
        prefs.edit()
            .remove("panel_pos_${key}_x")
            .remove("panel_pos_${key}_y")
            .apply()
    }

    // ==================== FREE-FORM HOME SCREEN WIDGETS & SHORTCUTS ====================
    fun getHomeWidgets(): MutableList<HomeWidgetItem> {
        val raw = prefs.getString("home_widgets_v24_json", null)
        if (raw.isNullOrBlank()) {
            val defaults = defaultHomeWidgets().toMutableList()
            saveHomeWidgets(defaults)
            return defaults
        }
        val parsed = mutableListOf<HomeWidgetItem>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                parsed.add(
                    HomeWidgetItem(
                        id = o.optString("id"),
                        label = o.optString("label"),
                        enabled = o.optBoolean("enabled", true),
                        xFrac = o.optDouble("x", 0.5).toFloat().coerceIn(0.04f, 0.96f),
                        yFrac = o.optDouble("y", 0.3).toFloat().coerceIn(0.04f, 0.94f)
                    )
                )
            }
        } catch (_: Exception) {}
        val defaults = defaultHomeWidgets()
        defaults.forEach { def ->
            if (parsed.none { it.id == def.id }) parsed.add(def)
        }
        return parsed
    }

    fun saveHomeWidgets(list: List<HomeWidgetItem>) {
        val arr = JSONArray()
        list.forEach { w ->
            arr.put(
                JSONObject()
                    .put("id", w.id)
                    .put("label", w.label)
                    .put("enabled", w.enabled)
                    .put("x", w.xFrac.toDouble())
                    .put("y", w.yFrac.toDouble())
            )
        }
        prefs.edit().putString("home_widgets_v24_json", arr.toString()).apply()
    }

    fun setHomeWidgetEnabled(widgetId: String, enabled: Boolean) {
        val list = getHomeWidgets()
        val idx = list.indexOfFirst { it.id == widgetId }
        if (idx >= 0) {
            val cur = list[idx]
            val def = defaultHomeWidgets().find { it.id == widgetId }
            val safeX = if (cur.xFrac < 0.08f || cur.xFrac > 0.92f) (def?.xFrac ?: 0.50f) else cur.xFrac
            val safeY = if (cur.yFrac < 0.08f || cur.yFrac > 0.90f) (def?.yFrac ?: 0.27f) else cur.yFrac
            list[idx] = cur.copy(enabled = enabled, xFrac = safeX, yFrac = safeY)
            saveHomeWidgets(list)
        }
    }

    fun setHomeWidgetPos(widgetId: String, xFrac: Float, yFrac: Float) {
        val list = getHomeWidgets()
        val idx = list.indexOfFirst { it.id == widgetId }
        if (idx >= 0) {
            list[idx] = list[idx].copy(
                xFrac = xFrac.coerceIn(0.04f, 0.96f),
                yFrac = yFrac.coerceIn(0.04f, 0.94f)
            )
            saveHomeWidgets(list)
        }
    }

    fun getHomeShortcuts(): MutableList<HomeShortcutItem> {
        val raw = prefs.getString("home_shortcuts_v24_json", null)
        if (raw == null) {
            // Migrate legacy url_shortcuts_json once, or seed crisp starter shortcuts on fresh install
            val legacy = getUrlShortcuts()
            val migrated = if (legacy.isNotEmpty()) {
                legacy.mapIndexed { idx, sc ->
                    val (xf, yf) = ShortcutPolicy.gridPositionForIndex(idx, shortcutStyle, 0.65f)
                    HomeShortcutItem(
                        id = "sc_${idx}_${UUID.randomUUID().toString().take(6)}",
                        title = ShortcutPolicy.sanitizeTitle(sc.title, sc.url),
                        url = ShortcutPolicy.normalizeUrl(sc.url),
                        xFrac = xf,
                        yFrac = yf
                    )
                }.toMutableList()
            } else {
                ShortcutPolicy.defaultShortcuts().toMutableList()
            }
            saveHomeShortcuts(migrated)
            return migrated
        }
        val out = mutableListOf<HomeShortcutItem>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    HomeShortcutItem(
                        id = o.optString("id").ifBlank { UUID.randomUUID().toString().take(8) },
                        title = o.optString("t"),
                        url = o.optString("u"),
                        xFrac = o.optDouble("x", 0.5).toFloat().coerceIn(0.08f, 0.92f),
                        yFrac = o.optDouble("y", 0.68).toFloat().coerceIn(0.06f, 0.92f)
                    )
                )
            }
        } catch (_: Exception) {}
        return out
    }

    fun saveHomeShortcuts(list: List<HomeShortcutItem>) {
        val arr = JSONArray()
        list.take(24).forEach { sc ->
            arr.put(
                JSONObject()
                    .put("id", sc.id)
                    .put("t", sc.title)
                    .put("u", sc.url)
                    .put("x", sc.xFrac.toDouble())
                    .put("y", sc.yFrac.toDouble())
            )
        }
        prefs.edit().putString("home_shortcuts_v24_json", arr.toString()).apply()
    }

    fun addHomeShortcut(title: String, rawUrl: String): HomeShortcutItem {
        val url = ShortcutPolicy.normalizeUrl(rawUrl)
        val cleanTitle = ShortcutPolicy.sanitizeTitle(title, url)
        val list = getHomeShortcuts()
        val (xf, yf) = ShortcutPolicy.gridPositionForIndex(list.size, shortcutStyle, 0.65f)
        val item = HomeShortcutItem(
            id = "sc_${UUID.randomUUID().toString().take(8)}",
            title = cleanTitle,
            url = url,
            xFrac = xf,
            yFrac = yf
        )
        list.add(item)
        saveHomeShortcuts(list)
        return item
    }

    fun removeHomeShortcutById(id: String) {
        val list = getHomeShortcuts()
        list.removeAll { it.id == id }
        saveHomeShortcuts(list)
    }

    fun setHomeShortcutPos(id: String, xFrac: Float, yFrac: Float) {
        val list = getHomeShortcuts()
        val idx = list.indexOfFirst { it.id == id }
        if (idx >= 0) {
            list[idx] = list[idx].copy(
                xFrac = xFrac.coerceIn(0.08f, 0.92f),
                yFrac = yFrac.coerceIn(0.06f, 0.92f)
            )
            saveHomeShortcuts(list)
        }
    }

    fun tidyHomeLayout() {
        val widgets = getHomeWidgets()
        var y = 0.12f
        val orderedIds = listOf(WIDGET_CLOCK, WIDGET_STATS, WIDGET_SEARCH, WIDGET_ENGINE, WIDGET_DESIGN, WIDGET_ADD_SHORTCUT, WIDGET_EDIT_LAYOUT, WIDGET_SHIELD)
        val updatedW = widgets.map { w ->
            if (!w.enabled) w
            else {
                val rank = orderedIds.indexOf(w.id).let { if (it < 0) 5 else it }
                val step = when (w.id) {
                    WIDGET_CLOCK -> 0.13f
                    WIDGET_STATS -> 0.12f
                    WIDGET_SEARCH -> 0.11f
                    WIDGET_ACTIONS -> 0.10f
                    else -> 0.10f
                }
                val placed = w.copy(xFrac = 0.50f, yFrac = (y + rank * 0.001f).coerceAtMost(0.86f))
                y += step
                placed
            }
        }
        saveHomeWidgets(updatedW)

        val shortcuts = getHomeShortcuts()
        val startY = (y + 0.05f).coerceIn(0.32f, 0.72f)
        val style = shortcutStyle
        val updatedS = shortcuts.mapIndexed { idx, sc ->
            val (nx, ny) = ShortcutPolicy.gridPositionForIndex(idx, style, startY)
            sc.copy(xFrac = nx, yFrac = ny)
        }
        saveHomeShortcuts(updatedS)
    }

    /** Repositions only shortcuts for the active ShortcutStyle without wiping custom dragged widget positions. */
    fun tidyShortcutsOnly() {
        val shortcuts = getHomeShortcuts()
        val style = shortcutStyle
        val startY = shortcuts.minOfOrNull { it.yFrac }?.coerceIn(0.45f, 0.72f) ?: 0.65f
        val updatedS = shortcuts.mapIndexed { idx, sc ->
            val (nx, ny) = ShortcutPolicy.gridPositionForIndex(idx, style, startY)
            sc.copy(xFrac = nx, yFrac = ny)
        }
        saveHomeShortcuts(updatedS)
    }

    /** Internal cold-launch counter for silent periodic cache maintenance. */
    fun incrementLaunchCount(): Int {
        val next = prefs.getInt("internal_launch_count", 0) + 1
        prefs.edit().putInt("internal_launch_count", next).apply()
        return next
    }

    fun resetAllLayoutPositions() {
        val ed = prefs.edit()
        listOf("menu", "settings", "tabs").forEach { k ->
            ed.remove("panel_pos_${k}_x").remove("panel_pos_${k}_y")
        }
        ed.remove("settings_float_x")
            .remove("settings_float_y")
            .remove("settings_float_w")
            .remove("settings_float_h")
        ed.apply()
        saveHomeWidgets(defaultHomeWidgets())
        val style = shortcutStyle
        val shortcuts = getHomeShortcuts().mapIndexed { idx, sc ->
            val (nx, ny) = ShortcutPolicy.gridPositionForIndex(idx, style, 0.64f)
            sc.copy(xFrac = nx, yFrac = ny)
        }
        saveHomeShortcuts(shortcuts)
    }

    // ==================== REMOVED SETTINGS ====================
    fun getRemovedSettings(): MutableSet<String> {
        return (prefs.getStringSet("removed_settings_keys", emptySet()) ?: emptySet()).toMutableSet()
    }

    fun isSettingRemoved(key: String): Boolean {
        return getRemovedSettings().contains(key)
    }

    fun removeSetting(key: String) {
        val set = getRemovedSettings()
        set.add(key)
        prefs.edit().putStringSet("removed_settings_keys", set).apply()
    }

    fun restoreSetting(key: String) {
        val set = getRemovedSettings()
        set.remove(key)
        prefs.edit().putStringSet("removed_settings_keys", set).apply()
    }

    fun restoreAllSettings() {
        prefs.edit().putStringSet("removed_settings_keys", emptySet()).apply()
    }

    // ==================== MULTIPLE CUSTOMIZABLE UI PROFILES ====================
    fun getActiveUiProfileId(): String {
        ensureDefaultProfiles()
        return prefs.getString("active_ui_profile_id", "default") ?: "default"
    }

    private fun ensureDefaultProfiles() {
        if (prefs.contains("ui_profiles_v24_json")) return
        val curWidgets = prefs.getString("home_widgets_v24_json", null) ?: run {
            saveHomeWidgets(defaultHomeWidgets())
            prefs.getString("home_widgets_v24_json", "[]") ?: "[]"
        }
        val curShortcuts = prefs.getString("home_shortcuts_v24_json", "[]") ?: "[]"
        val minimalWidgets = JSONArray().apply {
            defaultHomeWidgets().forEach { w ->
                put(
                    JSONObject()
                        .put("id", w.id)
                        .put("label", w.label)
                        .put("enabled", w.id == WIDGET_SEARCH)
                        .put("x", 0.5)
                        .put("y", if (w.id == WIDGET_SEARCH) 0.44 else w.yFrac.toDouble())
                )
            }
        }.toString()

        val starter = listOf(
            UiProfile(
                id = "default",
                name = "Default",
                themeModeId = themeMode.id,
                uiDensityId = uiDensity.id,
                iconThemeId = iconTheme.id,
                menuSideId = menuSide.id,
                wallpaperId = wallpaper.id,
                accentId = accent.id,
                bottomOmnibar = bottomOmnibar,
                showDescriptions = showDescriptions,
                motionBlurEnabled = motionBlurEnabled,
                showBarNewTabBtn = showBarNewTabBtn,
                showBarBackBtn = showBarBackBtn,
                showBarReloadBtn = showBarReloadBtn,
                showBarHomeBtn = showBarHomeBtn,
                showBarBookmarkBtn = showBarBookmarkBtn,
                showBarDevToolsBtn = showBarDevToolsBtn,
                settingsFloatingMode = settingsFloatingMode,
                homeWidgetsJson = curWidgets,
                homeShortcutsJson = curShortcuts,
                removedSettings = getRemovedSettings().toList()
            ),
            UiProfile(
                id = "minimal",
                name = "Minimal",
                themeModeId = ThemeMode.DARK_ONLY.id,
                uiDensityId = UiDensity.COMPACT.id,
                iconThemeId = IconTheme.LINE.id,
                menuSideId = MenuSide.RIGHT.id,
                wallpaperId = WallpaperOption.PURE_VOID.id,
                accentId = AccentOption.GRAPHITE.id,
                bottomOmnibar = true,
                showDescriptions = false,
                motionBlurEnabled = false,
                showBarNewTabBtn = true,
                showBarBackBtn = false,
                showBarReloadBtn = false,
                showBarHomeBtn = false,
                showBarBookmarkBtn = false,
                showBarDevToolsBtn = false,
                settingsFloatingMode = false,
                homeWidgetsJson = minimalWidgets,
                homeShortcutsJson = prefs.getString("home_shortcuts_v24_json", "[]") ?: "[]",
                removedSettings = emptyList()
            ),
            UiProfile(
                id = "studio",
                name = "Studio",
                themeModeId = ThemeMode.DARK_ONLY.id,
                uiDensityId = UiDensity.COMFORTABLE.id,
                iconThemeId = IconTheme.DUOTONE.id,
                menuSideId = MenuSide.RIGHT.id,
                wallpaperId = WallpaperOption.COBALT_HORIZON.id,
                accentId = AccentOption.OCEAN.id,
                bottomOmnibar = true,
                showDescriptions = true,
                motionBlurEnabled = true,
                showBarNewTabBtn = true,
                showBarBackBtn = true,
                showBarReloadBtn = true,
                showBarHomeBtn = true,
                showBarBookmarkBtn = true,
                showBarDevToolsBtn = true,
                settingsFloatingMode = true,
                homeWidgetsJson = curWidgets,
                homeShortcutsJson = curShortcuts,
                removedSettings = emptyList()
            )
        )
        saveUiProfiles(starter)
        prefs.edit().putString("active_ui_profile_id", "default").apply()
    }

    fun getUiProfiles(): MutableList<UiProfile> {
        ensureDefaultProfiles()
        val raw = prefs.getString("ui_profiles_v24_json", "[]") ?: "[]"
        val out = mutableListOf<UiProfile>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val remArr = o.optJSONArray("removed")
                val remList = mutableListOf<String>()
                if (remArr != null) {
                    for (j in 0 until remArr.length()) remList.add(remArr.optString(j))
                }
                out.add(
                    UiProfile(
                        id = o.optString("id"),
                        name = o.optString("name"),
                        themeModeId = o.optString("themeMode", ThemeMode.DARK_ONLY.id),
                        uiDensityId = o.optString("uiDensity", UiDensity.COMPACT.id),
                        iconThemeId = o.optString("iconTheme", IconTheme.LINE.id),
                        menuSideId = o.optString("menuSide", MenuSide.RIGHT.id),
                        wallpaperId = o.optString("wallpaper", WallpaperOption.OBSIDIAN_DUSK.id),
                        accentId = o.optString("accent", AccentOption.INDIGO.id),
                        bottomOmnibar = o.optBoolean("bottomOmnibar", true),
                        showDescriptions = o.optBoolean("showDescriptions", true),
                        motionBlurEnabled = o.optBoolean("motionBlur", false),
                        showBarNewTabBtn = o.optBoolean("barNewTab", true),
                        showBarBackBtn = o.optBoolean("barBack", false),
                        showBarReloadBtn = o.optBoolean("barReload", false),
                        showBarHomeBtn = o.optBoolean("barHome", false),
                        showBarBookmarkBtn = o.optBoolean("barBookmark", false),
                        showBarDevToolsBtn = o.optBoolean("barDevTools", false),
                        settingsFloatingMode = o.optBoolean("settingsFloating", false),
                        homeWidgetsJson = o.optString("homeWidgets", ""),
                        homeShortcutsJson = o.optString("homeShortcuts", "[]"),
                        removedSettings = remList
                    )
                )
            }
        } catch (_: Exception) {}
        return out
    }

    private fun saveUiProfiles(list: List<UiProfile>) {
        val arr = JSONArray()
        list.forEach { p ->
            val remArr = JSONArray()
            p.removedSettings.forEach { remArr.put(it) }
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("themeMode", p.themeModeId)
                    .put("uiDensity", p.uiDensityId)
                    .put("iconTheme", p.iconThemeId)
                    .put("menuSide", p.menuSideId)
                    .put("wallpaper", p.wallpaperId)
                    .put("accent", p.accentId)
                    .put("bottomOmnibar", p.bottomOmnibar)
                    .put("showDescriptions", p.showDescriptions)
                    .put("motionBlur", p.motionBlurEnabled)
                    .put("barNewTab", p.showBarNewTabBtn)
                    .put("barBack", p.showBarBackBtn)
                    .put("barReload", p.showBarReloadBtn)
                    .put("barHome", p.showBarHomeBtn)
                    .put("barBookmark", p.showBarBookmarkBtn)
                    .put("barDevTools", p.showBarDevToolsBtn)
                    .put("settingsFloating", p.settingsFloatingMode)
                    .put("homeWidgets", p.homeWidgetsJson)
                    .put("homeShortcuts", p.homeShortcutsJson)
                    .put("removed", remArr)
            )
        }
        prefs.edit().putString("ui_profiles_v24_json", arr.toString()).apply()
    }

    private fun snapshotCurrentAsProfile(id: String, name: String): UiProfile {
        return UiProfile(
            id = id,
            name = name,
            themeModeId = themeMode.id,
            uiDensityId = uiDensity.id,
            iconThemeId = iconTheme.id,
            menuSideId = menuSide.id,
            wallpaperId = wallpaper.id,
            accentId = accent.id,
            bottomOmnibar = bottomOmnibar,
            showDescriptions = showDescriptions,
            motionBlurEnabled = motionBlurEnabled,
            showBarNewTabBtn = showBarNewTabBtn,
            showBarBackBtn = showBarBackBtn,
            showBarReloadBtn = showBarReloadBtn,
            showBarHomeBtn = showBarHomeBtn,
            showBarBookmarkBtn = showBarBookmarkBtn,
            showBarDevToolsBtn = showBarDevToolsBtn,
            settingsFloatingMode = settingsFloatingMode,
            homeWidgetsJson = prefs.getString("home_widgets_v24_json", "") ?: "",
            homeShortcutsJson = prefs.getString("home_shortcuts_v24_json", "[]") ?: "[]",
            removedSettings = getRemovedSettings().toList()
        )
    }

    fun syncCurrentToActiveProfile() {
        val activeId = getActiveUiProfileId()
        val list = getUiProfiles()
        val idx = list.indexOfFirst { it.id == activeId }
        if (idx >= 0) {
            list[idx] = snapshotCurrentAsProfile(activeId, list[idx].name)
            saveUiProfiles(list)
        }
    }

    fun createUiProfile(name: String, cloneCurrent: Boolean = true): UiProfile {
        val list = getUiProfiles()
        val newId = "prof_${UUID.randomUUID().toString().take(8)}"
        val profile = if (cloneCurrent) {
            snapshotCurrentAsProfile(newId, name.ifBlank { "Profile ${list.size + 1}" })
        } else {
            val defaultW = JSONArray().apply {
                defaultHomeWidgets().forEach { w ->
                    put(
                        JSONObject()
                            .put("id", w.id)
                            .put("label", w.label)
                            .put("enabled", w.enabled)
                            .put("x", w.xFrac.toDouble())
                            .put("y", w.yFrac.toDouble())
                    )
                }
            }.toString()
            UiProfile(
                id = newId,
                name = name.ifBlank { "Profile ${list.size + 1}" },
                themeModeId = ThemeMode.DARK_ONLY.id,
                uiDensityId = UiDensity.COMPACT.id,
                iconThemeId = IconTheme.LINE.id,
                menuSideId = MenuSide.RIGHT.id,
                wallpaperId = WallpaperOption.OBSIDIAN_DUSK.id,
                accentId = AccentOption.INDIGO.id,
                bottomOmnibar = true,
                showDescriptions = true,
                motionBlurEnabled = false,
                showBarNewTabBtn = true,
                showBarBackBtn = false,
                showBarReloadBtn = false,
                showBarHomeBtn = false,
                showBarBookmarkBtn = false,
                showBarDevToolsBtn = false,
                settingsFloatingMode = false,
                homeWidgetsJson = defaultW,
                homeShortcutsJson = "[]",
                removedSettings = emptyList()
            )
        }
        list.add(profile)
        saveUiProfiles(list)
        return profile
    }

    fun renameUiProfile(id: String, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        val list = getUiProfiles()
        val idx = list.indexOfFirst { it.id == id }
        if (idx >= 0) {
            list[idx] = list[idx].copy(name = trimmed)
            saveUiProfiles(list)
        }
    }

    fun deleteUiProfile(id: String): Boolean {
        val list = getUiProfiles()
        if (list.size <= 1) return false
        val removed = list.removeAll { it.id == id }
        if (!removed) return false
        saveUiProfiles(list)
        if (getActiveUiProfileId() == id) {
            switchToUiProfile(list.first().id)
        }
        return true
    }

    fun switchToUiProfile(id: String): UiProfile? {
        // Save current profile changes before switching away
        syncCurrentToActiveProfile()
        val list = getUiProfiles()
        val target = list.firstOrNull { it.id == id } ?: return null
        prefs.edit().putString("active_ui_profile_id", target.id).apply()

        themeMode = ThemeMode.fromId(target.themeModeId)
        uiDensity = UiDensity.fromId(target.uiDensityId)
        iconTheme = IconTheme.fromId(target.iconThemeId)
        menuSide = MenuSide.fromId(target.menuSideId)
        wallpaper = WallpaperOption.fromId(target.wallpaperId)
        accent = AccentOption.fromId(target.accentId)
        bottomOmnibar = target.bottomOmnibar
        showDescriptions = target.showDescriptions
        motionBlurEnabled = target.motionBlurEnabled
        showBarNewTabBtn = target.showBarNewTabBtn
        showBarBackBtn = target.showBarBackBtn
        showBarReloadBtn = target.showBarReloadBtn
        showBarHomeBtn = target.showBarHomeBtn
        showBarBookmarkBtn = target.showBarBookmarkBtn
        showBarDevToolsBtn = target.showBarDevToolsBtn
        settingsFloatingMode = target.settingsFloatingMode

        if (target.homeWidgetsJson.isNotBlank()) {
            prefs.edit().putString("home_widgets_v24_json", target.homeWidgetsJson).apply()
        }
        // Keep user home shortcuts shared across profile switches so they never vanish.
        prefs.edit()
            .putStringSet("removed_settings_keys", target.removedSettings.toSet())
            .apply()
        return target
    }

    var extensionsUnlocked: Boolean
        get() = prefs.getBoolean("extensions_unlocked", true)
        set(v) = prefs.edit().putBoolean("extensions_unlocked", v).apply()

    var searchEngine: SearchEngine
        get() = SearchEngine.fromId(prefs.getString("search_engine", SearchEngine.GOOGLE.id))
        set(v) {
            prefs.edit()
                .putString("search_engine", v.id)
                .apply {
                    if (v != SearchEngine.CUSTOM) {
                        putString("active_search_provider_id", v.id)
                    }
                }
                .apply()
            BotovaSearchWidgetProvider.updateAll(appContext)
        }

    var customSearchUrl: String
        get() = prefs.getString("custom_search_url", "https://duckduckgo.com/?q=") ?: "https://duckduckgo.com/?q="
        set(v) = prefs.edit().putString("custom_search_url", v.trim()).apply()

    /** Opt-in remote search suggestions. Off (local-only) by default to protect partial queries. */
    var searchSuggestionsEnabled: Boolean
        get() = prefs.getBoolean("search_suggestions_enabled", false)
        set(v) = prefs.edit().putBoolean("search_suggestions_enabled", v).apply()

    var disabledSearchProviderIds: Set<String>
        get() = prefs.getStringSet("disabled_search_providers", emptySet())?.toSet() ?: emptySet()
        set(v) = prefs.edit().putStringSet("disabled_search_providers", v.toSet()).apply()

    var customSearchProviders: List<SearchProvider>
        get() {
            val raw = prefs.getString("custom_search_providers_v1", null)
            if (raw != null) {
                return SearchProviderRegistry.deserializeCustomProviders(raw)
            }
            // Seamless one-time migration from legacy single custom_search_url when user selected CUSTOM.
            val legacy = prefs.getString("custom_search_url", null)?.trim()
            if (!legacy.isNullOrBlank() &&
                prefs.getString("search_engine", null) == SearchEngine.CUSTOM.id &&
                SearchProviderRegistry.isValidHttpsTemplate(legacy)
            ) {
                val migrated = SearchProviderRegistry.newCustomProvider(
                    name = "Custom Search",
                    template = legacy,
                    existingId = "custom_legacy"
                )
                if (migrated != null) return listOf(migrated)
            }
            return emptyList()
        }
        set(list) {
            val serialized = SearchProviderRegistry.serializeCustomProviders(list)
            prefs.edit().putString("custom_search_providers_v1", serialized).apply()
            BotovaSearchWidgetProvider.updateAll(appContext)
        }

    var activeSearchProviderId: String
        get() {
            val explicit = prefs.getString("active_search_provider_id", null)
            if (!explicit.isNullOrBlank()) return explicit
            return prefs.getString("search_engine", SearchProviderRegistry.DEFAULT_PROVIDER_ID)
                ?: SearchProviderRegistry.DEFAULT_PROVIDER_ID
        }
        set(id) {
            val builtIn = SearchEngine.values().firstOrNull { it.id == id && it != SearchEngine.CUSTOM }
            val editor = prefs.edit().putString("active_search_provider_id", id)
            if (builtIn != null) {
                editor.putString("search_engine", builtIn.id)
            } else {
                editor.putString("search_engine", SearchEngine.CUSTOM.id)
            }
            editor.apply()
            BotovaSearchWidgetProvider.updateAll(appContext)
        }

    val activeSearchProvider: SearchProvider
        get() = SearchProviderRegistry.resolveActive(
            activeId = activeSearchProviderId,
            customProviders = customSearchProviders,
            disabledBuiltInIds = disabledSearchProviderIds
        )

    fun enabledSearchProviders(): List<SearchProvider> = SearchProviderRegistry.allProviders(
        customProviders = customSearchProviders,
        disabledBuiltInIds = disabledSearchProviderIds,
        includeDisabled = false
    )

    fun saveCustomSearchProvider(provider: SearchProvider, makeActive: Boolean = false) {
        val current = customSearchProviders.toMutableList()
        val idx = current.indexOfFirst { it.id == provider.id }
        if (idx >= 0) current[idx] = provider else current.add(provider)
        customSearchProviders = current
        if (makeActive) {
            activeSearchProviderId = provider.id
        }
    }

    fun deleteCustomSearchProvider(providerId: String) {
        val remaining = customSearchProviders.filterNot { it.id == providerId }
        customSearchProviders = remaining
        if (activeSearchProviderId == providerId) {
            val fallback = enabledSearchProviders().firstOrNull()?.id ?: SearchProviderRegistry.DEFAULT_PROVIDER_ID
            activeSearchProviderId = fallback
        }
    }

    fun setBuiltInSearchProviderEnabled(providerId: String, enabled: Boolean): Boolean {
        val currentDisabled = disabledSearchProviderIds.toMutableSet()
        if (enabled) {
            currentDisabled.remove(providerId)
            disabledSearchProviderIds = currentDisabled
            return true
        }
        // Keep at least one enabled provider overall.
        val enabledAfter = SearchProviderRegistry.allProviders(
            customProviders = customSearchProviders,
            disabledBuiltInIds = currentDisabled + providerId,
            includeDisabled = false
        )
        if (enabledAfter.isEmpty() || (enabledAfter.size == 1 && enabledAfter.first().id == providerId)) {
            return false
        }
        currentDisabled.add(providerId)
        disabledSearchProviderIds = currentDisabled
        if (activeSearchProviderId == providerId) {
            activeSearchProviderId = enabledAfter.first().id
        }
        return true
    }

    fun resolveRawSearchUrl(rawQuery: String): String? {
        return SearchUrlBuilder.buildUrl(
            provider = activeSearchProvider,
            rawQuery = rawQuery,
            enforceSafeSearch = nsfwFilterEnabled
        )
    }

    fun resolveSearchUrl(encodedQuery: String): String {
        val active = activeSearchProvider
        val url = if (active.isCustom) {
            SearchUrlBuilder.resolve(SearchEngine.CUSTOM, active.queryTemplate, encodedQuery)
        } else {
            SearchUrlBuilder.resolve(searchEngine, customSearchUrl, encodedQuery)
        }
        return if (nsfwFilterEnabled) NsfwFilter.enforceSafeSearch(url) else url
    }

    // Network privacy: native GeckoView DoH/TRR, ECH, and WebRTC leak protection
    var dohEnabled: Boolean
        get() = prefs.getBoolean("doh_enabled", false)
        set(v) = prefs.edit().putBoolean("doh_enabled", v).apply()

    var dohPresetId: String
        get() = prefs.getString("doh_preset", DohPreset.QUAD9.id) ?: DohPreset.QUAD9.id
        set(v) = prefs.edit().putString("doh_preset", DohPreset.fromId(v).id).apply()

    var dohCustomUrl: String
        get() = prefs.getString("doh_custom_url", "") ?: ""
        set(v) = prefs.edit().putString("doh_custom_url", v.trim()).apply()

    var nextDnsProfileId: String
        get() = prefs.getString("nextdns_profile_id", "") ?: ""
        set(v) = prefs.edit().putString("nextdns_profile_id", v.trim()).apply()

    var dohFallbackToSystem: Boolean
        get() = prefs.getBoolean("doh_fallback_to_system", false)
        set(v) = prefs.edit().putBoolean("doh_fallback_to_system", v).apply()

    var echEnabled: Boolean
        get() = prefs.getBoolean("ech_enabled", true)
        set(v) = prefs.edit().putBoolean("ech_enabled", v).apply()

    var webrtcLeakProtection: Boolean
        get() = prefs.getBoolean("webrtc_leak_protection", true)
        set(v) = prefs.edit().putBoolean("webrtc_leak_protection", v).apply()

    fun resolveDohConfig(): ResolvedDohConfig = NetworkPrivacyPolicy.resolve(
        enabled = dohEnabled,
        presetId = dohPresetId,
        customUrl = dohCustomUrl,
        nextDnsProfileId = nextDnsProfileId,
        fallbackToSystem = dohFallbackToSystem
    )

    // Filter list sync
    var repoAdAwayEnabled: Boolean
        get() = prefs.getBoolean("repo_adaway", true)
        set(v) = prefs.edit().putBoolean("repo_adaway", v).apply()

    var repoEasyListEnabled: Boolean
        get() = prefs.getBoolean("repo_easylist", true)
        set(v) = prefs.edit().putBoolean("repo_easylist", v).apply()

    var repoEasyPrivacyEnabled: Boolean
        get() = prefs.getBoolean("repo_easyprivacy", true)
        set(v) = prefs.edit().putBoolean("repo_easyprivacy", v).apply()

    var repoOisdEnabled: Boolean
        get() = prefs.getBoolean("repo_oisd", true)
        set(v) = prefs.edit().putBoolean("repo_oisd", v).apply()

    var lastExtensionUpdateCheckMs: Long
        get() = prefs.getLong("last_ext_update_check_ms", 0L)
        set(v) = prefs.edit().putLong("last_ext_update_check_ms", v).apply()

    @Synchronized
    fun getExtensionMeta(guid: String): Pair<String, String>? {
        val raw = prefs.getString("extension_meta_json", null) ?: return null
        return try {
            val obj = JSONObject(raw).optJSONObject(guid.trim().lowercase()) ?: return null
            val label = obj.optString("l", "")
            val version = obj.optString("v", "")
            if (label.isEmpty()) null else label to version
        } catch (_: Exception) {
            null
        }
    }

    @Synchronized
    fun setExtensionMeta(guid: String, label: String, version: String) {
        val key = guid.trim().lowercase()
        if (key.isEmpty()) return
        val raw = prefs.getString("extension_meta_json", null)
        val root = try {
            if (raw.isNullOrBlank()) JSONObject() else JSONObject(raw)
        } catch (_: Exception) {
            JSONObject()
        }
        try {
            root.put(key, JSONObject().put("l", label).put("v", version))
            prefs.edit().putString("extension_meta_json", root.toString()).apply()
        } catch (_: Exception) {}
    }

    var repoAnudeepEnabled: Boolean
        get() = prefs.getBoolean("repo_anudeep", true)
        set(v) = prefs.edit().putBoolean("repo_anudeep", v).apply()

    var repoStevenBlackEnabled: Boolean
        get() = prefs.getBoolean("repo_stevenblack", false)
        set(v) = prefs.edit().putBoolean("repo_stevenblack", v).apply()

    var customRepoUrl: String
        get() = prefs.getString("custom_repo_url", "") ?: ""
        set(v) = prefs.edit().putString("custom_repo_url", v.trim()).apply()

    var lastAdSyncTimeMs: Long
        get() = prefs.getLong("last_ad_sync_ms", 0L)
        set(v) = prefs.edit().putLong("last_ad_sync_ms", v).apply()

    var totalBlockedCount: Long
        get() = prefs.getLong("total_blocked_count", 0L)
        set(v) = prefs.edit().putLong("total_blocked_count", v).apply()

    fun incrementBlocked() {
        prefs.edit().putLong("total_blocked_count", totalBlockedCount + 1L).apply()
    }

    fun getEtag(key: String): String? = prefs.getString("etag_$key", null)
    fun setEtag(key: String, value: String?) {
        prefs.edit().putString("etag_$key", value).apply()
    }

    fun getPausedHosts(): MutableSet<String> {
        return (prefs.getStringSet("paused_hosts", emptySet()) ?: emptySet()).toMutableSet()
    }

    fun isHostPaused(host: String): Boolean {
        val key = host.lowercase().trim()
        if (key.isEmpty()) return false
        return prefs.getStringSet("paused_hosts", emptySet())?.contains(key) == true
    }

    fun setHostPaused(host: String, paused: Boolean) {
        val set = getPausedHosts()
        val key = host.lowercase().trim()
        if (key.isEmpty()) return
        if (paused) set.add(key) else set.remove(key)
        prefs.edit().putStringSet("paused_hosts", set).apply()
    }

    // Session tab persistence (non-private tabs)
    fun saveSessionTabs(records: List<SavedTabRecord>, activeIndex: Int) {
        val capped = records.take(SessionRestorePolicy.MAX_SAVED_TABS)
        val safeActive = if (capped.isEmpty()) 0 else activeIndex.coerceIn(0, capped.lastIndex)
        val arr = JSONArray()
        capped.forEach {
            arr.put(
                JSONObject()
                    .put("u", it.url)
                    .put("t", it.title)
                    .put("id", it.id)
                    .put("preview", it.previewFileName)
                    .put("status", it.pageStatus)
                    .put("pending", it.pendingNavigationUrl)
                    .put("recorded", it.hasRecordedPage)
                    .put("previewUrl", it.previewUrl)
                    .put("previewTitle", it.previewTitle)
            )
        }
        prefs.edit()
            .putString("saved_session_tabs", arr.toString())
            .putInt("saved_session_active_idx", safeActive)
            .apply()
    }

    fun getSavedSessionTabs(): Pair<List<SavedTabRecord>, Int> {
        val raw = prefs.getString("saved_session_tabs", "[]") ?: "[]"
        val activeIdx = prefs.getInt("saved_session_active_idx", 0)
        val out = mutableListOf<SavedTabRecord>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    SavedTabRecord(
                        url = o.optString("u"),
                        title = o.optString("t"),
                        id = o.optString("id", ""),
                        previewFileName = o.optString("preview").takeIf { it.isNotBlank() },
                        pageStatus = o.optString("status", TabPageStatus.IDLE.storageValue),
                        pendingNavigationUrl = o.optString("pending").takeIf { it.isNotBlank() },
                        hasRecordedPage = o.optBoolean("recorded", false),
                        previewUrl = o.optString("previewUrl", ""),
                        previewTitle = o.optString("previewTitle", "")
                    )
                )
            }
        } catch (_: Exception) {}
        return out to activeIdx
    }

    fun clearSavedSessionTabs() {
        prefs.edit().remove("saved_session_tabs").remove("saved_session_active_idx").apply()
    }

    // Legacy shortcut accessors (kept for compatibility, mirrored with HomeShortcuts)
    fun getUrlShortcuts(): MutableList<UrlShortcutItem> {
        val raw = prefs.getString("url_shortcuts_json", "[]") ?: "[]"
        val out = mutableListOf<UrlShortcutItem>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(UrlShortcutItem(o.optString("t"), o.optString("u")))
            }
        } catch (_: Exception) {}
        return out
    }

    fun addUrlShortcut(title: String, rawUrl: String) {
        addHomeShortcut(title, rawUrl)
    }

    fun removeUrlShortcut(url: String) {
        val list = getHomeShortcuts()
        list.removeAll { it.url == url }
        saveHomeShortcuts(list)
    }

    fun getBookmarks(): MutableList<BookmarkItem> {
        val raw = prefs.getString("bookmarks_json", "[]") ?: "[]"
        val out = mutableListOf<BookmarkItem>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(BookmarkItem(o.optString("t"), o.optString("u"), o.optLong("a")))
            }
        } catch (_: Exception) {}
        return out
    }

    fun toggleBookmark(title: String, url: String): Boolean {
        val list = getBookmarks()
        val existing = list.indexOfFirst { it.url == url }
        val added: Boolean
        if (existing >= 0) {
            list.removeAt(existing)
            added = false
        } else {
            list.add(0, BookmarkItem(title.ifBlank { url }, url, System.currentTimeMillis()))
            added = true
        }
        saveBookmarks(list)
        return added
    }

    fun isBookmarked(url: String): Boolean {
        if (url.isBlank()) return false
        val raw = prefs.getString("bookmarks_json", "[]") ?: "[]"
        if (raw != cachedBookmarksRaw) {
            synchronized(bookmarkIndexLock) {
                if (raw != cachedBookmarksRaw) {
                    val urls = HashSet<String>()
                    try {
                        val array = JSONArray(raw)
                        for (i in 0 until array.length()) {
                            val value = array.optJSONObject(i)?.optString("u").orEmpty()
                            if (value.isNotBlank()) urls.add(value)
                        }
                    } catch (_: Exception) {}
                    cachedBookmarkUrls = urls
                    cachedBookmarksRaw = raw
                }
            }
        }
        return url in cachedBookmarkUrls
    }

    fun saveBookmarks(list: List<BookmarkItem>) {
        val arr = JSONArray()
        val urls = HashSet<String>()
        list.take(200).forEach {
            arr.put(JSONObject().put("t", it.title).put("u", it.url).put("a", it.addedAt))
            if (it.url.isNotBlank()) urls.add(it.url)
        }
        val raw = arr.toString()
        synchronized(bookmarkIndexLock) {
            cachedBookmarkUrls = urls
            cachedBookmarksRaw = raw
        }
        prefs.edit().putString("bookmarks_json", raw).apply()
    }

    fun getRecentSearches(): List<String> {
        val raw = prefs.getString("recent_searches_json", "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf { value -> value.isNotEmpty() } }.distinct().take(10)
        } catch (_: Exception) { emptyList() }
    }

    fun recordRecentSearch(query: String) {
        val clean = query.trim().take(256)
        if (clean.isEmpty()) return
        val updated = (listOf(clean) + getRecentSearches().filterNot { it.equals(clean, ignoreCase = true) }).take(10)
        val arr = JSONArray()
        updated.forEach { arr.put(it) }
        prefs.edit().putString("recent_searches_json", arr.toString()).apply()
    }

    fun clearRecentSearches() {
        prefs.edit().putString("recent_searches_json", "[]").apply()
    }

    fun getHistory(): MutableList<HistoryItem> {
        val raw = prefs.getString("history_json", "[]") ?: "[]"
        val out = mutableListOf<HistoryItem>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(HistoryItem(o.optString("t"), o.optString("u"), o.optLong("v")))
            }
        } catch (_: Exception) {}
        return out
    }

    fun recordHistory(title: String, url: String) {
        if (!url.startsWith("http")) return
        synchronized(historyWriteLock) {
            pendingHistoryWrites.remove(url)
            pendingHistoryWrites[url] =
                HistoryItem(title.ifBlank { url }, url, System.currentTimeMillis())
            if (historyWriteScheduled) return
            historyWriteScheduled = true
            val generation = historyWriteGeneration
            historyWriteExecutor.execute { flushPendingHistoryWrites(generation) }
        }
    }

    private fun flushPendingHistoryWrites(generation: Long) {
        val updates = synchronized(historyWriteLock) {
            if (generation != historyWriteGeneration) return
            pendingHistoryWrites.values.toList().also { pendingHistoryWrites.clear() }
        }
        if (updates.isNotEmpty()) {
            synchronized(historyIoLock) {
                // A clear-history request may invalidate this batch while it waits for
                // the I/O lock. Never let an older batch repopulate a cleared history.
                if (generation != historyWriteGeneration) return
                val list = getHistory()
                updates.forEach { item ->
                    list.removeAll { it.url == item.url }
                    list.add(0, item)
                }
                val arr = JSONArray()
                list.take(300).forEach {
                    arr.put(JSONObject().put("t", it.title).put("u", it.url).put("v", it.visitedAt))
                }
                prefs.edit().putString("history_json", arr.toString()).apply()
            }
        }
        synchronized(historyWriteLock) {
            if (generation != historyWriteGeneration) return
            if (pendingHistoryWrites.isEmpty()) {
                historyWriteScheduled = false
            } else {
                // Schedule one follow-up batch. Events arriving during a write are
                // coalesced instead of each causing a 300-entry JSON rewrite.
                historyWriteExecutor.execute { flushPendingHistoryWrites(generation) }
            }
        }
    }

    var clearHistoryOnExit: Boolean
        get() = prefs.getBoolean("clear_history_on_exit", false)
        set(v) = prefs.edit().putBoolean("clear_history_on_exit", v).apply()

    fun clearHistory() {
        // Invalidate queued work first; the short lock is never held while JSON is
        // serialized or preferences hit disk, so navigation callbacks stay non-blocking.
        synchronized(historyWriteLock) {
            historyWriteGeneration += 1L
            pendingHistoryWrites.clear()
            historyWriteScheduled = false
        }
        synchronized(historyIoLock) {
            // commit() so the wipe is on disk before the process can be killed.
            prefs.edit().putString("history_json", "[]").commit()
        }
    }

    fun getDownloads(): MutableList<DownloadRecord> {
        val raw = prefs.getString("downloads_json", "[]") ?: "[]"
        val out = mutableListOf<DownloadRecord>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(DownloadRecord(o.optString("f"), o.optString("u"), o.optLong("d"), o.optLong("a")))
            }
        } catch (_: Exception) {}
        return out
    }

    fun recordDownload(fileName: String, url: String, downloadId: Long) {
        val list = getDownloads()
        list.add(0, DownloadRecord(fileName, url, downloadId, System.currentTimeMillis()))
        val arr = JSONArray()
        list.take(100).forEach {
            arr.put(JSONObject().put("f", it.fileName).put("u", it.url).put("d", it.downloadId).put("a", it.addedAt))
        }
        prefs.edit().putString("downloads_json", arr.toString()).apply()
    }

    fun clearDownloads() {
        prefs.edit().putString("downloads_json", "[]").apply()
    }

    // ==================== MENU EDITOR, HOME ELEMENTS & PASSWORD CAPTURE ====================
    var passwordAutoSaveEnabled: Boolean
        get() = prefs.getBoolean("password_auto_save", false)
        set(v) = prefs.edit().putBoolean("password_auto_save", v).apply()

    var homeMediaPlayerEnabled: Boolean
        get() = prefs.getBoolean("home_media_player_enabled", true)
        set(v) {
            prefs.edit().putBoolean("home_media_player_enabled", v).apply()
            setHomeWidgetEnabled(WIDGET_MEDIA, v)
        }

    var showHomeDesignPill: Boolean
        get() = prefs.getBoolean("home_show_design_pill", true)
        set(v) = prefs.edit().putBoolean("home_show_design_pill", v).apply()

    var showHomeEditPill: Boolean
        get() = prefs.getBoolean("home_show_edit_pill", true)
        set(v) = prefs.edit().putBoolean("home_show_edit_pill", v).apply()

    fun getHiddenMenuItems(): MutableSet<String> {
        val raw = prefs.getString("hidden_menu_items_v3", null) ?: return mutableSetOf()
        return raw.split(",").filter { it.isNotBlank() }.toMutableSet()
    }

    fun isMenuItemHidden(key: String): Boolean = getHiddenMenuItems().contains(key)

    fun setMenuItemHidden(key: String, hidden: Boolean) {
        val set = getHiddenMenuItems()
        if (hidden) set.add(key) else set.remove(key)
        prefs.edit().putString("hidden_menu_items_v3", set.joinToString(",")).apply()
    }

    fun restoreAllMenuItems() {
        prefs.edit().remove("hidden_menu_items_v3").apply()
    }

    var privateSearchMode: Boolean
        get() = prefs.getBoolean("private_search_mode", false)
        set(v) = prefs.edit().putBoolean("private_search_mode", v).apply()

    var notificationPosition: NotificationPosition
        get() = NotificationPosition.fromId(prefs.getString("notif_position", NotificationPosition.TOP_RIGHT.id))
        set(v) = prefs.edit().putString("notif_position", v.id).apply()

    var notificationOrigin: NotificationOrigin
        get() = NotificationOrigin.fromId(prefs.getString("notif_origin", NotificationOrigin.SLIDE_RIGHT.id))
        set(v) = prefs.edit().putString("notif_origin", v.id).apply()

    val sitePermissions: SitePermissionStore by lazy { SitePermissionStore(prefs) }

    // ==================== MOVABLE MENU LAYOUT & CUSTOM SECTION NAMES ====================
    fun getMenuLayout(): LinkedHashMap<String, MutableList<String>> {
        val raw = prefs.getString("menu_layout_v1_json", null)
        if (raw.isNullOrBlank()) {
            return MenuLayoutPolicy.normalizeLayout(MenuLayoutPolicy.DEFAULT_SECTION_ITEMS)
        }
        val parsed = mutableMapOf<String, List<String>>()
        try {
            val obj = JSONObject(raw)
            MenuLayoutPolicy.SECTION_IDS.forEach { sec ->
                val arr = obj.optJSONArray(sec)
                if (arr != null) {
                    val items = mutableListOf<String>()
                    for (i in 0 until arr.length()) {
                        items.add(arr.optString(i))
                    }
                    parsed[sec] = items
                }
            }
        } catch (_: Exception) {}
        return MenuLayoutPolicy.normalizeLayout(parsed)
    }

    fun saveMenuLayout(layout: Map<String, List<String>>) {
        val normalized = MenuLayoutPolicy.normalizeLayout(layout)
        val obj = JSONObject()
        MenuLayoutPolicy.SECTION_IDS.forEach { sec ->
            val arr = JSONArray()
            normalized[sec].orEmpty().forEach { arr.put(it) }
            obj.put(sec, arr)
        }
        prefs.edit().putString("menu_layout_v1_json", obj.toString()).apply()
    }

    fun moveMenuItem(itemKey: String, targetSection: String, targetIndex: Int? = null) {
        val updated = MenuLayoutPolicy.moveItem(getMenuLayout(), itemKey, targetSection, targetIndex)
        saveMenuLayout(updated)
    }

    fun getMenuSectionTitle(sectionId: String): String {
        val saved = prefs.getString("menu_sec_title_$sectionId", null)
        return if (saved.isNullOrBlank()) {
            MenuLayoutPolicy.DEFAULT_SECTION_TITLES[sectionId] ?: sectionId.uppercase()
        } else {
            saved
        }
    }

    fun setMenuSectionTitle(sectionId: String, rawTitle: String) {
        val clean = MenuLayoutPolicy.sanitizeSectionTitle(rawTitle, sectionId)
        prefs.edit().putString("menu_sec_title_$sectionId", clean).apply()
    }

    fun resetMenuLayout() {
        val ed = prefs.edit().remove("menu_layout_v1_json")
        MenuLayoutPolicy.SECTION_IDS.forEach { sec -> ed.remove("menu_sec_title_$sec") }
        ed.apply()
    }
}
