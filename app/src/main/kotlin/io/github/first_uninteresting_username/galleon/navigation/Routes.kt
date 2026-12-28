package io.github.first_uninteresting_username.galleon.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
data object Photos : NavKey

@Serializable
data object Albums : NavKey

@Serializable
data object Settings : NavKey
