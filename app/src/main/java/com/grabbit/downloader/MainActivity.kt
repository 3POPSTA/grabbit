package com.grabbit.downloader

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.grabbit.downloader.data.MainTab
import com.grabbit.downloader.data.MediaShareHelper
import com.grabbit.downloader.data.SavedMediaItem
import com.grabbit.downloader.data.SourceLibrary
import com.grabbit.downloader.data.ThemeMode
import com.grabbit.downloader.data.bySource
import com.grabbit.downloader.ui.GrabbitViewModel
import com.grabbit.downloader.ui.components.DetailsSheet
import com.grabbit.downloader.ui.components.DockSpace
import com.grabbit.downloader.ui.components.FloatingNav
import com.grabbit.downloader.ui.components.GrabbitNavRail
import com.grabbit.downloader.ui.components.LinkPickerSheet
import com.grabbit.downloader.ui.components.MediaOptionsSheet
import com.grabbit.downloader.ui.components.MessageHost
import com.grabbit.downloader.ui.components.RenameSheet
import com.grabbit.downloader.ui.components.UpdateSheet
import com.grabbit.downloader.ui.player.ReelsPlayer
import com.grabbit.downloader.ui.screens.AboutScreen
import com.grabbit.downloader.ui.screens.GrabScreen
import com.grabbit.downloader.ui.screens.SettingsScreen
import com.grabbit.downloader.ui.screens.SourceScreen
import com.grabbit.downloader.ui.screens.StatusScreen
import com.grabbit.downloader.ui.screens.VaultScreen
import com.grabbit.downloader.ui.theme.GrabbitTheme
import com.grabbit.downloader.ui.theme.ThemeRevealHost
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val viewModel: GrabbitViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        // A rotation redelivers the same intent; only a fresh launch carries a new link
        // Reopening from the recent apps screen replays the old share, so that is skipped too
        val fromRecents = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !fromRecents) handleIncomingIntent(intent)

        setContent {
            // Only the settings: the rest changes many times a second while something downloads
            val settings by remember { viewModel.uiState.map { it.appState.settings }.distinctUntilChanged() }
                .collectAsStateWithLifecycle(viewModel.uiState.value.appState.settings)
            ThemeRevealHost(settings.themeMode) {
                GrabbitTheme(settings.themeMode, settings.dynamicColor) {
                    GrabbitApp(
                        viewModel = viewModel,
                        onShareItem = { item -> MediaShareHelper.shareItem(this, item) },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshStorageLabel()
        viewModel.refreshStatuses()
        (application as GrabbitApplication).updater.checkIfDue()
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type?.startsWith("text/") == true) {
            val sharedText = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
                ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
            viewModel.handleSharedText(sharedText)
        }
    }
}

/** What fills the screen: a tab, or a page opened from one. */
private enum class Page { GRAB, SOURCE, STATUS, DOWNLOADS, SETTINGS, ABOUT }

private val MainTab.page: Page
    get() = when (this) {
        MainTab.HOME -> Page.GRAB
        MainTab.STATUS -> Page.STATUS
        MainTab.DOWNLOADS -> Page.DOWNLOADS
        MainTab.SETTINGS -> Page.SETTINGS
    }

/** [source] says whose files [Page.SOURCE] shows. It stays known while that page is on its way out. */
private data class Place(val page: Page, val source: String = "")

/** Tells whether the dock should be there: gone while scrolling down, back on the way up. */
private class DockScroll(private val onChange: (Boolean) -> Unit) : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (consumed.y < -4f) onChange(false) else if (consumed.y > 4f || available.y > 0f) onChange(true)
        return Offset.Zero
    }
}

