package com.grabbit.downloader.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.grabbit.downloader.data.MediaCategory
import com.grabbit.downloader.ui.theme.Sym

val MediaCategory.icon: ImageVector
    get() = when (this) {
        MediaCategory.VIDEO -> Sym.Movie
        MediaCategory.MUSIC -> Sym.MusicNote
        MediaCategory.IMAGE -> Sym.Image
    }

val MediaCategory.label: String
    get() = when (this) {
        MediaCategory.VIDEO -> "Video"
        MediaCategory.MUSIC -> "Music"
        MediaCategory.IMAGE -> "Image"
    }

/** One color per media type, always shown together with an icon or a name. */
val MediaCategory.container: Color
    @Composable
    get() = when (this) {
        MediaCategory.VIDEO -> MaterialTheme.colorScheme.primaryContainer
        MediaCategory.MUSIC -> MaterialTheme.colorScheme.tertiaryContainer
        MediaCategory.IMAGE -> MaterialTheme.colorScheme.secondaryContainer
    }

val MediaCategory.onContainer: Color
    @Composable
    get() = contentColorFor(container)
