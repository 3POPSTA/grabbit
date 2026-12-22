package com.grabbit.downloader.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.grabbit.downloader.data.SavedMediaItem
import com.grabbit.downloader.data.TransferItem
import com.grabbit.downloader.data.TransferStatus
import com.grabbit.downloader.ui.GrabbitUiState
import com.grabbit.downloader.ui.components.MediaThumbnail
import com.grabbit.downloader.ui.components.SavedMediaCard
import com.grabbit.downloader.ui.components.tint
import com.grabbit.downloader.ui.theme.GrabbitThemeTokens

@Composable
fun DownloadsScreen(
    uiState: GrabbitUiState,
    contentPadding: PaddingValues,
    onUrlChange: (String) -> Unit,
    onClearUrl: () -> Unit,
    onPasteClicked: (String?) -> Unit,
    onAutoPasteCheck: (String?) -> Unit,
    onSaveNowClicked: (String?) -> Unit,
    onTogglePauseResume: (String) -> Unit,
    onCancelTransfer: (String) -> Unit,
    onOpenPlayer: (SavedMediaItem) -> Unit,
    onOpenOptions: (SavedMediaItem) -> Unit,
    onViewAllDownloads: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = GrabbitThemeTokens.colors
    val type = GrabbitThemeTokens.typography
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val focusManager = LocalFocusManager.current
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val clip = runCatching { clipboard.getText()?.text }.getOrNull()
                onAutoPasteCheck(clip)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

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
                .widthIn(max = 720.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(
                start = horizontalPad,
                end = horizontalPad,
                top = contentPadding.calculateTopPadding() + 4.dp,
                bottom = contentPadding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            item(key = "save_card") {
                SaveLinkCard(
                    urlInput = uiState.urlInput,
                    onUrlChange = onUrlChange,
                    onClearUrl = onClearUrl,
                    onPasteClicked = {
                        val clip = runCatching { clipboard.getText()?.text }.getOrNull()
                        onPasteClicked(clip)
                    },
                    onSaveNowClicked = {
                        focusManager.clearFocus()
                        val clip = runCatching { clipboard.getText()?.text }.getOrNull()
                        onSaveNowClicked(clip)
                    },
                )
            }

            // Only present while something is downloading
            if (uiState.appState.activeTransfers.isNotEmpty()) {
                item(key = "saving_now_section") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SectionTitle("Grabbing now")
                        uiState.appState.activeTransfers.forEach { transfer ->
                            key(transfer.id) {
                                TransferCard(
                                    item = transfer,
                                    onTogglePauseResume = { onTogglePauseResume(transfer.id) },
                                    onCancel = { onCancelTransfer(transfer.id) },
                                )
                            }
                        }
                    }
                }
            }

            // Only present once something has been saved
            val recents = uiState.recentSavedItems
            if (recents.isNotEmpty()) {
                item(key = "recently_saved_section") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SectionTitle("Recent grabs")
                            TextButton(
                                onClick = onViewAllDownloads,
                                modifier = Modifier.heightIn(min = 48.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = "View all",
                                    style = type.labelLg,
                                    color = colors.primary,
                                )
                            }
                        }

                        // Cards run to the screen edge so it is clear the row scrolls
                        LazyRow(
                            modifier = Modifier.layout { measurable, constraints ->
                                val bleed = horizontalPad.roundToPx() * 2
                                val placeable = measurable.measure(
                                    constraints.copy(
                                        minWidth = constraints.maxWidth + bleed,
                                        maxWidth = constraints.maxWidth + bleed,
                                    ),
                                )
                                layout(constraints.maxWidth, placeable.height) {
                                    placeable.place(-bleed / 2, 0)
                                }
                            },
                            contentPadding = PaddingValues(horizontal = horizontalPad),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(recents, key = { it.id }) { savedItem ->
                                SavedMediaCard(
                                    item = savedItem,
                                    onClick = { onOpenPlayer(savedItem) },
                                    onMoreClick = { onOpenOptions(savedItem) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = GrabbitThemeTokens.typography.headlineMd,
        color = GrabbitThemeTokens.colors.onSurface,
        modifier = Modifier.semantics { heading() },
    )
}

@Composable
private fun SaveLinkCard(
    urlInput: String,
    onUrlChange: (String) -> Unit,
    onClearUrl: () -> Unit,
    onPasteClicked: () -> Unit,
    onSaveNowClicked: () -> Unit,
) {
    val colors = GrabbitThemeTokens.colors
    val type = GrabbitThemeTokens.typography
    var isFocused by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(colors.hero)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(colors.heroField)
                .border(
                    width = 2.dp,
                    color = if (isFocused) colors.primary else Color.Transparent,
                    shape = RoundedCornerShape(18.dp),
                )
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Link,
                contentDescription = null,
                tint = colors.onHeroFieldMuted,
                modifier = Modifier.size(24.dp),
            )
            Box(modifier = Modifier.weight(1f)) {
                if (urlInput.isEmpty()) {
                    Text(
                        text = "Paste a link",
                        style = type.bodyMd,
                        color = colors.onHeroFieldMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = urlInput,
                    onValueChange = onUrlChange,
                    singleLine = true,
                    textStyle = type.bodyMd.copy(color = colors.onHeroField),
                    cursorBrush = SolidColor(colors.primary),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go,
                    ),
                    keyboardActions = KeyboardActions(onGo = { onSaveNowClicked() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = "Link" }
                        .onFocusChanged { isFocused = it.isFocused },
                )
            }

            if (urlInput.isNotEmpty()) {
                IconButton(
                    onClick = onClearUrl,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Clear link",
                        tint = colors.onHeroFieldMuted,
                        modifier = Modifier.size(24.dp),
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceContainer)
                        .clickable(role = Role.Button, onClick = onPasteClicked)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentPaste,
                        contentDescription = null,
                        tint = colors.onSurface,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Paste",
                        style = type.labelSm,
                        color = colors.onSurface,
                        maxLines = 1,
                    )
                }
            }
        }

        Button(
            onClick = onSaveNowClicked,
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
            Icon(
                imageVector = Icons.Outlined.Download,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = "Grab it", style = type.labelLg)
        }
    }
}

