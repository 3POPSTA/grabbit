package com.grabbit.downloader.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.grabbit.downloader.data.MediaCategory
import com.grabbit.downloader.data.MediaThumbnailHelper
import com.grabbit.downloader.data.SaveState
import com.grabbit.downloader.data.StatusFolders
import com.grabbit.downloader.data.VaultFilter
import com.grabbit.downloader.data.WhatsAppStatus
import com.grabbit.downloader.ui.GrabbitUiState
import com.grabbit.downloader.ui.StatusAccess
import com.grabbit.downloader.ui.components.Artwork
import com.grabbit.downloader.ui.components.Choice
import com.grabbit.downloader.ui.components.ChoiceRow
import com.grabbit.downloader.ui.components.CtaButton
import com.grabbit.downloader.ui.components.EmptyState
import com.grabbit.downloader.ui.components.PictureScrim
import com.grabbit.downloader.ui.components.ScreenTitle
import com.grabbit.downloader.ui.components.icon
import com.grabbit.downloader.ui.components.label
import com.grabbit.downloader.ui.theme.MorphBlob
import com.grabbit.downloader.ui.theme.Sym
import com.grabbit.downloader.ui.theme.reveal
import com.grabbit.downloader.ui.theme.springClick

private val StatusFilters = listOf(VaultFilter.ALL, VaultFilter.VIDEOS, VaultFilter.IMAGES)

private fun LazyGridScope.wide(key: String, content: @Composable () -> Unit) =
    item(key = key, span = { GridItemSpan(maxLineSpan) }) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { content() }
    }

/** WhatsApp statuses the user has watched. A tap plays one from WhatsApp's folder; only the download badge makes a copy. */
@Composable
fun StatusScreen(
    uiState: GrabbitUiState,
    contentPadding: PaddingValues,
    onFolderChosen: (Uri?) -> Unit,
    onPickerMissing: () -> Unit,
    onFilterSelected: (VaultFilter) -> Unit,
    onOpen: (WhatsAppStatus) -> Unit,
    onSave: (WhatsAppStatus) -> Unit,
) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree(), onFolderChosen)
    val choose: (String) -> Unit = { app ->
        runCatching { picker.launch(StatusFolders.startFor(app)) }.onFailure { onPickerMissing() }
    }
    val addBusiness: @Composable (String) -> Unit = { label ->
        if (uiState.canAddBusiness) CtaButton(label, { choose(StatusFolders.WHATSAPP_BUSINESS) }, icon = Sym.Folder, tonal = true)
    }
    val statuses = remember(uiState.statuses, uiState.statusFilter) { uiState.filteredStatuses }
    val saveStates = remember(statuses, uiState.appState.savedItems, uiState.savingStatuses) { uiState.saveStatesOf(statuses) }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        wide("title") { ScreenTitle("Status") }
        when (uiState.statusAccess) {
            StatusAccess.LOADING -> wide("loading") {
                LoadingIndicator(
                    Modifier
                        .padding(top = 64.dp)
                        .size(64.dp)
                        .semantics { contentDescription = "Loading statuses" },
                )
            }

            StatusAccess.NEEDS_FOLDER -> wide("folder") {
                EmptyState(
                    icon = Sym.Status,
                    title = "Save WhatsApp statuses",
                    text = "Choose the WhatsApp folder, then tap “Use this folder”.",
                ) {
                    CtaButton("Choose WhatsApp folder", { choose(StatusFolders.WHATSAPP) }, icon = Sym.Folder)
                    addBusiness("Choose WhatsApp Business folder")
                }
            }

            StatusAccess.READY -> {
                if (uiState.statuses.isNotEmpty()) {
                    wide("filters") {
                        ChoiceRow(
                            StatusFilters.map { Choice(it.label, it == uiState.statusFilter) { onFilterSelected(it) } },
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                }
                if (statuses.isEmpty()) {
                    wide("empty") {
                        EmptyState(
                            icon = Sym.Status,
                            title = when (uiState.statusFilter) {
                                VaultFilter.VIDEOS -> "No videos"
                                VaultFilter.IMAGES -> "No images"
                                else -> "No statuses yet"
                            },
                            text = "Watch a status in WhatsApp and it shows up here.",
                        ) { addBusiness("Add WhatsApp Business") }
                    }
                }
                itemsIndexed(statuses, key = { _, status -> status.source }, contentType = { _, _ -> "status" }) { index, status ->
                    StatusTile(
                        status = status,
                        saveState = saveStates.getValue(status.source),
                        onOpen = { onOpen(status) },
                        onSave = { onSave(status) },
                        modifier = Modifier
                            .animateItem()
                            .reveal(index),
                    )
                }
                if (statuses.isNotEmpty() && uiState.canAddBusiness) {
                    wide("business") { Box(Modifier.padding(top = 16.dp)) { addBusiness("Add WhatsApp Business") } }
                }
            }
        }
    }
}

@Composable
private fun StatusTile(
    status: WhatsAppStatus,
    saveState: SaveState,
    onOpen: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val picture by produceState(MediaThumbnailHelper.getMemoryCached(status.source)?.asImageBitmap(), status.source) {
        if (value == null) {
            value = MediaThumbnailHelper.loadStatusBitmap(context, status.source, status.uri)?.asImageBitmap()
        }
    }
    val isImage = status.category == MediaCategory.IMAGE
    val name = status.category.label.lowercase()
    Box(
        modifier = modifier
            .aspectRatio(3f / 4f)
            .springClick(RoundedCornerShape(20.dp), onClickLabel = if (isImage) "View" else "Play", onClick = onOpen),
    ) {
        Artwork(picture, status.category, Modifier.fillMaxSize(), iconSize = 40.dp)
        Icon(
            imageVector = if (status.category == MediaCategory.VIDEO) Sym.Play else status.category.icon,
            contentDescription = if (saveState == SaveState.SAVED) "Saved $name status" else "$name status",
            tint = Color.White,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(12.dp)
                .clip(CircleShape)
                .background(PictureScrim)
                .padding(6.dp)
                .size(20.dp),
        )
        SaveBadge(
            state = saveState,
            label = "Download $name status",
            onSave = onSave,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(4.dp),
        )
    }
}

/** Changes shape with its state. Once saved, a tap on it does the same as one on what is behind it. */
@Composable
fun SaveBadge(state: SaveState, label: String, onSave: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val click = if (state == SaveState.NOT_SAVED) {
        Modifier.clickable(onClickLabel = "Download", role = Role.Button, onClick = onSave)
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .size(56.dp)
            .clip(CircleShape)
            .then(click),
        contentAlignment = Alignment.Center,
    ) {
        MorphBlob(
            polygon = when (state) {
                SaveState.NOT_SAVED -> MaterialShapes.Cookie6Sided
                SaveState.SAVING -> MaterialShapes.Circle
                SaveState.SAVED -> MaterialShapes.Clover4Leaf
            },
            color = if (state == SaveState.NOT_SAVED) scheme.primary else scheme.secondaryContainer,
        ) {
            when (state) {
                SaveState.NOT_SAVED -> Icon(Sym.Download, label, tint = scheme.onPrimary, modifier = Modifier.size(24.dp))
                SaveState.SAVING -> CircularWavyProgressIndicator(
                    modifier = Modifier
                        .size(32.dp)
                        .semantics { contentDescription = "Saving" },
                )
                SaveState.SAVED -> Icon(Sym.Check, "Saved", tint = scheme.onSecondaryContainer, modifier = Modifier.size(24.dp))
            }
        }
    }
}
