package com.grabbit.downloader.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.grabbit.downloader.data.MediaCategory
import com.grabbit.downloader.ui.theme.GrabbitThemeTokens

val MediaCategory.icon: ImageVector
    get() = when (this) {
        MediaCategory.VIDEO -> Icons.Outlined.Movie
        MediaCategory.MUSIC -> Icons.Outlined.MusicNote
        MediaCategory.IMAGE -> Icons.Outlined.Image
    }

val MediaCategory.label: String
    get() = when (this) {
        MediaCategory.VIDEO -> "Video"
        MediaCategory.MUSIC -> "Music"
        MediaCategory.IMAGE -> "Image"
    }

/** One color per media type, always shown together with an icon or a format name. */
val MediaCategory.tint: Color
    @Composable
    @ReadOnlyComposable
    get() = when (this) {
        MediaCategory.VIDEO -> GrabbitThemeTokens.colors.primary
        MediaCategory.MUSIC -> GrabbitThemeTokens.colors.music
        MediaCategory.IMAGE -> GrabbitThemeTokens.colors.image
    }

val MediaCategory.container: Color
    @Composable
    @ReadOnlyComposable
    get() = when (this) {
        MediaCategory.VIDEO -> GrabbitThemeTokens.colors.primaryContainer
        MediaCategory.MUSIC -> GrabbitThemeTokens.colors.musicContainer
        MediaCategory.IMAGE -> GrabbitThemeTokens.colors.imageContainer
    }
