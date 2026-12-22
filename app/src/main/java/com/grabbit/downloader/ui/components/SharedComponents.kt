package com.grabbit.downloader.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.SwipeVertical
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.grabbit.downloader.data.LinkMetadataHelper
import com.grabbit.downloader.data.MediaCategory
import com.grabbit.downloader.data.SavedMediaItem
import com.grabbit.downloader.ui.theme.GrabbitThemeTokens

@Composable
fun GrabbitSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
) {
    val colors = GrabbitThemeTokens.colors
    val trackColor by animateColorAsState(
        targetValue = if (checked) colors.primary else colors.surfaceContainer,
        animationSpec = tween(durationMillis = 150),
        label = "switchTrack",
    )
    val borderColor by animateColorAsState(
        targetValue = if (checked) colors.primary else colors.outline,
        animationSpec = tween(durationMillis = 150),
        label = "switchBorder",
    )
    val thumbColor by animateColorAsState(
        targetValue = if (checked) colors.onPrimary else colors.onSurfaceVariant,
        animationSpec = tween(durationMillis = 150),
        label = "switchThumb",
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 24.dp else 4.dp,
        animationSpec = tween(durationMillis = 150),
        label = "switchOffset",
    )

    Box(
        modifier = modifier
            .size(width = 52.dp, height = 48.dp)
            .semantics { contentDescription = label }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Switch,
                onClick = { onCheckedChange(!checked) },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(width = 50.dp, height = 30.dp)
                .clip(CircleShape)
                .background(trackColor)
                .border(1.dp, borderColor, CircleShape),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(
                modifier = Modifier
                    .offset(x = thumbOffset)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(thumbColor),
            )
        }
    }
}

/** A sheet has its own window and follows the phone's theme, not the app's Dark mode switch. */
@Composable
fun SheetSystemBars() {
    val view = LocalView.current
    val lightSheet = GrabbitThemeTokens.colors.surfaceContainerLowest.luminance() > 0.5f
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = lightSheet
        }
    }
}

private fun SavedMediaItem.durationLabel(): String =
    if (durationSeconds > 0) LinkMetadataHelper.formatDuration(durationSeconds) else ""

private fun SavedMediaItem.summary(): String = buildList {
    if (platform.isNotBlank() && platform != "Web") add(platform)
    add(dateLabel)
}.joinToString(" • ")

