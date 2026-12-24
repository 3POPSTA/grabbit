package com.grabbit.downloader.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.grabbit.downloader.data.SavedMediaItem
import com.grabbit.downloader.data.VaultFilter
import com.grabbit.downloader.ui.GrabbitUiState
import com.grabbit.downloader.ui.components.FilterBar
import com.grabbit.downloader.ui.components.SavedMediaRow
import com.grabbit.downloader.ui.theme.GrabbitThemeTokens

@Composable
fun VaultScreen(
    uiState: GrabbitUiState,
    contentPadding: PaddingValues,
    onSearchChange: (String) -> Unit,
    onFilterSelected: (VaultFilter) -> Unit,
    onOpenPlayer: (SavedMediaItem) -> Unit,
    onOpenOptions: (SavedMediaItem) -> Unit,
    onGoToHome: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = GrabbitThemeTokens.colors
    val type = GrabbitThemeTokens.typography
    val focusManager = LocalFocusManager.current
    val visibleItems = uiState.filteredVaultItems
    var searchFocused by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(colors.surface),
        contentAlignment = Alignment.TopCenter,
    ) {
        val isWide = maxWidth >= 600.dp
        val horizontalPad = if (isWide) 28.dp else 16.dp

        LazyColumn(
            modifier = Modifier
                .widthIn(max = 880.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(
                start = horizontalPad,
                end = horizontalPad,
                top = contentPadding.calculateTopPadding() + 4.dp,
                bottom = contentPadding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "vault_header_and_filters") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Search Bar with full 48x48dp Clear target
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(colors.surfaceContainer)
                            .border(
                                width = 2.dp,
                                color = if (searchFocused) colors.primary else Color.Transparent,
                                shape = RoundedCornerShape(18.dp),
                            )
                            .padding(start = 16.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = null,
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                        Box(modifier = Modifier.weight(1f)) {
                            if (uiState.vaultSearchQuery.isEmpty()) {
                                Text(
                                    text = "Search",
                                    style = type.bodyMd,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                            BasicTextField(
                                value = uiState.vaultSearchQuery,
                                onValueChange = onSearchChange,
                                singleLine = true,
                                textStyle = type.bodyMd.copy(color = colors.onSurface),
                                cursorBrush = SolidColor(colors.primary),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics { contentDescription = "Search downloads" }
                                    .onFocusChanged { searchFocused = it.isFocused },
                            )
                        }
                        if (uiState.vaultSearchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { onSearchChange("") },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "Clear search",
                                    tint = colors.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }

                    FilterBar(
                        filters = VaultFilter.entries,
                        selected = uiState.vaultFilter,
                        onSelect = onFilterSelected,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
            }

            if (visibleItems.isEmpty()) {
                item(key = "vault_empty") {
                        Column(
                            modifier = Modifier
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
                                Icon(
                                    imageVector = Icons.Outlined.Download,
                                    contentDescription = null,
                                    tint = colors.primary,
                                    modifier = Modifier.size(36.dp),
                                )
                            }
                            Text(
                                text = if (uiState.appState.savedItems.isEmpty()) {
                                    "No downloads yet"
                                } else {
                                    "No matches"
                                },
                                style = type.headlineMd,
                                color = colors.onSurface,
                            )
                            if (uiState.appState.savedItems.isEmpty()) {
                                Button(
                                    onClick = onGoToHome,
                                    shape = RoundedCornerShape(18.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = colors.primary,
                                        contentColor = colors.onPrimary,
                                    ),
                                    modifier = Modifier.heightIn(min = 56.dp),
                                ) {
                                    Text("Paste a link", style = type.labelLg)
                                }
                            } else {
                                Button(
                                    onClick = {
                                        onSearchChange("")
                                        onFilterSelected(VaultFilter.ALL)
                                    },
                                    shape = RoundedCornerShape(18.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = colors.surfaceContainer,
                                        contentColor = colors.onSurface,
                                    ),
                                    modifier = Modifier.heightIn(min = 56.dp),
                                ) {
                                    Text("Show all", style = type.labelLg)
                                }
                            }
                        }
                }
            } else {
                // One column on phones, two on tablets and foldables
                items(visibleItems.chunked(if (isWide) 2 else 1), key = { it.first().id }) { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        rowItems.forEach { savedItem ->
                            SavedMediaRow(
                                item = savedItem,
                                onClick = { onOpenPlayer(savedItem) },
                                onMoreClick = { onOpenOptions(savedItem) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (isWide && rowItems.size == 1) Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
