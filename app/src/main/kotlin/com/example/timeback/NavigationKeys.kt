package com.example.timeback

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

enum class TopDestination(val label: String) {
    LOCK("App Lock"),
    APPS("Apps"),
    TODAY("Today"),
    SETTINGS("Settings"),
}

@Serializable
data object RecapsRoute : NavKey

@Serializable
data class AppDetailRoute(val packageName: String) : NavKey

@Serializable
data class RecapStoryRoute(
    val editionKey: String,
    val startInSummary: Boolean = false,
) : NavKey

@Serializable
data object AppLockSettingsRoute : NavKey

@Serializable
data object RootShellRoute : NavKey
