package com.grabbit.downloader.ui.player

import android.app.Activity
import android.net.Uri
import android.view.LayoutInflater
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Forward5
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Replay5
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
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
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.grabbit.downloader.R
import com.grabbit.downloader.data.LinkMetadataHelper
import com.grabbit.downloader.data.MediaCategory
import com.grabbit.downloader.data.SavedMediaItem
import com.grabbit.downloader.ui.components.PlayerOptionsSheet
import com.grabbit.downloader.ui.components.icon
import com.grabbit.downloader.ui.components.rememberMediaThumbnail
import com.grabbit.downloader.ui.theme.DarkGrabbitPalette
import com.grabbit.downloader.ui.theme.GrabbitThemeTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

private const val STAGE_RATIO = 9f / 16f
private const val HOLD_SPEED = 2f
private const val SKIP_MS = 5_000L
private const val IMAGE_AUTO_SCROLL_MS = 5_000L
private const val MAX_PINCH = 5f

/** Full-screen vertical feed. One player serves every page, so two files can never sound at once. */
@Composable
fun ReelsPlayer(
    items: List<SavedMediaItem>,
    startItemId: String,
    keepMusicPlaying: Boolean,
    autoScroll: Boolean,
    detailsOpen: Boolean,
    onAutoScrollChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onShare: (SavedMediaItem) -> Unit,
    onDetails: (SavedMediaItem) -> Unit,
    onDelete: (SavedMediaItem) -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val pagerState = rememberPagerState(
        initialPage = items.indexOfFirst { it.id == startItemId }.coerceAtLeast(0),
    ) { items.size }
    val currentItem = items.getOrNull(pagerState.currentPage)
    val isImage = currentItem?.category == MediaCategory.IMAGE

    var speed by remember { mutableFloatStateOf(1f) }
    var holding by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var wantsToPlay by remember { mutableStateOf(true) }
    var ended by remember { mutableStateOf(false) }
    var firstFrameShown by remember { mutableStateOf(false) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var inForeground by remember { mutableStateOf(true) }
    val autoAdvance = autoScroll && !menuOpen && !detailsOpen && pagerState.currentPage < items.lastIndex

    val player = remember {
        ExoPlayer.Builder(context)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
    }

    fun togglePlay() {
        if (ended) {
            ended = false
            player.seekTo(0L)
            player.play()
        } else if (player.playWhenReady) {
            player.pause()
        } else {
            player.play()
        }
    }

    fun seekTo(targetMs: Long) {
        val target = targetMs.coerceIn(0L, durationMs)
        ended = false
        positionMs = target
        player.seekTo(target)
    }

    DisposableEffect(player) {
        val session = runCatching { MediaSession.Builder(context, player).setId("grabbit_player").build() }.getOrNull()
        val listener = object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                wantsToPlay = playWhenReady
            }

            override fun onRenderedFirstFrame() {
                firstFrameShown = true
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && player.duration != C.TIME_UNSET) durationMs = player.duration
                if (playbackState == Player.STATE_ENDED) ended = true
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            session?.release()
            player.release()
        }
    }

    // Swap the player over as soon as the next page takes up most of the screen
    LaunchedEffect(currentItem?.id) {
        holding = false
        ended = false
        firstFrameShown = false
        positionMs = 0L
        durationMs = (currentItem?.durationSeconds ?: 0) * 1000L
        val file = currentItem?.takeIf { it.category != MediaCategory.IMAGE }?.existingFile()
        if (currentItem == null || file == null) {
            player.stop()
            player.clearMediaItems()
            return@LaunchedEffect
        }
        player.setMediaItem(
            MediaItem.Builder()
                .setUri(Uri.fromFile(file))
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(currentItem.title)
                        .setArtist(currentItem.platform.ifBlank { "Grabbit" })
                        .build(),
                )
                .build(),
        )
        player.prepare()
        player.play()
    }

    LaunchedEffect(speed, holding) {
        player.playbackParameters = PlaybackParameters(if (holding) HOLD_SPEED else speed)
    }

    // A file loops until the user swipes; in the background a song plays to its end and stops
    LaunchedEffect(autoAdvance, inForeground) {
        player.repeatMode = if (autoAdvance || !inForeground) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE
    }

    LaunchedEffect(keepMusicPlaying) {
        player.setWakeMode(if (keepMusicPlaying) C.WAKE_MODE_LOCAL else C.WAKE_MODE_NONE)
    }

    // Scrolls run in the outer scope: changing page restarts these effects and would cancel the scroll halfway
    LaunchedEffect(ended, autoAdvance) {
        if (ended && autoAdvance) scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
    }
    LaunchedEffect(currentItem?.id, autoAdvance, inForeground, pagerState.isScrollInProgress) {
        if (isImage && autoAdvance && inForeground && !pagerState.isScrollInProgress) {
            delay(IMAGE_AUTO_SCROLL_MS)
            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
        }
    }

    LaunchedEffect(currentItem?.id, wantsToPlay) {
        while (wantsToPlay && !isImage) {
            positionMs = player.currentPosition.coerceAtLeast(0L)
            delay(100L)
        }
    }

    val playsInBackground by rememberUpdatedState(keepMusicPlaying && currentItem?.category == MediaCategory.MUSIC)
    DisposableEffect(lifecycleOwner) {
        var resumeOnReturn = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    inForeground = false
                    // Set here too: effects wait for the next frame, which may not come in the background
                    player.repeatMode = Player.REPEAT_MODE_OFF
                    if (!playsInBackground) {
                        resumeOnReturn = player.playWhenReady
                        player.pause()
                    }
                }
                Lifecycle.Event.ON_START -> {
                    inForeground = true
                    if (resumeOnReturn) player.play()
                    resumeOnReturn = false
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val keepScreenOn = autoAdvance || (currentItem?.category == MediaCategory.VIDEO && wantsToPlay)
    DisposableEffect(view, keepScreenOn) {
        view.keepScreenOn = keepScreenOn
        onDispose { view.keepScreenOn = false }
    }

    DarkSystemBars()
    BackHandler(onBack = onDismiss)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        VerticalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            // A short drag is enough to move on; the default needs half a screen
            flingBehavior = PagerDefaults.flingBehavior(pagerState, snapPositionalThreshold = 0.15f),
            key = { page -> items.getOrNull(page)?.id ?: page },
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val item = items.getOrNull(page) ?: return@VerticalPager
            val active = item.id == currentItem?.id
            ReelPage(
                item = item,
                player = player.takeIf { active },
                showPoster = !active || !firstFrameShown,
                paused = active && (!wantsToPlay || (ended && !autoAdvance)),
                holding = active && holding,
                positionMs = if (active) positionMs else 0L,
                durationMs = if (active) durationMs else item.durationSeconds * 1000L,
                onTogglePlay = ::togglePlay,
                onHoldChange = { held -> holding = held && player.playWhenReady && !ended },
                onSeek = ::seekTo,
                onMore = { menuOpen = true },
            )
        }

        AnimatedVisibility(visible = !holding, enter = fadeIn(), exit = fadeOut()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.6f), Color.Transparent)))
                    .statusBarsPadding()
                    .padding(start = 8.dp, top = 8.dp, bottom = 32.dp),
            ) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
            }
        }
    }

    if (menuOpen && currentItem != null) {
        PlayerOptionsSheet(
            item = currentItem,
            speed = speed,
            autoScroll = autoScroll,
            onSpeedChange = { speed = it },
            onAutoScrollChange = onAutoScrollChange,
            onDismiss = { menuOpen = false },
            onShare = {
                menuOpen = false
                onShare(currentItem)
            },
            onDetails = {
                menuOpen = false
                onDetails(currentItem)
            },
            onDelete = {
                menuOpen = false
                onDelete(currentItem)
            },
        )
    }
}

