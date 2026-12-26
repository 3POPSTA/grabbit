package com.grabbit.downloader.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import kotlinx.coroutines.delay
import kotlin.math.ceil

/** Gives way a little under the finger, and shows a ring when a keyboard or remote control is on it. */
@Composable
fun Modifier.pressable(source: InteractionSource, shape: Shape, pressedScale: Float = 0.94f): Modifier {
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !LocalCalm.current) pressedScale else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "press",
    )
    val ring = if (focused) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, shape) else Modifier
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }.then(ring).clip(shape)
}

@Composable
fun Modifier.springClick(
    shape: Shape,
    onClickLabel: String? = null,
    role: Role = Role.Button,
    onClick: () -> Unit,
): Modifier {
    val source = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    return pressable(source, shape)
        .clickable(source, ripple(), onClickLabel = onClickLabel, role = role) {
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            onClick()
        }
}

private const val REVEALED_ROWS = 8

/** Lets the first screenful rise into place once. Rows that scroll in later, or come back, are simply there. */
@Composable
fun Modifier.reveal(index: Int): Modifier {
    if (index > REVEALED_ROWS || LocalCalm.current) return this
    var shown by rememberSaveable { mutableStateOf(false) }
    val progress = remember { Animatable(if (shown) 1f else 0f) }
    val spec = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    LaunchedEffect(Unit) {
        if (shown) return@LaunchedEffect
        shown = true
        delay(45L * index)
        progress.animateTo(1f, spec)
    }
    return graphicsLayer {
        alpha = progress.value.coerceIn(0f, 1f)
        translationY = (1f - progress.value) * 28.dp.toPx()
    }
}

/**
 * Fills [polygon] behind the content. It is painted once as a picture, like an icon: drawn as a path, the graphics
 * chip has to prepare for it first, which held up the first screen after a start.
 */
fun Modifier.polygonBackground(polygon: RoundedPolygon, color: Color): Modifier = drawWithCache {
    val picture = ImageBitmap(ceil(size.width).toInt().coerceAtLeast(1), ceil(size.height).toInt().coerceAtLeast(1), ImageBitmapConfig.Alpha8)
    val path = Morph(polygon, polygon).toPath(0f)
    path.transform(Matrix().apply { scale(size.width, size.height) })
    path.translate(size.center - path.getBounds().center)
    Canvas(picture).drawPath(path, Paint().apply { isAntiAlias = true })
    val tint = ColorFilter.tint(color)
    onDrawBehind { drawImage(picture, colorFilter = tint) }
}

/** A shape on its way from one polygon to another. */
private class MorphShape(private val morph: Morph, private val progress: Float, private val degrees: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = morph.toPath(progress.coerceIn(0f, 1f))
        path.transform(
            Matrix().apply {
                translate(size.width / 2f, size.height / 2f)
                rotateZ(degrees)
                scale(size.width, size.height)
                translate(-0.5f, -0.5f)
            },
        )
        return Outline.Generic(path)
    }
}

/** A small badge that turns into the next polygon when its state changes. */
@Composable
fun MorphBlob(
    polygon: RoundedPolygon,
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    var from by remember { mutableStateOf(polygon) }
    var to by remember { mutableStateOf(polygon) }
    val progress = remember { Animatable(1f) }
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    LaunchedEffect(polygon) {
        if (polygon == to) return@LaunchedEffect
        progress.snapTo(0f)
        from = to
        to = polygon
        progress.animateTo(1f, spec)
    }
    val morph = remember(from, to) { Morph(from, to) }
    Box(
        modifier = modifier
            .size(size)
            .background(color, MorphShape(morph, progress.value, 90f * (progress.value - 1f))),
        contentAlignment = Alignment.Center,
        content = content,
    )
}
