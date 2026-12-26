package com.grabbit.downloader.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.grabbit.downloader.data.LinkAnalysisUiModel
import com.grabbit.downloader.data.MediaCategory
import com.grabbit.downloader.data.QualityOption
import com.grabbit.downloader.ui.theme.Sym
import com.grabbit.downloader.ui.theme.tabular

/** The qualities of one file. Everything but the button scrolls, so the button is always in reach. */
@Composable
internal fun ColumnScope.QualityPicker(
    model: LinkAnalysisUiModel,
    selectedCategory: MediaCategory,
    selectedOptionId: String?,
    onCategorySelected: (MediaCategory) -> Unit,
    onOptionSelected: (String) -> Unit,
    onConfirmDownload: () -> Unit,
    onRetry: () -> Unit,
) {
    if (model.isInspecting) {
        SheetTitle("Looking up the link", Sym.Link)
        LinkText(model.url)
        Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
            LoadingIndicator(Modifier.size(64.dp).semantics { contentDescription = "Finding qualities" })
        }
        return
    }
    if (model.errorMessage != null) {
        SheetTitle("That did not work", Sym.Error)
        LinkText(model.url)
        Text(model.errorMessage, style = MaterialTheme.typography.bodyLarge)
        CtaButton("Try again", onRetry, Modifier.fillMaxWidth(), icon = Sym.Refresh)
        return
    }

    val options = model.optionsFor(selectedCategory)
    val categories = model.availableCategories
    // Several pictures can only be told apart by looking at them
    val showPreviews = selectedCategory == MediaCategory.IMAGE && options.size > 1
    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f, fill = false),
        verticalArrangement = Arrangement.spacedBy(GroupGap),
    ) {
        item(key = "file") { FileHeader(model, selectedCategory) }
        if (categories.size > 1) {
            item(key = "kind") {
                ChoiceRow(
                    categories.map { Choice(it.pickerLabel, it == selectedCategory, it.icon) { onCategorySelected(it) } },
                    modifier = Modifier.padding(bottom = 14.dp),
                )
            }
        }
        itemsIndexed(options, key = { _, option -> option.id }) { index, option ->
            QualityRow(option, index, options.size, showPreviews, option.id == selectedOptionId) { onOptionSelected(option.id) }
        }
    }
    CtaButton(
        label = "Download",
        icon = Sym.Download,
        onClick = onConfirmDownload,
        enabled = options.any { it.id == selectedOptionId },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun LinkText(url: String) {
    Text(
        text = url.substringAfter("://"),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun FileHeader(model: LinkAnalysisUiModel, category: MediaCategory) {
    Row(
        modifier = Modifier.padding(bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Artwork(
            picture = rememberPreview(model.url, model.thumbnailUrl, model.resolvedUrl),
            category = category,
            modifier = Modifier
                .size(128.dp, 80.dp)
                .clip(RoundedCornerShape(20.dp)),
            durationSeconds = model.durationSeconds,
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(model.title, style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (model.platform.isNotBlank() && model.platform != "Web") {
                Text(
                    text = model.platform,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private val MediaCategory.pickerLabel: String
    get() = if (this == MediaCategory.MUSIC) "Audio" else label

@Composable
private fun QualityRow(
    option: QualityOption,
    index: Int,
    count: Int,
    showPreview: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
) {
    GroupItem(
        index = index,
        count = count,
        selected = selected,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        checked = selected,
        role = Role.RadioButton,
        onClick = onClick,
        spacing = 12.dp,
    ) {
        if (showPreview) {
            Artwork(
                picture = rememberPreview(option.directDownloadUrl, option.directDownloadUrl),
                category = option.category,
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(16.dp)),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = option.label,
                style = if (selected) MaterialTheme.typography.titleMediumEmphasized else MaterialTheme.typography.titleMedium,
            )
            if (option.subtitle.isNotBlank()) Text(option.subtitle, style = MaterialTheme.typography.bodySmall)
        }
        if (option.sizeBadgeText.isNotBlank()) {
            Text(option.sizeBadgeText, style = MaterialTheme.typography.bodyMedium.tabular())
        }
        // Always takes its room, so nothing moves when the choice does
        Box(Modifier.size(24.dp)) {
            if (selected) Icon(Sym.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}