private fun SavedMediaItem.existingFile(): File? =
    localFilePath.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.exists() }

@Composable
private fun ReelPage(
    item: SavedMediaItem,
    player: Player?,
    showPoster: Boolean,
    paused: Boolean,
    holding: Boolean,
    positionMs: Long,
    durationMs: Long,
    onTogglePlay: () -> Unit,
    onHoldChange: (Boolean) -> Unit,
    onSeek: (Long) -> Unit,
    onMore: () -> Unit,
) {
    val type = GrabbitThemeTokens.typography
    val isImage = item.category == MediaCategory.IMAGE
    val fileExists = remember(item.localFilePath) { item.existingFile() != null }
    var showWhole by remember(item.id) { mutableStateOf(false) }
    var pinch by remember(item.id) { mutableFloatStateOf(1f) }
    var pan by remember(item.id) { mutableStateOf(Offset.Zero) }
    var skipped by remember(item.id) { mutableLongStateOf(0L) }
    val currentPosition by rememberUpdatedState(positionMs)
    val currentOnSeek by rememberUpdatedState(onSeek)

    LaunchedEffect(skipped) {
        if (skipped != 0L) {
            delay(550)
            skipped = 0L
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // Phones are filled edge to edge; on a wider screen the page is a centred 9:16 column
        val stage = if (maxWidth / maxHeight > STAGE_RATIO) {
            Modifier.fillMaxHeight().aspectRatio(STAGE_RATIO)
        } else {
            Modifier.fillMaxSize()
        }
        Box(
            modifier = stage
                .clipToBounds()
                .pointerInput(item.id) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.changes.count { it.pressed } >= 2) {
                                pinch = (pinch * event.calculateZoom()).coerceIn(0.5f, MAX_PINCH)
                                pan += event.calculatePan()
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                        if (pinch < 0.85f) showWhole = true else if (pinch > 1.15f) showWhole = false
                        pinch = 1f
                        pan = Offset.Zero
                    }
                },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = pinch
                        scaleY = pinch
                        translationX = pan.x
                        translationY = pan.y
                    },
                contentAlignment = Alignment.Center,
            ) {
                when {
                    !fileExists -> Text("File not found", style = type.bodyMd, color = Color.White)
                    isImage -> ReelImage(item = item, fill = !showWhole)
                    else -> {
                        if (player != null && item.category == MediaCategory.VIDEO) {
                            ReelVideo(player = player, fill = !showWhole)
                        }
                        if (showPoster || item.category == MediaCategory.MUSIC) {
                            ReelPoster(item = item, fill = !showWhole)
                        }
                    }
                }
            }

            // Tap to pause, hold for 2x; a double tap on either side skips 5 seconds
            if (!isImage && fileExists) {
                Row(modifier = Modifier.fillMaxSize()) {
                    val skip: (Long) -> Unit = { delta ->
                        skipped = delta
                        currentOnSeek(currentPosition + delta)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .reelTaps(onTogglePlay, onHoldChange) { skip(-SKIP_MS) },
                    )
                    Box(
                        modifier = Modifier
                            .weight(1.2f)
                            .fillMaxHeight()
                            .semantics {
                                contentDescription = if (paused) "Play" else "Pause"
                                onClick { onTogglePlay(); true }
                            }
                            .reelTaps(onTogglePlay, onHoldChange, null),
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .reelTaps(onTogglePlay, onHoldChange) { skip(SKIP_MS) },
                    )
                }
            }

            AnimatedVisibility(
                visible = paused && fileExists && !isImage,
                enter = fadeIn() + scaleIn(initialScale = 1.3f),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.Center),
            ) {
                Box(
                    modifier = Modifier
                        .size(80.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.5f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(44.dp))
                }
            }

            if (skipped != 0L) {
                ReelPill(
                    icon = if (skipped < 0) Icons.Outlined.Replay5 else Icons.Outlined.Forward5,
                    text = if (skipped < 0) "-5s" else "+5s",
                    modifier = Modifier
                        .align(if (skipped < 0) Alignment.CenterStart else Alignment.CenterEnd)
                        .padding(horizontal = 32.dp),
                )
            }

            AnimatedVisibility(
                visible = holding,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 16.dp),
            ) {
                ReelPill(icon = null, text = "2× speed")
            }

            AnimatedVisibility(
                visible = !holding,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                ReelInfo(
                    item = item,
                    showProgress = !isImage && fileExists && durationMs > 0L,
                    positionMs = positionMs,
                    durationMs = durationMs,
                    onSeek = onSeek,
                    onMore = onMore,
                )
            }
        }
    }
}

