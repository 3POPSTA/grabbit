package com.grabbit.downloader.ui.theme

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.grabbit.downloader.data.ThemeMode

/** Every change is immediate: the phone has animations turned off. */
private object InstantMotion : MotionScheme {
    override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = snap()
}

/** True on phones with little memory or with animations off: nothing moves without a reason there. */
val LocalCalm = staticCompositionLocalOf { false }

private const val PLENTY_OF_MEMORY = 3_600_000_000L

private fun animationsOff(context: Context): Boolean =
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

/** A phone sold with 4 GB reports a little less than that. */
private fun hasLittleMemory(context: Context): Boolean {
    val manager = context.getSystemService(ActivityManager::class.java)
    return manager.isLowRamDevice || ActivityManager.MemoryInfo().also(manager::getMemoryInfo).totalMem < PLENTY_OF_MEMORY
}

/** [ownsWindow] is false for a part of the screen that has a theme of its own, such as the player. */
@Composable
fun GrabbitTheme(
    mode: ThemeMode,
    dynamicColor: Boolean = false,
    ownsWindow: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val scheme = remember(mode, dynamicColor, context) {
        val base = when {
            dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                if (mode == ThemeMode.LIGHT) dynamicLightColorScheme(context) else dynamicDarkColorScheme(context)
            mode == ThemeMode.LIGHT -> LightScheme
            else -> DarkScheme
        }
        base.forMode(mode)
    }
    val still = remember(context) { animationsOff(context) }
    val calm = remember(context) { still || hasLittleMemory(context) }

    val view = LocalView.current
    if (ownsWindow && !view.isInEditMode) {
        // Only when it changes: the player sets its own colors for these bars while it is open
        LaunchedEffect(view, scheme.isLight) {
            val window = (view.context as? Activity)?.window ?: return@LaunchedEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = scheme.isLight
                isAppearanceLightNavigationBars = scheme.isLight
            }
        }
    }

    CompositionLocalProvider(LocalCalm provides calm) {
        MaterialExpressiveTheme(
            colorScheme = scheme,
            motionScheme = if (still) InstantMotion else MotionScheme.expressive(),
            typography = GrabbitTypography,
        ) {
            // Text with no color of its own would be black in every theme
            CompositionLocalProvider(LocalContentColor provides scheme.onSurface, content = content)
        }
    }
}
