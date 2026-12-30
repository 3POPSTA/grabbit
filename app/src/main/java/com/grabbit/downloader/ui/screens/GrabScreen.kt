package com.grabbit.downloader.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.grabbit.downloader.data.SavedMediaItem
import com.grabbit.downloader.data.SourceLibrary
import com.grabbit.downloader.data.TransferItem
import com.grabbit.downloader.data.TransferStatus
import com.grabbit.downloader.data.newestMusic
import com.grabbit.downloader.data.pickedFor
import com.grabbit.downloader.ui.GrabbitUiState
import com.grabbit.downloader.ui.components.CtaButton
import com.grabbit.downloader.ui.components.EmptyState
import com.grabbit.downloader.ui.components.GrabbitLogo
import com.grabbit.downloader.ui.components.GroupGap
import com.grabbit.downloader.ui.components.GroupItem
import com.grabbit.downloader.ui.components.MediaShelf
import com.grabbit.downloader.ui.components.PillField
import com.grabbit.downloader.ui.components.RecentTile
import com.grabbit.downloader.ui.components.ScreenTitle
import com.grabbit.downloader.ui.components.SectionTitle
import com.grabbit.downloader.ui.components.SourceBox
import com.grabbit.downloader.ui.components.TransferArtwork
import com.grabbit.downloader.ui.theme.LocalCalm
import com.grabbit.downloader.ui.theme.Sym
import com.grabbit.downloader.ui.theme.tabular
import java.time.LocalDate

/** Paste a link, watch it download, and find something to play again. */
@Composable
fun GrabScreen(
    uiState: GrabbitUiState,
    libraries: List<SourceLibrary>,
    contentPadding: PaddingValues,
    boxesPerRow: Int,
    onUrlChange: (String) -> Unit,
    onClearUrl: () -> Unit,
    onPaste: (String?) -> Unit,
    onAutoPasteCheck: (String?) -> Unit,
    onGrab: (String?) -> Unit,
    onTogglePauseResume: (String) -> Unit,
    onCancelTransfer: (String) -> Unit,
    onOpenPlayer: (SavedMediaItem, List<SavedMediaItem>?) -> Unit,
    onOpenOptions: (SavedMediaItem) -> Unit,
    onOpenSource: (String) -> Unit,
    onViewAll: () -> Unit,
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val copied = { runCatching { clipboard.getText()?.text }.getOrNull() }
    val focusManager = LocalFocusManager.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val autoPaste by rememberUpdatedState { onAutoPasteCheck(copied()) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) autoPaste() }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val transfers = uiState.appState.activeTransfers
    val saved = uiState.appState.savedItems
    val recents = remember(saved) { uiState.recentSavedItems }
    val today = LocalDate.now().toEpochDay()
    val earlier = remember(saved, today) { saved.pickedFor(today, recents) }
    val music = remember(saved) { saved.newestMusic() }
    val boxes = remember(libraries, boxesPerRow) { libraries.chunked(boxesPerRow) }
    val margin = contentPadding.calculateStartPadding(LocalLayoutDirection.current)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(GroupGap),
    ) {
        item(key = "title") {
            ScreenTitle("Grabbit", leading = { GrabbitLogo() }, trailing = uiState.freeStorageLabel)
        }
        item(key = "link") {
            LinkCard(
                url = uiState.urlInput,
                onUrlChange = onUrlChange,
                onClear = onClearUrl,
                onPaste = { onPaste(copied()) },
                onGrab = {
                    focusManager.clearFocus()
                    onGrab(copied())
                },
            )
        }

        // Always right below the link, where a download that starts or ends cannot push it around
        if (recents.isNotEmpty()) {
            item(key = "recents") {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 16.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SectionTitle("Recent grabs", Modifier.weight(1f))
                        TextButton(onClick = onViewAll, shapes = ButtonDefaults.shapes(), modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("View all")
                        }
                    }
                    // Large text needs the whole width
                    Tiles(recents, if (recents.size == 1 || LocalDensity.current.fontScale > 1.4f) 1 else 2, gap = 8.dp) { item, modifier ->
                        RecentTile(item, { onOpenPlayer(item, null) }, { onOpenOptions(item) }, modifier)
                    }
                }
            }
        }

        if (transfers.isNotEmpty()) {
            item(key = "transfers") { SectionTitle("Grabbing now", Modifier.padding(top = 32.dp, bottom = 12.dp)) }
            itemsIndexed(transfers, key = { _, item -> item.id }, contentType = { _, _ -> "transfer" }) { index, transfer ->
                TransferRow(
                    item = transfer,
                    index = index,
                    count = transfers.size,
                    onTogglePauseResume = { onTogglePauseResume(transfer.id) },
                    onCancel = { onCancelTransfer(transfer.id) },
                    modifier = Modifier.animateItem(),
                )
            }
        }

        if (libraries.isNotEmpty()) {
            item(key = "sources") { SectionTitle("Your platforms", SectionSpace) }
            // Row by row: each box has up to four pictures, and those further down need not load yet
            itemsIndexed(boxes, key = { index, _ -> "sources $index" }, contentType = { _, _ -> "sources" }) { index, row ->
                TileRow(row, boxesPerRow, gap = 12.dp, Modifier.padding(top = if (index == 0) 0.dp else 12.dp - GroupGap)) { library, modifier ->
                    SourceBox(library, { onOpenSource(library.name) }, modifier)
                }
            }
        }
        shelf("Grabbed earlier", earlier, margin, onOpenPlayer, onOpenOptions)
        shelf("Your music", music, margin, onOpenPlayer, onOpenOptions)

        if (transfers.isEmpty() && recents.isEmpty()) {
            item(key = "empty") {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    EmptyState(
                        icon = Sym.Share,
                        title = "Share a link to Grabbit",
                        text = "In any app, tap Share and choose Grabbit. Or copy a link and paste it here.",
                    )
                }
            }
        }
    }
}

