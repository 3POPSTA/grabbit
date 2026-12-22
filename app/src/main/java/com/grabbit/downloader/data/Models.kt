package com.grabbit.downloader.data

import kotlinx.serialization.Serializable

@Serializable
enum class MainTab(val label: String) {
    HOME("Home"),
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

@Serializable
enum class AudioOutputFormat(val ext: String) {
    M4A_ORIGINAL("m4a"),
    MP3_HIGH("mp3"),
    MP3_COMPACT("mp3"),
}

@Serializable
data class TransferItem(
    val id: String,
    val title: String,
    val sourceUrl: String,
    val category: MediaCategory,
    val videoQuality: VideoQuality = VideoQuality.CLEAR_HD,
    val progressPercent: Int = 0,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val etaSeconds: Long = -1L,
    val status: TransferStatus = TransferStatus.ACTIVE,
    val statusPhase: String? = null,
    val waitingForWifi: Boolean = false,
    val localFilePath: String = "",
    val thumbnailUrl: String = "",
    val thumbnailPath: String = "",
    val qualityLabel: String = "",
    val speedBytesPerSec: Long = 0L,
    val audioFormat: AudioOutputFormat = AudioOutputFormat.MP3_HIGH,
    val maxShortSide: Int? = null,
    val formatId: String? = null,
    val hasAudioTrack: Boolean = true,
    val directMediaUrl: String = "",
    val extractionUrl: String = "",
    val refererUrl: String = "",
    val infoJsonPath: String = "",
    val errorMessage: String? = null,
    val createdAtMs: Long = 0L,
    val directAsIs: Boolean = false,
) {
    fun friendlyStatusText(): String {
        val prefix = if (qualityLabel.isNotBlank()) "$qualityLabel • " else ""
        val speedSuffix = if (speedBytesPerSec > 0L && status == TransferStatus.ACTIVE && statusPhase != "Finishing up") {
            " • ${LinkMetadataHelper.formatBytes(speedBytesPerSec)}/s"
        } else {
            ""
        }
        return when (status) {
            TransferStatus.PAUSED -> if (waitingForWifi) "Waiting for Wi-Fi" else "${prefix}Paused ($progressPercent%)"
            TransferStatus.FAILED -> errorMessage ?: "Could not save — tap Resume to retry"
            TransferStatus.ACTIVE -> when {
                !statusPhase.isNullOrBlank() && progressPercent == 0 -> "$prefix$statusPhase"
                statusPhase == "Finishing up" -> "${prefix}Almost ready ($progressPercent%)"
                progressPercent == 0 && totalBytes <= 0L && downloadedBytes > 0L ->
                    "${prefix}Grabbing • ${LinkMetadataHelper.formatBytes(downloadedBytes)}$speedSuffix"
                progressPercent < 15 -> "${prefix}Starting ($progressPercent%)$speedSuffix"
                progressPercent in 45..60 -> "${prefix}Halfway done ($progressPercent%)$speedSuffix"
                progressPercent >= 85 -> "${prefix}Almost ready ($progressPercent%)$speedSuffix"
                else -> "${prefix}Grabbing ($progressPercent%)$speedSuffix"
            }
        }
    }
}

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
    val audioFormat: AudioOutputFormat = AudioOutputFormat.MP3_HIGH,
    val directDownloadUrl: String = "",
) {
    val sizeBadgeText: String
        get() = if (estimatedSizeBytes > 0L) LinkMetadataHelper.formatBytes(estimatedSizeBytes) else ""
}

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
) {
    fun optionsFor(category: MediaCategory): List<QualityOption> = when (category) {
        MediaCategory.VIDEO -> videoOptions
        MediaCategory.MUSIC -> audioOptions
        MediaCategory.IMAGE -> imageOptions
    }

    val availableCategories: List<MediaCategory>
        get() = listOf(MediaCategory.VIDEO, MediaCategory.MUSIC, MediaCategory.IMAGE)
            .filter { optionsFor(it).isNotEmpty() }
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
