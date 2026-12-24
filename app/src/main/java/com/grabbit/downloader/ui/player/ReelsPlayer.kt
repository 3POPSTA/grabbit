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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Forward5
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Replay5
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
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
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.grabbit.downloader.R
import com.grabbit.downloader.data.formatDuration
import com.grabbit.downloader.data.MediaCategory
import com.grabbit.downloader.data.SaveState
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
@OptIn(UnstableApi::class)
@Composable
fun ReelsPlayer(
    items: List<SavedMediaItem>,
    startItemId: String,
    keepMusicPlaying: Boolean,
    autoScroll: Boolean,
    detailsOpen: Boolean,
    saveStateOf: (SavedMediaItem) -> SaveState,
    onSave: (SavedMediaItem) -> Unit,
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
    var failed by remember { mutableStateOf(false) }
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
            // The files are on the phone, so a few seconds ahead are enough; the default keeps up to 50 in memory
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(5_000, 10_000, 500, 1_000).build())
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

            override fun onPlayerError(error: PlaybackException) {
                failed = true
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
        failed = false
        positionMs = 0L
        durationMs = (currentItem?.durationSeconds ?: 0) * 1000L
        val uri = currentItem?.takeIf { it.category != MediaCategory.IMAGE }?.playableUri()
        if (currentItem == null || uri == null) {
            player.stop()
            player.clearMediaItems()
            return@LaunchedEffect
        }
        player.setMediaItem(
            MediaItem.Builder()
                .setUri(uri)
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
            delay(33L)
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
                failed = active && failed,
                paused = active && (!wantsToPlay || (ended && !autoAdvance)),
                holding = active && holding,
                positionMs = { if (active) positionMs else 0L },
                // Right after a swipe the player still holds the previous file, and an image has no length
                durationMs = durationMs.takeIf { active && it > 0L } ?: (item.durationSeconds * 1000L),
                onTogglePlay = ::togglePlay,
                onHoldChange = { held -> holding = held && player.playWhenReady && !ended },
                onSeek = ::seekTo,
            )
        }

        AnimatedVisibility(visible = !holding, enter = fadeIn(), exit = fadeOut()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)))
                    .statusBarsPadding()
                    .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 32.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
                ) {
                    Text(
                        text = currentItem?.title.orEmpty(),
                        style = GrabbitThemeTokens.typography.titleMd,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val source = currentItem?.platform.orEmpty()
                    if (source.isNotBlank() && source != "Web") {
                        Text(
                            text = source,
                            style = GrabbitThemeTokens.typography.bodySm,
                            color = Color.White.copy(alpha = 0.85f),
                            maxLines = 1,
                        )
                    }
                }
                if (currentItem?.isPreview == true) {
                    SaveButton(state = saveStateOf(currentItem), onClick = { onSave(currentItem) })
                }
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.MoreVert,
                        contentDescription = "More options",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
        }
    }

    if (menuOpen && currentItem != null) {
        // A status that is only being watched is not the user's file yet
        val isSaved = !currentItem.isPreview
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
            }.takeIf { isSaved },
            onDetails = {
                menuOpen = false
                onDetails(currentItem)
            }.takeIf { isSaved },
            onDelete = {
                menuOpen = false
                onDelete(currentItem)
            }.takeIf { isSaved },
        )
    }
}

/** The bar stays on screen while it fades out, when the length may already be 0. */
internal fun progressFraction(positionMs: Long, durationMs: Long): Float =
    if (durationMs <= 0L) 0f else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)

private fun SavedMediaItem.playableUri(): Uri? =
    if (isPreview) {
        Uri.parse(localFilePath)
    } else {
        localFilePath.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.exists() }?.let(Uri::fromFile)
    }

/** Keeps a copy of the status on screen. */
@Composable
private fun SaveButton(state: SaveState, onClick: () -> Unit) {
    val saved = state == SaveState.SAVED
    val label = when (state) {
        SaveState.NOT_SAVED -> "Download"
        SaveState.SAVING -> "Saving"
        SaveState.SAVED -> "Saved"
    }
    Button(
        onClick = onClick,
        enabled = state == SaveState.NOT_SAVED,
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = DarkGrabbitPalette.primary,
            contentColor = DarkGrabbitPalette.onPrimary,
            disabledContainerColor = DarkGrabbitPalette.surfaceContainerHigh,
            disabledContentColor = Color.White,
        ),
        contentPadding = PaddingValues(horizontal = 14.dp),
        modifier = Modifier.heightIn(min = 40.dp),
    ) {
        if (state == SaveState.SAVING) {
            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
        } else {
            Icon(
                imageVector = if (saved) Icons.Outlined.Check else Icons.Outlined.Download,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
        }
        Text(label, style = GrabbitThemeTokens.typography.labelSm, maxLines = 1, modifier = Modifier.padding(start = 6.dp))
    }
}

