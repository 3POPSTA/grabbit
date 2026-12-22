package com.grabbit.downloader.ui.player

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.LayoutInflater
import androidx.activity.compose.BackHandler
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Forward5
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Replay5
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.ui.PlayerView
import com.grabbit.downloader.R
import com.grabbit.downloader.data.LinkMetadataHelper
import com.grabbit.downloader.data.MediaCategory
import com.grabbit.downloader.data.SavedMediaItem
import com.grabbit.downloader.ui.components.icon
import com.grabbit.downloader.ui.components.rememberMediaThumbnail
import com.grabbit.downloader.ui.theme.DarkGrabbitPalette
import com.grabbit.downloader.ui.theme.GrabbitThemeTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun MediaPlayerModal(
    item: SavedMediaItem,
    keepMusicPlaying: Boolean,
    onDismiss: () -> Unit,
    onToggleFavorite: () -> Unit,
    onShare: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val dark = DarkGrabbitPalette
    val type = GrabbitThemeTokens.typography
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    var isPlaying by remember { mutableStateOf(true) }
    var isMuted by remember { mutableStateOf(false) }
    var isLooping by remember { mutableStateOf(false) }
    var playbackSpeed by remember { mutableFloatStateOf(1f) }
    var currentSec by remember { mutableIntStateOf(0) }
    var hasVideoTrack by remember { mutableStateOf(false) }
    var realDurationSec by remember { mutableIntStateOf(0) }
    var showDetailsSheet by remember { mutableStateOf(false) }
    var playerToast by remember { mutableStateOf<String?>(null) }
    var showSkipLeft by remember { mutableStateOf(false) }
    var showSkipRight by remember { mutableStateOf(false) }

    val speedSteps = remember { listOf(1f, 1.5f, 2f, 0.5f) }
    val sheetSpeedOptions = remember { listOf(0.25f, 0.5f, 1f, 1.5f, 2f) }
    val isMusic = item.category == MediaCategory.MUSIC
    var aspectRatio by remember(item.id) { mutableStateOf(PlayerAspectRatio.DEFAULT) }

    val localFile = remember(item.localFilePath) { File(item.localFilePath) }
    val hasLocalFile = remember(localFile) { item.localFilePath.isNotBlank() && localFile.exists() }
    val thumbnailBitmap = rememberMediaThumbnail(
        id = item.id,
        localFilePath = item.localFilePath,
        thumbnailPath = item.thumbnailPath,
        thumbnailUrl = item.thumbnailUrl,
        sourceUrl = item.sourceUrl,
    )

    val exoPlayer = remember(item.id, item.localFilePath) {
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(if (isMusic) C.AUDIO_CONTENT_TYPE_MUSIC else C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        ExoPlayer.Builder(context)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                setWakeMode(if (keepMusicPlaying) C.WAKE_MODE_LOCAL else C.WAKE_MODE_NONE)
                if (hasLocalFile) {
                    val mediaItem = MediaItem.Builder()
                        .setUri(Uri.fromFile(localFile))
                        .setMediaMetadata(
                            MediaMetadata.Builder()
                                .setTitle(item.title)
                                .setArtist(item.platform.ifBlank { "Grabbit" })
                                .build(),
                        )
                        .build()
                    setMediaItem(mediaItem)
                    repeatMode = Player.REPEAT_MODE_OFF
                    prepare()
                    playWhenReady = true
                }
            }
    }

    val mediaSession = remember(exoPlayer, item.id) {
        runCatching {
            MediaSession.Builder(context, exoPlayer)
                .setId("grabbit_player_${item.id}")
                .build()
        }.getOrNull()
    }

    val totalSec = remember(realDurationSec, item.durationSeconds) {
        when {
            realDurationSec > 0 -> realDurationSec
            item.durationSeconds > 0 -> item.durationSeconds
            else -> 1
        }
    }

    fun showToast(message: String) {
        playerToast = message
        coroutineScope.launch {
            delay(1800)
            if (playerToast == message) playerToast = null
        }
    }

    fun formatSpeedLabel(speed: Float): String = when (speed) {
        0.25f -> "0.25×"
        0.5f -> "0.5×"
        1f -> "1×"
        1.5f -> "1.5×"
        2f -> "2×"
        else -> "${speed}×"
    }

    DisposableEffect(exoPlayer, mediaSession) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onTracksChanged(tracks: Tracks) {
                hasVideoTrack = tracks.containsType(C.TRACK_TYPE_VIDEO) &&
                    tracks.isTypeSelected(C.TRACK_TYPE_VIDEO)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && exoPlayer.duration > 0L && exoPlayer.duration != C.TIME_UNSET) {
                    realDurationSec = ((exoPlayer.duration + 500L) / 1000L).toInt().coerceAtLeast(1)
                }
                if (playbackState == Player.STATE_ENDED) {
                    if (isLooping) {
                        exoPlayer.seekTo(0L)
                        exoPlayer.play()
                    } else {
                        isPlaying = false
                        currentSec = totalSec
                    }
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            mediaSession?.release()
            exoPlayer.release()
        }
    }

    LaunchedEffect(keepMusicPlaying) {
        exoPlayer.setWakeMode(if (keepMusicPlaying) C.WAKE_MODE_LOCAL else C.WAKE_MODE_NONE)
    }

    DisposableEffect(lifecycleOwner, keepMusicPlaying, hasVideoTrack) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && (!keepMusicPlaying || hasVideoTrack)) {
                exoPlayer.pause()
                isPlaying = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(isPlaying, hasLocalFile, totalSec) {
        while (isPlaying && hasLocalFile) {
            if (exoPlayer.duration > 0L && exoPlayer.duration != C.TIME_UNSET) {
                realDurationSec = ((exoPlayer.duration + 500L) / 1000L).toInt().coerceAtLeast(1)
                currentSec = (exoPlayer.currentPosition / 1000L).toInt().coerceIn(0, realDurationSec)
            }
            delay(200L)
        }
    }

    LaunchedEffect(isMuted) {
        exoPlayer.volume = if (isMuted) 0f else 1f
    }

    LaunchedEffect(isLooping) {
        exoPlayer.repeatMode = if (isLooping) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }

    LaunchedEffect(playbackSpeed) {
        exoPlayer.playbackParameters = PlaybackParameters(playbackSpeed)
    }

    DarkSystemBars()

    BackHandler(onBack = {
        if (showDetailsSheet) showDetailsSheet = false else onDismiss()
    })

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(dark.surfaceContainerLowest)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
    ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                // Top Overlay Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = "Back",
                                tint = dark.onSurface,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = type.titleMd,
                                color = dark.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = item.metadataText,
                                style = type.bodySm,
                                color = dark.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                exoPlayer.pause()
                                isPlaying = false
                                val launched = launchCastOrExternalPlayer(context, localFile, item)
                                if (!launched) showToast("No cast app available")
                            },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Cast,
                                contentDescription = "Cast to TV",
                                tint = dark.onSurface,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        IconButton(
                            onClick = {
                                onToggleFavorite()
                            },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = if (item.isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                contentDescription = "Favorite",
                                tint = if (item.isFavorite) dark.tertiary else dark.onSurface,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        IconButton(
                            onClick = { showDetailsSheet = !showDetailsSheet },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.MoreVert,
                                contentDescription = "More playback options",
                                tint = dark.onSurface,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                }

                // Center Media Stage with -5s / +5s Tap Zones
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .aspectRatio(aspectRatio.value)
                            .clip(RoundedCornerShape(24.dp))
                            .background(dark.surfaceContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (hasVideoTrack && hasLocalFile) {
                            AndroidView(
                                factory = { ctx ->
                                    val view = LayoutInflater.from(ctx)
                                        .inflate(R.layout.grabbit_player_view, null, false) as PlayerView
                                    view.player = exoPlayer
                                    view
                                },
                                update = { view -> view.player = exoPlayer },
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else if (hasLocalFile && thumbnailBitmap != null) {
                            Image(
                                bitmap = thumbnailBitmap,
                                contentDescription = item.title,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else if (hasLocalFile) {
                            Icon(
                                imageVector = item.category.icon,
                                contentDescription = null,
                                tint = dark.primary,
                                modifier = Modifier.size(48.dp),
                            )
                        } else {
                            Text(
                                text = "File not found",
                                style = type.labelSm,
                                color = dark.onSurfaceVariant,
                            )
                        }

                        // Left -5s tap zone
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .fillMaxWidth(0.33f)
                                .fillMaxHeight()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    currentSec = (currentSec - 5).coerceAtLeast(0)
                                    if (hasLocalFile) {
                                        exoPlayer.seekTo(currentSec * 1000L)
                                    }
                                    showSkipLeft = true
                                    coroutineScope.launch {
                                        delay(550)
                                        showSkipLeft = false
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            androidx.compose.animation.AnimatedVisibility(visible = showSkipLeft, enter = fadeIn(), exit = fadeOut()) {
                                SkipPill(icon = Icons.Outlined.Replay5, text = "-5s")
                            }
                        }

                        // Right +5s tap zone
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .fillMaxWidth(0.33f)
                                .fillMaxHeight()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    currentSec = (currentSec + 5).coerceAtMost(totalSec)
                                    if (hasLocalFile) {
                                        exoPlayer.seekTo(currentSec * 1000L)
                                    }
                                    showSkipRight = true
                                    coroutineScope.launch {
                                        delay(550)
                                        showSkipRight = false
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            androidx.compose.animation.AnimatedVisibility(visible = showSkipRight, enter = fadeIn(), exit = fadeOut()) {
                                SkipPill(icon = Icons.Outlined.Forward5, text = "+5s")
                            }
                        }

                        AspectRatioMenu(
                            selected = aspectRatio,
                            onSelect = { aspectRatio = it },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp),
                        )

                        androidx.compose.animation.AnimatedVisibility(
                            visible = playerToast != null,
                            enter = fadeIn(),
                            exit = fadeOut(),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(12.dp),
                        ) {
                            Text(
                                text = playerToast.orEmpty(),
                                style = type.labelSm,
                                color = dark.onSurface,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(dark.surfaceContainerHigh)
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                            )
                        }
                    }
                }

                // Bottom Controls & 4-Action Bar
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Scrubbing seek bar + timestamps
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = LinkMetadataHelper.formatDuration(currentSec),
                            style = type.tabularBadge,
                            color = dark.onSurface,
                        )
                        Slider(
                            value = currentSec.toFloat().coerceIn(0f, totalSec.toFloat()),
                            onValueChange = { value ->
                                currentSec = value.toInt().coerceIn(0, totalSec)
                            },
                            onValueChangeFinished = {
                                if (hasLocalFile) {
                                    exoPlayer.seekTo(currentSec * 1000L)
                                }
                            },
                            valueRange = 0f..totalSec.toFloat(),
                            colors = SliderDefaults.colors(
                                thumbColor = dark.primary,
                                activeTrackColor = dark.primary,
                                inactiveTrackColor = dark.surfaceContainerHigh,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = if (realDurationSec > 0 || item.durationSeconds > 0) LinkMetadataHelper.formatDuration(totalSec) else "",
                            style = type.tabularBadge,
                            color = dark.onSurfaceVariant,
                        )
                    }

                    // Expressive Pill Playback Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // Mute
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(dark.surfaceContainerHigh)
                                .clickable { isMuted = !isMuted },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (isMuted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
                                contentDescription = if (isMuted) "Turn sound on" else "Mute sound",
                                tint = dark.onSurface,
                                modifier = Modifier.size(24.dp),
                            )
                        }

                        // Wide Play/Pause Pill
                        Box(
                            modifier = Modifier
                                .size(width = 96.dp, height = 56.dp)
                                .clip(CircleShape)
                                .background(dark.primary)
                                .clickable {
                                    if (isPlaying) {
                                        isPlaying = false
                                        exoPlayer.pause()
                                    } else {
                                        if (currentSec >= totalSec) {
                                            currentSec = 0
                                            if (hasLocalFile) exoPlayer.seekTo(0L)
                                        }
                                        isPlaying = true
                                        if (hasLocalFile) exoPlayer.play()
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                tint = dark.onPrimary,
                                modifier = Modifier.size(32.dp),
                            )
                        }

                        // Loop
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(if (isLooping) dark.primary else dark.surfaceContainerHigh)
                                .clickable {
                                    isLooping = !isLooping
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Repeat,
                                contentDescription = if (isLooping) "Turn loop off" else "Turn loop on",
                                tint = if (isLooping) dark.onPrimary else dark.onSurface,
                                modifier = Modifier.size(24.dp),
                            )
                        }

                        // Speed Cycle Pill
                        Box(
                            modifier = Modifier
                                .height(48.dp)
                                .clip(CircleShape)
                                .background(dark.surfaceContainerHigh)
                                .clickable {
                                    val idx = speedSteps.indexOf(playbackSpeed)
                                    playbackSpeed = speedSteps[(idx + 1) % speedSteps.size]
                                }
                                .padding(horizontal = 16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = formatSpeedLabel(playbackSpeed),
                                style = type.labelLg,
                                color = dark.onSurface,
                            )
                        }
                    }

                    // File actions
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            PlayerBottomAction(
                                icon = Icons.Outlined.Share,
                                label = "Share",
                                onClick = {
                                    onShare()
                                },
                                modifier = Modifier.weight(1f),
                            )
                            PlayerBottomAction(
                                icon = Icons.Outlined.Edit,
                                label = "Rename",
                                onClick = onRename,
                                modifier = Modifier.weight(1f),
                            )
                            PlayerBottomAction(
                                icon = Icons.Outlined.Info,
                                label = "Info",
                                onClick = { showDetailsSheet = true },
                                modifier = Modifier.weight(1f),
                            )
                            PlayerBottomAction(
                                icon = Icons.Outlined.Delete,
                                label = "Delete",
                                onClick = onDelete,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            // Playback & Details Bottom Sheet
            if (showDetailsSheet) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.35f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { showDetailsSheet = false },
                )
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth(),
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = dark.surfaceContainer,
                    shadowElevation = 0.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Playback & details",
                                style = type.headlineMd,
                                color = dark.onSurface,
                            )
                            IconButton(
                                onClick = { showDetailsSheet = false },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "Close details",
                                    tint = dark.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        Text(
                            text = "Playback speed",
                            style = type.labelSm,
                            color = dark.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            sheetSpeedOptions.forEach { speed ->
                                val active = playbackSpeed == speed
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .clip(CircleShape)
                                        .background(if (active) dark.primary else dark.surfaceContainerHigh)
                                        .clickable { playbackSpeed = speed }
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = formatSpeedLabel(speed),
                                        style = type.labelSm,
                                        color = if (active) dark.onPrimary else dark.onSurface,
                                    )
                                }
                            }
                        }

                        Text(
                            text = "File details",
                            style = type.labelSm,
                            color = dark.onSurfaceVariant,
                        )
                        val detailLine = buildList {
                            add(item.metadataText)
                            if (item.platform.isNotBlank() && item.platform != "Web") add(item.platform)
                            if (item.resolution.isNotBlank()) add(item.resolution)
                            if (item.isFavorite) add("Favorite")
                        }.joinToString(" • ")
                        Text(
                            text = detailLine,
                            style = type.bodySm,
                            color = dark.onSurface,
                        )
                    }
                }
            }
        }
    }

