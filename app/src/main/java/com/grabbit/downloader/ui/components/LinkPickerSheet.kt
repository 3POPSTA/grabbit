package com.grabbit.downloader.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.grabbit.downloader.data.LinkAnalysisUiModel
import com.grabbit.downloader.data.LinkFile
import com.grabbit.downloader.data.LinkPicks
import com.grabbit.downloader.data.MediaCategory
import com.grabbit.downloader.data.formatDuration
import com.grabbit.downloader.ui.theme.Sym

/** Everything that happens between a link and its download: looking it up, then choosing a quality or files. */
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
    GrabbitSheet(onDismiss, scrolls = false) { close ->
        val single = picks.single
        if (single != null) {
            QualityPicker(
                model = single,
                selectedCategory = selectedCategory,
                selectedOptionId = selectedOptionId,
                onCategorySelected = onCategorySelected,
                onOptionSelected = onOptionSelected,
                onConfirmDownload = { close(onConfirmDownload) },
                onRetry = { onRetry(single.url) },
            )
        } else {
            // Links that are still being looked up keep the sheet open after a download
            val leave = picks.links.none { it.isInspecting }
            FilePicker(picks, onPicksChange, { if (leave) close(onConfirmDownload) else onConfirmDownload() }, onRetry)
        }
    }
}

@Composable
private fun ColumnScope.FilePicker(
    picks: LinkPicks,
    onPicksChange: ((LinkPicks) -> LinkPicks) -> Unit,
    onConfirmDownload: () -> Unit,
    onRetry: (String) -> Unit,
) {
    val count = picks.selected.size
    LazyVerticalGrid(
        columns = GridCells.Adaptive(100.dp),
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f, fill = false),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "title", span = { GridItemSpan(maxLineSpan) }) {
            SheetTitle(if (picks.links.size > 1) "${picks.links.size} links" else "Choose files", Sym.Link)
        }
        if (picks.offersAudio) {
            item(key = "kind", span = { GridItemSpan(maxLineSpan) }) {
                ChoiceRow(
                    listOf(
                        Choice("Video", !picks.asAudio, Sym.Movie) { onPicksChange { it.copy(asAudio = false) } },
                        Choice("Audio", picks.asAudio, Sym.MusicNote) { onPicksChange { it.copy(asAudio = true) } },
                    ),
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
        }
        picks.links.forEach { link -> linkFiles(link, picks, onPicksChange, onRetry) }
    }
    CtaButton(
        label = if (count == 0) "Download" else "Download $count",
        icon = Sym.Download,
        onClick = onConfirmDownload,
        enabled = count > 0,
        modifier = Modifier.fillMaxWidth(),
    )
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
        itemsIndexed(
            files,
            key = { _, file -> file.key },
            span = { _, _ -> GridItemSpan(maxLineSpan) },
            contentType = { _, _ -> "row" },
        ) { index, file ->
            FileRow(file, index, files.size, picks.asAudio, file.key in picks.selected) { onToggle(file.key) }
        }
    }
}

@Composable
private fun PostHeader(link: LinkAnalysisUiModel, selected: Int, total: Int, onToggleAll: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(modifier = Modifier.weight(1f)) {
            Text(link.title, style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = "$selected of $total selected",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onToggleAll, shapes = ButtonDefaults.shapes(), modifier = Modifier.heightIn(min = 48.dp)) {
            Text(if (selected == total) "Clear" else "Select all")
        }
    }
}

@Composable
private fun LinkProgress(link: LinkAnalysisUiModel, onRetry: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    GroupItem(index = 0, count = 1, color = scheme.surfaceContainerHigh) {
        if (link.isInspecting) {
            LoadingIndicator(Modifier.size(40.dp).semantics { contentDescription = "Looking up the link" })
        } else {
            TonalIcon(Sym.Error, scheme.errorContainer)
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = link.url.substringAfter("://"),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!link.isInspecting) {
                Text(link.errorMessage.orEmpty(), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }
        if (!link.isInspecting) {
            TextButton(onClick = onRetry, shapes = ButtonDefaults.shapes(), modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Try again")
            }
        }
    }
}

/** Quality and size, or the length of what is not looked up yet. */
private fun LinkFile.details(asAudio: Boolean): String {
    val option = option(asAudio)
    val length = analysis.durationSeconds.takeIf { it > 0 }?.let(::formatDuration)
    return listOfNotNull(length, option.shortBadge, option.sizeBadgeText).filter { it.isNotBlank() }.joinToString(" • ")
}

@Composable
private fun LinkFile.picture() = rememberPreview(analysis.thumbnailUrl.ifEmpty { key }, analysis.thumbnailUrl)

@Composable
private fun FileTile(file: LinkFile, asAudio: Boolean, selected: Boolean, onToggle: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val category = file.category(asAudio)
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) scheme.secondaryContainer else scheme.surfaceContainerHigh)
            .border(3.dp, if (selected) scheme.primary else Color.Transparent, shape)
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onToggle() })
            .semantics { contentDescription = file.analysis.title },
    ) {
        Box {
            Artwork(file.picture(), category, Modifier.fillMaxWidth().aspectRatio(1f))
            CheckMark(selected, Modifier.align(Alignment.TopEnd).padding(8.dp))
            Icon(
                imageVector = category.icon,
                contentDescription = category.label,
                tint = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
                    .clip(CircleShape)
                    .background(PictureScrim)
                    .padding(5.dp)
                    .size(16.dp),
            )
        }
        Text(
            text = file.details(asAudio),
            style = MaterialTheme.typography.bodySmall,
            color = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun FileRow(file: LinkFile, index: Int, count: Int, asAudio: Boolean, selected: Boolean, onToggle: () -> Unit) {
    GroupItem(
        index = index,
        count = count,
        selected = selected,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        checked = selected,
        role = Role.Checkbox,
        onClick = onToggle,
        padding = PaddingValues(12.dp),
        spacing = 12.dp,
    ) {
        Artwork(file.picture(), file.category(asAudio), Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(file.analysis.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(file.details(asAudio), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        CheckMark(selected)
    }
}

@Composable
private fun CheckMark(selected: Boolean, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(if (selected) scheme.primary else Color.Black.copy(alpha = 0.35f))
            .border(2.dp, if (selected) scheme.primary else Color.White, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(Sym.Check, contentDescription = null, tint = scheme.onPrimary, modifier = Modifier.size(18.dp))
    }
}
