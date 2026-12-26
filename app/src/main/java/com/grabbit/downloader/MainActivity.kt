package com.grabbit.downloader

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.grabbit.downloader.data.MainTab
import com.grabbit.downloader.data.MediaShareHelper
import com.grabbit.downloader.data.SavedMediaItem
import com.grabbit.downloader.ui.GrabbitViewModel
import com.grabbit.downloader.ui.components.GrabbitBottomNav
import com.grabbit.downloader.ui.components.GrabbitNavRail
import com.grabbit.downloader.ui.components.GrabbitTopBar
import com.grabbit.downloader.ui.components.MediaDetailsDialog
import com.grabbit.downloader.ui.components.MediaOptionsBottomSheet
import com.grabbit.downloader.ui.components.LinkPickerSheet
import com.grabbit.downloader.ui.components.RenameMediaDialog
import com.grabbit.downloader.ui.components.UpdateSheet
import com.grabbit.downloader.ui.player.ReelsPlayer
import com.grabbit.downloader.ui.screens.AboutScreen
import com.grabbit.downloader.ui.screens.DownloadsScreen
import com.grabbit.downloader.ui.screens.SettingsScreen
import com.grabbit.downloader.ui.screens.StatusScreen
import com.grabbit.downloader.ui.screens.VaultScreen
import com.grabbit.downloader.ui.theme.GrabbitTheme
import com.grabbit.downloader.ui.theme.GrabbitThemeTokens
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
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            GrabbitTheme(
                darkTheme = uiState.appState.settings.darkMode,
                dynamicColor = uiState.appState.settings.dynamicColor,
            ) {
                GrabbitApp(
                    viewModel = viewModel,
                    onShareItem = { item -> MediaShareHelper.shareItem(this, item) },
                )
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

@Composable
private fun GrabbitSnackbar(hostState: SnackbarHostState) {
    val colors = GrabbitThemeTokens.colors
    SnackbarHost(hostState = hostState) { data ->
        Snackbar(
            snackbarData = data,
            shape = CircleShape,
            containerColor = colors.inverseSurface,
            contentColor = colors.inverseOnSurface,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
    }
}

@Composable
private fun GrabbitApp(
    viewModel: GrabbitViewModel,
    onShareItem: (SavedMediaItem) -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = GrabbitThemeTokens.colors
    val snackbarHostState = remember { SnackbarHostState() }
    val totalQueueCount = uiState.appState.activeTransfers.size
    val context = LocalContext.current
    val updater = remember { (context.applicationContext as GrabbitApplication).updater }
    val updateState by updater.state.collectAsStateWithLifecycle()
    var updateOpen by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var aboutOpen by rememberSaveable { mutableStateOf(false) }
    val showAbout = aboutOpen && uiState.selectedTab == MainTab.SETTINGS
    val selectTab: (MainTab) -> Unit = { tab ->
        aboutOpen = false
        viewModel.selectTab(tab)
    }
    BackHandler(enabled = showAbout) { aboutOpen = false }
    val playerItems = uiState.playerItems
    val playerOpen = uiState.playerItemId != null && playerItems.isNotEmpty()

    LaunchedEffect(uiState.toastMessage) {
        val message = uiState.toastMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearToastMessage()
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Row(modifier = Modifier.fillMaxSize()) {
            if (useNavRail) {
                GrabbitNavRail(
                    selectedTab = uiState.selectedTab,
                    onSelectTab = selectTab,
                    activeCount = totalQueueCount,
                    updateAvailable = updateState.available != null,
                )
            }

            Scaffold(
                modifier = Modifier.weight(1f),
                containerColor = colors.surface,
                topBar = {
                    GrabbitTopBar(
                        title = when {
                            showAbout -> "About"
                            uiState.selectedTab == MainTab.HOME -> "Grabbit"
                            else -> uiState.selectedTab.label
                        },
                        onBack = if (showAbout) ({ aboutOpen = false }) else null,
                        showLogo = !useNavRail && uiState.selectedTab == MainTab.HOME,
                        freeStorageText = uiState.freeStorageLabel,
                        contentMaxWidth = when (uiState.selectedTab) {
                            MainTab.STATUS, MainTab.DOWNLOADS -> 880.dp
                            else -> 720.dp
                        },
                        horizontalPadding = if (useNavRail) 28.dp else 16.dp,
                    )
                },
                bottomBar = {
                    if (!useNavRail) {
                        GrabbitBottomNav(
                            selectedTab = uiState.selectedTab,
                            onSelectTab = selectTab,
                            activeCount = totalQueueCount,
                            updateAvailable = updateState.available != null,
                        )
                    }
                },
                snackbarHost = { if (!playerOpen) GrabbitSnackbar(snackbarHostState) },
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding)
                        .imePadding(),
                ) {
                    val zeroPadding = androidx.compose.foundation.layout.PaddingValues()
                    when (uiState.selectedTab) {
                        MainTab.HOME -> DownloadsScreen(
                            uiState = uiState,
                            contentPadding = zeroPadding,
                            onUrlChange = viewModel::onUrlInputChange,
                            onClearUrl = viewModel::clearUrlInput,
                            onPasteClicked = viewModel::pasteFromClipboard,
                            onAutoPasteCheck = viewModel::maybeAutoPasteFromClipboard,
                            onSaveNowClicked = viewModel::onSaveNowClicked,
                            onTogglePauseResume = viewModel::toggleTransferPauseResume,
                            onCancelTransfer = viewModel::cancelTransfer,
                            onOpenPlayer = { item -> viewModel.openPlayer(item.id) },
                            onOpenOptions = { item -> viewModel.openOptionsSheet(item.id) },
                            onViewAllDownloads = { viewModel.selectTab(MainTab.DOWNLOADS) },
                        )

                        MainTab.STATUS -> StatusScreen(
                            uiState = uiState,
                            onFolderChosen = viewModel::onStatusFolderChosen,
                            onPickerMissing = { viewModel.showMessage("This phone has no folder picker") },
                            onFilterSelected = viewModel::onStatusFilterSelected,
                            onOpen = { status -> viewModel.openPlayer(status.source) },
                            onSave = { status -> viewModel.saveStatus(status.source) },
                        )

                        MainTab.DOWNLOADS -> VaultScreen(
                            uiState = uiState,
                            contentPadding = zeroPadding,
                            onSearchChange = viewModel::onVaultSearchChange,
                            onFilterSelected = viewModel::onVaultFilterSelected,
                            onOpenPlayer = { item -> viewModel.openPlayer(item.id) },
                            onOpenOptions = { item -> viewModel.openOptionsSheet(item.id) },
                            onGoToHome = { viewModel.selectTab(MainTab.HOME) },
                        )

                        MainTab.SETTINGS -> if (showAbout) {
                            AboutScreen(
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
                            )
                        } else {
                            SettingsScreen(
                                settings = uiState.appState.settings,
                                contentPadding = zeroPadding,
                                onUpdateSettings = viewModel::updateSettings,
                                onOpenAbout = { aboutOpen = true },
                                update = updateState.available,
                                onOpenUpdate = { updateOpen = true },
                            )
                        }
                    }
                }
            }
        }

        // Full-screen feed for whatever the user opened
        uiState.playerItemId?.takeIf { playerOpen }?.let { startId ->
            ReelsPlayer(
                items = playerItems,
                startItemId = startId,
                keepMusicPlaying = uiState.appState.settings.keepMusicPlaying,
                autoScroll = uiState.appState.settings.autoScroll,
                detailsOpen = uiState.detailsDialogItemId != null,
                saveStateOf = { item -> uiState.saveStateOf(item.sourceUrl) },
                onSave = { item -> viewModel.saveStatus(item.sourceUrl) },
                onAutoScrollChange = { on -> viewModel.updateSettings { it.copy(autoScroll = on) } },
                onDismiss = viewModel::closePlayer,
                onShare = onShareItem,
                onDetails = { item -> viewModel.openDetailsDialog(item.id) },
                onDelete = { item -> viewModel.deleteSavedItem(item.id) },
            )
            // The player covers the normal place for messages
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 44.dp),
            ) {
                GrabbitSnackbar(snackbarHostState)
            }
        }
    }

    // 3-Dots Media Options Bottom Sheet
    uiState.findSavedItem(uiState.optionsSheetItemId)?.let { item ->
        MediaOptionsBottomSheet(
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

    // Rename Dialog
    uiState.findSavedItem(uiState.renameDialogItemId)?.let { item ->
        RenameMediaDialog(
            item = item,
            onDismiss = viewModel::closeRenameDialog,
            onConfirm = { newTitle -> viewModel.confirmRename(item.id, newTitle) },
        )
    }

    // Details Dialog
    uiState.findSavedItem(uiState.detailsDialogItemId)?.let { item ->
        MediaDetailsDialog(
            item = item,
            onDismiss = viewModel::closeDetailsDialog,
        )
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
