package com.grabbit.downloader.data

import kotlinx.serialization.Serializable
import java.util.Locale

enum class MainTab(val label: String) {
    HOME("Grab"),
    DOWNLOADS("Downloads"),
    SETTINGS("Settings"),
}

@Serializable
enum class MediaCategory {
    VIDEO,
    MUSIC,
    IMAGE,
}

@Serializable
enum class VideoQuality(val label: String) {
    CLEAR_HD("Clear (HD)"),
    SMALLER_FILE("Smaller file"),
}

@Serializable
enum class TransferStatus {
    ACTIVE,
    PAUSED,
    FAILED,
}

// These mirror `rust/src/models.rs`, which fills them in.

@Serializable
data class TransferItem(
    val id: String,
    val title: String,
    val sourceUrl: String,
    val category: MediaCategory,
    val progressPercent: Int = 0,
    val status: TransferStatus = TransferStatus.ACTIVE,
    val statusPhase: String? = null,
    val statusText: String = "",
    val localFilePath: String = "",
    val thumbnailUrl: String = "",
    val thumbnailPath: String = "",
)

@Serializable
data class QualityOption(
    val id: String,
    val label: String,
    val shortBadge: String,
    val subtitle: String,
    val category: MediaCategory,
    val maxShortSide: Int? = null,
    val formatId: String? = null,
    val hasAudioTrack: Boolean = true,
    val estimatedSizeBytes: Long = 0L,
    val audioFormat: String = "MP3_HIGH",
    val directDownloadUrl: String = "",
    val sizeBadgeText: String = "",
)

@Serializable
data class LinkAnalysisUiModel(
    val url: String,
    val resolvedUrl: String = url,
    val title: String,
    val platform: String,
    val thumbnailUrl: String = "",
    val durationSeconds: Int = 0,
    val isInspecting: Boolean = false,
    val isDirectFile: Boolean = false,
    val directFileUrl: String = "",
    val scrapedMediaUrl: String = "",
    val scrapedIsManifest: Boolean = false,
    val scrapedReferer: String = "",
    val infoJsonPath: String = "",
    val videoOptions: List<QualityOption> = emptyList(),
    val audioOptions: List<QualityOption> = emptyList(),
    val imageOptions: List<QualityOption> = emptyList(),
    val errorMessage: String? = null,
    val defaultCategory: MediaCategory? = null,
    val defaultVideoOption: String = "",
    val defaultAudioOption: String = "",
    val defaultImageOption: String = "",
) {
    fun optionsFor(category: MediaCategory): List<QualityOption> = when (category) {
        MediaCategory.VIDEO -> videoOptions
        MediaCategory.MUSIC -> audioOptions
        MediaCategory.IMAGE -> imageOptions
    }

    fun defaultOptionFor(category: MediaCategory): String = when (category) {
        MediaCategory.VIDEO -> defaultVideoOption
        MediaCategory.MUSIC -> defaultAudioOption
        MediaCategory.IMAGE -> defaultImageOption
    }

    val availableCategories: List<MediaCategory>
        get() = MediaCategory.entries.filter { optionsFor(it).isNotEmpty() }
}

@Serializable
data class SavedMediaItem(
    val id: String,
    val title: String,
    val category: MediaCategory,
    val sizeLabel: String,
    val sizeBytes: Long,
    val formatLabel: String,
    val dateLabel: String,
    val savedTimestampMs: Long,
    val sourceUrl: String,
    val localFilePath: String,
    val durationSeconds: Int,
    val isFavorite: Boolean = false,
    val platform: String = "",
    val resolution: String = "",
    val mediaStoreUri: String? = null,
    val thumbnailUrl: String = "",
    val thumbnailPath: String = "",
) {
    val metadataText: String
        get() = "$sizeLabel | $formatLabel | $dateLabel"
}

@Serializable
data class AppSettings(
    val wifiOnly: Boolean = true,
    val autoPasteLinks: Boolean = true,
    val keepMusicPlaying: Boolean = true,
    val videoQuality: VideoQuality = VideoQuality.CLEAR_HD,
    val notifyWhenSaved: Boolean = true,
    val darkMode: Boolean = false,
    val dynamicColor: Boolean = false,
    val autoScroll: Boolean = false,
)

@Serializable
data class PersistedAppState(
    val settings: AppSettings = AppSettings(),
    val savedItems: List<SavedMediaItem> = emptyList(),
    val activeTransfers: List<TransferItem> = emptyList(),
)

enum class VaultFilter {
    ALL,
    VIDEOS,
    MUSIC,
    IMAGES,
}

fun formatDuration(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    return String.format(Locale.US, "%d:%02d", safe / 60, safe % 60)
}
