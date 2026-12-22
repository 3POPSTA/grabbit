package com.grabbit.downloader

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.grabbit.downloader.data.MainTab
import com.grabbit.downloader.data.MediaCategory
import com.grabbit.downloader.data.MediaShareHelper
import com.grabbit.downloader.data.SavedMediaItem
import com.grabbit.downloader.ui.GrabbitViewModel
import com.grabbit.downloader.ui.components.ClearHistoryDialog
import com.grabbit.downloader.ui.components.GrabbitBottomNav
import com.grabbit.downloader.ui.components.GrabbitNavRail
import com.grabbit.downloader.ui.components.GrabbitTopBar
import com.grabbit.downloader.ui.components.MediaDetailsDialog
import com.grabbit.downloader.ui.components.MediaOptionsBottomSheet
import com.grabbit.downloader.ui.components.QualityPickerBottomSheet
import com.grabbit.downloader.ui.components.RenameMediaDialog
import com.grabbit.downloader.ui.player.ImageViewerModal
import com.grabbit.downloader.ui.player.MediaPlayerModal
import com.grabbit.downloader.ui.screens.DownloadsScreen
import com.grabbit.downloader.ui.screens.SettingsScreen
import com.grabbit.downloader.ui.screens.VaultScreen
import com.grabbit.downloader.ui.theme.GrabbitTheme
import com.grabbit.downloader.ui.theme.GrabbitThemeTokens

class MainActivity : ComponentActivity() {

    private val viewModel: GrabbitViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        // A rotation redelivers the same intent; only a fresh launch carries a new link
        if (savedInstanceState == null) handleIncomingIntent(intent)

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
private fun GrabbitApp(
    viewModel: GrabbitViewModel,
    onShareItem: (SavedMediaItem) -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = GrabbitThemeTokens.colors
    val snackbarHostState = remember { SnackbarHostState() }
    val totalQueueCount = uiState.appState.activeTransfers.size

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
                    onSelectTab = viewModel::selectTab,
                    activeCount = totalQueueCount,
                )
            }

            Scaffold(
                modifier = Modifier.weight(1f),
                containerColor = colors.surface,
                topBar = {
                    GrabbitTopBar(
                        title = if (uiState.selectedTab == MainTab.HOME) "Grabbit" else uiState.selectedTab.label,
                        showLogo = !useNavRail && uiState.selectedTab == MainTab.HOME,
                        freeStorageText = uiState.freeStorageLabel,
                        contentMaxWidth = if (uiState.selectedTab == MainTab.DOWNLOADS) 880.dp else 720.dp,
                        horizontalPadding = if (useNavRail) 28.dp else 16.dp,
                    )
                },
                bottomBar = {
                    if (!useNavRail) {
                        GrabbitBottomNav(
                            selectedTab = uiState.selectedTab,
                            onSelectTab = viewModel::selectTab,
                            activeCount = totalQueueCount,
                        )
                    }
                },
                snackbarHost = {
                    SnackbarHost(hostState = snackbarHostState) { data ->
                        Snackbar(
                            snackbarData = data,
                            shape = CircleShape,
                            containerColor = colors.inverseSurface,
                            contentColor = colors.inverseOnSurface,
                            modifier = Modifier.padding(horizontal = 20.dp),
                        )
                    }
                },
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

                        MainTab.DOWNLOADS -> VaultScreen(
                            uiState = uiState,
                            contentPadding = zeroPadding,
                            onSearchChange = viewModel::onVaultSearchChange,
                            onFilterSelected = viewModel::onVaultFilterSelected,
                            onOpenPlayer = { item -> viewModel.openPlayer(item.id) },
                            onOpenOptions = { item -> viewModel.openOptionsSheet(item.id) },
                            onGoToHome = { viewModel.selectTab(MainTab.HOME) },
                        )

                        MainTab.SETTINGS -> SettingsScreen(
                            settings = uiState.appState.settings,
                            historyClearedFeedback = uiState.historyClearedFeedback,
                            contentPadding = zeroPadding,
                            onUpdateSettings = viewModel::updateSettings,
                            onClearHistoryClicked = viewModel::showClearHistoryDialog,
                        )
                    }
                }
            }
        }

        // Full-screen viewer for whatever the user opened
        uiState.findSavedItem(uiState.playerItemId)?.let { item ->
            if (item.category == MediaCategory.IMAGE) {
                ImageViewerModal(
                    item = item,
                    onDismiss = viewModel::closePlayer,
                    onToggleFavorite = { viewModel.toggleFavorite(item.id) },
                    onShare = { onShareItem(item) },
                    onDelete = { viewModel.deleteSavedItem(item.id) },
                )
            } else {
                MediaPlayerModal(
                    item = item,
                    keepMusicPlaying = uiState.appState.settings.keepMusicPlaying,
                    onDismiss = viewModel::closePlayer,
                    onToggleFavorite = { viewModel.toggleFavorite(item.id) },
                    onShare = { onShareItem(item) },
                    onRename = { viewModel.openRenameDialog(item.id) },
                    onDelete = { viewModel.deleteSavedItem(item.id) },
                )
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

    // Clear History Confirmation Dialog
    if (uiState.showClearHistoryDialog) {
        ClearHistoryDialog(
            onDismiss = viewModel::dismissClearHistoryDialog,
            onConfirm = viewModel::confirmClearHistory,
        )
    }

    // Quality Picker Bottom Sheet (triggered on Save Now)
    uiState.qualitySheetModel?.let { analysisModel ->
        QualityPickerBottomSheet(
            model = analysisModel,
            selectedCategory = uiState.qualitySheetCategory,
            selectedOptionId = uiState.selectedQualityOptionId,
            onCategorySelected = viewModel::selectQualitySheetCategory,
            onOptionSelected = viewModel::selectQualityOption,
            onConfirmDownload = viewModel::confirmQualityDownload,
            onRetry = viewModel::retryQualityLookup,
            onDismiss = viewModel::dismissQualitySheet,
        )
    }
}
