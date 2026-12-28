package io.github.first_uninteresting_username.galleon.navigation

import androidx.compose.runtime.mutableStateOf
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import org.junit.Assert.assertEquals
import org.junit.Test

class NavigatorTest {
    private val navigator = Navigator(
        start = Photos,
        topLevel = mutableStateOf(Photos),
        backStacks = listOf<NavKey>(Photos, Albums).associateWith { NavBackStack(it) },
    )

    @Test
    fun backFromAnotherTopLevelReturnsToStart() {
        navigator.selectTopLevel(Albums)
        assertEquals(listOf(Photos, Albums), navigator.destinations)

        navigator.back()
        assertEquals(listOf(Photos), navigator.destinations)
    }

    @Test
    fun eachTopLevelKeepsItsOwnStack() {
        navigator.selectTopLevel(Albums)
        navigator.open(Settings)
        navigator.selectTopLevel(Photos)
        assertEquals(listOf(Photos), navigator.destinations)

        navigator.selectTopLevel(Albums)
        assertEquals(listOf(Photos, Albums, Settings), navigator.destinations)
    }

    @Test
    fun selectingTheOpenTopLevelReturnsToItsRoot() {
        navigator.open(Settings)
        navigator.selectTopLevel(Photos)
        assertEquals(listOf(Photos), navigator.destinations)
    }

    @Test
    fun openingTheVisibleDestinationDoesNothing() {
        navigator.open(Settings)
        navigator.open(Settings)
        assertEquals(listOf(Photos, Settings), navigator.destinations)
    }
}
