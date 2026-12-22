package com.grabbit.downloader.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.grabbit.downloader.data.LinkAnalysisUiModel
import com.grabbit.downloader.data.LinkMetadataHelper
import com.grabbit.downloader.data.MediaCategory
import com.grabbit.downloader.data.QualityOption
import com.grabbit.downloader.ui.theme.GrabbitThemeTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QualityPickerBottomSheet(
    model: LinkAnalysisUiModel,
    selectedCategory: MediaCategory,
    selectedOptionId: String?,
    onCategorySelected: (MediaCategory) -> Unit,
    onOptionSelected: (String) -> Unit,
    onConfirmDownload: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = GrabbitThemeTokens.colors
    val type = GrabbitThemeTokens.typography
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val options = model.optionsFor(selectedCategory)
    val selectedOption = options.firstOrNull { it.id == selectedOptionId }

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
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // The media type is unknown until the lookup finishes, so no icon before then
                if (model.availableCategories.isNotEmpty()) MediaThumbnail(
                    id = "preview_${model.url.hashCode()}",
                    title = model.title,
                    category = selectedCategory,
                    localFilePath = "",
                    thumbnailPath = "",
                    thumbnailUrl = model.thumbnailUrl,
                    sourceUrl = model.resolvedUrl,
                    size = 72.dp,
                    width = 128.dp,
                    height = 72.dp,
                    cornerRadius = 16.dp,
                    iconSize = 28.dp,
                    fallbackIconTint = selectedCategory.tint,
                    durationText = if (model.durationSeconds > 0) LinkMetadataHelper.formatDuration(model.durationSeconds) else "",
                    showCategoryBadge = false,
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = if (model.isInspecting || model.errorMessage != null) model.url else model.title,
                        style = type.titleMd,
                        color = colors.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (model.platform.isNotBlank() && model.platform != "Web") {
                        Text(
                            text = model.platform,
                            style = type.bodySm,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Close quality picker",
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            when {
                model.isInspecting -> LinearProgressIndicator(
                    color = colors.primary,
                    trackColor = colors.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp)
                        .height(8.dp)
                        .clip(CircleShape)
                        .semantics { contentDescription = "Finding qualities" },
                )

                model.errorMessage != null -> Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(text = model.errorMessage, style = type.bodyMd, color = colors.onSurface)
                    SheetButton(label = "Try again", icon = Icons.Outlined.Refresh, onClick = onRetry)
                }

                else -> {
                    val categories = model.availableCategories
                    if (categories.size > 1) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(colors.surfaceContainer)
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            categories.forEach { category ->
                                CategoryTogglePill(
                                    label = category.pickerLabel,
                                    icon = category.icon,
                                    selected = selectedCategory == category,
                                    onClick = { onCategorySelected(category) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }

                    // Pictures need a preview each; qualities read faster as two columns of tiles
                    val showPreviews = selectedCategory == MediaCategory.IMAGE && options.size > 1
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(if (showPreviews || options.size == 1) 1 else 2),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(options, key = { it.id }) { option ->
                            QualityOptionTile(
                                option = option,
                                showPreview = showPreviews,
                                selected = option.id == selectedOption?.id,
                                onClick = { onOptionSelected(option.id) },
                            )
                        }
                    }

                    SheetButton(
                        label = "Download",
                        icon = Icons.Outlined.Download,
                        onClick = onConfirmDownload,
                        enabled = selectedOption != null,
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

private val MediaCategory.pickerLabel: String
    get() = when (this) {
        MediaCategory.VIDEO -> "Video"
        MediaCategory.MUSIC -> "Audio"
        MediaCategory.IMAGE -> "Image"
    }

@Composable
private fun SheetButton(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    val colors = GrabbitThemeTokens.colors
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.primary,
            contentColor = colors.onPrimary,
        ),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(24.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = label, style = GrabbitThemeTokens.typography.labelLg)
    }
}

@Composable
private fun CategoryTogglePill(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GrabbitThemeTokens.colors
    val type = GrabbitThemeTokens.typography
    val bg = if (selected) colors.secondary else Color.Transparent
    val fg = if (selected) colors.onSecondary else colors.onSurfaceVariant

    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
        Text(text = label, style = type.labelSm, color = fg, maxLines = 1)
    }
}

@Composable
private fun QualityOptionTile(
    option: QualityOption,
    showPreview: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = GrabbitThemeTokens.colors
    val type = GrabbitThemeTokens.typography
    val shape = RoundedCornerShape(18.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 80.dp)
            .clip(shape)
            .background(if (selected) colors.primaryContainer else colors.surfaceContainerLow)
            .border(2.dp, if (selected) colors.primary else Color.Transparent, shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (showPreview) {
            MediaThumbnail(
                id = "preview_${option.directDownloadUrl.hashCode()}",
                title = option.label,
                category = option.category,
                localFilePath = "",
                thumbnailPath = "",
                thumbnailUrl = option.directDownloadUrl,
                sourceUrl = "",
                size = 64.dp,
                cornerRadius = 12.dp,
                iconSize = 24.dp,
                fallbackIconTint = option.category.tint,
                showCategoryBadge = false,
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = option.label,
                style = type.titleMd,
                color = if (selected) colors.onPrimaryContainer else colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val details = listOf(option.subtitle, option.sizeBadgeText).filter { it.isNotBlank() }
            details.forEach { detail ->
                Text(
                    text = detail,
                    style = type.bodySm,
                    color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (selected) {
            Icon(
                imageVector = Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}
