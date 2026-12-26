package com.grabbit.downloader.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.grabbit.downloader.data.MediaCategory
import com.grabbit.downloader.data.SavedMediaItem
import com.grabbit.downloader.data.formatDuration
import com.grabbit.downloader.ui.theme.Sym

private class MenuAction(val icon: ImageVector, val label: String, val onClick: () -> Unit)

@Composable
private fun Menu(actions: List<MenuAction>) {
    Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
        actions.forEachIndexed { index, action ->
            GroupItem(
                index = index,
                count = actions.size,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                onClick = action.onClick,
            ) {
                TonalIcon(action.icon)
                Text(action.label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** Apart from the other actions, and it asks once more before anything is gone. */
@Composable
private fun DeleteRow(itemId: String, onDelete: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    var sure by remember(itemId) { mutableStateOf(false) }
    GroupItem(
        index = 0,
        count = 1,
        color = if (sure) scheme.errorContainer else scheme.surfaceContainerHigh,
        onClick = { if (sure) onDelete() else sure = true },
    ) {
        TonalIcon(Sym.Delete, if (sure) scheme.error else scheme.errorContainer)
        Text(
            text = if (sure) "Tap again to delete" else "Delete",
            style = MaterialTheme.typography.titleMedium,
            color = if (sure) scheme.onErrorContainer else scheme.error,
        )
    }
}

@Composable
fun MediaOptionsSheet(
    item: SavedMediaItem,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onShare: () -> Unit,
    onRename: () -> Unit,
    onDetails: () -> Unit,
    onDelete: () -> Unit,
) {
    GrabbitSheet(onDismiss) { close ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SavedArtwork(item, width = 104.dp, height = 64.dp)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = "${item.formatLabel} • ${item.sizeLabel}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val isImage = item.category == MediaCategory.IMAGE
        Menu(
            listOf(
                MenuAction(if (isImage) Sym.Image else Sym.Play, if (isImage) "Open" else "Play") { close(onPlay) },
                MenuAction(Sym.Share, "Share") { close(onShare) },
                MenuAction(Sym.Edit, "Rename") { close(onRename) },
                MenuAction(Sym.Info, "Details") { close(onDetails) },
            ),
        )
        DeleteRow(item.id) { close(onDelete) }
    }
}

private val PlayerSpeeds = listOf(0.25f, 0.5f, 1f, 1.5f, 2f)

private fun speedLabel(speed: Float): String = "${speed.toString().removeSuffix(".0")}×"

/** The player's 3-dots menu. An action that is null does not apply to this file and is left out. */
@Composable
fun PlayerOptionsSheet(
    item: SavedMediaItem,
    speed: Float,
    autoScroll: Boolean,
    onSpeedChange: (Float) -> Unit,
    onAutoScrollChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onShare: (() -> Unit)?,
    onDetails: (() -> Unit)?,
    onDelete: (() -> Unit)?,
) {
    val color = MaterialTheme.colorScheme.surfaceContainerHigh
    val hasSpeed = item.category != MediaCategory.IMAGE
    GrabbitSheet(onDismiss) { close ->
        Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
            val count = if (hasSpeed) 2 else 1
            if (hasSpeed) {
                GroupItem(index = 0, count = count, color = color) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            TonalIcon(Sym.Speed)
                            Text("Speed", style = MaterialTheme.typography.titleMedium)
                        }
                        ChoiceRow(PlayerSpeeds.map { option -> Choice(speedLabel(option), option == speed) { onSpeedChange(option) } })
                    }
                }
            }
            GroupItem(
                index = count - 1,
                count = count,
                color = color,
                checked = autoScroll,
                role = Role.Switch,
                onClick = { onAutoScrollChange(!autoScroll) },
            ) {
                TonalIcon(Sym.SwipeVertical)
                Text("Auto scroll", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Switch(checked = autoScroll, onCheckedChange = null)
            }
        }
        val actions = listOfNotNull(
            onShare?.let { MenuAction(Sym.Share, "Share") { close(it) } },
            onDetails?.let { MenuAction(Sym.Info, "Details") { close(it) } },
        )
        if (actions.isNotEmpty()) Menu(actions)
        if (onDelete != null) DeleteRow(item.id) { close(onDelete) }
    }
}

@Composable
fun RenameSheet(item: SavedMediaItem, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var draft by remember(item.id) { mutableStateOf(item.title) }
    GrabbitSheet(onDismiss) { close ->
        val save = { if (draft.isNotBlank()) close { onConfirm(draft) } }
        SheetTitle("Rename", Sym.Edit)
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            label = { Text("Name") },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            textStyle = MaterialTheme.typography.bodyLarge,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }),
            modifier = Modifier.fillMaxWidth(),
        )
        CtaButton("Save", onClick = save, enabled = draft.isNotBlank(), modifier = Modifier.fillMaxWidth())
    }
}

@Composable
fun DetailsSheet(item: SavedMediaItem, onDismiss: () -> Unit) {
    val rows = buildList {
        add("Name" to item.title)
        add("Type" to "${item.category.label}, ${item.formatLabel}")
        add("Size" to item.sizeLabel)
        if (item.resolution.isNotBlank()) add("Resolution" to item.resolution)
        if (item.durationSeconds > 0) add("Length" to formatDuration(item.durationSeconds))
        add("Saved" to item.dateLabel)
        if (item.platform.isNotBlank() && item.platform != "Web") add("From" to item.platform)
        // A saved status did not come from a link
        if (!item.sourceUrl.startsWith("whatsapp:")) add("Link" to item.sourceUrl)
    }
    GrabbitSheet(onDismiss) {
        SheetTitle("Details", Sym.Info)
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
                rows.forEachIndexed { index, (label, value) ->
                    GroupItem(index, rows.size, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(value, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        }
    }
}
