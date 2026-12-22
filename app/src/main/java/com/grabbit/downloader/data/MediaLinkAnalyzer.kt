package com.grabbit.downloader.data

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

object MediaLinkAnalyzer {

    private const val CACHE_TTL_MS = 10 * 60 * 1000L
    private const val INFO_CACHE_MAX_AGE_MS = 30 * 60 * 1000L
    private const val IMAGE_HEADER_PROBE_BYTES = 128 * 1024
    private const val MAX_IMAGE_PROBES = 20
    private const val YOUTUBE_CLIENT_WITHOUT_JS = "visionos"

    const val NO_MEDIA_MESSAGE = "No downloadable video, audio, or image found at this link."

    private data class CachedEntry(
        val model: LinkAnalysisUiModel,
        val timestampMs: Long,
    )

    private data class FormatCandidate(
        val formatId: String,
        val width: Int,
        val height: Int,
        val shortSide: Int,
        val ext: String,
        val vcodec: String,
        val acodec: String,
        val hasAudio: Boolean,
        val tbr: Double,
        val fileSizeBytes: Long,
    )

    internal data class ImageProbe(
        val finalUrl: String,
        val contentType: String,
        val totalBytes: Long,
        val width: Int,
        val height: Int,
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val cache = LruCache<String, CachedEntry>(24)
    private val inFlight = ConcurrentHashMap<String, Deferred<LinkAnalysisUiModel>>()
    private val analyzerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeCount = AtomicInteger(0)

    fun isBusy(): Boolean = activeCount.get() > 0

    /** Loading placeholder shown while the link is inspected. Contains no selectable options. */
    fun buildInstantModel(rawUrl: String, @Suppress("UNUSED_PARAMETER") defaultQuality: VideoQuality): LinkAnalysisUiModel {
        val normalized = LinkMetadataHelper.normalizeLink(rawUrl)
        return LinkAnalysisUiModel(
            url = normalized,
            resolvedUrl = normalized,
            title = LinkMetadataHelper.deriveFriendlyTitle(normalized),
            platform = LinkMetadataHelper.detectPlatformName(normalized),
            thumbnailUrl = LinkMetadataHelper.deriveImmediateThumbnailUrl(normalized),
            isInspecting = true,
        )
    }

    fun defaultOptionId(
        model: LinkAnalysisUiModel,
        category: MediaCategory,
        settingQuality: VideoQuality,
    ): String {
        when (category) {
            MediaCategory.MUSIC -> return model.audioOptions.firstOrNull { it.audioFormat == AudioOutputFormat.MP3_HIGH }?.id
                ?: model.audioOptions.firstOrNull()?.id
                    .orEmpty()
            MediaCategory.IMAGE -> return model.imageOptions.firstOrNull()?.id.orEmpty()
            MediaCategory.VIDEO -> Unit
        }
        val opts = model.videoOptions
        if (opts.isEmpty()) return ""
        val ceiling = if (settingQuality == VideoQuality.SMALLER_FILE) 480 else 1080
        return opts.firstOrNull { (it.maxShortSide ?: Int.MAX_VALUE) <= ceiling }?.id ?: opts.last().id
    }

    /** The tab to open first. Only ever returns a type that was really found at the link. */
    fun defaultCategory(model: LinkAnalysisUiModel): MediaCategory {
        val available = model.availableCategories
        val fromLink = LinkMetadataHelper.inferCategory(model.resolvedUrl)
        return if (fromLink in available) fromLink else available.firstOrNull() ?: MediaCategory.VIDEO
    }

    /** X serves its images resized; the original has the same address with name=orig. Verified before use. */
    internal fun fullSizeVariant(url: String): String? {
        if (!url.startsWith("https://pbs.twimg.com/media/", ignoreCase = true)) return null
        return url.replace(Regex("""([?&]name=)[^&]+"""), "$1orig").takeIf { it != url }
    }

    suspend fun analyze(
        context: Context,
        rawUrl: String,
        client: OkHttpClient,
        defaultQuality: VideoQuality,
    ): LinkAnalysisUiModel {
        val normalized = LinkMetadataHelper.normalizeLink(rawUrl)
        synchronized(cache) {
            val cached = cache.get(normalized)
            if (cached != null && System.currentTimeMillis() - cached.timestampMs < CACHE_TTL_MS) {
                return cached.model.copy(isInspecting = false)
            }
        }

        val deferred = synchronized(inFlight) {
            // Lazy start: the entry must be registered before the job can finish and remove it
            inFlight[normalized] ?: analyzerScope.async(start = CoroutineStart.LAZY) {
                activeCount.incrementAndGet()
                try {
                    val result = runAnalysis(context.applicationContext, normalized, client, defaultQuality)
                    // Only cache successful lookups so a temporary failure can be retried
                    if (result.errorMessage == null) {
                        synchronized(cache) {
                            cache.put(normalized, CachedEntry(result, System.currentTimeMillis()))
                        }
                    }
                    result
                } finally {
                    activeCount.decrementAndGet()
                    inFlight.remove(normalized)
                }
            }.also { inFlight[normalized] = it }
        }
        return deferred.await()
    }

    private suspend fun runAnalysis(
        context: Context,
        normalizedUrl: String,
        client: OkHttpClient,
        defaultQuality: VideoQuality,
    ): LinkAnalysisUiModel = withContext(Dispatchers.IO) {
        val baseModel = buildInstantModel(normalizedUrl, defaultQuality).copy(isInspecting = false)

        // 1. Resolve short/share redirects (pin.it, vm.tiktok.com, facebook.com/share/..., etc.)
        val resolvedUrl = if (LinkMetadataHelper.isShortOrShareRedirectUrl(normalizedUrl)) {
            WebPageMediaScraper.resolveRedirectUrl(normalizedUrl, client)
        } else {
            normalizedUrl
        }
        val platform = LinkMetadataHelper.detectPlatformName(resolvedUrl).takeIf { it != "Web" }
            ?: LinkMetadataHelper.detectPlatformName(normalizedUrl)

        // 2. Direct file probe (video, audio, or image served directly)
        probeDirectFile(normalizedUrl, resolvedUrl, platform, client)?.let { return@withContext it }

        // 3. yt-dlp single-JSON inspection (cached to disk for fast --load-info-json download)
        val infoCacheDir = File(File(context.filesDir, "vault/.staging"), "info_cache").apply { mkdirs() }
        pruneOldInfoCache(infoCacheDir)
        val infoFile = File(infoCacheDir, "${sha256Short(resolvedUrl)}.info.json")

        suspend fun lookUp(youTubeClient: String?): LinkAnalysisUiModel? = runCatching {
            ExtractorRuntime.ensureInitialized(context)
            val request = YoutubeDLRequest(resolvedUrl).apply {
                addOption("--dump-single-json")
                addOption("--no-playlist")
                addOption("--no-warnings")
                addOption("--no-check-certificates")
                addOption("--geo-bypass")
                addOption("--socket-timeout", 15)
                addOption("--cache-dir", ExtractorRuntime.cacheDir(context).absolutePath)
                if (youTubeClient != null) {
                    addOption("--extractor-args", "youtube:player_client=$youTubeClient")
                }
            }
            val response = YoutubeDL.getInstance().execute(request)
            val rawJson = response.out.trim()
            if (rawJson.startsWith("{")) {
                infoFile.writeText(rawJson, Charsets.UTF_8)
                parseInfoJson(
                    originalUrl = normalizedUrl,
                    resolvedUrl = resolvedUrl,
                    rawJson = rawJson,
                    infoJsonPath = infoFile.absolutePath,
                    defaultQuality = defaultQuality,
                )
            } else {
                null
            }
        }.getOrNull()

        // This YouTube client needs no JavaScript solving, which can take minutes on a phone.
        // The default clients stay as the fallback when it lists no video.
        val quickModel = if (platform == "YouTube") {
            lookUp(YOUTUBE_CLIENT_WITHOUT_JS)?.takeIf { it.videoOptions.isNotEmpty() }
        } else {
            null
        }
        val ytDlpModel = quickModel ?: lookUp(youTubeClient = null)

        if (ytDlpModel != null && ytDlpModel.availableCategories.isNotEmpty()) {
            return@withContext withVerifiedCoverImage(ytDlpModel, resolvedUrl, client)
        }

        // 4. Universal webpage scraper: video/audio streams and real images on any site
        val scraped = WebPageMediaScraper.scrape(resolvedUrl, client)
        if (scraped != null) {
            val imageOptions = verifyImageCandidates(scraped.images, scraped.pageUrl, client)
            val videoOptions = if (scraped.hasPlayableMedia && scraped.category == MediaCategory.VIDEO) {
                listOf(scrapedStreamOption(scraped, client, MediaCategory.VIDEO))
            } else {
                emptyList()
            }
            val audioOptions = if (scraped.hasPlayableMedia && scraped.category == MediaCategory.MUSIC) {
                listOf(scrapedStreamOption(scraped, client, MediaCategory.MUSIC))
            } else {
                emptyList()
            }
            val model = baseModel.copy(
                resolvedUrl = resolvedUrl,
                title = scraped.title ?: LinkMetadataHelper.deriveFriendlyTitle(resolvedUrl),
                platform = platform,
                thumbnailUrl = scraped.thumbnailUrl ?: imageOptions.firstOrNull()?.directDownloadUrl ?: baseModel.thumbnailUrl,
                scrapedMediaUrl = scraped.mediaUrl,
                scrapedIsManifest = scraped.isManifest,
                scrapedReferer = scraped.pageUrl,
                videoOptions = videoOptions,
                audioOptions = audioOptions,
                imageOptions = imageOptions,
            )
            if (model.availableCategories.isNotEmpty()) return@withContext model
        }

        // 5. Pages that only show their images after JavaScript runs
        val rendered = RenderedPageImageFinder.find(context, resolvedUrl)
        if (rendered != null) {
            val candidates = rendered.images.flatMap { image ->
                listOfNotNull(fullSizeVariant(image.url)?.let(::ScrapedImageCandidate), image)
            }
            val imageOptions = verifyImageCandidates(candidates, resolvedUrl, client)
            if (imageOptions.isNotEmpty()) {
                return@withContext baseModel.copy(
                    resolvedUrl = resolvedUrl,
                    title = rendered.title?.takeIf { RenderedPageImageFinder.pageToRender(resolvedUrl) == resolvedUrl } ?: baseModel.title,
                    platform = platform,
                    thumbnailUrl = imageOptions.first().directDownloadUrl,
                    scrapedReferer = resolvedUrl,
                    imageOptions = imageOptions,
                )
            }
        }

        baseModel.copy(
            resolvedUrl = resolvedUrl,
            platform = platform,
            errorMessage = NO_MEDIA_MESSAGE,
        )
    }

    private fun scrapedStreamOption(
        scraped: ScrapedWebMedia,
        client: OkHttpClient,
        category: MediaCategory,
    ): QualityOption {
        val ext = LinkMetadataHelper.extensionFromUrl(scraped.mediaUrl)
            ?.takeIf { it.length in 2..4 && it != "m3u8" && it != "mpd" }
            ?.uppercase(Locale.US)
        val size = if (scraped.isManifest) 0L else probeContentLength(scraped.mediaUrl, scraped.pageUrl, client)
        val badge = ext ?: if (category == MediaCategory.MUSIC) "Audio" else "Video"
        return QualityOption(
            id = if (category == MediaCategory.MUSIC) "audio_source" else "video_source",
            label = if (category == MediaCategory.MUSIC) "Original audio" else "Original video",
            shortBadge = badge,
            subtitle = ext.orEmpty(),
            category = category,
            maxShortSide = null,
            estimatedSizeBytes = size,
            audioFormat = AudioOutputFormat.M4A_ORIGINAL,
        )
    }

    private fun probeDirectFile(
        originalUrl: String,
        resolvedUrl: String,
        platform: String,
        client: OkHttpClient,
    ): LinkAnalysisUiModel? = runCatching {
        val request = Request.Builder()
            .url(resolvedUrl)
            .header("User-Agent", LinkMetadataHelper.BROWSER_USER_AGENT)
            .header("Referer", LinkMetadataHelper.originReferer(resolvedUrl))
            .header("Range", "bytes=0-0")
            .build()

        val head = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful && response.code != 206) return@use null
            Triple(
                response.header("Content-Type")?.lowercase(Locale.US).orEmpty(),
                response.header("Content-Disposition"),
                Triple(
                    response.request.url.toString(),
                    exactTotalBytes(response.code, response.header("Content-Range"), response.header("Content-Length")),
                    Unit,
                ),
            )
        } ?: return@runCatching null

