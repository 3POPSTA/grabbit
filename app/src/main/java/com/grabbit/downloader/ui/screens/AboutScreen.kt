package com.grabbit.downloader.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.grabbit.downloader.ui.components.GrabbitLogo
import com.grabbit.downloader.ui.theme.GrabbitThemeTokens

private const val PROJECT = "https://github.com/3POPSTA/grabbit"

private class Software(val name: String, val licence: String, val url: String)

/** Everything that ships inside the app and asks to be named. */
private val Included = listOf(
    Software("yt-dlp", "Unlicense", "https://github.com/yt-dlp/yt-dlp"),
    Software("FFmpeg", "GPL 3.0", "https://ffmpeg.org"),
    Software("Python", "PSF License", "https://www.python.org"),
    Software("QuickJS", "MIT", "https://bellard.org/quickjs/"),
    Software("youtubedl-android", "GPL 3.0", "https://github.com/JunkFood02/youtubedl-android"),
    Software("Jetpack Compose and Media3", "Apache 2.0", "https://developer.android.com/jetpack/androidx"),
    Software("Archivo, Public Sans and JetBrains Mono fonts", "OFL 1.1", "https://openfontlicense.org"),
)

/** Version, links, privacy and licences. Opened from Settings. */
@Composable
fun AboutScreen(onOpenLink: (String) -> Unit, onCheckForUpdate: () -> Unit, modifier: Modifier = Modifier) {
    val colors = GrabbitThemeTokens.colors
    val type = GrabbitThemeTokens.typography
    val version = appVersion()

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(colors.surface),
        contentAlignment = Alignment.TopCenter,
    ) {
        val horizontalPad = if (maxWidth >= 600.dp) 28.dp else 16.dp
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(start = horizontalPad, end = horizontalPad, top = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            item(key = "app") {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        GrabbitLogo(size = 72.dp)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Grabbit", style = type.headlineMd, color = colors.onSurface)
                            Text("Version $version", style = type.bodyMd, color = colors.onSurfaceVariant)
                            Text("Made by 3POPSTA", style = type.bodyMd, color = colors.onSurfaceVariant)
                        }
                    }
                    Text(
                        "Saves videos, songs and images from links and WhatsApp statuses, so you can watch and listen offline.",
                        style = type.bodyMd,
                        color = colors.onSurface,
                    )
                }
            }
            item(key = "links") {
                AboutCard {
                    AboutRow("Check for updates", Icons.Outlined.SystemUpdate, onClick = onCheckForUpdate)
                    LinkRow("What's new", Icons.Outlined.NewReleases) { onOpenLink("$PROJECT/releases") }
                    LinkRow("Report a problem", Icons.Outlined.BugReport) { onOpenLink("$PROJECT/issues/new/choose") }
                    LinkRow("Source code", Icons.Outlined.Code) { onOpenLink(PROJECT) }
                    LinkRow("Licence", Icons.Outlined.Gavel, "GPL 3.0") { onOpenLink("$PROJECT/blob/main/LICENSE") }
                }
            }
            item(key = "privacy") {
                AboutSection("Privacy") {
                    Paragraph("Grabbit has no account, no ads, no tracking and no server of its own.")
                    Paragraph(
                        "It connects to the sites you save from, and to GitHub about once a day to keep links working and to look for a new version.",
                    )
                    Paragraph("The Status tab can only read the WhatsApp folder you choose.")
                }
            }
            item(key = "use") {
                AboutSection("Responsible use") {
                    Paragraph(
                        "Only save media that you own or have permission to save, and follow the terms of the site it comes from.",
                    )
                    Paragraph(
                        "Grabbit is free software without any warranty. It is not affiliated with WhatsApp or any site it saves from.",
                    )
                }
            }
            item(key = "software") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionHeading("Open-source software")
                    AboutCard {
                        Included.forEach { LinkRow(it.name, icon = null, detail = it.licence) { onOpenLink(it.url) } }
                    }
                }
            }
        }
    }
}

@Composable
fun appVersion(): String {
    val context = LocalContext.current
    return remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
}

@Composable
private fun SectionHeading(text: String) {
    Text(
        text = text,
        style = GrabbitThemeTokens.typography.headlineMd,
        color = GrabbitThemeTokens.colors.onSurface,
        modifier = Modifier.semantics { heading() },
    )
}

@Composable
private fun AboutCard(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = GrabbitThemeTokens.colors.surfaceContainerLowest,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column { content() }
    }
}

@Composable
private fun AboutSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeading(title)
        AboutCard {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
        }
    }
}

@Composable
private fun Paragraph(text: String) {
    Text(text, style = GrabbitThemeTokens.typography.bodyMd, color = GrabbitThemeTokens.colors.onSurface)
}

@Composable
private fun LinkRow(title: String, icon: ImageVector?, detail: String = "", onClick: () -> Unit) =
    AboutRow(title, icon, detail, opensBrowser = true, onClick)

@Composable
private fun AboutRow(
    title: String,
    icon: ImageVector?,
    detail: String = "",
    opensBrowser: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = GrabbitThemeTokens.colors
    val type = GrabbitThemeTokens.typography
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(onClickLabel = if (opensBrowser) "Open in browser" else null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (icon != null) SettingIcon(icon)
        Text(title, style = type.titleMd, color = colors.onSurface, modifier = Modifier.weight(1f))
        if (detail.isNotEmpty()) Text(detail, style = type.bodySm, color = colors.onSurfaceVariant)
        if (opensBrowser) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
