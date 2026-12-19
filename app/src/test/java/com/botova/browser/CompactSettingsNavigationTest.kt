package com.botova.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class CompactSettingsNavigationTest {
    @Test
    fun categoryOpenedFromMoreReturnsToMoreBeforeHome() {
        val navigation = CompactSettingsNavigationState()
        navigation.openMore()
        assertEquals(CompactSettingsDestination.MORE, navigation.destination)

        navigation.openCategory()
        assertEquals(CompactSettingsDestination.CATEGORY, navigation.destination)

        navigation.back()
        assertEquals(CompactSettingsDestination.MORE, navigation.destination)

        navigation.back()
        assertEquals(CompactSettingsDestination.HOME, navigation.destination)
    }

    @Test
    fun categoryOpenedFromHomeReturnsDirectlyHome() {
        val navigation = CompactSettingsNavigationState()
        navigation.openCategory()

        navigation.back()

        assertEquals(CompactSettingsDestination.HOME, navigation.destination)
    }

    @Test
    fun directSettingsEntryCanReturnToHome() {
        val navigation = CompactSettingsNavigationState(
            initialDestination = CompactSettingsDestination.CATEGORY
        )

        navigation.back()

        assertEquals(CompactSettingsDestination.HOME, navigation.destination)
    }
}
