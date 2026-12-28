package io.github.first_uninteresting_username.galleon.media

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryTest {
    @Test
    fun trashIsKeptOutOfEverythingElse() {
        val library = Library(
            listOf(
                item(1, favorite = true),
                item(2, favorite = true, trashed = true),
                item(3, album = 7, trashed = true),
            ),
        )
        assertEquals(listOf(1L), library.items.ids())
        assertEquals(listOf(1L), library.favorites.ids())
        assertEquals(listOf(2L, 3L), library.trash.ids())
        assertEquals(listOf(0L), library.albums.map(Album::id))
    }

    @Test
    fun albumsAreOrderedByTheirNewestItem() {
        val library = Library(listOf(item(1, album = 5), item(2, album = 4), item(3, album = 5)))
        assertEquals(listOf(5L, 4L), library.albums.map(Album::id))
        assertEquals(listOf(1L, 3L), library.albums.first().items.ids())
    }

    @Test
    fun daysFollowTheTimeZone() {
        val items = listOf(
            item(1, takenAt = "2026-06-02T00:30:00Z"),
            item(2, takenAt = "2026-06-01T23:30:00Z"),
            item(3, takenAt = "2026-06-01T12:00:00Z"),
        )
        assertEquals(
            listOf(LocalDate.of(2026, 6, 2) to listOf(1L), LocalDate.of(2026, 6, 1) to listOf(2L, 3L)),
            groupByDay(items, ZoneId.of("UTC")).map { it.start to it.items.ids() },
        )
        assertEquals(
            listOf(LocalDate.of(2026, 6, 2) to listOf(1L, 2L), LocalDate.of(2026, 6, 1) to listOf(3L)),
            groupByDay(items, ZoneId.of("Europe/Warsaw")).map { it.start to it.items.ids() },
        )
    }

    @Test
    fun monthsJoinTheirDays() {
        val items = listOf(
            item(1, takenAt = "2026-06-02T12:00:00Z"),
            item(2, takenAt = "2026-06-01T12:00:00Z"),
            item(3, takenAt = "2025-06-01T12:00:00Z"),
        )
        assertEquals(
            listOf(LocalDate.of(2026, 6, 1) to listOf(1L, 2L), LocalDate.of(2025, 6, 1) to listOf(3L)),
            groupByMonth(groupByDay(items, ZoneId.of("UTC"))).map { it.start to it.items.ids() },
        )
    }

    private fun List<MediaItem>.ids() = map(MediaItem::id)

    private fun item(
        id: Long,
        album: Long = 0,
        takenAt: String = "2026-01-01T00:00:00Z",
        favorite: Boolean = false,
        trashed: Boolean = false,
    ) = MediaItem(
        id = id,
        name = "$id.jpg",
        mimeType = "image/jpeg",
        isVideo = false,
        takenAt = Instant.parse(takenAt).toEpochMilli(),
        modifiedAt = 0,
        duration = 0,
        albumId = album,
        albumName = "Album $album",
        isFavorite = favorite,
        isTrashed = trashed,
        width = 0,
        height = 0,
        bytes = 0,
    )
}
