package com.grabbit.downloader.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.grabbit.downloader.data.MediaCategory
import com.grabbit.downloader.data.SavedMediaItem
import com.grabbit.downloader.ui.theme.Sym

private fun SavedMediaItem.summary(): String =
    listOf(platform.takeIf { it != "Web" }.orEmpty(), sizeLabel, dateLabel).filter { it.isNotBlank() }.joinToString(" • ")

@Composable
fun SavedMediaRow(
    item: SavedMediaItem,
    index: Int,
    count: Int,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    GroupItem(
        index = index,
        count = count,
        modifier = modifier,
        onClick = onClick,
        onClickLabel = if (item.category == MediaCategory.IMAGE) "Open" else "Play",
        padding = PaddingValues(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        spacing = 12.dp,
    ) {
        SavedArtwork(item, width = 104.dp, height = 64.dp)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                text = item.summary(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onMoreClick, shapes = IconButtonDefaults.shapes(), modifier = Modifier.size(48.dp)) {
            Icon(Sym.MoreVert, "More options for ${item.title}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
