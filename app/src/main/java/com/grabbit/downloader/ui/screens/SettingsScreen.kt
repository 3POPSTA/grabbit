package com.grabbit.downloader.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.grabbit.downloader.data.AppSettings
import com.grabbit.downloader.data.AppUpdate
import com.grabbit.downloader.data.ThemeMode
import com.grabbit.downloader.data.VideoQuality
import com.grabbit.downloader.ui.components.Choice
import com.grabbit.downloader.ui.components.ChoiceRow
import com.grabbit.downloader.ui.components.GrabbitLogo
import com.grabbit.downloader.ui.components.GroupGap
import com.grabbit.downloader.ui.components.GroupItem
import com.grabbit.downloader.ui.components.ScreenTitle
import com.grabbit.downloader.ui.components.SectionTitle
import com.grabbit.downloader.ui.components.TonalIcon
import com.grabbit.downloader.ui.theme.LocalThemeReveal
import com.grabbit.downloader.ui.theme.MorphBlob
import com.grabbit.downloader.ui.theme.Sym
import com.grabbit.downloader.ui.theme.pressable

/** [logo] ties the logo in the last row to the one on the About page. */
@Composable
fun SettingsScreen(
    settings: AppSettings,
    contentPadding: PaddingValues,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onOpenAbout: () -> Unit,
    update: AppUpdate?,
    onOpenUpdate: () -> Unit,
    logo: Modifier,
) {
    val context = LocalContext.current
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        onUpdateSettings { it.copy(notifyWhenSaved = granted) }
    }
    val setNotify: (Boolean) -> Unit = { on ->
        val mustAsk = on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (mustAsk) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            onUpdateSettings { it.copy(notifyWhenSaved = on) }
        }
    }

    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = contentPadding) {
        item(key = "title") { ScreenTitle("Settings") }
        if (update != null) item(key = "update") { UpdateRow(update, onOpenUpdate) }

        item(key = "saving") {
            Section("Saving & playback") {
                ToggleRow(0, 5, "Save on Wi-Fi only", Sym.Wifi, settings.wifiOnly) { on -> onUpdateSettings { it.copy(wifiOnly = on) } }
                GroupItem(index = 1, count = 5) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        RowTitle("Default video quality", Sym.HighQuality)
                        ChoiceRow(
                            VideoQuality.entries.map { quality ->
                                Choice(quality.label, quality == settings.videoQuality) { onUpdateSettings { it.copy(videoQuality = quality) } }
                            },
                        )
                    }
                }
                ToggleRow(2, 5, "Auto-paste copied links", Sym.Paste, settings.autoPasteLinks) { on ->
                    onUpdateSettings { it.copy(autoPasteLinks = on) }
                }
                ToggleRow(3, 5, "Notify when saved", Sym.Notifications, settings.notifyWhenSaved, setNotify)
                ToggleRow(4, 5, "Keep music playing", Sym.MusicNote, settings.keepMusicPlaying) { on ->
                    onUpdateSettings { it.copy(keepMusicPlaying = on) }
                }
            }
        }

        item(key = "appearance") {
            // Wallpaper colors came with Android 12
            val count = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 2 else 1
            Section("Appearance") {
                GroupItem(index = 0, count = count) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        RowTitle("Theme", Sym.Palette)
                        ThemePicker(settings.themeMode) { mode ->
                            // An older version of the app only knows light and dark
                            onUpdateSettings { it.copy(theme = mode, darkMode = mode != ThemeMode.LIGHT) }
                        }
                    }
                }
                if (count == 2) {
                    ToggleRow(1, count, "Match wallpaper colors", Sym.Wallpaper, settings.dynamicColor) { on ->
                        onUpdateSettings { it.copy(dynamicColor = on) }
                    }
                }
            }
        }

        item(key = "about") {
            GroupItem(index = 0, count = 1, modifier = Modifier.padding(top = 24.dp), onClick = onOpenAbout) {
                GrabbitLogo(logo, size = 40.dp)
                Text("About Grabbit", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(appVersion(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(Sym.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun UpdateRow(update: AppUpdate, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    GroupItem(index = 0, count = 1, color = scheme.tertiaryContainer, onClick = onClick) {
        MorphBlob(MaterialShapes.Sunny, scheme.tertiary) {
            Icon(Sym.Update, contentDescription = null, tint = scheme.onTertiary, modifier = Modifier.size(22.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Update to ${update.version}",
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = scheme.onTertiaryContainer,
            )
            Text(update.sizeLabel, style = MaterialTheme.typography.bodySmall, color = scheme.onTertiaryContainer)
        }
        Icon(Sym.ChevronRight, contentDescription = null, tint = scheme.onTertiaryContainer)
    }
}

@Composable
internal fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
        SectionTitle(title, Modifier.padding(top = 24.dp, bottom = 10.dp))
        content()
    }
}

@Composable
private fun RowTitle(title: String, icon: ImageVector) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        TonalIcon(icon)
        Text(title, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun ToggleRow(index: Int, count: Int, title: String, icon: ImageVector, checked: Boolean, onChange: (Boolean) -> Unit) {
    GroupItem(index, count, checked = checked, role = Role.Switch, onClick = { onChange(!checked) }) {
        TonalIcon(icon)
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}

private val ThemeMode.label: String
    get() = when (this) {
        ThemeMode.LIGHT -> "Light"
        ThemeMode.DUSK -> "Dusk"
        ThemeMode.DARK -> "Dark"
        ThemeMode.BLACK -> "Black"
    }

private val ThemeMode.icon: ImageVector
    get() = when (this) {
        ThemeMode.LIGHT -> Sym.LightMode
        ThemeMode.DUSK -> Sym.Dusk
        ThemeMode.DARK -> Sym.DarkMode
        ThemeMode.BLACK -> Sym.Contrast
    }

@Composable
private fun ThemePicker(selected: ThemeMode, onSelect: (ThemeMode) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ThemeMode.entries.forEach { mode -> ThemeTile(mode, mode == selected, Modifier.weight(1f)) { onSelect(mode) } }
    }
}

@Composable
private fun ThemeTile(mode: ThemeMode, selected: Boolean, modifier: Modifier, onSelect: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val reveal = LocalThemeReveal.current
    val source = remember { MutableInteractionSource() }
    var center by remember { mutableStateOf(Offset.Zero) }
    val corner by animateDpAsState(
        targetValue = if (selected) 36.dp else 20.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "corner",
    )
    val container by animateColorAsState(
        targetValue = if (selected) scheme.primary else scheme.surfaceContainerHighest,
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "tile",
    )
    val content = if (selected) scheme.onPrimary else scheme.onSurfaceVariant
    Column(
        modifier = modifier
            .heightIn(min = 76.dp)
            .onGloballyPositioned { center = it.boundsInWindow().center }
            .pressable(source, RoundedCornerShape(corner.coerceAtLeast(0.dp)))
            .background(container)
            .selectable(selected, source, ripple(), role = Role.RadioButton) { if (!selected) reveal(center, onSelect) }
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        Icon(mode.icon, contentDescription = null, tint = content, modifier = Modifier.size(24.dp))
        Text(
            text = mode.label,
            style = if (selected) MaterialTheme.typography.labelLargeEmphasized else MaterialTheme.typography.labelLarge,
            color = content,
            maxLines = 1,
        )
    }
}
