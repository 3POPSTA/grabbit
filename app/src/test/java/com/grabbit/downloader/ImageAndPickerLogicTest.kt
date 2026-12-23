package com.grabbit.downloader

import com.grabbit.downloader.data.MainTab
import com.grabbit.downloader.data.MediaCategory
import com.grabbit.downloader.data.PersistedAppState
import com.grabbit.downloader.data.SavedMediaItem
import com.grabbit.downloader.data.VaultFilter
import com.grabbit.downloader.ui.GrabbitUiState
import org.junit.Test
import com.grabbit.downloader.ui.player.fillsStage
import com.grabbit.downloader.ui.player.progressFraction
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ImageAndPickerLogicTest {

    @Test
    fun imagesFilterShowsOnlyImages() {
        fun saved(id: String, category: MediaCategory) = SavedMediaItem(
            id = id,
            title = id,
            category = category,
            sizeLabel = "",
            sizeBytes = 1L,
            durationSeconds = 0,
            formatLabel = "",
            localFilePath = "",
            sourceUrl = "",
            dateLabel = "",
            savedTimestampMs = 0L,
        )
        val state = GrabbitUiState(
            vaultFilter = VaultFilter.IMAGES,
            appState = PersistedAppState(
                savedItems = listOf(
                    saved("a", MediaCategory.VIDEO),
                    saved("b", MediaCategory.IMAGE),
                    saved("c", MediaCategory.MUSIC),
                ),
            ),
        )
        assertEquals(listOf("b"), state.filteredVaultItems.map { it.id })
    }

    @Test
    fun playerScrollsThroughTheListTheUserOpenedItFrom() {
        fun saved(id: String, category: MediaCategory, at: Long) = SavedMediaItem(
            id = id, title = id, category = category, sizeLabel = "", sizeBytes = 0L, formatLabel = "", dateLabel = "",
            savedTimestampMs = at, sourceUrl = "", localFilePath = "", durationSeconds = 0,
        )
        val home = GrabbitUiState(
            appState = PersistedAppState(
                savedItems = listOf(
                    saved("old", MediaCategory.VIDEO, 1L),
                    saved("song", MediaCategory.MUSIC, 2L),
                    saved("new", MediaCategory.VIDEO, 3L),
                ),
            ),
        )
        assertEquals(listOf("new", "song", "old"), home.queueFor("song"))

        val videos = home.copy(selectedTab = MainTab.DOWNLOADS, vaultFilter = VaultFilter.VIDEOS)
        assertEquals(listOf("old", "new"), videos.queueFor("new"))
        assertEquals(listOf("new"), videos.copy(playerQueue = listOf("deleted", "new")).playerItems.map { it.id })
    }

    @Test
    fun onlyScreenShapedMediaFillsThePlayer() {
        assertTrue(fillsStage(1080f / 1920f))
        assertTrue(fillsStage(1080f / 2400f))
        listOf(1920f / 1080f, 4f / 3f, 1f, 4f / 5f, 0.2f, 0f).forEach { assertFalse(fillsStage(it), "ratio $it") }
    }

    @Test
    fun progressIsAlwaysAValidFractionEvenWithoutALength() {
        assertEquals(0f, progressFraction(0L, 0L))
        assertEquals(0f, progressFraction(5_000L, 0L))
        assertEquals(0f, progressFraction(5_000L, -1L))
        assertEquals(0.5f, progressFraction(4_000L, 8_000L))
        assertEquals(1f, progressFraction(9_000L, 8_000L))
    }
}
