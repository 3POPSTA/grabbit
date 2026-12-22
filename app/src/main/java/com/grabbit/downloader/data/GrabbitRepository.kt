package com.grabbit.downloader.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.grabbit.downloader.service.DownloadForegroundService
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class GrabbitStore(
    private val stateFile: File,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = false
        encodeDefaults = true
    }

    fun load(): PersistedAppState? {
        if (!stateFile.exists()) return null
        return runCatching {
            val content = stateFile.readText(Charsets.UTF_8)
            json.decodeFromString<PersistedAppState>(content)
        }.getOrNull()
    }

    fun save(state: PersistedAppState) {
        runCatching {
            stateFile.parentFile?.mkdirs()
            val tmp = File(stateFile.parentFile, "${stateFile.name}.tmp")
            tmp.writeText(json.encodeToString(state), Charsets.UTF_8)
            if (stateFile.exists()) stateFile.delete()
            tmp.renameTo(stateFile)
        }
    }
}

class GrabbitRepository(
    private val appContext: Context,
    private val stateFile: File = File(appContext.filesDir, "grabbit_state.json"),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val store = GrabbitStore(stateFile)
    private val vaultDir = File(appContext.filesDir, "vault").apply { mkdirs() }
    private val stagingRoot = File(vaultDir, ".staging").apply { mkdirs() }
    private val thumbsDir = File(vaultDir, ".thumbs").apply { mkdirs() }
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val transferJobs = ConcurrentHashMap<String, Job>()
    private val lastPersistMap = ConcurrentHashMap<String, Long>()
    private val lastUiEmitMap = ConcurrentHashMap<String, Long>()
    private val _state = MutableStateFlow(loadCleanState())
    val state: StateFlow<PersistedAppState> = _state.asStateFlow()

    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    init {
        DownloadNotifier.ensureChannel(appContext)
        DownloadForegroundService.ensureChannel(appContext)
        registerNetworkCallback()
    }

    private fun loadCleanState(): PersistedAppState {
        // Delete any legacy prototype sample directory from older builds
        runCatching { File(appContext.filesDir, "vault_samples").deleteRecursively() }
        // Quality picker previews are only useful while the picker is open
        runCatching { thumbsDir.listFiles { file -> file.name.startsWith("preview_") }?.forEach { it.delete() } }

        val existing = store.load() ?: return PersistedAppState()

        val validSaved = existing.savedItems.filter { item ->
            !item.id.startsWith("seed-") &&
                item.localFilePath.isNotBlank() &&
                File(item.localFilePath).exists()
        }

        // Convert any active transfers interrupted by process death to paused cleanly
        val cleanedTransfers = existing.activeTransfers
            .filterNot { it.id.startsWith("seed-") }
            .map { transfer ->
                if (transfer.status == TransferStatus.ACTIVE) {
                    transfer.copy(status = TransferStatus.PAUSED, statusPhase = null)
                } else {
                    transfer
                }
            }

        val cleaned = existing.copy(
            savedItems = validSaved,
            activeTransfers = cleanedTransfers,
        )
        store.save(cleaned)
        return cleaned
    }

    private fun registerNetworkCallback() {
        val cm = connectivityManager ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                handleNetworkStateChanged()
            }

            override fun onAvailable(network: Network) {
                handleNetworkStateChanged()
            }

            override fun onLost(network: Network) {
                handleNetworkStateChanged()
            }
        }
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching {
            cm.registerNetworkCallback(request, callback)
            networkCallback = callback
        }
    }

    private fun handleNetworkStateChanged() {
        if (!_state.value.settings.wifiOnly) return
        val hasUnmetered = isUnmeteredNetworkAvailable()
        if (hasUnmetered) {
            resumeWifiWaitingTransfers()
        } else {
            pauseActiveForWifi()
        }
    }

    private fun pauseActiveForWifi() {
        val activeIds = _state.value.activeTransfers
            .filter { it.status == TransferStatus.ACTIVE }
            .map { it.id }
        if (activeIds.isEmpty()) return
        activeIds.forEach { id ->
            transferJobs.remove(id)?.cancel()
            runCatching { YoutubeDL.getInstance().destroyProcessById(id) }
        }
        updateAndPersist { current ->
            current.copy(
                activeTransfers = current.activeTransfers.map { item ->
                    if (item.status == TransferStatus.ACTIVE) {
                        item.copy(
                            status = TransferStatus.PAUSED,
                            waitingForWifi = true,
                            statusPhase = null,
                        )
                    } else {
                        item
                    }
                },
            )
        }
    }

    private fun resumeWifiWaitingTransfers() {
        val toResume = _state.value.activeTransfers
            .filter { it.status == TransferStatus.PAUSED && it.waitingForWifi }
            .map { it.id }
        if (toResume.isEmpty()) return
        updateAndPersist { current ->
            current.copy(
                activeTransfers = current.activeTransfers.map { item ->
                    if (item.id in toResume) {
                        item.copy(
                            status = TransferStatus.ACTIVE,
                            waitingForWifi = false,
                            errorMessage = null,
                            statusPhase = "Preparing link...",
                        )
                    } else {
                        item
                    }
                },
            )
        }
        toResume.forEach { launchTransfer(it) }
    }

    private fun updateAndPersist(
        persistToDisk: Boolean = true,
        transform: (PersistedAppState) -> PersistedAppState,
    ) {
        var latestState: PersistedAppState? = null
        _state.update { current ->
            val next = transform(current)
            latestState = next
            if (persistToDisk) store.save(next)
            next
        }
        latestState?.let { DownloadForegroundService.sync(appContext, it.activeTransfers) }
    }

    fun buildInstantAnalysis(rawUrl: String): LinkAnalysisUiModel =
        MediaLinkAnalyzer.buildInstantModel(rawUrl, _state.value.settings.videoQuality)

    suspend fun analyzeLink(rawUrl: String): LinkAnalysisUiModel {
        val result = MediaLinkAnalyzer.analyze(
            context = appContext,
            rawUrl = rawUrl,
            client = httpClient,
            defaultQuality = _state.value.settings.videoQuality,
        )
        return if (result.errorMessage != null && !isOnline()) {
            result.copy(errorMessage = "No internet connection")
        } else {
            result
        }
    }

    private fun isOnline(): Boolean {
        val cm = connectivityManager ?: return true
        val caps = cm.activeNetwork?.let(cm::getNetworkCapabilities) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun startDownload(
        rawUrl: String,
        preferredTitle: String? = null,
        categoryOverride: MediaCategory? = null,
        qualityOption: QualityOption? = null,
        analysis: LinkAnalysisUiModel? = null,
    ): Boolean {
        val normalizedUrl = LinkMetadataHelper.normalizeLink(rawUrl)
        val effectiveUrl = analysis?.resolvedUrl?.takeIf { it.isNotBlank() } ?: normalizedUrl
        val id = UUID.randomUUID().toString()
        val settings = _state.value.settings
        val inferredCategory = qualityOption?.category
            ?: categoryOverride
            ?: LinkMetadataHelper.inferCategory(effectiveUrl)
        val title = analysis?.title?.takeIf { it.isNotBlank() }
            ?: LinkMetadataHelper.deriveFriendlyTitle(effectiveUrl, preferredTitle)
        val immediateThumbUrl = analysis?.thumbnailUrl?.takeIf { it.isNotBlank() }
            ?: LinkMetadataHelper.deriveImmediateThumbnailUrl(normalizedUrl)
        val extractionUrl = if (analysis != null && analysis.scrapedMediaUrl.isNotBlank() && analysis.scrapedIsManifest) {
            analysis.scrapedMediaUrl
        } else {
            ""
        }
        val optionDirectUrl = qualityOption?.directDownloadUrl.orEmpty()
        val directMediaUrl = when {
            optionDirectUrl.isNotBlank() -> optionDirectUrl
            analysis?.isDirectFile == true -> analysis.directFileUrl
            analysis != null && analysis.scrapedMediaUrl.isNotBlank() && !analysis.scrapedIsManifest -> analysis.scrapedMediaUrl
            else -> ""
        }
        val infoJsonPath = if (analysis != null && analysis.scrapedMediaUrl.isBlank()) {
            analysis.infoJsonPath
        } else {
            ""
        }
        val defaultMaxShortSide = if (settings.videoQuality == VideoQuality.SMALLER_FILE) 480 else 1080
        val waitingForWifi = settings.wifiOnly && !isUnmeteredNetworkAvailable()

        val transfer = TransferItem(
            id = id,
            title = title,
            sourceUrl = effectiveUrl,
            category = inferredCategory,
            videoQuality = settings.videoQuality,
            progressPercent = 0,
            status = if (waitingForWifi) TransferStatus.PAUSED else TransferStatus.ACTIVE,
            statusPhase = if (waitingForWifi) null else "Preparing link...",
            waitingForWifi = waitingForWifi,
            thumbnailUrl = immediateThumbUrl,
            qualityLabel = qualityOption?.shortBadge.orEmpty(),
            speedBytesPerSec = 0L,
            audioFormat = qualityOption?.audioFormat ?: AudioOutputFormat.MP3_HIGH,
            maxShortSide = qualityOption?.maxShortSide ?: if (qualityOption == null && inferredCategory == MediaCategory.VIDEO) defaultMaxShortSide else null,
            formatId = qualityOption?.formatId,
            hasAudioTrack = qualityOption?.hasAudioTrack ?: true,
            directMediaUrl = directMediaUrl,
            extractionUrl = extractionUrl,
            refererUrl = analysis?.scrapedReferer?.takeIf { it.isNotBlank() }
                ?: if (optionDirectUrl.isNotBlank()) LinkMetadataHelper.originReferer(effectiveUrl) else "",
            infoJsonPath = infoJsonPath,
            errorMessage = null,
            createdAtMs = System.currentTimeMillis(),
            directAsIs = optionDirectUrl.isNotBlank() || inferredCategory == MediaCategory.IMAGE,
        )

        updateAndPersist { current ->
            current.copy(activeTransfers = listOf(transfer) + current.activeTransfers)
        }

        if (!waitingForWifi) {
            launchTransfer(id)
        }
        return !waitingForWifi
    }

    fun togglePauseResume(transferId: String) {
        val existing = _state.value.activeTransfers.firstOrNull { it.id == transferId } ?: return
        if (existing.status == TransferStatus.ACTIVE) {
            transferJobs.remove(transferId)?.cancel()
            runCatching { YoutubeDL.getInstance().destroyProcessById(transferId) }
            updateAndPersist { current ->
                current.copy(
                    activeTransfers = current.activeTransfers.map { item ->
                        if (item.id == transferId) {
                            item.copy(
                                status = TransferStatus.PAUSED,
                                waitingForWifi = false,
                                statusPhase = null,
                            )
                        } else {
                            item
                        }
                    },
                )
            }
        } else {
            val waitingForWifi = _state.value.settings.wifiOnly && !isUnmeteredNetworkAvailable()
            if (waitingForWifi) {
                updateAndPersist { current ->
                    current.copy(
                        activeTransfers = current.activeTransfers.map { item ->
                            if (item.id == transferId) {
                                item.copy(
                                    status = TransferStatus.PAUSED,
                                    waitingForWifi = true,
                                    errorMessage = null,
                                    statusPhase = null,
                                )
                            } else {
                                item
                            }
                        },
                    )
                }
                return
            }

            updateAndPersist { current ->
                current.copy(
                    activeTransfers = current.activeTransfers.map { item ->
                        if (item.id == transferId) {
                            item.copy(
                                status = TransferStatus.ACTIVE,
                                waitingForWifi = false,
                                errorMessage = null,
                                statusPhase = if (item.progressPercent == 0) "Preparing link..." else null,
                            )
                        } else {
                            item
                        }
                    },
                )
            }
            launchTransfer(transferId)
        }
    }

    fun pauseAllActive() {
        val activeIds = _state.value.activeTransfers
            .filter { it.status == TransferStatus.ACTIVE }
            .map { it.id }
        if (activeIds.isEmpty()) return
        activeIds.forEach { id ->
            transferJobs.remove(id)?.cancel()
            runCatching { YoutubeDL.getInstance().destroyProcessById(id) }
        }
        updateAndPersist { current ->
            current.copy(
                activeTransfers = current.activeTransfers.map { item ->
                    if (item.status == TransferStatus.ACTIVE) {
                        item.copy(status = TransferStatus.PAUSED, statusPhase = null)
                    } else {
                        item
                    }
                },
            )
        }
    }

    fun cancelTransfer(transferId: String) {
        transferJobs.remove(transferId)?.cancel()
        lastPersistMap.remove(transferId)
        lastUiEmitMap.remove(transferId)
        runCatching { YoutubeDL.getInstance().destroyProcessById(transferId) }
        val item = _state.value.activeTransfers.firstOrNull { it.id == transferId }
        if (item != null && item.localFilePath.isNotBlank()) {
            runCatching { File(item.localFilePath).delete() }
        }
        runCatching { File(stagingRoot, transferId).deleteRecursively() }
        MediaThumbnailHelper.evict(appContext, transferId, item?.thumbnailPath.orEmpty())
        updateAndPersist { current ->
            current.copy(activeTransfers = current.activeTransfers.filterNot { it.id == transferId })
        }
    }

    private fun launchTransfer(transferId: String) {
        transferJobs.remove(transferId)?.cancel()
        val job = scope.launch {
            val snapshot = _state.value.activeTransfers.firstOrNull { it.id == transferId } ?: return@launch
            val wantsAudioFromVideoFile = snapshot.category == MediaCategory.MUSIC &&
                snapshot.directMediaUrl.isNotBlank() &&
                !LinkMetadataHelper.isAudioExtension(LinkMetadataHelper.extensionFromUrl(snapshot.directMediaUrl))
            val useDirect = snapshot.directAsIs ||
                (snapshot.directMediaUrl.isNotBlank() && !wantsAudioFromVideoFile) ||
                (snapshot.extractionUrl.isBlank() && !LinkMetadataHelper.shouldUsePlatformExtractor(snapshot.sourceUrl, snapshot.category))
            if (useDirect) {
                runDirectHttpTransfer(snapshot)
            } else {
                runExtractorTransfer(snapshot)
            }
        }
        transferJobs[transferId] = job
    }

    private suspend fun runExtractorTransfer(
        initial: TransferItem,
        skipScraperFallback: Boolean = false,
    ) {
        val stageDir = File(stagingRoot, initial.id).apply { mkdirs() }
        val platformName = LinkMetadataHelper.detectPlatformName(initial.sourceUrl)
        val targetUrl = initial.extractionUrl.ifBlank { initial.sourceUrl }

        try {
            updateTransfer(initial.id, forcePersist = true) {
                it.copy(statusPhase = "Starting download...", errorMessage = null, speedBytesPerSec = 0L)
            }
            if (initial.thumbnailUrl.isNotBlank()) {
                launchThumbnailPrefetch(initial.id, initial.thumbnailUrl, initial.sourceUrl)
            }
            ExtractorRuntime.ensureInitialized(appContext)
            if (!isTransferActive(initial.id)) return

            var resolvedTitle = initial.title
            var resolvedThumbUrl = initial.thumbnailUrl
            var infoDurationSec = 0
            var infoResolution = ""

            val infoJsonFile = initial.infoJsonPath.takeIf { it.isNotBlank() }?.let(::File)
            val hasFreshInfoJson = infoJsonFile != null &&
                infoJsonFile.exists() &&
                infoJsonFile.length() > 0L &&
                System.currentTimeMillis() - infoJsonFile.lastModified() < 10 * 60 * 1000L

            // Only fetch metadata when no pre-fetched info JSON or user-selected quality is present
            if (!hasFreshInfoJson && initial.qualityLabel.isBlank() && initial.extractionUrl.isBlank()) {
                val info = runCatching {
                    val infoReq = YoutubeDLRequest(targetUrl).apply {
                        addOption("--no-playlist")
                        addOption("--no-check-certificates")
                        addOption("--geo-bypass")
                        addOption("--cache-dir", ExtractorRuntime.cacheDir(appContext).absolutePath)
                        addOption("--socket-timeout", 15)
                    }
                    YoutubeDL.getInstance().getInfo(infoReq)
                }.getOrNull()

                if (!isTransferActive(initial.id)) return

                resolvedTitle = info?.title?.takeIf { it.isNotBlank() }?.trim() ?: initial.title
                val resolvedTotalBytes = info?.let {
                    when {
                        it.fileSize > 0L -> it.fileSize
                        it.fileSizeApproximate > 0L -> it.fileSizeApproximate
                        else -> initial.totalBytes
                    }
                } ?: initial.totalBytes
                infoDurationSec = info?.duration?.coerceAtLeast(0) ?: 0
                infoResolution = if (info != null && info.width > 0 && info.height > 0) {
                    "${info.width}×${info.height}"
                } else {
                    ""
                }
                resolvedThumbUrl = info?.thumbnail?.takeIf { it.isNotBlank() } ?: initial.thumbnailUrl

                updateTransfer(initial.id, forcePersist = true) {
                    it.copy(
                        title = resolvedTitle,
                        totalBytes = resolvedTotalBytes,
                        thumbnailUrl = resolvedThumbUrl,
                        statusPhase = "Starting download...",
                    )
                }
                if (resolvedThumbUrl.isNotBlank() &&
                    (resolvedThumbUrl != initial.thumbnailUrl || !MediaThumbnailHelper.thumbFileFor(appContext, initial.id).exists())
                ) {
                    launchThumbnailPrefetch(initial.id, resolvedThumbUrl, initial.sourceUrl)
                }
            }

            fun executeYtDlp(useInfoJson: Boolean, url: String, referer: String) {
                val request = buildExtractorRequest(
                    initial = initial,
                    stageDir = stageDir,
                    targetUrl = url,
                    referer = referer,
                    infoJsonPath = if (useInfoJson) infoJsonFile?.absolutePath.orEmpty() else "",
                )
                YoutubeDL.getInstance().execute(request, processId = initial.id) { progress, etaSeconds, line ->
                    if (!isTransferActive(initial.id)) return@execute
                    val isFinishing = line.contains("[Merger]", ignoreCase = true) ||
                        line.contains("[ExtractAudio]", ignoreCase = true) ||
                        line.contains("[Metadata]", ignoreCase = true) ||
                        line.contains("[Fixup", ignoreCase = true)
                    val normalizedProgress = if (progress >= 0f) {
                        progress.toInt().coerceIn(0, 99)
                    } else {
                        -1
                    }
                    val parsedSpeed = LinkMetadataHelper.parseYtDlpSpeedBytesPerSec(line)
                    val now = System.currentTimeMillis()
                    val shouldPersist = isFinishing || now - (lastPersistMap[initial.id] ?: 0L) >= 2500L
                    val shouldEmitUi = isFinishing || shouldPersist || now - (lastUiEmitMap[initial.id] ?: 0L) >= 120L
                    if (!shouldEmitUi) return@execute
                    lastUiEmitMap[initial.id] = now
                    if (shouldPersist) lastPersistMap[initial.id] = now

                    updateTransfer(initial.id, forcePersist = shouldPersist) { current ->
                        val nextProgress = when {
                            isFinishing -> current.progressPercent.coerceAtLeast(96)
                            normalizedProgress >= 0 -> maxOf(current.progressPercent, normalizedProgress)
                            else -> current.progressPercent
                        }
                        val nextDone = if (current.totalBytes > 0L && nextProgress > 0) {
                            (current.totalBytes * nextProgress) / 100L
                        } else {
                            current.downloadedBytes
                        }
                        current.copy(
                            progressPercent = nextProgress,
                            downloadedBytes = nextDone,
                            etaSeconds = etaSeconds,
                            speedBytesPerSec = if (isFinishing) 0L else (parsedSpeed ?: current.speedBytesPerSec),
                            statusPhase = if (isFinishing) "Finishing up" else null,
                        )
                    }
                }
            }

            if (hasFreshInfoJson) {
                try {
                    executeYtDlp(useInfoJson = true, url = targetUrl, referer = initial.refererUrl)
                } catch (e: YoutubeDLException) {
                    if (!isTransferActive(initial.id)) return
                    // Signed URLs inside cached info JSON may have expired — retry live once
                    clearPartialDownloads(stageDir)
                    executeYtDlp(useInfoJson = false, url = targetUrl, referer = initial.refererUrl)
                }
            } else {
                executeYtDlp(useInfoJson = false, url = targetUrl, referer = initial.refererUrl)
            }

            if (!isTransferActive(initial.id)) return

            val downloadedFile = findCompletedMediaFile(stageDir, initial.category)
                ?: throw IOException("No media file was saved from this link")

            val metadata = MediaFileInspector.inspect(downloadedFile)
            val finalTitle = metadata.title ?: resolvedTitle
            val finalExt = downloadedFile.extension.lowercase(Locale.US)
                .ifBlank {
                    if (initial.category == MediaCategory.MUSIC) initial.audioFormat.ext else "mp4"
                }
            val destFile = allocateUniqueVaultFile(finalTitle, finalExt)
            moveFileCleanly(downloadedFile, destFile)
            runCatching { stageDir.deleteRecursively() }

            val finalBytes = destFile.length()
            val finalThumbFile = MediaThumbnailHelper.ensureThumbnailForLocalFile(
                context = appContext,
                id = initial.id,
                mediaFile = destFile,
                thumbnailUrl = resolvedThumbUrl,
                sourceUrl = initial.sourceUrl,
                client = httpClient,
            )
            val mediaStoreUri = MediaStoreExporter.exportToGallery(appContext, destFile, finalTitle, initial.category)
            val savedItem = SavedMediaItem(
                id = initial.id,
                title = finalTitle,
                category = initial.category,
                sizeLabel = LinkMetadataHelper.formatBytes(finalBytes),
                sizeBytes = finalBytes,
                formatLabel = finalExt.uppercase(Locale.US),
                dateLabel = currentDateLabel(),
                savedTimestampMs = System.currentTimeMillis(),
                sourceUrl = initial.sourceUrl,
                localFilePath = destFile.absolutePath,
                durationSeconds = if (metadata.durationSeconds > 0) metadata.durationSeconds else infoDurationSec,
                platform = platformName,
                resolution = metadata.resolution.ifBlank { infoResolution },
                mediaStoreUri = mediaStoreUri,
                thumbnailUrl = resolvedThumbUrl,
                thumbnailPath = finalThumbFile?.absolutePath.orEmpty(),
            )
            completeTransfer(initial.id, savedItem)
        } catch (_: YoutubeDL.CanceledException) {
            // Paused or cancelled cleanly
        } catch (_: CancellationException) {
            // Paused or cancelled cleanly
        } catch (e: Exception) {
            if (!isTransferActive(initial.id)) return
            if (!skipScraperFallback && initial.extractionUrl.isBlank()) {
                val resolvedPage = if (LinkMetadataHelper.isShortOrShareRedirectUrl(initial.sourceUrl)) {
                    WebPageMediaScraper.resolveRedirectUrl(initial.sourceUrl, httpClient)
                } else {
                    initial.sourceUrl
                }
                val scraped = WebPageMediaScraper.scrape(resolvedPage, httpClient)
                    ?.takeIf { it.hasPlayableMedia }
                if (scraped != null) {
                    val updatedTitle = scraped.title?.takeIf { it.isNotBlank() } ?: initial.title
                    val updatedThumb = scraped.thumbnailUrl?.takeIf { it.isNotBlank() } ?: initial.thumbnailUrl
                    updateTransfer(initial.id, forcePersist = true) { current ->
                        current.copy(
                            title = updatedTitle,
                            thumbnailUrl = updatedThumb,
                            statusPhase = "Starting download...",
                            errorMessage = null,
                        )
                    }
                    if (updatedThumb.isNotBlank() && updatedThumb != initial.thumbnailUrl) {
                        launchThumbnailPrefetch(initial.id, updatedThumb, initial.sourceUrl)
                    }
                    clearPartialDownloads(stageDir)
                    val scrapedExt = LinkMetadataHelper.extensionFromUrl(scraped.mediaUrl)
                    val needsExtractor = scraped.isManifest ||
                        (initial.category == MediaCategory.MUSIC && !LinkMetadataHelper.isAudioExtension(scrapedExt))
                    if (needsExtractor) {
                        runExtractorTransfer(
                            initial.copy(
                                title = updatedTitle,
                                thumbnailUrl = updatedThumb,
                                extractionUrl = scraped.mediaUrl,
                                refererUrl = scraped.pageUrl,
                                infoJsonPath = "",
                            ),
                            skipScraperFallback = true,
                        )
                    } else {
                        runDirectHttpTransfer(
                            initial.copy(
                                title = updatedTitle,
                                thumbnailUrl = updatedThumb,
                                directMediaUrl = scraped.mediaUrl,
                                refererUrl = scraped.pageUrl,
                                infoJsonPath = "",
                            ),
                        )
                    }
                    return
                }
            }
            markTransferFailed(initial.id, mapExtractorError(e.message))
        } finally {
            lastPersistMap.remove(initial.id)
            lastUiEmitMap.remove(initial.id)
            transferJobs.remove(initial.id)
        }
    }

    private fun buildExtractorRequest(
        initial: TransferItem,
        stageDir: File,
        targetUrl: String,
        referer: String,
        infoJsonPath: String,
    ): YoutubeDLRequest {
        val request = if (infoJsonPath.isNotBlank()) {
            YoutubeDLRequest(emptyList()).apply {
                addOption("--load-info-json", infoJsonPath)
            }
        } else {
            YoutubeDLRequest(targetUrl)
        }
        request.apply {
            addOption("--no-playlist")
            addOption("--continue")
            addOption("--no-mtime")
            addOption("--newline")
            addOption("--no-check-certificates")
            addOption("--geo-bypass")
            addOption("--cache-dir", ExtractorRuntime.cacheDir(appContext).absolutePath)
            addOption("--concurrent-fragments", 8)
            addOption("--http-chunk-size", "10M")
            addOption("--buffer-size", "64K")
            addOption("--retries", 3)
            addOption("--fragment-retries", 3)
            addOption("--socket-timeout", 20)
            addOption("-o", "${stageDir.absolutePath}/%(title).80B.%(ext)s")
            if (referer.isNotBlank()) {
                addOption("--referer", referer)
                addOption("--user-agent", LinkMetadataHelper.BROWSER_USER_AGENT)
            }

            if (initial.category == MediaCategory.MUSIC) {
                addOption(
                    "-f",
                    LinkMetadataHelper.buildYtDlpFormatSelector(
                        category = MediaCategory.MUSIC,
                        audioFormat = initial.audioFormat,
                    ),
                )
                addOption("-x")
                if (initial.audioFormat == AudioOutputFormat.M4A_ORIGINAL) {
                    addOption("--audio-format", "m4a")
                } else {
                    addOption("--audio-format", "mp3")
                    addOption(
                        "--audio-quality",
                        if (initial.audioFormat == AudioOutputFormat.MP3_COMPACT) "128K" else "320K",
                    )
                    addOption("--postprocessor-args", "ExtractAudio:-threads 4")
                }
                addOption("--embed-metadata")
            } else {
                addOption(
                    "-f",
                    LinkMetadataHelper.buildYtDlpFormatSelector(
                        category = MediaCategory.VIDEO,
                        maxShortSide = initial.maxShortSide,
                        formatId = initial.formatId,
                        hasAudioTrack = initial.hasAudioTrack,
                    ),
                )
                addOption("--merge-output-format", "mp4")
                addOption("--embed-metadata")
            }
        }
        return request
    }

    private fun clearPartialDownloads(stageDir: File) {
        runCatching {
            stageDir.listFiles()?.forEach { child ->
                if (child.isFile) child.delete()
            }
        }
    }

    private suspend fun runDirectHttpTransfer(initial: TransferItem) {
        val stageDir = File(stagingRoot, initial.id).apply { mkdirs() }
        val partFile = File(stageDir, "download.part")
        val targetUrl = initial.directMediaUrl.ifBlank { initial.sourceUrl }

        try {
            updateTransfer(initial.id, forcePersist = true) {
                it.copy(statusPhase = "Starting download...", errorMessage = null, speedBytesPerSec = 0L)
            }
            if (initial.thumbnailUrl.isNotBlank()) {
                launchThumbnailPrefetch(initial.id, initial.thumbnailUrl, initial.sourceUrl)
            }

            val result = ParallelHttpDownloader.download(
                url = targetUrl,
                partFile = partFile,
                client = httpClient,
                referer = initial.refererUrl,
                isActive = { isTransferActive(initial.id) },
                onProgress = { downloaded, totalBytes, speedBps, contentType, contentDisposition ->
                    val resolvedCategory = LinkMetadataHelper.inferCategory(
                        url = targetUrl,
                        contentType = contentType,
                    )
                    val resolvedTitle = LinkMetadataHelper.deriveFriendlyTitle(
                        url = targetUrl,
                        preferredTitle = initial.title.takeUnless { it == "Saved Video Clip" || it.endsWith(" Media") },
                        contentDisposition = contentDisposition,
                    )
                    val percent = if (totalBytes > 0L) {
                        ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 99)
                    } else {
                        0 // The server did not report a size, so there is no real percentage
                    }
                    val now = System.currentTimeMillis()
                    val shouldPersist = now - (lastPersistMap[initial.id] ?: 0L) >= 2500L || percent >= 99
                    if (shouldPersist) lastPersistMap[initial.id] = now
                    updateTransfer(initial.id, forcePersist = shouldPersist) { item ->
                        item.copy(
                            title = resolvedTitle,
                            category = if (initial.qualityLabel.isBlank()) resolvedCategory else item.category,
                            progressPercent = percent,
                            downloadedBytes = downloaded,
                            totalBytes = totalBytes.coerceAtLeast(0L),
                            speedBytesPerSec = speedBps,
                            statusPhase = null,
                        )
                    }
                },
            )

            if (result.delegatedToExtractor) {
                runCatching { stageDir.deleteRecursively() }
                if (initial.category == MediaCategory.IMAGE) {
                    markTransferFailed(initial.id, "Image unavailable at this link")
                    return
                }
                runExtractorTransfer(initial.copy(directMediaUrl = "", directAsIs = false))
                return
            }
            if (result.pausedOrCanceled || !isTransferActive(initial.id)) return

            val resolvedCategory = if (initial.qualityLabel.isNotBlank()) {
                initial.category
            } else {
                LinkMetadataHelper.inferCategory(
                    url = targetUrl,
                    contentType = result.contentType,
                )
            }
            val resolvedTitle = LinkMetadataHelper.deriveFriendlyTitle(
                url = targetUrl,
                preferredTitle = initial.title.takeUnless { it == "Saved Video Clip" || it.endsWith(" Media") },
                contentDisposition = result.contentDisposition,
            )
            val extFromDisposition = LinkMetadataHelper.extractFilenameFromContentDisposition(result.contentDisposition)
                ?.substringAfterLast('.', "")
                ?.takeIf { it.length in 2..5 }
            val finalExt = (LinkMetadataHelper.extensionFromMimeType(result.contentType)?.takeIf { resolvedCategory == MediaCategory.IMAGE }
                ?: extFromDisposition
                ?: LinkMetadataHelper.extensionFromUrl(targetUrl)?.takeIf {
                    resolvedCategory != MediaCategory.IMAGE || LinkMetadataHelper.isImageExtension(it)
                }
                ?: LinkMetadataHelper.extensionFromMimeType(result.contentType)
                ?: when (resolvedCategory) {
                    MediaCategory.MUSIC -> "mp3"
                    MediaCategory.IMAGE -> "jpg"
                    MediaCategory.VIDEO -> "mp4"
                }).lowercase(Locale.US)
            val destFile = allocateUniqueVaultFile(resolvedTitle, finalExt)
            moveFileCleanly(partFile, destFile)
            runCatching { stageDir.deleteRecursively() }

            val metadata = MediaFileInspector.inspect(destFile)
            val finalBytes = destFile.length().coerceAtLeast(result.downloadedBytes)
            val finalTitle = metadata.title ?: resolvedTitle
            val finalThumbFile = MediaThumbnailHelper.ensureThumbnailForLocalFile(
                context = appContext,
                id = initial.id,
                mediaFile = destFile,
                thumbnailUrl = initial.thumbnailUrl,
                sourceUrl = initial.sourceUrl,
                client = httpClient,
            )
            val mediaStoreUri = MediaStoreExporter.exportToGallery(appContext, destFile, finalTitle, resolvedCategory)

            val savedItem = SavedMediaItem(
                id = initial.id,
                title = finalTitle,
                category = resolvedCategory,
                sizeLabel = LinkMetadataHelper.formatBytes(finalBytes),
                sizeBytes = finalBytes,
                formatLabel = finalExt.uppercase(Locale.US),
                dateLabel = currentDateLabel(),
                savedTimestampMs = System.currentTimeMillis(),
                sourceUrl = initial.sourceUrl,
                localFilePath = destFile.absolutePath,
                durationSeconds = metadata.durationSeconds,
                platform = LinkMetadataHelper.detectPlatformName(initial.sourceUrl),
                resolution = metadata.resolution,
                mediaStoreUri = mediaStoreUri,
                thumbnailUrl = initial.thumbnailUrl,
                thumbnailPath = finalThumbFile?.absolutePath.orEmpty(),
            )
            completeTransfer(initial.id, savedItem)
        } catch (_: CancellationException) {
            // Paused or cancelled cleanly
        } catch (e: Exception) {
            if (!isTransferActive(initial.id)) return
            markTransferFailed(initial.id, mapExtractorError(e.message))
        } finally {
            lastPersistMap.remove(initial.id)
            lastUiEmitMap.remove(initial.id)
            transferJobs.remove(initial.id)
        }
    }

    private fun launchThumbnailPrefetch(transferId: String, thumbUrl: String, sourceUrl: String) {
        scope.launch {
            if (!isTransferActive(transferId)) return@launch
            val cached = MediaThumbnailHelper.downloadAndCacheThumbnail(
                context = appContext,
                id = transferId,
                primaryUrl = thumbUrl,
                fallbackUrl = LinkMetadataHelper.deriveFallbackThumbnailUrl(sourceUrl),
                client = httpClient,
            ) ?: return@launch
            val stillTracked = _state.value.activeTransfers.any { it.id == transferId } ||
                _state.value.savedItems.any { it.id == transferId }
            if (!stillTracked) {
                MediaThumbnailHelper.evict(appContext, transferId, cached.absolutePath)
                return@launch
            }
            if (isTransferActive(transferId)) {
                updateTransfer(transferId, forcePersist = false) { current ->
                    current.copy(thumbnailPath = cached.absolutePath)
                }
            }
        }
    }

    private fun isTransferActive(transferId: String): Boolean =
        _state.value.activeTransfers.firstOrNull { it.id == transferId }?.status == TransferStatus.ACTIVE

    private fun updateTransfer(
        transferId: String,
        forcePersist: Boolean,
        transform: (TransferItem) -> TransferItem,
    ) {
        updateAndPersist(persistToDisk = forcePersist) { current ->
            current.copy(
                activeTransfers = current.activeTransfers.map { item ->
                    if (item.id == transferId) transform(item) else item
                },
            )
        }
    }

    private fun markTransferFailed(transferId: String, message: String) {
        updateAndPersist { current ->
            current.copy(
                activeTransfers = current.activeTransfers.map { item ->
                    if (item.id == transferId && item.status == TransferStatus.ACTIVE) {
                        item.copy(
                            status = TransferStatus.FAILED,
                            statusPhase = null,
                            waitingForWifi = false,
                            errorMessage = message,
                        )
                    } else {
                        item
                    }
                },
            )
        }
    }

    private suspend fun completeTransfer(transferId: String, savedItem: SavedMediaItem) {
        transferJobs.remove(transferId)
        lastPersistMap.remove(transferId)
        lastUiEmitMap.remove(transferId)
        val shouldNotify = _state.value.settings.notifyWhenSaved
        updateAndPersist { current ->
            current.copy(
                activeTransfers = current.activeTransfers.filterNot { it.id == transferId },
                savedItems = listOf(savedItem) + current.savedItems.filterNot { it.id == savedItem.id },
            )
        }
        if (shouldNotify) {
            withContext(Dispatchers.Main) {
                DownloadNotifier.notifySaved(appContext, savedItem)
            }
        }
    }

    private fun findCompletedMediaFile(stageDir: File, category: MediaCategory): File? {
        val baseIgnored = setOf("part", "ytdl", "temp", "tmp", "json", "info", "meta")
        val files = stageDir.listFiles()
            ?.filter { it.isFile && it.length() > 0L && it.extension.lowercase(Locale.US) !in baseIgnored }
            .orEmpty()
        if (category == MediaCategory.IMAGE) {
            return files.filter { LinkMetadataHelper.isImageExtension(it.extension) }.maxByOrNull { it.length() }
                ?: files.maxByOrNull { it.length() }
        }
        // Skip cover-art side files written next to the real video/audio
        return files.filterNot { LinkMetadataHelper.isImageExtension(it.extension) }.maxByOrNull { it.length() }
    }

    private fun allocateUniqueVaultFile(title: String, ext: String): File {
        val safeBase = LinkMetadataHelper.sanitizeFileName(title, "Saved Media")
        val suffix = if (ext.isNotBlank()) ".$ext" else ""
        var candidate = File(vaultDir, "$safeBase$suffix")
        var counter = 2
        while (candidate.exists()) {
            candidate = File(vaultDir, "$safeBase ($counter)$suffix")
            counter += 1
        }
        return candidate
    }

    private fun moveFileCleanly(source: File, dest: File) {
        dest.parentFile?.mkdirs()
        if (dest.exists()) dest.delete()
        if (!source.renameTo(dest)) {
            source.copyTo(dest, overwrite = true)
            source.delete()
        }
    }

    private fun mapExtractorError(rawMessage: String?): String {
        val msg = rawMessage?.lowercase(Locale.US).orEmpty()
        return when {
            msg.contains("private") || msg.contains("login") || msg.contains("sign in") || msg.contains("cookies") ->
                "Private or login-required link"
            msg.contains("unavailable") || msg.contains("not available") || msg.contains("removed") || msg.contains("404") ->
                "Video unavailable or removed"
            msg.contains("unsupported url") || msg.contains("no suitable") ->
                "Unsupported link — try another URL"
            msg.contains("network") || msg.contains("timed out") || msg.contains("resolve host") || msg.contains("connection") ->
                "Network error — tap Resume"
            msg.contains("no space") ->
                "Not enough storage space"
            else ->
                "Could not save — tap Resume to retry"
        }
    }

    fun renameSavedItem(id: String, newTitle: String) {
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty()) return
        val existing = _state.value.savedItems.firstOrNull { it.id == id } ?: return
        val oldFile = File(existing.localFilePath)
        var newPath = existing.localFilePath
        val ext = oldFile.extension.lowercase(Locale.US)
        if (oldFile.exists() && oldFile.parentFile?.name == "vault") {
            val targetFile = allocateUniqueVaultFile(trimmed, ext)
            if (targetFile.absolutePath != oldFile.absolutePath && oldFile.renameTo(targetFile)) {
                newPath = targetFile.absolutePath
            }
        }
        MediaStoreExporter.renameInMediaStore(appContext, existing.mediaStoreUri, trimmed, ext)
        updateAndPersist { current ->
            current.copy(
                savedItems = current.savedItems.map { item ->
                    if (item.id == id) item.copy(title = trimmed, localFilePath = newPath) else item
                },
            )
        }
    }

    fun toggleFavorite(id: String) {
        updateAndPersist { current ->
            current.copy(
                savedItems = current.savedItems.map { item ->
                    if (item.id == id) item.copy(isFavorite = !item.isFavorite) else item
                },
            )
        }
    }

    fun deleteSavedItem(id: String) {
        val target = _state.value.savedItems.firstOrNull { it.id == id }
        if (target != null) {
            if (target.localFilePath.isNotBlank()) {
                val file = File(target.localFilePath)
                if (file.parentFile?.name == "vault") {
                    runCatching { file.delete() }
                }
            }
            MediaStoreExporter.deleteFromMediaStore(appContext, target.mediaStoreUri)
            MediaThumbnailHelper.evict(appContext, id, target.thumbnailPath)
        }
        updateAndPersist { current ->
            current.copy(savedItems = current.savedItems.filterNot { it.id == id })
        }
    }

    fun clearHistory() {
        val activeIds = _state.value.activeTransfers.map { it.id }
        activeIds.forEach { id ->
            runCatching { YoutubeDL.getInstance().destroyProcessById(id) }
        }
        transferJobs.values.forEach { it.cancel() }
        transferJobs.clear()
        lastPersistMap.clear()
        lastUiEmitMap.clear()

        _state.value.savedItems.forEach { item ->
            MediaStoreExporter.deleteFromMediaStore(appContext, item.mediaStoreUri)
        }
        MediaThumbnailHelper.clearAll(appContext)
        runCatching {
            vaultDir.listFiles()?.forEach { child ->
                child.deleteRecursively()
            }
            stagingRoot.mkdirs()
            thumbsDir.mkdirs()
        }
        updateAndPersist { current ->
            current.copy(
                savedItems = emptyList(),
                activeTransfers = emptyList(),
            )
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val prevWifiOnly = _state.value.settings.wifiOnly
        updateAndPersist { current ->
            current.copy(settings = transform(current.settings))
        }
        val nextWifiOnly = _state.value.settings.wifiOnly
        if (prevWifiOnly && !nextWifiOnly) {
            resumeWifiWaitingTransfers()
        } else if (!prevWifiOnly && nextWifiOnly && !isUnmeteredNetworkAvailable()) {
            pauseActiveForWifi()
        }
    }

    fun isUnmeteredNetworkAvailable(): Boolean {
        val cm = connectivityManager ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private fun currentDateLabel(): String =
        SimpleDateFormat("MMM d", Locale.US).format(Date())

    fun close() {
        networkCallback?.let { cb ->
            runCatching { connectivityManager?.unregisterNetworkCallback(cb) }
        }
        networkCallback = null
        scope.cancel()
    }
}
