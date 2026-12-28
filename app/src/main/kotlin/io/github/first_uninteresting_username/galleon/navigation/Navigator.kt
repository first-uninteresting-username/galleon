package io.github.first_uninteresting_username.galleon.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSerializable
import androidx.compose.runtime.setValue
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.runtime.serialization.NavKeySerializer
import androidx.savedstate.compose.serialization.serializers.MutableStateSerializer

/**
 * Keeps one back stack per top-level destination.
 *
 * [start] is always at the bottom, so going back from another top-level destination returns to it
 * before leaving the app.
 */
class Navigator(
    private val start: NavKey,
    topLevel: MutableState<NavKey>,
    private val backStacks: Map<NavKey, NavBackStack<NavKey>>,
) {
    var topLevel: NavKey by topLevel
        private set

    private val currentStack get() = backStacks.getValue(topLevel)

    /** The top-level destinations whose stacks are on screen or behind it, bottom first. */
    private val activeTopLevels get() = listOf(start, topLevel).distinct()

    /** Every destination from the bottom of the stack to the visible one. */
    val destinations: List<NavKey> get() = activeTopLevels.flatMap(backStacks::getValue)

    /** Switches to a top-level destination, or returns to its root if it is already open. */
    fun selectTopLevel(destination: NavKey) {
        require(destination in backStacks) { "$destination is not a top-level destination" }
        if (destination == topLevel) {
            while (currentStack.size > 1) currentStack.removeAt(currentStack.lastIndex)
        } else {
            topLevel = destination
        }
    }

    fun open(destination: NavKey) {
        if (currentStack.last() != destination) currentStack.add(destination)
    }

    fun back() {
        if (currentStack.size > 1) {
            currentStack.removeAt(currentStack.lastIndex)
        } else {
            topLevel = start
        }
    }

    @Composable
    fun entries(entryProvider: (NavKey) -> NavEntry<NavKey>): List<NavEntry<NavKey>> {
        // Every stack is decorated, including hidden ones, so that their state is kept.
        val entries = backStacks.mapValues { (_, stack) ->
            rememberDecoratedNavEntries(
                backStack = stack,
                entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()),
                entryProvider = entryProvider,
            )
        }
        return activeTopLevels.flatMap(entries::getValue)
    }
}

/** Creates a [Navigator] that survives configuration changes and process death. */
@Composable
fun rememberNavigator(start: NavKey, topLevels: List<NavKey>): Navigator {
    val topLevel = rememberSerializable(serializer = MutableStateSerializer(NavKeySerializer())) {
        mutableStateOf(start)
    }
    val backStacks = topLevels.associateWith { rememberNavBackStack(it) }
    return remember { Navigator(start, topLevel, backStacks) }
}
