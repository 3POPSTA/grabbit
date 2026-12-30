package com.grabbit.downloader.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.grabbit.downloader.data.MediaCategory
import com.grabbit.downloader.data.SavedMediaItem
import com.grabbit.downloader.data.SourceLibrary
import com.grabbit.downloader.data.source
import com.grabbit.downloader.ui.theme.Sym
import com.grabbit.downloader.ui.theme.pressable
import com.grabbit.downloader.ui.theme.springClick

private val TileShape = RoundedCornerShape(16.dp)
private val BoxShape = RoundedCornerShape(20.dp)

private val SavedMediaItem.openLabel: String
    get() = if (category == MediaCategory.IMAGE) "Open" else "Play"

@Composable
private fun SavedPicture(item: SavedMediaItem, modifier: Modifier, iconSize: Dp = 28.dp, showDuration: Boolean = false) {
    val picture = rememberMediaThumbnail(item.id, item.localFilePath, item.thumbnailPath, item.thumbnailUrl, item.sourceUrl)
    Artwork(picture, item.category, modifier, iconSize, durationSeconds = if (showDuration) item.durationSeconds else 0)
}

/** A small tile for something that just came in. Holding it opens the same options as the 3 dots elsewhere. */
@Composable
fun RecentTile(item: SavedMediaItem, onClick: () -> Unit, onOptions: () -> Unit, modifier: Modifier = Modifier) {
    val source = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .pressable(source, TileShape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .combinedClickable(
                interactionSource = source,
                indication = ripple(),
                role = Role.Button,
                onClickLabel = item.openLabel,
                onLongClickLabel = "More options",
                onLongClick = onOptions,
                onClick = onClick,
            )
            .heightIn(min = 64.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SavedPicture(item, Modifier.size(64.dp))
        Text(
            text = item.title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 10.dp, vertical = 8.dp),
        )
    }
}

/** One place the user saves from. Its cover is made of the newest files in it. */
@Composable
fun SourceBox(library: SourceLibrary, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .springClick(BoxShape, onClickLabel = "Open", onClick = onClick)
            .background(MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Cover(library.items, Modifier.fillMaxWidth().aspectRatio(1.2f))
        Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 14.dp)) {
            Text(
                text = library.name,
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = library.summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** One picture fills the cover, two share it, three make one large and two small, and four a square each. */
@Composable
private fun Cover(items: List<SavedMediaItem>, modifier: Modifier) {
    val columns = when (items.size) {
        1 -> listOf(items)
        2, 3 -> listOf(items.take(1), items.drop(1))
        else -> listOf(listOf(items[0], items[2]), listOf(items[1], items[3]))
    }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(GroupGap)) {
        columns.forEach { column ->
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(GroupGap)) {
                column.forEach { item -> SavedPicture(item, Modifier.weight(1f).fillMaxWidth()) }
            }
        }
    }
}

/** A large picture with its title below. */
@Composable
fun MediaCard(
    item: SavedMediaItem,
    detail: String,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
    ratio: Float = 1f,
) {
    Column(modifier) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(ratio)
                .springClick(BoxShape, onClickLabel = item.openLabel, onClick = onClick),
        ) {
            SavedPicture(item, Modifier.fillMaxSize(), iconSize = 40.dp, showDuration = true)
        }
        Row {
            Column(
                Modifier
                    .weight(1f)
                    .padding(start = 4.dp, top = 8.dp),
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = detail,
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
}

/** Cards side by side that scroll to the edge of the screen. [margin] is what the list around it keeps free. */
@Composable
fun MediaShelf(
    items: List<SavedMediaItem>,
    margin: Dp,
    onOpen: (SavedMediaItem) -> Unit,
    onOptions: (SavedMediaItem) -> Unit,
) {
    // Large text needs wider cards, or titles break inside words
    val cardWidth = 164.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)
    LazyRow(
        modifier = Modifier.layout { measurable, constraints ->
            val extra = margin.roundToPx()
            val width = constraints.maxWidth + 2 * extra
            val row = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
            layout(constraints.maxWidth, row.height) { row.place(-extra, 0) }
        },
        contentPadding = PaddingValues(horizontal = margin),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(items, key = { it.id }) { item ->
            MediaCard(item, item.source, { onOpen(item) }, { onOptions(item) }, Modifier.width(cardWidth))
        }
    }
}
