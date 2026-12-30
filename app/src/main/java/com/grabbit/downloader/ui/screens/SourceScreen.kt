package com.grabbit.downloader.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.grabbit.downloader.data.SavedMediaItem
import com.grabbit.downloader.data.SourceLibrary
import com.grabbit.downloader.data.VaultFilter
import com.grabbit.downloader.ui.components.Choice
import com.grabbit.downloader.ui.components.ChoiceRow
import com.grabbit.downloader.ui.components.MediaCard
import com.grabbit.downloader.ui.components.ScreenTitle
import com.grabbit.downloader.ui.theme.Sym
import com.grabbit.downloader.ui.theme.reveal

/** Everything that was saved from one place. Opened from its box on the first tab. */
@Composable
fun SourceScreen(
    library: SourceLibrary,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenPlayer: (SavedMediaItem, List<SavedMediaItem>) -> Unit,
    onOpenOptions: (SavedMediaItem) -> Unit,
) {
    var chosen by rememberSaveable { mutableStateOf(VaultFilter.ALL) }
    val filters = remember(library) { library.filters }
    // The last file of a kind may have been deleted
    val filter = if (chosen in filters) chosen else VaultFilter.ALL
    val items = remember(library, filter) { library.items.filter { filter.matches(it.category) } }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(152.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "title", span = { GridItemSpan(maxLineSpan) }) {
            ScreenTitle(
                title = library.name,
                leading = {
                    FilledTonalIconButton(onClick = onBack, shapes = IconButtonDefaults.shapes(), modifier = Modifier.size(48.dp)) {
                        Icon(Sym.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        }
        if (filters.isNotEmpty()) {
            item(key = "filters", span = { GridItemSpan(maxLineSpan) }) {
                ChoiceRow(filters.map { Choice(it.label, it == filter) { chosen = it } }, Modifier.padding(bottom = 4.dp))
            }
        }
        itemsIndexed(items, key = { _, item -> item.id }, contentType = { _, _ -> "saved" }) { index, item ->
            MediaCard(
                item = item,
                detail = listOf(item.sizeLabel, item.dateLabel).filter { it.isNotBlank() }.joinToString(" • "),
                onClick = { onOpenPlayer(item, items) },
                onMoreClick = { onOpenOptions(item) },
                modifier = Modifier
                    .animateItem()
                    .reveal(index),
                ratio = 0.8f,
            )
        }
    }
}
