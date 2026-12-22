package com.grabbit.downloader.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

object MediaThumbnailHelper {

    private const val MAX_THUMB_DIM = 480
    private const val MAX_THUMB_BYTES = 8 * 1024 * 1024
    private const val JPEG_QUALITY = 85

    private val memoryCache = object : LruCache<String, Bitmap>(12 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.allocationByteCount / 1024).coerceAtLeast(1)
    }

    private val loadSemaphore = Semaphore(3)

    private val defaultClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    fun thumbsDir(context: Context): File =
        File(File(context.filesDir, "vault"), ".thumbs").apply { mkdirs() }

    fun thumbFileFor(context: Context, id: String): File =
        File(thumbsDir(context), "${sanitizeId(id)}.jpg")

    fun getMemoryCached(id: String): Bitmap? {
        if (id.isBlank()) return null
        val cached = memoryCache.get(id) ?: return null
        return if (!cached.isRecycled) cached else null
    }

    fun evict(context: Context, id: String, customPath: String = "") {
        if (id.isNotBlank()) {
            memoryCache.remove(id)
            runCatching { thumbFileFor(context, id).delete() }
        }
        if (customPath.isNotBlank()) {
            runCatching {
                val file = File(customPath)
                if (file.parentFile?.name == ".thumbs" && file.exists()) {
                    file.delete()
                }
            }
        }
    }

    fun clearAll(context: Context) {
        memoryCache.evictAll()
        runCatching {
            val dir = thumbsDir(context)
            dir.deleteRecursively()
            dir.mkdirs()
        }
    }

    fun downloadAndCacheThumbnail(
        context: Context,
        id: String,
        primaryUrl: String,
        fallbackUrl: String = "",
        client: OkHttpClient = defaultClient,
    ): File? {
        if (id.isBlank()) return null
        val candidates = listOf(primaryUrl, fallbackUrl)
            .map { it.trim() }
            .filter { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }
            .distinct()

        for (url in candidates) {
            val bytes = fetchImageBytes(url, client) ?: continue
            val decoded = decodeSampledBitmap(bytes, MAX_THUMB_DIM) ?: continue
            val target = thumbFileFor(context, id)
            val saved = saveBitmapToFile(decoded, target)
            if (saved != null) {
                memoryCache.put(id, decoded)
                return saved
            }
        }
        return null
    }

    fun extractThumbnailFromMediaFile(file: File, maxDim: Int = MAX_THUMB_DIM): Bitmap? {
        if (!file.exists() || file.length() == 0L) return null
        if (LinkMetadataHelper.isImageExtension(file.extension)) {
            decodeFileBitmap(file, maxDim)?.let { return it }
        }
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)

            val embedded = runCatching { retriever.embeddedPicture }.getOrNull()
            if (embedded != null && embedded.isNotEmpty()) {
                val artwork = decodeSampledBitmap(embedded, maxDim)
                if (artwork != null) return artwork
            }

            val hasVideoRaw = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val hasVideo = hasVideoRaw.equals("yes", ignoreCase = true) || (width > 0 && height > 0)
            if (!hasVideo) return null

            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val targetTimeUs = if (durationMs > 0L) minOf(1_000_000L, (durationMs * 1000L) / 3L) else 0L

            val frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(
                    targetTimeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    maxDim,
                    maxDim,
                ) ?: retriever.getScaledFrameAtTime(
                    -1L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    maxDim,
                    maxDim,
                )
            } else {
                val rawFrame = retriever.getFrameAtTime(
                    targetTimeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                ) ?: retriever.getFrameAtTime()
                rawFrame?.let { scaleDown(it, maxDim) }
            }
            frame?.let { scaleDown(it, maxDim) }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun ensureThumbnailForLocalFile(
        context: Context,
        id: String,
        mediaFile: File,
        thumbnailUrl: String = "",
        sourceUrl: String = "",
        client: OkHttpClient = defaultClient,
    ): File? {
        if (id.isBlank()) return null
        val target = thumbFileFor(context, id)
        if (target.exists() && target.length() > 0L) {
            if (getMemoryCached(id) == null) {
                decodeFileBitmap(target, MAX_THUMB_DIM)?.let { memoryCache.put(id, it) }
            }
            return target
        }

        if (LinkMetadataHelper.isImageExtension(mediaFile.extension)) {
            val fromImage = decodeFileBitmap(mediaFile, MAX_THUMB_DIM)
            if (fromImage != null) {
                val saved = saveBitmapToFile(fromImage, target)
                if (saved != null) {
                    memoryCache.put(id, fromImage)
                    return saved
                }
            }
        }

        if (thumbnailUrl.isNotBlank()) {
            val remote = downloadAndCacheThumbnail(
                context = context,
                id = id,
                primaryUrl = thumbnailUrl,
                fallbackUrl = LinkMetadataHelper.deriveFallbackThumbnailUrl(sourceUrl),
                client = client,
            )
            if (remote != null) return remote
        }

        val extracted = extractThumbnailFromMediaFile(mediaFile, MAX_THUMB_DIM)
        if (extracted != null) {
            val saved = saveBitmapToFile(extracted, target)
            if (saved != null) {
                memoryCache.put(id, extracted)
                return saved
            }
        }

        val immediate = LinkMetadataHelper.deriveImmediateThumbnailUrl(sourceUrl)
        if (immediate.isNotBlank()) {
            return downloadAndCacheThumbnail(
                context = context,
                id = id,
                primaryUrl = immediate,
                fallbackUrl = LinkMetadataHelper.deriveFallbackThumbnailUrl(sourceUrl),
                client = client,
            )
        }
        return null
    }

    suspend fun loadOrGenerateBitmap(
        context: Context,
        id: String,
        localFilePath: String,
        thumbnailPath: String,
        thumbnailUrl: String,
        sourceUrl: String,
    ): Bitmap? = withContext(Dispatchers.IO) {
        getMemoryCached(id)?.let { return@withContext it }

        loadSemaphore.withPermit {
            getMemoryCached(id)?.let { return@withPermit it }

            val diskFile = sequenceOf(
                thumbnailPath.takeIf { it.isNotBlank() }?.let(::File),
                id.takeIf { it.isNotBlank() }?.let { thumbFileFor(context, it) },
            ).firstOrNull { it != null && it.exists() && it.length() > 0L }

            if (diskFile != null) {
                decodeFileBitmap(diskFile, MAX_THUMB_DIM)?.let { bmp ->
                    memoryCache.put(id, bmp)
                    return@withPermit bmp
                }
            }

            if (localFilePath.isNotBlank()) {
                val mediaFile = File(localFilePath)
                if (mediaFile.exists() && mediaFile.length() > 0L) {
                    val extracted = extractThumbnailFromMediaFile(mediaFile, MAX_THUMB_DIM)
                    if (extracted != null) {
                        if (id.isNotBlank()) {
                            saveBitmapToFile(extracted, thumbFileFor(context, id))
                            memoryCache.put(id, extracted)
                        }
                        return@withPermit extracted
                    }
                }
            }

            val primary = thumbnailUrl.ifBlank { LinkMetadataHelper.deriveImmediateThumbnailUrl(sourceUrl) }
            val fallback = if (primary.contains("/mqdefault.jpg")) {
                primary.replace("/mqdefault.jpg", "/hqdefault.jpg")
            } else {
                LinkMetadataHelper.deriveFallbackThumbnailUrl(sourceUrl)
            }
            if (primary.isNotBlank() && id.isNotBlank()) {
                val downloaded = downloadAndCacheThumbnail(
                    context = context,
                    id = id,
                    primaryUrl = primary,
                    fallbackUrl = fallback,
                )
                if (downloaded != null) {
                    return@withPermit getMemoryCached(id)
                        ?: decodeFileBitmap(downloaded, MAX_THUMB_DIM)?.also { memoryCache.put(id, it) }
                }
            }
            null
        }
    }

    private fun sanitizeId(id: String): String {
        val cleaned = id.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80)
        return cleaned.ifBlank { "thumb" }
    }

    private fun fetchImageBytes(url: String, client: OkHttpClient): ByteArray? = runCatching {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", LinkMetadataHelper.BROWSER_USER_AGENT)
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            val body = response.body ?: return@use null
            val contentLength = body.contentLength()
            if (contentLength > MAX_THUMB_BYTES) return@use null
            val stream = body.byteStream()
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read == -1) break
                total += read
                if (total > MAX_THUMB_BYTES) return@use null
                out.write(buffer, 0, read)
            }
            out.toByteArray().takeIf { it.isNotEmpty() }
        }
    }.getOrNull()

    private fun decodeSampledBitmap(bytes: ByteArray, maxDim: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

        val sampleOptions = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, sampleOptions) ?: return@runCatching null
        scaleDown(decoded, maxDim)
    }.getOrNull()

    fun decodeFileBitmap(file: File, maxDim: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

        val sampleOptions = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, sampleOptions) ?: return@runCatching null
        scaleDown(decoded, maxDim)
    }.getOrNull()

    private fun calculateInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var sample = 1
        while ((width / sample) > maxDim * 2 || (height / sample) > maxDim * 2) {
            sample *= 2
        }
        return sample.coerceAtLeast(1)
    }

    private fun scaleDown(bitmap: Bitmap, maxDim: Int): Bitmap {
        val maxSide = maxOf(bitmap.width, bitmap.height)
        if (maxSide <= maxDim || maxSide <= 0) return bitmap
        val ratio = maxDim.toFloat() / maxSide.toFloat()
        val targetW = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val targetH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
        if (scaled !== bitmap) {
            bitmap.recycle()
        }
        return scaled
    }

    private fun saveBitmapToFile(bitmap: Bitmap, target: File): File? = runCatching {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        FileOutputStream(tmp).use { out ->
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) {
                return@runCatching null
            }
            out.flush()
        }
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        target
    }.getOrNull()
}
