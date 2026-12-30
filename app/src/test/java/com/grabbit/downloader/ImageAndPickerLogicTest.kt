package com.grabbit.downloader

import com.grabbit.downloader.data.MainTab
import com.grabbit.downloader.data.MediaCategory
import com.grabbit.downloader.data.PersistedAppState
import com.grabbit.downloader.data.SaveState
import com.grabbit.downloader.data.SavedMediaItem
import com.grabbit.downloader.data.VaultFilter
import com.grabbit.downloader.data.WhatsAppStatus
import com.grabbit.downloader.ui.GrabbitUiState
import org.junit.Test
import com.grabbit.downloader.ui.player.progressFraction
import kotlin.test.assertEquals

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
    fun progressIsAlwaysAValidFractionEvenWithoutALength() {
        assertEquals(0f, progressFraction(0L, 0L))
        assertEquals(0f, progressFraction(5_000L, 0L))
        assertEquals(0f, progressFraction(5_000L, -1L))
        assertEquals(0.5f, progressFraction(4_000L, 8_000L))
        assertEquals(1f, progressFraction(9_000L, 8_000L))
    }

    @Test
    fun statusesPlayWithoutBeingSaved() {
        fun status(name: String, category: MediaCategory) =
            WhatsAppStatus(uri = "content://x/$name", name = name, category = category, modifiedMs = 1L, source = "whatsapp:$name")
        val state = GrabbitUiState(
            selectedTab = MainTab.STATUS,
            statuses = listOf(
                status("a.mp4", MediaCategory.VIDEO),
                status("b.jpg", MediaCategory.IMAGE),
                status("c.mp4", MediaCategory.VIDEO),
            ),
        )
        assertEquals(listOf("whatsapp:b.jpg"), state.copy(statusFilter = VaultFilter.IMAGES).queueFor("whatsapp:b.jpg"))

        val videos = state.copy(statusFilter = VaultFilter.VIDEOS)
        val playing = videos.copy(playerQueue = videos.queueFor("whatsapp:c.mp4"))
        assertEquals(listOf("content://x/a.mp4", "content://x/c.mp4"), playing.playerItems.map { it.localFilePath })
        assertEquals(listOf(true, true), playing.playerItems.map { it.isPreview })

        assertEquals(SaveState.NOT_SAVED, playing.saveStateOf("whatsapp:c.mp4"))
        assertEquals(SaveState.SAVING, playing.copy(savingStatuses = setOf("whatsapp:c.mp4")).saveStateOf("whatsapp:c.mp4"))
        val copy = playing.playerItems[1].copy(id = "saved", localFilePath = "/vault/c.mp4")
        val saved = playing.copy(appState = PersistedAppState(savedItems = listOf(copy)))
        assertEquals(SaveState.SAVED, saved.saveStateOf("whatsapp:c.mp4"))
        val busy = saved.copy(savingStatuses = setOf("whatsapp:a.mp4", "whatsapp:c.mp4"))
        assertEquals(busy.statuses.associate { it.source to busy.saveStateOf(it.source) }, busy.saveStatesOf(busy.statuses))
        // Saving must not swap the file under the player
        assertEquals(playing.playerItems, saved.playerItems)
    }
}