private val SectionSpace = Modifier.padding(top = 32.dp, bottom = 12.dp)

/** Rows of equal tiles. Few enough to stand in one item of the list. */
@Composable
private fun <T> Tiles(items: List<T>, columns: Int, gap: Dp, tile: @Composable (T, Modifier) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
        items.chunked(columns).forEach { row -> TileRow(row, columns, gap, tile = tile) }
    }
}

@Composable
private fun <T> TileRow(row: List<T>, columns: Int, gap: Dp, modifier: Modifier = Modifier, tile: @Composable (T, Modifier) -> Unit) {
    Row(modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(gap)) {
        row.forEach { tile(it, Modifier.weight(1f).fillMaxHeight()) }
        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
    }
}

private fun LazyListScope.shelf(
    title: String,
    items: List<SavedMediaItem>,
    margin: Dp,
    onOpenPlayer: (SavedMediaItem, List<SavedMediaItem>?) -> Unit,
    onOpenOptions: (SavedMediaItem) -> Unit,
) {
    if (items.isEmpty()) return
    item(key = title) {
        Column {
            SectionTitle(title, SectionSpace)
            MediaShelf(items, margin, { onOpenPlayer(it, items) }, onOpenOptions)
        }
    }
}

@Composable
private fun LinkCard(
    url: String,
    onUrlChange: (String) -> Unit,
    onClear: () -> Unit,
    onPaste: () -> Unit,
    onGrab: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(scheme.surfaceContainer, RoundedCornerShape(36.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PillField(
            value = url,
            onValueChange = onUrlChange,
            placeholder = "Paste a link",
            label = "Link",
            icon = Sym.Link,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { onGrab() }),
            onClear = onClear,
            container = scheme.surfaceContainerHighest,
            whenEmpty = {
                FilledTonalIconButton(onClick = onPaste, shapes = IconButtonDefaults.shapes(), modifier = Modifier.size(48.dp)) {
                    Icon(Sym.Paste, contentDescription = "Paste")
                }
            },
        )
        CtaButton("Grab it", onGrab, Modifier.fillMaxWidth(), icon = Sym.Download)
    }
}

@Composable
private fun TransferRow(
    item: TransferItem,
    index: Int,
    count: Int,
    onTogglePauseResume: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val active = item.status == TransferStatus.ACTIVE
    val failed = item.status == TransferStatus.FAILED
    val progress by animateFloatAsState(
        targetValue = item.progressPercent.coerceIn(0, 100) / 100f,
        animationSpec = MaterialTheme.motionScheme.slowEffectsSpec(),
        label = "progress",
    )
    // Waves only while something is really coming in
    val waves = active && !LocalCalm.current
    GroupItem(index, count, modifier, padding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 8.dp)) {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TransferArtwork(item, size = 56.dp)
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        text = item.statusText,
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = if (failed) scheme.error else scheme.onSurfaceVariant,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LinearWavyProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    color = if (failed) scheme.error else scheme.primary,
                    trackColor = scheme.surfaceContainerHighest,
                    amplitude = { if (waves) 1f else 0f },
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 4.dp)
                        .semantics { contentDescription = item.title },
                )
                val shapes = IconButtonDefaults.shapes()
                if (active) {
                    FilledTonalIconButton(onClick = onTogglePauseResume, shapes = shapes, modifier = Modifier.size(48.dp)) {
                        Icon(Sym.Pause, contentDescription = "Pause")
                    }
                } else {
                    FilledIconButton(onClick = onTogglePauseResume, shapes = shapes, modifier = Modifier.size(48.dp)) {
                        Icon(if (failed) Sym.Refresh else Sym.Play, contentDescription = if (failed) "Try again" else "Resume")
                    }
                }
                FilledTonalIconButton(onClick = onCancel, shapes = shapes, modifier = Modifier.size(48.dp)) {
                    Icon(Sym.Close, contentDescription = "Cancel")
                }
            }
        }
    }
}
