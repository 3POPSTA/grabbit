package com.grabbit.downloader.ui.player

import android.content.Context
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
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
internal fun ReelImage(item: SavedMediaItem, pinchedFill: Boolean?) {
    val context = LocalContext.current
    val image by produceState<ImageLoad>(ImageLoad.Loading, item.localFilePath) {
        value = withContext(Dispatchers.IO) { loadDrawable(context, File(item.localFilePath)) }
            ?.let { ImageLoad.Ready(it) }
            ?: ImageLoad.Failed
    }
    when (val state = image) {
        ImageLoad.Loading -> CircularProgressIndicator(color = DarkGrabbitPalette.primary)
        ImageLoad.Failed -> Text("Can't open this image", style = GrabbitThemeTokens.typography.bodyMd, color = Color.White)
        is ImageLoad.Ready -> AndroidView(
            factory = { ctx -> ImageView(ctx).apply { contentDescription = item.title } },
            update = { view ->
                val shape = state.drawable.intrinsicWidth.toFloat() / state.drawable.intrinsicHeight
                val fill = pinchedFill ?: fillsStage(shape)
                view.scaleType = if (fill) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
                if (view.drawable !== state.drawable) view.setImageDrawable(state.drawable)
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** Decodes no more pixels than the screen can show, which keeps large photos out of memory. */
private fun loadDrawable(context: Context, file: File): Drawable? = runCatching {
    val screen = context.resources.displayMetrics
    val maxSide = maxOf(screen.widthPixels, screen.heightPixels)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val drawable = ImageDecoder.decodeDrawable(ImageDecoder.createSource(file)) { decoder, info, _ ->
            val longestSide = maxOf(info.size.width, info.size.height)
            if (longestSide > maxSide) {
                decoder.setTargetSampleSize((longestSide + maxSide - 1) / maxSide)
            }
        }
        (drawable as? AnimatedImageDrawable)?.start()
        drawable
    } else {
        MediaThumbnailHelper.decodeFileBitmap(file, maxSide)?.let { BitmapDrawable(context.resources, it) }
    }
}.getOrNull()
