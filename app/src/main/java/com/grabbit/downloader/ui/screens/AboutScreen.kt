package com.grabbit.downloader.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.grabbit.downloader.ui.components.GrabbitLogo
import com.grabbit.downloader.ui.components.GroupGap
import com.grabbit.downloader.ui.components.GroupItem
import com.grabbit.downloader.ui.components.ScreenTitle
import com.grabbit.downloader.ui.components.TonalIcon
import com.grabbit.downloader.ui.theme.Sym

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
    Software("Material Symbols", "Apache 2.0", "https://github.com/google/material-design-icons"),
    Software("Google Sans Flex and Public Sans fonts", "OFL 1.1", "https://openfontlicense.org"),
)

private class Link(val title: String, val icon: ImageVector, val url: String, val detail: String = "")

private val Links = listOf(
    Link("What's new", Sym.NewReleases, "$PROJECT/releases"),
    Link("Report a problem", Sym.BugReport, "$PROJECT/issues/new/choose"),
    Link("Source code", Sym.Code, PROJECT),
    Link("Licence", Sym.Gavel, "$PROJECT/blob/main/LICENSE", "GPL 3.0"),
)

/** Version, links, privacy and licences. Opened from Settings. */
@Composable
fun AboutScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenLink: (String) -> Unit,
    onCheckForUpdate: () -> Unit,
    logo: Modifier,
) {
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = contentPadding) {
        item(key = "title") {
            ScreenTitle(
                title = "About",
                leading = {
                    FilledTonalIconButton(onClick = onBack, shapes = IconButtonDefaults.shapes(), modifier = Modifier.size(48.dp)) {
                        Icon(Sym.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        }
        item(key = "app") {
            Row(
                modifier = Modifier.padding(top = 8.dp, bottom = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                GrabbitLogo(logo, size = 88.dp)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Grabbit", style = MaterialTheme.typography.headlineMediumEmphasized)
                    Quiet("Version ${appVersion()}")
                    Quiet("Made by 3POPSTA")
                }
            }
        }
        item(key = "links") {
            Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
                val count = Links.size + 1
                GroupItem(index = 0, count = count, onClick = onCheckForUpdate) {
                    TonalIcon(Sym.Update)
                    Text("Check for updates", style = MaterialTheme.typography.titleMedium)
                }
                Links.forEachIndexed { index, link ->
                    BrowserRow(index + 1, count, link.title, link.detail, link.icon) { onOpenLink(link.url) }
                }
            }
        }
        item(key = "privacy") {
            Texts(
                "Privacy",
                "Grabbit has no account, no ads, no tracking and no server of its own.",
                "It connects to the sites you save from, and to GitHub about once a day to keep links working and to look for a new version.",
                "The Status tab can only read the WhatsApp folder you choose.",
            )
        }
        item(key = "use") {
            Texts(
                "Responsible use",
                "Only save media that you own or have permission to save, and follow the terms of the site it comes from.",
                "Grabbit is free software without any warranty. It is not affiliated with WhatsApp or any site it saves from.",
            )
        }
        item(key = "software") {
            Section("Open-source software") {
                Included.forEachIndexed { index, it -> BrowserRow(index, Included.size, it.name, it.licence) { onOpenLink(it.url) } }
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
private fun Quiet(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Texts(title: String, vararg paragraphs: String) {
    Section(title) {
        paragraphs.forEachIndexed { index, text ->
            GroupItem(index, paragraphs.size) { Text(text, style = MaterialTheme.typography.bodyLarge) }
        }
    }
}

@Composable
private fun BrowserRow(index: Int, count: Int, title: String, detail: String, icon: ImageVector? = null, onClick: () -> Unit) {
    GroupItem(index, count, onClick = onClick, onClickLabel = "Open in browser") {
        if (icon != null) TonalIcon(icon)
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        if (detail.isNotEmpty()) Quiet(detail)
        Icon(Sym.OpenInNew, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
    }
}
