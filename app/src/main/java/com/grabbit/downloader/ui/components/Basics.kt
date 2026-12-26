package com.grabbit.downloader.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.grabbit.downloader.R
import com.grabbit.downloader.ui.theme.BrandRed
import com.grabbit.downloader.ui.theme.polygonBackground
import com.grabbit.downloader.ui.theme.pressable

/** The rabbit mark. Decorative: the name always sits right beside it. */
@Composable
fun GrabbitLogo(modifier: Modifier = Modifier, size: Dp = 44.dp) {
    Box(
        modifier = modifier
            .size(size)
            .polygonBackground(MaterialShapes.Cookie9Sided, BrandRed),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_grabbit),
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(size * 0.7f),
        )
    }
}

/** The one large title of a screen. It scrolls away with the content. */
@Composable
fun ScreenTitle(
    title: String,
    modifier: Modifier = Modifier,
    leading: @Composable (() -> Unit)? = null,
    trailing: String = "",
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        leading?.invoke()
        Text(
            text = title,
            style = MaterialTheme.typography.headlineLargeEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        if (trailing.isNotEmpty()) {
            Text(trailing, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLargeEmphasized,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier
            .padding(start = 4.dp)
            .semantics { heading() },
    )
}

private val OUTER = 20.dp
private val INNER = 4.dp

/** The gap between the rows of one group. */
val GroupGap = 2.dp

/** Rows of a group share one outline: wide corners at its ends, tight ones in between, and no lines. */
@Composable
fun groupShape(index: Int, count: Int, selected: Boolean = false): Shape {
    val spec = MaterialTheme.motionScheme.fastSpatialSpec<Dp>()
    val top by animateDpAsState(if (selected || index == 0) OUTER else INNER, spec, label = "top")
    val bottom by animateDpAsState(if (selected || index == count - 1) OUTER else INNER, spec, label = "bottom")
    // A spring may overshoot below nothing
    val t = top.coerceAtLeast(0.dp)
    val b = bottom.coerceAtLeast(0.dp)
    return RoundedCornerShape(topStart = t, topEnd = t, bottomStart = b, bottomEnd = b)
}

/** With [checked] the row is a switch, checkbox or radio button, whichever [role] says. */
@Composable
fun GroupItem(
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    color: Color = MaterialTheme.colorScheme.surfaceContainer,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    checked: Boolean? = null,
    role: Role = Role.Button,
    padding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    spacing: Dp = 16.dp,
    content: @Composable RowScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = groupShape(index, count, selected)
    val background by animateColorAsState(
        targetValue = if (selected) scheme.secondaryContainer else color,
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "row",
    )
    val source = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    val click = when {
        onClick == null -> Modifier
        checked == null -> Modifier.clickable(source, ripple(), onClickLabel = onClickLabel, role = role, onClick = onClick)
        role == Role.RadioButton -> Modifier.selectable(checked, source, ripple(), role = role, onClick = onClick)
        else -> Modifier.toggleable(checked, source, ripple(), role = role) { on ->
            haptics.performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
            onClick()
        }
    }
    CompositionLocalProvider(LocalContentColor provides if (selected) scheme.onSecondaryContainer else scheme.onSurface) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                // Wide rows only give way a little, or their edges would swing
                .pressable(source, shape, pressedScale = 0.98f)
                .background(background)
                .then(click)
                .heightIn(min = 64.dp)
                .padding(padding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing),
            content = content,
        )
    }
}

/** The leading icon of a settings or menu row. */
@Composable
fun TonalIcon(
    icon: ImageVector,
    container: Color = MaterialTheme.colorScheme.secondaryContainer,
    content: Color = contentColorFor(container),
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .background(container, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(22.dp))
    }
}

/** The main action of a screen or sheet. */
@Composable
fun CtaButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    tonal: Boolean = false,
) {
    val height = ButtonDefaults.MediumContainerHeight
    val body: @Composable RowScope.() -> Unit = {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
            Box(Modifier.size(8.dp))
        }
        Text(label, style = MaterialTheme.typography.titleMediumEmphasized, textAlign = TextAlign.Center)
    }
    val sized = modifier.heightIn(min = height)
    val padding = PaddingValues(horizontal = 24.dp, vertical = 12.dp)
    if (tonal) {
        FilledTonalButton(onClick, ButtonDefaults.shapesFor(height), sized, enabled, contentPadding = padding, content = body)
    } else {
        Button(onClick, ButtonDefaults.shapesFor(height), sized, enabled, contentPadding = padding, content = body)
    }
}

class Choice(val label: String, val selected: Boolean, val icon: ImageVector? = null, val onSelect: () -> Unit)

/** A few choices side by side of which exactly one is on. */
@Composable
fun ChoiceRow(choices: List<Choice>, modifier: Modifier = Modifier) {
    val haptics = LocalHapticFeedback.current
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        choices.forEachIndexed { index, choice ->
            ToggleButton(
                checked = choice.selected,
                onCheckedChange = {
                    if (!choice.selected) {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        choice.onSelect()
                    }
                },
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    choices.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                colors = ToggleButtonDefaults.colors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                ),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .semantics { role = Role.RadioButton },
            ) {
                if (choice.icon != null) {
                    Icon(choice.icon, contentDescription = null, modifier = Modifier.size(18.dp))
                    Box(Modifier.size(6.dp))
                }
                Text(
                    text = choice.label,
                    autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = 15.sp, stepSize = 0.5.sp),
                    style = if (choice.selected) {
                        MaterialTheme.typography.labelLargeEmphasized
                    } else {
                        MaterialTheme.typography.labelLarge
                    },
                    maxLines = 1,
                )
            }
        }
    }
}

/** What a list shows while it has nothing in it. */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    text: String = "",
    actions: @Composable () -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .widthIn(max = 480.dp)
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            modifier = Modifier
                .size(112.dp)
                .polygonBackground(MaterialShapes.Cookie12Sided, scheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = scheme.onSecondaryContainer, modifier = Modifier.size(48.dp))
        }
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmallEmphasized,
            color = scheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        if (text.isNotEmpty()) {
            Text(text, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        actions()
    }
}
