package com.grabbit.downloader.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.grabbit.downloader.GrabbitApplication
import com.grabbit.downloader.data.AppSettings
import com.grabbit.downloader.data.LinkAnalysisUiModel
import com.grabbit.downloader.data.LinkMetadataHelper
import com.grabbit.downloader.data.MainTab
import com.grabbit.downloader.data.MediaCategory
import com.grabbit.downloader.data.MediaLinkAnalyzer
import com.grabbit.downloader.data.PersistedAppState
import com.grabbit.downloader.data.SavedMediaItem
import com.grabbit.downloader.data.StorageHelper
import com.grabbit.downloader.data.TransferStatus
import com.grabbit.downloader.data.VaultFilter
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class GrabbitUiState(
    val selectedTab: MainTab = MainTab.HOME,
    val freeStorageLabel: String = "0.0 GB left",
    val urlInput: String = "",
    val vaultSearchQuery: String = "",
    val vaultFilter: VaultFilter = VaultFilter.ALL,
    val optionsSheetItemId: String? = null,
    val playerItemId: String? = null,
    val playerQueue: List<String> = emptyList(),
    val renameDialogItemId: String? = null,
    val detailsDialogItemId: String? = null,
    val showClearHistoryDialog: Boolean = false,
    val historyClearedFeedback: Boolean = false,
    val qualitySheetModel: LinkAnalysisUiModel? = null,
    val qualitySheetCategory: MediaCategory = MediaCategory.VIDEO,
    val selectedQualityOptionId: String? = null,
    val toastMessage: String? = null,
    val appState: PersistedAppState = PersistedAppState(),
) {

    val recentSavedItems: List<SavedMediaItem>
        get() = appState.savedItems
            .sortedByDescending { it.savedTimestampMs }
            .take(3)

    val filteredVaultItems: List<SavedMediaItem>
        get() {
            val query = vaultSearchQuery.trim().lowercase()
            val searchingFavorites = query == "favorite" || query == "favorites" || query == "starred"
            return appState.savedItems.filter { item ->
                val matchesCat = when (vaultFilter) {
                    VaultFilter.ALL -> true
                    VaultFilter.VIDEOS -> item.category == MediaCategory.VIDEO
                    VaultFilter.MUSIC -> item.category == MediaCategory.MUSIC
                    VaultFilter.IMAGES -> item.category == MediaCategory.IMAGE
                }
                val catName = when (item.category) {
                    MediaCategory.VIDEO -> "videos"
                    MediaCategory.MUSIC -> "music"
                    MediaCategory.IMAGE -> "images"
                }
                val matchesQuery = query.isEmpty() ||
                    item.title.lowercase().contains(query) ||
                    catName.contains(query) ||
                    item.formatLabel.lowercase().contains(query) ||
                    item.platform.lowercase().contains(query) ||
                    (searchingFavorites && item.isFavorite)
                matchesCat && matchesQuery
            }
        }

    /** What the player scrolls through: the list the user is looking at, or everything, newest first. */
    fun queueFor(itemId: String): List<String> {
        val visible = if (selectedTab == MainTab.DOWNLOADS) filteredVaultItems else emptyList()
        return visible.ifEmpty { appState.savedItems.sortedByDescending { it.savedTimestampMs } }
            .map { it.id }
            .let { ids -> if (itemId in ids) ids else listOf(itemId) + ids }
    }

    val playerItems: List<SavedMediaItem>
        get() = playerQueue.mapNotNull(::findSavedItem)

    fun findSavedItem(id: String?): SavedMediaItem? =
        id?.let { target -> appState.savedItems.firstOrNull { it.id == target } }
}

class GrabbitViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = (application as GrabbitApplication).repository
    private var lastHandledUrl: String? = null
    private var preInspectJob: Job? = null
    private var activeSheetInspectJob: Job? = null

    private val _uiState = MutableStateFlow(
        GrabbitUiState(
            freeStorageLabel = StorageHelper.getAvailableStorageLabel(),
            appState = repository.state.value,
        ),
    )
    val uiState: StateFlow<GrabbitUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            repository.state.collect { repoState ->
                _uiState.update { current ->
                    val hasAnyData = repoState.savedItems.isNotEmpty() || repoState.activeTransfers.isNotEmpty()
                    current.copy(
                        appState = repoState,
                        historyClearedFeedback = if (hasAnyData) false else current.historyClearedFeedback,
                    )
                }
            }
        }
    }

    fun selectTab(tab: MainTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun refreshStorageLabel() {
        _uiState.update { it.copy(freeStorageLabel = StorageHelper.getAvailableStorageLabel()) }
    }

    fun onUrlInputChange(value: String) {
        _uiState.update {
            it.copy(
                urlInput = value,
            )
        }
        val extracted = LinkMetadataHelper.extractUrl(value)
        if (extracted != null && LinkMetadataHelper.isValidHttpUrl(extracted)) {
            schedulePreInspect(extracted, debounceMs = 400L)
        } else {
            preInspectJob?.cancel()
        }
    }

    fun clearUrlInput() {
        _uiState.update { it.copy(urlInput = "") }
    }

    fun pasteFromClipboard(clipboardText: String?) {
        val extracted = LinkMetadataHelper.extractUrl(clipboardText)
        if (extracted != null) {
            openQualitySheet(extracted)
        } else {
            _uiState.update { it.copy(toastMessage = "No link copied yet") }
        }
    }

    fun maybeAutoPasteFromClipboard(clipboardText: String?) {
        if (!_uiState.value.appState.settings.autoPasteLinks) return
        if (_uiState.value.urlInput.isNotBlank()) return
        val extracted = LinkMetadataHelper.extractUrl(clipboardText) ?: return
        if (LinkMetadataHelper.normalizeLink(extracted) == lastHandledUrl) return
        lastHandledUrl = LinkMetadataHelper.normalizeLink(extracted)
        _uiState.update { it.copy(urlInput = extracted) }
        schedulePreInspect(extracted, debounceMs = 900L)
    }

    /** A link shared from another app goes straight to the quality picker. */
    fun handleSharedText(sharedText: String?) {
        val link = LinkMetadataHelper.extractUrl(sharedText)
            ?: sharedText?.trim()?.takeIf { LinkMetadataHelper.isValidHttpUrl(it) }
        if (link == null) {
            _uiState.update { it.copy(toastMessage = "No link found") }
            return
        }
        _uiState.update { it.copy(selectedTab = MainTab.HOME, playerItemId = null, optionsSheetItemId = null) }
        openQualitySheet(link)
    }

    fun onSaveNowClicked(clipboardText: String?) {
        val link = _uiState.value.urlInput.ifBlank { LinkMetadataHelper.extractUrl(clipboardText).orEmpty() }
        when {
            link.isBlank() -> _uiState.update { it.copy(toastMessage = "Paste a link first") }
            !LinkMetadataHelper.isValidHttpUrl(link) -> _uiState.update { it.copy(toastMessage = "That link is not valid") }
            else -> openQualitySheet(link)
        }
    }

    fun retryQualityLookup() {
        _uiState.value.qualitySheetModel?.let { openQualitySheet(it.url) }
    }

    /** Opens the picker in its loading state. Choices appear only once the real ones are known. */
    private fun openQualitySheet(rawUrl: String) {
        val url = LinkMetadataHelper.normalizeLink(rawUrl)
        lastHandledUrl = url
        preInspectJob?.cancel()
        activeSheetInspectJob?.cancel()
        _uiState.update {
            it.copy(
                urlInput = url,
                qualitySheetModel = repository.buildInstantAnalysis(url),
                selectedQualityOptionId = null,
            )
        }
        activeSheetInspectJob = viewModelScope.launch {
            val resolved = repository.analyzeLink(url)
            val category = MediaLinkAnalyzer.defaultCategory(resolved)
            _uiState.update { state ->
                if (state.qualitySheetModel?.url != url) return@update state
                state.copy(
                    qualitySheetModel = resolved,
                    qualitySheetCategory = category,
                    selectedQualityOptionId = MediaLinkAnalyzer.defaultOptionId(
                        model = resolved,
                        category = category,
                        settingQuality = state.appState.settings.videoQuality,
                    ),
                )
            }
        }
    }

    fun selectQualitySheetCategory(category: MediaCategory) {
        _uiState.update { state ->
            val model = state.qualitySheetModel ?: return@update state
            val optionId = MediaLinkAnalyzer.defaultOptionId(
                model = model,
                category = category,
                settingQuality = state.appState.settings.videoQuality,
            )
            state.copy(
                qualitySheetCategory = category,
                selectedQualityOptionId = optionId,
            )
        }
    }

    fun selectQualityOption(optionId: String) {
        _uiState.update { it.copy(selectedQualityOptionId = optionId) }
    }

    fun dismissQualitySheet() {
        activeSheetInspectJob?.cancel()
        activeSheetInspectJob = null
        _uiState.update {
            it.copy(
                qualitySheetModel = null,
                selectedQualityOptionId = null,
            )
        }
    }

    fun confirmQualityDownload() {
        val current = _uiState.value
        val model = current.qualitySheetModel ?: return
        val category = current.qualitySheetCategory
        val chosen = model.optionsFor(category).firstOrNull { it.id == current.selectedQualityOptionId } ?: return

        activeSheetInspectJob?.cancel()
        activeSheetInspectJob = null

        val startedImmediately = repository.startDownload(
            rawUrl = model.url,
            preferredTitle = model.title,
            categoryOverride = category,
            qualityOption = chosen,
            analysis = model,
        )
        _uiState.update {
            it.copy(
                urlInput = "",
                qualitySheetModel = null,
                selectedQualityOptionId = null,
                historyClearedFeedback = false,
                toastMessage = if (startedImmediately) {
                    null
                } else {
                    "Waiting for Wi-Fi — turn off in Settings to use mobile data"
                },
            )
        }
    }

    private fun schedulePreInspect(url: String, debounceMs: Long) {
        preInspectJob?.cancel()
        preInspectJob = viewModelScope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            runCatching { repository.analyzeLink(url) }
        }
    }

    fun toggleTransferPauseResume(transferId: String) {
        val before = _uiState.value.appState.activeTransfers.firstOrNull { it.id == transferId }
        repository.togglePauseResume(transferId)
        if (before != null && before.status != TransferStatus.ACTIVE &&
            _uiState.value.appState.settings.wifiOnly && !repository.isUnmeteredNetworkAvailable()
        ) {
            _uiState.update {
                it.copy(toastMessage = "Waiting for Wi-Fi — turn off in Settings to use mobile data")
            }
        }
    }

    fun cancelTransfer(transferId: String) {
        repository.cancelTransfer(transferId)
    }

    fun onVaultSearchChange(query: String) {
        _uiState.update { it.copy(vaultSearchQuery = query) }
    }

    fun onVaultFilterSelected(filter: VaultFilter) {
        _uiState.update { it.copy(vaultFilter = filter) }
    }

    fun openOptionsSheet(itemId: String) {
        _uiState.update { it.copy(optionsSheetItemId = itemId) }
    }

    fun closeOptionsSheet() {
        _uiState.update { it.copy(optionsSheetItemId = null) }
    }

    fun openPlayer(itemId: String) {
        _uiState.update { it.copy(optionsSheetItemId = null, playerItemId = itemId, playerQueue = it.queueFor(itemId)) }
    }

    fun closePlayer() {
        _uiState.update { it.copy(playerItemId = null) }
    }

    fun openRenameDialog(itemId: String) {
        _uiState.update { it.copy(optionsSheetItemId = null, renameDialogItemId = itemId) }
    }

    fun closeRenameDialog() {
        _uiState.update { it.copy(renameDialogItemId = null) }
    }

    fun confirmRename(itemId: String, newTitle: String) {
        repository.renameSavedItem(itemId, newTitle)
        _uiState.update { it.copy(renameDialogItemId = null, toastMessage = "Title updated") }
    }

    fun openDetailsDialog(itemId: String) {
        _uiState.update { it.copy(optionsSheetItemId = null, detailsDialogItemId = itemId) }
    }

    fun closeDetailsDialog() {
        _uiState.update { it.copy(detailsDialogItemId = null) }
    }

    fun deleteSavedItem(itemId: String) {
        repository.deleteSavedItem(itemId)
        _uiState.update { current ->
            // The player moves on to the next file and closes only when none are left
            val remaining = current.playerQueue - itemId
            current.copy(
                playerQueue = remaining,
                optionsSheetItemId = if (current.optionsSheetItemId == itemId) null else current.optionsSheetItemId,
                playerItemId = if (remaining.isEmpty()) null else current.playerItemId,
                detailsDialogItemId = if (current.detailsDialogItemId == itemId) null else current.detailsDialogItemId,
                toastMessage = "Removed from Downloads",
            )
        }
        refreshStorageLabel()
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        repository.updateSettings(transform)
    }

    fun showClearHistoryDialog() {
        _uiState.update { it.copy(showClearHistoryDialog = true) }
    }

    fun dismissClearHistoryDialog() {
        _uiState.update { it.copy(showClearHistoryDialog = false) }
    }

    fun confirmClearHistory() {
        repository.clearHistory()
        _uiState.update {
            it.copy(
                showClearHistoryDialog = false,
                historyClearedFeedback = true,
                optionsSheetItemId = null,
                playerItemId = null,
                toastMessage = "History cleared",
            )
        }
        refreshStorageLabel()
    }

    fun clearToastMessage() {
        _uiState.update { it.copy(toastMessage = null) }
    }
}