@Composable
private fun TransferCard(
    item: TransferItem,
    onTogglePauseResume: () -> Unit,
    onCancel: () -> Unit,
) {
    val colors = GrabbitThemeTokens.colors
    val type = GrabbitThemeTokens.typography
    val isActive = item.status == TransferStatus.ACTIVE
    val isFailed = item.status == TransferStatus.FAILED
    val animatedProgress by animateFloatAsState(
        targetValue = (item.progressPercent.coerceIn(0, 100)) / 100f,
        animationSpec = tween(durationMillis = 140),
        label = "transferProgress",
    )
    val statusColor = when {
        isFailed -> colors.error
        isActive -> colors.primary
        else -> colors.tertiary
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(colors.surfaceContainerLowest)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MediaThumbnail(
                id = item.id,
                title = item.title,
                category = item.category,
                localFilePath = item.localFilePath,
                thumbnailPath = item.thumbnailPath,
                thumbnailUrl = item.thumbnailUrl,
                sourceUrl = item.sourceUrl,
                size = 54.dp,
                width = 96.dp,
                height = 54.dp,
                cornerRadius = 12.dp,
                iconSize = 24.dp,
                fallbackIconTint = item.category.tint,
            )
            Text(
                text = item.title,
                style = type.titleMd,
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TransferAction(
                    icon = if (isActive) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    description = if (isActive) "Pause" else "Resume",
                    container = if (isActive) colors.surfaceContainer else colors.primary,
                    content = if (isActive) colors.onSurface else colors.onPrimary,
                    onClick = onTogglePauseResume,
                )
                TransferAction(
                    icon = Icons.Outlined.Close,
                    description = "Cancel",
                    container = colors.surfaceContainer,
                    content = colors.onSurface,
                    onClick = onCancel,
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(CircleShape)
                .background(colors.surfaceContainer)
                .semantics {
                    progressBarRangeInfo = ProgressBarRangeInfo(item.progressPercent.coerceIn(0, 100) / 100f, 0f..1f)
                },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animatedProgress.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(statusColor),
            )
        }

        Text(
            text = item.friendlyStatusText(),
            style = type.monoSm,
            color = statusColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TransferAction(
    icon: ImageVector,
    description: String,
    container: Color,
    content: Color,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        colors = IconButtonDefaults.iconButtonColors(containerColor = container, contentColor = content),
        modifier = Modifier.size(48.dp),
    ) {
        Icon(imageVector = icon, contentDescription = description, modifier = Modifier.size(24.dp))
    }
}
