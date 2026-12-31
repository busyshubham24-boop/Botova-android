package com.botova.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutSchemaTest {

    @Test
    fun schemaV2RoundTripKeepsToolbarGesturesHomeAndSideTab() {
        val spec = UiThemeSpec(
            name = "Floating Studio",
            dark = UiThemeSpec.DEFAULT_DARK + mapOf("base" to "#101418"),
            light = UiThemeSpec.DEFAULT_LIGHT + mapOf("base" to "#FAFBFF"),
            radiusScale = 1.2f,
            densityScale = 0.95f,
            textScale = 1.05f,
            toolbarPosition = "top",
            menuStyle = "compact",
            settingsStyle = "compact",
            showDescriptions = "on",
            pinDevTools = "on",
            toolbar = ToolbarSchema(
                position = "top",
                style = "floating",
                slots = listOf("menu", "new_tab", "address", "back", "reload", "devtools", "home", "bookmark", "tab_count"),
                secondarySlots = listOf("home", "devtools"),
                showExtensions = false
            ),
            gestures = GestureSchema(
                linkedMapOf(
                    "swipeLeft" to "back",
                    "swipeRight" to "forward",
                    "swipeUp" to "tabs",
                    "swipeDown" to "toggle_toolbar"
                )
            ),
            home = HomeLayoutSchema(columns = 3, widgets = listOf("shortcuts", "clock", "library")),
            sideTab = SideTabSchema(side = "right", widthPercent = 72, style = "floating")
        )
        val json = spec.toJsonString(pretty = true)
        val validation = LayoutSchema.validate(json)
        assertTrue(validation.errors.toString(), validation.ok)
        assertEquals(UiThemeSpec.SCHEMA_VERSION, validation.version)

        val parsed = UiThemeSpec.fromJson(json)
        assertNotNull(parsed)
        parsed!!
        assertEquals("top", parsed.toolbarPosition)
        assertEquals("top", parsed.toolbar.position)
        assertEquals("floating", parsed.toolbar.style)
        assertEquals(
            listOf("menu", "new_tab", "address", "back", "reload", "devtools", "home", "bookmark", "tab_count"),
            parsed.toolbar.slots
        )
        assertEquals(listOf("home", "devtools"), parsed.toolbar.secondarySlots)
        assertFalse(parsed.toolbar.showExtensions)
        assertEquals("back", parsed.gestures.actionFor("swipeLeft"))
        assertEquals("forward", parsed.gestures.actionFor("swipeRight"))
        assertEquals("tabs", parsed.gestures.actionFor("swipeUp"))
        assertEquals("toggle_toolbar", parsed.gestures.actionFor("swipeDown"))
        assertEquals(3, parsed.home.columns)
        assertEquals(listOf("shortcuts", "clock", "library"), parsed.home.widgets)
        assertEquals("right", parsed.sideTab.side)
        assertEquals(72, parsed.sideTab.widthPercent)
        assertEquals("floating", parsed.sideTab.style)
    }

    @Test
    fun legacySchemaV1JsonStillValidatesAndGetsSafeDefaults() {
        val raw = """{"schema":1,"name":"Old Pack","toolbarPosition":"bottom","radiusScale":1.1}"""
        val validation = LayoutSchema.validate(raw)
        assertTrue(validation.errors.toString(), validation.ok)
        val spec = UiThemeSpec.fromJson(raw)
        assertNotNull(spec)
        spec!!
        assertEquals("Old Pack", spec.name)
        assertEquals("full", spec.toolbar.style)
        assertTrue(spec.toolbar.slots.containsAll(listOf("address", "menu", "tab_count")))
        assertEquals(4, spec.home.columns)
        assertEquals(UiThemeSpec.DEFAULT_HOME_WIDGETS, spec.home.widgets)
        assertEquals("left", spec.sideTab.side)
        assertEquals("drawer", spec.sideTab.style)
        assertEquals("none", spec.gestures.actionFor("swipeLeft"))
    }

    @Test
    fun validationRejectsBrokenStructureAndUnsafeValues() {
        val badVersion = LayoutSchema.validate("""{"schema":99,"name":"Future"}""")
        assertFalse(badVersion.ok)
        assertTrue(badVersion.errors.any { it.contains("Unsupported schema version") })

        val missingRequired = LayoutSchema.validate("""{"schema":2,"toolbar":{"slots":["back","reload"]}}""")
        assertFalse(missingRequired.ok)
        assertTrue(missingRequired.errors.any { it.contains("address") })
        assertTrue(missingRequired.errors.any { it.contains("menu") })

        val dupSlot = LayoutSchema.validate("""{"schema":2,"toolbar":{"slots":["address","menu","back","back"]}}""")
        assertFalse(dupSlot.ok)
        assertTrue(dupSlot.errors.any { it.contains("duplicate") })

        val badSlot = LayoutSchema.validate("""{"schema":2,"toolbar":{"slots":["address","menu","fly"]}}""")
        assertFalse(badSlot.ok)
        assertTrue(badSlot.errors.any { it.contains("'fly'") })

        val badSecondary = LayoutSchema.validate(
            """{"schema":2,"toolbar":{"slots":["address","menu","back"],"secondarySlots":["reload","address"]}}"""
        )
        assertFalse(badSecondary.ok)
        assertTrue(badSecondary.errors.any { it.contains("secondarySlots") })

        val badBarStyle = LayoutSchema.validate("""{"schema":2,"toolbar":{"style":"curved"}}""")
        assertFalse(badBarStyle.ok)

        val badGesture = LayoutSchema.validate("""{"schema":2,"gestures":{"swipeLeft":"hack","tap":"back"}}""")
        assertFalse(badGesture.ok)
        assertTrue(badGesture.errors.any { it.contains("gestures.swipeLeft") })
        assertTrue(badGesture.errors.any { it.contains("Unknown gesture") })

        val badHome = LayoutSchema.validate(
            """{"schema":2,"home":{"columns":2,"widgets":["clock","clock","ads"]}}"""
        )
        assertFalse(badHome.ok)
        assertTrue(badHome.errors.any { it.contains("home.columns") })
        assertTrue(badHome.errors.any { it.contains("duplicate") })
        assertTrue(badHome.errors.any { it.contains("ads") })

        val badSideTab = LayoutSchema.validate("""{"schema":2,"sideTab":{"side":"middle","widthPercent":99,"style":"grid"}}""")
        assertFalse(badSideTab.ok)
        assertTrue(badSideTab.errors.any { it.contains("sideTab.side") })
        assertTrue(badSideTab.errors.any { it.contains("sideTab.widthPercent") })
        assertTrue(badSideTab.errors.any { it.contains("sideTab.style") })

        val badScale = LayoutSchema.validate("""{"schema":2,"radiusScale":9,"dark":{"base":"not-a-color","bogus":"#FFFFFF"}}""")
        assertFalse(badScale.ok)
        assertTrue(badScale.errors.any { it.contains("radiusScale") })
        assertTrue(badScale.errors.any { it.contains("dark.base") })
        assertTrue(badScale.errors.any { it.contains("bogus") })

        val invalidJson = LayoutSchema.validate("{not json")
        assertFalse(invalidJson.ok)
        assertFalse(LayoutSchema.validate("   ").ok)
    }

    @Test
    fun unknownTopLevelFieldsAreWarningsOnly() {
        val v = LayoutSchema.validate(UiThemeSpec.CLASSIC.toJsonString() .replaceFirst("{", "{\"futureField\":true,"))
        assertTrue(v.errors.toString(), v.ok)
        assertTrue(v.warnings.any { it.contains("futureField") })
    }

    @Test
    fun lenientParserRepairsDangerousLayoutsAndNeverLosesCoreSlots() {
        val raw = """
            {
              "schema": 2,
              "toolbar": {
                "position": "top",
                "style": "floating",
                "slots": ["reload", "menu", "address", "reload", "bogus"],
                "secondarySlots": ["reload", "bogus"]
              },
              "gestures": {"swipeLeft": "back", "swipeRight": "bogus"},
              "home": {"columns": 99, "widgets": ["shortcuts", "bogus", "shortcuts"]},
              "sideTab": {"side": "right", "widthPercent": 10, "style": "floating"}
            }
        """.trimIndent()
        val spec = UiThemeSpec.fromJson(raw)
        assertNotNull(spec)
        spec!!
        assertEquals("top", spec.toolbarPosition)
        val slots = spec.toolbar.slots
        assertTrue(slots.contains("address"))
        assertTrue(slots.contains("menu"))
        assertTrue(slots.contains("tab_count"))
        assertEquals(slots.size, slots.distinct().size)
        assertFalse(slots.contains("bogus"))
        assertEquals(listOf("reload"), spec.toolbar.secondarySlots)
        assertEquals("back", spec.gestures.actionFor("swipeLeft"))
        assertEquals("none", spec.gestures.actionFor("swipeRight"))
        assertEquals(4, spec.home.columns)
        assertEquals(listOf("shortcuts"), spec.home.widgets)
        assertEquals(60, spec.sideTab.widthPercent)
        assertEquals("right", spec.sideTab.side)
        assertEquals("floating", spec.sideTab.style)
    }

    @Test
    fun safeModeIsHardCodedAndValid() {
        val safe = UiThemeSpec.SAFE_MODE
        assertEquals(UiThemeSpec.ID_SAFE, safe.id)
        assertEquals("Safe Mode", safe.name)
        assertEquals("full", safe.toolbar.style)
        assertTrue(safe.toolbar.showExtensions)
        assertTrue(safe.toolbar.slots.containsAll(UiThemeSpec.REQUIRED_TOOLBAR_SLOTS))
        assertEquals(4, safe.home.columns)
        assertEquals("left", safe.sideTab.side)
        assertEquals("drawer", safe.sideTab.style)
        assertEquals(1f, safe.radiusScale, 0.001f)
        assertTrue(LayoutSchema.validate(safe.toJsonString()).ok)
        assertEquals("none", LayoutStudioPreview.gestureSummary(safe))
        assertFalse(UiThemeSpec.BUILTINS.any { it.id == UiThemeSpec.ID_SAFE })
    }

    @Test
    fun toolbarPolicyFollowsSlotOrderAndSecondarySlots() {
        val schedule = ToolbarSchema(
            slots = listOf("menu", "new_tab", "address", "reload", "back", "tab_count"),
            secondarySlots = emptyList()
        )
        val plan = ToolbarLayoutPolicy.compute(
            600,
            listOf(ToolbarButton.BACK, ToolbarButton.RELOAD, ToolbarButton.HOME, ToolbarButton.NEW_TAB),
            isAddressFocused = false,
            schema = schedule
        )
        // HOME is not in slots so it is not placed; NEW_TAB stays left of address slot order but is listed.
        assertEquals(listOf(ToolbarButton.NEW_TAB, ToolbarButton.RELOAD, ToolbarButton.BACK), plan.primaryButtons)
        assertTrue(plan.overflowButtons.isEmpty())

        val forced = ToolbarSchema(
            slots = listOf("back", "address", "reload", "home", "new_tab", "tab_count", "menu"),
            secondarySlots = listOf("reload")
        )
        val forcedPlan = ToolbarLayoutPolicy.compute(
            600,
            listOf(ToolbarButton.BACK, ToolbarButton.RELOAD, ToolbarButton.HOME, ToolbarButton.NEW_TAB),
            isAddressFocused = false,
            schema = forced
        )
        assertFalse(ToolbarButton.RELOAD in forcedPlan.primaryButtons)
        assertEquals(listOf(ToolbarButton.RELOAD), forcedPlan.overflowButtons)
        assertEquals(4, forcedPlan.primaryButtons.size + forcedPlan.overflowButtons.size)

        val focusPlan = ToolbarLayoutPolicy.compute(
            360,
            listOf(ToolbarButton.BACK, ToolbarButton.RELOAD, ToolbarButton.NEW_TAB),
            isAddressFocused = true,
            schema = forced
        )
        assertTrue(focusPlan.addressBarExpanded)
        assertEquals(listOf(ToolbarButton.NEW_TAB), focusPlan.primaryButtons)
    }

    @Test
    fun swipeGesturePolicyMapsDirectionsAndActions() {
        val density = 2f
        // 72dp * 2 = 144px threshold
        assertEquals(SwipeDirection.LEFT, SwipeGesturePolicy.direction(-150f, 10f, density))
        assertEquals(SwipeDirection.RIGHT, SwipeGesturePolicy.direction(160f, -20f, density))
        assertEquals(SwipeDirection.UP, SwipeGesturePolicy.direction(20f, -200f, density))
        assertEquals(SwipeDirection.DOWN, SwipeGesturePolicy.direction(-10f, 220f, density))
        assertEquals(null, SwipeGesturePolicy.direction(100f, 10f, density))
        assertEquals(null, SwipeGesturePolicy.direction(40f, 40f, density))

        val spec = UiThemeSpec.SAFE_MODE.copy(
            gestures = GestureSchema(
                linkedMapOf(
                    "swipeLeft" to "back",
                    "swipeRight" to "forward",
                    "swipeUp" to "tabs",
                    "swipeDown" to "none"
                )
            )
        )
        assertEquals("back", SwipeGesturePolicy.actionFor(spec, SwipeDirection.LEFT))
        assertEquals("forward", SwipeGesturePolicy.actionFor(spec, SwipeDirection.RIGHT))
        assertEquals("tabs", SwipeGesturePolicy.actionFor(spec, SwipeDirection.UP))
        assertEquals("none", SwipeGesturePolicy.actionFor(spec, SwipeDirection.DOWN))
        assertEquals("none", SwipeGesturePolicy.actionFor(UiThemeSpec.SAFE_MODE, SwipeDirection.LEFT))
        assertTrue(LayoutStudioPreview.gestureSummary(spec).contains("Left back"))
    }
}
