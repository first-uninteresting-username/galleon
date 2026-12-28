package io.github.first_uninteresting_username.galleon.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
data object Photos : NavKey

@Serializable
data object Albums : NavKey

@Serializable
data object Settings : NavKey

/** Photos that look nearly the same. */
@Serializable
data object Similar : NavKey

/** The items of one album, the favorites or the trash. */
@Serializable
data class Collection(val source: MediaSource) : NavKey

/** One item, with the rest of [source] to swipe through. */
@Serializable
data class Viewer(val source: MediaSource, val itemId: Long) : NavKey

@Serializable
sealed interface MediaSource {
    @Serializable
    data object All : MediaSource

    @Serializable
    data object Favorites : MediaSource

    @Serializable
    data object Trash : MediaSource

    @Serializable
    data class Album(val id: Long) : MediaSource

    /** One group of similar photos. */
    @Serializable
    data class Group(val ids: List<Long>) : MediaSource
}
