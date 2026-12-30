package com.grabbit.downloader

import com.grabbit.downloader.data.MediaCategory
import com.grabbit.downloader.data.OTHER_SITES
import com.grabbit.downloader.data.PersistedAppState
import com.grabbit.downloader.data.SavedMediaItem
import com.grabbit.downloader.data.VaultFilter
import com.grabbit.downloader.data.bySource
import com.grabbit.downloader.data.newestMusic
import com.grabbit.downloader.data.pickedFor
import com.grabbit.downloader.ui.GrabbitUiState
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LibraryTest {

    private fun item(id: Int, platform: String, category: MediaCategory = MediaCategory.VIDEO) = SavedMediaItem(
        id = "$id",
        title = "File $id",
        category = category,
        sizeLabel = "",
        sizeBytes = 0L,
        formatLabel = "",
        dateLabel = "",
        savedTimestampMs = id.toLong(),
        sourceUrl = "https://example.com/$id",
        localFilePath = "/tmp/$id",
        durationSeconds = 0,
        platform = platform,
    )

    @Test
    fun filesAreGroupedByPlatform_mostUsedFirstAndUnnamedSitesLast() {
        val libraries = listOf(
            item(1, "Web"), item(2, ""), item(3, "HTML5MediaEmbed"),
            item(4, "TikTok"), item(5, "Instagram"), item(6, "Instagram", MediaCategory.MUSIC),
        ).bySource()
        assertEquals(listOf("Instagram", "TikTok", OTHER_SITES), libraries.map { it.name })
        assertEquals(listOf("6", "5"), libraries[0].items.map { it.id })
        assertEquals("1 video, 1 audio file", libraries[0].summary)
        assertEquals("3 videos", libraries[2].summary)
        assertEquals(listOf(VaultFilter.ALL, VaultFilter.VIDEOS, VaultFilter.MUSIC), libraries[0].filters)
        assertTrue(libraries[1].filters.isEmpty())
    }

    @Test
    fun picksStayTheSameForADay_andLeaveOutWhatIsRecent() {
        val items = (1..30).map { item(it, "TikTok") } + item(31, "TikTok", MediaCategory.MUSIC)
        val recent = items.takeLast(5)
        val picks = items.pickedFor(day = 1, recent)
        assertEquals(10, picks.size)
        assertEquals(picks, items.shuffled().pickedFor(day = 1, recent))
        assertTrue(picks != items.pickedFor(day = 2, recent))
        assertTrue(picks.none { it in recent || it.category == MediaCategory.MUSIC })
        assertTrue(items.take(2).pickedFor(day = 1, emptyList()).isEmpty())
        assertEquals(listOf("31"), items.newestMusic().map { it.id })
    }

    @Test
    fun playerStaysWithinTheOpenPlatform() {
        val state = PersistedAppState(savedItems = listOf(item(1, "TikTok"), item(2, "Instagram"), item(3, "TikTok")))
        assertEquals(listOf("3", "1"), GrabbitUiState(openSource = "TikTok", appState = state).queueFor("1"))
        assertEquals(listOf("3", "2", "1"), GrabbitUiState(appState = state).queueFor("1"))
    }
}