@Composable
private fun Modifier.reelTaps(
    onTap: () -> Unit,
    onHoldChange: (Boolean) -> Unit,
    onDoubleTap: (() -> Unit)?,
): Modifier {
    val tap by rememberUpdatedState(onTap)
    val holdChange by rememberUpdatedState(onHoldChange)
    val doubleTap by rememberUpdatedState(onDoubleTap)
    return pointerInput(onDoubleTap != null) {
        detectTapGestures(
            onPress = {
                tryAwaitRelease()
                holdChange(false)
            },
            onLongPress = { holdChange(true) },
            onDoubleTap = if (doubleTap != null) { _ -> doubleTap?.invoke() } else null,
            onTap = { tap() },
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun ReelVideo(player: Player, fill: Boolean) {
    AndroidView(
        factory = { ctx ->
            (LayoutInflater.from(ctx).inflate(R.layout.grabbit_player_view, null, false) as PlayerView).apply {
                setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
            }
        },
        update = { view ->
            view.player = player
            view.resizeMode = if (fill) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
        },
        onRelease = { view -> view.player = null },
        modifier = Modifier.fillMaxSize(),
    )
}

/** Cover art for songs, and the picture shown until a video's first frame is ready. */
@Composable
private fun ReelPoster(item: SavedMediaItem, fill: Boolean) {
    val cover = rememberMediaThumbnail(
        id = item.id,
        localFilePath = item.localFilePath,
        thumbnailPath = item.thumbnailPath,
        thumbnailUrl = item.thumbnailUrl,
        sourceUrl = item.sourceUrl,
    )
    if (cover != null) {
        Image(
            bitmap = cover,
            contentDescription = null,
            contentScale = if (fill) ContentScale.Crop else ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        )
    } else if (item.category == MediaCategory.MUSIC) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(DarkGrabbitPalette.musicContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(item.category.icon, contentDescription = null, tint = DarkGrabbitPalette.music, modifier = Modifier.size(120.dp))
        }
    }
}

@Composable
private fun ReelInfo(
    item: SavedMediaItem,
    showProgress: Boolean,
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    onMore: () -> Unit,
) {
    val type = GrabbitThemeTokens.typography
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.45f to Color.Black.copy(alpha = 0.5f),
                    1f to Color.Black.copy(alpha = 0.8f),
                ),
            )
            .padding(top = 72.dp)
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, bottom = if (showProgress) 0.dp else 16.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = item.title,
                    style = type.titleMd,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.platform.isNotBlank() && item.platform != "Web") {
                    Text(text = item.platform, style = type.bodySm, color = Color.White.copy(alpha = 0.85f), maxLines = 1)
                }
            }
            IconButton(onClick = onMore, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.Outlined.MoreVert,
                    contentDescription = "More options",
                    tint = Color.White,
                    modifier = Modifier.size(28.dp),
                )
            }
        }
        if (showProgress) ReelProgress(positionMs, durationMs, onSeek)
    }
}

