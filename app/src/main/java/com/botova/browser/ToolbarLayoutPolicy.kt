package com.botova.browser

enum class ToolbarButton {
    BACK,
    RELOAD,
    HOME,
    BOOKMARK,
    DEVTOOLS,
    NEW_TAB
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
 */
object ToolbarLayoutPolicy {
    const val MIN_ADDRESS_PILL_DP = 160
    const val BUTTON_WIDTH_DP = 36
    const val FIXED_CHROME_DP = 92 // bar padding + tab count badge + menu button + margins

    fun compute(
        availableWidthDp: Int,
        enabledButtons: List<ToolbarButton>,
        isAddressFocused: Boolean
    ): ToolbarLayoutPlan {
        if (isAddressFocused) {
            val pinned = enabledButtons.filter { it == ToolbarButton.NEW_TAB }
            return ToolbarLayoutPlan(
                primaryButtons = pinned,
                overflowButtons = emptyList(),
                addressBarExpanded = true
            )
        }
        val budgetForOptionalDp = (availableWidthDp - FIXED_CHROME_DP - MIN_ADDRESS_PILL_DP).coerceAtLeast(0)
        val maxPrimarySlots = budgetForOptionalDp / BUTTON_WIDTH_DP

        if (enabledButtons.size <= maxPrimarySlots) {
            return ToolbarLayoutPlan(
                primaryButtons = enabledButtons,
                overflowButtons = emptyList(),
                addressBarExpanded = false
            )
        }

        val primary = enabledButtons.take(maxPrimarySlots)
        val overflow = enabledButtons.drop(maxPrimarySlots)
        return ToolbarLayoutPlan(
            primaryButtons = primary,
            overflowButtons = overflow,
            addressBarExpanded = false
        )
    }
}
