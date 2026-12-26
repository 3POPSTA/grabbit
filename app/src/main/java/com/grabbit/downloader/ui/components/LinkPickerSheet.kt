package com.grabbit.downloader.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.grabbit.downloader.data.LinkAnalysisUiModel
import com.grabbit.downloader.data.LinkFile
import com.grabbit.downloader.data.LinkPicks
import com.grabbit.downloader.data.MediaCategory
import com.grabbit.downloader.data.formatDuration
import com.grabbit.downloader.ui.theme.GrabbitThemeTokens

/** Everything that happens between a link and its download: looking it up, then choosing a quality or files. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LinkPickerSheet(
    picks: LinkPicks,
    selectedCategory: MediaCategory,
    selectedOptionId: String?,
    onCategorySelected: (MediaCategory) -> Unit,
    onOptionSelected: (String) -> Unit,
    onPicksChange: ((LinkPicks) -> LinkPicks) -> Unit,
    onConfirmDownload: () -> Unit,
    onRetry: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = GrabbitThemeTokens.colors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = colors.surfaceContainerLowest,
        contentColor = colors.onSurface,
        tonalElevation = 0.dp,
    ) {
        SheetSystemBars()
        val single = picks.single
        if (single != null) {
            QualityPicker(
                model = single,
                selectedCategory = selectedCategory,
                selectedOptionId = selectedOptionId,
                onCategorySelected = onCategorySelected,
                onOptionSelected = onOptionSelected,
                onConfirmDownload = onConfirmDownload,
                onRetry = { onRetry(single.url) },
                onDismiss = onDismiss,
            )
        } else {
            FilePicker(picks, onPicksChange, onConfirmDownload, onRetry, onDismiss)
        }
    }
}

@Composable
private fun FilePicker(
    picks: LinkPicks,
    onPicksChange: ((LinkPicks) -> LinkPicks) -> Unit,
    onConfirmDownload: () -> Unit,
    onRetry: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = GrabbitThemeTokens.colors
    val type = GrabbitThemeTokens.typography
    val count = picks.selected.size

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (picks.links.size > 1) "${picks.links.size} links" else "Choose files",
                style = type.headlineMd,
                color = colors.onSurface,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "Close",
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        if (picks.offersAudio) {
            PillRow {
                CategoryTogglePill(
                    label = "Video",
                    icon = MediaCategory.VIDEO.icon,
                    selected = !picks.asAudio,
                    onClick = { onPicksChange { it.copy(asAudio = false) } },
                    modifier = Modifier.weight(1f),
                )
                CategoryTogglePill(
                    label = "Audio",
                    icon = MediaCategory.MUSIC.icon,
                    selected = picks.asAudio,
                    onClick = { onPicksChange { it.copy(asAudio = true) } },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        LazyVerticalGrid(
            columns = GridCells.Adaptive(100.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            picks.links.forEach { link -> linkFiles(link, picks, onPicksChange, onRetry) }
        }

        SheetButton(
            label = if (count == 0) "Download" else "Download $count",
            icon = Icons.Outlined.Download,
            onClick = onConfirmDownload,
            enabled = count > 0,
        )
    }
}

private fun LazyGridScope.linkFiles(
    link: LinkAnalysisUiModel,
    picks: LinkPicks,
    onPicksChange: ((LinkPicks) -> LinkPicks) -> Unit,
    onRetry: (String) -> Unit,
) {
    val files = LinkPicks.filesOf(link)
    if (files.isEmpty()) {
        item(key = "wait ${link.url}", span = { GridItemSpan(maxLineSpan) }) { LinkProgress(link) { onRetry(link.url) } }
        return
    }
    val onToggle = { key: String -> onPicksChange { it.toggle(key) } }
    if (files.size > 1) {
        item(key = "head ${link.url}", span = { GridItemSpan(maxLineSpan) }) {
            PostHeader(link, files.count { it.key in picks.selected }, files.size) { onPicksChange { it.toggleAll(link) } }
        }
    }
    // The files of a post share its title, so their pictures tell them apart; other files need their names
    val isPost = files.size > 1 && files.all { it.analysis.url == link.url }
    if (isPost) {
        items(files, key = { it.key }, contentType = { "tile" }) { file ->
            FileTile(file, picks.asAudio, file.key in picks.selected) { onToggle(file.key) }
        }
    } else {
        items(files, key = { it.key }, span = { GridItemSpan(maxLineSpan) }, contentType = { "row" }) { file ->
            FileRow(file, picks.asAudio, file.key in picks.selected) { onToggle(file.key) }
        }
    }
}

@Composable
private fun PostHeader(link: LinkAnalysisUiModel, selected: Int, total: Int, onToggleAll: () -> Unit) {
    val colors = GrabbitThemeTokens.colors
    val type = GrabbitThemeTokens.typography
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(modifier = Modifier.weight(1f)) {
            Text(link.title, style = type.titleMd, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("$selected of $total selected", style = type.bodySm, color = colors.onSurfaceVariant)
        }
        TextButton(onClick = onToggleAll, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(if (selected == total) "Clear" else "Select all", style = type.labelLg, color = colors.primary)
        }
    }
}

@Composable
private fun LinkProgress(link: LinkAnalysisUiModel, onRetry: () -> Unit) {
    val colors = GrabbitThemeTokens.colors
    val type = GrabbitThemeTokens.typography
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(colors.surfaceContainerLow)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = link.url.substringAfter("://"),
                style = type.bodyMd,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (link.isInspecting) {
                LinearProgressIndicator(
                    color = colors.primary,
                    trackColor = colors.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape)
                        .semantics { contentDescription = "Looking up the link" },
                )
            } else {
                Text(link.errorMessage.orEmpty(), style = type.bodySm, color = colors.onSurfaceVariant)
            }
        }
        if (!link.isInspecting) {
            TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Try again", style = type.labelLg, color = colors.primary)
            }
        }
    }
}

@Composable
private fun FilePicture(file: LinkFile, category: MediaCategory, modifier: Modifier = Modifier) {
    val analysis = file.analysis
    MediaThumbnail(
        id = "preview_${analysis.thumbnailUrl.ifEmpty { file.key }.hashCode()}",
        title = analysis.title,
        category = category,
        localFilePath = "",
        thumbnailPath = "",
        thumbnailUrl = analysis.thumbnailUrl,
        sourceUrl = "",
        size = 72.dp,
        cornerRadius = 0.dp,
        iconSize = 28.dp,
        fallbackIconTint = category.tint,
        showCategoryBadge = false,
        modifier = modifier,
    )
}

/** Quality and size, or the length of what is not looked up yet. */
private fun LinkFile.details(asAudio: Boolean): String {
    val option = option(asAudio)
    val length = analysis.durationSeconds.takeIf { it > 0 }?.let(::formatDuration)
    return listOfNotNull(length, option.shortBadge, option.sizeBadgeText).filter { it.isNotBlank() }.joinToString(" • ")
}