@Composable
private fun ReelPage(
    item: SavedMediaItem,
    player: Player?,
    showPoster: Boolean,
    failed: Boolean,
    paused: Boolean,
    holding: Boolean,
    positionMs: () -> Long,
    durationMs: Long,
    onTogglePlay: () -> Unit,
    onHoldChange: (Boolean) -> Unit,
    onSeek: (Long) -> Unit,
) {
    val type = GrabbitThemeTokens.typography
    val isImage = item.category == MediaCategory.IMAGE
    val fileExists = remember(item.localFilePath) { item.playableUri() != null }
    val playable = fileExists && !failed
    // Everything is shown whole, with black bars where needed; only pinching out fills the screen
    var fill by remember(item.id) { mutableStateOf(false) }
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
        // Phones use the whole screen; on a wider one the page is a centred 9:16 column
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
                        if (pinch < 0.85f) fill = false else if (pinch > 1.15f) fill = true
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
                    failed -> Text("Can't play this file", style = type.bodyMd, color = Color.White)
                    isImage -> ReelImage(item = item, fill = fill)
                    else -> {
                        if (player != null && item.category == MediaCategory.VIDEO) {
                            ReelVideo(player = player, fill = fill)
                        }
                        if (showPoster || item.category == MediaCategory.MUSIC) {
                            ReelPoster(item = item, fill = fill)
                        }
                    }
                }
            }

            // Tap to pause, hold for 2x; a double tap on either side skips 5 seconds
            if (!isImage && playable) {
                Row(modifier = Modifier.fillMaxSize()) {
                    val skip: (Long) -> Unit = { delta ->
                        skipped = delta
                        currentOnSeek(currentPosition() + delta)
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
                visible = paused && playable && !isImage,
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
                visible = !holding && !isImage && playable && durationMs > 0L,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                ReelProgress(positionMs = positionMs, durationMs = durationMs, onSeek = onSeek)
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

/** Line and dot are drawn together, so the dot always sits exactly on the end of the line. */
@Composable
private fun ReelProgress(positionMs: () -> Long, durationMs: Long, onSeek: (Long) -> Unit) {
    var dragged by remember { mutableStateOf<Float?>(null) }
    val dragging = dragged != null
    val seek by rememberUpdatedState(onSeek)
    val fraction = { dragged ?: progressFraction(positionMs(), durationMs) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f))))
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        dragged?.let {
            Text(
                text = "${formatDuration((it * durationMs / 1000f).toInt())} / " +
                    formatDuration((durationMs / 1000L).toInt()),
                style = GrabbitThemeTokens.typography.tabularBadge,
                color = Color.White,
            )
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .semantics {
                    contentDescription = "Position"
                    progressBarRangeInfo = ProgressBarRangeInfo(fraction(), 0f..1f)
                    setProgress { target ->
                        seek((target * durationMs).toLong())
                        true
                    }
                }
                .pointerInput(durationMs) {
                    detectTapGestures { seek((it.x / size.width * durationMs).toLong()) }
                }
                .pointerInput(durationMs) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragged = (it.x / size.width).coerceIn(0f, 1f) },
                        onDragEnd = {
                            dragged?.let { seek((it * durationMs).toLong()) }
                            dragged = null
                        },
                        onDragCancel = { dragged = null },
                    ) { change, _ ->
                        change.consume()
                        dragged = (change.position.x / size.width).coerceIn(0f, 1f)
                    }
                },
        ) {
            val radius = (if (dragging) 8.dp else 5.dp).toPx()
            val line = (if (dragging) 5.dp else 3.dp).toPx()
            val y = size.height / 2f
            // Inset by the dot's radius so it stays whole at both ends
            val x = radius + (size.width - radius * 2f) * fraction()
            drawLine(Color.White.copy(alpha = 0.35f), Offset(radius, y), Offset(size.width - radius, y), line, StrokeCap.Round)
            drawLine(DarkGrabbitPalette.primary, Offset(radius, y), Offset(x, y), line, StrokeCap.Round)
            drawCircle(Color.White, radius, Offset(x, y))
        }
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
