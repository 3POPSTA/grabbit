package com.grabbit.downloader.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.DonutLarge
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.DonutLarge
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.grabbit.downloader.R
import com.grabbit.downloader.data.MainTab
import com.grabbit.downloader.ui.theme.GrabbitThemeTokens

/** The rabbit mark on its brand tile. Decorative: the name or the navigation sits right beside it. */
@Composable
fun GrabbitLogo(size: Dp = 40.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.3f))
            .background(GrabbitThemeTokens.colors.primary),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_grabbit),
            contentDescription = null,
            tint = GrabbitThemeTokens.colors.onPrimary,
            modifier = Modifier.size(size * 0.8f),
        )
    }
}

/** One large title per screen, so the screens themselves need no second heading. */
@Composable
fun GrabbitTopBar(
    title: String,
    freeStorageText: String,
    modifier: Modifier = Modifier,
    showLogo: Boolean = false,
    contentMaxWidth: Dp = Dp.Unspecified,
    horizontalPadding: Dp = 16.dp,
    onBack: (() -> Unit)? = null,
) {
    val colors = GrabbitThemeTokens.colors
    val type = GrabbitThemeTokens.typography

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.shellSurface)
            .statusBarsPadding()
            // Same centered column as the screen below, so the title lines up with its content
            .wrapContentWidth(Alignment.CenterHorizontally)
            .widthIn(max = contentMaxWidth)
            .fillMaxWidth()
            .padding(start = horizontalPadding, end = horizontalPadding, top = 16.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = colors.onShellSurface)
            }
        }
        if (showLogo) GrabbitLogo()
        Text(
            text = title,
            style = type.displayLgMobile,
            color = colors.onShellSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        Icon(
            imageVector = Icons.Outlined.Storage,
            contentDescription = null,
            tint = colors.onShellSurfaceVariant,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = freeStorageText,
            style = type.tabularBadge,
            color = colors.onShellSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
fun GrabbitBottomNav(
    selectedTab: MainTab,
    onSelectTab: (MainTab) -> Unit,
    activeCount: Int = 0,
    updateAvailable: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = GrabbitThemeTokens.colors
    val type = GrabbitThemeTokens.typography

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.surfaceContainerLowest),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MainTab.entries.forEach { tab ->
                val isSelected = tab == selectedTab
                val icon = when (tab) {
                    MainTab.HOME -> if (isSelected) Icons.Filled.Home else Icons.Outlined.Home
                    MainTab.STATUS -> if (isSelected) Icons.Filled.DonutLarge else Icons.Outlined.DonutLarge
                    MainTab.DOWNLOADS -> if (isSelected) Icons.Filled.Download else Icons.Outlined.Download
                    MainTab.SETTINGS -> if (isSelected) Icons.Filled.Settings else Icons.Outlined.Settings
                }
                val badgeCount = when (tab) {
                    MainTab.HOME -> activeCount
                    MainTab.STATUS -> 0
                    MainTab.DOWNLOADS -> 0
                    MainTab.SETTINGS -> if (updateAvailable) 1 else 0
                }
                val contentColor by animateColorAsState(
                    targetValue = if (isSelected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                    animationSpec = tween(durationMillis = 150),
                    label = "navContentColor",
                )
                val pillColor by animateColorAsState(
                    targetValue = if (isSelected) colors.primaryContainer else Color.Transparent,
                    animationSpec = tween(durationMillis = 150),
                    label = "navPillColor",
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 60.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .semantics { selected = isSelected }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Tab,
                            onClick = { onSelectTab(tab) },
                        )
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                ) {
                    Box(contentAlignment = Alignment.TopEnd) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(pillColor)
                                .padding(horizontal = 22.dp, vertical = 5.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = tab.label,
                                tint = contentColor,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        if (badgeCount > 0) {
                            Box(
                                modifier = Modifier
                                    .offset(x = 2.dp, y = (-2).dp)
                                    .clip(CircleShape)
                                    .background(colors.primary)
                                    .border(1.5.dp, colors.surfaceContainerLowest, CircleShape)
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                                    style = type.tabularBadge,
                                    color = colors.onPrimary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    Text(
                        text = tab.label,
                        style = type.labelSm,
                        color = contentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
fun GrabbitNavRail(
    selectedTab: MainTab,
    onSelectTab: (MainTab) -> Unit,
    activeCount: Int = 0,
    updateAvailable: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = GrabbitThemeTokens.colors
    val type = GrabbitThemeTokens.typography

    Row(modifier = modifier.fillMaxHeight()) {
        Column(
            modifier = Modifier
                .width(88.dp)
                .fillMaxHeight()
                .background(colors.surfaceContainerLowest)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GrabbitLogo()

            Spacer(modifier = Modifier.height(12.dp))

            MainTab.entries.forEach { tab ->
                val isSelected = tab == selectedTab
                val icon = when (tab) {
                    MainTab.HOME -> if (isSelected) Icons.Filled.Home else Icons.Outlined.Home
                    MainTab.STATUS -> if (isSelected) Icons.Filled.DonutLarge else Icons.Outlined.DonutLarge
                    MainTab.DOWNLOADS -> if (isSelected) Icons.Filled.Download else Icons.Outlined.Download
                    MainTab.SETTINGS -> if (isSelected) Icons.Filled.Settings else Icons.Outlined.Settings
                }
                val badgeCount = when (tab) {
                    MainTab.HOME -> activeCount
                    MainTab.STATUS -> 0
                    MainTab.DOWNLOADS -> 0
                    MainTab.SETTINGS -> if (updateAvailable) 1 else 0
                }
                val contentColor by animateColorAsState(
                    targetValue = if (isSelected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                    animationSpec = tween(durationMillis = 150),
                    label = "railContentColor",
                )
                val pillColor by animateColorAsState(
                    targetValue = if (isSelected) colors.primaryContainer else Color.Transparent,
                    animationSpec = tween(durationMillis = 150),
                    label = "railPillColor",
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .semantics { selected = isSelected }
                        .clickable(
                            role = Role.Tab,
                            onClick = { onSelectTab(tab) },
                        )
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                ) {
                    Box(contentAlignment = Alignment.TopEnd) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(pillColor)
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = tab.label,
                                tint = contentColor,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        if (badgeCount > 0) {
                            Box(
                                modifier = Modifier
                                    .offset(x = 2.dp, y = (-2).dp)
                                    .clip(CircleShape)
                                    .background(colors.primary)
                                    .border(1.5.dp, colors.surfaceContainerLowest, CircleShape)
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                            ) {
                                Text(
                                    text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                                    style = type.tabularBadge,
                                    color = colors.onPrimary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    Text(
                        text = tab.label,
                        style = type.labelSm,
                        color = contentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
