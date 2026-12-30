package com.grabbit.downloader.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.grabbit.downloader.data.SavedMediaItem
import com.grabbit.downloader.data.VaultFilter
import com.grabbit.downloader.ui.GrabbitUiState
import com.grabbit.downloader.ui.components.Choice
import com.grabbit.downloader.ui.components.ChoiceRow
import com.grabbit.downloader.ui.components.CtaButton
import com.grabbit.downloader.ui.components.EmptyState
import com.grabbit.downloader.ui.components.GroupGap
import com.grabbit.downloader.ui.components.PillField
import com.grabbit.downloader.ui.components.SavedMediaRow
import com.grabbit.downloader.ui.components.ScreenTitle
import com.grabbit.downloader.ui.theme.Sym
import com.grabbit.downloader.ui.theme.reveal

/** Everything that was saved. [columns] is 2 where there is room for it. */
@Composable
fun VaultScreen(
    uiState: GrabbitUiState,
    contentPadding: PaddingValues,
    columns: Int,
    onSearchChange: (String) -> Unit,
    onFilterSelected: (VaultFilter) -> Unit,
    onOpenPlayer: (SavedMediaItem) -> Unit,
    onOpenOptions: (SavedMediaItem) -> Unit,
    onGoToGrab: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val nothingSaved = uiState.appState.savedItems.isEmpty()
    val rows = remember(uiState.appState.savedItems, uiState.vaultSearchQuery, uiState.vaultFilter, columns) {
        uiState.filteredVaultItems.chunked(columns)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(GroupGap),
    ) {
        item(key = "title") { ScreenTitle("Downloads") }
        // There is nothing to search or filter before the first download
        if (!nothingSaved) {
            item(key = "search") {
                Column(Modifier.padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    PillField(
                        value = uiState.vaultSearchQuery,
                        onValueChange = onSearchChange,
                        placeholder = "Search",
                        label = "Search",
                        icon = Sym.Search,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                        onClear = { onSearchChange("") },
                    )
                    ChoiceRow(VaultFilter.entries.map { Choice(it.label, it == uiState.vaultFilter) { onFilterSelected(it) } })
                }
            }
        }
        if (rows.isEmpty()) {
            item(key = "empty") {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (nothingSaved) {
                        EmptyState(Sym.Downloads, "No downloads yet") { CtaButton("Paste a link", onGoToGrab, icon = Sym.Link) }
                    } else {
                        EmptyState(Sym.Search, "No matches") {
                            CtaButton(
                                label = "Show all",
                                onClick = {
                                    onSearchChange("")
                                    onFilterSelected(VaultFilter.ALL)
                                },
                                tonal = true,
                            )
                        }
                    }
                }
            }
        }
        itemsIndexed(rows, key = { _, row -> row.first().id }, contentType = { _, _ -> "saved" }) { index, row ->
            Row(
                modifier = Modifier
                    .animateItem()
                    .reveal(index),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                row.forEachIndexed { column, item ->
                    SavedMediaRow(
                        item = item,
                        index = index,
                        // A last row that is not full leaves the other columns one shorter
                        count = if (rows.last().size > column) rows.size else rows.size - 1,
                        onClick = { onOpenPlayer(item) },
                        onMoreClick = { onOpenOptions(item) },
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
