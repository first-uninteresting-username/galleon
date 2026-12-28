package io.github.first_uninteresting_username.galleon.ui

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.navigation3.ui.LocalNavAnimatedContentScope

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }

/** Lets an item grow from its place in the grid into the viewer, and shrink back. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedMedia(itemId: Long): Modifier {
    val scope = LocalSharedTransitionScope.current ?: return this
    return with(scope) {
        sharedBounds(rememberSharedContentState(itemId), LocalNavAnimatedContentScope.current)
    }
}
