package com.grabbit.downloader.data

import kotlin.random.Random

/** What files are filed under when their site has no name of its own. */
const val OTHER_SITES = "Other sites"

/** What an ordinary web page is stored as. Versions before 1.5 used the second name too. */
private val WEB_PAGES = setOf("", "Web", "HTML5MediaEmbed")

private const val SHELF_SIZE = 10

/** Fewer than this is not worth a shelf of its own. */
private const val SHELF_MINIMUM = 3

/** Where a file came from, as it is shown to the user. */
val SavedMediaItem.source: String
    get() = platform.trim().takeUnless { it in WEB_PAGES } ?: OTHER_SITES

/** Everything that was saved from one place, newest first. */
data class SourceLibrary(val name: String, val items: List<SavedMediaItem>) {

    /** Such as "12 videos, 1 image". */
    val summary: String
        get() = MediaCategory.entries.mapNotNull { category ->
            val count = items.count { it.category == category }
            val (one, many) = when (category) {
                MediaCategory.VIDEO -> "video" to "videos"
                MediaCategory.MUSIC -> "audio file" to "audio files"
                MediaCategory.IMAGE -> "image" to "images"
            }
            if (count == 0) null else "$count ${if (count == 1) one else many}"
        }.joinToString(", ")

    /** The filters that would show something, or none when there is only one kind of file. */
    val filters: List<VaultFilter>
        get() = VaultFilter.entries
            .filter { filter -> items.any { filter.matches(it.category) } }
            .takeIf { it.size > 2 }
            .orEmpty()
}

/** The places the user saves from, the most used first, so that the boxes rarely change places. */
fun List<SavedMediaItem>.bySource(): List<SourceLibrary> = sortedByDescending { it.savedTimestampMs }
    .groupBy { it.source }
    .map { (name, items) -> SourceLibrary(name, items) }
    .sortedWith(compareBy<SourceLibrary> { it.name == OTHER_SITES }.thenByDescending { it.items.size }.thenBy { it.name })

/** Videos and images that are no longer among the [recent] ones. They stay the same for a whole [day]. */
fun List<SavedMediaItem>.pickedFor(day: Long, recent: List<SavedMediaItem>): List<SavedMediaItem> {
    val shown = recent.mapTo(HashSet()) { it.id }
    return filter { it.category != MediaCategory.MUSIC && it.id !in shown }
        // Each file has its own number for the day, so a new download does not mix up the rest
        .sortedBy { Random(it.id.hashCode() * 31L + day).nextInt() }
        .take(SHELF_SIZE)
        .takeIf { it.size >= SHELF_MINIMUM }
        .orEmpty()
}

fun List<SavedMediaItem>.newestMusic(): List<SavedMediaItem> =
    filter { it.category == MediaCategory.MUSIC }.sortedByDescending { it.savedTimestampMs }.take(SHELF_SIZE)
