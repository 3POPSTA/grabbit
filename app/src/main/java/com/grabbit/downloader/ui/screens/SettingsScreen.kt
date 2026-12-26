package com.grabbit.downloader.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.grabbit.downloader.data.AppSettings
import com.grabbit.downloader.data.AppUpdate
import com.grabbit.downloader.data.VideoQuality
import com.grabbit.downloader.ui.components.GrabbitSwitch
import com.grabbit.downloader.ui.theme.GrabbitThemeTokens

@Composable
fun SettingsScreen(
    settings: AppSettings,
    contentPadding: PaddingValues,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onOpenAbout: () -> Unit,
    update: AppUpdate?,
    onOpenUpdate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GrabbitThemeTokens.colors
    val type = GrabbitThemeTokens.typography
    val context = LocalContext.current
    var qualityMenuExpanded by remember { mutableStateOf(false) }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        onUpdateSettings { it.copy(notifyWhenSaved = granted) }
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
                top = contentPadding.calculateTopPadding() + 16.dp,
                bottom = contentPadding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            if (update != null) {
                item(key = "update") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 72.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .background(colors.primaryContainer)
                            .clickable(role = Role.Button, onClick = onOpenUpdate)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.SystemUpdate,
                            contentDescription = null,
                            tint = colors.onPrimaryContainer,
                            modifier = Modifier.size(24.dp),
                        )
                        Text(
                            text = "Update to ${update.version}",
                            style = type.titleMd,
                            color = colors.onPrimaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        Text(update.sizeLabel, style = type.bodySm, color = colors.onPrimaryContainer)
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                            contentDescription = null,
                            tint = colors.onPrimaryContainer,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }

            item(key = "saving_playback") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Saving & playback",
                        style = type.headlineMd,
                        color = colors.onSurface,
                        modifier = Modifier.semantics { heading() },
                    )

                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = colors.surfaceContainerLowest,
                        shadowElevation = 0.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column {
                            SettingsToggleRow(
                                title = "Save on Wi-Fi only",
                                icon = Icons.Outlined.Wifi,
                                checked = settings.wifiOnly,
                                onCheckedChange = { enabled ->
                                    onUpdateSettings { it.copy(wifiOnly = enabled) }
                                },
                            )
                            SettingsToggleRow(
                                title = "Auto-paste copied links",
                                icon = Icons.Outlined.ContentPaste,
                                checked = settings.autoPasteLinks,
                                onCheckedChange = { enabled ->
                                    onUpdateSettings { it.copy(autoPasteLinks = enabled) }
                                },
                            )
                            SettingsToggleRow(
                                title = "Keep music playing",
                                icon = Icons.Outlined.MusicNote,
                                checked = settings.keepMusicPlaying,
                                onCheckedChange = { enabled ->
                                    onUpdateSettings { it.copy(keepMusicPlaying = enabled) }
                                },
                            )

                            // Video quality dropdown row
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 64.dp)
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                SettingIcon(Icons.Outlined.HighQuality)
                                Text(
                                    text = "Default video quality",
                                    style = type.titleMd,
                                    color = colors.onSurface,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 16.dp),
                                )

                                Box {
                                    Row(
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(colors.surfaceContainer)
                                            .clickable { qualityMenuExpanded = true }
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = settings.videoQuality.label,
                                            style = type.labelSm,
                                            color = colors.onSurface,
                                        )
                                        Icon(
                                            imageVector = Icons.Outlined.KeyboardArrowDown,
                                            contentDescription = "Choose video quality",
                                            tint = colors.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }

                                    DropdownMenu(
                                        expanded = qualityMenuExpanded,
                                        onDismissRequest = { qualityMenuExpanded = false },
                                        containerColor = colors.surfaceContainerLowest,
                                    ) {
                                        VideoQuality.entries.forEach { option ->
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = option.label,
                                                        style = type.bodyMd,
                                                        color = if (option == settings.videoQuality) {
                                                            colors.primary
                                                        } else {
                                                            colors.onSurface
                                                        },
                                                    )
                                                },
                                                onClick = {
                                                    qualityMenuExpanded = false
                                                    onUpdateSettings { it.copy(videoQuality = option) }
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Alerts & appearance section
            item(key = "app_alerts") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Alerts & appearance",
                        style = type.headlineMd,
                        color = colors.onSurface,
                        modifier = Modifier.semantics { heading() },
                    )

                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = colors.surfaceContainerLowest,
                        shadowElevation = 0.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column {
                            SettingsToggleRow(
                                title = "Notify when saved",
                                icon = Icons.Outlined.Notifications,
                                checked = settings.notifyWhenSaved,
                                onCheckedChange = { enabled ->
                                    if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        val hasPermission = ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.POST_NOTIFICATIONS,
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (!hasPermission) {
                                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            return@SettingsToggleRow
                                        }
                                    }
                                    onUpdateSettings { it.copy(notifyWhenSaved = enabled) }
                                },
                            )
                            SettingsToggleRow(
                                title = "Dark mode",
                                icon = Icons.Outlined.DarkMode,
                                checked = settings.darkMode,
                                onCheckedChange = { enabled ->
                                    onUpdateSettings { it.copy(darkMode = enabled) }
                                },
                            )
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                SettingsToggleRow(
                                    title = "Match wallpaper colors",
                                    icon = Icons.Outlined.Palette,
                                    checked = settings.dynamicColor,
                                    onCheckedChange = { enabled ->
                                        onUpdateSettings { it.copy(dynamicColor = enabled) }
                                    },
                                )
                            }
                        }
                    }
                }
            }

            item(key = "about") {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = colors.surfaceContainerLowest,
                    shadowElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp)
                            .clickable(role = Role.Button, onClick = onOpenAbout)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        SettingIcon(Icons.Outlined.Info)
                        Text(
                            text = "About Grabbit",
                            style = type.titleMd,
                            color = colors.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Text(appVersion(), style = type.bodySm, color = colors.onSurfaceVariant)
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                            contentDescription = null,
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun SettingIcon(icon: ImageVector) {
    Icon(
        imageVector = icon,
        contentDescription = null,
        tint = GrabbitThemeTokens.colors.onSurfaceVariant,
        modifier = Modifier.size(24.dp),
    )
}

@Composable
private fun SettingsToggleRow(
    title: String,
    icon: ImageVector,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable { onCheckedChange(!checked) }
            .padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SettingIcon(icon)
        Text(
            text = title,
            style = GrabbitThemeTokens.typography.titleMd,
            color = GrabbitThemeTokens.colors.onSurface,
            modifier = Modifier.weight(1f),
        )
        GrabbitSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            label = title,
        )
    }
}
