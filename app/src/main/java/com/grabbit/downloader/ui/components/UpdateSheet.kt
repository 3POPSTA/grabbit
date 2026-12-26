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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.grabbit.downloader.ui.theme.Sym
import com.grabbit.downloader.ui.theme.tabular

/** Offers a new version of the app, and shows how far it is while it is being fetched. */
@Composable
fun UpdateSheet(
    update: AppUpdate,
    state: UpdateState,
    mayInstall: () -> Boolean,
    onInstall: () -> Unit,
    onStop: () -> Unit,
    onLater: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val context = LocalContext.current
    var needsPermission by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (mayInstall()) {
            needsPermission = false
            onInstall()
        }
    }
    val downloading = state.step == UpdateStep.DOWNLOADING

    GrabbitSheet(onLater) { close ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            GrabbitLogo(size = 56.dp)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Grabbit ${update.version} is here",
                    style = type.headlineSmallEmphasized,
                    modifier = Modifier.semantics { heading() },
                )
                Text("${update.sizeLabel} download", style = type.bodyMedium, color = scheme.onSurfaceVariant)
            }
        }
        if (update.notes.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
                update.notes.forEachIndexed { index, note ->
                    GroupItem(index, update.notes.size, color = scheme.surfaceContainerHigh) {
                        Text(note, style = type.bodyLarge)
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
            style = type.bodyMedium,
            color = if (state.error != null) scheme.error else scheme.onSurfaceVariant,
        )
        if (downloading) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LinearWavyProgressIndicator(
                    progress = { state.percent / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = "Downloading the update" },
                )
                Text("Downloading (${state.percent}%)", style = type.bodyMedium.tabular(), color = scheme.onSurfaceVariant)
            }
        } else {
            CtaButton(
                label = when {
                    needsPermission -> "Open settings"
                    state.error != null -> "Try again"
                    state.step == UpdateStep.INSTALLING -> "Install"
                    else -> "Update"
                },
                icon = Sym.Update,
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
                modifier = Modifier.fillMaxWidth(),
            )
        }
        TextButton(
            onClick = { if (downloading) onStop() else close(onLater) },
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        ) {
            Text(if (downloading) "Stop" else "Later")
        }
    }
}