        val contentType = head.first
        val contentDisposition = head.second
        val finalUrl = head.third.first
        val totalBytes = head.third.second

        if (contentType.contains("text/html") ||
            contentType.contains("mpegurl") ||
            contentType.contains("dash+xml") ||
            contentType.contains("application/json")
        ) {
            return@runCatching null
        }

        val dispositionExt = LinkMetadataHelper.extractFilenameFromContentDisposition(contentDisposition)
            ?.substringAfterLast('.', "")
            ?.takeIf { it.length in 2..5 }
            ?.lowercase(Locale.US)
        val urlExt = LinkMetadataHelper.extensionFromUrl(finalUrl)
        val knownExt = dispositionExt ?: urlExt ?: LinkMetadataHelper.extensionFromMimeType(contentType)
        val isGenericBinary = contentType.contains("octet-stream") || contentType.isBlank()

        val category = when {
            contentType.startsWith("image/") -> MediaCategory.IMAGE
            contentType.startsWith("audio/") -> MediaCategory.MUSIC
            contentType.startsWith("video/") -> MediaCategory.VIDEO
            isGenericBinary && LinkMetadataHelper.isImageExtension(knownExt) -> MediaCategory.IMAGE
            isGenericBinary && LinkMetadataHelper.isAudioExtension(knownExt) -> MediaCategory.MUSIC
            isGenericBinary && (LinkMetadataHelper.isDirectMediaUrl(finalUrl) || !contentDisposition.isNullOrBlank()) &&
                knownExt != null -> MediaCategory.VIDEO
            else -> return@runCatching null
        }

