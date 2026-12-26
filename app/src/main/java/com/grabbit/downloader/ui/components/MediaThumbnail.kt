package com.grabbit.downloader.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.grabbit.downloader.data.MediaCategory
import com.grabbit.downloader.data.MediaThumbnailHelper
import com.grabbit.downloader.data.SavedMediaItem
import com.grabbit.downloader.data.TransferItem
import com.grabbit.downloader.data.formatDuration
import com.grabbit.downloader.ui.theme.tabular

/** Behind white marks on a picture, whatever the picture looks like. */
val PictureScrim = Color.Black.copy(alpha = 0.7f)

@Composable
fun rememberMediaThumbnail(
    id: String,
    localFilePath: String,
    thumbnailPath: String,
    thumbnailUrl: String,
    sourceUrl: String,
): ImageBitmap? {
    val context = LocalContext.current
    var bitmap by remember(id) {
        mutableStateOf(MediaThumbnailHelper.getMemoryCached(id)?.asImageBitmap())
    }

    LaunchedEffect(id, localFilePath, thumbnailPath, thumbnailUrl, sourceUrl) {
        if (bitmap == null) {
            bitmap = (
                MediaThumbnailHelper.getMemoryCached(id) ?: MediaThumbnailHelper.loadOrGenerateBitmap(
                    context = context,
                    id = id,
                    localFilePath = localFilePath,
                    thumbnailPath = thumbnailPath,
                    thumbnailUrl = thumbnailUrl,
                    sourceUrl = sourceUrl,
                )
                )?.asImageBitmap()
        }
    }
    return bitmap
}

/** The picture of a file, or the icon of its type. Decorative: the name of the file is always beside it. */
@Composable
fun Artwork(
    picture: ImageBitmap?,
    category: MediaCategory,
    modifier: Modifier = Modifier,
    iconSize: Dp = 28.dp,
    durationSeconds: Int = 0,
) {
    Box(
        modifier = modifier.background(if (picture == null) category.container else MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        if (picture == null) {
            Icon(category.icon, contentDescription = null, tint = category.onContainer, modifier = Modifier.size(iconSize))
        } else {
            // A picture that was already in memory is there at once; one that had to be loaded fades in
            val shown = remember { Animatable(0f) }
            val spec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
            LaunchedEffect(Unit) { shown.animateTo(1f, spec) }
            Image(
                bitmap = picture,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = shown.value },
            )
        }
        if (durationSeconds > 0) {
            Text(
                text = formatDuration(durationSeconds),
                style = MaterialTheme.typography.labelSmall.tabular(),
                color = Color.White,
                maxLines = 1,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(PictureScrim)
                    .padding(horizontal = 6.dp, vertical = 1.dp),
            )
        }
    }
}

private fun frame(width: Dp, height: Dp) = Modifier
    .size(width, height)
    .clip(RoundedCornerShape(minOf(width, height) * 0.24f))

@Composable
fun SavedArtwork(item: SavedMediaItem, width: Dp, height: Dp) {
    val picture = rememberMediaThumbnail(item.id, item.localFilePath, item.thumbnailPath, item.thumbnailUrl, item.sourceUrl)
    Artwork(picture, item.category, frame(width, height), durationSeconds = item.durationSeconds)
}

@Composable
fun TransferArtwork(item: TransferItem, size: Dp) {
    val picture = rememberMediaThumbnail(item.id, item.localFilePath, item.thumbnailPath, item.thumbnailUrl, item.sourceUrl)
    Artwork(picture, item.category, frame(size, size))
}

/** The picture of something that is not downloaded yet. */
@Composable
fun rememberPreview(key: String, thumbnailUrl: String, sourceUrl: String = ""): ImageBitmap? =
    rememberMediaThumbnail("preview_${key.hashCode()}", "", "", thumbnailUrl, sourceUrl)
