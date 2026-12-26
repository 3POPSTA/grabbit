package com.grabbit.downloader.data

import kotlinx.serialization.Serializable
import java.util.Locale

enum class MainTab(val label: String) {
    HOME("Grab"),
    STATUS("Status"),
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
enum class ThemeMode {
    LIGHT,

    /** Dark, but soft. */
    DUSK,
    DARK,

    /** Black pixels are off on an OLED screen. */
    BLACK,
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
    val part: Int = 0,
    /** The files of a post or list with more than one. */
    val items: List<LinkAnalysisUiModel> = emptyList(),
    val isPost: Boolean = false,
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

    /** A status played straight from WhatsApp's folder, without a copy in the library. */
    val isPreview: Boolean
        get() = localFilePath.startsWith("content://")
}

enum class SaveState {
    NOT_SAVED,
    SAVING,
    SAVED,
}

/** A WhatsApp status on this phone. [source] equals the `sourceUrl` of its saved copy. */
@Serializable
data class WhatsAppStatus(
    val uri: String,
    val name: String,
    val category: MediaCategory,
    val modifiedMs: Long,
    val source: String,
) {
    /** What the player needs to show it. */
    fun asPreview() = SavedMediaItem(
        id = source,
        title = "WhatsApp ${if (category == MediaCategory.IMAGE) "photo" else if (category == MediaCategory.MUSIC) "audio" else "video"}",
        category = category,
        sizeLabel = "",
        sizeBytes = 0L,
        formatLabel = "",
        dateLabel = "",
        savedTimestampMs = modifiedMs,
        sourceUrl = source,
        localFilePath = uri,
        durationSeconds = 0,
        platform = "WhatsApp",
    )
}

@Serializable
data class AppSettings(
    val wifiOnly: Boolean = true,
    val autoPasteLinks: Boolean = true,
    val keepMusicPlaying: Boolean = true,
    val videoQuality: VideoQuality = VideoQuality.CLEAR_HD,
    val notifyWhenSaved: Boolean = true,
    /** What versions before 1.4 stored. It decides until a [theme] is chosen. */
    val darkMode: Boolean = false,
    val theme: ThemeMode? = null,
    val dynamicColor: Boolean = false,
    val autoScroll: Boolean = false,
) {
    val themeMode: ThemeMode
        get() = theme ?: if (darkMode) ThemeMode.DARK else ThemeMode.LIGHT
}

@Serializable
data class PersistedAppState(
    val settings: AppSettings = AppSettings(),
    val savedItems: List<SavedMediaItem> = emptyList(),
    val activeTransfers: List<TransferItem> = emptyList(),
)

enum class VaultFilter(val label: String, private val category: MediaCategory?) {
    ALL("All", null),
    VIDEOS("Videos", MediaCategory.VIDEO),
    MUSIC("Music", MediaCategory.MUSIC),
    IMAGES("Images", MediaCategory.IMAGE),
    ;

    fun matches(category: MediaCategory): Boolean = this.category == null || this.category == category
}

fun formatDuration(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    return String.format(Locale.US, "%d:%02d", safe / 60, safe % 60)
}
