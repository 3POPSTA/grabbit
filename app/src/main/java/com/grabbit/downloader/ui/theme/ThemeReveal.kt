package com.grabbit.downloader.ui.theme

import android.app.Activity
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.hypot

/** Changes the theme from a point on the screen: `reveal(origin) { change it }`. */
val LocalThemeReveal = staticCompositionLocalOf<(Offset, () -> Unit) -> Unit> { { _, change -> change() } }

private class Snapshot(val picture: ImageBitmap, val origin: Offset)

/** Keeps a picture of the old theme on top and opens a growing circle in it. [theme] is whatever tells two themes apart. */
@Composable
fun ThemeRevealHost(theme: Any, content: @Composable () -> Unit) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var old by remember { mutableStateOf<Snapshot?>(null) }
    val progress = remember { Animatable(0f) }
    val current by rememberUpdatedState(theme)

    CompositionLocalProvider(
        LocalThemeReveal provides { origin, change ->
            scope.launch {
                progress.snapTo(0f)
                old = (view.context as? Activity)?.let { photograph(it) }?.let { Snapshot(it, origin) }
                val before = current
                change()
                // Gives up when the theme did not change after all
                withTimeoutOrNull(1_500) { snapshotFlow { current }.first { it != before } }
                progress.animateTo(1f, MotionScheme.expressive().slowEffectsSpec())
                old = null
            }
        },
    ) {
        Box(Modifier.fillMaxSize()) {
            content()
            old?.let { snapshot ->
                Canvas(Modifier.fillMaxSize()) {
                    val reach = hypot(size.width, size.height) * progress.value
                    val opening = Path().apply { addOval(Rect(snapshot.origin, reach)) }
                    clipPath(opening, ClipOp.Difference) { drawImage(snapshot.picture) }
                }
            }
        }
    }
}

private suspend fun photograph(activity: Activity): ImageBitmap? = suspendCancellableCoroutine { waiting ->
    val decor = activity.window.decorView
    val bitmap = runCatching { Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888) }.getOrNull()
    if (bitmap == null) {
        waiting.resume(null)
        return@suspendCancellableCoroutine
    }
    runCatching {
        PixelCopy.request(
            activity.window,
            bitmap,
            { result -> waiting.resume(if (result == PixelCopy.SUCCESS) bitmap.asImageBitmap() else null) },
            Handler(Looper.getMainLooper()),
        )
    }.onFailure { waiting.resume(null) }
}