        val title = LinkMetadataHelper.deriveFriendlyTitle(resolvedUrl, contentDisposition = contentDisposition)
        val baseModel = LinkAnalysisUiModel(
            url = originalUrl,
            resolvedUrl = resolvedUrl,
            title = title,
            platform = platform,
            thumbnailUrl = if (category == MediaCategory.IMAGE) finalUrl else LinkMetadataHelper.deriveImmediateThumbnailUrl(originalUrl),
            isInspecting = false,
            isDirectFile = true,
            directFileUrl = finalUrl,
            scrapedReferer = LinkMetadataHelper.originReferer(resolvedUrl),
        )

        when (category) {
            MediaCategory.IMAGE -> {
                val probe = probeImage(finalUrl, LinkMetadataHelper.originReferer(resolvedUrl), client)
                val option = imageOption(
                    id = "image_direct",
                    url = probe?.finalUrl ?: finalUrl,
                    ext = knownExt ?: LinkMetadataHelper.extensionFromMimeType(probe?.contentType),
                    width = probe?.width ?: 0,
                    height = probe?.height ?: 0,
                    bytes = if (totalBytes > 0L) totalBytes else probe?.totalBytes ?: 0L,
                )
                baseModel.copy(imageOptions = listOf(option))
            }
            MediaCategory.MUSIC -> {
                val ext = knownExt?.uppercase(Locale.US)
                baseModel.copy(
                    audioOptions = listOf(
                        QualityOption(
                            id = "audio_direct",
                            label = "Original audio",
                            shortBadge = ext ?: "Audio",
                            subtitle = ext.orEmpty(),
                            category = MediaCategory.MUSIC,
                            estimatedSizeBytes = totalBytes,
                            audioFormat = AudioOutputFormat.M4A_ORIGINAL,
                            directDownloadUrl = finalUrl,
                        ),
                    ),
                )
            }
            MediaCategory.VIDEO -> {
                val ext = knownExt?.uppercase(Locale.US)
                baseModel.copy(
                    videoOptions = listOf(
                        QualityOption(
                            id = "video_direct",
                            label = "Original video",
                            shortBadge = ext ?: "Video",
                            subtitle = ext.orEmpty(),
                            category = MediaCategory.VIDEO,
                            estimatedSizeBytes = totalBytes,
                            directDownloadUrl = finalUrl,
                        ),
                    ),
                )
            }
        }
    }.getOrNull()

    internal fun parseInfoJson(
        originalUrl: String,
        resolvedUrl: String,
        rawJson: String,
        infoJsonPath: String,
        @Suppress("UNUSED_PARAMETER") defaultQuality: VideoQuality,
    ): LinkAnalysisUiModel? = runCatching {
        val root = json.parseToJsonElement(rawJson).jsonObject
        val target = resolvePrimaryEntry(root)
        val title = target["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.trim()
            ?: root["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.trim()
            ?: LinkMetadataHelper.deriveFriendlyTitle(resolvedUrl)
        val durationSec = (target["duration"]?.jsonPrimitive?.doubleOrNull
            ?: root["duration"]?.jsonPrimitive?.doubleOrNull
            ?: 0.0).toInt().coerceAtLeast(0)
        val thumbnailUrl = extractBestThumbnail(target)
            .ifBlank { extractBestThumbnail(root) }
            .ifBlank { LinkMetadataHelper.deriveImmediateThumbnailUrl(originalUrl) }
        val platform = LinkMetadataHelper.detectPlatformName(resolvedUrl)
            .takeIf { it != "Web" }
            ?: target["extractor_key"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() && it != "Generic" }
            ?: "Web"

        val rawFormats = (target["formats"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        // Some extractors return a single top-level stream instead of a formats list
        val formats = rawFormats.ifEmpty {
            if (target["url"]?.jsonPrimitive?.contentOrNull != null) listOf(target) else emptyList()
        }

        var bestAudioBytes = 0L
        var m4aAudioBytes = 0L
        var sawAudioStream = false
        var sawUnknownAudio = false
        val videoCandidates = mutableListOf<FormatCandidate>()
        val imageOptions = mutableListOf<QualityOption>()

        for (f in formats) {
            val formatId = f["format_id"]?.jsonPrimitive?.contentOrNull ?: "0"
            val vcodec = f["vcodec"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val acodec = f["acodec"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val ext = f["ext"]?.jsonPrimitive?.contentOrNull.orEmpty().lowercase(Locale.US)
            val width = f["width"]?.jsonPrimitive?.intOrNull ?: 0
            val height = f["height"]?.jsonPrimitive?.intOrNull ?: 0
            val tbr = f["tbr"]?.jsonPrimitive?.doubleOrNull ?: 0.0
            val reportedBytes = f["filesize"]?.jsonPrimitive?.longOrNull?.takeIf { it > 0L }
                ?: f["filesize_approx"]?.jsonPrimitive?.longOrNull?.takeIf { it > 0L }
                ?: 0L

            if (ext in LinkMetadataHelper.imageExtensions) {
                val url = f["url"]?.jsonPrimitive?.contentOrNull
                if (url != null && (url.startsWith("http://", true) || url.startsWith("https://", true))) {
                    imageOptions.add(imageOption("image_fmt_$formatId", url, ext, width, height, reportedBytes))
                }
                continue
            }

            if (acodec.isBlank()) sawUnknownAudio = true
            if (acodec.isNotBlank() && acodec != "none") sawAudioStream = true

            val isVideo = vcodec != "none" && (width > 0 || height > 0 || vcodec.isNotBlank())
            val isAudioOnly = !isVideo && acodec.isNotBlank() && acodec != "none"
            if (isAudioOnly) {
                // Downloads take the M4A stream when there is one, so its size is the one to report
                val isM4a = ext == "m4a" || acodec.startsWith("mp4a")
                if (isM4a && reportedBytes > m4aAudioBytes) m4aAudioBytes = reportedBytes
                if (reportedBytes > bestAudioBytes) bestAudioBytes = reportedBytes
                continue
            }
            if (!isVideo || ext == "mhtml") continue

            val shortSide = when {
                width > 0 && height > 0 -> minOf(width, height)
                else -> maxOf(width, height)
            }
            videoCandidates.add(
                FormatCandidate(
                    formatId = formatId,
                    width = width,
                    height = height,
                    shortSide = shortSide,
                    ext = ext,
                    vcodec = vcodec,
                    acodec = acodec,
                    hasAudio = acodec.isNotBlank() && acodec != "none",
                    tbr = tbr,
                    fileSizeBytes = reportedBytes,
                ),
            )
        }

        if (m4aAudioBytes > 0L) bestAudioBytes = m4aAudioBytes

        // One option per real resolution tier present in the source
        val bucketed = linkedMapOf<Int, FormatCandidate>()
        val unsized = mutableListOf<FormatCandidate>()
        for (candidate in videoCandidates) {
            val bucket = resolutionBucket(candidate.shortSide)
            if (bucket == null) {
                unsized.add(candidate)
                continue
            }
            val existing = bucketed[bucket]
            if (existing == null || isBetterCandidate(candidate, existing)) {
                bucketed[bucket] = candidate
            }
        }

        val videoOptions = if (bucketed.isNotEmpty()) {
            bucketed.entries.sortedByDescending { it.key }.map { (bucket, c) ->
                val combinedBytes = when {
                    c.fileSizeBytes <= 0L -> 0L
                    c.hasAudio -> c.fileSizeBytes
                    bestAudioBytes > 0L -> c.fileSizeBytes + bestAudioBytes
                    else -> 0L
                }
                val label = "${c.shortSide}p"
                QualityOption(
                    id = "video_$bucket",
                    label = label,
                    shortBadge = label,
                    subtitle = if (c.width > 0 && c.height > 0) "${c.width}×${c.height}" else "",
                    category = MediaCategory.VIDEO,
                    maxShortSide = bucket,
                    formatId = c.formatId,
                    hasAudioTrack = c.hasAudio,
                    estimatedSizeBytes = combinedBytes,
                )
            }
        } else if (unsized.isNotEmpty()) {
            val best = unsized.maxWith(compareBy<FormatCandidate> { formatScore(it) }.thenBy { it.tbr })
            listOf(
                QualityOption(
                    id = "video_source",
                    label = "Original video",
                    shortBadge = "Video",
                    subtitle = best.ext.uppercase(Locale.US),
                    category = MediaCategory.VIDEO,
                    maxShortSide = null,
                    formatId = best.formatId,
                    hasAudioTrack = best.hasAudio,
                    estimatedSizeBytes = if (best.hasAudio) best.fileSizeBytes else 0L,
                ),
            )
        } else {
            emptyList()
        }

        val hasAudio = sawAudioStream || (sawUnknownAudio && videoCandidates.isNotEmpty())
        val audioOptions = if (hasAudio) audioOptions(bestAudioBytes) else emptyList()

        LinkAnalysisUiModel(
            url = originalUrl,
            resolvedUrl = resolvedUrl,
            title = title,
            platform = platform,
            thumbnailUrl = thumbnailUrl,
            durationSeconds = durationSec,
            isInspecting = false,
            infoJsonPath = infoJsonPath,
            videoOptions = videoOptions,
            audioOptions = audioOptions,
            imageOptions = imageOptions,
        )
    }.getOrNull()

    /** Adds the extractor-reported cover image as an image option once it is verified reachable. */
    private suspend fun withVerifiedCoverImage(
        model: LinkAnalysisUiModel,
        refererPage: String,
        client: OkHttpClient,
    ): LinkAnalysisUiModel {
        if (model.imageOptions.isNotEmpty() || model.thumbnailUrl.isBlank()) return model
        val verified = verifyImageCandidates(
            listOf(ScrapedImageCandidate(model.thumbnailUrl)),
            refererPage,
            client,
        ).map { option ->
            option.copy(
                label = "Cover image",
                subtitle = listOf(option.label.takeIf { it != "Image" }.orEmpty(), option.subtitle)
                    .filter { it.isNotBlank() }
                    .joinToString(" • "),
            )
        }
        return model.copy(imageOptions = verified)
    }

    private suspend fun verifyImageCandidates(
        candidates: List<ScrapedImageCandidate>,
        refererPage: String,
        client: OkHttpClient,
    ): List<QualityOption> = coroutineScope {
        val referer = refererPage.ifBlank { "" }
        val probes = candidates.take(MAX_IMAGE_PROBES).map { candidate ->
            async(Dispatchers.IO) { candidate to probeImage(candidate.url, referer, client) }
        }.awaitAll()

        val seen = mutableSetOf<String>()
        probes.mapNotNull { (candidate, probe) ->
            if (probe == null) return@mapNotNull null
            val width = probe.width.takeIf { it > 0 } ?: candidate.width
            val height = probe.height.takeIf { it > 0 } ?: candidate.height
            // Skip tiny assets (icons, avatars) once real dimensions are known
            if (width in 1..149 && height in 1..149) return@mapNotNull null
            val dedupeKey = "${width}x$height:${probe.totalBytes}"
            if (probe.totalBytes > 0L && width > 0 && !seen.add(dedupeKey)) return@mapNotNull null
            Triple(probe, width, height)
        }
            .sortedByDescending { (_, w, h) -> w.toLong() * h.toLong() }
            .mapIndexed { index, (probe, w, h) ->
                imageOption(
                    id = "image_$index",
                    url = probe.finalUrl,
                    ext = LinkMetadataHelper.extensionFromMimeType(probe.contentType)
                        ?: LinkMetadataHelper.extensionFromUrl(probe.finalUrl),
                    width = w,
                    height = h,
                    bytes = probe.totalBytes,
                )
            }
    }

    private fun imageOption(
        id: String,
        url: String,
        ext: String?,
        width: Int,
        height: Int,
        bytes: Long,
    ): QualityOption {
        val format = ext?.lowercase(Locale.US)?.let { if (it == "jpeg") "jpg" else it }?.uppercase(Locale.US)
        val dims = if (width > 0 && height > 0) "${width}×${height}" else ""
        return QualityOption(
            id = id,
            label = dims.ifBlank { "Image" },
            shortBadge = format ?: "Image",
            subtitle = format.orEmpty(),
            category = MediaCategory.IMAGE,
            estimatedSizeBytes = bytes,
            directDownloadUrl = url,
        )
    }

    /**
     * Fetches only the first bytes of an image to confirm it exists, is really an image,
     * and to read its true pixel size and byte length from the server.
     */
    internal fun probeImage(url: String, referer: String, client: OkHttpClient): ImageProbe? = runCatching {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", LinkMetadataHelper.BROWSER_USER_AGENT)
            .header("Range", "bytes=0-${IMAGE_HEADER_PROBE_BYTES - 1}")
        if (referer.isNotBlank()) builder.header("Referer", referer)
        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful && response.code != 206) return@use null
            val contentType = response.header("Content-Type")?.lowercase(Locale.US).orEmpty()
            val finalUrl = response.request.url.toString()
            val looksLikeImage = contentType.startsWith("image/") ||
                ((contentType.contains("octet-stream") || contentType.isBlank()) &&
                    LinkMetadataHelper.isImageExtension(LinkMetadataHelper.extensionFromUrl(finalUrl)))
            if (!looksLikeImage || contentType.contains("svg")) return@use null

            val total = exactTotalBytes(response.code, response.header("Content-Range"), response.header("Content-Length"))

            val bytes = response.body?.byteStream()?.use { stream ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (out.size() < IMAGE_HEADER_PROBE_BYTES) {
                    val read = stream.read(buffer)
                    if (read == -1) break
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            } ?: ByteArray(0)

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds) }
            ImageProbe(
                finalUrl = finalUrl,
                contentType = contentType,
                totalBytes = total,
                width = bounds.outWidth.coerceAtLeast(0),
                height = bounds.outHeight.coerceAtLeast(0),
            )
        }
    }.getOrNull()

    private fun probeContentLength(url: String, referer: String, client: OkHttpClient): Long = runCatching {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", LinkMetadataHelper.BROWSER_USER_AGENT)
            .header("Range", "bytes=0-0")
        if (referer.isNotBlank()) builder.header("Referer", referer)
        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful && response.code != 206) return@use 0L
            exactTotalBytes(response.code, response.header("Content-Range"), response.header("Content-Length"))
        }
    }.getOrDefault(0L)

    private fun resolvePrimaryEntry(root: JsonObject): JsonObject {
        val hasFormats = (root["formats"] as? JsonArray)?.isNotEmpty() == true
        if (hasFormats) return root
        val entries = root["entries"] as? JsonArray ?: return root
        return entries.firstOrNull { it is JsonObject }?.jsonObject ?: root
    }

    private fun extractBestThumbnail(obj: JsonObject): String {
        val list = obj["thumbnails"] as? JsonArray
        if (list != null) {
            val best = list.mapNotNull { it as? JsonObject }
                .mapNotNull { t ->
                    val url = t["url"]?.jsonPrimitive?.contentOrNull?.trim() ?: return@mapNotNull null
                    if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return@mapNotNull null
                    val area = (t["width"]?.jsonPrimitive?.intOrNull ?: 0).toLong() *
                        (t["height"]?.jsonPrimitive?.intOrNull ?: 0).toLong()
                    val pref = t["preference"]?.jsonPrimitive?.intOrNull ?: 0
                    Triple(url, area, pref)
                }
                .maxWithOrNull(compareBy<Triple<String, Long, Int>> { it.second }.thenBy { it.third })
            if (best != null && best.second > 0L) return best.first
        }
        val direct = obj["thumbnail"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (direct.startsWith("http://", true) || direct.startsWith("https://", true)) return direct
        return list?.asReversed()
            ?.mapNotNull { (it as? JsonObject)?.get("url")?.jsonPrimitive?.contentOrNull?.trim() }
            ?.firstOrNull { it.startsWith("http://", true) || it.startsWith("https://", true) }
            .orEmpty()
    }

    private fun resolutionBucket(shortSide: Int): Int? = when {
        shortSide >= 1800 -> 2160
        shortSide in 1200..1799 -> 1440
        shortSide in 900..1199 -> 1080
        shortSide in 600..899 -> 720
        shortSide in 420..599 -> 480
        shortSide in 300..419 -> 384
        shortSide in 200..299 -> 240
        shortSide in 1..199 -> 144
        else -> null
    }

    private fun isBetterCandidate(next: FormatCandidate, current: FormatCandidate): Boolean {
        val nextScore = formatScore(next)
        val currentScore = formatScore(current)
        if (nextScore != currentScore) return nextScore > currentScore
        return next.tbr > current.tbr
    }

    private fun formatScore(c: FormatCandidate): Int {
        var score = 0
        if (c.vcodec.startsWith("avc", ignoreCase = true) || c.vcodec.startsWith("h264", ignoreCase = true)) {
            score += 4
        }
        if (c.ext == "mp4") score += 2
        if (c.hasAudio) score += 1
        return score
    }

    /** Audio choices for sources that really carry an audio stream. Only the original stream has a known size. */
    private fun audioOptions(originalAudioBytes: Long): List<QualityOption> = listOf(
        QualityOption(
            id = "audio_m4a",
            label = "M4A",
            shortBadge = "M4A",
            subtitle = "",
            category = MediaCategory.MUSIC,
            audioFormat = AudioOutputFormat.M4A_ORIGINAL,
            estimatedSizeBytes = originalAudioBytes,
        ),
        QualityOption(
            id = "audio_mp3_high",
            label = "MP3 320 kbps",
            shortBadge = "MP3",
            subtitle = "",
            category = MediaCategory.MUSIC,
            audioFormat = AudioOutputFormat.MP3_HIGH,
        ),
        QualityOption(
            id = "audio_mp3_compact",
            label = "MP3 128 kbps",
            shortBadge = "MP3 128k",
            subtitle = "",
            category = MediaCategory.MUSIC,
            audioFormat = AudioOutputFormat.MP3_COMPACT,
        ),
    )

    /** Full resource size as reported by the server; 0 when the server did not report it. */
    internal fun exactTotalBytes(code: Int, contentRange: String?, contentLength: String?): Long {
        if (!contentRange.isNullOrBlank()) {
            return contentRange.substringAfter('/', "").trim().toLongOrNull()?.takeIf { it > 0L } ?: 0L
        }
        if (code == 206) return 0L
        return contentLength?.toLongOrNull()?.takeIf { it > 0L } ?: 0L
    }

    private fun pruneOldInfoCache(dir: File) {
        val now = System.currentTimeMillis()
        runCatching {
            dir.listFiles()?.forEach { file ->
                if (now - file.lastModified() > INFO_CACHE_MAX_AGE_MS) {
                    file.delete()
                }
            }
        }
    }

    private fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(Locale.US, it) }
    }
}
