package com.grabbit.downloader.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import com.grabbit.downloader.core.Core
import com.grabbit.downloader.core.CoreHost
import com.grabbit.downloader.service.DownloadForegroundService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** The app's view of the Rust engine: passes on what the user does and keeps the latest state for the screens. */
class GrabbitRepository(private val appContext: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    // One at a time and in order, away from the main thread because the engine writes to disk
    private val actions = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    private val _state = MutableStateFlow(PersistedAppState())
    val state: StateFlow<PersistedAppState> = _state.asStateFlow()

    init {
        DownloadNotifier.ensureChannel(appContext)
        DownloadForegroundService.ensureChannel(appContext)
        Core.start(
            host = CoreHost(appContext, ::onEngineState),
            filesDir = appContext.filesDir.path,
            noBackupDir = appContext.noBackupFilesDir.path,
            cacheDir = appContext.cacheDir.path,
            nativeLibraryDir = appContext.applicationInfo.nativeLibraryDir,
        )
        watchNetwork()
    }

    private fun onEngineState(text: String, full: Boolean) {
        if (full) {
            _state.value = json.decodeFromString(text)
        } else {
            val transfers = json.decodeFromString<List<TransferItem>>(text)
            _state.update { it.copy(activeTransfers = transfers) }
        }
        DownloadForegroundService.sync(appContext, _state.value.activeTransfers)
    }

    private fun watchNetwork() {
        val changed = object : ConnectivityManager.NetworkCallback() {
            private fun changed() {
                actions.launch { Core.networkChanged() }
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) = changed()

            override fun onAvailable(network: Network) = changed()

            override fun onLost(network: Network) = changed()
        }
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching {
            appContext.getSystemService(ConnectivityManager::class.java).registerNetworkCallback(request, changed)
        }
    }

    /** Loading placeholder shown while the link is inspected. Contains no selectable options. */
    fun preview(url: String): LinkAnalysisUiModel = json.decodeFromString(Core.preview(url))

    suspend fun analyzeLink(url: String): LinkAnalysisUiModel =
        withContext(Dispatchers.IO) { json.decodeFromString(Core.analyze(url)) }

    /** Lookups of other links end at once instead of holding up the next one. */
    fun keepLookups(urls: List<String>) = Core.keepLookups(urls.joinToString("\n"))

    /** Returns false when the downloads have to wait for Wi-Fi. */
    suspend fun startDownloads(choices: List<DownloadChoice>): Boolean = inOrder { Core.download(json.encodeToString(choices)) }

    /** Null when none of the folders holds statuses. */
    suspend fun statuses(folders: List<Uri>): List<WhatsAppStatus>? = withContext(Dispatchers.IO) {
        Core.statuses(folders.joinToString("\n"))?.let { json.decodeFromString<List<WhatsAppStatus>>(it) }
    }

    suspend fun saveStatus(status: WhatsAppStatus): Boolean = inOrder { Core.saveStatus(status.uri, status.name) }

    /** Returns false when resuming has to wait for Wi-Fi. */
    suspend fun togglePauseResume(transferId: String): Boolean = inOrder { Core.toggle(transferId) }

    private suspend fun <T> inOrder(action: () -> T): T = withContext(actions.coroutineContext) { action() }

    fun pauseAllActive() {
        actions.launch { Core.pauseAll() }
    }

    fun cancelTransfer(transferId: String) {
        actions.launch { Core.cancel(transferId) }
    }

    fun renameSavedItem(id: String, newTitle: String) {
        actions.launch { Core.rename(id, newTitle) }
    }

    fun deleteSavedItem(id: String) {
        actions.launch { Core.delete(id) }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        actions.launch { Core.updateSettings(json.encodeToString(transform(_state.value.settings))) }
    }
}
