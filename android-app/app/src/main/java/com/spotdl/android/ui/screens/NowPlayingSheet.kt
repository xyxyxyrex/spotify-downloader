package com.spotdl.android.ui.screens

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.spotdl.android.data.model.DownloadTaskState
import com.spotdl.android.data.model.LyricsPayload
import com.spotdl.android.data.model.RepeatMode as TrackRepeatMode
import com.spotdl.android.data.model.Song
import com.spotdl.android.data.model.formatDuration
import com.spotdl.android.data.model.isUsableArtworkUrl
import com.spotdl.android.ui.PlaybackUiState
import com.spotdl.android.ui.components.PlayingBarsIndicator
import com.spotdl.android.ui.components.TrackArtwork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@Composable
fun NowPlayingSheet(
    playback: PlaybackUiState,
    isLiked: Boolean,
    isDownloaded: Boolean,
    downloadTask: DownloadTaskState?,
    eqEnabled: Boolean,
    lyrics: LyricsPayload?,
    lyricsLoading: Boolean,
    lyricsError: String?,
    similarTracks: List<Song>,
    onClose: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleLike: () -> Unit,
    onDownloadOrRemove: () -> Unit,
    onOpenAddToPlaylist: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenTrackInfo: () -> Unit,
    onOpenArtist: (String) -> Unit,
    onPlayQueueIndex: (Int) -> Unit,
    onMoveQueueItem: (Int, Int) -> Unit,
    onRemoveQueueItem: (Int) -> Unit,
    onClearUpcomingQueue: () -> Unit,
    onPlaySimilarSong: (Song) -> Unit,
    onQueueSimilarSong: (Song) -> Unit,
) {
    val song = playback.currentSong ?: return
    val context = LocalContext.current
    val defaultAccent = MaterialTheme.colorScheme.primary
    var extractedColor by remember { mutableStateOf(defaultAccent) }
    var activeTab by remember { mutableIntStateOf(0) } // 0=Player, 1=Lyrics, 2=Queue
    var visualizerMode by remember { mutableStateOf(false) }

    // Dynamic ambient color from album artwork via AndroidX Palette
    LaunchedEffect(song.artworkUrl, defaultAccent) {
        if (!isUsableArtworkUrl(song.artworkUrl)) {
            extractedColor = defaultAccent
            return@LaunchedEffect
        }
        val color = withContext(Dispatchers.IO) {
            runCatching {
                val loader = SingletonImageLoader.get(context)
                val req = ImageRequest.Builder(context)
                    .data(song.artworkUrl)
                    .allowHardware(false)
                    .size(160)
                    .build()
                val res = loader.execute(req)
                if (res is SuccessResult) {
                    val bmp: Bitmap = res.image.toBitmap()
                    val palette = Palette.from(bmp).generate()
                    val swatch = palette.vibrantSwatch
                        ?: palette.darkVibrantSwatch
                        ?: palette.mutedSwatch
                        ?: palette.dominantSwatch
                    swatch?.rgb?.let { Color(it) }
                } else null
            }.getOrNull()
        }
        extractedColor = color ?: defaultAccent
    }

    val animatedTint by animateColorAsState(
        targetValue = extractedColor,
        animationSpec = tween(700),
        label = "np_tint",
    )

    val bgBrush = Brush.verticalGradient(
        colors = listOf(
            animatedTint.copy(alpha = 0.42f),
            MaterialTheme.colorScheme.background.copy(alpha = 0.96f),
            MaterialTheme.colorScheme.background,
        ),
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .background(bgBrush)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar: collapse + mode pills + info
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = onClose) {
                    Icon(
                        Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Collapse player",
                        modifier = Modifier.size(30.dp),
                    )
                }

                // Segmented pills: Player / Lyrics / Queue
                Surface(
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.08f),
                ) {
                    Row(modifier = Modifier.padding(3.dp)) {
                        listOf("Player", "Lyrics", "Queue").forEachIndexed { idx, label ->
                            val selected = activeTab == idx
                            Surface(
                                shape = CircleShape,
                                color = if (selected) Color.White.copy(alpha = 0.18f) else Color.Transparent,
                                onClick = { activeTab = idx },
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) Color.White else Color.White.copy(alpha = 0.65f),
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }

                IconButton(onClick = onOpenTrackInfo) {
                    Icon(Icons.Rounded.Info, contentDescription = "Track Info")
                }
            }

            when (activeTab) {
                0 -> PlayerMainContent(
                    song = song,
                    playback = playback,
                    accent = animatedTint,
                    isLiked = isLiked,
                    isDownloaded = isDownloaded,
                    downloadTask = downloadTask,
                    eqEnabled = eqEnabled,
                    onTogglePlayPause = onTogglePlayPause,
                    onSkipNext = onSkipNext,
                    onSkipPrevious = onSkipPrevious,
                    onSeekTo = onSeekTo,
                    onToggleShuffle = onToggleShuffle,
                    onCycleRepeat = onCycleRepeat,
                    onToggleLike = onToggleLike,
                    onDownloadOrRemove = onDownloadOrRemove,
                    onOpenAddToPlaylist = onOpenAddToPlaylist,
                    onOpenEqualizer = onOpenEqualizer,
                    onOpenSleepTimer = onOpenSleepTimer,
                    onOpenVisualizer = { visualizerMode = true },
                    onOpenArtist = { onClose(); onOpenArtist(song.artist) },
                    modifier = Modifier.weight(1f),
                )
                1 -> LyricsTabContent(
                    lyrics = lyrics,
                    isLoading = lyricsLoading,
                    error = lyricsError,
                    positionMs = playback.positionMs,
                    isPlaying = playback.isPlaying,
                    onSeekTo = onSeekTo,
                    onTogglePlayPause = onTogglePlayPause,
                    onSkipNext = onSkipNext,
                    onSkipPrevious = onSkipPrevious,
                    modifier = Modifier.weight(1f),
                )
                else -> QueueTabContent(
                    playback = playback,
                    similarTracks = similarTracks,
                    onPlayQueueIndex = onPlayQueueIndex,
                    onMoveQueueItem = onMoveQueueItem,
                    onRemoveQueueItem = onRemoveQueueItem,
                    onClearUpcoming = onClearUpcomingQueue,
                    onPlaySimilar = onPlaySimilarSong,
                    onQueueSimilar = onQueueSimilarSong,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Full-screen Visualizer / Screensaver overlay
        AnimatedVisibility(
            visible = visualizerMode,
            enter = fadeIn(tween(260)),
            exit = fadeOut(tween(220)),
        ) {
            AmbientVisualizerOverlay(
                song = song,
                playback = playback,
                lyrics = lyrics,
                accent = animatedTint,
                onTogglePlayPause = onTogglePlayPause,
                onSkipNext = onSkipNext,
                onSkipPrevious = onSkipPrevious,
                onClose = { visualizerMode = false },
            )
        }
    }
}

@Composable
private fun PlayerMainContent(
    song: Song,
    playback: PlaybackUiState,
    accent: Color,
    isLiked: Boolean,
    isDownloaded: Boolean,
    downloadTask: DownloadTaskState?,
    eqEnabled: Boolean,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleLike: () -> Unit,
    onDownloadOrRemove: () -> Unit,
    onOpenAddToPlaylist: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenVisualizer: () -> Unit,
    onOpenArtist: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    val durationMs = playback.durationMs.coerceAtLeast(1L)
    val liveFraction = (playback.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    val displayFraction = if (dragging) dragFraction else liveFraction
    val displayPosMs = if (dragging) (dragFraction * durationMs).toLong() else playback.positionMs

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Large artwork card (responsive to screen width & height)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 320.dp)
                .aspectRatio(1f)
                .clip(RoundedCornerShape(24.dp))
                .clickable(onClick = onOpenVisualizer),
            contentAlignment = Alignment.Center,
        ) {
            TrackArtwork(
                artworkUrl = song.artworkUrl,
                title = song.title,
                size = 320.dp,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxSize(),
            )
            // Subtle visualizer badge on corner
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(12.dp),
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.55f),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Visualizer", style = MaterialTheme.typography.labelSmall, color = Color.White)
                }
            }
        }

        Spacer(Modifier.height(20.dp))

        // Track title + artist + quick Like & Download buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = song.title,
                    style = MaterialTheme.typography.headlineMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = song.artist,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable(onClick = onOpenArtist),
                )
            }

            IconButton(onClick = onToggleLike) {
                Icon(
                    imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = "Like",
                    tint = if (isLiked) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.8f),
                )
            }

            IconButton(onClick = onDownloadOrRemove) {
                when {
                    downloadTask != null && downloadTask.error == null -> {
                        CircularProgressIndicator(
                            progress = { downloadTask.progress.coerceIn(0.05f, 1f) },
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.5.dp,
                        )
                    }
                    isDownloaded -> {
                        Icon(
                            Icons.Rounded.DownloadDone,
                            contentDescription = "Downloaded",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    else -> {
                        Icon(
                            Icons.Rounded.Download,
                            contentDescription = "Download offline",
                            tint = Color.White.copy(alpha = 0.8f),
                        )
                    }
                }
            }
        }

        if (playback.playbackError != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = playback.playbackError,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                maxLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(Modifier.height(10.dp))

        // Interactive Audio Spectrum strip
        MiniAudioSpectrum(
            isPlaying = playback.isPlaying,
            color = accent,
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp),
        )

        Spacer(Modifier.height(4.dp))

        // Seek slider + timestamps
        Slider(
            value = displayFraction,
            onValueChange = {
                dragging = true
                dragFraction = it
            },
            onValueChangeFinished = {
                dragging = false
                onSeekTo((dragFraction * durationMs).toLong())
            },
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Color.White,
                inactiveTrackColor = Color.White.copy(alpha = 0.22f),
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatDuration(displayPosMs / 1000L),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = when {
                    playback.isResolving -> "Resolving..."
                    playback.isLocalOffline -> "Offline M4A"
                    else -> formatDuration(playback.durationMs / 1000L)
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(12.dp))

        // Main transport controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onToggleShuffle) {
                Icon(
                    Icons.Rounded.Shuffle,
                    contentDescription = "Shuffle",
                    tint = if (playback.shuffleEnabled) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.65f),
                    modifier = Modifier.size(24.dp),
                )
            }
            IconButton(onClick = onSkipPrevious, modifier = Modifier.size(52.dp)) {
                Icon(
                    Icons.Rounded.SkipPrevious,
                    contentDescription = "Previous",
                    tint = Color.White,
                    modifier = Modifier.size(36.dp),
                )
            }
            FilledIconButton(
                onClick = onTogglePlayPause,
                modifier = Modifier.size(68.dp),
                shape = CircleShape,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = Color.White,
                    contentColor = Color.Black,
                ),
            ) {
                if (playback.isResolving || playback.isBuffering) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        color = Color.Black,
                        strokeWidth = 3.dp,
                    )
                } else {
                    Icon(
                        imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playback.isPlaying) "Pause" else "Play",
                        modifier = Modifier.size(36.dp),
                    )
                }
            }
            IconButton(onClick = onSkipNext, modifier = Modifier.size(52.dp)) {
                Icon(
                    Icons.Rounded.SkipNext,
                    contentDescription = "Next",
                    tint = Color.White,
                    modifier = Modifier.size(36.dp),
                )
            }
            IconButton(onClick = onCycleRepeat) {
                Icon(
                    imageVector = if (playback.repeatMode == TrackRepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    contentDescription = "Repeat",
                    tint = if (playback.repeatMode != TrackRepeatMode.OFF) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.65f),
                    modifier = Modifier.size(24.dp),
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        // Bottom utility toolbar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UtilityActionPill(
                icon = Icons.Rounded.Equalizer,
                label = if (eqEnabled) "EQ On" else "EQ",
                active = eqEnabled,
                onClick = onOpenEqualizer,
            )
            UtilityActionPill(
                icon = Icons.Rounded.Timer,
                label = if (playback.sleepTimerRemainingMs > 0L) {
                    formatDuration(playback.sleepTimerRemainingMs / 1000L)
                } else "Timer",
                active = playback.sleepTimerRemainingMs > 0L,
                onClick = onOpenSleepTimer,
            )
            UtilityActionPill(
                icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                label = "Playlist",
                active = false,
                onClick = onOpenAddToPlaylist,
            )
            UtilityActionPill(
                icon = Icons.Rounded.GraphicEq,
                label = "Ambient",
                active = false,
                onClick = onOpenVisualizer,
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun UtilityActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val tint = if (active) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.78f)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(3.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = tint)
    }
}

