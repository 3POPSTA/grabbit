package com.grabbit.downloader.ui.player

import android.content.Context
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.widget.ImageView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.grabbit.downloader.data.MediaThumbnailHelper
import com.grabbit.downloader.data.SavedMediaItem
import com.grabbit.downloader.ui.theme.DarkGrabbitPalette
import com.grabbit.downloader.ui.theme.GrabbitThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private sealed interface ImageLoad {
    data object Loading : ImageLoad
    data object Failed : ImageLoad
    data class Ready(val drawable: Drawable) : ImageLoad
}

@Composable
internal fun ReelImage(item: SavedMediaItem, fill: Boolean) {
    val context = LocalContext.current
    val image by produceState<ImageLoad>(ImageLoad.Loading, item.localFilePath) {
        value = withContext(Dispatchers.IO) { loadDrawable(context, item) }
            ?.let { ImageLoad.Ready(it) }
            ?: ImageLoad.Failed
    }
    when (val state = image) {
        ImageLoad.Loading -> CircularProgressIndicator(color = DarkGrabbitPalette.primary)
        ImageLoad.Failed -> Text("Can't open this image", style = GrabbitThemeTokens.typography.bodyMd, color = Color.White)
        is ImageLoad.Ready -> AndroidView(
            factory = { ctx -> ImageView(ctx).apply { contentDescription = item.title } },
            update = { view ->
                view.scaleType = if (fill) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
                if (view.drawable !== state.drawable) view.setImageDrawable(state.drawable)
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** Decodes no more pixels than the screen can show, which keeps large photos out of memory. */
private fun loadDrawable(context: Context, item: SavedMediaItem): Drawable? = runCatching {
    val file = File(item.localFilePath)
    val screen = context.resources.displayMetrics
    val maxSide = maxOf(screen.widthPixels, screen.heightPixels)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val source = if (item.isPreview) {
            ImageDecoder.createSource(context.contentResolver, Uri.parse(item.localFilePath))
        } else {
            ImageDecoder.createSource(file)
        }
        val drawable = ImageDecoder.decodeDrawable(source) { decoder, info, _ ->
            val longestSide = maxOf(info.size.width, info.size.height)
            if (longestSide > maxSide) {
                decoder.setTargetSampleSize((longestSide + maxSide - 1) / maxSide)
            }
        }
        (drawable as? AnimatedImageDrawable)?.start()
        drawable
    } else {
        val picture = if (item.isPreview) {
            MediaThumbnailHelper.decodeDocument(context, item.localFilePath, maxSide)
        } else {
            MediaThumbnailHelper.decodeFileBitmap(file, maxSide)
        }
        picture?.let { BitmapDrawable(context.resources, it) }
    }
}.getOrNull()
