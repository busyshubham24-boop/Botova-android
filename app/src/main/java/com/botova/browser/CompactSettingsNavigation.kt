package com.botova.browser

enum class CompactSettingsDestination {
    HOME,
    MORE,
    CATEGORY
}

/**
 * Keeps the compact Settings launcher's navigation history.
 *
 * Categories opened from More return to More; categories opened from the home
 * launcher return to the home launcher.
 */
class CompactSettingsNavigationState(
    initialDestination: CompactSettingsDestination = CompactSettingsDestination.HOME
) {
    var destination: CompactSettingsDestination = initialDestination
        private set

    private var backDestination = CompactSettingsDestination.HOME

    fun openMore() {
        backDestination = CompactSettingsDestination.HOME
        destination = CompactSettingsDestination.MORE
    }

    fun openCategory() {
        backDestination = if (destination == CompactSettingsDestination.MORE) {
            CompactSettingsDestination.MORE
        } else {
            CompactSettingsDestination.HOME
        }
        destination = CompactSettingsDestination.CATEGORY
    }

    fun back() {
        destination = backDestination
        backDestination = CompactSettingsDestination.HOME
    }
}