@Composable
private fun FormatBadge(item: SavedMediaItem) {
    Text(
        text = item.formatLabel,
        style = GrabbitThemeTokens.typography.tabularBadge,
        color = if (item.category == MediaCategory.VIDEO) GrabbitThemeTokens.colors.onPrimaryContainer else item.category.tint,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(item.category.container)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Composable
private fun MoreButton(item: SavedMediaItem, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        Icon(
            imageVector = Icons.Outlined.MoreVert,
            contentDescription = "More options for ${item.title}",
            tint = GrabbitThemeTokens.colors.onSurfaceVariant,
            modifier = Modifier.size(24.dp),
        )
    }
}

/** Large poster-style card for the Home row. */
@Composable
fun SavedMediaCard(
    item: SavedMediaItem,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GrabbitThemeTokens.colors
    val type = GrabbitThemeTokens.typography

    Column(
        modifier = modifier
            .width(248.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(colors.surfaceContainerLowest)
            .clickable(onClick = onClick),
    ) {
        MediaThumbnail(
            id = item.id,
            title = item.title,
            category = item.category,
            localFilePath = item.localFilePath,
            thumbnailPath = item.thumbnailPath,
            thumbnailUrl = item.thumbnailUrl,
            sourceUrl = item.sourceUrl,
            size = 140.dp,
            width = 248.dp,
            height = 140.dp,
            cornerRadius = 0.dp,
            iconSize = 40.dp,
            fallbackIconTint = item.category.tint,
            durationText = item.durationLabel(),
        )
        Row(
            modifier = Modifier.padding(start = 14.dp, top = 8.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = item.title,
                    style = type.titleMd,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FormatBadge(item)
                    Text(
                        text = item.sizeLabel,
                        style = type.bodySm,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            MoreButton(item, onMoreClick)
        }
    }
}

@Composable
fun SavedMediaRow(
    item: SavedMediaItem,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GrabbitThemeTokens.colors
    val type = GrabbitThemeTokens.typography

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(colors.surfaceContainerLowest)
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        MediaThumbnail(
            id = item.id,
            title = item.title,
            category = item.category,
            localFilePath = item.localFilePath,
            thumbnailPath = item.thumbnailPath,
            thumbnailUrl = item.thumbnailUrl,
            sourceUrl = item.sourceUrl,
            size = 72.dp,
            width = 128.dp,
            height = 72.dp,
            cornerRadius = 16.dp,
            iconSize = 28.dp,
            fallbackIconTint = item.category.tint,
            durationText = item.durationLabel(),
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = item.title,
                style = type.titleMd,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FormatBadge(item)
                Text(
                    text = item.sizeLabel,
                    style = type.bodySm,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Text(
                text = item.summary(),
                style = type.bodySm,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        MoreButton(item, onMoreClick)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaOptionsBottomSheet(
    item: SavedMediaItem,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onShare: () -> Unit,
    onRename: () -> Unit,
    onDetails: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = GrabbitThemeTokens.colors
    val type = GrabbitThemeTokens.typography
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = colors.surfaceContainerLowest,
        contentColor = colors.onSurface,
        tonalElevation = 0.dp,
    ) {
        SheetSystemBars()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MediaThumbnail(
                    id = item.id,
                    title = item.title,
                    category = item.category,
                    localFilePath = item.localFilePath,
                    thumbnailPath = item.thumbnailPath,
                    thumbnailUrl = item.thumbnailUrl,
                    sourceUrl = item.sourceUrl,
                    size = 54.dp,
                    width = 96.dp,
                    height = 54.dp,
                    cornerRadius = 12.dp,
                    iconSize = 20.dp,
                    fallbackIconTint = item.category.tint,
                    showCategoryBadge = false,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = item.title,
                        style = type.titleMd,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = item.metadataText,
                        style = type.bodySm,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Close options",
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))

            OptionSheetRow(
                icon = if (item.category == MediaCategory.IMAGE) item.category.icon else Icons.Outlined.PlayArrow,
                iconTint = colors.onSurface,
                label = if (item.category == MediaCategory.IMAGE) "Open" else "Play",
                textColor = colors.onSurface,
                onClick = onPlay,
            )
            OptionSheetRow(
                icon = Icons.Outlined.Share,
                iconTint = colors.onSurface,
                label = "Share",
                textColor = colors.onSurface,
                onClick = onShare,
            )
            OptionSheetRow(
                icon = Icons.Outlined.Edit,
                iconTint = colors.onSurface,
                label = "Rename",
                textColor = colors.onSurface,
                onClick = onRename,
            )
            OptionSheetRow(
                icon = Icons.Outlined.Info,
                iconTint = colors.onSurface,
                label = "Details",
                textColor = colors.onSurface,
                onClick = onDetails,
            )
            OptionSheetRow(
                icon = Icons.Outlined.Delete,
                iconTint = colors.error,
                label = "Delete",
                textColor = colors.error,
                onClick = onDelete,
            )
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

private val PlayerSpeeds = listOf(0.25f, 0.5f, 1f, 1.5f, 2f)

private fun speedLabel(speed: Float): String = "${speed.toString().removeSuffix(".0")}×"

/** The player's 3-dots menu. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerOptionsSheet(
    item: SavedMediaItem,
    speed: Float,
    autoScroll: Boolean,
    onSpeedChange: (Float) -> Unit,
    onAutoScrollChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onShare: () -> Unit,
    onDetails: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = GrabbitThemeTokens.colors
    val type = GrabbitThemeTokens.typography
    var confirmDelete by remember(item.id) { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = colors.surfaceContainerLowest,
        contentColor = colors.onSurface,
        tonalElevation = 0.dp,
    ) {
        SheetSystemBars()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OptionSheetRow(Icons.Outlined.Share, colors.onSurface, "Share", colors.onSurface, onShare)
            OptionSheetRow(Icons.Outlined.Info, colors.onSurface, "Details", colors.onSurface, onDetails)
            if (item.category != MediaCategory.IMAGE) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Icon(Icons.Outlined.Speed, contentDescription = null, tint = colors.onSurface, modifier = Modifier.size(22.dp))
                    Text("Speed", style = type.labelLg, color = colors.onSurface)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PlayerSpeeds.forEach { option ->
                        val chosen = option == speed
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(CircleShape)
                                .background(if (chosen) colors.primary else colors.surfaceContainer)
                                .selectable(selected = chosen, role = Role.RadioButton) { onSpeedChange(option) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = speedLabel(option),
                                style = type.labelSm,
                                color = if (chosen) colors.onPrimary else colors.onSurface,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
            OptionSheetRow(
                icon = Icons.Outlined.SwipeVertical,
                iconTint = colors.onSurface,
                label = "Auto scroll",
                textColor = colors.onSurface,
                onClick = { onAutoScrollChange(!autoScroll) },
            ) {
                GrabbitSwitch(checked = autoScroll, onCheckedChange = onAutoScrollChange, label = "Auto scroll")
            }
            OptionSheetRow(
                icon = Icons.Outlined.Delete,
                iconTint = colors.error,
                label = if (confirmDelete) "Tap again to delete" else "Delete",
                textColor = colors.error,
                onClick = { if (confirmDelete) onDelete() else confirmDelete = true },
            )
        }
    }
}

@Composable
private fun OptionSheetRow(
    icon: ImageVector,
    iconTint: Color,
    label: String,
    textColor: Color,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit = {},
) {
    val type = GrabbitThemeTokens.typography
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = label,
            style = type.labelLg,
            color = textColor,
            modifier = Modifier.weight(1f),
        )
        trailing()
    }
}

@Composable
fun RenameMediaDialog(
    item: SavedMediaItem,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val colors = GrabbitThemeTokens.colors
    val type = GrabbitThemeTokens.typography
    var draft by remember(item.id, item.title) { mutableStateOf(item.title) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = colors.surfaceContainerLowest,
            shadowElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = "Rename saved item",
                    style = type.headlineMd,
                    color = colors.onSurface,
                )
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    textStyle = type.bodyMd.copy(color = colors.onSurface),
                    placeholder = {
                        Text(
                            text = "Enter a name",
                            style = type.bodyMd,
                            color = colors.onSurfaceVariant,
                        )
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.primary,
                        unfocusedBorderColor = colors.outlineVariant,
                        focusedContainerColor = colors.surfaceContainerLow,
                        unfocusedContainerColor = colors.surfaceContainerLow,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.surfaceContainer,
                            contentColor = colors.onSurface,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp),
                    ) {
                        Text("Cancel", style = type.labelLg)
                    }
                    Button(
                        onClick = { onConfirm(draft) },
                        enabled = draft.isNotBlank(),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primary,
                            contentColor = colors.onPrimary,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp),
                    ) {
                        Text("Save", style = type.labelLg)
                    }
                }
            }
        }
    }
}

@Composable
fun MediaDetailsDialog(
    item: SavedMediaItem,
    onDismiss: () -> Unit,
) {
    val colors = GrabbitThemeTokens.colors
    val type = GrabbitThemeTokens.typography

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = colors.surfaceContainerLowest,
            shadowElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "File details",
                    style = type.headlineMd,
                    color = colors.onSurface,
                )
                DetailRow("Title", item.title)
                DetailRow("Type", item.category.label)
                if (item.platform.isNotBlank() && item.platform != "Web") {
                    DetailRow("Source", item.platform)
                }
                if (item.resolution.isNotBlank()) {
                    DetailRow("Resolution", item.resolution)
                }
                DetailRow("Size", item.sizeLabel)
                DetailRow("Format", item.formatLabel)
                if (item.durationSeconds > 0) {
                    DetailRow("Length", LinkMetadataHelper.formatDuration(item.durationSeconds))
                }
                DetailRow("Saved", item.dateLabel)
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Source link", style = type.bodySm, color = colors.onSurfaceVariant)
                    Text(
                        text = item.sourceUrl,
                        style = type.bodySm,
                        color = colors.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = colors.onPrimary,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text("Close", style = type.labelLg)
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    val colors = GrabbitThemeTokens.colors
    val type = GrabbitThemeTokens.typography
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Text(text = label, style = type.bodySm, color = colors.onSurfaceVariant)
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = type.labelSm,
            color = colors.onSurface,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun ClearHistoryDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = GrabbitThemeTokens.colors
    val type = GrabbitThemeTokens.typography

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = colors.surfaceContainerLowest,
            shadowElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = "Clear all history?",
                    style = type.headlineMd,
                    color = colors.onSurface,
                )
                Text(
                    text = "This removes all active saves and your saved Downloads list from Grabbit.",
                    style = type.bodyMd,
                    color = colors.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.surfaceContainer,
                            contentColor = colors.onSurface,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp),
                    ) {
                        Text("Cancel", style = type.labelLg)
                    }
                    Button(
                        onClick = onConfirm,
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.error,
                            contentColor = colors.onError,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp),
                    ) {
                        Text("Clear", style = type.labelLg)
                    }
                }
            }
        }
    }
}
