package com.grabbit.downloader.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.grabbit.downloader.GrabbitApplication
import com.grabbit.downloader.core.Core
import com.grabbit.downloader.data.AppSettings
import com.grabbit.downloader.data.DownloadChoice
import com.grabbit.downloader.data.LinkPicks
import com.grabbit.downloader.data.MainTab
import com.grabbit.downloader.data.MediaCategory
import com.grabbit.downloader.data.PersistedAppState
import com.grabbit.downloader.data.SaveState
import com.grabbit.downloader.data.SavedMediaItem
import com.grabbit.downloader.data.StatusFolders
import com.grabbit.downloader.data.StorageHelper
import com.grabbit.downloader.data.VaultFilter
import com.grabbit.downloader.data.WhatsAppStatus
import com.grabbit.downloader.data.source
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** More would only wait for each other inside the engine. */
private const val LOOKUPS_AT_ONCE = 4

enum class StatusAccess {
    LOADING,
    NEEDS_FOLDER,
    READY,
}

data class GrabbitUiState(
    val selectedTab: MainTab = MainTab.HOME,
    /** The place whose files are open on the first tab. Null shows the tab itself. */
    val openSource: String? = null,
    val freeStorageLabel: String = "",
    val urlInput: String = "",
    val vaultSearchQuery: String = "",
    val vaultFilter: VaultFilter = VaultFilter.ALL,
    val optionsSheetItemId: String? = null,
    val playerItemId: String? = null,
    val playerQueue: List<String> = emptyList(),
    val renameDialogItemId: String? = null,
    val detailsDialogItemId: String? = null,
    /** What the sheet for new links shows. Null while it is closed. */
    val picks: LinkPicks? = null,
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
            .take(4)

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

    /** [saveStateOf] for a whole list, without going through the library again for each. */
    fun saveStatesOf(list: List<WhatsAppStatus>): Map<String, SaveState> {
        val saved = appState.savedItems.mapTo(HashSet()) { it.sourceUrl }
        return list.associate { status ->
            status.source to when (status.source) {
                in saved -> SaveState.SAVED
                in savingStatuses -> SaveState.SAVING
                else -> SaveState.NOT_SAVED
            }
        }
    }

    /** What the player scrolls through: the list the user is looking at, or everything, newest first. */
    fun queueFor(itemId: String): List<String> {
        if (selectedTab == MainTab.STATUS) return filteredStatuses.map { it.source }
        val visible = when {
            selectedTab == MainTab.DOWNLOADS -> filteredVaultItems
            openSource != null -> appState.savedItems.filter { it.source == openSource }.sortedByDescending { it.savedTimestampMs }
            else -> emptyList()
        }
        return visible.ifEmpty { appState.savedItems.sortedByDescending { it.savedTimestampMs } }
            .map { it.id }
            .let { ids -> if (itemId in ids) ids else listOf(itemId) + ids }
    }

    val playerItems: List<SavedMediaItem>
        get() {
            val saved = appState.savedItems.associateBy { it.id }
            val watched = statuses.associateBy { it.source }
            return playerQueue.mapNotNull { id -> saved[id] ?: watched[id]?.asPreview() }
        }

    fun findSavedItem(id: String?): SavedMediaItem? =
        id?.let { target -> appState.savedItems.firstOrNull { it.id == target } }
}

class GrabbitViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = (application as GrabbitApplication).repository
    private var lastHandledLinks: List<String> = emptyList()
    private var preInspectJob: Job? = null
    private val lookups = mutableMapOf<String, Job>()
    private val lookupTurns = Semaphore(LOOKUPS_AT_ONCE)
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
        _uiState.update { it.copy(selectedTab = tab, openSource = null) }
        refreshStatuses()
    }

    fun openSource(name: String) {
        _uiState.update { it.copy(openSource = name) }
    }

    fun closeSource() {
        _uiState.update { it.copy(openSource = null) }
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

    private fun findLinks(text: String?): List<String> =
        text?.let(Core::findLinks).orEmpty().lines().filter { it.isNotEmpty() }

    fun refreshStorageLabel() {
        _uiState.update { it.copy(freeStorageLabel = StorageHelper.getAvailableStorageLabel()) }
    }

    fun onUrlInputChange(value: String) {
        _uiState.update {
            it.copy(
                urlInput = value,
            )
        }
        schedulePreInspect(findLinks(value), debounceMs = 400L)
    }

    fun clearUrlInput() {
        _uiState.update { it.copy(urlInput = "") }
    }

    fun pasteFromClipboard(clipboardText: String?) {
        val links = findLinks(clipboardText)
        if (links.isNotEmpty()) {
            openLinks(links)
        } else {
            _uiState.update { it.copy(toastMessage = "No link copied yet") }
        }
    }

    fun maybeAutoPasteFromClipboard(clipboardText: String?) {
        if (!_uiState.value.appState.settings.autoPasteLinks) return
        if (_uiState.value.urlInput.isNotBlank()) return
        val links = findLinks(clipboardText).map(Core::normalizeLink)
        if (links.isEmpty() || links == lastHandledLinks) return
        lastHandledLinks = links
        _uiState.update { it.copy(urlInput = links.joinToString(" ")) }
        schedulePreInspect(links, debounceMs = 900L)
    }

    /** Links shared from another app go straight to the picker. */
    fun handleSharedText(sharedText: String?) {
        val links = findLinks(sharedText).ifEmpty { listOfNotNull(sharedText?.trim()?.takeIf { Core.isLink(it) }) }
        if (links.isEmpty()) {
            _uiState.update { it.copy(toastMessage = "No link found") }
            return
        }
        _uiState.update { it.copy(selectedTab = MainTab.HOME, openSource = null, playerItemId = null, optionsSheetItemId = null) }
        openLinks(links)
    }

    fun onSaveNowClicked(clipboardText: String?) {
        val typed = _uiState.value.urlInput
        val links = findLinks(typed.ifBlank { clipboardText })
        when {
            links.isNotEmpty() -> openLinks(links)
            typed.isBlank() -> _uiState.update { it.copy(toastMessage = "Paste a link first") }
            // Typed without https://
            Core.isLink(typed) -> openLinks(listOf(typed))
            else -> _uiState.update { it.copy(toastMessage = "That link is not valid") }
        }
    }

    /** Opens the picker in its loading state. Choices appear only once the real ones are known. */
    private fun openLinks(rawLinks: List<String>) {
        val links = rawLinks.map(Core::normalizeLink).distinct()
        lastHandledLinks = links
        preInspectJob?.cancel()
        stopLookups(except = links)
        _uiState.update {
            it.copy(
                urlInput = links.joinToString(" "),
                picks = LinkPicks(links.map(repository::preview)),
                selectedQualityOptionId = null,
            )
        }
        links.forEach(::lookUp)
    }

    private fun lookUp(url: String) {
        lookups[url]?.cancel()
        lookups[url] = viewModelScope.launch {
            val result = lookupTurns.withPermit { repository.analyzeLink(url) }
            _uiState.update { state ->
                val picks = state.picks?.withResult(result) ?: return@update state
                val single = picks.single ?: return@update state.copy(picks = picks)
                val category = single.defaultCategory ?: MediaCategory.VIDEO
                state.copy(
                    picks = picks,
                    qualitySheetCategory = category,
                    selectedQualityOptionId = single.defaultOptionFor(category),
                )
            }
        }
    }

    /** A link in [except] may already have a head start, which is worth keeping. */
    private fun stopLookups(except: List<String> = emptyList()) {
        lookups.values.forEach { it.cancel() }
        lookups.clear()
        repository.keepLookups(except)
    }

    fun retryLookup(url: String) {
        updatePicks { it.withResult(repository.preview(url)) }
        lookUp(url)
    }

    fun updatePicks(change: (LinkPicks) -> LinkPicks) {
        _uiState.update { it.copy(picks = it.picks?.let(change)) }
    }

    fun selectQualitySheetCategory(category: MediaCategory) {
        _uiState.update { state ->
            val model = state.picks?.single ?: return@update state
            state.copy(
                qualitySheetCategory = category,
                selectedQualityOptionId = model.defaultOptionFor(category),
            )
        }
    }

    fun selectQualityOption(optionId: String) {
        _uiState.update { it.copy(selectedQualityOptionId = optionId) }
    }

    fun dismissPicks() {
        stopLookups()
        _uiState.update { it.copy(picks = null, selectedQualityOptionId = null) }
    }

    fun confirmDownload() {
        val current = _uiState.value
        val picks = current.picks ?: return
        val single = picks.single
        val choices = if (single != null) {
            val category = current.qualitySheetCategory
            val option = single.optionsFor(category).firstOrNull { it.id == current.selectedQualityOptionId } ?: return
            listOf(DownloadChoice(single, category, option.id))
        } else {
            picks.choices
        }
        if (choices.isEmpty()) return
        // Links that are still being looked up stay open, so none of them is lost
        val open = picks.links.filter { it.isInspecting }
        if (open.isEmpty()) stopLookups()
        _uiState.update {
            it.copy(
                urlInput = open.joinToString(" ") { link -> link.url },
                picks = if (open.isEmpty()) null else LinkPicks(open, asAudio = picks.asAudio),
                selectedQualityOptionId = null,
            )
        }
        viewModelScope.launch {
            if (!repository.startDownloads(choices)) showWaitingForWifi()
        }
    }

    private fun showWaitingForWifi() {
        _uiState.update {
            it.copy(toastMessage = "Waiting for Wi-Fi — turn off in Settings to use mobile data")
        }
    }

    /** Gets a head start on a link that will most likely be opened next. */
    private fun schedulePreInspect(links: List<String>, debounceMs: Long) {
        preInspectJob?.cancel()
        if (_uiState.value.picks == null) repository.keepLookups(links)
        val url = links.singleOrNull() ?: return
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

    /** [among] is the list the file was opened from, when that is not everything on the tab. */
    fun openPlayer(itemId: String, among: List<SavedMediaItem>? = null) {
        _uiState.update {
            it.copy(
                optionsSheetItemId = null,
                playerItemId = itemId,
                playerQueue = among?.map(SavedMediaItem::id) ?: it.queueFor(itemId),
            )
        }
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