@Composable
private fun GrabbitApp(
    viewModel: GrabbitViewModel,
    onShareItem: (SavedMediaItem) -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings = uiState.appState.settings
    val snackbarHostState = remember { SnackbarHostState() }
    val downloading = uiState.appState.activeTransfers.size
    val context = LocalContext.current
    val updater = remember { (context.applicationContext as GrabbitApplication).updater }
    val updateState by updater.state.collectAsStateWithLifecycle()
    var updateOpen by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var aboutOpen by rememberSaveable { mutableStateOf(false) }
    val page = if (aboutOpen && uiState.selectedTab == MainTab.SETTINGS) Page.ABOUT else uiState.selectedTab.page
    val libraries = remember(uiState.appState.savedItems) { uiState.appState.savedItems.bySource() }
    // Closes by itself when the last file in it is deleted
    val source = uiState.openSource?.takeIf { name -> page == Page.GRAB && libraries.any { it.name == name } }
    val place = if (source != null) Place(Page.SOURCE, source) else Place(page)
    BackHandler(enabled = page == Page.ABOUT) { aboutOpen = false }
    BackHandler(enabled = source != null, onBack = viewModel::closeSource)
    val playerWanted = uiState.playerItemId != null
    // The queue outlives the player, and this runs again with every step of a download
    val playerItems = remember(playerWanted, uiState.playerQueue, uiState.appState.savedItems, uiState.statuses) {
        if (playerWanted) uiState.playerItems else emptyList()
    }
    val playerOpen = playerItems.isNotEmpty()

    var dockVisible by remember { mutableStateOf(true) }
    LaunchedEffect(place) { dockVisible = true }
    val dockScroll = remember {
        val accessibility = context.getSystemService(AccessibilityManager::class.java)
        // A screen reader could not find a dock that has left the screen
        DockScroll { visible -> dockVisible = visible || accessibility.isTouchExplorationEnabled }
    }
    val selectTab: (MainTab) -> Unit = { tab ->
        aboutOpen = false
        viewModel.selectTab(tab)
    }

    LaunchedEffect(uiState.toastMessage) {
        val message = uiState.toastMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearToastMessage()
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        val useNavRail = maxWidth >= 600.dp

        Row(modifier = Modifier.fillMaxSize()) {
            if (useNavRail) GrabbitNavRail(uiState.selectedTab, selectTab, downloading, updateState.available != null)

            val sides = WindowInsetsSides.Top + if (useNavRail) WindowInsetsSides.End else WindowInsetsSides.Horizontal
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(sides))
                    .imePadding()
                    .nestedScroll(dockScroll),
            ) {
                val width = maxWidth
                val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() +
                    if (useNavRail) 24.dp else DockSpace
                // Text stays readable on a wide screen; lists of pictures may use more of it
                fun padding(widest: Int): PaddingValues {
                    val side = maxOf(if (useNavRail) 24.dp else 16.dp, (width - widest.dp) / 2)
                    return PaddingValues(start = side, end = side, bottom = bottom)
                }

                val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
                val leave = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
                val slide = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
                val pages = rememberSaveableStateHolder()
                SharedTransitionLayout {
                    AnimatedContent(
                        targetState = place,
                        transitionSpec = {
                            when {
                                targetState.page == Page.ABOUT && initialState.page == Page.SETTINGS ||
                                    targetState.page == Page.SOURCE && initialState.page == Page.GRAB ->
                                    (fadeIn(fade) + slideInHorizontally(slide) { it / 6 }) togetherWith fadeOut(leave)
                                initialState.page == Page.ABOUT && targetState.page == Page.SETTINGS ||
                                    initialState.page == Page.SOURCE && targetState.page == Page.GRAB ->
                                    fadeIn(fade) togetherWith (fadeOut(leave) + slideOutHorizontally(slide) { it / 6 })
                                else -> fadeIn(fade) togetherWith fadeOut(leave)
                            }
                        },
                        label = "page",
                    ) { shown ->
                        val logo = Modifier.sharedElement(rememberSharedContentState("logo"), this@AnimatedContent)
                        // Every tab comes back where it was left
                        pages.SaveableStateProvider("${shown.page} ${shown.source}") {
                            when (shown.page) {
                                Page.GRAB -> GrabScreen(
                                    uiState = uiState,
                                    libraries = libraries,
                                    contentPadding = padding(840),
                                    boxesPerRow = (minOf(width, 840.dp) / 200.dp).toInt().coerceIn(2, 4),
                                    onUrlChange = viewModel::onUrlInputChange,
                                    onClearUrl = viewModel::clearUrlInput,
                                    onPaste = viewModel::pasteFromClipboard,
                                    onAutoPasteCheck = viewModel::maybeAutoPasteFromClipboard,
                                    onGrab = viewModel::onSaveNowClicked,
                                    onTogglePauseResume = viewModel::toggleTransferPauseResume,
                                    onCancelTransfer = viewModel::cancelTransfer,
                                    onOpenPlayer = { item, among -> viewModel.openPlayer(item.id, among) },
                                    onOpenOptions = { item -> viewModel.openOptionsSheet(item.id) },
                                    onOpenSource = viewModel::openSource,
                                    onViewAll = { viewModel.selectTab(MainTab.DOWNLOADS) },
                                )

                                Page.SOURCE -> SourceScreen(
                                    library = libraries.firstOrNull { it.name == shown.source } ?: SourceLibrary(shown.source, emptyList()),
                                    contentPadding = padding(1200),
                                    onBack = viewModel::closeSource,
                                    onOpenPlayer = { item, among -> viewModel.openPlayer(item.id, among) },
                                    onOpenOptions = { item -> viewModel.openOptionsSheet(item.id) },
                                )

                                Page.STATUS -> StatusScreen(
                                    uiState = uiState,
                                    contentPadding = padding(1200),
                                    onFolderChosen = viewModel::onStatusFolderChosen,
                                    onPickerMissing = { viewModel.showMessage("This phone has no folder picker") },
                                    onFilterSelected = viewModel::onStatusFilterSelected,
                                    onOpen = { status -> viewModel.openPlayer(status.source) },
                                    onSave = { status -> viewModel.saveStatus(status.source) },
                                )

                                Page.DOWNLOADS -> VaultScreen(
                                    uiState = uiState,
                                    contentPadding = padding(1200),
                                    columns = if (width >= 720.dp) 2 else 1,
                                    onSearchChange = viewModel::onVaultSearchChange,
                                    onFilterSelected = viewModel::onVaultFilterSelected,
                                    onOpenPlayer = { item -> viewModel.openPlayer(item.id) },
                                    onOpenOptions = { item -> viewModel.openOptionsSheet(item.id) },
                                    onGoToGrab = { viewModel.selectTab(MainTab.HOME) },
                                )

                                Page.SETTINGS -> SettingsScreen(
                                    settings = settings,
                                    contentPadding = padding(840),
                                    onUpdateSettings = viewModel::updateSettings,
                                    onOpenAbout = { aboutOpen = true },
                                    update = updateState.available,
                                    onOpenUpdate = { updateOpen = true },
                                    logo = logo,
                                )

                                Page.ABOUT -> AboutScreen(
                                    contentPadding = padding(840),
                                    onBack = { aboutOpen = false },
                                    onOpenLink = { url ->
                                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                                            .onFailure { viewModel.showMessage("This phone has no browser") }
                                    },
                                    onCheckForUpdate = {
                                        scope.launch {
                                            val asked = updater.checkNow()
                                            when {
                                                updater.state.value.available != null -> updateOpen = true
                                                asked -> viewModel.showMessage("You have the newest version")
                                                else -> viewModel.showMessage("Could not check. Try again later")
                                            }
                                        }
                                    },
                                    logo = logo,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (!useNavRail) {
            FloatingNav(
                selectedTab = uiState.selectedTab,
                onSelectTab = selectTab,
                downloading = downloading,
                updateAvailable = updateState.available != null,
                visible = dockVisible,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .onFocusChanged { if (it.hasFocus) dockVisible = true },
            )
        }
        if (!playerOpen) {
            MessageHost(
                state = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .imePadding()
                    .navigationBarsPadding()
                    .padding(bottom = if (useNavRail) 24.dp else DockSpace),
            )
        }

        // Full-screen feed for whatever the user opened. It is dark in every theme
        uiState.playerItemId?.takeIf { playerOpen }?.let { startId ->
            GrabbitTheme(ThemeMode.DARK, settings.dynamicColor, ownsWindow = false) {
                ReelsPlayer(
                    items = playerItems,
                    startItemId = startId,
                    keepMusicPlaying = settings.keepMusicPlaying,
                    autoScroll = settings.autoScroll,
                    detailsOpen = uiState.detailsDialogItemId != null,
                    saveStateOf = { item -> uiState.saveStateOf(item.sourceUrl) },
                    onSave = { item -> viewModel.saveStatus(item.sourceUrl) },
                    onAutoScrollChange = { on -> viewModel.updateSettings { it.copy(autoScroll = on) } },
                    onDismiss = viewModel::closePlayer,
                    onShare = onShareItem,
                    onDetails = { item -> viewModel.openDetailsDialog(item.id) },
                    onDelete = { item -> viewModel.deleteSavedItem(item.id) },
                )
                MessageHost(
                    state = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 48.dp),
                )
            }
        }
    }

    uiState.findSavedItem(uiState.optionsSheetItemId)?.let { item ->
        MediaOptionsSheet(
            item = item,
            onDismiss = viewModel::closeOptionsSheet,
            onPlay = { viewModel.openPlayer(item.id) },
            onShare = {
                viewModel.closeOptionsSheet()
                onShareItem(item)
            },
            onRename = { viewModel.openRenameDialog(item.id) },
            onDetails = { viewModel.openDetailsDialog(item.id) },
            onDelete = { viewModel.deleteSavedItem(item.id) },
        )
    }

    uiState.findSavedItem(uiState.renameDialogItemId)?.let { item ->
        RenameSheet(
            item = item,
            onDismiss = viewModel::closeRenameDialog,
            onConfirm = { newTitle -> viewModel.confirmRename(item.id, newTitle) },
        )
    }

    uiState.findSavedItem(uiState.detailsDialogItemId)?.let { item ->
        GrabbitTheme(if (playerOpen) ThemeMode.DARK else settings.themeMode, settings.dynamicColor, ownsWindow = false) {
            DetailsSheet(item, onDismiss = viewModel::closeDetailsDialog)
        }
    }

    // Choosing what to download from new links
    uiState.picks?.let { picks ->
        LinkPickerSheet(
            picks = picks,
            selectedCategory = uiState.qualitySheetCategory,
            selectedOptionId = uiState.selectedQualityOptionId,
            onCategorySelected = viewModel::selectQualitySheetCategory,
            onOptionSelected = viewModel::selectQualityOption,
            onConfirmDownload = viewModel::confirmDownload,
            onPicksChange = viewModel::updatePicks,
            onRetry = viewModel::retryLookup,
            onDismiss = viewModel::dismissPicks,
        )
    }

    // A new version announces itself once, when nothing else is open; after "Later" it waits in Settings
    val update = updateState.available
    val announce = update != null && !update.postponed && uiState.picks == null && !playerOpen
    if (update != null && (updateOpen || announce)) {
        UpdateSheet(
            update = update,
            state = updateState,
            mayInstall = updater::mayInstall,
            onInstall = updater::install,
            onStop = updater::cancelDownload,
            onLater = {
                updateOpen = false
                updater.postpone()
            },
        )
    }
}
