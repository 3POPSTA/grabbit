package com.grabbit.downloader.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.grabbit.downloader.GrabbitApplication
import com.grabbit.downloader.core.Core
import com.grabbit.downloader.data.AppSettings
import com.grabbit.downloader.data.LinkAnalysisUiModel
import com.grabbit.downloader.data.MainTab
import com.grabbit.downloader.data.MediaCategory
import com.grabbit.downloader.data.PersistedAppState
import com.grabbit.downloader.data.SaveState
import com.grabbit.downloader.data.SavedMediaItem
import com.grabbit.downloader.data.StatusFolders
import com.grabbit.downloader.data.StorageHelper
import com.grabbit.downloader.data.VaultFilter
import com.grabbit.downloader.data.WhatsAppStatus
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class StatusAccess {
    LOADING,
    NEEDS_FOLDER,
    READY,
}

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
    val qualitySheetModel: LinkAnalysisUiModel? = null,
    val qualitySheetCategory: MediaCategory = MediaCategory.VIDEO,
    val selectedQualityOptionId: String? = null,
    val toastMessage: String? = null,
    val statusAccess: StatusAccess = StatusAccess.LOADING,
    val statuses: List<WhatsAppStatus> = emptyList(),
    val statusFilter: VaultFilter = VaultFilter.ALL,
    val savingStatuses: Set<String> = emptySet(),
    /** WhatsApp Business is on this phone, but its folder was not chosen yet. */
    val canAddBusiness: Boolean = false,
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
                val matchesCat = vaultFilter.matches(item.category)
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

    val filteredStatuses: List<WhatsAppStatus>
        get() = statuses.filter { statusFilter.matches(it.category) }

    fun saveStateOf(source: String): SaveState = when {
        appState.savedItems.any { it.sourceUrl == source } -> SaveState.SAVED
        source in savingStatuses -> SaveState.SAVING
        else -> SaveState.NOT_SAVED
    }

    /** What the player scrolls through: the list the user is looking at, or everything, newest first. */
    fun queueFor(itemId: String): List<String> {
        if (selectedTab == MainTab.STATUS) return filteredStatuses.map { it.source }
        val visible = if (selectedTab == MainTab.DOWNLOADS) filteredVaultItems else emptyList()
        return visible.ifEmpty { appState.savedItems.sortedByDescending { it.savedTimestampMs } }
            .map { it.id }
            .let { ids -> if (itemId in ids) ids else listOf(itemId) + ids }
    }

    val playerItems: List<SavedMediaItem>
        get() = playerQueue.mapNotNull { id ->
            findSavedItem(id) ?: statuses.firstOrNull { it.source == id }?.asPreview()
        }

    fun findSavedItem(id: String?): SavedMediaItem? =
        id?.let { target -> appState.savedItems.firstOrNull { it.id == target } }
}

class GrabbitViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = (application as GrabbitApplication).repository
    private var lastHandledUrl: String? = null
    private var preInspectJob: Job? = null
    private var activeSheetInspectJob: Job? = null
    private var statusJob: Job? = null
    private var choosingFolder = false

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
                _uiState.update { it.copy(appState = repoState) }
            }
        }
    }

    fun selectTab(tab: MainTab) {
        _uiState.update { it.copy(selectedTab = tab) }
        refreshStatuses()
    }

    /** Reads the status folders again, but only while they are on screen. */
    fun refreshStatuses() {
        if (_uiState.value.selectedTab != MainTab.STATUS) return
        // Coming back from the folder picker also resumes the app; the chosen folder is still being checked then
        if (choosingFolder) return
        statusJob?.cancel()
        statusJob = viewModelScope.launch { loadStatuses() }
    }

    private suspend fun loadStatuses() {
        val app = getApplication<Application>()
        val folders = StatusFolders.granted(app)
        val found = if (folders.isEmpty()) null else repository.statuses(folders)
        _uiState.update {
            it.copy(
                statusAccess = if (found == null) StatusAccess.NEEDS_FOLDER else StatusAccess.READY,
                statuses = found.orEmpty(),
                canAddBusiness = !StatusFolders.coversBusiness(folders) &&
                    StatusFolders.isInstalled(app, StatusFolders.WHATSAPP_BUSINESS),
            )
        }
    }

    /** Keeps access to the folder when it holds statuses. Null means the user went back without choosing. */
    fun onStatusFolderChosen(folder: Uri?) {
        if (folder == null) return
        val app = getApplication<Application>()
        // Choosing a folder that is already in use must not end its access
        val known = folder in StatusFolders.granted(app)
        choosingFolder = true
        statusJob?.cancel()
        statusJob = viewModelScope.launch {
            try {
                val usable = StatusFolders.keep(app, folder) && repository.statuses(listOf(folder)) != null
                if (!usable) {
                    if (!known) StatusFolders.release(app, folder)
                    showMessage("No WhatsApp statuses in that folder")
                }
                loadStatuses()
            } finally {
                choosingFolder = false
            }
        }
    }

    fun onStatusFilterSelected(filter: VaultFilter) {
        _uiState.update { it.copy(statusFilter = filter) }
    }

    fun saveStatus(source: String) {
        val status = _uiState.value.statuses.firstOrNull { it.source == source } ?: return
        if (_uiState.value.saveStateOf(source) != SaveState.NOT_SAVED) return
        _uiState.update { it.copy(savingStatuses = it.savingStatuses + status.source) }
        viewModelScope.launch {
            val saved = repository.saveStatus(status)
            _uiState.update { it.copy(savingStatuses = it.savingStatuses - status.source) }
            showMessage(if (saved) "Saved to Downloads" else "Could not save this status")
            refreshStorageLabel()
            if (!saved) refreshStatuses()
        }
    }

    fun showMessage(message: String) {
        _uiState.update { it.copy(toastMessage = message) }
    }

    private fun findLink(text: String?): String? = text?.let(Core::findLink)

    fun refreshStorageLabel() {
        _uiState.update { it.copy(freeStorageLabel = StorageHelper.getAvailableStorageLabel()) }
    }

    fun onUrlInputChange(value: String) {
        _uiState.update {
            it.copy(
                urlInput = value,
            )
        }
        val extracted = Core.findLink(value)
        if (extracted != null && Core.isLink(extracted)) {
            schedulePreInspect(extracted, debounceMs = 400L)
        } else {
            preInspectJob?.cancel()
        }
    }

    fun clearUrlInput() {
        _uiState.update { it.copy(urlInput = "") }
    }

    fun pasteFromClipboard(clipboardText: String?) {
        val extracted = findLink(clipboardText)
        if (extracted != null) {
            openQualitySheet(extracted)
        } else {
            _uiState.update { it.copy(toastMessage = "No link copied yet") }
        }
    }

    fun maybeAutoPasteFromClipboard(clipboardText: String?) {
        if (!_uiState.value.appState.settings.autoPasteLinks) return
        if (_uiState.value.urlInput.isNotBlank()) return
        val extracted = findLink(clipboardText) ?: return
        if (Core.normalizeLink(extracted) == lastHandledUrl) return
        lastHandledUrl = Core.normalizeLink(extracted)
        _uiState.update { it.copy(urlInput = extracted) }
        schedulePreInspect(extracted, debounceMs = 900L)
    }

    /** A link shared from another app goes straight to the quality picker. */
    fun handleSharedText(sharedText: String?) {
        val link = findLink(sharedText)
            ?: sharedText?.trim()?.takeIf { Core.isLink(it) }
        if (link == null) {
            _uiState.update { it.copy(toastMessage = "No link found") }
            return
        }
        _uiState.update { it.copy(selectedTab = MainTab.HOME, playerItemId = null, optionsSheetItemId = null) }
        openQualitySheet(link)
    }

    fun onSaveNowClicked(clipboardText: String?) {
        val link = _uiState.value.urlInput.ifBlank { findLink(clipboardText).orEmpty() }
        when {
            link.isBlank() -> _uiState.update { it.copy(toastMessage = "Paste a link first") }
            !Core.isLink(link) -> _uiState.update { it.copy(toastMessage = "That link is not valid") }
            else -> openQualitySheet(link)
        }
    }

    fun retryQualityLookup() {
        _uiState.value.qualitySheetModel?.let { openQualitySheet(it.url) }
    }

    /** Opens the picker in its loading state. Choices appear only once the real ones are known. */
    private fun openQualitySheet(rawUrl: String) {
        val url = Core.normalizeLink(rawUrl)
        lastHandledUrl = url
        preInspectJob?.cancel()
        activeSheetInspectJob?.cancel()
        _uiState.update {
            it.copy(
                urlInput = url,
                qualitySheetModel = repository.preview(url),
                selectedQualityOptionId = null,
            )
        }
        activeSheetInspectJob = viewModelScope.launch {
            val resolved = repository.analyzeLink(url)
            val category = resolved.defaultCategory ?: MediaCategory.VIDEO
            _uiState.update { state ->
                if (state.qualitySheetModel?.url != url) return@update state
                state.copy(
                    qualitySheetModel = resolved,
                    qualitySheetCategory = category,
                    selectedQualityOptionId = resolved.defaultOptionFor(category),
                )
            }
        }
    }

    fun selectQualitySheetCategory(category: MediaCategory) {
        _uiState.update { state ->
            val model = state.qualitySheetModel ?: return@update state
            state.copy(
                qualitySheetCategory = category,
                selectedQualityOptionId = model.defaultOptionFor(category),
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

        _uiState.update {
            it.copy(
                urlInput = "",
                qualitySheetModel = null,
                selectedQualityOptionId = null,
            )
        }
        viewModelScope.launch {
            if (!repository.startDownload(model, category, chosen.id)) showWaitingForWifi()
        }
    }

    private fun showWaitingForWifi() {
        _uiState.update {
            it.copy(toastMessage = "Waiting for Wi-Fi — turn off in Settings to use mobile data")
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
        viewModelScope.launch {
            if (!repository.togglePauseResume(transferId)) showWaitingForWifi()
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

    fun clearToastMessage() {
        _uiState.update { it.copy(toastMessage = null) }
    }
}
