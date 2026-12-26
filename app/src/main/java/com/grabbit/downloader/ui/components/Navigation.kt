package com.grabbit.downloader.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.grabbit.downloader.data.MainTab
import com.grabbit.downloader.ui.theme.Sym
import com.grabbit.downloader.ui.theme.pressable

/** Room that lists leave free below their last row, so the dock never covers it. */
val DockSpace = 92.dp

private fun MainTab.icon(selected: Boolean): ImageVector = when (this) {
    MainTab.HOME -> if (selected) Sym.HomeFilled else Sym.Home
    MainTab.STATUS -> if (selected) Sym.StatusFilled else Sym.Status
    MainTab.DOWNLOADS -> if (selected) Sym.DownloadsFilled else Sym.Downloads
    MainTab.SETTINGS -> if (selected) Sym.SettingsFilled else Sym.Settings
}

@Composable
private fun TabIcon(tab: MainTab, selected: Boolean, downloading: Int, updateAvailable: Boolean) {
    BadgedBox(
        badge = {
            if (tab == MainTab.HOME && downloading > 0) {
                Badge(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
                    Text(
                        text = if (downloading > 99) "99+" else "$downloading",
                        modifier = Modifier.clearAndSetSemantics { contentDescription = "$downloading downloading" },
                    )
                }
            }
            if (tab == MainTab.SETTINGS && updateAvailable) {
                Badge(
                    containerColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clearAndSetSemantics { contentDescription = "Update available" },
                )
            }
        },
    ) {
        Icon(tab.icon(selected), contentDescription = null, modifier = Modifier.size(24.dp))
    }
}

/** The dock on phones. It slides away while the user scrolls down. */
@Composable
fun FloatingNav(
    selectedTab: MainTab,
    onSelectTab: (MainTab) -> Unit,
    downloading: Int,
    updateAvailable: Boolean,
    visible: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val away by animateFloatAsState(
        targetValue = if (visible) 0f else 1f,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "dock",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { translationY = (size.height * away).coerceAtLeast(-8.dp.toPx()) }
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = scheme.surfaceContainerHigh,
            contentColor = scheme.onSurfaceVariant,
            shadowElevation = 6.dp,
            // On pure black a shadow cannot be seen
            border = if (scheme.surface == Color.Black) BorderStroke(1.dp, scheme.outline.copy(alpha = 0.5f)) else null,
            modifier = Modifier.widthIn(max = 480.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup()
                    .padding(6.dp),
            ) {
                MainTab.entries.forEach { tab ->
                    DockItem(tab, tab == selectedTab, downloading, updateAvailable, Modifier.weight(1f)) { onSelectTab(tab) }
                }
            }
        }
    }
}

@Composable
private fun DockItem(
    tab: MainTab,
    selected: Boolean,
    downloading: Int,
    updateAvailable: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(22.dp)
    val pill by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "pill",
    )
    val color by animateColorAsState(
        targetValue = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "tab",
    )
    Column(
        modifier = modifier
            .pressable(source, shape)
            .selectable(selected, source, indication = null, role = Role.Tab, onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .size(width = 56.dp, height = 30.dp)
                    .graphicsLayer {
                        scaleX = 0.5f + pill * 0.5f
                        alpha = pill.coerceIn(0f, 1f)
                    }
                    .background(scheme.secondaryContainer, CircleShape),
            )
            CompositionLocalProvider(LocalContentColor provides color) {
                TabIcon(tab, selected, downloading, updateAvailable)
            }
        }
        Text(
            text = tab.label,
            style = if (selected) MaterialTheme.typography.labelMediumEmphasized else MaterialTheme.typography.labelMedium,
            color = if (selected) scheme.onSurface else scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The same four tabs on tablets, foldables and phones held sideways. */
@Composable
fun GrabbitNavRail(
    selectedTab: MainTab,
    onSelectTab: (MainTab) -> Unit,
    downloading: Int,
    updateAvailable: Boolean,
) {
    NavigationRail(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxHeight(),
    ) {
        Column(
            modifier = Modifier.fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            MainTab.entries.forEach { tab ->
                val selected = tab == selectedTab
                NavigationRailItem(
                    selected = selected,
                    onClick = { onSelectTab(tab) },
                    icon = { TabIcon(tab, selected, downloading, updateAvailable) },
                    label = { Text(tab.label, maxLines = 1) },
                )
            }
        }
    }
}
