package com.grabbit.downloader.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileInputStream

/** Puts finished files in the phone's shared Movies, Music and Pictures folders. */
object MediaStoreExporter {

    fun add(context: Context, file: File, name: String, mime: String, category: MediaCategory): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        if (!file.exists() || file.length() == 0L) return null

        val volume = MediaStore.VOLUME_EXTERNAL_PRIMARY
        val (collection, folder) = when (category) {
            MediaCategory.IMAGE -> MediaStore.Images.Media.getContentUri(volume) to Environment.DIRECTORY_PICTURES
            MediaCategory.MUSIC -> MediaStore.Audio.Media.getContentUri(volume) to Environment.DIRECTORY_MUSIC
            MediaCategory.VIDEO -> MediaStore.Video.Media.getContentUri(volume) to Environment.DIRECTORY_MOVIES
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/Grabbit")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val resolver = context.contentResolver
        val uri = runCatching { resolver.insert(collection, values) }.getOrNull() ?: return null
        return try {
            resolver.openFileDescriptor(uri, "w")!!.use { target ->
                FileInputStream(file).use { source ->
                    // The system copies between the two files itself, so nothing passes through the app's memory
                    android.os.FileUtils.copy(source.fd, target.fileDescriptor)
                }
            }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            uri.toString()
        } catch (_: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }

    fun rename(context: Context, uri: String, name: String) {
        val values = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, name) }
        runCatching { context.contentResolver.update(Uri.parse(uri), values, null, null) }
    }

    fun remove(context: Context, uri: String) {
        runCatching { context.contentResolver.delete(Uri.parse(uri), null, null) }
    }
}
