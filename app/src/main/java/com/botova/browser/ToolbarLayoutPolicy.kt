package com.botova.browser

enum class ToolbarButton(val slotId: String) {
    BACK("back"),
    RELOAD("reload"),
    HOME("home"),
    BOOKMARK("bookmark"),
    DEVTOOLS("devtools"),
    NEW_TAB("new_tab");

    companion object {
        fun fromSlotId(id: String): ToolbarButton? = values().firstOrNull { it.slotId == id }
    }
}

data class ToolbarLayoutPlan(
    val primaryButtons: List<ToolbarButton>,
    val overflowButtons: List<ToolbarButton>,
    val addressBarExpanded: Boolean
)

/**
 * Computes how enabled optional toolbar buttons distribute across the primary
 * omnibar row and a compact secondary action row so the search/address pill
 * never gets crushed or hidden on narrow screens.
 *
 * The optional [schema] controls button order (toolbar.slots) and buttons that
 * must stay in the secondary row (toolbar.secondarySlots).
 */
object ToolbarLayoutPolicy {
    const val MIN_ADDRESS_PILL_DP = 160
    const val BUTTON_WIDTH_DP = 36
    const val FIXED_CHROME_DP = 92 // bar padding + tab count badge + menu button + margins

    fun compute(
        availableWidthDp: Int,
        enabledButtons: List<ToolbarButton>,
        isAddressFocused: Boolean,
        schema: ToolbarSchema = ToolbarSchema()
    ): ToolbarLayoutPlan {
        val slots = schema.slots.ifEmpty { UiThemeSpec.DEFAULT_TOOLBAR_SLOTS }
            .let { UiThemeSpec.sanitizeSlots(it) }
        val slotIndex = slots.withIndex().associate { (idx, id) -> id to idx }
        val ordered = enabledButtons
            .filter { it.slotId in slotIndex }
            .distinct()
            .sortedBy { slotIndex[it.slotId] ?: Int.MAX_VALUE }
        val forcedSecondary = schema.secondarySlots.toSet()

        if (isAddressFocused) {
            val pinned = ordered.filter { it == ToolbarButton.NEW_TAB && it.slotId !in forcedSecondary }
            return ToolbarLayoutPlan(
                primaryButtons = pinned,
                overflowButtons = emptyList(),
                addressBarExpanded = true
            )
        }

        val secondary = ordered.filter { it.slotId in forcedSecondary }
        val candidates = ordered.filter { it.slotId !in forcedSecondary }
        val budgetForOptionalDp = (availableWidthDp - FIXED_CHROME_DP - MIN_ADDRESS_PILL_DP).coerceAtLeast(0)
        val maxPrimarySlots = budgetForOptionalDp / BUTTON_WIDTH_DP

        if (candidates.size <= maxPrimarySlots) {
            return ToolbarLayoutPlan(
                primaryButtons = candidates,
                overflowButtons = secondary,
                addressBarExpanded = false
            )
        }

        val primary = candidates.take(maxPrimarySlots)
        val overflow = candidates.drop(maxPrimarySlots) + secondary
        return ToolbarLayoutPlan(
            primaryButtons = primary,
            overflowButtons = overflow,
            addressBarExpanded = false
        )
    }
}