@Composable
private fun MiniAudioSpectrum(
    isPlaying: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "spectrum")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
        label = "phase",
    )
    Canvas(modifier = modifier) {
        val barCount = 28
        val gap = 4.dp.toPx()
        val barW = ((size.width - gap * (barCount - 1)) / barCount).coerceAtLeast(2f)
        for (i in 0 until barCount) {
            val norm = i.toFloat() / barCount.toFloat()
            val envelope = sin(norm * PI).toFloat().coerceAtLeast(0.15f)
            val wave = if (isPlaying) {
                val w1 = abs(sin(phase * 1.4f + i * 0.55f))
                val w2 = abs(sin(phase * 2.3f - i * 0.35f))
                (0.22f + 0.78f * ((w1 + w2) * 0.5f)) * envelope
            } else {
                0.15f * envelope
            }
            val h = (size.height * wave).coerceAtLeast(3.dp.toPx())
            val x = i * (barW + gap)
            val y = (size.height - h) / 2f
            drawRoundRect(
                color = color.copy(alpha = if (isPlaying) 0.75f else 0.3f),
                topLeft = Offset(x, y),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f),
            )
        }
    }
}

@Composable
private fun LyricsTabContent(
    lyrics: LyricsPayload?,
    isLoading: Boolean,
    error: String?,
    positionMs: Long,
    isPlaying: Boolean,
    onSeekTo: (Long) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                isLoading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(12.dp))
                            Text("Loading synced lyrics...", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                lyrics != null && lyrics.synced.isNotEmpty() -> {
                    val synced = lyrics.synced
                    val activeIndex = remember(positionMs, synced) {
                        var idx = -1
                        for (i in synced.indices) {
                            if (synced[i].timeMs <= positionMs + 250L) idx = i else break
                        }
                        idx
                    }
                    val listState = rememberLazyListState()
                    LaunchedEffect(activeIndex) {
                        if (activeIndex >= 0) {
                            listState.animateScrollToItem((activeIndex - 2).coerceAtLeast(0))
                        }
                    }

                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        itemsIndexed(synced) { idx, line ->
                            val isActive = idx == activeIndex
                            val isPast = idx < activeIndex
                            Text(
                                text = line.text,
                                fontSize = if (isActive) 24.sp else 19.sp,
                                lineHeight = if (isActive) 32.sp else 26.sp,
                                fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.SemiBold,
                                color = when {
                                    isActive -> Color.White
                                    isPast -> Color.White.copy(alpha = 0.42f)
                                    else -> Color.White.copy(alpha = 0.62f)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onSeekTo(line.timeMs) }
                                    .padding(vertical = 4.dp),
                            )
                        }
                        item {
                            Text(
                                text = "Synced lyrics via ${lyrics.source} · Tap any line to seek",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 12.dp),
                            )
                        }
                    }
                }
                lyrics != null && lyrics.plain.isNotBlank() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 24.dp, vertical = 20.dp),
                    ) {
                        Text(
                            text = lyrics.plain,
                            fontSize = 18.sp,
                            lineHeight = 29.sp,
                            color = Color.White.copy(alpha = 0.9f),
                        )
                        Spacer(Modifier.height(16.dp))
                        Text(
                            text = "Plain lyrics via ${lyrics.source}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                else -> {
                    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                Icons.Rounded.Lyrics,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(44.dp),
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = error ?: "No lyrics available for this track",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }

        // Compact playback footer in lyrics view
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onSkipPrevious) {
                Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", modifier = Modifier.size(32.dp))
            }
            FilledIconButton(
                onClick = onTogglePlayPause,
                modifier = Modifier.size(56.dp),
                shape = CircleShape,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = Color.White,
                    contentColor = Color.Black,
                ),
            ) {
                Icon(
                    if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = "Play/Pause",
                    modifier = Modifier.size(30.dp),
                )
            }
            IconButton(onClick = onSkipNext) {
                Icon(Icons.Rounded.SkipNext, contentDescription = "Next", modifier = Modifier.size(32.dp))
            }
        }
    }
}