/** Light status and navigation icons while a full-screen dark viewer is open. */
@Composable
internal fun DarkSystemBars() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val prevLightStatus = controller?.isAppearanceLightStatusBars
        val prevLightNav = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = false
        controller?.isAppearanceLightNavigationBars = false
        onDispose {
            if (prevLightStatus != null) controller.isAppearanceLightStatusBars = prevLightStatus
            if (prevLightNav != null) controller.isAppearanceLightNavigationBars = prevLightNav
        }
    }
}

private fun launchCastOrExternalPlayer(
    context: Context,
    file: File,
    item: SavedMediaItem,
): Boolean {
    val castSettings = Intent(Settings.ACTION_CAST_SETTINGS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    if (runCatching { context.startActivity(castSettings) }.isSuccess) {
        return true
    }

    if (!file.exists()) return false
    val uri = runCatching {
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }.getOrNull() ?: return false

    val mime = if (item.category == MediaCategory.MUSIC) "audio/*" else "video/*"
    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return runCatching {
        val chooser = Intent.createChooser(viewIntent, "Play on another app")
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
        true
    }.getOrDefault(false)
}

@Composable
private fun SkipPill(icon: ImageVector, text: String) {
    val dark = DarkGrabbitPalette
    val type = GrabbitThemeTokens.typography
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(dark.surfaceContainerHighest)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = dark.onSurface, modifier = Modifier.size(18.dp))
        Text(text = text, style = type.labelSm, color = dark.onSurface)
    }
}

@Composable
private fun PlayerBottomAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = DarkGrabbitPalette
    val type = GrabbitThemeTokens.typography
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = dark.onSurface, modifier = Modifier.size(24.dp))
        Text(text = label, style = type.labelSm, color = dark.onSurface)
    }
}

@Composable
private fun AspectRatioMenu(
    selected: PlayerAspectRatio,
    onSelect: (PlayerAspectRatio) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = DarkGrabbitPalette
    val type = GrabbitThemeTokens.typography
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .height(48.dp)
                .widthIn(min = 56.dp)
                .clip(CircleShape)
                .background(dark.surfaceContainerLowest.copy(alpha = 0.72f))
                .semantics { contentDescription = "Aspect ratio ${selected.label}" }
                .clickable(role = Role.Button) { expanded = true }
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = selected.label, style = type.labelLg, color = dark.onSurface)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = dark.surfaceContainer,
        ) {
            PlayerAspectRatio.entries.forEach { ratio ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = ratio.label,
                            style = type.bodyMd,
                            color = if (ratio == selected) dark.primary else dark.onSurface,
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelect(ratio)
                    },
                )
            }
        }
    }
}
