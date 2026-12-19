package com.botova.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UiThemeSpecTest {

    @Test
    fun builtinsExposeThreeUiModes() {
        val ids = UiThemeSpec.BUILTINS.map { it.id }
        assertEquals(listOf("classic", "developer", "minimal"), ids)
        assertNotNull(UiThemeSpec.builtin("developer"))
        assertNotNull(UiThemeSpec.builtin("classic"))
        assertNotNull(UiThemeSpec.builtin("minimal"))
        assertNull(UiThemeSpec.builtin("missing"))
    }

    @Test
    fun classicResolvesDefaultPaletteForBothThemes() {
        val classic = UiThemeSpec.CLASSIC
        assertEquals(UiThemeSpec.parseColor("#0A0C10", 0), classic.color("base", useLight = false))
        assertEquals(UiThemeSpec.parseColor("#F4F5F8", 0), classic.color("base", useLight = true))
        assertEquals(UiThemeSpec.parseColor("#FFFFFF", 0), classic.color("onAccent", useLight = false))
    }

    @Test
    fun parseColorAcceptsRgbAndArgbAndRejectsGarbage() {
        assertEquals(0xFF112233.toInt(), UiThemeSpec.parseColor("#112233", 0))
        assertEquals(0x80112233.toInt(), UiThemeSpec.parseColor("80112233", 0))
        assertEquals(-1, UiThemeSpec.parseColor("#zzz", -1))
        assertEquals(-1, UiThemeSpec.parseColor("", -1))
        assertEquals(-1, UiThemeSpec.parseColor(null, -1))
    }

    @Test
    fun jsonRoundTripKeepsColorsScalesAndLayout() {
        val spec = UiThemeSpec(
            name = "Neon",
            dark = UiThemeSpec.DEFAULT_DARK + mapOf("base" to "#12002A"),
            light = UiThemeSpec.DEFAULT_LIGHT + mapOf("base" to "#FFF7FF"),
            radiusScale = 1.8f,
            densityScale = 0.8f,
            textScale = 1.1f,
            toolbarPosition = "top",
            menuStyle = "compact",
            settingsStyle = "classic",
            showDescriptions = "off",
            pinDevTools = "on"
        )
        val json = spec.toJsonString()
        val parsed = UiThemeSpec.fromJson(json)
        assertNotNull(parsed)
        val p = parsed!!
        assertEquals(UiThemeSpec.ID_CUSTOM, p.id)
        assertEquals("Neon", p.name)
        assertEquals(1.8f, p.radiusScale, 0.001f)
        assertEquals(0.8f, p.densityScale, 0.001f)
        assertEquals(1.1f, p.textScale, 0.001f)
        assertEquals("top", p.toolbarPosition)
        assertEquals("compact", p.menuStyle)
        assertEquals("classic", p.settingsStyle)
        assertEquals("off", p.showDescriptions)
        assertEquals("on", p.pinDevTools)
        assertEquals(UiThemeSpec.parseColor("#12002A", 0), p.color("base", useLight = false))
        assertEquals(UiThemeSpec.parseColor("#FFF7FF", 0), p.color("base", useLight = true))
    }

    @Test
    fun extendedUiTokensAreIncludedInCustomPackJson() {
        val custom = UiThemeSpec.fromJson(UiThemeSpec.CLASSIC.toJsonString())
        assertNotNull(custom)
        assertTrue(UiThemeSpec.TOKENS.containsAll(listOf(
            "scrim", "dangerSoft", "successSoft", "wallpaperOverlayDark",
            "terminalBackground", "terminalError", "switchOffTrack"
        )))
        assertEquals(
            UiThemeSpec.CLASSIC.color("terminalBackground", useLight = false),
            custom!!.color("terminalBackground", useLight = false)
        )
        assertEquals(
            UiThemeSpec.CLASSIC.color("switchOffTrack", useLight = true),
            custom.color("switchOffTrack", useLight = true)
        )
    }

    @Test
    fun invalidJsonReturnsNull() {
        assertNull(UiThemeSpec.fromJson("{not json"))
        assertNull(UiThemeSpec.fromJson(""))
        assertNull(UiThemeSpec.fromJson(null))
    }

    @Test
    fun badValuesFallBackToDefaultsAndClamp() {
        val raw = """{"radiusScale": 99, "densityScale": 0.01, "textScale": "x", "dark": {"base": "bad", "card": "#FF0000"}, "menuStyle": "weird"}"""
        val parsed = UiThemeSpec.fromJson(raw)
        assertNotNull(parsed)
        val p = parsed!!
        assertEquals(2.5f, p.radiusScale, 0.001f)
        assertEquals(0.5f, p.densityScale, 0.001f)
        assertEquals(1f, p.textScale, 0.001f)
        assertEquals("", p.menuStyle)
        assertEquals(0xFFFF0000.toInt(), p.color("card", useLight = false))
        // Invalid hex falls back to the default "base" color.
        assertEquals(UiThemeSpec.parseColor("#0A0C10", 0), p.color("base", useLight = false))
    }

    @Test
    fun developerAndMinimalDifferFromClassic() {
        val developer = UiThemeSpec.DEVELOPER
        val minimal = UiThemeSpec.MINIMAL
        val classic = UiThemeSpec.CLASSIC
        assertTrue(developer.radiusScale < classic.radiusScale)
        assertTrue(minimal.radiusScale > classic.radiusScale)
        assertEquals("classic", classic.menuStyle)
        assertEquals("classic", classic.settingsStyle)
        assertEquals("on", developer.pinDevTools)
        assertEquals("compact", developer.menuStyle)
        assertEquals("off", developer.showDescriptions)
        assertEquals("bottom", minimal.toolbarPosition)
        assertEquals("off", minimal.showDescriptions)
        assertEquals("off", minimal.pinDevTools)
        // Legacy alias still resolves to the Developer mode.
        assertEquals(UiThemeSpec.ID_DEVELOPER, UiThemeSpec.SECURITY.id)
    }
}
