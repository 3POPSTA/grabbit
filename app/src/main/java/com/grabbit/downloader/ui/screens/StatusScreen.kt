package com.grabbit.downloader.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DonutLarge
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.grabbit.downloader.data.MediaCategory
import com.grabbit.downloader.data.MediaThumbnailHelper
import com.grabbit.downloader.data.SaveState
import com.grabbit.downloader.data.StatusFolders
import com.grabbit.downloader.data.VaultFilter
import com.grabbit.downloader.data.WhatsAppStatus
import com.grabbit.downloader.ui.GrabbitUiState
import com.grabbit.downloader.ui.StatusAccess
import com.grabbit.downloader.ui.components.FilterBar
import com.grabbit.downloader.ui.components.container
import com.grabbit.downloader.ui.components.icon
import com.grabbit.downloader.ui.components.label
import com.grabbit.downloader.ui.components.tint
import com.grabbit.downloader.ui.theme.GrabbitThemeTokens

private val StatusFilters = listOf(VaultFilter.ALL, VaultFilter.VIDEOS, VaultFilter.IMAGES)

/** WhatsApp statuses the user has watched. A tap plays one from WhatsApp's folder; only the red button makes a copy. */
@Composable
fun StatusScreen(
    uiState: GrabbitUiState,
    onFolderChosen: (Uri?) -> Unit,
    onPickerMissing: () -> Unit,
    onFilterSelected: (VaultFilter) -> Unit,
    onOpen: (WhatsAppStatus) -> Unit,
    onSave: (WhatsAppStatus) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GrabbitThemeTokens.colors
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree(), onFolderChosen)
    val choose: (String) -> Unit = { app ->
        runCatching { picker.launch(StatusFolders.startFor(app)) }.onFailure { onPickerMissing() }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(colors.surface),
        contentAlignment = Alignment.TopCenter,
    ) {
        val isWide = maxWidth >= 600.dp
        val horizontalPad = if (isWide) 28.dp else 16.dp
        when (uiState.statusAccess) {
            StatusAccess.LOADING -> CircularProgressIndicator(
                color = colors.primary,
                modifier = Modifier.padding(top = 64.dp),
            )

            StatusAccess.NEEDS_FOLDER -> StatusMessage(
                title = "Save WhatsApp statuses",
                text = "Choose the WhatsApp folder, then tap \"Use this folder\".",
            ) {
                FolderButton("Choose WhatsApp folder") { choose(StatusFolders.WHATSAPP) }
                if (uiState.canAddBusiness) {
                    FolderButton("Choose WhatsApp Business folder", main = false) { choose(StatusFolders.WHATSAPP_BUSINESS) }
                }
            }

            StatusAccess.READY -> Column(
                modifier = Modifier
                    .widthIn(max = 880.dp)
                    .fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                FilterBar(
                    filters = StatusFilters,
                    selected = uiState.statusFilter,
                    onSelect = onFilterSelected,
                    modifier = Modifier.padding(start = horizontalPad, end = horizontalPad, top = 4.dp, bottom = 8.dp),
                )
                val statuses = uiState.filteredStatuses
                if (statuses.isEmpty()) {
                    StatusMessage(
                        title = when (uiState.statusFilter) {
                            VaultFilter.VIDEOS -> "No videos"
                            VaultFilter.IMAGES -> "No images"
                            else -> "No statuses yet"
                        },
                        text = "Watch a status in WhatsApp and it shows up here.",
                    ) {
                        if (uiState.canAddBusiness) {
                            FolderButton("Add WhatsApp Business", main = false) { choose(StatusFolders.WHATSAPP_BUSINESS) }
                        }
                    }
                } else {
                    // Another filter starts at its top again
                    key(uiState.statusFilter) {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(if (isWide) 4 else 2),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = horizontalPad, end = horizontalPad, top = 4.dp, bottom = 24.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(statuses, key = { it.source }) { status ->
                                StatusTile(
                                    status = status,
                                    saveState = uiState.saveStateOf(status.source),
                                    onOpen = { onOpen(status) },
                                    onSave = { onSave(status) },
                                )
                            }
                            if (uiState.canAddBusiness) {
                                item(key = "business", span = { GridItemSpan(maxLineSpan) }) {
                                    FolderButton("Add WhatsApp Business", main = false) { choose(StatusFolders.WHATSAPP_BUSINESS) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusTile(status: WhatsAppStatus, saveState: SaveState, onOpen: () -> Unit, onSave: () -> Unit) {
    val colors = GrabbitThemeTokens.colors
    val context = LocalContext.current
    val picture by produceState(MediaThumbnailHelper.getMemoryCached(status.source)?.asImageBitmap(), status.source) {
        if (value == null) {
            value = MediaThumbnailHelper.loadStatusBitmap(context, status.source, status.uri)?.asImageBitmap()
        }
    }
    val isImage = status.category == MediaCategory.IMAGE
    val name = status.category.label.lowercase()
    Box(
        modifier = Modifier
            .aspectRatio(3f / 4f)
            .clip(RoundedCornerShape(24.dp))
            .background(status.category.container)
            .clickable(onClickLabel = if (isImage) "View" else "Play", role = Role.Button, onClick = onOpen),
    ) {
        picture?.let {
            Image(bitmap = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Icon(
            imageVector = if (status.category == MediaCategory.VIDEO) Icons.Filled.PlayArrow else status.category.icon,
            contentDescription = if (saveState == SaveState.SAVED) "Saved $name status" else "$name status",
            tint = if (picture != null) Color.White else status.category.tint,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(10.dp)
                .clip(CircleShape)
                .background(if (picture != null) Color.Black.copy(alpha = 0.68f) else Color.Transparent)
                .padding(8.dp)
                .size(20.dp),
        )
        // Once saved, a tap here plays the status like the rest of the tile
        val saveClick = if (saveState == SaveState.NOT_SAVED) {
            Modifier.clickable(onClickLabel = "Download", role = Role.Button, onClick = onSave)
        } else {
            Modifier
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(4.dp)
                .size(48.dp)
                .clip(CircleShape)
                .then(saveClick)
                .padding(6.dp)
                .clip(CircleShape)
                .background(if (saveState == SaveState.SAVED) Color.Black.copy(alpha = 0.68f) else colors.primary),
            contentAlignment = Alignment.Center,
        ) {
            when (saveState) {
                SaveState.NOT_SAVED -> Icon(
                    imageVector = Icons.Outlined.Download,
                    contentDescription = "Download $name status",
                    tint = colors.onPrimary,
                    modifier = Modifier.size(20.dp),
                )

                SaveState.SAVING -> CircularProgressIndicator(
                    color = colors.onPrimary,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp),
                )

                SaveState.SAVED -> Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun StatusMessage(title: String, text: String, buttons: @Composable () -> Unit) {
    val colors = GrabbitThemeTokens.colors
    val type = GrabbitThemeTokens.typography
    Column(
        modifier = Modifier
            .widthIn(max = 480.dp)
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            modifier = Modifier
                .size(80.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(colors.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Outlined.DonutLarge, contentDescription = null, tint = colors.primary, modifier = Modifier.size(36.dp))
        }
        Text(title, style = type.headlineMd, color = colors.onSurface, textAlign = TextAlign.Center)
        Text(text, style = type.bodyMd, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
        buttons()
    }
}

@Composable
private fun FolderButton(label: String, main: Boolean = true, onClick: () -> Unit) {
    val colors = GrabbitThemeTokens.colors
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (main) colors.primary else colors.surfaceContainer,
            contentColor = if (main) colors.onPrimary else colors.onSurface,
        ),
        modifier = Modifier.heightIn(min = 56.dp),
    ) {
        Text(label, style = GrabbitThemeTokens.typography.labelLg)
    }
}
