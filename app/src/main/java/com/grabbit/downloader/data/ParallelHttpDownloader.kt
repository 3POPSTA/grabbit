package com.grabbit.downloader.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

object ParallelHttpDownloader {

    private const val PARALLEL_THRESHOLD_BYTES = 1_048_576L // 1 MB
    private const val CHUNK_COUNT = 4
    private const val BUFFER_BYTES = 64 * 1024
    private const val PROGRESS_INTERVAL_MS = 120L
    private const val SPEED_WINDOW_MS = 250L

    data class DownloadResult(
        val delegatedToExtractor: Boolean = false,
        val pausedOrCanceled: Boolean = false,
        val downloadedBytes: Long = 0L,
        val totalBytes: Long = -1L,
        val contentType: String = "",
        val contentDisposition: String? = null,
    )

    suspend fun download(
        url: String,
        partFile: File,
        client: OkHttpClient,
        referer: String = "",
        isActive: () -> Boolean,
        onProgress: (
            downloadedBytes: Long,
            totalBytes: Long,
            speedBytesPerSec: Long,
            contentType: String,
            contentDisposition: String?,
        ) -> Unit,
    ): DownloadResult {
        val stageDir = partFile.parentFile ?: throw IOException("Missing staging directory")
        stageDir.mkdirs()
        val effectiveReferer = referer.ifBlank { LinkMetadataHelper.originReferer(url) }

        val metaFile = File(stageDir, "chunks.meta")
        val existingMetaTotal = if (metaFile.exists()) {
            runCatching { metaFile.readText(Charsets.UTF_8).trim().toLongOrNull() ?: -1L }.getOrDefault(-1L)
        } else {
            -1L
        }

        // Probe server headers + byte-range support when starting fresh or resuming parallel chunks
        val probe = probeServer(url, effectiveReferer, client)
        if (probe.isWebOrManifest) {
            return DownloadResult(delegatedToExtractor = true, contentType = probe.contentType)
        }

        val canUseParallel = probe.acceptsRanges &&
            probe.totalBytes >= PARALLEL_THRESHOLD_BYTES &&
            (!partFile.exists() || partFile.length() == 0L || existingMetaTotal == probe.totalBytes)

        if (canUseParallel) {
            if (existingMetaTotal != probe.totalBytes) {
                clearChunkFiles(stageDir, metaFile)
                metaFile.writeText(probe.totalBytes.toString(), Charsets.UTF_8)
            }
            return downloadParallelChunks(
                url = probe.resolvedUrl,
                stageDir = stageDir,
                partFile = partFile,
                metaFile = metaFile,
                totalBytes = probe.totalBytes,
                referer = effectiveReferer,
                contentType = probe.contentType,
                contentDisposition = probe.contentDisposition,
                client = client,
                isActive = isActive,
                onProgress = onProgress,
            )
        }

        clearChunkFiles(stageDir, metaFile)
        return downloadSingleStream(
            url = url,
            partFile = partFile,
            referer = effectiveReferer,
            client = client,
            isActive = isActive,
            onProgress = onProgress,
        )
    }

    private data class ProbeInfo(
        val resolvedUrl: String,
        val totalBytes: Long,
        val acceptsRanges: Boolean,
        val contentType: String,
        val contentDisposition: String?,
        val isWebOrManifest: Boolean,
    )

    private fun probeServer(
        url: String,
        referer: String,
        client: OkHttpClient,
    ): ProbeInfo {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", LinkMetadataHelper.BROWSER_USER_AGENT)
            .header("Range", "bytes=0-0")
        if (referer.isNotBlank()) builder.header("Referer", referer)

        return client.newCall(builder.build()).execute().use { response ->
            val contentType = response.header("Content-Type")?.lowercase(Locale.US).orEmpty()
            val isWebOrManifest = contentType.contains("text/html") ||
                contentType.contains("mpegurl") ||
                contentType.contains("dash+xml")
            if (!response.isSuccessful && response.code != 206 && !isWebOrManifest) {
                throw IOException("Server returned ${response.code}")
            }
            val contentRange = response.header("Content-Range")
            val totalFromRange = contentRange?.substringAfter('/', "")?.trim()?.toLongOrNull() ?: -1L
            val contentLen = response.header("Content-Length")?.toLongOrNull() ?: -1L
            val total = when {
                totalFromRange > 0L -> totalFromRange
                response.code == 200 && contentLen > 0L -> contentLen
                else -> -1L
            }
            val acceptsRanges = response.code == 206 ||
                response.header("Accept-Ranges")?.equals("bytes", ignoreCase = true) == true
            ProbeInfo(
                resolvedUrl = response.request.url.toString(),
                totalBytes = total,
                acceptsRanges = acceptsRanges,
                contentType = contentType,
                contentDisposition = response.header("Content-Disposition"),
                isWebOrManifest = isWebOrManifest,
            )
        }
    }