@Composable
private fun FileTile(file: LinkFile, asAudio: Boolean, selected: Boolean, onToggle: () -> Unit) {
    val colors = GrabbitThemeTokens.colors
    val category = file.category(asAudio)
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) colors.primaryContainer else colors.surfaceContainerLow)
            .border(2.dp, if (selected) colors.primary else Color.Transparent, shape)
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onToggle() })
            .semantics { contentDescription = file.analysis.title },
    ) {
        Box {
            FilePicture(
                file,
                category,
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f),
            )
            CheckMark(
                selected,
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp),
            )
            Icon(
                imageVector = category.icon,
                contentDescription = category.label,
                tint = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.68f))
                    .padding(5.dp)
                    .size(14.dp),
            )
        }
        Text(
            text = file.details(asAudio),
            style = GrabbitThemeTokens.typography.bodySm,
            color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun FileRow(file: LinkFile, asAudio: Boolean, selected: Boolean, onToggle: () -> Unit) {
    val colors = GrabbitThemeTokens.colors
    val type = GrabbitThemeTokens.typography
    val category = file.category(asAudio)
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) colors.primaryContainer else colors.surfaceContainerLow)
            .border(2.dp, if (selected) colors.primary else Color.Transparent, shape)
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FilePicture(file, category, Modifier.clip(RoundedCornerShape(12.dp)))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = file.analysis.title,
                style = type.titleMd,
                color = if (selected) colors.onPrimaryContainer else colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = file.details(asAudio),
                style = type.bodySm,
                color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        CheckMark(selected, Modifier.padding(end = 6.dp))
    }
}

@Composable
private fun CheckMark(selected: Boolean, modifier: Modifier = Modifier) {
    val colors = GrabbitThemeTokens.colors
    Box(
        modifier = modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(if (selected) colors.primary else Color.Black.copy(alpha = 0.35f))
            .border(2.dp, if (selected) colors.primary else Color.White, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(Icons.Outlined.Check, contentDescription = null, tint = colors.onPrimary, modifier = Modifier.size(18.dp))
    }
}
