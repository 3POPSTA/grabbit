package com.grabbit.downloader.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileInputStream
import java.util.Locale

object MediaStoreExporter {

    fun exportToGallery(context: Context, file: File, displayTitle: String, category: MediaCategory): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        if (!file.exists() || file.length() == 0L) return null

        val ext = file.extension.lowercase(Locale.US)
        val isAudio = category == MediaCategory.MUSIC
        val isImage = category == MediaCategory.IMAGE
        val mime = when (ext) {
            "mp4", "m4v" -> "video/mp4"
            "webm" -> "video/webm"
            "mkv" -> "video/x-matroska"
            "mov" -> "video/quicktime"
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "wav" -> "audio/wav"
            "ogg", "opus" -> "audio/ogg"
            "flac" -> "audio/flac"
            else -> when {
                isImage || LinkMetadataHelper.isImageExtension(ext) -> LinkMetadataHelper.imageMimeForExtension(ext)
                isAudio -> "audio/*"
                else -> "video/*"
            }
        }

        val collection = when {
            isImage -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            isAudio -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            else -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val relativePath = when {
            isImage -> "${Environment.DIRECTORY_PICTURES}/Grabbit"
            isAudio -> "${Environment.DIRECTORY_MUSIC}/Grabbit"
            else -> "${Environment.DIRECTORY_MOVIES}/Grabbit"
        }
        val safeName = LinkMetadataHelper.sanitizeFileName(displayTitle, "Grabbit Media")
        val fileName = if (ext.isNotEmpty()) "$safeName.$ext" else safeName

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val resolver = context.contentResolver
        val uri = runCatching { resolver.insert(collection, values) }.getOrNull() ?: return null
        return try {
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(file).use { input ->
                    input.copyTo(out, bufferSize = 32 * 1024)
                }
            } ?: throw IllegalStateException("Could not open MediaStore output stream")

            val commit = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(uri, commit, null, null)
            uri.toString()
        } catch (_: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }

    fun renameInMediaStore(context: Context, uriString: String?, newTitle: String, ext: String) {
        if (uriString.isNullOrBlank()) return
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return
        val safeName = LinkMetadataHelper.sanitizeFileName(newTitle, "Grabbit Media")
        val displayName = if (ext.isNotBlank()) "$safeName.$ext" else safeName
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
        }
        runCatching { context.contentResolver.update(uri, values, null, null) }
    }

    fun deleteFromMediaStore(context: Context, uriString: String?) {
        if (uriString.isNullOrBlank()) return
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return
        runCatching { context.contentResolver.delete(uri, null, null) }
    }
}
