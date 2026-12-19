package com.botova.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V3FixesRegressionTest {

    @Test
    fun parseObsidianGlassJsonPreservesWhiteTokensAndLayout() {
        val raw = """
            {
              "schema": 1,
              "id": "obsidian-glass",
              "name": "Obsidian Glass",
              "radiusScale": 1.4,
              "densityScale": 0.96,
              "textScale": 0.96,
              "toolbarPosition": "bottom",
              "menuStyle": "compact",
              "settingsStyle": "compact",
              "showDescriptions": "off",
              "pinDevTools": "off",
              "dark": {
                "base": "#0B0E14",
                "glass": "#D91B2535",
                "onAccent": "#FFFFFF",
                "borderSubtle": "#263B82F6"
              },
              "light": {
                "base": "#F5F7FB",
                "bar": "#FFFFFF",
                "surface": "#FFFFFF",
                "onAccent": "#FFFFFF"
              }
            }
        """.trimIndent()

        val spec = UiThemeSpec.fromJson(raw)
        assertNotNull(spec)
        spec!!
        assertEquals("Obsidian Glass", spec.name)
        assertEquals(1.4f, spec.radiusScale, 0.001f)
        assertEquals("bottom", spec.toolbarPosition)
        assertEquals("compact", spec.menuStyle)
        assertEquals("compact", spec.settingsStyle)
        assertEquals("off", spec.showDescriptions)
        assertEquals("off", spec.pinDevTools)
        // Regression: #FFFFFF == -1 in signed Int previously failed validation
        assertEquals("#FFFFFF", spec.dark["onAccent"])
        assertEquals("#FFFFFF", spec.light["bar"])
        assertEquals("#FFFFFF", spec.light["surface"])
        assertEquals("#D91B2535", spec.dark["glass"])
        assertEquals(0xFFFFFFFF.toInt(), UiThemeSpec.parseColorOrNull("#FFFFFF"))
    }

    @Test
    fun standardFirefoxUserAgentsConfiguredForMobileAndDesktop() {
        val mobile = BotovaApp.resolveUserAgent(desktopMode = false)
        assertTrue(mobile.contains("Android"))
        assertTrue(mobile.contains("Mobile"))
        assertTrue(mobile.contains("Firefox/162.0"))

        val desktop = BotovaApp.resolveUserAgent(desktopMode = true)
        assertTrue(desktop.contains("Linux x86_64"))
        assertTrue(desktop.contains("Firefox/162.0"))
    }
}