/** A thin line that thickens and shows the time while the user drags it. */
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReelProgress(positionMs: Long, durationMs: Long, onSeek: (Long) -> Unit) {
    val type = GrabbitThemeTokens.typography
    var dragged by remember { mutableStateOf<Float?>(null) }
    val dragging = dragged != null
    val shown = (dragged ?: positionMs.toFloat()).coerceIn(0f, durationMs.toFloat())

    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (dragging) {
            Text(
                text = "${LinkMetadataHelper.formatDuration((shown / 1000f).toInt())} / " +
                    LinkMetadataHelper.formatDuration((durationMs / 1000L).toInt()),
                style = type.tabularBadge,
                color = Color.White,
            )
        }
        Slider(
            value = shown,
            onValueChange = { dragged = it },
            onValueChangeFinished = {
                dragged?.let { onSeek(it.toLong()) }
                dragged = null
            },
            valueRange = 0f..durationMs.toFloat(),
            thumb = {
                Box(
                    modifier = Modifier
                        .size(if (dragging) 16.dp else 8.dp)
                        .clip(CircleShape)
                        .background(Color.White),
                )
            },
            track = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (dragging) 6.dp else 3.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.35f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(shown / durationMs.toFloat())
                            .fillMaxHeight()
                            .background(DarkGrabbitPalette.primary),
                    )
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(32.dp)
                .semantics { contentDescription = "Position" },
        )
    }
}

@Composable
private fun ReelPill(icon: ImageVector?, text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.6f))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
        Text(text = text, style = GrabbitThemeTokens.typography.labelSm, color = Color.White)
    }
}

/** Light status and navigation icons while the full-screen player is open. */
@Composable
private fun DarkSystemBars() {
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
