package com.grabbit.downloader

import com.grabbit.downloader.data.AppSettings
import com.grabbit.downloader.data.MainTab
import com.grabbit.downloader.data.MediaCategory
import com.grabbit.downloader.data.PersistedAppState
import com.grabbit.downloader.data.SavedMediaItem
import com.grabbit.downloader.data.ThemeMode
import com.grabbit.downloader.data.VideoQuality
import com.grabbit.downloader.data.formatDuration
import com.grabbit.downloader.ui.GrabbitUiState
import kotlinx.serialization.json.Json
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class GrabbitLogicTest {

    @Test
    fun recentItemsAndFavoriteSearch_behaveProperly() {
        fun item(id: String, title: String, ts: Long, fav: Boolean = false, platform: String = "YouTube") = SavedMediaItem(
            id = id,
            title = title,
            category = MediaCategory.VIDEO,
            sizeLabel = "10.0 MB",
            sizeBytes = 10_485_760L,
            formatLabel = "MP4",
            dateLabel = "Dec 22",
            savedTimestampMs = ts,
            sourceUrl = "https://example.com/$id.mp4",
            localFilePath = "/tmp/$id.mp4",
            durationSeconds = 120,
            isFavorite = fav,
            platform = platform,
        )

        val items = listOf(
            item("1", "First", 1000L, platform = "TikTok"),
            item("2", "Second", 2000L, fav = true, platform = "YouTube"),
            item("3", "Third", 3000L, platform = "Instagram"),
            item("4", "Fourth", 4000L, platform = "YouTube"),
            item("0", "Oldest", 500L, platform = "Vimeo"),
        )
        val ui = GrabbitUiState(appState = PersistedAppState(savedItems = items))
        assertEquals(listOf("Fourth", "Third", "Second", "First"), ui.recentSavedItems.map { it.title })
        assertEquals(listOf("Second"), ui.copy(vaultSearchQuery = "favorite").filteredVaultItems.map { it.title })
        assertEquals(listOf("First"), ui.copy(vaultSearchQuery = "tiktok").filteredVaultItems.map { it.title })
    }

    @Test
    fun mainTabs_haveExpectedLabelsAndDefault() {
        assertEquals(listOf("Grab", "Status", "Downloads", "Settings"), MainTab.entries.map { it.label })
        assertEquals(MainTab.HOME, GrabbitUiState().selectedTab)
    }

    @Test
    fun stateFromTheEngineIsRead() {
        val json = Json { ignoreUnknownKeys = true }
        val state = json.decodeFromString<PersistedAppState>(
            """{"settings":{"wifiOnly":false,"videoQuality":"SMALLER_FILE"},"savedItems":[],"activeTransfers":[
                {"id":"t","title":"S","sourceUrl":"u","category":"MUSIC","progressPercent":40,"status":"PAUSED",
                "statusPhase":null,"statusText":"Paused (40%)","somethingNew":1}]}""",
        )
        assertFalse(state.settings.wifiOnly)
        assertEquals(VideoQuality.SMALLER_FILE, state.settings.videoQuality)
        assertEquals("Paused (40%)", state.activeTransfers.single().statusText)
        assertEquals("2:45", formatDuration(165))
    }

    @Test
    fun themeOfOlderVersionsIsKept_untilOneIsChosen() {
        assertEquals(ThemeMode.LIGHT, AppSettings().themeMode)
        assertEquals(ThemeMode.DARK, AppSettings(darkMode = true).themeMode)
        assertEquals(ThemeMode.BLACK, AppSettings(darkMode = true, theme = ThemeMode.BLACK).themeMode)
        val json = Json { encodeDefaults = true }
        assertEquals(ThemeMode.DUSK, json.decodeFromString<AppSettings>(json.encodeToString(AppSettings(theme = ThemeMode.DUSK))).themeMode)
    }
}