@Composable
private fun QueueTabContent(
    playback: PlaybackUiState,
    similarTracks: List<Song>,
    onPlayQueueIndex: (Int) -> Unit,
    onMoveQueueItem: (Int, Int) -> Unit,
    onRemoveQueueItem: (Int) -> Unit,
    onClearUpcoming: () -> Unit,
    onPlaySimilar: (Song) -> Unit,
    onQueueSimilar: (Song) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item(key = "q_hdr") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Playing Queue (${playback.queue.size})", style = MaterialTheme.typography.titleMedium)
                if (playback.queue.size > 1) {
                    TextButton(onClick = onClearUpcoming) { Text("Clear Up Next") }
                }
            }
        }

        itemsIndexed(playback.queue, key = { idx, s -> "q_${idx}_${s.key}" }) { idx, song ->
            val isCurrent = idx == playback.queueIndex
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (isCurrent) Color.White.copy(alpha = 0.08f) else Color.Transparent)
                    .clickable { onPlayQueueIndex(idx) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TrackArtwork(song.artworkUrl, song.title, size = 44.dp, shape = RoundedCornerShape(8.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = song.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (isCurrent) MaterialTheme.colorScheme.primary else Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = song.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (isCurrent) {
                    PlayingBarsIndicator(isPlaying = playback.isPlaying)
                } else {
                    if (idx > 0) {
                        IconButton(onClick = { onMoveQueueItem(idx, idx - 1) }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up", modifier = Modifier.size(16.dp))
                        }
                    }
                    if (idx < playback.queue.lastIndex) {
                        IconButton(onClick = { onMoveQueueItem(idx, idx + 1) }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down", modifier = Modifier.size(16.dp))
                        }
                    }
                    IconButton(onClick = { onRemoveQueueItem(idx) }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Remove", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        if (similarTracks.isNotEmpty()) {
            item(key = "sim_hdr") {
                Text(
                    text = "Similar Radio (Autoplay)",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 6.dp),
                )
            }
            itemsIndexed(similarTracks, key = { idx, s -> "sim_${idx}_${s.key}" }) { _, song ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPlaySimilar(song) }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TrackArtwork(song.artworkUrl, song.title, size = 44.dp, shape = RoundedCornerShape(8.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(song.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            song.artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    IconButton(onClick = { onQueueSimilar(song) }) {
                        Icon(Icons.Rounded.Add, contentDescription = "Add to queue")
                    }
                }
            }
        }
    }
}

@Composable
private fun AmbientVisualizerOverlay(
    song: Song,
    playback: PlaybackUiState,
    lyrics: LyricsPayload?,
    accent: Color,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onClose: () -> Unit,
) {
    val activeLyric = remember(playback.positionMs, lyrics) {
        val lines = lyrics?.synced.orEmpty()
        lines.lastOrNull { it.timeMs <= playback.positionMs + 250L }?.text.orEmpty()
    }
    val transition = rememberInfiniteTransition(label = "ambient_vis")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart),
        label = "ambient_phase",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(onClick = onClose),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val barCount = 36
            val gap = 6.dp.toPx()
            val barW = ((size.width - gap * (barCount - 1)) / barCount).coerceAtLeast(3f)
            val centerY = size.height * 0.56f
            for (i in 0 until barCount) {
                val wave = if (playback.isPlaying) {
                    val v1 = abs(sin(phase + i * 0.35f))
                    val v2 = abs(sin(phase * 1.9f - i * 0.22f))
                    0.18f + 0.82f * ((v1 + v2) * 0.5f)
                } else 0.12f
                val maxH = size.height * 0.34f
                val h = maxH * wave
                val x = i * (barW + gap)
                drawRoundRect(
                    color = accent.copy(alpha = 0.45f),
                    topLeft = Offset(x, centerY - h / 2f),
                    size = Size(barW, h),
                    cornerRadius = CornerRadius(barW / 2f, barW / 2f),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "AMBIENT VISUALIZER",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.6f),
                )
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.Close, contentDescription = "Exit visualizer", tint = Color.White)
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                TrackArtwork(song.artworkUrl, song.title, size = 190.dp, shape = RoundedCornerShape(24.dp))
                Spacer(Modifier.height(20.dp))
                Text(
                    text = song.title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = song.artist,
                    style = MaterialTheme.typography.titleMedium,
                    color = accent,
                    textAlign = TextAlign.Center,
                )
                if (activeLyric.isNotBlank()) {
                    Spacer(Modifier.height(22.dp))
                    Text(
                        text = activeLyric,
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White.copy(alpha = 0.92f),
                        textAlign = TextAlign.Center,
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onSkipPrevious) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "Prev", tint = Color.White, modifier = Modifier.size(34.dp))
                }
                FilledIconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.size(62.dp),
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.White, contentColor = Color.Black),
                ) {
                    Icon(
                        if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = "Play/Pause",
                        modifier = Modifier.size(32.dp),
                    )
                }
                IconButton(onClick = onSkipNext) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = Color.White, modifier = Modifier.size(34.dp))
                }
            }
        }
    }
}
