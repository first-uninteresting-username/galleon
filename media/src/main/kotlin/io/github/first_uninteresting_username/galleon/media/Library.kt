package io.github.first_uninteresting_username.galleon.media

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Everything Galleon can see in MediaStore, newest first. */
class Library(all: List<MediaItem>) {
    val items: List<MediaItem> = all.filterNot(MediaItem::isTrashed)
    val days: List<Section> = groupByDay(items)
    val months: List<Section> = groupByMonth(days)
    val trash: List<MediaItem> = all.filter(MediaItem::isTrashed)
    val favorites: List<MediaItem> = items.filter(MediaItem::isFavorite)

    /** Folders that contain media, most recently used first. */
    val albums: List<Album> = items.groupBy(MediaItem::albumId).map { (id, items) ->
        Album(id, items.first().albumName, items)
    }
}

data class Album(
    val id: Long,
    /** Null for files that are not in a folder. */
    val name: String?,
    /** Never empty, newest first. */
    val items: List<MediaItem>,
)

/** Items from the same day or month, starting on [start]. */
data class Section(val start: LocalDate, val items: List<MediaItem>)

/** Splits [items], which must be sorted by date, into days. */
fun groupByDay(items: List<MediaItem>, zone: ZoneId = ZoneId.systemDefault()): List<Section> =
    items.groupBy { Instant.ofEpochMilli(it.takenAt).atZone(zone).toLocalDate() }
        .map { (date, items) -> Section(date, items) }

fun groupByMonth(days: List<Section>): List<Section> =
    days.groupBy { it.start.withDayOfMonth(1) }
        .map { (month, days) -> Section(month, days.flatMap(Section::items)) }