    private suspend fun downloadParallelChunks(
        url: String,
        stageDir: File,
        partFile: File,
        metaFile: File,
        totalBytes: Long,
        referer: String,
        contentType: String,
        contentDisposition: String?,
        client: OkHttpClient,
        isActive: () -> Boolean,
        onProgress: (Long, Long, Long, String, String?) -> Unit,
    ): DownloadResult = coroutineScope {
        val chunkSize = (totalBytes + CHUNK_COUNT - 1L) / CHUNK_COUNT
        val chunkFiles = (0 until CHUNK_COUNT).map { idx -> File(stageDir, "part_$idx.tmp") }
        val initialDone = chunkFiles.sumOf { if (it.exists()) it.length() else 0L }
        val downloadedAtomic = AtomicLong(initialDone)
        val lastReportMs = AtomicLong(0L)
        val speedAnchorMs = AtomicLong(System.currentTimeMillis())
        val speedAnchorBytes = AtomicLong(initialDone)
        val currentSpeed = AtomicLong(0L)

        val jobs = (0 until CHUNK_COUNT).map { idx ->
            async(Dispatchers.IO) {
                val rangeStart = idx * chunkSize
                if (rangeStart >= totalBytes) return@async true
                val rangeEnd = minOf(totalBytes - 1L, ((idx + 1) * chunkSize) - 1L)
                val expectedLen = (rangeEnd - rangeStart) + 1L
                val chunkFile = chunkFiles[idx]
                val already = if (chunkFile.exists()) chunkFile.length() else 0L
                if (already >= expectedLen) return@async true

                val reqStart = rangeStart + already
                val reqBuilder = Request.Builder()
                    .url(url)
                    .header("User-Agent", LinkMetadataHelper.BROWSER_USER_AGENT)
                    .header("Range", "bytes=$reqStart-$rangeEnd")
                if (referer.isNotBlank()) reqBuilder.header("Referer", referer)

                client.newCall(reqBuilder.build()).execute().use { response ->
                    if (!response.isSuccessful && response.code != 206) {
                        throw IOException("Chunk $idx failed (${response.code})")
                    }
                    val body = response.body ?: throw IOException("Empty chunk body")
                    val append = response.code == 206 && already > 0L
                    if (!append && already > 0L) {
                        downloadedAtomic.addAndGet(-already)
                    }
                    val completed = FileOutputStream(chunkFile, append).use { out ->
                        val buffer = ByteArray(BUFFER_BYTES)
                        val stream = body.byteStream()
                        while (true) {
                            if (!isActive()) return@use false
                            val read = stream.read(buffer)
                            if (read == -1) break
                            out.write(buffer, 0, read)
                            val totalNow = downloadedAtomic.addAndGet(read.toLong())
                            maybeEmitProgress(
                                downloadedNow = totalNow,
                                totalBytes = totalBytes,
                                contentType = contentType,
                                contentDisposition = contentDisposition,
                                lastReportMs = lastReportMs,
                                speedAnchorMs = speedAnchorMs,
                                speedAnchorBytes = speedAnchorBytes,
                                currentSpeed = currentSpeed,
                                onProgress = onProgress,
                            )
                        }
                        out.flush()
                        true
                    }
                    completed
                }
            }
        }

        val allFinished = jobs.awaitAll().all { it }
        if (!allFinished || !isActive()) {
            return@coroutineScope DownloadResult(
                pausedOrCanceled = true,
                downloadedBytes = downloadedAtomic.get(),
                totalBytes = totalBytes,
                contentType = contentType,
                contentDisposition = contentDisposition,
            )
        }

        // Merge chunks sequentially with 64 KB buffer
        FileOutputStream(partFile, false).use { out ->
            val buffer = ByteArray(BUFFER_BYTES)
            for (chunkFile in chunkFiles) {
                if (!chunkFile.exists()) continue
                FileInputStream(chunkFile).use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        out.write(buffer, 0, read)
                    }
                }
            }
            out.flush()
        }
        clearChunkFiles(stageDir, metaFile)

        DownloadResult(
            downloadedBytes = partFile.length(),
            totalBytes = totalBytes.coerceAtLeast(partFile.length()),
            contentType = contentType,
            contentDisposition = contentDisposition,
        )
    }

    private fun downloadSingleStream(
        url: String,
        partFile: File,
        referer: String,
        client: OkHttpClient,
        isActive: () -> Boolean,
        onProgress: (Long, Long, Long, String, String?) -> Unit,
    ): DownloadResult {
        val existingBytes = if (partFile.exists()) partFile.length() else 0L
        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", LinkMetadataHelper.BROWSER_USER_AGENT)
        if (referer.isNotBlank()) reqBuilder.header("Referer", referer)
        if (existingBytes > 0L) {
            reqBuilder.header("Range", "bytes=$existingBytes-")
        }

        return client.newCall(reqBuilder.build()).execute().use { response ->
            val contentType = response.header("Content-Type")?.lowercase(Locale.US).orEmpty()
            if (contentType.contains("text/html") ||
                contentType.contains("mpegurl") ||
                contentType.contains("dash+xml")
            ) {
                return@use DownloadResult(delegatedToExtractor = true, contentType = contentType)
            }
            if (!response.isSuccessful && response.code != 206) {
                throw IOException("Server returned ${response.code}")
            }

            val isResumed = response.code == 206 && existingBytes > 0L
            val contentDisposition = response.header("Content-Disposition")
            val body = response.body ?: throw IOException("Empty response")
            val contentLength = body.contentLength()
            val totalBytes = when {
                isResumed && contentLength > 0L -> existingBytes + contentLength
                contentLength > 0L -> contentLength
                else -> -1L
            }

            var downloaded = if (isResumed) existingBytes else 0L
            val lastReportMs = AtomicLong(0L)
            val speedAnchorMs = AtomicLong(System.currentTimeMillis())
            val speedAnchorBytes = AtomicLong(downloaded)
            val currentSpeed = AtomicLong(0L)

            FileOutputStream(partFile, isResumed).use { out ->
                val buffer = ByteArray(BUFFER_BYTES)
                val stream = body.byteStream()
                while (true) {
                    if (!isActive()) {
                        return@use DownloadResult(
                            pausedOrCanceled = true,
                            downloadedBytes = downloaded,
                            totalBytes = totalBytes,
                            contentType = contentType,
                            contentDisposition = contentDisposition,
                        )
                    }
                    val read = stream.read(buffer)
                    if (read == -1) break
                    out.write(buffer, 0, read)
                    downloaded += read
                    maybeEmitProgress(
                        downloadedNow = downloaded,
                        totalBytes = totalBytes,
                        contentType = contentType,
                        contentDisposition = contentDisposition,
                        lastReportMs = lastReportMs,
                        speedAnchorMs = speedAnchorMs,
                        speedAnchorBytes = speedAnchorBytes,
                        currentSpeed = currentSpeed,
                        onProgress = onProgress,
                    )
                }
                out.flush()
            }

            DownloadResult(
                downloadedBytes = downloaded,
                totalBytes = totalBytes.coerceAtLeast(downloaded),
                contentType = contentType,
                contentDisposition = contentDisposition,
            )
        }
    }

    private fun maybeEmitProgress(
        downloadedNow: Long,
        totalBytes: Long,
        contentType: String,
        contentDisposition: String?,
        lastReportMs: AtomicLong,
        speedAnchorMs: AtomicLong,
        speedAnchorBytes: AtomicLong,
        currentSpeed: AtomicLong,
        onProgress: (Long, Long, Long, String, String?) -> Unit,
    ) {
        val now = System.currentTimeMillis()
        val elapsedForSpeed = now - speedAnchorMs.get()
        if (elapsedForSpeed >= SPEED_WINDOW_MS) {
            val prevBytes = speedAnchorBytes.getAndSet(downloadedNow)
            speedAnchorMs.set(now)
            val delta = (downloadedNow - prevBytes).coerceAtLeast(0L)
            currentSpeed.set((delta * 1000L) / elapsedForSpeed.coerceAtLeast(1L))
        }
        val prevReport = lastReportMs.get()
        if (now - prevReport >= PROGRESS_INTERVAL_MS && lastReportMs.compareAndSet(prevReport, now)) {
            onProgress(downloadedNow, totalBytes, currentSpeed.get(), contentType, contentDisposition)
        }
    }

    private fun clearChunkFiles(stageDir: File, metaFile: File) {
        runCatching { metaFile.delete() }
        runCatching {
            stageDir.listFiles()?.forEach { child ->
                if (child.name.startsWith("part_") && child.name.endsWith(".tmp")) {
                    child.delete()
                }
            }
        }
    }
}
