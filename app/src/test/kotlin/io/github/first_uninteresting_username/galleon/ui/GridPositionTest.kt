package io.github.first_uninteresting_username.galleon.ui

import io.github.first_uninteresting_username.galleon.media.MediaItem
import io.github.first_uninteresting_username.galleon.media.Section
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GridPositionTest {
    private val newer = Section(LocalDate.of(2026, 6, 2), listOf(item(1), item(2)))
    private val older = Section(LocalDate.of(2026, 6, 1), listOf(item(3)))
    private val sections = listOf(newer, older)

    @Test
    fun positionsCountTheHeadersAbove() {
        assertEquals(1, sections.gridIndexOf(1, hasHeader = false))
        assertEquals(4, sections.gridIndexOf(3, hasHeader = false))
        assertEquals(5, sections.gridIndexOf(3, hasHeader = true))
        assertNull(sections.gridIndexOf(9, hasHeader = false))
    }

    @Test
    fun everyPositionBelongsToASection() {
        assertEquals(
            listOf(newer, newer, newer, older, older, older),
            (0..5).map { sections.sectionAt(it, hasHeader = false) },
        )
        assertEquals(newer, sections.sectionAt(3, hasHeader = true))
    }

    @Test
    fun rangesWorkInBothDirections() {
        val items = sections.flatMap(Section::items)
        assertEquals(setOf(2L, 3L), items.idsBetween(2, 3))
        assertEquals(setOf(1L, 2L, 3L), items.idsBetween(3, 1))
        assertEquals(emptySet<Long>(), items.idsBetween(1, 9))
    }

    private fun item(id: Long) = MediaItem(
        id = id,
        name = "$id.jpg",
        mimeType = "image/jpeg",
        isVideo = false,
        takenAt = 0,
        modifiedAt = 0,
        duration = 0,
        albumId = 0,
        albumName = null,
        isFavorite = false,
        isTrashed = false,
        width = 0,
        height = 0,
        bytes = 0,
    )
}
