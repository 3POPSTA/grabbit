package com.grabbit.downloader.ui.components

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.grabbit.downloader.data.AppUpdate
import com.grabbit.downloader.data.UpdateState
import com.grabbit.downloader.data.UpdateStep
import com.grabbit.downloader.ui.theme.GrabbitThemeTokens

/** Offers a new version of the app, and shows how far it is while it is being fetched. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateSheet(
    update: AppUpdate,
    state: UpdateState,
    mayInstall: () -> Boolean,
    onInstall: () -> Unit,
    onStop: () -> Unit,
    onLater: () -> Unit,
) {
    val colors = GrabbitThemeTokens.colors
    val type = GrabbitThemeTokens.typography
    val context = LocalContext.current
    var needsPermission by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (mayInstall()) {
            needsPermission = false
            onInstall()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onLater,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = colors.surfaceContainerLowest,
        contentColor = colors.onSurface,
        tonalElevation = 0.dp,
    ) {
        SheetSystemBars()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                GrabbitLogo(size = 56.dp)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "Grabbit ${update.version} is here",
                        style = type.headlineMd,
                        color = colors.onSurface,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text("${update.sizeLabel} download", style = type.bodyMd, color = colors.onSurfaceVariant)
                }
            }
            if (update.notes.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    update.notes.forEach { note ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("•", style = type.bodyMd, color = colors.primary)
                            Text(note, style = type.bodyMd, color = colors.onSurface)
                        }
                    }
                }
            }
            Text(
                text = state.error ?: when {
                    needsPermission -> "Android needs your permission first. Turn on “Allow from this source” for Grabbit, then come back."
                    state.step == UpdateStep.INSTALLING -> "Installing. If Android asks, tap Update."
                    else -> "Your files and settings stay. Grabbit closes for a moment while the new version is installed."
                },
                style = type.bodyMd,
                color = if (state.error != null) colors.error else colors.onSurfaceVariant,
            )
            if (state.step == UpdateStep.DOWNLOADING) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LinearProgressIndicator(
                        progress = { state.percent / 100f },
                        color = colors.primary,
                        trackColor = colors.surfaceContainer,
                        drawStopIndicator = {},
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 8.dp)
                            .semantics { contentDescription = "Downloading the update" },
                    )
                    Text("Downloading (${state.percent}%)", style = type.bodySm, color = colors.onSurfaceVariant)
                }
            } else {
                SheetButton(
                    label = when {
                        needsPermission -> "Open settings"
                        state.error != null -> "Try again"
                        state.step == UpdateStep.INSTALLING -> "Install"
                        else -> "Update"
                    },
                    icon = Icons.Outlined.SystemUpdate,
                    onClick = {
                        if (mayInstall()) {
                            onInstall()
                        } else if (!needsPermission) {
                            needsPermission = true
                        } else {
                            val settings = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                            runCatching { permission.launch(settings) }
                        }
                    },
                )
            }
            TextButton(
                onClick = if (state.step == UpdateStep.DOWNLOADING) onStop else onLater,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text(
                    if (state.step == UpdateStep.DOWNLOADING) "Stop" else "Later",
                    style = type.labelLg,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}
