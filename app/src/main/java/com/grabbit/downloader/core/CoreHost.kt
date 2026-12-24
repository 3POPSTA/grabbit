package com.grabbit.downloader.core

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.grabbit.downloader.data.DownloadNotifier
import com.grabbit.downloader.data.MediaCategory
import com.grabbit.downloader.data.MediaStoreExporter
import com.grabbit.downloader.data.MediaThumbnailHelper
import com.grabbit.downloader.data.RenderedPageImageFinder
import com.grabbit.downloader.data.StatusFolders
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.io.File

/** What the engine asks of Android. Called by name from Rust (`rust/src/android.rs`), on the engine's own threads. */
class CoreHost(
    private val context: Context,
    private val onState: (json: String, full: Boolean) -> Unit,
) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    fun show(json: String, full: Boolean) = onState(json, full)

    fun isOnline(): Boolean =
        capabilities()?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ?: false

    fun isUnmetered(): Boolean {
        val network = capabilities() ?: return false
        return network.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            network.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
            network.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private fun capabilities(): NetworkCapabilities? =
        connectivity.activeNetwork?.let(connectivity::getNetworkCapabilities)

    fun renderPage(url: String): String? = runBlocking { RenderedPageImageFinder.find(context, url) }

    /** Length, size and title of a finished video or song, as JSON. Null when Android cannot read the file. */
    fun inspect(path: String): String? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(path)
            fun read(key: Int) = retriever.extractMetadata(key)
            val durationMs = read(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val width = read(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val height = read(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            JSONObject()
                .put("durationSeconds", (durationMs + 500L) / 1000L)
                .put("resolution", if (width > 0 && height > 0) "$width×$height" else "")
                .put("title", read(MediaMetadataRetriever.METADATA_KEY_TITLE))
                .toString()
        } finally {
            retriever.release()
        }
    }

    fun cacheThumbnail(id: String, url: String, fallbackUrl: String): String? =
        MediaThumbnailHelper.downloadAndCacheThumbnail(context, id, url, fallbackUrl)?.absolutePath

    fun thumbnailForFile(id: String, path: String, url: String, sourceUrl: String): String? =
        MediaThumbnailHelper.ensureThumbnailForLocalFile(context, id, File(path), url, sourceUrl)?.absolutePath

    fun removeThumbnail(id: String, path: String) = MediaThumbnailHelper.evict(context, id, path)

    fun addToGallery(path: String, name: String, mime: String, category: String): String? =
        MediaStoreExporter.add(context, File(path), name, mime, MediaCategory.valueOf(category))

    fun renameInGallery(uri: String, name: String) = MediaStoreExporter.rename(context, uri, name)

    fun removeFromGallery(uri: String) = MediaStoreExporter.remove(context, uri)

    fun listFolder(tree: String, folder: String): String? = StatusFolders.list(context, tree, folder)

    fun openDocument(uri: String): Int = StatusFolders.open(context, uri)

    fun announceSaved(id: String, title: String, category: String) =
        DownloadNotifier.notifySaved(context, id, title, MediaCategory.valueOf(category))
}
