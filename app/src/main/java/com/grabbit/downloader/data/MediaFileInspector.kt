package com.grabbit.downloader.data

import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import java.io.File

data class MediaFileMetadata(
    val durationSeconds: Int = 0,
    val resolution: String = "",
    val hasVideo: Boolean = false,
    val title: String? = null,
)

object MediaFileInspector {

    fun inspect(file: File): MediaFileMetadata {
        if (!file.exists() || file.length() == 0L) return MediaFileMetadata()
        if (LinkMetadataHelper.isImageExtension(file.extension)) {
            return inspectImage(file)
        }
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val hasVideoRaw = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)
            val hasVideo = hasVideoRaw.equals("yes", ignoreCase = true) || (width > 0 && height > 0)
            val embeddedTitle = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }
            val resolution = if (width > 0 && height > 0) "${width}×${height}" else ""
            MediaFileMetadata(
                durationSeconds = ((durationMs + 500L) / 1000L).toInt().coerceAtLeast(0),
                resolution = resolution,
                hasVideo = hasVideo,
                title = embeddedTitle,
            )
        } catch (_: Exception) {
            inspectImage(file)
        } finally {
            runCatching { retriever.release() }
        }
    }

    /** Reads real pixel dimensions from an image header without decoding the full bitmap. */
    fun inspectImage(file: File): MediaFileMetadata = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val resolution = if (bounds.outWidth > 0 && bounds.outHeight > 0) {
            "${bounds.outWidth}×${bounds.outHeight}"
        } else {
            ""
        }
        MediaFileMetadata(resolution = resolution)
    }.getOrDefault(MediaFileMetadata())

    fun isDecodableImage(file: File): Boolean = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        bounds.outWidth > 0 && bounds.outHeight > 0
    }.getOrDefault(false)
}
