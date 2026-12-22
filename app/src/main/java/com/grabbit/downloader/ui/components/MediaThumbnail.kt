package com.grabbit.downloader.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.grabbit.downloader.data.MediaCategory
import com.grabbit.downloader.data.MediaThumbnailHelper
import com.grabbit.downloader.ui.theme.GrabbitThemeTokens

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
            val cached = MediaThumbnailHelper.getMemoryCached(id)
            if (cached != null) {
                bitmap = cached.asImageBitmap()
            } else {
                bitmap = MediaThumbnailHelper.loadOrGenerateBitmap(
                    context = context,
                    id = id,
                    localFilePath = localFilePath,
                    thumbnailPath = thumbnailPath,
                    thumbnailUrl = thumbnailUrl,
                    sourceUrl = sourceUrl,
                )?.asImageBitmap()
            }
        }
    }
    return bitmap
}

@Composable
fun MediaThumbnail(
    id: String,
    title: String,
    category: MediaCategory,
    localFilePath: String,
    thumbnailPath: String,
    thumbnailUrl: String,
    sourceUrl: String,
    size: Dp,
    cornerRadius: Dp,
    iconSize: Dp,
    fallbackIconTint: Color,
    modifier: Modifier = Modifier,
    width: Dp = size,
    height: Dp = size,
    durationText: String = "",
    isFavorite: Boolean = false,
    showCategoryBadge: Boolean = true,
) {
    val colors = GrabbitThemeTokens.colors
    val type = GrabbitThemeTokens.typography
    val shape = RoundedCornerShape(cornerRadius)
    val categoryIcon = category.icon
    val imageBitmap = rememberMediaThumbnail(
        id = id,
        localFilePath = localFilePath,
        thumbnailPath = thumbnailPath,
        thumbnailUrl = thumbnailUrl,
        sourceUrl = sourceUrl,
    )

    if (imageBitmap != null) {
        Box(
            modifier = modifier
                .size(width = width, height = height)
                .clip(shape)
                .background(colors.surfaceContainer),
        ) {
            Image(
                bitmap = imageBitmap,
                contentDescription = "${category.label} thumbnail for $title",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (isFavorite) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.68f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Star,
                        contentDescription = "Favorite",
                        tint = Color(0xFFF6AD55),
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
            if (durationText.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.76f))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = durationText,
                        style = type.tabularBadge,
                        color = Color.White,
                        maxLines = 1,
                    )
                }
            } else if (showCategoryBadge) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.68f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = categoryIcon,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }
    } else {
        Box(
            modifier = modifier
                .size(width = width, height = height)
                .clip(shape)
                .background(category.container),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = categoryIcon,
                contentDescription = category.label,
                tint = fallbackIconTint,
                modifier = Modifier.size(iconSize),
            )
            if (isFavorite) {
                Icon(
                    imageVector = Icons.Filled.Star,
                    contentDescription = "Favorite",
                    tint = colors.tertiary,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(12.dp),
                )
            }
            if (durationText.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.surfaceContainerHigh)
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                ) {
                    Text(
                        text = durationText,
                        style = type.tabularBadge,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
